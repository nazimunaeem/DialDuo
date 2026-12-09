package com.ipdial.ui.screens.home

import com.ipdial.data.model.CallLogEntry
import com.ipdial.data.model.Contact
import com.ipdial.data.truename.TrueNameEntry
import com.ipdial.data.truename.TrueNameUtils
import com.ipdial.ui.screens.cleanUri
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val SUFFIX_LENGTHS = intArrayOf(13, 12, 11, 10)

/**
 * Builds an O(1) lookup map from normalized digit sequences (full digits + 10..13-digit suffixes)
 * to [Contact] off the UI thread.
 */
internal fun buildContactLookupMap(contacts: List<Contact>): Map<String, Contact> {
    if (contacts.isEmpty()) return emptyMap()
    val map = HashMap<String, Contact>(contacts.size * 2)
    for (contact in contacts) {
        for (num in contact.numbers) {
            val cleaned = extractDigits(num)
            if (cleaned.isNotEmpty()) {
                map[cleaned] = contact
                for (len in SUFFIX_LENGTHS) {
                    if (len < cleaned.length) {
                        map[cleaned.takeLast(len)] = contact
                    }
                }
            }
        }
    }
    return map
}

internal fun extractDigits(raw: String): String {
    if (raw.isEmpty()) return ""
    var hasNonDigit = false
    for (i in 0 until raw.length) {
        if (!raw[i].isDigit()) {
            hasNonDigit = true
            break
        }
    }
    if (!hasNonDigit) return raw
    val sb = StringBuilder(raw.length)
    for (i in 0 until raw.length) {
        val ch = raw[i]
        if (ch.isDigit()) sb.append(ch)
    }
    return sb.toString()
}

internal fun extractDialableNumber(raw: String): String {
    if (raw.isEmpty()) return ""
    val sb = StringBuilder(raw.length)
    for (i in 0 until raw.length) {
        val ch = raw[i]
        if (ch.isDigit() || ch == '+') sb.append(ch)
    }
    return sb.toString()
}

/**
 * Allocation-free lookup using a pre-built [buildContactLookupMap].
 */
internal fun lookupContactFast(
    digitsOnly: String,
    lookupMap: Map<String, Contact>
): Contact? {
    if (digitsOnly.isEmpty() || lookupMap.isEmpty()) return null
    lookupMap[digitsOnly]?.let { return it }
    for (len in SUFFIX_LENGTHS) {
        if (len < digitsOnly.length) {
            lookupMap[digitsOnly.takeLast(len)]?.let { return it }
        }
    }
    return null
}

internal fun computeMostCalledContacts(
    logs: List<CallLogEntry>,
    contacts: List<Contact>,
    lookupMap: Map<String, Contact> = buildContactLookupMap(contacts),
    limit: Int = 5
): List<Contact> {
    if (logs.isEmpty() || contacts.isEmpty()) return emptyList()
    val contactsById = contacts.associateBy { it.id }
    val counts = HashMap<String, Int>()
    for (entry in logs) {
        val digits = extractDigits(cleanUri(entry.remoteUri))
        val contact = if (digits.length >= 3) {
            lookupContactFast(digits, lookupMap)
                ?: if (digits.length >= 8) lookupMap[digits.takeLast(8)] else null
        } else {
            null
        }
        if (contact != null) {
            counts[contact.id] = (counts[contact.id] ?: 0) + 1
        }
    }
    if (counts.isEmpty()) return emptyList()
    return counts.entries
        .sortedByDescending { it.value }
        .take(limit)
        .mapNotNull { contactsById[it.key] }
}

