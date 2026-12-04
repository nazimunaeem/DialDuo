package com.ipdial.service.sim

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.ipdial.service.IncomingCallPresentationHelper
import com.ipdial.service.cancelIncomingNotification

class SimCallActionReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "SimCallActionReceiver"
        const val ACTION_SIM_ANSWER = "com.ipdial.SIM_ANSWER"
        const val ACTION_SIM_DECLINE = "com.ipdial.SIM_DECLINE"
        const val ACTION_SIM_HANGUP = "com.ipdial.SIM_HANGUP"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        Log.d(TAG, "onReceive: action=$action")
        when (action) {
            ACTION_SIM_ANSWER -> {
                SimCallManager.answerCall()
                val session = SimCallManager.callSession.value
                if (session != null) {
                    IncomingCallPresentationHelper.launchActiveCallUi(
                        context = context,
                        session = session
                    )
                } else {
                    IncomingCallPresentationHelper.launchCallActivity(
                        context = context,
                        callId = -1,
                        isIncomingRinging = false
                    )
                }
            }
            ACTION_SIM_DECLINE,
            ACTION_SIM_HANGUP -> {
                SimCallManager.hangup()
                cancelIncomingNotification(context)
            }
        }
    }
}
