package com.anyshot.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.view.WindowManager
import java.util.function.Consumer

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.anyshot.app.BuildConfig
import com.anyshot.app.R
import com.anyshot.app.data.AppSettings
import com.anyshot.app.data.AppThemeMode
import com.anyshot.app.data.HudBackdropStyle
import com.anyshot.app.data.HudPosition
import com.anyshot.app.ui.components.ExpressiveGroupedCard
import com.anyshot.app.ui.components.ExpressiveIconBadge
import com.anyshot.app.ui.components.ExpressiveMorphChip
import com.anyshot.app.ui.components.GroupedCardPosition
import com.anyshot.app.ui.components.NativeSectionLabel
import com.anyshot.app.ui.components.StatusPill
import com.anyshot.app.ui.components.ZenithExpressiveSwitch
import com.anyshot.app.ui.components.ZenithSlidingSegmentedControl
import com.anyshot.app.ui.theme.AppTheme
import com.anyshot.rust.PrivilegeBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class PermissionHealthStatus(
    val hasMediaAccess: Boolean,
    val hasOverlayAccess: Boolean,
    val hasNotificationsAccess: Boolean,
    val hasAccessibilityAccess: Boolean,
    val hasAllFilesAccess: Boolean = false,
    val hasUnrestrictedBattery: Boolean = true
) {
    val allCoreReady: Boolean
        get() = hasMediaAccess && hasOverlayAccess
}

