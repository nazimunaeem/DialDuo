package com.ipdial.data.repository

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import android.util.Log
import androidx.core.content.ContextCompat
import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallLogEntry
import com.ipdial.data.model.CallTransport
import com.ipdial.service.sim.SimPhoneAccountHelper

/**
 * Reads the device call log through the platform provider. As the default dialer IPDial
 * has full access to this log, so history also includes calls placed before the app was
 * installed or by other apps.
 */
object SystemCallLogRepository {

    private const val TAG = "SystemCallLogRepository"
    private const val DEFAULT_LIMIT = 500
    private const val SIP_PHONE_ACCOUNT_ID = "IPDIAL_SIP_ACCOUNT"

    fun canRead(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) ==
            PackageManager.PERMISSION_GRANTED

    fun canWrite(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALL_LOG) ==
            PackageManager.PERMISSION_GRANTED

    fun read(context: Context, limit: Int = DEFAULT_LIMIT): List<CallLogEntry> {
        if (!canRead(context)) return emptyList()

        val resolver = context.contentResolver
        val projection = arrayOf(
            CallLog.Calls._ID,
            CallLog.Calls.NUMBER,
            CallLog.Calls.NUMBER_PRESENTATION,
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION,
            CallLog.Calls.TYPE,
            CallLog.Calls.PHONE_ACCOUNT_ID,
            CallLog.Calls.FEATURES
        )

        val simLabelsByHandleId = try {
            SimPhoneAccountHelper.getAvailableSimLines(context)
                .associate { it.handle.id to it.label }
        } catch (_: Throwable) {
            emptyMap()
        }

        val result = ArrayList<CallLogEntry>(limit)
        try {
            resolver.query(
                CallLog.Calls.CONTENT_URI,
                projection,
                null,
                null,
                "${CallLog.Calls.DATE} DESC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(CallLog.Calls._ID)
                val numberIdx = cursor.getColumnIndex(CallLog.Calls.NUMBER)
                val presentationIdx = cursor.getColumnIndex(CallLog.Calls.NUMBER_PRESENTATION)
                val nameIdx = cursor.getColumnIndex(CallLog.Calls.CACHED_NAME)
                val dateIdx = cursor.getColumnIndex(CallLog.Calls.DATE)
                val durationIdx = cursor.getColumnIndex(CallLog.Calls.DURATION)
                val typeIdx = cursor.getColumnIndex(CallLog.Calls.TYPE)
                val accountIdx = cursor.getColumnIndex(CallLog.Calls.PHONE_ACCOUNT_ID)
                val featuresIdx = cursor.getColumnIndex(CallLog.Calls.FEATURES)

                if (idIdx < 0 || dateIdx < 0 || typeIdx < 0) return result

                while (cursor.moveToNext() && result.size < limit) {
                    val rowId = cursor.getLong(idIdx)
                    val presentation = if (presentationIdx >= 0) {
                        cursor.getInt(presentationIdx)
                    } else {
                        CallLog.Calls.PRESENTATION_ALLOWED
                    }
                    val rawNumber = if (numberIdx >= 0) cursor.getString(numberIdx).orEmpty() else ""
                    val isRestrictedPresentation = presentation != CallLog.Calls.PRESENTATION_ALLOWED &&
                        presentation != 0
                    val number = if (isRestrictedPresentation) {
                        ""
                    } else {
                        sanitizeSystemCallLogNumber(rawNumber)
                    }
                    val rawCachedName = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                    val cachedName = sanitizeSystemCallLogNumber(rawCachedName)
                    val date = cursor.getLong(dateIdx)
                    val durationSec = if (durationIdx >= 0) cursor.getLong(durationIdx) else 0L
                    val type = cursor.getInt(typeIdx)
                    val accountId = if (accountIdx >= 0) cursor.getString(accountIdx).orEmpty() else ""
                    val features = if (featuresIdx >= 0) cursor.getInt(featuresIdx) else 0

                    val isSip = accountId == SIP_PHONE_ACCOUNT_ID
                    val transport = if (isSip) CallTransport.SIP else CallTransport.SIM
                    val lineLabel = when {
                        isSip -> "SIP"
                        else -> simLabelsByHandleId[accountId] ?: "SIM"
                    }

                    result.add(
                        CallLogEntry(
                            id = "sys_$rowId",
                            accountId = accountId,
                            remoteUri = number,
                            remoteDisplayName = cachedName,
                            direction = directionForType(type),
                            missed = isMissedType(type),
                            timestampMs = date,
                            durationSeconds = durationSec.coerceAtLeast(0L),
                            transport = transport,
                            lineLabel = lineLabel,
                            isHdAudio = hasHdFeature(features)
                        )
                    )
                }
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "No permission to read call log: ${e.message}")
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to read system call log: ${e.message}")
        }
        return result
    }

