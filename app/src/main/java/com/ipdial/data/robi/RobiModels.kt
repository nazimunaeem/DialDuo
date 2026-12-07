package com.ipdial.data.robi

import com.ipdial.data.cirkle.CirkleAuthMethod
import com.ipdial.data.cirkle.CirkleBalanceSummary

const val DEFAULT_ROBI_BASE_URL = "https://www.robi.com.bd/en"

typealias RobiAuthMethod = CirkleAuthMethod
typealias RobiBalanceSummary = CirkleBalanceSummary

data class RobiLineAccount(
    val id: String = "",
    val msisdn: String = "",
    val label: String = "",
    val baseUrl: String = DEFAULT_ROBI_BASE_URL,
    val accessToken: String = "",
    val sessionCookie: String = "",
    val sessionExpiresAtMs: Long = 0L,
    val requiresReauth: Boolean = false,
    val lastDashboardJson: String = "",
    val lastFetchedAtMs: Long = 0L
) {
    val isVerified: Boolean
        get() = msisdn.isNotBlank() && (
            accessToken.isNotBlank() ||
                sessionCookie.isNotBlank() ||
                lastDashboardJson.isNotBlank()
            )
}

data class RobiLineUiState(
    val lineId: String,
    val isLoading: Boolean = false,
    val summary: RobiBalanceSummary? = null,
    val errorMessage: String? = null,
    val requiresReauth: Boolean = false
)

data class RobiAuthResult(
    val normalizedMsisdn: String,
    val accessToken: String = "",
    val sessionCookie: String = "",
    val sessionExpiresAtMs: Long = 0L,
    val summary: RobiBalanceSummary? = null,
    val message: String = ""
)

sealed interface RobiApiResult<out T> {
    data class Success<T>(
        val data: T,
        val message: String = "",
        val updatedSessionCookie: String = "",
        val sessionExpiresAtMs: Long = 0L
    ) : RobiApiResult<T>

    data class Failure(
        val message: String,
        val isUnauthorized: Boolean = false,
        val httpCode: Int = 0,
        val updatedSessionCookie: String = "",
        val sessionExpiresAtMs: Long = 0L
    ) : RobiApiResult<Nothing>
}
