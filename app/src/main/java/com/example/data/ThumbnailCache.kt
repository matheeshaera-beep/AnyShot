package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Memory-bounded LRU ImageBitmap thumbnail cache (4 MB cap).
 * Uses Android's hardware-cached ContentResolver.loadThumbnail() on API 29+
 * and converts to Compose ImageBitmap once on Dispatchers.IO.
 */
object ThumbnailCache {

    private const val MAX_CACHE_KB = 4 * 1024

    private data class CachedEntry(
        val image: ImageBitmap,
        val sizeKb: Int
    )

    private val cache = object : LruCache<String, CachedEntry>(MAX_CACHE_KB) {
        override fun sizeOf(key: String, entry: CachedEntry): Int = entry.sizeKb
    }

    fun getCached(key: String): ImageBitmap? = cache.get(key)?.image

    fun evict(prefix: String) {
        cache.snapshot().keys.filter { it.startsWith(prefix) }.forEach { cache.remove(it) }
    }

    fun trimToSize(maxKb: Int) {
        cache.trimToSize(maxKb)
    }

    fun clear() {
        cache.evictAll()
    }

    suspend fun loadBitmapFast(
        context: Context,
        uriString: String,
        filePath: String,
        reqWidth: Int = 160,
        reqHeight: Int = 220
    ): Bitmap? = withContext(Dispatchers.IO) {
        decodeFromUriFast(context, uriString, reqWidth, reqHeight)
            ?: decodeFromFile(filePath, reqWidth, reqHeight)
    }

    suspend fun loadThumbnail(
        context: Context,
        uriString: String,
        filePath: String,
        reqWidth: Int = 180,
        reqHeight: Int = 240
    ): ImageBitmap? {
        val cacheKey = "$uriString|$reqWidth|$reqHeight"
        cache.get(cacheKey)?.let { return it.image }

        return withContext(Dispatchers.IO) {
            cache.get(cacheKey)?.let { return@withContext it.image }

            val decoded = decodeFromUriFast(context, uriString, reqWidth, reqHeight)
                ?: decodeFromFile(filePath, reqWidth, reqHeight)
                ?: return@withContext null

            val imageBitmap = decoded.asImageBitmap()
            val sizeKb = (decoded.byteCount / 1024).coerceAtLeast(1)
            cache.put(cacheKey, CachedEntry(imageBitmap, sizeKb))
            imageBitmap
        }
    }

    private fun decodeFromUriFast(
        context: Context,
        uriString: String,
        reqWidth: Int,
        reqHeight: Int
    ): Bitmap? {
        if (uriString.isBlank()) return null
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return null
        if (uri.scheme != "content") return null

        // Android 10+ native MediaStore hardware thumbnail cache (single IPC, 10x+ faster)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val fastThumb = runCatching {
                context.contentResolver.loadThumbnail(uri, Size(reqWidth, reqHeight), null)
            }.getOrNull()
            if (fastThumb != null) return fastThumb
        }

        // Legacy fallback for API 24-28 or unindexed URIs
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val opts = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, reqWidth, reqHeight)
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
        }.getOrNull()
    }

    private fun decodeFromFile(filePath: String, reqWidth: Int, reqHeight: Int): Bitmap? {
        if (filePath.isBlank()) return null
        val file = File(filePath)
        if (!file.exists() || !file.canRead()) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(filePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val opts = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, reqWidth, reqHeight)
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeFile(filePath, opts)
        }.getOrNull()
    }

    private fun calculateInSampleSize(width: Int, height: Int, reqWidth: Int, reqHeight: Int): Int {
        var inSampleSize = 1
        if (height > reqHeight || width > reqWidth) {
            val halfHeight = height / 2
            val halfWidth = width / 2
            while ((halfHeight / inSampleSize) >= reqHeight && (halfWidth / inSampleSize) >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize.coerceAtLeast(1)
    }
}
