package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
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
import com.example.ui.theme.AppTheme
import com.example.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MonitorHeroCard(
    isEngineActive: Boolean,
    engineMode: MonitorEngineMode,
    defaultAutoDeleteMinutes: Long,
    stats: DashboardStats,
    hapticsEnabled: Boolean,
    onToggleService: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = AppTheme.semantic
    val cardBg = if (isEngineActive) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (semantic.isDark) 0.42f else 0.55f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    val cardBorder = if (isEngineActive) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val badgeBg = if (isEngineActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
    val badgeTint = if (isEngineActive) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    val buttonBg = if (isEngineActive) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.primary
    val buttonFg = if (isEngineActive) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onPrimary

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = cardBg,
        border = BorderStroke(1.dp, cardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(badgeBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = badgeTint,
                        modifier = Modifier.size(24.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isEngineActive) stringResource(R.string.engine_live) else stringResource(R.string.engine_standby),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${engineMode.label} · ${formatDurationMinutes(defaultAutoDeleteMinutes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Surface(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .zenithBounceClickable(
                            pressedScale = 0.92f,
                            hapticEnabled = hapticsEnabled,
                            hapticType = HapticFeedbackType.LongPress,
                            onClick = onToggleService
                        )
                        .testTag("engine_toggle_button"),
                    shape = CircleShape,
                    color = buttonBg,
                    border = if (isEngineActive) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (isEngineActive) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isEngineActive) "Pause" else "Start",
                            tint = buttonFg,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (isEngineActive) stringResource(R.string.engine_stop) else stringResource(R.string.engine_start),
                            style = MaterialTheme.typography.labelLarge,
                            color = buttonFg
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = if (semantic.isDark) 0.72f else 0.88f))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                HeroStatCell(
                    label = "Cleared",
                    value = formatBytes(stats.savedBytes),
                    accent = MaterialTheme.colorScheme.primary
                )
                HeroStatCell(
                    label = "Pending",
                    value = stats.pendingDeletions.toString(),
                    accent = semantic.amber
                )
                HeroStatCell(
                    label = "Kept",
                    value = stats.totalKept.toString(),
                    accent = semantic.mint
                )
                HeroStatCell(
                    label = "Deleted",
                    value = stats.totalDeleted.toString(),
                    accent = semantic.crimson
                )
            }
        }
    }
}

@Composable
private fun HeroStatCell(
    label: String,
    value: String,
    accent: Color
) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFamily),
            color = accent,
            maxLines = 1
        )
    }
}

/**
 * Self-contained countdown progress bar.
 * Runs its 1-second tick strictly inside this composable scope so parent lists and screens
 * experience ZERO recompositions while timers count down.
 */
@Composable
fun CountdownProgressBar(
    capturedTime: Long,
    deletionTime: Long,
    modifier: Modifier = Modifier
) {
    val semantic = AppTheme.semantic
    var nowMillis by remember(deletionTime) { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(deletionTime) {
        while (nowMillis < deletionTime) {
            delay(1000L)
            nowMillis = System.currentTimeMillis()
        }
    }

    val remaining = (deletionTime - nowMillis).coerceAtLeast(0L)
    val totalDuration = (deletionTime - capturedTime).coerceAtLeast(60_000L)
    val targetFraction = (remaining.toFloat() / totalDuration.toFloat()).coerceIn(0.02f, 1f)
    val barColor = if (remaining <= 30_000L) semantic.crimson else semantic.amber

    val timeLabel = remember(remaining / 1000L) {
        if (remaining <= 0L) {
            "Deleting..."
        } else {
            val totalSecs = remaining / 1000L
            val hours = totalSecs / 3600L
            val mins = (totalSecs % 3600L) / 60L
            val secs = totalSecs % 60L
            if (hours > 0L) String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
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
                text = "Auto-delete",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = timeLabel,
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                color = barColor
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(0f, 0.5f)
                        scaleX = targetFraction
                    }
                    .clip(CircleShape)
                    .background(barColor)
            )
        }
    }
}

private data class NavDestination(
    val index: Int,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val badgeCount: Int,
    val testTag: String
)

