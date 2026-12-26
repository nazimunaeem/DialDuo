package com.ipdial.service

import android.content.Context
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import com.ipdial.data.model.*
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState
import com.ipdial.data.model.SipAccount
import com.ipdial.data.sip.MizuBalanceEngine
import com.ipdial.data.sip.MizuParsedBalance
import com.ipdial.util.DeviceUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.pjsip.pjsua2.*

object SipEngine {

    private const val TAG = "SipEngine"

    // ------------------------------------------------------------------
    // PJSIP thread-safety serialization.
    //
    // pjsua2 (PJSIP 2.5) is NOT thread-safe: native callbacks arrive on the
    // internal SIP worker thread, and ANY concurrent call into a pjsua2 object
    // from the main thread or a coroutine thread (call.info, audDevManager,
    // startTransmit, delete, hangup, ...) can corrupt dialog mutex ownership and
    // abort the process:
    //
    //   os_core_unix.c:1309 pj_mutex_unlock(): assertion "mutex->owner ==
    //   pj_thread_this()" failed   (SIGABRT, seen repeatedly in logcat)
    //
    // The correct pattern (used by Linphone) is a single "PJSIP thread": one
    // dedicated serialized executor that owns the endpoint until it is fully
    // initialized, and through which all app-initiated calls are funneled. That
    // way only two threads ever touch native objects — the SIP worker (callbacks)
    // and this single app-side thread (API calls) — and they never run the same
    // dialog operation at the same time.
    //
    // We keep the endpoint creation/init racing-free by posting init to this
    // thread; every public API (makeCall, answerCall, hangupCall, mute, volume,
    // DTMF, hold, recording, device/EC forced setup) is queued here too.
    // ------------------------------------------------------------------
    private var pjsipThread: HandlerThread? = null
    private var pjsipHandler: Handler? = null
    private val threadLock = Any()
    @Volatile private var isStoppingThread: Boolean = false
    @Volatile private var engineGeneration: Long = 0L
    @Volatile private var activePjsipTaskLabel: String? = null
    @Volatile private var activePjsipTaskStartedAtMs: Long = 0L
    private val pjsipOps = java.util.concurrent.atomic.AtomicLong(0)

    private class PendingWaitTask(
        val label: String,
        val latch: java.util.concurrent.CountDownLatch = java.util.concurrent.CountDownLatch(1),
        val state: java.util.concurrent.atomic.AtomicInteger = java.util.concurrent.atomic.AtomicInteger(STATE_PENDING)
    ) {
        companion object {
            const val STATE_PENDING = 0
            const val STATE_RUNNING = 1
            const val STATE_DONE = 2
            const val STATE_CANCELLED = 3
        }
    }

    private sealed class PjsipDispatchResult<out T> {
        data class Completed<T>(val value: T) : PjsipDispatchResult<T>()
        data class Failed(val error: Throwable) : PjsipDispatchResult<Nothing>()
        data class TimedOut(val wasRunning: Boolean, val activeTask: String?, val activeForMs: Long) : PjsipDispatchResult<Nothing>()
        data class Unavailable(val reason: String) : PjsipDispatchResult<Nothing>()
    }

    private val pendingWaitTasks = java.util.Collections.synchronizedSet(mutableSetOf<PendingWaitTask>())

    /**
     * Global monitor that serializes Java-side audio/recorder/media bridge state
     * across PjsipThread and any diagnostic/controller paths. Native worker
     * callbacks (onRegState, onCallMediaState) do NOT acquire this lock so
     * Java <-> PJSUA_LOCK AB-BA deadlocks cannot happen.
     */
    internal val pjsipLock = Any()

    internal fun isPjsipBusyError(e: Throwable?): Boolean {
        val msg = e?.message ?: return false
        return msg.contains("PJSIP_EBUSY", ignoreCase = true) ||
            msg.contains("Object is busy", ignoreCase = true)
    }

    /** Queue [block] to run on the single PJSIP thread (serialized). */
    internal fun runOnPjsipThread(block: () -> Unit) {
        val safeRunnable = Runnable {
            try {
                block()
            } catch (t: Throwable) {
                log("runOnPjsipThread error: ${t.message}", true)
            }
        }
        val posted = synchronized(threadLock) {
            val h = pjsipHandler
            val t = pjsipThread
            if (h != null && t != null && t.isAlive && !isStoppingThread) {
                h.post(safeRunnable)
            } else {
                false
            }
        }
        if (posted) return

        // Handler was null or stopping. If an endpoint is still active, spin up a live
        // thread so active-call or media operations are not dropped; otherwise ignore
        // best-effort post-destroy calls safely.
        val h = synchronized(threadLock) {
            if (endpoint != null && !isStoppingThread) ensurePjsipThread() else pjsipHandler?.takeIf { !isStoppingThread }
        }
        if (h != null && h.post(safeRunnable)) return
        if (endpoint == null) {
            safeRunnable.run()
        }
    }

    /**
     * Thread-safe delayed post onto [pjsipHandler]. Guards access under [threadLock] and
     * ignores/drops work if [SipEngine] is stopping or the [Endpoint] has been torn down.
     */
    internal fun postOnPjsipThreadDelayed(delayMs: Long, block: () -> Unit): Boolean {
        val safeRunnable = Runnable {
            try {
                if (isStoppingThread || endpoint == null) return@Runnable
                block()
            } catch (t: Throwable) {
                log("postOnPjsipThreadDelayed error: ${t.message}", true)
            }
        }
        return synchronized(threadLock) {
            val h = pjsipHandler
            val t = pjsipThread
            if (h != null && t != null && t.isAlive && !isStoppingThread) {
                h.postDelayed(safeRunnable, delayMs.coerceAtLeast(0L))
            } else {
                false
            }
        }
    }

    internal fun postToMainThread(block: () -> Unit) {
        try {
            val mainLooper = Looper.getMainLooper()
            if (mainLooper != null) {
                Handler(mainLooper).post {
                    try {
                        block()
                    } catch (t: Throwable) {
                        log("postToMainThread error: ${t.message}", true)
                    }
                }
            }
        } catch (_: Throwable) {}
    }

    private fun <T> runOnPjsipThreadDispatch(
        label: String,
        timeoutMs: Long = 15_000L,
        ensureThread: Boolean = false,
        block: () -> T
    ): PjsipDispatchResult<T> {
        val currentThread = Thread.currentThread()
        val alreadyOnPjsipThread = synchronized(threadLock) { currentThread === pjsipThread }
        if (alreadyOnPjsipThread) {
            return try {
                PjsipDispatchResult.Completed(block())
            } catch (e: Throwable) {
                log("runOnPjsipThreadDispatch ($label, inline) error: ${e.message}", true)
                PjsipDispatchResult.Failed(e)
            }
        }

        val h = synchronized(threadLock) {
            val curH = pjsipHandler
            val curT = pjsipThread
            if (curH != null && curT != null && curT.isAlive && !isStoppingThread) {
                curH
            } else if (ensureThread) {
                ensurePjsipThread()
            } else {
                null
            }
        } ?: return PjsipDispatchResult.Unavailable("PJSIP thread not running")

        val task = PendingWaitTask(label)
        var result: T? = null
        var error: Throwable? = null
        val runnable = Runnable {
            if (!task.state.compareAndSet(PendingWaitTask.STATE_PENDING, PendingWaitTask.STATE_RUNNING)) {
                pendingWaitTasks.remove(task)
                return@Runnable
            }
            activePjsipTaskLabel = label
            activePjsipTaskStartedAtMs = System.currentTimeMillis()
            try {
                result = block()
            } catch (e: Throwable) {
                error = e
            } finally {
                if (activePjsipTaskLabel == label) {
                    activePjsipTaskLabel = null
                    activePjsipTaskStartedAtMs = 0L
                }
                task.state.compareAndSet(PendingWaitTask.STATE_RUNNING, PendingWaitTask.STATE_DONE)
                pendingWaitTasks.remove(task)
                task.latch.countDown()
            }
        }

        pendingWaitTasks.add(task)
        var posted = h.post(runnable)
        if (!posted && ensureThread) {
            val freshH = ensurePjsipThread(forceRestart = true)
            if (freshH != null) {
                posted = freshH.post(runnable)
            }
        }
        if (!posted) {
            task.state.set(PendingWaitTask.STATE_CANCELLED)
            pendingWaitTasks.remove(task)
            return PjsipDispatchResult.Unavailable("PJSIP handler rejected post for $label")
        }

        val completed = try {
            task.latch.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            pendingWaitTasks.remove(task)
            if (task.state.compareAndSet(PendingWaitTask.STATE_PENDING, PendingWaitTask.STATE_CANCELLED)) {
                try { h.removeCallbacks(runnable) } catch (_: Throwable) {}
            }
            log("runOnPjsipThreadDispatch ($label) interrupted: ${e.message}", true)
            Thread.currentThread().interrupt()
            return PjsipDispatchResult.Failed(e)
        }

        pendingWaitTasks.remove(task)
        if (!completed) {
            val cancelledBeforeStart = task.state.compareAndSet(
                PendingWaitTask.STATE_PENDING,
                PendingWaitTask.STATE_CANCELLED
            )
            if (cancelledBeforeStart) {
                try { h.removeCallbacks(runnable) } catch (_: Throwable) {}
            }
            val runningLabel = activePjsipTaskLabel
            val startedAt = activePjsipTaskStartedAtMs
            val activeFor = if (startedAt > 0L) (System.currentTimeMillis() - startedAt).coerceAtLeast(0L) else 0L
            return PjsipDispatchResult.TimedOut(
                wasRunning = !cancelledBeforeStart,
                activeTask = runningLabel,
                activeForMs = activeFor
            )
        }

        if (task.state.get() == PendingWaitTask.STATE_CANCELLED) {
            return PjsipDispatchResult.Unavailable("PJSIP thread stopped while waiting for $label")
        }

        error?.let {
            log("runOnPjsipThreadDispatch ($label) error: ${it.message}", true)
            return PjsipDispatchResult.Failed(it)
        }
        @Suppress("UNCHECKED_CAST")
        return PjsipDispatchResult.Completed(result as T)
    }

    /**
     * Blocking variant used by callers that need the result (makeCall, queries).
     * Only call from a non-main thread.
     */
    internal fun <T> runOnPjsipThreadAndWait(
        timeoutMs: Long = 15_000L,
        label: String = "op",
        ensureThread: Boolean = false,
        block: () -> T
    ): T? {
        return when (val dispatch = runOnPjsipThreadDispatch(label, timeoutMs, ensureThread, block)) {
            is PjsipDispatchResult.Completed -> dispatch.value
            is PjsipDispatchResult.TimedOut -> {
                log(
                    "runOnPjsipThreadAndWait ($label) timed out after ${timeoutMs}ms " +
                        "(wasRunning=${dispatch.wasRunning}, activeTask=${dispatch.activeTask}, activeForMs=${dispatch.activeForMs})",
                    true
                )
                null
            }
            is PjsipDispatchResult.Unavailable -> {
                log("runOnPjsipThreadAndWait ($label) unavailable: ${dispatch.reason}", true)
                null
            }
            is PjsipDispatchResult.Failed -> null
        }
    }

    private fun ensurePjsipThread(forceRestart: Boolean = false): Handler? {
        synchronized(threadLock) {
            val existingThread = pjsipThread
            val existingHandler = pjsipHandler
            if (!forceRestart && existingThread != null && existingThread.isAlive && !isStoppingThread && existingHandler != null) {
                return existingHandler
            }
            if (forceRestart) {
                try { existingHandler?.removeCallbacksAndMessages(null) } catch (_: Throwable) {}
                try { existingThread?.quitSafely() } catch (_: Throwable) {}
            }
            val t = HandlerThread("PjsipThread").apply { start() }
            val h = Handler(t.looper)
            isStoppingThread = false
            pjsipThread = t
            pjsipHandler = h
            // Post registration so the constant thread the worker sees is this one.
            h.post {
                registerCurrentThreadEx()
                log("PJSIP app thread ready: ${Thread.currentThread().name}", false)
            }
            return h
        }
    }

    private fun stopPjsipThread(expectedGeneration: Long? = null) {
        val pendingToCancel: List<PendingWaitTask>
        val handlerToStop: Handler?
        val threadToStop: HandlerThread?
        synchronized(threadLock) {
            if (expectedGeneration != null && expectedGeneration != engineGeneration) {
                return
            }
            isStoppingThread = true
            handlerToStop = pjsipHandler
            threadToStop = pjsipThread
            pjsipThread = null
            pjsipHandler = null
            pendingToCancel = synchronized(pendingWaitTasks) { pendingWaitTasks.toList() }
        }
        pendingToCancel.forEach { task ->
            if (task.state.compareAndSet(PendingWaitTask.STATE_PENDING, PendingWaitTask.STATE_CANCELLED)) {
                pendingWaitTasks.remove(task)
                task.latch.countDown()
            }
        }
        try {
            handlerToStop?.removeCallbacksAndMessages(null)
        } catch (_: Throwable) {}
        try {
            threadToStop?.quitSafely()
        } catch (_: Throwable) {}
    }

    @Volatile
    internal var endpoint: Endpoint? = null
    private var isLibraryLoaded = false
    internal val accountMap = java.util.concurrent.ConcurrentHashMap<String, SipAccountDelegate>()
    internal val accountConfigs = java.util.concurrent.ConcurrentHashMap<String, SipAccount>()
    private val accountRetryAttempts = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val accountUsingIpv6 = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private val accountNat64Prefix = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val accountForceNat64Ipv6 = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val accountNat64UpgradeAttempted = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    @Volatile
    private var lastNat64NetworkHandle: Long = 0L
    internal val callMap = java.util.concurrent.ConcurrentHashMap<Int, SipCallDelegate>()
    internal val registeredThreads = java.util.Collections.synchronizedSet(mutableSetOf<Long>())

    fun setAccountRetryAttempt(accountId: String, attempt: Int) {
        if (attempt <= 0) {
            accountRetryAttempts.remove(accountId)
        } else {
            accountRetryAttempts[accountId] = attempt
        }
    }

    internal fun onNat64Ipv6RewriteDetected(
        accountId: String,
        source: String,
        rawMessageOrSdp: String?
    ) {
        if (accountId.isBlank() || rawMessageOrSdp.isNullOrBlank()) return
        if (accountUsingIpv6[accountId] == true) return
        val prefix = accountNat64Prefix[accountId]
        val matchedIp = SipRegistrationPolicy.detectNat64Ipv6Rewrite(rawMessageOrSdp, prefix) ?: return
        if (!accountNat64UpgradeAttempted.add(accountId)) return
        accountForceNat64Ipv6.add(accountId)
        log(
            "NAT64 SIP-ALG rewrite detected for $accountId via $source (matched=$matchedIp) " +
                "while on IPv4 — upgrading to native IPv6 NAT64 transport + media",
            false
        )
        if (!hasAnyLiveSipCall()) {
            triggerNat64UpgradeAsync(accountId)
        } else {
            log("Deferring NAT64 IPv6 upgrade for $accountId until active call ends", false)
        }
    }

    internal fun onNat64Ipv6RegistrationFailed(accountId: String) {
        if (accountId.isBlank()) return
        if (accountUsingIpv6[accountId] == true && accountForceNat64Ipv6.remove(accountId)) {
            log(
                "NAT64 IPv6 forced registration failed for $accountId — reverting to IPv4 CLAT for this network",
                true
            )
        }
    }

