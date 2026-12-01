package com.anyshot.app.ui.components

import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.view.View
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.anyshot.app.data.HudBackdropStyle
import kotlin.math.max
import kotlin.math.min

/**
 * Shared backdrop capture holder for Compose sibling-layer Liquid Glass rendering.
 * The scrollable background records into [layer]; floating chrome reads [layer] without
 * ever capturing itself (zero feedback loops, zero foreground blurring).
 */
class LiquidGlassBackdropState(
    val layer: GraphicsLayer
) {
    var hostOffsetInRoot by mutableStateOf(Offset.Zero)
}

val LocalLiquidGlassBackdrop = compositionLocalOf<LiquidGlassBackdropState?> { null }

/**
 * Wraps a screen's scrollable content (captured into an offscreen GraphicsLayer) as a
 * sibling beneath [floatingOverlay], enabling real-time 60/120Hz backdrop refraction in Compose.
 */
@Composable
fun LiquidGlassBackdropHost(
    modifier: Modifier = Modifier,
    captureEnabled: Boolean = true,
    backdropFloorColor: Color = androidx.compose.material3.MaterialTheme.colorScheme.background,
    backdropContent: @Composable BoxScope.() -> Unit,
    floatingOverlay: @Composable BoxScope.() -> Unit
) {
    val graphicsLayer = rememberGraphicsLayer()
    val state = remember(graphicsLayer) { LiquidGlassBackdropState(graphicsLayer) }

    CompositionLocalProvider(LocalLiquidGlassBackdrop provides if (captureEnabled) state else null) {
        Box(
            modifier = modifier.onGloballyPositioned { coords ->
                state.hostOffsetInRoot = coords.positionInRoot()
            }
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .drawWithContent {
                        if (captureEnabled && size.width > 1f && size.height > 1f) {
                            graphicsLayer.record {
                                // Guaranteed opaque theme surface floor: eliminates alpha==0 black voids
                                // on short screens (Rules, Settings) in Light Mode!
                                drawRect(color = backdropFloorColor)
                                this@drawWithContent.drawContent()
                            }
                            drawLayer(graphicsLayer)
                        } else {
                            drawContent()
                        }
                    },
                content = backdropContent
            )
            floatingOverlay()
        }
    }
}

/**
 * Physically grounded Apple iOS 26 / visionOS Liquid Glass optical engine.
 * - API 33+: AGSL RuntimeShader with exact sdRoundedBox SDF, curved bezel lens refraction,
 *   bezel-only chromatic dispersion, vibrancy saturation boost, dual-arc directional Fresnel
 *   specular rim, inner top bloom, bottom depth bevel, and touch-reactive specular sheen.
 * - API 31-32: Native RenderEffect blur + vibrancy ColorMatrix + dual-arc Fresnel rim.
 * - API < 31: Crisp optical tint + dual-arc Fresnel rim (zero crashes, zero broken devices).
 */
object LiquidGlass {

