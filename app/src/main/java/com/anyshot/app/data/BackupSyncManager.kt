package com.anyshot.app.data

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.room.withTransaction
import com.anyshot.app.ScreenshotApplication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupResult(
    val success: Boolean,
    val count: Int,
    val message: String
)

data class PrivateVaultMoveResult(
    val providerUri: String,
    val internalPath: String,
    val originalDeletionOutcome: DeletionOutcome
)

/**
 * Local Private Vault storage and offline ZIP Backup/Restore with strict
 * canonical path confinement and zip-bomb resource limits.
 */
object BackupSyncManager {
    private val backupMutex = Mutex()

    internal const val MAX_RESTORE_ENTRIES = 5_000
    internal const val MAX_METADATA_BYTES = 10L * 1024 * 1024 // 10 MB
    internal const val MAX_ENTRY_BYTES = 50L * 1024 * 1024 // 50 MB per image
    internal const val MAX_TOTAL_RESTORE_BYTES = 512L * 1024 * 1024 // 512 MB total

    /**
     * Resolves [relativeName] strictly inside [baseDir] using canonical paths so
     * path traversal (`..`, leading `/`, symlink escapes) can never read or write outside [baseDir].
     */
    internal fun resolveConfinedFile(baseDir: File, relativeName: String): File {
        require(relativeName.isNotBlank()) { "Empty archive entry" }
        require(!relativeName.startsWith("/") && !relativeName.startsWith("\\")) {
            "Absolute archive path rejected"
        }
        val canonicalBase = baseDir.canonicalFile
        val target = File(canonicalBase, relativeName).canonicalFile
        require(target.path.startsWith(canonicalBase.path + File.separator)) {
            "Invalid archive entry"
        }
        return target
    }

