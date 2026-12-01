package com.anyshot.app

import com.anyshot.app.ui.components.FloatingBarDismissDirection
import com.anyshot.app.ui.components.FloatingBarGestureArbitrator
import com.anyshot.app.ui.components.ThumbnailCountdownState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingBarArchitectureTest {

    @Test
    fun positionLockBlocksRepositioningWhileUnlockedAllowsIt() {
        assertFalse(FloatingBarGestureArbitrator.canEnterRepositionMode(isLocked = true, hasMovedPastSlop = false))
        assertFalse(FloatingBarGestureArbitrator.canEnterRepositionMode(isLocked = true, hasMovedPastSlop = true))
        assertTrue(FloatingBarGestureArbitrator.canEnterRepositionMode(isLocked = false, hasMovedPastSlop = false))
        assertFalse(FloatingBarGestureArbitrator.canEnterRepositionMode(isLocked = false, hasMovedPastSlop = true))
    }

    @Test
    fun swipeUpNeverDismissesRegardlessOfDistanceOrVelocity() {
        val density = 3f
        assertEquals(
            FloatingBarDismissDirection.NONE,
            FloatingBarGestureArbitrator.evaluateSwipeDismiss(
                dxPx = 0f,
                dyPx = -600f,
                velXPxPerSec = 0f,
                velYPxPerSec = -5000f,
                density = density
            )
        )
        val rubber = FloatingBarGestureArbitrator.computeUpwardRubberBandPx(-500f, density)
        assertTrue(rubber < 0f)
        assertTrue(rubber >= -FloatingBarGestureArbitrator.MAX_UPWARD_RUBBER_BAND_DP * density)
    }

    @Test
    fun swipeDownLeftRightDismissCleanly() {
        val density = 3f
        assertEquals(
            FloatingBarDismissDirection.DOWN,
            FloatingBarGestureArbitrator.evaluateSwipeDismiss(0f, 200f, 0f, 1200f, density)
        )
        assertEquals(
            FloatingBarDismissDirection.LEFT,
            FloatingBarGestureArbitrator.evaluateSwipeDismiss(-300f, 10f, -1800f, 0f, density)
        )
        assertEquals(
            FloatingBarDismissDirection.RIGHT,
            FloatingBarGestureArbitrator.evaluateSwipeDismiss(300f, 10f, 1800f, 0f, density)
        )
    }

    @Test
    fun thumbnailCountdownStateTransitionsCleanly() {
        val fresh = ThumbnailCountdownState(progress = 1f, isPaused = false, isManual = false)
        assertFalse(fresh.isWarningPhase)
        val ending = fresh.copy(progress = 0.15f)
        assertTrue(ending.isWarningPhase)
        val manual = fresh.copy(progress = 0.10f, isManual = true)
        assertFalse(manual.isWarningPhase)
    }

    @Test
    fun lightThemeLiquidGlassNeverFlipsToDarkGlass() {
        assertFalse(FloatingBarGestureArbitrator.shouldUseDarkGlassAppearance(isDarkTheme = false))
        assertTrue(FloatingBarGestureArbitrator.shouldUseDarkGlassAppearance(isDarkTheme = true))
    }
}
