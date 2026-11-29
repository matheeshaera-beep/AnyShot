package com.anyshot.app.data

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

sealed class DeletionOutcome {
    data class Completed(val affectedIds: List<Long>) : DeletionOutcome()
    data class RequiresUserConfirmation(
        val intentSender: IntentSender,
        val screenshotIds: List<Long>,
        val operation: PendingMediaOperation
    ) : DeletionOutcome()
    data class Failed(val message: String) : DeletionOutcome()
}

enum class PendingMediaOperation {
    TRASH,
    RESTORE,
    DELETE_PERMANENT
}

/**
 * Abstracts silent file management (All Files Access) vs Play-Safe MediaStore confirmation
 * flows (MediaStore.createTrashRequest / MediaStore.createDeleteRequest on Android 11+).
 */
object DeletionStrategy {

    fun hasSilentStorageAccess(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun getTrashStagingDir(context: Context): File {
        val dir = File(context.filesDir, "anyshot_trash")
        if (!dir.exists()) dir.mkdirs()
        ensureNoMedia(dir)
        return dir
    }

    fun getPrivateVaultDir(context: Context): File {
        val dir = File(context.filesDir, "private_vault")
        if (!dir.exists()) dir.mkdirs()
        ensureNoMedia(dir)
        return dir
    }

    fun ensureNoMedia(dir: File) {
        val noMedia = File(dir, ".nomedia")
        if (!noMedia.exists()) {
            runCatching { noMedia.createNewFile() }
        }
    }

    /**
     * Soft-deletes a screenshot to Trash staging (when silent access granted) or requests
     * Play-Safe MediaStore trash confirmation on Android 11+.
     */
    suspend fun stageToSoftTrash(
        context: Context,
        screenshot: ScreenshotEntity
    ): Pair<DeletionOutcome, String?> = withContext(Dispatchers.IO) {
        if (screenshot.isPrivateVault) {
            val file = File(screenshot.filePath)
            if (file.exists()) {
                val dest = File(getTrashStagingDir(context), "${screenshot.id}_${screenshot.fileName}")
                runCatching { file.copyTo(dest, overwrite = true) }
                runCatching { file.delete() }
                return@withContext DeletionOutcome.Completed(listOf(screenshot.id)) to dest.absolutePath
            }
            return@withContext DeletionOutcome.Completed(listOf(screenshot.id)) to screenshot.filePath
        }

        if (hasSilentStorageAccess(context)) {
            val dest = File(getTrashStagingDir(context), "${screenshot.id}_${screenshot.fileName.ifBlank { "shot.png" }}")
            val copied = copyScreenshotToFile(context, screenshot, dest)
            if (copied) {
                deleteExternalMediaSilently(context, screenshot)
                return@withContext DeletionOutcome.Completed(listOf(screenshot.id)) to dest.absolutePath
            }
            // Fallback: record stays trashed in DB even if original is already gone
            return@withContext DeletionOutcome.Completed(listOf(screenshot.id)) to screenshot.filePath
        }

        // Play-Safe Android 11+ MediaStore.createTrashRequest
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val uri = runCatching { Uri.parse(screenshot.uriString) }.getOrNull()
            if (uri != null && uri.scheme == "content") {
                val intentSender = runCatching {
                    MediaStore.createTrashRequest(context.contentResolver, listOf(uri), true).intentSender
                }.getOrNull()
                if (intentSender != null) {
                    return@withContext DeletionOutcome.RequiresUserConfirmation(
                        intentSender = intentSender,
                        screenshotIds = listOf(screenshot.id),
                        operation = PendingMediaOperation.TRASH
                    ) to null
                }
            }
        }

        // Best-effort logical trash fallback
        DeletionOutcome.Completed(listOf(screenshot.id)) to screenshot.filePath
    }