    internal fun sanitizeSystemCallLogNumber(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return ""
        if (trimmed in setOf("-1", "-2", "-3", "-4")) return ""
        return trimmed
    }

    fun delete(context: Context, entryId: String): Boolean =
        deleteEntries(context, listOf(entryId)) > 0

    /**
     * Records a missed SIP call in Android's system CallLog provider when WRITE_CALL_LOG
     * permission is granted. Callers should invoke this off the main thread.
     */
    fun insertMissedCall(
        context: Context,
        rawNumber: String,
        contactName: String = "",
        timestampMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (!canWrite(context)) return false
        val cleanNumber = rawNumber.trim()
        if (cleanNumber.isBlank()) return false
        if (hasDuplicateMissedCall(context, cleanNumber, timestampMs)) {
            return false
        }
        return try {
            val values = android.content.ContentValues().apply {
                put(CallLog.Calls.NUMBER, cleanNumber)
                put(CallLog.Calls.DATE, timestampMs)
                put(CallLog.Calls.DURATION, 0L)
                put(CallLog.Calls.TYPE, CallLog.Calls.MISSED_TYPE)
                put(CallLog.Calls.NEW, 1)
                put(CallLog.Calls.IS_READ, 0)
                put(CallLog.Calls.PHONE_ACCOUNT_ID, SIP_PHONE_ACCOUNT_ID)
                if (contactName.isNotBlank()) {
                    put(CallLog.Calls.CACHED_NAME, contactName.trim())
                }
            }
            context.contentResolver.insert(CallLog.Calls.CONTENT_URI, values) != null
        } catch (e: SecurityException) {
            Log.w(TAG, "No permission to insert missed call log: ${e.message}")
            false
        } catch (e: Throwable) {
            Log.w(TAG, "Failed to insert missed call log: ${e.message}")
            false
        }
    }

