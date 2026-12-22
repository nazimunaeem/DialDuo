package com.ipdial.service.sms

import android.app.Activity
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.widget.Toast
import com.ipdial.data.sms.SmsRepository

/**
 * Handles SMS notification actions (Copy OTP, Mark read) and outgoing SMS send status callbacks.
 */
class SmsActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_COPY_OTP = "com.ipdial.sms.ACTION_COPY_OTP"
        const val ACTION_MARK_READ = "com.ipdial.sms.ACTION_MARK_READ"
        const val ACTION_SMS_SENT = "com.ipdial.sms.ACTION_SMS_SENT"

        const val EXTRA_OTP_CODE = "extra_otp_code"
        const val EXTRA_THREAD_ID = "extra_thread_id"
        const val EXTRA_NOTIF_ID = "extra_notif_id"
        const val EXTRA_MESSAGE_ID = "extra_message_id"
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_COPY_OTP -> {
                val otp = intent.getStringExtra(EXTRA_OTP_CODE).orEmpty()
                val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, -1)
                if (otp.isNotBlank()) {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText("OTP", otp))
                    Toast.makeText(context, "OTP copied: $otp", Toast.LENGTH_SHORT).show()
                }
                if (notifId >= 0) {
                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    nm?.cancel(notifId)
                }
            }
            ACTION_MARK_READ -> {
                val threadId = intent.getLongExtra(EXTRA_THREAD_ID, -1L)
                val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, -1)
                if (threadId >= 0L) {
                    SmsRepository.markThreadRead(context, threadId, true)
                }
                if (notifId >= 0) {
                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    nm?.cancel(notifId)
                }
            }
            ACTION_SMS_SENT -> {
                val messageId = intent.getLongExtra(EXTRA_MESSAGE_ID, -1L)
                if (resultCode == Activity.RESULT_OK) {
                    if (messageId >= 0L) {
                        SmsRepository.updateMessageType(context, messageId, Telephony.Sms.MESSAGE_TYPE_SENT)
                    }
                } else {
                    if (messageId >= 0L) {
                        SmsRepository.updateMessageType(context, messageId, Telephony.Sms.MESSAGE_TYPE_FAILED)
                    }
                }
            }
        }
    }
}
