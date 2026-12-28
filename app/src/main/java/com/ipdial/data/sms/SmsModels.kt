package com.ipdial.data.sms

import android.net.Uri

enum class SmsFilter(val label: String) {
    ALL("All"),
    UNREAD("Unread"),
    OTP("OTP"),
    CONTACTS("Contacts")
}

data class SmsConversation(
    val threadId: Long,
    val address: String,
    val displayName: String,
    val snippet: String,
    val timestampMs: Long,
    val unreadCount: Int,
    val messageCount: Int,
    val subscriptionId: Int = -1,
    val isOtp: Boolean = false,
    val otpCode: String? = null,
    val isSavedContact: Boolean = false,
    val isTrueName: Boolean = false,
    val trueNameSpamScore: Int = 0,
    val trueNameIsSpam: Boolean = false,
    val trueNameSpamType: String = "",
    val trueNameAddress: String = "",
    val trueNameImageUrl: String = "",
    val contactId: String = "",
    val contactPhotoUri: Uri? = null,
    val isOutgoingLast: Boolean = false
) {
    val isTrueNameSpam: Boolean
        get() = isTrueName && SmsTrueNameHelper.isSpamEntry(trueNameIsSpam, trueNameSpamScore)
}

data class SmsMessage(
    val id: Long,
    val threadId: Long,
    val address: String,
    val body: String,
    val timestampMs: Long,
    val type: Int,
    val read: Boolean,
    val subscriptionId: Int = -1,
    val status: Int = -1,
    val otpCode: String? = null
) {
    /** Matches Telephony.Sms.MESSAGE_TYPE_INBOX (1). */
    val isIncoming: Boolean get() = type == 1

    /** Matches Telephony.Sms.MESSAGE_TYPE_FAILED (5). */
    val isFailed: Boolean get() = type == 5

    /** Matches Telephony.Sms.MESSAGE_TYPE_QUEUED (6) or OUTBOX (4). */
    val isPending: Boolean get() = type == 4 || type == 6
}

data class SmsSegmentInfo(
    val charCount: Int,
    val segments: Int,
    val remainingInSegment: Int,
    val isUnicode: Boolean
)

/**
 * Pure JVM-testable OTP / verification code detector for SMS messages.
 * Supports English and Bengali banking/carrier/2FA formats while ignoring
 * years, monetary amounts, and plain phone numbers.
 */
object SmsOtpExtractor {

    private val keywordRegex = Regex(
        pattern = """(?i)\b(otp|one[\s-]?time|code|pin|passcode|password|verification|verify|verifying|security|auth|2fa|login|sign[\s-]?in|signin|secret|token)\b|(?:ওটিপি|কোড|পিন|ভেরিফিকেশন)""",
    )

    private val strongCodeBeforeOrAfterRegex = Regex(
        pattern = """(?i)(?:otp|one[\s-]?time\s*(?:password|passcode|code|pin)|verification\s*code|security\s*code|login\s*code|passcode|pin|code|token|ওটিপি|কোড|পিন)[\s:=is\-–—#]*([0-9]{4,8}|[0-9]{3}[\s-][0-9]{3})(?!\d)""",
    )

    private val codeBeforeKeywordRegex = Regex(
        pattern = """(?i)(?<!\d)([0-9]{4,8}|[0-9]{3}[\s-][0-9]{3})\s+(?:is\s+your|is\s+the|otp|verification|security|login|code|pin)""",
    )

    private val fallbackDigitsRegex = Regex("""(?<![\d.+/-])(\d{4,8})(?![\d./-])""")

    private val yearRegex = Regex("""^(19|20)\d{2}$""")
    private val currencyContextRegex = Regex("""(?i)(?:tk\.?|bdt|৳|\$|usd|eur|inr|rs\.?|amount|balance|bal|paid|sent|received|fee|charge)\s*[:\-]?\s*$""")
    private val phoneContextRegex = Regex("""(?i)(?:call|helpline|dial|phone|hotline|contact|tel|number|mobile|ph)\s*[:\-]?\s*$""")

