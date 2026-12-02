package com.anyshot.app

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.lifecycle.lifecycleScope
import com.anyshot.app.service.ZeroBatteryEngine
import com.anyshot.app.service.ScreenshotDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.anyshot.app.ui.DashboardScreen
import com.anyshot.app.ui.DashboardViewModel
import com.anyshot.app.ui.theme.AnyShotTheme

/**
 * Main entry activity supporting Edge-to-Edge, BiometricPrompt, and search/detail deep-links.
 * Display refresh rate follows Android's native adaptive refresh rate automatically.
 */
class MainActivity : FragmentActivity() {

    companion object {
        const val ACTION_SEARCH_VAULT = "com.anyshot.app.action.SEARCH_VAULT"
        const val EXTRA_FOCUS_SEARCH = "extra_focus_search"
        const val EXTRA_OPEN_SCREENSHOT_ID = "extra_open_screenshot_id"
        const val EXTRA_OPEN_REMINDER = "extra_open_reminder"
        const val EXTRA_OPEN_NEW_COLLECTION = "extra_open_new_collection"
    }

    private var pendingFocusSearch by mutableStateOf(false)
    private var pendingOpenScreenshotId by mutableLongStateOf(-1L)
    private var pendingOpenReminder by mutableStateOf(false)
    private var pendingOpenNewCollection by mutableStateOf(false)
    private var resumeSyncJob: Job? = null
    private var lastResumeSyncElapsedMs: Long = 0L

    override fun onResume() {
        super.onResume()
        val now = SystemClock.elapsedRealtime()
        if (resumeSyncJob?.isActive == true || (lastResumeSyncElapsedMs > 0L && now - lastResumeSyncElapsedMs < 45_000L)) {
            return
        }
        lastResumeSyncElapsedMs = now
        val app = application as ScreenshotApplication
        resumeSyncJob = lifecycleScope.launch(Dispatchers.IO) {
            ZeroBatteryEngine.rescheduleAllPendingAlarms(applicationContext, app.repository)
            ScreenshotDetector.importExistingScreenshots(applicationContext, app.repository)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            consumeIntent(intent)
        }

        setContent {
            val viewModel: DashboardViewModel = viewModel()
            val settings by viewModel.settings.collectAsStateWithLifecycle()

            AnyShotTheme(themeMode = settings.themeMode, liquidGlassEnabled = settings.liquidGlassEnabled) {
                DashboardScreen(
                    viewModel = viewModel,
                    initialFocusSearch = pendingFocusSearch,
                    initialOpenScreenshotId = pendingOpenScreenshotId,
                    initialOpenReminder = pendingOpenReminder,
                    initialOpenNewCollection = pendingOpenNewCollection,
                    onConsumeLaunchExtras = {
                        pendingFocusSearch = false
                        pendingOpenScreenshotId = -1L
                        pendingOpenReminder = false
                        pendingOpenNewCollection = false
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeIntent(intent)
    }

    private fun consumeIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.action == ACTION_SEARCH_VAULT || intent.getBooleanExtra(EXTRA_FOCUS_SEARCH, false)) {
            pendingFocusSearch = true
        }
        val shotId = intent.getLongExtra(EXTRA_OPEN_SCREENSHOT_ID, -1L)
        if (shotId > 0L) {
            pendingOpenScreenshotId = shotId
            pendingOpenReminder = intent.getBooleanExtra(EXTRA_OPEN_REMINDER, false)
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_NEW_COLLECTION, false)) {
            pendingOpenNewCollection = true
        }
    }
}
