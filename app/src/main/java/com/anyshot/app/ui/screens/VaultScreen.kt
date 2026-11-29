package com.anyshot.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anyshot.app.data.CollectionEntity
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.ui.DashboardUiState
import com.anyshot.app.ui.components.NativeSectionCard
import com.anyshot.app.ui.components.ScreenshotThumbnail
import com.anyshot.app.ui.components.StatusPill
import com.anyshot.app.ui.components.formatBytes
import com.anyshot.app.ui.components.formatCountdown
import com.anyshot.app.ui.theme.AppTheme
import com.anyshot.app.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.delay

enum class VaultFilter(val label: String) {
    ALL("All"),
    PENDING("Pending"),
    KEPT("Kept"),
    COLLECTIONS("Collections"),
    BY_APP("By App"),
    TRASH("Trash"),
    PRIVATE("Private")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VaultScreen(
    uiState: DashboardUiState,
    searchQuery: String,
    searchResults: List<ScreenshotEntity>?,
    focusSearchTrigger: Int,
    openNewCollectionTrigger: Int,
    isPrivateUnlocked: Boolean,
    onRequestBiometricUnlock: (onUnlocked: () -> Unit) -> Unit,
    onSearchQueryChange: (String, Boolean) -> Unit,
    onOpenDetail: (ScreenshotEntity) -> Unit,
    onKeepMultiple: (List<ScreenshotEntity>) -> Unit,
    onAssignCollectionMultiple: (List<Long>, Long?) -> Unit,
    onCreateCollection: (String) -> Unit,
    onExportMergedPdf: (List<ScreenshotEntity>) -> Unit,
    onShareMultiple: (List<ScreenshotEntity>) -> Unit,
    onTrashMultiple: (List<ScreenshotEntity>) -> Unit,
    onRestoreFromTrash: (ScreenshotEntity) -> Unit,
    onEmptyTrash: () -> Unit,
    onCleanDuplicates: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    hasRequiredPermissions: Boolean,
    modifier: Modifier = Modifier
) {
    val semantic = AppTheme.semantic
    val focusRequester = remember { FocusRequester() }

    var activeFilter by remember { mutableStateOf(VaultFilter.ALL) }
    var selectedCollectionId by remember { mutableStateOf<Long?>(null) }
    var selectedAppLabel by remember { mutableStateOf<String?>(null) }
    var statsExpanded by remember { mutableStateOf(false) }

    val selectedIds = remember { mutableStateListOf<Long>() }
    var showNewCollectionDialog by remember { mutableStateOf(false) }
    var showMoveCollectionDialog by remember { mutableStateOf(false) }
    var showDuplicateCleanDialog by remember { mutableStateOf(false) }
    var newCollectionName by remember { mutableStateOf("") }

    LaunchedEffect(focusSearchTrigger) {
        if (focusSearchTrigger > 0) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    LaunchedEffect(openNewCollectionTrigger) {
        if (openNewCollectionTrigger > 0) {
            showNewCollectionDialog = true
        }
    }

    val collectionsById = remember(uiState.collections) { uiState.collections.associateBy { it.id } }

    val appGroups = remember(uiState.publicScreenshots) {
        uiState.publicScreenshots
            .filter { it.status != "TRASHED" && !it.sourceAppLabel.isNullOrBlank() }
            .map { it.sourceAppLabel!! }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
    }

    val displayedItems = remember(
        uiState.publicScreenshots,
        uiState.privateScreenshots,
        uiState.trashedScreenshots,
        activeFilter,
        selectedCollectionId,
        selectedAppLabel,
        searchQuery,
        searchResults,
        isPrivateUnlocked
    ) {
        if (searchQuery.isNotBlank()) {
            searchResults ?: emptyList()
        } else {
            when (activeFilter) {
                VaultFilter.ALL -> uiState.publicScreenshots.filter { it.status != "TRASHED" }
                VaultFilter.PENDING -> uiState.publicScreenshots.filter { it.status == "PENDING" }
                VaultFilter.KEPT -> uiState.publicScreenshots.filter { it.status == "KEPT" }
                VaultFilter.COLLECTIONS -> {
                    val base = uiState.publicScreenshots.filter { it.status != "TRASHED" }
                    if (selectedCollectionId != null) {
                        base.filter { it.collectionId == selectedCollectionId }
                    } else {
                        base.filter { it.collectionId != null }
                    }
                }
                VaultFilter.BY_APP -> {
                    val base = uiState.publicScreenshots.filter { it.status != "TRASHED" }
                    if (selectedAppLabel != null) {
                        base.filter { it.sourceAppLabel == selectedAppLabel }
                    } else {
                        base.filter { !it.sourceAppLabel.isNullOrBlank() }
                    }
                }
                VaultFilter.TRASH -> uiState.trashedScreenshots
                VaultFilter.PRIVATE -> {
                    if (!uiState.settings.biometricVaultEnabled || isPrivateUnlocked) {
                        uiState.privateScreenshots
                    } else {
                        emptyList()
                    }
                }
            }
        }
    }

    val selectedEntities = remember(selectedIds.size, displayedItems) {
        val idSet = selectedIds.toSet()
        displayedItems.filter { it.id in idSet }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(8.dp))

        // Top Header + Engine Status Pill OR Contextual Multi-Select Bar
        if (selectedIds.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("vault_multiselect_bar")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { selectedIds.clear() }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Cancel selection")
                    }
                    Text(
                        text = "${selectedIds.size} selected",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            onKeepMultiple(selectedEntities)
                            selectedIds.clear()
                        },
                        modifier = Modifier.testTag("multi_keep_btn")
                    ) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = "Keep selected")
                    }
                    IconButton(
                        onClick = { showMoveCollectionDialog = true },
                        modifier = Modifier.testTag("multi_collection_btn")
                    ) {
                        Icon(Icons.Rounded.Folder, contentDescription = "Move to collection")
                    }
                    IconButton(
                        onClick = {
                            onExportMergedPdf(selectedEntities)
                            selectedIds.clear()
                        },
                        modifier = Modifier.testTag("multi_pdf_btn")
                    ) {
                        Icon(Icons.Rounded.PictureAsPdf, contentDescription = "Export Merged PDF")
                    }
                    IconButton(
                        onClick = {
                            onShareMultiple(selectedEntities)
                            selectedIds.clear()
                        },
                        modifier = Modifier.testTag("multi_share_btn")
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = "Share selected")
                    }
                    IconButton(
                        onClick = {
                            onTrashMultiple(selectedEntities)
                            selectedIds.clear()
                        },
                        modifier = Modifier.testTag("multi_delete_btn")
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete selected", tint = semantic.crimson)
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "AnyShot",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                StatusPill(
                    label = if (uiState.isMonitoringActive) {
                        "${uiState.settings.engineMode.label} · Armed"
                    } else {
                        "Paused"
                    },
                    color = if (uiState.isMonitoringActive) semantic.mint else semantic.amber,
                    bgColor = if (uiState.isMonitoringActive) semantic.mintBg else semantic.amberBg
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Pinned Offline FTS4 Search Bar
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { q ->
                onSearchQueryChange(q, activeFilter == VaultFilter.PRIVATE && isPrivateUnlocked)
            },
            placeholder = { Text("Search OCR text, notes, apps, collections…", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = "Search") },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchQueryChange("", false) }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                    }
                }
            },
            singleLine = true,
            shape = CircleShape,
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .testTag("search_vault_input")
        )

        Spacer(modifier = Modifier.height(10.dp))

        // Single-Row Horizontal Filter Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            VaultFilter.entries.forEach { filter ->
                val isSelected = activeFilter == filter
                val countSuffix = when (filter) {
                    VaultFilter.TRASH -> if (uiState.stats.trashedCount > 0) " (${uiState.stats.trashedCount})" else ""
                    VaultFilter.PRIVATE -> if (uiState.privateScreenshots.isNotEmpty()) " (${uiState.privateScreenshots.size})" else ""
                    else -> ""
                }
                FilterChip(
                    selected = isSelected,
                    onClick = {
                        if (filter == VaultFilter.PRIVATE && uiState.settings.biometricVaultEnabled && !isPrivateUnlocked) {
                            onRequestBiometricUnlock {
                                activeFilter = VaultFilter.PRIVATE
                                selectedIds.clear()
                            }
                        } else {
                            activeFilter = filter
                            selectedIds.clear()
                        }
                    },
                    leadingIcon = if (filter == VaultFilter.PRIVATE) {
                        { Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(15.dp)) }
                    } else null,
                    label = { Text("${filter.label}$countSuffix") },
                    modifier = Modifier.testTag("filter_chip_${filter.name.lowercase()}")
                )
            }
        }

        // Sub-row for Collections or By App or Trash Empty action
        if (activeFilter == VaultFilter.COLLECTIONS) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedCollectionId == null,
                    onClick = { selectedCollectionId = null },
                    label = { Text("All Collections") }
                )
                uiState.collections.forEach { col ->
                    FilterChip(
                        selected = selectedCollectionId == col.id,
                        onClick = { selectedCollectionId = col.id },
                        label = { Text(col.name) }
                    )
                }
                FilterChip(
                    selected = false,
                    onClick = { showNewCollectionDialog = true },
                    leadingIcon = { Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp)) },
                    label = { Text("New") },
                    modifier = Modifier.testTag("vault_new_collection_chip")
                )
            }
        } else if (activeFilter == VaultFilter.BY_APP && appGroups.isNotEmpty()) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedAppLabel == null,
                    onClick = { selectedAppLabel = null },
                    label = { Text("All Apps") }
                )
                appGroups.forEach { (label, count) ->
                    FilterChip(
                        selected = selectedAppLabel == label,
                        onClick = { selectedAppLabel = label },
                        leadingIcon = { Icon(Icons.Rounded.Apps, null, modifier = Modifier.size(15.dp)) },
                        label = { Text("$label ($count)") }
                    )
                }
            }
        } else if (activeFilter == VaultFilter.TRASH && uiState.trashedScreenshots.isNotEmpty()) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Auto-purges after ${uiState.settings.trashRetentionDays.coerceAtLeast(1)} days",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = onEmptyTrash,
                    modifier = Modifier.testTag("empty_trash_btn")
                ) {
                    Icon(Icons.Rounded.DeleteForever, null, tint = semantic.crimson, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Empty Trash", color = semantic.crimson)
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Main Scrollable Grid with Compact Collapsible Stats + Conditional Duplicates Banner
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 156.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!hasRequiredPermissions) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = semantic.amberBg,
                        border = BorderStroke(1.dp, semantic.amber.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onRequestOverlayPermission)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Finish setup for instant HUD", style = MaterialTheme.typography.titleSmall, color = semantic.amber)
                                Text(
                                    "Grant media & overlay permissions in Settings to capture shots automatically.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            TextButton(onClick = onRequestOverlayPermission) {
                                Text("Fix", color = semantic.amber)
                            }
                        }
                    }
                }
            }

            // Compact Collapsible Stats Bar
            item(span = { GridItemSpan(maxLineSpan) }) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, semantic.border),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { statsExpanded = !statsExpanded }
                        .testTag("vault_stats_bar")
                ) {
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                StatMiniBadge("Saved", formatBytes(uiState.stats.totalBytesSaved), semantic.mint)
                                StatMiniBadge("Timers", "${uiState.stats.activeTimerCount}", semantic.amber)
                                StatMiniBadge("Kept", "${uiState.stats.totalKeptCount}", MaterialTheme.colorScheme.primary)
                            }
                            Icon(
                                imageVector = if (statsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = "Toggle stats details",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        AnimatedVisibility(visible = statsExpanded) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${uiState.stats.totalDeletedCount} cleaned · ${uiState.stats.trashedCount} in Trash",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = if (uiState.hasSilentStorageAccess) "Silent Delete" else "Play-Safe Mode",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }

            // Conditional Duplicates Found Banner (only shown when near-duplicates exist!)
            if (uiState.duplicateCount > 0 && activeFilter != VaultFilter.TRASH && activeFilter != VaultFilter.PRIVATE) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = semantic.cyanBg,
                        border = BorderStroke(1.dp, semantic.cyan.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showDuplicateCleanDialog = true }
                            .testTag("duplicates_found_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.ContentCopy, null, tint = semantic.cyan, modifier = Modifier.size(18.dp))
                                Text(
                                    text = "${uiState.duplicateCount} near-duplicate shot(s) detected",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = semantic.cyan
                                )
                            }
                            Text(
                                text = "Clean",
                                style = MaterialTheme.typography.labelLarge,
                                color = semantic.cyan
                            )
                        }
                    }
                }
            }

            if (activeFilter == VaultFilter.PRIVATE && uiState.settings.biometricVaultEnabled && !isPrivateUnlocked) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    NativeSectionCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Rounded.Lock, contentDescription = null, tint = semantic.violet, modifier = Modifier.size(34.dp))
                            Text("Private Vault Locked", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Stored offline in a hidden .nomedia directory.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = { onRequestBiometricUnlock {} },
                                modifier = Modifier.testTag("unlock_private_vault_btn")
                            ) {
                                Text("Unlock with Biometrics")
                            }
                        }
                    }
                }
            } else if (displayedItems.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 44.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (searchQuery.isNotBlank()) "No matches for \"$searchQuery\"" else "Nothing in ${activeFilter.label}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (searchQuery.isNotBlank()) {
                                "Try searching OCR text, notes, source apps, or collection names."
                            } else {
                                "Take a screenshot anywhere on your phone to see the 5-icon floating HUD."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(displayedItems, key = { it.id }, contentType = { "shot" }) { shot ->
                    val isSelected = shot.id in selectedIds
                    val colName = shot.collectionId?.let { collectionsById[it]?.name }

                    VaultScreenshotCard(
                        screenshot = shot,
                        collectionName = colName,
                        isSelected = isSelected,
                        isTrashMode = activeFilter == VaultFilter.TRASH,
                        onClick = {
                            if (selectedIds.isNotEmpty()) {
                                if (isSelected) selectedIds.remove(shot.id) else selectedIds.add(shot.id)
                            } else {
                                onOpenDetail(shot)
                            }
                        },
                        onLongClick = {
                            if (isSelected) selectedIds.remove(shot.id) else selectedIds.add(shot.id)
                        },
                        onRestore = { onRestoreFromTrash(shot) }
                    )
                }
            }
        }
    }

    if (showNewCollectionDialog) {
        AlertDialog(
            onDismissRequest = { showNewCollectionDialog = false },
            title = { Text("New Collection") },
            text = {
                OutlinedTextField(
                    value = newCollectionName,
                    onValueChange = { newCollectionName = it },
                    placeholder = { Text("e.g., Recipes, Invoices, Travel") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("new_collection_name_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newCollectionName.isNotBlank()) {
                            onCreateCollection(newCollectionName)
                            newCollectionName = ""
                            showNewCollectionDialog = false
                        }
                    },
                    modifier = Modifier.testTag("confirm_new_collection_btn")
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewCollectionDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showMoveCollectionDialog) {
        AlertDialog(
            onDismissRequest = { showMoveCollectionDialog = false },
            title = { Text("Move ${selectedIds.size} shot(s) to Collection") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    uiState.collections.forEach { col ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                onAssignCollectionMultiple(selectedIds.toList(), col.id)
                                selectedIds.clear()
                                showMoveCollectionDialog = false
                            }
                        ) {
                            Text(col.name, modifier = Modifier.padding(14.dp), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMoveCollectionDialog = false }) { Text("Close") }
            }
        )
    }

    if (showDuplicateCleanDialog) {
        AlertDialog(
            onDismissRequest = { showDuplicateCleanDialog = false },
            title = { Text("Clean Near-Duplicates?") },
            text = {
                Text(
                    "AnyShot found ${uiState.duplicateCount} similar burst screenshot(s) using offline perceptual hashing (dHash). " +
                        "The newest shot in each group will be kept, and extras will move to Trash."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCleanDuplicates()
                        showDuplicateCleanDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = semantic.crimson)
                ) {
                    Text("Clean ${uiState.duplicateCount} Duplicate(s)")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDuplicateCleanDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun StatMiniBadge(label: String, value: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold),
            color = color
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private val VaultCardShape = RoundedCornerShape(18.dp)

@Composable
private fun LiveCountdownPill(
    targetTimeMillis: Long,
    color: Color,
    bgColor: Color,
    modifier: Modifier = Modifier
) {
    var nowMillis by remember(targetTimeMillis) { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(targetTimeMillis) {
        while (true) {
            val now = System.currentTimeMillis()
            nowMillis = now
            if (now >= targetTimeMillis) break
            delay(1000L)
        }
    }
    StatusPill(
        label = formatCountdown(targetTimeMillis, nowMillis),
        color = color,
        bgColor = bgColor,
        mono = true,
        modifier = modifier
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VaultScreenshotCard(
    screenshot: ScreenshotEntity,
    collectionName: String?,
    isSelected: Boolean,
    isTrashMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRestore: () -> Unit
) {
    val semantic = AppTheme.semantic
    val borderColor = if (isSelected) MaterialTheme.colorScheme.primary else semantic.border

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(VaultCardShape)
            .background(MaterialTheme.colorScheme.surface)
            .border(if (isSelected) 2.dp else 1.dp, borderColor, VaultCardShape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .testTag("vault_shot_card_${screenshot.id}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.82f)
        ) {
            ScreenshotThumbnail(
                uriString = screenshot.uriString,
                filePath = screenshot.filePath,
                contentDescription = screenshot.fileName,
                cornerRadius = 0.dp,
                modifier = Modifier.fillMaxSize()
            )

            // Status / Countdown badge (isolated 1-second ticker only inside pending cards)
            if (screenshot.status == "PENDING" && screenshot.deletionTime > 0L) {
                LiveCountdownPill(
                    targetTimeMillis = screenshot.deletionTime,
                    color = semantic.amber,
                    bgColor = semantic.amberBg.copy(alpha = 0.92f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                )
            } else if (screenshot.status == "KEPT") {
                StatusPill(
                    label = collectionName ?: "Kept",
                    color = semantic.mint,
                    bgColor = semantic.mintBg.copy(alpha = 0.92f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                )
            }

                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.CheckCircle,
                            contentDescription = "Selected",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = screenshot.sourceAppLabel ?: screenshot.fileName,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val subtitle = screenshot.note?.takeIf { it.isNotBlank() }
                    ?: screenshot.ocrText?.replace('\n', ' ')?.take(48)
                    ?: formatBytes(screenshot.fileSizeBytes)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (isTrashMode) {
                    TextButton(
                        onClick = onRestore,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .testTag("restore_shot_${screenshot.id}")
                    ) {
                        Icon(Icons.Rounded.RestoreFromTrash, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Restore")
                    }
                }
            }
    }
}
