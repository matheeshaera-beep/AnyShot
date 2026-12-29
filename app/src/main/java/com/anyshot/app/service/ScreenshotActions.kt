package com.anyshot.app.service

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.os.Bundle
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.anyshot.app.data.DeletionStrategy
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.ui.editor.EditorActivity
import com.anyshot.rust.AnyShotNative
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Pure offline share, EXIF/chunk-stripping, sensitive-aware clipboard, editor launch, and viewer utilities.
 * Disk I/O, EXIF scrubbing, and PNG encoding run exclusively on Dispatchers.IO.
 */
object ScreenshotActions {

    private val EXIF_TAGS_TO_STRIP = listOf(
        ExifInterface.TAG_DATETIME,
        ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_DATETIME_ORIGINAL,
        ExifInterface.TAG_GPS_ALTITUDE,
        ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_GPS_LATITUDE,
        ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE,
        ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_PROCESSING_METHOD,
        ExifInterface.TAG_GPS_TIMESTAMP,
        ExifInterface.TAG_MAKE,
        ExifInterface.TAG_MODEL,
        ExifInterface.TAG_SOFTWARE,
        ExifInterface.TAG_USER_COMMENT,
        ExifInterface.TAG_IMAGE_DESCRIPTION,
        ExifInterface.TAG_ARTIST,
        ExifInterface.TAG_COPYRIGHT
    )

    fun resolveShareableUri(
        context: Context,
        screenshot: ScreenshotEntity,
        stripExif: Boolean = true
    ): Uri? {
        if (stripExif) {
            val sanitized = createSanitizedShareCopy(context, screenshot)
            if (sanitized != null) return sanitized
        }
        if (screenshot.filePath.isNotBlank()) {
            val file = File(screenshot.filePath)
            if (file.exists() && file.canRead()) {
                runCatching {
                    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                }
            }
        }
        if (screenshot.uriString.isNotBlank()) {
            return runCatching { Uri.parse(screenshot.uriString) }.getOrNull()
        }
        return null
    }

