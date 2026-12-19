package com.ipdial.data.mybl

import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

object MyBlApiClient {

    const val BASE_URL = "https://myblapi.banglalink.net/api/v1"
    const val REFRESH_TOKEN_URL = "$BASE_URL/refresh"
    const val VERIFY_OTP_URL = "https://myblapi.banglalink.net/api/v2/verify-otp"
    const val BALANCE_DETAILS_URL = "$BASE_URL/balance/details/all"
    const val BALANCE_INTERNET_URL = "$BASE_URL/balance/details/internet"

    const val WEB_API_BASE_URL = "https://web-api.banglalink.net/api/v1"
    const val WEB_API_SECRET_TOKEN_URL = "$WEB_API_BASE_URL/secret-token"
    const val WEB_API_OTP_REQUEST_URL = "$WEB_API_BASE_URL/user/otp-login/request"
    const val WEB_API_OTP_PERFORM_URL = "$WEB_API_BASE_URL/user/otp-login/perform"
    const val WEB_API_BALANCE_ALL_URL = "$WEB_API_BASE_URL/balance/details/all"
    const val WEB_API_BALANCE_INTERNET_URL = "$WEB_API_BASE_URL/balance/details/internet"

    const val TIMEOUT_MS = 30_000

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    private data class PendingOtpContext(
        val sendPath: String,
        val extraFields: Map<String, String>,
        val cookies: Map<String, String>
    )

    private val pendingOtpContexts = ConcurrentHashMap<String, PendingOtpContext>()
    private val preferWebApiForMsisdn = ConcurrentHashMap<String, Boolean>()

    private val OTP_REQUEST_PATHS = listOf(
        "/send-otp",
        "/user/send-otp",
        "/otp/send",
        "/auth/send-otp",
        "/login/send-otp"
    )

    private val OTP_LOGIN_PATHS = listOf(
        VERIFY_OTP_URL,
        "/otp-login",
        "/validate-otp",
        "/verify-otp",
        "/otp/validate",
        "/otp/verify",
        "/user/otp-login",
        "/user/validate-otp",
        "/user/verify-otp",
        "/auth/otp-login",
        "/auth/validate-otp",
        "/auth/verify-otp",
        "/login-with-otp",
        "/login/otp",
        "/login"
    )

    private val PASSWORD_LOGIN_PATHS = listOf(
        "/login",
        "/user/login",
        "/auth/login",
        "/password-login"
    )

    internal interface MyBlHttpTransport {
        fun get(
            urlString: String,
            cookies: MutableMap<String, String>?,
            extraHeaders: Map<String, String>
        ): HttpRawResult

        fun post(
            urlString: String,
            payload: JsonObject,
            cookies: MutableMap<String, String>?,
            extraHeaders: Map<String, String>
        ): HttpRawResult
    }

    private val defaultTransport = object : MyBlHttpTransport {
        override fun get(
            urlString: String,
            cookies: MutableMap<String, String>?,
            extraHeaders: Map<String, String>
        ): HttpRawResult = executeGetJsonRaw(urlString, cookies, extraHeaders)

        override fun post(
            urlString: String,
            payload: JsonObject,
            cookies: MutableMap<String, String>?,
            extraHeaders: Map<String, String>
        ): HttpRawResult = executePostJson(urlString, payload, cookies, extraHeaders)
    }

    @Volatile
    internal var transport: MyBlHttpTransport = defaultTransport

    internal fun resetTransportForTests() {
        transport = defaultTransport
    }

    private fun normalizeBearerToken(raw: String): String =
        raw.trim()
            .removePrefix("Bearer ")
            .removePrefix("bearer ")
            .trim()

    suspend fun refreshAccessToken(
        refreshToken: String,
        currentAccessToken: String = "",
        fallbackMsisdn: String = ""
    ): MyBlApiResult<MyBlAuthTokens> = withContext(Dispatchers.IO) {
        refreshAccessTokenInternal(refreshToken, currentAccessToken, fallbackMsisdn)
    }

