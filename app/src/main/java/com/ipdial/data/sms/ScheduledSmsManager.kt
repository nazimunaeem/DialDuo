package com.ipdial.data.sms

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.ipdial.MainActivity
import com.ipdial.R
import com.ipdial.service.NOTIF_CHANNEL_SMS
import com.ipdial.service.createNotificationChannels
import com.ipdial.service.sms.ScheduledSmsReceiver
import com.ipdial.service.sms.SmsNotificationHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

data class ScheduledSms(
    val id: String,
    val address: String,
    val displayName: String,
    val body: String,
    val subscriptionId: Int,
    val scheduledAtMs: Long,
    val createdAtMs: Long = System.currentTimeMillis()
)

/**
 * Pure JVM-testable helpers for scheduled SMS validation, presets, and thread filtering.
 */
object SmsScheduleHelper {
    const val MIN_LEAD_MS = 15_000L

    fun isValidFutureTime(scheduledAtMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean =
        scheduledAtMs >= nowMs + MIN_LEAD_MS

    fun filterForAddress(items: List<ScheduledSms>, address: String): List<ScheduledSms> {
        val targetKey = SmsAddressMatcher.normalizeKey(address)
        if (targetKey.isEmpty()) return emptyList()
        return items
            .filter { SmsAddressMatcher.normalizeKey(it.address) == targetKey }
            .sortedBy { it.scheduledAtMs }
    }

    fun computeTonight8PmMs(nowMs: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 20)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= nowMs + MIN_LEAD_MS) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    fun computeTomorrow9AmMs(nowMs: Long = System.currentTimeMillis()): Long {
        return Calendar.getInstance().apply {
            timeInMillis = nowMs
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 9)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    fun formatScheduledShort(timestampMs: Long): String {
        return SimpleDateFormat("EEE, d MMM · h:mm a", Locale.getDefault()).format(Date(timestampMs))
    }
}

/**
 * Manages persisted scheduled SMS messages and dispatches them via AlarmManager.
 */
object ScheduledSmsManager {

    private const val TAG = "ScheduledSmsManager"
    private const val PREFS_NAME = "dialduo_scheduled_sms"
    private const val KEY_ITEMS = "items_json"
    private const val NOTIF_ID_SCHEDULED_BASE = 34000
    private const val OVERDUE_AUTO_SEND_WINDOW_MS = 5 * 60_000L

    private val _items = MutableStateFlow<List<ScheduledSms>>(emptyList())
    private var initialized = false

    fun scheduledFlow(context: Context): StateFlow<List<ScheduledSms>> {
        ensureLoaded(context.applicationContext)
        return _items.asStateFlow()
    }

    @Synchronized
    private fun ensureLoaded(context: Context) {
        if (!initialized) {
            _items.value = readFromPrefs(context)
            initialized = true
        }
    }

    fun schedule(
        context: Context,
        address: String,
        displayName: String,
        body: String,
        subscriptionId: Int,
        scheduledAtMs: Long
    ): ScheduledSms {
        val appContext = context.applicationContext
        ensureLoaded(appContext)
        val item = ScheduledSms(
            id = UUID.randomUUID().toString(),
            address = address.trim(),
            displayName = displayName.trim().ifBlank { address.trim() },
            body = body.trim(),
            subscriptionId = subscriptionId,
            scheduledAtMs = scheduledAtMs
        )
        val updated = (_items.value + item).sortedBy { it.scheduledAtMs }
        persist(appContext, updated)
        setAlarm(appContext, item)
        return item
    }

    fun removeById(context: Context, id: String): ScheduledSms? {
        val appContext = context.applicationContext
        ensureLoaded(appContext)
        val existing = _items.value.firstOrNull { it.id == id } ?: return null
        cancelAlarm(appContext, existing.id)
        persist(appContext, _items.value.filterNot { it.id == id })
        return existing
    }

    fun getById(context: Context, id: String): ScheduledSms? {
        val appContext = context.applicationContext
        ensureLoaded(appContext)
        return _items.value.firstOrNull { it.id == id }
    }

    suspend fun sendNow(context: Context, id: String): SmsSendResult {
        val appContext = context.applicationContext
        val item = removeById(appContext, id)
            ?: return SmsSendResult.Failed("Scheduled message no longer exists.")
        return SmsRepository.sendSms(
            context = appContext,
            address = item.address,
            body = item.body,
            subscriptionId = item.subscriptionId
        )
    }

    suspend fun rescheduleAllPending(context: Context) {
        val appContext = context.applicationContext
        ensureLoaded(appContext)
        val now = System.currentTimeMillis()
        val snapshot = _items.value.toList()
        val remaining = ArrayList<ScheduledSms>()

        for (item in snapshot) {
            when {
                item.scheduledAtMs > now -> {
                    setAlarm(appContext, item)
                    remaining.add(item)
                }
                (now - item.scheduledAtMs) <= OVERDUE_AUTO_SEND_WINDOW_MS -> {
                    val res = SmsRepository.sendSms(
                        context = appContext,
                        address = item.address,
                        body = item.body,
                        subscriptionId = item.subscriptionId
                    )
                    postStatusNotification(
                        context = appContext,
                        item = item,
                        sent = res is SmsSendResult.Sent,
                        errorReason = (res as? SmsSendResult.Failed)?.reason
                    )
                }
                else -> {
                    // Missed significantly while device was off — notify user rather than silently sending late.
                    remaining.add(item)
                    postMissedScheduleNotification(appContext, item)
                }
            }
        }
        persist(appContext, remaining.sortedBy { it.scheduledAtMs })
    }

