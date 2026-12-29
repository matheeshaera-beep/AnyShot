package com.anyshot.app.service

import android.graphics.Color
import android.os.Build
import android.view.WindowManager
import com.anyshot.app.data.HudBackdropStyle
import com.anyshot.app.data.HudPosition
import com.anyshot.app.data.UserPreferences
import com.anyshot.app.ui.components.FloatingBarSlot
import com.anyshot.app.ui.components.FloatingBarStyleSpec
import com.anyshot.rust.AnyShotNative
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class HudElementRect(
    val actionId: Int,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val cornerPx: Float
)

data class HudLayout(
    val pillWidthPx: Float,
    val pillHeightPx: Float,
    val restX: Float,
    val restY: Float,
    val effectiveScale: Float,
    val padPx: Float,
    val podSizePx: Float,
    val podCornerPx: Float,
    val pillCornerPx: Float,
    val iconSizePx: Float,
    val thumbSizePx: Float,
    val thumbCornerPx: Float,
    val ringGapPx: Float,
    val normX: Float,
    val normY: Float,
    val elements: List<HudElementRect>
)

data class HudLayoutParams(
    val isVertical: Boolean,
    val scale: Float,
    val density: Float,
    val slot: FloatingBarSlot,
    val hasActionableUrl: Boolean,
    val screenW: Int,
    val screenH: Int,
    val safeLeft: Int,
    val safeTop: Int,
    val safeRight: Int,
    val safeBottom: Int,
    val preset: HudPosition,
    val hasCustomPos: Boolean,
    val normX: Float,
    val normY: Float,
    val auxLabelWidthPx: Float = 0f
)

/**
 * Smart dynamic overlay-type router:
 * - Uses TYPE_APPLICATION_OVERLAY (visual WindowContext) across normal apps/launcher for
 *   guaranteed SurfaceFlinger live cross-window blur on stock non-root Android 12–17+.
 * - Switches automatically to TYPE_ACCESSIBILITY_OVERLAY only over protected system surfaces
 *   (Lock Screen, Quick Settings, Android Settings, PermissionController) where Android hides
 *   TYPE_APPLICATION_OVERLAY, preserving HUD visibility everywhere.
 */
object HudWindowRouteResolver {
    private val PROTECTED_SYSTEM_PACKAGES = setOf(
        "com.android.settings",
        "com.android.systemui",
        "com.google.android.permissioncontroller",
        "com.android.permissioncontroller"
    )

    @Suppress("DEPRECATION")
    fun resolveOverlayType(
        canDrawOverlays: Boolean,
        hasA11yService: Boolean,
        isKeyguardLocked: Boolean,
        foregroundPackage: String?,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): Int {
        val appOverlayType = if (sdkInt >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val onProtectedSurface = isKeyguardLocked || (foregroundPackage in PROTECTED_SYSTEM_PACKAGES)
        return when {
            onProtectedSurface && hasA11yService -> WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            canDrawOverlays -> appOverlayType
            hasA11yService -> WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            else -> -1
        }
    }
}

/**
 * Calibrated translucent window background color helper for SurfaceFlinger BackgroundBlurDrawable.
 * Always returns non-zero alpha (>= 0x24) for glass modes so DecorView always establishes valid
 * rounded blur bounds and degrades cleanly if OS blurs are temporarily off (e.g. Battery Saver).
 */
object HudWindowVisuals {
    fun resolveVeilArgb(
        spec: FloatingBarStyleSpec,
        isDark: Boolean,
        liveBlurEnabled: Boolean,
        accentContainerArgb: Int,
        solidSurfaceArgb: Int
    ): Int {
        if (spec.style == HudBackdropStyle.SOLID) return solidSurfaceArgb
        val alphaFrac = when {
            liveBlurEnabled && isDark -> spec.windowLiveVeilAlphaDark
            liveBlurEnabled && !isDark -> spec.windowLiveVeilAlphaLight
            !liveBlurEnabled && isDark -> spec.windowFallbackVeilAlphaDark
            else -> spec.windowFallbackVeilAlphaLight
        }.coerceIn(0.16f, 0.96f)
        val alphaByte = (alphaFrac * 255f).roundToInt().coerceIn(0x28, 0xF5)
        val baseRgb = when (spec.style) {
            HudBackdropStyle.LIQUID_GLASS -> if (isDark) 0x121826 else 0xFAFCFF
            HudBackdropStyle.FROSTED -> if (isDark) 0x181B24 else 0xF4F6FA
            HudBackdropStyle.TINTED -> accentContainerArgb and 0x00FFFFFF
            HudBackdropStyle.SOLID -> solidSurfaceArgb and 0x00FFFFFF
        }
        return (alphaByte shl 24) or baseRgb
    }
}

/**
 * Shared JNI + Kotlin fallback codec matching `rust/crates/anyshot-core/src/hud_engine.rs`.
 */
object NativeHudLayout {
    const val PARAM_COUNT = 16
    const val METRICS_COUNT = 16
    const val MAX_ELEMENTS = 12
    const val RECT_STRIDE = 6
    const val STATE_COUNT = 24

