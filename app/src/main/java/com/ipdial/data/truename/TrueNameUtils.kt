package com.ipdial.data.truename

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings
import com.google.i18n.phonenumbers.PhoneNumberUtil
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.GZIPInputStream

object TrueNameUtils {

    private val phoneUtil: PhoneNumberUtil by lazy { PhoneNumberUtil.getInstance() }

    /**
     * Extracts a dialable number from SIM numbers or SIP URIs such as
     * "sip:+8801712345678@sip.example.com" -> "+8801712345678".
     */
    fun extractNumberFromSipOrSim(rawHandle: String?): String {
        if (rawHandle.isNullOrBlank()) return ""
        var cleaned = rawHandle.trim()
        val lower = cleaned.lowercase(Locale.US)
        cleaned = when {
            lower.startsWith("sips:") -> cleaned.substring(5)
            lower.startsWith("sip:") -> cleaned.substring(4)
            lower.startsWith("tel:") -> cleaned.substring(4)
            else -> cleaned
        }
        val atIdx = cleaned.indexOf('@')
        if (atIdx >= 0) {
            cleaned = cleaned.substring(0, atIdx)
        }
        val semiIdx = cleaned.indexOf(';')
        if (semiIdx >= 0) {
            cleaned = cleaned.substring(0, semiIdx)
        }
        val stripped = cleaned.replace(Regex("[^+\\d]"), "")
        if (stripped.startsWith("00") && stripped.length > 7) {
            return "+" + stripped.substring(2)
        }
        return stripped
    }

    /**
     * Normalizes a national/local number for Truecaller onboarding OTP submission
     * (strips non-digits and leading '0' when length > 7).
     */
    fun normalizeNumberForOtp(rawInput: String): String {
        var digits = rawInput.replace(Regex("\\D"), "")
        if (digits.startsWith("0") && digits.length > 7) {
            digits = digits.substring(1)
        }
        return digits
    }

    /**
     * Computes a stable canonical primary key for Room storage and lookup.
     * Prefers E.164 format (via libphonenumber) whenever parseable so
     * "01712345678", "8801712345678", "+8801712345678", and SIP URIs converge
     * onto the exact same key.
     */
    fun canonicalKey(rawHandle: String?, defaultRegionIso: String = "BD"): String {
        val extracted = extractNumberFromSipOrSim(rawHandle)
        if (extracted.isBlank()) {
            return rawHandle.orEmpty().trim().lowercase(Locale.US)
        }
        val region = defaultRegionIso.trim().uppercase(Locale.US).ifBlank { "BD" }
        val e164 = runCatching {
            val parsed = phoneUtil.parse(extracted, region)
            if (phoneUtil.isPossibleNumber(parsed)) {
                phoneUtil.format(parsed, PhoneNumberUtil.PhoneNumberFormat.E164)
            } else {
                null
            }
        }.getOrNull()
        if (!e164.isNullOrBlank()) return e164

        val digits = extracted.filter { it.isDigit() }
        return when {
            extracted.startsWith("+") && digits.length >= 7 -> extracted
            digits.length >= 7 -> "digits:$digits"
            else -> extracted
        }
    }

    /**
     * Returns all candidate lookup keys (most specific to suffix fallback)
     * so cached entries hit consistently regardless of prefix differences.
     */
    fun lookupCandidateKeys(rawHandle: String?, defaultRegionIso: String = "BD"): List<String> {
        val extracted = extractNumberFromSipOrSim(rawHandle)
        if (extracted.isBlank()) return emptyList()
        val keys = LinkedHashSet<String>()
        keys.add(canonicalKey(extracted, defaultRegionIso))
        val digits = extracted.filter { it.isDigit() }
        if (digits.isNotBlank()) {
            keys.add(extracted)
            keys.add("digits:$digits")
            if (digits.length >= 10) {
                keys.add("d10:${digits.takeLast(10)}")
            }
            if (digits.length in 7..9) {
                keys.add("d:${digits}")
            }
        }
        return keys.toList()
    }

    fun isLookupablePhoneNumber(rawHandle: String?): Boolean {
        val extracted = extractNumberFromSipOrSim(rawHandle)
        val digits = extracted.filter { it.isDigit() }
        return digits.length in 7..15
    }

    fun isValidOtp(otp: String?): Boolean {
        val trimmed = otp?.trim().orEmpty()
        return trimmed.length in 4..10 && trimmed.all { it.isDigit() }
    }

    fun getCountryNameByIso(isoCode: String): String {
        val trimmed = isoCode.trim().uppercase(Locale.US)
        if (trimmed.isBlank()) return ""
        return runCatching {
            Locale.Builder().setRegion(trimmed).build().getDisplayCountry(Locale.ENGLISH)
        }.getOrDefault("").ifBlank { trimmed }
    }

    @SuppressLint("HardwareIds")
    fun getDeviceId(context: Context): String {
        return runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty().ifBlank { "dialduo_android_device" }
    }

    fun isGzipEncoded(bytes: ByteArray?): Boolean {
        return bytes != null && bytes.size > 1 &&
            bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()
    }

    fun decompressGzip(compressed: ByteArray): String {
        GZIPInputStream(ByteArrayInputStream(compressed)).use { gis ->
            return gis.readBytes().toString(StandardCharsets.UTF_8)
        }
    }

    fun isInternetAvailable(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val activeNetwork = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))
    }

    fun formatTrueNameDisplay(callerName: String): String {
        val trimmed = callerName.trim()
        return if (trimmed.isEmpty()) "" else "T $trimmed"
    }
}
