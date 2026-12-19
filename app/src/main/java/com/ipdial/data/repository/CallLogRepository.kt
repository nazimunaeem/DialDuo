package com.ipdial.data.repository

import android.content.Context
import com.ipdial.data.local.AppDatabase
import com.ipdial.data.local.CallLogEntity
import com.ipdial.data.model.CallLogEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Room-backed call-log repository.
 */
class CallLogRepository private constructor(context: Context) {

    private val db = AppDatabase.getDatabase(context)
    private val dao = db.callLogDao()

    val entries: Flow<List<CallLogEntry>> = dao.getAll().map { list ->
        list.map { it.toCallLogEntry() }
    }

    suspend fun insert(entry: CallLogEntry) {
        dao.insert(CallLogEntity.fromCallLogEntry(entry))
        dao.trim(200) // Keep last 200 entries
    }

    suspend fun importAll(entries: List<CallLogEntry>) {
        // Imported backups are user-initiated, so keep everything they contain instead of
        // applying the rolling 200-entry cap used for live calls.
        entries.forEach { raw ->
            val sanitized = CallLogEntry(
                id = (raw.id as String?)?.takeIf { it.isNotBlank() } ?: java.util.UUID.randomUUID().toString(),
                accountId = (raw.accountId as String?).orEmpty(),
                remoteUri = (raw.remoteUri as String?).orEmpty(),
                remoteDisplayName = (raw.remoteDisplayName as String?).orEmpty(),
                direction = (raw.direction as com.ipdial.data.model.CallDirection?) ?: com.ipdial.data.model.CallDirection.OUTGOING,
                missed = raw.missed,
                timestampMs = raw.timestampMs.coerceAtLeast(0L),
                durationSeconds = raw.durationSeconds.coerceAtLeast(0L),
                disconnectCode = raw.disconnectCode,
                disconnectReason = raw.disconnectReason,
                transport = (raw.transport as com.ipdial.data.model.CallTransport?) ?: com.ipdial.data.model.CallTransport.SIP,
                lineLabel = (raw.lineLabel as String?).orEmpty(),
                isHdAudio = raw.isHdAudio,
                isForwarded = raw.isForwarded,
                forwardedNumber = (raw.forwardedNumber as String?).orEmpty()
            )
            dao.insert(CallLogEntity.fromCallLogEntry(sanitized))
        }
    }

    suspend fun delete(entry: CallLogEntry) {
        dao.delete(CallLogEntity.fromCallLogEntry(entry))
    }

    suspend fun deleteByIds(ids: Collection<String>) {
        val unique = ids.filter { it.isNotBlank() }.distinct()
        if (unique.isEmpty()) return
        unique.chunked(400).forEach { chunk ->
            dao.deleteByIds(chunk)
        }
    }

    suspend fun deleteAll() {
        dao.deleteAll()
    }

    companion object {
        @Volatile
        private var INSTANCE: CallLogRepository? = null

        fun getInstance(context: Context): CallLogRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: CallLogRepository(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
