package com.ipdial.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.IBinder
import android.util.Log
import com.ipdial.MainActivity
import com.ipdial.data.model.AudioDeviceMode
import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallState
import com.ipdial.data.model.RegStatus
import com.ipdial.data.model.Transport
import com.ipdial.data.repository.AccountRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class SipService : Service() {

    companion object {
        @Volatile
        var isForegroundRunning: Boolean = false
            private set

        internal fun isIgnoringBatteryOptimizations(context: Context): Boolean {
            val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
                ?: return false
            return try {
                pm.isIgnoringBatteryOptimizations(context.packageName)
            } catch (_: Throwable) {
                false
            }
        }

        fun startIfAllowed(context: Context) {
            if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            if (SipKeepAliveScheduler.isExplicitlyStopped(context)) return
            val canStartFg = SipKeepAlivePolicy.canStartForegroundFromBackground(
                sdkInt = Build.VERSION.SDK_INT,
                isAppForeground = com.ipdial.AppState.isForeground,
                isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations(context),
                fromAllowlistedTrigger = false
            )
            if (canStartFg || isForegroundRunning) {
                start(context, delayStartForeground = false)
            } else {
                Log.d("SipService", "startIfAllowed: process in restricted background; relying on keep-alive alarms until foreground or battery exemption")
            }
        }

        fun startFromBackgroundTrigger(context: Context) {
            if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            if (SipKeepAliveScheduler.isExplicitlyStopped(context)) return
            val canStartFg = SipKeepAlivePolicy.canStartForegroundFromBackground(
                sdkInt = Build.VERSION.SDK_INT,
                isAppForeground = com.ipdial.AppState.isForeground,
                isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations(context),
                fromAllowlistedTrigger = true
            )
            start(context, delayStartForeground = !isForegroundRunning && !canStartFg)
        }

        fun start(context: Context, delayStartForeground: Boolean = false) {
            if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                Log.w("SipService", "Cannot start SIP service: RECORD_AUDIO permission not granted")
                return
            }
            SipKeepAliveScheduler.setExplicitlyStopped(context, false)
            val existing = activeInstance
            if (existing != null && isForegroundRunning && !delayStartForeground) {
                existing.isExplicitStop = false
                return
            }
            val intent = Intent(context, SipService::class.java).apply {
                action = ACTION_START
                if (delayStartForeground && !isForegroundRunning) {
                    putExtra("delayStartForeground", true)
                }
            }
            if (delayStartForeground && !isForegroundRunning) {
                try {
                    context.startService(intent)
                } catch (e: Exception) {
                    Log.e("SipService", "Unable to start delayed SIP service", e)
                }
            } else {
                try {
                    context.startForegroundService(intent)
                } catch (e: Exception) {
                    Log.e("SipService", "startForegroundService failed, trying regular startService", e)
                    try {
                        context.startService(intent)
                    } catch (fallbackError: Exception) {
                        Log.e("SipService", "Unable to start SIP service", fallbackError)
                    }
                }
            }
        }

        fun stopExplicitly(context: Context) {
            SipKeepAliveScheduler.setExplicitlyStopped(context, true)
            SipKeepAliveScheduler.sync(context, enabled = false)
            try {
                context.stopService(Intent(context, SipService::class.java))
            } catch (e: Exception) {
                Log.w("SipService", "stopExplicitly stopService warning: ${e.message}")
            }
        }

        fun pokeKeepAlive(context: Context, fromAllowlistedTrigger: Boolean = false) {
            if (SipKeepAliveScheduler.isExplicitlyStopped(context)) return
            if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            val delayFg = SipKeepAlivePolicy.shouldDelayForegroundStart(
                sdkInt = Build.VERSION.SDK_INT,
                isAppForeground = com.ipdial.AppState.isForeground,
                isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations(context),
                fromAllowlistedTrigger = fromAllowlistedTrigger,
                isServiceAlreadyForeground = isForegroundRunning
            )
            val intent = Intent(context, SipService::class.java).apply {
                action = ACTION_KEEPALIVE_TICK
                if (delayFg) {
                    putExtra("delayStartForeground", true)
                }
            }
            try {
                if (isForegroundRunning || delayFg) {
                    context.startService(intent)
                } else {
                    context.startForegroundService(intent)
                }
            } catch (e: Exception) {
                Log.d("SipService", "pokeKeepAlive FGS/service start fallback (${e.message}), trying direct service/refresh")
                try {
                    val fallbackIntent = Intent(context, SipService::class.java).apply {
                        action = ACTION_KEEPALIVE_TICK
                        if (!isForegroundRunning) putExtra("delayStartForeground", true)
                    }
                    context.startService(fallbackIntent)
                } catch (_: Exception) {
                    SipEngine.ensureKeepAliveRefresh("background alarm")
                }
            }
        }

        fun checkRegistration(context: Context) {
            if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            val intent = Intent(context, SipService::class.java).apply {
                action = ACTION_CHECK_REGISTRATION
            }
            try {
                context.startForegroundService(intent)
            } catch (e: Exception) {
                Log.d("SipService", "checkRegistration startForegroundService failed, trying startService: ${e.message}")
                try {
                    context.startService(intent)
                } catch (fallbackError: Exception) {
                    Log.d("SipService", "checkRegistration startService skipped: ${fallbackError.message}")
                }
            }
        }

        fun retryAccount(context: Context, accountId: String): Boolean {
            if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                return false
            }
            SipKeepAliveScheduler.setExplicitlyStopped(context, false)
            val intent = Intent(context, SipService::class.java).apply {
                action = ACTION_RETRY_ACCOUNT
                putExtra("accountId", accountId)
            }
            return try {
                if (!isForegroundRunning) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
                true
            } catch (e: Exception) {
                Log.d("SipService", "retryAccount startService failed, trying fallback: ${e.message}")
                try {
                    context.startService(intent)
                    true
                } catch (fallbackError: Exception) {
                    Log.d("SipService", "retryAccount fallback skipped: ${fallbackError.message}")
                    false
                }
            }
        }

        fun syncCallNotification(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
            if (!SipEngine.hasAnyLiveSipCall()) {
                try { nm?.cancel(NOTIF_ID_ONGOING_CALL) } catch (_: Throwable) {}
            }
            val intent = Intent(context, SipService::class.java).apply {
                action = "ACTION_SYNC_CALL_NOTIFICATION"
            }
            try {
                context.startService(intent)
            } catch (_: Throwable) {}
        }

        @Volatile private var activeInstance: SipService? = null
        @Volatile private var silencedCallId: Int = -1

        /**
         * Returns true when SipService is alive with clean transports and every enabled
         * account (excluding permanently auth-failed accounts) is registered, live in
         * PJSIP, and still within its transport/network refresh threshold.
         */
        internal fun areEnabledAccountsHealthyAndFresh(
            enabledAccounts: List<com.ipdial.data.model.SipAccount>,
            networkKind: SipRegistrationPolicy.NetworkKind,
            nowMs: Long = System.currentTimeMillis()
        ): Boolean {
            val instance = activeInstance ?: return false
            if (instance.transportDirty) return false
            if (enabledAccounts.isEmpty()) return true
            return enabledAccounts.all { acc ->
                if (acc.id in instance.authFailedAccounts) return@all true
                if (acc.regStatus != RegStatus.REGISTERED) return@all false
                if (!SipEngine.isAccountLive(acc.id)) return@all false
                val lastMs = instance.lastRegSuccessOrRefreshMs[acc.id] ?: 0L
                val thresholdMs = SipKeepAlivePolicy.computeRefreshThresholdMs(
                    networkKind = networkKind,
                    useTcpOrTls = acc.transport == Transport.TCP || acc.transport == Transport.TLS
                )
                !SipKeepAlivePolicy.shouldTriggerProactiveRefresh(lastMs, nowMs, thresholdMs)
            }
        }

        fun isRingerPlaying(): Boolean = activeInstance?.isRingerActiveInternal() == true

        fun silenceRinger(context: Context) {
            SipEngine.callSession.value
                ?.takeIf { CallVolumePolicy.isIncomingRinging(it) }
                ?.callId
                ?.let { silencedCallId = it }
            val instance = activeInstance
            if (instance != null) {
                instance.silenceRingerImmediate()
                return
            }
            val intent = Intent(context, SipService::class.java).apply {
                action = ACTION_SILENCE_RINGER
            }
            try {
                context.startService(intent)
            } catch (e: Exception) {
                Log.e("SipService", "Unable to silence ringer", e)
            }
        }
    }

    private val scopeExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e("SipService", "Uncaught coroutine exception in SipService: ${throwable.message}", throwable)
    }
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob() + scopeExceptionHandler)
    private var deferForegroundJob: kotlinx.coroutines.Job? = null
    private val engineReady = kotlinx.coroutines.CompletableDeferred<Unit>()
    @Volatile private var engineGeneration: Long = 0L
    private lateinit var audioManager: AudioManager
    private lateinit var repo: AccountRepository
    private lateinit var contactsRepo: com.ipdial.data.repository.ContactsRepository
    private val activeConfigs = java.util.concurrent.ConcurrentHashMap<String, com.ipdial.data.model.SipAccount>()
    private val registrationMutex = kotlinx.coroutines.sync.Mutex()
    private val retryAttempts = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val retryJobs = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()
    private val registeringSinceMs = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val lastRegSuccessOrRefreshMs = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private var isConnected = false
    private val networkConnectedFlow = kotlinx.coroutines.flow.MutableStateFlow(true)
    @Volatile private var lastNetworkKey: String? = null
    @Volatile private var lastTransportSignature: String? = null
    @Volatile private var transportDirty: Boolean = false
    @Volatile private var pendingNetworkKey: String? = null
    @Volatile private var firstPendingTriggerAtMs: Long = 0L
    @Volatile private var isExecutingNetworkRecovery: Boolean = false
    @Volatile private var hasQueuedNetworkTransition: Boolean = false
    @Volatile private var queuedNetworkRef: Network? = null
    @Volatile private var lastResumeWakeAttemptMs: Long = 0L
    private var networkChangeJob: kotlinx.coroutines.Job? = null
    private var offlineDebounceJob: kotlinx.coroutines.Job? = null
    private var defaultNetworkCallback: ConnectivityManager.NetworkCallback? = null
    private var wakeLockRenewalJob: kotlinx.coroutines.Job? = null
    @Volatile private var lastForegroundSignature: String? = null
    @Volatile private var lastForegroundMode: SipForegroundPolicy.ForegroundMode? = null
    @Volatile private var latestBalanceSummary: ServiceNotificationBalanceSummary? = null
    @Volatile private var latestRegistrationSummary: ServiceNotificationRegistrationSummary? = null

    @Volatile private var wasOfflineForCdrSync = false

    private fun setConnectedState(connected: Boolean) {
        val previouslyConnected = isConnected
        isConnected = connected
        networkConnectedFlow.value = connected
        if (!connected) {
            wasOfflineForCdrSync = true
        } else if (wasOfflineForCdrSync || !previouslyConnected) {
            val isTrueReconnect = wasOfflineForCdrSync
            wasOfflineForCdrSync = false
            scope.launch(Dispatchers.IO) {
                kotlinx.coroutines.delay(2_500L)
                OfflineMissedCallSyncManager.sync(applicationContext, isReconnect = isTrueReconnect)
            }
        }
    }
    @Volatile private var isExplicitStop = false
    @Volatile private var lastKeepAliveRefreshAtMs = 0L

    private lateinit var wakeLockManager: SipWakeLockManager
    private lateinit var ringtonePlayer: SipRingtonePlayer
    private lateinit var audioRouter: SipAudioRouter
    private lateinit var incomingCallHandler: SipIncomingCallHandler

    private var lastWasConfirmed = false
    private var lastWasHdAudio = false
    private var callStartTime = 0L
    @Volatile private var lastSession: com.ipdial.data.model.CallSession? = null
    private val autoRecordedCallIds = java.util.Collections.synchronizedSet(mutableSetOf<Int>())
    @Volatile private var activeRecordingOwnerCallId = -1
    private var vibratedForCallId = -1
    private val authFailedAccounts = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    private data class NetworkSnapshot(
        val transportSignature: String,
        val fullKey: String
    )

    private fun isPermanentAuthFailure(statusCode: Int) =
        SipRegistrationPolicy.isPermanentAuthFailure(statusCode)

    private fun isNetworkAvailable(cm: ConnectivityManager?): Boolean {
        if (cm == null) return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun buildNetworkSnapshot(
        cm: ConnectivityManager?,
        network: Network? = cm?.activeNetwork,
        capsOverride: android.net.NetworkCapabilities? = null,
        linkOverride: android.net.LinkProperties? = null
    ): NetworkSnapshot? {
        if (cm == null) return null
        val target = network ?: return null
        val caps = capsOverride ?: cm.getNetworkCapabilities(target) ?: return null
        if (!caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)) return null
        val link = linkOverride ?: cm.getLinkProperties(target)
        val validated = caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val transports = buildList {
            if (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) add("wifi")
            if (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)) add("cell")
            if (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)) add("vpn")
            if (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)) add("eth")
        }.joinToString(",")
        val addrs = link?.linkAddresses
            ?.mapNotNull { it.address?.hostAddress }
            ?.sorted()
            ?.joinToString(",")
            .orEmpty()
        val routes = link?.routes
            ?.mapNotNull { route ->
                val iface = route.`interface`.orEmpty()
                val dest = route.destination?.toString().orEmpty()
                if (iface.isEmpty() && dest.isEmpty()) null else "$iface:$dest"
            }
            ?.sorted()
            ?.joinToString(",")
            .orEmpty()
        val dns = link?.dnsServers
            ?.mapNotNull { it.hostAddress }
            ?.sorted()
            ?.joinToString(",")
            .orEmpty()
        val iface = link?.interfaceName.orEmpty()
        val nat64Prefix = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                link?.nat64Prefix?.toString().orEmpty()
            } catch (_: Throwable) {
                ""
            }
        } else {
            ""
        }
        val transportSignature = "${target.networkHandle}|t=$transports|i=$iface|a=$addrs|r=$routes|d=$dns|n=$nat64Prefix"
        val fullKey = "$transportSignature|v=$validated"
        return NetworkSnapshot(transportSignature = transportSignature, fullKey = fullKey)
    }

    private fun triggerCallConnectVibration() {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as android.os.VibratorManager
                vm.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as android.os.Vibrator
            }
            if (!vibrator.hasVibrator()) return
            val effect = android.os.VibrationEffect.createOneShot(150L, android.os.VibrationEffect.DEFAULT_AMPLITUDE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                vibrator.vibrate(
                    effect,
                    android.os.VibrationAttributes.createForUsage(android.os.VibrationAttributes.USAGE_COMMUNICATION_REQUEST)
                )
            } else {
                @Suppress("DEPRECATION")
                val attrs = android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                @Suppress("DEPRECATION")
                vibrator.vibrate(effect, attrs)
            }
        } catch (e: Throwable) {
            Log.w("SipService", "Call connect vibration failed: ${e.message}")
        }
    }

    private fun playInCallWaitingBeep() {
        scope.launch(Dispatchers.IO) {
            try {
                val tg = android.media.ToneGenerator(AudioManager.STREAM_VOICE_CALL, 70)
                tg.startTone(android.media.ToneGenerator.TONE_SUP_CALL_WAITING, 320)
                delay(420)
                tg.release()
            } catch (e: Throwable) {
                Log.w("SipService", "Call waiting tone failed: ${e.message}")
            }
        }
    }

    private fun isRingerActiveInternal(): Boolean =
        ::ringtonePlayer.isInitialized && ringtonePlayer.isRingingOrVibrating

    private fun silenceRingerImmediate() {
        SipEngine.callSession.value
            ?.takeIf { CallVolumePolicy.isIncomingRinging(it) }
            ?.callId
            ?.let { silencedCallId = it }
        if (::ringtonePlayer.isInitialized) {
            ringtonePlayer.stopRingtone()
        }
    }

    override fun onCreate() {
        super.onCreate()
        activeInstance = this

        // Must call startForeground() before anything else. The service is started
        // via startForegroundService(), and if we stopSelf() (e.g. missing mic
        // permission) or do any slow work before calling startForeground(), Android
        // kills the process with ForegroundServiceDidNotStartInTimeException once the
        // ~5s timeout elapses (onStartCommand may never even be dispatched).
        try {
            createNotificationChannels(this)
        } catch (e: Throwable) {
            Log.e("SipService", "Failed to create notification channels", e)
        }
        try {
            startServiceForeground()
        } catch (e: Throwable) {
            Log.e("SipService", "startServiceForeground threw", e)
        }

        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            Log.w("SipService", "Stopping SIP service because microphone permission is not granted")
            stopSelf()
            return
        }
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager

        repo = AccountRepository(applicationContext)
        contactsRepo = com.ipdial.data.repository.ContactsRepository(applicationContext)

        wakeLockManager = SipWakeLockManager(this)
        ringtonePlayer = SipRingtonePlayer(this, audioManager, repo) {
            silenceRingerImmediate()
        }
        audioRouter = SipAudioRouter(this, audioManager)
        SipEngine.audioRouter = audioRouter
        incomingCallHandler = SipIncomingCallHandler(this, scope, repo, contactsRepo, wakeLockManager)

        scope.launch(Dispatchers.IO) {
            try {
                TelecomHelper.registerPhoneAccount(applicationContext)
            } catch (e: Throwable) {
                Log.w("SipService", "Telecom phone account registration failed: ${e.message}")
            }
        }

        SipEngine.onIncomingCall = { session ->
            try {
                incomingCallHandler.handle(session)
            } catch (t: Throwable) {
                Log.e("SipService", "onIncomingCall handler error for callId=${session.callId}: ${t.message}", t)
            }
        }

        SipEngine.onCallWaitingReceived = { session ->
            try {
                incomingCallHandler.handleCallWaiting(session) {
                    syncForegroundNotificationAndType(SipEngine.callSession.value, force = true)
                }
                if (SipEngine.callSession.value?.state == CallState.CONFIRMED) {
                    playInCallWaitingBeep()
                }
                syncForegroundNotificationAndType(SipEngine.callSession.value, force = true)
            } catch (t: Throwable) {
                Log.e("SipService", "onCallWaitingReceived error for callId=${session.callId}: ${t.message}", t)
            }
        }

        SipEngine.onSipLegEnded = { endedLeg, disconnectCode, disconnectReason, connectedAtMs ->
            try {
                val duration = if (connectedAtMs > 0L) {
                    ((System.currentTimeMillis() - connectedAtMs) / 1000L).coerceAtLeast(0L)
                } else {
                    0L
                }
                val missed = connectedAtMs == 0L && endedLeg.direction == CallDirection.INCOMING
                val entry = com.ipdial.data.model.CallLogEntry(
                    id = endedLeg.callLogId,
                    accountId = endedLeg.accountId,
                    remoteUri = endedLeg.remoteUri,
                    remoteDisplayName = endedLeg.remoteDisplayName,
                    direction = endedLeg.direction,
                    timestampMs = endedLeg.startedAtMs,
                    durationSeconds = duration,
                    missed = missed,
                    disconnectCode = disconnectCode,
                    disconnectReason = disconnectReason,
                    isHdAudio = CallAudioQualityHelper.isSessionHdAudio(endedLeg)
                )
                scope.launch(Dispatchers.IO) {
                    val resolvedCaller = if (missed) {
                        runCatching {
                            CallerNameResolver.resolveForNotification(
                                context = applicationContext,
                                remoteUri = endedLeg.remoteUri,
                                existingName = endedLeg.remoteDisplayName,
                                allowNetworkTrueName = true
                            )
                        }.getOrNull()
                    } else {
                        null
                    }
                    val entryToSave = if (resolvedCaller != null && resolvedCaller.hasResolvedName) {
                        entry.copy(remoteDisplayName = resolvedCaller.name)
                    } else {
                        entry
                    }
                    try {
                        com.ipdial.data.repository.CallLogRepository.getInstance(applicationContext).insert(entryToSave)
                    } catch (t: Throwable) {
                        Log.w("SipService", "Failed to save ended SIP leg call log: ${t.message}")
                    }
                    if (missed) {
                        val dialNumber = resolvedCaller?.dialNumber?.ifBlank { null }
                            ?: resolveMissedCallDialNumber(endedLeg.remoteUri, endedLeg.remoteDisplayName)
                        val resolvedName = resolvedCaller?.name?.ifBlank { endedLeg.remoteDisplayName }
                            ?: endedLeg.remoteDisplayName
                        com.ipdial.data.repository.SystemCallLogRepository.insertMissedCall(
                            context = applicationContext,
                            rawNumber = dialNumber,
                            contactName = resolvedName,
                            timestampMs = endedLeg.startedAtMs
                        )
                        showMissedCallNotification(
                            context = this@SipService,
                            callerName = resolvedName,
                            remoteUri = endedLeg.remoteUri,
                            isTrueName = resolvedCaller?.isTrueName == true
                        )
                    }
                }
                syncForegroundNotificationAndType(SipEngine.callSession.value, force = true)
            } catch (t: Throwable) {
                Log.e("SipService", "onSipLegEnded error for callId=${endedLeg.callId}: ${t.message}", t)
            }
        }

        SipEngine.onOutgoingCallStarted = { session ->
            try {
                CallPresentationTracker.onCallStarted(session, com.ipdial.AppState.isMainActivityActive)
                // Keep the final-state observer's fallback populated even if a very
                // fast failure conflates CALLING before its collector runs.
                lastSession = session
                lastWasHdAudio = CallAudioQualityHelper.isSessionHdAudio(session)
                val entry = com.ipdial.data.model.CallLogEntry(
                    id = session.callLogId,
                    accountId = session.accountId,
                    remoteUri = session.remoteUri,
                    remoteDisplayName = session.remoteDisplayName,
                    direction = CallDirection.OUTGOING,
                    timestampMs = session.startedAtMs
                )
                scope.launch(Dispatchers.IO) {
                    try {
                        dismissMissedCallNotificationsForNumber(applicationContext, session.remoteUri)
                        com.ipdial.data.repository.CallLogRepository.getInstance(applicationContext).insert(entry)
                    } catch (e: Throwable) {
                        Log.w("SipService", "Failed to persist outgoing call log: ${e.message}")
                    }
                }
            } catch (e: Throwable) {
                Log.w("SipService", "onOutgoingCallStarted handler failed: ${e.message}")
            }
        }

        SipEngine.onCallDisconnected = { callId ->
            try {
                Log.d("SipService", "onCallDisconnected: callId=$callId — stopping ringtone/vibration and dismissing incoming UI")
                SipEngine.setDndActive(false)
                ringtonePlayer.stopRingtone()
                cancelSipIncomingNotification(this)
            } catch (t: Throwable) {
                Log.e("SipService", "onCallDisconnected error for callId=$callId: ${t.message}", t)
            }

            // Removed the force-null of SipEngine._callSession here: SipCallDelegate
            // owns session teardown via scheduleSessionNull(), which keeps the session
            // alive briefly (2s for 486/487 busy) so the busy tone plays before the
            // screen closes. Force-nulling here raced that delay and cut it to zero.
        }

        // Start collecting registration events BEFORE PJSIP initialization or account creation
        // so early 200 OK / error callbacks from SipEngine are never dropped on a replay=0 SharedFlow.
        observeRegistrationEvents()

        // Build contact lookup index independently so slow contact scans never delay SIP registration.
        scope.launch(Dispatchers.IO) {
            try {
                contactsRepo.buildNumberIndex()
                Log.d("SipService", "Contact number index built")
            } catch (e: Exception) {
                Log.e("SipService", "Failed to build contact number index", e)
            }
        }

        scope.launch {
            try {
                engineGeneration = SipEngine.initAndAwait(applicationContext)
                try {
                    val server = repo.turnServer.first()
                    val user = repo.turnUsername.first()
                    val pass = repo.turnPassword.first()
                    val tp = repo.turnTransport.first()
                    SipEngine.updateGlobalNatSettings(
                        server.ifBlank { null },
                        user.ifBlank { null },
                        pass,
                        tp
                    )
                } catch (e: Throwable) {
                    Log.w("SipService", "Initial NAT sync skipped: ${e.message}")
                }
                // Synchronously reconcile initial accounts before registering network callbacks and
                // completing engineReady so initial account setup cannot race immediate callback churn.
                try {
                    val initialAccounts = repo.accounts.first()
                    reconcileAccountsFromList(initialAccounts)
                } catch (e: Throwable) {
                    Log.w("SipService", "Initial account reconcile warning: ${e.message}")
                }
                lastKeepAliveRefreshAtMs = System.currentTimeMillis()
                registerDefaultNetworkCallback()
                registerAccountsFromDataStore()
            } finally {
                engineReady.complete(Unit)
            }
        }

        observeCallState()
        observeBalancesForNotification()
        RecordingAnnouncementManager.prepareAsync(applicationContext)
        scope.launch {
            repo.recordingAnnouncementEnabled.collect { enabled ->
                SipEngine.recordingAnnouncementEnabled = enabled
            }
        }

        scope.launch {
            SipEngine.callSession.collectLatest { session ->
                if (session == null && lastForegroundMode != SipForegroundPolicy.ForegroundMode.ACTIVE_CALL) {
                    return@collectLatest
                }
                while (SipEngine.callSession.value != null ||
                    lastForegroundMode == SipForegroundPolicy.ForegroundMode.ACTIVE_CALL
                ) {
                    delay(10_000)
                    try {
                        SipEngine.nullSessionIfStale()
                        if (SipEngine.callSession.value == null &&
                            lastForegroundMode == SipForegroundPolicy.ForegroundMode.ACTIVE_CALL
                        ) {
                            cancelSipIncomingNotification(this@SipService)
                            syncForegroundNotificationAndType(null, force = true)
                            break
                        }
                    } catch (_: Throwable) {}
                }
            }
        }
    }

    private data class OperatorBalanceSnapshots(
        val myBlSession: com.ipdial.data.mybl.MyBlSession,
        val gpLines: List<com.ipdial.data.gp.GpLineAccount>,
        val robiLines: List<com.ipdial.data.robi.RobiLineAccount>,
        val cirkleLines: List<com.ipdial.data.cirkle.CirkleLineAccount>,
        val teletalkLines: List<com.ipdial.data.teletalk.TeletalkLineAccount>
    )

    private fun observeBalancesForNotification() {
        scope.launch(Dispatchers.IO) {
            val sipBalancesFlow = combine(
                repo.accounts,
                SipEngine.sipDetectedBalances,
                repo.sipBalanceCache
            ) { accounts, detected, cached ->
                Triple(accounts, detected, cached)
            }
            val operatorLinesFlow = combine(
                repo.myBlSession,
                repo.gpLines,
                repo.robiLines,
                repo.cirkleLines,
                repo.teletalkLines
            ) { bl, gp, robi, cirkle, tt ->
                OperatorBalanceSnapshots(bl, gp, robi, cirkle, tt)
            }
            combine(
                sipBalancesFlow,
                operatorLinesFlow,
                repo.headerBalanceSelections,
                repo.headerBalanceCustomized,
                networkConnectedFlow
            ) { sipTriple, operators, selections, customized, online ->
                sipTriple.second.forEach { (accountId, parsed) ->
                    if (sipTriple.third[accountId] != parsed.displayText) {
                        repo.saveSipBalanceCache(accountId, parsed.displayText)
                    }
                }
                val balanceSummary = buildServiceNotificationBalanceSummary(
                    accounts = sipTriple.first,
                    detectedSipBalances = sipTriple.second,
                    cachedSipBalances = sipTriple.third,
                    myBlSession = operators.myBlSession,
                    gpLines = operators.gpLines,
                    robiLines = operators.robiLines,
                    cirkleLines = operators.cirkleLines,
                    teletalkLines = operators.teletalkLines,
                    selectedKeys = selections,
                    isCustomized = customized,
                    isConnected = online
                )
                val registrationSummary = buildServiceNotificationRegistrationSummary(
                    accounts = sipTriple.first,
                    isConnected = online
                )
                balanceSummary to registrationSummary
            }
                .distinctUntilChanged()
                .collect { (balanceSummary, registrationSummary) ->
                    latestBalanceSummary = balanceSummary
                    latestRegistrationSummary = registrationSummary
                    syncForegroundNotificationAndType(SipEngine.callSession.value)
                }
        }
    }

    private fun registerDefaultNetworkCallback() {
        val connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val initialNet = connectivityManager.activeNetwork
        val initiallyConnected = isNetworkAvailable(connectivityManager)
        setConnectedState(initiallyConnected)
        val initialSnap = if (initiallyConnected) buildNetworkSnapshot(connectivityManager, initialNet) else null
        lastNetworkKey = initialSnap?.fullKey
        lastTransportSignature = initialSnap?.transportSignature
        transportDirty = false
        if (!initiallyConnected) {
            scope.launch(Dispatchers.IO) {
                repo.accounts.first().filter { it.isEnabled }.forEach {
                    repo.updateRegStatus(it.id, RegStatus.ERROR, "Offline (no internet)")
                }
            }
        }

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                Log.d("SipService", "onAvailable default network: $network")
                scheduleNetworkRecovery(connectivityManager, network)
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: android.net.NetworkCapabilities
            ) {
                scheduleNetworkRecovery(connectivityManager, network, capsOverride = networkCapabilities)
            }

            override fun onLinkPropertiesChanged(
                network: Network,
                linkProperties: android.net.LinkProperties
            ) {
                scheduleNetworkRecovery(connectivityManager, network, linkOverride = linkProperties)
            }

            override fun onLost(network: Network) {
                Log.d("SipService", "onLost default network: $network")
                val stillConnected = isNetworkAvailable(connectivityManager)
                if (!stillConnected) {
                    hasQueuedNetworkTransition = false
                    queuedNetworkRef = null
                    if (!isExecutingNetworkRecovery) {
                        networkChangeJob?.cancel()
                    }
                    pendingNetworkKey = null
                    firstPendingTriggerAtMs = 0L
                    // Keep lastTransportSignature intact and mark transports dirty immediately so
                    // even a fast Wi-Fi <-> SIM handover still rebuilds dead sockets on arrival.
                    transportDirty = true
                    offlineDebounceJob?.cancel()
                    offlineDebounceJob = scope.launch(Dispatchers.IO) {
                        delay(SipRegistrationPolicy.OFFLINE_DEBOUNCE_MS)
                        if (isNetworkAvailable(connectivityManager)) {
                            scheduleNetworkRecovery(connectivityManager, connectivityManager.activeNetwork)
                            return@launch
                        }
                        setConnectedState(false)
                        lastNetworkKey = null
                        retryAttempts.clear()
                        retryJobs.values.forEach { it.cancel() }
                        retryJobs.clear()
                        registeringSinceMs.clear()
                        val freshAccounts = repo.accounts.first()
                        freshAccounts.filter { it.isEnabled }.forEach {
                            if (it.regStatus != RegStatus.ERROR || it.regStatusText != "Offline (no internet)") {
                                repo.updateRegStatus(it.id, RegStatus.ERROR, "Offline (no internet)")
                            }
                        }
                        syncKeepAliveScheduleFromState()
                    }
                } else {
                    offlineDebounceJob?.cancel()
                    offlineDebounceJob = null
                    scheduleNetworkRecovery(connectivityManager, connectivityManager.activeNetwork)
                }
            }
        }
        defaultNetworkCallback = callback

        try {
            connectivityManager.registerDefaultNetworkCallback(callback)
        } catch (e: Exception) {
            Log.e("SipService", "Failed to register default network callback", e)
        }
    }

    private fun scheduleNetworkRecovery(
        cm: ConnectivityManager,
        network: Network?,
        capsOverride: android.net.NetworkCapabilities? = null,
        linkOverride: android.net.LinkProperties? = null
    ) {
        val targetForInstant = cm.activeNetwork ?: network
        if (targetForInstant != null && isNetworkAvailable(cm)) {
            offlineDebounceJob?.cancel()
            offlineDebounceJob = null
        }
        if (isExecutingNetworkRecovery) {
            // Never cancel an in-flight PJSIP reconnect/recovery mid-execution; queue one
            // follow-up pass so late 464XLAT IPv4 or DNS updates still apply cleanly afterward.
            hasQueuedNetworkTransition = true
            queuedNetworkRef = targetForInstant
            return
        }
        val instantSnap = buildNetworkSnapshot(
            cm,
            targetForInstant,
            capsOverride = if (targetForInstant == network) capsOverride else null,
            linkOverride = if (targetForInstant == network) linkOverride else null
        )
        val nowMs = System.currentTimeMillis()
        if (networkChangeJob?.isActive == true) {
            // Do not cancel & restart the debounce timer on noisy LTE/5G signal or bandwidth updates
            // whose network snapshot key is unchanged, nor starve beyond 1500ms if updates keep arriving.
            if (instantSnap?.fullKey == pendingNetworkKey ||
                (firstPendingTriggerAtMs > 0L && nowMs - firstPendingTriggerAtMs >= 1_500L)
            ) {
                if (instantSnap?.fullKey != pendingNetworkKey) {
                    hasQueuedNetworkTransition = true
                    queuedNetworkRef = targetForInstant
                }
                return
            }
            networkChangeJob?.cancel()
        } else {
            firstPendingTriggerAtMs = nowMs
        }
        pendingNetworkKey = instantSnap?.fullKey
        networkChangeJob = scope.launch(Dispatchers.IO) {
            delay(SipRegistrationPolicy.NETWORK_CHANGE_DEBOUNCE_MS)
            firstPendingTriggerAtMs = 0L
            pendingNetworkKey = null
            isExecutingNetworkRecovery = true
            var shouldReRunQueued = false
            try {
                val activeNet = cm.activeNetwork ?: network
                val online = isNetworkAvailable(cm)
                setConnectedState(online)
                if (!online || activeNet == null) return@launch

                // Evaluate the fresh network snapshot BEFORE pre-warming DNS so noisy LTE/5G
                // capability/validation callbacks on healthy registered accounts never spawn
                // redundant UDP SRV/A/AAAA queries.
                val nextSnap = buildNetworkSnapshot(cm, activeNet)
                val preCheckAccounts = runCatching { repo.accounts.first() }.getOrDefault(emptyList())
                val preCheckEnabled = preCheckAccounts.filter { it.isEnabled }
                val preCheckNow = System.currentTimeMillis()
                val preCheckMissing = preCheckEnabled.any { account ->
                    SipRegistrationPolicy.needsNetworkRecovery(
                        regStatus = account.regStatus,
                        isLiveInEngine = SipEngine.isAccountLive(account.id),
                        isAuthFailed = account.id in authFailedAccounts,
                        registeringSinceMs = registeringSinceMs[account.id],
                        nowMs = preCheckNow
                    )
                }
                val preDecision = SipRegistrationPolicy.evaluateNetworkTransition(
                    lastTransportSignature = lastTransportSignature,
                    lastFullKey = lastNetworkKey,
                    nextTransportSignature = nextSnap?.transportSignature,
                    nextFullKey = nextSnap?.fullKey,
                    isOnline = online,
                    hasUnregisteredOrMissingAccount = preCheckMissing,
                    hasPendingTransportDirty = transportDirty
                )
                if (preDecision.shouldRecover && preCheckEnabled.isNotEmpty()) {
                    // Pre-warm DNS outside registrationMutex/PjsipThread so bionic getaddrinfo()
                    // does not block PjsipThread across Wi-Fi <-> Mobile Data handovers.
                    SipEngine.prewarmDnsHosts(preCheckEnabled, context = applicationContext, network = activeNet)
                } else if (!preDecision.shouldRecover) {
                    val hasActiveCall = SipEngine.callSession.value != null &&
                        SipEngine.callSession.value?.state != CallState.DISCONNECTED
                    lastNetworkKey = nextSnap?.fullKey
                    if (nextSnap != null && !hasActiveCall) {
                        lastTransportSignature = nextSnap.transportSignature
                        transportDirty = false
                    }
                    return@launch
                }

                val postWarmSnap = buildNetworkSnapshot(cm, activeNet) ?: nextSnap

                registrationMutex.withLock {
                    val freshAccounts = repo.accounts.first()
                    val enabledAccounts = freshAccounts.filter { it.isEnabled }
                    if (enabledAccounts.isEmpty()) {
                        lastNetworkKey = postWarmSnap?.fullKey
                        if (postWarmSnap != null) {
                            lastTransportSignature = postWarmSnap.transportSignature
                            transportDirty = false
                        }
                        return@withLock
                    }

                    val now = System.currentTimeMillis()
                    val hasUnregisteredOrMissing = enabledAccounts.any { account ->
                        SipRegistrationPolicy.needsNetworkRecovery(
                            regStatus = account.regStatus,
                            isLiveInEngine = SipEngine.isAccountLive(account.id),
                            isAuthFailed = account.id in authFailedAccounts,
                            registeringSinceMs = registeringSinceMs[account.id],
                            nowMs = now
                        )
                    }
                    val prevKey = lastNetworkKey
                    val decision = SipRegistrationPolicy.evaluateNetworkTransition(
                        lastTransportSignature = lastTransportSignature,
                        lastFullKey = prevKey,
                        nextTransportSignature = postWarmSnap?.transportSignature,
                        nextFullKey = postWarmSnap?.fullKey,
                        isOnline = online,
                        hasUnregisteredOrMissingAccount = hasUnregisteredOrMissing,
                        hasPendingTransportDirty = transportDirty
                    )
                    lastNetworkKey = postWarmSnap?.fullKey

                    val hasActiveCall = SipEngine.callSession.value != null &&
                        SipEngine.callSession.value?.state != CallState.DISCONNECTED

                    if (!decision.shouldRecover) {
                        if (postWarmSnap != null && !hasActiveCall) {
                            lastTransportSignature = postWarmSnap.transportSignature
                            transportDirty = false
                        }
                        return@withLock
                    }

                    if (decision.shouldRebuildTransports || prevKey == null) {
                        // Reset auth-failed & backoff counters when actually switching networks
                        // or coming back online so accounts get a fresh start.
                        authFailedAccounts.clear()
                        retryAttempts.clear()
                        retryJobs.values.forEach { it.cancel() }
                        retryJobs.clear()
                    }

                    Log.d(
                        "SipService",
                        "Network recovery triggered (prevSig=$lastTransportSignature, nextSig=${nextSnap?.transportSignature}, rebuild=${decision.shouldRebuildTransports}, dirty=$transportDirty, missingOrUnreg=$hasUnregisteredOrMissing)"
                    )
                    wakeLockManager.acquireRegistrationWakeLock()

                    if (hasActiveCall) {
                        if (SipForegroundPolicy.shouldHandleNetworkChangeDuringActiveCall(decision.shouldRebuildTransports)) {
                            Log.d("SipService", "Active call during network/IP change — re-registering and re-bridging call media")
                            transportDirty = true
                            enabledAccounts
                                .filter { it.id !in authFailedAccounts }
                                .forEach { account ->
                                    registeringSinceMs[account.id] = now
                                    repo.updateRegStatus(account.id, RegStatus.REGISTERING, "Registering...")
                                }
                            SipEngine.handleIpChange(reconnectCallAudio = true)
                        } else {
                            enabledAccounts.forEach { account ->
                                val needsRecovery = SipRegistrationPolicy.needsNetworkRecovery(
                                    regStatus = account.regStatus,
                                    isLiveInEngine = SipEngine.isAccountLive(account.id),
                                    isAuthFailed = account.id in authFailedAccounts,
                                    registeringSinceMs = registeringSinceMs[account.id],
                                    nowMs = now
                                )
                                if (needsRecovery) {
                                    registeringSinceMs[account.id] = now
                                    activeConfigs[account.id] = account
                                    repo.updateRegStatus(account.id, RegStatus.REGISTERING, "Registering...")
                                    SipEngine.addAccount(account, forceRecreate = !SipEngine.isAccountLive(account.id))
                                }
                            }
                        }
                    } else if (decision.shouldRebuildTransports) {
                        val recoverable = enabledAccounts.filter { it.id !in authFailedAccounts }
                        recoverable.forEach { account ->
                            registeringSinceMs[account.id] = now
                            activeConfigs[account.id] = account
                            repo.updateRegStatus(account.id, RegStatus.REGISTERING, "Registering...")
                        }
                        val reconnected = SipEngine.reconnectOnNetworkChange(
                            network = activeNet,
                            context = applicationContext,
                            skipAccountIds = authFailedAccounts.toSet()
                        )
                        if (reconnected) {
                            if (nextSnap != null) {
                                lastTransportSignature = nextSnap.transportSignature
                                transportDirty = false
                            }
                            recoverable.forEach { account ->
                                activeConfigs[account.id] = account
                                if (!SipEngine.isAccountLive(account.id)) {
                                    SipEngine.addAccount(account)
                                }
                            }
                        } else {
                            transportDirty = true
                            recoverable.forEach { account ->
                                registeringSinceMs.remove(account.id)
                                repo.updateRegStatus(account.id, RegStatus.ERROR, "Retrying SIP registration...")
                                if (retryJobs[account.id]?.isActive != true) {
                                    scheduleRetryForAccount(
                                        accountId = account.id,
                                        effectiveStatus = RegStatus.ERROR,
                                        statusCode = 0,
                                        reason = "Retrying SIP registration...",
                                        regLastErr = 0,
                                        cm = cm
                                    )
                                }
                            }
                        }
                    } else {
                        if (nextSnap != null) {
                            lastTransportSignature = nextSnap.transportSignature
                            transportDirty = false
                        }
                        enabledAccounts.forEach { account ->
                            val needsRecovery = SipRegistrationPolicy.needsNetworkRecovery(
                                regStatus = account.regStatus,
                                isLiveInEngine = SipEngine.isAccountLive(account.id),
                                isAuthFailed = account.id in authFailedAccounts,
                                registeringSinceMs = registeringSinceMs[account.id],
                                nowMs = now
                            )
                            val backoffActive = retryJobs[account.id]?.isActive == true
                            if (needsRecovery && !backoffActive) {
                                registeringSinceMs[account.id] = now
                                activeConfigs[account.id] = account
                                repo.updateRegStatus(account.id, RegStatus.REGISTERING, "Registering...")
                                val added = SipEngine.addAccount(
                                    account,
                                    forceRecreate = !SipEngine.isAccountLive(account.id) || account.regStatus == RegStatus.ERROR
                                )
                                if (!added) {
                                    registeringSinceMs.remove(account.id)
                                    repo.updateRegStatus(account.id, RegStatus.ERROR, "Retrying SIP registration...")
                                    if (retryJobs[account.id]?.isActive != true) {
                                        scheduleRetryForAccount(
                                            accountId = account.id,
                                            effectiveStatus = RegStatus.ERROR,
                                            statusCode = 0,
                                            reason = "Retrying SIP registration...",
                                            regLastErr = 0,
                                            cm = cm
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                val latestSnap = buildNetworkSnapshot(cm, cm.activeNetwork)
                val queued = hasQueuedNetworkTransition
                hasQueuedNetworkTransition = false
                val targetQueuedNet = queuedNetworkRef ?: cm.activeNetwork
                queuedNetworkRef = null
                shouldReRunQueued = (queued || (latestSnap != null && lastTransportSignature != null && latestSnap.transportSignature != lastTransportSignature)) &&
                    isNetworkAvailable(cm)
                if (shouldReRunQueued) {
                    Log.d("SipService", "Follow-up network transition detected during recovery — re-scheduling")
                    queuedNetworkRef = targetQueuedNet
                }
            } finally {
                isExecutingNetworkRecovery = false
            }
            if (shouldReRunQueued) {
                val target = queuedNetworkRef ?: cm.activeNetwork
                queuedNetworkRef = null
                scheduleNetworkRecovery(cm, target)
            }
        }
    }

    private fun hasCoreServiceDependencies(): Boolean =
        ::audioManager.isInitialized &&
            ::repo.isInitialized &&
            ::wakeLockManager.isInitialized &&
            ::ringtonePlayer.isInitialized &&
            ::audioRouter.isInitialized

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!hasCoreServiceDependencies() ||
            checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            Log.w("SipService", "onStartCommand stopped safely: missing RECORD_AUDIO or uninitialized service dependencies")
            startServiceForeground()
            stopSelf()
            return START_NOT_STICKY
        }
        val requestedDelayFg = intent?.getBooleanExtra("delayStartForeground", false) ?: false
        val delayFg = requestedDelayFg &&
            lastForegroundMode == null &&
            !com.ipdial.AppState.isForeground &&
            !isIgnoringBatteryOptimizations(this)

        if (delayFg) {
            Log.d("SipService", "onStartCommand with delayStartForeground — deferring FGS promotion")
            deferForegroundJob?.cancel()
            deferForegroundJob = scope.launch {
                while (true) {
                    if (lastForegroundMode != null) break
                    if (com.ipdial.AppState.isForeground || isIgnoringBatteryOptimizations(this@SipService)) {
                        Log.d("SipService", "App/battery exemption active — promoting SipService to FGS")
                        startServiceForeground()
                        break
                    }
                    delay(500)
                }
            }
        } else {
            deferForegroundJob?.cancel()
            deferForegroundJob = null
            startServiceForeground()
        }

        when (intent?.action) {
            ACTION_ANSWER -> {
                val callId = intent.getIntExtra("callId", -1)
                if (SipEngine.callSession.value == null && com.ipdial.service.sim.SimCallManager.hasActiveCall()) {
                    com.ipdial.service.sim.SimCallManager.answerCall()
                } else {
                    SipEngine.callSession.value?.let { current ->
                        syncForegroundNotificationAndType(current.copy(state = CallState.CONNECTING))
                    }
                    SipEngine.answerCall(callId)
                    audioRouter.routeAudioToEarpiece()
                }
                cancelIncomingNotification(this)
                val liveSession = SipEngine.callSession.value ?: com.ipdial.service.sim.SimCallManager.callSession.value
                if (liveSession != null) {
                    IncomingCallPresentationHelper.launchActiveCallUi(
                        context = this,
                        session = liveSession
                    )
                } else {
                    IncomingCallPresentationHelper.launchCallActivity(
                        context = this,
                        callId = callId,
                        isIncomingRinging = false
                    )
                }
            }
            ACTION_DECLINE -> {
                val callId = intent.getIntExtra("callId", -1)
                if (SipEngine.callSession.value == null && com.ipdial.service.sim.SimCallManager.hasActiveCall()) {
                    com.ipdial.service.sim.SimCallManager.hangup()
                } else {
                    val session = SipEngine.callSession.value
                    val cause = CallHangupResolver.resolveDisconnectCause(session)
                    SipEngine.hangupCall(callId)
                    SipConnectionService.disconnectCall(callId, cause)
                    scheduleFallbackSipNotificationReset()
                }
                cancelIncomingNotification(this)
                syncForegroundNotificationAndType(null, force = true)
            }
            "ACTION_STOP_BANNER" -> {
                cancelIncomingNotification(this)
                syncForegroundNotificationAndType(SipEngine.callSession.value, force = true)
            }
            "ACTION_SYNC_CALL_NOTIFICATION" -> {
                syncForegroundNotificationAndType(SipEngine.callSession.value, force = true)
            }
            ACTION_SILENCE_RINGER -> {
                Log.d("SipService", "ACTION_SILENCE_RINGER: silencing ringtone and vibration")
                silenceRingerImmediate()
                com.ipdial.service.sim.SimCallManager.silenceRinger(this)
                MockIncomingCallManager.silenceRinger()
            }
            ACTION_SET_AUDIO_DEVICE -> {
                val mode = intent.getStringExtra("mode") ?: AudioDeviceMode.EARPIECE.name
                Log.d("SipService", "ACTION_SET_AUDIO_DEVICE: $mode")
                when (mode) {
                    AudioDeviceMode.EARPIECE.name -> audioRouter.routeAudioToEarpiece()
                    AudioDeviceMode.SPEAKER.name -> audioRouter.routeAudioToSpeaker(true)
                    AudioDeviceMode.BLUETOOTH.name -> audioRouter.routeAudioToBluetooth()
                }
            }
            ACTION_HANGUP -> {
                val callId = intent.getIntExtra("callId", -1)
                if (SipEngine.callSession.value == null && com.ipdial.service.sim.SimCallManager.hasActiveCall()) {
                    com.ipdial.service.sim.SimCallManager.hangup()
                    cancelIncomingNotification(this)
                } else {
                    val session = SipEngine.callSession.value
                    val conf = SipEngine.sipConferenceState.value
                    if (callId < 0 && conf.isInConference) {
                        SipEngine.hangupConferenceOrAll()
                    } else {
                        val id = if (callId >= 0) callId else session?.callId ?: -1
                        val cause = CallHangupResolver.resolveDisconnectCause(session)
                        SipEngine.hangupCall(id)
                        if (id != -1) {
                            SipConnectionService.disconnectCall(id, cause)
                        }
                    }
                    if (!SipEngine.hasAnyLiveSipCall() && SipEngine.callMap.isEmpty()) {
                        SipEngine.forceClearCallSession()
                        cancelSipIncomingNotification(this)
                        syncForegroundNotificationAndType(null, force = true)
                    } else {
                        scheduleFallbackSipNotificationReset()
                    }
                }
            }
            ACTION_START -> {
                isExplicitStop = false
                SipKeepAliveScheduler.setExplicitlyStopped(this, false)
            }
            ACTION_KEEPALIVE_TICK -> {
                if (::wakeLockManager.isInitialized) {
                    wakeLockManager.acquireRegistrationWakeLock(timeoutMs = 10_000L)
                }
                scope.launch(Dispatchers.IO) {
                    try {
                        engineReady.await()
                        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                        val networkKind = SipKeepAliveScheduler.detectNetworkKind(cm)
                        val online = networkKind != SipRegistrationPolicy.NetworkKind.OFFLINE
                        setConnectedState(online)
                        if (online) {
                            val now = System.currentTimeMillis()
                            val dueIds = repo.accounts.first()
                                .filter { acc ->
                                    if (!acc.isEnabled || acc.regStatus != RegStatus.REGISTERED || acc.id in authFailedAccounts) {
                                        return@filter false
                                    }
                                    val thresholdMs = SipKeepAlivePolicy.computeRefreshThresholdMs(
                                        networkKind = networkKind,
                                        useTcpOrTls = acc.transport == Transport.TCP || acc.transport == Transport.TLS
                                    )
                                    val lastAt = lastRegSuccessOrRefreshMs[acc.id] ?: 0L
                                    SipKeepAlivePolicy.shouldTriggerProactiveRefresh(lastAt, now, thresholdMs)
                                }
                                .map { it.id }
                                .toSet()
                            if (dueIds.isNotEmpty()) {
                                dueIds.forEach { lastRegSuccessOrRefreshMs[it] = now }
                                lastKeepAliveRefreshAtMs = now
                                SipEngine.ensureKeepAliveRefresh("doze keepalive", dueIds)
                            }
                            checkAndHealRegistrationsNow("doze keepalive")
                        }
                        syncKeepAliveScheduleFromState()
                    } finally {
                        if (::wakeLockManager.isInitialized && registeringSinceMs.isEmpty()) {
                            wakeLockManager.releaseRegistrationWakeLock()
                        }
                    }
                }
            }
            ACTION_CHECK_REGISTRATION -> {
                scope.launch(Dispatchers.IO) {
                    engineReady.await()
                    checkAndHealRegistrationsNow("resume check")
                    OfflineMissedCallSyncManager.sync(applicationContext, isReconnect = false)
                }
            }
            ACTION_RETRY_ACCOUNT -> {
                val targetAccountId = intent.getStringExtra("accountId")
                if (!targetAccountId.isNullOrBlank()) {
                    scope.launch(Dispatchers.IO) {
                        engineReady.await()
                        retrySingleAccountNow(targetAccountId)
                    }
                }
            }
            ACTION_STOP -> {
                isExplicitStop = true
                SipKeepAliveScheduler.setExplicitlyStopped(this, true)
                SipKeepAliveScheduler.sync(this, enabled = false)
                stopSelf()
            }
            ACTION_TEST_CALL -> {
                val number = intent.getStringExtra("number") ?: "123"
                scope.launch {
                    try {
                        val accountsList = repo.accounts.first()
                        val acc = accountsList.firstOrNull { it.isEnabled }
                        if (acc != null) {
                            Log.d("SipService", "Test calling $number with account ${acc.id}")

                            val finalUri = SipEngine.formatDialUri(number, acc)

                            Log.d("SipService", "Dialing URI: $finalUri")
                            Log.d("SipService", "Test call codec: ${acc.codec}")

                            SipEngine.makeCall(acc.id, finalUri)
                            withContext(Dispatchers.Main) {
                                android.widget.Toast.makeText(
                                    applicationContext,
                                    "Test call using ${acc.codec?.name ?: "default"}",
                                    android.widget.Toast.LENGTH_SHORT
                                ).show()
                            }
                        } else {
                            Log.e("SipService", "Test call failed: No enabled account")
                        }
                    } catch (e: Exception) {
                        Log.e("SipService", "Test call failed with exception", e)
                    }
                }
            }
        }
        return START_STICKY
    }

    private fun observeRegistrationEvents() {
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            SipEngine.registrationEvents.collect { event ->
                handleRegistrationEvent(event)
            }
        }
        scope.launch {
            var lastDisconnectHandleMs = 0L
            SipEngine.transportDisconnectedEvents.collect { reason ->
                val now = System.currentTimeMillis()
                if (now - lastDisconnectHandleMs < 1_000L) return@collect
                lastDisconnectHandleMs = now
                if (!SipEngine.hasActiveCalls()) {
                    Log.w("SipService", "Unexpected PJSIP transport disconnect ($reason) — marking transports dirty and healing")
                    transportDirty = true
                    checkAndHealRegistrationsNow("transport disconnected")
                } else {
                    transportDirty = true
                }
            }
        }
    }

    private suspend fun handleRegistrationEvent(event: com.ipdial.data.model.RegistrationEvent) {
        val (accountId, status, statusCode, reason, regLastErr) = event
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val hasNet = isNetworkAvailable(cm)
        setConnectedState(hasNet)

        val effectiveStatus = if (!hasNet && status != RegStatus.UNREGISTERED) {
            RegStatus.ERROR
        } else {
            status
        }
        val statusText = when (effectiveStatus) {
            RegStatus.REGISTERED -> "Registered (200 OK)"
            RegStatus.REGISTERING -> "Registering..."
            RegStatus.ERROR -> when {
                !hasNet -> "Offline (no internet)"
                statusCode > 0 && reason.isNotBlank() -> "Error ($statusCode): $reason"
                statusCode > 0 -> "Error ($statusCode)"
                reason.isNotBlank() -> reason
                else -> "Error / Offline"
            }
            else -> "Unregistered"
        }
        repo.updateRegStatus(accountId, effectiveStatus, statusText)

        // Clear any existing pending retry for this account on every real state transition,
        // unless this event itself is the synthetic REGISTERING emitted when our retry fires.
        if (effectiveStatus != RegStatus.REGISTERING) {
            retryJobs.remove(accountId)?.cancel()
        }

        when {
            effectiveStatus == RegStatus.REGISTERED -> {
                val cameOnline = lastRegSuccessOrRefreshMs[accountId] == null
                retryAttempts.remove(accountId)
                SipEngine.setAccountRetryAttempt(accountId, 0)
                registeringSinceMs.remove(accountId)
                lastRegSuccessOrRefreshMs[accountId] = System.currentTimeMillis()
                if (authFailedAccounts.remove(accountId)) {
                    Log.i("SipService", "Account $accountId re-registered, removed from auth-failed watchlist")
                }
                if (cameOnline) {
                    OfflineMissedCallSyncManager.syncAsync(applicationContext, isReconnect = true)
                    syncKeepAliveScheduleFromState()
                }
            }
            effectiveStatus == RegStatus.REGISTERING -> {
                authFailedAccounts.remove(accountId)
                registeringSinceMs.putIfAbsent(accountId, System.currentTimeMillis())
            }
            effectiveStatus == RegStatus.ERROR && isPermanentAuthFailure(statusCode) -> {
                registeringSinceMs.remove(accountId)
                val wasRegistered = lastRegSuccessOrRefreshMs.remove(accountId) != null
                retryAttempts.remove(accountId)
                authFailedAccounts.add(accountId)
                Log.w("SipService", "Account $accountId permanent auth failure (code=$statusCode, reason=$reason). Pausing auto-retry until credentials change.")
                if (wasRegistered) syncKeepAliveScheduleFromState()
            }
            effectiveStatus == RegStatus.UNREGISTERED || effectiveStatus == RegStatus.ERROR -> {
                registeringSinceMs.remove(accountId)
                val wasRegistered = lastRegSuccessOrRefreshMs.remove(accountId) != null
                authFailedAccounts.remove(accountId)
                if (wasRegistered) syncKeepAliveScheduleFromState()
                if (!hasNet) return
                val accounts = repo.accounts.first()
                val targetAcc = accounts.firstOrNull { it.id == accountId }
                if (targetAcc != null && targetAcc.isEnabled) {
                    scheduleRetryForAccount(accountId, effectiveStatus, statusCode, reason, regLastErr, cm)
                }
            }
        }
    }

    private fun scheduleRetryForAccount(
        accountId: String,
        effectiveStatus: RegStatus,
        statusCode: Int,
        reason: String,
        regLastErr: Int,
        cm: ConnectivityManager?
    ) {
        val attempt = (retryAttempts[accountId] ?: 0) + 1
        retryAttempts[accountId] = attempt
        val retryDelayMs = SipRegistrationPolicy.computeRetryDelayMs(attempt)
        Log.w(
            "SipService",
            "Account $accountId $effectiveStatus (code=$statusCode, err=$regLastErr, reason=$reason). Scheduling retry #$attempt in ${retryDelayMs}ms."
        )
        val existingJob = retryJobs[accountId]
        existingJob?.cancel()
        retryJobs[accountId] = scope.launch retry@{
            delay(retryDelayMs)
            if (!isNetworkAvailable(cm)) {
                repo.updateRegStatus(accountId, RegStatus.ERROR, "Offline (no internet)")
                return@retry
            }
            val isTransportFailure = SipRegistrationPolicy.isTransientTransportFailure(statusCode, regLastErr)
            SipEngine.setAccountRetryAttempt(accountId, attempt)
            val prewarmAcc = runCatching { repo.accounts.first().firstOrNull { it.id == accountId } }.getOrNull()
            if (prewarmAcc != null) {
                if (isTransportFailure) {
                    val (cleanDom, _) = SipRegistrationPolicy.sanitizeDomainAndPort(prewarmAcc.domain, prewarmAcc.port)
                    val cleanProxy = SipRegistrationPolicy.sanitizeProxyHost(prewarmAcc.proxy)
                    val proxyHost = cleanProxy.substringBefore(';').substringBefore(':').trim('[', ']')
                    SipDnsResolver.invalidateForRetry(cleanDom, prewarmAcc.transport, proxyHost = proxyHost)
                }
                SipEngine.prewarmDnsHosts(listOf(prewarmAcc))
            }
            var scheduleFollowUpRetry = false
            registrationMutex.withLock {
                val freshAccounts = repo.accounts.first()
                val freshAcc = freshAccounts.firstOrNull { it.id == accountId }
                if (freshAcc != null && freshAcc.isEnabled &&
                    freshAcc.regStatus != RegStatus.REGISTERED &&
                    accountId !in authFailedAccounts
                ) {
                    val hasActiveCall = SipEngine.callSession.value != null &&
                        SipEngine.callSession.value?.state != CallState.DISCONNECTED
                    val otherHealthyRegistered = freshAccounts.any {
                        it.id != accountId && it.isEnabled && it.regStatus == RegStatus.REGISTERED
                    }
                    val shouldRebuildTransports = SipRegistrationPolicy.shouldRebuildTransportsOnRetry(
                        attempt = attempt,
                        transportDirty = transportDirty,
                        hasActiveCall = hasActiveCall,
                        otherHealthyRegistered = otherHealthyRegistered,
                        isTransientTransportFailure = isTransportFailure
                    )
                    wakeLockManager.acquireRegistrationWakeLock()
                    registeringSinceMs[accountId] = System.currentTimeMillis()
                    activeConfigs[accountId] = freshAcc
                    repo.updateRegStatus(accountId, RegStatus.REGISTERING, "Registering...")
                    if (shouldRebuildTransports) {
                        val snap = buildNetworkSnapshot(cm, cm?.activeNetwork)
                        Log.i("SipService", "Rebuilding PJSIP transports on retry #$attempt (code=$statusCode, err=$regLastErr, dirty=$transportDirty) for $accountId")
                        val reconnected = SipEngine.reconnectOnNetworkChange(
                            network = cm?.activeNetwork,
                            context = applicationContext,
                            skipAccountIds = authFailedAccounts.toSet()
                        )
                        if (reconnected) {
                            if (snap != null) {
                                lastTransportSignature = snap.transportSignature
                                lastNetworkKey = snap.fullKey
                                transportDirty = false
                            }
                            if (!SipEngine.isAccountLive(accountId)) {
                                val added = SipEngine.addAccount(freshAcc)
                                if (!added) {
                                    registeringSinceMs.remove(accountId)
                                    repo.updateRegStatus(accountId, RegStatus.ERROR, "Retrying SIP registration...")
                                    scheduleFollowUpRetry = true
                                }
                            }
                        } else {
                            transportDirty = true
                            registeringSinceMs.remove(accountId)
                            repo.updateRegStatus(accountId, RegStatus.ERROR, "Retrying SIP registration...")
                            scheduleFollowUpRetry = true
                        }
                    } else {
                        val forceRebuild = SipRegistrationPolicy.shouldForceRecreateOnRetry(
                            attempt = attempt,
                            isLiveInEngine = SipEngine.isAccountLive(accountId),
                            isTransientTransportFailure = isTransportFailure
                        )
                        Log.i("SipService", "Retrying account $accountId (attempt=$attempt, forceRebuild=$forceRebuild)")
                        val added = SipEngine.addAccount(freshAcc, forceRecreate = forceRebuild)
                        if (!added) {
                            registeringSinceMs.remove(accountId)
                            repo.updateRegStatus(accountId, RegStatus.ERROR, "Retrying SIP registration...")
                            scheduleFollowUpRetry = true
                        }
                    }
                }
            }
            if (scheduleFollowUpRetry && isNetworkAvailable(cm)) {
                scheduleRetryForAccount(
                    accountId = accountId,
                    effectiveStatus = RegStatus.ERROR,
                    statusCode = statusCode,
                    reason = "Retrying SIP registration...",
                    regLastErr = regLastErr,
                    cm = cm
                )
            }
        }
    }

    private suspend fun reconcileAccountsFromList(accounts: List<com.ipdial.data.model.SipAccount>) {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val hasNet = isNetworkAvailable(cm)
        setConnectedState(hasNet)
        if (hasNet) {
            val likelyToAdd = accounts.filter { acc ->
                acc.isEnabled && (
                    SipRegistrationPolicy.hasAccountRegistrationConfigChanged(activeConfigs[acc.id], acc) ||
                        (!SipEngine.isAccountLive(acc.id) && acc.id !in authFailedAccounts && acc.regStatus != RegStatus.ERROR)
                    )
            }
            if (likelyToAdd.isNotEmpty()) {
                SipEngine.prewarmDnsHosts(likelyToAdd)
            }
        }
        registrationMutex.withLock {
            val currentIds = accounts.map { it.id }.toSet()
            val deletedIds = activeConfigs.keys.filter { it !in currentIds }
            deletedIds.forEach { deletedId ->
                activeConfigs.remove(deletedId)
                retryJobs.remove(deletedId)?.cancel()
                retryAttempts.remove(deletedId)
                registeringSinceMs.remove(deletedId)
                authFailedAccounts.remove(deletedId)
                SipEngine.removeAccount(deletedId)
            }

            accounts.forEach { account ->
                if (account.isEnabled) {
                    if (account.regStatus == RegStatus.REGISTERING) {
                        registeringSinceMs.putIfAbsent(account.id, System.currentTimeMillis())
                    }
                    val active = activeConfigs[account.id]
                    val configChanged = SipRegistrationPolicy.hasAccountRegistrationConfigChanged(active, account)
                    val missingInEngine = hasNet && !SipEngine.isAccountLive(account.id)
                    val retryScheduled = retryJobs[account.id]?.isActive == true
                    val needsInitialOrRecoveredAdd =
                        missingInEngine &&
                            account.id !in authFailedAccounts &&
                            !retryScheduled &&
                            account.regStatus != RegStatus.ERROR

                    if (configChanged || needsInitialOrRecoveredAdd) {
                        authFailedAccounts.remove(account.id)
                        retryAttempts.remove(account.id)
                        retryJobs.remove(account.id)?.cancel()
                        activeConfigs[account.id] = account
                        if (hasNet) {
                            wakeLockManager.acquireRegistrationWakeLock()
                            registeringSinceMs[account.id] = System.currentTimeMillis()
                            repo.updateRegStatus(account.id, RegStatus.REGISTERING, "Registering...")
                            val added = SipEngine.addAccount(account, forceRecreate = configChanged)
                            if (!added) {
                                registeringSinceMs.remove(account.id)
                                repo.updateRegStatus(account.id, RegStatus.ERROR, "Retrying SIP registration...")
                                if (retryJobs[account.id]?.isActive != true) {
                                    scheduleRetryForAccount(
                                        accountId = account.id,
                                        effectiveStatus = RegStatus.ERROR,
                                        statusCode = 0,
                                        reason = "Retrying SIP registration...",
                                        regLastErr = 0,
                                        cm = cm
                                    )
                                }
                            }
                        } else {
                            registeringSinceMs.remove(account.id)
                            repo.updateRegStatus(account.id, RegStatus.ERROR, "Offline (no internet)")
                        }
                    }
                } else {
                    authFailedAccounts.remove(account.id)
                    retryAttempts.remove(account.id)
                    retryJobs.remove(account.id)?.cancel()
                    registeringSinceMs.remove(account.id)
                    if (activeConfigs.containsKey(account.id) ||
                        SipEngine.isAccountLive(account.id) ||
                        SipEngine.accountConfigs.containsKey(account.id)
                    ) {
                        activeConfigs.remove(account.id)
                        SipEngine.removeAccount(account.id)
                    }
                    if (account.regStatus != RegStatus.UNREGISTERED) {
                        repo.updateRegStatus(account.id, RegStatus.UNREGISTERED, "Disabled")
                    }
                }
            }
        }
        val hasEnabled = accounts.any { it.isEnabled }
        val registeredAccounts = accounts.filter { it.isEnabled && it.regStatus == RegStatus.REGISTERED }
        val hasRegistered = registeredAccounts.isNotEmpty()
        val allRegisteredUseTcpOrTls = hasRegistered && registeredAccounts.all {
            it.transport == Transport.TCP || it.transport == Transport.TLS
        }
        val networkKind = if (hasNet) SipKeepAliveScheduler.detectNetworkKind(cm) else SipRegistrationPolicy.NetworkKind.OFFLINE
        val hasActiveCall = SipEngine.callSession.value != null &&
            SipEngine.callSession.value?.state != CallState.DISCONNECTED
        val hasMic = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        val shouldSchedule = SipKeepAlivePolicy.shouldScheduleBackgroundKeepAlive(
            hasEnabledAccounts = hasEnabled,
            isExplicitStop = isExplicitStop || SipKeepAliveScheduler.isExplicitlyStopped(this@SipService),
            hasRecordAudioPermission = hasMic
        )
        SipKeepAliveScheduler.sync(
            context = this@SipService,
            enabled = shouldSchedule,
            intervalMs = SipKeepAlivePolicy.computeWakeIntervalMs(
                hasActiveCall = hasActiveCall,
                hasRegisteredAccount = hasRegistered,
                isConnected = hasNet,
                networkKind = networkKind,
                allRegisteredUseTcpOrTls = allRegisteredUseTcpOrTls
            ),
            exact = SipKeepAlivePolicy.shouldUseExactAlarm(
                hasActiveCall = hasActiveCall,
                hasRegisteredAccount = hasRegistered,
                isConnected = hasNet
            )
        )
    }

    private fun registerAccountsFromDataStore() {
        scope.launch {
            repo.accounts.conflate().collect { accounts ->
                reconcileAccountsFromList(accounts)
            }
        }

        // Push global NAT traversal settings into the engine and re-add enabled
        // accounts whenever they change (Settings → Network). TURN is universal,
        // not per-account.
        scope.launch {
            combine(
                repo.turnServer,
                repo.turnUsername,
                repo.turnPassword,
                repo.turnTransport
            ) { server, user, pass, tp ->
                SipEngine.updateGlobalNatSettings(
                    server.ifBlank { null },
                    user.ifBlank { null },
                    pass,
                    tp
                )
            }.collect { }
        }

        scope.launch {
            while (true) {
                if (!networkConnectedFlow.value) {
                    // Suspend completely while offline; ConnectivityManager callbacks resume us instantly.
                    networkConnectedFlow.first { it }
                }
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                val networkKind = SipKeepAliveScheduler.detectNetworkKind(cm)
                val pollDelayMs = computeNextPeriodicLoopDelayMs(networkKind)
                delay(pollDelayMs)
                if (!isConnected) continue
                try {
                    val now = System.currentTimeMillis()
                    val currentKind = SipKeepAliveScheduler.detectNetworkKind(cm)
                    val currentAccounts = runCatching { repo.accounts.first() }.getOrDefault(emptyList())
                    val dueIds = currentAccounts
                        .filter { acc ->
                            if (!acc.isEnabled || acc.regStatus != RegStatus.REGISTERED || acc.id in authFailedAccounts) {
                                return@filter false
                            }
                            val thresholdMs = SipKeepAlivePolicy.computeRefreshThresholdMs(
                                networkKind = currentKind,
                                useTcpOrTls = acc.transport == Transport.TCP || acc.transport == Transport.TLS
                            )
                            val lastAt = lastRegSuccessOrRefreshMs[acc.id] ?: 0L
                            SipKeepAlivePolicy.shouldTriggerProactiveRefresh(lastAt, now, thresholdMs)
                        }
                        .map { it.id }
                        .toSet()
                    if (dueIds.isNotEmpty()) {
                        dueIds.forEach { lastRegSuccessOrRefreshMs[it] = now }
                        lastKeepAliveRefreshAtMs = now
                        SipEngine.ensureKeepAliveRefresh("periodic keep-alive", dueIds)
                    }
                    checkAndHealRegistrationsNow("keep-alive")
                } catch (e: Exception) {
                    Log.e("SipService", "Keep-alive loop error", e)
                }
            }
        }
    }

    private fun computeNextPeriodicLoopDelayMs(networkKind: SipRegistrationPolicy.NetworkKind): Long {
        if (registeringSinceMs.isNotEmpty()) return 10_000L
        val enabled = activeConfigs.values.filter { acc ->
            acc.isEnabled &&
                acc.id !in authFailedAccounts &&
                retryJobs[acc.id]?.isActive != true
        }
        if (enabled.isEmpty()) return 180_000L
        val now = System.currentTimeMillis()
        val soonestRemaining = enabled.minOf { acc ->
            val threshold = SipKeepAlivePolicy.computeRefreshThresholdMs(
                networkKind = networkKind,
                useTcpOrTls = acc.transport == Transport.TCP || acc.transport == Transport.TLS
            )
            val lastAt = lastRegSuccessOrRefreshMs[acc.id] ?: 0L
            if (lastAt <= 0L) 60_000L else (threshold - (now - lastAt)).coerceAtLeast(30_000L)
        }
        return soonestRemaining.coerceIn(30_000L, 300_000L)
    }

    private suspend fun syncKeepAliveScheduleFromState() {
        val accounts = runCatching { repo.accounts.first() }.getOrDefault(activeConfigs.values.toList())
        val hasEnabled = accounts.any { it.isEnabled }
        val registeredAccounts = accounts.filter { it.isEnabled && it.regStatus == RegStatus.REGISTERED }
        val hasRegistered = registeredAccounts.isNotEmpty()
        val allRegisteredUseTcpOrTls = hasRegistered && registeredAccounts.all {
            it.transport == Transport.TCP || it.transport == Transport.TLS
        }
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val networkKind = if (isConnected) SipKeepAliveScheduler.detectNetworkKind(cm) else SipRegistrationPolicy.NetworkKind.OFFLINE
        val hasActiveCall = SipEngine.callSession.value != null &&
            SipEngine.callSession.value?.state != CallState.DISCONNECTED
        val hasMic = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        val shouldSchedule = SipKeepAlivePolicy.shouldScheduleBackgroundKeepAlive(
            hasEnabledAccounts = hasEnabled,
            isExplicitStop = isExplicitStop || SipKeepAliveScheduler.isExplicitlyStopped(this),
            hasRecordAudioPermission = hasMic
        )
        SipKeepAliveScheduler.sync(
            context = this,
            enabled = shouldSchedule,
            intervalMs = SipKeepAlivePolicy.computeWakeIntervalMs(
                hasActiveCall = hasActiveCall,
                hasRegisteredAccount = hasRegistered,
                isConnected = isConnected,
                networkKind = networkKind,
                allRegisteredUseTcpOrTls = allRegisteredUseTcpOrTls
            ),
            exact = SipKeepAlivePolicy.shouldUseExactAlarm(
                hasActiveCall = hasActiveCall,
                hasRegisteredAccount = hasRegistered,
                isConnected = isConnected
            )
        )
    }

    private suspend fun retrySingleAccountNow(accountId: String) {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val hasNet = isNetworkAvailable(cm)
        setConnectedState(hasNet)
        if (!hasNet) {
            repo.updateRegStatus(accountId, RegStatus.ERROR, "Offline (no internet)")
            return
        }
        registrationMutex.withLock {
            authFailedAccounts.remove(accountId)
            retryAttempts.remove(accountId)
            SipEngine.setAccountRetryAttempt(accountId, 0)
            retryJobs.remove(accountId)?.cancel()

            val accounts = repo.accounts.first()
            val targetAcc = accounts.firstOrNull { it.id == accountId && it.isEnabled } ?: return@withLock
            val hasActiveCall = SipEngine.callSession.value != null &&
                SipEngine.callSession.value?.state != CallState.DISCONNECTED

            wakeLockManager.acquireRegistrationWakeLock()
            registeringSinceMs[accountId] = System.currentTimeMillis()
            activeConfigs[accountId] = targetAcc
            repo.updateRegStatus(accountId, RegStatus.REGISTERING, "Registering...")

            val (cleanDom, _) = SipRegistrationPolicy.sanitizeDomainAndPort(targetAcc.domain, targetAcc.port)
            SipDnsResolver.invalidateForRetry(cleanDom, targetAcc.transport)
            if (!hasActiveCall && transportDirty) {
                SipEngine.prewarmDnsHosts(listOf(targetAcc))
                val snap = buildNetworkSnapshot(cm, cm?.activeNetwork)
                val reconnected = SipEngine.reconnectOnNetworkChange(
                    network = cm?.activeNetwork,
                    context = applicationContext,
                    skipAccountIds = authFailedAccounts.toSet()
                )
                if (reconnected) {
                    if (snap != null) {
                        lastTransportSignature = snap.transportSignature
                        lastNetworkKey = snap.fullKey
                        transportDirty = false
                    }
                    if (!SipEngine.isAccountLive(accountId)) {
                        SipEngine.addAccount(targetAcc)
                    }
                } else {
                    transportDirty = true
                    registeringSinceMs.remove(accountId)
                    repo.updateRegStatus(accountId, RegStatus.ERROR, "Retrying SIP registration...")
                    scheduleRetryForAccount(
                        accountId = accountId,
                        effectiveStatus = RegStatus.ERROR,
                        statusCode = 0,
                        reason = "Retrying SIP registration...",
                        regLastErr = 0,
                        cm = cm
                    )
                }
            } else {
                SipEngine.prewarmDnsHosts(listOf(targetAcc))
                SipEngine.addAccount(targetAcc, forceRecreate = true)
            }
        }
    }

    private suspend fun checkAndHealRegistrationsNow(source: String) {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val hasNet = isNetworkAvailable(cm)
        setConnectedState(hasNet)
        val accounts = repo.accounts.first()
        val enabledAccounts = accounts.filter { it.isEnabled }
        if (!hasNet) {
            enabledAccounts.forEach { acc ->
                registeringSinceMs.remove(acc.id)
                if (acc.regStatus != RegStatus.ERROR || acc.regStatusText != "Offline (no internet)") {
                    repo.updateRegStatus(acc.id, RegStatus.ERROR, "Offline (no internet)")
                }
            }
            return
        }

        val recoverablePrewarm = enabledAccounts.filter { acc ->
            if (acc.id in authFailedAccounts) return@filter false
            if (transportDirty) return@filter true
            if (retryJobs[acc.id]?.isActive == true && source == "keep-alive") return@filter false
            acc.regStatus != RegStatus.REGISTERED || !SipEngine.isAccountLive(acc.id)
        }
        val didPrewarm = if (recoverablePrewarm.isNotEmpty()) {
            SipEngine.prewarmDnsHosts(recoverablePrewarm)
            true
        } else {
            false
        }

        val now = System.currentTimeMillis()
        val snap = buildNetworkSnapshot(cm, cm?.activeNetwork)
        val allowWakeRetryOnResume = (source == "resume check" || source == "transport disconnected") &&
            (now - lastResumeWakeAttemptMs >= 4_000L)
        if (allowWakeRetryOnResume) {
            lastResumeWakeAttemptMs = now
        }

        registrationMutex.withLock {
            val freshAccounts = if (didPrewarm) repo.accounts.first() else accounts
            val freshEnabledAccounts = freshAccounts.filter { it.isEnabled }
            val currentNow = System.currentTimeMillis()
            val hasActiveCall = SipEngine.callSession.value != null &&
                SipEngine.callSession.value?.state != CallState.DISCONNECTED
            val interfaceChanged = lastTransportSignature != null &&
                snap != null &&
                lastTransportSignature != snap.transportSignature

            if (!hasActiveCall && (transportDirty || interfaceChanged)) {
                val recoverable = freshEnabledAccounts.filter { it.id !in authFailedAccounts }
                if (recoverable.isNotEmpty()) {
                    Log.i(
                        "SipService",
                        "$source: Network transport stale (dirty=$transportDirty, interfaceChanged=$interfaceChanged), rebuilding transports"
                    )
                    wakeLockManager.acquireRegistrationWakeLock()
                    recoverable.forEach { acc ->
                        retryJobs.remove(acc.id)?.cancel()
                        registeringSinceMs[acc.id] = currentNow
                        activeConfigs[acc.id] = acc
                        repo.updateRegStatus(acc.id, RegStatus.REGISTERING, "Registering...")
                    }
                    val reconnected = SipEngine.reconnectOnNetworkChange(
                        network = cm?.activeNetwork,
                        context = applicationContext,
                        skipAccountIds = authFailedAccounts.toSet()
                    )
                    if (reconnected) {
                        if (snap != null) {
                            lastTransportSignature = snap.transportSignature
                            lastNetworkKey = snap.fullKey
                            transportDirty = false
                        }
                        recoverable.forEach { acc ->
                            activeConfigs[acc.id] = acc
                            if (!SipEngine.isAccountLive(acc.id)) {
                                SipEngine.addAccount(acc)
                            }
                        }
                    } else {
                        transportDirty = true
                        recoverable.forEach { acc ->
                            registeringSinceMs.remove(acc.id)
                            repo.updateRegStatus(acc.id, RegStatus.ERROR, "Retrying SIP registration...")
                            if (retryJobs[acc.id]?.isActive != true) {
                                scheduleRetryForAccount(
                                    accountId = acc.id,
                                    effectiveStatus = RegStatus.ERROR,
                                    statusCode = 0,
                                    reason = "Retrying SIP registration...",
                                    regLastErr = 0,
                                    cm = cm
                                )
                            }
                        }
                    }
                    return@withLock
                }
            }

            for (account in freshEnabledAccounts) {
                if (account.id in authFailedAccounts) continue

                val isLiveInEngine = SipEngine.isAccountLive(account.id)
                if (account.regStatus == RegStatus.REGISTERING) {
                    registeringSinceMs.putIfAbsent(account.id, currentNow)
                    if (isLiveInEngine) {
                        val liveEvent = SipEngine.queryLiveRegistrationState(account.id)
                        if (liveEvent != null && liveEvent.status != RegStatus.REGISTERING) {
                            Log.i(
                                "SipService",
                                "$source: Reconciled ${account.id} from REGISTERING -> ${liveEvent.status} (code=${liveEvent.statusCode})"
                            )
                            handleRegistrationEvent(liveEvent)
                            continue
                        }
                    }
                }

                val isStuckRegistering = account.regStatus == RegStatus.REGISTERING &&
                    SipRegistrationPolicy.isRegisteringStuck(registeringSinceMs[account.id], currentNow)

                if (account.regStatus == RegStatus.REGISTERED && isLiveInEngine) {
                    if (source == "resume check" &&
                        !hasActiveCall &&
                        SipRegistrationPolicy.shouldRefreshRegisteredOnResume(lastRegSuccessOrRefreshMs[account.id], currentNow)
                    ) {
                        lastRegSuccessOrRefreshMs[account.id] = currentNow
                        SipEngine.refreshExistingAccountIfIdle(account.id)
                    }
                    continue
                }
                if (account.regStatus == RegStatus.REGISTERING && !isStuckRegistering && isLiveInEngine) {
                    continue
                }
                val canPreemptRetry = allowWakeRetryOnResume && SipRegistrationPolicy.shouldWakeRetryOnResume(
                    source = source,
                    regStatus = account.regStatus,
                    isAuthFailed = account.id in authFailedAccounts
                )
                if (retryJobs[account.id]?.isActive == true && !isStuckRegistering && !canPreemptRetry) {
                    continue
                }
                if (canPreemptRetry) {
                    retryJobs.remove(account.id)?.cancel()
                }

                if (isStuckRegistering) {
                    Log.w("SipService", "$source: Account ${account.id} stuck in REGISTERING past timeout; marking timeout error and scheduling retry")
                    retryJobs.remove(account.id)?.cancel()
                    registeringSinceMs.remove(account.id)
                    val (cleanDom, _) = SipRegistrationPolicy.sanitizeDomainAndPort(account.domain, account.port)
                    SipDnsResolver.invalidateForRetry(cleanDom, account.transport)
                    repo.updateRegStatus(account.id, RegStatus.ERROR, "Registration timed out")
                    scheduleRetryForAccount(
                        accountId = account.id,
                        effectiveStatus = RegStatus.ERROR,
                        statusCode = 408,
                        reason = "Registration timed out",
                        regLastErr = 0,
                        cm = cm
                    )
                    continue
                }

                Log.d(
                    "SipService",
                    "$source: Recovering account ${account.id} (status=${account.regStatus}, stuck=$isStuckRegistering, live=$isLiveInEngine, dirty=$transportDirty)"
                )
                wakeLockManager.acquireRegistrationWakeLock()
                registeringSinceMs[account.id] = currentNow
                activeConfigs[account.id] = account
                repo.updateRegStatus(account.id, RegStatus.REGISTERING, "Registering...")
                if (!hasActiveCall && account.regStatus == RegStatus.ERROR && transportDirty) {
                    val reconnected = SipEngine.reconnectOnNetworkChange(
                        network = cm?.activeNetwork,
                        context = applicationContext,
                        skipAccountIds = authFailedAccounts.toSet()
                    )
                    if (reconnected) {
                        if (snap != null) {
                            lastTransportSignature = snap.transportSignature
                            lastNetworkKey = snap.fullKey
                            transportDirty = false
                        }
                        if (!SipEngine.isAccountLive(account.id)) {
                            SipEngine.addAccount(account)
                        }
                    } else {
                        transportDirty = true
                        registeringSinceMs.remove(account.id)
                        repo.updateRegStatus(account.id, RegStatus.ERROR, "Retrying SIP registration...")
                        if (retryJobs[account.id]?.isActive != true) {
                            scheduleRetryForAccount(
                                accountId = account.id,
                                effectiveStatus = RegStatus.ERROR,
                                statusCode = 0,
                                reason = "Retrying SIP registration...",
                                regLastErr = 0,
                                cm = cm
                            )
                        }
                    }
                } else {
                    val added = SipEngine.addAccount(
                        account,
                        forceRecreate = !isLiveInEngine
                    )
                    if (!added) {
                        registeringSinceMs.remove(account.id)
                        repo.updateRegStatus(account.id, RegStatus.ERROR, "Retrying SIP registration...")
                        if (retryJobs[account.id]?.isActive != true) {
                            scheduleRetryForAccount(
                                accountId = account.id,
                                effectiveStatus = RegStatus.ERROR,
                                statusCode = 0,
                                reason = "Retrying SIP registration...",
                                regLastErr = 0,
                                cm = cm
                            )
                        }
                    }
                }
            }
        }
    }

    private fun observeCallState() {
        scope.launch {
            SipEngine.sipConferenceState.collect {
                try {
                    val current = SipEngine.callSession.value
                    if (current != null && current.state != CallState.DISCONNECTED && current.state != CallState.IDLE) {
                        syncForegroundNotificationAndType(current)
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Log.e("SipService", "sipConferenceState observer error: ${t.message}", t)
                }
            }
        }
        scope.launch {
            SipEngine.confirmedAudioRoute.collect {
                try {
                    val current = SipEngine.callSession.value
                    if (current != null && current.state != CallState.DISCONNECTED && current.state != CallState.IDLE) {
                        updateSipProximityWakeLock(current)
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Log.e("SipService", "confirmedAudioRoute observer error: ${t.message}", t)
                }
            }
        }
        scope.launch {
            SipEngine.callSession.collect { session ->
                try {
                    if (session == null) {
                        val sessionToLog = lastSession
                        if (sessionToLog != null) {
                            val duration = if (callStartTime > 0) (System.currentTimeMillis() - callStartTime) / 1000 else 0L
                            // D5: pull the final SIP disconnect code/reason from SipEngine's
                            // side-channel (StateFlow conflates the DISCONNECTED value for
                            // slow collectors, so we cannot rely on the session alone).
                            val pendingDisconnect = SipEngine.consumeDisconnectInfo()
                            val disconnectCode = sessionToLog.disconnectCode ?: pendingDisconnect?.first
                            val disconnectReason = sessionToLog.disconnectReason ?: pendingDisconnect?.second
                            Log.d("SipService", "Call ended: code=$disconnectCode reason=$disconnectReason (via session=${sessionToLog.disconnectCode}/${sessionToLog.disconnectReason}, sideChannel=${pendingDisconnect})")
                            val entry = com.ipdial.data.model.CallLogEntry(
                                id = sessionToLog.callLogId,
                                accountId = sessionToLog.accountId,
                                remoteUri = sessionToLog.remoteUri,
                                remoteDisplayName = sessionToLog.remoteDisplayName,
                                direction = sessionToLog.direction,
                                timestampMs = sessionToLog.startedAtMs,
                                durationSeconds = duration,
                                missed = !lastWasConfirmed && sessionToLog.direction == CallDirection.INCOMING,
                                disconnectCode = disconnectCode,
                                disconnectReason = disconnectReason,
                                isHdAudio = lastWasHdAudio || CallAudioQualityHelper.isSessionHdAudio(sessionToLog)
                            )
                            // D5: surface busy/no-answer/rejected as a toast so the user knows why.
                            if (disconnectCode != null && disconnectCode >= 300) {
                                val reasonText = buildString {
                                    when (disconnectCode) {
                                        480 -> append("No Answer")
                                        486 -> append("Line Busy")
                                        487 -> append("Request Terminated")
                                        603 -> append("Call Declined")
                                        else -> append("Call Failed ($disconnectCode)")
                                    }
                                    if (!disconnectReason.isNullOrBlank() && disconnectCode != 480 && disconnectCode != 487) {
                                        append(" — ").append(disconnectReason)
                                    }
                                }
                                withContext(Dispatchers.Main) {
                                    android.widget.Toast.makeText(applicationContext, reasonText, android.widget.Toast.LENGTH_SHORT).show()
                                }
                            }
                            if (sessionToLog.callId == SipEngine.mediaFailureToastShownFor) {
                                SipEngine.mediaFailureToastShownFor = -1
                                withContext(Dispatchers.Main) {
                                    android.widget.Toast.makeText(
                                        applicationContext,
                                        "Call failed — network issue, please try again",
                                        android.widget.Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                            // Use the service scope so the write is tied to the service lifecycle
                            scope.launch(Dispatchers.IO) {
                                val resolvedCaller = if (entry.missed) {
                                    runCatching {
                                        CallerNameResolver.resolveForNotification(
                                            context = applicationContext,
                                            remoteUri = sessionToLog.remoteUri,
                                            existingName = sessionToLog.remoteDisplayName,
                                            allowNetworkTrueName = true
                                        )
                                    }.getOrNull()
                                } else {
                                    null
                                }
                                val entryToSave = if (resolvedCaller != null && resolvedCaller.hasResolvedName) {
                                    entry.copy(remoteDisplayName = resolvedCaller.name)
                                } else {
                                    entry
                                }
                                try {
                                    com.ipdial.data.repository.CallLogRepository.getInstance(applicationContext).insert(entryToSave)
                                } catch (e: Throwable) {
                                    Log.w("SipService", "CallLog insert failed: ${e.message}")
                                }
                                if (entry.missed) {
                                    val dialNumber = resolvedCaller?.dialNumber?.ifBlank { null }
                                        ?: resolveMissedCallDialNumber(
                                            sessionToLog.remoteUri,
                                            sessionToLog.remoteDisplayName
                                        )
                                    val resolvedName = resolvedCaller?.name?.ifBlank { sessionToLog.remoteDisplayName }
                                        ?: sessionToLog.remoteDisplayName
                                    com.ipdial.data.repository.SystemCallLogRepository.insertMissedCall(
                                        context = applicationContext,
                                        rawNumber = dialNumber,
                                        contactName = resolvedName,
                                        timestampMs = sessionToLog.startedAtMs
                                    )
                                    showMissedCallNotification(
                                        context = this@SipService,
                                        callerName = resolvedName,
                                        remoteUri = sessionToLog.remoteUri,
                                        isTrueName = resolvedCaller?.isTrueName == true
                                    )
                                }
                            }
                        }
                        try { ringtonePlayer.stopRingtone() } catch (_: Throwable) {}
                        SipEngine.setPreferredAudioRoute(null)
                        SipEngine.setConfirmedAudioRoute(null)
                        try { audioRouter.restoreAudio() } catch (_: Throwable) {}

                        stopCallWakeLockRenewal()
                        try { wakeLockManager.releaseCallWakeLocks() } catch (_: Throwable) {}
                        cancelSipIncomingNotification(this@SipService)
                        if (sessionToLog != null) {
                            CallPresentationTracker.onCallEndedCleanup(CallPresentationTracker.callKeyFor(sessionToLog))
                            SipConnectionService.disconnectCall(sessionToLog.callId)
                        }
                        lastWasConfirmed = false
                        lastWasHdAudio = false
                        callStartTime = 0
                        activeCallStartTime = 0L
                        lastSession = null
                        autoRecordedCallIds.clear()
                        activeRecordingOwnerCallId = -1
                        vibratedForCallId = -1
                        silencedCallId = -1

                        syncForegroundNotificationAndType(null, force = true)
                        val postCallAccounts = runCatching { repo.accounts.first() }.getOrDefault(emptyList())
                        val hasRecoverableNonReg = postCallAccounts.any {
                            it.isEnabled && it.id !in authFailedAccounts && it.regStatus != RegStatus.REGISTERED
                        }
                        if (SipRegistrationPolicy.shouldRecoverAfterCallEnded(transportDirty, hasRecoverableNonReg)) {
                            scope.launch(Dispatchers.IO) {
                                delay(350)
                                checkAndHealRegistrationsNow("call ended")
                            }
                        }
                    } else {
                        val stateChanged = session.state != lastSession?.state
                        val speakerChanged = session.isSpeaker != lastSession?.isSpeaker
                        if (session.state == CallState.CALLING ||
                            session.state == CallState.INCOMING ||
                            session.state == CallState.DISCONNECTED ||
                            session.state == CallState.IDLE
                        ) {
                            autoRecordedCallIds.remove(session.callId)
                            if (activeRecordingOwnerCallId == session.callId) {
                                activeRecordingOwnerCallId = -1
                            }
                        }
                        if (!session.isRecording && !session.isRecordingPending) {
                            activeRecordingOwnerCallId = -1
                        }
                        val liveLegIds = SipEngine.sipConferenceState.value.legs.map { it.callId }.toSet()
                        if (liveLegIds.isNotEmpty()) {
                            synchronized(autoRecordedCallIds) {
                                autoRecordedCallIds.retainAll(liveLegIds + session.callId)
                            }
                        }

                        lastSession = session
                        val hostInMain = SipForegroundPolicy.shouldHostCallInMainActivity(
                            direction = session.direction,
                            isMainActivityForeground = com.ipdial.AppState.isMainActivityForeground,
                            isMainActivityActive = com.ipdial.AppState.isMainActivityActive,
                            isDeviceLockedOrScreenOff = IncomingCallPresentationHelper.isDeviceLockedOrScreenOff(this@SipService)
                        )
                        CallPresentationTracker.onCallStarted(session, hostInMain)
                        if (CallAudioQualityHelper.isSessionHdAudio(session)) {
                            lastWasHdAudio = true
                        }

                        try {
                            audioManager.isMicrophoneMute = session.isMuted
                        } catch (t: Throwable) {
                            Log.w("SipService", "Failed setting mic mute: ${t.message}")
                        }

                        when (session.state) {
                            CallState.INCOMING,
                            CallState.EARLY -> if (session.direction == CallDirection.INCOMING) {
                                try {
                                    if (audioManager.mode != AudioManager.MODE_NORMAL) {
                                        audioManager.mode = AudioManager.MODE_NORMAL
                                    }
                                } catch (t: Throwable) {
                                    Log.w("SipService", "Failed setting MODE_NORMAL: ${t.message}")
                                }
                                if (silencedCallId != session.callId) {
                                    try { ringtonePlayer.playRingtone() } catch (_: Throwable) {}
                                }
                                try {
                                    wakeLockManager.acquireWakeLockForIncoming()
                                    wakeLockManager.acquireCallWakeLocks(
                                        acquireWifi = SipForegroundPolicy.shouldAcquireCallWifiLock(session)
                                    )
                                    wakeLockManager.releaseProximityWakeLock()
                                    startCallWakeLockRenewal()
                                } catch (t: Throwable) {
                                    Log.w("SipService", "Incoming WakeLock setup failed: ${t.message}")
                                }
                                syncForegroundNotificationAndType(session)
                                if (speakerChanged) {
                                    audioRouter.routeAudioToDefault()
                                }
                            } else {
                                applyActiveCallProgress(session, stateChanged, speakerChanged)
                            }
                            CallState.CONFIRMED -> {
                                syncForegroundNotificationAndType(session)
                                cancelSipIncomingNotification(this@SipService)
                                if (stateChanged) {
                                    scope.launch(Dispatchers.IO) {
                                        dismissMissedCallNotificationsForNumber(applicationContext, session.remoteUri)
                                    }
                                }
                                try {
                                    if (audioManager.mode != AudioManager.MODE_IN_COMMUNICATION) {
                                        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                                    }
                                    audioManager.isMicrophoneMute = session.isMuted
                                } catch (t: Throwable) {
                                    Log.w("SipService", "Failed setting in-comm audio: ${t.message}")
                                }
                                if (silencedCallId == session.callId) {
                                    silencedCallId = -1
                                }
                                try { ringtonePlayer.stopRingtone() } catch (_: Throwable) {}

                                if (vibratedForCallId != session.callId && !SipEngine.isDndActive()) {
                                    vibratedForCallId = session.callId
                                    triggerCallConnectVibration()
                                }

                                if (stateChanged || speakerChanged) {
                                    scope.launch {
                                        if (stateChanged) delay(300)
                                        audioRouter.routeAudioToDefault()
                                        if (speakerChanged) {
                                            delay(150)
                                            val callId = SipEngine.callSession.value?.callId ?: -1
                                            if (callId >= 0) {
                                                SipEngine.reconnectAudioPathForCall(callId)
                                            }
                                        }
                                    }
                                }

                                try {
                                    wakeLockManager.acquireCallWakeLocks(
                                        acquireWifi = SipForegroundPolicy.shouldAcquireCallWifiLock(session)
                                    )
                                    startCallWakeLockRenewal()
                                    updateSipProximityWakeLock(session)
                                } catch (t: Throwable) {
                                    Log.w("SipService", "Confirmed WakeLock setup failed: ${t.message}")
                                }
                                lastWasConfirmed = true
                                if (callStartTime == 0L) {
                                    callStartTime = System.currentTimeMillis()
                                    activeCallStartTime = callStartTime
                                }
                                syncForegroundNotificationAndType(session)
                                autoStartRecordingIfEnabled(session)
                                IncomingCallPresentationHelper.launchCallActivityIfPolicyAllows(this@SipService, session)
                            }
                            CallState.CALLING, CallState.CONNECTING -> {
                                applyActiveCallProgress(session, stateChanged, speakerChanged)
                                IncomingCallPresentationHelper.launchCallActivityIfPolicyAllows(this@SipService, session)
                            }
                            CallState.DISCONNECTED, CallState.IDLE -> {
                                if (silencedCallId == session.callId) {
                                    silencedCallId = -1
                                }
                                try { ringtonePlayer.stopRingtone() } catch (_: Throwable) {}
                                stopCallWakeLockRenewal()
                                try { wakeLockManager.releaseCallWakeLocks() } catch (_: Throwable) {}
                                cancelSipIncomingNotification(this@SipService)
                                syncForegroundNotificationAndType(session, force = true)
                            }
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Log.e("SipService", "observeCallState error (recovered safely): ${t.message}", t)
                }
            }
        }
    }

    private fun scheduleFallbackSipNotificationReset() {
        scope.launch {
            delay(650)
            if (!SipEngine.hasAnyLiveSipCall()) {
                SipEngine.forceClearCallSession()
                cancelSipIncomingNotification(this@SipService)
                syncForegroundNotificationAndType(null, force = true)
            }
        }
    }

    /** Applies the dialing/progress handling for OUTGOING/CONNECTING calls. */
    private fun applyActiveCallProgress(
        session: com.ipdial.data.model.CallSession,
        stateChanged: Boolean,
        speakerChanged: Boolean
    ) {
        try {
            if (audioManager.mode != AudioManager.MODE_IN_COMMUNICATION) {
                audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            }
        } catch (t: Throwable) {
            Log.w("SipService", "Failed setting MODE_IN_COMMUNICATION on call progress: ${t.message}")
        }
        if (stateChanged || speakerChanged) {
            if (speakerChanged) {
                scope.launch {
                    audioRouter.routeAudioToDefault()
                    delay(150)
                    val callId = SipEngine.callSession.value?.callId ?: -1
                    if (callId >= 0) {
                        SipEngine.reconnectAudioPathForCall(callId)
                    }
                }
            } else {
                audioRouter.routeAudioToDefault()
            }
        }
        try {
            wakeLockManager.acquireCallWakeLocks(
                acquireWifi = SipForegroundPolicy.shouldAcquireCallWifiLock(session)
            )
            startCallWakeLockRenewal()
            updateSipProximityWakeLock(session)
        } catch (t: Throwable) {
            Log.w("SipService", "WakeLock/proximity update failed on call progress: ${t.message}")
        }
        syncForegroundNotificationAndType(session)
        cancelSipIncomingNotification(this@SipService)
    }

    private fun updateSipProximityWakeLock(session: com.ipdial.data.model.CallSession) {
        if (!::wakeLockManager.isInitialized) return
        val isBtRoute = SipEngine.confirmedAudioRoute.value == AudioDeviceMode.BLUETOOTH
        try {
            if (SipForegroundPolicy.shouldAcquireSipProximityWakeLock(
                    session = session,
                    disableProximitySensor = com.ipdial.AppState.disableProximitySensor,
                    isBluetoothRouteActive = isBtRoute
                )
            ) {
                wakeLockManager.acquireProximityWakeLock()
            } else {
                wakeLockManager.releaseProximityWakeLock()
            }
        } catch (t: Throwable) {
            Log.w("SipService", "Proximity WakeLock update failed: ${t.message}")
        }
    }

    private fun startCallWakeLockRenewal() {
        if (wakeLockRenewalJob?.isActive == true) return
        wakeLockRenewalJob = scope.launch {
            while (true) {
                delay(10 * 60 * 1000L)
                val activeSession = SipEngine.callSession.value
                if (activeSession == null ||
                    activeSession.state == CallState.DISCONNECTED ||
                    activeSession.state == CallState.IDLE
                ) {
                    break
                }
                try {
                    wakeLockManager.acquireCallWakeLocks(
                        acquireWifi = SipForegroundPolicy.shouldAcquireCallWifiLock(activeSession)
                    )
                } catch (t: Throwable) {
                    Log.w("SipService", "WakeLock renewal failed: ${t.message}")
                }
            }
        }
    }

    private fun stopCallWakeLockRenewal() {
        wakeLockRenewalJob?.cancel()
        wakeLockRenewalJob = null
    }

    private suspend fun autoStartRecordingIfEnabled(session: com.ipdial.data.model.CallSession) {
        try {
            if (session.callId in autoRecordedCallIds) return
            val enabled = repo.autoRecordEnabled.first()
            if (!enabled) return
            if (session.isRecordingPending) return
            if (session.isRecording &&
                (session.isConference ||
                    activeRecordingOwnerCallId == -1 ||
                    activeRecordingOwnerCallId == session.callId)
            ) {
                return
            }

            autoRecordedCallIds.add(session.callId)
            activeRecordingOwnerCallId = session.callId
            val resolvedLineLabel = session.lineLabel.ifBlank {
                SipEngine.getAccountDisplayName(session.accountId).ifBlank {
                    repo.accounts.first().firstOrNull { it.id == session.accountId }?.displayName.orEmpty()
                }
            }
            Log.d(
                "SipService",
                "Auto-recording call ${session.callId} (account=${session.accountId}, line=$resolvedLineLabel)"
            )
            RecordingManager.startRecording(applicationContext, session, resolvedLineLabel)
        } catch (e: Exception) {
            Log.e("SipService", "Auto-record failed: ${e.message}", e)
        }
    }

    private fun startServiceForeground() {
        try {
            val promoted = syncForegroundNotificationAndType(SipEngine.callSession.value, force = true)
            if (!promoted) {
                if (isForegroundRunning) {
                    Log.w("SipService", "Unable to re-promote SIP foreground service type; keeping existing foreground service alive")
                } else {
                    Log.e("SipService", "Unable to promote SIP service to foreground cleanly; stopping self")
                    try {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                    } catch (_: Throwable) {
                    }
                    stopSelf()
                }
            }
        } catch (e: Throwable) {
            Log.e("SipService", "startServiceForeground failed", e)
            if (!isForegroundRunning) {
                // Never stay alive as an unpromoted service started via startForegroundService(),
                // or Android would throw ForegroundServiceDidNotStartInTimeException.
                try {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                } catch (_: Throwable) {
                }
                stopSelf()
            }
        }
    }

    private fun syncForegroundNotificationAndType(
        session: com.ipdial.data.model.CallSession?,
        force: Boolean = false
    ): Boolean {
        val mode = SipForegroundPolicy.resolveForegroundMode(session)
        val notifId = SipForegroundPolicy.resolveForegroundNotificationId(mode)
        val primaryType = SipForegroundPolicy.resolveForegroundServiceType(mode, Build.VERSION.SDK_INT)
        val fallbackTypes = SipForegroundPolicy.resolveFallbackForegroundServiceTypes(mode, Build.VERSION.SDK_INT)
        val balanceSummary = latestBalanceSummary
        val registrationSummary = latestRegistrationSummary
        val confState = if (session != null) {
            if (session.transport == com.ipdial.data.model.CallTransport.SIM) {
                com.ipdial.service.sim.SimCallManager.simConferenceState.value
            } else {
                SipEngine.sipConferenceState.value
            }
        } else {
            null
        }
        val signature = if (mode == SipForegroundPolicy.ForegroundMode.ACTIVE_CALL && session != null) {
            val confSig = confState?.let {
                "${it.isInConference}|${it.conferenceParticipants.size}|${it.secondaryHeldLeg?.callId}|${it.callWaitingLeg?.callId}"
            }.orEmpty()
            "$mode|$notifId|$primaryType|${session.callId}|${session.state}|${session.isOnHold}|${session.remoteDisplayName}|${session.participantCount}|$confSig"
        } else {
            val balSig = balanceSummary?.let {
                "${it.collapsedText}|${it.expandedLines.joinToString("\n")}|${it.unbalancedSipLines.joinToString("\n")}"
            }.orEmpty()
            val regSig = registrationSummary?.let {
                "${it.collapsedText}|${it.headerBadge}|${it.expandedLines.joinToString("\n")}"
            }.orEmpty()
            "$mode|$notifId|$primaryType|$balSig|$regSig"
        }
        if (!force && signature == lastForegroundSignature) return true

        val notification = try {
            if (mode == SipForegroundPolicy.ForegroundMode.ACTIVE_CALL && session != null) {
                buildOngoingCallNotification(this, session, conferenceState = confState)
            } else {
                buildServiceNotification(this, balanceSummary, registrationSummary)
            }
        } catch (t: Throwable) {
            Log.w("SipService", "Primary notification builder failed, using fallback: ${t.message}")
            try {
                if (mode == SipForegroundPolicy.ForegroundMode.ACTIVE_CALL && session != null) {
                    buildFallbackOngoingCallNotification(this, session, conferenceState = confState)
                } else {
                    buildServiceNotification(this, null, registrationSummary)
                }
            } catch (fallbackErr: Throwable) {
                Log.e("SipService", "Fallback notification builder failed: ${fallbackErr.message}")
                return false
            }
        }

        val previousMode = lastForegroundMode
        val promoted = startForegroundCompat(notification, primaryType, notifId)
            || fallbackTypes.any { startForegroundCompat(notification, it, notifId) }
            || (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE && try {
                startForeground(notifId, notification)
                true
            } catch (e: Exception) {
                Log.e("SipService", "Absolute FGS update failure", e)
                false
            })

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
        if (promoted) {
            isForegroundRunning = true
            deferForegroundJob?.cancel()
            deferForegroundJob = null
            lastForegroundSignature = signature
            lastForegroundMode = mode
            if (mode != SipForegroundPolicy.ForegroundMode.ACTIVE_CALL) {
                try { nm?.cancel(NOTIF_ID_ONGOING_CALL) } catch (_: Throwable) {}
                if (!com.ipdial.service.sim.SimCallManager.hasActiveCall()) {
                    try { nm?.cancel(NOTIF_ID_INCOMING) } catch (_: Throwable) {}
                }
            }
            return true
        }

        if (isForegroundRunning) {
            try { nm?.notify(notifId, notification) } catch (_: Throwable) {}
        }

        // If transitioning out of an active call and FGS type downgrade was blocked in background,
        // still ensure the ongoing CallStyle notification is dismissed rather than left stuck.
        if (mode != SipForegroundPolicy.ForegroundMode.ACTIVE_CALL &&
            previousMode == SipForegroundPolicy.ForegroundMode.ACTIVE_CALL
        ) {
            isForegroundRunning = false
            try {
                androidx.core.app.ServiceCompat.stopForeground(
                    this,
                    androidx.core.app.ServiceCompat.STOP_FOREGROUND_REMOVE
                )
            } catch (_: Throwable) {}
            try { nm?.cancel(NOTIF_ID_ONGOING_CALL) } catch (_: Throwable) {}
            try { nm?.notify(NOTIF_ID_SERVICE, notification) } catch (_: Throwable) {}
            lastForegroundMode = mode
            lastForegroundSignature = signature
        }
        return false
    }

    private fun startForegroundCompat(
        notification: android.app.Notification,
        fgsType: Int,
        notifId: Int = NOTIF_ID_SERVICE
    ): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                androidx.core.app.ServiceCompat.startForeground(
                    this,
                    notifId,
                    notification,
                    fgsType
                )
            } else {
                startForeground(notifId, notification)
            }
            Log.d("SipService", "FGS updated notifId=$notifId to type=$fgsType")
            true
        } catch (e: Throwable) {
            Log.w("SipService", "Failed FGS promotion notifId=$notifId type=$fgsType: ${e.message}")
            false
        }
    }

    override fun onDestroy() {
        if (activeInstance === this) {
            activeInstance = null
        }
        isForegroundRunning = false
        deferForegroundJob?.cancel()
        deferForegroundJob = null
        if (!isExplicitStop &&
            !SipKeepAliveScheduler.isExplicitlyStopped(this) &&
            activeConfigs.values.any { it.isEnabled }
        ) {
            val enabled = activeConfigs.values.filter { it.isEnabled }
            val netKind = SipKeepAliveScheduler.detectNetworkKind(this)
            val allTcpOrTls = enabled.all { it.transport == Transport.TCP || it.transport == Transport.TLS }
            val interval = SipKeepAlivePolicy.computeWakeIntervalMs(
                hasActiveCall = false,
                hasRegisteredAccount = enabled.any { it.regStatus == RegStatus.REGISTERED },
                isConnected = netKind != SipRegistrationPolicy.NetworkKind.OFFLINE,
                networkKind = netKind,
                allRegisteredUseTcpOrTls = allTcpOrTls
            )
            SipKeepAliveScheduler.scheduleNextAlarm(this, interval, exact = false)
        }
        defaultNetworkCallback?.let { cb ->
            try {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                cm.unregisterNetworkCallback(cb)
            } catch (_: Throwable) {}
            defaultNetworkCallback = null
        }
        stopCallWakeLockRenewal()
        networkChangeJob?.cancel()
        offlineDebounceJob?.cancel()
        offlineDebounceJob = null
        retryJobs.values.forEach { it.cancel() }
        retryJobs.clear()
        if (::ringtonePlayer.isInitialized) {
            ringtonePlayer.stopRingtone()
        }
        if (::wakeLockManager.isInitialized) {
            wakeLockManager.releaseWakeLock()
        }
        val destroyGen = engineGeneration
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            try {
                SipEngine.destroy(expectedGeneration = destroyGen)
            } catch (_: Exception) {}
        }
        scope.cancel()
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // If the user swiped the app away from recents, keep the service running
        // to continue receiving calls (this is a VoIP app).
        // But if the app was explicitly exited via the Exit button,
        // the service is stopped before this is called.
        if (!isExplicitStop &&
            !SipKeepAliveScheduler.isExplicitlyStopped(this) &&
            activeConfigs.values.any { it.isEnabled }
        ) {
            val enabled = activeConfigs.values.filter { it.isEnabled }
            val netKind = SipKeepAliveScheduler.detectNetworkKind(this)
            val allTcpOrTls = enabled.all { it.transport == Transport.TCP || it.transport == Transport.TLS }
            val interval = SipKeepAlivePolicy.computeWakeIntervalMs(
                hasActiveCall = false,
                hasRegisteredAccount = enabled.any { it.regStatus == RegStatus.REGISTERED },
                isConnected = netKind != SipRegistrationPolicy.NetworkKind.OFFLINE,
                networkKind = netKind,
                allRegisteredUseTcpOrTls = allTcpOrTls
            )
            SipKeepAliveScheduler.scheduleNextAlarm(this, interval, exact = false)
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
