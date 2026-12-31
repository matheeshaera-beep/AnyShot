package com.anyshot.app.service

import android.app.Dialog
import android.app.KeyguardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.view.WindowManager
import com.anyshot.app.R
import com.anyshot.app.data.AppSettings
import com.anyshot.app.data.AppThemeMode
import com.anyshot.app.data.HudBackdropStyle
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.data.ThumbnailCache
import com.anyshot.app.data.UserPreferences
import com.anyshot.app.ui.components.FloatingBarSlot
import com.anyshot.app.ui.components.FloatingBarStyleSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.function.Consumer
import kotlin.math.roundToInt

/**
 * Zero-Compose native Floating Screenshot Bar hosted in a bare non-floating PhoneWindow.
 *
 * Architectural guarantees:
 * - Zero Jetpack Compose / Material3 / LifecycleRegistry / ViewModelStore overhead (~5–15ms show, ~2–3MB RAM).
 * - All 120Hz RK4 spring physics, layout geometry, countdown, and gestures run in Rust (`hud_engine`).
 * - SurfaceFlinger live cross-window blur via visual `WindowContext` +
 *   post-attach `Window.setBackgroundBlurRadius()` + non-zero translucent `GradientDrawable`
 *   (never clobbered, never frozen-screenshot fallback, never transparent during drag).
 * - Smart dynamic overlay-type routing: `TYPE_APPLICATION_OVERLAY` for normal apps/launcher,
 *   switching automatically to `TYPE_ACCESSIBILITY_OVERLAY` over Lock Screen, Quick Settings & Settings.
 * - Explicit pixel `lp.width` / `lp.height` from Rust `HudLayout` (never clamped to default size).
 * - Zero idle CPU/battery wakeups once dismissed.
 */
