package com.anyshot.app.data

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
 * Non-Compose bitmap decoder utility (OverlayManager, ReminderAlarmReceiver, OcrAndBarcodeEngine)
 * with a minimal 2 MB LRU cap. Compose grids use the unified Coil ImageLoader.
 */
object ThumbnailCache {

    private const val MAX_CACHE_KB = 2 * 1024
    private val decodeDispatcher = Dispatchers.IO.limitedParallelism(4)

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

    fun evictWithCoil(context: Context, uriString: String, filePath: String = "") {
        evict(uriString)
        if (filePath.isNotBlank()) evict(filePath)
        runCatching {
            val memCache = coil.Coil.imageLoader(context).memoryCache ?: return@runCatching
            val keysToRemove = memCache.keys.filter { key ->
                (uriString.isNotBlank() && key.key.contains(uriString)) ||
                    (filePath.isNotBlank() && key.key.contains(filePath))
            }
            keysToRemove.forEach { memCache.remove(it) }
        }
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
        reqWidth: Int = 180,
        reqHeight: Int = 240
    ): Bitmap? = withContext(decodeDispatcher) {
        decodeFromFile(filePath, reqWidth, reqHeight)
            ?: decodeFromUriFast(context, uriString, reqWidth, reqHeight)
    }

    suspend fun loadFullBitmap(
        context: Context,
        uriString: String,
        filePath: String,
        maxEdgePx: Int = 2048
    ): Bitmap? = withContext(decodeDispatcher) {
        decodeFullFromFile(filePath, maxEdgePx)
            ?: decodeFullFromUri(context, uriString, maxEdgePx)
    }

    suspend fun loadThumbnail(
        context: Context,
        uriString: String,
        filePath: String,
        reqWidth: Int = 200,
        reqHeight: Int = 280
    ): ImageBitmap? {
        val cacheKey = "$uriString|$filePath|$reqWidth|$reqHeight"
        cache.get(cacheKey)?.let { return it.image }

        return withContext(decodeDispatcher) {
            cache.get(cacheKey)?.let { return@withContext it.image }

            val decoded = decodeFromFile(filePath, reqWidth, reqHeight)
                ?: decodeFromUriFast(context, uriString, reqWidth, reqHeight)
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

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val fastThumb = runCatching {
                context.contentResolver.loadThumbnail(uri, Size(reqWidth, reqHeight), null)
            }.getOrNull()
            if (fastThumb != null) return fastThumb
        }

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

    private fun decodeFullFromFile(filePath: String, maxEdgePx: Int): Bitmap? {
        if (filePath.isBlank()) return null
        val file = File(filePath)
        if (!file.exists() || !file.canRead()) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(filePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val opts = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxEdgePx, maxEdgePx)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(filePath, opts)
        }.getOrNull()
    }

    private fun decodeFullFromUri(context: Context, uriString: String, maxEdgePx: Int): Bitmap? {
        if (uriString.isBlank()) return null
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val opts = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxEdgePx, maxEdgePx)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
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
