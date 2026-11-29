package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ScreenshotEntity
import com.example.data.ThumbnailCache
import com.example.ui.ScreenshotFeed
import com.example.ui.VaultFilter
import com.example.ui.components.CountdownProgressBar
import com.example.ui.components.ZenithIconActionPod
import com.example.ui.components.ZenithSlidingSegmentedControl
import com.example.ui.components.zenithBounceClickable
import com.example.ui.formatBytes
import com.example.ui.theme.AppTheme
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val TIMER_PRESETS = listOf(1L to "1m", 5L to "5m", 15L to "15m", 60L to "1h", 1440L to "24h")

fun LazyListScope.screenshotFeedSection(
    feed: ScreenshotFeed,
    activeFilter: VaultFilter,
    pendingCount: Int,
    hapticsEnabled: Boolean,
    onSelectFilter: (VaultFilter) -> Unit,
    onKeepAllPending: () -> Unit,
    onInspectFrame: (ScreenshotEntity) -> Unit,
    onKeepForever: (Long) -> Unit,
    onDeleteImmediately: (ScreenshotEntity) -> Unit,
    onReschedule: (ScreenshotEntity, Long) -> Unit,
    onShare: (ScreenshotEntity) -> Unit,
    onEdit: (ScreenshotEntity) -> Unit,
    onCopy: (ScreenshotEntity) -> Unit
) {
    item(key = "feed_header", contentType = "header") {
        FeedFilterHeader(
            activeFilter = activeFilter,
            pendingCount = pendingCount,
            hapticsEnabled = hapticsEnabled,
            onSelectFilter = onSelectFilter,
            onKeepAllPending = onKeepAllPending
        )
    }

    if (feed.items.isEmpty()) {
        item(key = "feed_empty", contentType = "empty") {
            EmptyScreenshotsCard(activeFilter = activeFilter)
        }
    } else {
        items(
            items = feed.items,
            key = { it.id },
            contentType = { "screenshot_card" }
        ) { frame ->
            ScreenshotItemCard(
                screenshot = frame,
                hapticsEnabled = hapticsEnabled,
                onInspect = { onInspectFrame(frame) },
                onKeepForever = { onKeepForever(frame.id) },
                onDeleteImmediately = { onDeleteImmediately(frame) },
                onReschedule = { minutes -> onReschedule(frame, minutes) },
                onShare = { onShare(frame) },
                onEdit = { onEdit(frame) },
                onCopy = { onCopy(frame) }
            )
        }
    }
}

@Composable
private fun FeedFilterHeader(
    activeFilter: VaultFilter,
    pendingCount: Int,
    hapticsEnabled: Boolean,
    onSelectFilter: (VaultFilter) -> Unit,
    onKeepAllPending: () -> Unit
) {
    val semantic = AppTheme.semantic

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Screenshots",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground
            )

            if (activeFilter == VaultFilter.PENDING && pendingCount > 1) {
                TextButton(
                    onClick = onKeepAllPending,
                    modifier = Modifier.testTag("keep_all_pending_button"),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Keep all",
                        tint = semantic.mint,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = stringResource(R.string.action_keep_all),
                        style = MaterialTheme.typography.labelLarge,
                        color = semantic.mint
                    )
                }
            }
        }

        ZenithSlidingSegmentedControl(
            items = VaultFilter.entries,
            selectedItem = activeFilter,
            onSelect = onSelectFilter,
            labelProvider = { it.label },
            testTagProvider = { "vault_filter_${it.name.lowercase()}" },
            height = 44.dp,
            hapticsEnabled = hapticsEnabled
        )
    }
}

