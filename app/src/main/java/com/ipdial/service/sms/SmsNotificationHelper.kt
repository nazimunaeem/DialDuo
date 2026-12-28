package com.ipdial.service.sms

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import com.ipdial.MainActivity
import com.ipdial.R
import com.ipdial.data.sms.SmsNotificationStyle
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
    private const val EXTRA_IS_SMS_NOTIF = "extra_is_sms_notif"
    private const val NOTIF_ID_SMS_BASE = 30000
    private const val SMS_NOTIF_GROUP = "com.ipdial.SMS_MESSAGES"

    fun notificationIdForAddress(senderAddress: String): Int =
        NOTIF_ID_SMS_BASE + (senderAddress.hashCode() and 0x7FFF)

    fun cancelSmsNotification(context: Context, threadId: Long = -1L, address: String = "") {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (address.isNotBlank()) {
                nm.cancel(notificationIdForAddress(address))
            }
            nm.activeNotifications.forEach { sbn ->
                val notif = sbn.notification ?: return@forEach
                val isSmsNotif = notif.channelId == NOTIF_CHANNEL_SMS ||
                    notif.extras?.getBoolean(EXTRA_IS_SMS_NOTIF, false) == true
                if (!isSmsNotif) return@forEach
                val storedThreadId = notif.extras?.getLong(EXTRA_THREAD_ID, -1L) ?: -1L
                val storedAddress = notif.extras?.getString(EXTRA_ADDRESS).orEmpty()
                val matchesThread = threadId >= 0L && storedThreadId == threadId
                val matchesAddress = address.isNotBlank() && storedAddress.isNotBlank() &&
                    com.ipdial.data.sms.SmsAddressMatcher.matches(storedAddress, address)
                if (matchesThread || matchesAddress) {
                    nm.cancel(sbn.tag, sbn.id)
                }
            }
        } catch (t: Throwable) {
            Log.w("SmsNotificationHelper", "Failed to cancel SMS notification: ${t.message}")
        }
    }

    fun cancelAllSmsNotifications(context: Context) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            nm.activeNotifications.forEach { sbn ->
                val notif = sbn.notification ?: return@forEach
                val isSmsNotif = notif.channelId == NOTIF_CHANNEL_SMS ||
                    notif.extras?.getBoolean(EXTRA_IS_SMS_NOTIF, false) == true
                if (isSmsNotif) {
                    nm.cancel(sbn.tag, sbn.id)
                }
            }
        } catch (t: Throwable) {
            Log.w("SmsNotificationHelper", "Failed to cancel all SMS notifications: ${t.message}")
        }
    }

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
        silentUpdate: Boolean = false,
        timestampMs: Long = System.currentTimeMillis()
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
            val activeTrueName = if (!isContact) validTrueName else null
            val isTrueName = activeTrueName != null
            val isSpam = activeTrueName != null &&
                SmsTrueNameHelper.isSpamEntry(activeTrueName.isSpam, activeTrueName.spamScore)
            val spamScore = activeTrueName?.spamScore ?: 0

            val resolvedName = when {
                overrideContact != null -> overrideContact
                cachedResolved.source == CallerNameSource.CONTACT && cachedResolved.hasResolvedName -> cachedResolved.name
                activeTrueName != null -> activeTrueName.callerName
                else -> senderAddress.ifBlank { "New Message" }
            }
            val title = SmsTrueNameHelper.formatNotificationTitle(
                resolvedName = resolvedName,
                senderAddress = senderAddress,
                isSpam = isSpam,
                spamScore = spamScore
            )
            val trueNameSubText = SmsTrueNameHelper.formatNotificationSubText(
                isTrueName = isTrueName,
                isSpam = isSpam,
                spamScore = spamScore
            )
            val otpCode = SmsOtpExtractor.extractOtp(body)
            val subText = SmsNotificationStyle.resolveSubText(
                trueNameSubText = trueNameSubText,
                hasOtp = otpCode != null
            )
            val accentColor = SmsNotificationStyle.resolveAccentColor(
                isSpam = isSpam,
                hasOtp = otpCode != null
            )
            val avatarLabel = SmsNotificationStyle.resolveAvatarLabel(
                displayName = resolvedName,
                isSpam = isSpam
            )
            val avatarBitmap = createSenderAvatarBitmap(
                label = avatarLabel,
                backgroundColor = accentColor
            )
            val notifId = notificationIdForAddress(senderAddress)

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

            val extras = android.os.Bundle().apply {
                putBoolean(EXTRA_IS_SMS_NOTIF, true)
                putLong(EXTRA_THREAD_ID, threadId)
                putString(EXTRA_ADDRESS, senderAddress)
            }

            val builder = NotificationCompat.Builder(context, NOTIF_CHANNEL_SMS)
                .setSmallIcon(R.drawable.ic_notif_sms)
                .setColor(accentColor)
                .setLargeIcon(avatarBitmap)
                .setContentTitle(title)
                .setContentText(body)
                .setContentIntent(openPi)
                .setExtras(extras)
                .setWhen(timestampMs)
                .setShowWhen(true)
                .setGroup(SMS_NOTIF_GROUP)
                .setAutoCancel(true)
                .setOnlyAlertOnce(silentUpdate)
                .setSilent(silentUpdate)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

            if (subText != null) {
                builder.setSubText(subText)
            }

            try {
                val mePerson = Person.Builder().setName("You").build()
                val senderPerson = Person.Builder()
                    .setName(title)
                    .setKey(senderAddress.ifBlank { title })
                    .setIcon(IconCompat.createWithBitmap(avatarBitmap))
                    .build()
                val messagingStyle = NotificationCompat.MessagingStyle(mePerson)
                    .addMessage(body, timestampMs, senderPerson)
                if (isTrueName && senderAddress.isNotBlank() && resolvedName != senderAddress) {
                    messagingStyle.setConversationTitle("$title · $senderAddress")
                }
                builder.setStyle(messagingStyle)
            } catch (_: Throwable) {
                val bigTextStyle = NotificationCompat.BigTextStyle().bigText(body)
                if (subText != null) {
                    val summary = if (isTrueName && senderAddress.isNotBlank() && resolvedName != senderAddress) {
                        "$subText · $senderAddress"
                    } else {
                        subText
                    }
                    bigTextStyle.setSummaryText(summary)
                }
                builder.setStyle(bigTextStyle)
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

    private fun createSenderAvatarBitmap(label: String, backgroundColor: Int): Bitmap {
        val sizePx = 128
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val center = sizePx / 2f

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = backgroundColor
            style = Paint.Style.FILL
        }
        canvas.drawCircle(center, center, center, bgPaint)

        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(60, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        canvas.drawCircle(center, center, center - 4f, ringPaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = if (label.length >= 2) 48f else 56f
        }
        val baseline = center - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(label, center, baseline, textPaint)

        return bitmap
    }
}

