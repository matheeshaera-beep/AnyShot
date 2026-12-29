package com.anyshot.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import com.anyshot.app.ui.CaptureViewport
import org.junit.Assert.assertEquals
import org.junit.Test

class CaptureViewportTest {
    private val view = CaptureViewport(IntSize(1000, 1800), 1000, 100000, 60f)

    @Test fun opensAtWidthAndKeepsHandlesOnScreen() {
        assertEquals(1f, view.scale, .001f)
        assertEquals(60f, view.handle(0f), .001f)
        assertEquals(1740f, view.handle(1f), .001f)
        view.move(Offset.Zero, Offset(0f, -200000f), 1f)
        assertEquals(1f, view.row(1740f), .00001f)
    }

    @Test fun zoomKeepsSelectedRowUnderFingers() {
        val focus = Offset(400f, 900f)
        view.move(focus, Offset(0f, -60000f), 1f)
        val row = view.row(focus.y)
        view.move(focus, Offset.Zero, 3f)
        assertEquals(row, view.row(focus.y), .00001f)
        view.move(focus, Offset.Zero, .001f)
        assertEquals(view.overview, view.scale, .00001f)
        assertEquals(0f, view.row(60f), .00001f)
        assertEquals(1f, view.row(1740f), .00001f)
    }
}
