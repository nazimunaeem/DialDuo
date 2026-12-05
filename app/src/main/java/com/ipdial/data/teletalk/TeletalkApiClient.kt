package com.ipdial.data.teletalk

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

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
            ?: return@withContext TeletalkApiResult.Failure("Enter a valid Teletalk mobile number (e.g. 015XXXXXXXX).")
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
                message = "Unable to load Teletalk login page (HTTP ${loginSuccess.code}).",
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
        val postHeaders = mapOf(
            "Referer" to loginSuccess.finalUrl,
            "Origin" to DEFAULT_TELETALK_BASE_URL,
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
                message = "Login submission failed (HTTP ${postResponse.code}).",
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
                message = "Dashboard request failed (HTTP ${dashResponse.code}).",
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

        var summary = TeletalkHtmlParser.parseDashboard(dashResponse.body)
        var warning: String? = null

        // Step 3b: Refresh live main balance via JS backend endpoint
        val apiRes = executeWithRedirects(
            method = "POST",
            startUrl = BALANCE_API_URL,
            cookies = cookies,
            extraHeaders = mapOf("Referer" to dashResponse.finalUrl),
            postBody = ""
        )
        when (apiRes) {
            is HttpFetchResult.HttpResponse -> {
                if (apiRes.code in 200..299) {
                    val apiBalance = TeletalkHtmlParser.parseApiBalanceText(apiRes.body)
                    if (apiBalance.isNotBlank()) {
                        summary = summary.copy(mainBalance = apiBalance)
                    }
                } else {
                    warning = "Main balance endpoint returned HTTP ${apiRes.code}."
                }
            }
            is HttpFetchResult.NetworkError -> {
                warning = "Could not refresh live main balance: ${apiRes.message}"
            }
        }

        return TeletalkApiResult.Success(
            data = TeletalkAuthResult(
                normalizedMsisdn = normalizedMsisdn,
                sessionCookie = formatCookieHeader(cookies),
                summary = summary,
                warningMessage = warning
            )
        )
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

        for (hop in 0..MAX_REDIRECTS) {
            var conn: HttpURLConnection? = null
            try {
                val url = URL(currentUrl)
                conn = (url.openConnection() as HttpURLConnection).apply {
                    if (this is HttpsURLConnection) {
                        sslSocketFactory = compatTlsSocketFactory
                    }
                    instanceFollowRedirects = false
                    requestMethod = currentMethod
                    connectTimeout = TIMEOUT_MS
                    readTimeout = TIMEOUT_MS
                    setRequestProperty("User-Agent", USER_AGENT)
                    setRequestProperty("Accept-Language", "en-US,en;q=0.9")
                    if (cookies.isNotEmpty()) {
                        setRequestProperty("Cookie", formatCookieHeader(cookies))
                    }
                    for ((k, v) in extraHeaders) {
                        setRequestProperty(k, v)
                    }
                    if (currentMethod == "POST") {
                        doOutput = true
                    }
                }

                if (currentMethod == "POST") {
                    val bytes = (currentBody ?: "").toByteArray(Charsets.UTF_8)
                    conn.outputStream.use { os ->
                        os.write(bytes)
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
                    currentUrl = URI(currentUrl).resolve(location).toString()
                    if (code != 307 && code != 308 && currentMethod == "POST") {
                        currentMethod = "GET"
                        currentBody = null
                    }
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

    private fun extractCookiesInto(conn: HttpURLConnection, target: MutableMap<String, String>) {
        val headerFields = conn.headerFields ?: return
        for ((name, values) in headerFields) {
            if (name != null && name.equals("Set-Cookie", ignoreCase = true)) {
                for (rawCookie in values) {
                    val pair = rawCookie.substringBefore(";").trim()
                    val eqIdx = pair.indexOf('=')
                    if (eqIdx > 0) {
                        val k = pair.substring(0, eqIdx).trim()
                        val v = pair.substring(eqIdx + 1).trim()
                        if (k.isNotEmpty()) {
                            target[k] = v
                        }
                    }
                }
            }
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

    /**
     * Wraps the platform's trusted default SSLSocketFactory to enable all supported
     * TLS protocols and cipher suites cleanly (matching the Python TLSAdapter's
     * handshake/cipher compatibility without disabling certificate validation).
     */
    private val compatTlsSocketFactory: SSLSocketFactory by lazy {
        val delegate = HttpsURLConnection.getDefaultSSLSocketFactory()
        object : SSLSocketFactory() {
            override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites
            override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites

            @Throws(IOException::class)
            override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket =
                enableTlsCompat(delegate.createSocket(s, host, port, autoClose))

            @Throws(IOException::class)
            override fun createSocket(host: String, port: Int): Socket =
                enableTlsCompat(delegate.createSocket(host, port))

            @Throws(IOException::class)
            override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
                enableTlsCompat(delegate.createSocket(host, port, localHost, localPort))

            @Throws(IOException::class)
            override fun createSocket(host: InetAddress, port: Int): Socket =
                enableTlsCompat(delegate.createSocket(host, port))

            @Throws(IOException::class)
            override fun createSocket(
                address: InetAddress,
                port: Int,
                localAddress: InetAddress,
                localPort: Int
            ): Socket = enableTlsCompat(delegate.createSocket(address, port, localAddress, localPort))

            private fun enableTlsCompat(socket: Socket): Socket {
                if (socket is SSLSocket) {
                    val protocols = socket.supportedProtocols.filter {
                        it.startsWith("TLS", ignoreCase = true)
                    }
                    if (protocols.isNotEmpty()) {
                        socket.enabledProtocols = protocols.toTypedArray()
                    }
                    val ciphers = socket.supportedCipherSuites
                    if (ciphers.isNotEmpty()) {
                        socket.enabledCipherSuites = ciphers
                    }
                }
                return socket
            }
        }
    }
}