    private fun refreshAccessTokenInternal(
        refreshToken: String,
        currentAccessToken: String = "",
        fallbackMsisdn: String = ""
    ): MyBlApiResult<MyBlAuthTokens> {
        val cleanRefreshToken = refreshToken.trim()
        if (cleanRefreshToken.isBlank()) {
            return MyBlApiResult.Failure(
                message = "Session expired or unauthorized. Please log in again.",
                isUnauthorized = true
            )
        }
        val cleanAccessToken = normalizeBearerToken(currentAccessToken)
        val payload = JsonObject().apply {
            addProperty("refresh_token", cleanRefreshToken)
        }
        val headers = if (cleanAccessToken.isNotBlank()) {
            mapOf("Authorization" to "Bearer $cleanAccessToken")
        } else {
            emptyMap()
        }
        return when (val res = postJson(REFRESH_TOKEN_URL, payload, extraHeaders = headers)) {
            is HttpRawResult.Success -> {
                val tokens = MyBlBalanceParser.extractAuthTokens(res.body, fallbackMsisdn)
                if (tokens == null) {
                    val serverMsg = MyBlBalanceParser.extractMessage(res.body)
                    MyBlApiResult.Failure(
                        message = serverMsg ?: "Session expired or unauthorized. Please log in again.",
                        isUnauthorized = true,
                        httpCode = res.code
                    )
                } else {
                    val resolved = tokens.copy(
                        accessToken = normalizeBearerToken(tokens.accessToken),
                        refreshToken = tokens.refreshToken.trim().ifBlank { cleanRefreshToken }
                    )
                    MyBlApiResult.Success(resolved, resolved.message)
                }
            }
            is HttpRawResult.Error -> {
                val serverMsg = MyBlBalanceParser.extractMessage(res.body)
                MyBlApiResult.Failure(
                    message = serverMsg ?: "Session expired or unauthorized. Please log in again.",
                    isUnauthorized = res.code == 401 || res.code == 403,
                    httpCode = res.code
                )
            }
            is HttpRawResult.NetworkError -> {
                MyBlApiResult.Failure(res.message)
            }
        }
    }

    suspend fun fetchAllBalanceDetails(
        accessToken: String,
        refreshToken: String = "",
        fallbackMsisdn: String = "",
        onTokensRefreshed: (suspend (MyBlAuthTokens) -> Unit)? = null
    ): MyBlApiResult<MyBlBalanceSummary> =
        withContext(Dispatchers.IO) {
            var activeToken = normalizeBearerToken(accessToken)
            var activeRefreshToken = refreshToken.trim()
            var hasAttemptedRefresh = false

            if (activeToken.isBlank()) {
                if (activeRefreshToken.isBlank()) {
                    return@withContext MyBlApiResult.Failure(
                        message = "Please sign in with your Banglalink number first.",
                        isUnauthorized = true
                    )
                }
                hasAttemptedRefresh = true
                when (val refreshed = refreshAccessTokenInternal(activeRefreshToken, "", fallbackMsisdn)) {
                    is MyBlApiResult.Success -> {
                        activeToken = refreshed.data.accessToken
                        activeRefreshToken = refreshed.data.refreshToken.ifBlank { activeRefreshToken }
                        onTokensRefreshed?.invoke(
                            refreshed.data.copy(
                                accessToken = activeToken,
                                refreshToken = activeRefreshToken
                            )
                        )
                    }
                    is MyBlApiResult.Failure -> return@withContext refreshed
                }
            }

            val candidates = listOf(
                BALANCE_DETAILS_URL to BALANCE_INTERNET_URL,
                WEB_API_BALANCE_ALL_URL to WEB_API_BALANCE_INTERNET_URL
            )

            var shouldRetryAfterRefresh: Boolean
            var finalFailure: MyBlApiResult.Failure? = null

            do {
                shouldRetryAfterRefresh = false
                var lastFailure: MyBlApiResult.Failure? = null

                for ((allUrl, internetUrl) in candidates) {
                    when (val res = getJsonWithBearer(allUrl, activeToken)) {
                        is HttpRawResult.Success -> {
                            var parsed = MyBlBalanceParser.parseBalanceDetails(res.body)
                                ?: return@withContext MyBlApiResult.Failure(
                                    message = MyBlBalanceParser.extractMessage(res.body)
                                        ?: "No balance details were returned by MyBL.",
                                    httpCode = res.code
                                )

                            if (parsed.internetTotalText.isBlank()) {
                                val inetRes = getJsonWithBearer(internetUrl, activeToken)
                                if (inetRes is HttpRawResult.Success) {
                                    val inetParsed = MyBlBalanceParser.parseBalanceDetails(inetRes.body)
                                    if (inetParsed != null) {
                                        parsed = parsed.copy(
                                            internetTotalText = inetParsed.internetTotalText,
                                            packs = (parsed.packs + inetParsed.packs).distinctBy { it.title to it.amountText }
                                        )
                                    }
                                }
                            }

                            return@withContext MyBlApiResult.Success(parsed)
                        }
                        is HttpRawResult.Error -> {
                            val serverMsg = MyBlBalanceParser.extractMessage(res.body)
                            if (res.code == 401 && !hasAttemptedRefresh && activeRefreshToken.isNotBlank()) {
                                hasAttemptedRefresh = true
                                when (val refreshed = refreshAccessTokenInternal(activeRefreshToken, activeToken, fallbackMsisdn)) {
                                    is MyBlApiResult.Success -> {
                                        activeToken = refreshed.data.accessToken
                                        activeRefreshToken = refreshed.data.refreshToken.ifBlank { activeRefreshToken }
                                        onTokensRefreshed?.invoke(
                                            refreshed.data.copy(
                                                accessToken = activeToken,
                                                refreshToken = activeRefreshToken
                                            )
                                        )
                                        shouldRetryAfterRefresh = true
                                        break
                                    }
                                    is MyBlApiResult.Failure -> {
                                        return@withContext refreshed
                                    }
                                }
                            }
                            if (res.code == 401 || res.code == 403) {
                                return@withContext MyBlApiResult.Failure(
                                    message = serverMsg ?: "Session expired or unauthorized. Please log in again.",
                                    isUnauthorized = true,
                                    httpCode = res.code
                                )
                            }
                            lastFailure = MyBlApiResult.Failure(
                                message = serverMsg ?: "Unable to fetch Banglalink balance (HTTP ${res.code}).",
                                httpCode = res.code
                            )
                            if (res.code !in setOf(404, 405)) {
                                return@withContext lastFailure
                            }
                        }
                        is HttpRawResult.NetworkError -> {
                            return@withContext MyBlApiResult.Failure(res.message)
                        }
                    }
                }

                finalFailure = lastFailure
            } while (shouldRetryAfterRefresh)

            finalFailure ?: MyBlApiResult.Failure("Unable to fetch Banglalink balance.")
        }

