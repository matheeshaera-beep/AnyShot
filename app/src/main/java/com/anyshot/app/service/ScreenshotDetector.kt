package com.anyshot.app.service

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import com.anyshot.app.data.AppRuleResolver
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.data.ScreenshotRepository
import com.anyshot.app.data.UserPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections
import java.util.LinkedHashMap
import kotlin.math.abs

data class DetectedScreenshot(
    val entity: ScreenshotEntity,
    val shouldShowHud: Boolean
)

/**
 * Low-latency MediaStore screenshot detector with URI deduplication,
 * source-app tagging, Per-App Rules evaluation, and lazy OCR indexing.
 */
object ScreenshotDetector {

    private val backgroundIndexScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val recentProcessedUris: MutableMap<String, Long> = Collections.synchronizedMap(
        object : LinkedHashMap<String, Long>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean {
                return size > 24
            }
        }
    )

    private val inFlightUris: MutableSet<String> = HashSet()

    internal fun claimUriInFlight(uriString: String): Boolean = synchronized(recentProcessedUris) {
        if (recentProcessedUris.containsKey(uriString) || !inFlightUris.add(uriString)) {
            false
        } else {
            true
        }
    }

    internal fun markUriProcessed(uriString: String) = synchronized(recentProcessedUris) {
        recentProcessedUris[uriString] = System.currentTimeMillis()
        inFlightUris.remove(uriString)
    }

    internal fun releaseUriInFlight(uriString: String) = synchronized(recentProcessedUris) {
        inFlightUris.remove(uriString)
    }

    internal fun resetDeduplicationForTesting() = synchronized(recentProcessedUris) {
        recentProcessedUris.clear()
        inFlightUris.clear()
    }

    // ~1.35 s retry window so MediaStore IS_PENDING = 1 -> 0 commits are caught
    private val retryDelaysMs = longArrayOf(60L, 100L, 140L, 180L, 220L, 280L, 370L)

    private data class CandidateMedia(
        val uriString: String,
        val filePath: String,
        val fileName: String,
        val fileSize: Long,
        val dateAddedMillis: Long,
        val isPending: Boolean
    )

    suspend fun detectAndRecordNewestScreenshot(
        context: Context,
        repository: ScreenshotRepository,
        userPreferences: UserPreferences,
        hintUri: Uri? = null
    ): DetectedScreenshot? = withContext(Dispatchers.IO) {
        try {
            for (attempt in 0..retryDelaysMs.size) {
                val candidate = queryLatestScreenshotCandidate(context, hintUri)
                if (candidate == null) {
                    if (attempt < retryDelaysMs.size) {
                        delay(retryDelaysMs[attempt])
                        continue
                    }
                    return@withContext null
                }

                if (candidate.isPending) {
                    if (attempt < retryDelaysMs.size) {
                        delay(retryDelaysMs[attempt])
                        continue
                    }
                    return@withContext null
                }

                val ageMillis = abs(System.currentTimeMillis() - candidate.dateAddedMillis)
                if (ageMillis > 25_000L) {
                    if (attempt < retryDelaysMs.size) {
                        delay(retryDelaysMs[attempt])
                        continue
                    }
                    return@withContext null
                }

                if (!claimUriInFlight(candidate.uriString)) {
                    if (attempt < retryDelaysMs.size) {
                        delay(retryDelaysMs[attempt])
                        continue
                    }
                    return@withContext null
                }

                var processed = false
                try {
                    if (repository.getScreenshotByUri(candidate.uriString) != null) {
                        markUriProcessed(candidate.uriString)
                        processed = true
                        if (attempt < retryDelaysMs.size) {
                            delay(retryDelaysMs[attempt])
                            continue
                        }
                        return@withContext null
                    }

                    val now = System.currentTimeMillis()
                    val settings = userPreferences.settings.value
                    val foregroundApp = ScreenshotPopupSuppressorService.getLastForegroundApp(context)
                    val sourcePkg = foregroundApp?.first
                    val sourceLabel = foregroundApp?.second
                    val appRule = sourcePkg?.let { repository.getAppRule(it) }

                    val resolved = AppRuleResolver.resolve(
                        rule = appRule,
                        defaultAutoDeleteMinutes = settings.defaultAutoDeleteMinutes,
                        nowMillis = now
                    )

                    val entity = ScreenshotEntity(
                        uriString = candidate.uriString,
                        filePath = candidate.filePath,
                        fileName = candidate.fileName.ifBlank { "Screenshot_${now % 100000}.png" },
                        capturedTime = now,
                        deletionTime = resolved.deletionTime,
                        status = resolved.status,
                        fileSizeBytes = candidate.fileSize,
                        sourcePackage = sourcePkg,
                        sourceAppLabel = sourceLabel,
                        collectionId = resolved.collectionId
                    )

                    val rowId = repository.insertScreenshot(entity)
                    markUriProcessed(candidate.uriString)
                    processed = true
                    if (rowId <= 0L) {
                        return@withContext null
                    }
                    val saved = entity.copy(id = rowId)

                    if (resolved.deletionTime > 0L) {
                        ZeroBatteryEngine.scheduleDeletionAlarm(context, rowId, resolved.deletionTime)
                    }

                    if (resolved.shouldAutoIndexOcr) {
                        backgroundIndexScope.launch {
                            val scan = OcrAndBarcodeEngine.scanScreenshot(context, saved)
                            if (scan.fullText.isNotBlank()) {
                                repository.updateOcrText(rowId, scan.fullText)
                            }
                        }
                    }

                    return@withContext DetectedScreenshot(saved, resolved.shouldShowHud)
                } finally {
                    if (!processed) {
                        releaseUriInFlight(candidate.uriString)
                    }
                }
            }
            null
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    private val MEDIA_PROJECTION: Array<String> = buildList {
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

    private fun queryLatestScreenshotCandidate(context: Context, hintUri: Uri?): CandidateMedia? {
        val projection = MEDIA_PROJECTION

        if (hintUri != null &&
            hintUri.toString().startsWith(MediaStore.Images.Media.EXTERNAL_CONTENT_URI.toString()) &&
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

        val queryUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val cursor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val queryArgs = Bundle().apply {
                putStringArray(
                    ContentResolver.QUERY_ARG_SORT_COLUMNS,
                    arrayOf(MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media._ID)
                )
                putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
                putInt(ContentResolver.QUERY_ARG_LIMIT, 4)
            }
            context.contentResolver.query(queryUri, projection, queryArgs, null)
        } else {
            context.contentResolver.query(
                queryUri,
                projection,
                null,
                null,
                "${MediaStore.Images.Media.DATE_ADDED} DESC, ${MediaStore.Images.Media._ID} DESC"
            )
        }

        cursor?.use { c ->
            var checked = 0
            while (c.moveToNext() && checked < 4) {
                checked++
                extractIfScreenshot(c)?.let { return it }
            }
        }
        return null
    }

    private fun extractIfScreenshot(c: Cursor): CandidateMedia? {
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

        if (!matchesScreenshotHeuristic(name, path, bucket, relPath)) return null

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
        val lowerName = name.lowercase()
        if (lowerName.startsWith("anyshot_edited_") || lowerName.startsWith("anyshot_restored_")) {
            return false
        }
        val combined = "$name|$path|$bucket|$relativePath".lowercase()
        return combined.contains("screenshot") ||
            combined.contains("screen_shot") ||
            combined.contains("screen-shot") ||
            combined.contains("screencapture") ||
            combined.contains("screen_capture")
    }

    /** Imports existing screenshots from MediaStore (taken before AnyShot was installed) into the Vault. */
    suspend fun importExistingScreenshots(
        context: Context,
        repository: ScreenshotRepository,
        limit: Int = 200
    ): Int = withContext(Dispatchers.IO) {
        val projection = buildList {
            add(MediaStore.Images.Media._ID)
            add(MediaStore.Images.Media.DISPLAY_NAME)
            add(MediaStore.Images.Media.DATA)
            add(MediaStore.Images.Media.SIZE)
            add(MediaStore.Images.Media.DATE_ADDED)
            add(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Images.Media.RELATIVE_PATH)
            }
        }.toTypedArray()
        var imported = 0
        runCatching {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                "${MediaStore.Images.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
                val dataCol = cursor.getColumnIndex(MediaStore.Images.Media.DATA)
                val sizeCol = cursor.getColumnIndex(MediaStore.Images.Media.SIZE)
                val dateCol = cursor.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
                val bucketCol = cursor.getColumnIndex(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
                } else -1
                while (cursor.moveToNext() && imported < limit) {
                    val id = if (idCol >= 0) cursor.getLong(idCol) else continue
                    val name = if (nameCol >= 0) cursor.getString(nameCol).orEmpty() else ""
                    val path = if (dataCol >= 0) cursor.getString(dataCol).orEmpty() else ""
                    val bucket = if (bucketCol >= 0) cursor.getString(bucketCol).orEmpty() else ""
                    val rel = if (relCol >= 0) cursor.getString(relCol).orEmpty() else ""
                    if (!matchesScreenshotHeuristic(name = name, path = path, bucket = bucket, relativePath = rel)) continue
                    val uriStr = Uri.withAppendedPath(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id.toString()).toString()
                    if (repository.getScreenshotByUri(uriStr) != null) continue
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                    val dateSec = if (dateCol >= 0) cursor.getLong(dateCol) else (System.currentTimeMillis() / 1000L)
                    repository.insertScreenshot(
                        ScreenshotEntity(
                            uriString = uriStr,
                            filePath = path,
                            fileName = name.ifBlank { "Screenshot_$id.png" },
                            capturedTime = dateSec * 1000L,
                            deletionTime = -1L,
                            status = "KEPT",
                            fileSizeBytes = size
                        )
                    )
                    imported++
                }
            }
        }
        imported
    }
}
