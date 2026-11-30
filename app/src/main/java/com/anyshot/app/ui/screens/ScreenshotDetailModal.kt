package com.anyshot.app.ui.screens

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.anyshot.app.R
import com.anyshot.app.data.CollectionEntity
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.data.ThumbnailCache
import com.anyshot.app.service.PiiKind
import com.anyshot.app.service.PiiRedactionEngine
import com.anyshot.app.service.ScreenshotActions
import com.anyshot.app.ui.components.ExpressiveGroupedCard
import com.anyshot.app.ui.components.ExpressiveMorphChip
import com.anyshot.app.ui.components.GroupedCardPosition
import com.anyshot.app.ui.components.StatusPill
import com.anyshot.app.ui.components.formatBytes
import com.anyshot.app.ui.components.formatCountdown
import com.anyshot.app.ui.components.formatTimestamp
import com.anyshot.app.ui.components.zenithBounceClickable
import com.anyshot.app.ui.editor.EditorActivity
import com.anyshot.app.ui.theme.AppTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import java.util.Calendar

private val DetailUrlRegex = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE)

private data class InlineSmartAction(
    val label: String,
    val copyValue: String,
    val isSensitive: Boolean
)

private fun extractInlineSmartAction(ocrText: String?): InlineSmartAction? {
    val clean = ocrText?.trim().orEmpty()
    if (clean.isBlank()) return null
    val otp = PiiRedactionEngine.detectPiiMatches(clean)
        .firstOrNull { it.kind == PiiKind.OTP_CODE }
        ?.value
    if (!otp.isNullOrBlank()) {
        return InlineSmartAction(label = "Copy code $otp", copyValue = otp, isSensitive = true)
    }
    val url = DetailUrlRegex.find(clean)?.value
    if (!url.isNullOrBlank()) {
        val display = url.removePrefix("https://").removePrefix("http://").take(26)
        return InlineSmartAction(label = "Copy $display", copyValue = url, isSensitive = false)
    }
    val preview = clean.replace(Regex("\\s+"), " ").take(28)
    val ellipsis = if (clean.length > 28) "…" else ""
    return InlineSmartAction(label = "Copy \"$preview$ellipsis\"", copyValue = clean, isSensitive = false)
}

private val DetailTimerPresets = listOf(
    1L to "1m",
    5L to "5m",
    15L to "15m",
    60L to "1h",
    1440L to "24h"
)

