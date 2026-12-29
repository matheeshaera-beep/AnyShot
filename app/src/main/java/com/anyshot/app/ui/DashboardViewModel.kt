package com.anyshot.app.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.anyshot.app.ScreenshotApplication
import com.anyshot.app.data.AppRuleEntity
import com.anyshot.app.data.AppSettings
import com.anyshot.app.data.AppThemeMode
import com.anyshot.app.data.BackupSyncManager
import com.anyshot.app.data.CollectionEntity
import com.anyshot.app.data.DeletionOutcome
import com.anyshot.app.data.HudBackdropStyle
import com.anyshot.app.data.HudPosition
import com.anyshot.app.data.PendingMediaOperation
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.service.OcrAndBarcodeEngine
import com.anyshot.app.service.ScreenshotActions
import com.anyshot.app.service.ScreenshotMonitorService
import com.anyshot.app.service.ScreenshotPopupSuppressorService
import com.anyshot.app.service.ZeroBatteryEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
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
data class SnackbarMessage(
    val text: String,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null
)

@Immutable
data class DashboardUiState(
    val isZeroBatteryArmed: Boolean = false,
    val isSuppressorEnabled: Boolean = false,
    val settings: AppSettings = AppSettings(),
    val publicScreenshots: List<ScreenshotEntity> = emptyList(),
    val privateScreenshots: List<ScreenshotEntity> = emptyList(),
    val trashedScreenshots: List<ScreenshotEntity> = emptyList(),
    val expiredPendingScreenshots: List<ScreenshotEntity> = emptyList(),
    val collections: List<CollectionEntity> = emptyList(),
    val appRules: List<AppRuleEntity> = emptyList(),
    val stats: VaultStats = VaultStats()
) {
    val isMonitoringActive: Boolean
        get() = isZeroBatteryArmed && settings.monitorArmed
}

class DashboardViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle
) : AndroidViewModel(application) {

    private val app = application as ScreenshotApplication
    private val repository = app.repository
    private val userPreferences = app.userPreferences

    private val _suppressorEnabled = MutableStateFlow(false)
    private val _expiryClockTick = MutableStateFlow(System.currentTimeMillis())

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private var searchIncludePrivate = false
    private val _searchResults = MutableStateFlow<List<ScreenshotEntity>?>(null)
    val searchResults: StateFlow<List<ScreenshotEntity>?> = _searchResults.asStateFlow()

    private val _pendingMediaConfirmation = MutableStateFlow<DeletionOutcome.RequiresUserConfirmation?>(null)
    val pendingMediaConfirmation: StateFlow<DeletionOutcome.RequiresUserConfirmation?> =
        _pendingMediaConfirmation.asStateFlow()

    private val _statusBanner = MutableStateFlow<SnackbarMessage?>(null)
    val statusBanner: StateFlow<SnackbarMessage?> = _statusBanner.asStateFlow()

    private var searchJob: Job? = null
    private var expirySweepJob: Job? = null
    private var backupRestoreJob: Job? = null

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
        ZeroBatteryEngine.isZeroBatteryArmed,
        _suppressorEnabled,
        userPreferences.settings,
        _expiryClockTick
    ) { zbArmed, suppressor, settings, tick ->
        EngineBundle(zbArmed, suppressor, settings, tick)
    }

    private data class EngineBundle(
        val zbArmed: Boolean,
        val suppressor: Boolean,
        val settings: AppSettings,
        val expiryTick: Long
    )

    val settings: StateFlow<AppSettings> = userPreferences.settings

    // The first composition decides whether to show onboarding before the flows emit.
    init {
        refreshSystemState()
        // Keep active Search results synchronized whenever screenshots/collections change
        viewModelScope.launch {
            listsFlow.collect {
                val activeQuery = _searchQuery.value
                if (activeQuery.isNotBlank()) {
                    _searchResults.value = repository.searchScreenshots(activeQuery, searchIncludePrivate)
                }
            }
        }
    }

    val uiState: StateFlow<DashboardUiState> = combine(
        engineFlow,
        listsFlow,
        statsFlow
    ) { engine, lists, stats ->
        val now = maxOf(System.currentTimeMillis(), engine.expiryTick)
        val expiredPending = lists.publicShots.filter { shot ->
            shot.status == "PENDING" && shot.deletionTime in 1L..now
        }
        DashboardUiState(
            isZeroBatteryArmed = engine.zbArmed,
            isSuppressorEnabled = engine.suppressor,
            settings = engine.settings,
            publicScreenshots = lists.publicShots,
            privateScreenshots = lists.privateShots,
            trashedScreenshots = lists.trashed,
            expiredPendingScreenshots = expiredPending,
            collections = lists.collections,
            appRules = lists.rules,
            stats = stats
        )
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = DashboardUiState(
            settings = userPreferences.settings.value,
            isSuppressorEnabled = _suppressorEnabled.value
        )
    )

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    private fun postStatus(
        message: String,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null
    ) {
        _statusBanner.value = SnackbarMessage(message, actionLabel, onAction)
    }

    fun refreshSystemState() {
        val ctx = getApplication<Application>()
        ZeroBatteryEngine.refreshArmedState(ctx)
        _suppressorEnabled.value = ScreenshotPopupSuppressorService.isEnabledInSettings(ctx)
        _expiryClockTick.value = System.currentTimeMillis()
    }

    fun onTimerExpired() {
        if (expirySweepJob?.isActive == true) return
        expirySweepJob = viewModelScope.launch(Dispatchers.IO) {
            ZeroBatteryEngine.rescheduleAllPendingAlarms(getApplication(), repository)
            _expiryClockTick.value = System.currentTimeMillis()
        }
    }

    fun updateSearchQuery(query: String, includePrivate: Boolean = false) {
        _searchQuery.value = query
        searchIncludePrivate = includePrivate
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

    // --- Capture & Settings ---

    fun setMonitoringArmed(armed: Boolean) {
        val ctx = getApplication<Application>()
        userPreferences.setMonitorArmed(armed)
        if (armed) {
            ZeroBatteryEngine.armZeroBatteryWatcher(ctx)
        } else {
            ZeroBatteryEngine.disarmZeroBatteryWatcher(ctx)
        }
        refreshSystemState()
    }

    fun setHudPosition(pos: HudPosition) = userPreferences.setHudPosition(pos)
    fun setHudScale(scale: Float) = userPreferences.setHudScale(scale)
    fun setHudCustomPosition(normX: Float, normY: Float) = userPreferences.setHudCustomPosition(normX, normY)
    fun resetHudCustomPosition() = userPreferences.resetHudCustomPosition()
    fun saveHudPlacement(pos: HudPosition, scale: Float, normX: Float?, normY: Float?) =
        userPreferences.saveHudPlacement(pos, scale, normX, normY)
    fun setHudPositionLocked(locked: Boolean) = userPreferences.setHudPositionLocked(locked)
    fun setSuppressSystemPopup(enabled: Boolean) = userPreferences.setSuppressSystemPopup(enabled)
    fun setDefaultTimerMinutes(minutes: Long) = userPreferences.setDefaultAutoDeleteMinutes(minutes)
    fun setOverlayEnabled(enabled: Boolean) = userPreferences.setOverlayEnabled(enabled)
    fun setThemeMode(mode: AppThemeMode) = userPreferences.setThemeMode(mode)
    fun setHudTimeoutSeconds(seconds: Int) = userPreferences.setHudTimeoutSeconds(seconds)
    fun setHudTimeoutMillis(millis: Long) = userPreferences.setHudTimeoutMillis(millis)
    fun setUseRootAccess(enabled: Boolean) {
        userPreferences.setUseRootAccess(enabled)
        if (enabled) refreshSystemState()
    }

    fun setUseShizukuAccess(enabled: Boolean) {
        userPreferences.setUseShizukuAccess(enabled)
        if (enabled) refreshSystemState()
    }
    fun setLiquidGlassEnabled(enabled: Boolean) = userPreferences.setLiquidGlassEnabled(enabled)
    fun setHudBackdropStyle(style: HudBackdropStyle) = userPreferences.setHudBackdropStyle(style)
    fun setHudBlurStrength(strength: Float) = userPreferences.setHudBlurStrength(strength)
    fun setTrashRetentionDays(days: Int) = userPreferences.setTrashRetentionDays(days)
    fun setBurnAfterUseEnabled(enabled: Boolean) = userPreferences.setBurnAfterUseEnabled(enabled)
    fun setStripExifOnShare(enabled: Boolean) = userPreferences.setStripExifOnShare(enabled)
    fun setAutoDetectPiiBeforeShare(enabled: Boolean) = userPreferences.setAutoDetectPiiBeforeShare(enabled)
    fun setBiometricVaultEnabled(enabled: Boolean) = userPreferences.setBiometricVaultEnabled(enabled)
    fun setOnboardingCompleted(completed: Boolean) = userPreferences.setOnboardingCompleted(completed)

    fun previewFloatingHud() {
        val ctx = getApplication<Application>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(ctx)) {
            postStatus("Enable the floating bar permission first")
            return
        }
        com.anyshot.app.service.HudOverlayController.showPreview(ctx)
    }

    fun pinScreenshotToScreen(screenshotId: Long) {
        val ctx = getApplication<Application>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(ctx)) {
            postStatus("Enable the floating bar permission to pin screenshots")
            return
        }
        com.anyshot.app.service.HudOverlayController.pinScreenshot(ctx, screenshotId)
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

    /**
     * Always computes the new expiry timestamp from System.currentTimeMillis() + selectedDuration
     * (never capturedTime + selectedDuration) so older screenshots are not deleted immediately.
     */
    fun scheduleDelete(item: ScreenshotEntity, durationMinutes: Long) {
        if (durationMinutes <= 0L) {
            keepScreenshot(item)
            return
        }
        viewModelScope.launch {
            val expiryAt = computeExpiryTimestamp(durationMinutes)
            repository.updateStatus(item.id, "PENDING", expiryAt)
            ZeroBatteryEngine.scheduleDeletionAlarm(getApplication(), item.id, expiryAt)
            postStatus("Timer set for ${com.anyshot.app.ui.components.formatTimerPresetLabel(durationMinutes)} from now")
        }
    }

    fun scheduleDeleteMultiple(items: List<ScreenshotEntity>, durationMinutes: Long) {
        if (items.isEmpty() || durationMinutes <= 0L) return
        viewModelScope.launch {
            val expiryAt = computeExpiryTimestamp(durationMinutes)
            items.forEach { item ->
                repository.updateStatus(item.id, "PENDING", expiryAt)
                ZeroBatteryEngine.scheduleDeletionAlarm(getApplication(), item.id, expiryAt)
            }
            postStatus("Set ${com.anyshot.app.ui.components.formatTimerPresetLabel(durationMinutes)} timer on ${items.size} screenshot(s)")
        }
    }

    fun cleanExpiredScreenshots() {
        val expired = uiState.value.expiredPendingScreenshots
        if (expired.isEmpty()) return
        deletePermanently(expired)
    }

    companion object {
        private const val KEY_PENDING_MEDIA_IDS = "pending_media_ids"
        private const val KEY_PENDING_MEDIA_OP = "pending_media_op"
        fun computeExpiryTimestamp(
            durationMinutes: Long,
            nowMillis: Long = System.currentTimeMillis()
        ): Long {
            require(durationMinutes > 0L) { "Duration must be positive" }
            return nowMillis + (durationMinutes * 60_000L)
        }
    }

    fun trashScreenshot(item: ScreenshotEntity) {
        if (item.status == "TRASHED") {
            deletePermanently(listOf(item))
            return
        }
        viewModelScope.launch {
            val retention = userPreferences.settings.value.trashRetentionDays
            ZeroBatteryEngine.cancelDeletionAlarm(getApplication(), item.id)
            val outcome = repository.moveToTrash(getApplication(), item, retention)
            handleDeletionOutcome(
                outcome = outcome,
                retentionDays = retention,
                undoItems = if (retention > 0) listOf(item) else emptyList()
            )
        }
    }

    fun trashMultiple(items: List<ScreenshotEntity>) {
        if (items.isEmpty()) return
        if (items.all { it.status == "TRASHED" }) {
            deletePermanently(items)
            return
        }
        viewModelScope.launch {
            val retention = userPreferences.settings.value.trashRetentionDays
            items.forEach { ZeroBatteryEngine.cancelDeletionAlarm(getApplication(), it.id) }
            if (retention <= 0) {
                val outcome = repository.deleteScreenshotsPermanently(getApplication(), items)
                handleDeletionOutcome(outcome, 0)
            } else {
                val outcome = repository.moveMultipleToTrash(getApplication(), items, retention)
                handleDeletionOutcome(outcome, retention, undoItems = items)
            }
        }
    }

    fun restoreFromTrash(item: ScreenshotEntity) {
        viewModelScope.launch {
            ZeroBatteryEngine.cancelDeletionAlarm(getApplication(), item.id)
            val outcome = repository.restoreFromTrash(getApplication(), item, targetStatus = "KEPT", deletionTime = -1L)
            if (outcome is DeletionOutcome.Completed) {
                postStatus("Restored screenshot")
            } else {
                handleDeletionOutcome(outcome, userPreferences.settings.value.trashRetentionDays)
            }
        }
    }

    private fun restoreMultipleFromTrash(items: List<ScreenshotEntity>) {
        viewModelScope.launch {
            var restoredCount = 0
            var lastFailure: String? = null
            var pendingConfirmation: DeletionOutcome.RequiresUserConfirmation? = null
            items.forEach { item ->
                ZeroBatteryEngine.cancelDeletionAlarm(getApplication(), item.id)
                when (val outcome = repository.restoreFromTrash(getApplication(), item, targetStatus = "KEPT", deletionTime = -1L)) {
                    is DeletionOutcome.Completed -> restoredCount += outcome.affectedIds.size.coerceAtLeast(1)
                    is DeletionOutcome.RequiresUserConfirmation -> pendingConfirmation = outcome
                    is DeletionOutcome.Failed -> lastFailure = outcome.message
                }
            }
            if (pendingConfirmation != null) {
                setPendingMediaConfirmation(pendingConfirmation)
            } else if (restoredCount > 0) {
                postStatus("Restored $restoredCount screenshot(s)")
            } else if (lastFailure != null) {
                postStatus(lastFailure!!)
            }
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

    private fun handleDeletionOutcome(
        outcome: DeletionOutcome,
        retentionDays: Int,
        undoItems: List<ScreenshotEntity> = emptyList()
    ) {
        when (outcome) {
            is DeletionOutcome.Completed -> {
                if (retentionDays > 0) {
                    val purgeAt = System.currentTimeMillis() + retentionDays.toLong() * 86_400_000L
                    outcome.affectedIds.forEach { id ->
                        ZeroBatteryEngine.scheduleDeletionAlarm(getApplication(), id, purgeAt)
                    }
                    if (undoItems.isNotEmpty()) {
                        postStatus(
                            message = "Moved to Trash",
                            actionLabel = "Undo",
                            onAction = { restoreMultipleFromTrash(undoItems) }
                        )
                    }
                } else {
                    postStatus("Deleted permanently")
                }
            }
            is DeletionOutcome.RequiresUserConfirmation -> {
                setPendingMediaConfirmation(outcome)
            }
            is DeletionOutcome.Failed -> postStatus(outcome.message)
        }
    }

    private fun setPendingMediaConfirmation(outcome: DeletionOutcome.RequiresUserConfirmation?) {
        _pendingMediaConfirmation.value = outcome
        if (outcome != null) {
            savedStateHandle[KEY_PENDING_MEDIA_IDS] = outcome.screenshotIds.toLongArray()
            savedStateHandle[KEY_PENDING_MEDIA_OP] = outcome.operation.name
        } else {
            savedStateHandle.remove<LongArray>(KEY_PENDING_MEDIA_IDS)
            savedStateHandle.remove<String>(KEY_PENDING_MEDIA_OP)
        }
    }

    fun onMediaConfirmationResult(approved: Boolean) {
        val inMemory = _pendingMediaConfirmation.value
        val screenshotIds = inMemory?.screenshotIds
            ?: savedStateHandle.get<LongArray>(KEY_PENDING_MEDIA_IDS)?.toList()
            ?: return
        val operation = inMemory?.operation
            ?: savedStateHandle.get<String>(KEY_PENDING_MEDIA_OP)?.let { opName ->
                runCatching { PendingMediaOperation.valueOf(opName) }.getOrNull()
            }
            ?: return
        setPendingMediaConfirmation(null)
        if (!approved) {
            if (operation == PendingMediaOperation.DELETE_ORIGINAL_AFTER_VAULT) {
                postStatus("Saved in Private Vault · Original remains in Gallery")
            }
            return
        }

        viewModelScope.launch {
            val retention = userPreferences.settings.value.trashRetentionDays
            when (operation) {
                PendingMediaOperation.TRASH -> {
                    repository.markTrashedAfterConfirmation(screenshotIds, retention)
                    val purgeAt = System.currentTimeMillis() + retention.coerceAtLeast(1).toLong() * 86_400_000L
                    screenshotIds.forEach { id ->
                        ZeroBatteryEngine.scheduleDeletionAlarm(getApplication(), id, purgeAt)
                    }
                    postStatus("Moved to Trash")
                }
                PendingMediaOperation.RESTORE -> {
                    repository.markRestoredAfterConfirmation(screenshotIds)
                    postStatus("Restored from Trash")
                }
                PendingMediaOperation.DELETE_PERMANENT -> {
                    screenshotIds.forEach { repository.markDeleted(it) }
                    postStatus("Deleted permanently")
                }
                PendingMediaOperation.DELETE_ORIGINAL_AFTER_VAULT -> {
                    postStatus("Moved to Private Vault")
                }
            }
        }
    }

    // --- OCR, Notes, Collections, Reminders, Private Vault ---

    fun scanOcrForScreenshot(item: ScreenshotEntity, onDone: (String) -> Unit = {}) {
        viewModelScope.launch {
            val result = OcrAndBarcodeEngine.scanScreenshot(getApplication(), item)
            if (result.fullText.isNotBlank()) {
                repository.updateOcrText(item.id, result.fullText)
                onDone(result.fullText)
            } else {
                postStatus(result.errorMessage ?: "No text or QR code found")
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
            postStatus("Created \"$clean\"")
        }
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
            if (item.isPrivateVault) {
                val ok = repository.removeFromPrivateVault(getApplication(), item)
                postStatus(if (ok) "Restored from Private Vault" else "Could not restore screenshot")
            } else {
                ZeroBatteryEngine.cancelDeletionAlarm(getApplication(), item.id)
                when (val outcome = repository.moveToPrivateVault(getApplication(), item)) {
                    is DeletionOutcome.Completed -> postStatus("Moved to Private Vault")
                    is DeletionOutcome.RequiresUserConfirmation -> {
                        _pendingMediaConfirmation.value = outcome
                    }
                    is DeletionOutcome.Failed -> postStatus(outcome.message)
                }
            }
        }
    }

    fun shareScreenshots(items: List<ScreenshotEntity>, burnAfterShare: Boolean = false) {
        val stripExif = userPreferences.settings.value.stripExifOnShare
        viewModelScope.launch {
            if (items.size == 1) {
                val shot = items.first()
                val shared = ScreenshotActions.shareScreenshot(getApplication(), shot, stripExif)
                if (burnAfterShare && shared) {
                    val burnAt = System.currentTimeMillis() + ScreenshotMonitorService.BURN_AFTER_SHARE_DELAY_MS
                    repository.updateStatus(shot.id, "PENDING", burnAt)
                    ZeroBatteryEngine.scheduleDeletionAlarm(getApplication(), shot.id, burnAt)
                    postStatus("Will clean up right after sharing")
                }
            } else if (items.size > 1) {
                ScreenshotActions.shareMultipleScreenshots(getApplication(), items, stripExif)
            }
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

    // --- Local ZIP Backup / Restore & Clear History ---

    fun exportZipBackup(destUri: Uri) {
        if (backupRestoreJob?.isActive == true) {
            postStatus("Backup or restore already in progress")
            return
        }
        backupRestoreJob = viewModelScope.launch {
            postStatus("Creating backup…")
            val kept = withContext(Dispatchers.IO) { repository.getKeptScreenshotsList() }
            val cols = withContext(Dispatchers.IO) { repository.getAllCollectionsList() }
            val rules = withContext(Dispatchers.IO) { repository.getAllAppRulesList() }
            val result = BackupSyncManager.exportLocalZipBackup(getApplication(), destUri, kept, cols, rules)
            postStatus(result.message)
        }
    }

    fun restoreZipBackup(sourceUri: Uri) {
        if (backupRestoreJob?.isActive == true) {
            postStatus("Backup or restore already in progress")
            return
        }
        backupRestoreJob = viewModelScope.launch {
            postStatus("Restoring backup…")
            val result = BackupSyncManager.restoreLocalZipBackup(getApplication(), sourceUri, repository)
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
