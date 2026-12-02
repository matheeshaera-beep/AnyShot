package com.anyshot.app.ui.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anyshot.app.R
import com.anyshot.app.ScreenshotApplication
import com.anyshot.app.data.DeletionStrategy
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.data.ThumbnailCache
import com.anyshot.app.service.OcrAndBarcodeEngine
import com.anyshot.app.service.PiiRedactionEngine
import com.anyshot.app.service.RedactionStyle
import com.anyshot.app.service.ScreenshotActions
import com.anyshot.app.service.SensitiveRegion
import com.anyshot.app.ui.theme.AnyShotTheme
import com.anyshot.app.ui.theme.AppTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class EditorTool(val label: String, @DrawableRes val iconRes: Int) {
    CROP("Crop", R.drawable.ic_hud_crop),
    ARROW("Arrow", R.drawable.ic_ui_arrow_diag),
    HIGHLIGHT("Highlight", R.drawable.ic_ui_brush),
    BLUR_BRUSH("Blur", R.drawable.ic_hud_blur),
    SMART_REDACT("Smart Redact", R.drawable.ic_ui_shield)
}

private enum class CropDragHandle {
    NONE, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, LEFT, RIGHT, TOP, BOTTOM, MOVE
}

private enum class EditorSaveState {
    IDLE, SAVING, SAVED
}

private sealed class MarkupItem {
    data class Arrow(val start: Offset, val end: Offset, val color: Color) : MarkupItem()
    data class Highlight(val topLeft: Offset, val bottomRight: Offset, val color: Color) : MarkupItem()
    data class BlurBox(val topLeft: Offset, val bottomRight: Offset) : MarkupItem()
}

private data class EditorSnapshot(
    val cropLeft: Float,
    val cropTop: Float,
    val cropRight: Float,
    val cropBottom: Float,
    val markups: List<MarkupItem>,
    val piiEnabledMap: Map<Int, Boolean>
)

private fun computeFittedImageRect(containerSize: IntSize, bmpW: Int, bmpH: Int): ComposeRect {
    if (containerSize.width <= 0 || containerSize.height <= 0 || bmpW <= 0 || bmpH <= 0) {
        return ComposeRect.Zero
    }
    val scale = min(containerSize.width.toFloat() / bmpW, containerSize.height.toFloat() / bmpH)
    val drawW = bmpW * scale
    val drawH = bmpH * scale
    val left = (containerSize.width - drawW) / 2f
    val top = (containerSize.height - drawH) / 2f
    return ComposeRect(left, top, left + drawW, top + drawH)
}

/**
 * Unified, lightweight full-screen screenshot editor:
 * Crop, Arrow, Highlighter, Manual Blur Brush, and Smart Privacy Redact.
 * Uses ContentScale.Fit with exact imageRect coordinate mapping and edge-to-edge tool scrolling.
 */
class EditorActivity : ComponentActivity() {

    companion object {
        const val EXTRA_SCREENSHOT_ID = "extra_editor_screenshot_id"
        const val EXTRA_START_MODE = "extra_editor_start_mode"
        const val MODE_CROP_MARKUP = "CROP_MARKUP"
        const val MODE_SMART_REDACT = "SMART_REDACT"
    }

    private val ownedBitmaps = mutableListOf<Bitmap>()

