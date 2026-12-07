package com.ipdial.data.gp

const val DEFAULT_GP_BOOTSTRAP_URL = "https://webloginda.grameenphone.com/"
const val DEFAULT_GP_ORIGIN = "https://webloginda.grameenphone.com"
const val DEFAULT_GP_OTP_API = "https://webloginda.grameenphone.com/backend/api/v1"
const val DEFAULT_GP_ACCOUNT_API = "https://bkshopthc.grameenphone.com/api/v1/customer/account"
const val DEFAULT_GP_DASHBOARD_URL = "https://www.grameenphone.com/dashboard"
const val DEFAULT_GP_REFERRER = "https://www.grameenphone.com"

data class GpBalanceSummary(
    val mainBalance: Double? = null,
    val mainBalanceText: String = "—",
    val internetAvailable: String = "—",
    val voiceRaw: String = "",
    val voiceDisplay: String = "—",
    val smsRaw: String = "",
    val smsDisplay: String = "—",
    val accountTitle: String = "",
    val connectionType: String = "",
    val fetchedAtMs: Long = System.currentTimeMillis()
)

data class GpLineAccount(
    val id: String = "",
    val msisdn: String = "",
    val label: String = "",
    val accessToken: String = "",
    val refreshToken: String = "",
    val sessionCookie: String = "",
    val cachedAccountTitle: String = "",
    val cachedConnectionType: String = "",
    val sessionExpiresAtMs: Long = 0L,
    val requiresReauth: Boolean = false,
    val lastSummaryJson: String = "",
    val lastFetchedAtMs: Long = 0L
) {
    val isConnected: Boolean
        get() = msisdn.isNotBlank() && (
            accessToken.isNotBlank() ||
                sessionCookie.isNotBlank() ||
                lastSummaryJson.isNotBlank()
            )
}

data class GpLineUiState(
    val lineId: String,
    val isLoading: Boolean = false,
    val summary: GpBalanceSummary? = null,
    val errorMessage: String? = null,
    val requiresReauth: Boolean = false
)

data class GpAuthResult(
    val normalizedMsisdn: String,
    val accessToken: String,
    val refreshToken: String = "",
    val sessionCookie: String = "",
    val sessionExpiresAtMs: Long = 0L,
    val summary: GpBalanceSummary,
    val message: String = ""
)

sealed interface GpApiResult<out T> {
    data class Success<T>(
        val data: T,
        val message: String = ""
    ) : GpApiResult<T>

    data class Failure(
        val message: String,
        val isUnauthorized: Boolean = false,
        val httpCode: Int = 0,
        val updatedSessionCookie: String = "",
        val sessionExpiresAtMs: Long = 0L
    ) : GpApiResult<Nothing>
}
