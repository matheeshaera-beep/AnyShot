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
 * runs hardware RenderThread 120Hz spring animations, and applies real Android 12+
 * Window.setBackgroundBlurRadius() frosted glass blur strictly clipped to the rounded bar.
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
        val screenWidthPx = context.resources.displayMetrics.widthPixels
        val maxRefresh = resolveMaxRefreshRate()
        val isDark = resolveDarkMode(settings.themeMode)
        val crossBlurSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { windowManager.isCrossWindowBlurEnabled }.getOrDefault(false)
        val palette = resolvePalette(isDark, crossBlurSupported)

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
            HudPosition.RIGHT_VERTICAL -> dp(88f, density)
            HudPosition.BOTTOM_DOCK -> dp(22f, density)
            HudPosition.TOP_ISLAND -> dp(42f, density)
        }

        // Exact rounded glass outline used by SurfaceFlinger to clip live cross-window blur
        val glassDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 28f * density
            setColor(palette.glassBg)
            setStroke(dp(1f, density).coerceAtLeast(1), palette.glassBorder)
        }

        win.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        win.setBackgroundDrawable(glassDrawable)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && crossBlurSupported) {
            runCatching { win.setBackgroundBlurRadius(dp(30f, density)) }
        }

        val enterSlidePx = if (isVertical) 82f * density else 94f * density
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
            width = if (isVertical) {
                WindowManager.LayoutParams.WRAP_CONTENT
            } else {
                (screenWidthPx - dp(28f, density)).coerceAtLeast(dp(260f, density))
            }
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
                setPadding(dp(12f, density), dp(10f, density), dp(12f, density), dp(10f, density))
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
        val thumbW = if (isVertical) dp(44f, density) else dp(48f, density)
        val thumbH = if (isVertical) dp(52f, density) else dp(62f, density)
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

        // Load hardware-cached Bitmap directly on IO thread
        if (screenshot.uriString.isNotBlank() || screenshot.filePath.isNotBlank()) {
            val reqW = if (isVertical) 120 else 160
            val reqH = if (isVertical) 150 else 220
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

        // Primary action dock & timer picker switcher
        val actionSlot = FrameLayout(themedContext)

        lateinit var mainActionsView: LinearLayout
        lateinit var timerActionsView: LinearLayout

        fun setTimerMode(open: Boolean) {
            mainActionsView.visibility = if (open) View.GONE else View.VISIBLE
            timerActionsView.visibility = if (open) View.VISIBLE else View.GONE
            if (open) progressAnimator?.pause() else progressAnimator?.resume()
        }

        val podSize = dp(44f, density)
        val podCorner = 15f * density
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
                LinearLayout.LayoutParams(thumbW, thumbH).apply { marginEnd = dp(10f, density) }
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
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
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
                    LinearLayout.LayoutParams(dp(42f, density), podSize).apply { marginEnd = dp(5f, density) }
                )
                val presets = listOf(1L to "1m", 5L to "5m", 15L to "15m", 60L to "1h", 1440L to "24h")
                presets.forEachIndexed { idx, (mins, label) ->
                    val chip = buildTimerChip(themedContext, label, palette, 14f * density, hapticsEnabled) {
                        closeWithAnimation(OverlayAction.DeleteAfter(mins))
                    }
                    addView(
                        chip,
                        LinearLayout.LayoutParams(0, podSize, 1f).apply {
                            if (idx < presets.lastIndex) marginEnd = dp(5f, density)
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

        dialog.setContentView(root)
        overlayDialog = dialog

        try {
            dialog.show()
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
            HudPalette(
                isDark = true,
                glassBg = if (blurEnabled) 0xB8181C24.toInt() else 0xF0181C24.toInt(),
                glassBorder = 0x38FFFFFF,
                primary = primary,
                primaryBg = dynamicPrimaryBg ?: 0xFF1F3760.toInt(),
                onPrimaryContainer = primary,
                neutralBg = 0xCC282D38.toInt(),
                onSurface = 0xFFE6E8EE.toInt(),
                onSurfaceMuted = 0xFF9AA0AD.toInt(),
                trackBg = 0x2BFFFFFF,
                mint = 0xFF34D399.toInt(),
                mintBg = 0x3334D399,
                amber = 0xFFFBBF24.toInt(),
                amberBg = 0x33FBBF24,
                crimson = 0xFFF87171.toInt(),
                crimsonBg = 0x33F87171,
                cyan = 0xFF38BDF8.toInt(),
                cyanBg = 0x3338BDF8
            )
        } else {
            val primary = dynamicPrimary ?: 0xFF1A73E8.toInt()
            HudPalette(
                isDark = false,
                glassBg = if (blurEnabled) 0xBDFFFFFF.toInt() else 0xF4FFFFFF.toInt(),
                glassBorder = 0x80CBD5E1.toInt(),
                primary = primary,
                primaryBg = dynamicPrimaryBg ?: 0xFFDCE8FF.toInt(),
                onPrimaryContainer = primary,
                neutralBg = 0xCCF1F5F9.toInt(),
                onSurface = 0xFF1E2430.toInt(),
                onSurfaceMuted = 0xFF64748B.toInt(),
                trackBg = 0x22000000,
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