@Composable
private fun ScreenshotItemCard(
    screenshot: ScreenshotEntity,
    hapticsEnabled: Boolean,
    onInspect: () -> Unit,
    onKeepForever: () -> Unit,
    onDeleteImmediately: () -> Unit,
    onReschedule: (Long) -> Unit,
    onShare: () -> Unit,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val semantic = AppTheme.semantic
    var showReschedule by remember { mutableStateOf(false) }
    var copiedFeedback by remember { mutableStateOf(false) }

    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback) {
            delay(1300L)
            copiedFeedback = false
        }
    }

    var thumbnail by remember(screenshot.uriString) {
        mutableStateOf(ThumbnailCache.getCached("${screenshot.uriString}|180|240"))
    }
    LaunchedEffect(screenshot.uriString, screenshot.filePath) {
        if (thumbnail == null) {
            thumbnail = ThumbnailCache.loadThumbnail(
                context = context,
                uriString = screenshot.uriString,
                filePath = screenshot.filePath,
                reqWidth = 180,
                reqHeight = 240
            )
        }
    }

    val capturedLabel = remember(screenshot.capturedTime) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(screenshot.capturedTime))
    }

    val isPending = screenshot.status == "PENDING"
    val isDeleted = screenshot.status == "DELETED"
    val hasActiveTimer = isPending && screenshot.deletionTime > 0L

    val cardBorder = if (hasActiveTimer) {
        semantic.amber.copy(alpha = 0.40f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("frame_card_${screenshot.id}"),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, cardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 58.dp, height = 78.dp)
                        .zenithBounceClickable(
                            pressedScale = 0.92f,
                            hapticEnabled = hapticsEnabled,
                            onClick = onInspect
                        )
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .testTag("frame_thumbnail_${screenshot.id}"),
                    contentAlignment = Alignment.Center
                ) {
                    thumbnail?.let { img ->
                        Image(
                            bitmap = img,
                            contentDescription = screenshot.fileName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } ?: Icon(
                        imageVector = Icons.Rounded.Image,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.size(22.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = screenshot.fileName,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        StatusChip(status = screenshot.status, hasTimer = hasActiveTimer)
                    }

                    Spacer(modifier = Modifier.height(3.dp))

                    val meta = remember(capturedLabel, screenshot.fileSizeBytes) {
                        if (screenshot.fileSizeBytes > 0L) {
                            "$capturedLabel · ${formatBytes(screenshot.fileSizeBytes)}"
                        } else {
                            capturedLabel
                        }
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (hasActiveTimer) {
                        Spacer(modifier = Modifier.height(8.dp))
                        CountdownProgressBar(
                            capturedTime = screenshot.capturedTime,
                            deletionTime = screenshot.deletionTime,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ZenithIconActionPod(
                    icon = Icons.Rounded.DeleteOutline,
                    contentDescription = if (isDeleted) "Remove Record" else "Delete Now",
                    containerColor = semantic.crimsonBg,
                    iconTint = semantic.crimson,
                    size = 44.dp,
                    iconSize = 19.dp,
                    cornerRadius = 14.dp,
                    hapticEnabled = hapticsEnabled,
                    onClick = onDeleteImmediately,
                    modifier = Modifier.testTag("frame_purge_${screenshot.id}")
                )

                if (!isDeleted) {
                    ZenithIconActionPod(
                        icon = Icons.Rounded.Timer,
                        contentDescription = "Auto-delete timer",
                        containerColor = if (showReschedule) semantic.amber else semantic.amberBg,
                        iconTint = if (showReschedule) Color.White else semantic.amber,
                        size = 44.dp,
                        iconSize = 19.dp,
                        cornerRadius = 14.dp,
                        hapticEnabled = hapticsEnabled,
                        onClick = { showReschedule = !showReschedule },
                        modifier = Modifier.testTag("frame_timer_toggle_${screenshot.id}")
                    )

                    ZenithIconActionPod(
                        icon = Icons.Rounded.Share,
                        contentDescription = "Share",
                        containerColor = semantic.cyanBg,
                        iconTint = semantic.cyan,
                        size = 44.dp,
                        iconSize = 18.dp,
                        cornerRadius = 14.dp,
                        hapticEnabled = hapticsEnabled,
                        onClick = onShare
                    )

                    ZenithIconActionPod(
                        icon = Icons.Rounded.Edit,
                        contentDescription = "Edit",
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                        size = 44.dp,
                        iconSize = 18.dp,
                        cornerRadius = 14.dp,
                        hapticEnabled = hapticsEnabled,
                        onClick = onEdit
                    )

                    ZenithIconActionPod(
                        icon = if (copiedFeedback) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = "Copy",
                        containerColor = if (copiedFeedback) semantic.mintBg else MaterialTheme.colorScheme.surfaceVariant,
                        iconTint = if (copiedFeedback) semantic.mint else MaterialTheme.colorScheme.onSurface,
                        size = 44.dp,
                        iconSize = 18.dp,
                        cornerRadius = 14.dp,
                        hapticEnabled = hapticsEnabled,
                        onClick = {
                            onCopy()
                            copiedFeedback = true
                        }
                    )

                    if (isPending) {
                        ZenithIconActionPod(
                            icon = Icons.Rounded.BookmarkAdded,
                            contentDescription = "Keep Forever",
                            containerColor = semantic.mintBg,
                            iconTint = semantic.mint,
                            size = 44.dp,
                            iconSize = 19.dp,
                            cornerRadius = 14.dp,
                            hapticEnabled = hapticsEnabled,
                            onClick = onKeepForever,
                            modifier = Modifier.testTag("frame_keep_${screenshot.id}")
                        )
                    }
                }
            }

            if (showReschedule && !isDeleted) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TIMER_PRESETS.forEach { (minutes, label) ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 40.dp)
                                .zenithBounceClickable(
                                    pressedScale = 0.90f,
                                    hapticEnabled = hapticsEnabled,
                                    onClick = {
                                        onReschedule(minutes)
                                        showReschedule = false
                                    }
                                )
                                .clip(RoundedCornerShape(12.dp))
                                .background(semantic.amberBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = semantic.amber
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusChip(status: String, hasTimer: Boolean) {
    val semantic = AppTheme.semantic
    val bg: Color
    val fg: Color
    val label: String
    when {
        status == "KEPT" -> {
            bg = semantic.mintBg
            fg = semantic.mint
            label = "Kept"
        }
        status == "DELETED" -> {
            bg = MaterialTheme.colorScheme.surfaceVariant
            fg = MaterialTheme.colorScheme.onSurfaceVariant
            label = "Deleted"
        }
        hasTimer -> {
            bg = semantic.amberBg
            fg = semantic.amber
            label = "Timed"
        }
        else -> {
            bg = MaterialTheme.colorScheme.primaryContainer
            fg = MaterialTheme.colorScheme.onPrimaryContainer
            label = "Pending"
        }
    }

    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = fg
        )
    }
}

@Composable
private fun EmptyScreenshotsCard(
    activeFilter: VaultFilter,
    modifier: Modifier = Modifier
) {
    val (title, subtitle) = when (activeFilter) {
        VaultFilter.PENDING -> "No pending screenshots" to "New screenshots appear here automatically."
        VaultFilter.KEPT -> "No kept screenshots" to "Screenshots you keep appear here."
        VaultFilter.DELETED -> "No deletion history" to "Auto-deleted screenshots appear here."
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 36.dp, horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PhotoCamera,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(26.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}
