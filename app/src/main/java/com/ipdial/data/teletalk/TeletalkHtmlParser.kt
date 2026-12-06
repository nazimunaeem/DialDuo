package com.ipdial.data.teletalk

import com.google.gson.Gson
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Locale

data class TeletalkLoginForm(
    val actionUrl: String,
    val inputs: LinkedHashMap<String, String>
)

object TeletalkHtmlParser {

    private val gson = Gson()
    private val VOID_TAGS = setOf(
        "area", "base", "br", "col", "embed", "hr", "img", "input",
        "link", "meta", "param", "source", "track", "wbr"
    )

    private val htmlCommentRegex = Regex("(?s)<!--.*?-->")
    private val scriptStyleRegex = Regex("(?is)<(script|style)\\b[^>]*>.*?</\\1>")
    private val tagRegex = Regex("(?is)<[^>]+>")
    private val numericEntityRegex = Regex("&#(\\d+);")
    private val hexEntityRegex = Regex("(?i)&#x([0-9a-f]+);")
    private val whitespaceRegex = Regex("\\s+")
    private val mbValueRegex = Regex("^\\s*([\\d,]+(?:\\.\\d+)?)\\s*MB\\s*$", RegexOption.IGNORE_CASE)
    private val timestamp14Regex = Regex("^\\d{14}$")

    fun normalizeMsisdn(raw: String): String? {
        val digits = raw.filter { it.isDigit() }
        val local = when {
            digits.length == 13 && digits.startsWith("8801") -> digits.substring(2)
            digits.length == 14 && digits.startsWith("08801") -> digits.substring(3)
            digits.length == 15 && digits.startsWith("008801") -> digits.substring(4)
            digits.length == 10 && digits.startsWith("1") -> "0$digits"
            digits.length == 11 && digits.startsWith("01") -> digits
            else -> return null
        }
        return if (local.length == 11 && local.startsWith("01")) local else null
    }

    fun formatMsisdnDisplay(msisdn: String): String {
        val local = normalizeMsisdn(msisdn) ?: return msisdn
        return if (local.length == 11) {
            "${local.substring(0, 5)}-${local.substring(5)}"
        } else {
            local
        }
    }

    fun extractLoginForm(html: String, baseUrl: String): TeletalkLoginForm? {
        val cleanHtml = htmlCommentRegex.replace(html, "")
        val formRegex = Regex("(?is)<form\\b((?:[^>\"']|\"[^\"]*\"|'[^']*')*)>(.*?)</form>")
        val allForms = formRegex.findAll(cleanHtml).toList()
        val matched = allForms.firstOrNull { match ->
            hasAttrValue(match.groupValues[1], "id", "login-form")
        } ?: allForms.firstOrNull { match ->
            val action = extractAttrValue(match.groupValues[1], "action").orEmpty()
            action.contains("login", ignoreCase = true)
        } ?: return null

        val attrs = matched.groupValues[1]
        val innerHtml = matched.groupValues[2]
        val rawAction = extractAttrValue(attrs, "action").orEmpty()
        val actionUrl = resolveUrl(baseUrl, rawAction.ifBlank { baseUrl })

        val inputs = LinkedHashMap<String, String>()
        val inputTagRegex = Regex("(?is)<input\\b((?:[^>\"']|\"[^\"]*\"|'[^']*')*)>")
        for (inputMatch in inputTagRegex.findAll(innerHtml)) {
            val inputAttrs = inputMatch.groupValues[1]
            val name = extractAttrValue(inputAttrs, "name")?.takeIf { it.isNotBlank() } ?: continue
            val value = extractAttrValue(inputAttrs, "value").orEmpty()
            inputs[name] = value
        }
        return TeletalkLoginForm(actionUrl = actionUrl, inputs = inputs)
    }

    fun hasLoginForm(html: String): Boolean {
        val cleanHtml = htmlCommentRegex.replace(html, "")
        val formOpenRegex = Regex("(?is)<form\\b((?:[^>\"']|\"[^\"]*\"|'[^']*')*)>")
        return formOpenRegex.findAll(cleanHtml).any { match ->
            hasAttrValue(match.groupValues[1], "id", "login-form")
        }
    }

    fun extractErrorText(html: String): String {
        val alertInner = extractElementByClass(html, "alert-danger")
        if (!alertInner.isNullOrBlank()) {
            val text = stripHtml(alertInner)
            if (text.isNotBlank()) return text
        }
        val divResultInner = extractElementById(html, "divResult")
        if (!divResultInner.isNullOrBlank()) {
            val text = stripHtml(divResultInner)
            if (text.isNotBlank()) return text
        }
        return ""
    }

    fun hasDashboardTabs(html: String): Boolean =
        extractElementById(html, "balance-main") != null ||
            extractElementById(html, "balance-internet") != null

