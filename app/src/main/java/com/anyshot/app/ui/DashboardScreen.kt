package com.anyshot.app.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anyshot.app.ui.components.AdaptiveNavRail
import com.anyshot.app.ui.components.AppTab
import com.anyshot.app.ui.components.FloatingNavDock
import com.anyshot.app.ui.components.ZenithSprings
import com.anyshot.app.ui.screens.ControlCenterScreen
import com.anyshot.app.ui.screens.PermissionHealthStatus
import com.anyshot.app.ui.screens.RulesScreen
import com.anyshot.app.ui.screens.ScreenshotDetailModal
import com.anyshot.app.ui.screens.VaultScreen

@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    initialFocusSearch: Boolean = false,
    initialOpenScreenshotId: Long = -1L,
    initialOpenNewCollection: Boolean = false,
    onConsumeLaunchExtras: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val pendingConfirmation by viewModel.pendingMediaConfirmation.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableStateOf(AppTab.VAULT) }
    var activeDetailId by remember { mutableStateOf<Long?>(null) }
    var isPrivateUnlocked by remember { mutableStateOf(false) }
    var focusSearchTrigger by remember { mutableIntStateOf(0) }
    var openNewCollectionTrigger by remember { mutableIntStateOf(0) }
    var permissionRefreshTick by remember { mutableIntStateOf(0) }

    val snackbarHostState = remember { SnackbarHostState() }

    // Back gesture from secondary tabs returns to Vault
    BackHandler(enabled = selectedTab != AppTab.VAULT) {
        selectedTab = AppTab.VAULT
    }

    LaunchedEffect(initialFocusSearch, initialOpenScreenshotId, initialOpenNewCollection) {
        if (initialFocusSearch) {
            selectedTab = AppTab.VAULT
            focusSearchTrigger++
            onConsumeLaunchExtras()
        }
        if (initialOpenScreenshotId > 0L) {
            selectedTab = AppTab.VAULT
            activeDetailId = initialOpenScreenshotId
            onConsumeLaunchExtras()
        }
        if (initialOpenNewCollection) {
            selectedTab = AppTab.VAULT
            openNewCollectionTrigger++
            onConsumeLaunchExtras()
        }
    }

    LaunchedEffect(statusBanner) {
        val msg = statusBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusBanner()
        }
    }

    // Play-Safe Android 11+ MediaStore Trash/Delete confirmation launcher
    val mediaConfirmLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onMediaConfirmationResult(result.resultCode == Activity.RESULT_OK)
    }

    LaunchedEffect(pendingConfirmation) {
        val req = pendingConfirmation ?: return@LaunchedEffect
        runCatching {
            mediaConfirmLauncher.launch(IntentSenderRequest.Builder(req.intentSender).build())
        }.onFailure {
            viewModel.onMediaConfirmationResult(false)
        }
    }

    // Runtime Permissions Launchers
    val mediaPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        permissionRefreshTick++
        viewModel.refreshSystemState()
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        permissionRefreshTick++
    }

    // Offline ZIP Backup / Restore & SAF Local Folder Sync Launchers
    val exportZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) viewModel.exportZipBackup(uri)
    }

    val restoreZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.restoreZipBackup(uri)
    }

    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) viewModel.setSafSyncFolder(uri)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissionRefreshTick++
                viewModel.refreshSystemState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissions = remember(permissionRefreshTick, uiState.isSuppressorEnabled, uiState.hasSilentStorageAccess) {
        checkPermissionHealth(context, uiState.hasSilentStorageAccess, uiState.isSuppressorEnabled)
    }

    fun requestMediaPermissions() {
        val perms = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.READ_MEDIA_IMAGES)
            } else {
                add(Manifest.permission.READ_EXTERNAL_STORAGE)
                if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q) {
                    add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                }
            }
        }
        mediaPermLauncher.launch(perms.toTypedArray())
    }

    fun openOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
            runCatching { context.startActivity(intent) }
        }
    }

    fun openAllFilesAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intent = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
            runCatching { context.startActivity(intent) }.onFailure {
                runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
            }
        } else {
            requestMediaPermissions()
        }
    }

    fun openAccessibilitySettings() {
        runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
    }

    fun authenticatePrivateVault(onUnlocked: () -> Unit) {
        val activity = context as? FragmentActivity
        if (activity == null) {
            isPrivateUnlocked = true
            onUnlocked()
            return
        }
        val bm = BiometricManager.from(activity)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (bm.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            Toast.makeText(activity, "Device biometric/PIN not configured — unlocked locally", Toast.LENGTH_SHORT).show()
            isPrivateUnlocked = true
            onUnlocked()
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    isPrivateUnlocked = true
                    onUnlocked()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    Toast.makeText(activity, errString, Toast.LENGTH_SHORT).show()
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Private Vault")
            .setSubtitle("Authenticate to access hidden screenshots")
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(info)
    }

    val activeDetailEntity = remember(activeDetailId, uiState.publicScreenshots, uiState.privateScreenshots, uiState.trashedScreenshots) {
        val id = activeDetailId ?: return@remember null
        uiState.publicScreenshots.firstOrNull { it.id == id }
            ?: uiState.privateScreenshots.firstOrNull { it.id == id }
            ?: uiState.trashedScreenshots.firstOrNull { it.id == id }
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            val useNavRail = maxWidth >= 700.dp

            Row(modifier = Modifier.fillMaxSize()) {
                if (useNavRail) {
                    AdaptiveNavRail(
                        selectedTab = selectedTab,
                        onSelectTab = { selectedTab = it }
                    )
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    AnimatedContent(
                        targetState = selectedTab,
                        transitionSpec = {
                            val forward = targetState.ordinal > initialState.ordinal
                            val dir = if (forward) 1 else -1
                            (slideInHorizontally(animationSpec = ZenithSprings.ExpressiveIntOffset) { dir * (it / 8) } +
                                fadeIn(animationSpec = tween(210)) +
                                scaleIn(initialScale = 0.97f, animationSpec = ZenithSprings.ExpressiveDefaultSpatial)) togetherWith
                                (slideOutHorizontally(animationSpec = ZenithSprings.ExpressiveIntOffset) { -dir * (it / 10) } +
                                    fadeOut(animationSpec = tween(150)))
                        },
                        label = "main_tab_motion"
                    ) { tab ->
                        when (tab) {
                            AppTab.VAULT -> VaultScreen(
                                uiState = uiState,
                                searchQuery = searchQuery,
                                searchResults = searchResults,
                                focusSearchTrigger = focusSearchTrigger,
                                openNewCollectionTrigger = openNewCollectionTrigger,
                                isPrivateUnlocked = isPrivateUnlocked,
                                onRequestBiometricUnlock = { onUnlocked -> authenticatePrivateVault(onUnlocked) },
                                onSearchQueryChange = viewModel::updateSearchQuery,
                                onToggleMonitoringArmed = viewModel::setMonitoringArmed,
                                onPreviewHud = viewModel::previewFloatingHud,
                                onOpenDetail = { activeDetailId = it.id },
                                onKeepSingle = viewModel::keepScreenshot,
                                onShareSingle = { viewModel.shareScreenshots(listOf(it), burnAfterShare = false) },
                                onTrashSingle = viewModel::trashScreenshot,
                                onKeepMultiple = viewModel::keepMultiple,
                                onAssignCollectionMultiple = viewModel::assignCollection,
                                onCreateCollection = { name -> viewModel.createCollection(name) },
                                onExportMergedPdf = viewModel::exportMergedPdfAndShare,
                                onShareMultiple = { viewModel.shareScreenshots(it, burnAfterShare = false) },
                                onTrashMultiple = viewModel::trashMultiple,
                                onRestoreFromTrash = viewModel::restoreFromTrash,
                                onEmptyTrash = viewModel::emptyTrash,
                                onCleanDuplicates = viewModel::cleanDuplicateBursts,
                                onRequestOverlayPermission = { selectedTab = AppTab.SETTINGS },
                                hasRequiredPermissions = permissions.hasMediaAccess && permissions.hasOverlayAccess
                            )

                            AppTab.RULES -> RulesScreen(
                                settings = uiState.settings,
                                isSuppressorEnabled = uiState.isSuppressorEnabled,
                                appRules = uiState.appRules,
                                collections = uiState.collections,
                                onSetDefaultTimerMinutes = viewModel::setDefaultTimerMinutes,
                                onSetTrashRetentionDays = viewModel::setTrashRetentionDays,
                                onSetCopyAndBurn = viewModel::setCopyAndBurnEnabled,
                                onSetShareAndBurnDefault = viewModel::setShareAndBurnDefault,
                                onSaveAppRule = viewModel::saveAppRule,
                                onDeleteAppRule = viewModel::removeAppRule,
                                onSetStripExif = viewModel::setStripExifOnShare,
                                onSetAutoDetectPii = viewModel::setAutoDetectPiiBeforeShare,
                                onSetDuplicateBurst = viewModel::setDuplicateBurstDetection,
                                onOpenAccessibilitySettings = ::openAccessibilitySettings
                            )

                            AppTab.SETTINGS -> ControlCenterScreen(
                                settings = uiState.settings,
                                permissions = permissions,
                                onSetMonitoringArmed = viewModel::setMonitoringArmed,
                                onSetEngineMode = viewModel::setEngineMode,
                                onSetSuppressPopup = viewModel::setSuppressSystemPopup,
                                onOpenAccessibilitySettings = ::openAccessibilitySettings,
                                onSetOverlayEnabled = viewModel::setOverlayEnabled,
                                onSetHudPosition = viewModel::setHudPosition,
                                onMoveHudAction = viewModel::moveHudAction,
                                onResetHudOrder = viewModel::resetHudActionOrder,
                                onSetHudTimeout = viewModel::setHudTimeoutSeconds,
                                onSetHapticsEnabled = viewModel::setHapticsEnabled,
                                onPreviewHud = viewModel::previewFloatingHud,
                                onSetBiometricVault = { enabled ->
                                    viewModel.setBiometricVaultEnabled(enabled)
                                    if (enabled) isPrivateUnlocked = false
                                },
                                onOpenAllFilesAccess = ::openAllFilesAccess,
                                onRequestMediaPermission = ::requestMediaPermissions,
                                onOpenOverlayPermission = ::openOverlayPermission,
                                onRequestNotificationsPermission = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                },
                                onExportZipBackup = { exportZipLauncher.launch("AnyShot_Backup.zip") },
                                onRestoreZipBackup = { restoreZipLauncher.launch(arrayOf("application/zip", "application/octet-stream")) },
                                onPickSafSyncFolder = { safFolderLauncher.launch(null) },
                                onSyncSafFolderNow = viewModel::syncToSafFolderNow,
                                onSetThemeMode = viewModel::setThemeMode,
                                onSetMaxRefreshRate = viewModel::setMaxRefreshRateEnabled,
                                onClearHistory = viewModel::clearHistory
                            )
                        }
                    }

                    if (!useNavRail) {
                        FloatingNavDock(
                            selectedTab = selectedTab,
                            onSelectTab = { selectedTab = it },
                            hapticsEnabled = uiState.settings.hapticsEnabled,
                            modifier = Modifier.align(Alignment.BottomCenter)
                        )
                    }
                }
            }
        }
    }

    if (activeDetailEntity != null) {
        ScreenshotDetailModal(
            screenshot = activeDetailEntity,
            collections = uiState.collections,
            onDismiss = { activeDetailId = null },
            onKeep = { viewModel.keepScreenshot(activeDetailEntity) },
            onTrash = { viewModel.trashScreenshot(activeDetailEntity) },
            onShare = { burn -> viewModel.shareScreenshots(listOf(activeDetailEntity), burnAfterShare = burn) },
            onPinToScreen = { viewModel.pinScreenshotToScreen(activeDetailEntity.id) },
            onTogglePrivateVault = { viewModel.togglePrivateVault(activeDetailEntity) },
            onScanOcr = { viewModel.scanOcrForScreenshot(activeDetailEntity) },
            onSaveNote = { note -> viewModel.updateNote(activeDetailEntity.id, note) },
            onSelectCollection = { colId -> viewModel.assignCollection(listOf(activeDetailEntity.id), colId) },
            onSetReminder = { ts, label -> viewModel.setReminder(activeDetailEntity.id, ts, label) }
        )
    }
}

private fun checkPermissionHealth(
    context: Context,
    hasSilentStorage: Boolean,
    hasAccessibility: Boolean
): PermissionHealthStatus {
    val hasMedia = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
    } else {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }
    val hasOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
    val hasNotifs = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    return PermissionHealthStatus(
        hasMediaAccess = hasMedia || hasSilentStorage,
        hasOverlayAccess = hasOverlay,
        hasNotificationsAccess = hasNotifs,
        hasSilentStorageAccess = hasSilentStorage,
        hasAccessibilityAccess = hasAccessibility
    )
}
