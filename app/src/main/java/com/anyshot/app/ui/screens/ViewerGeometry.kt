package com.anyshot.app.ui.screens

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize

/** Transform the image inside a fixed, full-screen pager. Offsets are in screen pixels. */
internal class ViewerGeometry(
    private val screen: IntSize,
    private val frame: IntSize,
    private val top: Float,
    private val bottom: Float
) {
    val fit = (1f - (top + bottom) / screen.height.coerceAtLeast(1)).coerceIn(0.6f, 1f)
    val centerY = (top - bottom) / 2f

    fun clamp(offset: Offset, scale: Float): Offset {
        if (scale <= 1f) return Offset.Zero
        val x = ((frame.width * fit * scale - screen.width) / 2f).coerceAtLeast(0f)
        // Allow the last line to be raised above the tools, or drawn behind them.
        val y = ((frame.height * fit * scale - (screen.height - top - bottom)) / 2f).coerceAtLeast(0f)
        return Offset(offset.x.coerceIn(-x, x), offset.y.coerceIn(-y, y))
    }

    fun transform(offset: Offset, scale: Float, next: Float, focus: Offset, pan: Offset): Offset {
        val anchor = focus - Offset(screen.width / 2f, screen.height / 2f + centerY)
        return clamp(anchor + (clamp(offset, scale) - anchor) * (next / scale) + pan, next)
    }
}
