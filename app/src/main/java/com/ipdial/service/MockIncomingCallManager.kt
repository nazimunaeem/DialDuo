package com.ipdial.service

import android.content.Context
import android.media.AudioManager
import android.util.Log
import com.ipdial.data.model.AudioDeviceMode
import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState
import com.ipdial.data.model.CallTransport
import com.ipdial.data.repository.AccountRepository
import com.ipdial.data.scheduler.ScheduledCallAlertService
import com.ipdial.service.sim.SimCallManager
import com.ipdial.service.sim.SimLine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Simulates an incoming SIM 1 call entirely locally so the user can test
 * incoming UI styles, ringtones, or scheduled incoming calls (instant or scheduled)
 * without touching SIP sockets, carrier Telecom APIs, or real call history.
 */
object MockIncomingCallManager {

    private const val TAG = "MockIncomingCall"
    const val MOCK_ACCOUNT_ID = "mock_sim_1"
    const val MOCK_SIM_1_LABEL = "SIM 1"
    const val DEFAULT_MOCK_CALLER_NAME = "John Doe"
    const val DEFAULT_MOCK_PHONE_NUMBER = "+1 555-0199"
    private const val RING_TIMEOUT_MS = 45_000L

    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private val _callSession = MutableStateFlow<CallSession?>(null)
    val callSession: StateFlow<CallSession?> = _callSession.asStateFlow()

    private val _audioDeviceMode = MutableStateFlow(AudioDeviceMode.EARPIECE)
    val audioDeviceMode: StateFlow<AudioDeviceMode> = _audioDeviceMode.asStateFlow()

    private var ringtonePlayer: SipRingtonePlayer? = null
    private var durationJob: Job? = null
    private var ringTimeoutJob: Job? = null
    private var disconnectClearJob: Job? = null
    private var nextMockCallId = -50_000
    private var connectedStartMs = 0L

    fun isMockCall(session: CallSession?): Boolean =
        session != null && (session.accountId == MOCK_ACCOUNT_ID || session.callId <= -50_000)

    fun resolveSim1Label(simLines: List<SimLine>): String =
        simLines.firstOrNull { it.label.equals(MOCK_SIM_1_LABEL, ignoreCase = true) }?.label
            ?: MOCK_SIM_1_LABEL

    fun startMockIncomingCall(
        context: Context,
        callerName: String = "",
        phoneNumber: String = "",
        simLabel: String = MOCK_SIM_1_LABEL,
        launchUi: Boolean = true
    ): CallSession {
        val appContext = context.applicationContext
        cancelTimersAndRingtone()
        disconnectClearJob?.cancel()
        disconnectClearJob = null

        val resolvedNumber = phoneNumber.trim().ifBlank { DEFAULT_MOCK_PHONE_NUMBER }
        val resolvedName = callerName.trim().ifBlank {
            if (phoneNumber.isBlank()) DEFAULT_MOCK_CALLER_NAME else ""
        }
        val resolvedLine = simLabel.trim().ifBlank { MOCK_SIM_1_LABEL }
        val callId = nextMockCallId--
        connectedStartMs = 0L
        _audioDeviceMode.value = AudioDeviceMode.EARPIECE

        val session = CallSession(
            callId = callId,
            accountId = MOCK_ACCOUNT_ID,
            remoteUri = resolvedNumber,
            remoteDisplayName = resolvedName,
            direction = CallDirection.INCOMING,
            state = CallState.INCOMING,
            transport = CallTransport.SIM,
            lineLabel = resolvedLine
        )
        _callSession.value = session

        if (SipEngine.callSession.value == null && SimCallManager.callSession.value == null) {
            activeCallStartTime = 0L
        }

        silencedCallId = -1
        ensureRingtonePlayer(appContext).playRingtone()

        ringTimeoutJob = scope.launch {
            delay(RING_TIMEOUT_MS)
            val current = _callSession.value
            if (current != null && current.callId == callId && current.state == CallState.INCOMING) {
                hangup(appContext)
            }
        }

        if (launchUi) {
            val launched = IncomingCallPresentationHelper.launchCallActivity(
                context = appContext,
                callId = callId,
                isIncomingRinging = true
            )
            Log.d(TAG, "Started mock incoming call id=$callId sim=$resolvedLine launched=$launched")
        }
        return session
    }

