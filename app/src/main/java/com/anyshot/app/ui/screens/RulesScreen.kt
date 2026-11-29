package com.anyshot.app.ui.screens

import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import com.anyshot.app.data.AppRuleActionMode
import com.anyshot.app.data.AppRuleEntity
import com.anyshot.app.data.AppSettings
import com.anyshot.app.data.CollectionEntity
import com.anyshot.app.ui.components.ExpressiveGroupedCard
import com.anyshot.app.ui.components.ExpressiveIconBadge
import com.anyshot.app.ui.components.ExpressiveMorphChip
import com.anyshot.app.ui.components.ExpressiveScallopBadge
import com.anyshot.app.ui.components.GroupedCardPosition
import com.anyshot.app.ui.components.NativeSectionLabel
import com.anyshot.app.ui.components.ZenithExpressiveSwitch
import com.anyshot.app.ui.components.formatTimerPresetLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val TimerPresets = listOf(0L, 1L, 5L, 15L, 60L, 1440L)
private val TrashRetentionPresets = listOf(0 to "Off (Instant)", 7 to "7 days", 30 to "30 days")

private data class InstalledAppOption(
    val packageName: String,
    val label: String
)

/**
 * Tab 2: Zenith Material 3 Expressive Automation & Privacy Rules screen.
 */