class OverlayManager(
    private val context: Context,
    private val userPreferences: UserPreferences,
    private val onActionSelected: (ScreenshotEntity, action: OverlayAction) -> Unit,
    private val onOverlayFullyClosed: () -> Unit = {}
) {
    sealed class OverlayAction {
        data object KeepForever : OverlayAction()
        data class DeleteAfter(val minutes: Long) : OverlayAction()
        data class RunOcrAndQr(val onResult: (OcrOverlayFeedback) -> Unit) : OverlayAction()
        data object CopyImage : OverlayAction()
        data class OpenUrl(val url: String) : OverlayAction()
        data object Share : OverlayAction()
        data class MoveToTrash(val onResult: (Boolean) -> Unit) : OverlayAction()
        data object UndoTrash : OverlayAction()
        data object OpenViewer : OverlayAction()
        data object PinToScreen : OverlayAction()
        data class CaptureMore(val layout: HudLayout) : OverlayAction()
        data object OpenEditor : OverlayAction()
        data object OpenSmartRedact : OverlayAction()
        data object ShareAndBurn : OverlayAction()
        data object OpenReminder : OverlayAction()
        data object Dismiss : OverlayAction()
    }

    data class OcrOverlayFeedback(
        val success: Boolean,
        val summaryLabel: String,
        val autoBurned: Boolean = false
    )

    private data class SafeScreenMetrics(
        val screenWidth: Int,
        val screenHeight: Int,
        val safeLeft: Int,
        val safeTop: Int,
        val safeRight: Int,
        val safeBottom: Int,
        val density: Float
    )

    private val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
    private val bgScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val mainHandler = Handler(Looper.getMainLooper())

    private var overlayDialog: Dialog? = null
    private var hudView: NativeHudView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var pillBgDrawable: GradientDrawable? = null
    private var activeHostWm: WindowManager? = null
    private var crossWindowBlurListener: Consumer<Boolean>? = null
    private var displayListener: DisplayManager.DisplayListener? = null
    private var attachListener: View.OnAttachStateChangeListener? = null

    private var mediaLoadJob: Job? = null
    private var urlScanJob: Job? = null

    private var activeScreenshot: ScreenshotEntity? = null
    private var activeSlot: FloatingBarSlot = FloatingBarSlot.MAIN
    private var detectedActionableUrl: String? = null
    private var detectedActionableHost: String? = null
    private var deleting = false
    private var ocrSummaryText: String = "Copied"
    private var activeTimeoutMs: Long = 5_000L
    private var liveCrossWindowBlurEnabled: Boolean = false
    private var pendingExitAction: OverlayAction = OverlayAction.Dismiss
    private var isClosing: Boolean = false
    private var lastDisplayRotation: Int = -1

    fun isShowing(): Boolean = hudView != null || overlayDialog != null

    fun destroy() {
        dismissOverlay(notifyClosed = false)
        bgScope.cancel()
    }

    fun showOverlay(screenshot: ScreenshotEntity, verifiedOwner: String? = null): Boolean {
        deleting = false
        val settings = userPreferences.settings.value

        // Rapid-fire consecutive screenshot retargeting in-place — re-reads live scale/style/position!
        val existingView = hudView
        val existingDialog = overlayDialog
        if (existingView != null && existingDialog != null && !isClosing && existingDialog.isShowing) {
            activeScreenshot = screenshot
            activeSlot = FloatingBarSlot.MAIN
            detectedActionableUrl = null
            detectedActionableHost = null
            ocrSummaryText = "Copied"
            pendingExitAction = OverlayAction.Dismiss
            activeTimeoutMs = settings.hudTimeoutMillis.coerceAtLeast(0L)
            reconfigureLiveOverlay(resetCountdown = true)
            loadThumbnailAsync(screenshot)
            detectActionableUrlAsync(screenshot)
            return true
        }

        dismissOverlay(notifyClosed = false)
        isClosing = false
        activeScreenshot = screenshot
        activeSlot = FloatingBarSlot.MAIN
        detectedActionableUrl = null
        detectedActionableHost = null
        ocrSummaryText = "Copied"
        pendingExitAction = OverlayAction.Dismiss
        activeTimeoutMs = settings.hudTimeoutMillis.coerceAtLeast(0L)

        val defaultDisplay = displayManager.getDisplay(Display.DEFAULT_DISPLAY)
        lastDisplayRotation = defaultDisplay?.rotation ?: -1
        val canDrawOverlays = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
        val a11yService = ScreenshotPopupSuppressorService.activeService()
        val isKeyguardLocked = runCatching { keyguardManager?.isKeyguardLocked == true }.getOrDefault(false)
        val fgPkg = verifiedOwner ?: ScreenshotPopupSuppressorService.lastVisibleWindowPackage
            ?: ScreenshotPopupSuppressorService.lastForegroundPackage

        val primaryType = HudWindowRouteResolver.resolveOverlayType(
            canDrawOverlays = canDrawOverlays,
            hasA11yService = a11yService != null,
            isKeyguardLocked = isKeyguardLocked,
            foregroundPackage = fgPkg
        )
        if (primaryType == -1) {
            dismissOverlay(notifyClosed = true)
            return false
        }

        val styleSpec = FloatingBarStyleSpec.resolve(settings.hudBackdropStyle).withWindowStrength(settings.hudBlurStrength)
        val wantsBlur = styleSpec.windowBlurRadiusDp > 0.5f

        fun buildAndShow(overlayType: Int): Boolean {
            val targetCtx = resolveVisualHostContext(overlayType, defaultDisplay, a11yService)
            val targetWm = (targetCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager) ?: windowManager
            val metrics = resolveSafeScreenMetrics(targetCtx, targetWm)
            val isDark = resolveIsDark(targetCtx, settings.themeMode)

            liveCrossWindowBlurEnabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                wantsBlur &&
                runCatching { targetWm.isCrossWindowBlurEnabled }.getOrDefault(false)

            hudView?.release()
            val view = NativeHudView(
                context = targetCtx,
                callbacks = object : NativeHudView.Callbacks {
                    override fun onWindowPositionUpdate(x: Int, y: Int) {
                        applyWindowPosition(x, y)
                    }

                    override fun onActionTap(actionId: Int) {
                        handleHudTapAction(actionId)
                    }

                    override fun onCommitCustomPosition(normX: Float, normY: Float) {
                        userPreferences.setHudCustomPosition(normX, normY)
                    }

                    override fun onExitFinished() {
                        val shot = activeScreenshot
                        val act = pendingExitAction
                        dismissOverlay(notifyClosed = true)
                        if (shot != null && act != OverlayAction.Dismiss) {
                            onActionSelected(shot, act)
                        }
                    }
                }
            )
            applyPaletteToView(view, targetCtx, isDark)

            val initialParams = buildLayoutParams(settings, metrics, view)
            val layout = view.bindSession(
                params = initialParams,
                style = settings.hudBackdropStyle,
                locked = settings.hudPositionLocked,
                timeoutMs = activeTimeoutMs,
                defaultTimerMins = settings.defaultAutoDeleteMinutes,
                ocrText = ocrSummaryText,
                urlHost = detectedActionableHost
            )

            val veilColor = resolveCurrentVeilArgb(targetCtx, styleSpec, isDark, liveCrossWindowBlurEnabled)
            val bgDrawable = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = layout.pillCornerPx
                setColor(veilColor)
            }
            pillBgDrawable = bgDrawable
            hudView = view
            activeHostWm = targetWm

            val themed = ContextThemeWrapper(targetCtx, R.style.Theme_AnyShot_OverlayDialog)
            val dlg = Dialog(themed, R.style.Theme_AnyShot_OverlayDialog).apply {
                requestWindowFeature(Window.FEATURE_NO_TITLE)
                setCancelable(false)
                setCanceledOnTouchOutside(false)
                setContentView(
                    view,
                    ViewGroup.LayoutParams(
                        layout.pillWidthPx.roundToInt().coerceAtLeast(1),
                        layout.pillHeightPx.roundToInt().coerceAtLeast(1)
                    )
                )
            }
            val win = dlg.window ?: return false
            win.setType(overlayType)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                win.setDecorFitsSystemWindows(false)
            }
            win.clearFlags(
                WindowManager.LayoutParams.FLAG_DIM_BEHIND or
                    WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR or
                    WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS
            )
            win.setDimAmount(0f)
            win.setBackgroundDrawable(bgDrawable)

            val padOff = (44f * metrics.density).roundToInt()
            val startX = if (settings.hudPosition.isVertical) metrics.screenWidth + padOff else layout.restX.roundToInt()
            val startY = when {
                settings.hudPosition == com.anyshot.app.data.HudPosition.TOP_ISLAND ->
                    -(layout.pillHeightPx.roundToInt() + padOff)
                settings.hudPosition.isVertical -> layout.restY.roundToInt()
                else -> metrics.screenHeight + layout.pillHeightPx.roundToInt() + padOff
            }

            @Suppress("DEPRECATION")
            val flagsMask = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED

            val clearedMask = WindowManager.LayoutParams.FLAG_DIM_BEHIND or
                WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR or
                WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS

            val lp = win.attributes.apply {
                type = overlayType
                flags = (flags and clearedMask.inv()) or flagsMask
                format = PixelFormat.TRANSLUCENT
                width = layout.pillWidthPx.roundToInt().coerceAtLeast(1)
                height = layout.pillHeightPx.roundToInt().coerceAtLeast(1)
                gravity = Gravity.TOP or Gravity.START
                x = startX
                y = startY
                dimAmount = 0f
                // Keep WindowManager lp.alpha = 1f permanently so SurfaceFlinger never drops live blur
                alpha = 1f
                windowAnimations = 0
            }
            win.attributes = lp
            layoutParams = lp
            overlayDialog = dlg
            activeHostWm = targetWm

            // Apply Window.setBackgroundBlurRadius AFTER DecorView attaches to ViewRootImpl
            // so BackgroundBlurDrawable registers its SurfaceFlinger blur region cleanly.
            val decor = win.decorView
            val onAttach = object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val blurActive = wantsBlur &&
                            runCatching { targetWm.isCrossWindowBlurEnabled }.getOrDefault(false)
                        liveCrossWindowBlurEnabled = blurActive
                        applyWindowBlurInPlace(win, targetCtx, styleSpec, isDark, metrics.density, blurActive)
                        registerCrossWindowBlurListener(targetCtx, targetWm, win)
                    }
                }

                override fun onViewDetachedFromWindow(v: View) = Unit
            }
            attachListener = onAttach
            decor.addOnAttachStateChangeListener(onAttach)

            return runCatching {
                dlg.show()
                true
            }.getOrDefault(false)
        }

        var shown = buildAndShow(primaryType)
        if (!shown) {
            runCatching { overlayDialog?.dismiss() }
            overlayDialog = null
            // Attempt alternate overlay route if available with fresh context/view
            val altType = if (primaryType == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY && canDrawOverlays) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_PHONE
                }
            } else if (primaryType != WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY && a11yService != null) {
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            } else -1

            if (altType != -1) {
                shown = buildAndShow(altType)
            }
        }

        if (!shown) {
            dismissOverlay(notifyClosed = true)
            return false
        }

        registerOrientationListener()
        loadThumbnailAsync(screenshot)
        detectActionableUrlAsync(screenshot)
        return true
    }

    private fun resolveVisualHostContext(
        overlayType: Int,
        defaultDisplay: Display?,
        a11yService: ScreenshotPopupSuppressorService?
    ): Context {
        if (overlayType == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY && a11yService != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && defaultDisplay != null) {
                return runCatching {
                    a11yService.createWindowContext(defaultDisplay, overlayType, null)
                }.getOrDefault(a11yService)
            }
            return a11yService
        }
        if (defaultDisplay != null) {
            val displayCtx = runCatching { context.createDisplayContext(defaultDisplay) }.getOrDefault(context)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                return runCatching { displayCtx.createWindowContext(overlayType, null) }.getOrDefault(displayCtx)
            }
            return displayCtx
        }
        return context
    }

    private fun registerCrossWindowBlurListener(hostCtx: Context, targetWm: WindowManager, win: Window) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        crossWindowBlurListener?.let { prev ->
            runCatching { targetWm.removeCrossWindowBlurEnabledListener(prev) }
        }
        val listener = Consumer<Boolean> { enabled ->
            mainHandler.post {
                if (isClosing || overlayDialog?.window !== win) return@post
                val settings = userPreferences.settings.value
                val spec = FloatingBarStyleSpec.resolve(settings.hudBackdropStyle).withWindowStrength(settings.hudBlurStrength)
                val isDark = resolveIsDark(hostCtx, settings.themeMode)
                val metrics = resolveSafeScreenMetrics(hostCtx, targetWm)
                val active = enabled && spec.windowBlurRadiusDp > 0.5f
                liveCrossWindowBlurEnabled = active
                applyWindowBlurInPlace(win, hostCtx, spec, isDark, metrics.density, active)
            }
        }
        crossWindowBlurListener = listener
        runCatching { targetWm.addCrossWindowBlurEnabledListener(context.mainExecutor, listener) }
    }

    private fun applyWindowBlurInPlace(
        win: Window,
        hostCtx: Context,
        spec: FloatingBarStyleSpec,
        isDark: Boolean,
        density: Float,
        blurActive: Boolean
    ) {
        // Update GradientDrawable color in-place — NEVER call win.setBackgroundDrawable again
        // after attach so DecorView's BackgroundBlurDrawable wrapper is never clobbered.
        val veilArgb = resolveCurrentVeilArgb(hostCtx, spec, isDark, blurActive)
        pillBgDrawable?.setColor(veilArgb)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val blurPx = if (blurActive && spec.windowBlurRadiusDp > 0.5f) {
                (spec.windowBlurRadiusDp * density).roundToInt().coerceIn(1, 96)
            } else {
                0
            }
            runCatching { win.setBackgroundBlurRadius(blurPx) }
                .onFailure { Log.w("AnyShotOverlay", "setBackgroundBlurRadius($blurPx) failed: ${it.message}") }
        }
    }

    private fun registerOrientationListener() {
        unregisterOrientationListener()
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                if (displayId != Display.DEFAULT_DISPLAY || isClosing) return
                val rot = displayManager.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: return
                if (rot != lastDisplayRotation) {
                    lastDisplayRotation = rot
                    mainHandler.post {
                        if (!isClosing && hudView != null) {
                            reconfigureLiveOverlay(resetCountdown = false)
                        }
                    }
                }
            }
        }
        displayListener = listener
        runCatching { displayManager.registerDisplayListener(listener, mainHandler) }
    }

    private fun unregisterOrientationListener() {
        displayListener?.let { l -> runCatching { displayManager.unregisterDisplayListener(l) } }
        displayListener = null
    }

    private fun reconfigureLiveOverlay(resetCountdown: Boolean) {
        val view = hudView ?: return
        val dlg = overlayDialog ?: return
        val win = dlg.window ?: return
        val hostCtx = view.context
        val targetWm = activeHostWm ?: windowManager
        val settings = userPreferences.settings.value
        val metrics = resolveSafeScreenMetrics(hostCtx, targetWm)
        val isDark = resolveIsDark(hostCtx, settings.themeMode)
        val spec = FloatingBarStyleSpec.resolve(settings.hudBackdropStyle).withWindowStrength(settings.hudBlurStrength)

        applyPaletteToView(view, hostCtx, isDark)
        val params = buildLayoutParams(settings, metrics, view)
        val layout = view.reconfigureSession(
            params = params,
            style = settings.hudBackdropStyle,
            locked = settings.hudPositionLocked,
            timeoutMs = activeTimeoutMs,
            resetCountdown = resetCountdown,
            defaultTimerMins = settings.defaultAutoDeleteMinutes,
            ocrText = ocrSummaryText,
            urlHost = detectedActionableHost
        )

        val newW = layout.pillWidthPx.roundToInt().coerceAtLeast(1)
        val newH = layout.pillHeightPx.roundToInt().coerceAtLeast(1)
        pillBgDrawable?.cornerRadius = layout.pillCornerPx

        val lp = layoutParams
        if (lp != null && (lp.width != newW || lp.height != newH)) {
            lp.width = newW
            lp.height = newH
            lp.alpha = 1f
            view.layoutParams = view.layoutParams?.apply {
                width = newW
                height = newH
            } ?: ViewGroup.LayoutParams(newW, newH)
            runCatching { win.setLayout(newW, newH) }
            view.requestLayout()
        }

        val blurActive = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            spec.windowBlurRadiusDp > 0.5f &&
            runCatching { targetWm.isCrossWindowBlurEnabled }.getOrDefault(false)
        liveCrossWindowBlurEnabled = blurActive
        applyWindowBlurInPlace(win, hostCtx, spec, isDark, metrics.density, blurActive)
    }

    private fun applyWindowPosition(x: Int, y: Int) {
        val win = overlayDialog?.window ?: return
        val lp = layoutParams ?: return
        if (lp.x == x && lp.y == y) return
        lp.x = x
        lp.y = y
        lp.alpha = 1f
        runCatching { win.attributes = lp }
    }

    private fun buildLayoutParams(
        settings: AppSettings,
        metrics: SafeScreenMetrics,
        view: NativeHudView,
        slot: FloatingBarSlot = activeSlot
    ): HudLayoutParams {
        val scale = settings.hudScale.coerceIn(UserPreferences.MIN_HUD_SCALE, UserPreferences.MAX_HUD_SCALE)
        val auxWidth = when {
            slot == FloatingBarSlot.OCR_RESULT -> view.measureLabelWidthPx(ocrSummaryText, scale)
            slot == FloatingBarSlot.MAIN && !detectedActionableHost.isNullOrBlank() ->
                view.measureLabelWidthPx(detectedActionableHost!!, scale) + (18f * scale * metrics.density)
            else -> 0f
        }
        return HudLayoutParams(
            isVertical = settings.hudPosition.isVertical,
            scale = scale,
            density = metrics.density,
            slot = slot,
            hasActionableUrl = !detectedActionableUrl.isNullOrBlank(),
            screenW = metrics.screenWidth,
            screenH = metrics.screenHeight,
            safeLeft = metrics.safeLeft,
            safeTop = metrics.safeTop,
            safeRight = metrics.safeRight,
            safeBottom = metrics.safeBottom,
            preset = settings.hudPosition,
            hasCustomPos = settings.hasCustomHudPosition,
            normX = settings.hudPosX.coerceIn(0f, 1f),
            normY = settings.hudPosY.coerceIn(0f, 1f),
            auxLabelWidthPx = auxWidth
        )
    }

    private fun handleHudTapAction(actionId: Int) {
        if (isClosing || deleting) return
        val shot = activeScreenshot ?: return
        val curSettings = userPreferences.settings.value

        fun exitWith(action: OverlayAction) {
            isClosing = true
            pendingExitAction = action
            hudView?.startExit(NativeHudLayout.DISMISS_NONE)
        }

        when (actionId) {
            NativeHudLayout.ACTION_THUMBNAIL -> exitWith(OverlayAction.OpenViewer)
            NativeHudLayout.ACTION_KEEP -> exitWith(OverlayAction.KeepForever)
            NativeHudLayout.ACTION_TIMER -> {
                activeSlot = FloatingBarSlot.TIMER
                hudView?.setPaused(true)
                reconfigureLiveOverlay(resetCountdown = false)
            }
            NativeHudLayout.ACTION_CAPTURE_MORE -> {
                val view = hudView ?: return
                val metrics = resolveSafeScreenMetrics(view.context, activeHostWm ?: windowManager)
                val params = buildLayoutParams(curSettings, metrics, view, FloatingBarSlot.MAIN)
                exitWith(OverlayAction.CaptureMore(NativeHudLayout.computeLayout(params)))
            }
            NativeHudLayout.ACTION_EDIT -> exitWith(OverlayAction.OpenEditor)
            NativeHudLayout.ACTION_COPY_IMAGE -> exitWith(OverlayAction.CopyImage)
            NativeHudLayout.ACTION_SHARE -> exitWith(OverlayAction.Share)
            NativeHudLayout.ACTION_DELETE -> {
                deleting = true
                hudView?.setPaused(true)
                val finishDelete: (Boolean) -> Unit = { canUndo ->
                    if (activeScreenshot?.id == shot.id && !isClosing) {
                        deleting = false
                        hudView?.setPaused(false)
                        if (canUndo) {
                            activeSlot = FloatingBarSlot.UNDO_TRASH
                            activeTimeoutMs = 1_400L
                            reconfigureLiveOverlay(resetCountdown = true)
                        } else {
                            exitWith(OverlayAction.Dismiss)
                        }
                    }
                }
                if (shot.id < 0) finishDelete(true)
                else onActionSelected(shot, OverlayAction.MoveToTrash(finishDelete))
            }
            NativeHudLayout.ACTION_MORE -> {
                activeSlot = FloatingBarSlot.MORE
                hudView?.setPaused(true)
                reconfigureLiveOverlay(resetCountdown = false)
            }
            NativeHudLayout.ACTION_BACK,
            NativeHudLayout.ACTION_OCR_LABEL -> {
                val fromOcr = activeSlot == FloatingBarSlot.OCR_RESULT
                activeSlot = FloatingBarSlot.MAIN
                activeTimeoutMs = curSettings.hudTimeoutMillis.coerceAtLeast(0L)
                hudView?.setPaused(false)
                reconfigureLiveOverlay(resetCountdown = fromOcr)
            }
            NativeHudLayout.ACTION_TIMER_1M -> exitWith(OverlayAction.DeleteAfter(1L))
            NativeHudLayout.ACTION_TIMER_5M -> exitWith(OverlayAction.DeleteAfter(5L))
            NativeHudLayout.ACTION_TIMER_15M -> exitWith(OverlayAction.DeleteAfter(15L))
            NativeHudLayout.ACTION_TIMER_1H -> exitWith(OverlayAction.DeleteAfter(60L))
            NativeHudLayout.ACTION_TIMER_24H -> exitWith(OverlayAction.DeleteAfter(1440L))
            NativeHudLayout.ACTION_OCR -> {
                hudView?.setPaused(true)
                onActionSelected(shot, OverlayAction.RunOcrAndQr { feedback ->
                    mainHandler.post {
                        if (isClosing) return@post
                        if (feedback.autoBurned) {
                            exitWith(OverlayAction.Dismiss)
                        } else {
                            ocrSummaryText = feedback.summaryLabel
                            activeSlot = FloatingBarSlot.OCR_RESULT
                            activeTimeoutMs = 3_500L
                            hudView?.setPaused(false)
                            reconfigureLiveOverlay(resetCountdown = true)
                        }
                    }
                })
            }
            NativeHudLayout.ACTION_PIN -> exitWith(OverlayAction.PinToScreen)
            NativeHudLayout.ACTION_REDACT -> exitWith(OverlayAction.OpenSmartRedact)
            NativeHudLayout.ACTION_SHARE_BURN -> exitWith(OverlayAction.ShareAndBurn)
            NativeHudLayout.ACTION_REMINDER -> exitWith(OverlayAction.OpenReminder)
            NativeHudLayout.ACTION_UNDO_TRASH -> {
                onActionSelected(shot, OverlayAction.UndoTrash)
                activeSlot = FloatingBarSlot.MAIN
                activeTimeoutMs = curSettings.hudTimeoutMillis.coerceAtLeast(0L)
                hudView?.setPaused(false)
                reconfigureLiveOverlay(resetCountdown = true)
            }
            NativeHudLayout.ACTION_OPEN_SITE -> {
                val url = detectedActionableUrl ?: return
                exitWith(OverlayAction.OpenUrl(url))
            }
        }
    }

    private fun detectActionableUrlAsync(screenshot: ScreenshotEntity) {
        urlScanJob?.cancel()
        if (screenshot.id < 0L || (screenshot.uriString.isBlank() && screenshot.filePath.isBlank())) return
        urlScanJob = bgScope.launch {
            val url = OcrAndBarcodeEngine.detectFirstActionableUrl(context, screenshot)
            if (url != null) {
                val host = OcrAndBarcodeEngine.extractCleanHost(url)
                withContext(Dispatchers.Main) {
                    if (hudView != null && !isClosing && activeScreenshot?.id == screenshot.id) {
                        detectedActionableUrl = url
                        detectedActionableHost = host
                        if (activeSlot == FloatingBarSlot.MAIN) {
                            reconfigureLiveOverlay(resetCountdown = false)
                        }
                    }
                }
            }
        }
    }

    private fun loadThumbnailAsync(screenshot: ScreenshotEntity) {
        mediaLoadJob?.cancel()
        if (screenshot.uriString.isBlank() && screenshot.filePath.isBlank()) return
        mediaLoadJob = bgScope.launch {
            for (attempt in 0 until 3) {
                val thumb = ThumbnailCache.loadBitmapFast(
                    context = context,
                    uriString = screenshot.uriString,
                    filePath = screenshot.filePath,
                    reqWidth = 200,
                    reqHeight = 200
                )
                if (thumb != null) {
                    withContext(Dispatchers.Main) {
                        if (hudView != null && !isClosing && activeScreenshot?.id == screenshot.id) {
                            hudView?.setThumbnail(thumb)
                        }
                    }
                    break
                }
                delay(65L)
            }
        }
    }

    fun dismissOverlay(notifyClosed: Boolean = true) {
        mediaLoadJob?.cancel()
        mediaLoadJob = null
        urlScanJob?.cancel()
        urlScanJob = null
        mainHandler.removeCallbacksAndMessages(null)
        unregisterOrientationListener()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            crossWindowBlurListener?.let { listener ->
                val targetWm = activeHostWm ?: windowManager
                runCatching { targetWm.removeCrossWindowBlurEnabledListener(listener) }
            }
        }
        crossWindowBlurListener = null

        val dlg = overlayDialog
        val attach = attachListener
        if (dlg != null && attach != null) {
            runCatching { dlg.window?.decorView?.removeOnAttachStateChangeListener(attach) }
        }
        attachListener = null
        overlayDialog = null

        hudView?.release()
        hudView = null
        layoutParams = null
        pillBgDrawable = null
        activeHostWm = null
        activeScreenshot = null
        detectedActionableUrl = null
        detectedActionableHost = null
        pendingExitAction = OverlayAction.Dismiss
        isClosing = false
        liveCrossWindowBlurEnabled = false

        if (dlg != null) {
            runCatching { dlg.dismiss() }
        }

        if (notifyClosed) {
            onOverlayFullyClosed()
        }
    }

    private fun resolveIsDark(hostCtx: Context, mode: AppThemeMode): Boolean = when (mode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> {
            val uiMode = hostCtx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            uiMode == Configuration.UI_MODE_NIGHT_YES
        }
    }

    private fun resolveAccentContainerArgb(hostCtx: Context, isDark: Boolean): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val resId = if (isDark) android.R.color.system_accent1_700 else android.R.color.system_accent1_100
            return runCatching { hostCtx.getColor(resId) }.getOrDefault(if (isDark) 0xFF1A3A6E.toInt() else 0xFFD8E6FF.toInt())
        }
        return if (isDark) 0xFF1A3A6E.toInt() else 0xFFD8E6FF.toInt()
    }

    private fun resolveAccentArgb(hostCtx: Context, isDark: Boolean): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val resId = if (isDark) android.R.color.system_accent1_200 else android.R.color.system_accent1_600
            return runCatching { hostCtx.getColor(resId) }.getOrDefault(if (isDark) 0xFFA8C7FA.toInt() else 0xFF2563EB.toInt())
        }
        return if (isDark) 0xFFA8C7FA.toInt() else 0xFF2563EB.toInt()
    }

    private fun resolveCurrentVeilArgb(
        hostCtx: Context,
        spec: FloatingBarStyleSpec,
        isDark: Boolean,
        liveBlurEnabled: Boolean
    ): Int {
        val solidSurface = if (isDark) 0xFF141418.toInt() else 0xFFE4E9F4.toInt()
        return HudWindowVisuals.resolveVeilArgb(
            spec = spec,
            isDark = isDark,
            liveBlurEnabled = liveBlurEnabled,
            accentContainerArgb = resolveAccentContainerArgb(hostCtx, isDark),
            solidSurfaceArgb = solidSurface
        )
    }

    private fun applyPaletteToView(view: NativeHudView, hostCtx: Context, isDark: Boolean) {
        view.applyThemePalette(
            dark = isDark,
            accent = resolveAccentArgb(hostCtx, isDark),
            accentContainer = resolveAccentContainerArgb(hostCtx, isDark),
            outlineVariant = if (isDark) 0xFF2E3545.toInt() else 0xFFD2D8E6.toInt(),
            onSurface = if (isDark) 0xFFF0F2F8.toInt() else 0xFF141821.toInt(),
            surfaceHighest = if (isDark) 0xFF2E3545.toInt() else 0xFFD9E0EF.toInt()
        )
    }

    private fun resolveSafeScreenMetrics(hostCtx: Context, targetWm: WindowManager): SafeScreenMetrics {
        val density = hostCtx.resources.displayMetrics.density.coerceIn(0.75f, 6f)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val wmMetrics = targetWm.currentWindowMetrics
            val bounds: Rect = wmMetrics.bounds
            val insets = wmMetrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            )
            SafeScreenMetrics(
                screenWidth = bounds.width().coerceAtLeast(1),
                screenHeight = bounds.height().coerceAtLeast(1),
                safeLeft = insets.left,
                safeTop = insets.top,
                safeRight = (bounds.width() - insets.right).coerceAtLeast(insets.left + 1),
                safeBottom = (bounds.height() - insets.bottom).coerceAtLeast(insets.top + 1),
                density = density
            )
        } else {
            val dm = hostCtx.resources.displayMetrics
            SafeScreenMetrics(
                screenWidth = dm.widthPixels.coerceAtLeast(1),
                screenHeight = dm.heightPixels.coerceAtLeast(1),
                safeLeft = 0,
                safeTop = (28f * density).roundToInt(),
                safeRight = dm.widthPixels.coerceAtLeast(1),
                safeBottom = (dm.heightPixels - (48f * density).roundToInt()).coerceAtLeast(1),
                density = density
            )
        }
    }
}
