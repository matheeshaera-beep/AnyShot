package com.anyshot.app.data

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import com.anyshot.app.service.ScreenshotDetector
import com.anyshot.rust.PrivilegeBridge

sealed class DeletionOutcome {
    data class Completed(val affectedIds: List<Long>) : DeletionOutcome()
    data class RequiresUserConfirmation(
        val intentSender: IntentSender,
        val screenshotIds: List<Long>,
        val operation: PendingMediaOperation,
        val alreadyCompletedIds: List<Long> = emptyList()
    ) : DeletionOutcome()
    data class Failed(val message: String) : DeletionOutcome()
}

enum class PendingMediaOperation {
    TRASH,
    RESTORE,
    DELETE_PERMANENT,
    DELETE_ORIGINAL_AFTER_VAULT
}

/**
 * Play-safe scoped storage deletion and trash management:
 * - Android 11+ (API 30+): MediaStore.createTrashRequest() / MediaStore.createDeleteRequest()
 * - Android 7-10 (API 24-29): Direct file / MediaStore operations with WRITE_EXTERNAL_STORAGE
 * - Private Vault files: App-owned internal storage deleted directly without prompts.
 */
object DeletionStrategy {

    fun hasLegacyDirectStorageAccess(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Environment.isExternalStorageManager() ||
                PrivilegeBridge.isShizukuEnabledAndActive(context) ||
                PrivilegeBridge.isRootEnabledAndAvailable(context)
        }
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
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

    suspend fun stageToSoftTrash(
        context: Context,
        screenshot: ScreenshotEntity
    ): Pair<DeletionOutcome, String?> = withContext(Dispatchers.IO) {
        if (screenshot.isPrivateVault) {
            val file = File(screenshot.filePath)
            if (!file.exists()) {
                return@withContext DeletionOutcome.Failed("Private screenshot file is missing") to null
            }
            val dest = File(getTrashStagingDir(context), "${screenshot.id}_${screenshot.fileName.ifBlank { "shot.png" }}")
            val copied = runCatching { file.copyTo(dest, overwrite = true); true }.getOrDefault(false)
            if (!copied || !dest.exists()) {
                return@withContext DeletionOutcome.Failed("Could not move private screenshot to trash") to null
            }
            runCatching { file.delete() }
            return@withContext DeletionOutcome.Completed(listOf(screenshot.id)) to dest.absolutePath
        }

        if (hasLegacyDirectStorageAccess(context)) {
            val dest = File(getTrashStagingDir(context), "${screenshot.id}_${screenshot.fileName.ifBlank { "shot.png" }}")
            val copied = copyScreenshotToFile(context, screenshot, dest)
            if (copied) {
                if (!deleteExternalMediaDirectly(context, screenshot)) {
                    dest.delete()
                    return@withContext DeletionOutcome.Failed("Could not remove the original screenshot") to null
                }
                return@withContext DeletionOutcome.Completed(listOf(screenshot.id)) to dest.absolutePath
            }
            return@withContext DeletionOutcome.Failed("Could not move screenshot to trash") to null
        }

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

        DeletionOutcome.Failed("Could not move screenshot to trash") to null
    }

    suspend fun stageMultipleToSoftTrash(
        context: Context,
        screenshots: List<ScreenshotEntity>
    ): Pair<DeletionOutcome, Map<Long, String>> = withContext(Dispatchers.IO) {
        if (screenshots.isEmpty()) return@withContext DeletionOutcome.Completed(emptyList()) to emptyMap()

        val completedPaths = mutableMapOf<Long, String>()
        val externalPromptItems = mutableListOf<ScreenshotEntity>()
        var anyFailed = false

        for (shot in screenshots) {
            if (shot.isPrivateVault || hasLegacyDirectStorageAccess(context) || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                val (res, updatedPath) = stageToSoftTrash(context, shot)
                if (res is DeletionOutcome.Completed) {
                    completedPaths[shot.id] = updatedPath ?: shot.filePath
                } else {
                    anyFailed = true
                }
            } else {
                externalPromptItems.add(shot)
            }
        }

        if (externalPromptItems.isNotEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val promptPairs = externalPromptItems.mapNotNull { item ->
                runCatching { Uri.parse(item.uriString) }.getOrNull()
                    ?.takeIf { it.scheme == "content" }
                    ?.let { uri -> item to uri }
            }
            if (promptPairs.isNotEmpty()) {
                val intentSender = runCatching {
                    MediaStore.createTrashRequest(context.contentResolver, promptPairs.map { it.second }, true).intentSender
                }.getOrNull()
                if (intentSender != null) {
                    return@withContext DeletionOutcome.RequiresUserConfirmation(
                        intentSender = intentSender,
                        screenshotIds = promptPairs.map { it.first.id },
                        operation = PendingMediaOperation.TRASH,
                        alreadyCompletedIds = completedPaths.keys.toList()
                    ) to completedPaths
                }
            }
            return@withContext DeletionOutcome.Failed("Could not request trash confirmation for selected screenshots") to completedPaths
        }

        if (completedPaths.isEmpty() && anyFailed) {
            return@withContext DeletionOutcome.Failed("Could not move screenshots to trash") to completedPaths
        }
        DeletionOutcome.Completed(completedPaths.keys.toList()) to completedPaths
    }

