package com.ipdial.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

object SipKeepAliveScheduler {

    private const val TAG = "SipKeepAliveScheduler"
    private const val ALARM_REQUEST_CODE = 4041
    private const val UNIQUE_WATCHDOG_WORK = "ipdial_sip_keepalive_watchdog"
    private const val PREFS_NAME = "ipdial_sip_keepalive_prefs"
    private const val KEY_EXPLICIT_STOP = "explicit_stop"

    fun detectNetworkKind(cm: ConnectivityManager?): SipRegistrationPolicy.NetworkKind {
        if (cm == null) return SipRegistrationPolicy.NetworkKind.OFFLINE
        return try {
            val active = cm.activeNetwork ?: return SipRegistrationPolicy.NetworkKind.OFFLINE
            val caps = cm.getNetworkCapabilities(active) ?: return SipRegistrationPolicy.NetworkKind.OFFLINE
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                return SipRegistrationPolicy.NetworkKind.OFFLINE
            }
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ->
                    SipRegistrationPolicy.NetworkKind.WIFI
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ->
                    SipRegistrationPolicy.NetworkKind.CELLULAR
                else -> SipRegistrationPolicy.NetworkKind.OTHER
            }
        } catch (_: Throwable) {
            SipRegistrationPolicy.NetworkKind.OFFLINE
        }
    }

    fun detectNetworkKind(context: Context): SipRegistrationPolicy.NetworkKind {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        return detectNetworkKind(cm)
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.applicationContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return try {
            am.canScheduleExactAlarms()
        } catch (_: Throwable) {
            false
        }
    }

    fun isExplicitlyStopped(context: Context): Boolean {
        return try {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_EXPLICIT_STOP, false)
        } catch (_: Throwable) {
            false
        }
    }

    fun setExplicitlyStopped(context: Context, stopped: Boolean) {
        try {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_EXPLICIT_STOP, stopped)
                .apply()
        } catch (_: Throwable) {
        }
    }

    fun sync(
        context: Context,
        enabled: Boolean,
        intervalMs: Long = SipKeepAlivePolicy.DEFAULT_WAKE_INTERVAL_MS,
        exact: Boolean = false
    ) {
        val appContext = context.applicationContext
        if (!enabled) {
            cancelAlarm(appContext)
            cancelWatchdog(appContext)
            return
        }
        scheduleNextAlarm(appContext, intervalMs, exact = exact)
        scheduleWatchdog(appContext)
    }

    fun scheduleNextAlarm(
        context: Context,
        intervalMs: Long = SipKeepAlivePolicy.DEFAULT_WAKE_INTERVAL_MS,
        exact: Boolean = false
    ) {
        val appContext = context.applicationContext
        val am = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = buildTickPendingIntent(appContext)
        val clampedDelayMs = intervalMs.coerceAtLeast(SipKeepAlivePolicy.MIN_WAKE_INTERVAL_MS)
        val triggerAtElapsed = SystemClock.elapsedRealtime() + clampedDelayMs
        try {
            if (exact && canScheduleExactAlarms(appContext)) {
                try {
                    am.setExactAndAllowWhileIdle(
                        AlarmManager.ELAPSED_REALTIME_WAKEUP,
                        triggerAtElapsed,
                        pi
                    )
                    return
                } catch (se: SecurityException) {
                    Log.w(TAG, "Exact keepalive alarm denied, falling back to inexact: ${se.message}")
                }
            }
            am.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                triggerAtElapsed,
                pi
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to schedule keepalive alarm: ${t.message}")
        }
    }

    fun cancelAlarm(context: Context) {
        val appContext = context.applicationContext
        val am = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        try {
            am.cancel(buildTickPendingIntent(appContext))
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to cancel keepalive alarm: ${t.message}")
        }
    }

    private fun scheduleWatchdog(context: Context) {
        runCatching {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = PeriodicWorkRequestBuilder<SipKeepAliveWorker>(
                repeatInterval = SipKeepAlivePolicy.WORK_WATCHDOG_REPEAT_MINUTES,
                repeatIntervalTimeUnit = TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                UNIQUE_WATCHDOG_WORK,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }.onFailure { t ->
            Log.w(TAG, "Failed to schedule keepalive watchdog worker: ${t.message}")
        }
    }

    private fun cancelWatchdog(context: Context) {
        runCatching {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WATCHDOG_WORK)
        }
    }

    private fun buildTickPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, SipKeepAliveReceiver::class.java).apply {
            action = ACTION_KEEPALIVE_TICK
        }
        return PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
