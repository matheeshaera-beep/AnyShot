package com.anyshot.app.ui.components

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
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
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.anyshot.app.data.HudBackdropStyle
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Shared backdrop capture holder for Compose sibling-layer Liquid Glass rendering.
 * The scrollable background records into [layer]; floating chrome reads [layer] without
 * ever capturing itself (zero feedback loops, zero foreground blurring).
 */
class LiquidGlassBackdropState(
    val layer: GraphicsLayer
) {
    var hostOffsetInRoot by mutableStateOf(Offset.Zero)
    var hasRecorded by mutableStateOf(false)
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
                                // on short screens (Rules, Settings) in Light Mode.
                                drawRect(color = backdropFloorColor)
                                this@drawWithContent.drawContent()
                            }
                            state.hasRecorded = true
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
 * - API 33+: Cached AGSL RuntimeShader with exact sdRoundedBox SDF, curved bezel lens refraction,
 *   bezel-only chromatic dispersion, vibrancy saturation boost, dual-arc directional Fresnel
 *   specular rim, inner top caustic bloom, bottom depth bevel, and touch-reactive specular glide.
 * - API 31-32: Native RenderEffect blur + vibrancy + dual-arc Fresnel rim.
 * - API < 31: Crisp optical tint + dual-arc Fresnel rim (zero crashes, zero broken devices).
 */
object LiquidGlass {

    /**
     * Compile-verified AGSL shader for capsule / rounded-rect Liquid Glass.
     * Keeps interior distortion = 0.0 for calm readability and clamps all UVs.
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
            float lensCurve = pow(edgeT, 2.35);

            float2 n = calcNormal(p, halfSize, r);
            float maxShift = bw * 0.65 * refractionStrength;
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
            // Increase contrast only when the image fights the foreground ink.
            float conflict = mix(1.0 - float(luma), float(luma), isDark);
            float veil = mix(tintAlpha, 0.68, smoothstep(0.12, 0.90, conflict));
            rgb = mix(rgb, half3(tintColor.rgb), half(veil));

            // Inner top luminous bloom & delicate bottom depth bevel
            float innerRim = pow(edgeT, 1.55);
            float topLight = clamp(-n.y * 0.74 - n.x * 0.44, 0.0, 1.0);
            float bottomBounce = clamp(n.y * 0.62 + n.x * 0.42, 0.0, 1.0);
            float dualArc = (0.80 * topLight + 0.36 * bottomBounce + 0.10);

            // Thin hairline specular rim along exact contour
            float rimMask = 1.0 - smoothstep(0.0, bw * 0.085, -d);
            float rimPeak = mix(0.84, 0.70, isDark);
            float rimSpec = rimMask * dualArc * rimPeak;
            float innerBloom = innerRim * topLight * mix(0.16, 0.11, isDark);
            float innerDepth = innerRim * clamp(n.y, 0.0, 1.0) * mix(0.05, 0.12, isDark);

            // Touch-reactive optical specular glide (low-cost Gaussian sheen)
            float touchDist = length(fragCoord - touchPos);
            float touchRadius = max(min(safeRes.x, safeRes.y) * 1.15, 52.0);
            float touchGlow = exp(-(touchDist * touchDist) / (touchRadius * touchRadius * 0.38)) * touchIntensity * mix(0.20, 0.24, isDark);

            rgb = clamp(rgb + half3(rimSpec + innerBloom + touchGlow) - half3(innerDepth), half3(0.0), half3(1.0));
            return half4(rgb, 1.0);
        }
    """

    /**
     * Reusable per-surface RenderEffect cache.
     * Avoids recompiling [RuntimeShader] or reallocating [RenderEffect] at 60-120Hz during
     * scrolling or countdown animations; updates uniforms only when quantized inputs change.
     */
    class CachedRenderEffectHolder {
        var hasLens = false
            private set
        private var shader: Any? = null
        private var cachedEffect: androidx.compose.ui.graphics.RenderEffect? = null
        private var lastW = -1
        private var lastH = -1
        private var lastCorner = -1
        private var lastBlur = -1
        private var lastStyleOrdinal = -1
        private var lastDark = false
        private var lastTouchX = -1000
        private var lastTouchY = -1000
        private var lastTouchInt = -1

