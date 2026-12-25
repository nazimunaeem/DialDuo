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
import android.net.Uri
import android.os.Build
import android.provider.Telephony
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import com.ipdial.MainActivity
import com.ipdial.R
import com.ipdial.data.sms.SmsSmartExtractor
import com.ipdial.data.sms.SmsTrueNameHelper
import com.ipdial.data.truename.TrueNameEntry
import com.ipdial.data.truename.TrueNameRepository
import com.ipdial.service.CallerNameResolver
import com.ipdial.service.CallerNameSource
import com.ipdial.service.NOTIF_CHANNEL_SMS
import com.ipdial.service.NOTIF_CHANNEL_SMS_OTP
import com.ipdial.service.createNotificationChannels

object SmsNotificationHelper {

    const val ACTION_OPEN_SMS_THREAD = "com.ipdial.ACTION_OPEN_SMS_THREAD"
    const val EXTRA_THREAD_ID = "extra_sms_thread_id"
    const val EXTRA_ADDRESS = "extra_sms_address"
    const val EXTRA_DISPLAY_NAME = "extra_sms_display_name"
    private const val NOTIF_ID_SMS_BASE = 30000
    private const val SMS_GROUP_KEY = "com.ipdial.sms.GROUP_MESSAGES"

    private const val COLOR_SMS_TEAL = 0xFF00897B.toInt()
    private const val COLOR_OTP_BLUE = 0xFF0284C7.toInt()
    private const val COLOR_SPAM_RED = 0xFFDC2626.toInt()

    private data class UnreadMsg(val body: String, val timestampMs: Long)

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
        subscriptionId: Int = -1,
        timestampMs: Long = System.currentTimeMillis(),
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
            val trueNameSubText = SmsTrueNameHelper.formatNotificationSubText(
                isTrueName = isTrueName,
                isSpam = isSpam,
                spamScore = spamScore
            )
            val smart = SmsSmartExtractor.analyze(body, senderAddress)
            val isOtp = smart.otpCode != null && !isSpam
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

            val accentColor = when {
                isSpam -> COLOR_SPAM_RED
                isOtp -> COLOR_OTP_BLUE
                else -> COLOR_SMS_TEAL
            }
            val channelId = if (isOtp) NOTIF_CHANNEL_SMS_OTP else NOTIF_CHANNEL_SMS

            val badgeText = when {
                isSpam -> "!"
                isOtp -> "OTP"
                else -> resolvedName.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "#"
            }
            val avatarBitmap = createCircularBadgeBitmap(
                text = badgeText,
                bgColor = accentColor,
                sizePx = (context.resources.displayMetrics.density * 48f).toInt().coerceAtLeast(96),
                compactText = badgeText.length > 1
            )

            val builder = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(R.drawable.ic_notif_sms)
                .setLargeIcon(avatarBitmap)
                .setColor(accentColor)
                .setContentIntent(openPi)
                .setAutoCancel(true)
                .setOnlyAlertOnce(silentUpdate)
                .setSilent(silentUpdate)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setGroup(SMS_GROUP_KEY)
                .setWhen(timestampMs)
                .setShowWhen(true)

