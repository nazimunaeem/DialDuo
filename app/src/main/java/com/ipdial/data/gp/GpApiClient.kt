package com.ipdial.data.gp

import com.google.gson.JsonObject
import com.ipdial.data.session.OperatorCookieHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

internal data class GpHttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
    val followRedirects: Boolean = true
)

internal sealed interface GpHttpResponse {
    data class Response(
        val code: Int,
        val finalUrl: String,
        val body: String,
        val setCookies: List<String> = emptyList()
    ) : GpHttpResponse

    data class NetworkError(
        val message: String,
        val isTimeout: Boolean = false
    ) : GpHttpResponse
}

internal interface GpHttpTransport {
    fun execute(
        request: GpHttpRequest,
        sessionCookies: MutableMap<String, String>
    ): GpHttpResponse
}

object GpApiClient {

    const val TIMEOUT_MS = 12_000
    private const val CONNECT_TIMEOUT_MS = 8_000L
    private const val READ_TIMEOUT_MS = 12_000L
    private const val WRITE_TIMEOUT_MS = 8_000L
    private const val MAX_REDIRECTS = 8
    private const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/131.0.0.0 Safari/537.36"

    private data class PendingOtpSession(
        val cookies: Map<String, String>,
        val xsrfToken: String
    )

    private val pendingOtpSessions = ConcurrentHashMap<String, PendingOtpSession>()

    @Volatile
    internal var transport: GpHttpTransport = HttpURLConnectionGpTransport

    internal fun resetTransportForTests() {
        transport = HttpURLConnectionGpTransport
        pendingOtpSessions.clear()
    }

    internal fun isTrustedGpUrl(rawUrl: String): Boolean {
        val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return false
        if (scheme != "https") return false
        val host = uri.host?.lowercase(Locale.US)?.trimEnd('.') ?: return false
        return host == "grameenphone.com" || host.endsWith(".grameenphone.com")
    }

    suspend fun sendOtp(rawMsisdn: String): GpApiResult<String> = withContext(Dispatchers.IO) {
        val local = GpDashboardParser.normalizeMsisdn(rawMsisdn)
            ?: return@withContext GpApiResult.Failure(
                "Enter a valid 11-digit Bangladesh mobile number (e.g. 01XXXXXXXXX)."
            )

        val sessionCookies = LinkedHashMap<String, String>()

        // Step 0: Initialize the site's load-balancer/session cookies before API calls.
        when (
            val bootstrap = executeChecked(
                method = "GET",
                url = DEFAULT_GP_BOOTSTRAP_URL,
                sessionCookies = sessionCookies
            )
        ) {
            is GpHttpResponse.NetworkError -> return@withContext GpApiResult.Failure(bootstrap.message)
            is GpHttpResponse.Response -> {
                if (bootstrap.code >= 400) {
                    return@withContext GpApiResult.Failure(
                        message = "Failed to initialize Grameenphone login session (HTTP ${bootstrap.code}).",
                        httpCode = bootstrap.code
                    )
                }
            }
        }

        // Step 1a: Request OTP
        val otpPayload = JsonObject().apply {
            addProperty("msisdn", local)
        }.toString()

        val otpResponse = when (
            val res = executeChecked(
                method = "POST",
                url = "$DEFAULT_GP_OTP_API/otp",
                sessionCookies = sessionCookies,
                headers = mapOf(
                    "Origin" to DEFAULT_GP_ORIGIN,
                    "Referer" to DEFAULT_GP_BOOTSTRAP_URL,
                    "Content-Type" to "application/json"
                ),
                body = otpPayload
            )
        ) {
            is GpHttpResponse.NetworkError -> return@withContext GpApiResult.Failure(res.message)
            is GpHttpResponse.Response -> res
        }

        val otpJson = when (val parsed = GpDashboardParser.parseJsonResponse(otpResponse.body, otpResponse.code)) {
            is GpJsonParseResult.Failure -> {
                return@withContext GpApiResult.Failure(
                    message = parsed.message,
                    httpCode = parsed.httpCode
                )
            }
            is GpJsonParseResult.Success -> parsed.payload
        }

        if (!GpDashboardParser.isTruthyStatus(otpJson)) {
            val detail = GpDashboardParser.apiErrorDetail(otpJson)
            return@withContext GpApiResult.Failure(
                message = detail.ifBlank { "OTP request was rejected." },
                httpCode = otpResponse.code
            )
        }

        // Step 1b: Fetch otp-permission and capture XSRF-TOKEN cookie
        when (
            val permissionRes = executeChecked(
                method = "GET",
                url = "$DEFAULT_GP_OTP_API/otp-permission",
                sessionCookies = sessionCookies
            )
        ) {
            is GpHttpResponse.NetworkError -> return@withContext GpApiResult.Failure(permissionRes.message)
            is GpHttpResponse.Response -> {
                if (permissionRes.code >= 400) {
                    return@withContext GpApiResult.Failure(
                        message = "Grameenphone OTP permission check failed (HTTP ${permissionRes.code}).",
                        httpCode = permissionRes.code
                    )
                }
            }
        }

        val rawXsrf = sessionCookies["XSRF-TOKEN"].orEmpty()
        val decodedXsrf = if (rawXsrf.isNotBlank()) {
            val decoded = runCatching { URLDecoder.decode(rawXsrf, "UTF-8") }.getOrDefault(rawXsrf)
            GpDashboardParser.sanitizeHeaderValue(decoded)
        } else {
            ""
        }

        pendingOtpSessions[local] = PendingOtpSession(
            cookies = LinkedHashMap(sessionCookies),
            xsrfToken = decodedXsrf
        )

        val okMsg = GpDashboardParser.apiErrorDetail(otpJson)
            .ifBlank { "OTP sent to ${GpDashboardParser.formatMsisdnDisplay(local)}" }
        GpApiResult.Success(local, message = okMsg)
    }

