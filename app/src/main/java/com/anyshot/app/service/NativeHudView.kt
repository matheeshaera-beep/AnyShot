package com.anyshot.app.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Build
import android.text.TextPaint
import android.text.TextUtils
import android.util.SparseArray
import android.view.Choreographer
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.SoundEffectConstants
import android.view.View
import android.view.ViewOutlineProvider
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import com.anyshot.app.R
import com.anyshot.app.data.HudBackdropStyle
import com.anyshot.app.ui.components.FloatingBarSlot
import com.anyshot.app.ui.components.GlassPod
import com.anyshot.app.ui.components.FloatingBarStyleSpec
import com.anyshot.rust.AnyShotNative
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Zero-Compose, zero-allocation native HWUI View for AnyShot's floating screenshot bar.
 *
 * - All layout geometry, 120Hz RK4 spring physics, countdown, and gesture arbitration run in
 *   Rust (`anyshot-core::hud_engine`) via flat primitive JNI arrays (zero GC churn).
 * - Live background blur is composited by Android SurfaceFlinger on the
 *   hosting PhoneWindow (`Window.setBackgroundBlurRadius`), while this View renders the
 *   crisp optical rim (AGSL Fresnel shader on API 33+), 100%-opaque action pods, countdown
 *   ring, and URL chip directly in one HWUI pass.
 */
