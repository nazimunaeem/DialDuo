package com.ipdial.service.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.ipdial.data.sms.ScheduledSmsManager
import com.ipdial.data.sms.SmsRepository
import com.ipdial.data.sms.SmsSendResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Fires when a scheduled SMS AlarmManager alarm triggers.
 * Removes the pending item, sends over the saved SIM subscription, and posts a status notification.
 */
class ScheduledSmsReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_SEND_SCHEDULED_SMS = "com.ipdial.sms.ACTION_SEND_SCHEDULED_SMS"
        const val EXTRA_SCHEDULED_ID = "extra_scheduled_sms_id"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_SEND_SCHEDULED_SMS) return
        val id = intent.getStringExtra(EXTRA_SCHEDULED_ID).orEmpty()
        if (id.isBlank()) return

        val pendingResult = goAsync() ?: return
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val item = ScheduledSmsManager.removeById(appContext, id) ?: return@launch
                val res = SmsRepository.sendSms(
                    context = appContext,
                    address = item.address,
                    body = item.body,
                    subscriptionId = item.subscriptionId
                )
                ScheduledSmsManager.postStatusNotification(
                    context = appContext,
                    item = item,
                    sent = res is SmsSendResult.Sent,
                    errorReason = (res as? SmsSendResult.Failed)?.reason
                )
            } catch (t: Throwable) {
                Log.e("ScheduledSmsReceiver", "Failed to dispatch scheduled SMS $id: ${t.message}", t)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
