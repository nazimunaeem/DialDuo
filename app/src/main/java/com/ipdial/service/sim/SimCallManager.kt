package com.ipdial.service.sim

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.os.OutcomeReceiver
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import android.telecom.CallEndpointException
import android.telecom.InCallService
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.util.Log
import androidx.core.content.ContextCompat
import com.ipdial.AppState
import com.ipdial.data.model.AudioDeviceMode
import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallLegInfo
import com.ipdial.data.model.CallLogEntry
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState
import com.ipdial.data.model.CallTransport
import com.ipdial.data.model.ConferenceUiState
import com.ipdial.data.repository.AccountRepository
import com.ipdial.data.repository.CallLogRepository
import com.ipdial.data.repository.ContactsRepository
import com.ipdial.service.CallAudioQualityHelper
import com.ipdial.service.CallConferencePolicy
import com.ipdial.service.CallPresentationPolicy
import com.ipdial.service.CallPresentationTracker
import com.ipdial.service.IncomingCallPresentationHelper
import com.ipdial.service.SipRingtonePlayer
import com.ipdial.service.SipWakeLockManager
import com.ipdial.service.activeCallStartTime
import com.ipdial.service.cancelIncomingNotification
import com.ipdial.service.createNotificationChannels
import com.ipdial.service.showCallNotificationStatic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Manages active cellular SIM calls and carrier conferences delivered by Telecom to
 * [SimInCallService], exposing unified [CallSession], [ConferenceUiState], and audio state
 * for DialDuo's Compose call UI.
 */
object SimCallManager {

    private const val TAG = "SimCallManager"
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val callIdSeq = AtomicInteger(10000)

    private data class TrackedSimCall(
        val call: Call,
        val callId: Int,
        val callLogId: String,
        val direction: CallDirection,
        val startedAtMs: Long,
        @Volatile var confirmedAtMs: Long = 0L,
        @Volatile var wasConfirmed: Boolean = false,
        @Volatile var wasHdAudio: Boolean = false,
        @Volatile var wasForwarded: Boolean = false,
        @Volatile var forwardedNumber: String = "",
        @Volatile var logged: Boolean = false,
        @Volatile var resolvedDisplayName: String = "",
        @Volatile var lineLabel: String = "SIM",
        @Volatile var vibrated: Boolean = false,
        @Volatile var callWaitingTonePlayed: Boolean = false,
        val callback: Call.Callback
    )

    @Volatile private var inCallService: InCallService? = null
    private val trackedCalls = ConcurrentHashMap<Call, TrackedSimCall>()
    private val silencedCallIds = ConcurrentHashMap.newKeySet<Int>()
    @Volatile private var ringtonePlayer: SipRingtonePlayer? = null
    @Volatile private var wakeLockManager: SipWakeLockManager? = null
    @Volatile private var appContext: Context? = null
    @Volatile private var lastAudioMuted: Boolean = false
    @Volatile private var supportedRouteMask: Int = CallAudioState.ROUTE_EARPIECE or CallAudioState.ROUTE_SPEAKER
    @Volatile private var availableEndpoints: List<CallEndpoint> = emptyList()
    @Volatile private var currentCallEndpoint: CallEndpoint? = null

    @Volatile private var pendingOutgoingNumber: String = ""
    @Volatile private var pendingOutgoingHandle: PhoneAccountHandle? = null
    @Volatile private var pendingOutgoingAtMs: Long = 0L
    @Volatile private var pendingPreviewCanceled: Boolean = false
    private var pendingPreviewWatchdogJob: kotlinx.coroutines.Job? = null
    private val clearLock = Any()

    private val _callSession = MutableStateFlow<CallSession?>(null)
    val callSession: StateFlow<CallSession?> = _callSession.asStateFlow()

    private val _simConferenceState = MutableStateFlow(ConferenceUiState())
    val simConferenceState: StateFlow<ConferenceUiState> = _simConferenceState.asStateFlow()

    private val _pendingAccountSelection = MutableStateFlow<PendingSimSelection?>(null)
    val pendingAccountSelection: StateFlow<PendingSimSelection?> = _pendingAccountSelection.asStateFlow()

    private val _audioDeviceMode = MutableStateFlow(AudioDeviceMode.EARPIECE)
    val audioDeviceMode: StateFlow<AudioDeviceMode> = _audioDeviceMode.asStateFlow()

    private val _hasBluetoothDevice = MutableStateFlow(false)
    val hasBluetoothDevice: StateFlow<Boolean> = _hasBluetoothDevice.asStateFlow()

    private val _bluetoothDeviceName = MutableStateFlow<String?>(null)
    val bluetoothDeviceName: StateFlow<String?> = _bluetoothDeviceName.asStateFlow()

    private val _hasWiredHeadset = MutableStateFlow(false)
    val hasWiredHeadset: StateFlow<Boolean> = _hasWiredHeadset.asStateFlow()

    fun hasActiveCall(): Boolean {
        val session = _callSession.value
        val hasTrackedLive = trackedCalls.keys.any(::isCallLive)
        return (hasTrackedLive || session != null) &&
            session != null &&
            session.state != CallState.DISCONNECTED &&
            session.state != CallState.IDLE
    }

    fun hasLiveTelecomCall(): Boolean =
        inCallService != null && trackedCalls.keys.any(::isCallLive)

    fun recordPendingOutgoing(number: String, handle: PhoneAccountHandle) {
        pendingOutgoingNumber = number
        pendingOutgoingHandle = handle
        pendingOutgoingAtMs = System.currentTimeMillis()
        pendingPreviewCanceled = false
    }

    fun startPendingOutgoingPreview(
        ctx: Context,
        number: String,
        displayName: String,
        simLine: SimLine
    ) {
        if (trackedCalls.keys.any(::isCallLive)) return
        pendingPreviewCanceled = false
        pendingPreviewWatchdogJob?.cancel()
        val callId = callIdSeq.incrementAndGet()
        val callLogId = UUID.randomUUID().toString()
        val previewSession = CallSession(
            callId = callId,
            accountId = simLine.id,
            remoteUri = number,
            remoteDisplayName = displayName.ifBlank { number },
            direction = CallDirection.OUTGOING,
            state = CallState.CALLING,
            isOnHold = false,
            callLogId = callLogId,
            startedAtMs = System.currentTimeMillis(),
            transport = CallTransport.SIM,
            lineLabel = simLine.label
        )
        _callSession.value = previewSession
        CallPresentationTracker.onCallStarted(
            session = previewSession,
            isMainActivityForeground = AppState.isMainActivityActive
        )
        pendingPreviewWatchdogJob = scope.launch {
            delay(8_000L)
            if (trackedCalls.keys.none(::isCallLive) && _callSession.value?.callId == callId) {
                cancelPendingOutgoingPreview()
            }
        }
    }

    fun cancelPendingOutgoingPreview() {
        pendingPreviewWatchdogJob?.cancel()
        pendingPreviewWatchdogJob = null
        if (trackedCalls.keys.none(::isCallLive)) {
            pendingPreviewCanceled = true
            _callSession.value = null
            _simConferenceState.value = ConferenceUiState()
            appContext?.let { cancelIncomingNotification(it) }
            CallPresentationTracker.onCallEndedCleanup()
        }
    }

    fun selectPhoneAccount(handle: PhoneAccountHandle) {
        val pendingId = _pendingAccountSelection.value?.callId
        val target = trackedCalls.values.firstOrNull { it.callId == pendingId }?.call
            ?: resolvePrimaryLiveCall()
        _pendingAccountSelection.value = null
        if (target == null) return
        try {
            target.phoneAccountSelected(handle, false)
            val ctx = appContext
            if (ctx != null) {
                val resolvedLabel = SimPhoneAccountHelper.resolveLabelForHandle(ctx, handle)
                trackedCalls[target]?.let { it.lineLabel = resolvedLabel }
                rebuildSimState(ctx)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "selectPhoneAccount failed: ${t.message}", t)
        }
    }

    fun cancelAccountSelection() {
        _pendingAccountSelection.value = null
        hangup()
    }

