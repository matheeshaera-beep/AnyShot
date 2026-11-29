package com.anyshot.app.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.anyshot.app.ScreenshotApplication
import com.anyshot.app.data.AppRuleEntity
import com.anyshot.app.data.AppSettings
import com.anyshot.app.data.AppThemeMode
import com.anyshot.app.data.BackupSyncManager
import com.anyshot.app.data.CollectionEntity
import com.anyshot.app.data.DEFAULT_HUD_PRIMARY_ORDER
import com.anyshot.app.data.DeletionOutcome
import com.anyshot.app.data.DeletionStrategy
import com.anyshot.app.data.HudPosition
import com.anyshot.app.data.HudPrimaryAction
import com.anyshot.app.data.MonitorEngineMode
import com.anyshot.app.data.PendingMediaOperation
import com.anyshot.app.data.PerceptualHash
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.service.OcrAndBarcodeEngine
import com.anyshot.app.service.ScreenshotActions
import com.anyshot.app.service.ScreenshotMonitorService
import com.anyshot.app.service.ScreenshotPopupSuppressorService
import com.anyshot.app.service.ZeroBatteryEngine
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class VaultStats(
    val totalBytesSaved: Long = 0L,
    val totalDeletedCount: Int = 0,
    val totalKeptCount: Int = 0,
    val activeTimerCount: Int = 0,
    val trashedCount: Int = 0
)

@Immutable
data class DashboardUiState(
    val isServiceRunning: Boolean = false,
    val isZeroBatteryArmed: Boolean = false,
    val isSuppressorEnabled: Boolean = false,
    val hasSilentStorageAccess: Boolean = false,
    val settings: AppSettings = AppSettings(),
    val publicScreenshots: List<ScreenshotEntity> = emptyList(),
    val privateScreenshots: List<ScreenshotEntity> = emptyList(),
    val trashedScreenshots: List<ScreenshotEntity> = emptyList(),
    val collections: List<CollectionEntity> = emptyList(),
    val appRules: List<AppRuleEntity> = emptyList(),
    val duplicateClusters: List<List<Long>> = emptyList(),
    val stats: VaultStats = VaultStats()
) {
    val isMonitoringActive: Boolean
        get() = when (settings.engineMode) {
            MonitorEngineMode.ZERO_BATTERY -> isZeroBatteryArmed
            MonitorEngineMode.TURBO_INSTANT -> isServiceRunning
        }

    val duplicateCount: Int
        get() = duplicateClusters.sumOf { (it.size - 1).coerceAtLeast(0) }
}

class DashboardViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as ScreenshotApplication
    private val repository = app.repository
    private val userPreferences = app.userPreferences

    private val _suppressorEnabled = MutableStateFlow(false)
    private val _hasSilentStorage = MutableStateFlow(false)

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchResults = MutableStateFlow<List<ScreenshotEntity>?>(null)
    val searchResults: StateFlow<List<ScreenshotEntity>?> = _searchResults.asStateFlow()

    private val _pendingMediaConfirmation = MutableStateFlow<DeletionOutcome.RequiresUserConfirmation?>(null)
    val pendingMediaConfirmation: StateFlow<DeletionOutcome.RequiresUserConfirmation?> =
        _pendingMediaConfirmation.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private var searchJob: Job? = null

    private val statsFlow = combine(
        repository.totalBytesSaved,
        repository.totalDeletedCount,
        repository.totalKeptCount,
        repository.activeTimerCount,
        repository.trashedCount
    ) { bytes, deleted, kept, timers, trashed ->
        VaultStats(
            totalBytesSaved = bytes,
            totalDeletedCount = deleted,
            totalKeptCount = kept,
            activeTimerCount = timers,
            trashedCount = trashed
        )
    }

    private val listsFlow = combine(
        repository.publicScreenshots,
        repository.privateVaultScreenshots,
        repository.trashedScreenshots,
        repository.collections,
        repository.appRules
    ) { publicShots, privateShots, trashed, cols, rules ->
        ListsBundle(publicShots, privateShots, trashed, cols, rules)
    }

    private data class ListsBundle(
        val publicShots: List<ScreenshotEntity>,
        val privateShots: List<ScreenshotEntity>,
        val trashed: List<ScreenshotEntity>,
        val collections: List<CollectionEntity>,
        val rules: List<AppRuleEntity>
    )

    private val engineFlow = combine(
        ScreenshotMonitorService.serviceRunningFlow,
        ZeroBatteryEngine.isZeroBatteryArmed,
        _suppressorEnabled,
        _hasSilentStorage,
        userPreferences.settings
    ) { turboRunning, zbArmed, suppressor, silentStorage, settings ->
        EngineBundle(turboRunning, zbArmed, suppressor, silentStorage, settings)
    }

    private data class EngineBundle(
        val turboRunning: Boolean,
        val zbArmed: Boolean,
        val suppressor: Boolean,
        val silentStorage: Boolean,
        val settings: AppSettings
    )

    val settings: StateFlow<AppSettings> = userPreferences.settings

    private val duplicateClustersFlow = combine(
        repository.publicScreenshots,
        userPreferences.settings.map { it.duplicateBurstDetection }.distinctUntilChanged()
    ) { publicShots, detectDuplicates ->
        if (!detectDuplicates) {
            emptyList()
        } else {
            val hashed = publicShots
                .filter { it.status != "TRASHED" && it.dHash != null }
                .map { it.id to it.dHash!! }
            PerceptualHash.findDuplicateClusters(hashed)
        }
    }.flowOn(Dispatchers.Default)

    val uiState: StateFlow<DashboardUiState> = combine(
        engineFlow,
        listsFlow,
        statsFlow,
        duplicateClustersFlow
    ) { engine, lists, stats, dupClusters ->
        DashboardUiState(
            isServiceRunning = engine.turboRunning,
            isZeroBatteryArmed = engine.zbArmed,
            isSuppressorEnabled = engine.suppressor,
            hasSilentStorageAccess = engine.silentStorage,
            settings = engine.settings,
            publicScreenshots = lists.publicShots,
            privateScreenshots = lists.privateShots,
            trashedScreenshots = lists.trashed,
            collections = lists.collections,
            appRules = lists.rules,
            duplicateClusters = dupClusters,
            stats = stats
        )
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = DashboardUiState(settings = userPreferences.settings.value)
    )

    init {
        refreshSystemState()
    }

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    private fun postStatus(message: String) {
        _statusBanner.value = message
    }

    fun refreshSystemState() {
        val ctx = getApplication<Application>()
        ZeroBatteryEngine.refreshArmedState(ctx)
        _suppressorEnabled.value = ScreenshotPopupSuppressorService.isEnabledInSettings(ctx)
        _hasSilentStorage.value = DeletionStrategy.hasSilentStorageAccess(ctx)
    }

    fun updateSearchQuery(query: String, includePrivate: Boolean = false) {
        _searchQuery.value = query
        searchJob?.cancel()
        if (query.isBlank()) {
            _searchResults.value = null
            return
        }
        searchJob = viewModelScope.launch {
            delay(120L)
            _searchResults.value = repository.searchScreenshots(query, includePrivate)
        }
    }

    // --- Engine & Settings ---

    fun setMonitoringArmed(armed: Boolean) {
        val ctx = getApplication<Application>()
        userPreferences.setMonitorArmed(armed)
        val mode = userPreferences.settings.value.engineMode
        if (armed) {
            if (mode == MonitorEngineMode.ZERO_BATTERY) {
                stopTurboService()
                ZeroBatteryEngine.armZeroBatteryWatcher(ctx)
            } else {
                ZeroBatteryEngine.disarmZeroBatteryWatcher(ctx)
                startTurboService()
            }
        } else {
            ZeroBatteryEngine.disarmZeroBatteryWatcher(ctx)
            stopTurboService()
        }
        refreshSystemState()
    }

    fun setEngineMode(mode: MonitorEngineMode) {
        val ctx = getApplication<Application>()
        userPreferences.setEngineMode(mode)
        if (userPreferences.settings.value.monitorArmed) {
            if (mode == MonitorEngineMode.ZERO_BATTERY) {
                stopTurboService()
                ZeroBatteryEngine.armZeroBatteryWatcher(ctx)
            } else {
                ZeroBatteryEngine.disarmZeroBatteryWatcher(ctx)
                startTurboService()
            }
        }
        refreshSystemState()
    }

    fun setHudPosition(pos: HudPosition) = userPreferences.setHudPosition(pos)
    fun setSuppressSystemPopup(enabled: Boolean) = userPreferences.setSuppressSystemPopup(enabled)
    fun setDefaultTimerMinutes(minutes: Long) = userPreferences.setDefaultAutoDeleteMinutes(minutes)
    fun setOverlayEnabled(enabled: Boolean) = userPreferences.setOverlayEnabled(enabled)
    fun setHapticsEnabled(enabled: Boolean) = userPreferences.setHapticsEnabled(enabled)
    fun setThemeMode(mode: AppThemeMode) = userPreferences.setThemeMode(mode)
    fun setMaxRefreshRateEnabled(enabled: Boolean) = userPreferences.setMaxRefreshRateEnabled(enabled)
    fun setHudTimeoutSeconds(seconds: Int) = userPreferences.setHudTimeoutSeconds(seconds)
    fun setTrashRetentionDays(days: Int) = userPreferences.setTrashRetentionDays(days)
    fun setCopyAndBurnEnabled(enabled: Boolean) = userPreferences.setCopyAndBurnEnabled(enabled)
    fun setShareAndBurnDefault(enabled: Boolean) = userPreferences.setShareAndBurnDefault(enabled)
    fun setStripExifOnShare(enabled: Boolean) = userPreferences.setStripExifOnShare(enabled)
    fun setAutoDetectPiiBeforeShare(enabled: Boolean) = userPreferences.setAutoDetectPiiBeforeShare(enabled)
    fun setDuplicateBurstDetection(enabled: Boolean) = userPreferences.setDuplicateBurstDetection(enabled)
    fun setBiometricVaultEnabled(enabled: Boolean) = userPreferences.setBiometricVaultEnabled(enabled)

    fun moveHudAction(action: HudPrimaryAction, delta: Int) {
        val current = userPreferences.settings.value.hudPrimaryOrder.toMutableList()
        val idx = current.indexOf(action)
        if (idx < 0) return
        val next = (idx + delta).coerceIn(0, current.lastIndex)
        if (next == idx) return
        current.removeAt(idx)
        current.add(next, action)
        userPreferences.setHudPrimaryOrder(current)
    }

    fun resetHudActionOrder() = userPreferences.setHudPrimaryOrder(DEFAULT_HUD_PRIMARY_ORDER)

    fun previewFloatingHud() {
        val ctx = getApplication<Application>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(ctx)) {
            postStatus("Grant 'Display over other apps' permission to preview the HUD.")
            return
        }
        val intent = Intent(ctx, ScreenshotMonitorService::class.java).apply {
            action = ScreenshotMonitorService.ACTION_PREVIEW_OVERLAY
        }
        runCatching { ctx.startService(intent) }
    }

    fun pinScreenshotToScreen(screenshotId: Long) {
        val ctx = getApplication<Application>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(ctx)) {
            postStatus("Grant 'Display over other apps' permission to pin screenshots.")
            return
        }
        val intent = Intent(ctx, ScreenshotMonitorService::class.java).apply {
            action = ScreenshotMonitorService.ACTION_PIN_SCREENSHOT
            putExtra(ScreenshotMonitorService.EXTRA_SCREENSHOT_ID, screenshotId)
        }
        runCatching { ctx.startService(intent) }
    }

    private fun startTurboService() {
        val ctx = getApplication<Application>()
        val intent = Intent(ctx, ScreenshotMonitorService::class.java).apply {
            action = ScreenshotMonitorService.ACTION_START
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ctx.startForegroundService(intent)
        } else {
            ctx.startService(intent)
        }
    }

    private fun stopTurboService() {
        val ctx = getApplication<Application>()
        val intent = Intent(ctx, ScreenshotMonitorService::class.java).apply {
            action = ScreenshotMonitorService.ACTION_STOP
        }
        runCatching { ctx.startService(intent) }
    }

    // --- Vault Actions ---

    fun keepScreenshot(item: ScreenshotEntity) {
        viewModelScope.launch {
            ZeroBatteryEngine.cancelDeletionAlarm(getApplication(), item.id)
            repository.updateStatus(item.id, "KEPT", -1L)
            if (item.ocrText.isNullOrBlank()) {
                launch(Dispatchers.IO) {
                    val scan = OcrAndBarcodeEngine.scanScreenshot(getApplication(), item)
                    if (scan.fullText.isNotBlank()) {
                        repository.updateOcrText(item.id, scan.fullText)
                    }
                }
            }
        }
    }

    fun keepMultiple(items: List<ScreenshotEntity>) {
        viewModelScope.launch {
            items.forEach { item ->
                ZeroBatteryEngine.cancelDeletionAlarm(getApplication(), item.id)
                repository.updateStatus(item.id, "KEPT", -1L)
            }
            postStatus("Kept ${items.size} screenshot(s)")
        }
    }

    fun keepAllPending() {
        viewModelScope.launch {
            val pending = repository.getScheduledDeletionsList()
            pending.filter { it.status == "PENDING" }.forEach {
                ZeroBatteryEngine.cancelDeletionAlarm(getApplication(), it.id)
            }
            repository.keepAllPending()
            postStatus("All pending shots marked Kept")
        }
    }

    fun scheduleDelete(item: ScreenshotEntity, minutes: Long) {
        viewModelScope.launch {
            val triggerAt = System.currentTimeMillis() + (minutes * 60_000L)
            repository.updateStatus(item.id, "PENDING", triggerAt)
            ZeroBatteryEngine.scheduleDeletionAlarm(getApplication(), item.id, triggerAt)
        }
    }

    fun trashScreenshot(item: ScreenshotEntity) {
        viewModelScope.launch {
            val retention = userPreferences.settings.value.trashRetentionDays
            ZeroBatteryEngine.cancelDeletionAlarm(getApplication(), item.id)
            val outcome = repository.moveToTrash(getApplication(), item, retention)
            handleDeletionOutcome(outcome, retention)
        }
    }

    fun trashMultiple(items: List<ScreenshotEntity>) {
        viewModelScope.launch {
            val retention = userPreferences.settings.value.trashRetentionDays
            if (retention <= 0) {
                items.forEach { ZeroBatteryEngine.cancelDeletionAlarm(getApplication(), it.id) }
                val outcome = repository.deleteScreenshotsPermanently(getApplication(), items)
                handleDeletionOutcome(outcome, 0)
            } else {
                var needsConfirm: DeletionOutcome.RequiresUserConfirmation? = null
                for (shot in items) {
                    ZeroBatteryEngine.cancelDeletionAlarm(getApplication(), shot.id)
                    val res = repository.moveToTrash(getApplication(), shot, retention)
                    if (res is DeletionOutcome.RequiresUserConfirmation) {
                        needsConfirm = res
                        break
                    } else if (res is DeletionOutcome.Completed) {
                        val purgeAt = System.currentTimeMillis() + retention.toLong() * 86_400_000L
                        ZeroBatteryEngine.scheduleDeletionAlarm(getApplication(), shot.id, purgeAt)
                    }
                }
                if (needsConfirm != null) {
                    _pendingMediaConfirmation.value = needsConfirm
                } else {
                    postStatus("Moved ${items.size} screenshot(s) to Trash")
                }
            }
        }
    }

    fun restoreFromTrash(item: ScreenshotEntity) {
        viewModelScope.launch {
            ZeroBatteryEngine.cancelDeletionAlarm(getApplication(), item.id)
            val outcome = repository.restoreFromTrash(getApplication(), item, targetStatus = "KEPT", deletionTime = -1L)
            handleDeletionOutcome(outcome, userPreferences.settings.value.trashRetentionDays)
        }
    }

    fun deletePermanently(items: List<ScreenshotEntity>) {
        viewModelScope.launch {
            items.forEach {
                ZeroBatteryEngine.cancelDeletionAlarm(getApplication(), it.id)
                ZeroBatteryEngine.cancelReminderAlarm(getApplication(), it.id)
            }
            val outcome = repository.deleteScreenshotsPermanently(getApplication(), items)
            handleDeletionOutcome(outcome, 0)
        }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            val trashed = repository.getTrashedScreenshotsList()
            if (trashed.isEmpty()) return@launch
            deletePermanently(trashed)
        }
    }

    private fun handleDeletionOutcome(outcome: DeletionOutcome, retentionDays: Int) {
        when (outcome) {
            is DeletionOutcome.Completed -> {
                if (retentionDays > 0) {
                    val purgeAt = System.currentTimeMillis() + retentionDays.toLong() * 86_400_000L
                    outcome.affectedIds.forEach { id ->
                        ZeroBatteryEngine.scheduleDeletionAlarm(getApplication(), id, purgeAt)
                    }
                }
            }
            is DeletionOutcome.RequiresUserConfirmation -> {
                _pendingMediaConfirmation.value = outcome
            }
            is DeletionOutcome.Failed -> postStatus(outcome.message)
        }
    }

    fun onMediaConfirmationResult(approved: Boolean) {
        val req = _pendingMediaConfirmation.value ?: return
        _pendingMediaConfirmation.value = null
        if (!approved) return

        viewModelScope.launch {
            val retention = userPreferences.settings.value.trashRetentionDays
            when (req.operation) {
                PendingMediaOperation.TRASH -> {
                    repository.markTrashedAfterConfirmation(req.screenshotIds, retention)
                    postStatus("Moved to Trash")
                }
                PendingMediaOperation.RESTORE -> {
                    repository.markRestoredAfterConfirmation(req.screenshotIds)
                    postStatus("Restored from Trash")
                }
                PendingMediaOperation.DELETE_PERMANENT -> {
                    req.screenshotIds.forEach { repository.markDeleted(it) }
                    postStatus("Deleted permanently")
                }
            }
        }
    }

    // --- OCR, Notes, Collections, Reminders, Private Vault, Duplicates ---

    fun scanOcrForScreenshot(item: ScreenshotEntity, onDone: (String) -> Unit = {}) {
        viewModelScope.launch {
            val result = OcrAndBarcodeEngine.scanScreenshot(getApplication(), item)
            if (result.fullText.isNotBlank()) {
                repository.updateOcrText(item.id, result.fullText)
                onDone(result.fullText)
            } else {
                postStatus(result.errorMessage ?: "No text or QR detected")
            }
        }
    }

    fun updateNote(screenshotId: Long, note: String) {
        viewModelScope.launch {
            repository.updateNote(screenshotId, note.trim().ifBlank { null })
        }
    }

    fun assignCollection(screenshotIds: List<Long>, collectionId: Long?) {
        viewModelScope.launch {
            screenshotIds.forEach { repository.updateCollection(it, collectionId) }
        }
    }

    fun createCollection(name: String, iconName: String = "folder", colorToken: String = "primary", assignToId: Long? = null) {
        val clean = name.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            val id = repository.insertCollection(CollectionEntity(name = clean, iconName = iconName, colorToken = colorToken))
            if (assignToId != null && assignToId > 0L) {
                repository.updateCollection(assignToId, id)
                repository.updateStatus(assignToId, "KEPT", -1L)
            }
            postStatus("Created collection '$clean'")
        }
    }

    fun deleteCollection(id: Long) {
        viewModelScope.launch { repository.deleteCollection(id) }
    }

    fun setReminder(screenshotId: Long, triggerAtMillis: Long?, label: String = "") {
        viewModelScope.launch {
            repository.updateReminder(screenshotId, triggerAtMillis)
            if (triggerAtMillis != null && triggerAtMillis > System.currentTimeMillis()) {
                ZeroBatteryEngine.scheduleReminderAlarm(getApplication(), screenshotId, triggerAtMillis)
                postStatus(if (label.isNotBlank()) "Reminder set: $label" else "Reminder scheduled")
            } else {
                ZeroBatteryEngine.cancelReminderAlarm(getApplication(), screenshotId)
                postStatus("Reminder cleared")
            }
        }
    }

    fun togglePrivateVault(item: ScreenshotEntity) {
        viewModelScope.launch {
            val ok = if (item.isPrivateVault) {
                repository.removeFromPrivateVault(getApplication(), item)
            } else {
                ZeroBatteryEngine.cancelDeletionAlarm(getApplication(), item.id)
                repository.moveToPrivateVault(getApplication(), item)
            }
            postStatus(
                when {
                    !ok -> "Could not move screenshot file"
                    item.isPrivateVault -> "Restored from Private Vault"
                    else -> "Moved to Private Vault (.nomedia)"
                }
            )
        }
    }

    fun cleanDuplicateBursts() {
        viewModelScope.launch {
            val state = uiState.value
            val byId = state.publicScreenshots.associateBy { it.id }
            val toTrash = mutableListOf<ScreenshotEntity>()
            state.duplicateClusters.forEach { cluster ->
                val sorted = cluster.mapNotNull { byId[it] }.sortedByDescending { it.capturedTime }
                toTrash.addAll(sorted.drop(1))
            }
            if (toTrash.isNotEmpty()) {
                trashMultiple(toTrash)
            }
        }
    }

    fun exportMergedPdfAndShare(items: List<ScreenshotEntity>) {
        viewModelScope.launch {
            postStatus("Generating merged PDF…")
            val uri = BackupSyncManager.exportMergedPdf(getApplication(), items)
            if (uri != null) {
                ScreenshotActions.shareUri(getApplication(), uri, "application/pdf", "Share Merged PDF")
                postStatus("Exported ${items.size}-page PDF")
            } else {
                postStatus("Failed to export PDF")
            }
        }
    }

    fun shareScreenshots(items: List<ScreenshotEntity>, burnAfterShare: Boolean = false) {
        val stripExif = userPreferences.settings.value.stripExifOnShare
        if (items.size == 1) {
            val shot = items.first()
            ScreenshotActions.shareScreenshot(getApplication(), shot, stripExif)
            if (burnAfterShare) {
                viewModelScope.launch {
                    val burnAt = System.currentTimeMillis() + ScreenshotMonitorService.BURN_AFTER_SHARE_DELAY_MS
                    repository.updateStatus(shot.id, "PENDING", burnAt)
                    ZeroBatteryEngine.scheduleDeletionAlarm(getApplication(), shot.id, burnAt)
                    postStatus("Share & Burn scheduled (25s)")
                }
            }
        } else if (items.size > 1) {
            ScreenshotActions.shareMultipleScreenshots(getApplication(), items, stripExif)
        }
    }

    // --- Per-App Rules ---

    fun saveAppRule(rule: AppRuleEntity) {
        viewModelScope.launch {
            repository.upsertAppRule(rule)
            postStatus("Saved rule for ${rule.appLabel}")
        }
    }

    fun removeAppRule(packageName: String) {
        viewModelScope.launch {
            repository.deleteAppRule(packageName)
            postStatus("Removed app rule")
        }
    }

    // --- Offline ZIP Backup / Restore & SAF Folder Sync ---

    fun exportZipBackup(destUri: Uri) {
        viewModelScope.launch {
            postStatus("Creating offline ZIP backup…")
            val kept = withContext(Dispatchers.IO) { repository.getKeptScreenshotsList() }
            val cols = withContext(Dispatchers.IO) { repository.getAllCollectionsList() }
            val rules = withContext(Dispatchers.IO) { repository.getAllAppRulesList() }
            val result = BackupSyncManager.exportLocalZipBackup(getApplication(), destUri, kept, cols, rules)
            postStatus(result.message)
        }
    }

    fun restoreZipBackup(sourceUri: Uri) {
        viewModelScope.launch {
            postStatus("Restoring offline ZIP backup…")
            val result = BackupSyncManager.restoreLocalZipBackup(getApplication(), sourceUri, repository)
            postStatus(result.message)
        }
    }

    fun setSafSyncFolder(treeUri: Uri) {
        val ctx = getApplication<Application>()
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            ctx.contentResolver.takePersistableUriPermission(treeUri, flags)
        }
        userPreferences.setSafSyncTreeUri(treeUri.toString())
        syncToSafFolderNow()
    }

    fun syncToSafFolderNow() {
        val uriStr = userPreferences.settings.value.safSyncTreeUri
        if (uriStr.isBlank()) {
            postStatus("Select a local sync folder first")
            return
        }
        viewModelScope.launch {
            postStatus("Syncing kept shots to folder…")
            val kept = withContext(Dispatchers.IO) { repository.getKeptScreenshotsList() }
            val result = BackupSyncManager.syncKeptToSafFolder(getApplication(), uriStr, kept)
            postStatus(result.message)
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            val scheduled = repository.getScheduledDeletionsList()
            scheduled.forEach { ZeroBatteryEngine.cancelDeletionAlarm(getApplication(), it.id) }
            val reminders = repository.getPendingRemindersList()
            reminders.forEach { ZeroBatteryEngine.cancelReminderAlarm(getApplication(), it.id) }
            repository.clearHistory()
            postStatus("Cleared vault history")
        }
    }
}
