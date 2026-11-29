package com.anyshot.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.StickyNote2
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.ui.DashboardUiState
import com.anyshot.app.ui.components.ExpressiveMorphChip
import com.anyshot.app.ui.components.ExpressiveScallopBadge
import com.anyshot.app.ui.components.ExpressiveSegmentedProgressBar
import com.anyshot.app.ui.components.ScreenshotThumbnail
import com.anyshot.app.ui.components.StatusPill
import com.anyshot.app.ui.components.ZenithSprings
import com.anyshot.app.ui.components.formatBytes
import com.anyshot.app.ui.components.formatCountdown
import com.anyshot.app.ui.components.formatTimestamp
import com.anyshot.app.ui.components.zenithBounceClickable
import com.anyshot.app.ui.theme.AppTheme
import com.anyshot.app.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.delay

enum class VaultFilter(val label: String, val icon: ImageVector) {
    ALL("All", Icons.Rounded.AutoAwesome),
    PENDING("Pending", Icons.Rounded.Timer),
    KEPT("Kept", Icons.Rounded.CheckCircle),
    COLLECTIONS("Collections", Icons.Rounded.Folder),
    BY_APP("By App", Icons.Rounded.Apps),
    TRASH("Trash", Icons.Rounded.DeleteOutline),
    PRIVATE("Private", Icons.Rounded.Lock)
}