    suspend fun sendOtp(rawMsisdn: String): MyBlApiResult<String> = withContext(Dispatchers.IO) {
        val local = MyBlBalanceParser.normalizeBanglalinkMsisdn(rawMsisdn)
            ?: return@withContext MyBlApiResult.Failure("Enter a valid 11-digit mobile number (e.g. 01XXXXXXXXX).")
        val intl = MyBlBalanceParser.toInternationalMsisdn(local)

        val body = JsonObject().apply {
            addProperty("msisdn", local)
            addProperty("mobile", local)
            addProperty("phone", intl)
        }

        val preferWebApi = preferWebApiForMsisdn.remove(local) == true
        val sessionCookies = LinkedHashMap<String, String>()
        var lastFailure: MyBlApiResult.Failure? = null
        if (!preferWebApi) {
            for (path in OTP_REQUEST_PATHS) {
                val res = postJson("$BASE_URL$path", body, cookies = sessionCookies)
                when (res) {
                    is HttpRawResult.Success -> {
                        val capturedFields = MyBlBalanceParser.extractOtpSendMetadata(res.body)
                        pendingOtpContexts[local] = PendingOtpContext(
                            sendPath = path,
                            extraFields = capturedFields,
                            cookies = LinkedHashMap(sessionCookies)
                        )
                        val msg = MyBlBalanceParser.extractMessage(res.body)
                            ?: "OTP sent to ${MyBlBalanceParser.formatMsisdnDisplay(local)}"
                        return@withContext MyBlApiResult.Success(local, msg)
                    }
                    is HttpRawResult.Error -> {
                        val msg = MyBlBalanceParser.extractMessage(res.body)
                        lastFailure = MyBlApiResult.Failure(
                            message = msg ?: "Failed to request OTP (HTTP ${res.code}).",
                            httpCode = res.code
                        )
                        // Only keep probing fallback paths on route-not-found / method errors
                        if (res.code !in setOf(404, 405)) {
                            return@withContext lastFailure
                        }
                    }
                    is HttpRawResult.NetworkError -> {
                        return@withContext MyBlApiResult.Failure(res.message)
                    }
                }
            }
        }

        // Fallback to web-api.banglalink.net flow if myblapi send-otp endpoints returned 404/405
        // or if myblapi rejected grant_type on the previous verification attempt.
        val webCookies = LinkedHashMap<String, String>()
        val secretFields = LinkedHashMap<String, String>()
        val secretRes = getJsonRaw(WEB_API_SECRET_TOKEN_URL, cookies = webCookies)
        if (secretRes is HttpRawResult.Success) {
            secretFields.putAll(MyBlBalanceParser.extractOtpSendMetadata(secretRes.body))
        }
        val webBody = JsonObject().apply {
            addProperty("username", local)
            addProperty("phone", local)
            addProperty("msisdn", local)
            secretFields.forEach { (k, v) -> if (!has(k)) addProperty(k, v) }
        }
        when (val webRes = postJson(WEB_API_OTP_REQUEST_URL, webBody, cookies = webCookies)) {
            is HttpRawResult.Success -> {
                val captured = LinkedHashMap(secretFields).apply {
                    putAll(MyBlBalanceParser.extractOtpSendMetadata(webRes.body))
                }
                pendingOtpContexts[local] = PendingOtpContext(
                    sendPath = WEB_API_OTP_REQUEST_URL,
                    extraFields = captured,
                    cookies = LinkedHashMap(webCookies)
                )
                val msg = MyBlBalanceParser.extractMessage(webRes.body)
                    ?: "OTP sent to ${MyBlBalanceParser.formatMsisdnDisplay(local)}"
                return@withContext MyBlApiResult.Success(local, msg)
            }
            is HttpRawResult.Error -> {
                val msg = MyBlBalanceParser.extractMessage(webRes.body)
                if (msg != null) {
                    lastFailure = MyBlApiResult.Failure(msg, httpCode = webRes.code)
                }
            }
            is HttpRawResult.NetworkError -> Unit
        }

        lastFailure ?: MyBlApiResult.Failure("Unable to request OTP from MyBL right now.")
    }

