package com.example.service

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
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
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
import com.example.R
import com.example.data.AppThemeMode
import com.example.data.HudPosition
import com.example.data.ScreenshotEntity
import com.example.data.ThumbnailCache
import com.example.data.UserPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Zero-Compose, pure native Android View floating screenshot action bar.
 * Inflates in milliseconds with minimal RAM (~1-2 MB) when waking from cold idle,
 * runs hardware RenderThread 120Hz spring animations, and renders frosted glass via
 * a 1/4-scale (1/16th-pixel) downsampled hardware-cached RenderEffect backdrop.
 */
class OverlayManager(
    private val context: Context,
    private val userPreferences: UserPreferences,
    private val onActionSelected: (ScreenshotEntity, action: OverlayAction) -> Unit,
    private val onOverlayFullyClosed: () -> Unit = {}
) {
    sealed class OverlayAction {
        data object KeepForever : OverlayAction()
        data object DeleteNow : OverlayAction()
        data class DeleteAfter(val minutes: Long) : OverlayAction()
        data object Share : OverlayAction()
        data object Edit : OverlayAction()
        data object Copy : OverlayAction()
        data object OpenViewer : OverlayAction()
        data object Dismiss : OverlayAction()
    }

    private data class HudPalette(
        val isDark: Boolean,
        val glassBg: Int,
        val glassBorder: Int,
        val primary: Int,
        val primaryBg: Int,
        val onPrimaryContainer: Int,
        val neutralBg: Int,
        val onSurface: Int,
        val onSurfaceMuted: Int,
        val trackBg: Int,
        val mint: Int,
        val mintBg: Int,
        val amber: Int,
        val amberBg: Int,
        val crimson: Int,
        val crimsonBg: Int,
        val cyan: Int,
        val cyanBg: Int
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val bgScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var overlayDialog: Dialog? = null
    private var activeBackdropView: DownsampledBlurBackdropView? = null
    private var thumbLoadJob: Job? = null
    private var windowAnimator: ValueAnimator? = null
    private var progressAnimator: ObjectAnimator? = null
    private var isClosing = false

    fun showOverlay(screenshot: ScreenshotEntity) {
        dismissOverlay(notifyClosed = false)
        isClosing = false

        val settings = userPreferences.settings.value
        val hudPosition = settings.hudPosition
        val isVertical = hudPosition.isVertical
        val isBottom = hudPosition == HudPosition.BOTTOM_DOCK
        val hapticsEnabled = settings.hapticsEnabled

        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val density = context.resources.displayMetrics.density
        val (screenWidthPx, navBottomInsetPx, statusTopInsetPx) = resolveWindowMetrics(windowManager, density)
        val maxRefresh = resolveMaxRefreshRate()
        val isDark = resolveDarkMode(settings.themeMode)
        val hasRealImage = screenshot.uriString.isNotBlank() || screenshot.filePath.isNotBlank()
        val crossBlurSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { windowManager.isCrossWindowBlurEnabled }.getOrDefault(false)
        val palette = resolvePalette(isDark, crossBlurSupported || hasRealImage)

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

        val baseX = if (isVertical) dp(10f, density) else 0
        val baseY = when (hudPosition) {
            HudPosition.RIGHT_VERTICAL -> navBottomInsetPx + dp(68f, density)
            HudPosition.BOTTOM_DOCK -> navBottomInsetPx + dp(14f, density)
            HudPosition.TOP_ISLAND -> statusTopInsetPx + dp(10f, density)
        }

        val horizontalBarWidthPx = (screenWidthPx - dp(24f, density))
            .coerceIn(dp(296f, density), dp(460f, density))
        val targetWindowWidth = if (isVertical) {
            WindowManager.LayoutParams.WRAP_CONTENT
        } else {
            horizontalBarWidthPx
        }

        // Exact rounded glass outline used by SurfaceFlinger to clip live cross-window blur
        val glassDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 28f * density
            setColor(palette.glassBg)
            setStroke(dp(1f, density).coerceAtLeast(1), palette.glassBorder)
        }

        val enterSlidePx = if (isVertical) 82f * density else 94f * density

        fun updateWindowTransform(dxPx: Float, dyPx: Float, windowAlpha: Float) {
            if (!dialog.isShowing) return
            val p = win.attributes
            p.x = (baseX - dxPx).roundToInt()
            p.y = when (hudPosition) {
                HudPosition.TOP_ISLAND -> (baseY + dyPx).roundToInt()
                else -> (baseY - dyPx).roundToInt()
            }
            p.alpha = windowAlpha.coerceIn(0f, 1f)
            runCatching { win.attributes = p }
        }

        fun closeWithAnimation(action: OverlayAction?, startOffsetPx: Float = 0f) {
            if (isClosing) return
            isClosing = true
            progressAnimator?.cancel()
            windowAnimator?.cancel()
            if (action != null) {
                onActionSelected(screenshot, action)
            }
            val endPx = if (isVertical) 108f * density else 118f * density
            val startAlpha = win.attributes.alpha.coerceIn(0.05f, 1f)
            windowAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 145L
                interpolator = DecelerateInterpolator(1.6f)
                addUpdateListener { anim ->
                    val f = anim.animatedValue as Float
                    val pos = startOffsetPx + (endPx - startOffsetPx) * f
                    val a = startAlpha * (1f - f)
                    if (isVertical) updateWindowTransform(pos, 0f, a)
                    else updateWindowTransform(0f, if (isBottom) pos else -pos, a)
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        dismissOverlay(notifyClosed = true)
                    }
                })
                start()
            }
        }

        val root = SwipeDismissContainer(
            context = themedContext,
            isVerticalBar = isVertical,
            isBottomBar = isBottom,
            density = density,
            onDrag = { offsetPx ->
                val maxFadeDist = 155f * density
                val fade = (1f - (abs(offsetPx) / maxFadeDist)).coerceIn(0.32f, 1f)
                if (isVertical) updateWindowTransform(offsetPx, 0f, fade)
                else updateWindowTransform(0f, offsetPx, fade)
            },
            onRelease = { offsetPx, shouldDismiss ->
                if (shouldDismiss) {
                    val directedStart = if (isVertical) offsetPx else (if (isBottom) offsetPx else -offsetPx)
                    closeWithAnimation(OverlayAction.Dismiss, startOffsetPx = directedStart)
                } else {
                    windowAnimator?.cancel()
                    val startAlpha = win.attributes.alpha.coerceIn(0.35f, 1f)
                    windowAnimator = ValueAnimator.ofFloat(1f, 0f).apply {
                        duration = 210L
                        interpolator = OvershootInterpolator(1.25f)
                        addUpdateListener { anim ->
                            val f = anim.animatedValue as Float
                            val a = 1f - (1f - startAlpha) * f
                            if (isVertical) updateWindowTransform(offsetPx * f, 0f, a)
                            else updateWindowTransform(0f, offsetPx * f, a)
                        }
                        start()
                    }
                }
            }
        ).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            if (isVertical) {
                setPadding(dp(9f, density), dp(10f, density), dp(9f, density), dp(10f, density))
            } else {
                minimumWidth = horizontalBarWidthPx
                setPadding(dp(10f, density), dp(9f, density), dp(10f, density), dp(10f, density))
            }
        }

        // Auto-dismiss progress bar (100% GPU ScaleX property animator)
        val progressFill = View(themedContext).apply {
            background = pillDrawable(palette.primary, 99f * density)
            pivotX = 0f
        }
        val progressTrack = FrameLayout(themedContext).apply {
            background = pillDrawable(palette.trackBg, 99f * density)
            clipToOutline = true
            addView(
                progressFill,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
        }
        val trackW = if (isVertical) dp(26f, density) else dp(42f, density)
        val trackH = dp(3.5f, density).coerceAtLeast(3)
        root.addView(
            progressTrack,
            LinearLayout.LayoutParams(trackW, trackH).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = if (isVertical) dp(7f, density) else dp(10f, density)
            }
        )

        progressAnimator = ObjectAnimator.ofFloat(progressFill, View.SCALE_X, 1f, 0f).apply {
            duration = 9_000L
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

        // Rounded live screenshot thumbnail view
        val thumbW = dp(44f, density)
        val thumbH = if (isVertical) dp(52f, density) else dp(56f, density)
        val thumbImage = ImageView(themedContext).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageResource(R.drawable.ic_hud_image)
            imageTintList = ColorStateList.valueOf(palette.onSurfaceMuted)
        }
        val thumbCard = FrameLayout(themedContext).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 14f * density
                setColor(palette.neutralBg)
                setStroke(dp(1f, density).coerceAtLeast(1), palette.glassBorder)
            }
            outlineProvider = RoundedRectOutlineProvider(14f * density)
            clipToOutline = true
            contentDescription = "Preview Screenshot"
            addView(
                thumbImage,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
            attachSpringClick(hapticsEnabled) {
                closeWithAnimation(OverlayAction.OpenViewer)
            }
        }

        val backdropView = DownsampledBlurBackdropView(
            context = themedContext,
            density = density,
            targetBlurDp = 68f
        )
        activeBackdropView = backdropView

        // Load hardware-cached Bitmap & downsampled 1/4-scale backdrop crop on IO thread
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
                        val downsampledBackdrop = DownsampledBlurBackdropView.buildDownsampledCrop(
                            source = bmp,
                            hudPosition = hudPosition
                        )
                        withContext(Dispatchers.Main) {
                            if (overlayDialog === dialog && dialog.isShowing) {
                                thumbImage.imageTintList = null
                                thumbImage.scaleType = ImageView.ScaleType.CENTER_CROP
                                thumbImage.setImageBitmap(bmp)
                                if (downsampledBackdrop != null) {
                                    backdropView.setDownsampledBitmap(downsampledBackdrop)
                                    // Move single tint + glass rim onto content layer above blurred backdrop
                                    root.background = GradientDrawable().apply {
                                        shape = GradientDrawable.RECTANGLE
                                        cornerRadius = 28f * density
                                        setColor(palette.glassBg)
                                        setStroke(dp(1f, density).coerceAtLeast(1), palette.glassBorder)
                                    }
                                    glassDrawable.setColor(Color.TRANSPARENT)
                                    glassDrawable.setStroke(0, Color.TRANSPARENT)
                                    // Disable per-frame cross-window blur now that the 1/16th-pixel
                                    // hardware-cached RenderEffect layer is active
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                        runCatching { win.setBackgroundBlurRadius(0) }
                                    }
                                }
                            } else if (downsampledBackdrop != null && !downsampledBackdrop.isRecycled) {
                                downsampledBackdrop.recycle()
                            }
                        }
                        break
                    }
                    delay(65L)
                }
            }
        }

        // Primary action dock & timer picker switcher
        val actionSlot = FrameLayout(themedContext)

        lateinit var mainActionsView: LinearLayout
        lateinit var timerActionsView: LinearLayout

        fun setTimerMode(open: Boolean) {
            mainActionsView.visibility = if (open) View.GONE else View.VISIBLE
            timerActionsView.visibility = if (open) View.VISIBLE else View.GONE
            if (open) progressAnimator?.pause() else progressAnimator?.resume()
        }

        val thumbGap = dp(8f, density)
        val horizontalInnerWidth = horizontalBarWidthPx - dp(20f, density)
        val horizontalPodSize = ((horizontalInnerWidth - thumbW - thumbGap - dp(15f, density)) / 6)
            .coerceIn(dp(36f, density), dp(46f, density))
        val podSize = if (isVertical) dp(44f, density) else horizontalPodSize
        val podCorner = if (isVertical) 15f * density else 14f * density
        val iconSize = dp(20f, density)
        val vGap = dp(7f, density)

        fun buildPod(
            @DrawableRes iconRes: Int,
            desc: String,
            bgColor: Int,
            tintColor: Int,
            onClick: (FrameLayout, ImageView) -> Unit
        ): FrameLayout {
            val iv = ImageView(themedContext).apply {
                setImageResource(iconRes)
                imageTintList = ColorStateList.valueOf(tintColor)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            val pod = FrameLayout(themedContext).apply {
                background = pillDrawable(bgColor, podCorner)
                contentDescription = desc
                addView(
                    iv,
                    FrameLayout.LayoutParams(iconSize, iconSize).apply { gravity = Gravity.CENTER }
                )
            }
            pod.attachSpringClick(hapticsEnabled) { onClick(pod, iv) }
            return pod
        }

        val copyPod = buildPod(
            iconRes = R.drawable.ic_hud_copy,
            desc = "Copy",
            bgColor = palette.neutralBg,
            tintColor = palette.onSurface
        ) { pod, iv ->
            onActionSelected(screenshot, OverlayAction.Copy)
            pod.background = pillDrawable(palette.mintBg, podCorner)
            iv.setImageResource(R.drawable.ic_hud_check)
            iv.imageTintList = ColorStateList.valueOf(palette.mint)
            mainHandler.postDelayed({
                if (overlayDialog === dialog && dialog.isShowing) {
                    pod.background = pillDrawable(palette.neutralBg, podCorner)
                    iv.setImageResource(R.drawable.ic_hud_copy)
                    iv.imageTintList = ColorStateList.valueOf(palette.onSurface)
                }
            }, 900L)
        }

        val keepPod = buildPod(R.drawable.ic_hud_keep, "Keep Forever", palette.mintBg, palette.mint) { _, _ ->
            closeWithAnimation(OverlayAction.KeepForever)
        }
        val editPod = buildPod(R.drawable.ic_hud_edit, "Edit", palette.primaryBg, palette.onPrimaryContainer) { _, _ ->
            closeWithAnimation(OverlayAction.Edit)
        }
        val sharePod = buildPod(R.drawable.ic_hud_share, "Share", palette.cyanBg, palette.cyan) { _, _ ->
            closeWithAnimation(OverlayAction.Share)
        }
        val timerPod = buildPod(R.drawable.ic_hud_timer, "Delete in Time", palette.amberBg, palette.amber) { _, _ ->
            setTimerMode(true)
        }
        val deletePod = buildPod(R.drawable.ic_hud_delete, "Delete Now", palette.crimsonBg, palette.crimson) { _, _ ->
            closeWithAnimation(OverlayAction.DeleteNow)
        }

        if (isVertical) {
            // Vertical right-edge bar: thumbnail on top, actions stacked bottom-to-top for thumb reach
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
                val verticalOrder = listOf(keepPod, copyPod, editPod, sharePod, timerPod, deletePod)
                verticalOrder.forEachIndexed { idx, pod ->
                    addView(
                        pod,
                        LinearLayout.LayoutParams(podSize, podSize).apply {
                            if (idx < verticalOrder.lastIndex) bottomMargin = vGap
                        }
                    )
                }
            }

            timerActionsView = LinearLayout(themedContext).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                visibility = View.GONE
                val presets = listOf(1440L to "24h", 60L to "1h", 15L to "15m", 5L to "5m", 1L to "1m")
                presets.forEach { (mins, label) ->
                    val chip = buildTimerChip(themedContext, label, palette, podCorner, hapticsEnabled) {
                        closeWithAnimation(OverlayAction.DeleteAfter(mins))
                    }
                    addView(
                        chip,
                        LinearLayout.LayoutParams(podSize, podSize).apply { bottomMargin = vGap }
                    )
                }
                val backPod = buildPod(R.drawable.ic_hud_back, "Back", palette.neutralBg, palette.onSurface) { _, _ ->
                    setTimerMode(false)
                }
                addView(backPod, LinearLayout.LayoutParams(podSize, podSize))
            }

            actionSlot.addView(mainActionsView)
            actionSlot.addView(timerActionsView)
            root.addView(
                actionSlot,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
        } else {
            // Horizontal bar (Bottom or Top): thumbnail left + 6 icons distributed evenly across row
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
                val horizontalOrder = listOf(deletePod, timerPod, sharePod, editPod, copyPod, keepPod)
                horizontalOrder.forEachIndexed { idx, pod ->
                    val cell = FrameLayout(themedContext).apply {
                        addView(
                            pod,
                            FrameLayout.LayoutParams(podSize, podSize).apply { gravity = Gravity.CENTER }
                        )
                    }
                    addView(
                        cell,
                        LinearLayout.LayoutParams(0, podSize, 1f).apply {
                            if (idx < horizontalOrder.lastIndex) marginEnd = dp(2f, density)
                        }
                    )
                }
            }

            timerActionsView = LinearLayout(themedContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                visibility = View.GONE
                val backPod = buildPod(R.drawable.ic_hud_back, "Back", palette.neutralBg, palette.onSurface) { _, _ ->
                    setTimerMode(false)
                }
                addView(
                    backPod,
                    LinearLayout.LayoutParams(podSize, podSize).apply { marginEnd = dp(5f, density) }
                )
                val presets = listOf(1L to "1m", 5L to "5m", 15L to "15m", 60L to "1h", 1440L to "24h")
                presets.forEachIndexed { idx, (mins, label) ->
                    val chip = buildTimerChip(themedContext, label, palette, 13f * density, hapticsEnabled) {
                        closeWithAnimation(OverlayAction.DeleteAfter(mins))
                    }
                    addView(
                        chip,
                        LinearLayout.LayoutParams(0, podSize, 1f).apply {
                            if (idx < presets.lastIndex) marginEnd = dp(4f, density)
                        }
                    )
                }
            }

            actionSlot.addView(
                mainActionsView,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
            actionSlot.addView(
                timerActionsView,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
            contentRow.addView(
                actionSlot,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            root.addView(
                contentRow,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
        }

        // Clipped rounded glass host combining the 1/4-scale RenderEffect backdrop with foreground actions
        val glassHost = FrameLayout(themedContext).apply {
            outlineProvider = RoundedRectOutlineProvider(28f * density)
            clipToOutline = true
            if (!isVertical) {
                minimumWidth = horizontalBarWidthPx
            }
            addView(backdropView, FrameLayout.LayoutParams(0, 0))
            addView(
                root,
                FrameLayout.LayoutParams(
                    if (isVertical) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
        root.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            backdropView.updateTargetSize(right - left, bottom - top)
        }

        // Attach content view FIRST so PhoneWindow.installDecor() cannot reset our window width/flags
        dialog.setContentView(
            glassHost,
            ViewGroup.LayoutParams(targetWindowWidth, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        win.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        win.setBackgroundDrawable(glassDrawable)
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
            gravity = when (hudPosition) {
                HudPosition.RIGHT_VERTICAL -> Gravity.END or Gravity.BOTTOM
                HudPosition.BOTTOM_DOCK -> Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                HudPosition.TOP_ISLAND -> Gravity.TOP or Gravity.CENTER_HORIZONTAL
            }
            x = if (isVertical) (baseX - enterSlidePx).roundToInt() else baseX
            y = if (isVertical) baseY else (baseY - enterSlidePx).roundToInt()
            alpha = 0f
            windowAnimations = 0
            if (maxRefresh > 60f) {
                preferredRefreshRate = maxRefresh
            }
        }
        win.attributes = attrs
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && crossBlurSupported) {
            // Lightweight fallback live blur until the downsampled RenderEffect backdrop attaches
            val fallbackBlurPx = dp(28f, density).coerceIn(40, 88)
            runCatching { win.setBackgroundBlurRadius(fallbackBlurPx) }
        }
        overlayDialog = dialog

        try {
            dialog.show()
            // Re-assert exact window width after show() in case OEM PhoneWindow adjusts dialog bounds
            if (!isVertical && win.attributes.width != horizontalBarWidthPx) {
                win.setLayout(horizontalBarWidthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            // Hardware 120Hz spring entrance
            windowAnimator = ValueAnimator.ofFloat(1f, 0f).apply {
                duration = 230L
                interpolator = OvershootInterpolator(1.05f)
                addUpdateListener { anim ->
                    val f = anim.animatedValue as Float
                    val pos = enterSlidePx * f
                    val a = (1f - f).coerceIn(0f, 1f)
                    if (isVertical) updateWindowTransform(pos, 0f, a)
                    else updateWindowTransform(0f, if (isBottom) pos else -pos, a)
                }
                start()
            }
            progressAnimator?.start()
        } catch (_: Exception) {
            dismissOverlay(notifyClosed = true)
        }
    }

    private fun buildTimerChip(
        ctx: Context,
        label: String,
        palette: HudPalette,
        cornerPx: Float,
        hapticsEnabled: Boolean,
        onClick: () -> Unit
    ): TextView {
        return TextView(ctx).apply {
            text = label
            setTextColor(palette.amber)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 1
            isSingleLine = true
            setPadding(0, 0, 0, 0)
            gravity = Gravity.CENTER
            background = pillDrawable(palette.amberBg, cornerPx)
            attachSpringClick(hapticsEnabled, onClick)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun View.attachSpringClick(hapticsEnabled: Boolean, onClick: () -> Unit) {
        isClickable = true
        setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate()
                        .scaleX(0.86f)
                        .scaleY(0.86f)
                        .setDuration(85L)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(190L)
                        .setInterpolator(OvershootInterpolator(2.1f))
                        .start()
                }
            }
            false
        }
        setOnClickListener { v ->
            if (hapticsEnabled) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            }
            onClick()
        }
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

    private fun resolvePalette(isDark: Boolean, blurEnabled: Boolean): HudPalette {
        val dynamicPrimary = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                ContextCompat.getColor(
                    context,
                    if (isDark) android.R.color.system_accent1_200 else android.R.color.system_accent1_600
                )
            }.getOrNull()
        } else null

        val dynamicPrimaryBg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                ContextCompat.getColor(
                    context,
                    if (isDark) android.R.color.system_accent1_800 else android.R.color.system_accent1_100
                )
            }.getOrNull()
        } else null

        return if (isDark) {
            val primary = dynamicPrimary ?: 0xFFA8C7FA.toInt()
            val basePrimaryBg = dynamicPrimaryBg ?: 0xFF1F3760.toInt()
            HudPalette(
                isDark = true,
                glassBg = if (blurEnabled) 0x6E141822.toInt() else 0xF0181C24.toInt(),
                glassBorder = if (blurEnabled) 0x52FFFFFF else 0x38FFFFFF,
                primary = primary,
                primaryBg = if (blurEnabled) ((basePrimaryBg and 0x00FFFFFF) or 0xB8000000.toInt()) else basePrimaryBg,
                onPrimaryContainer = primary,
                neutralBg = if (blurEnabled) 0x99262C38.toInt() else 0xCC282D38.toInt(),
                onSurface = 0xFFE6E8EE.toInt(),
                onSurfaceMuted = 0xFF9AA0AD.toInt(),
                trackBg = 0x38FFFFFF,
                mint = 0xFF34D399.toInt(),
                mintBg = 0x3D34D399,
                amber = 0xFFFBBF24.toInt(),
                amberBg = 0x3DFBBF24,
                crimson = 0xFFF87171.toInt(),
                crimsonBg = 0x3DF87171,
                cyan = 0xFF38BDF8.toInt(),
                cyanBg = 0x3D38BDF8
            )
        } else {
            val primary = dynamicPrimary ?: 0xFF1A73E8.toInt()
            val basePrimaryBg = dynamicPrimaryBg ?: 0xFFDCE8FF.toInt()
            HudPalette(
                isDark = false,
                glassBg = if (blurEnabled) 0x7AFFFFFF.toInt() else 0xF4FFFFFF.toInt(),
                glassBorder = if (blurEnabled) 0xB8FFFFFF.toInt() else 0x80CBD5E1.toInt(),
                primary = primary,
                primaryBg = if (blurEnabled) ((basePrimaryBg and 0x00FFFFFF) or 0xC4000000.toInt()) else basePrimaryBg,
                onPrimaryContainer = primary,
                neutralBg = if (blurEnabled) 0x9EF1F5F9.toInt() else 0xCCF1F5F9.toInt(),
                onSurface = 0xFF1E2430.toInt(),
                onSurfaceMuted = 0xFF64748B.toInt(),
                trackBg = 0x26000000,
                mint = 0xFF059669.toInt(),
                mintBg = 0x24059669,
                amber = 0xFFD97706.toInt(),
                amberBg = 0x24D97706,
                crimson = 0xFFDC2626.toInt(),
                crimsonBg = 0x24DC2626,
                cyan = 0xFF0284C7.toInt(),
                cyanBg = 0x240284C7
            )
        }
    }

    private fun resolveWindowMetrics(windowManager: WindowManager, density: Float): Triple<Int, Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val metrics = windowManager.currentWindowMetrics
                val width = metrics.bounds.width()
                val navBottom = metrics.windowInsets
                    .getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom
                val statusTop = metrics.windowInsets
                    .getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
                Triple(
                    if (width > 0) width else context.resources.displayMetrics.widthPixels,
                    navBottom,
                    statusTop
                )
            }.getOrElse {
                Triple(context.resources.displayMetrics.widthPixels, dp(24f, density), dp(32f, density))
            }
        } else {
            Triple(context.resources.displayMetrics.widthPixels, dp(24f, density), dp(32f, density))
        }
    }

    private fun resolveMaxRefreshRate(): Float {
        return runCatching {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            val display = dm.getDisplay(Display.DEFAULT_DISPLAY) ?: return 60f
            display.supportedModes.maxOfOrNull { it.refreshRate } ?: 60f
        }.getOrDefault(60f)
    }

    fun dismissOverlay(notifyClosed: Boolean = false) {
        mainHandler.removeCallbacksAndMessages(null)
        thumbLoadJob?.cancel()
        thumbLoadJob = null
        windowAnimator?.cancel()
        windowAnimator = null
        progressAnimator?.cancel()
        progressAnimator = null
        overlayDialog?.let { dlg ->
            runCatching { if (dlg.isShowing) dlg.dismiss() }
            overlayDialog = null
        }
        activeBackdropView?.release()
        activeBackdropView = null
        if (notifyClosed) {
            onOverlayFullyClosed()
        }
    }

    private class RoundedRectOutlineProvider(private val radiusPx: Float) : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
        }
    }

    /**
     * Native touch-slop-aware swipe container: lets crisp taps hit child icon pods,
     * while cleanly intercepting edge swipes (right for Vertical, down/up for Horizontal).
     */
    private class SwipeDismissContainer(
        context: Context,
        private val isVerticalBar: Boolean,
        private val isBottomBar: Boolean,
        private val density: Float,
        private val onDrag: (Float) -> Unit,
        private val onRelease: (Float, Boolean) -> Unit
    ) : LinearLayout(context) {

        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        private var downRawX = 0f
        private var downRawY = 0f
        private var dragging = false
        private var currentOffset = 0f

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    dragging = false
                    currentOffset = 0f
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    val primary = if (isVerticalBar) abs(dx) else abs(dy)
                    val secondary = if (isVerticalBar) abs(dy) else abs(dx)
                    if (primary > touchSlop && primary > secondary * 1.15f) {
                        dragging = true
                        return true
                    }
                }
            }
            return false
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val rawDelta = if (isVerticalBar) (event.rawX - downRawX) else (event.rawY - downRawY)
                    currentOffset = when {
                        isVerticalBar -> rawDelta.coerceIn(-18f * density, 150f * density)
                        isBottomBar -> rawDelta.coerceIn(-18f * density, 165f * density)
                        else -> rawDelta.coerceIn(-165f * density, 18f * density)
                    }
                    onDrag(currentOffset)
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val threshold = 58f * density
                    val shouldDismiss = when {
                        isVerticalBar -> currentOffset > threshold
                        isBottomBar -> currentOffset > threshold
                        else -> currentOffset < -threshold
                    }
                    onRelease(currentOffset, shouldDismiss)
                    dragging = false
                    currentOffset = 0f
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }
}
