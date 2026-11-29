package com.anyshot.app.ui.screens

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.EnergySavingsLeaf
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SettingsBrightness
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anyshot.app.BuildConfig
import com.anyshot.app.data.AppSettings
import com.anyshot.app.data.AppThemeMode
import com.anyshot.app.data.HudPosition
import com.anyshot.app.data.HudPrimaryAction
import com.anyshot.app.data.MonitorEngineMode
import com.anyshot.app.ui.components.NativeSectionCard
import com.anyshot.app.ui.components.NativeSectionLabel
import com.anyshot.app.ui.components.StatusPill
import com.anyshot.app.ui.components.ZenithExpressiveSwitch
import com.anyshot.app.ui.components.ZenithSlidingSegmentedControl
import com.anyshot.app.ui.theme.AppTheme
import com.anyshot.app.widget.AnyShotSearchWidgetProvider

@Immutable
data class PermissionHealthStatus(
    val hasMediaAccess: Boolean,
    val hasOverlayAccess: Boolean,
    val hasNotificationsAccess: Boolean,
    val hasSilentStorageAccess: Boolean,
    val hasAccessibilityAccess: Boolean
)

private val HudTimeoutPresets = listOf(5 to "5s", 8 to "8s", 12 to "12s", 0 to "Manual")
private val HudRowShape = RoundedCornerShape(12.dp)

/**
 * Tab 3: Cleanly grouped Settings screen (4 sections):
 * 1. Capture Engine
 * 2. Floating HUD
 * 3. Privacy, Storage & Backup
 * 4. Appearance & Diagnostics
 *
 * Uses a single `verticalScroll` Column with isolated section composables and immutable
 * `AppSettings` so scrolling performs zero subcomposition/layout work (locked 120Hz).
 */
