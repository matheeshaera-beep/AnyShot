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
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

/**
 * High-reliability, zero-idle-battery AccessibilityService that inspects ALL interactive windows
 * via getWindows() (essential because Android's screenshot preview is a non-focusable TYPE_SYSTEM
 * floating window that rootInActiveWindow never returns!).
 *
 * Works across Pixel/AOSP (Android 12-16 Shelf), Samsung OneUI (SmartCapture), Xiaomi HyperOS/MIUI,
 * OnePlus/Oppo/Realme (Oplus/ColorOS), Motorola, Nothing, Vivo, and Huawei.
 */
class ScreenshotPopupSuppressorService : AccessibilityService() {

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var lastSuppressTimestamp = 0L

    companion object {
        private var instanceRef: WeakReference<ScreenshotPopupSuppressorService>? = null

        private val DEDICATED_SCREENSHOT_PKG_KEYWORDS = listOf(
            "smartcapture",
            "screenshot",
            "screencap",
            "capture"
        )

        private val SYSTEM_UI_PACKAGES = setOf(
            "com.android.systemui",
            "com.huawei.systemui",
            "com.miui.systemui"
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

        /**
         * Called immediately when MediaStore / FileObserver detects a new screenshot.
         * Triggers an active multi-pass sweep of getWindows() to clear the stock popup
         * before our floating icon HUD springs into view.
         * Returns true if the suppressor service is connected and actively sweeping.
         */
        fun requestImmediateSweep(): Boolean {
            val service = instanceRef?.get() ?: return false
            service.performActiveSweepSequence()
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
        if (!settings.monitorArmed || !settings.suppressSystemPopup) return

        // Throttle rapid back-to-back window events
        val now = System.currentTimeMillis()
        if (now - lastSuppressTimestamp < 700L) return

        val dismissedPkg = sweepWindowsForScreenshotPopup(aggressive = false)
        if (dismissedPkg != null) {
            lastSuppressTimestamp = now
            scope.launch {
                app.repository.addLog("Auto-dismissed default popup ($dismissedPkg).", "SUCCESS")
            }
            triggerFastCaptureHandoff(app)
        }
    }

    private fun performActiveSweepSequence() {
        val app = application as? ScreenshotApplication ?: return
        val settings = app.userPreferences.settings.value
        if (!settings.suppressSystemPopup) return

        scope.launch {
            // Sweep immediately, and once more 220ms later in case the stock popup animates in slightly after file write
            val firstHit = sweepWindowsForScreenshotPopup(aggressive = true)
            if (firstHit != null) {
                lastSuppressTimestamp = System.currentTimeMillis()
                app.repository.addLog("Auto-dismissed default popup ($firstHit).", "SUCCESS")
                return@launch
            }
            delay(220L)
            val secondHit = sweepWindowsForScreenshotPopup(aggressive = true)
            if (secondHit != null) {
                lastSuppressTimestamp = System.currentTimeMillis()
                app.repository.addLog("Auto-dismissed default popup ($secondHit).", "SUCCESS")
            }
        }
    }

    /**
     * Scans ALL interactive windows (not just rootInActiveWindow!) to find and dismiss
     * Android's non-focusable floating screenshot preview window.
     */
    private fun sweepWindowsForScreenshotPopup(aggressive: Boolean): String? {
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

            // Skip tiny status bar / navigation bar strips
            if (winBounds.bottom <= (screenH * 0.08f) || winBounds.height() < 60) continue
            if (winBounds.top >= (screenH * 0.93f) && winBounds.height() < 180) continue

            val isDedicatedScreenshotPkg = DEDICATED_SCREENSHOT_PKG_KEYWORDS.any { pkg.contains(it) } &&
                !pkg.contains("camera") &&
                !pkg.contains("gallery")

            val isSystemUi = pkg in SYSTEM_UI_PACKAGES
            val hasScreenshotNode = containsScreenshotEvidence(root)

            // Safety check: NEVER touch Notification Shade, Volume Panel, or full-screen apps
            val isCompactOverlay = winBounds.height() < (screenH * 0.62f)
            val confirmedScreenshotOverlay = when {
                isDedicatedScreenshotPkg && isCompactOverlay -> true
                hasScreenshotNode -> true
                aggressive && isSystemUi && isCompactOverlay && containsScreenshotActionWords(root) -> true
                else -> false
            }

            if (!confirmedScreenshotOverlay) continue

            // Try 3 progressive dismissal strategies:
            // 1. Direct Accessibility ACTION_DISMISS on screenshot container
            // 2. Click the dismiss (X) button node
            // 3. Fast 75ms directional swipe-away gesture across the preview card bounds
            val dismissed = tryPerformActionDismiss(root) ||
                tryClickDismissButton(root) ||
                tryQuadrantSwipeDismiss(root, winBounds, screenW, screenH)

            if (dismissed) {
                return pkg
            }
        }
        return null
    }

    private fun containsScreenshotEvidence(node: AccessibilityNodeInfo?, depth: Int = 0): Boolean {
        if (node == null || depth > 9) return false
        val id = node.viewIdResourceName?.lowercase().orEmpty()
        if (id.contains("screenshot") || id.contains("smartcapture") || id.contains("screen_shot")) {
            return true
        }
        val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
        if (desc.contains("screenshot") || desc.contains("capture more") || desc.contains("scroll capture")) {
            return true
        }
        val text = node.text?.toString()?.lowercase().orEmpty()
        if (text.contains("capture more") || text.contains("scrollshot") || text.contains("long screenshot")) {
            return true
        }
        for (i in 0 until node.childCount) {
            if (containsScreenshotEvidence(node.getChild(i), depth + 1)) return true
        }
        return false
    }

    /**
     * Used ONLY during active sweep right after a real screenshot file was detected:
     * matches compact SystemUI floating bars containing Edit/Share/Capture More buttons.
     */
    private fun containsScreenshotActionWords(node: AccessibilityNodeInfo?, depth: Int = 0): Boolean {
        if (node == null || depth > 7) return false
        var hasShare = false
        var hasEdit = false

        fun scan(n: AccessibilityNodeInfo?, d: Int) {
            if (n == null || d > 7 || (hasShare && hasEdit)) return
            val label = "${n.text ?: ""} ${n.contentDescription ?: ""} ${n.viewIdResourceName ?: ""}".lowercase()
            if (label.contains("share")) hasShare = true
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
        if (node == null || depth > 6) return false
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

    /**
     * Dispatches a crisp 70ms swipe gesture tailored to where the OEM places its screenshot card:
     * - Left-aligned (Pixel/AOSP/OnePlus): swipe left off-screen
     * - Right-aligned (Xiaomi MIUI/HyperOS): swipe right/up off-screen
     * - Centered bottom bar (Samsung SmartCapture): swipe down off-screen
     */
    private fun tryQuadrantSwipeDismiss(
        root: AccessibilityNodeInfo,
        windowBounds: Rect,
        screenW: Int,
        screenH: Int
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false

        val previewRect = findPreviewCardBounds(root, screenW, screenH) ?: windowBounds
        if (previewRect.isEmpty || previewRect.width() < 40 || previewRect.height() < 40) return false
        if (previewRect.height() > screenH * 0.62f) return false

        val cx = previewRect.centerX().toFloat().coerceIn(20f, screenW - 20f)
        val cy = previewRect.centerY().toFloat().coerceIn(20f, screenH - 20f)

        val path = Path().apply {
            moveTo(cx, cy)
            when {
                // Right-side floating thumbnail (Xiaomi HyperOS / MIUI) -> swipe right
                cx > screenW * 0.62f -> lineTo((screenW - 6f).coerceAtLeast(cx + 120f), cy)
                // Left-side card (Pixel / AOSP Android 12-16 Shelf / OxygenOS) -> swipe left
                cx < screenW * 0.42f -> lineTo(6f, cy)
                // Wide bottom toolbar (Samsung SmartCapture) -> swipe down
                cy > screenH * 0.60f -> lineTo(cx, (screenH - 6f).coerceAtLeast(cy + 140f))
                // Default -> swipe left
                else -> lineTo(6f, cy)
            }
        }

        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 70L))
            .build()

        return dispatchGesture(gesture, null, null)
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
            if (!r.isEmpty && r.width() > 60 && r.height() > 60 && r.height() < screenH * 0.6f && r.width() <= screenW) {
                return r
            }
        }
        for (i in 0 until node.childCount) {
            findPreviewCardBounds(node.getChild(i), screenW, screenH, depth + 1)?.let { return it }
        }
        return null
    }

    private fun triggerFastCaptureHandoff(app: ScreenshotApplication) {
        scope.launch {
            delay(220L)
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
