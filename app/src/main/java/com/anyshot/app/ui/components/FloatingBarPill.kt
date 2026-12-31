package com.anyshot.app.ui.components

import android.graphics.Bitmap
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anyshot.app.R
import com.anyshot.app.data.HudBackdropStyle
import com.anyshot.app.ui.components.LiquidGlass.liquidGlassChrome
import com.anyshot.app.ui.theme.LocalIsDarkTheme
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class FloatingBarSlot {
    MAIN,
    TIMER,
    MORE,
    OCR_RESULT,
    UNDO_TRASH
}

/**
 * Pure countdown state helper for unit testing and smooth Compose animation.
 */
data class ThumbnailCountdownState(
    val progress: Float = 1f,
    val isPaused: Boolean = false,
    val isManual: Boolean = false
) {
    val isWarningPhase: Boolean get() = !isManual && progress < 0.20f
}

/**
 * Screenshot thumbnail preview wrapped with a rounded-rectangle perimeter countdown progress ring
 * starting cleanly at 12 o'clock and depleting clockwise from 1.0f -> 0.0f.
 */
@Composable
fun ThumbnailCountdownPreview(
    thumbnail: ImageBitmap?,
    size: Dp,
    cornerRadius: Dp,
    progressProvider: () -> Float,
    showCountdown: Boolean,
    isDark: Boolean,
    isGlassMode: Boolean,
    onClick: () -> Unit,
    interactive: Boolean = true,
    modifier: Modifier = Modifier
) {
    val accentColor = MaterialTheme.colorScheme.primary
    val warningColor = Color(0xFFFF9F0A)
    val isWarning by remember(progressProvider) {
        derivedStateOf { progressProvider() < 0.20f }
    }
    val ringColor by animateColorAsState(
        targetValue = if (isWarning) warningColor else if (isGlassMode && isDark) Color.White else accentColor,
        animationSpec = tween(220),
        label = "thumb_ring_color"
    )
    val trackColor = if (isDark) Color.White.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.16f)
    val ringStroke = 2.4.dp
    val ringGap = 2.0.dp
    val outerCorner = cornerRadius + ringGap
    val fullPath = remember { Path() }
    val segPath = remember { Path() }
    val pathMeasure = remember { PathMeasure() }

    Box(
        modifier = modifier
            .size(size + ringGap * 2)
            .then(
                if (interactive) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick
                    )
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = ringStroke.toPx()
            val halfStroke = strokePx * 0.5f
            val left = halfStroke
            val top = halfStroke
            val right = (this.size.width - halfStroke).coerceAtLeast(left + 1f)
            val bottom = (this.size.height - halfStroke).coerceAtLeast(top + 1f)
            val r = min(outerCorner.toPx(), min(right - left, bottom - top) * 0.5f)

            if (!showCountdown) {
                drawRoundRect(
                    color = if (isDark) Color.White.copy(alpha = 0.34f) else Color.Black.copy(alpha = 0.24f),
                    topLeft = Offset(left, top),
                    size = Size(right - left, bottom - top),
                    cornerRadius = CornerRadius(r, r),
                    style = Stroke(width = 0.9.dp.toPx())
                )
                return@Canvas
            }

            drawRoundRect(
                color = trackColor,
                topLeft = Offset(left, top),
                size = Size(right - left, bottom - top),
                cornerRadius = CornerRadius(r, r),
                style = Stroke(width = strokePx)
            )

            val clampedProgress = progressProvider().coerceIn(0f, 1f)
            if (clampedProgress > 0.002f) {
                val midX = (left + right) * 0.5f
                fullPath.reset()
                fullPath.moveTo(midX, top)
                fullPath.lineTo(right - r, top)
                fullPath.arcTo(Rect(right - 2 * r, top, right, top + 2 * r), -90f, 90f, false)
                fullPath.lineTo(right, bottom - r)
                fullPath.arcTo(Rect(right - 2 * r, bottom - 2 * r, right, bottom), 0f, 90f, false)
                fullPath.lineTo(left + r, bottom)
                fullPath.arcTo(Rect(left, bottom - 2 * r, left + 2 * r, bottom), 90f, 90f, false)
                fullPath.lineTo(left, top + r)
                fullPath.arcTo(Rect(left, top, left + 2 * r, top + 2 * r), 180f, 90f, false)
                fullPath.close()

                pathMeasure.setPath(fullPath, false)
                segPath.reset()
                pathMeasure.getSegment(0f, pathMeasure.length * clampedProgress, segPath, true)
                drawPath(
                    path = segPath,
                    color = ringColor,
                    style = Stroke(
                        width = strokePx,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }
        }

        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(cornerRadius))
                .background(
                    if (thumbnail != null) Color.Transparent
                    else if (isGlassMode) {
                        if (isDark) Color(0xE6222836) else Color(0xF0FFFFFF)
                    } else MaterialTheme.colorScheme.surfaceContainerHighest
                ),
            contentAlignment = Alignment.Center
        ) {
            if (thumbnail != null) {
                Image(
                    bitmap = thumbnail,
                    contentDescription = "Open screenshot",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    painter = painterResource(R.drawable.ic_hud_image),
                    contentDescription = "Open screenshot",
                    tint = if (isGlassMode) {
                        if (isDark) Color.White else Color(0xFF141821)
                    } else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(size * 0.45f)
                )
            }
        }
    }
}

