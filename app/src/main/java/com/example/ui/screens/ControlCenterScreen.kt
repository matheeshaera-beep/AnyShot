package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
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
import com.example.ui.components.ZenithSprings
import com.example.ui.components.ZenithStaggeredReveal
import com.example.ui.components.zenithBounceClickable
import com.example.ui.theme.DarkroomTheme

private data class PermissionItem(
    val icon: ImageVector,
    val title: String,
    val tag: String,
    val isGranted: Boolean,
    val testTag: String,
    val onGrant: () -> Unit
)

@Composable
fun PermissionsBannerCard(
    hasMediaReadPermission: Boolean,
    hasOverlayPermission: Boolean,
    hasAllFilesPermission: Boolean,
    hasNotificationPermission: Boolean,
    hasPopupSuppressorEnabled: Boolean,
    onRequestMediaRead: () -> Unit,
    onRequestNotification: () -> Unit,
    onRequestOverlay: () -> Unit,
    onRequestAllFiles: () -> Unit,
    onRequestPopupSuppressor: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extended = DarkroomTheme.colors
    var expanded by remember { mutableStateOf(true) }

    val items = listOf(
        PermissionItem(
            icon = Icons.Rounded.PhotoLibrary,
            title = "Media Read",
            tag = "CORE",
            isGranted = hasMediaReadPermission,
            testTag = "grant_media_read_button",
            onGrant = onRequestMediaRead
        ),
        PermissionItem(
            icon = Icons.Rounded.Layers,
            title = "Popup HUD",
            tag = "CORE",
            isGranted = hasOverlayPermission,
            testTag = "grant_overlay_button",
            onGrant = onRequestOverlay
        ),
        PermissionItem(
            icon = Icons.Rounded.VisibilityOff,
            title = "Hide Stock Popup",
            tag = "HUD",
            isGranted = hasPopupSuppressorEnabled,
            testTag = "grant_suppressor_button",
            onGrant = onRequestPopupSuppressor
        ),
        PermissionItem(
            icon = Icons.Rounded.FolderOpen,
            title = "All Files",
            tag = "PURGE",
            isGranted = hasAllFilesPermission,
            testTag = "grant_storage_button",
            onGrant = onRequestAllFiles
        ),
        PermissionItem(
            icon = Icons.Rounded.Notifications,
            title = "Notifications",
            tag = "OPTIONAL",
            isGranted = hasNotificationPermission,
            testTag = "grant_notifications_button",
            onGrant = onRequestNotification
        )
    )

    val missingCount = items.count { !it.isGranted }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = ZenithSprings.FloatBouncy,
        label = "perm_chevron"
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = extended.signalCrimsonBg.copy(alpha = 0.48f),
        border = BorderStroke(1.dp, extended.signalCrimson.copy(alpha = 0.40f))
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
                    .zenithBounceClickable(
                        pressedScale = 0.98f,
                        onClick = { expanded = !expanded }
                    ),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = "Access Setup",
                        tint = extended.signalCrimson,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.permissions_required_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = extended.signalCrimson
                    )
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(extended.signalCrimson.copy(alpha = 0.16f))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "$missingCount LEFT",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = extended.signalCrimson
                        )
                    }
                }

                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = extended.signalCrimson,
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer { rotationZ = chevronRotation }
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(ZenithSprings.FloatGentle),
                exit = shrinkVertically() + fadeOut(ZenithSprings.FloatGentle)
            ) {
                Column(modifier = Modifier.padding(top = 10.dp)) {
                    items.forEachIndexed { index, item ->
                        PermissionRow(item = item)
                        if (index < items.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 6.dp),
                                color = extended.hairline.copy(alpha = 0.45f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(item: PermissionItem) {
    val extended = DarkroomTheme.colors
    val iconBg by animateColorAsState(
        targetValue = if (item.isGranted) extended.signalMintBg else extended.recessedSurface,
        animationSpec = ZenithSprings.ColorSmooth,
        label = "perm_icon_bg"
    )
    val iconTint by animateColorAsState(
        targetValue = if (item.isGranted) extended.signalMint else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = ZenithSprings.ColorSmooth,
        label = "perm_icon_tint"
    )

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
                    contentDescription = item.title,
                    tint = iconTint,
                    modifier = Modifier.size(17.dp)
                )
            }
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(extended.recessedSurface)
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            ) {
                Text(
                    text = item.tag,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        AnimatedContent(
            targetState = item.isGranted,
            transitionSpec = {
                (scaleIn(ZenithSprings.FloatBouncy) + fadeIn(ZenithSprings.FloatGentle)) togetherWith
                    (scaleOut(ZenithSprings.FloatGentle) + fadeOut(ZenithSprings.FloatGentle))
            },
            label = "perm_state"
        ) { granted ->
            if (granted) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Granted",
                    tint = extended.signalMint,
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .size(20.dp)
                )
            } else {
                Surface(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 36.dp)
                        .zenithBounceClickable(
                            pressedScale = 0.90f,
                            onClick = item.onGrant
                        )
                        .testTag(item.testTag),
                    shape = RoundedCornerShape(10.dp),
                    color = extended.signalCrimson
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "ALLOW",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ControlCenterSection(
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
    onSimulateScreenshot: () -> Unit,
    onPreviewHud: () -> Unit,
    onClearDatabase: () -> Unit
) {
    val extended = DarkroomTheme.colors
    var showWipeConfirm by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Card 1: Engine Mode (Clean, zero prose)
        ZenithStaggeredReveal(index = 0) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, extended.hairline)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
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
                                tint = extended.signalMint,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "ENGINE",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        AnimatedContent(
                            targetState = settings.engineMode,
                            transitionSpec = {
                                (scaleIn(ZenithSprings.FloatBouncy) + fadeIn(ZenithSprings.FloatGentle)) togetherWith
                                    (scaleOut(ZenithSprings.FloatGentle) + fadeOut(ZenithSprings.FloatGentle))
                            },
                            label = "engine_chip"
                        ) { mode ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(extended.signalMintBg)
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = if (mode == MonitorEngineMode.ZERO_BATTERY) "0% IDLE" else "<50MS",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                    color = extended.signalMint
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    ZenithSlidingSegmentedControl(
                        items = MonitorEngineMode.entries,
                        selectedItem = settings.engineMode,
                        onSelect = onSelectEngineMode,
                        labelProvider = { it.label.uppercase() },
                        testTagProvider = { "engine_mode_${it.key}" },
                        activeAccentColor = extended.signalMint,
                        hapticsEnabled = settings.hapticsEnabled
                    )
                }
            }
        }

        // Card 2: Default Timer (Expressive corner-morphing pills)
        ZenithStaggeredReveal(index = 1) {
            val ruleOptions = remember {
                listOf(-1L to "ASK", 1L to "1M", 5L to "5M", 15L to "15M", 60L to "1H", 1440L to "24H")
            }
            val activeLabel = ruleOptions.firstOrNull { it.first == settings.defaultAutoDeleteMinutes }?.second ?: "ASK"

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, extended.hairline)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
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
                                imageVector = Icons.Rounded.Timer,
                                contentDescription = null,
                                tint = extended.signalAmber,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "DEFAULT TIMER",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(extended.signalAmberBg)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = activeLabel,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                color = extended.signalAmber
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ruleOptions.forEach { (minutes, label) ->
                            val active = settings.defaultAutoDeleteMinutes == minutes
                            val pillCorner by animateDpAsState(
                                targetValue = if (active) 22.dp else 10.dp,
                                animationSpec = ZenithSprings.DpBouncy,
                                label = "rule_corner_$label"
                            )
                            val pillBg by animateColorAsState(
                                targetValue = if (active) extended.signalVermilion else extended.recessedSurface,
                                animationSpec = ZenithSprings.ColorSmooth,
                                label = "rule_bg_$label"
                            )
                            val pillBorder by animateColorAsState(
                                targetValue = if (active) extended.signalVermilion else extended.hairline,
                                animationSpec = ZenithSprings.ColorSmooth,
                                label = "rule_border_$label"
                            )
                            val textColor by animateColorAsState(
                                targetValue = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                                animationSpec = ZenithSprings.ColorSmooth,
                                label = "rule_text_$label"
                            )

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 44.dp)
                                    .zenithBounceClickable(
                                        pressedScale = 0.88f,
                                        hapticEnabled = settings.hapticsEnabled,
                                        onClick = { onSelectDefaultMinutes(minutes) }
                                    )
                                    .clip(RoundedCornerShape(pillCorner))
                                    .background(pillBg)
                                    .border(1.dp, pillBorder, RoundedCornerShape(pillCorner))
                                    .testTag("default_rule_$label"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = textColor
                                )
                            }
                        }
                    }
                }
            }
        }

        // Card 3: HUD & Theme (Sliding controls + crisp single-line switches)
        ZenithStaggeredReveal(index = 2) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, extended.hairline)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = extended.signalVermilion,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "HUD & THEME",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    ZenithSlidingSegmentedControl(
                        items = HudPosition.entries,
                        selectedItem = settings.hudPosition,
                        onSelect = onSelectHudPosition,
                        labelProvider = { it.label.uppercase() },
                        iconProvider = { pos ->
                            if (pos == HudPosition.BOTTOM_DOCK) Icons.Rounded.VerticalAlignBottom
                            else Icons.Rounded.VerticalAlignTop
                        },
                        testTagProvider = { "hud_pos_${it.key}" },
                        hapticsEnabled = settings.hapticsEnabled
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    ZenithSlidingSegmentedControl(
                        items = AppThemeMode.entries,
                        selectedItem = settings.themeMode,
                        onSelect = onSelectThemeMode,
                        labelProvider = { it.label.uppercase() },
                        iconProvider = { mode ->
                            when (mode) {
                                AppThemeMode.DARKROOM -> Icons.Rounded.DarkMode
                                AppThemeMode.DAYLIGHT -> Icons.Rounded.LightMode
                                AppThemeMode.SYSTEM -> Icons.Rounded.AutoAwesome
                            }
                        },
                        testTagProvider = { "theme_mode_${it.key}" },
                        hapticsEnabled = settings.hapticsEnabled
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    CompactSettingToggleRow(
                        icon = Icons.Rounded.Layers,
                        title = "Floating HUD",
                        checked = settings.overlayEnabled,
                        hapticsEnabled = settings.hapticsEnabled,
                        testTag = "toggle_overlay_hud",
                        onCheckedChange = onToggleOverlay
                    )

                    HorizontalDivider(color = extended.hairline.copy(alpha = 0.6f))

                    CompactSettingToggleRow(
                        icon = Icons.Rounded.VisibilityOff,
                        title = "Hide Stock Popup",
                        badge = if (!hasPopupSuppressorEnabled) "SETUP" else null,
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

                    HorizontalDivider(color = extended.hairline.copy(alpha = 0.6f))

                    CompactSettingToggleRow(
                        icon = Icons.Rounded.Vibration,
                        title = "Haptics",
                        checked = settings.hapticsEnabled,
                        hapticsEnabled = settings.hapticsEnabled,
                        testTag = "toggle_haptics",
                        onCheckedChange = onToggleHaptics
                    )
                }
            }
        }

        // Card 4: Compact Quick Tools
        ZenithStaggeredReveal(index = 3) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, extended.hairline)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "TOOLS",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ToolPillButton(
                            icon = Icons.Rounded.Add,
                            label = "SIMULATE",
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            hapticsEnabled = settings.hapticsEnabled,
                            onClick = onSimulateScreenshot,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("simulate_capture_button")
                        )

                        if (hasOverlayPermission) {
                            ToolPillButton(
                                icon = Icons.Rounded.Layers,
                                label = "TEST HUD",
                                containerColor = extended.recessedSurface,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                borderColor = extended.hairline,
                                hapticsEnabled = settings.hapticsEnabled,
                                onClick = onPreviewHud,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("preview_hud_button")
                            )
                        }

                        ToolPillButton(
                            icon = Icons.Rounded.DeleteForever,
                            label = "RESET",
                            containerColor = extended.signalCrimsonBg,
                            contentColor = extended.signalCrimson,
                            borderColor = extended.signalCrimson.copy(alpha = 0.35f),
                            hapticsEnabled = settings.hapticsEnabled,
                            onClick = { showWipeConfirm = true },
                            modifier = Modifier
                                .weight(0.85f)
                                .testTag("reset_database_button")
                        )
                    }
                }
            }
        }
    }

    if (showWipeConfirm) {
        AlertDialog(
            onDismissRequest = { showWipeConfirm = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("RESET RECORDS?", style = MaterialTheme.typography.titleMedium) },
            text = {
                Text(
                    "Clears local app history. Gallery photos stay untouched.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onClearDatabase()
                        showWipeConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = extended.signalCrimson)
                ) {
                    Text("CLEAR", style = MaterialTheme.typography.labelLarge)
                }
            },
            dismissButton = {
                TextButton(onClick = { showWipeConfirm = false }) {
                    Text("CANCEL", style = MaterialTheme.typography.labelLarge)
                }
            }
        )
    }
}

@Composable
private fun CompactSettingToggleRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    hapticsEnabled: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit,
    badge: String? = null
) {
    val extended = DarkroomTheme.colors
    val iconTint by animateColorAsState(
        targetValue = if (checked) extended.signalVermilion else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = ZenithSprings.ColorSmooth,
        label = "toggle_icon_tint"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(19.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (badge != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(extended.signalAmberBg)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                        color = extended.signalAmber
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
private fun ToolPillButton(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    contentColor: Color,
    hapticsEnabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    borderColor: Color = Color.Transparent
) {
    Surface(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .zenithBounceClickable(
                pressedScale = 0.92f,
                hapticEnabled = hapticsEnabled,
                onClick = onClick
            ),
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = if (borderColor != Color.Transparent) BorderStroke(1.dp, borderColor) else null
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
                maxLines = 1
            )
        }
    }
}