    suspend fun loginWithOtp(rawMsisdn: String, otp: String): MyBlApiResult<MyBlAuthTokens> =
        withContext(Dispatchers.IO) {
            val local = MyBlBalanceParser.normalizeBanglalinkMsisdn(rawMsisdn)
                ?: return@withContext MyBlApiResult.Failure("Enter a valid 11-digit mobile number.")
            val intl = MyBlBalanceParser.toInternationalMsisdn(local)
            val cleanOtp = otp.trim()
            if (cleanOtp.length < 4) {
                return@withContext MyBlApiResult.Failure("Enter the OTP code sent to your mobile number.")
            }

            val pending = pendingOtpContexts[local]
            val extraFields = pending?.extraFields.orEmpty()
            val cookies = LinkedHashMap<String, String>().apply {
                pending?.cookies?.let { putAll(it) }
            }
            val otpToken = extraFields["otp_token"]
                ?: extraFields["otpToken"]
                ?: extraFields["token"]

            // Exact payload structure for https://myblapi.banglalink.net/api/v2/verify-otp
            val primaryBody = JsonObject().apply {
                addProperty("username", local)
                addProperty("phone", local)
                addProperty("otp", cleanOtp)
                if (!otpToken.isNullOrBlank()) {
                    addProperty("otp_token", otpToken)
                }
            }

            val orderedPaths = prioritizeOtpLoginPaths(pending?.sendPath)
            val primaryResult = executeOtpAuthProbe(
                paths = orderedPaths,
                bodies = listOf(primaryBody) + buildOtpFallbackPayloads(local, intl, cleanOtp, otpToken, extraFields),
                fallbackMsisdn = local,
                cookies = cookies,
                defaultError = "Invalid OTP or login failed."
            )
            if (primaryResult is MyBlApiResult.Success) {
                pendingOtpContexts.remove(local)
                preferWebApiForMsisdn.remove(local)
                return@withContext primaryResult
            }
            if (primaryResult is MyBlApiResult.Failure && isGrantTypeError(primaryResult.message)) {
                preferWebApiForMsisdn[local] = true
                return@withContext primaryResult.copy(
                    message = "${primaryResult.message} Tap Change & re-send OTP to try Web OTP, or use Password login."
                )
            }
            primaryResult
        }

