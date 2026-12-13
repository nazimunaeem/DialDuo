package com.ipdial.service

import android.content.Context

object SipPushTokenManager {

    suspend fun syncToken(context: Context): Result<String> =
        Result.failure(UnsupportedOperationException("FCM push is not included in the no-GMS build."))

    fun resolveFcmSenderId(context: Context): String = ""

    fun syncTokenAsync(context: Context) {
        // No-op in the GMS-free build.
    }
}