    fun onServiceBound(service: InCallService) {
        inCallService = service
        val ctx = service.applicationContext
        appContext = ctx
        try {
            createNotificationChannels(ctx)
        } catch (_: Throwable) {}
        if (ringtonePlayer == null) {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (am != null) {
                val repo = AccountRepository(ctx)
                ringtonePlayer = SipRingtonePlayer(ctx, am, repo) {
                    silenceRinger(ctx)
                }
            }
        }
    }

    fun onServiceUnbound(service: InCallService) {
        if (inCallService === service) {
            inCallService = null
        }
    }

    fun onCallAdded(service: InCallService, call: Call) {
        onServiceBound(service)
        if (trackedCalls.containsKey(call)) return
        val ctx = service.applicationContext
        ensureCallTracked(ctx, call, reusePendingPreview = true)
    }

    private fun ensureCallTracked(
        ctx: Context,
        call: Call,
        reusePendingPreview: Boolean = false
    ): TrackedSimCall? {
        trackedCalls[call]?.let { return it }

        val rawState = getTelecomState(call)
        val number = extractNumber(call)
        val isConf = isConferenceCall(call)
        if (!isConf && (UssdHelper.isUssdCode(number) ||
                rawState == Call.STATE_DISCONNECTED ||
                rawState == Call.STATE_DISCONNECTING)
        ) {
            Log.d(TAG, "Ignoring transient USSD/disconnected Telecom call: number=$number state=$rawState")
            if (trackedCalls.isEmpty()) cancelPendingOutgoingPreview()
            return null
        }

        val direction = resolveDirection(call, rawState)
        if (!isConf && pendingPreviewCanceled && direction == CallDirection.OUTGOING &&
            (System.currentTimeMillis() - pendingOutgoingAtMs) in 0L..5_000L
        ) {
            pendingPreviewCanceled = false
            try { call.disconnect() } catch (_: Throwable) {}
            return null
        }
        pendingPreviewCanceled = false
        pendingPreviewWatchdogJob?.cancel()
        pendingPreviewWatchdogJob = null

        val existingPreview = if (reusePendingPreview && !isConf) {
            _callSession.value?.takeIf {
                trackedCalls.isEmpty() &&
                    it.transport == CallTransport.SIM &&
                    it.direction == CallDirection.OUTGOING &&
                    direction == CallDirection.OUTGOING
            }
        } else null

        val callerDisplay = if (isConf) {
            "Conference Call"
        } else {
            call.details?.callerDisplayName?.takeIf { it.isNotBlank() }
                ?: existingPreview?.remoteDisplayName?.takeIf { it.isNotBlank() }
                ?: number
        }
        val lineLabel = SimPhoneAccountHelper.resolveLabelForHandle(ctx, call.details?.accountHandle)
            .takeIf { it.isNotBlank() && it != "SIM" }
            ?: existingPreview?.lineLabel
            ?: SimPhoneAccountHelper.resolveLabelForHandle(ctx, call.details?.accountHandle)
        val callId = existingPreview?.callId ?: callIdSeq.incrementAndGet()
        val callLogId = existingPreview?.callLogId ?: UUID.randomUUID().toString()
        val startedAtMs = existingPreview?.startedAtMs ?: System.currentTimeMillis()
        val isHd = CallAudioQualityHelper.isTelecomHdAudio(call.details)
        val initialForwarding = CallForwardingHelper.extractFromDetails(call.details)

        val callback = object : Call.Callback() {
            override fun onStateChanged(cbCall: Call, state: Int) {
                handleCallStateChanged(ctx, cbCall, state)
            }

            override fun onDetailsChanged(cbCall: Call, details: Call.Details?) {
                handleCallDetailsChanged(ctx, cbCall, details)
            }

            override fun onConnectionEvent(cbCall: Call, event: String?, extras: Bundle?) {
                handleCallConnectionEvent(ctx, cbCall, event, extras)
            }

            override fun onChildrenChanged(cbCall: Call, children: MutableList<Call>?) {
                children?.forEach { child ->
                    if (isCallLive(child) && !trackedCalls.containsKey(child)) {
                        ensureCallTracked(ctx, child, reusePendingPreview = false)
                    }
                }
                rebuildSimState(ctx)
                updateNotificationIfNeeded(ctx)
            }

            override fun onConferenceableCallsChanged(cbCall: Call, conferenceableCalls: MutableList<Call>?) {
                rebuildSimState(ctx)
            }
        }

        val tracked = TrackedSimCall(
            call = call,
            callId = callId,
            callLogId = callLogId,
            direction = direction,
            startedAtMs = startedAtMs,
            wasConfirmed = rawState == Call.STATE_ACTIVE || rawState == Call.STATE_HOLDING,
            confirmedAtMs = if (rawState == Call.STATE_ACTIVE || rawState == Call.STATE_HOLDING) System.currentTimeMillis() else 0L,
            wasHdAudio = isHd,
            wasForwarded = initialForwarding.isForwarded,
            forwardedNumber = initialForwarding.forwardedNumber,
            resolvedDisplayName = callerDisplay,
            lineLabel = lineLabel.ifBlank { "SIM" },
            callback = callback
        )
        trackedCalls[call] = tracked
        try {
            call.registerCallback(callback)
        } catch (t: Throwable) {
            Log.w(TAG, "registerCallback failed: ${t.message}")
        }

        // Also register any initial children if Telecom handed us an active conference
        try {
            call.children?.forEach { child ->
                if (isCallLive(child) && !trackedCalls.containsKey(child)) {
                    ensureCallTracked(ctx, child, reusePendingPreview = false)
                }
            }
        } catch (_: Throwable) {}

        if (!isConf && number.isNotBlank()) {
            scope.launch {
                try {
                    val cached = com.ipdial.service.CallerNameResolver.resolveForNotification(
                        context = ctx,
                        remoteUri = number,
                        existingName = tracked.resolvedDisplayName,
                        allowNetworkTrueName = false
                    )
                    if (cached.hasResolvedName && trackedCalls.containsKey(call)) {
                        tracked.resolvedDisplayName = cached.name
                        rebuildSimState(ctx)
                        updateNotificationIfNeeded(ctx)
                        return@launch
                    }
                    val resolved = com.ipdial.service.CallerNameResolver.resolveForNotification(
                        context = ctx,
                        remoteUri = number,
                        existingName = tracked.resolvedDisplayName,
                        allowNetworkTrueName = true
                    )
                    if (resolved.hasResolvedName && trackedCalls.containsKey(call) &&
                        resolved.name != tracked.resolvedDisplayName
                    ) {
                        tracked.resolvedDisplayName = resolved.name
                        rebuildSimState(ctx)
                        updateNotificationIfNeeded(ctx)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Caller lookup failed for SIM call: ${e.message}")
                }
            }
        }

        handleCallStateChanged(ctx, call, rawState)
        return tracked
    }

    private fun handleCallDetailsChanged(ctx: Context, call: Call, details: Call.Details?) {
        if (details == null) return
        val tracked = trackedCalls[call] ?: return
        val number = extractNumber(call)
        if (!isConferenceCall(call) && UssdHelper.isUssdCode(number)) {
            Log.d(TAG, "Ignoring transient USSD Telecom call updated in details: $number")
            trackedCalls.remove(call)
            try { call.unregisterCallback(tracked.callback) } catch (_: Throwable) {}
            if (trackedCalls.isEmpty()) forceClear() else rebuildSimState(ctx)
            return
        }
        val detailName = details.callerDisplayName?.takeIf { it.isNotBlank() }
        if (detailName != null && !isConferenceCall(call) && tracked.resolvedDisplayName.isBlank()) {
            tracked.resolvedDisplayName = detailName
        }
        val resolvedLine = SimPhoneAccountHelper.resolveLabelForHandle(ctx, details.accountHandle)
        if (resolvedLine.isNotBlank()) {
            tracked.lineLabel = resolvedLine
        }
        if (CallAudioQualityHelper.isTelecomHdAudio(details)) {
            tracked.wasHdAudio = true
        }
        applyForwardingSignal(tracked, CallForwardingHelper.extractFromDetails(details))
        rebuildSimState(ctx)
        updateNotificationIfNeeded(ctx)
    }

    private fun handleCallConnectionEvent(ctx: Context, call: Call, event: String?, extras: Bundle?) {
        val tracked = trackedCalls[call] ?: return
        val signal = CallForwardingHelper.extractFromConnectionEvent(event, extras)
        if (signal.isForwarded) {
            val changed = applyForwardingSignal(tracked, signal)
            if (changed) {
                Log.i(TAG, "SIM call ${tracked.callId} flagged as forwarded (event=$event)")
                rebuildSimState(ctx)
                updateNotificationIfNeeded(ctx)
            }
        }
    }

    private fun applyForwardingSignal(
        tracked: TrackedSimCall,
        signal: CallForwardingHelper.ForwardingSignal
    ): Boolean {
        val merged = CallForwardingHelper.mergeForwardingState(
            currentForwarded = tracked.wasForwarded,
            currentNumber = tracked.forwardedNumber,
            incoming = signal
        )
        val changed = merged.isForwarded != tracked.wasForwarded || merged.forwardedNumber != tracked.forwardedNumber
        tracked.wasForwarded = merged.isForwarded
        tracked.forwardedNumber = merged.forwardedNumber
        return changed
    }

    private fun handleCallStateChanged(ctx: Context, call: Call, telecomState: Int) {
        val tracked = trackedCalls[call] ?: return
        val isHd = CallAudioQualityHelper.isTelecomHdAudio(call.details)
        if (isHd) tracked.wasHdAudio = true
        applyForwardingSignal(tracked, CallForwardingHelper.extractFromDetails(call.details))

        when (telecomState) {
            Call.STATE_ACTIVE -> {
                _pendingAccountSelection.value = null
                tracked.wasConfirmed = true
                if (tracked.confirmedAtMs == 0L) {
                    tracked.confirmedAtMs = System.currentTimeMillis()
                }
                if (activeCallStartTime == 0L) {
                    activeCallStartTime = tracked.confirmedAtMs
                }
                val activeNum = extractNumber(call)
                if (activeNum.isNotBlank()) {
                    val appCtx = ctx.applicationContext
                    scope.launch(Dispatchers.IO) {
                        com.ipdial.service.dismissMissedCallNotificationsForNumber(appCtx, activeNum)
                    }
                }
                if (!tracked.vibrated && !isConferenceCall(call)) {
                    tracked.vibrated = true
                    triggerConnectVibrationIfEnabled(ctx)
                }
            }
            Call.STATE_HOLDING -> {
                _pendingAccountSelection.value = null
            }
            Call.STATE_DIALING,
            Call.STATE_CONNECTING -> {
                _pendingAccountSelection.value = null
                val dialNum = extractNumber(call)
                if (dialNum.isNotBlank()) {
                    val appCtx = ctx.applicationContext
                    scope.launch(Dispatchers.IO) {
                        com.ipdial.service.dismissMissedCallNotificationsForNumber(appCtx, dialNum)
                    }
                }
            }
            Call.STATE_DISCONNECTED,
            Call.STATE_DISCONNECTING -> {
                persistCallLogIfNeeded(ctx, tracked, call)
            }
        }

        rebuildSimState(ctx)
        val currentSession = _callSession.value
        val confState = _simConferenceState.value
        val hasWaiting = confState.callWaitingLeg != null
        val otherCallsLive = trackedCalls.keys.any { it !== call && isCallLive(it) }

        when (telecomState) {
            Call.STATE_RINGING -> {
                if (otherCallsLive) {
                    // Call Waiting: do not fire full ringer / full-screen incoming takeover;
                    // show inline banner + subtle beep inside active CallScreen.
                    if (!tracked.callWaitingTonePlayed) {
                        tracked.callWaitingTonePlayed = true
                        playInCallWaitingBeep()
                    }
                    updateNotificationIfNeeded(ctx)
                } else {
                    _pendingAccountSelection.value = null
                    getOrCreateWakeLockManager(ctx).acquireWakeLockForIncoming()
                    if (tracked.callId !in silencedCallIds) {
                        ringtonePlayer?.playRingtone()
                    }
                    if (currentSession != null) {
                        if (IncomingCallPresentationHelper.shouldPresentIncomingOverLockScreen(AppState.isForeground, ctx)) {
                            showCallNotificationStatic(ctx, currentSession.remoteDisplayName, currentSession.callId)
                        }
                        IncomingCallPresentationHelper.launchCallActivityIfPolicyAllows(ctx, currentSession)
                    }
                }
            }
            Call.STATE_SELECT_PHONE_ACCOUNT -> {
                ringtonePlayer?.stopRingtone()
                if (currentSession != null) {
                    handleSelectPhoneAccountState(ctx, call, currentSession)
                }
            }
            Call.STATE_NEW,
            Call.STATE_PULLING_CALL,
            Call.STATE_DIALING,
            Call.STATE_CONNECTING,
            Call.STATE_ACTIVE -> {
                if (!hasWaiting) ringtonePlayer?.stopRingtone()
                if (currentSession != null) {
                    presentOutgoingOrActiveCall(ctx, currentSession)
                }
            }
            Call.STATE_HOLDING -> {
                if (!hasWaiting) ringtonePlayer?.stopRingtone()
                updateNotificationIfNeeded(ctx)
            }
            Call.STATE_DISCONNECTED,
            Call.STATE_DISCONNECTING -> {
                silencedCallIds.remove(tracked.callId)
                if (!hasWaiting) ringtonePlayer?.stopRingtone()
                if (!otherCallsLive) {
                    _pendingAccountSelection.value = null
                    wakeLockManager?.releaseWakeLock()
                    cancelIncomingNotification(ctx)
                    activeCallStartTime = 0L
                    val endedSession = currentSession?.takeIf {
                        it.state != CallState.DISCONNECTED && it.state != CallState.IDLE
                    }?.copy(state = CallState.DISCONNECTED)
                    if (endedSession != null) {
                        _callSession.value = endedSession
                    }
                    (endedSession ?: currentSession)?.let {
                        CallPresentationTracker.onCallEndedCleanup(CallPresentationTracker.callKeyFor(it))
                    }
                    scope.launch {
                        delay(180)
                        synchronized(clearLock) {
                            if (trackedCalls.keys.none(::isCallLive)) {
                                trackedCalls.values.toList().forEach { entry ->
                                    try { entry.call.unregisterCallback(entry.callback) } catch (_: Throwable) {}
                                }
                                trackedCalls.clear()
                                silencedCallIds.clear()
                                _simConferenceState.value = ConferenceUiState()
                                _callSession.value = null
                                resetAudioState()
                            }
                        }
                    }
                } else {
                    // Other call(s) remain live (e.g., dropped one participant or waiting caller hung up)
                    updateNotificationIfNeeded(ctx)
                }
            }
        }

        _callSession.value?.let { updateWakeLocks(ctx, it, _audioDeviceMode.value) }
    }

    fun onCallRemoved(service: InCallService, call: Call) {
        val ctx = service.applicationContext
        val tracked = trackedCalls.remove(call)
        if (tracked != null) {
            silencedCallIds.remove(tracked.callId)
            try { call.unregisterCallback(tracked.callback) } catch (_: Throwable) {}
            persistCallLogIfNeeded(ctx, tracked, call)
        }

        // Check if service still has un-tracked remaining SIM calls
        service.calls?.forEach { candidate ->
            if (candidate !== call &&
                candidate.details?.accountHandle?.componentName?.packageName != ctx.packageName &&
                isCallLive(candidate) &&
                !trackedCalls.containsKey(candidate) &&
                !UssdHelper.isUssdCode(extractNumber(candidate))
            ) {
                ensureCallTracked(ctx, candidate, reusePendingPreview = false)
            }
        }

        rebuildSimState(ctx)

        if (trackedCalls.keys.any(::isCallLive)) {
            if (_simConferenceState.value.callWaitingLeg == null) {
                ringtonePlayer?.stopRingtone()
            }
            updateNotificationIfNeeded(ctx)
            return
        }

        ringtonePlayer?.stopRingtone()
        wakeLockManager?.releaseWakeLock()
        cancelIncomingNotification(ctx)
        activeCallStartTime = 0L
        _pendingAccountSelection.value = null
        _callSession.value = null
        _simConferenceState.value = ConferenceUiState()
        resetAudioState()
        CallPresentationTracker.onCallEndedCleanup()
    }

    private fun rebuildSimState(ctx: Context) {
        val liveCalls = trackedCalls.keys.filter(::isCallLive)
        if (liveCalls.isEmpty()) {
            _simConferenceState.value = ConferenceUiState()
            return
        }

        val conferenceParents = liveCalls.filter(::isConferenceCall)
        val childCallSet = linkedSetOf<Call>()
        conferenceParents.forEach { parent ->
            try {
                parent.children?.forEach { child ->
                    if (isCallLive(child)) {
                        childCallSet.add(child)
                        if (!trackedCalls.containsKey(child)) {
                            ensureCallTracked(ctx, child, reusePendingPreview = false)
                        }
                    }
                }
            } catch (_: Throwable) {}
        }

        val standaloneCalls = liveCalls.filter { it !in conferenceParents && it !in childCallSet }
        val nonRingingExists = liveCalls.any { getTelecomState(it) != Call.STATE_RINGING }
        val waitingCall = if (nonRingingExists) {
            standaloneCalls.lastOrNull { getTelecomState(it) == Call.STATE_RINGING }
        } else null

        val confParticipants = childCallSet.mapNotNull { child ->
            toCallLegInfo(ctx, child, inConference = true)
        }
        val standaloneLegs = standaloneCalls
            .filter { it !== waitingCall }
            .mapNotNull { call -> toCallLegInfo(ctx, call, inConference = false) }
        val waitingLeg = waitingCall?.let { toCallLegInfo(ctx, it, inConference = false) }

        val isConfHeld = conferenceParents.isNotEmpty() && conferenceParents.all {
            getTelecomState(it) == Call.STATE_HOLDING
        }
        val telecomCanMerge = conferenceParents.any { hasCapability(it, Call.Details.CAPABILITY_MERGE_CONFERENCE) } ||
            standaloneCalls.any {
                hasCapability(it, Call.Details.CAPABILITY_MERGE_CONFERENCE) ||
                    try { !it.conferenceableCalls.isNullOrEmpty() } catch (_: Throwable) { false }
            } ||
            standaloneLegs.count { it.state == CallState.CONFIRMED } >= 2

        val telecomCanSwap = conferenceParents.any { hasCapability(it, Call.Details.CAPABILITY_SWAP_CONFERENCE) } ||
            standaloneCalls.any { hasCapability(it, Call.Details.CAPABILITY_SWAP_CONFERENCE) }

        val confState = CallConferencePolicy.buildSimConferenceState(
            standaloneLegs = standaloneLegs,
            conferenceParticipants = confParticipants,
            isConferenceOnHold = isConfHeld,
            telecomCanMerge = telecomCanMerge,
            telecomCanSwap = telecomCanSwap,
            callWaitingLeg = waitingLeg
        )
        _simConferenceState.value = confState

        val isSpeaker = _audioDeviceMode.value == AudioDeviceMode.SPEAKER
        if (confState.isInConference && confState.conferenceParticipants.isNotEmpty()) {
            val parentCall = conferenceParents.firstOrNull()
            val parentTracked = parentCall?.let { trackedCalls[it] }
            val leadPart = confState.conferenceParticipants.first()
            val distinctLine = confState.conferenceParticipants
                .mapNotNull { it.lineLabel.takeIf(String::isNotBlank) }
                .distinct()
                .firstOrNull()
                ?: leadPart.lineLabel
            val confSession = CallSession(
                callId = parentTracked?.callId ?: leadPart.callId,
                accountId = parentCall?.details?.accountHandle?.id ?: leadPart.accountId,
                remoteUri = CallConferencePolicy.formatParticipantNamesSummary(confState.conferenceParticipants),
                remoteDisplayName = CallConferencePolicy.formatConferenceTitle(confState.conferenceParticipants),
                direction = CallDirection.OUTGOING,
                state = CallState.CONFIRMED,
                isOnHold = confState.isConferenceOnHold,
                isMuted = lastAudioMuted,
                isSpeaker = isSpeaker,
                callLogId = parentTracked?.callLogId ?: leadPart.callId.toString(),
                startedAtMs = parentTracked?.startedAtMs ?: leadPart.startedAtMs,
                isHdAudio = confState.conferenceParticipants.any { it.isHdAudio },
                isForwarded = confState.conferenceParticipants.any { it.isForwarded },
                forwardedNumber = confState.conferenceParticipants.firstOrNull { it.forwardedNumber.isNotBlank() }?.forwardedNumber.orEmpty(),
                transport = CallTransport.SIM,
                lineLabel = distinctLine,
                isConference = true,
                participantCount = confState.conferenceParticipants.size
            )
            _callSession.value = confSession
            CallPresentationTracker.onCallStarted(
                session = confSession,
                isMainActivityForeground = AppState.isMainActivityActive
            )
        } else {
            val primaryLeg = confState.primaryLeg ?: confState.callWaitingLeg
            if (primaryLeg != null) {
                val tracked = trackedCalls.values.firstOrNull { it.callId == primaryLeg.callId }
                val existing = _callSession.value
                val session = CallSession(
                    callId = primaryLeg.callId,
                    accountId = primaryLeg.accountId,
                    remoteUri = primaryLeg.remoteUri,
                    remoteDisplayName = primaryLeg.remoteDisplayName,
                    direction = primaryLeg.direction,
                    state = primaryLeg.state,
                    isOnHold = primaryLeg.isOnHold,
                    isMuted = lastAudioMuted,
                    isSpeaker = isSpeaker,
                    callLogId = tracked?.callLogId ?: existing?.callLogId ?: UUID.randomUUID().toString(),
                    startedAtMs = tracked?.startedAtMs ?: existing?.startedAtMs ?: System.currentTimeMillis(),
                    isHdAudio = primaryLeg.isHdAudio,
                    isForwarded = primaryLeg.isForwarded,
                    forwardedNumber = primaryLeg.forwardedNumber,
                    transport = CallTransport.SIM,
                    lineLabel = primaryLeg.lineLabel,
                    isConference = false,
                    participantCount = 1
                )
                _callSession.value = session
                CallPresentationTracker.onCallStarted(
                    session = session,
                    isMainActivityForeground = AppState.isMainActivityActive
                )
            }
        }
    }

    private fun toCallLegInfo(ctx: Context, call: Call, inConference: Boolean): CallLegInfo? {
        val tracked = trackedCalls[call] ?: return null
        val rawState = getTelecomState(call)
        val number = extractNumber(call)
        val display = tracked.resolvedDisplayName.takeIf { it.isNotBlank() }
            ?: call.details?.callerDisplayName?.takeIf { it.isNotBlank() }
            ?: number
        val caps = try { call.details?.callCapabilities ?: 0 } catch (_: Throwable) { 0 }
        val lineLabel = tracked.lineLabel.ifBlank {
            SimPhoneAccountHelper.resolveLabelForHandle(ctx, call.details?.accountHandle)
        }
        val canSplit = inConference && (caps and Call.Details.CAPABILITY_SEPARATE_FROM_CONFERENCE) != 0
        val canDrop = if (inConference) {
            (caps and Call.Details.CAPABILITY_DISCONNECT_FROM_CONFERENCE) != 0
        } else {
            true
        }
        val mergedForwarding = CallForwardingHelper.mergeForwardingState(
            currentForwarded = tracked.wasForwarded,
            currentNumber = tracked.forwardedNumber,
            incoming = CallForwardingHelper.extractFromDetails(call.details)
        )
        return CallLegInfo(
            callId = tracked.callId,
            accountId = call.details?.accountHandle?.id ?: "sim",
            lineLabel = lineLabel,
            remoteUri = number,
            remoteDisplayName = display,
            direction = tracked.direction,
            state = mapTelecomState(rawState, tracked.direction),
            isOnHold = rawState == Call.STATE_HOLDING,
            isMuted = lastAudioMuted,
            inConference = inConference,
            canSplit = canSplit,
            canDrop = canDrop,
            transport = CallTransport.SIM,
            isHdAudio = tracked.wasHdAudio || CallAudioQualityHelper.isTelecomHdAudio(call.details),
            isForwarded = mergedForwarding.isForwarded,
            forwardedNumber = mergedForwarding.forwardedNumber,
            connectedAtMs = tracked.confirmedAtMs,
            startedAtMs = tracked.startedAtMs
        )
    }

    private fun updateNotificationIfNeeded(ctx: Context) {
        val session = _callSession.value ?: return
        val isIncomingRinging = session.direction == CallDirection.INCOMING &&
            (session.state == CallState.INCOMING || session.state == CallState.EARLY)
        if (isIncomingRinging && !IncomingCallPresentationHelper.shouldPresentIncomingOverLockScreen(AppState.isForeground, ctx)) {
            return
        }
        if (CallPresentationPolicy.shouldKeepOngoingCallNotification(session)) {
            showCallNotificationStatic(ctx, "", session.callId)
        }
    }

    fun onBringToForeground(service: InCallService, showDialpad: Boolean) {
        onServiceBound(service)
        val ctx = service.applicationContext
        if (trackedCalls.keys.none(::isCallLive)) {
            service.calls?.forEach { candidate ->
                if (candidate.details?.accountHandle?.componentName?.packageName != ctx.packageName &&
                    isCallLive(candidate) &&
                    !UssdHelper.isUssdCode(extractNumber(candidate))
                ) {
                    ensureCallTracked(ctx, candidate, reusePendingPreview = false)
                }
            }
        }

        val session = _callSession.value
        if (session != null && session.state != CallState.DISCONNECTED && session.state != CallState.IDLE) {
            IncomingCallPresentationHelper.launchActiveCallUi(
                context = ctx,
                session = session,
                showDialpad = showDialpad
            )
        }
    }

    fun onScreenTurnedOn(context: Context) {
        val session = _callSession.value ?: return
        val isCallUiForeground = AppState.isCallActivityForeground ||
            (AppState.isMainActivityForeground && CallPresentationTracker.isCallHostedInMainActivity(session))
        if (CallPresentationPolicy.shouldLaunchCallUiOnScreenWake(
                hasActiveCall = hasActiveCall(),
                isCallActivityForeground = isCallUiForeground,
                isKeyguardLocked = IncomingCallPresentationHelper.isKeyguardLocked(context)
            )
        ) {
            IncomingCallPresentationHelper.launchActiveCallUi(
                context = context,
                session = session
            )
        }
    }

    fun onAvailableCallEndpointsChanged(endpoints: List<CallEndpoint>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        availableEndpoints = endpoints.toList()
        val btEndpoint = availableEndpoints.firstOrNull { it.endpointType == CallEndpoint.TYPE_BLUETOOTH }
        val hasBt = btEndpoint != null ||
            ((supportedRouteMask and CallAudioState.ROUTE_BLUETOOTH) != 0)
        _hasBluetoothDevice.value = hasBt
        _bluetoothDeviceName.value = btEndpoint?.endpointName?.toString()?.trim()?.takeIf { it.isNotBlank() }
        _hasWiredHeadset.value = availableEndpoints.any { it.endpointType == CallEndpoint.TYPE_WIRED_HEADSET } ||
            ((supportedRouteMask and CallAudioState.ROUTE_WIRED_HEADSET) != 0)
        if (!hasBt && _audioDeviceMode.value == AudioDeviceMode.BLUETOOTH) {
            val wiredOrEarpiece = if (availableEndpoints.any { it.endpointType == CallEndpoint.TYPE_SPEAKER } &&
                currentCallEndpoint?.endpointType == CallEndpoint.TYPE_SPEAKER
            ) {
                AudioDeviceMode.SPEAKER
            } else {
                AudioDeviceMode.EARPIECE
            }
            applyResolvedAudioMode(wiredOrEarpiece)
        }
    }

    fun onCallEndpointChanged(endpoint: CallEndpoint) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        currentCallEndpoint = endpoint
        if (endpoint.endpointType == CallEndpoint.TYPE_BLUETOOTH) {
            _bluetoothDeviceName.value = endpoint.endpointName?.toString()?.trim()?.takeIf { it.isNotBlank() }
                ?: _bluetoothDeviceName.value
        }
        val mode = when (endpoint.endpointType) {
            CallEndpoint.TYPE_BLUETOOTH -> AudioDeviceMode.BLUETOOTH
            CallEndpoint.TYPE_SPEAKER -> AudioDeviceMode.SPEAKER
            CallEndpoint.TYPE_EARPIECE,
            CallEndpoint.TYPE_WIRED_HEADSET -> AudioDeviceMode.EARPIECE
            else -> _audioDeviceMode.value
        }
        applyResolvedAudioMode(mode)
    }