    private fun createSanitizedShareCopy(context: Context, screenshot: ScreenshotEntity): Uri? {
        return runCatching {
            val shareDir = File(context.cacheDir, "sanitized_share").apply { if (!exists()) mkdirs() }
            // Keep cache tidy (max 15 recent share copies)
            shareDir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(15)?.forEach { it.delete() }

            val ext = screenshot.fileName.substringAfterLast('.', "png").lowercase().takeIf {
                it in setOf("png", "jpg", "jpeg", "webp")
            } ?: "png"
            val dest = File(shareDir, "anyshot_share_${System.currentTimeMillis()}_${screenshot.id}.$ext")
            if (!DeletionStrategy.copyScreenshotToFile(context, screenshot, dest)) return@runCatching null

            // Strip metadata without pixel re-encoding whenever native JPEG/PNG strippers are available.
            val exifOk = when (ext) {
                "png" -> {
                    runCatching {
                        val rawBytes = dest.readBytes()
                        val cleanBytes = AnyShotNative.safeStripPngMetadata(rawBytes)
                        if (cleanBytes != null && cleanBytes.size >= 8) {
                            dest.writeBytes(cleanBytes)
                            true
                        } else false
                    }.getOrDefault(false)
                }
                "jpg", "jpeg" -> {
                    val nativeStripped = if (AnyShotNative.isLoaded) {
                        runCatching {
                            val rawBytes = dest.readBytes()
                            val cleanBytes = AnyShotNative.stripJpegExif(rawBytes)
                            if (cleanBytes != null && cleanBytes.size >= 4) {
                                dest.writeBytes(cleanBytes)
                                true
                            } else false
                        }.getOrDefault(false)
                    } else false

                    nativeStripped || runCatching {
                        val exif = ExifInterface(dest.absolutePath)
                        EXIF_TAGS_TO_STRIP.forEach { tag -> exif.setAttribute(tag, null) }
                        exif.saveAttributes()
                        true
                    }.getOrDefault(false)
                }
                else -> false
            }

            if (!exifOk) {
                reencodeCleanPixels(dest, ext)
            }

            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dest)
        }.getOrNull()
    }

    private fun reencodeCleanPixels(file: File, ext: String) {
        val bitmap = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull() ?: return
        try {
            val format = when (ext) {
                "jpg", "jpeg" -> Bitmap.CompressFormat.JPEG
                else -> Bitmap.CompressFormat.PNG
            }
            val quality = if (format == Bitmap.CompressFormat.JPEG) 95 else 100
            FileOutputStream(file).use { fos ->
                bitmap.compress(format, quality, fos)
            }
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    suspend fun shareScreenshot(
        context: Context,
        screenshot: ScreenshotEntity,
        stripExif: Boolean = true
    ): Boolean {
        val uri = withContext(Dispatchers.IO) {
            resolveShareableUri(context, screenshot, stripExif)
        }
        return withContext(Dispatchers.Main) {
            if (uri == null) {
                Toast.makeText(context, "Screenshot file unavailable", Toast.LENGTH_SHORT).show()
                return@withContext false
            }
            shareUri(context, uri, "image/*", "Share screenshot")
        }
    }

    suspend fun shareMultipleScreenshots(
        context: Context,
        screenshots: List<ScreenshotEntity>,
        stripExif: Boolean = true
    ): Boolean {
        val uris = withContext(Dispatchers.IO) {
            ArrayList(screenshots.mapNotNull { resolveShareableUri(context, it, stripExif) })
        }
        if (uris.isEmpty()) return false
        return withContext(Dispatchers.Main) {
            val clip = ClipData.newUri(context.contentResolver, "AnyShot", uris.first()).apply {
                for (i in 1 until uris.size) {
                    addItem(ClipData.Item(uris[i]))
                }
            }
            val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "image/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = clip
            }
            val chooser = Intent.createChooser(intent, "Share ${uris.size} screenshots").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startChooserFromAnywhere(context, chooser)
        }
    }

    suspend fun shareBitmap(
        context: Context,
        bitmap: Bitmap,
        fileNamePrefix: String = "AnyShot_Export"
    ): Boolean {
        val uri = withContext(Dispatchers.IO) {
            runCatching {
                val outDir = File(context.cacheDir, "sanitized_share").apply { if (!exists()) mkdirs() }
                val file = File(outDir, "${fileNamePrefix}_${System.currentTimeMillis()}.png")
                FileOutputStream(file).use { fos ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
                }
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }.getOrNull()
        } ?: return false
        return withContext(Dispatchers.Main) {
            shareUri(context, uri, "image/png", "Share image")
        }
    }

    private fun balAllowedBundle(): Bundle? {
        if (Build.VERSION.SDK_INT >= 34) {
            return runCatching {
                ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                    .toBundle()
            }.getOrNull()
        }
        return null
    }

    private fun startChooserFromAnywhere(context: Context, chooser: Intent): Boolean {
        val balOpts = balAllowedBundle()
        // Try PendingIntent.send() first on Android 14+ to bypass Service BAL restrictions cleanly
        if (Build.VERSION.SDK_INT >= 34 && context !is android.app.Activity) {
            val sent = runCatching {
                val pi = PendingIntent.getActivity(
                    context,
                    (System.currentTimeMillis() and 0xFFFFFFF).toInt(),
                    chooser,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    balOpts
                )
                pi.send(context, 0, null, null, null, null, balOpts)
                true
            }.getOrDefault(false)
            if (sent) return true
        }
        return runCatching {
            if (balOpts != null) context.startActivity(chooser, balOpts) else context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    fun shareUri(
        context: Context,
        uri: Uri,
        mimeType: String,
        chooserTitle: String = "Share"
    ): Boolean {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newUri(context.contentResolver, "AnyShot", uri)
        }
        val chooser = Intent.createChooser(sendIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startChooserFromAnywhere(context, chooser)
    }

    fun launchIntentFromAnywhere(context: Context, intent: Intent): Boolean {
        return startChooserFromAnywhere(context, intent)
    }

    fun openEditor(
        context: Context,
        screenshotId: Long,
        startMode: String = EditorActivity.MODE_CROP_MARKUP
    ) {
        val standalone = context !is android.app.Activity
        val intent = Intent(context, EditorActivity::class.java).apply {
            putExtra(EditorActivity.EXTRA_SCREENSHOT_ID, screenshotId)
            putExtra(EditorActivity.EXTRA_START_MODE, startMode)
            putExtra(EditorActivity.EXTRA_STANDALONE_TASK, standalone)
            if (standalone) {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_NEW_DOCUMENT or
                        Intent.FLAG_ACTIVITY_MULTIPLE_TASK or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                )
            }
        }
        if (standalone) {
            startChooserFromAnywhere(context, intent)
        } else {
            runCatching { context.startActivity(intent) }
        }
    }

    fun copyTextToClipboard(
        context: Context,
        label: String,
        text: String,
        isSensitive: Boolean = false
    ): Boolean {
        return runCatching {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText(label, text)
            if (isSensitive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                clip.description.extras = PersistableBundle().apply {
                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                }
            }
            clipboard.setPrimaryClip(clip)
            true
        }.getOrDefault(false)
    }

    fun copyScreenshotToClipboard(context: Context, screenshot: ScreenshotEntity): Boolean {
        val uri = resolveShareableUri(context, screenshot, stripExif = false)
        if (uri == null) {
            Toast.makeText(context, "Unable to copy screenshot", Toast.LENGTH_SHORT).show()
            return false
        }
        return runCatching {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newUri(context.contentResolver, screenshot.fileName, uri))
            Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
            true
        }.getOrDefault(false)
    }

    fun openScreenshotViewer(context: Context, screenshot: ScreenshotEntity): Boolean {
        val uri = resolveShareableUri(context, screenshot, stripExif = false) ?: return false
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "image/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(viewIntent)
            true
        }.getOrDefault(false)
    }
}
