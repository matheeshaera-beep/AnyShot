package com.anyshot.app.ui.screens

import android.content.Intent
import android.content.pm.PackageManager
import androidx.annotation.DrawableRes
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
import androidx.compose.material.icons.rounded.Delete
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anyshot.app.R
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
import com.anyshot.app.ui.components.ZenithSlidingSegmentedControl
import com.anyshot.app.ui.components.formatTimerPresetLabel
import com.anyshot.app.ui.theme.AppTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val TimerPresets = listOf(0L, 1L, 5L, 15L, 60L, 1440L)
private val TrashRetentionPresets = listOf(0 to "Immediate", 7 to "7 days", 30 to "30 days")

private data class InstalledAppOption(
    val packageName: String,
    val label: String
)

/**
 * Tab 2: Calm Zenith Automation & Privacy Rules screen.
 */
@Composable
fun RulesScreen(
    settings: AppSettings,
    isSuppressorEnabled: Boolean,
    appRules: List<AppRuleEntity>,
    collections: List<CollectionEntity>,
    onSetDefaultTimerMinutes: (Long) -> Unit,
    onSetTrashRetentionDays: (Int) -> Unit,
    onSetBurnAfterUse: (Boolean) -> Unit,
    onSetStripExif: (Boolean) -> Unit = {},
    onSetAutoDetectPii: (Boolean) -> Unit = {},
    onSetSuppressPopup: (Boolean) -> Unit = {},
    onSaveAppRule: (AppRuleEntity) -> Unit,
    onDeleteAppRule: (String) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val semantic = AppTheme.semantic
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
        contentPadding = PaddingValues(top = 8.dp, bottom = 132.dp),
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
                        text = stringResource(R.string.rules_title),
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = stringResource(R.string.rules_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                ExpressiveScallopBadge(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_ui_rules),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // 1. Cleanup Defaults
        item(key = "rules_cleanup", contentType = "section") {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                NativeSectionLabel(stringResource(R.string.rules_section_cleanup))

                ExpressiveGroupedCard(position = GroupedCardPosition.TOP) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ExpressiveIconBadge(
                            iconRes = R.drawable.ic_hud_timer,
                            containerColor = semantic.amberBg,
                            contentColor = semantic.amber,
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
                            iconRes = R.drawable.ic_hud_delete,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            size = 36.dp,
                            iconSize = 18.dp
                        )
                        Text("Trash retention", style = MaterialTheme.typography.titleSmall)
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    ZenithSlidingSegmentedControl(
                        items = TrashRetentionPresets.map { it.first },
                        selectedItem = settings.trashRetentionDays,
                        onSelect = onSetTrashRetentionDays,
                        labelProvider = { d -> TrashRetentionPresets.firstOrNull { it.first == d }?.second ?: "${d}d" },
                        testTagProvider = { d -> "rule_trash_$d" }
                    )
                }

                ExpressiveGroupedCard(position = GroupedCardPosition.BOTTOM) {
                    RuleToggleRow(
                        iconRes = R.drawable.ic_ui_flame,
                        title = "Burn after use",
                        subtitle = "Clean up automatically after copying text or sharing from the floating bar.",
                        checked = settings.burnAfterUseEnabled,
                        testTag = "toggle_burn_after_use",
                        onCheckedChange = onSetBurnAfterUse
                    )
                }
            }
        }

        // 2. Privacy & Popup Rules
        item(key = "rules_privacy_automation", contentType = "section") {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                NativeSectionLabel("Privacy & Popup Rules")
                ExpressiveGroupedCard(position = GroupedCardPosition.TOP) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ExpressiveIconBadge(iconRes = R.drawable.ic_ui_visibility_off, containerColor = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Hide default system popup", style = MaterialTheme.typography.titleSmall)
                            Text("Automatically suppress system screenshot preview", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        ZenithExpressiveSwitch(checked = settings.suppressSystemPopup, onCheckedChange = onSetSuppressPopup)
                    }
                }
                ExpressiveGroupedCard(position = GroupedCardPosition.MIDDLE) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ExpressiveIconBadge(iconRes = R.drawable.ic_ui_photo_meta, containerColor = semantic.cyanBg, contentColor = semantic.cyan)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Strip EXIF on share", style = MaterialTheme.typography.titleSmall)
                            Text("Remove device and location metadata before sharing", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        ZenithExpressiveSwitch(checked = settings.stripExifOnShare, onCheckedChange = onSetStripExif)
                    }
                }
                ExpressiveGroupedCard(position = GroupedCardPosition.BOTTOM) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ExpressiveIconBadge(iconRes = R.drawable.ic_ui_shield, containerColor = semantic.amberBg, contentColor = semantic.amber)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-detect PII before share", style = MaterialTheme.typography.titleSmall)
                            Text("Flag cards, OTPs, emails, and phones before sharing", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        ZenithExpressiveSwitch(checked = settings.autoDetectPiiBeforeShare, onCheckedChange = onSetAutoDetectPii)
                    }
                }
            }
        }

        // 3. Per-App Rules
        item(key = "rules_per_app", contentType = "section") {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    NativeSectionLabel(stringResource(R.string.rules_section_per_app))
                    TextButton(
                        onClick = { showAddRuleDialog = true },
                        modifier = Modifier.testTag("add_app_rule_btn")
                    ) {
                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add rule")
                    }
                }

                if (!isSuppressorEnabled) {
                    ExpressiveGroupedCard(
                        position = GroupedCardPosition.TOP,
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onOpenAccessibilitySettings),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Enable the optional helper in Accessibility to detect which app you captured from.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "Enable",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 12.dp)
                            )
                        }
                    }
                }

                if (appRules.isEmpty()) {
                    ExpressiveGroupedCard(
                        position = if (isSuppressorEnabled) GroupedCardPosition.SINGLE else GroupedCardPosition.BOTTOM
                    ) {
                        Text(
                            text = "Set automatic behavior for specific apps, like always keeping receipts or pausing the floating bar in games.",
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
                                AppRuleActionMode.ALWAYS_KEEP -> append("Always keep")
                                AppRuleActionMode.SUPPRESS_HUD -> append("Hide floating bar")
                                AppRuleActionMode.CUSTOM_TIMER -> {
                                    val mins = (rule.customTimerMillis / 60_000L).coerceAtLeast(1L)
                                    append("Auto-delete in ${formatTimerPresetLabel(mins)}")
                                }
                                else -> append("Default timer")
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
                                    iconRes = R.drawable.ic_ui_apps,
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
                                    Icon(Icons.Rounded.Delete, contentDescription = "Delete rule", tint = semantic.crimson)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddRuleDialog) {
        AddAppRuleDialog(
            apps = installedApps,
            collections = collections,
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
    @DrawableRes iconRes: Int,
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ExpressiveIconBadge(
            iconRes = iconRes,
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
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
private fun AddAppRuleDialog(
    apps: List<InstalledAppOption>,
    collections: List<CollectionEntity>,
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
        title = { Text(if (selectedApp == null) "Choose app" else "Rule for ${selectedApp!!.label}") },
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
                            AppRuleActionMode.ALWAYS_KEEP to "Always keep",
                            AppRuleActionMode.CUSTOM_TIMER to "Custom auto-delete timer",
                            AppRuleActionMode.SUPPRESS_HUD to "Hide floating bar"
                        ).forEach { (mode, label) ->
                            ExpressiveMorphChip(
                                label = label,
                                selected = actionMode == mode,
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
                                    onClick = { customMinutes = mins }
                                )
                            }
                        }
                    }

                    if (collections.isNotEmpty()) {
                        Text("Collection", style = MaterialTheme.typography.labelLarge)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ExpressiveMorphChip(
                                label = "None",
                                selected = selectedCollectionId == null,
                                onClick = { selectedCollectionId = null }
                            )
                            collections.forEach { col ->
                                ExpressiveMorphChip(
                                    label = col.name,
                                    selected = selectedCollectionId == col.id,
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
                    Text(stringResource(R.string.action_save))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = {
                if (selectedApp != null) selectedApp = null else onDismiss()
            }) {
                Text(if (selectedApp != null) "Back" else stringResource(R.string.action_cancel))
            }
        }
    )
}
