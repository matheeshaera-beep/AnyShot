package com.anyshot.app.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.anyshot.app.ScreenshotApplication
import com.anyshot.xposed.XposedHookStatus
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
 * Multi-OEM AccessibilityService watchdog that:
 * 1) Dismisses recognized screenshot previews without injecting touch events.
 * 2) Tracks the active foreground app package name (with zero polling) so AnyShot can
 *    tag each screenshot with its source app and apply Per-App Rules.
 */
class ScreenshotPopupSuppressorService : AccessibilityService() {

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var longCapture: Job? = null

    fun startLongCapture(shot: com.anyshot.app.data.ScreenshotEntity, layout: HudLayout) {
        if (Build.VERSION.SDK_INT < 30 || longCapture?.isActive == true) return
        longCapture = scope.launch {
            LongCaptureSession(this@ScreenshotPopupSuppressorService, shot, layout).run()
        }
    }

    private val previewBack = PreviewBackGuard()
    private var activeSweepJob: Job? = null
    private var fastHandoffJob: Job? = null
    private var mediaObserverJob: Job? = null
    private var mediaContentObserver: ContentObserver? = null
    private var lastWatcherAuditElapsedMs = 0L

    companion object {
        private const val WATCHER_AUDIT_INTERVAL_MS = 6L * 60L * 60L * 1000L
        private var instanceRef: WeakReference<ScreenshotPopupSuppressorService>? = null

        fun activeService(): ScreenshotPopupSuppressorService? = instanceRef?.get()

        @Volatile
        var lastForegroundPackage: String? = null
            private set

        @Volatile
        var lastForegroundAppLabel: String? = null
            private set

        /**
         * Unfiltered top visible window package (includes Settings, SystemUI, PermissionController,
         * Launchers, and AnyShot Activity — excludes only IME & accessibility overlays) so
         * OverlayManager can dynamically route between TYPE_APPLICATION_OVERLAY and TYPE_ACCESSIBILITY_OVERLAY.
         */
        @Volatile
        var lastVisibleWindowPackage: String? = null
            private set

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
            if (ScreenshotPopupPolicy.accepts(lower)) return true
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

        fun requestImmediateSweep() {
            instanceRef?.get()?.scheduleRetries()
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
        registerMediaObserver()
        auditWatcherIfNeeded(force = true)
    }

    private fun registerMediaObserver() {
        if (mediaContentObserver != null) return
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                val app = application as? ScreenshotApplication ?: return
                if (!app.userPreferences.settings.value.monitorArmed) return
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                if (pm != null && !pm.isInteractive) return
                triggerMediaObserverHandoff(app, uri)
            }
        }
        runCatching {
            contentResolver.registerContentObserver(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                true,
                observer
            )
            mediaContentObserver = observer
        }
    }

    private fun unregisterMediaObserver() {
        mediaObserverJob?.cancel()
        mediaObserverJob = null
        mediaContentObserver?.let { observer ->
            runCatching { contentResolver.unregisterContentObserver(observer) }
        }
        mediaContentObserver = null
    }

    private fun triggerMediaObserverHandoff(app: ScreenshotApplication, hintUri: Uri?) {
        if (mediaObserverJob?.isActive == true) return
        mediaObserverJob = scope.launch {
            val detected = ScreenshotDetector.detectAndRecordNewestScreenshot(
                context = applicationContext,
                repository = app.repository,
                userPreferences = app.userPreferences,
                hintUri = hintUri
            )
            if (detected != null && detected.shouldShowHud) {
                val settings = app.userPreferences.settings.value
                val canOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                    Settings.canDrawOverlays(applicationContext) ||
                    activeService() != null
                if (settings.overlayEnabled && canOverlay) {
                    HudOverlayController.showHudSuspending(applicationContext, detected.entity.id)
                } else {
                    ScreenshotMonitorService.postHeadsUpNotification(applicationContext, detected.entity)
                }
            }
        }
    }

    private fun auditWatcherIfNeeded(force: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (!force && lastWatcherAuditElapsedMs > 0L &&
            (now - lastWatcherAuditElapsedMs) < WATCHER_AUDIT_INTERVAL_MS
        ) {
            return
        }
        lastWatcherAuditElapsedMs = now
        val app = application as? ScreenshotApplication ?: return
        if (app.userPreferences.settings.value.monitorArmed &&
            !ZeroBatteryEngine.refreshArmedState(applicationContext)
        ) {
            ZeroBatteryEngine.armZeroBatteryWatcher(applicationContext)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val app = application as? ScreenshotApplication ?: return
        val settings = app.userPreferences.settings.value

        val rawPkg = event.packageName?.toString().orEmpty()
        val eventPkg = rawPkg.lowercase()

        // Track unfiltered top visible window for smart overlay-type routing
        val eventWinType = if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            runCatching { event.source?.window?.type }.getOrNull()
        } else null
        val isTransientHelperWin = eventWinType == AccessibilityWindowInfo.TYPE_INPUT_METHOD ||
            eventWinType == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            rawPkg.isNotBlank() &&
            !isTransientHelperWin &&
            !eventPkg.contains("inputmethod") &&
            !eventPkg.contains("keyboard") &&
            !eventPkg.contains("gboard")
        ) {
            lastVisibleWindowPackage = rawPkg
        }

        // Track foreground user app on window state changes for per-app rules & source tagging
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
        auditWatcherIfNeeded(force = false)

        if (!settings.suppressSystemPopup && !settings.overlayEnabled) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED &&
            !ScreenshotPopupPolicy.accepts(eventPkg)
        ) return

        // Act on the first event, without waiting for MediaStore or a second window scan.
        val suppress = settings.suppressSystemPopup && !XposedHookStatus.isHookActive()
        if (Build.VERSION.SDK_INT >= 28 &&
            event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) {
            if (event.windowChanges and AccessibilityEvent.WINDOWS_CHANGE_REMOVED != 0) {
                previewBack.removed(event.windowId)
                return
            } else if (event.windowChanges and AccessibilityEvent.WINDOWS_CHANGE_ADDED != 0) {
                previewBack.added(event.windowId, event.eventTime)
            } else {
                // Ignore window property/bounds/title churn (e.g. IME keyboard animations)
                // unless we are already tracking a fresh window opening or post-capture sweep.
                if (!previewBack.hasFresh(SystemClock.uptimeMillis()) && activeSweepJob?.isActive != true) {
                    return
                }
            }
        }

        // SystemUI emits high-frequency TYPE_WINDOW_CONTENT_CHANGED events (status bar clock,
        // battery, notifications, IME nav bar). Avoid blocking the main UI thread with Binder
        // window walks on routine SystemUI updates when no new window or screenshot sweep is active.
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            ScreenshotPopupPolicy.isSystemUi(eventPkg) &&
            !previewBack.hasFresh(SystemClock.uptimeMillis()) &&
            activeSweepJob?.isActive != true
        ) {
            val source = runCatching { event.source }.getOrNull() ?: return
            val sourceTarget = ScreenshotPopupPolicy.classify(
                eventPkg,
                source.viewIdResourceName,
                source.contentDescription
            )
            if (sourceTarget == ScreenshotPopupPolicy.Target.IGNORE) return
        }

        val result = inspectWindows(event.windowId, suppress)
        if (result == Result.NONE) return
        if (result == Result.DISMISSED) activeSweepJob?.cancel()
        else if (suppress) scheduleRetries()
        triggerFastCaptureHandoff(app)
    }

    private enum class Result { NONE, PREVIEW, DISMISSED }

    // Some devices expose the preview before its close control becomes actionable.
    private fun scheduleRetries() {
        if (activeSweepJob?.isActive == true || XposedHookStatus.isHookActive()) return
        val app = application as? ScreenshotApplication ?: return
        activeSweepJob = scope.launch {
            for (wait in longArrayOf(0, 16, 32, 64, 128)) {
                if (wait > 0) delay(wait)
                val settings = app.userPreferences.settings.value
                if (!settings.monitorArmed || !settings.suppressSystemPopup) break
                if (inspectWindows(-1, true) == Result.DISMISSED) break
            }
        }
    }

    private fun inspectWindows(windowId: Int, suppress: Boolean): Result {
        val nowUptime = SystemClock.uptimeMillis()
        for (window in runCatching { windows }.getOrNull() ?: return Result.NONE) {
            if (windowId >= 0 && window.id != windowId) continue
            if (window.type != AccessibilityWindowInfo.TYPE_SYSTEM &&
                window.type != AccessibilityWindowInfo.TYPE_APPLICATION
            ) continue
            val root = runCatching { window.root }.getOrNull() ?: continue
            val pkg = root.packageName?.toString() ?: continue
            if (!ScreenshotPopupPolicy.accepts(pkg)) continue

            // Fast cross-process view-ID lookup first: executes inside SystemUI/OEM process in
            // O(1) Binder calls instead of recursively walking 100+ nodes on AnyShot's main thread.
            if (ScreenshotPopupPolicy.isSystemUi(pkg)) {
                if (suppress) {
                    for (closeId in ScreenshotPopupPolicy.closeIds) {
                        val button = runCatching {
                            root.findAccessibilityNodeInfosByViewId("$pkg:id/$closeId").firstOrNull()
                        }.getOrNull() ?: continue
                        if (runCatching { tryDismissNode(button, ScreenshotPopupPolicy.Target.CLOSE) }.getOrDefault(false)) {
                            previewBack.removed(window.id)
                            return Result.DISMISSED
                        }
                    }
                }
                var foundPreview = false
                for (previewId in ScreenshotPopupPolicy.previewIds) {
                    val previewNode = runCatching {
                        root.findAccessibilityNodeInfosByViewId("$pkg:id/$previewId").firstOrNull()
                    }.getOrNull() ?: continue
                    if (previewNode.isVisibleToUser) {
                        if (!suppress) return Result.PREVIEW
                        foundPreview = true
                        if (runCatching { tryDismissNode(previewNode, ScreenshotPopupPolicy.Target.PREVIEW) }.getOrDefault(false)) {
                            previewBack.removed(window.id)
                            return Result.DISMISSED
                        }
                        break
                    }
                }
                if (foundPreview) {
                    if (suppress && pkg == "com.android.systemui" &&
                        runCatching { dismissFocusedPreview(window, root) }.getOrDefault(false)
                    ) return Result.DISMISSED
                    return Result.PREVIEW
                }
                // Only fall back to a deep tree walk on SystemUI if this window just opened
                // or a post-screenshot sweep is actively looking for a non-standard OEM close label.
                if (!previewBack.isFresh(window.id, nowUptime) && activeSweepJob?.isActive != true) {
                    continue
                }
            }

            val result = runCatching { inspectNode(root, pkg, suppress, 0) }.getOrDefault(Result.NONE)
            if (result == Result.DISMISSED) {
                previewBack.removed(window.id)
                return result
            }
            if (result == Result.PREVIEW && suppress && pkg == "com.android.systemui" &&
                runCatching { dismissFocusedPreview(window, root) }.getOrDefault(false)
            ) return Result.DISMISSED
            if (result != Result.NONE) return result
        }
        return Result.NONE
    }

    private fun tryDismissNode(node: AccessibilityNodeInfo, target: ScreenshotPopupPolicy.Target): Boolean {
        if (!node.isVisibleToUser || !node.isEnabled) return false
        val dismissable = node.isDismissable ||
            node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_DISMISS }
        if (dismissable && node.performAction(AccessibilityNodeInfo.ACTION_DISMISS)) {
            return true
        }
        return target == ScreenshotPopupPolicy.Target.CLOSE &&
            node.isClickable &&
            node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    // Back is global. Only use it once, during the opening of a verified Pixel shelf.
    // Never infer a target from the saved image, a timer, or the window title alone.
    private fun dismissFocusedPreview(window: AccessibilityWindowInfo, root: AccessibilityNodeInfo): Boolean {
        if (Build.VERSION.SDK_INT < 30 || window.type != AccessibilityWindowInfo.TYPE_SYSTEM ||
            window.displayId != 0 || !window.isFocused || !window.isActive ||
            !previewBack.isFresh(window.id, SystemClock.uptimeMillis())
        ) return false
        val preview = root.findAccessibilityNodeInfosByViewId("com.android.systemui:id/screenshot_preview")
            .singleOrNull() ?: return false
        if (!preview.isVisibleToUser || preview.windowId != window.id ||
            preview.packageName != "com.android.systemui" ||
            root.findAccessibilityNodeInfosByViewId("com.android.systemui:id/screenshot_static").size != 1
        ) return false

        // Recheck focus after the cross-process node lookups, immediately before Back.
        val active = rootInActiveWindow ?: return false
        if (active.packageName != "com.android.systemui" || active.windowId != window.id) return false
        val current = active.window ?: return false
        if (current.type != AccessibilityWindowInfo.TYPE_SYSTEM || current.displayId != 0 ||
            !previewBack.claim(current.id, SystemClock.uptimeMillis(), current.isFocused, current.isActive)
        ) return false
        return performGlobalAction(GLOBAL_ACTION_BACK)
    }

    private fun inspectNode(
        node: AccessibilityNodeInfo, pkg: String, suppress: Boolean, depth: Int
    ): Result {
        if (depth > 12 || node.packageName?.toString() != pkg) return Result.NONE
        val target = ScreenshotPopupPolicy.classify(pkg, node.viewIdResourceName, node.contentDescription)
        var found = Result.NONE
        if (target != ScreenshotPopupPolicy.Target.IGNORE && node.isVisibleToUser) {
            if (!suppress) return Result.PREVIEW
            found = Result.PREVIEW
            if (node.isEnabled) {
                val dismissable = node.isDismissable ||
                    node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_DISMISS }
                if (dismissable && node.performAction(AccessibilityNodeInfo.ACTION_DISMISS)) {
                    return Result.DISMISSED
                }
                if (target == ScreenshotPopupPolicy.Target.CLOSE && node.isClickable &&
                    node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                ) return Result.DISMISSED
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val result = inspectNode(child, pkg, suppress, depth + 1)
            if (result == Result.DISMISSED || (!suppress)) return result
            if (result == Result.PREVIEW) found = result
        }
        return found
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
                    Settings.canDrawOverlays(applicationContext) ||
                    activeService() != null
                if (settings.overlayEnabled && canOverlay) {
                    HudOverlayController.showHud(applicationContext, detected.entity.id)
                } else {
                    ScreenshotMonitorService.postHeadsUpNotification(applicationContext, detected.entity)
                }
            }
        }
    }

    override fun onInterrupt() { longCapture?.cancel() }

    override fun onUnbind(intent: Intent?): Boolean {
        longCapture?.cancel()
        _isServiceConnected.value = false
        activeSweepJob?.cancel()
        instanceRef?.clear()
        unregisterMediaObserver()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        _isServiceConnected.value = false
        activeSweepJob?.cancel()
        instanceRef?.clear()
        unregisterMediaObserver()
        scope.cancel()
        super.onDestroy()
    }
}