@Composable
fun ControlCenterScreen(
    settings: AppSettings,
    permissions: PermissionHealthStatus,
    onSetMonitoringArmed: (Boolean) -> Unit,
    onSetEngineMode: (MonitorEngineMode) -> Unit,
    onSetSuppressPopup: (Boolean) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onSetOverlayEnabled: (Boolean) -> Unit,
    onSetHudPosition: (HudPosition) -> Unit,
    onMoveHudAction: (HudPrimaryAction, Int) -> Unit,
    onResetHudOrder: () -> Unit,
    onSetHudTimeout: (Int) -> Unit,
    onSetHapticsEnabled: (Boolean) -> Unit,
    onPreviewHud: () -> Unit,
    onSetBiometricVault: (Boolean) -> Unit,
    onOpenAllFilesAccess: () -> Unit,
    onRequestMediaPermission: () -> Unit,
    onOpenOverlayPermission: () -> Unit,
    onRequestNotificationsPermission: () -> Unit,
    onExportZipBackup: () -> Unit,
    onRestoreZipBackup: () -> Unit,
    onPickSafSyncFolder: () -> Unit,
    onSyncSafFolderNow: () -> Unit,
    onSetThemeMode: (AppThemeMode) -> Unit,
    onSetMaxRefreshRate: (Boolean) -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = AppTheme.semantic
    val scrollState = rememberScrollState()
    var showClearDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Settings",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground
        )

        CaptureEngineSection(
            monitorArmed = settings.monitorArmed,
            engineMode = settings.engineMode,
            suppressSystemPopup = settings.suppressSystemPopup,
            hapticsEnabled = settings.hapticsEnabled,
            hasAccessibilityAccess = permissions.hasAccessibilityAccess,
            onSetMonitoringArmed = onSetMonitoringArmed,
            onSetEngineMode = onSetEngineMode,
            onSetSuppressPopup = onSetSuppressPopup,
            onOpenAccessibilitySettings = onOpenAccessibilitySettings
        )

        FloatingHudSection(
            overlayEnabled = settings.overlayEnabled,
            hudPosition = settings.hudPosition,
            hudPrimaryOrder = settings.hudPrimaryOrder,
            hudTimeoutSeconds = settings.hudTimeoutSeconds,
            hapticsEnabled = settings.hapticsEnabled,
            onSetOverlayEnabled = onSetOverlayEnabled,
            onSetHudPosition = onSetHudPosition,
            onMoveHudAction = onMoveHudAction,
            onResetHudOrder = onResetHudOrder,
            onSetHudTimeout = onSetHudTimeout,
            onSetHapticsEnabled = onSetHapticsEnabled,
            onPreviewHud = onPreviewHud
        )

        PrivacyStorageSection(
            biometricVaultEnabled = settings.biometricVaultEnabled,
            hapticsEnabled = settings.hapticsEnabled,
            hasSilentStorageAccess = permissions.hasSilentStorageAccess,
            safSyncTreeUri = settings.safSyncTreeUri,
            onSetBiometricVault = onSetBiometricVault,
            onOpenAllFilesAccess = onOpenAllFilesAccess,
            onExportZipBackup = onExportZipBackup,
            onRestoreZipBackup = onRestoreZipBackup,
            onPickSafSyncFolder = onPickSafSyncFolder,
            onSyncSafFolderNow = onSyncSafFolderNow
        )

        AppearanceDiagnosticsSection(
            themeMode = settings.themeMode,
            maxRefreshRateEnabled = settings.maxRefreshRateEnabled,
            hapticsEnabled = settings.hapticsEnabled,
            permissions = permissions,
            onSetThemeMode = onSetThemeMode,
            onSetMaxRefreshRate = onSetMaxRefreshRate,
            onRequestMediaPermission = onRequestMediaPermission,
            onOpenOverlayPermission = onOpenOverlayPermission,
            onRequestNotificationsPermission = onRequestNotificationsPermission,
            onOpenAllFilesAccess = onOpenAllFilesAccess,
            onOpenAccessibilitySettings = onOpenAccessibilitySettings,
            onRequestClearHistory = { showClearDialog = true }
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Clear Vault History?") },
            text = { Text("This clears AnyShot's database records and pending timers without deleting kept gallery files.") },
            confirmButton = {
                Button(
                    onClick = {
                        onClearHistory()
                        showClearDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = semantic.crimson)
                ) {
                    Text("Clear")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun CaptureEngineSection(
    monitorArmed: Boolean,
    engineMode: MonitorEngineMode,
    suppressSystemPopup: Boolean,
    hapticsEnabled: Boolean,
    hasAccessibilityAccess: Boolean,
    onSetMonitoringArmed: (Boolean) -> Unit,
    onSetEngineMode: (MonitorEngineMode) -> Unit,
    onSetSuppressPopup: (Boolean) -> Unit,
    onOpenAccessibilitySettings: () -> Unit
) {
    val context = LocalContext.current
    val semantic = AppTheme.semantic

    Column {
        NativeSectionLabel("Capture Engine")
        NativeSectionCard {
            SettingToggleRow(
                title = "Master Monitoring",
                subtitle = if (monitorArmed) "Watching for new screenshots automatically" else "Monitoring paused",
                checked = monitorArmed,
                hapticsEnabled = hapticsEnabled,
                testTag = "settings_master_arm_switch",
                onCheckedChange = onSetMonitoringArmed
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = semantic.border)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Engine mode", style = MaterialTheme.typography.titleSmall)
                StatusPill(
                    label = if (engineMode == MonitorEngineMode.ZERO_BATTERY) "0% idle RAM" else "Instant inotify",
                    color = if (engineMode == MonitorEngineMode.ZERO_BATTERY) semantic.mint else semantic.cyan,
                    bgColor = if (engineMode == MonitorEngineMode.ZERO_BATTERY) semantic.mintBg else semantic.cyanBg
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            ZenithSlidingSegmentedControl(
                items = MonitorEngineMode.entries,
                selectedItem = engineMode,
                onSelect = onSetEngineMode,
                labelProvider = { it.label },
                iconProvider = {
                    if (it == MonitorEngineMode.ZERO_BATTERY) Icons.Rounded.EnergySavingsLeaf else Icons.Rounded.Bolt
                },
                testTagProvider = { "engine_mode_${it.name.lowercase()}" },
                hapticsEnabled = hapticsEnabled
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = semantic.border)

            SettingToggleRow(
                title = "Multi-OEM Popup Suppressor",
                subtitle = if (hasAccessibilityAccess) {
                    "Active · Replaces stock popup & tags source apps"
                } else {
                    "Tap 'Configure' to enable Accessibility service"
                },
                checked = suppressSystemPopup,
                hapticsEnabled = hapticsEnabled,
                testTag = "settings_suppress_popup_switch",
                onCheckedChange = { enabled ->
                    onSetSuppressPopup(enabled)
                    if (enabled && !hasAccessibilityAccess) {
                        onOpenAccessibilitySettings()
                    }
                }
            )
            if (!hasAccessibilityAccess) {
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedButton(
                    onClick = onOpenAccessibilitySettings,
                    modifier = Modifier.testTag("settings_accessibility_btn")
                ) {
                    Text("Configure Accessibility Service")
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = semantic.border)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        Toast.makeText(
                            context,
                            "Pull down Android Quick Settings, tap Edit, and drag the 'AnyShot' tile into your panel.",
                            Toast.LENGTH_LONG
                        ).show()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("settings_qs_tile_btn")
                ) {
                    Text("QS Tile Tip", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            val awm = AppWidgetManager.getInstance(context)
                            val provider = ComponentName(context, AnyShotSearchWidgetProvider::class.java)
                            if (awm.isRequestPinAppWidgetSupported) {
                                awm.requestPinAppWidget(provider, null, null)
                            } else {
                                Toast.makeText(context, "Add the AnyShot Search widget from your launcher", Toast.LENGTH_SHORT).show()
                            }
                        } else {
                            Toast.makeText(context, "Add the AnyShot Search widget from your launcher", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("settings_pin_widget_btn")
                ) {
                    Icon(Icons.Rounded.Widgets, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Pin Widget", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun FloatingHudSection(
    overlayEnabled: Boolean,
    hudPosition: HudPosition,
    hudPrimaryOrder: List<HudPrimaryAction>,
    hudTimeoutSeconds: Int,
    hapticsEnabled: Boolean,
    onSetOverlayEnabled: (Boolean) -> Unit,
    onSetHudPosition: (HudPosition) -> Unit,
    onMoveHudAction: (HudPrimaryAction, Int) -> Unit,
    onResetHudOrder: () -> Unit,
    onSetHudTimeout: (Int) -> Unit,
    onSetHapticsEnabled: (Boolean) -> Unit,
    onPreviewHud: () -> Unit
) {
    val semantic = AppTheme.semantic
    val rowBg = MaterialTheme.colorScheme.surfaceVariant

    Column {
        NativeSectionLabel("Floating HUD")
        NativeSectionCard {
            SettingToggleRow(
                title = "Show floating HUD on capture",
                subtitle = "120Hz pure native View bar with 5 quick actions",
                checked = overlayEnabled,
                hapticsEnabled = hapticsEnabled,
                testTag = "settings_hud_toggle",
                onCheckedChange = onSetOverlayEnabled
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = semantic.border)

            Text("HUD position", style = MaterialTheme.typography.titleSmall)
            Spacer(modifier = Modifier.height(8.dp))
            ZenithSlidingSegmentedControl(
                items = HudPosition.entries,
                selectedItem = hudPosition,
                onSelect = onSetHudPosition,
                labelProvider = {
                    when (it) {
                        HudPosition.BOTTOM_DOCK -> "Bottom"
                        HudPosition.TOP_ISLAND -> "Top"
                        HudPosition.RIGHT_VERTICAL -> "Vertical"
                    }
                },
                testTagProvider = { "hud_pos_${it.name.lowercase()}" },
                hapticsEnabled = hapticsEnabled
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = semantic.border)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("5 Primary HUD Icons (order)", style = MaterialTheme.typography.titleSmall)
                TextButton(onClick = onResetHudOrder) { Text("Reset") }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                hudPrimaryOrder.forEachIndexed { idx, action ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(HudRowShape)
                            .background(rowBg)
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${idx + 1}. ${action.label}",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { onMoveHudAction(action, -1) },
                            enabled = idx > 0
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Move earlier", modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = { onMoveHudAction(action, 1) },
                            enabled = idx < hudPrimaryOrder.lastIndex
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = "Move later", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = semantic.border)

            Text("Auto-hide timeout", style = MaterialTheme.typography.titleSmall)
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HudTimeoutPresets.forEach { (sec, label) ->
                    FilterChip(
                        selected = hudTimeoutSeconds == sec,
                        onClick = { onSetHudTimeout(sec) },
                        label = { Text(label) }
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = semantic.border)

            SettingToggleRow(
                title = "Haptic feedback",
                subtitle = "Crisp tactile clicks on HUD & controls",
                checked = hapticsEnabled,
                hapticsEnabled = hapticsEnabled,
                testTag = "settings_haptics_switch",
                onCheckedChange = onSetHapticsEnabled
            )

            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = onPreviewHud,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_preview_hud_btn")
            ) {
                Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Live HUD Preview")
            }
        }
    }
}

@Composable
private fun PrivacyStorageSection(
    biometricVaultEnabled: Boolean,
    hapticsEnabled: Boolean,
    hasSilentStorageAccess: Boolean,
    safSyncTreeUri: String,
    onSetBiometricVault: (Boolean) -> Unit,
    onOpenAllFilesAccess: () -> Unit,
    onExportZipBackup: () -> Unit,
    onRestoreZipBackup: () -> Unit,
    onPickSafSyncFolder: () -> Unit,
    onSyncSafFolderNow: () -> Unit
) {
    val semantic = AppTheme.semantic

    Column {
        NativeSectionLabel("Privacy, Storage & Backup")
        NativeSectionCard {
            SettingToggleRow(
                title = "Biometric Private Vault (.nomedia)",
                subtitle = "Require fingerprint / face unlock to view hidden Private screenshots",
                checked = biometricVaultEnabled,
                hapticsEnabled = hapticsEnabled,
                testTag = "settings_biometric_vault_switch",
                onCheckedChange = onSetBiometricVault
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = semantic.border)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Deletion Engine", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = if (hasSilentStorageAccess) {
                            "Silent mode active via All Files Access"
                        } else {
                            "Play-Safe MediaStore prompt mode (Android 11+)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (!hasSilentStorageAccess) {
                    TextButton(onClick = onOpenAllFilesAccess) { Text("Grant Silent") }
                } else {
                    StatusPill("Silent", semantic.mint, semantic.mintBg)
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = semantic.border)

            Text("Offline Backup & Local Folder Sync", style = MaterialTheme.typography.titleSmall)
            Text(
                "100% offline · Zero cloud servers or internet access.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onExportZipBackup,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("settings_export_zip_btn")
                ) {
                    Icon(Icons.Rounded.Archive, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("ZIP Backup")
                }
                OutlinedButton(
                    onClick = onRestoreZipBackup,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("settings_restore_zip_btn")
                ) {
                    Icon(Icons.Rounded.Unarchive, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Restore")
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onPickSafSyncFolder,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("settings_saf_pick_btn")
                ) {
                    Icon(Icons.Rounded.FolderCopy, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (safSyncTreeUri.isBlank()) "Pick Sync Folder" else "Change Folder", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (safSyncTreeUri.isNotBlank()) {
                    Button(
                        onClick = onSyncSafFolderNow,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_saf_sync_now_btn")
                    ) {
                        Icon(Icons.Rounded.Sync, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Sync Now")
                    }
                }
            }
        }
    }
}

@Composable
private fun AppearanceDiagnosticsSection(
    themeMode: AppThemeMode,
    maxRefreshRateEnabled: Boolean,
    hapticsEnabled: Boolean,
    permissions: PermissionHealthStatus,
    onSetThemeMode: (AppThemeMode) -> Unit,
    onSetMaxRefreshRate: (Boolean) -> Unit,
    onRequestMediaPermission: () -> Unit,
    onOpenOverlayPermission: () -> Unit,
    onRequestNotificationsPermission: () -> Unit,
    onOpenAllFilesAccess: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onRequestClearHistory: () -> Unit
) {
    val semantic = AppTheme.semantic

    Column {
        NativeSectionLabel("Appearance & Diagnostics")
        NativeSectionCard {
            Text("Theme", style = MaterialTheme.typography.titleSmall)
            Spacer(modifier = Modifier.height(8.dp))
            ZenithSlidingSegmentedControl(
                items = AppThemeMode.entries,
                selectedItem = themeMode,
                onSelect = onSetThemeMode,
                labelProvider = { it.label },
                iconProvider = {
                    when (it) {
                        AppThemeMode.SYSTEM -> Icons.Rounded.SettingsBrightness
                        AppThemeMode.DARK -> Icons.Rounded.DarkMode
                        AppThemeMode.LIGHT -> Icons.Rounded.LightMode
                    }
                },
                testTagProvider = { "theme_mode_${it.name.lowercase()}" },
                hapticsEnabled = hapticsEnabled
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = semantic.border)

            SettingToggleRow(
                title = "Max display refresh rate (120Hz)",
                subtitle = "Request highest supported refresh mode for fluid animations",
                checked = maxRefreshRateEnabled,
                hapticsEnabled = hapticsEnabled,
                testTag = "settings_refresh_rate_switch",
                onCheckedChange = onSetMaxRefreshRate
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = semantic.border)

            Text("Permission Health", style = MaterialTheme.typography.titleSmall)
            Spacer(modifier = Modifier.height(8.dp))
            PermissionChecklistRow("Screenshots / Media Access", permissions.hasMediaAccess, onRequestMediaPermission)
            PermissionChecklistRow("Display Over Other Apps (HUD & Pin)", permissions.hasOverlayAccess, onOpenOverlayPermission)
            PermissionChecklistRow("Notifications (Reminders & Alerts)", permissions.hasNotificationsAccess, onRequestNotificationsPermission)
            PermissionChecklistRow("All Files Access (Silent Delete)", permissions.hasSilentStorageAccess, onOpenAllFilesAccess)
            PermissionChecklistRow("Accessibility (Popup Suppressor & App Rules)", permissions.hasAccessibilityAccess, onOpenAccessibilitySettings)

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = semantic.border)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.CloudOff, null, tint = semantic.mint, modifier = Modifier.size(18.dp))
                    Text(
                        text = "AnyShot v${BuildConfig.VERSION_NAME} (Offline)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(
                    onClick = onRequestClearHistory,
                    modifier = Modifier.testTag("settings_clear_history_btn")
                ) {
                    Icon(Icons.Rounded.DeleteSweep, null, tint = semantic.crimson, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Clear History", color = semantic.crimson)
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    hapticsEnabled: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        ZenithExpressiveSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            hapticsEnabled = hapticsEnabled,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun PermissionChecklistRow(
    label: String,
    granted: Boolean,
    onFix: () -> Unit
) {
    val semantic = AppTheme.semantic
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                contentDescription = null,
                tint = if (granted) semantic.mint else semantic.amber,
                modifier = Modifier.size(18.dp)
            )
            Text(label, style = MaterialTheme.typography.bodySmall)
        }
        if (!granted) {
            TextButton(onClick = onFix, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                Text("Fix")
            }
        } else {
            Text("Ready", style = MaterialTheme.typography.labelSmall, color = semantic.mint)
        }
    }
}
