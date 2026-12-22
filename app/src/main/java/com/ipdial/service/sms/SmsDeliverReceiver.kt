package com.ipdial.service.sms

import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Log
import com.ipdial.data.sms.SmsRepository

/**
 * Receives incoming SMS broadcasts when DialDuo is the Default SMS App (ROLE_SMS).
 * Stores the message in the Telephony Inbox and posts a notification with one-tap OTP copy.
 */
class SmsDeliverReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (messages.isNullOrEmpty()) return

        val sender = messages.firstOrNull()?.displayOriginatingAddress.orEmpty().trim()
        val body = buildString {
            messages.forEach { msg -> append(msg.displayMessageBody.orEmpty()) }
        }
        val timestampMs = messages.firstOrNull()?.timestampMillis ?: System.currentTimeMillis()
        val subId = intent.getIntExtra("subscription", intent.getIntExtra("android.telephony.extra.SUBSCRIPTION_INDEX", -1))

        val threadId = runCatching {
            Telephony.Threads.getOrCreateThreadId(context, sender.ifBlank { "Unknown" })
        }.getOrDefault(-1L)

        runCatching {
            val values = ContentValues().apply {
                put(Telephony.Sms.ADDRESS, sender)
                put(Telephony.Sms.BODY, body)
                put(Telephony.Sms.DATE, timestampMs)
                put(Telephony.Sms.DATE_SENT, timestampMs)
                put(Telephony.Sms.READ, 0)
                put(Telephony.Sms.SEEN, 0)
                put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX)
                if (threadId >= 0L) put(Telephony.Sms.THREAD_ID, threadId)
                if (subId >= 0) put(Telephony.Sms.SUBSCRIPTION_ID, subId)
            }
            context.contentResolver.insert(Telephony.Sms.Inbox.CONTENT_URI, values)
        }.onFailure { t ->
            Log.e("SmsDeliverReceiver", "Failed to store incoming SMS: ${t.message}", t)
        }

        SmsRepository.notifyChanged()
        SmsNotificationHelper.showIncomingSmsNotification(
            context = context,
            threadId = threadId,
            senderAddress = sender,
            body = body
        )
    }
}
