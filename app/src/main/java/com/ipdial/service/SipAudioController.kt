package com.ipdial.service

import android.util.Log
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState
import com.ipdial.util.DeviceUtil
import kotlinx.coroutines.flow.MutableStateFlow
import org.pjsip.pjsua2.*

/**
 * Audio control for SIP calls.
 * Extracted from [SipEngine] — handles mute, speaker, volume, recording, DTMF, and hold.
 */
object SipAudioController {

    private const val TAG = "SipEngine"
    const val MIC_GAIN_REAL = 1.15f
    const val MIC_GAIN_EMULATOR = 2.5f

    /**
     * Fixed default PJSIP RX bridge gain applied at call start. Set to 4.2f (maps to
     * 1.4x via [callVolumeToPjsipLevel]) for crisp, clear speech without digital peak
     * clipping on wideband G.722 or loud voices, while native STREAM_VOICE_CALL volume
     * controls full output loudness via the hardware rocker.
     */
    const val DEFAULT_RX_VOLUME = 4.2f

    /** DTMF digits keyed while the call media was not yet ACTIVE (CALLING/EARLY or
     * re-INVITE unhold), flushed by [flushPendingDtmf] once the audio path is up. */
    private val pendingDtmfChars = java.util.Collections.synchronizedList(mutableListOf<Char>())

    // NOTE (verified 2026-09-23 on OPPO against sip.amarip.net gw 103.170.231.10):
    // The amarip/webvoice platform was previously routed through SIP INFO
    // (application/dtmf-relay). Live capture showed PJSIP retransmitting those
    // INFO requests forever — the gateway never answered them (no 200 OK, then
    // call died with 408 Request Timeout). So DTMF now uses RFC 2833 first with
    // SIP INFO only as a fallback when the telephone-event channel is missing,
    // exactly like every other provider.

    /**
     * Maps the app's 0..6 volume-bar scale to PJSIP's conference-bridge level,
     * where 1.0 = no adjustment, 0 = muted, 2.0 = amplified two times. Feeding
     * the raw 0..6 factor into the bridge would over-amp/clip outgoing audio.
     */
    fun callVolumeToPjsipLevel(factor: Float): Float = (factor / 3f).coerceIn(0f, 2f)

    fun setMute(muted: Boolean) {
        if (SipEngine.isAudioManagerInitialized()) {
            try {
                SipEngine.audioManager.isMicrophoneMute = muted
            } catch (_: Throwable) {}
        }
        SipEngine.runOnPjsipThread {
            SipEngine.registerCurrentThreadEx()
            synchronized(SipEngine.pjsipLock) {
                val conf = SipEngine.sipConferenceState.value
                val targetIds = if (conf.isInConference && conf.primaryLeg?.inConference == true) {
                    conf.conferenceParticipants.filter { !it.isOnHold }.map { it.callId }
                } else {
                    listOfNotNull(conf.primaryLeg?.callId ?: SipEngine._callSession.value?.callId)
                }
                val isEmulator = DeviceUtil.isEmulator()
                val baseGain = if (isEmulator) MIC_GAIN_EMULATOR else MIC_GAIN_REAL
                val txLevel = if (muted) 0f else baseGain
                targetIds.forEach { cid ->
                    SipEngine.callMap[cid]?.let { call ->
                        try {
                            val ci = call.info
                            for (i in 0 until ci.media.size.toInt()) {
                                val mi = ci.media.get(i)
                                if (mi.type == pjmedia_type.PJMEDIA_TYPE_AUDIO &&
                                    mi.status == pjsua_call_media_status.PJSUA_CALL_MEDIA_ACTIVE
                                ) {
                                    val aud = AudioMedia.typecastFromMedia(call.getMedia(mi.index.toLong()))
                                    aud.adjustTxLevel(txLevel)
                                }
                            }
                        } catch (e: Throwable) {
                            SipEngine.logEx("setMute failed for callId=$cid: ${e.message}", true)
                        }
                    }
                }
                SipEngine.updateAllAudibleLegsMute(muted)
                if (SipEngine.isAudioManagerInitialized()) {
                    try {
                        SipEngine.audioManager.isMicrophoneMute = muted
                    } catch (_: Throwable) {}
                }
            }
        }
    }

    fun setSpeaker(enabled: Boolean) {
        SipEngine.logEx("setSpeaker: $enabled", false)
        SipEngine.updateAllAudibleLegsSpeaker(enabled)
    }

