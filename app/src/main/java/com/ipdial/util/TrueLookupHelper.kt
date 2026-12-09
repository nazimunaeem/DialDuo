package com.ipdial.util

import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallLogEntry
import com.ipdial.data.model.Contact
import com.ipdial.data.repository.ContactsRepository
import com.ipdial.ui.screens.cleanDisplayName
import com.ipdial.ui.screens.cleanUri
import com.ipdial.ui.screens.formatDisplayNumber
import com.ipdial.ui.screens.resolveCallbackTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

data class NumberLookupMeta(
    val normalizedDisplay: String,
    val internationalNumber: String,
    val countryName: String,
    val countryIso: String,
    val carrierName: String?,
    val numberKind: String
)

data class ScrollLookupResult(
    val contact: Contact? = null,
    val historyDisplayName: String? = null,
    val meta: NumberLookupMeta? = null
)

data class InAppLookupResult(
    val rawInput: String,
    val displayName: String,
    val formattedNumber: String,
    val contact: Contact?,
    val cachedLogName: String?,
    val organization: String?,
    val meta: NumberLookupMeta?,
    val totalCalls: Int,
    val incomingCalls: Int,
    val outgoingCalls: Int,
    val missedCalls: Int,
    val lastCallTimestampMs: Long?
)

object TrueLookupHelper {

    private data class CountryDialPrefix(
        val dialCode: String,
        val iso: String,
        val name: String
    )

    private val COUNTRY_PREFIXES = listOf(
        CountryDialPrefix("880", "BD", "Bangladesh"),
        CountryDialPrefix("971", "AE", "United Arab Emirates"),
        CountryDialPrefix("966", "SA", "Saudi Arabia"),
        CountryDialPrefix("974", "QA", "Qatar"),
        CountryDialPrefix("965", "KW", "Kuwait"),
        CountryDialPrefix("968", "OM", "Oman"),
        CountryDialPrefix("973", "BH", "Bahrain"),
        CountryDialPrefix("60", "MY", "Malaysia"),
        CountryDialPrefix("65", "SG", "Singapore"),
        CountryDialPrefix("91", "IN", "India"),
        CountryDialPrefix("92", "PK", "Pakistan"),
        CountryDialPrefix("94", "LK", "Sri Lanka"),
        CountryDialPrefix("977", "NP", "Nepal"),
        CountryDialPrefix("44", "GB", "United Kingdom"),
        CountryDialPrefix("49", "DE", "Germany"),
        CountryDialPrefix("33", "FR", "France"),
        CountryDialPrefix("39", "IT", "Italy"),
        CountryDialPrefix("61", "AU", "Australia"),
        CountryDialPrefix("81", "JP", "Japan"),
        CountryDialPrefix("82", "KR", "South Korea"),
        CountryDialPrefix("86", "CN", "China"),
        CountryDialPrefix("1", "US", "United States / Canada")
    )

    /**
     * Normalizes a call log URI / phone string into a digit-based key for caching
     * scroll-time caller lookups, matching ContactsRepository suffix semantics.
     */
    fun normalizeLookupCacheKey(rawNumber: String?): String {
        val target = resolveCallbackTarget(rawNumber) ?: return ""
        val digits = target.filter { it.isDigit() }
        if (digits.length < 3) return ""
        return if (digits.length > 10) digits.takeLast(10) else digits
    }

    fun resolveCountryIso(context: Context): String {
        return try {
            val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            val networkIso = tm?.networkCountryIso?.trim().orEmpty()
            val simIso = tm?.simCountryIso?.trim().orEmpty()
            val localeIso = Locale.getDefault().country.trim()
            networkIso.ifBlank { simIso }.ifBlank { localeIso }.uppercase(Locale.US)
        } catch (_: Throwable) {
            Locale.getDefault().country.trim().uppercase(Locale.US)
        }
    }