private val BentoHeroShape = RoundedCornerShape(28.dp)
private val BentoMiniShape = RoundedCornerShape(24.dp)
private val SpotlightShape = RoundedCornerShape(28.dp)
private val VaultCardShape = RoundedCornerShape(24.dp)
private val BannerShape = RoundedCornerShape(24.dp)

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
    onToggleMonitoringArmed: (Boolean) -> Unit,
    onPreviewHud: () -> Unit,
    onOpenDetail: (ScreenshotEntity) -> Unit,
    onKeepSingle: (ScreenshotEntity) -> Unit,
    onShareSingle: (ScreenshotEntity) -> Unit,
    onTrashSingle: (ScreenshotEntity) -> Unit,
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
    val haptics = uiState.settings.hapticsEnabled
    val focusRequester = remember { FocusRequester() }

    var activeFilter by remember { mutableStateOf(VaultFilter.ALL) }
    var selectedCollectionId by remember { mutableStateOf<Long?>(null) }
    var selectedAppLabel by remember { mutableStateOf<String?>(null) }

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

    // Feature the newest capture in an editorial Spotlight card when browsing All / Pending
    val showSpotlight = searchQuery.isBlank() &&
        selectedIds.isEmpty() &&
        (activeFilter == VaultFilter.ALL || activeFilter == VaultFilter.PENDING) &&
        displayedItems.isNotEmpty()
    val spotlightItem = if (showSpotlight) displayedItems.first() else null
    val gridItems = remember(displayedItems, showSpotlight) {
        if (showSpotlight && displayedItems.size > 1) displayedItems.drop(1)
        else if (showSpotlight) emptyList()
        else displayedItems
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

        // Top Expressive Header OR Animated Contextual Multi-Select Bar
        AnimatedContent(
            targetState = selectedIds.isNotEmpty(),
            transitionSpec = {
                (fadeIn() + scaleIn(initialScale = 0.95f, animationSpec = ZenithSprings.ExpressiveFastSpatial)) togetherWith
                    (fadeOut() + scaleOut(targetScale = 0.96f))
            },
            label = "vault_header_mode"
        ) { isSelecting ->
            if (isSelecting) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .testTag("vault_multiselect_bar"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { selectedIds.clear() }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Cancel selection", tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    Text(
                        text = "${selectedIds.size} selected",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            onKeepMultiple(selectedEntities)
                            selectedIds.clear()
                        },
                        modifier = Modifier.testTag("multi_keep_btn")
                    ) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = "Keep selected", tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    IconButton(
                        onClick = { showMoveCollectionDialog = true },
                        modifier = Modifier.testTag("multi_collection_btn")
                    ) {
                        Icon(Icons.Rounded.Folder, contentDescription = "Move to collection", tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    IconButton(
                        onClick = {
                            onExportMergedPdf(selectedEntities)
                            selectedIds.clear()
                        },
                        modifier = Modifier.testTag("multi_pdf_btn")
                    ) {
                        Icon(Icons.Rounded.PictureAsPdf, contentDescription = "Export Merged PDF", tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    IconButton(
                        onClick = {
                            onShareMultiple(selectedEntities)
                            selectedIds.clear()
                        },
                        modifier = Modifier.testTag("multi_share_btn")
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = "Share selected", tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    IconButton(
                        onClick = {
                            onTrashMultiple(selectedEntities)
                            selectedIds.clear()
                        },
                        modifier = Modifier.testTag("multi_delete_btn")
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete selected", tint = MaterialTheme.colorScheme.error)
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "AnyShot",
                            style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = if (uiState.isMonitoringActive) {
                                "${uiState.settings.engineMode.label} · Shield active"
                            } else {
                                "Shield paused · Tap badge to arm"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Zenith-style interactive scalloped M3 Expressive Shield Badge (tap to toggle Arm/Pause!)
                    val isArmed = uiState.isMonitoringActive
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(
                                if (isArmed) MaterialTheme.colorScheme.secondaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                            .zenithBounceClickable(
                                pressedScale = 0.92f,
                                hapticEnabled = haptics,
                                onClick = { onToggleMonitoringArmed(!uiState.settings.monitorArmed) }
                            )
                            .padding(start = 6.dp, end = 14.dp, top = 5.dp, bottom = 5.dp)
                            .testTag("vault_shield_toggle"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ExpressiveScallopBadge(
                            containerColor = if (isArmed) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant,
                            animateSpin = isArmed,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = if (isArmed) Icons.Rounded.Shield else Icons.Rounded.Pause,
                                contentDescription = if (isArmed) "Monitoring active" else "Monitoring paused",
                                tint = if (isArmed) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Text(
                            text = if (isArmed) "Armed" else "Paused",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (isArmed) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Borderless Material 3 Expressive Pill Search Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.Search,
                    contentDescription = "Search",
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(18.dp)
                )
            }
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (searchQuery.isEmpty()) {
                    Text(
                        text = "Search OCR text, notes, apps…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = searchQuery,
                    onValueChange = { q ->
                        onSearchQueryChange(q, activeFilter == VaultFilter.PRIVATE && isPrivateUnlocked)
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .testTag("search_vault_input")
                )
            }
            if (searchQuery.isNotEmpty()) {
                IconButton(
                    onClick = { onSearchQueryChange("", false) },
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "Clear search",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Expressive Shape-Morphing Filter Rail
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            VaultFilter.entries.forEach { filter ->
                val isSelected = activeFilter == filter
                val countSuffix = when (filter) {
                    VaultFilter.PENDING -> if (uiState.stats.activeTimerCount > 0) " ${uiState.stats.activeTimerCount}" else ""
                    VaultFilter.TRASH -> if (uiState.stats.trashedCount > 0) " ${uiState.stats.trashedCount}" else ""
                    VaultFilter.PRIVATE -> if (uiState.privateScreenshots.isNotEmpty()) " ${uiState.privateScreenshots.size}" else ""
                    else -> ""
                }
                val (selBg, selFg) = when (filter) {
                    VaultFilter.PENDING -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
                    VaultFilter.KEPT -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
                    VaultFilter.TRASH -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
                    else -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                }
                ExpressiveMorphChip(
                    label = "${filter.label}$countSuffix",
                    selected = isSelected,
                    leadingIcon = filter.icon,
                    selectedContainerColor = selBg,
                    selectedContentColor = selFg,
                    hapticsEnabled = haptics,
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
                    modifier = Modifier.testTag("filter_chip_${filter.name.lowercase()}")
                )
            }
        }

        // Sub-row for Collections / By App / Trash
        if (activeFilter == VaultFilter.COLLECTIONS) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ExpressiveMorphChip(
                    label = "All Collections",
                    selected = selectedCollectionId == null,
                    hapticsEnabled = haptics,
                    onClick = { selectedCollectionId = null }
                )
                uiState.collections.forEach { col ->
                    ExpressiveMorphChip(
                        label = col.name,
                        selected = selectedCollectionId == col.id,
                        hapticsEnabled = haptics,
                        onClick = { selectedCollectionId = col.id }
                    )
                }
                ExpressiveMorphChip(
                    label = "New",
                    selected = false,
                    leadingIcon = Icons.Rounded.Add,
                    unselectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    unselectedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    hapticsEnabled = haptics,
                    onClick = { showNewCollectionDialog = true },
                    modifier = Modifier.testTag("vault_new_collection_chip")
                )
            }
        } else if (activeFilter == VaultFilter.BY_APP && appGroups.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ExpressiveMorphChip(
                    label = "All Apps",
                    selected = selectedAppLabel == null,
                    hapticsEnabled = haptics,
                    onClick = { selectedAppLabel = null }
                )
                appGroups.forEach { (label, count) ->
                    ExpressiveMorphChip(
                        label = "$label ($count)",
                        selected = selectedAppLabel == label,
                        leadingIcon = Icons.Rounded.Apps,
                        hapticsEnabled = haptics,
                        onClick = { selectedAppLabel = label }
                    )
                }
            }
        } else if (activeFilter == VaultFilter.TRASH && uiState.trashedScreenshots.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Auto-purges after ${uiState.settings.trashRetentionDays.coerceAtLeast(1)} days",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                TextButton(
                    onClick = onEmptyTrash,
                    modifier = Modifier.testTag("empty_trash_btn")
                ) {
                    Icon(Icons.Rounded.DeleteForever, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Empty", color = MaterialTheme.colorScheme.error)
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Main Scrollable Expressive Vault Canvas
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 158.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 118.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Permission Onboarding Expressive Card
            if (!hasRequiredPermissions) {
                item(key = "perm_banner", span = { GridItemSpan(maxLineSpan) }, contentType = "banner") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(BannerShape)
                            .background(MaterialTheme.colorScheme.tertiaryContainer)
                            .zenithBounceClickable(
                                pressedScale = 0.97f,
                                hapticEnabled = haptics,
                                onClick = onRequestOverlayPermission
                            )
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        ExpressiveScallopBadge(
                            containerColor = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(44.dp)
                        ) {
                            Icon(
                                Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Activate instant floating HUD",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                "Enable Media & Overlay permissions in Settings to triage every screenshot in 1 tap.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }

            // Zenith-Style Asymmetric Expressive Hero Bento Dashboard (shown when browsing All / Pending / Kept)
            if (searchQuery.isBlank() && activeFilter != VaultFilter.TRASH && activeFilter != VaultFilter.PRIVATE) {
                item(key = "hero_bento", span = { GridItemSpan(maxLineSpan) }, contentType = "bento") {
                    VaultHeroBento(
                        totalBytesSaved = uiState.stats.totalBytesSaved,
                        totalDeletedCount = uiState.stats.totalDeletedCount,
                        totalKeptCount = uiState.stats.totalKeptCount,
                        activeTimerCount = uiState.stats.activeTimerCount,
                        hapticsEnabled = haptics,
                        onTapPending = {
                            activeFilter = VaultFilter.PENDING
                            selectedIds.clear()
                        },
                        onTapKept = {
                            activeFilter = VaultFilter.KEPT
                            selectedIds.clear()
                        }
                    )
                }
            }

            // Conditional Duplicates Expressive Banner
            if (uiState.duplicateCount > 0 && activeFilter != VaultFilter.TRASH && activeFilter != VaultFilter.PRIVATE) {
                item(key = "dup_banner", span = { GridItemSpan(maxLineSpan) }, contentType = "banner") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(BannerShape)
                            .background(MaterialTheme.colorScheme.secondaryContainer)
                            .zenithBounceClickable(
                                pressedScale = 0.97f,
                                hapticEnabled = haptics,
                                onClick = { showDuplicateCleanDialog = true }
                            )
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .testTag("duplicates_found_banner"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ExpressiveScallopBadge(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${uiState.duplicateCount} burst duplicate(s) found",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = "Keep the sharpest shot & clean extras",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                            )
                        }
                        StatusPill(
                            label = "Clean",
                            color = MaterialTheme.colorScheme.onSecondary,
                            bgColor = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
            }

            // Private Locked Vault OR Expressive Empty State OR Spotlight + Grid
            if (activeFilter == VaultFilter.PRIVATE && uiState.settings.biometricVaultEnabled && !isPrivateUnlocked) {
                item(key = "private_locked", span = { GridItemSpan(maxLineSpan) }, contentType = "empty") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(BentoHeroShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(horizontal = 24.dp, vertical = 34.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        ExpressiveScallopBadge(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(84.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        Text("Private Vault Locked", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            "Hidden offline inside an encrypted-access .nomedia directory.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Button(
                            onClick = { onRequestBiometricUnlock {} },
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                            modifier = Modifier.testTag("unlock_private_vault_btn")
                        ) {
                            Text("Unlock with Biometrics")
                        }
                    }
                }
            } else if (displayedItems.isEmpty()) {
                item(key = "empty_vault", span = { GridItemSpan(maxLineSpan) }, contentType = "empty") {
                    ExpressiveEmptyVaultState(
                        activeFilter = activeFilter,
                        searchQuery = searchQuery,
                        hapticsEnabled = haptics,
                        onPreviewHud = onPreviewHud,
                        onResetFilter = {
                            if (searchQuery.isNotBlank()) onSearchQueryChange("", false)
                            else activeFilter = VaultFilter.ALL
                        }
                    )
                }
            } else {
                // Featured Latest Capture Editorial Spotlight Card
                if (spotlightItem != null) {
                    item(key = "spotlight_${spotlightItem.id}", span = { GridItemSpan(maxLineSpan) }, contentType = "spotlight") {
                        val colName = spotlightItem.collectionId?.let { collectionsById[it]?.name }
                        LatestCaptureSpotlightCard(
                            screenshot = spotlightItem,
                            collectionName = colName,
                            hapticsEnabled = haptics,
                            onOpen = { onOpenDetail(spotlightItem) },
                            onLongClick = { selectedIds.add(spotlightItem.id) },
                            onKeep = { onKeepSingle(spotlightItem) },
                            onShare = { onShareSingle(spotlightItem) },
                            onTrash = { onTrashSingle(spotlightItem) }
                        )
                    }
                }

                // Remaining Expressive Magazine Grid Cards
                items(gridItems, key = { it.id }, contentType = { "shot" }) { shot ->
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
                    shape = CircleShape,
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
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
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
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = semantic.crimson)
                ) {
                    Text("Clean ${uiState.duplicateCount}")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDuplicateCleanDialog = false }) { Text("Cancel") }
            }
        )
    }
}

/**
 * Zenith-style Asymmetric Material 3 Expressive Hero Bento Dashboard.
 * Left card: Large storage reclaimed display numeral + animated multi-segment progress bar.
 * Right column: Two tactile jump-to-filter counter tiles (Timers & Kept).
 */
@Composable
private fun VaultHeroBento(
    totalBytesSaved: Long,
    totalDeletedCount: Int,
    totalKeptCount: Int,
    activeTimerCount: Int,
    hapticsEnabled: Boolean,
    onTapPending: () -> Unit,
    onTapKept: () -> Unit
) {
    val totalHandled = (totalKeptCount + activeTimerCount + totalDeletedCount).coerceAtLeast(1)
    val keptFrac = totalKeptCount.toFloat() / totalHandled
    val pendingFrac = activeTimerCount.toFloat() / totalHandled

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(166.dp)
            .testTag("vault_stats_bar"),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Primary Hero Bento Tile (60% width)
        Box(
            modifier = Modifier
                .weight(1.45f)
                .fillMaxHeight()
                .clip(BentoHeroShape)
                .background(MaterialTheme.colorScheme.primaryContainer)
                .padding(16.dp)
        ) {
            // Subtle organic decorative scallop watermark
            ExpressiveScallopBadge(
                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                lobes = 10,
                modifier = Modifier
                    .size(96.dp)
                    .align(Alignment.TopEnd)
            )

            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Storage Reclaimed",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                    )
                }

                Column {
                    AnimatedContent(
                        targetState = formatBytes(totalBytesSaved),
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "saved_bytes_anim"
                    ) { formatted ->
                        Text(
                            text = formatted,
                            style = MaterialTheme.typography.displaySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1
                        )
                    }
                    Text(
                        text = "$totalDeletedCount temporary shots cleaned",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                ExpressiveSegmentedProgressBar(
                    firstFraction = keptFrac,
                    secondFraction = pendingFrac,
                    firstColor = MaterialTheme.colorScheme.primary,
                    secondColor = MaterialTheme.colorScheme.tertiary,
                    trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.16f)
                )
            }
        }

        // Right Stacked Mini Bento Tiles (40% width)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Timers Bento Card
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(BentoMiniShape)
                    .background(MaterialTheme.colorScheme.tertiaryContainer)
                    .zenithBounceClickable(
                        pressedScale = 0.94f,
                        hapticEnabled = hapticsEnabled,
                        onClick = onTapPending
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Timers",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                    )
                    Icon(
                        Icons.Rounded.Timer,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Text(
                    text = "$activeTimerCount",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
            }

            // Kept Vault Bento Card
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(BentoMiniShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .zenithBounceClickable(
                        pressedScale = 0.94f,
                        hapticEnabled = hapticsEnabled,
                        onClick = onTapKept
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Kept",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                    )
                    Icon(
                        Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Text(
                    text = "$totalKeptCount",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }
    }
}

/**
 * Editorial "Latest Capture" Spotlight Card with 1-tap tactile Keep / Share / Trash actions.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LatestCaptureSpotlightCard(
    screenshot: ScreenshotEntity,
    collectionName: String?,
    hapticsEnabled: Boolean,
    onOpen: () -> Unit,
    onLongClick: () -> Unit,
    onKeep: () -> Unit,
    onShare: () -> Unit,
    onTrash: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SpotlightShape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .combinedClickable(onClick = onOpen, onLongClick = onLongClick)
            .padding(12.dp)
            .testTag("vault_shot_card_${screenshot.id}"),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(108.dp)
                .height(142.dp)
                .clip(RoundedCornerShape(20.dp))
        ) {
            ScreenshotThumbnail(
                uriString = screenshot.uriString,
                filePath = screenshot.filePath,
                contentDescription = screenshot.fileName,
                cornerRadius = 0.dp,
                reqWidth = 280,
                reqHeight = 360,
                modifier = Modifier.fillMaxSize()
            )
            if (screenshot.status == "PENDING" && screenshot.deletionTime > 0L) {
                LiveCountdownPill(
                    targetTimeMillis = screenshot.deletionTime,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    bgColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.94f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusPill(
                    label = "Latest",
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    bgColor = MaterialTheme.colorScheme.primaryContainer
                )
                if (collectionName != null) {
                    StatusPill(
                        label = collectionName,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        bgColor = MaterialTheme.colorScheme.secondaryContainer
                    )
                }
            }

            Text(
                text = screenshot.sourceAppLabel ?: screenshot.fileName,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            val previewText = screenshot.note?.takeIf { it.isNotBlank() }
                ?: screenshot.ocrText?.replace('\n', ' ')?.take(72)
                ?: "${formatTimestamp(screenshot.capturedTime)} · ${formatBytes(screenshot.fileSizeBytes)}"

            Text(
                text = previewText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(2.dp))

            // 1-Tap Tactile Quick Actions right on the Spotlight Card
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (screenshot.status != "KEPT") {
                    SpotlightQuickPill(
                        icon = Icons.Rounded.CheckCircle,
                        label = "Keep",
                        bgColor = MaterialTheme.colorScheme.secondaryContainer,
                        fgColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        hapticsEnabled = hapticsEnabled,
                        onClick = onKeep
                    )
                }
                SpotlightQuickPill(
                    icon = Icons.Rounded.Share,
                    label = "Share",
                    bgColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    fgColor = MaterialTheme.colorScheme.onSurface,
                    hapticsEnabled = hapticsEnabled,
                    onClick = onShare
                )
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.75f))
                        .zenithBounceClickable(
                            pressedScale = 0.88f,
                            hapticEnabled = hapticsEnabled,
                            onClick = onTrash
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = "Trash latest screenshot",
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SpotlightQuickPill(
    icon: ImageVector,
    label: String,
    bgColor: Color,
    fgColor: Color,
    hapticsEnabled: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .height(36.dp)
            .clip(CircleShape)
            .background(bgColor)
            .zenithBounceClickable(
                pressedScale = 0.92f,
                hapticEnabled = hapticsEnabled,
                onClick = onClick
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(icon, contentDescription = null, tint = fgColor, modifier = Modifier.size(15.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = fgColor)
    }
}

@Composable
private fun ExpressiveEmptyVaultState(
    activeFilter: VaultFilter,
    searchQuery: String,
    hapticsEnabled: Boolean,
    onPreviewHud: () -> Unit,
    onResetFilter: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(BentoHeroShape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 24.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ExpressiveScallopBadge(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            lobes = 8,
            animateSpin = true,
            modifier = Modifier.size(92.dp)
        ) {
            Icon(
                imageVector = if (searchQuery.isNotBlank()) Icons.Rounded.Search else activeFilter.icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(36.dp)
            )
        }

        Text(
            text = when {
                searchQuery.isNotBlank() -> "No matches for \"$searchQuery\""
                activeFilter == VaultFilter.ALL -> "Your Vault is spotless"
                activeFilter == VaultFilter.PENDING -> "Zero pending timers"
                activeFilter == VaultFilter.TRASH -> "Trash is empty"
                else -> "Nothing in ${activeFilter.label} yet"
            },
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )

        Text(
            text = if (searchQuery.isNotBlank()) {
                "Try searching text inside screenshots, personal notes, source apps, or collection names."
            } else {
                "Take a screenshot anywhere on your phone to trigger the 5-icon floating HUD, or test it right now."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(4.dp))

        if (searchQuery.isNotBlank() || activeFilter != VaultFilter.ALL) {
            Button(
                onClick = onResetFilter,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp)
            ) {
                Text(if (searchQuery.isNotBlank()) "Clear Search" else "Show All Shots")
            }
        } else {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .zenithBounceClickable(
                        pressedScale = 0.94f,
                        hapticEnabled = hapticsEnabled,
                        onClick = onPreviewHud
                    )
                    .padding(horizontal = 22.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Preview Floating HUD",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            }
        }
    }
}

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
    val hasOcr = !screenshot.ocrText.isNullOrBlank()
    val hasNote = !screenshot.note.isNullOrBlank()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(VaultCardShape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .then(
                if (isSelected) Modifier.border(2.5.dp, MaterialTheme.colorScheme.primary, VaultCardShape)
                else Modifier
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .testTag("vault_shot_card_${screenshot.id}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.80f)
        ) {
            ScreenshotThumbnail(
                uriString = screenshot.uriString,
                filePath = screenshot.filePath,
                contentDescription = screenshot.fileName,
                cornerRadius = 0.dp,
                modifier = Modifier.fillMaxSize()
            )

            // Subtle bottom gradient scrim for effortless readability of floating badges
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.56f))
                        )
                    )
            )

            // Status / Countdown floating badge
            if (screenshot.status == "PENDING" && screenshot.deletionTime > 0L) {
                LiveCountdownPill(
                    targetTimeMillis = screenshot.deletionTime,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    bgColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.94f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                )
            } else if (screenshot.status == "KEPT") {
                StatusPill(
                    label = collectionName ?: "Kept",
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    bgColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.94f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                )
            }

            // Bottom micro indicators (OCR / Note)
            if (hasOcr || hasNote) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (hasOcr) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.55f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Description, contentDescription = "OCR indexed", tint = Color.White, modifier = Modifier.size(13.dp))
                        }
                    }
                    if (hasNote) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.55f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.StickyNote2, contentDescription = "Has note", tint = Color.White, modifier = Modifier.size(13.dp))
                        }
                    }
                }
            }

            // Bouncy Scallop Selection Badge
            androidx.compose.animation.AnimatedVisibility(
                visible = isSelected,
                enter = scaleIn(animationSpec = spring(dampingRatio = 0.52f, stiffness = 700f)) + fadeIn(),
                exit = scaleOut() + fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
            ) {
                ExpressiveScallopBadge(
                    containerColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        Icons.Rounded.CheckCircle,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }

        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = screenshot.sourceAppLabel ?: screenshot.fileName,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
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
                Spacer(modifier = Modifier.height(2.dp))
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
