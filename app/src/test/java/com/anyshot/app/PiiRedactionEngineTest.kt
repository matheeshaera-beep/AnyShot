package com.anyshot.app

import com.anyshot.app.service.PiiKind
import com.anyshot.app.service.PiiRedactionEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PiiRedactionEngineTest {

    @Test
    fun detectsEmailsPhonesCardsOtpsAndHandles() {
        val sample = """
            Account email: jane.doe@example.org
            Support phone: +1 (415) 555-2671
            Card ending: 4532 1488 0343 6464
            Your verification OTP code is 849201
            Follow @anyshot_dev for updates
        """.trimIndent()

        val matches = PiiRedactionEngine.detectPiiMatches(sample)
        val kinds = matches.map { it.kind }.toSet()

        assertTrue("Expected email match", PiiKind.EMAIL in kinds)
        assertTrue("Expected phone match", PiiKind.PHONE in kinds)
        assertTrue("Expected payment card match", PiiKind.PAYMENT_CARD in kinds)
        assertTrue("Expected OTP match", PiiKind.OTP_CODE in kinds)
        assertTrue("Expected @handle match", PiiKind.HANDLE in kinds)

        assertEquals("jane.doe@example.org", matches.first { it.kind == PiiKind.EMAIL }.value)
        assertEquals("849201", matches.first { it.kind == PiiKind.OTP_CODE }.value)
        assertEquals("@anyshot_dev", matches.first { it.kind == PiiKind.HANDLE }.value)
    }

    @Test
    fun ignoresPlainNonSensitiveSentences() {
        val benign = "Meeting notes for Thursday at 3 PM in Conference Room B"
        val matches = PiiRedactionEngine.detectPiiMatches(benign)
        assertTrue("Expected zero PII matches for benign text, got $matches", matches.isEmpty())
    }

    @Test
    fun detects19DigitPaymentCardAndDoesNotDuplicateEmailDomainAsHandle() {
        val sample = "Receipt for alex@company.io card 1234-5678-9012-3456-785"
        val matches = PiiRedactionEngine.detectPiiMatches(sample)

        assertEquals(1, matches.count { it.kind == PiiKind.EMAIL })
        assertEquals(0, matches.count { it.kind == PiiKind.HANDLE })
        assertEquals(1, matches.count { it.kind == PiiKind.PAYMENT_CARD })
    }

    @Test
    fun rejectsNonLuhnOrderNumbersAsPaymentCards() {
        val sample = "Order reference 1234 5678 9012 3457 confirmed"
        val matches = PiiRedactionEngine.detectPiiMatches(sample)
        assertEquals(0, matches.count { it.kind == PiiKind.PAYMENT_CARD })
    }
}
