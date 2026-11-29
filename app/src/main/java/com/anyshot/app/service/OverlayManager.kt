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
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import com.anyshot.app.R
import com.anyshot.app.data.AppThemeMode
import com.anyshot.app.data.CollectionEntity
import com.anyshot.app.data.HudPosition
import com.anyshot.app.data.HudPrimaryAction
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.data.ThumbnailCache
import com.anyshot.app.data.UserPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure native Android View floating screenshot action HUD (zero Compose in WindowManager).
 * Strictly 5 primary icons in the collapsed bar with progressive disclosure:
 *  - Keep (tap = Keep, long-press = inline Collection chips)
 *  - Timer (tap = default timer or picker, long-press = 1m/5m/15m/1h/24h picker)
 *  - OCR & QR (tap = offline ML Kit scan -> clipboard + inline "Copied · Delete shot?" chip)
 *  - Share (tap = EXIF-stripped share, long-press = Share & Burn)
 *  - More Tools (smooth spring-expanded 2nd row: Pin, Smart Blur, Crop & Markup, Reminder, Delete)
 */
class OverlayManager(
    private val context: Context,
    private val userPreferences: UserPreferences,
    private val onActionSelected: (ScreenshotEntity, action: OverlayAction) -> Unit,
    private val onOverlayFullyClosed: () -> Unit = {}
) {
    sealed class OverlayAction {
        data object KeepForever : OverlayAction()
        data class KeepInCollection(val collectionId: Long, val collectionName: String) : OverlayAction()
        data object CreateNewCollection : OverlayAction()
        data class DeleteAfter(val minutes: Long) : OverlayAction()
        data class RunOcrAndQr(val onResult: (OcrOverlayFeedback) -> Unit) : OverlayAction()
        data object Share : OverlayAction()
        data object ShareAndBurn : OverlayAction()
        data object PinToScreen : OverlayAction()
        data object SmartPrivacyBlur : OverlayAction()
        data object QuickCropMarkup : OverlayAction()
        data class SetReminder(val triggerAtMillis: Long, val label: String) : OverlayAction()
        data object OpenCustomReminder : OverlayAction()
        data object MoveToTrash : OverlayAction()
        data object UndoTrash : OverlayAction()
        data object OpenViewer : OverlayAction()
        data object Dismiss : OverlayAction()
    }

    data class OcrOverlayFeedback(
        val success: Boolean,
        val summaryLabel: String,
        val autoBurned: Boolean = false
    )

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
        val cyanBg: Int,
        val coral: Int,
        val coralBg: Int,
        val violet: Int,
        val violetBg: Int
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val bgScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var overlayDialog: Dialog? = null
    private var activeBackdropView: DownsampledBlurBackdropView? = null
    private var thumbLoadJob: Job? = null
    private var windowAnimator: ValueAnimator? = null
    private var progressAnimator: ObjectAnimator? = null
    private var isClosing = false

    fun showOverlay(
        screenshot: ScreenshotEntity,
        collections: List<CollectionEntity> = emptyList()
    ) {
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
        val maxRefresh = if (settings.maxRefreshRateEnabled) resolveMaxRefreshRate() else 60f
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
            .coerceIn(dp(304f, density), dp(464f, density))
        val targetWindowWidth = if (isVertical) {
            WindowManager.LayoutParams.WRAP_CONTENT
        } else {
            horizontalBarWidthPx
        }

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
                bottomMargin = if (isVertical) dp(7f, density) else dp(9f, density)
            }
        )

        val timeoutMs = if (settings.hudTimeoutSeconds > 0) settings.hudTimeoutSeconds * 1000L else 0L

        fun startCountdown(durationMs: Long) {
            progressAnimator?.cancel()
            progressAnimator = null
            if (durationMs <= 0L) {
                progressFill.scaleX = 1f
                progressFill.alpha = 0.35f
                return
            }
            progressFill.alpha = 1f
            progressFill.scaleX = 1f
            progressAnimator = ObjectAnimator.ofFloat(progressFill, View.SCALE_X, 1f, 0f).apply {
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

        // Rounded live screenshot thumbnail
        val thumbW = dp(44f, density)
        val thumbH = if (isVertical) dp(52f, density) else dp(54f, density)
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
            contentDescription = "Open Screenshot Details"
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
                                    root.background = GradientDrawable().apply {
                                        shape = GradientDrawable.RECTANGLE
                                        cornerRadius = 28f * density
                                        setColor(palette.glassBg)
                                        setStroke(dp(1f, density).coerceAtLeast(1), palette.glassBorder)
                                    }
                                    glassDrawable.setColor(Color.TRANSPARENT)
                                    glassDrawable.setStroke(0, Color.TRANSPARENT)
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

        val primaryOrder = settings.hudPrimaryOrder.take(5)
        val thumbGap = dp(8f, density)
        val horizontalInnerWidth = horizontalBarWidthPx - dp(20f, density)
        val horizontalPodSize = (
            (horizontalInnerWidth - thumbW - thumbGap - dp(16f, density)) / 5
        ).coerceIn(dp(38f, density), dp(46f, density))
        val podSize = if (isVertical) dp(44f, density) else horizontalPodSize
        val podCorner = if (isVertical) 15f * density else 14f * density
        val iconSize = dp(20f, density)
        val vGap = dp(7f, density)

        val actionSlot = FrameLayout(themedContext)
        val secondaryDrawer = LinearLayout(themedContext).apply {
            orientation = if (isVertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            alpha = 0f
        }
        var isMoreExpanded = false

        lateinit var mainActionsView: LinearLayout
        lateinit var timerActionsView: LinearLayout
        lateinit var collectionActionsView: View
        lateinit var reminderActionsView: LinearLayout
        lateinit var ocrResultActionsView: LinearLayout
        lateinit var undoActionsView: LinearLayout
        lateinit var ocrResultTextView: TextView
        lateinit var ocrDeleteChip: TextView

        fun showOnlySlot(target: View, pauseTimer: Boolean) {
            listOf(
                mainActionsView,
                timerActionsView,
                collectionActionsView,
                reminderActionsView,
                ocrResultActionsView,
                undoActionsView
            ).forEach { v ->
                v.visibility = if (v === target) View.VISIBLE else View.GONE
            }
            if (target !== mainActionsView && isMoreExpanded) {
                isMoreExpanded = false
                secondaryDrawer.visibility = View.GONE
                secondaryDrawer.alpha = 0f
            }
            if (pauseTimer) progressAnimator?.pause() else progressAnimator?.resume()
        }

        fun toggleMoreDrawer() {
            isMoreExpanded = !isMoreExpanded
            if (isMoreExpanded) {
                progressAnimator?.pause()
                secondaryDrawer.visibility = View.VISIBLE
                secondaryDrawer.alpha = 0f
                secondaryDrawer.scaleY = 0.82f
                secondaryDrawer.animate()
                    .alpha(1f)
                    .scaleY(1f)
                    .setDuration(190L)
                    .setInterpolator(OvershootInterpolator(1.2f))
                    .start()
            } else {
                secondaryDrawer.animate()
                    .alpha(0f)
                    .scaleY(0.85f)
                    .setDuration(120L)
                    .withEndAction {
                        if (!isMoreExpanded) secondaryDrawer.visibility = View.GONE
                    }
                    .start()
                progressAnimator?.resume()
            }
        }

        fun enterUndoTrashMode(active: Boolean) {
            if (active) {
                showOnlySlot(undoActionsView, pauseTimer = false)
                onActionSelected(screenshot, OverlayAction.MoveToTrash)
                startCountdown(3_500L)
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
            onLongClick: (() -> Unit)? = null,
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
            pod.attachSpringClick(hapticsEnabled, onLongClick = onLongClick) { onClick(pod, iv) }
            return pod
        }

        fun buildInlineChip(
            label: String,
            bgColor: Int,
            textColor: Int,
            onClick: () -> Unit
        ): TextView {
            return TextView(themedContext).apply {
                text = label
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                maxLines = 1
                isSingleLine = true
                gravity = Gravity.CENTER
                setPadding(dp(11f, density), dp(7f, density), dp(11f, density), dp(7f, density))
                background = pillDrawable(bgColor, 13f * density)
                attachSpringClick(hapticsEnabled, onClick = onClick)
            }
        }

        fun createPrimaryPod(item: HudPrimaryAction): FrameLayout = when (item) {
            HudPrimaryAction.KEEP -> buildPod(
                iconRes = R.drawable.ic_hud_keep,
                desc = "Keep (Long-press for Collections)",
                bgColor = palette.mintBg,
                tintColor = palette.mint,
                onLongClick = { showOnlySlot(collectionActionsView, pauseTimer = true) }
            ) { _, _ ->
                closeWithAnimation(OverlayAction.KeepForever)
            }

            HudPrimaryAction.TIMER -> buildPod(
                iconRes = R.drawable.ic_hud_timer,
                desc = "Auto-Delete Timer (Long-press for presets)",
                bgColor = palette.amberBg,
                tintColor = palette.amber,
                onLongClick = { showOnlySlot(timerActionsView, pauseTimer = true) }
            ) { _, _ ->
                val defaultMins = settings.defaultAutoDeleteMinutes
                if (defaultMins > 0L) {
                    closeWithAnimation(OverlayAction.DeleteAfter(defaultMins))
                } else {
                    showOnlySlot(timerActionsView, pauseTimer = true)
                }
            }

            HudPrimaryAction.OCR -> buildPod(
                iconRes = R.drawable.ic_hud_ocr,
                desc = "OCR Copy Text & QR",
                bgColor = palette.primaryBg,
                tintColor = palette.onPrimaryContainer
            ) { pod, iv ->
                progressAnimator?.pause()
                pod.alpha = 0.65f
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
                                iv.imageTintList = ColorStateList.valueOf(palette.mint)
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
            }

            HudPrimaryAction.SHARE -> buildPod(
                iconRes = R.drawable.ic_hud_share,
                desc = "Share (Long-press for Share & Burn)",
                bgColor = palette.cyanBg,
                tintColor = palette.cyan,
                onLongClick = { closeWithAnimation(OverlayAction.ShareAndBurn) }
            ) { _, _ ->
                if (settings.shareAndBurnDefault) {
                    closeWithAnimation(OverlayAction.ShareAndBurn)
                } else {
                    closeWithAnimation(OverlayAction.Share)
                }
            }

            HudPrimaryAction.MORE -> buildPod(
                iconRes = R.drawable.ic_hud_more,
                desc = "More Tools",
                bgColor = palette.neutralBg,
                tintColor = palette.onSurface
            ) { _, _ ->
                toggleMoreDrawer()
            }
        }

        // Build 5 secondary tools in expandable More Tools drawer
        val secondaryPods = listOf(
            buildPod(R.drawable.ic_hud_pin, "Pin to Screen", palette.primaryBg, palette.onPrimaryContainer) { _, _ ->
                closeWithAnimation(OverlayAction.PinToScreen)
            },
            buildPod(R.drawable.ic_hud_blur, "Smart Privacy Blur", palette.violetBg, palette.violet) { _, _ ->
                closeWithAnimation(OverlayAction.SmartPrivacyBlur)
            },
            buildPod(R.drawable.ic_hud_crop, "Quick Crop & Markup", palette.cyanBg, palette.cyan) { _, _ ->
                closeWithAnimation(OverlayAction.QuickCropMarkup)
            },
            buildPod(R.drawable.ic_hud_reminder, "Set Reminder", palette.amberBg, palette.amber) { _, _ ->
                showOnlySlot(reminderActionsView, pauseTimer = true)
            },
            buildPod(R.drawable.ic_hud_delete, "Delete Now", palette.crimsonBg, palette.crimson) { _, _ ->
                enterUndoTrashMode(true)
            }
        )

        if (isVertical) {
            secondaryPods.forEachIndexed { idx, pod ->
                secondaryDrawer.addView(
                    pod,
                    LinearLayout.LayoutParams(podSize, podSize).apply {
                        if (idx < secondaryPods.lastIndex) bottomMargin = vGap
                    }
                )
            }
        } else {
            secondaryPods.forEachIndexed { idx, pod ->
                val cell = FrameLayout(themedContext).apply {
                    addView(pod, FrameLayout.LayoutParams(podSize, podSize).apply { gravity = Gravity.CENTER })
                }
                secondaryDrawer.addView(
                    cell,
                    LinearLayout.LayoutParams(0, podSize, 1f).apply {
                        if (idx < secondaryPods.lastIndex) marginEnd = dp(3f, density)
                    }
                )
            }
        }

        // Inline Collection chips (shown on Keep long-press)
        val collectionChipsRow = LinearLayout(themedContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val colBackPod = buildPod(R.drawable.ic_hud_back, "Back", palette.neutralBg, palette.onSurface) { _, _ ->
            showOnlySlot(mainActionsView, pauseTimer = false)
        }
        collectionChipsRow.addView(
            colBackPod,
            LinearLayout.LayoutParams(dp(36f, density), dp(36f, density)).apply { marginEnd = dp(6f, density) }
        )
        val displayCollections = collections.ifEmpty {
            listOf(
                CollectionEntity(1, "Receipts", "receipt", "mint"),
                CollectionEntity(2, "Tickets", "ticket", "amber"),
                CollectionEntity(3, "Study", "school", "cyan"),
                CollectionEntity(4, "Memes", "mood", "coral")
            )
        }
        displayCollections.forEach { col ->
            val chip = buildInlineChip(col.name, palette.mintBg, palette.mint) {
                closeWithAnimation(OverlayAction.KeepInCollection(col.id, col.name))
            }
            collectionChipsRow.addView(
                chip,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36f, density)).apply {
                    marginEnd = dp(5f, density)
                }
            )
        }
        val newColChip = buildInlineChip("+ New", palette.primaryBg, palette.onPrimaryContainer) {
            closeWithAnimation(OverlayAction.CreateNewCollection)
        }
        collectionChipsRow.addView(
            newColChip,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36f, density))
        )
        collectionActionsView = HorizontalScrollView(themedContext).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            addView(collectionChipsRow)
        }

        // Inline Reminder picker (1h, Tonight, Tomorrow, Custom)
        reminderActionsView = LinearLayout(themedContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            val back = buildPod(R.drawable.ic_hud_back, "Back", palette.neutralBg, palette.onSurface) { _, _ ->
                showOnlySlot(mainActionsView, pauseTimer = false)
            }
            addView(back, LinearLayout.LayoutParams(dp(36f, density), dp(36f, density)).apply { marginEnd = dp(5f, density) })

            val now = System.currentTimeMillis()
            val tonight = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 20)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                if (timeInMillis <= now + 15 * 60_000L) add(Calendar.DAY_OF_YEAR, 1)
            }.timeInMillis
            val tomorrow = Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, 1)
                set(Calendar.HOUR_OF_DAY, 9)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
            }.timeInMillis

            val options = listOf(
                Triple("1h", now + 3_600_000L, false),
                Triple("Tonight", tonight, false),
                Triple("Tmrw", tomorrow, false),
                Triple("Custom", -1L, true)
            )
            options.forEachIndexed { idx, (label, ts, isCustom) ->
                val chip = buildInlineChip(label, palette.amberBg, palette.amber) {
                    if (isCustom) {
                        closeWithAnimation(OverlayAction.OpenCustomReminder)
                    } else {
                        closeWithAnimation(OverlayAction.SetReminder(ts, label))
                    }
                }
                addView(
                    chip,
                    LinearLayout.LayoutParams(0, dp(36f, density), 1f).apply {
                        if (idx < options.lastIndex) marginEnd = dp(4f, density)
                    }
                )
            }
        }

        // Inline OCR feedback strip ("Copied · Delete shot?")
        ocrResultActionsView = LinearLayout(themedContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            ocrResultTextView = TextView(themedContext).apply {
                text = "Copied"
                setTextColor(palette.onSurface)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                maxLines = 1
            }
            addView(
                ocrResultTextView,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(4f, density)
                    marginEnd = dp(6f, density)
                }
            )
            ocrDeleteChip = buildInlineChip("Delete shot?", palette.crimsonBg, palette.crimson) {
                enterUndoTrashMode(true)
            }
            addView(
                ocrDeleteChip,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36f, density))
            )
        }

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
                val verticalOrder = primaryOrder.asReversed().map { createPrimaryPod(it) }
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
                    addView(chip, LinearLayout.LayoutParams(podSize, podSize).apply { bottomMargin = vGap })
                }
                val backPod = buildPod(R.drawable.ic_hud_back, "Back", palette.neutralBg, palette.onSurface) { _, _ ->
                    showOnlySlot(mainActionsView, pauseTimer = false)
                }
                addView(backPod, LinearLayout.LayoutParams(podSize, podSize))
            }

            undoActionsView = LinearLayout(themedContext).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                visibility = View.GONE
                val trashLabel = TextView(themedContext).apply {
                    text = "Trashed"
                    setTextColor(palette.crimson)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    gravity = Gravity.CENTER
                    maxLines = 1
                }
                addView(
                    trashLabel,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = dp(6f, density)
                    }
                )
                val undoPod = buildPod(R.drawable.ic_hud_undo, "Undo Delete", palette.primaryBg, palette.onPrimaryContainer) { _, _ ->
                    enterUndoTrashMode(false)
                }
                addView(undoPod, LinearLayout.LayoutParams(podSize, podSize))
            }

            actionSlot.addView(mainActionsView)
            actionSlot.addView(timerActionsView)
            actionSlot.addView(collectionActionsView)
            actionSlot.addView(reminderActionsView)
            actionSlot.addView(ocrResultActionsView)
            actionSlot.addView(undoActionsView)
            root.addView(actionSlot, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            root.addView(
                secondaryDrawer,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = vGap
                }
            )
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
                val horizontalOrder = primaryOrder.map { createPrimaryPod(it) }
                horizontalOrder.forEachIndexed { idx, pod ->
                    val cell = FrameLayout(themedContext).apply {
                        addView(pod, FrameLayout.LayoutParams(podSize, podSize).apply { gravity = Gravity.CENTER })
                    }
                    addView(
                        cell,
                        LinearLayout.LayoutParams(0, podSize, 1f).apply {
                            if (idx < horizontalOrder.lastIndex) marginEnd = dp(3f, density)
                        }
                    )
                }
            }

            timerActionsView = LinearLayout(themedContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                visibility = View.GONE
                val backPod = buildPod(R.drawable.ic_hud_back, "Back", palette.neutralBg, palette.onSurface) { _, _ ->
                    showOnlySlot(mainActionsView, pauseTimer = false)
                }
                addView(backPod, LinearLayout.LayoutParams(podSize, podSize).apply { marginEnd = dp(5f, density) })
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

            undoActionsView = LinearLayout(themedContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                visibility = View.GONE
                val msg = TextView(themedContext).apply {
                    text = if (settings.trashRetentionDays > 0) "Moved to Trash" else "Deleted"
                    setTextColor(palette.onSurface)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    maxLines = 1
                }
                addView(
                    msg,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginStart = dp(6f, density)
                        marginEnd = dp(8f, density)
                    }
                )
                val undoButton = LinearLayout(themedContext).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    background = pillDrawable(palette.primaryBg, 14f * density)
                    contentDescription = "Undo Delete"
                    setPadding(dp(14f, density), dp(10f, density), dp(14f, density), dp(10f, density))
                    val undoIcon = ImageView(themedContext).apply {
                        setImageResource(R.drawable.ic_hud_undo)
                        imageTintList = ColorStateList.valueOf(palette.onPrimaryContainer)
                        scaleType = ImageView.ScaleType.FIT_CENTER
                    }
                    addView(
                        undoIcon,
                        LinearLayout.LayoutParams(dp(17f, density), dp(17f, density)).apply {
                            marginEnd = dp(6f, density)
                        }
                    )
                    val undoText = TextView(themedContext).apply {
                        text = "Undo"
                        setTextColor(palette.onPrimaryContainer)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                        maxLines = 1
                    }
                    addView(undoText)
                    attachSpringClick(hapticsEnabled) { enterUndoTrashMode(false) }
                }
                addView(undoButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, podSize))
            }

            listOf(
                mainActionsView,
                timerActionsView,
                collectionActionsView,
                reminderActionsView,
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
            root.addView(
                secondaryDrawer,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(8f, density)
                }
            )
        }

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

        // CRITICAL: Attach content view FIRST before configuring window layout/attributes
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
            val fallbackBlurPx = dp(28f, density).coerceIn(40, 88)
            runCatching { win.setBackgroundBlurRadius(fallbackBlurPx) }
        }
        overlayDialog = dialog

        try {
            dialog.show()
            if (!isVertical && win.attributes.width != horizontalBarWidthPx) {
                win.setLayout(horizontalBarWidthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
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
            startCountdown(timeoutMs)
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
            attachSpringClick(hapticsEnabled, onClick = onClick)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun View.attachSpringClick(
        hapticsEnabled: Boolean,
        onLongClick: (() -> Unit)? = null,
        onClick: () -> Unit
    ) {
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
        if (onLongClick != null) {
            isLongClickable = true
            setOnLongClickListener { v ->
                if (hapticsEnabled) {
                    v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                }
                onLongClick()
                true
            }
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
                cyanBg = 0x3D38BDF8,
                coral = 0xFFFB923C.toInt(),
                coralBg = 0x3DFB923C,
                violet = 0xFFC084FC.toInt(),
                violetBg = 0x3DC084FC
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
                cyanBg = 0x240284C7,
                coral = 0xFFEA580C.toInt(),
                coralBg = 0x24EA580C,
                violet = 0xFF7C3AED.toInt(),
                violetBg = 0x247C3AED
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
        thumbLoadJob?.cancel()
        thumbLoadJob = null
        progressAnimator?.cancel()
        progressAnimator = null
        windowAnimator?.cancel()
        windowAnimator = null
        mainHandler.removeCallbacksAndMessages(null)
        activeBackdropView?.release()
        activeBackdropView = null
        overlayDialog?.let { dlg ->
            runCatching { if (dlg.isShowing) dlg.dismiss() }
        }
        overlayDialog = null
        isClosing = false
        if (notifyClosed) {
            onOverlayFullyClosed()
        }
    }

    private class RoundedRectOutlineProvider(private val radiusPx: Float) : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
        }
    }

    private class SwipeDismissContainer(
        context: Context,
        private val isVerticalBar: Boolean,
        private val isBottomBar: Boolean,
        density: Float,
        private val onDrag: (Float) -> Unit,
        private val onRelease: (Float, Boolean) -> Unit
    ) : LinearLayout(context) {

        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        private val dismissThresholdPx = 58f * density
        private var downRawX = 0f
        private var downRawY = 0f
        private var isDragging = false
        private var lastOffset = 0f

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    isDragging = false
                    lastOffset = 0f
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    if (isVerticalBar && dx > touchSlop && abs(dx) > abs(dy) * 1.15f) {
                        isDragging = true
                        return true
                    } else if (!isVerticalBar) {
                        val directedY = if (isBottomBar) dy else -dy
                        if (directedY > touchSlop && abs(dy) > abs(dx) * 1.15f) {
                            isDragging = true
                            return true
                        }
                    }
                }
            }
            return super.onInterceptTouchEvent(ev)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (!isDragging) return super.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val offset = if (isVerticalBar) {
                        (event.rawX - downRawX).coerceAtLeast(0f)
                    } else {
                        val dy = event.rawY - downRawY
                        if (isBottomBar) dy.coerceAtLeast(0f) else dy.coerceAtMost(0f)
                    }
                    lastOffset = offset
                    onDrag(offset)
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val shouldDismiss = abs(lastOffset) >= dismissThresholdPx
                    isDragging = false
                    onRelease(lastOffset, shouldDismiss)
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }
}
