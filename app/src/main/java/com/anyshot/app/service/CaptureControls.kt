package com.anyshot.app.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.anyshot.app.R
import com.anyshot.app.ScreenshotApplication
import com.anyshot.app.data.HudBackdropStyle
import kotlin.math.roundToInt

/** Small non-focusable strip so the source app keeps receiving manual scroll events. */
internal class CaptureControls(private val service: AccessibilityService, private val layout: HudLayout) {
    var done = false
        private set
    var cancelled = false
        private set
    private val wm = service.getSystemService(WindowManager::class.java)
    private val bar = LinearLayout(service)
    private val thumbnail = ImageView(service)
    private val finish = ImageButton(service)
    private val status = TextView(service)
    private var warned = false
    private var preview: Bitmap? = null
    private var height = 0

    fun show() {
        val vertical = layout.pillHeightPx > layout.pillWidthPx
        val pad = layout.padPx.roundToInt()
        val pod = layout.podSizePx.roundToInt()
        bar.orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        bar.setPadding(pad, pad, pad, pad)
        bar.gravity = Gravity.CENTER
        val settings = (service.application as ScreenshotApplication).userPreferences.settings.value
        val glass = settings.hudBackdropStyle == HudBackdropStyle.LIQUID_GLASS
        bar.background = GradientDrawable().apply {
            cornerRadius = layout.pillCornerPx
            if (glass) {
                orientation = GradientDrawable.Orientation.TOP_BOTTOM
                colors = intArrayOf(0xE13B4554.toInt(), 0xDE19212D.toInt(), 0xEC121923.toInt())
                setStroke(service.resources.displayMetrics.density.roundToInt(), 0x55FFFFFF)
            } else setColor(0xFF1B2029.toInt())
        }
        fun button(view: ImageButton, icon: Int, label: String, color: Int, tint: Int, action: () -> Unit) {
            view.setImageResource(icon)
            view.contentDescription = label
            view.setColorFilter(tint)
            view.background = GradientDrawable().apply {
                cornerRadius = layout.podCornerPx
                setColor(color)
            }
            val inset = ((pod - layout.iconSizePx) / 2).roundToInt()
            view.setPadding(inset, inset, inset, inset)
            view.scaleType = ImageView.ScaleType.FIT_CENTER
            view.setOnClickListener { action() }
            bar.addView(view, pod, pod)
        }
        button(ImageButton(service), R.drawable.ic_hud_close, "Cancel capture", 0x22FFFFFF, Color.WHITE) {
            cancelled = true
            done = true
        }
        fun centerParams() = if (vertical) LinearLayout.LayoutParams(-1, 0, 1f)
            else LinearLayout.LayoutParams(0, -1, 1f)
        thumbnail.contentDescription = "Long screenshot preview"
        thumbnail.scaleType = ImageView.ScaleType.FIT_CENTER
        bar.addView(thumbnail, centerParams())
        status.gravity = Gravity.CENTER
        status.setTextColor(Color.WHITE)
        status.visibility = View.GONE
        bar.addView(status, centerParams())
        button(finish, R.drawable.ic_hud_check, "Done", 0xFFB4D1FF.toInt(), 0xFF092F60.toInt()) {
            done = true
        }
        val params = WindowManager.LayoutParams(
            layout.pillWidthPx.roundToInt(), layout.pillHeightPx.roundToInt(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = layout.restX.roundToInt()
            y = layout.restY.roundToInt()
        }
        bar.alpha = 0f
        bar.scaleX = .83f
        bar.scaleY = .83f
        wm.addView(bar, params)
        bar.animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setInterpolator(DecelerateInterpolator()).setDuration(240).start()
    }

    fun visible(show: Boolean) {
        bar.visibility = if (show) View.VISIBLE else View.INVISIBLE
    }

    fun gap() {
        android.widget.Toast.makeText(service, "Scroll back to fill the gap", android.widget.Toast.LENGTH_SHORT).show()
    }

    fun matched() {
        if (warned) {
            warned = false
            status.visibility = View.GONE
            thumbnail.visibility = View.VISIBLE
            finish.contentDescription = "Done"
        }
    }

    fun confirmPartial(): Boolean {
        if (warned) return true
        warned = true
        done = false
        thumbnail.visibility = View.GONE
        status.text = "Use partial"
        status.visibility = View.VISIBLE
        finish.contentDescription = "Use partial"
        gap()
        return false
    }

    fun finishing() {
        finish.isEnabled = false
        thumbnail.visibility = View.GONE
        status.text = "Saving…"
        status.visibility = View.VISIBLE
    }

    // Small incremental progress image. Full-resolution alignment stays in Rust.
    fun update(frame: Bitmap, report: NativeStitcher.Report) {
        val old = preview
        val w = 48
        val h = (report.height.toLong() * w / frame.width).coerceIn(1, 420).toInt()
        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val extra = (report.height - height).coerceIn(1, frame.height)
        val up = report.direction == 2
        // Replace the previous fixed edge with the new content and one copy of the edge.
        val fixed = if (up) report.fixedTop else report.fixedBottom
        val rows = (extra + fixed).coerceIn(1, frame.height)
        val strip = (h * rows.toFloat() / report.height).roundToInt().coerceIn(1, h)
        if (old != null && strip < h) {
            val trim = (old.height * fixed.toFloat() / height).roundToInt().coerceIn(0, old.height - 1)
            val src = if (up) Rect(0, trim, w, old.height) else Rect(0, 0, w, old.height - trim)
            val dst = if (up) Rect(0, strip, w, h) else Rect(0, 0, w, h - strip)
            canvas.drawBitmap(old, src, dst, null)
        }
        val y = if (up) 0 else frame.height - rows
        val top = if (up) 0 else h - strip
        canvas.drawBitmap(frame, Rect(0, y, frame.width, y + rows), Rect(0, top, w, top + strip), null)
        preview = result
        height = report.height
        thumbnail.setImageBitmap(result)
    }

    fun close() {
        if (bar.isAttachedToWindow) runCatching { wm.removeViewImmediate(bar) }
    }
}
