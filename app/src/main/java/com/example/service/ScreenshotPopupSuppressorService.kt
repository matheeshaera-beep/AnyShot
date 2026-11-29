package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.example.ScreenshotApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

/**
 * Ultra-reliable multi-pass AccessibilityService that detects and dismisses Android/OEM
 * default screenshot popups across Pixel/AOSP (Android 12–17), Samsung OneUI, Xiaomi HyperOS/MIUI,
 * OnePlus/Oppo/Realme (Oplus/ColorOS), Motorola, Nothing, Vivo, and Huawei.
 *
 * Runs a verified watchdog sweep (0ms, 75ms, 165ms, 290ms, 450ms, 650ms) that stops as soon as
 * the stock overlay window actually disappears — preventing intermittent missed dismissals.
 */
class ScreenshotPopupSuppressorService : AccessibilityService() {

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var activeSweepJob: Job? = null
    private var fastHandoffJob: Job? = null
    private var lastVerifiedClearTime = 0L
    private var lastGestureDispatchTime = 0L

    companion object {
        private var instanceRef: WeakReference<ScreenshotPopupSuppressorService>? = null

        private val DEDICATED_SCREENSHOT_PKG_KEYWORDS = listOf(
            "smartcapture",
            "screenshot",
            "screencap",
            "scrollcapture"
        )

        private val SYSTEM_UI_PACKAGES = setOf(
            "com.android.systemui",
            "com.huawei.systemui",
            "com.miui.systemui",
            "com.oplus.screenshot",
            "com.coloros.screenshot",
            "com.samsung.android.app.smartcapture",
            "com.miui.screenshot",
            "com.vivo.screenshot",
            "com.motorola.screenshot"
        )

        private val DISMISS_ID_KEYWORDS = listOf(
            "screenshot_dismiss",
            "global_screenshot_dismiss",
            "dismiss_button",
            "dismiss_image",
            "screenshot_close",
            "close_button",
            "btn_close",
            "iv_close",
            "dismiss",
            "cancel"
        )

        private val _isServiceConnected = MutableStateFlow(false)
        val isServiceConnected: StateFlow<Boolean> = _isServiceConnected.asStateFlow()

        fun isEnabledInSettings(context: Context): Boolean {
            if (_isServiceConnected.value) return true
            val enabled = runCatching {
                Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                )
            }.getOrNull().orEmpty()
            val expectedShort = "${context.packageName}/.service.ScreenshotPopupSuppressorService"
            val expectedFull = "${context.packageName}/${ScreenshotPopupSuppressorService::class.java.name}"
            return enabled.contains(expectedShort, ignoreCase = true) ||
                enabled.contains(expectedFull, ignoreCase = true)
        }

        fun requestImmediateSweep(): Boolean {
            val service = instanceRef?.get() ?: return false
            service.startVerifiedSweep(aggressive = true, forceRestart = false)
            return true
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instanceRef = WeakReference(this)
        _isServiceConnected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val app = application as? ScreenshotApplication ?: return
        val settings = app.userPreferences.settings.value
        if (!settings.monitorArmed) return

        val shouldSuppress = settings.suppressSystemPopup && !settings.hudPosition.isVertical
        if (!shouldSuppress && !settings.overlayEnabled) return

        // Ultra-fast package pre-filter so regular user app scrolling uses ~0% CPU
        val eventPkg = event.packageName?.toString()?.lowercase().orEmpty()
        val isWindowListEvent = event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED
        if (!isWindowListEvent && eventPkg.isNotEmpty() && !isCandidatePackage(eventPkg)) {
            return
        }

        // Ignore redundant window events right after we verified a clean dismissal
        if (System.currentTimeMillis() - lastVerifiedClearTime < 280L) return

        // If a multi-pass sweep is already escalating, don't interrupt or restart it
        if (activeSweepJob?.isActive == true) return

        // Quick check: if a screenshot window is currently visible, trigger instant HUD handoff
        // and only dismiss the system popup when not in Vertical Bar coexistence mode
        val foundWindow = findScreenshotOverlayWindow(aggressive = false)
        if (foundWindow != null) {
            if (shouldSuppress) {
                startVerifiedSweep(aggressive = true, forceRestart = false)
            }
            triggerFastCaptureHandoff(app)
        }
    }

