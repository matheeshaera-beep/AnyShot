package com.anyshot.app.service

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.ContextThemeWrapper
import android.view.Window
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.PixelFormat
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.SoundEffectConstants
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import com.anyshot.app.R
import java.util.function.Consumer
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.anyshot.app.data.HudBackdropStyle
import com.anyshot.app.data.HudPosition
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.data.ThumbnailCache
import com.anyshot.app.data.UserPreferences
import com.anyshot.app.ui.components.FloatingBarDismissDirection
import com.anyshot.app.ui.components.FloatingBarGestureArbitrator
import com.anyshot.app.ui.components.FloatingBarPill
import com.anyshot.app.ui.components.FloatingBarSlot
import com.anyshot.app.ui.components.FloatingBarStyleSpec
import com.anyshot.app.ui.theme.AnyShotTheme
import com.anyshot.rust.AnyShotNative
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Single-window Jetpack Compose-hosted Floating Screenshot Bar.
 *
 * Architectural guarantees:
 * - ONE WindowManager window with FLAG_LAYOUT_NO_LIMITS (zero ghost panels, zero clipping walls).
 * - Enables real OS-level WindowManager.LayoutParams.FLAG_BLUR_BEHIND + blurBehindRadius on Android 12+
 *   so live desktop/app blur works immediately (including during drag & live preview).
 * - Renders FloatingBarPill using the exact same cached LiquidGlass.kt AGSL engine as the bottom tabs.
 * - Samples backdrop luminance via Rust (AnyShotNative.safeMeanLuminanceRgba) for adaptive contrast.
 * - Calm, low-overshoot cubic-out glass physics (zero bouncy visual glitches).
 * - Zero idle CPU/battery wakeups once dismissed (Lifecycle.State.DESTROYED + viewModelStore.clear()).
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
        data object MoveToTrash : OverlayAction()
        data object UndoTrash : OverlayAction()
        data object OpenViewer : OverlayAction()
        data object PinToScreen : OverlayAction()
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
        val safeBottom: Int
    )

    private class OverlayLifecycleOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
        private val lifecycleRegistry = LifecycleRegistry(this)
        private val savedStateController = SavedStateRegistryController.create(this)
        override val viewModelStore = ViewModelStore()
        override val lifecycle: Lifecycle get() = lifecycleRegistry
        override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

        fun onCreate() {
            savedStateController.performAttach()
            savedStateController.performRestore(Bundle())
            lifecycleRegistry.currentState = Lifecycle.State.CREATED
            lifecycleRegistry.currentState = Lifecycle.State.STARTED
            lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        }

        fun onDestroy() {
            runCatching { lifecycleRegistry.currentState = Lifecycle.State.DESTROYED }
            runCatching { viewModelStore.clear() }
        }
    }

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val bgScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val mainHandler = Handler(Looper.getMainLooper())
    private val calmGlassInterpolator = PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f)

    private var overlayDialog: Dialog? = null
    private var blurBoundsDrawable: GradientDrawable? = null
    private var crossWindowBlurListener: Consumer<Boolean>? = null
    private var blurListenerWm: WindowManager? = null
    private var rootHost: FrameLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null
    private var mediaLoadJob: Job? = null
    private var urlScanJob: Job? = null
    private var activeAnimator: ValueAnimator? = null
    private var isClosing = false
    private var lastBlurSyncW = -1
    private var lastBlurSyncH = -1
    private var lastBlurSyncCornerPx = -1f

    // Reactive Compose state for single-window rapid-fire retargeting (no window teardown/flicker)
    private var activeScreenshot by mutableStateOf<ScreenshotEntity?>(null)
    private var activeThumbnail by mutableStateOf<ImageBitmap?>(null)
    private var activeBackdropBitmap by mutableStateOf<Bitmap?>(null)
    private var detectedActionableUrl by mutableStateOf<String?>(null)
    private var activeSlot by mutableStateOf(FloatingBarSlot.MAIN)
    private var ocrSummaryText by mutableStateOf("Copied")
    private var isPaused by mutableStateOf(false)
    private var isRepositioning by mutableStateOf(false)
    private var isDraggingOrMoving by mutableStateOf(false)
    private var overlayContentAlpha by mutableFloatStateOf(0f)
    private var enterTranslationX by mutableFloatStateOf(0f)
    private var enterTranslationY by mutableFloatStateOf(0f)
    private var liveCrossWindowBlurEnabled by mutableStateOf(false)
    private var countdownResetToken by mutableIntStateOf(0)
    private var activeTimeoutMs by mutableLongStateOf(5_000L)
    private var liveWinX by mutableIntStateOf(0)
    private var liveWinY by mutableIntStateOf(0)

    fun isShowing(): Boolean = rootHost != null || overlayDialog != null

    fun destroy() {
        dismissOverlay(notifyClosed = false)
        bgScope.cancel()
    }

    fun showOverlay(screenshot: ScreenshotEntity): Boolean {
        val settings = userPreferences.settings.value
        val existingHost = rootHost

        // Rapid-fire consecutive screenshot retargeting in-place (zero window flicker)
        if (existingHost != null && !isClosing && overlayDialog?.isShowing == true) {
            activeScreenshot = screenshot
            activeSlot = FloatingBarSlot.MAIN
            isPaused = false
            activeTimeoutMs = settings.hudTimeoutMillis.coerceAtLeast(0L)
            detectedActionableUrl = null
            countdownResetToken++
            loadThumbnailAndBackdrop(screenshot)
            detectActionableUrlAsync(screenshot)
            return true
        }

        dismissOverlay(notifyClosed = false)
        isClosing = false
        activeScreenshot = screenshot
        activeThumbnail = null
        activeBackdropBitmap = null
        detectedActionableUrl = null
        activeSlot = FloatingBarSlot.MAIN
        ocrSummaryText = "Copied"
        isPaused = false
        isRepositioning = false
        isDraggingOrMoving = false
        overlayContentAlpha = 0f
        enterTranslationX = 0f
        enterTranslationY = 0f
        lastBlurSyncW = -1
        lastBlurSyncH = -1
        lastBlurSyncCornerPx = -1f
        activeTimeoutMs = settings.hudTimeoutMillis.coerceAtLeast(0L)
        countdownResetToken++

        val density = context.resources.displayMetrics.density
        val metrics = resolveSafeScreenMetrics(density)
        val hudPos = settings.hudPosition
        val isVertical = hudPos.isVertical
        val scale = settings.hudScale.coerceIn(UserPreferences.MIN_HUD_SCALE, UserPreferences.MAX_HUD_SCALE)
        val safeMargin = (10f * density).roundToInt()

        var measuredW = if (isVertical) (70f * density * scale).roundToInt() else (350f * density * scale).roundToInt()
        var measuredH = if (isVertical) (360f * density * scale).roundToInt() else (68f * density * scale).roundToInt()

        fun clampedXY(x: Int, y: Int): Pair<Int, Int> {
            val minX = metrics.safeLeft + safeMargin
            val maxX = (metrics.safeRight - safeMargin - measuredW).coerceAtLeast(minX)
            val minY = metrics.safeTop + safeMargin
            val maxY = (metrics.safeBottom - safeMargin - measuredH).coerceAtLeast(minY)
            return x.coerceIn(minX, maxX) to y.coerceIn(minY, maxY)
        }

        fun resolveRestXY(): Pair<Int, Int> {
            val minX = metrics.safeLeft + safeMargin
            val maxX = (metrics.safeRight - safeMargin - measuredW).coerceAtLeast(minX)
            val minY = metrics.safeTop + safeMargin
            val maxY = (metrics.safeBottom - safeMargin - measuredH).coerceAtLeast(minY)
            if (settings.hasCustomHudPosition) {
                val x = minX + (settings.hudPosX.coerceIn(0f, 1f) * (maxX - minX)).roundToInt()
                val y = minY + (settings.hudPosY.coerceIn(0f, 1f) * (maxY - minY)).roundToInt()
                return clampedXY(x, y)
            }
            return when (hudPos) {
                HudPosition.BOTTOM_DOCK -> clampedXY(minX + (maxX - minX) / 2, maxY - (4f * density).roundToInt())
                HudPosition.TOP_ISLAND -> clampedXY(minX + (maxX - minX) / 2, minY + (4f * density).roundToInt())
                HudPosition.RIGHT_VERTICAL -> clampedXY(maxX, minY + ((maxY - minY) * 0.58f).roundToInt())
            }
        }

        fun updateWindowPosition(x: Int, y: Int, contentAlpha: Float = 1f) {
            val win = overlayDialog?.window ?: return
            val lp = layoutParams ?: return
            lp.x = x
            lp.y = y
            // Always keep WindowManager lp.alpha = 1f so SurfaceFlinger never drops/flickers background blur
            lp.alpha = 1f
            overlayContentAlpha = contentAlpha.coerceIn(0f, 1f)
            liveWinX = x
            liveWinY = y
            runCatching { win.attributes = lp }
        }

        fun persistNormalizedPosition(x: Int, y: Int) {
            val minX = metrics.safeLeft + safeMargin
            val maxX = (metrics.safeRight - safeMargin - measuredW).coerceAtLeast(minX + 1)
            val minY = metrics.safeTop + safeMargin
            val maxY = (metrics.safeBottom - safeMargin - measuredH).coerceAtLeast(minY + 1)
            val normX = ((x - minX).toFloat() / (maxX - minX).toFloat()).coerceIn(0f, 1f)
            val normY = ((y - minY).toFloat() / (maxY - minY).toFloat()).coerceIn(0f, 1f)
            userPreferences.setHudCustomPosition(normX, normY)
        }

        fun animateOffScreenAndClose(direction: FloatingBarDismissDirection, action: OverlayAction) {
            if (isClosing) return
            isClosing = true
            activeAnimator?.cancel()

            val lp = layoutParams
            val startX = lp?.x ?: liveWinX
            val startY = lp?.y ?: liveWinY
            val padOff = (48f * density).roundToInt()
            val (endX, endY) = when (direction) {
                FloatingBarDismissDirection.LEFT -> (-measuredW - padOff) to startY
                FloatingBarDismissDirection.RIGHT -> (metrics.screenWidth + padOff) to startY
                FloatingBarDismissDirection.DOWN, FloatingBarDismissDirection.NONE -> {
                    if (hudPos == HudPosition.TOP_ISLAND && direction == FloatingBarDismissDirection.NONE) {
                        startX to (-measuredH - padOff)
                    } else if (hudPos == HudPosition.RIGHT_VERTICAL && direction == FloatingBarDismissDirection.NONE) {
                        (metrics.screenWidth + padOff) to startY
                    } else {
                        startX to (metrics.screenHeight + measuredH + padOff)
                    }
                }
            }

            activeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 210L
                interpolator = DecelerateInterpolator(1.5f)
                addUpdateListener { anim ->
                    val t = anim.animatedValue as Float
                    val nx = (startX + (endX - startX) * t).roundToInt()
                    val ny = (startY + (endY - startY) * t).roundToInt()
                    val a = if (t < 0.75f) 1f else (1f - (t - 0.75f) / 0.25f)
                    updateWindowPosition(nx, ny, a)
                }
                addListener(object : AnimatorListenerAdapter() {
                    private var wasCancelled = false
                    override fun onAnimationCancel(animation: Animator) {
                        wasCancelled = true
                    }
                    override fun onAnimationEnd(animation: Animator) {
                        if (wasCancelled) return
                        val shot = activeScreenshot
                        dismissOverlay(notifyClosed = true)
                        if (shot != null && action != OverlayAction.Dismiss) {
                            onActionSelected(shot, action)
                        }
                    }
                })
                start()
            }
        }

        val owner = OverlayLifecycleOwner()
        owner.onCreate()
        lifecycleOwner = owner

        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        var restX = 0
        var restY = 0
        var hasPositioned = false

        val styleSpec = FloatingBarStyleSpec.resolve(settings.hudBackdropStyle)
        val wantsWindowBlur = settings.hudBackdropStyle != HudBackdropStyle.SOLID &&
            styleSpec.effectiveBlurDp(1.0f) > 0.5f

        val gestureHost = object : FrameLayout(context) {
            private var downRawX = 0f
            private var downRawY = 0f
            private var startWinX = 0
            private var startWinY = 0
            private var isDragging = false
            private var isMoveMode = false
            private var isSwipeMode = false
            private var velocityTracker: VelocityTracker? = null

            private val longPressRunnable = Runnable {
                val locked = userPreferences.settings.value.hudPositionLocked
                if (FloatingBarGestureArbitrator.canEnterRepositionMode(locked, isSwipeMode)) {
                    isMoveMode = true
                    isDragging = true
                    isRepositioning = true
                    isDraggingOrMoving = true
                    isPaused = true
                    playSoundEffect(SoundEffectConstants.CLICK)
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                }
            }

            override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
                if (isClosing) return false
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        activeAnimator?.cancel()
                        downRawX = ev.rawX
                        downRawY = ev.rawY
                        startWinX = this@OverlayManager.layoutParams?.x ?: liveWinX
                        startWinY = this@OverlayManager.layoutParams?.y ?: liveWinY
                        isDragging = false
                        isMoveMode = false
                        isSwipeMode = false
                        isPaused = true
                        velocityTracker?.recycle()
                        velocityTracker = VelocityTracker.obtain().also { it.addMovement(ev) }
                        if (!userPreferences.settings.value.hudPositionLocked) {
                            mainHandler.postDelayed(
                                longPressRunnable,
                                FloatingBarGestureArbitrator.LONG_PRESS_REPOSITION_MS
                            )
                        }
                    }
                    MotionEvent.ACTION_MOVE -> {
                        velocityTracker?.addMovement(ev)
                        val dx = ev.rawX - downRawX
                        val dy = ev.rawY - downRawY
                        if (!isMoveMode && !isSwipeMode && hypot(dx.toDouble(), dy.toDouble()) > touchSlop) {
                            mainHandler.removeCallbacks(longPressRunnable)
                            isSwipeMode = true
                            isDragging = true
                            isDraggingOrMoving = true
                            return true
                        }
                        if (isMoveMode) return true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        mainHandler.removeCallbacks(longPressRunnable)
                        if (!isDragging && activeSlot == FloatingBarSlot.MAIN) {
                            isPaused = false
                        }
                        velocityTracker?.recycle()
                        velocityTracker = null
                    }
                }
                return super.onInterceptTouchEvent(ev)
            }

            @SuppressLint("ClickableViewAccessibility")
            override fun onTouchEvent(event: MotionEvent): Boolean {
                velocityTracker?.addMovement(event)
                when (event.actionMasked) {
                    MotionEvent.ACTION_MOVE -> {
                        val rawDx = event.rawX - downRawX
                        val rawDy = event.rawY - downRawY
                        if (isMoveMode) {
                            val (cx, cy) = clampedXY(
                                (startWinX + rawDx).roundToInt(),
                                (startWinY + rawDy).roundToInt()
                            )
                            updateWindowPosition(cx, cy, 1f)
                            return true
                        }
                        if (isSwipeMode) {
                            val horizontalDominant = abs(rawDx) > abs(rawDy) * 1.1f
                            if (horizontalDominant) {
                                updateWindowPosition((startWinX + rawDx).roundToInt(), startWinY, 1f)
                            } else {
                                val effectiveDy = if (rawDy < 0f) {
                                    FloatingBarGestureArbitrator.computeUpwardRubberBandPx(rawDy, density)
                                } else {
                                    rawDy
                                }
                                updateWindowPosition(startWinX, (startWinY + effectiveDy).roundToInt(), 1f)
                            }
                            return true
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        mainHandler.removeCallbacks(longPressRunnable)
                        if (isMoveMode) {
                            isMoveMode = false
                            isDragging = false
                            isRepositioning = false
                            isDraggingOrMoving = false
                            val (cx, cy) = clampedXY(liveWinX, liveWinY)
                            restX = cx
                            restY = cy
                            updateWindowPosition(cx, cy, 1f)
                            persistNormalizedPosition(cx, cy)
                            isPaused = activeSlot != FloatingBarSlot.MAIN
                            velocityTracker?.recycle()
                            velocityTracker = null
                            return true
                        }
                        if (isSwipeMode) {
                            isSwipeMode = false
                            isDragging = false
                            velocityTracker?.computeCurrentVelocity(1000)
                            val vx = velocityTracker?.xVelocity ?: 0f
                            val vy = velocityTracker?.yVelocity ?: 0f
                            val rawDx = event.rawX - downRawX
                            val rawDy = event.rawY - downRawY
                            velocityTracker?.recycle()
                            velocityTracker = null

                            val dir = FloatingBarGestureArbitrator.evaluateSwipeDismiss(
                                dxPx = rawDx,
                                dyPx = rawDy,
                                velXPxPerSec = vx,
                                velYPxPerSec = vy,
                                density = density
                            )
                            if (dir != FloatingBarDismissDirection.NONE) {
                                animateOffScreenAndClose(dir, OverlayAction.Dismiss)
                            } else {
                                // Smooth low-overshoot glass snap back to resting anchor
                                val fromX = liveWinX
                                val fromY = liveWinY
                                activeAnimator?.cancel()
                                activeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                                    duration = 220L
                                    interpolator = calmGlassInterpolator
                                    addUpdateListener { anim ->
                                        val t = anim.animatedValue as Float
                                        updateWindowPosition(
                                            (fromX + (startWinX - fromX) * t).roundToInt(),
                                            (fromY + (startWinY - fromY) * t).roundToInt(),
                                            1f
                                        )
                                    }
                                    start()
                                }
                                isDraggingOrMoving = false
                                isPaused = activeSlot != FloatingBarSlot.MAIN
                            }
                            return true
                        }
                    }
                }
                return super.onTouchEvent(event)
            }
        }

        gestureHost.setViewTreeLifecycleOwner(owner)
        gestureHost.setViewTreeSavedStateRegistryOwner(owner)
        gestureHost.setViewTreeViewModelStoreOwner(owner)

        val composeView = ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val curSettings = userPreferences.settings.value
                val countdown = remember { Animatable(1f) }
                val totalMs = activeTimeoutMs
                val resetKey = countdownResetToken
                val paused = isPaused

                LaunchedEffect(activeSlot) {
                    mainHandler.post {
                        overlayDialog?.window?.let { win ->
                            win.setLayout(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                            win.decorView.requestLayout()
                        }
                        rootHost?.requestLayout()
                        mainHandler.post {
                            val host = rootHost ?: return@post
                            val win = overlayDialog?.window ?: return@post
                            if (host.width > 0 && host.height > 0) {
                                val curScale = userPreferences.settings.value.hudScale.coerceIn(
                                    UserPreferences.MIN_HUD_SCALE, UserPreferences.MAX_HUD_SCALE
                                )
                                val corner = minOf(((15f * curScale) + (9f * curScale)) * density, minOf(host.width, host.height) * 0.5f)
                                blurBoundsDrawable?.cornerRadius = corner
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    win.setBackgroundDrawable(blurBoundsDrawable)
                                    val blurPx = if (liveCrossWindowBlurEnabled && wantsWindowBlur) {
                                        (styleSpec.effectiveBlurDp(1.0f) * density).roundToInt().coerceIn(12, 84)
                                    } else 0
                                    runCatching { win.setBackgroundBlurRadius(blurPx) }
                                }
                            }
                        }
                    }
                }

                LaunchedEffect(resetKey) {
                    countdown.snapTo(1f)
                }

                LaunchedEffect(resetKey, totalMs, paused) {
                    if (totalMs <= 0L || paused) return@LaunchedEffect
                    val remainingMs = (countdown.value * totalMs).roundToInt().coerceAtLeast(1)
                    countdown.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(durationMillis = remainingMs, easing = LinearEasing)
                    )
                    if (!isClosing && !isPaused && countdown.value <= 0.001f) {
                        animateOffScreenAndClose(FloatingBarDismissDirection.NONE, OverlayAction.Dismiss)
                    }
                }

                AnyShotTheme(
                    themeMode = curSettings.themeMode,
                    liquidGlassEnabled = curSettings.liquidGlassEnabled
                ) {
                    FloatingBarPill(
                        scale = scale,
                        isVertical = isVertical,
                        backdropStyle = curSettings.hudBackdropStyle,
                        blurStrength = 1.0f,
                        thumbnail = activeThumbnail,
                        screenBackdropBitmap = activeBackdropBitmap,
                        windowX = liveWinX,
                        windowY = liveWinY,
                        screenWidthPx = metrics.screenWidth,
                        screenHeightPx = metrics.screenHeight,
                        countdownProgressProvider = { countdown.value },
                        showCountdown = totalMs > 0L,
                        activeSlot = activeSlot,
                        defaultTimerMinutes = curSettings.defaultAutoDeleteMinutes,
                        ocrSummaryText = ocrSummaryText,
                        isRepositioning = isRepositioning,
                        backdropLuminance = null,
                        hasWindowBlurBehind = liveCrossWindowBlurEnabled,
                        useHybridAgslBackdrop = !liveCrossWindowBlurEnabled && !isDraggingOrMoving && activeBackdropBitmap != null,
                        modifier = Modifier.graphicsLayer {
                            translationX = enterTranslationX
                            translationY = enterTranslationY
                            alpha = overlayContentAlpha
                        },
                        onOpenViewer = { animateOffScreenAndClose(FloatingBarDismissDirection.NONE, OverlayAction.OpenViewer) },
                        onKeep = { animateOffScreenAndClose(FloatingBarDismissDirection.NONE, OverlayAction.KeepForever) },
                        onOpenTimer = {
                            activeSlot = FloatingBarSlot.TIMER
                            isPaused = true
                        },
                        onSelectTimerMinutes = { mins ->
                            animateOffScreenAndClose(FloatingBarDismissDirection.NONE, OverlayAction.DeleteAfter(mins))
                        },
                        onRunOcr = {
                            val shot = activeScreenshot ?: return@FloatingBarPill
                            isPaused = true
                            onActionSelected(shot, OverlayAction.RunOcrAndQr { feedback ->
                                mainHandler.post {
                                    if (isClosing) return@post
                                    if (feedback.autoBurned) {
                                        animateOffScreenAndClose(FloatingBarDismissDirection.NONE, OverlayAction.Dismiss)
                                    } else {
                                        ocrSummaryText = feedback.summaryLabel
                                        activeSlot = FloatingBarSlot.OCR_RESULT
                                        activeTimeoutMs = 3_500L
                                        isPaused = false
                                        countdownResetToken++
                                    }
                                }
                            })
                        },
                        onCopyImage = { animateOffScreenAndClose(FloatingBarDismissDirection.NONE, OverlayAction.CopyImage) },
                        actionableUrl = detectedActionableUrl,
                        onOpenUrl = { url -> animateOffScreenAndClose(FloatingBarDismissDirection.NONE, OverlayAction.OpenUrl(url)) },
                        onShare = { animateOffScreenAndClose(FloatingBarDismissDirection.NONE, OverlayAction.Share) },
                        onDelete = {
                            val shot = activeScreenshot ?: return@FloatingBarPill
                            activeSlot = FloatingBarSlot.UNDO_TRASH
                            onActionSelected(shot, OverlayAction.MoveToTrash)
                            activeTimeoutMs = 1_400L
                            isPaused = false
                            countdownResetToken++
                        },
                        onUndoDelete = {
                            val shot = activeScreenshot ?: return@FloatingBarPill
                            onActionSelected(shot, OverlayAction.UndoTrash)
                            activeSlot = FloatingBarSlot.MAIN
                            activeTimeoutMs = curSettings.hudTimeoutMillis.coerceAtLeast(0L)
                            isPaused = false
                            countdownResetToken++
                        },
                        onOpenMore = {
                            activeSlot = FloatingBarSlot.MORE
                            isPaused = true
                        },
                        onBackToMain = {
                            activeSlot = FloatingBarSlot.MAIN
                            isPaused = false
                        },
                        onPin = { animateOffScreenAndClose(FloatingBarDismissDirection.NONE, OverlayAction.PinToScreen) },
                        onEdit = { animateOffScreenAndClose(FloatingBarDismissDirection.NONE, OverlayAction.OpenEditor) },
                        onSmartRedact = { animateOffScreenAndClose(FloatingBarDismissDirection.NONE, OverlayAction.OpenSmartRedact) },
                        onShareAndBurn = { animateOffScreenAndClose(FloatingBarDismissDirection.NONE, OverlayAction.ShareAndBurn) },
                        onReminder = { animateOffScreenAndClose(FloatingBarDismissDirection.NONE, OverlayAction.OpenReminder) }
                    )
                }
            }
        }

        gestureHost.addView(
            composeView,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        val (rx, ry) = resolveRestXY()
        restX = rx
        restY = ry
        val offPad = (40f * density).roundToInt()

        @Suppress("DEPRECATION")
        val baseFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED

        val exactPillCornerPx = ((15f * scale) + (9f * scale)) * density
        val pillDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = exactPillCornerPx
            setColor(Color.TRANSPARENT)
        }
        blurBoundsDrawable = pillDrawable

        fun syncWindowBlur(targetWin: Window, enabled: Boolean, cornerPx: Float) {
            blurBoundsDrawable?.cornerRadius = cornerPx
            targetWin.setBackgroundDrawable(blurBoundsDrawable)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val fixedBlurPx = if (enabled && wantsWindowBlur) {
                    (styleSpec.effectiveBlurDp(1.0f) * density).roundToInt().coerceIn(12, 84)
                } else 0
                runCatching { targetWin.setBackgroundBlurRadius(fixedBlurPx) }
                    .onFailure { Log.w("AnyShotOverlay", "setBackgroundBlurRadius($fixedBlurPx) failed: ${it.message}") }
            }
        }

        fun createConfiguredDialog(hostCtx: Context, overlayType: Int): Triple<Dialog, WindowManager, Boolean>? {
            (gestureHost.parent as? ViewGroup)?.removeView(gestureHost)
            val hostWm = (hostCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager) ?: windowManager
            val hostBlurActive = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                wantsWindowBlur &&
                runCatching { hostWm.isCrossWindowBlurEnabled }.getOrDefault(false)
            val themedContext = ContextThemeWrapper(hostCtx, R.style.Theme_AnyShot_OverlayDialog)
            val dlg = Dialog(themedContext, R.style.Theme_AnyShot_OverlayDialog).apply {
                requestWindowFeature(Window.FEATURE_NO_TITLE)
                setCancelable(false)
                setCanceledOnTouchOutside(false)
                setContentView(
                    gestureHost,
                    ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                )
            }
            val win = dlg.window ?: return null
            win.setType(overlayType)
            win.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            win.setDimAmount(0f)
            win.setLayout(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT)
            val lp = win.attributes.apply {
                type = overlayType
                flags = (flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND.inv()) or baseFlags
                format = PixelFormat.TRANSLUCENT
                width = WindowManager.LayoutParams.WRAP_CONTENT
                height = WindowManager.LayoutParams.WRAP_CONTENT
                gravity = Gravity.TOP or Gravity.START
                x = restX
                y = restY
                dimAmount = 0f
                // Keep WindowManager alpha = 1f permanently so SurfaceFlinger never drops/flickers blur
                alpha = 1f
                windowAnimations = 0
            }
            win.attributes = lp
            layoutParams = lp
            syncWindowBlur(win, hostBlurActive, exactPillCornerPx)
            return Triple(dlg, hostWm, hostBlurActive)
        }

        val fallbackType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val a11yService = ScreenshotPopupSuppressorService.activeService()
        var activeBundle = if (a11yService != null) {
            createConfiguredDialog(a11yService, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
                ?: createConfiguredDialog(context, fallbackType)
        } else {
            createConfiguredDialog(context, fallbackType)
        } ?: run {
            dismissOverlay(notifyClosed = true)
            return false
        }

        var dialog = activeBundle.first
        var activeHostWm = activeBundle.second
        liveCrossWindowBlurEnabled = activeBundle.third

        liveWinX = restX
        liveWinY = restY
        overlayDialog = dialog
        rootHost = gestureHost

        gestureHost.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            val w = right - left
            val h = bottom - top
            if (w > 0 && h > 0 && (w != measuredW || h != measuredH || !hasPositioned)) {
                measuredW = w
                measuredH = h
                val curScale = userPreferences.settings.value.hudScale.coerceIn(
                    UserPreferences.MIN_HUD_SCALE, UserPreferences.MAX_HUD_SCALE
                )
                val syncedCorner = minOf(((15f * curScale) + (9f * curScale)) * density, minOf(w, h) * 0.5f)
                if (w != lastBlurSyncW || h != lastBlurSyncH || abs(syncedCorner - lastBlurSyncCornerPx) > 0.5f) {
                    lastBlurSyncW = w
                    lastBlurSyncH = h
                    lastBlurSyncCornerPx = syncedCorner
                    overlayDialog?.window?.let { win ->
                        syncWindowBlur(win, liveCrossWindowBlurEnabled, syncedCorner)
                    }
                }
                if (!hasPositioned) {
                    hasPositioned = true
                    val (exactX, exactY) = resolveRestXY()
                    restX = exactX
                    restY = exactY
                    updateWindowPosition(exactX, exactY, 0f)
                    activeAnimator?.cancel()
                    val startTx = when (hudPos) {
                        HudPosition.RIGHT_VERTICAL -> (metrics.screenWidth - exactX + offPad).toFloat()
                        else -> 0f
                    }
                    val startTy = when (hudPos) {
                        HudPosition.TOP_ISLAND -> -(h + offPad).toFloat()
                        HudPosition.RIGHT_VERTICAL -> 0f
                        HudPosition.BOTTOM_DOCK -> (metrics.screenHeight - exactY + offPad).toFloat()
                    }
                    enterTranslationX = startTx
                    enterTranslationY = startTy
                    activeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                        duration = 240L
                        interpolator = calmGlassInterpolator
                        addUpdateListener { anim ->
                            val t = anim.animatedValue as Float
                            enterTranslationX = startTx * (1f - t)
                            enterTranslationY = startTy * (1f - t)
                            overlayContentAlpha = (t * 2.2f).coerceIn(0f, 1f)
                        }
                        start()
                    }
                } else {
                    val (clampedX, clampedY) = clampedXY(liveWinX, liveWinY)
                    if (clampedX != liveWinX || clampedY != liveWinY) {
                        updateWindowPosition(clampedX, clampedY, overlayContentAlpha)
                    }
                }
            }
        }

        val shown = runCatching {
            dialog.show()
            true
        }.getOrDefault(false) || run {
            if (a11yService != null) {
                runCatching { dialog.dismiss() }
                val fallbackBundle = createConfiguredDialog(context, fallbackType)
                if (fallbackBundle != null) {
                    activeBundle = fallbackBundle
                    dialog = fallbackBundle.first
                    activeHostWm = fallbackBundle.second
                    liveCrossWindowBlurEnabled = fallbackBundle.third
                    overlayDialog = dialog
                    runCatching {
                        dialog.show()
                        true
                    }.getOrDefault(false)
                } else false
            } else false
        }

        if (shown) {
            dialog.window?.let { syncWindowBlur(it, liveCrossWindowBlurEnabled, exactPillCornerPx) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val listener = Consumer<Boolean> { enabled ->
                    mainHandler.post {
                        val activeBlur = enabled && wantsWindowBlur
                        liveCrossWindowBlurEnabled = activeBlur
                        overlayDialog?.window?.let { win ->
                            syncWindowBlur(win, activeBlur, lastBlurSyncCornerPx.takeIf { it > 0f } ?: exactPillCornerPx)
                        }
                        if (!activeBlur) {
                            activeScreenshot?.let { loadBackdropFallbackIfNeeded(it) }
                        }
                    }
                }
                crossWindowBlurListener = listener
                blurListenerWm = activeHostWm
                runCatching { activeHostWm.addCrossWindowBlurEnabledListener(context.mainExecutor, listener) }
            }
            loadThumbnailAndBackdrop(screenshot)
            detectActionableUrlAsync(screenshot)
            return true
        } else {
            dismissOverlay(notifyClosed = true)
            return false
        }
    }

    private fun detectActionableUrlAsync(screenshot: ScreenshotEntity) {
        urlScanJob?.cancel()
        if (screenshot.id < 0L || (screenshot.uriString.isBlank() && screenshot.filePath.isBlank())) return
        urlScanJob = bgScope.launch {
            val url = OcrAndBarcodeEngine.detectFirstActionableUrl(context, screenshot)
            if (url != null) {
                withContext(Dispatchers.Main) {
                    if (rootHost != null && !isClosing && activeScreenshot?.id == screenshot.id) {
                        detectedActionableUrl = url
                    }
                }
            }
        }
    }

    private fun loadThumbnailAndBackdrop(screenshot: ScreenshotEntity) {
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
                        if (rootHost != null && !isClosing) {
                            activeThumbnail = thumb.asImageBitmap()
                        }
                    }
                    break
                }
                delay(65L)
            }
            if (!liveCrossWindowBlurEnabled &&
                userPreferences.settings.value.hudBackdropStyle != HudBackdropStyle.SOLID
            ) {
                loadBackdropBitmapNow(screenshot)
            }
        }
    }

    private fun loadBackdropFallbackIfNeeded(screenshot: ScreenshotEntity) {
        if (activeBackdropBitmap != null || screenshot.id < 0L) return
        if (screenshot.uriString.isBlank() && screenshot.filePath.isBlank()) return
        if (userPreferences.settings.value.hudBackdropStyle == HudBackdropStyle.SOLID) return
        bgScope.launch {
            loadBackdropBitmapNow(screenshot)
        }
    }

    private suspend fun loadBackdropBitmapNow(screenshot: ScreenshotEntity) {
        val backdrop = ThumbnailCache.loadBitmapFast(
            context = context,
            uriString = screenshot.uriString,
            filePath = screenshot.filePath,
            reqWidth = 360,
            reqHeight = 800
        ) ?: return
        withContext(Dispatchers.Main) {
            if (rootHost != null && !isClosing && activeScreenshot?.id == screenshot.id) {
                activeBackdropBitmap = backdrop
            }
        }
    }

    fun dismissOverlay(notifyClosed: Boolean = true) {
        activeAnimator?.let { anim ->
            anim.removeAllListeners()
            anim.cancel()
        }
        activeAnimator = null
        mediaLoadJob?.cancel()
        mediaLoadJob = null
        urlScanJob?.cancel()
        urlScanJob = null
        detectedActionableUrl = null
        mainHandler.removeCallbacksAndMessages(null)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            crossWindowBlurListener?.let { listener ->
                val targetWm = blurListenerWm ?: windowManager
                runCatching { targetWm.removeCrossWindowBlurEnabledListener(listener) }
            }
        }
        crossWindowBlurListener = null
        blurListenerWm = null
        blurBoundsDrawable = null
        isDraggingOrMoving = false
        overlayContentAlpha = 0f
        enterTranslationX = 0f
        enterTranslationY = 0f
        lastBlurSyncW = -1
        lastBlurSyncH = -1
        lastBlurSyncCornerPx = -1f

        val dlg = overlayDialog
        overlayDialog = null
        rootHost = null
        layoutParams = null
        val owner = lifecycleOwner
        lifecycleOwner = null
        activeThumbnail = null
        activeBackdropBitmap = null
        activeScreenshot = null
        isClosing = false
        isPaused = false
        isRepositioning = false

        if (dlg != null) {
            runCatching { dlg.dismiss() }
        }
        owner?.onDestroy()

        if (notifyClosed) {
            onOverlayFullyClosed()
        }
    }

    private fun resolveSafeScreenMetrics(density: Float): SafeScreenMetrics {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val wmMetrics = windowManager.currentWindowMetrics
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
                safeBottom = (bounds.height() - insets.bottom).coerceAtLeast(insets.top + 1)
            )
        } else {
            val dm = context.resources.displayMetrics
            SafeScreenMetrics(
                screenWidth = dm.widthPixels.coerceAtLeast(1),
                screenHeight = dm.heightPixels.coerceAtLeast(1),
                safeLeft = 0,
                safeTop = (28f * density).roundToInt(),
                safeRight = dm.widthPixels.coerceAtLeast(1),
                safeBottom = (dm.heightPixels - (48f * density).roundToInt()).coerceAtLeast(1)
            )
        }
    }
}
