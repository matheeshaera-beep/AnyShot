package com.anyshot.app.ui.screens

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.anyshot.app.R
import com.anyshot.app.ui.components.ExpressiveGroupedCard
import com.anyshot.app.ui.components.ExpressiveIconBadge
import com.anyshot.app.ui.components.GroupedCardPosition

/**
 * Calm guided setup sheet for first-launch onboarding and Settings -> Setup & Permissions.
 * Explains every permission in plain language without technical jargon or Play-unsafe prompts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingSheet(
    permissions: PermissionHealthStatus,
    onRequestMediaPermission: () -> Unit,
    onOpenOverlayPermission: () -> Unit,
    onRequestNotificationsPermission: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onRequestUnrestrictedBattery: () -> Unit = {},
    onPreviewBar: () -> Unit,
    onDismiss: () -> Unit,
    onFinish: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.setup_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.setup_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                SetupStepCard(
                    position = GroupedCardPosition.TOP,
                    iconRes = R.drawable.ic_hud_image,
                    title = stringResource(R.string.setup_step_media_title),
                    body = stringResource(R.string.setup_step_media_body),
                    granted = permissions.hasMediaAccess,
                    actionLabel = "Allow",
                    testTag = "setup_media_btn",
                    onAction = onRequestMediaPermission
                )

                SetupStepCard(
                    position = GroupedCardPosition.MIDDLE,
                    iconRes = R.drawable.ic_ui_layers,
                    title = stringResource(R.string.setup_step_overlay_title),
                    body = stringResource(R.string.setup_step_overlay_body),
                    granted = permissions.hasOverlayAccess,
                    actionLabel = "Enable",
                    testTag = "setup_overlay_btn",
                    onAction = onOpenOverlayPermission
                )

                SetupStepCard(
                    position = GroupedCardPosition.MIDDLE,
                    iconRes = R.drawable.ic_ui_visibility_off,
                    title = stringResource(R.string.setup_step_accessibility_title),
                    body = stringResource(R.string.setup_step_accessibility_body),
                    granted = permissions.hasAccessibilityAccess,
                    actionLabel = "Enable",
                    testTag = "setup_accessibility_btn",
                    onAction = onOpenAccessibilitySettings
                )

                SetupStepCard(
                    position = GroupedCardPosition.MIDDLE,
                    iconRes = R.drawable.ic_hud_reminder,
                    title = stringResource(R.string.setup_step_notifications_title),
                    body = stringResource(R.string.setup_step_notifications_body),
                    granted = permissions.hasNotificationsAccess,
                    actionLabel = "Allow",
                    optional = true,
                    testTag = "setup_notif_btn",
                    onAction = onRequestNotificationsPermission
                )

                SetupStepCard(
                    position = GroupedCardPosition.BOTTOM,
                    iconRes = R.drawable.ic_ui_shield,
                    title = stringResource(R.string.setup_step_battery_title),
                    body = stringResource(R.string.setup_step_battery_body),
                    granted = permissions.hasUnrestrictedBattery,
                    actionLabel = "Allow",
                    optional = true,
                    testTag = "setup_battery_btn",
                    onAction = onRequestUnrestrictedBattery
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (permissions.hasOverlayAccess) {
                    OutlinedButton(
                        onClick = onPreviewBar,
                        shape = CircleShape,
                        contentPadding = PaddingValues(vertical = 12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("setup_preview_bar_btn")
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.vault_preview_bar_action))
                    }
                }

                Button(
                    onClick = onFinish,
                    enabled = permissions.allCoreReady,
                    shape = CircleShape,
                    contentPadding = PaddingValues(vertical = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("setup_done_btn")
                ) {
                    Text(stringResource(R.string.action_done))
                }
            }

            if (!permissions.allCoreReady) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().testTag("setup_later_btn")
                ) {
                    Text(stringResource(R.string.setup_continue_limited))
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun SetupStepCard(
    position: GroupedCardPosition,
    @DrawableRes iconRes: Int,
    title: String,
    body: String,
    granted: Boolean,
    actionLabel: String,
    testTag: String,
    optional: Boolean = false,
    onAction: () -> Unit
) {
    ExpressiveGroupedCard(position = position) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ExpressiveIconBadge(
                iconRes = iconRes,
                containerColor = if (granted) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                contentColor = if (granted) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            Column(modifier = Modifier.weight(1f)) {
                if (!granted) {
                    Text(
                        text = stringResource(if (optional) R.string.setup_optional else R.string.setup_required),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (optional) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (granted) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Ready",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
            } else {
                TextButton(
                    onClick = onAction,
                    modifier = Modifier.testTag(testTag)
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}
