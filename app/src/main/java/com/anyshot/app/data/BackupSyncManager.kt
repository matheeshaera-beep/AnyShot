package com.anyshot.app.data

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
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
 * 100% offline Private Vault (.nomedia), Merged PDF exporter, Local ZIP Backup/Restore,
 * and SAF Local Folder Sync (zero INTERNET permission required).
 */
object BackupSyncManager {

    /**
     * Moves a screenshot into the app-private .nomedia vault directory.
     */
    suspend fun moveToPrivateVault(
        context: Context,
        screenshot: ScreenshotEntity
    ): Pair<String, String>? = withContext(Dispatchers.IO) {
        val vaultDir = DeletionStrategy.getPrivateVaultDir(context)
        val safeName = "vault_${screenshot.id}_${screenshot.fileName.ifBlank { "shot.png" }}"
        val destFile = File(vaultDir, safeName)
        val copied = DeletionStrategy.copyScreenshotToFile(context, screenshot, destFile)
        if (!copied) return@withContext null

        if (DeletionStrategy.hasSilentStorageAccess(context)) {
            DeletionStrategy.deleteExternalMediaSilently(context, screenshot)
        }

        val providerUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            destFile
        ).toString()
        providerUri to destFile.absolutePath
    }

    /**
     * Restores a screenshot out of the private .nomedia vault back to Pictures/Screenshots.
     */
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

    /**
     * Merges multiple selected screenshots into a crisp multi-page PDF using Android PdfDocument.
     */
    suspend fun exportMergedPdf(
        context: Context,
        screenshots: List<ScreenshotEntity>
    ): Uri? = withContext(Dispatchers.IO) {
        if (screenshots.isEmpty()) return@withContext null
        val pdfDocument = PdfDocument()
        val pageWidth = 1080
        val pageHeight = 1920
        val bgPaint = Paint().apply { color = Color.WHITE }

        var pageCount = 0
        try {
            for (shot in screenshots) {
                val bmp = ThumbnailCache.loadFullBitmap(
                    context = context,
                    uriString = shot.uriString,
                    filePath = shot.filePath,
                    maxEdgePx = 1600
                ) ?: continue

                pageCount++
                val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageCount).create()
                val page = pdfDocument.startPage(pageInfo)
                val canvas: Canvas = page.canvas
                canvas.drawRect(0f, 0f, pageWidth.toFloat(), pageHeight.toFloat(), bgPaint)

                val margin = 48
                val availW = pageWidth - margin * 2
                val availH = pageHeight - margin * 2
                val scale = minOf(
                    availW.toFloat() / bmp.width.coerceAtLeast(1),
                    availH.toFloat() / bmp.height.coerceAtLeast(1)
                )
                val drawW = (bmp.width * scale).toInt()
                val drawH = (bmp.height * scale).toInt()
                val left = (pageWidth - drawW) / 2
                val top = (pageHeight - drawH) / 2
                canvas.drawBitmap(bmp, null, Rect(left, top, left + drawW, top + drawH), null)
                pdfDocument.finishPage(page)
                if (!bmp.isRecycled) bmp.recycle()
            }

            if (pageCount == 0) return@withContext null
            val outDir = File(context.cacheDir, "exports").apply { if (!exists()) mkdirs() }
            val pdfFile = File(outDir, "AnyShot_Export_${System.currentTimeMillis()}.pdf")
            FileOutputStream(pdfFile).use { fos -> pdfDocument.writeTo(fos) }

            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", pdfFile)
        } catch (_: Exception) {
            null
        } finally {
            pdfDocument.close()
        }
    }

    /**
     * Exports all KEPT screenshots + Room metadata JSON (collections, rules, OCR text, notes)
     * into a single offline ZIP archive selected via SAF.
     */
    suspend fun exportLocalZipBackup(
        context: Context,
        destUri: Uri,
        keptScreenshots: List<ScreenshotEntity>,
        collections: List<CollectionEntity>,
        appRules: List<AppRuleEntity>
    ): BackupResult = withContext(Dispatchers.IO) {
        try {
            val rootJson = JSONObject()
            rootJson.put("formatVersion", 1)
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
                                put("dHash", shot.dHash ?: JSONObject.NULL)
                            }
                        )
                    }

                    rootJson.put("screenshots", shotsArr)
                    zos.putNextEntry(ZipEntry("metadata.json"))
                    zos.write(rootJson.toString(2).toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
            } ?: return@withContext BackupResult(false, 0, "Could not open backup destination")

            tempDir.deleteRecursively()
            BackupResult(true, exportedImages, "Backed up $exportedImages kept shots + vault metadata")
        } catch (e: Exception) {
            BackupResult(false, 0, "Backup failed: ${e.localizedMessage ?: "unknown error"}")
        }
    }

    /**
     * Restores collections, app rules, and kept screenshots from a local AnyShot ZIP backup.
     */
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
            } ?: return@withContext BackupResult(false, 0, "Could not read backup archive")

            val json = JSONObject(metadataText ?: return@withContext BackupResult(false, 0, "Invalid AnyShot backup: missing metadata.json"))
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
                            note = if (obj.isNull("note")) null else obj.optString("note"),
                            dHash = if (obj.isNull("dHash")) null else obj.optLong("dHash")
                        )
                    )
                    restoredShots++
                }
            }

            BackupResult(true, restoredShots, "Restored $restoredShots screenshots and vault rules")
        } catch (e: Exception) {
            BackupResult(false, 0, "Restore failed: ${e.localizedMessage ?: "corrupt archive"}")
        } finally {
            extractDir.deleteRecursively()
        }
    }

    /**
     * Copies newly KEPT screenshots to a user-selected SAF folder (works offline with local storage,
     * SD cards, or external sync tools like Syncthing/Nextcloud without requiring INTERNET permission).
     */
    suspend fun syncKeptToSafFolder(
        context: Context,
        treeUriString: String,
        keptScreenshots: List<ScreenshotEntity>
    ): BackupResult = withContext(Dispatchers.IO) {
        if (treeUriString.isBlank()) {
            return@withContext BackupResult(false, 0, "No sync folder selected")
        }
        try {
            val treeUri = Uri.parse(treeUriString)
            val rootDir = DocumentFile.fromTreeUri(context, treeUri)
                ?: return@withContext BackupResult(false, 0, "Cannot access selected sync folder")

            val existingNames = rootDir.listFiles().mapNotNull { it.name }.toSet()
            val tempDir = File(context.cacheDir, "saf_sync").apply { if (!exists()) mkdirs() }
            var copiedCount = 0

            for (shot in keptScreenshots) {
                val safeName = shot.fileName.ifBlank { "AnyShot_${shot.id}.png" }
                if (safeName in existingNames) continue

                val staged = File(tempDir, safeName)
                if (!DeletionStrategy.copyScreenshotToFile(context, shot, staged)) continue

                val mime = if (safeName.endsWith(".jpg", true) || safeName.endsWith(".jpeg", true)) {
                    "image/jpeg"
                } else {
                    "image/png"
                }
                val docFile = rootDir.createFile(mime, safeName.substringBeforeLast("."))
                if (docFile != null) {
                    context.contentResolver.openOutputStream(docFile.uri)?.use { out ->
                        FileInputStream(staged).use { input -> input.copyTo(out) }
                    }
                    copiedCount++
                }
                staged.delete()
            }
            tempDir.deleteRecursively()
            BackupResult(
                success = true,
                count = copiedCount,
                message = if (copiedCount > 0) "Synced $copiedCount new screenshots to folder" else "Sync folder is already up to date"
            )
        } catch (e: Exception) {
            BackupResult(false, 0, "Folder sync failed: ${e.localizedMessage ?: "permission error"}")
        }
    }
}
