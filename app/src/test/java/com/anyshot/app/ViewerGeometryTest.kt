package com.anyshot.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import com.anyshot.app.ui.screens.ViewerGeometry
import org.junit.Assert.*
import org.junit.Test

class ViewerGeometryTest {
    private val geometry = ViewerGeometry(IntSize(1000, 2000), IntSize(1000, 2000), 100f, 300f)

    @Test fun doubleTapAnchorsImageAndResets() {
        assertEquals(0.8f, geometry.fit, 0.001f)
        val tap = Offset(650f, 1050f)
        val zoomed = geometry.transform(Offset.Zero, 1f, 2f, tap, Offset.Zero)
        assertEquals(Offset(-150f, -150f), zoomed)
        assertEquals(Offset.Zero, geometry.transform(zoomed, 2f, 1f, tap, Offset.Zero))
    }

    @Test fun panStopsAtEdgesAndCanLiftBottomAboveControls() {
        assertEquals(Offset(300f, -800f), geometry.clamp(Offset(5000f, -5000f), 2f))
        assertEquals(Offset.Zero, geometry.clamp(Offset(200f, 100f), 1f))
    }

    @Test fun wideScreenshotsKeepFullWidthAndEqualVerticalGaps() {
        val wide = ViewerGeometry(IntSize(1000, 2000), IntSize(1000, 500), 100f, 300f)
        assertEquals(1f, wide.fit, 0f)
        assertEquals(-100f, wide.centerY, 0f)
    }

    @Test fun fullscreenUsesEntireFrameEvenOnShortScreens() {
        fun at(progress: Float) = ViewerGeometry(IntSize(2000, 1000), IntSize(2000, 1000), 200f, 300f, progress)
        assertEquals(.5f, at(1f).fit, .001f)
        assertEquals(.75f, at(.5f).fit, .001f)
        assertEquals(1f, at(0f).fit, .001f)
        assertEquals(0f, at(0f).centerY, .001f)
    }
}