    fun setCallVolume(factor: Float) {
        SipEngine.runOnPjsipThread {
            SipEngine.registerCurrentThreadEx()
            synchronized(SipEngine.pjsipLock) {
                SipEngine.logEx("Adjusting call volume (listening) to factor: $factor", false)
                val level = callVolumeToPjsipLevel(factor)
                SipEngine.callMap.forEach { (cid, call) ->
                    try {
                        val ci = call.info
                        for (i in 0 until ci.media.size.toInt()) {
                            val mi = ci.media.get(i)
                            if (mi.type == pjmedia_type.PJMEDIA_TYPE_AUDIO &&
                                mi.status == pjsua_call_media_status.PJSUA_CALL_MEDIA_ACTIVE
                            ) {
                                val aud = AudioMedia.typecastFromMedia(call.getMedia(mi.index.toLong()))
                                aud.adjustRxLevel(level)
                            }
                        }
                    } catch (e: Throwable) {
                        SipEngine.logEx("setCallVolume failed for callId=$cid: ${e.message}", true)
                    }
                }
                SipEngine.updateAllAudibleLegsRxVolume(factor)
            }
        }
    }

    fun startRecording(filePath: String) {
        SipEngine.startRecording(filePath)
        SipEngine.sipLegs.keys.toList().forEach { cid ->
            SipEngine.sipLegs[cid]?.let { SipEngine.sipLegs[cid] = it.copy(isRecordingPending = false, isRecording = true) }
        }
        SipEngine.syncSipState()
    }

    fun stopRecording() {
        SipEngine.stopRecording()
        SipEngine.sipLegs.keys.toList().forEach { cid ->
            SipEngine.sipLegs[cid]?.let { SipEngine.sipLegs[cid] = it.copy(isRecordingPending = false, isRecording = false) }
        }
        SipEngine.syncSipState()
    }

    /** Start recording as soon as the call becomes active, without interrupting dialing. */
    fun startRecordingWhenActive(filePath: String) {
        SipEngine.sipLegs.keys.toList().forEach { cid ->
            SipEngine.sipLegs[cid]?.let { SipEngine.sipLegs[cid] = it.copy(isRecordingPending = true) }
        }
        SipEngine.syncSipState()
        SipEngine.startRecordingWhenActive(filePath)
    }

    private fun resolveDtmfTargetCalls(): List<Pair<Int, Call>> {
        val conf = SipEngine.sipConferenceState.value
        val candidateIds = if (conf.isInConference && conf.primaryLeg?.inConference == true) {
            conf.conferenceParticipants.filter { !it.isOnHold }.map { it.callId }
        } else {
            listOfNotNull(conf.primaryLeg?.callId ?: SipEngine._callSession.value?.callId)
        }
        return candidateIds.mapNotNull { cid ->
            SipEngine.callMap[cid]?.let { cid to it }
        }
    }

    fun sendDtmf(digit: Char) {
        SipEngine.runOnPjsipThread {
            SipEngine.registerCurrentThreadEx()
            val targets = resolveDtmfTargetCalls()
            var sentAny = false
            targets.forEach { (cid, call) ->
                val leg = SipEngine.sipLegs[cid] ?: SipEngine._callSession.value
                if (leg != null && leg.state == CallState.CONFIRMED && !leg.isOnHold) {
                    if (trySendDtmf(call, digit)) {
                        sentAny = true
                    }
                }
            }
            if (!sentAny) {
                pendingDtmfChars.add(digit)
                SipEngine.logEx("sendDtmf: no unheld CONFIRMED leg ready, buffering '$digit'", false)
            }
        }
    }

    /**
     * Delivers a single digit automatically: RFC 4733/2833 telephone-event RTP
     * (PJSIP `dialDtmf`) by default, falling back to an in-dialog SIP INFO request
     * (`application/dtmf-relay` body, `Signal=<digit>`) when the telephone-event
     * channel is unavailable. Returns true when the digit was accepted for sending.
     */
    private fun trySendDtmf(call: Call, digit: Char): Boolean {
        return try {
            call.dialDtmf(digit.toString())
            true
        } catch (fallbackCause: Throwable) {
            SipEngine.logEx("sendDtmf: RFC2833 unavailable (${fallbackCause.message}) — switching to SIP INFO for '$digit'", true)
            try {
                sendSipInfoDtmf(call, digit)
                true
            } catch (e: Throwable) {
                SipEngine.logEx("sendDtmf failed for '$digit': ${e.message} (buffering for retry)", true)
                false
            }
        }
    }

    /**
     * Sends a single digit as an in-dialog SIP INFO request using the classic
     * `application/dtmf-relay` body (`Signal=<digit>`). Widely understood by
     * call-through/PBX gateways (Asterisk, most VAS platforms) that do not
     * interpret RFC 2833 telephone-event RTP.
     */
    private fun sendSipInfoDtmf(call: Call, digit: Char) {
        val prm = CallSendRequestParam().apply { method = "INFO" }
        prm.txOption = SipTxOption().apply {
            contentType = "application/dtmf-relay"
            msgBody = "Signal=$digit\r\nDuration=160"
        }
        call.sendRequest(prm)
    }

