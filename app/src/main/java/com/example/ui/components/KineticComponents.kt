package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.MonitorEngineMode
import com.example.data.ScreenshotEntity
import com.example.data.ThumbnailCache
import com.example.ui.DashboardStats
import com.example.ui.formatBytes
import com.example.ui.formatDurationMinutes
import com.example.ui.theme.DarkroomTheme
import com.example.ui.theme.JetBrainsMonoFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

fun Modifier.darkroomCanvasBackground(
    dotColor: Color,
    glowColor: Color,
    isLive: Boolean
): Modifier = this.drawBehind {
    val spacing = 26.dp.toPx()
    val dotRadius = 1.dp.toPx()
    var y = spacing / 2f
    while (y < size.height) {
        var x = spacing / 2f
        while (x < size.width) {
            drawCircle(color = dotColor, radius = dotRadius, center = Offset(x, y))
            x += spacing
        }
        y += spacing
    }

    if (isLive) {
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(glowColor.copy(alpha = 0.14f), Color.Transparent),
                center = Offset(size.width * 0.85f, size.height * 0.08f),
                radius = size.width * 0.78f
            )
        )
    }
}

fun Modifier.viewfinderBrackets(
    color: Color,
    bracketLength: Dp = 10.dp,
    strokeWidth: Dp = 1.5.dp,
    inset: Dp = 8.dp
): Modifier = this.drawBehind {
    val len = bracketLength.toPx()
    val pad = inset.toPx()
    val sw = strokeWidth.toPx()

    drawLine(color, Offset(pad, pad), Offset(pad + len, pad), sw, StrokeCap.Square)
    drawLine(color, Offset(pad, pad), Offset(pad, pad + len), sw, StrokeCap.Square)
    drawLine(color, Offset(size.width - pad, pad), Offset(size.width - pad - len, pad), sw, StrokeCap.Square)
    drawLine(color, Offset(size.width - pad, pad), Offset(size.width - pad, pad + len), sw, StrokeCap.Square)
    drawLine(color, Offset(pad, size.height - pad), Offset(pad + len, size.height - pad), sw, StrokeCap.Square)
    drawLine(color, Offset(pad, size.height - pad), Offset(pad, size.height - pad - len), sw, StrokeCap.Square)
    drawLine(color, Offset(size.width - pad, size.height - pad), Offset(size.width - pad - len, size.height - pad), sw, StrokeCap.Square)
    drawLine(color, Offset(size.width - pad, size.height - pad), Offset(size.width - pad, size.height - pad - len), sw, StrokeCap.Square)
}

