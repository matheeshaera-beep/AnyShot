package com.anyshot.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.anyshot.app.ui.screens.SupportPreferences
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SupportPreferencesTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun fifthLaunchAndThirtyDayCooldownPersistAcrossInstances() {
        val start = TimeUnit.DAYS.toMillis(100)
        repeat(4) { assertFalse(SupportPreferences(context).recordLaunch(start)) }
        assertTrue(SupportPreferences(context).recordLaunch(start))
        val next = start + TimeUnit.DAYS.toMillis(30)
        assertFalse(SupportPreferences(context).recordLaunch(next - 1))
        assertTrue(SupportPreferences(context).recordLaunch(next))
        assertFalse(SupportPreferences(context).recordLaunch(next))
    }

    @Test
    fun disablingBeforeFirstReminderPersists() {
        SupportPreferences(context).disable()
        repeat(10) {
            assertFalse(SupportPreferences(context).recordLaunch(TimeUnit.DAYS.toMillis(100L * it)))
        }
    }
}
