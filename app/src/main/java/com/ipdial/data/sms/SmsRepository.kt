package com.ipdial.data.sms

import android.app.PendingIntent
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.util.Log
import com.ipdial.data.model.Contact
import com.ipdial.data.truename.TrueNameEntry
import com.ipdial.data.truename.TrueNameUtils
import com.ipdial.service.sms.DefaultSmsHelper
import com.ipdial.service.sms.SmsActionReceiver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

sealed interface SmsSendResult {
    data class Sent(val threadId: Long, val messageId: Long?) : SmsSendResult
    data class Failed(val reason: String) : SmsSendResult
}

/**
 * Android Telephony SMS provider repository.
 * Strictly reads/writes the device SMS store and dispatches SMS strictly over cellular SIMs.
 */
object SmsRepository {

    private const val TAG = "SmsRepository"
    private const val PREFS_DRAFTS = "dialduo_sms_drafts"

    private val _refreshTrigger = MutableStateFlow(0L)
    val refreshTrigger: StateFlow<Long> = _refreshTrigger.asStateFlow()

    private val _unreadCount = MutableStateFlow(0)
    val unreadCount: StateFlow<Int> = _unreadCount.asStateFlow()

    fun notifyChanged() {
        _refreshTrigger.value = System.currentTimeMillis()
    }

    suspend fun loadConversations(
        context: Context,
        contacts: List<Contact>,
        trueNameCache: Map<String, TrueNameEntry> = emptyMap(),
        countryIso: String = "BD"
    ): List<SmsConversation> = withContext(Dispatchers.IO) {
        if (!DefaultSmsHelper.hasReadSmsPermission(context) && !DefaultSmsHelper.isDefaultSmsApp(context)) {
            _unreadCount.value = 0
            return@withContext emptyList()
        }

        val contactByKey = HashMap<String, Contact>(contacts.size * 2)
        for (c in contacts) {
            for (n in c.numbers) {
                val key = SmsAddressMatcher.normalizeKey(n)
                if (key.isNotEmpty() && !contactByKey.containsKey(key)) {
                    contactByKey[key] = c
                }
            }
        }

        data class Accumulator(
            val threadId: Long,
            val address: String,
            val snippet: String,
            val timestampMs: Long,
            val subscriptionId: Int,
            val isOutgoingLast: Boolean,
            var unreadCount: Int = 0,
            var messageCount: Int = 0,
            var latestOtpCode: String? = null
        )

        val byThread = LinkedHashMap<Long, Accumulator>()
        val projection = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.THREAD_ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
            Telephony.Sms.READ,
            Telephony.Sms.TYPE,
            Telephony.Sms.SUBSCRIPTION_ID
        )

