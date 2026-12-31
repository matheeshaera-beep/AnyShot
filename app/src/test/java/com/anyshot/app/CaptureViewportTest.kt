package com.anyshot.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import com.anyshot.app.ui.CaptureViewport
import org.junit.Assert.assertEquals
import org.junit.Test

class CaptureViewportTest {
    private val view = CaptureViewport(IntSize(1000, 1800), 1000, 100000, 60f)

    @Test fun opensWithEveryRowVisibleAndCentered() {
        assertEquals(.0168f, view.scale, .00001f)
        assertEquals(491.6f, view.origin.x, .001f)
        assertEquals(60f, view.origin.y, .001f)
        assertEquals(1680f, view.span, .001f)
        assertEquals(60f, view.handle(0f), .001f)
        assertEquals(1740f, view.handle(1f), .001f)
        view.move(Offset.Zero, Offset(0f, -200000f), 1f)
        assertEquals(1f, view.row(1740f), .00001f)
    }

    @Test fun zoomKeepsSelectedRowUnderFingers() {
        val focus = Offset(400f, 900f)
        view.move(focus, Offset(0f, -10000f), view.fitWidth / view.scale)
        val row = view.row(focus.y)
        view.move(focus, Offset.Zero, 3f)
        assertEquals(row, view.row(focus.y), .00001f)
        view.move(focus, Offset.Zero, .001f)
        assertEquals(view.overview, view.scale, .00001f)
        assertEquals(0f, view.row(60f), .00001f)
        assertEquals(1f, view.row(1740f), .00001f)
    }

    @Test fun handleDragUsesTravelInsteadOfJumpingToTouchPosition() {
        assertEquals(.25f, view.dragHandle(.25f, 0f), .00001f)
        assertEquals(.30f, view.dragHandle(.25f, 84f), .00001f)
        assertEquals(.70f, view.dragHandle(.75f, -84f), .00001f)
    }

    @Test fun pinnedHandleCanCropAtVisibleRowsAfterZoom() {
        view.move(Offset(500f, 900f), Offset.Zero, view.fitWidth / view.scale)
        assertEquals(view.row(160f), view.dragHandle(0f, 100f), .00001f)
        assertEquals(view.row(1640f), view.dragHandle(1f, -100f), .00001f)
    }
}
