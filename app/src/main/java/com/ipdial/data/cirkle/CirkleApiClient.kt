package com.ipdial.data.cirkle

import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

object CirkleApiClient {

    const val TIMEOUT_MS = 20_000

    private const val SEND_OTP_ACTION = "7f363f342ca6f7d606aae3f94c1c2b6de01e49cf22"
    private const val VERIFY_OTP_ACTION = "7f4ff382c15c0353202d1aec5bccbba7d851de2595"
    private const val GET_BALANCE_ACTION = "7fc528431644cd94a8263237f6040a1bdcca3423e9"

    private const val PATH_EN = "/en"
    private const val PATH_DASHBOARD = "/en/dashboard"

    private const val ROUTER_STATE_EN =
        """["",{"children":[["locale","en","d"],{"children":["__PAGE__",{},null,null]},null,null]},null,null,true]"""
    private const val ROUTER_STATE_DASHBOARD =
        """["",{"children":[["locale","en","d"],{"children":["dashboard",{"children":["__PAGE__",{},null,null]},null,null]},null,null]},null,null,true]"""

    private data class PendingOtpSession(
        val reference: String,
        val cookies: Map<String, String>
    )

    // Stateful HTTP session between GET /en -> SEND_OTP_ACTION -> VERIFY_OTP_ACTION
    private val pendingOtpSessions = ConcurrentHashMap<String, PendingOtpSession>()

    suspend fun sendOtp(
        rawMsisdn: String,
        baseUrl: String = DEFAULT_CIRKLE_BASE_URL
    ): CirkleApiResult<String> = withContext(Dispatchers.IO) {
        val local = CirkleBalanceParser.normalizeMsisdn(rawMsisdn)
            ?: return@withContext CirkleApiResult.Failure(
                "Enter a valid 11-digit Bangladesh Airtel mobile number (e.g. 016XXXXXXXX)."
            )
        val cleanBase = CirkleBalanceParser.normalizeBaseUrl(baseUrl)
        val sessionCookies = LinkedHashMap<String, String>()

        // Step 0: GET /en to initialize cookies/session just like requests.Session()
        when (val initRes = getPage("$cleanBase$PATH_EN", sessionCookies)) {
            is RawHttpResult.Success -> mergeCookies(sessionCookies, initRes.cookies)
            is RawHttpResult.HttpError -> {
                return@withContext CirkleApiResult.Failure(
                    message = "Failed to open Cirkle login page (HTTP ${initRes.code}).",
                    httpCode = initRes.code
                )
            }
            is RawHttpResult.NetworkError -> {
                return@withContext CirkleApiResult.Failure(initRes.message)
            }
        }

        // Step 1: POST /en with SEND_OTP_ACTION and body [{"msisdn": phone}]
        val payload = JsonArray().apply {
            add(JsonObject().apply { addProperty("msisdn", local) })
        }.toString()

        when (val res = postAction("$cleanBase$PATH_EN", SEND_OTP_ACTION, ROUTER_STATE_EN, payload, sessionCookies)) {
            is RawHttpResult.Success -> {
                mergeCookies(sessionCookies, res.cookies)
                when (val parsed = CirkleBalanceParser.parseActionResponse(res.body, res.code)) {
                    is CirkleActionParseResult.Success -> {
                        val ref = parsed.payload.get("ref")
                            ?.takeIf { it.isJsonPrimitive }
                            ?.asString
                            ?.trim()
                            .orEmpty()
                        if (ref.isBlank()) {
                            return@withContext CirkleApiResult.Failure("Cirkle did not return an OTP reference.")
                        }
                        pendingOtpSessions[local] = PendingOtpSession(
                            reference = ref,
                            cookies = LinkedHashMap(sessionCookies)
                        )
                        val msg = CirkleBalanceParser.extractMessage(parsed.payload)
                            ?: "6-digit OTP sent to ${CirkleBalanceParser.formatMsisdnDisplay(local)}"
                        CirkleApiResult.Success(local, msg)
                    }
                    is CirkleActionParseResult.ActionError -> CirkleApiResult.Failure(parsed.message)
                    is CirkleActionParseResult.Unreadable -> CirkleApiResult.Failure(parsed.message, httpCode = res.code)
                }
            }
            is RawHttpResult.HttpError -> {
                val msg = extractErrorFromActionOrBody(res.body, res.code, "Failed to send OTP (HTTP ${res.code}).")
                CirkleApiResult.Failure(message = msg, httpCode = res.code)
            }
            is RawHttpResult.NetworkError -> CirkleApiResult.Failure(res.message)
        }
    }

