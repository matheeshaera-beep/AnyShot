package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.ScreenshotEntity
import com.example.data.ThumbnailCache
import com.example.ui.VaultFilter
import com.example.ui.components.SegmentedCountdownStrip
import com.example.ui.components.ZenithIconActionPod
import com.example.ui.components.ZenithSlidingSegmentedControl
import com.example.ui.components.ZenithSprings
import com.example.ui.components.zenithBounceClickable
import com.example.ui.formatBytes
import com.example.ui.theme.DarkroomTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

fun LazyListScope.vaultContactSheetSection(
    screenshots: List<ScreenshotEntity>,
    activeFilter: VaultFilter,
    pendingCount: Int,
    nowMillis: Long,
    hapticsEnabled: Boolean,
    onSelectFilter: (VaultFilter) -> Unit,
    onKeepAllPending: () -> Unit,
    onSimulateCapture: () -> Unit,
    onInspectFrame: (ScreenshotEntity) -> Unit,
    onKeepForever: (Long) -> Unit,
    onDeleteImmediately: (ScreenshotEntity) -> Unit,
    onReschedule: (ScreenshotEntity, Long) -> Unit,
    onShare: (ScreenshotEntity) -> Unit,
    onEdit: (ScreenshotEntity) -> Unit,
    onCopy: (ScreenshotEntity) -> Unit
) {
    item(key = "vault_header") {
        VaultFilterHeader(
            activeFilter = activeFilter,
            pendingCount = pendingCount,
            hapticsEnabled = hapticsEnabled,
            onSelectFilter = onSelectFilter,
            onKeepAllPending = onKeepAllPending
        )
    }

    if (screenshots.isEmpty()) {
        item(key = "vault_empty") {
            DarkroomEmptyVaultCard(
                activeFilter = activeFilter,
                onSimulateCapture = onSimulateCapture,
                modifier = Modifier.animateItem(
                    fadeInSpec = ZenithSprings.FloatGentle,
                    placementSpec = ZenithSprings.SpatialBouncy,
                    fadeOutSpec = ZenithSprings.FloatGentle
                )
            )
        }
    } else {
        items(
            items = screenshots,
            key = { it.id }
        ) { frame ->
            ContactSheetFrameCard(
                screenshot = frame,
                nowMillis = nowMillis,
                hapticsEnabled = hapticsEnabled,
                onInspect = { onInspectFrame(frame) },
                onKeepForever = { onKeepForever(frame.id) },
                onDeleteImmediately = { onDeleteImmediately(frame) },
                onReschedule = { minutes -> onReschedule(frame, minutes) },
                onShare = { onShare(frame) },
                onEdit = { onEdit(frame) },
                onCopy = { onCopy(frame) },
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
private fun VaultFilterHeader(
    activeFilter: VaultFilter,
    pendingCount: Int,
    hapticsEnabled: Boolean,
    onSelectFilter: (VaultFilter) -> Unit,
    onKeepAllPending: () -> Unit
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
            Text(
                text = "CONTACT SHEET",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (activeFilter == VaultFilter.PENDING && pendingCount > 1) {
                TextButton(
                    onClick = onKeepAllPending,
                    modifier = Modifier.testTag("keep_all_pending_button"),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = "Keep all",
                        tint = extended.signalMint,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = stringResource(R.string.action_keep_all),
                        style = MaterialTheme.typography.labelMedium,
                        color = extended.signalMint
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
            height = 42.dp,
            hapticsEnabled = hapticsEnabled
        )
    }
}

@Composable
private fun ContactSheetFrameCard(
    screenshot: ScreenshotEntity,
    nowMillis: Long,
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
    val extended = DarkroomTheme.colors
    var showReschedule by remember { mutableStateOf(false) }
    var copiedFeedback by remember { mutableStateOf(false) }

    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback) {
            delay(1300L)
            copiedFeedback = false
        }
    }

    var bitmap by remember(screenshot.uriString) {
        mutableStateOf(ThumbnailCache.getCached("${screenshot.uriString}|180|240"))
    }
    LaunchedEffect(screenshot.uriString, screenshot.filePath) {
        if (bitmap == null) {
            bitmap = ThumbnailCache.loadThumbnail(
                context = context,
                uriString = screenshot.uriString,
                filePath = screenshot.filePath,
                reqWidth = 180,
                reqHeight = 240
            )
        }
    }

    val capturedLabel = remember(screenshot.capturedTime) {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(screenshot.capturedTime))
    }

    val isPending = screenshot.status == "PENDING"
    val isKept = screenshot.status == "KEPT"
    val isDeleted = screenshot.status == "DELETED"
    val hasActiveTimer = isPending && screenshot.deletionTime > 0L

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("frame_card_${screenshot.id}"),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (hasActiveTimer) extended.signalAmber.copy(alpha = 0.45f) else extended.hairline
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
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
                        text = "FRM #${screenshot.id.toString().padStart(3, '0')}",
                        style = MaterialTheme.typography.labelSmall,
                        color = extended.signalVermilion
                    )
                    Text(
                        text = "• $capturedLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (screenshot.fileSizeBytes > 0L) {
                        Text(
                            text = "• ${formatBytes(screenshot.fileSizeBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                StatusPillBadge(status = screenshot.status, hasTimer = hasActiveTimer)
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 62.dp, height = 84.dp)
                        .zenithBounceClickable(
                            pressedScale = 0.92f,
                            hapticEnabled = hapticsEnabled,
                            onClick = onInspect
                        )
                        .clip(RoundedCornerShape(12.dp))
                        .background(extended.recessedSurface)
                        .border(1.dp, extended.hairline, RoundedCornerShape(12.dp))
                        .testTag("frame_thumbnail_${screenshot.id}"),
                    contentAlignment = Alignment.Center
                ) {
                    bitmap?.let { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Inspect ${screenshot.fileName}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } ?: Icon(
                        imageVector = Icons.Default.Image,
                        contentDescription = "No preview",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.size(22.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = screenshot.fileName,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    when {
                        hasActiveTimer -> {
                            SegmentedCountdownStrip(
                                capturedTime = screenshot.capturedTime,
                                deletionTime = screenshot.deletionTime,
                                nowMillis = nowMillis,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        isPending -> {
                            Text(
                                text = "Awaiting action",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        isKept -> {
                            Text(
                                text = "Saved permanently",
                                style = MaterialTheme.typography.bodySmall,
                                color = extended.signalMint
                            )
                        }
                        isDeleted -> {
                            Text(
                                text = "Removed from device",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Pure Icon-Only Tactile Action Row (matches Floating HUD language!)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ZenithIconActionPod(
                    icon = Icons.Rounded.DeleteOutline,
                    contentDescription = if (isDeleted) "Remove Record" else "Purge Now",
                    containerColor = extended.signalCrimsonBg,
                    iconTint = extended.signalCrimson,
                    size = 44.dp,
                    iconSize = 19.dp,
                    cornerRadius = 13.dp,
                    hapticEnabled = hapticsEnabled,
                    onClick = onDeleteImmediately,
                    modifier = Modifier.testTag("frame_purge_${screenshot.id}")
                )

                if (!isDeleted) {
                    ZenithIconActionPod(
                        icon = Icons.Rounded.Timer,
                        contentDescription = "Schedule Auto-Delete",
                        containerColor = if (showReschedule) extended.signalAmber else extended.signalAmberBg,
                        iconTint = if (showReschedule) Color.White else extended.signalAmber,
                        size = 44.dp,
                        iconSize = 19.dp,
                        cornerRadius = 13.dp,
                        hapticEnabled = hapticsEnabled,
                        onClick = { showReschedule = !showReschedule },
                        modifier = Modifier.testTag("frame_timer_toggle_${screenshot.id}")
                    )

                    ZenithIconActionPod(
                        icon = Icons.Rounded.Share,
                        contentDescription = "Share Screenshot",
                        containerColor = extended.signalCyanBg,
                        iconTint = extended.signalCyan,
                        size = 44.dp,
                        iconSize = 18.dp,
                        cornerRadius = 13.dp,
                        hapticEnabled = hapticsEnabled,
                        onClick = onShare
                    )

                    ZenithIconActionPod(
                        icon = Icons.Rounded.Edit,
                        contentDescription = "Edit Screenshot",
                        containerColor = extended.signalVermilionBg,
                        iconTint = extended.signalVermilion,
                        size = 44.dp,
                        iconSize = 18.dp,
                        cornerRadius = 13.dp,
                        hapticEnabled = hapticsEnabled,
                        onClick = onEdit
                    )

                    ZenithIconActionPod(
                        icon = if (copiedFeedback) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = "Copy to Clipboard",
                        containerColor = if (copiedFeedback) extended.signalMintBg else extended.recessedSurface,
                        iconTint = if (copiedFeedback) extended.signalMint else MaterialTheme.colorScheme.onSurface,
                        borderColor = if (copiedFeedback) extended.signalMint.copy(alpha = 0.4f) else extended.hairline,
                        size = 44.dp,
                        iconSize = 18.dp,
                        cornerRadius = 13.dp,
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
                            containerColor = extended.signalMintBg,
                            iconTint = extended.signalMint,
                            size = 44.dp,
                            iconSize = 19.dp,
                            cornerRadius = 13.dp,
                            hapticEnabled = hapticsEnabled,
                            onClick = onKeepForever,
                            modifier = Modifier.testTag("frame_keep_${screenshot.id}")
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = showReschedule && !isDeleted,
                enter = fadeIn(ZenithSprings.FloatGentle) + expandVertically(),
                exit = fadeOut(ZenithSprings.FloatGentle) + shrinkVertically()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val presets = listOf(1L to "1M", 5L to "5M", 15L to "15M", 60L to "1H", 1440L to "24H")
                    presets.forEach { (minutes, label) ->
                        Surface(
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
                                .clip(RoundedCornerShape(10.dp)),
                            shape = RoundedCornerShape(10.dp),
                            color = extended.signalAmberBg,
                            border = BorderStroke(1.dp, extended.signalAmber.copy(alpha = 0.35f))
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = extended.signalAmber
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusPillBadge(status: String, hasTimer: Boolean) {
    val extended = DarkroomTheme.colors
    val (bg, fg, label) = when {
        status == "KEPT" -> Triple(extended.signalMintBg, extended.signalMint, "KEPT")
        status == "DELETED" -> Triple(extended.recessedSurface, MaterialTheme.colorScheme.onSurfaceVariant, "PURGED")
        hasTimer -> Triple(extended.signalAmberBg, extended.signalAmber, "ARMED")
        else -> Triple(extended.signalCyanBg, extended.signalCyan, "STAGED")
    }
    val animBg by animateColorAsState(bg, ZenithSprings.ColorSmooth, label = "badge_bg")
    val animFg by animateColorAsState(fg, ZenithSprings.ColorSmooth, label = "badge_fg")

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(animBg)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        AnimatedContent(
            targetState = label,
            transitionSpec = {
                (scaleIn(ZenithSprings.FloatBouncy, initialScale = 0.8f) + fadeIn(ZenithSprings.FloatGentle)) togetherWith
                    (scaleOut(ZenithSprings.FloatGentle, targetScale = 0.8f) + fadeOut(ZenithSprings.FloatGentle))
            },
            label = "badge_label"
        ) { target ->
            Text(
                text = target,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                color = animFg
            )
        }
    }
}

@Composable
private fun DarkroomEmptyVaultCard(
    activeFilter: VaultFilter,
    onSimulateCapture: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extended = DarkroomTheme.colors
    val (title, subtitle) = when (activeFilter) {
        VaultFilter.PENDING -> "QUEUE EMPTY" to "Take a screenshot or simulate one below."
        VaultFilter.KEPT -> "NO ARCHIVED FRAMES" to "Kept screenshots appear here."
        VaultFilter.DELETED -> "NO PURGED HISTORY" to "Deleted screenshots appear here."
        VaultFilter.ALL -> "VAULT EMPTY" to "New screenshots appear here automatically."
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, extended.hairline)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clip(CircleShape)
                    .background(extended.recessedSurface)
                    .border(1.dp, extended.hairline, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.PhotoCamera,
                    contentDescription = null,
                    tint = extended.signalVermilion,
                    modifier = Modifier.size(26.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (activeFilter == VaultFilter.PENDING || activeFilter == VaultFilter.ALL) {
                Spacer(modifier = Modifier.height(18.dp))
                Button(
                    onClick = onSimulateCapture,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("empty_state_simulate_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = extended.signalVermilionBg,
                        contentColor = extended.signalVermilion
                    )
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Simulate", modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.action_simulate),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}