    suspend fun verifyOtpAndFetchDashboard(
        rawMsisdn: String,
        otp: String
    ): GpApiResult<GpAuthResult> = withContext(Dispatchers.IO) {
        val local = GpDashboardParser.normalizeMsisdn(rawMsisdn)
            ?: return@withContext GpApiResult.Failure("Enter a valid 11-digit Bangladesh mobile number.")
        val cleanOtp = otp.trim()
        if (!GpDashboardParser.isValidOtp(cleanOtp)) {
            return@withContext GpApiResult.Failure("OTP must be numeric and 1 to 8 digits.")
        }

        val pending = pendingOtpSessions[local]
            ?: return@withContext GpApiResult.Failure("Please request a new OTP first.")

        val sessionCookies = LinkedHashMap(pending.cookies)
        val verifyHeaders = LinkedHashMap<String, String>().apply {
            put("Origin", DEFAULT_GP_ORIGIN)
            put("Referer", DEFAULT_GP_BOOTSTRAP_URL)
            put("Content-Type", "application/json")
            if (pending.xsrfToken.isNotBlank()) {
                put("X-XSRF-TOKEN", pending.xsrfToken)
            }
        }
        val verifyPayload = JsonObject().apply {
            addProperty("msisdn", local)
            addProperty("otp_value", cleanOtp)
            addProperty("keepAlive", true)
            addProperty("referrer", DEFAULT_GP_REFERRER)
        }.toString()

        val verifyResponse = when (
            val res = executeChecked(
                method = "POST",
                url = "$DEFAULT_GP_OTP_API/verify_otp",
                sessionCookies = sessionCookies,
                headers = verifyHeaders,
                body = verifyPayload
            )
        ) {
            is GpHttpResponse.NetworkError -> return@withContext GpApiResult.Failure(res.message)
            is GpHttpResponse.Response -> res
        }

        val verifyCookieExpiryMs = OperatorCookieHelper
            .applySetCookieHeaders(verifyResponse.setCookies, sessionCookies)
            .earliestExpiryMs

        val verifyJson = when (val parsed = GpDashboardParser.parseJsonResponse(verifyResponse.body, verifyResponse.code)) {
            is GpJsonParseResult.Failure -> {
                return@withContext GpApiResult.Failure(
                    message = parsed.message,
                    isUnauthorized = verifyResponse.code == 401 || verifyResponse.code == 403,
                    httpCode = parsed.httpCode,
                    updatedSessionCookie = formatCookieHeader(sessionCookies),
                    sessionExpiresAtMs = verifyCookieExpiryMs
                )
            }
            is GpJsonParseResult.Success -> parsed.payload
        }

        if (!GpDashboardParser.isTruthyStatus(verifyJson)) {
            val updatedXsrf = sessionCookies["XSRF-TOKEN"]
                ?.let { raw -> runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw) }
                ?.let(GpDashboardParser::sanitizeHeaderValue)
                ?.takeIf { it.isNotBlank() }
                ?: pending.xsrfToken
            pendingOtpSessions[local] = PendingOtpSession(
                cookies = LinkedHashMap(sessionCookies),
                xsrfToken = updatedXsrf
            )
            val detail = GpDashboardParser.apiErrorDetail(verifyJson)
            return@withContext GpApiResult.Failure(
                message = if (detail.isNotBlank()) "OTP verification failed: $detail" else "OTP verification failed.",
                isUnauthorized = false,
                httpCode = verifyResponse.code
            )
        }

