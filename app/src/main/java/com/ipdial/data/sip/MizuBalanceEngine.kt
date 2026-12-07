package com.ipdial.data.sip

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.ipdial.data.model.SipAccount
import java.net.InetAddress
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

enum class MizuBalanceSource(val label: String) {
    SIP_REGISTER("SIP REGISTER"),
    SIP_SUBSCRIBE_NOTIFY("SIP NOTIFY"),
    SIP_MESSAGE("SIP MESSAGE"),
    SIP_INFO("SIP INFO"),
    SIP_CALL("SIP CALL"),
    SIP_RAW_LOG("SIP Signaling"),
    HTTPS_URL("HTTPS URL"),
    BILLING_API("Billing API")
}

enum class MizuBalanceTone {
    NEUTRAL,
    CRITICAL,
    LOW,
    NORMAL
}

data class MizuParsedBalance(
    val amount: Double,
    val currency: String = "",
    val rawText: String = "",
    val source: MizuBalanceSource,
    val timestampMs: Long = System.currentTimeMillis()
) {
    val displayText: String
        get() = MizuBalanceEngine.formatBalanceDisplay(amount, currency, compact = false)

    val compactText: String
        get() = MizuBalanceEngine.formatBalanceDisplay(amount, currency, compact = true)

    val tone: MizuBalanceTone
        get() = MizuBalanceEngine.classifyTone(amount)
}

/**
 * Universal MizuDroid-style SIP balance detection, parsing, HTTPS template expansion,
 * multi-currency formatting, and threshold classification engine.
 *
 * Supports KS Network (110.76.128.122), iTelSwitchPlus, VoipSwitch, VOS3000,
 * PortaBilling, Sippy, RFC 3261/3842 SIP headers/messages, and custom HTTPS balance URLs.
 */
object MizuBalanceEngine {

    val SIP_BALANCE_HEADER_NAMES = listOf(
        "X-Balance", "x-balance", "Balance", "balance", "P-Balance", "p-balance",
        "X-Account-Balance", "P-Account-Balance", "Account-Balance",
        "X-Credit", "x-credit", "Credit", "credit", "P-Credit",
        "X-User-Balance", "User-Balance", "X-Remaining-Balance", "X-Current-Balance",
        "X-Available-Balance", "X-Normalized-Balance", "X-Voucher-Balance",
        "X-Billing-Balance", "X-Prepaid-Balance", "X-VoipSwitch-Balance",
        "X-Call-Balance", "X-Balance-Amount", "X-Credit-Amount",
        "X-Account-Credit", "X-User-Credit", "X-Balance-Info", "X-Credit-Info",
        "Balance-Info", "Credit-Info", "Server-Balance", "X-Mizu-Balance",
        "X-Wallet-Balance", "X-Money",
        "iTelSwitchPlus", "iTelSwitch", "X-iTelSwitchPlus", "P-iTelSwitchPlus",
        "VoipSwitch", "VOS3000", "PortaBilling", "Sippy",
        "Server-Info", "X-Server-Info", "Account-Info", "X-Account-Info",
        "User-Info", "X-User-Info"
    )

    val SIP_CURRENCY_HEADER_NAMES = listOf(
        "X-Currency", "x-currency", "Currency", "currency",
        "X-Balance-Currency", "X-Credit-Currency", "P-Currency"
    )

    private val DEDICATED_BALANCE_HEADER_SET: Set<String> = setOf(
        "x-balance", "balance", "p-balance",
        "x-account-balance", "p-account-balance", "account-balance",
        "x-credit", "credit", "p-credit",
        "x-user-balance", "user-balance", "x-remaining-balance", "x-current-balance",
        "x-available-balance", "x-normalized-balance", "x-voucher-balance",
        "x-billing-balance", "x-prepaid-balance", "x-voipswitch-balance",
        "x-call-balance", "x-balance-amount", "x-credit-amount",
        "x-account-credit", "x-user-credit", "x-balance-info", "x-credit-info",
        "balance-info", "credit-info", "server-balance", "x-mizu-balance",
        "x-wallet-balance", "x-money"
    )

    private val BALANCE_HEADER_LOWER_SET: Set<String> =
        SIP_BALANCE_HEADER_NAMES.map { it.lowercase(Locale.US) }.toSet()

    private val CURRENCY_HEADER_LOWER_SET: Set<String> =
        SIP_CURRENCY_HEADER_NAMES.map { it.lowercase(Locale.US) }.toSet()

    private val INVALID_CURRENCY_WORDS = setOf(
        "LIMIT", "CREDIT", "TOTAL", "BALANCE", "BAL", "ACTIVE", "OK",
        "REGISTERED", "INFO", "STATUS", "ACCOUNT", "USER", "PREPAID", "NULL", "NONE",
        "SIP", "SIPS", "UDP", "TCP", "TLS", "MSG", "BYTES", "ACK", "BYE", "INVITE", "REGISTER"
    )

