package com.anyshot.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.anyshot.app.data.AppSettings
import com.anyshot.app.data.HudBackdropStyle
import com.anyshot.app.data.HudPosition
import com.anyshot.app.data.UserPreferences
import com.anyshot.app.service.HudLayoutParams
import com.anyshot.app.service.NativeHudLayout
import com.anyshot.app.ui.components.FloatingBarPill
import com.anyshot.app.ui.components.FloatingBarSlot
import com.anyshot.app.ui.components.LiquidGlassBackdropHost
import com.anyshot.app.ui.components.ZenithSlidingSegmentedControl
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

data class HudPreviewTransformResult(
    val scale: Float,
    val normX: Float,
    val normY: Float,
    val hitScaleBound: Boolean
)

/**
 * Pure gesture math for Placement Studio pan + two-finger pinch-to-resize.
 * Unit tested directly to guarantee bounds clamping across `0.75f..1.35f`.
 */
object HudPreviewGestureMath {
    fun applyTransform(
        scale: Float,
        normX: Float,
        normY: Float,
        zoomFactor: Float,
        panX: Float,
        panY: Float,
        availW: Float,
        availH: Float
    ): HudPreviewTransformResult {
        val safeZoom = if (zoomFactor.isFinite() && zoomFactor > 0f) zoomFactor else 1f
        val rawNext = scale * safeZoom
        val clampedScale = rawNext.coerceIn(UserPreferences.MIN_HUD_SCALE, UserPreferences.MAX_HUD_SCALE)
        val hitBound = safeZoom != 1f &&
            (rawNext <= UserPreferences.MIN_HUD_SCALE || rawNext >= UserPreferences.MAX_HUD_SCALE)

        val safeW = availW.coerceAtLeast(1f)
        val safeH = availH.coerceAtLeast(1f)
        val nextNormX = if (panX.isFinite() && abs(panX) > 0.001f) {
            ((normX * safeW + panX) / safeW).coerceIn(0f, 1f)
        } else {
            normX.coerceIn(0f, 1f)
        }
        val nextNormY = if (panY.isFinite() && abs(panY) > 0.001f) {
            ((normY * safeH + panY) / safeH).coerceIn(0f, 1f)
        } else {
            normY.coerceIn(0f, 1f)
        }

        return HudPreviewTransformResult(
            scale = clampedScale,
            normX = nextNormX,
            normY = nextNormY,
            hitScaleBound = hitBound
        )
    }
}

/**
 * Interactive full-screen "Position & size" preview modal launched from Settings.
 * Supports 1-finger drag + 2-finger pinch-to-resize directly on or around the bar (0.75f..1.35f),
 * shares exact Rust `NativeHudLayout` fit math, and adapts cleanly in landscape.
 */
