package com.ipdial.data.teletalk

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

object TeletalkApiClient {

    const val TIMEOUT_MS = 15_000
    private const val MAX_REDIRECTS = 8

    private const val LOGIN_URL = "$DEFAULT_TELETALK_BASE_URL/en/login"
    private const val DASHBOARD_URL = "$DEFAULT_TELETALK_BASE_URL/en/e-selfcare"
    private const val BALANCE_API_URL = "$DEFAULT_TELETALK_BASE_URL/api/e-selfcare/get-balance"

    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    suspend fun loginAndFetch(
        rawMsisdn: String,
        password: String
    ): TeletalkApiResult<TeletalkAuthResult> = withContext(Dispatchers.IO) {
        val localMsisdn = TeletalkHtmlParser.normalizeMsisdn(rawMsisdn)
            ?: return@withContext TeletalkApiResult.Failure("Enter a valid 11-digit mobile number (e.g. 01XXXXXXXXX).")
        if (password.isBlank()) {
            return@withContext TeletalkApiResult.Failure("Teletalk password is required.")
        }

        val cookies = LinkedHashMap<String, String>()

        // Step 1: Load login page and extract form & CSRF token
        val loginPage = executeWithRedirects(
            method = "GET",
            startUrl = LOGIN_URL,
            cookies = cookies
        )
        if (loginPage is HttpFetchResult.NetworkError) {
            return@withContext TeletalkApiResult.Failure("Connection failed: ${loginPage.message}")
        }
        val loginSuccess = loginPage as HttpFetchResult.HttpResponse
        if (loginSuccess.code !in 200..299) {
            return@withContext TeletalkApiResult.Failure(
                message = formatHttpError("Unable to load Teletalk login page", loginSuccess),
                httpCode = loginSuccess.code
            )
        }

        val form = TeletalkHtmlParser.extractLoginForm(loginSuccess.body, loginSuccess.finalUrl)
            ?: return@withContext TeletalkApiResult.Failure("Could not find the Teletalk login form.")

        val payload = LinkedHashMap(form.inputs)
        payload["mobile"] = localMsisdn
        payload["password"] = password
        if (!payload.containsKey("_handler")) {
            payload["_handler"] = "onHandleLogin"
        }

        val csrfToken = payload["_token"].orEmpty()
        if (csrfToken.isBlank()) {
            return@withContext TeletalkApiResult.Failure("Could not find dynamic verification tokens.")
        }

        // Step 2: Submit login form
        val formBody = encodeFormUrlEncoded(payload)
        val loginOrigin = runCatching {
            val u = URI(loginSuccess.finalUrl)
            if (!u.scheme.isNullOrBlank() && !u.authority.isNullOrBlank()) {
                "${u.scheme}://${u.authority}"
            } else {
                DEFAULT_TELETALK_BASE_URL
            }
        }.getOrDefault(DEFAULT_TELETALK_BASE_URL)
        val postHeaders = mapOf(
            "Referer" to loginSuccess.finalUrl,
            "Origin" to loginOrigin,
            "Content-Type" to "application/x-www-form-urlencoded"
        )

        val postResult = executeWithRedirects(
            method = "POST",
            startUrl = form.actionUrl,
            cookies = cookies,
            extraHeaders = postHeaders,
            postBody = formBody
        )
        if (postResult is HttpFetchResult.NetworkError) {
            return@withContext TeletalkApiResult.Failure("Login submission failed: ${postResult.message}")
        }
        val postResponse = postResult as HttpFetchResult.HttpResponse
        if (postResponse.code !in 200..299) {
            return@withContext TeletalkApiResult.Failure(
                message = formatHttpError("Login submission failed", postResponse),
                isUnauthorized = postResponse.code == 401 || postResponse.code == 403,
                httpCode = postResponse.code
            )
        }

        if (postResponse.finalUrl.lowercase(Locale.US).contains("/login") ||
            TeletalkHtmlParser.hasLoginForm(postResponse.body)
        ) {
            val errorText = TeletalkHtmlParser.extractErrorText(postResponse.body)
            return@withContext TeletalkApiResult.Failure(
                message = if (errorText.isNotBlank()) {
                    "Login failed: $errorText"
                } else {
                    "Login failed. Check the mobile number and password."
                },
                isUnauthorized = true,
                httpCode = postResponse.code
            )
        }

        if (postResponse.finalUrl.contains("/e-selfcare", ignoreCase = true) &&
            TeletalkHtmlParser.hasDashboardTabs(postResponse.body)
        ) {
            return@withContext parseDashboardAndFetchLiveBalance(
                normalizedMsisdn = localMsisdn,
                dashResponse = postResponse,
                cookies = cookies
            )
        }

        val targetDashboard = if (postResponse.finalUrl.contains("/e-selfcare", ignoreCase = true)) {
            postResponse.finalUrl
        } else {
            DASHBOARD_URL
        }

        fetchDashboardWithCookies(
            normalizedMsisdn = localMsisdn,
            targetDashboardUrl = targetDashboard,
            cookies = cookies
        )
    }

