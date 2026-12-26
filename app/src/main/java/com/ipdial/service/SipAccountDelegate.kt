package com.ipdial.service

import android.os.Handler
import android.os.Looper
import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState
import com.ipdial.data.model.RegStatus
import com.ipdial.data.model.RegistrationEvent
import com.ipdial.data.sip.MizuBalanceEngine
import com.ipdial.data.sip.MizuBalanceSource
import com.ipdial.data.sip.MizuParsedBalance
import org.pjsip.pjsua2.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * PJSIP Account callback delegate.
 * Extracted from [SipEngine] inner class to top-level.
 */
class SipAccountDelegate(
    private val accountId: String,
    private val callMap: MutableMap<Int, SipCallDelegate>,
    private val accountConfigs: MutableMap<String, com.ipdial.data.model.SipAccount>,
    private val _callSession: MutableStateFlow<CallSession?>,
    private val _registrationEvents: MutableSharedFlow<RegistrationEvent>,
    private val onIncomingCall: ((CallSession) -> Unit)?,
    private val log: (String, Boolean) -> Unit,
    private val onBalanceDetected: (String, MizuParsedBalance) -> Unit = { _, _ -> }
) : Account() {

    @Volatile
    private var isDisposed = false
    private val nativeDeleted = java.util.concurrent.atomic.AtomicBoolean(false)

    fun markDisposed() {
        isDisposed = true
    }

    fun deleteSafely() {
        markDisposed()
        if (!nativeDeleted.compareAndSet(false, true)) return
        try {
            delete()
        } catch (e: Throwable) {
            log("Account $accountId native delete error: ${e.message}", false)
        }
    }

    override fun onRegState(prm: OnRegStateParam) {
        if (isDisposed) return
        try {
            val ai = try { info } catch (e: Throwable) {
                log("CRITICAL: Account $accountId info retrieval failed: ${e.message}", true)
                return
            }

                if (ai == null) {
                    log("CRITICAL: Account $accountId info is null", true)
                    return
                }

                val statusCode = extractStatusCodeSafely(
                    primary = { ai.regStatus?.swigValue() },
                    fallback = { prm.code?.swigValue() }
                )
                val aiLastErr = try {
                    ai.regLastErr
                } catch (_: Throwable) {
                    0
                }
                val prmStatus = try {
                    prm.status
                } catch (_: Throwable) {
                    0
                }
                val regLastErr = if (aiLastErr != 0) aiLastErr else prmStatus
                val aiReason = try {
                    ai.regStatusText?.trim().orEmpty()
                } catch (_: Throwable) {
                    ""
                }
                val prmReason = try {
                    prm.reason?.trim().orEmpty()
                } catch (_: Throwable) {
                    ""
                }
                val rawReasonText = when {
                    aiReason.isNotBlank() -> aiReason
                    prmReason.isNotBlank() -> prmReason
                    else -> ""
                }
                val nativeErrText = if (regLastErr != 0) SipEngine.getNativeErrorText(regLastErr) else ""
                val reasonText = SipRegistrationPolicy.formatRegistrationErrorReason(
                    statusCode = statusCode,
                    regLastErr = regLastErr,
                    rawReason = rawReasonText,
                    nativeErrText = nativeErrText
                )
                log("onRegState: Account $accountId code=$statusCode err=$regLastErr reason=$reasonText active=${ai.regIsActive}", false)

                val status = classifyRegStatus(statusCode, ai.regIsActive, regLastErr, reasonText)
                when {
                    statusCode == 401 || statusCode == 403 ->
                        log("REG_AUTH_FAILED: Account $accountId auth failed (code=$statusCode, reason=$reasonText).", true)
                    statusCode == 423 ->
                        log("REG_TRANSIENT: Account $accountId code=423 ($reasonText) - stack will retry", false)
                    status == RegStatus.ERROR ->
                        log("REG_ERROR: Account $accountId code=$statusCode err=$regLastErr ($reasonText)", true)
                }
                log("REG_UPDATE: Account $accountId -> $status (code=$statusCode, reason=$reasonText)", false)
                _registrationEvents.tryEmit(RegistrationEvent(accountId, status, statusCode, reasonText, regLastErr))

                val regWholeMsg = try {
                    prm.rdata?.wholeMsg?.takeIf { it.isNotBlank() }
                } catch (_: Throwable) {
                    null
                }
                if (status == RegStatus.ERROR &&
                    SipRegistrationPolicy.isTransientTransportFailure(statusCode, regLastErr)
                ) {
                    SipEngine.onNat64Ipv6RegistrationFailed(accountId)
                } else if (!regWholeMsg.isNullOrBlank()) {
                    SipEngine.onNat64Ipv6RewriteDetected(accountId, "REGISTER", regWholeMsg)
                }
                val parsedFromRdata = regWholeMsg?.let { msg ->
                    MizuBalanceEngine.extractFromRawSipMessage(msg, MizuBalanceSource.SIP_REGISTER)
                }
                val parsedFromReason = parsedFromRdata ?: listOf(reasonText, aiReason, prmReason)
                    .firstOrNull { it.isNotBlank() }
                    ?.let { text ->
                        MizuBalanceEngine.parseKeyValueSoftswitchBalance(text, MizuBalanceSource.SIP_REGISTER)
                            ?: if (text.contains("balance", ignoreCase = true) || text.contains("credit", ignoreCase = true)) {
                                MizuBalanceEngine.parseLabeledBalanceText(text, MizuBalanceSource.SIP_REGISTER)
                            } else null
                    }
            if (parsedFromReason != null) {
                onBalanceDetected(accountId, parsedFromReason)
            }
        } catch (e: Throwable) {
            log("onRegState failed for account $accountId: ${e.message}", true)
        }
    }

    override fun onMwiInfo(prm: OnMwiInfoParam) {
        if (isDisposed) return
        try {
            val wholeMsg = try { prm.rdata?.wholeMsg } catch (_: Throwable) { null }
            val infoLine = try { prm.rdata?.info } catch (_: Throwable) { null }
            val parsed = wholeMsg?.takeIf { it.isNotBlank() }?.let {
                MizuBalanceEngine.extractFromRawSipMessage(it, MizuBalanceSource.SIP_SUBSCRIBE_NOTIFY)
            } ?: infoLine?.takeIf { it.isNotBlank() }?.let {
                MizuBalanceEngine.parseKeyValueSoftswitchBalance(it, MizuBalanceSource.SIP_SUBSCRIBE_NOTIFY)
            }
            if (parsed != null) {
                onBalanceDetected(accountId, parsed)
            }
        } catch (e: Throwable) {
            log("onMwiInfo balance check failed for $accountId: ${e.message}", false)
        }
    }

    override fun onInstantMessage(prm: OnInstantMessageParam) {
        if (isDisposed) return
        try {
            val fromUri = try { prm.fromUri.orEmpty() } catch (_: Throwable) { "" }
            val body = try { prm.msgBody.orEmpty() } catch (_: Throwable) { "" }
            val wholeMsg = try { prm.rdata?.wholeMsg } catch (_: Throwable) { null }
            val parsed = wholeMsg?.takeIf { it.isNotBlank() }?.let {
                MizuBalanceEngine.extractFromRawSipMessage(it, MizuBalanceSource.SIP_MESSAGE)
            } ?: body.takeIf { it.isNotBlank() }?.let {
                MizuBalanceEngine.parseSystemSipMessageBody(it, fromUri, MizuBalanceSource.SIP_MESSAGE)
            }
            if (parsed != null) {
                log("SIP MESSAGE balance captured for $accountId from $fromUri: ${parsed.displayText}", false)
                onBalanceDetected(accountId, parsed)
            }
        } catch (e: Throwable) {
            log("onInstantMessage balance check failed for $accountId: ${e.message}", false)
        }
    }

    private fun extractStatusCodeSafely(
        primary: () -> Int?,
        fallback: () -> Int?
    ): Int {
        val fromPrimary = try {
            SipRegistrationPolicy.extractSipStatusCode(primary(), null)
        } catch (e: Throwable) {
            SipRegistrationPolicy.extractSipStatusCode(null, e.message)
        }
        if (fromPrimary > 0) return fromPrimary

        return try {
            SipRegistrationPolicy.extractSipStatusCode(fallback(), null)
        } catch (e: Throwable) {
            SipRegistrationPolicy.extractSipStatusCode(null, e.message)
        }
    }

    companion object {
        internal fun classifyRegStatus(
            statusCode: Int,
            isActive: Boolean,
            regLastErr: Int = 0,
            reason: String = ""
        ): RegStatus = SipRegistrationPolicy.classifyRegistrationOutcome(
            statusCode = statusCode,
            isActive = isActive,
            regLastErr = regLastErr,
            reason = reason
        )

        internal fun shouldAcceptIncomingCallback(
            isDisposed: Boolean,
            endpointReady: Boolean,
            audioReady: Boolean,
            callId: Int,
            hasAccountConfig: Boolean
        ): Boolean = !isDisposed && endpointReady && audioReady && callId >= 0 && hasAccountConfig
    }

    private fun removeCallMappingIfOwned(callId: Int, call: SipCallDelegate) {
        if (callMap[callId] === call) {
            callMap.remove(callId)
        }
    }

    private fun cleanupIncomingCallOnThread(callId: Int, call: SipCallDelegate, callerLabel: String) {
        removeCallMappingIfOwned(callId, call)
        call.deleteNowIfNotScheduled(callId, callerLabel)
    }

    override fun onIncomingCall(prm: OnIncomingCallParam) {
        // CRITICAL: PJSIP reuses/mutates the OnIncomingCallParam object once this
        // callback returns, so any value read asynchronously inside the deferred
        // Handler block would be corrupted (e.g. prm.callId 0 -> 1799220516 ->
        // 913576). Capture it synchronously now and use the local copy everywhere.
        val callId = try {
            prm.callId
        } catch (e: Throwable) {
            log("onIncomingCall: failed to read callId: ${e.message}", true)
            return
        }
        val endpointReady = SipEngine.endpoint != null
        val audioReady = SipEngine.isAudioManagerInitialized()
        val hasAccountConfig = accountConfigs.containsKey(accountId)
        if (!shouldAcceptIncomingCallback(isDisposed, endpointReady, audioReady, callId, hasAccountConfig)) {
            log(
                "Ignoring onIncomingCall callId=$callId for $accountId " +
                    "(disposed=$isDisposed, endpoint=$endpointReady, audio=$audioReady, hasConfig=$hasAccountConfig)",
                false
            )
            return
        }

        log("onIncomingCall callback from PJSIP: callId=$callId", false)
        try {
            val call = SipCallDelegate(
                acct = this,
                callId = callId,
                accountId = accountId,
                callMap = callMap,
                _callSession = _callSession,
                audioManager = SipEngine.audioManager,
                endpoint = { SipEngine.endpoint },
                log = log,
                onBalanceDetected = onBalanceDetected
            )
            callMap[callId] = call

            // PJSIP 2.5 asserts inv->last_answer in pjsip_inv_answer, and the
            // initial 100 answer is only created after this callback returns on
            // the PJSIP thread. Run the answer + info + session creation on the
            // single PJSIP thread (serialized with the worker via pjsipLock) so
            // native operations never race the worker's transaction processing.
            SipEngine.runOnPjsipThread {
                try {
                    SipEngine.registerCurrentThreadEx()
                    if (isDisposed || SipEngine.endpoint == null || !SipEngine.isAccountLive(accountId)) {
                        log("Dropping incoming call #$callId — account $accountId disposed/reconnecting or endpoint destroyed", false)
                        removeCallMappingIfOwned(callId, call)
                        if (SipEngine.endpoint != null) {
                            call.deleteNowIfNotScheduled(callId, "onIncomingCall:account_disposed")
                        }
                        return@runOnPjsipThread
                    }
                    if (callMap[callId] !== call || call.hasScheduledNativeDelete()) {
                        log("Skipping incoming call #$callId — call already ended or superseded before processing", false)
                        cleanupIncomingCallOnThread(callId, call, "onIncomingCall:already_ended")
                        return@runOnPjsipThread
                    }

                    if (!accountConfigs.containsKey(accountId)) {
                        log("Rejecting incoming call #$callId for disabled account $accountId", true)
                        val busyPrm = CallOpParam().apply { statusCode = pjsip_status_code.PJSIP_SC_DECLINE }
                        try {
                            synchronized(SipEngine.pjsipLock) {
                                if (!isDisposed && SipEngine.endpoint != null && !call.hasScheduledNativeDelete()) {
                                    call.answer(busyPrm)
                                }
                            }
                        } catch (_: Throwable) {}
                        cleanupIncomingCallOnThread(callId, call, "onIncomingCall:disabled")
                        return@runOnPjsipThread
                    }

                    if (com.ipdial.service.sim.SimCallManager.hasActiveCall() ||
                        callMap.size > CallConferencePolicy.MAX_SIP_CALLS
                    ) {
                        log("Rejecting incoming call #$callId with 486 Busy Here — active SIM or max SIP calls (${callMap.keys})", false)
                        val busyPrm = CallOpParam().apply { statusCode = pjsip_status_code.PJSIP_SC_BUSY_HERE }
                        try {
                            synchronized(SipEngine.pjsipLock) {
                                if (!isDisposed && SipEngine.endpoint != null && !call.hasScheduledNativeDelete()) {
                                    call.answer(busyPrm)
                                }
                            }
                        } catch (_: Throwable) {}
                        cleanupIncomingCallOnThread(callId, call, "onIncomingCall:busy")
                        return@runOnPjsipThread
                    }

                    val isCallWaiting = callMap.keys.any { it != callId }

                    val opPrm = CallOpParam().apply { statusCode = pjsip_status_code.PJSIP_SC_RINGING }
                    try {
                        log("Answering incoming call #$callId with RINGING (callWaiting=$isCallWaiting)", false)
                        synchronized(SipEngine.pjsipLock) {
                            if (isDisposed || SipEngine.endpoint == null || call.hasScheduledNativeDelete() || callMap[callId] !== call) {
                                throw IllegalStateException("Call $callId no longer valid before RINGING")
                            }
                            call.answer(opPrm)
                        }
                    } catch (e: Throwable) {
                        log("Failed to answer incoming call #$callId with RINGING: ${e.message}", true)
                        cleanupIncomingCallOnThread(callId, call, "onIncomingCall:ringing_failed")
                        return@runOnPjsipThread
                    }

                    val session: CallSession
                    try {
                        val ci = synchronized(SipEngine.pjsipLock) {
                            if (isDisposed || SipEngine.endpoint == null || call.hasScheduledNativeDelete() || callMap[callId] !== call) {
                                null
                            } else {
                                call.info
                            }
                        } ?: run {
                            log("Call info unavailable for incoming call #$callId", true)
                            cleanupIncomingCallOnThread(callId, call, "onIncomingCall:null_info")
                            return@runOnPjsipThread
                        }

                        log("Incoming call from ${ci.remoteUri}, state=${ci.stateText}, callWaiting=$isCallWaiting", false)
                        if (ci.state == pjsip_inv_state.PJSIP_INV_STATE_DISCONNECTED ||
                            ci.state == pjsip_inv_state.PJSIP_INV_STATE_NULL
                        ) {
                            log("Dropping incoming call #$callId — already disconnected before session creation", false)
                            cleanupIncomingCallOnThread(callId, call, "onIncomingCall:already_disconnected")
                            return@runOnPjsipThread
                        }

                        val initialState = when (ci.state) {
                            pjsip_inv_state.PJSIP_INV_STATE_EARLY -> CallState.EARLY
                            pjsip_inv_state.PJSIP_INV_STATE_CONNECTING -> CallState.CONNECTING
                            pjsip_inv_state.PJSIP_INV_STATE_CONFIRMED -> CallState.CONFIRMED
                            else -> CallState.INCOMING
                        }

                        // Clear any stale disconnect info from a previous call so this
                        // call's log entry doesn't inherit the old reason.
                        SipEngine.pendingDisconnectInfo = null

                        val accountLabel = accountConfigs[accountId]?.displayName.orEmpty()
                        session = CallSession(
                            callId = callId,
                            accountId = accountId,
                            remoteUri = ci.remoteUri ?: "",
                            remoteDisplayName = ci.remoteContact ?: ci.remoteUri ?: "",
                            direction = CallDirection.INCOMING,
                            state = initialState,
                            lineLabel = accountLabel
                        )
                        if (callMap[callId] !== call || call.hasScheduledNativeDelete()) {
                            log("Skipping incoming call #$callId — call lost ownership before registering leg", false)
                            cleanupIncomingCallOnThread(callId, call, "onIncomingCall:lost_ownership")
                            return@runOnPjsipThread
                        }
                        if (!SipEngine.registerIncomingLeg(session)) {
                            log("Skipping incoming call #$callId — leg rejected or already deleted", false)
                            cleanupIncomingCallOnThread(callId, call, "onIncomingCall:register_rejected")
                            return@runOnPjsipThread
                        }
                    } catch (e: Throwable) {
                        log("Failed to process incoming call info: ${e.message}", true)
                        cleanupIncomingCallOnThread(callId, call, "onIncomingCall:info_failed")
                        SipEngine.handleLegDisconnected(callId, 0, null, shouldRecordSessionNullGrace = false)
                        return@runOnPjsipThread
                    }

                    if (callMap[callId] !== call || call.hasScheduledNativeDelete()) {
                        log("Skipping incoming callback for #$callId — ended before UI notification", false)
                        return@runOnPjsipThread
                    }

                    try {
                        if (isCallWaiting) {
                            val cwHandler = SipEngine.onCallWaitingReceived
                            if (cwHandler == null) {
                                log("WARNING: onCallWaitingReceived lambda is NULL in SipEngine", true)
                            }
                            cwHandler?.invoke(session)
                        } else {
                            val handler = SipEngine.onIncomingCall
                            if (handler == null) {
                                log("WARNING: onIncomingCall lambda is NULL in SipEngine", true)
                            }
                            handler?.invoke(session)
                        }
                    } catch (e: Throwable) {
                        log("Incoming call callback dispatch failed for #$callId: ${e.message}", true)
                    }
                } catch (e: Throwable) {
                    log("onIncomingCall failed: ${e.message}", true)
                }
            }
        } catch (e: Throwable) {
            log("onIncomingCall failed: ${e.message}", true)
        }
    }
}
