package com.ipdial.service

import android.app.Service
import android.content.Intent
import android.os.IBinder

class SipPushMessagingService : Service() {

    companion object {
        internal fun isIncomingCallWakePayload(data: Map<String, String>): Boolean =
            SipPushWakeParser.isIncomingCallWakePayload(data)

        internal fun extractCallerInfo(
            data: Map<String, String>,
            notificationTitle: String? = null
        ): Pair<String, String> =
            SipPushWakeParser.extractCallerInfo(data, notificationTitle)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        stopSelf(startId)
        return START_NOT_STICKY
    }
}
