package com.anyshot.app.ui.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.Save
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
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
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class EditorTool(val label: String) {
    CROP("Crop"),
    ARROW("Arrow"),
    HIGHLIGHT("Highlight"),
    BLUR_BRUSH("Blur Brush"),
    SMART_REDACT("Smart PII"),
    MOCKUP("Mockup")
}

private enum class MockupBackdrop(val label: String, val startColor: Int, val endColor: Int) {
    OCEAN("Ocean", 0xFF0F2027.toInt(), 0xFF2C5364.toInt()),
    SUNSET("Sunset", 0xFFFF512F.toInt(), 0xFFDD2476.toInt()),
    AURORA("Aurora", 0xFF134E5E.toInt(), 0xFF71B280.toInt()),
    INDIGO("Indigo", 0xFF3A1C71.toInt(), 0xFFD76D77.toInt()),
    SLATE("Matte", 0xFF1E293B.toInt(), 0xFF0F172A.toInt())
}

private sealed class MarkupItem {
    data class Arrow(val start: Offset, val end: Offset, val color: Color) : MarkupItem()
    data class Highlight(val points: List<Offset>, val color: Color) : MarkupItem()
    data class BlurBox(val topLeft: Offset, val bottomRight: Offset) : MarkupItem()
}

/**
 * Lightweight full-screen EditorActivity supporting:
 * - Crop (interactive bounds sliders + visual crop frame)
 * - Arrow, Highlighter, Manual Blur/Mosaic Brush
 * - Smart Privacy Blur (on-device ML Kit OCR + PII regex auto-detection with tap-to-toggle boxes)
 * - 1-tap Social Mockup Export (rounded corners, soft shadow, gradient/solid padding)
 * - Save copy to gallery or Share directly
 */
class EditorActivity : ComponentActivity() {

    companion object {
        const val EXTRA_SCREENSHOT_ID = "extra_editor_screenshot_id"
        const val EXTRA_START_MODE = "extra_editor_start_mode"
        const val MODE_CROP_MARKUP = "CROP_MARKUP"
        const val MODE_SMART_REDACT = "SMART_REDACT"
        const val MODE_SOCIAL_MOCKUP = "SOCIAL_MOCKUP"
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
                    initialTool = when (startMode) {
                        MODE_SMART_REDACT -> EditorTool.SMART_REDACT
                        MODE_SOCIAL_MOCKUP -> EditorTool.MOCKUP
                        else -> EditorTool.CROP
                    },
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
        var mockupBackdrop by remember { mutableStateOf(MockupBackdrop.OCEAN) }
        var mockupCornerDp by remember { mutableFloatStateOf(24f) }
        var mockupPaddingFraction by remember { mutableFloatStateOf(0.09f) }

        // Normalized crop rect (0..1)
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
                piiStatusText = "Scanning sensitive text offline…"
                val scan = OcrAndBarcodeEngine.scanBitmap(bmp)
                val found = PiiRedactionEngine.findSensitiveRegions(scan.textBoxes, bmp.width, bmp.height)
                piiRegions.clear()
                piiRegions.addAll(found)
                if (screenshot != null && scan.fullText.isNotBlank()) {
                    app.repository.updateOcrText(screenshot!!.id, scan.fullText)
                }
                piiStatusText = when {
                    scan.errorMessage != null -> scan.errorMessage
                    found.isEmpty() -> "No emails, phones, cards, OTPs, or @handles detected. Use Blur Brush for manual redaction."
                    else -> "${found.size} sensitive item(s) detected — tap any box to toggle."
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

        fun renderFinalBitmap(includeMockup: Boolean): Bitmap? {
            val src = baseBitmap ?: return null
            // 1. Apply PII + manual blur boxes permanently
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

            // 2. Draw Arrows & Highlighters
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

            // 3. Apply Crop
            val cLeft = (cropLeft * redacted.width).roundToInt().coerceIn(0, redacted.width - 2)
            val cTop = (cropTop * redacted.height).roundToInt().coerceIn(0, redacted.height - 2)
            val cRight = (cropRight * redacted.width).roundToInt().coerceIn(cLeft + 2, redacted.width)
            val cBottom = (cropBottom * redacted.height).roundToInt().coerceIn(cTop + 2, redacted.height)
            val cropped = Bitmap.createBitmap(redacted, cLeft, cTop, cRight - cLeft, cBottom - cTop)
            if (cropped !== redacted) redacted.recycle()

            if (!includeMockup) return cropped

            // 4. Social Mockup Framing (gradient/solid padding, soft shadow, rounded corners)
            val padPx = (max(cropped.width, cropped.height) * mockupPaddingFraction).roundToInt().coerceAtLeast(36)
            val outW = cropped.width + padPx * 2
            val outH = cropped.height + padPx * 2
            val mockup = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            val mCanvas = Canvas(mockup)

            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, outW.toFloat(), outH.toFloat(),
                    mockupBackdrop.startColor, mockupBackdrop.endColor,
                    Shader.TileMode.CLAMP
                )
            }
            mCanvas.drawRect(0f, 0f, outW.toFloat(), outH.toFloat(), bgPaint)

            val dstRect = RectF(
                padPx.toFloat(),
                padPx.toFloat(),
                (padPx + cropped.width).toFloat(),
                (padPx + cropped.height).toFloat()
            )
            val cornerPx = mockupCornerDp * (outW / 400f)

            // Soft elevated shadow
            val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x55000000
                setShadowLayer(padPx * 0.45f, 0f, padPx * 0.22f, 0x88000000.toInt())
            }
            mCanvas.drawRoundRect(dstRect, cornerPx, cornerPx, shadowPaint)