    fun extractPageTitle(html: String): String {
        val match = Regex("(?is)<title\\b[^>]*>(.*?)</title>").find(html) ?: return "No page title"
        val cleaned = stripHtml(match.groupValues[1])
        return cleaned.ifBlank { "No page title" }
    }

    fun parseApiBalanceText(raw: String): String = stripHtml(raw)

    fun parseDashboard(
        html: String,
        fetchedAtMs: Long = System.currentTimeMillis()
    ): TeletalkBalanceSummary {
        val mainTabHtml = extractElementById(html, "balance-main")
        val internetTabHtml = extractElementById(html, "balance-internet")

        val topProfileHtml = extractElementByClass(html, "topusersecton") ?: html
        val userH3Text = findTagsWithClasses(topProfileHtml, "h3", listOf("m-b-0")).firstOrNull()

        val balanceSourceHtml = mainTabHtml ?: html
        val balanceH3Inner = extractElementById(balanceSourceHtml, "user-balance")
        val balanceText = balanceH3Inner?.let { stripHtml(it) }.orEmpty()

        var mainBalance = "N/A"
        var mainValidTill = "N/A"
        var dataPackage = "N/A"
        var remainingData = "N/A"
        var dataValidTill = "N/A"

        if (balanceText.isNotBlank() && !balanceText.equals("TK", ignoreCase = true)) {
            mainBalance = balanceText
        }

        if (!mainTabHtml.isNullOrBlank()) {
            val mainValues = findTagsWithClasses(mainTabHtml, "h3", listOf("m-b-0", "font-light"))
            if (mainValues.size > 1) {
                mainValidTill = formatValidity(mainValues[1])
            }
        }

        if (!internetTabHtml.isNullOrBlank()) {
            val internetValues = findTagsWithClasses(internetTabHtml, "h5", listOf("m-b-0", "font-light"))
            if (internetValues.isNotEmpty() && internetValues[0].isNotBlank()) {
                dataPackage = internetValues[0]
            }
            if (internetValues.size > 1 && internetValues[1].isNotBlank()) {
                remainingData = toGigabytes(internetValues[1])
            }
            if (internetValues.size > 2 && internetValues[2].isNotBlank()) {
                dataValidTill = formatValidity(internetValues[2])
            }
        }

        return TeletalkBalanceSummary(
            subscriberName = userH3Text?.takeIf { it.isNotBlank() } ?: "Subscriber",
            mainBalance = mainBalance,
            mainValidTill = mainValidTill,
            dataPackage = dataPackage,
            remainingData = remainingData,
            dataValidTill = dataValidTill,
            fetchedAtMs = fetchedAtMs
        )
    }