        fun getOrBuild(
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
        ): androidx.compose.ui.graphics.RenderEffect? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
            if (widthPx < 2f || heightPx < 2f) return null

            val qW = widthPx.roundToInt()
            val qH = heightPx.roundToInt()
            val qCorner = cornerRadiusPx.roundToInt()
            val qBlur = (blurRadiusPx * 2f).roundToInt()
            val qStyle = spec.style.ordinal
            val qTouchInt = (touchIntensity.coerceIn(0f, 1f) * 20f).roundToInt()
            val qTouchX = if (qTouchInt > 0) (touchX / 4f).roundToInt() * 4 else -1000
            val qTouchY = if (qTouchInt > 0) (touchY / 4f).roundToInt() * 4 else -1000

            if (qW == lastW &&
                qH == lastH &&
                qCorner == lastCorner &&
                qBlur == lastBlur &&
                qStyle == lastStyleOrdinal &&
                isDark == lastDark &&
                qTouchX == lastTouchX &&
                qTouchY == lastTouchY &&
                qTouchInt == lastTouchInt
            ) {
                return cachedEffect
            }

            lastW = qW
            lastH = qH
            lastCorner = qCorner
            lastBlur = qBlur
            lastStyleOrdinal = qStyle
            lastDark = isDark
            lastTouchX = qTouchX
            lastTouchY = qTouchY
            lastTouchInt = qTouchInt

            hasLens = false
            val safeBlur = blurRadiusPx.coerceIn(0f, 80f)
            val nativeEffect: RenderEffect? = if (spec.useRefractionShader && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                buildCachedAgslEffect(
                    widthPx = widthPx,
                    heightPx = heightPx,
                    cornerRadiusPx = cornerRadiusPx,
                    blurRadiusPx = safeBlur,
                    density = density,
                    spec = spec,
                    isDark = isDark,
                    touchX = qTouchX.toFloat(),
                    touchY = qTouchY.toFloat(),
                    touchIntensity = qTouchInt / 20f
                )
            } else if (safeBlur > 0.5f) {
                RenderEffect.createBlurEffect(safeBlur, safeBlur, Shader.TileMode.CLAMP)
            } else {
                null
            }

            cachedEffect = nativeEffect?.asComposeRenderEffect()
            return cachedEffect
        }

