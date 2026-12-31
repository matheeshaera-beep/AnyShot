package com.anyshot.app.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.data.ThumbnailCache
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class OcrTextBox(
    val text: String,
    val boundingBox: Rect
)

data class SelectableOcrWord(
    val index: Int,
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val lineIndex: Int,
    val blockIndex: Int
)

data class OcrScanResult(
    val fullText: String,
    val textBoxes: List<OcrTextBox>,
    val qrPayloads: List<String>,
    val detectedOtp: String?,
    val errorMessage: String? = null
) {
    val bestClipboardText: String
        get() = when {
            !detectedOtp.isNullOrBlank() -> detectedOtp
            qrPayloads.isNotEmpty() -> qrPayloads.first()
            else -> fullText.trim()
        }

    val bestClipboardLabel: String
        get() = when {
            !detectedOtp.isNullOrBlank() -> "Code $detectedOtp"
            qrPayloads.isNotEmpty() -> "QR link"
            else -> "Text"
        }
}

/**
 * On-device ML Kit Text Recognition & Barcode/QR scanning.
 * Lazily caches ML Kit clients protected by a Mutex and automatically closes them
 * after 60 seconds of inactivity so idle RAM and battery remain 0%.
 */
object OcrAndBarcodeEngine {

    private const val IDLE_CLOSE_DELAY_MS = 60_000L

    private val clientMutex = Mutex()
    private val idleScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var cachedTextRecognizer: TextRecognizer? = null
    private var cachedBarcodeScanner: BarcodeScanner? = null
    private var activeScanCount: Int = 0
    private var idleCloseJob: Job? = null

    private suspend fun acquireTextRecognizer(): TextRecognizer = clientMutex.withLock {
        idleCloseJob?.cancel()
        idleCloseJob = null
        activeScanCount++
        cachedTextRecognizer ?: TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            .also { cachedTextRecognizer = it }
    }

    private suspend fun acquireBarcodeScanner(): BarcodeScanner = clientMutex.withLock {
        idleCloseJob?.cancel()
        idleCloseJob = null
        activeScanCount++
        cachedBarcodeScanner ?: BarcodeScanning.getClient()
            .also { cachedBarcodeScanner = it }
    }

    private suspend fun acquireBothClients(): Pair<TextRecognizer, BarcodeScanner> = clientMutex.withLock {
        idleCloseJob?.cancel()
        idleCloseJob = null
        activeScanCount++
        val recognizer = cachedTextRecognizer
            ?: TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                .also { cachedTextRecognizer = it }
        val scanner = cachedBarcodeScanner
            ?: BarcodeScanning.getClient()
                .also { cachedBarcodeScanner = it }
        recognizer to scanner
    }

    private suspend fun releaseScanSlot() = clientMutex.withLock {
        activeScanCount = (activeScanCount - 1).coerceAtLeast(0)
        if (activeScanCount == 0) {
            scheduleIdleCloseLocked()
        }
    }

    private fun scheduleIdleCloseLocked() {
        idleCloseJob?.cancel()
        idleCloseJob = idleScope.launch {
            delay(IDLE_CLOSE_DELAY_MS)
            clientMutex.withLock {
                if (activeScanCount == 0) {
                    runCatching { cachedTextRecognizer?.close() }
                    runCatching { cachedBarcodeScanner?.close() }
                    cachedTextRecognizer = null
                    cachedBarcodeScanner = null
                    idleCloseJob = null
                }
            }
        }
    }