    suspend fun loginWithPassword(rawMsisdn: String, password: String): MyBlApiResult<MyBlAuthTokens> =
        withContext(Dispatchers.IO) {
            val local = MyBlBalanceParser.normalizeBanglalinkMsisdn(rawMsisdn)
                ?: return@withContext MyBlApiResult.Failure("Enter a valid 11-digit mobile number.")
            if (password.isBlank()) {
                return@withContext MyBlApiResult.Failure("Enter your MyBL password.")
            }

            val baseBody = JsonObject().apply {
                addProperty("msisdn", local)
                addProperty("mobile", local)
                addProperty("username", local)
                addProperty("password", password)
            }
            val passwordGrantBody = JsonObject().apply {
                addProperty("grant_type", "password")
                addProperty("msisdn", local)
                addProperty("mobile", local)
                addProperty("username", local)
                addProperty("password", password)
            }

            executeOtpAuthProbe(
                paths = PASSWORD_LOGIN_PATHS,
                bodies = listOf(baseBody, passwordGrantBody),
                fallbackMsisdn = local,
                cookies = LinkedHashMap(),
                defaultError = "Invalid mobile number or password."
            )
        }

    private fun prioritizeOtpLoginPaths(sendPath: String?): List<String> {
        if (sendPath == WEB_API_OTP_REQUEST_URL) {
            return (listOf(WEB_API_OTP_PERFORM_URL, VERIFY_OTP_URL) + OTP_LOGIN_PATHS).distinct()
        }
        val preferred = when (sendPath) {
            "/user/send-otp" -> listOf("/user/otp-login", "/user/validate-otp", "/user/verify-otp")
            "/otp/send" -> listOf("/otp/validate", "/otp/verify", "/otp-login")
            "/auth/send-otp" -> listOf("/auth/otp-login", "/auth/validate-otp", "/auth/verify-otp")
            "/login/send-otp" -> listOf("/login/otp", "/otp-login", "/login")
            else -> emptyList()
        }
        return (listOf(VERIFY_OTP_URL) + preferred + OTP_LOGIN_PATHS + WEB_API_OTP_PERFORM_URL).distinct()
    }

    internal fun buildOtpFallbackPayloads(
        local: String,
        intl: String,
        cleanOtp: String,
        otpToken: String?,
        extraFields: Map<String, String>
    ): List<JsonObject> {
        fun withExtra(block: JsonObject.() -> Unit): JsonObject = JsonObject().apply {
            block()
            extraFields.forEach { (k, v) -> if (!has(k)) addProperty(k, v) }
        }
        fun withGrantType(grantType: String, includePasswordAlias: Boolean = false): JsonObject = withExtra {
            addProperty("grant_type", grantType)
            addProperty("username", local)
            addProperty("phone", local)
            addProperty("msisdn", local)
            addProperty("otp", cleanOtp)
            if (includePasswordAlias) {
                addProperty("password", cleanOtp)
            }
            if (!otpToken.isNullOrBlank()) {
                addProperty("otp_token", otpToken)
            }
        }
        return listOf(
            // Variant B: OAuth2 OTP grant types expected by Laravel Passport / MyBL v2 endpoints
            withGrantType("otp"),
            withGrantType("otp_login"),
            withGrantType("otp_grant"),
            withGrantType("mobile_otp"),
            withGrantType("password", includePasswordAlias = true),
            // Variant C: screenshot fields + any remaining metadata (ref, request_id, secret_token, etc.)
            withExtra {
                addProperty("username", local)
                addProperty("phone", local)
                addProperty("otp", cleanOtp)
                if (!otpToken.isNullOrBlank()) {
                    addProperty("otp_token", otpToken)
                }
            },
            // Variant D: international phone with username
            JsonObject().apply {
                addProperty("username", local)
                addProperty("phone", intl)
                addProperty("otp", cleanOtp)
                if (!otpToken.isNullOrBlank()) {
                    addProperty("otp_token", otpToken)
                }
            },
            // Variant E: legacy v1 style payload
            withExtra {
                addProperty("msisdn", local)
                addProperty("mobile", local)
                addProperty("phone", intl)
                addProperty("otp", cleanOtp)
                addProperty("code", cleanOtp)
                if (!otpToken.isNullOrBlank()) {
                    addProperty("otp_token", otpToken)
                }
            },
            // Variant F: minimal phone (01...) + otp
            JsonObject().apply {
                addProperty("phone", local)
                addProperty("otp", cleanOtp)
                if (!otpToken.isNullOrBlank()) {
                    addProperty("otp_token", otpToken)
                }
            },
            // Variant G: minimal msisdn (01...) + otp
            JsonObject().apply {
                addProperty("msisdn", local)
                addProperty("otp", cleanOtp)
                if (!otpToken.isNullOrBlank()) {
                    addProperty("otp_token", otpToken)
                }
            }
        )
    }