        @RequiresApi(Build.VERSION_CODES.TIRAMISU)
        private fun buildCachedAgslEffect(
            widthPx: Float,
            heightPx: Float,
            cornerRadiusPx: Float,
            blurRadiusPx: Float,
            density: Float,
            spec: FloatingBarStyleSpec,
            isDark: Boolean,
            touchX: Float,
            touchY: Float,
            touchIntensity: Float
        ): RenderEffect? {
            val blurEffect = if (blurRadiusPx > 0.5f) {
                RenderEffect.createBlurEffect(blurRadiusPx, blurRadiusPx, Shader.TileMode.CLAMP)
            } else {
                null
            }
            return runCatching {
                val rs = (shader as? RuntimeShader) ?: RuntimeShader(LIQUID_GLASS_AGSL).also { shader = it }
                rs.setFloatUniform("resolution", widthPx, heightPx)
                rs.setFloatUniform("cornerRadius", cornerRadiusPx.coerceIn(1f, min(widthPx, heightPx) * 0.5f))
                rs.setFloatUniform("bezelWidth", spec.bezelWidthDp * density)
                rs.setFloatUniform("refractionStrength", spec.refractionStrength)
                rs.setFloatUniform("chromaticDispersion", spec.chromaticDispersionPx * (density / 2.75f).coerceIn(0.6f, 1.5f))
                rs.setFloatUniform("vibrancy", spec.vibrancySaturation)
                rs.setFloatUniform("tintAlpha", if (isDark) spec.fillAlphaDark else spec.fillAlphaLight)
                if (isDark) {
                    rs.setFloatUniform("tintColor", 0.08f, 0.11f, 0.16f, 1f)
                } else {
                    rs.setFloatUniform("tintColor", 0.96f, 0.98f, 1.0f, 1f)
                }
                rs.setFloatUniform("touchPos", touchX, touchY)
                rs.setFloatUniform("touchIntensity", touchIntensity.coerceIn(0f, 1f))
                rs.setFloatUniform("isDark", if (isDark) 1f else 0f)

                val glassEffect = RenderEffect.createRuntimeShaderEffect(rs, "content")
                if (blurEffect != null) {
                    RenderEffect.createChainEffect(glassEffect, blurEffect)
                } else {
                    glassEffect
                }
            }.onSuccess { hasLens = true }.getOrElse { blurEffect }
        }
    }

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
     * Compose modifier for floating chrome (bottom nav pill, preview pill, floating toolbars)
     * that refracts the real sibling [LocalLiquidGlassBackdrop] GraphicsLayer underneath
     * without ever blurring foreground icons or text, with cached AGSL shaders and
     * lightweight touch-reactive optical specular glide.
     */
    fun Modifier.liquidGlassChrome(
        style: HudBackdropStyle,
        blurStrength: Float,
        shape: Shape,
        cornerRadius: Dp,
        darkTheme: Boolean,
        solidColor: Color,
        solidBorder: Color,
        accentTintColor: Color,
        enableTouchSpecular: Boolean = true
    ): Modifier = composed {
        val backdrop = LocalLiquidGlassBackdrop.current
        val spec = remember(style) { FloatingBarStyleSpec.resolve(style) }
        var position by remember { mutableStateOf(Offset.Zero) }
        val glassLayer = rememberGraphicsLayer()
        val effectHolder = remember { CachedRenderEffectHolder() }

        var touchPos by remember { mutableStateOf(Offset(-1000f, -1000f)) }
        val touchIntensity = remember { Animatable(0f) }
        val scope = rememberCoroutineScope()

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

        val rimBrush = remember(style, darkTheme, accentTintColor, solidBorder) {
            when (style) {
                HudBackdropStyle.LIQUID_GLASS -> if (darkTheme) {
                    Brush.linearGradient(
                        0.0f to Color(0xD2FFFFFF),
                        0.38f to Color(0x26FFFFFF),
                        0.68f to Color(0x22AAC8FF),
                        1.0f to Color(0x82C8E0FF)
                    )
                } else {
                    Brush.linearGradient(
                        0.0f to Color(0xFAFFFFFF),
                        0.38f to Color(0x4AFFFFFF),
                        0.68f to Color(0x36C8DCFF),
                        1.0f to Color(0xA6FFFFFF)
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
                        Color.White.copy(alpha = if (darkTheme) 0.26f else 0.78f),
                        Color.White.copy(alpha = if (darkTheme) 0.14f else 0.45f)
                    )
                )
                HudBackdropStyle.SOLID -> Brush.linearGradient(listOf(solidBorder, solidBorder))
            }
        }

        val touchModifier = if (enableTouchSpecular && spec.useRefractionShader && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Modifier.pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val first = event.changes.firstOrNull() ?: continue
                        when {
                            first.changedToDownIgnoreConsumed() -> {
                                touchPos = first.position
                                scope.launch {
                                    touchIntensity.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 700f))
                                }
                            }
                            first.changedToUpIgnoreConsumed() -> {
                                scope.launch {
                                    touchIntensity.animateTo(0f, spring(dampingRatio = 0.90f, stiffness = 360f))
                                }
                            }
                            first.pressed -> {
                                val next = first.position
                                if (abs(next.x - touchPos.x) > 3f || abs(next.y - touchPos.y) > 3f) {
                                    touchPos = next
                                }
                            }
                        }
                    }
                }
            }
        } else {
            Modifier
        }

        this
            .onGloballyPositioned { coords: LayoutCoordinates ->
                position = coords.positionInRoot()
            }
            .then(touchModifier)
            .clip(shape)
            .drawBehind {
                val cornerPx = min(cornerRadius.toPx(), min(size.width, size.height) * 0.5f)
                val blurPx = spec.effectiveBlurDp(blurStrength) * density
                if (backdrop != null && backdrop.hasRecorded && size.width > 1f && size.height > 1f) {
                    val dx = -(position.x - backdrop.hostOffsetInRoot.x)
                    val dy = -(position.y - backdrop.hostOffsetInRoot.y)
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
                        glassLayer.renderEffect = effectHolder.getOrBuild(
                            widthPx = size.width,
                            heightPx = size.height,
                            cornerRadiusPx = cornerPx,
                            blurRadiusPx = blurPx,
                            density = density,
                            spec = spec,
                            isDark = darkTheme,
                            touchX = touchPos.x,
                            touchY = touchPos.y,
                            touchIntensity = touchIntensity.value
                        )
                    }
                    clipRect {
                        drawLayer(glassLayer)
                    }
                }
                // For Liquid Glass on API 33+ with live backdrop, shader already applies optical veil
                if (backdrop?.hasRecorded != true || !effectHolder.hasLens) {
                    drawRoundRect(
                        color = if (spec.useRefractionShader) fillColor.copy(alpha = 0.76f) else fillColor,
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
     * Tier-2 ultra-lightweight optical Liquid Glass surface for scrolling cards, segmented controls,
     * and chips app-wide when App-wide Liquid Glass is enabled.
     * Uses pure GPU Brush + dual-arc directional Fresnel specular rim (zero RenderEffect blur passes)
     * so scrolling stays locked at 120Hz with zero battery penalty or visual glitches.
     */
    fun Modifier.liquidGlassSurface(
        enabled: Boolean,
        shape: Shape,
        darkTheme: Boolean,
        fallbackColor: Color,
        fallbackBorder: Color,
        elevated: Boolean = false
    ): Modifier {
        if (!enabled) {
            return this
                .clip(shape)
                .background(fallbackColor, shape)
                .border(1.dp, fallbackBorder, shape)
        }
        val fillBrush = if (darkTheme) {
            Brush.verticalGradient(
                listOf(
                    Color(if (elevated) 0x2EFFFFFF else 0x1EFFFFFF),
                    Color(if (elevated) 0x18B8D4FF else 0x10A8C7FA),
                    Color(if (elevated) 0x2A0F1522 else 0x200D121D)
                )
            )
        } else {
            Brush.verticalGradient(
                listOf(
                    Color(if (elevated) 0xEAFFFFFF else 0xD8FFFFFF),
                    Color(if (elevated) 0xB8EEF4FF else 0xA8EBF2FF),
                    Color(if (elevated) 0xDCFFFFFF else 0xC8FFFFFF)
                )
            )
        }
        val rimBrush = if (darkTheme) {
            Brush.linearGradient(
                0.0f to Color(0x88FFFFFF),
                0.40f to Color(0x1EFFFFFF),
                0.72f to Color(0x1AA8C7FA),
                1.0f to Color(0x52B8D4FF)
            )
        } else {
            Brush.linearGradient(
                0.0f to Color(0xF5FFFFFF),
                0.40f to Color(0x50FFFFFF),
                0.72f to Color(0x34B8D0F5),
                1.0f to Color(0x88FFFFFF)
            )
        }
        val outerHairline = if (darkTheme) Color.Transparent else Color.Black.copy(alpha = 0.08f)
        return this
            .clip(shape)
            .background(fillBrush, shape)
            .then(
                if (outerHairline != Color.Transparent) Modifier.border(0.75.dp, outerHairline, shape)
                else Modifier
            )
            .border(1.dp, rimBrush, shape)
    }
}
