package com.anyshot.app.ui.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size

/** Both the fitted bitmap and the gesture surface are centered in the editing stage. */
internal class EditorViewport(val stage: Size, val image: Size, val cropping: Boolean) {
    val origin = Offset((stage.width - image.width) / 2, (stage.height - image.height) / 2)

    fun imagePoint(point: Offset, zoom: Float, pan: Offset): Offset {
        val local = (point - Offset(stage.width / 2, stage.height / 2) - pan) / zoom
        return Offset(local.x / image.width + .5f, local.y / image.height + .5f)
    }

    fun clamp(pan: Offset, zoom: Float): Offset {
        val bounds = if (cropping) image else stage
        val x = ((image.width * zoom - bounds.width) / 2).coerceAtLeast(0f)
        val y = ((image.height * zoom - bounds.height) / 2).coerceAtLeast(0f)
        return Offset(pan.x.coerceIn(-x, x), pan.y.coerceIn(-y, y))
    }

    fun transform(pan: Offset, zoom: Float, next: Float, focus: Offset, delta: Offset): Offset {
        val anchor = focus - Offset(stage.width / 2, stage.height / 2)
        return clamp(anchor + (pan - anchor) * (next / zoom) + delta, next)
    }
}
