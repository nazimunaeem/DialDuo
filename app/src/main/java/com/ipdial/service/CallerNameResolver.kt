package com.ipdial.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.ipdial.data.repository.ContactsRepository
import com.ipdial.data.truename.TrueNameRepository

enum class CallerNameSource {
    CONTACT,
    TRUENAME,
    CALLER_ID,
    UNKNOWN
}

data class ResolvedCallerInfo(
    val name: String,
    val dialNumber: String,
    val source: CallerNameSource
) {
    val hasResolvedName: Boolean
        get() = name.isNotBlank() && !CallerNameResolver.isPhoneLikeLabel(name, dialNumber)

    val isTrueName: Boolean
        get() = source == CallerNameSource.TRUENAME && hasResolvedName
}

/**
 * Shared contact + TrueName resolver for all DialDuo notifications (incoming, ongoing,
 * live missed calls, and offline AmarIP/Webvoice CDR missed calls).
 */
object CallerNameResolver {

    /**
     * Returns true when [candidate] is blank, matches [rawNumber], or looks like a raw
     * phone number/SIP address rather than a human-readable display name.
     */
    fun isPhoneLikeLabel(candidate: String, rawNumber: String = ""): Boolean {
        val trimmed = candidate.trim()
        if (trimmed.isEmpty()) return true
        val lower = trimmed.lowercase()
        if (lower in setOf("unknown", "anonymous", "private", "unavailable", "withheld")) {
            return true
        }
        val cleanCand = trimmed.removePrefix("sip:").removePrefix("sips:").substringBefore("@").trim()
        val cleanRaw = rawNumber.removePrefix("sip:").removePrefix("sips:").substringBefore("@").trim()
        if (cleanRaw.isNotEmpty() && cleanCand.equals(cleanRaw, ignoreCase = true)) {
            return true
        }
        val candDigits = cleanCand.filter { it.isDigit() }
        val rawDigits = cleanRaw.filter { it.isDigit() }
        if (candDigits.length >= 6 && rawDigits.length >= 6 && candDigits.takeLast(10) == rawDigits.takeLast(10)) {
            if (cleanCand.all { it.isDigit() || it in "+- ()*#." }) return true
        }
        return candDigits.length >= 3 && cleanCand.all { it.isDigit() || it in "+- ()*#." }
    }

    /**
     * Formats a caller display string combining name and phone number when both are meaningful
     * (e.g. `"Alice (01712345678)"`), avoiding redundant `"01712345678 (01712345678)"`.
     */
    fun formatNameWithNumber(name: String, number: String): String {
        val cleanNumber = number.trim()
        val cleanName = name.trim()
        val hasName = cleanName.isNotBlank() && !isPhoneLikeLabel(cleanName, cleanNumber)
        return when {
            hasName && cleanNumber.isNotBlank() -> "$cleanName ($cleanNumber)"
            hasName -> cleanName
            cleanNumber.isNotBlank() -> cleanNumber
            else -> "Unknown"
        }
    }

    /**
     * Formats the notification title for incoming/ongoing call notifications:
     * prefers the resolved name, falling back to the phone number or `"Unknown"`.
     */
    fun formatPrimaryTitle(info: ResolvedCallerInfo): String {
        return if (info.hasResolvedName) {
            info.name.trim()
        } else {
            info.dialNumber.trim().ifBlank { "Unknown" }
        }
    }

    /**
     * Pure resolution precedence helper (JVM-testable):
     * saved contact -> explicit non-phone caller ID -> cached/fetched TrueName -> unknown.
     */
    fun selectBestCallerInfo(
        dialNumber: String,
        contactName: String?,
        existingName: String?,
        trueName: String?
    ): ResolvedCallerInfo {
        val cleanDial = dialNumber.trim()
        val cName = contactName?.trim().orEmpty()
        if (cName.isNotBlank() && !isPhoneLikeLabel(cName, cleanDial)) {
            return ResolvedCallerInfo(cName, cleanDial, CallerNameSource.CONTACT)
        }
        val eName = existingName?.trim().orEmpty()
        val tName = trueName?.trim().orEmpty()
        val hasValidTrueName = tName.isNotBlank() && !isPhoneLikeLabel(tName, cleanDial)
        if (hasValidTrueName && (eName.isBlank() || isPhoneLikeLabel(eName, cleanDial) || eName.equals(tName, ignoreCase = true))) {
            return ResolvedCallerInfo(tName, cleanDial, CallerNameSource.TRUENAME)
        }
        if (eName.isNotBlank() && !isPhoneLikeLabel(eName, cleanDial)) {
            return ResolvedCallerInfo(eName, cleanDial, CallerNameSource.CALLER_ID)
        }
        if (hasValidTrueName) {
            return ResolvedCallerInfo(tName, cleanDial, CallerNameSource.TRUENAME)
        }
        return ResolvedCallerInfo("", cleanDial, CallerNameSource.UNKNOWN)
    }

