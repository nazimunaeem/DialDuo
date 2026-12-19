package com.ipdial.data.cirkle

import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.ipdial.data.session.OperatorCookieHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

object CirkleApiClient {

    const val TIMEOUT_MS = 25_000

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

    private val pendingOtpSessions = ConcurrentHashMap<String, PendingOtpSession>()
    private val discoveredSendOtpActionByBase = ConcurrentHashMap<String, String>()
    private val discoveredVerifyOtpActionByBase = ConcurrentHashMap<String, String>()
    private val discoveredBalanceActionByBase = ConcurrentHashMap<String, String>()

    internal interface CirkleHttpTransport {
        fun get(urlString: String, cookiesToSend: Map<String, String>): RawHttpResult
        fun post(
            urlString: String,
            actionId: String,
            routerState: String,
            body: String,
            cookiesToSend: Map<String, String>,
            originUrl: String,
            accessToken: String
        ): RawHttpResult
    }

    private val defaultTransport = object : CirkleHttpTransport {
        override fun get(urlString: String, cookiesToSend: Map<String, String>): RawHttpResult =
            executeGetPage(urlString, cookiesToSend)

        override fun post(
            urlString: String,
            actionId: String,
            routerState: String,
            body: String,
            cookiesToSend: Map<String, String>,
            originUrl: String,
            accessToken: String
        ): RawHttpResult = executePostAction(
            urlString = urlString,
            actionId = actionId,
            routerState = routerState,
            body = body,
            cookiesToSend = cookiesToSend,
            originUrl = originUrl,
            accessToken = accessToken
        )
    }

    @Volatile
    internal var transport: CirkleHttpTransport = defaultTransport

    internal fun resetTransportForTests() {
        transport = defaultTransport
        pendingOtpSessions.clear()
        discoveredSendOtpActionByBase.clear()
        discoveredVerifyOtpActionByBase.clear()
        discoveredBalanceActionByBase.clear()
    }