    suspend fun refreshLine(line: TeletalkLineAccount): TeletalkApiResult<TeletalkAuthResult> =
        withContext(Dispatchers.IO) {
            val normalized = TeletalkHtmlParser.normalizeMsisdn(line.msisdn) ?: line.msisdn.trim()
            if (line.sessionCookie.isNotBlank()) {
                val cookies = parseCookieHeader(line.sessionCookie)
                val cachedSessionResult = fetchDashboardWithCookies(
                    normalizedMsisdn = normalized,
                    targetDashboardUrl = DASHBOARD_URL,
                    cookies = cookies
                )
                if (cachedSessionResult is TeletalkApiResult.Success) {
                    return@withContext cachedSessionResult
                }
                if (cachedSessionResult is TeletalkApiResult.Failure &&
                    !cachedSessionResult.isUnauthorized &&
                    line.password.isBlank()
                ) {
                    return@withContext cachedSessionResult
                }
            }

            if (line.password.isNotBlank()) {
                return@withContext loginAndFetch(normalized, line.password)
            }

            TeletalkApiResult.Failure(
                message = "Session expired. Please sign in to Teletalk again.",
                isUnauthorized = true
            )
        }

    private fun fetchDashboardWithCookies(
        normalizedMsisdn: String,
        targetDashboardUrl: String,
        cookies: LinkedHashMap<String, String>
    ): TeletalkApiResult<TeletalkAuthResult> {
        // Step 3: Fetch e-Selfcare dashboard HTML
        val dashResult = executeWithRedirects(
            method = "GET",
            startUrl = targetDashboardUrl,
            cookies = cookies
        )
        if (dashResult is HttpFetchResult.NetworkError) {
            return TeletalkApiResult.Failure("Dashboard request failed: ${dashResult.message}")
        }
        val dashResponse = dashResult as HttpFetchResult.HttpResponse
        if (dashResponse.code !in 200..299) {
            val unauth = dashResponse.code == 401 || dashResponse.code == 403
            return TeletalkApiResult.Failure(
                message = formatHttpError("Dashboard request failed", dashResponse),
                isUnauthorized = unauth,
                httpCode = dashResponse.code
            )
        }

        if (dashResponse.finalUrl.lowercase(Locale.US).contains("/login") ||
            TeletalkHtmlParser.hasLoginForm(dashResponse.body)
        ) {
            val errorText = TeletalkHtmlParser.extractErrorText(dashResponse.body)
            return TeletalkApiResult.Failure(
                message = if (errorText.isNotBlank()) {
                    "Session is not authenticated: $errorText"
                } else {
                    "Session is not authenticated. The site returned its login page."
                },
                isUnauthorized = true,
                httpCode = dashResponse.code
            )
        }

        if (!TeletalkHtmlParser.hasDashboardTabs(dashResponse.body)) {
            val title = TeletalkHtmlParser.extractPageTitle(dashResponse.body)
            return TeletalkApiResult.Failure(
                message = "Unexpected response from Teletalk self-care (HTTP ${dashResponse.code}, page: $title).",
                httpCode = dashResponse.code
            )
        }

        return parseDashboardAndFetchLiveBalance(
            normalizedMsisdn = normalizedMsisdn,
            dashResponse = dashResponse,
            cookies = cookies
        )
    }

