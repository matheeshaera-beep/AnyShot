package com.example.service

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import com.example.data.ScreenshotEntity
import java.io.File

/**
 * Native Android screenshot intents: Share, Edit, Copy Image to Clipboard, and Open Viewer.
 */
object ScreenshotActions {

    fun resolveShareableUri(context: Context, screenshot: ScreenshotEntity): Uri? {
        val rawUri = runCatching { Uri.parse(screenshot.uriString) }.getOrNull()
        if (rawUri != null && rawUri.scheme == "content") {
            return rawUri
        }

        if (screenshot.filePath.isNotBlank()) {
            val file = File(screenshot.filePath)
            if (file.exists() && file.canRead()) {
                return runCatching {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                }.getOrNull()
            }
        }
        return null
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
            clipboard.setPrimaryClip(ClipData.newUri(context.contentResolver, screenshot.fileName, uri))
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
