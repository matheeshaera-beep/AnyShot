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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.ScreenshotEntity
import com.example.service.ScreenshotPopupSuppressorService
import com.example.ui.components.ApertureEngineDeck
import com.example.ui.components.AsymmetricTelemetryBento
import com.example.ui.components.FloatingInstrumentDock
import com.example.ui.components.ScreenshotLightboxDialog
import com.example.ui.components.SideInstrumentRail
import com.example.ui.components.ZenithPulsingDot
import com.example.ui.components.ZenithSprings
import com.example.ui.components.darkroomCanvasBackground
import com.example.ui.components.zenithBounceClickable
import com.example.ui.components.zenithTabTransition
import com.example.ui.screens.ControlCenterSection
import com.example.ui.screens.PermissionsBannerCard
import com.example.ui.screens.telemetryStreamSection
import com.example.ui.screens.vaultContactSheetSection
import com.example.ui.theme.DarkroomTheme
import kotlinx.coroutines.delay

@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val extended = DarkroomTheme.colors

    val isEngineActive by viewModel.isEngineActive.collectAsStateWithLifecycle()
    val settings by viewModel.userSettings.collectAsStateWithLifecycle()
    val currentTab by viewModel.currentTab.collectAsStateWithLifecycle()
    val vaultFilter by viewModel.vaultFilter.collectAsStateWithLifecycle()
    val logFilter by viewModel.logFilter.collectAsStateWithLifecycle()
    val filteredScreenshots by viewModel.filteredScreenshots.collectAsStateWithLifecycle()
    val filteredLogs by viewModel.filteredLogs.collectAsStateWithLifecycle()
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val hasActiveCountdowns by viewModel.hasActiveCountdowns.collectAsStateWithLifecycle()

    // Single shared 1-second clock that sleeps completely when no timers are armed
    val nowMillis by produceState(
        initialValue = System.currentTimeMillis(),
        key1 = hasActiveCountdowns
    ) {
        value = System.currentTimeMillis()
        while (hasActiveCountdowns) {
            delay(1000L)
            value = System.currentTimeMillis()
        }
    }

    BackHandler(enabled = currentTab != 0) {
        viewModel.setTab(0)
    }

    var inspectingFrame by remember { mutableStateOf<ScreenshotEntity?>(null) }

    var hasMediaReadPermission by remember { mutableStateOf(false) }
    var hasOverlayPermission by remember { mutableStateOf(false) }
    var hasAllFilesPermission by remember { mutableStateOf(false) }
    var hasNotificationPermission by remember { mutableStateOf(false) }
    var hasPopupSuppressorEnabled by remember { mutableStateOf(false) }

    fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun refreshPermissions() {
        hasMediaReadPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_IMAGES
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }

        hasOverlayPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else {
            true
        }

        hasAllFilesPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }

        hasNotificationPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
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
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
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
            .darkroomCanvasBackground(
                dotColor = extended.gridDot,
                glowColor = extended.signalVermilion,
                isLive = isEngineActive
            )
    ) {
        val isWideScreen = maxWidth >= 680.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (isWideScreen) {
                SideInstrumentRail(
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
                        .widthIn(max = 760.dp)
                ) {
                    DarkroomTopHeader(
                        isEngineActive = isEngineActive,
                        isDark = extended.isDark,
                        hapticsEnabled = settings.hapticsEnabled,
                        onToggleTheme = viewModel::cycleThemeMode
                    )

                    // Zenith-inspired fluid directional tab transition across screens
                    AnimatedContent(
                        targetState = currentTab,
                        transitionSpec = {
                            zenithTabTransition(forward = targetState > initialState)
                        },
                        label = "zenith_tab_content",
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) { tab ->
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 6.dp,
                                bottom = if (isWideScreen) 28.dp else 112.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            if (tab == 0) {
                                item(key = "engine_deck") {
                                    ApertureEngineDeck(
                                        isEngineActive = isEngineActive,
                                        engineMode = settings.engineMode,
                                        defaultAutoDeleteMinutes = settings.defaultAutoDeleteMinutes,
                                        pendingCount = stats.pendingDeletions,
                                        hasRequiredPermissions = hasMediaReadPermission && hasOverlayPermission && hasAllFilesPermission,
                                        hapticsEnabled = settings.hapticsEnabled,
                                        onToggleService = {
                                            if (isEngineActive) {
                                                viewModel.stopMonitoring(context)
                                            } else {
                                                viewModel.startMonitoring(context)
                                            }
                                        }
                                    )
                                }

                                if (!hasMediaReadPermission || !hasOverlayPermission || !hasAllFilesPermission || !hasNotificationPermission || !hasPopupSuppressorEnabled) {
                                    item(key = "permissions_matrix") {
                                        PermissionsBannerCard(
                                            hasMediaReadPermission = hasMediaReadPermission,
                                            hasOverlayPermission = hasOverlayPermission,
                                            hasAllFilesPermission = hasAllFilesPermission,
                                            hasNotificationPermission = hasNotificationPermission,
                                            hasPopupSuppressorEnabled = hasPopupSuppressorEnabled,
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
                                                    val intent = Intent(
                                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                        Uri.parse("package:${context.packageName}")
                                                    )
                                                    context.startActivity(intent)
                                                }
                                            },
                                            onRequestAllFiles = {
                                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                                    val intent = Intent(
                                                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                                        Uri.parse("package:${context.packageName}")
                                                    )
                                                    context.startActivity(intent)
                                                } else {
                                                    requestPermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                                }
                                            },
                                            onRequestPopupSuppressor = { openAccessibilitySettings() }
                                        )
                                    }
                                }

                                item(key = "telemetry_bento") {
                                    AsymmetricTelemetryBento(stats = stats)
                                }

                                vaultContactSheetSection(
                                    screenshots = filteredScreenshots,
                                    activeFilter = vaultFilter,
                                    pendingCount = stats.pendingDeletions,
                                    nowMillis = nowMillis,
                                    hapticsEnabled = settings.hapticsEnabled,
                                    onSelectFilter = viewModel::setVaultFilter,
                                    onKeepAllPending = { viewModel.keepAllPending(context) },
                                    onSimulateCapture = { viewModel.insertMockScreenshotForTesting(context) },
                                    onInspectFrame = { inspectingFrame = it },
                                    onKeepForever = { id -> viewModel.keepScreenshotForever(context, id) },
                                    onDeleteImmediately = { frame -> viewModel.deleteScreenshotImmediately(context, frame) },
                                    onReschedule = { frame, minutes ->
                                        viewModel.scheduleDeletion(context, frame.id, frame.fileName, minutes)
                                    },
                                    onShare = { frame -> viewModel.shareScreenshot(context, frame) },
                                    onEdit = { frame -> viewModel.editScreenshot(context, frame) },
                                    onCopy = { frame -> viewModel.copyScreenshot(context, frame) }
                                )
                            } else if (tab == 1) {
                                telemetryStreamSection(
                                    logs = filteredLogs,
                                    activeFilter = logFilter,
                                    hapticsEnabled = settings.hapticsEnabled,
                                    onSelectFilter = viewModel::setLogFilter,
                                    onClearLogs = viewModel::clearLogs
                                )
                            } else {
                                item(key = "control_center") {
                                    ControlCenterSection(
                                        settings = settings,
                                        hasOverlayPermission = hasOverlayPermission,
                                        hasPopupSuppressorEnabled = hasPopupSuppressorEnabled,
                                        onSelectEngineMode = { mode -> viewModel.setEngineMode(context, mode) },
                                        onSelectHudPosition = viewModel::setHudPosition,
                                        onToggleSuppressSystemPopup = viewModel::setSuppressSystemPopup,
                                        onOpenAccessibilitySettings = { openAccessibilitySettings() },
                                        onSelectDefaultMinutes = viewModel::setDefaultAutoDeleteMinutes,
                                        onToggleOverlay = viewModel::setOverlayEnabled,
                                        onToggleHaptics = viewModel::setHapticsEnabled,
                                        onSelectThemeMode = viewModel::setThemeMode,
                                        onSimulateScreenshot = { viewModel.insertMockScreenshotForTesting(context) },
                                        onPreviewHud = { viewModel.previewOverlayHud(context) },
                                        onClearDatabase = { viewModel.clearDatabase(context) }
                                    )
                                }
                            }
                        }
                    }
                }

                if (!isWideScreen) {
                    FloatingInstrumentDock(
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
private fun DarkroomTopHeader(
    isEngineActive: Boolean,
    isDark: Boolean,
    hapticsEnabled: Boolean,
    onToggleTheme: () -> Unit
) {
    val extended = DarkroomTheme.colors
    val pillBg by animateColorAsState(
        targetValue = if (isEngineActive) extended.signalVermilionBg else MaterialTheme.colorScheme.surface,
        animationSpec = ZenithSprings.ColorSmooth,
        label = "header_pill_bg"
    )
    val pillBorder by animateColorAsState(
        targetValue = if (isEngineActive) extended.signalVermilion.copy(alpha = 0.5f) else extended.hairline,
        animationSpec = ZenithSprings.ColorSmooth,
        label = "header_pill_border"
    )
    val pillText by animateColorAsState(
        targetValue = if (isEngineActive) extended.signalVermilion else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = ZenithSprings.ColorSmooth,
        label = "header_pill_text"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(extended.signalVermilion)
                    .border(1.dp, extended.signalVermilion, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Camera,
                    contentDescription = "Screenshot Manager",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(21.dp)
                )
            }
            Column {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = stringResource(R.string.app_subtitle),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = pillBg,
                border = BorderStroke(1.dp, pillBorder)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    ZenithPulsingDot(
                        color = if (isEngineActive) extended.signalVermilion else MaterialTheme.colorScheme.outline,
                        isLive = isEngineActive,
                        size = 6.dp
                    )
                    AnimatedContent(
                        targetState = isEngineActive,
                        transitionSpec = {
                            (scaleIn(ZenithSprings.FloatBouncy, initialScale = 0.8f) + fadeIn(ZenithSprings.FloatGentle)) togetherWith
                                (scaleOut(ZenithSprings.FloatGentle, targetScale = 0.8f) + fadeOut(ZenithSprings.FloatGentle))
                        },
                        label = "header_status_label"
                    ) { active ->
                        Text(
                            text = if (active) "ARMED" else "OFF",
                            style = MaterialTheme.typography.labelSmall,
                            color = pillText
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .defaultMinSize(48.dp, 48.dp)
                    .size(48.dp)
                    .zenithBounceClickable(
                        pressedScale = 0.86f,
                        hapticEnabled = hapticsEnabled,
                        onClick = onToggleTheme
                    )
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, extended.hairline, CircleShape)
                    .testTag("theme_quick_toggle"),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = isDark,
                    transitionSpec = {
                        (scaleIn(ZenithSprings.FloatBouncy, initialScale = 0.55f) + fadeIn(ZenithSprings.FloatGentle)) togetherWith
                            (scaleOut(ZenithSprings.FloatGentle, targetScale = 0.55f) + fadeOut(ZenithSprings.FloatGentle))
                    },
                    label = "theme_icon_morph"
                ) { dark ->
                    Icon(
                        imageVector = if (dark) Icons.Default.LightMode else Icons.Default.DarkMode,
                        contentDescription = "Switch Theme Mode",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}