    private fun isCandidatePackage(pkg: String): Boolean {
        if (pkg == packageName.lowercase()) return false
        if (pkg in SYSTEM_UI_PACKAGES) return true
        return DEDICATED_SCREENSHOT_PKG_KEYWORDS.any { pkg.contains(it) } &&
            !pkg.contains("camera") &&
            !pkg.contains("gallery")
    }

    private fun startVerifiedSweep(aggressive: Boolean, forceRestart: Boolean = false) {
        val app = application as? ScreenshotApplication ?: return
        val settings = app.userPreferences.settings.value
        if (!settings.suppressSystemPopup || settings.hudPosition.isVertical) return
        if (!forceRestart && activeSweepJob?.isActive == true) return

        activeSweepJob?.cancel()
        activeSweepJob = scope.launch {
            val scheduleMs = longArrayOf(0L, 85L, 95L, 120L, 150L, 200L)
            var dismissedAtLeastOnce = false

            for (attempt in scheduleMs.indices) {
                if (scheduleMs[attempt] > 0L) delay(scheduleMs[attempt])

                val target = findScreenshotOverlayWindow(aggressive = aggressive)
                if (target == null) {
                    if (dismissedAtLeastOnce) {
                        // Verified: the stock popup window is completely gone
                        lastVerifiedClearTime = System.currentTimeMillis()
                        return@launch
                    }
                    // Keep watching for late-animating OEM popups during early passes
                    continue
                }

                dismissScreenshotWindow(target, attempt = attempt)
                dismissedAtLeastOnce = true
            }
        }
    }

    private data class ScreenshotWindowMatch(
        val root: AccessibilityNodeInfo,
        val bounds: Rect,
        val pkg: String
    )

