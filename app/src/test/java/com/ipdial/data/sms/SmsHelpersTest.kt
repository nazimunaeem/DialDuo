package com.ipdial.data.sms

import com.ipdial.service.sms.DefaultSmsHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmsHelpersTest {

    @Test
    fun extractOtp_handlesCommonEnglishAndBengaliFormats() {
        assertEquals(
            "482910",
            SmsOtpExtractor.extractOtp("Your bKash verification code is 482910. Do not share this code.")
        )
        assertEquals(
            "7319",
            SmsOtpExtractor.extractOtp("OTP: 7319 is your one-time PIN for Nagad login.")
        )
        assertEquals(
            "123456",
            SmsOtpExtractor.extractOtp("123456 is your Google verification code.")
        )
        assertEquals(
            "654321",
            SmsOtpExtractor.extractOtp("Use security code 654-321 to sign in.")
        )
        assertEquals(
            "908172",
            SmsOtpExtractor.extractOtp("আপনার ওটিপি কোড 908172। কারো সাথে শেয়ার করবেন না।")
        )
    }

    @Test
    fun extractOtp_ignoresNonOtpMessagesAmountsAndYears() {
        assertNull(SmsOtpExtractor.extractOtp("Hey, call me when you reach home around 8 pm."))
        assertNull(SmsOtpExtractor.extractOtp("Your balance is Tk 1500.00. Helpline 16247."))
        assertNull(SmsOtpExtractor.extractOtp("Annual code of conduct updated for 2026."))
    }

    @Test
    fun formatContactAsText_formatsSingleAndMultipleNumbers() {
        assertEquals(
            "Name: Alice Rahman\nPhone: 01712345678",
            ContactTextFormatter.formatContactAsText(
                name = "Alice Rahman",
                numbers = listOf("01712345678")
            )
        )
        assertEquals(
            "Name: Dhaka Office\nPhone 1: 01712345678\nPhone 2: 01812345678\nEmail: info@example.com",
            ContactTextFormatter.formatContactAsText(
                name = "Dhaka Office",
                numbers = listOf("01712345678", "01812345678", "01712345678"),
                email = "info@example.com"
            )
        )
    }

    @Test
    fun smsSegmentsCalculator_handlesGsmAndUnicode() {
        val empty = SmsSegmentsCalculator.calculate("")
        assertEquals(0, empty.segments)
        assertEquals(160, empty.remainingInSegment)
        assertFalse(empty.isUnicode)

        val gsmSingle = SmsSegmentsCalculator.calculate("Hello from DialDuo")
        assertEquals(1, gsmSingle.segments)
        assertEquals(18, gsmSingle.charCount)
        assertEquals(142, gsmSingle.remainingInSegment)
        assertFalse(gsmSingle.isUnicode)

        val gsmMulti = SmsSegmentsCalculator.calculate("A".repeat(161))
        assertEquals(2, gsmMulti.segments)
        assertFalse(gsmMulti.isUnicode)

        val unicodeSingle = SmsSegmentsCalculator.calculate("হ্যালো বন্ধু")
        assertEquals(1, unicodeSingle.segments)
        assertTrue(unicodeSingle.isUnicode)

        val unicodeMulti = SmsSegmentsCalculator.calculate("অ".repeat(71))
        assertEquals(2, unicodeMulti.segments)
        assertTrue(unicodeMulti.isUnicode)
    }

    @Test
    fun addressMatcher_normalizesPhoneNumbersAndAlphanumericSenders() {
        assertTrue(SmsAddressMatcher.matches("+880 1712-345678", "01712345678"))
        assertTrue(SmsAddressMatcher.matches("bKash", "BKASH"))
        assertFalse(SmsAddressMatcher.matches("01712345678", "01812345678"))
    }

    @Test
    fun shouldPromptDefaultSmsOnToggle_onlyPromptsWhenTurningOnAndNotDefault() {
        assertTrue(DefaultSmsHelper.shouldPromptDefaultSmsOnToggle(newEnabled = true, alreadyDefaultSms = false))
        assertFalse(DefaultSmsHelper.shouldPromptDefaultSmsOnToggle(newEnabled = true, alreadyDefaultSms = true))
        assertFalse(DefaultSmsHelper.shouldPromptDefaultSmsOnToggle(newEnabled = false, alreadyDefaultSms = false))
        assertFalse(DefaultSmsHelper.shouldPromptDefaultSmsOnToggle(newEnabled = false, alreadyDefaultSms = true))
    }
}
