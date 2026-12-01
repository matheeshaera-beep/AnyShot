package com.anyshot.app.ui.components

import android.graphics.Bitmap
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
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
 * Replaces the old separate bottom progress bar for a cleaner, tighter floating pill.
 */
@Composable
fun ThumbnailCountdownPreview(
    thumbnail: ImageBitmap?,
    size: Dp,
    cornerRadius: Dp,
    progress: Float,
    showCountdown: Boolean,
    isDark: Boolean,
    isGlassMode: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accentColor = MaterialTheme.colorScheme.primary
    val warningColor = Color(0xFFFF9F0A)
    val ringColor by animateColorAsState(
        targetValue = if (progress < 0.20f) warningColor else if (isGlassMode && isDark) Color.White else accentColor,
        animationSpec = tween(220),
        label = "thumb_ring_color"
    )
    val trackColor = if (isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.14f)
    val clampedProgress = progress.coerceIn(0f, 1f)
    val ringStroke = 2.4.dp
    val ringGap = 2.2.dp
    val outerCorner = cornerRadius + ringGap

    Box(
        modifier = modifier
            .size(size + ringGap * 2)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        // Rounded-rectangle perimeter progress ring starting at 12 o'clock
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
                    color = if (isDark) Color.White.copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.22f),
                    topLeft = Offset(left, top),
                    size = Size(right - left, bottom - top),
                    cornerRadius = CornerRadius(r, r),
                    style = Stroke(width = 0.9.dp.toPx())
                )
                return@Canvas
            }

            // Full subtle perimeter track
            drawRoundRect(
                color = trackColor,
                topLeft = Offset(left, top),
                size = Size(right - left, bottom - top),
                cornerRadius = CornerRadius(r, r),
                style = Stroke(width = strokePx)
            )

            // Build clockwise rounded-rect path starting at 12 o'clock top-center
            if (clampedProgress > 0.002f) {
                val midX = (left + right) * 0.5f
                val fullPath = Path().apply {
                    moveTo(midX, top)
                    lineTo(right - r, top)
                    arcTo(Rect(right - 2 * r, top, right, top + 2 * r), -90f, 90f, false)
                    lineTo(right, bottom - r)
                    arcTo(Rect(right - 2 * r, bottom - 2 * r, right, bottom), 0f, 90f, false)
                    lineTo(left + r, bottom)
                    arcTo(Rect(left, bottom - 2 * r, left + 2 * r, bottom), 90f, 90f, false)
                    lineTo(left, top + r)
                    arcTo(Rect(left, top, left + 2 * r, top + 2 * r), 180f, 90f, false)
                    close()
                }
                val pm = PathMeasure()
                pm.setPath(fullPath, false)
                val segPath = Path()
                pm.getSegment(0f, pm.length * clampedProgress, segPath, true)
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

        // Crisp clipped screenshot thumbnail inside the ring
        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(cornerRadius))
                .background(
                    if (thumbnail != null) Color.Transparent
                    else if (isGlassMode) Color.White.copy(alpha = if (isDark) 0.12f else 0.35f)
                    else MaterialTheme.colorScheme.surfaceContainerHighest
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
                    tint = if (isGlassMode && isDark) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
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
 * Uses the EXACT same LiquidGlass.kt AGSL optical engine & FloatingBarStyleSpec across all 4 styles:
 * - Liquid Glass (AGSL SDF bezel refraction + chromatic dispersion + dual-arc Fresnel rim)
 * - Frosted Glass (heavy matte blur + neutral milky veil)
 * - Color Frosted Glass (accent-tinted blur + luminous colored rim)
 * - Solid (crisp opaque Material 3 surface)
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
    countdownProgress: Float = 1f,
    showCountdown: Boolean = true,
    activeSlot: FloatingBarSlot = FloatingBarSlot.MAIN,
    defaultTimerMinutes: Long = 0L,
    ocrSummaryText: String = "Copied",
    isRepositioning: Boolean = false,
    onOpenViewer: () -> Unit = {},
    onKeep: () -> Unit = {},
    onOpenTimer: () -> Unit = {},
    onSelectTimerMinutes: (Long) -> Unit = {},
    onRunOcr: () -> Unit = {},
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
    val pad = (9f * scale).dp
    val podCorner = (15f * scale).dp
    val pillCorner = podCorner + pad
    val podSize = (40f * scale).dp
    val iconSize = (18.5f * scale).dp
    val pillShape = RoundedCornerShape(pillCorner)
    val isGlass = spec.useMonolithicTransparentPods

    val repositionScale by animateFloatAsState(
        targetValue = if (isRepositioning) 1.045f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 560f),
        label = "reposition_scale"
    )

    val screenBackdropImg = remember(screenBackdropBitmap) {
        screenBackdropBitmap?.asImageBitmap()
    }
    val overlayGlassLayer = rememberGraphicsLayer()

    // Base surface modifier: if inside Compose LiquidGlassBackdropHost (HudPositionPreviewScreen),
    // use liquidGlassChrome directly; if inside standalone WindowManager with a captured screen
    // bitmap, draw the exact screen-coordinate-aligned slice through the exact same AGSL shader!
    val hasComposeBackdrop = LocalLiquidGlassBackdrop.current != null
    val primaryColor = MaterialTheme.colorScheme.primary
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    val surfaceHigh = if (isDark) Color(0xFF141418) else MaterialTheme.colorScheme.surfaceContainerHigh
    val outlineColor = MaterialTheme.colorScheme.outlineVariant

    val surfaceModifier = if (hasComposeBackdrop || screenBackdropImg == null) {
        Modifier.liquidGlassChrome(
            style = backdropStyle,
            blurStrength = blurStrength,
            shape = pillShape,
            cornerRadius = pillCorner,
            darkTheme = isDark,
            solidColor = surfaceHigh,
            solidBorder = outlineColor,
            accentTintColor = primaryContainer
        )
    } else {
        Modifier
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

                // Draw screen-coordinate-aligned slice of the real captured screen into offscreen layer
                val bmpW = screenBackdropImg.width.coerceAtLeast(1)
                val bmpH = screenBackdropImg.height.coerceAtLeast(1)
                val sx = bmpW.toFloat() / screenWidthPx.coerceAtLeast(1).toFloat()
                val sy = bmpH.toFloat() / screenHeightPx.coerceAtLeast(1).toFloat()
                val srcLeft = (windowX * sx).roundToInt().coerceIn(0, bmpW - 1)
                val srcTop = (windowY * sy).roundToInt().coerceIn(0, bmpH - 1)
                val srcW = (size.width * sx).roundToInt().coerceIn(1, bmpW - srcLeft)
                val srcH = (size.height * sy).roundToInt().coerceIn(1, bmpH - srcTop)

                if (size.width > 1f && size.height > 1f) {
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
                        val effect = if (spec.useRefractionShader && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            LiquidGlass.buildLiquidGlassRenderEffect(
                                widthPx = size.width,
                                heightPx = size.height,
                                cornerRadiusPx = cornerPx,
                                blurRadiusPx = blurPx,
                                density = density,
                                spec = spec,
                                isDark = isDark
                            )
                        } else if (blurPx > 0.5f) {
                            android.graphics.RenderEffect.createBlurEffect(
                                blurPx, blurPx, android.graphics.Shader.TileMode.CLAMP
                            )
                        } else null
                        overlayGlassLayer.renderEffect = effect?.asComposeRenderEffect()
                    }
                    clipRect {
                        drawLayer(overlayGlassLayer)
                    }
                }

                // Style-specific optical tint veil
                val veilColor = when (backdropStyle) {
                    HudBackdropStyle.FROSTED -> if (isDark) Color(0xFF181A20).copy(alpha = spec.fillAlphaDark)
                    else Color(0xFFF4F5F8).copy(alpha = spec.fillAlphaLight)
                    HudBackdropStyle.TINTED -> primaryContainer.copy(
                        alpha = if (isDark) spec.fillAlphaDark else spec.fillAlphaLight
                    )
                    HudBackdropStyle.LIQUID_GLASS -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        Color.Transparent
                    } else if (isDark) {
                        Color(0xFF101622).copy(alpha = spec.fillAlphaDark)
                    } else {
                        Color.White.copy(alpha = spec.fillAlphaLight)
                    }
                    HudBackdropStyle.SOLID -> surfaceHigh
                }
                if (veilColor.alpha > 0f) {
                    drawRoundRect(color = veilColor, cornerRadius = CornerRadius(cornerPx, cornerPx))
                }

                // Light-mode outer hairline for pure-white separation
                if (!isDark && backdropStyle == HudBackdropStyle.LIQUID_GLASS) {
                    val outerSt = 0.85.dp.toPx()
                    drawRoundRect(
                        color = Color.Black.copy(alpha = 0.11f),
                        topLeft = Offset(outerSt * 0.5f, outerSt * 0.5f),
                        size = Size((size.width - outerSt).coerceAtLeast(1f), (size.height - outerSt).coerceAtLeast(1f)),
                        cornerRadius = CornerRadius(cornerPx, cornerPx),
                        style = Stroke(width = outerSt)
                    )
                }

                // Crisp rim border (dual-arc Fresnel for Liquid Glass, tinted for Color, matte for Frosted)
                val rimBrush = when (backdropStyle) {
                    HudBackdropStyle.LIQUID_GLASS -> if (isDark) {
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
                        listOf(primaryColor.copy(alpha = 0.65f), Color.White.copy(alpha = if (isDark) 0.25f else 0.55f))
                    )
                    HudBackdropStyle.FROSTED -> Brush.linearGradient(
                        listOf(Color.White.copy(alpha = if (isDark) 0.24f else 0.72f), Color.White.copy(alpha = if (isDark) 0.14f else 0.42f))
                    )
                    HudBackdropStyle.SOLID -> Brush.linearGradient(listOf(outlineColor, outlineColor))
                }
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

    val neutralInk = when {
        isGlass && isDark -> Color.White.copy(alpha = 0.94f)
        isGlass && !isDark -> Color(0xFF141821)
        else -> MaterialTheme.colorScheme.onSurface
    }
    val podTintAlpha = if (isGlass) spec.podTintAlpha else 1f
    val neutralPodBg = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHighest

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
                    (fadeIn(tween(130)) + scaleIn(initialScale = 0.94f, animationSpec = spring(0.8f, 600f))) togetherWith
                        fadeOut(tween(90))
                },
                label = "hud_slot"
            ) { slot ->
                when (slot) {
                    FloatingBarSlot.MAIN -> {
                        val pods: @Composable () -> Unit = {
                            HudActionPod(
                                iconRes = R.drawable.ic_hud_keep,
                                desc = "Keep",
                                bg = MaterialTheme.colorScheme.primaryContainer.copy(alpha = podTintAlpha),
                                tint = if (isGlass) (if (isDark) Color(0xFFA8C7FA) else MaterialTheme.colorScheme.primary) else MaterialTheme.colorScheme.onPrimaryContainer,
                                size = podSize,
                                iconSize = iconSize,
                                corner = podCorner,
                                onClick = onKeep
                            )
                            HudActionPod(
                                iconRes = R.drawable.ic_hud_timer,
                                desc = "Timer",
                                bg = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = podTintAlpha),
                                tint = if (isGlass) (if (isDark) Color(0xFFFFCA6A) else Color(0xFFB46900)) else MaterialTheme.colorScheme.onTertiaryContainer,
                                size = podSize,
                                iconSize = iconSize,
                                corner = podCorner,
                                onClick = onOpenTimer
                            )
                            HudActionPod(
                                iconRes = R.drawable.ic_hud_ocr,
                                desc = "OCR Copy Text",
                                bg = neutralPodBg,
                                tint = neutralInk,
                                size = podSize,
                                iconSize = iconSize,
                                corner = podCorner,
                                onClick = onRunOcr
                            )
                            HudActionPod(
                                iconRes = R.drawable.ic_hud_share,
                                desc = "Share",
                                bg = neutralPodBg,
                                tint = neutralInk,
                                size = podSize,
                                iconSize = iconSize,
                                corner = podCorner,
                                onClick = onShare
                            )
                            HudActionPod(
                                iconRes = R.drawable.ic_hud_delete,
                                desc = "Delete",
                                bg = MaterialTheme.colorScheme.errorContainer.copy(alpha = podTintAlpha),
                                tint = if (isGlass) (if (isDark) Color(0xFFFF8A80) else Color(0xFFD32F2F)) else MaterialTheme.colorScheme.onErrorContainer,
                                size = podSize,
                                iconSize = iconSize,
                                corner = podCorner,
                                onClick = onDelete
                            )
                            HudActionPod(
                                iconRes = R.drawable.ic_hud_more,
                                desc = "More tools",
                                bg = neutralPodBg,
                                tint = neutralInk.copy(alpha = 0.85f),
                                size = podSize,
                                iconSize = iconSize,
                                corner = podCorner,
                                onClick = onOpenMore
                            )
                        }
                        if (isVertical) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy((5f * scale).dp)
                            ) { pods() }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy((5f * scale).dp)
                            ) { pods() }
                        }
                    }

                    FloatingBarSlot.TIMER -> {
                        val presets = listOf(1L to "1m", 5L to "5m", 15L to "15m", 60L to "1h", 1440L to "24h")
                        val chips: @Composable () -> Unit = {
                            presets.forEach { (mins, label) ->
                                val highlighted = mins == defaultTimerMinutes
                                Box(
                                    modifier = Modifier
                                        .size(podSize)
                                        .clip(RoundedCornerShape(podCorner))
                                        .background(
                                            if (highlighted) MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isGlass) 0.45f else 1f)
                                            else neutralPodBg
                                        )
                                        .clickable { onSelectTimerMinutes(mins) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        color = if (highlighted) MaterialTheme.colorScheme.primary else neutralInk,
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
                            HudActionPod(R.drawable.ic_hud_pin, "Pin", neutralPodBg, neutralInk, podSize, iconSize, podCorner, onPin)
                            HudActionPod(R.drawable.ic_hud_edit, "Edit", neutralPodBg, neutralInk, podSize, iconSize, podCorner, onEdit)
                            HudActionPod(R.drawable.ic_hud_blur, "Redact", neutralPodBg, neutralInk, podSize, iconSize, podCorner, onSmartRedact)
                            HudActionPod(R.drawable.ic_ui_flame, "Share & Burn", MaterialTheme.colorScheme.errorContainer.copy(alpha = podTintAlpha), if (isGlass) Color(0xFFFF8A80) else MaterialTheme.colorScheme.onErrorContainer, podSize, iconSize, podCorner, onShareAndBurn)
                            HudActionPod(R.drawable.ic_hud_reminder, "Remind", neutralPodBg, neutralInk, podSize, iconSize, podCorner, onReminder)
                            HudActionPod(R.drawable.ic_hud_back, "Back", neutralPodBg, neutralInk, podSize, iconSize, podCorner, onBackToMain)
                        }
                        if (isVertical) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy((5f * scale).dp)) { tools() }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((5f * scale).dp)) { tools() }
                        }
                    }

                    FloatingBarSlot.OCR_RESULT -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(horizontal = 4.dp)
                        ) {
                            Text(
                                text = ocrSummaryText,
                                color = neutralInk,
                                fontSize = (12.5f * scale).sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = if (isGlass) 0.55f else 1f))
                                    .clickable(onClick = onDelete)
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                            ) {
                                Text("Delete", color = MaterialTheme.colorScheme.onErrorContainer, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    FloatingBarSlot.UNDO_TRASH -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(horizontal = 6.dp)
                        ) {
                            Text(
                                text = "Deleted",
                                color = neutralInk,
                                fontSize = (12.5f * scale).sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isGlass) 0.65f else 1f))
                                    .clickable(onClick = onUndoDelete)
                                    .padding(horizontal = 14.dp, vertical = 7.dp)
                            ) {
                                Text("Undo", color = MaterialTheme.colorScheme.onPrimaryContainer, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        if (isVertical) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy((6f * scale).dp)
            ) {
                ThumbnailCountdownPreview(
                    thumbnail = thumbnail,
                    size = (38f * scale).dp,
                    cornerRadius = (12f * scale).dp,
                    progress = countdownProgress,
                    showCountdown = showCountdown,
                    isDark = isDark,
                    isGlassMode = isGlass,
                    onClick = onOpenViewer
                )
                content()
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((7f * scale).dp)
            ) {
                ThumbnailCountdownPreview(
                    thumbnail = thumbnail,
                    size = (38f * scale).dp,
                    cornerRadius = (12f * scale).dp,
                    progress = countdownProgress,
                    showCountdown = showCountdown,
                    isDark = isDark,
                    isGlassMode = isGlass,
                    onClick = onOpenViewer
                )
                content()
            }
        }
    }
}

@Composable
private fun HudActionPod(
    @DrawableRes iconRes: Int,
    desc: String,
    bg: Color,
    tint: Color,
    size: Dp,
    iconSize: Dp,
    corner: Dp,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.90f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 1400f),
        label = "hud_pod_press"
    )
    val pressHighlight = if (pressed) Color.White.copy(alpha = 0.16f) else Color.Transparent

    Box(
        modifier = Modifier
            .size(size)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(RoundedCornerShape(corner))
            .background(bg)
            .background(pressHighlight)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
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