@SuppressLint("ViewConstructor")
internal class NativeHudView(
    context: Context,
    private val callbacks: Callbacks
) : View(context), Choreographer.FrameCallback {

    interface Callbacks {
        fun onWindowPositionUpdate(x: Int, y: Int)
        fun onActionTap(actionId: Int)
        fun onCommitCustomPosition(normX: Float, normY: Float)
        fun onExitFinished()
    }

    private val density: Float = context.resources.displayMetrics.density
    private var nativeHandle: Long = 0L
    private var choreographerRunning = false
    private var lastFrameNanos = 0L

    // Reusable zero-allocation JNI buffers
    private val paramBuf = FloatArray(NativeHudLayout.PARAM_COUNT)
    private val metricsBuf = FloatArray(NativeHudLayout.METRICS_COUNT)
    private val rectsBuf = FloatArray(NativeHudLayout.MAX_ELEMENTS * NativeHudLayout.RECT_STRIDE)
    private val stateBuf = FloatArray(NativeHudLayout.STATE_COUNT)

    private var layout: HudLayout? = null
    private var backdropStyle: HudBackdropStyle = HudBackdropStyle.LIQUID_GLASS
    private var styleSpec: FloatingBarStyleSpec = FloatingBarStyleSpec.resolve(HudBackdropStyle.LIQUID_GLASS)
    private var isDark: Boolean = true
    private var showCountdown: Boolean = true
    private var defaultTimerMinutes: Long = 0L
    private var ocrSummaryText: String = "Copied"
    private var actionableHost: String? = null
    private var thumbnailBitmap: Bitmap? = null

    // Dynamic palette tokens resolved from theme/Material You
    private var accentColor: Int = Color.parseColor("#A8C7FA")
    private var accentContainerColor: Int = Color.parseColor("#1A3A6E")
    private var outlineVariantColor: Int = Color.parseColor("#2E3545")
    private var onSurfaceColor: Int = Color.parseColor("#F0F2F8")
    private var surfaceHighestColor: Int = Color.parseColor("#2E3545")

    // Live frame state from Rust hudStepFrame
    private var repositionGlow: Float = 0f
    private var touchX: Float = -1000f
    private var touchY: Float = -1000f
    private var touchIntensity: Float = 0f
    private var countdownProgress: Float = 1f
    private var isWarningPhase: Boolean = false
    private var pressedActionId: Int = NativeHudLayout.ACTION_NONE
    private var pressedPodScale: Float = 1f
    private var isRepositioning: Boolean = false
    private var isDismissing: Boolean = false

    // Pre-allocated drawing objects (zero allocations in onDraw)
    private val bgRect = RectF()
    private val podRect = RectF()
    private val thumbRect = RectF()
    private val thumbSrcRect = Rect()
    private val iconRect = Rect()
    private val thumbClipPath = Path()
    private val ringFullPath = Path()
    private val ringSegPath = Path()
    private val pathMeasure = PathMeasure()

    private val podFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val podBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pressOverlayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(42, 255, 255, 255)
    }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val hairlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val topSheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ringTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ringProgressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val agslOverlayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private var agslRimShader: Any? = null

    private var cachedRimW = -1
    private var cachedRimH = -1
    private var cachedRimStyle = -1
    private var cachedRimDark = false

    private val iconCache = SparseArray<Drawable>()

    init {
        setWillNotDraw(false)
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                val r = layout?.pillCornerPx ?: (20f * density)
                outline.setRoundRect(0, 0, view.width, view.height, r)
            }
        }
    }

    fun applyThemePalette(
        dark: Boolean,
        accent: Int,
        accentContainer: Int,
        outlineVariant: Int,
        onSurface: Int,
        surfaceHighest: Int
    ) {
        isDark = dark
        accentColor = accent
        accentContainerColor = accentContainer
        outlineVariantColor = outlineVariant
        onSurfaceColor = onSurface
        surfaceHighestColor = surfaceHighest
        cachedRimW = -1
    }

    fun bindSession(
        params: HudLayoutParams,
        style: HudBackdropStyle,
        locked: Boolean,
        timeoutMs: Long,
        defaultTimerMins: Long,
        ocrText: String,
        urlHost: String?
    ): HudLayout {
        backdropStyle = style
        styleSpec = FloatingBarStyleSpec.resolve(style)
        showCountdown = timeoutMs > 0L
        defaultTimerMinutes = defaultTimerMins
        ocrSummaryText = ocrText
        actionableHost = urlHost
        isDismissing = false

        val flat = NativeHudLayout.packParams(params, paramBuf)
        val computed: HudLayout
        if (AnyShotNative.isLoaded) {
            if (nativeHandle != 0L) {
                AnyShotNative.hudDestroy(nativeHandle)
                nativeHandle = 0L
            }
            nativeHandle = AnyShotNative.hudCreate(flat, locked, timeoutMs)
            val count = AnyShotNative.hudReconfigure(
                nativeHandle, flat, locked, timeoutMs, true, metricsBuf, rectsBuf
            )
            computed = if (count > 0 && metricsBuf[0] > 1f) {
                NativeHudLayout.unpackLayout(metricsBuf, rectsBuf, count)
            } else {
                NativeHudLayout.computeLayoutKotlinFallback(params)
            }
        } else {
            computed = NativeHudLayout.computeLayoutKotlinFallback(params)
        }
        layout = computed
        cachedRimW = -1
        invalidateOutline()
        startFrameLoop()
        invalidate()
        return computed
    }

    fun reconfigureSession(
        params: HudLayoutParams,
        style: HudBackdropStyle,
        locked: Boolean,
        timeoutMs: Long,
        resetCountdown: Boolean,
        defaultTimerMins: Long = defaultTimerMinutes,
        ocrText: String = ocrSummaryText,
        urlHost: String? = actionableHost
    ): HudLayout {
        backdropStyle = style
        styleSpec = FloatingBarStyleSpec.resolve(style)
        showCountdown = timeoutMs > 0L
        defaultTimerMinutes = defaultTimerMins
        ocrSummaryText = ocrText
        actionableHost = urlHost
        if (resetCountdown) {
            countdownProgress = 1f
            isWarningPhase = false
        }

        val flat = NativeHudLayout.packParams(params, paramBuf)
        val computed = if (AnyShotNative.isLoaded && nativeHandle != 0L) {
            val count = AnyShotNative.hudReconfigure(
                nativeHandle, flat, locked, timeoutMs, resetCountdown, metricsBuf, rectsBuf
            )
            if (count > 0 && metricsBuf[0] > 1f) {
                NativeHudLayout.unpackLayout(metricsBuf, rectsBuf, count)
            } else {
                NativeHudLayout.computeLayoutKotlinFallback(params)
            }
        } else {
            NativeHudLayout.computeLayoutKotlinFallback(params)
        }
        layout = computed
        cachedRimW = -1
        invalidateOutline()
        startFrameLoop()
        invalidate()
        return computed
    }

    fun setThumbnail(bitmap: Bitmap?) {
        thumbnailBitmap = bitmap
        invalidate()
    }

    fun setPaused(paused: Boolean) {
        if (AnyShotNative.isLoaded && nativeHandle != 0L) {
            AnyShotNative.hudSetPaused(nativeHandle, paused)
        }
        if (!paused) startFrameLoop()
    }

    fun startExit(direction: Int = NativeHudLayout.DISMISS_NONE) {
        if (isDismissing) return
        isDismissing = true
        if (AnyShotNative.isLoaded && nativeHandle != 0L) {
            AnyShotNative.hudStartExit(nativeHandle, direction)
            startFrameLoop()
        } else {
            callbacks.onExitFinished()
        }
    }

    fun measureLabelWidthPx(text: String, scale: Float): Float {
        labelPaint.textSize = (12f * scale) * density
        return labelPaint.measureText(text) + (24f * scale) * density
    }

    fun currentLayout(): HudLayout? = layout

    fun release() {
        stopFrameLoop()
        if (AnyShotNative.isLoaded && nativeHandle != 0L) {
            AnyShotNative.hudDestroy(nativeHandle)
            nativeHandle = 0L
        }
        thumbnailBitmap = null
        iconCache.clear()
        agslRimShader = null
    }

    private fun startFrameLoop() {
        if (choreographerRunning) return
        choreographerRunning = true
        lastFrameNanos = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun stopFrameLoop() {
        if (!choreographerRunning) return
        choreographerRunning = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!choreographerRunning) return
        val dtSec = if (lastFrameNanos == 0L) {
            1f / 120f
        } else {
            ((frameTimeNanos - lastFrameNanos) / 1_000_000_000.0).toFloat().coerceIn(1f / 480f, 1f / 24f)
        }
        lastFrameNanos = frameTimeNanos

        if (!AnyShotNative.isLoaded || nativeHandle == 0L) {
            stopFrameLoop()
            return
        }

        val flags = AnyShotNative.hudStepFrame(nativeHandle, dtSec, stateBuf)
        applyStateFlags(flags)

        if ((flags and NativeHudLayout.FLAG_REQUEST_DISMISS) != 0) {
            stopFrameLoop()
            callbacks.onExitFinished()
            return
        }

        if ((flags and NativeHudLayout.FLAG_KEEP_TICKING) != 0) {
            Choreographer.getInstance().postFrameCallback(this)
        } else {
            choreographerRunning = false
        }
    }

    private fun applyStateFlags(flags: Int) {
        val winX = stateBuf[0].roundToInt()
        val winY = stateBuf[1].roundToInt()
        repositionGlow = stateBuf[7]
        touchX = stateBuf[8]
        touchY = stateBuf[9]
        touchIntensity = stateBuf[10]
        countdownProgress = stateBuf[11]
        val normX = stateBuf[12]
        val normY = stateBuf[13]
        pressedActionId = stateBuf[14].roundToInt()
        pressedPodScale = stateBuf[15]
        val tapAction = stateBuf[16].roundToInt()
        isRepositioning = stateBuf[18] > 0.5f
        isWarningPhase = stateBuf[19] > 0.5f

        if ((flags and NativeHudLayout.FLAG_DIRTY_WINDOW_POS) != 0) {
            callbacks.onWindowPositionUpdate(winX, winY)
        }
        if ((flags and NativeHudLayout.FLAG_HAPTIC_LONG_PRESS) != 0) {
            playSoundEffect(SoundEffectConstants.CLICK)
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
        if ((flags and NativeHudLayout.FLAG_COMMIT_CUSTOM_POS) != 0) {
            callbacks.onCommitCustomPosition(normX, normY)
        }
        if ((flags and NativeHudLayout.FLAG_TAP_ACTION) != 0 && tapAction != NativeHudLayout.ACTION_NONE) {
            playSoundEffect(SoundEffectConstants.CLICK)
            callbacks.onActionTap(tapAction)
        }
        if ((flags and NativeHudLayout.FLAG_DIRTY_DRAW) != 0) {
            invalidate()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (isDismissing) return false
        val pointerAction = when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> NativeHudLayout.POINTER_DOWN
            MotionEvent.ACTION_MOVE -> NativeHudLayout.POINTER_MOVE
            MotionEvent.ACTION_UP -> NativeHudLayout.POINTER_UP
            MotionEvent.ACTION_CANCEL -> NativeHudLayout.POINTER_CANCEL
            else -> return false
        }
        if (AnyShotNative.isLoaded && nativeHandle != 0L) {
            val flags = AnyShotNative.hudOnPointer(
                nativeHandle,
                pointerAction,
                event.x,
                event.y,
                event.rawX,
                event.rawY,
                event.eventTime
            )
            // Immediately step a tiny slice so window position & tap action reflect within this input frame
            val stepFlags = AnyShotNative.hudStepFrame(nativeHandle, 1f / 240f, stateBuf)
            applyStateFlags(flags or stepFlags)
            if ((flags or stepFlags) and NativeHudLayout.FLAG_KEEP_TICKING != 0) {
                startFrameLoop()
            }
            return true
        }
        // Host JVM fallback hit test
        if (pointerAction == NativeHudLayout.POINTER_UP) {
            val l = layout ?: return true
            val hit = l.elements.firstOrNull {
                event.x >= it.left && event.x <= it.right && event.y >= it.top && event.y <= it.bottom
            }
            if (hit != null) callbacks.onActionTap(hit.actionId)
        }
        return true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val l = layout
        val w = l?.pillWidthPx?.roundToInt()?.coerceAtLeast(1) ?: MeasureSpec.getSize(widthMeasureSpec)
        val h = l?.pillHeightPx?.roundToInt()?.coerceAtLeast(1) ?: MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
    }

    private val neck = Path()
    private val neckPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

    // Draw a narrowing meniscus only between aligned neighbours. The window and
    // Rust hit rectangles stay fixed while the existing reposition spring settles.
    private fun drawJoin(canvas: Canvas, a: HudElementRect, b: HudElementRect, amount: Float) {
        if (a.actionId == NativeHudLayout.ACTION_THUMBNAIL || b.actionId == NativeHudLayout.ACTION_THUMBNAIL) return
        val ax = (a.left + a.right) / 2f
        val ay = (a.top + a.bottom) / 2f
        val vertical = abs(ax - (b.left + b.right) / 2f) < 1f
        if (!vertical && abs(ay - (b.top + b.bottom) / 2f) >= 1f) return
        val gap = if (vertical) b.top - a.bottom else b.left - a.right
        if (gap <= 0f || gap > density * 16f) return
        val span = if (vertical) min(a.right - a.left, b.right - b.left)
            else min(a.bottom - a.top, b.bottom - b.top)
        val edge = span * 0.34f * amount
        val waist = edge * amount * 0.58f
        canvas.save()
        if (vertical) {
            canvas.translate(ax, a.bottom)
            canvas.rotate(90f)
        } else canvas.translate(a.right, ay)
        neck.rewind()
        neck.moveTo(-density, -edge)
        neck.cubicTo(0f, -waist, gap, -waist, gap + density, -edge)
        neck.lineTo(gap + density, edge)
        neck.cubicTo(gap, waist, 0f, waist, -density, edge)
        neck.close()
        neckPaint.alpha = (60f * amount).roundToInt()
        canvas.drawPath(neck, neckPaint)
        canvas.restore()
    }

    override fun onDraw(canvas: Canvas) {
        val l = layout ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 1f || h <= 1f) return
        val cornerPx = min(l.pillCornerPx, min(w, h) * 0.5f)
        val isGlass = styleSpec.useMonolithicTransparentPods

        // 1. Optical Liquid Glass rim/caustic/touch specular pass (drawn cleanly over SurfaceFlinger blur)
        drawGlassChrome(canvas, w, h, cornerPx)

        val lift = if (backdropStyle == HudBackdropStyle.LIQUID_GLASS) repositionGlow.coerceIn(0f, 1f) else 0f
        canvas.save()
        if (lift > 0f) {
            val stretch = min(0.018f, l.padPx / max(w, h)) * lift
            val squeeze = 0.035f * lift
            canvas.scale(
                if (w > h) 1f + stretch else 1f - squeeze,
                if (w > h) 1f - squeeze else 1f + stretch,
                w / 2f, h / 2f
            )
            for (i in 1 until l.elements.size) {
                drawJoin(canvas, l.elements[i - 1], l.elements[i], lift)
            }
        }
        // 2. Render every element from Rust HudLayout
        for (i in l.elements.indices) {
            val el = l.elements[i]
            if (el.actionId == NativeHudLayout.ACTION_THUMBNAIL) {
                drawThumbnailWithCountdown(canvas, el, l, isGlass)
            } else {
                drawActionElement(canvas, el, l, isGlass)
            }
        }
        canvas.restore()
    }

    private fun drawGlassChrome(canvas: Canvas, w: Float, h: Float, cornerPx: Float) {
        if (backdropStyle == HudBackdropStyle.SOLID) {
            val st = 1f * density
            hairlinePaint.color = outlineVariantColor
            hairlinePaint.strokeWidth = st
            bgRect.set(st * 0.5f, st * 0.5f, max(w - st * 0.5f, 1f), max(h - st * 0.5f, 1f))
            canvas.drawRoundRect(bgRect, cornerPx, cornerPx, hairlinePaint)
            return
        }

        // Subtle outer contrast hairline in Light Mode so glass stays crisp over #FFFFFF apps
        if (!isDark && backdropStyle == HudBackdropStyle.LIQUID_GLASS) {
            val outerSt = 0.85f * density
            hairlinePaint.color = Color.argb(34, 0, 0, 0)
            hairlinePaint.strokeWidth = outerSt
            bgRect.set(outerSt * 0.5f, outerSt * 0.5f, max(w - outerSt * 0.5f, 1f), max(h - outerSt * 0.5f, 1f))
            canvas.drawRoundRect(bgRect, cornerPx, cornerPx, hairlinePaint)
        }

        // API 33+ AGSL Fresnel bezel + luminous top caustic + touch specular glide + reposition glow
        if (backdropStyle == HudBackdropStyle.LIQUID_GLASS && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val shader = runCatching {
                val rs = (agslRimShader as? RuntimeShader) ?: RuntimeShader(LIQUID_RIM_AGSL).also { agslRimShader = it }
                rs.setFloatUniform("resolution", w, h)
                rs.setFloatUniform("cornerRadius", cornerPx)
                rs.setFloatUniform("bezelWidth", styleSpec.bezelWidthDp * density)
                rs.setFloatUniform("touchPos", touchX, touchY)
                rs.setFloatUniform("touchIntensity", touchIntensity.coerceIn(0f, 1f))
                rs.setFloatUniform("repositionGlow", repositionGlow.coerceIn(0f, 1f))
                rs.setFloatUniform("isDark", if (isDark) 1f else 0f)
                rs
            }.getOrNull()
            if (shader != null) {
                agslOverlayPaint.shader = shader
                bgRect.set(0f, 0f, w, h)
                canvas.drawRoundRect(bgRect, cornerPx, cornerPx, agslOverlayPaint)
                return
            }
        }

        // Fallback/Frosted/Tinted hardware LinearGradient sheen + crisp Fresnel rim
        ensureCachedRimShaders(w, h)
        if (backdropStyle == HudBackdropStyle.LIQUID_GLASS) {
            bgRect.set(0f, 0f, w, h)
            canvas.drawRoundRect(bgRect, cornerPx, cornerPx, topSheenPaint)
        }
        val extraStroke = repositionGlow * 0.9f
        val st = (styleSpec.borderWidthDp + extraStroke) * density
        rimPaint.strokeWidth = st
        bgRect.set(st * 0.5f, st * 0.5f, max(w - st * 0.5f, 1f), max(h - st * 0.5f, 1f))
        canvas.drawRoundRect(bgRect, cornerPx, cornerPx, rimPaint)
    }

    private fun ensureCachedRimShaders(w: Float, h: Float) {
        val iw = w.roundToInt()
        val ih = h.roundToInt()
        if (iw == cachedRimW && ih == cachedRimH && backdropStyle.ordinal == cachedRimStyle && isDark == cachedRimDark) {
            return
        }
        cachedRimW = iw
        cachedRimH = ih
        cachedRimStyle = backdropStyle.ordinal
        cachedRimDark = isDark

        val rimColors = when (backdropStyle) {
            HudBackdropStyle.LIQUID_GLASS -> if (isDark) {
                intArrayOf(0xD6FFFFFF.toInt(), 0x28FFFFFF, 0x24AAC8FF, 0x88C8E0FF.toInt())
            } else {
                intArrayOf(0xFAFFFFFF.toInt(), 0x4CFFFFFF, 0x38C8DCFF, 0xA8FFFFFF.toInt())
            }
            HudBackdropStyle.TINTED -> intArrayOf(
                withAlpha(accentColor, 0.72f),
                withAlpha(Color.WHITE, if (isDark) 0.28f else 0.60f)
            )
            HudBackdropStyle.FROSTED -> intArrayOf(
                withAlpha(Color.WHITE, if (isDark) 0.28f else 0.78f),
                withAlpha(Color.WHITE, if (isDark) 0.16f else 0.48f)
            )
            HudBackdropStyle.SOLID -> intArrayOf(outlineVariantColor, outlineVariantColor)
        }
        val positions = if (rimColors.size == 4) floatArrayOf(0f, 0.38f, 0.68f, 1f) else null
        rimPaint.shader = LinearGradient(0f, 0f, w, h, rimColors, positions, Shader.TileMode.CLAMP)

        topSheenPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(
                withAlpha(Color.WHITE, if (isDark) 0.16f else 0.42f),
                Color.TRANSPARENT,
                withAlpha(Color.BLACK, if (isDark) 0.10f else 0.04f)
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    private fun drawThumbnailWithCountdown(canvas: Canvas, el: HudElementRect, l: HudLayout, isGlass: Boolean) {
        val strokePx = 2.4f * density
        val half = strokePx * 0.5f
        val left = el.left + half
        val top = el.top + half
        val right = max(el.right - half, left + 1f)
        val bottom = max(el.bottom - half, top + 1f)
        val outerR = min(el.cornerPx, min(right - left, bottom - top) * 0.5f)

        if (!showCountdown) {
            ringTrackPaint.strokeWidth = 0.9f * density
            ringTrackPaint.color = withAlpha(if (isDark) Color.WHITE else Color.BLACK, if (isDark) 0.34f else 0.24f)
            podRect.set(left, top, right, bottom)
            canvas.drawRoundRect(podRect, outerR, outerR, ringTrackPaint)
        } else {
            ringTrackPaint.strokeWidth = strokePx
            ringTrackPaint.color = withAlpha(if (isDark) Color.WHITE else Color.BLACK, if (isDark) 0.22f else 0.16f)
            podRect.set(left, top, right, bottom)
            canvas.drawRoundRect(podRect, outerR, outerR, ringTrackPaint)

            val prog = countdownProgress.coerceIn(0f, 1f)
            if (prog > 0.002f) {
                val midX = (left + right) * 0.5f
                ringFullPath.reset()
                ringFullPath.moveTo(midX, top)
                ringFullPath.lineTo(right - outerR, top)
                podRect.set(right - 2f * outerR, top, right, top + 2f * outerR)
                ringFullPath.arcTo(podRect, -90f, 90f, false)
                ringFullPath.lineTo(right, bottom - outerR)
                podRect.set(right - 2f * outerR, bottom - 2f * outerR, right, bottom)
                ringFullPath.arcTo(podRect, 0f, 90f, false)
                ringFullPath.lineTo(left + outerR, bottom)
                podRect.set(left, bottom - 2f * outerR, left + 2f * outerR, bottom)
                ringFullPath.arcTo(podRect, 90f, 90f, false)
                ringFullPath.lineTo(left, top + outerR)
                podRect.set(left, top, left + 2f * outerR, top + 2f * outerR)
                ringFullPath.arcTo(podRect, 180f, 90f, false)
                ringFullPath.close()

                pathMeasure.setPath(ringFullPath, false)
                ringSegPath.reset()
                pathMeasure.getSegment(0f, pathMeasure.length * prog, ringSegPath, true)
                ringProgressPaint.strokeWidth = strokePx
                ringProgressPaint.color = when {
                    isWarningPhase -> 0xFFFF9F0A.toInt()
                    isGlass && isDark -> Color.WHITE
                    else -> accentColor
                }
                canvas.drawPath(ringSegPath, ringProgressPaint)
            }
        }

        // Inner thumbnail image or fallback icon
        val gap = l.ringGapPx
        thumbRect.set(el.left + gap, el.top + gap, el.right - gap, el.bottom - gap)
        val innerR = min(l.thumbCornerPx, min(thumbRect.width(), thumbRect.height()) * 0.5f)
        val bmp = thumbnailBitmap
        if (bmp != null && !bmp.isRecycled) {
            val save = canvas.save()
            thumbClipPath.reset()
            thumbClipPath.addRoundRect(thumbRect, innerR, innerR, Path.Direction.CW)
            canvas.clipPath(thumbClipPath)
            // Center-crop src rect
            val bw = bmp.width
            val bh = bmp.height
            val dstRatio = thumbRect.width() / max(thumbRect.height(), 1f)
            val srcRatio = bw.toFloat() / max(bh.toFloat(), 1f)
            if (srcRatio > dstRatio) {
                val cropW = (bh * dstRatio).roundToInt().coerceIn(1, bw)
                val sx = (bw - cropW) / 2
                thumbSrcRect.set(sx, 0, sx + cropW, bh)
            } else {
                val cropH = (bw / dstRatio).roundToInt().coerceIn(1, bh)
                val sy = (bh - cropH) / 2
                thumbSrcRect.set(0, sy, bw, sy + cropH)
            }
            canvas.drawBitmap(bmp, thumbSrcRect, thumbRect, bitmapPaint)
            canvas.restoreToCount(save)
        } else {
            podFillPaint.color = when {
                isGlass && isDark -> 0xE6222836.toInt()
                isGlass && !isDark -> 0xF0FFFFFF.toInt()
                else -> surfaceHighestColor
            }
            canvas.drawRoundRect(thumbRect, innerR, innerR, podFillPaint)
            val tint = if (isGlass) (if (isDark) Color.WHITE else 0xFF141821.toInt()) else onSurfaceColor
            drawCenteredIcon(canvas, R.drawable.ic_hud_image, thumbRect, l.thumbSizePx * 0.45f, tint)
        }
    }

    private fun drawActionElement(canvas: Canvas, el: HudElementRect, l: HudLayout, isGlass: Boolean) {
        val neutralInk = when {
            isGlass && isDark -> Color.WHITE
            isGlass && !isDark -> 0xFF11151E.toInt()
            else -> onSurfaceColor
        }
        val neutralPodBg = when {
            !isGlass -> surfaceHighestColor
            backdropStyle == HudBackdropStyle.LIQUID_GLASS -> GlassPod.Neutral.argb(isDark)
            isDark -> 0xE0202634.toInt()
            else -> 0xECFFFFFF.toInt()
        }
        val podBorder = when {
            !isGlass -> Color.TRANSPARENT
            isDark -> withAlpha(Color.WHITE, 0.18f)
            else -> withAlpha(Color.BLACK, 0.08f)
        }
        val keepPodBg = when {
            !isGlass -> accentContainerColor
            backdropStyle == HudBackdropStyle.LIQUID_GLASS -> GlassPod.Keep.argb(isDark)
            isDark -> 0xE81C3B6E.toInt()
            else -> 0xF2DCE8FF.toInt()
        }
        val keepInk = when {
            !isGlass -> accentColor
            isDark -> 0xFFD8E7FF.toInt()
            else -> 0xFF0B3D91.toInt()
        }
        val timerPodBg = when {
            !isGlass -> if (isDark) 0xFF533906.toInt() else 0xFFFFE5B8.toInt()
            backdropStyle == HudBackdropStyle.LIQUID_GLASS -> GlassPod.Timer.argb(isDark)
            isDark -> 0xE8573B08.toInt()
            else -> 0xF2FFF0CC.toInt()
        }
        val timerInk = when {
            !isGlass -> if (isDark) 0xFFFFE2AD.toInt() else 0xFF331B00.toInt()
            isDark -> 0xFFFFD88A.toInt()
            else -> 0xFF8A4F00.toInt()
        }
        val deletePodBg = when {
            !isGlass -> if (isDark) 0xFF381619.toInt() else 0xFFFEE2E2.toInt()
            backdropStyle == HudBackdropStyle.LIQUID_GLASS -> GlassPod.Delete.argb(isDark)
            isDark -> 0xE8631A1A.toInt()
            else -> 0xF2FFE0DE.toInt()
        }
        val deleteInk = when {
            !isGlass -> if (isDark) 0xFFFFDAD6.toInt() else 0xFF410002.toInt()
            isDark -> 0xFFFFB4AB.toInt()
            else -> 0xFFB31B1B.toInt()
        }

        val (bg, ink) = when (el.actionId) {
            NativeHudLayout.ACTION_KEEP,
            NativeHudLayout.ACTION_UNDO_TRASH,
            NativeHudLayout.ACTION_CAPTURE_MORE,
            NativeHudLayout.ACTION_OPEN_SITE -> keepPodBg to keepInk
            NativeHudLayout.ACTION_TIMER -> timerPodBg to timerInk
            NativeHudLayout.ACTION_DELETE,
            NativeHudLayout.ACTION_SHARE_BURN -> deletePodBg to deleteInk
            NativeHudLayout.ACTION_TIMER_1M -> if (defaultTimerMinutes == 1L) keepPodBg to keepInk else neutralPodBg to neutralInk
            NativeHudLayout.ACTION_TIMER_5M -> if (defaultTimerMinutes == 5L) keepPodBg to keepInk else neutralPodBg to neutralInk
            NativeHudLayout.ACTION_TIMER_15M -> if (defaultTimerMinutes == 15L) keepPodBg to keepInk else neutralPodBg to neutralInk
            NativeHudLayout.ACTION_TIMER_1H -> if (defaultTimerMinutes == 60L) keepPodBg to keepInk else neutralPodBg to neutralInk
            NativeHudLayout.ACTION_TIMER_24H -> if (defaultTimerMinutes == 1440L) keepPodBg to keepInk else neutralPodBg to neutralInk
            else -> neutralPodBg to neutralInk
        }

        val isPressed = el.actionId == pressedActionId && pressedPodScale < 0.999f
        val save = if (isPressed) {
            canvas.save().also {
                canvas.scale(
                    pressedPodScale,
                    pressedPodScale,
                    (el.left + el.right) * 0.5f,
                    (el.top + el.bottom) * 0.5f
                )
            }
        } else -1

        podRect.set(el.left, el.top, el.right, el.bottom)
        val r = min(el.cornerPx, min(podRect.width(), podRect.height()) * 0.5f)
        podFillPaint.color = bg
        canvas.drawRoundRect(podRect, r, r, podFillPaint)

        if (podBorder != Color.TRANSPARENT) {
            podBorderPaint.color = podBorder
            podBorderPaint.strokeWidth = 0.75f * density
            canvas.drawRoundRect(podRect, r, r, podBorderPaint)
        }
        if (isPressed) {
            canvas.drawRoundRect(podRect, r, r, pressOverlayPaint)
        }

        val textLabel: String? = when (el.actionId) {
            NativeHudLayout.ACTION_TIMER_1M -> "1m"
            NativeHudLayout.ACTION_TIMER_5M -> "5m"
            NativeHudLayout.ACTION_TIMER_15M -> "15m"
            NativeHudLayout.ACTION_TIMER_1H -> "1h"
            NativeHudLayout.ACTION_TIMER_24H -> "24h"
            NativeHudLayout.ACTION_OCR_LABEL -> ocrSummaryText
            NativeHudLayout.ACTION_DELETED_LABEL -> "Deleted"
            NativeHudLayout.ACTION_UNDO_TRASH -> if (podRect.width() > l.podSizePx * 1.15f) "Undo" else null
            NativeHudLayout.ACTION_DELETE -> if (podRect.width() > l.podSizePx * 1.15f) "Delete" else null
            NativeHudLayout.ACTION_OPEN_SITE -> actionableHost ?: "Open"
            else -> null
        }

        if (textLabel != null) {
            labelPaint.color = ink
            labelPaint.textSize = (11.5f * l.effectiveScale) * density
            val fm = labelPaint.fontMetrics
            val baseline = podRect.centerY() - (fm.ascent + fm.descent) * 0.5f
            if (el.actionId == NativeHudLayout.ACTION_OPEN_SITE && podRect.width() > 54f * density) {
                val iconSz = 12.5f * l.effectiveScale * density
                val iconPad = 7f * density
                val textAvail = (podRect.width() - iconSz - iconPad * 2.5f).coerceAtLeast(16f)
                val ellipsized = TextUtils.ellipsize(textLabel, labelPaint, textAvail, TextUtils.TruncateAt.END)
                val textW = labelPaint.measureText(ellipsized, 0, ellipsized.length)
                val gap = 4f * density
                val totalW = iconSz + gap + textW
                val startX = podRect.centerX() - totalW * 0.5f
                thumbRect.set(startX, podRect.centerY() - iconSz * 0.5f, startX + iconSz, podRect.centerY() + iconSz * 0.5f)
                drawCenteredIcon(canvas, R.drawable.ic_ui_arrow_diag, thumbRect, iconSz, ink)
                canvas.drawText(ellipsized, 0, ellipsized.length, startX + iconSz + gap + textW * 0.5f, baseline, labelPaint)
            } else {
                val availTextW = (podRect.width() - 12f * density).coerceAtLeast(16f)
                val ellipsized = TextUtils.ellipsize(textLabel, labelPaint, availTextW, TextUtils.TruncateAt.END)
                canvas.drawText(ellipsized, 0, ellipsized.length, podRect.centerX(), baseline, labelPaint)
            }
        } else {
            val iconRes = iconResForAction(el.actionId)
            if (iconRes != 0) {
                drawCenteredIcon(canvas, iconRes, podRect, l.iconSizePx, ink)
            }
        }

        if (save != -1) {
            canvas.restoreToCount(save)
        }
    }

    private fun drawCenteredIcon(canvas: Canvas, @DrawableRes resId: Int, bounds: RectF, sizePx: Float, tint: Int) {
        val drawable = getOrLoadIcon(resId) ?: return
        val half = (sizePx * 0.5f).roundToInt().coerceAtLeast(4)
        val cx = bounds.centerX().roundToInt()
        val cy = bounds.centerY().roundToInt()
        iconRect.set(cx - half, cy - half, cx + half, cy + half)
        drawable.bounds = iconRect
        DrawableCompat.setTint(drawable, tint)
        drawable.draw(canvas)
    }

    private fun getOrLoadIcon(@DrawableRes resId: Int): Drawable? {
        iconCache.get(resId)?.let { return it }
        val loaded = ContextCompat.getDrawable(context, resId)?.mutate() ?: return null
        iconCache.put(resId, loaded)
        return loaded
    }

    @DrawableRes
    private fun iconResForAction(actionId: Int): Int = when (actionId) {
        NativeHudLayout.ACTION_KEEP -> R.drawable.ic_hud_keep
        NativeHudLayout.ACTION_TIMER -> R.drawable.ic_hud_timer
        NativeHudLayout.ACTION_EDIT -> R.drawable.ic_hud_edit
        NativeHudLayout.ACTION_COPY_IMAGE -> R.drawable.ic_hud_copy
        NativeHudLayout.ACTION_SHARE -> R.drawable.ic_hud_share
        NativeHudLayout.ACTION_DELETE -> R.drawable.ic_hud_delete
        NativeHudLayout.ACTION_MORE -> R.drawable.ic_hud_more
        NativeHudLayout.ACTION_BACK -> R.drawable.ic_hud_back
        NativeHudLayout.ACTION_CAPTURE_MORE -> R.drawable.ic_hud_capture_more
        NativeHudLayout.ACTION_OCR -> R.drawable.ic_hud_ocr
        NativeHudLayout.ACTION_PIN -> R.drawable.ic_hud_pin
        NativeHudLayout.ACTION_REDACT -> R.drawable.ic_hud_blur
        NativeHudLayout.ACTION_SHARE_BURN -> R.drawable.ic_ui_flame
        NativeHudLayout.ACTION_REMINDER -> R.drawable.ic_hud_reminder
        NativeHudLayout.ACTION_UNDO_TRASH -> R.drawable.ic_hud_undo
        else -> 0
    }

    private fun withAlpha(color: Int, alphaFrac: Float): Int {
        val a = (alphaFrac.coerceIn(0f, 1f) * 255f).roundToInt()
        return (a shl 24) or (color and 0x00FFFFFF)
    }

    companion object {
        /**
         * Lightweight AGSL optical rim + top caustic + touch-reactive specular overlay shader.
         * Renders directly in a single HWUI pass with ZERO offscreen GraphicsLayer copies over
         * SurfaceFlinger's live hardware cross-window blur.
         */
        const val LIQUID_RIM_AGSL = """
            uniform float2 resolution;
            uniform float cornerRadius;
            uniform float bezelWidth;
            uniform float2 touchPos;
            uniform float touchIntensity;
            uniform float repositionGlow;
            uniform float isDark;

            float sdRoundedBox(float2 p, float2 b, float r) {
                float2 q = abs(p) - b + float2(r);
                return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
            }

            float2 calcNormal(float2 p, float2 b, float r) {
                float eps = 1.0;
                float dx = sdRoundedBox(p + float2(eps, 0.0), b, r) - sdRoundedBox(p - float2(eps, 0.0), b, r);
                float dy = sdRoundedBox(p + float2(0.0, eps), b, r) - sdRoundedBox(p - float2(0.0, eps), b, r);
                float len = max(length(float2(dx, dy)), 0.0001);
                return float2(dx, dy) / len;
            }

            half4 main(float2 fragCoord) {
                float2 safeRes = max(resolution, float2(2.0, 2.0));
                float2 halfSize = safeRes * 0.5;
                float2 p = fragCoord - halfSize;
                float r = clamp(cornerRadius, 1.0, min(halfSize.x, halfSize.y));
                float d = sdRoundedBox(p, halfSize, r);
                if (d > 0.5) {
                    return half4(0.0);
                }

                float bw = clamp(bezelWidth, 6.0, min(halfSize.x, halfSize.y) * 0.45);
                float edgeT = clamp(1.0 - (-d / bw), 0.0, 1.0);
                float2 n = calcNormal(p, halfSize, r);

                float topLight = clamp(-n.y * 0.74 - n.x * 0.44, 0.0, 1.0);
                float bottomBounce = clamp(n.y * 0.62 + n.x * 0.42, 0.0, 1.0);
                float dualArc = 0.80 * topLight + 0.38 * bottomBounce + 0.14;

                float rimThickness = bw * mix(0.085, 0.13, repositionGlow);
                float rimMask = 1.0 - smoothstep(0.0, rimThickness, -d);
                float rimPeak = mix(0.86, 0.72, isDark) + repositionGlow * 0.22;
                float rimAlpha = clamp(rimMask * dualArc * rimPeak, 0.0, 0.95);

                float innerBloom = pow(edgeT, 1.6) * topLight * mix(0.18, 0.10, isDark);
                float holdAura = pow(edgeT, 1.35) * repositionGlow * 0.18;

                float touchDist = length(fragCoord - touchPos);
                float touchRadius = max(min(safeRes.x, safeRes.y) * 1.15, 52.0);
                float touchGlow = exp(-(touchDist * touchDist) / (touchRadius * touchRadius * 0.38))
                    * touchIntensity * mix(0.18, 0.22, isDark);

                float totalLight = clamp(rimAlpha + innerBloom + holdAura + touchGlow, 0.0, 0.95);
                half3 tint = mix(half3(1.0, 1.0, 1.0), half3(0.84, 0.92, 1.0), half(bottomBounce * 0.65));
                return half4(tint * half(totalLight), half(totalLight));
            }
        """
    }
}