    /**
     * Compile-verified AGSL shader for capsule / rounded-rect Liquid Glass.
     * Strictly keeps interior distortion = 0.0 for calm readability and clamps all UVs.
     */
    const val LIQUID_GLASS_AGSL = """
        uniform shader content;
        uniform float2 resolution;
        uniform float cornerRadius;
        uniform float bezelWidth;
        uniform float refractionStrength;
        uniform float chromaticDispersion;
        uniform float vibrancy;
        uniform float tintAlpha;
        uniform float4 tintColor;
        uniform float2 touchPos;
        uniform float touchIntensity;
        uniform float isDark;

        float sdRoundedBox(float2 p, float2 b, float r) {
            float2 q = abs(p) - b + float2(r);
            return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
        }

        float2 calcNormal(float2 p, float2 b, float r) {
            float eps = 1.0;
            float dx = sdRoundedBox(p + float2(eps, 0.0), b, r) - sdRoundedBox(p - float2(eps, 0.0), b, r);
            float dy = sdRoundedBox(p + float2(0.0, eps), b, r) - sdRoundedBox(p - float2(0.0, eps), b, r);
            float len = max(length(float2(dx, dy)), 0.0001);
            return float2(dx, dy) / len;
        }

        half4 main(float2 fragCoord) {
            float2 safeRes = max(resolution, float2(2.0, 2.0));
            float2 halfSize = safeRes * 0.5;
            float2 p = fragCoord - halfSize;
            float r = clamp(cornerRadius, 1.0, min(halfSize.x, halfSize.y));
            float d = sdRoundedBox(p, halfSize, r);

            // Curved bezel zone strictly along the outer contour (0.0 in flat interior)
            float bw = clamp(bezelWidth, 4.0, min(halfSize.x, halfSize.y) * 0.44);
            float edgeT = clamp(1.0 - (-d / bw), 0.0, 1.0);
            float lensCurve = pow(edgeT, 2.4);

            float2 n = calcNormal(p, halfSize, r);
            float maxShift = bw * 0.62 * refractionStrength;
            float2 baseUv = fragCoord - n * (lensCurve * maxShift);

            // Microscopic chromatic dispersion strictly inside the curved bezel
            float disp = lensCurve * chromaticDispersion;
            float2 uvR = clamp(baseUv + n * disp, float2(0.5), safeRes - float2(0.5));
            float2 uvG = clamp(baseUv, float2(0.5), safeRes - float2(0.5));
            float2 uvB = clamp(baseUv - n * disp, float2(0.5), safeRes - float2(0.5));

            half4 cR = content.eval(uvR);
            half4 cG = content.eval(uvG);
            half4 cB = content.eval(uvB);
            half3 rgb = half3(cR.r, cG.g, cB.b);

            // Vibrancy saturation lift so colors glow clearly through crystal glass
            half luma = dot(rgb, half3(0.299, 0.587, 0.114));
            rgb = clamp(mix(half3(luma), rgb, half(vibrancy)), half3(0.0), half3(1.0));

            // Ultra-delicate adaptive optical veil
            rgb = mix(rgb, half3(tintColor.rgb), half(tintAlpha));

            // Inner top luminous bloom & delicate bottom depth bevel
            float innerRim = pow(edgeT, 1.6);
            float topLight = clamp(-n.y * 0.72 - n.x * 0.45, 0.0, 1.0);
            float bottomBounce = clamp(n.y * 0.62 + n.x * 0.42, 0.0, 1.0);
            float dualArc = (0.78 * topLight + 0.36 * bottomBounce + 0.10);

            // Thin hairline specular rim along exact contour
            float rimMask = smoothstep(2.4, 0.0, -d);
            float rimPeak = mix(0.82, 0.68, isDark);
            float rimSpec = rimMask * dualArc * rimPeak;
            float innerBloom = innerRim * topLight * mix(0.14, 0.10, isDark);
            float innerDepth = innerRim * clamp(n.y, 0.0, 1.0) * mix(0.05, 0.12, isDark);

            // Touch-reactive optical specular glide
            float touchDist = length(fragCoord - touchPos);
            float touchRadius = max(min(safeRes.x, safeRes.y) * 1.1, 48.0);
            float touchGlow = exp(- (touchDist * touchDist) / (touchRadius * touchRadius * 0.35)) * touchIntensity * 0.22;

            rgb = clamp(rgb + half3(rimSpec + innerBloom + touchGlow) - half3(innerDepth), half3(0.0), half3(1.0));
            return half4(rgb, 1.0);
        }
    """

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun buildLiquidGlassRenderEffect(
        widthPx: Float,
        heightPx: Float,
        cornerRadiusPx: Float,
        blurRadiusPx: Float,
        density: Float,
        spec: FloatingBarStyleSpec,
        isDark: Boolean,
        touchX: Float = -1000f,
        touchY: Float = -1000f,
        touchIntensity: Float = 0f
    ): RenderEffect? {
        if (widthPx < 2f || heightPx < 2f) return null
        val safeBlur = blurRadiusPx.coerceIn(0f, 80f)
        val blurEffect = if (safeBlur > 0.5f) {
            RenderEffect.createBlurEffect(safeBlur, safeBlur, Shader.TileMode.CLAMP)
        } else {
            null
        }
        return runCatching {
            val shader = RuntimeShader(LIQUID_GLASS_AGSL).apply {
                setFloatUniform("resolution", widthPx, heightPx)
                setFloatUniform("cornerRadius", cornerRadiusPx.coerceIn(1f, min(widthPx, heightPx) * 0.5f))
                setFloatUniform("bezelWidth", spec.bezelWidthDp * density)
                setFloatUniform("refractionStrength", spec.refractionStrength)
                setFloatUniform("chromaticDispersion", spec.chromaticDispersionPx * (density / 2.75f).coerceIn(0.6f, 1.5f))
                setFloatUniform("vibrancy", spec.vibrancySaturation)
                setFloatUniform("tintAlpha", if (isDark) spec.fillAlphaDark else spec.fillAlphaLight)
                if (isDark) {
                    setFloatUniform("tintColor", 0.08f, 0.11f, 0.16f, 1f)
                } else {
                    setFloatUniform("tintColor", 0.96f, 0.98f, 1.0f, 1f)
                }
                setFloatUniform("touchPos", touchX, touchY)
                setFloatUniform("touchIntensity", touchIntensity.coerceIn(0f, 1f))
                setFloatUniform("isDark", if (isDark) 1f else 0f)
            }
            val glassEffect = RenderEffect.createRuntimeShaderEffect(shader, "content")
            if (blurEffect != null) {
                RenderEffect.createChainEffect(glassEffect, blurEffect)
            } else {
                glassEffect
            }
        }.getOrElse { blurEffect }
    }