    private val AMOUNT_REGEX = Regex("""-?\d{1,12}(?:,\d{3})*(?:\.\d{1,6})?""")

    private val KEY_VALUE_SOFTSWITCH_REGEX = Regex(
        """\b(?:account[-_ ]?|remaining[-_ ]?|available[-_ ]?|current[-_ ]?)?(?:balance|bal|wallet|money)\s*[:=]\s*(-?\d{1,12}(?:,\d{3})*(?:\.\d{1,6})?)""",
        RegexOption.IGNORE_CASE
    )

    private val KV_CURRENCY_REGEX = Regex(
        """\bcurr(?:ency)?\s*[:=]\s*([৳$€£₹¥]|[A-Za-z]{2,8})""",
        RegexOption.IGNORE_CASE
    )

    private val LEADING_BEFORE_LIMIT_REGEX = Regex(
        """(?:registered\.?\s+)?(-?\d{1,12}(?:,\d{3})*(?:\.\d{1,6})?)\s+(?:credit[-_ ]?limit|total[-_ ]?limit)\s*[:=]""",
        RegexOption.IGNORE_CASE
    )

    private val TOTAL_LIMIT_REGEX = Regex(
        """\btotal[-_ ]?limit\s*[:=]\s*(-?\d{1,12}(?:,\d{3})*(?:\.\d{1,6})?)""",
        RegexOption.IGNORE_CASE
    )

    private val BILLING_REST_HOSTS = listOf(
        "sip.amarip.net",
        "billing.amarip.net",
        "103.170.231.10",
        "billing.webvoice.net",
        "103.129.202.202"
    )

    fun isBillingRestProvider(domainOrHost: String): Boolean {
        val clean = domainOrHost.trim()
            .removePrefix("sip:")
            .removePrefix("sips:")
            .substringBefore(":")
            .lowercase(Locale.US)
        if (clean.isBlank()) return false
        return clean.contains("amarip") ||
            clean.contains("webvoice") ||
            clean.contains("banglacall") ||
            BILLING_REST_HOSTS.any { it.equals(clean, ignoreCase = true) }
    }

    fun classifyTone(amount: Double?): MizuBalanceTone {
        if (amount == null || amount.isNaN() || amount.isInfinite()) return MizuBalanceTone.NEUTRAL
        return when {
            amount <= 1.0 -> MizuBalanceTone.CRITICAL
            amount <= 5.0 -> MizuBalanceTone.LOW
            else -> MizuBalanceTone.NORMAL
        }
    }

    fun normalizeCurrencyToken(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        return when (trimmed.uppercase(Locale.US)) {
            "৳", "BDT", "TK", "TK.", "TAKA" -> "BDT"
            "$", "USD", "US$", "DOLLAR", "DOLLARS" -> "USD"
            "€", "EUR", "EURO", "EUROS" -> "EUR"
            "£", "GBP" -> "GBP"
            "₹", "INR", "RS", "RS." -> "INR"
            "¥", "JPY" -> "JPY"
            else -> {
                val upper = trimmed.uppercase(Locale.US)
                if (upper.length in 2..8 && upper.all { it in 'A'..'Z' } && upper !in INVALID_CURRENCY_WORDS) {
                    upper
                } else {
                    ""
                }
            }
        }
    }

    fun currencySymbolOrCode(currency: String?): String {
        val norm = normalizeCurrencyToken(currency)
        return when (norm) {
            "BDT" -> "৳"
            "USD" -> "$"
            "EUR" -> "€"
            "GBP" -> "£"
            "INR" -> "₹"
            "JPY" -> "¥"
            else -> norm
        }
    }

