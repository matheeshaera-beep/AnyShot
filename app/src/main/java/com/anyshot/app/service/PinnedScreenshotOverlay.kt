package com.anyshot.app.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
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
import com.anyshot.app.R
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.data.ThumbnailCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Pure native Android View draggable, resizable, semi-transparent floating reference window
 * for "Pin to Screen" (e.g. reading OTPs, addresses, or recipes over another app) with
 * an opacity slider and 1-tap Close & Delete.
 */
class PinnedScreenshotOverlay(
    private val context: Context,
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
            alpha = 0.92f
        }
        layoutParams = lp

        val container = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 20f * density
                setColor(0xEE141822.toInt())
                setStroke((1.2f * density).roundToInt().coerceAtLeast(1), 0x667CACF8)
            }
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, 20f * density)
                }
            }
            clipToOutline = true
        }

        val imageView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(0xFF0B0E14.toInt())
        }
        container.addView(
            imageView,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                topMargin = (40 * density).roundToInt()
                bottomMargin = (38 * density).roundToInt()
            }
        )

        // Top drag bar + Close & Delete / Close buttons
        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xCC181E2B.toInt())
            setPadding((10 * density).roundToInt(), 0, (6 * density).roundToInt(), 0)
        }

        val title = TextView(context).apply {
            text = "Pinned Shot"
            setTextColor(0xFFE6EDF8.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 1
        }
        topBar.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val deleteCloseBtn = ImageView(context).apply {
            setImageResource(R.drawable.ic_hud_delete)
            imageTintList = ColorStateList.valueOf(0xFFF87171.toInt())
            contentDescription = "Close and Delete"
            val p = (6 * density).roundToInt()
            setPadding(p, p, p, p)
            setOnClickListener {
                dismiss(notify = true)
                onCloseAndDelete(screenshot)
            }
        }
        topBar.addView(deleteCloseBtn, LinearLayout.LayoutParams((32 * density).roundToInt(), (32 * density).roundToInt()))

        val closeBtn = ImageView(context).apply {
            setImageResource(R.drawable.ic_hud_close)
            imageTintList = ColorStateList.valueOf(0xFFCBD5E1.toInt())
            contentDescription = "Close Pinned Window"
            val p = (6 * density).roundToInt()
            setPadding(p, p, p, p)
            setOnClickListener { dismiss(notify = true) }
        }
        topBar.addView(closeBtn, LinearLayout.LayoutParams((32 * density).roundToInt(), (32 * density).roundToInt()))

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
        imageView.setOnTouchListener(dragListener)

        container.addView(
            topBar,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (40 * density).roundToInt()).apply {
                gravity = Gravity.TOP
            }
        )

        // Bottom opacity slider + resize grip
        val bottomBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xCC181E2B.toInt())
            setPadding((10 * density).roundToInt(), 0, (4 * density).roundToInt(), 0)
        }

        val opacitySlider = SeekBar(context).apply {
            max = 75
            progress = 67 // 25% + 67% = 92%
            contentDescription = "Opacity"
            progressTintList = ColorStateList.valueOf(0xFF7CACF8.toInt())
            thumbTintList = ColorStateList.valueOf(0xFF7CACF8.toInt())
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
            setTextColor(0xFF94A3B8.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER
            contentDescription = "Resize Pinned Window"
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
        bottomBar.addView(resizeGrip, LinearLayout.LayoutParams((36 * density).roundToInt(), (36 * density).roundToInt()))

        container.addView(
            bottomBar,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (38 * density).roundToInt()).apply {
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
            )
            withContext(Dispatchers.Main) {
                if (rootView === container && bmp != null) {
                    loadedBitmap = bmp
                    imageView.setImageBitmap(bmp)
                } else if (bmp != null && !bmp.isRecycled) {
                    bmp.recycle()
                }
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
