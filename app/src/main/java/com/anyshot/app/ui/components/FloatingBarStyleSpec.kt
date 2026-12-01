package com.anyshot.app.ui.components

import androidx.compose.runtime.Immutable
import com.anyshot.app.data.HudBackdropStyle

/**
 * Single source of truth for the 4 distinct AnyShot floating bar surface styles.
 * Shared by both the native WindowManager HUD (OverlayManager) and the Compose
 * live preview (HudPositionPreviewScreen) so preview and live overlay match 1:1.
 */
@Immutable
data class FloatingBarStyleSpec(
    val style: HudBackdropStyle,
    val blurRadiusDp: Float,
    val vibrancySaturation: Float,
    val useRefractionShader: Boolean,
    val refractionStrength: Float,
    val chromaticDispersionPx: Float,
    val bezelWidthDp: Float,
    val fillAlphaLight: Float,
    val fillAlphaDark: Float,
    val borderWidthDp: Float,
    val useDualArcFresnelRim: Boolean,
    val useMonolithicTransparentPods: Boolean,
    val podTintAlpha: Float,
    val shadowElevationDp: Float
) {
    fun effectiveBlurDp(blurStrength: Float): Float {
        if (blurRadiusDp <= 0f) return 0f
        return blurRadiusDp * blurStrength.coerceIn(0f, 1f)
    }

    companion object {
        fun resolve(style: HudBackdropStyle): FloatingBarStyleSpec = when (style) {
            HudBackdropStyle.SOLID -> FloatingBarStyleSpec(
                style = HudBackdropStyle.SOLID,
                blurRadiusDp = 0f,
                vibrancySaturation = 1.0f,
                useRefractionShader = false,
                refractionStrength = 0f,
                chromaticDispersionPx = 0f,
                bezelWidthDp = 0f,
                fillAlphaLight = 1.0f,
                fillAlphaDark = 1.0f,
                borderWidthDp = 1.0f,
                useDualArcFresnelRim = false,
                useMonolithicTransparentPods = false,
                podTintAlpha = 1.0f,
                shadowElevationDp = 8f
            )
            HudBackdropStyle.FROSTED -> FloatingBarStyleSpec(
                style = HudBackdropStyle.FROSTED,
                blurRadiusDp = 28f,
                vibrancySaturation = 1.05f,
                useRefractionShader = false,
                refractionStrength = 0f,
                chromaticDispersionPx = 0f,
                bezelWidthDp = 0f,
                fillAlphaLight = 0.68f,
                fillAlphaDark = 0.70f,
                borderWidthDp = 1.0f,
                useDualArcFresnelRim = false,
                useMonolithicTransparentPods = true,
                podTintAlpha = 0.14f,
                shadowElevationDp = 0f
            )
            HudBackdropStyle.TINTED -> FloatingBarStyleSpec(
                style = HudBackdropStyle.TINTED,
                blurRadiusDp = 24f,
                vibrancySaturation = 1.18f,
                useRefractionShader = false,
                refractionStrength = 0f,
                chromaticDispersionPx = 0f,
                bezelWidthDp = 0f,
                fillAlphaLight = 0.56f,
                fillAlphaDark = 0.58f,
                borderWidthDp = 1.2f,
                useDualArcFresnelRim = false,
                useMonolithicTransparentPods = true,
                podTintAlpha = 0.16f,
                shadowElevationDp = 0f
            )
            HudBackdropStyle.LIQUID_GLASS -> FloatingBarStyleSpec(
                style = HudBackdropStyle.LIQUID_GLASS,
                blurRadiusDp = 11f,
                vibrancySaturation = 1.32f,
                useRefractionShader = true,
                refractionStrength = 1.0f,
                chromaticDispersionPx = 1.35f,
                bezelWidthDp = 13f,
                fillAlphaLight = 0.18f,
                fillAlphaDark = 0.22f,
                borderWidthDp = 1.1f,
                useDualArcFresnelRim = true,
                useMonolithicTransparentPods = true,
                podTintAlpha = 0.10f,
                shadowElevationDp = 0f
            )
        }
    }
}
