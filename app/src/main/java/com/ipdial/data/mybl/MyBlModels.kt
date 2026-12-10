package com.ipdial.data.mybl

enum class MyBlLoginMethod {
    OTP,
    PASSWORD
}

enum class MyBlBalanceCategory {
    MAIN,
    INTERNET,
    VOICE,
    SMS,
    LOAN,
    OTHER
}

data class MyBlBalancePack(
    val title: String,
    val amountText: String,
    val subtitle: String = "",
    val expiryText: String = "",
    val category: MyBlBalanceCategory = MyBlBalanceCategory.OTHER
)

data class MyBlBalanceSummary(
    val mainBalanceText: String = "",
    val mainBalanceSubtitle: String = "",
    val expiryText: String = "",
    val connectionType: String = "",
    val internetTotalText: String = "",
    val voiceTotalText: String = "",
    val smsTotalText: String = "",
    val loanBalanceText: String = "",
    val packs: List<MyBlBalancePack> = emptyList(),
    val rawJson: String = "",
    val fetchedAtMs: Long = System.currentTimeMillis()
)

data class MyBlSession(
    val msisdn: String = "",
    val accessToken: String = "",
    val refreshToken: String = "",
    val lastBalanceJson: String = "",
    val lastFetchedAtMs: Long = 0L,
    val requiresReauth: Boolean = false
) {
    val isSignedIn: Boolean get() = accessToken.isNotBlank()
}

data class MyBlAuthTokens(
    val accessToken: String,
    val refreshToken: String = "",
    val normalizedMsisdn: String = "",
    val message: String = ""
)

sealed interface MyBlApiResult<out T> {
    data class Success<T>(
        val data: T,
        val message: String = ""
    ) : MyBlApiResult<T>

    data class Failure(
        val message: String,
        val isUnauthorized: Boolean = false,
        val httpCode: Int = 0
    ) : MyBlApiResult<Nothing>
}

data class SipAccountBalanceState(
    val accountId: String,
    val isLoading: Boolean = false,
    val balanceText: String? = null,
    val amount: Double? = null,
    val currency: String = "",
    val sourceLabel: String = "",
    val errorMessage: String? = null,
    val updatedAtMs: Long = 0L
)
