package com.ipdial.service

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.ipdial.data.repository.AccountRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SipPushMessagingService : FirebaseMessagingService() {

    companion object {
        private const val TAG = "SipPushMessaging"
        private const val WAKE_LOCK_TIMEOUT_MS = 15_000L

        internal fun isIncomingCallWakePayload(data: Map<String, String>): Boolean {
            if (data.isEmpty()) return true
            val type = (data["type"] ?: data["event"] ?: data["action"] ?: "").trim().lowercase()
            if (type.isEmpty()) return true
            return type in setOf("incoming_call", "call", "wake", "sip_wake", "push_call")
        }

        internal fun extractCallerInfo(
            data: Map<String, String>,
            notificationTitle: String? = null
        ): Pair<String, String> {
            val callerName = (
                data["caller_name"]
                    ?: data["callerName"]
                    ?: data["display_name"]
                    ?: notificationTitle
                    ?: ""
                ).trim()
            val callerNumber = (
                data["caller"]
                    ?: data["from"]
                    ?: data["caller_number"]
                    ?: data["number"]
                    ?: ""
                ).trim()
            return callerName to callerNumber
        }
    }

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val clean = token.trim()
        if (clean.isEmpty()) return
        Log.d(TAG, "Refreshed FCM push token received")
        serviceScope.launch {
            runCatching { AccountRepository(applicationContext).saveFcmPushToken(clean) }
                .onFailure { Log.w(TAG, "Failed saving refreshed FCM token: ${it.message}") }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val repo = AccountRepository(applicationContext)
        if (!repo.isPushCallEnabledSync()) {
            Log.d(TAG, "Ignoring FCM push call wake because push calls are disabled in settings")
            return
        }
        val data = message.data
        if (!isIncomingCallWakePayload(data)) {
            Log.d(TAG, "Ignoring non-call FCM message type=${data["type"]}")
            return
        }
        if (SipKeepAliveScheduler.isExplicitlyStopped(applicationContext)) {
            Log.d(TAG, "Ignoring FCM push wake because SIP service was explicitly stopped")
            return
        }
        val (callerName, callerNumber) = extractCallerInfo(
            data = data,
            notificationTitle = message.notification?.title
        )
        if (ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "Cannot wake SIP service on push: RECORD_AUDIO not granted")
            return
        }

        acquireShortWakeLock()

        val intent = Intent(applicationContext, SipService::class.java).apply {
            action = ACTION_PUSH_CALL_WAKE
            if (callerName.isNotEmpty()) putExtra("callerName", callerName)
            if (callerNumber.isNotEmpty()) putExtra("callerNumber", callerNumber)
        }
        try {
            ContextCompat.startForegroundService(applicationContext, intent)
        } catch (t: Throwable) {
            Log.w(TAG, "startForegroundService failed on push wake, trying startService: ${t.message}")
            try {
                applicationContext.startService(intent)
            } catch (fallbackErr: Throwable) {
                Log.e(TAG, "Unable to wake SipService from FCM push: ${fallbackErr.message}")
                if (SipEngine.callSession.value == null) {
                    showPushCallWakingNotification(applicationContext, callerName, callerNumber)
                }
                SipEngine.ensureKeepAliveRefresh("fcm push wake fallback")
            }
        }
    }

    private fun acquireShortWakeLock() {
        try {
            val pm = getSystemService(POWER_SERVICE) as? PowerManager ?: return
            val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "IPDial:fcm_push_wake")
            wl.setReferenceCounted(false)
            wl.acquire(WAKE_LOCK_TIMEOUT_MS)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed acquiring push wake lock: ${t.message}")
        }
    }
}
