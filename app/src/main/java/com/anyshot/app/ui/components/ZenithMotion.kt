package com.anyshot.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.anyshot.app.ui.components.LiquidGlass.liquidGlassSurface
import com.anyshot.app.ui.theme.LocalIsDarkTheme
import com.anyshot.app.ui.theme.LocalLiquidGlassEnabled
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Lightweight, low-overshoot Liquid Glass spring physics tokens.
 * Tuned for calm, fluid motion that settles rapidly (zero bouncy wobble, minimal GPU frames).
 */
object ZenithSprings {
    val ExpressiveFastSpatial = spring<Float>(dampingRatio = 0.82f, stiffness = 760f)
    val ExpressiveDefaultSpatial = spring<Float>(dampingRatio = 0.84f, stiffness = 460f)
    val ExpressiveSlowSpatial = spring<Float>(dampingRatio = 0.92f, stiffness = 340f)
    val ExpressiveIntOffset = spring<IntOffset>(dampingRatio = 0.84f, stiffness = 440f)
    val ExpressiveColor = spring<Color>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 600f)
}

private val SegmentedOuterShape = RoundedCornerShape(22.dp)
private val IconBadgeShape = RoundedCornerShape(14.dp)

enum class GroupedCardPosition {
    TOP,
    MIDDLE,
    BOTTOM,
    SINGLE
}

private val GroupedTopShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 8.dp, bottomEnd = 8.dp)
private val GroupedMiddleShape = RoundedCornerShape(8.dp)
private val GroupedBottomShape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 24.dp, bottomEnd = 24.dp)
private val GroupedSingleShape = RoundedCornerShape(24.dp)

fun groupedCardShape(position: GroupedCardPosition): RoundedCornerShape = when (position) {
    GroupedCardPosition.TOP -> GroupedTopShape
    GroupedCardPosition.MIDDLE -> GroupedMiddleShape
    GroupedCardPosition.BOTTOM -> GroupedBottomShape
    GroupedCardPosition.SINGLE -> GroupedSingleShape
}

/**
 * Zenith-style connected grouped card item.
 * Automatically upgrades to Tier-2 lightweight Liquid Glass (pure Brush + Fresnel rim,
 * zero RenderEffect blur cost) when App-wide Liquid Glass is enabled.
 */
@Composable
fun ExpressiveGroupedCard(
    position: GroupedCardPosition,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    horizontalPadding: Dp = 16.dp,
    verticalPadding: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = groupedCardShape(position)
    val glassOn = LocalLiquidGlassEnabled.current
    val darkOn = LocalIsDarkTheme.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlassSurface(
                enabled = glassOn,
                shape = shape,
                darkTheme = darkOn,
                fallbackColor = containerColor,
                fallbackBorder = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)
            )
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        content = content
    )
}

@Composable
fun ExpressiveIconBadge(
    @DrawableRes iconRes: Int,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(IconBadgeShape)
            .background(containerColor),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(iconSize)
        )
    }
}

@Composable
fun ExpressiveIconBadge(
    icon: ImageVector,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(IconBadgeShape)
            .background(containerColor),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(iconSize)
        )
    }
}

/**
 * Material 3 Expressive scalloped emblem drawn natively on Canvas.
 * Optional gentle rotation runs strictly in the GPU draw phase (`drawBehind`) with zero recompositions.
 */
