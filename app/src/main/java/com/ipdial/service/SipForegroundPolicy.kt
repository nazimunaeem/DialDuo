package com.ipdial.service

import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState
import com.ipdial.data.model.CallTransport

/**
 * Pure, JVM-testable policy governing Foreground Service types, WakeLock/WifiLock
 * eligibility, notification ownership, and active-call network handling.
 */
object SipForegroundPolicy {

    // Mirror android.content.pm.ServiceInfo constants for JVM unit testing.
    const val FGS_TYPE_NONE = 0
    const val FGS_TYPE_DATA_SYNC = 1
    const val FGS_TYPE_PHONE_CALL = 4
    const val FGS_TYPE_MICROPHONE = 128
    const val FGS_TYPE_SPECIAL_USE = 1073741824

    enum class ForegroundMode {
        IDLE,
        INCOMING_RINGING,
        ACTIVE_CALL
    }

    fun resolveForegroundMode(session: CallSession?): ForegroundMode {
        if (session == null ||
            session.state == CallState.DISCONNECTED ||
            session.state == CallState.IDLE
        ) {
            return ForegroundMode.IDLE
        }
        val isIncomingRinging = session.direction == CallDirection.INCOMING &&
            (session.state == CallState.INCOMING || session.state == CallState.EARLY)
        return if (isIncomingRinging) {
            ForegroundMode.INCOMING_RINGING
        } else {
            ForegroundMode.ACTIVE_CALL
        }
    }

    /**
     * Resolves the Foreground Service type bitmask required to keep SIP signaling
     * and live microphone capture alive when the user switches apps or locks the screen.
     */
    fun resolveForegroundServiceType(mode: ForegroundMode, sdkInt: Int): Int {
        if (sdkInt < 29) return FGS_TYPE_NONE
        return when (mode) {
            ForegroundMode.IDLE -> if (sdkInt >= 34) FGS_TYPE_SPECIAL_USE else FGS_TYPE_DATA_SYNC
            ForegroundMode.INCOMING_RINGING -> FGS_TYPE_PHONE_CALL
            ForegroundMode.ACTIVE_CALL -> if (sdkInt >= 30) {
                FGS_TYPE_PHONE_CALL or FGS_TYPE_MICROPHONE
            } else {
                FGS_TYPE_PHONE_CALL
            }
        }
    }

    /**
     * Fallback type if upgrading to MICROPHONE is blocked when an incoming call is
     * answered without direct foreground/UI eligibility on Android 14+.
     */
    fun resolveFallbackForegroundServiceType(mode: ForegroundMode, sdkInt: Int): Int? {
        if (mode == ForegroundMode.ACTIVE_CALL && sdkInt >= 30) {
            return FGS_TYPE_PHONE_CALL
        }
        return null
    }

    fun shouldAcquireCallWifiLock(session: CallSession?): Boolean {
        if (session == null || session.transport == CallTransport.SIM) return false
        return session.state != CallState.DISCONNECTED && session.state != CallState.IDLE
    }

    fun shouldAcquireSipProximityWakeLock(
        session: CallSession?,
        disableProximitySensor: Boolean,
        isBluetoothRouteActive: Boolean
    ): Boolean {
        if (session == null || disableProximitySensor || session.isOnHold || session.isSpeaker || isBluetoothRouteActive) {
            return false
        }
        return session.state == CallState.CALLING ||
            session.state == CallState.CONNECTING ||
            session.state == CallState.CONFIRMED ||
            (session.direction == CallDirection.OUTGOING && session.state == CallState.EARLY)
    }

    /**
     * During an active SIP call, only run IP-change registration/media recovery when the
     * actual network interface or IP/route signature changed — never on noisy signal/validation
     * flips or unrelated secondary-account status updates.
     */
    fun shouldHandleNetworkChangeDuringActiveCall(shouldRebuildTransports: Boolean): Boolean =
        shouldRebuildTransports

    /**
     * Ongoing SIP calls display a persistent CallStyle notification directly on
     * SipService's foreground notification (NOTIF_ID_SERVICE). Only SIM calls and
     * incoming ringing alerts need separate NOTIF_ID_INCOMING management.
     */
    fun shouldShowExternalOngoingNotification(session: CallSession?): Boolean {
        if (session == null ||
            session.state == CallState.DISCONNECTED ||
            session.state == CallState.IDLE
        ) {
            return false
        }
        if (session.transport == CallTransport.SIM) return true
        return session.direction == CallDirection.INCOMING &&
            (session.state == CallState.INCOMING || session.state == CallState.EARLY)
    }
}
