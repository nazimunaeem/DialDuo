package com.ipdial.data.gp

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import java.util.Locale

sealed interface GpJsonParseResult {
    data class Success(val payload: JsonObject) : GpJsonParseResult
    data class Failure(val message: String, val httpCode: Int = 0) : GpJsonParseResult
}

sealed interface GpDashboardParseResult {
    data class Success(val summary: GpBalanceSummary) : GpDashboardParseResult
    data class Failure(val message: String) : GpDashboardParseResult
}

object GpDashboardParser {

    private val gson = Gson()
    private val msisdnRegex = Regex("^01\\d{9}$")
    private val otpRegex = Regex("^\\d{1,8}$")
    private val controlCharRegex = Regex("[\\r\\n\\u0000]")
    private val nextDataScriptRegex = Regex(
        """<script\b[^>]*\bid\s*=\s*["']__NEXT_DATA__["'][^>]*>(.*?)</script>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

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
        return if (msisdnRegex.matches(local)) local else null
    }

    fun formatMsisdnDisplay(msisdn: String): String {
        val local = normalizeMsisdn(msisdn) ?: return msisdn.trim()
        return "${local.substring(0, 5)}-${local.substring(5)}"
    }

    fun isValidOtp(raw: String): Boolean = otpRegex.matches(raw.trim())

    fun sanitizeToken(raw: String): String {
        val cleaned = raw.trim()
            .removePrefix("Bearer ")
            .removePrefix("bearer ")
            .trim()
        return controlCharRegex.replace(cleaned, "")
    }

    fun sanitizeHeaderValue(raw: String): String =
        controlCharRegex.replace(raw.trim(), "")

    fun parseJsonResponse(body: String, httpCode: Int): GpJsonParseResult {
        val parsedElement = try {
            val trimmed = body.trim()
            if (trimmed.isEmpty()) null else JsonParser.parseString(trimmed)
        } catch (_: Throwable) {
            null
        }

        if (parsedElement == null) {
            return if (httpCode >= 400) {
                GpJsonParseResult.Failure("Grameenphone returned HTTP $httpCode.", httpCode)
            } else {
                GpJsonParseResult.Failure("Grameenphone returned an unreadable response.", httpCode)
            }
        }

        if (httpCode >= 400) {
            val obj = if (parsedElement.isJsonObject) parsedElement.asJsonObject else null
            var message: String? = null
            var errorsElement: JsonElement? = obj?.get("errors")?.takeIf { !it.isJsonNull }

            val rawMessageEl = obj?.get("message")?.takeIf { !it.isJsonNull }
            if (rawMessageEl != null) {
                when {
                    rawMessageEl.isJsonObject -> errorsElement = rawMessageEl
                    rawMessageEl.isJsonArray -> {
                        message = rawMessageEl.asJsonArray
                            .mapNotNull { primitiveString(it) }
                            .joinToString("; ")
                            .ifBlank { null }
                    }
                    rawMessageEl.isJsonPrimitive -> {
                        message = rawMessageEl.asString.trim().ifBlank { null }
                    }
                }
            }

            if (errorsElement != null && errorsElement.isJsonObject) {
                val collected = mutableListOf<String>()
                for ((_, value) in errorsElement.asJsonObject.entrySet()) {
                    if (value.isJsonArray) {
                        for (item in value.asJsonArray) {
                            elementToDisplayString(item).takeIf { it.isNotBlank() }?.let { collected.add(it) }
                        }
                    } else if (!value.isJsonNull) {
                        elementToDisplayString(value).takeIf { it.isNotBlank() }?.let { collected.add(it) }
                    }
                }
                if (collected.isNotEmpty()) {
                    message = collected.joinToString("; ")
                }
            }

            if (message.isNullOrBlank() && obj != null) {
                message = apiErrorDetail(obj).ifBlank { null }
            }

            val fullMsg = if (!message.isNullOrBlank()) {
                "Grameenphone returned HTTP $httpCode: $message"
            } else {
                "Grameenphone returned HTTP $httpCode."
            }
            return GpJsonParseResult.Failure(fullMsg, httpCode)
        }

        if (!parsedElement.isJsonObject) {
            return GpJsonParseResult.Failure(
                "Grameenphone returned an unexpected response format.",
                httpCode
            )
        }

        return GpJsonParseResult.Success(parsedElement.asJsonObject)
    }

    fun apiErrorDetail(obj: JsonObject): String {
        val candidates = listOf("message", "error", "errors")
        for (key in candidates) {
            val el = obj.get(key)
            val str = elementToDisplayString(el)
            if (str.isNotBlank()) return str
        }
        val dataObj = obj.get("data")?.takeIf { it.isJsonObject }?.asJsonObject
        if (dataObj != null) {
            for (key in listOf("message", "error")) {
                val str = elementToDisplayString(dataObj.get(key))
                if (str.isNotBlank()) return str
            }
        }
        return ""
    }

    fun isTruthyStatus(obj: JsonObject): Boolean {
        val el = obj.get("status") ?: return false
        if (el.isJsonNull || !el.isJsonPrimitive) return false
        val prim = el.asJsonPrimitive
        return when {
            prim.isBoolean -> prim.asBoolean
            prim.isNumber -> prim.asDouble != 0.0
            prim.isString -> {
                val s = prim.asString.trim().lowercase(Locale.US)
                s.isNotEmpty() && s != "false" && s != "0" && s != "null"
            }
            else -> false
        }
    }

    fun isExplicitFalseStatus(obj: JsonObject): Boolean {
        val el = obj.get("status") ?: return false
        if (!el.isJsonPrimitive) return false
        val prim = el.asJsonPrimitive
        return prim.isBoolean && !prim.asBoolean
    }

    fun extractAccessToken(verifyObj: JsonObject): String? {
        val direct = primitiveString(verifyObj.get("access_token"))
            ?.let(::sanitizeToken)
            ?.takeIf { it.isNotBlank() }
        if (direct != null) return direct

        val tokenEl = verifyObj.get("token")
        if (tokenEl != null && tokenEl.isJsonObject) {
            val nested = primitiveString(tokenEl.asJsonObject.get("token"))
                ?.let(::sanitizeToken)
                ?.takeIf { it.isNotBlank() }
            if (nested != null) return nested
        } else if (tokenEl != null && tokenEl.isJsonPrimitive) {
            val single = primitiveString(tokenEl)
                ?.let(::sanitizeToken)
                ?.takeIf { it.isNotBlank() }
            if (single != null) return single
        }

        return null
    }

    fun extractRefreshToken(verifyObj: JsonObject): String? {
        val direct = primitiveString(verifyObj.get("refresh_token"))
            ?.let(::sanitizeToken)
            ?.takeIf { it.isNotBlank() }
        if (direct != null) return direct

        val tokenEl = verifyObj.get("token")
        if (tokenEl != null && tokenEl.isJsonObject) {
            val nested = primitiveString(tokenEl.asJsonObject.get("refresh_token"))
                ?.let(::sanitizeToken)
                ?.takeIf { it.isNotBlank() }
            if (nested != null) return nested
        }
        return null
    }

    fun extractExpiresInSeconds(verifyObj: JsonObject): Long {
        val direct = parseDoubleElement(verifyObj.get("expires_in"))?.toLong() ?: 0L
        if (direct > 0L) return direct
        val tokenEl = verifyObj.get("token")
        if (tokenEl != null && tokenEl.isJsonObject) {
            val nested = parseDoubleElement(tokenEl.asJsonObject.get("expires_in"))?.toLong() ?: 0L
            if (nested > 0L) return nested
        }
        return 0L
    }

    fun parseAccountMetadata(accountObj: JsonObject): Pair<String, String> {
        val rootData = accountObj.get("data")?.takeIf { it.isJsonObject }?.asJsonObject ?: accountObj
        val title = listOf("name", "customerName", "customer_name", "fullName", "full_name")
            .firstNotNullOfOrNull { key -> primitiveString(rootData.get(key))?.takeIf { it.isNotBlank() } }
            .orEmpty()
        val connType = listOf("connectionType", "connection_type", "customerType", "customer_type", "serviceType", "packageType")
            .firstNotNullOfOrNull { key -> primitiveString(rootData.get(key))?.takeIf { it.isNotBlank() } }
            .orEmpty()
        return title to connType
    }

    fun extractFallbackBalance(accountObj: JsonObject): Double? {
        val rootData = accountObj.get("data")?.takeIf { it.isJsonObject }?.asJsonObject
        return extractBalanceFromObject(rootData) ?: extractBalanceFromObject(accountObj)
    }

    private fun extractBalanceFromObject(obj: JsonObject?): Double? {
        if (obj == null) return null
        val keys = listOf(
            "balance",
            "mainBalance",
            "main_balance",
            "accountBalance",
            "account_balance",
            "availableBalance",
            "available_balance"
        )
        for (key in keys) {
            val value = parseDoubleElement(obj.get(key))
            if (value != null) return value
        }
        return null
    }

    private fun extractNextDataJson(pageHtml: String): String? {
        val idIdx = pageHtml.indexOf("__NEXT_DATA__")
        if (idIdx >= 0) {
            val scriptStart = pageHtml.lastIndexOf("<script", startIndex = idIdx, ignoreCase = true)
            if (scriptStart >= 0 && (idIdx - scriptStart) < 256) {
                val tagClose = pageHtml.indexOf('>', startIndex = idIdx)
                if (tagClose > idIdx) {
                    val scriptEnd = pageHtml.indexOf("</script", startIndex = tagClose + 1, ignoreCase = true)
                    if (scriptEnd > tagClose) {
                        val content = pageHtml.substring(tagClose + 1, scriptEnd).trim()
                        if (content.isNotEmpty()) return content
                    }
                }
            }
        }
        return nextDataScriptRegex.find(pageHtml)?.groupValues?.getOrNull(1)?.trim()
    }

    fun parseDashboardHtml(
        pageHtml: String,
        accountTitle: String = "",
        connectionType: String = "",
        fetchedAtMs: Long = System.currentTimeMillis(),
        fallbackBalance: Double? = null
    ): GpDashboardParseResult {
        val nextDataRaw = extractNextDataJson(pageHtml)
            ?: return GpDashboardParseResult.Failure("Dashboard did not include its Next.js data block.")

        val nextDataEl = try {
            JsonParser.parseString(nextDataRaw)
        } catch (_: Throwable) {
            return GpDashboardParseResult.Failure("Dashboard returned invalid page data.")
        }

        if (!nextDataEl.isJsonObject) {
            return GpDashboardParseResult.Failure("Dashboard returned an unexpected page-data format.")
        }

        val propsEl = nextDataEl.asJsonObject.get("props")
        val pagePropsEl = if (propsEl != null && propsEl.isJsonObject) {
            propsEl.asJsonObject.get("pageProps")
        } else {
            null
        }
        if (pagePropsEl == null || !pagePropsEl.isJsonObject) {
            return GpDashboardParseResult.Failure("Dashboard did not include page properties.")
        }

        val pagePropsObj = pagePropsEl.asJsonObject
        val dashboardEl = pagePropsObj.get("dashboard_basic_data")
        val dashboardData = if (dashboardEl != null && dashboardEl.isJsonObject) {
            dashboardEl.asJsonObject
        } else {
            JsonObject()
        }

        val requiredFields = listOf("balance", "int_available", "voice_available", "sms_available")
        val missingKeys = requiredFields.filter { field -> !dashboardData.has(field) }
        val hasAnyNonNull = requiredFields.any { field ->
            val el = dashboardData.get(field)
            el != null && !el.isJsonNull
        }

        if (missingKeys.isNotEmpty() || (!hasAnyNonNull && fallbackBalance == null)) {
            val nullOrMissingFields = requiredFields.filter { field ->
                val el = dashboardData.get(field)
                el == null || el.isJsonNull
            }
            val fieldsDesc = describeResponseShape(dashboardData, "dashboard_basic_data")
                .joinToString("; ")
                .ifBlank { "(none)" }
            return GpDashboardParseResult.Failure(
                "Dashboard did not return all expected balance fields. " +
                    "Missing fields: ${nullOrMissingFields.joinToString(", ")}. " +
                    "Available dashboard fields and types: $fieldsDesc"
            )
        }

        val balanceEl = dashboardData.get("balance")
        val rawBalanceText = elementToDisplayString(balanceEl)
        val numericBalance = parseDoubleElement(balanceEl)
            ?: extractBalanceFromObject(pagePropsObj)
            ?: fallbackBalance
        val mainBalanceText = when {
            numericBalance != null -> "৳ ${String.format(Locale.US, "%.2f", numericBalance)}"
            rawBalanceText.isNotBlank() -> "৳ $rawBalanceText"
            else -> "—"
        }

        val internetStr = elementToDisplayString(dashboardData.get("int_available")).ifBlank { "0 MB" }
        val voiceRaw = formatNumericOrString(dashboardData.get("voice_available")).ifBlank { "0" }
        val voiceDisplay = if (voiceRaw.contains("min", ignoreCase = true)) voiceRaw else "$voiceRaw Min"

        val smsRaw = formatNumericOrString(dashboardData.get("sms_available")).ifBlank { "0" }
        val smsDisplay = if (smsRaw.contains("sms", ignoreCase = true)) smsRaw else "$smsRaw SMS"

        return GpDashboardParseResult.Success(
            GpBalanceSummary(
                mainBalance = numericBalance,
                mainBalanceText = mainBalanceText,
                internetAvailable = internetStr,
                voiceRaw = voiceRaw,
                voiceDisplay = voiceDisplay,
                smsRaw = smsRaw,
                smsDisplay = smsDisplay,
                accountTitle = accountTitle,
                connectionType = connectionType,
                fetchedAtMs = fetchedAtMs
            )
        )
    }

    fun describeResponseShape(
        value: JsonElement?,
        path: String = "data",
        fields: MutableList<String> = mutableListOf()
    ): List<String> {
        if (fields.size >= 40) return fields
        if (value == null || value.isJsonNull) {
            fields.add("$path: NoneType")
            return fields
        }
        when {
            value.isJsonObject -> {
                val obj = value.asJsonObject
                if (obj.size() == 0) {
                    fields.add("$path: empty object")
                }
                for ((key, item) in obj.entrySet()) {
                    val itemPath = "$path.$key"
                    if (item.isJsonObject || item.isJsonArray) {
                        describeResponseShape(item, itemPath, fields)
                    } else {
                        fields.add("$itemPath: ${jsonTypeName(item)}")
                    }
                    if (fields.size >= 40) break
                }
            }
            value.isJsonArray -> {
                val arr = value.asJsonArray
                if (arr.size() == 0) {
                    fields.add("$path: empty array")
                }
                val limit = minOf(arr.size(), 3)
                for (idx in 0 until limit) {
                    val item = arr.get(idx)
                    val itemPath = "$path[$idx]"
                    if (item.isJsonObject || item.isJsonArray) {
                        describeResponseShape(item, itemPath, fields)
                    } else {
                        fields.add("$itemPath: ${jsonTypeName(item)}")
                    }
                    if (fields.size >= 40) break
                }
            }
            else -> fields.add("$path: ${jsonTypeName(value)}")
        }
        return fields
    }

    fun summaryToJson(summary: GpBalanceSummary): String = gson.toJson(summary)

    fun summaryFromJson(rawJson: String, fallbackFetchedAtMs: Long = 0L): GpBalanceSummary? {
        if (rawJson.isBlank()) return null
        return runCatching {
            val parsed = gson.fromJson(rawJson, GpBalanceSummary::class.java) ?: return null
            if (parsed.fetchedAtMs <= 0L && fallbackFetchedAtMs > 0L) {
                parsed.copy(fetchedAtMs = fallbackFetchedAtMs)
            } else {
                parsed
            }
        }.getOrNull()
    }

    private fun jsonTypeName(el: JsonElement?): String {
        if (el == null || el.isJsonNull) return "null"
        if (el.isJsonObject) return "object"
        if (el.isJsonArray) return "array"
        val prim = el.asJsonPrimitive
        return when {
            prim.isBoolean -> "bool"
            prim.isNumber -> {
                val s = prim.asString
                if (s.contains('.')) "float" else "int"
            }
            else -> "str"
        }
    }

    private fun primitiveString(el: JsonElement?): String? {
        if (el == null || el.isJsonNull || !el.isJsonPrimitive) return null
        return el.asString.trim()
    }

    private fun parseDoubleElement(el: JsonElement?): Double? {
        if (el == null || el.isJsonNull || !el.isJsonPrimitive) return null
        val prim = el.asJsonPrimitive
        if (prim.isNumber) return prim.asDouble
        if (prim.isString) return prim.asString.trim().toDoubleOrNull()
        return null
    }

    private fun formatNumericOrString(el: JsonElement?): String {
        if (el == null || el.isJsonNull) return ""
        if (el.isJsonPrimitive) {
            val prim: JsonPrimitive = el.asJsonPrimitive
            if (prim.isNumber) {
                val d = prim.asDouble
                return if (d % 1.0 == 0.0) d.toLong().toString() else prim.asString.trim()
            }
            return prim.asString.trim()
        }
        return el.toString()
    }

    private fun elementToDisplayString(el: JsonElement?): String {
        if (el == null || el.isJsonNull) return ""
        return when {
            el.isJsonPrimitive -> el.asString.trim()
            else -> el.toString()
        }
    }
}