    fun extractOtp(body: String): String? {
        val text = body.trim()
        if (text.isEmpty()) return null
        if (!keywordRegex.containsMatchIn(text)) return null

        // Check explicit "code is 123456" / "OTP: 4829" / "কোড 1234" patterns first.
        strongCodeBeforeOrAfterRegex.findAll(text).forEach { match ->
            val raw = match.groupValues[1]
            val normalized = raw.filter { it.isDigit() }
            if (isPlausibleOtp(normalized, text, match.range.first)) {
                return normalized
            }
        }

        // Check "123456 is your verification code" style.
        codeBeforeKeywordRegex.findAll(text).forEach { match ->
            val raw = match.groupValues[1]
            val normalized = raw.filter { it.isDigit() }
            if (isPlausibleOtp(normalized, text, match.range.first)) {
                return normalized
            }
        }

        // Fallback: first plausible 4–8 digit standalone token in a message with OTP keywords.
        fallbackDigitsRegex.findAll(text).forEach { match ->
            val normalized = match.groupValues[1]
            if (isPlausibleOtp(normalized, text, match.range.first)) {
                return normalized
            }
        }

        return null
    }

    private fun isPlausibleOtp(digits: String, fullText: String, matchStart: Int): Boolean {
        if (digits.length !in 4..8) return false
        if (digits.length == 4 && yearRegex.matches(digits)) {
            val before = fullText.substring(0, matchStart)
            // Only skip 4-digit years when followed by date separators or no direct colon/OTP label right before.
            val hasExplicitOtpLabel = Regex("""(?i)(otp|pin|code|ওটিপি|কোড|পিন)[\s:=is\-]*$""").containsMatchIn(before)
            if (!hasExplicitOtpLabel) return false
        }
        val prefix = fullText.substring((matchStart - 20).coerceAtLeast(0), matchStart)
        if (currencyContextRegex.containsMatchIn(prefix)) return false
        if (phoneContextRegex.containsMatchIn(prefix)) return false
        return true
    }
}

/**
 * Formats contact info cleanly as shareable plain text for inserting into SMS drafts.
 */
object ContactTextFormatter {
    fun formatContactAsText(
        name: String,
        numbers: List<String>,
        email: String = ""
    ): String {
        val cleanName = name.trim()
        val cleanNumbers = numbers.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val cleanEmail = email.trim()

        return buildList {
            if (cleanName.isNotEmpty()) add("Name: $cleanName")
            when (cleanNumbers.size) {
                0 -> Unit
                1 -> add("Phone: ${cleanNumbers.first()}")
                else -> cleanNumbers.forEachIndexed { idx, num ->
                    add("Phone ${idx + 1}: $num")
                }
            }
            if (cleanEmail.isNotEmpty()) add("Email: $cleanEmail")
        }.joinToString("\n")
    }
}

/**
 * Calculates GSM-7 vs UCS-2 SMS segment counts for live composer feedback.
 */
object SmsSegmentsCalculator {
    private const val GSM_BASIC_CHARS =
        "@£$¥èéùìòÇ\nØø\rÅåΔ_ΦΓΛΩΠΨΣΘΞ\u001BÆæßÉ !\"#¤%&'()*+,-./0123456789:;<=>?¡ABCDEFGHIJKLMNOPQRSTUVWXYZÄÖÑÜ§¿abcdefghijklmnopqrstuvwxyzäöñüà"
    private const val GSM_EXTENDED_CHARS = "^{}\\[~]|€"

    fun calculate(text: String): SmsSegmentInfo {
        if (text.isEmpty()) {
            return SmsSegmentInfo(
                charCount = 0,
                segments = 0,
                remainingInSegment = 160,
                isUnicode = false
            )
        }
        var isUnicode = false
        var septets = 0
        for (ch in text) {
            when {
                ch in GSM_BASIC_CHARS -> septets += 1
                ch in GSM_EXTENDED_CHARS -> septets += 2
                else -> {
                    isUnicode = true
                    break
                }
            }
        }
        return if (isUnicode) {
            val len = text.length
            val perSingle = 70
            val perMulti = 67
            if (len <= perSingle) {
                SmsSegmentInfo(len, 1, perSingle - len, true)
            } else {
                val segs = (len + perMulti - 1) / perMulti
                SmsSegmentInfo(len, segs, segs * perMulti - len, true)
            }
        } else {
            val perSingle = 160
            val perMulti = 153
            if (septets <= perSingle) {
                SmsSegmentInfo(septets, 1, perSingle - septets, false)
            } else {
                val segs = (septets + perMulti - 1) / perMulti
                SmsSegmentInfo(septets, segs, segs * perMulti - septets, false)
            }
        }
    }
}

/**
 * Matches SMS addresses across phone number formats (+880 / 01...) and
 * alphanumeric sender IDs (e.g., "bKash", "NAGAD", "GP").
 */