/**
 * Tab 3: Calm Zenith Settings screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ControlCenterScreen(
    settings: AppSettings,
    permissions: PermissionHealthStatus,
    onSetMonitoringArmed: (Boolean) -> Unit,
    onSetOverlayEnabled: (Boolean) -> Unit,
    onSetHudPosition: (HudPosition) -> Unit,
    onSetHudTimeout: (Int) -> Unit,
    onSetHudTimeoutMillis: (Long) -> Unit = {},
    onSetUseRootAccess: (Boolean) -> Unit = {},
    onSetUseShizukuAccess: (Boolean) -> Unit = {},
    onSetLiquidGlassEnabled: (Boolean) -> Unit = {},
    onSetHudBackdropStyle: (HudBackdropStyle) -> Unit = {},
    onSetHudBlurStrength: (Float) -> Unit = {},
    onSetHudPositionLocked: (Boolean) -> Unit,
    onOpenPositionAndSize: () -> Unit,
    onPreviewHud: () -> Unit,
    onSetBiometricVault: (Boolean) -> Unit,
    onSetStripExif: (Boolean) -> Unit,
    onSetAutoDetectPii: (Boolean) -> Unit,
    onExportZipBackup: () -> Unit,
    onRestoreZipBackup: () -> Unit,
    onSetThemeMode: (AppThemeMode) -> Unit,
    onOpenSetup: () -> Unit,
    onRequestUnrestrictedBattery: () -> Unit = {},
    onClearHistory: () -> Unit,
    onRefreshSystemState: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val semantic = AppTheme.semantic
    val scrollState = rememberScrollState()
    var showBackupSheet by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var showCustomTimeoutDialog by remember { mutableStateOf(false) }
    var customTimeoutInput by remember { mutableStateOf("") }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiScope = rememberCoroutineScope()
    var rootActive by remember { mutableStateOf(false) }
    var shizukuActive by remember { mutableStateOf(false) }
    var pendingShizukuEnable by remember { mutableStateOf(false) }
    var systemWindowBlurEnabled by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching {
                    (context.getSystemService(WindowManager::class.java))?.isCrossWindowBlurEnabled == true
                }.getOrDefault(true)
            } else {
                true
            }
        )
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        DisposableEffect(context) {
            val wm = context.getSystemService(WindowManager::class.java)
            val listener = Consumer<Boolean> { enabled -> systemWindowBlurEnabled = enabled }
            runCatching {
                systemWindowBlurEnabled = wm?.isCrossWindowBlurEnabled == true
                wm?.addCrossWindowBlurEnabledListener(context.mainExecutor, listener)
            }
            onDispose {
                runCatching { wm?.removeCrossWindowBlurEnabledListener(listener) }
            }
        }
    }
    val currentUseRoot by rememberUpdatedState(settings.useRootAccess)
    val currentUseShizuku by rememberUpdatedState(settings.useShizukuAccess)
    val currentOnSetUseShizuku by rememberUpdatedState(onSetUseShizukuAccess)
    val currentOnRefreshSystemState by rememberUpdatedState(onRefreshSystemState)

    val hasPowerTools = BuildConfig.HAS_POWER_TOOLS

    fun refreshPrivilegeStatus() {
        if (!hasPowerTools) {
            rootActive = false
            shizukuActive = false
            pendingShizukuEnable = false
            return
        }
        uiScope.launch(Dispatchers.Main) {
            val (rActive, sActive) = withContext(Dispatchers.IO) {
                val r = currentUseRoot && PrivilegeBridge.isRootAvailable(forceRecheck = true)
                val s = (currentUseShizuku || pendingShizukuEnable) && PrivilegeBridge.isShizukuActive(context)
                r to s
            }
            rootActive = rActive
            if (pendingShizukuEnable) {
                if (sActive) {
                    pendingShizukuEnable = false
                    val verified = withContext(Dispatchers.IO) {
                        PrivilegeBridge.grantSilentPermissionsViaShizuku(context, context.packageName)
                        PrivilegeBridge.isShizukuActive(context)
                    }
                    shizukuActive = verified
                    currentOnSetUseShizuku(verified)
                    if (verified) currentOnRefreshSystemState()
                } else if (PrivilegeBridge.isShizukuBinderAlive()) {
                    val prompted = PrivilegeBridge.requestShizukuPermission(context)
                    if (!prompted) {
                        pendingShizukuEnable = false
                        shizukuActive = false
                        currentOnSetUseShizuku(false)
                    }
                } else {
                    pendingShizukuEnable = false
                    shizukuActive = false
                    currentOnSetUseShizuku(false)
                }
            } else {
                shizukuActive = currentUseShizuku && sActive
            }
        }
    }

    LaunchedEffect(settings.useRootAccess, settings.useShizukuAccess, hasPowerTools) {
        if (!hasPowerTools) {
            rootActive = false
            shizukuActive = false
            return@LaunchedEffect
        }
        val (rActive, sActive) = withContext(Dispatchers.IO) {
            val r = settings.useRootAccess && PrivilegeBridge.isRootAvailable(forceRecheck = true)
            val s = settings.useShizukuAccess && PrivilegeBridge.isShizukuActive(context)
            r to s
        }
        rootActive = rActive
        shizukuActive = sActive
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshPrivilegeStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(context, hasPowerTools) {
        if (!hasPowerTools) {
            onDispose {}
        } else {
            val unregister = PrivilegeBridge.registerShizukuPermissionResultListener { granted ->
                uiScope.launch(Dispatchers.Main) {
                    val shouldEnable = pendingShizukuEnable || currentUseShizuku
                    pendingShizukuEnable = false
                    if (granted && shouldEnable) {
                        val active = withContext(Dispatchers.IO) {
                            PrivilegeBridge.grantSilentPermissionsViaShizuku(context, context.packageName)
                            PrivilegeBridge.isShizukuActive(context)
                        }
                        shizukuActive = active
                        currentOnSetUseShizuku(active)
                        if (active) {
                            currentOnRefreshSystemState()
                        }
                    } else {
                        shizukuActive = false
                        currentOnSetUseShizuku(false)
                    }
                }
            }
            onDispose {
                unregister()
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 132.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_anyshot_logo),
                    contentDescription = stringResource(R.string.app_name),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
            StatusPill(
                label = "v${BuildConfig.VERSION_NAME} · ${BuildConfig.EDITION_LABEL}",
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                bgColor = MaterialTheme.colorScheme.primaryContainer,
                mono = true
            )
        }

        // 1. Capture
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            NativeSectionLabel(stringResource(R.string.settings_section_capture))

            ExpressiveGroupedCard(position = GroupedCardPosition.TOP) {
                SettingToggleRow(
                    iconRes = R.drawable.ic_ui_shield,
                    title = "Auto-capture",
                    subtitle = if (settings.monitorArmed) "Watching for new screenshots" else "Paused",
                    checked = settings.monitorArmed,
                    testTag = "settings_master_arm_switch",
                    onCheckedChange = onSetMonitoringArmed
                )
            }

            ExpressiveGroupedCard(position = GroupedCardPosition.MIDDLE) {
                SettingToggleRow(
                    iconRes = R.drawable.ic_ui_layers,
                    title = "Floating triage bar",
                    subtitle = "Compact 5-action bar after each screenshot",
                    checked = settings.overlayEnabled,
                    testTag = "settings_hud_toggle",
                    onCheckedChange = onSetOverlayEnabled
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text("Preset anchor", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(modifier = Modifier.height(6.dp))
                ZenithSlidingSegmentedControl(
                    items = HudPosition.entries,
                    selectedItem = settings.hudPosition,
                    onSelect = onSetHudPosition,
                    labelProvider = { it.label },
                    testTagProvider = { "hud_pos_${it.name.lowercase()}" }
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text("Auto-hide", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val presetMillis = listOf(5_000L to "5s", 8_000L to "8s", 12_000L to "12s", 0L to "Manual")
                    val isCustomTimeout = settings.hudTimeoutMillis > 0L && presetMillis.none { it.first == settings.hudTimeoutMillis }
                    presetMillis.forEach { (ms, label) ->
                        ExpressiveMorphChip(
                            label = label,
                            selected = settings.hudTimeoutMillis == ms,
                            onClick = { onSetHudTimeoutMillis(ms) }
                        )
                    }
                    val customLabel = if (isCustomTimeout) {
                        if (settings.hudTimeoutMillis < 1000L) "Custom · ${settings.hudTimeoutMillis}ms"
                        else "Custom · ${"%.1f".format(settings.hudTimeoutMillis / 1000f).removeSuffix(".0")}s"
                    } else "Custom"
                    ExpressiveMorphChip(
                        label = customLabel,
                        selected = isCustomTimeout,
                        onClick = {
                            customTimeoutInput = if (settings.hudTimeoutMillis > 0L) {
                                "%.1f".format(settings.hudTimeoutMillis / 1000f).removeSuffix(".0")
                            } else "5"
                            showCustomTimeoutDialog = true
                        }
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text("Backdrop style", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(modifier = Modifier.height(6.dp))
                ZenithSlidingSegmentedControl(
                    items = HudBackdropStyle.entries,
                    selectedItem = settings.hudBackdropStyle,
                    onSelect = onSetHudBackdropStyle,
                    labelProvider = { it.label },
                    testTagProvider = { "hud_backdrop_${it.name.lowercase()}" }
                )

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    settings.hudBackdropStyle != HudBackdropStyle.SOLID &&
                    !systemWindowBlurEnabled
                ) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "System window blurs are currently off — check Battery Saver or Developer Options → Allow window-level blurs.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ExpressiveIconBadge(iconRes = R.drawable.ic_ui_sparkle, containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer, size = 36.dp, iconSize = 18.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text("App-wide Liquid Glass", style = MaterialTheme.typography.titleSmall)
                        Text("Translucent refractive glass surfaces across the app", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    ZenithExpressiveSwitch(checked = settings.liquidGlassEnabled, onCheckedChange = onSetLiquidGlassEnabled)
                }
                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ExpressiveIconBadge(
                        icon = Icons.Rounded.Lock,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        size = 36.dp,
                        iconSize = 18.dp
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Lock bar position", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Prevent accidentally moving the floating bar while tapping",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    ZenithExpressiveSwitch(
                        checked = settings.hudPositionLocked,
                        onCheckedChange = onSetHudPositionLocked,
                        modifier = Modifier.testTag("settings_hud_lock_position_switch")
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onOpenPositionAndSize,
                        shape = CircleShape,
                        contentPadding = PaddingValues(vertical = 11.dp, horizontal = 14.dp),
                        modifier = Modifier
                            .weight(1.1f)
                            .testTag("settings_position_size_btn")
                    ) {
                        val pct = (settings.hudScale * 100).toInt()
                        Text("${stringResource(R.string.action_position_and_size)} · $pct%")
                    }
                    OutlinedButton(
                        onClick = onPreviewHud,
                        shape = CircleShape,
                        contentPadding = PaddingValues(vertical = 11.dp, horizontal = 14.dp),
                        modifier = Modifier
                            .weight(0.9f)
                            .testTag("settings_preview_hud_btn")
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Test live")
                    }
                }
            }

            ExpressiveGroupedCard(position = GroupedCardPosition.MIDDLE) {
                PrivilegeToggleRow(
                    iconRes = R.drawable.ic_ui_shield,
                    title = "Root access",
                    subtitle = if (!hasPowerTools) {
                        "Not included in the Standard release"
                    } else if (rootActive) {
                        "Active · silent delete & setup (Accessibility still needed over Settings & non-LSPosed popup hide)"
                    } else {
                        "Not active · tap to grant via su"
                    },
                    isActive = hasPowerTools && rootActive,
                    checked = hasPowerTools && settings.useRootAccess,
                    enabled = hasPowerTools,
                    testTag = "settings_root_access_switch",
                    onCheckedChange = { enabled ->
                        if (!hasPowerTools) return@PrivilegeToggleRow
                        if (!enabled) {
                            rootActive = false
                            onSetUseRootAccess(false)
                        } else {
                            uiScope.launch(Dispatchers.Main) {
                                val active = withContext(Dispatchers.IO) {
                                    if (PrivilegeBridge.isRootAvailable(forceRecheck = true)) {
                                        PrivilegeBridge.grantSilentPermissionsViaRoot(context.packageName)
                                        PrivilegeBridge.isRootAvailable(forceRecheck = true)
                                    } else {
                                        false
                                    }
                                }
                                rootActive = active
                                onSetUseRootAccess(active)
                                if (active) {
                                    currentOnRefreshSystemState()
                                }
                            }
                        }
                    }
                )
            }
            ExpressiveGroupedCard(position = GroupedCardPosition.BOTTOM) {
                PrivilegeToggleRow(
                    iconRes = R.drawable.ic_ui_sparkle,
                    title = "Shizuku access",
                    subtitle = if (!hasPowerTools) {
                        "Not included in the Standard release"
                    } else if (shizukuActive) {
                        "Active · silent delete & setup (Accessibility still needed over Settings & non-LSPosed popup hide)"
                    } else {
                        "Not active · tap to allow in Shizuku"
                    },
                    isActive = hasPowerTools && shizukuActive,
                    checked = hasPowerTools && settings.useShizukuAccess,
                    enabled = hasPowerTools,
                    testTag = "settings_shizuku_access_switch",
                    onCheckedChange = { enabled ->
                        if (!hasPowerTools) return@PrivilegeToggleRow
                        if (!enabled) {
                            pendingShizukuEnable = false
                            shizukuActive = false
                            onSetUseShizukuAccess(false)
                        } else {
                            uiScope.launch(Dispatchers.Main) {
                                val alreadyGranted = withContext(Dispatchers.IO) {
                                    PrivilegeBridge.isShizukuActive(context)
                                }
                                if (alreadyGranted) {
                                    val active = withContext(Dispatchers.IO) {
                                        PrivilegeBridge.grantSilentPermissionsViaShizuku(context, context.packageName)
                                        PrivilegeBridge.isShizukuActive(context)
                                    }
                                    shizukuActive = active
                                    onSetUseShizukuAccess(active)
                                    if (active) {
                                        currentOnRefreshSystemState()
                                    }
                                } else {
                                    pendingShizukuEnable = true
                                    val requested = PrivilegeBridge.requestShizukuPermission(context)
                                    if (!requested) {
                                        pendingShizukuEnable = false
                                        shizukuActive = false
                                        onSetUseShizukuAccess(false)
                                    }
                                }
                            }
                        }
                    }
                )
                if (!hasPowerTools) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.72f))
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("settings_power_build_note"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Root, Shizuku & LSPosed tools are only included in the Power build.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        StatusPill(
                            label = "Power build",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            bgColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    }
                }
            }
        }

        // 2. Privacy & Storage
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            NativeSectionLabel(stringResource(R.string.settings_section_storage))

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val hasAllFiles = permissions.hasAllFilesAccess
                ExpressiveGroupedCard(
                    position = GroupedCardPosition.TOP,
                    modifier = Modifier.clickable {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ExpressiveIconBadge(
                            iconRes = R.drawable.ic_hud_delete,
                            containerColor = if (hasAllFiles) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = if (hasAllFiles) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Instant delete (All files access)", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = if (hasAllFiles) "Active · deletes silently with zero system popups"
                                    else "Tap to allow deleting screenshots without Android popups",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            ExpressiveGroupedCard(position = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) GroupedCardPosition.MIDDLE else GroupedCardPosition.TOP) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ExpressiveIconBadge(
                        icon = Icons.Rounded.Lock,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Private vault lock", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Require biometrics or device PIN to view hidden screenshots",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    ZenithExpressiveSwitch(
                        checked = settings.biometricVaultEnabled,
                        onCheckedChange = onSetBiometricVault,
                        modifier = Modifier.testTag("settings_biometric_vault_switch")
                    )
                }
            }

            ExpressiveGroupedCard(
                position = GroupedCardPosition.MIDDLE,
                modifier = Modifier
                    .clickable { showBackupSheet = true }
                    .testTag("settings_backup_row")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ExpressiveIconBadge(
                        iconRes = R.drawable.ic_ui_archive,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Backup & restore", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Export or import a local ZIP archive of kept screenshots",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            ExpressiveGroupedCard(
                position = GroupedCardPosition.BOTTOM,
                modifier = Modifier
                    .clickable { showClearDialog = true }
                    .testTag("settings_clear_history_btn")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ExpressiveIconBadge(
                        iconRes = R.drawable.ic_hud_delete,
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.action_clear_history),
                            style = MaterialTheme.typography.titleSmall,
                            color = semantic.crimson
                        )
                        Text(
                            text = "Clears app history and active timers without deleting kept files",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // 3. Appearance
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            NativeSectionLabel(stringResource(R.string.settings_section_appearance))

            ExpressiveGroupedCard(position = GroupedCardPosition.SINGLE) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ExpressiveIconBadge(
                        iconRes = R.drawable.ic_ui_theme,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        size = 36.dp,
                        iconSize = 18.dp
                    )
                    Text("Theme", style = MaterialTheme.typography.titleSmall)
                }
                Spacer(modifier = Modifier.height(10.dp))
                ZenithSlidingSegmentedControl(
                    items = AppThemeMode.entries,
                    selectedItem = settings.themeMode,
                    onSelect = onSetThemeMode,
                    labelProvider = { it.label },
                    iconResProvider = {
                        when (it) {
                            AppThemeMode.SYSTEM -> R.drawable.ic_ui_theme
                            AppThemeMode.DARK -> R.drawable.ic_ui_dark_mode
                            AppThemeMode.LIGHT -> R.drawable.ic_ui_light_mode
                        }
                    },
                    testTagProvider = { "theme_mode_${it.name.lowercase()}" }
                )
            }
        }

        // 4. Setup & About
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            NativeSectionLabel(stringResource(R.string.settings_section_about))

            ExpressiveGroupedCard(
                position = GroupedCardPosition.TOP,
                modifier = Modifier
                    .clickable(onClick = onOpenSetup)
                    .testTag("settings_setup_row")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ExpressiveIconBadge(
                        iconRes = R.drawable.ic_ui_sparkle,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Setup & permissions", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = if (permissions.allCoreReady) "All essential permissions ready" else "Finish quick setup",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    StatusPill(
                        label = if (permissions.allCoreReady) "Ready" else "Set up",
                        color = if (permissions.allCoreReady) MaterialTheme.colorScheme.onPrimaryContainer else semantic.amber,
                        bgColor = if (permissions.allCoreReady) MaterialTheme.colorScheme.primaryContainer else semantic.amberBg
                    )
                }
            }

            ExpressiveGroupedCard(
                position = GroupedCardPosition.BOTTOM,
                modifier = Modifier
                    .clickable(onClick = onRequestUnrestrictedBattery)
                    .testTag("settings_unrestricted_battery_row")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ExpressiveIconBadge(
                        iconRes = R.drawable.ic_ui_shield,
                        containerColor = if (permissions.hasUnrestrictedBattery) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        },
                        contentColor = if (permissions.hasUnrestrictedBattery) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.setup_step_battery_title), style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = if (permissions.hasUnrestrictedBattery) {
                                "Active · prevents Android from pausing detection"
                            } else {
                                "Tap to allow unrestricted background usage"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    StatusPill(
                        label = if (permissions.hasUnrestrictedBattery) "Active" else "Recommended",
                        color = if (permissions.hasUnrestrictedBattery) MaterialTheme.colorScheme.onPrimaryContainer else semantic.amber,
                        bgColor = if (permissions.hasUnrestrictedBattery) MaterialTheme.colorScheme.primaryContainer else semantic.amberBg
                    )
                }
            }
        }
    }

    // Local Backup & Restore Sheet
    if (showBackupSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showBackupSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Backup & restore", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "Save a local ZIP archive of your kept screenshots, notes, collections, and per-app rules.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = {
                        showBackupSheet = false
                        onExportZipBackup()
                    },
                    shape = CircleShape,
                    contentPadding = PaddingValues(vertical = 12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_export_zip_btn")
                ) {
                    Text("Export local ZIP backup")
                }
                OutlinedButton(
                    onClick = {
                        showBackupSheet = false
                        onRestoreZipBackup()
                    },
                    shape = CircleShape,
                    contentPadding = PaddingValues(vertical = 12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_restore_zip_btn")
                ) {
                    Text("Restore from ZIP archive")
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    if (showCustomTimeoutDialog) {
        AlertDialog(
            onDismissRequest = { showCustomTimeoutDialog = false },
            title = { Text("Custom") },
            text = {
                OutlinedTextField(
                    value = customTimeoutInput,
                    onValueChange = { customTimeoutInput = it.filter { ch -> ch.isDigit() || ch == '.' } },
                    singleLine = true,
                    label = { Text("Seconds") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val sec = customTimeoutInput.toFloatOrNull()
                    if (sec != null && sec > 0f) {
                        onSetHudTimeoutMillis((sec * 1000f).toLong())
                    }
                    showCustomTimeoutDialog = false
                }) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = { showCustomTimeoutDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Clear vault history?") },
            text = { Text("This removes AnyShot's index and active timers without deleting kept gallery screenshots.") },
            confirmButton = {
                Button(
                    onClick = {
                        onClearHistory()
                        showClearDialog = false
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = semantic.crimson)
                ) {
                    Text("Clear")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
}

@Composable
private fun SettingToggleRow(
    @DrawableRes iconRes: Int,
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    iconBg: Color = MaterialTheme.colorScheme.primaryContainer,
    iconTint: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ExpressiveIconBadge(
            iconRes = iconRes,
            containerColor = iconBg,
            contentColor = iconTint
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        ZenithExpressiveSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun PrivilegeToggleRow(
    iconRes: Int,
    title: String,
    subtitle: String,
    isActive: Boolean,
    checked: Boolean,
    testTag: String,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.55f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box {
            ExpressiveIconBadge(
                iconRes = iconRes,
                containerColor = if (enabled) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                },
                contentColor = if (enabled) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(11.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(1.5.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            !enabled -> MaterialTheme.colorScheme.outlineVariant
                            isActive -> Color(0xFF22C55E)
                            else -> Color(0xFFEF4444)
                        }
                    )
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        ZenithExpressiveSwitch(
            checked = if (enabled) checked else false,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
