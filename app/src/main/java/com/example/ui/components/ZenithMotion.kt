package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 120Hz GPU-accelerated Zenith Expressive Spring Motion System.
 * All sliding pills, press rebounds, and reveals animate via GPU RenderNode transforms
 * (graphicsLayer translationX/translationY/scale/alpha) with zero per-frame relayout.
 */
object ZenithSprings {
    val SpatialBouncy = spring<IntOffset>(
        dampingRatio = 0.72f,
        stiffness = 460f
    )
    val DpBouncy = spring<Dp>(
        dampingRatio = 0.70f,
        stiffness = 480f
    )
    val FloatBouncy = spring<Float>(
        dampingRatio = 0.62f,
        stiffness = 520f
    )
    val FloatPillGlide = spring<Float>(
        dampingRatio = 0.72f,
        stiffness = 460f
    )
    val FloatGentle = spring<Float>(
        dampingRatio = 0.84f,
        stiffness = 380f
    )
    val ColorSmooth = spring<Color>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 440f
    )
}

/**
 * Tactile spring compression & rebound via GPU graphicsLayer (0 layout invalidation).
 */
fun Modifier.zenithBounceClickable(
    enabled: Boolean = true,
    pressedScale: Float = 0.93f,
    hapticEnabled: Boolean = true,
    hapticType: HapticFeedbackType = HapticFeedbackType.TextHandleMove,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) pressedScale else 1f,
        animationSpec = ZenithSprings.FloatBouncy,
        label = "zenith_scale"
    )

    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onClick = {
                if (hapticEnabled) {
                    haptic.performHapticFeedback(hapticType)
                }
                onClick()
            }
        )
}

/**
 * Shared-axis horizontal expressive tab transition tuned for 120Hz smoothness.
 */
fun zenithTabTransition(forward: Boolean): ContentTransform {
    val enter = slideInHorizontally(
        animationSpec = ZenithSprings.SpatialBouncy,
        initialOffsetX = { fullWidth -> if (forward) fullWidth / 6 else -fullWidth / 6 }
    ) + scaleIn(
        initialScale = 0.97f,
        animationSpec = ZenithSprings.FloatGentle
    ) + fadeIn(animationSpec = ZenithSprings.FloatGentle)

    val exit = slideOutHorizontally(
        animationSpec = ZenithSprings.SpatialBouncy,
        targetOffsetX = { fullWidth -> if (forward) -fullWidth / 7 else fullWidth / 7 }
    ) + scaleOut(
        targetScale = 0.975f,
        animationSpec = ZenithSprings.FloatGentle
    ) + fadeOut(animationSpec = ZenithSprings.FloatGentle)

    return ContentTransform(
        targetContentEnter = enter,
        initialContentExit = exit,
        sizeTransform = SizeTransform(clip = false)
    )
}

/**
 * One-shot GPU staggered entrance reveal (zero idle frame cost once settled).
 */
@Composable
fun ZenithStaggeredReveal(
    index: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val progress = remember { Animatable(0f) }
    val offsetPx = remember { Animatable(22f) }

    LaunchedEffect(Unit) {
        delay((index * 36L).coerceAtMost(180L))
        launch { progress.animateTo(1f, ZenithSprings.FloatGentle) }
        launch { offsetPx.animateTo(0f, ZenithSprings.FloatPillGlide) }
    }

    Box(
        modifier = modifier.graphicsLayer {
            val p = progress.value
            alpha = p.coerceIn(0f, 1f)
            translationY = offsetPx.value
            val s = 0.97f + (0.03f * p)
            scaleX = s
            scaleY = s
        }
    ) {
        content()
    }
}

/**
 * Subtle live status pulse that runs strictly when active (0 GPU ticks when idle).
 */
@Composable
fun ZenithPulsingDot(
    color: Color,
    isLive: Boolean,
    size: Dp = 7.dp,
    modifier: Modifier = Modifier
) {
    val activeColor by animateColorAsState(
        targetValue = color,
        animationSpec = ZenithSprings.ColorSmooth,
        label = "dot_color"
    )

    if (!isLive) {
        Box(
            modifier = modifier
                .size(size)
                .background(activeColor, CircleShape)
        )
        return
    }

    val infiniteTransition = rememberInfiniteTransition(label = "live_dot")
    val haloScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 2.1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "dot_scale"
    )
    val haloAlpha by infiniteTransition.animateFloat(
        initialValue = 0.50f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "dot_alpha"
    )

    Box(
        modifier = modifier.size(size * 2f),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .graphicsLayer {
                    scaleX = haloScale
                    scaleY = haloScale
                    alpha = haloAlpha
                }
                .background(activeColor, CircleShape)
        )
        Box(
            modifier = Modifier
                .size(size)
                .background(activeColor, CircleShape)
        )
    }
}

/**
 * Rolling odometer counter for stats & counts.
 */
@Composable
fun ZenithRollingText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier
) {
    AnimatedContent(
        targetState = text,
        transitionSpec = {
            (slideInVertically(ZenithSprings.SpatialBouncy) { it / 2 } + fadeIn(ZenithSprings.FloatGentle)) togetherWith
                (slideOutVertically(ZenithSprings.SpatialBouncy) { -it / 2 } + fadeOut(ZenithSprings.FloatGentle))
        },
        label = "rolling_text",
        modifier = modifier
    ) { target ->
        Text(text = target, style = style, color = color, maxLines = 1)
    }
}

