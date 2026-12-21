package com.ipdial.data.truename

import android.content.Context
import android.net.Uri
import android.os.Build
import com.ipdial.BuildConfig
import com.ipdial.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

sealed interface TrueNameOtpSendResult {
    data class Sent(
        val requestId: String,
        val method: String,
        val parsedPhoneNumber: String,
        val message: String
    ) : TrueNameOtpSendResult

    data class AlreadyLoggedIn(val installationId: String) : TrueNameOtpSendResult
    data class Failure(val message: String) : TrueNameOtpSendResult
}

sealed interface TrueNameOtpVerifyResult {
    data class Verified(val installationId: String) : TrueNameOtpVerifyResult
    data class Failure(val message: String) : TrueNameOtpVerifyResult
}

sealed interface TrueNameApiLookupResult {
    data class Success(val entry: TrueNameEntry) : TrueNameApiLookupResult
    data class NotFound(val message: String) : TrueNameApiLookupResult
    data class Unauthorized(val message: String) : TrueNameApiLookupResult
    data class Failure(val message: String) : TrueNameApiLookupResult
}

class TrueNameApiClient(
    private val context: Context,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()
) {
    private val appContext = context.applicationContext

    fun hasValidClientSecret(): Boolean {
        val secret = BuildConfig.TRUECALLER_CLIENT_SECRET.trim()
        return secret.isNotEmpty() && secret != CLIENT_SECRET_PLACEHOLDER
    }

    suspend fun requestOtp(
        nationalDigits: String,
        dialingCode: Int,
        countryIso: String
    ): TrueNameOtpSendResult = withContext(Dispatchers.IO) {
        val secret = BuildConfig.TRUECALLER_CLIENT_SECRET.trim()
        if (secret.isEmpty() || secret == CLIENT_SECRET_PLACEHOLDER) {
            return@withContext TrueNameOtpSendResult.Failure(
                "TRUECALLER_CLIENT_SECRET is not configured in build secrets."
            )
        }
        if (!TrueNameUtils.isInternetAvailable(appContext)) {
            return@withContext TrueNameOtpSendResult.Failure("No internet connection.")
        }

        runCatching {
            val appObj = JSONObject()
                .put("buildVersion", 5)
                .put("majorVersion", 11)
                .put("minorVersion", 7)
                .put("store", "GOOGLE_PLAY")

            val deviceObj = JSONObject()
                .put("deviceId", TrueNameUtils.getDeviceId(appContext))
                .put("language", "en")
                .put("manufacturer", Build.MANUFACTURER)
                .put("model", Build.MODEL)
                .put("osName", "Android")
                .put("osVersion", "10")
                .put("mobileServices", JSONArray().put("GMS"))

            val installationDetails = JSONObject()
                .put("app", appObj)
                .put("device", deviceObj)
                .put("language", "en")

            val payload = JSONObject()
                .put("countryCode", countryIso.uppercase())
                .put("dialingCode", dialingCode)
                .put("installationDetails", installationDetails)
                .put("phoneNumber", nationalDigits)
                .put("region", "region-2")
                .put("sequenceNo", 2)

            val request = Request.Builder()
                .url(SEND_OTP_URL)
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .addHeader("content-type", "application/json; charset=UTF-8")
                .addHeader("accept-encoding", "gzip")
                .addHeader("user-agent", ONBOARDING_USER_AGENT)
                .addHeader("clientsecret", secret)
                .build()

            client.newCall(request).execute().use { response ->
                val text = decodeBody(response.body?.bytes())
                if (!response.isSuccessful) {
                    return@withContext TrueNameOtpSendResult.Failure("HTTP ${response.code} - $text")
                }
                val json = JSONObject(text)
                if (!json.has("status")) {
                    return@withContext TrueNameOtpSendResult.Failure("Unexpected response: $text")
                }
                when (val status = json.getInt("status")) {
                    1, 9 -> TrueNameOtpSendResult.Sent(
                        requestId = json.getString("requestId"),
                        method = json.optString("method", ""),
                        parsedPhoneNumber = json.optString("parsedPhoneNumber", ""),
                        message = json.optString("message", "")
                    )
                    3 -> {
                        val installId = json.optString("installationId", "")
                        if (installId.isNotBlank()) {
                            TrueNameOtpSendResult.AlreadyLoggedIn(installId)
                        } else {
                            TrueNameOtpSendResult.Failure("Missing installation ID in response.")
                        }
                    }
                    5, 6 -> TrueNameOtpSendResult.Failure(
                        json.optString("message", "Too many requests. Try again in 1 hour.")
                    )
                    else -> TrueNameOtpSendResult.Failure(
                        json.optString("message", "Unexpected status $status")
                    )
                }
            }
        }.getOrElse { err ->
            TrueNameOtpSendResult.Failure(err.message ?: "Failed to send OTP.")
        }
    }

    suspend fun verifyOtp(
        otp: String,
        requestId: String,
        nationalDigits: String,
        dialingCode: Int,
        countryIso: String
    ): TrueNameOtpVerifyResult = withContext(Dispatchers.IO) {
        val secret = BuildConfig.TRUECALLER_CLIENT_SECRET.trim()
        if (secret.isEmpty() || secret == CLIENT_SECRET_PLACEHOLDER) {
            return@withContext TrueNameOtpVerifyResult.Failure(
                "TRUECALLER_CLIENT_SECRET is not configured in build secrets."
            )
        }
        if (!TrueNameUtils.isInternetAvailable(appContext)) {
            return@withContext TrueNameOtpVerifyResult.Failure("No internet connection.")
        }

        val payload = JSONObject()
            .put("token", otp.trim())
            .put("requestId", requestId)
            .put("phoneNumber", nationalDigits)
            .put("dialingCode", dialingCode)
            .put("countryCode", countryIso.uppercase())

        runCatching {
            val (code, text) = postOnboardingJson(VERIFY_OTP_URL, payload, secret)
            if (code !in 200..299) {
                return@withContext TrueNameOtpVerifyResult.Failure("HTTP $code - $text")
            }
            val json = JSONObject(text)
            if (!json.has("status")) {
                return@withContext TrueNameOtpVerifyResult.Failure("Unexpected response: $text")
            }
            when (val status = json.getInt("status")) {
                2 -> {
                    if (json.optBoolean("suspended", false)) {
                        TrueNameOtpVerifyResult.Failure("Your Truecaller account has been suspended.")
                    } else {
                        val installId = json.optString("installationId", "")
                        if (installId.isNotBlank()) {
                            TrueNameOtpVerifyResult.Verified(installId)
                        } else {
                            TrueNameOtpVerifyResult.Failure("Installation ID missing in response.")
                        }
                    }
                }
                11, 40101 -> TrueNameOtpVerifyResult.Failure("Invalid OTP code.")
                7 -> TrueNameOtpVerifyResult.Failure("OTP retries limit exceeded.")
                17 -> {
                    val (completeCode, completeText) = postOnboardingJson(COMPLETE_ONBOARDING_URL, payload, secret)
                    if (completeCode !in 200..299) {
                        TrueNameOtpVerifyResult.Failure("Onboarding completion failed (HTTP $completeCode).")
                    } else {
                        val completeObj = JSONObject(completeText)
                        val installId = completeObj.optString("installationId", "")
                        if (installId.isNotBlank()) {
                            TrueNameOtpVerifyResult.Verified(installId)
                        } else {
                            TrueNameOtpVerifyResult.Failure("Failed completing signup.")
                        }
                    }
                }
                else -> TrueNameOtpVerifyResult.Failure(
                    json.optString("message", "Verification failed (status $status).")
                )
            }
        }.getOrElse { err ->
            TrueNameOtpVerifyResult.Failure(err.message ?: "Verification failed.")
        }
    }

    suspend fun lookupNumber(
        rawHandle: String,
        apiKey: String,
        countryIso: String
    ): TrueNameApiLookupResult = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext TrueNameApiLookupResult.Unauthorized("Not signed in to TrueName.")
        }
        val phoneNumber = TrueNameUtils.extractNumberFromSipOrSim(rawHandle)
        if (!TrueNameUtils.isLookupablePhoneNumber(phoneNumber)) {
            return@withContext TrueNameApiLookupResult.Failure("Enter a valid phone number.")
        }
        if (!TrueNameUtils.isInternetAvailable(appContext)) {
            return@withContext TrueNameApiLookupResult.Failure("No internet connection.")
        }

        val url = "$SEARCH_URL?q=${Uri.encode(phoneNumber)}" +
            "&countryCode=${Uri.encode(countryIso.uppercase())}" +
            "&type=4&locAddr=&encoding=json"

        val userAgent = runCatching {
            appContext.getString(R.string.truecaller_user_agent)
        }.getOrDefault(DEFAULT_SEARCH_USER_AGENT)
            .trim()
            .ifBlank { DEFAULT_SEARCH_USER_AGENT }

        runCatching {
            var response = executeSearchCall(url, apiKey, userAgent)
            if (response.code == HTTP_UPGRADE_REQUIRED && !userAgent.equals(FALLBACK_SEARCH_USER_AGENT, ignoreCase = true)) {
                response = executeSearchCall(url, apiKey, FALLBACK_SEARCH_USER_AGENT)
            }

            when (response.code) {
                401 -> return@withContext TrueNameApiLookupResult.Unauthorized("Session expired. Sign in again with OTP.")
                429 -> return@withContext TrueNameApiLookupResult.Failure("Too many Truecaller lookups. Try again later.")
            }
            if (!response.isSuccessful) {
                return@withContext TrueNameApiLookupResult.Failure(
                    formatSearchErrorMessage(response.code, response.bodyText)
                )
            }
            if (response.bodyText.isBlank()) {
                return@withContext TrueNameApiLookupResult.Failure("Empty response from server.")
            }
            parseSearchResponse(response.bodyText, rawHandle, phoneNumber, countryIso)
        }.getOrElse { err ->
            TrueNameApiLookupResult.Failure(err.message ?: "Lookup failed.")
        }
    }

    private data class RawSearchResponse(
        val code: Int,
        val isSuccessful: Boolean,
        val bodyText: String
    )

    private fun executeSearchCall(
        url: String,
        apiKey: String,
        userAgent: String
    ): RawSearchResponse {
        val request = Request.Builder()
            .url(url)
            .addHeader("accept", "application/json")
            .addHeader("authorization", "Bearer $apiKey")
            .addHeader("accept-encoding", "gzip")
            .addHeader("user-agent", userAgent)
            .build()

        client.newCall(request).execute().use { response ->
            val bytes = response.body?.bytes()
            val text = if (bytes == null || bytes.isEmpty()) {
                ""
            } else if (TrueNameUtils.isGzipEncoded(bytes)) {
                TrueNameUtils.decompressGzip(bytes)
            } else {
                String(bytes, StandardCharsets.UTF_8)
            }
            return RawSearchResponse(
                code = response.code,
                isSuccessful = response.isSuccessful,
                bodyText = text
            )
        }
    }

    private fun postOnboardingJson(url: String, payload: JSONObject, secret: String): Pair<Int, String> {
        val request = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .addHeader("content-type", "application/json; charset=UTF-8")
            .addHeader("accept-encoding", "gzip")
            .addHeader("user-agent", ONBOARDING_USER_AGENT)
            .addHeader("clientsecret", secret)
            .build()

        client.newCall(request).execute().use { response ->
            val text = decodeBody(response.body?.bytes())
            return response.code to text
        }
    }

    private fun decodeBody(bytes: ByteArray?): String {
        if (bytes == null || bytes.isEmpty()) return "No response body"
        return if (TrueNameUtils.isGzipEncoded(bytes)) {
            TrueNameUtils.decompressGzip(bytes)
        } else {
            String(bytes, StandardCharsets.UTF_8)
        }
    }

    companion object {
        private const val CLIENT_SECRET_PLACEHOLDER = "your_truecaller_client_secret_here"
        private const val SEND_OTP_URL = "https://account-asia-south1.truecaller.com/v2/sendOnboardingOtp"
        private const val VERIFY_OTP_URL = "https://account-asia-south1.truecaller.com/v1/verifyOnboardingOtp"
        private const val COMPLETE_ONBOARDING_URL = "https://account-noneu.truecaller.com/v1/completeOnboarding"
        private const val SEARCH_URL = "https://search5-noneu.truecaller.com/v2/search"
        private const val ONBOARDING_USER_AGENT = "Truecaller/11.75.5 (Android;10)"
        internal const val DEFAULT_SEARCH_USER_AGENT = "Truecaller/26.48.6 (Android;15)"
        internal const val FALLBACK_SEARCH_USER_AGENT = "Truecaller/26.51.5 (Android;16)"
        internal const val HTTP_UPGRADE_REQUIRED = 426
        private val JSON_MEDIA_TYPE = "application/json; charset=UTF-8".toMediaType()

        internal fun formatSearchErrorMessage(code: Int, bodyText: String): String {
            val detail = extractErrorDetail(bodyText)
            if (code == HTTP_UPGRADE_REQUIRED) {
                return if (detail.isNotBlank()) {
                    "Truecaller rejected this client version (HTTP 426): $detail"
                } else {
                    "Truecaller requires a newer client/session (HTTP 426). Try signing out and signing in again with OTP."
                }
            }
            return if (detail.isNotBlank()) "HTTP $code - $detail" else "HTTP $code"
        }

        private fun extractErrorDetail(bodyText: String): String {
            val trimmed = bodyText.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("<")) return ""
            val fromJson = runCatching {
                val obj = com.google.gson.JsonParser.parseString(trimmed).asJsonObject
                listOf("message", "error", "detail", "title").firstNotNullOfOrNull { key ->
                    obj.get(key)
                        ?.takeIf { it.isJsonPrimitive }
                        ?.asString
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                }
            }.getOrNull()
            if (!fromJson.isNullOrBlank()) return fromJson.take(180)
            return trimmed.replace(Regex("\\s+"), " ").take(180)
        }

        internal fun parseSearchResponse(
            jsonStr: String,
            rawHandle: String,
            extractedPhone: String,
            defaultRegionIso: String
        ): TrueNameApiLookupResult {
            val root = JSONObject(jsonStr)
            val data = root.optJSONArray("data")
            if (data == null || data.length() == 0) {
                return TrueNameApiLookupResult.NotFound("No Truecaller record found for $extractedPhone")
            }
            val first = data.getJSONObject(0)
            val callerName = first.optString("name", "").trim()
            val imageUrl = first.optString("image", "").trim()

            var address = ""
            val addresses = first.optJSONArray("addresses")
            if (addresses != null && addresses.length() > 0) {
                val addr = addresses.getJSONObject(0)
                val city = addr.optString("city", "").trim()
                val cc = addr.optString("countryCode", "").trim()
                val countryName = if (cc.isNotEmpty()) TrueNameUtils.getCountryNameByIso(cc) else ""
                address = when {
                    city.isNotEmpty() && countryName.isNotEmpty() -> "$city, $countryName"
                    city.isNotEmpty() -> city
                    countryName.isNotEmpty() -> countryName
                    else -> ""
                }
            }

            val spamObj = first.optJSONObject("spamInfo")
            val isSpam = spamObj != null
            val spamScore = spamObj?.optInt("spamScore", 0) ?: 0
            val spamType = spamObj?.optString("spamType", "").orEmpty()

            if (callerName.isBlank() && !isSpam) {
                return TrueNameApiLookupResult.NotFound("No caller name available for $extractedPhone")
            }

            val effectiveName = callerName.ifBlank { "Spam Caller" }
            val canonical = TrueNameUtils.canonicalKey(extractedPhone.ifBlank { rawHandle }, defaultRegionIso)
            val phonesArray = first.optJSONArray("phones")
            val formattedE164 = phonesArray?.optJSONObject(0)?.optString("e164Format", "").orEmpty()
            val displayNum = formattedE164.ifBlank { extractedPhone.ifBlank { rawHandle } }

            return TrueNameApiLookupResult.Success(
                TrueNameEntry(
                    normalizedKey = canonical,
                    displayNumber = displayNum,
                    callerName = effectiveName,
                    imageUrl = imageUrl,
                    address = address,
                    isSpam = isSpam,
                    spamType = spamType,
                    spamScore = spamScore,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
        }
    }
}
