package com.anyshot.app.ui.screens

import com.anyshot.app.ui.components.glassLens
import com.anyshot.app.ui.components.glassFinish
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.app.Activity
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.exifinterface.media.ExifInterface
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.lerp
import androidx.compose.runtime.State
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import com.anyshot.app.ui.components.LiquidGlassBackdropHost
import com.anyshot.app.ui.theme.LocalIsDarkTheme
import com.anyshot.app.ui.theme.LocalLiquidGlassEnabled
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.BlurredEdgeTreatment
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anyshot.app.R
import com.anyshot.app.data.CollectionEntity
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.data.ThumbnailCache
import com.anyshot.app.service.OcrAndBarcodeEngine
import com.anyshot.app.service.PiiKind
import com.anyshot.app.service.PiiRedactionEngine
import com.anyshot.app.service.ScreenshotActions
import com.anyshot.app.ui.components.GroupedCardPosition
import com.anyshot.app.ui.components.ExpressiveGroupedCard
import com.anyshot.app.ui.components.formatBytes
import com.anyshot.app.ui.components.formatTimestamp
import com.anyshot.app.ui.editor.EditorActivity
import com.anyshot.app.ui.theme.AppTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar
import kotlin.math.abs

private val DetailEmailRegex = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
private val DetailPhoneRegex = Regex("\\+?\\d[\\d\\s()-]{7,16}\\d")

private data class SmartChipAction(
    val label: String,
    val value: String,
    val isUrl: Boolean = false,
    val isSensitive: Boolean = false
)

private fun extractSmartChips(ocrText: String?): List<SmartChipAction> {
    val clean = ocrText?.trim().orEmpty()
    if (clean.isBlank()) return emptyList()
    val chips = mutableListOf<SmartChipAction>()

    OcrAndBarcodeEngine.extractFirstHttpUrl(clean)?.let { url ->
        val host = OcrAndBarcodeEngine.extractCleanHost(url).take(24)
        chips.add(SmartChipAction(label = "Open $host", value = url, isUrl = true))
    }

    val pii = PiiRedactionEngine.detectPiiMatches(clean)
    pii.firstOrNull { it.kind == PiiKind.OTP_CODE }?.value?.let { otp ->
        chips.add(SmartChipAction(label = "Copy code $otp", value = otp, isSensitive = true))
    }

    DetailEmailRegex.find(clean)?.value?.let { email ->
        chips.add(SmartChipAction(label = "Copy $email", value = email))
    } ?: DetailPhoneRegex.find(clean)?.value?.trim()?.let { phone ->
        chips.add(SmartChipAction(label = "Copy $phone", value = phone))
    }

    chips.add(SmartChipAction(label = "Copy all text", value = clean))
    return chips.distinctBy { it.value }
}

private val DetailTimerPresets = listOf(
    1L to "1m",
    5L to "5m",
    15L to "15m",
    60L to "1h",
    1440L to "24h"
)

