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
import androidx.core.app.RemoteInput
import com.ipdial.data.sms.SmsRepository
import com.ipdial.data.sms.SmsSendResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Handles SMS notification actions (Copy OTP, Copy Reference, Mark read, Inline Reply)
 * and outgoing SMS send status callbacks.
 */
class SmsActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_COPY_OTP = "com.ipdial.sms.ACTION_COPY_OTP"
        const val ACTION_COPY_TEXT = "com.ipdial.sms.ACTION_COPY_TEXT"
        const val ACTION_MARK_READ = "com.ipdial.sms.ACTION_MARK_READ"
        const val ACTION_INLINE_REPLY = "com.ipdial.sms.ACTION_INLINE_REPLY"
        const val ACTION_SMS_SENT = "com.ipdial.sms.ACTION_SMS_SENT"

        const val KEY_TEXT_REPLY = "key_sms_reply_text"

        const val EXTRA_OTP_CODE = "extra_otp_code"
        const val EXTRA_COPY_LABEL = "extra_copy_label"
        const val EXTRA_COPY_VALUE = "extra_copy_value"
        const val EXTRA_THREAD_ID = "extra_thread_id"
        const val EXTRA_ADDRESS = "extra_address"
        const val EXTRA_SUB_ID = "extra_sub_id"
        const val EXTRA_NOTIF_ID = "extra_notif_id"
        const val EXTRA_MESSAGE_ID = "extra_message_id"
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_COPY_OTP -> {
                val otp = intent.getStringExtra(EXTRA_OTP_CODE).orEmpty()
                val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, -1)
                if (otp.isNotBlank()) {
                    copyToClipboard(context, "OTP", otp, "OTP copied: $otp")
                }
                cancelNotification(context, notifId)
            }
            ACTION_COPY_TEXT -> {
                val label = intent.getStringExtra(EXTRA_COPY_LABEL).orEmpty().ifBlank { "Copied" }
                val value = intent.getStringExtra(EXTRA_COPY_VALUE).orEmpty()
                val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, -1)
                if (value.isNotBlank()) {
                    copyToClipboard(context, label, value, "$label copied: $value")
                }
                cancelNotification(context, notifId)
            }
            ACTION_MARK_READ -> {
                val threadId = intent.getLongExtra(EXTRA_THREAD_ID, -1L)
                val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, -1)
                if (threadId >= 0L) {
                    SmsRepository.markThreadRead(context, threadId, true)
                }
                cancelNotification(context, notifId)
            }
            ACTION_INLINE_REPLY -> {
                val replyText = RemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(KEY_TEXT_REPLY)
                    ?.toString()
                    ?.trim()
                    .orEmpty()
                val address = intent.getStringExtra(EXTRA_ADDRESS).orEmpty().trim()
                val threadId = intent.getLongExtra(EXTRA_THREAD_ID, -1L)
                val subId = intent.getIntExtra(EXTRA_SUB_ID, -1)
                val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, -1)
                if (replyText.isEmpty() || address.isEmpty()) {
                    cancelNotification(context, notifId)
                    return
                }
                val pendingResult = goAsync() ?: return
                val appContext = context.applicationContext
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        val result = SmsRepository.sendSms(
                            context = appContext,
                            address = address,
                            body = replyText,
                            subscriptionId = subId
                        )
                        if (result is SmsSendResult.Sent) {
                            if (threadId >= 0L) {
                                SmsRepository.markThreadRead(appContext, threadId, true)
                            }
                            cancelNotification(appContext, notifId)
                            withContext(Dispatchers.Main) {
                                Toast.makeText(appContext, "Reply sent", Toast.LENGTH_SHORT).show()
                            }
                        } else if (result is SmsSendResult.Failed) {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(appContext, result.reason, Toast.LENGTH_LONG).show()
                            }
                        }
                    } finally {
                        pendingResult.finish()
                    }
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

    private fun copyToClipboard(context: Context, label: String, value: String, toastMessage: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, value))
        Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
    }

    private fun cancelNotification(context: Context, notifId: Int) {
        if (notifId >= 0) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(notifId)
        }
    }
}
