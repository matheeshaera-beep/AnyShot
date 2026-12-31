package com.anyshot.app.ui

import com.anyshot.app.ui.components.glassFinish
import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.view.WindowManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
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
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.anyshot.app.ui.theme.LocalIsDarkTheme
import com.anyshot.app.ui.theme.LocalLiquidGlassEnabled
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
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
import com.anyshot.app.ui.components.LiquidGlassBackdropHost
import com.anyshot.app.ui.screens.ControlCenterScreen
import com.anyshot.app.ui.screens.DonationReminder
import com.anyshot.app.ui.screens.HudPositionPreviewScreen
import com.anyshot.app.ui.screens.OnboardingSheet
import com.anyshot.app.ui.screens.PermissionHealthStatus
import com.anyshot.app.ui.screens.RulesScreen
import com.anyshot.app.ui.screens.ScreenshotDetailModal
import com.anyshot.app.ui.screens.SearchFocusEvent
import com.anyshot.app.ui.screens.SearchFocusRequest
import com.anyshot.app.ui.screens.SearchScreen
import com.anyshot.app.ui.screens.VaultScreen

@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    initialFocusSearch: Boolean = false,
    initialOpenScreenshotId: Long = -1L,
    initialOpenReminder: Boolean = false,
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

    var selectedTab by rememberSaveable { mutableStateOf(AppTab.VAULT) }
    var activeDetailId by rememberSaveable { mutableStateOf<Long?>(null) }
    var openDetailReminder by rememberSaveable { mutableStateOf(false) }
    var isPrivateUnlocked by remember { mutableStateOf(false) }
    var isViewingPrivateVaultTab by remember { mutableStateOf(false) }
    var searchFocusToken by remember { mutableIntStateOf(0) }
    var pendingSearchFocusEvent by remember { mutableStateOf(SearchFocusEvent()) }
    var openNewCollectionTrigger by remember { mutableIntStateOf(0) }
    var permissionRefreshTick by remember { mutableIntStateOf(0) }
    var showSetupSheet by rememberSaveable { mutableStateOf(false) }
    var showHudPositionPreview by rememberSaveable { mutableStateOf(false) }

    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val navDockTopInRootRef = remember { FloatArray(1) { Float.MAX_VALUE } }

    val snackbarHostState = remember { SnackbarHostState() }

    BackHandler(enabled = selectedTab != AppTab.VAULT) {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        selectedTab = AppTab.VAULT
    }

    LaunchedEffect(initialFocusSearch, initialOpenScreenshotId, initialOpenReminder, initialOpenNewCollection) {
        if (initialFocusSearch) {
            selectedTab = AppTab.SEARCH
            searchFocusToken++
            pendingSearchFocusEvent = SearchFocusEvent(searchFocusToken, SearchFocusRequest.FOCUS)
            onConsumeLaunchExtras()
        }
        if (initialOpenScreenshotId > 0L) {
            selectedTab = AppTab.VAULT
            activeDetailId = initialOpenScreenshotId
            openDetailReminder = initialOpenReminder
            onConsumeLaunchExtras()
        }
        if (initialOpenNewCollection) {
            selectedTab = AppTab.VAULT
            openNewCollectionTrigger++
            onConsumeLaunchExtras()
        }
    }

    LaunchedEffect(statusBanner) {
        val msg = statusBanner ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = msg.text,
            actionLabel = msg.actionLabel,
            duration = if (msg.actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short
        )
        if (result == SnackbarResult.ActionPerformed) {
            msg.onAction?.invoke()
        }
        viewModel.clearStatusBanner()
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

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    permissionRefreshTick++
                    viewModel.refreshSystemState()
                }
                Lifecycle.Event.ON_STOP -> {
                    // Always re-lock Private Vault when leaving the app or turning off screen
                    isPrivateUnlocked = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissions = remember(permissionRefreshTick, uiState.isSuppressorEnabled) {
        checkPermissionHealth(context, uiState.isSuppressorEnabled)
    }

    // First-launch guided setup when essential permissions aren't granted yet
    LaunchedEffect(uiState.settings.onboardingCompleted) {
        if (!uiState.settings.onboardingCompleted && !permissions.allCoreReady) {
            showSetupSheet = true
        }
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

    fun openAccessibilitySettings() {
        runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
    }

    fun openBatteryOptimizationSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val pkgUri = Uri.parse("package:${context.packageName}")
        val opened = runCatching {
            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            true
        }.getOrDefault(false)
        if (!opened) {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
                )
            }
        }
    }

    fun requestNotificationsPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    var pendingPrivateUnlockCallback by remember { mutableStateOf<(() -> Unit)?>(null) }

    val credentialFallbackLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            isPrivateUnlocked = true
            pendingPrivateUnlockCallback?.invoke()
        }
        pendingPrivateUnlockCallback = null
    }

    fun findFragmentActivity(ctx: Context): FragmentActivity? {
        var current: Context? = ctx
        while (current is ContextWrapper) {
            if (current is FragmentActivity) return current
            current = current.baseContext
        }
        return current as? FragmentActivity
    }

    fun launchDeviceCredentialFallback(activity: FragmentActivity, onUnlocked: () -> Unit) {
        val km = activity.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (km != null && km.isDeviceSecure) {
            @Suppress("DEPRECATION")
            val intent = km.createConfirmDeviceCredentialIntent(
                "Unlock Private Vault",
                "Verify your device lock to view hidden screenshots"
            )
            if (intent != null) {
                pendingPrivateUnlockCallback = onUnlocked
                runCatching { credentialFallbackLauncher.launch(intent) }.onFailure {
                    pendingPrivateUnlockCallback = null
                    Toast.makeText(activity, "Authentication unavailable", Toast.LENGTH_SHORT).show()
                }
                return
            }
        }
        Toast.makeText(activity, "Set a device PIN or screen lock to protect Private Vault", Toast.LENGTH_SHORT).show()
    }

    fun authenticatePrivateVault(onUnlocked: () -> Unit) {
        val activity = findFragmentActivity(context)
        if (activity == null) {
            Toast.makeText(context, "Authentication unavailable", Toast.LENGTH_SHORT).show()
            return
        }
        val bm = BiometricManager.from(activity)
        val strongAuth = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        val deviceOnlyAuth = BiometricManager.Authenticators.DEVICE_CREDENTIAL

        val chosenAuth = when {
            bm.canAuthenticate(strongAuth) == BiometricManager.BIOMETRIC_SUCCESS -> strongAuth
            bm.canAuthenticate(deviceOnlyAuth) == BiometricManager.BIOMETRIC_SUCCESS -> deviceOnlyAuth
            else -> {
                launchDeviceCredentialFallback(activity, onUnlocked)
                return
            }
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
                    if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                        errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON &&
                        errorCode != BiometricPrompt.ERROR_CANCELED
                    ) {
                        Toast.makeText(activity, errString, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Private Vault")
            .setSubtitle("Authenticate to view hidden screenshots")
            .setAllowedAuthenticators(chosenAuth)
            .build()
        runCatching { prompt.authenticate(info) }.onFailure {
            launchDeviceCredentialFallback(activity, onUnlocked)
        }
    }

    val rawDetailEntity = remember(activeDetailId, uiState.publicScreenshots, uiState.privateScreenshots, uiState.trashedScreenshots) {
        val id = activeDetailId ?: return@remember null
        uiState.publicScreenshots.firstOrNull { it.id == id }
            ?: uiState.privateScreenshots.firstOrNull { it.id == id }
            ?: uiState.trashedScreenshots.firstOrNull { it.id == id }
    }

    val isPrivateDetailBlocked = rawDetailEntity != null &&
        rawDetailEntity.isPrivateVault &&
        uiState.settings.biometricVaultEnabled &&
        !isPrivateUnlocked

    LaunchedEffect(activeDetailId, isPrivateDetailBlocked) {
        if (isPrivateDetailBlocked) {
            val requestedId = activeDetailId
            authenticatePrivateVault(
                onUnlocked = {
                    activeDetailId = requestedId
                }
            )
        }
    }

    val activeDetailEntity = if (isPrivateDetailBlocked) null else rawDetailEntity

    val isPrivateContentVisible = (isPrivateUnlocked || !uiState.settings.biometricVaultEnabled) && (
        (selectedTab == AppTab.VAULT && isViewingPrivateVaultTab) ||
            (activeDetailEntity?.isPrivateVault == true)
    )
    DisposableEffect(isPrivateContentVisible) {
        val window = findFragmentActivity(context)?.window
        if (isPrivateContentVisible) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
            if (isPrivateContentVisible) {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }
    val activeDetailSiblings = remember(
        activeDetailEntity,
        uiState.publicScreenshots,
        uiState.privateScreenshots,
        uiState.trashedScreenshots
    ) {
        val entity = activeDetailEntity ?: return@remember emptyList()
        when {
            entity.isPrivateVault -> uiState.privateScreenshots
            entity.status == "TRASHED" -> uiState.trashedScreenshots
            else -> uiState.publicScreenshots
        }.ifEmpty { listOf(entity) }
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                val colors = MaterialTheme.colorScheme
                androidx.compose.material3.Snackbar(
                    snackbarData = data,
                    modifier = Modifier.glassFinish(22.dp, colors.inverseSurface),
                    containerColor = if (LocalLiquidGlassEnabled.current) Color.Transparent else colors.inverseSurface
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        val liquidGlassOn = LocalLiquidGlassEnabled.current
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            val useNavRail = maxWidth >= 700.dp

            Row(modifier = Modifier.fillMaxSize()) {
                val handleSelectTab: (AppTab) -> Unit = { tab ->
                    if (tab == AppTab.SEARCH && selectedTab == AppTab.SEARCH) {
                        searchFocusToken++
                        pendingSearchFocusEvent = SearchFocusEvent(searchFocusToken, SearchFocusRequest.TOGGLE)
                    } else {
                        if (selectedTab == AppTab.SEARCH && tab != AppTab.SEARCH) {
                            focusManager.clearFocus(force = true)
                            keyboardController?.hide()
                        }
                        pendingSearchFocusEvent = SearchFocusEvent()
                        selectedTab = tab
                    }
                }

                if (useNavRail) {
                    AdaptiveNavRail(
                        selectedTab = selectedTab,
                        onSelectTab = handleSelectTab
                    )
                }

                LiquidGlassBackdropHost(
                    modifier = Modifier.weight(1f).fillMaxSize(),
                    captureEnabled = liquidGlassOn && !useNavRail,
                    backdropContent = {
                    AnimatedContent(
                        targetState = selectedTab,
                        transitionSpec = {
                            (fadeIn(animationSpec = tween(190)) +
                                scaleIn(initialScale = 0.97f, animationSpec = tween(190))) togetherWith
                                fadeOut(animationSpec = tween(120))
                        },
                        label = "main_tab_motion"
                    ) { tab ->
                        when (tab) {
                            AppTab.VAULT -> VaultScreen(
                                uiState = uiState,
                                openNewCollectionTrigger = openNewCollectionTrigger,
                                isPrivateUnlocked = isPrivateUnlocked,
                                onPrivateTabVisibleChanged = { isViewingPrivateVaultTab = it },
                                onRequestBiometricUnlock = { onUnlocked -> authenticatePrivateVault(onUnlocked) },
                                onToggleMonitoringArmed = viewModel::setMonitoringArmed,
                                onPreviewHud = viewModel::previewFloatingHud,
                                onOpenDetail = { activeDetailId = it.id },
                                onKeepSingle = viewModel::keepScreenshot,
                                onShareSingle = { viewModel.shareScreenshots(listOf(it), burnAfterShare = false) },
                                onTrashSingle = viewModel::trashScreenshot,
                                onKeepMultiple = viewModel::keepMultiple,
                                onAssignCollectionMultiple = viewModel::assignCollection,
                                onCreateCollection = { name -> viewModel.createCollection(name) },
                                onShareMultiple = { viewModel.shareScreenshots(it, burnAfterShare = false) },
                                onTrashMultiple = viewModel::trashMultiple,
                                onRestoreFromTrash = viewModel::restoreFromTrash,
                                onEmptyTrash = viewModel::emptyTrash,
                                onCleanExpiredScreenshots = viewModel::cleanExpiredScreenshots,
                                onTimerExpired = viewModel::onTimerExpired,
                                onOpenSetup = { showSetupSheet = true },
                                hasRequiredPermissions = permissions.allCoreReady
                            )

                            AppTab.SEARCH -> SearchScreen(
                                uiState = uiState,
                                searchQuery = searchQuery,
                                searchResults = searchResults,
                                searchFocusEvent = pendingSearchFocusEvent,
                                onConsumeSearchFocusRequest = {
                                    pendingSearchFocusEvent = pendingSearchFocusEvent.copy(request = SearchFocusRequest.NONE)
                                },
                                onSearchQueryChange = viewModel::updateSearchQuery,
                                onOpenDetail = {
                                    openDetailReminder = false
                                    activeDetailId = it.id
                                },
                                onAssignCollectionMultiple = viewModel::assignCollection,
                                onSetTimerMultiple = viewModel::scheduleDeleteMultiple,
                                onShareMultiple = { viewModel.shareScreenshots(it, burnAfterShare = false) },
                                onTrashMultiple = viewModel::trashMultiple,
                                navDockTopInRootProvider = { navDockTopInRootRef[0] }
                            )

                            AppTab.RULES -> RulesScreen(
                                settings = uiState.settings,
                                isSuppressorEnabled = uiState.isSuppressorEnabled,
                                appRules = uiState.appRules,
                                collections = uiState.collections,
                                onSetDefaultTimerMinutes = viewModel::setDefaultTimerMinutes,
                                onSetTrashRetentionDays = viewModel::setTrashRetentionDays,
                                onSetBurnAfterUse = viewModel::setBurnAfterUseEnabled,
                                onSetStripExif = viewModel::setStripExifOnShare,
                                onSetAutoDetectPii = viewModel::setAutoDetectPiiBeforeShare,
                                onSetSuppressPopup = viewModel::setSuppressSystemPopup,
                                onSaveAppRule = viewModel::saveAppRule,
                                onDeleteAppRule = viewModel::removeAppRule,
                                onOpenAccessibilitySettings = ::openAccessibilitySettings
                            )

                            AppTab.SETTINGS -> ControlCenterScreen(
                                settings = uiState.settings,
                                permissions = permissions,
                                onSetMonitoringArmed = viewModel::setMonitoringArmed,
                                onSetOverlayEnabled = viewModel::setOverlayEnabled,
                                onRefreshSystemState = viewModel::refreshSystemState,
                                onSetHudPosition = viewModel::setHudPosition,
                                onSetHudTimeout = viewModel::setHudTimeoutSeconds,
                                onSetHudTimeoutMillis = viewModel::setHudTimeoutMillis,
                                onSetUseRootAccess = viewModel::setUseRootAccess,
                                onSetUseShizukuAccess = viewModel::setUseShizukuAccess,
                                onSetLiquidGlassEnabled = viewModel::setLiquidGlassEnabled,
                                onSetHudBackdropStyle = viewModel::setHudBackdropStyle,
                                onSetHudBlurStrength = viewModel::setHudBlurStrength,
                                onSetHudPositionLocked = viewModel::setHudPositionLocked,
                                onOpenPositionAndSize = { showHudPositionPreview = true },
                                onPreviewHud = viewModel::previewFloatingHud,
                                onSetBiometricVault = { enabled ->
                                    if (!enabled && uiState.settings.biometricVaultEnabled) {
                                        authenticatePrivateVault {
                                            viewModel.setBiometricVaultEnabled(false)
                                        }
                                    } else {
                                        viewModel.setBiometricVaultEnabled(enabled)
                                        if (enabled) isPrivateUnlocked = false
                                    }
                                },
                                onSetStripExif = viewModel::setStripExifOnShare,
                                onSetAutoDetectPii = viewModel::setAutoDetectPiiBeforeShare,
                                onExportZipBackup = { exportZipLauncher.launch("AnyShot_Backup.zip") },
                                onRestoreZipBackup = { restoreZipLauncher.launch(arrayOf("application/zip", "application/octet-stream")) },
                                onSetThemeMode = viewModel::setThemeMode,
                                onOpenSetup = { showSetupSheet = true },
                                onRequestUnrestrictedBattery = ::openBatteryOptimizationSettings,
                                onClearHistory = viewModel::clearHistory
                            )
                        }
                    }

                    },
                    floatingOverlay = {
                        if (!useNavRail) {
                            FloatingNavDock(
                                selectedTab = selectedTab,
                                onSelectTab = handleSelectTab,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .onGloballyPositioned { coords ->
                                        navDockTopInRootRef[0] = coords.positionInRoot().y
                                    }
                            )
                        } else {
                            navDockTopInRootRef[0] = Float.MAX_VALUE
                        }
                    }
                )
            }
        }
    }

    if (activeDetailEntity != null) {
        ScreenshotDetailModal(
            screenshot = activeDetailEntity,
            siblings = activeDetailSiblings,
            collections = uiState.collections,
            initialOpenReminder = openDetailReminder,
            onSelectScreenshotId = { nextId ->
                activeDetailId = nextId
                openDetailReminder = false
            },
            onDismiss = {
                activeDetailId = null
                openDetailReminder = false
            },
            onKeep = { viewModel.keepScreenshot(activeDetailEntity) },
            onSetTimer = { mins -> viewModel.scheduleDelete(activeDetailEntity, mins) },
            onTrash = { viewModel.trashScreenshot(activeDetailEntity) },
            onShare = { burn -> viewModel.shareScreenshots(listOf(activeDetailEntity), burnAfterShare = burn) },
            onPinToScreen = { viewModel.pinScreenshotToScreen(activeDetailEntity.id) },
            onTogglePrivateVault = { viewModel.togglePrivateVault(activeDetailEntity) },
            onScanOcr = { viewModel.scanOcrForScreenshot(activeDetailEntity) },
            onSaveNote = { note -> viewModel.updateNote(activeDetailEntity.id, note) },
            onSelectCollection = { colId -> viewModel.assignCollection(listOf(activeDetailEntity.id), colId) },
            onCreateCollection = { name -> viewModel.createCollection(name) },
            onSetReminder = { ts, label -> viewModel.setReminder(activeDetailEntity.id, ts, label) }
        )
    }

    if (showHudPositionPreview) {
        HudPositionPreviewScreen(
            settings = uiState.settings,
            onSave = { position, scale, normX, normY ->
                viewModel.saveHudPlacement(position, scale, normX, normY)
                showHudPositionPreview = false
            },
            onDismiss = { showHudPositionPreview = false }
        )
    }

    DonationReminder(
        regularLaunch = !initialFocusSearch && initialOpenScreenshotId <= 0L &&
            !initialOpenReminder && !initialOpenNewCollection,
        available = selectedTab == AppTab.VAULT && activeDetailId == null &&
            !showSetupSheet && !isViewingPrivateVaultTab && pendingConfirmation == null &&
            (uiState.settings.onboardingCompleted || permissions.allCoreReady)
    )

    if (showSetupSheet) {
        OnboardingSheet(
            permissions = permissions,
            onRequestMediaPermission = ::requestMediaPermissions,
            onOpenOverlayPermission = ::openOverlayPermission,
            onRequestNotificationsPermission = ::requestNotificationsPermission,
            onOpenAccessibilitySettings = ::openAccessibilitySettings,
            onRequestUnrestrictedBattery = ::openBatteryOptimizationSettings,
            onPreviewBar = viewModel::previewFloatingHud,
            onDismiss = { showSetupSheet = false },
            onFinish = {
                showSetupSheet = false
                viewModel.setOnboardingCompleted(true)
            }
        )
    }
}

private fun checkPermissionHealth(
    context: Context,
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
    val hasAllFiles = Build.VERSION.SDK_INT < Build.VERSION_CODES.R ||
        Environment.isExternalStorageManager()
    val hasUnrestrictedBattery = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
        (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)
            ?.isIgnoringBatteryOptimizations(context.packageName) == true

    return PermissionHealthStatus(
        hasMediaAccess = hasMedia,
        hasOverlayAccess = hasOverlay,
        hasNotificationsAccess = hasNotifs,
        hasAccessibilityAccess = hasAccessibility,
        hasAllFilesAccess = hasAllFiles,
        hasUnrestrictedBattery = hasUnrestrictedBattery
    )
}
