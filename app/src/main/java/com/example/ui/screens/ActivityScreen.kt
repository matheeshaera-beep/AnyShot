package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.LogEntity
import com.example.ui.LogFilter
import com.example.ui.components.ZenithRollingText
import com.example.ui.components.ZenithSlidingSegmentedControl
import com.example.ui.components.ZenithSprings
import com.example.ui.theme.DarkroomTheme
import com.example.ui.theme.JetBrainsMonoFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun LazyListScope.telemetryStreamSection(
    logs: List<LogEntity>,
    activeFilter: LogFilter,
    hapticsEnabled: Boolean,
    onSelectFilter: (LogFilter) -> Unit,
    onClearLogs: () -> Unit
) {
    item(key = "telemetry_header") {
        TelemetryStreamHeader(
            activeFilter = activeFilter,
            logCount = logs.size,
            hapticsEnabled = hapticsEnabled,
            onSelectFilter = onSelectFilter,
            onClearLogs = onClearLogs
        )
    }

    if (logs.isEmpty()) {
        item(key = "telemetry_empty") {
            TelemetryEmptyCard(
                modifier = Modifier.animateItem(
                    fadeInSpec = ZenithSprings.FloatGentle,
                    placementSpec = ZenithSprings.SpatialBouncy,
                    fadeOutSpec = ZenithSprings.FloatGentle
                )
            )
        }
    } else {
        items(
            items = logs,
            key = { it.id }
        ) { entry ->
            TelemetryRowItem(
                logEntry = entry,
                modifier = Modifier.animateItem(
                    fadeInSpec = ZenithSprings.FloatGentle,
                    placementSpec = ZenithSprings.SpatialBouncy,
                    fadeOutSpec = ZenithSprings.FloatGentle
                )
            )
        }
    }
}

@Composable
private fun TelemetryStreamHeader(
    activeFilter: LogFilter,
    logCount: Int,
    hapticsEnabled: Boolean,
    onSelectFilter: (LogFilter) -> Unit,
    onClearLogs: () -> Unit
) {
    val extended = DarkroomTheme.colors

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "STREAM",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(extended.recessedSurface)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    ZenithRollingText(
                        text = logCount.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            TextButton(
                onClick = onClearLogs,
                modifier = Modifier.testTag("clear_logs_button"),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.DeleteSweep,
                    contentDescription = "Clear Stream",
                    tint = extended.signalCrimson,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.action_clear_logs),
                    style = MaterialTheme.typography.labelSmall,
                    color = extended.signalCrimson
                )
            }
        }

        ZenithSlidingSegmentedControl(
            items = LogFilter.entries,
            selectedItem = activeFilter,
            onSelect = onSelectFilter,
            labelProvider = { it.label },
            testTagProvider = { "log_filter_${it.name.lowercase()}" },
            height = 42.dp,
            hapticsEnabled = hapticsEnabled
        )
    }
}

@Composable
private fun TelemetryRowItem(
    logEntry: LogEntity,
    modifier: Modifier = Modifier
) {
    val extended = DarkroomTheme.colors
    val timeText = remember(logEntry.timestamp) {
        SimpleDateFormat("HH:mm:ss.SS", Locale.getDefault()).format(Date(logEntry.timestamp))
    }

    val (dotColor, badgeBg, badgeText) = when (logEntry.type) {
        "SUCCESS" -> Triple(extended.signalMint, extended.signalMintBg, "OK")
        "WARN" -> Triple(extended.signalAmber, extended.signalAmberBg, "WARN")
        "ERROR" -> Triple(extended.signalCrimson, extended.signalCrimsonBg, "ERR")
        else -> Triple(extended.signalCyan, extended.signalCyanBg, "INFO")
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, extended.hairline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(top = 4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(dotColor, CircleShape)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = timeText,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMonoFamily
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(badgeBg)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = dotColor
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = logEntry.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun TelemetryEmptyCard(modifier: Modifier = Modifier) {
    val extended = DarkroomTheme.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, extended.hairline)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Default.Terminal,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(30.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "STREAM QUIET",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "No activity recorded yet.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}
