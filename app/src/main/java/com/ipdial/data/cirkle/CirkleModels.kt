package com.ipdial.data.cirkle

import java.util.Locale

const val DEFAULT_CIRKLE_BASE_URL = "https://cirkle.digital"

enum class CirkleAuthMethod {
    OTP,
    SESSION
}

data class CirkleBalanceSummary(
    val mainBalance: Double? = null,
    val balanceUnit: String = "৳",
    val availableBalance: String = "",
    val balanceValidity: String = "",
    val internetBalance: Double? = null,
    val internetBalanceStr: String = "",
    val internetUnit: String = "GB",
    val voiceBalance: Int? = null,
    val voiceUnit: String = "Mins",
    val smsBalance: Int? = null,
    val smsUnit: String = "SMS",
    val points: Int? = null,
    val loyaltyCategory: String = "",
    val rawJson: String = "",
    val fetchedAtMs: Long = System.currentTimeMillis()
) {
    val mainBalanceDisplay: String
        get() = when {
            mainBalance != null -> "${balanceUnit.ifBlank { "৳" }} ${String.format(Locale.US, "%.2f", mainBalance)}"
            availableBalance.isNotBlank() -> availableBalance
            else -> "—"
        }

    val internetBalanceDisplay: String
        get() {
            val amount = internetBalanceStr.ifBlank {
                internetBalance?.let {
                    if (it % 1.0 == 0.0) it.toInt().toString()
                    else String.format(Locale.US, "%.2f", it)
                }.orEmpty()
            }
            return if (amount.isNotBlank()) "$amount ${internetUnit.ifBlank { "GB" }}".trim() else "—"
        }

    val voiceBalanceDisplay: String
        get() = voiceBalance?.let { "$it ${voiceUnit.ifBlank { "Mins" }}".trim() } ?: "—"

    val smsBalanceDisplay: String
        get() = smsBalance?.let { "$it ${smsUnit.ifBlank { "SMS" }}".trim() } ?: "—"
}

data class CirkleSessionSnapshot(
    val accessToken: String = "",
    val refreshToken: String = "",
    val sessionExpiresAtMs: Long = 0L,
    val name: String = "",
    val msisdn: String = "",
    val operator: String = ""
)

data class CirkleLineAccount(
    val id: String = "",
    val msisdn: String = "",
    val label: String = "",
    val baseUrl: String = DEFAULT_CIRKLE_BASE_URL,
    val accessToken: String = "",
    val refreshToken: String = "",
    val sessionCookie: String = "",
    val sessionExpiresAtMs: Long = 0L,
    val requiresReauth: Boolean = false,
    val lastDashboardJson: String = "",
    val lastFetchedAtMs: Long = 0L
) {
    val isVerified: Boolean
        get() = msisdn.isNotBlank() && (
            accessToken.isNotBlank() ||
                refreshToken.isNotBlank() ||
                sessionCookie.isNotBlank() ||
                lastDashboardJson.isNotBlank()
            )
}

data class CirkleLineUiState(
    val lineId: String,
    val isLoading: Boolean = false,
    val summary: CirkleBalanceSummary? = null,
    val errorMessage: String? = null,
    val requiresReauth: Boolean = false
)

data class CirkleAuthResult(
    val normalizedMsisdn: String,
    val accessToken: String = "",
    val refreshToken: String = "",
    val sessionCookie: String = "",
    val sessionExpiresAtMs: Long = 0L,
    val summary: CirkleBalanceSummary? = null,
    val message: String = ""
)

sealed interface CirkleApiResult<out T> {
    data class Success<T>(
        val data: T,
        val message: String = "",
        val updatedSessionCookie: String = "",
        val updatedAccessToken: String = "",
        val updatedRefreshToken: String = "",
        val sessionExpiresAtMs: Long = 0L
    ) : CirkleApiResult<T>

    data class Failure(
        val message: String,
        val isUnauthorized: Boolean = false,
        val httpCode: Int = 0,
        val updatedSessionCookie: String = "",
        val updatedAccessToken: String = "",
        val updatedRefreshToken: String = "",
        val sessionExpiresAtMs: Long = 0L
    ) : CirkleApiResult<Nothing>
}
