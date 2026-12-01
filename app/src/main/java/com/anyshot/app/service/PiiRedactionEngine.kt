package com.anyshot.app.service

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import kotlin.math.max
import kotlin.math.min
import com.anyshot.rust.AnyShotNative
import org.json.JSONArray
import java.nio.ByteBuffer

enum class PiiKind(val label: String) {
    EMAIL("Email"),
    PHONE("Phone"),
    PAYMENT_CARD("Card Number"),
    OTP_CODE("OTP Code"),
    HANDLE("@Handle")
}

data class PiiMatch(
    val kind: PiiKind,
    val value: String,
    val startIndex: Int,
    val endIndex: Int
)

data class SensitiveRegion(
    val id: Int,
    val kind: PiiKind,
    val matchedText: String,
    val bounds: Rect,
    val enabled: Boolean = true
)

enum class RedactionStyle {
    PIXELATE,
    BLACKOUT
}

/**
 * Pure Kotlin offline PII detection & permanent bitmap pixelation/blackout redactor.
 * Detects emails, phone numbers, 13–19 digit payment cards, OTP codes, and @handles.
 */
object PiiRedactionEngine {

    private val EMAIL_REGEX = Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}""")
    private val CARD_REGEX = Regex("""(?<!\d)(?:\d[ \-]?){13,19}(?!\d)""")
    private val PHONE_REGEX = Regex("""(?<!\d)(?:\+?\d{1,3}[\s.\-]?)?(?:\(?\d{2,4}\)?[\s.\-]?)\d{3,4}[\s.\-]?\d{3,4}(?!\d)""")
    private val CONTEXTUAL_OTP_REGEX = Regex(
        """(?i)(?:otp|code|pin|verification|passcode|token|2fa|security)[\s:\-#is]*(\d{4,8})\b"""
    )
    private val STANDALONE_OTP_REGEX = Regex("""(?<!\d)\d{6}(?!\d)""")
    private val HANDLE_REGEX = Regex("""(?<![A-Za-z0-9._%+\-])@[A-Za-z0-9_]{2,30}\b""")

    fun detectPiiMatches(text: String): List<PiiMatch> {
        if (text.isBlank()) return emptyList()
        if (AnyShotNative.isLoaded) {
            val nativeMatches = runCatching {
                val json = AnyShotNative.detectPiiJson(text)
                if (json.isBlank()) return@runCatching null
                val arr = JSONArray(json)
                val parsed = ArrayList<PiiMatch>(arr.length())
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val kind = when (obj.optString("kind")) {
                        "EMAIL" -> PiiKind.EMAIL
                        "PHONE" -> PiiKind.PHONE
                        "PAYMENT_CARD" -> PiiKind.PAYMENT_CARD
                        "OTP_CODE" -> PiiKind.OTP_CODE
                        "HANDLE" -> PiiKind.HANDLE
                        else -> continue
                    }
                    val utf8Bytes = text.toByteArray(Charsets.UTF_8)
                    val sByte = obj.optInt("start_byte", 0).coerceIn(0, utf8Bytes.size)
                    val eByte = obj.optInt("end_byte", sByte).coerceIn(sByte, utf8Bytes.size)
                    val sChar = String(utf8Bytes, 0, sByte, Charsets.UTF_8).length
                    val eChar = String(utf8Bytes, 0, eByte, Charsets.UTF_8).length
                    parsed.add(
                        PiiMatch(
                            kind = kind,
                            value = obj.optString("value"),
                            startIndex = sChar,
                            endIndex = eChar
                        )
                    )
                }
                parsed.sortedBy { it.startIndex }
            }.getOrNull()
            if (nativeMatches != null) return nativeMatches
        }
        val matches = mutableListOf<PiiMatch>()
        val occupiedRanges = mutableListOf<IntRange>()

        fun overlaps(range: IntRange): Boolean =
            occupiedRanges.any { existing -> range.first <= existing.last && existing.first <= range.last }

        fun addMatch(kind: PiiKind, value: String, range: IntRange) {
            if (!overlaps(range)) {
                occupiedRanges.add(range)
                matches.add(PiiMatch(kind, value, range.first, range.last + 1))
            }
        }

        // 1. Emails first (so @domain doesn't double-match as @handle)
        EMAIL_REGEX.findAll(text).forEach { m ->
            addMatch(PiiKind.EMAIL, m.value, m.range)
        }

        // 2. Payment cards (13-19 digits passing Luhn checksum, ignoring spaces/hyphens)
        CARD_REGEX.findAll(text).forEach { m ->
            val digitsOnly = m.value.filter { it.isDigit() }
            if (digitsOnly.length in 13..19 && isValidLuhn(digitsOnly)) {
                addMatch(PiiKind.PAYMENT_CARD, m.value.trim(), m.range)
            }
        }

        // 3. Phone numbers (7-15 digits, excluding pure 4-digit years or card numbers already claimed)
        PHONE_REGEX.findAll(text).forEach { m ->
            val digits = m.value.filter { it.isDigit() }
            val hasPhoneFormatting = m.value.contains('+') || m.value.contains('-') ||
                m.value.contains('(') || m.value.contains(' ')
            if (digits.length in 10..15 || (hasPhoneFormatting && digits.length in 7..15)) {
                addMatch(PiiKind.PHONE, m.value.trim(), m.range)
            }
        }

        // 4. Contextual OTP codes (4-8 digits preceded by OTP/code/verification keyword)
        CONTEXTUAL_OTP_REGEX.findAll(text).forEach { m ->
            val group = m.groups[1] ?: return@forEach
            addMatch(PiiKind.OTP_CODE, group.value, group.range)
        }

        // 5. Standalone 6-digit OTPs
        STANDALONE_OTP_REGEX.findAll(text).forEach { m ->
            addMatch(PiiKind.OTP_CODE, m.value, m.range)
        }

        // 6. @handles
        HANDLE_REGEX.findAll(text).forEach { m ->
            addMatch(PiiKind.HANDLE, m.value, m.range)
        }

        return matches.sortedBy { it.startIndex }
    }

    /**
     * Maps OCR text bounding boxes that contain sensitive PII tokens into padded redaction regions.
     */
    fun findSensitiveRegions(
        textBoxes: List<OcrTextBox>,
        imageWidth: Int,
        imageHeight: Int
    ): List<SensitiveRegion> {
        val regions = mutableListOf<SensitiveRegion>()
        var nextId = 1
        val pad = max(4, (min(imageWidth, imageHeight) * 0.006f).toInt())

        for (box in textBoxes) {
            val found = detectPiiMatches(box.text)
            if (found.isEmpty()) continue
            val expanded = Rect(
                (box.boundingBox.left - pad).coerceAtLeast(0),
                (box.boundingBox.top - pad).coerceAtLeast(0),
                (box.boundingBox.right + pad).coerceAtMost(imageWidth),
                (box.boundingBox.bottom + pad).coerceAtMost(imageHeight)
            )
            if (expanded.width() < 4 || expanded.height() < 4) continue

            // Avoid duplicating identical or heavily overlapping boxes from line + element overlap
            val alreadyCovered = regions.any { existing ->
                Rect.intersects(existing.bounds, expanded) &&
                    existing.bounds.contains(expanded)
            }
            if (!alreadyCovered) {
                regions.add(
                    SensitiveRegion(
                        id = nextId++,
                        kind = found.first().kind,
                        matchedText = found.first().value,
                        bounds = expanded,
                        enabled = true
                    )
                )
            }
        }
        return regions
    }

    internal fun isValidLuhn(digits: String): Boolean {
        if (digits.length < 13 || digits.any { !it.isDigit() }) return false
        var sum = 0
        var doubleDigit = false
        for (i in digits.length - 1 downTo 0) {
            var d = digits[i] - '0'
            if (doubleDigit) {
                d *= 2
                if (d > 9) d -= 9
            }
            sum += d
            doubleDigit = !doubleDigit
        }
        return sum % 10 == 0
    }

    /**
     * Applies permanent blackout or pixelation (mosaic) boxes to a mutable copy of [source].
     * Defaults to BLACKOUT because pixelation on small fonts/OTPs can be partially reversible.
     */
    fun applyPermanentRedaction(
        source: Bitmap,
        regions: List<Rect>,
        style: RedactionStyle = RedactionStyle.BLACKOUT
    ): Bitmap {
        val out = source.copy(Bitmap.Config.ARGB_8888, true)
        if (AnyShotNative.isLoaded && regions.isNotEmpty()) {
            val nativeOut = runCatching {
                val buf = ByteBuffer.allocate(out.byteCount)
                out.copyPixelsToBuffer(buf)
                val regionsJson = regions.joinToString(prefix = "[", postfix = "]") { r ->
                    "{\"left\":${r.left},\"top\":${r.top},\"right\":${r.right},\"bottom\":${r.bottom}}"
                }
                val redacted = AnyShotNative.redactRgba(buf.array(), out.width, out.height, regionsJson, if (style == RedactionStyle.BLACKOUT) 1 else 0)
                if (redacted != null && redacted.size == out.byteCount) {
                    out.copyPixelsFromBuffer(ByteBuffer.wrap(redacted))
                    out
                } else null
            }.getOrNull()
            if (nativeOut != null) return nativeOut
        }
        val canvas = Canvas(out)
        val blackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            this.style = Paint.Style.FILL
        }
        val nearestPaint = Paint().apply {
            isFilterBitmap = false
            isAntiAlias = false
        }

        for (rawRect in regions) {
            val rect = Rect(
                rawRect.left.coerceIn(0, out.width),
                rawRect.top.coerceIn(0, out.height),
                rawRect.right.coerceIn(0, out.width),
                rawRect.bottom.coerceIn(0, out.height)
            )
            if (rect.width() <= 1 || rect.height() <= 1) continue

            if (style == RedactionStyle.BLACKOUT) {
                canvas.drawRect(rect, blackPaint)
            } else {
                val crop = runCatching {
                    Bitmap.createBitmap(out, rect.left, rect.top, rect.width(), rect.height())
                }.getOrNull() ?: continue
                val blockSize = max(10, min(rect.width(), rect.height()) / 4)
                val smallW = (rect.width() / blockSize).coerceAtLeast(2)
                val smallH = (rect.height() / blockSize).coerceAtLeast(2)
                val down = Bitmap.createScaledBitmap(crop, smallW, smallH, false)
                canvas.drawBitmap(down, null, rect, nearestPaint)
                if (!down.isRecycled) down.recycle()
                if (!crop.isRecycled) crop.recycle()
            }
        }
        return out
    }
}
