package com.ipdial.data.sms

import java.util.Locale

data class SmsSmartMetadata(
    val otpCode: String? = null,
    val url: String? = null,
    val isMapsUrl: Boolean = false,
    val referenceCode: String? = null,
    val callbackNumber: String? = null
)

/**
 * Pure JVM-testable extractor for smart SMS notification actions:
 * OTP codes, web/map links, transaction/order reference IDs, and callback numbers.
 */
object SmsSmartExtractor {

    private val urlRegex = Regex("""(?i)\b(https?://[^\s<>"{}|\\^`\[\]]+)""")
    private val refCodeRegex = Regex(
        """(?i)\b(?:trx\s*id|txn\s*id|transaction\s*(?:id|no\.?|ref)|ref(?:erence)?\s*(?:id|no\.?|code)?|order\s*(?:id|no\.?|#)|tracking\s*(?:id|no\.?|code)?|pnr)\s*[:#=\-]?\s*([A-Z0-9][A-Z0-9\-]{4,19})\b"""
    )
    private val phoneRegex = Regex("""(?<!(?:\d|\d\.))(\+?\d[\d\- ]{6,14}\d)(?!(?:\d|\.\d))""")

    fun analyze(body: String, senderAddress: String = ""): SmsSmartMetadata {
        val text = body.trim()
        if (text.isEmpty()) return SmsSmartMetadata()

        val otp = SmsOtpExtractor.extractOtp(text)
        val url = extractFirstUrl(text)
        val maps = url != null && isMapsUrl(url)
        val refCode = if (otp == null) extractReferenceCode(text) else null
        val callback = extractCallbackNumber(text, senderAddress, otp)
        return SmsSmartMetadata(
            otpCode = otp,
            url = url,
            isMapsUrl = maps,
            referenceCode = refCode,
            callbackNumber = callback
        )
    }

    fun extractFirstUrl(body: String): String? {
        val raw = urlRegex.find(body)?.groupValues?.getOrNull(1) ?: return null
        return raw.trimEnd('.', ',', ';', ')', ']', '!', '?')
            .takeIf { it.length > 8 }
    }

    fun isMapsUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        return lower.startsWith("geo:") ||
            lower.contains("maps.google.") ||
            lower.contains("google.com/maps") ||
            lower.contains("goo.gl/maps") ||
            lower.contains("maps.app.goo.gl")
    }

    fun extractReferenceCode(body: String): String? {
        val match = refCodeRegex.find(body) ?: return null
        val candidate = match.groupValues[1].trim()
        if (candidate.length !in 5..20) return null
        if (!candidate.any { it.isDigit() }) return null
        return candidate
    }

    fun extractCallbackNumber(
        body: String,
        senderAddress: String,
        otpCode: String? = null
    ): String? {
        val senderKey = SmsAddressMatcher.normalizeKey(senderAddress)
        val otpDigits = otpCode?.filter { it.isDigit() }.orEmpty()
        for (match in phoneRegex.findAll(body)) {
            val raw = match.groupValues[1].trim()
            val digits = raw.filter { it.isDigit() }
            if (digits.length !in 7..15) continue
            if (otpDigits.isNotEmpty() && digits == otpDigits) continue
            val candidateKey = SmsAddressMatcher.normalizeKey(raw)
            if (senderKey.isNotEmpty() && candidateKey == senderKey) continue
            // Skip plain dates like 2026-12-24 or amounts with commas
            if (Regex("""^\d{4}-\d{2}-\d{2}$""").matches(raw)) continue
            return raw.replace(Regex("""\s+"""), " ")
        }
        return null
    }
}