@Composable
fun ExpressiveScallopBadge(
    containerColor: Color,
    modifier: Modifier = Modifier,
    lobes: Int = 8,
    amplitudeFraction: Float = 0.095f,
    animateSpin: Boolean = false,
    content: @Composable BoxScope.() -> Unit = {}
) {
    val spinState = if (animateSpin) {
        val transition = rememberInfiniteTransition(label = "scallop_spin")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 22_000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "scallop_deg"
        )
    } else {
        null
    }
    val path = remember { Path() }
    val cachedGeom = remember { FloatArray(4) } // width, height, lobes, amplitudeFraction

    Box(
        modifier = modifier.drawBehind {
            val w = size.width
            val h = size.height
            val cx = w * 0.5f
            val cy = h * 0.5f
            if (cachedGeom[0] != w || cachedGeom[1] != h ||
                cachedGeom[2] != lobes.toFloat() || cachedGeom[3] != amplitudeFraction
            ) {
                cachedGeom[0] = w
                cachedGeom[1] = h
                cachedGeom[2] = lobes.toFloat()
                cachedGeom[3] = amplitudeFraction
                val maxR = minOf(cx, cy)
                val baseR = maxR * (1f - amplitudeFraction)
                val amp = maxR * amplitudeFraction
                val steps = lobes * 12

                path.reset()
                for (i in 0..steps) {
                    val theta = (2.0 * PI * i) / steps
                    val r = baseR + amp * cos(lobes * theta).toFloat()
                    val x = cx + r * cos(theta).toFloat()
                    val y = cy + r * sin(theta).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
            }

            val deg = spinState?.value ?: 0f
            if (deg != 0f) {
                rotate(degrees = deg, pivot = Offset(cx, cy)) {
                    drawPath(path = path, color = containerColor)
                }
            } else {
                drawPath(path = path, color = containerColor)
            }
        },
        contentAlignment = Alignment.Center,
        content = content
    )
}

/**
 * Shape-morphing filter pill supporting optional `@DrawableRes` or `ImageVector`,
 * with lightweight Liquid Glass specular rim when App-wide Liquid Glass is active.
 */
