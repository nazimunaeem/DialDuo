package com.ipdial.service

import com.ipdial.data.model.SipAccount
import com.ipdial.data.model.Transport

object SipDialPolicy {

    /**
     * Strips control characters (including CR/LF/NUL) and invisible formatting characters
     * that would corrupt native SIP URI parsing or cause PJSIP INVITE creation to reject/abort.
     */
    fun stripUnsafeControlChars(raw: String): String =
        buildString(raw.length) {
            for (ch in raw) {
                val code = ch.code
                val isControl = code < 0x20 || code == 0x7F
                val isZeroWidth = ch == '\u200B' || ch == '\u200C' || ch == '\u200D' || ch == '\uFEFF'
                if (!isControl && !isZeroWidth) {
                    append(ch)
                }
            }
        }

    fun formatDialUri(destination: String, account: SipAccount?): String {
        val cleanedInput = stripUnsafeControlChars(destination).trim()
        if (cleanedInput.isBlank()) return ""

        val transportSuffix = when (account?.transport) {
            Transport.TCP -> ";transport=tcp"
            Transport.TLS -> ";transport=tls"
            else -> ""
        }

        val normalizedCandidate = if (cleanedInput.contains("<") && cleanedInput.contains(">")) {
            val inside = cleanedInput.substringAfter("<").substringBefore(">").trim()
            if (inside.contains("@") ||
                inside.startsWith("sip:", ignoreCase = true) ||
                inside.startsWith("sips:", ignoreCase = true) ||
                inside.startsWith("tel:", ignoreCase = true)
            ) {
                inside
            } else {
                cleanedInput.replace("<", "").replace(">", "").trim()
            }
        } else {
            cleanedInput.replace("<", "").replace(">", "").trim()
        }
        if (normalizedCandidate.isBlank()) return ""

        if ((normalizedCandidate.startsWith("sip:", ignoreCase = true) ||
                normalizedCandidate.startsWith("sips:", ignoreCase = true)) &&
            normalizedCandidate.contains("@")
        ) {
            val cleanedFull = normalizedCandidate.filter { !it.isWhitespace() }
            return normalizeExplicitSipUri(cleanedFull, transportSuffix)
        }

        if (normalizedCandidate.contains("@") && !normalizedCandidate.contains(" ")) {
            val scheme = if (normalizedCandidate.startsWith("sips:", ignoreCase = true)) "sips:" else "sip:"
            val noPrefix = when {
                normalizedCandidate.startsWith("sip:", ignoreCase = true) -> normalizedCandidate.substring(4)
                normalizedCandidate.startsWith("sips:", ignoreCase = true) -> normalizedCandidate.substring(5)
                else -> normalizedCandidate
            }
            return normalizeExplicitSipUri("$scheme$noPrefix", transportSuffix)
        }

        var rawNumber = normalizedCandidate
        when {
            rawNumber.startsWith("sip:", ignoreCase = true) -> rawNumber = rawNumber.substring(4)
            rawNumber.startsWith("sips:", ignoreCase = true) -> rawNumber = rawNumber.substring(5)
            rawNumber.startsWith("tel:", ignoreCase = true) -> rawNumber = rawNumber.substring(4)
        }
        rawNumber = rawNumber.substringBefore("@").substringBefore(";").trim()
        val number = if (rawNumber.none { it.isLetter() }) {
            rawNumber.filter { !it.isWhitespace() && it != '-' && it != '(' && it != ')' && it != '.' }
        } else {
            rawNumber.filter { !it.isWhitespace() && it != '(' && it != ')' }
        }
        if (number.isBlank()) return ""

        val rawAccountDomain = account?.domain?.let { stripUnsafeControlChars(it) } ?: ""
        val (domain, effectivePort) = sanitizeHostAndPort(rawAccountDomain, account?.port)
        if (domain.isBlank()) return ""

        val formattedHost = if (domain.contains(":") && !domain.startsWith("[")) {
            "[$domain]"
        } else {
            domain
        }
        val hostWithPort = if (effectivePort != null && effectivePort > 0 && !formattedHost.substringAfter("]").contains(":")) {
            "$formattedHost:$effectivePort"
        } else {
            formattedHost
        }
        return "sip:$number@$hostWithPort$transportSuffix"
    }

    private fun sanitizeHostAndPort(rawHost: String, explicitPort: Int?): Pair<String, Int?> {
        var cleaned = stripUnsafeControlChars(rawHost).trim()
        cleaned = when {
            cleaned.startsWith("https://", ignoreCase = true) -> cleaned.substring(8)
            cleaned.startsWith("http://", ignoreCase = true) -> cleaned.substring(7)
            else -> cleaned
        }
        // Bracket bare IPv6 literals before passing to sanitizeDomainAndPort so colons aren't split as host:port.
        val hostCandidate = cleaned
            .substringBefore(';')
            .substringBefore('?')
            .substringBefore('/')
            .trim()
        val prepared = if (hostCandidate.count { it == ':' } > 1 && !hostCandidate.startsWith("[") && !hostCandidate.contains('@')) {
            "[$hostCandidate]"
        } else {
            cleaned
        }
        return SipRegistrationPolicy.sanitizeDomainAndPort(prepared, explicitPort)
    }

    private fun normalizeExplicitSipUri(uri: String, defaultTransportSuffix: String): String {
        val scheme = if (uri.startsWith("sips:", ignoreCase = true)) "sips:" else "sip:"
        val rest = when {
            uri.startsWith("sip:", ignoreCase = true) -> uri.substring(4)
            uri.startsWith("sips:", ignoreCase = true) -> uri.substring(5)
            else -> uri
        }
        val atIdx = rest.indexOf('@')
        if (atIdx <= 0) return ""
        val userPart = rest.substring(0, atIdx).substringBefore(';').trim()
        if (userPart.isBlank()) return ""
        val hostAndParams = rest.substring(atIdx + 1)
        val semiIdx = hostAndParams.indexOf(';')
        val rawHost = if (semiIdx >= 0) hostAndParams.substring(0, semiIdx) else hostAndParams
        val params = if (semiIdx >= 0) hostAndParams.substring(semiIdx) else ""
        val (cleanHostName, parsedPort) = sanitizeHostAndPort(rawHost, null)
        if (cleanHostName.isBlank()) return ""
        val hostToken = if (cleanHostName.contains(":") && !cleanHostName.startsWith("[")) {
            "[$cleanHostName]"
        } else {
            cleanHostName
        }
        val cleanHost = if (parsedPort != null) "$hostToken:$parsedPort" else hostToken

        val base = "$scheme$userPart@$cleanHost$params"
        return if (!base.contains("transport=", ignoreCase = true) && defaultTransportSuffix.isNotEmpty()) {
            base + defaultTransportSuffix
        } else {
            base
        }
    }

    fun hasDialableUserPart(uri: String): Boolean {
        if (uri.isBlank()) return false
        val rest = when {
            uri.startsWith("sips:", ignoreCase = true) -> uri.substring(5)
            uri.startsWith("sip:", ignoreCase = true) -> uri.substring(4)
            else -> uri
        }
        val userPart = rest.substringBefore('@').substringBefore(';')
        val hostPart = rest.substringAfter('@', "").substringBefore(';')
        return userPart.isNotBlank() && hostPart.isNotBlank()
    }
}