    suspend fun restoreFromSoftTrash(
        context: Context,
        screenshot: ScreenshotEntity
    ): Triple<DeletionOutcome, String, String> = withContext(Dispatchers.IO) {
        val stagedFile = File(screenshot.filePath)
        val trashDir = getTrashStagingDir(context)
        if (stagedFile.exists() && stagedFile.parentFile?.absolutePath == trashDir.absolutePath) {
            if (screenshot.isPrivateVault) {
                val vaultDir = getPrivateVaultDir(context)
                val safeName = screenshot.fileName.ifBlank { "private_${screenshot.id}.png" }
                val dest = File(vaultDir, "${screenshot.id}_$safeName")
                val copied = runCatching { stagedFile.copyTo(dest, overwrite = true); true }.getOrDefault(false)
                if (copied && dest.exists()) {
                    runCatching { stagedFile.delete() }
                    val providerUri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        dest
                    ).toString()
                    return@withContext Triple(
                        DeletionOutcome.Completed(listOf(screenshot.id)),
                        providerUri,
                        dest.absolutePath
                    )
                }
                return@withContext Triple(
                    DeletionOutcome.Failed("Could not restore screenshot to Private Vault"),
                    screenshot.uriString,
                    screenshot.filePath
                )
            }
            val restored = writeFileBackToScreenshotsGallery(context, stagedFile, screenshot.fileName)
            if (restored != null) {
                runCatching { stagedFile.delete() }
                return@withContext Triple(
                    DeletionOutcome.Completed(listOf(screenshot.id)),
                    restored.first,
                    restored.second
                )
            }
            return@withContext Triple(
                DeletionOutcome.Failed("Could not restore screenshot to gallery"),
                screenshot.uriString,
                screenshot.filePath
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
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
            DeletionOutcome.Failed("Could not restore screenshot from trash"),
            screenshot.uriString,
            screenshot.filePath
        )
    }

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

        val deletedInternalIds = mutableListOf<Long>()
        internalFiles.forEach { item ->
            val file = File(item.filePath)
            if (!file.exists() || runCatching { file.delete() }.getOrDefault(false)) {
                deletedInternalIds.add(item.id)
            }
        }

        if (externalItems.isEmpty()) {
            return@withContext if (deletedInternalIds.isNotEmpty() || internalFiles.isEmpty()) {
                DeletionOutcome.Completed(deletedInternalIds)
            } else {
                DeletionOutcome.Failed("Could not delete internal files")
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            val deletedExternalIds = mutableListOf<Long>()
            val remainingExternal = mutableListOf<ScreenshotEntity>()
            val canUsePrivilege = PrivilegeBridge.isShizukuEnabledAndActive(context) ||
                PrivilegeBridge.isRootEnabledAndAvailable(context)

            for (item in externalItems) {
                val rowPresent = isMediaStoreRowPresent(context, item.uriString)
                val fileExists = item.filePath.isNotBlank() && File(item.filePath).exists()
                if (!rowPresent && !fileExists) {
                    deletedExternalIds.add(item.id)
                } else if (canUsePrivilege &&
                    fileExists &&
                    PrivilegeBridge.deleteFileSilently(context, item.filePath)
                ) {
                    cleanupMediaStoreAfterPrivilegedDelete(context, item)
                    deletedExternalIds.add(item.id)
                } else {
                    remainingExternal.add(item)
                }
            }

            if (remainingExternal.isEmpty()) {
                return@withContext DeletionOutcome.Completed(deletedInternalIds + deletedExternalIds)
            }

            val promptPairs = remainingExternal.mapNotNull { item ->
                runCatching { Uri.parse(item.uriString) }.getOrNull()
                    ?.takeIf { it.scheme == "content" }
                    ?.let { uri -> item to uri }
            }
            if (promptPairs.isNotEmpty()) {
                val sender = runCatching {
                    MediaStore.createDeleteRequest(context.contentResolver, promptPairs.map { it.second }).intentSender
                }.getOrNull()
                if (sender != null) {
                    return@withContext DeletionOutcome.RequiresUserConfirmation(
                        intentSender = sender,
                        screenshotIds = promptPairs.map { it.first.id },
                        operation = PendingMediaOperation.DELETE_PERMANENT,
                        alreadyCompletedIds = deletedInternalIds + deletedExternalIds
                    )
                }
            }
            val allCompleted = deletedInternalIds + deletedExternalIds
            return@withContext if (allCompleted.isNotEmpty()) {
                DeletionOutcome.Completed(allCompleted)
            } else {
                DeletionOutcome.Failed("Permission required to delete screenshot")
            }
        }

        val deletedExternalIds = mutableListOf<Long>()
        externalItems.forEach { item ->
            val missingOnDisk = item.filePath.isNotBlank() && !File(item.filePath).exists()
            if (deleteExternalMediaDirectly(context, item) || missingOnDisk) {
                deletedExternalIds.add(item.id)
            }
        }
        val allCompleted = deletedInternalIds + deletedExternalIds
        if (allCompleted.isEmpty()) {
            DeletionOutcome.Failed("Could not delete screenshot")
        } else {
            DeletionOutcome.Completed(allCompleted)
        }
    }

