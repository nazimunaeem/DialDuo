package com.ipdial.data.cirkle

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.ipdial.data.mybl.MyBlBalanceParser

sealed interface CirkleActionParseResult {
    data class Success(val payload: JsonObject) : CirkleActionParseResult
    data class ActionError(val message: String) : CirkleActionParseResult
    data class Unreadable(val message: String) : CirkleActionParseResult
}

object CirkleBalanceParser {

    fun normalizeMsisdn(raw: String): String? =
        MyBlBalanceParser.normalizeBanglalinkMsisdn(raw)

    fun toInternationalMsisdn(localMsisdn: String): String =
        MyBlBalanceParser.toInternationalMsisdn(localMsisdn)

    fun formatMsisdnDisplay(raw: String): String =
        MyBlBalanceParser.formatMsisdnDisplay(raw)

    fun isValidSixDigitOtp(otp: String): Boolean {
        val clean = otp.trim()
        return clean.length == 6 && clean.all { it.isDigit() }
    }

    fun normalizeBaseUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isBlank()) return DEFAULT_CIRKLE_BASE_URL
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    fun extractMessage(jsonBody: String): String? =
        MyBlBalanceParser.extractMessage(jsonBody)

    fun extractMessage(obj: JsonObject): String? {
        val keys = listOf("message", "error_description", "error", "msg", "detail", "status_message", "title")
        for (k in keys) {
            val v = cleanString(obj, k)
            if (v.isNotBlank()) return v
        }
        return null
    }

    fun extractToken(jsonBody: String): String {
        val tokens = MyBlBalanceParser.extractAuthTokens(jsonBody)
        return tokens?.accessToken.orEmpty()
    }

    /**
     * Parses `GET https://cirkle.digital/api/auth/session` JSON containing `user.accessToken`,
     * `user.refreshToken`, and NextAuth's rolling ISO `expires` timestamp.
     */
    fun parseAuthSessionResponse(jsonBody: String): CirkleSessionSnapshot? {
        val root = parseObject(jsonBody) ?: return null
        val userObj = root.get("user")?.takeIf { it.isJsonObject }?.asJsonObject
        val accessToken = (userObj?.let { cleanString(it, "accessToken") }.orEmpty())
            .ifBlank { cleanString(root, "accessToken") }
            .removePrefix("Bearer ")
            .removePrefix("bearer ")
            .trim()
        val refreshToken = (userObj?.let { cleanString(it, "refreshToken") }.orEmpty())
            .ifBlank { cleanString(root, "refreshToken") }
            .trim()
        val expiresRaw = cleanString(root, "expires")
        val expiresMs = parseIsoExpiryMs(expiresRaw)
            .takeIf { it > 0L }
            ?: if (accessToken.isNotBlank()) {
                com.ipdial.data.session.OperatorCookieHelper.decodeJwtExpiryMs(accessToken)
            } else {
                0L
            }
        val name = userObj?.let { cleanString(it, "name") }.orEmpty()
        val msisdn = userObj?.let { cleanString(it, "msisdn") }.orEmpty()
        val operator = userObj?.let { cleanString(it, "operator") }.orEmpty()
        if (accessToken.isBlank() && refreshToken.isBlank() && expiresMs <= 0L) {
            return null
        }
        return CirkleSessionSnapshot(
            accessToken = accessToken,
            refreshToken = refreshToken,
            sessionExpiresAtMs = expiresMs,
            name = name,
            msisdn = msisdn,
            operator = operator
        )
    }

    private fun parseIsoExpiryMs(raw: String): Long {
        val clean = raw.trim()
        if (clean.isEmpty()) return 0L
        return runCatching {
            java.time.Instant.parse(clean).toEpochMilli()
        }.recoverCatching {
            java.time.OffsetDateTime.parse(clean).toInstant().toEpochMilli()
        }.getOrDefault(0L)
    }

    /**
     * Parses a Next.js App Router RSC `text/x-component` response (`index:json`)
     * or a direct JSON payload containing `"success"`.
     */
    fun parseActionResponse(
        responseText: String,
        httpCode: Int = 200
    ): CirkleActionParseResult {
        for (line in responseText.lineSequence()) {
            val sepIdx = line.indexOf(':')
            if (sepIdx < 0) continue
            val payload = line.substring(sepIdx + 1)
            val obj = parseObject(payload) ?: continue
            if (obj.has("success") && obj.get("success").isJsonPrimitive) {
                val ok = runCatching { obj.get("success").asBoolean }.getOrNull() ?: continue
                return if (!ok) {
                    CirkleActionParseResult.ActionError(
                        message = extractMessage(obj) ?: "Cirkle action failed."
                    )
                } else {
                    CirkleActionParseResult.Success(obj)
                }
            }
        }

        // Fallback if plain JSON was returned directly
        val directObj = parseObject(responseText)
        if (directObj != null && directObj.has("success") && directObj.get("success").isJsonPrimitive) {
            val ok = runCatching { directObj.get("success").asBoolean }.getOrNull()
            if (ok != null) {
                return if (!ok) {
                    CirkleActionParseResult.ActionError(
                        message = extractMessage(directObj) ?: "Cirkle action failed."
                    )
                } else {
                    CirkleActionParseResult.Success(directObj)
                }
            }
        }

        return CirkleActionParseResult.Unreadable(
            "Could not read Cirkle's response (HTTP $httpCode). The site may have changed its login flow."
        )
    }

    /**
     * Extracts a human-readable error message from a Next.js RSC stream (`1:{...}` or `1:E{...}`),
     * direct JSON payload, or concise plain-text error response.
     */
    fun extractErrorMessage(responseText: String): String? {
        val trimmed = responseText.trim()
        if (trimmed.isEmpty()) return null

        for (line in trimmed.lineSequence()) {
            val sepIdx = line.indexOf(':')
            if (sepIdx < 0) continue
            val rawPayload = line.substring(sepIdx + 1).trim()
            val jsonCandidate = if (rawPayload.startsWith("E{")) rawPayload.drop(1) else rawPayload
            val obj = parseObject(jsonCandidate) ?: continue
            val msg = extractMessage(obj)
                ?: obj.get("data")?.takeIf { it.isJsonObject }?.asJsonObject?.let { extractMessage(it) }
            if (!msg.isNullOrBlank()) return msg
        }

        extractMessage(trimmed)?.takeIf { it.isNotBlank() }?.let { return it }

        val looksLikeHtml = trimmed.startsWith("<!", ignoreCase = true) ||
            trimmed.startsWith("<html", ignoreCase = true) ||
            trimmed.contains("<body", ignoreCase = true) ||
            trimmed.contains("<script", ignoreCase = true)
        if (!looksLikeHtml && trimmed.length <= 240 && !trimmed.startsWith("0:{")) {
            val cleanPlain = trimmed
                .replace(Regex("[\\r\\n\\t]+"), " ")
                .replace(Regex("\\s{2,}"), " ")
                .trim()
            if (cleanPlain.isNotEmpty() && cleanPlain.any { it.isLetterOrDigit() }) {
                return cleanPlain
            }
        }
        return null
    }

    fun parseDashboard(
        jsonBody: String,
        fetchedAtMs: Long = System.currentTimeMillis()
    ): CirkleBalanceSummary? {
        val root = when (val parsed = parseActionResponse(jsonBody)) {
            is CirkleActionParseResult.Success -> parsed.payload
            is CirkleActionParseResult.ActionError -> return null
            is CirkleActionParseResult.Unreadable -> parseObject(jsonBody) ?: return null
        }

        if (root.has("success") && root.get("success").isJsonPrimitive) {
            val ok = runCatching { root.get("success").asBoolean }.getOrDefault(true)
            if (!ok && !root.has("data")) return null
        }

        val data = root.get("data")?.takeIf { it.isJsonObject }?.asJsonObject
            ?: root.get("result")?.takeIf { it.isJsonObject }?.asJsonObject
            ?: root

        return parseDashboardDataObject(data, rawJson = root.toString(), fetchedAtMs = fetchedAtMs)
    }

    fun parseDashboardDataObject(
        data: JsonObject,
        rawJson: String = data.toString(),
        fetchedAtMs: Long = System.currentTimeMillis()
    ): CirkleBalanceSummary? {
        val available = cleanString(data, "availableBalance")
        val mainBalance = getDoubleOrNull(data, "mainBalance")
            ?: getDoubleOrNull(data, "main_balance")
            ?: getDoubleOrNull(data, "core_balance")
        val balanceUnit = cleanString(data, "balanceUnit").ifBlank { "৳" }
        val validity = cleanString(data, "balanceValidity")
            .ifBlank { cleanString(data, "balance_validity") }
            .ifBlank { cleanString(data, "expiry_date") }

        val internetBalance = getDoubleOrNull(data, "internetBalance")
            ?: getDoubleOrNull(data, "internet_balance")
        val internetBalanceStr = cleanString(data, "internetBalanceStr")
            .ifBlank { cleanString(data, "internet_balance_str") }
        val internetUnit = cleanString(data, "internetUnit").ifBlank { "GB" }

        val voiceBalance = getIntOrNull(data, "voiceBalance")
            ?: getIntOrNull(data, "voice_balance")
        val voiceUnit = cleanString(data, "voiceUnit").ifBlank { "Mins" }

        val smsBalance = getIntOrNull(data, "smsBalance")
            ?: getIntOrNull(data, "sms_balance")
        val smsUnit = cleanString(data, "smsUnit").ifBlank { "SMS" }

        val points = getIntOrNull(data, "points")
            ?: getIntOrNull(data, "loyaltyPoints")
        val loyaltyCategory = cleanString(data, "loyaltyCategory")
            .ifBlank { cleanString(data, "loyalty_category") }
            .ifBlank { cleanString(data, "tier") }

        val hasAnyMetric = mainBalance != null ||
            internetBalance != null ||
            internetBalanceStr.isNotBlank() ||
            voiceBalance != null ||
            smsBalance != null ||
            points != null ||
            loyaltyCategory.isNotBlank() ||
            validity.isNotBlank() ||
            available.isNotBlank()

        if (!hasAnyMetric) return null

        return CirkleBalanceSummary(
            mainBalance = mainBalance,
            balanceUnit = balanceUnit,
            availableBalance = available,
            balanceValidity = validity,
            internetBalance = internetBalance,
            internetBalanceStr = internetBalanceStr,
            internetUnit = internetUnit,
            voiceBalance = voiceBalance,
            voiceUnit = voiceUnit,
            smsBalance = smsBalance,
            smsUnit = smsUnit,
            points = points,
            loyaltyCategory = loyaltyCategory,
            rawJson = rawJson,
            fetchedAtMs = fetchedAtMs
        )
    }

    private fun parseObject(jsonBody: String): JsonObject? {
        val trimmed = jsonBody.trim()
        if (trimmed.isEmpty()) return null
        return try {
            val el = JsonParser.parseString(trimmed)
            if (el.isJsonObject) el.asJsonObject else null
        } catch (_: Throwable) {
            null
        }
    }

    private fun cleanString(obj: JsonObject, key: String): String {
        val el: JsonElement = obj.get(key) ?: return ""
        if (el.isJsonNull || !el.isJsonPrimitive) return ""
        val raw = el.asString.trim()
        if (raw.isEmpty() ||
            raw.equals("\$undefined", ignoreCase = true) ||
            raw.equals("undefined", ignoreCase = true) ||
            raw.equals("null", ignoreCase = true)
        ) {
            return ""
        }
        return raw
    }

    private fun getDoubleOrNull(obj: JsonObject, key: String): Double? {
        val el = obj.get(key) ?: return null
        if (el.isJsonNull || !el.isJsonPrimitive) return null
        val str = el.asString.trim()
        if (str.isEmpty() || str.equals("\$undefined", ignoreCase = true)) return null
        return str.toDoubleOrNull()
    }

    private fun getIntOrNull(obj: JsonObject, key: String): Int? {
        val el = obj.get(key) ?: return null
        if (el.isJsonNull || !el.isJsonPrimitive) return null
        val str = el.asString.trim()
        if (str.isEmpty() || str.equals("\$undefined", ignoreCase = true)) return null
        return str.toIntOrNull() ?: str.toDoubleOrNull()?.toInt()
    }
}