    fun detectCurrencyInText(text: String): String {
        if (text.isBlank()) return ""
        KV_CURRENCY_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { token ->
            val norm = normalizeCurrencyToken(token)
            if (norm.isNotEmpty()) return norm
        }
        if (text.contains("৳")) return "BDT"
        if (Regex("""\b(?:BDT|Taka|Tk\.?)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) return "BDT"
        if (text.contains("$") || Regex("""\b(?:USD|US\$)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) return "USD"
        if (text.contains("€") || Regex("""\bEUR\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) return "EUR"
        if (text.contains("£") || Regex("""\bGBP\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) return "GBP"
        if (text.contains("₹") || Regex("""\bINR\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) return "INR"
        if (text.contains("¥") || Regex("""\bJPY\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) return "JPY"
        val afterNumber = Regex("""-?\d[\d,]*(?:\.\d+)?\s+([A-Za-z]{3})\b""").find(text)?.groupValues?.getOrNull(1)
        if (!afterNumber.isNullOrBlank()) {
            val norm = normalizeCurrencyToken(afterNumber)
            if (norm.isNotEmpty()) return norm
        }
        return ""
    }

    fun formatBalanceDisplay(amount: Double, currency: String = "", compact: Boolean = false): String {
        val safeAmount = if (amount.isNaN() || amount.isInfinite()) 0.0 else amount
        val absAmount = abs(safeAmount)
        val sign = if (safeAmount < 0.0) "-" else ""
        val numberStr = when {
            absAmount >= 1_000_000.0 -> {
                val m = absAmount / 1_000_000.0
                formatCompactMagnitude(m) + "M"
            }
            absAmount >= 100_000.0 -> {
                val k = absAmount / 1_000.0
                formatCompactMagnitude(k) + "K"
            }
            else -> {
                val df = DecimalFormat("#,##0.00", DecimalFormatSymbols(Locale.US))
                df.format(absAmount)
            }
        }
        val symbolOrCode = currencySymbolOrCode(currency)
        return when {
            symbolOrCode in setOf("৳", "$", "€", "£", "₹", "¥") -> {
                if (compact) "$sign$symbolOrCode$numberStr" else "$sign$symbolOrCode $numberStr"
            }
            symbolOrCode.isNotBlank() -> "$sign$numberStr $symbolOrCode"
            else -> "$sign$numberStr"
        }
    }

    fun formatDisplayStringOrRaw(
        rawText: String?,
        source: MizuBalanceSource = MizuBalanceSource.HTTPS_URL,
        fallbackCurrency: String = "",
        compact: Boolean = false
    ): String {
        val trimmed = rawText?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed == "—" || trimmed.equals("N/A", ignoreCase = true)) return "—"
        val parsed = parseRawBalancePayload(trimmed, source, fallbackCurrency)
        return parsed?.let { formatBalanceDisplay(it.amount, it.currency, compact) } ?: trimmed
    }

    private fun formatCompactMagnitude(value: Double): String {
        val roundedTenths = (value * 10.0).roundToLong() / 10.0
        return if (roundedTenths >= 100.0 || roundedTenths % 1.0 == 0.0) {
            roundedTenths.roundToLong().toString()
        } else {
            String.format(Locale.US, "%.1f", roundedTenths).removeSuffix(".0")
        }
    }

    /**
     * Parses softswitch / KS Network / iTelSwitchPlus key=value status strings such as:
     * - "Balance=14.2416 Credit-Limit=0.0 Total-Limit=14.2416 Currency=BDT"
     * - "Registered. 14.2416 Credit-Limit=0.0 Total-Limit=14.2416 Currency=USD"
     */
    fun parseKeyValueSoftswitchBalance(
        text: String,
        source: MizuBalanceSource,
        fallbackCurrency: String = ""
    ): MizuParsedBalance? {
        if (text.isBlank()) return null
        val hasSoftswitchMarkers = text.contains("Credit-Limit", ignoreCase = true) ||
            text.contains("Total-Limit", ignoreCase = true) ||
            Regex("""\b(?:account[-_ ]?|remaining[-_ ]?|available[-_ ]?|current[-_ ]?)?(?:balance|bal|wallet|money)\s*[=:]""", RegexOption.IGNORE_CASE)
                .containsMatchIn(text)
        if (!hasSoftswitchMarkers) return null

        val kvCurrency = KV_CURRENCY_REGEX.find(text)?.groupValues?.getOrNull(1).orEmpty()
        val resolvedCurrency = normalizeCurrencyToken(kvCurrency).ifBlank {
            detectCurrencyInText(text).ifBlank { normalizeCurrencyToken(fallbackCurrency) }
        }

        val explicitBalanceVal = KEY_VALUE_SOFTSWITCH_REGEX.find(text)?.groupValues?.getOrNull(1)
        val leadingBeforeLimitVal = if (explicitBalanceVal == null) {
            LEADING_BEFORE_LIMIT_REGEX.find(text)?.groupValues?.getOrNull(1)
        } else null
        val totalLimitVal = if (explicitBalanceVal == null && leadingBeforeLimitVal == null) {
            TOTAL_LIMIT_REGEX.find(text)?.groupValues?.getOrNull(1)
        } else null

        val rawNum = (explicitBalanceVal ?: leadingBeforeLimitVal ?: totalLimitVal)
            ?.replace(",", "")
            ?: return null
        val amount = rawNum.toDoubleOrNull() ?: return null
        return MizuParsedBalance(
            amount = amount,
            currency = resolvedCurrency,
            rawText = text.trim(),
            source = source
        )
    }

    /**
     * Parses a labeled plain-text string (e.g. "Your balance is 25.40 BDT", "Credit: $12.50", "Tk 45.00").
     */
    fun parseLabeledBalanceText(
        text: String,
        source: MizuBalanceSource,
        fallbackCurrency: String = ""
    ): MizuParsedBalance? {
        if (text.isBlank()) return null
        parseKeyValueSoftswitchBalance(text, source, fallbackCurrency)?.let { return it }

        val cleaned = text.trim()
        val resolvedCurrency = detectCurrencyInText(cleaned).ifBlank { normalizeCurrencyToken(fallbackCurrency) }

        val labeledPattern = Regex(
            """\b(?:account\s+balance|remaining\s+balance|available\s+balance|current\s+balance|main\s+balance|balance|credit|wallet|money|bal)\b(?:\s+is)?\s*[:=\-]?\s*(?:[৳$€£₹¥]|BDT|USD|EUR|GBP|INR|JPY|Tk\.?)?\s*(-?\d{1,12}(?:,\d{3})*(?:\.\d{1,6})?)""",
            RegexOption.IGNORE_CASE
        )
        labeledPattern.find(cleaned)?.groupValues?.getOrNull(1)?.let { numStr ->
            val amt = numStr.replace(",", "").toDoubleOrNull()
            if (amt != null) {
                return MizuParsedBalance(amt, resolvedCurrency, cleaned, source)
            }
        }

        val symbolFirstPattern = Regex(
            """(?:৳|\$|€|£|₹|¥|\bBDT\b|\bUSD\b|\bEUR\b|\bGBP\b|\bINR\b|\bTk\.?)\s*(-?\d{1,12}(?:,\d{3})*(?:\.\d{1,6})?)""",
            RegexOption.IGNORE_CASE
        )
        symbolFirstPattern.find(cleaned)?.let { m ->
            val amt = m.groupValues[1].replace(",", "").toDoubleOrNull()
            val cur = detectCurrencyInText(m.value).ifBlank { resolvedCurrency }
            if (amt != null) {
                return MizuParsedBalance(amt, cur, cleaned, source)
            }
        }

        val amountWithCurrencyPattern = Regex(
            """(-?\d{1,12}(?:,\d{3})*(?:\.\d{1,6})?)\s*(?:৳|\$|€|£|₹|¥|\bBDT\b|\bUSD\b|\bEUR\b|\bGBP\b|\bINR\b|\bTk\.?\b)""",
            RegexOption.IGNORE_CASE
        )
        amountWithCurrencyPattern.find(cleaned)?.let { m ->
            val amt = m.groupValues[1].replace(",", "").toDoubleOrNull()
            val cur = detectCurrencyInText(m.value).ifBlank { resolvedCurrency }
            if (amt != null) {
                return MizuParsedBalance(amt, cur, cleaned, source)
            }
        }

        return null
    }

    /**
     * Parses HTTPS balance responses, REST billing responses, JSON, XML, softswitch KV, or bare numbers.
     */
    fun parseRawBalancePayload(
        payload: String,
        source: MizuBalanceSource = MizuBalanceSource.HTTPS_URL,
        fallbackCurrency: String = ""
    ): MizuParsedBalance? {
        val trimmed = payload.trim()
        if (trimmed.isEmpty()) return null

        parseKeyValueSoftswitchBalance(trimmed, source, fallbackCurrency)?.let { return it }

        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            parseJsonBalance(trimmed, source, fallbackCurrency)?.let { return it }
        }

        if (trimmed.contains("<") && trimmed.contains(">")) {
            parseXmlBalance(trimmed, source, fallbackCurrency)?.let { return it }
        }

        parseLabeledBalanceText(trimmed, source, fallbackCurrency)?.let { return it }

        if (source == MizuBalanceSource.HTTPS_URL || source == MizuBalanceSource.BILLING_API) {
            val bareRegex = Regex("""^\s*(-?\d{1,12}(?:,\d{3})*(?:\.\d{1,6})?)(?:\s+([A-Za-z৳$€£₹¥]{1,8}))?\s*$""")
            bareRegex.find(trimmed)?.let { match ->
                val amount = match.groupValues[1].replace(",", "").toDoubleOrNull()
                if (amount != null) {
                    val cur = normalizeCurrencyToken(match.groupValues.getOrNull(2))
                        .ifBlank { normalizeCurrencyToken(fallbackCurrency) }
                    return MizuParsedBalance(amount, cur, trimmed, source)
                }
            }
        }

        return null
    }

    /**
     * Parses a SIP header entry matching [SIP_BALANCE_HEADER_NAMES].
     */
    fun parseHeaderValue(
        headerName: String,
        headerValue: String,
        source: MizuBalanceSource,
        fallbackCurrency: String = ""
    ): MizuParsedBalance? {
        val cleanName = headerName.trim().lowercase(Locale.US)
        val cleanVal = headerValue.trim()
        if (cleanVal.isEmpty()) return null

        parseKeyValueSoftswitchBalance(cleanVal, source, fallbackCurrency)?.let { return it }

        if (cleanVal.startsWith("{") || cleanVal.startsWith("[")) {
            parseJsonBalance(cleanVal, source, fallbackCurrency)?.let { return it }
        }
        if (cleanVal.contains("<") && cleanVal.contains(">")) {
            parseXmlBalance(cleanVal, source, fallbackCurrency)?.let { return it }
        }

        parseLabeledBalanceText(cleanVal, source, fallbackCurrency)?.let { return it }

        if (cleanName in DEDICATED_BALANCE_HEADER_SET) {
            val numStr = AMOUNT_REGEX.find(cleanVal)?.value?.replace(",", "")
            val amount = numStr?.toDoubleOrNull()
            if (amount != null) {
                val cur = detectCurrencyInText(cleanVal).ifBlank { normalizeCurrencyToken(fallbackCurrency) }
                return MizuParsedBalance(amount, cur, cleanVal, source)
            }
        } else if (cleanName in BALANCE_HEADER_LOWER_SET) {
            val strictNumeric = Regex("""^\s*(-?\d{1,12}(?:,\d{3})*(?:\.\d{1,6})?)\s*$""")
                .find(cleanVal)?.groupValues?.getOrNull(1)?.replace(",", "")?.toDoubleOrNull()
            if (strictNumeric != null) {
                val cur = detectCurrencyInText(cleanVal).ifBlank { normalizeCurrencyToken(fallbackCurrency) }
                return MizuParsedBalance(strictNumeric, cur, cleanVal, source)
            }
        }
        return null
    }

    /**
     * Parses SIP MESSAGE body pushed from the server (e.g. sip:<server-ip>, sip:balance@...).
     */
    fun parseSystemSipMessageBody(
        body: String,
        fromUri: String = "",
        source: MizuBalanceSource = MizuBalanceSource.SIP_MESSAGE,
        fallbackCurrency: String = ""
    ): MizuParsedBalance? {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return null
        parseKeyValueSoftswitchBalance(trimmed, source, fallbackCurrency)?.let { return it }
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            parseJsonBalance(trimmed, source, fallbackCurrency)?.let { return it }
        }
        if (trimmed.contains("<") && trimmed.contains(">")) {
            parseXmlBalance(trimmed, source, fallbackCurrency)?.let { return it }
        }
        parseLabeledBalanceText(trimmed, source, fallbackCurrency)?.let { return it }

        val fromLower = fromUri.lowercase(Locale.US)
        if (fromLower.contains("balance") || fromLower.contains("credit") || fromLower.contains("billing")) {
            val strictNum = Regex("""^\s*(-?\d{1,12}(?:,\d{3})*(?:\.\d{1,6})?)\s*$""")
                .find(trimmed)?.groupValues?.getOrNull(1)?.replace(",", "")?.toDoubleOrNull()
            if (strictNum != null) {
                return MizuParsedBalance(strictNum, normalizeCurrencyToken(fallbackCurrency), trimmed, source)
            }
        }
        return null
    }