    private fun setAlarm(context: Context, item: ScheduledSms) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = buildAlarmPendingIntent(context, item.id)
        try {
            val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.canScheduleExactAlarms()
            } else {
                true
            }
            if (canExact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.scheduledAtMs, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.scheduledAtMs, pi)
            }
        } catch (se: SecurityException) {
            Log.w(TAG, "Exact alarm denied for scheduled SMS, falling back: ${se.message}")
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.scheduledAtMs, pi)
        }
    }

    private fun cancelAlarm(context: Context, id: String) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        runCatching { am.cancel(buildAlarmPendingIntent(context, id)) }
    }

    private fun buildAlarmPendingIntent(context: Context, id: String): PendingIntent {
        val intent = Intent(context, ScheduledSmsReceiver::class.java).apply {
            action = ScheduledSmsReceiver.ACTION_SEND_SCHEDULED_SMS
            putExtra(ScheduledSmsReceiver.EXTRA_SCHEDULED_ID, id)
        }
        val reqCode = 44000 + (id.hashCode() and 0x7FFF)
        return PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun postStatusNotification(
        context: Context,
        item: ScheduledSms,
        sent: Boolean,
        errorReason: String? = null
    ) {
        runCatching {
            createNotificationChannels(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val notifId = NOTIF_ID_SCHEDULED_BASE + (item.id.hashCode() and 0x0FFF)
            val openIntent = Intent(context, MainActivity::class.java).apply {
                action = SmsNotificationHelper.ACTION_OPEN_SMS_THREAD
                putExtra(SmsNotificationHelper.EXTRA_THREAD_ID, -1L)
                putExtra(SmsNotificationHelper.EXTRA_ADDRESS, item.address)
                putExtra(SmsNotificationHelper.EXTRA_DISPLAY_NAME, item.displayName)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val openPi = PendingIntent.getActivity(
                context,
                notifId,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val title = if (sent) "Scheduled SMS sent to ${item.displayName}" else "Scheduled SMS failed"
            val text = if (sent) item.body else (errorReason ?: "Could not send message to ${item.displayName}.")
            val notif = NotificationCompat.Builder(context, NOTIF_CHANNEL_SMS)
                .setSmallIcon(R.drawable.ic_notif_sms)
                .setColor(if (sent) 0xFF00897B.toInt() else 0xFFDC2626.toInt())
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(openPi)
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .build()
            nm.notify(notifId, notif)
        }
    }

    private fun postMissedScheduleNotification(context: Context, item: ScheduledSms) {
        runCatching {
            createNotificationChannels(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val notifId = NOTIF_ID_SCHEDULED_BASE + (item.id.hashCode() and 0x0FFF)
            val openIntent = Intent(context, MainActivity::class.java).apply {
                action = SmsNotificationHelper.ACTION_OPEN_SMS_THREAD
                putExtra(SmsNotificationHelper.EXTRA_THREAD_ID, -1L)
                putExtra(SmsNotificationHelper.EXTRA_ADDRESS, item.address)
                putExtra(SmsNotificationHelper.EXTRA_DISPLAY_NAME, item.displayName)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val openPi = PendingIntent.getActivity(
                context,
                notifId,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(context, NOTIF_CHANNEL_SMS)
                .setSmallIcon(R.drawable.ic_notif_sms)
                .setColor(0xFFEF6C00.toInt())
                .setContentTitle("Missed scheduled SMS to ${item.displayName}")
                .setContentText("Tap to send now or cancel: ${item.body}")
                .setContentIntent(openPi)
                .setAutoCancel(true)
                .build()
            nm.notify(notifId, notif)
        }
    }

    private fun persist(context: Context, list: List<ScheduledSms>) {
        _items.value = list
        val array = JSONArray()
        for (item in list) {
            array.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("address", item.address)
                    put("displayName", item.displayName)
                    put("body", item.body)
                    put("subscriptionId", item.subscriptionId)
                    put("scheduledAtMs", item.scheduledAtMs)
                    put("createdAtMs", item.createdAtMs)
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ITEMS, array.toString())
            .apply()
    }

    private fun readFromPrefs(context: Context): List<ScheduledSms> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ITEMS, null)
            ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val id = obj.optString("id")
                    val address = obj.optString("address")
                    val body = obj.optString("body")
                    if (id.isBlank() || address.isBlank() || body.isBlank()) continue
                    add(
                        ScheduledSms(
                            id = id,
                            address = address,
                            displayName = obj.optString("displayName", address),
                            body = body,
                            subscriptionId = obj.optInt("subscriptionId", -1),
                            scheduledAtMs = obj.optLong("scheduledAtMs", 0L),
                            createdAtMs = obj.optLong("createdAtMs", 0L)
                        )
                    )
                }
            }.sortedBy { it.scheduledAtMs }
        }.getOrDefault(emptyList())
    }
}
