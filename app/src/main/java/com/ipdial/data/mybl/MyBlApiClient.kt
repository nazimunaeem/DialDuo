package com.ipdial.data.mybl

import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

object MyBlApiClient {

    const val BASE_URL = "https://myblapi.banglalink.net/api/v1"
    const val BALANCE_DETAILS_URL = "$BASE_URL/balance/details/all"
    const val TIMEOUT_MS = 30_000

    private val OTP_REQUEST_PATHS = listOf(
        "/send-otp",
        "/user/send-otp",
        "/otp/send",
        "/auth/send-otp",
        "/login/send-otp"
    )

    private val OTP_LOGIN_PATHS = listOf(
        "/otp-login",
        "/verify-otp",
        "/user/otp-login",
        "/otp/verify",
        "/auth/otp-login",
        "/login"
    )

    private val PASSWORD_LOGIN_PATHS = listOf(
        "/login",
        "/user/login",
        "/auth/login",
        "/password-login"
    )

    suspend fun fetchAllBalanceDetails(accessToken: String): MyBlApiResult<MyBlBalanceSummary> =
        withContext(Dispatchers.IO) {
            val cleanToken = accessToken.trim()
                .removePrefix("Bearer ")
                .removePrefix("bearer ")
                .trim()
            if (cleanToken.isBlank()) {
                return@withContext MyBlApiResult.Failure(
                    message = "Please sign in with your Banglalink number first.",
                    isUnauthorized = true
                )
            }

            var conn: HttpURLConnection? = null
            try {
                conn = (URL(BALANCE_DETAILS_URL).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("platform", "android")
                    setRequestProperty("Authorization", "Bearer $cleanToken")
                    connectTimeout = TIMEOUT_MS
                    readTimeout = TIMEOUT_MS
                }

                val code = conn.responseCode
                val body = readResponseBody(conn, code)

                if (code == 401 || code == 403) {
                    val serverMsg = MyBlBalanceParser.extractMessage(body)
                    return@withContext MyBlApiResult.Failure(
                        message = serverMsg ?: "Session expired or unauthorized. Please log in again.",
                        isUnauthorized = true,
                        httpCode = code
                    )
                }

                if (code !in 200..299) {
                    val serverMsg = MyBlBalanceParser.extractMessage(body)
                    return@withContext MyBlApiResult.Failure(
                        message = serverMsg ?: "Unable to fetch Banglalink balance (HTTP $code).",
                        httpCode = code
                    )
                }

                val parsed = MyBlBalanceParser.parseBalanceDetails(body)
                    ?: return@withContext MyBlApiResult.Failure(
                        message = MyBlBalanceParser.extractMessage(body)
                            ?: "No balance details were returned by MyBL.",
                        httpCode = code
                    )

                MyBlApiResult.Success(parsed)
            } catch (_: SocketTimeoutException) {
                MyBlApiResult.Failure("Request timed out after 30 seconds. Check your connection and retry.")
            } catch (e: Exception) {
                MyBlApiResult.Failure(e.message ?: "Network error while fetching Banglalink balance.")
            } finally {
                try { conn?.disconnect() } catch (_: Exception) {}
            }
        }

