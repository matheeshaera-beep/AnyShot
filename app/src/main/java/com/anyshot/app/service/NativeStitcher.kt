package com.anyshot.app.service

import android.graphics.Bitmap
import java.io.Closeable
import java.io.File

/** Only the active frames stay in memory. Android frees the unlinked file on close. */
internal class NativeStitcher(cache: File) : Closeable {
    companion object {
        @JvmStatic external fun nativeCrop(input: String, output: String, top: Int, bottom: Int): Int
    }
    private var handle = File.createTempFile("stitch-", ".tmp", cache).let {
        try { nativeCreate(it.path).also { id -> check(id != 0L) { "Storage unavailable" } } }
        finally { it.delete() }
    }
    private val report = IntArray(7)
    private external fun nativeCreate(path: String): Long
    private external fun nativePushBitmap(handle: Long, frame: Bitmap, result: IntArray): Int
    private external fun nativeFinish(handle: Long, path: String, thumb: String?, result: IntArray): Int
    private external fun nativeDestroy(handle: Long)

    fun add(frame: Bitmap): Report {
        check(handle != 0L && frame.config == Bitmap.Config.ARGB_8888)
        val status = nativePushBitmap(handle, frame, report)
        check(status != -2) { "Not enough storage to continue" }
        check(status > 0) { "Unable to match this screen" }
        return Report(status, report[1], report[2], report[3], report[4], report[5], report[6])
    }

    fun finish(file: File) {
        check(nativeFinish(handle, file.absolutePath, null, IntArray(4)) == 1) { "Could not create the preview" }
    }

    override fun close() {
        nativeDestroy(handle)
        handle = 0
    }

    data class Report(val status: Int, val direction: Int, val frames: Int, val width: Int, val height: Int,
                      val fixedTop: Int, val fixedBottom: Int) {
        val gap get() = status == 5
    }
}