@Composable
fun ExpressiveMorphChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes leadingIconRes: Int? = null,
    leadingIcon: ImageVector? = null,
    selectedContainerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    selectedContentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    unselectedContainerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    unselectedContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    val glassOn = LocalLiquidGlassEnabled.current
    val darkOn = LocalIsDarkTheme.current
    val resolvedUnselectedBg = if (glassOn) {
        if (darkOn) Color(0x26FFFFFF) else Color(0xCCFFFFFF)
    } else {
        unselectedContainerColor
    }
    val resolvedSelectedBg = if (glassOn) {
        selectedContainerColor.copy(alpha = if (darkOn) 0.82f else 0.90f)
    } else {
        selectedContainerColor
    }
    val glassRimColor = if (darkOn) Color.White.copy(alpha = 0.24f) else Color.Black.copy(alpha = 0.10f)

    val morphState = animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = ZenithSprings.ExpressiveFastSpatial,
        label = "chip_morph"
    )
    val bgColorState = animateColorAsState(
        targetValue = if (selected) resolvedSelectedBg else resolvedUnselectedBg,
        animationSpec = ZenithSprings.ExpressiveColor,
        label = "chip_bg"
    )
    val contentColor = if (selected) selectedContentColor else unselectedContentColor

    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 40.dp)
            .zenithBounceClickable(
                pressedScale = 0.95f,
                onClick = onClick
            )
            .drawBehind {
                val t = morphState.value.coerceIn(0f, 1f)
                val minR = 13.dp.toPx()
                val maxR = size.height * 0.5f
                val r = minR + (maxR - minR) * t
                drawRoundRect(
                    color = bgColorState.value,
                    cornerRadius = CornerRadius(r, r)
                )
                if (glassOn) {
                    val strokePx = 0.9.dp.toPx()
                    drawRoundRect(
                        color = glassRimColor,
                        topLeft = Offset(strokePx * 0.5f, strokePx * 0.5f),
                        size = Size((size.width - strokePx).coerceAtLeast(1f), (size.height - strokePx).coerceAtLeast(1f)),
                        cornerRadius = CornerRadius(r, r),
                        style = Stroke(width = strokePx)
                    )
                }
            }
            .padding(horizontal = 15.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (leadingIconRes != null) {
            Icon(
                painter = painterResource(leadingIconRes),
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(16.dp)
            )
        } else if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(16.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Zenith-style segmented progress pill bar drawn purely in `drawBehind`.
 */
@Composable
fun ExpressiveSegmentedProgressBar(
    firstFraction: Float,
    secondFraction: Float,
    firstColor: Color,
    secondColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier
) {
    val f1State = animateFloatAsState(
        targetValue = firstFraction.coerceIn(0f, 1f),
        animationSpec = ZenithSprings.ExpressiveSlowSpatial,
        label = "seg_f1"
    )
    val f2State = animateFloatAsState(
        targetValue = secondFraction.coerceIn(0f, 1f),
        animationSpec = ZenithSprings.ExpressiveSlowSpatial,
        label = "seg_f2"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(9.dp)
            .drawBehind {
                val r = size.height * 0.5f
                val gap = 4.dp.toPx()
                val totalW = size.width
                if (totalW <= 0f) return@drawBehind

                val f1 = f1State.value.coerceIn(0f, 1f)
                val f2 = f2State.value.coerceIn(0f, (1f - f1).coerceAtLeast(0f))
                val f3 = (1f - f1 - f2).coerceAtLeast(0f)

                var cursor = 0f
                fun drawSegment(frac: Float, color: Color, hasNext: Boolean) {
                    if (frac <= 0.01f) return
                    val segW = (totalW * frac - if (hasNext) gap else 0f).coerceAtLeast(size.height)
                    val clampedW = segW.coerceAtMost((totalW - cursor).coerceAtLeast(0f))
                    if (clampedW > 0f) {
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(cursor, 0f),
                            size = Size(clampedW, size.height),
                            cornerRadius = CornerRadius(r, r)
                        )
                        cursor += clampedW + gap
                    }
                }

                if (f1 + f2 <= 0.01f) {
                    drawRoundRect(
                        color = trackColor,
                        cornerRadius = CornerRadius(r, r)
                    )
                } else {
                    drawSegment(f1, firstColor, hasNext = f2 > 0.01f || f3 > 0.01f)
                    drawSegment(f2, secondColor, hasNext = f3 > 0.01f)
                    drawSegment(f3, trackColor, hasNext = false)
                }
            }
    )
}

private class ZenithSpringPressNode(
    var enabled: Boolean,
    var pressedScale: Float
) : Modifier.Node(), PointerInputModifierNode, LayoutModifierNode {

    private val scaleAnim = Animatable(1f)
    private var isPressed = false
    private var downPosition = Offset.Zero

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize
    ) {
        if (!enabled || pass != PointerEventPass.Main) return
        val changes = pointerEvent.changes
        if (changes.isEmpty()) return

        val first = changes[0]
        when {
            first.changedToDownIgnoreConsumed() && !first.isConsumed -> {
                if (!isPressed) {
                    isPressed = true
                    downPosition = first.position
                    coroutineScope.launch { scaleAnim.animateTo(pressedScale, ZenithSprings.ExpressiveFastSpatial) }
                }
            }
            first.changedToUpIgnoreConsumed() || first.isConsumed -> {
                releaseIfPressed()
            }
            isPressed -> {
                val dx = first.position.x - downPosition.x
                val dy = first.position.y - downPosition.y
                if (dx * dx + dy * dy > 256f) {
                    releaseIfPressed()
                }
            }
        }
    }

    override fun onCancelPointerInput() {
        releaseIfPressed()
    }

    private fun releaseIfPressed() {
        if (isPressed) {
            isPressed = false
            coroutineScope.launch { scaleAnim.animateTo(1f, ZenithSprings.ExpressiveFastSpatial) }
        }
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            val s = scaleAnim.value
            if (s == 1f) {
                placeable.place(0, 0)
            } else {
                placeable.placeWithLayer(0, 0) {
                    scaleX = s
                    scaleY = s
                }
            }
        }
    }
}

private data class ZenithSpringPressElement(
    val enabled: Boolean,
    val pressedScale: Float
) : ModifierNodeElement<ZenithSpringPressNode>() {
    override fun create() = ZenithSpringPressNode(enabled, pressedScale)
    override fun update(node: ZenithSpringPressNode) {
        node.enabled = enabled
        node.pressedScale = pressedScale
    }
    override fun InspectorInfo.inspectableProperties() {
        name = "zenithSpringPress"
        properties["enabled"] = enabled
        properties["pressedScale"] = pressedScale
    }
}

