package com.example.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

class ScreenshotRepository(
    private val screenshotDao: ScreenshotDao,
    private val logDao: LogDao
) {
    val allScreenshots: Flow<List<ScreenshotEntity>> = screenshotDao.getAllScreenshotsFlow()
    val pendingDeletions: Flow<List<ScreenshotEntity>> = screenshotDao.getPendingDeletionsFlow()
    val allLogs: Flow<List<LogEntity>> = logDao.getAllLogsFlow()

    suspend fun insertScreenshot(screenshot: ScreenshotEntity): Long = withContext(Dispatchers.IO) {
        screenshotDao.insertScreenshot(screenshot)
    }

    suspend fun updateScreenshot(screenshot: ScreenshotEntity) = withContext(Dispatchers.IO) {
        screenshotDao.updateScreenshot(screenshot)
    }

    suspend fun updateStatus(id: Long, status: String, deletionTime: Long) = withContext(Dispatchers.IO) {
        screenshotDao.updateStatus(id, status, deletionTime)
    }

    suspend fun keepAllPending(): Int = withContext(Dispatchers.IO) {
        val count = screenshotDao.keepAllPending()
        if (count > 0) {
            addLog("Archived $count pending capture(s) as Keep Forever.", "SUCCESS")
        }
        count
    }

    suspend fun deleteRecordOnly(id: Long) = withContext(Dispatchers.IO) {
        screenshotDao.deleteRecordById(id)
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        screenshotDao.clearAll()
        logDao.clearLogs()
        ThumbnailCache.clear()
        addLog("Vault records and telemetry stream cleared.", "INFO")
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

    suspend fun addLog(message: String, type: String = "INFO") = withContext(Dispatchers.IO) {
        val logEntity = LogEntity(
            timestamp = System.currentTimeMillis(),
            message = message,
            type = type
        )
        logDao.insertLog(logEntity)
        logDao.pruneOldLogs()
        Log.d("ScreenshotRepository", "[$type] $message")
    }

    suspend fun clearLogsOnly() = withContext(Dispatchers.IO) {
        logDao.clearLogs()
        addLog("Telemetry stream cleared.", "INFO")
    }

    suspend fun deleteScreenshotPhysically(context: Context, screenshot: ScreenshotEntity): Boolean =
        withContext(Dispatchers.IO) {
            var deleted = false
            val uri = Uri.parse(screenshot.uriString)

            if (uri.scheme == "android.resource") {
                // Simulated test screenshot: mark cleaned cleanly without touching app resources
                deleted = true
                addLog("Simulated frame purged: ${screenshot.fileName}", "SUCCESS")
            }

            if (!deleted) {
                try {
                    val contentResolver: ContentResolver = context.contentResolver
                    val rowsDeleted = contentResolver.delete(uri, null, null)
                    if (rowsDeleted > 0) {
                        deleted = true
                        addLog("Purged via MediaStore: ${screenshot.fileName}", "SUCCESS")
                    }
                } catch (e: Exception) {
                    Log.w("Repository", "MediaStore delete failed, falling back to File API: ${e.message}")
                }
            }

            if (!deleted) {
                try {
                    val file = File(screenshot.filePath)
                    if (file.exists()) {
                        if (file.delete()) {
                            deleted = true
                            addLog("Purged via File API: ${screenshot.fileName}", "SUCCESS")
                        } else {
                            addLog("File API delete blocked: ${screenshot.filePath}", "ERROR")
                        }
                    } else {
                        deleted = true
                        addLog("File already absent on disk, marked cleaned: ${screenshot.fileName}", "WARN")
                    }
                } catch (e: Exception) {
                    addLog("Error purging file: ${e.message}", "ERROR")
                }
            }

            if (deleted) {
                ThumbnailCache.evict(screenshot.uriString)
                updateStatus(screenshot.id, "DELETED", -1)
            } else {
                addLog(
                    "Could not purge ${screenshot.fileName}. Grant 'All Files Access' in Control Center.",
                    "ERROR"
                )
            }

            deleted
        }
}