    /**
     * Fast in-memory resolution (no network, no ContentResolver I/O).
     * Safe to invoke from synchronous notification builders.
     */
    fun resolveCachedSync(
        context: Context,
        remoteUri: String,
        existingName: String = ""
    ): ResolvedCallerInfo {
        val dialNumber = resolveMissedCallDialNumber(remoteUri, existingName)
            .ifBlank { com.ipdial.ui.screens.cleanUri(remoteUri) }
        val contactName = if (dialNumber.filter { it.isDigit() }.length >= 3) {
            runCatching { ContactsRepository(context).findContactByNumber(dialNumber)?.name }.getOrNull()
        } else {
            null
        }
        val cachedTrueName = if (contactName.isNullOrBlank() && dialNumber.isNotBlank()) {
            runCatching { TrueNameRepository.getInstance(context).findCachedSync(dialNumber)?.callerName }.getOrNull()
        } else {
            null
        }
        return selectBestCallerInfo(
            dialNumber = dialNumber,
            contactName = contactName,
            existingName = existingName,
            trueName = cachedTrueName
        )
    }

    /**
     * Full resolution including device Contacts lookup and optional network TrueName lookup.
     * Call from a background coroutine only.
     */
    suspend fun resolveForNotification(
        context: Context,
        remoteUri: String,
        existingName: String = "",
        allowNetworkTrueName: Boolean = false
    ): ResolvedCallerInfo {
        val dialNumber = resolveMissedCallDialNumber(remoteUri, existingName)
            .ifBlank { com.ipdial.ui.screens.cleanUri(remoteUri) }
        val hasDigits = dialNumber.filter { it.isDigit() }.length >= 3

        val contactName = if (hasDigits) {
            val contactsRepo = ContactsRepository(context)
            runCatching { contactsRepo.findContactByNumber(dialNumber)?.name }.getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: runCatching { contactsRepo.lookupDeviceContactByNumber(dialNumber)?.name }.getOrNull()
                    ?.takeIf { it.isNotBlank() }
                ?: lookupPhoneLookupDisplayName(context, dialNumber).takeIf { it.isNotBlank() }
        } else {
            null
        }

        if (!contactName.isNullOrBlank()) {
            return ResolvedCallerInfo(contactName.trim(), dialNumber, CallerNameSource.CONTACT)
        }

        val cleanExisting = existingName.trim()
        val trueNameRepo = runCatching { TrueNameRepository.getInstance(context) }.getOrNull()
        val cachedTrueName = if (hasDigits) {
            runCatching { trueNameRepo?.findCachedSync(dialNumber)?.callerName }.getOrNull()
        } else {
            null
        }

        // If the existing label is already a known TrueName match, preserve TRUENAME source tag.
        if (!cachedTrueName.isNullOrBlank() &&
            (cleanExisting.isBlank() || isPhoneLikeLabel(cleanExisting, dialNumber) || cleanExisting.equals(cachedTrueName, ignoreCase = true))
        ) {
            return ResolvedCallerInfo(cachedTrueName.trim(), dialNumber, CallerNameSource.TRUENAME)
        }

        if (cleanExisting.isNotBlank() && !isPhoneLikeLabel(cleanExisting, dialNumber)) {
            return ResolvedCallerInfo(cleanExisting, dialNumber, CallerNameSource.CALLER_ID)
        }

        if (allowNetworkTrueName && hasDigits && trueNameRepo != null) {
            val fetched = runCatching { trueNameRepo.lookupIfUnknownForCall(dialNumber)?.callerName }.getOrNull()
            if (!fetched.isNullOrBlank() && !isPhoneLikeLabel(fetched, dialNumber)) {
                return ResolvedCallerInfo(fetched.trim(), dialNumber, CallerNameSource.TRUENAME)
            }
        }

        return ResolvedCallerInfo("", dialNumber, CallerNameSource.UNKNOWN)
    }

    private fun lookupPhoneLookupDisplayName(context: Context, rawNumber: String): String {
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm || rawNumber.isBlank()) return ""
        return runCatching {
            val uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(rawNumber)
            )
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.trim().orEmpty() else ""
            }.orEmpty()
        }.getOrDefault("")
    }
}