        runCatching {
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                projection,
                null,
                null,
                "${Telephony.Sms.DATE} DESC"
            )?.use { cursor ->
                val idxThread = cursor.getColumnIndex(Telephony.Sms.THREAD_ID)
                val idxAddress = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val idxBody = cursor.getColumnIndex(Telephony.Sms.BODY)
                val idxDate = cursor.getColumnIndex(Telephony.Sms.DATE)
                val idxRead = cursor.getColumnIndex(Telephony.Sms.READ)
                val idxType = cursor.getColumnIndex(Telephony.Sms.TYPE)
                val idxSub = cursor.getColumnIndex(Telephony.Sms.SUBSCRIPTION_ID)

                var scanned = 0
                val maxScan = 1500
                while (cursor.moveToNext() && scanned < maxScan) {
                    scanned++
                    val threadId = if (idxThread >= 0) cursor.getLong(idxThread) else -1L
                    if (threadId < 0L) continue
                    val address = if (idxAddress >= 0) cursor.getString(idxAddress).orEmpty().trim() else ""
                    val body = if (idxBody >= 0) cursor.getString(idxBody).orEmpty() else ""
                    val date = if (idxDate >= 0) cursor.getLong(idxDate) else 0L
                    val read = if (idxRead >= 0) cursor.getInt(idxRead) == 1 else true
                    val type = if (idxType >= 0) cursor.getInt(idxType) else Telephony.Sms.MESSAGE_TYPE_INBOX
                    val subId = if (idxSub >= 0) cursor.getInt(idxSub) else -1

                    val acc = byThread[threadId]
                    if (acc == null) {
                        val otp = if (type == Telephony.Sms.MESSAGE_TYPE_INBOX) SmsOtpExtractor.extractOtp(body) else null
                        byThread[threadId] = Accumulator(
                            threadId = threadId,
                            address = address.ifBlank { "Unknown" },
                            snippet = body.replace('\n', ' ').trim(),
                            timestampMs = date,
                            subscriptionId = subId,
                            isOutgoingLast = type != Telephony.Sms.MESSAGE_TYPE_INBOX,
                            unreadCount = if (!read && type == Telephony.Sms.MESSAGE_TYPE_INBOX) 1 else 0,
                            messageCount = 1,
                            latestOtpCode = otp
                        )
                    } else {
                        acc.messageCount += 1
                        if (!read && type == Telephony.Sms.MESSAGE_TYPE_INBOX) {
                            acc.unreadCount += 1
                        }
                        if (acc.latestOtpCode == null && acc.messageCount <= 3 && type == Telephony.Sms.MESSAGE_TYPE_INBOX) {
                            acc.latestOtpCode = SmsOtpExtractor.extractOtp(body)
                        }
                    }
                }
            }
        }.onFailure { t ->
            Log.w(TAG, "Failed to query SMS conversations: ${t.message}")
        }

        val conversations = byThread.values.map { acc ->
            val key = SmsAddressMatcher.normalizeKey(acc.address)
            val matchedContact = if (key.isNotEmpty()) contactByKey[key] else null
            val trueNameEntry = if (
                matchedContact == null &&
                trueNameCache.isNotEmpty() &&
                SmsTrueNameHelper.isEligibleSender(acc.address)
            ) {
                TrueNameUtils.lookupCandidateKeys(acc.address, countryIso)
                    .firstNotNullOfOrNull { candidate -> trueNameCache[candidate] }
            } else {
                null
            }
            val displayName = matchedContact?.name?.takeIf { it.isNotBlank() }
                ?: trueNameEntry?.callerName?.takeIf { it.isNotBlank() }
                ?: acc.address
            val photoUri = matchedContact?.photoUri
            val hasTrueName = matchedContact == null && trueNameEntry?.callerName?.isNotBlank() == true

            SmsConversation(
                threadId = acc.threadId,
                address = acc.address,
                displayName = displayName,
                snippet = acc.snippet,
                timestampMs = acc.timestampMs,
                unreadCount = acc.unreadCount,
                messageCount = acc.messageCount,
                subscriptionId = acc.subscriptionId,
                isOtp = acc.latestOtpCode != null,
                otpCode = acc.latestOtpCode,
                isSavedContact = matchedContact != null,
                isTrueName = hasTrueName,
                trueNameSpamScore = if (hasTrueName) trueNameEntry?.spamScore ?: 0 else 0,
                trueNameIsSpam = if (hasTrueName) trueNameEntry?.isSpam ?: false else false,
                trueNameSpamType = if (hasTrueName) trueNameEntry?.spamType.orEmpty() else "",
                trueNameAddress = if (hasTrueName) trueNameEntry?.address.orEmpty() else "",
                trueNameImageUrl = if (hasTrueName) trueNameEntry?.imageUrl.orEmpty() else "",
                contactId = matchedContact?.id.orEmpty(),
                contactPhotoUri = photoUri,
                isOutgoingLast = acc.isOutgoingLast
            )
        }
        _unreadCount.value = conversations.sumOf { it.unreadCount }
        conversations
    }

    suspend fun loadMessages(context: Context, threadId: Long): List<SmsMessage> = withContext(Dispatchers.IO) {
        if (threadId < 0L) return@withContext emptyList()
        if (!DefaultSmsHelper.hasReadSmsPermission(context) && !DefaultSmsHelper.isDefaultSmsApp(context)) {
            return@withContext emptyList()
        }
        val list = ArrayList<SmsMessage>()
        val projection = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.THREAD_ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
            Telephony.Sms.TYPE,
            Telephony.Sms.READ,
            Telephony.Sms.SUBSCRIPTION_ID,
            Telephony.Sms.STATUS
        )
        runCatching {
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                projection,
                "${Telephony.Sms.THREAD_ID} = ?",
                arrayOf(threadId.toString()),
                "${Telephony.Sms.DATE} ASC"
            )?.use { cursor ->
                val idxId = cursor.getColumnIndex(Telephony.Sms._ID)
                val idxThread = cursor.getColumnIndex(Telephony.Sms.THREAD_ID)
                val idxAddress = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val idxBody = cursor.getColumnIndex(Telephony.Sms.BODY)
                val idxDate = cursor.getColumnIndex(Telephony.Sms.DATE)
                val idxType = cursor.getColumnIndex(Telephony.Sms.TYPE)
                val idxRead = cursor.getColumnIndex(Telephony.Sms.READ)
                val idxSub = cursor.getColumnIndex(Telephony.Sms.SUBSCRIPTION_ID)
                val idxStatus = cursor.getColumnIndex(Telephony.Sms.STATUS)

                while (cursor.moveToNext()) {
                    val body = if (idxBody >= 0) cursor.getString(idxBody).orEmpty() else ""
                    val type = if (idxType >= 0) cursor.getInt(idxType) else Telephony.Sms.MESSAGE_TYPE_INBOX
                    list.add(
                        SmsMessage(
                            id = if (idxId >= 0) cursor.getLong(idxId) else -1L,
                            threadId = if (idxThread >= 0) cursor.getLong(idxThread) else threadId,
                            address = if (idxAddress >= 0) cursor.getString(idxAddress).orEmpty() else "",
                            body = body,
                            timestampMs = if (idxDate >= 0) cursor.getLong(idxDate) else 0L,
                            type = type,
                            read = if (idxRead >= 0) cursor.getInt(idxRead) == 1 else true,
                            subscriptionId = if (idxSub >= 0) cursor.getInt(idxSub) else -1,
                            status = if (idxStatus >= 0) cursor.getInt(idxStatus) else -1,
                            otpCode = if (type == Telephony.Sms.MESSAGE_TYPE_INBOX) SmsOtpExtractor.extractOtp(body) else null
                        )
                    )
                }
            }
        }.onFailure { t ->
            Log.w(TAG, "Failed to load messages for thread $threadId: ${t.message}")
        }
        list
    }

    suspend fun resolveOrCreateThreadId(context: Context, address: String): Long = withContext(Dispatchers.IO) {
        val clean = address.trim()
        if (clean.isEmpty()) return@withContext -1L
        runCatching { Telephony.Threads.getOrCreateThreadId(context, clean) }.getOrDefault(-1L)
    }

    suspend fun findThreadIdForAddress(context: Context, address: String): Long = withContext(Dispatchers.IO) {
        if (!DefaultSmsHelper.hasReadSmsPermission(context) && !DefaultSmsHelper.isDefaultSmsApp(context)) {
            return@withContext -1L
        }
        val clean = address.trim()
        if (clean.isEmpty()) return@withContext -1L
        val direct = runCatching { Telephony.Threads.getOrCreateThreadId(context, clean) }.getOrDefault(-1L)
        if (direct >= 0L) return@withContext direct
        val targetKey = SmsAddressMatcher.normalizeKey(clean)
        if (targetKey.isEmpty()) return@withContext -1L
        runCatching {
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms.THREAD_ID, Telephony.Sms.ADDRESS),
                null,
                null,
                "${Telephony.Sms.DATE} DESC"
            )?.use { cursor ->
                val idxThread = cursor.getColumnIndex(Telephony.Sms.THREAD_ID)
                val idxAddr = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                while (cursor.moveToNext()) {
                    val addr = if (idxAddr >= 0) cursor.getString(idxAddr).orEmpty() else ""
                    if (SmsAddressMatcher.normalizeKey(addr) == targetKey) {
                        return@use if (idxThread >= 0) cursor.getLong(idxThread) else -1L
                    }
                }
                -1L
            } ?: -1L
        }.getOrDefault(-1L)
    }

    private fun resolveSmsManager(context: Context, subscriptionId: Int): SmsManager {
        val validSubId = subscriptionId.takeIf {
            it != SubscriptionManager.INVALID_SUBSCRIPTION_ID && it >= 0
        } ?: SmsManager.getDefaultSmsSubscriptionId()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val base = context.getSystemService(SmsManager::class.java)
            if (base != null && validSubId >= 0) {
                runCatching { base.createForSubscriptionId(validSubId) }.getOrDefault(base)
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getDefault()
            }
        } else {
            @Suppress("DEPRECATION")
            if (validSubId >= 0) {
                runCatching { SmsManager.getSmsManagerForSubscriptionId(validSubId) }
                    .getOrDefault(SmsManager.getDefault())
            } else {
                SmsManager.getDefault()
            }
        }
    }

    suspend fun sendSms(
        context: Context,
        address: String,
        body: String,
        subscriptionId: Int
    ): SmsSendResult = withContext(Dispatchers.IO) {
        val cleanAddress = address.trim()
        val cleanBody = body.trim()
        if (cleanAddress.isEmpty()) return@withContext SmsSendResult.Failed("Recipient number is empty.")
        if (cleanBody.isEmpty()) return@withContext SmsSendResult.Failed("Message is empty.")
        if (!DefaultSmsHelper.hasSendSmsPermission(context) && !DefaultSmsHelper.isDefaultSmsApp(context)) {
            return@withContext SmsSendResult.Failed("Grant SMS permission or set DialDuo as Default SMS app.")
        }

        val effectiveSubId = subscriptionId.takeIf {
            it != SubscriptionManager.INVALID_SUBSCRIPTION_ID && it >= 0
        } ?: SmsManager.getDefaultSmsSubscriptionId()
        val threadId = resolveOrCreateThreadId(context, cleanAddress)
        var insertedId: Long? = null

        if (DefaultSmsHelper.isDefaultSmsApp(context)) {
            val values = ContentValues().apply {
                put(Telephony.Sms.ADDRESS, cleanAddress)
                put(Telephony.Sms.BODY, cleanBody)
                put(Telephony.Sms.DATE, System.currentTimeMillis())
                put(Telephony.Sms.READ, 1)
                put(Telephony.Sms.SEEN, 1)
                put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_OUTBOX)
                if (threadId >= 0L) put(Telephony.Sms.THREAD_ID, threadId)
                if (effectiveSubId >= 0) put(Telephony.Sms.SUBSCRIPTION_ID, effectiveSubId)
            }
            val uri = runCatching {
                context.contentResolver.insert(Telephony.Sms.Sent.CONTENT_URI, values)
            }.getOrNull()
            insertedId = uri?.lastPathSegment?.toLongOrNull()
            notifyChanged()
        }

        try {
            val smsManager = resolveSmsManager(context, effectiveSubId)
            val parts = smsManager.divideMessage(cleanBody)
            val sentIntents = ArrayList<PendingIntent>(parts.size)
            for (i in parts.indices) {
                val intent = Intent(context, SmsActionReceiver::class.java).apply {
                    action = SmsActionReceiver.ACTION_SMS_SENT
                    putExtra(SmsActionReceiver.EXTRA_MESSAGE_ID, insertedId ?: -1L)
                }
                val requestCode = ((insertedId ?: System.currentTimeMillis()).toInt() and 0xFFFF) + i * 17
                sentIntents.add(
                    PendingIntent.getBroadcast(
                        context,
                        requestCode,
                        intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                )
            }
            if (parts.size <= 1) {
                smsManager.sendTextMessage(cleanAddress, null, cleanBody, sentIntents.firstOrNull(), null)
            } else {
                smsManager.sendMultipartTextMessage(cleanAddress, null, parts, sentIntents, null)
            }
            SmsSendResult.Sent(threadId = threadId, messageId = insertedId)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to send SMS to $cleanAddress: ${t.message}", t)
            if (insertedId != null && DefaultSmsHelper.isDefaultSmsApp(context)) {
                updateMessageType(context, insertedId, Telephony.Sms.MESSAGE_TYPE_FAILED)
            }
            notifyChanged()
            SmsSendResult.Failed(t.message ?: "Could not send SMS.")
        }
    }

    fun updateMessageType(context: Context, messageId: Long, messageType: Int) {
        if (messageId < 0L || !DefaultSmsHelper.isDefaultSmsApp(context)) return
        runCatching {
            val uri = ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, messageId)
            val values = ContentValues().apply {
                put(Telephony.Sms.TYPE, messageType)
            }
            context.contentResolver.update(uri, values, null, null)
            notifyChanged()
        }.onFailure { t ->
            Log.w(TAG, "Failed to update SMS $messageId type: ${t.message}")
        }
    }

    fun markThreadRead(context: Context, threadId: Long, read: Boolean = true): Boolean {
        if (threadId < 0L) return false
        if (read) {
            com.ipdial.service.sms.SmsNotificationHelper.cancelSmsNotification(context, threadId = threadId)
        }
        if (!DefaultSmsHelper.isDefaultSmsApp(context)) return false
        return runCatching {
            val values = ContentValues().apply {
                put(Telephony.Sms.READ, if (read) 1 else 0)
                if (read) put(Telephony.Sms.SEEN, 1)
            }
            val updated = context.contentResolver.update(
                Telephony.Sms.CONTENT_URI,
                values,
                "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.READ} = ?",
                arrayOf(threadId.toString(), if (read) "0" else "1")
            )
            if (updated > 0) notifyChanged()
            updated > 0
        }.getOrDefault(false)
    }

    fun deleteThread(context: Context, threadId: Long): Boolean {
        if (threadId < 0L || !DefaultSmsHelper.isDefaultSmsApp(context)) return false
        return runCatching {
            val deleted = context.contentResolver.delete(
                Telephony.Sms.CONTENT_URI,
                "${Telephony.Sms.THREAD_ID} = ?",
                arrayOf(threadId.toString())
            )
            if (deleted > 0) notifyChanged()
            deleted > 0
        }.getOrDefault(false)
    }

    fun deleteMessage(context: Context, messageId: Long): Boolean {
        if (messageId < 0L || !DefaultSmsHelper.isDefaultSmsApp(context)) return false
        return runCatching {
            val uri = ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, messageId)
            val deleted = context.contentResolver.delete(uri, null, null)
            if (deleted > 0) notifyChanged()
            deleted > 0
        }.getOrDefault(false)
    }

    fun saveDraft(context: Context, key: String, text: String) {
        if (key.isBlank()) return
        val prefs = context.getSharedPreferences(PREFS_DRAFTS, Context.MODE_PRIVATE)
        if (text.isBlank()) {
            prefs.edit().remove(key).apply()
        } else {
            prefs.edit().putString(key, text).apply()
        }
    }

    fun loadDraft(context: Context, key: String): String {
        if (key.isBlank()) return ""
        return context.getSharedPreferences(PREFS_DRAFTS, Context.MODE_PRIVATE)
            .getString(key, "")
            .orEmpty()
    }
}
