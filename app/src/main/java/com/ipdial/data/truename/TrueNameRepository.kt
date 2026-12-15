package com.ipdial.data.truename

import android.content.Context
import com.ipdial.data.local.AppDatabase
import com.ipdial.data.local.TrueNameCacheDao
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

class TrueNameRepository private constructor(
    context: Context,
    private val dao: TrueNameCacheDao,
    private val prefs: TrueNamePrefs,
    private val apiClient: TrueNameApiClient
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _sessionState = MutableStateFlow(
        prefs.snapshotSessionState(hasClientSecret = apiClient.hasValidClientSecret())
    )
    val sessionState: StateFlow<TrueNameSessionState> = _sessionState.asStateFlow()

    val entries: StateFlow<List<TrueNameEntry>> = dao.observeAll()
        .map { list -> list.map { TrueNameEntry.fromEntity(it) } }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /**
     * Multi-key lookup map rebuilt reactively whenever cached entries change so UI
     * components (call screens, call history, details) resolve TrueName synchronously
     * in O(1) without triggering network calls.
     */
    val cacheIndex: StateFlow<Map<String, TrueNameEntry>> = entries
        .map { list -> buildCacheIndex(list, prefs.getCountryIso()) }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    private val inFlightMutex = Mutex()
    private val inFlightLookups = mutableMapOf<String, CompletableDeferred<TrueNameLookupResult>>()
    // Avoid hammering Truecaller again during the same app session for numbers that just failed/not-found
    private val negativeSessionCacheMs = ConcurrentHashMap<String, Long>()

    fun refreshSessionState() {
        _sessionState.value = prefs.snapshotSessionState(hasClientSecret = apiClient.hasValidClientSecret())
    }

    fun setCountrySelection(iso: String, dialingCode: Int) {
        prefs.saveCountryIso(iso)
        prefs.saveDialingCode(dialingCode)
        refreshSessionState()
    }

    fun setAutoLookupEnabled(enabled: Boolean) {
        prefs.setAutoLookupEnabled(enabled)
        refreshSessionState()
    }

    fun signOut() {
        prefs.clearSession()
        negativeSessionCacheMs.clear()
        refreshSessionState()
    }

    suspend fun requestOtp(rawPhoneInput: String, iso: String, dialingCode: Int): TrueNameOtpSendResult {
        val normalized = TrueNameUtils.normalizeNumberForOtp(rawPhoneInput)
        if (normalized.length !in 7..13) {
            return TrueNameOtpSendResult.Failure("Enter a valid phone number.")
        }
        prefs.saveCountryIso(iso)
        prefs.saveDialingCode(dialingCode)
        prefs.saveNumber(normalized)
        refreshSessionState()

        return when (val result = apiClient.requestOtp(normalized, dialingCode, iso)) {
            is TrueNameOtpSendResult.Sent -> {
                prefs.saveOtpRequestId(result.requestId)
                refreshSessionState()
                result
            }
            is TrueNameOtpSendResult.AlreadyLoggedIn -> {
                prefs.saveApiKey(result.installationId)
                refreshSessionState()
                result
            }
            is TrueNameOtpSendResult.Failure -> result
        }
    }

    suspend fun verifyOtp(otp: String): TrueNameOtpVerifyResult {
        if (!TrueNameUtils.isValidOtp(otp)) {
            return TrueNameOtpVerifyResult.Failure("Enter a valid numeric OTP code.")
        }
        val requestId = prefs.getOtpRequestId()
        val number = prefs.getNumber()
        val dialingCode = prefs.getDialingCode()
        val iso = prefs.getCountryIso()
        if (requestId.isBlank() || number.isBlank()) {
            return TrueNameOtpVerifyResult.Failure("No pending OTP request found. Send OTP again.")
        }

        return when (val result = apiClient.verifyOtp(otp, requestId, number, dialingCode, iso)) {
            is TrueNameOtpVerifyResult.Verified -> {
                prefs.saveApiKey(result.installationId)
                negativeSessionCacheMs.clear()
                refreshSessionState()
                result
            }
            is TrueNameOtpVerifyResult.Failure -> result
        }
    }

    fun findCachedSync(rawHandle: String?): TrueNameEntry? {
        if (rawHandle.isNullOrBlank()) return null
        val index = cacheIndex.value
        if (index.isEmpty()) return null
        val keys = TrueNameUtils.lookupCandidateKeys(rawHandle, prefs.getCountryIso())
        for (key in keys) {
            index[key]?.let { return it }
        }
        return null
    }

    /**
     * Resolves a number from Room cache first; only queries Truecaller API if missing
     * (or [forceRefresh] is true), deduplicating concurrent requests for the same caller.
     */
    suspend fun lookupWithCache(
        rawHandle: String,
        forceRefresh: Boolean = false
    ): TrueNameLookupResult {
        val iso = prefs.getCountryIso()
        val candidates = TrueNameUtils.lookupCandidateKeys(rawHandle, iso)
        val primaryKey = candidates.firstOrNull()
            ?: return TrueNameLookupResult.Error("Enter a valid phone number.")

        if (!forceRefresh) {
            findCachedSync(rawHandle)?.let {
                return TrueNameLookupResult.Success(it, fromCache = true)
            }
            if (candidates.isNotEmpty()) {
                dao.getByAnyKey(candidates)?.let {
                    return TrueNameLookupResult.Success(TrueNameEntry.fromEntity(it), fromCache = true)
                }
            }
        }

        if (!prefs.isLoggedIn()) {
            return TrueNameLookupResult.Error("Sign in with TrueName OTP first.")
        }
        if (!TrueNameUtils.isLookupablePhoneNumber(rawHandle)) {
            return TrueNameLookupResult.Error("Enter a valid phone number (7–15 digits).")
        }

        val (deferred, isOwner) = inFlightMutex.withLock {
            val existing = inFlightLookups[primaryKey]
            if (existing != null) {
                existing to false
            } else {
                val created = CompletableDeferred<TrueNameLookupResult>()
                inFlightLookups[primaryKey] = created
                created to true
            }
        }

        if (!isOwner) {
            return deferred.await()
        }

        val result = try {
            when (val apiRes = apiClient.lookupNumber(rawHandle, prefs.getApiKey(), iso)) {
                is TrueNameApiLookupResult.Success -> {
                    negativeSessionCacheMs.remove(primaryKey)
                    dao.upsert(apiRes.entry.toEntity())
                    TrueNameLookupResult.Success(apiRes.entry, fromCache = false)
                }
                is TrueNameApiLookupResult.NotFound -> {
                    negativeSessionCacheMs[primaryKey] = System.currentTimeMillis()
                    TrueNameLookupResult.NotFound(apiRes.message)
                }
                is TrueNameApiLookupResult.Unauthorized -> {
                    prefs.saveApiKey("")
                    refreshSessionState()
                    TrueNameLookupResult.Error(apiRes.message)
                }
                is TrueNameApiLookupResult.Failure -> {
                    negativeSessionCacheMs[primaryKey] = System.currentTimeMillis()
                    TrueNameLookupResult.Error(apiRes.message)
                }
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            if (!deferred.isCompleted) {
                deferred.complete(TrueNameLookupResult.Error("Lookup cancelled."))
            }
            throw ce
        } catch (t: Throwable) {
            TrueNameLookupResult.Error(t.message ?: "Lookup failed.")
        } finally {
            inFlightMutex.withLock {
                inFlightLookups.remove(primaryKey)
            }
        }

        if (!deferred.isCompleted) {
            deferred.complete(result)
        }
        return result
    }

    fun isRecentlyAttemptedInSession(rawHandle: String): Boolean {
        if (rawHandle.isBlank()) return false
        val key = TrueNameUtils.canonicalKey(rawHandle, prefs.getCountryIso())
        val lastAttempt = negativeSessionCacheMs[key] ?: return false
        return (System.currentTimeMillis() - lastAttempt) < NEGATIVE_CACHE_TTL_MS
    }

    /**
     * Used during live calls and history scrolling for unknown callers (no saved device contact).
     * Never hits network if disabled, logged out, already cached, or recently attempted.
     */
    suspend fun lookupIfUnknownForCall(rawHandle: String): TrueNameEntry? {
        if (!prefs.isAutoLookupEnabled() || !prefs.isLoggedIn()) return null
        if (!TrueNameUtils.isLookupablePhoneNumber(rawHandle)) return null

        findCachedSync(rawHandle)?.let { return it }

        val iso = prefs.getCountryIso()
        val key = TrueNameUtils.canonicalKey(rawHandle, iso)
        val lastAttempt = negativeSessionCacheMs[key]
        if (lastAttempt != null && (System.currentTimeMillis() - lastAttempt) < NEGATIVE_CACHE_TTL_MS) {
            return null
        }

        return when (val res = lookupWithCache(rawHandle, forceRefresh = false)) {
            is TrueNameLookupResult.Success -> res.entry
            else -> null
        }
    }

    suspend fun deleteCachedEntry(normalizedKey: String) {
        dao.deleteByKey(normalizedKey)
    }

    suspend fun clearCache() {
        negativeSessionCacheMs.clear()
        dao.clearAll()
    }

    sealed interface TrueNameLookupResult {
        data class Success(val entry: TrueNameEntry, val fromCache: Boolean) : TrueNameLookupResult
        data class NotFound(val message: String) : TrueNameLookupResult
        data class Error(val message: String) : TrueNameLookupResult
    }

    companion object {
        private const val NEGATIVE_CACHE_TTL_MS = 10 * 60 * 1000L

        @Volatile
        private var INSTANCE: TrueNameRepository? = null

        fun getInstance(context: Context): TrueNameRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: run {
                    val appCtx = context.applicationContext
                    val db = AppDatabase.getDatabase(appCtx)
                    TrueNameRepository(
                        context = appCtx,
                        dao = db.trueNameCacheDao(),
                        prefs = TrueNamePrefs(appCtx),
                        apiClient = TrueNameApiClient(appCtx)
                    ).also { INSTANCE = it }
                }
            }
        }

        internal fun selectUnknownHandlesForPrefetch(
            visibleHandles: List<String>,
            countryIso: String,
            isLoggedIn: Boolean,
            autoLookupEnabled: Boolean,
            isContact: (String) -> Boolean,
            isCached: (String) -> Boolean,
            isRecentlyAttempted: (String) -> Boolean
        ): List<String> {
            if (!isLoggedIn || !autoLookupEnabled || visibleHandles.isEmpty()) return emptyList()
            val seenCanonicalKeys = LinkedHashSet<String>(visibleHandles.size)
            val result = ArrayList<String>(visibleHandles.size)
            for (handle in visibleHandles) {
                if (!TrueNameUtils.isLookupablePhoneNumber(handle)) continue
                val canonical = TrueNameUtils.canonicalKey(handle, countryIso)
                if (!seenCanonicalKeys.add(canonical)) continue
                if (isContact(handle)) continue
                if (isCached(handle)) continue
                if (isRecentlyAttempted(handle)) continue
                result.add(handle)
            }
            return result
        }

        internal fun buildCacheIndex(
            entries: List<TrueNameEntry>,
            defaultRegionIso: String
        ): Map<String, TrueNameEntry> {
            val map = LinkedHashMap<String, TrueNameEntry>(entries.size * 3)
            for (entry in entries) {
                map.putIfAbsent(entry.normalizedKey, entry)
                val keys = TrueNameUtils.lookupCandidateKeys(entry.displayNumber, defaultRegionIso)
                for (k in keys) {
                    map.putIfAbsent(k, entry)
                }
            }
            return map
        }
    }
}
