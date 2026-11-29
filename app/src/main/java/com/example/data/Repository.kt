package com.example.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

class ScreenshotRepository(
    private val screenshotDao: ScreenshotDao
) {
    val allScreenshots: Flow<List<ScreenshotEntity>> = screenshotDao.getAllScreenshotsFlow()
    val pendingDeletions: Flow<List<ScreenshotEntity>> = screenshotDao.getPendingDeletionsFlow()

    suspend fun insertScreenshot(screenshot: ScreenshotEntity): Long = withContext(Dispatchers.IO) {
        screenshotDao.insertScreenshot(screenshot)
    }

    suspend fun updateStatus(id: Long, status: String, deletionTime: Long) = withContext(Dispatchers.IO) {
        screenshotDao.updateStatus(id, status, deletionTime)
    }

    suspend fun keepAllPending(): Int = withContext(Dispatchers.IO) {
        screenshotDao.keepAllPending()
    }

    suspend fun deleteRecordOnly(id: Long) = withContext(Dispatchers.IO) {
        screenshotDao.deleteRecordById(id)
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        screenshotDao.clearAll()
        ThumbnailCache.clear()
    }

    suspend fun getScreenshotById(id: Long): ScreenshotEntity? = withContext(Dispatchers.IO) {
        screenshotDao.getScreenshotById(id)
    }

    suspend fun getScreenshotByUri(uriString: String): ScreenshotEntity? = withContext(Dispatchers.IO) {
        screenshotDao.getScreenshotByUri(uriString)
    }

    suspend fun getPendingDeletionsList(): List<ScreenshotEntity> = withContext(Dispatchers.IO) {
        screenshotDao.getPendingDeletions()
    }

    suspend fun deleteScreenshotPhysically(context: Context, screenshot: ScreenshotEntity): Boolean =
        withContext(Dispatchers.IO) {
            var deleted = false
            val uri = runCatching { Uri.parse(screenshot.uriString) }.getOrNull()

            if (uri != null && uri.scheme == "content") {
                deleted = runCatching {
                    context.contentResolver.delete(uri, null, null) > 0
                }.getOrDefault(false)
            }

            if (!deleted && screenshot.filePath.isNotBlank()) {
                deleted = runCatching {
                    val file = File(screenshot.filePath)
                    !file.exists() || file.delete()
                }.getOrDefault(false)
            }

            if (deleted) {
                ThumbnailCache.evict(screenshot.uriString)
                screenshotDao.updateStatus(screenshot.id, "DELETED", -1L)
            }

            deleted
        }
}
