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
import com.ipdial.data.sms.SmsTrueNameHelper
import com.ipdial.data.truename.TrueNameEntry
import com.ipdial.data.truename.TrueNameRepository
import com.ipdial.service.CallerNameResolver
import com.ipdial.service.CallerNameSource
import com.ipdial.service.NOTIF_CHANNEL_SMS
import com.ipdial.service.createNotificationChannels

object SmsNotificationHelper {

    const val ACTION_OPEN_SMS_THREAD = "com.ipdial.ACTION_OPEN_SMS_THREAD"
    const val EXTRA_THREAD_ID = "extra_sms_thread_id"
    const val EXTRA_ADDRESS = "extra_sms_address"
    const val EXTRA_DISPLAY_NAME = "extra_sms_display_name"
    private const val NOTIF_ID_SMS_BASE = 30000

    fun needsBackgroundTrueNameLookup(context: Context, senderAddress: String): Boolean {
        if (!SmsTrueNameHelper.isEligibleSender(senderAddress)) return false
        val resolved = CallerNameResolver.resolveCachedSync(context, senderAddress, "")
        if (resolved.source == CallerNameSource.CONTACT || resolved.source == CallerNameSource.TRUENAME) {
            return false
        }
        val repo = runCatching { TrueNameRepository.getInstance(context) }.getOrNull() ?: return false
        val session = repo.sessionState.value
        if (!session.isLoggedIn || !session.autoLookupEnabled) return false
        return !repo.isRecentlyAttemptedInSession(senderAddress)
    }

    fun showIncomingSmsNotification(
        context: Context,
        threadId: Long,
        senderAddress: String,
        body: String,
        trueNameEntryOverride: TrueNameEntry? = null,
        contactNameOverride: String? = null,
        silentUpdate: Boolean = false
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
            val eligibleForTrueName = SmsTrueNameHelper.isEligibleSender(senderAddress)
            val cachedResolved = CallerNameResolver.resolveCachedSync(context, senderAddress, "")
            val overrideContact = contactNameOverride?.trim().orEmpty()
                .takeIf { it.isNotBlank() && !CallerNameResolver.isPhoneLikeLabel(it, senderAddress) }

            val isContact = overrideContact != null || cachedResolved.source == CallerNameSource.CONTACT
            val effectiveTrueName = if (!isContact && eligibleForTrueName) {
                trueNameEntryOverride ?: runCatching {
                    TrueNameRepository.getInstance(context).findCachedSync(senderAddress)
                }.getOrNull()
            } else {
                null
            }
            val validTrueName = effectiveTrueName?.takeIf {
                it.callerName.isNotBlank() && !CallerNameResolver.isPhoneLikeLabel(it.callerName, senderAddress)
            }
            val isTrueName = !isContact && validTrueName != null
            val isSpam = isTrueName && validTrueName != null &&
                SmsTrueNameHelper.isSpamEntry(validTrueName.isSpam, validTrueName.spamScore)
            val spamScore = if (isTrueName) validTrueName?.spamScore ?: 0 else 0

            val resolvedName = when {
                overrideContact != null -> overrideContact
                cachedResolved.source == CallerNameSource.CONTACT && cachedResolved.hasResolvedName -> cachedResolved.name
                isTrueName && validTrueName != null -> validTrueName.callerName
                else -> senderAddress.ifBlank { "New Message" }
            }
            val title = SmsTrueNameHelper.formatNotificationTitle(
                resolvedName = resolvedName,
                senderAddress = senderAddress,
                isSpam = isSpam,
                spamScore = spamScore
            )
            val subText = SmsTrueNameHelper.formatNotificationSubText(
                isTrueName = isTrueName,
                isSpam = isSpam,
                spamScore = spamScore
            )
            val otpCode = SmsOtpExtractor.extractOtp(body)
            val notifId = NOTIF_ID_SMS_BASE + (senderAddress.hashCode() and 0x7FFF)

            val openIntent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_OPEN_SMS_THREAD
                putExtra(EXTRA_THREAD_ID, threadId)
                putExtra(EXTRA_ADDRESS, senderAddress)
                putExtra(EXTRA_DISPLAY_NAME, resolvedName)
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

            val bigTextStyle = NotificationCompat.BigTextStyle().bigText(body)
            if (isTrueName && subText != null) {
                val summary = if (senderAddress.isNotBlank() && resolvedName != senderAddress) {
                    "$subText · $senderAddress"
                } else {
                    subText
                }
                bigTextStyle.setSummaryText(summary)
            }

            val builder = NotificationCompat.Builder(context, NOTIF_CHANNEL_SMS)
                .setSmallIcon(R.drawable.ic_notif_call)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(bigTextStyle)
                .setContentIntent(openPi)
                .setAutoCancel(true)
                .setOnlyAlertOnce(silentUpdate)
                .setSilent(silentUpdate)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

            if (subText != null) {
                builder.setSubText(subText)
            }
            if (isSpam) {
                builder.setColor(0xFFDC2626.toInt())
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
