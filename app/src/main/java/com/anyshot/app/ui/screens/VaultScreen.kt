package com.anyshot.app.ui.screens

import com.anyshot.app.ui.components.glassFinish
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anyshot.app.R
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
import kotlinx.coroutines.delay

enum class VaultFilter(val label: String, @DrawableRes val iconRes: Int) {
    ALL("All", R.drawable.ic_ui_sparkle),
    PENDING("Timers", R.drawable.ic_hud_timer),
    KEPT("Kept", R.drawable.ic_hud_keep),
    COLLECTIONS("Collections", R.drawable.ic_ui_folder),
    BY_APP("By App", R.drawable.ic_ui_apps),
    TRASH("Trash", R.drawable.ic_hud_delete),
    PRIVATE("Private", R.drawable.ic_ui_shield)
}

private val BentoHeroShape = RoundedCornerShape(26.dp)
private val BentoMiniShape = RoundedCornerShape(22.dp)
private val SpotlightShape = RoundedCornerShape(26.dp)
private val VaultCardShape = RoundedCornerShape(22.dp)
private val BannerShape = RoundedCornerShape(22.dp)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VaultScreen(
    uiState: DashboardUiState,
    openNewCollectionTrigger: Int,
    isPrivateUnlocked: Boolean,
    onPrivateTabVisibleChanged: (Boolean) -> Unit = {},
    onRequestBiometricUnlock: (onUnlocked: () -> Unit) -> Unit,
    onToggleMonitoringArmed: (Boolean) -> Unit,
    onPreviewHud: () -> Unit,
    onOpenDetail: (ScreenshotEntity) -> Unit,
    onKeepSingle: (ScreenshotEntity) -> Unit,
    onShareSingle: (ScreenshotEntity) -> Unit,
    onTrashSingle: (ScreenshotEntity) -> Unit,
    onKeepMultiple: (List<ScreenshotEntity>) -> Unit,
    onAssignCollectionMultiple: (List<Long>, Long?) -> Unit,
    onCreateCollection: (String) -> Unit,
    onShareMultiple: (List<ScreenshotEntity>) -> Unit,
    onTrashMultiple: (List<ScreenshotEntity>) -> Unit,
    onRestoreFromTrash: (ScreenshotEntity) -> Unit,
    onEmptyTrash: () -> Unit,
    onCleanExpiredScreenshots: () -> Unit,
    onTimerExpired: () -> Unit = {},
    onOpenSetup: () -> Unit,
    hasRequiredPermissions: Boolean,
    modifier: Modifier = Modifier
) {
    val semantic = AppTheme.semantic

    var activeFilter by remember { mutableStateOf(VaultFilter.ALL) }
    LaunchedEffect(activeFilter) {
        onPrivateTabVisibleChanged(activeFilter == VaultFilter.PRIVATE)
    }
    var selectedCollectionId by remember { mutableStateOf<Long?>(null) }
    var selectedAppLabel by remember { mutableStateOf<String?>(null) }

    val selectedIds = remember { mutableStateListOf<Long>() }
    var showNewCollectionDialog by remember { mutableStateOf(false) }
    var showEmptyTrashConfirmDialog by remember { mutableStateOf(false) }
    var pendingPermanentDeleteItems by remember { mutableStateOf<List<ScreenshotEntity>>(emptyList()) }
    var showMoveCollectionDialog by remember { mutableStateOf(false) }
    var newCollectionName by remember { mutableStateOf("") }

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
        isPrivateUnlocked
    ) {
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

    val showSpotlight = selectedIds.isEmpty() &&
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
        modifier = modifier.fillMaxSize()
    ) {
        Spacer(modifier = Modifier.height(8.dp))

        // Top Header OR Multi-Select Bar
        AnimatedContent(
            targetState = selectedIds.isNotEmpty(),
            transitionSpec = {
                (fadeIn() + scaleIn(initialScale = 0.96f, animationSpec = ZenithSprings.ExpressiveFastSpatial)) togetherWith
                    (fadeOut() + scaleOut(targetScale = 0.96f))
            },
            label = "vault_header_mode",
            modifier = Modifier.padding(horizontal = 16.dp)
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
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_cancel), tint = MaterialTheme.colorScheme.onPrimaryContainer)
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
                        Icon(Icons.Rounded.CheckCircle, contentDescription = stringResource(R.string.action_keep), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    IconButton(
                        onClick = { showMoveCollectionDialog = true },
                        modifier = Modifier.testTag("multi_collection_btn")
                    ) {
                        Icon(painterResource(R.drawable.ic_ui_folder), contentDescription = "Move to collection", tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    IconButton(
                        onClick = {
                            onShareMultiple(selectedEntities)
                            selectedIds.clear()
                        },
                        modifier = Modifier.testTag("multi_share_btn")
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.action_share), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    IconButton(
                        onClick = {
                            if (activeFilter == VaultFilter.TRASH || selectedEntities.any { it.status == "TRASHED" }) {
                                pendingPermanentDeleteItems = selectedEntities
                            } else {
                                onTrashMultiple(selectedEntities)
                                selectedIds.clear()
                            }
                        },
                        modifier = Modifier.testTag("multi_delete_btn")
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.action_delete), tint = semantic.crimson)
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )

                    // Calm Zenith scalloped status toggle pill
                    val isArmed = uiState.isMonitoringActive
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(
                                if (isArmed) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                            .zenithBounceClickable(
                                pressedScale = 0.93f,
                                onClick = { onToggleMonitoringArmed(!uiState.settings.monitorArmed) }
                            )
                            .padding(start = 6.dp, end = 14.dp, top = 5.dp, bottom = 5.dp)
                            .testTag("vault_shield_toggle"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ExpressiveScallopBadge(
                            containerColor = if (isArmed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            animateSpin = false,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                painter = painterResource(if (isArmed) R.drawable.ic_ui_shield else R.drawable.ic_ui_pause),
                                contentDescription = stringResource(
                                    if (isArmed) R.string.vault_status_active else R.string.vault_status_paused
                                ),
                                tint = if (isArmed) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Text(
                            text = stringResource(if (isArmed) R.string.vault_badge_active else R.string.vault_badge_paused),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (isArmed) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Edge-to-edge Shape-Morphing Filter Rail with trailing horizontal contentPadding
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(VaultFilter.entries, key = { it.name }) { filter ->
                val isSelected = activeFilter == filter
                val countSuffix = when (filter) {
                    VaultFilter.PENDING -> if (uiState.stats.activeTimerCount > 0) " ${uiState.stats.activeTimerCount}" else ""
                    VaultFilter.TRASH -> if (uiState.stats.trashedCount > 0) " ${uiState.stats.trashedCount}" else ""
                    VaultFilter.PRIVATE -> if (uiState.privateScreenshots.isNotEmpty()) " ${uiState.privateScreenshots.size}" else ""
                    else -> ""
                }
                val (selBg, selFg) = when (filter) {
                    VaultFilter.PENDING -> semantic.amberBg to semantic.amber
                    VaultFilter.TRASH -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
                    else -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                }
                ExpressiveMorphChip(
                    label = "${filter.label}$countSuffix",
                    selected = isSelected,
                    leadingIconRes = filter.iconRes,
                    selectedContainerColor = selBg,
                    selectedContentColor = selFg,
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

        LaunchedEffect(activeFilter, selectedCollectionId, selectedAppLabel) {
            selectedIds.clear()
        }

        // Sub-row for Collections / By App / Trash
        if (activeFilter == VaultFilter.COLLECTIONS) {
            Spacer(modifier = Modifier.height(8.dp))
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "col_all") {
                    ExpressiveMorphChip(
                        label = "All",
                        selected = selectedCollectionId == null,
                        onClick = { selectedCollectionId = null }
                    )
                }
                items(uiState.collections, key = { it.id }) { col ->
                    ExpressiveMorphChip(
                        label = col.name,
                        selected = selectedCollectionId == col.id,
                        onClick = { selectedCollectionId = col.id }
                    )
                }
                item(key = "col_new") {
                    ExpressiveMorphChip(
                        label = "New",
                        selected = false,
                        leadingIcon = Icons.Rounded.Add,
                        unselectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        unselectedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        onClick = { showNewCollectionDialog = true },
                        modifier = Modifier.testTag("vault_new_collection_chip")
                    )
                }
            }
        } else if (activeFilter == VaultFilter.BY_APP && appGroups.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "app_all") {
                    ExpressiveMorphChip(
                        label = "All Apps",
                        selected = selectedAppLabel == null,
                        onClick = { selectedAppLabel = null }
                    )
                }
                items(appGroups, key = { it.key }) { (label, count) ->
                    ExpressiveMorphChip(
                        label = "$label ($count)",
                        selected = selectedAppLabel == label,
                        leadingIconRes = R.drawable.ic_ui_apps,
                        onClick = { selectedAppLabel = label }
                    )
                }
            }
        } else if (activeFilter == VaultFilter.TRASH && uiState.trashedScreenshots.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Expires automatically after ${uiState.settings.trashRetentionDays.coerceAtLeast(1)} days",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                TextButton(
                    onClick = { showEmptyTrashConfirmDialog = true },
                    modifier = Modifier.testTag("empty_trash_btn")
                ) {
                    Text(stringResource(R.string.action_empty_trash), color = MaterialTheme.colorScheme.error)
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Main Scrollable Vault Canvas with native hold-and-slide drag multi-select
        val vaultGridState = rememberLazyGridState()
        val vaultHaptic = LocalHapticFeedback.current
        val vaultDensity = LocalDensity.current
        val vaultPadStartPx = remember(vaultDensity) { with(vaultDensity) { 16.dp.toPx() } }
        var vaultDragStartIdx by remember { mutableStateOf<Int?>(null) }
        var vaultDragLastIdx by remember { mutableStateOf<Int?>(null) }

        val currentDisplayedItems by rememberUpdatedState(displayedItems)

        fun findVaultShotIndexAt(pos: Offset): Int? {
            val lx = pos.x - vaultPadStartPx
            val ly = pos.y
            val hit = vaultGridState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                val key = info.key
                (key is Long || (key is String && key.startsWith("spotlight_"))) &&
                    lx >= info.offset.x && lx <= info.offset.x + info.size.width &&
                    ly >= info.offset.y && ly <= info.offset.y + info.size.height
            } ?: return null
            val shotId = when (val k = hit.key) {
                is Long -> k
                is String -> k.removePrefix("spotlight_").toLongOrNull()
                else -> null
            } ?: return null
            return currentDisplayedItems.indexOfFirst { it.id == shotId }.takeIf { it >= 0 }
        }

        LazyVerticalGrid(
            state = vaultGridState,
            columns = GridCells.Adaptive(minSize = 158.dp),
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { startOffset ->
                            val itemsNow = currentDisplayedItems
                            val idx = findVaultShotIndexAt(startOffset)
                            if (idx != null && idx in itemsNow.indices) {
                                vaultHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                val id = itemsNow[idx].id
                                if (id !in selectedIds) selectedIds.add(id)
                                vaultDragStartIdx = idx
                                vaultDragLastIdx = idx
                            }
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            val itemsNow = currentDisplayedItems
                            val startIdx = vaultDragStartIdx ?: return@detectDragGesturesAfterLongPress
                            val hitIdx = findVaultShotIndexAt(change.position)
                            if (hitIdx != null && hitIdx != vaultDragLastIdx) {
                                val lo = minOf(startIdx, hitIdx).coerceAtLeast(0)
                                val hi = maxOf(startIdx, hitIdx).coerceAtMost(itemsNow.lastIndex)
                                for (i in lo..hi) {
                                    val id = itemsNow[i].id
                                    if (id !in selectedIds) selectedIds.add(id)
                                }
                                vaultDragLastIdx = hitIdx
                            }
                        },
                        onDragEnd = { vaultDragStartIdx = null; vaultDragLastIdx = null },
                        onDragCancel = { vaultDragStartIdx = null; vaultDragLastIdx = null }
                    )
                },
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 132.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // One-tap batched cleanup banner for Android 11+ scoped storage expired screenshots
            if (uiState.expiredPendingScreenshots.isNotEmpty()) {
                item(key = "expired_clean_banner", span = { GridItemSpan(maxLineSpan) }, contentType = "banner") {
                    val count = uiState.expiredPendingScreenshots.size
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(BannerShape)
                            .background(MaterialTheme.colorScheme.errorContainer)
                            .zenithBounceClickable(pressedScale = 0.98f, onClick = onCleanExpiredScreenshots)
                            .padding(14.dp)
                            .testTag("vault_expired_clean_banner"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ExpressiveScallopBadge(
                            containerColor = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(42.dp)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_hud_timer),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onError,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.vault_expired_banner_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = "$count expired screenshot${if (count == 1) "" else "s"} ready to remove in one tap",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                            )
                        }
                        StatusPill(
                            label = stringResource(R.string.vault_expired_banner_action),
                            color = MaterialTheme.colorScheme.onError,
                            bgColor = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            // Clean guided setup prompt if essential permissions aren't granted yet
            if (!hasRequiredPermissions) {
                item(key = "perm_banner", span = { GridItemSpan(maxLineSpan) }, contentType = "banner") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(BannerShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .zenithBounceClickable(pressedScale = 0.98f, onClick = onOpenSetup)
                            .padding(14.dp)
                            .testTag("vault_setup_banner"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ExpressiveScallopBadge(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(42.dp)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_ui_sparkle),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.vault_setup_prompt_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.vault_setup_prompt_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill(
                            label = stringResource(R.string.vault_setup_prompt_action),
                            color = MaterialTheme.colorScheme.onPrimary,
                            bgColor = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Calm Single-Accent Hero Bento
            if (activeFilter != VaultFilter.TRASH && activeFilter != VaultFilter.PRIVATE) {
                item(key = "hero_bento", span = { GridItemSpan(maxLineSpan) }, contentType = "bento") {
                    VaultHeroBento(
                        totalBytesSaved = uiState.stats.totalBytesSaved,
                        totalDeletedCount = uiState.stats.totalDeletedCount,
                        totalKeptCount = uiState.stats.totalKeptCount,
                        activeTimerCount = uiState.stats.activeTimerCount,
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

            // Private Locked Vault OR Empty State OR Spotlight + Grid
            if (activeFilter == VaultFilter.PRIVATE && uiState.settings.biometricVaultEnabled && !isPrivateUnlocked) {
                item(key = "private_locked", span = { GridItemSpan(maxLineSpan) }, contentType = "empty") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(BentoHeroShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(horizontal = 24.dp, vertical = 34.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ExpressiveScallopBadge(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(80.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        Text(
                            text = stringResource(R.string.vault_private_locked_title),
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Text(
                            text = stringResource(R.string.vault_private_locked_body),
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
                            Text(stringResource(R.string.vault_unlock_action))
                        }
                    }
                }
            } else if (displayedItems.isEmpty()) {
                item(key = "empty_vault", span = { GridItemSpan(maxLineSpan) }, contentType = "empty") {
                    ExpressiveEmptyVaultState(
                        activeFilter = activeFilter,
                        onPreviewHud = onPreviewHud,
                        onResetFilter = { activeFilter = VaultFilter.ALL }
                    )
                }
            } else {
                if (spotlightItem != null) {
                    item(key = "spotlight_${spotlightItem.id}", span = { GridItemSpan(maxLineSpan) }, contentType = "spotlight") {
                        val colName = spotlightItem.collectionId?.let { collectionsById[it]?.name }
                        LatestCaptureSpotlightCard(
                            screenshot = spotlightItem,
                            collectionName = colName,
                            onOpen = { onOpenDetail(spotlightItem) },
                            onLongClick = { if (spotlightItem.id !in selectedIds) selectedIds.add(spotlightItem.id) },
                            onKeep = { onKeepSingle(spotlightItem) },
                            onShare = { onShareSingle(spotlightItem) },
                            onTrash = { onTrashSingle(spotlightItem) },
                            onTimerExpired = onTimerExpired
                        )
                    }
                }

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
                                if (isSelected) selectedIds.removeAll { it == shot.id } else selectedIds.add(shot.id)
                            } else {
                                onOpenDetail(shot)
                            }
                        },
                        onLongClick = {
                            if (isSelected) selectedIds.removeAll { it == shot.id } else selectedIds.add(shot.id)
                        },
                        onRestore = { onRestoreFromTrash(shot) },
                        onTimerExpired = onTimerExpired
                    )
                }
            }
        }
    }

    if (showEmptyTrashConfirmDialog) {
        val count = uiState.trashedScreenshots.size
        AlertDialog(
            onDismissRequest = { showEmptyTrashConfirmDialog = false },
            title = { Text("Empty Trash permanently?") },
            text = {
                Text(
                    "Permanently delete $count trashed screenshot${if (count == 1) "" else "s"}? This cannot be undone."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showEmptyTrashConfirmDialog = false
                        onEmptyTrash()
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_empty_trash_btn")
                ) {
                    Text("Delete permanently")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEmptyTrashConfirmDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (pendingPermanentDeleteItems.isNotEmpty()) {
        val itemsToDelete = pendingPermanentDeleteItems
        val count = itemsToDelete.size
        AlertDialog(
            onDismissRequest = { pendingPermanentDeleteItems = emptyList() },
            title = { Text("Delete permanently?") },
            text = {
                Text(
                    "Permanently delete $count trashed screenshot${if (count == 1) "" else "s"}? This cannot be undone."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingPermanentDeleteItems = emptyList()
                        onTrashMultiple(itemsToDelete)
                        selectedIds.clear()
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_permanent_delete_btn")
                ) {
                    Text("Delete permanently")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingPermanentDeleteItems = emptyList() }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showNewCollectionDialog) {
        AlertDialog(
            onDismissRequest = { showNewCollectionDialog = false },
            title = { Text("New collection") },
            text = {
                OutlinedTextField(
                    value = newCollectionName,
                    onValueChange = { newCollectionName = it },
                    placeholder = { Text("Recipes, Tickets, Travel…") },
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
                TextButton(onClick = { showNewCollectionDialog = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    if (showMoveCollectionDialog) {
        AlertDialog(
            onDismissRequest = { showMoveCollectionDialog = false },
            title = { Text("Move ${selectedIds.size} to collection") },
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
                TextButton(onClick = { showMoveCollectionDialog = false }) { Text(stringResource(R.string.action_close)) }
            }
        )
    }
}

/**
 * Calm Zenith Hero Bento:
 * - Left hero card in tonal primaryContainer ("Space saved")
 * - Right mini tiles in neutral surfaceContainerLow (amber icon for Timers, primary icon for Kept)
 */
@Composable
private fun VaultHeroBento(
    totalBytesSaved: Long,
    totalDeletedCount: Int,
    totalKeptCount: Int,
    activeTimerCount: Int,
    onTapPending: () -> Unit,
    onTapKept: () -> Unit
) {
    val semantic = AppTheme.semantic
    val totalHandled = (totalKeptCount + activeTimerCount + totalDeletedCount).coerceAtLeast(1)
    val keptFrac = totalKeptCount.toFloat() / totalHandled
    val pendingFrac = activeTimerCount.toFloat() / totalHandled

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(158.dp)
            .testTag("vault_stats_bar"),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Primary Hero Bento Tile
        Box(
            modifier = Modifier
                .weight(1.45f)
                .fillMaxHeight()
                .clip(BentoHeroShape)
                .background(MaterialTheme.colorScheme.primaryContainer)
                .padding(16.dp)
        ) {
            ExpressiveScallopBadge(
                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                lobes = 10,
                modifier = Modifier
                    .size(90.dp)
                    .align(Alignment.TopEnd)
            )

            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.vault_storage_reclaimed),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                )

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
                        text = "$totalDeletedCount cleaned automatically",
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
                    secondColor = semantic.amber,
                    trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.16f)
                )
            }
        }

        // Right Neutral Stacked Mini Tiles (Zenith tonal restraint)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(BentoMiniShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), BentoMiniShape)
                    .zenithBounceClickable(pressedScale = 0.95f, onClick = onTapPending)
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
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Icon(
                        painter = painterResource(R.drawable.ic_hud_timer),
                        contentDescription = null,
                        tint = semantic.amber,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Text(
                    text = "$activeTimerCount",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(BentoMiniShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), BentoMiniShape)
                    .zenithBounceClickable(pressedScale = 0.95f, onClick = onTapKept)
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
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Text(
                    text = "$totalKeptCount",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LatestCaptureSpotlightCard(
    screenshot: ScreenshotEntity,
    collectionName: String?,
    onOpen: () -> Unit,
    onLongClick: () -> Unit,
    onKeep: () -> Unit,
    onShare: () -> Unit,
    onTrash: () -> Unit,
    onTimerExpired: () -> Unit
) {
    val semantic = AppTheme.semantic

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SpotlightShape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), SpotlightShape)
            .combinedClickable(onClick = onOpen, onLongClick = onLongClick)
            .padding(12.dp)
            .testTag("vault_shot_card_${screenshot.id}"),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(104.dp)
                .height(138.dp)
                .clip(RoundedCornerShape(18.dp))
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
                    color = semantic.amber,
                    bgColor = semantic.amberBg.copy(alpha = 0.94f),
                    onExpired = onTimerExpired,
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
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        bgColor = MaterialTheme.colorScheme.surfaceContainerHigh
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

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (screenshot.status != "KEPT") {
                    SpotlightQuickPill(
                        icon = Icons.Rounded.CheckCircle,
                        label = stringResource(R.string.action_keep),
                        bgColor = MaterialTheme.colorScheme.primaryContainer,
                        fgColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        onClick = onKeep
                    )
                }
                SpotlightQuickPill(
                    icon = Icons.Rounded.Share,
                    label = stringResource(R.string.action_share),
                    bgColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    fgColor = MaterialTheme.colorScheme.onSurface,
                    onClick = onShare
                )
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f)).glassFinish(24.dp, MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f), interactive = true)
                        .zenithBounceClickable(pressedScale = 0.90f, onClick = onTrash),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Delete,
                        contentDescription = stringResource(R.string.action_delete),
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(17.dp)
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
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .height(36.dp)
            .clip(CircleShape)
            .background(bgColor).glassFinish(24.dp, bgColor, interactive = true)
            .zenithBounceClickable(pressedScale = 0.93f, onClick = onClick)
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
    onPreviewHud: () -> Unit,
    onResetFilter: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(BentoHeroShape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 24.dp, vertical = 34.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ExpressiveScallopBadge(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            lobes = 8,
            animateSpin = false,
            modifier = Modifier.size(84.dp)
        ) {
            Icon(
                painter = painterResource(activeFilter.iconRes),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(32.dp)
            )
        }

        Text(
            text = when (activeFilter) {
                VaultFilter.ALL -> stringResource(R.string.vault_empty_all_title)
                VaultFilter.PENDING -> stringResource(R.string.vault_empty_pending_title)
                VaultFilter.TRASH -> stringResource(R.string.vault_empty_trash_title)
                else -> "Nothing in ${activeFilter.label} yet"
            },
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )

        Text(
            text = when (activeFilter) {
                VaultFilter.PENDING -> stringResource(R.string.vault_empty_pending_body)
                VaultFilter.TRASH -> stringResource(R.string.vault_empty_trash_body)
                else -> stringResource(R.string.vault_empty_all_body)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(4.dp))

        if (activeFilter != VaultFilter.ALL) {
            Button(
                onClick = onResetFilter,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp)
            ) {
                Text("Show all")
            }
        } else {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .zenithBounceClickable(pressedScale = 0.94f, onClick = onPreviewHud)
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
                    text = stringResource(R.string.vault_preview_bar_action),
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
    onExpired: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val latestOnExpired by rememberUpdatedState(onExpired)
    var nowMillis by remember(targetTimeMillis) { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(targetTimeMillis) {
        val startedUnexpired = System.currentTimeMillis() < targetTimeMillis
        while (true) {
            val now = System.currentTimeMillis()
            nowMillis = now
            if (now >= targetTimeMillis) {
                if (startedUnexpired) latestOnExpired()
                break
            }
            delay(1000L)
        }
    }
    val isExpired = nowMillis >= targetTimeMillis
    StatusPill(
        label = formatCountdown(targetTimeMillis, nowMillis),
        color = if (isExpired) MaterialTheme.colorScheme.onErrorContainer else color,
        bgColor = if (isExpired) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.94f) else bgColor,
        mono = !isExpired,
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
    onRestore: () -> Unit,
    onTimerExpired: () -> Unit
) {
    val semantic = AppTheme.semantic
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

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.52f))
                        )
                    )
            )

            if (screenshot.status == "PENDING" && screenshot.deletionTime > 0L) {
                LiveCountdownPill(
                    targetTimeMillis = screenshot.deletionTime,
                    color = semantic.amber,
                    bgColor = semantic.amberBg.copy(alpha = 0.94f),
                    onExpired = onTimerExpired,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                )
            } else if (screenshot.status == "KEPT") {
                StatusPill(
                    label = collectionName ?: stringResource(R.string.action_kept),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    bgColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.94f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                )
            }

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
                            Icon(painterResource(R.drawable.ic_hud_ocr), contentDescription = "Text indexed", tint = Color.White, modifier = Modifier.size(13.dp))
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
                            Icon(painterResource(R.drawable.ic_ui_note), contentDescription = "Has note", tint = Color.White, modifier = Modifier.size(13.dp))
                        }
                    }
                }
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = isSelected,
                enter = scaleIn(animationSpec = spring(dampingRatio = 0.55f, stiffness = 700f)) + fadeIn(),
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
                    Icon(painterResource(R.drawable.ic_hud_undo), null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.action_restore))
                }
            }
        }
    }
}