object SmsAddressMatcher {
    fun normalizeKey(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val hasLetter = trimmed.any { it.isLetter() }
        if (hasLetter) return trimmed.lowercase()
        val digits = trimmed.filter { it.isDigit() }
        return if (digits.length > 10) digits.takeLast(10) else digits
    }

    fun matches(a: String, b: String): Boolean {
        val ka = normalizeKey(a)
        val kb = normalizeKey(b)
        return ka.isNotEmpty() && ka == kb
    }
}

/**
 * Pure JVM-testable helpers for TrueName Caller ID integration inside SMS.
 * Ensures alphanumeric sender IDs (e.g., "bKash", "GP-1234567") are never sent
 * to TrueName lookup and keeps spam/notification formatting consistent.
 */
object SmsTrueNameHelper {

    fun isEligibleSender(address: String?): Boolean {
        val trimmed = address?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        if (trimmed.any { it.isLetter() }) return false
        val digits = trimmed.filter { it.isDigit() }
        return digits.length in 7..15
    }

    fun isSpamEntry(isSpam: Boolean, spamScore: Int): Boolean =
        isSpam || spamScore > 0

    fun formatNotificationSubText(
        isTrueName: Boolean,
        isSpam: Boolean,
        spamScore: Int
    ): String? {
        if (!isTrueName) return null
        return when {
            isSpamEntry(isSpam, spamScore) && spamScore > 0 -> "Spam ($spamScore) · TrueName"
            isSpamEntry(isSpam, spamScore) -> "Likely Spam · TrueName"
            else -> "TrueName"
        }
    }

    fun formatNotificationTitle(
        resolvedName: String,
        senderAddress: String,
        isSpam: Boolean,
        spamScore: Int
    ): String {
        val base = resolvedName.trim().ifBlank { senderAddress.trim().ifBlank { "New Message" } }
        return if (isSpamEntry(isSpam, spamScore) && !base.startsWith("⚠")) {
            "⚠ $base"
        } else {
            base
        }
    }

    fun formatSpamBannerDetail(
        spamType: String,
        spamScore: Int,
        address: String
    ): String {
        val parts = buildList {
            val type = spamType.trim()
            if (type.isNotEmpty()) add(type)
            if (spamScore > 0) add("Spam score $spamScore")
            val loc = address.trim()
            if (loc.isNotEmpty()) add(loc)
        }
        return if (parts.isNotEmpty()) {
            parts.joinToString(" · ")
        } else {
            "Reported as likely spam by TrueName"
        }
    }
}

/**
 * Pure JVM-testable styling metadata so SMS notifications look visually distinct
 * from voice/missed-call notifications (teal for messages, blue for OTP, red for spam).
 */
object SmsNotificationStyle {
    const val COLOR_DEFAULT_SMS = 0xFF00897B.toInt()
    const val COLOR_OTP_SMS = 0xFF1D4ED8.toInt()
    const val COLOR_SPAM_SMS = 0xFFDC2626.toInt()

    fun resolveAccentColor(isSpam: Boolean, hasOtp: Boolean): Int = when {
        isSpam -> COLOR_SPAM_SMS
        hasOtp -> COLOR_OTP_SMS
        else -> COLOR_DEFAULT_SMS
    }

    fun resolveSubText(
        trueNameSubText: String?,
        hasOtp: Boolean
    ): String? = when {
        trueNameSubText != null && hasOtp -> "OTP · $trueNameSubText"
        trueNameSubText != null -> trueNameSubText
        hasOtp -> "Verification code"
        else -> null
    }

    fun resolveAvatarLabel(
        displayName: String,
        isSpam: Boolean
    ): String {
        if (isSpam) return "!"
        val clean = displayName.trim()
        if (clean.isEmpty()) return "M"
        val words = clean.split(Regex("""\s+""")).filter { it.isNotEmpty() }
        val letters = words.mapNotNull { word -> word.firstOrNull { it.isLetter() } }
        return when {
            letters.size >= 2 -> "${letters[0]}${letters[1]}".uppercase()
            letters.size == 1 -> {
                val firstWordLetters = words.firstOrNull()?.filter { it.isLetter() }.orEmpty()
                if (firstWordLetters.length >= 2) firstWordLetters.take(2).uppercase()
                else letters[0].uppercase()
            }
            else -> {
                val digits = clean.filter { it.isDigit() }
                if (digits.length >= 2) digits.takeLast(2)
                else digits.ifEmpty { "M" }
            }
        }
    }
}

