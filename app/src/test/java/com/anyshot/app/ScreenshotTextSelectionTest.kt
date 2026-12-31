package com.anyshot.app

import androidx.compose.ui.geometry.Offset
import com.anyshot.app.service.SelectableOcrWord
import com.anyshot.app.ui.screens.ImageViewportTransform
import com.anyshot.app.ui.screens.extractSelectedText
import com.anyshot.app.ui.screens.findNearestWordForHandle
import com.anyshot.app.ui.screens.findWordAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenshotTextSelectionTest {

    private fun word(
        index: Int,
        text: String,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        line: Int = 0,
        block: Int = 0
    ) = SelectableOcrWord(index, text, left, top, right, bottom, line, block)

    @Test
    fun transformRoundTripsScreenAndBitmapCoordinates() {
        val tf = ImageViewportTransform(
            imgLeft = 100f,
            imgTop = 200f,
            renderedWidth = 500f,
            renderedHeight = 1000f,
            bitmapWidth = 1000,
            bitmapHeight = 2000
        )
        val bmpPt = tf.screenToBitmap(Offset(350f, 700f))
        assertEquals(500f, bmpPt.x, 0.01f)
        assertEquals(1000f, bmpPt.y, 0.01f)

        val screenRect = tf.wordRectToScreen(word(0, "Test", 200, 400, 600, 500))
        assertEquals(200f, screenRect.left, 0.01f)
        assertEquals(400f, screenRect.top, 0.01f)
        assertEquals(400f, screenRect.right, 0.01f)
        assertEquals(450f, screenRect.bottom, 0.01f)
    }

    @Test
    fun findWordAtHitsExactAndWithinSlopAndMissesFarAway() {
        val words = listOf(
            word(0, "Hello", 100, 100, 200, 140, line = 0),
            word(1, "World", 220, 100, 320, 140, line = 0)
        )
        assertEquals(0, findWordAt(words, Offset(150f, 120f), hitSlopBitmapPx = 20f))
        assertEquals(1, findWordAt(words, Offset(335f, 120f), hitSlopBitmapPx = 20f))
        assertNull(findWordAt(words, Offset(500f, 500f), hitSlopBitmapPx = 20f))
    }

    @Test
    fun findNearestWordForHandlePrefersSameLine() {
        val words = listOf(
            word(0, "First", 100, 100, 200, 140, line = 0),
            word(1, "Line", 220, 100, 320, 140, line = 0),
            word(2, "Second", 100, 180, 220, 220, line = 1)
        )
        // Horizontally far right on line 0 should stay on line 0 ("Line") rather than jumping to line 1
        assertEquals(1, findNearestWordForHandle(words, Offset(380f, 120f)))
        // Vertically on line 1 should pick "Second"
        assertEquals(2, findNearestWordForHandle(words, Offset(150f, 200f)))
    }

    @Test
    fun extractSelectedTextFormatsSpacesNewlinesAndReversedRange() {
        val words = listOf(
            word(0, "Hello", 0, 0, 50, 20, line = 0, block = 0),
            word(1, "world", 60, 0, 110, 20, line = 0, block = 0),
            word(2, "next", 0, 30, 50, 50, line = 1, block = 0),
            word(3, "paragraph", 0, 90, 90, 110, line = 2, block = 1)
        )
        assertEquals("Hello world\nnext\n\nparagraph", extractSelectedText(words, 0, 3))
        assertEquals("world\nnext", extractSelectedText(words, 2, 1))
    }
}