    /**
     * Applies single-pipeline optical RenderEffect to an Android backdrop View (never foreground text/icons).
     */
    fun applyOpticalBackdropEffect(
        backdropView: View,
        style: HudBackdropStyle,
        blurStrength: Float,
        cornerRadiusPx: Float,
        density: Float,
        isDark: Boolean,
        touchX: Float = -1000f,
        touchY: Float = -1000f,
        touchIntensity: Float = 0f
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val spec = FloatingBarStyleSpec.resolve(style)
        val blurPx = spec.effectiveBlurDp(blurStrength) * density
        if (spec.style == HudBackdropStyle.SOLID || blurPx <= 0.5f && !spec.useRefractionShader) {
            backdropView.setRenderEffect(null)
            return
        }
        if (spec.useRefractionShader && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            backdropView.width > 1 && backdropView.height > 1
        ) {
            val effect = buildLiquidGlassRenderEffect(
                widthPx = backdropView.width.toFloat(),
                heightPx = backdropView.height.toFloat(),
                cornerRadiusPx = cornerRadiusPx,
                blurRadiusPx = blurPx,
                density = density,
                spec = spec,
                isDark = isDark,
                touchX = touchX,
                touchY = touchY,
                touchIntensity = touchIntensity
            )
            backdropView.setRenderEffect(effect)
            return
        }
        val blurEffect = if (blurPx > 0.5f) {
            RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
        } else {
            null
        }
        if (blurEffect != null && spec.vibrancySaturation > 1.02f) {
            val cm = ColorMatrix().apply { setSaturation(spec.vibrancySaturation) }
            val satEffect = RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(cm))
            backdropView.setRenderEffect(RenderEffect.createChainEffect(satEffect, blurEffect))
        } else {
            backdropView.setRenderEffect(blurEffect)
        }
    }

    /**
     * Draws Apple's signature dual-arc directional Fresnel specular rim onto an Android Canvas
     * (used as the crisp optical top rim on API < 33 and as an anti-aliased edge finish on API 33+).
     */
    fun drawDualArcFresnelRim(
        canvas: Canvas,
        bounds: RectF,
        cornerRadiusPx: Float,
        density: Float,
        isDark: Boolean
    ) {
        val strokeW = (1.1f * density).coerceAtLeast(1.5f)
        val inset = strokeW * 0.5f
        val rect = RectF(
            bounds.left + inset,
            bounds.top + inset,
            bounds.right - inset,
            bounds.bottom - inset
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = strokeW
            shader = LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                if (isDark) {
                    intArrayOf(
                        android.graphics.Color.argb(195, 255, 255, 255),
                        android.graphics.Color.argb(32, 255, 255, 255),
                        android.graphics.Color.argb(26, 180, 212, 255),
                        android.graphics.Color.argb(115, 210, 232, 255)
                    )
                } else {
                    intArrayOf(
                        android.graphics.Color.argb(242, 255, 255, 255),
                        android.graphics.Color.argb(65, 255, 255, 255),
                        android.graphics.Color.argb(45, 210, 228, 255),
                        android.graphics.Color.argb(150, 255, 255, 255)
                    )
                },
                floatArrayOf(0f, 0.38f, 0.68f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, paint)
    }

    /**
     * Compose modifier for floating chrome (bottom nav pill, preview pill, floating toolbars)
     * that refracts the real sibling [LocalLiquidGlassBackdrop] GraphicsLayer underneath
     * without ever blurring foreground icons or text.
     */
    fun Modifier.liquidGlassChrome(
        style: HudBackdropStyle,
        blurStrength: Float,
        shape: Shape,
        cornerRadius: Dp,
        darkTheme: Boolean,
        solidColor: Color,
        solidBorder: Color,
        accentTintColor: Color
    ): Modifier = composed {
        val backdrop = LocalLiquidGlassBackdrop.current
        val spec = remember(style) { FloatingBarStyleSpec.resolve(style) }
        var myPosInRoot by remember { mutableStateOf(Offset.Zero) }
        val glassLayer = rememberGraphicsLayer()

        if (style == HudBackdropStyle.SOLID) {
            return@composed this
                .clip(shape)
                .background(solidColor, shape)
                .border(spec.borderWidthDp.dp, solidBorder, shape)
        }

        val fillColor = when (style) {
            HudBackdropStyle.FROSTED -> if (darkTheme) {
                Color(0xFF181A20).copy(alpha = spec.fillAlphaDark)
            } else {
                Color(0xFFF4F5F8).copy(alpha = spec.fillAlphaLight)
            }
            HudBackdropStyle.TINTED -> accentTintColor.copy(
                alpha = if (darkTheme) spec.fillAlphaDark else spec.fillAlphaLight
            )
            HudBackdropStyle.LIQUID_GLASS -> if (darkTheme) {
                Color(0xFF101622).copy(alpha = spec.fillAlphaDark)
            } else {
                Color(0xFFFFFFFF).copy(alpha = spec.fillAlphaLight)
            }
            HudBackdropStyle.SOLID -> solidColor
        }

        val rimBrush = when (style) {
            HudBackdropStyle.LIQUID_GLASS -> if (darkTheme) {
                Brush.linearGradient(
                    0.0f to Color(0xC8FFFFFF),
                    0.38f to Color(0x22FFFFFF),
                    0.68f to Color(0x1EAAC8FF),
                    1.0f to Color(0x78C8E0FF)
                )
            } else {
                Brush.linearGradient(
                    0.0f to Color(0xF5FFFFFF),
                    0.38f to Color(0x45FFFFFF),
                    0.68f to Color(0x30C8DCFF),
                    1.0f to Color(0x9CFFFFFF)
                )
            }
            HudBackdropStyle.TINTED -> Brush.linearGradient(
                listOf(
                    accentTintColor.copy(alpha = 0.72f),
                    Color.White.copy(alpha = if (darkTheme) 0.28f else 0.60f)
                )
            )
            HudBackdropStyle.FROSTED -> Brush.linearGradient(
                listOf(
                    Color.White.copy(alpha = if (darkTheme) 0.24f else 0.75f),
                    Color.White.copy(alpha = if (darkTheme) 0.14f else 0.45f)
                )
            )
            HudBackdropStyle.SOLID -> Brush.linearGradient(listOf(solidBorder, solidBorder))
        }

        this
            .onGloballyPositioned { coords: LayoutCoordinates ->
                myPosInRoot = coords.positionInRoot()
            }
            .clip(shape)
            .drawBehind {
                val cornerPx = min(cornerRadius.toPx(), min(size.width, size.height) * 0.5f)
                val blurPx = spec.effectiveBlurDp(blurStrength) * density
                if (backdrop != null && size.width > 1f && size.height > 1f) {
                    val dx = -(myPosInRoot.x - backdrop.hostOffsetInRoot.x)
                    val dy = -(myPosInRoot.y - backdrop.hostOffsetInRoot.y)
                    glassLayer.record(
                        size = androidx.compose.ui.unit.IntSize(
                            max(1, size.width.toInt()),
                            max(1, size.height.toInt())
                        )
                    ) {
                        translate(left = dx, top = dy) {
                            drawLayer(backdrop.layer)
                        }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val nativeEffect = if (spec.useRefractionShader && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            buildLiquidGlassRenderEffect(
                                widthPx = size.width,
                                heightPx = size.height,
                                cornerRadiusPx = cornerPx,
                                blurRadiusPx = blurPx,
                                density = density,
                                spec = spec,
                                isDark = darkTheme
                            )
                        } else if (blurPx > 0.5f) {
                            RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
                        } else {
                            null
                        }
                        glassLayer.renderEffect = nativeEffect?.asComposeRenderEffect()
                    }
                    clipRect {
                        drawLayer(glassLayer)
                    }
                }
                // For Liquid Glass on API 33+ with live backdrop, shader already applies optical veil
                if (!(style == HudBackdropStyle.LIQUID_GLASS && backdrop != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)) {
                    drawRoundRect(
                        color = fillColor,
                        cornerRadius = CornerRadius(cornerPx, cornerPx),
                        size = size
                    )
                }
                // Light Mode outer contrast hairline so Liquid Glass separates cleanly over pure #FFFFFF
                if (!darkTheme && style == HudBackdropStyle.LIQUID_GLASS) {
                    val outerStrokePx = 0.85.dp.toPx()
                    drawRoundRect(
                        color = Color.Black.copy(alpha = 0.11f),
                        topLeft = Offset(outerStrokePx * 0.5f, outerStrokePx * 0.5f),
                        size = Size(
                            (size.width - outerStrokePx).coerceAtLeast(1f),
                            (size.height - outerStrokePx).coerceAtLeast(1f)
                        ),
                        cornerRadius = CornerRadius(cornerPx, cornerPx),
                        style = Stroke(width = outerStrokePx)
                    )
                }
                // Crisp directional specular rim border
                val strokePx = spec.borderWidthDp.dp.toPx()
                val inset = if (!darkTheme && style == HudBackdropStyle.LIQUID_GLASS) strokePx * 1.15f else strokePx * 0.5f
                drawRoundRect(
                    brush = rimBrush,
                    topLeft = Offset(inset, inset),
                    size = Size(
                        (size.width - inset * 2f).coerceAtLeast(1f),
                        (size.height - inset * 2f).coerceAtLeast(1f)
                    ),
                    cornerRadius = CornerRadius((cornerPx - inset).coerceAtLeast(1f), (cornerPx - inset).coerceAtLeast(1f)),
                    style = Stroke(width = strokePx)
                )
            }
    }

    /**
     * Kept for lightweight floating surfaces that don't have a sibling backdrop capture host.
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
                    Color(0x36FFFFFF),
                    Color(0x16B8D4FF),
                    Color(0x240C1424)
                )
            )
        } else {
            Brush.verticalGradient(
                listOf(
                    Color(0xD4FFFFFF),
                    Color(0x88E4F0FF),
                    Color(0xB4FFFFFF)
                )
            )
        }
        val rimBrush = if (darkTheme) {
            Brush.linearGradient(
                listOf(
                    Color(0xB0FFFFFF),
                    Color(0x20FFFFFF),
                    Color(0x667CACF8)
                )
            )
        } else {
            Brush.linearGradient(
                listOf(
                    Color(0xF5FFFFFF),
                    Color(0x48FFFFFF),
                    Color(0x701B6EF3)
                )
            )
        }
        return this
            .background(fillBrush, shape)
            .border(1.1.dp, rimBrush, shape)
    }
}
