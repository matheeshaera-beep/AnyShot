package com.example.ui.components

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * 120Hz GPU-accelerated Zenith Expressive Spring Motion System.
 * Zero Modifier.composed, zero BoxWithConstraints subcomposition, and zero idle frame churn.
 */
object ZenithSprings {
    val SpatialBouncy = spring<IntOffset>(
        dampingRatio = 0.74f,
        stiffness = 480f
    )
    val FloatBouncy = spring<Float>(
        dampingRatio = 0.62f,
        stiffness = 540f
    )
    val FloatPillGlide = spring<Float>(
        dampingRatio = 0.74f,
        stiffness = 480f
    )
    val FloatGentle = spring<Float>(
        dampingRatio = 0.86f,
        stiffness = 420f
    )
    val ColorSmooth = spring<Color>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 460f
    )
}

/**
 * Zero-recomposition Modifier.Node implementing GPU layer spring press & release.
 * Animates directly in the RenderNode layer via placeWithLayer with zero Compose recompositions.
 */
private class ZenithSpringPressNode(
    var enabled: Boolean,
    var pressedScale: Float
) : Modifier.Node(), PointerInputModifierNode, LayoutModifierNode {

    private val scaleAnim = Animatable(1f)
    private var isPressed = false

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize
    ) {
        if (!enabled || pass != PointerEventPass.Initial) return
        val changes = pointerEvent.changes
        if (changes.isEmpty()) return

        val first = changes[0]
        when {
            first.changedToDownIgnoreConsumed() -> {
                if (!isPressed) {
                    isPressed = true
                    coroutineScope.launch {
                        scaleAnim.animateTo(pressedScale, ZenithSprings.FloatBouncy)
                    }
                }
            }
            first.changedToUpIgnoreConsumed() || first.isConsumed -> {
                if (isPressed) {
                    isPressed = false
                    coroutineScope.launch {
                        scaleAnim.animateTo(1f, ZenithSprings.FloatBouncy)
                    }
                }
            }
        }
    }

    override fun onCancelPointerInput() {
        if (isPressed) {
            isPressed = false
            coroutineScope.launch {
                scaleAnim.animateTo(1f, ZenithSprings.FloatBouncy)
            }
        }
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                val s = scaleAnim.value
                scaleX = s
                scaleY = s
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

/**
 * Tactile spring compression & rebound using pure Modifier.Node (zero Modifier.composed, zero recompositions).
 */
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
 * 120fps GPU-gliding segmented pill selector without BoxWithConstraints or shadow passes.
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
    val density = LocalDensity.current
    var innerWidthPx by remember { mutableIntStateOf(0) }

    val segmentWidthPx = if (innerWidthPx > 0) innerWidthPx.toFloat() / count else 0f
    val segmentWidthDp = with(density) { segmentWidthPx.toDp() }
    val targetOffsetPx = segmentWidthPx * selectedIndex
    val animatedOffsetPx by animateFloatAsState(
        targetValue = targetOffsetPx,
        animationSpec = ZenithSprings.FloatPillGlide,
        label = "pill_tx"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(4.dp)
            .onSizeChanged { innerWidthPx = it.width }
    ) {
        if (innerWidthPx > 0) {
            Box(
                modifier = Modifier
                    .width(segmentWidthDp)
                    .fillMaxHeight()
                    .graphicsLayer { translationX = animatedOffsetPx }
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surface)
            )
        }

        Row(modifier = Modifier.fillMaxSize()) {
            items.forEach { item ->
                val isSelected = item == selectedItem
                val textColor = if (isSelected) activeAccentColor else MaterialTheme.colorScheme.onSurfaceVariant
                val icon = iconProvider?.invoke(item)
                val tag = testTagProvider?.invoke(item)

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .then(if (tag != null) Modifier.testTag(tag) else Modifier)
                        .zenithBounceClickable(
                            pressedScale = 0.94f,
                            hapticEnabled = hapticsEnabled,
                            onClick = { onSelect(item) }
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
}

/**
 * Pure GPU-animated Material 3 Expressive Switch (zero per-frame width/height relayouts).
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
    val density = LocalDensity.current

    val trackColor by animateColorAsState(
        targetValue = if (checked) activeColor else MaterialTheme.colorScheme.surfaceVariant,
        animationSpec = ZenithSprings.ColorSmooth,
        label = "sw_track"
    )
    val borderColor = if (checked) activeColor else MaterialTheme.colorScheme.outlineVariant
    val thumbScale by animateFloatAsState(
        targetValue = if (checked) 1f else 0.76f,
        animationSpec = ZenithSprings.FloatBouncy,
        label = "sw_thumb_scale"
    )
    val targetThumbX = with(density) { (if (checked) 24.dp else 4.dp).toPx() }
    val thumbTx by animateFloatAsState(
        targetValue = targetThumbX,
        animationSpec = ZenithSprings.FloatPillGlide,
        label = "sw_thumb_tx"
    )
    val thumbColor = if (checked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant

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
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(52.dp)
                .height(32.dp)
                .clip(CircleShape)
                .background(trackColor)
                .border(1.dp, borderColor, CircleShape),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .graphicsLayer {
                        translationX = thumbTx
                        scaleX = thumbScale
                        scaleY = thumbScale
                    }
                    .clip(CircleShape)
                    .background(thumbColor),
                contentAlignment = Alignment.Center
            ) {
                if (checked) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = activeColor,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

/**
 * Ultra-lightweight pure icon-only tactile pod with zero-recomposition GPU spring bounce.
 */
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