    suspend fun sendOtp(
        rawMsisdn: String,
        baseUrl: String = DEFAULT_CIRKLE_BASE_URL
    ): CirkleApiResult<String> = withContext(Dispatchers.IO) {
        val local = CirkleBalanceParser.normalizeMsisdn(rawMsisdn)
            ?: return@withContext CirkleApiResult.Failure(
                "Enter a valid 11-digit Bangladesh mobile number (e.g. 01XXXXXXXXX)."
            )
        val cleanBase = CirkleBalanceParser.normalizeBaseUrl(baseUrl)
        val sessionCookies = LinkedHashMap<String, String>()
        var loginPageHtml = ""
        var activeOrigin = cleanBase
        var loginPageUrl = "$cleanBase$PATH_EN"

        when (val initRes = getPage(loginPageUrl, sessionCookies)) {
            is RawHttpResult.Success -> {
                OperatorCookieHelper.applySetCookieHeaders(initRes.rawCookies, sessionCookies)
                loginPageHtml = initRes.body
                if (initRes.finalUrl.isNotBlank()) {
                    loginPageUrl = initRes.finalUrl
                    activeOrigin = extractOrigin(initRes.finalUrl, cleanBase)
                }
            }
            is RawHttpResult.HttpError -> {
                val msg = extractErrorFromActionOrBody(
                    body = initRes.body,
                    code = initRes.code,
                    fallback = "Failed to open Cirkle login page (HTTP ${initRes.code})."
                )
                return@withContext CirkleApiResult.Failure(
                    message = msg,
                    httpCode = initRes.code
                )
            }
            is RawHttpResult.NetworkError -> {
                return@withContext CirkleApiResult.Failure(initRes.message)
            }
        }

        val payload = JsonArray().apply {
            add(JsonObject().apply { addProperty("msisdn", local) })
        }.toString()

        val initialActionId = discoveredSendOtpActionByBase[cleanBase] ?: SEND_OTP_ACTION
        var usedActionId = initialActionId
        var res = postAction(loginPageUrl, usedActionId, ROUTER_STATE_EN, payload, sessionCookies, activeOrigin)

        if (shouldRetryWithDiscoveredAction(res)) {
            val discovered = discoverActionFromPageAndChunks(
                pageHtml = loginPageHtml,
                pageUrl = loginPageUrl,
                baseOrigin = activeOrigin,
                cookies = sessionCookies,
                fallbackActionId = usedActionId,
                keywords = listOf("sendOtp", "requestOtp", "send_otp", "request_otp", "otp"),
                excludeIds = setOf(VERIFY_OTP_ACTION, GET_BALANCE_ACTION)
            )
            if (discovered != null && discovered != usedActionId) {
                usedActionId = discovered
                res = postAction(loginPageUrl, usedActionId, ROUTER_STATE_EN, payload, sessionCookies, activeOrigin)
                if (res is RawHttpResult.Success &&
                    CirkleBalanceParser.parseActionResponse(res.body, res.code) is CirkleActionParseResult.Success
                ) {
                    discoveredSendOtpActionByBase[cleanBase] = usedActionId
                } else if (shouldRetryWithDiscoveredAction(res)) {
                    discoveredSendOtpActionByBase.remove(cleanBase)
                }
            }
        }

        when (res) {
            is RawHttpResult.Success -> {
                OperatorCookieHelper.applySetCookieHeaders(res.rawCookies, sessionCookies)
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
                val fallback = if (res.code == 409) {
                    "Cirkle rejected the OTP request (HTTP 409 Conflict). If an OTP was already sent recently, wait a moment and try again; otherwise Cirkle may have updated its login flow."
                } else {
                    "Failed to send OTP (HTTP ${res.code})."
                }
                val msg = extractErrorFromActionOrBody(res.body, res.code, fallback)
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
        var cookieExpiryMs = 0L
        var verifyActionId = discoveredVerifyOtpActionByBase[cleanBase] ?: VERIFY_OTP_ACTION
        var verifyRes = postAction("$cleanBase$PATH_EN", verifyActionId, ROUTER_STATE_EN, verifyPayload, sessionCookies, cleanBase)

        if (shouldRetryWithDiscoveredAction(verifyRes)) {
            val discovered = discoverActionFromPageAndChunks(
                pageHtml = "",
                pageUrl = "$cleanBase$PATH_EN",
                baseOrigin = cleanBase,
                cookies = sessionCookies,
                fallbackActionId = verifyActionId,
                keywords = listOf("verifyOtp", "validateOtp", "verify_otp", "submitOtp"),
                excludeIds = setOf(SEND_OTP_ACTION, GET_BALANCE_ACTION, discoveredSendOtpActionByBase[cleanBase].orEmpty())
            )
            if (discovered != null && discovered != verifyActionId) {
                verifyActionId = discovered
                verifyRes = postAction("$cleanBase$PATH_EN", verifyActionId, ROUTER_STATE_EN, verifyPayload, sessionCookies, cleanBase)
                if (verifyRes is RawHttpResult.Success &&
                    CirkleBalanceParser.parseActionResponse(verifyRes.body, verifyRes.code) is CirkleActionParseResult.Success
                ) {
                    discoveredVerifyOtpActionByBase[cleanBase] = verifyActionId
                } else if (shouldRetryWithDiscoveredAction(verifyRes)) {
                    discoveredVerifyOtpActionByBase.remove(cleanBase)
                }
            }
        }

        when (verifyRes) {
            is RawHttpResult.Success -> {
                cookieExpiryMs = OperatorCookieHelper.combineEarliestExpiry(
                    cookieExpiryMs,
                    OperatorCookieHelper.applySetCookieHeaders(verifyRes.rawCookies, sessionCookies).earliestExpiryMs
                )
                when (val parsed = CirkleBalanceParser.parseActionResponse(verifyRes.body, verifyRes.code)) {
                    is CirkleActionParseResult.Success -> {
                        pendingOtpSessions.remove(local)
                        verifyMsg = CirkleBalanceParser.extractMessage(parsed.payload) ?: "Cirkle verified"
                    }
                    is CirkleActionParseResult.ActionError -> {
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

        var summary: CirkleBalanceSummary? = null
        when (
            val dash = fetchDashboardWithCookies(
                baseUrl = cleanBase,
                accessToken = "",
                sessionCookies = sessionCookies,
                allowTimeoutRetry = true,
                existingExpiryMs = cookieExpiryMs
            )
        ) {
            is CirkleApiResult.Success -> {
                summary = dash.data
                cookieExpiryMs = OperatorCookieHelper.combineEarliestExpiry(cookieExpiryMs, dash.sessionExpiresAtMs)
            }
            is CirkleApiResult.Failure -> {
                cookieExpiryMs = OperatorCookieHelper.combineEarliestExpiry(cookieExpiryMs, dash.sessionExpiresAtMs)
            }
        }

        val cookieHeader = formatCookieHeader(sessionCookies)
        CirkleApiResult.Success(
            data = CirkleAuthResult(
                normalizedMsisdn = local,
                accessToken = "",
                sessionCookie = cookieHeader,
                sessionExpiresAtMs = cookieExpiryMs,
                summary = summary,
                message = verifyMsg
            ),
            message = verifyMsg,
            updatedSessionCookie = cookieHeader,
            sessionExpiresAtMs = cookieExpiryMs
        )
    }

    suspend fun fetchDashboard(
        line: CirkleLineAccount,
        allowTimeoutRetry: Boolean = true
    ): CirkleApiResult<CirkleBalanceSummary> =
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
            fetchDashboardWithCookies(
                baseUrl = cleanBase,
                accessToken = cleanToken,
                sessionCookies = cookies,
                allowTimeoutRetry = allowTimeoutRetry,
                existingExpiryMs = line.sessionExpiresAtMs
            )
        }

    private suspend fun fetchDashboardWithCookies(
        baseUrl: String,
        accessToken: String,
        sessionCookies: MutableMap<String, String>,
        allowTimeoutRetry: Boolean,
        existingExpiryMs: Long = 0L
    ): CirkleApiResult<CirkleBalanceSummary> {
        val actionId = discoveredBalanceActionByBase[baseUrl] ?: GET_BALANCE_ACTION
        val firstRes = postDashboardActionWithRetry(
            baseUrl = baseUrl,
            actionId = actionId,
            sessionCookies = sessionCookies,
            accessToken = accessToken,
            allowTimeoutRetry = allowTimeoutRetry
        )

        var res = firstRes
        var retriedActionDiscovery = false

        if (shouldDiscoverNewActionId(res)) {
            val pageRes = getPage("$baseUrl$PATH_DASHBOARD", sessionCookies)
            if (pageRes is RawHttpResult.Success) {
                OperatorCookieHelper.applySetCookieHeaders(pageRes.rawCookies, sessionCookies)
                val discovered = OperatorCookieHelper.discoverActionIdFromHtml(pageRes.body, actionId)
                if (discovered != actionId) {
                    discoveredBalanceActionByBase[baseUrl] = discovered
                    retriedActionDiscovery = true
                    res = postAction(
                        urlString = "$baseUrl$PATH_DASHBOARD",
                        actionId = discovered,
                        routerState = ROUTER_STATE_DASHBOARD,
                        body = "[]",
                        cookiesToSend = sessionCookies,
                        originUrl = baseUrl,
                        accessToken = accessToken
                    )
                }
            }
        }

        return when (res) {
            is RawHttpResult.Success -> {
                val appliedExp = OperatorCookieHelper.applySetCookieHeaders(res.rawCookies, sessionCookies).earliestExpiryMs
                val finalExpiry = if (appliedExp > 0L) appliedExp else existingExpiryMs
                val updatedCookieHeader = formatCookieHeader(sessionCookies)
                when (val parsed = CirkleBalanceParser.parseActionResponse(res.body, res.code)) {
                    is CirkleActionParseResult.Success -> {
                        val obj = parsed.payload
                        val dataObj = obj.get("data")?.takeIf { it.isJsonObject }?.asJsonObject
                            ?: return CirkleApiResult.Failure(
                                message = "Cirkle returned no balance data.",
                                isUnauthorized = true,
                                httpCode = res.code,
                                updatedSessionCookie = updatedCookieHeader,
                                sessionExpiresAtMs = finalExpiry
                            )
                        val summary = CirkleBalanceParser.parseDashboardDataObject(
                            data = dataObj,
                            rawJson = obj.toString()
                        ) ?: return CirkleApiResult.Failure(
                            message = "Cirkle returned no balance data.",
                            httpCode = res.code,
                            updatedSessionCookie = updatedCookieHeader,
                            sessionExpiresAtMs = finalExpiry
                        )
                        CirkleApiResult.Success(
                            data = summary,
                            updatedSessionCookie = updatedCookieHeader,
                            sessionExpiresAtMs = finalExpiry
                        )
                    }
                    is CirkleActionParseResult.ActionError -> {
                        CirkleApiResult.Failure(
                            message = parsed.message,
                            isUnauthorized = looksLikeAuthError(parsed.message),
                            httpCode = res.code,
                            updatedSessionCookie = updatedCookieHeader,
                            sessionExpiresAtMs = finalExpiry
                        )
                    }
                    is CirkleActionParseResult.Unreadable -> {
                        if (retriedActionDiscovery) discoveredBalanceActionByBase.remove(baseUrl)
                        CirkleApiResult.Failure(
                            message = parsed.message,
                            isUnauthorized = false,
                            httpCode = res.code,
                            updatedSessionCookie = updatedCookieHeader,
                            sessionExpiresAtMs = finalExpiry
                        )
                    }
                }
            }
            is RawHttpResult.HttpError -> {
                val appliedExp = OperatorCookieHelper.applySetCookieHeaders(res.rawCookies, sessionCookies).earliestExpiryMs
                val finalExpiry = if (appliedExp > 0L) appliedExp else existingExpiryMs
                val updatedCookieHeader = formatCookieHeader(sessionCookies)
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
                    httpCode = res.code,
                    updatedSessionCookie = updatedCookieHeader,
                    sessionExpiresAtMs = finalExpiry
                )
            }
            is RawHttpResult.NetworkError -> CirkleApiResult.Failure(res.message)
        }
    }

    private suspend fun postDashboardActionWithRetry(
        baseUrl: String,
        actionId: String,
        sessionCookies: MutableMap<String, String>,
        accessToken: String,
        allowTimeoutRetry: Boolean
    ): RawHttpResult {
        val first = postAction(
            urlString = "$baseUrl$PATH_DASHBOARD",
            actionId = actionId,
            routerState = ROUTER_STATE_DASHBOARD,
            body = "[]",
            cookiesToSend = sessionCookies,
            originUrl = baseUrl,
            accessToken = accessToken
        )
        if (allowTimeoutRetry && first is RawHttpResult.NetworkError && first.isTimeout) {
            delay(500L)
            return postAction(
                urlString = "$baseUrl$PATH_DASHBOARD",
                actionId = actionId,
                routerState = ROUTER_STATE_DASHBOARD,
                body = "[]",
                cookiesToSend = sessionCookies,
                originUrl = baseUrl,
                accessToken = accessToken
            )
        }
        return first
    }

    private fun shouldDiscoverNewActionId(res: RawHttpResult): Boolean = when (res) {
        is RawHttpResult.Success -> CirkleBalanceParser.parseActionResponse(res.body, res.code) is CirkleActionParseResult.Unreadable
        is RawHttpResult.HttpError -> res.code == 400 || res.code == 404 || res.code == 409
        is RawHttpResult.NetworkError -> false
    }

    internal fun shouldRetryWithDiscoveredAction(res: RawHttpResult): Boolean {
        if (res is RawHttpResult.NetworkError) return false
        val headers = when (res) {
            is RawHttpResult.Success -> res.headers
            is RawHttpResult.HttpError -> res.headers
            is RawHttpResult.NetworkError -> emptyMap()
        }
        val actionNotFoundHeader = headers.entries.firstOrNull { (k, _) ->
            k.equals("x-nextjs-action-not-found", ignoreCase = true) ||
                k.equals("x-action-not-found", ignoreCase = true)
        }?.value?.trim().orEmpty()
        if (actionNotFoundHeader.isNotEmpty() &&
            !actionNotFoundHeader.equals("0", ignoreCase = true) &&
            !actionNotFoundHeader.equals("false", ignoreCase = true)
        ) {
            return true
        }

        val body = when (res) {
            is RawHttpResult.Success -> res.body
            is RawHttpResult.HttpError -> res.body
            is RawHttpResult.NetworkError -> ""
        }
        val code = when (res) {
            is RawHttpResult.Success -> res.code
            is RawHttpResult.HttpError -> res.code
            is RawHttpResult.NetworkError -> 0
        }

        val lowerBody = body.lowercase()
        val mentionsStaleAction = lowerBody.contains("server action") ||
            lowerBody.contains("action not found") ||
            lowerBody.contains("unrecognized action") ||
            lowerBody.contains("deployment skew")
        if (mentionsStaleAction) return true

        if (res is RawHttpResult.Success) {
            return CirkleBalanceParser.parseActionResponse(body, code) is CirkleActionParseResult.Unreadable
        }

        if (code in setOf(400, 404, 409)) {
            val parsed = CirkleBalanceParser.parseActionResponse(body, code)
            if (parsed is CirkleActionParseResult.ActionError) {
                return false
            }
            val extracted = CirkleBalanceParser.extractErrorMessage(body)?.lowercase().orEmpty()
            val isBackendConflict = listOf(
                "already sent",
                "please wait",
                "cooldown",
                "too many",
                "rate limit",
                "try again in",
                "blocked",
                "locked",
                "invalid number",
                "not a valid",
                "invalid mobile",
                "invalid otp",
                "expired otp",
                "incorrect otp"
            ).any { it in extracted }
            return !isBackendConflict
        }
        return false
    }

    private fun discoverActionFromPageAndChunks(
        pageHtml: String,
        pageUrl: String,
        baseOrigin: String,
        cookies: MutableMap<String, String>,
        fallbackActionId: String,
        keywords: List<String>,
        excludeIds: Set<String>
    ): String? {
        val htmlToScan = if (pageHtml.isNotBlank()) {
            pageHtml
        } else {
            val fetched = getPage(pageUrl, cookies)
            if (fetched is RawHttpResult.Success) {
                OperatorCookieHelper.applySetCookieHeaders(fetched.rawCookies, cookies)
                fetched.body
            } else {
                ""
            }
        }
        if (htmlToScan.isBlank()) return null

        OperatorCookieHelper.discoverActionIdFromSource(
            source = htmlToScan,
            fallbackActionId = fallbackActionId,
            keywords = keywords,
            excludeIds = excludeIds
        )?.let { return it }

        val chunkUrls = OperatorCookieHelper.extractNextScriptUrls(htmlToScan, baseOrigin, maxUrls = 6)
        for (chunkUrl in chunkUrls) {
            val chunkRes = getPage(chunkUrl, cookies)
            if (chunkRes is RawHttpResult.Success) {
                val found = OperatorCookieHelper.discoverActionIdFromSource(
                    source = chunkRes.body,
                    fallbackActionId = fallbackActionId,
                    keywords = keywords,
                    excludeIds = excludeIds
                )
                if (!found.isNullOrBlank()) return found
            }
        }
        return null
    }

    private fun extractOrigin(urlString: String, fallback: String): String =
        runCatching {
            val parsed = URL(urlString)
            val portPart = if (parsed.port != -1 && parsed.port != parsed.defaultPort) ":${parsed.port}" else ""
            "${parsed.protocol}://${parsed.host}$portPart"
        }.getOrDefault(fallback)

    private fun extractErrorFromActionOrBody(body: String, code: Int, fallback: String): String {
        return when (val parsed = CirkleBalanceParser.parseActionResponse(body, code)) {
            is CirkleActionParseResult.ActionError -> parsed.message
            is CirkleActionParseResult.Success -> CirkleBalanceParser.extractMessage(parsed.payload) ?: fallback
            is CirkleActionParseResult.Unreadable -> CirkleBalanceParser.extractErrorMessage(body) ?: fallback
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

    internal sealed interface RawHttpResult {
        data class Success(
            val code: Int,
            val body: String,
            val rawCookies: List<String>,
            val finalUrl: String = "",
            val headers: Map<String, String> = emptyMap()
        ) : RawHttpResult

        data class HttpError(
            val code: Int,
            val body: String,
            val rawCookies: List<String>,
            val finalUrl: String = "",
            val headers: Map<String, String> = emptyMap()
        ) : RawHttpResult

        data class NetworkError(val message: String, val isTimeout: Boolean = false) : RawHttpResult
    }

    private fun getPage(
        urlString: String,
        cookiesToSend: Map<String, String>
    ): RawHttpResult = transport.get(urlString, cookiesToSend)

    private fun postAction(
        urlString: String,
        actionId: String,
        routerState: String,
        body: String,
        cookiesToSend: Map<String, String>,
        originUrl: String,
        accessToken: String = ""
    ): RawHttpResult = transport.post(urlString, actionId, routerState, body, cookiesToSend, originUrl, accessToken)

    private fun executeGetPage(
        urlString: String,
        cookiesToSend: Map<String, String>
    ): RawHttpResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("User-Agent", OperatorCookieHelper.BROWSER_USER_AGENT)
                setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                setRequestProperty("Accept-Language", "en-US,en;q=0.6")
                if (cookiesToSend.isNotEmpty()) {
                    setRequestProperty("Cookie", formatCookieHeader(cookiesToSend))
                }
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
            }
            val code = conn.responseCode
            val cookies = OperatorCookieHelper.extractSetCookieHeaders(conn)
            val headers = extractFlatHeaders(conn)
            val finalUrl = conn.url?.toString().orEmpty()
            val body = OperatorCookieHelper.readResponseBody(conn, code)
            if (code in 200..299) {
                RawHttpResult.Success(code, body, cookies, finalUrl, headers)
            } else {
                RawHttpResult.HttpError(code, body, cookies, finalUrl, headers)
            }
        } catch (_: SocketTimeoutException) {
            try { conn?.disconnect() } catch (_: Exception) {}
            RawHttpResult.NetworkError(
                message = "Cirkle request timed out after ${TIMEOUT_MS / 1000} seconds.",
                isTimeout = true
            )
        } catch (e: Exception) {
            try { conn?.disconnect() } catch (_: Exception) {}
            RawHttpResult.NetworkError(e.message ?: "Network error connecting to Cirkle.")
        }
    }

    private fun executePostAction(
        urlString: String,
        actionId: String,
        routerState: String,
        body: String,
        cookiesToSend: Map<String, String>,
        originUrl: String,
        accessToken: String = ""
    ): RawHttpResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("User-Agent", OperatorCookieHelper.BROWSER_USER_AGENT)
                setRequestProperty("Origin", originUrl)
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
            val responseCookies = OperatorCookieHelper.extractSetCookieHeaders(conn)
            val headers = extractFlatHeaders(conn)
            val finalUrl = conn.url?.toString().orEmpty()
            val responseBody = OperatorCookieHelper.readResponseBody(conn, code)
            if (code in 200..299) {
                RawHttpResult.Success(code, responseBody, responseCookies, finalUrl, headers)
            } else {
                RawHttpResult.HttpError(code, responseBody, responseCookies, finalUrl, headers)
            }
        } catch (_: SocketTimeoutException) {
            try { conn?.disconnect() } catch (_: Exception) {}
            RawHttpResult.NetworkError(
                message = "Cirkle request timed out after ${TIMEOUT_MS / 1000} seconds.",
                isTimeout = true
            )
        } catch (e: Exception) {
            try { conn?.disconnect() } catch (_: Exception) {}
            RawHttpResult.NetworkError(e.message ?: "Network error connecting to Cirkle.")
        }
    }

    private fun extractFlatHeaders(conn: HttpURLConnection): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        conn.headerFields?.forEach { (name, values) ->
            if (!name.isNullOrBlank() && !values.isNullOrEmpty()) {
                map[name] = values.joinToString(", ")
            }
        }
        return map
    }

    private fun percentEncode(value: String): String =
        URLEncoder.encode(value, "UTF-8")
            .replace("+", "%20")
            .replace("%7E", "~")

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
}