@Composable
fun HudPositionPreviewScreen(
    settings: AppSettings,
    onSave: (position: HudPosition, scale: Float, normX: Float?, normY: Float?) -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)

    val settingsKey = remember(
        settings.hudPosition,
        settings.hudScale,
        settings.hudPosX,
        settings.hudPosY,
        settings.hasCustomHudPosition
    ) {
        "${settings.hudPosition.name}_${settings.hudScale}_${settings.hudPosX}_${settings.hudPosY}"
    }

    var hudPosition by remember(settingsKey) { mutableStateOf(settings.hudPosition) }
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

    var scale by remember(settingsKey) {
        mutableFloatStateOf(settings.hudScale.coerceIn(UserPreferences.MIN_HUD_SCALE, UserPreferences.MAX_HUD_SCALE))
    }
    var normX by remember(settingsKey) { mutableFloatStateOf(initialNormX) }
    var normY by remember(settingsKey) { mutableFloatStateOf(initialNormY) }
    var hasCustomPlacement by remember(settingsKey) { mutableStateOf(settings.hasCustomHudPosition) }
    var isGesturing by remember { mutableStateOf(false) }
    var barSize by remember { mutableStateOf(IntSize.Zero) }

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background
        ) { innerPadding ->
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                val isLandscape = maxWidth > maxHeight

                val headerBlock: @Composable () -> Unit = {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = if (isLandscape) 4.dp else 8.dp),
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
                                style = if (isLandscape) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = "Drag to move · Pinch to resize",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                val stageBlock: @Composable (Modifier) -> Unit = { stageMod ->
                    BoxWithConstraints(
                        modifier = stageMod
                            .clip(RoundedCornerShape(28.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                    ) {
                        val context = LocalContext.current
                        val density = LocalDensity.current
                        val haptic = LocalHapticFeedback.current
                        val stageW = with(density) { maxWidth.toPx() }
                        val stageH = with(density) { maxHeight.toPx() }
                        val marginPx = with(density) { 10.dp.toPx() }
                        val outlineColor = MaterialTheme.colorScheme.outlineVariant
                        val guideColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)

                        // Compute effective scale against real display bounds via shared Rust layout solver,
                        // then fit proportionally inside the inset stage so no single pod is ever squished.
                        val dm = context.resources.displayMetrics
                        val displayLayout = remember(isVertical, scale, dm.widthPixels, dm.heightPixels, dm.density) {
                            NativeHudLayout.computeLayout(
                                HudLayoutParams(
                                    isVertical = isVertical,
                                    scale = scale,
                                    density = dm.density,
                                    slot = FloatingBarSlot.MAIN,
                                    hasActionableUrl = false,
                                    screenW = dm.widthPixels.coerceAtLeast(1),
                                    screenH = dm.heightPixels.coerceAtLeast(1),
                                    safeLeft = 0,
                                    safeTop = 0,
                                    safeRight = dm.widthPixels.coerceAtLeast(1),
                                    safeBottom = dm.heightPixels.coerceAtLeast(1),
                                    preset = hudPosition,
                                    hasCustomPos = false,
                                    normX = 0.5f,
                                    normY = 0.88f
                                )
                            )
                        }
                        val usableStageW = (stageW - marginPx * 2f).coerceAtLeast(80f)
                        val usableStageH = (stageH - marginPx * 2f).coerceAtLeast(80f)
                        val stageFitRatio = min(
                            1f,
                            min(
                                usableStageW / displayLayout.pillWidthPx.coerceAtLeast(1f),
                                usableStageH / displayLayout.pillHeightPx.coerceAtLeast(1f)
                            )
                        )
                        val visualPillScale = (displayLayout.effectiveScale * stageFitRatio).coerceAtLeast(0.45f)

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
                                    awaitEachGesture {
                                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                        isGesturing = true
                                        try {
                                            do {
                                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                                val pressedCount = event.changes.count { it.pressed }
                                                if (pressedCount >= 2) {
                                                    val zoom = event.calculateZoom()
                                                    val pan = event.calculatePan()
                                                    val res = HudPreviewGestureMath.applyTransform(
                                                        scale = latestScale,
                                                        normX = latestNormX,
                                                        normY = latestNormY,
                                                        zoomFactor = zoom,
                                                        panX = pan.x,
                                                        panY = pan.y,
                                                        availW = latestAvailW,
                                                        availH = latestAvailH
                                                    )
                                                    if (res.hitScaleBound && !wasAtBound) {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    }
                                                    wasAtBound = res.hitScaleBound
                                                    scale = res.scale
                                                    if (pan != Offset.Zero) {
                                                        normX = res.normX
                                                        normY = res.normY
                                                        hasCustomPlacement = true
                                                    }
                                                    event.changes.forEach { it.consume() }
                                                } else if (pressedCount == 1) {
                                                    val pan = event.calculatePan()
                                                    if (pan != Offset.Zero) {
                                                        val res = HudPreviewGestureMath.applyTransform(
                                                            scale = latestScale,
                                                            normX = latestNormX,
                                                            normY = latestNormY,
                                                            zoomFactor = 1f,
                                                            panX = pan.x,
                                                            panY = pan.y,
                                                            availW = latestAvailW,
                                                            availH = latestAvailH
                                                        )
                                                        normX = res.normX
                                                        normY = res.normY
                                                        hasCustomPlacement = true
                                                        event.changes.forEach { it.consume() }
                                                    }
                                                }
                                            } while (event.changes.any { it.pressed })
                                        } finally {
                                            wasAtBound = false
                                            isGesturing = false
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

                                    Surface(
                                        shape = CircleShape,
                                        color = if (isGesturing) MaterialTheme.colorScheme.primaryContainer
                                            else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                                        modifier = Modifier
                                            .align(Alignment.TopCenter)
                                            .padding(top = 14.dp)
                                    ) {
                                        val pct = (scale * 100).roundToInt()
                                        val label = if (isGesturing || hasCustomPlacement) {
                                            "$pct% · ${(normX * 100).roundToInt()}%, ${(normY * 100).roundToInt()}%"
                                        } else {
                                            "$pct% · ${hudPosition.label} · ${settings.hudBackdropStyle.label}"
                                        }
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (isGesturing) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isGesturing) MaterialTheme.colorScheme.onPrimaryContainer
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                        )
                                    }
                                },
                                floatingOverlay = {
                                    Box(
                                        modifier = Modifier
                                            .offset { IntOffset(offsetX, offsetY) }
                                            .onSizeChanged { barSize = it }
                                            .testTag("hud_preview_draggable_pill")
                                    ) {
                                        FloatingBarPill(
                                            scale = visualPillScale,
                                            isVertical = isVertical,
                                            backdropStyle = settings.hudBackdropStyle,
                                            blurStrength = if (settings.hudBackdropStyle == HudBackdropStyle.LIQUID_GLASS) settings.hudBlurStrength else 1f,
                                            countdownProgressProvider = { 0.72f },
                                            showCountdown = settings.hudTimeoutMillis > 0L,
                                            interactive = false
                                        )
                                    }
                                }
                            )
                        }
                    }
                }

                val controlsCard: @Composable (Modifier) -> Unit = { cardMod ->
                    Surface(
                        modifier = cardMod,
                        shape = RoundedCornerShape(26.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (isLandscape) Modifier.verticalScroll(rememberScrollState()) else Modifier)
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

                if (isLandscape) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        headerBlock()
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            stageBlock(Modifier.weight(1.25f).fillMaxHeight())
                            controlsCard(Modifier.weight(1f).fillMaxHeight())
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        headerBlock()
                        stageBlock(
                            Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                        controlsCard(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        }
    }
}