    private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener { error ->
            if (cont.isActive) cont.resumeWithException(error)
        }
        addOnCanceledListener {
            if (cont.isActive) cont.cancel()
        }
    }

    suspend fun scanScreenshot(
        context: Context,
        screenshot: ScreenshotEntity
    ): OcrScanResult = withContext(Dispatchers.IO) {
        val bitmap = ThumbnailCache.loadFullBitmap(
            context = context,
            uriString = screenshot.uriString,
            filePath = screenshot.filePath,
            maxEdgePx = 1800
        ) ?: return@withContext OcrScanResult(
            fullText = "",
            textBoxes = emptyList(),
            qrPayloads = emptyList(),
            detectedOtp = null,
            errorMessage = "This screenshot is no longer available on your device."
        )

        try {
            scanBitmap(bitmap)
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    suspend fun scanBitmap(bitmap: Bitmap): OcrScanResult = withContext(Dispatchers.IO) {
        val image = InputImage.fromBitmap(bitmap, 0)
        val (recognizer, barcodeScanner) = acquireBothClients()

        try {
            val visionText = try {
                Result.success(recognizer.process(image).awaitResult())
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Result.failure(t)
            }
            val barcodes = try {
                barcodeScanner.process(image).awaitResult()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                emptyList()
            }

            if (visionText.isFailure) {
                val msg = visionText.exceptionOrNull()?.localizedMessage.orEmpty()
                val friendly = if (msg.contains("download", true) || msg.contains("waiting", true) || msg.contains("module", true)) {
                    "On-device text recognition is still getting ready. Try again in a moment."
                } else {
                    "Couldn't read text from this screenshot right now."
                }
                val qrOnly = barcodes.mapNotNull { it.rawValue?.takeIf { v -> v.isNotBlank() } }.distinct()
                return@withContext OcrScanResult(
                    fullText = qrOnly.joinToString("\n"),
                    textBoxes = emptyList(),
                    qrPayloads = qrOnly,
                    detectedOtp = null,
                    errorMessage = if (qrOnly.isEmpty()) friendly else null
                )
            }

            val textResult = visionText.getOrThrow()
            val boxes = mutableListOf<OcrTextBox>()
            for (block in textResult.textBlocks) {
                for (line in block.lines) {
                    val lineBox = line.boundingBox
                    if (lineBox != null && line.text.isNotBlank()) {
                        boxes.add(OcrTextBox(line.text, Rect(lineBox)))
                    }
                    for (element in line.elements) {
                        val elBox = element.boundingBox
                        if (elBox != null && element.text.isNotBlank()) {
                            boxes.add(OcrTextBox(element.text, Rect(elBox)))
                        }
                    }
                }
            }

            val qrPayloads = barcodes
                .mapNotNull { it.rawValue?.trim()?.takeIf { v -> v.isNotBlank() } }
                .distinct()

            val fullText = buildString {
                if (textResult.text.isNotBlank()) append(textResult.text.trim())
                if (qrPayloads.isNotEmpty()) {
                    if (isNotEmpty()) append("\n\n")
                    append(qrPayloads.joinToString("\n"))
                }
            }

            val otp = PiiRedactionEngine.detectPiiMatches(fullText)
                .firstOrNull { it.kind == PiiKind.OTP_CODE }
                ?.value

            OcrScanResult(
                fullText = fullText,
                textBoxes = boxes,
                qrPayloads = qrPayloads,
                detectedOtp = otp,
                errorMessage = null
            )
        } finally {
            withContext(NonCancellable) {
                releaseScanSlot()
            }
        }
    }

    /**
     * Lightweight word-level OCR for interactive Live Text selection in the screenshot viewer.
     * Uses only the text recognizer (no barcode scanner) and returns words in reading order.
     */
    suspend fun recognizeSelectableWords(bitmap: Bitmap): List<SelectableOcrWord> = withContext(Dispatchers.IO) {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return@withContext emptyList()
        val image = InputImage.fromBitmap(bitmap, 0)
        val recognizer = acquireTextRecognizer()
        try {
            val result = try {
                recognizer.process(image).awaitResult()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                return@withContext emptyList()
            }
            val words = mutableListOf<SelectableOcrWord>()
            var lineIdx = 0
            result.textBlocks.forEachIndexed { blockIdx, block ->
                for (line in block.lines) {
                    val elements = line.elements
                    if (elements.isEmpty()) {
                        val lineBox = line.boundingBox
                        if (lineBox != null && line.text.isNotBlank()) {
                            words.add(
                                SelectableOcrWord(
                                    index = words.size,
                                    text = line.text,
                                    left = lineBox.left,
                                    top = lineBox.top,
                                    right = lineBox.right,
                                    bottom = lineBox.bottom,
                                    lineIndex = lineIdx,
                                    blockIndex = blockIdx
                                )
                            )
                        }
                    } else {
                        for (el in elements) {
                            val elBox = el.boundingBox ?: continue
                            val clean = el.text
                            if (clean.isBlank()) continue
                            words.add(
                                SelectableOcrWord(
                                    index = words.size,
                                    text = clean,
                                    left = elBox.left,
                                    top = elBox.top,
                                    right = elBox.right,
                                    bottom = elBox.bottom,
                                    lineIndex = lineIdx,
                                    blockIndex = blockIdx
                                )
                            )
                        }
                    }
                    lineIdx++
                }
            }
            words
        } finally {
            withContext(NonCancellable) {
                releaseScanSlot()
            }
        }
    }

    private val HTTP_URL_REGEX = Regex("https?://[^\\s<>\"'\\)]+", RegexOption.IGNORE_CASE)

    fun extractFirstHttpUrl(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val match = HTTP_URL_REGEX.find(text)?.value?.trimEnd('.', ',', ';', '!', '?') ?: return null
        return validateHttpUrl(match)
    }

    fun validateHttpUrl(raw: String?): String? {
        val candidate = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val uri = runCatching { Uri.parse(candidate) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host?.trim() ?: return null
        if (host.isBlank() || !host.contains('.')) return null
        return candidate
    }

    fun extractCleanHost(url: String): String {
        val host = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")
        return host.removePrefix("www.").ifBlank { url }
    }

    /**
     * Lightweight, fast QR/barcode URL detector for the Floating Pill's "Open Site" indicator.
     * Reuses existing OCR text if already scanned; otherwise runs ONLY the cached BarcodeScanner
     * on a downscaled (1280px) bitmap without running full-page OCR.
     */
    suspend fun detectFirstActionableUrl(
        context: Context,
        screenshot: ScreenshotEntity
    ): String? = withContext(Dispatchers.IO) {
        if (screenshot.id < 0L) return@withContext null

        // Reuse URL if OCR has already run on this screenshot
        extractFirstHttpUrl(screenshot.ocrText)?.let { return@withContext it }

        val bitmap = ThumbnailCache.loadFullBitmap(
            context = context,
            uriString = screenshot.uriString,
            filePath = screenshot.filePath,
            maxEdgePx = 1280
        ) ?: return@withContext null

        val scanner = acquireBarcodeScanner()
        try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val barcodes = try {
                scanner.process(image).awaitResult()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                emptyList()
            }
            for (barcode in barcodes) {
                if (barcode.valueType == Barcode.TYPE_URL) {
                    validateHttpUrl(barcode.url?.url)?.let { return@withContext it }
                }
                validateHttpUrl(barcode.rawValue)?.let { return@withContext it }
            }
            null
        } finally {
            withContext(NonCancellable) {
                releaseScanSlot()
            }
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }
}
