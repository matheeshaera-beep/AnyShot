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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.ui.theme.DarkroomTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Zenith-inspired Material 3 Expressive Spring Motion System.
 * Organic overshoot, shape morphing, sliding spring pills, and tactile press compression.
 */
object ZenithSprings {
    val SpatialBouncy = spring<IntOffset>(
        dampingRatio = 0.72f,
        stiffness = Spring.StiffnessMediumLow
    )
    val DpBouncy = spring<Dp>(
        dampingRatio = 0.68f,
        stiffness = Spring.StiffnessMedium
    )
    val DpSnappy = spring<Dp>(
        dampingRatio = 0.78f,
        stiffness = Spring.StiffnessMedium
    )
    val FloatBouncy = spring<Float>(
        dampingRatio = 0.58f,
        stiffness = Spring.StiffnessMedium
    )
    val FloatGentle = spring<Float>(
        dampingRatio = 0.80f,
        stiffness = Spring.StiffnessMediumLow
    )
    val SnappyFloat = spring<Float>(
        dampingRatio = 0.72f,
        stiffness = Spring.StiffnessMedium
    )
    val ColorSmooth = spring<Color>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow
    )
}

/**
 * Expressive bouncy press-scale interaction inspired by Zenith.
 * Smoothly compresses on touch-down and rebounds with spring overshoot on release.
 */