@Composable
fun RulesScreen(
    settings: AppSettings,
    isSuppressorEnabled: Boolean,
    appRules: List<AppRuleEntity>,
    collections: List<CollectionEntity>,
    onSetDefaultTimerMinutes: (Long) -> Unit,
    onSetTrashRetentionDays: (Int) -> Unit,
    onSetCopyAndBurn: (Boolean) -> Unit,
    onSetShareAndBurnDefault: (Boolean) -> Unit,
    onSaveAppRule: (AppRuleEntity) -> Unit,
    onDeleteAppRule: (String) -> Unit,
    onSetStripExif: (Boolean) -> Unit,
    onSetAutoDetectPii: (Boolean) -> Unit,
    onSetDuplicateBurst: (Boolean) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val collectionsById = remember(collections) { collections.associateBy { it.id } }

    var showAddRuleDialog by remember { mutableStateOf(false) }
    var installedApps by remember { mutableStateOf<List<InstalledAppOption>>(emptyList()) }

    LaunchedEffect(showAddRuleDialog) {
        if (showAddRuleDialog && installedApps.isEmpty()) {
            installedApps = withContext(Dispatchers.IO) {
                val pm = context.packageManager
                val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val resolved = runCatching {
                    pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
                }.getOrDefault(emptyList())
                resolved.mapNotNull { ri ->
                    val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
                    if (pkg == context.packageName) return@mapNotNull null
                    val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault(pkg)
                    InstalledAppOption(pkg, label)
                }.distinctBy { it.packageName }.sortedBy { it.label.lowercase() }
            }
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 118.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item(key = "rules_title", contentType = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "Rules",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Mindful automation for every capture",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                ExpressiveScallopBadge(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(46.dp)
                ) {
                    Icon(
                        Icons.Rounded.AutoFixHigh,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // 1. Timers & Burn Defaults (Connected Grouped Cards)
        item(key = "rules_timers", contentType = "section") {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                NativeSectionLabel("Timers & Burn Defaults")

                ExpressiveGroupedCard(position = GroupedCardPosition.TOP) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ExpressiveIconBadge(
                            icon = Icons.Rounded.Timer,
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            size = 36.dp,
                            iconSize = 18.dp
                        )
                        Text("Default auto-delete timer", style = MaterialTheme.typography.titleSmall)
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TimerPresets.forEach { mins ->
                            ExpressiveMorphChip(
                                label = formatTimerPresetLabel(mins),
                                selected = settings.defaultAutoDeleteMinutes == mins,
                                selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                selectedContentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                hapticsEnabled = settings.hapticsEnabled,
                                onClick = { onSetDefaultTimerMinutes(mins) },
                                modifier = Modifier.testTag("rule_timer_$mins")
                            )
                        }
                    }
                }

                ExpressiveGroupedCard(position = GroupedCardPosition.MIDDLE) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ExpressiveIconBadge(
                            icon = Icons.Rounded.DeleteSweep,
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            size = 36.dp,
                            iconSize = 18.dp
                        )
                        Text("Soft-delete Trash retention", style = MaterialTheme.typography.titleSmall)
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TrashRetentionPresets.forEach { (days, label) ->
                            ExpressiveMorphChip(
                                label = label,
                                selected = settings.trashRetentionDays == days,
                                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                selectedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                hapticsEnabled = settings.hapticsEnabled,
                                onClick = { onSetTrashRetentionDays(days) },
                                modifier = Modifier.testTag("rule_trash_$days")
                            )
                        }
                    }
                }

                ExpressiveGroupedCard(position = GroupedCardPosition.MIDDLE) {
                    RuleToggleRow(
                        icon = Icons.Rounded.LocalFireDepartment,
                        iconBg = MaterialTheme.colorScheme.errorContainer,
                        iconTint = MaterialTheme.colorScheme.onErrorContainer,
                        title = "Copy & Burn",
                        subtitle = "Trash screenshot right after copying OCR text or OTP.",
                        checked = settings.copyAndBurnEnabled,
                        hapticsEnabled = settings.hapticsEnabled,
                        testTag = "toggle_copy_and_burn",
                        onCheckedChange = onSetCopyAndBurn
                    )
                }

                ExpressiveGroupedCard(position = GroupedCardPosition.BOTTOM) {
                    RuleToggleRow(
                        icon = Icons.Rounded.Share,
                        iconBg = MaterialTheme.colorScheme.primaryContainer,
                        iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                        title = "Share & Burn by default",
                        subtitle = "Auto-delete screenshots after sharing from the floating HUD.",
                        checked = settings.shareAndBurnDefault,
                        hapticsEnabled = settings.hapticsEnabled,
                        testTag = "toggle_share_and_burn",
                        onCheckedChange = onSetShareAndBurnDefault
                    )
                }
            }
        }

        // 2. Per-App Rules
        item(key = "rules_per_app", contentType = "section") {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    NativeSectionLabel("Per-App Rules")
                    TextButton(
                        onClick = { showAddRuleDialog = true },
                        modifier = Modifier.testTag("add_app_rule_btn")
                    ) {
                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add Rule")
                    }
                }

                if (!isSuppressorEnabled) {
                    ExpressiveGroupedCard(
                        position = if (appRules.isEmpty()) GroupedCardPosition.TOP else GroupedCardPosition.TOP,
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onOpenAccessibilitySettings),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Enable Accessibility service to auto-detect source apps on capture.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                "Enable",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(start = 10.dp)
                            )
                        }
                    }
                }

                if (appRules.isEmpty()) {
                    ExpressiveGroupedCard(
                        position = if (isSuppressorEnabled) GroupedCardPosition.SINGLE else GroupedCardPosition.BOTTOM
                    ) {
                        Text(
                            text = "No per-app rules yet. Add rules for banking apps (Always Keep), games (Suppress HUD), or browsers (15m auto-delete).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    appRules.forEachIndexed { idx, rule ->
                        val pos = when {
                            appRules.size == 1 && isSuppressorEnabled -> GroupedCardPosition.SINGLE
                            idx == 0 && isSuppressorEnabled -> GroupedCardPosition.TOP
                            idx == appRules.lastIndex -> GroupedCardPosition.BOTTOM
                            else -> GroupedCardPosition.MIDDLE
                        }
                        val summary = buildString {
                            when (rule.actionMode) {
                                AppRuleActionMode.ALWAYS_KEEP -> append("Always Keep")
                                AppRuleActionMode.SUPPRESS_HUD -> append("Suppress HUD")
                                AppRuleActionMode.CUSTOM_TIMER -> {
                                    val mins = (rule.customTimerMillis / 60_000L).coerceAtLeast(1L)
                                    append("Auto-delete in ${formatTimerPresetLabel(mins)}")
                                }
                                else -> append("Default timer")
                            }
                            if (rule.suppressHud && rule.actionMode != AppRuleActionMode.SUPPRESS_HUD) {
                                append(" · Hide HUD")
                            }
                            rule.collectionId?.let { cid ->
                                collectionsById[cid]?.let { append(" · ${it.name}") }
                            }
                        }

                        ExpressiveGroupedCard(position = pos) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                ExpressiveIconBadge(
                                    icon = Icons.Rounded.Apps,
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(rule.appLabel, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(
                                    onClick = { onDeleteAppRule(rule.packageName) },
                                    modifier = Modifier.testTag("delete_rule_${rule.packageName}")
                                ) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete rule", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Smart Privacy & Hygiene
        item(key = "rules_privacy", contentType = "section") {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                NativeSectionLabel("Smart Privacy & Hygiene")

                ExpressiveGroupedCard(position = GroupedCardPosition.TOP) {
                    RuleToggleRow(
                        icon = Icons.Rounded.PhotoCamera,
                        iconBg = MaterialTheme.colorScheme.secondaryContainer,
                        iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                        title = "Strip EXIF metadata before share",
                        subtitle = "Removes GPS, device model, and timestamps from shared copies.",
                        checked = settings.stripExifOnShare,
                        hapticsEnabled = settings.hapticsEnabled,
                        testTag = "toggle_strip_exif",
                        onCheckedChange = onSetStripExif
                    )
                }

                ExpressiveGroupedCard(position = GroupedCardPosition.MIDDLE) {
                    RuleToggleRow(
                        icon = Icons.Rounded.BlurOn,
                        iconBg = MaterialTheme.colorScheme.tertiaryContainer,
                        iconTint = MaterialTheme.colorScheme.onTertiaryContainer,
                        title = "Auto-detect PII before share",
                        subtitle = "Scans for emails, phone numbers, card digits, and OTPs and opens Smart Redact when found.",
                        checked = settings.autoDetectPiiBeforeShare,
                        hapticsEnabled = settings.hapticsEnabled,
                        testTag = "toggle_auto_pii",
                        onCheckedChange = onSetAutoDetectPii
                    )
                }

                ExpressiveGroupedCard(position = GroupedCardPosition.BOTTOM) {
                    RuleToggleRow(
                        icon = Icons.Rounded.ContentCopy,
                        iconBg = MaterialTheme.colorScheme.primaryContainer,
                        iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                        title = "Duplicate burst detection",
                        subtitle = "Computes offline perceptual hashes (dHash) to spot near-identical burst captures.",
                        checked = settings.duplicateBurstDetection,
                        hapticsEnabled = settings.hapticsEnabled,
                        testTag = "toggle_duplicate_burst",
                        onCheckedChange = onSetDuplicateBurst
                    )
                }
            }
        }
    }

    if (showAddRuleDialog) {
        AddAppRuleDialog(
            apps = installedApps,
            collections = collections,
            hapticsEnabled = settings.hapticsEnabled,
            onDismiss = { showAddRuleDialog = false },
            onSave = { rule ->
                onSaveAppRule(rule)
                showAddRuleDialog = false
            }
        )
    }
}

@Composable
private fun RuleToggleRow(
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
private fun AddAppRuleDialog(
    apps: List<InstalledAppOption>,
    collections: List<CollectionEntity>,
    hapticsEnabled: Boolean,
    onDismiss: () -> Unit,
    onSave: (AppRuleEntity) -> Unit
) {
    var filterText by remember { mutableStateOf("") }
    var selectedApp by remember { mutableStateOf<InstalledAppOption?>(null) }
    var actionMode by remember { mutableStateOf(AppRuleActionMode.ALWAYS_KEEP) }
    var customMinutes by remember { mutableLongStateOf(15L) }
    var selectedCollectionId by remember { mutableStateOf<Long?>(null) }

    val filteredApps = remember(apps, filterText) {
        if (filterText.isBlank()) apps.take(25)
        else apps.filter {
            it.label.contains(filterText, ignoreCase = true) ||
                it.packageName.contains(filterText, ignoreCase = true)
        }.take(25)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (selectedApp == null) "Choose App" else "Rule for ${selectedApp!!.label}") },
        text = {
            if (selectedApp == null) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = filterText,
                        onValueChange = { filterText = it },
                        placeholder = { Text("Search installed apps…") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(filteredApps, key = { it.packageName }) { app ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { selectedApp = app }
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(app.label, style = MaterialTheme.typography.titleSmall)
                                    Text(app.packageName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Action on capture", style = MaterialTheme.typography.labelLarge)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            AppRuleActionMode.ALWAYS_KEEP to "Always Keep (Auto-index OCR)",
                            AppRuleActionMode.CUSTOM_TIMER to "Custom Auto-Delete Timer",
                            AppRuleActionMode.SUPPRESS_HUD to "Suppress HUD / Pause"
                        ).forEach { (mode, label) ->
                            ExpressiveMorphChip(
                                label = label,
                                selected = actionMode == mode,
                                hapticsEnabled = hapticsEnabled,
                                onClick = { actionMode = mode }
                            )
                        }
                    }

                    if (actionMode == AppRuleActionMode.CUSTOM_TIMER) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(1L, 5L, 15L, 60L, 1440L).forEach { mins ->
                                ExpressiveMorphChip(
                                    label = formatTimerPresetLabel(mins),
                                    selected = customMinutes == mins,
                                    hapticsEnabled = hapticsEnabled,
                                    onClick = { customMinutes = mins }
                                )
                            }
                        }
                    }

                    if (collections.isNotEmpty()) {
                        Text("Auto-assign collection (optional)", style = MaterialTheme.typography.labelLarge)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ExpressiveMorphChip(
                                label = "None",
                                selected = selectedCollectionId == null,
                                hapticsEnabled = hapticsEnabled,
                                onClick = { selectedCollectionId = null }
                            )
                            collections.forEach { col ->
                                ExpressiveMorphChip(
                                    label = col.name,
                                    selected = selectedCollectionId == col.id,
                                    hapticsEnabled = hapticsEnabled,
                                    onClick = { selectedCollectionId = col.id }
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (selectedApp != null) {
                Button(
                    shape = CircleShape,
                    onClick = {
                        val app = selectedApp!!
                        onSave(
                            AppRuleEntity(
                                packageName = app.packageName,
                                appLabel = app.label,
                                actionMode = actionMode,
                                customTimerMillis = if (actionMode == AppRuleActionMode.CUSTOM_TIMER) customMinutes * 60_000L else -1L,
                                collectionId = selectedCollectionId,
                                suppressHud = actionMode == AppRuleActionMode.SUPPRESS_HUD
                            )
                        )
                    }
                ) {
                    Text("Save Rule")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = {
                if (selectedApp != null) selectedApp = null else onDismiss()
            }) {
                Text(if (selectedApp != null) "Back" else "Cancel")
            }
        }
    )
}
