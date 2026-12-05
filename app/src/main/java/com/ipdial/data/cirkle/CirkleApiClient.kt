package com.ipdial.data.cirkle

import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

object CirkleApiClient {

    const val TIMEOUT_MS = 30_000

    private val OTP_REQUEST_PATHS = listOf(
        "/api/auth/send-otp",
        "/api/send-otp",
        "/api/v1/auth/send-otp",
        "/api/v1/send-otp",
        "/api/otp/send"
    )

    private val OTP_VERIFY_PATHS = listOf(
        "/api/auth/verify-otp",
        "/api/verify-otp",
        "/api/v1/auth/verify-otp",
        "/api/v1/verify-otp",
        "/api/otp/verify",
        "/api/auth/login"
    )

    private val DASHBOARD_PATHS = listOf(
        "/api/dashboard",
        "/api/balance",
        "/api/v1/dashboard",
        "/api/v1/balance",
        "/api/user/balance",
        "/api/account/balance"
    )

    // Stateful cookie store mirroring an HTTP session between Send OTP -> Verify OTP
    private val pendingOtpCookies = ConcurrentHashMap<String, Map<String, String>>()

    suspend fun sendOtp(
        rawMsisdn: String,
        baseUrl: String = DEFAULT_CIRKLE_BASE_URL
    ): CirkleApiResult<String> = withContext(Dispatchers.IO) {
        val local = CirkleBalanceParser.normalizeMsisdn(rawMsisdn)
            ?: return@withContext CirkleApiResult.Failure("Enter a valid 11-digit mobile number (e.g. 016XXXXXXXX).")
        val cleanBase = CirkleBalanceParser.normalizeBaseUrl(baseUrl)
        val intl = CirkleBalanceParser.toInternationalMsisdn(local)

        val payload = JsonObject().apply {
            addProperty("phone", local)
            addProperty("msisdn", local)
            addProperty("mobile", local)
            addProperty("intlPhone", intl)
        }

        val sessionCookies = LinkedHashMap<String, String>()
        var lastFailure: CirkleApiResult.Failure? = null

        for (path in OTP_REQUEST_PATHS) {
            val res = postJson("$cleanBase$path", payload, sessionCookies)
            when (res) {
                is RawHttpResult.Success -> {
                    sessionCookies.putAll(res.cookies)
                    if (sessionCookies.isNotEmpty()) {
                        pendingOtpCookies[local] = LinkedHashMap(sessionCookies)
                    }
                    val msg = CirkleBalanceParser.extractMessage(res.body)
                        ?: "6-digit OTP sent to ${CirkleBalanceParser.formatMsisdnDisplay(local)}"
                    return@withContext CirkleApiResult.Success(local, msg)
                }
                is RawHttpResult.HttpError -> {
                    sessionCookies.putAll(res.cookies)
                    val msg = CirkleBalanceParser.extractMessage(res.body)
                    lastFailure = CirkleApiResult.Failure(
                        message = msg ?: "Failed to send OTP (HTTP ${res.code}).",
                        httpCode = res.code
                    )
                    if (res.code !in setOf(404, 405)) {
                        return@withContext lastFailure
                    }
                }
                is RawHttpResult.NetworkError -> {
                    return@withContext CirkleApiResult.Failure(res.message)
                }
            }
        }

        lastFailure ?: CirkleApiResult.Failure("Unable to reach Cirkle OTP endpoint.")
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
            return@withContext CirkleApiResult.Failure("Invalid OTP format. Must be 6 digits.")
        }

        val cleanBase = CirkleBalanceParser.normalizeBaseUrl(baseUrl)
        val sessionCookies = LinkedHashMap<String, String>()
        pendingOtpCookies[local]?.let { sessionCookies.putAll(it) }

        val payload = JsonObject().apply {
            addProperty("phone", local)
            addProperty("msisdn", local)
            addProperty("mobile", local)
            addProperty("otp", cleanOtp)
            addProperty("code", cleanOtp)
        }

        var lastFailure: CirkleApiResult.Failure? = null

        for (path in OTP_VERIFY_PATHS) {
            val res = postJson("$cleanBase$path", payload, sessionCookies)
            when (res) {
                is RawHttpResult.Success -> {
                    sessionCookies.putAll(res.cookies)
                    pendingOtpCookies.remove(local)
                    val accessToken = CirkleBalanceParser.extractToken(res.body)
                    val cookieHeader = formatCookieHeader(sessionCookies)

                    // Verify response itself may already embed dashboard balance JSON
                    var summary = CirkleBalanceParser.parseDashboard(res.body)
                    if (summary == null && (accessToken.isNotBlank() || cookieHeader.isNotBlank())) {
                        when (val dash = fetchDashboardInternal(cleanBase, accessToken, cookieHeader)) {
                            is CirkleApiResult.Success -> summary = dash.data
                            is CirkleApiResult.Failure -> {
                                // Still preserve verified session even if initial dashboard call fails
                            }
                        }
                    }

                    val msg = CirkleBalanceParser.extractMessage(res.body) ?: "Cirkle verified"
                    return@withContext CirkleApiResult.Success(
                        data = CirkleAuthResult(
                            normalizedMsisdn = local,
                            accessToken = accessToken,
                            sessionCookie = cookieHeader,
                            summary = summary,
                            message = msg
                        ),
                        message = msg
                    )
                }
                is RawHttpResult.HttpError -> {
                    val msg = CirkleBalanceParser.extractMessage(res.body)
                    lastFailure = CirkleApiResult.Failure(
                        message = msg ?: "OTP verification failed (HTTP ${res.code}).",
                        isUnauthorized = res.code == 401 || res.code == 403,
                        httpCode = res.code
                    )
                    if (res.code !in setOf(404, 405)) {
                        return@withContext lastFailure
                    }
                }
                is RawHttpResult.NetworkError -> {
                    return@withContext CirkleApiResult.Failure(res.message)
                }
            }
        }