    suspend fun verifyOtpAndFetchDashboard(
        rawMsisdn: String,
        otp: String,
        baseUrl: String = DEFAULT_CIRKLE_BASE_URL
    ): CirkleApiResult<CirkleAuthResult> = withContext(Dispatchers.IO) {
        val local = CirkleBalanceParser.normalizeMsisdn(rawMsisdn)
            ?: return@withContext CirkleApiResult.Failure("Enter a valid 11-digit mobile number.")
        val cleanOtp = otp.trim()
        if (!CirkleBalanceParser.isValidSixDigitOtp(cleanOtp)) {
            return@withContext CirkleApiResult.Failure("OTP must contain exactly six digits.")
        }

        val pending = pendingOtpSessions[local]
            ?: return@withContext CirkleApiResult.Failure("Please request a new OTP first.")

        val cleanBase = CirkleBalanceParser.normalizeBaseUrl(baseUrl)
        val sessionCookies = LinkedHashMap(pending.cookies)

        // Step 2: POST /en with VERIFY_OTP_ACTION and body [{"ref": reference, "otp": otp}, null]
        val verifyPayload = JsonArray().apply {
            add(
                JsonObject().apply {
                    addProperty("ref", pending.reference)
                    addProperty("otp", cleanOtp)
                }
            )
            add(JsonNull.INSTANCE)
        }.toString()

        val verifyMsg: String
        when (val verifyRes = postAction("$cleanBase$PATH_EN", VERIFY_OTP_ACTION, ROUTER_STATE_EN, verifyPayload, sessionCookies)) {
            is RawHttpResult.Success -> {
                mergeCookies(sessionCookies, verifyRes.cookies)
                when (val parsed = CirkleBalanceParser.parseActionResponse(verifyRes.body, verifyRes.code)) {
                    is CirkleActionParseResult.Success -> {
                        pendingOtpSessions.remove(local)
                        verifyMsg = CirkleBalanceParser.extractMessage(parsed.payload) ?: "Cirkle verified"
                    }
                    is CirkleActionParseResult.ActionError -> {
                        // Keep pending reference & updated cookies so user can retry OTP
                        pendingOtpSessions[local] = pending.copy(cookies = LinkedHashMap(sessionCookies))
                        return@withContext CirkleApiResult.Failure(parsed.message)
                    }
                    is CirkleActionParseResult.Unreadable -> {
                        return@withContext CirkleApiResult.Failure(parsed.message, httpCode = verifyRes.code)
                    }
                }
            }
            is RawHttpResult.HttpError -> {
                val msg = extractErrorFromActionOrBody(verifyRes.body, verifyRes.code, "OTP verification failed (HTTP ${verifyRes.code}).")
                return@withContext CirkleApiResult.Failure(
                    message = msg,
                    isUnauthorized = verifyRes.code == 401 || verifyRes.code == 403,
                    httpCode = verifyRes.code
                )
            }
            is RawHttpResult.NetworkError -> {
                return@withContext CirkleApiResult.Failure(verifyRes.message)
            }
        }

        // Step 3: POST /en/dashboard with GET_BALANCE_ACTION and body []
        var summary: CirkleBalanceSummary? = null
        when (val dash = fetchDashboardWithCookies(cleanBase, "", sessionCookies)) {
            is CirkleApiResult.Success -> summary = dash.data
            is CirkleApiResult.Failure -> {
                // Keep verified session cookies even if initial balance call hits a transient snag
            }
        }

        val cookieHeader = formatCookieHeader(sessionCookies)
        CirkleApiResult.Success(
            data = CirkleAuthResult(
                normalizedMsisdn = local,
                accessToken = "",
                sessionCookie = cookieHeader,
                summary = summary,
                message = verifyMsg
            ),
            message = verifyMsg,
            updatedSessionCookie = cookieHeader
        )
    }

    suspend fun fetchDashboard(line: CirkleLineAccount): CirkleApiResult<CirkleBalanceSummary> =
        withContext(Dispatchers.IO) {
            val cleanBase = CirkleBalanceParser.normalizeBaseUrl(line.baseUrl)
            val cleanToken = line.accessToken.trim()
                .removePrefix("Bearer ")
                .removePrefix("bearer ")
                .trim()
            val cleanCookie = line.sessionCookie.trim()

            if (cleanCookie.isBlank() && cleanToken.isBlank()) {
                return@withContext CirkleApiResult.Failure(
                    message = "One-time OTP verification required to reload live Cirkle balance.",
                    isUnauthorized = true
                )
            }

            val cookies = parseCookieHeader(cleanCookie)
            fetchDashboardWithCookies(cleanBase, cleanToken, cookies)
        }

