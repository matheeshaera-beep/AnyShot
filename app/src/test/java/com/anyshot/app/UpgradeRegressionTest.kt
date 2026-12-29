package com.anyshot.app

import com.anyshot.app.service.ScreenshotPopupSuppressorService
import com.anyshot.app.service.ZeroBatteryEngine
import com.anyshot.app.ui.DashboardViewModel
import com.anyshot.app.ui.components.formatCountdown
import com.anyshot.app.ui.screens.SelectionManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpgradeRegressionTest {

    @Test
    fun computeExpiryTimestamp_usesCurrentTimeRatherThanOldCaptureTime() {
        val capturedTwoHoursAgo = 1_700_000_000_000L
        val now = capturedTwoHoursAgo + 2L * 60L * 60L * 1000L

        val expiry = DashboardViewModel.computeExpiryTimestamp(
            durationMinutes = 15L,
            nowMillis = now
        )

        assertEquals(now + 15L * 60_000L, expiry)
        assertTrue("New expiry must always be in the future relative to now", expiry > now)
    }

    @Test(expected = IllegalArgumentException::class)
    fun computeExpiryTimestamp_rejectsNonPositiveDuration() {
        val now = 1_700_010_000_000L
        DashboardViewModel.computeExpiryTimestamp(0L, now)
    }

    @Test
    fun isIgnoredForegroundPackage_filtersNexusLauncherAndSystemUi() {
        assertTrue(
            ScreenshotPopupSuppressorService.isIgnoredForegroundPackage(
                packageName = "com.google.android.apps.nexuslauncher",
                ownPackageName = "com.anyshot.app"
            )
        )
        assertTrue(
            ScreenshotPopupSuppressorService.isIgnoredForegroundPackage(
                packageName = "com.android.systemui",
                ownPackageName = "com.anyshot.app"
            )
        )
        assertTrue(
            ScreenshotPopupSuppressorService.isIgnoredForegroundPackage(
                packageName = "com.sec.android.app.launcher",
                ownPackageName = "com.anyshot.app"
            )
        )
        assertTrue(
            ScreenshotPopupSuppressorService.isIgnoredForegroundPackage(
                packageName = "com.miui.home",
                ownPackageName = "com.anyshot.app"
            )
        )
        assertTrue(
            ScreenshotPopupSuppressorService.isIgnoredForegroundPackage(
                packageName = "com.custom.oem.home",
                ownPackageName = "com.anyshot.app",
                defaultLauncherPackage = "com.custom.oem.home"
            )
        )
        assertTrue(
            ScreenshotPopupSuppressorService.isIgnoredForegroundPackage(
                packageName = "com.anyshot.app",
                ownPackageName = "com.anyshot.app"
            )
        )
    }

    @Test
    fun isIgnoredForegroundPackage_allowsNormalUserApps() {
        assertFalse(
            ScreenshotPopupSuppressorService.isIgnoredForegroundPackage(
                packageName = "com.whatsapp",
                ownPackageName = "com.anyshot.app",
                defaultLauncherPackage = "com.google.android.apps.nexuslauncher"
            )
        )
        assertFalse(
            ScreenshotPopupSuppressorService.isIgnoredForegroundPackage(
                packageName = "org.mozilla.firefox",
                ownPackageName = "com.anyshot.app",
                defaultLauncherPackage = "com.google.android.apps.nexuslauncher"
            )
        )
    }

    @Test
    fun zeroBatteryEngineHookActionAndAlternatingJobIds() {
        assertEquals(
            "com.anyshot.app.action.HOOK_SCREENSHOT_SAVED",
            ZeroBatteryEngine.ACTION_HOOK_SCREENSHOT_SAVED
        )
        assertEquals("extra_hook_hint_uri", ZeroBatteryEngine.EXTRA_HOOK_HINT_URI)
        assertEquals(4108, ZeroBatteryEngine.alternateTriggerJobId(4107))
        assertEquals(4107, ZeroBatteryEngine.alternateTriggerJobId(4108))
    }

    @Test
    fun formatCountdownNeverShowsZeroSecondsForExpiredOrSubSecondTimers() {
        val now = 1_700_000_000_000L
        assertEquals("Expired", formatCountdown(now - 5_000L, now))
        assertEquals("Expired", formatCountdown(now, now))
        assertEquals("1s", formatCountdown(now + 1L, now))
        assertEquals("1s", formatCountdown(now + 999L, now))
        assertEquals("2s", formatCountdown(now + 1_001L, now))
        assertEquals("1m 05s", formatCountdown(now + 65_000L, now))
    }

    @Test
    fun selectionManagerRetainAllPrunesDeletedOrFilteredIds() {
        val sel = SelectionManager()
        sel.selectAll(listOf(1L, 2L, 3L))
        assertEquals(3, sel.count)

        sel.retainAll(setOf(2L, 99L))
        assertEquals(listOf(2L), sel.selectedIds)
        assertTrue(sel.isSelecting)

        sel.retainAll(emptySet())
        assertFalse(sel.isSelecting)
        assertEquals(0, sel.count)
    }
}
