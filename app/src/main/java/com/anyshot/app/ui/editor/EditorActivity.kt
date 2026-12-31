package com.anyshot.app.ui.editor

import com.anyshot.app.ui.theme.LocalLiquidGlassEnabled
import com.anyshot.app.ui.components.glassFinish
import com.anyshot.app.ui.components.glassLens
import com.anyshot.app.ui.components.LiquidGlassBackdropState
import com.anyshot.app.ui.components.LocalLiquidGlassBackdrop
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.zIndex
import android.app.Activity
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
import android.os.PowerManager
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.calculateCentroid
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
import com.anyshot.app.data.PendingMediaOperation
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.data.ThumbnailCache
import com.anyshot.app.service.OcrAndBarcodeEngine
import com.anyshot.app.service.PiiRedactionEngine
import com.anyshot.app.service.RedactionStyle
import com.anyshot.app.service.ScreenshotActions
import com.anyshot.app.service.SensitiveRegion
import com.anyshot.app.service.ZeroBatteryEngine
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

private data class EditorRenderSnapshot(
    val baseBitmap: Bitmap,
    val rotationDegrees: Int,
    val redactionStyle: RedactionStyle,
    val enabledPiiRects: List<Rect>,
    val markups: List<MarkupItem>,
    val cropLeft: Float,
    val cropTop: Float,
    val cropRight: Float,
    val cropBottom: Float,
    val canvasZoom: Float,
    val canvasPan: Offset,
    val viewportWidthPx: Float,
    val viewportHeightPx: Float
)

class EditorActivity : ComponentActivity() {

    companion object {
        const val EXTRA_SCREENSHOT_ID = "extra_screenshot_id"
        const val EXTRA_START_MODE = "extra_start_mode"
        const val EXTRA_STANDALONE_TASK = "extra_standalone_task"
        const val MODE_CROP_MARKUP = "crop_markup"
        const val MODE_SMART_REDACT = "smart_redact"
    }

    private var isStandaloneTask: Boolean = false
    private var awaitingSystemDialog: Boolean = false

    private fun finishEditorCleanly() {
        if (isFinishing || isDestroyed) return
        if (isTaskRoot || isStandaloneTask) {
            finishAndRemoveTask()
        } else {
            finish()
        }
    }