            if (isOtp) {
                val otp = smart.otpCode!!
                val otpTitle = "OTP: $otp"
                val sub = if (trueNameSubText != null) "$resolvedName · $trueNameSubText" else resolvedName
                val bigText = NotificationCompat.BigTextStyle()
                    .setBigContentTitle("$otpTitle · $resolvedName")
                    .bigText(body)
                    .setSummaryText("Verification code")

                builder
                    .setContentTitle(otpTitle)
                    .setContentText(body)
                    .setSubText(sub)
                    .setStyle(bigText)

                // Primary action: one-tap copy OTP
                builder.addAction(0, "Copy $otp", buildCopyOtpPendingIntent(context, notifId, otp))

                if (threadId >= 0L) {
                    builder.addAction(0, "Mark read", buildMarkReadPendingIntent(context, notifId, threadId))
                }
            } else {
                val displayTitle = SmsTrueNameHelper.formatNotificationTitle(
                    resolvedName = resolvedName,
                    senderAddress = senderAddress,
                    isSpam = isSpam,
                    spamScore = spamScore
                )
                val unreadHistory = loadRecentUnreadMessages(context, threadId, body, timestampMs)
                val senderPerson = Person.Builder()
                    .setName(displayTitle)
                    .setIcon(IconCompat.createWithBitmap(avatarBitmap))
                    .setKey(senderAddress.ifBlank { displayTitle })
                    .build()
                val mePerson = Person.Builder().setName("You").build()

                val messagingStyle = NotificationCompat.MessagingStyle(mePerson)
                if (unreadHistory.size > 1) {
                    messagingStyle.setConversationTitle(displayTitle)
                }
                unreadHistory.forEach { msg ->
                    messagingStyle.addMessage(msg.body, msg.timestampMs, senderPerson)
                }

                builder
                    .setContentTitle(displayTitle)
                    .setContentText(body)
                    .setStyle(messagingStyle)
                    .setNumber(unreadHistory.size)

                val sub = when {
                    trueNameSubText != null -> trueNameSubText
                    senderAddress.isNotBlank() && resolvedName != senderAddress -> senderAddress
                    else -> "SMS"
                }
                builder.setSubText(sub)

                // Action 1: Inline Reply (only for numeric phone numbers, not alphanumeric senders)
                val canReply = senderAddress.isNotBlank() && !senderAddress.any(Char::isLetter) && senderAddress.any(Char::isDigit)
                if (canReply && !isSpam) {
                    val remoteInput = RemoteInput.Builder(SmsActionReceiver.KEY_TEXT_REPLY)
                        .setLabel("Reply to $resolvedName")
                        .build()
                    val replyIntent = Intent(context, SmsActionReceiver::class.java).apply {
                        action = SmsActionReceiver.ACTION_INLINE_REPLY
                        putExtra(SmsActionReceiver.EXTRA_THREAD_ID, threadId)
                        putExtra(SmsActionReceiver.EXTRA_ADDRESS, senderAddress)
                        putExtra(SmsActionReceiver.EXTRA_SUB_ID, subscriptionId)
                        putExtra(SmsActionReceiver.EXTRA_NOTIF_ID, notifId)
                    }
                    val replyFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                    } else {
                        PendingIntent.FLAG_UPDATE_CURRENT
                    }
                    val replyPi = PendingIntent.getBroadcast(
                        context,
                        notifId + 3,
                        replyIntent,
                        replyFlags
                    )
                    val replyAction = NotificationCompat.Action.Builder(
                        0,
                        "Reply",
                        replyPi
                    )
                        .addRemoteInput(remoteInput)
                        .setAllowGeneratedReplies(true)
                        .build()
                    builder.addAction(replyAction)
                }

                // Action 2: Mark read
                if (threadId >= 0L) {
                    builder.addAction(0, "Mark read", buildMarkReadPendingIntent(context, notifId, threadId))
                }