    internal fun isGrantTypeError(serverMsg: String?): Boolean {
        val lower = serverMsg?.lowercase(Locale.US).orEmpty()
        return lower.contains("grant type") ||
            lower.contains("grant_type") ||
            lower.contains("unsupported_grant_type")
    }

    internal fun isTerminalOtpError(httpCode: Int, serverMsg: String?): Boolean {
        if (isGrantTypeError(serverMsg)) return false
        if (httpCode in setOf(401, 403, 429)) return true
        val lower = serverMsg?.lowercase(Locale.US).orEmpty()
        return listOf(
            "wrong otp",
            "incorrect otp",
            "invalid otp",
            "otp is invalid",
            "otp mismatch",
            "does not match",
            "expired",
            "exceeded",
            "too many",
            "blocked",
            "locked"
        ).any { it in lower }
    }

    internal fun isSchemaValidationError(httpCode: Int, serverMsg: String?): Boolean {
        if (isGrantTypeError(serverMsg)) return true
        if (httpCode in setOf(400, 422)) return !isTerminalOtpError(httpCode, serverMsg)
        val lower = serverMsg?.lowercase(Locale.US).orEmpty()
        return lower.contains("validation failed") ||
            lower.contains("given data was invalid") ||
            lower.contains("field is required")
    }

    private fun executeOtpAuthProbe(
        paths: List<String>,
        bodies: List<JsonObject>,
        fallbackMsisdn: String,
        cookies: LinkedHashMap<String, String>,
        defaultError: String
    ): MyBlApiResult<MyBlAuthTokens> {
        var lastFailure: MyBlApiResult.Failure? = null
        var firstGrantError: MyBlApiResult.Failure? = null
        val primaryBody = bodies.first()

        for (pathOrUrl in paths) {
            val targetUrl = if (pathOrUrl.startsWith("http://") || pathOrUrl.startsWith("https://")) {
                pathOrUrl
            } else {
                "$BASE_URL$pathOrUrl"
            }
            var bodyIndex = 0
            while (bodyIndex < bodies.size) {
                val payload = bodies[bodyIndex]
                when (val res = postJson(targetUrl, payload, cookies = cookies)) {
                    is HttpRawResult.Success -> {
                        val tokens = MyBlBalanceParser.extractAuthTokens(res.body, fallbackMsisdn)
                        if (tokens != null) {
                            return MyBlApiResult.Success(tokens, tokens.message)
                        }
                        val serverMsg = MyBlBalanceParser.extractMessage(res.body)
                        lastFailure = MyBlApiResult.Failure(
                            message = serverMsg ?: defaultError,
                            httpCode = res.code
                        )
                        if (isGrantTypeError(serverMsg) && firstGrantError == null) {
                            firstGrantError = lastFailure
                        }
                        if (isSchemaValidationError(res.code, serverMsg) && bodyIndex + 1 < bodies.size) {
                            bodyIndex++
                            continue
                        }
                        if (isGrantTypeError(serverMsg)) {
                            break
                        }
                        return lastFailure
                    }
                    is HttpRawResult.Error -> {
                        val serverMsg = MyBlBalanceParser.extractMessage(res.body)
                        lastFailure = MyBlApiResult.Failure(
                            message = serverMsg ?: "$defaultError (HTTP ${res.code})",
                            isUnauthorized = res.code == 401 || res.code == 403,
                            httpCode = res.code
                        )
                        if (isGrantTypeError(serverMsg) && firstGrantError == null) {
                            firstGrantError = lastFailure
                        }
                        if (res.code in setOf(404, 405)) {
                            break // try next endpoint path
                        }
                        if (isTerminalOtpError(res.code, serverMsg)) {
                            return lastFailure
                        }
                        if (isSchemaValidationError(res.code, serverMsg)) {
                            bodyIndex++
                            continue // try alternate payload schema on same path, then next path
                        }
                        return firstGrantError ?: lastFailure
                    }
                    is HttpRawResult.NetworkError -> {
                        return MyBlApiResult.Failure(res.message)
                    }
                }
            }
            // If primaryBody wasn't 404/405 and all schema variants on this path still failed with 400/422,
            // continue probing remaining paths cleanly using primaryBody first.
            if (lastFailure?.httpCode !in setOf(400, 404, 405, 422) &&
                !isGrantTypeError(lastFailure?.message) &&
                primaryBody === bodies.first()
            ) {
                break
            }
        }

        return firstGrantError ?: lastFailure ?: MyBlApiResult.Failure(defaultError)
    }