    const val ACTION_NONE = 0
    const val ACTION_THUMBNAIL = 1
    const val ACTION_KEEP = 2
    const val ACTION_TIMER = 3
    const val ACTION_EDIT = 4
    const val ACTION_COPY_IMAGE = 5
    const val ACTION_SHARE = 6
    const val ACTION_DELETE = 7
    const val ACTION_MORE = 8
    const val ACTION_TIMER_1M = 9
    const val ACTION_TIMER_5M = 10
    const val ACTION_TIMER_15M = 11
    const val ACTION_TIMER_1H = 12
    const val ACTION_TIMER_24H = 13
    const val ACTION_BACK = 14
    const val ACTION_OCR = 15
    const val ACTION_PIN = 16
    const val ACTION_REDACT = 17
    const val ACTION_SHARE_BURN = 18
    const val ACTION_REMINDER = 19
    const val ACTION_UNDO_TRASH = 20
    const val ACTION_OPEN_SITE = 21
    const val ACTION_OCR_LABEL = 22
    const val ACTION_DELETED_LABEL = 23
    const val ACTION_CAPTURE_MORE = 24

    const val POINTER_DOWN = 0
    const val POINTER_UP = 1
    const val POINTER_MOVE = 2
    const val POINTER_CANCEL = 3

    const val DISMISS_NONE = 0
    const val DISMISS_DOWN = 1
    const val DISMISS_LEFT = 2
    const val DISMISS_RIGHT = 3

    const val FLAG_DIRTY_DRAW = 1 shl 0
    const val FLAG_DIRTY_WINDOW_POS = 1 shl 1
    const val FLAG_REQUEST_DISMISS = 1 shl 2
    const val FLAG_HAPTIC_LONG_PRESS = 1 shl 3
    const val FLAG_COMMIT_CUSTOM_POS = 1 shl 4
    const val FLAG_KEEP_TICKING = 1 shl 5
    const val FLAG_TAP_ACTION = 1 shl 6

    // Re-baselined 1.0x constants matching hud_engine.rs 1:1
    const val BASE_PAD_DP = 7.0f
    const val BASE_POD_DP = 35.0f
    const val BASE_POD_CORNER_DP = 13.0f
    const val BASE_ICON_DP = 17.5f
    const val BASE_THUMB_DP = 34.0f
    const val BASE_THUMB_CORNER_DP = 10.5f
    const val BASE_RING_GAP_DP = 2.0f
    const val BASE_POD_GAP_DP = 4.0f
    const val BASE_THUMB_GAP_H_DP = 6.0f
    const val BASE_THUMB_GAP_V_DP = 5.0f
    private const val BASE_URL_CHIP_H_DP = 26.0f
    private const val BASE_URL_CHIP_GAP_DP = 5.0f
    private const val SAFE_MARGIN_DP = 10.0f

    fun packParams(p: HudLayoutParams, out: FloatArray = FloatArray(PARAM_COUNT)): FloatArray {
        out[0] = if (p.isVertical) 1f else 0f
        out[1] = p.scale.coerceIn(UserPreferences.MIN_HUD_SCALE, UserPreferences.MAX_HUD_SCALE)
        out[2] = p.density.coerceIn(0.75f, 6f)
        out[3] = slotToInt(p.slot).toFloat()
        out[4] = if (p.hasActionableUrl) 1f else 0f
        out[5] = p.screenW.coerceAtLeast(1).toFloat()
        out[6] = p.screenH.coerceAtLeast(1).toFloat()
        out[7] = p.safeLeft.toFloat()
        out[8] = p.safeTop.toFloat()
        out[9] = p.safeRight.toFloat()
        out[10] = p.safeBottom.toFloat()
        out[11] = presetToInt(p.preset).toFloat()
        out[12] = if (p.hasCustomPos) 1f else 0f
        out[13] = p.normX.coerceIn(0f, 1f)
        out[14] = p.normY.coerceIn(0f, 1f)
        out[15] = p.auxLabelWidthPx.coerceAtLeast(0f)
        return out
    }

