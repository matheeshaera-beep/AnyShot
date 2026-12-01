package com.anyshot.app.ui.components

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * Apple-inspired Liquid Glass GPU AGSL RuntimeShader (Android 13+ / API 33+).
 * Combines curved Fresnel rim specular reflection, subtle chromatic edge refraction,
 * and hardware RenderEffect backdrop blur at 90Hz/120Hz with zero CPU overhead.
 */
object LiquidGlass {

    private const val LIQUID_GLASS_AGSL = """
        uniform shader content;
        uniform float2 resolution;
        uniform float cornerRadius;
        uniform float refractionStrength;
        uniform float specularIntensity;

        float roundedBoxSdf(float2 p, float2 b, float r) {
            float2 q = abs(p) - b + float2(r);
            return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
        }

        half4 main(float2 fragCoord) {
            float2 halfSize = max(resolution * 0.5, float2(1.0));
            float2 p = fragCoord - halfSize;
            float r = min(cornerRadius, min(halfSize.x, halfSize.y));
            float sdf = roundedBoxSdf(p, halfSize, r);

            // Distance inward from glass rim (0 at edge, 1 inside)
            float edgeBand = clamp(-sdf / max(r * 0.65, 14.0), 0.0, 1.0);
            float rimFactor = pow(1.0 - edgeBand, 2.2);

            // Subtle lens-edge chromatic refraction (R/G/B slightly offset along normal)
            float2 dir = normalize(p + float2(0.0001));
            float shift = rimFactor * refractionStrength * 6.0;
            half4 colR = content.eval(fragCoord - dir * shift * 1.15);
            half4 colG = content.eval(fragCoord - dir * shift * 0.70);
            half4 colB = content.eval(fragCoord - dir * shift * 0.25);
            half4 base = half4(colR.r, colG.g, colB.b, colG.a);

            // Directional top-left to bottom-right Liquid Glass specular rim sheen
            float lightAngle = clamp((-dir.y * 0.75 - dir.x * 0.45) * 0.5 + 0.5, 0.0, 1.0);
            float specular = rimFactor * (0.35 + 0.65 * lightAngle) * specularIntensity;
            float innerLift = (1.0 - edgeBand) * 0.06 * specularIntensity;

            return half4(
                clamp(base.rgb + half3(specular + innerLift), half3(0.0), half3(1.0)),
                base.a
            );
        }
    """

    /**
     * Applies true GPU Liquid Glass refraction + blur RenderEffect to an Android View (API 33+).
     */
    fun applyToView(
        view: View,
        blurRadiusPx: Float,
        cornerRadiusPx: Float,
        liquidMode: Boolean
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val safeBlur = blurRadiusPx.coerceIn(0f, 80f)
        val blurEffect = if (safeBlur > 0.5f) {
            RenderEffect.createBlurEffect(safeBlur, safeBlur, Shader.TileMode.CLAMP)
        } else {
            null
        }

        if (liquidMode && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && view.width > 0 && view.height > 0) {
            runCatching {
                val shader = RuntimeShader(LIQUID_GLASS_AGSL).apply {
                    setFloatUniform("resolution", view.width.toFloat(), view.height.toFloat())
                    setFloatUniform("cornerRadius", cornerRadiusPx)
                    setFloatUniform("refractionStrength", 0.85f)
                    setFloatUniform("specularIntensity", 0.34f)
                }
                val glassEffect = RenderEffect.createRuntimeShaderEffect(shader, "content")
                val combined = if (blurEffect != null) {
                    RenderEffect.createChainEffect(glassEffect, blurEffect)
                } else {
                    glassEffect
                }
                view.setRenderEffect(combined)
                return
            }
        }
        view.setRenderEffect(blurEffect)
    }

    /**
     * Compose modifier adding Apple Liquid Glass specular gradient fill & luminous rim border.
     */
    fun Modifier.liquidGlassSurface(
        enabled: Boolean,
        shape: Shape,
        darkTheme: Boolean,
        fallbackColor: Color,
        fallbackBorder: Color
    ): Modifier {
        if (!enabled) {
            return this
                .background(fallbackColor, shape)
                .border(1.dp, fallbackBorder, shape)
        }
        val fillBrush = if (darkTheme) {
            Brush.verticalGradient(
                listOf(
                    Color(0x44FFFFFF),
                    Color(0x1AC4DCFF),
                    Color(0x2C0C1424)
                )
            )
        } else {
            Brush.verticalGradient(
                listOf(
                    Color(0xDDFFFFFF),
                    Color(0x88E2EEFF),
                    Color(0xBCFFFFFF)
                )
            )
        }
        val rimBrush = if (darkTheme) {
            Brush.linearGradient(
                listOf(
                    Color(0x90FFFFFF),
                    Color(0x26FFFFFF),
                    Color(0x667CACF8)
                )
            )
        } else {
            Brush.linearGradient(
                listOf(
                    Color(0xF5FFFFFF),
                    Color(0x52FFFFFF),
                    Color(0x721B6EF3)
                )
            )
        }
        return this
            .background(fillBrush, shape)
            .border(1.1.dp, rimBrush, shape)
    }
}