    private fun fetchDashboardWithCookies(
        baseUrl: String,
        accessToken: String,
        sessionCookies: MutableMap<String, String>
    ): CirkleApiResult<CirkleBalanceSummary> {
        return when (
            val res = postAction(
                urlString = "$baseUrl$PATH_DASHBOARD",
                actionId = GET_BALANCE_ACTION,
                routerState = ROUTER_STATE_DASHBOARD,
                body = "[]",
                cookiesToSend = sessionCookies,
                accessToken = accessToken
            )
        ) {
            is RawHttpResult.Success -> {
                mergeCookies(sessionCookies, res.cookies)
                val updatedCookieHeader = formatCookieHeader(sessionCookies)
                when (val parsed = CirkleBalanceParser.parseActionResponse(res.body, res.code)) {
                    is CirkleActionParseResult.Success -> {
                        val obj = parsed.payload
                        val dataObj = obj.get("data")?.takeIf { it.isJsonObject }?.asJsonObject
                            ?: return CirkleApiResult.Failure(
                                message = "Cirkle returned no balance data.",
                                isUnauthorized = true,
                                httpCode = res.code
                            )
                        val summary = CirkleBalanceParser.parseDashboardDataObject(
                            data = dataObj,
                            rawJson = obj.toString()
                        ) ?: return CirkleApiResult.Failure(
                            message = "Cirkle returned no balance data.",
                            httpCode = res.code
                        )
                        CirkleApiResult.Success(
                            data = summary,
                            updatedSessionCookie = updatedCookieHeader
                        )
                    }
                    is CirkleActionParseResult.ActionError -> {
                        CirkleApiResult.Failure(
                            message = parsed.message,
                            isUnauthorized = looksLikeAuthError(parsed.message),
                            httpCode = res.code
                        )
                    }
                    is CirkleActionParseResult.Unreadable -> {
                        CirkleApiResult.Failure(
                            message = parsed.message,
                            isUnauthorized = false,
                            httpCode = res.code
                        )
                    }
                }
            }
            is RawHttpResult.HttpError -> {
                val unauth = res.code == 401 || res.code == 403
                val defaultMsg = if (unauth) {
                    "Session expired. Re-verify with OTP."
                } else {
                    "Unable to reload balance (HTTP ${res.code})."
                }
                val msg = extractErrorFromActionOrBody(res.body, res.code, defaultMsg)
                CirkleApiResult.Failure(
                    message = msg,
                    isUnauthorized = unauth || looksLikeAuthError(msg),
                    httpCode = res.code
                )
            }
            is RawHttpResult.NetworkError -> CirkleApiResult.Failure(res.message)
        }
    }

    private fun extractErrorFromActionOrBody(body: String, code: Int, fallback: String): String {
        return when (val parsed = CirkleBalanceParser.parseActionResponse(body, code)) {
            is CirkleActionParseResult.ActionError -> parsed.message
            is CirkleActionParseResult.Success -> CirkleBalanceParser.extractMessage(parsed.payload) ?: fallback
            is CirkleActionParseResult.Unreadable -> CirkleBalanceParser.extractMessage(body) ?: fallback
        }
    }

    private fun looksLikeAuthError(msg: String): Boolean {
        val lower = msg.lowercase()
        return lower.contains("unauth") ||
            lower.contains("session") ||
            lower.contains("expired") ||
            lower.contains("login") ||
            lower.contains("sign in") ||
            lower.contains("token") ||
            lower.contains("401") ||
            lower.contains("403")
    }

    private sealed interface RawHttpResult {
        data class Success(val code: Int, val body: String, val cookies: List<Pair<String, String?>>) : RawHttpResult
        data class HttpError(val code: Int, val body: String, val cookies: List<Pair<String, String?>>) : RawHttpResult
        data class NetworkError(val message: String) : RawHttpResult
    }

