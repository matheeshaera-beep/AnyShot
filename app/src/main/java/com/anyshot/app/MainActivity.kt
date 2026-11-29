package com.anyshot.app

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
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
 * Extends FragmentActivity (required for androidx.biometric.BiometricPrompt) with Edge-to-Edge,
 * widget search deep-linking, reminder notification deep-linking, and adaptive refresh-rate control.
 */
class MainActivity : FragmentActivity() {

    companion object {
        const val ACTION_SEARCH_VAULT = "com.anyshot.app.action.SEARCH_VAULT"
        const val EXTRA_FOCUS_SEARCH = "extra_focus_search"
        const val EXTRA_OPEN_SCREENSHOT_ID = "extra_open_screenshot_id"
        const val EXTRA_OPEN_NEW_COLLECTION = "extra_open_new_collection"
    }

    private var pendingFocusSearch by mutableStateOf(false)
    private var pendingOpenScreenshotId by mutableLongStateOf(-1L)
    private var pendingOpenNewCollection by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        consumeIntent(intent)

        setContent {
            val viewModel: DashboardViewModel = viewModel()
            val settings by viewModel.settings.collectAsStateWithLifecycle()

            LaunchedEffect(settings.maxRefreshRateEnabled) {
                applyPreferredRefreshRate(settings.maxRefreshRateEnabled)
            }

            AnyShotTheme(themeMode = settings.themeMode) {
                DashboardScreen(
                    viewModel = viewModel,
                    initialFocusSearch = pendingFocusSearch,
                    initialOpenScreenshotId = pendingOpenScreenshotId,
                    initialOpenNewCollection = pendingOpenNewCollection,
                    onConsumeLaunchExtras = {
                        pendingFocusSearch = false
                        pendingOpenScreenshotId = -1L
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
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_NEW_COLLECTION, false)) {
            pendingOpenNewCollection = true
        }
    }

    private fun applyPreferredRefreshRate(enableMax: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val activeDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display
        } else {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay
        } ?: return

        val attrs = window.attributes
        val currentMode = activeDisplay.mode
        if (enableMax) {
            val bestMode = activeDisplay.supportedModes
                .filter {
                    it.physicalWidth == currentMode.physicalWidth &&
                        it.physicalHeight == currentMode.physicalHeight
                }
                .maxByOrNull { it.refreshRate }
                ?: activeDisplay.supportedModes.maxByOrNull { it.refreshRate }
            if (bestMode != null && attrs.preferredDisplayModeId != bestMode.modeId) {
                attrs.preferredDisplayModeId = bestMode.modeId
                attrs.preferredRefreshRate = bestMode.refreshRate
                window.attributes = attrs
            }
        } else if (attrs.preferredDisplayModeId != 0 || attrs.preferredRefreshRate != 60f) {
            attrs.preferredDisplayModeId = 0
            attrs.preferredRefreshRate = 60f
            window.attributes = attrs
        }
    }
}
