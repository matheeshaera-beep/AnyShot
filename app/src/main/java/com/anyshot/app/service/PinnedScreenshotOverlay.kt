package com.anyshot.app.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Outline
import android.view.GestureDetector
import android.view.ViewConfiguration
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.anyshot.app.R
import com.anyshot.app.data.AppThemeMode
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.data.ThumbnailCache
import com.anyshot.app.data.UserPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Native Android View draggable, resizable floating reference window ("Pin to Screen").
 * Shares dynamic Material You / app light-dark surface colors with the rest of AnyShot.
 */
class PinnedScreenshotOverlay(
    private val context: Context,
    private val userPreferences: UserPreferences,
    private val onCloseAndDelete: (ScreenshotEntity) -> Unit,
    private val onClosed: () -> Unit = {}
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var rootView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var scope: CoroutineScope? = null
    private var loadedBitmap: Bitmap? = null

    @SuppressLint("ClickableViewAccessibility")
    fun show(screenshot: ScreenshotEntity) {
        dismiss(notify = false)
        val density = context.resources.displayMetrics.density
        val dm = context.resources.displayMetrics
        val initW = (dm.widthPixels * 0.56f).roundToInt().coerceIn((180 * density).roundToInt(), (320 * density).roundToInt())
        val initH = (initW * 1.35f).roundToInt().coerceAtMost((dm.heightPixels * 0.62f).roundToInt())

        val isDark = when (userPreferences.settings.value.themeMode) {
            AppThemeMode.DARK -> true
            AppThemeMode.LIGHT -> false
            AppThemeMode.SYSTEM ->
                (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
        }

        val accent: Int = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                ContextCompat.getColor(
                    context,
                    if (isDark) android.R.color.system_accent1_200 else android.R.color.system_accent1_600
                )
            }.getOrNull()
        } else null) ?: if (isDark) 0xFFA8C7FA.toInt() else 0xFF2563EB.toInt()

        val surfaceColor: Int = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                ContextCompat.getColor(
                    context,
                    if (isDark) android.R.color.system_neutral1_900 else android.R.color.system_neutral1_50
                )
            }.getOrNull()
        } else null) ?: if (isDark) 0xFF151922.toInt() else 0xFFF6F7FC.toInt()

        val barColor: Int = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                ContextCompat.getColor(
                    context,
                    if (isDark) android.R.color.system_neutral1_800 else android.R.color.system_neutral1_100
                )
            }.getOrNull()
        } else null) ?: if (isDark) 0xFF1F2430.toInt() else 0xFFEAEFF8.toInt()

        val onSurface = if (isDark) 0xFFF0F2F8.toInt() else 0xFF141821.toInt()
        val onSurfaceMuted = if (isDark) 0xFFA2ABBD.toInt() else 0xFF525B6E.toInt()
        val borderStroke = if (isDark) 0x44FFFFFF else 0x33000000
        val dangerColor = if (isDark) 0xFFF87171.toInt() else 0xFFDC2626.toInt()

        val lp = WindowManager.LayoutParams(
            initW,
            initH,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (dm.widthPixels - initW) / 2
            y = (96 * density).roundToInt()
            alpha = 0.94f
        }
        layoutParams = lp

        val container = FrameLayout(context).apply {
            // A second finger near a toolbar still belongs to the image pinch.
            isMotionEventSplittingEnabled = false
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 22f * density
                setColor(surfaceColor)
                setStroke((1f * density).roundToInt().coerceAtLeast(1), borderStroke)
            }
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, 22f * density)
                }
            }
            clipToOutline = true
        }

        val imgMatrix = Matrix()
        val viewport = PinnedImageViewport()
        val imageView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.MATRIX
            setBackgroundColor(surfaceColor)
        }
        fun applyImageMatrix() {
            val bmp = loadedBitmap ?: return
            val vw = imageView.width.toFloat()
            val vh = imageView.height.toFloat()
            if (vw <= 1f || vh <= 1f || bmp.width <= 0 || bmp.height <= 0) return
            val baseScale = minOf(vw / bmp.width, vh / bmp.height)
            viewport.resize(Size(vw, vh), Size(bmp.width * baseScale, bmp.height * baseScale))
            val totalScale = baseScale * viewport.zoom
            val tx = (vw - bmp.width * totalScale) / 2f + viewport.pan.x
            val ty = (vh - bmp.height * totalScale) / 2f + viewport.pan.y
            imgMatrix.reset()
            imgMatrix.postScale(totalScale, totalScale)
            imgMatrix.postTranslate(tx, ty)
            imageView.imageMatrix = imgMatrix
        }
        imageView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyImageMatrix() }
        container.addView(
            imageView,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                topMargin = (42 * density).roundToInt()
                bottomMargin = (46 * density).roundToInt()
            }
        )

        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(barColor)
            setPadding((12 * density).roundToInt(), 0, (6 * density).roundToInt(), 0)
        }

        val title = TextView(context).apply {
            text = "Pinned"
            setTextColor(onSurface)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            maxLines = 1
        }
        topBar.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val deleteCloseBtn = ImageView(context).apply {
            setImageResource(R.drawable.ic_hud_delete)
            imageTintList = ColorStateList.valueOf(dangerColor)
            contentDescription = "Close and Delete"
            val p = (7 * density).roundToInt()
            setPadding(p, p, p, p)
            setOnClickListener {
                dismiss(notify = true)
                onCloseAndDelete(screenshot)
            }
        }
        topBar.addView(deleteCloseBtn, LinearLayout.LayoutParams((34 * density).roundToInt(), (34 * density).roundToInt()))

        val closeBtn = ImageView(context).apply {
            setImageResource(R.drawable.ic_hud_close)
            imageTintList = ColorStateList.valueOf(onSurfaceMuted)
            contentDescription = "Close Pinned Window"
            val p = (7 * density).roundToInt()
            setPadding(p, p, p, p)
            setOnClickListener { dismiss(notify = true) }
        }
        topBar.addView(closeBtn, LinearLayout.LayoutParams((34 * density).roundToInt(), (34 * density).roundToInt()))

        var dragStartX = 0f
        var dragStartY = 0f
        var winStartX = 0
        var winStartY = 0
        val dragListener = View.OnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragStartX = event.rawX
                    dragStartY = event.rawY
                    winStartX = lp.x
                    winStartY = lp.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = winStartX + (event.rawX - dragStartX).roundToInt()
                    lp.y = winStartY + (event.rawY - dragStartY).roundToInt()
                    runCatching { windowManager.updateViewLayout(container, lp) }
                    true
                }
                else -> false
            }
        }
        topBar.setOnTouchListener(dragListener)

        val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        var previous = Offset.Zero
        var span = 0f
        var pinched = false
        var dragging = false
        var doubleTap = false
        val taps = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onDoubleTap(e: MotionEvent): Boolean {
                doubleTap = true
                return true
            }
        }).apply { setIsLongpressEnabled(false) }

        fun MotionEvent.point(index: Int) = Offset(getX(index), getY(index))
        imageView.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                pinched = false
                doubleTap = false
                dragging = false
                previous = event.point(0)
                dragListener.onTouch(imageView, event)
            }
            taps.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> {
                    // Rebase on the remaining fingers, even when the first finger lifts.
                    pinched = true
                    val skip = if (event.actionMasked == MotionEvent.ACTION_POINTER_UP) event.actionIndex else -1
                    val first = if (skip == 0) 1 else 0
                    val second = if (skip == 0 || skip == 1) 2 else 1
                    previous = event.point(first)
                    if (second < event.pointerCount) {
                        val other = event.point(second)
                        span = (other - previous).getDistance()
                        previous = (previous + other) / 2f
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (event.pointerCount >= 2) {
                        val a = event.point(0)
                        val b = event.point(1)
                        val center = (a + b) / 2f
                        val distance = (a - b).getDistance()
                        val factor = if (span > 1f && distance > 1f) distance / span else 1f
                        viewport.transform(previous, center, factor)
                        previous = center
                        span = distance
                        applyImageMatrix()
                    } else {
                        val point = event.point(0)
                        if (!dragging && (point - previous).getDistance() > slop) dragging = true
                        if (viewport.zoom > 1f && (dragging || pinched)) {
                            viewport.transform(previous, point, 1f)
                            previous = point
                            applyImageMatrix()
                        } else if (dragging && !pinched && !doubleTap) {
                            dragListener.onTouch(imageView, event)
                        }
                    }
                }
                MotionEvent.ACTION_UP -> if (doubleTap && !pinched && !dragging) {
                    viewport.doubleTap(event.point(0))
                    applyImageMatrix()
                }
            }
            true
        }

        container.addView(
            topBar,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (42 * density).roundToInt()).apply {
                gravity = Gravity.TOP
            }
        )

        val bottomBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(barColor)
            setPadding((10 * density).roundToInt(), 0, (4 * density).roundToInt(), 0)
        }

        val opacitySlider = SeekBar(context).apply {
            max = 75
            progress = 69
            contentDescription = "Opacity"
            progressTintList = ColorStateList.valueOf(accent)
            thumbTintList = ColorStateList.valueOf(accent)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    lp.alpha = ((progress + 25) / 100f).coerceIn(0.25f, 1f)
                    runCatching { windowManager.updateViewLayout(container, lp) }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        bottomBar.addView(opacitySlider, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val resizeGrip = TextView(context).apply {
            text = "⤢"
            setTextColor(if (isDark) 0xFF0A1628.toInt() else 0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            contentDescription = "Resize Pinned Window"
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 12f * density
                setColor(accent)
            }
        }
        var resizeStartX = 0f
        var resizeStartY = 0f
        var startW = 0
        var startH = 0
        resizeGrip.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    resizeStartX = event.rawX
                    resizeStartY = event.rawY
                    startW = lp.width
                    startH = lp.height
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val minW = (150 * density).roundToInt()
                    val minH = (170 * density).roundToInt()
                    val maxW = (dm.widthPixels * 0.94f).roundToInt()
                    val maxH = (dm.heightPixels * 0.85f).roundToInt()
                    lp.width = (startW + (event.rawX - resizeStartX).roundToInt()).coerceIn(minW, maxW)
                    lp.height = (startH + (event.rawY - resizeStartY).roundToInt()).coerceIn(minH, maxH)
                    runCatching { windowManager.updateViewLayout(container, lp) }
                    true
                }
                else -> false
            }
        }
        bottomBar.addView(
            resizeGrip,
            LinearLayout.LayoutParams((44 * density).roundToInt(), (34 * density).roundToInt()).apply {
                marginStart = (6 * density).roundToInt()
                marginEnd = (4 * density).roundToInt()
            }
        )

        container.addView(
            bottomBar,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (46 * density).roundToInt()).apply {
                gravity = Gravity.BOTTOM
            }
        )

        rootView = container
        runCatching { windowManager.addView(container, lp) }.onFailure {
            rootView = null
            onClosed()
            return
        }

        val loadScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        scope = loadScope
        loadScope.launch {
            val bmp = ThumbnailCache.loadFullBitmap(
                context = context,
                uriString = screenshot.uriString,
                filePath = screenshot.filePath,
                maxEdgePx = 1280
            ) ?: return@launch
            if (!isActive) {
                if (!bmp.isRecycled) bmp.recycle()
                return@launch
            }
            try {
                withContext(Dispatchers.Main) {
                    if (rootView === container) {
                        loadedBitmap = bmp
                        imageView.setImageBitmap(bmp)
                        imageView.post { applyImageMatrix() }
                    } else if (!bmp.isRecycled) {
                        bmp.recycle()
                    }
                }
            } catch (e: CancellationException) {
                if (loadedBitmap !== bmp && !bmp.isRecycled) bmp.recycle()
                throw e
            }
        }
    }

    fun isShowing(): Boolean = rootView != null

    fun dismiss(notify: Boolean = true) {
        scope?.cancel()
        scope = null
        rootView?.let { v ->
            runCatching { windowManager.removeViewImmediate(v) }
        }
        rootView = null
        layoutParams = null
        loadedBitmap?.let { bmp ->
            if (!bmp.isRecycled) bmp.recycle()
        }
        loadedBitmap = null
        if (notify) onClosed()
    }
}
