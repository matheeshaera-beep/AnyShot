package com.anyshot.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

internal class CaptureViewport(val screen: IntSize, val width: Int, val height: Int, val inset: Float) {
    val fitWidth = screen.width.toFloat() / width
    val overview = minOf(fitWidth, (screen.height - 2 * inset).coerceAtLeast(1f) / height)
    var scale by mutableFloatStateOf(overview)
    var origin by mutableStateOf(clamp(Offset(0f, inset), overview))
    val span get() = scale * height
    fun row(y: Float) = ((y - origin.y) / span).coerceIn(0f, 1f)
    fun handle(fraction: Float) = (origin.y + fraction * span).coerceIn(inset, screen.height - inset)

    fun dragHandle(initial: Float, distance: Float): Float = row(handle(initial) + distance)

    private fun clamp(p: Offset, zoom: Float): Offset {
        val dx = screen.width - width * zoom
        val dy = screen.height - height * zoom
        return Offset(if (dx >= 0) dx / 2 else p.x.coerceIn(dx, 0f),
            if (dy >= 2 * inset) dy / 2 else p.y.coerceIn(dy - inset, inset))
    }

    fun move(focus: Offset, pan: Offset, factor: Float) {
        val next = (scale * factor).coerceIn(overview, fitWidth * 5f)
        origin = clamp(focus + (origin - focus) * (next / scale) + pan, next)
        scale = next
    }
}

private data class Detail(val rows: Rect, val image: Bitmap)

@Composable
internal fun LongCaptureCanvas(
    file: File, overview: Bitmap, width: Int, height: Int, busy: Boolean,
    top: Float, bottom: Float, onCrop: (Float, Float) -> Unit
) {
    var sizePx by remember { mutableStateOf(IntSize.Zero) }
    val inset = with(androidx.compose.ui.platform.LocalDensity.current) { 24.dp.toPx() }
    val view = remember(sizePx, width, height, inset) {
        CaptureViewport(IntSize(sizePx.width.coerceAtLeast(1), sizePx.height.coerceAtLeast(1)), width, height,
            minOf(inset, sizePx.height / 4f))
    }
    val cropTop by rememberUpdatedState(top)
    val cropBottom by rememberUpdatedState(bottom)
    val tint = MaterialTheme.colorScheme.primary
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    var detail by remember { mutableStateOf<Detail?>(null) }

    // Keep the small overview during motion. Decode only a window around the
    // visible rows for reading and precise cropping at higher magnification.
    val sample = Integer.highestOneBit((1f / view.scale).toInt().coerceAtLeast(1))
    val band = ((sizePx.height / view.scale).toInt().coerceIn(1, height) / 2).coerceAtLeast(1)
    val index = (view.row(0f) * height).toInt() / band
    LaunchedEffect(view, sample, band, index) {
        if (sizePx.width == 0 || overview.height >= height / sample) {
            detail = null
            return@LaunchedEffect
        }
        delay(70)
        val rows = Rect(0, ((index - 1) * band).coerceAtLeast(0), width, ((index + 4) * band).coerceAtMost(height))
        detail = withContext(Dispatchers.IO) {
            try {
                @Suppress("DEPRECATION")
                val decoder = BitmapRegionDecoder.newInstance(file.path, false) ?: return@withContext null
                try {
                    decoder.decodeRegion(rows, BitmapFactory.Options().apply { inSampleSize = sample })?.let { Detail(rows, it) }
                } finally { decoder.recycle() }
            } catch (_: Exception) { null }
        }
    }

    Canvas(Modifier.fillMaxSize().clipToBounds().onSizeChanged { sizePx = it }
        .semantics { contentDescription = "Long screenshot. Pinch to zoom, drag to move, or drag the ends to crop." }
        .pointerInput(view, busy) {
            if (busy) return@pointerInput
            detectTapGestures(onDoubleTap = { point ->
                val next = when {
                    view.scale > view.fitWidth * 1.01f -> view.fitWidth
                    view.scale < view.fitWidth * .99f -> view.fitWidth
                    view.overview < view.fitWidth * .99f -> view.overview
                    else -> view.fitWidth * 2
                }
                view.move(point, Offset.Zero, next / view.scale)
            })
        }
        .pointerInput(view, busy) {
            if (busy) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val a = abs(down.position.y - view.handle(cropTop))
                val b = abs(down.position.y - view.handle(cropBottom))
                // When both handles are pinned to one edge, move the one nearest the visible rows.
                val upper = a < b || (a == b && view.handle(cropTop) > size.height / 2f)
                val handle = minOf(a,b) <= inset && abs(down.position.x - size.width / 2f) <= 56.dp.toPx()
                var pinch = false
                var dragging = false
                val initialTop = cropTop
                val initialBottom = cropBottom
                do {
                    val event = awaitPointerEvent()
                    if (!pinch && event.changes.count { it.pressed } > 1) {
                        pinch = true
                        if (handle && dragging) onCrop(initialTop, initialBottom)
                    }
                    val pos = event.changes.first().position
                    if (pinch || (pos - down.position).getDistance() > viewConfiguration.touchSlop) dragging = true
                    if (dragging && event.changes.any { it.pressed }) {
                        if (handle && !pinch) {
                            val initial = if (upper) initialTop else initialBottom
                            val fraction = view.dragHandle(initial, pos.y - down.position.y)
                            val gap = 1f / height
                            if (upper) onCrop(fraction.coerceIn(0f, (initialBottom - gap).coerceAtLeast(0f)), initialBottom)
                            else onCrop(initialTop, fraction.coerceIn((initialTop + gap).coerceAtMost(1f), 1f))
                        } else {
                            val focus = event.calculateCentroid(useCurrent = false)
                            if (focus != Offset.Unspecified) view.move(focus, event.calculatePan(), event.calculateZoom())
                        }
                        event.changes.forEach { it.consume() }
                    }
                } while (event.changes.any { it.pressed })
            }
        }
    ) {
        val x = view.origin.x
        val y = view.origin.y
        val right = x + width * view.scale
        val end = y + view.span
        val canvas = drawContext.canvas.nativeCanvas
        canvas.drawBitmap(overview, null, RectF(x, y, right, end), paint)
        detail?.let {
            canvas.drawBitmap(it.image, null, RectF(x, y + it.rows.top * view.scale, right,
                y + it.rows.bottom * view.scale), paint)
        }
        val shade = Color.Black.copy(alpha = .65f)
        val a = (y + top * view.span).coerceIn(0f, size.height)
        val b = (y + bottom * view.span).coerceIn(0f, size.height)
        drawRect(shade, size = Size(size.width, a))
        drawRect(shade, Offset(0f, b), Size(size.width, size.height - b))
        for (fraction in listOf(top, bottom)) {
            val line = view.handle(fraction)
            val pinned = abs(line - (y + fraction * view.span)) > 1f
            if (!pinned) drawLine(tint, Offset(x, line), Offset(right, line), 2.dp.toPx())
            val d = 25.dp.toPx()
            val start = Offset(center.x - d, line)
            val stop = Offset(center.x + d, line)
            drawLine(Color.Black.copy(alpha = .7f), start, stop, 13.dp.toPx(), StrokeCap.Round)
            drawLine(if (pinned) Color.White else tint, start, stop, 8.dp.toPx(), StrokeCap.Round)
        }
    }
}
