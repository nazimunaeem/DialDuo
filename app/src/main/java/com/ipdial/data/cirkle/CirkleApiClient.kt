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

    private const val CHECK_NUMBER_ACTION = "40f5d7b77ba989a60f5067e4497f145a321f940169"
    private const val SEND_OTP_ACTION = "400f1ccdc796f5df018533a21ceab7bda7adcc1d6d"
    private const val VERIFY_OTP_ACTION = "7f4ff382c15c0353202d1aec5bccbba7d851de2595"
    private const val GET_BALANCE_ACTION = "7fc528431644cd94a8263237f6040a1bdcca3423e9"
    private const val LAYOUT_ACTION = "6051fafb02c7496ae0de2298b0dee6df02666be1fe"

    private const val PATH_EN = "/en"
    private const val PATH_ACCOUNT_DETAILS = "/en/account-details"
    private const val PATH_DASHBOARD = "/en/dashboard"
    private const val PATH_AUTH_SESSION = "/api/auth/session"

    private const val ACCESS_TOKEN_REFRESH_LEAD_MS = 5 * 60_000L

    private const val ROUTER_STATE_EN =
        """["",{"children":[["locale","en","d",null],{"children":["__PAGE__",{},null,null,0]},null,null,0]},null,null,16]"""
    private const val ROUTER_STATE_DASHBOARD =
        """["",{"children":[["locale","en","d",null],{"children":["dashboard",{"children":["__PAGE__",{},null,null,0]},null,null,0]},null,null,0]},null,null,16]"""

    private const val MAX_VERIFY_ACTION_RETRIES = 4
    private const val MAX_SCAN_CHUNKS = 16
    private const val MAX_NESTED_CHUNKS = 6

    private val VERIFY_OTP_KEYWORDS = listOf(
        "verifyOtp", "validateOtp", "verify_otp", "submitOtp",
        "confirmOtp", "checkOtp", "otpVerify", "verifyCode",
        "verifyLogin", "loginWithOtp", "otpLogin", "verify", "signIn"
    )

    private data class PendingOtpSession(
        val reference: String,
        val cookies: Map<String, String>,
        val loginPageUrl: String = "",
        val originUrl: String = "",
        val loginPageHtml: String = ""
    )

    private val pendingOtpSessions = ConcurrentHashMap<String, PendingOtpSession>()
    private val discoveredSendOtpActionByBase = ConcurrentHashMap<String, String>()
    private val discoveredVerifyOtpActionByBase = ConcurrentHashMap<String, String>()
    private val discoveredBalanceActionByBase = ConcurrentHashMap<String, String>()

    internal interface CirkleHttpTransport {
        fun get(urlString: String, cookiesToSend: Map<String, String>): RawHttpResult
        fun getSession(
            urlString: String,
            cookiesToSend: Map<String, String>,
            refererUrl: String
        ): RawHttpResult = get(urlString, cookiesToSend)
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

        override fun getSession(
            urlString: String,
            cookiesToSend: Map<String, String>,
            refererUrl: String
        ): RawHttpResult = executeGetJson(urlString, cookiesToSend, refererUrl)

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
                excludeIds = setOf(CHECK_NUMBER_ACTION, VERIFY_OTP_ACTION, GET_BALANCE_ACTION, LAYOUT_ACTION)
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
                            cookies = LinkedHashMap(sessionCookies),
                            loginPageUrl = loginPageUrl,
                            originUrl = activeOrigin,
                            loginPageHtml = loginPageHtml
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
        val verifyUrl = pending.loginPageUrl.ifBlank { "$cleanBase$PATH_EN" }
        val verifyOrigin = pending.originUrl.ifBlank { cleanBase }
        var verifyActionId = discoveredVerifyOtpActionByBase[cleanBase] ?: VERIFY_OTP_ACTION
        var verifyRes = postAction(verifyUrl, verifyActionId, ROUTER_STATE_EN, verifyPayload, sessionCookies, verifyOrigin)

        if (shouldRetryWithDiscoveredAction(verifyRes)) {
            if (discoveredVerifyOtpActionByBase[cleanBase] == verifyActionId) {
                discoveredVerifyOtpActionByBase.remove(cleanBase)
            }
            val excludeIds = setOf(
                verifyActionId,
                CHECK_NUMBER_ACTION,
                SEND_OTP_ACTION,
                GET_BALANCE_ACTION,
                LAYOUT_ACTION,
                discoveredSendOtpActionByBase[cleanBase].orEmpty(),
                discoveredBalanceActionByBase[cleanBase].orEmpty()
            ).filter { it.isNotBlank() }.toSet()
            val candidates = discoverActionCandidatesFromPageAndChunks(
                pageHtml = "",
                fallbackHtml = pending.loginPageHtml,
                pageUrl = verifyUrl,
                baseOrigin = verifyOrigin,
                cookies = sessionCookies,
                fallbackActionId = verifyActionId,
                keywords = VERIFY_OTP_KEYWORDS,
                excludeIds = excludeIds,
                maxCandidates = MAX_VERIFY_ACTION_RETRIES
            )
            for (candidate in candidates) {
                verifyActionId = candidate
                verifyRes = postAction(verifyUrl, verifyActionId, ROUTER_STATE_EN, verifyPayload, sessionCookies, verifyOrigin)
                if (verifyRes is RawHttpResult.Success &&
                    CirkleBalanceParser.parseActionResponse(verifyRes.body, verifyRes.code) is CirkleActionParseResult.Success
                ) {
                    discoveredVerifyOtpActionByBase[cleanBase] = verifyActionId
                    break
                }
                if (!shouldRetryWithDiscoveredAction(verifyRes)) {
                    break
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

        val sessionSnapshot = fetchAuthSession(
            baseUrl = cleanBase,
            sessionCookies = sessionCookies,
            currentAccessToken = "",
            currentRefreshToken = "",
            currentExpiryMs = cookieExpiryMs
        )
        var activeAccessToken = sessionSnapshot.accessToken
        var activeRefreshToken = sessionSnapshot.refreshToken
        if (sessionSnapshot.sessionExpiresAtMs > 0L) {
            cookieExpiryMs = sessionSnapshot.sessionExpiresAtMs
        }

        var summary: CirkleBalanceSummary? = null
        when (
            val dash = fetchDashboardWithCookies(
                baseUrl = cleanBase,
                initialAccessToken = activeAccessToken,
                initialRefreshToken = activeRefreshToken,
                sessionCookies = sessionCookies,
                allowTimeoutRetry = true,
                existingExpiryMs = cookieExpiryMs,
                sessionAlreadyRefreshed = activeAccessToken.isNotBlank() || activeRefreshToken.isNotBlank()
            )
        ) {
            is CirkleApiResult.Success -> {
                summary = dash.data
                activeAccessToken = dash.updatedAccessToken.ifBlank { activeAccessToken }
                activeRefreshToken = dash.updatedRefreshToken.ifBlank { activeRefreshToken }
                cookieExpiryMs = mergeSessionExpiry(cookieExpiryMs, dash.sessionExpiresAtMs)
            }
            is CirkleApiResult.Failure -> {
                activeAccessToken = dash.updatedAccessToken.ifBlank { activeAccessToken }
                activeRefreshToken = dash.updatedRefreshToken.ifBlank { activeRefreshToken }
                cookieExpiryMs = mergeSessionExpiry(cookieExpiryMs, dash.sessionExpiresAtMs)
            }
        }

        val cookieHeader = formatCookieHeader(sessionCookies)
        CirkleApiResult.Success(
            data = CirkleAuthResult(
                normalizedMsisdn = local,
                accessToken = activeAccessToken,
                refreshToken = activeRefreshToken,
                sessionCookie = cookieHeader,
                sessionExpiresAtMs = cookieExpiryMs,
                summary = summary,
                message = verifyMsg
            ),
            message = verifyMsg,
            updatedSessionCookie = cookieHeader,
            updatedAccessToken = activeAccessToken,
            updatedRefreshToken = activeRefreshToken,
            sessionExpiresAtMs = cookieExpiryMs
        )
    }

    suspend fun checkNumber(
        rawMsisdn: String,
        baseUrl: String = DEFAULT_CIRKLE_BASE_URL
    ): CirkleApiResult<String> = withContext(Dispatchers.IO) {
        val local = CirkleBalanceParser.normalizeMsisdn(rawMsisdn)
            ?: return@withContext CirkleApiResult.Failure(
                "Enter a valid 11-digit Bangladesh mobile number (e.g. 01XXXXXXXXX)."
            )
        val cleanBase = CirkleBalanceParser.normalizeBaseUrl(baseUrl)
        val payload = JsonArray().apply {
            add(JsonObject().apply { addProperty("msisdn", local) })
        }.toString()
        when (
            val res = postAction(
                urlString = "$cleanBase$PATH_EN",
                actionId = CHECK_NUMBER_ACTION,
                routerState = ROUTER_STATE_EN,
                body = payload,
                cookiesToSend = emptyMap(),
                originUrl = cleanBase
            )
        ) {
            is RawHttpResult.Success -> {
                when (val parsed = CirkleBalanceParser.parseActionResponse(res.body, res.code)) {
                    is CirkleActionParseResult.Success -> {
                        val msg = CirkleBalanceParser.extractMessage(parsed.payload) ?: "Valid number"
                        CirkleApiResult.Success(local, msg)
                    }
                    is CirkleActionParseResult.ActionError -> CirkleApiResult.Failure(parsed.message)
                    is CirkleActionParseResult.Unreadable -> CirkleApiResult.Failure(parsed.message, httpCode = res.code)
                }
            }
            is RawHttpResult.HttpError -> {
                val msg = extractErrorFromActionOrBody(res.body, res.code, "Number validation failed (HTTP ${res.code}).")
                CirkleApiResult.Failure(message = msg, httpCode = res.code)
            }
            is RawHttpResult.NetworkError -> CirkleApiResult.Failure(res.message)
        }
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
            val cleanRefreshToken = line.refreshToken.trim()
            val cleanCookie = line.sessionCookie.trim()

            if (cleanCookie.isBlank() && cleanToken.isBlank() && cleanRefreshToken.isBlank()) {
                return@withContext CirkleApiResult.Failure(
                    message = "One-time OTP verification required to reload live Cirkle balance.",
                    isUnauthorized = true
                )
            }

            val cookies = parseCookieHeader(cleanCookie)
            fetchDashboardWithCookies(
                baseUrl = cleanBase,
                initialAccessToken = cleanToken,
                initialRefreshToken = cleanRefreshToken,
                sessionCookies = cookies,
                allowTimeoutRetry = allowTimeoutRetry,
                existingExpiryMs = line.sessionExpiresAtMs,
                sessionAlreadyRefreshed = false
            )
        }

    private suspend fun fetchDashboardWithCookies(
        baseUrl: String,
        initialAccessToken: String,
        initialRefreshToken: String,
        sessionCookies: MutableMap<String, String>,
        allowTimeoutRetry: Boolean,
        existingExpiryMs: Long = 0L,
        sessionAlreadyRefreshed: Boolean = false
    ): CirkleApiResult<CirkleBalanceSummary> {
        var activeAccessToken = initialAccessToken
        var activeRefreshToken = initialRefreshToken
        var activeExpiryMs = existingExpiryMs
        var refreshedSessionThisCall = sessionAlreadyRefreshed

        if (!refreshedSessionThisCall && sessionCookies.isNotEmpty() && shouldProactivelyRefreshSession(activeAccessToken)) {
            val snap = fetchAuthSession(
                baseUrl = baseUrl,
                sessionCookies = sessionCookies,
                currentAccessToken = activeAccessToken,
                currentRefreshToken = activeRefreshToken,
                currentExpiryMs = activeExpiryMs
            )
            activeAccessToken = snap.accessToken
            activeRefreshToken = snap.refreshToken
            if (snap.sessionExpiresAtMs > 0L) {
                activeExpiryMs = snap.sessionExpiresAtMs
            }
            refreshedSessionThisCall = true
        }

        val actionId = discoveredBalanceActionByBase[baseUrl] ?: GET_BALANCE_ACTION
        var usedActionId = actionId
        var res = postDashboardActionWithRetry(
            baseUrl = baseUrl,
            actionId = usedActionId,
            sessionCookies = sessionCookies,
            accessToken = activeAccessToken,
            allowTimeoutRetry = allowTimeoutRetry
        )

        var retriedActionDiscovery = false
        if (shouldDiscoverNewActionId(res)) {
            val excludeIds = setOf(
                CHECK_NUMBER_ACTION,
                SEND_OTP_ACTION,
                VERIFY_OTP_ACTION,
                LAYOUT_ACTION,
                discoveredSendOtpActionByBase[baseUrl].orEmpty(),
                discoveredVerifyOtpActionByBase[baseUrl].orEmpty()
            ).filter { it.isNotBlank() }.toSet()
            val discovered = discoverActionFromPageAndChunks(
                pageHtml = "",
                pageUrl = "$baseUrl$PATH_DASHBOARD",
                baseOrigin = baseUrl,
                cookies = sessionCookies,
                fallbackActionId = usedActionId,
                keywords = listOf("getBalance", "getDashboard", "dashboard", "balance", "subscriber", "accountSummary"),
                excludeIds = excludeIds
            )
            if (discovered != null && discovered != usedActionId) {
                usedActionId = discovered
                retriedActionDiscovery = true
                res = postAction(
                    urlString = "$baseUrl$PATH_DASHBOARD",
                    actionId = usedActionId,
                    routerState = ROUTER_STATE_DASHBOARD,
                    body = "[]",
                    cookiesToSend = sessionCookies,
                    originUrl = baseUrl,
                    accessToken = activeAccessToken
                )
                if (res is RawHttpResult.Success) {
                    val parsedRetry = CirkleBalanceParser.parseActionResponse(res.body, res.code)
                    if (parsedRetry is CirkleActionParseResult.Success &&
                        parsedRetry.payload.get("data")?.isJsonObject == true
                    ) {
                        discoveredBalanceActionByBase[baseUrl] = usedActionId
                    } else if (parsedRetry is CirkleActionParseResult.Unreadable) {
                        discoveredBalanceActionByBase.remove(baseUrl)
                    }
                }
            }
        }

        if (isAuthFailureResult(res) && !refreshedSessionThisCall && sessionCookies.isNotEmpty()) {
            val snap = fetchAuthSession(
                baseUrl = baseUrl,
                sessionCookies = sessionCookies,
                currentAccessToken = activeAccessToken,
                currentRefreshToken = activeRefreshToken,
                currentExpiryMs = activeExpiryMs
            )
            activeAccessToken = snap.accessToken
            activeRefreshToken = snap.refreshToken
            if (snap.sessionExpiresAtMs > 0L) {
                activeExpiryMs = snap.sessionExpiresAtMs
            }
            refreshedSessionThisCall = true
            res = postAction(
                urlString = "$baseUrl$PATH_DASHBOARD",
                actionId = usedActionId,
                routerState = ROUTER_STATE_DASHBOARD,
                body = "[]",
                cookiesToSend = sessionCookies,
                originUrl = baseUrl,
                accessToken = activeAccessToken
            )
        }

        return when (res) {
            is RawHttpResult.Success -> {
                val appliedExp = OperatorCookieHelper.applySetCookieHeaders(res.rawCookies, sessionCookies).earliestExpiryMs
                val finalExpiry = mergeSessionExpiry(activeExpiryMs, appliedExp)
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
                                updatedAccessToken = activeAccessToken,
                                updatedRefreshToken = activeRefreshToken,
                                sessionExpiresAtMs = finalExpiry
                            )
                        val summary = CirkleBalanceParser.parseDashboardDataObject(
                            data = dataObj,
                            rawJson = obj.toString()
                        ) ?: return CirkleApiResult.Failure(
                            message = "Cirkle returned no balance data.",
                            httpCode = res.code,
                            updatedSessionCookie = updatedCookieHeader,
                            updatedAccessToken = activeAccessToken,
                            updatedRefreshToken = activeRefreshToken,
                            sessionExpiresAtMs = finalExpiry
                        )
                        CirkleApiResult.Success(
                            data = summary,
                            updatedSessionCookie = updatedCookieHeader,
                            updatedAccessToken = activeAccessToken,
                            updatedRefreshToken = activeRefreshToken,
                            sessionExpiresAtMs = finalExpiry
                        )
                    }
                    is CirkleActionParseResult.ActionError -> {
                        CirkleApiResult.Failure(
                            message = parsed.message,
                            isUnauthorized = looksLikeAuthError(parsed.message),
                            httpCode = res.code,
                            updatedSessionCookie = updatedCookieHeader,
                            updatedAccessToken = activeAccessToken,
                            updatedRefreshToken = activeRefreshToken,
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
                            updatedAccessToken = activeAccessToken,
                            updatedRefreshToken = activeRefreshToken,
                            sessionExpiresAtMs = finalExpiry
                        )
                    }
                }
            }
            is RawHttpResult.HttpError -> {
                val appliedExp = OperatorCookieHelper.applySetCookieHeaders(res.rawCookies, sessionCookies).earliestExpiryMs
                val finalExpiry = mergeSessionExpiry(activeExpiryMs, appliedExp)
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
                    updatedAccessToken = activeAccessToken,
                    updatedRefreshToken = activeRefreshToken,
                    sessionExpiresAtMs = finalExpiry
                )
            }
            is RawHttpResult.NetworkError -> CirkleApiResult.Failure(
                message = res.message,
                updatedSessionCookie = formatCookieHeader(sessionCookies),
                updatedAccessToken = activeAccessToken,
                updatedRefreshToken = activeRefreshToken,
                sessionExpiresAtMs = activeExpiryMs
            )
        }
    }

    private fun fetchAuthSession(
        baseUrl: String,
        sessionCookies: MutableMap<String, String>,
        currentAccessToken: String,
        currentRefreshToken: String,
        currentExpiryMs: Long
    ): CirkleSessionSnapshot {
        val res = transport.getSession(
            urlString = "$baseUrl$PATH_AUTH_SESSION",
            cookiesToSend = sessionCookies,
            refererUrl = "$baseUrl$PATH_ACCOUNT_DETAILS"
        )
        if (res !is RawHttpResult.Success) {
            if (res is RawHttpResult.HttpError) {
                val appliedExp = OperatorCookieHelper.applySetCookieHeaders(res.rawCookies, sessionCookies).earliestExpiryMs
                return CirkleSessionSnapshot(
                    accessToken = currentAccessToken,
                    refreshToken = currentRefreshToken,
                    sessionExpiresAtMs = mergeSessionExpiry(currentExpiryMs, appliedExp)
                )
            }
            return CirkleSessionSnapshot(
                accessToken = currentAccessToken,
                refreshToken = currentRefreshToken,
                sessionExpiresAtMs = currentExpiryMs
            )
        }
        val cookieAppliedExp = OperatorCookieHelper.applySetCookieHeaders(res.rawCookies, sessionCookies).earliestExpiryMs
        val parsed = CirkleBalanceParser.parseAuthSessionResponse(res.body)
        val mergedAccessToken = parsed?.accessToken?.ifBlank { currentAccessToken } ?: currentAccessToken
        val mergedRefreshToken = parsed?.refreshToken?.ifBlank { currentRefreshToken } ?: currentRefreshToken
        val parsedExpiryMs = parsed?.sessionExpiresAtMs ?: 0L
        val mergedExpiry = when {
            parsedExpiryMs > 0L -> parsedExpiryMs
            cookieAppliedExp > 0L -> mergeSessionExpiry(currentExpiryMs, cookieAppliedExp)
            else -> currentExpiryMs
        }
        return CirkleSessionSnapshot(
            accessToken = mergedAccessToken,
            refreshToken = mergedRefreshToken,
            sessionExpiresAtMs = mergedExpiry,
            name = parsed?.name.orEmpty(),
            msisdn = parsed?.msisdn.orEmpty(),
            operator = parsed?.operator.orEmpty()
        )
    }

    private fun shouldProactivelyRefreshSession(
        accessToken: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (accessToken.isBlank()) return true
        val jwtExp = OperatorCookieHelper.decodeJwtExpiryMs(accessToken)
        return jwtExp in 1L..(nowMs + ACCESS_TOKEN_REFRESH_LEAD_MS)
    }

    private fun mergeSessionExpiry(existingExpiryMs: Long, candidateExpiryMs: Long): Long = when {
        candidateExpiryMs <= 0L -> existingExpiryMs
        existingExpiryMs <= 0L -> candidateExpiryMs
        candidateExpiryMs > existingExpiryMs -> candidateExpiryMs
        else -> existingExpiryMs
    }

    private fun isAuthFailureResult(res: RawHttpResult): Boolean = when (res) {
        is RawHttpResult.HttpError -> {
            if (res.code == 401 || res.code == 403) {
                true
            } else {
                val msg = extractErrorFromActionOrBody(res.body, res.code, "")
                msg.isNotBlank() && looksLikeAuthError(msg)
            }
        }
        is RawHttpResult.Success -> {
            when (val parsed = CirkleBalanceParser.parseActionResponse(res.body, res.code)) {
                is CirkleActionParseResult.ActionError -> looksLikeAuthError(parsed.message)
                is CirkleActionParseResult.Success -> parsed.payload.get("data")?.isJsonObject != true
                is CirkleActionParseResult.Unreadable -> false
            }
        }
        is RawHttpResult.NetworkError -> false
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
            lowerBody.contains("action unavailable") ||
            lowerBody.contains("action not found") ||
            lowerBody.contains("unrecognized action") ||
            lowerBody.contains("invalid server action") ||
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
    ): String? = discoverActionCandidatesFromPageAndChunks(
        pageHtml = pageHtml,
        fallbackHtml = "",
        pageUrl = pageUrl,
        baseOrigin = baseOrigin,
        cookies = cookies,
        fallbackActionId = fallbackActionId,
        keywords = keywords,
        excludeIds = excludeIds,
        maxCandidates = 1
    ).firstOrNull()

    private fun discoverActionCandidatesFromPageAndChunks(
        pageHtml: String,
        fallbackHtml: String,
        pageUrl: String,
        baseOrigin: String,
        cookies: MutableMap<String, String>,
        fallbackActionId: String,
        keywords: List<String>,
        excludeIds: Set<String>,
        maxCandidates: Int
    ): List<String> {
        val htmlToScan = if (pageHtml.isNotBlank()) {
            pageHtml
        } else {
            val fetched = getPage(pageUrl, cookies)
            if (fetched is RawHttpResult.Success) {
                OperatorCookieHelper.applySetCookieHeaders(fetched.rawCookies, cookies)
                fetched.body.ifBlank { fallbackHtml }
            } else {
                fallbackHtml
            }
        }
        if (htmlToScan.isBlank()) return emptyList()

        val exactCandidates = LinkedHashSet<String>()
        val proximityCandidates = LinkedHashSet<String>()
        val fallbackCandidates = LinkedHashSet<String>()
        val scannedUrls = LinkedHashSet<String>()

        fun collectFromSource(source: String) {
            OperatorCookieHelper.discoverActionCandidatesFromSource(
                source = source,
                fallbackActionId = fallbackActionId,
                keywords = keywords,
                excludeIds = excludeIds,
                includeUnmatched = false,
                exactBindingOnly = true
            ).forEach { exactCandidates.add(it) }
            if (exactCandidates.size < maxCandidates) {
                OperatorCookieHelper.discoverActionCandidatesFromSource(
                    source = source,
                    fallbackActionId = fallbackActionId,
                    keywords = keywords,
                    excludeIds = excludeIds,
                    includeUnmatched = false
                ).filter { it !in exactCandidates }.forEach { proximityCandidates.add(it) }
                OperatorCookieHelper.discoverActionCandidatesFromSource(
                    source = source,
                    fallbackActionId = fallbackActionId,
                    keywords = keywords,
                    excludeIds = excludeIds,
                    includeUnmatched = true
                ).filter { it !in exactCandidates && it !in proximityCandidates }
                    .forEach { fallbackCandidates.add(it) }
            }
        }

        collectFromSource(htmlToScan)

        val nestedChunkPool = LinkedHashSet<String>()
        val chunkUrls = OperatorCookieHelper.extractNextScriptUrls(
            html = htmlToScan,
            pageBaseUrl = baseOrigin,
            maxUrls = MAX_SCAN_CHUNKS,
            includeInlineChunkPaths = true
        )

        fun scanChunkList(urls: List<String>, collectNested: Boolean) {
            for (chunkUrl in urls) {
                if (!scannedUrls.add(chunkUrl)) continue
                val chunkRes = getPage(chunkUrl, cookies)
                if (chunkRes !is RawHttpResult.Success) continue
                collectFromSource(chunkRes.body)
                if (collectNested && nestedChunkPool.size < MAX_NESTED_CHUNKS * 2) {
                    OperatorCookieHelper.extractNextScriptUrls(
                        html = chunkRes.body,
                        pageBaseUrl = baseOrigin,
                        maxUrls = MAX_NESTED_CHUNKS,
                        includeInlineChunkPaths = true
                    ).filter { it !in scannedUrls }.forEach { nestedChunkPool.add(it) }
                }
                if (exactCandidates.size >= maxCandidates) return
            }
        }

        if (exactCandidates.size < maxCandidates) {
            scanChunkList(chunkUrls, collectNested = true)
        }
        if (exactCandidates.size < maxCandidates && nestedChunkPool.isNotEmpty()) {
            scanChunkList(nestedChunkPool.take(MAX_NESTED_CHUNKS), collectNested = false)
        }

        val combined = LinkedHashSet<String>(
            exactCandidates.size + proximityCandidates.size + fallbackCandidates.size
        )
        combined.addAll(exactCandidates)
        combined.addAll(proximityCandidates)
        combined.addAll(fallbackCandidates)
        return combined.take(maxCandidates)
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

    private fun executeGetJson(
        urlString: String,
        cookiesToSend: Map<String, String>,
        refererUrl: String
    ): RawHttpResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("User-Agent", OperatorCookieHelper.BROWSER_USER_AGENT)
                setRequestProperty("Accept", "*/*")
                setRequestProperty("Accept-Language", "en-US,en;q=0.6")
                setRequestProperty("Content-Type", "application/json")
                if (refererUrl.isNotBlank()) {
                    setRequestProperty("Referer", refererUrl)
                }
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