    /**
     * Extracts balance from a complete raw SIP message (`wholeMsg` from `SipRxData`), checking:
     * 1. Status line reason phrase (e.g. `SIP/2.0 200 Registered. 14.2416 Credit-Limit=0.0 ...`)
     * 2. Currency headers (`X-Currency`, `Currency`, ...)
     * 3. All `SIP_BALANCE_HEADER_NAMES` headers
     * 4. `Warning` and `Contact` parameter headers
     * 5. Body (KV, JSON, XML, labeled text, or MWI/system text)
     */
    fun extractFromRawSipMessage(
        wholeMsg: String,
        source: MizuBalanceSource,
        fallbackCurrency: String = ""
    ): MizuParsedBalance? {
        if (wholeMsg.isBlank()) return null

        val normalized = wholeMsg.replace("\r\n", "\n")
        val splitIdx = normalized.indexOf("\n\n")
        val headerBlock = if (splitIdx >= 0) normalized.substring(0, splitIdx) else normalized
        val body = if (splitIdx >= 0) normalized.substring(splitIdx + 2).trim() else ""

        val rawLines = headerBlock.split('\n')
        val unfoldedLines = mutableListOf<String>()
        for (line in rawLines) {
            if ((line.startsWith(" ") || line.startsWith("\t")) && unfoldedLines.isNotEmpty()) {
                unfoldedLines[unfoldedLines.lastIndex] = unfoldedLines.last() + " " + line.trim()
            } else {
                unfoldedLines.add(line.trimEnd())
            }
        }

        val startLine = unfoldedLines.firstOrNull()?.trim().orEmpty()
        val headers = mutableListOf<Pair<String, String>>()
        for (idx in 1 until unfoldedLines.size) {
            val line = unfoldedLines[idx]
            val colonIdx = line.indexOf(':')
            if (colonIdx > 0) {
                val name = line.substring(0, colonIdx).trim()
                val value = line.substring(colonIdx + 1).trim()
                if (name.isNotEmpty()) headers.add(name to value)
            }
        }

        var headerCurrency = normalizeCurrencyToken(fallbackCurrency)
        for ((name, value) in headers) {
            if (name.lowercase(Locale.US) in CURRENCY_HEADER_LOWER_SET) {
                val cur = normalizeCurrencyToken(value)
                if (cur.isNotEmpty()) {
                    headerCurrency = cur
                    break
                }
            }
        }

        // 1. Check status line reason phrase (e.g. "SIP/2.0 200 OK; Balance=..." or "SIP/2.0 200 Registered. 14.2416 Credit-Limit=0.0 ...")
        val statusReasonMatch = Regex("""^SIP/\d\.\d\s+(\d{3})\s+(.+)$""", RegexOption.IGNORE_CASE)
            .find(startLine)
        if (statusReasonMatch != null) {
            val reason = statusReasonMatch.groupValues[2].trim()
            parseKeyValueSoftswitchBalance(reason, source, headerCurrency)?.let { return it }
            if (reason.contains("balance", ignoreCase = true) || reason.contains("credit", ignoreCase = true)) {
                parseLabeledBalanceText(reason, source, headerCurrency)?.let { return it }
            }
        }

        // 2. Check SIP headers in order of priority from SIP_BALANCE_HEADER_NAMES
        val headerByLower = linkedMapOf<String, MutableList<String>>()
        for ((name, value) in headers) {
            headerByLower.getOrPut(name.lowercase(Locale.US)) { mutableListOf() }.add(value)
        }
        for (preferredName in SIP_BALANCE_HEADER_NAMES) {
            val values = headerByLower[preferredName.lowercase(Locale.US)] ?: continue
            for (value in values) {
                parseHeaderValue(preferredName, value, source, headerCurrency)?.let { return it }
            }
        }

        // 3. Check Warning header
        headerByLower["warning"]?.forEach { warn ->
            parseKeyValueSoftswitchBalance(warn, source, headerCurrency)?.let { return it }
            parseLabeledBalanceText(warn, source, headerCurrency)?.let { return it }
        }

        // 4. Check Contact parameters (;balance=..., ;x-balance=..., ;credit=...)
        headerByLower["contact"]?.forEach { contact ->
            Regex(""";\s*(?:x-balance|balance|credit|x-credit)\s*=\s*"?(-?\d{1,12}(?:\.\d{1,6})?)"?""", RegexOption.IGNORE_CASE)
                .find(contact)?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.let { amt ->
                    return MizuParsedBalance(amt, headerCurrency, contact, source)
                }
        }

        // 5. Inspect SIP body
        if (body.isNotBlank()) {
            if (source == MizuBalanceSource.SIP_MESSAGE || startLine.startsWith("MESSAGE ", ignoreCase = true)) {
                val fromUri = headerByLower["from"]?.firstOrNull().orEmpty()
                parseSystemSipMessageBody(body, fromUri, source, headerCurrency)?.let { return it }
            } else {
                parseRawBalancePayload(body, source, headerCurrency)?.let { return it }
            }
        }

        return null
    }

