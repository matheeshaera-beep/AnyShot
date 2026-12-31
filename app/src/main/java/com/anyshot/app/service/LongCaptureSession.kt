package com.anyshot.app.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.accessibilityservice.AccessibilityService.TakeScreenshotCallback
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.view.Display
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import androidx.annotation.RequiresApi
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.ui.LongCaptureActivity
import com.anyshot.rust.AnyShotNative
import kotlinx.coroutines.*
import java.io.File
import kotlin.coroutines.resumeWithException

@RequiresApi(30)
internal class LongCaptureSession(
    private val service: AccessibilityService,
    private val shot: ScreenshotEntity,
    layout: HudLayout
) {
    private val controls = CaptureControls(service, layout)
    private var windowId = -1
    private var owner = ""
    private var lastCapture = 0L
    private var originalSize = 0L

    suspend fun run() {
        var draft: File? = null
        try {
            check(AnyShotNative.isLoaded) { "Capture More is unavailable on this device" }
            delay(80)
            val window = focusedWindow()
            windowId = window.id
            val root = window.root ?: error("Open the page again and retry")
            owner = root.packageName?.toString() ?: error("No active app")
            check(!ScreenshotPopupPolicy.accepts(owner) && (shot.sourcePackage == null || owner == shot.sourcePackage)) {
                "Return to the app you captured"
            }
            controls.show()
            val file = File.createTempFile("capture-", ".png", service.cacheDir)
            draft = file
            NativeStitcher(service.cacheDir).use { engine ->
                capture(engine)
                controls.finishing()
                withContext(Dispatchers.IO) { engine.finish(file) }
            }
            if (controls.cancelled) throw CancellationException()
            verifyWindow()
            controls.close()
            val intent = Intent(service, LongCaptureActivity::class.java)
                .putExtra("draft", file.name)
                .putExtra("source", shot.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            check(ScreenshotActions.launchIntentFromAnywhere(service, intent)) { "Could not open capture" }
            draft = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Toast.makeText(service, (e as? IllegalStateException)?.message ?: "Capture interrupted", Toast.LENGTH_SHORT).show()
        } catch (_: OutOfMemoryError) {
            Toast.makeText(service, "Not enough memory to capture", Toast.LENGTH_SHORT).show()
        } catch (_: UnsatisfiedLinkError) {
            Toast.makeText(service, "Update AnyShot to use Capture More", Toast.LENGTH_SHORT).show()
        } finally {
            controls.close()
            draft?.delete()
            if (controls.cancelled && currentCoroutineContext().isActive &&
                runCatching { verifyWindow() }.isSuccess) {
                HudOverlayController.restoreAfterCapture(service, shot.id, owner)
            }
        }
    }

    private fun focusedWindow(): AccessibilityWindowInfo {
        check(!service.getSystemService(KeyguardManager::class.java).isKeyguardLocked) { "Unlock to capture" }
        return service.windows.firstOrNull {
            it.isFocused && it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.displayId == Display.DEFAULT_DISPLAY
        } ?: error("Open a scrollable app first")
    }

    private fun verifyWindow() {
        val target = focusedWindow()
        check(target.id == windowId && target.root?.packageName?.toString() == owner) { "Capture stopped · App changed" }
    }

    private suspend fun capture(engine: NativeStitcher) {
        var report = sample(engine) ?: throw CancellationException()
        while (!controls.done || (!controls.cancelled && report.gap && !controls.confirmPartial())) {
            currentCoroutineContext().ensureActive()
            if (report.frames > 1) {
                // Reserve room for a worst-case RGB draft, export and gallery copy.
                val needed = report.width.toLong() * report.height * 10
                if (withContext(Dispatchers.IO) { service.cacheDir.usableSpace } < needed) {
                    Toast.makeText(service, "Storage low · Opening preview", Toast.LENGTH_SHORT).show()
                    break
                }
            }
            val hadGap = report.gap
            // Recheck Done and any outstanding gap even if the final request was rate limited.
            report = sample(engine) ?: continue
            if (report.gap && !hadGap) controls.gap()
            if (!report.gap) controls.matched()
        }
        if (controls.cancelled) throw CancellationException()
        check(report.frames > 1) { "No additional content captured" }
    }

    private suspend fun takeFrame(): Bitmap? {
        // Window captures can be much faster than display captures. Back off on
        // Android's interval error without discarding the last matched frame.
        val display = Build.VERSION.SDK_INT < 34
        val spacing = if (display) 340L else 330L
        val started = SystemClock.elapsedRealtime()
        delay((lastCapture + spacing - started).coerceAtLeast(0))
        var retryDelay = 80L
        while (true) {
            if (controls.cancelled) throw CancellationException()
            verifyWindow()
            if (display) {
                controls.visible(false)
                delay(45)
            }
            val frame = try {
                lastCapture = SystemClock.elapsedRealtime()
                screenshot()
            } finally {
                if (display) controls.visible(true)
            }
            if (frame != null) return frame
            if (controls.done && SystemClock.elapsedRealtime() - started >= 600L) return null
            delay(retryDelay)
            retryDelay = (retryDelay * 2).coerceAtMost(spacing)
        }
    }

    private suspend fun sample(engine: NativeStitcher): NativeStitcher.Report? {
        val bitmap = takeFrame() ?: return null
        try {
            verifyWindow()
            val size = (bitmap.width.toLong() shl 32) or bitmap.height.toLong()
            if (originalSize == 0L) originalSize = size
            check(size == originalSize) { "Screen size changed" }
            val result = withContext(Dispatchers.Default) { engine.add(bitmap) }
            check(result.width == bitmap.width) { "Keep scrolling vertically" }
            if (result.status == 1 || result.status == 2) controls.update(bitmap, result)
            return result
        } finally {
            bitmap.recycle()
        }
    }

    private suspend fun screenshot(): Bitmap? = suspendCancellableCoroutine { continuation ->
        val callback = object : TakeScreenshotCallback {
            override fun onSuccess(result: ScreenshotResult) {
                result.hardwareBuffer.use { buffer ->
                    if (!continuation.isActive) return
                    val frame = runCatching {
                        val hw = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace) ?: error("Screen unavailable")
                        try {
                            checkNotNull(hw.copy(Bitmap.Config.ARGB_8888, false))
                        } finally { hw.recycle() }
                    }
                    continuation.resumeWith(frame)
                }
            }
            override fun onFailure(errorCode: Int) {
                if (errorCode == AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
                    continuation.resumeWith(Result.success(null))
                    return
                }
                continuation.resumeWithException(IllegalStateException("This screen can’t be captured"))
            }
        }
        if (Build.VERSION.SDK_INT >= 34) service.takeScreenshotOfWindow(windowId, Dispatchers.Default.asExecutor(), callback)
        else service.takeScreenshot(Display.DEFAULT_DISPLAY, Dispatchers.Default.asExecutor(), callback)
    }
}
