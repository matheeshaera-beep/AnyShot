package com.anyshot.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

object ZenithSprings {
    val SpatialBouncy = spring<IntOffset>(dampingRatio = 0.74f, stiffness = 480f)
    val FloatBouncy = spring<Float>(dampingRatio = 0.62f, stiffness = 540f)
    val FloatPillGlide = spring<Float>(dampingRatio = 0.78f, stiffness = 520f)
    val FloatGentle = spring<Float>(dampingRatio = 0.86f, stiffness = 420f)
    val ColorSmooth = spring<Color>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 460f)
}

private val SegmentedOuterShape = RoundedCornerShape(16.dp)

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
                    coroutineScope.launch { scaleAnim.animateTo(pressedScale, ZenithSprings.FloatBouncy) }
                }
            }
            first.changedToUpIgnoreConsumed() || first.isConsumed -> {
                releaseIfPressed()
            }
            isPressed -> {
                // Cancel spring press immediately when user starts dragging to scroll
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
            coroutineScope.launch { scaleAnim.animateTo(1f, ZenithSprings.FloatBouncy) }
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
                // Avoid allocating an idle GPU RenderNode graphicsLayer while scrolling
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
    pressedScale: Float = 0.93f,
    hapticEnabled: Boolean = true,
    hapticType: HapticFeedbackType = HapticFeedbackType.TextHandleMove,
    onClick: () -> Unit
): Modifier {
    val haptic = if (hapticEnabled) LocalHapticFeedback.current else null
    return this
        .then(ZenithSpringPressElement(enabled = enabled, pressedScale = pressedScale))
        .clickable(
            interactionSource = null,
            indication = null,
            enabled = enabled,
            onClick = {
                haptic?.performHapticFeedback(hapticType)
                onClick()
            }
        )
}

/**
 * Zero-recomposition sliding segmented control:
 * Computes segment width and animates the pill purely in the GPU draw phase (`drawBehind`),
 * avoiding `onSizeChanged` second-pass layout jank and scroll-in slide animations.
 */
@Composable
fun <T> ZenithSlidingSegmentedControl(
    items: List<T>,
    selectedItem: T,
    onSelect: (T) -> Unit,
    labelProvider: (T) -> String,
    modifier: Modifier = Modifier,
    iconProvider: ((T) -> ImageVector?)? = null,
    testTagProvider: ((T) -> String)? = null,
    activeAccentColor: Color = MaterialTheme.colorScheme.primary,
    height: Dp = 44.dp,
    hapticsEnabled: Boolean = true
) {
    val selectedIndex = items.indexOf(selectedItem).coerceAtLeast(0)
    val count = items.size.coerceAtLeast(1)
    val haptic = if (hapticsEnabled) LocalHapticFeedback.current else null
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val pillColor = MaterialTheme.colorScheme.surface
    val inactiveTextColor = MaterialTheme.colorScheme.onSurfaceVariant

    // Keep as State<Float> so animation ticks only invalidate drawBehind, never recomposition.
    val animatedIndexState = animateFloatAsState(
        targetValue = selectedIndex.toFloat(),
        animationSpec = ZenithSprings.FloatPillGlide,
        label = "pill_idx"
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(SegmentedOuterShape)
            .background(trackColor)
            .padding(4.dp)
            .drawBehind {
                val segWidth = size.width / count.toFloat()
                val pillX = (animatedIndexState.value * segWidth).coerceIn(0f, (size.width - segWidth).coerceAtLeast(0f))
                val radiusPx = 12.dp.toPx()
                drawRoundRect(
                    color = pillColor,
                    topLeft = Offset(pillX, 0f),
                    size = Size(segWidth, size.height),
                    cornerRadius = CornerRadius(radiusPx, radiusPx)
                )
            }
    ) {
        items.forEach { item ->
            val isSelected = item == selectedItem
            val textColor = if (isSelected) activeAccentColor else inactiveTextColor
            val icon = iconProvider?.invoke(item)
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
                                haptic?.performHapticFeedback(HapticFeedbackType.TextHandleMove)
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
                    if (icon != null) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = textColor,
                            modifier = Modifier.size(15.dp)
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
 * Single-node, draw-phase animated M3-style expressive switch.
 * Uses 1 layout node and 1 Float animation read exclusively in `drawBehind`
 * for locked 120Hz scrolling with zero recompositions during toggle animations.
 */
@Composable
fun ZenithExpressiveSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    hapticsEnabled: Boolean = true,
    activeColor: Color = MaterialTheme.colorScheme.primary
) {
    val haptic = if (hapticsEnabled) LocalHapticFeedback.current else null
    val inactiveTrack = MaterialTheme.colorScheme.surfaceVariant
    val inactiveBorder = MaterialTheme.colorScheme.outlineVariant
    val activeThumb = MaterialTheme.colorScheme.onPrimary
    val inactiveThumb = MaterialTheme.colorScheme.onSurfaceVariant

    val progressState = animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = ZenithSprings.FloatPillGlide,
        label = "sw_progress"
    )
    val checkPath = remember { Path() }

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 52.dp, minHeight = 48.dp)
            .clickable(
                interactionSource = null,
                indication = null,
                role = Role.Switch,
                onClick = {
                    haptic?.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onCheckedChange(!checked)
                }
            )
            .drawBehind {
                val t = progressState.value.coerceIn(0f, 1f)
                val trackW = 52.dp.toPx()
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
                    style = Stroke(width = 1.dp.toPx())
                )

                val minR = 9.dp.toPx()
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

                if (t > 0.35f) {
                    val alpha = ((t - 0.35f) / 0.65f).coerceIn(0f, 1f)
                    val s = 4.5.dp.toPx()
                    checkPath.reset()
                    checkPath.moveTo(thumbCx - s * 0.85f, thumbCy + s * 0.05f)
                    checkPath.lineTo(thumbCx - s * 0.15f, thumbCy + s * 0.72f)
                    checkPath.lineTo(thumbCx + s * 0.95f, thumbCy - s * 0.62f)
                    drawPath(
                        path = checkPath,
                        color = activeColor.copy(alpha = alpha),
                        style = Stroke(
                            width = 2.dp.toPx(),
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
    icon: ImageVector,
    contentDescription: String,
    containerColor: Color,
    iconTint: Color,
    borderColor: Color = Color.Transparent,
    size: Dp = 46.dp,
    iconSize: Dp = 20.dp,
    cornerRadius: Dp = 15.dp,
    hapticEnabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .size(size)
            .zenithBounceClickable(
                pressedScale = 0.86f,
                hapticEnabled = hapticEnabled,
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
            imageVector = icon,
            contentDescription = contentDescription,
            tint = iconTint,
            modifier = Modifier.size(iconSize)
        )
    }
}
