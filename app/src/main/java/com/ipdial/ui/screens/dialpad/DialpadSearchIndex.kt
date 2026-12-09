package com.ipdial.ui.screens.dialpad

import com.ipdial.data.model.Contact
import com.ipdial.ui.screens.home.extractDigits

internal data class DialpadContactSearchEntry(
    val contact: Contact,
    val normalizedNumbers: List<String>,
    val t9NameKey: String
)

internal fun computeT9Key(name: String): String {
    if (name.isEmpty()) return ""
    val sb = StringBuilder(name.length)
    for (i in 0 until name.length) {
        val digit = when (name[i]) {
            'a', 'b', 'c', 'A', 'B', 'C' -> '2'
            'd', 'e', 'f', 'D', 'E', 'F' -> '3'
            'g', 'h', 'i', 'G', 'H', 'I' -> '4'
            'j', 'k', 'l', 'J', 'K', 'L' -> '5'
            'm', 'n', 'o', 'M', 'N', 'O' -> '6'
            'p', 'q', 'r', 's', 'P', 'Q', 'R', 'S' -> '7'
            't', 'u', 'v', 'T', 'U', 'V' -> '8'
            'w', 'x', 'y', 'z', 'W', 'X', 'Y', 'Z' -> '9'
            else -> continue
        }
        sb.append(digit)
    }
    return sb.toString()
}

internal fun buildDialpadSearchIndex(contacts: List<Contact>): List<DialpadContactSearchEntry> {
    if (contacts.isEmpty()) return emptyList()
    return contacts.map { contact ->
        DialpadContactSearchEntry(
            contact = contact,
            normalizedNumbers = contact.numbers.map { extractDigits(it) },
            t9NameKey = computeT9Key(contact.name)
        )
    }
}

internal fun queryDialpadSuggestions(
    index: List<DialpadContactSearchEntry>,
    dialString: String,
    limit: Int = 5
): List<Contact> {
    if (dialString.isBlank() || index.isEmpty()) return emptyList()
    val digitsOnly = extractDigits(dialString)
    val hasDigits = digitsOnly.isNotEmpty()
    val results = ArrayList<Contact>(limit)
    for (entry in index) {
        val matches = entry.contact.name.contains(dialString, ignoreCase = true) ||
            entry.normalizedNumbers.any { it.contains(dialString) || (hasDigits && it.contains(digitsOnly)) } ||
            (hasDigits && entry.t9NameKey.contains(digitsOnly))
        if (matches) {
            results.add(entry.contact)
            if (results.size >= limit) break
        }
    }
    return results
}
