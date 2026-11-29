package com.anyshot.app.ui.screens

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.anyshot.app.data.CollectionEntity
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.data.ThumbnailCache
import com.anyshot.app.service.ScreenshotActions
import com.anyshot.app.ui.components.NativeSectionCard
import com.anyshot.app.ui.components.StatusPill
import com.anyshot.app.ui.components.formatBytes
import com.anyshot.app.ui.components.formatTimestamp
import com.anyshot.app.ui.editor.EditorActivity
import com.anyshot.app.ui.theme.AppTheme
import java.util.Calendar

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
    var showReminderSheet by remember { mutableStateOf(false) }
    var showOcrDrawer by remember { mutableStateOf(!screenshot.ocrText.isNullOrBlank()) }
    var isScanningOcr by remember { mutableStateOf(false) }

    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                .orEmpty()
            if (spoken.isNotBlank()) {
                val merged = if (noteText.isBlank()) spoken else "$noteText $spoken"
                noteText = merged
                onSaveNote(merged)
            }
        }
    }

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
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("detail_close_btn")
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close detail viewer")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = screenshot.fileName,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val meta = buildString {
                            append(formatTimestamp(screenshot.capturedTime))
                            if (screenshot.fileSizeBytes > 0L) append(" · ${formatBytes(screenshot.fileSizeBytes)}")
                            if (!screenshot.sourceAppLabel.isNullOrBlank()) append(" · ${screenshot.sourceAppLabel}")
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
                        onClick = onTogglePrivateVault,
                        modifier = Modifier.testTag("detail_private_vault_btn")
                    ) {
                        Icon(
                            imageVector = if (screenshot.isPrivateVault) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                            contentDescription = if (screenshot.isPrivateVault) "Remove from Private Vault" else "Move to Private Vault",
                            tint = if (screenshot.isPrivateVault) semantic.violet else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Zoomable Full-Res Viewer
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0xFF0A0D12))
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
                        Text("Image file unavailable", color = Color.White.copy(alpha = 0.65f))
                    }

                    if (screenshot.reminderAtMillis != null && screenshot.reminderAtMillis > System.currentTimeMillis()) {
                        StatusPill(
                            label = "Reminder: ${formatTimestamp(screenshot.reminderAtMillis)}",
                            color = semantic.amber,
                            bgColor = semantic.amberBg,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(10.dp)
                        )
                    }
                }

                // Quick Action Row (Smart Redact, Crop & Markup, Social Mockup, Share & Burn, Pin, Reminder)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AssistChip(
                        onClick = onKeep,
                        label = { Text(if (screenshot.status == "KEPT") "Kept" else "Keep") },
                        leadingIcon = { Icon(Icons.Rounded.CheckCircle, null, tint = semantic.mint, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier.testTag("detail_keep_chip")
                    )
                    AssistChip(
                        onClick = { ScreenshotActions.openEditor(context, screenshot.id, EditorActivity.MODE_SMART_REDACT) },
                        label = { Text("Smart Redact") },
                        leadingIcon = { Icon(Icons.Rounded.BlurOn, null, tint = semantic.violet, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier.testTag("detail_smart_redact_chip")
                    )
                    AssistChip(
                        onClick = { ScreenshotActions.openEditor(context, screenshot.id, EditorActivity.MODE_CROP_MARKUP) },
                        label = { Text("Crop & Markup") },
                        leadingIcon = { Icon(Icons.Rounded.Crop, null, tint = semantic.cyan, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier.testTag("detail_crop_chip")
                    )
                    AssistChip(
                        onClick = { ScreenshotActions.openEditor(context, screenshot.id, EditorActivity.MODE_SOCIAL_MOCKUP) },
                        label = { Text("Social Mockup") },
                        leadingIcon = { Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier.testTag("detail_mockup_chip")
                    )
                    AssistChip(
                        onClick = { showReminderSheet = true },
                        label = { Text("Reminder") },
                        leadingIcon = { Icon(Icons.Rounded.NotificationsActive, null, tint = semantic.amber, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier.testTag("detail_reminder_chip")
                    )
                    AssistChip(
                        onClick = onPinToScreen,
                        label = { Text("Pin") },
                        leadingIcon = { Icon(Icons.Rounded.PushPin, null, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier.testTag("detail_pin_chip")
                    )
                    AssistChip(
                        onClick = { onShare(false) },
                        label = { Text("Share") },
                        leadingIcon = { Icon(Icons.Rounded.Share, null, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier.testTag("detail_share_chip")
                    )
                    AssistChip(
                        onClick = { onShare(true) },
                        label = { Text("Share & Burn") },
                        leadingIcon = { Icon(Icons.Rounded.LocalFireDepartment, null, tint = semantic.crimson, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier.testTag("detail_share_burn_chip")
                    )
                    AssistChip(
                        onClick = {
                            onTrash()
                            onDismiss()
                        },
                        label = { Text("Delete") },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = semantic.crimson, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier.testTag("detail_delete_chip")
                    )
                }

                // Collection Picker
                NativeSectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Text("Collection", style = MaterialTheme.typography.titleSmall)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = screenshot.collectionId == null,
                            onClick = { onSelectCollection(null) },
                            label = { Text("None") }
                        )
                        collections.forEach { col ->
                            FilterChip(
                                selected = screenshot.collectionId == col.id,
                                onClick = { onSelectCollection(col.id) },
                                label = { Text(col.name) }
                            )
                        }
                    }
                }

                // Note Field with Voice-to-Text
                NativeSectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Note (Indexed for offline search)", style = MaterialTheme.typography.titleSmall)
                        IconButton(
                            onClick = {
                                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                    putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak a note for this screenshot")
                                }
                                runCatching { voiceLauncher.launch(intent) }.onFailure {
                                    Toast.makeText(context, "Voice dictation unavailable on this device", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.testTag("detail_voice_note_btn")
                        ) {
                            Icon(Icons.Rounded.Mic, contentDescription = "Voice note", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = {
                            noteText = it
                            onSaveNote(it)
                        },
                        placeholder = { Text("Add a searchable note or tap mic…") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("detail_note_input"),
                        shape = RoundedCornerShape(14.dp),
                        maxLines = 4
                    )
                }

                // Selectable / Copyable OCR Text Drawer
                NativeSectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.DocumentScanner, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Text("Extracted Text & QR (Offline OCR)", style = MaterialTheme.typography.titleSmall)
                        }
                        Row {
                            if (!screenshot.ocrText.isNullOrBlank()) {
                                IconButton(
                                    onClick = {
                                        ScreenshotActions.copyTextToClipboard(context, "AnyShot OCR", screenshot.ocrText)
                                        Toast.makeText(context, "Copied OCR text", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.testTag("detail_copy_ocr_btn")
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy OCR text")
                                }
                            }
                            TextButton(
                                onClick = {
                                    isScanningOcr = true
                                    showOcrDrawer = true
                                    onScanOcr()
                                    isScanningOcr = false
                                },
                                modifier = Modifier.testTag("detail_scan_ocr_btn")
                            ) {
                                Text(if (screenshot.ocrText.isNullOrBlank()) "Scan Now" else "Re-scan")
                            }
                        }
                    }

                    if (showOcrDrawer || !screenshot.ocrText.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        val ocr = screenshot.ocrText
                        if (isScanningOcr) {
                            Text("Running offline ML Kit recognition…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else if (!ocr.isNullOrBlank()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 180.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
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
                                text = "Tap 'Scan Now' to extract text, OTPs, and QR links offline.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showReminderSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showReminderSheet = false },
            sheetState = sheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Schedule Screenshot Reminder", style = MaterialTheme.typography.titleMedium)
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
                    "Tonight (8:00 PM)" to tonight,
                    "Tomorrow (9:00 AM)" to tomorrow,
                    "In 2 days" to (now + 48 * 3_600_000L)
                )
                presets.forEach { (label, at) ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            onSetReminder(at, label)
                            showReminderSheet = false
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(label, style = MaterialTheme.typography.bodyLarge)
                            Text(formatTimestamp(at), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        Text("Clear existing reminder", color = semantic.crimson)
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}