    private fun parseDashboardAndFetchLiveBalance(
        normalizedMsisdn: String,
        dashResponse: HttpFetchResult.HttpResponse,
        cookies: LinkedHashMap<String, String>
    ): TeletalkApiResult<TeletalkAuthResult> {
        var summary = TeletalkHtmlParser.parseDashboard(dashResponse.body)
        // Step 3b: Refresh live main balance via JS backend endpoint (best-effort)
        val dashOrigin = runCatching {
            val u = URI(dashResponse.finalUrl)
            if (!u.scheme.isNullOrBlank() && !u.authority.isNullOrBlank()) {
                "${u.scheme}://${u.authority}"
            } else {
                DEFAULT_TELETALK_BASE_URL
            }
        }.getOrDefault(DEFAULT_TELETALK_BASE_URL)
        val apiHeaders = LinkedHashMap<String, String>().apply {
            put("Referer", dashResponse.finalUrl)
            put("Origin", dashOrigin)
            put("X-Requested-With", "XMLHttpRequest")
            cookies["XSRF-TOKEN"]?.takeIf { it.isNotBlank() }?.let { raw ->
                val decoded = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
                put("X-XSRF-TOKEN", decoded)
            }
        }
        val apiRes = executeWithRedirects(
            method = "POST",
            startUrl = BALANCE_API_URL,
            cookies = cookies,
            extraHeaders = apiHeaders,
            postBody = ""
        )
        if (apiRes is HttpFetchResult.HttpResponse && apiRes.code in 200..299) {
            val apiBalance = TeletalkHtmlParser.parseApiBalanceText(apiRes.body)
            if (apiBalance.isNotBlank() &&
                !apiBalance.equals("TK", ignoreCase = true) &&
                apiBalance.length <= 40
            ) {
                summary = summary.copy(mainBalance = apiBalance)
            }
        }

        return TeletalkApiResult.Success(
            data = TeletalkAuthResult(
                normalizedMsisdn = normalizedMsisdn,
                sessionCookie = formatCookieHeader(cookies),
                summary = summary,
                warningMessage = null
            )
        )
    }

    private fun formatHttpError(prefix: String, response: HttpFetchResult.HttpResponse): String {
        val detail = TeletalkHtmlParser.extractErrorText(response.body)
            .ifBlank {
                TeletalkHtmlParser.extractPageTitle(response.body)
                    .takeIf { it != "No page title" }
                    .orEmpty()
            }
        val suffix = if (detail.isNotBlank()) " — $detail" else ""
        return "$prefix (HTTP ${response.code}$suffix)."
    }

    private sealed interface HttpFetchResult {
        data class HttpResponse(
            val code: Int,
            val finalUrl: String,
            val body: String
        ) : HttpFetchResult

        data class NetworkError(val message: String) : HttpFetchResult
    }

