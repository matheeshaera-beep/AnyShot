package com.anyshot.app.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.view.Display
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.anyshot.app.ScreenshotApplication
import com.anyshot.rust.PrivilegeBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.anyshot.app.data.DeletionStrategy
import com.anyshot.app.data.ScreenshotEntity
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.lang.ref.WeakReference
import kotlin.coroutines.resume

/**
 * Multi-OEM AccessibilityService watchdog that:
 * 1) Automatically suppresses stock Android/OEM screenshot popups cleanly.
 * 2) Tracks the active foreground app package name (with zero polling) so AnyShot can
 *    tag each screenshot with its source app and apply Per-App Rules.
 */
class ScreenshotPopupSuppressorService : AccessibilityService() {

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var activeSweepJob: Job? = null
    private var fastHandoffJob: Job? = null
    private var lastVerifiedClearTime = 0L
    private var lastGestureDispatchTime = 0L

    companion object {
        private var instanceRef: WeakReference<ScreenshotPopupSuppressorService>? = null

        @Volatile
        var lastForegroundPackage: String? = null
            private set

        @Volatile
        var lastForegroundAppLabel: String? = null
            private set

        /**
         * Captures a silent screenshot with ZERO SystemUI popup and ZERO shutter sound:
         * 1. Android 11+ AccessibilityService.takeScreenshot() (no root needed) when connected.
         * 2. Gated Shizuku/Root screencap fallback ONLY if the user explicitly enabled Shizuku or Root.
         */
        suspend fun captureSilentScreenshot(context: Context): Long? {
            val appContext = context.applicationContext
            val app = appContext as? ScreenshotApplication ?: return null
            val now = System.currentTimeMillis()
            val fileName = "Screenshot_Silent_$now.png"
            val tmpFile = File(appContext.cacheDir, fileName)

            val captured = try {
                val svc = instanceRef?.get()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && svc != null) {
                    val bmp = suspendCancellableCoroutine<Bitmap?> { cont ->
                        runCatching {
                            svc.takeScreenshot(
                                Display.DEFAULT_DISPLAY,
                                appContext.mainExecutor,
                                object : TakeScreenshotCallback {
                                    override fun onSuccess(screenshot: ScreenshotResult) {
                                        val hwBmp = runCatching {
                                            Bitmap.wrapHardwareBuffer(screenshot.hardwareBuffer, screenshot.colorSpace)
                                                ?.copy(Bitmap.Config.ARGB_8888, false)
                                        }.getOrNull()
                                        runCatching { screenshot.hardwareBuffer.close() }
                                        if (cont.isActive) cont.resume(hwBmp)
                                    }

                                    override fun onFailure(errorCode: Int) {
                                        if (cont.isActive) cont.resume(null)
                                    }
                                }
                            )
                        }.onFailure {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                    if (bmp != null) {
                        withContext(Dispatchers.IO) {
                            FileOutputStream(tmpFile).use { fos ->
                                bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
                            }
                            if (!bmp.isRecycled) bmp.recycle()
                        }
                        tmpFile.exists() && tmpFile.length() > 0L
                    } else {
                        false
                    }
                } else {
                    withContext(Dispatchers.IO) {
                        PrivilegeBridge.captureScreenSilentlyViaPrivilege(appContext, tmpFile)
                    }
                }
            } catch (_: Throwable) {
                false
            }

            if (!captured) {
                runCatching { tmpFile.delete() }
                return null
            }

            return withContext(Dispatchers.IO) {
                try {
                    val fileSize = tmpFile.length()
                    val written = DeletionStrategy.writeFileBackToScreenshotsGallery(appContext, tmpFile, fileName)
                        ?: return@withContext null
                    val entity = ScreenshotEntity(
                        uriString = written.first,
                        filePath = written.second,
                        fileName = fileName,
                        capturedTime = now,
                        deletionTime = -1L,
                        status = "PENDING",
                        fileSizeBytes = fileSize,
                        sourcePackage = lastForegroundPackage,
                        sourceAppLabel = lastForegroundAppLabel
                    )
                    val id = app.repository.insertScreenshot(entity)
                    if (id > 0L) {
                        HudOverlayController.showHud(appContext, id)
                        id
                    } else null
                } finally {
                    runCatching { tmpFile.delete() }
                }
            }
        }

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

        private val IGNORED_FOREGROUND_PACKAGES = setOf(
            "com.android.systemui",
            "com.google.android.apps.nexuslauncher",
            "com.android.launcher",
            "com.android.launcher2",
            "com.android.launcher3",
            "com.sec.android.app.launcher",
            "com.miui.home",
            "com.oppo.launcher",
            "com.oneplus.launcher",
            "com.huawei.android.launcher",
            "com.hihonor.android.launcher",
            "com.asus.launcher",
            "com.motorola.launcher3",
            "com.nothing.launcher",
            "com.teslacoilsw.launcher",
            "ch.deletescape.lawnchair",
            "app.lawnchair",
            "com.microsoft.launcher",
            "bitpit.launcher",
            "com.android.settings.intelligence",
            "com.google.android.as",
            "com.google.android.permissioncontroller",
            "com.android.permissioncontroller"
        )

        private val IGNORED_FOREGROUND_KEYWORDS = listOf(
            "systemui",
            "nexuslauncher",
            "launcher",
            "trebuchet",
            "miui.home",
            "quickstep",
            "recents",
            "inputmethod",
            "gboard",
            "swiftkey",
            "samsung.honeyboard",
            "screenshot",
            "smartcapture",
            "permissioncontroller"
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

        @Volatile
        private var cachedHomeLauncherPkg: String? = null

        fun isIgnoredForegroundPackage(
            packageName: String,
            ownPackageName: String,
            defaultLauncherPackage: String? = null
        ): Boolean {
            val lower = packageName.trim().lowercase()
            if (lower.isBlank()) return true
            if (lower == ownPackageName.lowercase()) return true
            if (!defaultLauncherPackage.isNullOrBlank() && lower == defaultLauncherPackage.lowercase()) return true
            if (lower in IGNORED_FOREGROUND_PACKAGES) return true
            if (lower in SYSTEM_UI_PACKAGES) return true
            return IGNORED_FOREGROUND_KEYWORDS.any { lower.contains(it) }
        }

        private fun resolveDefaultLauncherPackage(context: Context): String? {
            cachedHomeLauncherPkg?.let { return it }
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val resolved = runCatching {
                context.packageManager.resolveActivity(homeIntent, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
                    ?.activityInfo?.packageName
            }.getOrNull()
            if (!resolved.isNullOrBlank() && resolved != "android") {
                cachedHomeLauncherPkg = resolved
            }
            return resolved
        }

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

        fun getLastForegroundApp(context: Context): Pair<String, String>? {
            val pkg = lastForegroundPackage ?: return null
            val defaultLauncher = resolveDefaultLauncherPackage(context)
            if (isIgnoredForegroundPackage(pkg, context.packageName, defaultLauncher)) return null
            val label = lastForegroundAppLabel ?: resolveAppLabel(context, pkg) ?: return null
            return pkg to label
        }

        fun resolveAppLabel(context: Context, packageName: String): String? {
            val defaultLauncher = resolveDefaultLauncherPackage(context)
            if (isIgnoredForegroundPackage(packageName, context.packageName, defaultLauncher)) {
                return null
            }
            return runCatching {
                val pm = context.packageManager
                val appInfo = pm.getApplicationInfo(packageName, 0)
                pm.getApplicationLabel(appInfo).toString().trim().takeIf { it.isNotBlank() && it != packageName }
            }.getOrNull()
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

        val rawPkg = event.packageName?.toString().orEmpty()
        val eventPkg = rawPkg.lowercase()

        // Track foreground user app on window state changes for per-app rules & source tagging
        val eventWinType = runCatching { event.source?.window?.type }.getOrNull()
        val isNonAppWindow = eventWinType != null && eventWinType != AccessibilityWindowInfo.TYPE_APPLICATION
        val defaultLauncher = resolveDefaultLauncherPackage(applicationContext)
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            !isNonAppWindow &&
            !isIgnoredForegroundPackage(rawPkg, packageName, defaultLauncher)
        ) {
            if (lastForegroundPackage != rawPkg) {
                val resolvedLabel = resolveAppLabel(applicationContext, rawPkg)
                if (!resolvedLabel.isNullOrBlank()) {
                    lastForegroundPackage = rawPkg
                    lastForegroundAppLabel = resolvedLabel
                }
            }
        }

        if (!settings.monitorArmed) return

        val shouldSuppress = settings.suppressSystemPopup
        if (!shouldSuppress && !settings.overlayEnabled) return

        val isWindowListEvent = event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED
        if (!isWindowListEvent && eventPkg.isNotEmpty() && !isCandidatePackage(eventPkg)) {
            return
        }

        if (System.currentTimeMillis() - lastVerifiedClearTime < 280L) return
        if (activeSweepJob?.isActive == true) return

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
        if (!settings.suppressSystemPopup) return
        // Strict single-engine mutual exclusion: if Root or Shizuku is enabled, NEVER run Accessibility swipe!
        if (settings.useRootAccess || settings.useShizukuAccess) return
        if (!forceRestart && activeSweepJob?.isActive == true) return

        activeSweepJob?.cancel()
        activeSweepJob = scope.launch {
            val scheduleMs = longArrayOf(0L, 25L, 55L, 95L, 140L)
            var dismissedAtLeastOnce = false

            for (attempt in scheduleMs.indices) {
                if (scheduleMs[attempt] > 0L) delay(scheduleMs[attempt])

                val target = findScreenshotOverlayWindow(aggressive = aggressive)
                if (target == null) {
                    if (dismissedAtLeastOnce) {
                        lastVerifiedClearTime = System.currentTimeMillis()
                        return@launch
                    }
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
                aggressive && isSystemUi && hasScreenshotEvidence && (isCompactOverlay || hasPreviewCard) -> true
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

        if (tryPerformActionDismiss(match.root) || tryClickDismissButton(match.root)) {
            return
        }

        val now = System.currentTimeMillis()
        if (now - lastGestureDispatchTime < 45L) return
        lastGestureDispatchTime = now

        val swiped = tryDirectionalSwipeDismiss(
            root = match.root,
            windowBounds = match.bounds,
            screenW = screenW,
            screenH = screenH,
            useAlternateDirection = attempt >= 2
        )
        val settings = (application as? ScreenshotApplication)?.userPreferences?.settings?.value
        if (settings?.useRootAccess == true) {
            val rect = findPreviewCardBounds(match.root, screenW, screenH) ?: match.bounds
            val cx = rect.centerX().coerceIn(24, screenW - 24)
            val cy = rect.centerY().coerceIn(24, screenH - 24)
            scope.launch(Dispatchers.IO) {
                PrivilegeBridge.dismissPreviewSwipePrivileged(applicationContext, cx, cy, 8, cy)
            }
        }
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
        if (text.contains("capture more") || text.contains("scrollshot") || text.contains("long screenshot")) {
            return true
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
                    cx > screenW * 0.58f -> lineTo((screenW - 4f).coerceAtLeast(cx + 150f), cy)
                    cx < screenW * 0.45f -> lineTo(4f, cy)
                    cy > screenH * 0.58f -> lineTo(cx, (screenH - 4f).coerceAtLeast(cy + 160f))
                    else -> lineTo(4f, cy)
                }
            } else {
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
            if (detected != null && detected.shouldShowHud) {
                val settings = app.userPreferences.settings.value
                val canOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                    Settings.canDrawOverlays(applicationContext)
                if (settings.overlayEnabled && canOverlay) {
                    HudOverlayController.showHud(applicationContext, detected.entity.id)
                } else {
                    ScreenshotMonitorService.postHeadsUpNotification(applicationContext, detected.entity)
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
