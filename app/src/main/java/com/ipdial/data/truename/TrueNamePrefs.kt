package com.ipdial.data.truename

import android.content.Context
import android.content.SharedPreferences

class TrueNamePrefs(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveApiKey(apiKey: String) {
        val trimmed = apiKey.trim()
        val stored = if (trimmed.isNotEmpty()) com.ipdial.util.CryptoHelper.encrypt(trimmed) else ""
        prefs.edit()
            .putString(KEY_API_KEY, stored)
            .putBoolean(KEY_IS_LOGGED_IN, trimmed.isNotEmpty())
            .apply()
    }

    fun getApiKey(): String {
        val raw = prefs.getString(KEY_API_KEY, "").orEmpty()
        if (raw.isEmpty()) return ""
        return com.ipdial.util.CryptoHelper.decryptIfEncrypted(raw)
    }

    fun isLoggedIn(): Boolean = getApiKey().isNotBlank()

    fun clearSession() {
        prefs.edit()
            .remove(KEY_API_KEY)
            .putBoolean(KEY_IS_LOGGED_IN, false)
            .remove(KEY_OTP_REQUEST_ID)
            .apply()
    }

    fun saveCountryIso(iso: String) {
        prefs.edit().putString(KEY_COUNTRY_ISO, iso.trim().uppercase()).apply()
    }

    fun getCountryIso(): String = prefs.getString(KEY_COUNTRY_ISO, "BD").orEmpty().ifBlank { "BD" }

    fun saveNumber(number: String) {
        prefs.edit().putString(KEY_NUMBER, number.trim()).apply()
    }

    fun getNumber(): String = prefs.getString(KEY_NUMBER, "").orEmpty()

    fun saveDialingCode(dialingCode: Int) {
        prefs.edit().putInt(KEY_DIALING_CODE, dialingCode).apply()
    }

    fun getDialingCode(): Int = prefs.getInt(KEY_DIALING_CODE, 880)

    fun saveOtpRequestId(requestId: String) {
        prefs.edit().putString(KEY_OTP_REQUEST_ID, requestId).apply()
    }

    fun getOtpRequestId(): String = prefs.getString(KEY_OTP_REQUEST_ID, "").orEmpty()

    fun setAutoLookupEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_LOOKUP, enabled).apply()
    }

    fun isAutoLookupEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_LOOKUP, true)

    fun snapshotSessionState(hasClientSecret: Boolean): TrueNameSessionState = TrueNameSessionState(
        isLoggedIn = isLoggedIn(),
        phoneNumber = getNumber(),
        countryIso = getCountryIso(),
        dialingCode = getDialingCode(),
        autoLookupEnabled = isAutoLookupEnabled(),
        hasClientSecret = hasClientSecret
    )

    companion object {
        private const val PREFS_NAME = "true_name_login_data"
        private const val KEY_API_KEY = "api_key"
        private const val KEY_IS_LOGGED_IN = "is_logged_in"
        private const val KEY_COUNTRY_ISO = "country_name_code"
        private const val KEY_NUMBER = "number"
        private const val KEY_DIALING_CODE = "dialing_code"
        private const val KEY_OTP_REQUEST_ID = "otp_request_id"
        private const val KEY_AUTO_LOOKUP = "auto_lookup_enabled"
    }
}