    /**
     * Parses a PJSIP `LogWriter` RX packet dump or header log line safely.
     * Ignores TX outgoing traffic and non-SIP lines so debug traces don't self-match.
     */
    fun extractFromRawSipLogMessage(
        logMessage: String,
        fallbackCurrency: String = ""
    ): MizuParsedBalance? {
        if (logMessage.isBlank()) return null

        val isRxPacket = logMessage.contains("RX ", ignoreCase = false) &&
            (logMessage.contains("Response msg", ignoreCase = true) ||
                logMessage.contains("Request msg", ignoreCase = true))
        val isTxPacket = !isRxPacket && (
            logMessage.contains(".TX ", ignoreCase = false) ||
                Regex("""(?:^|\s|\.)TX\s+\d+\s+bytes\b""").containsMatchIn(logMessage)
            )
        if (isTxPacket) return null

        val sipStartRegex = Regex(
            """(?:^|\n)(SIP/2\.0\s+\d{3}.*|NOTIFY\s+sip:.*|MESSAGE\s+sip:.*|INFO\s+sip:.*|INVITE\s+sip:.*)""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        val sipStart = sipStartRegex.find(logMessage)
        if (sipStart != null) {
            val packet = sipStart.groupValues[1].trim()
            val inferredSource = when {
                packet.startsWith("NOTIFY ", ignoreCase = true) -> MizuBalanceSource.SIP_SUBSCRIBE_NOTIFY
                packet.startsWith("MESSAGE ", ignoreCase = true) -> MizuBalanceSource.SIP_MESSAGE
                packet.startsWith("INFO ", ignoreCase = true) -> MizuBalanceSource.SIP_INFO
                packet.contains("CSeq:", ignoreCase = true) && packet.contains("REGISTER", ignoreCase = true) ->
                    MizuBalanceSource.SIP_REGISTER
                packet.contains("CSeq:", ignoreCase = true) && packet.contains("INVITE", ignoreCase = true) ->
                    MizuBalanceSource.SIP_CALL
                else -> MizuBalanceSource.SIP_RAW_LOG
            }
            extractFromRawSipMessage(packet, inferredSource, fallbackCurrency)?.let { return it }
        }

        // Single-line softswitch / header fallback (only if it has explicit SIP balance markers)
        parseKeyValueSoftswitchBalance(logMessage, MizuBalanceSource.SIP_RAW_LOG, fallbackCurrency)?.let {
            return it
        }
        return null
    }

    /**
     * Matches a raw PJSIP RX packet log string to the configured [SipAccount] it belongs to.
     */
    fun matchAccountIdForRawSipPacket(
        logMessage: String,
        accounts: Collection<SipAccount>
    ): String? {
        if (accounts.isEmpty() || logMessage.isBlank()) return null
        if (accounts.size == 1) return accounts.first().id

        val sipUriUserRegex = Regex("""sip:([^@>;\s]+)@([^>;:\s]+)""", RegexOption.IGNORE_CASE)
        val headerUserMatches = Regex(
            """^(?:To|From|Contact)\s*:\s*.*$""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)
        ).findAll(logMessage).flatMap { lineMatch ->
            sipUriUserRegex.findAll(lineMatch.value).map {
                it.groupValues[1].lowercase(Locale.US) to it.groupValues[2].lowercase(Locale.US)
            }
        }.toList()

