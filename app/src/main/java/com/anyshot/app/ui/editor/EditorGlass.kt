package com.anyshot.app.ui.editor

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntSize
import com.anyshot.app.ui.components.LocalLiquidGlassBackdrop

/** Record the transformed image and annotations before drawing the crop guides or controls. */
@Composable
internal fun Modifier.editorBackdrop(cropping: Boolean): Modifier {
    val backdrop = LocalLiquidGlassBackdrop.current ?: return this
    val floor = MaterialTheme.colorScheme.surfaceContainer
    var origin by remember { mutableStateOf(Offset.Zero) }
    var bounds by remember { mutableStateOf(IntSize.Zero) }
    return onGloballyPositioned {
        origin = it.positionInRoot()
        bounds = it.findRootCoordinates().size
    }.drawWithContent {
        if (bounds.width == 0 || bounds.height == 0) {
            drawContent()
            return@drawWithContent
        }
        // Use root coordinates so the image can extend beneath either pair of toolbars.
        backdrop.layer.record(size = bounds) {
            drawRect(floor)
            translate(origin.x, origin.y) { this@drawWithContent.drawContent() }
        }
        backdrop.hasRecorded = true
        translate(-origin.x, -origin.y) { drawLayer(backdrop.layer) }
        if (cropping) {
            // Match the crop mask inside the frame while leaving the sampled image clean.
            clipRect(clipOp = ClipOp.Difference) {
                drawRect(Color.Black.copy(alpha = .48f), topLeft = -origin,
                    size = androidx.compose.ui.geometry.Size(bounds.width.toFloat(), bounds.height.toFloat()))
            }
        }
    }
}
