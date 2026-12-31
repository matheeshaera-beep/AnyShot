package com.anyshot.app.service

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size

/** Coordinates are local to the pinned image, excluding the title and opacity bars. */
internal class PinnedImageViewport {
    var zoom = 1f
        private set
    var pan = Offset.Zero
        private set
    private var viewport = Size.Zero
    private var fitted = Size.Zero

    fun resize(area: Size, image: Size) {
        if (fitted.width > 0f) pan *= image.width / fitted.width
        viewport = area
        fitted = image
        constrain()
    }

    fun transform(previous: Offset, current: Offset, factor: Float) {
        val next = (zoom * factor).coerceIn(1f, 8f)
        val center = Offset(viewport.width / 2f, viewport.height / 2f)
        pan = current - center + (pan - (previous - center)) * (next / zoom)
        zoom = next
        constrain()
    }

    fun doubleTap(point: Offset) = transform(point, point, if (zoom > 1f) 1f / zoom else 2.4f)

    private fun constrain() {
        val x = ((fitted.width * zoom - viewport.width) / 2f).coerceAtLeast(0f)
        val y = ((fitted.height * zoom - viewport.height) / 2f).coerceAtLeast(0f)
        pan = if (zoom == 1f) Offset.Zero else Offset(pan.x.coerceIn(-x, x), pan.y.coerceIn(-y, y))
    }
}
