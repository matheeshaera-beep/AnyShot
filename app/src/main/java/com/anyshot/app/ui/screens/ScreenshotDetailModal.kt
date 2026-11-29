package com.anyshot.app.ui.screens

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import com.anyshot.app.service.ScreenshotActions
import com.anyshot.app.ui.components.ExpressiveGroupedCard
import com.anyshot.app.ui.components.ExpressiveIconBadge
import com.anyshot.app.ui.components.ExpressiveMorphChip
import com.anyshot.app.ui.components.GroupedCardPosition
import com.anyshot.app.ui.components.StatusPill
import com.anyshot.app.ui.components.formatBytes
import com.anyshot.app.ui.components.formatTimestamp
import com.anyshot.app.ui.components.zenithBounceClickable
import com.anyshot.app.ui.editor.EditorActivity
import com.anyshot.app.ui.theme.AppTheme
import java.util.Calendar

/**
 * Calm Zenith screenshot viewer:
 * - Full-height zoomable preview canvas
 * - Exactly 4 bottom actions: Keep, Edit, Share, Delete
 * - Overflow bottom sheet (More) for Collection, OCR text, Note, Reminder, Pin, Private Vault, Share & Burn
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenshotDetailModal(
    screenshot: ScreenshotEntity,
    collections: List<CollectionEntity>,
    onDismiss: () -> Unit,
    onKeep: () -> Unit,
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

    var fullBitmap by remember(screenshot.id, screenshot.filePath) { mutableStateOf<Bitmap?>(null) }
    var isLoadingImg by remember(screenshot.id) { mutableStateOf(true) }
    var zoomScale by remember(screenshot.id) { mutableFloatStateOf(1f) }
    var zoomOffset by remember(screenshot.id) { mutableStateOf(Offset.Zero) }

    var noteText by remember(screenshot.id, screenshot.note) { mutableStateOf(screenshot.note.orEmpty()) }
    var showMoreSheet by remember { mutableStateOf(false) }
    var showReminderSheet by remember { mutableStateOf(false) }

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

    BackHandler(onBack = onDismiss)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Clean top header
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
                    IconButton(
                        onClick = { showMoreSheet = true },
                        modifier = Modifier.testTag("detail_more_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = stringResource(R.string.detail_more_options)
                        )
                    }
                }

                // Expansive Zoomable Viewer
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        .pointerInput(screenshot.id) {
                            detectTapGestures(
                                onDoubleTap = {
                                    zoomScale = if (zoomScale > 1.2f) 1f else 2.4f
                                    zoomOffset = Offset.Zero
                                }
                            )
                        }
                        .pointerInput(screenshot.id) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextScale = (zoomScale * zoom).coerceIn(1f, 4f)
                                zoomScale = nextScale
                                zoomOffset = if (nextScale > 1f) zoomOffset + pan else Offset.Zero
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

                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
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
                }

                // 4 Crisp Bottom Actions: Keep, Edit, Share, Delete
                val isKept = screenshot.status == "KEPT"
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(horizontal = 8.dp, vertical = 10.dp),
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
                    DetailBottomAction(
                        icon = Icons.Rounded.Share,
                        label = stringResource(R.string.action_share),
                        tint = MaterialTheme.colorScheme.onSurface,
                        bgColor = Color.Transparent,
                        testTag = "detail_share_btn",
                        onClick = { onShare(false) }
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

    // Overflow sheet: Collection, OCR Text, Note, Reminder, Pin, Private Vault, Share & Burn
    if (showMoreSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showMoreSheet = false },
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
                    text = stringResource(R.string.detail_more_options),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )

                // Quick actions grouped stack
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    MoreSheetRow(
                        position = GroupedCardPosition.TOP,
                        iconRes = R.drawable.ic_hud_blur,
                        title = "Smart Redact",
                        subtitle = "Detect and obscure emails, phones, cards, and codes",
                        testTag = "detail_more_redact",
                        onClick = {
                            showMoreSheet = false
                            ScreenshotActions.openEditor(context, screenshot.id, EditorActivity.MODE_SMART_REDACT)
                        }
                    )
                    MoreSheetRow(
                        position = GroupedCardPosition.MIDDLE,
                        iconRes = R.drawable.ic_hud_reminder,
                        title = if (screenshot.reminderAtMillis != null) "Update reminder" else "Set reminder",
                        subtitle = screenshot.reminderAtMillis?.let { formatTimestamp(it) } ?: "Get a notification later",
                        testTag = "detail_more_reminder",
                        onClick = {
                            showMoreSheet = false
                            showReminderSheet = true
                        }
                    )
                    MoreSheetRow(
                        position = GroupedCardPosition.MIDDLE,
                        iconRes = R.drawable.ic_hud_pin,
                        title = "Pin to screen",
                        subtitle = "Keep floating over other apps as a reference",
                        testTag = "detail_more_pin",
                        onClick = {
                            showMoreSheet = false
                            onPinToScreen()
                        }
                    )
                    MoreSheetRow(
                        position = GroupedCardPosition.MIDDLE,
                        iconRes = R.drawable.ic_ui_shield,
                        title = if (screenshot.isPrivateVault) "Remove from private vault" else "Move to private vault",
                        subtitle = "Hidden on-device and excluded from system gallery",
                        testTag = "detail_more_private",
                        onClick = {
                            showMoreSheet = false
                            onTogglePrivateVault()
                        }
                    )
                    MoreSheetRow(
                        position = GroupedCardPosition.BOTTOM,
                        iconRes = R.drawable.ic_ui_flame,
                        title = "Share & delete",
                        subtitle = "Share now and clean up automatically right after",
                        tintOverride = semantic.crimson,
                        testTag = "detail_more_share_burn",
                        onClick = {
                            showMoreSheet = false
                            onShare(true)
                        }
                    )
                }

                // Collection Picker
                ExpressiveGroupedCard(position = GroupedCardPosition.SINGLE) {
                    Text("Collection", style = MaterialTheme.typography.titleSmall)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ExpressiveMorphChip(
                            label = "None",
                            selected = screenshot.collectionId == null,
                            onClick = { onSelectCollection(null) }
                        )
                        collections.forEach { col ->
                            ExpressiveMorphChip(
                                label = col.name,
                                selected = screenshot.collectionId == col.id,
                                onClick = { onSelectCollection(col.id) }
                            )
                        }
                    }
                }

                // Searchable Note (plain text, no voice dictation)
                ExpressiveGroupedCard(position = GroupedCardPosition.SINGLE) {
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

                // Extracted Text & QR
                ExpressiveGroupedCard(position = GroupedCardPosition.SINGLE) {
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
                                .heightIn(max = 160.dp)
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

@Composable
private fun DetailBottomAction(
    icon: ImageVector,
    label: String,
    tint: Color,
    bgColor: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .defaultMinSize(minWidth = 68.dp, minHeight = 52.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(bgColor)
            .zenithBounceClickable(pressedScale = 0.92f, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(21.dp))
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = tint)
    }
}

@Composable
private fun MoreSheetRow(
    position: GroupedCardPosition,
    @DrawableRes iconRes: Int,
    title: String,
    subtitle: String,
    testTag: String,
    tintOverride: Color? = null,
    onClick: () -> Unit
) {
    val badgeBg = if (tintOverride != null) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val badgeFg = tintOverride ?: MaterialTheme.colorScheme.onPrimaryContainer

    ExpressiveGroupedCard(
        position = position,
        modifier = Modifier
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ExpressiveIconBadge(
                iconRes = iconRes,
                containerColor = badgeBg,
                contentColor = badgeFg
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = tintOverride ?: MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
