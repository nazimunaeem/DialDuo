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
import com.ipdial.data.repository.AccountRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class SipService : Service() {

    companion object {
        fun start(context: Context, delayStartForeground: Boolean = false) {
            if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                Log.w("SipService", "Cannot start SIP service: RECORD_AUDIO permission not granted")
                return
            }
            val intent = Intent(context, SipService::class.java).apply {
                action = ACTION_START
                if (delayStartForeground) {
                    putExtra("delayStartForeground", true)
                }
            }
            if (delayStartForeground) {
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
                context.startService(intent)
            } catch (e: Exception) {
                Log.d("SipService", "checkRegistration startService skipped: ${e.message}")
            }
        }

        fun silenceRinger(context: Context) {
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

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var deferForegroundJob: kotlinx.coroutines.Job? = null
    private lateinit var audioManager: AudioManager
    private lateinit var repo: AccountRepository
    private lateinit var contactsRepo: com.ipdial.data.repository.ContactsRepository
    private val activeConfigs = java.util.concurrent.ConcurrentHashMap<String, com.ipdial.data.model.SipAccount>()
    private val registrationMutex = kotlinx.coroutines.sync.Mutex()
    private val retryAttempts = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val retryJobs = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()
    private val registeringSinceMs = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private var isConnected = false
    @Volatile private var lastNetworkKey: String? = null
    private var networkChangeJob: kotlinx.coroutines.Job? = null
    private var defaultNetworkCallback: ConnectivityManager.NetworkCallback? = null

    private lateinit var wakeLockManager: SipWakeLockManager
    private lateinit var ringtonePlayer: SipRingtonePlayer
    private lateinit var audioRouter: SipAudioRouter
    private lateinit var incomingCallHandler: SipIncomingCallHandler

    private var lastWasConfirmed = false
    private var lastWasHdAudio = false
    private var callStartTime = 0L
    @Volatile private var lastSession: com.ipdial.data.model.CallSession? = null
    private var autoRecordedCallId = -1
    private var vibratedForCallId = -1
    private val authFailedAccounts = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    private fun isPermanentAuthFailure(statusCode: Int) =
        SipRegistrationPolicy.isPermanentAuthFailure(statusCode)

    private fun isNetworkAvailable(cm: ConnectivityManager): Boolean {
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun buildNetworkKey(
        cm: ConnectivityManager,
        network: Network? = cm.activeNetwork,
        capsOverride: android.net.NetworkCapabilities? = null,
        linkOverride: android.net.LinkProperties? = null
    ): String? {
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
        return "${target.networkHandle}|v=$validated|t=$transports|a=$addrs"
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

    override fun onCreate() {
        super.onCreate()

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
        ringtonePlayer = SipRingtonePlayer(this, audioManager, repo)
        audioRouter = SipAudioRouter(this, audioManager)
        SipEngine.audioRouter = audioRouter
        incomingCallHandler = SipIncomingCallHandler(this, scope, repo, contactsRepo, wakeLockManager)

        // Keep CPU awake for background SIP network stack and NAT keepalives
        wakeLockManager.acquireWakeLock()

        TelecomHelper.registerPhoneAccount(applicationContext)

        SipEngine.onIncomingCall = { session ->
            incomingCallHandler.handle(session)
        }

        SipEngine.onOutgoingCallStarted = { session ->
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
                com.ipdial.data.repository.CallLogRepository.getInstance(applicationContext).insert(entry)
            }
        }

        SipEngine.onCallDisconnected = { callId ->
            Log.d("SipService", "onCallDisconnected: callId=$callId — stopping ringtone/vibration and dismissing incoming UI")
            SipEngine.setDndActive(false)
            ringtonePlayer.stopRingtone()
            cancelIncomingNotification(this)

            // Removed the force-null of SipEngine._callSession here: SipCallDelegate
            // owns session teardown via scheduleSessionNull(), which keeps the session
            // alive briefly (2s for 486/487 busy) so the busy tone plays before the
            // screen closes. Force-nulling here raced that delay and cut it to zero.
        }

        scope.launch {
            withContext(Dispatchers.Main) {
                SipEngine.init(applicationContext)
            }

            try {
                contactsRepo.buildNumberIndex()
                Log.d("SipService", "Contact number index built")
            } catch (e: Exception) {
                Log.e("SipService", "Failed to build contact number index", e)
            }

            registerDefaultNetworkCallback()
            registerAccountsFromDataStore()
        }

        observeCallState()

        scope.launch {
            while (true) {
                delay(10_000)
                try {
                    SipEngine.nullSessionIfStale()
                } catch (_: Throwable) {}
            }
        }
    }

    private fun registerDefaultNetworkCallback() {
        val connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val initialNet = connectivityManager.activeNetwork
        val initiallyConnected = isNetworkAvailable(connectivityManager)
        isConnected = initiallyConnected
        lastNetworkKey = if (initiallyConnected) buildNetworkKey(connectivityManager, initialNet) else null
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
                    networkChangeJob?.cancel()
                    isConnected = false
                    lastNetworkKey = null
                    retryJobs.values.forEach { it.cancel() }
                    retryJobs.clear()
                    registeringSinceMs.clear()
                    scope.launch(Dispatchers.IO) {
                        val freshAccounts = repo.accounts.first()
                        freshAccounts.filter { it.isEnabled }.forEach {
                            repo.updateRegStatus(it.id, RegStatus.ERROR, "Offline (no internet)")
                        }
                    }
                } else {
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
        networkChangeJob?.cancel()
        networkChangeJob = scope.launch(Dispatchers.IO) {
            delay(SipRegistrationPolicy.NETWORK_CHANGE_DEBOUNCE_MS)
            val activeNet = cm.activeNetwork ?: network
            val online = isNetworkAvailable(cm)
            isConnected = online
            if (!online || activeNet == null) return@launch

            val nextKey = buildNetworkKey(cm, activeNet, capsOverride, linkOverride)
            val prevKey = lastNetworkKey
            val networkChanged = prevKey != null && nextKey != null && prevKey != nextKey

            registrationMutex.withLock {
                val freshAccounts = repo.accounts.first()
                val enabledAccounts = freshAccounts.filter { it.isEnabled }
                if (enabledAccounts.isEmpty()) {
                    lastNetworkKey = nextKey
                    return@withLock
                }

                val hasUnregisteredOrMissing = enabledAccounts.any {
                    it.regStatus != RegStatus.REGISTERED || !SipEngine.accountConfigs.containsKey(it.id)
                }
                val shouldReconnect = SipRegistrationPolicy.shouldReconnectOnNetworkTransition(
                    prevNetworkKey = prevKey,
                    nextNetworkKey = nextKey,
                    isOnline = online,
                    hasUnregisteredOrMissingAccount = hasUnregisteredOrMissing
                )
                lastNetworkKey = nextKey
                if (!shouldReconnect) return@withLock

                if (networkChanged || prevKey == null) {
                    // Reset auth-failed & backoff counters when actually switching networks
                    // or coming back online so accounts get a fresh start.
                    authFailedAccounts.clear()
                    retryAttempts.clear()
                    retryJobs.values.forEach { it.cancel() }
                    retryJobs.clear()
                }

                Log.d(
                    "SipService",
                    "Network recovery triggered (prevKey=$prevKey, nextKey=$nextKey, networkChanged=$networkChanged, missingOrUnreg=$hasUnregisteredOrMissing)"
                )
                wakeLockManager.acquireRegistrationWakeLock()

                val now = System.currentTimeMillis()
                val hasActiveCall = SipEngine.callSession.value != null &&
                    SipEngine.callSession.value?.state != CallState.DISCONNECTED

                if (hasActiveCall) {
                    Log.d("SipService", "Active call during network change — re-registering registration only, preserving call media")
                    enabledAccounts.forEach { account ->
                        registeringSinceMs[account.id] = now
                        repo.updateRegStatus(account.id, RegStatus.REGISTERING, "Registering...")
                    }
                    SipEngine.handleIpChange()
                } else if (networkChanged && SipEngine.accountConfigs.isNotEmpty()) {
                    enabledAccounts.forEach { account ->
                        registeringSinceMs[account.id] = now
                        repo.updateRegStatus(account.id, RegStatus.REGISTERING, "Registering...")
                    }
                    SipEngine.reconnectOnNetworkChange(activeNet, applicationContext)
                    enabledAccounts.forEach { account ->
                        activeConfigs[account.id] = account
                        if (!SipEngine.accountConfigs.containsKey(account.id)) {
                            SipEngine.addAccount(account)
                        }
                    }
                } else {
                    enabledAccounts.forEach { account ->
                        if (account.regStatus != RegStatus.REGISTERED || !SipEngine.accountConfigs.containsKey(account.id)) {
                            registeringSinceMs[account.id] = now
                            activeConfigs[account.id] = account
                            repo.updateRegStatus(account.id, RegStatus.REGISTERING, "Registering...")
                            SipEngine.reregisterAccount(
                                account,
                                forceRecreate = !SipEngine.accountConfigs.containsKey(account.id) || account.regStatus == RegStatus.ERROR
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val delayFg = intent?.getBooleanExtra("delayStartForeground", false) ?: false

        if (delayFg) {
            Log.d("SipService", "onStartCommand with delayStartForeground — deferring FGS promotion")
            deferForegroundJob?.cancel()
            deferForegroundJob = scope.launch {
                while (true) {
                    if (com.ipdial.AppState.isForeground) {
                        Log.d("SipService", "App is now foreground, promoting to FGS")
                        startServiceForeground()
                        break
                    }
                    delay(500)
                }
            }
        } else {
            startServiceForeground()
        }

        when (intent?.action) {
            ACTION_ANSWER -> {
                val callId = intent.getIntExtra("callId", -1)
                if (SipEngine.callSession.value == null && com.ipdial.service.sim.SimCallManager.hasActiveCall()) {
                    com.ipdial.service.sim.SimCallManager.answerCall()
                } else {
                    SipEngine.answerCall(callId)
                    audioRouter.routeAudioToEarpiece()
                }
                cancelIncomingNotification(this)
                val fullIntent = IncomingCallPresentationHelper.buildIncomingCallActivityIntent(
                    context = this,
                    isIncomingRinging = false,
                    callId = callId
                )
                try {
                    startActivity(fullIntent)
                } catch (e: Exception) {
                    Log.e("SipService", "Failed to start MainActivity on answer", e)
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
                }
                cancelIncomingNotification(this)
            }
            "ACTION_STOP_BANNER" -> {
                cancelIncomingNotification(this)
            }
            ACTION_SILENCE_RINGER -> {
                Log.d("SipService", "ACTION_SILENCE_RINGER: silencing ringtone and vibration")
                if (::ringtonePlayer.isInitialized) {
                    ringtonePlayer.stopRingtone()
                }
                com.ipdial.service.sim.SimCallManager.silenceRinger()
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
                } else {
                    val session = SipEngine.callSession.value
                    val id = if (callId >= 0) callId else session?.callId ?: -1
                    val cause = CallHangupResolver.resolveDisconnectCause(session)
                    SipEngine.hangupCall(id)
                    if (id != -1) {
                        SipConnectionService.disconnectCall(id, cause)
                    }
                }
            }
            ACTION_CHECK_REGISTRATION -> {
                scope.launch(Dispatchers.IO) {
                    checkAndHealRegistrationsNow("resume check")
                }
            }
            ACTION_STOP -> stopSelf()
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

                            withContext(Dispatchers.Main) {
                                SipEngine.makeCall(acc.id, finalUri)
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

    private fun registerAccountsFromDataStore() {
        scope.launch {
            repo.accounts.collect { accounts ->
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                val hasNet = isNetworkAvailable(cm)
                isConnected = hasNet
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
                            val active = activeConfigs[account.id]
                            val configChanged = SipRegistrationPolicy.hasAccountRegistrationConfigChanged(active, account)
                            val missingInEngine = hasNet && !SipEngine.accountConfigs.containsKey(account.id)

                            if (configChanged || (missingInEngine && account.id !in authFailedAccounts && account.regStatus != RegStatus.REGISTERING)) {
                                authFailedAccounts.remove(account.id)
                                retryAttempts.remove(account.id)
                                retryJobs.remove(account.id)?.cancel()
                                activeConfigs[account.id] = account
                                if (hasNet) {
                                    wakeLockManager.acquireRegistrationWakeLock()
                                    registeringSinceMs[account.id] = System.currentTimeMillis()
                                    repo.updateRegStatus(account.id, RegStatus.REGISTERING, "Registering...")
                                    SipEngine.addAccount(account)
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
                            if (activeConfigs.containsKey(account.id) || SipEngine.accountConfigs.containsKey(account.id)) {
                                activeConfigs.remove(account.id)
                                SipEngine.removeAccount(account.id)
                            }
                            if (account.regStatus != RegStatus.UNREGISTERED) {
                                repo.updateRegStatus(account.id, RegStatus.UNREGISTERED, "Disabled")
                            }
                        }
                    }
                }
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
            SipEngine.registrationEvents.collect { event ->
                val (accountId, status, statusCode, reason) = event
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                val hasNet = isNetworkAvailable(cm)
                isConnected = hasNet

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
                        retryAttempts.remove(accountId)
                        registeringSinceMs.remove(accountId)
                        if (authFailedAccounts.remove(accountId)) {
                            Log.i("SipService", "Account $accountId re-registered, removed from auth-failed watchlist")
                        }
                    }
                    effectiveStatus == RegStatus.REGISTERING -> {
                        authFailedAccounts.remove(accountId)
                        registeringSinceMs.putIfAbsent(accountId, System.currentTimeMillis())
                    }
                    effectiveStatus == RegStatus.ERROR && isPermanentAuthFailure(statusCode) -> {
                        registeringSinceMs.remove(accountId)
                        retryAttempts.remove(accountId)
                        authFailedAccounts.add(accountId)
                        Log.w("SipService", "Account $accountId permanent auth failure (code=$statusCode, reason=$reason). Pausing auto-retry until credentials change.")
                    }
                    effectiveStatus == RegStatus.UNREGISTERED || effectiveStatus == RegStatus.ERROR -> {
                        registeringSinceMs.remove(accountId)
                        authFailedAccounts.remove(accountId)
                        if (!hasNet) return@collect
                        val accounts = repo.accounts.first()
                        val targetAcc = accounts.firstOrNull { it.id == accountId }
                        if (targetAcc != null && targetAcc.isEnabled) {
                            val attempt = (retryAttempts[accountId] ?: 0) + 1
                            retryAttempts[accountId] = attempt
                            val retryDelayMs = SipRegistrationPolicy.computeRetryDelayMs(attempt)
                            Log.w(
                                "SipService",
                                "Account $accountId $effectiveStatus (code=$statusCode, reason=$reason). Scheduling retry #$attempt in ${retryDelayMs}ms."
                            )
                            retryJobs[accountId] = scope.launch retry@{
                                delay(retryDelayMs)
                                if (!isNetworkAvailable(cm)) {
                                    repo.updateRegStatus(accountId, RegStatus.ERROR, "Offline (no internet)")
                                    return@retry
                                }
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
                                        wakeLockManager.acquireRegistrationWakeLock()
                                        registeringSinceMs[accountId] = System.currentTimeMillis()
                                        repo.updateRegStatus(accountId, RegStatus.REGISTERING, "Registering...")
                                        if (!hasActiveCall && !otherHealthyRegistered && attempt >= 2 &&
                                            SipRegistrationPolicy.isTransientTransportFailure(statusCode)
                                        ) {
                                            Log.i("SipService", "Rebuilding PJSIP transports after repeated network error ($statusCode) for $accountId")
                                            SipEngine.reconnectOnNetworkChange(cm.activeNetwork, applicationContext)
                                            if (!SipEngine.accountConfigs.containsKey(accountId)) {
                                                SipEngine.addAccount(freshAcc)
                                            }
                                        } else {
                                            val forceRebuild = attempt >= 2 ||
                                                !SipEngine.accountConfigs.containsKey(accountId) ||
                                                SipRegistrationPolicy.isTransientTransportFailure(statusCode)
                                            Log.i("SipService", "Retrying account $accountId (attempt=$attempt, forceRebuild=$forceRebuild)")
                                            SipEngine.reregisterAccount(freshAcc, forceRecreate = forceRebuild)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        scope.launch {
            while (true) {
                delay(25_000)
                try {
                    checkAndHealRegistrationsNow("keep-alive")
                } catch (e: Exception) {
                    Log.e("SipService", "Keep-alive loop error", e)
                }
            }
        }
    }

    private suspend fun checkAndHealRegistrationsNow(source: String) {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val hasNet = isNetworkAvailable(cm)
        isConnected = hasNet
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

        val now = System.currentTimeMillis()
        registrationMutex.withLock {
            for (account in enabledAccounts) {
                if (account.id in authFailedAccounts) continue

                val isStuckRegistering = account.regStatus == RegStatus.REGISTERING &&
                    SipRegistrationPolicy.isRegisteringStuck(registeringSinceMs[account.id], now)

                if (account.regStatus == RegStatus.REGISTERED && SipEngine.accountConfigs.containsKey(account.id)) {
                    continue
                }
                if (account.regStatus == RegStatus.REGISTERING && !isStuckRegistering && SipEngine.accountConfigs.containsKey(account.id)) {
                    continue
                }
                if (retryJobs[account.id]?.isActive == true && !isStuckRegistering) {
                    continue
                }

                Log.d(
                    "SipService",
                    "$source: Recovering account ${account.id} (status=${account.regStatus}, stuck=$isStuckRegistering, inEngine=${SipEngine.accountConfigs.containsKey(account.id)})"
                )
                wakeLockManager.acquireRegistrationWakeLock()
                registeringSinceMs[account.id] = now
                repo.updateRegStatus(account.id, RegStatus.REGISTERING, "Registering...")
                SipEngine.reregisterAccount(
                    account,
                    forceRecreate = isStuckRegistering || !SipEngine.accountConfigs.containsKey(account.id)
                )
            }
        }
    }

    private fun observeCallState() {
        scope.launch {
            SipEngine.callSession.collect { session ->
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
                        // Task 7 — TURN/media failure graceful degradation: if the call
                        // was torn down because its media transport errored (ICE/TURN
                        // allocation failure, relay quota exhausted, UDP blocked), show
                        // a clear user-visible message rather than letting the call
                        // screen just vanish / silently fail. Only set for calls that
                        // actually needed the relay — direct calls never hit this.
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
                            com.ipdial.data.repository.CallLogRepository.getInstance(applicationContext).insert(entry)
                        }
                        if (entry.missed) {
                            showMissedCallNotification(this@SipService, sessionToLog.remoteDisplayName, sessionToLog.remoteUri)
                        }
                    }
                    ringtonePlayer.stopRingtone()
                    audioRouter.restoreAudio()

                    if (sessionToLog != null) {
                        wakeLockManager.releaseCallWakeLocks()
                        cancelIncomingNotification(this@SipService)
                        SipConnectionService.disconnectCall(sessionToLog.callId)
                    } else {
                        wakeLockManager.releaseCallWakeLocks()
                    }
                    lastWasConfirmed = false
                    lastWasHdAudio = false
                    callStartTime = 0
                    activeCallStartTime = 0L
                    lastSession = null
                    autoRecordedCallId = -1
                    vibratedForCallId = -1

                    val idleType = if (Build.VERSION.SDK_INT >= 34) {
                        1073741824 // ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                    } else {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    }
                    updateForegroundType(idleType)
                } else {
                    val stateChanged = session.state != lastSession?.state
                    val speakerChanged = session.isSpeaker != lastSession?.isSpeaker

                    lastSession = session
                    if (CallAudioQualityHelper.isSessionHdAudio(session)) {
                        lastWasHdAudio = true
                    }

                    audioManager.isMicrophoneMute = session.isMuted

                    when (session.state) {
                        // INCOMING fires on the PJSIP worker thread while the session is
                        // created on the app PjsipThread; if those race, the StateFlow
                        // collector can skip INCOMING (180 is answered immediately, so the
                        // value lands on EARLY). Handle both as "ringing" for an incoming
                        // call so the ringtone/wake locks/notification are never skipped.
                        CallState.INCOMING,
                        CallState.EARLY -> if (session.direction == CallDirection.INCOMING) {
                            if (audioManager.mode != AudioManager.MODE_NORMAL) {
                                audioManager.mode = AudioManager.MODE_NORMAL
                            }
                            ringtonePlayer.playRingtone()
                            wakeLockManager.acquireWakeLockForIncoming()
                            wakeLockManager.acquireWakeLock()
                            updateForegroundType(ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL)
                            if (speakerChanged) {
                                audioRouter.routeAudioToSpeaker(session.isSpeaker)
                            }
                        } else {
                            applyActiveCallProgress(session, stateChanged, speakerChanged)
                        }
                        CallState.CONFIRMED -> {
                            updateForegroundType(ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL)
                            if (audioManager.mode != AudioManager.MODE_IN_COMMUNICATION) {
                                audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                            }
                            audioManager.isMicrophoneMute = session.isMuted
                            ringtonePlayer.stopRingtone()

                            if (vibratedForCallId != session.callId && !SipEngine.isDndActive()) {
                                vibratedForCallId = session.callId
                                triggerCallConnectVibration()
                            }

                            if (stateChanged || speakerChanged) {
                                scope.launch {
                                    if (stateChanged) delay(300)
                                    audioRouter.routeAudioToDefault()
                                    // Give the OS 150 ms to switch the physical audio
                                    // device (setCommunicationDevice is asynchronous on
                                    // many OEMs), then tell PJSIP to re-open its
                                    // AudioRecord/AudioTrack so it captures from the
                                    // new device instead of the old one.
                                    if (speakerChanged) {
                                        delay(150)
                                        val callId = SipEngine.callSession.value?.callId ?: -1
                                        if (callId >= 0) {
                                            SipEngine.reconnectAudioPathForCall(callId)
                                        }
                                    }
                                }
                            }

                            wakeLockManager.acquireWakeLock()
                            if (!com.ipdial.AppState.disableProximitySensor) {
                                wakeLockManager.acquireProximityWakeLock()
                            }
                            lastWasConfirmed = true
                            if (callStartTime == 0L) {
                                callStartTime = System.currentTimeMillis()
                                activeCallStartTime = callStartTime
                            }
                            updateForegroundType(ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL)
                            autoStartRecordingIfEnabled(session)

                            if (!com.ipdial.AppState.isForeground) {
                                showCallNotificationStatic(this@SipService, session.remoteDisplayName, session.callId)
                            }
                        }
                        CallState.CALLING, CallState.CONNECTING -> {
                            applyActiveCallProgress(session, stateChanged, speakerChanged)
                        }
                        else -> {
                            if (speakerChanged) {
                                audioRouter.routeAudioToDefault()
                            }
                        }
                    }
                }
            }
        }
    }

    /** Applies the dialing/progress handling for OUTGOING calls (CALLING / EARLY / CONNECTING). */
    private fun applyActiveCallProgress(
        session: com.ipdial.data.model.CallSession,
        stateChanged: Boolean,
        speakerChanged: Boolean
    ) {
        if (audioManager.mode != AudioManager.MODE_IN_COMMUNICATION) {
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        }
        if (stateChanged || speakerChanged) {
            audioRouter.routeAudioToDefault()
        }
        wakeLockManager.acquireWakeLock()
        if (!com.ipdial.AppState.disableProximitySensor) {
            wakeLockManager.acquireProximityWakeLock()
        }
        updateForegroundType(ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL)

        if (!com.ipdial.AppState.isForeground) {
            showCallNotificationStatic(this@SipService, session.remoteDisplayName, session.callId)
        }
    }

    private suspend fun autoStartRecordingIfEnabled(session: com.ipdial.data.model.CallSession) {
        try {
            if (autoRecordedCallId == session.callId) return
            if (session.isRecording || session.isRecordingPending) return

            val enabled = repo.autoRecordEnabled.first()
            if (!enabled) return

            autoRecordedCallId = session.callId
            Log.d("SipService", "Auto-recording call ${session.callId}")
            RecordingManager.startRecording(applicationContext, session)
        } catch (e: Exception) {
            Log.e("SipService", "Auto-record failed: ${e.message}", e)
        }
    }

    private fun startServiceForeground() {
        try {
            val notification = buildServiceNotification(this)
            val initialType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val hasActiveCall = SipEngine.callSession.value?.state != null && SipEngine.callSession.value?.state != CallState.DISCONNECTED
                if (hasActiveCall) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
                } else if (Build.VERSION.SDK_INT >= 34) {
                    1073741824 // ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                }
            } else 0

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        androidx.core.app.ServiceCompat.startForeground(
                            this,
                            NOTIF_ID_SERVICE,
                            notification,
                            initialType
                        )
                    } else {
                        startForeground(NOTIF_ID_SERVICE, notification, initialType)
                    }
                    Log.d("SipService", "Started FGS with type $initialType")
                } catch (e: Exception) {
                    Log.w("SipService", "Failed to start FGS with type $initialType: ${e.message}")
                    try {
                        startForeground(NOTIF_ID_SERVICE, notification)
                    } catch (lastEx: Exception) {
                        Log.e("SipService", "Absolute FGS failure", lastEx)
                    }
                }
            } else {
                startForeground(NOTIF_ID_SERVICE, notification)
            }
        } catch (e: Throwable) {
            Log.e("SipService", "startServiceForeground failed", e)
            // Never stay alive as a service started via startForegroundService()
            // without having promoted itself to foreground. The system would kill
            // the whole process anyway via ForegroundServiceDidNotStartInTimeException.
            try {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } catch (_: Throwable) {
            }
            stopSelf()
        }
    }

    private fun updateForegroundType(type: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    androidx.core.app.ServiceCompat.startForeground(
                        this,
                        NOTIF_ID_SERVICE,
                        buildServiceNotification(this),
                        type
                    )
                } else {
                    startForeground(NOTIF_ID_SERVICE, buildServiceNotification(this), type)
                }
            } catch (e: Exception) {
                Log.e("SipService", "Failed to update FGS type to $type", e)
            }
        }
    }

    override fun onDestroy() {
        defaultNetworkCallback?.let { cb ->
            try {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                cm.unregisterNetworkCallback(cb)
            } catch (_: Throwable) {}
            defaultNetworkCallback = null
        }
        networkChangeJob?.cancel()
        retryJobs.values.forEach { it.cancel() }
        retryJobs.clear()
        if (::ringtonePlayer.isInitialized) {
            ringtonePlayer.stopRingtone()
        }
        if (::wakeLockManager.isInitialized) {
            wakeLockManager.releaseWakeLock()
        }
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            try {
                SipEngine.destroy()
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
        super.onTaskRemoved(rootIntent)
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