    fun unpackLayout(metrics: FloatArray, rects: FloatArray, rectCount: Int): HudLayout {
        val count = rectCount.coerceIn(0, MAX_ELEMENTS)
        val elements = ArrayList<HudElementRect>(count)
        for (i in 0 until count) {
            val b = i * RECT_STRIDE
            elements.add(
                HudElementRect(
                    actionId = rects[b].roundToInt(),
                    left = rects[b + 1],
                    top = rects[b + 2],
                    right = rects[b + 3],
                    bottom = rects[b + 4],
                    cornerPx = rects[b + 5]
                )
            )
        }
        return HudLayout(
            pillWidthPx = metrics[0],
            pillHeightPx = metrics[1],
            restX = metrics[2],
            restY = metrics[3],
            effectiveScale = metrics[4],
            padPx = metrics[5],
            podSizePx = metrics[6],
            podCornerPx = metrics[7],
            pillCornerPx = metrics[8],
            iconSizePx = metrics[9],
            thumbSizePx = metrics[10],
            thumbCornerPx = metrics[11],
            ringGapPx = metrics[12],
            normX = metrics[14],
            normY = metrics[15],
            elements = elements
        )
    }

    fun computeLayout(params: HudLayoutParams): HudLayout {
        if (AnyShotNative.isLoaded) {
            val flat = packParams(params)
            val metrics = FloatArray(METRICS_COUNT)
            val rects = FloatArray(MAX_ELEMENTS * RECT_STRIDE)
            val count = runCatching {
                AnyShotNative.computeHudLayoutFlat(flat, metrics, rects)
            }.getOrDefault(0)
            if (count > 0 && metrics[0] > 1f && metrics[1] > 1f) {
                return unpackLayout(metrics, rects, count)
            }
        }
        return computeLayoutKotlinFallback(params)
    }

    private fun slotToInt(slot: FloatingBarSlot): Int = when (slot) {
        FloatingBarSlot.MAIN -> 0
        FloatingBarSlot.TIMER -> 1
        FloatingBarSlot.MORE -> 2
        FloatingBarSlot.OCR_RESULT -> 3
        FloatingBarSlot.UNDO_TRASH -> 4
    }

    private fun presetToInt(pos: HudPosition): Int = when (pos) {
        HudPosition.BOTTOM_DOCK -> 0
        HudPosition.TOP_ISLAND -> 1
        HudPosition.RIGHT_VERTICAL -> 2
    }

    private fun slotPods(slot: FloatingBarSlot, isVertical: Boolean): IntArray = when (slot) {
        FloatingBarSlot.MAIN -> intArrayOf(
            ACTION_KEEP, ACTION_TIMER, ACTION_EDIT, ACTION_COPY_IMAGE, ACTION_SHARE, ACTION_DELETE, ACTION_MORE
        )
        FloatingBarSlot.TIMER -> intArrayOf(
            ACTION_TIMER_1M, ACTION_TIMER_5M, ACTION_TIMER_15M, ACTION_TIMER_1H, ACTION_TIMER_24H, ACTION_BACK
        )
        FloatingBarSlot.MORE -> intArrayOf(
            ACTION_CAPTURE_MORE, ACTION_OCR, ACTION_PIN, ACTION_REDACT, ACTION_SHARE_BURN, ACTION_REMINDER, ACTION_BACK
        )
        FloatingBarSlot.OCR_RESULT -> if (isVertical) intArrayOf(ACTION_BACK, ACTION_DELETE)
            else intArrayOf(ACTION_OCR_LABEL, ACTION_DELETE)
        FloatingBarSlot.UNDO_TRASH -> if (isVertical) intArrayOf(ACTION_UNDO_TRASH)
            else intArrayOf(ACTION_DELETED_LABEL, ACTION_UNDO_TRASH)
    }