    /**
     * Removes the original public gallery screenshot after it has been copied into the Private Vault.
     * On Android 11+ without MANAGE_EXTERNAL_STORAGE, returns a MediaStore delete confirmation prompt
     * so the original does not silently stay visible in the public Gallery.
     */
    suspend fun requestDeleteExternalOriginal(
        context: Context,
        screenshot: ScreenshotEntity
    ): DeletionOutcome = withContext(Dispatchers.IO) {
        if (hasLegacyDirectStorageAccess(context)) {
            return@withContext if (deleteExternalMediaDirectly(context, screenshot)) {
                DeletionOutcome.Completed(listOf(screenshot.id))
            } else {
                DeletionOutcome.Failed("Copied to Private Vault, but original remains in Gallery")
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val uri = runCatching { Uri.parse(screenshot.uriString) }.getOrNull()
            if (uri != null && uri.scheme == "content") {
                val sender = runCatching {
                    MediaStore.createDeleteRequest(context.contentResolver, listOf(uri)).intentSender
                }.getOrNull()
                if (sender != null) {
                    return@withContext DeletionOutcome.RequiresUserConfirmation(
                        intentSender = sender,
                        screenshotIds = listOf(screenshot.id),
                        operation = PendingMediaOperation.DELETE_ORIGINAL_AFTER_VAULT
                    )
                }
            }
        }

        DeletionOutcome.Failed("Copied to Private Vault, but original could not be removed from Gallery")
    }

    private fun isMediaStoreRowPresent(context: Context, uriString: String): Boolean {
        if (uriString.isBlank()) return false
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return false
        if (uri.scheme != "content") return false
        return runCatching {
            val cursor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val args = Bundle().apply {
                    putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
                }
                context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), args, null)
            } else {
                context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)
            }
            cursor?.use { it.moveToFirst() } ?: false
        }.getOrDefault(false)
    }

    private fun cleanupMediaStoreAfterPrivilegedDelete(context: Context, item: ScreenshotEntity) {
        if (item.uriString.isNotBlank()) {
            runCatching {
                val uri = Uri.parse(item.uriString)
                if (uri.scheme == "content") {
                    context.contentResolver.delete(uri, null, null)
                }
            }
        }
        if (item.filePath.isNotBlank()) {
            runCatching {
                MediaScannerConnection.scanFile(context, arrayOf(item.filePath), null, null)
            }
        }
    }

    fun deleteExternalMediaDirectly(context: Context, screenshot: ScreenshotEntity): Boolean {
        var deleted = false
        var existedOnDisk = false
        if (screenshot.filePath.isNotBlank()) {
            val file = File(screenshot.filePath)
            existedOnDisk = file.exists()
            if (existedOnDisk) {
                val removed = runCatching { file.delete() }.getOrDefault(false) ||
                    PrivilegeBridge.deleteFileSilently(context, screenshot.filePath)
                if (removed || !file.exists()) {
                    deleted = true
                    MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), null, null)
                }
            } else {
                // File is already absent on disk — treat as cleanly deleted so no spurious error occurs
                deleted = true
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
                ScreenshotDetector.markUriProcessed(uri.toString())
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
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dest)
                ScreenshotDetector.markUriProcessed(uri.toString())
                MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf(mime), null)
                uri.toString() to dest.absolutePath
            }
        }.getOrNull()
    }
}
