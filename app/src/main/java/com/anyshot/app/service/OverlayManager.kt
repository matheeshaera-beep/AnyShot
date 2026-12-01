package com.anyshot.app.service

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.PixelFormat
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.SoundEffectConstants
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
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
import com.anyshot.app.data.AppThemeMode
import com.anyshot.app.data.HudPosition
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.data.ThumbnailCache
import com.anyshot.app.data.UserPreferences
import com.anyshot.app.ui.components.FloatingBarDismissDirection
import com.anyshot.app.ui.components.FloatingBarGestureArbitrator
import com.anyshot.app.ui.components.FloatingBarPill
import com.anyshot.app.ui.components.FloatingBarSlot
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
 * - Renders FloatingBarPill using the exact same LiquidGlass.kt AGSL engine as the bottom tabs.
 * - Full-screen off-edge dismissal (past bottom nav bar & left/right edges; UP never dismisses).
 * - Strict Lock vs. 260ms hold-to-reposition gesture arbitration.
 * - Thumbnail perimeter countdown ring (no separate bottom progress bar).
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

    private var rootHost: FrameLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null
    private var mediaLoadJob: Job? = null
    private var activeAnimator: ValueAnimator? = null
    private var isClosing = false

    // Reactive Compose state for single-window rapid-fire retargeting (no window teardown/flicker)
    private var activeScreenshot by mutableStateOf<ScreenshotEntity?>(null)
    private var activeThumbnail by mutableStateOf<ImageBitmap?>(null)
    private var activeBackdropBitmap by mutableStateOf<Bitmap?>(null)
    private var activeSlot by mutableStateOf(FloatingBarSlot.MAIN)
    private var ocrSummaryText by mutableStateOf("Copied")
    private var isPaused by mutableStateOf(false)
    private var isRepositioning by mutableStateOf(false)
    private var countdownResetToken by mutableIntStateOf(0)
    private var activeTimeoutMs by mutableLongStateOf(5_000L)
    private var liveWinX by mutableIntStateOf(0)
    private var liveWinY by mutableIntStateOf(0)

    fun destroy() {
        dismissOverlay(notifyClosed = false)
        bgScope.cancel()
    }

    fun showOverlay(screenshot: ScreenshotEntity) {
        val settings = userPreferences.settings.value
        val existingHost = rootHost

        // Rapid-fire consecutive screenshot retargeting in-place (zero window flicker!)
        if (existingHost != null && !isClosing) {
            activeScreenshot = screenshot
            activeSlot = FloatingBarSlot.MAIN
            isPaused = false
            activeTimeoutMs = settings.hudTimeoutMillis.coerceAtLeast(0L)
            countdownResetToken++
            loadThumbnailAndBackdrop(screenshot)
            return
        }

        dismissOverlay(notifyClosed = false)
        isClosing = false
        activeScreenshot = screenshot
        activeThumbnail = null
        activeBackdropBitmap = null
        activeSlot = FloatingBarSlot.MAIN
        ocrSummaryText = "Copied"
        isPaused = false
        isRepositioning = false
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

        fun updateWindowPosition(x: Int, y: Int, alpha: Float = 1f) {
            val host = rootHost ?: return
            val lp = layoutParams ?: return
            lp.x = x
            lp.y = y
            lp.alpha = alpha.coerceIn(0f, 1f)
            liveWinX = x
            liveWinY = y
            runCatching { windowManager.updateViewLayout(host, lp) }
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
                        // Slide completely past the bottom navigation bar off the physical screen!
                        startX to (metrics.screenHeight + measuredH + padOff)
                    }
                }
            }

            activeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 230L
                interpolator = DecelerateInterpolator(1.6f)
                addUpdateListener { anim ->
                    val t = anim.animatedValue as Float
                    val nx = (startX + (endX - startX) * t).roundToInt()
                    val ny = (startY + (endY - startY) * t).roundToInt()
                    // Keep visible until the last 25% so the user sees it glide cleanly off-screen
                    val a = if (t < 0.75f) 1f else (1f - (t - 0.75f) / 0.25f)
                    updateWindowPosition(nx, ny, a)
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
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
                    isPaused = true
                    playSoundEffect(SoundEffectConstants.CLICK)
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                }
            }

            override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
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
                                // Swipe UP applies tight rubber-band resistance & NEVER dismisses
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
                                // Smooth spring snap back to resting anchor
                                val fromX = liveWinX
                                val fromY = liveWinY
                                activeAnimator?.cancel()
                                activeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                                    duration = 260L
                                    interpolator = OvershootInterpolator(0.9f)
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
                        blurStrength = curSettings.hudBlurStrength,
                        thumbnail = activeThumbnail,
                        screenBackdropBitmap = activeBackdropBitmap,
                        windowX = liveWinX,
                        windowY = liveWinY,
                        screenWidthPx = metrics.screenWidth,
                        screenHeightPx = metrics.screenHeight,
                        countdownProgress = countdown.value,
                        showCountdown = totalMs > 0L,
                        activeSlot = activeSlot,
                        defaultTimerMinutes = curSettings.defaultAutoDeleteMinutes,
                        ocrSummaryText = ocrSummaryText,
                        isRepositioning = isRepositioning,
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
        val (enterStartX, enterStartY) = when (hudPos) {
            HudPosition.TOP_ISLAND -> restX to (-measuredH - offPad)
            HudPosition.RIGHT_VERTICAL -> (metrics.screenWidth + offPad) to restY
            HudPosition.BOTTOM_DOCK -> restX to (metrics.screenHeight + offPad)
        }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = enterStartX
            y = enterStartY
            alpha = 0f
        }

        liveWinX = enterStartX
        liveWinY = enterStartY
        rootHost = gestureHost
        layoutParams = lp

        gestureHost.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            val w = right - left
            val h = bottom - top
            if (w > 0 && h > 0 && (w != measuredW || h != measuredH || !hasPositioned)) {
                measuredW = w
                measuredH = h
                if (!hasPositioned) {
                    hasPositioned = true
                    val (exactX, exactY) = resolveRestXY()
                    restX = exactX
                    restY = exactY
                    activeAnimator?.cancel()
                    val sx = when (hudPos) {
                        HudPosition.RIGHT_VERTICAL -> metrics.screenWidth + offPad
                        else -> exactX
                    }
                    val sy = when (hudPos) {
                        HudPosition.TOP_ISLAND -> -h - offPad
                        HudPosition.RIGHT_VERTICAL -> exactY
                        HudPosition.BOTTOM_DOCK -> metrics.screenHeight + offPad
                    }
                    activeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                        duration = 280L
                        interpolator = OvershootInterpolator(0.85f)
                        addUpdateListener { anim ->
                            val t = anim.animatedValue as Float
                            val nx = (sx + (exactX - sx) * t).roundToInt()
                            val ny = (sy + (exactY - sy) * t).roundToInt()
                            updateWindowPosition(nx, ny, (t * 2.2f).coerceIn(0f, 1f))
                        }
                        start()
                    }
                }
            }
        }

        try {
            windowManager.addView(gestureHost, lp)
            loadThumbnailAndBackdrop(screenshot)
        } catch (_: Exception) {
            dismissOverlay(notifyClosed = true)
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
                val backdrop = loadDownscaledBackdropBitmap(screenshot)
                if (thumb != null || backdrop != null) {
                    withContext(Dispatchers.Main) {
                        if (rootHost != null && !isClosing) {
                            thumb?.let { activeThumbnail = it.asImageBitmap() }
                            if (backdrop != null) {
                                activeBackdropBitmap = backdrop
                            }
                        }
                    }
                    break
                }
                delay(65L)
            }
        }
    }

    /**
     * Loads a lightweight ~1/2-res ARGB_8888 backdrop bitmap of the captured screenshot,
     * accelerated via Rust AnyShotNative.safeDownscaleAndBlurRgba when available.
     */
    private fun loadDownscaledBackdropBitmap(screenshot: ScreenshotEntity): Bitmap? {
        return runCatching {
            val opts = BitmapFactory.Options().apply {
                inSampleSize = 2
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val raw = if (screenshot.uriString.isNotBlank()) {
                context.contentResolver.openInputStream(Uri.parse(screenshot.uriString))?.use {
                    BitmapFactory.decodeStream(it, null, opts)
                }
            } else null
                ?: if (screenshot.filePath.isNotBlank()) {
                    BitmapFactory.decodeFile(screenshot.filePath, opts)
                } else null
            if (raw == null) return@runCatching null

            // Further downscale via Rust native area-sampler if larger than 540px wide
            if (AnyShotNative.isLoaded && raw.width > 540 && raw.config == Bitmap.Config.ARGB_8888) {
                val dstW = 540
                val dstH = (raw.height * 540f / raw.width).roundToInt().coerceAtLeast(16)
                val buf = ByteBuffer.allocate(raw.byteCount)
                raw.copyPixelsToBuffer(buf)
                val outBytes = AnyShotNative.safeDownscaleAndBlurRgba(
                    rgbaBytes = buf.array(),
                    srcW = raw.width,
                    srcH = raw.height,
                    dstW = dstW,
                    dstH = dstH,
                    blurRadius = 0,
                    blurPasses = 0
                )
                if (outBytes != null && outBytes.size == dstW * dstH * 4) {
                    val outBmp = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
                    outBmp.copyPixelsFromBuffer(ByteBuffer.wrap(outBytes))
                    raw.recycle()
                    return@runCatching outBmp
                }
            }
            raw
        }.getOrNull()
    }

    fun dismissOverlay(notifyClosed: Boolean = true) {
        activeAnimator?.cancel()
        activeAnimator = null
        mediaLoadJob?.cancel()
        mediaLoadJob = null
        mainHandler.removeCallbacksAndMessages(null)

        val host = rootHost
        rootHost = null
        layoutParams = null
        val owner = lifecycleOwner
        lifecycleOwner = null
        activeBackdropBitmap = null
        activeThumbnail = null
        activeScreenshot = null
        isClosing = false
        isPaused = false
        isRepositioning = false

        if (host != null) {
            runCatching { windowManager.removeViewImmediate(host) }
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