    private fun findScreenshotOverlayWindow(aggressive: Boolean): ScreenshotWindowMatch? {
        val windowList = runCatching { windows }.getOrNull() ?: return null
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels

        for (window in windowList) {
            if (window.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue
            if (window.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue

            val root = runCatching { window.root }.getOrNull() ?: continue
            val pkg = root.packageName?.toString()?.lowercase().orEmpty()
            if (pkg.isBlank() || pkg == packageName.lowercase()) continue

            val winBounds = Rect()
            window.getBoundsInScreen(winBounds)

            // Skip status bar / navigation bar strips
            if (winBounds.bottom <= (screenH * 0.08f) || winBounds.height() < 56) continue
            if (winBounds.top >= (screenH * 0.93f) && winBounds.height() < 180) continue

            val isDedicatedPkg = DEDICATED_SCREENSHOT_PKG_KEYWORDS.any { pkg.contains(it) } &&
                !pkg.contains("camera") &&
                !pkg.contains("gallery")

            val isSystemUi = pkg in SYSTEM_UI_PACKAGES
            if (!isDedicatedPkg && !isSystemUi) continue

            val isCompactOverlay = winBounds.height() < (screenH * 0.65f)
            val isSystemOverlayWindow = window.type == AccessibilityWindowInfo.TYPE_SYSTEM
            val hasScreenshotEvidence = containsScreenshotEvidence(root)
            val hasPreviewCard = findPreviewCardBounds(root, screenW, screenH) != null

            val confirmed = when {
                isDedicatedPkg && (isCompactOverlay || (isSystemOverlayWindow && (hasScreenshotEvidence || hasPreviewCard))) -> true
                hasScreenshotEvidence && (isCompactOverlay || isSystemOverlayWindow || hasPreviewCard) -> true
                aggressive && isSystemUi && (isCompactOverlay || hasPreviewCard) && containsScreenshotActionWords(root) -> true
                else -> false
            }

            if (confirmed) {
                return ScreenshotWindowMatch(root = root, bounds = winBounds, pkg = pkg)
            }
        }
        return null
    }

    private fun dismissScreenshotWindow(match: ScreenshotWindowMatch, attempt: Int) {
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels

        // 1. Direct accessibility dismiss or explicit dismiss button click (instant, zero visual flash)
        if (tryPerformActionDismiss(match.root) || tryClickDismissButton(match.root)) {
            return
        }

        // 2. Avoid overlapping gestures if one is still completing
        val now = System.currentTimeMillis()
        if (now - lastGestureDispatchTime < 75L) return
        lastGestureDispatchTime = now

        // 3. Crisp 55ms directional swipe across the actual preview card (escalates alternate direction on retries)
        tryDirectionalSwipeDismiss(
            root = match.root,
            windowBounds = match.bounds,
            screenW = screenW,
            screenH = screenH,
            useAlternateDirection = attempt >= 2
        )
    }

    private fun containsScreenshotEvidence(node: AccessibilityNodeInfo?, depth: Int = 0): Boolean {
        if (node == null || depth > 9) return false
        val id = node.viewIdResourceName?.lowercase().orEmpty()
        if (id.contains("screenshot") || id.contains("smartcapture") || id.contains("screen_shot") || id.contains("shelf")) {
            return true
        }
        val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
        if (desc.contains("screenshot") || desc.contains("capture more") || desc.contains("scroll capture") || desc.contains("scrollshot")) {
            return true
        }
        val text = node.text?.toString()?.lowercase().orEmpty()
        if (text.contains("capture more") || text.contains("scrollshot") || text.contains("long screenshot") || text.contains("scroll")) {
            if (text.contains("screenshot") || text.contains("capture more") || text.contains("scrollshot")) return true
        }
        for (i in 0 until node.childCount) {
            if (containsScreenshotEvidence(node.getChild(i), depth + 1)) return true
        }
        return false
    }

    private fun containsScreenshotActionWords(node: AccessibilityNodeInfo?, depth: Int = 0): Boolean {
        if (node == null || depth > 7) return false
        var hasShare = false
        var hasEdit = false

        fun scan(n: AccessibilityNodeInfo?, d: Int) {
            if (n == null || d > 7 || (hasShare && hasEdit)) return
            val label = "${n.text ?: ""} ${n.contentDescription ?: ""} ${n.viewIdResourceName ?: ""}".lowercase()
            if (label.contains("share") || label.contains("send")) hasShare = true
            if (label.contains("edit") || label.contains("crop") || label.contains("markup") || label.contains("capture more")) {
                hasEdit = true
            }
            for (i in 0 until n.childCount) {
                scan(n.getChild(i), d + 1)
            }
        }
        scan(node, depth)
        return hasShare && hasEdit
    }

    private fun tryPerformActionDismiss(node: AccessibilityNodeInfo?, depth: Int = 0): Boolean {
        if (node == null || depth > 7) return false
        if (node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_DISMISS }) {
            if (node.performAction(AccessibilityNodeInfo.ACTION_DISMISS)) return true
        }
        for (i in 0 until node.childCount) {
            if (tryPerformActionDismiss(node.getChild(i), depth + 1)) return true
        }
        return false
    }

    private fun tryClickDismissButton(node: AccessibilityNodeInfo?, depth: Int = 0): Boolean {
        if (node == null || depth > 10) return false
        val id = node.viewIdResourceName?.lowercase().orEmpty()
        val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
        val text = node.text?.toString()?.lowercase().orEmpty()

        val matchesId = DISMISS_ID_KEYWORDS.any { id.contains(it) }
        val matchesLabel = desc == "dismiss" ||
            desc == "close" ||
            desc.contains("dismiss screenshot") ||
            desc.contains("close screenshot") ||
            text == "dismiss" ||
            text == "close"

        if ((matchesId || matchesLabel) && clickSelfOrParent(node)) {
            return true
        }
        for (i in 0 until node.childCount) {
            if (tryClickDismissButton(node.getChild(i), depth + 1)) return true
        }
        return false
    }

    private fun clickSelfOrParent(node: AccessibilityNodeInfo): Boolean {
        var curr: AccessibilityNodeInfo? = node
        var hops = 0
        while (curr != null && hops < 4) {
            if (curr.isClickable && curr.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
            curr = curr.parent
            hops++
        }
        return false
    }

    private fun tryDirectionalSwipeDismiss(
        root: AccessibilityNodeInfo,
        windowBounds: Rect,
        screenW: Int,
        screenH: Int,
        useAlternateDirection: Boolean
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false

        val previewRect = findPreviewCardBounds(root, screenW, screenH)
            ?: (if (windowBounds.height() <= screenH * 0.65f) windowBounds else findCompactChildCardBounds(root, screenW, screenH))
            ?: return false
        if (previewRect.isEmpty || previewRect.width() < 40 || previewRect.height() < 40) return false
        if (previewRect.height() > screenH * 0.65f) return false

        val cx = previewRect.centerX().toFloat().coerceIn(24f, screenW - 24f)
        val cy = previewRect.centerY().toFloat().coerceIn(24f, screenH - 24f)

        val path = Path().apply {
            moveTo(cx, cy)
            if (!useAlternateDirection) {
                when {
                    // Right-side floating thumbnail (Xiaomi HyperOS / MIUI / ColorOS) -> swipe right
                    cx > screenW * 0.58f -> lineTo((screenW - 4f).coerceAtLeast(cx + 150f), cy)
                    // Left-side card (Pixel / AOSP Android 12–17 Shelf / OxygenOS) -> swipe left
                    cx < screenW * 0.45f -> lineTo(4f, cy)
                    // Wide bottom toolbar (Samsung SmartCapture) -> swipe down
                    cy > screenH * 0.58f -> lineTo(cx, (screenH - 4f).coerceAtLeast(cy + 160f))
                    else -> lineTo(4f, cy)
                }
            } else {
                // Alternate fallback axis if OEM expects vertical/opposite flick (e.g. HyperOS swipe-up or centered swipe-left)
                when {
                    cx > screenW * 0.58f -> lineTo(cx, (cy - 240f).coerceAtLeast(screenH * 0.12f))
                    cy > screenH * 0.58f -> lineTo(4f, cy)
                    else -> lineTo(cx, (screenH - 4f).coerceAtLeast(cy + 180f))
                }
            }
        }

        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 55L))
            .build()

        return dispatchGesture(gesture, null, null)
    }