        lastFailure ?: CirkleApiResult.Failure("Unable to verify OTP with Cirkle right now.")
    }

    suspend fun fetchDashboard(line: CirkleLineAccount): CirkleApiResult<CirkleBalanceSummary> =
        withContext(Dispatchers.IO) {
            val cleanBase = CirkleBalanceParser.normalizeBaseUrl(line.baseUrl)
            fetchDashboardInternal(
                baseUrl = cleanBase,
                accessToken = line.accessToken,
                sessionCookie = line.sessionCookie
            )
        }

    private fun fetchDashboardInternal(
        baseUrl: String,
        accessToken: String,
        sessionCookie: String
    ): CirkleApiResult<CirkleBalanceSummary> {
        val cleanToken = accessToken.trim()
            .removePrefix("Bearer ")
            .removePrefix("bearer ")
            .trim()
        val cleanCookie = sessionCookie.trim()

        if (cleanToken.isBlank() && cleanCookie.isBlank()) {
            return CirkleApiResult.Failure(
                message = "One-time OTP verification required to reload live Cirkle balance.",
                isUnauthorized = true
            )
        }

        var lastFailure: CirkleApiResult.Failure? = null
        for (path in DASHBOARD_PATHS) {
            when (val res = getJson("$baseUrl$path", cleanToken, cleanCookie)) {
                is RawHttpResult.Success -> {
                    val summary = CirkleBalanceParser.parseDashboard(res.body)
                    if (summary != null) {
                        return CirkleApiResult.Success(summary)
                    }
                    lastFailure = CirkleApiResult.Failure(
                        message = CirkleBalanceParser.extractMessage(res.body)
                            ?: "No Cirkle balance fields in response.",
                        httpCode = res.code
                    )
                }
                is RawHttpResult.HttpError -> {
                    val msg = CirkleBalanceParser.extractMessage(res.body)
                    val unauth = res.code == 401 || res.code == 403
                    lastFailure = CirkleApiResult.Failure(
                        message = msg ?: if (unauth) "Session expired. Re-verify with OTP." else "Unable to reload balance (HTTP ${res.code}).",
                        isUnauthorized = unauth,
                        httpCode = res.code
                    )
                    if (res.code !in setOf(404, 405)) {
                        return lastFailure
                    }
                }
                is RawHttpResult.NetworkError -> {
                    return CirkleApiResult.Failure(res.message)
                }
            }
        }

        return lastFailure ?: CirkleApiResult.Failure("Unable to fetch Cirkle dashboard.")
    }

    private sealed interface RawHttpResult {
        data class Success(val code: Int, val body: String, val cookies: Map<String, String>) : RawHttpResult
        data class HttpError(val code: Int, val body: String, val cookies: Map<String, String>) : RawHttpResult
        data class NetworkError(val message: String) : RawHttpResult
    }

    private fun getJson(urlString: String, accessToken: String, cookieHeader: String): RawHttpResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Accept", "application/json")
                setRequestProperty("platform", "android")
                if (accessToken.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer $accessToken")
                }
                if (cookieHeader.isNotBlank()) {
                    setRequestProperty("Cookie", cookieHeader)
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
            RawHttpResult.NetworkError("Cirkle request timed out after 30 seconds.")
        } catch (e: Exception) {
            RawHttpResult.NetworkError(e.message ?: "Network error connecting to Cirkle.")
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    private fun postJson(
        urlString: String,
        payload: JsonObject,
        cookiesToSend: Map<String, String>
    ): RawHttpResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("platform", "android")
                if (cookiesToSend.isNotEmpty()) {
                    setRequestProperty("Cookie", formatCookieHeader(cookiesToSend))
                }
                doOutput = true
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
            }
            conn.outputStream.use { os ->
                os.write(payload.toString().toByteArray(Charsets.UTF_8))
            }
            val code = conn.responseCode
            val responseCookies = extractCookies(conn)
            val body = readBody(conn, code)
            if (code in 200..299) {
                RawHttpResult.Success(code, body, responseCookies)
            } else {
                RawHttpResult.HttpError(code, body, responseCookies)
            }
        } catch (_: SocketTimeoutException) {
            RawHttpResult.NetworkError("Cirkle request timed out after 30 seconds.")
        } catch (e: Exception) {
            RawHttpResult.NetworkError(e.message ?: "Network error connecting to Cirkle.")
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    private fun extractCookies(conn: HttpURLConnection): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        val headerFields = conn.headerFields ?: return map
        for ((name, values) in headerFields) {
            if (name != null && name.equals("Set-Cookie", ignoreCase = true)) {
                for (rawCookie in values) {
                    val pair = rawCookie.substringBefore(";").trim()
                    val eqIdx = pair.indexOf('=')
                    if (eqIdx > 0) {
                        val k = pair.substring(0, eqIdx).trim()
                        val v = pair.substring(eqIdx + 1).trim()
                        if (k.isNotEmpty()) map[k] = v
                    }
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
