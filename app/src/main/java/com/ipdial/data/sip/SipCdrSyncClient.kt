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
    val gatewayName: String,
    val direction: String = ""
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
    data class Success(val token: String, val endpoint: String = "/api/login") : CdrLoginResult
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

    private val OFFSET_NO_COLON_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss[.SSSSSS][.SSS]Z", Locale.US)

    private val SPACE_DATETIME_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss[.SSSSSS][.SSS]", Locale.US)

    private const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    private val LOGIN_PATHS = listOf("/api/login", "/api/mobile/login")

    private val MISSED_STATUSES = setOf(
        "no_answer",
        "noanswer",
        "no answer",
        "missed",
        "failed",
        "busy",
        "cancel",
        "cancelled",
        "canceled",
        "unanswered",
        "rejected",
        "congestion",
        "unavailable"
    )

    private val COMPLETED_STATUSES = setOf(
        "completed",
        "answered",
        "connected",
        "success",
        "ok"
    )

    private val MISSED_SIP_CODES = setOf(408, 480, 486, 487, 500, 502, 503, 504, 600, 603)

    private val MISSED_HANGUP_TOKENS = listOf(
        "no_answer",
        "noanswer",
        "cancel",
        "missed",
        "busy",
        "unavail",
        "reject",
        "setup_failure",
        "timeout"
    )

    private const val DUPLICATE_WINDOW_MS = 90_000L
    private const val SAME_CALL_COLLAPSE_WINDOW_MS = 15_000L
    private const val DEFAULT_CONNECT_TIMEOUT_MS = 10_000
    private const val DEFAULT_READ_TIMEOUT_MS = 12_000
    const val DEFAULT_PER_PAGE = 100

    fun resolveCdrBaseUrls(domainOrHost: String): List<String> {
        val clean = domainOrHost.trim()
            .removePrefix("sip:")
            .removePrefix("sips:")
            .substringBefore(";")
            .substringBefore(":")
            .trim()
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

    fun resolveCdrBaseUrlsForAccount(domain: String, proxy: String = ""): List<String> {
        return (resolveCdrBaseUrls(domain) + resolveCdrBaseUrls(proxy)).distinct()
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
        perPage: Int = DEFAULT_PER_PAGE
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
                ?: root.optJsonObject("data")?.let { dataObj ->
                    extractTokenFromObject(dataObj)
                        ?: dataObj.optJsonObject("auth")?.let(::extractTokenFromObject)
                }
                ?: root.optJsonObject("auth")?.let(::extractTokenFromObject)
        }.getOrNull()
    }

    private fun extractTokenFromObject(obj: JsonObject): String? {
        val keys = listOf("token", "access_token", "accessToken", "jwt", "jwt_token", "auth_token")
        for (key in keys) {
            val elem = obj.get(key) ?: continue
            if (elem.isJsonPrimitive && elem.asJsonPrimitive.isString) {
                val candidate = elem.asString.trim().removePrefix("Bearer ").removePrefix("bearer ").trim()
                if (candidate.length >= 20 && candidate.none { it.isWhitespace() }) {
                    return candidate
                }
            }
        }
        return null
    }

    /**
     * Parses ISO-8601 timestamps (with or without offset/space) or unix epoch seconds/millis
     * from AmarIP/Webvoice CDR responses. Naive timestamps are treated as UTC, matching the
     * server's HTTP Date header.
     */
    fun parseCdrTimestampMs(raw: String): Long? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.all { it.isDigit() }) {
            val numeric = trimmed.toLongOrNull() ?: return null
            return if (trimmed.length >= 13) numeric else numeric * 1000L
        }
        return runCatching {
            OffsetDateTime.parse(trimmed).toInstant().toEpochMilli()
        }.recoverCatching {
            Instant.parse(trimmed).toEpochMilli()
        }.recoverCatching {
            OffsetDateTime.parse(trimmed.replace(' ', 'T'), OFFSET_NO_COLON_FORMATTER).toInstant().toEpochMilli()
        }.recoverCatching {
            LocalDateTime.parse(trimmed.replace(' ', 'T')).toInstant(ZoneOffset.UTC).toEpochMilli()
        }.recoverCatching {
            LocalDateTime.parse(trimmed, SPACE_DATETIME_FORMATTER).toInstant(ZoneOffset.UTC).toEpochMilli()
        }.getOrNull()
    }

    fun parseCdrResponse(jsonBody: String): List<SipCdrRecord> {
        if (jsonBody.isBlank()) return emptyList()
        return runCatching {
            val parsed = JsonParser.parseString(jsonBody)
            val dataArray = when {
                parsed.isJsonArray -> parsed.asJsonArray
                parsed.isJsonObject -> {
                    val root = parsed.asJsonObject
                    root.optJsonArray("data")
                        ?: root.optJsonObject("data")?.let { nested ->
                            nested.optJsonArray("records")
                                ?: nested.optJsonArray("items")
                                ?: nested.optJsonArray("cdrs")
                                ?: nested.optJsonArray("results")
                                ?: nested.optJsonArray("data")
                        }
                        ?: root.optJsonArray("records")
                        ?: root.optJsonArray("items")
                        ?: root.optJsonArray("cdrs")
                        ?: root.optJsonArray("results")
                }
                else -> null
            } ?: return emptyList()

            dataArray.mapNotNull { elem ->
                if (!elem.isJsonObject) return@mapNotNull null
                val obj = elem.asJsonObject
                val uuid = obj.optString("call_uuid")
                    .ifBlank { obj.optString("uuid") }
                    .ifBlank { obj.optString("id") }
                val startTimeIso = obj.optString("start_time")
                    .ifBlank { obj.optString("created_at") }
                    .ifBlank { obj.optString("call_time") }
                    .ifBlank { obj.optString("timestamp") }
                val timestampMs = parseCdrTimestampMs(startTimeIso) ?: return@mapNotNull null
                val caller = obj.optString("caller_number")
                    .ifBlank { obj.optString("caller") }
                    .ifBlank { obj.optString("src") }
                    .ifBlank { obj.optString("from_number") }
                    .ifBlank { obj.optString("from") }
                val callee = obj.optString("callee_number")
                    .ifBlank { obj.optString("callee") }
                    .ifBlank { obj.optString("dst") }
                    .ifBlank { obj.optString("to_number") }
                    .ifBlank { obj.optString("to") }
                if (uuid.isBlank() || caller.isBlank()) return@mapNotNull null

                val status = obj.optString("status")
                    .ifBlank { obj.optString("disposition") }
                    .ifBlank { obj.optString("call_status") }
                    .lowercase(Locale.US)
                val duration = obj.optLong("duration")
                    ?: obj.optLong("billsec")
                    ?: obj.optLong("talk_time")
                    ?: 0L
                val sipCode = obj.optInt("sip_status_code") ?: obj.optInt("sip_code")
                val direction = obj.optString("direction").lowercase(Locale.US)

                SipCdrRecord(
                    callUuid = uuid,
                    callerNumber = caller,
                    calleeNumber = callee,
                    status = status,
                    sipStatusCode = sipCode,
                    hangupCause = obj.optString("hangup_cause"),
                    startTimeIso = startTimeIso,
                    timestampMs = timestampMs,
                    durationSeconds = duration,
                    clientName = obj.optString("client_name"),
                    gatewayName = obj.optString("gateway_name"),
                    direction = direction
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
        val callerIsAccount = numbersMatch(record.callerNumber, accountUsername)
        val calleeIsAccount = numbersMatch(record.calleeNumber, accountUsername)
        val explicitlyInbound = record.direction in setOf("inbound", "incoming", "in")
        val explicitlyOutbound = record.direction in setOf("outbound", "outgoing", "out")
        if (callerIsAccount || explicitlyOutbound) return false
        val isIncomingToAccount = calleeIsAccount || explicitlyInbound
        if (!isIncomingToAccount) return false
        if (record.durationSeconds > 0L) return false
        if (record.status in COMPLETED_STATUSES) return false
        val hangupLower = record.hangupCause.lowercase(Locale.US)
        return record.status in MISSED_STATUSES ||
            (record.sipStatusCode != null && record.sipStatusCode in MISSED_SIP_CODES) ||
            MISSED_HANGUP_TOKENS.any { hangupLower.contains(it) }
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
        val filtered = records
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
            .toList()

        // Collapse multiple failover/trunk-retry CDR legs for the same incoming call into one.
        val collapsed = ArrayList<SipCdrRecord>(filtered.size)
        for (record in filtered) {
            val isDuplicateLeg = collapsed.any { kept ->
                numbersMatch(kept.callerNumber, record.callerNumber) &&
                    abs(kept.timestampMs - record.timestampMs) <= SAME_CALL_COLLAPSE_WINDOW_MS
            }
            if (!isDuplicateLeg) {
                collapsed.add(record)
            }
        }

        return collapsed.map { record ->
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
    }

    fun loginForJwt(baseUrl: String, username: String, password: String): CdrLoginResult {
        val cleanBase = baseUrl.trimEnd('/')
        var lastFailure: CdrLoginResult.Failed = CdrLoginResult.Failed("Login failed")
        for (path in LOGIN_PATHS) {
            var conn: HttpURLConnection? = null
            val result = try {
                val url = URL("$cleanBase$path")
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    instanceFollowRedirects = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", BROWSER_USER_AGENT)
                    setRequestProperty("Origin", cleanBase)
                    setRequestProperty("Referer", "$cleanBase/")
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
                    val snippet = body.replace(Regex("\\s+"), " ").trim().take(80)
                    val msg = if (snippet.isNotEmpty()) "$path HTTP $code ($snippet)" else "$path HTTP $code"
                    CdrLoginResult.Failed(msg, code)
                } else {
                    val token = extractJwtToken(body)
                    if (token != null) {
                        CdrLoginResult.Success(token, path)
                    } else {
                        CdrLoginResult.Failed("$path returned no token", code)
                    }
                }
            } catch (e: Exception) {
                CdrLoginResult.Failed("$path: ${e.message ?: "Network error"}")
            } finally {
                try { conn?.disconnect() } catch (_: Exception) {}
            }
            if (result is CdrLoginResult.Success) return result
            lastFailure = result as CdrLoginResult.Failed
        }
        return lastFailure
    }

    fun fetchCdrPage(
        baseUrl: String,
        jwt: String,
        dateFromUtc: String,
        dateToUtc: String,
        page: Int = 1,
        perPage: Int = DEFAULT_PER_PAGE
    ): CdrFetchResult {
        val cleanBase = baseUrl.trimEnd('/')
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(buildCdrUrl(cleanBase, dateFromUtc, dateToUtc, page, perPage))
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", BROWSER_USER_AGENT)
                setRequestProperty("Authorization", "Bearer $jwt")
                setRequestProperty("Origin", cleanBase)
                setRequestProperty("Referer", "$cleanBase/")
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

    private fun JsonObject.optJsonObject(key: String): JsonObject? {
        val elem = get(key) ?: return null
        return if (elem.isJsonObject) elem.asJsonObject else null
    }

    private fun JsonObject.optJsonArray(key: String): com.google.gson.JsonArray? {
        val elem = get(key) ?: return null
        return if (elem.isJsonArray) elem.asJsonArray else null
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
