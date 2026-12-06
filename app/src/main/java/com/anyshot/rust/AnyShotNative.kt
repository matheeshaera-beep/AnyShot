package com.anyshot.rust

import android.graphics.Bitmap

/**
 * Zero-copy Kotlin JNI binding to `libanyshot_jni.so` (built from `rust/crates/anyshot-jni`).
 * Loads safely so JVM/Robolectric unit tests gracefully fall back to Kotlin when .so is absent.
 */
object AnyShotNative {
    @Volatile
    var isLoaded: Boolean = false
        private set

    init {
        isLoaded = runCatching {
            System.loadLibrary("anyshot_jni")
            true
        }.getOrDefault(false)
    }

    external fun computeHudLayoutFlat(
        params: FloatArray,
        outMetrics: FloatArray,
        outRects: FloatArray
    ): Int

    external fun hudCreate(
        params: FloatArray,
        locked: Boolean,
        timeoutMs: Long
    ): Long

    external fun hudReconfigure(
        handle: Long,
        params: FloatArray,
        locked: Boolean,
        timeoutMs: Long,
        resetCountdown: Boolean,
        outMetrics: FloatArray,
        outRects: FloatArray
    ): Int

    external fun hudStartEnter(handle: Long)

    external fun hudStartExit(handle: Long, direction: Int)

    external fun hudSetPaused(handle: Long, paused: Boolean)

    external fun hudOnPointer(
        handle: Long,
        action: Int,
        localX: Float,
        localY: Float,
        rawX: Float,
        rawY: Float,
        eventTimeMs: Long
    ): Int

    external fun hudStepFrame(
        handle: Long,
        dtSec: Float,
        outState: FloatArray
    ): Int

    external fun hudHitTest(
        handle: Long,
        localX: Float,
        localY: Float
    ): Int

    external fun hudDestroy(handle: Long)

    external fun redactBitmapInPlace(
        bitmap: Bitmap,
        rectsFlat: IntArray,
        blackout: Int
    ): Boolean

    external fun computeBitmapMeanLuminance(bitmap: Bitmap): Float

    external fun detectPiiJson(ocrText: String): String

    external fun computeDHashRgba(rgbaBytes: ByteArray, width: Int, height: Int): Long

    external fun redactRgba(
        rgbaBytes: ByteArray,
        width: Int,
        height: Int,
        regionsJson: String,
        blackout: Int
    ): ByteArray?

    external fun buildHudBlurBackdrop(
        rgbaBytes: ByteArray,
        width: Int,
        height: Int,
        hudPosOrdinal: Int
    ): ByteArray?

    external fun computeMeanLuminanceRgba(
        rgbaBytes: ByteArray,
        width: Int,
        height: Int
    ): Float

    external fun downscaleAndBlurRgba(
        rgbaBytes: ByteArray,
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int,
        blurRadius: Int,
        blurPasses: Int
    ): ByteArray?

    external fun stripJpegExif(jpegBytes: ByteArray): ByteArray?

    external fun stripPngMetadata(pngBytes: ByteArray): ByteArray?

    external fun resolveAppRuleJson(
        ruleJson: String,
        defaultMinutes: Long,
        nowMs: Long
    ): String

    fun safeRedactBitmapInPlace(
        bitmap: Bitmap,
        rectsFlat: IntArray,
        blackout: Boolean
    ): Boolean {
        if (!isLoaded) return false
        return runCatching {
            redactBitmapInPlace(bitmap, rectsFlat, if (blackout) 1 else 0)
        }.getOrDefault(false)
    }

    fun safeComputeBitmapMeanLuminance(bitmap: Bitmap): Float {
        if (!isLoaded) return 0.5f
        return runCatching { computeBitmapMeanLuminance(bitmap) }.getOrDefault(0.5f)
    }

    fun safeMeanLuminanceRgba(rgbaBytes: ByteArray, width: Int, height: Int): Float {
        if (!isLoaded) return 0.5f
        return runCatching { computeMeanLuminanceRgba(rgbaBytes, width, height) }.getOrDefault(0.5f)
    }

    fun safeStripPngMetadata(pngBytes: ByteArray): ByteArray? {
        if (!isLoaded) return null
        return runCatching { stripPngMetadata(pngBytes) }.getOrNull()
    }

    fun safeDownscaleAndBlurRgba(
        rgbaBytes: ByteArray,
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int,
        blurRadius: Int,
        blurPasses: Int
    ): ByteArray? {
        if (!isLoaded) return null
        return runCatching {
            downscaleAndBlurRgba(rgbaBytes, srcW, srcH, dstW, dstH, blurRadius, blurPasses)
        }.getOrNull()
    }
}
