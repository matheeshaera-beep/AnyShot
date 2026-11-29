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
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.ContextThemeWrapper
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure native Android View floating triage bar (zero Compose in WindowManager).
 * Calm Zenith design:
 *  - Tap thumbnail -> open screenshot detail / editor
 *  - 5 obvious 1-tap actions (zero hidden long-presses, zero secondary drawer):
 *      Keep · Timer (explicit inline presets) · Copy Text/QR · Share · Delete (with Undo)
 *  - Unified Material You tonal palette: neutral glass + single primary accent,
 *    amber reserved for timers, crimson reserved for delete.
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
        data object Dismiss : OverlayAction()
    }

    data class OcrOverlayFeedback(
        val success: Boolean,
        val summaryLabel: String,
        val autoBurned: Boolean = false
    )

    private data class HudPalette(
        val glassBg: Int,
        val glassBorder: Int,
        val accent: Int,
        val accentContainer: Int,
        val onAccentContainer: Int,
        val neutralContainer: Int,
        val onSurface: Int,
        val onSurfaceMuted: Int,
        val trackBg: Int,
        val amber: Int,
        val amberBg: Int,
        val crimson: Int,
        val crimsonBg: Int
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

        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val density = context.resources.displayMetrics.density
        val (screenWidthPx, navBottomInsetPx, statusTopInsetPx) = resolveWindowMetrics(windowManager, density)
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
            .coerceIn(dp(304f, density), dp(460f, density))
        val targetWindowWidth = if (isVertical) {
            WindowManager.LayoutParams.WRAP_CONTENT
        } else {
            horizontalBarWidthPx
        }

        val glassDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 26f * density
            setColor(palette.glassBg)
            setStroke(dp(1f, density).coerceAtLeast(1), palette.glassBorder)
        }

        val enterSlidePx = if (isVertical) 80f * density else 92f * density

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
            val endPx = if (isVertical) 104f * density else 114f * density
            val startAlpha = win.attributes.alpha.coerceIn(0.05f, 1f)
            windowAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 140L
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
                        duration = 200L
                        interpolator = OvershootInterpolator(1.2f)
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

        // Auto-dismiss progress pill (GPU ScaleX)
        val progressFill = View(themedContext).apply {
            background = pillDrawable(palette.accent, 99f * density)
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
        val trackW = if (isVertical) dp(26f, density) else dp(40f, density)
        val trackH = dp(3.5f, density).coerceAtLeast(3)
        root.addView(
            progressTrack,
            LinearLayout.LayoutParams(trackW, trackH).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = if (isVertical) dp(7f, density) else dp(8f, density)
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

        // Screenshot thumbnail -> tap to open detail / editor
        val thumbW = dp(44f, density)
        val thumbH = if (isVertical) dp(52f, density) else dp(52f, density)
        val thumbImage = ImageView(themedContext).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageResource(R.drawable.ic_hud_image)
            imageTintList = ColorStateList.valueOf(palette.onSurfaceMuted)
        }
        val thumbCard = FrameLayout(themedContext).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 14f * density
                setColor(palette.neutralContainer)
                setStroke(dp(1f, density).coerceAtLeast(1), palette.glassBorder)
            }
            outlineProvider = RoundedRectOutlineProvider(14f * density)
            clipToOutline = true
            contentDescription = "Open screenshot"
            addView(
                thumbImage,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
            attachSpringClick { closeWithAnimation(OverlayAction.OpenViewer) }
        }

        val backdropView = DownsampledBlurBackdropView(
            context = themedContext,
            density = density,
            targetBlurDp = 64f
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
                                        cornerRadius = 26f * density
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

        val thumbGap = dp(8f, density)
        val horizontalInnerWidth = horizontalBarWidthPx - dp(20f, density)
        val horizontalPodSize = (
            (horizontalInnerWidth - thumbW - thumbGap - dp(16f, density)) / 5
        ).coerceIn(dp(40f, density), dp(48f, density))
        val podSize = if (isVertical) dp(44f, density) else horizontalPodSize
        val podCorner = 15f * density
        val iconSize = dp(20f, density)
        val vGap = dp(7f, density)

        val actionSlot = FrameLayout(themedContext)

        lateinit var mainActionsView: LinearLayout
        lateinit var timerActionsView: LinearLayout
        lateinit var ocrResultActionsView: LinearLayout
        lateinit var undoActionsView: LinearLayout
        lateinit var ocrResultTextView: TextView
        lateinit var ocrDeleteChip: TextView

        fun showOnlySlot(target: View, pauseTimer: Boolean) {
            listOf(
                mainActionsView,
                timerActionsView,
                ocrResultActionsView,
                undoActionsView
            ).forEach { v ->
                v.visibility = if (v === target) View.VISIBLE else View.GONE
            }
            if (pauseTimer) progressAnimator?.pause() else progressAnimator?.resume()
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
            pod.attachSpringClick { onClick(pod, iv) }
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
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                maxLines = 1
                isSingleLine = true
                gravity = Gravity.CENTER
                setPadding(dp(12f, density), dp(8f, density), dp(12f, density), dp(8f, density))
                background = pillDrawable(bgColor, 14f * density)
                attachSpringClick(onClick)
            }
        }

        // Five obvious, single-tap actions — calm palette, zero mystery long-presses
        fun createActionPods(): List<FrameLayout> = listOf(
            // 1. Keep (primary accent)
            buildPod(
                iconRes = R.drawable.ic_hud_keep,
                desc = "Keep screenshot",
                bgColor = palette.accentContainer,
                tintColor = palette.onAccentContainer
            ) { _, _ ->
                closeWithAnimation(OverlayAction.KeepForever)
            },
            // 2. Timer (amber — always opens clear preset row on 1 tap)
            buildPod(
                iconRes = R.drawable.ic_hud_timer,
                desc = "Set auto-delete timer",
                bgColor = palette.amberBg,
                tintColor = palette.amber
            ) { _, _ ->
                showOnlySlot(timerActionsView, pauseTimer = true)
            },
            // 3. Copy text / QR (neutral surface)
            buildPod(
                iconRes = R.drawable.ic_hud_ocr,
                desc = "Copy text or QR code",
                bgColor = palette.neutralContainer,
                tintColor = palette.onSurface
            ) { pod, iv ->
                progressAnimator?.pause()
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
                                iv.imageTintList = ColorStateList.valueOf(palette.accent)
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
            // 4. Share (neutral surface)
            buildPod(
                iconRes = R.drawable.ic_hud_share,
                desc = "Share screenshot",
                bgColor = palette.neutralContainer,
                tintColor = palette.onSurface
            ) { _, _ ->
                closeWithAnimation(OverlayAction.Share)
            },
            // 5. Delete (crimson — with immediate inline Undo)
            buildPod(
                iconRes = R.drawable.ic_hud_delete,
                desc = "Delete screenshot",
                bgColor = palette.crimsonBg,
                tintColor = palette.crimson
            ) { _, _ ->
                enterUndoTrashMode(true)
            }
        )

        // Inline OCR feedback strip ("Copied · Delete?")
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
            ocrDeleteChip = buildInlineChip("Delete", palette.crimsonBg, palette.crimson) {
                enterUndoTrashMode(true)
            }
            addView(
                ocrDeleteChip,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36f, density))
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
                    addView(
                        pod,
                        LinearLayout.LayoutParams(podSize, podSize).apply {
                            if (idx < pods.lastIndex) bottomMargin = vGap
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
                    val chip = buildTimerChip(themedContext, label, palette, podCorner, highlighted = mins == defaultTimerMins) {
                        closeWithAnimation(OverlayAction.DeleteAfter(mins))
                    }
                    addView(chip, LinearLayout.LayoutParams(podSize, podSize).apply { bottomMargin = vGap })
                }
                val backPod = buildPod(R.drawable.ic_hud_back, "Back", palette.neutralContainer, palette.onSurface) { _, _ ->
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
                val undoPod = buildPod(R.drawable.ic_hud_undo, "Undo Delete", palette.accentContainer, palette.onAccentContainer) { _, _ ->
                    enterUndoTrashMode(false)
                }
                addView(undoPod, LinearLayout.LayoutParams(podSize, podSize))
            }

            actionSlot.addView(mainActionsView)
            actionSlot.addView(timerActionsView)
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
                    val cell = FrameLayout(themedContext).apply {
                        addView(pod, FrameLayout.LayoutParams(podSize, podSize).apply { gravity = Gravity.CENTER })
                    }
                    addView(
                        cell,
                        LinearLayout.LayoutParams(0, podSize, 1f).apply {
                            if (idx < pods.lastIndex) marginEnd = dp(3f, density)
                        }
                    )
                }
            }

            timerActionsView = LinearLayout(themedContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                visibility = View.GONE
                val backPod = buildPod(R.drawable.ic_hud_back, "Back", palette.neutralContainer, palette.onSurface) { _, _ ->
                    showOnlySlot(mainActionsView, pauseTimer = false)
                }
                addView(backPod, LinearLayout.LayoutParams(podSize, podSize).apply { marginEnd = dp(5f, density) })
                val presets = listOf(1L to "1m", 5L to "5m", 15L to "15m", 60L to "1h", 1440L to "24h")
                presets.forEachIndexed { idx, (mins, label) ->
                    val chip = buildTimerChip(themedContext, label, palette, 13f * density, highlighted = mins == defaultTimerMins) {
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
                    background = pillDrawable(palette.accentContainer, 14f * density)
                    contentDescription = "Undo Delete"
                    setPadding(dp(14f, density), dp(10f, density), dp(14f, density), dp(10f, density))
                    val undoIcon = ImageView(themedContext).apply {
                        setImageResource(R.drawable.ic_hud_undo)
                        imageTintList = ColorStateList.valueOf(palette.onAccentContainer)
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
                        setTextColor(palette.onAccentContainer)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                        maxLines = 1
                    }
                    addView(undoText)
                    attachSpringClick { enterUndoTrashMode(false) }
                }
                addView(undoButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, podSize))
            }

            listOf(
                mainActionsView,
                timerActionsView,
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

        val glassHost = FrameLayout(themedContext).apply {
            outlineProvider = RoundedRectOutlineProvider(26f * density)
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
        }
        win.attributes = attrs
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && crossBlurSupported) {
            val fallbackBlurPx = dp(26f, density).coerceIn(36, 84)
            runCatching { win.setBackgroundBlurRadius(fallbackBlurPx) }
        }
        overlayDialog = dialog

        try {
            dialog.show()
            if (!isVertical && win.attributes.width != horizontalBarWidthPx) {
                win.setLayout(horizontalBarWidthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            windowAnimator = ValueAnimator.ofFloat(1f, 0f).apply {
                duration = 220L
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
        highlighted: Boolean,
        onClick: () -> Unit
    ): TextView {
        return TextView(ctx).apply {
            text = label
            setTextColor(if (highlighted) palette.onAccentContainer else palette.amber)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 1
            isSingleLine = true
            setPadding(0, 0, 0, 0)
            gravity = Gravity.CENTER
            background = pillDrawable(if (highlighted) palette.accentContainer else palette.amberBg, cornerPx)
            attachSpringClick(onClick)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun View.attachSpringClick(onClick: () -> Unit) {
        isClickable = true
        setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate()
                        .scaleX(0.88f)
                        .scaleY(0.88f)
                        .setDuration(80L)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(180L)
                        .setInterpolator(OvershootInterpolator(2.0f))
                        .start()
                }
            }
            false
        }
        setOnClickListener { v ->
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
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
        fun dynColor(resId: Int): Int? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { ContextCompat.getColor(context, resId) }.getOrNull()
        } else null

        fun withAlpha(rgb: Int, alphaByte: Int): Int = (rgb and 0x00FFFFFF) or ((alphaByte and 0xFF) shl 24)

        return if (isDark) {
            val accent = dynColor(android.R.color.system_accent1_200) ?: 0xFFA8C7FA.toInt()
            val accentContainerBase = dynColor(android.R.color.system_accent1_800) ?: 0xFF1A3A6E.toInt()
            val surfaceBase = dynColor(android.R.color.system_neutral1_900) ?: 0xFF151922.toInt()
            val containerBase = dynColor(android.R.color.system_neutral1_800) ?: 0xFF242A37.toInt()
            HudPalette(
                glassBg = withAlpha(surfaceBase, if (blurEnabled) 0xB8 else 0xF2),
                glassBorder = if (blurEnabled) 0x44FFFFFF else 0x2EFFFFFF,
                accent = accent,
                accentContainer = withAlpha(accentContainerBase, if (blurEnabled) 0xD8 else 0xFF),
                onAccentContainer = accent,
                neutralContainer = withAlpha(containerBase, if (blurEnabled) 0xB0 else 0xE6),
                onSurface = 0xFFF0F2F8.toInt(),
                onSurfaceMuted = 0xFFA2ABBD.toInt(),
                trackBg = 0x33FFFFFF,
                amber = 0xFFFBBF24.toInt(),
                amberBg = 0x33FBBF24,
                crimson = 0xFFF87171.toInt(),
                crimsonBg = 0x33F87171
            )
        } else {
            val accent = dynColor(android.R.color.system_accent1_600) ?: 0xFF2563EB.toInt()
            val accentContainerBase = dynColor(android.R.color.system_accent1_100) ?: 0xFFD8E6FF.toInt()
            val surfaceBase = dynColor(android.R.color.system_neutral1_50) ?: 0xFFF6F7FC.toInt()
            val containerBase = dynColor(android.R.color.system_neutral1_100) ?: 0xFFE4E9F4.toInt()
            HudPalette(
                glassBg = withAlpha(surfaceBase, if (blurEnabled) 0xC8 else 0xF6),
                glassBorder = if (blurEnabled) 0xA8FFFFFF.toInt() else 0x66CBD5E1,
                accent = accent,
                accentContainer = withAlpha(accentContainerBase, if (blurEnabled) 0xD8 else 0xFF),
                onAccentContainer = accent,
                neutralContainer = withAlpha(containerBase, if (blurEnabled) 0xB8 else 0xEB),
                onSurface = 0xFF141821.toInt(),
                onSurfaceMuted = 0xFF525B6E.toInt(),
                trackBg = 0x22000000,
                amber = 0xFFB46900.toInt(),
                amberBg = 0x22B46900,
                crimson = 0xFFDC2626.toInt(),
                crimsonBg = 0x22DC2626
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
