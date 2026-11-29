package com.anyshot.app.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.data.ThumbnailCache
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class OcrTextBox(
    val text: String,
    val boundingBox: Rect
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
            !detectedOtp.isNullOrBlank() -> "OTP $detectedOtp"
            qrPayloads.isNotEmpty() -> "QR / Link"
            else -> "Copied text"
        }
}

/**
 * 100% offline on-device ML Kit Text Recognition v2 + Barcode/QR scanning via unbundled Play Services.
 */
object OcrAndBarcodeEngine {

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
            errorMessage = "Could not load screenshot image"
        )

        try {
            scanBitmap(bitmap)
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    suspend fun scanBitmap(bitmap: Bitmap): OcrScanResult = withContext(Dispatchers.IO) {
        val image = InputImage.fromBitmap(bitmap, 0)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val barcodeScanner = BarcodeScanning.getClient()

        try {
            val visionText = runCatching { recognizer.process(image).awaitResult() }
            val barcodes = runCatching { barcodeScanner.process(image).awaitResult() }.getOrDefault(emptyList())

            if (visionText.isFailure) {
                val msg = visionText.exceptionOrNull()?.localizedMessage.orEmpty()
                val friendly = if (msg.contains("download", true) || msg.contains("waiting", true) || msg.contains("module", true)) {
                    "Offline OCR model is downloading via Google Play Services — try again in a moment."
                } else {
                    "Offline OCR unavailable right now (${msg.take(60)})."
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
            runCatching { recognizer.close() }
            runCatching { barcodeScanner.close() }
        }
    }
}
