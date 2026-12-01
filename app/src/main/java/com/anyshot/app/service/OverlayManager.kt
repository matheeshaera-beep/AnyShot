package com.anyshot.app.service

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.SoundEffectConstants
import android.graphics.Canvas
import android.graphics.RectF
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.anyshot.app.data.HudBackdropStyle
import com.anyshot.app.ui.components.FloatingBarStyleSpec
import com.anyshot.app.ui.components.LiquidGlass
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import com.anyshot.app.R
import com.anyshot.app.data.AppThemeMode
import com.anyshot.app.data.HudPosition
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.data.ThumbnailCache
import com.anyshot.app.data.UserPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Pure native Android View floating triage bar (zero Compose inside WindowManager).
 *
 * Material 3 Expressive pill redesign:
 * - surfaceContainerHigh background, 28dp rounded pill corners, 1dp outlineVariant rim,
 *   and a 14dp rounded thumbnail preview on the left.
 * - 5 tonal action pods with clear visual hierarchy:
 *     Keep (primaryContainer), Timer (tertiaryContainer), OCR / Copy Text (surfaceContainerHighest),
 *     Share (surfaceContainerHighest), Delete (errorContainer).
 * - Tactile micro-interactions: spring entrance animation, press scale to 0.95f with subtle corner
 *   morph, haptic feedback on tap, and a slim bottom auto-hide countdown hairline that pauses
 *   whenever the user touches or drags the bar.
 * - Supports custom scale (0.80f..1.20f) and exact drag-to-place positioning clamped within
 *   safe system insets (status bar, display cutout, navigation bar).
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
    ) {
        val safeWidth: Int get() = (safeRight - safeLeft).coerceAtLeast(1)
        val safeHeight: Int get() = (safeBottom - safeTop).coerceAtLeast(1)
    }

    private data class HudPalette(
        val surfaceContainerHigh: Int,
        val outlineVariant: Int,
        val primary: Int,
        val primaryContainer: Int,
        val onPrimaryContainer: Int,
        val tertiaryContainer: Int,
        val onTertiaryContainer: Int,
        val surfaceContainerHighest: Int,
        val onSurface: Int,
        val onSurfaceVariant: Int,
        val errorContainer: Int,
        val onErrorContainer: Int,
        val hairlineTrack: Int
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val bgScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var overlayDialog: Dialog? = null
    private var activeBackdropView: DownsampledBlurBackdropView? = null
    private var thumbLoadJob: Job? = null
    private var windowAnimator: ValueAnimator? = null
    private var progressAnimator: ObjectAnimator? = null
    private var isClosing = false
    private var isSubMenuPaused = false

    fun destroy() {
        dismissOverlay(notifyClosed = false)
        bgScope.cancel()
    }

    fun showOverlay(screenshot: ScreenshotEntity) {
        dismissOverlay(notifyClosed = false)
        isClosing = false
        isSubMenuPaused = false

        val settings = userPreferences.settings.value
        val hudPosition = settings.hudPosition
        val isVertical = hudPosition.isVertical
        val scale = settings.hudScale.coerceIn(UserPreferences.MIN_HUD_SCALE, UserPreferences.MAX_HUD_SCALE)

        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val density = context.resources.displayMetrics.density
        val metrics = resolveSafeScreenMetrics(windowManager, density)
        val isDark = resolveDarkMode(settings.themeMode)
        val hasRealImage = screenshot.uriString.isNotBlank() || screenshot.filePath.isNotBlank()
        val palette = resolvePalette(isDark)

        val themedContext = ContextThemeWrapper(context, android.R.style.Theme_DeviceDefault_NoActionBar)
        val dialog = Dialog(themedContext).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setCancelable(false)
            setCanceledOnTouchOutside(false)
        }

        val win = dialog.window ?: run {
            dismissOverlay(notifyClosed = true)
            return
        }

        val safeMarginPx = dp(10f, density)
        val minSafeX = metrics.safeLeft + safeMarginPx
        val minSafeY = metrics.safeTop + safeMarginPx
        val maxSafeRight = metrics.safeRight - safeMarginPx
        val maxSafeBottom = metrics.safeBottom - safeMarginPx
        val maxAvailableWidth = (maxSafeRight - minSafeX).coerceAtLeast(dp(260f, density))
        val rimStrokePx = dp(1f, density).coerceAtLeast(1)

        data class HudDims(
            val scale: Float,
            val outerPad: Int,
            val podCornerPx: Float,
            val thumbCornerPx: Float,
            val pillCornerPx: Float,
            val thumbW: Int,
            val thumbH: Int,
            val thumbGap: Int,
            val podGap: Int,
            val horizontalBarWidthPx: Int,
            val podSize: Int,
            val iconSize: Int,
            val vGap: Int
        )

        fun computeDims(forScale: Float): HudDims {
            val s = forScale.coerceIn(UserPreferences.MIN_HUD_SCALE, UserPreferences.MAX_HUD_SCALE)
            val sd = density * s
            val pad = dp(9f, sd)
            val podCorner = 15f * sd
            val thumbCorner = podCorner
            val pillCorner = podCorner + pad.toFloat()
            val tW = dp(42f, sd)
            val tH = dp(42f, sd)
            val tGap = dp(6f, sd)
            val pGap = dp(5f, sd)
            val desiredW = dp(364f, sd)
            val hBarW = desiredW.coerceIn(
                dp(290f, density).coerceAtMost(maxAvailableWidth),
                maxAvailableWidth
            )
            val innerW = hBarW - (pad * 2)
            val hPodSize = (
                (innerW - tW - tGap - (pGap * 5)) / 6
            ).coerceIn(dp(34f, density), dp(52f, sd))
            val pSize = if (isVertical) dp(44f, sd) else hPodSize
            val iSize = (pSize * 0.46f).roundToInt().coerceIn(dp(16f, density), dp(26f, density))
            val vertGap = dp(6f, sd)
            return HudDims(
                scale = s,
                outerPad = pad,
                podCornerPx = podCorner,
                thumbCornerPx = thumbCorner,
                pillCornerPx = pillCorner,
                thumbW = tW,
                thumbH = tH,
                thumbGap = tGap,
                podGap = pGap,
                horizontalBarWidthPx = hBarW,
                podSize = pSize,
                iconSize = iSize,
                vGap = vertGap
            )
        }

        var dims = computeDims(scale)
        val scaledDensity = density * scale
        val outerPad = dims.outerPad
        val podCornerPx = dims.podCornerPx
        val thumbCornerPx = dims.thumbCornerPx
        val pillCornerPx = dims.pillCornerPx
        val thumbW = dims.thumbW
        val thumbH = dims.thumbH
        val thumbGap = dims.thumbGap
        val podGap = dims.podGap
        val outerPadH = outerPad
        val outerPadTop = outerPad
        val outerPadBottom = outerPad
        val horizontalBarWidthPx = dims.horizontalBarWidthPx
        val podSize = dims.podSize
        val iconSize = dims.iconSize
        val vGap = dims.vGap

        val estimatedBarWidth = if (isVertical) {
            maxOf(thumbW, podSize) + (outerPadH * 2)
        } else {
            horizontalBarWidthPx
        }
        val estimatedBarHeight = if (isVertical) {
            outerPadTop + thumbH + vGap + (podSize * 6) + (vGap * 5) + dp(12f, scaledDensity) + outerPadBottom
        } else {
            outerPadTop + maxOf(thumbH, podSize) + dp(11f, scaledDensity) + outerPadBottom
        }

        val targetWindowWidth = if (isVertical) {
            WindowManager.LayoutParams.WRAP_CONTENT
        } else {
            horizontalBarWidthPx
        }

        var currentWinX = 0
        var currentWinY = 0
        var measuredWinW = estimatedBarWidth
        var measuredWinH = estimatedBarHeight
        var hasAppliedInitialLayoutPos = false
        var hasUserDragged = false

        fun computeClampedXY(desiredX: Int, desiredY: Int): Pair<Int, Int> {
            val maxX = (maxSafeRight - measuredWinW).coerceAtLeast(minSafeX)
            val maxY = (maxSafeBottom - measuredWinH).coerceAtLeast(minSafeY)
            return desiredX.coerceIn(minSafeX, maxX) to desiredY.coerceIn(minSafeY, maxY)
        }

        fun resolveInitialXY(): Pair<Int, Int> {
            val maxX = (maxSafeRight - measuredWinW).coerceAtLeast(minSafeX)
            val maxY = (maxSafeBottom - measuredWinH).coerceAtLeast(minSafeY)
            if (settings.hasCustomHudPosition) {
                val rangeX = (maxX - minSafeX).coerceAtLeast(0)
                val rangeY = (maxY - minSafeY).coerceAtLeast(0)
                val x = minSafeX + (settings.hudPosX.coerceIn(0f, 1f) * rangeX).roundToInt()
                val y = minSafeY + (settings.hudPosY.coerceIn(0f, 1f) * rangeY).roundToInt()
                return computeClampedXY(x, y)
            }
            return when (hudPosition) {
                HudPosition.BOTTOM_DOCK -> {
                    val x = minSafeX + ((maxX - minSafeX) / 2)
                    val y = maxY - dp(4f, density)
                    computeClampedXY(x, y)
                }
                HudPosition.TOP_ISLAND -> {
                    val x = minSafeX + ((maxX - minSafeX) / 2)
                    val y = minSafeY + dp(4f, density)
                    computeClampedXY(x, y)
                }
                HudPosition.RIGHT_VERTICAL -> {
                    val x = maxX
                    val y = minSafeY + ((maxY - minSafeY) * 0.62f).roundToInt()
                    computeClampedXY(x, y)
                }
            }
        }

        val (initX, initY) = resolveInitialXY()
        currentWinX = initX
        currentWinY = initY

        val blurStrength = settings.hudBlurStrength.coerceIn(0f, 1f)
        val styleSpec = FloatingBarStyleSpec.resolve(settings.hudBackdropStyle)
        val pillBackground = when (settings.hudBackdropStyle) {
            HudBackdropStyle.LIQUID_GLASS -> GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                if (isDark) {
                    intArrayOf(
                        Color.argb((styleSpec.fillAlphaDark * 255f).roundToInt(), 36, 48, 72),
                        Color.argb(((styleSpec.fillAlphaDark * 0.72f) * 255f).roundToInt(), 16, 22, 34),
                        Color.argb((styleSpec.fillAlphaDark * 255f).roundToInt(), 12, 18, 28)
                    )
                } else {
                    intArrayOf(
                        Color.argb(((styleSpec.fillAlphaLight + 0.14f) * 255f).roundToInt(), 255, 255, 255),
                        Color.argb((styleSpec.fillAlphaLight * 255f).roundToInt(), 236, 245, 255),
                        Color.argb(((styleSpec.fillAlphaLight + 0.10f) * 255f).roundToInt(), 248, 252, 255)
                    )
                }
            ).apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = pillCornerPx
            }
            HudBackdropStyle.FROSTED -> GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = pillCornerPx
                val frostAlpha = ((if (isDark) styleSpec.fillAlphaDark else styleSpec.fillAlphaLight) * 255f).roundToInt()
                setColor(
                    if (isDark) Color.argb(frostAlpha, 24, 26, 32)
                    else Color.argb(frostAlpha, 244, 245, 248)
                )
                setStroke(rimStrokePx, if (isDark) Color.argb(68, 255, 255, 255) else Color.argb(180, 255, 255, 255))
            }
            HudBackdropStyle.TINTED -> GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = pillCornerPx
                val tintAlpha = ((if (isDark) styleSpec.fillAlphaDark else styleSpec.fillAlphaLight) * 255f).roundToInt()
                setColor(
                    Color.argb(
                        tintAlpha,
                        Color.red(palette.primaryContainer),
                        Color.green(palette.primaryContainer),
                        Color.blue(palette.primaryContainer)
                    )
                )
                val stroke = (rimStrokePx * 1.25f).roundToInt().coerceAtLeast(2)
                setStroke(stroke, Color.argb(140, Color.red(palette.primary), Color.green(palette.primary), Color.blue(palette.primary)))
            }
            HudBackdropStyle.SOLID -> GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = pillCornerPx
                setColor(if (isDark) Color.rgb(20, 20, 24) else palette.surfaceContainerHigh)
                setStroke(rimStrokePx, palette.outlineVariant)
            }
        }

        fun applyWindowFrame(xPx: Int, yPx: Int, alphaVal: Float = 1f) {
            if (!dialog.isShowing) return
            val p = win.attributes
            p.x = xPx
            p.y = yPx
            p.alpha = alphaVal.coerceIn(0f, 1f)
            runCatching { win.attributes = p }
        }

        fun pauseAutoHide() {
            progressAnimator?.let { anim ->
                if (anim.isRunning && !anim.isPaused) {
                    anim.pause()
                }
            }
        }

        fun resumeAutoHide() {
            if (isSubMenuPaused || isClosing) return
            progressAnimator?.let { anim ->
                if (anim.isPaused) {
                    anim.resume()
                }
            }
        }

        fun persistNormalizedPosition(xPx: Int, yPx: Int) {
            val maxX = (maxSafeRight - measuredWinW).coerceAtLeast(minSafeX)
            val maxY = (maxSafeBottom - measuredWinH).coerceAtLeast(minSafeY)
            val rangeX = (maxX - minSafeX).coerceAtLeast(0)
            val rangeY = (maxY - minSafeY).coerceAtLeast(0)
            val normX = if (rangeX > 0) ((xPx - minSafeX).toFloat() / rangeX).coerceIn(0f, 1f) else 0.5f
            val normY = if (rangeY > 0) ((yPx - minSafeY).toFloat() / rangeY).coerceIn(0f, 1f) else 0.5f
            userPreferences.setHudCustomPosition(normX, normY)
        }

        val enterSlidePx = dp(28f, density).toFloat()
        val slideFromTop = currentWinY < (metrics.screenHeight / 2)

        fun closeWithAnimation(action: OverlayAction?, flingDx: Float = 0f, flingDy: Float = 0f) {
            if (isClosing) return
            isClosing = true
            progressAnimator?.cancel()
            windowAnimator?.cancel()
            if (action != null) {
                onActionSelected(screenshot, action)
            }
            val startX = currentWinX
            val startY = currentWinY
            val exitDx = if (abs(flingDx) > 10f) flingDx else 0f
            val exitDy = when {
                abs(flingDy) > 10f -> flingDy
                slideFromTop -> -dp(44f, density).toFloat()
                else -> dp(44f, density).toFloat()
            }
            val startAlpha = win.attributes.alpha.coerceIn(0.05f, 1f)
            windowAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 150L
                interpolator = DecelerateInterpolator(1.6f)
                addUpdateListener { anim ->
                    val f = anim.animatedValue as Float
                    val nx = (startX + exitDx * f).roundToInt()
                    val ny = (startY + exitDy * f).roundToInt()
                    applyWindowFrame(nx, ny, startAlpha * (1f - f))
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        dismissOverlay(notifyClosed = true)
                    }
                })
                start()
            }
        }

        data class PodRecord(
            val pod: FrameLayout,
            val icon: ImageView,
            val drawable: GradientDrawable,
            val cornerProvider: () -> Float
        )

        val podRecords = mutableListOf<PodRecord>()
        val podCells = mutableListOf<Pair<View, Boolean>>() // view, hasTrailingGap
        val verticalRowViews = mutableListOf<Pair<View, Boolean>>() // view, hasBottomGap
        val timerChips = mutableListOf<Pair<TextView, GradientDrawable>>()

        var activeScale = scale
        var pinchWasAtBound = false
        var liveResizeCallback: ((Float) -> Unit)? = null

        val root = DraggableOverlayContainer(
            context = themedContext,
            density = density,
            isDragLocked = { userPreferences.settings.value.hudPositionLocked },
            onSwipeDismiss = { dismissOverlay(notifyClosed = true) },
            onTouchActiveChange = { active ->
                if (active) pauseAutoHide() else resumeAutoHide()
            },
            onPinchStart = {
                pinchWasAtBound = false
                pauseAutoHide()
            },
            onPinchScale = { factor ->
                val rawNext = activeScale * factor
                val clamped = rawNext.coerceIn(
                    UserPreferences.MIN_HUD_SCALE,
                    UserPreferences.MAX_HUD_SCALE
                )
                val atBound = rawNext <= UserPreferences.MIN_HUD_SCALE ||
                    rawNext >= UserPreferences.MAX_HUD_SCALE
                if (atBound && !pinchWasAtBound) {
                    performHaptic(dialog.window?.decorView, HapticFeedbackConstants.CLOCK_TICK)
                }
                pinchWasAtBound = atBound
                if (abs(clamped - activeScale) > 0.002f) {
                    activeScale = clamped
                    liveResizeCallback?.invoke(clamped)
                }
            },
            onPinchEnd = {
                pinchWasAtBound = false
                userPreferences.setHudScale(activeScale)
                if (settings.hasCustomHudPosition || hasUserDragged) {
                    persistNormalizedPosition(currentWinX, currentWinY)
                }
                resumeAutoHide()
            },
            onDragStart = {
                hasUserDragged = true
                performHaptic(dialog.window?.decorView, HapticFeedbackConstants.CLOCK_TICK)
            },
            onDragDelta = { dx, dy ->
                val (cx, cy) = computeClampedXY(currentWinX + dx.roundToInt(), currentWinY + dy.roundToInt())
                currentWinX = cx
                currentWinY = cy
                applyWindowFrame(cx, cy, 1f)
            },
            onDragEnd = { velX, velY ->
                val speed = hypot(velX.toDouble(), velY.toDouble())
                val nearEdge = currentWinY <= minSafeY + dp(12f, density) ||
                    currentWinY >= (maxSafeBottom - measuredWinH - dp(12f, density))
                if (speed > 2600.0 && nearEdge) {
                    closeWithAnimation(
                        OverlayAction.Dismiss,
                        flingDx = (velX * 0.08f).coerceIn(-240f, 240f),
                        flingDy = (velY * 0.08f).coerceIn(-240f, 240f)
                    )
                } else {
                    val (cx, cy) = computeClampedXY(currentWinX, currentWinY)
                    currentWinX = cx
                    currentWinY = cy
                    applyWindowFrame(cx, cy, 1f)
                    persistNormalizedPosition(cx, cy)
                    resumeAutoHide()
                }
            }
        ).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && settings.hudBackdropStyle != HudBackdropStyle.SOLID) {
                null
            } else {
                pillBackground
            }
            if (!isVertical) {
                minimumWidth = horizontalBarWidthPx
            }
            setPadding(outerPadH, outerPadTop, outerPadH, outerPadBottom)
        }

        // Screenshot thumbnail on the left (14dp rounded corners) -> tap to open detail
        val thumbImage = ImageView(themedContext).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageResource(R.drawable.ic_hud_image)
            imageTintList = ColorStateList.valueOf(palette.onSurfaceVariant)
        }
        val thumbBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = thumbCornerPx
            if (styleSpec.useMonolithicTransparentPods) {
                setColor(Color.TRANSPARENT)
                setStroke(
                    (density * 0.75f).roundToInt().coerceAtLeast(1),
                    if (isDark) Color.argb(72, 255, 255, 255) else Color.argb(90, 0, 0, 0)
                )
            } else {
                setColor(palette.surfaceContainerHighest)
                setStroke(rimStrokePx, palette.outlineVariant)
            }
        }
        val thumbOutlineProvider = RoundedRectOutlineProvider(thumbCornerPx)
        val thumbCard = FrameLayout(themedContext).apply {
            background = thumbBg
            outlineProvider = thumbOutlineProvider
            clipToOutline = true
            contentDescription = "Open screenshot"
            addView(
                thumbImage,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
            attachExpressiveTap(thumbBg, { dims.thumbCornerPx }, { dims.thumbCornerPx * 0.72f }) {
                closeWithAnimation(OverlayAction.OpenViewer)
            }
        }

        val backdropView = DownsampledBlurBackdropView(
            context = themedContext,
            density = density,
            targetBlurDp = 56f
        )
        activeBackdropView = backdropView

        if (hasRealImage) {
            val reqW = if (isVertical) 160 else 220
            val reqH = if (isVertical) 240 else 280
            thumbLoadJob = bgScope.launch {
                for (attempt in 0 until 3) {
                    val bmp = ThumbnailCache.loadBitmapFast(
                        context = context,
                        uriString = screenshot.uriString,
                        filePath = screenshot.filePath,
                        reqWidth = reqW,
                        reqHeight = reqH
                    )
                    if (bmp != null) {
                        withContext(Dispatchers.Main) {
                            if (overlayDialog === dialog && dialog.isShowing) {
                                thumbImage.imageTintList = null
                                thumbImage.scaleType = ImageView.ScaleType.CENTER_CROP
                                thumbImage.setImageBitmap(bmp)
                            }
                        }
                        break
                    }
                    delay(65L)
                }
            }
        }

        val actionSlot = FrameLayout(themedContext)

        lateinit var mainActionsView: LinearLayout
        lateinit var timerActionsView: LinearLayout
        lateinit var moreActionsView: LinearLayout
        lateinit var ocrResultActionsView: LinearLayout
        lateinit var undoActionsView: LinearLayout
        lateinit var ocrResultTextView: TextView
        lateinit var ocrDeleteChip: TextView

        // Slim bottom auto-hide countdown hairline (pauses on touch or drag)
        val hairlineFill = View(themedContext).apply {
            background = pillDrawable(palette.primary, 99f * density)
            pivotX = 0f
        }
        val hairlineTrack = FrameLayout(themedContext).apply {
            background = pillDrawable(palette.hairlineTrack, 99f * density)
            clipToOutline = true
            addView(
                hairlineFill,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
        }

        val timeoutMs = settings.hudTimeoutMillis.coerceAtLeast(0L)

        fun startCountdown(durationMs: Long) {
            progressAnimator?.cancel()
            progressAnimator = null
            if (durationMs <= 0L) {
                hairlineFill.scaleX = 1f
                hairlineFill.alpha = 0.25f
                return
            }
            hairlineFill.alpha = 0.92f
            hairlineFill.scaleX = 1f
            progressAnimator = ObjectAnimator.ofFloat(hairlineFill, View.SCALE_X, 1f, 0f).apply {
                duration = durationMs
                interpolator = LinearInterpolator()
                addListener(object : AnimatorListenerAdapter() {
                    private var cancelled = false
                    override fun onAnimationCancel(animation: Animator) {
                        cancelled = true
                    }
                    override fun onAnimationEnd(animation: Animator) {
                        if (!cancelled && !isClosing) {
                            closeWithAnimation(OverlayAction.Dismiss)
                        }
                    }
                })
            }
            progressAnimator?.start()
        }

        fun showOnlySlot(target: View, pauseTimer: Boolean) {
            isSubMenuPaused = pauseTimer
            listOf(
                mainActionsView,
                timerActionsView,
                moreActionsView,
                ocrResultActionsView,
                undoActionsView
            ).forEach { v ->
                if (v === target) {
                    v.visibility = View.VISIBLE
                    v.alpha = 0f
                    v.animate().cancel()
                    v.animate().alpha(1f).setDuration(140L).start()
                } else {
                    v.animate().cancel()
                    v.alpha = 1f
                    v.visibility = View.GONE
                }
            }
            actionSlot.requestLayout()
            root.requestLayout()
            if (pauseTimer) pauseAutoHide() else resumeAutoHide()
        }

        fun enterUndoTrashMode(active: Boolean) {
            if (active) {
                showOnlySlot(undoActionsView, pauseTimer = false)
                onActionSelected(screenshot, OverlayAction.MoveToTrash)
                startCountdown(1_000L)
            } else {
                onActionSelected(screenshot, OverlayAction.UndoTrash)
                showOnlySlot(mainActionsView, pauseTimer = false)
                startCountdown(timeoutMs)
            }
        }

        fun buildPod(
            @DrawableRes iconRes: Int,
            desc: String,
            bgColor: Int,
            tintColor: Int,
            onClick: (FrameLayout, ImageView) -> Unit
        ): FrameLayout {
            // Monolithic glass surface: eliminate overlapping opaque sub-panels ("different light panels" glitch)
            val resolvedBg = if (styleSpec.useMonolithicTransparentPods) {
                if (bgColor == palette.surfaceContainerHighest) {
                    Color.TRANSPARENT
                } else {
                    val podAlpha = (styleSpec.podTintAlpha * 255f).roundToInt().coerceIn(0, 64)
                    Color.argb(podAlpha, Color.red(bgColor), Color.green(bgColor), Color.blue(bgColor))
                }
            } else {
                bgColor
            }
            val resolvedTint = if (styleSpec.useMonolithicTransparentPods && bgColor == palette.surfaceContainerHighest) {
                if (isDark) Color.WHITE else Color.rgb(20, 24, 34)
            } else {
                tintColor
            }
            val drawable = pillDrawable(resolvedBg, dims.podCornerPx)
            val iv = ImageView(themedContext).apply {
                setImageResource(iconRes)
                imageTintList = ColorStateList.valueOf(resolvedTint)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            val pod = FrameLayout(themedContext).apply {
                background = drawable
                contentDescription = desc
                addView(
                    iv,
                    FrameLayout.LayoutParams(dims.iconSize, dims.iconSize).apply { gravity = Gravity.CENTER }
                )
            }
            pod.attachExpressiveTap(drawable, { dims.podCornerPx }, { dims.podCornerPx * 0.62f }) { onClick(pod, iv) }
            podRecords.add(PodRecord(pod, iv, drawable) { dims.podCornerPx })
            return pod
        }

        fun buildInlineChip(
            label: String,
            bgColor: Int,
            textColor: Int,
            onClick: () -> Unit
        ): TextView {
            val radius = 14f * scaledDensity
            val drawable = pillDrawable(bgColor, radius)
            return TextView(themedContext).apply {
                text = label
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, (12f * scale).coerceIn(10.5f, 14f))
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                maxLines = 1
                isSingleLine = true
                gravity = Gravity.CENTER
                setPadding(dp(12f, scaledDensity), dp(6f, scaledDensity), dp(12f, scaledDensity), dp(6f, scaledDensity))
                background = drawable
                attachExpressiveTap(drawable, { radius }, { radius * 0.68f }, onClick)
            }
        }

        // 5 Clear Material 3 Expressive Tonal Pods
        fun createActionPods(): List<FrameLayout> = listOf(
            // 1. Keep (primaryContainer)
            buildPod(
                iconRes = R.drawable.ic_hud_keep,
                desc = "Keep screenshot",
                bgColor = palette.primaryContainer,
                tintColor = palette.onPrimaryContainer
            ) { _, _ ->
                closeWithAnimation(OverlayAction.KeepForever)
            },
            // 2. Timer (tertiaryContainer)
            buildPod(
                iconRes = R.drawable.ic_hud_timer,
                desc = "Set auto-delete timer",
                bgColor = palette.tertiaryContainer,
                tintColor = palette.onTertiaryContainer
            ) { _, _ ->
                showOnlySlot(timerActionsView, pauseTimer = true)
            },
            // 3. OCR / Copy Text (surfaceContainerHighest)
            buildPod(
                iconRes = R.drawable.ic_hud_ocr,
                desc = "Copy text or QR code",
                bgColor = palette.surfaceContainerHighest,
                tintColor = palette.onSurface
            ) { pod, iv ->
                pauseAutoHide()
                pod.alpha = 0.6f
                onActionSelected(
                    screenshot,
                    OverlayAction.RunOcrAndQr { feedback ->
                        mainHandler.post {
                            if (overlayDialog !== dialog || !dialog.isShowing) return@post
                            pod.alpha = 1f
                            if (feedback.autoBurned) {
                                closeWithAnimation(null)
                            } else if (feedback.success) {
                                iv.setImageResource(R.drawable.ic_hud_check)
                                iv.imageTintList = ColorStateList.valueOf(palette.primary)
                                ocrResultTextView.text = feedback.summaryLabel
                                ocrDeleteChip.visibility = View.VISIBLE
                                showOnlySlot(ocrResultActionsView, pauseTimer = false)
                                startCountdown(4_500L)
                            } else {
                                ocrResultTextView.text = feedback.summaryLabel
                                ocrDeleteChip.visibility = View.GONE
                                showOnlySlot(ocrResultActionsView, pauseTimer = false)
                                startCountdown(2_600L)
                            }
                        }
                    }
                )
            },
            // 4. Share (surfaceContainerHighest)
            buildPod(
                iconRes = R.drawable.ic_hud_share,
                desc = "Share screenshot",
                bgColor = palette.surfaceContainerHighest,
                tintColor = palette.onSurface
            ) { _, _ ->
                closeWithAnimation(OverlayAction.Share)
            },
            // 5. Delete (errorContainer)
            buildPod(
                iconRes = R.drawable.ic_hud_delete,
                desc = "Delete screenshot",
                bgColor = palette.errorContainer,
                tintColor = palette.onErrorContainer
            ) { _, _ ->
                enterUndoTrashMode(true)
            },
            // 6. More tools (3-dot menu: Pin, Edit, Smart Redact, Share & Burn)
            buildPod(
                iconRes = R.drawable.ic_hud_more,
                desc = "More tools",
                bgColor = palette.surfaceContainerHighest,
                tintColor = palette.onSurfaceVariant
            ) { _, _ ->
                showOnlySlot(moreActionsView, pauseTimer = true)
            }
        )

        // Inline OCR feedback strip
        ocrResultActionsView = LinearLayout(themedContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            ocrResultTextView = TextView(themedContext).apply {
                text = "Copied"
                setTextColor(palette.onSurface)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, (12.5f * scale).coerceIn(11f, 14.5f))
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                maxLines = 1
            }
            addView(
                ocrResultTextView,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(4f, scaledDensity)
                    marginEnd = dp(6f, scaledDensity)
                }
            )
            ocrDeleteChip = buildInlineChip("Delete", palette.errorContainer, palette.onErrorContainer) {
                enterUndoTrashMode(true)
            }
            addView(
                ocrDeleteChip,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36f, scaledDensity))
            )
        }

        val defaultTimerMins = settings.defaultAutoDeleteMinutes

        if (isVertical) {
            root.addView(
                thumbCard,
                LinearLayout.LayoutParams(thumbW, thumbH).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    bottomMargin = vGap
                }
            )

            mainActionsView = LinearLayout(themedContext).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                val pods = createActionPods()
                pods.forEachIndexed { idx, pod ->
                    val hasGap = idx < pods.lastIndex
                    addView(
                        pod,
                        LinearLayout.LayoutParams(podSize, podSize).apply {
                            if (hasGap) bottomMargin = vGap
                        }
                    )
                    verticalRowViews.add(pod to hasGap)
                }
            }

            timerActionsView = LinearLayout(themedContext).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                visibility = View.GONE
                val presets = listOf(1440L to "24h", 60L to "1h", 15L to "15m", 5L to "5m", 1L to "1m")
                presets.forEach { (mins, label) ->
                    val (chip, chipBg) = buildTimerChip(themedContext, label, palette, { dims.podCornerPx }, scale, highlighted = mins == defaultTimerMins) {
                        closeWithAnimation(OverlayAction.DeleteAfter(mins))
                    }
                    timerChips.add(chip to chipBg)
                    addView(chip, LinearLayout.LayoutParams(podSize, podSize).apply { bottomMargin = vGap })
                    verticalRowViews.add(chip to true)
                }
                val backPod = buildPod(R.drawable.ic_hud_back, "Back", palette.surfaceContainerHighest, palette.onSurface) { _, _ ->
                    showOnlySlot(mainActionsView, pauseTimer = false)
                }
                addView(backPod, LinearLayout.LayoutParams(podSize, podSize))
                verticalRowViews.add(backPod to false)
            }

            undoActionsView = LinearLayout(themedContext).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                visibility = View.GONE
                val trashLabel = TextView(themedContext).apply {
                    text = "Trashed"
                    setTextColor(palette.onErrorContainer)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    gravity = Gravity.CENTER
                    maxLines = 1
                }
                addView(
                    trashLabel,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = dp(6f, scaledDensity)
                    }
                )
                val undoPod = buildPod(R.drawable.ic_hud_undo, "Undo Delete", palette.primaryContainer, palette.onPrimaryContainer) { _, _ ->
                    enterUndoTrashMode(false)
                }
                addView(undoPod, LinearLayout.LayoutParams(podSize, podSize))
                verticalRowViews.add(undoPod to false)
            }

            moreActionsView = LinearLayout(themedContext).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                visibility = View.GONE
                val extraPods = listOf(
                    buildPod(R.drawable.ic_hud_pin, "Pin to screen", palette.primaryContainer, palette.onPrimaryContainer) { _, _ -> closeWithAnimation(OverlayAction.PinToScreen) },
                    buildPod(R.drawable.ic_hud_edit, "Crop & markup", palette.surfaceContainerHighest, palette.onSurface) { _, _ -> closeWithAnimation(OverlayAction.OpenEditor) },
                    buildPod(R.drawable.ic_hud_blur, "Smart redact", palette.tertiaryContainer, palette.onTertiaryContainer) { _, _ -> closeWithAnimation(OverlayAction.OpenSmartRedact) },
                    buildPod(R.drawable.ic_hud_burn_share, "Share & delete", palette.errorContainer, palette.onErrorContainer) { _, _ -> closeWithAnimation(OverlayAction.ShareAndBurn) },
                    buildPod(R.drawable.ic_hud_reminder, "Set reminder", palette.tertiaryContainer, palette.onTertiaryContainer) { _, _ -> closeWithAnimation(OverlayAction.OpenReminder) },
                    buildPod(R.drawable.ic_hud_back, "Back", palette.surfaceContainerHighest, palette.onSurface) { _, _ -> showOnlySlot(mainActionsView, pauseTimer = false) }
                )
                extraPods.forEachIndexed { idx, pod ->
                    val hasGap = idx < extraPods.lastIndex
                    addView(pod, LinearLayout.LayoutParams(podSize, podSize).apply { if (hasGap) bottomMargin = vGap })
                    verticalRowViews.add(pod to hasGap)
                }
            }

            actionSlot.addView(mainActionsView)
            actionSlot.addView(timerActionsView)
            actionSlot.addView(moreActionsView)
            actionSlot.addView(ocrResultActionsView)
            actionSlot.addView(undoActionsView)
            root.addView(actionSlot, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        } else {
            val contentRow = LinearLayout(themedContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            contentRow.addView(
                thumbCard,
                LinearLayout.LayoutParams(thumbW, thumbH).apply { marginEnd = thumbGap }
            )

            mainActionsView = LinearLayout(themedContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val pods = createActionPods()
                pods.forEachIndexed { idx, pod ->
                    val hasGap = idx < pods.lastIndex
                    val cell = FrameLayout(themedContext).apply {
                        addView(pod, FrameLayout.LayoutParams(podSize, podSize).apply { gravity = Gravity.CENTER })
                    }
                    addView(
                        cell,
                        LinearLayout.LayoutParams(0, podSize, 1f).apply {
                            if (hasGap) marginEnd = podGap
                        }
                    )
                    podCells.add(cell to hasGap)
                }
            }

            timerActionsView = LinearLayout(themedContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                visibility = View.GONE
                val backPod = buildPod(R.drawable.ic_hud_back, "Back", palette.surfaceContainerHighest, palette.onSurface) { _, _ ->
                    showOnlySlot(mainActionsView, pauseTimer = false)
                }
                addView(backPod, LinearLayout.LayoutParams(podSize, podSize).apply { marginEnd = dp(5f, scaledDensity) })
                podCells.add(backPod to true)
                val presets = listOf(1L to "1m", 5L to "5m", 15L to "15m", 60L to "1h", 1440L to "24h")
                presets.forEachIndexed { idx, (mins, label) ->
                    val (chip, chipBg) = buildTimerChip(themedContext, label, palette, { 13f * density * dims.scale }, scale, highlighted = mins == defaultTimerMins) {
                        closeWithAnimation(OverlayAction.DeleteAfter(mins))
                    }
                    timerChips.add(chip to chipBg)
                    val hasGap = idx < presets.lastIndex
                    addView(
                        chip,
                        LinearLayout.LayoutParams(0, podSize, 1f).apply {
                            if (hasGap) marginEnd = dp(4f, scaledDensity)
                        }
                    )
                    podCells.add(chip to hasGap)
                }
            }

            undoActionsView = LinearLayout(themedContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                visibility = View.GONE
                val msg = TextView(themedContext).apply {
                    text = if (settings.trashRetentionDays > 0) "Moved to Trash" else "Deleted"
                    setTextColor(palette.onSurface)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, (13f * scale).coerceIn(11.5f, 15f))
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    maxLines = 1
                }
                addView(
                    msg,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginStart = dp(6f, scaledDensity)
                        marginEnd = dp(8f, scaledDensity)
                    }
                )
                val undoRadius = 14f * scaledDensity
                val undoBg = pillDrawable(palette.primaryContainer, undoRadius)
                val undoButton = LinearLayout(themedContext).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    background = undoBg
                    contentDescription = "Undo Delete"
                    setPadding(dp(14f, scaledDensity), dp(8f, scaledDensity), dp(14f, scaledDensity), dp(8f, scaledDensity))
                    val undoIcon = ImageView(themedContext).apply {
                        setImageResource(R.drawable.ic_hud_undo)
                        imageTintList = ColorStateList.valueOf(palette.onPrimaryContainer)
                        scaleType = ImageView.ScaleType.FIT_CENTER
                    }
                    addView(
                        undoIcon,
                        LinearLayout.LayoutParams(dp(17f, scaledDensity), dp(17f, scaledDensity)).apply {
                            marginEnd = dp(6f, scaledDensity)
                        }
                    )
                    val undoText = TextView(themedContext).apply {
                        text = "Undo"
                        setTextColor(palette.onPrimaryContainer)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, (13f * scale).coerceIn(11.5f, 15f))
                        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                        maxLines = 1
                    }
                    addView(undoText)
                    attachExpressiveTap(undoBg, { undoRadius }, { undoRadius * 0.65f }) { enterUndoTrashMode(false) }
                }
                addView(undoButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, podSize))
            }

            moreActionsView = LinearLayout(themedContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                visibility = View.GONE
                val extraPods = listOf(
                    buildPod(R.drawable.ic_hud_back, "Back", palette.surfaceContainerHighest, palette.onSurface) { _, _ -> showOnlySlot(mainActionsView, pauseTimer = false) },
                    buildPod(R.drawable.ic_hud_pin, "Pin to screen", palette.primaryContainer, palette.onPrimaryContainer) { _, _ -> closeWithAnimation(OverlayAction.PinToScreen) },
                    buildPod(R.drawable.ic_hud_edit, "Crop & markup", palette.surfaceContainerHighest, palette.onSurface) { _, _ -> closeWithAnimation(OverlayAction.OpenEditor) },
                    buildPod(R.drawable.ic_hud_blur, "Smart redact", palette.tertiaryContainer, palette.onTertiaryContainer) { _, _ -> closeWithAnimation(OverlayAction.OpenSmartRedact) },
                    buildPod(R.drawable.ic_hud_burn_share, "Share & delete", palette.errorContainer, palette.onErrorContainer) { _, _ -> closeWithAnimation(OverlayAction.ShareAndBurn) },
                    buildPod(R.drawable.ic_hud_reminder, "Set reminder", palette.tertiaryContainer, palette.onTertiaryContainer) { _, _ -> closeWithAnimation(OverlayAction.OpenReminder) }
                )
                extraPods.forEachIndexed { idx, pod ->
                    val hasGap = idx < extraPods.lastIndex
                    val cell = FrameLayout(themedContext).apply {
                        addView(pod, FrameLayout.LayoutParams(podSize, podSize).apply { gravity = Gravity.CENTER })
                    }
                    addView(
                        cell,
                        LinearLayout.LayoutParams(0, podSize, 1f).apply {
                            if (hasGap) marginEnd = podGap
                        }
                    )
                    podCells.add(cell to hasGap)
                }
            }

            listOf(
                mainActionsView,
                timerActionsView,
                moreActionsView,
                ocrResultActionsView,
                undoActionsView
            ).forEach { v ->
                actionSlot.addView(
                    v,
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                )
            }

            contentRow.addView(actionSlot, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            root.addView(contentRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        // Slim bottom auto-hide countdown hairline inside pill
        val hairlineH = dp(2.5f, density).coerceAtLeast(2)
        val hairlineW = if (isVertical) dp(28f, scaledDensity) else ViewGroup.LayoutParams.MATCH_PARENT
        root.addView(
            hairlineTrack,
            LinearLayout.LayoutParams(hairlineW, hairlineH).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(6f, scaledDensity)
                if (!isVertical) {
                    marginStart = dp(12f, scaledDensity)
                    marginEnd = dp(12f, scaledDensity)
                }
            }
        )

        val glassOutlineProvider = RoundedRectOutlineProvider(pillCornerPx)
        backdropView.visibility = View.GONE
        val fresnelRimView = if (styleSpec.useDualArcFresnelRim) {
            object : View(themedContext) {
                private val boundsF = RectF()
                override fun onDraw(canvas: Canvas) {
                    if (width > 2 && height > 2) {
                        boundsF.set(0f, 0f, width.toFloat(), height.toFloat())
                        LiquidGlass.drawDualArcFresnelRim(canvas, boundsF, dims.pillCornerPx, density, isDark)
                    }
                }
            }.apply {
                isClickable = false
                isFocusable = false
            }
        } else null

        val glassHost = FrameLayout(themedContext).apply {
            outlineProvider = glassOutlineProvider
            clipToOutline = true
            elevation = if (styleSpec.shadowElevationDp > 0f) dp(styleSpec.shadowElevationDp, density).toFloat() else 0f
            if (!isVertical) {
                minimumWidth = horizontalBarWidthPx
            }
            addView(
                root,
                FrameLayout.LayoutParams(
                    if (isVertical) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
            if (fresnelRimView != null) {
                addView(
                    fresnelRimView,
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                )
            }
        }

        // Smooth live in-place pinch resizing without tearing down or recreating the Dialog
        liveResizeCallback = { newScale ->
            val oldCenterX = currentWinX + (measuredWinW / 2)
            val oldCenterY = currentWinY + (measuredWinH / 2)
            val d = computeDims(newScale)
            dims = d

            pillBackground.cornerRadius = d.pillCornerPx
            glassOutlineProvider.radiusPx = d.pillCornerPx
            glassHost.invalidateOutline()

            thumbBg.cornerRadius = d.thumbCornerPx
            thumbOutlineProvider.radiusPx = d.thumbCornerPx
            thumbCard.invalidateOutline()

            root.setPadding(d.outerPad, d.outerPad, d.outerPad, d.outerPad)
            if (!isVertical) {
                root.minimumWidth = d.horizontalBarWidthPx
                glassHost.minimumWidth = d.horizontalBarWidthPx
            }

            (thumbCard.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.width = d.thumbW
                lp.height = d.thumbH
                if (isVertical) lp.bottomMargin = d.vGap else lp.marginEnd = d.thumbGap
                thumbCard.layoutParams = lp
            }

            podRecords.forEach { rec ->
                rec.drawable.cornerRadius = rec.cornerProvider()
                rec.pod.layoutParams?.let { lp ->
                    lp.width = d.podSize
                    lp.height = d.podSize
                    rec.pod.layoutParams = lp
                }
                rec.icon.layoutParams?.let { lp ->
                    lp.width = d.iconSize
                    lp.height = d.iconSize
                    rec.icon.layoutParams = lp
                }
            }

            podCells.forEach { (view, hasGap) ->
                (view.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                    lp.height = d.podSize
                    if (lp.weight == 0f) lp.width = d.podSize
                    lp.marginEnd = if (hasGap) d.podGap else 0
                    view.layoutParams = lp
                }
            }

            verticalRowViews.forEach { (view, hasGap) ->
                (view.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                    lp.width = d.podSize
                    lp.height = d.podSize
                    lp.bottomMargin = if (hasGap) d.vGap else 0
                    view.layoutParams = lp
                }
            }

            timerChips.forEach { (chip, bg) ->
                bg.cornerRadius = if (isVertical) d.podCornerPx else 13f * density * d.scale
                chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, (11.5f * d.scale).coerceIn(10f, 14f))
            }

            (hairlineTrack.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                if (isVertical) lp.width = dp(28f, density * d.scale)
                lp.topMargin = dp(6f, density * d.scale)
                hairlineTrack.layoutParams = lp
            }

            if (dialog.isShowing) {
                val newWinW = if (isVertical) {
                    maxOf(d.thumbW, d.podSize) + (d.outerPad * 2)
                } else {
                    d.horizontalBarWidthPx
                }
                val newWinH = if (isVertical) {
                    d.outerPad * 2 + d.thumbH + d.vGap + (d.podSize * 6) + (d.vGap * 5) + dp(12f, density * d.scale)
                } else {
                    d.outerPad * 2 + maxOf(d.thumbH, d.podSize) + dp(11f, density * d.scale)
                }
                measuredWinW = newWinW
                measuredWinH = newWinH
                val (cx, cy) = computeClampedXY(oldCenterX - newWinW / 2, oldCenterY - newWinH / 2)
                currentWinX = cx
                currentWinY = cy
                val p = win.attributes
                p.width = if (isVertical) WindowManager.LayoutParams.WRAP_CONTENT else d.horizontalBarWidthPx
                p.x = cx
                p.y = cy
                runCatching { win.attributes = p }
            }
            root.requestLayout()
        }

        root.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            val w = right - left
            val h = bottom - top
            if (w > 0 && h > 0 && (w != measuredWinW || h != measuredWinH || !hasAppliedInitialLayoutPos)) {
                measuredWinW = w
                measuredWinH = h
                backdropView.updateTargetSize(w, h)
                if (!hasAppliedInitialLayoutPos) {
                    hasAppliedInitialLayoutPos = true
                    val (exactX, exactY) = resolveInitialXY()
                    currentWinX = exactX
                    currentWinY = exactY
                    applyWindowFrame(exactX, exactY, win.attributes.alpha)
                } else {
                    val (cx, cy) = computeClampedXY(currentWinX, currentWinY)
                    if (cx != currentWinX || cy != currentWinY) {
                        currentWinX = cx
                        currentWinY = cy
                        applyWindowFrame(cx, cy, win.attributes.alpha)
                    }
                }
            }
        }

        dialog.setContentView(
            glassHost,
            ViewGroup.LayoutParams(targetWindowWidth, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        win.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && settings.hudBackdropStyle != HudBackdropStyle.SOLID) {
            win.setBackgroundDrawable(pillBackground)
            val liveBlurPx = (styleSpec.effectiveBlurDp(blurStrength) * density).roundToInt().coerceIn(0, 96)
            runCatching { win.setBackgroundBlurRadius(liveBlurPx) }
        } else {
            win.setBackgroundDrawable(GradientDrawable().apply { setColor(Color.TRANSPARENT) })
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching { win.setBackgroundBlurRadius(0) }
            }
        }
        win.setLayout(targetWindowWidth, ViewGroup.LayoutParams.WRAP_CONTENT)

        val attrs = win.attributes.apply {
            type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
            flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
            format = PixelFormat.TRANSLUCENT
            width = targetWindowWidth
            height = WindowManager.LayoutParams.WRAP_CONTENT
            gravity = Gravity.TOP or Gravity.START
            x = currentWinX
            y = (currentWinY + if (slideFromTop) -enterSlidePx else enterSlidePx).roundToInt()
            alpha = 0f
            windowAnimations = 0
        }
        win.attributes = attrs
        overlayDialog = dialog

        try {
            dialog.show()
            if (!isVertical && win.attributes.width != horizontalBarWidthPx) {
                win.setLayout(horizontalBarWidthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            // Silky 120Hz AndroidX SpringAnimation entrance (zero per-frame WindowManager IPC, zero double-blur)
            applyWindowFrame(currentWinX, currentWinY, 1f)
            glassHost.setLayerType(View.LAYER_TYPE_HARDWARE, null)
            glassHost.alpha = 0f
            glassHost.scaleX = 0.90f
            glassHost.scaleY = 0.90f
            glassHost.translationY = if (slideFromTop) -enterSlidePx else enterSlidePx
            glassHost.animate().alpha(1f).setDuration(140L).setInterpolator(DecelerateInterpolator()).start()
            val springScaleX = SpringAnimation(glassHost, DynamicAnimation.SCALE_X, 1f).apply {
                spring.stiffness = 620f
                spring.dampingRatio = 0.76f
            }
            val springScaleY = SpringAnimation(glassHost, DynamicAnimation.SCALE_Y, 1f).apply {
                spring.stiffness = 620f
                spring.dampingRatio = 0.76f
            }
            val springTransY = SpringAnimation(glassHost, DynamicAnimation.TRANSLATION_Y, 0f).apply {
                spring.stiffness = 620f
                spring.dampingRatio = 0.76f
                addEndListener { _, _, _, _ ->
                    glassHost.setLayerType(View.LAYER_TYPE_NONE, null)
                }
            }
            springScaleX.start()
            springScaleY.start()
            springTransY.start()
            startCountdown(timeoutMs)
        } catch (_: Exception) {
            dismissOverlay(notifyClosed = true)
        }
    }

    private fun buildTimerChip(
        ctx: Context,
        label: String,
        palette: HudPalette,
        cornerPxProvider: () -> Float,
        scale: Float,
        highlighted: Boolean,
        onClick: () -> Unit
    ): Pair<TextView, GradientDrawable> {
        val drawable = pillDrawable(
            if (highlighted) palette.primaryContainer else palette.tertiaryContainer,
            cornerPxProvider()
        )
        val tv = TextView(ctx).apply {
            text = label
            setTextColor(if (highlighted) palette.onPrimaryContainer else palette.onTertiaryContainer)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, (11.5f * scale).coerceIn(10f, 13.5f))
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 1
            isSingleLine = true
            setPadding(0, 0, 0, 0)
            gravity = Gravity.CENTER
            background = drawable
            attachExpressiveTap(drawable, cornerPxProvider, { cornerPxProvider() * 0.65f }, onClick)
        }
        return tv to drawable
    }

    /**
     * Press scale to 0.95f with subtle corner morph + haptic feedback on tap.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun View.attachExpressiveTap(
        drawable: GradientDrawable,
        restingCornerProvider: () -> Float,
        pressedCornerProvider: () -> Float,
        onClick: () -> Unit
    ) {
        isClickable = true
        var cornerAnim: ValueAnimator? = null
        fun animateCorner(toRadius: Float, durationMs: Long) {
            cornerAnim?.cancel()
            cornerAnim = ValueAnimator.ofFloat(drawable.cornerRadius, toRadius).apply {
                duration = durationMs
                addUpdateListener { drawable.cornerRadius = it.animatedValue as Float }
                start()
            }
        }
        setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate()
                        .scaleX(0.95f)
                        .scaleY(0.95f)
                        .setDuration(75L)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                    animateCorner(pressedCornerProvider(), 75L)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(190L)
                        .setInterpolator(OvershootInterpolator(1.8f))
                        .start()
                    animateCorner(restingCornerProvider(), 190L)
                }
            }
            false
        }
        setOnClickListener { v ->
            performHaptic(v, HapticFeedbackConstants.KEYBOARD_TAP)
            onClick()
        }
    }

    private fun performHaptic(view: View?, constant: Int) {
        runCatching { view?.performHapticFeedback(constant) }
    }

    private fun pillDrawable(color: Int, radiusPx: Float): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusPx
        setColor(color)
    }

    private fun dp(value: Float, density: Float): Int = (value * density).roundToInt()

    private fun resolveDarkMode(mode: AppThemeMode): Boolean = when (mode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> {
            (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        }
    }

    /**
     * Resolves Material 3 Expressive surface and tonal container colors (dynamic on Android 12+).
     */
    private fun resolvePalette(isDark: Boolean): HudPalette {
        fun dynColor(resId: Int): Int? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { ContextCompat.getColor(context, resId) }.getOrNull()
        } else null

        fun withAlpha(rgb: Int, alphaByte: Int): Int = (rgb and 0x00FFFFFF) or ((alphaByte and 0xFF) shl 24)

        return if (isDark) {
            val primary = dynColor(android.R.color.system_accent1_200) ?: 0xFF80DEEA.toInt()
            val primaryContainer = dynColor(android.R.color.system_accent1_700) ?: 0xFF004F58.toInt()
            val onPrimaryContainer = dynColor(android.R.color.system_accent1_100) ?: 0xFFBCEFF5.toInt()
            val tertiaryContainer = dynColor(android.R.color.system_accent3_700) ?: 0xFF4F3810.toInt()
            val onTertiaryContainer = dynColor(android.R.color.system_accent3_100) ?: 0xFFFFDFB0.toInt()
            val surfaceHigh = dynColor(android.R.color.system_neutral1_800) ?: 0xFF21262D.toInt()
            val surfaceHighest = dynColor(android.R.color.system_neutral1_700) ?: 0xFF2E343D.toInt()
            val outline = dynColor(android.R.color.system_neutral2_600) ?: 0xFF4A5360.toInt()
            HudPalette(
                surfaceContainerHigh = withAlpha(surfaceHigh, 0xF5),
                outlineVariant = withAlpha(outline, 0xB8),
                primary = primary,
                primaryContainer = primaryContainer,
                onPrimaryContainer = onPrimaryContainer,
                tertiaryContainer = tertiaryContainer,
                onTertiaryContainer = onTertiaryContainer,
                surfaceContainerHighest = surfaceHighest,
                onSurface = 0xFFEFF3F8.toInt(),
                onSurfaceVariant = 0xFFABB4C2.toInt(),
                errorContainer = 0xFF601A1A.toInt(),
                onErrorContainer = 0xFFFFDAD6.toInt(),
                hairlineTrack = 0x28FFFFFF
            )
        } else {
            val primary = dynColor(android.R.color.system_accent1_600) ?: 0xFF006874.toInt()
            val primaryContainer = dynColor(android.R.color.system_accent1_100) ?: 0xFFB8EDF4.toInt()
            val onPrimaryContainer = dynColor(android.R.color.system_accent1_900) ?: 0xFF002024.toInt()
            val tertiaryContainer = dynColor(android.R.color.system_accent3_100) ?: 0xFFFFE5BC.toInt()
            val onTertiaryContainer = dynColor(android.R.color.system_accent3_900) ?: 0xFF332000.toInt()
            val surfaceHigh = dynColor(android.R.color.system_neutral1_50) ?: 0xFFF1F4F7.toInt()
            val surfaceHighest = dynColor(android.R.color.system_neutral1_100) ?: 0xFFE3E8EE.toInt()
            val outline = dynColor(android.R.color.system_neutral2_300) ?: 0xFFBAC4D0.toInt()
            HudPalette(
                surfaceContainerHigh = withAlpha(surfaceHigh, 0xF8),
                outlineVariant = withAlpha(outline, 0xC8),
                primary = primary,
                primaryContainer = primaryContainer,
                onPrimaryContainer = onPrimaryContainer,
                tertiaryContainer = tertiaryContainer,
                onTertiaryContainer = onTertiaryContainer,
                surfaceContainerHighest = surfaceHighest,
                onSurface = 0xFF141B22.toInt(),
                onSurfaceVariant = 0xFF4F5A68.toInt(),
                errorContainer = 0xFFFFDAD6.toInt(),
                onErrorContainer = 0xFF690005.toInt(),
                hairlineTrack = 0x1F000000
            )
        }
    }

    private fun resolveSafeScreenMetrics(windowManager: WindowManager, density: Float): SafeScreenMetrics {
        val dm = context.resources.displayMetrics
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return runCatching {
                val wm = windowManager.currentWindowMetrics
                val bounds: Rect = wm.bounds
                val w = if (bounds.width() > 0) bounds.width() else dm.widthPixels
                val h = if (bounds.height() > 0) bounds.height() else dm.heightPixels
                val insets = wm.windowInsets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.statusBars() or
                        WindowInsets.Type.navigationBars() or
                        WindowInsets.Type.displayCutout()
                )
                SafeScreenMetrics(
                    screenWidth = w,
                    screenHeight = h,
                    safeLeft = insets.left,
                    safeTop = insets.top,
                    safeRight = (w - insets.right).coerceAtLeast(insets.left + 1),
                    safeBottom = (h - insets.bottom).coerceAtLeast(insets.top + 1)
                )
            }.getOrElse {
                SafeScreenMetrics(
                    screenWidth = dm.widthPixels,
                    screenHeight = dm.heightPixels,
                    safeLeft = 0,
                    safeTop = dp(32f, density),
                    safeRight = dm.widthPixels,
                    safeBottom = dm.heightPixels - dp(32f, density)
                )
            }
        }
        return SafeScreenMetrics(
            screenWidth = dm.widthPixels,
            screenHeight = dm.heightPixels,
            safeLeft = 0,
            safeTop = dp(32f, density),
            safeRight = dm.widthPixels,
            safeBottom = dm.heightPixels - dp(32f, density)
        )
    }

    fun dismissOverlay(notifyClosed: Boolean = false) {
        thumbLoadJob?.cancel()
        thumbLoadJob = null
        progressAnimator?.cancel()
        progressAnimator = null
        windowAnimator?.cancel()
        windowAnimator = null
        mainHandler.removeCallbacksAndMessages(null)
        activeBackdropView?.release()
        activeBackdropView = null
        overlayDialog?.let { d ->
            runCatching { if (d.isShowing) d.dismiss() }
        }
        overlayDialog = null
        if (notifyClosed) {
            onOverlayFullyClosed()
        }
    }

    private class RoundedRectOutlineProvider(var radiusPx: Float) : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
        }
    }

    /**
     * Supports free drag-to-place anywhere on screen (when unlocked) and direct 2-finger
     * pinch-to-resize while pausing the countdown hairline on touch/drag/pinch.
     */
    private class DraggableOverlayContainer(
        context: Context,
        private val density: Float,
        private val isDragLocked: () -> Boolean,
        private val onTouchActiveChange: (Boolean) -> Unit,
        private val onPinchStart: () -> Unit,
        private val onPinchScale: (Float) -> Unit,
        private val onPinchEnd: () -> Unit,
        private val onDragStart: () -> Unit,
        private val onDragDelta: (dx: Float, dy: Float) -> Unit,
        private val onDragEnd: (velX: Float, velY: Float) -> Unit,
        private val onSwipeDismiss: () -> Unit = {}
    ) : LinearLayout(context) {

        private val touchSlop = maxOf(ViewConfiguration.get(context).scaledTouchSlop.toFloat(), 10f * density)
        private val minPinchSpanPx = 16f * density
        private var downRawX = 0f
        private var downRawY = 0f
        private var lastRawX = 0f
        private var lastRawY = 0f
        private var isDragging = false
        private var isPinching = false
        private var lastPinchSpan = 0f
        private var velocityTracker: VelocityTracker? = null

        private fun computeSpan(ev: MotionEvent): Float {
            if (ev.pointerCount < 2) return 0f
            val dx = ev.getX(1) - ev.getX(0)
            val dy = ev.getY(1) - ev.getY(0)
            return hypot(dx.toDouble(), dy.toDouble()).toFloat()
        }

        private fun finishPinch() {
            if (isPinching) {
                isPinching = false
                lastPinchSpan = 0f
                onPinchEnd()
            }
        }

        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    onTouchActiveChange(true)
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    if (ev.pointerCount >= 2 && !isPinching) {
                        val span = computeSpan(ev)
                        if (span >= minPinchSpanPx) {
                            isPinching = true
                            isDragging = false
                            lastPinchSpan = span
                            velocityTracker?.recycle()
                            velocityTracker = null
                            onPinchStart()
                            // Cancel any child press highlight cleanly before taking over pinch
                            val cancelEv = MotionEvent.obtain(ev).apply {
                                action = MotionEvent.ACTION_CANCEL
                            }
                            super.dispatchTouchEvent(cancelEv)
                            cancelEv.recycle()
                            return true
                        }
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (isPinching && ev.pointerCount >= 2) {
                        val span = computeSpan(ev)
                        if (span >= minPinchSpanPx && lastPinchSpan > 0f) {
                            val factor = (span / lastPinchSpan).coerceIn(0.85f, 1.18f)
                            lastPinchSpan = span
                            onPinchScale(factor)
                        }
                        return true
                    }
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    if (isPinching && ev.pointerCount - 1 < 2) {
                        finishPinch()
                        return true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (isPinching) {
                        finishPinch()
                        onTouchActiveChange(false)
                        return true
                    }
                    if (!isDragging) onTouchActiveChange(false)
                }
            }
            if (isPinching) return true
            return super.dispatchTouchEvent(ev)
        }

        private var isMoveMode = false
        private var isSwipeDismiss = false
        private val longPressUnlockRunnable = Runnable {
            if (!isDragLocked() && !isSwipeDismiss && !isPinching) {
                isMoveMode = true
                isDragging = true
                playSoundEffect(SoundEffectConstants.CLICK)
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                animate().scaleX(1.04f).scaleY(1.04f).setDuration(120L).start()
                onDragStart()
            }
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            if (isPinching || ev.pointerCount >= 2) {
                removeCallbacks(longPressUnlockRunnable)
                return true
            }
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    lastRawX = ev.rawX
                    lastRawY = ev.rawY
                    isDragging = false
                    isMoveMode = false
                    isSwipeDismiss = false
                    velocityTracker?.recycle()
                    velocityTracker = VelocityTracker.obtain().also { it.addMovement(ev) }
                    if (!isDragLocked()) {
                        postDelayed(longPressUnlockRunnable, 260L)
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    velocityTracker?.addMovement(ev)
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    if (!isMoveMode && !isSwipeDismiss && hypot(dx.toDouble(), dy.toDouble()) > touchSlop) {
                        removeCallbacks(longPressUnlockRunnable)
                        isSwipeDismiss = true
                        isDragging = true
                        lastRawX = ev.rawX
                        lastRawY = ev.rawY
                        onDragStart()
                        return true
                    }
                    if (isMoveMode) return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    removeCallbacks(longPressUnlockRunnable)
                    if (isMoveMode) {
                        animate().scaleX(1f).scaleY(1f).setDuration(120L).start()
                    }
                    isDragging = false
                    isMoveMode = false
                    isSwipeDismiss = false
                    velocityTracker?.recycle()
                    velocityTracker = null
                }
            }
            return super.onInterceptTouchEvent(ev)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (isPinching) return true
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    if (isDragging) {
                        velocityTracker?.addMovement(event)
                        val dx = event.rawX - lastRawX
                        val dy = event.rawY - lastRawY
                        lastRawX = event.rawX
                        lastRawY = event.rawY
                        if (isMoveMode) {
                            onDragDelta(dx, dy)
                        } else if (isSwipeDismiss) {
                            val totalDx = event.rawX - downRawX
                            val totalDy = event.rawY - downRawY
                            translationX = totalDx
                            translationY = totalDy
                            val dist = hypot(totalDx.toDouble(), totalDy.toDouble()).toFloat()
                            alpha = (1f - (dist / (220f * density))).coerceIn(0.25f, 1f)
                        }
                        return true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    removeCallbacks(longPressUnlockRunnable)
                    if (isDragging) {
                        val wasMove = isMoveMode
                        val wasSwipe = isSwipeDismiss
                        isDragging = false
                        isMoveMode = false
                        isSwipeDismiss = false
                        val tracker = velocityTracker
                        tracker?.computeCurrentVelocity(1000)
                        val vx = tracker?.xVelocity ?: 0f
                        val vy = tracker?.yVelocity ?: 0f
                        tracker?.recycle()
                        velocityTracker = null
                        if (wasMove) {
                            animate().scaleX(1f).scaleY(1f).setDuration(120L).start()
                            onDragEnd(vx, vy)
                        } else if (wasSwipe) {
                            val totalDx = event.rawX - downRawX
                            val totalDy = event.rawY - downRawY
                            val dist = hypot(totalDx.toDouble(), totalDy.toDouble()).toFloat()
                            val speed = hypot(vx.toDouble(), vy.toDouble()).toFloat()
                            if (dist > 54f * density || speed > 550f * density) {
                                // Fluid directional exit in the exact swipe direction
                                val flingX = if (abs(totalDx) >= abs(totalDy)) (if (totalDx >= 0f) 320f * density else -320f * density) else totalDx * 1.4f
                                val flingY = if (abs(totalDy) > abs(totalDx)) (if (totalDy >= 0f) 260f * density else -260f * density) else totalDy * 1.4f
                                animate()
                                    .translationX(flingX)
                                    .translationY(flingY)
                                    .alpha(0f)
                                    .setDuration(175L)
                                    .setInterpolator(DecelerateInterpolator(1.7f))
                                    .withEndAction { onSwipeDismiss() }
                                    .start()
                            } else {
                                // Fluid spring snap-back if swipe was too short
                                animate()
                                    .translationX(0f)
                                    .translationY(0f)
                                    .alpha(1f)
                                    .setDuration(200L)
                                    .setInterpolator(OvershootInterpolator(1.1f))
                                    .start()
                            }
                        }
                        return true
                    }
                }
            }
            return super.onTouchEvent(event)
        }
    }
}
