package com.ipdial.data.teletalk

const val DEFAULT_TELETALK_BASE_URL = "https://teletalk.com.bd"

data class TeletalkBalanceSummary(
    val subscriberName: String = "Subscriber",
    val mainBalance: String = "N/A",
    val mainValidTill: String = "N/A",
    val dataPackage: String = "N/A",
    val remainingData: String = "N/A",
    val dataValidTill: String = "N/A",
    val fetchedAtMs: Long = System.currentTimeMillis()
)

data class TeletalkLineAccount(
    val id: String = "",
    val msisdn: String = "",
    val password: String = "",
    val sessionCookie: String = "",
    val lastSummaryJson: String = "",
    val lastFetchedAtMs: Long = 0L
) {
    val isConnected: Boolean
        get() = msisdn.isNotBlank() && (
            password.isNotBlank() ||
                sessionCookie.isNotBlank() ||
                lastSummaryJson.isNotBlank()
            )
}

data class TeletalkLineUiState(
    val lineId: String,
    val isLoading: Boolean = false,
    val summary: TeletalkBalanceSummary? = null,
    val errorMessage: String? = null,
    val requiresReauth: Boolean = false
)

data class TeletalkAuthResult(
    val normalizedMsisdn: String,
    val sessionCookie: String = "",
    val summary: TeletalkBalanceSummary,
    val warningMessage: String? = null
)

sealed interface TeletalkApiResult<out T> {
    data class Success<T>(
        val data: T,
        val message: String = ""
    ) : TeletalkApiResult<T>

    data class Failure(
        val message: String,
        val isUnauthorized: Boolean = false,
        val httpCode: Int = 0
    ) : TeletalkApiResult<Nothing>
}