    /**
     * Inspects a dialable number or SIP address locally inside DialDuo to derive
     * country/region, carrier/network (including BD operators & IPTSPs), and line type.
     */
    fun inspectPhoneNumber(rawNumber: String?, defaultCountryIso: String = ""): NumberLookupMeta? {
        val target = resolveCallbackTarget(rawNumber) ?: return null
        val trimmed = target.trim()
        val hasLetters = trimmed.any { it.isLetter() }
        val digits = trimmed.filter { it.isDigit() }

        if (hasLetters || trimmed.contains("@")) {
            return NumberLookupMeta(
                normalizedDisplay = trimmed,
                internationalNumber = trimmed,
                countryName = "Internet / SIP",
                countryIso = "",
                carrierName = "SIP / VoIP",
                numberKind = "SIP Address"
            )
        }

        if (digits.isEmpty()) return null

        val iso = defaultCountryIso.trim().uppercase(Locale.US)
        val explicitIntlDigits = when {
            trimmed.startsWith("+") -> digits
            trimmed.startsWith("00") && digits.length > 4 -> digits.drop(2)
            else -> null
        }

        if (explicitIntlDigits != null) {
            val matchedPrefix = COUNTRY_PREFIXES.firstOrNull { explicitIntlDigits.startsWith(it.dialCode) }
            if (matchedPrefix != null) {
                val nationalDigits = explicitIntlDigits.removePrefix(matchedPrefix.dialCode)
                val carrier = if (matchedPrefix.iso == "BD") {
                    detectBangladeshCarrier(nationalDigits)
                } else {
                    null
                }
                val kind = if (matchedPrefix.iso == "BD") {
                    detectBangladeshNumberKind(nationalDigits)
                } else {
                    "International"
                }
                return NumberLookupMeta(
                    normalizedDisplay = formatDisplayNumber("+$explicitIntlDigits"),
                    internationalNumber = "+$explicitIntlDigits",
                    countryName = "${matchedPrefix.name} (+${matchedPrefix.dialCode})",
                    countryIso = matchedPrefix.iso,
                    carrierName = carrier,
                    numberKind = kind
                )
            }
            return NumberLookupMeta(
                normalizedDisplay = formatDisplayNumber("+$explicitIntlDigits"),
                internationalNumber = "+$explicitIntlDigits",
                countryName = "International",
                countryIso = "",
                carrierName = null,
                numberKind = "Phone"
            )
        }

        // Local number heuristics (Bangladesh or device SIM/network region)
        val isLikelyBd = iso == "BD" ||
            (digits.length == 11 && digits.startsWith("01")) ||
            (digits.length in 10..11 && digits.startsWith("096"))
        if (isLikelyBd) {
            val bdCarrier = detectBangladeshCarrier(digits)
            val bdKind = detectBangladeshNumberKind(digits)
            val intl = when {
                digits.startsWith("0") && digits.length >= 9 -> "+88$digits"
                digits.startsWith("1") && digits.length == 10 -> "+880$digits"
                else -> digits
            }
            return NumberLookupMeta(
                normalizedDisplay = formatDisplayNumber(trimmed),
                internationalNumber = intl,
                countryName = "Bangladesh (+880)",
                countryIso = "BD",
                carrierName = bdCarrier,
                numberKind = bdKind
            )
        }

        val regionName = if (iso.length == 2) {
            Locale("", iso).getDisplayCountry(Locale.ENGLISH).ifBlank { iso }
        } else {
            "Local / Extension"
        }
        val kind = if (digits.length <= 5) "Extension / Short Code" else "Local Number"
        return NumberLookupMeta(
            normalizedDisplay = formatDisplayNumber(trimmed),
            internationalNumber = trimmed,
            countryName = regionName,
            countryIso = iso,
            carrierName = null,
            numberKind = kind
        )
    }

    private fun detectBangladeshCarrier(rawNational: String): String? {
        val local = rawNational.let { d ->
            if (d.startsWith("0")) d else if (d.length >= 10 && (d.startsWith("1") || d.startsWith("96"))) "0$d" else d
        }
        return when {
            local.startsWith("017") || local.startsWith("013") -> "Grameenphone"
            local.startsWith("018") -> "Robi"
            local.startsWith("016") -> "Airtel"
            local.startsWith("019") || local.startsWith("014") -> "Banglalink"
            local.startsWith("015") -> "Teletalk"
            local.startsWith("096") -> "BD IP Phone (IPTSP)"
            local.startsWith("02") -> "BTCL Landline"
            else -> null
        }
    }

    private fun detectBangladeshNumberKind(rawNational: String): String {
        val local = rawNational.let { d ->
            if (d.startsWith("0")) d else if (d.length >= 10 && (d.startsWith("1") || d.startsWith("96"))) "0$d" else d
        }
        return when {
            local.startsWith("01") && local.length == 11 -> "Mobile"
            local.startsWith("096") -> "IP Telephony"
            local.startsWith("02") -> "Landline"
            local.length <= 5 -> "Short Code"
            else -> "National"
        }
    }

