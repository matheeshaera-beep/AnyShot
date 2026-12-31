package com.anyshot.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.anyshot.app.data.HudBackdropStyle
import com.anyshot.app.ui.components.LiquidGlass.liquidGlassChrome
import com.anyshot.app.ui.theme.LocalIsDarkTheme
import com.anyshot.app.ui.theme.LocalLiquidGlassEnabled

@Composable
internal fun Modifier.glassLens(radius: Dp): Modifier {
    if (!LocalLiquidGlassEnabled.current) return this
    val colors = MaterialTheme.colorScheme
    return liquidGlassChrome(
        HudBackdropStyle.LIQUID_GLASS, 0.48f, RoundedCornerShape(radius), radius,
        LocalIsDarkTheme.current, colors.surfaceContainerHigh, colors.outlineVariant,
        colors.primaryContainer
    )
}

// Popups have a different window origin. Never sample the parent graphics layer here.
@Composable
internal fun Modifier.glassFinish(
    radius: Dp,
    tint: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    interactive: Boolean = false
): Modifier {
    if (!LocalLiquidGlassEnabled.current) return this
    val shape = RoundedCornerShape(radius)
    val rim = remember {
        Brush.linearGradient(listOf(Color(0x99FFFFFF), Color(0x187FA6CB), Color(0x55FFFFFF)))
    }
    val sheen = remember {
        Brush.verticalGradient(listOf(Color(0x20FFFFFF), Color.Transparent, Color(0x0F89B8FF)))
    }
    val base = if (interactive) clip(shape).glassPress() else this
    return base.clip(shape).background(tint.copy(alpha = tint.alpha * 0.89f))
        .background(sheen).border(1.dp, rim, shape)
}

@Composable
private fun Modifier.glassPress(): Modifier {
    var point by remember { mutableStateOf(Offset.Zero) }
    var pressed by remember { mutableStateOf(false) }
    val intensity = animateFloatAsState(
        if (pressed) 1f else 0f, spring(0.72f, 490f), label = "glassPress"
    )
    return graphicsLayer {
        scaleX = 1f - intensity.value * 0.025f
        scaleY = scaleX
    }.pointerInput(Unit) {
        try {
            awaitPointerEventScope {
                while (true) {
                    val finger = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.pressed }
                    pressed = finger != null
                    if (finger != null) point = finger.position
                }
            }
        } finally {
            pressed = false
        }
    }.drawWithContent {
        drawContent()
        val strength = intensity.value.coerceIn(0f, 1f)
        if (strength > 0f) {
            drawRect(Brush.radialGradient(
                listOf(Color.White.copy(alpha = strength * 0.16f), Color.Transparent),
                center = point, radius = 65.dp.toPx()
            ))
        }
    }
}
