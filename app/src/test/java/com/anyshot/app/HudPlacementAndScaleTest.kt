package com.anyshot.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import androidx.test.core.app.ApplicationProvider
import com.anyshot.app.data.HudPosition
import com.anyshot.app.data.UserPreferences
import com.anyshot.app.service.PiiRedactionEngine
import com.anyshot.app.service.RedactionStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HudPlacementAndScaleTest {

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("anyshot_user_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun saveHudPlacementAtomicallyPersistsScalePositionAndCustomCoords() {
        val prefs = UserPreferences(context)
        prefs.saveHudPlacement(HudPosition.TOP_ISLAND, 1.32f, 0.25f, 0.14f)

        val current = prefs.settings.value
        assertEquals(HudPosition.TOP_ISLAND, current.hudPosition)
        assertEquals(1.32f, current.hudScale, 0.001f)
        assertTrue(current.hasCustomHudPosition)
        assertEquals(0.25f, current.hudPosX, 0.001f)
        assertEquals(0.14f, current.hudPosY, 0.001f)

        // Survives fresh UserPreferences instance
        val reloaded = UserPreferences(context).settings.value
        assertEquals(HudPosition.TOP_ISLAND, reloaded.hudPosition)
        assertEquals(1.32f, reloaded.hudScale, 0.001f)
        assertEquals(0.25f, reloaded.hudPosX, 0.001f)
        assertEquals(0.14f, reloaded.hudPosY, 0.001f)

        // Clamps out-of-range scales to 0.75f..1.35f and clears custom placement when null
        prefs.saveHudPlacement(HudPosition.RIGHT_VERTICAL, 2.5f, null, null)
        assertEquals(UserPreferences.MAX_HUD_SCALE, prefs.settings.value.hudScale, 0.001f)
        assertFalse(prefs.settings.value.hasCustomHudPosition)

        prefs.saveHudPlacement(HudPosition.BOTTOM_DOCK, 0.1f, 0.5f, 0.8f)
        assertEquals(UserPreferences.MIN_HUD_SCALE, prefs.settings.value.hudScale, 0.001f)
    }

    @Test
    fun applyPermanentRedactionHandlesRgb565AndDegenerateRectsSafely() {
        val src = Bitmap.createBitmap(32, 32, Bitmap.Config.RGB_565)
        src.eraseColor(Color.WHITE)

        val redacted = PiiRedactionEngine.applyPermanentRedaction(
            source = src,
            regions = listOf(
                Rect(-10, -10, 6, 6),   // partially out-of-bounds
                Rect(28, 28, 12, 12),   // inverted degenerate
                Rect(8, 8, 20, 20)      // valid interior box
            ),
            style = RedactionStyle.BLACKOUT
        )

        assertEquals(Bitmap.Config.ARGB_8888, redacted.config)
        assertEquals(32, redacted.width)
        assertEquals(32, redacted.height)
        assertEquals(Color.BLACK, redacted.getPixel(14, 14))
        assertEquals(Color.WHITE, redacted.getPixel(30, 30))
        redacted.recycle()
        src.recycle()
    }
}
