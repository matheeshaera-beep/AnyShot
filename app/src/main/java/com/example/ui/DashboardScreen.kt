package com.example.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.ScreenshotEntity
import com.example.service.ScreenshotPopupSuppressorService
import com.example.ui.components.AdaptiveNavRail
import com.example.ui.components.FloatingNavDock
import com.example.ui.components.MonitorHeroCard
import com.example.ui.components.ScreenshotLightboxDialog
import com.example.ui.screens.PermissionsBannerCard
import com.example.ui.screens.SettingsScreenSection
import com.example.ui.screens.screenshotFeedSection

@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val isEngineActive by viewModel.isEngineActive.collectAsStateWithLifecycle()
    val settings by viewModel.userSettings.collectAsStateWithLifecycle()
    val currentTab by viewModel.currentTab.collectAsStateWithLifecycle()
    val vaultFilter by viewModel.vaultFilter.collectAsStateWithLifecycle()
    val screenshotFeed by viewModel.screenshotFeed.collectAsStateWithLifecycle()
    val stats by viewModel.stats.collectAsStateWithLifecycle()

    // Hoist list states outside tab transition so scroll position persists with zero jump
    val homeListState = rememberLazyListState()
    val settingsListState = rememberLazyListState()

    BackHandler(enabled = currentTab != 0) {
        viewModel.setTab(0)
    }

    var inspectingFrame by remember { mutableStateOf<ScreenshotEntity?>(null) }

    var hasMediaReadPermission by remember { mutableStateOf(false) }
    var hasOverlayPermission by remember { mutableStateOf(false) }
    var hasAllFilesPermission by remember { mutableStateOf(false) }
    var hasNotificationPermission by remember { mutableStateOf(false) }
    var hasPopupSuppressorEnabled by remember { mutableStateOf(false) }

    val openAccessibilitySettings = remember(context) {
        {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(intent) }
            Unit
        }
    }

    fun refreshPermissions() {
        hasMediaReadPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }

        hasOverlayPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)

        hasAllFilesPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }

        hasNotificationPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        hasPopupSuppressorEnabled = ScreenshotPopupSuppressorService.isEnabledInSettings(context)
        viewModel.refreshEngineState(context)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val requestPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        refreshPermissions()
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        val isWideScreen = maxWidth >= 680.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (isWideScreen) {
                AdaptiveNavRail(
                    selectedIndex = currentTab,
                    pendingCount = stats.pendingDeletions,
                    hapticsEnabled = settings.hapticsEnabled,
                    onSelect = viewModel::setTab
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 720.dp)
                ) {
                    NativeTopHeader(
                        title = if (currentTab == 0) stringResource(R.string.app_name) else stringResource(R.string.nav_settings)
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        if (currentTab == 0) {
                            LazyColumn(
                                state = homeListState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 4.dp,
                                    bottom = if (isWideScreen) 28.dp else 108.dp
                                ),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                item(key = "hero_card", contentType = "hero") {
                                    MonitorHeroCard(
                                        isEngineActive = isEngineActive,
                                        engineMode = settings.engineMode,
                                        defaultAutoDeleteMinutes = settings.defaultAutoDeleteMinutes,
                                        stats = stats,
                                        hapticsEnabled = settings.hapticsEnabled,
                                        onToggleService = {
                                            if (isEngineActive) viewModel.stopMonitoring(context)
                                            else viewModel.startMonitoring(context)
                                        }
                                    )
                                }

                                val needPopupSuppressor = !settings.hudPosition.isVertical && settings.suppressSystemPopup
                                if (!hasMediaReadPermission || !hasOverlayPermission || !hasAllFilesPermission || !hasNotificationPermission || (needPopupSuppressor && !hasPopupSuppressorEnabled)) {
                                    item(key = "permissions_card", contentType = "permissions") {
                                        PermissionsBannerCard(
                                            hasMediaReadPermission = hasMediaReadPermission,
                                            hasOverlayPermission = hasOverlayPermission,
                                            hasAllFilesPermission = hasAllFilesPermission,
                                            hasNotificationPermission = hasNotificationPermission,
                                            hasPopupSuppressorEnabled = hasPopupSuppressorEnabled,
                                            requirePopupSuppressor = needPopupSuppressor,
                                            onRequestMediaRead = {
                                                val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                    Manifest.permission.READ_MEDIA_IMAGES
                                                } else {
                                                    Manifest.permission.READ_EXTERNAL_STORAGE
                                                }
                                                requestPermissionLauncher.launch(perm)
                                            },
                                            onRequestNotification = {
                                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                    requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                                }
                                            },
                                            onRequestOverlay = {
                                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                                    context.startActivity(
                                                        Intent(
                                                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                            Uri.parse("package:${context.packageName}")
                                                        )
                                                    )
                                                }
                                            },
                                            onRequestAllFiles = {
                                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                                    context.startActivity(
                                                        Intent(
                                                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                                            Uri.parse("package:${context.packageName}")
                                                        )
                                                    )
                                                } else {
                                                    requestPermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                                }
                                            },
                                            onRequestPopupSuppressor = openAccessibilitySettings
                                        )
                                    }
                                }

                                screenshotFeedSection(
                                    feed = screenshotFeed,
                                    activeFilter = vaultFilter,
                                    pendingCount = stats.pendingDeletions,
                                    hapticsEnabled = settings.hapticsEnabled,
                                    onSelectFilter = viewModel::setVaultFilter,
                                    onKeepAllPending = { viewModel.keepAllPending(context) },
                                    onInspectFrame = { inspectingFrame = it },
                                    onKeepForever = { id -> viewModel.keepScreenshotForever(context, id) },
                                    onDeleteImmediately = { frame -> viewModel.deleteScreenshotImmediately(context, frame) },
                                    onReschedule = { frame, minutes -> viewModel.scheduleDeletion(context, frame.id, minutes) },
                                    onShare = { frame -> viewModel.shareScreenshot(context, frame) },
                                    onEdit = { frame -> viewModel.editScreenshot(context, frame) },
                                    onCopy = { frame -> viewModel.copyScreenshot(context, frame) }
                                )
                            }
                        } else {
                            LazyColumn(
                                state = settingsListState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 4.dp,
                                    bottom = if (isWideScreen) 28.dp else 108.dp
                                ),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                item(key = "settings_section", contentType = "settings") {
                                    SettingsScreenSection(
                                        settings = settings,
                                        hasOverlayPermission = hasOverlayPermission,
                                        hasPopupSuppressorEnabled = hasPopupSuppressorEnabled,
                                        onSelectEngineMode = { mode -> viewModel.setEngineMode(context, mode) },
                                        onSelectHudPosition = viewModel::setHudPosition,
                                        onToggleSuppressSystemPopup = viewModel::setSuppressSystemPopup,
                                        onOpenAccessibilitySettings = openAccessibilitySettings,
                                        onSelectDefaultMinutes = viewModel::setDefaultAutoDeleteMinutes,
                                        onToggleOverlay = viewModel::setOverlayEnabled,
                                        onToggleHaptics = viewModel::setHapticsEnabled,
                                        onSelectThemeMode = viewModel::setThemeMode,
                                        onPreviewHud = { viewModel.previewOverlayHud(context) },
                                        onClearDatabase = { viewModel.clearDatabase(context) }
                                    )
                                }
                            }
                        }
                    }
                }

                if (!isWideScreen) {
                    FloatingNavDock(
                        selectedIndex = currentTab,
                        pendingCount = stats.pendingDeletions,
                        hapticsEnabled = settings.hapticsEnabled,
                        onSelect = viewModel::setTab,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }
    }

    inspectingFrame?.let { frame ->
        ScreenshotLightboxDialog(
            screenshot = frame,
            hapticsEnabled = settings.hapticsEnabled,
            onDismiss = { inspectingFrame = null },
            onKeepForever = { viewModel.keepScreenshotForever(context, frame.id) },
            onPurgeNow = { viewModel.deleteScreenshotImmediately(context, frame) },
            onShare = { viewModel.shareScreenshot(context, frame) },
            onEdit = { viewModel.editScreenshot(context, frame) },
            onCopy = { viewModel.copyScreenshot(context, frame) }
        )
    }
}

@Composable
private fun NativeTopHeader(title: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground
        )
    }
}