    private fun measureUnscaled(p: HudLayoutParams, s: Float): Pair<Float, Float> {
        val d = p.density.coerceIn(0.75f, 6f)
        val pad = BASE_PAD_DP * s * d
        val pod = BASE_POD_DP * s * d
        val podGap = BASE_POD_GAP_DP * s * d
        val ringGap = BASE_RING_GAP_DP * d
        val thumbOuter = BASE_THUMB_DP * s * d + ringGap * 2f
        val showUrl = p.hasActionableUrl && p.slot == FloatingBarSlot.MAIN
        val urlH = if (showUrl) BASE_URL_CHIP_GAP_DP * s * d + BASE_URL_CHIP_H_DP * s * d else 0f
        val pods = slotPods(p.slot, p.isVertical)

        return if (p.isVertical) {
            val thumbGap = BASE_THUMB_GAP_V_DP * s * d
            val podsH = if (pods.isEmpty()) 0f else pods.size * pod + (pods.size - 1) * podGap
            val cw = max(thumbOuter, pod)
            val ch = thumbOuter + thumbGap + podsH + urlH
            (cw + pad * 2f) to (ch + pad * 2f)
        } else {
            val thumbGap = BASE_THUMB_GAP_H_DP * s * d
            val rowPodsW = when (p.slot) {
                FloatingBarSlot.OCR_RESULT -> {
                    val lw = p.auxLabelWidthPx.coerceIn(68f * s * d, 160f * s * d)
                    lw + 8f * s * d + 60f * s * d
                }
                FloatingBarSlot.UNDO_TRASH -> 66f * s * d + 8f * s * d + 58f * s * d
                else -> if (pods.isEmpty()) 0f else pods.size * pod + (pods.size - 1) * podGap
            }
            val cw = thumbOuter + thumbGap + rowPodsW
            val ch = max(thumbOuter, pod) + urlH
            (cw + pad * 2f) to (ch + pad * 2f)
        }
    }