    private fun copyBounded(
        input: InputStream,
        output: OutputStream,
        maxEntryBytes: Long,
        remainingTotalBytes: Long
    ): Long {
        val buffer = ByteArray(8192)
        var written = 0L
        val limit = minOf(maxEntryBytes, remainingTotalBytes)
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            written += read
            if (written > limit) {
                throw SecurityException("Archive exceeds safe size limit")
            }
            output.write(buffer, 0, read)
        }
        return written
    }

    suspend fun moveToPrivateVault(
        context: Context,
        screenshot: ScreenshotEntity
    ): PrivateVaultMoveResult? = withContext(Dispatchers.IO) {
        val vaultDir = DeletionStrategy.getPrivateVaultDir(context)
        val rawName = screenshot.fileName.substringAfterLast('/').substringAfterLast('\\').ifBlank { "shot.png" }
        val safeName = "vault_${screenshot.id}_$rawName"
        val destFile = resolveConfinedFile(vaultDir, safeName)
        val copied = DeletionStrategy.copyScreenshotToFile(context, screenshot, destFile)
        if (!copied) return@withContext null

        val originalOutcome = DeletionStrategy.requestDeleteExternalOriginal(context, screenshot)
        val providerUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            destFile
        ).toString()

        PrivateVaultMoveResult(
            providerUri = providerUri,
            internalPath = destFile.absolutePath,
            originalDeletionOutcome = originalOutcome
        )
    }

    suspend fun removeFromPrivateVault(
        context: Context,
        screenshot: ScreenshotEntity
    ): Pair<String, String>? = withContext(Dispatchers.IO) {
        val source = File(screenshot.filePath)
        if (!source.exists()) return@withContext null
        val restored = DeletionStrategy.writeFileBackToScreenshotsGallery(
            context = context,
            sourceFile = source,
            displayName = screenshot.fileName
        ) ?: return@withContext null
        runCatching { source.delete() }
        restored
    }

    suspend fun exportLocalZipBackup(
        context: Context,
        destUri: Uri,
        keptScreenshots: List<ScreenshotEntity>,
        collections: List<CollectionEntity>,
        appRules: List<AppRuleEntity>
    ): BackupResult = withContext(Dispatchers.IO) {
        backupMutex.withLock {
        val tempDir = File(context.cacheDir, "zip_stage_${System.nanoTime()}").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }
        try {
            val rootJson = JSONObject()
            rootJson.put("formatVersion", 2)
            rootJson.put("exportedAtMillis", System.currentTimeMillis())

            val colArr = JSONArray()
            collections.forEach { col ->
                colArr.put(
                    JSONObject().apply {
                        put("id", col.id)
                        put("name", col.name)
                        put("iconName", col.iconName)
                        put("colorToken", col.colorToken)
                    }
                )
            }
            rootJson.put("collections", colArr)

            val ruleArr = JSONArray()
            appRules.forEach { rule ->
                ruleArr.put(
                    JSONObject().apply {
                        put("packageName", rule.packageName)
                        put("appLabel", rule.appLabel)
                        put("actionMode", rule.actionMode)
                        put("customTimerMillis", rule.customTimerMillis)
                        put("collectionId", rule.collectionId ?: JSONObject.NULL)
                        put("suppressHud", rule.suppressHud)
                    }
                )
            }
            rootJson.put("appRules", ruleArr)

            val shotsArr = JSONArray()
            var exportedImages = 0
            context.contentResolver.openOutputStream(destUri)?.use { os ->
                ZipOutputStream(BufferedOutputStream(os)).use { zos ->
                    keptScreenshots.forEachIndexed { idx, shot ->
                        val cleanLeaf = shot.fileName
                            .substringAfterLast('/')
                            .substringAfterLast('\\')
                            .ifBlank { "shot_$idx.png" }
                        val entryFileName = "${idx}_$cleanLeaf"
                        val staged = resolveConfinedFile(tempDir, entryFileName)
                        val copied = DeletionStrategy.copyScreenshotToFile(context, shot, staged)
                        if (copied && staged.exists()) {
                            zos.putNextEntry(ZipEntry("images/$entryFileName"))
                            FileInputStream(staged).use { fis -> fis.copyTo(zos) }
                            zos.closeEntry()
                            exportedImages++
                            staged.delete()
                        }

                        shotsArr.put(
                            JSONObject().apply {
                                put("entryFileName", entryFileName)
                                put("fileName", cleanLeaf)
                                put("capturedTime", shot.capturedTime)
                                put("fileSizeBytes", shot.fileSizeBytes)
                                put("ocrText", shot.ocrText ?: JSONObject.NULL)
                                put("sourcePackage", shot.sourcePackage ?: JSONObject.NULL)
                                put("sourceAppLabel", shot.sourceAppLabel ?: JSONObject.NULL)
                                put("collectionId", shot.collectionId ?: JSONObject.NULL)
                                put("note", shot.note ?: JSONObject.NULL)
                            }
                        )
                    }

                    rootJson.put("screenshots", shotsArr)
                    zos.putNextEntry(ZipEntry("metadata.json"))
                    zos.write(rootJson.toString(2).toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
            } ?: return@withContext BackupResult(false, 0, "Could not save backup to that location")

            BackupResult(true, exportedImages, "Backed up $exportedImages kept screenshots")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            BackupResult(false, 0, "Backup couldn't be created right now")
        } finally {
            tempDir.deleteRecursively()
        }
        }
    }

    suspend fun restoreLocalZipBackup(
        context: Context,
        sourceUri: Uri,
        repository: ScreenshotRepository
    ): BackupResult = withContext(Dispatchers.IO) {
        val stream = context.contentResolver.openInputStream(sourceUri)
            ?: return@withContext BackupResult(false, 0, "Couldn't open that backup file")
        stream.use { restoreFromInputStream(context, it, repository) }
    }

    internal suspend fun restoreFromInputStream(
        context: Context,
        input: InputStream,
        repository: ScreenshotRepository,
        maxEntries: Int = MAX_RESTORE_ENTRIES,
        maxEntryBytes: Long = MAX_ENTRY_BYTES,
        maxTotalBytes: Long = MAX_TOTAL_RESTORE_BYTES,
        galleryWriter: (File, String) -> Pair<String, String>? = { file, name ->
            DeletionStrategy.writeFileBackToScreenshotsGallery(context, file, name)
        },
        database: AppDatabase? = (context.applicationContext as? ScreenshotApplication)?.database
    ): BackupResult = withContext(Dispatchers.IO) {
        backupMutex.withLock {
        val extractDir = File(context.cacheDir, "zip_restore_${System.nanoTime()}").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }
        try {
            var metadataText: String? = null
            var entryCount = 0
            var totalUncompressedBytes = 0L

            ZipInputStream(BufferedInputStream(input)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    entryCount++
                    if (entryCount > maxEntries) {
                        throw SecurityException("Archive contains too many entries")
                    }

                    val name = entry.name
                    if (!entry.isDirectory) {
                        val remaining = maxTotalBytes - totalUncompressedBytes
                        if (name == "metadata.json") {
                            val baos = ByteArrayOutputStream()
                            val bytes = copyBounded(
                                input = zis,
                                output = baos,
                                maxEntryBytes = minOf(MAX_METADATA_BYTES, maxEntryBytes),
                                remainingTotalBytes = remaining
                            )
                            totalUncompressedBytes += bytes
                            metadataText = baos.toString(Charsets.UTF_8.name())
                        } else if (name.startsWith("images/")) {
                            val relName = name.removePrefix("images/")
                            val outFile = resolveConfinedFile(extractDir, relName)
                            outFile.parentFile?.mkdirs()
                            val bytes = FileOutputStream(outFile).use { fos ->
                                copyBounded(
                                    input = zis,
                                    output = fos,
                                    maxEntryBytes = maxEntryBytes,
                                    remainingTotalBytes = remaining
                                )
                            }
                            totalUncompressedBytes += bytes
                        } else {
                            // Still validate non-image entry names so traversal entries are rejected outright
                            resolveConfinedFile(extractDir, name)
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            val json = JSONObject(
                metadataText ?: return@withLock BackupResult(false, 0, "That file isn't a valid AnyShot backup")
            )

            // Pre-validate all screenshot entry paths before mutating Room or MediaStore
            data class ValidatedShot(val obj: JSONObject, val imgFile: File, val displayName: String)
            val validatedShots = mutableListOf<ValidatedShot>()
            val shotsArr = json.optJSONArray("screenshots")
            if (shotsArr != null) {
                for (i in 0 until shotsArr.length()) {
                    val obj = shotsArr.getJSONObject(i)
                    val entryName = obj.optString("entryFileName")
                    val imgFile = resolveConfinedFile(extractDir, entryName)
                    if (!imgFile.exists() || !imgFile.isFile) continue
                    val displayName = obj.optString("fileName", imgFile.name)
                        .substringAfterLast('/')
                        .substringAfterLast('\\')
                        .ifBlank { imgFile.name }
                    validatedShots.add(ValidatedShot(obj, imgFile, displayName))
                }
            }

            // Write validated images to Gallery before committing Room transaction
            val writtenShots = validatedShots.mapNotNull { item ->
                val restored = galleryWriter(item.imgFile, item.displayName) ?: return@mapNotNull null
                item to restored
            }

            var restoredShots = 0
            suspend fun commitToDatabase() {
                val collectionIdMap = mutableMapOf<Long, Long>()

                val colArr = json.optJSONArray("collections")
                if (colArr != null) {
                    val existing = repository.getAllCollectionsList().associateBy { it.name.lowercase() }
                    for (i in 0 until colArr.length()) {
                        val obj = colArr.getJSONObject(i)
                        val oldId = obj.optLong("id", -1L)
                        val name = obj.optString("name").ifBlank { continue }
                        val match = existing[name.lowercase()]
                        val newId = match?.id ?: repository.insertCollection(
                            CollectionEntity(
                                name = name,
                                iconName = obj.optString("iconName", "folder"),
                                colorToken = obj.optString("colorToken", "primary")
                            )
                        )
                        if (oldId > 0L) collectionIdMap[oldId] = newId
                    }
                }

                val ruleArr = json.optJSONArray("appRules")
                if (ruleArr != null) {
                    for (i in 0 until ruleArr.length()) {
                        val obj = ruleArr.getJSONObject(i)
                        val pkg = obj.optString("packageName").ifBlank { continue }
                        val mappedCol = if (obj.isNull("collectionId")) null else collectionIdMap[obj.optLong("collectionId")]
                        repository.upsertAppRule(
                            AppRuleEntity(
                                packageName = pkg,
                                appLabel = obj.optString("appLabel", pkg),
                                actionMode = obj.optString("actionMode", AppRuleActionMode.DEFAULT),
                                customTimerMillis = obj.optLong("customTimerMillis", -1L),
                                collectionId = mappedCol,
                                suppressHud = obj.optBoolean("suppressHud", false)
                            )
                        )
                    }
                }

                for ((item, restored) in writtenShots) {
                    val obj = item.obj
                    val mappedCol = if (obj.isNull("collectionId")) null else collectionIdMap[obj.optLong("collectionId")]
                    val insertedId = repository.insertScreenshot(
                        ScreenshotEntity(
                            uriString = restored.first,
                            filePath = restored.second,
                            fileName = item.displayName,
                            capturedTime = obj.optLong("capturedTime", System.currentTimeMillis()),
                            deletionTime = -1L,
                            status = "KEPT",
                            fileSizeBytes = obj.optLong("fileSizeBytes", item.imgFile.length()),
                            ocrText = if (obj.isNull("ocrText")) null else obj.optString("ocrText"),
                            sourcePackage = if (obj.isNull("sourcePackage")) null else obj.optString("sourcePackage"),
                            sourceAppLabel = if (obj.isNull("sourceAppLabel")) null else obj.optString("sourceAppLabel"),
                            collectionId = mappedCol,
                            note = if (obj.isNull("note")) null else obj.optString("note")
                        )
                    )
                    if (insertedId > 0L) {
                        restoredShots++
                    }
                }
            }

            if (database != null) {
                database.withTransaction { commitToDatabase() }
            } else {
                commitToDatabase()
            }

            BackupResult(true, restoredShots, "Restored $restoredShots screenshots and rules")
        } catch (e: CancellationException) {
            throw e
        } catch (_: SecurityException) {
            BackupResult(false, 0, "Backup archive failed safety verification")
        } catch (_: IllegalArgumentException) {
            BackupResult(false, 0, "Backup archive contains invalid file paths")
        } catch (_: Exception) {
            BackupResult(false, 0, "Couldn't restore from that archive")
        } finally {
            extractDir.deleteRecursively()
        }
        }
    }
}
