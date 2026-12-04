package com.ipdial.service.sim

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.util.Log
import com.ipdial.AppState
import com.ipdial.data.model.AudioDeviceMode
import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallLogEntry
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState
import com.ipdial.data.model.CallTransport
import com.ipdial.data.repository.AccountRepository
import com.ipdial.data.repository.CallLogRepository
import com.ipdial.data.repository.ContactsRepository
import com.ipdial.service.CallPresentationPolicy
import com.ipdial.service.CallPresentationTracker
import com.ipdial.service.IncomingCallPresentationHelper
import com.ipdial.service.SipRingtonePlayer
import com.ipdial.service.SipWakeLockManager
import com.ipdial.service.activeCallStartTime
import com.ipdial.service.cancelIncomingNotification
import com.ipdial.service.createNotificationChannels
import com.ipdial.service.showCallNotificationStatic
import com.ipdial.service.showMissedCallNotification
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
import java.util.concurrent.atomic.AtomicInteger

/**
 * Manages active cellular SIM calls delivered by Telecom to [SimInCallService],
 * exposing unified [CallSession] & audio state for IPDial's Compose call UI.
 */
object SimCallManager {

    private const val TAG = "SimCallManager"
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val callIdSeq = AtomicInteger(10000)

    @Volatile private var inCallService: InCallService? = null
    @Volatile private var activeCall: Call? = null
    @Volatile private var activeCallback: Call.Callback? = null
    @Volatile private var ringtonePlayer: SipRingtonePlayer? = null
    @Volatile private var wakeLockManager: SipWakeLockManager? = null
    @Volatile private var appContext: Context? = null

    @Volatile private var wasConfirmed: Boolean = false
    @Volatile private var wasHdAudio: Boolean = false
    @Volatile private var confirmedAtMs: Long = 0L
    @Volatile private var loggedCallLogId: String? = null
    @Volatile private var vibratedForCallId: Int = -1
    @Volatile private var supportedRouteMask: Int = CallAudioState.ROUTE_EARPIECE or CallAudioState.ROUTE_SPEAKER

    @Volatile private var pendingOutgoingNumber: String = ""
    @Volatile private var pendingOutgoingHandle: PhoneAccountHandle? = null
    @Volatile private var pendingOutgoingAtMs: Long = 0L
    @Volatile private var pendingPreviewCanceled: Boolean = false
    private var pendingPreviewWatchdogJob: kotlinx.coroutines.Job? = null

    private val _callSession = MutableStateFlow<CallSession?>(null)
    val callSession: StateFlow<CallSession?> = _callSession.asStateFlow()

    private val _pendingAccountSelection = MutableStateFlow<PendingSimSelection?>(null)
    val pendingAccountSelection: StateFlow<PendingSimSelection?> = _pendingAccountSelection.asStateFlow()

    private val _audioDeviceMode = MutableStateFlow(AudioDeviceMode.EARPIECE)
    val audioDeviceMode: StateFlow<AudioDeviceMode> = _audioDeviceMode.asStateFlow()

    private val _hasBluetoothDevice = MutableStateFlow(false)
    val hasBluetoothDevice: StateFlow<Boolean> = _hasBluetoothDevice.asStateFlow()