@Composable
fun ShutterApertureCanvas(
    isLive: Boolean,
    accentColor: Color,
    idleColor: Color,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "shutter_radar")
    val sweepAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "aperture_rotation"
    )
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.72f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "aperture_pulse"
    )
    val activeColor by animateColorAsState(
        targetValue = if (isLive) accentColor else idleColor,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "aperture_color"
    )

    Canvas(modifier = modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = size.minDimension / 2f
        val outerStroke = 1.8.dp.toPx()

        drawCircle(
            color = activeColor.copy(alpha = if (isLive) 0.25f else 0.18f),
            radius = radius - outerStroke,
            center = center,
            style = Stroke(width = outerStroke)
        )

        for (i in 0 until 12) {
            val angleRad = Math.toRadians(i * 30.0)
            val tickInner = radius * if (i % 3 == 0) 0.76f else 0.84f
            val tickOuter = radius * 0.94f
            drawLine(
                color = activeColor.copy(alpha = if (i % 3 == 0) 0.85f else 0.35f),
                start = Offset(
                    center.x + (tickInner * cos(angleRad)).toFloat(),
                    center.y + (tickInner * sin(angleRad)).toFloat()
                ),
                end = Offset(
                    center.x + (tickOuter * cos(angleRad)).toFloat(),
                    center.y + (tickOuter * sin(angleRad)).toFloat()
                ),
                strokeWidth = if (i % 3 == 0) 1.8.dp.toPx() else 1.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        rotate(degrees = if (isLive) sweepAngle else 0f, pivot = center) {
            val bladeCount = 6
            val innerR = radius * (if (isLive) 0.28f else 0.34f)
            val midR = radius * 0.68f
            for (i in 0 until bladeCount) {
                val a1 = Math.toRadians(i * (360.0 / bladeCount))
                val a2 = Math.toRadians((i + 1.35) * (360.0 / bladeCount))
                val start = Offset(
                    center.x + (innerR * cos(a1)).toFloat(),
                    center.y + (innerR * sin(a1)).toFloat()
                )
                val end = Offset(
                    center.x + (midR * cos(a2)).toFloat(),
                    center.y + (midR * sin(a2)).toFloat()
                )
                drawLine(
                    color = activeColor.copy(alpha = if (isLive) 0.88f else 0.45f),
                    start = start,
                    end = end,
                    strokeWidth = 1.6.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }

        if (isLive) {
            drawCircle(
                color = activeColor.copy(alpha = 0.22f * pulse),
                radius = radius * 0.26f * pulse,
                center = center
            )
        }
        drawCircle(color = activeColor, radius = radius * 0.13f, center = center)
    }
}

@Composable
fun ApertureEngineDeck(
    isEngineActive: Boolean,
    engineMode: MonitorEngineMode,
    defaultAutoDeleteMinutes: Long,
    pendingCount: Int,
    hasRequiredPermissions: Boolean,
    hapticsEnabled: Boolean,
    onToggleService: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extended = DarkroomTheme.colors
    val borderColor by animateColorAsState(
        targetValue = if (isEngineActive) extended.signalVermilion.copy(alpha = 0.65f) else extended.hairline,
        animationSpec = ZenithSprings.ColorSmooth,
        label = "deck_border"
    )
    val actionCorner by animateDpAsState(
        targetValue = if (isEngineActive) 26.dp else 16.dp,
        animationSpec = ZenithSprings.DpBouncy,
        label = "engine_btn_corner"
    )
    val actionBg by animateColorAsState(
        targetValue = if (isEngineActive) extended.recessedSurface else MaterialTheme.colorScheme.primary,
        animationSpec = ZenithSprings.ColorSmooth,
        label = "engine_btn_bg"
    )
    val actionContent by animateColorAsState(
        targetValue = if (isEngineActive) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onPrimary,
        animationSpec = ZenithSprings.ColorSmooth,
        label = "engine_btn_content"
    )
    val actionBorder by animateColorAsState(
        targetValue = if (isEngineActive) extended.signalCrimson.copy(alpha = 0.55f) else Color.Transparent,
        animationSpec = ZenithSprings.ColorSmooth,
        label = "engine_btn_border"
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .viewfinderBrackets(
                color = if (isEngineActive) extended.signalVermilion.copy(alpha = 0.45f)
                else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
            ),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ZenithPulsingDot(
                            color = if (isEngineActive) extended.signalVermilion else MaterialTheme.colorScheme.outline,
                            isLive = isEngineActive,
                            size = 7.dp
                        )
                        Text(
                            text = if (engineMode == MonitorEngineMode.ZERO_BATTERY) {
                                "ZERO-BATTERY"
                            } else {
                                "TURBO INOTIFY"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    AnimatedContent(
                        targetState = isEngineActive,
                        transitionSpec = {
                            (slideInVertically(ZenithSprings.SpatialBouncy) { it / 2 } + fadeIn(ZenithSprings.FloatGentle)) togetherWith
                                (slideOutVertically(ZenithSprings.SpatialBouncy) { -it / 2 } + fadeOut(ZenithSprings.FloatGentle))
                        },
                        label = "engine_state_title"
                    ) { active ->
                        Text(
                            text = if (active) {
                                stringResource(R.string.engine_live)
                            } else {
                                stringResource(R.string.engine_standby)
                            },
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                ShutterApertureCanvas(
                    isLive = isEngineActive,
                    accentColor = extended.signalVermilion,
                    idleColor = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(72.dp)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(extended.recessedSurface)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TelemetryChip(
                    label = "IDLE",
                    value = if (engineMode == MonitorEngineMode.ZERO_BATTERY) "0% BATT" else "INOTIFY",
                    valueColor = extended.signalMint
                )
                TelemetryChip(
                    label = "RULE",
                    value = formatDurationMinutes(defaultAutoDeleteMinutes).uppercase(),
                    valueColor = extended.signalAmber
                )
                TelemetryChip(
                    label = "ACCESS",
                    value = if (hasRequiredPermissions) "READY" else "NEEDED",
                    valueColor = if (hasRequiredPermissions) extended.signalMint else extended.signalCrimson
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
                    .zenithBounceClickable(
                        pressedScale = 0.96f,
                        hapticEnabled = hapticsEnabled,
                        hapticType = HapticFeedbackType.LongPress,
                        onClick = onToggleService
                    )
                    .testTag("engine_toggle_button"),
                shape = RoundedCornerShape(actionCorner),
                color = actionBg,
                border = if (actionBorder != Color.Transparent) BorderStroke(1.dp, actionBorder) else null
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 14.dp, horizontal = 18.dp),
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedContent(
                        targetState = isEngineActive,
                        transitionSpec = {
                            (scaleIn(ZenithSprings.FloatBouncy, initialScale = 0.85f) + fadeIn(ZenithSprings.FloatGentle)) togetherWith
                                (scaleOut(ZenithSprings.FloatGentle, targetScale = 0.85f) + fadeOut(ZenithSprings.FloatGentle))
                        },
                        label = "engine_action_content"
                    ) { active ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = if (active) Icons.Default.Stop else Icons.Default.PlayArrow,
                                contentDescription = if (active) "Halt Monitor" else "Engage Monitor",
                                tint = if (active) extended.signalCrimson else actionContent,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (active) {
                                    stringResource(R.string.engine_stop)
                                } else {
                                    stringResource(R.string.engine_start)
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = actionContent
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryChip(
    label: String,
    value: String,
    valueColor: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = valueColor
        )
    }
}

@Composable
fun AsymmetricTelemetryBento(
    stats: DashboardStats,
    modifier: Modifier = Modifier
) {
    val extended = DarkroomTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            modifier = Modifier
                .weight(1.35f)
                .fillMaxHeight(),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, extended.hairline)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "RECLAIMED",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    ZenithRollingText(
                        text = formatBytes(stats.savedBytes),
                        style = MaterialTheme.typography.displaySmall.copy(fontSize = 27.sp),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${stats.totalDeleted} purged",
                        style = MaterialTheme.typography.bodySmall,
                        color = extended.signalVermilion
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Column {
                    val total = stats.totalMonitored.coerceAtLeast(1).toFloat()
                    val purgedFrac by animateFloatAsState(
                        targetValue = stats.totalDeleted / total,
                        animationSpec = ZenithSprings.FloatGentle,
                        label = "purged_frac"
                    )
                    val pendingFrac by animateFloatAsState(
                        targetValue = stats.pendingDeletions / total,
                        animationSpec = ZenithSprings.FloatGentle,
                        label = "pending_frac"
                    )
                    val keptFrac by animateFloatAsState(
                        targetValue = stats.totalKept / total,
                        animationSpec = ZenithSprings.FloatGentle,
                        label = "kept_frac"
                    )

                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                    ) {
                        val corner = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        drawRoundRect(
                            color = extended.recessedSurface,
                            size = size,
                            cornerRadius = corner
                        )
                        if (stats.totalMonitored > 0) {
                            var cursorX = 0f
                            val gap = 2.dp.toPx()
                            val segments = listOf(
                                purgedFrac to extended.signalVermilion,
                                pendingFrac to extended.signalAmber,
                                keptFrac to extended.signalMint
                            ).filter { it.first > 0.005f }

                            segments.forEachIndexed { idx, (frac, color) ->
                                val segW = (size.width * frac) - if (idx < segments.lastIndex) gap else 0f
                                if (segW > 0f) {
                                    drawRoundRect(
                                        color = color,
                                        topLeft = Offset(cursorX, 0f),
                                        size = Size(segW, size.height),
                                        cornerRadius = corner
                                    )
                                    cursorX += segW + gap
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        LegendDot(color = extended.signalVermilion, text = "PURGED")
                        LegendDot(color = extended.signalAmber, text = "ARMED")
                        LegendDot(color = extended.signalMint, text = "KEPT")
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(0.95f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CompactStatTile(
                label = "IN QUEUE",
                value = stats.pendingDeletions.toString().padStart(2, '0'),
                subtext = formatBytes(stats.pendingBytes),
                accent = extended.signalAmber,
                isLive = stats.pendingDeletions > 0,
                modifier = Modifier.weight(1f)
            )
            CompactStatTile(
                label = "ARCHIVED",
                value = stats.totalKept.toString().padStart(2, '0'),
                subtext = "${stats.totalMonitored} total",
                accent = extended.signalMint,
                isLive = false,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun LegendDot(color: Color, text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(modifier = Modifier.size(6.dp).background(color, CircleShape))
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun CompactStatTile(
    label: String,
    value: String,
    subtext: String,
    accent: Color,
    isLive: Boolean,
    modifier: Modifier = Modifier
) {
    val extended = DarkroomTheme.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, extended.hairline)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                ZenithPulsingDot(
                    color = accent,
                    isLive = isLive,
                    size = 7.dp
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                ZenithRollingText(
                    text = value,
                    style = MaterialTheme.typography.headlineMedium.copy(fontFamily = JetBrainsMonoFamily),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtext,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun SegmentedCountdownStrip(
    capturedTime: Long,
    deletionTime: Long,
    nowMillis: Long,
    modifier: Modifier = Modifier
) {
    val extended = DarkroomTheme.colors
    val remaining = (deletionTime - nowMillis).coerceAtLeast(0L)
    val totalDuration = (deletionTime - capturedTime).coerceAtLeast(60_000L)
    val rawProgress = (remaining.toFloat() / totalDuration.toFloat()).coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = rawProgress,
        animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
        label = "countdown_progress"
    )

    val isUrgent = remaining <= 30_000L
    val barColor by animateColorAsState(
        targetValue = if (isUrgent) extended.signalVermilion else extended.signalAmber,
        animationSpec = tween(300),
        label = "countdown_color"
    )

    val timeLabel = remember(remaining) {
        if (remaining <= 0L) {
            "PURGING"
        } else {
            val totalSecs = remaining / 1000L
            val hours = totalSecs / 3600L
            val mins = (totalSecs % 3600L) / 60L
            val secs = totalSecs % 60L
            if (hours > 0L) String.format(Locale.US, "%02d:%02d:%02d", hours, mins, secs)
            else String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "AUTO-PURGE IN",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = timeLabel,
                style = MaterialTheme.typography.labelLarge,
                color = barColor
            )
        }
        Spacer(modifier = Modifier.height(5.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
        ) {
            val segments = 16
            val gap = 3.dp.toPx()
            val segWidth = (size.width - gap * (segments - 1)) / segments
            val activeCount = (animatedProgress * segments).toInt().coerceIn(0, segments)
            val corner = CornerRadius(2.dp.toPx(), 2.dp.toPx())

            for (i in 0 until segments) {
                val left = i * (segWidth + gap)
                val lit = i < activeCount || (remaining > 0L && i == 0)
                drawRoundRect(
                    color = if (lit) barColor else extended.recessedSurface,
                    topLeft = Offset(left, 0f),
                    size = Size(segWidth, size.height),
                    cornerRadius = corner
                )
            }
        }
    }
}

data class DockDestination(
    val index: Int,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val badgeCount: Int = 0,
    val testTag: String
)

@Composable
fun FloatingInstrumentDock(
    selectedIndex: Int,
    pendingCount: Int,
    hapticsEnabled: Boolean,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val extended = DarkroomTheme.colors
    val destinations = remember(pendingCount) {
        listOf(
            DockDestination(0, "VAULT", Icons.Filled.PhotoLibrary, Icons.Outlined.PhotoLibrary, pendingCount, "nav_tab_vault"),
            DockDestination(1, "STREAM", Icons.Filled.GraphicEq, Icons.Outlined.GraphicEq, 0, "nav_tab_stream"),
            DockDestination(2, "CONTROL", Icons.Filled.Tune, Icons.Outlined.Tune, 0, "nav_tab_control")
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
            border = BorderStroke(1.dp, extended.hairline),
            shadowElevation = 12.dp
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .padding(6.dp)
            ) {
                val segmentWidth = maxWidth / destinations.size
                val pillOffset by animateDpAsState(
                    targetValue = segmentWidth * selectedIndex.coerceIn(0, destinations.lastIndex),
                    animationSpec = ZenithSprings.DpBouncy,
                    label = "dock_sliding_pill"
                )

                // Gliding vermilion capsule with Zenith spring overshoot
                Box(
                    modifier = Modifier
                        .offset(x = pillOffset)
                        .width(segmentWidth)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(22.dp))
                        .background(extended.signalVermilion)
                )

                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    destinations.forEach { dest ->
                        val selected = selectedIndex == dest.index
                        val contentColor by animateColorAsState(
                            targetValue = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            animationSpec = ZenithSprings.ColorSmooth,
                            label = "dock_content"
                        )
                        val iconScale by animateFloatAsState(
                            targetValue = if (selected) 1.12f else 0.98f,
                            animationSpec = ZenithSprings.FloatBouncy,
                            label = "dock_icon_scale"
                        )

                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .defaultMinSize(minHeight = 48.dp)
                                .zenithBounceClickable(
                                    pressedScale = 0.91f,
                                    hapticEnabled = hapticsEnabled,
                                    onClick = { onSelect(dest.index) }
                                )
                                .testTag(dest.testTag)
                                .padding(horizontal = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                contentDescription = dest.label,
                                tint = contentColor,
                                modifier = Modifier
                                    .size(19.dp)
                                    .graphicsLayer {
                                        scaleX = iconScale
                                        scaleY = iconScale
                                    }
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = dest.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = contentColor,
                                maxLines = 1
                            )
                            AnimatedVisibility(
                                visible = dest.badgeCount > 0,
                                enter = scaleIn(ZenithSprings.FloatBouncy) + fadeIn(ZenithSprings.FloatGentle),
                                exit = scaleOut(ZenithSprings.FloatGentle) + fadeOut(ZenithSprings.FloatGentle)
                            ) {
                                Row {
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(
                                                if (selected) Color.White.copy(alpha = 0.24f)
                                                else extended.signalVermilionBg
                                            )
                                            .padding(horizontal = 5.dp, vertical = 1.dp)
                                    ) {
                                        Text(
                                            text = dest.badgeCount.toString(),
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                            color = if (selected) Color.White else extended.signalVermilion
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SideInstrumentRail(
    selectedIndex: Int,
    pendingCount: Int,
    hapticsEnabled: Boolean,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val extended = DarkroomTheme.colors
    val destinations = remember(pendingCount) {
        listOf(
            DockDestination(0, "VAULT", Icons.Filled.PhotoLibrary, Icons.Outlined.PhotoLibrary, pendingCount, "nav_rail_vault"),
            DockDestination(1, "STREAM", Icons.Filled.GraphicEq, Icons.Outlined.GraphicEq, 0, "nav_rail_stream"),
            DockDestination(2, "CONTROL", Icons.Filled.Tune, Icons.Outlined.Tune, 0, "nav_rail_control")
        )
    }

    Surface(
        modifier = modifier
            .fillMaxHeight()
            .width(96.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, extended.hairline)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            val itemHeight = 68.dp
            val spacing = 12.dp
            val pillY by animateDpAsState(
                targetValue = (itemHeight + spacing) * selectedIndex.coerceIn(0, destinations.lastIndex),
                animationSpec = ZenithSprings.DpBouncy,
                label = "rail_sliding_pill"
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(itemHeight * destinations.size + spacing * (destinations.size - 1))
            ) {
                Box(
                    modifier = Modifier
                        .offset(y = pillY)
                        .fillMaxWidth()
                        .height(itemHeight)
                        .clip(RoundedCornerShape(18.dp))
                        .background(extended.signalVermilion)
                )

                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(spacing),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    destinations.forEach { dest ->
                        val selected = selectedIndex == dest.index
                        val contentColor by animateColorAsState(
                            targetValue = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            animationSpec = ZenithSprings.ColorSmooth,
                            label = "rail_content_color"
                        )
                        val iconScale by animateFloatAsState(
                            targetValue = if (selected) 1.12f else 0.98f,
                            animationSpec = ZenithSprings.FloatBouncy,
                            label = "rail_icon_scale"
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(itemHeight)
                                .zenithBounceClickable(
                                    pressedScale = 0.92f,
                                    hapticEnabled = hapticsEnabled,
                                    onClick = { onSelect(dest.index) }
                                )
                                .testTag(dest.testTag),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                contentDescription = dest.label,
                                tint = contentColor,
                                modifier = Modifier
                                    .size(22.dp)
                                    .graphicsLayer {
                                        scaleX = iconScale
                                        scaleY = iconScale
                                    }
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = dest.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = contentColor
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ScreenshotLightboxDialog(
    screenshot: ScreenshotEntity,
    hapticsEnabled: Boolean,
    onDismiss: () -> Unit,
    onKeepForever: () -> Unit,
    onPurgeNow: () -> Unit,
    onShare: () -> Unit,
    onEdit: () -> Unit,
    onCopy: () -> Unit
) {
    val context = LocalContext.current
    val extended = DarkroomTheme.colors
    var previewBitmap by remember(screenshot.uriString) { mutableStateOf<Bitmap?>(null) }
    var copiedFeedback by remember { mutableStateOf(false) }

    val enterScale = remember { Animatable(0.90f) }
    val enterAlpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch { enterScale.animateTo(1f, ZenithSprings.FloatBouncy) }
        launch { enterAlpha.animateTo(1f, ZenithSprings.FloatGentle) }
    }

    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback) {
            delay(1400L)
            copiedFeedback = false
        }
    }

    LaunchedEffect(screenshot.uriString, screenshot.filePath) {
        previewBitmap = ThumbnailCache.loadThumbnail(
            context = context,
            uriString = screenshot.uriString,
            filePath = screenshot.filePath,
            reqWidth = 720,
            reqHeight = 1280
        )
    }

    val capturedFormatted = remember(screenshot.capturedTime) {
        SimpleDateFormat("MMM dd, HH:mm:ss", Locale.getDefault()).format(Date(screenshot.capturedTime))
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp)
                .graphicsLayer {
                    scaleX = enterScale.value
                    scaleY = enterScale.value
                    alpha = enterAlpha.value
                },
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, extended.hairline)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "FRAME #${screenshot.id.toString().padStart(3, '0')}",
                            style = MaterialTheme.typography.labelSmall,
                            color = extended.signalVermilion
                        )
                        Text(
                            text = screenshot.fileName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .defaultMinSize(48.dp, 48.dp)
                            .testTag("lightbox_close_button")
                    ) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Close preview")
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(290.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(extended.recessedSurface)
                        .border(1.dp, extended.hairline, RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    previewBitmap?.let { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = screenshot.fileName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    } ?: Text(
                        text = "PREVIEW UNAVAILABLE",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(extended.recessedSurface)
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    MetaCell("CAPTURED", capturedFormatted)
                    MetaCell("SIZE", formatBytes(screenshot.fileSizeBytes))
                    MetaCell("STATUS", screenshot.status)
                }

                if (screenshot.status != "DELETED") {
                    Spacer(modifier = Modifier.height(14.dp))
                    // Pure Icon Action Bar matching the Floating Capture HUD
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        ZenithIconActionPod(
                            icon = Icons.Rounded.DeleteOutline,
                            contentDescription = "Purge",
                            containerColor = extended.signalCrimsonBg,
                            iconTint = extended.signalCrimson,
                            hapticEnabled = hapticsEnabled,
                            onClick = { onPurgeNow(); onDismiss() },
                            modifier = Modifier.testTag("lightbox_purge_button")
                        )
                        ZenithIconActionPod(
                            icon = Icons.Rounded.Share,
                            contentDescription = "Share",
                            containerColor = extended.signalCyanBg,
                            iconTint = extended.signalCyan,
                            hapticEnabled = hapticsEnabled,
                            onClick = { onShare(); onDismiss() }
                        )
                        ZenithIconActionPod(
                            icon = Icons.Rounded.Edit,
                            contentDescription = "Edit",
                            containerColor = extended.signalVermilionBg,
                            iconTint = extended.signalVermilion,
                            hapticEnabled = hapticsEnabled,
                            onClick = { onEdit(); onDismiss() }
                        )
                        ZenithIconActionPod(
                            icon = if (copiedFeedback) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                            contentDescription = "Copy",
                            containerColor = if (copiedFeedback) extended.signalMintBg else extended.recessedSurface,
                            iconTint = if (copiedFeedback) extended.signalMint else MaterialTheme.colorScheme.onSurface,
                            borderColor = if (copiedFeedback) extended.signalMint.copy(alpha = 0.4f) else extended.hairline,
                            hapticEnabled = hapticsEnabled,
                            onClick = {
                                onCopy()
                                copiedFeedback = true
                            }
                        )
                        ZenithIconActionPod(
                            icon = Icons.Rounded.BookmarkAdded,
                            contentDescription = "Keep Forever",
                            containerColor = extended.signalMintBg,
                            iconTint = extended.signalMint,
                            hapticEnabled = hapticsEnabled,
                            onClick = { onKeepForever(); onDismiss() },
                            modifier = Modifier.testTag("lightbox_keep_button")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetaCell(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
