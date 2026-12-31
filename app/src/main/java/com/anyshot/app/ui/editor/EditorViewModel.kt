package com.anyshot.app.ui.editor

import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.anyshot.app.R
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.service.RedactionStyle
import com.anyshot.app.service.SensitiveRegion

internal enum class StudioDockTab(val label: String, @param:DrawableRes val iconRes: Int) {
    CROP("Crop", R.drawable.ic_hud_crop),
    DRAW("Draw", R.drawable.ic_editor_pen),
    SHAPES("Shapes", R.drawable.ic_ui_arrow_diag),
    TEXT("Text", R.drawable.ic_editor_text),
    REDACT("Redact", R.drawable.ic_hud_blur)
}

internal enum class DrawSubTool(val label: String) { PEN("Pen"), HIGHLIGHT("Highlighter") }
internal enum class ShapeSubTool(val label: String) { ARROW("Arrow"), RECT("Box"), CIRCLE("Circle") }
internal enum class CropAspect(val label: String, val ratio: Float?) {
    FREE("Free", null),
    SQUARE("1:1", 1f),
    FOUR_THREE("4:3", 4f / 3f),
    SIXTEEN_NINE("16:9", 16f / 9f),
    NINE_SIXTEEN("9:16", 9f / 16f)
}

internal enum class EditorSaveState { IDLE, SAVING, SAVED }
internal enum class CropCorner { NONE, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, LEFT, RIGHT, TOP, BOTTOM, MOVE_BOX }

internal sealed class MarkupItem {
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

internal data class EditorUndoSnapshot(
    val cropLeft: Float,
    val cropTop: Float,
    val cropRight: Float,
    val cropBottom: Float,
    val rotationDegrees: Int,
    val markups: List<MarkupItem>,
    val piiEnabledMap: Map<Int, Boolean>
)

internal val STUDIO_COLORS = listOf(
    Color(0xFFEF4444), // Red
    Color(0xFFF59E0B), // Amber
    Color(0xFFFACC15), // Yellow
    Color(0xFF10B981), // Emerald
    Color(0xFF3B82F6), // Blue
    Color(0xFF8B5CF6), // Violet
    Color(0xFFFFFFFF), // White
    Color(0xFF111827)  // Ink Black
)

internal class EditorViewModel(
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {

    var initializedForId: Long = -1L
    var screenshot by mutableStateOf<ScreenshotEntity?>(null)
    var baseBitmap by mutableStateOf<Bitmap?>(null)
    var liveRedactPreviewBitmap by mutableStateOf<Bitmap?>(null)

    var isLoading by mutableStateOf(true)
    var isScanningPii by mutableStateOf(false)
    var piiStatusText by mutableStateOf<String?>(null)
    var saveState by mutableStateOf(EditorSaveState.IDLE)

    var activeTab by mutableStateOf(
        savedStateHandle.get<String>("active_tab")
            ?.let { runCatching { StudioDockTab.valueOf(it) }.getOrNull() }
            ?: StudioDockTab.CROP
    )
    var drawSubTool by mutableStateOf(DrawSubTool.PEN)
    var shapeSubTool by mutableStateOf(ShapeSubTool.ARROW)
    var selectedColor by mutableStateOf(STUDIO_COLORS[0])
    var strokeWidthDp by mutableFloatStateOf(5f)
    var textSizeSp by mutableFloatStateOf(18f)
    var redactionStyle by mutableStateOf(
        savedStateHandle.get<String>("redaction_style")
            ?.let { runCatching { RedactionStyle.valueOf(it) }.getOrNull() }
            ?: RedactionStyle.PIXELATE
    )

    var cropLeft by mutableFloatStateOf(savedStateHandle.get<Float>("crop_left") ?: 0f)
    var cropTop by mutableFloatStateOf(savedStateHandle.get<Float>("crop_top") ?: 0f)
    var cropRight by mutableFloatStateOf(savedStateHandle.get<Float>("crop_right") ?: 1f)
    var cropBottom by mutableFloatStateOf(savedStateHandle.get<Float>("crop_bottom") ?: 1f)
    var cropAspect by mutableStateOf(CropAspect.FREE)
    var rotationDegrees by mutableIntStateOf(savedStateHandle.get<Int>("rotation_deg") ?: 0)

    var canvasZoom by mutableFloatStateOf(1f)
    var canvasPan by mutableStateOf(Offset.Zero)

    val markups = mutableStateListOf<MarkupItem>()
    val piiRegions = mutableStateListOf<SensitiveRegion>()
    val undoStack = mutableStateListOf<EditorUndoSnapshot>()
    val redoStack = mutableStateListOf<EditorUndoSnapshot>()

    fun syncSavedScalars() {
        savedStateHandle["active_tab"] = activeTab.name
        savedStateHandle["redaction_style"] = redactionStyle.name
        savedStateHandle["crop_left"] = cropLeft
        savedStateHandle["crop_top"] = cropTop
        savedStateHandle["crop_right"] = cropRight
        savedStateHandle["crop_bottom"] = cropBottom
        savedStateHandle["rotation_deg"] = rotationDegrees
    }

    override fun onCleared() {
        val preview = liveRedactPreviewBitmap
        val base = baseBitmap
        liveRedactPreviewBitmap = null
        baseBitmap = null
        if (preview != null && preview !== base && !preview.isRecycled) {
            preview.recycle()
        }
        if (base != null && !base.isRecycled) {
            base.recycle()
        }
        super.onCleared()
    }
}
