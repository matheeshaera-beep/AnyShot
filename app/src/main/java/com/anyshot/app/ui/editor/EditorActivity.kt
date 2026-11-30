package com.anyshot.app.ui.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.DrawableRes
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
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

private sealed class MarkupItem {
    data class Arrow(val start: Offset, val end: Offset, val color: Color) : MarkupItem()
    data class Highlight(val points: List<Offset>, val color: Color) : MarkupItem()
    data class BlurBox(val topLeft: Offset, val bottomRight: Offset) : MarkupItem()
}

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

        var screenshot by remember { mutableStateOf<ScreenshotEntity?>(null) }
        var baseBitmap by remember { mutableStateOf<Bitmap?>(null) }
        var isLoading by remember { mutableStateOf(true) }
        var isScanningPii by remember { mutableStateOf(false) }
        var piiStatusText by remember { mutableStateOf<String?>(null) }

        var activeTool by remember { mutableStateOf(initialTool) }
        var redactionStyle by remember { mutableStateOf(RedactionStyle.PIXELATE) }

        var cropLeft by remember { mutableFloatStateOf(0f) }
        var cropTop by remember { mutableFloatStateOf(0f) }
        var cropRight by remember { mutableFloatStateOf(1f) }
        var cropBottom by remember { mutableFloatStateOf(1f) }

        val markups = remember { mutableStateListOf<MarkupItem>() }
        val piiRegions = remember { mutableStateListOf<SensitiveRegion>() }

        var dragStartNorm by remember { mutableStateOf<Offset?>(null) }
        var dragCurrentNorm by remember { mutableStateOf<Offset?>(null) }
        var activeHighlightPoints by remember { mutableStateOf<List<Offset>>(emptyList()) }
        var canvasSize by remember { mutableStateOf(IntSize.Zero) }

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
                        if (item.points.size >= 2) {
                            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = item.color.copy(alpha = 0.42f).toArgb()
                                strokeWidth = 34f * strokeScale
                                style = Paint.Style.STROKE
                                strokeCap = Paint.Cap.ROUND
                                strokeJoin = Paint.Join.ROUND
                            }
                            val path = Path().apply {
                                moveTo(item.points.first().x * src.width, item.points.first().y * src.height)
                                item.points.drop(1).forEach { pt ->
                                    lineTo(pt.x * src.width, pt.y * src.height)
                                }
                            }
                            canvas.drawPath(path, p)
                        }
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

        fun saveAndFinish(shareAfter: Boolean) {
            scope.launch {
                val rendered = withContext(Dispatchers.IO) { renderFinalBitmap() }
                if (rendered == null) {
                    Toast.makeText(this@EditorActivity, "Unable to export screenshot", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                if (shareAfter) {
                    ScreenshotActions.shareBitmap(this@EditorActivity, rendered, "AnyShot_Edited")
                    rendered.recycle()
                } else {
                    val saved = withContext(Dispatchers.IO) {
                        val tmp = File(cacheDir, "edited_${System.currentTimeMillis()}.png")
                        FileOutputStream(tmp).use { fos -> rendered.compress(Bitmap.CompressFormat.PNG, 100, fos) }
                        val name = "AnyShot_Edited_${System.currentTimeMillis()}.png"
                        val result = DeletionStrategy.writeFileBackToScreenshotsGallery(this@EditorActivity, tmp, name)
                        tmp.delete()
                        result
                    }
                    rendered.recycle()
                    if (saved != null) {
                        Toast.makeText(this@EditorActivity, "Saved copy to Screenshots", Toast.LENGTH_SHORT).show()
                        onClose()
                    } else {
                        Toast.makeText(this@EditorActivity, "Could not save copy", Toast.LENGTH_SHORT).show()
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
                        if (markups.isNotEmpty()) {
                            IconButton(
                                onClick = { markups.removeAt(markups.lastIndex) },
                                modifier = Modifier.testTag("editor_undo_btn")
                            ) {
                                Icon(painterResource(R.drawable.ic_hud_undo), contentDescription = stringResource(R.string.action_undo))
                            }
                        }
                        IconButton(
                            onClick = { saveAndFinish(shareAfter = false) },
                            enabled = baseBitmap != null,
                            modifier = Modifier.testTag("editor_save_btn")
                        ) {
                            Icon(painterResource(R.drawable.ic_ui_save), contentDescription = stringResource(R.string.action_save))
                        }
                        IconButton(
                            onClick = { saveAndFinish(shareAfter = true) },
                            enabled = baseBitmap != null,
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
                                                val cur = piiRegions[idx]
                                                piiRegions[idx] = cur.copy(enabled = !cur.enabled)
                                            }
                                        }
                                    }
                                }
                                .pointerInput(activeTool, imageRect) {
                                    if (activeTool in setOf(EditorTool.ARROW, EditorTool.HIGHLIGHT, EditorTool.BLUR_BRUSH)) {
                                        detectDragGestures(
                                            onDragStart = { offset ->
                                                val norm = pointToNormalized(offset) ?: return@detectDragGestures
                                                dragStartNorm = norm
                                                dragCurrentNorm = norm
                                                if (activeTool == EditorTool.HIGHLIGHT) {
                                                    activeHighlightPoints = listOf(norm)
                                                }
                                            },
                                            onDrag = { change, _ ->
                                                change.consume()
                                                val norm = pointToNormalized(change.position) ?: return@detectDragGestures
                                                dragCurrentNorm = norm
                                                if (activeTool == EditorTool.HIGHLIGHT) {
                                                    activeHighlightPoints = activeHighlightPoints + norm
                                                }
                                            },
                                            onDragEnd = {
                                                val s = dragStartNorm
                                                val e = dragCurrentNorm
                                                if (s != null && e != null) {
                                                    when (activeTool) {
                                                        EditorTool.ARROW -> markups.add(MarkupItem.Arrow(s, e, Color(0xFFEF4444)))
                                                        EditorTool.HIGHLIGHT -> markups.add(MarkupItem.Highlight(activeHighlightPoints, Color(0xFFFACC15)))
                                                        EditorTool.BLUR_BRUSH -> markups.add(MarkupItem.BlurBox(s, e))
                                                        else -> Unit
                                                    }
                                                }
                                                dragStartNorm = null
                                                dragCurrentNorm = null
                                                activeHighlightPoints = emptyList()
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

                                markups.forEach { item ->
                                    when (item) {
                                        is MarkupItem.Arrow -> {
                                            drawLine(
                                                item.color,
                                                toCanvas(item.start),
                                                toCanvas(item.end),
                                                strokeWidth = 4.dp.toPx(),
                                                cap = StrokeCap.Round
                                            )
                                        }
                                        is MarkupItem.Highlight -> {
                                            for (i in 0 until item.points.lastIndex) {
                                                drawLine(
                                                    item.color.copy(alpha = 0.45f),
                                                    toCanvas(item.points[i]),
                                                    toCanvas(item.points[i + 1]),
                                                    strokeWidth = 14.dp.toPx(),
                                                    cap = StrokeCap.Round
                                                )
                                            }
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
                                        EditorTool.ARROW -> drawLine(
                                            Color(0xFFEF4444),
                                            toCanvas(ds),
                                            toCanvas(dc),
                                            strokeWidth = 4.dp.toPx(),
                                            cap = StrokeCap.Round
                                        )
                                        EditorTool.HIGHLIGHT -> {
                                            for (i in 0 until activeHighlightPoints.lastIndex) {
                                                drawLine(
                                                    Color(0xFFFACC15).copy(alpha = 0.45f),
                                                    toCanvas(activeHighlightPoints[i]),
                                                    toCanvas(activeHighlightPoints[i + 1]),
                                                    strokeWidth = 14.dp.toPx(),
                                                    cap = StrokeCap.Round
                                                )
                                            }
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
                                    drawRect(
                                        color = primaryColor,
                                        topLeft = Offset(cl, ct),
                                        size = Size(cr - cl, cb - ct),
                                        style = Stroke(width = 2.5.dp.toPx())
                                    )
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
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Top", style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(56.dp))
                                    Slider(
                                        value = cropTop,
                                        onValueChange = { cropTop = it.coerceAtMost(cropBottom - 0.15f) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Bottom", style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(56.dp))
                                    Slider(
                                        value = cropBottom,
                                        onValueChange = { cropBottom = it.coerceAtLeast(cropTop + 0.15f) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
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
                                        EditorTool.HIGHLIGHT -> "Drag across text to highlight it."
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
    }
}