    internal fun computeLayoutKotlinFallback(p: HudLayoutParams): HudLayout {
        val d = p.density.coerceIn(0.75f, 6f)
        val requested = p.scale.coerceIn(UserPreferences.MIN_HUD_SCALE, UserPreferences.MAX_HUD_SCALE)
        val safeMargin = (SAFE_MARGIN_DP * d).roundToInt().toFloat()
        val availW = ((p.safeRight - p.safeLeft) - safeMargin * 2f).coerceAtLeast(80f)
        val availH = ((p.safeBottom - p.safeTop) - safeMargin * 2f).coerceAtLeast(80f)

        val (rawW, rawH) = measureUnscaled(p, requested)
        var effScale = requested
        if (rawW > availW || rawH > availH) {
            val f = min(availW / max(rawW, 1f), availH / max(rawH, 1f)).coerceIn(0.35f, 1f)
            effScale = (requested * f).coerceIn(0.45f, requested)
            val (cw, ch) = measureUnscaled(p, effScale)
            if (cw > availW || ch > availH) {
                val f2 = min(availW / max(cw, 1f), availH / max(ch, 1f)).coerceAtMost(1f)
                effScale = (effScale * f2 * 0.995f).coerceIn(0.40f, effScale)
            }
        }

        val pad = BASE_PAD_DP * effScale * d
        val pod = BASE_POD_DP * effScale * d
        val podCorner = BASE_POD_CORNER_DP * effScale * d
        val icon = BASE_ICON_DP * effScale * d
        val thumb = BASE_THUMB_DP * effScale * d
        val thumbCorner = BASE_THUMB_CORNER_DP * effScale * d
        val ringGap = BASE_RING_GAP_DP * d
        val thumbOuter = thumb + ringGap * 2f
        val podGap = BASE_POD_GAP_DP * effScale * d
        val showUrl = p.hasActionableUrl && p.slot == FloatingBarSlot.MAIN
        val urlGap = BASE_URL_CHIP_GAP_DP * effScale * d
        val urlH = BASE_URL_CHIP_H_DP * effScale * d

        val (pwF, phF) = measureUnscaled(p, effScale)
        val pillW = min(ceil(pwF), max(availW, 64f))
        val pillH = min(ceil(phF), max(availH, 56f))
        val pillCorner = min(podCorner + pad, min(pillW, pillH) * 0.5f)

        val elements = ArrayList<HudElementRect>(MAX_ELEMENTS)
        val pods = slotPods(p.slot, p.isVertical)

        if (p.isVertical) {
            val cx = pillW * 0.5f
            var y = pad
            elements.add(HudElementRect(ACTION_THUMBNAIL, cx - thumbOuter * 0.5f, y, cx + thumbOuter * 0.5f, y + thumbOuter, thumbCorner + ringGap))
            y += thumbOuter + BASE_THUMB_GAP_V_DP * effScale * d
            for (act in pods) {
                elements.add(HudElementRect(act, cx - pod * 0.5f, y, cx + pod * 0.5f, y + pod, podCorner))
                y += pod + podGap
            }
            if (showUrl) {
                val cw = max(pillW - pad * 2f, pod)
                val top = pillH - pad - urlH
                elements.add(HudElementRect(ACTION_OPEN_SITE, cx - cw * 0.5f, top, cx + cw * 0.5f, top + urlH, urlH * 0.5f))
            }
        } else {
            val topRowH = max(thumbOuter, pod)
            val rowCy = pad + topRowH * 0.5f
            var x = pad
            elements.add(HudElementRect(ACTION_THUMBNAIL, x, rowCy - thumbOuter * 0.5f, x + thumbOuter, rowCy + thumbOuter * 0.5f, thumbCorner + ringGap))
            x += thumbOuter + BASE_THUMB_GAP_H_DP * effScale * d
            if (p.slot == FloatingBarSlot.OCR_RESULT || p.slot == FloatingBarSlot.UNDO_TRASH) {
                val chipH = max(pod * 0.86f, 28f * d)
                val labelId = if (p.slot == FloatingBarSlot.OCR_RESULT) ACTION_OCR_LABEL else ACTION_DELETED_LABEL
                val btnId = if (p.slot == FloatingBarSlot.OCR_RESULT) ACTION_DELETE else ACTION_UNDO_TRASH
                val btnW = (if (p.slot == FloatingBarSlot.OCR_RESULT) 60f else 58f) * effScale * d
                val gap = 8f * effScale * d
                val availLabel = max(pillW - pad - x - gap - btnW, 48f * d)
                elements.add(HudElementRect(labelId, x, rowCy - chipH * 0.5f, x + availLabel, rowCy + chipH * 0.5f, chipH * 0.5f))
                val bx = x + availLabel + gap
                elements.add(HudElementRect(btnId, bx, rowCy - chipH * 0.5f, min(bx + btnW, pillW - pad), rowCy + chipH * 0.5f, chipH * 0.5f))
            } else {
                for (act in pods) {
                    elements.add(HudElementRect(act, x, rowCy - pod * 0.5f, x + pod, rowCy + pod * 0.5f, podCorner))
                    x += pod + podGap
                }
            }
            if (showUrl) {
                val cw = p.auxLabelWidthPx.coerceIn(92f * effScale * d, max(pillW - pad * 2f, 92f * effScale * d))
                val top = pad + topRowH + urlGap
                val cx = pillW * 0.5f
                elements.add(HudElementRect(ACTION_OPEN_SITE, cx - cw * 0.5f, top, cx + cw * 0.5f, top + urlH, urlH * 0.5f))
            }
        }

        val minX = p.safeLeft + safeMargin
        val maxX = max(p.safeRight - safeMargin - pillW, minX)
        val minY = p.safeTop + safeMargin
        val maxY = max(p.safeBottom - safeMargin - pillH, minY)

        val (restX, restY) = if (p.hasCustomPos) {
            val rx = (minX + p.normX.coerceIn(0f, 1f) * (maxX - minX)).coerceIn(minX, maxX).roundToInt().toFloat()
            val ry = (minY + p.normY.coerceIn(0f, 1f) * (maxY - minY)).coerceIn(minY, maxY).roundToInt().toFloat()
            rx to ry
        } else {
            when (p.preset) {
                HudPosition.BOTTOM_DOCK -> (minX + (maxX - minX) * 0.5f).roundToInt().toFloat() to
                    (maxY - (4f * d).roundToInt()).coerceIn(minY, maxY).roundToInt().toFloat()
                HudPosition.TOP_ISLAND -> (minX + (maxX - minX) * 0.5f).roundToInt().toFloat() to
                    (minY + (4f * d).roundToInt()).coerceIn(minY, maxY).roundToInt().toFloat()
                HudPosition.RIGHT_VERTICAL -> maxX.roundToInt().toFloat() to
                    (minY + (maxY - minY) * 0.58f).coerceIn(minY, maxY).roundToInt().toFloat()
            }
        }

        val normX = ((restX - minX) / max(maxX - minX, 1f)).coerceIn(0f, 1f)
        val normY = ((restY - minY) / max(maxY - minY, 1f)).coerceIn(0f, 1f)

        return HudLayout(
            pillWidthPx = pillW,
            pillHeightPx = pillH,
            restX = restX,
            restY = restY,
            effectiveScale = effScale,
            padPx = pad,
            podSizePx = pod,
            podCornerPx = podCorner,
            pillCornerPx = pillCorner,
            iconSizePx = icon,
            thumbSizePx = thumb,
            thumbCornerPx = thumbCorner,
            ringGapPx = ringGap,
            normX = normX,
            normY = normY,
            elements = elements
        )
    }
}
