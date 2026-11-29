package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.Uri
import android.util.LruCache
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Ultra-lean memory-bounded LRU thumbnail cache (max 4 MB, RGB_565).
 * Automatically trimmed when the app moves to background to keep RAM near zero.
 */
object ThumbnailCache {

    private const val MAX_CACHE_KB = 4 * 1024 // 4 MB strict cap for minimal RAM footprint

    private val cache = object : LruCache<String, Bitmap>(MAX_CACHE_KB) {
        override fun sizeOf(key: String, bitmap: Bitmap): Int {
            return (bitmap.byteCount / 1024).coerceAtLeast(1)
        }
    }

    fun getCached(key: String): Bitmap? = cache.get(key)

    fun evict(prefix: String) {
        val snapshot = cache.snapshot().keys
        snapshot.filter { it.startsWith(prefix) }.forEach { cache.remove(it) }
    }

    fun trimToSize(maxKb: Int) {
        cache.trimToSize(maxKb)
    }

    fun clear() {
        cache.evictAll()
    }

    suspend fun loadThumbnail(
        context: Context,
        uriString: String,
        filePath: String,
        reqWidth: Int = 180,
        reqHeight: Int = 240
    ): Bitmap? {
        val cacheKey = "$uriString|$reqWidth|$reqHeight"
        cache.get(cacheKey)?.let { return it }

        return withContext(Dispatchers.IO) {
            cache.get(cacheKey)?.let { return@withContext it }

            val decoded = decodeFromUri(context, uriString, reqWidth, reqHeight)
                ?: decodeFromFile(filePath, reqWidth, reqHeight)

            if (decoded != null) {
                cache.put(cacheKey, decoded)
            }
            decoded
        }
    }

    private fun decodeFromFile(filePath: String, reqWidth: Int, reqHeight: Int): Bitmap? {
        if (filePath.isBlank()) return null
        val file = File(filePath)
        if (!file.exists() || !file.canRead()) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(filePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, reqWidth, reqHeight)
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeFile(filePath, decodeOpts)
        } catch (_: Throwable) {
            null
        }
    }

    private fun decodeFromUri(
        context: Context,
        uriString: String,
        reqWidth: Int,
        reqHeight: Int
    ): Bitmap? {
        if (uriString.isBlank()) return null
        return try {
            val uri = Uri.parse(uriString)
            if (uri.scheme == "android.resource") {
                val resName = uri.lastPathSegment ?: return null
                val resId = context.resources.getIdentifier(resName, "drawable", context.packageName)
                if (resId != 0) {
                    val drawable = ContextCompat.getDrawable(context, resId) ?: return null
                    val width = reqWidth.coerceAtLeast(64)
                    val height = reqHeight.coerceAtLeast(64)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
                    val canvas = Canvas(bitmap)
                    drawable.setBounds(0, 0, canvas.width, canvas.height)
                    drawable.draw(canvas)
                    return bitmap
                }
                return null
            }

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, reqWidth, reqHeight)
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun calculateInSampleSize(
        width: Int,
        height: Int,
        reqWidth: Int,
        reqHeight: Int
    ): Int {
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
