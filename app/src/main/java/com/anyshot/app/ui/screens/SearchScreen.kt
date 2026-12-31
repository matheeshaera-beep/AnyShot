package com.anyshot.app.ui.screens

import com.anyshot.app.ui.components.LiquidGlassBackdropHost
import com.anyshot.app.ui.components.glassLens
import com.anyshot.app.ui.theme.LocalLiquidGlassEnabled
import com.anyshot.app.ui.components.glassFinish
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anyshot.app.R
import com.anyshot.app.data.CollectionEntity
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.ui.DashboardUiState
import com.anyshot.app.ui.components.ExpressiveIconBadge
import com.anyshot.app.ui.components.ExpressiveMorphChip
import com.anyshot.app.ui.components.ScreenshotThumbnail
import com.anyshot.app.ui.components.StatusPill
import com.anyshot.app.ui.components.ZenithSprings
import com.anyshot.app.ui.components.zenithBounceClickable
import com.anyshot.app.ui.theme.AppTheme
import kotlinx.coroutines.launch
import java.io.File

enum class SearchFocusRequest {
    NONE,
    FOCUS,
    TOGGLE
}

data class SearchFocusEvent(
    val token: Int = 0,
    val request: SearchFocusRequest = SearchFocusRequest.NONE
)

private class SearchLayoutRefs {
    var searchBarBoundsInRoot: Rect? = null
    var rootCoordinates: LayoutCoordinates? = null
}

private enum class SearchQuickFilter(val label: String) {
    RECENT_OCR("Recent OCR"),
    EXPIRING_SOON("Expiring Soon"),
    PINNED("Pinned")
}

private val BatchTimerOptions = listOf(
    1L to "1 minute",
    5L to "5 minutes",
    15L to "15 minutes",
    60L to "1 hour",
    1440L to "24 hours"
)

@Stable
class SelectionManager {
    private val _selectedIds = mutableStateListOf<Long>()
    val selectedIds: List<Long> get() = _selectedIds
    val isSelecting: Boolean get() = _selectedIds.isNotEmpty()
    val count: Int get() = _selectedIds.size

    fun isSelected(id: Long): Boolean = id in _selectedIds

    fun toggle(id: Long) {
        if (id in _selectedIds) _selectedIds.remove(id) else _selectedIds.add(id)
    }

    fun select(id: Long) {
        if (id !in _selectedIds) _selectedIds.add(id)
    }

    fun selectAll(ids: Collection<Long>) {
        _selectedIds.clear()
        _selectedIds.addAll(ids)
    }

    fun clear() {
        _selectedIds.clear()
    }

    fun retainAll(validIds: Set<Long>) {
        if (_selectedIds.isEmpty()) return
        _selectedIds.removeAll { it !in validIds }
    }
}

@Composable
private fun rememberSelectionManager(): SelectionManager = remember { SelectionManager() }

/**
 * Dedicated Search tab inspired by PixelFlow's interaction patterns, adapted to Material 3 Expressive:
 * - Elevated rounded pill ScreenshotSearchBar with animated trailing clear button
 * - Empty-query quick-browse CollectionCards + quick filter chips (Recent OCR, Expiring Soon, Pinned, Source Apps)
 * - Live offline FTS4 search matching OCR text, notes, collections, and source apps
 * - Pinch-to-zoom ZoomableGrid stepping smoothly between 2, 3, and 4 columns
 * - Coil AsyncImage ScreenshotGridItem with spring selection scale, border width morph, and top checkmark badge
 * - Drag multi-selection (SelectionManager) with Select All & batch Move, Timer, Share, Delete
 */
