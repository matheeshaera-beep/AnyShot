package com.anyshot.app

import com.anyshot.app.service.ScreenshotPopupPolicy
import com.anyshot.app.service.ScreenshotPopupPolicy.Target
import com.anyshot.app.service.PreviewBackGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenshotPopupPolicyTest {
    private val system = "com.android.systemui"

    @Test fun distinguishesCloseButtonFromPreviewAndShare() {
        assertEquals(Target.CLOSE, ScreenshotPopupPolicy.classify(system, "$system:id/screenshot_dismiss_button", null))
        assertEquals(Target.PREVIEW, ScreenshotPopupPolicy.classify(system, "$system:id/screenshot_preview", null))
        assertEquals(Target.IGNORE, ScreenshotPopupPolicy.classify(system, "$system:id/screenshot_share", "Share screenshot"))
    }

    @Test fun ignoresOtherAppsAndEmbeddedNotificationContent() {
        val other = "org.example.screenshot"
        assertEquals(Target.IGNORE, ScreenshotPopupPolicy.classify(other, "$other:id/screenshot_dismiss", "Dismiss screenshot"))
        assertEquals(Target.IGNORE, ScreenshotPopupPolicy.classify(system, "$other:id/screenshot_dismiss", "Dismiss screenshot"))
    }

    @Test fun ignoresGenericSystemControls() {
        for (id in listOf("dismiss", "dismiss_button", "cancel", "close_button", "shelf", "screenshot_settings")) {
            assertEquals(Target.IGNORE, ScreenshotPopupPolicy.classify(system, "$system:id/$id", "Close"))
        }
    }

    @Test fun supportsExplicitOemScreenshotActionWithoutResourceId() {
        assertEquals(Target.CLOSE, ScreenshotPopupPolicy.classify("com.miui.screenshot", null, "Dismiss screenshot"))
        assertEquals(Target.IGNORE, ScreenshotPopupPolicy.classify(system, null, "Screenshot saved"))
    }

    @Test fun backRequiresNewFocusedActiveWindowAndCanOnlyRunOnce() {
        val guard = PreviewBackGuard()
        assertFalse(guard.claim(5, 100, true, true))
        guard.added(5, 100)
        assertFalse(guard.claim(6, 101, true, true))
        assertFalse(guard.claim(5, 102, false, true))
        assertFalse(guard.claim(5, 103, true, false))
        assertTrue(guard.claim(5, 104, true, true))
        assertFalse(guard.claim(5, 105, true, true))
    }

    @Test fun staleOrRemovedWindowCannotTriggerBack() {
        val guard = PreviewBackGuard()
        guard.added(1, 100)
        guard.added(2, 120)
        guard.removed(2)
        assertFalse(guard.claim(2, 150, true, true))
        assertFalse(guard.claim(1, 99, true, true))
        assertFalse(guard.claim(1, 601, true, true))
    }

    @Test fun systemUiAndFreshGuardPreventIdleWindowWalks() {
        assertTrue(ScreenshotPopupPolicy.isSystemUi("com.android.systemui"))
        assertFalse(ScreenshotPopupPolicy.isSystemUi("com.samsung.android.app.smartcapture"))

        val guard = PreviewBackGuard()
        assertFalse(guard.hasFresh(100))
        guard.added(7, 100)
        assertTrue(guard.hasFresh(350))
        assertFalse(guard.hasFresh(601))
    }
}
