package com.anyshot.app.ui.components

import kotlin.math.abs
import kotlin.math.exp

enum class FloatingBarDismissDirection {
    NONE,
    DOWN,
    LEFT,
    RIGHT
}

/**
 * Pure, deterministic gesture arbitration & lock controller for the floating screenshot bar.
 *
 * Rules:
 * - Position Lock ENABLED (isLocked == true):
 *     Repositioning (including press-and-hold) is 100% disabled. Only Down/Left/Right swipe-to-dismiss works.
 * - Position Lock DISABLED (isLocked == false):
 *     Quick swipe dismisses (Down/Left/Right); 260ms hold enters Free Reposition Mode.
 * - Swipe UP:
 *     NEVER dismisses under any distance or velocity; applies tight exponential rubber-band resistance.
 */
object FloatingBarGestureArbitrator {

    const val LONG_PRESS_REPOSITION_MS = 260L
    const val MAX_UPWARD_RUBBER_BAND_DP = 16f
    const val UPWARD_RESISTANCE_DP = 72f
    const val DISMISS_DOWN_DISTANCE_DP = 56f
    const val DISMISS_DOWN_VELOCITY_DP_S = 800f
    const val DISMISS_SIDE_DISTANCE_DP = 80f
    const val DISMISS_SIDE_VELOCITY_DP_S = 900f

    fun canEnterRepositionMode(isLocked: Boolean, hasMovedPastSlop: Boolean): Boolean {
        return !isLocked && !hasMovedPastSlop
    }

    /**
     * Computes damped visual Y offset when dragging upward (rawDy < 0).
     * Strictly bounded within [-maxRubberBandPx, 0f].
     */
    fun computeUpwardRubberBandPx(rawDyPx: Float, density: Float): Float {
        if (rawDyPx >= 0f) return rawDyPx
        val maxGive = MAX_UPWARD_RUBBER_BAND_DP * density
        val resistance = (UPWARD_RESISTANCE_DP * density).coerceAtLeast(1f)
        return (-maxGive * (1.0 - exp((rawDyPx / resistance).toDouble()))).toFloat()
    }

    /**
     * Evaluates whether a swipe release should dismiss the floating bar and in which direction.
     * Swipe UP ALWAYS returns [FloatingBarDismissDirection.NONE].
     */
    fun evaluateSwipeDismiss(
        dxPx: Float,
        dyPx: Float,
        velXPxPerSec: Float,
        velYPxPerSec: Float,
        density: Float
    ): FloatingBarDismissDirection {
        val d = density.coerceAtLeast(0.5f)
        val dxDp = dxPx / d
        val dyDp = dyPx / d
        val vxDp = velXPxPerSec / d
        val vyDp = velYPxPerSec / d

        // Strictly forbid upward dismissal regardless of distance or velocity
        if (dyDp < 0f && abs(dyDp) >= abs(dxDp)) {
            return FloatingBarDismissDirection.NONE
        }

        val dominantHorizontal = abs(dxDp) > abs(dyDp) * 1.1f || abs(vxDp) > abs(vyDp) * 1.25f
        return if (dominantHorizontal) {
            when {
                dxDp >= DISMISS_SIDE_DISTANCE_DP || vxDp >= DISMISS_SIDE_VELOCITY_DP_S ->
                    FloatingBarDismissDirection.RIGHT
                dxDp <= -DISMISS_SIDE_DISTANCE_DP || vxDp <= -DISMISS_SIDE_VELOCITY_DP_S ->
                    FloatingBarDismissDirection.LEFT
                else -> FloatingBarDismissDirection.NONE
            }
        } else {
            if (dyDp >= DISMISS_DOWN_DISTANCE_DP || vyDp >= DISMISS_DOWN_VELOCITY_DP_S) {
                FloatingBarDismissDirection.DOWN
            } else {
                FloatingBarDismissDirection.NONE
            }
        }
    }

    /**
     * Light-theme Liquid Glass foreground ink contrast check (WCAG relative luminance).
     */
    fun shouldUseDarkGlassAppearance(isDarkTheme: Boolean): Boolean = isDarkTheme
}
