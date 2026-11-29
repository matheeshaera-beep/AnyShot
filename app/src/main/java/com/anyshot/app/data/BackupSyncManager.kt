package com.anyshot.app.data

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupResult(
    val success: Boolean,
    val count: Int,
    val message: String
)

/**
 * Local Private Vault storage and offline ZIP Backup/Restore.
 */
object BackupSyncManager {

    suspend fun moveToPrivateVault(
        context: Context,
        screenshot: ScreenshotEntity
    ): Pair<String, String>? = withContext(Dispatchers.IO) {
        val vaultDir = DeletionStrategy.getPrivateVaultDir(context)
        val safeName = "vault_${screenshot.id}_${screenshot.fileName.ifBlank { "shot.png" }}"
        val destFile = File(vaultDir, safeName)
        val copied = DeletionStrategy.copyScreenshotToFile(context, screenshot, destFile)
        if (!copied) return@withContext null

        if (DeletionStrategy.hasLegacyDirectStorageAccess(context)) {
            DeletionStrategy.deleteExternalMediaDirectly(context, screenshot)
        }

        val providerUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            destFile
        ).toString()
        providerUri to destFile.absolutePath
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
            val tempDir = File(context.cacheDir, "zip_stage").apply {
                if (exists()) deleteRecursively()
                mkdirs()
            }

            var exportedImages = 0
            context.contentResolver.openOutputStream(destUri)?.use { os ->
                ZipOutputStream(BufferedOutputStream(os)).use { zos ->
                    keptScreenshots.forEachIndexed { idx, shot ->
                        val entryFileName = "${idx}_${shot.fileName.ifBlank { "shot_$idx.png" }}"
                        val staged = File(tempDir, entryFileName)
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
                                put("fileName", shot.fileName)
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

            tempDir.deleteRecursively()
            BackupResult(true, exportedImages, "Backed up $exportedImages kept screenshots")
        } catch (_: Exception) {
            BackupResult(false, 0, "Backup couldn't be created right now")
        }
    }

    suspend fun restoreLocalZipBackup(
        context: Context,
        sourceUri: Uri,
        repository: ScreenshotRepository
    ): BackupResult = withContext(Dispatchers.IO) {
        val extractDir = File(context.cacheDir, "zip_restore").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }
        try {
            var metadataText: String? = null
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                ZipInputStream(BufferedInputStream(input)).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val name = entry.name
                        if (!name.contains("..")) {
                            if (name == "metadata.json") {
                                metadataText = zis.readBytes().toString(Charsets.UTF_8)
                            } else if (name.startsWith("images/") && !entry.isDirectory) {
                                val outFile = File(extractDir, name.removePrefix("images/"))
                                outFile.parentFile?.mkdirs()
                                FileOutputStream(outFile).use { fos -> zis.copyTo(fos) }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            } ?: return@withContext BackupResult(false, 0, "Couldn't open that backup file")

            val json = JSONObject(metadataText ?: return@withContext BackupResult(false, 0, "That file isn't a valid AnyShot backup"))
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

            var restoredShots = 0
            val shotsArr = json.optJSONArray("screenshots")
            if (shotsArr != null) {
                for (i in 0 until shotsArr.length()) {
                    val obj = shotsArr.getJSONObject(i)
                    val entryName = obj.optString("entryFileName")
                    val imgFile = File(extractDir, entryName)
                    if (!imgFile.exists()) continue

                    val restored = DeletionStrategy.writeFileBackToScreenshotsGallery(
                        context = context,
                        sourceFile = imgFile,
                        displayName = obj.optString("fileName", imgFile.name)
                    ) ?: continue

                    val mappedCol = if (obj.isNull("collectionId")) null else collectionIdMap[obj.optLong("collectionId")]
                    repository.insertScreenshot(
                        ScreenshotEntity(
                            uriString = restored.first,
                            filePath = restored.second,
                            fileName = obj.optString("fileName", imgFile.name),
                            capturedTime = obj.optLong("capturedTime", System.currentTimeMillis()),
                            deletionTime = -1L,
                            status = "KEPT",
                            fileSizeBytes = obj.optLong("fileSizeBytes", imgFile.length()),
                            ocrText = if (obj.isNull("ocrText")) null else obj.optString("ocrText"),
                            sourcePackage = if (obj.isNull("sourcePackage")) null else obj.optString("sourcePackage"),
                            sourceAppLabel = if (obj.isNull("sourceAppLabel")) null else obj.optString("sourceAppLabel"),
                            collectionId = mappedCol,
                            note = if (obj.isNull("note")) null else obj.optString("note")
                        )
                    )
                    restoredShots++
                }
            }

            BackupResult(true, restoredShots, "Restored $restoredShots screenshots and rules")
        } catch (_: Exception) {
            BackupResult(false, 0, "Couldn't restore from that archive")
        } finally {
            extractDir.deleteRecursively()
        }
    }
}