    private fun triggerNat64UpgradeAsync(accountId: String) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (hasAnyLiveSipCall()) return@launch
                if (accountId !in accountForceNat64Ipv6) return@launch
                if (accountUsingIpv6[accountId] == true) return@launch
                val account = accountConfigs[accountId] ?: return@launch
                prewarmDnsHosts(listOf(account))
                if (hasAnyLiveSipCall()) return@launch
                if (accountId !in accountForceNat64Ipv6) return@launch
                if (accountUsingIpv6[accountId] == true) return@launch
                addAccount(account, forceRecreate = true)
            } catch (e: Throwable) {
                log("NAT64 IPv6 upgrade failed for $accountId: ${e.message}", true)
            }
        }
    }

    private fun schedulePendingNat64UpgradesIfAny() {
        val pending = accountForceNat64Ipv6.filter { accId ->
            accountUsingIpv6[accId] != true && accountConfigs.containsKey(accId)
        }
        pending.forEach { accId ->
            log("Running deferred NAT64 IPv6 upgrade for $accId after call ended", false)
            triggerNat64UpgradeAsync(accId)
        }
    }

    fun hasActiveCalls(): Boolean =
        callMap.isNotEmpty() || (_callSession.value != null && _callSession.value?.state != CallState.DISCONNECTED)
    internal val localHangupCauses = java.util.concurrent.ConcurrentHashMap<Int, Int>()
    internal val sipLegs = java.util.concurrent.ConcurrentHashMap<Int, CallSession>()
    internal val sipLegConnectedAtMs = java.util.concurrent.ConcurrentHashMap<Int, Long>()
    internal val conferenceCallIds = java.util.Collections.synchronizedSet(mutableSetOf<Int>())
    private val stateSyncLock = Any()
    @Volatile internal var focusedSipCallId: Int? = null
    @Volatile internal var sipConferenceMuted: Boolean = false

    /** Track the native call object for a pending outgoing call (callId == -1) so we can cancel it if user hangs up before makeCall returns. */
    @Volatile internal var pendingOutgoingCall: SipCallDelegate? = null

    private val transportManager = SipTransportManager()

    internal lateinit var audioManager: AudioManager
    internal var audioRouter: SipAudioRouter? = null
    internal var appContext: android.content.Context? = null

    internal fun isAudioManagerInitialized(): Boolean = ::audioManager.isInitialized

    internal fun createUnholdCallOpParam(): CallOpParam {
        return CallOpParam(true).apply {
            opt.flag = opt.flag or pjsua_call_flag.PJSUA_CALL_UNHOLD.swigValue().toLong()
        }
    }

    internal fun probeDir(): java.io.File? =
        appContext?.let { ctx ->
            java.io.File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "probes")
                .apply { if (!exists()) mkdirs() }
        }

    private val initLock = Any()
    private var initCallCount = 0

    internal val _callSession = MutableStateFlow<CallSession?>(null)
    val callSession: StateFlow<CallSession?> = _callSession.asStateFlow()

    private val _sipConferenceState = MutableStateFlow(ConferenceUiState())
    val sipConferenceState: StateFlow<ConferenceUiState> = _sipConferenceState.asStateFlow()

    // A2: the audio route as CONFIRMED by Telecom via onCallAudioStateChanged.
    // This only fires once the framework has actually switched the route
    // (i.e. the Bluetooth SCO link is established), so it is the reliable signal
    // for "Bluetooth audio is live" instead of assuming it from device presence.
    private val _confirmedAudioRoute = MutableStateFlow<AudioDeviceMode?>(null)
    val confirmedAudioRoute: StateFlow<AudioDeviceMode?> = _confirmedAudioRoute.asStateFlow()

    fun setConfirmedAudioRoute(route: AudioDeviceMode?) {
        _confirmedAudioRoute.value = route
    }

    @Volatile
    internal var preferredAudioRoute: AudioDeviceMode? = null

    fun setPreferredAudioRoute(route: AudioDeviceMode?) {
        preferredAudioRoute = route
    }

    internal val _registrationEvents = MutableSharedFlow<RegistrationEvent>(
        replay = 0,
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val registrationEvents: SharedFlow<RegistrationEvent> = _registrationEvents.asSharedFlow()

    private val _transportDisconnectedEvents = MutableSharedFlow<String>(
        replay = 0,
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val transportDisconnectedEvents: SharedFlow<String> = _transportDisconnectedEvents.asSharedFlow()

    @Volatile
    private var isManagingTransports: Boolean = false
    @Volatile
    private var transportManageGraceUntilMs: Long = 0L
    @Volatile
    private var isRecyclingEndpoint: Boolean = false
    @Volatile
    private var lastEndpointRecycleMs: Long = 0L

    internal fun getNativeErrorText(errCode: Int): String {
        if (errCode == 0) return ""
        return try {
            endpoint?.utilStrError(errCode)?.trim().orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }

    /**
     * Pre-warms Android netd DNS cache and SIP SRV records on Dispatchers.IO with a bounded
     * timeout before calling PJSIP account creation so bionic getaddrinfo() does not block
     * PjsipThread during Wi-Fi <-> Mobile Data transitions or DNS outages.
     */
    suspend fun prewarmDnsHosts(
        accounts: List<SipAccount>,
        timeoutMs: Long = 2_500L,
        context: Context? = null,
        network: Network? = null
    ) {
        val enabled = accounts.filter { it.isEnabled }
        if (enabled.isEmpty()) return

        val cm = (context ?: appContext)?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val activeNet = network ?: try { cm?.activeNetwork } catch (_: Throwable) { null }

        val activeNetHandle = try { activeNet?.networkHandle ?: 0L } catch (_: Throwable) { 0L }
        val hosts = enabled
            .flatMap { acc ->
                val (domainHost, _) = SipRegistrationPolicy.sanitizeDomainAndPort(acc.domain, acc.port)
                val cleanProxy = SipRegistrationPolicy.sanitizeProxyHost(acc.proxy)
                val proxyHost = extractProxyHostname(cleanProxy)
                listOf(domainHost, proxyHost)
            }
            .map { it.trim().removePrefix("[").removeSuffix("]") }
            .filter {
                it.isNotBlank() &&
                    !SipRegistrationPolicy.isIpAddressLiteral(it) &&
                    SipDnsResolver.getHostAddressFamily(it, activeNetHandle) == null
            }
            .distinct()

        val srvLookups = enabled
            .mapNotNull { acc ->
                val (domainHost, resolvedPort) = SipRegistrationPolicy.sanitizeDomainAndPort(acc.domain, acc.port)
                val cleanProxy = SipRegistrationPolicy.sanitizeProxyHost(acc.proxy)
                val bareDomain = domainHost.trim().removePrefix("[").removeSuffix("]")
                if (resolvedPort == null && cleanProxy.isBlank() &&
                    bareDomain.isNotBlank() && !SipRegistrationPolicy.isIpAddressLiteral(bareDomain)
                ) {
                    bareDomain to acc.transport
                } else {
                    null
                }
            }
            .distinct()

        if (hosts.isEmpty() && srvLookups.isEmpty()) return

        withTimeoutOrNull(timeoutMs) {
            withContext(Dispatchers.IO) {
                coroutineScope {
                    val aJobs = hosts.map { host ->
                        async {
                            try {
                                val addrs = if (activeNet != null) {
                                    activeNet.getAllByName(host)
                                } else {
                                    java.net.InetAddress.getAllByName(host)
                                }
                                SipDnsResolver.recordAddressFamilyResult(host, addrs, activeNetHandle)
                            } catch (_: Throwable) {
                            }
                        }
                    }
                    val srvJobs = srvLookups.map { (domain, transport) ->
                        async {
                            try {
                                SipDnsResolver.resolveAndCacheSrv(
                                    domain = domain,
                                    transport = transport,
                                    cm = cm,
                                    network = activeNet
                                )
                            } catch (_: Throwable) {
                            }
                        }
                    }
                    (aJobs + srvJobs).awaitAll()
                }
            }
        }
    }

    private fun extractProxyHostname(cleanProxy: String): String {
        val withoutParams = cleanProxy.substringBefore(';').trim()
        if (withoutParams.isEmpty()) return ""
        return if (withoutParams.startsWith("[")) {
            withoutParams.substringBefore(']').removePrefix("[")
        } else if (withoutParams.count { it == ':' } > 1) {
            withoutParams
        } else {
            withoutParams.substringBefore(':')
        }
    }

    private val _sipDetectedBalances = MutableStateFlow<Map<String, MizuParsedBalance>>(emptyMap())
    val sipDetectedBalances: StateFlow<Map<String, MizuParsedBalance>> = _sipDetectedBalances.asStateFlow()

    private val lastProbeAtMs = java.util.concurrent.ConcurrentHashMap<String, Long>()

    internal fun reportSipDetectedBalance(accountId: String, parsed: MizuParsedBalance) {
        if (accountId.isBlank()) return
        _sipDetectedBalances.update { curr ->
            curr + (accountId to parsed)
        }
        logEx("MizuBalance [$accountId] via ${parsed.source.label}: ${parsed.displayText}", false)
    }

    fun clearSipDetectedBalance(accountId: String) {
        lastProbeAtMs.remove(accountId)
        _sipDetectedBalances.update { curr -> curr - accountId }
    }

    fun probeAccountBalance(accountId: String) {
        val now = System.currentTimeMillis()
        val prev = lastProbeAtMs[accountId] ?: 0L
        if (now - prev < 3_000L) return
        lastProbeAtMs[accountId] = now
        runOnPjsipThread {
            registerCurrentThreadEx()
            try {
                accountMap[accountId]?.setRegistration(true)
            } catch (_: Throwable) {}
        }
    }

    @Volatile
    var onIncomingCall: ((CallSession) -> Unit)? = null
    @Volatile
    var onCallWaitingReceived: ((CallSession) -> Unit)? = null
    @Volatile
    var onOutgoingCallStarted: ((CallSession) -> Unit)? = null
    @Volatile
    var onCallDisconnected: ((callId: Int) -> Unit)? = null
    @Volatile
    var onSipLegEnded: ((session: CallSession, disconnectCode: Int?, disconnectReason: String?, connectedAtMs: Long) -> Unit)? = null

    // Recorder is written/deleted from two threads: the PJSIP worker (call
    // callbacks under pjsipLock) and the PJSIP handler thread (startRecording/
    // stopRecording). Making the reference volatile ensures every reader sees
    // the latest value, and all native delete() calls are serialized under
    // pjsipLock (see startRecording/stopRecording) to prevent double-delete.
    @Volatile
    internal var recorder: org.pjsip.pjsua2.AudioMediaRecorder? = null
    @Volatile
    internal var pendingRecordingFilePath: String? = null
    @Volatile
    internal var recordingAnnouncementEnabled: Boolean = true
    @Volatile
    private var announcementPlayer: org.pjsip.pjsua2.AudioMediaPlayer? = null
    private val announcementToken = java.util.concurrent.atomic.AtomicLong(0L)
    private val recordingEpoch = java.util.concurrent.atomic.AtomicLong(0L)
    private var logWriter: LogWriter? = null

    internal fun getAccountDisplayName(accountId: String): String =
        accountConfigs[accountId]?.displayName.orEmpty()

    @Volatile private var _dndActive = false
    fun setDndActive(active: Boolean) { _dndActive = active }
    fun isDndActive(): Boolean = _dndActive

    private var currentEcEnabled = true
    private var currentNsEnabled = true
    private var currentAgcEnabled = true

    @Volatile
    private var globalEcEnabled = true
    @Volatile
    private var globalNsEnabled = true
    @Volatile
    private var globalAgcEnabled = true

    /**
     * Global audio-processing preferences (Echo Cancellation, Noise Suppression,
     * Auto Gain Control) chosen in Settings.
     *
     * The PJSIP wrapper does not expose its AudioRecord session for safely
     * attaching native effects, so software EC/NS stay off and the platform's
     * device processing (e.g. hardware AEC, Android NoiseSuppressor) is used.
     * These preferences are cached and logged here so future engine hooks can
     * honor them; they also feed the per-account cache below for continuity.
     */
    fun applyGlobalAudioSettings(ec: Boolean, ns: Boolean, agc: Boolean) {
        globalEcEnabled = ec
        globalNsEnabled = ns
        globalAgcEnabled = agc
        // Nothing is re-applied to PJSIP here by design — see class comment.
        log("Global audio settings: EC=$ec, NS=$ns, AGC=$agc (device processing only)")
    }

    // ------------------------------------------------------------------
    // Global NAT traversal (TURN relay) settings — universal, applies to ALL
    // accounts (configured once in Settings → Network). ICE + STUN + IPv6 handle
    // most NAT types for free; TURN is only a fallback for symmetric/CGNAT where
    // no amount of STUN tuning helps. Credentials are user-supplied, never baked
    // into the app.
    // ------------------------------------------------------------------
    @Volatile
    private var globalTurnServer: String? = null
    @Volatile
    private var globalTurnUsername: String? = null
    @Volatile
    private var globalTurnPassword: String? = null
    @Volatile
    private var globalTurnTransport: TurnTransport = TurnTransport.UDP

    /**
     * Called by SipService whenever the global NAT settings change. Re-applies
     * them by re-adding all enabled accounts so the new TURN config takes effect
     * without a restart.
     */
    fun updateGlobalNatSettings(server: String?, username: String?, password: String?, transport: TurnTransport) {
        val changed = globalTurnServer != server ||
                globalTurnUsername != username ||
                globalTurnPassword != password ||
                globalTurnTransport != transport
        globalTurnServer = server
        globalTurnUsername = username
        globalTurnPassword = password
        globalTurnTransport = transport
        if (!changed) return
        val accounts = accountMap.keys.toList()
        val fresh = accountConfigs.values.toList()
        log(
            "Global NAT settings updated: TURN server=${server ?: "(none)"} transport=$transport" +
                if (accounts.isNotEmpty()) " → re-adding enabled accounts" else "",
            false
        )
        // Re-add every account currently configured so ICE/TURN negotiation picks
        // up the new global values.
        if (accounts.isNotEmpty()) {
            runOnPjsipThread {
                registerCurrentThreadEx()
                fresh.forEach { reAddAccountIfNeeded(it) }
            }
        }
    }

    private fun reAddAccountIfNeeded(account: SipAccount) {
        if (!account.isEnabled) return
        if (accountMap.containsKey(account.id)) {
            removeAccountOnPjsipThread(account.id)
        }
        addAccountOnPjsipThread(account)
    }

    private fun resultOrNull(server: String?): String? = server?.trim()?.ifBlank { null }

    // D5: reliable side-channel for the final SIP disconnect code/reason.
    // StateFlow conflates intermediate values, so the DISCONNECTED-stamped
    // session can be skipped for slow collectors. This field is set on the
    // PJSIP thread right before the session is nulled, and consumed by
    // SipService.observeCallState() when it sees session == null.
    @Volatile internal var pendingDisconnectInfo: Pair<Int?, String?>? = null

    // Task 7 — TURN/media failure graceful degradation.
    // Set (on the PJSIP thread) when a call is torn down because its media
    // transport hit PJSUA_CALL_MEDIA_ERROR (ICE/TURN allocation failure, e.g.
    // relay quota exhausted or UDP blocked). Consumed by
    // SipService.observeCallState() to show a user-visible toast instead of a
    // silent hang/stuck call screen. Only affects calls that actually needed the
    // relay — direct-connect calls never set it.
    @Volatile internal var mediaFailureToastShownFor: Int = -1

    // On disconnect, the session stays alive briefly so the user hears the busy
    // tone/announcement (2s for 486/487, 500ms otherwise) before the screen closes.
    // nullSessionIfStale() must not preempt that delay, so SipCallDelegate records a
    // grace deadline here; the stale-session watchdog skips until it passes.
    @Volatile internal var disconnectGraceUntilMs: Long = 0L

    /** Mark the current disconnect as holding the session for [delayMs]. */
    fun beginDisconnectHold(delayMs: Long) {
        disconnectGraceUntilMs = System.currentTimeMillis() + delayMs
    }

    fun consumeDisconnectInfo(): Pair<Int?, String?>? {
        val v = pendingDisconnectInfo
        pendingDisconnectInfo = null
        return v
    }

    internal fun logEx(message: String, isError: Boolean = false) {
        try {
            if (isError) Log.e(TAG, message) else Log.d(TAG, message)
        } catch (_: Throwable) {}
        try {
            com.ipdial.util.SipLogger.log(TAG, message)
        } catch (_: Throwable) {}
    }

    internal fun registerCurrentThreadEx() {
        val ep = endpoint ?: return
        val threadId = @Suppress("DEPRECATION") Thread.currentThread().id
        if (registeredThreads.contains(threadId)) return
        try {
            // Some older PJSIP wrappers don't have libIsThreadRegistered().
            // libRegisterThread is usually safe to call multiple times or 
            // handles already-registered threads internally.
            val threadName = Thread.currentThread().name ?: "SipEngineThread"
            ep.libRegisterThread(threadName)
            registeredThreads.add(threadId)
        } catch (e: Throwable) {
            // Only log if it's not a "Thread already registered" type error
            val msg = e.message ?: ""
            if (!msg.contains("already registered", ignoreCase = true)) {
                logEx("Thread registration info: $msg", false)
            }
            // Still mark as registered to avoid repeated attempts if it failed for this reason
            registeredThreads.add(threadId)
        }
    }

    /** Safely dispose and delete a native account without holding pjsipLock across PJSUA_LOCK. */
    private fun deleteAccountNative(account: SipAccountDelegate?) {
        account?.deleteSafely()
    }

    internal fun safeCaptureDevMedia(adm: AudDevManager?): AudioMedia? =
        try {
            adm?.captureDevMedia
        } catch (e: Throwable) {
            log("safeCaptureDevMedia unavailable: ${e.message}", false)
            null
        }

    internal fun safePlaybackDevMedia(adm: AudDevManager?): AudioMedia? =
        try {
            adm?.playbackDevMedia
        } catch (e: Throwable) {
            log("safePlaybackDevMedia unavailable: ${e.message}", false)
            null
        }

    private fun log(message: String, isError: Boolean = false) = logEx(message, isError)

    private fun registerCurrentThread() = registerCurrentThreadEx()

    fun init(context: Context): Long {
        val gen = synchronized(threadLock) { ++engineGeneration }
        initCallCount++
        appContext = context.applicationContext
        RecordingAnnouncementManager.prepareAsync(context)
        val callId = initCallCount
        @Suppress("DEPRECATION")
        val threadInfo = "${Thread.currentThread().name}[${Thread.currentThread().id}]"
        log("init() called (#$callId gen=$gen from $threadInfo)")

        if (endpoint != null) {
            log("init() skipped (#$callId) — endpoint already set")
            return gen
        }

        // The whole PJSIP endpoint lifecycle belongs on the dedicated PJSIP thread:
        // create + libCreate + libInit + libStart all run there so no other thread
        // can race the native init.
        val h = ensurePjsipThread() ?: return gen
        h.post {
            doInitLocked(context, callId)
        }
        return gen
    }

    /** Initializes PJSIP on the dedicated PJSIP thread and waits for libStart() completion. */
    fun initAndAwait(context: Context): Long {
        val gen = synchronized(threadLock) { ++engineGeneration }
        initCallCount++
        appContext = context.applicationContext
        RecordingAnnouncementManager.prepareAsync(context)
        val callId = initCallCount
        @Suppress("DEPRECATION")
        val threadInfo = "${Thread.currentThread().name}[${Thread.currentThread().id}]"
        log("initAndAwait() called (#$callId gen=$gen from $threadInfo)")

        // Always serialize onto PjsipThread even if endpoint appears non-null so we cannot
        // return while an in-flight destroy() on PjsipThread is tearing down the old endpoint.
        ensurePjsipThread()
        runOnPjsipThreadAndWait(timeoutMs = 20_000L, label = "init#$callId", ensureThread = true) {
            doInitLocked(context, callId)
        }
        return gen
    }

    fun isAccountLive(accountId: String): Boolean =
        endpoint != null && accountMap.containsKey(accountId) && accountConfigs.containsKey(accountId)

    /**
     * Reads the current native PJSIP registration state for [accountId] on the PJSIP thread.
     * Used to reconcile UI/DataStore state if an async event was missed or stuck in REGISTERING.
     */
    fun queryLiveRegistrationState(accountId: String): RegistrationEvent? {
        if (endpoint == null) return null
        return runOnPjsipThreadAndWait(timeoutMs = 3_000L, label = "queryLiveReg:$accountId", ensureThread = false) {
            registerCurrentThreadEx()
            val acc = accountMap[accountId] ?: return@runOnPjsipThreadAndWait null
            val ai = try { acc.info } catch (_: Throwable) { null } ?: return@runOnPjsipThreadAndWait null
            val rawCode = try {
                SipRegistrationPolicy.extractSipStatusCode(ai.regStatus?.swigValue(), null)
            } catch (e: Throwable) {
                SipRegistrationPolicy.extractSipStatusCode(null, e.message)
            }
            val regLastErr = try { ai.regLastErr } catch (_: Throwable) { 0 }
            val reason = try { ai.regStatusText?.trim().orEmpty() } catch (_: Throwable) { "" }
            val status = SipAccountDelegate.classifyRegStatus(
                statusCode = rawCode,
                isActive = ai.regIsActive,
                regLastErr = regLastErr,
                reason = reason
            )
            RegistrationEvent(
                accountId = accountId,
                status = status,
                statusCode = rawCode,
                reason = reason,
                regLastErr = regLastErr
            )
        }
    }

    /**
     * Triggers a single non-destructive SIP REGISTER refresh on an already-added account
     * without tearing down transports or clearing UI status unless the refresh fails.
     */
    fun refreshExistingAccountIfIdle(accountId: String) {
        if (endpoint == null) return
        ensurePjsipThread()
        runOnPjsipThread {
            registerCurrentThreadEx()
            val acc = accountMap[accountId] ?: return@runOnPjsipThread
            try {
                acc.setRegistration(true)
            } catch (e: Throwable) {
                if (!isPjsipBusyError(e)) {
                    log("refreshExistingAccountIfIdle failed for $accountId: ${e.message}", true)
                    _registrationEvents.tryEmit(
                        RegistrationEvent(accountId, RegStatus.ERROR, 0, e.message ?: "Refresh failed")
                    )
                }
            }
        }
    }

    private fun doInitLocked(context: Context, callId: Int) {
        registerCurrentThreadEx()
        synchronized(initLock) {
            if (endpoint != null) {
                log("init() skipped in synchronized block (#$callId) — endpoint already set")
                return
            }

            try {
                if (!isLibraryLoaded) {
                    try {
                        System.loadLibrary("pjsua2")
                        isLibraryLoaded = true
                        log("#$callId: Native library pjsua2 loaded")
                    } catch (e: Throwable) {
                        log("#$callId: Failed to load pjsua2 (ABIs=${Build.SUPPORTED_ABIS.joinToString()}): ${e.message}", true)
                        return
                    }
                }

                audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

                log("#$callId: Creating PJSIP Endpoint...")

                var createdEp: Endpoint? = null
                var createdWriter: LogWriter? = null
                try {
                    val ep = try {
                        object : Endpoint() {
                            override fun onTransportState(prm: OnTransportStateParam) {
                                try {
                                    val st = prm.state
                                    val err = prm.lastError
                                    val inGrace = err == 0 && System.currentTimeMillis() < transportManageGraceUntilMs
                                    if (!isManagingTransports && !inGrace && st == pjsip_transport_state.PJSIP_TP_STATE_DISCONNECTED) {
                                        log("onTransportState: transport disconnected (lastError=$err)", true)
                                        _transportDisconnectedEvents.tryEmit("tp_disconnected:$err")
                                    }
                                } catch (_: Throwable) {}
                            }
                        }
                    } catch (e: Throwable) {
                        log("#$callId: CRITICAL: Failed to create Endpoint instance: ${e.message}", true)
                        return
                    }
                    createdEp = ep

                    try {
                        ep.libCreate()
                        @Suppress("DEPRECATION")
                        registeredThreads.add(Thread.currentThread().id)
                        log("#$callId: PJSIP libCreate() successful")
                    } catch (e: Throwable) {
                        log("#$callId: CRITICAL: PJSIP libCreate() failed: ${e.message}", true)
                        runCatching { ep.delete() }
                        return
                    }

                    log("#$callId: Thread already registered (pj_init in Endpoint constructor)")

                    val writer = object : LogWriter() {
                        override fun write(entry: LogEntry) {
                            try {
                                val msg = entry.msg
                                if (!msg.isNullOrBlank()) {
                                    val trimmed = msg.trim()
                                    com.ipdial.util.SipLogger.log("PJSIP", trimmed)
                                    Log.d("PJSIP", trimmed)
                                    if (trimmed.contains("RX ", ignoreCase = false) ||
                                        trimmed.contains("Balance", ignoreCase = true) ||
                                        trimmed.contains("Credit", ignoreCase = true) ||
                                        trimmed.contains("iTelSwitch", ignoreCase = true)
                                    ) {
                                        val parsed = MizuBalanceEngine.extractFromRawSipLogMessage(trimmed)
                                        if (parsed != null) {
                                            val matchedId = MizuBalanceEngine.matchAccountIdForRawSipPacket(
                                                trimmed,
                                                accountConfigs.values
                                            )
                                            if (matchedId != null) {
                                                reportSipDetectedBalance(matchedId, parsed)
                                            }
                                        }
                                    }
                                }
                            } catch (_: Throwable) {}
                        }
                    }
                    createdWriter = writer
                    this.logWriter = writer

                    ep.apply {
                        val isEmulator = DeviceUtil.isEmulator()
                        val epCfg = EpConfig().apply {
                            logConfig.level = 4
                            logConfig.consoleLevel = 4
                            logConfig.writer = writer

                            medConfig.apply {
                                clockRate = 16000
                                // BlueStacks' virtual HAL only advertises 48 kHz; a 16 kHz OpenSL
                                // capture stream returns digital silence there. Force 48 kHz so the
                                // OpenSL input is served a supported rate (48 kHz is universally
                                // supported on real devices too, so this is safe everywhere).
                                sndClockRate = 48000
                                val hasHwAec = try { android.media.audiofx.AcousticEchoCanceler.isAvailable() } catch(e: Exception) { false }
                                
                                // The bundled software EC crashes in pjmedia_echo_capture
                                // on some Android AudioRecord implementations. Rely only on
                                // the device audio processing path and keep PJSIP processing off.
                                ecOptions = 0
                                ecTailLen = 0
                                log("PJSIP software audio processing disabled; using device audio processing only.")

                                // Stream VAD off. With VAD on, a quiet/low-gain microphone was
                                // classified as silence and the far end received no speech at all.
                                noVad = true
                                // DSP quality 8 for cleaner 48 kHz <-> 16 kHz / 8 kHz resampling on ARM64.
                                quality = 8
                                channelCount = 1
                                audioFramePtime = 20

                                // Jitter buffer tuned for bursty mobile-network RTP delivery while
                                // capping pre-buffer growth so conversational latency stays responsive.
                                jbInit = 60
                                jbMinPre = 60
                                jbMaxPre = 200
                                jbMax = 400
                            }
                            uaConfig.apply {
                                userAgent = "IPDial/1.1 (Android)"
                                maxCalls = 8
                                stunIgnoreFailure = true
                                // Do not populate uaConfig.stunServer at libInit() time: PJSIP
                                // probes endpoint STUN servers synchronously during libInit(), which
                                // stalls PjsipThread for 10-16+ seconds on carrier/firewall networks
                                // that drop UDP STUN and times out engine init / account setup.
                            }
                        }
                        libInit(epCfg)

                        libStart()
                        log("#$callId: PJSIP started successfully")

                        try {
                            val adm = ep.audDevManager()
                            val devs = adm.enumDev()
                            // Log available audio drivers for diagnostics. We intentionally
                            // do NOT force the Java Audio driver here: forcing it breaks mic
                            // capture on platforms where OpenSL ES is the working driver
                            // (e.g. emulators where Linphone works). Let PJSIP auto-select
                            // the device the platform actually supports.
                            for (i in 0 until devs.size.toInt()) {
                                val info = try { devs.get(i) } catch (_: Throwable) { null }
                                log("Audio Device [$i]: ${info?.name} (Driver: ${info?.driver})")
                            }
                            adm.setCaptureDev(-1)
                            adm.setPlaybackDev(-1)
                            try {
                                adm.setEcOptions(0, 0)
                            } catch (_: Throwable) {}
                        } catch (e: Exception) {
                            log("Failed to configure audio devices: ${e.message}", true)
                        }

                        endpoint = ep
                    }
                } catch (e: Throwable) {
                    endpoint = null
                    log("#$callId: PJSIP init failed: ${e.message}", true)
                    runCatching { createdEp?.libDestroy() }
                    runCatching { createdEp?.delete() }
                    runCatching { createdWriter?.delete() }
                    if (this.logWriter === createdWriter) {
                        this.logWriter = null
                    }
                }
            } catch (outer: Throwable) {
                endpoint = null
                log("#$callId: PJSIP init outer failed: ${outer.message}", true)
            }
        }
    }

    fun addAccount(account: SipAccount, forceRecreate: Boolean = false): Boolean {
        logEx("addAccount requested: id=${account.id} user=${account.username} forceRecreate=$forceRecreate")
        ensurePjsipThread()
        var dispatch = runOnPjsipThreadDispatch(
            label = "addAccount:${account.id}",
            timeoutMs = 20_000L,
            ensureThread = true
        ) {
            addAccountOnPjsipThread(account, forceRecreate = forceRecreate)
        }
        if (dispatch is PjsipDispatchResult.Unavailable) {
            log("addAccount thread was restarting (${dispatch.reason}); retrying once for ${account.id}", false)
            ensurePjsipThread(forceRestart = true)
            dispatch = runOnPjsipThreadDispatch(
                label = "addAccountRetry:${account.id}",
                timeoutMs = 20_000L,
                ensureThread = true
            ) {
                addAccountOnPjsipThread(account, forceRecreate = forceRecreate)
            }
        }
        return when (dispatch) {
            is PjsipDispatchResult.Completed -> dispatch.value
            is PjsipDispatchResult.TimedOut -> {
                log(
                    "addAccount timed out waiting for PJSIP thread for ${account.id} " +
                        "(wasRunning=${dispatch.wasRunning}, activeTask=${dispatch.activeTask}, activeForMs=${dispatch.activeForMs})",
                    true
                )
                _registrationEvents.tryEmit(
                    RegistrationEvent(account.id, RegStatus.ERROR, 0, "Retrying SIP registration...")
                )
                false
            }
            is PjsipDispatchResult.Unavailable -> {
                log("addAccount unavailable for ${account.id}: ${dispatch.reason}", true)
                _registrationEvents.tryEmit(
                    RegistrationEvent(account.id, RegStatus.ERROR, 0, "Retrying SIP registration...")
                )
                false
            }
            is PjsipDispatchResult.Failed -> {
                log("addAccount failed with exception for ${account.id}: ${dispatch.error.message}", true)
                _registrationEvents.tryEmit(
                    RegistrationEvent(account.id, RegStatus.ERROR, 0, dispatch.error.message ?: "Account setup failed")
                )
                false
            }
        }
    }

    fun reregisterAccount(account: SipAccount, forceRecreate: Boolean = false) {
        logEx("reregisterAccount requested: id=${account.id} user=${account.username} forceRecreate=$forceRecreate")
        ensurePjsipThread()
        runOnPjsipThread {
            registerCurrentThreadEx()
            val existing = accountMap[account.id]
            if (!forceRecreate && existing != null) {
                try {
                    existing.setRegistration(true)
                    _registrationEvents.tryEmit(RegistrationEvent(account.id, RegStatus.REGISTERING, 0, "Registering..."))
                    return@runOnPjsipThread
                } catch (e: Throwable) {
                    if (isPjsipBusyError(e)) {
                        log("Account ${account.id} registration already in flight")
                        return@runOnPjsipThread
                    }
                    log("reregisterAccount setRegistration failed for ${account.id}, re-adding: ${e.message}", true)
                }
            }
            _registrationEvents.tryEmit(RegistrationEvent(account.id, RegStatus.REGISTERING, 0, "Registering..."))
            if (forceRecreate && existing != null) {
                log("reregisterAccount forceRecreate: rebuilding account ${account.id}", false)
                removeAccountOnPjsipThread(account.id)
            }
            addAccountOnPjsipThread(account, forceRecreate = forceRecreate)
        }
    }

    /**
     * Nudge all active SIP accounts on background Doze wakeup alarms so NAT pinhole
     * bindings and registrar state stay alive even if the OS paused native timers.
     */
    fun ensureKeepAliveRefresh(
        reason: String = "keepalive",
        targetAccountIds: Set<String>? = null
    ) {
        ensurePjsipThread()
        runOnPjsipThread {
            registerCurrentThreadEx()
            if (endpoint == null) return@runOnPjsipThread
            val activeIds = accountMap.keys.filter { accId ->
                targetAccountIds == null || accId in targetAccountIds
            }
            if (activeIds.isEmpty()) return@runOnPjsipThread
            log("ensureKeepAliveRefresh ($reason): refreshing ${activeIds.size} SIP account(s)")
            activeIds.forEach { accId ->
                val acc = accountMap[accId] ?: return@forEach
                try {
                    acc.setRegistration(true)
                } catch (e: Throwable) {
                    if (!isPjsipBusyError(e)) {
                        log("ensureKeepAliveRefresh ($accId): setRegistration failed: ${e.message}", true)
                    }
                }
            }
        }
    }

    private fun addAccountOnPjsipThread(
        account: SipAccount,
        forceRecreate: Boolean = false,
        allowEndpointRecycle: Boolean = true
    ): Boolean {
        registerCurrentThreadEx()
        logEx("addAccount: id=${account.id} user=${account.username} passLen=${account.password.length} forceRecreate=$forceRecreate")
        if (endpoint == null) {
            appContext?.let { ctx ->
                logEx("addAccount: endpoint was null, running lazy PJSIP init", false)
                doInitLocked(ctx, ++initCallCount)
            }
        }
        val ep = endpoint ?: run {
            logEx("addAccount failed: endpoint is null. PJSIP might not be initialized.", true)
            _registrationEvents.tryEmit(
                RegistrationEvent(account.id, RegStatus.ERROR, 0, "SIP engine unavailable")
            )
            return false
        }
        try {
            val existingConfig = accountConfigs[account.id]
            if (!forceRecreate && existingConfig != null) {
                val hasChanged = SipRegistrationPolicy.hasAccountRegistrationConfigChanged(existingConfig, account)

                if (!hasChanged) {
                    log("Account ${account.id} configuration unchanged, triggering re-registration")
                    // Check if the PJSIP account still exists before trying re-registration
                    val existingPjAcc = accountMap[account.id]
                    if (existingPjAcc != null) {
                        try {
                            existingPjAcc.setRegistration(true)
                        } catch (e: Throwable) {
                            // PJSIP_EBUSY (171001) means a REGISTER transaction is already
                            // in flight, so the account is registering on its own. Destroying
                            // and re-adding it here only churns the transport/transaction.
                            if (isPjsipBusyError(e)) {
                                log("Account ${account.id} already has a registration in flight, skipping re-registration")
                                return true
                            }
                            log("Re-registration failed for ${account.id}, force re-adding: ${e.message}", true)
                            // Account exists in our map but PJSIP internal state is lost
                            // Force remove and re-add synchronously on the PJSIP thread
                            removeAccountOnPjsipThread(account.id)
                            // Fall through to full addAccount below
                        }
                    } else {
                        log("Account ${account.id} not in accountMap, force adding", true)
                        // Fall through to full addAccount below
                    }
                    // Only return if re-registration succeeded (account still exists)
                    if (accountMap.containsKey(account.id)) {
                        return true
                    }
                }
            }

            if (accountMap.containsKey(account.id) || accountConfigs.containsKey(account.id)) {
                removeAccountOnPjsipThread(account.id)
            }

            val cleanUsername = account.username.trim().filter { !it.isWhitespace() }
            val (cleanDomain, explicitPort) = SipRegistrationPolicy.sanitizeDomainAndPort(account.domain, account.port)
            val cleanProxy = SipRegistrationPolicy.sanitizeProxyHost(account.proxy)
            if (cleanUsername.isBlank() || cleanDomain.isBlank()) {
                log("addAccount failed: blank username or domain for ${account.id}", true)
                _registrationEvents.tryEmit(
                    RegistrationEvent(account.id, RegStatus.ERROR, 0, "Invalid SIP username or domain")
                )
                return false
            }

            val cm = appContext?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val activeNet = try { cm?.activeNetwork } catch (_: Throwable) { null }
            val activeNetHandle = try { activeNet?.networkHandle ?: 0L } catch (_: Throwable) { 0L }
            if (activeNetHandle != 0L && lastNat64NetworkHandle != 0L && activeNetHandle != lastNat64NetworkHandle) {
                accountForceNat64Ipv6.clear()
                accountNat64UpgradeAttempted.clear()
                accountUsingIpv6.clear()
                accountNat64Prefix.clear()
            }
            if (activeNetHandle != 0L) {
                lastNat64NetworkHandle = activeNetHandle
            }
            val activeLink = try {
                if (cm != null && activeNet != null) cm.getLinkProperties(activeNet) else null
            } catch (_: Throwable) {
                null
            }
            val linkAddressHosts = activeLink?.linkAddresses
                ?.mapNotNull { it.address?.hostAddress }
                .orEmpty()
            val advertisedNat64Prefix = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                try {
                    activeLink?.nat64Prefix?.let { prefix ->
                        val addr = prefix.address.hostAddress
                        if (!addr.isNullOrBlank()) "$addr/${prefix.prefixLength}" else null
                    }
                } catch (_: Throwable) {
                    null
                }
            } else {
                null
            }
            val isNat64OrClatNetwork = SipRegistrationPolicy.isNat64OrClatLink(
                linkAddressHosts = linkAddressHosts,
                hasNat64Prefix = advertisedNat64Prefix != null
            ) || account.id in accountForceNat64Ipv6
            val effectiveNat64Prefix = advertisedNat64Prefix
                ?: if (isNat64OrClatNetwork) "64:ff9b::/96" else null

            val retryAttempt = accountRetryAttempts[account.id] ?: 0
            val cachedSrv = if (explicitPort == null && cleanProxy.isBlank() &&
                !SipRegistrationPolicy.isIpAddressLiteral(cleanDomain)
            ) {
                SipDnsResolver.selectSrvTarget(cleanDomain, account.transport, activeNetHandle, retryAttempt)
                    ?: if (activeNetHandle != 0L) {
                        SipDnsResolver.selectSrvTarget(cleanDomain, account.transport, 0L, retryAttempt)
                    } else {
                        null
                    }
            } else {
                null
            }
            val uriDomain = SipRegistrationPolicy.formatHostForUri(cleanDomain)
            val effectiveTargetHost = when {
                cleanProxy.isNotBlank() -> extractProxyHostname(cleanProxy)
                cachedSrv != null -> cachedSrv.target
                else -> cleanDomain.removePrefix("[").removeSuffix("]")
            }
            val isTargetIpv6Literal = SipRegistrationPolicy.isIpv6Literal(effectiveTargetHost)
            val isTargetIpv6Only = SipDnsResolver.isHostIpv6Only(effectiveTargetHost, activeNetHandle)
            val isTargetDualStack = SipDnsResolver.isHostDualStack(effectiveTargetHost, activeNetHandle)
            val nat64FallbackIpv4 = if (cleanProxy.isBlank() &&
                !isTargetIpv6Literal && !isTargetIpv6Only && !isTargetDualStack &&
                effectiveNat64Prefix != null
            ) {
                SipDnsResolver.getCachedIpv4Address(effectiveTargetHost, activeNetHandle)
            } else {
                null
            }
            val nat64FallbackIp = if (nat64FallbackIpv4 != null && effectiveNat64Prefix != null) {
                SipRegistrationPolicy.synthesizeNat64Ipv6(effectiveNat64Prefix, nat64FallbackIpv4)
            } else {
                null
            }
            val forceNat64Ipv6 = account.id in accountForceNat64Ipv6 && nat64FallbackIp != null
            val preferIpv6 = SipRegistrationPolicy.shouldPreferIpv6OnAttempt(
                isIpv6Literal = isTargetIpv6Literal,
                isIpv6Only = isTargetIpv6Only,
                isDualStack = isTargetDualStack,
                retryAttempt = retryAttempt,
                hasNat64Fallback = nat64FallbackIp != null,
                forceNat64Ipv6 = forceNat64Ipv6
            )

            transportManager.clearLastError()
            transportManager.createTransport(ep, account.transport, ::log, ipv6 = preferIpv6)
            var chosenTpId = transportManager.getTransportId(account.transport, ipv6 = preferIpv6)
            var sawTooManyTransports = transportManager.lastCreateErrorWasTooMany
            if (chosenTpId == -1 && preferIpv6) {
                transportManager.clearLastError()
                transportManager.createTransport(ep, account.transport, ::log, ipv6 = false)
                chosenTpId = transportManager.getTransportId(account.transport, ipv6 = false)
                sawTooManyTransports = sawTooManyTransports || transportManager.lastCreateErrorWasTooMany
            }

            if (chosenTpId == -1) {
                val ctx = appContext
                if (allowEndpointRecycle && sawTooManyTransports && ctx != null && !hasActiveCalls()) {
                    val otherConfigs = accountConfigs.values
                        .filter { it.isEnabled && it.id != account.id }
                        .toList()
                    log(
                        "addAccount: PJ_ETOOMANY (70010) for ${account.id} — recycling PJSIP endpoint to reclaim leaked transport slots",
                        true
                    )
                    if (recycleEndpointOnPjsipThread(ctx, reason = "addAccount_PJ_ETOOMANY")) {
                        val addedTarget = addAccountOnPjsipThread(
                            account = account,
                            forceRecreate = true,
                            allowEndpointRecycle = false
                        )
                        otherConfigs.forEach { other ->
                            runCatching {
                                addAccountOnPjsipThread(
                                    account = other,
                                    forceRecreate = true,
                                    allowEndpointRecycle = false
                                )
                            }
                        }
                        return addedTarget
                    }
                }
                log(
                    "addAccount aborted: no usable ${account.transport} transport for ${account.id} (tooMany=$sawTooManyTransports)",
                    true
                )
                _registrationEvents.tryEmit(
                    RegistrationEvent(account.id, RegStatus.ERROR, 0, "SIP transport unavailable — retrying")
                )
                return false
            }

            val usingIpv6Transport = chosenTpId == transportManager.getTransportId(account.transport, ipv6 = true)
            val enableMediaIpv6 = SipRegistrationPolicy.shouldEnableMediaIpv6(usingIpv6Transport)
            var usedNat64Proxy = false
            val networkKind = SipKeepAliveScheduler.detectNetworkKind(cm)
            val natPolicy = SipRegistrationPolicy.resolveAccountNatRewritePolicy(
                isNat64OrClatNetwork = isNat64OrClatNetwork,
                transport = account.transport,
                networkKind = networkKind
            )
            val timingPolicy = SipRegistrationPolicy.resolveRegistrationTimingPolicy(
                transport = account.transport,
                networkKind = networkKind,
                isNat64OrClatNetwork = isNat64OrClatNetwork
            )
            val acfg = AccountConfig().apply {
                idUri = "sip:$cleanUsername@$uriDomain"

                val transportSuffix = when (account.transport) {
                    Transport.TCP -> ";transport=tcp"
                    Transport.TLS -> ";transport=tls"
                    else -> ""
                }

                regConfig.registrarUri = if (explicitPort != null && explicitPort > 0) {
                    "sip:$uriDomain:$explicitPort$transportSuffix"
                } else {
                    "sip:$uriDomain$transportSuffix"
                }

                regConfig.timeoutSec = timingPolicy.timeoutSec.toLong()
                regConfig.retryIntervalSec = 0
                regConfig.firstRetryIntervalSec = 0
                regConfig.randomRetryIntervalSec = 0
                regConfig.delayBeforeRefreshSec = timingPolicy.delayBeforeRefreshSec.toLong()
                regConfig.unregWaitMsec = 500

                val authUser = account.authUsername?.trim()?.ifBlank { cleanUsername } ?: cleanUsername
                val cred = AuthCredInfo("digest", "*", authUser, 0, account.password)
                sipConfig.authCreds.add(cred)
                sipConfig.transportId = chosenTpId

                if (cleanProxy.isNotBlank()) {
                    val hasTransportParam = cleanProxy.contains("transport=", ignoreCase = true)
                    val proxyTransportSuffix = if (hasTransportParam) "" else transportSuffix
                    val proxyUri = if (cleanProxy.contains(";lr", ignoreCase = true)) {
                        "sip:$cleanProxy$proxyTransportSuffix"
                    } else {
                        "sip:$cleanProxy$proxyTransportSuffix;lr"
                    }
                    sipConfig.proxies.add(proxyUri)
                } else if (usingIpv6Transport && nat64FallbackIp != null) {
                    val targetPort = when {
                        explicitPort != null && explicitPort > 0 -> explicitPort
                        cachedSrv != null -> cachedSrv.port
                        account.transport == Transport.TLS -> 5061
                        else -> 5060
                    }
                    val nat64ProxyUri = "sip:[$nat64FallbackIp]:$targetPort$transportSuffix;lr"
                    sipConfig.proxies.add(nat64ProxyUri)
                    usedNat64Proxy = true
                    log("Routing ${account.id} via NAT64 IPv6 proxy $nat64ProxyUri (prefix=$effectiveNat64Prefix, ipv4=$nat64FallbackIpv4)", false)
                } else if (cachedSrv != null) {
                    val srvHost = SipRegistrationPolicy.formatHostForUri(cachedSrv.target)
                    val srvProxyUri = "sip:$srvHost:${cachedSrv.port}$transportSuffix;lr"
                    sipConfig.proxies.add(srvProxyUri)
                    log("Routing ${account.id} via DNS SRV target $srvProxyUri", false)
                }

                mediaConfig.apply {
                    srtpUse = if (account.transport == Transport.TLS)
                        pjmedia_srtp_use.PJMEDIA_SRTP_OPTIONAL
                    else
                        pjmedia_srtp_use.PJMEDIA_SRTP_DISABLED
                    ipv6Use = if (enableMediaIpv6) {
                        pjsua_ipv6_use.PJSUA_IPV6_ENABLED
                    } else {
                        pjsua_ipv6_use.PJSUA_IPV6_DISABLED
                    }
                }

                natConfig.apply {
                    // ICE and TURN remain OFF by default so direct SIP providers don't
                    // stall on SDP offers with relay/ICE candidates. When the user
                    // explicitly configures a TURN server and username in Settings →
                    // Network, opt into ICE + TURN for symmetric/CGNAT media relay.
                    val gServer = resultOrNull(globalTurnServer)
                    val turnCredUser = globalTurnUsername?.trim()?.ifBlank { null }
                    if (gServer != null && turnCredUser != null) {
                        iceEnabled = true
                        iceAggressiveNomination = true
                        turnEnabled = true
                        turnServer = gServer
                        turnUserName = turnCredUser
                        turnPassword = globalTurnPassword ?: ""
                        turnConnType = when (globalTurnTransport) {
                            TurnTransport.TCP -> pj_turn_tp_type.PJ_TURN_TP_TCP
                            TurnTransport.TLS -> pj_turn_tp_type.PJ_TURN_TP_TLS
                            TurnTransport.UDP -> pj_turn_tp_type.PJ_TURN_TP_UDP
                        }
                        mediaStunUse = pjsua_stun_use.PJSUA_STUN_USE_DISABLED
                        log("Opt-in ICE + TURN enabled: server=$gServer transport=$globalTurnTransport", isError = false)
                    } else {
                        iceEnabled = false
                        turnEnabled = false
                        mediaStunUse = pjsua_stun_use.PJSUA_STUN_USE_DISABLED
                    }
                    // Rely on registrar Via received/rport + UDP keep-alives instead of STUN or
                    // contactRewriteUse (which triggers PJSIP 2.5.0 pjsua_acc.c:1628 SIGABRT in
                    // acc_check_nat_addr when Contact headers or mobile interfaces shift). On
                    // 464XLAT/NAT64 networks, viaRewriteUse is disabled to prevent IPv6 Via
                    // literals (e.g. [64:ff9b::c000:2]) from poisoning IPv4 CLAT sockets.
                    sipStunUse = pjsua_stun_use.PJSUA_STUN_USE_DISABLED
                    contactRewriteUse = natPolicy.contactRewriteUse
                    viaRewriteUse = natPolicy.viaRewriteUse
                    contactUseSrcPort = natPolicy.contactUseSrcPort
                    sipOutboundUse = natPolicy.sipOutboundUse
                    udpKaIntervalSec = natPolicy.udpKeepAliveIntervalSec.toLong()
                }

                mwiConfig.apply {
                    enabled = true
                    expirationSec = 3600
                }
            }

            var pjAcc = SipAccountDelegate(
                accountId = account.id,
                callMap = callMap,
                accountConfigs = accountConfigs,
                _callSession = _callSession,
                _registrationEvents = _registrationEvents,
                onIncomingCall = onIncomingCall,
                log = ::log,
                onBalanceDetected = ::reportSipDetectedBalance
            )
            try {
                // Add config BEFORE create so callbacks have access to it; remove on failure
                accountConfigs[account.id] = account
                
                configureCodecs(account)

                pjAcc.create(acfg)
                accountMap[account.id] = pjAcc
                accountUsingIpv6[account.id] = usingIpv6Transport
                if (effectiveNat64Prefix != null) {
                    accountNat64Prefix[account.id] = effectiveNat64Prefix
                } else {
                    accountNat64Prefix.remove(account.id)
                }
                log(
                    "Account added successfully: ${account.id} (${account.username}, " +
                        "net=$networkKind, tp=${account.transport}, regTimeout=${timingPolicy.timeoutSec}s, udpKa=${natPolicy.udpKeepAliveIntervalSec}s, " +
                        "ipv6=$preferIpv6, tpIpv6=$usingIpv6Transport, mediaIpv6=$enableMediaIpv6, " +
                        "nat64Clat=$isNat64OrClatNetwork, nat64Proxy=$usedNat64Proxy, " +
                        "forceNat64=$forceNat64Ipv6, " +
                        "viaRewrite=${natPolicy.viaRewriteUse}, contactRewrite=${natPolicy.contactRewriteUse})"
                )

                currentEcEnabled = account.ecEnabled
                currentNsEnabled = account.nsEnabled
                currentAgcEnabled = account.agcEnabled
                log("Audio settings cached: EC=$currentEcEnabled, NS=$currentNsEnabled, AGC=$currentAgcEnabled")
            } catch (e: Throwable) {
                accountConfigs.remove(account.id)
                accountMap.remove(account.id)
                deleteAccountNative(pjAcc)
                throw e
            }
        } catch (e: Throwable) {
            log("addAccount failed: ${e.message}", true)
            _registrationEvents.tryEmit(
                RegistrationEvent(account.id, RegStatus.ERROR, 0, e.message ?: "Account setup failed")
            )
            return false
        }
        return true
    }

    fun removeAccount(accountId: String) {
        runOnPjsipThread {
            registerCurrentThreadEx()
            removeAccountOnPjsipThread(accountId)
        }
    }

    private fun removeAccountOnPjsipThread(accountId: String) {
        try {
            val existing = accountMap.remove(accountId)
            accountConfigs.remove(accountId)
            accountRetryAttempts.remove(accountId)
            accountUsingIpv6.remove(accountId)
            accountNat64Prefix.remove(accountId)
            deleteAccountNative(existing)
            log("Account removed: $accountId")
        } catch (e: Throwable) {
            log("removeAccount failed: ${e.message}", true)
        }
    }

    fun reconnectAccount(accountId: String) {
        runOnPjsipThread {
            registerCurrentThreadEx()
            try {
                accountMap[accountId]?.setRegistration(true)
            } catch (e: Throwable) {
                if (!isPjsipBusyError(e)) {
                    log("reconnectAccount failed: ${e.message}", true)
                }
            }
        }
    }

    fun forceReconnectAll() {
        runOnPjsipThread {
            registerCurrentThreadEx()
            try {
                val configs = accountConfigs.values.toList()
                configs.forEach { config ->
                    log("Force reconnecting account: ${config.id}")
                    try {
                        deleteAccountNative(accountMap[config.id])
                    } catch (e: Throwable) {
                        log("Error deleting account during force reconnect: ${e.message}", true)
                    }
                    accountMap.remove(config.id)
                    accountConfigs.remove(config.id)
                }
                configs.forEach { config ->
                    addAccountOnPjsipThread(config)
                }
            } catch (e: Throwable) {
                log("forceReconnectAll failed: ${e.message}", true)
            }
        }
    }

    fun reconnectOnNetworkChange(
        network: Network?,
        context: Context,
        skipAccountIds: Set<String> = emptySet()
    ): Boolean {
        ensurePjsipThread()
        return when (
            val dispatch = runOnPjsipThreadDispatch(
                label = "reconnectNetwork",
                timeoutMs = 25_000L,
                ensureThread = true
            ) {
                registerCurrentThreadEx()
                reconnectOnNetworkChangeOnThread(network, context, skipAccountIds)
                true
            }
        ) {
            is PjsipDispatchResult.Completed -> dispatch.value
            is PjsipDispatchResult.TimedOut -> {
                log(
                    "reconnectOnNetworkChange timed out (wasRunning=${dispatch.wasRunning}, activeTask=${dispatch.activeTask}, activeForMs=${dispatch.activeForMs})",
                    true
                )
                false
            }
            is PjsipDispatchResult.Unavailable -> {
                log("reconnectOnNetworkChange unavailable: ${dispatch.reason}", true)
                false
            }
            is PjsipDispatchResult.Failed -> false
        }
    }

    private fun recycleEndpointOnPjsipThread(context: Context, reason: String): Boolean {
        if (isRecyclingEndpoint || hasActiveCalls()) return false
        val now = System.currentTimeMillis()
        if (lastEndpointRecycleMs > 0L && (now - lastEndpointRecycleMs) < 10_000L && endpoint != null) {
            log("recycleEndpoint ($reason): skipped (cooldown active)", false)
            return false
        }
        isRecyclingEndpoint = true
        lastEndpointRecycleMs = now
        val prevManaging = isManagingTransports
        isManagingTransports = true
        try {
            log("Recycling PJSIP endpoint ($reason) to free transport pool", false)
            var epToDestroy: Endpoint? = null
            var writerToDelete: LogWriter? = null
            synchronized(pjsipLock) {
                accountMap.values.forEach { deleteAccountNative(it) }
                accountMap.clear()
                accountUsingIpv6.clear()
                accountNat64Prefix.clear()
                lastCodecConfigSignature = null
                stopAnnouncementPlayerLocked()
                transportManager.resetIds()
                epToDestroy = endpoint
                endpoint = null
                writerToDelete = logWriter
                logWriter = null
            }
            epToDestroy?.let { ep ->
                runCatching { ep.libDestroy() }
                runCatching { ep.delete() }
            }
            writerToDelete?.let { w -> runCatching { w.delete() } }

            doInitLocked(context, ++initCallCount)
            val ok = endpoint != null
            log("PJSIP endpoint recycle complete ($reason, ok=$ok)", !ok)
            return ok
        } catch (e: Throwable) {
            log("recycleEndpoint ($reason) failed: ${e.message}", true)
            return endpoint != null
        } finally {
            isRecyclingEndpoint = false
            transportManageGraceUntilMs = System.currentTimeMillis() + 2_000L
            isManagingTransports = prevManaging
        }
    }

    private fun reconnectOnNetworkChangeOnThread(
        network: Network?,
        context: Context,
        skipAccountIds: Set<String> = emptySet()
    ) {
        if (endpoint == null) {
            doInitLocked(context, ++initCallCount)
        }
        val ep = endpoint ?: return

        log("reconnectOnNetworkChange: network=$network skip=${skipAccountIds.size}")

        val savedConfigs = accountConfigs.values
            .filter { it.isEnabled && it.id !in skipAccountIds }
            .toList()
        val neededSlots = savedConfigs.map { it.transport }.distinct().size.coerceAtLeast(1)
        isManagingTransports = true
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val currentDefault = try { cm?.activeNetwork } catch (_: Throwable) { null }
        val boundToNetwork = if (cm != null && network != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && currentDefault != network) {
            try {
                cm.bindProcessToNetwork(network)
                log("Bound process to network: $network")
                true
            } catch (e: Throwable) {
                log("bindProcessToNetwork failed: ${e.message}", true)
                false
            }
        } else {
            false
        }

        try {
            val nativeCount = transportManager.getNativeTransportCount(ep)
            val shouldRecycle = !hasActiveCalls() &&
                SipTransportManager.shouldRecycleEndpointForTransportPool(
                    nativeTransportCount = nativeCount,
                    neededSlots = neededSlots
                )
            var recycled = false
            if (shouldRecycle) {
                log(
                    "Native transport count=$nativeCount (needed=$neededSlots) nears PJSIP 2.5 limit — recycling endpoint",
                    false
                )
                recycled = recycleEndpointOnPjsipThread(context, reason = "transportPoolLimit:$nativeCount")
            }

            if (!recycled) {
                accountMap.keys.toList().forEach { accId ->
                    removeAccountOnPjsipThread(accId)
                }
                accountMap.clear()
                transportManager.closeTransports(ep, ::log)
            }

            // Do not blindly recreate unused historic transports: addAccountOnPjsipThread
            // creates only the transports required by active enabled accounts (and recycles
            // the endpoint once if PJ_ETOOMANY 70010 is hit).
            savedConfigs.forEach { config ->
                try {
                    addAccountOnPjsipThread(
                        account = config,
                        forceRecreate = true,
                        allowEndpointRecycle = !recycled
                    )
                } catch (e: Throwable) {
                    log("Failed to re-add account ${config.id} after network change: ${e.message}", true)
                }
            }
        } finally {
            transportManageGraceUntilMs = System.currentTimeMillis() + 2_000L
            isManagingTransports = false
            if (boundToNetwork) {
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        cm?.bindProcessToNetwork(null)
                    }
                } catch (_: Throwable) {}
                log("Released process network binding")
            }
        }
    }

    fun handleIpChange(reconnectCallAudio: Boolean = true) {
        runOnPjsipThread {
            registerCurrentThreadEx()
            if (endpoint == null) return@runOnPjsipThread
            try {
                log("handleIpChange: re-registering accounts (reconnectCallAudio=$reconnectCallAudio)")
                accountMap.values.forEach { acc ->
                    try {
                        acc.setRegistration(true)
                    } catch (e: Throwable) {
                        if (!isPjsipBusyError(e)) {
                            log("handleIpChange: re-register failed: ${e.message}", true)
                        }
                    }
                }

                // Re-bridge existing media ports only when an actual IP/interface switch happened
                // without restarting the OS capture device (restarting AudioRecord while
                // backgrounded or screen-locked risks Android mic-capture blocks).
                if (reconnectCallAudio) {
                    callMap.keys.toList().forEach { callId ->
                        try {
                            reconnectAudioPathForCall(callId)
                            log("handleIpChange: re-bridged audio for active callId=$callId", false)
                        } catch (e: Throwable) {
                            log("handleIpChange: failed to re-bridge audio for callId=$callId: ${e.message}", true)
                        }
                    }
                }
            } catch (e: Throwable) {
                log("handleIpChange failed: ${e.message}", true)
            }
        }
    }

    fun startRecording(filePath: String) {
        runOnPjsipThread {
            registerCurrentThreadEx()
            synchronized(pjsipLock) {
                startRecordingLocked(filePath)
            }
        }
    }

    /** Must be called with [pjsipLock] held on the PJSIP thread. */
    private fun startRecordingLocked(filePath: String) {
        pendingRecordingFilePath = null
        if (recorder != null) {
            log("startRecording: already recording, stopping first.")
            stopRecordingLocked()
        }

        var createdRecorder: AudioMediaRecorder? = null
        try {
            val rec = AudioMediaRecorder()
            createdRecorder = rec
            rec.createRecorder(filePath)
            recorder = rec
            log("startRecording: recorder created for $filePath")

            // If a call is already active and confirmed, connect its media now.
            // (New/reconnected media will also connect via rebuildConferenceAudioBridgeLocked).
            connectRecordingMedia()
            sipLegs.keys.toList().forEach { cid ->
                sipLegs[cid]?.let { sipLegs[cid] = it.copy(isRecordingPending = false, isRecording = true) }
            }
            syncSipState()
            val recEpoch = recordingEpoch.incrementAndGet()
            if (recordingAnnouncementEnabled) {
                scheduleRecordingAnnouncement(recEpoch)
            }
        } catch (e: Throwable) {
            log("startRecording failed: ${e.message}", true)
            if (recorder !== createdRecorder) {
                runCatching { createdRecorder?.delete() }
            }
            stopRecordingLocked()
            sipLegs.keys.toList().forEach { cid ->
                sipLegs[cid]?.let { sipLegs[cid] = it.copy(isRecordingPending = false, isRecording = false) }
            }
            _callSession.value = _callSession.value?.copy(isRecording = false, isRecordingPending = false)
            syncSipState()
        }
    }

    /**
     * Marks recording as pending while dialing/ringing and begins writing audio
     * as soon as the call reaches CONFIRMED (or immediately if already CONFIRMED).
     */
    fun startRecordingWhenActive(filePath: String) {
        runOnPjsipThread {
            registerCurrentThreadEx()
            synchronized(pjsipLock) {
                val hasConfirmedLeg = sipLegs.values.any {
                    it.state == CallState.CONFIRMED && !it.isOnHold
                }
                if (hasConfirmedLeg) {
                    startRecordingLocked(filePath)
                } else {
                    pendingRecordingFilePath = filePath
                    sipLegs.keys.toList().forEach { cid ->
                        sipLegs[cid]?.let { sipLegs[cid] = it.copy(isRecordingPending = true) }
                    }
                    syncSipState()
                }
            }
        }
    }

    /** Starts a queued pre-connect recording once a SIP call becomes CONFIRMED. */
    internal fun activatePendingRecordingIfAny() {
        if (pendingRecordingFilePath == null) return
        runOnPjsipThread {
            registerCurrentThreadEx()
            synchronized(pjsipLock) {
                val pendingPath = pendingRecordingFilePath ?: return@runOnPjsipThread
                if (recorder == null && sipLegs.values.any { it.state == CallState.CONFIRMED }) {
                    startRecordingLocked(pendingPath)
                }
            }
        }
    }

    /**
     * Bridges the active unheld call(s)' media into the recorder. Must be called with
     * pjsipLock held.
     */
    private fun connectRecordingMedia() {
        val rec = recorder ?: return
        val adm = try { endpoint?.audDevManager() } catch (_: Throwable) { null }
        val captureDev = safeCaptureDevMedia(adm)
        if (captureDev != null) {
            try {
                captureDev.startTransmit(rec)
            } catch (e: Throwable) {
                log("startRecording: failed to connect capture dev to recorder: ${e.message}", true)
            }
        } else {
            log("startRecording: captureDevMedia null when starting recorder; will bridge on media ready", false)
        }
        callMap.forEach { (cid, call) ->
            if (call.hasScheduledNativeDelete()) return@forEach
            val leg = sipLegs[cid]
            if (leg != null && leg.isOnHold) return@forEach
            try {
                val ci = call.info
                for (i in 0 until ci.media.size.toInt()) {
                    val mi = ci.media.get(i)
                    if (mi.type == pjmedia_type.PJMEDIA_TYPE_AUDIO &&
                        mi.status == pjsua_call_media_status.PJSUA_CALL_MEDIA_ACTIVE) {
                        val aud = AudioMedia.typecastFromMedia(call.getMedia(mi.index.toLong()))
                        if (aud != null) {
                            aud.startTransmit(rec)
                            log("startRecording: connected active call ${ci.id} media to recorder")
                        }
                    }
                }
            } catch (e: Throwable) {
                log("startRecording: failed to connect call media: ${e.message}", true)
            }
        }
    }

    fun stopRecording() {
        runOnPjsipThread {
            registerCurrentThreadEx()
            synchronized(pjsipLock) {
                stopRecordingLocked()
                sipLegs.keys.toList().forEach { cid ->
                    sipLegs[cid]?.let { sipLegs[cid] = it.copy(isRecordingPending = false, isRecording = false) }
                }
                _callSession.value = _callSession.value?.copy(isRecording = false, isRecordingPending = false)
                syncSipState()
            }
        }
    }

    /** Non-blocking recorder teardown safe to invoke from native worker callbacks. */
    fun stopRecordingAsync() {
        recordingEpoch.incrementAndGet()
        pendingRecordingFilePath = null
        runOnPjsipThread {
            registerCurrentThreadEx()
            synchronized(pjsipLock) {
                stopRecordingLocked()
            }
        }
    }

    /**
     * Deletes the native recorder under pjsipLock. Must be called with
     * pjsipLock held (the SipCallDelegate disconnect path also deletes the
     * recorder under pjsipLock on the PJSIP worker thread — serializing both
     * prevents a concurrent native double-delete / use-after-delete).
     */
    internal fun stopRecordingLocked() {
        recordingEpoch.incrementAndGet()
        pendingRecordingFilePath = null
        stopAnnouncementPlayerLocked()
        recorder?.let {
            try {
                it.delete()
                log("stopRecording: recorder stopped and deleted")
            } catch (e: Throwable) {
                log("stopRecording failed: ${e.message}", true)
            } finally {
                recorder = null
            }
        }
    }

    private fun scheduleRecordingAnnouncement(expectedEpoch: Long) {
        val now = System.currentTimeMillis()
        val recentlyConfirmed = sipLegConnectedAtMs.values.any { now - it < 1200L }
        val delayMs = if (recentlyConfirmed) 350L else 80L
        postOnPjsipThreadDelayed(delayMs) {
            if (recordingEpoch.get() != expectedEpoch || recorder == null || !recordingAnnouncementEnabled) {
                return@postOnPjsipThreadDelayed
            }
            registerCurrentThreadEx()
            synchronized(pjsipLock) {
                if (endpoint != null && !isStoppingThread &&
                    recordingEpoch.get() == expectedEpoch && recorder != null && recordingAnnouncementEnabled
                ) {
                    playRecordingAnnouncementLocked()
                }
            }
        }
    }

    private fun playRecordingAnnouncementLocked() {
        val ctx = appContext ?: return
        endpoint ?: return
        if (!recordingAnnouncementEnabled || recorder == null) return
        val file = RecordingAnnouncementManager.getReadyAnnouncementFile(ctx) ?: return

        stopAnnouncementPlayerLocked()
        val token = announcementToken.incrementAndGet()
        var createdPlayer: org.pjsip.pjsua2.AudioMediaPlayer? = null
        try {
            val eofHandled = java.util.concurrent.atomic.AtomicBoolean(false)
            val player = object : org.pjsip.pjsua2.AudioMediaPlayer() {
                override fun onEof(): Boolean {
                    if (!eofHandled.compareAndSet(false, true)) return false
                    try {
                        runOnPjsipThread {
                            if (endpoint == null || isStoppingThread) return@runOnPjsipThread
                            registerCurrentThreadEx()
                            synchronized(pjsipLock) {
                                if (endpoint != null && announcementToken.get() == token) {
                                    stopAnnouncementPlayerLocked()
                                }
                            }
                        }
                    } catch (_: Throwable) {}
                    return false
                }
            }
            createdPlayer = player
            player.createPlayer(
                file.absolutePath,
                org.pjsip.pjsua2.pjmedia_file_player_option.PJMEDIA_FILE_NO_LOOP.swigValue().toLong()
            )
            announcementPlayer = player
            try {
                player.adjustRxLevel(1.0f)
                player.adjustTxLevel(1.0f)
            } catch (_: Throwable) {}
            connectAnnouncementPlayerLocked(player)
            log("announcementPlayer: playing ${file.name} to all call participants", false)

            val safetyDelayMs = (WavNormalizer.estimateDurationMs(file) + 1200L).coerceIn(2500L, 10000L)
            postOnPjsipThreadDelayed(safetyDelayMs) {
                if (announcementToken.get() == token && announcementPlayer != null) {
                    registerCurrentThreadEx()
                    synchronized(pjsipLock) {
                        if (endpoint != null && announcementToken.get() == token) {
                            stopAnnouncementPlayerLocked()
                        }
                    }
                }
            }
        } catch (e: Throwable) {
            log("playRecordingAnnouncementLocked failed (endpoint=${endpoint != null}): ${e.message}", true)
            if (announcementPlayer !== createdPlayer) {
                runCatching { createdPlayer?.delete() }
            }
            stopAnnouncementPlayerLocked()
        }
    }

    private fun connectAnnouncementPlayerLocked(player: org.pjsip.pjsua2.AudioMediaPlayer) {
        val adm = try { endpoint?.audDevManager() } catch (_: Throwable) { null }
        val captureMedia = safeCaptureDevMedia(adm)
        val playbackMedia = safePlaybackDevMedia(adm)

        val conf = _sipConferenceState.value
        val confForeground = conf.isInConference && conf.primaryLeg?.inConference == true && !conf.isConferenceOnHold
        val foregroundPrimaryId = conf.primaryLeg?.callId
        val audibleIds = when {
            confForeground -> conf.conferenceParticipants.filter { !it.isOnHold }.map { it.callId }.toSet()
            foregroundPrimaryId != null -> {
                val leg = sipLegs[foregroundPrimaryId]
                if (leg != null && !leg.isOnHold) setOf(foregroundPrimaryId) else emptySet()
            }
            else -> emptySet()
        }
        if (audibleIds.isEmpty()) return

        playbackMedia?.let {
            try { player.startTransmit(it) } catch (_: Throwable) {}
        }
        recorder?.let { rec ->
            try { player.startTransmit(rec) } catch (_: Throwable) {}
        }
        callMap.forEach { (cid, call) ->
            if (call.hasScheduledNativeDelete()) return@forEach
            val auds = activeAudioMediasLocked(call)
            if (cid in audibleIds) {
                val leg = sipLegs[cid]
                val muted = if (confForeground && cid in conferenceCallIds) sipConferenceMuted else leg?.isMuted == true
                auds.forEach { aud ->
                    if (muted) {
                        captureMedia?.let { try { it.stopTransmit(aud) } catch (_: Throwable) {} }
                        try { aud.adjustTxLevel(1.0f) } catch (_: Throwable) {}
                    }
                    try { player.startTransmit(aud) } catch (_: Throwable) {}
                }
            } else {
                auds.forEach { aud ->
                    try { player.stopTransmit(aud) } catch (_: Throwable) {}
                }
            }
        }
    }

    private fun stopAnnouncementPlayerLocked() {
        announcementToken.incrementAndGet()
        val player = announcementPlayer ?: return
        announcementPlayer = null
        try {
            val adm = try { endpoint?.audDevManager() } catch (_: Throwable) { null }
            safePlaybackDevMedia(adm)?.let { try { player.stopTransmit(it) } catch (_: Throwable) {} }
            recorder?.let { rec -> try { player.stopTransmit(rec) } catch (_: Throwable) {} }
            callMap.values.forEach { call ->
                if (call.hasScheduledNativeDelete()) return@forEach
                activeAudioMediasLocked(call).forEach { aud ->
                    try { player.stopTransmit(aud) } catch (_: Throwable) {}
                }
            }
            player.delete()
            log("announcementPlayer: stopped and deleted", false)
        } catch (e: Throwable) {
            log("stopAnnouncementPlayerLocked failed: ${e.message}", true)
        }
        if (callMap.isNotEmpty() && endpoint != null) {
            try {
                rebuildConferenceAudioBridgeLocked()
            } catch (_: Throwable) {}
        }
    }

    fun updateCallSessionName(name: String, targetCallId: Int = -1) {
        val id = if (targetCallId >= 0) targetCallId else _callSession.value?.callId ?: -1
        val updatedInLegs = synchronized(stateSyncLock) {
            if (id >= 0 && sipLegs.containsKey(id)) {
                updateSipLeg(id) { it.copy(remoteDisplayName = name) }
                true
            } else {
                false
            }
        }
        if (!updatedInLegs) {
            _callSession.value = _callSession.value?.copy(remoteDisplayName = name)
        }
    }

    internal fun syncSipState(preserveDisconnectedHold: Boolean = true) {
        synchronized(stateSyncLock) {
            val legInfos = sipLegs.values.map { leg ->
                val resolvedLabel = leg.lineLabel.ifBlank {
                    accountConfigs[leg.accountId]?.displayName.orEmpty()
                }
                CallLegInfo(
                    callId = leg.callId,
                    accountId = leg.accountId,
                    lineLabel = resolvedLabel,
                    remoteUri = leg.remoteUri,
                    remoteDisplayName = leg.remoteDisplayName,
                    direction = leg.direction,
                    state = leg.state,
                    isOnHold = leg.isOnHold,
                    isMuted = leg.isMuted,
                    inConference = leg.callId in conferenceCallIds,
                    canSplit = leg.callId in conferenceCallIds,
                    canDrop = true,
                    transport = CallTransport.SIP,
                    isHdAudio = leg.isHdAudio,
                    negotiatedCodec = leg.negotiatedCodec,
                    connectedAtMs = sipLegConnectedAtMs[leg.callId] ?: 0L,
                    startedAtMs = leg.startedAtMs
                )
            }.sortedBy { it.startedAtMs }

            val confState = CallConferencePolicy.buildSipConferenceState(
                legs = legInfos,
                focusCallId = focusedSipCallId,
                conferenceCallIds = conferenceCallIds.toSet()
            )
            _sipConferenceState.value = confState

            val currentSpeaker = _callSession.value?.isSpeaker ?: false
            val currentRecPending = sipLegs.values.any { it.isRecordingPending } ||
                (_callSession.value?.isRecordingPending == true)

            if (confState.legs.isEmpty()) {
                val keepGrace = preserveDisconnectedHold &&
                    System.currentTimeMillis() < disconnectGraceUntilMs &&
                    _callSession.value?.state == CallState.DISCONNECTED
                if (!keepGrace) {
                    _callSession.value = null
                }
                return
            }

            if (confState.isInConference && confState.primaryLeg?.inConference == true) {
                val participants = confState.conferenceParticipants
                val lead = sipLegs[confState.primaryLeg.callId] ?: CallSession(callId = confState.primaryLeg.callId)
                val distinctAccounts = participants.mapNotNull { it.lineLabel.takeIf(String::isNotBlank) }.distinct()
                val confLineLabel = when {
                    distinctAccounts.size > 1 -> "Cross-Account SIP"
                    distinctAccounts.size == 1 -> distinctAccounts.first()
                    else -> lead.lineLabel
                }
                _callSession.value = lead.copy(
                    remoteDisplayName = CallConferencePolicy.formatConferenceTitle(participants),
                    remoteUri = CallConferencePolicy.formatParticipantNamesSummary(participants),
                    state = CallState.CONFIRMED,
                    isOnHold = confState.isConferenceOnHold,
                    isMuted = sipConferenceMuted,
                    isSpeaker = currentSpeaker,
                    isRecording = recorder != null,
                    isRecordingPending = currentRecPending && recorder == null,
                    isHdAudio = participants.any { it.isHdAudio },
                    negotiatedCodec = participants.mapNotNull { it.negotiatedCodec }.firstOrNull(),
                    lineLabel = confLineLabel,
                    isConference = true,
                    participantCount = participants.size
                )
            } else {
                val primary = confState.primaryLeg ?: confState.callWaitingLeg
                val targetLeg = primary?.let { sipLegs[it.callId] }
                if (targetLeg != null) {
                    val label = targetLeg.lineLabel.ifBlank {
                        accountConfigs[targetLeg.accountId]?.displayName.orEmpty()
                    }
                    _callSession.value = targetLeg.copy(
                        lineLabel = label,
                        isSpeaker = currentSpeaker,
                        isRecording = recorder != null,
                        isRecordingPending = (targetLeg.isRecordingPending || currentRecPending) && recorder == null,
                        isConference = false,
                        participantCount = 1
                    )
                }
            }
        }
    }

    internal fun promotePendingOutgoingCallIfNeeded(callId: Int, call: SipCallDelegate): Boolean {
        if (callId < 0) return false
        synchronized(stateSyncLock) {
            if (pendingOutgoingCall !== call) return false
            val existing = sipLegs[callId]
            if (existing == null) {
                val pending = sipLegs.remove(-1)
                if (pending != null) {
                    sipLegs[callId] = pending.copy(callId = callId)
                }
            } else {
                sipLegs.remove(-1)
            }
            if (focusedSipCallId == -1) {
                focusedSipCallId = callId
            }
            if (!call.hasScheduledNativeDelete()) {
                callMap[callId] = call
            }
            pendingOutgoingCall = null
            syncSipState()
            return true
        }
    }

    internal fun registerIncomingLeg(session: CallSession): Boolean {
        synchronized(stateSyncLock) {
            val mapped = callMap[session.callId]
            if (mapped != null && mapped.hasScheduledNativeDelete()) return false
            sipLegs[session.callId] = session
            if (sipLegs.size == 1) {
                focusedSipCallId = session.callId
                sipConferenceMuted = false
            }
            syncSipState()
            return true
        }
    }

    internal fun updateSipLeg(callId: Int, transform: (CallSession) -> CallSession) {
        synchronized(stateSyncLock) {
            val current = sipLegs[callId] ?: return
            val updated = transform(current)
            if (updated.state == CallState.CONFIRMED && !sipLegConnectedAtMs.containsKey(callId)) {
                sipLegConnectedAtMs[callId] = System.currentTimeMillis()
            }
            sipLegs[callId] = updated
            syncSipState()
        }
    }

    internal fun updateAllAudibleLegsMute(muted: Boolean) {
        synchronized(stateSyncLock) {
            sipConferenceMuted = muted
            val confState = _sipConferenceState.value
            val inConfForeground = confState.isInConference && confState.primaryLeg?.inConference == true
            if (inConfForeground) {
                conferenceCallIds.toList().forEach { cid ->
                    sipLegs[cid]?.let { leg ->
                        sipLegs[cid] = leg.copy(isMuted = muted)
                    }
                }
            } else {
                val targetId = confState.primaryLeg?.callId ?: _callSession.value?.callId ?: -1
                if (targetId >= 0) {
                    sipLegs[targetId]?.let { leg ->
                        sipLegs[targetId] = leg.copy(isMuted = muted)
                    }
                }
            }
            syncSipState()
        }
    }

    internal fun updateAllAudibleLegsSpeaker(enabled: Boolean) {
        synchronized(stateSyncLock) {
            sipLegs.keys.toList().forEach { cid ->
                sipLegs[cid]?.let { leg -> sipLegs[cid] = leg.copy(isSpeaker = enabled) }
            }
            _callSession.value = _callSession.value?.copy(isSpeaker = enabled)
            syncSipState()
        }
    }

    internal fun updateAllAudibleLegsRxVolume(factor: Float) {
        synchronized(stateSyncLock) {
            sipLegs.keys.toList().forEach { cid ->
                sipLegs[cid]?.let { leg -> sipLegs[cid] = leg.copy(rxVolume = factor) }
            }
            syncSipState()
        }
    }

    internal fun hasAnyLiveSipCall(): Boolean =
        synchronized(stateSyncLock) {
            sipLegs.values.any { it.state != CallState.DISCONNECTED && it.state != CallState.IDLE }
        }

    internal fun handleLegDisconnected(
        callId: Int,
        statusCode: Int,
        statusReason: String?,
        shouldRecordSessionNullGrace: Boolean
    ): Boolean {
        var endedLegForCallback: CallSession? = null
        var connectedAtForCallback = 0L
        synchronized(stateSyncLock) {
            val endedLeg = sipLegs.remove(callId)
            val connectedAt = sipLegConnectedAtMs.remove(callId) ?: 0L
            conferenceCallIds.remove(callId)
            if (conferenceCallIds.size < 2) {
                conferenceCallIds.clear()
            }
            if (focusedSipCallId == callId) {
                val nextLeg = sipLegs.values.firstOrNull {
                    !CallConferencePolicy.isIncomingRingingLeg(
                        CallLegInfo(
                            callId = it.callId,
                            direction = it.direction,
                            state = it.state,
                            isOnHold = it.isOnHold
                        )
                    ) && !it.isOnHold
                } ?: sipLegs.values.firstOrNull()
                focusedSipCallId = nextLeg?.callId
            }

            val otherLegsRemain = sipLegs.values.any {
                it.state != CallState.DISCONNECTED && it.state != CallState.IDLE
            }

            if (endedLeg != null && otherLegsRemain) {
                endedLegForCallback = endedLeg
                connectedAtForCallback = connectedAt
            } else {
                // Final call ended
                conferenceCallIds.clear()
                sipConferenceMuted = false
                focusedSipCallId = null
                if (shouldRecordSessionNullGrace) {
                    val isBusy = statusCode == 486 || statusCode == 487
                    val delayMs = if (isBusy) 2000L else 500L
                    beginDisconnectHold(delayMs)
                }
                if (endedLeg != null) {
                    _callSession.value = endedLeg.copy(
                        state = CallState.DISCONNECTED,
                        disconnectCode = if (statusCode > 0) statusCode else null,
                        disconnectReason = statusReason?.takeIf { it.isNotBlank() },
                        isConference = false,
                        participantCount = 1
                    )
                }
                _sipConferenceState.value = ConferenceUiState()
                schedulePendingNat64UpgradesIfAny()
                return true // Final call — proceed with disconnect grace + audio teardown
            }
        }

        val callbackLeg = endedLegForCallback ?: return false
        try {
            onSipLegEnded?.invoke(
                callbackLeg.copy(
                    state = CallState.DISCONNECTED,
                    disconnectCode = if (statusCode > 0) statusCode else null,
                    disconnectReason = statusReason?.takeIf { it.isNotBlank() }
                ),
                if (statusCode > 0) statusCode else null,
                statusReason,
                connectedAtForCallback
            )
        } catch (e: Throwable) {
            log("onSipLegEnded failed: ${e.message}", true)
        }
        runOnPjsipThread {
            registerCurrentThreadEx()
            synchronized(pjsipLock) {
                rebuildConferenceAudioBridgeLocked()
            }
        }
        syncSipState()
        return false // NOT final call — keep audio & CallActivity alive
    }

    fun hasActiveCall(callId: Int): Boolean =
        callId >= 0 && callMap.containsKey(callId) && callMap[callId]?.hasScheduledNativeDelete() != true

    fun nullSessionIfStale() {
        val session = _callSession.value ?: return

        // During the disconnect grace window the session is intentionally kept alive
        // so the busy tone/announcement plays before the screen closes. Do not force
        // cleanup until the hold expires or is consumed.
        if (System.currentTimeMillis() < disconnectGraceUntilMs) return

        val staleIds = sipLegs.keys.filter { cid -> cid >= 0 && !callMap.containsKey(cid) }
        staleIds.forEach { cid ->
            log("nullSessionIfStale: removing orphaned sipLeg callId=$cid")
            handleLegDisconnected(cid, 0, null, shouldRecordSessionNullGrace = false)
            SipConnectionService.disconnectCall(cid)
        }

        val currentAfterPrune = _callSession.value ?: return
        if (currentAfterPrune.state == CallState.DISCONNECTED) {
            val otherLiveLegs = sipLegs.values.any {
                it.callId != currentAfterPrune.callId &&
                    it.state != CallState.DISCONNECTED &&
                    it.state != CallState.IDLE
            }
            if (!otherLiveLegs) {
                log("nullSessionIfStale: clearing expired DISCONNECTED session callId=${currentAfterPrune.callId}")
                if (currentAfterPrune.callId >= 0) {
                    sipLegs.remove(currentAfterPrune.callId)
                    callMap.remove(currentAfterPrune.callId)
                    SipConnectionService.disconnectCall(currentAfterPrune.callId)
                }
                _callSession.value = null
                _sipConferenceState.value = ConferenceUiState()
                return
            }
        }

        if (currentAfterPrune.callId == -1) return

        val inMap = callMap.containsKey(currentAfterPrune.callId)
        if (!inMap) {
            log("nullSessionIfStale: force-nulling session for callId=${currentAfterPrune.callId}")
            sipLegs.remove(currentAfterPrune.callId)
            _callSession.value = null
            _sipConferenceState.value = ConferenceUiState()
            SipConnectionService.disconnectCall(currentAfterPrune.callId)
            return
        }
    }

    fun makeCall(
        accountId: String,
        destination: String,
        remoteDisplayName: String = "",
        allowMultiple: Boolean = false
    ): Boolean {
        return runOnPjsipThreadAndWait(timeoutMs = 15_000L, label = "makeCall:$accountId", ensureThread = true) {
            registerCurrentThreadEx()
            makeCallOnThread(accountId, destination, remoteDisplayName, allowMultiple)
        } ?: false
    }

    private fun makeCallOnThread(
        accountId: String,
        destination: String,
        remoteDisplayName: String = "",
        allowMultiple: Boolean = false
    ): Boolean {
        return try {
            val ep = endpoint
            if (ep == null || isStoppingThread) {
                log("makeCall blocked: PJSIP endpoint unavailable (endpoint=${ep != null}, stopping=$isStoppingThread)", true)
                return false
            }
            val existingSession = _callSession.value
            if (!allowMultiple && existingSession != null && existingSession.state != CallState.DISCONNECTED) {
                log("makeCall blocked: active session already exists (callId=${existingSession.callId}, state=${existingSession.state})", true)
                return false
            }
            if (sipLegs.size >= CallConferencePolicy.MAX_SIP_CALLS) {
                log("makeCall blocked: max SIP calls (${CallConferencePolicy.MAX_SIP_CALLS}) reached", true)
                return false
            }

            if (allowMultiple && sipLegs.isNotEmpty()) {
                synchronized(pjsipLock) {
                    holdUnheldCallsExceptLocked(excludeCallId = -1)
                }
            }

            SipAudioController.clearPendingDtmf()
            val pjAcc = accountMap[accountId] ?: run {
                log("makeCall failed: accountId $accountId not found in accountMap.", true)
                return false
            }
            synchronized(pjsipLock) {
                accountConfigs[accountId]?.let { configureCodecs(it) }
            }
            val destUri = formatSipUri(destination, accountId)
            if (!SipDialPolicy.hasDialableUserPart(destUri)) {
                log("makeCall aborted: invalid empty destination '$destination' -> '$destUri'", true)
                return false
            }
            val uriValid = try {
                ep.utilVerifySipUri(destUri) == 0
            } catch (e: Throwable) {
                log("makeCall aborted: utilVerifySipUri rejected '$destUri': ${e.message}", true)
                false
            }
            if (!uriValid) {
                log("makeCall aborted: PJSIP rejected invalid SIP URI '$destUri'", true)
                return false
            }
            val resolvedAudioManager = if (::audioManager.isInitialized) {
                audioManager
            } else {
                (appContext?.getSystemService(android.content.Context.AUDIO_SERVICE) as? AudioManager)?.also {
                    audioManager = it
                } ?: return false
            }
            log("makeCall: destination=$destination -> destUri=$destUri (allowMultiple=$allowMultiple)")
            val call = SipCallDelegate(
                acct = pjAcc,
                accountId = accountId,
                callMap = callMap,
                _callSession = _callSession,
                audioManager = resolvedAudioManager,
                endpoint = { endpoint },
                log = ::logEx,
                onBalanceDetected = ::reportSipDetectedBalance
            )

            pendingDisconnectInfo = null

            val accountLabel = accountConfigs[accountId]?.displayName.orEmpty()
            val outgoingSession = CallSession(
                callId = -1,
                accountId = accountId,
                remoteUri = destUri,
                remoteDisplayName = remoteDisplayName,
                direction = CallDirection.OUTGOING,
                state = CallState.CALLING,
                lineLabel = accountLabel
            )
            try {
                onOutgoingCallStarted?.invoke(outgoingSession)
            } catch (e: Throwable) {
                log("makeCall: onOutgoingCallStarted callback threw: ${e.message}", true)
            }
            synchronized(stateSyncLock) {
                sipLegs[-1] = outgoingSession
                focusedSipCallId = -1
                pendingOutgoingCall = call
            }
            syncSipState()

            val prm = CallOpParam(true).apply {
                opt.audioCount = 1
                opt.videoCount = 0
            }

            try {
                call.makeCall(destUri, prm)

                if (call.hasScheduledNativeDelete()) {
                    log("makeCall: call already disconnected & scheduled for native delete during makeCall()")
                    synchronized(stateSyncLock) {
                        sipLegs.remove(-1)
                        callMap.entries.removeAll { it.value === call }
                        if (pendingOutgoingCall === call) {
                            pendingOutgoingCall = null
                        }
                    }
                    syncSipState(preserveDisconnectedHold = true)
                    return false
                }

                val realId: Int
                try {
                    realId = call.getId()
                } catch (e: Throwable) {
                    log("makeCall: getId() failed after makeCall returned: ${e.message}", true)
                    cleanupFailedOutgoingCall(call, preserveDisconnectedHold = false)
                    return false
                }

                if (realId < 0 || call.hasScheduledNativeDelete()) {
                    log("makeCall: invalid or already-disconnected callId=$realId after makeCall")
                    cleanupFailedOutgoingCall(call, preserveDisconnectedHold = call.hasScheduledNativeDelete())
                    return false
                }

                var shouldReturnSuccess = false
                synchronized(stateSyncLock) {
                    if (pendingOutgoingCall === call) {
                        pendingOutgoingCall = null
                    }
                    val promotedLeg = sipLegs.remove(-1) ?: sipLegs[realId]
                    if (promotedLeg == null || promotedLeg.state == CallState.DISCONNECTED || call.hasScheduledNativeDelete()) {
                        log("makeCall: user or remote already hung up before makeCall returned — hanging up realId=$realId")
                        sipLegs.remove(realId)
                        callMap.remove(realId)
                    } else {
                        callMap[realId] = call
                        sipLegs[realId] = promotedLeg.copy(callId = realId)
                        focusedSipCallId = realId
                        shouldReturnSuccess = true
                    }
                }
                if (!shouldReturnSuccess) {
                    if (!call.hasScheduledNativeDelete()) {
                        try { call.hangup(CallOpParam()) } catch (_: Throwable) {}
                        if (!call.hasScheduledNativeDelete()) {
                            call.scheduleNativeDelete(realId)
                        }
                    }
                    syncSipState(preserveDisconnectedHold = call.hasScheduledNativeDelete())
                    return false
                }
                log("call.makeCall returned successfully. assigned call ID = $realId")
                syncSipState()
                true
            } catch (e: Throwable) {
                log("call.makeCall failed with exception: ${e.message}", true)
                cleanupFailedOutgoingCall(call, preserveDisconnectedHold = false)
                false
            }
        } catch (e: Throwable) {
            log("makeCall failed: ${e.message}", true)
            false
        }
    }

    private fun cleanupFailedOutgoingCall(
        call: SipCallDelegate,
        preserveDisconnectedHold: Boolean
    ) {
        synchronized(stateSyncLock) {
            callMap.entries.removeAll { it.value === call }
            sipLegs.remove(-1)
            if (pendingOutgoingCall === call) {
                pendingOutgoingCall = null
            }
            if (focusedSipCallId == -1) {
                focusedSipCallId = sipLegs.keys.firstOrNull()
            }
        }
        if (!call.hasScheduledNativeDelete()) {
            call.deleteNowIfNotScheduled(-1, "cleanupFailedOutgoingCall")
        } else {
            log("makeCall: onCallState already scheduled native delete — skipping immediate delete")
        }
        syncSipState(preserveDisconnectedHold = preserveDisconnectedHold)
    }

    fun answerCall(callId: Int) {
        runOnPjsipThread {
            registerCurrentThreadEx()
            if (endpoint == null) return@runOnPjsipThread
            val targetId = if (callId >= 0) callId else _sipConferenceState.value.callWaitingLeg?.callId
                ?: _callSession.value?.callId ?: -1
            val call = callMap[targetId] ?: return@runOnPjsipThread
            if (call.hasScheduledNativeDelete()) return@runOnPjsipThread
            synchronized(pjsipLock) {
                if (endpoint == null || call.hasScheduledNativeDelete()) return@runOnPjsipThread
                sipLegs[targetId]?.accountId?.let { accId ->
                    accountConfigs[accId]?.let { configureCodecs(it) }
                }
                try {
                    val prm = CallOpParam(true).apply { statusCode = pjsip_status_code.PJSIP_SC_OK }
                    call.answer(prm)
                } catch (e: Throwable) {
                    log("answerCall failed: ${e.message}", true)
                }
            }
        }
    }

    fun answerCallWaitingHoldCurrent(waitingCallId: Int) {
        runOnPjsipThread {
            registerCurrentThreadEx()
            if (endpoint == null) return@runOnPjsipThread
            synchronized(pjsipLock) {
                holdUnheldCallsExceptLocked(excludeCallId = waitingCallId)
            }
            focusedSipCallId = waitingCallId
            syncSipState()
            val call = callMap[waitingCallId] ?: return@runOnPjsipThread
            if (call.hasScheduledNativeDelete()) return@runOnPjsipThread
            synchronized(pjsipLock) {
                if (endpoint == null || call.hasScheduledNativeDelete()) return@runOnPjsipThread
                sipLegs[waitingCallId]?.accountId?.let { accId ->
                    accountConfigs[accId]?.let { configureCodecs(it) }
                }
                try {
                    val prm = CallOpParam(true).apply { statusCode = pjsip_status_code.PJSIP_SC_OK }
                    call.answer(prm)
                } catch (e: Throwable) {
                    log("answerCallWaitingHoldCurrent failed: ${e.message}", true)
                }
            }
        }
    }

    fun answerCallWaitingEndCurrent(waitingCallId: Int) {
        runOnPjsipThread {
            registerCurrentThreadEx()
            if (endpoint == null) return@runOnPjsipThread
            val confState = _sipConferenceState.value
            val toHangup = if (confState.isInConference && confState.primaryLeg?.inConference == true) {
                confState.conferenceParticipants.map { it.callId }
            } else {
                listOfNotNull(confState.primaryLeg?.callId?.takeIf { it != waitingCallId })
            }
            toHangup.forEach { cid -> hangupCallOnThread(cid) }
            focusedSipCallId = waitingCallId
            syncSipState()
            val call = callMap[waitingCallId] ?: return@runOnPjsipThread
            if (call.hasScheduledNativeDelete()) return@runOnPjsipThread
            synchronized(pjsipLock) {
                if (endpoint == null || call.hasScheduledNativeDelete()) return@runOnPjsipThread
                sipLegs[waitingCallId]?.accountId?.let { accId ->
                    accountConfigs[accId]?.let { configureCodecs(it) }
                }
                try {
                    val prm = CallOpParam(true).apply { statusCode = pjsip_status_code.PJSIP_SC_OK }
                    call.answer(prm)
                } catch (e: Throwable) {
                    log("answerCallWaitingEndCurrent failed: ${e.message}", true)
                }
            }
        }
    }

    fun declineCallWaiting(waitingCallId: Int) {
        hangupCall(waitingCallId)
    }

    private fun holdUnheldCallsExceptLocked(excludeCallId: Int) {
        callMap.forEach { (cid, call) ->
            if (cid == excludeCallId || call.hasScheduledNativeDelete()) return@forEach
            val leg = sipLegs[cid] ?: return@forEach
            if (!leg.isOnHold && leg.state == CallState.CONFIRMED) {
                try {
                    disconnectCallMediaLinksLocked(cid)
                    call.setHold(CallOpParam(true))
                    sipLegs[cid] = leg.copy(isOnHold = true)
                    SipConnectionService.syncHoldState(cid, true)
                    log("holdUnheldCallsExceptLocked: held callId=$cid")
                } catch (e: Throwable) {
                    log("holdUnheldCallsExceptLocked: setHold failed for $cid: ${e.message}", true)
                }
            }
        }
        syncSipState()
    }

    fun swapCalls() {
        runOnPjsipThread {
            registerCurrentThreadEx()
            synchronized(pjsipLock) {
                val conf = _sipConferenceState.value
                val primary = conf.primaryLeg ?: return@synchronized
                val secondary = conf.secondaryHeldLeg ?: return@synchronized

                val primaryGroup: List<Int> = if (conf.isInConference && primary.inConference) {
                    conf.conferenceParticipants.map { it.callId }
                } else {
                    listOf(primary.callId)
                }
                val secondaryGroup: List<Int> = if (conf.isInConference && secondary.inConference) {
                    conf.conferenceParticipants.map { it.callId }
                } else {
                    listOf(secondary.callId)
                }

                // Hold current foreground call/conference
                primaryGroup.forEach { cid ->
                    val call = callMap[cid]?.takeUnless { it.hasScheduledNativeDelete() } ?: return@forEach
                    val leg = sipLegs[cid] ?: return@forEach
                    if (!leg.isOnHold && leg.state == CallState.CONFIRMED) {
                        try {
                            disconnectCallMediaLinksLocked(cid)
                            call.setHold(CallOpParam(true))
                            sipLegs[cid] = leg.copy(isOnHold = true)
                            SipConnectionService.syncHoldState(cid, true)
                        } catch (e: Throwable) {
                            log("swapCalls: hold failed for $cid: ${e.message}", true)
                        }
                    }
                }

                // Unhold secondary call/conference
                secondaryGroup.forEach { cid ->
                    val call = callMap[cid]?.takeUnless { it.hasScheduledNativeDelete() } ?: return@forEach
                    val leg = sipLegs[cid] ?: return@forEach
                    if (leg.isOnHold) {
                        try {
                            call.reinvite(createUnholdCallOpParam())
                            sipLegs[cid] = leg.copy(isOnHold = false)
                            SipConnectionService.syncHoldState(cid, false)
                        } catch (e: Throwable) {
                            log("swapCalls: reinvite failed for $cid: ${e.message}", true)
                        }
                    }
                }

                focusedSipCallId = secondaryGroup.firstOrNull()
                syncSipState()
                reopenSoundDeviceAndBridgeLocked(reason = "swapCalls", targetCallId = focusedSipCallId)
            }
        }
    }

    fun mergeCalls() {
        runOnPjsipThread {
            registerCurrentThreadEx()
            synchronized(pjsipLock) {
                val conf = _sipConferenceState.value
                val mergeableIds = conf.legs
                    .filter { !CallConferencePolicy.isIncomingRingingLeg(it) && it.state == CallState.CONFIRMED }
                    .map { it.callId }
                if (mergeableIds.size < 2) {
                    log("mergeCalls: fewer than 2 confirmed SIP legs ($mergeableIds)", false)
                    return@synchronized
                }

                conferenceCallIds.clear()
                conferenceCallIds.addAll(mergeableIds)
                focusedSipCallId = mergeableIds.first()

                mergeableIds.forEach { cid ->
                    val leg = sipLegs[cid] ?: return@forEach
                    if (leg.isOnHold) {
                        val call = callMap[cid]?.takeUnless { it.hasScheduledNativeDelete() } ?: return@forEach
                        try {
                            call.reinvite(createUnholdCallOpParam())
                            sipLegs[cid] = leg.copy(isOnHold = false)
                            SipConnectionService.syncHoldState(cid, false)
                        } catch (e: Throwable) {
                            log("mergeCalls: reinvite failed for $cid: ${e.message}", true)
                        }
                    }
                }
                syncSipState()
                reopenSoundDeviceAndBridgeLocked(reason = "mergeCalls", targetCallId = focusedSipCallId)
            }
        }
    }

    fun splitFromConference(targetCallId: Int) {
        runOnPjsipThread {
            registerCurrentThreadEx()
            synchronized(pjsipLock) {
                if (targetCallId !in conferenceCallIds) return@synchronized
                val remainingConfIds = conferenceCallIds.filter { it != targetCallId }

                // Disconnect cross-links involving targetCallId first
                disconnectCallMediaLinksLocked(targetCallId)

                conferenceCallIds.remove(targetCallId)
                if (conferenceCallIds.size < 2) {
                    conferenceCallIds.clear()
                }

                // Put all other remaining conference legs on hold
                remainingConfIds.forEach { cid ->
                    val leg = sipLegs[cid] ?: return@forEach
                    if (!leg.isOnHold && leg.state == CallState.CONFIRMED) {
                        val call = callMap[cid]?.takeUnless { it.hasScheduledNativeDelete() } ?: return@forEach
                        try {
                            disconnectCallMediaLinksLocked(cid)
                            call.setHold(CallOpParam(true))
                            sipLegs[cid] = leg.copy(isOnHold = true)
                            SipConnectionService.syncHoldState(cid, true)
                        } catch (e: Throwable) {
                            log("splitFromConference: hold failed for $cid: ${e.message}", true)
                        }
                    }
                }

                // Ensure split target is active & unheld
                val targetLeg = sipLegs[targetCallId]
                if (targetLeg != null && targetLeg.isOnHold) {
                    val targetCall = callMap[targetCallId]?.takeUnless { it.hasScheduledNativeDelete() }
                    if (targetCall != null) {
                        try {
                            targetCall.reinvite(createUnholdCallOpParam())
                            sipLegs[targetCallId] = targetLeg.copy(isOnHold = false)
                            SipConnectionService.syncHoldState(targetCallId, false)
                        } catch (e: Throwable) {
                            log("splitFromConference: reinvite failed for $targetCallId: ${e.message}", true)
                        }
                    }
                }

                focusedSipCallId = targetCallId
                syncSipState()
                reopenSoundDeviceAndBridgeLocked(reason = "splitFromConference", targetCallId = targetCallId)
            }
        }
    }

    fun forceClearCallSession() {
        disconnectGraceUntilMs = 0L
        preferredAudioRoute = null
        _confirmedAudioRoute.value = null
        pendingRecordingFilePath = null
        val ids = sipLegs.keys.toList() + callMap.keys.toList()
        val distinctIds = ids.distinct().filter { it >= 0 }
        log("forceClearCallSession: clearing all SIP sessions ids=$distinctIds")
        runOnPjsipThread {
            registerCurrentThreadEx()
            synchronized(pjsipLock) {
                stopRecordingLocked()
            }
        }
        distinctIds.forEach { id ->
            val call = callMap.remove(id)
            if (call != null) {
                runOnPjsipThread {
                    call.deleteNowIfNotScheduled(id, "forceClearCallSession")
                }
            }
            SipConnectionService.disconnectCall(id, android.telecom.DisconnectCause.LOCAL)
        }
        synchronized(stateSyncLock) {
            sipLegs.clear()
            sipLegConnectedAtMs.clear()
            conferenceCallIds.clear()
            sipConferenceMuted = false
            focusedSipCallId = null
            pendingOutgoingCall = null
            _callSession.value = null
            _sipConferenceState.value = ConferenceUiState()
        }
    }

    fun hangupCall(callId: Int = -1) {
        disconnectGraceUntilMs = 0L
        runOnPjsipThread {
            registerCurrentThreadEx()
            hangupCallOnThread(callId)
        }
    }

    fun hangupConferenceOrAll() {
        disconnectGraceUntilMs = 0L
        runOnPjsipThread {
            registerCurrentThreadEx()
            val conf = _sipConferenceState.value
            val targets = if (conf.isInConference && conf.conferenceParticipants.isNotEmpty()) {
                conf.conferenceParticipants.map { it.callId }
            } else {
                sipLegs.keys.toList()
            }
            targets.forEach { cid -> hangupCallOnThread(cid) }
        }
    }

    private fun hangupCallOnThread(callId: Int) {
        disconnectGraceUntilMs = 0L
        val id = if (callId >= 0) callId else _sipConferenceState.value.primaryLeg?.callId
            ?: _callSession.value?.callId ?: -1
        log("Hangup requested for callId=$id")

        val pendingCall = if (id == -1) pendingOutgoingCall else null
        val call = (callMap[id] ?: pendingCall)?.takeUnless { it.hasScheduledNativeDelete() }

        if (call == null) {
            log("hangupCall: no active call object found for callId=$id — force-clearing leg")
            val isFinal = handleLegDisconnected(id, 0, null, shouldRecordSessionNullGrace = false)
            if (isFinal) {
                synchronized(pjsipLock) {
                    stopRecordingLocked()
                }
                _callSession.value = null
            }
            try { onCallDisconnected?.invoke(id) } catch (_: Throwable) {}
            SipConnectionService.disconnectCall(id, android.telecom.DisconnectCause.LOCAL)
            return
        }

        try {
            val stateText = try { call.info.stateText } catch (_: Throwable) { "Unknown" }
            val session = sipLegs[id] ?: _callSession.value
            log("hangupCall execution: callId=$id state=$stateText direction=${session?.direction} callState=${session?.state}")

            val sipStatusCode = CallHangupResolver.resolveSipStatusCode(session)
            val telecomCause = CallHangupResolver.resolveDisconnectCause(session)
            localHangupCauses[id] = telecomCause

            val prm = CallOpParam().apply {
                val pjCode = sipStatusCode
                if (pjCode != null) {
                    statusCode = pjCode
                }
            }
            call.hangup(prm)
            log("hangupCall: call.hangup() sent successfully for callId=$id")

            synchronized(stateSyncLock) {
                if (pendingOutgoingCall === call) {
                    pendingOutgoingCall = null
                }
            }
            if (id == -1 && !call.hasScheduledNativeDelete()) {
                call.scheduleNativeDelete(-1)
            }

            // If other legs remain active, clean this leg immediately without killing the rest;
            // if it's the final leg, stamp DISCONNECTED for the brief fade-out animation.
            val otherLegs = sipLegs.keys.any { it != id }
            if (otherLegs) {
                handleLegDisconnected(id, 0, null, shouldRecordSessionNullGrace = false)
            } else if (session != null && session.callId == id) {
                _callSession.value = session.copy(state = CallState.DISCONNECTED, isConference = false, participantCount = 1)
            }
        } catch (e: Throwable) {
            log("hangupCall exception: ${e.message} — force clearing leg", true)
            synchronized(stateSyncLock) {
                if (pendingOutgoingCall === call) {
                    pendingOutgoingCall = null
                }
                if (id != -1) {
                    try { callMap.remove(id) } catch (_: Throwable) {}
                } else {
                    callMap.entries.removeAll { it.value === call }
                }
            }
            call.deleteNowIfNotScheduled(id, "hangupCallOnThread:exception")
            val isFinal = handleLegDisconnected(id, 0, null, shouldRecordSessionNullGrace = false)
            if (isFinal) {
                _callSession.value = null
            }
            try { onCallDisconnected?.invoke(id) } catch (_: Throwable) {}
            SipConnectionService.disconnectCall(id, android.telecom.DisconnectCause.LOCAL)
        }
    }

    private fun PreferredCodec.toCodecId(): String = when (this) {
        PreferredCodec.G722  -> "g722"
        PreferredCodec.G711A -> "pcma"
        PreferredCodec.G711U -> "pcmu"
        PreferredCodec.G729  -> "g729"
        PreferredCodec.Speex -> "speex"
        PreferredCodec.GSM   -> "gsm"
        PreferredCodec.ILBC  -> "ilbc"
    }

    @Volatile
    private var lastCodecConfigSignature: String? = null

    private fun configureCodecs(account: SipAccount) {
        val ep = endpoint ?: return
        val cleanAccount = account.withSanitizedCodecs()
        val explicitPreferred = cleanAccount.codec
        val targetCodecId = explicitPreferred?.toCodecId()
        val controllableIds = PreferredCodec.entries.map { it.toCodecId() }.toSet()
        val enabled = cleanAccount.enabledCodecs.ifEmpty { DEFAULT_ENABLED_CODECS }
        val signature = "${targetCodecId ?: "auto"}|${enabled.map { it.name }.sorted().joinToString(",")}"
        if (signature == lastCodecConfigSignature) {
            return
        }

        try {
            val codecs = ep.codecEnum()
            log("Configuring codecs for ${cleanAccount.id}. Preferred: ${targetCodecId ?: "auto(HD+BD)"}, enabled: ${enabled.joinToString { it.toCodecId() }}")

            // Multi-codec offering tailored for BD & international SIP providers:
            // Opus is omitted because the bundled PJSIP 2.5.0 library does not compile
            // libopus and most BD IPTSP switches do not negotiate it.
            //
            // Default priority scheme (higher = preferred first in SDP):
            //  User's explicit preferred codec -> 250
            //  G.722  -> 230 (HD wideband, 16 kHz)
            //  PCMA   -> 210 (G.711 A-law — BD/Asia/ITU primary standard)
            //  PCMU   -> 200 (G.711 u-law — universal fallback)
            //  G.729  -> 180 (8 kbps low-bandwidth — BD IPTSP / mobile VoIP standard)
            //  Speex  -> 165 (16 kHz wideband), 155 (8 kHz), 145 (32 kHz)
            //  iLBC   -> 135 (packet-loss resilient)
            //  GSM    -> 125 (lightweight mobile fallback)
            //  telephone-event -> 100 (RFC 4733/2833 DTMF — MUST stay enabled)
            var enabledAudioCount = 0
            val codecIds = (0 until codecs.size.toInt()).map { codecs.get(it).codecId }

            for (codecId in codecIds) {
                val nameLower = codecId.lowercase()

                val base: Int = when {
                    // RFC 4733/2833 telephone-event MUST stay enabled for IVR/DTMF.
                    nameLower.contains("telephone-event") || nameLower.contains("telephone_event") -> 100
                    nameLower.startsWith("g722/") || nameLower == "g722" -> 230
                    nameLower.startsWith("pcma") -> 210
                    nameLower.startsWith("pcmu") -> 200
                    nameLower.startsWith("g729") -> 180
                    nameLower.startsWith("speex/16000") -> 165
                    nameLower.startsWith("speex/8000") -> 155
                    nameLower.startsWith("speex") -> 145
                    nameLower.startsWith("ilbc") -> 135
                    nameLower.startsWith("gsm") -> 125
                    else -> 0
                }

                val isControllable = controllableIds.any { id ->
                    if (id == "g722") nameLower.startsWith("g722/") || nameLower == "g722"
                    else nameLower.startsWith(id)
                }
                val userEnabled = enabled.any { pref ->
                    val id = pref.toCodecId()
                    if (id == "g722") nameLower.startsWith("g722/") || nameLower == "g722"
                    else nameLower.startsWith(id)
                }
                val isEnabled = if (isControllable) userEnabled else base > 0

                var priority = if (isEnabled) base else 0
                if (isEnabled && targetCodecId != null && (
                        if (targetCodecId == "g722") nameLower.startsWith("g722/") || nameLower == "g722"
                        else nameLower.startsWith(targetCodecId)
                    )
                ) {
                    // For Speex, prefer 16 kHz wideband ahead of 8 kHz/32 kHz when starred.
                    priority = when {
                        targetCodecId == "speex" && nameLower.startsWith("speex/16000") -> 255
                        targetCodecId == "speex" && nameLower.startsWith("speex/8000") -> 250
                        targetCodecId == "speex" -> 245
                        else -> maxOf(priority, 250)
                    }
                }
                if (priority > 0 && !nameLower.contains("telephone")) {
                    enabledAudioCount++
                }
                ep.codecSetPriority(codecId, priority.toShort())
                if (priority > 0) log("Codec ENABLED: $codecId (priority $priority)")
                else log("Codec DISABLED: $codecId")
            }

            // Safety net: never leave the engine with zero active audio codecs.
            if (enabledAudioCount == 0) {
                log("WARNING: no audio codecs remained enabled; restoring universal fallbacks (G.722/PCMA/PCMU/G.729)", true)
                for (codecId in codecIds) {
                    val n = codecId.lowercase()
                    val fallbackPrio = when {
                        n.startsWith("g722/") || n == "g722" -> 230
                        n.startsWith("pcma") -> 210
                        n.startsWith("pcmu") -> 200
                        n.startsWith("g729") -> 180
                        else -> null
                    }
                    if (fallbackPrio != null) {
                        ep.codecSetPriority(codecId, fallbackPrio.toShort())
                    }
                }
            }

            if (callMap.isEmpty()) {
                try {
                    val adm = ep.audDevManager()
                    // Keep both software echo cancellation and noise suppression off.
                    // Avoid calling setEcOptions when another call's sound stream is live.
                    adm.setEcOptions(0, 0)
                } catch (e: Throwable) {
                    log("Note on EC settings: ${e.message}")
                }
            }

            lastCodecConfigSignature = signature
            log("Codec & Audio configuration complete. Preferred=${targetCodecId ?: "auto(HD-first)"}")
        } catch (e: Throwable) {
            lastCodecConfigSignature = null
            log("Error configuring codecs: ${e.message}", true)
        }
    }

    /**
     * Ensures the sound device is open and capture is routed through the platform's
     * WORKING audio driver, without hard-coding a specific driver.
     *
     * Forcing the "Java Audio (Android JNI)" driver breaks mic capture on devices
     * (and emulators) where the OpenSL ES driver is the one that actually provides
     * usable capture — the far end hears only DTMF/RFC2833 but no speech.
     * Linphone, which works on those same platforms, lets PJSIP auto-select the
     * sound device.
     *
     * So: we let PJSIP auto-select capture/playback (its default device is the one
     * the platform/media framework actually provides), and only restart the sound
     * device so the media bridge in onCallMediaState() operates against a valid,
     * live capture device.
     */
    fun forceAudioDevicesForCall() {
        runOnPjsipThread {
            registerCurrentThreadEx()
            synchronized(pjsipLock) {
                try {
                    val adm = endpoint?.audDevManager() ?: return@runOnPjsipThread
                    val hasCaptureDev = safeCaptureDevMedia(adm) != null
                    val hasPlaybackDev = safePlaybackDevMedia(adm) != null
                    if (!shouldRestartAudioDevices(hasCaptureDev, hasPlaybackDev)) {
                        log("Call audio: capture/playback already open — skipping redundant device restart", false)
                        return@runOnPjsipThread
                    }
                    val devs = adm.enumDev()
                    val names = (0 until devs.size.toInt()).map { i ->
                        val info = try { devs.get(i) } catch (_: Throwable) { null }
                        "${i}:${info?.name}"
                    }.joinToString(", ")
                    if (!hasCaptureDev) adm.setCaptureDev(-1)
                    if (!hasPlaybackDev) adm.setPlaybackDev(-1)
                    log("Call audio: opened missing sound device(s) (captureMissing=${!hasCaptureDev}, playbackMissing=${!hasPlaybackDev}). Available: [$names]", false)
                } catch (e: Throwable) {
                    log("forceAudioDevicesForCall failed: ${e.message}", true)
                }
            }
        }
    }

    /**
     * Disables PJSIP software echo cancellation when idle or recovering a broken audio device.
     * Avoids calling pjsua_set_ec while an active audio stream is already open and healthy.
     */
    fun forceEcForCallAudio() {
        runOnPjsipThread {
            registerCurrentThreadEx()
            synchronized(pjsipLock) {
                try {
                    val adm = endpoint?.audDevManager() ?: return@runOnPjsipThread
                    val hasCaptureDev = safeCaptureDevMedia(adm) != null
                    val hasPlaybackDev = safePlaybackDevMedia(adm) != null
                    if (callMap.isNotEmpty() && !shouldRestartAudioDevices(hasCaptureDev, hasPlaybackDev)) {
                        return@runOnPjsipThread
                    }
                    adm.setEcOptions(0, 0)
                    log("Call audio: PJSIP software EC/NS disabled; device processing only")
                } catch (e: Throwable) {
                    log("forceEcForCallAudio failed: ${e.message}", true)
                }
            }
        }
    }

    private fun activeAudioMediasLocked(call: SipCallDelegate): List<AudioMedia> {
        val result = mutableListOf<AudioMedia>()
        val ci = try { call.info } catch (_: Throwable) { return result }
        for (i in 0 until ci.media.size.toInt()) {
            val mi = ci.media.get(i)
            if (mi.type == pjmedia_type.PJMEDIA_TYPE_AUDIO &&
                mi.status == pjsua_call_media_status.PJSUA_CALL_MEDIA_ACTIVE
            ) {
                try {
                    AudioMedia.typecastFromMedia(call.getMedia(mi.index.toLong()))?.let { result.add(it) }
                } catch (_: Throwable) {}
            }
        }
        return result
    }

    internal fun disconnectCallMediaLinksLocked(callId: Int) {
        val call = callMap[callId]?.takeUnless { it.hasScheduledNativeDelete() } ?: return
        val adm = try { endpoint?.audDevManager() } catch (_: Throwable) { null }
        val captureMedia = safeCaptureDevMedia(adm)
        val playbackMedia = safePlaybackDevMedia(adm)
        val auds = activeAudioMediasLocked(call)
        auds.forEach { aud ->
            playbackMedia?.let { try { aud.stopTransmit(it) } catch (_: Throwable) {} }
            captureMedia?.let { try { it.stopTransmit(aud) } catch (_: Throwable) {} }
            recorder?.let { rec -> try { aud.stopTransmit(rec) } catch (_: Throwable) {} }
        }
        callMap.forEach { (otherId, otherCall) ->
            if (otherId == callId || otherCall.hasScheduledNativeDelete()) return@forEach
            val otherAuds = activeAudioMediasLocked(otherCall)
            auds.forEach { aud ->
                otherAuds.forEach { otherAud ->
                    try { aud.stopTransmit(otherAud) } catch (_: Throwable) {}
                    try { otherAud.stopTransmit(aud) } catch (_: Throwable) {}
                }
            }
        }
    }

    internal fun rebuildConferenceAudioBridgeLocked() {
        val adm = try { endpoint?.audDevManager() } catch (_: Throwable) { null } ?: return
        val captureMedia = safeCaptureDevMedia(adm)
        val playbackMedia = safePlaybackDevMedia(adm)

        val conf = _sipConferenceState.value
        val confForeground = conf.isInConference && conf.primaryLeg?.inConference == true && !conf.isConferenceOnHold
        val foregroundPrimaryId = conf.primaryLeg?.callId

        val audibleIds = when {
            confForeground -> conf.conferenceParticipants
                .filter { !it.isOnHold }
                .map { it.callId }
                .toSet()
            foregroundPrimaryId != null -> {
                val leg = sipLegs[foregroundPrimaryId]
                if (leg != null && !leg.isOnHold) setOf(foregroundPrimaryId) else emptySet()
            }
            else -> emptySet()
        }

        val activeConferenceAuds = mutableListOf<Pair<Int, AudioMedia>>()
        val isEmulator = DeviceUtil.isEmulator()
        val baseGain = if (isEmulator) SipAudioController.MIC_GAIN_EMULATOR else SipAudioController.MIC_GAIN_REAL

        callMap.forEach { (cid, call) ->
            if (call.hasScheduledNativeDelete()) return@forEach
            val auds = activeAudioMediasLocked(call)
            if (auds.isEmpty()) return@forEach
            val isAudible = cid in audibleIds
            val leg = sipLegs[cid]
            val muted = if (confForeground && cid in conferenceCallIds) {
                sipConferenceMuted
            } else {
                leg?.isMuted == true
            }
            val rxVol = leg?.rxVolume ?: SipAudioController.DEFAULT_RX_VOLUME

            auds.forEach { aud ->
                if (isAudible) {
                    try {
                        playbackMedia?.let { aud.startTransmit(it) }
                    } catch (e: Throwable) {
                        log("rebuildConferenceAudioBridge: playback startTransmit failed for $cid: ${e.message}", true)
                    }
                    try {
                        captureMedia?.let { it.startTransmit(aud) }
                    } catch (e: Throwable) {
                        log("rebuildConferenceAudioBridge: capture startTransmit failed for $cid: ${e.message}", true)
                    }
                    try {
                        aud.adjustTxLevel(if (muted) 0f else baseGain)
                        aud.adjustRxLevel(SipAudioController.callVolumeToPjsipLevel(rxVol))
                    } catch (e: Throwable) {
                        log("rebuildConferenceAudioBridge: level adjust failed for $cid: ${e.message}", true)
                    }
                    try {
                        recorder?.let { rec -> aud.startTransmit(rec) }
                    } catch (e: Throwable) {
                        log("rebuildConferenceAudioBridge: recorder startTransmit failed for $cid: ${e.message}", true)
                    }
                    if (confForeground && cid in conferenceCallIds) {
                        activeConferenceAuds.add(cid to aud)
                    }
                } else {
                    playbackMedia?.let { try { aud.stopTransmit(it) } catch (_: Throwable) {} }
                    captureMedia?.let { try { it.stopTransmit(aud) } catch (_: Throwable) {} }
                    recorder?.let { rec -> try { aud.stopTransmit(rec) } catch (_: Throwable) {} }
                }
            }
        }

        // Pairwise mix all unheld legs inside an active conference (supports cross-account SIP codecs!)
        for (i in activeConferenceAuds.indices) {
            val (idA, audA) = activeConferenceAuds[i]
            for (j in activeConferenceAuds.indices) {
                val (idB, audB) = activeConferenceAuds[j]
                if (idA != idB) {
                    try {
                        audA.startTransmit(audB)
                    } catch (e: Throwable) {
                        log("rebuildConferenceAudioBridge: failed $idA->$idB: ${e.message}", true)
                    }
                }
            }
        }

        if (recorder != null && audibleIds.isNotEmpty()) {
            try { captureMedia?.startTransmit(recorder) } catch (_: Throwable) {}
        }
        announcementPlayer?.let { connectAnnouncementPlayerLocked(it) }
    }

    /**
     * Re-establishes the bidirectional audio path (device → call, call → device, and pairwise
     * conference links) for active call(s).
     */
    fun reconnectAudioPathForCall(callId: Int) {
        runOnPjsipThread {
            registerCurrentThreadEx()
            var refreshed = false
            synchronized(pjsipLock) {
                try {
                    val call = callMap[callId]?.takeUnless { it.hasScheduledNativeDelete() } ?: return@synchronized
                    rebuildConferenceAudioBridgeLocked()
                    refreshCallCodecMetadataLocked(callId, call)
                    refreshed = true
                } catch (e: Throwable) {
                    log("reconnectAudioPathForCall failed for callId=$callId: ${e.message}", true)
                }
            }
            if (refreshed) {
                SipAudioController.flushPendingDtmf()
                postToMainThread {
                    audioRouter?.requestAudioFocus()
                }
            }
        }
    }

    internal fun shouldRestartAudioDevices(hasCaptureDev: Boolean, hasPlaybackDev: Boolean): Boolean =
        !hasCaptureDev || !hasPlaybackDev

    /**
     * Ensures PJSIP's capture/playback devices are open (reopening only when capture or
     * playback is missing so live audio streams are never torn down mid-call), rebuilds all
     * active/conference audio bridges under [pjsipLock], refreshes codec metadata, and
     * dispatches audio-focus acquisition outside [pjsipLock].
     */
    internal fun reopenSoundDeviceAndBridgeLocked(reason: String = "", targetCallId: Int? = null) {
        val ep = endpoint ?: return
        val adm = try {
            ep.audDevManager()
        } catch (e: Throwable) {
            log("reopenSoundDeviceAndBridgeLocked ($reason): audDevManager unavailable: ${e.message}", true)
            return
        }

        val hasCaptureDev = safeCaptureDevMedia(adm) != null
        val hasPlaybackDev = safePlaybackDevMedia(adm) != null
        val restartedDevices = if (shouldRestartAudioDevices(hasCaptureDev, hasPlaybackDev)) {
            try {
                if (!hasCaptureDev) adm.setCaptureDev(-1)
                if (!hasPlaybackDev) adm.setPlaybackDev(-1)
            } catch (e: Throwable) {
                log("reopenSoundDeviceAndBridgeLocked ($reason): audio device open failed: ${e.message}", true)
            }
            try {
                adm.setEcOptions(0, 0)
            } catch (e: Throwable) {
                log("reopenSoundDeviceAndBridgeLocked ($reason): setEcOptions failed: ${e.message}", true)
            }
            true
        } else {
            false
        }

        rebuildConferenceAudioBridgeLocked()

        if (targetCallId != null && targetCallId >= 0) {
            callMap[targetCallId]?.takeUnless { it.hasScheduledNativeDelete() }?.let { call ->
                refreshCallCodecMetadataLocked(targetCallId, call)
            }
        }

        postToMainThread {
            audioRouter?.requestAudioFocus()
        }
        SipAudioController.flushPendingDtmf()
        log(
            "reopenSoundDeviceAndBridgeLocked ($reason): bridged (restartedDevices=$restartedDevices, targetCallId=$targetCallId)",
            false
        )
    }

    /**
     * Serialized on the PJSIP thread: ensures sound devices are open, rebuilds active
     * call/conference media bridges, refreshes codec metadata, and flushes DTMF.
     */
    fun reopenAndBridgeCallAudio(targetCallId: Int = -1, reason: String = "") {
        runOnPjsipThread {
            registerCurrentThreadEx()
            if (endpoint == null) return@runOnPjsipThread
            synchronized(pjsipLock) {
                if (endpoint == null) return@synchronized
                try {
                    reopenSoundDeviceAndBridgeLocked(
                        reason = reason.ifBlank { "reopenAndBridgeCallAudio" },
                        targetCallId = targetCallId.takeIf { it >= 0 }
                    )
                } catch (e: Throwable) {
                    log("reopenAndBridgeCallAudio failed (callId=$targetCallId, reason=$reason): ${e.message}", true)
                }
            }
        }
    }

    private fun refreshCallCodecMetadataLocked(callId: Int, call: SipCallDelegate) {
        try {
            val ci = call.info
            for (i in 0 until ci.media.size.toInt()) {
                val mi = ci.media.get(i)
                if (mi.type != pjmedia_type.PJMEDIA_TYPE_AUDIO) continue
                val codec = try { call.getStreamInfo(mi.index.toLong())?.codecName } catch (_: Throwable) { "" }
                if (!codec.isNullOrBlank()) {
                    val clean = codec.trim().uppercase()
                    val isHd = CallAudioQualityHelper.isSipCodecHd(clean)
                    updateSipLeg(callId) { it.copy(negotiatedCodec = clean, isHdAudio = isHd) }
                    log("reconnectAudioPathForCall: codec for callId=$callId = $clean (hd=$isHd)", false)
                }
                break
            }
        } catch (e: Throwable) {
            log("reconnectAudioPathForCall: codec refresh failed: ${e.message}", true)
        }
    }

    fun getAvailableCodecs(): List<com.ipdial.data.model.CodecInfo> {
        if (endpoint == null) return emptyList()
        return runOnPjsipThreadAndWait(timeoutMs = 5_000L, label = "getAvailableCodecs", ensureThread = false) {
            registerCurrentThreadEx()
            val ep = endpoint ?: return@runOnPjsipThreadAndWait emptyList()
            synchronized(pjsipLock) {
                try {
                    val codecs = ep.codecEnum()
                    val result = mutableListOf<com.ipdial.data.model.CodecInfo>()
                for (i in 0 until codecs.size.toInt()) {
                    val codec = codecs.get(i)
                    val codecId = codec.codecId
                    val nameLower = codecId.lowercase()
                    val priority = codec.priority
                    val isAvailable = priority > 0.toShort()

                    // pjsip 2.5.0 exposes no CodecParam via pjsua2; derive display metadata from id.
                    var clockRate = codecId.split("/").getOrNull(1)?.toLongOrNull() ?: 0L
                    val channelCount = codecId.split("/").getOrNull(2)?.toLongOrNull() ?: 1L
                    val frameLength = 20L
                    when {
                        nameLower.contains("pcma") || nameLower.contains("pcmu") -> if (clockRate == 0L) clockRate = 8000
                        // G.722 always samples audio at 16 kHz despite RFC 3551 reporting 8000 Hz RTP clock.
                        nameLower.startsWith("g722/") || nameLower == "g722" -> clockRate = 16000
                        nameLower.contains("g729") || nameLower.contains("gsm") -> if (clockRate == 0L) clockRate = 8000
                    }

                    val quality = when {
                        nameLower.startsWith("g722/") || nameLower == "g722" ||
                            (nameLower.contains("speex") && clockRate >= 16000) ->
                            com.ipdial.data.model.CodecQuality.Excellent
                        nameLower.contains("speex") || nameLower.contains("ilbc") ->
                            com.ipdial.data.model.CodecQuality.Good
                        nameLower.contains("pcma") || nameLower.contains("pcmu") || nameLower.contains("g729") ->
                            com.ipdial.data.model.CodecQuality.Fair
                        nameLower.contains("gsm") -> com.ipdial.data.model.CodecQuality.Low
                        else -> com.ipdial.data.model.CodecQuality.Minimal
                    }

                    val (bandwidth, mos) = when {
                        nameLower.startsWith("g722/") || nameLower == "g722" -> 48 to 4.2f
                        nameLower.contains("pcma") -> 64 to 4.1f
                        nameLower.contains("pcmu") -> 64 to 4.1f
                        nameLower.contains("g729") -> 8 to 3.9f
                        nameLower.contains("speex") && clockRate >= 16000 -> 27 to 4.0f
                        nameLower.contains("speex") -> 15 to 3.8f
                        nameLower.contains("ilbc") -> 15 to 3.8f
                        nameLower.contains("gsm") -> 13 to 3.5f
                        else -> 0 to 0f
                    }

                    result.add(
                        com.ipdial.data.model.CodecInfo(
                            id = codecId,
                            name = codecId,
                            priority = priority,
                            isAvailable = isAvailable,
                            quality = quality,
                            clockRate = clockRate.toInt(),
                            channelCount = channelCount.toInt(),
                            frameLength = frameLength.toInt(),
                            bandwidthKbps = bandwidth,
                            estimatedMOS = mos
                        )
                    )
                }
                result
            } catch (e: Exception) {
                log("Error enumerating codecs: ${e.message}", true)
                emptyList()
            }
            }
        } ?: emptyList()
    }

    /**
     * Closes the PJSIP sound device so the mic (AudioRecord) is released.
     * Called after a call ends so the mic isn't held until the next call.
     * Must run on a PJSIP-registered thread; the next call's
     * forceAudioDevicesForCall() will re-open it automatically.
     */
    fun releaseSoundDevice() {
        // No-op: PJSIP automatically idles audio playback/capture when active call
        // media ports are disconnected. Do NOT call adm.setNullDev() here because
        // switching the driver to NullDev destroys the audio device driver state,
        // causing all subsequent calls (call 2, call 3, etc.) to have no earpiece/mic audio.
        logEx("releaseSoundDevice: call finished, audio driver kept ready for next call", false)
    }

    fun setCodecPriority(codecId: String, priority: Short) {
        lastCodecConfigSignature = null
        runOnPjsipThread {
            registerCurrentThreadEx()
            synchronized(pjsipLock) {
                val ep = endpoint ?: return@runOnPjsipThread
                try {
                    ep.codecSetPriority(codecId, priority)
                    log("Codec priority set: $codecId -> $priority")
                } catch (e: Exception) {
                    log("Error setting codec priority: ${e.message}", true)
                }
            }
        }
    }

    fun destroy(expectedGeneration: Long? = null) {
        synchronized(threadLock) {
            if (expectedGeneration != null && expectedGeneration != engineGeneration) {
                log("destroy() skipped — superseded ($expectedGeneration vs $engineGeneration)", false)
                return
            }
        }
        runOnPjsipThread {
            synchronized(threadLock) {
                if (expectedGeneration != null && expectedGeneration != engineGeneration) {
                    log("destroy() skipped on thread — superseded ($expectedGeneration vs $engineGeneration)", false)
                    return@runOnPjsipThread
                }
            }
            registerCurrentThreadEx()
            try {
                isManagingTransports = true
                val epToDestroy: Endpoint?
                val writerToDelete: LogWriter?
                synchronized(pjsipLock) {
                    callMap.entries.toList().forEach { (cid, call) ->
                        call.deleteNowIfNotScheduled(cid, "destroy")
                    }
                    callMap.clear()
                    synchronized(stateSyncLock) {
                        val pending = pendingOutgoingCall
                        pendingOutgoingCall = null
                        if (pending != null && !pending.hasScheduledNativeDelete()) {
                            pending.deleteNowIfNotScheduled(-1, "destroy:pending")
                        }
                        sipLegs.clear()
                        sipLegConnectedAtMs.clear()
                        conferenceCallIds.clear()
                        sipConferenceMuted = false
                        focusedSipCallId = null
                        _callSession.value = null
                        _sipConferenceState.value = ConferenceUiState()
                    }
                    accountMap.values.forEach { deleteAccountNative(it) }
                    accountMap.clear()
                    accountConfigs.clear()
                    accountRetryAttempts.clear()
                    accountUsingIpv6.clear()
                    accountNat64Prefix.clear()
                    accountForceNat64Ipv6.clear()
                    accountNat64UpgradeAttempted.clear()
                    lastNat64NetworkHandle = 0L
                    lastCodecConfigSignature = null

                    stopAnnouncementPlayerLocked()
                    recorder?.let { runCatching { it.delete() } }
                    recorder = null

                    transportManager.resetIds()

                    epToDestroy = endpoint
                    endpoint = null
                    writerToDelete = logWriter
                    logWriter = null
                }

                epToDestroy?.let { ep ->
                    runCatching { ep.libDestroy() }
                    runCatching { ep.delete() }
                }

                writerToDelete?.let { w -> runCatching { w.delete() } }

                registeredThreads.clear()

                if (::audioManager.isInitialized) {
                    postToMainThread {
                        try {
                            audioManager.mode = AudioManager.MODE_NORMAL
                            @Suppress("DEPRECATION")
                            audioManager.isSpeakerphoneOn = false
                        } catch (_: Throwable) {}
                    }
                }
                log("destroy: PJSIP endpoint destroyed", false)
            } catch (e: Throwable) {
                log("destroy failed: ${e.message}", true)
            } finally {
                isManagingTransports = false
                stopPjsipThread(expectedGeneration)
            }
        }
    }

    fun formatDialUri(destination: String, account: SipAccount?): String =
        SipDialPolicy.formatDialUri(destination, account)

    private fun formatSipUri(destination: String, accountId: String? = null): String {
        val targetAccountId = accountId ?: _callSession.value?.accountId
        val account = if (targetAccountId != null) accountConfigs[targetAccountId] else null
        return formatDialUri(destination, account)
    }

    // ── Server Inspection helpers ────────────────────────────────────

    /**
     * Snapshot the negotiated codec and call state for the currently active call.
     * Safe to call from any thread (serialized through pjsipLock).
     * Returns a triple of (codecName, clockRateHz, dumpText) or null if no active call.
     */
    fun snapshotCallQuality(): Triple<String, Int, String>? {
        return runOnPjsipThreadAndWait(timeoutMs = 5_000L, label = "snapshotCallQuality", ensureThread = false) {
            registerCurrentThreadEx()
            synchronized(pjsipLock) {
                val session = _callSession.value ?: return@synchronized null
                val call = callMap[session.callId]?.takeUnless { it.hasScheduledNativeDelete() } ?: return@synchronized null
                try {
                    val ci = call.info
                    var codecName = ""
                    var clockRate = 0
                    for (i in 0 until ci.media.size.toInt()) {
                        val mi = ci.media.get(i)
                        if (mi.type != pjmedia_type.PJMEDIA_TYPE_AUDIO) continue
                        val streamInfo = try { call.getStreamInfo(mi.index.toLong()) } catch (_: Throwable) { null }
                        if (streamInfo != null) {
                            codecName = streamInfo.codecName ?: ""
                            clockRate = try { streamInfo.codecClockRate.toInt() } catch (_: Throwable) { 0 }
                        }
                        break
                    }
                    // call.dump() gives the full SDP + media path info
                    val dump = try { call.dump(true, "") } catch (_: Throwable) { "" }
                    Triple(codecName, clockRate, dump)
                } catch (e: Throwable) {
                    log("snapshotCallQuality failed: ${e.message}", true)
                    null
                }
            }
        }
    }

    /**
     * Attempt to send a single DTMF digit using the same logic as [SipAudioController.sendDtmf]
     * but returns a diagnostic result (method used, success/failure).
     */
    fun probeDtmf(digit: Char): Pair<String, Boolean> {
        return runOnPjsipThreadAndWait(timeoutMs = 5_000L, label = "probeDtmf", ensureThread = false) {
            registerCurrentThreadEx()
            val session = _callSession.value
                ?: return@runOnPjsipThreadAndWait "NO_SESSION" to false
            val call = callMap[session.callId]?.takeUnless { it.hasScheduledNativeDelete() }
                ?: return@runOnPjsipThreadAndWait "NO_CALL" to false

            // Check if media is active
            val mediaActive = try {
                val ci = call.info
                (0 until ci.media.size.toInt()).any { idx ->
                    val mi = ci.media.get(idx)
                    mi.type == pjmedia_type.PJMEDIA_TYPE_AUDIO &&
                        mi.status == pjsua_call_media_status.PJSUA_CALL_MEDIA_ACTIVE
                }
            } catch (_: Throwable) { false }

            if (!mediaActive) {
                return@runOnPjsipThreadAndWait "BUFFERED" to false
            }

            // Try RFC 2833 first, fall back to SIP-INFO
            try {
                call.dialDtmf(digit.toString())
                "RFC2833" to true
            } catch (_: Throwable) {
                try {
                    val prm = CallSendRequestParam().apply { method = "INFO" }
                    prm.txOption = SipTxOption().apply {
                        contentType = "application/dtmf-relay"
                        msgBody = "Signal=$digit\r\nDuration=160"
                    }
                    call.sendRequest(prm)
                    "SIP-INFO" to true
                } catch (e2: Throwable) {
                    "FAILED" to false
                }
            }
        } ?: ("NO_ENGINE" to false)
    }
}
