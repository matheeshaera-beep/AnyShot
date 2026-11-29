package com.example.service

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.data.ScreenshotEntity
import java.io.File
import java.io.FileOutputStream

/**
 * Shared native Android screenshot actions: Share, Edit, Copy Image to Clipboard, and Open Viewer.
 * Handles content:// MediaStore URIs, FileProvider URIs, and simulated test drawables safely.
 */
object ScreenshotActions {

    fun resolveShareableUri(context: Context, screenshot: ScreenshotEntity): Uri? {
        val rawUri = runCatching { Uri.parse(screenshot.uriString) }.getOrNull()

        // 1. Direct MediaStore content:// URI
        if (rawUri != null && rawUri.scheme == "content") {
            return rawUri
        }

        // 2. Local file path wrapped in FileProvider
        if (screenshot.filePath.isNotBlank()) {
            val file = File(screenshot.filePath)
            if (file.exists() && file.canRead()) {
                return runCatching {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                }.getOrNull()
            }
        }

        // 3. Simulated android.resource:// frame -> export quick PNG to cache for real Share/Edit/Copy testing
        if (rawUri != null && rawUri.scheme == "android.resource") {
            return exportResourcePreviewToCache(context, rawUri, screenshot.fileName)
        }

        return null
    }

    private fun exportResourcePreviewToCache(context: Context, uri: Uri, fileName: String): Uri? {
        return runCatching {
            val resName = uri.lastPathSegment ?: return null
            val resId = context.resources.getIdentifier(resName, "drawable", context.packageName)
            if (resId == 0) return null
            val drawable = ContextCompat.getDrawable(context, resId) ?: return null
            val bitmap = Bitmap.createBitmap(540, 960, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, canvas.width, canvas.height)
            drawable.draw(canvas)

            val outFile = File(context.cacheDir, fileName.ifBlank { "screenshot_preview.png" })
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 90, fos)
            }
            bitmap.recycle()
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
        }.getOrNull()
    }

    fun shareScreenshot(context: Context, screenshot: ScreenshotEntity): Boolean {
        val uri = resolveShareableUri(context, screenshot) ?: return false
        return runCatching {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/*"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(sendIntent, "Share Screenshot").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    fun editScreenshot(context: Context, screenshot: ScreenshotEntity): Boolean {
        val uri = resolveShareableUri(context, screenshot) ?: return false
        return runCatching {
            val editIntent = Intent(Intent.ACTION_EDIT).apply {
                setDataAndType(uri, "image/*")
                addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                        Intent.FLAG_ACTIVITY_NEW_TASK
                )
            }
            val chooser = Intent.createChooser(editIntent, "Edit Screenshot").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        }.getOrElse {
            openScreenshotViewer(context, screenshot)
        }
    }

    fun copyScreenshotToClipboard(context: Context, screenshot: ScreenshotEntity): Boolean {
        val uri = resolveShareableUri(context, screenshot) ?: return false
        return runCatching {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newUri(context.contentResolver, screenshot.fileName, uri)
            clipboard.setPrimaryClip(clip)
            Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
            true
        }.getOrDefault(false)
    }

    fun openScreenshotViewer(context: Context, screenshot: ScreenshotEntity): Boolean {
        val uri = resolveShareableUri(context, screenshot) ?: return false
        return runCatching {
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "image/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(viewIntent)
            true
        }.getOrDefault(false)
    }
}