    suspend fun sendOtp(rawMsisdn: String): MyBlApiResult<String> = withContext(Dispatchers.IO) {
        val local = MyBlBalanceParser.normalizeBanglalinkMsisdn(rawMsisdn)
            ?: return@withContext MyBlApiResult.Failure("Enter a valid 11-digit Banglalink number (e.g. 019XXXXXXXX).")
        val intl = MyBlBalanceParser.toInternationalMsisdn(local)

        val body = JsonObject().apply {
            addProperty("msisdn", local)
            addProperty("mobile", local)
            addProperty("phone", intl)
        }

        var lastFailure: MyBlApiResult.Failure? = null
        for (path in OTP_REQUEST_PATHS) {
            val res = postJson("$BASE_URL$path", body)
            when (res) {
                is HttpRawResult.Success -> {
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

        lastFailure ?: MyBlApiResult.Failure("Unable to request OTP from MyBL right now.")
    }

    suspend fun loginWithOtp(rawMsisdn: String, otp: String): MyBlApiResult<MyBlAuthTokens> =
        withContext(Dispatchers.IO) {
            val local = MyBlBalanceParser.normalizeBanglalinkMsisdn(rawMsisdn)
                ?: return@withContext MyBlApiResult.Failure("Enter a valid 11-digit Banglalink number.")
            val cleanOtp = otp.trim()
            if (cleanOtp.length < 4) {
                return@withContext MyBlApiResult.Failure("Enter the OTP code sent to your mobile number.")
            }

            val body = JsonObject().apply {
                addProperty("msisdn", local)
                addProperty("mobile", local)
                addProperty("otp", cleanOtp)
                addProperty("code", cleanOtp)
            }

            executeAuthPost(
                paths = OTP_LOGIN_PATHS,
                body = body,
                fallbackMsisdn = local,
                defaultError = "Invalid OTP or login failed."
            )
        }

    suspend fun loginWithPassword(rawMsisdn: String, password: String): MyBlApiResult<MyBlAuthTokens> =
        withContext(Dispatchers.IO) {
            val local = MyBlBalanceParser.normalizeBanglalinkMsisdn(rawMsisdn)
                ?: return@withContext MyBlApiResult.Failure("Enter a valid 11-digit Banglalink number.")
            if (password.isBlank()) {
                return@withContext MyBlApiResult.Failure("Enter your MyBL password.")
            }

            val body = JsonObject().apply {
                addProperty("msisdn", local)
                addProperty("mobile", local)
                addProperty("username", local)
                addProperty("password", password)
            }

            executeAuthPost(
                paths = PASSWORD_LOGIN_PATHS,
                body = body,
                fallbackMsisdn = local,
                defaultError = "Invalid mobile number or password."
            )
        }

    private fun executeAuthPost(
        paths: List<String>,
        body: JsonObject,
        fallbackMsisdn: String,
        defaultError: String
    ): MyBlApiResult<MyBlAuthTokens> {
        var lastFailure: MyBlApiResult.Failure? = null
        for (path in paths) {
            when (val res = postJson("$BASE_URL$path", body)) {
                is HttpRawResult.Success -> {
                    val tokens = MyBlBalanceParser.extractAuthTokens(res.body, fallbackMsisdn)
                    if (tokens != null) {
                        return MyBlApiResult.Success(tokens, tokens.message)
                    }
                    val serverMsg = MyBlBalanceParser.extractMessage(res.body)
                    return MyBlApiResult.Failure(
                        message = serverMsg ?: defaultError,
                        httpCode = res.code
                    )
                }
                is HttpRawResult.Error -> {
                    val serverMsg = MyBlBalanceParser.extractMessage(res.body)
                    lastFailure = MyBlApiResult.Failure(
                        message = serverMsg ?: "$defaultError (HTTP ${res.code})",
                        isUnauthorized = res.code == 401 || res.code == 403,
                        httpCode = res.code
                    )
                    if (res.code !in setOf(404, 405)) {
                        return lastFailure
                    }
                }
                is HttpRawResult.NetworkError -> {
                    return MyBlApiResult.Failure(res.message)
                }
            }
        }
        return lastFailure ?: MyBlApiResult.Failure(defaultError)
    }

    private sealed interface HttpRawResult {
        data class Success(val code: Int, val body: String) : HttpRawResult
        data class Error(val code: Int, val body: String) : HttpRawResult
        data class NetworkError(val message: String) : HttpRawResult
    }

    private fun postJson(urlString: String, payload: JsonObject): HttpRawResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("platform", "android")
                doOutput = true
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
            }
            conn.outputStream.use { os ->
                os.write(payload.toString().toByteArray(Charsets.UTF_8))
            }
            val code = conn.responseCode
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

    private fun readResponseBody(conn: HttpURLConnection, code: Int): String {
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        return stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
    }
}
