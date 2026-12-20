package com.ipdial.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.util.Log
import androidx.core.content.ContextCompat
import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallLogEntry
import com.ipdial.data.model.CallTransport
import com.ipdial.data.model.SipAccount
import com.ipdial.data.repository.AccountRepository
import com.ipdial.data.repository.CallLogRepository
import com.ipdial.data.repository.SystemCallLogRepository
import com.ipdial.data.sip.CdrFetchResult
import com.ipdial.data.sip.CdrLoginResult
import com.ipdial.data.sip.SipCdrSyncClient
import com.ipdial.util.CryptoHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Checks AmarIP (BanglaCall) and Webvoice (iCallBD) CDR APIs after reconnects or app resume,
 * matches missed incoming calls against local call history, saves unseen ones, and notifies
 * the user which SIP line received the call while offline.
 */
object OfflineMissedCallSyncManager {

    private const val TAG = "OfflineCdrSync"
    private const val PREFS_NAME = "ipdial_cdr_prefs"
    private const val KEY_SEEN_UUIDS = "seen_uuids"
    private const val KEY_JWT_PREFIX = "jwt_"
    private const val MAX_SEEN_UUIDS = 500
    private const val LOOKBACK_WINDOW_MS = 24L * 60L * 60L * 1000L
    private const val CLOCK_SKEW_MARGIN_MS = 5L * 60L * 1000L
    private const val ROUTINE_COOLDOWN_MS = 2L * 60L * 1000L
    private const val RECONNECT_COOLDOWN_MS = 15_000L

    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()
    @Volatile private var lastSyncAtMs = 0L

    fun syncAsync(context: Context, isReconnect: Boolean = false, force: Boolean = false) {
        val appContext = context.applicationContext
        managerScope.launch {
            sync(appContext, isReconnect = isReconnect, force = force)
        }
    }

    suspend fun sync(context: Context, isReconnect: Boolean = false, force: Boolean = false): Int {
        val now = System.currentTimeMillis()
        val cooldown = if (isReconnect) RECONNECT_COOLDOWN_MS else ROUTINE_COOLDOWN_MS
        if (!force && now - lastSyncAtMs < cooldown) return 0

        if (!syncMutex.tryLock()) return 0
        return try {
            val appContext = context.applicationContext
            val repo = AccountRepository(appContext)
            if (!repo.offlineMissedCallAlerts.first()) return 0

            val accounts = repo.accounts.first().filter { acc ->
                acc.isEnabled &&
                    acc.username.isNotBlank() &&
                    acc.password.isNotBlank() &&
                    SipCdrSyncClient.resolveCdrBaseUrls(acc.domain).isNotEmpty()
            }
            if (accounts.isEmpty()) return 0

            lastSyncAtMs = System.currentTimeMillis()
            val callLogRepo = CallLogRepository.getInstance(appContext)
            val existingLogs = callLogRepo.entries.first()
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val seenUuids = loadSeenUuids(prefs).toMutableSet()

            val windowEnd = System.currentTimeMillis()
            val windowStart = windowEnd - LOOKBACK_WINDOW_MS
            val dateFromUtc = SipCdrSyncClient.formatCdrQueryTimeUtc(windowStart - CLOCK_SKEW_MARGIN_MS)
            val dateToUtc = SipCdrSyncClient.formatCdrQueryTimeUtc(windowEnd + CLOCK_SKEW_MARGIN_MS)

            var totalNew = 0
            for (account in accounts) {
                val found = runCatching {
                    syncAccount(
                        context = appContext,
                        account = account,
                        dateFromUtc = dateFromUtc,
                        dateToUtc = dateToUtc,
                        lookbackSinceMs = windowStart,
                        existingLogs = existingLogs,
                        seenUuids = seenUuids,
                        callLogRepo = callLogRepo,
                        prefs = prefs
                    )
                }.onFailure { err ->
                    Log.w(TAG, "CDR sync failed for ${account.label}: ${err.message}")
                }.getOrDefault(0)
                totalNew += found
            }

            saveSeenUuids(prefs, seenUuids)
            totalNew
        } finally {
            syncMutex.unlock()
        }
    }