internal fun buildGroupedHomeHistory(
    callLog: List<CallLogEntry>,
    searchQuery: String,
    groupSubsequentCalls: Boolean,
    contactLookupMap: Map<String, Contact>,
    trueNameCacheIndex: Map<String, TrueNameEntry>,
    trueNameCountryIso: String,
    locale: Locale = Locale.getDefault(),
    nowMs: Long = System.currentTimeMillis()
): List<Pair<String, List<LogGroup>>> {
    if (callLog.isEmpty()) return emptyList()

    val hasQuery = searchQuery.isNotBlank()
    val digitsQuery = if (hasQuery) extractDigits(searchQuery) else ""
    val filteredLog = if (!hasQuery) {
        callLog
    } else {
        callLog.filter { entry ->
            val tnName = if (trueNameCacheIndex.isEmpty()) {
                ""
            } else {
                val keys = TrueNameUtils.lookupCandidateKeys(entry.remoteUri, trueNameCountryIso)
                var match: String? = null
                for (k in keys) {
                    val found = trueNameCacheIndex[k]?.callerName
                    if (!found.isNullOrBlank()) {
                        match = found
                        break
                    }
                }
                match.orEmpty()
            }
            entry.remoteDisplayName.contains(searchQuery, ignoreCase = true) ||
                tnName.contains(searchQuery, ignoreCase = true) ||
                entry.remoteUri.contains(searchQuery, ignoreCase = true) ||
                (digitsQuery.isNotEmpty() && extractDigits(cleanUri(entry.remoteUri)).contains(digitsQuery))
        }
    }

    if (filteredLog.isEmpty()) return emptyList()

    val todayStart = Calendar.getInstance().apply {
        timeInMillis = nowMs
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val yesterdayStart = todayStart - 86_400_000L
    val dateFormat = SimpleDateFormat("MMMM d, yyyy", locale)

    val dayBuckets = LinkedHashMap<String, MutableList<CallLogEntry>>()
    for (entry in filteredLog) {
        val label = when {
            entry.timestampMs >= todayStart -> "Today"
            entry.timestampMs >= yesterdayStart -> "Yesterday"
            else -> dateFormat.format(Date(entry.timestampMs))
        }
        dayBuckets.getOrPut(label) { mutableListOf() }.add(entry)
    }

    val result = ArrayList<Pair<String, List<LogGroup>>>(dayBuckets.size)
    for ((label, dayEntries) in dayBuckets) {
        if (!groupSubsequentCalls) {
            val items = dayEntries.map { entry ->
                val cleaned = cleanUri(entry.remoteUri)
                val digits = extractDigits(cleaned)
                val contact = if (digits.isNotEmpty()) lookupContactFast(digits, contactLookupMap) else null
                LogGroup(
                    mainEntry = entry,
                    count = 1,
                    allEntries = listOf(entry),
                    resolvedContact = contact,
                    numberToCopy = extractDialableNumber(cleaned)
                )
            }
            result.add(label to items)
            continue
        }

        val groups = ArrayList<LogGroup>(dayEntries.size)
        val contactToGroup = HashMap<String, Int>(dayEntries.size)
        for (entry in dayEntries) {
            val cleaned = cleanUri(entry.remoteUri)
            val cleanDigits = extractDigits(cleaned)
            val matchedContact = if (cleanDigits.length >= 3) {
                lookupContactFast(cleanDigits, contactLookupMap)
            } else {
                null
            }
            val groupKey = if (cleanDigits.length >= 3) {
                matchedContact?.id ?: cleanDigits.takeLast(maxOf(3, minOf(10, cleanDigits.length)))
            } else {
                cleanDigits
            }

            val existingIdx = contactToGroup[groupKey]
            if (existingIdx != null) {
                val existing = groups[existingIdx]
                groups[existingIdx] = existing.copy(
                    count = existing.count + 1,
                    allEntries = existing.allEntries + entry
                )
            } else {
                contactToGroup[groupKey] = groups.size
                groups.add(
                    LogGroup(
                        mainEntry = entry,
                        count = 1,
                        allEntries = listOf(entry),
                        resolvedContact = matchedContact,
                        numberToCopy = extractDialableNumber(cleaned)
                    )
                )
            }
        }
        result.add(label to groups)
    }

    return result.sortedByDescending { it.second.firstOrNull()?.mainEntry?.timestampMs ?: 0L }
}
