package com.anyshot.app.ui.editor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import androidx.core.content.FileProvider
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anyshot.app.R
import com.anyshot.app.ScreenshotApplication
import com.anyshot.app.data.DeletionOutcome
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
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class StudioDockTab(val label: String, @param:DrawableRes val iconRes: Int) {
    CROP("Crop", R.drawable.ic_hud_crop),
    DRAW("Draw", R.drawable.ic_ui_brush),
    SHAPES("Shapes", R.drawable.ic_ui_arrow_diag),
    TEXT("Text", R.drawable.ic_ui_note),
    REDACT("Redact", R.drawable.ic_hud_blur)
}

private enum class DrawSubTool(val label: String) { PEN("Pen"), HIGHLIGHT("Highlighter") }
private enum class ShapeSubTool(val label: String) { ARROW("Arrow"), RECT("Box"), CIRCLE("Circle") }
private enum class CropAspect(val label: String, val ratio: Float?) {
    FREE("Free", null),
    SQUARE("1:1", 1f),
    FOUR_THREE("4:3", 4f / 3f),
    SIXTEEN_NINE("16:9", 16f / 9f),
    NINE_SIXTEEN("9:16", 9f / 16f)
}

private enum class EditorSaveState { IDLE, SAVING, SAVED }
private enum class CropCorner { NONE, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, LEFT, RIGHT, TOP, BOTTOM, MOVE_BOX }

private sealed class MarkupItem {
    data class Freehand(
        val points: List<Offset>,
        val color: Color,
        val strokeWidthDp: Float,
        val isHighlighter: Boolean = false
    ) : MarkupItem()

    data class Arrow(
        val start: Offset,
        val end: Offset,
        val color: Color,
        val strokeWidthDp: Float
    ) : MarkupItem()

    data class RectBox(
        val topLeft: Offset,
        val bottomRight: Offset,
        val color: Color,
        val strokeWidthDp: Float
    ) : MarkupItem()

    data class OvalBox(
        val topLeft: Offset,
        val bottomRight: Offset,
        val color: Color,
        val strokeWidthDp: Float
    ) : MarkupItem()

    data class TextCallout(
        val position: Offset,
        val text: String,
        val color: Color,
        val sizeSp: Float
    ) : MarkupItem()

    data class BlurBox(
        val topLeft: Offset,
        val bottomRight: Offset
    ) : MarkupItem()
}

private data class EditorUndoSnapshot(
    val cropLeft: Float,
    val cropTop: Float,
    val cropRight: Float,
    val cropBottom: Float,
    val rotationDegrees: Int,
    val markups: List<MarkupItem>,
    val piiEnabledMap: Map<Int, Boolean>
)

private val STUDIO_COLORS = listOf(
    Color(0xFFEF4444), // Red
    Color(0xFFF59E0B), // Amber
    Color(0xFFFACC15), // Yellow
    Color(0xFF10B981), // Emerald
    Color(0xFF3B82F6), // Blue
    Color(0xFF8B5CF6), // Violet
    Color(0xFFFFFFFF), // White
    Color(0xFF111827)  // Ink Black
)

class EditorActivity : ComponentActivity() {