    private suspend fun syncAccount(
        context: Context,
        account: SipAccount,
        dateFromUtc: String,
        dateToUtc: String,
        lookbackSinceMs: Long,
        existingLogs: List<CallLogEntry>,
        seenUuids: MutableSet<String>,
        callLogRepo: CallLogRepository,
        prefs: android.content.SharedPreferences
    ): Int {
        val baseUrls = SipCdrSyncClient.resolveCdrBaseUrls(account.domain)
        if (baseUrls.isEmpty()) return 0

        val records = fetchRecordsWithAuth(
            account = account,
            baseUrls = baseUrls,
            dateFromUtc = dateFromUtc,
            dateToUtc = dateToUtc,
            prefs = prefs
        ) ?: return 0

        val lineLabel = account.label.trim().ifBlank { account.domain.ifBlank { "SIP" } }
        val unseen = SipCdrSyncClient.filterUnseenMissedCalls(
            records = records,
            accountId = account.id,
            lineLabel = lineLabel,
            accountUsername = account.username,
            existingLogs = existingLogs,
            notifiedUuids = seenUuids,
            lookbackSinceMs = lookbackSinceMs
        )

        // Also record UUIDs of calls that already matched local history so future syncs skip faster.
        records.forEach { rec ->
            if (rec.callUuid.isNotBlank() && rec.timestampMs >= lookbackSinceMs &&
                SipCdrSyncClient.isMissedIncomingCall(rec, account.username) &&
                unseen.none { it.callUuid == rec.callUuid }
            ) {
                seenUuids.add(rec.callUuid)
            }
        }

        if (unseen.isEmpty()) return 0

        unseen.forEach { missed ->
            val contactName = resolveLocalContactName(context, missed.callerNumber)
            val entry = CallLogEntry(
                id = "cdr_${missed.callUuid}",
                accountId = missed.accountId,
                remoteUri = "sip:${missed.callerNumber}@${account.domain}",
                remoteDisplayName = contactName,
                direction = CallDirection.INCOMING,
                missed = true,
                timestampMs = missed.timestampMs,
                durationSeconds = 0L,
                disconnectCode = missed.sipStatusCode,
                disconnectReason = "Missed while offline",
                transport = CallTransport.SIP,
                lineLabel = missed.lineLabel
            )
            callLogRepo.insert(entry)
            SystemCallLogRepository.insertMissedCall(
                context = context,
                rawNumber = missed.callerNumber,
                contactName = contactName,
                timestampMs = missed.timestampMs
            )
            seenUuids.add(missed.callUuid)
        }

        val latest = unseen.first()
        val latestName = resolveLocalContactName(context, latest.callerNumber)
        showOfflineMissedCallNotification(
            context = context,
            accountId = account.id,
            callerName = latestName,
            callerNumber = latest.callerNumber,
            lineLabel = latest.lineLabel,
            count = unseen.size,
            timestampMs = latest.timestampMs
        )
        Log.i(TAG, "Synced ${unseen.size} offline missed call(s) for ${account.label}")
        return unseen.size
    }

    private fun fetchRecordsWithAuth(
        account: SipAccount,
        baseUrls: List<String>,
        dateFromUtc: String,
        dateToUtc: String,
        prefs: android.content.SharedPreferences
    ): List<com.ipdial.data.sip.SipCdrRecord>? {
        val jwtKey = "$KEY_JWT_PREFIX${account.id}"
        for (baseUrl in baseUrls) {
            var token = prefs.getString(jwtKey, "").orEmpty()
                .takeIf { it.isNotBlank() }
                ?.let { CryptoHelper.decrypt(it) }
                ?.takeIf { it.isNotBlank() }

            if (token != null) {
                when (val result = SipCdrSyncClient.fetchCdrPage(baseUrl, token, dateFromUtc, dateToUtc)) {
                    is CdrFetchResult.Success -> return result.records
                    CdrFetchResult.Unauthorized -> {
                        prefs.edit().remove(jwtKey).apply()
                        token = null
                    }
                    is CdrFetchResult.Failed -> {
                        Log.w(TAG, "CDR fetch failed on $baseUrl: ${result.message}")
                        continue
                    }
                }
            }

            when (val login = SipCdrSyncClient.loginForJwt(baseUrl, account.username, account.password)) {
                is CdrLoginResult.Success -> {
                    prefs.edit().putString(jwtKey, CryptoHelper.encrypt(login.token)).apply()
                    when (val result = SipCdrSyncClient.fetchCdrPage(baseUrl, login.token, dateFromUtc, dateToUtc)) {
                        is CdrFetchResult.Success -> return result.records
                        CdrFetchResult.Unauthorized -> prefs.edit().remove(jwtKey).apply()
                        is CdrFetchResult.Failed -> Log.w(TAG, "CDR fetch after login failed on $baseUrl: ${result.message}")
                    }
                }
                is CdrLoginResult.Failed -> {
                    Log.w(TAG, "CDR login failed on $baseUrl: ${login.message}")
                }
            }
        }
        return null
    }

    private fun resolveLocalContactName(context: Context, rawNumber: String): String {
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm || rawNumber.isBlank()) return ""
        return runCatching {
            val uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(rawNumber)
            )
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.trim().orEmpty() else ""
            }.orEmpty()
        }.getOrDefault("")
    }

    private fun loadSeenUuids(prefs: android.content.SharedPreferences): List<String> {
        val raw = prefs.getString(KEY_SEEN_UUIDS, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun saveSeenUuids(prefs: android.content.SharedPreferences, uuids: Collection<String>) {
        val trimmed = uuids.toList().takeLast(MAX_SEEN_UUIDS)
        prefs.edit().putString(KEY_SEEN_UUIDS, trimmed.joinToString("\n")).apply()
    }
}
