package com.anyshot.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.anyshot.app.service.PinnedImageViewport
import org.junit.Assert.assertEquals
import org.junit.Test

class PinnedImageViewportTest {
    private val view = PinnedImageViewport().apply { resize(Size(400f, 600f), Size(400f, 600f)) }

    @Test fun pinchTracksOffCenterFocusAndMovingFingers() {
        view.transform(Offset(100f, 200f), Offset(120f, 230f), 2f)
        assertEquals(Offset(120f, 130f), view.pan)
        view.transform(Offset(120f, 230f), Offset(100f, 200f), .5f)
        assertEquals(1f, view.zoom)
        assertEquals(Offset.Zero, view.pan)
    }

    @Test fun slightPinchesAccumulateAndDoubleTapResets() {
        val focus = Offset(300f, 380f)
        repeat(20) { view.transform(focus, focus, 1.01f) }
        assertEquals(1.22019f, view.zoom, .0001f)
        view.doubleTap(focus)
        assertEquals(1f, view.zoom)
        assertEquals(Offset.Zero, view.pan)
    }

    @Test fun doubleTapAndResizePreserveTheTarget() {
        view.doubleTap(Offset(100f, 200f))
        assertEquals(140f, view.pan.x, .001f)
        view.resize(Size(200f, 300f), Size(200f, 300f))
        assertEquals(70f, view.pan.y, .001f)
    }

    @Test fun letterboxedAxisStaysCenteredAndPanStopsAtTheEdges() {
        view.resize(Size(400f, 600f), Size(100f, 600f))
        view.transform(Offset.Zero, Offset(50f, 900f), 2f)
        assertEquals(Offset(0f, 300f), view.pan)
        view.transform(Offset.Zero, Offset.Zero, .1f)
        assertEquals(Offset.Zero, view.pan)
    }
}
