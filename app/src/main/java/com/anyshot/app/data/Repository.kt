package com.anyshot.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class ScreenshotRepository(
    private val screenshotDao: ScreenshotDao,
    private val collectionDao: CollectionDao,
    private val appRuleDao: AppRuleDao
) {
    val allActiveScreenshots: Flow<List<ScreenshotEntity>> = screenshotDao.getAllActiveScreenshots()
    val publicScreenshots: Flow<List<ScreenshotEntity>> = screenshotDao.getPublicScreenshots()
    val privateVaultScreenshots: Flow<List<ScreenshotEntity>> = screenshotDao.getPrivateVaultScreenshots()
    val pendingScreenshots: Flow<List<ScreenshotEntity>> = screenshotDao.getPendingScreenshots()
    val keptScreenshots: Flow<List<ScreenshotEntity>> = screenshotDao.getKeptScreenshots()
    val trashedScreenshots: Flow<List<ScreenshotEntity>> = screenshotDao.getTrashedScreenshots()
    val scheduledDeletions: Flow<List<ScreenshotEntity>> = screenshotDao.getScheduledDeletions()
    val deletedHistory: Flow<List<ScreenshotEntity>> = screenshotDao.getDeletedHistory()

    val totalBytesSaved: Flow<Long> = screenshotDao.getTotalBytesSaved()
    val totalDeletedCount: Flow<Int> = screenshotDao.getTotalDeletedCount()
    val totalKeptCount: Flow<Int> = screenshotDao.getTotalKeptCount()
    val activeTimerCount: Flow<Int> = screenshotDao.getActiveTimerCount()
    val trashedCount: Flow<Int> = screenshotDao.getTrashedCount()

    val collections: Flow<List<CollectionEntity>> = collectionDao.getAllCollections()
    val appRules: Flow<List<AppRuleEntity>> = appRuleDao.getAllRules()

    suspend fun ensureDefaultCollections() = withContext(Dispatchers.IO) {
        if (collectionDao.count() == 0) {
            AppDatabase.DEFAULT_COLLECTIONS.forEach { collectionDao.insert(it) }
        }
    }

    suspend fun getAllCollectionsList(): List<CollectionEntity> = collectionDao.getAllCollectionsList()
    suspend fun insertCollection(collection: CollectionEntity): Long = collectionDao.insert(collection)
    suspend fun deleteCollection(id: Long) = collectionDao.deleteCollectionAndClearRefs(id)

    suspend fun getAllAppRulesList(): List<AppRuleEntity> = appRuleDao.getAllRulesList()
    suspend fun getAppRule(packageName: String): AppRuleEntity? = appRuleDao.getRuleForPackage(packageName)
    suspend fun upsertAppRule(rule: AppRuleEntity) = appRuleDao.upsert(rule)
    suspend fun deleteAppRule(packageName: String) = appRuleDao.deleteRule(packageName)

    suspend fun insertScreenshot(screenshot: ScreenshotEntity): Long = screenshotDao.insert(screenshot)
    suspend fun getScreenshotByUri(uri: String): ScreenshotEntity? = screenshotDao.getByUri(uri)
    suspend fun getScreenshotById(id: Long): ScreenshotEntity? = screenshotDao.getById(id)
    suspend fun getScheduledDeletionsList(): List<ScreenshotEntity> = screenshotDao.getScheduledDeletionsList()
    suspend fun getOverdueDeletionsList(nowMillis: Long = System.currentTimeMillis()): List<ScreenshotEntity> =
        screenshotDao.getOverdueDeletionsList(nowMillis)
    suspend fun getPendingRemindersList(): List<ScreenshotEntity> = screenshotDao.getPendingRemindersList()
    suspend fun getKeptScreenshotsList(): List<ScreenshotEntity> = screenshotDao.getKeptScreenshotsList()
    suspend fun getTrashedScreenshotsList(): List<ScreenshotEntity> = screenshotDao.getTrashedScreenshotsList()

    suspend fun updateStatus(id: Long, status: String, deletionTime: Long) {
        screenshotDao.updateStatus(id, status, deletionTime)
    }

    suspend fun updateOcrText(id: Long, ocrText: String?) {
        screenshotDao.updateOcrText(id, ocrText)
    }

    suspend fun updateNote(id: Long, note: String?) {
        screenshotDao.updateNote(id, note)
    }

    suspend fun updateCollection(id: Long, collectionId: Long?) {
        screenshotDao.updateCollection(id, collectionId)
    }

    suspend fun updateReminder(id: Long, reminderAtMillis: Long?) {
        screenshotDao.updateReminder(id, reminderAtMillis)
    }

    suspend fun updateDHash(id: Long, dHash: Long?) {
        screenshotDao.updateDHash(id, dHash)
    }

    suspend fun updateFileLocation(id: Long, filePath: String, uriString: String, fileSizeBytes: Long) {
        screenshotDao.updateFileLocation(id, filePath, uriString, fileSizeBytes)
    }

    suspend fun keepAllPending() {
        screenshotDao.keepAllPending()
    }

    suspend fun markDeleted(id: Long) {
        screenshotDao.markDeleted(id)
    }

    suspend fun clearHistory() {
        screenshotDao.clearAll()
    }

    /**
     * Full-text Room FTS4 search across OCR text, notes, and source app names,
     * merged cleanly with collection name and filename matches.
     */
    suspend fun searchScreenshots(
        rawQuery: String,
        includePrivate: Boolean = false
    ): List<ScreenshotEntity> = withContext(Dispatchers.IO) {
        val cleaned = rawQuery.trim()
        if (cleaned.isBlank()) return@withContext emptyList()

        val ftsTokens = cleaned
            .split(WHITESPACE_REGEX)
            .map { it.replace(NON_TOKEN_REGEX, "") }
            .filter { it.isNotBlank() }

        val ftsResults = if (ftsTokens.isNotEmpty()) {
            val ftsQuery = ftsTokens.joinToString(" ") { "$it*" }
            runCatching { screenshotDao.searchByFts(ftsQuery, includePrivate) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        val likeResults = runCatching {
            screenshotDao.searchByMetadataLike("%$cleaned%", includePrivate)
        }.getOrDefault(emptyList())

        val combined = LinkedHashMap<Long, ScreenshotEntity>()
        ftsResults.forEach { combined[it.id] = it }
        likeResults.forEach { combined.putIfAbsent(it.id, it) }
        combined.values.toList()
    }

    suspend fun moveToTrash(
        context: Context,
        screenshot: ScreenshotEntity,
        retentionDays: Int
    ): DeletionOutcome = withContext(Dispatchers.IO) {
        if (retentionDays <= 0) {
            return@withContext deleteScreenshotsPermanently(context, listOf(screenshot))
        }
        val now = System.currentTimeMillis()
        val purgeAt = now + retentionDays.toLong() * 24L * 60L * 60L * 1000L
        val (outcome, updatedPath) = DeletionStrategy.stageToSoftTrash(context, screenshot)
        if (outcome is DeletionOutcome.Completed) {
            screenshotDao.moveToTrash(
                id = screenshot.id,
                purgeTime = purgeAt,
                trashedAt = now,
                updatedFilePath = updatedPath ?: screenshot.filePath
            )
            ThumbnailCache.evictWithCoil(context, screenshot.uriString, screenshot.filePath)
        }
        outcome
    }

    suspend fun moveMultipleToTrash(
        context: Context,
        screenshots: List<ScreenshotEntity>,
        retentionDays: Int
    ): DeletionOutcome = withContext(Dispatchers.IO) {
        if (retentionDays <= 0) {
            return@withContext deleteScreenshotsPermanently(context, screenshots)
        }
        val now = System.currentTimeMillis()
        val purgeAt = now + retentionDays.toLong() * 24L * 60L * 60L * 1000L
        val (outcome, completedPaths) = DeletionStrategy.stageMultipleToSoftTrash(context, screenshots)
        completedPaths.forEach { (id, updatedPath) ->
            screenshotDao.moveToTrash(id, purgeAt, now, updatedPath)
        }
        screenshots.filter { it.id in completedPaths }.forEach { ThumbnailCache.evictWithCoil(context, it.uriString, it.filePath) }
        outcome
    }

    suspend fun markTrashedAfterConfirmation(
        screenshotIds: List<Long>,
        retentionDays: Int
    ) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val purgeAt = now + retentionDays.coerceAtLeast(1).toLong() * 24L * 60L * 60L * 1000L
        screenshotIds.forEach { id ->
            val entity = screenshotDao.getById(id) ?: return@forEach
            screenshotDao.moveToTrash(id, purgeAt, now, entity.filePath)
        }
    }

    suspend fun restoreFromTrash(
        context: Context,
        screenshot: ScreenshotEntity,
        targetStatus: String = "KEPT",
        deletionTime: Long = -1L
    ): DeletionOutcome = withContext(Dispatchers.IO) {
        val current = screenshotDao.getById(screenshot.id) ?: screenshot
        val (outcome, restoredUri, restoredPath) = DeletionStrategy.restoreFromSoftTrash(context, current)
        if (outcome is DeletionOutcome.Completed) {
            screenshotDao.restoreFromTrash(
                id = current.id,
                targetStatus = targetStatus,
                deletionTime = deletionTime,
                uriString = restoredUri,
                filePath = restoredPath
            )
            ThumbnailCache.evictWithCoil(context, current.uriString, current.filePath)
        }
        outcome
    }

    suspend fun markRestoredAfterConfirmation(screenshotIds: List<Long>) = withContext(Dispatchers.IO) {
        screenshotIds.forEach { id ->
            val entity = screenshotDao.getById(id) ?: return@forEach
            screenshotDao.restoreFromTrash(id, "KEPT", -1L, entity.uriString, entity.filePath)
        }
    }

    suspend fun deleteScreenshotsPermanently(
        context: Context,
        screenshots: List<ScreenshotEntity>
    ): DeletionOutcome = withContext(Dispatchers.IO) {
        val byId = screenshots.associateBy { it.id }
        val outcome = DeletionStrategy.deletePermanently(context, screenshots)
        when (outcome) {
            is DeletionOutcome.Completed -> {
                outcome.affectedIds.forEach { id ->
                    byId[id]?.let { ThumbnailCache.evictWithCoil(context, it.uriString, it.filePath) }
                    screenshotDao.markDeleted(id)
                }
            }
            is DeletionOutcome.RequiresUserConfirmation -> {
                // Immediately mark internal app-owned files that were already deleted from disk
                outcome.alreadyCompletedIds.forEach { id ->
                    byId[id]?.let { ThumbnailCache.evictWithCoil(context, it.uriString, it.filePath) }
                    screenshotDao.markDeleted(id)
                }
            }
            is DeletionOutcome.Failed -> Unit
        }
        outcome
    }

    suspend fun deleteScreenshotPhysically(context: Context, screenshot: ScreenshotEntity): Boolean =
        withContext(Dispatchers.IO) {
            val outcome = DeletionStrategy.deletePermanently(context, listOf(screenshot))
            if (outcome is DeletionOutcome.Completed) {
                ThumbnailCache.evictWithCoil(context, screenshot.uriString, screenshot.filePath)
                screenshotDao.markDeleted(screenshot.id)
                true
            } else {
                // On Android 11+ scoped storage, background deletion cannot show MediaStore.createDeleteRequest().
                // Keep the screenshot queued with its expired deletionTime so Vault displays the one-tap batch cleanup banner.
                false
            }
        }

    suspend fun moveToPrivateVault(context: Context, screenshot: ScreenshotEntity): DeletionOutcome =
        withContext(Dispatchers.IO) {
            val moved = BackupSyncManager.moveToPrivateVault(context, screenshot)
                ?: return@withContext DeletionOutcome.Failed("Could not copy screenshot to Private Vault")
            screenshotDao.updatePrivateVaultState(
                id = screenshot.id,
                isPrivate = true,
                filePath = moved.internalPath,
                uriString = moved.providerUri,
                status = "KEPT"
            )
            ThumbnailCache.evictWithCoil(context, screenshot.uriString, screenshot.filePath)
            moved.originalDeletionOutcome
        }

    suspend fun removeFromPrivateVault(context: Context, screenshot: ScreenshotEntity): Boolean =
        withContext(Dispatchers.IO) {
            val restored = BackupSyncManager.removeFromPrivateVault(context, screenshot) ?: return@withContext false
            screenshotDao.updatePrivateVaultState(
                id = screenshot.id,
                isPrivate = false,
                filePath = restored.second,
                uriString = restored.first,
                status = "KEPT"
            )
            ThumbnailCache.evictWithCoil(context, screenshot.uriString, screenshot.filePath)
            true
        }

    companion object {
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val NON_TOKEN_REGEX = Regex("[^\\p{L}\\p{N}_]")
    }
}