    private fun executeWithRedirects(
        method: String,
        startUrl: String,
        cookies: LinkedHashMap<String, String>,
        extraHeaders: Map<String, String> = emptyMap(),
        postBody: String? = null
    ): HttpFetchResult {
        var currentUrl = startUrl
        var currentMethod = method
        var currentBody = postBody
        var currentHeaders = LinkedHashMap(extraHeaders)

        for (hop in 0..MAX_REDIRECTS) {
            var conn: HttpURLConnection? = null
            try {
                val url = URL(currentUrl)
                val bodyBytes = if (currentMethod == "POST") {
                    (currentBody ?: "").toByteArray(Charsets.UTF_8)
                } else {
                    null
                }
                conn = (url.openConnection() as HttpURLConnection).apply {
                    if (this is HttpsURLConnection) {
                        sslSocketFactory = TeletalkTlsSupport.sslSocketFactory
                    }
                    instanceFollowRedirects = false
                    requestMethod = currentMethod
                    connectTimeout = TIMEOUT_MS
                    readTimeout = TIMEOUT_MS
                    setRequestProperty("User-Agent", USER_AGENT)
                    setRequestProperty("Accept", "*/*")
                    setRequestProperty("Accept-Language", "en-US,en;q=0.9")
                    if (cookies.isNotEmpty()) {
                        setRequestProperty("Cookie", formatCookieHeader(cookies))
                    }
                    for ((k, v) in currentHeaders) {
                        setRequestProperty(k, v)
                    }
                    if (bodyBytes != null) {
                        doOutput = true
                        setFixedLengthStreamingMode(bodyBytes.size)
                    }
                }

                if (bodyBytes != null) {
                    conn.outputStream.use { os ->
                        os.write(bodyBytes)
                    }
                }

                val code = conn.responseCode
                extractCookiesInto(conn, cookies)

                if (code in setOf(301, 302, 303, 307, 308)) {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (location.isNullOrBlank()) {
                        return HttpFetchResult.HttpResponse(code, currentUrl, "")
                    }
                    val nextUrl = URI(currentUrl).resolve(location).toString()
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
                    continue
                }

                val body = readBody(conn, code)
                return HttpFetchResult.HttpResponse(code, currentUrl, body)
            } catch (_: SocketTimeoutException) {
                return HttpFetchResult.NetworkError("Teletalk request timed out after 15 seconds.")
            } catch (e: Exception) {
                return HttpFetchResult.NetworkError(e.message ?: "Network error connecting to Teletalk.")
            } finally {
                try { conn?.disconnect() } catch (_: Exception) {}
            }
        }
        return HttpFetchResult.NetworkError("Too many redirects from Teletalk.")
    }

    private fun encodeFormUrlEncoded(fields: Map<String, String>): String =
        fields.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }

    internal fun extractCookiesInto(conn: HttpURLConnection, target: MutableMap<String, String>) {
        val headerFields = conn.headerFields ?: return
        for ((name, values) in headerFields) {
            if (name != null && name.equals("Set-Cookie", ignoreCase = true)) {
                for (rawCookie in values) {
                    applySetCookieHeader(rawCookie, target)
                }
            }
        }
    }

    internal fun applySetCookieHeader(rawCookie: String, target: MutableMap<String, String>) {
        val segments = rawCookie.split(";")
        val pair = segments.firstOrNull()?.trim().orEmpty()
        val eqIdx = pair.indexOf('=')
        if (eqIdx <= 0) return

        val k = pair.substring(0, eqIdx).trim()
        val v = pair.substring(eqIdx + 1).trim()
        if (k.isEmpty()) return

        val isDeletedOrExpired = v.equals("deleted", ignoreCase = true) ||
            segments.drop(1).any { attr ->
                val trimmed = attr.trim()
                if (trimmed.startsWith("Max-Age=", ignoreCase = true)) {
                    val maxAge = trimmed.substringAfter("=", "").trim().toLongOrNull()
                    maxAge == null || maxAge <= 0L
                } else {
                    trimmed.startsWith("Expires=", ignoreCase = true) && trimmed.contains("1970")
                }
            }

        if (isDeletedOrExpired) {
            target.remove(k)
        } else {
            target[k] = v
        }
    }

    private fun parseCookieHeader(cookieHeader: String): LinkedHashMap<String, String> {
        val map = LinkedHashMap<String, String>()
        cookieHeader.split(";").forEach { part ->
            val trimmed = part.trim()
            val eqIdx = trimmed.indexOf('=')
            if (eqIdx > 0) {
                val k = trimmed.substring(0, eqIdx).trim()
                val v = trimmed.substring(eqIdx + 1).trim()
                if (k.isNotEmpty()) map[k] = v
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