    override fun onStop() {
        super.onStop()
        if (isStandaloneTask && !awaitingSystemDialog && !isChangingConfigurations && !isFinishing) {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm == null || pm.isInteractive) {
                finishAndRemoveTask()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val screenshotId = intent.getLongExtra(EXTRA_SCREENSHOT_ID, -1L)
        val startMode = intent.getStringExtra(EXTRA_START_MODE) ?: MODE_CROP_MARKUP
        isStandaloneTask = intent.getBooleanExtra(EXTRA_STANDALONE_TASK, isTaskRoot)
        val app = application as ScreenshotApplication

        setContent {
            val settings by app.userPreferences.settings.collectAsState()
            AnyShotTheme(
                themeMode = settings.themeMode,
                liquidGlassEnabled = settings.liquidGlassEnabled
            ) {
                val layer = rememberGraphicsLayer()
                val backdrop = remember(layer) { LiquidGlassBackdropState(layer) }
                CompositionLocalProvider(LocalLiquidGlassBackdrop provides backdrop.takeIf { settings.liquidGlassEnabled }) {
                    StudioEditorScreen(
                        screenshotId = screenshotId,
                        initialTab = if (startMode == MODE_SMART_REDACT) StudioDockTab.REDACT else StudioDockTab.CROP,
                        onClose = { finishEditorCleanly() }
                    )
                }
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
        val vm: EditorViewModel = viewModel()
        val scope = rememberCoroutineScope()
        val haptic = LocalHapticFeedback.current
        val semantic = AppTheme.semantic

        var screenshot by vm::screenshot
        val glass = LocalLiquidGlassEnabled.current
        var baseBitmap by vm::baseBitmap
        var liveRedactPreviewBitmap by vm::liveRedactPreviewBitmap

        var isLoading by vm::isLoading
        var isScanningPii by vm::isScanningPii
        var piiStatusText by vm::piiStatusText
        var saveState by vm::saveState

        var activeTab by vm::activeTab
        var drawSubTool by vm::drawSubTool
        var shapeSubTool by vm::shapeSubTool
        var selectedColor by vm::selectedColor
        var strokeWidthDp by vm::strokeWidthDp
        var textSizeSp by vm::textSizeSp
        var redactionStyle by vm::redactionStyle

        var cropLeft by vm::cropLeft
        var cropTop by vm::cropTop
        var cropRight by vm::cropRight
        var cropBottom by vm::cropBottom
        var cropAspect by vm::cropAspect
        var rotationDegrees by vm::rotationDegrees

        var canvasZoom by vm::canvasZoom
        var canvasPan by vm::canvasPan
        var viewportWidthPx by remember { mutableFloatStateOf(1f) }
        var viewportHeightPx by remember { mutableFloatStateOf(1f) }
        var isComparingOriginal by remember { mutableStateOf(false) }
        var showTextInputDialog by remember { mutableStateOf(false) }
        var pendingTextInput by remember { mutableStateOf("") }
        var pendingTextPosition by remember { mutableStateOf(Offset(0.5f, 0.5f)) }

        val markups = vm.markups
        var activeDraftItem by remember { mutableStateOf<MarkupItem?>(null) }
        val piiRegions = vm.piiRegions
        val undoStack = vm.undoStack
        val redoStack = vm.redoStack

        DisposableEffect(screenshot?.isPrivateVault) {
            if (screenshot?.isPrivateVault == true) {
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            onDispose {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }

        SideEffect {
            vm.syncSavedScalars()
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

        // Load base bitmap once per screenshotId (preserved in EditorViewModel across rotations)
        LaunchedEffect(screenshotId) {
            if (vm.initializedForId == screenshotId && baseBitmap != null) {
                isLoading = false
                return@LaunchedEffect
            }
            vm.initializedForId = screenshotId
            activeTab = initialTab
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
            val enabledPiiRects = piiRegions.filter { it.enabled }.map { Rect(it.bounds) }
            val blurBoxes = markups.filterIsInstance<MarkupItem.BlurBox>().toList()
            val rot = rotationDegrees
            val style = redactionStyle
            val preview = withContext(Dispatchers.Default) {
                val piiApplied = if (enabledPiiRects.isNotEmpty()) {
                    PiiRedactionEngine.applyPermanentRedaction(src, enabledPiiRects, style)
                } else {
                    src
                }
                val rotated = if (rot % 360 == 0) {
                    piiApplied
                } else {
                    val m = Matrix().apply { postRotate(rot.toFloat()) }
                    val rBmp = Bitmap.createBitmap(piiApplied, 0, 0, piiApplied.width, piiApplied.height, m, true)
                    if (piiApplied !== src && piiApplied !== rBmp) piiApplied.recycle()
                    rBmp
                }
                val manualRects = buildList {
                    blurBoxes.forEach { box ->
                        val l = (min(box.topLeft.x, box.bottomRight.x) * rotated.width).roundToInt()
                        val t = (min(box.topLeft.y, box.bottomRight.y) * rotated.height).roundToInt()
                        val r = (max(box.topLeft.x, box.bottomRight.x) * rotated.width).roundToInt()
                        val b = (max(box.topLeft.y, box.bottomRight.y) * rotated.height).roundToInt()
                        if (r - l > 4 && b - t > 4) add(Rect(l, t, r, b))
                    }
                }
                if (manualRects.isEmpty()) {
                    if (rotated !== src) rotated else null
                } else {
                    val redacted = PiiRedactionEngine.applyPermanentRedaction(rotated, manualRects, style)
                    if (rotated !== src && rotated !== redacted) rotated.recycle()
                    redacted
                }
            }
            liveRedactPreviewBitmap = preview
        }

        fun captureRenderSnapshot(): EditorRenderSnapshot? {
            val src = baseBitmap ?: return null
            return EditorRenderSnapshot(
                baseBitmap = src,
                rotationDegrees = rotationDegrees,
                redactionStyle = redactionStyle,
                enabledPiiRects = piiRegions.filter { it.enabled }.map { Rect(it.bounds) },
                markups = markups.toList(),
                cropLeft = cropLeft,
                cropTop = cropTop,
                cropRight = cropRight,
                cropBottom = cropBottom,
                canvasZoom = canvasZoom,
                canvasPan = canvasPan,
                viewportWidthPx = viewportWidthPx,
                viewportHeightPx = viewportHeightPx
            )
        }

        fun renderFinalBitmap(snap: EditorRenderSnapshot): Bitmap {
            val piiApplied = if (snap.enabledPiiRects.isNotEmpty()) {
                PiiRedactionEngine.applyPermanentRedaction(snap.baseBitmap, snap.enabledPiiRects, snap.redactionStyle)
            } else {
                snap.baseBitmap
            }
            val rotated = if (snap.rotationDegrees % 360 == 0) {
                piiApplied
            } else {
                val m = Matrix().apply { postRotate(snap.rotationDegrees.toFloat()) }
                val rBmp = Bitmap.createBitmap(piiApplied, 0, 0, piiApplied.width, piiApplied.height, m, true)
                if (piiApplied !== snap.baseBitmap && piiApplied !== rBmp) piiApplied.recycle()
                rBmp
            }

            val manualRects = buildList {
                snap.markups.filterIsInstance<MarkupItem.BlurBox>().forEach { box ->
                    val l = (min(box.topLeft.x, box.bottomRight.x) * rotated.width).roundToInt()
                    val t = (min(box.topLeft.y, box.bottomRight.y) * rotated.height).roundToInt()
                    val r = (max(box.topLeft.x, box.bottomRight.x) * rotated.width).roundToInt()
                    val b = (max(box.topLeft.y, box.bottomRight.y) * rotated.height).roundToInt()
                    if (r - l > 4 && b - t > 4) add(Rect(l, t, r, b))
                }
            }

            val redacted = if (manualRects.isNotEmpty()) {
                PiiRedactionEngine.applyPermanentRedaction(rotated, manualRects, snap.redactionStyle)
            } else {
                rotated.copy(Bitmap.Config.ARGB_8888, true)
            }
            if (rotated !== snap.baseBitmap && rotated !== redacted) rotated.recycle()

            val canvas = Canvas(redacted)
            val strokeScale = (redacted.width / 360f).coerceAtLeast(1f)

            for (item in snap.markups) {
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
            val normPanX = snap.canvasPan.x / snap.viewportWidthPx.coerceAtLeast(1f)
            val normPanY = snap.canvasPan.y / snap.viewportHeightPx.coerceAtLeast(1f)
            val z = snap.canvasZoom.coerceAtLeast(1f)
            fun vpToImgX(vx: Float): Float = ((vx - 0.5f - normPanX) / z + 0.5f).coerceIn(0f, 1f)
            fun vpToImgY(vy: Float): Float = ((vy - 0.5f - normPanY) / z + 0.5f).coerceIn(0f, 1f)

            val imgL = vpToImgX(snap.cropLeft)
            val imgT = vpToImgY(snap.cropTop)
            val imgR = vpToImgX(snap.cropRight)
            val imgB = vpToImgY(snap.cropBottom)

            val cLeft = (imgL * redacted.width).roundToInt().coerceIn(0, redacted.width - 2)
            val cTop = (imgT * redacted.height).roundToInt().coerceIn(0, redacted.height - 2)
            val cRight = (imgR * redacted.width).roundToInt().coerceIn(cLeft + 2, redacted.width)
            val cBottom = (imgB * redacted.height).roundToInt().coerceIn(cTop + 2, redacted.height)
            val cropped = Bitmap.createBitmap(redacted, cLeft, cTop, cRight - cLeft, cBottom - cTop)
            if (cropped !== redacted) redacted.recycle()
            return cropped
        }

        var pendingDeleteConfirmation by remember {
            mutableStateOf<DeletionOutcome.RequiresUserConfirmation?>(null)
        }
        val deleteConfirmLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartIntentSenderForResult()
        ) { result ->
            awaitingSystemDialog = false
            val pending = pendingDeleteConfirmation
            pendingDeleteConfirmation = null
            if (result.resultCode == Activity.RESULT_OK && pending != null) {
                scope.launch {
                    val retention = app.userPreferences.settings.value.trashRetentionDays
                    when (pending.operation) {
                        PendingMediaOperation.TRASH -> {
                            app.repository.markTrashedAfterConfirmation(pending.screenshotIds, retention)
                            val purgeAt = System.currentTimeMillis() + retention.coerceAtLeast(1).toLong() * 86_400_000L
                            pending.screenshotIds.forEach { id ->
                                ZeroBatteryEngine.scheduleDeletionAlarm(this@EditorActivity, id, purgeAt)
                            }
                            Toast.makeText(this@EditorActivity, "Moved to Trash", Toast.LENGTH_SHORT).show()
                        }
                        PendingMediaOperation.DELETE_PERMANENT -> {
                            pending.screenshotIds.forEach { id ->
                                ZeroBatteryEngine.cancelDeletionAlarm(this@EditorActivity, id)
                                ZeroBatteryEngine.cancelReminderAlarm(this@EditorActivity, id)
                                app.repository.markDeleted(id)
                            }
                            Toast.makeText(this@EditorActivity, "Deleted permanently", Toast.LENGTH_SHORT).show()
                        }
                        else -> Unit
                    }
                    onClose()
                }
            } else {
                saveState = EditorSaveState.IDLE
            }
        }

        fun deleteScreenshotAndClose() {
            if (saveState != EditorSaveState.IDLE) return
            val src = screenshot ?: run {
                Toast.makeText(this@EditorActivity, "Screenshot unavailable", Toast.LENGTH_SHORT).show()
                return
            }
            saveState = EditorSaveState.SAVING
            scope.launch {
                val retention = app.userPreferences.settings.value.trashRetentionDays
                ZeroBatteryEngine.cancelDeletionAlarm(this@EditorActivity, src.id)
                ZeroBatteryEngine.cancelReminderAlarm(this@EditorActivity, src.id)
                val outcome = if (src.status == "TRASHED" || retention <= 0) {
                    app.repository.deleteScreenshotsPermanently(this@EditorActivity, listOf(src))
                } else {
                    app.repository.moveToTrash(this@EditorActivity, src, retention)
                }
                when (outcome) {
                    is DeletionOutcome.Completed -> {
                        if (src.status != "TRASHED" && retention > 0) {
                            val purgeAt = System.currentTimeMillis() + retention.toLong() * 86_400_000L
                            outcome.affectedIds.forEach { id ->
                                ZeroBatteryEngine.scheduleDeletionAlarm(this@EditorActivity, id, purgeAt)
                            }
                            Toast.makeText(this@EditorActivity, "Moved to Trash", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(this@EditorActivity, "Deleted", Toast.LENGTH_SHORT).show()
                        }
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onClose()
                    }
                    is DeletionOutcome.RequiresUserConfirmation -> {
                        pendingDeleteConfirmation = outcome
                        awaitingSystemDialog = true
                        runCatching {
                            deleteConfirmLauncher.launch(
                                IntentSenderRequest.Builder(outcome.intentSender).build()
                            )
                        }.onFailure {
                            awaitingSystemDialog = false
                            pendingDeleteConfirmation = null
                            saveState = EditorSaveState.IDLE
                            Toast.makeText(this@EditorActivity, "Could not open delete confirmation", Toast.LENGTH_SHORT).show()
                        }
                    }
                    is DeletionOutcome.Failed -> {
                        saveState = EditorSaveState.IDLE
                        Toast.makeText(this@EditorActivity, outcome.message, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        fun copyEditedToClipboard() {
            if (saveState != EditorSaveState.IDLE) return
            val snap = captureRenderSnapshot() ?: run {
                Toast.makeText(this@EditorActivity, "Unable to copy edited image", Toast.LENGTH_SHORT).show()
                return
            }
            saveState = EditorSaveState.SAVING
            scope.launch {
                var copiedOk = false
                try {
                    val rendered = withContext(Dispatchers.IO) { renderFinalBitmap(snap) }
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
                        copiedOk = runCatching {
                            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newUri(contentResolver, "AnyShot Edited", uri))
                            true
                        }.getOrDefault(false)
                    }
                    if (copiedOk) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        Toast.makeText(this@EditorActivity, "Copied edited image to clipboard", Toast.LENGTH_SHORT).show()
                        onClose()
                    } else {
                        Toast.makeText(this@EditorActivity, "Unable to copy edited image", Toast.LENGTH_SHORT).show()
                    }
                } finally {
                    if (!copiedOk) {
                        saveState = EditorSaveState.IDLE
                    }
                }
            }
        }

        fun saveAndFinish(shareAfter: Boolean, replaceTarget: Boolean = true) {
            if (saveState != EditorSaveState.IDLE) return
            val snap = captureRenderSnapshot() ?: run {
                Toast.makeText(this@EditorActivity, "Unable to export screenshot", Toast.LENGTH_SHORT).show()
                return
            }
            saveState = EditorSaveState.SAVING
            scope.launch {
                val rendered = withContext(Dispatchers.IO) { renderFinalBitmap(snap) }

                if (shareAfter) {
                    var sharedOk = false
                    try {
                        sharedOk = ScreenshotActions.shareBitmap(this@EditorActivity, rendered, "AnyShot_Edited")
                    } finally {
                        rendered.recycle()
                    }
                    if (sharedOk) {
                        onClose()
                    } else {
                        saveState = EditorSaveState.IDLE
                        Toast.makeText(this@EditorActivity, "Unable to share screenshot", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    val src = screenshot
                    var fallbackToast: String? = null
                    var replacementEntity: ScreenshotEntity? = null
                    val savedOk = withContext(Dispatchers.IO) {
                        val tmp = File(cacheDir, "edited_${System.currentTimeMillis()}.png")
                        try {
                            FileOutputStream(tmp).use { fos -> rendered.compress(Bitmap.CompressFormat.PNG, 100, fos) }
                            val fileSize = tmp.length()

                            suspend fun saveCopyInPrivateVault(): ScreenshotEntity? {
                                val now = System.currentTimeMillis()
                                val name = "AnyShot_Edited_$now.png"
                                val vaultDir = DeletionStrategy.getPrivateVaultDir(this@EditorActivity)
                                val dest = File(vaultDir, name)
                                val copied = runCatching { tmp.copyTo(dest, overwrite = true); true }.getOrDefault(false)
                                if (!copied || !dest.exists()) return null
                                val providerUri = FileProvider.getUriForFile(
                                    this@EditorActivity,
                                    "${packageName}.fileprovider",
                                    dest
                                ).toString()
                                val entity = ScreenshotEntity(
                                    uriString = providerUri,
                                    filePath = dest.absolutePath,
                                    fileName = name,
                                    capturedTime = now,
                                    deletionTime = -1L,
                                    status = "KEPT",
                                    fileSizeBytes = fileSize,
                                    sourcePackage = src?.sourcePackage,
                                    sourceAppLabel = src?.sourceAppLabel,
                                    collectionId = src?.collectionId,
                                    note = src?.note,
                                    isPrivateVault = true
                                )
                                val newId = app.repository.insertScreenshot(entity)
                                return if (newId > 0L) entity.copy(id = newId) else entity
                            }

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

                                if (src.isPrivateVault) {
                                    fallbackToast = "Saved as Private Vault copy"
                                    val savedCopy = saveCopyInPrivateVault()
                                    if (savedCopy != null) replacementEntity = savedCopy
                                    return@withContext savedCopy != null
                                }

                                val now = System.currentTimeMillis()
                                val name = "AnyShot_Edited_$now.png"
                                val written = DeletionStrategy.writeFileBackToScreenshotsGallery(this@EditorActivity, tmp, name)
                                if (written != null) {
                                    val inserted = ScreenshotEntity(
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
                                    val newId = app.repository.insertScreenshot(inserted)
                                    val delOutcome = DeletionStrategy.deletePermanently(this@EditorActivity, listOf(src))
                                    if (delOutcome is DeletionOutcome.Completed) {
                                        app.repository.markDeleted(src.id)
                                        ThumbnailCache.evictWithCoil(this@EditorActivity, src.uriString, src.filePath)
                                        if (newId > 0L) replacementEntity = inserted.copy(id = newId)
                                    } else {
                                        fallbackToast = "Saved as copy — system blocked overwriting original"
                                    }
                                    return@withContext true
                                }
                                return@withContext false
                            }

                            if (src?.isPrivateVault == true) {
                                return@withContext saveCopyInPrivateVault() != null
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
                        replacementEntity?.let { screenshot = it }
                        val toastMsg = fallbackToast ?: if (replaceTarget) "Saved" else "Saved as copy"
                        Toast.makeText(
                            this@EditorActivity,
                            toastMsg,
                            if (fallbackToast != null) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
                        ).show()
                        saveState = EditorSaveState.SAVED
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        delay(850L)
                        saveState = EditorSaveState.IDLE
                    } else {
                        saveState = EditorSaveState.IDLE
                        Toast.makeText(this@EditorActivity, "Could not save screenshot", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        val interactiveCanvasStage: @Composable (Modifier) -> Unit = { stageModifier ->
                // Interactive Elevated Canvas Stage with 2-finger pinch-zoom + 1dp hairline frame
                Box(
                    modifier = stageModifier,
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
                                val cropping = activeTab == StudioDockTab.CROP
                                val viewport = EditorViewport(
                                    Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()),
                                    Size(cwPx, chPx), cropping
                                )
                                val frameShape = RoundedCornerShape(12.dp)
                                // Only the crop tool's transform is part of the exported image.
                                var markupZoom by remember { mutableFloatStateOf(1f) }
                                var markupPan by remember { mutableStateOf(Offset.Zero) }
                                fun zoom() = if (cropping) canvasZoom else markupZoom
                                fun pan() = if (cropping) canvasPan else markupPan
                                fun vpToImg(raw: Offset) = viewport.imagePoint(raw, zoom(), pan())
                                SideEffect {
                                    if (cropping) {
                                        viewportWidthPx = cwPx
                                        viewportHeightPx = chPx
                                        canvasPan = viewport.clamp(canvasPan, canvasZoom)
                                    } else {
                                        markupPan = viewport.clamp(markupPan, markupZoom)
                                    }
                                }
                                var activeCropCorner by remember { mutableStateOf(CropCorner.NONE) }
                                var moveStartTouch by remember { mutableStateOf(Offset.Zero) }
                                var moveStartCropRect by remember { mutableStateOf(floatArrayOf(0f, 0f, 1f, 1f)) }

                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .then(if (glass) Modifier else Modifier.clipToBounds())
                                        .pointerInput(viewport.stage, viewport.image, cropping) {
                                            awaitEachGesture {
                                                awaitFirstDown(requireUnconsumed = false)
                                                do {
                                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                                    if (event.changes.count { it.pressed } >= 2) {
                                                        val focus = event.calculateCentroid(useCurrent = false)
                                                        if (focus != Offset.Unspecified) {
                                                            val next = (zoom() * event.calculateZoom()).coerceIn(1f, 4f)
                                                            val shift = viewport.transform(pan(), zoom(), next, focus, event.calculatePan())
                                                            if (cropping) {
                                                                canvasZoom = next
                                                                canvasPan = shift
                                                            } else {
                                                                markupZoom = next
                                                                markupPan = shift
                                                            }
                                                        }
                                                        event.changes.forEach { it.consume() }
                                                    }
                                                } while (event.changes.any { it.pressed })
                                            }
                                        }
                                        // Tap for Text/PII + Press-and-Hold on image to Compare Original
                                        .pointerInput(activeTab, piiRegions.size, rotationDegrees, viewport.stage, viewport.image) {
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
                                                    val imgPt = vpToImg(tapOffset)
                                                    if (imgPt.x !in 0f..1f || imgPt.y !in 0f..1f) return@detectTapGestures
                                                    if (activeTab == StudioDockTab.TEXT) {
                                                        pendingTextPosition = Offset(
                                                            imgPt.x.coerceIn(0.05f, 0.95f),
                                                            imgPt.y.coerceIn(0.05f, 0.95f)
                                                        )
                                                        pendingTextInput = ""
                                                        showTextInputDialog = true
                                                    } else if (activeTab == StudioDockTab.REDACT) {
                                                        val src = baseBitmap ?: return@detectTapGestures
                                                        val rot = ((rotationDegrees % 360) + 360) % 360
                                                        val (ux, uy) = when (rot) {
                                                            90 -> imgPt.y to (1f - imgPt.x)
                                                            180 -> (1f - imgPt.x) to (1f - imgPt.y)
                                                            270 -> (1f - imgPt.y) to imgPt.x
                                                            else -> imgPt.x to imgPt.y
                                                        }
                                                        val px = ux * src.width
                                                        val py = uy * src.height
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
                                        .pointerInput(activeTab, drawSubTool, shapeSubTool, selectedColor, strokeWidthDp, viewport.stage, viewport.image) {
                                            detectDragGestures(
                                                onDragStart = { start ->
                                                    val localX = start.x - viewport.origin.x
                                                    val localY = start.y - viewport.origin.y
                                                    val nx = (localX / cwPx).coerceIn(0f, 1f)
                                                    val ny = (localY / chPx).coerceIn(0f, 1f)
                                                    val imgPt = vpToImg(start)
                                                    if (!cropping && (imgPt.x !in 0f..1f || imgPt.y !in 0f..1f)) return@detectDragGestures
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
                                                                points = listOf(imgPt),
                                                                color = selectedColor,
                                                                strokeWidthDp = strokeWidthDp,
                                                                isHighlighter = drawSubTool == DrawSubTool.HIGHLIGHT
                                                            )
                                                        }
                                                        StudioDockTab.SHAPES -> {
                                                            activeDraftItem = when (shapeSubTool) {
                                                                ShapeSubTool.ARROW -> MarkupItem.Arrow(imgPt, imgPt, selectedColor, strokeWidthDp)
                                                                ShapeSubTool.RECT -> MarkupItem.RectBox(imgPt, imgPt, selectedColor, strokeWidthDp)
                                                                ShapeSubTool.CIRCLE -> MarkupItem.OvalBox(imgPt, imgPt, selectedColor, strokeWidthDp)
                                                            }
                                                        }
                                                        StudioDockTab.REDACT -> {
                                                            activeDraftItem = MarkupItem.BlurBox(imgPt, imgPt)
                                                        }
                                                        StudioDockTab.TEXT -> Unit
                                                    }
                                                },
                                                onDrag = { change, _ ->
                                                    change.consume()
                                                    val nx = ((change.position.x - viewport.origin.x) / cwPx).coerceIn(0f, 1f)
                                                    val ny = ((change.position.y - viewport.origin.y) / chPx).coerceIn(0f, 1f)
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
                                                            val point = vpToImg(change.position)
                                                            val imgPt = Offset(point.x.coerceIn(0f, 1f), point.y.coerceIn(0f, 1f))
                                                            val cur = activeDraftItem
                                                            activeDraftItem = when (cur) {
                                                                is MarkupItem.Freehand -> cur.copy(points = cur.points + imgPt)
                                                                is MarkupItem.Arrow -> cur.copy(end = imgPt)
                                                                is MarkupItem.RectBox -> cur.copy(bottomRight = imgPt)
                                                                is MarkupItem.OvalBox -> cur.copy(bottomRight = imgPt)
                                                                is MarkupItem.BlurBox -> cur.copy(bottomRight = imgPt)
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
                                    val displayImageBitmap = remember(displayBmp) { displayBmp.asImageBitmap() }
                                    val primaryTint = MaterialTheme.colorScheme.primary
                                    val strokePath = remember { Path() }
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.Center)
                                            .size(canvasW, canvasH)
                                            .then(if (cropping && !glass) Modifier.clip(frameShape)
                                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, frameShape)
                                                else Modifier)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .editorBackdrop(cropping)
                                                .graphicsLayer {
                                                    scaleX = zoom()
                                                    scaleY = scaleX
                                                    translationX = pan().x
                                                    translationY = pan().y
                                                    clip = true
                                                }
                                        ) {
                                            Image(
                                                bitmap = displayImageBitmap,
                                                contentDescription = "Editing screenshot",
                                                contentScale = ContentScale.FillBounds,
                                                modifier = Modifier.fillMaxSize()
                                            )

                                            if (!isComparingOriginal) {
                                                Canvas(modifier = Modifier.fillMaxSize()) {
                                                    val w = size.width
                                                    val h = size.height

                                                    fun drawMarkupItem(item: MarkupItem) {
                                                        when (item) {
                                                            is MarkupItem.Freehand -> {
                                                                if (item.points.size >= 2) {
                                                                    strokePath.reset()
                                                                    strokePath.moveTo(item.points.first().x * w, item.points.first().y * h)
                                                                    for (i in 1 until item.points.size) {
                                                                        strokePath.lineTo(item.points[i].x * w, item.points[i].y * h)
                                                                    }
                                                                    drawPath(
                                                                        path = strokePath,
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

                                                    for (item in markups) drawMarkupItem(item)
                                                    activeDraftItem?.let { drawMarkupItem(it) }
                                                }

                                                // Render TextCallouts cleanly inside image-space transform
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

                                    if (cropping && !isComparingOriginal) {
                                        Canvas(Modifier.align(Alignment.Center).size(canvasW, canvasH)) {
                                            val w = size.width
                                            val h = size.height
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
                                }
                            }
                        }
                    }
                }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceContainer)
        ) {
            val isLandscape = EditorLayoutSpec.isLandscapeLayout(maxWidth.value, maxHeight.value)

            if (isLandscape) {
                // Adaptive 3-Column Landscape Studio Workspace:
                // Slim Left Action Rail (56dp) | Full-Height Center Canvas (~85-90% height!) | Right 2-Column Studio Dock
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                ) {
                    // 1. Slim Left Action Rail
                    Surface(
                        color = if (glass) Color.Transparent else MaterialTheme.colorScheme.surface,
                        tonalElevation = if (glass) 0.dp else 1.dp,
                        modifier = Modifier.glassLens(22.dp)
                            .width(56.dp)
                            .fillMaxHeight()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            IconButton(
                                onClick = onClose,
                                enabled = saveState != EditorSaveState.SAVING,
                                modifier = Modifier.testTag("editor_close_btn")
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Close")
                            }

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp)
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

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                IconButton(
                                    onClick = { copyEditedToClipboard() },
                                    enabled = baseBitmap != null && saveState == EditorSaveState.IDLE,
                                    modifier = Modifier.testTag("editor_copy_btn")
                                ) {
                                    Icon(painterResource(R.drawable.ic_hud_copy), contentDescription = "Copy edited image")
                                }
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
                                        label = "editor_save_anim_land"
                                    ) { state ->
                                        when (state) {
                                            EditorSaveState.IDLE -> Icon(painterResource(R.drawable.ic_ui_save), contentDescription = "Save & replace original")
                                            EditorSaveState.SAVING -> CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                            EditorSaveState.SAVED -> Icon(Icons.Rounded.Check, contentDescription = "Saved", tint = semantic.mint)
                                        }
                                    }
                                }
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
                                IconButton(
                                    onClick = { deleteScreenshotAndClose() },
                                    enabled = screenshot != null && saveState == EditorSaveState.IDLE,
                                    modifier = Modifier.testTag("editor_delete_btn")
                                ) {
                                    Icon(
                                        Icons.Rounded.Delete,
                                        contentDescription = "Delete screenshot",
                                        tint = semantic.crimson
                                    )
                                }
                            }
                        }
                    }

                    // 2. Full-Height Center Canvas Stage
                    interactiveCanvasStage(
                        Modifier
                            .weight(1f)
                            .zIndex(-1f) // Draw the canvas before both glass rails.
                            .fillMaxHeight()
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    )

                    // 3. Right 2-Column Studio Dock (Contextual Strip + 5-Tool Vertical Rail)
                    Surface(
                        color = if (glass) Color.Transparent else MaterialTheme.colorScheme.surface,
                        tonalElevation = if (glass) 0.dp else 2.dp,
                        modifier = Modifier.glassLens(22.dp).fillMaxHeight()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxHeight()
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            // Inner Contextual Tool Column
                            Column(
                                modifier = Modifier
                                    .width(84.dp)
                                    .fillMaxHeight()
                                    .verticalScroll(rememberScrollState()),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                when (activeTab) {
                                    StudioDockTab.CROP -> {
                                        CropAspect.entries.forEach { aspect ->
                                            CompactLandscapeChip(
                                                label = aspect.label,
                                                selected = cropAspect == aspect,
                                                onClick = { applyCropAspect(aspect) }
                                            )
                                        }
                                        CompactLandscapeChip(
                                            label = "90°",
                                            selected = false,
                                            onClick = {
                                                pushUndo()
                                                rotationDegrees = (rotationDegrees + 90) % 360
                                            }
                                        )
                                        CompactLandscapeChip(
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

                                    StudioDockTab.DRAW -> {
                                        DrawSubTool.entries.forEach { sub ->
                                            CompactLandscapeChip(
                                                label = if (sub == DrawSubTool.HIGHLIGHT) "Hi-lite" else sub.label,
                                                selected = drawSubTool == sub,
                                                onClick = { drawSubTool = sub }
                                            )
                                        }
                                        StrokePresetGrid(
                                            presets = EditorLayoutSpec.STROKE_PRESETS,
                                            currentValue = strokeWidthDp,
                                            onSelect = { strokeWidthDp = it }
                                        )
                                        ColorSwatchGrid2Col(
                                            selectedColor = selectedColor,
                                            onSelect = { selectedColor = it }
                                        )
                                    }

                                    StudioDockTab.SHAPES -> {
                                        ShapeSubTool.entries.forEach { sub ->
                                            CompactLandscapeChip(
                                                label = sub.label,
                                                selected = shapeSubTool == sub,
                                                onClick = { shapeSubTool = sub }
                                            )
                                        }
                                        StrokePresetGrid(
                                            presets = EditorLayoutSpec.SHAPE_STROKE_PRESETS,
                                            currentValue = strokeWidthDp,
                                            onSelect = { strokeWidthDp = it }
                                        )
                                        ColorSwatchGrid2Col(
                                            selectedColor = selectedColor,
                                            onSelect = { selectedColor = it }
                                        )
                                    }

                                    StudioDockTab.TEXT -> {
                                        CompactLandscapeChip(
                                            label = "+ Text",
                                            selected = true,
                                            onClick = {
                                                pendingTextPosition = Offset(0.5f, 0.5f)
                                                pendingTextInput = ""
                                                showTextInputDialog = true
                                            }
                                        )
                                        StrokePresetGrid(
                                            presets = EditorLayoutSpec.TEXT_SIZE_PRESETS,
                                            currentValue = textSizeSp,
                                            onSelect = { textSizeSp = it }
                                        )
                                        ColorSwatchGrid2Col(
                                            selectedColor = selectedColor,
                                            onSelect = { selectedColor = it }
                                        )
                                    }

                                    StudioDockTab.REDACT -> {
                                        CompactLandscapeChip(
                                            label = "Pixel",
                                            selected = redactionStyle == RedactionStyle.PIXELATE,
                                            onClick = { redactionStyle = RedactionStyle.PIXELATE }
                                        )
                                        CompactLandscapeChip(
                                            label = "Black",
                                            selected = redactionStyle == RedactionStyle.BLACKOUT,
                                            onClick = { redactionStyle = RedactionStyle.BLACKOUT }
                                        )
                                        CompactLandscapeChip(
                                            label = if (isScanningPii) "Scan…" else "Scan PII",
                                            selected = false,
                                            onClick = { baseBitmap?.let { runSmartPiiScan(it) } }
                                        )
                                    }
                                }
                            }

                            // Outer 5-Tool Vertical Icon Rail
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (glass) .20f else 1f),
                                border = if (glass) null else BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .width(62.dp)
                                    .fillMaxHeight()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(rememberScrollState())
                                        .padding(vertical = 6.dp, horizontal = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.SpaceEvenly
                                ) {
                                    StudioDockTab.entries.forEach { tab ->
                                        val selected = activeTab == tab
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(
                                                    if (selected) MaterialTheme.colorScheme.primaryContainer
                                                    else Color.Transparent
                                                )
                                                .clickable { activeTab = tab }
                                                .padding(vertical = 6.dp, horizontal = 2.dp)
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
                                                fontSize = 10.sp,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // Portrait Studio Workspace
                Scaffold(
                    contentWindowInsets = WindowInsets.safeDrawing,
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    topBar = {
                        // Compact 3-zone Top Bar: Close | Undo / Redo | Copy / Save / Save Copy / Share / Delete
                        TopAppBar(
                            modifier = Modifier.glassLens(22.dp),
                            navigationIcon = {
                                IconButton(
                                    onClick = onClose,
                                    enabled = saveState != EditorSaveState.SAVING,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .testTag("editor_close_btn")
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Close")
                                }
                            },
                            title = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(0.dp)
                                ) {
                                    IconButton(
                                        onClick = { performUndo() },
                                        enabled = undoStack.isNotEmpty() && saveState == EditorSaveState.IDLE,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .testTag("editor_undo_btn")
                                    ) {
                                        Icon(painterResource(R.drawable.ic_hud_undo), contentDescription = "Undo")
                                    }
                                    IconButton(
                                        onClick = { performRedo() },
                                        enabled = redoStack.isNotEmpty() && saveState == EditorSaveState.IDLE,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .testTag("editor_redo_btn")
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
                                IconButton(
                                    onClick = { copyEditedToClipboard() },
                                    enabled = baseBitmap != null && saveState == EditorSaveState.IDLE,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .testTag("editor_copy_btn")
                                ) {
                                    Icon(painterResource(R.drawable.ic_hud_copy), contentDescription = "Copy edited image")
                                }
                                IconButton(
                                    onClick = { saveAndFinish(shareAfter = false, replaceTarget = true) },
                                    enabled = baseBitmap != null && saveState == EditorSaveState.IDLE,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .testTag("editor_save_btn")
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
                                IconButton(
                                    onClick = { saveAndFinish(shareAfter = false, replaceTarget = false) },
                                    enabled = baseBitmap != null && saveState == EditorSaveState.IDLE,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .testTag("editor_save_copy_btn")
                                ) {
                                    Icon(painterResource(R.drawable.ic_ui_layers), contentDescription = "Save as copy")
                                }
                                IconButton(
                                    onClick = { saveAndFinish(shareAfter = true, replaceTarget = false) },
                                    enabled = baseBitmap != null && saveState == EditorSaveState.IDLE,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .testTag("editor_share_btn")
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = "Share")
                                }
                                IconButton(
                                    onClick = { deleteScreenshotAndClose() },
                                    enabled = screenshot != null && saveState == EditorSaveState.IDLE,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .testTag("editor_delete_btn")
                                ) {
                                    Icon(
                                        Icons.Rounded.Delete,
                                        contentDescription = "Delete screenshot",
                                        tint = semantic.crimson
                                    )
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(containerColor = if (glass) Color.Transparent else MaterialTheme.colorScheme.surface)
                        )
                    }
                ) { innerPadding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        interactiveCanvasStage(
                            Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                        )

                        val isCropModified = cropLeft > 0.001f || cropTop > 0.001f ||
                            cropRight < 0.999f || cropBottom < 0.999f ||
                            rotationDegrees != 0 || canvasZoom > 1.01f

                        PortraitStudioDock(activeTab, controls = { tab ->
                            when (tab) {
                                StudioDockTab.CROP -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        StudioIconAction(
                                            iconRes = R.drawable.ic_editor_rotate,
                                            contentDescription = "Rotate 90°",
                                            onClick = {
                                                pushUndo()
                                                rotationDegrees = (rotationDegrees + 90) % 360
                                            }
                                        )
                                        StudioIconAction(
                                            iconRes = R.drawable.ic_editor_reset,
                                            contentDescription = "Reset crop",
                                            enabled = isCropModified,
                                            onClick = {
                                                pushUndo()
                                                cropLeft = 0f; cropTop = 0f; cropRight = 1f; cropBottom = 1f
                                                cropAspect = CropAspect.FREE
                                                rotationDegrees = 0
                                                canvasZoom = 1f; canvasPan = Offset.Zero
                                            }
                                        )
                                        Box(
                                            modifier = Modifier
                                                .width(1.dp)
                                                .height(20.dp)
                                                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                                        )
                                        LazyRow(
                                            modifier = Modifier.weight(1f),
                                            contentPadding = androidx.compose.foundation.layout.PaddingValues(end = 4.dp),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            items(CropAspect.entries) { aspect ->
                                                StudioPillButton(
                                                    label = aspect.label,
                                                    selected = cropAspect == aspect,
                                                    onClick = { applyCropAspect(aspect) }
                                                )
                                            }
                                        }
                                    }
                                }

                                StudioDockTab.DRAW -> {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            DrawSubTool.entries.forEach { sub ->
                                                StudioPillButton(
                                                    label = if (sub == DrawSubTool.HIGHLIGHT) "Marker" else sub.label,
                                                    iconRes = if (sub == DrawSubTool.PEN) R.drawable.ic_editor_pen
                                                        else R.drawable.ic_editor_highlighter,
                                                    selected = drawSubTool == sub,
                                                    onClick = { drawSubTool = sub }
                                                )
                                            }
                                            Slider(
                                                value = strokeWidthDp,
                                                onValueChange = { strokeWidthDp = it },
                                                valueRange = 2f..18f,
                                                modifier = Modifier.weight(1f).height(32.dp)
                                            )
                                            Box(
                                                modifier = Modifier.size(22.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size((strokeWidthDp.coerceIn(4f, 18f)).dp)
                                                        .clip(CircleShape)
                                                        .background(
                                                            selectedColor.copy(
                                                                alpha = if (drawSubTool == DrawSubTool.HIGHLIGHT) 0.5f else 1f
                                                            )
                                                        )
                                                        .border(0.75.dp, Color.White.copy(alpha = 0.5f), CircleShape)
                                                )
                                            }
                                        }
                                        ColorSwatchRow(selectedColor = selectedColor, onSelect = { selectedColor = it })
                                    }
                                }

                                StudioDockTab.SHAPES -> {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            ShapeSubTool.entries.forEach { sub ->
                                                val icon = when (sub) {
                                                    ShapeSubTool.ARROW -> R.drawable.ic_ui_arrow_diag
                                                    ShapeSubTool.RECT -> R.drawable.ic_editor_rect
                                                    ShapeSubTool.CIRCLE -> R.drawable.ic_editor_circle
                                                }
                                                StudioIconAction(
                                                    iconRes = icon,
                                                    contentDescription = sub.label,
                                                    selected = shapeSubTool == sub,
                                                    onClick = { shapeSubTool = sub }
                                                )
                                            }
                                            Slider(
                                                value = strokeWidthDp,
                                                onValueChange = { strokeWidthDp = it },
                                                valueRange = 2f..14f,
                                                modifier = Modifier.weight(1f).height(32.dp)
                                            )
                                            Text(
                                                text = "${strokeWidthDp.roundToInt()}pt",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        ColorSwatchRow(selectedColor = selectedColor, onSelect = { selectedColor = it })
                                    }
                                }

                                StudioDockTab.TEXT -> {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            StudioPillButton(
                                                label = "Add text",
                                                iconRes = R.drawable.ic_editor_text,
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
                                                modifier = Modifier.weight(1f).height(32.dp)
                                            )
                                            Text(
                                                text = "${textSizeSp.roundToInt()}sp",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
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
                                            iconRes = R.drawable.ic_hud_blur,
                                            selected = redactionStyle == RedactionStyle.PIXELATE,
                                            onClick = { redactionStyle = RedactionStyle.PIXELATE }
                                        )
                                        StudioPillButton(
                                            label = "Blackout",
                                            iconRes = R.drawable.ic_ui_visibility_off,
                                            selected = redactionStyle == RedactionStyle.BLACKOUT,
                                            onClick = { redactionStyle = RedactionStyle.BLACKOUT }
                                        )
                                        Spacer(modifier = Modifier.weight(1f))
                                        StudioPillButton(
                                            label = if (isScanningPii) "Scanning…" else "Auto PII",
                                            iconRes = R.drawable.ic_ui_sparkle,
                                            selected = isScanningPii,
                                            onClick = { baseBitmap?.let { runSmartPiiScan(it) } }
                                        )
                                    }
                                }
                            }
                        }) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                StudioDockTab.entries.forEach { tab ->
                                    val selected = activeTab == tab
                                    val iconTint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    val labelColor = if (selected) MaterialTheme.colorScheme.onSurface
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(16.dp))
                                            .clickable { activeTab = tab }
                                            .padding(vertical = 2.dp)
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .width(52.dp)
                                                .height(30.dp)
                                                .then(
                                                    if (selected) {
                                                        if (glass) Modifier.glassFinish(
                                                            15.dp,
                                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                                                        ) else Modifier
                                                            .clip(CircleShape)
                                                            .background(MaterialTheme.colorScheme.primaryContainer)
                                                    } else Modifier
                                                )
                                        ) {
                                            Icon(
                                                painter = painterResource(tab.iconRes),
                                                contentDescription = tab.label,
                                                tint = iconTint,
                                                modifier = Modifier.size(19.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(3.dp))
                                        Text(
                                            text = tab.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                            color = labelColor,
                                            maxLines = 1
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

/** Trade space above the panel for space inside it, keeping the canvas and tab rail fixed. */
@Composable
private fun PortraitStudioDock(
    tab: StudioDockTab,
    controls: @Composable (StudioDockTab) -> Unit,
    rail: @Composable () -> Unit
) {
    val glass = LocalLiquidGlassEnabled.current
    val density = LocalDensity.current
    val rowHeight = 36.dp
    val swatchSpace = with(density) { 8.dp.roundToPx() + 30.dp.roundToPx() }
    val compact = tab == StudioDockTab.CROP || tab == StudioDockTab.REDACT
    val inset by animateIntAsState(
        targetValue = if (compact) swatchSpace else 0,
        animationSpec = tween(220),
        label = "studio_tray_inset"
    )
    Surface(
        color = if (glass) Color.Transparent else MaterialTheme.colorScheme.surface,
        tonalElevation = if (glass) 0.dp else 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = with(density) { inset.toDp() })
            .then(if (glass) Modifier.padding(horizontal = 10.dp).navigationBarsPadding().padding(bottom = 8.dp) else Modifier)
            .glassLens(26.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (glass) Modifier else Modifier.navigationBarsPadding())
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Split one pixel budget so rounding cannot move the image during the transition.
            Crossfade(
                targetState = tab,
                modifier = Modifier.fillMaxWidth().height(with(density) {
                    (rowHeight.roundToPx() + swatchSpace - inset).toDp()
                }).clipToBounds(),
                animationSpec = tween(150),
                label = "studio_tools"
            ) { tool -> controls(tool) }
            rail()
        }
    }
}

@Composable
private fun StudioIconAction(
    @androidx.annotation.DrawableRes iconRes: Int,
    contentDescription: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val glass = LocalLiquidGlassEnabled.current
    val palette = MaterialTheme.colorScheme
    val tint = when {
        selected -> palette.primaryContainer
        else -> palette.surfaceContainerHigh.copy(alpha = if (glass) 0.55f else 1f)
    }
    val iconColor = when {
        !enabled -> palette.onSurface.copy(alpha = 0.34f)
        selected -> palette.onPrimaryContainer
        else -> palette.onSurface
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(34.dp)
            .then(
                if (glass) Modifier.glassFinish(17.dp, tint, interactive = enabled)
                else Modifier
                    .clip(CircleShape)
                    .background(tint)
                    .then(if (selected) Modifier else Modifier.border(0.75.dp, palette.outlineVariant, CircleShape))
            )
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = iconColor,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun StudioPillButton(
    label: String,
    selected: Boolean,
    @androidx.annotation.DrawableRes iconRes: Int? = null,
    onClick: () -> Unit
) {
    val glass = LocalLiquidGlassEnabled.current
    val palette = MaterialTheme.colorScheme
    val tint = if (selected) palette.primaryContainer else palette.surfaceContainerHigh.copy(alpha = if (glass) 0.55f else 1f)
    val contentColor = if (selected) palette.onPrimaryContainer else palette.onSurface
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier
            .height(34.dp)
            .then(
                if (glass) Modifier.glassFinish(17.dp, tint, interactive = true)
                else Modifier
                    .clip(CircleShape)
                    .background(tint)
                    .then(if (selected) Modifier else Modifier.border(0.75.dp, palette.outlineVariant, CircleShape))
            )
            .clickable(onClick = onClick)
            .padding(horizontal = if (iconRes != null) 11.dp else 13.dp)
    ) {
        if (iconRes != null) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(15.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = contentColor,
            maxLines = 1
        )
    }
}

@Composable
private fun ColorSwatchRow(
    selectedColor: Color,
    onSelect: (Color) -> Unit
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items(STUDIO_COLORS) { color ->
            val selected = color == selectedColor
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .then(
                        if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                        else Modifier
                    )
                    .clickable { onSelect(color) },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(if (selected) 20.dp else 24.dp)
                        .clip(CircleShape)
                        .background(color)
                        .border(0.75.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                )
            }
        }
    }
}

object EditorLayoutSpec {
    fun isLandscapeLayout(widthDp: Float, heightDp: Float): Boolean = widthDp > heightDp

    val STROKE_PRESETS: List<Pair<String, Float>> = listOf(
        "S" to 3f,
        "M" to 6f,
        "L" to 10f,
        "XL" to 15f
    )

    val SHAPE_STROKE_PRESETS: List<Pair<String, Float>> = listOf(
        "S" to 3f,
        "M" to 6f,
        "L" to 10f,
        "XL" to 14f
    )

    val TEXT_SIZE_PRESETS: List<Pair<String, Float>> = listOf(
        "S" to 14f,
        "M" to 20f,
        "L" to 28f
    )
}

@Composable
private fun CompactLandscapeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceContainerHigh,
        border = if (selected) null else BorderStroke(0.85.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 7.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun StrokePresetGrid(
    presets: List<Pair<String, Float>>,
    currentValue: Float,
    onSelect: (Float) -> Unit
) {
    val closest = presets.minByOrNull { kotlin.math.abs(it.second - currentValue) }?.first
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        presets.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                pair.forEach { (label, value) ->
                    val selected = label == closest
                    Surface(
                        onClick = { onSelect(value) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = if (selected) null else BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(vertical = 6.dp)
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorSwatchGrid2Col(
    selectedColor: Color,
    onSelect: (Color) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        STUDIO_COLORS.chunked(2).forEach { pair ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                pair.forEach { color ->
                    val selected = color == selectedColor
                    Box(
                        modifier = Modifier
                            .size(if (selected) 26.dp else 22.dp)
                            .clip(CircleShape)
                            .background(color)
                            .border(
                                width = if (selected) 2.2.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                shape = CircleShape
                            )
                            .clickable { onSelect(color) }
                    )
                }
            }
        }
    }
}
