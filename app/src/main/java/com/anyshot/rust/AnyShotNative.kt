package com.anyshot.rust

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

    external fun stripJpegExif(jpegBytes: ByteArray): ByteArray?

    external fun resolveAppRuleJson(
        ruleJson: String,
        defaultMinutes: Long,
        nowMs: Long
    ): String
}