@Composable
fun SearchScreen(
    uiState: DashboardUiState,
    searchQuery: String,
    searchResults: List<ScreenshotEntity>?,
    searchFocusEvent: SearchFocusEvent,
    onConsumeSearchFocusRequest: () -> Unit,
    onSearchQueryChange: (String, Boolean) -> Unit,
    onOpenDetail: (ScreenshotEntity) -> Unit,
    onAssignCollectionMultiple: (List<Long>, Long?) -> Unit,
    onSetTimerMultiple: (List<ScreenshotEntity>, Long) -> Unit,
    onShareMultiple: (List<ScreenshotEntity>) -> Unit,
    onTrashMultiple: (List<ScreenshotEntity>) -> Unit,
    navDockTopInRootProvider: () -> Float = { Float.MAX_VALUE },
    modifier: Modifier = Modifier
) {
    val semantic = AppTheme.semantic
    val density = LocalDensity.current
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val selection = rememberSelectionManager()
    val gridState = rememberLazyGridState()
    val layoutRefs = remember { SearchLayoutRefs() }

    var isSearchBarFocused by remember { mutableStateOf(false) }
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    val isImeVisible by rememberUpdatedState(imeBottomPx > 0)

    var activeQuickFilter by remember { mutableStateOf<SearchQuickFilter?>(null) }
    var selectedCollectionId by remember { mutableStateOf<Long?>(null) }
    var selectedSourceApp by remember { mutableStateOf<String?>(null) }
    var columnCount by remember { mutableIntStateOf(3) }
    val pinchScale = remember { Animatable(1f) }

    var showMoveCollectionDialog by remember { mutableStateOf(false) }
    var showBatchTimerDialog by remember { mutableStateOf(false) }

    fun dismissSearchKeyboard() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }

    fun openSearchKeyboard() {
        runCatching {
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    fun toggleSearchKeyboard() {
        if (isImeVisible || isSearchBarFocused) {
            dismissSearchKeyboard()
        } else {
            openSearchKeyboard()
        }
    }

    LaunchedEffect(searchFocusEvent.token) {
        when (searchFocusEvent.request) {
            SearchFocusRequest.NONE -> Unit
            SearchFocusRequest.FOCUS -> {
                onConsumeSearchFocusRequest()
                kotlinx.coroutines.delay(50L)
                openSearchKeyboard()
            }
            SearchFocusRequest.TOGGLE -> {
                onConsumeSearchFocusRequest()
                toggleSearchKeyboard()
            }
        }
    }

    // Dismiss keyboard smoothly as soon as the user starts scrolling the results grid
    LaunchedEffect(gridState.isScrollInProgress) {
        if (gridState.isScrollInProgress && (isSearchBarFocused || isImeVisible)) {
            dismissSearchKeyboard()
        }
    }

    val allActivePublic = remember(uiState.publicScreenshots) {
        uiState.publicScreenshots.filter { it.status != "TRASHED" }
    }

    val collectionCounts = remember(allActivePublic) {
        allActivePublic.mapNotNull { it.collectionId }.groupingBy { it }.eachCount()
    }

    val sourceAppGroups = remember(allActivePublic) {
        allActivePublic
            .mapNotNull { it.sourceAppLabel?.takeIf { lbl -> lbl.isNotBlank() } }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .take(8)
    }

    val hasActiveBrowseFilter = activeQuickFilter != null || selectedCollectionId != null || selectedSourceApp != null
    val isBrowsingEmptyState = searchQuery.isBlank() && !hasActiveBrowseFilter

    // Handle Back press cleanly inside Search: clear multi-select first, then active query/filters
    BackHandler(enabled = selection.isSelecting || searchQuery.isNotBlank() || hasActiveBrowseFilter) {
        when {
            selection.isSelecting -> selection.clear()
            else -> {
                dismissSearchKeyboard()
                onSearchQueryChange("", false)
                activeQuickFilter = null
                selectedCollectionId = null
                selectedSourceApp = null
            }
        }
    }

    val displayedItems = remember(
        searchQuery,
        searchResults,
        allActivePublic,
        activeQuickFilter,
        selectedCollectionId,
        selectedSourceApp
    ) {
        when {
            searchQuery.isNotBlank() -> searchResults ?: emptyList()
            selectedCollectionId != null -> allActivePublic.filter { it.collectionId == selectedCollectionId }
            selectedSourceApp != null -> allActivePublic.filter { it.sourceAppLabel == selectedSourceApp }
            activeQuickFilter == SearchQuickFilter.RECENT_OCR ->
                allActivePublic.filter { !it.ocrText.isNullOrBlank() }
            activeQuickFilter == SearchQuickFilter.EXPIRING_SOON ->
                allActivePublic
                    .filter { it.status == "PENDING" && it.deletionTime > 0L }
                    .sortedBy { it.deletionTime }
            activeQuickFilter == SearchQuickFilter.PINNED ->
                allActivePublic.filter {
                    (it.reminderAtMillis != null && it.reminderAtMillis > 0L) || it.status == "KEPT"
                }
            else -> allActivePublic
        }
    }

    // Prune any stale selection IDs if screenshots were deleted/trashed or filtered out
    LaunchedEffect(displayedItems) {
        if (selection.isSelecting) {
            selection.retainAll(displayedItems.map { it.id }.toSet())
        }
    }

    val selectedIds = selection.selectedIds.toSet()
    val selectedEntities = remember(selectedIds, displayedItems) {
        displayedItems.filter { it.id in selectedIds }
    }

    val latestNavDockTopProvider by rememberUpdatedState(navDockTopInRootProvider)

    val glass = LocalLiquidGlassEnabled.current
    val headerDensity = LocalDensity.current
    var headerHeight by remember { mutableStateOf(130.dp) }
    LiquidGlassBackdropHost(
        captureEnabled = glass,
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { layoutRefs.rootCoordinates = it }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
                    if (!isSearchBarFocused && !isImeVisible) return@awaitEachGesture
                    val coords = layoutRefs.rootCoordinates ?: return@awaitEachGesture
                    if (!coords.isAttached) return@awaitEachGesture
                    val rootPos = coords.localToRoot(down.position)
                    val barBounds = layoutRefs.searchBarBoundsInRoot
                    val navDockTop = latestNavDockTopProvider()
                    // Never interfere with taps on the search bar itself or on the floating bottom nav dock
                    if (barBounds != null && barBounds.contains(rootPos)) return@awaitEachGesture
                    if (rootPos.y >= navDockTop) return@awaitEachGesture
                    val up = waitForUpOrCancellation(pass = PointerEventPass.Final)
                    if (up != null && !up.isConsumed) {
                        dismissSearchKeyboard()
                    }
                }
            },
        backdropContent = {
            // Pinch-to-Zoom ZoomableGrid with drag multi-selection
            ZoomableScreenshotGrid(
                items = displayedItems,
                collections = uiState.collections,
                collectionCounts = collectionCounts,
                showCollectionsHeader = isBrowsingEmptyState && uiState.collections.isNotEmpty(),
                activeCollectionId = selectedCollectionId,
                activeFilterLabel = when {
                    searchQuery.isNotBlank() -> "${displayedItems.size} result(s) for \"$searchQuery\""
                    selectedCollectionId != null -> uiState.collections.firstOrNull { it.id == selectedCollectionId }?.name
                    selectedSourceApp != null -> selectedSourceApp
                    activeQuickFilter != null -> activeQuickFilter?.label
                    else -> "All screenshots (${displayedItems.size})"
                },
                columnCount = columnCount,
                onCycleColumns = { columnCount = when (columnCount) { 2 -> 3; 3 -> 4; else -> 2 } },
                pinchScale = pinchScale,
                onStepColumns = { delta ->
                    val next = (columnCount + delta).coerceIn(2, 4)
                    if (next != columnCount) columnCount = next
                },
                gridState = gridState,
                selection = selection,
                onSelectCollection = { colId ->
                    selectedCollectionId = if (selectedCollectionId == colId) null else colId
                    activeQuickFilter = null
                    selectedSourceApp = null
                    selection.clear()
                },
                onClearFilters = {
                    onSearchQueryChange("", false)
                    activeQuickFilter = null
                    selectedCollectionId = null
                    selectedSourceApp = null
                },
                onOpenDetail = { shot ->
                    dismissSearchKeyboard()
                    onOpenDetail(shot)
                },
                headerHeight = headerHeight,
                modifier = Modifier.fillMaxSize()
            )
        }
    ) {
        Column(
            Modifier.fillMaxWidth()
                .onSizeChanged { headerHeight = with(headerDensity) { it.height.toDp() } }
                .then(if (glass) Modifier else Modifier.background(MaterialTheme.colorScheme.background))
                .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
        ) {
            Spacer(modifier = Modifier.height(8.dp))

            // Top contextual multi-select bar OR elevated pill ScreenshotSearchBar
            AnimatedContent(
                targetState = selection.isSelecting,
                transitionSpec = {
                    (fadeIn() + scaleIn(initialScale = 0.96f, animationSpec = ZenithSprings.ExpressiveFastSpatial)) togetherWith
                        (fadeOut() + scaleOut(targetScale = 0.96f))
                },
                label = "search_header_mode",
                modifier = Modifier.padding(horizontal = 16.dp)
            ) { selecting ->
                if (selecting) {
                    Surface(
                        shape = CircleShape,
                        color = if (glass) Color.Transparent else MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .glassLens(32.dp).testTag("search_multiselect_bar")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { selection.clear() }) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.action_cancel),
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Text(
                                text = "${selection.count}",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            TextButton(
                                onClick = {
                                    if (selection.count == displayedItems.size) {
                                        selection.clear()
                                    } else {
                                        selection.selectAll(displayedItems.map { it.id })
                                    }
                                },
                                modifier = Modifier.testTag("search_select_all_btn")
                            ) {
                                Text(
                                    text = if (selection.count == displayedItems.size) "None" else "All",
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            IconButton(
                                onClick = { showMoveCollectionDialog = true },
                                modifier = Modifier.testTag("search_batch_move_btn")
                            ) {
                                Icon(
                                    painterResource(R.drawable.ic_ui_folder),
                                    contentDescription = "Move to collection",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            IconButton(
                                onClick = { showBatchTimerDialog = true },
                                modifier = Modifier.testTag("search_batch_timer_btn")
                            ) {
                                Icon(
                                    painterResource(R.drawable.ic_hud_timer),
                                    contentDescription = "Set timer",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            IconButton(
                                onClick = {
                                    onShareMultiple(selectedEntities)
                                    selection.clear()
                                },
                                modifier = Modifier.testTag("search_batch_share_btn")
                            ) {
                                Icon(
                                    Icons.Rounded.Share,
                                    contentDescription = stringResource(R.string.action_share),
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            IconButton(
                                onClick = {
                                    onTrashMultiple(selectedEntities)
                                    selection.clear()
                                },
                                modifier = Modifier.testTag("search_batch_delete_btn")
                            ) {
                                Icon(
                                    Icons.Rounded.Delete,
                                    contentDescription = stringResource(R.string.action_delete),
                                    tint = semantic.crimson
                                )
                            }
                        }
                    }
                } else {
                    ScreenshotSearchBar(
                        query = searchQuery,
                        onQueryChange = { q ->
                            onSearchQueryChange(q, false)
                            if (q.isNotBlank()) {
                                activeQuickFilter = null
                                selectedCollectionId = null
                                selectedSourceApp = null
                            }
                        },
                        focusRequester = focusRequester,
                        onFocusChanged = { isSearchBarFocused = it },
                        onToggleKeyboard = { toggleSearchKeyboard() },
                        onSubmitSearch = { dismissSearchKeyboard() },
                        modifier = Modifier.onGloballyPositioned { layoutRefs.searchBarBoundsInRoot = it.boundsInRoot() }
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Quick filter chips (edge-to-edge horizontal scroll with 16dp contentPadding)
            LazyRow(
                modifier = Modifier.fillMaxWidth()
                    .then(if (glass) Modifier.padding(horizontal = 12.dp) else Modifier)
                    .glassLens(20.dp),
                contentPadding = if (glass) PaddingValues(5.dp) else PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(SearchQuickFilter.entries, key = { it.name }) { filter ->
                    val selected = activeQuickFilter == filter && searchQuery.isBlank()
                    ExpressiveMorphChip(
                        label = filter.label,
                        selected = selected,
                        onClick = {
                            onSearchQueryChange("", false)
                            selectedCollectionId = null
                            selectedSourceApp = null
                            activeQuickFilter = if (selected) null else filter
                            selection.clear()
                        },
                        modifier = Modifier.testTag("search_quick_${filter.name.lowercase()}")
                    )
                }
                items(sourceAppGroups, key = { "app_${it.key}" }) { (appLabel, count) ->
                    val selected = selectedSourceApp == appLabel && searchQuery.isBlank()
                    ExpressiveMorphChip(
                        label = "$appLabel ($count)",
                        selected = selected,
                        leadingIconRes = R.drawable.ic_ui_apps,
                        onClick = {
                            onSearchQueryChange("", false)
                            activeQuickFilter = null
                            selectedCollectionId = null
                            selectedSourceApp = if (selected) null else appLabel
                            selection.clear()
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

        }
    }

    if (showMoveCollectionDialog) {
        AlertDialog(
            onDismissRequest = { showMoveCollectionDialog = false },
            title = { Text("Move ${selection.count} to collection") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            onAssignCollectionMultiple(selection.selectedIds.toList(), null)
                            selection.clear()
                            showMoveCollectionDialog = false
                        }
                    ) {
                        Text("None", modifier = Modifier.padding(14.dp), style = MaterialTheme.typography.bodyLarge)
                    }
                    uiState.collections.forEach { col ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                onAssignCollectionMultiple(selection.selectedIds.toList(), col.id)
                                selection.clear()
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

    if (showBatchTimerDialog) {
        AlertDialog(
            onDismissRequest = { showBatchTimerDialog = false },
            title = { Text("Auto-delete ${selection.count} screenshot(s)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BatchTimerOptions.forEach { (mins, label) ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (glass) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.fillMaxWidth().glassFinish(16.dp, interactive = true),
                            onClick = {
                                onSetTimerMultiple(selectedEntities, mins)
                                selection.clear()
                                showBatchTimerDialog = false
                            }
                        ) {
                            Text(
                                text = "In $label from now",
                                modifier = Modifier.padding(14.dp),
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBatchTimerDialog = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
}

@Composable
private fun ScreenshotSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    focusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    onToggleKeyboard: () -> Unit,
    onSubmitSearch: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = CircleShape,
        color = if (LocalLiquidGlassEnabled.current) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = if (LocalLiquidGlassEnabled.current) 0.dp else 3.dp,
        tonalElevation = if (LocalLiquidGlassEnabled.current) 0.dp else 3.dp,
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp).glassLens(27.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .clickable(onClick = onToggleKeyboard)
                    .testTag("search_bar_toggle_icon"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = stringResource(R.string.nav_search),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(19.dp)
                )
            }
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = stringResource(R.string.vault_search_hint),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSubmitSearch() }),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onFocusChanged { onFocusChanged(it.isFocused) }
                        .testTag("search_vault_input")
                )
            }
            AnimatedVisibility(
                visible = query.isNotEmpty(),
                enter = fadeIn() + scaleIn(initialScale = 0.8f),
                exit = fadeOut() + scaleOut(targetScale = 0.8f)
            ) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("search_clear_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Clear search",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CollectionCard(
    collection: CollectionEntity,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        border = if (selected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier
            .width(152.dp)
            .zenithBounceClickable(pressedScale = 0.95f, onClick = onClick)
            .testTag("search_collection_card_${collection.id}")
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ExpressiveIconBadge(
                iconRes = R.drawable.ic_ui_folder,
                containerColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer,
                contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer,
                size = 38.dp,
                iconSize = 19.dp
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = collection.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$count shot${if (count == 1) "" else "s"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun ZoomableScreenshotGrid(
    headerHeight: androidx.compose.ui.unit.Dp,
    items: List<ScreenshotEntity>,
    collections: List<CollectionEntity>,
    collectionCounts: Map<Long, Int>,
    showCollectionsHeader: Boolean,
    activeCollectionId: Long?,
    activeFilterLabel: String?,
    columnCount: Int,
    onCycleColumns: () -> Unit,
    pinchScale: Animatable<Float, *>,
    onStepColumns: (Int) -> Unit,
    gridState: LazyGridState,
    selection: SelectionManager,
    onSelectCollection: (Long) -> Unit,
    onClearFilters: () -> Unit,
    onOpenDetail: (ScreenshotEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val padStartPx = remember(density) { with(density) { 16.dp.toPx() } }
    val padTopPx by rememberUpdatedState(with(density) { (headerHeight + 2.dp).toPx() })
    val currentItems by rememberUpdatedState(items)
    val currentOnStepColumns by rememberUpdatedState(onStepColumns)
    var dragStartIndex by remember { mutableStateOf<Int?>(null) }
    var dragLastIndex by remember { mutableStateOf<Int?>(null) }

    fun findShotIndexAt(position: Offset): Int? {
        val lx = position.x - padStartPx
        val ly = position.y - padTopPx
        val visible = gridState.layoutInfo.visibleItemsInfo
        val hit = visible.firstOrNull { info ->
            val key = info.key
            key is Long &&
                lx >= info.offset.x &&
                lx <= info.offset.x + info.size.width &&
                ly >= info.offset.y &&
                ly <= info.offset.y + info.size.height
        } ?: return null
        val shotId = hit.key as? Long ?: return null
        return currentItems.indexOfFirst { it.id == shotId }.takeIf { it >= 0 }
    }

    Box(
        modifier = modifier
            // Pinch-to-zoom smoothly stepping between 2, 3, and 4 columns without restarting mid-gesture
            .pointerInput(Unit) {
                awaitEachGesture {
                    var cumulativeZoom = 1f
                    var didPinch = false
                    awaitFirstDown(requireUnconsumed = false)
                    try {
                        do {
                            val event = awaitPointerEvent()
                            val pointerCount = event.changes.count { it.pressed }
                            if (pointerCount >= 2) {
                                val zoom = event.calculateZoom()
                                if (zoom != 1f) {
                                    didPinch = true
                                    cumulativeZoom *= zoom
                                    scope.launch {
                                        pinchScale.snapTo(cumulativeZoom.coerceIn(0.86f, 1.16f))
                                    }
                                    if (cumulativeZoom >= 1.24f) {
                                        currentOnStepColumns(-1) // zoom in -> fewer, larger columns
                                        cumulativeZoom = 1f
                                    } else if (cumulativeZoom <= 0.78f) {
                                        currentOnStepColumns(1) // zoom out -> more, denser columns
                                        cumulativeZoom = 1f
                                    }
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        } while (event.changes.any { it.pressed })
                    } finally {
                        if (didPinch || pinchScale.value != 1f) {
                            scope.launch {
                                pinchScale.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 420f))
                            }
                        }
                    }
                }
            }
            // Native Photos/Files-style hold + slide multi-selection across grid items
            .pointerInput(Unit) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { startOffset ->
                        val itemsNow = currentItems
                        val hitIdx = findShotIndexAt(startOffset)
                        if (hitIdx != null && hitIdx in itemsNow.indices) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            selection.select(itemsNow[hitIdx].id)
                            dragStartIndex = hitIdx
                            dragLastIndex = hitIdx
                        }
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val itemsNow = currentItems
                        val startIdx = dragStartIndex ?: return@detectDragGesturesAfterLongPress
                        val hitIdx = findShotIndexAt(change.position)
                        if (hitIdx != null && hitIdx != dragLastIndex) {
                            val lo = minOf(startIdx, hitIdx).coerceAtLeast(0)
                            val hi = maxOf(startIdx, hitIdx).coerceAtMost(itemsNow.lastIndex)
                            for (i in lo..hi) {
                                selection.select(itemsNow[i].id)
                            }
                            dragLastIndex = hitIdx
                        }
                    },
                    onDragEnd = { dragStartIndex = null; dragLastIndex = null },
                    onDragCancel = { dragStartIndex = null; dragLastIndex = null }
                )
            }
            .graphicsLayer {
                val s = pinchScale.value
                scaleX = s
                scaleY = s
            }
    ) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(columnCount),
            modifier = Modifier
                .fillMaxSize()
                .testTag("search_zoomable_grid"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = headerHeight + 2.dp, bottom = 132.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Empty-query quick-browse CollectionCards
            if (showCollectionsHeader) {
                item(key = "collections_header", span = { GridItemSpan(maxLineSpan) }, contentType = "collections") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Collections",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(end = 8.dp)
                        ) {
                            items(collections, key = { it.id }) { col ->
                                CollectionCard(
                                    collection = col,
                                    count = collectionCounts[col.id] ?: 0,
                                    selected = activeCollectionId == col.id,
                                    onClick = { onSelectCollection(col.id) }
                                )
                            }
                        }
                    }
                }
            }

            // Section header with live column density pill
            item(key = "results_header", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = activeFilterLabel ?: "Screenshots",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    StatusPill(
                        label = "${columnCount} col",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        bgColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .zenithBounceClickable(pressedScale = 0.92f, onClick = onCycleColumns)
                            .testTag("search_grid_columns_btn")
                    )
                }
            }

            if (items.isEmpty()) {
                item(key = "search_empty", span = { GridItemSpan(maxLineSpan) }, contentType = "empty") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(24.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(34.dp)
                        )
                        Text("No matching screenshots", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = stringResource(R.string.vault_empty_search_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(onClick = onClearFilters) {
                            Text("Reset filters")
                        }
                    }
                }
            } else {
                items(items, key = { it.id }, contentType = { "search_grid_item" }) { shot ->
                    val isSelected = selection.isSelected(shot.id)
                    ScreenshotGridItem(
                        screenshot = shot,
                        isSelected = isSelected,
                        isSelectionMode = selection.isSelecting,
                        onClick = {
                            if (selection.isSelecting) {
                                selection.toggle(shot.id)
                            } else {
                                onOpenDetail(shot)
                            }
                        },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            selection.select(shot.id)
                        }
                    )
                }
            }
        }
    }
}

/**
 * PixelFlow-inspired grid card using Coil AsyncImage with crossfade, fixed aspect ratio,
 * spring selection scale animation, animated border width, and top-corner circular checkmark badge.
 */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun ScreenshotGridItem(
    screenshot: ScreenshotEntity,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val scale by animateFloatAsState(
        targetValue = if (isSelected) 0.91f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 460f),
        label = "grid_item_scale"
    )
    val borderWidth by animateDpAsState(
        targetValue = if (isSelected) 2.5.dp else 0.dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 480f),
        label = "grid_item_border"
    )
    val cardCorner = RoundedCornerShape(18.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.72f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(cardCorner)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .border(
                width = if (borderWidth > 0.dp) borderWidth else 1.dp,
                color = if (borderWidth > 0.dp) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f),
                shape = cardCorner
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .testTag("search_grid_item_${screenshot.id}")
    ) {
        ScreenshotThumbnail(
            uriString = screenshot.uriString,
            filePath = screenshot.filePath,
            contentDescription = screenshot.sourceAppLabel ?: screenshot.fileName,
            cornerRadius = 0.dp,
            fileSizeBytes = screenshot.fileSizeBytes,
            modifier = Modifier.fillMaxSize()
        )

        // Subtle bottom scrim + source app / OCR hint when present
        val footerLabel = screenshot.sourceAppLabel
            ?: screenshot.note?.takeIf { it.isNotBlank() }
        if (!footerLabel.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f))
                        )
                    )
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Text(
                    text = footerLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Top-corner circular checkmark badge during selection
        AnimatedVisibility(
            visible = isSelected || isSelectionMode,
            enter = fadeIn() + scaleIn(initialScale = 0.7f),
            exit = fadeOut() + scaleOut(targetScale = 0.7f),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(7.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(
                        if (isSelected) MaterialTheme.colorScheme.primary
                        else Color.Black.copy(alpha = 0.38f)
                    )
                    .border(1.5.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
    }
}
