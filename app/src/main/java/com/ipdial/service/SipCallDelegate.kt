package com.ipdial.service

import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState
import com.ipdial.data.sip.MizuBalanceEngine
import com.ipdial.data.sip.MizuBalanceSource
import com.ipdial.data.sip.MizuParsedBalance
import com.ipdial.util.DeviceUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.pjsip.pjsua2.*

/**
 * PJSIP Call callback delegate.
 * Extracted from [SipEngine] inner class to top-level.
 */
class SipCallDelegate(
    acct: Account,
    callId: Int = -1,
    private val accountId: String = "",
    private val callMap: MutableMap<Int, SipCallDelegate>,
    private val _callSession: MutableStateFlow<CallSession?>,
    private val audioManager: AudioManager,
    private val endpoint: () -> Endpoint?,
    private val log: (String, Boolean) -> Unit,
    private val onBalanceDetected: (String, MizuParsedBalance) -> Unit = { _, _ -> }
) : Call(acct, callId) {

    private val deleteScheduled = java.util.concurrent.atomic.AtomicBoolean(false)
    private var ecEnforcedForCallId = -1
    private var mediaDumpScheduled = false
    private var audioWatchdogActive = false

    internal fun hasScheduledNativeDelete(): Boolean = deleteScheduled.get()
    // Last codec detected for this call — used to avoid redundant state updates.
    private var detectedCodec: String? = null

    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * Samsung OneUI Telecom flips the device into the cellular "SIM CALL" audio mode
     * the moment a connection becomes ACTIVE (logcat: "Audio focus entering SIM CALL state").
     * In that mode the telephony HAL owns the microphone and our OpenSL capture reads
     * digital silence, so the far end hears nothing (DTMF still passes since it bypasses
     * the mic). This watchdog reclaims the audio path for VoIP for the duration of the call.
     */
    private val audioWatchdog = object : Runnable {
        override fun run() {
            if (!audioWatchdogActive) return
            try {
                val curMode = audioManager.mode
                if (curMode != AudioManager.MODE_IN_COMMUNICATION) {
                    audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                    log("AUDIO WATCHDOG: mode was $curMode, restored MODE_IN_COMMUNICATION", false)
                }
                if (audioManager.isMicrophoneMute &&
                    _callSession.value?.isMuted != true) {
                    audioManager.isMicrophoneMute = false
                    log("AUDIO WATCHDOG: cleared microphone mute", false)
                }
            } catch (e: Throwable) {
                log("audio watchdog error: ${e.message}", true)
            }
            if (audioWatchdogActive) mainHandler.postDelayed(this, 700L)
        }
    }

    private fun startAudioWatchdog() {
        if (audioWatchdogActive) return
        audioWatchdogActive = true
        log("AUDIO WATCHDOG: started", false)
        mainHandler.post(audioWatchdog)
    }

    private fun safeStatusCode(ci: org.pjsip.pjsua2.CallInfo): Int {
        return try {
            ci.lastStatusCode?.swigValue() ?: 0
        } catch (e: Throwable) {
            0
        }
    }

    private fun stopAudioWatchdog() {
        if (!audioWatchdogActive) return
        audioWatchdogActive = false
        mainHandler.removeCallbacks(audioWatchdog)
        log("AUDIO WATCHDOG: stopped", false)
    }

    /**
     * Null the session after a short delay so the user hears the busy tone or a
     * remote announcement before the screen closes (Busy 486 / Request Terminated 487
     * gets 2s, everything else 500ms). Registers a grace deadline on SipEngine so the
     * 1s stale-session watchdog in the ViewModel does not preempt the hold. The
     * callId re-check ensures a pending null from an earlier call can never close a
     * newer call's session.
     */
    private fun scheduleSessionNull(callId: Int, statusCode: Int) {
        val isBusy = statusCode == 486 || statusCode == 487
        val delayMs = if (isBusy) 2000L else 500L
        SipEngine.beginDisconnectHold(delayMs)
        mainHandler.postDelayed({
            SipEngine.disconnectGraceUntilMs = 0L
            // Only null if no live SIP legs remain and the current session still belongs to this call.
            if (!SipEngine.hasAnyLiveSipCall() && _callSession.value?.callId == callId) {
                _callSession.value = null
                log("scheduleSessionNull: callId=$callId session nulled after ${delayMs}ms", false)
            }
        }, delayMs)
    }

    /**
     * Schedules the optional 2s-delayed native delete once and only once, no matter
     * which callback (onCallState or onCallTsxState) observes the disconnect first.
     * Without this, a disconnect seen only by onCallTsxState (e.g. remote BYE where
     * onCallState's info() throws) would never free the native Call object — and a
     * second lifecycle would clone the same dialog.
     */
    internal fun scheduleNativeDelete(callId: Int) {
        if (!deleteScheduled.compareAndSet(false, true)) return
        // Delay native delete by 2000ms (2s) so PJSIP worker finishes sending
        // 200 OK for remote BYE over UDP/TCP before destroying internal C++ struct.
        // 500ms was too short for unreliable UDP networks; 2s provides
        // sufficient margin for retransmissions.
        val callToDelete = this
        mainHandler.postDelayed({
            SipEngine.runOnPjsipThread {
                try {
                    val ep = SipEngine.endpoint
                    if (ep == null) {
                        log("DELAYED DELETE: endpoint already destroyed — skipping native delete for callId=$callId", false)
                        return@runOnPjsipThread
                    }
                    SipEngine.registerCurrentThreadEx()
                    synchronized(SipEngine.pjsipLock) {
                        try {
                            callToDelete.delete()
                            log("DELAYED DELETE: native call $callId deleted", false)
                        } catch (e: Throwable) {
                            // Double-delete from a raced hangup is benign now that the
                            // shared AtomicBoolean guard serializes deletion.
                            log("DELAYED DELETE: delete threw for callId=$callId: ${e.message}", true)
                        }
                    }
                } catch (e: Throwable) {
                    Log.e("SipEngine", "Failed to delete call on PJSIP thread", e)
                }
            }
        }, 2000L)
    }

    /**
     * Synchronously deletes the native Call object once if delayed deletion has not
     * already been claimed, ensuring PJSIP native structs are never double-deleted.
     */
    internal fun deleteNowIfNotScheduled(callId: Int, callerLabel: String) {
        if (!deleteScheduled.compareAndSet(false, true)) {
            log("$callerLabel: native delete already claimed for callId=$callId", false)
            return
        }
        val ep = SipEngine.endpoint
        if (ep == null) {
            log("$callerLabel: endpoint already destroyed — skipping native delete for callId=$callId", false)
            return
        }
        SipEngine.registerCurrentThreadEx()
        synchronized(SipEngine.pjsipLock) {
            if (SipEngine.endpoint == null) {
                log("$callerLabel: endpoint destroyed before delete lock — skipping native delete for callId=$callId", false)
                return
            }
            try {
                delete()
                log("$callerLabel: native call $callId deleted", false)
            } catch (e: Throwable) {
                log("$callerLabel: native delete threw for callId=$callId: ${e.message}", true)
            }
        }
    }

    override fun onCallState(prm: OnCallStateParam) {
        if (hasScheduledNativeDelete() || SipEngine.endpoint == null) return
        val currentCallId = try { getId() } catch (e: Throwable) {
            log("ONCALLSTATE ENTRY: getId() failed: ${e.message}", true)
            if (!SipEngine.hasAnyLiveSipCall()) {
                _callSession.value = null
            }
            return
        }
        try {
            if (currentCallId >= 0) {
                SipEngine.promotePendingOutgoingCallIfNeeded(currentCallId, this)
            }
            @Suppress("DEPRECATION")
            val threadInfo = "${Thread.currentThread().name}[${Thread.currentThread().id}]"
            log("ONCALLSTATE ENTRY: callId=$currentCallId thread=$threadInfo session=${_callSession.value?.callId}/${_callSession.value?.state} callMapSize=${callMap.size} callMapHasId=${callMap.containsKey(currentCallId)}", false)

            val ci = try { info } catch (e: Throwable) {
                log("Failed to get call info for call $currentCallId: ${e.message}", true)
                // Don't aggressively clean up here — info() often throws during
                // remote BYE processing because the call is mid-destruction.
                // Let onCallTsxState handle the cleanup after SIP transaction completes.
                log("ONCALLSTATE: info() threw, deferring cleanup to onCallTsxState", false)
                return
            }

            if (ci == null) {
                log("Call info is null for call $currentCallId", true)
                // Same as above: defer to onCallTsxState
                log("ONCALLSTATE: ci is null, deferring cleanup to onCallTsxState", false)
                return
            }

            log("Call $currentCallId state changed to ${ci.stateText} (code=${safeStatusCode(ci)}, reason=${ci.lastReason})", false)
            inspectSipEventForBalance(try { prm.e } catch (_: Throwable) { null }, MizuBalanceSource.SIP_CALL, ci.lastReason)
            val newState = when (ci.state) {
                pjsip_inv_state.PJSIP_INV_STATE_CALLING -> CallState.CALLING
                pjsip_inv_state.PJSIP_INV_STATE_INCOMING -> CallState.INCOMING
                pjsip_inv_state.PJSIP_INV_STATE_EARLY -> CallState.EARLY
                pjsip_inv_state.PJSIP_INV_STATE_CONNECTING -> CallState.CONNECTING
                pjsip_inv_state.PJSIP_INV_STATE_CONFIRMED -> CallState.CONFIRMED
                pjsip_inv_state.PJSIP_INV_STATE_DISCONNECTED,
                pjsip_inv_state.PJSIP_INV_STATE_NULL -> CallState.DISCONNECTED
                else -> CallState.IDLE
            }

            if (newState == CallState.DISCONNECTED || newState == CallState.IDLE) {
                val statusCode = safeStatusCode(ci)
                val statusReason = ci.lastReason
                log("ONCALLSTATE DISCONNECT BLOCK: callId=$currentCallId state=$newState code=$statusCode reason=$statusReason", false)

                try {
                    SipEngine.onCallDisconnected?.invoke(currentCallId)
                } catch (e: Throwable) {
                    log("onCallDisconnected callback failed: ${e.message}", true)
                }

                callMap.remove(currentCallId)
                val isFinal = SipEngine.handleLegDisconnected(
                    callId = currentCallId,
                    statusCode = statusCode,
                    statusReason = statusReason,
                    shouldRecordSessionNullGrace = true
                )

                if (isFinal) {
                    stopAudioWatchdog()
                    SipAudioController.clearPendingDtmf()

                    if (statusCode > 0 || !statusReason.isNullOrBlank()) {
                        SipEngine.pendingDisconnectInfo = Pair(if (statusCode > 0) statusCode else null, statusReason)
                    }

                    scheduleSessionNull(currentCallId, statusCode)

                    val resetDelayMs = if (statusCode == 486 || statusCode == 487) 2000L else 500L
                    mainHandler.postDelayed({
                        if (_callSession.value == null && !SipEngine.hasAnyLiveSipCall()) {
                            try {
                                if (audioManager.mode != AudioManager.MODE_NORMAL) {
                                    audioManager.mode = AudioManager.MODE_NORMAL
                                }
                                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                                    audioManager.clearCommunicationDevice()
                                } else {
                                    @Suppress("DEPRECATION")
                                    audioManager.isSpeakerphoneOn = false
                                }
                            } catch (e: Throwable) {
                                log("Failed to reset audio manager: ${e.message}", true)
                            }
                        }
                    }, resetDelayMs)

                    try {
                        SipEngine.stopRecordingAsync()
                    } catch (e: Throwable) {
                        log("Failed to schedule recorder stop on disconnect: ${e.message}", true)
                    }
                } else {
                    log("ONCALLSTATE DISCONNECT: other SIP leg(s) remain active — keeping audio & conference alive", false)
                }

                val disconnectCause = SipEngine.localHangupCauses.remove(currentCallId)
                    ?: android.telecom.DisconnectCause.REMOTE
                log("ONCALLSTATE DISCONNECT: callId=$currentCallId telecomCause=$disconnectCause (wasLocal=${disconnectCause != android.telecom.DisconnectCause.REMOTE})", false)
                SipConnectionService.disconnectCall(currentCallId, disconnectCause)

                scheduleNativeDelete(currentCallId)
            } else {
                log("ONCALLSTATE ELSE: callId=$currentCallId newState=$newState sessionBefore=${_callSession.value?.state}", false)
                SipEngine.updateSipLeg(currentCallId) { leg ->
                    leg.copy(
                        callId = currentCallId,
                        state = newState,
                        isRecording = if (newState == CallState.CONFIRMED && leg.isRecordingPending) SipEngine.recorder != null else leg.isRecording
                    )
                }
                log("ONCALLSTATE ELSE: callId=$currentCallId sessionAfter=${_callSession.value?.state}", false)

                // The media-dump diagnostic is a debug-only tool that records mic/TX
                // probes and samples levels 6s after the call goes CONFIRMED.
                //
                // It MUST NOT run in production:
                //  * It calls native `this.dump()` on the Main thread and then blocks the
                //    Main thread for ~7s (300ms + 12 x 500ms sleeps). Blocking the Main
                //    thread for that long after a call triggers an ANR ("app isn't
                //    responding") and the process gets stopped — exactly the
                //    "stops after making a call" symptom.
                //  * It touches the native Call after the call may have disconnected and
                //    been deleted, which can SIGSEGV the process.
                //
                // So: gate it to debug builds, run it on a background thread, and bail
                // out as soon as the call is no longer active.
                if (newState == CallState.CONFIRMED && !mediaDumpScheduled && com.ipdial.BuildConfig.DEBUG
                        && System.getProperty("ipdial.mediaDump") == "1") {
                    mediaDumpScheduled = true
                    log("ONCALLSTATE CONFIRMED: scheduling media dump in 6s (debug only; ipdial.mediaDump=1)", false)
                    val dumpCall = this
                    val dumpCallId = currentCallId
                    CoroutineScope(Dispatchers.IO).launch {
                        try {
                            delay(6000)
                            // Only proceed if the call is still live; otherwise the native
                            // Call has already been deleted and touching it would crash.
                            if (!callMap.containsKey(dumpCallId)) {
                                log("MEDIA DUMP: call $dumpCallId already disconnected — skipping", false)
                                return@launch
                            }
                            if (SipEngine.endpoint == null) {
                                log("MEDIA DUMP: endpoint already destroyed — skipping", false)
                                return@launch
                            }
                            // The dump touches native pjsua2 objects from a coroutine
                            // thread. It MUST be serialized with everything else that
                            // touches pjsua2 (worker callbacks are guarded by the same
                            // monitor), otherwise it races the SIP worker and aborts the
                            // process with a pj_mutex_unlock assertion.
                            synchronized(SipEngine.pjsipLock) {
                                SipEngine.registerCurrentThreadEx()
                                log("=== MEDIA DUMP (6s post-CONFIRMED) callId=$dumpCallId ===", false)
                                val dump = try { dumpCall.dump(true, "") } catch (e: Throwable) { "call dump failed: ${e.message}" }
                                dump.split('\n').forEach { line -> log(line, false) }
                                Thread.sleep(300)
                                log("=== MIC VS TX LEVELS (sample every 500ms while speaking) ===", false)
                                val capMedia = try { SipEngine.endpoint?.audDevManager()?.captureDevMedia } catch (e: Throwable) { null }
                                val callMedia = try { SipEngine.endpoint?.audDevManager()?.playbackDevMedia } catch (e: Throwable) { null }
                                var recMic: org.pjsip.pjsua2.AudioMediaRecorder? = null
                                var recTx: org.pjsip.pjsua2.AudioMediaRecorder? = null
                                try {
                                    val probeDir = SipEngine.probeDir()
                                    if (probeDir != null) {
                                        recMic = org.pjsip.pjsua2.AudioMediaRecorder().also { it.createRecorder(java.io.File(probeDir, "probe_mic.wav").absolutePath) }
                                        recTx = org.pjsip.pjsua2.AudioMediaRecorder().also { it.createRecorder(java.io.File(probeDir, "probe_tx.wav").absolutePath) }
                                        capMedia?.startTransmit(recMic)
                                        callMedia?.startTransmit(recTx)
                                        log("PROBE: recording mic+tx to ${probeDir.absolutePath}", false)
                                    } else {
                                        log("PROBE: probeDir unavailable", false)
                                    }
                                } catch (e: Throwable) {
                                    log("PROBE: recorder setup failed: ${e.message}", true)
                                }
                                if (capMedia != null || callMedia != null) {
                                    repeat(12) { i ->
                                        if (!callMap.containsKey(dumpCallId)) {
                                            log("MEDIA DUMP: call $dumpCallId ended mid-sampling — stopping", false)
                                            return@synchronized
                                        }
                                        try {
                                            val capRx = capMedia?.getRxLevel() ?: -1
                                            val callTx = callMedia?.getTxLevel() ?: -1
                                            log("LEVELS[$i]: captureRx=$capRx callTx=$callTx", false)
                                        } catch (e: Throwable) {
                                            log("level sample $i failed: ${e.message}", true)
                                        }
                                        try { Thread.sleep(500) } catch (e: InterruptedException) { /* ignore */ }
                                    }
                                } else {
                                    log("LEVELS: could not obtain capture or call media", false)
                                }
                                try {
                                    recMic?.let { r ->
                                        try { capMedia?.stopTransmit(r) } catch (e: Throwable) {}
                                        r.delete()
                                    }
                                    recTx?.let { r ->
                                        try { callMedia?.stopTransmit(r) } catch (e: Throwable) {}
                                        r.delete()
                                    }
                                    log("PROBE: cleaned up recorders", false)
                                } catch (e: Throwable) {
                                    log("PROBE: cleanup failed: ${e.message}", true)
                                }
                            }
                        } catch (e: Throwable) {
                            log("media dump failed: ${e.message}", true)
                        }
                    }
                }

                if ((newState == CallState.EARLY || newState == CallState.CONFIRMED) && !audioWatchdogActive) {
                    startAudioWatchdog()
                }

                if (newState == CallState.CONFIRMED) {
                    log("ONCALLSTATE: Call confirmed, ensuring audio path is active", false)
                    try {
                        // Ensure capture/playback devices are open (without restarting live streams)
                        // and rebuild conference/call audio bridges + flush any buffered DTMF.
                        SipEngine.reopenAndBridgeCallAudio(targetCallId = currentCallId, reason = "CONFIRMED")
                        SipEngine.activatePendingRecordingIfAny()
                        mainHandler.post {
                            SipEngine.audioRouter?.routeAudioToDefault()
                        }
                    } catch (e: Throwable) {
                        log("Failed to verify audio setup on CONFIRMED: ${e.message}", true)
                    }
                }

                val legDirection = SipEngine.sipLegs[currentCallId]?.direction
                    ?: _callSession.value?.direction
                SipConnectionService.updateCallState(currentCallId, newState, legDirection)
            }
        } catch (e: Throwable) {
            log("ONCALLSTATE EXCEPTION: callId=$currentCallId error=${e.message}", true)
            // Removed: DO NOT null _callSession.value here! It hides the UI for a live call!
        }
    }

    override fun onCallTsxState(prm: OnCallTsxStateParam) {
        if (hasScheduledNativeDelete() || SipEngine.endpoint == null) return
        try {
            inspectSipEventForBalance(try { prm.e } catch (_: Throwable) { null }, MizuBalanceSource.SIP_INFO)
            val currentCallId = try { getId() } catch (_: Throwable) { -1 }
            if (currentCallId != -1) {
                SipEngine.promotePendingOutgoingCallIfNeeded(currentCallId, this)
                val callInfo = try { info } catch (_: Throwable) { null }
                if (callInfo == null || callInfo.state == pjsip_inv_state.PJSIP_INV_STATE_DISCONNECTED || callInfo.state == pjsip_inv_state.PJSIP_INV_STATE_NULL) {
                    val hasLeg = SipEngine.sipLegs.containsKey(currentCallId) || callMap.containsKey(currentCallId)
                    if (hasLeg) {
                        log("ONCALLTSXSTATE: Disconnect detected for callId=$currentCallId, executing cleanup", false)
                        val statusCode = if (callInfo != null) safeStatusCode(callInfo) else 0
                        val statusReason = callInfo?.lastReason
                        try { SipEngine.onCallDisconnected?.invoke(currentCallId) } catch (_: Throwable) {}
                        callMap.remove(currentCallId)
                        val isFinal = SipEngine.handleLegDisconnected(
                            callId = currentCallId,
                            statusCode = statusCode,
                            statusReason = statusReason,
                            shouldRecordSessionNullGrace = true
                        )
                        if (isFinal) {
                            stopAudioWatchdog()
                            SipAudioController.clearPendingDtmf()
                            try {
                                SipEngine.stopRecordingAsync()
                            } catch (e: Throwable) {
                                log("ONCALLTSXSTATE: failed to schedule recorder stop: ${e.message}", true)
                            }
                            if (statusCode > 0 || !statusReason.isNullOrBlank()) {
                                SipEngine.pendingDisconnectInfo = Pair(if (statusCode > 0) statusCode else null, statusReason)
                            }
                            scheduleSessionNull(currentCallId, statusCode)
                        }
                        val disconnectCause = SipEngine.localHangupCauses.remove(currentCallId)
                            ?: android.telecom.DisconnectCause.REMOTE
                        log("ONCALLTSXSTATE: callId=$currentCallId telecomCause=$disconnectCause (wasLocal=${disconnectCause != android.telecom.DisconnectCause.REMOTE})", false)
                        SipConnectionService.disconnectCall(currentCallId, disconnectCause)
                        scheduleNativeDelete(currentCallId)
                    }
                }
            }
        } catch (e: Throwable) {
            log("onCallTsxState exception: ${e.message}", true)
        }
    }

    override fun onCallMediaState(prm: OnCallMediaStateParam) {
        if (hasScheduledNativeDelete() || SipEngine.endpoint == null) return
        // Never perform blocking Android AudioManager Binder IPC on the native PJSIP
        // worker thread: dispatch Android audio setup to mainHandler and run native
        // pjsua2 media queries and conference-bridge wiring on the single PjsipThread.
        try {
            val currentCallId = try { getId() } catch (_: Throwable) { -1 }
            if (currentCallId >= 0) {
                SipEngine.promotePendingOutgoingCallIfNeeded(currentCallId, this)
            }
            mainHandler.post {
                if (hasScheduledNativeDelete() || SipEngine.endpoint == null) return@post
                try {
                    if (audioManager.mode != AudioManager.MODE_IN_COMMUNICATION) {
                        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                    }
                    val legMuted = (currentCallId >= 0 && SipEngine.sipLegs[currentCallId]?.isMuted == true) ||
                        SipEngine.callSession.value?.isMuted == true
                    audioManager.isMicrophoneMute = legMuted
                    SipEngine.audioRouter?.requestAudioFocus()
                } catch (e: Throwable) {
                    log("Audio setup failed in onCallMediaState: ${e.message}", true)
                }
            }

            SipEngine.runOnPjsipThread {
                if (hasScheduledNativeDelete() || SipEngine.endpoint == null) return@runOnPjsipThread
                SipEngine.registerCurrentThreadEx()
                synchronized(SipEngine.pjsipLock) {
                    onCallMediaStateLocked(currentCallId)
                }
            }
        } catch (e: Throwable) {
            log("onCallMediaState outer failed: ${e.message}", true)
        }
    }

    private fun onCallMediaStateLocked(capturedCallId: Int) {
        try {
            if (hasScheduledNativeDelete() || SipEngine.endpoint == null) return
            val ci = try { info } catch (e: Throwable) {
                log("Failed to get call info in onCallMediaState: ${e.message}", true)
                return
            }

            if (ci == null) {
                log("Call info is null in onCallMediaState", true)
                return
            }

            val currentCallId = if (capturedCallId >= 0) capturedCallId else try { getId() } catch (_: Throwable) { -1 }
            log("onCallMediaState: callId=$currentCallId state=${ci.stateText} mediaCount=${ci.media.size}", false)

            val adm = try { endpoint()?.audDevManager() } catch (_: Throwable) { null }
            val captureMedia = SipEngine.safeCaptureDevMedia(adm)
            val playbackMedia = SipEngine.safePlaybackDevMedia(adm)

            var hasActiveAudio = false
            for (i in 0 until ci.media.size.toInt()) {
                try {
                    val mi = ci.media.get(i)
                    if (mi.type == pjmedia_type.PJMEDIA_TYPE_AUDIO &&
                        mi.status == pjsua_call_media_status.PJSUA_CALL_MEDIA_ACTIVE) {
                        hasActiveAudio = true
                        if (captureMedia == null || playbackMedia == null) {
                            val missing = listOfNotNull(
                                "capture" to (captureMedia == null),
                                "playback" to (playbackMedia == null)
                            ).filter { it.second }.joinToString { it.first }
                            log(
                                "onCallMediaState: WARNING callId=$currentCallId media stream ACTIVE " +
                                    "but local audio device is NULL (missing: $missing) — " +
                                    "this is a local audio-device-open failure, NOT a network/NAT issue. " +
                                    "Fix the device-open path (AudioRecord/AudioTrack/permissions) — TURN will not fix this.",
                                true
                            )
                        }

                        // Detect and surface the negotiated codec to the UI for this leg.
                        val codecName = try {
                            getStreamInfo(mi.index.toLong())?.codecName ?: ""
                        } catch (_: Throwable) { "" }
                        if (codecName.isNotBlank()) {
                            val clean = codecName.trim().uppercase()
                            if (clean != detectedCodec) {
                                detectedCodec = clean
                                val isHd = CallAudioQualityHelper.isSipCodecHd(clean)
                                log("onCallMediaState: negotiated codec for callId=$currentCallId = $clean (hd=$isHd)", false)
                                SipEngine.updateSipLeg(currentCallId) {
                                    it.copy(negotiatedCodec = clean, isHdAudio = isHd)
                                }
                            }
                        }
                    }
                } catch (e: Throwable) {
                    log("Failed to process media state for stream $i: ${e.message}", true)
                }
            }

            if (hasActiveAudio) {
                SipEngine.rebuildConferenceAudioBridgeLocked()
                log("onCallMediaState: Conference/call audio bridge rebuilt for callId=$currentCallId (captureMedia=$captureMedia, playbackMedia=$playbackMedia)", false)
                mainHandler.post {
                    SipEngine.audioRouter?.routeAudioToDefault()
                }
            }

            // Flush any DTMF digits that were keyed while the media was still
            // being established (CALLING/EARLY). The stream is ACTIVE here, so
            // RFC2833 can now be sent.
            SipAudioController.flushPendingDtmf()

            // Task 7 — graceful degradation on media/turn failures.
            if (ci.media.size > 0) {
                val anyMediaError = (0 until ci.media.size.toInt()).any { idx ->
                    try {
                        ci.media.get(idx).status == pjsua_call_media_status.PJSUA_CALL_MEDIA_ERROR
                    } catch (_: Throwable) { false }
                }
                val leg = SipEngine.sipLegs[currentCallId]
                if (anyMediaError && leg != null) {
                    log(
                        "onCallMediaState: MEDIA ERROR callId=$currentCallId — " +
                            "ICE/TURN transport failed (quota exhausted, relay unreachable, or UDP blocked). " +
                            "Failing call with user-visible error instead of leaving a stuck call screen.",
                        true
                    )
                    SipEngine.mediaFailureToastShownFor = currentCallId
                    try {
                        hangup(CallOpParam(false))
                    } catch (e: Throwable) {
                        log("onCallMediaState: hangup after media error failed: ${e.message}", true)
                    }
                }
            }
        } catch (e: Throwable) {
            log("onCallMediaState failed: ${e.message}", true)
        }
    }

    override fun onCallSdpCreated(prm: OnCallSdpCreatedParam) {
        if (hasScheduledNativeDelete() || SipEngine.endpoint == null) return
        try {
            val callId = try { getId() } catch (_: Throwable) { -1 }
            val localWholeSdp = try { prm.sdp?.wholeSdp } catch (_: Throwable) { null }
            val remoteWholeSdp = try { prm.remSdp?.wholeSdp } catch (_: Throwable) { null }
            val localSummary = SipRegistrationPolicy.summarizeSdpAddressLines(localWholeSdp)
            val remoteSummary = SipRegistrationPolicy.summarizeSdpAddressLines(remoteWholeSdp)
            log("SDP callId=$callId local=[$localSummary] remote=[$remoteSummary]", false)
            if (SipRegistrationPolicy.hasSdpAddressFamilyMismatch(localWholeSdp, remoteWholeSdp)) {
                log(
                    "SDP FAMILY MISMATCH callId=$callId local=[$localSummary] remote=[$remoteSummary] — carrier NAT64/SIP-ALG rewrite detected",
                    true
                )
            }
            val accId = resolveBalanceAccountId()
            if (!accId.isNullOrBlank() && !remoteWholeSdp.isNullOrBlank()) {
                SipEngine.onNat64Ipv6RewriteDetected(accId, "SDP", remoteWholeSdp)
            }
        } catch (_: Throwable) {
        }
    }

    override fun onInstantMessage(prm: OnInstantMessageParam) {
        if (hasScheduledNativeDelete() || SipEngine.endpoint == null) return
        try {
            val accId = resolveBalanceAccountId() ?: return
            val fromUri = try { prm.fromUri.orEmpty() } catch (_: Throwable) { "" }
            val body = try { prm.msgBody.orEmpty() } catch (_: Throwable) { "" }
            val wholeMsg = try { prm.rdata?.wholeMsg } catch (_: Throwable) { null }
            val parsed = wholeMsg?.takeIf { it.isNotBlank() }?.let {
                MizuBalanceEngine.extractFromRawSipMessage(it, MizuBalanceSource.SIP_MESSAGE)
            } ?: body.takeIf { it.isNotBlank() }?.let {
                MizuBalanceEngine.parseSystemSipMessageBody(it, fromUri, MizuBalanceSource.SIP_MESSAGE)
            }
            if (parsed != null) {
                onBalanceDetected(accId, parsed)
            }
        } catch (_: Throwable) {}
    }

    private fun resolveBalanceAccountId(): String? =
        accountId.takeIf { it.isNotBlank() }
            ?: SipEngine.sipLegs[try { getId() } catch (_: Throwable) { -1 }]?.accountId?.takeIf { it.isNotBlank() }
            ?: _callSession.value?.accountId?.takeIf { it.isNotBlank() }

    private fun inspectSipEventForBalance(
        event: SipEvent?,
        defaultSource: MizuBalanceSource,
        fallbackReason: String? = null
    ) {
        val accId = resolveBalanceAccountId() ?: return
        try {
            val wholeMsg = extractWholeMsgSafely(event)
            if (!wholeMsg.isNullOrBlank()) {
                val src = when {
                    wholeMsg.startsWith("NOTIFY ", ignoreCase = true) -> MizuBalanceSource.SIP_SUBSCRIBE_NOTIFY
                    wholeMsg.startsWith("INFO ", ignoreCase = true) -> MizuBalanceSource.SIP_INFO
                    wholeMsg.startsWith("MESSAGE ", ignoreCase = true) -> MizuBalanceSource.SIP_MESSAGE
                    else -> defaultSource
                }
                val parsed = MizuBalanceEngine.extractFromRawSipMessage(wholeMsg, src)
                if (parsed != null) {
                    onBalanceDetected(accId, parsed)
                    return
                }
            }
            if (!fallbackReason.isNullOrBlank()) {
                val fromReason = MizuBalanceEngine.parseKeyValueSoftswitchBalance(fallbackReason, defaultSource)
                if (fromReason != null) {
                    onBalanceDetected(accId, fromReason)
                }
            }
        } catch (_: Throwable) {}
    }

    private fun extractWholeMsgSafely(event: SipEvent?): String? {
        if (event == null) return null
        return try {
            when (event.type) {
                pjsip_event_id_e.PJSIP_EVENT_RX_MSG -> event.body?.rxMsg?.rdata?.wholeMsg
                pjsip_event_id_e.PJSIP_EVENT_TSX_STATE -> {
                    val tsxState = event.body?.tsxState
                    if (tsxState?.type == pjsip_event_id_e.PJSIP_EVENT_RX_MSG) {
                        tsxState.src?.rdata?.wholeMsg
                    } else null
                }
                else -> null
            }
        } catch (_: Throwable) {
            null
        }
    }
}
