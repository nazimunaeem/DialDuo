package com.ipdial.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import com.ipdial.MainActivity
import com.ipdial.R
import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState

const val NOTIF_CHANNEL_SIP = "sip_service_v1"
// Bump the channel ID so devices that created the previous non-vibrating
// channel receive the updated call-alert behavior (channel settings are immutable).
const val NOTIF_CHANNEL_CALL = "incoming_call_v5"
const val NOTIF_CHANNEL_CALL_SILENT = "incoming_call_silent_v1"
const val NOTIF_CHANNEL_ONGOING_CALL = "ongoing_call_panel_v1"
const val NOTIF_CHANNEL_ONGOING_BANNER = "ongoing_call_banner_v2"
const val NOTIF_CHANNEL_MISSED = "missed_calls_v1"
const val NOTIF_ID_SERVICE = 1001
const val NOTIF_ID_INCOMING = 1002
const val NOTIF_ID_MISSED = 1003
const val NOTIF_ID_SIM_MINIMIZED_BANNER = 1004

const val ACTION_ANSWER = "com.ipdial.ANSWER"
const val ACTION_DECLINE = "com.ipdial.DECLINE"
const val ACTION_HANGUP = "com.ipdial.HANGUP"
const val ACTION_START = "com.ipdial.START"
const val ACTION_STOP = "com.ipdial.STOP"
const val ACTION_TEST_CALL = "com.ipdial.TEST_CALL"
const val ACTION_SET_AUDIO_DEVICE = "com.ipdial.SET_AUDIO_DEVICE"
const val ACTION_SILENCE_RINGER = "com.ipdial.SILENCE_RINGER"
const val ACTION_CHECK_REGISTRATION = "com.ipdial.CHECK_REGISTRATION"
const val ACTION_RETRY_ACCOUNT = "com.ipdial.RETRY_ACCOUNT"

@Volatile var activeCallStartTime: Long = 0L

fun createNotificationChannels(context: Context) {
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    nm.createNotificationChannel(
        NotificationChannel(NOTIF_CHANNEL_SIP, "SIP Service", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Background SIP registration"
            setShowBadge(false)
        }
    )

    nm.createNotificationChannel(
        NotificationChannel(NOTIF_CHANNEL_CALL, "Incoming Calls", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Incoming VoIP call alerts"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(true)
            setSound(null, null)
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 800L, 600L, 800L, 600L)
        }
    )

    nm.createNotificationChannel(
        NotificationChannel(NOTIF_CHANNEL_CALL_SILENT, "Incoming Calls (Silent)", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Silent incoming call alerts when Do Not Disturb is active"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(true)
            setSound(null, null)
            enableVibration(false)
        }
    )

    try { nm.deleteNotificationChannel("ongoing_call_v2") } catch (_: Throwable) {}
    try { nm.deleteNotificationChannel("ongoing_call_banner_v1") } catch (_: Throwable) {}

    nm.createNotificationChannel(
        NotificationChannel(NOTIF_CHANNEL_ONGOING_CALL, "Ongoing Calls", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Persistent ongoing voice call controls in notification panel"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }
    )

    nm.createNotificationChannel(
        NotificationChannel(NOTIF_CHANNEL_ONGOING_BANNER, "Ongoing Call Banner", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Heads-up banner notification when an ongoing call is minimized"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(false)
            setSound(null, null)
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 40L)
        }
    )

    nm.createNotificationChannel(
        NotificationChannel(NOTIF_CHANNEL_MISSED, "Missed Calls", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Missed VoIP call alerts"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(true)
        }
    )
}

fun buildServiceNotification(context: Context): Notification {
    val intent = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE
    )
    val notif = NotificationCompat.Builder(context, NOTIF_CHANNEL_SIP)
        .setContentTitle(context.getString(R.string.app_name))
        .setContentText("Ready to receive calls")
        .setSmallIcon(R.drawable.ic_notif_call)
        .setContentIntent(intent)
        .setSilent(true)
        .setOngoing(true)
        .build()
    notif.flags = notif.flags or Notification.FLAG_NO_CLEAR
    return notif
}

