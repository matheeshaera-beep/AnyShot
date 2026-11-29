package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AlignHorizontalRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AppThemeMode
import com.example.data.HudPosition
import com.example.data.MonitorEngineMode
import com.example.data.UserSettings
import com.example.ui.components.ZenithExpressiveSwitch
import com.example.ui.components.ZenithSlidingSegmentedControl
import com.example.ui.components.zenithBounceClickable
import com.example.ui.theme.AppTheme

private data class PermissionEntry(
    val icon: ImageVector,
    val title: String,
    val isGranted: Boolean,
    val testTag: String,
    val onGrant: () -> Unit
)

private val RULE_OPTIONS = listOf(-1L to "Ask", 1L to "1m", 5L to "5m", 15L to "15m", 60L to "1h", 1440L to "24h")

@Composable
fun PermissionsBannerCard(
    hasMediaReadPermission: Boolean,
    hasOverlayPermission: Boolean,
    hasAllFilesPermission: Boolean,
    hasNotificationPermission: Boolean,
    hasPopupSuppressorEnabled: Boolean,
    requirePopupSuppressor: Boolean,
    onRequestMediaRead: () -> Unit,
    onRequestNotification: () -> Unit,
    onRequestOverlay: () -> Unit,
    onRequestAllFiles: () -> Unit,
    onRequestPopupSuppressor: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = AppTheme.semantic
    var expanded by remember { mutableStateOf(true) }

    val items = buildList {
        add(PermissionEntry(Icons.Rounded.PhotoLibrary, "Photos access", hasMediaReadPermission, "grant_media_read_button", onRequestMediaRead))
        add(PermissionEntry(Icons.Rounded.Layers, "Display over apps", hasOverlayPermission, "grant_overlay_button", onRequestOverlay))
        if (requirePopupSuppressor) {
            add(PermissionEntry(Icons.Rounded.VisibilityOff, "Hide system popup", hasPopupSuppressorEnabled, "grant_suppressor_button", onRequestPopupSuppressor))
        }
        add(PermissionEntry(Icons.Rounded.FolderOpen, "All files access", hasAllFilesPermission, "grant_storage_button", onRequestAllFiles))
        add(PermissionEntry(Icons.Rounded.Notifications, "Notifications", hasNotificationPermission, "grant_notifications_button", onRequestNotification))
    }

    val missingCount = items.count { !it.isGranted }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = semantic.crimsonBg.copy(alpha = 0.52f),
        border = BorderStroke(1.dp, semantic.crimson.copy(alpha = 0.30f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 40.dp)
                    .zenithBounceClickable(pressedScale = 0.98f, onClick = { expanded = !expanded }),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = semantic.crimson,
                        modifier = Modifier.size(19.dp)
                    )
                    Text(
                        text = stringResource(R.string.permissions_required_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = semantic.crimson
                    )
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(semantic.crimson.copy(alpha = 0.16f))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "$missingCount left",
                            style = MaterialTheme.typography.labelSmall,
                            color = semantic.crimson
                        )
                    }
                }

                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = semantic.crimson,
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer { rotationZ = if (expanded) 180f else 0f }
                )
            }

            if (expanded) {
                Column(modifier = Modifier.padding(top = 10.dp)) {
                    items.forEachIndexed { index, item ->
                        PermissionRow(item)
                        if (index < items.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 6.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(item: PermissionEntry) {
    val semantic = AppTheme.semantic
    val iconBg = if (item.isGranted) semantic.mintBg else MaterialTheme.colorScheme.surface
    val iconTint = if (item.isGranted) semantic.mint else MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(iconBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        if (item.isGranted) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = "Allowed",
                tint = semantic.mint,
                modifier = Modifier
                    .padding(end = 6.dp)
                    .size(20.dp)
            )
        } else {
            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = 36.dp)
                    .zenithBounceClickable(pressedScale = 0.92f, onClick = item.onGrant)
                    .clip(CircleShape)
                    .background(semantic.crimson)
                    .testTag(item.testTag)
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Allow",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White
                )
            }
        }
    }
}