    /**
     * Scans call-history entries for any previously observed caller name / SIP CNAM
     * associated with the same normalized phone number.
     */
    fun resolveCachedNameFromHistory(rawNumber: String?, entries: List<CallLogEntry>): String? {
        val target = resolveCallbackTarget(rawNumber) ?: return null
        val targetDigits = target.filter { it.isDigit() }
        val targetKey = normalizeLookupCacheKey(rawNumber)

        for (entry in entries) {
            val candidateUri = cleanUri(entry.remoteUri)
            val candidateDigits = candidateUri.filter { it.isDigit() }
            val matches = when {
                candidateUri.equals(target, ignoreCase = true) -> true
                targetKey.isNotEmpty() && normalizeLookupCacheKey(entry.remoteUri) == targetKey -> true
                targetDigits.length >= 6 && candidateDigits.length >= 6 ->
                    candidateDigits.takeLast(minOf(10, candidateDigits.length)) ==
                        targetDigits.takeLast(minOf(10, targetDigits.length))
                else -> false
            }
            if (!matches) continue

            val cleanedName = cleanDisplayName(entry.remoteDisplayName, entry.remoteUri).trim()
            if (cleanedName.isBlank()) continue
            val nameDigits = cleanedName.filter { it.isDigit() }
            val isJustRawNumber = cleanedName.equals(candidateUri, ignoreCase = true) ||
                cleanedName.equals(target, ignoreCase = true) ||
                (nameDigits.length >= 6 && (nameDigits == candidateDigits || nameDigits == targetDigits))
            if (!isJustRawNumber && resolveCallbackTarget(cleanedName) != null || cleanedName.any { it.isLetter() }) {
                if (!cleanedName.equals("Unknown", ignoreCase = true) &&
                    !cleanedName.equals("Private", ignoreCase = true) &&
                    !cleanedName.equals("Restricted", ignoreCase = true) &&
                    !cleanedName.equals("Anonymous", ignoreCase = true)
                ) {
                    return cleanedName
                }
            }
        }
        return null
    }

    suspend fun performInAppLookup(
        context: Context,
        rawNumber: String,
        contactsRepo: ContactsRepository,
        allContacts: List<Contact>,
        callLogEntries: List<CallLogEntry>
    ): InAppLookupResult? = withContext(Dispatchers.IO) {
        val target = resolveCallbackTarget(rawNumber) ?: return@withContext null
        val iso = resolveCountryIso(context)
        val meta = inspectPhoneNumber(target, iso)

        val matchedContact = contactsRepo.findContactByNumber(target, allContacts)
            ?: contactsRepo.lookupDeviceContactByNumber(target)
        val organization = matchedContact?.let { lookupContactOrganization(context, it.id) }
        val cachedLogName = resolveCachedNameFromHistory(target, callLogEntries)

        val targetKey = normalizeLookupCacheKey(target)
        val targetDigits = target.filter { it.isDigit() }
        val matchingEntries = callLogEntries.filter { entry ->
            val clean = cleanUri(entry.remoteUri)
            val d = clean.filter { it.isDigit() }
            clean.equals(target, ignoreCase = true) ||
                (targetKey.isNotEmpty() && normalizeLookupCacheKey(entry.remoteUri) == targetKey) ||
                (targetDigits.length >= 6 && d.length >= 6 &&
                    d.takeLast(minOf(10, d.length)) == targetDigits.takeLast(minOf(10, targetDigits.length)))
        }

        val incoming = matchingEntries.count { !it.missed && it.direction == CallDirection.INCOMING }
        val outgoing = matchingEntries.count { !it.missed && it.direction == CallDirection.OUTGOING }
        val missed = matchingEntries.count { it.missed }
        val lastMs = matchingEntries.maxOfOrNull { it.timestampMs }

        val resolvedTitle = matchedContact?.name?.takeIf { it.isNotBlank() }
            ?: cachedLogName?.takeIf { it.isNotBlank() }
            ?: "Unknown Caller"

        InAppLookupResult(
            rawInput = target,
            displayName = resolvedTitle,
            formattedNumber = meta?.normalizedDisplay ?: formatDisplayNumber(target),
            contact = matchedContact,
            cachedLogName = cachedLogName,
            organization = organization,
            meta = meta,
            totalCalls = matchingEntries.size,
            incomingCalls = incoming,
            outgoingCalls = outgoing,
            missedCalls = missed,
            lastCallTimestampMs = lastMs
        )
    }

    private fun lookupContactOrganization(context: Context, contactId: String): String? {
        if (contactId.isBlank()) return null
        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_CONTACTS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        return try {
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Organization.COMPANY,
                ContactsContract.CommonDataKinds.Organization.TITLE
            )
            context.contentResolver.query(
                ContactsContract.Data.CONTENT_URI,
                projection,
                "${ContactsContract.Data.CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
                arrayOf(contactId, ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val company = cursor.getString(0)?.trim().orEmpty()
                    val title = cursor.getString(1)?.trim().orEmpty()
                    listOf(title, company).filter { it.isNotBlank() }.joinToString(" • ").ifBlank { null }
                } else null
            }
        } catch (_: Throwable) {
            null
        }
    }
}
