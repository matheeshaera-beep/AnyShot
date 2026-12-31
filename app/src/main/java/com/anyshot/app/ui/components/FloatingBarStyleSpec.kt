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
    val shadowElevationDp: Float,
    // Calibrated SurfaceFlinger cross-window blur tokens for NativeHudWindow (API 31+)
    val windowBlurRadiusDp: Float,
    val windowLiveVeilAlphaLight: Float,
    val windowLiveVeilAlphaDark: Float,
    val windowFallbackVeilAlphaLight: Float,
    val windowFallbackVeilAlphaDark: Float
) {
    fun effectiveBlurDp(blurStrength: Float): Float {
        if (blurRadiusDp <= 0f) return 0f
        return blurRadiusDp * blurStrength.coerceIn(0f, 1f)
    }

    fun withWindowStrength(strength: Float): FloatingBarStyleSpec =
        if (style == HudBackdropStyle.LIQUID_GLASS) {
            copy(windowBlurRadiusDp = windowBlurRadiusDp * strength.coerceIn(0f, 1f))
        } else this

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
                shadowElevationDp = 8f,
                windowBlurRadiusDp = 0f,
                windowLiveVeilAlphaLight = 1.0f,
                windowLiveVeilAlphaDark = 1.0f,
                windowFallbackVeilAlphaLight = 1.0f,
                windowFallbackVeilAlphaDark = 1.0f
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
                shadowElevationDp = 0f,
                windowBlurRadiusDp = 32f,
                windowLiveVeilAlphaLight = 0.55f,
                windowLiveVeilAlphaDark = 0.56f,
                windowFallbackVeilAlphaLight = 0.88f,
                windowFallbackVeilAlphaDark = 0.86f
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
                shadowElevationDp = 0f,
                windowBlurRadiusDp = 26f,
                windowLiveVeilAlphaLight = 0.48f,
                windowLiveVeilAlphaDark = 0.48f,
                windowFallbackVeilAlphaLight = 0.86f,
                windowFallbackVeilAlphaDark = 0.86f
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
                shadowElevationDp = 0f,
                windowBlurRadiusDp = 12f,
                windowLiveVeilAlphaLight = 0.38f,
                windowLiveVeilAlphaDark = 0.40f,
                windowFallbackVeilAlphaLight = 0.87f,
                windowFallbackVeilAlphaDark = 0.80f
            )
        }
    }
}

// Shared ARGB values keep the Compose preview and native window in sync.
internal enum class GlassPod(private val dark: Int, private val light: Int) {
    Neutral(0x62141923, 0x72FFFFFF),
    Keep(0xA6184696.toInt(), 0xABD0E4FF.toInt()),
    Timer(0xB0583905.toInt(), 0xBEFFF0CC.toInt()),
    Delete(0xB078171F.toInt(), 0xBEFFE0DE.toInt());

    fun argb(isDark: Boolean) = if (isDark) dark else light
}