    /**
     * Restores a soft-trashed screenshot back to the Screenshots gallery.
     */
    suspend fun restoreFromSoftTrash(
        context: Context,
        screenshot: ScreenshotEntity
    ): Triple<DeletionOutcome, String, String> = withContext(Dispatchers.IO) {
        val stagedFile = File(screenshot.filePath)
        val trashDir = getTrashStagingDir(context)
        if (stagedFile.exists() && stagedFile.parentFile?.absolutePath == trashDir.absolutePath) {
            val restored = writeFileBackToScreenshotsGallery(context, stagedFile, screenshot.fileName)
            if (restored != null) {
                runCatching { stagedFile.delete() }
                return@withContext Triple(
                    DeletionOutcome.Completed(listOf(screenshot.id)),
                    restored.first,
                    restored.second
                )
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !hasSilentStorageAccess(context)) {
            val uri = runCatching { Uri.parse(screenshot.uriString) }.getOrNull()
            if (uri != null && uri.scheme == "content") {
                val intentSender = runCatching {
                    MediaStore.createTrashRequest(context.contentResolver, listOf(uri), false).intentSender
                }.getOrNull()
                if (intentSender != null) {
                    return@withContext Triple(
                        DeletionOutcome.RequiresUserConfirmation(
                            intentSender = intentSender,
                            screenshotIds = listOf(screenshot.id),
                            operation = PendingMediaOperation.RESTORE
                        ),
                        screenshot.uriString,
                        screenshot.filePath
                    )
                }
            }
        }

        Triple(
            DeletionOutcome.Completed(listOf(screenshot.id)),
            screenshot.uriString,
            screenshot.filePath
        )
    }

    /**
     * Permanently deletes one or more screenshots using Silent Storage Access or Play-Safe
     * MediaStore.createDeleteRequest().
     */
    suspend fun deletePermanently(
        context: Context,
        screenshots: List<ScreenshotEntity>
    ): DeletionOutcome = withContext(Dispatchers.IO) {
        if (screenshots.isEmpty()) return@withContext DeletionOutcome.Completed(emptyList())

        val internalFiles = mutableListOf<ScreenshotEntity>()
        val externalItems = mutableListOf<ScreenshotEntity>()

        for (item in screenshots) {
            val path = item.filePath
            val isAppOwned = path.startsWith(context.filesDir.absolutePath) || path.startsWith(context.cacheDir.absolutePath)
            if (isAppOwned) internalFiles.add(item) else externalItems.add(item)
        }

        internalFiles.forEach { item ->
            runCatching { File(item.filePath).delete() }
        }

        if (externalItems.isEmpty()) {
            return@withContext DeletionOutcome.Completed(screenshots.map { it.id })
        }

        if (hasSilentStorageAccess(context)) {
            externalItems.forEach { deleteExternalMediaSilently(context, it) }
            return@withContext DeletionOutcome.Completed(screenshots.map { it.id })
        }

        // Play-Safe Android 11+ batch confirmation
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val uris = externalItems.mapNotNull { item ->
                runCatching { Uri.parse(item.uriString) }.getOrNull()?.takeIf { it.scheme == "content" }
            }
            if (uris.isNotEmpty()) {
                val sender = runCatching {
                    MediaStore.createDeleteRequest(context.contentResolver, uris).intentSender
                }.getOrNull()
                if (sender != null) {
                    return@withContext DeletionOutcome.RequiresUserConfirmation(
                        intentSender = sender,
                        screenshotIds = externalItems.map { it.id },
                        operation = PendingMediaOperation.DELETE_PERMANENT
                    )
                }
            }
        }

        // Legacy API < 30 fallback
        externalItems.forEach { deleteExternalMediaSilently(context, it) }
        DeletionOutcome.Completed(screenshots.map { it.id })
    }

    fun deleteExternalMediaSilently(context: Context, screenshot: ScreenshotEntity): Boolean {
        var deleted = false
        if (screenshot.filePath.isNotBlank()) {
            val file = File(screenshot.filePath)
            if (file.exists() && file.delete()) {
                deleted = true
                MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), null, null)
            }
        }
        if (screenshot.uriString.isNotBlank()) {
            runCatching {
                val uri = Uri.parse(screenshot.uriString)
                if (uri.scheme == "content") {
                    val rows = context.contentResolver.delete(uri, null, null)
                    if (rows > 0) deleted = true
                }
            }
        }
        return deleted
    }

    fun copyScreenshotToFile(context: Context, screenshot: ScreenshotEntity, dest: File): Boolean {
        return runCatching {
            val sourceFile = File(screenshot.filePath)
            if (screenshot.filePath.isNotBlank() && sourceFile.exists() && sourceFile.canRead()) {
                FileInputStream(sourceFile).use { input ->
                    FileOutputStream(dest).use { output -> input.copyTo(output) }
                }
                return@runCatching true
            }
            if (screenshot.uriString.isNotBlank()) {
                val uri = Uri.parse(screenshot.uriString)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(dest).use { output -> input.copyTo(output) }
                }
                return@runCatching dest.exists() && dest.length() > 0L
            }
            false
        }.getOrDefault(false)
    }

    fun writeFileBackToScreenshotsGallery(
        context: Context,
        sourceFile: File,
        displayName: String
    ): Pair<String, String>? {
        return runCatching {
            val safeName = displayName.ifBlank { "AnyShot_${System.currentTimeMillis()}.png" }
            val mime = if (safeName.endsWith(".jpg", true) || safeName.endsWith(".jpeg", true)) {
                "image/jpeg"
            } else {
                "image/png"
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, safeName)
                    put(MediaStore.Images.Media.MIME_TYPE, mime)
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Screenshots")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return@runCatching null
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceFile).use { input -> input.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                context.contentResolver.update(uri, values, null, null)
                val outPath = File(
                    File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Screenshots"),
                    safeName
                ).absolutePath
                uri.toString() to outPath
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "Screenshots"
                ).apply { if (!exists()) mkdirs() }
                val dest = File(dir, safeName)
                sourceFile.copyTo(dest, overwrite = true)
                MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf(mime), null)
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dest)
                uri.toString() to dest.absolutePath
            }
        }.getOrNull()
    }
}
