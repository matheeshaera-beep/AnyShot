package com.anyshot.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.anyshot.app.service.SelectableOcrWord
import com.anyshot.app.ui.components.glassFinish
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Maps between viewport screen pixels and source bitmap pixels for [ZoomableScreenshotPage].
 */
internal data class ImageViewportTransform(
    val imgLeft: Float,
    val imgTop: Float,
    val renderedWidth: Float,
    val renderedHeight: Float,
    val bitmapWidth: Int,
    val bitmapHeight: Int
) {
    val isValid: Boolean
        get() = renderedWidth > 1f && renderedHeight > 1f && bitmapWidth > 0 && bitmapHeight > 0

    val bitmapPixelsPerScreenPixel: Float
        get() = if (renderedWidth > 1f) bitmapWidth / renderedWidth else 1f

    fun screenToBitmap(screenPoint: Offset): Offset {
        if (!isValid) return Offset.Zero
        return Offset(
            x = ((screenPoint.x - imgLeft) / renderedWidth) * bitmapWidth,
            y = ((screenPoint.y - imgTop) / renderedHeight) * bitmapHeight
        )
    }

    fun wordRectToScreen(word: SelectableOcrWord): Rect {
        if (!isValid) return Rect.Zero
        val sx = renderedWidth / bitmapWidth.toFloat()
        val sy = renderedHeight / bitmapHeight.toFloat()
        return Rect(
            left = imgLeft + word.left * sx,
            top = imgTop + word.top * sy,
            right = imgLeft + word.right * sx,
            bottom = imgTop + word.bottom * sy
        )
    }
}

/**
 * Finds the OCR word under [bitmapPoint], falling back to the nearest word within [hitSlopBitmapPx].
 */
internal fun findWordAt(
    words: List<SelectableOcrWord>,
    bitmapPoint: Offset,
    hitSlopBitmapPx: Float
): Int? {
    if (words.isEmpty()) return null
    val px = bitmapPoint.x
    val py = bitmapPoint.y

    // 1. Exact containment first (pick smallest area if boxes overlap)
    var bestExactIdx: Int? = null
    var bestExactArea = Float.MAX_VALUE
    for (w in words) {
        if (px >= w.left && px <= w.right && py >= w.top && py <= w.bottom) {
            val area = ((w.right - w.left).coerceAtLeast(1) * (w.bottom - w.top).coerceAtLeast(1)).toFloat()
            if (area < bestExactArea) {
                bestExactArea = area
                bestExactIdx = w.index
            }
        }
    }
    if (bestExactIdx != null) return bestExactIdx

    // 2. Generous hit-slop proximity search
    var bestIdx: Int? = null
    var bestDist = hitSlopBitmapPx
    for (w in words) {
        val clampedX = px.coerceIn(w.left.toFloat(), w.right.toFloat())
        val clampedY = py.coerceIn(w.top.toFloat(), w.bottom.toFloat())
        val dist = hypot(px - clampedX, py - clampedY)
        if (dist <= bestDist) {
            bestDist = dist
            bestIdx = w.index
        }
    }
    return bestIdx
}

/**
 * Finds the best word index for a dragged selection handle at [bitmapPoint].
 * Prioritizes vertical line alignment, then horizontal proximity, matching native Android behavior.
 */
internal fun findNearestWordForHandle(
    words: List<SelectableOcrWord>,
    bitmapPoint: Offset
): Int? {
    if (words.isEmpty()) return null
    val px = bitmapPoint.x
    val py = bitmapPoint.y

    var bestIdx = words[0].index
    var bestScore = Float.MAX_VALUE
    for (w in words) {
        val dy = when {
            py < w.top -> w.top - py
            py > w.bottom -> py - w.bottom
            else -> 0f
        }
        val dx = when {
            px < w.left -> w.left - px
            px > w.right -> px - w.right
            else -> 0f
        }
        // Strongly prefer words on the same vertical row so horizontal dragging stays on-line.
        val score = dy * 4.0f + dx
        if (score < bestScore) {
            bestScore = score
            bestIdx = w.index
        }
    }
    return bestIdx
}

/**
 * Extracts formatted text from [startIndex]..[endIndex] (inclusive, order-independent),
 * inserting spaces within a line, single newlines across lines, and blank lines across blocks.
 */
internal fun extractSelectedText(
    words: List<SelectableOcrWord>,
    startIndex: Int,
    endIndex: Int
): String {
    if (words.isEmpty()) return ""
    val lo = min(startIndex, endIndex).coerceIn(0, words.lastIndex)
    val hi = max(startIndex, endIndex).coerceIn(0, words.lastIndex)
    val sb = StringBuilder()
    var prev: SelectableOcrWord? = null
    for (i in lo..hi) {
        val w = words[i]
        if (prev != null) {
            when {
                w.blockIndex != prev.blockIndex -> sb.append("\n\n")
                w.lineIndex != prev.lineIndex -> sb.append('\n')
                else -> sb.append(' ')
            }
        }
        sb.append(w.text)
        prev = w
    }
    return sb.toString()
}