        for ((user, host) in headerUserMatches) {
            val exact = accounts.firstOrNull { acc ->
                acc.username.trim().equals(user, ignoreCase = true) &&
                    cleanHost(acc.domain).equals(host, ignoreCase = true)
            }
            if (exact != null) return exact.id
        }

        for ((user, _) in headerUserMatches) {
            val userMatches = accounts.filter { it.username.trim().equals(user, ignoreCase = true) }
            if (userMatches.size == 1) return userMatches.first().id
        }

        val srcIpMatch = Regex("""from\s+(?:UDP|TCP|TLS)\s+([0-9a-fA-F.:]+?):\d+""", RegexOption.IGNORE_CASE)
            .find(logMessage)?.groupValues?.getOrNull(1)?.lowercase(Locale.US)
        if (!srcIpMatch.isNullOrBlank()) {
            val byHostLiteral = accounts.filter {
                cleanHost(it.domain).equals(srcIpMatch, ignoreCase = true) ||
                    cleanHost(it.proxy).equals(srcIpMatch, ignoreCase = true)
            }
            if (byHostLiteral.size == 1) return byHostLiteral.first().id
        }

        return null
    }

    /**
     * Expands Mizu-style HTTPS balance URL template placeholders:
     * - `USERNAME`, `{username}`, `%username%`
     * - `PASSWORD`, `{password}`, `%password%`
     * - `AUTHUSER`, `{authuser}`, `%authuser%`
     * - `DOMAIN`, `{domain}`, `%domain%`
     * - `MD5CHECKSUM`, `{md5checksum}`, `%md5checksum%` (= lowercase MD5 of username + password)
     */
    fun expandUrlTemplate(template: String, account: SipAccount): String {
        val raw = template.trim()
        if (raw.isEmpty()) return ""

        val user = account.username.trim()
        val authUser = account.authUsername?.trim()?.ifBlank { user } ?: user
        val pass = account.password
        val domain = cleanHost(account.domain)
        val checksum = md5Hex("$user$pass")

        val encodedUser = urlEncode(user)
        val encodedAuthUser = urlEncode(authUser)
        val encodedPass = urlEncode(pass)
        val encodedDomain = urlEncode(domain)

        var result = raw
        val replacements = listOf(
            "MD5CHECKSUM" to checksum,
            "AUTHUSER" to encodedAuthUser,
            "USERNAME" to encodedUser,
            "PASSWORD" to encodedPass,
            "DOMAIN" to encodedDomain
        )
        for ((token, value) in replacements) {
            result = result
                .replace("%$token%", value, ignoreCase = true)
                .replace("{$token}", value, ignoreCase = true)
                .replace(Regex("""\b$token\b"""), value)
        }
        return result
    }

    private fun cleanHost(raw: String): String =
        raw.trim().removePrefix("sip:").removePrefix("sips:").substringBefore(":")

    private fun urlEncode(value: String): String =
        try {
            URLEncoder.encode(value, "UTF-8")
        } catch (_: Throwable) {
            value
        }

    fun md5Hex(input: String): String {
        val bytes = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun resolveHostSafely(host: String): String? =
        try {
            val clean = cleanHost(host)
            if (clean.isBlank()) null else InetAddress.getByName(clean).hostAddress
        } catch (_: Throwable) {
            null
        }

    private fun parseJsonBalance(
        jsonString: String,
        source: MizuBalanceSource,
        fallbackCurrency: String
    ): MizuParsedBalance? {
        val root = runCatching { JsonParser.parseString(jsonString) }.getOrNull() ?: return null
        val balanceKeys = listOf(
            "balance_text", "normalized_balance", "remaining_balance",
            "available_balance", "current_balance", "account_balance",
            "wallet_balance", "balance", "credit", "amount", "money", "bal"
        )
        val currencyKeys = listOf("currency", "currency_code", "curr", "unit")

        var detectedCurrency = normalizeCurrencyToken(fallbackCurrency)
        fun scanCurrency(el: JsonElement, depth: Int) {
            if (depth > 4) return
            when {
                el.isJsonObject -> {
                    val obj = el.asJsonObject
                    for (key in currencyKeys) {
                        obj.entrySet().firstOrNull { it.key.equals(key, ignoreCase = true) }?.value
                            ?.takeIf { it.isJsonPrimitive }
                            ?.let { prim ->
                                val norm = normalizeCurrencyToken(prim.asString)
                                if (norm.isNotEmpty()) {
                                    detectedCurrency = norm
                                    return
                                }
                            }
                    }
                    obj.entrySet().forEach { (_, child) -> scanCurrency(child, depth + 1) }
                }
                el.isJsonArray -> el.asJsonArray.forEach { scanCurrency(it, depth + 1) }
            }
        }
        scanCurrency(root, 0)

        fun scanAmount(el: JsonElement, depth: Int): MizuParsedBalance? {
            if (depth > 4) return null
            return when {
                el.isJsonObject -> findInObject(el.asJsonObject, balanceKeys, detectedCurrency, source, depth)
                el.isJsonArray -> findInArray(el.asJsonArray, balanceKeys, detectedCurrency, source, depth)
                else -> null
            }
        }

        return scanAmount(root, 0)
    }

    private fun findInObject(
        obj: JsonObject,
        balanceKeys: List<String>,
        currency: String,
        source: MizuBalanceSource,
        depth: Int
    ): MizuParsedBalance? {
        val entryMap = obj.entrySet().associate { it.key.lowercase(Locale.US) to it.value }
        for (key in balanceKeys) {
            val valEl = entryMap[key] ?: continue
            if (valEl.isJsonPrimitive) {
                val prim = valEl.asJsonPrimitive
                if (prim.isNumber) {
                    return MizuParsedBalance(prim.asDouble, currency, prim.asString, source)
                }
                if (prim.isString) {
                    val str = prim.asString.trim()
                    if (str.isNotBlank()) {
                        val cur = detectCurrencyInText(str).ifBlank { currency }
                        val num = AMOUNT_REGEX.find(str)?.value?.replace(",", "")?.toDoubleOrNull()
                        if (num != null) {
                            return MizuParsedBalance(num, cur, str, source)
                        }
                    }
                }
            }
        }
        for (subKey in listOf("client", "data", "account", "result", "user", "wallet", "balanceinfo")) {
            val child = entryMap[subKey] ?: continue
            val nested = when {
                child.isJsonObject -> findInObject(child.asJsonObject, balanceKeys, currency, source, depth + 1)
                child.isJsonArray && depth < 4 -> findInArray(child.asJsonArray, balanceKeys, currency, source, depth + 1)
                else -> null
            }
            if (nested != null) return nested
        }
        for ((_, child) in obj.entrySet()) {
            if (depth < 3 && (child.isJsonObject || child.isJsonArray)) {
                val nested = when {
                    child.isJsonObject -> findInObject(child.asJsonObject, balanceKeys, currency, source, depth + 1)
                    child.isJsonArray -> findInArray(child.asJsonArray, balanceKeys, currency, source, depth + 1)
                    else -> null
                }
                if (nested != null) return nested
            }
        }
        return null
    }

    private fun findInArray(
        arr: JsonArray,
        balanceKeys: List<String>,
        currency: String,
        source: MizuBalanceSource,
        depth: Int
    ): MizuParsedBalance? {
        for (item in arr) {
            val nested = when {
                item.isJsonObject -> findInObject(item.asJsonObject, balanceKeys, currency, source, depth + 1)
                item.isJsonArray && depth < 4 -> findInArray(item.asJsonArray, balanceKeys, currency, source, depth + 1)
                else -> null
            }
            if (nested != null) return nested
        }
        return null
    }

    private fun parseXmlBalance(
        xml: String,
        source: MizuBalanceSource,
        fallbackCurrency: String
    ): MizuParsedBalance? {
        val xmlCur = Regex("""<(?:currency|curr|unit)[^>]*>\s*([^<]+?)\s*</(?:currency|curr|unit)>""", RegexOption.IGNORE_CASE)
            .find(xml)?.groupValues?.getOrNull(1)
        val currency = normalizeCurrencyToken(xmlCur)
            .ifBlank { detectCurrencyInText(xml) }
            .ifBlank { normalizeCurrencyToken(fallbackCurrency) }

        val tags = listOf("balance", "accountbalance", "availablebalance", "remainingbalance", "credit", "amount", "money")
        for (tag in tags) {
            val tagRegex = Regex("""<$tag[^>]*>\s*([^<]+?)\s*</$tag>""", RegexOption.IGNORE_CASE)
            val inner = tagRegex.find(xml)?.groupValues?.getOrNull(1)?.trim() ?: continue
            val amt = AMOUNT_REGEX.find(inner)?.value?.replace(",", "")?.toDoubleOrNull() ?: continue
            val itemCur = detectCurrencyInText(inner).ifBlank { currency }
            return MizuParsedBalance(amt, itemCur, inner, source)
        }
        return null
    }
}