fun buildOngoingCallNotification(
    context: Context,
    session: CallSession,
    callerNameOverride: String = "",
    alertBanner: Boolean = false
): Notification {
    val isSimCall = session.transport == com.ipdial.data.model.CallTransport.SIM
    val targetCallId = session.callId
    val baseDisplayName = callerNameOverride.ifBlank { session.remoteDisplayName }.ifBlank {
        session.remoteUri.removePrefix("sip:").substringBefore("@")
    }.ifBlank { "Unknown" }
    val displayName = if (isSimCall && session.lineLabel.isNotBlank()) {
        "$baseDisplayName (${session.lineLabel})"
    } else {
        baseDisplayName
    }

    val callerPerson = androidx.core.app.Person.Builder()
        .setName(displayName)
        .setImportant(true)
        .build()

    val showCallIntent = IncomingCallPresentationHelper.buildActiveCallUiIntent(
        context = context,
        isIncomingRinging = false,
        callId = targetCallId,
        hostInMainActivity = CallPresentationTracker.isCallHostedInMainActivity(session)
    )
    val contentRequestCode = (targetCallId and 0xFFFF) + 20000
    val contentPi = PendingIntent.getActivity(
        context,
        contentRequestCode,
        showCallIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    val hangupPi = if (isSimCall) {
        PendingIntent.getBroadcast(
            context,
            12,
            Intent(context, com.ipdial.service.sim.SimCallActionReceiver::class.java).apply {
                action = com.ipdial.service.sim.SimCallActionReceiver.ACTION_SIM_HANGUP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    } else {
        PendingIntent.getService(
            context,
            2,
            Intent(context, SipService::class.java).apply {
                action = ACTION_HANGUP
                putExtra("callId", targetCallId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    val titleText = when {
        session.isOnHold -> "On Hold"
        session.state == CallState.CONFIRMED -> "Active Call"
        session.state == CallState.CALLING -> "Calling..."
        session.state == CallState.EARLY -> "Ringing..."
        session.state == CallState.CONNECTING -> "Connecting..."
        else -> "Active Call"
    }

    val builder = NotificationCompat.Builder(context, NOTIF_CHANNEL_ONGOING_CALL)
        .setSmallIcon(R.drawable.ic_notif_call)
        .setContentTitle(titleText)
        .setContentText(displayName)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setCategory(NotificationCompat.CATEGORY_CALL)
        .setContentIntent(contentPi)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setAutoCancel(false)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setOngoing(true)
        .setColor(android.graphics.Color.parseColor("#1B5E20"))
        .addPerson(callerPerson)
        .setStyle(NotificationCompat.CallStyle.forOngoingCall(callerPerson, hangupPi))

    if (!isSimCall) {
        builder.setColorized(true)
    }

    if (session.state == CallState.CONFIRMED) {
        if (activeCallStartTime == 0L) {
            activeCallStartTime = System.currentTimeMillis()
        }
        builder
            .setUsesChronometer(true)
            .setWhen(activeCallStartTime)
            .setChronometerCountDown(false)
    }

    val notif = builder.build()
    notif.flags = notif.flags or Notification.FLAG_NO_CLEAR
    return notif
}

fun buildFallbackOngoingCallNotification(
    context: Context,
    session: CallSession,
    callerNameOverride: String = ""
): Notification {
    val isSimCall = session.transport == com.ipdial.data.model.CallTransport.SIM
    val targetCallId = session.callId
    val baseDisplayName = callerNameOverride.ifBlank { session.remoteDisplayName }.ifBlank {
        session.remoteUri.removePrefix("sip:").substringBefore("@")
    }.ifBlank { "Unknown" }
    val displayName = if (isSimCall && session.lineLabel.isNotBlank()) {
        "$baseDisplayName (${session.lineLabel})"
    } else {
        baseDisplayName
    }

    val showCallIntent = IncomingCallPresentationHelper.buildActiveCallUiIntent(
        context = context,
        isIncomingRinging = false,
        callId = targetCallId,
        hostInMainActivity = CallPresentationTracker.isCallHostedInMainActivity(session)
    )
    val contentRequestCode = (targetCallId and 0xFFFF) + 21000
    val contentPi = PendingIntent.getActivity(
        context,
        contentRequestCode,
        showCallIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    val hangupPi = PendingIntent.getBroadcast(
        context,
        15,
        Intent(context, com.ipdial.service.sim.SimCallActionReceiver::class.java).apply {
            action = com.ipdial.service.sim.SimCallActionReceiver.ACTION_SIM_HANGUP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    val titleText = when {
        session.isOnHold -> "On Hold"
        session.state == CallState.CONFIRMED -> "Active Call"
        session.state == CallState.CALLING -> "Calling..."
        session.state == CallState.EARLY -> "Ringing..."
        session.state == CallState.CONNECTING -> "Connecting..."
        else -> "Active Call"
    }

    val builder = NotificationCompat.Builder(context, NOTIF_CHANNEL_ONGOING_CALL)
        .setSmallIcon(R.drawable.ic_notif_call)
        .setContentTitle(titleText)
        .setContentText(displayName)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setCategory(NotificationCompat.CATEGORY_CALL)
        .setContentIntent(contentPi)
        .addAction(R.drawable.ic_notif_call, "Return", contentPi)
        .addAction(R.drawable.ic_notif_call, "Hang up", hangupPi)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setAutoCancel(false)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setOngoing(true)
        .setColor(android.graphics.Color.parseColor("#1B5E20"))

    if (session.state == CallState.CONFIRMED) {
        if (activeCallStartTime == 0L) {
            activeCallStartTime = System.currentTimeMillis()
        }
        builder
            .setUsesChronometer(true)
            .setWhen(activeCallStartTime)
            .setChronometerCountDown(false)
    }

    val notif = builder.build()
    notif.flags = notif.flags or Notification.FLAG_NO_CLEAR
    return notif
}

fun buildMinimizedSimBannerNotification(
    context: Context,
    session: CallSession,
    callerNameOverride: String = ""
): Notification {
    val targetCallId = session.callId
    val baseDisplayName = callerNameOverride.ifBlank { session.remoteDisplayName }.ifBlank {
        session.remoteUri.removePrefix("sip:").substringBefore("@")
    }.ifBlank { "Unknown" }
    val displayName = if (session.lineLabel.isNotBlank()) {
        "$baseDisplayName (${session.lineLabel})"
    } else {
        baseDisplayName
    }

    val showCallIntent = IncomingCallPresentationHelper.buildActiveCallUiIntent(
        context = context,
        isIncomingRinging = false,
        callId = targetCallId,
        hostInMainActivity = CallPresentationTracker.isCallHostedInMainActivity(session)
    )
    val contentRequestCode = (targetCallId and 0xFFFF) + 25000
    val contentPi = PendingIntent.getActivity(
        context,
        contentRequestCode,
        showCallIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    val hangupPi = PendingIntent.getBroadcast(
        context,
        14,
        Intent(context, com.ipdial.service.sim.SimCallActionReceiver::class.java).apply {
            action = com.ipdial.service.sim.SimCallActionReceiver.ACTION_SIM_HANGUP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    val statusText = when {
        session.isOnHold -> "On hold · Tap to return"
        session.state == CallState.CONFIRMED -> "Ongoing call · Tap to return"
        session.state == CallState.CALLING -> "Calling · Tap to return"
        session.state == CallState.EARLY -> "Ringing · Tap to return"
        session.state == CallState.CONNECTING -> "Connecting · Tap to return"
        else -> "Ongoing call · Tap to return"
    }

    val builder = NotificationCompat.Builder(context, NOTIF_CHANNEL_ONGOING_BANNER)
        .setSmallIcon(R.drawable.ic_notif_call)
        .setContentTitle(displayName)
        .setContentText(statusText)
        .setPriority(NotificationCompat.PRIORITY_MAX)
        .setCategory(NotificationCompat.CATEGORY_CALL)
        .setContentIntent(contentPi)
        .addAction(R.drawable.ic_notif_call, "Return", contentPi)
        .addAction(R.drawable.ic_notif_call, "Hang up", hangupPi)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setAutoCancel(true)
        .setOnlyAlertOnce(false)
        .setSilent(false)
        .setTimeoutAfter(12_000L)
        .setColor(android.graphics.Color.parseColor("#1B5E20"))

    if (session.state == CallState.CONFIRMED) {
        if (activeCallStartTime == 0L) {
            activeCallStartTime = System.currentTimeMillis()
        }
        builder
            .setUsesChronometer(true)
            .setWhen(activeCallStartTime)
            .setChronometerCountDown(false)
    }

    return builder.build()
}

fun showMinimizedSimBannerNotification(
    context: Context,
    callerName: String = "",
    callId: Int = -1
) {
    val simSession = com.ipdial.service.sim.SimCallManager.callSession.value?.takeIf {
        it.state != CallState.DISCONNECTED && it.state != CallState.IDLE
    } ?: return
    val isIncomingRinging = simSession.direction == CallDirection.INCOMING &&
        (simSession.state == CallState.INCOMING || simSession.state == CallState.EARLY)
    if (isIncomingRinging) return
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
    try {
        createNotificationChannels(context)
        val targetSession = if (callId >= 0 && simSession.callId != callId) {
            simSession.copy(callId = callId)
        } else {
            simSession
        }
        val notif = buildMinimizedSimBannerNotification(
            context = context,
            session = targetSession,
            callerNameOverride = callerName
        )
        nm.cancel(NOTIF_ID_SIM_MINIMIZED_BANNER)
        nm.notify(NOTIF_ID_SIM_MINIMIZED_BANNER, notif)
    } catch (t: Throwable) {
        Log.w("SipService", "Failed to post minimized SIM banner notification: ${t.message}")
    }
}

fun cancelMinimizedSimBannerNotification(context: Context) {
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
    try {
        nm.cancel(NOTIF_ID_SIM_MINIMIZED_BANNER)
    } catch (_: Throwable) {}
}

fun cancelIncomingNotification(context: Context) {
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    nm.cancel(NOTIF_ID_INCOMING)
    nm.cancel(NOTIF_ID_SIM_MINIMIZED_BANNER)
    com.ipdial.service.sim.SimOngoingCallService.stop(context)
}

fun cancelSipIncomingNotification(context: Context) {
    if (CallPresentationPolicy.shouldCancelCallNotificationsFromSip(
            hasActiveSimCall = com.ipdial.service.sim.SimCallManager.hasActiveCall()
        )
    ) {
        cancelIncomingNotification(context)
    }
}

fun showMissedCallNotification(context: Context, callerName: String, remoteUri: String) {
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val displayName = callerName.ifBlank {
        remoteUri.removePrefix("sip:").substringBefore("@")
    }

    val tapIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    val tapPi = PendingIntent.getActivity(
        context, 0, tapIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    val notif = NotificationCompat.Builder(context, NOTIF_CHANNEL_MISSED)
        .setContentTitle("Missed call")
        .setContentText(displayName)
        .setSmallIcon(R.drawable.ic_notif_call)
        .setContentIntent(tapPi)
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .build()
    nm.notify(NOTIF_ID_MISSED, notif)
}

fun showCallNotificationStatic(
    context: Context,
    callerName: String = "",
    callId: Int = -1,
    alertBanner: Boolean = false
) {
    Log.d("SipService", "showCallNotificationStatic: caller=$callerName, isForeground=${com.ipdial.AppState.isForeground}, banner=$alertBanner")

    val sipSession = SipEngine.callSession.value?.takeIf {
        it.state != CallState.DISCONNECTED && it.state != CallState.IDLE
    }
    val simSession = com.ipdial.service.sim.SimCallManager.callSession.value?.takeIf {
        it.state != CallState.DISCONNECTED && it.state != CallState.IDLE
    }
    val session = sipSession ?: simSession
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
    if (session == null) {
        try { nm.cancel(NOTIF_ID_INCOMING) } catch (_: Throwable) {}
        return
    }

    val isSimCall = session.transport == com.ipdial.data.model.CallTransport.SIM
    val targetCallId = if (callId >= 0) callId else session.callId
    val isIncomingRinging = session.direction == CallDirection.INCOMING &&
        (session.state == CallState.INCOMING || session.state == CallState.EARLY)

    if (!isIncomingRinging) {
        try {
            createNotificationChannels(context)
        } catch (t: Throwable) {
            Log.w("SipService", "Failed to create notification channels: ${t.message}")
        }
        if (isSimCall) {
            val startedFgs = com.ipdial.service.sim.SimOngoingCallService.startOrUpdate(
                context = context,
                callerName = callerName,
                callId = targetCallId
            )
            if (!startedFgs) {
                try {
                    val fallbackNotif = buildFallbackOngoingCallNotification(
                        context = context,
                        session = session,
                        callerNameOverride = callerName
                    )
                    nm.notify(NOTIF_ID_INCOMING, fallbackNotif)
                } catch (t: Throwable) {
                    Log.w("SipService", "Failed to post fallback SIM ongoing notification: ${t.message}")
                }
            }
            if (alertBanner) {
                showMinimizedSimBannerNotification(
                    context = context,
                    callerName = callerName,
                    callId = targetCallId
                )
            }
        } else {
            try {
                val notif = buildOngoingCallNotification(
                    context = context,
                    session = session,
                    callerNameOverride = callerName,
                    alertBanner = false
                )
                nm.notify(NOTIF_ID_SERVICE, notif)
            } catch (t: Throwable) {
                Log.w("SipService", "Failed to post ongoing SIP call notification: ${t.message}")
            }
        }
        return
    }

    val baseDisplayName = callerName.ifBlank { session.remoteDisplayName }.ifBlank {
        session.remoteUri.removePrefix("sip:").substringBefore("@")
    }.ifBlank { "Unknown" }
    val displayName = if (isSimCall && session.lineLabel.isNotBlank()) {
        "$baseDisplayName (${session.lineLabel})"
    } else {
        baseDisplayName
    }

    val callerPerson = androidx.core.app.Person.Builder()
        .setName(displayName)
        .setImportant(true)
        .build()

    val fullscreenIntent = IncomingCallPresentationHelper.buildActiveCallUiIntent(
        context = context,
        isIncomingRinging = true,
        callId = targetCallId,
        hostInMainActivity = CallPresentationTracker.isCallHostedInMainActivity(session)
    )
    val contentRequestCode = (targetCallId and 0xFFFF) + 10000
    val contentPi = PendingIntent.getActivity(
        context, contentRequestCode, fullscreenIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    val channelId = if (!isSimCall && SipEngine.isDndActive()) {
        NOTIF_CHANNEL_CALL_SILENT
    } else {
        NOTIF_CHANNEL_CALL
    }

    val answerPi = if (isSimCall) {
        PendingIntent.getBroadcast(
            context, 11,
            Intent(context, com.ipdial.service.sim.SimCallActionReceiver::class.java).apply {
                action = com.ipdial.service.sim.SimCallActionReceiver.ACTION_SIM_ANSWER
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    } else {
        PendingIntent.getService(
            context, 1,
            Intent(context, SipService::class.java).apply {
                action = ACTION_ANSWER
                putExtra("callId", targetCallId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    val declinePi = if (isSimCall) {
        PendingIntent.getBroadcast(
            context, 13,
            Intent(context, com.ipdial.service.sim.SimCallActionReceiver::class.java).apply {
                action = com.ipdial.service.sim.SimCallActionReceiver.ACTION_SIM_DECLINE
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    } else {
        PendingIntent.getService(
            context, 3,
            Intent(context, SipService::class.java).apply {
                action = ACTION_DECLINE
                putExtra("callId", targetCallId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    val notif = NotificationCompat.Builder(context, channelId)
        .setSmallIcon(R.drawable.ic_notif_call)
        .setPriority(NotificationCompat.PRIORITY_MAX)
        .setCategory(NotificationCompat.CATEGORY_CALL)
        .setContentIntent(contentPi)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setAutoCancel(false)
        .setOnlyAlertOnce(true)
        .setOngoing(true)
        .setContentTitle("Incoming Call")
        .setContentText(displayName)
        .setFullScreenIntent(contentPi, true)
        .setStyle(NotificationCompat.CallStyle.forIncomingCall(callerPerson, declinePi, answerPi))
        .build()

    try {
        nm.notify(NOTIF_ID_INCOMING, notif)
    } catch (t: Throwable) {
        Log.w("SipService", "Failed to post incoming call notification: ${t.message}")
    }
}

fun showIncomingCallNotificationStatic(context: Context, callerName: String, callId: Int) {
    showCallNotificationStatic(context, callerName, callId)
}