    private fun findCompactChildCardBounds(
        node: AccessibilityNodeInfo?,
        screenW: Int,
        screenH: Int,
        depth: Int = 0
    ): Rect? {
        if (node == null || depth > 6) return null
        val r = Rect()
        node.getBoundsInScreen(r)
        if (!r.isEmpty &&
            r.width() in 80..screenW &&
            r.height() in 80..(screenH * 0.55f).toInt() &&
            r.top > (screenH * 0.08f)
        ) {
            return r
        }
        for (i in 0 until node.childCount) {
            findCompactChildCardBounds(node.getChild(i), screenW, screenH, depth + 1)?.let { return it }
        }
        return null
    }

    private fun findPreviewCardBounds(
        node: AccessibilityNodeInfo?,
        screenW: Int,
        screenH: Int,
        depth: Int = 0
    ): Rect? {
        if (node == null || depth > 8) return null
        val id = node.viewIdResourceName?.lowercase().orEmpty()
        if (id.contains("screenshot_preview") ||
            id.contains("screenshot_shelf") ||
            id.contains("screenshot_static") ||
            id.contains("screenshot_actions") ||
            id.contains("preview")
        ) {
            val r = Rect()
            node.getBoundsInScreen(r)
            if (!r.isEmpty && r.width() > 60 && r.height() > 60 && r.height() < screenH * 0.62f && r.width() <= screenW) {
                return r
            }
        }
        for (i in 0 until node.childCount) {
            findPreviewCardBounds(node.getChild(i), screenW, screenH, depth + 1)?.let { return it }
        }
        return null
    }

    private fun triggerFastCaptureHandoff(app: ScreenshotApplication) {
        if (fastHandoffJob?.isActive == true) return
        fastHandoffJob = scope.launch {
            delay(45L)
            val detected = ScreenshotDetector.detectAndRecordNewestScreenshot(
                context = applicationContext,
                repository = app.repository,
                userPreferences = app.userPreferences
            )
            if (detected != null) {
                val settings = app.userPreferences.settings.value
                val canOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                    Settings.canDrawOverlays(applicationContext)
                if (settings.overlayEnabled && canOverlay) {
                    val hudIntent = Intent(applicationContext, ScreenshotMonitorService::class.java).apply {
                        action = ScreenshotMonitorService.ACTION_SHOW_HUD
                        putExtra(ScreenshotMonitorService.EXTRA_SCREENSHOT_ID, detected.id)
                    }
                    runCatching { startService(hudIntent) }
                }
            }
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        _isServiceConnected.value = false
        instanceRef?.clear()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        _isServiceConnected.value = false
        instanceRef?.clear()
        scope.cancel()
        super.onDestroy()
    }
}
