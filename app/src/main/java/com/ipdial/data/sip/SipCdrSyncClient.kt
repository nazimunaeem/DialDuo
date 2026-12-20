package com.ipdial.data.sip

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallLogEntry
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

data class SipCdrRecord(
    val callUuid: String,
    val callerNumber: String,
    val calleeNumber: String,
    val status: String,
    val sipStatusCode: Int?,
    val hangupCause: String,
    val startTimeIso: String,
    val timestampMs: Long,
    val durationSeconds: Long,
    val clientName: String,
    val gatewayName: String
)

data class MissedOfflineCall(
    val callUuid: String,
    val accountId: String,
    val lineLabel: String,
    val callerNumber: String,
    val timestampMs: Long,
    val sipStatusCode: Int?,
    val hangupCause: String
)

sealed interface CdrLoginResult {
    data class Success(val token: String) : CdrLoginResult
    data class Failed(val message: String, val httpCode: Int? = null) : CdrLoginResult
}

sealed interface CdrFetchResult {
    data class Success(val records: List<SipCdrRecord>) : CdrFetchResult
    data object Unauthorized : CdrFetchResult
    data class Failed(val message: String, val httpCode: Int? = null) : CdrFetchResult
}

/**
 * Pure CDR client, parser, and offline missed-call matcher for BanglaCall (sip.amarip.net)
 * and iCallBD (billing.webvoice.net) REST billing portals.
 */
object SipCdrSyncClient {

    private val CDR_QUERY_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm", Locale.US)

    private val MISSED_STATUSES = setOf(
        "no_answer",
        "noanswer",
        "missed",
        "failed",
        "busy",
        "cancel",
        "cancelled",
        "canceled",
        "unanswered"
    )

    private val COMPLETED_STATUSES = setOf(
        "completed",
        "answered",
        "connected",
        "success",
        "ok"
    )

    private val MISSED_SIP_CODES = setOf(408, 480, 486, 487, 500, 502, 503, 504, 600, 603)

    private const val DUPLICATE_WINDOW_MS = 90_000L
    private const val DEFAULT_CONNECT_TIMEOUT_MS = 10_000
    private const val DEFAULT_READ_TIMEOUT_MS = 12_000

    fun resolveCdrBaseUrls(domainOrHost: String): List<String> {
        val clean = domainOrHost.trim()
            .removePrefix("sip:")
            .removePrefix("sips:")
            .substringBefore(":")
            .lowercase(Locale.US)
        if (!MizuBalanceEngine.isBillingRestProvider(clean)) return emptyList()
        return when {
            clean.contains("amarip") || clean.contains("banglacall") || clean == "103.170.231.10" -> listOf(
                "https://sip.amarip.net",
                "https://billing.amarip.net"
            )
            clean.contains("webvoice") || clean == "103.129.202.202" -> listOf(
                "https://billing.webvoice.net"
            )
            else -> emptyList()
        }
    }

    fun formatCdrQueryTimeUtc(epochMs: Long): String {
        val utc = Instant.ofEpochMilli(epochMs).atOffset(ZoneOffset.UTC)
        return CDR_QUERY_FORMATTER.format(utc)
    }

    fun buildCdrUrl(
        baseUrl: String,
        dateFromUtc: String,
        dateToUtc: String,
        page: Int = 1,
        perPage: Int = 25
    ): String {
        val cleanBase = baseUrl.trimEnd('/')
        val fromEnc = URLEncoder.encode(dateFromUtc, Charsets.UTF_8.name())
        val toEnc = URLEncoder.encode(dateToUtc, Charsets.UTF_8.name())
        return "$cleanBase/api/cdr?date_from=$fromEnc&date_to=$toEnc&page=$page&per_page=$perPage"
    }

    fun extractJwtToken(jsonBody: String): String? {
        if (jsonBody.isBlank()) return null
        return runCatching {
            val root = JsonParser.parseString(jsonBody).asJsonObject
            extractTokenFromObject(root)
                ?: root.getAsJsonObject("data")?.let(::extractTokenFromObject)
        }.getOrNull()
    }