/**
 * Renders Android-style live text selection highlights, teardrop drag handles, and
 * a floating Liquid Glass Copy / Select all / Share action toolbar directly over the screenshot.
 */
@Composable
internal fun LiveTextSelectionOverlay(
    words: List<SelectableOcrWord>,
    selectionStart: Int,
    selectionEnd: Int,
    transform: ImageViewportTransform,
    viewportSize: IntSize,
    topSafePx: Float,
    bottomSafePx: Float,
    onSelectionChanged: (start: Int, end: Int) -> Unit,
    onCopy: (String) -> Unit,
    onSelectAll: () -> Unit,
    onShare: (String) -> Unit,
    onClear: () -> Unit
) {
    if (words.isEmpty() || !transform.isValid) return

    val lo = min(selectionStart, selectionEnd).coerceIn(0, words.lastIndex)
    val hi = max(selectionStart, selectionEnd).coerceIn(0, words.lastIndex)
    val primaryColor = MaterialTheme.colorScheme.primary
    val highlightColor = primaryColor.copy(alpha = 0.34f)
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current

    // Merge contiguous selected words on the same line into smooth continuous highlight bars.
    val lineRects = remember(words, lo, hi, transform) {
        val grouped = LinkedHashMap<Int, Rect>()
        val pad = 3f
        for (i in lo..hi) {
            val w = words[i]
            val r = transform.wordRectToScreen(w)
            val expanded = Rect(r.left - pad, r.top - pad, r.right + pad, r.bottom + pad)
            val existing = grouped[w.lineIndex]
            grouped[w.lineIndex] = if (existing == null) expanded else Rect(
                left = min(existing.left, expanded.left),
                top = min(existing.top, expanded.top),
                right = max(existing.right, expanded.right),
                bottom = max(existing.bottom, expanded.bottom)
            )
        }
        grouped.values.toList()
    }

    val firstWordRect = remember(words, lo, transform) {
        transform.wordRectToScreen(words[lo])
    }
    val lastWordRect = remember(words, hi, transform) {
        transform.wordRectToScreen(words[hi])
    }

    val currentStart by rememberUpdatedState(lo)
    val currentEnd by rememberUpdatedState(hi)
    val currentTransform by rememberUpdatedState(transform)
    val currentWords by rememberUpdatedState(words)
    val onSelectionChangedState by rememberUpdatedState(onSelectionChanged)

    val handleSizeDp = 44.dp
    val handleSizePx = with(density) { handleSizeDp.toPx() }
    val fingerLiftPx = with(density) { 18.dp.toPx() }

    Box(modifier = Modifier.fillMaxSize()) {
        // 1. Highlight rectangles
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
            for (rect in lineRects) {
                drawRoundRect(
                    color = highlightColor,
                    topLeft = Offset(rect.left, rect.top),
                    size = Size(rect.width.coerceAtLeast(1f), rect.height.coerceAtLeast(1f)),
                    cornerRadius = radius
                )
            }
        }

        // 2. Start teardrop handle (anchored at bottom-left of first selected word)
        var startDragAnchor by remember { mutableStateOf(Offset.Zero) }
        SelectionTeardropHandle(
            isStart = true,
            color = primaryColor,
            modifier = Modifier
                .offset {
                    // Teardrop tip sits at (firstWordRect.left, firstWordRect.bottom)
                    IntOffset(
                        x = (firstWordRect.left - handleSizePx * 0.72f).roundToInt(),
                        y = (firstWordRect.bottom - handleSizePx * 0.14f).roundToInt()
                    )
                }
                .size(handleSizeDp)
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = {
                            val r = currentTransform.wordRectToScreen(currentWords[currentStart])
                            startDragAnchor = Offset(r.left, r.bottom)
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            startDragAnchor += dragAmount
                            val targetBmp = currentTransform.screenToBitmap(
                                Offset(startDragAnchor.x, startDragAnchor.y - fingerLiftPx)
                            )
                            val hit = findNearestWordForHandle(currentWords, targetBmp)
                            if (hit != null && hit != currentStart) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectionChangedState(hit, currentEnd)
                            }
                        }
                    )
                }
        )

        // 3. End teardrop handle (anchored at bottom-right of last selected word)
        var endDragAnchor by remember { mutableStateOf(Offset.Zero) }
        SelectionTeardropHandle(
            isStart = false,
            color = primaryColor,
            modifier = Modifier
                .offset {
                    // Teardrop tip sits at (lastWordRect.right, lastWordRect.bottom)
                    IntOffset(
                        x = (lastWordRect.right - handleSizePx * 0.28f).roundToInt(),
                        y = (lastWordRect.bottom - handleSizePx * 0.14f).roundToInt()
                    )
                }
                .size(handleSizeDp)
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = {
                            val r = currentTransform.wordRectToScreen(currentWords[currentEnd])
                            endDragAnchor = Offset(r.right, r.bottom)
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            endDragAnchor += dragAmount
                            val targetBmp = currentTransform.screenToBitmap(
                                Offset(endDragAnchor.x, endDragAnchor.y - fingerLiftPx)
                            )
                            val hit = findNearestWordForHandle(currentWords, targetBmp)
                            if (hit != null && hit != currentEnd) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectionChangedState(currentStart, hit)
                            }
                        }
                    )
                }
        )

        // 4. Floating Android-style selection action toolbar (Copy / Select all / Share / Close)
        var toolbarSize by remember { mutableStateOf(IntSize.Zero) }
        val selBoundsLeft = lineRects.minOfOrNull { it.left } ?: firstWordRect.left
        val selBoundsRight = lineRects.maxOfOrNull { it.right } ?: lastWordRect.right
        val selBoundsTop = lineRects.minOfOrNull { it.top } ?: firstWordRect.top
        val selBoundsBottom = lineRects.maxOfOrNull { it.bottom } ?: lastWordRect.bottom

        val marginPx = with(density) { 12.dp.toPx() }
        val gapPx = with(density) { 14.dp.toPx() }
        val toolbarX = ((selBoundsLeft + selBoundsRight) / 2f - toolbarSize.width / 2f)
            .coerceIn(marginPx, (viewportSize.width - toolbarSize.width - marginPx).coerceAtLeast(marginPx))
        val preferredAboveY = selBoundsTop - toolbarSize.height - gapPx
        val preferredBelowY = selBoundsBottom + with(density) { 36.dp.toPx() }
        val minY = topSafePx + marginPx
        val maxY = (viewportSize.height - bottomSafePx - toolbarSize.height - marginPx).coerceAtLeast(minY)
        val toolbarY = if (preferredAboveY >= minY) {
            preferredAboveY.coerceAtMost(maxY)
        } else {
            preferredBelowY.coerceIn(minY, maxY)
        }

        val selectedText = remember(words, lo, hi) { extractSelectedText(words, lo, hi) }
        val palette = MaterialTheme.colorScheme
        Row(
            modifier = Modifier
                .offset { IntOffset(toolbarX.roundToInt(), toolbarY.roundToInt()) }
                .onSizeChanged { toolbarSize = it }
                .glassFinish(24.dp, palette.surfaceContainerHighest)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            SelectionActionItem(
                label = "Copy",
                emphasized = true,
                onClick = { onCopy(selectedText) }
            )
            if (lo > 0 || hi < words.lastIndex) {
                SelectionActionItem(
                    label = "Select all",
                    onClick = onSelectAll
                )
            }
            SelectionActionItem(
                label = "Share",
                onClick = { onShare(selectedText) }
            )
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onClear),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Clear selection",
                    tint = palette.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun SelectionActionItem(
    label: String,
    emphasized: Boolean = false,
    onClick: () -> Unit
) {
    val palette = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (emphasized) FontWeight.SemiBold else FontWeight.Medium,
            color = if (emphasized) palette.primary else palette.onSurface
        )
    }
}

