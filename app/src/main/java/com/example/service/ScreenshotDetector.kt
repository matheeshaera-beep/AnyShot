package com.example.service

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import com.example.data.ScreenshotEntity
import com.example.data.ScreenshotRepository
import com.example.data.UserPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections
import java.util.LinkedHashMap
import kotlin.math.abs

/**
 * Unified, Android 7–16 crash-proof screenshot detector.
 * - Uses ContentResolver Bundle QUERY_ARG_LIMIT on Android 8+ (fixes Android 11+ "Invalid token LIMIT" crash!)
 * - Handles IS_PENDING writes gracefully with micro-backoff retries
 * - Detects screenshots across Pixel, Samsung, Xiaomi, OnePlus, Oppo, Motorola via RELATIVE_PATH,
 *   BUCKET_DISPLAY_NAME, DATA, and DISPLAY_NAME.
 */
object ScreenshotDetector {

    private val recentProcessedUris: MutableMap<String, Long> = Collections.synchronizedMap(
        object : LinkedHashMap<String, Long>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean {
                return size > 24
            }
        }
    )

    private data class CandidateMedia(
        val uriString: String,
        val filePath: String,
        val fileName: String,
        val fileSize: Long,
        val dateAddedMillis: Long,
        val isPending: Boolean
    )

    /**
     * Queries the newest image(s) from MediaStore, retries briefly if Android is still flushing
     * IS_PENDING=1 bytes to disk, inserts new captures into Room, and returns the saved entity.
     */
    suspend fun detectAndRecordNewestScreenshot(
        context: Context,
        repository: ScreenshotRepository,
        userPreferences: UserPreferences,
        hintUri: Uri? = null
    ): ScreenshotEntity? = withContext(Dispatchers.IO) {
        try {
            // Up to 4 quick checks in case MediaStore is still finalizing IS_PENDING=1
            for (attempt in 0 until 4) {
                val candidate = queryLatestScreenshotCandidate(context, hintUri)
                if (candidate == null) {
                    if (attempt < 2) {
                        delay(220L)
                        continue
                    }
                    return@withContext null
                }

                if (candidate.isPending && attempt < 3) {
                    delay(260L)
                    continue
                }

                // Skip stale images older than 30 seconds
                val ageMillis = abs(System.currentTimeMillis() - candidate.dateAddedMillis)
                if (ageMillis > 30_000L) {
                    return@withContext null
                }

                // Fast in-memory dedup
                synchronized(recentProcessedUris) {
                    if (recentProcessedUris.containsKey(candidate.uriString)) {
                        return@withContext null
                    }
                }

                // Durable DB dedup
                val existing = repository.getScreenshotByUri(candidate.uriString)
                if (existing != null) {
                    recentProcessedUris[candidate.uriString] = System.currentTimeMillis()
                    return@withContext null
                }

                recentProcessedUris[candidate.uriString] = System.currentTimeMillis()

                val now = System.currentTimeMillis()
                val settings = userPreferences.settings.value
                val scheduledDeletionTime = if (settings.defaultAutoDeleteMinutes > 0L) {
                    now + (settings.defaultAutoDeleteMinutes * 60_000L)
                } else {
                    -1L
                }

                val entity = ScreenshotEntity(
                    uriString = candidate.uriString,
                    filePath = candidate.filePath,
                    fileName = candidate.fileName.ifBlank { "Screenshot_${now % 100000}.png" },
                    capturedTime = now,
                    deletionTime = scheduledDeletionTime,
                    status = "PENDING",
                    fileSizeBytes = candidate.fileSize
                )

                val rowId = repository.insertScreenshot(entity)
                val saved = entity.copy(id = rowId)

                // Schedule OS AlarmManager if default timer is enabled (0% idle battery!)
                if (scheduledDeletionTime > 0L) {
                    ZeroBatteryEngine.scheduleDeletionAlarm(context, rowId, scheduledDeletionTime)
                }

                val ruleMsg = if (settings.defaultAutoDeleteMinutes > 0L) {
                    "auto-purge in ${settings.defaultAutoDeleteMinutes}m"
                } else {
                    "awaiting action"
                }
                repository.addLog("Captured: ${saved.fileName} ($ruleMsg)", "INFO")
                return@withContext saved
            }
            null
        } catch (se: SecurityException) {
            repository.addLog("Media read permission required. Grant 'Photos & Media' in Permissions.", "ERROR")
            null
        } catch (e: Exception) {
            repository.addLog("Screenshot scan error: ${e.message}", "ERROR")
            null
        }
    }

    private fun queryLatestScreenshotCandidate(context: Context, hintUri: Uri?): CandidateMedia? {
        val projection = buildList {
            add(MediaStore.Images.Media._ID)
            add(MediaStore.Images.Media.DISPLAY_NAME)
            add(MediaStore.Images.Media.DATA)
            add(MediaStore.Images.Media.DATE_ADDED)
            add(MediaStore.Images.Media.DATE_MODIFIED)
            add(MediaStore.Images.Media.SIZE)
            add(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Images.Media.RELATIVE_PATH)
                add(MediaStore.Images.Media.IS_PENDING)
            }
        }.toTypedArray()

        // Try direct specific URI first if ContentObserver/JobService gave us a concrete media item URI
        if (hintUri != null && hintUri.toString().startsWith(MediaStore.Images.Media.EXTERNAL_CONTENT_URI.toString()) &&
            hintUri != MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        ) {
            runCatching {
                context.contentResolver.query(hintUri, projection, null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        extractIfScreenshot(c)?.let { return it }
                    }
                }
            }
        }

        // Safe cross-version sorted query (NO illegal SQL LIMIT inside sortOrder!)
        val queryUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val cursor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val queryArgs = Bundle().apply {
                putStringArray(
                    ContentResolver.QUERY_ARG_SORT_COLUMNS,
                    arrayOf(MediaStore.Images.Media.DATE_ADDED)
                )
                putInt(
                    ContentResolver.QUERY_ARG_SORT_DIRECTION,
                    ContentResolver.QUERY_SORT_DIRECTION_DESCENDING
                )
                putInt(ContentResolver.QUERY_ARG_LIMIT, 5)
            }
            context.contentResolver.query(queryUri, projection, queryArgs, null)
        } else {
            context.contentResolver.query(
                queryUri,
                projection,
                null,
                null,
                "${MediaStore.Images.Media.DATE_ADDED} DESC"
            )
        }

        cursor?.use { c ->
            var checked = 0
            while (c.moveToNext() && checked < 5) {
                checked++
                val match = extractIfScreenshot(c)
                if (match != null) return match
            }
        }
        return null
    }

    private fun extractIfScreenshot(c: android.database.Cursor): CandidateMedia? {
        val id = c.getLong(c.getColumnIndexOrThrow(MediaStore.Images.Media._ID))
        val nameIdx = c.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
        val dataIdx = c.getColumnIndex(MediaStore.Images.Media.DATA)
        val dateAddedIdx = c.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
        val dateModIdx = c.getColumnIndex(MediaStore.Images.Media.DATE_MODIFIED)
        val sizeIdx = c.getColumnIndex(MediaStore.Images.Media.SIZE)
        val bucketIdx = c.getColumnIndex(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
        val relPathIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            c.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
        } else -1
        val pendingIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            c.getColumnIndex(MediaStore.Images.Media.IS_PENDING)
        } else -1

        val name = if (nameIdx >= 0) c.getString(nameIdx).orEmpty() else ""
        val path = if (dataIdx >= 0) c.getString(dataIdx).orEmpty() else ""
        val bucket = if (bucketIdx >= 0) c.getString(bucketIdx).orEmpty() else ""
        val relPath = if (relPathIdx >= 0) c.getString(relPathIdx).orEmpty() else ""
        val isPending = pendingIdx >= 0 && c.getInt(pendingIdx) == 1

        val isScreenshot = matchesScreenshotHeuristic(name, path, bucket, relPath)
        if (!isScreenshot) return null

        val dateAddedSec = if (dateAddedIdx >= 0) c.getLong(dateAddedIdx) else 0L
        val dateModSec = if (dateModIdx >= 0) c.getLong(dateModIdx) else 0L
        val bestEpochMillis = maxOf(dateAddedSec, dateModSec) * 1000L

        val rawSize = if (sizeIdx >= 0) c.getLong(sizeIdx) else 0L
        val fileSize = if (rawSize > 0L) rawSize else runCatching { File(path).length() }.getOrDefault(0L)

        val itemUri = Uri.withAppendedPath(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id.toString()).toString()
        return CandidateMedia(
            uriString = itemUri,
            filePath = path,
            fileName = name,
            fileSize = fileSize,
            dateAddedMillis = if (bestEpochMillis > 0L) bestEpochMillis else System.currentTimeMillis(),
            isPending = isPending
        )
    }

    fun matchesScreenshotHeuristic(
        name: String,
        path: String,
        bucket: String,
        relativePath: String
    ): Boolean {
        val combined = "$name|$path|$bucket|$relativePath".lowercase()
        return combined.contains("screenshot") ||
            combined.contains("screen_shot") ||
            combined.contains("screen-shot") ||
            combined.contains("screencapture") ||
            combined.contains("screen_capture")
    }
}