/**
 * 120fps GPU-gliding segmented pill selector.
 * Uses graphicsLayer translationX so switching options never triggers layout passes.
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
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(4.dp)
    ) {
        val count = items.size.coerceAtLeast(1)
        val segmentWidth = maxWidth / count
        val targetOffsetPx = with(density) { (segmentWidth * selectedIndex).toPx() }
        val animatedOffsetPx by animateFloatAsState(
            targetValue = targetOffsetPx,
            animationSpec = ZenithSprings.FloatPillGlide,
            label = "pill_tx"
        )

        // Pure GPU-translated floating pill
        Surface(
            modifier = Modifier
                .width(segmentWidth)
                .fillMaxHeight()
                .graphicsLayer { translationX = animatedOffsetPx },
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 1.dp
        ) {}

        Row(modifier = Modifier.fillMaxSize()) {
            items.forEach { item ->
                val isSelected = item == selectedItem
                val textColor by animateColorAsState(
                    targetValue = if (isSelected) activeAccentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = ZenithSprings.ColorSmooth,
                    label = "seg_color"
                )
                val itemScale by animateFloatAsState(
                    targetValue = if (isSelected) 1.02f else 0.98f,
                    animationSpec = ZenithSprings.FloatBouncy,
                    label = "seg_scale"
                )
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
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .graphicsLayer {
                                scaleX = itemScale
                                scaleY = itemScale
                            },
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
 * Material 3 Expressive Switch with GPU-translated bouncy thumb, press stretch, and check morph.
 */
@Composable
fun ZenithExpressiveSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    hapticsEnabled: Boolean = true,
    activeColor: Color = MaterialTheme.colorScheme.primary
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val trackColor by animateColorAsState(
        targetValue = if (checked) activeColor else MaterialTheme.colorScheme.surfaceVariant,
        animationSpec = ZenithSprings.ColorSmooth,
        label = "sw_track"
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) activeColor else MaterialTheme.colorScheme.outlineVariant,
        animationSpec = ZenithSprings.ColorSmooth,
        label = "sw_border"
    )
    val thumbSize by animateDpAsState(
        targetValue = if (checked) 24.dp else 18.dp,
        animationSpec = ZenithSprings.DpBouncy,
        label = "sw_thumb_size"
    )
    val thumbWidth by animateDpAsState(
        targetValue = if (isPressed) thumbSize + 5.dp else thumbSize,
        animationSpec = ZenithSprings.DpBouncy,
        label = "sw_thumb_width"
    )
    val targetThumbX = with(density) {
        (if (checked) (52.dp - thumbWidth - 4.dp) else 6.dp).toPx()
    }
    val thumbTx by animateFloatAsState(
        targetValue = targetThumbX,
        animationSpec = ZenithSprings.FloatPillGlide,
        label = "sw_thumb_tx"
    )
    val thumbColor by animateColorAsState(
        targetValue = if (checked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = ZenithSprings.ColorSmooth,
        label = "sw_thumb_color"
    )

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 52.dp, minHeight = 48.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Switch,
                onClick = {
                    if (hapticsEnabled) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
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
                    .graphicsLayer { translationX = thumbTx }
                    .width(thumbWidth)
                    .height(thumbSize)
                    .clip(CircleShape)
                    .background(thumbColor),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = checked,
                    transitionSpec = {
                        (scaleIn(ZenithSprings.FloatBouncy) + fadeIn(ZenithSprings.FloatGentle)) togetherWith
                            (scaleOut(ZenithSprings.FloatGentle) + fadeOut(ZenithSprings.FloatGentle))
                    },
                    label = "sw_check"
                ) { isOn ->
                    if (isOn) {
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
}

/**
 * Pure icon-only tactile pod with expressive press corner morph & GPU spring rebound.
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
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current

    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.87f else 1f,
        animationSpec = ZenithSprings.FloatBouncy,
        label = "pod_scale"
    )
    val morphedCorner by animateDpAsState(
        targetValue = if (isPressed) (cornerRadius + 8.dp).coerceAtMost(size / 2) else cornerRadius,
        animationSpec = ZenithSprings.DpBouncy,
        label = "pod_corner"
    )
    val animContainer by animateColorAsState(
        targetValue = containerColor,
        animationSpec = ZenithSprings.ColorSmooth,
        label = "pod_bg"
    )
    val animTint by animateColorAsState(
        targetValue = iconTint,
        animationSpec = ZenithSprings.ColorSmooth,
        label = "pod_tint"
    )
    val shape = RoundedCornerShape(morphedCorner)

    Surface(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    if (hapticEnabled) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    onClick()
                }
            ),
        shape = shape,
        color = animContainer,
        border = if (borderColor != Color.Transparent) BorderStroke(1.dp, borderColor) else null
    ) {
        Box(contentAlignment = Alignment.Center) {
            AnimatedContent(
                targetState = icon,
                transitionSpec = {
                    (scaleIn(ZenithSprings.FloatBouncy, initialScale = 0.6f) + fadeIn(ZenithSprings.FloatGentle)) togetherWith
                        (scaleOut(ZenithSprings.FloatGentle, targetScale = 0.6f) + fadeOut(ZenithSprings.FloatGentle))
                },
                label = "pod_icon"
            ) { targetIcon ->
                Icon(
                    imageVector = targetIcon,
                    contentDescription = contentDescription,
                    tint = animTint,
                    modifier = Modifier.size(iconSize)
                )
            }
        }
    }
}