/**
 * Unified, single-capsule Compose Floating Screenshot Bar shared 1:1 between the real
 * WindowManager overlay (OverlayManager) and Settings live preview (HudPositionPreviewScreen).
 *
 * Uses the EXACT same cached LiquidGlass.kt AGSL optical engine & FloatingBarStyleSpec across all 4 styles:
 * - Liquid Glass (live OS blur-behind + AGSL SDF bezel refraction + chromatic dispersion + dual-arc Fresnel rim + touch specular glide)
 * - Frosted Glass (heavy matte blur + neutral milky veil)
 * - Color Frosted Glass (accent-tinted blur + luminous colored rim)
 * - Solid (crisp opaque Material 3 surface)
 *
 * Action icons always render at 100% solid ink over crisp high-contrast backing pills so every icon
 * stays unmistakably readable over any bright, dark, or colorful screen while the outer capsule
 * remains pure refractive Liquid Glass.
 */
@Composable
fun FloatingBarPill(
    scale: Float,
    isVertical: Boolean,
    backdropStyle: HudBackdropStyle,
    blurStrength: Float,
    thumbnail: ImageBitmap? = null,
    screenBackdropBitmap: Bitmap? = null,
    windowX: Int = 0,
    windowY: Int = 0,
    screenWidthPx: Int = 1080,
    screenHeightPx: Int = 2400,
    countdownProgressProvider: () -> Float = { 1f },
    showCountdown: Boolean = true,
    activeSlot: FloatingBarSlot = FloatingBarSlot.MAIN,
    defaultTimerMinutes: Long = 0L,
    ocrSummaryText: String = "Copied",
    isRepositioning: Boolean = false,
    backdropLuminance: Float? = null,
    hasWindowBlurBehind: Boolean = false,
    useHybridAgslBackdrop: Boolean = true,
    interactive: Boolean = true,
    onOpenViewer: () -> Unit = {},
    onKeep: () -> Unit = {},
    onOpenTimer: () -> Unit = {},
    onSelectTimerMinutes: (Long) -> Unit = {},
    onRunOcr: () -> Unit = {},
    onCopyImage: () -> Unit = {},
    actionableUrl: String? = null,
    onOpenUrl: (String) -> Unit = {},
    onShare: () -> Unit = {},
    onDelete: () -> Unit = {},
    onUndoDelete: () -> Unit = {},
    onOpenMore: () -> Unit = {},
    onBackToMain: () -> Unit = {},
    onPin: () -> Unit = {},
    onEdit: () -> Unit = {},
    onSmartRedact: () -> Unit = {},
    onShareAndBurn: () -> Unit = {},
    onReminder: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDarkTheme.current
    val spec = remember(backdropStyle) { FloatingBarStyleSpec.resolve(backdropStyle) }
    // Re-baselined 1.0x metrics matching Rust hud_engine.rs 1:1 (zero squishing at 125%+)
    val pad = (7f * scale).dp
    val podCorner = (13f * scale).dp
    val pillCorner = podCorner + pad
    val podSize = (35f * scale).dp
    val iconSize = (17.5f * scale).dp
    val pillShape = RoundedCornerShape(pillCorner)
    val isGlass = spec.useMonolithicTransparentPods

    // Calm, low-overshoot Liquid Glass reposition lift
    val repositionScale by animateFloatAsState(
        targetValue = if (isRepositioning) 1.035f else 1f,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 480f),
        label = "reposition_scale"
    )

    val screenBackdropImg = remember(screenBackdropBitmap) {
        screenBackdropBitmap?.asImageBitmap()
    }
    // Smooth 120ms Hybrid AGSL crossfade: 1f at rest over real screenshot, 0f during drag/swipe or Test Live
    val agslBackdropAlpha by animateFloatAsState(
        targetValue = if (useHybridAgslBackdrop && screenBackdropImg != null) 1f else 0f,
        animationSpec = tween(durationMillis = 120),
        label = "hybrid_agsl_crossfade"
    )
    val overlayGlassLayer = rememberGraphicsLayer()
    val effectHolder = remember { LiquidGlass.CachedRenderEffectHolder() }

    // Lightweight draw-phase touch-reactive specular glide (zero recompositions)
    var touchPos by remember { mutableStateOf(Offset(-1000f, -1000f)) }
    val touchIntensity = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    val hasComposeBackdrop = LocalLiquidGlassBackdrop.current != null
    val primaryColor = MaterialTheme.colorScheme.primary
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    val surfaceHigh = if (isDark) Color(0xFF141418) else MaterialTheme.colorScheme.surfaceContainerHigh
    val outlineColor = MaterialTheme.colorScheme.outlineVariant

    val rimBrush = remember(backdropStyle, isDark, primaryColor, outlineColor) {
        when (backdropStyle) {
            HudBackdropStyle.LIQUID_GLASS -> if (isDark) {
                Brush.linearGradient(
                    0.0f to Color(0xD6FFFFFF),
                    0.38f to Color(0x28FFFFFF),
                    0.68f to Color(0x24AAC8FF),
                    1.0f to Color(0x88C8E0FF)
                )
            } else {
                Brush.linearGradient(
                    0.0f to Color(0xFAFFFFFF),
                    0.38f to Color(0x4CFFFFFF),
                    0.68f to Color(0x38C8DCFF),
                    1.0f to Color(0xA8FFFFFF)
                )
            }
            HudBackdropStyle.TINTED -> Brush.linearGradient(
                listOf(primaryColor.copy(alpha = 0.70f), Color.White.copy(alpha = if (isDark) 0.28f else 0.60f))
            )
            HudBackdropStyle.FROSTED -> Brush.linearGradient(
                listOf(
                    Color.White.copy(alpha = if (isDark) 0.28f else 0.78f),
                    Color.White.copy(alpha = if (isDark) 0.16f else 0.48f)
                )
            )
            HudBackdropStyle.SOLID -> Brush.linearGradient(listOf(outlineColor, outlineColor))
        }
    }

    val touchModifier = if (interactive && spec.useRefractionShader && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasComposeBackdrop) {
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

    val surfaceModifier = if (hasComposeBackdrop) {
        Modifier.liquidGlassChrome(
            style = backdropStyle,
            blurStrength = blurStrength,
            shape = pillShape,
            cornerRadius = pillCorner,
            darkTheme = isDark,
            solidColor = surfaceHigh,
            solidBorder = outlineColor,
            accentTintColor = primaryContainer,
            enableTouchSpecular = interactive
        )
    } else {
        Modifier
            .then(touchModifier)
            .clip(pillShape)
            .drawBehind {
                val cornerPx = min(pillCorner.toPx(), min(size.width, size.height) * 0.5f)
                if (backdropStyle == HudBackdropStyle.SOLID) {
                    drawRoundRect(color = surfaceHigh, cornerRadius = CornerRadius(cornerPx, cornerPx))
                    val st = 1.dp.toPx()
                    drawRoundRect(
                        color = outlineColor,
                        topLeft = Offset(st * 0.5f, st * 0.5f),
                        size = Size((size.width - st).coerceAtLeast(1f), (size.height - st).coerceAtLeast(1f)),
                        cornerRadius = CornerRadius(cornerPx, cornerPx),
                        style = Stroke(width = st)
                    )
                    return@drawBehind
                }

                // 1. When captured screenshot backdrop is ready, refract & blur the exact screen-aligned slice
                //    through the cached AGSL Liquid Glass shader (zero per-frame shader recompilation).
                if (screenBackdropImg != null && agslBackdropAlpha > 0.01f && size.width > 1f && size.height > 1f) {
                    val bmpW = screenBackdropImg.width.coerceAtLeast(1)
                    val bmpH = screenBackdropImg.height.coerceAtLeast(1)
                    val sx = bmpW.toFloat() / screenWidthPx.coerceAtLeast(1).toFloat()
                    val sy = bmpH.toFloat() / screenHeightPx.coerceAtLeast(1).toFloat()
                    val srcLeft = (windowX * sx).roundToInt().coerceIn(0, bmpW - 1)
                    val srcTop = (windowY * sy).roundToInt().coerceIn(0, bmpH - 1)
                    val srcW = (size.width * sx).roundToInt().coerceIn(1, bmpW - srcLeft)
                    val srcH = (size.height * sy).roundToInt().coerceIn(1, bmpH - srcTop)

                    overlayGlassLayer.record(
                        size = IntSize(max(1, size.width.toInt()), max(1, size.height.toInt()))
                    ) {
                        drawImage(
                            image = screenBackdropImg,
                            srcOffset = IntOffset(srcLeft, srcTop),
                            srcSize = IntSize(srcW, srcH),
                            dstOffset = IntOffset.Zero,
                            dstSize = IntSize(max(1, size.width.toInt()), max(1, size.height.toInt()))
                        )
                    }
                    val blurPx = spec.effectiveBlurDp(blurStrength) * density
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        overlayGlassLayer.renderEffect = effectHolder.getOrBuild(
                            widthPx = size.width,
                            heightPx = size.height,
                            cornerRadiusPx = cornerPx,
                            blurRadiusPx = blurPx,
                            density = density,
                            spec = spec,
                            isDark = isDark,
                            touchX = touchPos.x,
                            touchY = touchPos.y,
                            touchIntensity = touchIntensity.value
                        )
                    }
                    overlayGlassLayer.alpha = agslBackdropAlpha
                    clipRect {
                        drawLayer(overlayGlassLayer)
                    }
                }

                // 2. Adaptive optical glass veil:
                //    - When live OS FLAG_BLUR_BEHIND is active and no bitmap is loaded yet, keep the veil
                //      translucent so the real OS blur shines through cleanly.
                //    - When neither bitmap nor OS blur is available, boost opacity slightly so the pill
                //      still reads as frosted glass rather than an empty transparent outline.
                val lumBoost = when {
                    backdropLuminance == null -> 0f
                    isDark && backdropLuminance > 0.72f -> 0.14f
                    !isDark && backdropLuminance < 0.28f -> 0.14f
                    else -> 0f
                }
                val liveFallbackFactor = (1f - agslBackdropAlpha).coerceIn(0f, 1f)
                val noLiveBackdropBoost = if (!hasWindowBlurBehind) 0.36f * liveFallbackFactor else 0f

                val veilColor = when (backdropStyle) {
                    HudBackdropStyle.FROSTED -> {
                        val baseAlpha = (if (isDark) spec.fillAlphaDark else spec.fillAlphaLight)
                        val alpha = (baseAlpha + lumBoost * 0.5f).coerceIn(0.45f, 0.88f)
                        if (isDark) Color(0xFF181B24).copy(alpha = alpha)
                        else Color(0xFFF4F6FA).copy(alpha = alpha)
                    }
                    HudBackdropStyle.TINTED -> {
                        val baseAlpha = (if (isDark) spec.fillAlphaDark else spec.fillAlphaLight)
                        primaryContainer.copy(alpha = (baseAlpha + lumBoost * 0.5f).coerceIn(0.42f, 0.84f))
                    }
                    HudBackdropStyle.LIQUID_GLASS -> {
                        val shaderOwnsVeil = screenBackdropImg != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                        val base = if (isDark) spec.fillAlphaDark else spec.fillAlphaLight
                        val liveAlpha = (base + 0.08f + lumBoost + noLiveBackdropBoost).coerceIn(0.22f, 0.76f)
                        val restAlpha = if (shaderOwnsVeil) lumBoost else liveAlpha
                        val blendedAlpha = (restAlpha * agslBackdropAlpha + liveAlpha * liveFallbackFactor).coerceIn(0f, 0.78f)
                        if (blendedAlpha > 0.005f) {
                            if (isDark) Color(0xFF121826).copy(alpha = blendedAlpha)
                            else Color(0xFFFAFCFF).copy(alpha = blendedAlpha)
                        } else {
                            Color.Transparent
                        }
                    }
                    HudBackdropStyle.SOLID -> surfaceHigh
                }
                if (veilColor.alpha > 0f) {
                    drawRoundRect(color = veilColor, cornerRadius = CornerRadius(cornerPx, cornerPx))
                }

                // Subtle top luminous inner caustic highlight for Liquid Glass when OS blur-behind is active
                if (backdropStyle == HudBackdropStyle.LIQUID_GLASS && agslBackdropAlpha < 0.99f) {
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0.0f to Color.White.copy(alpha = if (isDark) 0.16f else 0.42f),
                            0.45f to Color.Transparent,
                            1.0f to Color.Black.copy(alpha = if (isDark) 0.10f else 0.04f)
                        ),
                        cornerRadius = CornerRadius(cornerPx, cornerPx)
                    )
                }

                // Light-mode outer hairline for crisp separation over pure white apps
                if (!isDark && backdropStyle == HudBackdropStyle.LIQUID_GLASS) {
                    val outerSt = 0.85.dp.toPx()
                    drawRoundRect(
                        color = Color.Black.copy(alpha = 0.13f),
                        topLeft = Offset(outerSt * 0.5f, outerSt * 0.5f),
                        size = Size((size.width - outerSt).coerceAtLeast(1f), (size.height - outerSt).coerceAtLeast(1f)),
                        cornerRadius = CornerRadius(cornerPx, cornerPx),
                        style = Stroke(width = outerSt)
                    )
                }

                // Crisp rim border (dual-arc Fresnel for Liquid Glass, tinted for Color, matte for Frosted)
                val st = (if (isRepositioning) spec.borderWidthDp + 0.7f else spec.borderWidthDp).dp.toPx()
                drawRoundRect(
                    brush = rimBrush,
                    topLeft = Offset(st * 0.5f, st * 0.5f),
                    size = Size((size.width - st).coerceAtLeast(1f), (size.height - st).coerceAtLeast(1f)),
                    cornerRadius = CornerRadius(cornerPx, cornerPx),
                    style = Stroke(width = st)
                )
            }
    }

    // Keep glyphs opaque while the control surfaces transmit backdrop colors.
    val neutralInk = when {
        isGlass && isDark -> Color.White
        isGlass && !isDark -> Color(0xFF11151E)
        else -> MaterialTheme.colorScheme.onSurface
    }
    val neutralPodBg = when {
        !isGlass -> MaterialTheme.colorScheme.surfaceContainerHighest
        backdropStyle == HudBackdropStyle.LIQUID_GLASS -> Color(GlassPod.Neutral.argb(isDark))
        isDark -> Color(0xE0202634)
        else -> Color(0xECFFFFFF)
    }
    val podBorderColor = when {
        !isGlass -> Color.Transparent
        isDark -> Color.White.copy(alpha = 0.18f)
        else -> Color.Black.copy(alpha = 0.08f)
    }

    val keepPodBg = when {
        !isGlass -> MaterialTheme.colorScheme.primaryContainer
        backdropStyle == HudBackdropStyle.LIQUID_GLASS -> Color(GlassPod.Keep.argb(isDark))
        isDark -> Color(0xE81C3B6E)
        else -> Color(0xF2DCE8FF)
    }
    val keepInk = when {
        !isGlass -> MaterialTheme.colorScheme.onPrimaryContainer
        isDark -> Color(0xFFD8E7FF)
        else -> Color(0xFF0B3D91)
    }

    val timerPodBg = when {
        !isGlass -> MaterialTheme.colorScheme.tertiaryContainer
        backdropStyle == HudBackdropStyle.LIQUID_GLASS -> Color(GlassPod.Timer.argb(isDark))
        isDark -> Color(0xE8573B08)
        else -> Color(0xF2FFF0CC)
    }
    val timerInk = when {
        !isGlass -> MaterialTheme.colorScheme.onTertiaryContainer
        isDark -> Color(0xFFFFD88A)
        else -> Color(0xFF8A4F00)
    }

    val deletePodBg = when {
        !isGlass -> MaterialTheme.colorScheme.errorContainer
        backdropStyle == HudBackdropStyle.LIQUID_GLASS -> Color(GlassPod.Delete.argb(isDark))
        isDark -> Color(0xE8631A1A)
        else -> Color(0xF2FFE0DE)
    }
    val deleteInk = when {
        !isGlass -> MaterialTheme.colorScheme.onErrorContainer
        isDark -> Color(0xFFFFB4AB)
        else -> Color(0xFFB31B1B)
    }

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = repositionScale
                scaleY = repositionScale
            }
            .then(surfaceModifier)
            .padding(pad)
    ) {
        val content: @Composable () -> Unit = {
            AnimatedContent(
                targetState = activeSlot,
                transitionSpec = {
                    ((fadeIn(tween(120)) + scaleIn(initialScale = 0.96f, animationSpec = spring(0.84f, 520f))) togetherWith
                        fadeOut(tween(80))).using(SizeTransform(clip = false))
                },
                label = "hud_slot"
            ) { slot ->
                when (slot) {
                    FloatingBarSlot.MAIN -> {
                        val pods: @Composable () -> Unit = {
                            HudActionPod(
                                iconRes = R.drawable.ic_hud_keep,
                                desc = "Keep",
                                bg = keepPodBg,
                                borderColor = podBorderColor,
                                tint = keepInk,
                                size = podSize,
                                iconSize = iconSize,
                                corner = podCorner,
                                onClick = onKeep,
                                interactive = interactive
                            )
                            HudActionPod(
                                iconRes = R.drawable.ic_hud_timer,
                                desc = "Timer",
                                bg = timerPodBg,
                                borderColor = podBorderColor,
                                tint = timerInk,
                                size = podSize,
                                iconSize = iconSize,
                                corner = podCorner,
                                onClick = onOpenTimer,
                                interactive = interactive
                            )
                            HudActionPod(
                                iconRes = R.drawable.ic_hud_edit,
                                desc = "Edit",
                                bg = neutralPodBg,
                                borderColor = podBorderColor,
                                tint = neutralInk,
                                size = podSize,
                                iconSize = iconSize,
                                corner = podCorner,
                                onClick = onEdit,
                                interactive = interactive
                            )
                            HudActionPod(
                                iconRes = R.drawable.ic_hud_copy,
                                desc = "Copy image",
                                bg = neutralPodBg,
                                borderColor = podBorderColor,
                                tint = neutralInk,
                                size = podSize,
                                iconSize = iconSize,
                                corner = podCorner,
                                onClick = onCopyImage,
                                interactive = interactive
                            )
                            HudActionPod(
                                iconRes = R.drawable.ic_hud_share,
                                desc = "Share",
                                bg = neutralPodBg,
                                borderColor = podBorderColor,
                                tint = neutralInk,
                                size = podSize,
                                iconSize = iconSize,
                                corner = podCorner,
                                onClick = onShare,
                                interactive = interactive
                            )
                            HudActionPod(
                                iconRes = R.drawable.ic_hud_delete,
                                desc = "Delete",
                                bg = deletePodBg,
                                borderColor = podBorderColor,
                                tint = deleteInk,
                                size = podSize,
                                iconSize = iconSize,
                                corner = podCorner,
                                onClick = onDelete,
                                interactive = interactive
                            )
                            HudActionPod(
                                iconRes = R.drawable.ic_hud_more,
                                desc = "More tools",
                                bg = neutralPodBg,
                                borderColor = podBorderColor,
                                tint = neutralInk,
                                size = podSize,
                                iconSize = iconSize,
                                corner = podCorner,
                                onClick = onOpenMore,
                                interactive = interactive
                            )
                        }
                        if (isVertical) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy((4f * scale).dp)
                            ) { pods() }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy((4f * scale).dp)
                            ) { pods() }
                        }
                    }

                    FloatingBarSlot.TIMER -> {
                        val presets = listOf(1L to "1m", 5L to "5m", 15L to "15m", 60L to "1h", 1440L to "24h")
                        val chips: @Composable () -> Unit = {
                            presets.forEach { (mins, label) ->
                                val highlighted = mins == defaultTimerMinutes
                                val chipShape = RoundedCornerShape(podCorner)
                                Box(
                                    modifier = Modifier
                                        .size(podSize)
                                        .clip(chipShape)
                                        .background(if (highlighted) keepPodBg else neutralPodBg)
                                        .then(
                                            if (podBorderColor != Color.Transparent) Modifier.border(0.75.dp, podBorderColor, chipShape)
                                            else Modifier
                                        )
                                        .clickable { onSelectTimerMinutes(mins) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        color = if (highlighted) keepInk else neutralInk,
                                        fontSize = (11.5f * scale).sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }
                            }
                            HudActionPod(
                                iconRes = R.drawable.ic_hud_back,
                                desc = "Back",
                                bg = neutralPodBg,
                                borderColor = podBorderColor,
                                tint = neutralInk,
                                size = podSize,
                                iconSize = iconSize,
                                corner = podCorner,
                                onClick = onBackToMain
                            )
                        }
                        if (isVertical) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy((5f * scale).dp)) { chips() }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((5f * scale).dp)) { chips() }
                        }
                    }

                    FloatingBarSlot.MORE -> {
                        val tools: @Composable () -> Unit = {
                            HudActionPod(R.drawable.ic_hud_ocr, "OCR Copy Text", neutralPodBg, podBorderColor, neutralInk, podSize, iconSize, podCorner, onRunOcr)
                            HudActionPod(R.drawable.ic_hud_pin, "Pin", neutralPodBg, podBorderColor, neutralInk, podSize, iconSize, podCorner, onPin)
                            HudActionPod(R.drawable.ic_hud_blur, "Redact", neutralPodBg, podBorderColor, neutralInk, podSize, iconSize, podCorner, onSmartRedact)
                            HudActionPod(R.drawable.ic_ui_flame, "Share & Burn", deletePodBg, podBorderColor, deleteInk, podSize, iconSize, podCorner, onShareAndBurn)
                            HudActionPod(R.drawable.ic_hud_reminder, "Remind", neutralPodBg, podBorderColor, neutralInk, podSize, iconSize, podCorner, onReminder)
                            HudActionPod(R.drawable.ic_hud_back, "Back", neutralPodBg, podBorderColor, neutralInk, podSize, iconSize, podCorner, onBackToMain)
                        }
                        if (isVertical) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy((5f * scale).dp)) { tools() }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((5f * scale).dp)) { tools() }
                        }
                    }

                    FloatingBarSlot.OCR_RESULT -> {
                        if (isVertical) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy((6f * scale).dp)
                            ) {
                                HudActionPod(R.drawable.ic_hud_check, "Copied", keepPodBg, podBorderColor, keepInk, podSize, iconSize, podCorner, onBackToMain)
                                HudActionPod(R.drawable.ic_hud_delete, "Delete", deletePodBg, podBorderColor, deleteInk, podSize, iconSize, podCorner, onDelete)
                            }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(horizontal = 4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(neutralPodBg)
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = ocrSummaryText,
                                        color = neutralInk,
                                        fontSize = (12.5f * scale).sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(deletePodBg)
                                        .clickable(onClick = onDelete)
                                        .padding(horizontal = 12.dp, vertical = 7.dp)
                                ) {
                                    Text("Delete", color = deleteInk, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    FloatingBarSlot.UNDO_TRASH -> {
                        if (isVertical) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy((6f * scale).dp)
                            ) {
                                HudActionPod(
                                    iconRes = R.drawable.ic_hud_undo,
                                    desc = "Undo delete",
                                    bg = keepPodBg,
                                    borderColor = podBorderColor,
                                    tint = keepInk,
                                    size = podSize,
                                    iconSize = iconSize,
                                    corner = podCorner,
                                    onClick = onUndoDelete
                                )
                            }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(horizontal = 6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(neutralPodBg)
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = "Deleted",
                                        color = neutralInk,
                                        fontSize = (12.5f * scale).sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(keepPodBg)
                                        .clickable(onClick = onUndoDelete)
                                        .padding(horizontal = 14.dp, vertical = 7.dp)
                                ) {
                                    Text("Undo", color = keepInk, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }

        val openSiteChip: @Composable () -> Unit = {
            AnimatedVisibility(
                visible = !actionableUrl.isNullOrBlank() && activeSlot == FloatingBarSlot.MAIN,
                enter = fadeIn(tween(160)) + expandVertically(animationSpec = tween(160)),
                exit = fadeOut(tween(110)) + shrinkVertically(animationSpec = tween(110))
            ) {
                val url = actionableUrl ?: return@AnimatedVisibility
                val cleanHost = remember(url) {
                    com.anyshot.app.service.OcrAndBarcodeEngine.extractCleanHost(url)
                }
                val chipShape = RoundedCornerShape(podCorner)
                Row(
                    modifier = Modifier
                        .clip(chipShape)
                        .background(keepPodBg)
                        .then(
                            if (podBorderColor != Color.Transparent) Modifier.border(0.75.dp, podBorderColor, chipShape)
                            else Modifier
                        )
                        .clickable { onOpenUrl(url) }
                        .padding(horizontal = (10f * scale).dp, vertical = (5f * scale).dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((5f * scale).dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_ui_arrow_diag),
                        contentDescription = "Open site",
                        tint = keepInk,
                        modifier = Modifier.size((13f * scale).dp)
                    )
                    Text(
                        text = cleanHost,
                        color = keepInk,
                        fontSize = (11.5f * scale).sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = (if (isVertical) 64f else 180f * scale).dp)
                    )
                }
            }
        }

        if (isVertical) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy((5f * scale).dp)
            ) {
                ThumbnailCountdownPreview(
                    thumbnail = thumbnail,
                    size = (34f * scale).dp,
                    cornerRadius = (10.5f * scale).dp,
                    progressProvider = countdownProgressProvider,
                    showCountdown = showCountdown,
                    isDark = isDark,
                    isGlassMode = isGlass,
                    onClick = onOpenViewer,
                    interactive = interactive
                )
                content()
                openSiteChip()
            }
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy((5f * scale).dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((6f * scale).dp)
                ) {
                    ThumbnailCountdownPreview(
                        thumbnail = thumbnail,
                        size = (34f * scale).dp,
                        cornerRadius = (10.5f * scale).dp,
                        progressProvider = countdownProgressProvider,
                        showCountdown = showCountdown,
                        isDark = isDark,
                        isGlassMode = isGlass,
                        onClick = onOpenViewer,
                        interactive = interactive
                    )
                    content()
                }
                openSiteChip()
            }
        }
    }
}

@Composable
private fun HudActionPod(
    @DrawableRes iconRes: Int,
    desc: String,
    bg: Color,
    borderColor: Color,
    tint: Color,
    size: Dp,
    iconSize: Dp,
    corner: Dp,
    onClick: () -> Unit,
    interactive: Boolean = true
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (interactive && pressed) 0.93f else 1f,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 760f),
        label = "hud_pod_press"
    )
    val pressHighlight = if (interactive && pressed) Color.White.copy(alpha = 0.16f) else Color.Transparent
    val shape = remember(corner) { RoundedCornerShape(corner) }

    Box(
        modifier = Modifier
            .size(size)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(shape)
            .background(bg)
            .then(
                if (borderColor != Color.Transparent) Modifier.border(0.75.dp, borderColor, shape)
                else Modifier
            )
            .background(pressHighlight)
            .then(
                if (interactive) {
                    Modifier.clickable(interactionSource = interaction, indication = null, onClick = onClick)
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = desc,
            tint = tint,
            modifier = Modifier.size(iconSize)
        )
    }
}