@Composable
fun Modifier.zenithBounceClickable(
    enabled: Boolean = true,
    pressedScale: Float = 0.96f,
    hapticType: HapticFeedbackType = HapticFeedbackType.TextHandleMove,
    onClick: () -> Unit
): Modifier {
    val haptic = LocalHapticFeedback.current
    return this
        .then(ZenithSpringPressElement(enabled = enabled, pressedScale = pressedScale))
        .clickable(
            interactionSource = null,
            indication = null,
            enabled = enabled,
            onClick = {
                haptic.performHapticFeedback(hapticType)
                onClick()
            }
        )
}

/**
 * Zero-recomposition sliding segmented control supporting optional `@DrawableRes` icons,
 * with Tier-2 Liquid Glass track & specular sliding pill when App-wide Liquid Glass is active.
 */
@Composable
fun <T> ZenithSlidingSegmentedControl(
    items: List<T>,
    selectedItem: T,
    onSelect: (T) -> Unit,
    labelProvider: (T) -> String,
    modifier: Modifier = Modifier,
    iconResProvider: ((T) -> Int?)? = null,
    testTagProvider: ((T) -> String)? = null,
    activeAccentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    height: Dp = 46.dp
) {
    val selectedIndex = items.indexOf(selectedItem).coerceAtLeast(0)
    val count = items.size.coerceAtLeast(1)
    val haptic = LocalHapticFeedback.current
    val glassOn = LocalLiquidGlassEnabled.current
    val darkOn = LocalIsDarkTheme.current
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val pillColor = if (glassOn) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (darkOn) 0.80f else 0.90f)
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val pillRimBrush = remember(darkOn) {
        if (darkOn) {
            Brush.linearGradient(listOf(Color(0x88FFFFFF), Color(0x20FFFFFF), Color(0x4CA8C7FA)))
        } else {
            Brush.linearGradient(listOf(Color(0xF0FFFFFF), Color(0x45FFFFFF), Color(0x5588B4F8)))
        }
    }
    val inactiveTextColor = MaterialTheme.colorScheme.onSurfaceVariant

    val animatedIndexState = animateFloatAsState(
        targetValue = selectedIndex.toFloat(),
        animationSpec = ZenithSprings.ExpressiveDefaultSpatial,
        label = "pill_idx"
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .liquidGlassSurface(
                enabled = glassOn,
                shape = SegmentedOuterShape,
                darkTheme = darkOn,
                fallbackColor = trackColor,
                fallbackBorder = Color.Transparent
            )
            .padding(4.dp)
            .drawBehind {
                val segWidth = size.width / count.toFloat()
                val pillX = (animatedIndexState.value * segWidth).coerceIn(0f, (size.width - segWidth).coerceAtLeast(0f))
                val radiusPx = (size.height * 0.5f)
                drawRoundRect(
                    color = pillColor,
                    topLeft = Offset(pillX, 0f),
                    size = Size(segWidth, size.height),
                    cornerRadius = CornerRadius(radiusPx, radiusPx)
                )
                if (glassOn) {
                    val strokePx = 0.9.dp.toPx()
                    drawRoundRect(
                        brush = pillRimBrush,
                        topLeft = Offset(pillX + strokePx * 0.5f, strokePx * 0.5f),
                        size = Size((segWidth - strokePx).coerceAtLeast(1f), (size.height - strokePx).coerceAtLeast(1f)),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                        style = Stroke(width = strokePx)
                    )
                }
            }
    ) {
        items.forEach { item ->
            val isSelected = item == selectedItem
            val textColor = if (isSelected) activeAccentColor else inactiveTextColor
            val iconRes = iconResProvider?.invoke(item)
            val tag = testTagProvider?.invoke(item)

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .then(if (tag != null) Modifier.testTag(tag) else Modifier)
                    .clickable(
                        interactionSource = null,
                        indication = null,
                        onClick = {
                            if (!isSelected) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(item)
                            }
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    if (iconRes != null) {
                        Icon(
                            painter = painterResource(iconRes),
                            contentDescription = null,
                            tint = textColor,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                    }
                    Text(
                        text = labelProvider(item),
                        style = MaterialTheme.typography.labelLarge,
                        color = textColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Single-node, draw-phase animated Material 3 Expressive switch.
 */
@Composable
fun ZenithExpressiveSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    activeColor: Color = MaterialTheme.colorScheme.primary
) {
    val haptic = LocalHapticFeedback.current
    val glassSwitch = LocalLiquidGlassEnabled.current
    val inactiveTrack = MaterialTheme.colorScheme.surfaceContainerHighest
    val inactiveBorder = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
    val activeThumb = MaterialTheme.colorScheme.onPrimary
    val inactiveThumb = MaterialTheme.colorScheme.outline

    val progressState = animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = ZenithSprings.ExpressiveFastSpatial,
        label = "sw_progress"
    )
    val checkPath = remember { Path() }

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 54.dp, minHeight = 48.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .clickable(
                enabled = enabled,
                interactionSource = null,
                indication = null,
                role = Role.Switch,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onCheckedChange(!checked)
                }
            )
            .drawBehind {
                val t = progressState.value.coerceIn(0f, 1f)
                val trackW = 54.dp.toPx()
                val trackH = 32.dp.toPx()
                val left = (size.width - trackW) * 0.5f
                val top = (size.height - trackH) * 0.5f
                val corner = trackH * 0.5f

                val trackColor = lerp(inactiveTrack, activeColor, t)
                val borderColor = lerp(inactiveBorder, activeColor, t)
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(left, top),
                    size = Size(trackW, trackH),
                    cornerRadius = CornerRadius(corner, corner)
                )
                drawRoundRect(
                    color = borderColor,
                    topLeft = Offset(left, top),
                    size = Size(trackW, trackH),
                    cornerRadius = CornerRadius(corner, corner),
                    style = Stroke(width = 1.5.dp.toPx())
                )

                if (glassSwitch) {
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            listOf(Color(0x54FFFFFF), Color.Transparent, Color(0x25B1D9FF)),
                            startY = top, endY = top + trackH
                        ),
                        topLeft = Offset(left, top), size = Size(trackW, trackH),
                        cornerRadius = CornerRadius(corner, corner)
                    )
                }
                val minR = 8.5.dp.toPx()
                val maxR = 12.dp.toPx()
                val thumbR = minR + (maxR - minR) * t
                val startCx = left + 16.dp.toPx()
                val endCx = left + trackW - 16.dp.toPx()
                val thumbCx = startCx + (endCx - startCx) * t
                val thumbCy = top + trackH * 0.5f

                drawCircle(
                    color = lerp(inactiveThumb, activeThumb, t),
                    radius = thumbR,
                    center = Offset(thumbCx, thumbCy)
                )

                if (glassSwitch) {
                    drawCircle(Color.White.copy(alpha = 0.52f), thumbR,
                        Offset(thumbCx, thumbCy), style = Stroke(1.dp.toPx()))
                }
                if (t > 0.35f) {
                    val alpha = ((t - 0.35f) / 0.65f).coerceIn(0f, 1f)
                    val s = 4.6.dp.toPx()
                    checkPath.reset()
                    checkPath.moveTo(thumbCx - s * 0.85f, thumbCy + s * 0.05f)
                    checkPath.lineTo(thumbCx - s * 0.15f, thumbCy + s * 0.72f)
                    checkPath.lineTo(thumbCx + s * 0.95f, thumbCy - s * 0.62f)
                    drawPath(
                        path = checkPath,
                        color = activeColor.copy(alpha = alpha),
                        style = Stroke(
                            width = 2.1.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }
            }
    )
}

@Composable
fun ZenithIconActionPod(
    @DrawableRes iconRes: Int,
    contentDescription: String,
    containerColor: Color,
    iconTint: Color,
    borderColor: Color = Color.Transparent,
    size: Dp = 48.dp,
    iconSize: Dp = 20.dp,
    cornerRadius: Dp = 16.dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .size(size)
            .zenithBounceClickable(
                pressedScale = 0.92f,
                onClick = onClick
            )
            .clip(shape)
            .background(containerColor)
            .then(
                if (borderColor != Color.Transparent) Modifier.border(1.dp, borderColor, shape)
                else Modifier
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = iconTint,
            modifier = Modifier.size(iconSize)
        )
    }
}