    override fun onDestroy() {
        super.onDestroy()
        ownedBitmaps.forEach { bmp ->
            if (!bmp.isRecycled) runCatching { bmp.recycle() }
        }
        ownedBitmaps.clear()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as ScreenshotApplication
        val screenshotId = intent.getLongExtra(EXTRA_SCREENSHOT_ID, -1L)
        val startMode = intent.getStringExtra(EXTRA_START_MODE) ?: MODE_CROP_MARKUP

        setContent {
            val settings by app.userPreferences.settings.collectAsStateWithLifecycle()
            AnyShotTheme(themeMode = settings.themeMode) {
                EditorScreen(
                    screenshotId = screenshotId,
                    initialTool = if (startMode == MODE_SMART_REDACT) EditorTool.SMART_REDACT else EditorTool.CROP,
                    onClose = { finish() }
                )
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun EditorScreen(
        screenshotId: Long,
        initialTool: EditorTool,
        onClose: () -> Unit
    ) {
        val app = application as ScreenshotApplication
        val scope = rememberCoroutineScope()
        val semantic = AppTheme.semantic
        val haptic = LocalHapticFeedback.current

        var screenshot by remember { mutableStateOf<ScreenshotEntity?>(null) }
        var baseBitmap by remember { mutableStateOf<Bitmap?>(null) }
        var isLoading by remember { mutableStateOf(true) }
        var isScanningPii by remember { mutableStateOf(false) }
        var piiStatusText by remember { mutableStateOf<String?>(null) }
        var saveState by remember { mutableStateOf(EditorSaveState.IDLE) }
        var showResetConfirmDialog by remember { mutableStateOf(false) }

        var activeTool by remember { mutableStateOf(initialTool) }
        var redactionStyle by remember { mutableStateOf(RedactionStyle.BLACKOUT) }

        var cropLeft by remember { mutableFloatStateOf(0f) }
        var cropTop by remember { mutableFloatStateOf(0f) }
        var cropRight by remember { mutableFloatStateOf(1f) }
        var cropBottom by remember { mutableFloatStateOf(1f) }

        val markups = remember { mutableStateListOf<MarkupItem>() }
        val piiRegions = remember { mutableStateListOf<SensitiveRegion>() }
        val undoStack = remember { mutableStateListOf<EditorSnapshot>() }
        val redoStack = remember { mutableStateListOf<EditorSnapshot>() }

        var dragStartNorm by remember { mutableStateOf<Offset?>(null) }
        var dragCurrentNorm by remember { mutableStateOf<Offset?>(null) }
        var canvasSize by remember { mutableStateOf(IntSize.Zero) }

        fun captureSnapshot(): EditorSnapshot = EditorSnapshot(
            cropLeft = cropLeft,
            cropTop = cropTop,
            cropRight = cropRight,
            cropBottom = cropBottom,
            markups = markups.toList(),
            piiEnabledMap = piiRegions.associate { it.id to it.enabled }
        )

        fun applySnapshot(snapshot: EditorSnapshot) {
            cropLeft = snapshot.cropLeft
            cropTop = snapshot.cropTop
            cropRight = snapshot.cropRight
            cropBottom = snapshot.cropBottom
            markups.clear()
            markups.addAll(snapshot.markups)
            for (i in piiRegions.indices) {
                val region = piiRegions[i]
                snapshot.piiEnabledMap[region.id]?.let { enabled ->
                    piiRegions[i] = region.copy(enabled = enabled)
                }
            }
        }

        fun pushUndoSnapshot() {
            if (undoStack.size >= 40) undoStack.removeAt(0)
            undoStack.add(captureSnapshot())
            redoStack.clear()
        }

        fun performUndo() {
            if (undoStack.isEmpty()) return
            redoStack.add(captureSnapshot())
            val prev = undoStack.removeAt(undoStack.lastIndex)
            applySnapshot(prev)
        }

        fun performRedo() {
            if (redoStack.isEmpty()) return
            undoStack.add(captureSnapshot())
            val next = redoStack.removeAt(redoStack.lastIndex)
            applySnapshot(next)
        }

        val hasEdits = cropLeft > 0.001f ||
            cropTop > 0.001f ||
            cropRight < 0.999f ||
            cropBottom < 0.999f ||
            markups.isNotEmpty() ||
            piiRegions.any { it.enabled }

        fun runSmartPiiScan(bmp: Bitmap) {
            scope.launch {
                isScanningPii = true
                piiStatusText = "Scanning for sensitive info…"
                val scan = OcrAndBarcodeEngine.scanBitmap(bmp)
                val found = PiiRedactionEngine.findSensitiveRegions(scan.textBoxes, bmp.width, bmp.height)
                piiRegions.clear()
                piiRegions.addAll(found)
                if (screenshot != null && scan.fullText.isNotBlank()) {
                    app.repository.updateOcrText(screenshot!!.id, scan.fullText)
                }
                piiStatusText = when {
                    scan.errorMessage != null -> scan.errorMessage
                    found.isEmpty() -> "No emails, phones, cards, or codes detected. Use Blur to hide areas manually."
                    else -> "${found.size} sensitive item(s) found — tap any box to toggle."
                }
                isScanningPii = false
            }
        }

        LaunchedEffect(screenshotId) {
            isLoading = true
            val entity = app.repository.getScreenshotById(screenshotId)
            screenshot = entity
            if (entity != null) {
                val bmp = ThumbnailCache.loadFullBitmap(
                    context = this@EditorActivity,
                    uriString = entity.uriString,
                    filePath = entity.filePath,
                    maxEdgePx = 2048
                )
                if (bmp != null) {
                    ownedBitmaps.add(bmp)
                }
                baseBitmap = bmp
                if (bmp != null && initialTool == EditorTool.SMART_REDACT) {
                    runSmartPiiScan(bmp)
                }
            }
            isLoading = false
        }

        fun renderFinalBitmap(): Bitmap? {
            val src = baseBitmap ?: return null
            val allRedactionRects = buildList {
                piiRegions.filter { it.enabled }.forEach { add(it.bounds) }
                markups.filterIsInstance<MarkupItem.BlurBox>().forEach { box ->
                    val l = (min(box.topLeft.x, box.bottomRight.x) * src.width).roundToInt()
                    val t = (min(box.topLeft.y, box.bottomRight.y) * src.height).roundToInt()
                    val r = (max(box.topLeft.x, box.bottomRight.x) * src.width).roundToInt()
                    val b = (max(box.topLeft.y, box.bottomRight.y) * src.height).roundToInt()
                    add(Rect(l, t, r, b))
                }
            }
            val redacted = if (allRedactionRects.isNotEmpty()) {
                PiiRedactionEngine.applyPermanentRedaction(src, allRedactionRects, redactionStyle)
            } else {
                src.copy(Bitmap.Config.ARGB_8888, true)
            }

            val canvas = Canvas(redacted)
            val strokeScale = max(src.width, src.height) / 1080f
            markups.forEach { item ->
                when (item) {
                    is MarkupItem.Arrow -> {
                        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = item.color.toArgb()
                            strokeWidth = 9f * strokeScale
                            style = Paint.Style.STROKE
                            strokeCap = Paint.Cap.ROUND
                        }
                        val sx = item.start.x * src.width
                        val sy = item.start.y * src.height
                        val ex = item.end.x * src.width
                        val ey = item.end.y * src.height
                        canvas.drawLine(sx, sy, ex, ey, p)
                        val angle = atan2((ey - sy).toDouble(), (ex - sx).toDouble())
                        val headLen = 32f * strokeScale
                        val x1 = ex - (headLen * cos(angle - Math.PI / 6)).toFloat()
                        val y1 = ey - (headLen * sin(angle - Math.PI / 6)).toFloat()
                        val x2 = ex - (headLen * cos(angle + Math.PI / 6)).toFloat()
                        val y2 = ey - (headLen * sin(angle + Math.PI / 6)).toFloat()
                        canvas.drawLine(ex, ey, x1, y1, p)
                        canvas.drawLine(ex, ey, x2, y2, p)
                    }
                    is MarkupItem.Highlight -> {
                        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = item.color.copy(alpha = 0.38f).toArgb()
                            style = Paint.Style.FILL
                        }
                        val l = min(item.topLeft.x, item.bottomRight.x) * src.width
                        val t = min(item.topLeft.y, item.bottomRight.y) * src.height
                        val r = max(item.topLeft.x, item.bottomRight.x) * src.width
                        val b = max(item.topLeft.y, item.bottomRight.y) * src.height
                        val rad = 10f * strokeScale
                        canvas.drawRoundRect(l, t, r, b, rad, rad, p)
                    }
                    is MarkupItem.BlurBox -> Unit
                }
            }

            val cLeft = (cropLeft * redacted.width).roundToInt().coerceIn(0, redacted.width - 2)
            val cTop = (cropTop * redacted.height).roundToInt().coerceIn(0, redacted.height - 2)
            val cRight = (cropRight * redacted.width).roundToInt().coerceIn(cLeft + 2, redacted.width)
            val cBottom = (cropBottom * redacted.height).roundToInt().coerceIn(cTop + 2, redacted.height)
            val cropped = Bitmap.createBitmap(redacted, cLeft, cTop, cRight - cLeft, cBottom - cTop)
            if (cropped !== redacted) redacted.recycle()
            return cropped
        }

        var replaceOriginal by remember { mutableStateOf(false) }

        fun saveAndFinish(shareAfter: Boolean) {
            if (saveState != EditorSaveState.IDLE) return
            scope.launch {
                if (!shareAfter) {
                    saveState = EditorSaveState.SAVING
                }
                val rendered = withContext(Dispatchers.IO) { renderFinalBitmap() }
                if (rendered == null) {
                    saveState = EditorSaveState.IDLE
                    Toast.makeText(this@EditorActivity, "Unable to export screenshot", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                if (shareAfter) {
                    ScreenshotActions.shareBitmap(this@EditorActivity, rendered, "AnyShot_Edited")
                    rendered.recycle()
                } else {
                    val src = screenshot
                    var fallbackToast: String? = null
                    val savedOk = withContext(Dispatchers.IO) {
                        val tmp = File(cacheDir, "edited_${System.currentTimeMillis()}.png")
                        try {
                            FileOutputStream(tmp).use { fos -> rendered.compress(Bitmap.CompressFormat.PNG, 100, fos) }
                            val fileSize = tmp.length()

                            if (replaceOriginal && src != null) {
                                // 1. Attempt direct overwrite on internal/Private Vault file or MediaStore URI
                                val isAppOwned = src.isPrivateVault ||
                                    src.filePath.startsWith(filesDir.absolutePath) ||
                                    src.filePath.startsWith(cacheDir.absolutePath)

                                val directOverwritten = runCatching {
                                    if (isAppOwned && src.filePath.isNotBlank()) {
                                        val target = File(src.filePath)
                                        FileOutputStream(target, false).use { out ->
                                            tmp.inputStream().use { input -> input.copyTo(out) }
                                        }
                                        true
                                    } else if (src.uriString.isNotBlank()) {
                                        val uri = android.net.Uri.parse(src.uriString)
                                        contentResolver.openOutputStream(uri, "wt")?.use { out ->
                                            tmp.inputStream().use { input -> input.copyTo(out) }
                                            true
                                        } ?: false
                                    } else {
                                        false
                                    }
                                }.getOrDefault(false)

                                if (directOverwritten) {
                                    app.repository.updateFileLocation(
                                        id = src.id,
                                        filePath = src.filePath,
                                        uriString = src.uriString,
                                        fileSizeBytes = fileSize
                                    )
                                    ThumbnailCache.evictWithCoil(this@EditorActivity, src.uriString, src.filePath)
                                    return@withContext true
                                }

                                // 2. Scoped storage blocked direct overwrite: save edited copy first, then try silent delete of original
                                val now = System.currentTimeMillis()
                                val name = "AnyShot_Edited_$now.png"
                                val written = DeletionStrategy.writeFileBackToScreenshotsGallery(this@EditorActivity, tmp, name)
                                if (written != null) {
                                    app.repository.insertScreenshot(
                                        ScreenshotEntity(
                                            uriString = written.first,
                                            filePath = written.second,
                                            fileName = name,
                                            capturedTime = now,
                                            deletionTime = -1L,
                                            status = "KEPT",
                                            fileSizeBytes = fileSize,
                                            sourcePackage = src.sourcePackage,
                                            sourceAppLabel = src.sourceAppLabel,
                                            collectionId = src.collectionId,
                                            note = src.note
                                        )
                                    )
                                    val delOutcome = DeletionStrategy.deletePermanently(this@EditorActivity, listOf(src))
                                    if (delOutcome is com.anyshot.app.data.DeletionOutcome.Completed) {
                                        app.repository.markDeleted(src.id)
                                        ThumbnailCache.evictWithCoil(this@EditorActivity, src.uriString, src.filePath)
                                    } else {
                                        fallbackToast = "Saved as copy — system blocked overwriting original"
                                    }
                                    return@withContext true
                                }
                                return@withContext false
                            }

                            // Default: Save as Copy
                            val now = System.currentTimeMillis()
                            val name = "AnyShot_Edited_$now.png"
                            val written = DeletionStrategy.writeFileBackToScreenshotsGallery(this@EditorActivity, tmp, name)
                            if (written != null) {
                                app.repository.insertScreenshot(
                                    ScreenshotEntity(
                                        uriString = written.first,
                                        filePath = written.second,
                                        fileName = name,
                                        capturedTime = now,
                                        deletionTime = -1L,
                                        status = "KEPT",
                                        fileSizeBytes = fileSize,
                                        sourcePackage = src?.sourcePackage,
                                        sourceAppLabel = src?.sourceAppLabel,
                                        collectionId = src?.collectionId,
                                        note = src?.note
                                    )
                                )
                                true
                            } else {
                                false
                            }
                        } finally {
                            tmp.delete()
                        }
                    }
                    rendered.recycle()
                    if (savedOk) {
                        fallbackToast?.let {
                            Toast.makeText(this@EditorActivity, it, Toast.LENGTH_LONG).show()
                        }
                        saveState = EditorSaveState.SAVED
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        delay(550L)
                        onClose()
                    } else {
                        saveState = EditorSaveState.IDLE
                        Toast.makeText(this@EditorActivity, "Could not save screenshot", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        val primaryColor = MaterialTheme.colorScheme.primary

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = if (activeTool == EditorTool.SMART_REDACT) "Smart Redact" else stringResource(R.string.editor_title),
                            style = MaterialTheme.typography.titleMedium
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onClose, modifier = Modifier.testTag("editor_close_btn")) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        if (undoStack.isNotEmpty() && saveState == EditorSaveState.IDLE) {
                            IconButton(
                                onClick = { performUndo() },
                                modifier = Modifier.testTag("editor_undo_btn")
                            ) {
                                Icon(painterResource(R.drawable.ic_hud_undo), contentDescription = stringResource(R.string.action_undo))
                            }
                        }
                        if (redoStack.isNotEmpty() && saveState == EditorSaveState.IDLE) {
                            IconButton(
                                onClick = { performRedo() },
                                modifier = Modifier.testTag("editor_redo_btn")
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_hud_undo),
                                    contentDescription = "Redo",
                                    modifier = Modifier.graphicsLayer(scaleX = -1f)
                                )
                            }
                        }
                        if (hasEdits && saveState == EditorSaveState.IDLE) {
                            IconButton(
                                onClick = { showResetConfirmDialog = true },
                                modifier = Modifier.testTag("editor_reset_btn")
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Reset changes")
                            }
                        }
                        Surface(
                            onClick = { if (saveState == EditorSaveState.IDLE) replaceOriginal = !replaceOriginal },
                            shape = RoundedCornerShape(999.dp),
                            color = if (replaceOriginal) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .padding(end = 4.dp)
                                .testTag("editor_replace_toggle")
                        ) {
                            Text(
                                text = if (replaceOriginal) "Replace" else "Copy",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (replaceOriginal) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                        IconButton(
                            onClick = { saveAndFinish(shareAfter = false) },
                            enabled = baseBitmap != null && saveState == EditorSaveState.IDLE,
                            modifier = Modifier.testTag("editor_save_btn")
                        ) {
                            AnimatedContent(
                                targetState = saveState,
                                transitionSpec = {
                                    (fadeIn() + scaleIn(
                                        initialScale = 0.55f,
                                        animationSpec = spring(dampingRatio = 0.58f, stiffness = 520f)
                                    )) togetherWith (fadeOut() + scaleOut(targetScale = 0.7f))
                                },
                                label = "editor_save_btn_anim"
                            ) { state ->
                                when (state) {
                                    EditorSaveState.IDLE -> Icon(
                                        painter = painterResource(R.drawable.ic_ui_save),
                                        contentDescription = stringResource(R.string.action_save)
                                    )
                                    EditorSaveState.SAVING -> CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp
                                    )
                                    EditorSaveState.SAVED -> Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "Saved",
                                        tint = semantic.mint,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }
                        IconButton(
                            onClick = { saveAndFinish(shareAfter = true) },
                            enabled = baseBitmap != null && saveState == EditorSaveState.IDLE,
                            modifier = Modifier.testTag("editor_share_btn")
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.action_share))
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .background(MaterialTheme.colorScheme.background)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = baseBitmap
                    if (isLoading) {
                        CircularProgressIndicator()
                    } else if (bmp == null) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(horizontal = 24.dp)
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
                    } else {
                        val imageBitmap = remember(bmp) { bmp.asImageBitmap() }
                        val imageRect = remember(canvasSize, bmp.width, bmp.height) {
                            computeFittedImageRect(canvasSize, bmp.width, bmp.height)
                        }

                        fun pointToNormalized(pt: Offset): Offset? {
                            if (imageRect.width <= 1f || imageRect.height <= 1f) return null
                            val nx = ((pt.x - imageRect.left) / imageRect.width).coerceIn(0f, 1f)
                            val ny = ((pt.y - imageRect.top) / imageRect.height).coerceIn(0f, 1f)
                            return Offset(nx, ny)
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .onSizeChanged { canvasSize = it }
                                .pointerInput(activeTool, piiRegions.size, imageRect) {
                                    if (activeTool == EditorTool.SMART_REDACT) {
                                        detectTapGestures { tap ->
                                            if (imageRect.width <= 1f || imageRect.height <= 1f) return@detectTapGestures
                                            if (tap.x < imageRect.left - 12f || tap.x > imageRect.right + 12f ||
                                                tap.y < imageRect.top - 12f || tap.y > imageRect.bottom + 12f
                                            ) {
                                                return@detectTapGestures
                                            }
                                            val nx = ((tap.x - imageRect.left) / imageRect.width).coerceIn(0f, 1f)
                                            val ny = ((tap.y - imageRect.top) / imageRect.height).coerceIn(0f, 1f)
                                            val ix = (nx * bmp.width).roundToInt()
                                            val iy = (ny * bmp.height).roundToInt()
                                            val idx = piiRegions.indexOfFirst { it.bounds.contains(ix, iy) }
                                            if (idx >= 0) {
                                                pushUndoSnapshot()
                                                val cur = piiRegions[idx]
                                                piiRegions[idx] = cur.copy(enabled = !cur.enabled)
                                            }
                                        }
                                    }
                                }
                                .pointerInput(activeTool, imageRect) {
                                    if (activeTool == EditorTool.CROP) {
                                        var activeHandle = CropDragHandle.NONE
                                        val hitR = 40.dp.toPx()
                                        val minFrac = 0.12f
                                        detectDragGestures(
                                            onDragStart = { pos ->
                                                if (imageRect.width <= 1f || imageRect.height <= 1f) return@detectDragGestures
                                                val cl = imageRect.left + cropLeft * imageRect.width
                                                val ct = imageRect.top + cropTop * imageRect.height
                                                val cr = imageRect.left + cropRight * imageRect.width
                                                val cb = imageRect.top + cropBottom * imageRect.height
                                                fun near(ax: Float, ay: Float): Boolean =
                                                    abs(pos.x - ax) <= hitR && abs(pos.y - ay) <= hitR
                                                activeHandle = when {
                                                    near(cl, ct) -> CropDragHandle.TOP_LEFT
                                                    near(cr, ct) -> CropDragHandle.TOP_RIGHT
                                                    near(cl, cb) -> CropDragHandle.BOTTOM_LEFT
                                                    near(cr, cb) -> CropDragHandle.BOTTOM_RIGHT
                                                    abs(pos.x - cl) <= hitR && pos.y in (ct - hitR)..(cb + hitR) -> CropDragHandle.LEFT
                                                    abs(pos.x - cr) <= hitR && pos.y in (ct - hitR)..(cb + hitR) -> CropDragHandle.RIGHT
                                                    abs(pos.y - ct) <= hitR && pos.x in (cl - hitR)..(cr + hitR) -> CropDragHandle.TOP
                                                    abs(pos.y - cb) <= hitR && pos.x in (cl - hitR)..(cr + hitR) -> CropDragHandle.BOTTOM
                                                    pos.x in cl..cr && pos.y in ct..cb -> CropDragHandle.MOVE
                                                    else -> CropDragHandle.NONE
                                                }
                                                if (activeHandle != CropDragHandle.NONE) {
                                                    pushUndoSnapshot()
                                                }
                                            },
                                            onDrag = { change, dragAmount ->
                                                if (activeHandle == CropDragHandle.NONE || imageRect.width <= 1f || imageRect.height <= 1f) return@detectDragGestures
                                                change.consume()
                                                val dx = dragAmount.x / imageRect.width
                                                val dy = dragAmount.y / imageRect.height
                                                when (activeHandle) {
                                                    CropDragHandle.TOP_LEFT -> {
                                                        cropLeft = (cropLeft + dx).coerceIn(0f, cropRight - minFrac)
                                                        cropTop = (cropTop + dy).coerceIn(0f, cropBottom - minFrac)
                                                    }
                                                    CropDragHandle.TOP_RIGHT -> {
                                                        cropRight = (cropRight + dx).coerceIn(cropLeft + minFrac, 1f)
                                                        cropTop = (cropTop + dy).coerceIn(0f, cropBottom - minFrac)
                                                    }
                                                    CropDragHandle.BOTTOM_LEFT -> {
                                                        cropLeft = (cropLeft + dx).coerceIn(0f, cropRight - minFrac)
                                                        cropBottom = (cropBottom + dy).coerceIn(cropTop + minFrac, 1f)
                                                    }
                                                    CropDragHandle.BOTTOM_RIGHT -> {
                                                        cropRight = (cropRight + dx).coerceIn(cropLeft + minFrac, 1f)
                                                        cropBottom = (cropBottom + dy).coerceIn(cropTop + minFrac, 1f)
                                                    }
                                                    CropDragHandle.LEFT -> cropLeft = (cropLeft + dx).coerceIn(0f, cropRight - minFrac)
                                                    CropDragHandle.RIGHT -> cropRight = (cropRight + dx).coerceIn(cropLeft + minFrac, 1f)
                                                    CropDragHandle.TOP -> cropTop = (cropTop + dy).coerceIn(0f, cropBottom - minFrac)
                                                    CropDragHandle.BOTTOM -> cropBottom = (cropBottom + dy).coerceIn(cropTop + minFrac, 1f)
                                                    CropDragHandle.MOVE -> {
                                                        val w = cropRight - cropLeft
                                                        val h = cropBottom - cropTop
                                                        val nl = (cropLeft + dx).coerceIn(0f, 1f - w)
                                                        val nt = (cropTop + dy).coerceIn(0f, 1f - h)
                                                        cropLeft = nl
                                                        cropRight = nl + w
                                                        cropTop = nt
                                                        cropBottom = nt + h
                                                    }
                                                    CropDragHandle.NONE -> Unit
                                                }
                                            },
                                            onDragEnd = { activeHandle = CropDragHandle.NONE },
                                            onDragCancel = { activeHandle = CropDragHandle.NONE }
                                        )
                                    } else if (activeTool in setOf(EditorTool.ARROW, EditorTool.HIGHLIGHT, EditorTool.BLUR_BRUSH)) {
                                        detectDragGestures(
                                            onDragStart = { offset ->
                                                val norm = pointToNormalized(offset) ?: return@detectDragGestures
                                                dragStartNorm = norm
                                                dragCurrentNorm = norm
                                            },
                                            onDrag = { change, _ ->
                                                change.consume()
                                                val norm = pointToNormalized(change.position) ?: return@detectDragGestures
                                                dragCurrentNorm = norm
                                            },
                                            onDragEnd = {
                                                val s = dragStartNorm
                                                val e = dragCurrentNorm
                                                if (s != null && e != null) {
                                                    pushUndoSnapshot()
                                                    when (activeTool) {
                                                        EditorTool.ARROW -> markups.add(MarkupItem.Arrow(s, e, Color(0xFFEF4444)))
                                                        EditorTool.HIGHLIGHT -> markups.add(MarkupItem.Highlight(s, e, Color(0xFFFACC15)))
                                                        EditorTool.BLUR_BRUSH -> markups.add(MarkupItem.BlurBox(s, e))
                                                        else -> Unit
                                                    }
                                                }
                                                dragStartNorm = null
                                                dragCurrentNorm = null
                                            }
                                        )
                                    }
                                }
                        ) {
                            Image(
                                bitmap = imageBitmap,
                                contentDescription = "Screenshot Canvas",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )

                            ComposeCanvas(modifier = Modifier.fillMaxSize()) {
                                val fit = computeFittedImageRect(
                                    IntSize(size.width.roundToInt(), size.height.roundToInt()),
                                    bmp.width,
                                    bmp.height
                                )
                                if (fit.width <= 1f || fit.height <= 1f) return@ComposeCanvas

                                fun toCanvas(norm: Offset): Offset = Offset(
                                    fit.left + norm.x * fit.width,
                                    fit.top + norm.y * fit.height
                                )

                                piiRegions.forEach { region ->
                                    val left = fit.left + (region.bounds.left.toFloat() / bmp.width) * fit.width
                                    val top = fit.top + (region.bounds.top.toFloat() / bmp.height) * fit.height
                                    val rw = (region.bounds.width().toFloat() / bmp.width) * fit.width
                                    val rh = (region.bounds.height().toFloat() / bmp.height) * fit.height
                                    if (region.enabled) {
                                        drawRect(
                                            color = if (redactionStyle == RedactionStyle.BLACKOUT) Color.Black else Color(0xDD1E293B),
                                            topLeft = Offset(left, top),
                                            size = Size(rw, rh)
                                        )
                                        drawRect(
                                            color = primaryColor,
                                            topLeft = Offset(left, top),
                                            size = Size(rw, rh),
                                            style = Stroke(width = 2.dp.toPx())
                                        )
                                    } else {
                                        drawRect(
                                            color = Color(0x8834D399),
                                            topLeft = Offset(left, top),
                                            size = Size(rw, rh),
                                            style = Stroke(width = 2.dp.toPx())
                                        )
                                    }
                                }

                                fun drawCanvasArrow(startPt: Offset, endPt: Offset, color: Color) {
                                    val strokeW = 4.dp.toPx()
                                    drawLine(color, startPt, endPt, strokeWidth = strokeW, cap = StrokeCap.Round)
                                    val angle = atan2((endPt.y - startPt.y).toDouble(), (endPt.x - startPt.x).toDouble())
                                    val headLen = 18.dp.toPx()
                                    val p1 = Offset(
                                        endPt.x - (headLen * cos(angle - Math.PI / 6)).toFloat(),
                                        endPt.y - (headLen * sin(angle - Math.PI / 6)).toFloat()
                                    )
                                    val p2 = Offset(
                                        endPt.x - (headLen * cos(angle + Math.PI / 6)).toFloat(),
                                        endPt.y - (headLen * sin(angle + Math.PI / 6)).toFloat()
                                    )
                                    drawLine(color, endPt, p1, strokeWidth = strokeW, cap = StrokeCap.Round)
                                    drawLine(color, endPt, p2, strokeWidth = strokeW, cap = StrokeCap.Round)
                                }

                                markups.forEach { item ->
                                    when (item) {
                                        is MarkupItem.Arrow -> {
                                            drawCanvasArrow(toCanvas(item.start), toCanvas(item.end), item.color)
                                        }
                                        is MarkupItem.Highlight -> {
                                            val l = fit.left + min(item.topLeft.x, item.bottomRight.x) * fit.width
                                            val t = fit.top + min(item.topLeft.y, item.bottomRight.y) * fit.height
                                            val bw = abs(item.bottomRight.x - item.topLeft.x) * fit.width
                                            val bh = abs(item.bottomRight.y - item.topLeft.y) * fit.height
                                            drawRect(
                                                color = item.color.copy(alpha = 0.38f),
                                                topLeft = Offset(l, t),
                                                size = Size(bw, bh)
                                            )
                                        }
                                        is MarkupItem.BlurBox -> {
                                            val l = fit.left + min(item.topLeft.x, item.bottomRight.x) * fit.width
                                            val t = fit.top + min(item.topLeft.y, item.bottomRight.y) * fit.height
                                            val bw = abs(item.bottomRight.x - item.topLeft.x) * fit.width
                                            val bh = abs(item.bottomRight.y - item.topLeft.y) * fit.height
                                            drawRect(
                                                color = if (redactionStyle == RedactionStyle.BLACKOUT) Color.Black else Color(0xDD1E293B),
                                                topLeft = Offset(l, t),
                                                size = Size(bw, bh)
                                            )
                                        }
                                    }
                                }

                                // Live drag preview
                                val ds = dragStartNorm
                                val dc = dragCurrentNorm
                                if (ds != null && dc != null) {
                                    when (activeTool) {
                                        EditorTool.ARROW -> drawCanvasArrow(toCanvas(ds), toCanvas(dc), Color(0xFFEF4444))
                                        EditorTool.HIGHLIGHT -> {
                                            val l = fit.left + min(ds.x, dc.x) * fit.width
                                            val t = fit.top + min(ds.y, dc.y) * fit.height
                                            drawRect(
                                                color = Color(0xFFFACC15).copy(alpha = 0.38f),
                                                topLeft = Offset(l, t),
                                                size = Size(abs(dc.x - ds.x) * fit.width, abs(dc.y - ds.y) * fit.height)
                                            )
                                        }
                                        EditorTool.BLUR_BRUSH -> {
                                            val l = fit.left + min(ds.x, dc.x) * fit.width
                                            val t = fit.top + min(ds.y, dc.y) * fit.height
                                            drawRect(
                                                color = primaryColor.copy(alpha = 0.55f),
                                                topLeft = Offset(l, t),
                                                size = Size(abs(dc.x - ds.x) * fit.width, abs(dc.y - ds.y) * fit.height)
                                            )
                                        }
                                        else -> Unit
                                    }
                                }

                                if (activeTool == EditorTool.CROP) {
                                    val cl = fit.left + cropLeft * fit.width
                                    val ct = fit.top + cropTop * fit.height
                                    val cr = fit.left + cropRight * fit.width
                                    val cb = fit.top + cropBottom * fit.height
                                    val cw = (cr - cl).coerceAtLeast(1f)
                                    val ch = (cb - ct).coerceAtLeast(1f)
                                    val scrim = Color.Black.copy(alpha = 0.52f)
                                    // Dimmed regions outside the crop frame
                                    if (ct > fit.top) drawRect(scrim, Offset(fit.left, fit.top), Size(fit.width, ct - fit.top))
                                    if (cb < fit.bottom) drawRect(scrim, Offset(fit.left, cb), Size(fit.width, fit.bottom - cb))
                                    if (cl > fit.left) drawRect(scrim, Offset(fit.left, ct), Size(cl - fit.left, ch))
                                    if (cr < fit.right) drawRect(scrim, Offset(cr, ct), Size(fit.right - cr, ch))
                                    // Rule-of-thirds grid inside crop frame
                                    val gridColor = Color.White.copy(alpha = 0.35f)
                                    for (i in 1..2) {
                                        val gx = cl + cw * (i / 3f)
                                        val gy = ct + ch * (i / 3f)
                                        drawLine(gridColor, Offset(gx, ct), Offset(gx, cb), strokeWidth = 1.dp.toPx())
                                        drawLine(gridColor, Offset(cl, gy), Offset(cr, gy), strokeWidth = 1.dp.toPx())
                                    }
                                    // Outer border
                                    drawRect(
                                        color = Color.White.copy(alpha = 0.9f),
                                        topLeft = Offset(cl, ct),
                                        size = Size(cw, ch),
                                        style = Stroke(width = 1.5.dp.toPx())
                                    )
                                    // Bold L-shaped corner brackets + edge midpoint bars
                                    val arm = 22.dp.toPx().coerceAtMost(min(cw, ch) * 0.35f)
                                    val handleW = 4.5.dp.toPx()
                                    val handleColor = primaryColor
                                    // Top-Left
                                    drawLine(handleColor, Offset(cl, ct), Offset(cl + arm, ct), handleW, StrokeCap.Round)
                                    drawLine(handleColor, Offset(cl, ct), Offset(cl, ct + arm), handleW, StrokeCap.Round)
                                    // Top-Right
                                    drawLine(handleColor, Offset(cr, ct), Offset(cr - arm, ct), handleW, StrokeCap.Round)
                                    drawLine(handleColor, Offset(cr, ct), Offset(cr, ct + arm), handleW, StrokeCap.Round)
                                    // Bottom-Left
                                    drawLine(handleColor, Offset(cl, cb), Offset(cl + arm, cb), handleW, StrokeCap.Round)
                                    drawLine(handleColor, Offset(cl, cb), Offset(cl, cb - arm), handleW, StrokeCap.Round)
                                    // Bottom-Right
                                    drawLine(handleColor, Offset(cr, cb), Offset(cr - arm, cb), handleW, StrokeCap.Round)
                                    drawLine(handleColor, Offset(cr, cb), Offset(cr, cb - arm), handleW, StrokeCap.Round)
                                    // Edge midpoint pills
                                    val midBar = 18.dp.toPx()
                                    val mx = (cl + cr) / 2f
                                    val my = (ct + cb) / 2f
                                    drawLine(handleColor, Offset(mx - midBar / 2f, ct), Offset(mx + midBar / 2f, ct), handleW, StrokeCap.Round)
                                    drawLine(handleColor, Offset(mx - midBar / 2f, cb), Offset(mx + midBar / 2f, cb), handleW, StrokeCap.Round)
                                    drawLine(handleColor, Offset(cl, my - midBar / 2f), Offset(cl, my + midBar / 2f), handleW, StrokeCap.Round)
                                    drawLine(handleColor, Offset(cr, my - midBar / 2f), Offset(cr, my + midBar / 2f), handleW, StrokeCap.Round)
                                }
                            }
                        }
                    }
                }

                // Bottom tool controls — full-bleed LazyRow with horizontal contentPadding so trailing labels never clip
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .navigationBarsPadding()
                        .padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        when (activeTool) {
                            EditorTool.CROP -> {
                                Text(
                                    text = "Drag corners, edges, or inside the frame to crop.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            EditorTool.SMART_REDACT -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilterChip(
                                            selected = redactionStyle == RedactionStyle.PIXELATE,
                                            onClick = { redactionStyle = RedactionStyle.PIXELATE },
                                            label = { Text("Pixelate") }
                                        )
                                        FilterChip(
                                            selected = redactionStyle == RedactionStyle.BLACKOUT,
                                            onClick = { redactionStyle = RedactionStyle.BLACKOUT },
                                            label = { Text("Blackout") }
                                        )
                                    }
                                    FilterChip(
                                        selected = false,
                                        onClick = { baseBitmap?.let { runSmartPiiScan(it) } },
                                        label = { Text(if (isScanningPii) "Scanning…" else "Re-scan") }
                                    )
                                }
                                if (piiStatusText != null) {
                                    Text(
                                        text = piiStatusText!!,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = semantic.amber
                                    )
                                }
                            }
                            else -> {
                                Text(
                                    text = when (activeTool) {
                                        EditorTool.ARROW -> "Drag across the screenshot to draw an arrow."
                                        EditorTool.HIGHLIGHT -> "Drag a box over any area to highlight it."
                                        EditorTool.BLUR_BRUSH -> "Drag over any area to permanently obscure it."
                                        else -> ""
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(EditorTool.entries, key = { it.name }) { tool ->
                            val selected = activeTool == tool
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    activeTool = tool
                                    if (tool == EditorTool.SMART_REDACT && piiRegions.isEmpty()) {
                                        baseBitmap?.let { runSmartPiiScan(it) }
                                    }
                                },
                                leadingIcon = {
                                    Icon(
                                        painter = painterResource(tool.iconRes),
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = { Text(tool.label, maxLines = 1) },
                                modifier = Modifier.testTag("editor_tool_${tool.name.lowercase()}")
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                }
            }
        }

        if (showResetConfirmDialog) {
            AlertDialog(
                onDismissRequest = { showResetConfirmDialog = false },
                title = { Text("Reset edits?") },
                text = { Text("Discard your crop and markup changes and return to the original screenshot?") },
                confirmButton = {
                    Button(
                        onClick = {
                            pushUndoSnapshot()
                            cropLeft = 0f
                            cropTop = 0f
                            cropRight = 1f
                            cropBottom = 1f
                            markups.clear()
                            for (i in piiRegions.indices) {
                                piiRegions[i] = piiRegions[i].copy(enabled = false)
                            }
                            showResetConfirmDialog = false
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = semantic.crimson,
                            contentColor = Color.White
                        ),
                        modifier = Modifier.testTag("editor_reset_confirm_btn")
                    ) {
                        Text("Reset")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { showResetConfirmDialog = false },
                        modifier = Modifier.testTag("editor_reset_cancel_btn")
                    ) {
                        Text("Keep editing")
                    }
                }
            )
        }
    }
}