    fun hasActiveCall(): Boolean {
        val session = _callSession.value
        return activeCall != null && session != null && session.state != CallState.DISCONNECTED
    }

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
        if (activeCall != null) return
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
            isMainActivityForeground = AppState.isMainActivityForeground
        )
        showCallNotificationStatic(
            context = ctx,
            callerName = previewSession.remoteDisplayName,
            callId = callId,
            alertBanner = false
        )
        pendingPreviewWatchdogJob = scope.launch {
            delay(8_000L)
            if (activeCall == null && _callSession.value?.callId == callId) {
                cancelPendingOutgoingPreview()
            }
        }
    }

    fun cancelPendingOutgoingPreview() {
        pendingPreviewWatchdogJob?.cancel()
        pendingPreviewWatchdogJob = null
        if (activeCall == null) {
            pendingPreviewCanceled = true
            _callSession.value = null
            appContext?.let { cancelIncomingNotification(it) }
            CallPresentationTracker.onCallEndedCleanup()
        }
    }

    fun selectPhoneAccount(handle: PhoneAccountHandle) {
        val call = activeCall
        _pendingAccountSelection.value = null
        if (call == null) return
        try {
            call.phoneAccountSelected(handle, false)
            val ctx = appContext
            if (ctx != null) {
                val resolvedLabel = SimPhoneAccountHelper.resolveLabelForHandle(ctx, handle)
                _callSession.value = _callSession.value?.copy(
                    accountId = handle.id,
                    lineLabel = resolvedLabel
                )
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
                ringtonePlayer = SipRingtonePlayer(ctx, am, repo)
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
        if (activeCall === call) return
        val ctx = service.applicationContext

        val rawState = getTelecomState(call)
        val number = extractNumber(call)
        if (UssdHelper.isUssdCode(number) ||
            rawState == Call.STATE_DISCONNECTED ||
            rawState == Call.STATE_DISCONNECTING
        ) {
            Log.d(TAG, "Ignoring transient USSD/disconnected Telecom call: number=$number state=$rawState")
            cancelPendingOutgoingPreview()
            return
        }

        val direction = resolveDirection(call, rawState)
        if (pendingPreviewCanceled && direction == CallDirection.OUTGOING &&
            (System.currentTimeMillis() - pendingOutgoingAtMs) in 0L..5_000L
        ) {
            pendingPreviewCanceled = false
            try {
                call.disconnect()
            } catch (_: Throwable) {}
            return
        }
        pendingPreviewCanceled = false
        pendingPreviewWatchdogJob?.cancel()
        pendingPreviewWatchdogJob = null

        val existingPreview = _callSession.value?.takeIf {
            activeCall == null &&
                it.transport == CallTransport.SIM &&
                it.direction == CallDirection.OUTGOING &&
                direction == CallDirection.OUTGOING
        }

        activeCallback?.let { prevCb ->
            try {
                activeCall?.unregisterCallback(prevCb)
            } catch (_: Throwable) {}
        }

        activeCall = call
        wasConfirmed = false
        wasHdAudio = false
        confirmedAtMs = 0L
        loggedCallLogId = null
        vibratedForCallId = -1

        val callerDisplay = call.details?.callerDisplayName?.takeIf { it.isNotBlank() }
            ?: existingPreview?.remoteDisplayName?.takeIf { it.isNotBlank() }
            ?: number
        val lineLabel = SimPhoneAccountHelper.resolveLabelForHandle(ctx, call.details?.accountHandle)
            .takeIf { it.isNotBlank() && it != "SIM" }
            ?: existingPreview?.lineLabel
            ?: SimPhoneAccountHelper.resolveLabelForHandle(ctx, call.details?.accountHandle)
        val callId = existingPreview?.callId ?: callIdSeq.incrementAndGet()
        val callLogId = existingPreview?.callLogId ?: UUID.randomUUID().toString()
        val startedAtMs = existingPreview?.startedAtMs ?: System.currentTimeMillis()
        val mappedState = mapTelecomState(rawState, direction)

        val isHd = com.ipdial.service.CallAudioQualityHelper.isTelecomHdAudio(call.details)
        if (isHd) wasHdAudio = true

        val initialSession = CallSession(
            callId = callId,
            accountId = call.details?.accountHandle?.id ?: existingPreview?.accountId ?: "sim",
            remoteUri = number.ifBlank { existingPreview?.remoteUri.orEmpty() },
            remoteDisplayName = callerDisplay,
            direction = direction,
            state = mappedState,
            isOnHold = rawState == Call.STATE_HOLDING,
            callLogId = callLogId,
            startedAtMs = startedAtMs,
            transport = CallTransport.SIM,
            lineLabel = lineLabel,
            isHdAudio = isHd
        )
        _callSession.value = initialSession
        CallPresentationTracker.onCallStarted(
            session = initialSession,
            isMainActivityForeground = AppState.isMainActivityForeground
        )

        if (number.isNotBlank()) {
            scope.launch {
                try {
                    val contact = ContactsRepository(ctx).lookupDeviceContactByNumber(number)
                    if (contact != null && activeCall === call) {
                        val cur = _callSession.value
                        if (cur != null && cur.callId == callId) {
                            val updatedCur = cur.copy(remoteDisplayName = contact.name)
                            _callSession.value = updatedCur
                            val isIncomingRinging = updatedCur.direction == CallDirection.INCOMING &&
                                (updatedCur.state == CallState.INCOMING || updatedCur.state == CallState.EARLY)
                            val shouldUpdateNotif = if (isIncomingRinging) {
                                IncomingCallPresentationHelper.shouldPresentIncomingOverLockScreen(AppState.isForeground, ctx)
                            } else {
                                CallPresentationPolicy.shouldKeepOngoingCallNotification(updatedCur)
                            }
                            if (shouldUpdateNotif) {
                                showCallNotificationStatic(ctx, contact.name, callId)
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Contact lookup failed for SIM call: ${e.message}")
                }
            }
        }

        val callback = object : Call.Callback() {
            override fun onStateChanged(call: Call, state: Int) {
                if (activeCall !== call) return
                handleStateUpdate(ctx, call, state)
            }

            override fun onDetailsChanged(call: Call, details: Call.Details?) {
                if (activeCall !== call || details == null) return
                val cur = _callSession.value ?: return
                val newNum = details.handle?.schemeSpecificPart?.takeIf { it.isNotBlank() }?.let { android.net.Uri.decode(it) } ?: cur.remoteUri
                if (UssdHelper.isUssdCode(newNum)) {
                    Log.d(TAG, "Ignoring transient USSD Telecom call updated in details: $newNum")
                    activeCallback?.let { cb ->
                        try {
                            call.unregisterCallback(cb)
                        } catch (_: Throwable) {}
                    }
                    activeCallback = null
                    forceClear()
                    return
                }
                val newName = details.callerDisplayName?.takeIf { it.isNotBlank() } ?: cur.remoteDisplayName
                val newLine = SimPhoneAccountHelper.resolveLabelForHandle(ctx, details.accountHandle)
                val isHd = com.ipdial.service.CallAudioQualityHelper.isTelecomHdAudio(details)
                if (isHd) wasHdAudio = true
                val updated = cur.copy(
                    remoteUri = newNum,
                    remoteDisplayName = newName,
                    lineLabel = newLine,
                    isHdAudio = isHd
                )
                _callSession.value = updated
                if ((newName != cur.remoteDisplayName || newLine != cur.lineLabel) &&
                    CallPresentationPolicy.shouldKeepOngoingCallNotification(updated)
                ) {
                    val isIncomingRinging = updated.direction == CallDirection.INCOMING &&
                        (updated.state == CallState.INCOMING || updated.state == CallState.EARLY)
                    if (!isIncomingRinging) {
                        showCallNotificationStatic(ctx, updated.remoteDisplayName, updated.callId, alertBanner = false)
                    }
                }
            }
        }
        activeCallback = callback
        call.registerCallback(callback)

        handleStateUpdate(ctx, call, rawState)
    }

    fun onCallRemoved(service: InCallService, call: Call) {
        if (activeCall !== call) return
        val ctx = service.applicationContext
        val previousSession = _callSession.value
        activeCallback?.let { cb ->
            try {
                call.unregisterCallback(cb)
            } catch (_: Throwable) {}
        }
        activeCallback = null
        activeCall = null
        ringtonePlayer?.stopRingtone()
        wakeLockManager?.releaseWakeLock()
        cancelIncomingNotification(ctx)

        previousSession?.let { session ->
            persistCallLogIfNeeded(ctx, session, call)
        }
        activeCallStartTime = 0L

        val remainingCall = service.calls?.firstOrNull { candidate ->
            candidate !== call &&
                candidate.details?.accountHandle?.componentName?.packageName != ctx.packageName &&
                getTelecomState(candidate).let { st ->
                    st != Call.STATE_DISCONNECTED && st != Call.STATE_DISCONNECTING
                } &&
                !UssdHelper.isUssdCode(extractNumber(candidate))
        }
        if (remainingCall != null) {
            onCallAdded(service, remainingCall)
            return
        }

        _pendingAccountSelection.value = null
        _callSession.value = null
        _audioDeviceMode.value = AudioDeviceMode.EARPIECE
        CallPresentationTracker.onCallEndedCleanup(
            previousSession?.let { CallPresentationTracker.callKeyFor(it) }
        )
    }

    fun onBringToForeground(service: InCallService, showDialpad: Boolean) {
        onServiceBound(service)
        val ctx = service.applicationContext
        val liveCall = activeCall ?: service.calls?.firstOrNull { candidate ->
            candidate.details?.accountHandle?.componentName?.packageName != ctx.packageName &&
                getTelecomState(candidate).let { st ->
                    st != Call.STATE_DISCONNECTED && st != Call.STATE_DISCONNECTING
                } &&
                !UssdHelper.isUssdCode(extractNumber(candidate))
        }?.also { onCallAdded(service, it) }

        val session = _callSession.value
        if (liveCall != null && session != null && session.state != CallState.DISCONNECTED && session.state != CallState.IDLE) {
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

    fun onCallAudioStateChanged(audioState: CallAudioState?) {
        if (audioState == null) return
        supportedRouteMask = audioState.supportedRouteMask
        _hasBluetoothDevice.value = (supportedRouteMask and CallAudioState.ROUTE_BLUETOOTH) != 0

        val mode = when {
            (audioState.route and CallAudioState.ROUTE_BLUETOOTH) != 0 -> AudioDeviceMode.BLUETOOTH
            (audioState.route and CallAudioState.ROUTE_SPEAKER) != 0 -> AudioDeviceMode.SPEAKER
            else -> AudioDeviceMode.EARPIECE
        }
        _audioDeviceMode.value = mode

        _callSession.value?.let { cur ->
            val updated = cur.copy(
                isMuted = audioState.isMuted,
                isSpeaker = mode == AudioDeviceMode.SPEAKER
            )
            _callSession.value = updated
            appContext?.let { ctx -> updateWakeLocks(ctx, updated, mode) }
        }
    }

    private fun handleStateUpdate(ctx: Context, call: Call, telecomState: Int) {
        val current = _callSession.value ?: return
        val mappedState = mapTelecomState(telecomState, current.direction)
        val isHold = telecomState == Call.STATE_HOLDING
        val isHd = com.ipdial.service.CallAudioQualityHelper.isTelecomHdAudio(call.details)
        if (isHd) wasHdAudio = true

        val updated = current.copy(
            state = mappedState,
            isOnHold = isHold,
            isHdAudio = isHd
        )
        _callSession.value = updated

        when (telecomState) {
            Call.STATE_RINGING -> {
                _pendingAccountSelection.value = null
                getOrCreateWakeLockManager(ctx).acquireWakeLockForIncoming()
                ringtonePlayer?.playRingtone()
                if (IncomingCallPresentationHelper.shouldPresentIncomingOverLockScreen(AppState.isForeground, ctx)) {
                    showCallNotificationStatic(ctx, updated.remoteDisplayName, updated.callId)
                }
                IncomingCallPresentationHelper.launchCallActivityIfPolicyAllows(ctx, updated)
            }
            Call.STATE_SELECT_PHONE_ACCOUNT -> {
                ringtonePlayer?.stopRingtone()
                handleSelectPhoneAccountState(ctx, call, updated)
            }
            Call.STATE_NEW,
            Call.STATE_PULLING_CALL -> {
                if (updated.direction == CallDirection.OUTGOING) {
                    ringtonePlayer?.stopRingtone()
                    presentOutgoingOrActiveCall(ctx, updated)
                }
            }
            Call.STATE_DIALING,
            Call.STATE_CONNECTING -> {
                _pendingAccountSelection.value = null
                ringtonePlayer?.stopRingtone()
                presentOutgoingOrActiveCall(ctx, updated)
            }
            Call.STATE_ACTIVE -> {
                _pendingAccountSelection.value = null
                ringtonePlayer?.stopRingtone()
                wasConfirmed = true
                if (confirmedAtMs == 0L) {
                    confirmedAtMs = System.currentTimeMillis()
                    activeCallStartTime = confirmedAtMs
                }
                if (vibratedForCallId != updated.callId) {
                    vibratedForCallId = updated.callId
                    triggerConnectVibrationIfEnabled(ctx)
                }
                // Keep persistent CallStyle ongoing notification alive across foreground/background/screen lock
                // so SystemUI ongoing call chip and lockscreen always stay owned by DialDuo.
                presentOutgoingOrActiveCall(ctx, updated)
            }
            Call.STATE_HOLDING -> {
                ringtonePlayer?.stopRingtone()
                showCallNotificationStatic(ctx, updated.remoteDisplayName, updated.callId)
            }
            Call.STATE_DISCONNECTED,
            Call.STATE_DISCONNECTING -> {
                _pendingAccountSelection.value = null
                ringtonePlayer?.stopRingtone()
                wakeLockManager?.releaseWakeLock()
                cancelIncomingNotification(ctx)
                CallPresentationTracker.onCallEndedCleanup(CallPresentationTracker.callKeyFor(updated))
                persistCallLogIfNeeded(ctx, updated, call)
                activeCallStartTime = 0L
                val disconnectedCallId = updated.callId
                scope.launch {
                    delay(220)
                    if (_callSession.value?.callId == disconnectedCallId) {
                        _callSession.value = null
                        activeCall = null
                    }
                }
            }
        }
        updateWakeLocks(ctx, updated, _audioDeviceMode.value)
    }

    private fun presentOutgoingOrActiveCall(ctx: Context, session: CallSession) {
        val launched = IncomingCallPresentationHelper.launchCallActivityIfPolicyAllows(ctx, session)
        val shouldPopMinimizedBanner = CallPresentationPolicy.shouldShowMinimizedSimBannerNotification(
            session = session,
            isAppForeground = AppState.isForeground,
            isCallUiLaunching = launched || CallPresentationTracker.isCallUiLaunching(),
            isDeviceLockedOrScreenOff = IncomingCallPresentationHelper.isDeviceLockedOrScreenOff(ctx)
        ) && CallPresentationTracker.consumeInitialBackgroundBannerAlert(session)

        showCallNotificationStatic(
            context = ctx,
            callerName = session.remoteDisplayName,
            callId = session.callId,
            alertBanner = shouldPopMinimizedBanner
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
            if (androidx.core.content.ContextCompat.checkSelfPermission(
                    ctx,
                    android.Manifest.permission.READ_PHONE_STATE
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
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
            val shouldBanner = !uiShown && CallPresentationPolicy.shouldShowMinimizedSimBannerNotification(
                session = session,
                isAppForeground = AppState.isForeground,
                isCallUiLaunching = false,
                isDeviceLockedOrScreenOff = IncomingCallPresentationHelper.isDeviceLockedOrScreenOff(ctx)
            ) && CallPresentationTracker.consumeInitialBackgroundBannerAlert(session)
            showCallNotificationStatic(ctx, session.remoteDisplayName, session.callId, alertBanner = shouldBanner)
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

    private fun persistCallLogIfNeeded(ctx: Context, session: CallSession, call: Call) {
        if (UssdHelper.isUssdCode(session.remoteUri)) return
        if (loggedCallLogId == session.callLogId) return
        loggedCallLogId = session.callLogId

        val durationSec = if (confirmedAtMs > 0L) {
            ((System.currentTimeMillis() - confirmedAtMs) / 1000L).coerceAtLeast(0L)
        } else {
            0L
        }
        val missed = !wasConfirmed && session.direction == CallDirection.INCOMING
        val cause = call.details?.disconnectCause
        val entry = CallLogEntry(
            id = session.callLogId,
            accountId = session.accountId,
            remoteUri = session.remoteUri,
            remoteDisplayName = session.remoteDisplayName,
            direction = session.direction,
            missed = missed,
            timestampMs = session.startedAtMs,
            durationSeconds = durationSec,
            disconnectCode = cause?.code,
            disconnectReason = cause?.reason?.toString(),
            transport = CallTransport.SIM,
            lineLabel = session.lineLabel.ifBlank { "SIM" },
            isHdAudio = wasHdAudio || session.isHdAudio
        )

        scope.launch {
            try {
                CallLogRepository.getInstance(ctx).insert(entry)
                if (missed) {
                    showMissedCallNotification(ctx, session.remoteDisplayName, session.remoteUri)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to persist SIM call log: ${e.message}")
            }
        }
    }

    fun answerCall() {
        ringtonePlayer?.stopRingtone()
        try {
            activeCall?.answer(VideoProfile.STATE_AUDIO_ONLY)
        } catch (e: Exception) {
            Log.e(TAG, "answerCall failed: ${e.message}")
        }
    }

    fun hangup() {
        ringtonePlayer?.stopRingtone()
        val call = activeCall
        if (call == null) {
            cancelPendingOutgoingPreview()
            return
        }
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

    fun forceClear() {
        _pendingAccountSelection.value = null
        ringtonePlayer?.stopRingtone()
        wakeLockManager?.releaseWakeLock()
        appContext?.let { cancelIncomingNotification(it) }
        CallPresentationTracker.onCallEndedCleanup()
        activeCallStartTime = 0L
        _callSession.value = null
        activeCall = null
    }

    fun toggleMute() {
        val nextMuted = !(_callSession.value?.isMuted ?: false)
        try {
            @Suppress("DEPRECATION")
            inCallService?.setMuted(nextMuted)
            _callSession.value = _callSession.value?.copy(isMuted = nextMuted)
        } catch (e: Exception) {
            Log.e(TAG, "toggleMute failed: ${e.message}")
        }
    }

    fun toggleHold() {
        val call = activeCall ?: return
        val state = getTelecomState(call)
        try {
            if (state == Call.STATE_HOLDING) {
                call.unhold()
            } else {
                call.hold()
            }
        } catch (e: Exception) {
            Log.e(TAG, "toggleHold failed: ${e.message}")
        }
    }

    fun toggleSpeaker() {
        val currentlySpeaker = _audioDeviceMode.value == AudioDeviceMode.SPEAKER
        val targetRoute = if (currentlySpeaker) CallAudioState.ROUTE_EARPIECE else CallAudioState.ROUTE_SPEAKER
        setTelecomAudioRoute(targetRoute, if (currentlySpeaker) AudioDeviceMode.EARPIECE else AudioDeviceMode.SPEAKER)
    }

    fun cycleAudioDevice() {
        val btSupported = (supportedRouteMask and CallAudioState.ROUTE_BLUETOOTH) != 0
        val current = _audioDeviceMode.value
        val next = when (current) {
            AudioDeviceMode.EARPIECE -> AudioDeviceMode.SPEAKER
            AudioDeviceMode.SPEAKER -> if (btSupported) AudioDeviceMode.BLUETOOTH else AudioDeviceMode.EARPIECE
            AudioDeviceMode.BLUETOOTH -> AudioDeviceMode.EARPIECE
        }
        val targetRoute = when (next) {
            AudioDeviceMode.SPEAKER -> CallAudioState.ROUTE_SPEAKER
            AudioDeviceMode.BLUETOOTH -> CallAudioState.ROUTE_BLUETOOTH
            AudioDeviceMode.EARPIECE -> CallAudioState.ROUTE_EARPIECE
        }
        setTelecomAudioRoute(targetRoute, next)
    }

    private fun setTelecomAudioRoute(route: Int, mode: AudioDeviceMode) {
        try {
            @Suppress("DEPRECATION")
            inCallService?.setAudioRoute(route)
            _audioDeviceMode.value = mode
            val updated = _callSession.value?.copy(isSpeaker = mode == AudioDeviceMode.SPEAKER)
            _callSession.value = updated
            appContext?.let { ctx -> updateWakeLocks(ctx, updated, mode) }
        } catch (e: Exception) {
            Log.e(TAG, "setTelecomAudioRoute($route) failed: ${e.message}")
        }
    }

    fun sendDtmf(digit: Char) {
        val call = activeCall ?: return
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

    fun silenceRinger() {
        ringtonePlayer?.stopRingtone()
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
        return android.net.Uri.decode(raw)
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
