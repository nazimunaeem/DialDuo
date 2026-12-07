package com.ipdial.service.sim

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState
import com.ipdial.data.model.CallTransport
import com.ipdial.service.NOTIF_ID_INCOMING
import com.ipdial.service.buildFallbackOngoingCallNotification
import com.ipdial.service.buildOngoingCallNotification
import com.ipdial.service.createNotificationChannels

/**
 * Dedicated phoneCall Foreground Service that hosts the persistent CallStyle
 * ongoing notification for active cellular SIM calls.
 *
 * On Android 12+ (and especially Android 14/15 with targetSdk 35), posting
 * NotificationCompat.CallStyle.forOngoingCall via raw NotificationManager.notify()
 * without an active Foreground Service throws IllegalArgumentException in
 * NotificationManagerService. Promoting this service with FOREGROUND_SERVICE_TYPE_PHONE_CALL
 * lets SystemUI render the persistent ongoing CallStyle notification and status-bar call chip.
 */
class SimOngoingCallService : Service() {

    companion object {
        private const val TAG = "SimOngoingCallService"
        private const val EXTRA_CALLER_NAME = "extra_caller_name"
        private const val EXTRA_CALL_ID = "extra_call_id"
        private const val ACTION_STOP = "com.ipdial.service.sim.ACTION_STOP_ONGOING"

        @Volatile
        var isRunning: Boolean = false
            private set

        fun startOrUpdate(
            context: Context,
            callerName: String = "",
            callId: Int = -1
        ): Boolean {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, SimOngoingCallService::class.java).apply {
                if (callerName.isNotBlank()) putExtra(EXTRA_CALLER_NAME, callerName)
                if (callId >= 0) putExtra(EXTRA_CALL_ID, callId)
            }
            return try {
                androidx.core.content.ContextCompat.startForegroundService(appCtx, intent)
                true
            } catch (t: Throwable) {
                Log.w(TAG, "Unable to start SimOngoingCallService: ${t.message}")
                false
            }
        }

        fun stop(context: Context) {
            if (!isRunning) return
            val appCtx = context.applicationContext
            try {
                appCtx.stopService(Intent(appCtx, SimOngoingCallService::class.java))
            } catch (t: Throwable) {
                Log.w(TAG, "Unable to stop SimOngoingCallService: ${t.message}")
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        try {
            createNotificationChannels(this)
        } catch (t: Throwable) {
            Log.w(TAG, "createNotificationChannels failed: ${t.message}")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            promoteMinimalAndStop()
            return START_NOT_STICKY
        }

        val callerOverride = intent?.getStringExtra(EXTRA_CALLER_NAME).orEmpty()
        val callIdOverride = intent?.getIntExtra(EXTRA_CALL_ID, -1) ?: -1
        val liveSession = resolveLiveOngoingSimSession(callIdOverride)

        if (liveSession == null) {
            // Must still call startForeground() first because we were started via
            // startForegroundService(), otherwise Android throws ForegroundServiceDidNotStartInTimeException.
            promoteMinimalAndStop()
            return START_NOT_STICKY
        }

        val simConfState = SimCallManager.simConferenceState.value
        val callStyleNotification = buildOngoingCallNotification(
            context = this,
            session = liveSession,
            callerNameOverride = callerOverride,
            conferenceState = simConfState
        )

        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
        } else {
            0
        }

        val promoted = try {
            ServiceCompat.startForeground(this, NOTIF_ID_INCOMING, callStyleNotification, fgsType)
            true
        } catch (t: Throwable) {
            Log.w(TAG, "startForeground(phoneCall) failed, using standard ongoing fallback: ${t.message}")
            false
        }

        if (!promoted) {
            try {
                val fallback = buildFallbackOngoingCallNotification(
                    context = this,
                    session = liveSession,
                    callerNameOverride = callerOverride,
                    conferenceState = simConfState
                )
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.notify(NOTIF_ID_INCOMING, fallback)
            } catch (t: Throwable) {
                Log.w(TAG, "Fallback ongoing notification also failed: ${t.message}")
            }
            stopSelf()
            return START_NOT_STICKY
        }

        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopForegroundSafely()
        stopSelf()
        super.onTimeout(startId, fgsType)
    }

    override fun onDestroy() {
        isRunning = false
        super.onDestroy()
    }

    private fun resolveLiveOngoingSimSession(callIdOverride: Int): CallSession? {
        val current = SimCallManager.callSession.value?.takeIf {
            it.transport == CallTransport.SIM &&
                it.state != CallState.DISCONNECTED &&
                it.state != CallState.IDLE
        } ?: return null
        val isIncomingRinging = current.direction == CallDirection.INCOMING &&
            (current.state == CallState.INCOMING || current.state == CallState.EARLY)
        if (isIncomingRinging) return null
        return if (callIdOverride >= 0 && current.callId != callIdOverride) {
            current.copy(callId = callIdOverride)
        } else {
            current
        }
    }

    private fun promoteMinimalAndStop() {
        try {
            val placeholder = buildFallbackOngoingCallNotification(
                context = this,
                session = CallSession(
                    callId = 1,
                    remoteDisplayName = getString(com.ipdial.R.string.app_name),
                    direction = CallDirection.OUTGOING,
                    state = CallState.CALLING,
                    transport = CallTransport.SIM
                )
            )
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIF_ID_INCOMING, placeholder, fgsType)
        } catch (_: Throwable) {}
        stopForegroundSafely()
        stopSelf()
    }

    private fun stopForegroundSafely() {
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (_: Throwable) {}
    }
}
