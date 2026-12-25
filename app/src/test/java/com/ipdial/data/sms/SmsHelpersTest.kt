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

    @Test
    fun trueNameHelper_filtersOutAlphanumericSendersAndShortcodes() {
        assertTrue(SmsTrueNameHelper.isEligibleSender("+8801712345678"))
        assertTrue(SmsTrueNameHelper.isEligibleSender("01712-345678"))
        assertFalse(SmsTrueNameHelper.isEligibleSender(""))
        assertFalse(SmsTrueNameHelper.isEligibleSender("bKash"))
        assertFalse(SmsTrueNameHelper.isEligibleSender("GP-1234567"))
        assertFalse(SmsTrueNameHelper.isEligibleSender("16247"))
    }

    @Test
    fun trueNameHelper_formatsNotificationSubTextTitleAndSpamBanner() {
        assertNull(SmsTrueNameHelper.formatNotificationSubText(isTrueName = false, isSpam = false, spamScore = 0))
        assertEquals(
            "TrueName",
            SmsTrueNameHelper.formatNotificationSubText(isTrueName = true, isSpam = false, spamScore = 0)
        )
        assertEquals(
            "Likely Spam · TrueName",
            SmsTrueNameHelper.formatNotificationSubText(isTrueName = true, isSpam = true, spamScore = 0)
        )
        assertEquals(
            "Spam (42) · TrueName",
            SmsTrueNameHelper.formatNotificationSubText(isTrueName = true, isSpam = true, spamScore = 42)
        )
        assertEquals(
            "⚠ Loan Promo",
            SmsTrueNameHelper.formatNotificationTitle("Loan Promo", "01700000000", isSpam = true, spamScore = 10)
        )
        assertEquals(
            "Alice",
            SmsTrueNameHelper.formatNotificationTitle("Alice", "01700000000", isSpam = false, spamScore = 0)
        )
        assertEquals(
            "Telemarketer · Spam score 42 · Dhaka",
            SmsTrueNameHelper.formatSpamBannerDetail("Telemarketer", 42, "Dhaka")
        )
        assertEquals(
            "Reported as likely spam by TrueName",
            SmsTrueNameHelper.formatSpamBannerDetail("", 0, "")
        )
    }

    @Test
    fun insertFormatters_formatsLocationMeetingAndOwnNumber() {
        assertEquals(
            "https://maps.google.com/?q=23.793700,90.406600",
            SmsInsertFormatters.formatMapsCoordsUrl(23.7937, 90.4066)
        )
        assertEquals(
            "My location:\nBanani, Dhaka\nhttps://maps.google.com/?q=23.793700,90.406600",
            SmsInsertFormatters.formatLocationText(23.7937, 90.4066, "Banani, Dhaka", 12f)
        )
        assertEquals(
            "Location: Dhanmondi Lake\nhttps://maps.google.com/?q=Dhanmondi+Lake",
            SmsInsertFormatters.formatPlaceLinkText("Dhanmondi Lake")
        )
        assertEquals(
            "Meeting: Project Sync\nWhen: Tue 3:00 PM\nWhere: Gulshan Office\nNote: Bring notes",
            SmsInsertFormatters.formatMeetingText("Project Sync", "Tue 3:00 PM", "Gulshan Office", "Bring notes")
        )
        assertEquals(
            "My number (SIM 1): +8801712345678",
            SmsInsertFormatters.formatMyNumberText("+8801712345678", "SIM 1")
        )
        assertEquals(
            "+880 1712-345678",
            SmsInsertFormatters.extractPhoneNumberCandidate("Grameenphone · +880 1712-345678")
        )
        assertNull(SmsInsertFormatters.extractPhoneNumberCandidate("SIM 1 · Carrier"))
    }

    @Test
    fun smartExtractor_detectsMapsLinkUrlReferenceAndCallbackNumber() {
        val mapMsg = SmsSmartExtractor.analyze(
            body = "Meet me here: https://maps.google.com/?q=23.793700,90.406600.",
            senderAddress = "01712345678"
        )
        assertEquals("https://maps.google.com/?q=23.793700,90.406600", mapMsg.url)
        assertTrue(mapMsg.isMapsUrl)
        assertNull(mapMsg.otpCode)

        val trxMsg = SmsSmartExtractor.analyze(
            body = "Cash In Tk 500.00 received from 01811223344. TrxID: BL94X8Q2KP.",
            senderAddress = "bKash"
        )
        assertEquals("BL94X8Q2KP", trxMsg.referenceCode)
        assertEquals("01811223344", trxMsg.callbackNumber)
        assertNull(trxMsg.otpCode)

        val otpMsg = SmsSmartExtractor.analyze(
            body = "Your verification code is 482910. Never share this code.",
            senderAddress = "bKash"
        )
        assertEquals("482910", otpMsg.otpCode)
        assertNull(otpMsg.referenceCode)
    }

    @Test
    fun scheduleHelper_validatesFutureTimeComputesPresetsAndFiltersByAddress() {
        val now = 1_766_560_000_000L
        assertFalse(SmsScheduleHelper.isValidFutureTime(now, now))
        assertFalse(SmsScheduleHelper.isValidFutureTime(now + 5_000L, now))
        assertTrue(SmsScheduleHelper.isValidFutureTime(now + 60_000L, now))

        val tonight = SmsScheduleHelper.computeTonight8PmMs(now)
        val tomorrow = SmsScheduleHelper.computeTomorrow9AmMs(now)
        assertTrue(tonight > now)
        assertTrue(tomorrow > now)

        val items = listOf(
            ScheduledSms("2", "+8801712345678", "Alice", "Later", 1, now + 120_000L, now),
            ScheduledSms("3", "01811223344", "Bob", "Other", 1, now + 30_000L, now),
            ScheduledSms("1", "01712-345678", "Alice", "Soon", 1, now + 60_000L, now)
        )
        val filtered = SmsScheduleHelper.filterForAddress(items, "01712345678")
        assertEquals(listOf("1", "2"), filtered.map { it.id })
    }
}