/**
 * Native Android-style teardrop selection handle.
 * [isStart] points toward top-right; end handle points toward top-left.
 */
@Composable
private fun SelectionTeardropHandle(
    isStart: Boolean,
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val r = 9.dp.toPx()
        val cx = if (isStart) size.width * 0.72f - r else size.width * 0.28f + r
        val cy = size.height * 0.14f + r
        // Draw circle + pointed corner toward the selection edge (classic Android teardrop).
        drawCircle(color = Color.Black.copy(alpha = 0.22f), radius = r + 1.dp.toPx(), center = Offset(cx, cy + 1.dp.toPx()))
        val path = Path().apply {
            if (isStart) {
                // Pointed tip at top-right (cx + r, cy - r)
                moveTo(cx + r, cy - r)
                lineTo(cx, cy - r)
                lineTo(cx + r, cy)
                close()
            } else {
                // Pointed tip at top-left (cx - r, cy - r)
                moveTo(cx - r, cy - r)
                lineTo(cx, cy - r)
                lineTo(cx - r, cy)
                close()
            }
        }
        drawPath(path = path, color = color, style = Fill)
        drawCircle(color = color, radius = r, center = Offset(cx, cy))
        drawCircle(color = Color.White.copy(alpha = 0.35f), radius = r * 0.35f, center = Offset(cx, cy))
    }
}
