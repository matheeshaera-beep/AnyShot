package com.anyshot.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import com.anyshot.app.data.HudBackdropStyle
import com.anyshot.app.data.HudPosition
import com.anyshot.app.data.UserPreferences
import com.anyshot.app.service.HudLayoutParams
import com.anyshot.app.service.HudWindowRouteResolver
import com.anyshot.app.service.HudWindowVisuals
import com.anyshot.app.service.NativeHudLayout
import com.anyshot.app.service.PiiRedactionEngine
import com.anyshot.app.service.RedactionStyle
import com.anyshot.app.ui.components.FloatingBarSlot
import com.anyshot.app.ui.components.FloatingBarStyleSpec
import com.anyshot.app.ui.editor.EditorLayoutSpec
import com.anyshot.app.ui.screens.HudPreviewGestureMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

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
    fun hudScaleSetterIsDurableOnDiskImmediatelySoItSurvivesRestart() {
        val prefs = UserPreferences(context)
        prefs.setHudScale(1.32f)

        // Simulate the phone being shut down/restarted immediately after the
        // user sets a custom size: the value must already be on disk when the
        // setter returns, not only in an in-memory map that an async apply()
        // write would eventually flush (and may never flush before shutdown).
        val prefsFile = File(context.applicationContext.dataDir, "shared_prefs/anyshot_user_prefs.xml")
        assertTrue("Expected prefs file to exist at $prefsFile", prefsFile.isFile)
        val xml = prefsFile.readText()
        assertTrue(
            "Expected hud_scale=1.32 on disk immediately after setHudScale, got: $xml",
            xml.contains("hud_scale") && xml.contains("1.32")
        )

        // A fresh process after restart must load the custom size, not 1.0f.
        val afterRestart = UserPreferences(context).settings.value
        assertEquals(1.32f, afterRestart.hudScale, 0.001f)
    }

    @Test
    fun hudPlacementSettersSurviveFreshInstanceLikeARestart() {
        val prefs = UserPreferences(context)
        prefs.setHudScale(0.82f)
        prefs.setHudCustomPosition(0.25f, 0.14f)

        var reloaded = UserPreferences(context).settings.value
        assertEquals(0.82f, reloaded.hudScale, 0.001f)
        assertTrue(reloaded.hasCustomHudPosition)
        assertEquals(0.25f, reloaded.hudPosX, 0.001f)
        assertEquals(0.14f, reloaded.hudPosY, 0.001f)

        prefs.resetHudCustomPosition()
        prefs.setHudPosition(HudPosition.TOP_ISLAND)

        reloaded = UserPreferences(context).settings.value
        // Switching the preset must not lose the custom size.
        assertEquals(0.82f, reloaded.hudScale, 0.001f)
        assertEquals(HudPosition.TOP_ISLAND, reloaded.hudPosition)
        assertFalse(reloaded.hasCustomHudPosition)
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

    @Test
    fun dynamicRoutingUsesApplicationOverlayForNormalAppsAndA11yForSystemSurfaces() {
        assertEquals(
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            HudWindowRouteResolver.resolveOverlayType(
                canDrawOverlays = true,
                hasA11yService = true,
                isKeyguardLocked = false,
                foregroundPackage = "com.android.chrome",
                sdkInt = 36
            )
        )
        assertEquals(
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            HudWindowRouteResolver.resolveOverlayType(
                canDrawOverlays = true,
                hasA11yService = true,
                isKeyguardLocked = true,
                foregroundPackage = "com.android.chrome",
                sdkInt = 36
            )
        )
        assertEquals(
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            HudWindowRouteResolver.resolveOverlayType(
                canDrawOverlays = true,
                hasA11yService = true,
                isKeyguardLocked = false,
                foregroundPackage = "com.android.settings",
                sdkInt = 36
            )
        )
        assertEquals(
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            HudWindowRouteResolver.resolveOverlayType(
                canDrawOverlays = false,
                hasA11yService = true,
                isKeyguardLocked = false,
                foregroundPackage = "com.android.chrome",
                sdkInt = 36
            )
        )
        assertEquals(
            -1,
            HudWindowRouteResolver.resolveOverlayType(
                canDrawOverlays = false,
                hasA11yService = false,
                isKeyguardLocked = false,
                foregroundPackage = null,
                sdkInt = 36
            )
        )
    }

    @Test
    fun nativeHudLayoutMatchesRebaselinedNoSquishContractAndNonZeroVeils() {
        val narrow = HudLayoutParams(
            isVertical = false,
            scale = 1.35f,
            density = 2.625f,
            slot = FloatingBarSlot.MAIN,
            hasActionableUrl = false,
            screenW = 945, // 360dp portrait
            screenH = 2100,
            safeLeft = 0,
            safeTop = 90,
            safeRight = 945,
            safeBottom = 2040,
            preset = HudPosition.BOTTOM_DOCK,
            hasCustomPos = false,
            normX = 0.5f,
            normY = 0.88f
        )
        val layout = NativeHudLayout.computeLayout(narrow)
        assertEquals(8, layout.elements.size)
        assertTrue(layout.effectiveScale < 1.35f)
        val podW = layout.elements[1].right - layout.elements[1].left
        for (i in 2 until layout.elements.size) {
            assertEquals(podW, layout.elements[i].right - layout.elements[i].left, 0.05f)
        }

        // Every non-solid style must keep non-zero alpha (>= 0x28) for SurfaceFlinger blur bounds
        for (style in listOf(HudBackdropStyle.LIQUID_GLASS, HudBackdropStyle.FROSTED, HudBackdropStyle.TINTED)) {
            val spec = FloatingBarStyleSpec.resolve(style)
            for (dark in listOf(true, false)) {
                for (live in listOf(true, false)) {
                    val argb = HudWindowVisuals.resolveVeilArgb(spec, dark, live, 0xFF1A3A6E.toInt(), 0xFF141418.toInt())
                    val alpha = Color.alpha(argb)
                    assertTrue("Expected non-zero alpha for $style dark=$dark live=$live, got $alpha", alpha >= 0x28)
                }
            }
        }
    }

    @Test
    fun placementStudioPinchTransformClampsScaleAndNormalizedBounds() {
        val zoomedIn = HudPreviewGestureMath.applyTransform(
            scale = 1.0f,
            normX = 0.5f,
            normY = 0.5f,
            zoomFactor = 2.0f,
            panX = 50f,
            panY = -40f,
            availW = 200f,
            availH = 400f
        )
        assertEquals(UserPreferences.MAX_HUD_SCALE, zoomedIn.scale, 0.001f)
        assertTrue(zoomedIn.hitScaleBound)
        assertEquals(0.75f, zoomedIn.normX, 0.001f)
        assertEquals(0.40f, zoomedIn.normY, 0.001f)

        val zoomedOut = HudPreviewGestureMath.applyTransform(
            scale = 0.85f,
            normX = 0.1f,
            normY = 0.95f,
            zoomFactor = 0.4f,
            panX = -500f,
            panY = 500f,
            availW = 200f,
            availH = 400f
        )
        assertEquals(UserPreferences.MIN_HUD_SCALE, zoomedOut.scale, 0.001f)
        assertTrue(zoomedOut.hitScaleBound)
        assertEquals(0f, zoomedOut.normX, 0.001f)
        assertEquals(1f, zoomedOut.normY, 0.001f)
    }

    @Test
    fun landscapeEditorLayoutBreakpointAndPresetsStayValid() {
        assertTrue(EditorLayoutSpec.isLandscapeLayout(915f, 411f))
        assertTrue(EditorLayoutSpec.isLandscapeLayout(800f, 360f))
        assertFalse(EditorLayoutSpec.isLandscapeLayout(411f, 915f))
        assertFalse(EditorLayoutSpec.isLandscapeLayout(500f, 500f))

        EditorLayoutSpec.STROKE_PRESETS.forEach { (_, v) -> assertTrue(v in 2f..18f) }
        EditorLayoutSpec.SHAPE_STROKE_PRESETS.forEach { (_, v) -> assertTrue(v in 2f..14f) }
        EditorLayoutSpec.TEXT_SIZE_PRESETS.forEach { (_, v) -> assertTrue(v in 12f..32f) }
    }
}
