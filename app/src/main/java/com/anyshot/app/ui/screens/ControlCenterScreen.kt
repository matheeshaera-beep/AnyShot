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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SettingsBrightness
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.anyshot.app.ui.components.ExpressiveGroupedCard
import com.anyshot.app.ui.components.ExpressiveIconBadge
import com.anyshot.app.ui.components.ExpressiveMorphChip
import com.anyshot.app.ui.components.GroupedCardPosition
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
private val HudRowShape = RoundedCornerShape(16.dp)

/**
 * Tab 3: Zenith-inspired Material 3 Expressive Settings screen.
 * Uses connected pill-stack grouped cards (26dp outer corners, 8dp inner corners, 3dp gaps),
 * soft tonal icon badges, and single-pass verticalScroll for locked 120Hz fluidity.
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
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 118.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "100% offline · Material You Expressive",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            StatusPill(
                label = "v${BuildConfig.VERSION_NAME}",
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                bgColor = MaterialTheme.colorScheme.primaryContainer,
                mono = true
            )
        }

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
                    shape = CircleShape,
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

    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        NativeSectionLabel("Capture Engine")

        ExpressiveGroupedCard(position = GroupedCardPosition.TOP) {
            ExpressiveSettingToggleRow(
                icon = Icons.Rounded.PowerSettingsNew,
                iconBg = MaterialTheme.colorScheme.primaryContainer,
                iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                title = "Master Monitoring",
                subtitle = if (monitorArmed) "Watching for new screenshots automatically" else "Monitoring paused",
                checked = monitorArmed,
                hapticsEnabled = hapticsEnabled,
                testTag = "settings_master_arm_switch",
                onCheckedChange = onSetMonitoringArmed
            )
        }

        ExpressiveGroupedCard(position = GroupedCardPosition.MIDDLE) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ExpressiveIconBadge(
                        icon = if (engineMode == MonitorEngineMode.ZERO_BATTERY) Icons.Rounded.EnergySavingsLeaf else Icons.Rounded.Bolt,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text("Engine mode", style = MaterialTheme.typography.titleSmall)
                }
                StatusPill(
                    label = if (engineMode == MonitorEngineMode.ZERO_BATTERY) "0% idle RAM" else "Instant",
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    bgColor = MaterialTheme.colorScheme.secondaryContainer
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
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
        }

        ExpressiveGroupedCard(position = GroupedCardPosition.MIDDLE) {
            ExpressiveSettingToggleRow(
                icon = Icons.Rounded.VisibilityOff,
                iconBg = MaterialTheme.colorScheme.tertiaryContainer,
                iconTint = MaterialTheme.colorScheme.onTertiaryContainer,
                title = "Multi-OEM Popup Suppressor",
                subtitle = if (hasAccessibilityAccess) {
                    "Active · Replaces stock popup & tags source apps"
                } else {
                    "Enable Accessibility service to hide stock popup"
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
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onOpenAccessibilitySettings,
                    shape = CircleShape,
                    modifier = Modifier.testTag("settings_accessibility_btn")
                ) {
                    Text("Configure Accessibility Service")
                }
            }
        }

        ExpressiveGroupedCard(position = GroupedCardPosition.BOTTOM) {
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
                    shape = CircleShape,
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
                    shape = CircleShape,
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
    val rowBg = MaterialTheme.colorScheme.surfaceContainerHigh

    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        NativeSectionLabel("Floating HUD")

        ExpressiveGroupedCard(position = GroupedCardPosition.TOP) {
            ExpressiveSettingToggleRow(
                icon = Icons.Rounded.Layers,
                iconBg = MaterialTheme.colorScheme.primaryContainer,
                iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                title = "Show floating HUD on capture",
                subtitle = "120Hz native floating pill with 5 quick actions",
                checked = overlayEnabled,
                hapticsEnabled = hapticsEnabled,
                testTag = "settings_hud_toggle",
                onCheckedChange = onSetOverlayEnabled
            )
        }

        ExpressiveGroupedCard(position = GroupedCardPosition.MIDDLE) {
            Text("HUD position", style = MaterialTheme.typography.titleSmall)
            Spacer(modifier = Modifier.height(10.dp))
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
        }

        ExpressiveGroupedCard(position = GroupedCardPosition.MIDDLE) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ExpressiveIconBadge(
                        icon = Icons.Rounded.Tune,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        size = 36.dp,
                        iconSize = 18.dp
                    )
                    Text("5 Primary HUD Icons", style = MaterialTheme.typography.titleSmall)
                }
                TextButton(onClick = onResetHudOrder) { Text("Reset") }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                hudPrimaryOrder.forEachIndexed { idx, action ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(HudRowShape)
                            .background(rowBg)
                            .padding(horizontal = 14.dp, vertical = 4.dp),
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
        }

        ExpressiveGroupedCard(position = GroupedCardPosition.MIDDLE) {
            Text("Auto-hide timeout", style = MaterialTheme.typography.titleSmall)
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HudTimeoutPresets.forEach { (sec, label) ->
                    ExpressiveMorphChip(
                        label = label,
                        selected = hudTimeoutSeconds == sec,
                        hapticsEnabled = hapticsEnabled,
                        onClick = { onSetHudTimeout(sec) }
                    )
                }
            }
        }

        ExpressiveGroupedCard(position = GroupedCardPosition.BOTTOM) {
            ExpressiveSettingToggleRow(
                icon = Icons.Rounded.Vibration,
                iconBg = MaterialTheme.colorScheme.tertiaryContainer,
                iconTint = MaterialTheme.colorScheme.onTertiaryContainer,
                title = "Haptic feedback",
                subtitle = "Crisp tactile clicks on HUD & controls",
                checked = hapticsEnabled,
                hapticsEnabled = hapticsEnabled,
                testTag = "settings_haptics_switch",
                onCheckedChange = onSetHapticsEnabled
            )

            Spacer(modifier = Modifier.height(14.dp))
            Button(
                onClick = onPreviewHud,
                shape = CircleShape,
                contentPadding = PaddingValues(vertical = 13.dp),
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
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        NativeSectionLabel("Privacy, Storage & Backup")

        ExpressiveGroupedCard(position = GroupedCardPosition.TOP) {
            ExpressiveSettingToggleRow(
                icon = Icons.Rounded.Fingerprint,
                iconBg = MaterialTheme.colorScheme.primaryContainer,
                iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                title = "Biometric Private Vault (.nomedia)",
                subtitle = "Require fingerprint or face unlock for Private screenshots",
                checked = biometricVaultEnabled,
                hapticsEnabled = hapticsEnabled,
                testTag = "settings_biometric_vault_switch",
                onCheckedChange = onSetBiometricVault
            )
        }

        ExpressiveGroupedCard(position = GroupedCardPosition.MIDDLE) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ExpressiveIconBadge(
                    icon = Icons.Rounded.Security,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                )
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
                    TextButton(onClick = onOpenAllFilesAccess) { Text("Grant") }
                } else {
                    StatusPill(
                        "Silent",
                        MaterialTheme.colorScheme.onSecondaryContainer,
                        MaterialTheme.colorScheme.secondaryContainer
                    )
                }
            }
        }

        ExpressiveGroupedCard(position = GroupedCardPosition.BOTTOM) {
            Text("Offline Backup & Local Folder Sync", style = MaterialTheme.typography.titleSmall)
            Text(
                "100% offline · Zero cloud servers or internet access.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onExportZipBackup,
                    shape = CircleShape,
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
                    shape = CircleShape,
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
                    shape = CircleShape,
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
                        shape = CircleShape,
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
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        NativeSectionLabel("Appearance & Diagnostics")

        ExpressiveGroupedCard(position = GroupedCardPosition.TOP) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ExpressiveIconBadge(
                    icon = Icons.Rounded.Palette,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    size = 36.dp,
                    iconSize = 18.dp
                )
                Text("Material You Theme", style = MaterialTheme.typography.titleSmall)
            }
            Spacer(modifier = Modifier.height(10.dp))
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
        }

        ExpressiveGroupedCard(position = GroupedCardPosition.MIDDLE) {
            ExpressiveSettingToggleRow(
                icon = Icons.Rounded.Speed,
                iconBg = MaterialTheme.colorScheme.secondaryContainer,
                iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                title = "Max display refresh rate (120Hz)",
                subtitle = "Request highest supported refresh mode for fluid physics",
                checked = maxRefreshRateEnabled,
                hapticsEnabled = hapticsEnabled,
                testTag = "settings_refresh_rate_switch",
                onCheckedChange = onSetMaxRefreshRate
            )
        }

        ExpressiveGroupedCard(position = GroupedCardPosition.MIDDLE) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ExpressiveIconBadge(
                    icon = Icons.Rounded.VerifiedUser,
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    size = 36.dp,
                    iconSize = 18.dp
                )
                Text("Permission Health", style = MaterialTheme.typography.titleSmall)
            }
            Spacer(modifier = Modifier.height(10.dp))
            PermissionChecklistRow("Screenshots / Media Access", permissions.hasMediaAccess, onRequestMediaPermission)
            PermissionChecklistRow("Display Over Other Apps (HUD & Pin)", permissions.hasOverlayAccess, onOpenOverlayPermission)
            PermissionChecklistRow("Notifications (Reminders & Alerts)", permissions.hasNotificationsAccess, onRequestNotificationsPermission)
            PermissionChecklistRow("All Files Access (Silent Delete)", permissions.hasSilentStorageAccess, onOpenAllFilesAccess)
            PermissionChecklistRow("Accessibility (Popup Suppressor & App Rules)", permissions.hasAccessibilityAccess, onOpenAccessibilitySettings)
        }

        ExpressiveGroupedCard(position = GroupedCardPosition.BOTTOM) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.CloudOff, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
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
                    Icon(Icons.Rounded.DeleteSweep, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Clear History", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun ExpressiveSettingToggleRow(
    icon: ImageVector,
    iconBg: Color,
    iconTint: Color,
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
        ExpressiveIconBadge(
            icon = icon,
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
                tint = if (granted) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(18.dp)
            )
            Text(label, style = MaterialTheme.typography.bodySmall)
        }
        if (!granted) {
            TextButton(onClick = onFix, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                Text("Fix")
            }
        } else {
            Text("Ready", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
        }
    }
}