@Composable
fun SettingsScreenSection(
    settings: UserSettings,
    hasOverlayPermission: Boolean,
    hasPopupSuppressorEnabled: Boolean,
    onSelectEngineMode: (MonitorEngineMode) -> Unit,
    onSelectHudPosition: (HudPosition) -> Unit,
    onToggleSuppressSystemPopup: (Boolean) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onSelectDefaultMinutes: (Long) -> Unit,
    onToggleOverlay: (Boolean) -> Unit,
    onToggleHaptics: (Boolean) -> Unit,
    onSelectThemeMode: (AppThemeMode) -> Unit,
    onPreviewHud: () -> Unit,
    onClearDatabase: () -> Unit
) {
    val semantic = AppTheme.semantic
    var showClearDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Group 1: Detection & Auto-delete
        SettingsCardGroup(title = "Detection") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bolt,
                        contentDescription = null,
                        tint = semantic.mint,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Engine mode",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(semantic.mintBg)
                        .padding(horizontal = 9.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = if (settings.engineMode == MonitorEngineMode.ZERO_BATTERY) "0% idle" else "Instant",
                        style = MaterialTheme.typography.labelSmall,
                        color = semantic.mint
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            ZenithSlidingSegmentedControl(
                items = MonitorEngineMode.entries,
                selectedItem = settings.engineMode,
                onSelect = onSelectEngineMode,
                labelProvider = { it.label },
                testTagProvider = { "engine_mode_${it.key}" },
                activeAccentColor = semantic.mint,
                hapticsEnabled = settings.hapticsEnabled
            )

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 14.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Timer,
                    contentDescription = null,
                    tint = semantic.amber,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Default timer",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                RULE_OPTIONS.forEach { (minutes, label) ->
                    val active = settings.defaultAutoDeleteMinutes == minutes
                    val pillBg = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
                    val pillFg = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 42.dp)
                            .zenithBounceClickable(
                                pressedScale = 0.89f,
                                hapticEnabled = settings.hapticsEnabled,
                                onClick = { onSelectDefaultMinutes(minutes) }
                            )
                            .clip(RoundedCornerShape(if (active) 20.dp else 12.dp))
                            .background(pillBg)
                            .testTag("default_rule_${label.uppercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            color = pillFg
                        )
                    }
                }
            }
        }

        // Group 2: Floating Menu
        SettingsCardGroup(title = "Floating menu") {
            ZenithSlidingSegmentedControl(
                items = HudPosition.entries,
                selectedItem = settings.hudPosition,
                onSelect = onSelectHudPosition,
                labelProvider = { it.label },
                iconProvider = { pos ->
                    when (pos) {
                        HudPosition.BOTTOM_DOCK -> Icons.Rounded.VerticalAlignBottom
                        HudPosition.TOP_ISLAND -> Icons.Rounded.VerticalAlignTop
                        HudPosition.RIGHT_VERTICAL -> Icons.Rounded.AlignHorizontalRight
                    }
                },
                testTagProvider = { "hud_pos_${it.key}" },
                hapticsEnabled = settings.hapticsEnabled
            )

            Spacer(modifier = Modifier.height(10.dp))

            SettingSwitchRow(
                icon = Icons.Rounded.Layers,
                title = "Show floating menu",
                checked = settings.overlayEnabled,
                hapticsEnabled = settings.hapticsEnabled,
                testTag = "toggle_overlay_hud",
                onCheckedChange = onToggleOverlay
            )

            if (!settings.hudPosition.isVertical) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                SettingSwitchRow(
                    icon = Icons.Rounded.VisibilityOff,
                    title = "Hide system popup",
                    badge = if (!hasPopupSuppressorEnabled) "Setup" else null,
                    checked = settings.suppressSystemPopup && hasPopupSuppressorEnabled,
                    hapticsEnabled = settings.hapticsEnabled,
                    testTag = "toggle_suppress_system_popup",
                    onCheckedChange = { checked ->
                        if (checked && !hasPopupSuppressorEnabled) {
                            onToggleSuppressSystemPopup(true)
                            onOpenAccessibilitySettings()
                        } else {
                            onToggleSuppressSystemPopup(checked)
                        }
                    }
                )
            }
        }

        // Group 3: Appearance & Feedback
        SettingsCardGroup(title = "Appearance") {
            ZenithSlidingSegmentedControl(
                items = AppThemeMode.entries,
                selectedItem = settings.themeMode,
                onSelect = onSelectThemeMode,
                labelProvider = { it.label },
                iconProvider = { mode ->
                    when (mode) {
                        AppThemeMode.SYSTEM -> Icons.Rounded.AutoAwesome
                        AppThemeMode.DARK -> Icons.Rounded.DarkMode
                        AppThemeMode.LIGHT -> Icons.Rounded.LightMode
                    }
                },
                testTagProvider = { "theme_mode_${it.key}" },
                hapticsEnabled = settings.hapticsEnabled
            )

            Spacer(modifier = Modifier.height(10.dp))

            SettingSwitchRow(
                icon = Icons.Rounded.Vibration,
                title = "Haptic feedback",
                checked = settings.hapticsEnabled,
                hapticsEnabled = settings.hapticsEnabled,
                testTag = "toggle_haptics",
                onCheckedChange = onToggleHaptics
            )
        }

        // Group 4: Actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (hasOverlayPermission) {
                ActionPillCard(
                    icon = Icons.Rounded.Layers,
                    label = stringResource(R.string.action_preview_overlay),
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    borderColor = MaterialTheme.colorScheme.outlineVariant,
                    hapticsEnabled = settings.hapticsEnabled,
                    onClick = onPreviewHud,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("preview_hud_button")
                )
            }

            ActionPillCard(
                icon = Icons.Rounded.DeleteOutline,
                label = stringResource(R.string.action_reset_db),
                containerColor = semantic.crimsonBg,
                contentColor = semantic.crimson,
                borderColor = semantic.crimson.copy(alpha = 0.25f),
                hapticsEnabled = settings.hapticsEnabled,
                onClick = { showClearDialog = true },
                modifier = Modifier
                    .weight(1f)
                    .testTag("reset_database_button")
            )
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Clear history?", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    "Clears app records only. Your saved screenshots stay untouched.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onClearDatabase()
                        showClearDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = semantic.crimson)
                ) {
                    Text("Clear")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun SettingsCardGroup(
    title: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 6.dp)
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                content()
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    hapticsEnabled: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit,
    badge: String? = null
) {
    val semantic = AppTheme.semantic
    val iconTint = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (badge != null) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(semantic.amberBg)
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = semantic.amber
                    )
                }
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        ZenithExpressiveSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            hapticsEnabled = hapticsEnabled,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun ActionPillCard(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    contentColor: Color,
    borderColor: Color,
    hapticsEnabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .defaultMinSize(minHeight = 52.dp)
            .zenithBounceClickable(
                pressedScale = 0.94f,
                hapticEnabled = hapticsEnabled,
                onClick = onClick
            ),
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = contentColor,
                maxLines = 1
            )
        }
    }
}