    private fun extractTokenFromObject(obj: JsonObject): String? {
        val keys = listOf("token", "access_token", "accessToken", "jwt")
        for (key in keys) {
            val elem = obj.get(key) ?: continue
            if (elem.isJsonPrimitive && elem.asJsonPrimitive.isString) {
                val candidate = elem.asString.trim().removePrefix("Bearer ").removePrefix("bearer ").trim()
                if (candidate.length >= 20 && candidate.count { it == '.' } >= 2) {
                    return candidate
                }
            }
        }
        return null
    }

    /**
     * Parses ISO-8601 timestamps from AmarIP/Webvoice CDR responses.
     * Naive timestamps (e.g. "2026-12-20T17:13:22.667000") are treated as UTC,
     * matching the server's HTTP Date header.
     */
    fun parseCdrTimestampMs(raw: String): Long? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return runCatching {
            OffsetDateTime.parse(trimmed).toInstant().toEpochMilli()
        }.recoverCatching {
            Instant.parse(trimmed).toEpochMilli()
        }.recoverCatching {
            LocalDateTime.parse(trimmed.replace(' ', 'T')).toInstant(ZoneOffset.UTC).toEpochMilli()
        }.getOrNull()
    }

    fun parseCdrResponse(jsonBody: String): List<SipCdrRecord> {
        if (jsonBody.isBlank()) return emptyList()
        return runCatching {
            val root = JsonParser.parseString(jsonBody).asJsonObject
            val dataArray = root.getAsJsonArray("data") ?: return emptyList()
            dataArray.mapNotNull { elem ->
                if (!elem.isJsonObject) return@mapNotNull null
                val obj = elem.asJsonObject
                val uuid = obj.optString("call_uuid").ifBlank { obj.optString("id") }
                val startTimeIso = obj.optString("start_time").ifBlank { obj.optString("created_at") }
                val timestampMs = parseCdrTimestampMs(startTimeIso) ?: return@mapNotNull null
                val caller = obj.optString("caller_number")
                val callee = obj.optString("callee_number")
                if (uuid.isBlank() || caller.isBlank()) return@mapNotNull null

                SipCdrRecord(
                    callUuid = uuid,
                    callerNumber = caller,
                    calleeNumber = callee,
                    status = obj.optString("status").lowercase(Locale.US),
                    sipStatusCode = obj.optInt("sip_status_code"),
                    hangupCause = obj.optString("hangup_cause"),
                    startTimeIso = startTimeIso,
                    timestampMs = timestampMs,
                    durationSeconds = obj.optLong("duration") ?: 0L,
                    clientName = obj.optString("client_name"),
                    gatewayName = obj.optString("gateway_name")
                )
            }
        }.getOrDefault(emptyList())
    }

    fun normalizeNumberForMatch(raw: String): String {
        val stripped = raw.trim()
            .removePrefix("sip:")
            .removePrefix("sips:")
            .substringBefore("@")
            .substringBefore(";")
        val digits = stripped.filter { it.isDigit() }
        if (digits.isEmpty()) return stripped.lowercase(Locale.US)
        return when {
            digits.startsWith("00880") && digits.length >= 14 -> digits.removePrefix("0088")
            digits.startsWith("880") && digits.length >= 13 -> digits.removePrefix("88")
            else -> digits
        }
    }

    fun numbersMatch(a: String, b: String): Boolean {
        val na = normalizeNumberForMatch(a)
        val nb = normalizeNumberForMatch(b)
        if (na.isBlank() || nb.isBlank()) return false
        if (na == nb) return true
        if (na.length >= 10 && nb.length >= 10) {
            return na.takeLast(10) == nb.takeLast(10)
        }
        return false
    }

    /**
     * Returns true when [record] represents an incoming unanswered/missed call targeting
     * [accountUsername] (not an outbound call placed by the user and not an answered call).
     */
    fun isMissedIncomingCall(record: SipCdrRecord, accountUsername: String): Boolean {
        if (accountUsername.isBlank()) return false
        val isIncomingToAccount = numbersMatch(record.calleeNumber, accountUsername) &&
            !numbersMatch(record.callerNumber, accountUsername)
        if (!isIncomingToAccount) return false
        if (record.durationSeconds > 0L) return false
        if (record.status in COMPLETED_STATUSES) return false
        return record.status in MISSED_STATUSES || (record.sipStatusCode != null && record.sipStatusCode in MISSED_SIP_CODES)
    }

    /**
     * Filters [records] down to genuine missed incoming calls not already recorded in
     * [existingLogs] or [notifiedUuids], sorted newest-first.
     */
    fun filterUnseenMissedCalls(
        records: List<SipCdrRecord>,
        accountId: String,
        lineLabel: String,
        accountUsername: String,
        existingLogs: List<CallLogEntry>,
        notifiedUuids: Set<String>,
        lookbackSinceMs: Long
    ): List<MissedOfflineCall> {
        return records
            .asSequence()
            .filter { it.timestampMs >= lookbackSinceMs }
            .filter { it.callUuid !in notifiedUuids }
            .filter { isMissedIncomingCall(it, accountUsername) }
            .filter { record ->
                existingLogs.none { log ->
                    log.direction == CallDirection.INCOMING &&
                        numbersMatch(log.remoteUri, record.callerNumber) &&
                        abs(log.timestampMs - record.timestampMs) <= DUPLICATE_WINDOW_MS
                }
            }
            .sortedByDescending { it.timestampMs }
            .map { record ->
                MissedOfflineCall(
                    callUuid = record.callUuid,
                    accountId = accountId,
                    lineLabel = lineLabel,
                    callerNumber = record.callerNumber,
                    timestampMs = record.timestampMs,
                    sipStatusCode = record.sipStatusCode,
                    hangupCause = record.hangupCause
                )
            }
            .toList()
    }

    fun loginForJwt(baseUrl: String, username: String, password: String): CdrLoginResult {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("${baseUrl.trimEnd('/')}/api/login")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Referer", "${baseUrl.trimEnd('/')}/")
                doOutput = true
                connectTimeout = DEFAULT_CONNECT_TIMEOUT_MS
                readTimeout = DEFAULT_READ_TIMEOUT_MS
            }
            val payload = JsonObject().apply {
                addProperty("username", username)
                addProperty("password", password)
            }.toString()
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                CdrLoginResult.Failed("HTTP $code", code)
            } else {
                val token = extractJwtToken(body)
                if (token != null) CdrLoginResult.Success(token)
                else CdrLoginResult.Failed("No token in login response", code)
            }
        } catch (e: Exception) {
            CdrLoginResult.Failed(e.message ?: "Network error")
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    fun fetchCdrPage(
        baseUrl: String,
        jwt: String,
        dateFromUtc: String,
        dateToUtc: String,
        page: Int = 1,
        perPage: Int = 25
    ): CdrFetchResult {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(buildCdrUrl(baseUrl, dateFromUtc, dateToUtc, page, perPage))
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Authorization", "Bearer $jwt")
                setRequestProperty("Referer", "${baseUrl.trimEnd('/')}/")
                connectTimeout = DEFAULT_CONNECT_TIMEOUT_MS
                readTimeout = DEFAULT_READ_TIMEOUT_MS
            }
            val code = conn.responseCode
            when (code) {
                in 200..299 -> {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    CdrFetchResult.Success(parseCdrResponse(body))
                }
                401, 403 -> CdrFetchResult.Unauthorized
                else -> CdrFetchResult.Failed("HTTP $code", code)
            }
        } catch (e: Exception) {
            CdrFetchResult.Failed(e.message ?: "Network error")
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    private fun JsonObject.optString(key: String): String {
        val elem = get(key) ?: return ""
        return if (elem.isJsonPrimitive) elem.asString.trim() else ""
    }

    private fun JsonObject.optInt(key: String): Int? {
        val elem = get(key) ?: return null
        return if (elem.isJsonPrimitive) runCatching { elem.asInt }.getOrNull() else null
    }

    private fun JsonObject.optLong(key: String): Long? {
        val elem = get(key) ?: return null
        return if (elem.isJsonPrimitive) runCatching { elem.asLong }.getOrNull() else null
    }
}