private fun resolveActiveTimerBucketMinutes(screenshot: ScreenshotEntity): Long? {
    if (screenshot.status != "PENDING" || screenshot.deletionTime <= 0L) return null
    val remainingMs = screenshot.deletionTime - System.currentTimeMillis()
    if (remainingMs <= 0L) return null
    val remainingMins = remainingMs / 60_000L
    return when {
        remainingMins <= 2L -> 1L
        remainingMins <= 10L -> 5L
        remainingMins <= 30L -> 15L
        remainingMins <= 120L -> 60L
        else -> 1440L
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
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
    onCreateCollection: (String) -> Unit = {},
    onSetReminder: (Long?, String) -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val semantic = AppTheme.semantic

    val pagerItems = remember(siblings, screenshot) {
        if (siblings.any { it.id == screenshot.id }) siblings else listOf(screenshot)
    }
    val currentIdx = remember(pagerItems, screenshot.id) {
        pagerItems.indexOfFirst { it.id == screenshot.id }.coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(initialPage = currentIdx) { pagerItems.size }

    var activeZoomScale by remember(screenshot.id) { mutableFloatStateOf(1f) }
    var textSelectionActive by remember(screenshot.id) { mutableStateOf(false) }
    var showChrome by remember { mutableStateOf(true) }
    var noteText by remember(screenshot.id, screenshot.note) { mutableStateOf(screenshot.note.orEmpty()) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showDetailsSheet by remember { mutableStateOf(false) }
    var showReminderSheet by remember(screenshot.id, initialOpenReminder) { mutableStateOf(initialOpenReminder) }
    var showPermanentDeleteConfirm by remember { mutableStateOf(false) }
    var showNewCollectionDialog by remember { mutableStateOf(false) }
    var newCollectionName by remember { mutableStateOf("") }
    var showFileInfoExpanded by remember { mutableStateOf(true) }
    var showFullInfoSheet by remember { mutableStateOf(false) }

    val dismissDragY = remember { Animatable(0f) }
    val dismissThresholdPx = with(density) { 110.dp.toPx() }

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

    val activeTimerMinutes = remember(screenshot.id, screenshot.status, screenshot.deletionTime) {
        resolveActiveTimerBucketMinutes(screenshot)
    }
    val smartChips = remember(screenshot.ocrText) { extractSmartChips(screenshot.ocrText) }

    var imageDimensions by remember(screenshot.id) { mutableStateOf<Pair<Int, Int>?>(null) }
    LaunchedEffect(screenshot.id, screenshot.filePath, screenshot.uriString) {
        imageDimensions = withContext(Dispatchers.IO) {
            runCatching {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                val file = File(screenshot.filePath)
                if (screenshot.filePath.isNotBlank() && file.exists()) {
                    BitmapFactory.decodeFile(screenshot.filePath, opts)
                } else if (screenshot.uriString.isNotBlank()) {
                    context.contentResolver.openInputStream(Uri.parse(screenshot.uriString))?.use {
                        BitmapFactory.decodeStream(it, null, opts)
                    }
                }
                if (opts.outWidth > 0 && opts.outHeight > 0) opts.outWidth to opts.outHeight else null
            }.getOrNull()
        }
    }

    val controller = remember(view, context) {
        generateSequence(context) { (it as? ContextWrapper)?.baseContext }
            .filterIsInstance<Activity>().firstOrNull()?.window?.let { WindowCompat.getInsetsController(it, view) }
    }
    DisposableEffect(controller) {
        val previous = controller?.systemBarsBehavior
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            if (previous != null) controller.systemBarsBehavior = previous
        }
    }
    LaunchedEffect(showChrome, controller) {
        if (showChrome) controller?.show(WindowInsetsCompat.Type.systemBars())
        else controller?.hide(WindowInsetsCompat.Type.systemBars())
    }

    BackHandler(onBack = onDismiss)

    val stageAlpha = (1f - (abs(dismissDragY.value) / (dismissThresholdPx * 2.4f))).coerceIn(0.35f, 1f)

    val chromeProgress = animateFloatAsState(
        targetValue = if (showChrome) 1f else 0f,
        animationSpec = tween(240),
        label = "fullscreen_chrome_progress"
    )
    val stableStatusTopDp = with(density) { WindowInsets.statusBarsIgnoringVisibility.getTop(this).toDp() }
    val stableNavBottomDp = with(density) { WindowInsets.navigationBarsIgnoringVisibility.getBottom(this).toDp() }

    var topChromePx by remember { mutableFloatStateOf(0f) }
    var bottomChromePx by remember { mutableFloatStateOf(0f) }

    val glass = LocalLiquidGlassEnabled.current
    val dark = LocalIsDarkTheme.current
    val palette = MaterialTheme.colorScheme
    LiquidGlassBackdropHost(
        captureEnabled = glass,
        backdropFloorColor = Color.Transparent,
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(activeZoomScale, textSelectionActive) {
                if (activeZoomScale <= 1f && !textSelectionActive) {
                    detectVerticalDragGestures(
                        onDragEnd = {
                            if (dismissDragY.value > dismissThresholdPx) {
                                onDismiss()
                            } else {
                                scope.launch {
                                    dismissDragY.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = 520f))
                                }
                            }
                        },
                        onDragCancel = {
                            scope.launch {
                                dismissDragY.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = 520f))
                            }
                        },
                        onVerticalDrag = { _, dragAmount ->
                            val next = (dismissDragY.value + dragAmount).coerceAtLeast(0f)
                            scope.launch { dismissDragY.snapTo(next) }
                        }
                    )
                }
            },
        backdropContent = {
            Box(Modifier.matchParentSize().drawBehind {
                drawRect(lerp(Color.Black, palette.background, chromeProgress.value).copy(alpha = stageAlpha))
            })
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = activeZoomScale <= 1f && !textSelectionActive,
                pageSpacing = 16.dp,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val dismissScale = (1f - (dismissDragY.value / (dismissThresholdPx * 6f))).coerceIn(0.88f, 1f)
                        scaleX = dismissScale
                        scaleY = dismissScale
                        translationY = dismissDragY.value
                    }
            ) { pageIdx ->
                val pageShot = pagerItems[pageIdx]
                ZoomableScreenshotPage(
                    screenshot = pageShot,
                    topInset = topChromePx + with(density) { 8.dp.toPx() },
                    bottomInset = bottomChromePx,
                    chromeProgress = chromeProgress,
                    onTapStage = { showChrome = !showChrome },
                    onScaleChanged = { newScale ->
                        if (pageIdx == pagerState.currentPage) {
                            activeZoomScale = newScale
                        }
                    },
                    onTextSelectionActiveChanged = { active ->
                        if (pageIdx == pagerState.currentPage) {
                            textSelectionActive = active
                        }
                    }
                )
            }
        }
    ) {
        // Top Chrome overlay
        AnimatedVisibility(
            visible = showChrome,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .onSizeChanged { if (it.height > 0) topChromePx = it.height.toFloat() },
            enter = fadeIn(tween(240)),
            exit = fadeOut(tween(240))
        ) {
            Surface(
                color = if (glass) Color.Transparent else palette.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.fillMaxWidth()
                    .then(if (glass) Modifier.padding(top = stableStatusTopDp, start = 12.dp, end = 12.dp) else Modifier)
                    .glassLens(26.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = if (glass) 6.dp else stableStatusTopDp, start = 8.dp, end = 8.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("detail_close_btn")
                    ) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.action_close),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = screenshot.sourceAppLabel ?: screenshot.fileName,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (pagerItems.size > 1) {
                                Text(
                                    text = "${pagerState.currentPage + 1} / ${pagerItems.size}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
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
                        onClick = { showFullInfoSheet = true },
                        modifier = Modifier.testTag("detail_info_btn")
                    ) {
                        Icon(
                            Icons.Rounded.Info,
                            contentDescription = "Full image info",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Box {
                        IconButton(
                            onClick = { showOverflowMenu = true },
                            modifier = Modifier.testTag("detail_more_btn")
                        ) {
                            Icon(
                                Icons.Rounded.MoreVert,
                                contentDescription = "More actions",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            modifier = Modifier.glassFinish(20.dp),
                            shape = if (glass) RoundedCornerShape(20.dp) else androidx.compose.material3.MenuDefaults.shape,
                            containerColor = if (glass) Color.Transparent else androidx.compose.material3.MenuDefaults.containerColor,
                            onDismissRequest = { showOverflowMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Remind later") },
                                leadingIcon = {
                                    Icon(painterResource(R.drawable.ic_hud_reminder), contentDescription = null, modifier = Modifier.size(18.dp))
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    showReminderSheet = true
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(if (screenshot.isPrivateVault) "Remove from Private Vault" else "Move to Private Vault")
                                },
                                leadingIcon = {
                                    Icon(painterResource(R.drawable.ic_ui_shield), contentDescription = null, modifier = Modifier.size(18.dp))
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    onTogglePrivateVault()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Share & delete") },
                                leadingIcon = {
                                    Icon(painterResource(R.drawable.ic_ui_flame), contentDescription = null, modifier = Modifier.size(18.dp))
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    onShare(true)
                                }
                            )
                        }
                    }
                }
            }
        }

        // Bottom Chrome overlay
        AnimatedVisibility(
            visible = showChrome,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { if (it.height > 0) bottomChromePx = it.height.toFloat() },
            enter = fadeIn(tween(240)),
            exit = fadeOut(tween(240))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = stableNavBottomDp + 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (glass) Color.Transparent else palette.surfaceContainerHigh.copy(alpha = 0.94f),
                    border = if (glass) null else BorderStroke(0.75.dp, palette.outlineVariant),
                    modifier = Modifier.testTag("detail_open_details_sheet_btn")
                        .clip(CircleShape).clickable { showDetailsSheet = true }.glassLens(14.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Rounded.KeyboardArrowUp,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Details, Timer & Text",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = if (glass) Color.Transparent else palette.surfaceContainerHighest.copy(alpha = 0.96f),
                    border = if (glass) null else BorderStroke(0.75.dp, palette.outlineVariant),
                    modifier = Modifier.fillMaxWidth().glassLens(24.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ViewerActionButton(
                            iconRes = R.drawable.ic_hud_copy,
                            label = "Copy",
                            onClick = {
                                scope.launch {
                                    val uri = withContext(Dispatchers.IO) {
                                        ScreenshotActions.resolveShareableUri(context, screenshot, stripExif = false)
                                    }
                                    if (uri != null) {
                                        runCatching {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cm.setPrimaryClip(ClipData.newUri(context.contentResolver, screenshot.fileName, uri))
                                        }
                                        Toast.makeText(context, "Copied image to clipboard", Toast.LENGTH_SHORT).show()
                                    } else {
                                        Toast.makeText(context, "Unable to copy image", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        )
                        ViewerActionButton(
                            icon = Icons.Rounded.Edit,
                            label = "Edit",
                            onClick = {
                                ScreenshotActions.openEditor(context, screenshot.id, EditorActivity.MODE_CROP_MARKUP)
                            }
                        )
                        ViewerActionButton(
                            icon = Icons.Rounded.Share,
                            label = "Share",
                            onClick = { onShare(false) },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                Toast.makeText(context, "Share & burn…", Toast.LENGTH_SHORT).show()
                                onShare(true)
                            }
                        )
                        ViewerActionButton(
                            iconRes = R.drawable.ic_hud_pin,
                            label = "Pin",
                            onClick = onPinToScreen
                        )
                        ViewerActionButton(
                            icon = Icons.Rounded.Delete,
                            label = if (screenshot.status == "TRASHED") "Erase" else "Delete",
                            tint = when {
                                !glass -> semantic.crimson
                                dark -> Color(0xFFFFB4AB)
                                else -> Color(0xFF950E19)
                            },
                            onClick = {
                                if (screenshot.status == "TRASHED") {
                                    showPermanentDeleteConfirm = true
                                } else {
                                    onTrash()
                                    onDismiss()
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    // Permanent Delete Confirm Dialog for TRASHED screenshots
    if (showPermanentDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showPermanentDeleteConfirm = false },
            title = { Text("Delete permanently?") },
            text = { Text("This permanently deletes the screenshot.") },
            confirmButton = {
                Button(
                    onClick = {
                        showPermanentDeleteConfirm = false
                        onTrash()
                        onDismiss()
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Delete permanently")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPermanentDeleteConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    // Grouped Material 3 Expressive Details Inspector Sheet
    if (showDetailsSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        val sheetContainerColor = when {
            !glass -> palette.surfaceContainerLow
            dark -> Color(0xF511151E)
            else -> Color(0xF5F4F7FC)
        }
        ModalBottomSheet(
            onDismissRequest = { showDetailsSheet = false },
            sheetState = sheetState,
            shape = sheetShape,
            contentColor = palette.onSurface,
            containerColor = sheetContainerColor,
            scrimColor = Color.Black.copy(alpha = if (glass) 0.56f else 0.42f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 28.dp)
            ) {
                Text(
                    text = "Organize",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 8.dp, bottom = 8.dp)
                )

                // Group 1: Tight 2dp grouped stack (Keep/Timer, Collections, Note)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    ExpressiveGroupedCard(
                        position = GroupedCardPosition.TOP,
                        horizontalPadding = 0.dp
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "Retention & Auto-Delete Timer",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                item {
                                    DetailChip(
                                        selected = screenshot.status == "KEPT",
                                        onClick = onKeep,
                                        label = { Text("Keep forever") }
                                    )
                                }
                                items(DetailTimerPresets) { (mins, label) ->
                                    DetailChip(
                                        selected = activeTimerMinutes == mins,
                                        onClick = { onSetTimer(mins) },
                                        label = { Text(label) }
                                    )
                                }
                            }
                        }
                    }

                    ExpressiveGroupedCard(
                        position = GroupedCardPosition.MIDDLE,
                        horizontalPadding = 0.dp
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "Collection",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                item {
                                    DetailChip(
                                        selected = screenshot.collectionId == null,
                                        onClick = { onSelectCollection(null) },
                                        label = { Text("None") }
                                    )
                                }
                                items(collections, key = { it.id }) { col ->
                                    DetailChip(
                                        selected = screenshot.collectionId == col.id,
                                        onClick = { onSelectCollection(col.id) },
                                        label = { Text(col.name) }
                                    )
                                }
                                item {
                                    DetailChip(
                                        selected = false,
                                        onClick = { showNewCollectionDialog = true },
                                        leadingIcon = {
                                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                        },
                                        label = { Text("New") }
                                    )
                                }
                            }
                        }
                    }

                    ExpressiveGroupedCard(position = GroupedCardPosition.BOTTOM) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Note",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = noteText,
                                    onValueChange = { noteText = it },
                                    placeholder = { Text("Add a searchable note…") },
                                    shape = RoundedCornerShape(14.dp),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = {
                                        onSaveNote(noteText)
                                        Toast.makeText(context, "Note saved", Toast.LENGTH_SHORT).show()
                                    },
                                    shape = CircleShape,
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                                ) {
                                    Text("Save")
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "Intelligence & File Info",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 8.dp, bottom = 8.dp)
                )

                // Group 2: Smart OCR Chips + Collapsible File Metadata
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    ExpressiveGroupedCard(position = GroupedCardPosition.TOP) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Extracted Text & Smart Actions",
                                    style = MaterialTheme.typography.labelLarge
                                )
                                TextButton(onClick = onScanOcr) {
                                    Text(if (screenshot.ocrText.isNullOrBlank()) "Scan now" else "Re-scan")
                                }
                            }

                            if (smartChips.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    smartChips.forEach { chip ->
                                        DetailChip(
                                            selected = chip.isUrl || chip.isSensitive,
                                            onClick = {
                                                if (chip.isUrl) {
                                                    runCatching {
                                                        context.startActivity(
                                                            Intent(Intent.ACTION_VIEW, Uri.parse(chip.value))
                                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                        )
                                                    }.onFailure {
                                                        Toast.makeText(context, "No browser available", Toast.LENGTH_SHORT).show()
                                                    }
                                                } else {
                                                    ScreenshotActions.copyTextToClipboard(
                                                        context = context,
                                                        label = "AnyShot",
                                                        text = chip.value,
                                                        isSensitive = chip.isSensitive
                                                    )
                                                    Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                                                }
                                            },
                                            label = { Text(chip.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                        )
                                    }
                                }
                            }

                            val text = screenshot.ocrText?.trim().orEmpty()
                            if (text.isNotBlank()) {
                                Text(
                                    text = text,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 6,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else {
                                Text(
                                    text = "Scan for text, links and codes.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    ExpressiveGroupedCard(
                        position = GroupedCardPosition.BOTTOM,
                        modifier = Modifier.clickable { showFileInfoExpanded = !showFileInfoExpanded }
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "File Info",
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Icon(
                                    imageVector = if (showFileInfoExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "Toggle file info",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (showFileInfoExpanded) {
                                val dims = imageDimensions?.let { "${it.first} × ${it.second} px" } ?: "Unknown"
                                FileMetaRow("File", screenshot.fileName)
                                FileMetaRow("Resolution", dims)
                                FileMetaRow("Size", formatBytes(screenshot.fileSizeBytes))
                                FileMetaRow("Source", screenshot.sourceAppLabel ?: "Unknown")
                                FileMetaRow("Metadata", "Zero-decode EXIF/PNG scrub on share")
                                if (screenshot.filePath.isNotBlank()) {
                                    FileMetaRow("Path", screenshot.filePath)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewCollectionDialog) {
        AlertDialog(
            onDismissRequest = { showNewCollectionDialog = false },
            title = { Text("New collection") },
            text = {
                OutlinedTextField(
                    value = newCollectionName,
                    onValueChange = { newCollectionName = it },
                    placeholder = { Text("Receipts, Tickets, Travel…") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newCollectionName.isNotBlank()) {
                            onCreateCollection(newCollectionName.trim())
                            newCollectionName = ""
                            showNewCollectionDialog = false
                        }
                    },
                    shape = CircleShape
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewCollectionDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showFullInfoSheet) {
        val infoSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var exifSummary by remember(screenshot.id) { mutableStateOf("Checking…") }
        LaunchedEffect(screenshot.id, screenshot.filePath, screenshot.uriString) {
            exifSummary = withContext(Dispatchers.IO) {
                runCatching {
                    val file = File(screenshot.filePath)
                    val exif = if (screenshot.filePath.isNotBlank() && file.exists() && file.canRead()) {
                        ExifInterface(file.absolutePath)
                    } else if (screenshot.uriString.isNotBlank()) {
                        context.contentResolver.openInputStream(Uri.parse(screenshot.uriString))?.use { input ->
                            ExifInterface(input)
                        }
                    } else null
                    if (exif == null) return@runCatching "Metadata unavailable"
                    val model = exif.getAttribute(ExifInterface.TAG_MODEL)
                    val dt = exif.getAttribute(ExifInterface.TAG_DATETIME)
                    val gps = exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE)
                    val tags = listOfNotNull(
                        model?.let { "Device: $it" },
                        dt?.let { "EXIF date: $it" },
                        gps?.let { "GPS present" }
                    )
                    if (tags.isEmpty()) "Clean (no camera/GPS EXIF tags)" else tags.joinToString(" · ")
                }.getOrDefault("Metadata unavailable")
            }
        }
        val collectionTitle = collections.firstOrNull { it.id == screenshot.collectionId }?.name ?: "None"
        val formatExt = screenshot.fileName.substringAfterLast('.', "png").uppercase()
        val dimsText = imageDimensions?.let { (w, h) ->
            val mp = (w.toLong() * h.toLong()) / 1_000_000.0
            "$w × $h px (%.1f MP)".format(mp)
        } ?: "Unknown"

        ModalBottomSheet(
            onDismissRequest = { showFullInfoSheet = false },
            sheetState = infoSheetState,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            contentColor = palette.onSurface,
            containerColor = when {
                !glass -> palette.surfaceContainerLow
                dark -> Color(0xF511151E)
                else -> Color(0xF5F4F7FC)
            },
            scrimColor = Color.Black.copy(alpha = if (glass) 0.56f else 0.42f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Image Info", style = MaterialTheme.typography.titleLarge)
                FileMetaRow("File name", screenshot.fileName)
                FileMetaRow("Format", formatExt)
                FileMetaRow("Resolution", dimsText)
                FileMetaRow("File size", "${formatBytes(screenshot.fileSizeBytes)} (${screenshot.fileSizeBytes} B)")
                FileMetaRow("Captured", formatTimestamp(screenshot.capturedTime))
                FileMetaRow("Source app", screenshot.sourceAppLabel ?: "Unknown")
                if (!screenshot.sourcePackage.isNullOrBlank()) {
                    FileMetaRow("Package", screenshot.sourcePackage)
                }
                FileMetaRow("Status", if (screenshot.isPrivateVault) "Private Vault" else screenshot.status)
                FileMetaRow("Collection", collectionTitle)
                if (screenshot.deletionTime > 0L) {
                    FileMetaRow("Scheduled delete", formatTimestamp(screenshot.deletionTime))
                }
                if (screenshot.reminderAtMillis != null && screenshot.reminderAtMillis > 0L) {
                    FileMetaRow("Reminder", formatTimestamp(screenshot.reminderAtMillis))
                }
                FileMetaRow("Metadata / EXIF", exifSummary)
                if (screenshot.filePath.isNotBlank()) {
                    FileMetaRow("Path", screenshot.filePath)
                }
                if (screenshot.uriString.isNotBlank()) {
                    FileMetaRow("URI", screenshot.uriString)
                }
            }
        }
    }

    if (showReminderSheet) {
        val reminderSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showReminderSheet = false },
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            contentColor = palette.onSurface,
            containerColor = when {
                !glass -> androidx.compose.material3.BottomSheetDefaults.ContainerColor
                dark -> Color(0xF511151E)
                else -> Color(0xF5F4F7FC)
            },
            scrimColor = Color.Black.copy(alpha = if (glass) 0.56f else 0.42f),
            sheetState = reminderSheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Remind me about this screenshot", style = MaterialTheme.typography.titleMedium)
                val presets = listOf(
                    "In 1 hour" to (System.currentTimeMillis() + 3_600_000L),
                    "In 3 hours" to (System.currentTimeMillis() + 10_800_000L),
                    "Tomorrow morning (9:00 AM)" to nextMorningNineMillis()
                )
                presets.forEach { (label, ts) ->
                    Surface(
                        onClick = {
                            onSetReminder(ts, label)
                            showReminderSheet = false
                        },
                        shape = RoundedCornerShape(16.dp),
                        color = if (glass) Color.Transparent else palette.surfaceContainerHigh,
                        contentColor = palette.onSurface,
                        modifier = Modifier.fillMaxWidth().glassFinish(16.dp, interactive = true)
                    ) {
                        Text(label, modifier = Modifier.padding(14.dp), style = MaterialTheme.typography.bodyLarge)
                    }
                }
                if (screenshot.reminderAtMillis != null) {
                    TextButton(
                        onClick = {
                            onSetReminder(null, "Cleared")
                            showReminderSheet = false
                        },
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text("Clear reminder", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable
private fun FileMetaRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ViewerActionButton(
    label: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    icon: ImageVector? = null,
    @DrawableRes iconRes: Int? = null,
    tint: Color = MaterialTheme.colorScheme.onSurface
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        } else if (iconRes != null) {
            Icon(painterResource(iconRes), contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        }
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint
        )
    }
}

@Composable
private fun ZoomableScreenshotPage(
    screenshot: ScreenshotEntity,
    topInset: Float,
    bottomInset: Float,
    chromeProgress: State<Float>,
    onTapStage: () -> Unit,
    onScaleChanged: (Float) -> Unit,
    onTextSelectionActiveChanged: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    var fullBitmap by remember(screenshot.id) { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember(screenshot.id) { mutableStateOf(true) }
    var scale by remember(screenshot.id) { mutableFloatStateOf(1f) }
    var offset by remember(screenshot.id) { mutableStateOf(Offset.Zero) }
    var ocrWords by remember(screenshot.id) { mutableStateOf<List<com.anyshot.app.service.SelectableOcrWord>>(emptyList()) }
    var ocrLoaded by remember(screenshot.id) { mutableStateOf(false) }
    var selectionRange by remember(screenshot.id) { mutableStateOf<Pair<Int, Int>?>(null) }

    LaunchedEffect(selectionRange != null) {
        onTextSelectionActiveChanged(selectionRange != null)
    }

    LaunchedEffect(screenshot.id, screenshot.uriString, screenshot.filePath) {
        isLoading = true
        ocrWords = emptyList()
        ocrLoaded = false
        selectionRange = null
        fullBitmap = ThumbnailCache.loadFullBitmap(
            context = context,
            uriString = screenshot.uriString,
            filePath = screenshot.filePath,
            maxEdgePx = 4096
        )
        isLoading = false
    }

    LaunchedEffect(screenshot.id, fullBitmap) {
        val bmp = fullBitmap ?: return@LaunchedEffect
        ocrWords = OcrAndBarcodeEngine.recognizeSelectableWords(bmp)
        ocrLoaded = true
    }

    DisposableEffect(screenshot.id) {
        onDispose {
            onTextSelectionActiveChanged(false)
            fullBitmap = null
        }
    }

    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var frame by remember(screenshot.id) { mutableStateOf(IntSize.Zero) }
    // Keep the exact fit and center from the start of a pinch until zoom resets.
    var zoomProgress by remember(screenshot.id) { mutableFloatStateOf(1f) }
    fun geometry() = ViewerGeometry(viewport, frame, topInset, bottomInset,
        if (scale > 1f) zoomProgress else chromeProgress.value)
    fun currentImageTransform(): ImageViewportTransform {
        val bmp = fullBitmap ?: return ImageViewportTransform(0f, 0f, 0f, 0f, 0, 0)
        val g = geometry()
        val shift = g.clamp(offset, scale)
        val renderedW = frame.width * g.fit * scale
        val renderedH = frame.height * g.fit * scale
        val cx = viewport.width / 2f + shift.x
        val cy = viewport.height / 2f + g.centerY + shift.y
        return ImageViewportTransform(
            imgLeft = cx - renderedW / 2f,
            imgTop = cy - renderedH / 2f,
            renderedWidth = renderedW,
            renderedHeight = renderedH,
            bitmapWidth = bmp.width,
            bitmapHeight = bmp.height
        )
    }
    val updateZoom by rememberUpdatedState { focus: Offset, pan: Offset, target: Float ->
        val next = target.coerceIn(1f, 8f).let { if (it < 1.01f) 1f else it }
        if (scale == 1f) zoomProgress = chromeProgress.value
        offset = geometry().transform(offset, scale, next, focus, pan)
        scale = next
        onScaleChanged(next)
    }
    val tapStage by rememberUpdatedState(onTapStage)
    val latestOcrWords by rememberUpdatedState(ocrWords)
    val latestOcrLoaded by rememberUpdatedState(ocrLoaded)
    val latestSelection by rememberUpdatedState(selectionRange)
    val hitSlopScreenPx = with(density) { 28.dp.toPx() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { viewport = it }
            .pointerInput(screenshot.id) {
                detectTapGestures(
                    onTap = {
                        if (latestSelection != null) {
                            selectionRange = null
                        } else {
                            tapStage()
                        }
                    },
                    onDoubleTap = { tap ->
                        if (latestSelection != null) {
                            selectionRange = null
                        } else {
                            updateZoom(tap, Offset.Zero, if (scale > 1f) 1f else 2.4f)
                        }
                    },
                    onLongPress = { pressPoint ->
                        val words = latestOcrWords
                        val tf = currentImageTransform()
                        if (!tf.isValid) return@detectTapGestures
                        if (words.isEmpty()) {
                            if (latestOcrLoaded) {
                                Toast.makeText(context, "No selectable text found", Toast.LENGTH_SHORT).show()
                            }
                            return@detectTapGestures
                        }
                        val bmpPoint = tf.screenToBitmap(pressPoint)
                        val hit = findWordAt(words, bmpPoint, hitSlopScreenPx * tf.bitmapPixelsPerScreenPixel)
                        if (hit != null) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            selectionRange = hit to hit
                        } else {
                            Toast.makeText(context, "Hold directly on text to select", Toast.LENGTH_SHORT).show()
                        }
                    }
                )
            }
            .pointerInput(screenshot.id) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var transforming = false
                    var travel = Offset.Zero
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        val pan = event.calculatePan()
                        travel += pan
                        if (fingers >= 2 || (scale > 1f && travel.getDistance() > viewConfiguration.touchSlop)) {
                            transforming = true
                        }
                        if (transforming && fingers > 0) {
                            val focus = event.calculateCentroid(useCurrent = false)
                            if (focus != Offset.Unspecified) updateZoom(focus, pan, scale * event.calculateZoom())
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val bmp = fullBitmap
        when {
            isLoading -> CircularProgressIndicator()
            bmp != null -> {
                val imgAspect = bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()
                BoxWithConstraints(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    val boxAspect = maxWidth.value / maxHeight.value.coerceAtLeast(1f)
                    val fitW = if (imgAspect > boxAspect) maxWidth else maxHeight * imgAspect
                    val fitH = if (imgAspect > boxAspect) maxWidth / imgAspect else maxHeight
                    val imageBitmap = remember(bmp) { bmp.asImageBitmap() }
                    // Fitted images end above the tools. Carry their colors into the
                    // empty margin without hiding the bottom of the screenshot.
                    if (LocalLiquidGlassEnabled.current && android.os.Build.VERSION.SDK_INT >= 31 &&
                        bottomInset > 1f && scale == 1f
                    ) {
                        Image(
                            bitmap = imageBitmap,
                            contentDescription = null,
                            alignment = Alignment.BottomCenter,
                            contentScale = ContentScale.Crop,
                            alpha = if (LocalIsDarkTheme.current) 0.36f else 0.22f,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(with(LocalDensity.current) { bottomInset.toDp() })
                                .graphicsLayer { alpha = chromeProgress.value }
                                .blur(46.dp, BlurredEdgeTreatment.Unbounded)
                        )
                    }
                    Image(
                        bitmap = imageBitmap,
                        contentDescription = screenshot.fileName,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .size(fitW, fitH)
                            .onSizeChanged { frame = it }
                            .graphicsLayer {
                                val geometry = geometry()
                                val shift = geometry.clamp(offset, scale)
                                scaleX = geometry.fit * scale
                                scaleY = scaleX
                                translationX = shift.x
                                translationY = geometry.centerY + shift.y
                            }
                    )
                    val activeRange = selectionRange
                    if (activeRange != null && ocrWords.isNotEmpty()) {
                        LiveTextSelectionOverlay(
                            words = ocrWords,
                            selectionStart = activeRange.first,
                            selectionEnd = activeRange.second,
                            transform = currentImageTransform(),
                            viewportSize = viewport,
                            topSafePx = if (chromeProgress.value > 0.5f) topInset else 0f,
                            bottomSafePx = if (chromeProgress.value > 0.5f) bottomInset else 0f,
                            onSelectionChanged = { s, e -> selectionRange = s to e },
                            onCopy = { text ->
                                ScreenshotActions.copyTextToClipboard(
                                    context = context,
                                    label = "AnyShot",
                                    text = text,
                                    isSensitive = false
                                )
                                Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                                selectionRange = null
                            },
                            onSelectAll = {
                                if (ocrWords.isNotEmpty()) {
                                    selectionRange = 0 to ocrWords.lastIndex
                                }
                            },
                            onShare = { text ->
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, text)
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                runCatching {
                                    context.startActivity(Intent.createChooser(shareIntent, "Share text").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                }
                                selectionRange = null
                            },
                            onClear = { selectionRange = null }
                        )
                    }
                }
            }
            else -> {
                Text(
                    text = "Screenshot file unavailable",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun nextMorningNineMillis(): Long {
    return Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, 1)
        set(Calendar.HOUR_OF_DAY, 9)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

@Composable
private fun DetailChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    leadingIcon: (@Composable () -> Unit)? = null
) {
    if (!LocalLiquidGlassEnabled.current) {
        FilterChip(selected = selected, onClick = onClick, label = label, leadingIcon = leadingIcon)
        return
    }
    val palette = MaterialTheme.colorScheme
    val tint = if (selected) palette.secondaryContainer else palette.surfaceContainerHigh
    val contentColor = if (selected) palette.onSecondaryContainer else palette.onSurface
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalContentColor provides contentColor
    ) {
        androidx.compose.material3.ProvideTextStyle(MaterialTheme.typography.labelLarge) {
            Row(
                modifier = Modifier
                    .glassFinish(14.dp, tint, interactive = true)
                    .clickable(onClick = onClick)
                    .padding(horizontal = 13.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (leadingIcon != null) {
                    leadingIcon()
                }
                label()
            }
        }
    }
}