        val token = GpDashboardParser.extractAccessToken(verifyJson)
        if (token.isNullOrBlank()) {
            val fields = GpDashboardParser.describeResponseShape(verifyJson, "verify_otp")
                .joinToString("; ")
                .ifBlank { "(none)" }
            return@withContext GpApiResult.Failure(
                message = "OTP verification succeeded, but no bearer token was returned. Fields: $fields",
                httpCode = verifyResponse.code
            )
        }
        val refreshToken = GpDashboardParser.extractRefreshToken(verifyJson).orEmpty()
        val expiresInSec = GpDashboardParser.extractExpiresInSeconds(verifyJson)
        val expiresInMs = if (expiresInSec > 0L) System.currentTimeMillis() + expiresInSec * 1_000L else 0L
        val jwtExpMs = OperatorCookieHelper.decodeJwtExpiryMs(token)

        pendingOtpSessions.remove(local)

        val dashExpiryHolder = LongArray(1)
        when (
            val dashResult = fetchAccountAndDashboard(
                token = token,
                sessionCookies = sessionCookies,
                allowTimeoutRetry = true,
                outCookieExpiryMs = dashExpiryHolder
            )
        ) {
            is GpApiResult.Failure -> dashResult
            is GpApiResult.Success -> {
                val combinedExpiry = OperatorCookieHelper.combineEarliestExpiry(
                    verifyCookieExpiryMs,
                    expiresInMs,
                    jwtExpMs,
                    dashExpiryHolder[0]
                )
                GpApiResult.Success(
                    data = GpAuthResult(
                        normalizedMsisdn = local,
                        accessToken = token,
                        refreshToken = refreshToken,
                        sessionCookie = formatCookieHeader(sessionCookies),
                        sessionExpiresAtMs = combinedExpiry,
                        summary = dashResult.data,
                        message = "Grameenphone verified and balance synced"
                    ),
                    message = "Grameenphone verified and balance synced"
                )
            }
        }
    }

    suspend fun refreshLine(
        line: GpLineAccount,
        allowTimeoutRetry: Boolean = true,
        skipAccountLookupIfCached: Boolean = false
    ): GpApiResult<GpAuthResult> = withContext(Dispatchers.IO) {
        val local = GpDashboardParser.normalizeMsisdn(line.msisdn) ?: line.msisdn.trim()
        val token = GpDashboardParser.sanitizeToken(line.accessToken)
        if (token.isBlank()) {
            return@withContext GpApiResult.Failure(
                message = "Session expired. Please verify OTP with Grameenphone again.",
                isUnauthorized = true
            )
        }

        val sessionCookies = parseCookieHeader(line.sessionCookie)
        val canSkipAccount = skipAccountLookupIfCached && (
            line.cachedAccountTitle.isNotBlank() ||
                line.cachedConnectionType.isNotBlank() ||
                line.lastFetchedAtMs > 0L ||
                line.lastSummaryJson.isNotBlank()
            )
        val dashExpiryHolder = LongArray(1)
        when (
            val dashResult = fetchAccountAndDashboard(
                token = token,
                sessionCookies = sessionCookies,
                cachedAccountTitle = if (canSkipAccount) line.cachedAccountTitle else "",
                cachedConnectionType = if (canSkipAccount) line.cachedConnectionType else "",
                skipAccountLookup = canSkipAccount,
                allowTimeoutRetry = allowTimeoutRetry,
                outCookieExpiryMs = dashExpiryHolder
            )
        ) {
            is GpApiResult.Failure -> dashResult
            is GpApiResult.Success -> {
                val jwtExpMs = OperatorCookieHelper.decodeJwtExpiryMs(token)
                val combinedExpiry = OperatorCookieHelper.combineEarliestExpiry(
                    jwtExpMs,
                    dashExpiryHolder[0],
                    line.sessionExpiresAtMs
                )
                GpApiResult.Success(
                    data = GpAuthResult(
                        normalizedMsisdn = local,
                        accessToken = token,
                        refreshToken = line.refreshToken,
                        sessionCookie = formatCookieHeader(sessionCookies),
                        sessionExpiresAtMs = combinedExpiry,
                        summary = dashResult.data
                    )
                )
            }
        }
    }

    private suspend fun fetchAccountAndDashboard(
        token: String,
        sessionCookies: MutableMap<String, String>,
        cachedAccountTitle: String = "",
        cachedConnectionType: String = "",
        skipAccountLookup: Boolean = false,
        allowTimeoutRetry: Boolean = true,
        outCookieExpiryMs: LongArray = LongArray(1)
    ): GpApiResult<GpBalanceSummary> = coroutineScope {
        sessionCookies["gp_web_token"] = token

        if (skipAccountLookup) {
            return@coroutineScope fetchDashboardOnly(
                token = token,
                sessionCookies = sessionCookies,
                accountTitle = cachedAccountTitle,
                connectionType = cachedConnectionType,
                allowTimeoutRetry = allowTimeoutRetry,
                outCookieExpiryMs = outCookieExpiryMs
            )
        }

        val accountCookies = LinkedHashMap(sessionCookies)
        val dashCookies = LinkedHashMap(sessionCookies)

        val accountDeferred = async(Dispatchers.IO) {
            executeWithOptionalTimeoutRetry(
                allowTimeoutRetry = false,
                method = "GET",
                url = DEFAULT_GP_ACCOUNT_API,
                sessionCookies = accountCookies,
                headers = mapOf(
                    "Authorization" to "Bearer $token",
                    "channelId" to "weblogin"
                )
            )
        }
        val dashDeferred = async(Dispatchers.IO) {
            executeWithOptionalTimeoutRetry(
                allowTimeoutRetry = allowTimeoutRetry,
                method = "GET",
                url = DEFAULT_GP_DASHBOARD_URL,
                sessionCookies = dashCookies,
                headers = mapOf(
                    "Authorization" to "Bearer $token",
                    "channelId" to "weblogin",
                    "Accept" to "text/html,application/xhtml+xml"
                )
            )
        }

        val accountRes = accountDeferred.await()
        val dashRes = dashDeferred.await()

        sessionCookies.putAll(accountCookies)
        sessionCookies.putAll(dashCookies)

        var accountTitle = cachedAccountTitle
        var connectionType = cachedConnectionType
        var accountFallbackBalance: Double? = null
        var earliestCookieExp = 0L
        var accountAuthFailure: GpApiResult.Failure? = null

        if (accountRes is GpHttpResponse.Response) {
            earliestCookieExp = OperatorCookieHelper.combineEarliestExpiry(
                earliestCookieExp,
                OperatorCookieHelper.applySetCookieHeaders(accountRes.setCookies, sessionCookies).earliestExpiryMs
            )
            when (val parsed = GpDashboardParser.parseJsonResponse(accountRes.body, accountRes.code)) {
                is GpJsonParseResult.Failure -> {
                    if (accountRes.code == 401 || accountRes.code == 403) {
                        accountAuthFailure = GpApiResult.Failure(
                            message = parsed.message,
                            isUnauthorized = true,
                            httpCode = parsed.httpCode,
                            updatedSessionCookie = formatCookieHeader(sessionCookies),
                            sessionExpiresAtMs = earliestCookieExp
                        )
                    }
                }
                is GpJsonParseResult.Success -> {
                    val accountJson = parsed.payload
                    if (GpDashboardParser.isExplicitFalseStatus(accountJson)) {
                        val msg = GpDashboardParser.apiErrorDetail(accountJson)
                            .ifBlank { "The account request was rejected." }
                        if (looksLikeAuthError(msg)) {
                            accountAuthFailure = GpApiResult.Failure(
                                message = msg,
                                isUnauthorized = true,
                                httpCode = accountRes.code,
                                updatedSessionCookie = formatCookieHeader(sessionCookies),
                                sessionExpiresAtMs = earliestCookieExp
                            )
                        }
                    } else {
                        val parsedMeta = GpDashboardParser.parseAccountMetadata(accountJson)
                        accountTitle = parsedMeta.first
                        connectionType = parsedMeta.second
                        accountFallbackBalance = GpDashboardParser.extractFallbackBalance(accountJson)
                    }
                }
            }
        }

        if (accountAuthFailure != null && dashRes !is GpHttpResponse.Response) {
            outCookieExpiryMs[0] = earliestCookieExp
            return@coroutineScope accountAuthFailure
        }

        when (dashRes) {
            is GpHttpResponse.NetworkError -> {
                outCookieExpiryMs[0] = earliestCookieExp
                accountAuthFailure ?: GpApiResult.Failure(
                    message = dashRes.message,
                    updatedSessionCookie = formatCookieHeader(sessionCookies),
                    sessionExpiresAtMs = earliestCookieExp
                )
            }
            is GpHttpResponse.Response -> {
                earliestCookieExp = OperatorCookieHelper.combineEarliestExpiry(
                    earliestCookieExp,
                    OperatorCookieHelper.applySetCookieHeaders(dashRes.setCookies, sessionCookies).earliestExpiryMs
                )
                outCookieExpiryMs[0] = earliestCookieExp
                val firstParsed = parseDashboardHttpResponse(
                    dashRes = dashRes,
                    accountTitle = accountTitle,
                    connectionType = connectionType,
                    sessionCookies = sessionCookies,
                    earliestCookieExp = earliestCookieExp,
                    fallbackAuthFailure = accountAuthFailure,
                    fallbackBalance = accountFallbackBalance
                )
                if (allowTimeoutRetry && shouldRetryDashboardForNullBalance(firstParsed)) {
                    delay(350L)
                    val retryCookies = LinkedHashMap(sessionCookies)
                    val retryRes = executeChecked(
                        method = "GET",
                        url = DEFAULT_GP_DASHBOARD_URL,
                        sessionCookies = retryCookies,
                        headers = mapOf(
                            "Authorization" to "Bearer $token",
                            "channelId" to "weblogin",
                            "Accept" to "text/html,application/xhtml+xml"
                        )
                    )
                    if (retryRes is GpHttpResponse.Response) {
                        sessionCookies.putAll(retryCookies)
                        val retryExpiry = OperatorCookieHelper.combineEarliestExpiry(
                            earliestCookieExp,
                            OperatorCookieHelper.applySetCookieHeaders(retryRes.setCookies, sessionCookies).earliestExpiryMs
                        )
                        outCookieExpiryMs[0] = retryExpiry
                        val retryParsed = parseDashboardHttpResponse(
                            dashRes = retryRes,
                            accountTitle = accountTitle,
                            connectionType = connectionType,
                            sessionCookies = sessionCookies,
                            earliestCookieExp = retryExpiry,
                            fallbackAuthFailure = accountAuthFailure,
                            fallbackBalance = accountFallbackBalance
                        )
                        if (retryParsed is GpApiResult.Success &&
                            (retryParsed.data.mainBalance != null || firstParsed !is GpApiResult.Success)
                        ) {
                            return@coroutineScope retryParsed
                        }
                    }
                }
                firstParsed
            }
        }
    }

    private suspend fun fetchDashboardOnly(
        token: String,
        sessionCookies: MutableMap<String, String>,
        accountTitle: String,
        connectionType: String,
        allowTimeoutRetry: Boolean,
        outCookieExpiryMs: LongArray
    ): GpApiResult<GpBalanceSummary> {
        val dashRes = when (
            val res = executeWithOptionalTimeoutRetry(
                allowTimeoutRetry = allowTimeoutRetry,
                method = "GET",
                url = DEFAULT_GP_DASHBOARD_URL,
                sessionCookies = sessionCookies,
                headers = mapOf(
                    "Authorization" to "Bearer $token",
                    "channelId" to "weblogin",
                    "Accept" to "text/html,application/xhtml+xml"
                )
            )
        ) {
            is GpHttpResponse.NetworkError -> return GpApiResult.Failure(
                message = res.message,
                updatedSessionCookie = formatCookieHeader(sessionCookies),
                sessionExpiresAtMs = outCookieExpiryMs[0]
            )
            is GpHttpResponse.Response -> res
        }

        val earliestCookieExp = OperatorCookieHelper.applySetCookieHeaders(dashRes.setCookies, sessionCookies).earliestExpiryMs
        outCookieExpiryMs[0] = earliestCookieExp
        return parseDashboardHttpResponse(
            dashRes = dashRes,
            accountTitle = accountTitle,
            connectionType = connectionType,
            sessionCookies = sessionCookies,
            earliestCookieExp = earliestCookieExp,
            fallbackAuthFailure = null
        )
    }

    private fun shouldRetryDashboardForNullBalance(result: GpApiResult<GpBalanceSummary>): Boolean =
        result is GpApiResult.Success && result.data.mainBalance == null

    private fun parseDashboardHttpResponse(
        dashRes: GpHttpResponse.Response,
        accountTitle: String,
        connectionType: String,
        sessionCookies: MutableMap<String, String>,
        earliestCookieExp: Long,
        fallbackAuthFailure: GpApiResult.Failure?,
        fallbackBalance: Double? = null
    ): GpApiResult<GpBalanceSummary> {
        if (dashRes.code >= 400) {
            val unauth = dashRes.code == 401 || dashRes.code == 403
            return GpApiResult.Failure(
                message = if (unauth) {
                    "Grameenphone session expired (HTTP ${dashRes.code}). Re-verify with OTP."
                } else {
                    "Grameenphone dashboard returned HTTP ${dashRes.code}."
                },
                isUnauthorized = unauth,
                httpCode = dashRes.code,
                updatedSessionCookie = formatCookieHeader(sessionCookies),
                sessionExpiresAtMs = earliestCookieExp
            )
        }

        if (dashRes.finalUrl.lowercase(Locale.US).contains("/login")) {
            return GpApiResult.Failure(
                message = "Session expired. Please verify OTP with Grameenphone again.",
                isUnauthorized = true,
                httpCode = dashRes.code,
                updatedSessionCookie = formatCookieHeader(sessionCookies),
                sessionExpiresAtMs = earliestCookieExp
            )
        }

        if (fallbackAuthFailure != null) {
            return fallbackAuthFailure
        }

        return when (
            val parsed = GpDashboardParser.parseDashboardHtml(
                pageHtml = dashRes.body,
                accountTitle = accountTitle,
                connectionType = connectionType,
                fallbackBalance = fallbackBalance
            )
        ) {
            is GpDashboardParseResult.Success -> GpApiResult.Success(parsed.summary)
            is GpDashboardParseResult.Failure -> GpApiResult.Failure(
                message = parsed.message,
                isUnauthorized = false,
                httpCode = dashRes.code,
                updatedSessionCookie = formatCookieHeader(sessionCookies),
                sessionExpiresAtMs = earliestCookieExp
            )
        }
    }

    private suspend fun executeWithOptionalTimeoutRetry(
        allowTimeoutRetry: Boolean,
        method: String,
        url: String,
        sessionCookies: MutableMap<String, String>,
        headers: Map<String, String> = emptyMap(),
        body: String? = null
    ): GpHttpResponse {
        val first = executeChecked(method, url, sessionCookies, headers, body)
        if (allowTimeoutRetry && first is GpHttpResponse.NetworkError && first.isTimeout) {
            delay(150L)
            return executeChecked(method, url, sessionCookies, headers, body)
        }
        return first
    }

    private fun executeChecked(
        method: String,
        url: String,
        sessionCookies: MutableMap<String, String>,
        headers: Map<String, String> = emptyMap(),
        body: String? = null
    ): GpHttpResponse {
        if (!isTrustedGpUrl(url)) {
            return GpHttpResponse.NetworkError("Blocked untrusted Grameenphone endpoint URL.")
        }
        return transport.execute(
            request = GpHttpRequest(
                method = method,
                url = url,
                headers = headers,
                body = body
            ),
            sessionCookies = sessionCookies
        )
    }

    private fun looksLikeAuthError(msg: String): Boolean {
        val lower = msg.lowercase(Locale.US)
        return lower.contains("unauth") ||
            lower.contains("token") ||
            lower.contains("session") ||
            lower.contains("expired") ||
            lower.contains("login") ||
            lower.contains("401") ||
            lower.contains("403")
    }

    private object HttpURLConnectionGpTransport : GpHttpTransport {
        private val okHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectionPool(ConnectionPool(5, 5, TimeUnit.MINUTES))
                .connectTimeout(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .readTimeout(READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .writeTimeout(WRITE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .retryOnConnectionFailure(true)
                .build()
        }

        override fun execute(
            request: GpHttpRequest,
            sessionCookies: MutableMap<String, String>
        ): GpHttpResponse {
            var currentUrl = request.url
            var currentMethod = request.method
            var currentBody = request.body
            var currentHeaders = LinkedHashMap(request.headers)

            for (hop in 0..MAX_REDIRECTS) {
                if (!isTrustedGpUrl(currentUrl)) {
                    return GpHttpResponse.NetworkError("Blocked redirect to untrusted domain.")
                }

                try {
                    val reqBuilder = Request.Builder()
                        .url(currentUrl)
                        .header("Accept", "application/json, text/plain, */*")
                        .header("User-Agent", BROWSER_USER_AGENT)
                    if (sessionCookies.isNotEmpty()) {
                        reqBuilder.header("Cookie", formatCookieHeader(sessionCookies))
                    }
                    for ((k, v) in currentHeaders) {
                        reqBuilder.header(k, GpDashboardParser.sanitizeHeaderValue(v))
                    }
                    if (currentMethod == "POST") {
                        val contentType = currentHeaders.entries
                            .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
                            ?.value
                            ?.takeIf { it.isNotBlank() }
                            ?: "application/json; charset=utf-8"
                        val bodyBytes = (currentBody ?: "").toByteArray(Charsets.UTF_8)
                        reqBuilder.method(currentMethod, bodyBytes.toRequestBody(contentType.toMediaType()))
                    } else {
                        reqBuilder.method(currentMethod, null)
                    }

                    okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                        val code = resp.code
                        val setCookies = resp.headers("Set-Cookie")
                        OperatorCookieHelper.applySetCookieHeaders(setCookies, sessionCookies)

                        if (request.followRedirects && code in setOf(301, 302, 303, 307, 308)) {
                            val location = resp.header("Location")
                            if (location.isNullOrBlank()) {
                                return GpHttpResponse.Response(code, currentUrl, "", setCookies)
                            }
                            val nextUrl = URI(currentUrl).resolve(location).toString()
                            if (!isTrustedGpUrl(nextUrl)) {
                                return GpHttpResponse.NetworkError("Blocked redirect outside Grameenphone HTTPS domain.")
                            }
                            if (code != 307 && code != 308 && currentMethod == "POST") {
                                currentMethod = "GET"
                                currentBody = null
                                val cleaned = LinkedHashMap<String, String>()
                                for ((k, v) in currentHeaders) {
                                    if (!k.equals("Content-Type", ignoreCase = true) &&
                                        !k.equals("Content-Length", ignoreCase = true) &&
                                        !k.equals("Origin", ignoreCase = true)
                                    ) {
                                        cleaned[k] = v
                                    }
                                }
                                currentHeaders = cleaned
                            }
                            currentUrl = nextUrl
                            return@use
                        }

                        val responseBody = resp.body?.string().orEmpty()
                        return GpHttpResponse.Response(code, currentUrl, responseBody, setCookies)
                    }
                } catch (_: SocketTimeoutException) {
                    return GpHttpResponse.NetworkError(
                        message = "Grameenphone request timed out after ${TIMEOUT_MS / 1000} seconds.",
                        isTimeout = true
                    )
                } catch (e: Exception) {
                    return GpHttpResponse.NetworkError(e.message ?: "Network error connecting to Grameenphone.")
                }
            }
            return GpHttpResponse.NetworkError("Too many redirects from Grameenphone.")
        }
    }

    internal fun applySetCookieHeader(rawCookie: String, target: MutableMap<String, String>) {
        OperatorCookieHelper.applySetCookieHeaders(listOf(rawCookie), target)
    }

    internal fun parseCookieHeader(cookieHeader: String): LinkedHashMap<String, String> {
        val map = LinkedHashMap<String, String>()
        if (cookieHeader.isBlank()) return map
        for (part in cookieHeader.split(";")) {
            val trimmed = part.trim()
            val eqIdx = trimmed.indexOf('=')
            if (eqIdx > 0) {
                val k = GpDashboardParser.sanitizeHeaderValue(trimmed.substring(0, eqIdx).trim())
                val v = GpDashboardParser.sanitizeHeaderValue(trimmed.substring(eqIdx + 1).trim())
                if (k.isNotEmpty() && v.isNotEmpty()) map[k] = v
            }
        }
        return map
    }

    internal fun formatCookieHeader(cookies: Map<String, String>): String =
        cookies.entries.joinToString("; ") {
            "${GpDashboardParser.sanitizeHeaderValue(it.key)}=${GpDashboardParser.sanitizeHeaderValue(it.value)}"
        }
}