    fun onMuteStateChanged(isMuted: Boolean) {
        lastAudioMuted = isMuted
        _callSession.value = _callSession.value?.copy(isMuted = isMuted)
    }

    fun onCallAudioStateChanged(audioState: CallAudioState?) {
        if (audioState == null) return
        supportedRouteMask = audioState.supportedRouteMask
        val btEndpoint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            availableEndpoints.firstOrNull { it.endpointType == CallEndpoint.TYPE_BLUETOOTH }
        } else null
        _hasBluetoothDevice.value = btEndpoint != null || ((supportedRouteMask and CallAudioState.ROUTE_BLUETOOTH) != 0)
        if (btEndpoint != null) {
            _bluetoothDeviceName.value = btEndpoint.endpointName?.toString()?.trim()?.takeIf { it.isNotBlank() }
        } else if (!_hasBluetoothDevice.value) {
            _bluetoothDeviceName.value = null
        }
        _hasWiredHeadset.value = ((supportedRouteMask and CallAudioState.ROUTE_WIRED_HEADSET) != 0) ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                availableEndpoints.any { it.endpointType == CallEndpoint.TYPE_WIRED_HEADSET })
        lastAudioMuted = audioState.isMuted

        val mode = when {
            (audioState.route and CallAudioState.ROUTE_BLUETOOTH) != 0 -> AudioDeviceMode.BLUETOOTH
            (audioState.route and CallAudioState.ROUTE_SPEAKER) != 0 -> AudioDeviceMode.SPEAKER
            else -> AudioDeviceMode.EARPIECE
        }
        applyResolvedAudioMode(mode)
    }

    private fun applyResolvedAudioMode(mode: AudioDeviceMode) {
        _audioDeviceMode.value = mode
        _callSession.value?.let { cur ->
            val updated = cur.copy(
                isMuted = lastAudioMuted,
                isSpeaker = mode == AudioDeviceMode.SPEAKER
            )
            _callSession.value = updated
            appContext?.let { ctx -> updateWakeLocks(ctx, updated, mode) }
        }
    }

    private fun resetAudioState() {
        lastAudioMuted = false
        supportedRouteMask = CallAudioState.ROUTE_EARPIECE or CallAudioState.ROUTE_SPEAKER
        availableEndpoints = emptyList()
        currentCallEndpoint = null
        _hasBluetoothDevice.value = false
        _bluetoothDeviceName.value = null
        _hasWiredHeadset.value = false
        _audioDeviceMode.value = AudioDeviceMode.EARPIECE
    }

    private fun presentOutgoingOrActiveCall(ctx: Context, session: CallSession) {
        IncomingCallPresentationHelper.launchCallActivityIfPolicyAllows(ctx, session)
        showCallNotificationStatic(
            context = ctx,
            callerName = if (session.isConference) "" else session.remoteDisplayName,
            callId = session.callId
        )
    }

    private fun handleSelectPhoneAccountState(ctx: Context, call: Call, session: CallSession) {
        val now = System.currentTimeMillis()
        val recentPendingHandle = pendingOutgoingHandle?.takeIf {
            (now - pendingOutgoingAtMs) in 0L..10_000L
        }
        if (recentPendingHandle != null) {
            pendingOutgoingHandle = null
            pendingOutgoingAtMs = 0L
            selectPhoneAccount(recentPendingHandle)
            presentOutgoingOrActiveCall(ctx, session)
            return
        }

        val detailHandle = call.details?.accountHandle?.takeIf {
            it.componentName?.packageName != ctx.packageName
        }
        if (detailHandle != null) {
            selectPhoneAccount(detailHandle)
            presentOutgoingOrActiveCall(ctx, session)
            return
        }

        val sims = try {
            SimPhoneAccountHelper.getAvailableSimLines(ctx)
        } catch (_: Throwable) {
            emptyList()
        }
        val tm = ctx.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
        val systemDefaultHandle = try {
            if (ContextCompat.checkSelfPermission(
                    ctx,
                    Manifest.permission.READ_PHONE_STATE
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                tm?.getDefaultOutgoingPhoneAccount(PhoneAccount.SCHEME_TEL)?.takeIf { defHandle ->
                    sims.any { it.handle == defHandle }
                }
            } else null
        } catch (_: Throwable) {
            null
        }

        val autoHandle = when {
            systemDefaultHandle != null -> systemDefaultHandle
            sims.size == 1 -> sims.single().handle
            else -> null
        }
        if (autoHandle != null) {
            selectPhoneAccount(autoHandle)
            presentOutgoingOrActiveCall(ctx, session)
            return
        }

        if (sims.isNotEmpty()) {
            _pendingAccountSelection.value = PendingSimSelection(
                callId = session.callId,
                number = session.remoteUri,
                displayName = session.remoteDisplayName,
                simLines = sims
            )
            val uiShown = IncomingCallPresentationHelper.launchActiveCallUi(
                context = ctx,
                session = session
            )
            if (uiShown) {
                CallPresentationTracker.markUiLaunchedForCall(session)
            }
            showCallNotificationStatic(ctx, session.remoteDisplayName, session.callId)
        } else {
            presentOutgoingOrActiveCall(ctx, session)
        }
    }

    private fun getOrCreateWakeLockManager(ctx: Context): SipWakeLockManager {
        return wakeLockManager ?: synchronized(this) {
            wakeLockManager ?: SipWakeLockManager(ctx.applicationContext).also { wakeLockManager = it }
        }
    }

    private fun updateWakeLocks(
        ctx: Context,
        session: CallSession?,
        audioMode: AudioDeviceMode = _audioDeviceMode.value
    ) {
        val wl = getOrCreateWakeLockManager(ctx)
        if (session == null || session.state == CallState.DISCONNECTED) {
            wl.releaseWakeLock()
            return
        }
        when (session.state) {
            CallState.INCOMING, CallState.EARLY -> {
                wl.acquireWakeLockForIncoming()
                wl.acquireWakeLock()
                wl.releaseProximityWakeLock()
            }
            CallState.CALLING, CallState.CONNECTING, CallState.CONFIRMED -> {
                wl.acquireWakeLock()
                if (shouldAcquireProximityWakeLock(session, audioMode, AppState.disableProximitySensor)) {
                    wl.acquireProximityWakeLock()
                } else {
                    wl.releaseProximityWakeLock()
                }
            }
            CallState.DISCONNECTED,
            CallState.IDLE -> {
                wl.releaseWakeLock()
            }
        }
    }

    internal fun shouldAcquireProximityWakeLock(
        session: CallSession?,
        audioMode: AudioDeviceMode,
        disableProximitySensor: Boolean
    ): Boolean {
        if (session == null || disableProximitySensor || session.isOnHold) return false
        return audioMode == AudioDeviceMode.EARPIECE && (
            session.state == CallState.CALLING ||
                session.state == CallState.CONNECTING ||
                session.state == CallState.CONFIRMED
            )
    }

    private fun persistCallLogIfNeeded(ctx: Context, tracked: TrackedSimCall, call: Call) {
        if (isConferenceCall(call)) return
        val number = extractNumber(call)
        if (UssdHelper.isUssdCode(number)) return
        if (tracked.logged) return
        tracked.logged = true

        val durationSec = if (tracked.confirmedAtMs > 0L) {
            ((System.currentTimeMillis() - tracked.confirmedAtMs) / 1000L).coerceAtLeast(0L)
        } else {
            0L
        }
        val missed = !tracked.wasConfirmed && tracked.direction == CallDirection.INCOMING
        val cause = call.details?.disconnectCause
        val displayName = tracked.resolvedDisplayName.ifBlank { number }
        val mergedForwarding = CallForwardingHelper.mergeForwardingState(
            currentForwarded = tracked.wasForwarded,
            currentNumber = tracked.forwardedNumber,
            incoming = CallForwardingHelper.extractFromDetails(call.details)
        )
        val entry = CallLogEntry(
            id = tracked.callLogId,
            accountId = call.details?.accountHandle?.id ?: "sim",
            remoteUri = number,
            remoteDisplayName = displayName,
            direction = tracked.direction,
            missed = missed,
            timestampMs = tracked.startedAtMs,
            durationSeconds = durationSec,
            disconnectCode = cause?.code,
            disconnectReason = cause?.reason?.toString(),
            transport = CallTransport.SIM,
            lineLabel = tracked.lineLabel.ifBlank { "SIM" },
            isHdAudio = tracked.wasHdAudio || CallAudioQualityHelper.isTelecomHdAudio(call.details),
            isForwarded = mergedForwarding.isForwarded,
            forwardedNumber = mergedForwarding.forwardedNumber
        )

        scope.launch {
            try {
                CallLogRepository.getInstance(ctx).insert(entry)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to persist SIM call log: ${e.message}")
            }
        }
    }

    fun answerCall() {
        ringtonePlayer?.stopRingtone()
        val waitingId = _simConferenceState.value.callWaitingLeg?.callId
        val target = if (waitingId != null) {
            trackedCalls.values.firstOrNull { it.callId == waitingId }?.call
        } else {
            trackedCalls.keys.firstOrNull { getTelecomState(it) == Call.STATE_RINGING }
                ?: resolvePrimaryLiveCall()
        }
        try {
            target?.answer(VideoProfile.STATE_AUDIO_ONLY)
        } catch (e: Exception) {
            Log.e(TAG, "answerCall failed: ${e.message}")
        }
    }

    fun answerWaitingHoldCurrent() {
        val waitingId = _simConferenceState.value.callWaitingLeg?.callId ?: return
        val waitingCall = trackedCalls.values.firstOrNull { it.callId == waitingId }?.call ?: return
        ringtonePlayer?.stopRingtone()
        try {
            waitingCall.answer(VideoProfile.STATE_AUDIO_ONLY)
        } catch (e: Exception) {
            Log.e(TAG, "answerWaitingHoldCurrent failed: ${e.message}")
        }
    }

    fun answerWaitingEndCurrent() {
        val conf = _simConferenceState.value
        val waitingId = conf.callWaitingLeg?.callId ?: return
        val waitingCall = trackedCalls.values.firstOrNull { it.callId == waitingId }?.call ?: return
        ringtonePlayer?.stopRingtone()
        try {
            if (conf.isInConference && conf.primaryLeg?.inConference == true) {
                trackedCalls.keys.filter { isConferenceCall(it) && isCallLive(it) }.forEach {
                    try { it.disconnect() } catch (_: Throwable) {}
                }
            } else {
                conf.primaryLeg?.let { primary ->
                    trackedCalls.values.firstOrNull { it.callId == primary.callId }?.call?.let {
                        try { it.disconnect() } catch (_: Throwable) {}
                    }
                }
            }
            waitingCall.answer(VideoProfile.STATE_AUDIO_ONLY)
        } catch (e: Exception) {
            Log.e(TAG, "answerWaitingEndCurrent failed: ${e.message}")
        }
    }

    fun declineWaitingCall() {
        val waitingId = _simConferenceState.value.callWaitingLeg?.callId ?: return
        val waitingCall = trackedCalls.values.firstOrNull { it.callId == waitingId }?.call ?: return
        try {
            waitingCall.reject(false, null)
        } catch (e: Exception) {
            Log.e(TAG, "declineWaitingCall failed: ${e.message}")
        }
    }

    @SuppressLint("MissingPermission")
    fun placeAdditionalCall(ctx: Context, rawNumber: String): Boolean {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CALL_PHONE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "CALL_PHONE permission missing")
            return false
        }
        val cleanNumber = SimPhoneAccountHelper.cleanTelNumber(rawNumber)
        if (cleanNumber.isBlank()) return false

        val activeHandle = resolvePrimaryLiveCall()?.details?.accountHandle
            ?: trackedCalls.keys.firstNotNullOfOrNull { it.details?.accountHandle }
            ?: pendingOutgoingHandle
        val tm = ctx.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return false
        return try {
            if (activeHandle != null) {
                recordPendingOutgoing(cleanNumber, activeHandle)
            }
            val uri = Uri.fromParts("tel", cleanNumber, null)
            val extras = Bundle().apply {
                if (activeHandle != null) {
                    putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, activeHandle)
                }
            }
            tm.placeCall(uri, extras)
            Log.i(TAG, "Placed additional SIM call to $cleanNumber (handle=$activeHandle)")
            true
        } catch (e: Throwable) {
            Log.e(TAG, "placeAdditionalCall failed: ${e.message}", e)
            false
        }
    }

    fun swapCalls() {
        val liveCalls = trackedCalls.keys.filter(::isCallLive)
        val conferenceParents = liveCalls.filter(::isConferenceCall)
        try {
            conferenceParents.firstOrNull { hasCapability(it, Call.Details.CAPABILITY_SWAP_CONFERENCE) }?.let {
                it.swapConference()
                return
            }
            val swapCapCall = liveCalls.firstOrNull { hasCapability(it, Call.Details.CAPABILITY_SWAP_CONFERENCE) }
            if (swapCapCall != null) {
                swapCapCall.swapConference()
                return
            }
            val active = liveCalls.firstOrNull { getTelecomState(it) == Call.STATE_ACTIVE }
            val holding = liveCalls.firstOrNull { getTelecomState(it) == Call.STATE_HOLDING }
            if (active != null && holding != null) {
                active.hold()
                holding.unhold()
            } else if (holding != null) {
                holding.unhold()
            }
        } catch (e: Exception) {
            Log.e(TAG, "swapCalls failed: ${e.message}")
        }
    }

    fun mergeCalls() {
        val liveCalls = trackedCalls.keys.filter(::isCallLive)
        val conferenceParents = liveCalls.filter(::isConferenceCall)
        try {
            conferenceParents.firstOrNull { hasCapability(it, Call.Details.CAPABILITY_MERGE_CONFERENCE) }?.let {
                it.mergeConference()
                return
            }
            liveCalls.firstOrNull { hasCapability(it, Call.Details.CAPABILITY_MERGE_CONFERENCE) }?.let {
                it.mergeConference()
                return
            }
            val standalone = liveCalls.filter { !isConferenceCall(it) && it.parent == null }
            for (c in standalone) {
                val peer = try { c.conferenceableCalls?.firstOrNull() } catch (_: Throwable) { null }
                if (peer != null) {
                    c.conference(peer)
                    return
                }
            }
            if (standalone.size >= 2) {
                standalone[0].conference(standalone[1])
            }
        } catch (e: Exception) {
            Log.e(TAG, "mergeCalls failed: ${e.message}")
        }
    }

    fun splitParticipant(callId: Int) {
        val target = trackedCalls.values.firstOrNull { it.callId == callId }?.call ?: return
        try {
            target.splitFromConference()
        } catch (e: Exception) {
            Log.e(TAG, "splitParticipant($callId) failed: ${e.message}")
        }
    }

    fun dropParticipant(callId: Int) {
        val target = trackedCalls.values.firstOrNull { it.callId == callId }?.call ?: return
        try {
            if (getTelecomState(target) == Call.STATE_RINGING) {
                target.reject(false, null)
            } else {
                target.disconnect()
            }
        } catch (e: Exception) {
            Log.e(TAG, "dropParticipant($callId) failed: ${e.message}")
        }
    }

    fun hangupConferenceOrPrimary() {
        ringtonePlayer?.stopRingtone()
        val liveCalls = trackedCalls.keys.filter(::isCallLive)
        if (liveCalls.isEmpty()) {
            cancelPendingOutgoingPreview()
            return
        }
        val conf = _simConferenceState.value
        if (conf.isInConference && conf.primaryLeg?.inConference == true) {
            val parents = liveCalls.filter(::isConferenceCall)
            if (parents.isNotEmpty()) {
                parents.forEach { parent ->
                    try { parent.disconnect() } catch (_: Throwable) {}
                }
                return
            }
        }
        val call = resolvePrimaryLiveCall() ?: liveCalls.first()
        val state = getTelecomState(call)
        try {
            if (state == Call.STATE_RINGING) {
                call.reject(false, null)
            } else {
                call.disconnect()
            }
        } catch (e: Exception) {
            Log.e(TAG, "hangup failed: ${e.message}")
        }
    }

    fun hangup() {
        hangupConferenceOrPrimary()
    }

    fun forceClear() {
        _pendingAccountSelection.value = null
        ringtonePlayer?.stopRingtone()
        wakeLockManager?.releaseWakeLock()
        appContext?.let { cancelIncomingNotification(it) }
        CallPresentationTracker.onCallEndedCleanup()
        activeCallStartTime = 0L
        trackedCalls.forEach { (call, tracked) ->
            try { call.unregisterCallback(tracked.callback) } catch (_: Throwable) {}
        }
        trackedCalls.clear()
        _callSession.value = null
        _simConferenceState.value = ConferenceUiState()
        resetAudioState()
    }

    fun toggleMute() {
        val nextMuted = !(_callSession.value?.isMuted ?: lastAudioMuted)
        try {
            @Suppress("DEPRECATION")
            inCallService?.setMuted(nextMuted)
            lastAudioMuted = nextMuted
            _callSession.value = _callSession.value?.copy(isMuted = nextMuted)
        } catch (e: Exception) {
            Log.e(TAG, "toggleMute failed: ${e.message}")
        }
    }

    fun toggleHold() {
        val conf = _simConferenceState.value
        val target = if (conf.isInConference && conf.primaryLeg?.inConference == true) {
            trackedCalls.keys.firstOrNull { isConferenceCall(it) && isCallLive(it) }
                ?: resolvePrimaryLiveCall()
        } else {
            resolvePrimaryLiveCall()
        } ?: return

        val state = getTelecomState(target)
        try {
            if (state == Call.STATE_HOLDING) {
                target.unhold()
            } else {
                target.hold()
            }
        } catch (e: Exception) {
            Log.e(TAG, "toggleHold failed: ${e.message}")
        }
    }

    fun toggleSpeaker() {
        val currentlySpeaker = _audioDeviceMode.value == AudioDeviceMode.SPEAKER
        val targetMode = if (currentlySpeaker) AudioDeviceMode.EARPIECE else AudioDeviceMode.SPEAKER
        val targetRoute = if (currentlySpeaker) {
            CallAudioState.ROUTE_WIRED_OR_EARPIECE
        } else {
            CallAudioState.ROUTE_SPEAKER
        }
        setTelecomAudioRoute(targetRoute, targetMode)
    }

    fun selectAudioDevice(mode: AudioDeviceMode) {
        val btSupported = _hasBluetoothDevice.value ||
            ((supportedRouteMask and CallAudioState.ROUTE_BLUETOOTH) != 0) ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                availableEndpoints.any { it.endpointType == CallEndpoint.TYPE_BLUETOOTH })
        val finalMode = if (mode == AudioDeviceMode.BLUETOOTH && !btSupported) {
            AudioDeviceMode.EARPIECE
        } else {
            mode
        }
        val targetRoute = when (finalMode) {
            AudioDeviceMode.SPEAKER -> CallAudioState.ROUTE_SPEAKER
            AudioDeviceMode.BLUETOOTH -> CallAudioState.ROUTE_BLUETOOTH
            AudioDeviceMode.EARPIECE -> CallAudioState.ROUTE_WIRED_OR_EARPIECE
        }
        setTelecomAudioRoute(targetRoute, finalMode)
    }

    fun cycleAudioDevice() {
        val btSupported = _hasBluetoothDevice.value ||
            ((supportedRouteMask and CallAudioState.ROUTE_BLUETOOTH) != 0) ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                availableEndpoints.any { it.endpointType == CallEndpoint.TYPE_BLUETOOTH })
        val current = _audioDeviceMode.value
        val next = when (current) {
            AudioDeviceMode.EARPIECE -> AudioDeviceMode.SPEAKER
            AudioDeviceMode.SPEAKER -> if (btSupported) AudioDeviceMode.BLUETOOTH else AudioDeviceMode.EARPIECE
            AudioDeviceMode.BLUETOOTH -> AudioDeviceMode.EARPIECE
        }
        selectAudioDevice(next)
    }

    private fun setTelecomAudioRoute(route: Int, mode: AudioDeviceMode) {
        val service = inCallService
        val ctx = appContext ?: service?.applicationContext
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                service != null &&
                ctx != null &&
                availableEndpoints.isNotEmpty()
            ) {
                val targetEndpoint = when (mode) {
                    AudioDeviceMode.SPEAKER ->
                        availableEndpoints.firstOrNull { it.endpointType == CallEndpoint.TYPE_SPEAKER }
                    AudioDeviceMode.BLUETOOTH ->
                        availableEndpoints.firstOrNull { it.endpointType == CallEndpoint.TYPE_BLUETOOTH }
                    AudioDeviceMode.EARPIECE ->
                        availableEndpoints.firstOrNull { it.endpointType == CallEndpoint.TYPE_WIRED_HEADSET }
                            ?: availableEndpoints.firstOrNull { it.endpointType == CallEndpoint.TYPE_EARPIECE }
                }
                if (targetEndpoint != null) {
                    val prevMode = _audioDeviceMode.value
                    applyResolvedAudioMode(mode)
                    service.requestCallEndpointChange(
                        targetEndpoint,
                        ctx.mainExecutor,
                        object : OutcomeReceiver<Void, CallEndpointException> {
                            override fun onResult(result: Void?) {
                                Log.d(TAG, "requestCallEndpointChange(${targetEndpoint.endpointName}) succeeded")
                            }

                            override fun onError(error: CallEndpointException) {
                                Log.w(TAG, "requestCallEndpointChange failed: ${error.message}")
                                applyResolvedAudioMode(prevMode)
                                @Suppress("DEPRECATION")
                                try {
                                    service.setAudioRoute(route)
                                    applyResolvedAudioMode(mode)
                                } catch (_: Throwable) {}
                            }
                        }
                    )
                    return
                }
            }
            @Suppress("DEPRECATION")
            service?.setAudioRoute(route)
            applyResolvedAudioMode(mode)
        } catch (e: Exception) {
            Log.e(TAG, "setTelecomAudioRoute($route) failed: ${e.message}")
        }
    }

    fun sendDtmf(digit: Char) {
        val call = resolvePrimaryLiveCall() ?: return
        try {
            call.playDtmfTone(digit)
            scope.launch {
                delay(180)
                try {
                    call.stopDtmfTone()
                } catch (_: Throwable) {}
            }
        } catch (e: Exception) {
            Log.e(TAG, "sendDtmf($digit) failed: ${e.message}")
        }
    }

    fun isRingerPlaying(): Boolean = ringtonePlayer?.isRingingOrVibrating == true

    @SuppressLint("MissingPermission")
    fun silenceRinger(context: Context? = null) {
        trackedCalls.values
            .filter { it.call.state == Call.STATE_RINGING }
            .forEach { silencedCallIds.add(it.callId) }
        ringtonePlayer?.stopRingtone()
        val ctx = context?.applicationContext ?: appContext ?: return
        if (DefaultDialerHelper.isDefaultDialer(ctx)) {
            try {
                val tm = ctx.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                @Suppress("DEPRECATION")
                tm?.silenceRinger()
            } catch (_: Throwable) {}
        }
    }

    private fun playInCallWaitingBeep() {
        scope.launch {
            try {
                val tg = ToneGenerator(AudioManager.STREAM_VOICE_CALL, 70)
                tg.startTone(ToneGenerator.TONE_SUP_CALL_WAITING, 320)
                delay(420)
                tg.release()
            } catch (e: Throwable) {
                Log.w(TAG, "Call waiting beep failed: ${e.message}")
            }
        }
    }

    private fun triggerConnectVibrationIfEnabled(ctx: Context) {
        scope.launch {
            try {
                val repo = AccountRepository(ctx)
                val vibrate = repo.globalVibrate.first()
                val dnd = repo.dndEnabled.first()
                if (!vibrate || dnd) return@launch

                val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val vm = ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                    vm?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                } ?: return@launch
                if (!vibrator.hasVibrator()) return@launch
                val effect = VibrationEffect.createOneShot(120L, VibrationEffect.DEFAULT_AMPLITUDE)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    vibrator.vibrate(
                        effect,
                        VibrationAttributes.createForUsage(VibrationAttributes.USAGE_COMMUNICATION_REQUEST)
                    )
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(effect)
                }
            } catch (_: Throwable) {}
        }
    }

    private fun resolvePrimaryLiveCall(): Call? {
        val primaryId = _simConferenceState.value.primaryLeg?.callId
        if (primaryId != null) {
            trackedCalls.values.firstOrNull { it.callId == primaryId && isCallLive(it.call) }?.let {
                return it.call
            }
        }
        val liveCalls = trackedCalls.keys.filter(::isCallLive)
        return liveCalls.firstOrNull { isConferenceCall(it) && getTelecomState(it) == Call.STATE_ACTIVE }
            ?: liveCalls.firstOrNull { getTelecomState(it) == Call.STATE_ACTIVE }
            ?: liveCalls.firstOrNull { getTelecomState(it) != Call.STATE_RINGING }
            ?: liveCalls.firstOrNull()
    }

    private fun isConferenceCall(call: Call): Boolean {
        val props = try { call.details?.callProperties ?: 0 } catch (_: Throwable) { 0 }
        val hasChildren = try { !call.children.isNullOrEmpty() } catch (_: Throwable) { false }
        return ((props and Call.Details.PROPERTY_CONFERENCE) != 0) || hasChildren
    }

    private fun isCallLive(call: Call): Boolean {
        val st = getTelecomState(call)
        return st != Call.STATE_DISCONNECTED && st != Call.STATE_DISCONNECTING
    }

    private fun hasCapability(call: Call, cap: Int): Boolean {
        val caps = try { call.details?.callCapabilities ?: 0 } catch (_: Throwable) { 0 }
        return (caps and cap) != 0
    }

    private fun getTelecomState(call: Call): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            call.details?.state ?: @Suppress("DEPRECATION") call.state
        } else {
            @Suppress("DEPRECATION")
            call.state
        }
    }

    private fun resolveDirection(call: Call, state: Int): CallDirection {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            when (call.details?.callDirection) {
                Call.Details.DIRECTION_INCOMING -> return CallDirection.INCOMING
                Call.Details.DIRECTION_OUTGOING -> return CallDirection.OUTGOING
            }
        }
        return if (state == Call.STATE_RINGING) CallDirection.INCOMING else CallDirection.OUTGOING
    }

    private fun extractNumber(call: Call): String {
        val handle = call.details?.handle ?: return ""
        val raw = handle.schemeSpecificPart?.takeIf { it.isNotBlank() } ?: handle.toString()
        return Uri.decode(raw)
    }

    private fun mapTelecomState(state: Int, direction: CallDirection): CallState {
        return when (state) {
            Call.STATE_RINGING -> CallState.INCOMING
            Call.STATE_DIALING,
            Call.STATE_SELECT_PHONE_ACCOUNT -> CallState.CALLING
            Call.STATE_CONNECTING -> CallState.CONNECTING
            Call.STATE_ACTIVE,
            Call.STATE_HOLDING -> CallState.CONFIRMED
            Call.STATE_DISCONNECTED,
            Call.STATE_DISCONNECTING -> CallState.DISCONNECTED
            else -> if (direction == CallDirection.INCOMING) CallState.INCOMING else CallState.CALLING
        }
    }
}