    private fun getPage(
        urlString: String,
        cookiesToSend: Map<String, String>
    ): RawHttpResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                setRequestProperty("Accept-Language", "en-US,en;q=0.6")
                if (cookiesToSend.isNotEmpty()) {
                    setRequestProperty("Cookie", formatCookieHeader(cookiesToSend))
                }
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
            }
            val code = conn.responseCode
            val cookies = extractCookies(conn)
            val body = readBody(conn, code)
            if (code in 200..299) {
                RawHttpResult.Success(code, body, cookies)
            } else {
                RawHttpResult.HttpError(code, body, cookies)
            }
        } catch (_: SocketTimeoutException) {
            RawHttpResult.NetworkError("Cirkle request timed out after 20 seconds.")
        } catch (e: Exception) {
            RawHttpResult.NetworkError(e.message ?: "Network error connecting to Cirkle.")
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    private fun postAction(
        urlString: String,
        actionId: String,
        routerState: String,
        body: String,
        cookiesToSend: Map<String, String>,
        accessToken: String = ""
    ): RawHttpResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Accept", "text/x-component")
                setRequestProperty("Accept-Language", "en-US,en;q=0.6")
                setRequestProperty("Content-Type", "text/plain;charset=UTF-8")
                setRequestProperty("Next-Action", actionId)
                setRequestProperty("Next-Router-State-Tree", percentEncode(routerState))
                setRequestProperty("Referer", urlString)
                if (accessToken.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer $accessToken")
                }
                if (cookiesToSend.isNotEmpty()) {
                    setRequestProperty("Cookie", formatCookieHeader(cookiesToSend))
                }
                doOutput = true
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
            }
            conn.outputStream.use { os ->
                os.write(body.toByteArray(Charsets.UTF_8))
            }
            val code = conn.responseCode
            val responseCookies = extractCookies(conn)
            val responseBody = readBody(conn, code)
            if (code in 200..299) {
                RawHttpResult.Success(code, responseBody, responseCookies)
            } else {
                RawHttpResult.HttpError(code, responseBody, responseCookies)
            }
        } catch (_: SocketTimeoutException) {
            RawHttpResult.NetworkError("Cirkle request timed out after 20 seconds.")
        } catch (e: Exception) {
            RawHttpResult.NetworkError(e.message ?: "Network error connecting to Cirkle.")
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    private fun percentEncode(value: String): String =
        URLEncoder.encode(value, "UTF-8")
            .replace("+", "%20")
            .replace("%7E", "~")

    private fun extractCookies(conn: HttpURLConnection): List<Pair<String, String?>> {
        val list = ArrayList<Pair<String, String?>>()
        val headerFields = conn.headerFields ?: return list
        for ((name, values) in headerFields) {
            if (name != null && name.equals("Set-Cookie", ignoreCase = true)) {
                for (rawCookie in values) {
                    val parts = rawCookie.split(";")
                    val pair = parts.firstOrNull()?.trim().orEmpty()
                    val eqIdx = pair.indexOf('=')
                    if (eqIdx > 0) {
                        val k = pair.substring(0, eqIdx).trim()
                        val v = pair.substring(eqIdx + 1).trim()
                        val isExpired = parts.drop(1).any { attr ->
                            val lower = attr.trim().lowercase()
                            lower == "max-age=0" || lower.startsWith("max-age=-")
                        }
                        if (k.isNotEmpty()) {
                            if (isExpired || v.isEmpty()) {
                                list.add(k to null)
                            } else {
                                list.add(k to v)
                            }
                        }
                    }
                }
            }
        }
        return list
    }

    private fun mergeCookies(target: MutableMap<String, String>, updates: List<Pair<String, String?>>) {
        for ((k, v) in updates) {
            if (v == null) {
                target.remove(k)
            } else {
                target[k] = v
            }
        }
    }

    private fun parseCookieHeader(cookieHeader: String): LinkedHashMap<String, String> {
        val map = LinkedHashMap<String, String>()
        if (cookieHeader.isBlank()) return map
        for (part in cookieHeader.split(";")) {
            val trimmed = part.trim()
            val eqIdx = trimmed.indexOf('=')
            if (eqIdx > 0) {
                val k = trimmed.substring(0, eqIdx).trim()
                val v = trimmed.substring(eqIdx + 1).trim()
                if (k.isNotEmpty() && v.isNotEmpty()) {
                    map[k] = v
                }
            }
        }
        return map
    }

    private fun formatCookieHeader(cookies: Map<String, String>): String =
        cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }

    private fun readBody(conn: HttpURLConnection, code: Int): String {
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        return stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
    }
}
