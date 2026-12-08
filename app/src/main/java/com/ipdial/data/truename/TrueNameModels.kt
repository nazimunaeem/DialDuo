package com.ipdial.data.truename

import com.ipdial.data.local.TrueNameCacheEntity

data class TrueNameCountryPreset(
    val iso: String,
    val dialingCode: Int,
    val name: String
)

val TRUE_NAME_COUNTRY_PRESETS: List<TrueNameCountryPreset> = listOf(
    TrueNameCountryPreset("BD", 880, "Bangladesh"),
    TrueNameCountryPreset("US", 1, "United States"),
    TrueNameCountryPreset("GB", 44, "United Kingdom"),
    TrueNameCountryPreset("IN", 91, "India"),
    TrueNameCountryPreset("PK", 92, "Pakistan"),
    TrueNameCountryPreset("AE", 971, "United Arab Emirates"),
    TrueNameCountryPreset("SA", 966, "Saudi Arabia"),
    TrueNameCountryPreset("MY", 60, "Malaysia"),
    TrueNameCountryPreset("SG", 65, "Singapore"),
    TrueNameCountryPreset("CA", 1, "Canada"),
    TrueNameCountryPreset("AU", 61, "Australia"),
    TrueNameCountryPreset("DE", 49, "Germany"),
    TrueNameCountryPreset("FR", 33, "France"),
    TrueNameCountryPreset("IT", 39, "Italy"),
    TrueNameCountryPreset("JP", 81, "Japan"),
    TrueNameCountryPreset("KR", 82, "South Korea")
)

data class TrueNameEntry(
    val normalizedKey: String,
    val displayNumber: String,
    val callerName: String,
    val imageUrl: String = "",
    val address: String = "",
    val isSpam: Boolean = false,
    val spamType: String = "",
    val spamScore: Int = 0,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    fun toEntity(): TrueNameCacheEntity = TrueNameCacheEntity(
        normalizedKey = normalizedKey,
        displayNumber = displayNumber,
        callerName = callerName,
        imageUrl = imageUrl,
        address = address,
        isSpam = isSpam,
        spamType = spamType,
        spamScore = spamScore,
        updatedAtMs = updatedAtMs
    )

    companion object {
        fun fromEntity(entity: TrueNameCacheEntity): TrueNameEntry = TrueNameEntry(
            normalizedKey = entity.normalizedKey,
            displayNumber = entity.displayNumber,
            callerName = entity.callerName,
            imageUrl = entity.imageUrl,
            address = entity.address,
            isSpam = entity.isSpam,
            spamType = entity.spamType,
            spamScore = entity.spamScore,
            updatedAtMs = entity.updatedAtMs
        )
    }
}

data class TrueNameSessionState(
    val isLoggedIn: Boolean = false,
    val phoneNumber: String = "",
    val countryIso: String = "BD",
    val dialingCode: Int = 880,
    val autoLookupEnabled: Boolean = true,
    val hasClientSecret: Boolean = true
)

sealed interface TrueNameOtpStage {
    data object Idle : TrueNameOtpStage
    data object SendingOtp : TrueNameOtpStage
    data class OtpSent(
        val method: String = "",
        val parsedPhoneNumber: String = "",
        val message: String = ""
    ) : TrueNameOtpStage
    data object VerifyingOtp : TrueNameOtpStage
    data class Error(val message: String) : TrueNameOtpStage
}

sealed interface TrueNameLookupState {
    data object Idle : TrueNameLookupState
    data class Loading(val query: String) : TrueNameLookupState
    data class Result(val entry: TrueNameEntry, val fromCache: Boolean) : TrueNameLookupState
    data class NotFound(val query: String, val message: String) : TrueNameLookupState
    data class Error(val message: String) : TrueNameLookupState
}

data class ResolvedCallerDisplay(
    val name: String,
    val isTrueName: Boolean,
    val isSpam: Boolean = false,
    val spamScore: Int = 0,
    val spamType: String = "",
    val imageUrl: String = "",
    val address: String = ""
)