    /** Whether the call's audio stream is ACTIVE and can carry DTMF (RFC2833). */
    private fun isCallMediaActive(call: Call): Boolean {
        return try {
            val ci = call.info
            for (i in 0 until ci.media.size.toInt()) {
                val mi = ci.media.get(i)
                if (mi.type == pjmedia_type.PJMEDIA_TYPE_AUDIO &&
                    mi.status == pjsua_call_media_status.PJSUA_CALL_MEDIA_ACTIVE) {
                    return true
                }
            }
            false
        } catch (e: Throwable) {
            SipEngine.logEx("isCallMediaActive failed: ${e.message}", true)
            false
        }
    }

    /**
     * Sends any DTMF digits that were buffered while the call media was not yet
     * ACTIVE (e.g. digits keyed during the CALLING/EARLY phase). Safe to call
     * whenever the audio path is (re)established; it is a no-op when there is no
     * active media or nothing is buffered.
     */
    fun flushPendingDtmf() {
        SipEngine.runOnPjsipThread {
            SipEngine.registerCurrentThreadEx()
            if (pendingDtmfChars.isEmpty()) return@runOnPjsipThread
            val readyCalls = resolveDtmfTargetCalls().filter { (cid, call) ->
                val leg = SipEngine.sipLegs[cid] ?: SipEngine._callSession.value
                (leg?.state == CallState.CONFIRMED || isCallMediaActive(call)) && leg?.isOnHold != true
            }
            if (readyCalls.isEmpty()) return@runOnPjsipThread
            SipEngine.logEx("flushPendingDtmf: sending buffered digits ${pendingDtmfChars.joinToString("")}", false)
            val iterator = pendingDtmfChars.iterator()
            while (iterator.hasNext()) {
                val d = iterator.next()
                var sent = false
                readyCalls.forEach { (_, call) ->
                    if (trySendDtmf(call, d)) sent = true
                }
                if (sent) iterator.remove()
            }
        }
    }

    /** Drops any buffered DTMF digits (call ended / new call about to start). */
    fun clearPendingDtmf() {
        pendingDtmfChars.clear()
    }

    fun holdCall(onHold: Boolean) {
        SipEngine.runOnPjsipThread {
            SipEngine.registerCurrentThreadEx()
            var needAudioReopen = false
            val syncedHoldIds = mutableListOf<Int>()
            synchronized(SipEngine.pjsipLock) {
                val conf = SipEngine.sipConferenceState.value
                val inConfForeground = conf.isInConference && conf.primaryLeg?.inConference == true
                val targetIds = if (inConfForeground) {
                    conf.conferenceParticipants.map { it.callId }
                } else {
                    listOfNotNull(conf.primaryLeg?.callId ?: SipEngine._callSession.value?.callId)
                }

                targetIds.forEach { cid ->
                    val call = SipEngine.callMap[cid] ?: return@forEach
                    val leg = SipEngine.sipLegs[cid] ?: return@forEach
                    try {
                        if (onHold) {
                            SipEngine.disconnectCallMediaLinksLocked(cid)
                            call.setHold(CallOpParam(true))
                            SipEngine.sipLegs[cid] = leg.copy(isOnHold = true)
                            syncedHoldIds.add(cid)
                        } else {
                            call.reinvite(SipEngine.createUnholdCallOpParam())
                            SipEngine.sipLegs[cid] = leg.copy(isOnHold = false)
                            syncedHoldIds.add(cid)
                            needAudioReopen = true
                        }
                    } catch (e: Throwable) {
                        SipEngine.logEx("holdCall($onHold) failed for callId=$cid: ${e.message}", true)
                    }
                }
                SipEngine.syncSipState()
            }
            syncedHoldIds.forEach { cid ->
                SipConnectionService.syncHoldState(cid, onHold)
            }
            if (needAudioReopen) {
                SipEngine.forceAudioDevicesForCall()
                SipEngine.forceEcForCallAudio()
                synchronized(SipEngine.pjsipLock) {
                    SipEngine.rebuildConferenceAudioBridgeLocked()
                }
                if (SipEngine.isAudioManagerInitialized()) {
                    val shouldMute = SipEngine.callSession.value?.isMuted == true
                    try {
                        SipEngine.audioManager.isMicrophoneMute = shouldMute
                    } catch (_: Throwable) {}
                }
            }
        }
    }
}
