package com.anyshot.app

import com.anyshot.app.ui.screens.PermissionHealthStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionHealthStatusTest {
    private val core = PermissionHealthStatus(
        hasMediaAccess = true,
        hasOverlayAccess = true,
        hasAccessibilityAccess = true,
        hasNotificationsAccess = false,
        hasUnrestrictedBattery = false
    )

    @Test fun setupRequiresAccessibilityEvenWithAllOtherAccess() {
        val missingAccessibility = core.copy(
            hasAccessibilityAccess = false,
            hasNotificationsAccess = true,
            hasAllFilesAccess = true,
            hasUnrestrictedBattery = true
        )
        assertFalse(missingAccessibility.allCoreReady)
        assertTrue(missingAccessibility.copy(hasAccessibilityAccess = true).allCoreReady)
    }

    @Test fun setupStillRequiresMediaAndOverlayButNotOptionalPermissions() {
        assertTrue(core.allCoreReady)
        assertFalse(core.copy(hasMediaAccess = false).allCoreReady)
        assertFalse(core.copy(hasOverlayAccess = false).allCoreReady)
    }
}
