package com.ipdial.service.sms

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.ipdial.MainActivity
import com.ipdial.R
import com.ipdial.data.sms.SmsOtpExtractor
import com.ipdial.service.CallerNameResolver
import com.ipdial.service.NOTIF_CHANNEL_SMS
import com.ipdial.service.createNotificationChannels

object SmsNotificationHelper {

    const val ACTION_OPEN_SMS_THREAD = "com.ipdial.ACTION_OPEN_SMS_THREAD"
    const val EXTRA_THREAD_ID = "extra_sms_thread_id"
    const val EXTRA_ADDRESS = "extra_sms_address"
    const val EXTRA_DISPLAY_NAME = "extra_sms_display_name"
    private const val NOTIF_ID_SMS_BASE = 30000

    fun showIncomingSmsNotification(
        context: Context,
        threadId: Long,
        senderAddress: String,
        body: String
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        try {
            createNotificationChannels(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val resolved = CallerNameResolver.resolveCachedSync(context, senderAddress, "")
            val title = if (resolved.hasResolvedName) resolved.name else senderAddress.ifBlank { "New Message" }
            val otpCode = SmsOtpExtractor.extractOtp(body)
            val notifId = NOTIF_ID_SMS_BASE + (senderAddress.hashCode() and 0x7FFF)

            val openIntent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_OPEN_SMS_THREAD
                putExtra(EXTRA_THREAD_ID, threadId)
                putExtra(EXTRA_ADDRESS, senderAddress)
                putExtra(EXTRA_DISPLAY_NAME, title)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val openPi = PendingIntent.getActivity(
                context,
                notifId,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val builder = NotificationCompat.Builder(context, NOTIF_CHANNEL_SMS)
                .setSmallIcon(R.drawable.ic_notif_call)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(openPi)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

            if (resolved.isTrueName) {
                builder.setSubText("TrueName")
            }

            if (otpCode != null) {
                val copyIntent = Intent(context, SmsActionReceiver::class.java).apply {
                    action = SmsActionReceiver.ACTION_COPY_OTP
                    putExtra(SmsActionReceiver.EXTRA_OTP_CODE, otpCode)
                    putExtra(SmsActionReceiver.EXTRA_NOTIF_ID, notifId)
                }
                val copyPi = PendingIntent.getBroadcast(
                    context,
                    notifId + 1,
                    copyIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(0, "Copy $otpCode", copyPi)
            }

            if (threadId >= 0L) {
                val readIntent = Intent(context, SmsActionReceiver::class.java).apply {
                    action = SmsActionReceiver.ACTION_MARK_READ
                    putExtra(SmsActionReceiver.EXTRA_THREAD_ID, threadId)
                    putExtra(SmsActionReceiver.EXTRA_NOTIF_ID, notifId)
                }
                val readPi = PendingIntent.getBroadcast(
                    context,
                    notifId + 2,
                    readIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(0, "Mark read", readPi)
            }

            nm.notify(notifId, builder.build())
        } catch (t: Throwable) {
            Log.w("SmsNotificationHelper", "Failed to show SMS notification: ${t.message}")
        }
    }
}