    private fun hasDuplicateMissedCall(
        context: Context,
        rawNumber: String,
        timestampMs: Long,
        windowMs: Long = 90_000L
    ): Boolean {
        if (!canRead(context)) return false
        val minTs = timestampMs - windowMs
        val maxTs = timestampMs + windowMs
        return try {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER),
                "${CallLog.Calls.TYPE} = ? AND ${CallLog.Calls.DATE} BETWEEN ? AND ?",
                arrayOf(
                    CallLog.Calls.MISSED_TYPE.toString(),
                    minTs.toString(),
                    maxTs.toString()
                ),
                null
            )?.use { cursor ->
                val numberIdx = cursor.getColumnIndex(CallLog.Calls.NUMBER)
                if (numberIdx < 0) return false
                while (cursor.moveToNext()) {
                    val existing = cursor.getString(numberIdx).orEmpty()
                    if (com.ipdial.data.sip.SipCdrSyncClient.numbersMatch(existing, rawNumber)) {
                        return true
                    }
                }
                false
            } ?: false
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Marks unread/new missed-call rows matching [rawNumber] as read so Android's
     * Telecom Call Management notification count stays accurate after a call is attended.
     */
    fun markMissedCallsReadForNumber(context: Context, rawNumber: String): Int {
        if (!canRead(context) || !canWrite(context)) return 0
        val clean = rawNumber.trim()
        if (clean.isBlank()) return 0
        val resolver = context.contentResolver
        return try {
            val idsToUpdate = ArrayList<Long>()
            resolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls._ID, CallLog.Calls.NUMBER),
                "${CallLog.Calls.TYPE} = ? AND (${CallLog.Calls.NEW} = 1 OR ${CallLog.Calls.IS_READ} = 0)",
                arrayOf(CallLog.Calls.MISSED_TYPE.toString()),
                null
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(CallLog.Calls._ID)
                val numberIdx = cursor.getColumnIndex(CallLog.Calls.NUMBER)
                if (idIdx < 0 || numberIdx < 0) return 0
                while (cursor.moveToNext()) {
                    val rowNum = cursor.getString(numberIdx).orEmpty()
                    if (com.ipdial.data.sip.SipCdrSyncClient.numbersMatch(rowNum, clean)) {
                        idsToUpdate.add(cursor.getLong(idIdx))
                    }
                }
            }
            if (idsToUpdate.isEmpty()) return 0
            val values = android.content.ContentValues().apply {
                put(CallLog.Calls.NEW, 0)
                put(CallLog.Calls.IS_READ, 1)
            }
            var updated = 0
            idsToUpdate.chunked(400).forEach { chunk ->
                val where = "${CallLog.Calls._ID} IN (${chunk.joinToString(",")})"
                updated += resolver.update(CallLog.Calls.CONTENT_URI, values, where, null)
                    .coerceAtLeast(0)
            }
            updated
        } catch (e: SecurityException) {
            Log.w(TAG, "No permission to mark missed calls read: ${e.message}")
            0
        } catch (e: Throwable) {
            Log.w(TAG, "Failed to mark missed calls read: ${e.message}")
            0
        }
    }

    fun countUnreadMissedCalls(context: Context): Int {
        if (!canRead(context)) return 0
        return try {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls._ID),
                "${CallLog.Calls.TYPE} = ? AND (${CallLog.Calls.NEW} = 1 OR ${CallLog.Calls.IS_READ} = 0)",
                arrayOf(CallLog.Calls.MISSED_TYPE.toString()),
                null
            )?.use { it.count } ?: 0
        } catch (_: Throwable) {
            0
        }
    }

    /**
     * Deletes the given `sys_<id>` rows from Android's CallLog provider.
     * Returns the deleted row count, or `-1` if write permission is missing/denied.
     */
    fun deleteEntries(context: Context, entryIds: Collection<String>): Int {
        val rowIds = entryIds
            .asSequence()
            .filter { it.startsWith("sys_") }
            .mapNotNull { it.removePrefix("sys_").toLongOrNull() }
            .distinct()
            .toList()
        if (rowIds.isEmpty()) return 0
        if (!canWrite(context)) {
            Log.w(TAG, "WRITE_CALL_LOG permission missing; cannot delete ${rowIds.size} entries")
            return -1
        }
        val resolver = context.contentResolver
        return try {
            var totalDeleted = 0
            if (rowIds.size == 1) {
                val rowId = rowIds.first()
                var deleted = resolver.delete(
                    CallLog.Calls.CONTENT_URI,
                    "${CallLog.Calls._ID} = ?",
                    arrayOf(rowId.toString())
                )
                if (deleted <= 0) {
                    deleted = resolver.delete(
                        ContentUris.withAppendedId(CallLog.Calls.CONTENT_URI, rowId),
                        null,
                        null
                    )
                }
                totalDeleted = deleted.coerceAtLeast(0)
            } else {
                rowIds.chunked(400).forEach { chunk ->
                    val where = "${CallLog.Calls._ID} IN (${chunk.joinToString(",")})"
                    totalDeleted += resolver.delete(CallLog.Calls.CONTENT_URI, where, null)
                        .coerceAtLeast(0)
                }
            }
            totalDeleted
        } catch (e: SecurityException) {
            Log.w(TAG, "No permission to delete call log entries: ${e.message}")
            -1
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete call log entries: ${e.message}")
            0
        }
    }

    fun clear(context: Context): Boolean {
        return try {
            context.contentResolver.delete(CallLog.Calls.CONTENT_URI, null, null) >= 0
        } catch (e: SecurityException) {
            Log.w(TAG, "No permission to clear call log: ${e.message}")
            false
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clear call log: ${e.message}")
            false
        }
    }

    internal fun hasHdFeature(features: Int): Boolean =
        (features and CallLog.Calls.FEATURES_HD_CALL) != 0

    private fun directionForType(type: Int): CallDirection =
        if (type == CallLog.Calls.OUTGOING_TYPE) CallDirection.OUTGOING else CallDirection.INCOMING

    private fun isMissedType(type: Int): Boolean = when (type) {
        CallLog.Calls.MISSED_TYPE,
        CallLog.Calls.REJECTED_TYPE,
        CallLog.Calls.BLOCKED_TYPE,
        CallLog.Calls.VOICEMAIL_TYPE -> true
        else -> false
    }
}
