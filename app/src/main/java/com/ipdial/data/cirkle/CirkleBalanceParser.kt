package com.ipdial.data.cirkle

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.ipdial.data.mybl.MyBlBalanceParser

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

    fun extractToken(jsonBody: String): String {
        val tokens = MyBlBalanceParser.extractAuthTokens(jsonBody)
        return tokens?.accessToken.orEmpty()
    }

    fun parseDashboard(
        jsonBody: String,
        fetchedAtMs: Long = System.currentTimeMillis()
    ): CirkleBalanceSummary? {
        val root = parseObject(jsonBody) ?: return null
        if (root.has("success") && root.get("success").isJsonPrimitive) {
            val ok = runCatching { root.get("success").asBoolean }.getOrDefault(true)
            if (!ok && !root.has("data")) return null
        }

        val data = root.get("data")?.takeIf { it.isJsonObject }?.asJsonObject
            ?: root.get("result")?.takeIf { it.isJsonObject }?.asJsonObject
            ?: root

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
            rawJson = jsonBody,
            fetchedAtMs = fetchedAtMs
        )
    }

    private fun parseObject(jsonBody: String): JsonObject? {
        if (jsonBody.isBlank()) return null
        return try {
            val el = JsonParser.parseString(jsonBody)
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
