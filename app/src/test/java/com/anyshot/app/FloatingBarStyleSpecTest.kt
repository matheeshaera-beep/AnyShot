package com.anyshot.app

import com.anyshot.app.data.HudBackdropStyle
import com.anyshot.app.ui.components.FloatingBarStyleSpec
import com.anyshot.app.ui.components.LiquidGlass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingBarStyleSpecTest {

    @Test
    fun allFourSurfaceStylesAreOpticallyDistinct() {
        val solid = FloatingBarStyleSpec.resolve(HudBackdropStyle.SOLID)
        val frosted = FloatingBarStyleSpec.resolve(HudBackdropStyle.FROSTED)
        val tinted = FloatingBarStyleSpec.resolve(HudBackdropStyle.TINTED)
        val liquid = FloatingBarStyleSpec.resolve(HudBackdropStyle.LIQUID_GLASS)

        // Blur hierarchy: Solid (0) < Liquid Glass (crystal-clear) < Color Frosted < Heavy Matte Frosted
        assertEquals(0f, solid.blurRadiusDp, 0.001f)
        assertTrue(liquid.blurRadiusDp in 8f..14f)
        assertTrue(tinted.blurRadiusDp > liquid.blurRadiusDp)
        assertTrue(frosted.blurRadiusDp > tinted.blurRadiusDp)

        // Only Liquid Glass uses AGSL bezel refraction + chromatic dispersion + dual-arc Fresnel rim
        assertTrue(liquid.useRefractionShader)
        assertTrue(liquid.chromaticDispersionPx > 0f)
        assertTrue(liquid.useDualArcFresnelRim)
        assertTrue(liquid.vibrancySaturation >= 1.25f)

        assertFalse(solid.useRefractionShader)
        assertFalse(frosted.useRefractionShader)
        assertFalse(tinted.useRefractionShader)
        assertFalse(frosted.useDualArcFresnelRim)

        // Monolithic surface enforcement: zero opaque sub-panels and zero interior shadow bleed on glass modes
        assertFalse(solid.useMonolithicTransparentPods)
        assertTrue(solid.shadowElevationDp > 0f)
        listOf(frosted, tinted, liquid).forEach { glass ->
            assertTrue(glass.useMonolithicTransparentPods)
            assertEquals(0f, glass.shadowElevationDp, 0.001f)
        }

        // Liquid Glass interior tint must stay crystal-clear (< 0.25), far lighter than Frosted (> 0.60)
        assertTrue(liquid.fillAlphaLight < 0.25f)
        assertTrue(liquid.fillAlphaDark < 0.25f)
        assertTrue(frosted.fillAlphaLight > 0.60f)
        assertTrue(frosted.fillAlphaDark > 0.60f)
    }

    @Test
    fun effectiveBlurScalesAndClampsCleanly() {
        val solid = FloatingBarStyleSpec.resolve(HudBackdropStyle.SOLID)
        val frosted = FloatingBarStyleSpec.resolve(HudBackdropStyle.FROSTED)

        assertEquals(0f, solid.effectiveBlurDp(1f), 0.001f)
        assertEquals(0f, frosted.effectiveBlurDp(0f), 0.001f)
        assertEquals(frosted.blurRadiusDp * 0.5f, frosted.effectiveBlurDp(0.5f), 0.001f)
        assertEquals(frosted.blurRadiusDp, frosted.effectiveBlurDp(1.5f), 0.001f)
    }

    @Test
    fun agslShaderContainsRequiredOpticalAndSafetyGuards() {
        val shader = LiquidGlass.LIQUID_GLASS_AGSL
        assertTrue(shader.contains("half4 main(float2 fragCoord)"))
        assertTrue(shader.contains("sdRoundedBox"))
        assertTrue(shader.contains("calcNormal"))
        assertTrue(shader.contains("chromaticDispersion"))
        assertTrue(shader.contains("touchPos"))
        assertTrue(shader.contains("clamp("))
    }

    @Test
    fun crossWindowBlurTokensAreCalibratedWithoutAlteringComposeTokens() {
        val solid = FloatingBarStyleSpec.resolve(HudBackdropStyle.SOLID)
        val liquid = FloatingBarStyleSpec.resolve(HudBackdropStyle.LIQUID_GLASS)
        val tinted = FloatingBarStyleSpec.resolve(HudBackdropStyle.TINTED)
        val frosted = FloatingBarStyleSpec.resolve(HudBackdropStyle.FROSTED)

        assertEquals(0f, solid.windowBlurRadiusDp, 0.001f)
        assertEquals(18f, liquid.windowBlurRadiusDp, 0.001f)
        assertEquals(26f, tinted.windowBlurRadiusDp, 0.001f)
        assertEquals(32f, frosted.windowBlurRadiusDp, 0.001f)

        listOf(liquid, tinted, frosted).forEach { glass ->
            assertTrue("Live veil alpha must stay non-zero for SurfaceFlinger blur bounds", glass.windowLiveVeilAlphaLight >= 0.16f)
            assertTrue("Live veil alpha must stay non-zero for SurfaceFlinger blur bounds", glass.windowLiveVeilAlphaDark >= 0.16f)
            assertTrue(glass.windowFallbackVeilAlphaLight > glass.windowLiveVeilAlphaLight)
            assertTrue(glass.windowFallbackVeilAlphaDark > glass.windowLiveVeilAlphaDark)
        }
    }
}
