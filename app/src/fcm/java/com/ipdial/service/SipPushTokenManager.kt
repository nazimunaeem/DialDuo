package com.ipdial.service

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.ipdial.data.repository.AccountRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

object SipPushTokenManager {
    private const val TAG = "SipPushTokenManager"
    private val syncScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    suspend fun syncToken(context: Context): Result<String> {
        val appContext = context.applicationContext
        val fetched = suspendCancellableCoroutine<Result<String>> { cont ->
            try {
                FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                    if (!cont.isActive) return@addOnCompleteListener
                    if (task.isSuccessful) {
                        val token = task.result?.trim().orEmpty()
                        if (token.isNotEmpty()) {
                            cont.resume(Result.success(token))
                        } else {
                            cont.resume(Result.failure(IllegalStateException("Empty FCM registration token")))
                        }
                    } else {
                        val msg = task.exception?.message ?: "FCM token unavailable"
                        cont.resume(Result.failure(task.exception ?: IllegalStateException(msg)))
                    }
                }
            } catch (t: Throwable) {
                if (cont.isActive) {
                    cont.resume(Result.failure(t))
                }
            }
        }
        val token = fetched.getOrNull()
        if (!token.isNullOrBlank()) {
            runCatching { AccountRepository(appContext).saveFcmPushToken(token) }
                .onFailure { Log.w(TAG, "Failed to persist FCM token: ${it.message}") }
        } else {
            Log.d(TAG, "FCM token sync skipped/unavailable: ${fetched.exceptionOrNull()?.message}")
        }
        return fetched
    }

    fun resolveFcmSenderId(context: Context): String = runCatching {
        FirebaseOptions.fromResource(context.applicationContext)
            ?.gcmSenderId
            ?.trim()
            .orEmpty()
    }.getOrDefault("")

    fun syncTokenAsync(context: Context) {
        val appContext = context.applicationContext
        syncScope.launch {
            syncToken(appContext)
        }
    }
}