    fun answer(context: Context) {
        val current = _callSession.value ?: return
        val appContext = context.applicationContext
        ringTimeoutJob?.cancel()
        ringTimeoutJob = null
        ringtonePlayer?.stopRingtone()
        ScheduledCallAlertService.stop(appContext)

        if (current.state == CallState.CONFIRMED) return

        val startMs = System.currentTimeMillis()
        connectedStartMs = startMs
        if (SipEngine.callSession.value == null && SimCallManager.callSession.value == null) {
            activeCallStartTime = startMs
        }
        _callSession.value = current.copy(
            state = CallState.CONFIRMED,
            isOnHold = false,
            durationSeconds = 0L
        )
        durationJob?.cancel()
        durationJob = scope.launch {
            while (isActive) {
                delay(1_000L)
                val live = _callSession.value ?: break
                if (live.state == CallState.DISCONNECTED || live.state == CallState.IDLE) break
                val elapsed = ((System.currentTimeMillis() - connectedStartMs) / 1_000L).coerceAtLeast(0L)
                _callSession.update { it?.copy(durationSeconds = elapsed) }
            }
        }
    }

    fun hangup(context: Context? = null) {
        val current = _callSession.value ?: return
        val appContext = context?.applicationContext
        cancelTimersAndRingtone()
        if (appContext != null) {
            ScheduledCallAlertService.stop(appContext)
        }
        if (SipEngine.callSession.value == null && SimCallManager.callSession.value == null) {
            activeCallStartTime = 0L
        }
        connectedStartMs = 0L
        _audioDeviceMode.value = AudioDeviceMode.EARPIECE
        _callSession.value = current.copy(state = CallState.DISCONNECTED)
        disconnectClearJob?.cancel()
        disconnectClearJob = scope.launch {
            delay(250L)
            if (_callSession.value?.callId == current.callId) {
                _callSession.value = null
            }
        }
    }

    fun forceClear(context: Context? = null) {
        cancelTimersAndRingtone()
        disconnectClearJob?.cancel()
        disconnectClearJob = null
        if (context != null) {
            ScheduledCallAlertService.stop(context.applicationContext)
        }
        if (SipEngine.callSession.value == null && SimCallManager.callSession.value == null) {
            activeCallStartTime = 0L
        }
        connectedStartMs = 0L
        _audioDeviceMode.value = AudioDeviceMode.EARPIECE
        _callSession.value = null
    }

    @Volatile private var silencedCallId: Int = -1

    fun isRingerPlaying(): Boolean = ringtonePlayer?.isRingingOrVibrating == true

    fun silenceRinger() {
        _callSession.value?.callId?.let { silencedCallId = it }
        ringtonePlayer?.stopRingtone()
    }

    fun toggleMute() {
        _callSession.update { current ->
            current?.copy(isMuted = !current.isMuted)
        }
    }

    fun toggleSpeaker() {
        val next = if (_audioDeviceMode.value == AudioDeviceMode.SPEAKER) {
            AudioDeviceMode.EARPIECE
        } else {
            AudioDeviceMode.SPEAKER
        }
        _audioDeviceMode.value = next
        _callSession.update { current ->
            current?.copy(isSpeaker = next == AudioDeviceMode.SPEAKER)
        }
    }

    fun selectAudioDevice(mode: AudioDeviceMode) {
        val next = if (mode == AudioDeviceMode.SPEAKER) AudioDeviceMode.SPEAKER else AudioDeviceMode.EARPIECE
        _audioDeviceMode.value = next
        _callSession.update { current ->
            current?.copy(isSpeaker = next == AudioDeviceMode.SPEAKER)
        }
    }

    fun cycleAudioDevice() {
        toggleSpeaker()
    }

    fun toggleHold() {
        _callSession.update { current ->
            if (current == null || current.state != CallState.CONFIRMED) return@update current
            current.copy(isOnHold = !current.isOnHold)
        }
    }

    private fun ensureRingtonePlayer(appContext: Context): SipRingtonePlayer {
        return ringtonePlayer ?: synchronized(this) {
            ringtonePlayer ?: SipRingtonePlayer(
                context = appContext,
                audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager,
                repo = AccountRepository(appContext),
                onExternalSilenceRequested = { silenceRinger() }
            ).also { ringtonePlayer = it }
        }
    }

    private fun cancelTimersAndRingtone() {
        ringTimeoutJob?.cancel()
        ringTimeoutJob = null
        durationJob?.cancel()
        durationJob = null
        ringtonePlayer?.stopRingtone()
    }
}