@Composable
fun FloatingNavDock(
    selectedIndex: Int,
    pendingCount: Int,
    hapticsEnabled: Boolean,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val destinations = remember(pendingCount) {
        listOf(
            NavDestination(0, "Screenshots", Icons.Filled.PhotoLibrary, Icons.Outlined.PhotoLibrary, pendingCount, "nav_tab_vault"),
            NavDestination(1, "Settings", Icons.Filled.Settings, Icons.Outlined.Settings, 0, "nav_tab_control")
        )
    }
    var innerWidthPx by remember { mutableIntStateOf(0) }
    val segmentWidthPx = if (innerWidthPx > 0) innerWidthPx.toFloat() / destinations.size else 0f
    val segmentWidthDp = with(density) { segmentWidthPx.toDp() }
    val targetPx = segmentWidthPx * selectedIndex.coerceIn(0, destinations.lastIndex)
    val pillTx by animateFloatAsState(
        targetValue = targetPx,
        animationSpec = ZenithSprings.FloatPillGlide,
        label = "dock_tx"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 32.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = 0.dp
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .padding(5.dp)
                    .onSizeChanged { innerWidthPx = it.width }
            ) {
                if (innerWidthPx > 0) {
                    Box(
                        modifier = Modifier
                            .width(segmentWidthDp)
                            .fillMaxHeight()
                            .graphicsLayer { translationX = pillTx }
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    destinations.forEach { dest ->
                        val selected = selectedIndex == dest.index
                        val contentColor = if (selected) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }

                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .defaultMinSize(minHeight = 48.dp)
                                .zenithBounceClickable(
                                    pressedScale = 0.92f,
                                    hapticEnabled = hapticsEnabled,
                                    onClick = { onSelect(dest.index) }
                                )
                                .testTag(dest.testTag)
                                .padding(horizontal = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                contentDescription = dest.label,
                                tint = contentColor,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(7.dp))
                            Text(
                                text = dest.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = contentColor,
                                maxLines = 1
                            )
                            if (dest.badgeCount > 0) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(
                                            if (selected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.22f)
                                            else MaterialTheme.colorScheme.primaryContainer
                                        )
                                        .padding(horizontal = 6.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        text = dest.badgeCount.toString(),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer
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

@Composable
fun AdaptiveNavRail(
    selectedIndex: Int,
    pendingCount: Int,
    hapticsEnabled: Boolean,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val destinations = remember(pendingCount) {
        listOf(
            NavDestination(0, "Home", Icons.Filled.PhotoLibrary, Icons.Outlined.PhotoLibrary, pendingCount, "nav_rail_vault"),
            NavDestination(1, "Settings", Icons.Filled.Settings, Icons.Outlined.Settings, 0, "nav_rail_control")
        )
    }

    Surface(
        modifier = modifier
            .fillMaxHeight()
            .width(92.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            val itemHeight = 68.dp
            val spacing = 12.dp
            val targetPx = with(density) {
                ((itemHeight + spacing) * selectedIndex.coerceIn(0, destinations.lastIndex)).toPx()
            }
            val pillTy by animateFloatAsState(
                targetValue = targetPx,
                animationSpec = ZenithSprings.FloatPillGlide,
                label = "rail_ty"
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(itemHeight * destinations.size + spacing * (destinations.size - 1))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(itemHeight)
                        .graphicsLayer { translationY = pillTy }
                        .clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.primary)
                )

                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(spacing),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    destinations.forEach { dest ->
                        val selected = selectedIndex == dest.index
                        val contentColor = if (selected) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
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
                                modifier = Modifier.size(22.dp)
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
    val semantic = AppTheme.semantic
    var previewBitmap by remember(screenshot.uriString) { mutableStateOf<ImageBitmap?>(null) }
    var copiedFeedback by remember { mutableStateOf(false) }

    val enterScale = remember { Animatable(0.92f) }
    val enterAlpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch { enterScale.animateTo(1f, ZenithSprings.FloatBouncy) }
        launch { enterAlpha.animateTo(1f, tween(130)) }
    }

    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback) {
            delay(1300L)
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
        SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(screenshot.capturedTime))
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
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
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
                            text = screenshot.fileName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "$capturedFormatted · ${formatBytes(screenshot.fileSizeBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .defaultMinSize(48.dp, 48.dp)
                            .testTag("lightbox_close_button")
                    ) {
                        Icon(imageVector = Icons.Rounded.Close, contentDescription = "Close")
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    previewBitmap?.let { img ->
                        Image(
                            bitmap = img,
                            contentDescription = screenshot.fileName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    } ?: Text(
                        text = "Preview unavailable",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (screenshot.status != "DELETED") {
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        ZenithIconActionPod(
                            icon = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete",
                            containerColor = semantic.crimsonBg,
                            iconTint = semantic.crimson,
                            hapticEnabled = hapticsEnabled,
                            onClick = { onPurgeNow(); onDismiss() },
                            modifier = Modifier.testTag("lightbox_purge_button")
                        )
                        ZenithIconActionPod(
                            icon = Icons.Rounded.Share,
                            contentDescription = "Share",
                            containerColor = semantic.cyanBg,
                            iconTint = semantic.cyan,
                            hapticEnabled = hapticsEnabled,
                            onClick = { onShare(); onDismiss() }
                        )
                        ZenithIconActionPod(
                            icon = Icons.Rounded.Edit,
                            contentDescription = "Edit",
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                            hapticEnabled = hapticsEnabled,
                            onClick = { onEdit(); onDismiss() }
                        )
                        ZenithIconActionPod(
                            icon = if (copiedFeedback) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                            contentDescription = "Copy",
                            containerColor = if (copiedFeedback) semantic.mintBg else MaterialTheme.colorScheme.surfaceVariant,
                            iconTint = if (copiedFeedback) semantic.mint else MaterialTheme.colorScheme.onSurface,
                            hapticEnabled = hapticsEnabled,
                            onClick = {
                                onCopy()
                                copiedFeedback = true
                            }
                        )
                        ZenithIconActionPod(
                            icon = Icons.Rounded.BookmarkAdded,
                            contentDescription = "Keep Forever",
                            containerColor = semantic.mintBg,
                            iconTint = semantic.mint,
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