fun Modifier.zenithBounceClickable(
    enabled: Boolean = true,
    pressedScale: Float = 0.92f,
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
        label = "zenith_press_scale"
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
 * Directional horizontal expressive tab transition (shared-axis slide + subtle scale + fade).
 */
fun zenithTabTransition(forward: Boolean): ContentTransform {
    val enter = slideInHorizontally(
        animationSpec = ZenithSprings.SpatialBouncy,
        initialOffsetX = { fullWidth -> if (forward) fullWidth / 5 else -fullWidth / 5 }
    ) + scaleIn(
        initialScale = 0.96f,
        animationSpec = ZenithSprings.FloatGentle
    ) + fadeIn(animationSpec = ZenithSprings.FloatGentle)

    val exit = slideOutHorizontally(
        animationSpec = ZenithSprings.SpatialBouncy,
        targetOffsetX = { fullWidth -> if (forward) -fullWidth / 6 else fullWidth / 6 }
    ) + scaleOut(
        targetScale = 0.97f,
        animationSpec = ZenithSprings.FloatGentle
    ) + fadeOut(animationSpec = ZenithSprings.FloatGentle)

    return ContentTransform(
        targetContentEnter = enter,
        initialContentExit = exit,
        sizeTransform = SizeTransform(clip = false)
    )
}

/**
 * Staggered spring entrance reveal for dashboard & settings cards.
 * Runs once per composition with zero idle overhead.
 */
@Composable
fun ZenithStaggeredReveal(
    index: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val progress = remember { Animatable(0f) }
    val offsetPx = remember { Animatable(26f) }

    LaunchedEffect(Unit) {
        delay((index * 45L).coerceAtMost(220L))
        launch {
            progress.animateTo(
                targetValue = 1f,
                animationSpec = ZenithSprings.FloatGentle
            )
        }
        launch {
            offsetPx.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = 0.72f,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }

    Box(
        modifier = modifier.graphicsLayer {
            val p = progress.value
            alpha = p.coerceIn(0f, 1f)
            translationY = offsetPx.value
            val s = 0.965f + (0.035f * p)
            scaleX = s
            scaleY = s
        }
    ) {
        content()
    }
}

/**
 * Breathing live indicator dot that sleeps completely (0 animation ticks) when not active.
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
        label = "pulsing_dot_color"
    )

    if (!isLive) {
        Box(
            modifier = modifier
                .size(size)
                .background(activeColor, CircleShape)
        )
        return
    }

    val infiniteTransition = rememberInfiniteTransition(label = "live_beacon")
    val haloScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 2.2f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "beacon_scale"
    )
    val haloAlpha by infiniteTransition.animateFloat(
        initialValue = 0.55f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "beacon_alpha"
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
 * Rolling odometer-style animated text readout for stats & counters.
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
            (slideInVertically(
                animationSpec = ZenithSprings.SpatialBouncy,
                initialOffsetY = { it / 2 }
            ) + fadeIn(ZenithSprings.FloatGentle)) togetherWith
                (slideOutVertically(
                    animationSpec = ZenithSprings.SpatialBouncy,
                    targetOffsetY = { -it / 2 }
                ) + fadeOut(ZenithSprings.FloatGentle))
        },
        label = "zenith_rolling_text",
        modifier = modifier
    ) { target ->
        Text(
            text = target,
            style = style,
            color = color,
            maxLines = 1
        )
    }
}

/**
 * Zenith Sliding Pill Segmented Control.
 * Glides a single expressive capsule across segments with bouncy spring physics.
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
    activeAccentColor: Color = DarkroomTheme.colors.signalVermilion,
    height: Dp = 44.dp,
    hapticsEnabled: Boolean = true
) {
    val extended = DarkroomTheme.colors
    val selectedIndex = items.indexOf(selectedItem).coerceAtLeast(0)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(14.dp))
            .background(extended.recessedSurface)
            .padding(4.dp)
    ) {
        val count = items.size.coerceAtLeast(1)
        val segmentWidth = maxWidth / count
        val indicatorOffset by animateDpAsState(
            targetValue = segmentWidth * selectedIndex,
            animationSpec = ZenithSprings.DpBouncy,
            label = "segment_pill_offset"
        )

        // Gliding spring pill
        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(segmentWidth)
                .fillMaxHeight()
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, extended.hairline, RoundedCornerShape(10.dp))
        )

        Row(modifier = Modifier.fillMaxSize()) {
            items.forEach { item ->
                val isSelected = item == selectedItem
                val textColor by animateColorAsState(
                    targetValue = if (isSelected) activeAccentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = ZenithSprings.ColorSmooth,
                    label = "segment_text_color"
                )
                val itemScale by animateFloatAsState(
                    targetValue = if (isSelected) 1.03f else 0.97f,
                    animationSpec = ZenithSprings.FloatBouncy,
                    label = "segment_scale"
                )
                val icon = iconProvider?.invoke(item)
                val tag = testTagProvider?.invoke(item)

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .then(if (tag != null) Modifier.testTag(tag) else Modifier)
                        .zenithBounceClickable(
                            pressedScale = 0.93f,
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
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                        }
                        Text(
                            text = labelProvider(item),
                            style = MaterialTheme.typography.labelSmall,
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
 * Zenith Expressive Pill Switch with spring thumb travel, press stretch, and check morph.
 */
@Composable
fun ZenithExpressiveSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    hapticsEnabled: Boolean = true,
    activeColor: Color = DarkroomTheme.colors.signalVermilion
) {
    val extended = DarkroomTheme.colors
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val trackColor by animateColorAsState(
        targetValue = if (checked) activeColor else extended.recessedSurface,
        animationSpec = ZenithSprings.ColorSmooth,
        label = "switch_track"
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) activeColor else extended.hairline,
        animationSpec = ZenithSprings.ColorSmooth,
        label = "switch_border"
    )
    val thumbSize by animateDpAsState(
        targetValue = if (checked) 24.dp else 18.dp,
        animationSpec = ZenithSprings.DpBouncy,
        label = "switch_thumb_size"
    )
    val thumbWidth by animateDpAsState(
        targetValue = when {
            isPressed -> thumbSize + 5.dp
            else -> thumbSize
        },
        animationSpec = ZenithSprings.DpBouncy,
        label = "switch_thumb_stretch"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) (54.dp - thumbWidth - 4.dp) else 6.dp,
        animationSpec = ZenithSprings.DpBouncy,
        label = "switch_thumb_offset"
    )
    val thumbColor by animateColorAsState(
        targetValue = if (checked) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = ZenithSprings.ColorSmooth,
        label = "switch_thumb_color"
    )

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 54.dp, minHeight = 48.dp)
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
                .width(54.dp)
                .height(32.dp)
                .clip(CircleShape)
                .background(trackColor)
                .border(1.dp, borderColor, CircleShape),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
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
                    label = "switch_check_icon"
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
 * Pure icon-only tactile pod button with Zenith shape-morph press & spring bounce.
 */
@Composable
fun ZenithIconActionPod(
    icon: ImageVector,
    contentDescription: String,
    containerColor: Color,
    iconTint: Color,
    borderColor: Color = Color.Transparent,
    size: Dp = 48.dp,
    iconSize: Dp = 21.dp,
    cornerRadius: Dp = 16.dp,
    hapticEnabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current

    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.86f else 1f,
        animationSpec = ZenithSprings.FloatBouncy,
        label = "pod_press_scale"
    )
    val morphedCorner by animateDpAsState(
        targetValue = if (isPressed) (cornerRadius + 8.dp).coerceAtMost(size / 2) else cornerRadius,
        animationSpec = ZenithSprings.DpBouncy,
        label = "pod_corner_morph"
    )
    val animContainer by animateColorAsState(
        targetValue = containerColor,
        animationSpec = ZenithSprings.ColorSmooth,
        label = "pod_container"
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
                label = "pod_icon_morph"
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