                // Action 3: Smart contextual action (Map / Link / Copy TrxID / Call)
                when {
                    smart.url != null -> {
                        val label = if (smart.isMapsUrl) "Open Map" else "Open Link"
                        val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(smart.url)).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                        val viewPi = PendingIntent.getActivity(
                            context,
                            notifId + 4,
                            viewIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        builder.addAction(0, label, viewPi)
                    }
                    smart.referenceCode != null -> {
                        val ref = smart.referenceCode
                        val copyRefIntent = Intent(context, SmsActionReceiver::class.java).apply {
                            action = SmsActionReceiver.ACTION_COPY_TEXT
                            putExtra(SmsActionReceiver.EXTRA_COPY_LABEL, "Reference")
                            putExtra(SmsActionReceiver.EXTRA_COPY_VALUE, ref)
                            putExtra(SmsActionReceiver.EXTRA_NOTIF_ID, notifId)
                        }
                        val copyRefPi = PendingIntent.getBroadcast(
                            context,
                            notifId + 5,
                            copyRefIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        builder.addAction(0, "Copy $ref", copyRefPi)
                    }
                    smart.callbackNumber != null -> {
                        val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${smart.callbackNumber}")).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                        val dialPi = PendingIntent.getActivity(
                            context,
                            notifId + 6,
                            dialIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        builder.addAction(0, "Call ${smart.callbackNumber}", dialPi)
                    }
                    eligibleForTrueName -> {
                        val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$senderAddress")).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                        val dialPi = PendingIntent.getActivity(
                            context,
                            notifId + 6,
                            dialIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        builder.addAction(0, "Call back", dialPi)
                    }
                }
            }

            nm.notify(notifId, builder.build())
        } catch (t: Throwable) {
            Log.w("SmsNotificationHelper", "Failed to show SMS notification: ${t.message}")
        }
    }

    private fun buildCopyOtpPendingIntent(context: Context, notifId: Int, otp: String): PendingIntent {
        val copyIntent = Intent(context, SmsActionReceiver::class.java).apply {
            action = SmsActionReceiver.ACTION_COPY_OTP
            putExtra(SmsActionReceiver.EXTRA_OTP_CODE, otp)
            putExtra(SmsActionReceiver.EXTRA_NOTIF_ID, notifId)
        }
        return PendingIntent.getBroadcast(
            context,
            notifId + 1,
            copyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildMarkReadPendingIntent(context: Context, notifId: Int, threadId: Long): PendingIntent {
        val readIntent = Intent(context, SmsActionReceiver::class.java).apply {
            action = SmsActionReceiver.ACTION_MARK_READ
            putExtra(SmsActionReceiver.EXTRA_THREAD_ID, threadId)
            putExtra(SmsActionReceiver.EXTRA_NOTIF_ID, notifId)
        }
        return PendingIntent.getBroadcast(
            context,
            notifId + 2,
            readIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun loadRecentUnreadMessages(
        context: Context,
        threadId: Long,
        fallbackBody: String,
        fallbackTimestampMs: Long
    ): List<UnreadMsg> {
        if (threadId < 0L) return listOf(UnreadMsg(fallbackBody, fallbackTimestampMs))
        val results = ArrayList<UnreadMsg>(5)
        runCatching {
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms.BODY, Telephony.Sms.DATE),
                "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.READ} = 0 AND ${Telephony.Sms.TYPE} = ?",
                arrayOf(threadId.toString(), Telephony.Sms.MESSAGE_TYPE_INBOX.toString()),
                "${Telephony.Sms.DATE} DESC"
            )?.use { cursor ->
                val idxBody = cursor.getColumnIndex(Telephony.Sms.BODY)
                val idxDate = cursor.getColumnIndex(Telephony.Sms.DATE)
                while (cursor.moveToNext() && results.size < 5) {
                    val b = if (idxBody >= 0) cursor.getString(idxBody).orEmpty() else ""
                    val d = if (idxDate >= 0) cursor.getLong(idxDate) else fallbackTimestampMs
                    if (b.isNotBlank()) results.add(UnreadMsg(b, d))
                }
            }
        }
        if (results.isEmpty()) {
            return listOf(UnreadMsg(fallbackBody, fallbackTimestampMs))
        }
        return results.reversed()
    }

    private fun createCircularBadgeBitmap(
        text: String,
        bgColor: Int,
        sizePx: Int,
        compactText: Boolean
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val radius = sizePx / 2f
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = bgColor
            style = Paint.Style.FILL
        }
        canvas.drawCircle(radius, radius, radius, bgPaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = if (compactText) sizePx * 0.30f else sizePx * 0.44f
        }
        val yOffset = radius - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(text, radius, yOffset, textPaint)
        return bitmap
    }
}