    companion object {
        const val EXTRA_SCREENSHOT_ID = "extra_screenshot_id"
        const val EXTRA_START_MODE = "extra_start_mode"
        const val MODE_CROP_MARKUP = "crop_markup"
        const val MODE_SMART_REDACT = "smart_redact"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val screenshotId = intent.getLongExtra(EXTRA_SCREENSHOT_ID, -1L)
        val startMode = intent.getStringExtra(EXTRA_START_MODE) ?: MODE_CROP_MARKUP
        val app = application as ScreenshotApplication

        setContent {
            val settings by app.userPreferences.settings.collectAsState()
            AnyShotTheme(
                themeMode = settings.themeMode,
                liquidGlassEnabled = settings.liquidGlassEnabled
            ) {
                StudioEditorScreen(
                    screenshotId = screenshotId,
                    initialTab = if (startMode == MODE_SMART_REDACT) StudioDockTab.REDACT else StudioDockTab.CROP,
                    onClose = { finish() }
                )
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun StudioEditorScreen(
        screenshotId: Long,
        initialTab: StudioDockTab,
        onClose: () -> Unit
    ) {
        val app = application as ScreenshotApplication
        val scope = rememberCoroutineScope()
        val haptic = LocalHapticFeedback.current
        val semantic = AppTheme.semantic

        var screenshot by remember { mutableStateOf<ScreenshotEntity?>(null) }
        var baseBitmap by remember { mutableStateOf<Bitmap?>(null) }
        var liveRedactPreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }
        val ownedBitmaps = remember { mutableListOf<Bitmap>() }

        DisposableEffect(Unit) {
            onDispose {
                ownedBitmaps.forEach { bmp -> if (!bmp.isRecycled) bmp.recycle() }
                ownedBitmaps.clear()
                liveRedactPreviewBitmap?.let { if (!it.isRecycled) it.recycle() }
            }
        }

        var isLoading by remember { mutableStateOf(true) }
        var isScanningPii by remember { mutableStateOf(false) }
        var piiStatusText by remember { mutableStateOf<String?>(null) }
        var saveState by remember { mutableStateOf(EditorSaveState.IDLE) }

        var activeTab by remember { mutableStateOf(initialTab) }
        var drawSubTool by remember { mutableStateOf(DrawSubTool.PEN) }
        var shapeSubTool by remember { mutableStateOf(ShapeSubTool.ARROW) }
        var selectedColor by remember { mutableStateOf(STUDIO_COLORS[0]) }
        var strokeWidthDp by remember { mutableFloatStateOf(5f) }
        var textSizeSp by remember { mutableFloatStateOf(18f) }
        var redactionStyle by remember { mutableStateOf(RedactionStyle.PIXELATE) }

        var cropLeft by remember { mutableFloatStateOf(0f) }
        var cropTop by remember { mutableFloatStateOf(0f) }
        var cropRight by remember { mutableFloatStateOf(1f) }
        var cropBottom by remember { mutableFloatStateOf(1f) }
        var cropAspect by remember { mutableStateOf(CropAspect.FREE) }
        var rotationDegrees by remember { mutableIntStateOf(0) }

        var canvasZoom by remember { mutableFloatStateOf(1f) }
        var canvasPan by remember { mutableStateOf(Offset.Zero) }
        var viewportWidthPx by remember { mutableFloatStateOf(1f) }
        var viewportHeightPx by remember { mutableFloatStateOf(1f) }
        var isComparingOriginal by remember { mutableStateOf(false) }
        var showTextInputDialog by remember { mutableStateOf(false) }
        var pendingTextInput by remember { mutableStateOf("") }
        var pendingTextPosition by remember { mutableStateOf(Offset(0.5f, 0.5f)) }

        val markups = remember { mutableStateListOf<MarkupItem>() }
        var activeDraftItem by remember { mutableStateOf<MarkupItem?>(null) }
        val piiRegions = remember { mutableStateListOf<SensitiveRegion>() }
        val undoStack = remember { mutableStateListOf<EditorUndoSnapshot>() }
        val redoStack = remember { mutableStateListOf<EditorUndoSnapshot>() }

        fun rotatedSourceBitmap(): Bitmap? {
            val src = baseBitmap ?: return null
            if (rotationDegrees % 360 == 0) return src
            val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
            return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
        }

        fun captureSnapshot() = EditorUndoSnapshot(
            cropLeft = cropLeft,
            cropTop = cropTop,
            cropRight = cropRight,
            cropBottom = cropBottom,
            rotationDegrees = rotationDegrees,
            markups = markups.toList(),
            piiEnabledMap = piiRegions.associate { it.id to it.enabled }
        )

        fun applySnapshot(snapshot: EditorUndoSnapshot) {
            cropLeft = snapshot.cropLeft
            cropTop = snapshot.cropTop
            cropRight = snapshot.cropRight
            cropBottom = snapshot.cropBottom
            rotationDegrees = snapshot.rotationDegrees
            markups.clear()
            markups.addAll(snapshot.markups)
            for (i in piiRegions.indices) {
                val r = piiRegions[i]
                snapshot.piiEnabledMap[r.id]?.let { en -> piiRegions[i] = r.copy(enabled = en) }
            }
        }

        fun pushUndo() {
            if (undoStack.size >= 40) undoStack.removeAt(0)
            undoStack.add(captureSnapshot())
            redoStack.clear()
        }

        fun performUndo() {
            if (undoStack.isEmpty()) return
            redoStack.add(captureSnapshot())
            applySnapshot(undoStack.removeAt(undoStack.lastIndex))
        }

        fun performRedo() {
            if (redoStack.isEmpty()) return
            undoStack.add(captureSnapshot())
            applySnapshot(redoStack.removeAt(redoStack.lastIndex))
        }

        fun applyCropAspect(aspect: CropAspect) {
            cropAspect = aspect
            val targetRatio = aspect.ratio ?: return
            val src = baseBitmap ?: return
            val imgW = if (rotationDegrees % 180 == 0) src.width.toFloat() else src.height.toFloat()
            val imgH = if (rotationDegrees % 180 == 0) src.height.toFloat() else src.width.toFloat()
            val imgRatio = (imgW / imgH.coerceAtLeast(1f))
            pushUndo()
            if (targetRatio > imgRatio) {
                val hFrac = (imgRatio / targetRatio).coerceIn(0.15f, 1f)
                cropLeft = 0f
                cropRight = 1f
                cropTop = (1f - hFrac) * 0.5f
                cropBottom = 1f - cropTop
            } else {
                val wFrac = (targetRatio / imgRatio).coerceIn(0.15f, 1f)
                cropTop = 0f
                cropBottom = 1f
                cropLeft = (1f - wFrac) * 0.5f
                cropRight = 1f - cropLeft
            }
        }

        fun runSmartPiiScan(bmp: Bitmap) {
            scope.launch {
                isScanningPii = true
                piiStatusText = "Scanning…"
                val scan = OcrAndBarcodeEngine.scanBitmap(bmp)
                val found = PiiRedactionEngine.findSensitiveRegions(scan.textBoxes, bmp.width, bmp.height)
                piiRegions.clear()
                piiRegions.addAll(found)
                if (screenshot != null && scan.fullText.isNotBlank()) {
                    app.repository.updateOcrText(screenshot!!.id, scan.fullText)
                }
                piiStatusText = when {
                    scan.errorMessage != null -> scan.errorMessage
                    found.isEmpty() -> "No sensitive text found — drag to blur manually"
                    else -> "${found.size} sensitive item(s) masked"
                }
                isScanningPii = false
            }
        }

        // Load base bitmap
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
                if (bmp != null) ownedBitmaps.add(bmp)
                baseBitmap = bmp
                if (bmp != null && initialTab == StudioDockTab.REDACT) {
                    runSmartPiiScan(bmp)
                }
            }
            isLoading = false
        }

        // Live GPU/Rust pixelate or blackout preview bitmap whenever redaction boxes/rotation/style change
        val blurBoxCount = markups.count { it is MarkupItem.BlurBox }
        val enabledPiiKey = piiRegions.filter { it.enabled }.map { it.id }
        LaunchedEffect(baseBitmap, rotationDegrees, blurBoxCount, enabledPiiKey, redactionStyle) {
            val src = baseBitmap ?: return@LaunchedEffect
            val preview = withContext(Dispatchers.Default) {
                val rotated = if (rotationDegrees % 360 == 0) {
                    src
                } else {
                    val m = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
                    Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
                }
                val rects = buildList {
                    if (rotationDegrees % 360 == 0) {
                        piiRegions.filter { it.enabled }.forEach { add(it.bounds) }
                    }
                    markups.filterIsInstance<MarkupItem.BlurBox>().forEach { box ->
                        val l = (min(box.topLeft.x, box.bottomRight.x) * rotated.width).roundToInt()
                        val t = (min(box.topLeft.y, box.bottomRight.y) * rotated.height).roundToInt()
                        val r = (max(box.topLeft.x, box.bottomRight.x) * rotated.width).roundToInt()
                        val b = (max(box.topLeft.y, box.bottomRight.y) * rotated.height).roundToInt()
                        if (r - l > 4 && b - t > 4) add(Rect(l, t, r, b))
                    }
                }
                if (rects.isEmpty()) {
                    if (rotated !== src) rotated else null
                } else {
                    val redacted = PiiRedactionEngine.applyPermanentRedaction(rotated, rects, redactionStyle)
                    if (rotated !== src && rotated !== redacted) rotated.recycle()
                    redacted
                }
            }
            val old = liveRedactPreviewBitmap
            liveRedactPreviewBitmap = preview
            if (old != null && old !== baseBitmap && !old.isRecycled) old.recycle()
        }

        fun renderFinalBitmap(): Bitmap? {
            val src = rotatedSourceBitmap() ?: return null
            val allRedactionRects = buildList {
                if (rotationDegrees % 360 == 0) {
                    piiRegions.filter { it.enabled }.forEach { add(it.bounds) }
                }
                markups.filterIsInstance<MarkupItem.BlurBox>().forEach { box ->
                    val l = (min(box.topLeft.x, box.bottomRight.x) * src.width).roundToInt()
                    val t = (min(box.topLeft.y, box.bottomRight.y) * src.height).roundToInt()
                    val r = (max(box.topLeft.x, box.bottomRight.x) * src.width).roundToInt()
                    val b = (max(box.topLeft.y, box.bottomRight.y) * src.height).roundToInt()
                    if (r - l > 4 && b - t > 4) add(Rect(l, t, r, b))
                }
            }

            val redacted = if (allRedactionRects.isNotEmpty()) {
                PiiRedactionEngine.applyPermanentRedaction(src, allRedactionRects, redactionStyle)
            } else {
                src.copy(Bitmap.Config.ARGB_8888, true)
            }
            if (src !== baseBitmap && src !== redacted) src.recycle()

            val canvas = Canvas(redacted)
            val strokeScale = (redacted.width / 360f).coerceAtLeast(1f)

            for (item in markups) {
                when (item) {
                    is MarkupItem.Freehand -> {
                        if (item.points.size < 2) continue
                        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = if (item.isHighlighter) item.color.copy(alpha = 0.36f).toArgb() else item.color.toArgb()
                            strokeWidth = (if (item.isHighlighter) item.strokeWidthDp * 2.6f else item.strokeWidthDp) * strokeScale
                            style = Paint.Style.STROKE
                            strokeCap = Paint.Cap.ROUND
                            strokeJoin = Paint.Join.ROUND
                        }
                        val path = AndroidPath().apply {
                            moveTo(item.points.first().x * redacted.width, item.points.first().y * redacted.height)
                            for (i in 1 until item.points.size) {
                                lineTo(item.points[i].x * redacted.width, item.points[i].y * redacted.height)
                            }
                        }
                        canvas.drawPath(path, p)
                    }
                    is MarkupItem.Arrow -> {
                        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = item.color.toArgb()
                            strokeWidth = item.strokeWidthDp * strokeScale
                            style = Paint.Style.STROKE
                            strokeCap = Paint.Cap.ROUND
                        }
                        val sx = item.start.x * redacted.width
                        val sy = item.start.y * redacted.height
                        val ex = item.end.x * redacted.width
                        val ey = item.end.y * redacted.height
                        canvas.drawLine(sx, sy, ex, ey, p)
                        val angle = atan2((ey - sy).toDouble(), (ex - sx).toDouble())
                        val headLen = (item.strokeWidthDp * 3.6f) * strokeScale
                        canvas.drawLine(ex, ey, ex - (headLen * cos(angle - Math.PI / 6)).toFloat(), ey - (headLen * sin(angle - Math.PI / 6)).toFloat(), p)
                        canvas.drawLine(ex, ey, ex - (headLen * cos(angle + Math.PI / 6)).toFloat(), ey - (headLen * sin(angle + Math.PI / 6)).toFloat(), p)
                    }
                    is MarkupItem.RectBox -> {
                        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = item.color.toArgb()
                            strokeWidth = item.strokeWidthDp * strokeScale
                            style = Paint.Style.STROKE
                        }
                        val l = min(item.topLeft.x, item.bottomRight.x) * redacted.width
                        val t = min(item.topLeft.y, item.bottomRight.y) * redacted.height
                        val r = max(item.topLeft.x, item.bottomRight.x) * redacted.width
                        val b = max(item.topLeft.y, item.bottomRight.y) * redacted.height
                        canvas.drawRoundRect(RectF(l, t, r, b), 8f * strokeScale, 8f * strokeScale, p)
                    }
                    is MarkupItem.OvalBox -> {
                        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = item.color.toArgb()
                            strokeWidth = item.strokeWidthDp * strokeScale
                            style = Paint.Style.STROKE
                        }
                        val l = min(item.topLeft.x, item.bottomRight.x) * redacted.width
                        val t = min(item.topLeft.y, item.bottomRight.y) * redacted.height
                        val r = max(item.topLeft.x, item.bottomRight.x) * redacted.width
                        val b = max(item.topLeft.y, item.bottomRight.y) * redacted.height
                        canvas.drawOval(RectF(l, t, r, b), p)
                    }
                    is MarkupItem.TextCallout -> {
                        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = item.color.toArgb()
                            textSize = item.sizeSp * strokeScale
                            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                        }
                        val cx = item.position.x * redacted.width
                        val cy = item.position.y * redacted.height
                        val textW = textPaint.measureText(item.text)
                        val fm = textPaint.fontMetrics
                        val padH = 10f * strokeScale
                        val padV = 6f * strokeScale
                        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = if (item.color == Color(0xFF111827)) android.graphics.Color.argb(225, 255, 255, 255)
                                else android.graphics.Color.argb(210, 17, 24, 39)
                            style = Paint.Style.FILL
                        }
                        val rect = RectF(
                            cx - textW / 2f - padH,
                            cy + fm.top - padV,
                            cx + textW / 2f + padH,
                            cy + fm.bottom + padV
                        )
                        canvas.drawRoundRect(rect, 10f * strokeScale, 10f * strokeScale, bgPaint)
                        canvas.drawText(item.text, cx - textW / 2f, cy, textPaint)
                    }
                    is MarkupItem.BlurBox -> Unit
                }
            }

            // Map stationary viewport crop box back to zoomed/panned image coordinates
            val normPanX = canvasPan.x / viewportWidthPx.coerceAtLeast(1f)
            val normPanY = canvasPan.y / viewportHeightPx.coerceAtLeast(1f)
            val z = canvasZoom.coerceAtLeast(1f)
            fun vpToImgX(vx: Float): Float = ((vx - 0.5f - normPanX) / z + 0.5f).coerceIn(0f, 1f)
            fun vpToImgY(vy: Float): Float = ((vy - 0.5f - normPanY) / z + 0.5f).coerceIn(0f, 1f)

            val imgL = vpToImgX(cropLeft)
            val imgT = vpToImgY(cropTop)
            val imgR = vpToImgX(cropRight)
            val imgB = vpToImgY(cropBottom)

            val cLeft = (imgL * redacted.width).roundToInt().coerceIn(0, redacted.width - 2)
            val cTop = (imgT * redacted.height).roundToInt().coerceIn(0, redacted.height - 2)
            val cRight = (imgR * redacted.width).roundToInt().coerceIn(cLeft + 2, redacted.width)
            val cBottom = (imgB * redacted.height).roundToInt().coerceIn(cTop + 2, redacted.height)
            val cropped = Bitmap.createBitmap(redacted, cLeft, cTop, cRight - cLeft, cBottom - cTop)
            if (cropped !== redacted) redacted.recycle()
            return cropped
        }

        fun copyEditedToClipboard() {
            if (saveState != EditorSaveState.IDLE) return
            scope.launch {
                val rendered = withContext(Dispatchers.IO) { renderFinalBitmap() }
                if (rendered == null) {
                    Toast.makeText(this@EditorActivity, "Unable to copy edited image", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                val uri = withContext(Dispatchers.IO) {
                    runCatching {
                        val outDir = File(cacheDir, "sanitized_share").apply { if (!exists()) mkdirs() }
                        val tmp = File(outDir, "AnyShot_Copy_${System.currentTimeMillis()}.png")
                        FileOutputStream(tmp).use { fos -> rendered.compress(Bitmap.CompressFormat.PNG, 100, fos) }
                        FileProvider.getUriForFile(this@EditorActivity, "${packageName}.fileprovider", tmp)
                    }.getOrNull()
                }
                rendered.recycle()
                if (uri != null) {
                    runCatching {
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newUri(contentResolver, "AnyShot Edited", uri))
                    }
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    Toast.makeText(this@EditorActivity, "Copied edited image to clipboard", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this@EditorActivity, "Unable to copy edited image", Toast.LENGTH_SHORT).show()
                }
            }
        }

        fun saveAndFinish(shareAfter: Boolean, replaceTarget: Boolean = true) {
            if (saveState != EditorSaveState.IDLE) return
            scope.launch {
                if (!shareAfter) saveState = EditorSaveState.SAVING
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

                            if (replaceTarget && src != null) {
                                val isAppOwned = src.isPrivateVault ||
                                    src.filePath.startsWith(filesDir.absolutePath) ||
                                    src.filePath.startsWith(cacheDir.absolutePath)

                                val directOverwritten = runCatching {
                                    if (isAppOwned && src.filePath.isNotBlank()) {
                                        FileOutputStream(File(src.filePath), false).use { out ->
                                            tmp.inputStream().use { input -> input.copyTo(out) }
                                        }
                                        true
                                    } else if (src.uriString.isNotBlank()) {
                                        contentResolver.openOutputStream(Uri.parse(src.uriString), "wt")?.use { out ->
                                            tmp.inputStream().use { input -> input.copyTo(out) }
                                            true
                                        } ?: false
                                    } else false
                                }.getOrDefault(false)

                                if (directOverwritten) {
                                    app.repository.updateFileLocation(src.id, src.filePath, src.uriString, fileSize)
                                    ThumbnailCache.evictWithCoil(this@EditorActivity, src.uriString, src.filePath)
                                    return@withContext true
                                }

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
                                    if (delOutcome is DeletionOutcome.Completed) {
                                        app.repository.markDeleted(src.id)
                                        ThumbnailCache.evictWithCoil(this@EditorActivity, src.uriString, src.filePath)
                                    } else {
                                        fallbackToast = "Saved as copy — system blocked overwriting original"
                                    }
                                    return@withContext true
                                }
                                return@withContext false
                            }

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
                            } else false
                        } finally {
                            tmp.delete()
                        }
                    }
                    rendered.recycle()
                    if (savedOk) {
                        fallbackToast?.let { Toast.makeText(this@EditorActivity, it, Toast.LENGTH_LONG).show() }
                        saveState = EditorSaveState.SAVED
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        delay(500L)
                        onClose()
                    } else {
                        saveState = EditorSaveState.IDLE
                        Toast.makeText(this@EditorActivity, "Could not save screenshot", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            topBar = {
                // Minimal 3-zone Top Bar: Close | Undo / Redo / Compare | Save [Copy/Replace] + Share
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onClose, modifier = Modifier.testTag("editor_close_btn")) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close")
                        }
                    },
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            IconButton(
                                onClick = { performUndo() },
                                enabled = undoStack.isNotEmpty() && saveState == EditorSaveState.IDLE,
                                modifier = Modifier.testTag("editor_undo_btn")
                            ) {
                                Icon(painterResource(R.drawable.ic_hud_undo), contentDescription = "Undo")
                            }
                            IconButton(
                                onClick = { performRedo() },
                                enabled = redoStack.isNotEmpty() && saveState == EditorSaveState.IDLE,
                                modifier = Modifier.testTag("editor_redo_btn")
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_hud_undo),
                                    contentDescription = "Redo",
                                    modifier = Modifier.graphicsLayer(scaleX = -1f)
                                )
                            }
                        }
                    },
                    actions = {
                        // Copy edited image to clipboard without saving
                        IconButton(
                            onClick = { copyEditedToClipboard() },
                            enabled = baseBitmap != null && saveState == EditorSaveState.IDLE,
                            modifier = Modifier.testTag("editor_copy_btn")
                        ) {
                            Icon(painterResource(R.drawable.ic_hud_copy), contentDescription = "Copy edited image")
                        }

                        // Save icon = Replace & Save Original
                        IconButton(
                            onClick = { saveAndFinish(shareAfter = false, replaceTarget = true) },
                            enabled = baseBitmap != null && saveState == EditorSaveState.IDLE,
                            modifier = Modifier.testTag("editor_save_btn")
                        ) {
                            AnimatedContent(
                                targetState = saveState,
                                transitionSpec = {
                                    (fadeIn() + scaleIn(initialScale = 0.6f, animationSpec = spring(0.75f, 520f))) togetherWith
                                        (fadeOut() + scaleOut(targetScale = 0.7f))
                                },
                                label = "editor_save_anim"
                            ) { state ->
                                when (state) {
                                    EditorSaveState.IDLE -> Icon(painterResource(R.drawable.ic_ui_save), contentDescription = "Save & replace original")
                                    EditorSaveState.SAVING -> CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    EditorSaveState.SAVED -> Icon(Icons.Rounded.Check, contentDescription = "Saved", tint = semantic.mint)
                                }
                            }
                        }

                        // Save as Copy icon
                        IconButton(
                            onClick = { saveAndFinish(shareAfter = false, replaceTarget = false) },
                            enabled = baseBitmap != null && saveState == EditorSaveState.IDLE,
                            modifier = Modifier.testTag("editor_save_copy_btn")
                        ) {
                            Icon(painterResource(R.drawable.ic_ui_layers), contentDescription = "Save as copy")
                        }

                        IconButton(
                            onClick = { saveAndFinish(shareAfter = true, replaceTarget = false) },
                            enabled = baseBitmap != null && saveState == EditorSaveState.IDLE,
                            modifier = Modifier.testTag("editor_share_btn")
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = "Share")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                // Interactive Elevated Canvas Stage with 2-finger pinch-zoom + 1dp hairline frame
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val displayBmp = if (isComparingOriginal) baseBitmap else (liveRedactPreviewBitmap ?: baseBitmap)
                    when {
                        isLoading -> CircularProgressIndicator()
                        displayBmp == null -> Text("Screenshot unavailable", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else -> {
                            val imgAspect = displayBmp.width.toFloat() / displayBmp.height.coerceAtLeast(1).toFloat()
                            BoxWithConstraints(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                val handlePad = 14.dp
                                val maxW = (maxWidth - handlePad * 2).coerceAtLeast(80.dp)
                                val maxH = (maxHeight - handlePad * 2).coerceAtLeast(80.dp)
                                val boxAspect = maxW.value / maxH.value.coerceAtLeast(1f)
                                val canvasW = if (imgAspect > boxAspect) maxW else maxH * imgAspect
                                val canvasH = if (imgAspect > boxAspect) maxW / imgAspect else maxH
                                val density = LocalDensity.current
                                val cwPx = with(density) { canvasW.toPx() }
                                val chPx = with(density) { canvasH.toPx() }
                                val padPx = with(density) { handlePad.toPx() }
                                val frameShape = RoundedCornerShape(12.dp)

                                SideEffect {
                                    viewportWidthPx = cwPx
                                    viewportHeightPx = chPx
                                }
                                var activeCropCorner by remember { mutableStateOf(CropCorner.NONE) }
                                var moveStartTouch by remember { mutableStateOf(Offset.Zero) }
                                var moveStartCropRect by remember { mutableStateOf(floatArrayOf(0f, 0f, 1f, 1f)) }

                                Box(
                                    modifier = Modifier
                                        .size(canvasW + handlePad * 2, canvasH + handlePad * 2)
                                        // 2-finger pinch-to-zoom & pan
                                        .pointerInput(Unit) {
                                            awaitEachGesture {
                                                awaitFirstDown(requireUnconsumed = false)
                                                do {
                                                    val event = awaitPointerEvent()
                                                    if (event.changes.count { it.pressed } >= 2) {
                                                        val zoom = event.calculateZoom()
                                                        val pan = event.calculatePan()
                                                        val nextZoom = (canvasZoom * zoom).coerceIn(1f, 4f)
                                                        canvasZoom = nextZoom
                                                        val maxPanX = ((nextZoom - 1f) * cwPx * 0.5f).coerceAtLeast(0f)
                                                        val maxPanY = ((nextZoom - 1f) * chPx * 0.5f).coerceAtLeast(0f)
                                                        canvasPan = if (nextZoom <= 1.02f) {
                                                            Offset.Zero
                                                        } else {
                                                            Offset(
                                                                (canvasPan.x + pan.x).coerceIn(-maxPanX, maxPanX),
                                                                (canvasPan.y + pan.y).coerceIn(-maxPanY, maxPanY)
                                                            )
                                                        }
                                                        event.changes.forEach { it.consume() }
                                                    }
                                                } while (event.changes.any { it.pressed })
                                            }
                                        }
                                        // Tap for Text/PII + Press-and-Hold on image to Compare Original
                                        .pointerInput(activeTab, piiRegions.size) {
                                            detectTapGestures(
                                                onLongPress = {
                                                    if (activeCropCorner == CropCorner.NONE && activeDraftItem == null) {
                                                        isComparingOriginal = true
                                                    }
                                                },
                                                onPress = {
                                                    tryAwaitRelease()
                                                    isComparingOriginal = false
                                                },
                                                onTap = { tapOffset ->
                                                    val nx = (tapOffset.x / cwPx).coerceIn(0.05f, 0.95f)
                                                    val ny = (tapOffset.y / chPx).coerceIn(0.05f, 0.95f)
                                                    if (activeTab == StudioDockTab.TEXT) {
                                                        pendingTextPosition = Offset(nx, ny)
                                                        pendingTextInput = ""
                                                        showTextInputDialog = true
                                                    } else if (activeTab == StudioDockTab.REDACT && rotationDegrees % 360 == 0) {
                                                        val src = baseBitmap ?: return@detectTapGestures
                                                        val px = nx * src.width
                                                        val py = ny * src.height
                                                        val hitIdx = piiRegions.indexOfFirst {
                                                            px >= it.bounds.left && px <= it.bounds.right &&
                                                                py >= it.bounds.top && py <= it.bounds.bottom
                                                        }
                                                        if (hitIdx >= 0) {
                                                            pushUndo()
                                                            val cur = piiRegions[hitIdx]
                                                            piiRegions[hitIdx] = cur.copy(enabled = !cur.enabled)
                                                        }
                                                    }
                                                }
                                            )
                                        }
                                        // Single-finger drag for Crop / Draw / Shapes / Redact
                                        .pointerInput(activeTab, drawSubTool, shapeSubTool, selectedColor, strokeWidthDp) {
                                            detectDragGestures(
                                                onDragStart = { start ->
                                                    val localX = start.x - padPx
                                                    val localY = start.y - padPx
                                                    val nx = (localX / cwPx).coerceIn(0f, 1f)
                                                    val ny = (localY / chPx).coerceIn(0f, 1f)
                                                    when (activeTab) {
                                                        StudioDockTab.CROP -> {
                                                            val clPx = cropLeft * cwPx
                                                            val ctPx = cropTop * chPx
                                                            val crPx = cropRight * cwPx
                                                            val cbPx = cropBottom * chPx
                                                            val boxWPx = (crPx - clPx).coerceAtLeast(1f)
                                                            val boxHPx = (cbPx - ctPx).coerceAtLeast(1f)
                                                            val cornerHitPx = min(with(density) { 24.dp.toPx() }, min(boxWPx, boxHPx) * 0.28f)
                                                            val edgeHitPx = min(with(density) { 16.dp.toPx() }, min(boxWPx, boxHPx) * 0.20f)

                                                            val dTL = hypot((localX - clPx).toDouble(), (localY - ctPx).toDouble())
                                                            val dTR = hypot((localX - crPx).toDouble(), (localY - ctPx).toDouble())
                                                            val dBL = hypot((localX - clPx).toDouble(), (localY - cbPx).toDouble())
                                                            val dBR = hypot((localX - crPx).toDouble(), (localY - cbPx).toDouble())
                                                            val minCorner = minOf(dTL, dTR, dBL, dBR)

                                                            val onL = kotlin.math.abs(localX - clPx) <= edgeHitPx && localY in (ctPx - edgeHitPx)..(cbPx + edgeHitPx)
                                                            val onR = kotlin.math.abs(localX - crPx) <= edgeHitPx && localY in (ctPx - edgeHitPx)..(cbPx + edgeHitPx)
                                                            val onT = kotlin.math.abs(localY - ctPx) <= edgeHitPx && localX in (clPx - edgeHitPx)..(crPx + edgeHitPx)
                                                            val onB = kotlin.math.abs(localY - cbPx) <= edgeHitPx && localX in (clPx - edgeHitPx)..(crPx + edgeHitPx)

                                                            activeCropCorner = when {
                                                                minCorner <= cornerHitPx -> {
                                                                    pushUndo()
                                                                    when (minCorner) {
                                                                        dTL -> CropCorner.TOP_LEFT
                                                                        dTR -> CropCorner.TOP_RIGHT
                                                                        dBL -> CropCorner.BOTTOM_LEFT
                                                                        else -> CropCorner.BOTTOM_RIGHT
                                                                    }
                                                                }
                                                                onL -> { pushUndo(); CropCorner.LEFT }
                                                                onR -> { pushUndo(); CropCorner.RIGHT }
                                                                onT -> { pushUndo(); CropCorner.TOP }
                                                                onB -> { pushUndo(); CropCorner.BOTTOM }
                                                                localX in clPx..crPx && localY in ctPx..cbPx -> {
                                                                    pushUndo()
                                                                    moveStartTouch = Offset(nx, ny)
                                                                    moveStartCropRect = floatArrayOf(cropLeft, cropTop, cropRight, cropBottom)
                                                                    CropCorner.MOVE_BOX
                                                                }
                                                                else -> CropCorner.NONE
                                                            }
                                                        }
                                                        StudioDockTab.DRAW -> {
                                                            activeDraftItem = MarkupItem.Freehand(
                                                                points = listOf(Offset(nx, ny)),
                                                                color = selectedColor,
                                                                strokeWidthDp = strokeWidthDp,
                                                                isHighlighter = drawSubTool == DrawSubTool.HIGHLIGHT
                                                            )
                                                        }
                                                        StudioDockTab.SHAPES -> {
                                                            val pt = Offset(nx, ny)
                                                            activeDraftItem = when (shapeSubTool) {
                                                                ShapeSubTool.ARROW -> MarkupItem.Arrow(pt, pt, selectedColor, strokeWidthDp)
                                                                ShapeSubTool.RECT -> MarkupItem.RectBox(pt, pt, selectedColor, strokeWidthDp)
                                                                ShapeSubTool.CIRCLE -> MarkupItem.OvalBox(pt, pt, selectedColor, strokeWidthDp)
                                                            }
                                                        }
                                                        StudioDockTab.REDACT -> {
                                                            val pt = Offset(nx, ny)
                                                            activeDraftItem = MarkupItem.BlurBox(pt, pt)
                                                        }
                                                        StudioDockTab.TEXT -> Unit
                                                    }
                                                },
                                                onDrag = { change, _ ->
                                                    change.consume()
                                                    val nx = ((change.position.x - padPx) / cwPx).coerceIn(0f, 1f)
                                                    val ny = ((change.position.y - padPx) / chPx).coerceIn(0f, 1f)
                                                    when (activeTab) {
                                                        StudioDockTab.CROP -> {
                                                            when (activeCropCorner) {
                                                                CropCorner.TOP_LEFT -> {
                                                                    cropLeft = nx.coerceIn(0f, cropRight - 0.12f)
                                                                    cropTop = ny.coerceIn(0f, cropBottom - 0.12f)
                                                                }
                                                                CropCorner.TOP_RIGHT -> {
                                                                    cropRight = nx.coerceIn(cropLeft + 0.12f, 1f)
                                                                    cropTop = ny.coerceIn(0f, cropBottom - 0.12f)
                                                                }
                                                                CropCorner.BOTTOM_LEFT -> {
                                                                    cropLeft = nx.coerceIn(0f, cropRight - 0.12f)
                                                                    cropBottom = ny.coerceIn(cropTop + 0.12f, 1f)
                                                                }
                                                                CropCorner.BOTTOM_RIGHT -> {
                                                                    cropRight = nx.coerceIn(cropLeft + 0.12f, 1f)
                                                                    cropBottom = ny.coerceIn(cropTop + 0.12f, 1f)
                                                                }
                                                                CropCorner.LEFT -> cropLeft = nx.coerceIn(0f, cropRight - 0.12f)
                                                                CropCorner.RIGHT -> cropRight = nx.coerceIn(cropLeft + 0.12f, 1f)
                                                                CropCorner.TOP -> cropTop = ny.coerceIn(0f, cropBottom - 0.12f)
                                                                CropCorner.BOTTOM -> cropBottom = ny.coerceIn(cropTop + 0.12f, 1f)
                                                                CropCorner.MOVE_BOX -> {
                                                                    val dx = nx - moveStartTouch.x
                                                                    val dy = ny - moveStartTouch.y
                                                                    val boxW = moveStartCropRect[2] - moveStartCropRect[0]
                                                                    val boxH = moveStartCropRect[3] - moveStartCropRect[1]
                                                                    val newL = (moveStartCropRect[0] + dx).coerceIn(0f, 1f - boxW)
                                                                    val newT = (moveStartCropRect[1] + dy).coerceIn(0f, 1f - boxH)
                                                                    cropLeft = newL
                                                                    cropTop = newT
                                                                    cropRight = newL + boxW
                                                                    cropBottom = newT + boxH
                                                                }
                                                                CropCorner.NONE -> Unit
                                                            }
                                                        }
                                                        else -> {
                                                            val cur = activeDraftItem
                                                            activeDraftItem = when (cur) {
                                                                is MarkupItem.Freehand -> cur.copy(points = cur.points + Offset(nx, ny))
                                                                is MarkupItem.Arrow -> cur.copy(end = Offset(nx, ny))
                                                                is MarkupItem.RectBox -> cur.copy(bottomRight = Offset(nx, ny))
                                                                is MarkupItem.OvalBox -> cur.copy(bottomRight = Offset(nx, ny))
                                                                is MarkupItem.BlurBox -> cur.copy(bottomRight = Offset(nx, ny))
                                                                else -> cur
                                                            }
                                                        }
                                                    }
                                                },
                                                onDragEnd = {
                                                    activeCropCorner = CropCorner.NONE
                                                    activeDraftItem?.let { item ->
                                                        pushUndo()
                                                        markups.add(item)
                                                    }
                                                    activeDraftItem = null
                                                },
                                                onDragCancel = {
                                                    activeCropCorner = CropCorner.NONE
                                                    activeDraftItem = null
                                                }
                                            )
                                        }
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .padding(handlePad)
                                            .fillMaxSize()
                                            .clip(frameShape)
                                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, frameShape)
                                            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                                    ) {
                                        Image(
                                            bitmap = displayBmp.asImageBitmap(),
                                            contentDescription = "Editing screenshot",
                                            contentScale = ContentScale.FillBounds,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .graphicsLayer {
                                                    scaleX = canvasZoom
                                                    scaleY = canvasZoom
                                                    translationX = canvasPan.x
                                                    translationY = canvasPan.y
                                                }
                                        )
                                        if (isComparingOriginal) {
                                            Surface(
                                                shape = CircleShape,
                                                color = Color.Black.copy(alpha = 0.72f),
                                                modifier = Modifier
                                                    .align(Alignment.TopCenter)
                                                    .padding(top = 10.dp)
                                            ) {
                                                Text(
                                                    text = "Original",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = Color.White,
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                                )
                                            }
                                        }
                                    }

                                    if (!isComparingOriginal) {
                                        val allItems = remember(markups.toList(), activeDraftItem) {
                                            if (activeDraftItem != null) markups + activeDraftItem!! else markups.toList()
                                        }
                                        val primaryTint = MaterialTheme.colorScheme.primary
                                        Canvas(modifier = Modifier.padding(handlePad).fillMaxSize()) {
                                            val w = size.width
                                            val h = size.height

                                            // Draw active markup items
                                            for (item in allItems) {
                                                when (item) {
                                                    is MarkupItem.Freehand -> {
                                                        if (item.points.size >= 2) {
                                                            val path = Path().apply {
                                                                moveTo(item.points.first().x * w, item.points.first().y * h)
                                                                for (i in 1 until item.points.size) {
                                                                    lineTo(item.points[i].x * w, item.points[i].y * h)
                                                                }
                                                            }
                                                            drawPath(
                                                                path = path,
                                                                color = if (item.isHighlighter) item.color.copy(alpha = 0.36f) else item.color,
                                                                style = Stroke(
                                                                    width = (if (item.isHighlighter) item.strokeWidthDp * 2.6f else item.strokeWidthDp).dp.toPx(),
                                                                    cap = StrokeCap.Round,
                                                                    join = StrokeJoin.Round
                                                                )
                                                            )
                                                        }
                                                    }
                                                    is MarkupItem.Arrow -> {
                                                        val sx = item.start.x * w
                                                        val sy = item.start.y * h
                                                        val ex = item.end.x * w
                                                        val ey = item.end.y * h
                                                        val sw = item.strokeWidthDp.dp.toPx()
                                                        drawLine(item.color, Offset(sx, sy), Offset(ex, ey), strokeWidth = sw, cap = StrokeCap.Round)
                                                        val angle = atan2((ey - sy).toDouble(), (ex - sx).toDouble())
                                                        val head = sw * 3.5f
                                                        drawLine(item.color, Offset(ex, ey), Offset(ex - (head * cos(angle - Math.PI / 6)).toFloat(), ey - (head * sin(angle - Math.PI / 6)).toFloat()), strokeWidth = sw, cap = StrokeCap.Round)
                                                        drawLine(item.color, Offset(ex, ey), Offset(ex - (head * cos(angle + Math.PI / 6)).toFloat(), ey - (head * sin(angle + Math.PI / 6)).toFloat()), strokeWidth = sw, cap = StrokeCap.Round)
                                                    }
                                                    is MarkupItem.RectBox -> {
                                                        val l = min(item.topLeft.x, item.bottomRight.x) * w
                                                        val t = min(item.topLeft.y, item.bottomRight.y) * h
                                                        val r = max(item.topLeft.x, item.bottomRight.x) * w
                                                        val b = max(item.topLeft.y, item.bottomRight.y) * h
                                                        drawRoundRect(
                                                            color = item.color,
                                                            topLeft = Offset(l, t),
                                                            size = Size(r - l, b - t),
                                                            cornerRadius = CornerRadius(6.dp.toPx()),
                                                            style = Stroke(width = item.strokeWidthDp.dp.toPx())
                                                        )
                                                    }
                                                    is MarkupItem.OvalBox -> {
                                                        val l = min(item.topLeft.x, item.bottomRight.x) * w
                                                        val t = min(item.topLeft.y, item.bottomRight.y) * h
                                                        val r = max(item.topLeft.x, item.bottomRight.x) * w
                                                        val b = max(item.topLeft.y, item.bottomRight.y) * h
                                                        drawOval(
                                                            color = item.color,
                                                            topLeft = Offset(l, t),
                                                            size = Size(r - l, b - t),
                                                            style = Stroke(width = item.strokeWidthDp.dp.toPx())
                                                        )
                                                    }
                                                    is MarkupItem.BlurBox -> {
                                                        if (item === activeDraftItem) {
                                                            val l = min(item.topLeft.x, item.bottomRight.x) * w
                                                            val t = min(item.topLeft.y, item.bottomRight.y) * h
                                                            val r = max(item.topLeft.x, item.bottomRight.x) * w
                                                            val b = max(item.topLeft.y, item.bottomRight.y) * h
                                                            drawRect(
                                                                color = Color.Black.copy(alpha = 0.45f),
                                                                topLeft = Offset(l, t),
                                                                size = Size(r - l, b - t)
                                                            )
                                                            drawRect(
                                                                color = primaryTint,
                                                                topLeft = Offset(l, t),
                                                                size = Size(r - l, b - t),
                                                                style = Stroke(width = 1.5.dp.toPx())
                                                            )
                                                        }
                                                    }
                                                    is MarkupItem.TextCallout -> Unit
                                                }
                                            }

                                            // Crop overlay handles when on Crop tab or cropped
                                            if (activeTab == StudioDockTab.CROP || cropLeft > 0f || cropTop > 0f || cropRight < 1f || cropBottom < 1f) {
                                                val cl = cropLeft * w
                                                val ct = cropTop * h
                                                val cr = cropRight * w
                                                val cb = cropBottom * h
                                                val scrim = Color.Black.copy(alpha = 0.48f)
                                                drawRect(scrim, Offset.Zero, Size(w, ct))
                                                drawRect(scrim, Offset(0f, cb), Size(w, h - cb))
                                                drawRect(scrim, Offset(0f, ct), Size(cl, cb - ct))
                                                drawRect(scrim, Offset(cr, ct), Size(w - cr, cb - ct))
                                                drawRect(
                                                    color = Color.White,
                                                    topLeft = Offset(cl, ct),
                                                    size = Size(cr - cl, cb - ct),
                                                    style = Stroke(width = 2.dp.toPx())
                                                )
                                                // Rule-of-thirds guide lines
                                                val thirdW = (cr - cl) / 3f
                                                val thirdH = (cb - ct) / 3f
                                                val gridColor = Color.White.copy(alpha = 0.32f)
                                                val gridStroke = 1.dp.toPx()
                                                drawLine(gridColor, Offset(cl + thirdW, ct), Offset(cl + thirdW, cb), strokeWidth = gridStroke)
                                                drawLine(gridColor, Offset(cl + thirdW * 2f, ct), Offset(cl + thirdW * 2f, cb), strokeWidth = gridStroke)
                                                drawLine(gridColor, Offset(cl, ct + thirdH), Offset(cr, ct + thirdH), strokeWidth = gridStroke)
                                                drawLine(gridColor, Offset(cl, ct + thirdH * 2f), Offset(cr, ct + thirdH * 2f), strokeWidth = gridStroke)

                                                // Adaptive L-bracket corner handles (never collide on small boxes!)
                                                val boxW = (cr - cl).coerceAtLeast(1f)
                                                val boxH = (cb - ct).coerceAtLeast(1f)
                                                val arm = min(20.dp.toPx(), min(boxW, boxH) * 0.24f)
                                                val thick = 3.5.dp.toPx()
                                                drawLine(Color.White, Offset(cl, ct), Offset(cl + arm, ct), strokeWidth = thick, cap = StrokeCap.Round)
                                                drawLine(Color.White, Offset(cl, ct), Offset(cl, ct + arm), strokeWidth = thick, cap = StrokeCap.Round)
                                                drawLine(Color.White, Offset(cr, ct), Offset(cr - arm, ct), strokeWidth = thick, cap = StrokeCap.Round)
                                                drawLine(Color.White, Offset(cr, ct), Offset(cr, ct + arm), strokeWidth = thick, cap = StrokeCap.Round)
                                                drawLine(Color.White, Offset(cl, cb), Offset(cl + arm, cb), strokeWidth = thick, cap = StrokeCap.Round)
                                                drawLine(Color.White, Offset(cl, cb), Offset(cl, cb - arm), strokeWidth = thick, cap = StrokeCap.Round)
                                                drawLine(Color.White, Offset(cr, cb), Offset(cr - arm, cb), strokeWidth = thick, cap = StrokeCap.Round)
                                                drawLine(Color.White, Offset(cr, cb), Offset(cr, cb - arm), strokeWidth = thick, cap = StrokeCap.Round)

                                                // Mid-edge grab bars only when edge has room so they never overlap corners
                                                val midX = (cl + cr) * 0.5f
                                                val midY = (ct + cb) * 0.5f
                                                val minEdgeForBar = 72.dp.toPx()
                                                if (boxW > minEdgeForBar) {
                                                    val barHalf = min(12.dp.toPx(), boxW * 0.12f)
                                                    drawLine(Color.White, Offset(midX - barHalf, ct), Offset(midX + barHalf, ct), strokeWidth = thick, cap = StrokeCap.Round)
                                                    drawLine(Color.White, Offset(midX - barHalf, cb), Offset(midX + barHalf, cb), strokeWidth = thick, cap = StrokeCap.Round)
                                                }
                                                if (boxH > minEdgeForBar) {
                                                    val barHalf = min(12.dp.toPx(), boxH * 0.12f)
                                                    drawLine(Color.White, Offset(cl, midY - barHalf), Offset(cl, midY + barHalf), strokeWidth = thick, cap = StrokeCap.Round)
                                                    drawLine(Color.White, Offset(cr, midY - barHalf), Offset(cr, midY + barHalf), strokeWidth = thick, cap = StrokeCap.Round)
                                                }
                                            }
                                        }

                                        // Render TextCallouts cleanly as Compose badges on canvas
                                        markups.filterIsInstance<MarkupItem.TextCallout>().forEach { tc ->
                                            val bg = if (tc.color == Color(0xFF111827)) Color.White.copy(alpha = 0.9f)
                                                else Color(0xD2111827)
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .graphicsLayer {
                                                        translationX = (tc.position.x - 0.5f) * cwPx
                                                        translationY = (tc.position.y - 0.5f) * chPx
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Surface(
                                                    shape = RoundedCornerShape(8.dp),
                                                    color = bg
                                                ) {
                                                    Text(
                                                        text = tc.text,
                                                        color = tc.color,
                                                        fontSize = tc.sizeSp.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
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

                // 2-Tier Studio Dock: Tier 1 = Contextual Tool Tray, Tier 2 = Calm 5-Tool Icon Rail
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Tier 1: Contextual Tray
                        when (activeTab) {
                            StudioDockTab.CROP -> {
                                LazyRow(
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    items(CropAspect.entries) { aspect ->
                                        StudioPillButton(
                                            label = aspect.label,
                                            selected = cropAspect == aspect,
                                            onClick = { applyCropAspect(aspect) }
                                        )
                                    }
                                    item {
                                        StudioPillButton(
                                            label = "Rotate 90°",
                                            selected = false,
                                            onClick = {
                                                pushUndo()
                                                rotationDegrees = (rotationDegrees + 90) % 360
                                            }
                                        )
                                    }
                                    item {
                                        StudioPillButton(
                                            label = "Reset",
                                            selected = false,
                                            onClick = {
                                                pushUndo()
                                                cropLeft = 0f; cropTop = 0f; cropRight = 1f; cropBottom = 1f
                                                cropAspect = CropAspect.FREE
                                                rotationDegrees = 0
                                                canvasZoom = 1f; canvasPan = Offset.Zero
                                            }
                                        )
                                    }
                                }
                            }

                            StudioDockTab.DRAW -> {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        DrawSubTool.entries.forEach { sub ->
                                            StudioPillButton(
                                                label = sub.label,
                                                selected = drawSubTool == sub,
                                                onClick = { drawSubTool = sub }
                                            )
                                        }
                                        Slider(
                                            value = strokeWidthDp,
                                            onValueChange = { strokeWidthDp = it },
                                            valueRange = 2f..18f,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    ColorSwatchRow(selectedColor = selectedColor, onSelect = { selectedColor = it })
                                }
                            }

                            StudioDockTab.SHAPES -> {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        ShapeSubTool.entries.forEach { sub ->
                                            StudioPillButton(
                                                label = sub.label,
                                                selected = shapeSubTool == sub,
                                                onClick = { shapeSubTool = sub }
                                            )
                                        }
                                        Slider(
                                            value = strokeWidthDp,
                                            onValueChange = { strokeWidthDp = it },
                                            valueRange = 2f..14f,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    ColorSwatchRow(selectedColor = selectedColor, onSelect = { selectedColor = it })
                                }
                            }

                            StudioDockTab.TEXT -> {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        StudioPillButton(
                                            label = "+ Add text",
                                            selected = true,
                                            onClick = {
                                                pendingTextPosition = Offset(0.5f, 0.5f)
                                                pendingTextInput = ""
                                                showTextInputDialog = true
                                            }
                                        )
                                        Slider(
                                            value = textSizeSp,
                                            onValueChange = { textSizeSp = it },
                                            valueRange = 12f..32f,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    ColorSwatchRow(selectedColor = selectedColor, onSelect = { selectedColor = it })
                                }
                            }

                            StudioDockTab.REDACT -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    StudioPillButton(
                                        label = "Pixelate",
                                        selected = redactionStyle == RedactionStyle.PIXELATE,
                                        onClick = { redactionStyle = RedactionStyle.PIXELATE }
                                    )
                                    StudioPillButton(
                                        label = "Blackout",
                                        selected = redactionStyle == RedactionStyle.BLACKOUT,
                                        onClick = { redactionStyle = RedactionStyle.BLACKOUT }
                                    )
                                    Spacer(modifier = Modifier.weight(1f))
                                    StudioPillButton(
                                        label = if (isScanningPii) "Scanning…" else "Scan PII",
                                        selected = false,
                                        onClick = { baseBitmap?.let { runSmartPiiScan(it) } }
                                    )
                                }
                            }
                        }

                        // Tier 2: Calm 5-Tool Bottom Icon Rail
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                StudioDockTab.entries.forEach { tab ->
                                    val selected = activeTab == tab
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(
                                                if (selected) MaterialTheme.colorScheme.primaryContainer
                                                else Color.Transparent
                                            )
                                            .clickable { activeTab = tab }
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Icon(
                                            painter = painterResource(tab.iconRes),
                                            contentDescription = tab.label,
                                            tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = tab.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                                else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showTextInputDialog) {
            AlertDialog(
                onDismissRequest = { showTextInputDialog = false },
                title = { Text("Add text callout") },
                text = {
                    OutlinedTextField(
                        value = pendingTextInput,
                        onValueChange = { pendingTextInput = it },
                        placeholder = { Text("Type annotation…") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            if (pendingTextInput.isNotBlank()) {
                                pushUndo()
                                markups.add(
                                    MarkupItem.TextCallout(
                                        position = pendingTextPosition,
                                        text = pendingTextInput.trim(),
                                        color = selectedColor,
                                        sizeSp = textSizeSp
                                    )
                                )
                            }
                            showTextInputDialog = false
                        },
                        shape = CircleShape
                    ) {
                        Text("Add")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showTextInputDialog = false }) {
                        Text("Cancel")
                    }
                }
            )
        }
    }
}

@Composable
private fun StudioPillButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceContainerHigh,
        border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
        )
    }
}

@Composable
private fun ColorSwatchRow(
    selectedColor: Color,
    onSelect: (Color) -> Unit
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items(STUDIO_COLORS) { color ->
            val selected = color == selectedColor
            Box(
                modifier = Modifier
                    .size(if (selected) 30.dp else 26.dp)
                    .clip(CircleShape)
                    .background(color)
                    .border(
                        width = if (selected) 2.5.dp else 1.dp,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        shape = CircleShape
                    )
                    .clickable { onSelect(color) }
            )
        }
    }
}