/**
 * Calm Zenith screenshot viewer with edge-to-edge inset safety:
 * - Full-height zoomable preview canvas
 * - Expandable pull-up Details sheet for Collection, Note, Extracted Text (OCR), and Auto-Delete Timer
 * - 4 clear bottom actions (Keep, Edit, Share, Delete) protected by WindowInsets.safeDrawing
 * - Compact top-right overflow menu strictly for secondary actions: Pin, Reminder, Private Vault, Share & Delete
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenshotDetailModal(
    screenshot: ScreenshotEntity,
    collections: List<CollectionEntity>,
    siblings: List<ScreenshotEntity> = listOf(screenshot),
    initialOpenReminder: Boolean = false,
    onSelectScreenshotId: (Long) -> Unit = {},
    onDismiss: () -> Unit,
    onKeep: () -> Unit,
    onSetTimer: (minutes: Long) -> Unit,
    onTrash: () -> Unit,
    onShare: (burnAfter: Boolean) -> Unit,
    onPinToScreen: () -> Unit,
    onTogglePrivateVault: () -> Unit,
    onScanOcr: () -> Unit,
    onSaveNote: (String) -> Unit,
    onSelectCollection: (Long?) -> Unit,
    onSetReminder: (Long?, String) -> Unit
) {
    val context = LocalContext.current
    val semantic = AppTheme.semantic

    val pagerItems = remember(siblings, screenshot) {
        if (siblings.any { it.id == screenshot.id }) siblings else listOf(screenshot)
    }
    val currentIdx = remember(pagerItems, screenshot.id) {
        pagerItems.indexOfFirst { it.id == screenshot.id }.coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(initialPage = currentIdx) { pagerItems.size }

    var activeZoomScale by remember(screenshot.id) { mutableFloatStateOf(1f) }
    var noteText by remember(screenshot.id, screenshot.note) { mutableStateOf(screenshot.note.orEmpty()) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showDetailsSheet by remember { mutableStateOf(false) }
    var showReminderSheet by remember(screenshot.id, initialOpenReminder) { mutableStateOf(initialOpenReminder) }

    LaunchedEffect(currentIdx) {
        if (pagerState.currentPage != currentIdx && currentIdx in pagerItems.indices) {
            pagerState.scrollToPage(currentIdx)
        }
    }

    LaunchedEffect(pagerState, pagerItems) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page ->
                val target = pagerItems.getOrNull(page)
                if (target != null && target.id != screenshot.id) {
                    activeZoomScale = 1f
                    onSelectScreenshotId(target.id)
                }
            }
    }

    val collectionName = remember(screenshot.collectionId, collections) {
        collections.firstOrNull { it.id == screenshot.collectionId }?.name
    }
    val inlineSmartAction = remember(screenshot.ocrText) {
        extractInlineSmartAction(screenshot.ocrText)
    }

    BackHandler(onBack = onDismiss)

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Clean top header with strictly secondary overflow menu
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("detail_close_btn")
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_close))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = screenshot.sourceAppLabel ?: screenshot.fileName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val meta = buildString {
                            append(formatTimestamp(screenshot.capturedTime))
                            if (screenshot.fileSizeBytes > 0L) append(" · ${formatBytes(screenshot.fileSizeBytes)}")
                        }
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box {
                        IconButton(
                            onClick = { showOverflowMenu = true },
                            modifier = Modifier.testTag("detail_more_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = stringResource(R.string.detail_more_options)
                            )
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false },
                            shape = RoundedCornerShape(18.dp),
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            DropdownMenuItem(
                                text = { Text("Pin to screen") },
                                leadingIcon = {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_hud_pin),
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp)
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    onPinToScreen()
                                },
                                modifier = Modifier.testTag("detail_more_pin")
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(if (screenshot.reminderAtMillis != null) "Update reminder" else "Reminder")
                                },
                                leadingIcon = {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_hud_reminder),
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp)
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    showReminderSheet = true
                                },
                                modifier = Modifier.testTag("detail_more_reminder")
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(if (screenshot.isPrivateVault) "Remove from Private Vault" else "Private Vault")
                                },
                                leadingIcon = {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_ui_shield),
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp)
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    onTogglePrivateVault()
                                },
                                modifier = Modifier.testTag("detail_more_private")
                            )
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            DropdownMenuItem(
                                text = {
                                    Text("Share & delete", color = semantic.crimson)
                                },
                                leadingIcon = {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_ui_flame),
                                        contentDescription = null,
                                        tint = semantic.crimson,
                                        modifier = Modifier.size(20.dp)
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    onShare(true)
                                },
                                modifier = Modifier.testTag("detail_more_share_burn")
                            )
                        }
                    }
                }

                // Expansive Swipeable Zoomable Viewer
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                    contentAlignment = Alignment.Center
                ) {
                    HorizontalPager(
                        state = pagerState,
                        userScrollEnabled = activeZoomScale <= 1.05f,
                        key = { idx -> pagerItems.getOrNull(idx)?.id ?: idx.toLong() },
                        modifier = Modifier.fillMaxSize()
                    ) { page ->
                        val pageItem = pagerItems[page]
                        ZoomableScreenshotPage(
                            screenshot = pageItem,
                            onZoomChanged = { scale ->
                                if (pageItem.id == screenshot.id) {
                                    activeZoomScale = scale
                                }
                            }
                        )
                    }

                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (screenshot.status == "PENDING" && screenshot.deletionTime > 0L) {
                            val now = System.currentTimeMillis()
                            StatusPill(
                                label = if (screenshot.deletionTime <= now) {
                                    "Expired"
                                } else {
                                    "Deletes in ${formatCountdown(screenshot.deletionTime, now)}"
                                },
                                color = if (screenshot.deletionTime <= now) semantic.crimson else semantic.amber,
                                bgColor = if (screenshot.deletionTime <= now) MaterialTheme.colorScheme.errorContainer else semantic.amberBg,
                                mono = true
                            )
                        }
                        if (screenshot.reminderAtMillis != null && screenshot.reminderAtMillis > System.currentTimeMillis()) {
                            StatusPill(
                                label = "Reminder · ${formatTimestamp(screenshot.reminderAtMillis)}",
                                color = semantic.amber,
                                bgColor = semantic.amberBg
                            )
                        }
                        if (screenshot.isPrivateVault) {
                            StatusPill(
                                label = "Private",
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                bgColor = MaterialTheme.colorScheme.primaryContainer
                            )
                        }
                    }

                    if (inlineSmartAction != null) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(12.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.94f))
                                .zenithBounceClickable(
                                    pressedScale = 0.94f,
                                    onClick = {
                                        ScreenshotActions.copyTextToClipboard(
                                            context = context,
                                            label = "AnyShot",
                                            text = inlineSmartAction.copyValue,
                                            isSensitive = inlineSmartAction.isSensitive
                                        )
                                        Toast.makeText(
                                            context,
                                            if (inlineSmartAction.isSensitive) "Code copied securely" else "Copied to clipboard",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                )
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                                .testTag("detail_inline_smart_copy_pill"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_hud_copy),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = inlineSmartAction.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Pull-up Details Handle (tap or swipe up for Collection, Note, OCR Text & Timer)
                val detailsSummary = remember(collectionName, screenshot.note, screenshot.ocrText) {
                    buildList {
                        if (!collectionName.isNullOrBlank()) add(collectionName)
                        if (!screenshot.note.isNullOrBlank()) add("Note")
                        if (!screenshot.ocrText.isNullOrBlank()) add("Text")
                    }.joinToString(" · ")
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .pointerInput(Unit) {
                            var accumulatedY = 0f
                            detectVerticalDragGestures(
                                onDragStart = { accumulatedY = 0f },
                                onVerticalDrag = { _, dragAmount ->
                                    accumulatedY += dragAmount
                                    if (accumulatedY < -28f) {
                                        showDetailsSheet = true
                                        accumulatedY = 0f
                                    }
                                }
                            )
                        }
                        .zenithBounceClickable(
                            pressedScale = 0.97f,
                            onClick = { showDetailsSheet = true }
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .testTag("detail_pullup_handle"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(28.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.outlineVariant)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (detailsSummary.isNotBlank()) "Details · $detailsSummary" else stringResource(R.string.detail_details_handle),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowUp,
                        contentDescription = "Open details",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }

                // 5 Crisp Bottom Actions: Keep, Edit, Pin, Share (hold = Share & Delete), Delete
                val isKept = screenshot.status == "KEPT"
                val haptic = LocalHapticFeedback.current
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(horizontal = 6.dp, vertical = 8.dp)
                        .testTag("detail_bottom_bar"),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DetailBottomAction(
                        icon = Icons.Rounded.CheckCircle,
                        label = stringResource(if (isKept) R.string.action_kept else R.string.action_keep),
                        tint = if (isKept) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        bgColor = if (isKept) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        testTag = "detail_keep_btn",
                        onClick = onKeep
                    )
                    DetailBottomAction(
                        icon = Icons.Rounded.Edit,
                        label = stringResource(R.string.action_edit),
                        tint = MaterialTheme.colorScheme.onSurface,
                        bgColor = Color.Transparent,
                        testTag = "detail_edit_btn",
                        onClick = { ScreenshotActions.openEditor(context, screenshot.id, EditorActivity.MODE_CROP_MARKUP) }
                    )
                    DetailBottomDrawableAction(
                        iconRes = R.drawable.ic_hud_pin,
                        label = "Pin",
                        tint = MaterialTheme.colorScheme.onSurface,
                        bgColor = Color.Transparent,
                        testTag = "detail_pin_btn",
                        onClick = onPinToScreen
                    )
                    DetailBottomAction(
                        icon = Icons.Rounded.Share,
                        label = stringResource(R.string.action_share),
                        tint = MaterialTheme.colorScheme.onSurface,
                        bgColor = Color.Transparent,
                        testTag = "detail_share_btn",
                        onClick = { onShare(false) },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onShare(true)
                        }
                    )
                    DetailBottomAction(
                        icon = Icons.Rounded.Delete,
                        label = stringResource(R.string.action_delete),
                        tint = semantic.crimson,
                        bgColor = Color.Transparent,
                        testTag = "detail_delete_btn",
                        onClick = {
                            onTrash()
                            onDismiss()
                        }
                    )
                }
            }
        }
    }

    // Expandable Pull-up Details Sheet: Collection, Note, Extracted Text (OCR), and Auto-Delete Timer
    if (showDetailsSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showDetailsSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Details",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )

                // Auto-Delete Timer (computes from System.currentTimeMillis() + duration)
                ExpressiveGroupedCard(position = GroupedCardPosition.TOP) {
                    Text("Auto-delete timer", style = MaterialTheme.typography.titleSmall)
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(end = 8.dp)
                    ) {
                        item {
                            ExpressiveMorphChip(
                                label = "Keep",
                                selected = screenshot.status == "KEPT",
                                onClick = onKeep
                            )
                        }
                        items(DetailTimerPresets) { (mins, label) ->
                            ExpressiveMorphChip(
                                label = label,
                                selected = false,
                                selectedContainerColor = semantic.amberBg,
                                selectedContentColor = semantic.amber,
                                onClick = { onSetTimer(mins) },
                                modifier = Modifier.testTag("detail_timer_${mins}m")
                            )
                        }
                    }
                }

                // Collection Picker
                ExpressiveGroupedCard(position = GroupedCardPosition.MIDDLE) {
                    Text("Collection", style = MaterialTheme.typography.titleSmall)
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(end = 8.dp)
                    ) {
                        item {
                            ExpressiveMorphChip(
                                label = "None",
                                selected = screenshot.collectionId == null,
                                onClick = { onSelectCollection(null) }
                            )
                        }
                        items(collections, key = { it.id }) { col ->
                            ExpressiveMorphChip(
                                label = col.name,
                                selected = screenshot.collectionId == col.id,
                                onClick = { onSelectCollection(col.id) }
                            )
                        }
                    }
                }

                // Searchable Note
                ExpressiveGroupedCard(position = GroupedCardPosition.MIDDLE) {
                    Text("Note", style = MaterialTheme.typography.titleSmall)
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = {
                            noteText = it
                            onSaveNote(it)
                        },
                        placeholder = { Text(stringResource(R.string.detail_note_placeholder)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("detail_note_input"),
                        shape = RoundedCornerShape(14.dp),
                        maxLines = 3
                    )
                }

                // Extracted Text (OCR)
                ExpressiveGroupedCard(position = GroupedCardPosition.BOTTOM) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Extracted text", style = MaterialTheme.typography.titleSmall)
                        Row {
                            if (!screenshot.ocrText.isNullOrBlank()) {
                                IconButton(
                                    onClick = {
                                        ScreenshotActions.copyTextToClipboard(context, "AnyShot Text", screenshot.ocrText)
                                        Toast.makeText(context, "Copied text", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.testTag("detail_copy_ocr_btn")
                                ) {
                                    Icon(painterResource(R.drawable.ic_hud_copy), contentDescription = "Copy text")
                                }
                            }
                            TextButton(
                                onClick = onScanOcr,
                                modifier = Modifier.testTag("detail_scan_ocr_btn")
                            ) {
                                Text(if (screenshot.ocrText.isNullOrBlank()) "Scan" else "Re-scan")
                            }
                        }
                    }

                    val ocr = screenshot.ocrText
                    if (!ocr.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 180.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .padding(12.dp)
                                .verticalScroll(rememberScrollState())
                        ) {
                            SelectionContainer {
                                Text(
                                    text = ocr,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    } else {
                        Text(
                            text = stringResource(R.string.detail_ocr_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    if (showReminderSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showReminderSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Schedule reminder", style = MaterialTheme.typography.titleLarge)
                val now = System.currentTimeMillis()
                val tonight = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, 20); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
                    if (timeInMillis <= now + 15 * 60_000L) add(Calendar.DAY_OF_YEAR, 1)
                }.timeInMillis
                val tomorrow = Calendar.getInstance().apply {
                    add(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 9); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
                }.timeInMillis

                val presets = listOf(
                    "In 1 hour" to (now + 3_600_000L),
                    "In 3 hours" to (now + 3 * 3_600_000L),
                    "Tonight · 8:00 PM" to tonight,
                    "Tomorrow · 9:00 AM" to tomorrow,
                    "In 2 days" to (now + 48 * 3_600_000L)
                )
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    presets.forEachIndexed { idx, (label, at) ->
                        val pos = when {
                            idx == 0 -> GroupedCardPosition.TOP
                            idx == presets.lastIndex -> GroupedCardPosition.BOTTOM
                            else -> GroupedCardPosition.MIDDLE
                        }
                        ExpressiveGroupedCard(
                            position = pos,
                            modifier = Modifier.clickable {
                                onSetReminder(at, label)
                                showReminderSheet = false
                            }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(label, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    formatTimestamp(at),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                if (screenshot.reminderAtMillis != null) {
                    TextButton(
                        onClick = {
                            onSetReminder(null, "")
                            showReminderSheet = false
                        },
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text("Clear reminder", color = semantic.crimson)
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailBottomAction(
    icon: ImageVector,
    label: String,
    tint: Color,
    bgColor: Color,
    testTag: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val clickMod = if (onLongClick != null) {
        Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
    } else {
        Modifier.zenithBounceClickable(pressedScale = 0.92f, onClick = onClick)
    }
    Column(
        modifier = Modifier
            .defaultMinSize(minWidth = 58.dp, minHeight = 50.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(bgColor)
            .then(clickMod)
            .padding(horizontal = 10.dp, vertical = 7.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
    }
}

@Composable
private fun DetailBottomDrawableAction(
    iconRes: Int,
    label: String,
    tint: Color,
    bgColor: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .defaultMinSize(minWidth = 58.dp, minHeight = 50.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(bgColor)
            .zenithBounceClickable(pressedScale = 0.92f, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(painter = painterResource(iconRes), contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
    }
}

@Composable
private fun ZoomableScreenshotPage(
    screenshot: ScreenshotEntity,
    onZoomChanged: (Float) -> Unit
) {
    val context = LocalContext.current
    var fullBitmap by remember(screenshot.id, screenshot.filePath) { mutableStateOf<Bitmap?>(null) }
    var isLoadingImg by remember(screenshot.id) { mutableStateOf(true) }
    var zoomScale by remember(screenshot.id) { mutableFloatStateOf(1f) }
    var zoomOffset by remember(screenshot.id) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(screenshot.id, screenshot.filePath) {
        isLoadingImg = true
        fullBitmap = ThumbnailCache.loadFullBitmap(
            context = context,
            uriString = screenshot.uriString,
            filePath = screenshot.filePath,
            maxEdgePx = 2048
        )
        isLoadingImg = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(screenshot.id) {
                detectTapGestures(
                    onDoubleTap = {
                        val next = if (zoomScale > 1.2f) 1f else 2.4f
                        zoomScale = next
                        zoomOffset = Offset.Zero
                        onZoomChanged(next)
                    }
                )
            }
            .pointerInput(screenshot.id) {
                detectTransformGestures { _, pan, zoom, _ ->
                    if (zoom != 1f || zoomScale > 1.05f) {
                        val nextScale = (zoomScale * zoom).coerceIn(1f, 4f)
                        zoomScale = nextScale
                        zoomOffset = if (nextScale > 1f) zoomOffset + pan else Offset.Zero
                        onZoomChanged(nextScale)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val bmp = fullBitmap
        if (isLoadingImg) {
            CircularProgressIndicator()
        } else if (bmp != null) {
            Image(
                bitmap = remember(bmp) { bmp.asImageBitmap() },
                contentDescription = screenshot.fileName,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = zoomScale
                        scaleY = zoomScale
                        translationX = zoomOffset.x
                        translationY = zoomOffset.y
                    }
            )
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(24.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_hud_image),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.size(40.dp)
                )
                Text(
                    text = stringResource(R.string.detail_missing_image),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