    internal sealed interface HttpRawResult {
        data class Success(val code: Int, val body: String) : HttpRawResult
        data class Error(val code: Int, val body: String) : HttpRawResult
        data class NetworkError(val message: String) : HttpRawResult
    }

    private fun getJsonWithBearer(urlString: String, accessToken: String): HttpRawResult =
        getJsonRaw(
            urlString = urlString,
            extraHeaders = mapOf("Authorization" to "Bearer $accessToken")
        )

    private fun getJsonRaw(
        urlString: String,
        cookies: MutableMap<String, String>? = null,
        extraHeaders: Map<String, String> = emptyMap()
    ): HttpRawResult = transport.get(urlString, cookies, extraHeaders)

    private fun postJson(
        urlString: String,
        payload: JsonObject,
        cookies: MutableMap<String, String>? = null,
        extraHeaders: Map<String, String> = emptyMap()
    ): HttpRawResult = transport.post(urlString, payload, cookies, extraHeaders)

    private fun executeGetJsonRaw(
        urlString: String,
        cookies: MutableMap<String, String>? = null,
        extraHeaders: Map<String, String> = emptyMap()
    ): HttpRawResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json")
                setRequestProperty("platform", "android")
                if (!cookies.isNullOrEmpty()) {
                    setRequestProperty("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
                }
                extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
            }
            val code = conn.responseCode
            captureCookies(conn, cookies)
            val body = readResponseBody(conn, code)
            if (code in 200..299) {
                HttpRawResult.Success(code, body)
            } else {
                HttpRawResult.Error(code, body)
            }
        } catch (_: SocketTimeoutException) {
            HttpRawResult.NetworkError("Request timed out after 30 seconds.")
        } catch (e: Exception) {
            HttpRawResult.NetworkError(e.message ?: "Network error connecting to MyBL.")
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    private fun executePostJson(
        urlString: String,
        payload: JsonObject,
        cookies: MutableMap<String, String>? = null,
        extraHeaders: Map<String, String> = emptyMap()
    ): HttpRawResult {
        var conn: HttpURLConnection? = null
        return try {
            val bodyBytes = payload.toString().toByteArray(Charsets.UTF_8)
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("platform", "android")
                if (!cookies.isNullOrEmpty()) {
                    setRequestProperty("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
                }
                extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
                doOutput = true
                setFixedLengthStreamingMode(bodyBytes.size)
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
            }
            conn.outputStream.use { os ->
                os.write(bodyBytes)
            }
            val code = conn.responseCode
            captureCookies(conn, cookies)
            val body = readResponseBody(conn, code)
            if (code in 200..299) {
                HttpRawResult.Success(code, body)
            } else {
                HttpRawResult.Error(code, body)
            }
        } catch (_: SocketTimeoutException) {
            HttpRawResult.NetworkError("Request timed out after 30 seconds.")
        } catch (e: Exception) {
            HttpRawResult.NetworkError(e.message ?: "Network error connecting to MyBL.")
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    private fun captureCookies(conn: HttpURLConnection, cookies: MutableMap<String, String>?) {
        if (cookies == null) return
        conn.headerFields?.forEach { (name, values) ->
            if (name != null && name.equals("Set-Cookie", ignoreCase = true)) {
                values.forEach { raw ->
                    val pair = raw.substringBefore(";").trim()
                    val idx = pair.indexOf('=')
                    if (idx > 0) {
                        val k = pair.substring(0, idx).trim()
                        val v = pair.substring(idx + 1).trim()
                        if (k.isNotEmpty() && !v.equals("deleted", ignoreCase = true)) {
                            cookies[k] = v
                        }
                    }
                }
            }
        }
    }

    private fun readResponseBody(conn: HttpURLConnection, code: Int): String {
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        return stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
    }
}