            // Clipped rounded screenshot
            val clipPath = Path().apply {
                addRoundRect(dstRect, cornerPx, cornerPx, Path.Direction.CW)
            }
            mCanvas.save()
            mCanvas.clipPath(clipPath)
            mCanvas.drawBitmap(cropped, null, dstRect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            mCanvas.restore()

            cropped.recycle()
            return mockup
        }

        fun saveAndFinish(shareAfter: Boolean) {
            scope.launch {
                val rendered = withContext(Dispatchers.IO) {
                    renderFinalBitmap(includeMockup = activeTool == EditorTool.MOCKUP)
                }
                if (rendered == null) {
                    Toast.makeText(this@EditorActivity, "Unable to export image", Toast.LENGTH_SHORT).show()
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
                        Toast.makeText(this@EditorActivity, "Saved edited copy to Screenshots", Toast.LENGTH_SHORT).show()
                        onClose()
                    } else {
                        Toast.makeText(this@EditorActivity, "Save failed", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = when (activeTool) {
                                EditorTool.SMART_REDACT -> "Smart Privacy Blur"
                                EditorTool.MOCKUP -> "Social Mockup"
                                else -> "Quick Crop & Markup"
                            },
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
                                Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo")
                            }
                        }
                        IconButton(
                            onClick = { saveAndFinish(shareAfter = false) },
                            modifier = Modifier.testTag("editor_save_btn")
                        ) {
                            Icon(Icons.Rounded.Save, contentDescription = "Save Copy")
                        }
                        IconButton(
                            onClick = { saveAndFinish(shareAfter = true) },
                            modifier = Modifier.testTag("editor_share_btn")
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = "Share Edited")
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
                // Interactive canvas area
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
                        Text("Screenshot not found", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        val imageBitmap = remember(bmp) { bmp.asImageBitmap() }
                        val mockupBgStart = Color(mockupBackdrop.startColor)
                        val mockupBgEnd = Color(mockupBackdrop.endColor)

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(
                                    if (activeTool == EditorTool.MOCKUP) {
                                        Modifier
                                            .clip(RoundedCornerShape(24.dp))
                                            .background(
                                                androidx.compose.ui.graphics.Brush.linearGradient(
                                                    listOf(mockupBgStart, mockupBgEnd)
                                                )
                                            )
                                            .padding((mockupPaddingFraction * 220f).dp)
                                    } else {
                                        Modifier
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .onSizeChanged { canvasSize = it }
                                    .pointerInput(activeTool, piiRegions.size) {
                                        if (activeTool == EditorTool.SMART_REDACT) {
                                            detectTapGestures { tap ->
                                                if (canvasSize.width == 0 || canvasSize.height == 0) return@detectTapGestures
                                                val nx = tap.x / canvasSize.width
                                                val ny = tap.y / canvasSize.height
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
                                    .pointerInput(activeTool) {
                                        if (activeTool in setOf(EditorTool.ARROW, EditorTool.HIGHLIGHT, EditorTool.BLUR_BRUSH)) {
                                            detectDragGestures(
                                                onDragStart = { offset ->
                                                    if (canvasSize.width <= 0 || canvasSize.height <= 0) return@detectDragGestures
                                                    val norm = Offset(
                                                        (offset.x / canvasSize.width).coerceIn(0f, 1f),
                                                        (offset.y / canvasSize.height).coerceIn(0f, 1f)
                                                    )
                                                    dragStartNorm = norm
                                                    dragCurrentNorm = norm
                                                    if (activeTool == EditorTool.HIGHLIGHT) {
                                                        activeHighlightPoints = listOf(norm)
                                                    }
                                                },
                                                onDrag = { change, _ ->
                                                    change.consume()
                                                    if (canvasSize.width <= 0 || canvasSize.height <= 0) return@detectDragGestures
                                                    val norm = Offset(
                                                        (change.position.x / canvasSize.width).coerceIn(0f, 1f),
                                                        (change.position.y / canvasSize.height).coerceIn(0f, 1f)
                                                    )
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
                                    contentScale = ContentScale.FillBounds,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(
                                            RoundedCornerShape(
                                                if (activeTool == EditorTool.MOCKUP) mockupCornerDp.dp else 14.dp
                                            )
                                        )
                                )

                                ComposeCanvas(modifier = Modifier.fillMaxSize()) {
                                    val w = size.width
                                    val h = size.height

                                    // Draw detected PII boxes
                                    piiRegions.forEach { region ->
                                        val left = (region.bounds.left.toFloat() / bmp.width) * w
                                        val top = (region.bounds.top.toFloat() / bmp.height) * h
                                        val rw = (region.bounds.width().toFloat() / bmp.width) * w
                                        val rh = (region.bounds.height().toFloat() / bmp.height) * h
                                        if (region.enabled) {
                                            drawRect(
                                                color = if (redactionStyle == RedactionStyle.BLACKOUT) Color.Black else Color(0xDD1E293B),
                                                topLeft = Offset(left, top),
                                                size = Size(rw, rh)
                                            )
                                            drawRect(
                                                color = Color(0xFFC084FC),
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

                                    // Draw committed markups
                                    markups.forEach { item ->
                                        when (item) {
                                            is MarkupItem.Arrow -> {
                                                val s = Offset(item.start.x * w, item.start.y * h)
                                                val e = Offset(item.end.x * w, item.end.y * h)
                                                drawLine(item.color, s, e, strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
                                            }
                                            is MarkupItem.Highlight -> {
                                                for (i in 0 until item.points.lastIndex) {
                                                    val p1 = Offset(item.points[i].x * w, item.points[i].y * h)
                                                    val p2 = Offset(item.points[i + 1].x * w, item.points[i + 1].y * h)
                                                    drawLine(
                                                        item.color.copy(alpha = 0.45f),
                                                        p1, p2,
                                                        strokeWidth = 14.dp.toPx(),
                                                        cap = StrokeCap.Round
                                                    )
                                                }
                                            }
                                            is MarkupItem.BlurBox -> {
                                                val l = min(item.topLeft.x, item.bottomRight.x) * w
                                                val t = min(item.topLeft.y, item.bottomRight.y) * h
                                                val bw = kotlin.math.abs(item.bottomRight.x - item.topLeft.x) * w
                                                val bh = kotlin.math.abs(item.bottomRight.y - item.topLeft.y) * h
                                                drawRect(
                                                    color = if (redactionStyle == RedactionStyle.BLACKOUT) Color.Black else Color(0xDD1E293B),
                                                    topLeft = Offset(l, t),
                                                    size = Size(bw, bh)
                                                )
                                            }
                                        }
                                    }

                                    // Active drag preview
                                    val ds = dragStartNorm
                                    val dc = dragCurrentNorm
                                    if (ds != null && dc != null) {
                                        when (activeTool) {
                                            EditorTool.ARROW -> drawLine(
                                                Color(0xFFEF4444),
                                                Offset(ds.x * w, ds.y * h),
                                                Offset(dc.x * w, dc.y * h),
                                                strokeWidth = 4.dp.toPx(),
                                                cap = StrokeCap.Round
                                            )
                                            EditorTool.BLUR_BRUSH -> {
                                                val l = min(ds.x, dc.x) * w
                                                val t = min(ds.y, dc.y) * h
                                                drawRect(
                                                    color = Color(0x99C084FC),
                                                    topLeft = Offset(l, t),
                                                    size = Size(kotlin.math.abs(dc.x - ds.x) * w, kotlin.math.abs(dc.y - ds.y) * h)
                                                )
                                            }
                                            else -> Unit
                                        }
                                    }

                                    // Crop frame indicator
                                    if (activeTool == EditorTool.CROP) {
                                        val cl = cropLeft * w
                                        val ct = cropTop * h
                                        val cr = cropRight * w
                                        val cb = cropBottom * h
                                        drawRect(
                                            color = Color(0xFF7CACF8),
                                            topLeft = Offset(cl, ct),
                                            size = Size(cr - cl, cb - ct),
                                            style = Stroke(width = 2.5.dp.toPx())
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Tool-specific controls drawer
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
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
                                    label = { Text(if (isScanningPii) "Scanning…" else "Re-scan PII") }
                                )
                            }
                            if (piiStatusText != null) {
                                Text(
                                    text = piiStatusText!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = semantic.violet
                                )
                            }
                        }
                        EditorTool.MOCKUP -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                MockupBackdrop.entries.forEach { preset ->
                                    val selected = preset == mockupBackdrop
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(
                                                androidx.compose.ui.graphics.Brush.linearGradient(
                                                    listOf(Color(preset.startColor), Color(preset.endColor))
                                                )
                                            )
                                            .border(
                                                width = if (selected) 2.5.dp else 1.dp,
                                                color = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.4f),
                                                shape = CircleShape
                                            )
                                            .clickable { mockupBackdrop = preset },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (selected) {
                                            Icon(Icons.Rounded.Check, contentDescription = preset.label, tint = Color.White, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Padding", style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(64.dp))
                                Slider(
                                    value = mockupPaddingFraction,
                                    onValueChange = { mockupPaddingFraction = it },
                                    valueRange = 0.04f..0.18f,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        else -> {
                            Text(
                                text = when (activeTool) {
                                    EditorTool.ARROW -> "Drag across the screenshot to place a callout arrow."
                                    EditorTool.HIGHLIGHT -> "Drag across text to highlight."
                                    EditorTool.BLUR_BRUSH -> "Drag a rectangle over any area to permanently redact it."
                                    else -> ""
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Tool strip
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        EditorTool.entries.forEach { tool ->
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
                                    val icon = when (tool) {
                                        EditorTool.CROP -> Icons.Rounded.Crop
                                        EditorTool.ARROW -> Icons.Rounded.NorthEast
                                        EditorTool.HIGHLIGHT -> Icons.Rounded.Brush
                                        EditorTool.BLUR_BRUSH -> Icons.Rounded.BlurOn
                                        EditorTool.SMART_REDACT -> Icons.Rounded.BlurOn
                                        EditorTool.MOCKUP -> Icons.Rounded.AutoAwesome
                                    }
                                    Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = { Text(tool.label) },
                                modifier = Modifier.testTag("editor_tool_${tool.name.lowercase()}")
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                }
            }
        }
    }
}
