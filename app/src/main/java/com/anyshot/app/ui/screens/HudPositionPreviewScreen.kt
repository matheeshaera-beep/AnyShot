package com.anyshot.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import com.anyshot.app.ui.components.ZenithSlidingSegmentedControl
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.anyshot.app.R
import androidx.compose.ui.graphics.Brush
import com.anyshot.app.data.AppSettings
import com.anyshot.app.data.HudBackdropStyle
import com.anyshot.app.data.HudPosition
import com.anyshot.app.data.UserPreferences
import com.anyshot.app.ui.components.FloatingBarStyleSpec
import com.anyshot.app.ui.components.LiquidGlass.liquidGlassChrome
import com.anyshot.app.ui.components.LiquidGlassBackdropHost
import com.anyshot.app.ui.theme.LocalIsDarkTheme
import kotlin.math.roundToInt

/**
 * Interactive full-screen "Position & size" preview modal launched from Settings.
 * Lets the user drag the floating triage bar to their exact preferred spot inside
 * safe system insets and resize it in real time (0.80f..1.20f) before saving.
 */
@Composable
fun HudPositionPreviewScreen(
    settings: AppSettings,
    onSave: (position: HudPosition, scale: Float, normX: Float?, normY: Float?) -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)

    var hudPosition by remember { mutableStateOf(settings.hudPosition) }
    val isVertical = hudPosition.isVertical
    val initialNormX = if (settings.hasCustomHudPosition) {
        settings.hudPosX.coerceIn(0f, 1f)
    } else {
        when (settings.hudPosition) {
            HudPosition.RIGHT_VERTICAL -> 1f
            else -> 0.5f
        }
    }
    val initialNormY = if (settings.hasCustomHudPosition) {
        settings.hudPosY.coerceIn(0f, 1f)
    } else {
        when (settings.hudPosition) {
            HudPosition.TOP_ISLAND -> 0.06f
            HudPosition.RIGHT_VERTICAL -> 0.55f
            HudPosition.BOTTOM_DOCK -> 0.88f
        }
    }

    var scale by remember { mutableFloatStateOf(settings.hudScale.coerceIn(UserPreferences.MIN_HUD_SCALE, UserPreferences.MAX_HUD_SCALE)) }
    var normX by remember { mutableFloatStateOf(initialNormX) }
    var normY by remember { mutableFloatStateOf(initialNormY) }
    var hasCustomPlacement by remember { mutableStateOf(settings.hasCustomHudPosition) }
    var barSize by remember { mutableStateOf(IntSize.Zero) }

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("hud_preview_close_btn")
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Position & size",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "Drag to move · Pinch with two fingers to resize",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Live interactive drag & pinch stage representing safe screen insets
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(28.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                ) {
                    val density = LocalDensity.current
                    val haptic = LocalHapticFeedback.current
                    val stageW = with(density) { maxWidth.toPx() }
                    val stageH = with(density) { maxHeight.toPx() }
                    val marginPx = with(density) { 12.dp.toPx() }
                    val outlineColor = MaterialTheme.colorScheme.outlineVariant
                    val guideColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)

                    val availW = (stageW - marginPx * 2 - barSize.width).coerceAtLeast(1f)
                    val availH = (stageH - marginPx * 2 - barSize.height).coerceAtLeast(1f)
                    val offsetX = (marginPx + normX * availW).roundToInt()
                    val offsetY = (marginPx + normY * availH).roundToInt()

                    val latestAvailW by rememberUpdatedState(availW)
                    val latestAvailH by rememberUpdatedState(availH)
                    val latestNormX by rememberUpdatedState(normX)
                    val latestNormY by rememberUpdatedState(normY)
                    val latestScale by rememberUpdatedState(scale)

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                var wasAtBound = false
                                detectTransformGestures { _, pan, zoom, _ ->
                                    if (zoom != 1f) {
                                        val rawNext = latestScale * zoom
                                        val clamped = rawNext.coerceIn(
                                            UserPreferences.MIN_HUD_SCALE,
                                            UserPreferences.MAX_HUD_SCALE
                                        )
                                        val atBound = rawNext <= UserPreferences.MIN_HUD_SCALE ||
                                            rawNext >= UserPreferences.MAX_HUD_SCALE
                                        if (atBound && !wasAtBound) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        wasAtBound = atBound
                                        scale = clamped
                                    }
                                    if (pan != Offset.Zero) {
                                        val w = latestAvailW
                                        val h = latestAvailH
                                        val curX = latestNormX * w + pan.x
                                        val curY = latestNormY * h + pan.y
                                        normX = (curX / w).coerceIn(0f, 1f)
                                        normY = (curY / h).coerceIn(0f, 1f)
                                        hasCustomPlacement = true
                                    }
                                }
                            }
                    ) {
                        LiquidGlassBackdropHost(
                            modifier = Modifier.fillMaxSize(),
                            captureEnabled = settings.hudBackdropStyle != HudBackdropStyle.SOLID,
                            backdropContent = {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    drawRect(
                                        brush = Brush.linearGradient(
                                            colors = listOf(
                                                Color(0xFF1D4ED8).copy(alpha = 0.28f),
                                                Color(0xFF9333EA).copy(alpha = 0.22f),
                                                Color(0xFF0EA5E9).copy(alpha = 0.26f)
                                            )
                                        )
                                    )
                                    drawCircle(
                                        color = Color(0xFF38BDF8).copy(alpha = 0.35f),
                                        radius = size.minDimension * 0.32f,
                                        center = Offset(size.width * 0.22f, size.height * 0.28f)
                                    )
                                    drawCircle(
                                        color = Color(0xFFF472B6).copy(alpha = 0.32f),
                                        radius = size.minDimension * 0.34f,
                                        center = Offset(size.width * 0.78f, size.height * 0.72f)
                                    )
                                    val dash = PathEffect.dashPathEffect(floatArrayOf(12f, 12f), 0f)
                                    drawRoundRect(
                                        color = outlineColor.copy(alpha = 0.55f),
                                        topLeft = Offset(marginPx, marginPx),
                                        size = androidx.compose.ui.geometry.Size(
                                            (size.width - marginPx * 2).coerceAtLeast(1f),
                                            (size.height - marginPx * 2).coerceAtLeast(1f)
                                        ),
                                        cornerRadius = CornerRadius(22.dp.toPx(), 22.dp.toPx()),
                                        style = Stroke(width = 1.5.dp.toPx(), pathEffect = dash)
                                    )
                                    drawLine(
                                        color = guideColor,
                                        start = Offset(size.width / 2f, marginPx),
                                        end = Offset(size.width / 2f, size.height - marginPx),
                                        strokeWidth = 1.dp.toPx(),
                                        pathEffect = dash
                                    )
                                }

                                Text(
                                    text = if (hasCustomPlacement) {
                                        "Custom · ${(normX * 100).roundToInt()}%, ${(normY * 100).roundToInt()}% · ${settings.hudBackdropStyle.label}"
                                    } else {
                                        "Preset · ${hudPosition.label} · ${settings.hudBackdropStyle.label}"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .padding(top = 18.dp)
                                )
                            },
                            floatingOverlay = {
                                Box(
                                    modifier = Modifier
                                        .offset { IntOffset(offsetX, offsetY) }
                                        .onSizeChanged { barSize = it }
                                        .testTag("hud_preview_draggable_pill")
                                ) {
                                    com.anyshot.app.ui.components.FloatingBarPill(
                                        scale = scale,
                                        isVertical = isVertical,
                                        backdropStyle = settings.hudBackdropStyle,
                                        blurStrength = settings.hudBlurStrength,
                                        countdownProgress = 0.72f,
                                        showCountdown = settings.hudTimeoutMillis > 0L
                                    )
                                }
                            }
                        )
                    }
                }

                // Controls Card
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    shape = RoundedCornerShape(26.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ZenithSlidingSegmentedControl(
                            items = HudPosition.entries,
                            selectedItem = hudPosition,
                            onSelect = { nextPos ->
                                hudPosition = nextPos
                                hasCustomPlacement = false
                                normX = if (nextPos.isVertical) 1f else 0.5f
                                normY = when (nextPos) {
                                    HudPosition.TOP_ISLAND -> 0.06f
                                    HudPosition.RIGHT_VERTICAL -> 0.55f
                                    HudPosition.BOTTOM_DOCK -> 0.88f
                                }
                            },
                            labelProvider = { it.label },
                            testTagProvider = { "hud_preview_pos_${it.name.lowercase()}" }
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Bar size", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "${(scale * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Slider(
                            value = scale,
                            onValueChange = { scale = it.coerceIn(UserPreferences.MIN_HUD_SCALE, UserPreferences.MAX_HUD_SCALE) },
                            valueRange = UserPreferences.MIN_HUD_SCALE..UserPreferences.MAX_HUD_SCALE,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("hud_scale_slider")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    scale = 1.0f
                                    hasCustomPlacement = false
                                    normX = if (isVertical) 1f else 0.5f
                                    normY = when (hudPosition) {
                                        HudPosition.TOP_ISLAND -> 0.06f
                                        HudPosition.RIGHT_VERTICAL -> 0.55f
                                        HudPosition.BOTTOM_DOCK -> 0.88f
                                    }
                                },
                                shape = CircleShape,
                                contentPadding = PaddingValues(vertical = 12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("hud_preview_reset_btn")
                            ) {
                                Text("Reset")
                            }
                            Button(
                                onClick = {
                                    onSave(
                                        hudPosition,
                                        scale,
                                        if (hasCustomPlacement) normX else null,
                                        if (hasCustomPlacement) normY else null
                                    )
                                },
                                shape = CircleShape,
                                contentPadding = PaddingValues(vertical = 12.dp),
                                modifier = Modifier
                                    .weight(1.4f)
                                    .testTag("hud_preview_save_btn")
                            ) {
                                Text("Save")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExpressiveHudReplicaPill(
    scale: Float,
    isVertical: Boolean,
    backdropStyle: HudBackdropStyle = HudBackdropStyle.LIQUID_GLASS,
    blurStrength: Float = 0.75f
) {
    val pad = (9f * scale).dp
    val podCorner = (15f * scale).dp
    val pillCorner = podCorner + pad
    val thumbCorner = podCorner
    val podSize = (40f * scale).dp
    val iconSize = (18f * scale).dp
    val padH = pad
    val padV = pad
    val isDark = LocalIsDarkTheme.current
    val spec = remember(backdropStyle) { FloatingBarStyleSpec.resolve(backdropStyle) }
    val pillShape = RoundedCornerShape(pillCorner)
    val podBgAlpha = if (spec.useMonolithicTransparentPods) spec.podTintAlpha else 1f

    Box(
        modifier = Modifier.liquidGlassChrome(
            style = backdropStyle,
            blurStrength = blurStrength,
            shape = pillShape,
            cornerRadius = pillCorner,
            darkTheme = isDark,
            solidColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            solidBorder = MaterialTheme.colorScheme.outlineVariant,
            accentTintColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = padH, vertical = padV),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy((6f * scale).dp)
        ) {
            if (isVertical) {
                Box(
                    modifier = Modifier
                        .size(width = (42f * scale).dp, height = (46f * scale).dp)
                        .clip(RoundedCornerShape(thumbCorner))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_hud_image),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(iconSize)
                    )
                }
                ReplicaPod(R.drawable.ic_hud_keep, MaterialTheme.colorScheme.primaryContainer.copy(alpha = podBgAlpha), MaterialTheme.colorScheme.onPrimaryContainer, podSize, iconSize, scale)
                ReplicaPod(R.drawable.ic_hud_timer, MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = podBgAlpha), MaterialTheme.colorScheme.onTertiaryContainer, podSize, iconSize, scale)
                ReplicaPod(R.drawable.ic_hud_ocr, MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = if (spec.useMonolithicTransparentPods) 0f else 1f), MaterialTheme.colorScheme.onSurface, podSize, iconSize, scale)
                ReplicaPod(R.drawable.ic_hud_share, MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = if (spec.useMonolithicTransparentPods) 0f else 1f), MaterialTheme.colorScheme.onSurface, podSize, iconSize, scale)
                ReplicaPod(R.drawable.ic_hud_delete, MaterialTheme.colorScheme.errorContainer.copy(alpha = podBgAlpha), MaterialTheme.colorScheme.onErrorContainer, podSize, iconSize, scale)
                ReplicaPod(R.drawable.ic_hud_more, MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = if (spec.useMonolithicTransparentPods) 0f else 1f), MaterialTheme.colorScheme.onSurfaceVariant, podSize, iconSize, scale)
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((5f * scale).dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(podSize)
                            .clip(RoundedCornerShape(thumbCorner))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_hud_image),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(iconSize)
                        )
                    }
                    ReplicaPod(R.drawable.ic_hud_keep, MaterialTheme.colorScheme.primaryContainer.copy(alpha = podBgAlpha), MaterialTheme.colorScheme.onPrimaryContainer, podSize, iconSize, scale)
                    ReplicaPod(R.drawable.ic_hud_timer, MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = podBgAlpha), MaterialTheme.colorScheme.onTertiaryContainer, podSize, iconSize, scale)
                    ReplicaPod(R.drawable.ic_hud_ocr, MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = if (spec.useMonolithicTransparentPods) 0f else 1f), MaterialTheme.colorScheme.onSurface, podSize, iconSize, scale)
                    ReplicaPod(R.drawable.ic_hud_share, MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = if (spec.useMonolithicTransparentPods) 0f else 1f), MaterialTheme.colorScheme.onSurface, podSize, iconSize, scale)
                    ReplicaPod(R.drawable.ic_hud_delete, MaterialTheme.colorScheme.errorContainer.copy(alpha = podBgAlpha), MaterialTheme.colorScheme.onErrorContainer, podSize, iconSize, scale)
                    ReplicaPod(R.drawable.ic_hud_more, MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = if (spec.useMonolithicTransparentPods) 0f else 1f), MaterialTheme.colorScheme.onSurfaceVariant, podSize, iconSize, scale)
                }
            }

            // Slim bottom auto-hide countdown hairline preview
            Box(
                modifier = Modifier
                    .width(if (isVertical) (28f * scale).dp else (240f * scale).dp)
                    .height(2.5.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.75f))
            )
        }
    }
}

@Composable
private fun ReplicaPod(
    @DrawableRes iconRes: Int,
    bg: Color,
    fg: Color,
    podSize: androidx.compose.ui.unit.Dp,
    iconSize: androidx.compose.ui.unit.Dp,
    scale: Float
) {
    Box(
        modifier = Modifier
            .size(podSize)
            .clip(RoundedCornerShape((15f * scale).dp))
            .background(bg),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(iconSize)
        )
    }
}
