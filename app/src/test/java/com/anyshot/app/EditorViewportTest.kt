package com.anyshot.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.anyshot.app.ui.editor.EditorViewport
import org.junit.Assert.assertEquals
import org.junit.Test

class EditorViewportTest {
    private val stage = Size(1000f, 1600f)
    private val image = Size(600f, 1400f)
    private val markup = EditorViewport(stage, image, false)

    @Test fun drawingOutsideOriginalFrameMapsToZoomedImage() {
        val point = markup.imagePoint(Offset(20f, 100f), 2f, Offset.Zero)
        assertEquals(.1f, point.x, .0001f)
        assertEquals(.25f, point.y, .0001f)
    }

    @Test fun markupUsesFullStageWhileCropKeepsItsFrame() {
        val pan = Offset(999f, 999f)
        assertEquals(Offset(100f, 600f), markup.clamp(pan, 2f))
        assertEquals(Offset(300f, 700f), EditorViewport(stage, image, true).clamp(pan, 2f))
    }

    @Test fun pinchKeepsPointUnderFingers() {
        val focus = Offset(550f, 650f)
        val shift = markup.transform(Offset.Zero, 1f, 2f, focus, Offset.Zero)
        assertEquals(markup.imagePoint(focus, 1f, Offset.Zero), markup.imagePoint(focus, 2f, shift))
    }
}