    fun toGigabytes(value: String): String {
        val trimmed = value.trim()
        val match = mbValueRegex.matchEntire(trimmed) ?: return trimmed
        val numeric = match.groupValues[1].replace(",", "").toDoubleOrNull() ?: return trimmed
        val gb = numeric / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatValidity(value: String): String {
        val trimmed = value.trim()
        if (!timestamp14Regex.matches(trimmed)) return trimmed
        return try {
            val parser = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply {
                isLenient = false
            }
            val date = parser.parse(trimmed) ?: return trimmed
            SimpleDateFormat("dd MMM yyyy, HH:mm:ss", Locale.US).format(date)
        } catch (_: Exception) {
            trimmed
        }
    }

    fun summaryToJson(summary: TeletalkBalanceSummary): String = gson.toJson(summary)

    fun summaryFromJson(
        rawJson: String,
        fallbackFetchedAtMs: Long = 0L
    ): TeletalkBalanceSummary? {
        if (rawJson.isBlank()) return null
        return runCatching {
            val parsed = gson.fromJson(rawJson, TeletalkBalanceSummary::class.java) ?: return null
            if (parsed.fetchedAtMs <= 0L && fallbackFetchedAtMs > 0L) {
                parsed.copy(fetchedAtMs = fallbackFetchedAtMs)
            } else {
                parsed
            }
        }.getOrNull()
    }

    private fun resolveUrl(baseUrl: String, relativeOrAbsolute: String): String {
        return try {
            URI(baseUrl).resolve(relativeOrAbsolute).toString()
        } catch (_: Exception) {
            relativeOrAbsolute.ifBlank { baseUrl }
        }
    }

    private fun findTagsWithClasses(
        html: String,
        tagName: String,
        requiredClasses: List<String>
    ): List<String> {
        val regex = Regex("(?is)<$tagName\\b([^>]*)>(.*?)</$tagName>")
        val results = mutableListOf<String>()
        for (match in regex.findAll(html)) {
            val attrs = match.groupValues[1]
            val classTokens = extractClassTokens(attrs)
            if (requiredClasses.all { it in classTokens }) {
                results.add(stripHtml(match.groupValues[2]))
            }
        }
        return results
    }

    private fun extractElementById(html: String, id: String): String? {
        val openRegex = Regex("(?is)<([a-z][a-z0-9]*)\\b([^>]*\\bid\\s*=\\s*['\"]?${Regex.escape(id)}['\"]?[^>]*)>")
        for (match in openRegex.findAll(html)) {
            val tagName = match.groupValues[1].lowercase(Locale.US)
            val attrs = match.groupValues[2]
            if (hasAttrValue(attrs, "id", id)) {
                return extractInnerHtmlFromOpenTag(html, tagName, match.range.first, match.range.last + 1)
            }
        }
        return null
    }

    private fun extractElementByClass(html: String, className: String): String? {
        val openRegex = Regex("(?is)<([a-z][a-z0-9]*)\\b([^>]*\\bclass\\s*=\\s*[^>]*${Regex.escape(className)}[^>]*)>")
        for (match in openRegex.findAll(html)) {
            val tagName = match.groupValues[1].lowercase(Locale.US)
            val attrs = match.groupValues[2]
            if (className in extractClassTokens(attrs)) {
                return extractInnerHtmlFromOpenTag(html, tagName, match.range.first, match.range.last + 1)
            }
        }
        return null
    }

    private fun extractInnerHtmlFromOpenTag(
        html: String,
        tagName: String,
        openStart: Int,
        contentStart: Int
    ): String? {
        if (tagName in VOID_TAGS) return ""
        val openTagChunk = html.substring(openStart, contentStart)
        if (openTagChunk.trimEnd().endsWith("/>")) return ""

        val tagBoundaryRegex = Regex("(?is)<(/?)$tagName\\b[^>]*>")
        var depth = 1
        var cursor = contentStart
        while (cursor < html.length) {
            val m = tagBoundaryRegex.find(html, cursor) ?: break
            val isClosing = m.groupValues[1] == "/"
            val fullTag = m.value
            val isSelfClosing = !isClosing && fullTag.trimEnd().endsWith("/>")
            if (isClosing) {
                depth--
                if (depth == 0) {
                    return html.substring(contentStart, m.range.first)
                }
            } else if (!isSelfClosing) {
                depth++
            }
            cursor = m.range.last + 1
        }
        return html.substring(contentStart)
    }

    private fun hasAttrValue(attrs: String, attrName: String, expected: String): Boolean {
        val value = extractAttrValue(attrs, attrName) ?: return false
        return value.equals(expected, ignoreCase = false)
    }

    private fun extractClassTokens(attrs: String): Set<String> {
        val raw = extractAttrValue(attrs, "class") ?: return emptySet()
        return raw.split(whitespaceRegex).filter { it.isNotBlank() }.toSet()
    }

    private fun extractAttrValue(attrs: String, attrName: String): String? {
        val boundary = "(?<![A-Za-z0-9_:-])"
        val quotedRegex = Regex("(?is)$boundary${Regex.escape(attrName)}\\s*=\\s*\"([^\"]*)\"")
        quotedRegex.find(attrs)?.let { return decodeHtmlEntities(it.groupValues[1]) }

        val singleQuotedRegex = Regex("(?is)$boundary${Regex.escape(attrName)}\\s*=\\s*'([^']*)'")
        singleQuotedRegex.find(attrs)?.let { return decodeHtmlEntities(it.groupValues[1]) }

        val unquotedRegex = Regex("(?is)$boundary${Regex.escape(attrName)}\\s*=\\s*([^\\s\"'=<>`]+)")
        unquotedRegex.find(attrs)?.let { return decodeHtmlEntities(it.groupValues[1]) }

        return null
    }

    internal fun stripHtml(raw: String): String {
        if (raw.isBlank()) return ""
        val withoutScripts = scriptStyleRegex.replace(raw, " ")
        val withoutTags = tagRegex.replace(withoutScripts, " ")
        val decoded = decodeHtmlEntities(withoutTags)
        return whitespaceRegex.replace(decoded, " ").trim()
    }

    internal fun decodeHtmlEntities(input: String): String {
        var text = input
            .replace("&nbsp;", " ")
            .replace("&#160;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&#039;", "'")
        text = numericEntityRegex.replace(text) { m ->
            m.groupValues[1].toIntOrNull()?.let { code ->
                if (code in 1..0x10FFFF) String(Character.toChars(code)) else m.value
            } ?: m.value
        }
        text = hexEntityRegex.replace(text) { m ->
            m.groupValues[1].toIntOrNull(16)?.let { code ->
                if (code in 1..0x10FFFF) String(Character.toChars(code)) else m.value
            } ?: m.value
        }
        return text
    }
}
