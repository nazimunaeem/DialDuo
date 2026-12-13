package com.ipdial.service.sim

import android.app.Notification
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

        private val stateLock = Any()

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        private var foregroundPromoted: Boolean = false

        @Volatile
        private var stopRequested: Boolean = false

        fun shouldAcceptOngoingServiceStart(session: CallSession?): Boolean {
            if (session == null || session.transport != CallTransport.SIM) return false
            if (session.state == CallState.DISCONNECTED || session.state == CallState.IDLE) return false
            val isIncomingRinging = session.direction == CallDirection.INCOMING &&
                (session.state == CallState.INCOMING || session.state == CallState.EARLY)
            return !isIncomingRinging
        }

        fun canUpdateNotificationInPlace(): Boolean =
            synchronized(stateLock) {
                isRunning && foregroundPromoted && !stopRequested
            }

        fun startOrUpdate(
            context: Context,
            callerName: String = "",
            callId: Int = -1
        ): Boolean {
            val currentSession = SimCallManager.callSession.value
            if (!shouldAcceptOngoingServiceStart(currentSession)) {
                return false
            }
            val appCtx = context.applicationContext
            if (canUpdateNotificationInPlace() && currentSession != null) {
                val updated = updatePromotedNotificationInPlace(
                    context = appCtx,
                    session = currentSession,
                    callerName = callerName,
                    callId = callId
                )
                if (updated) return true
            }
            if (!SimCallManager.hasLiveTelecomCall() && !com.ipdial.AppState.isForeground) {
                return false
            }
            synchronized(stateLock) {
                stopRequested = false
            }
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

        private fun updatePromotedNotificationInPlace(
            context: Context,
            session: CallSession,
            callerName: String,
            callId: Int
        ): Boolean {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return false
            val effectiveSession = if (callId >= 0 && session.callId != callId) {
                session.copy(callId = callId)
            } else {
                session
            }
            val simConfState = SimCallManager.simConferenceState.value
            return try {
                val notif = buildOngoingCallNotification(
                    context = context,
                    session = effectiveSession,
                    callerNameOverride = callerName,
                    conferenceState = simConfState
                )
                nm.notify(NOTIF_ID_INCOMING, notif)
                true
            } catch (t: Throwable) {
                Log.w(TAG, "In-place CallStyle notification update failed: ${t.message}")
                try {
                    val fallback = buildFallbackOngoingCallNotification(
                        context = context,
                        session = effectiveSession,
                        callerNameOverride = callerName,
                        conferenceState = simConfState
                    )
                    nm.notify(NOTIF_ID_INCOMING, fallback)
                    true
                } catch (_: Throwable) {
                    false
                }
            }
        }

        fun stop(context: Context) {
            val shouldStopService = synchronized(stateLock) {
                stopRequested = true
                isRunning && foregroundPromoted
            }
            if (!shouldStopService) return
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
        synchronized(stateLock) {
            isRunning = true
            foregroundPromoted = false
        }
        try {
            createNotificationChannels(this)
        } catch (t: Throwable) {
            Log.w(TAG, "createNotificationChannels failed: ${t.message}")
        }
        // Fulfill Android's startForegroundService() contract immediately inside onCreate()
        // so an asynchronous stopService() or hangup before onStartCommand() never triggers
        // ForegroundServiceDidNotStartInTimeException.
        promoteInitialForegroundSafely()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val shouldStopImmediately = synchronized(stateLock) {
            stopRequested || intent?.action == ACTION_STOP
        }
        if (shouldStopImmediately) {
            if (!foregroundPromoted) {
                promoteInitialForegroundSafely()
            }
            stopForegroundSafely()
            stopSelf()
            return START_NOT_STICKY
        }

        val callerOverride = intent?.getStringExtra(EXTRA_CALLER_NAME).orEmpty()
        val callIdOverride = intent?.getIntExtra(EXTRA_CALL_ID, -1) ?: -1
        val liveSession = resolveLiveOngoingSimSession(callIdOverride)

        if (liveSession == null) {
            if (!foregroundPromoted) {
                promoteInitialForegroundSafely()
            }
            stopForegroundSafely()
            stopSelf()
            return START_NOT_STICKY
        }

        val simConfState = SimCallManager.simConferenceState.value
        val callStyleNotification = try {
            buildOngoingCallNotification(
                context = this,
                session = liveSession,
                callerNameOverride = callerOverride,
                conferenceState = simConfState
            )
        } catch (t: Throwable) {
            Log.w(TAG, "buildOngoingCallNotification failed: ${t.message}")
            null
        }

        val phoneCallFgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
        } else {
            0
        }

        val promotedCallStyle = callStyleNotification != null &&
            tryStartForeground(callStyleNotification, phoneCallFgsType)

        if (!promotedCallStyle) {
            val fallback = try {
                buildFallbackOngoingCallNotification(
                    context = this,
                    session = liveSession,
                    callerNameOverride = callerOverride,
                    conferenceState = simConfState
                )
            } catch (t: Throwable) {
                Log.w(TAG, "buildFallbackOngoingCallNotification failed: ${t.message}")
                null
            }
            val fallbackPromoted = fallback != null && tryPromoteFallbackForeground(fallback)
            if (!fallbackPromoted && fallback != null) {
                try {
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    nm?.notify(NOTIF_ID_INCOMING, fallback)
                } catch (t: Throwable) {
                    Log.w(TAG, "Fallback ongoing notification also failed: ${t.message}")
                }
                if (!foregroundPromoted) {
                    stopSelf()
                }
            }
        }

        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopForegroundSafely()
        stopSelf()
        super.onTimeout(startId, fgsType)
    }

    override fun onDestroy() {
        stopForegroundSafely()
        synchronized(stateLock) {
            isRunning = false
            foregroundPromoted = false
            stopRequested = false
        }
        super.onDestroy()
    }

    private fun resolveLiveOngoingSimSession(callIdOverride: Int): CallSession? {
        val current = SimCallManager.callSession.value?.takeIf {
            shouldAcceptOngoingServiceStart(it)
        } ?: return null
        return if (callIdOverride >= 0 && current.callId != callIdOverride) {
            current.copy(callId = callIdOverride)
        } else {
            current
        }
    }

    private fun promoteInitialForegroundSafely() {
        val liveSession = resolveLiveOngoingSimSession(-1)
        val placeholderSession = liveSession ?: CallSession(
            callId = 1,
            remoteDisplayName = getString(com.ipdial.R.string.app_name),
            direction = CallDirection.OUTGOING,
            state = CallState.CALLING,
            transport = CallTransport.SIM
        )

        if (liveSession != null) {
            val notification = try {
                buildOngoingCallNotification(
                    context = this,
                    session = liveSession,
                    conferenceState = SimCallManager.simConferenceState.value
                )
            } catch (_: Throwable) {
                try {
                    buildFallbackOngoingCallNotification(
                        context = this,
                        session = placeholderSession
                    )
                } catch (t: Throwable) {
                    android.util.Log.w("SimOngoingCallService", "Fallback notification failed: ${t.message}")
                    null
                }
            }
            if (notification != null) {
                val phoneCallType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
                } else {
                    0
                }
                if (tryStartForeground(notification, phoneCallType)) {
                    return
                }
            }
        }

        val fallbackNotif = try {
            buildFallbackOngoingCallNotification(
                context = this,
                session = placeholderSession
            )
        } catch (t: Throwable) {
            android.util.Log.w("SimOngoingCallService", "Initial fallback notification failed: ${t.message}")
            return
        }
        if (tryPromoteFallbackForeground(fallbackNotif)) {
            return
        }
        if (liveSession == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tryStartForeground(fallbackNotif, ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL)
        }
    }

    private fun tryPromoteFallbackForeground(notification: Notification): Boolean {
        val fallbackType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        if (tryStartForeground(notification, fallbackType)) {
            return true
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                startForeground(NOTIF_ID_INCOMING, notification)
                synchronized(stateLock) { foregroundPromoted = true }
                return true
            } catch (t: Throwable) {
                Log.w(TAG, "Legacy fallback startForeground failed: ${t.message}")
            }
        }
        return false
    }

    private fun tryStartForeground(notification: Notification, fgsType: Int): Boolean {
        return try {
            ServiceCompat.startForeground(this, NOTIF_ID_INCOMING, notification, fgsType)
            synchronized(stateLock) { foregroundPromoted = true }
            true
        } catch (t: Throwable) {
            Log.w(TAG, "startForeground(type=$fgsType) failed: ${t.message}")
            false
        }
    }

    private fun stopForegroundSafely() {
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (_: Throwable) {}
        synchronized(stateLock) {
            foregroundPromoted = false
        }
    }
}
