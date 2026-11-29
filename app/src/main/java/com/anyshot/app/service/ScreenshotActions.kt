package com.anyshot.app.service

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.anyshot.app.data.DeletionStrategy
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.ui.editor.EditorActivity
import java.io.File
import java.io.FileOutputStream

/**
 * Pure offline share, EXIF-stripping, clipboard, editor launch, and viewer utilities.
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
            val dest = File(shareDir, "anyshot_share_${System.currentTimeMillis()}.$ext")
            if (!DeletionStrategy.copyScreenshotToFile(context, screenshot, dest)) return@runCatching null

            runCatching {
                val exif = ExifInterface(dest.absolutePath)
                EXIF_TAGS_TO_STRIP.forEach { tag -> exif.setAttribute(tag, null) }
                exif.saveAttributes()
            }
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dest)
        }.getOrNull()
    }

    fun shareScreenshot(
        context: Context,
        screenshot: ScreenshotEntity,
        stripExif: Boolean = true
    ): Boolean {
        val uri = resolveShareableUri(context, screenshot, stripExif)
        if (uri == null) {
            Toast.makeText(context, "Screenshot file unavailable", Toast.LENGTH_SHORT).show()
            return false
        }
        return shareUri(context, uri, "image/*", "Share screenshot")
    }

    fun shareMultipleScreenshots(
        context: Context,
        screenshots: List<ScreenshotEntity>,
        stripExif: Boolean = true
    ): Boolean {
        val uris = ArrayList(screenshots.mapNotNull { resolveShareableUri(context, it, stripExif) })
        if (uris.isEmpty()) return false
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "Share ${uris.size} screenshots").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    fun shareBitmap(
        context: Context,
        bitmap: Bitmap,
        fileNamePrefix: String = "AnyShot_Export"
    ): Boolean {
        return runCatching {
            val outDir = File(context.cacheDir, "sanitized_share").apply { if (!exists()) mkdirs() }
            val file = File(outDir, "${fileNamePrefix}_${System.currentTimeMillis()}.png")
            FileOutputStream(file).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            shareUri(context, uri, "image/png", "Share image")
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
        return runCatching {
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    fun openEditor(
        context: Context,
        screenshotId: Long,
        startMode: String = EditorActivity.MODE_CROP_MARKUP
    ) {
        val intent = Intent(context, EditorActivity::class.java).apply {
            putExtra(EditorActivity.EXTRA_SCREENSHOT_ID, screenshotId)
            putExtra(EditorActivity.EXTRA_START_MODE, startMode)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun copyTextToClipboard(context: Context, label: String, text: String): Boolean {
        return runCatching {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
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
