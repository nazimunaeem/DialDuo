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

    fun resolveForegroundNotificationId(mode: ForegroundMode): Int = when (mode) {
        ForegroundMode.ACTIVE_CALL -> NOTIF_ID_ONGOING_CALL
        ForegroundMode.IDLE,
        ForegroundMode.INCOMING_RINGING -> NOTIF_ID_SERVICE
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
        if (mode == ForegroundMode.IDLE && sdkInt >= 34) {
            return FGS_TYPE_DATA_SYNC
        }
        if (mode == ForegroundMode.ACTIVE_CALL && sdkInt >= 30) {
            return FGS_TYPE_PHONE_CALL
        }
        return null
    }

    /**
     * Ordered list of fallback FGS types if the primary bitmask is blocked by
     * Android 14+ background, permission, or default-dialer eligibility constraints.
     */
    fun resolveFallbackForegroundServiceTypes(mode: ForegroundMode, sdkInt: Int): List<Int> {
        if (sdkInt < 29) return emptyList()
        val primary = resolveForegroundServiceType(mode, sdkInt)
        val candidates = when (mode) {
            ForegroundMode.IDLE -> if (sdkInt >= 34) listOf(FGS_TYPE_DATA_SYNC) else emptyList()
            ForegroundMode.INCOMING_RINGING -> if (sdkInt >= 34) {
                listOf(FGS_TYPE_SPECIAL_USE, FGS_TYPE_DATA_SYNC)
            } else {
                listOf(FGS_TYPE_DATA_SYNC)
            }
            ForegroundMode.ACTIVE_CALL -> when {
                sdkInt >= 34 -> listOf(
                    FGS_TYPE_PHONE_CALL,
                    FGS_TYPE_MICROPHONE,
                    FGS_TYPE_SPECIAL_USE,
                    FGS_TYPE_DATA_SYNC
                )
                sdkInt >= 30 -> listOf(
                    FGS_TYPE_PHONE_CALL,
                    FGS_TYPE_MICROPHONE,
                    FGS_TYPE_DATA_SYNC
                )
                else -> listOf(FGS_TYPE_DATA_SYNC)
            }
        }
        return candidates.filter { it != primary }.distinct()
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
     * Foreground service type for [com.ipdial.service.sim.SimInCallService] while
     * handling cellular SIM calls as the Default Phone App.
     */
    fun resolveSimInCallForegroundServiceType(sdkInt: Int): Int =
        if (sdkInt >= 29) FGS_TYPE_PHONE_CALL else FGS_TYPE_NONE

    /**
     * True whenever a persistent CallStyle.forOngoingCall banner notification should be
     * kept live in the status bar, notification shade, and lock screen (both SIP and SIM).
     */
    fun shouldPresentOngoingCallBanner(session: CallSession?): Boolean {
        if (session == null ||
            session.state == CallState.DISCONNECTED ||
            session.state == CallState.IDLE
        ) {
            return false
        }
        val isIncomingRinging = session.direction == CallDirection.INCOMING &&
            (session.state == CallState.INCOMING || session.state == CallState.EARLY)
        return !isIncomingRinging
    }

    /**
     * Outgoing SIM calls (e.g. initiated via Bluetooth/headset or another app when DialDuo
     * is the Default Phone App) should surface DialDuo's in-call screen automatically.
     */
    fun shouldLaunchUiOnOutgoingSimCall(
        direction: CallDirection,
        state: CallState,
        isAppForeground: Boolean,
        alreadyLaunchedForCall: Boolean
    ): Boolean {
        if (isAppForeground || alreadyLaunchedForCall) return false
        if (direction != CallDirection.OUTGOING) return false
        return state == CallState.CALLING || state == CallState.CONNECTING
    }

    /**
     * Ongoing SIP calls display a persistent CallStyle notification directly on
     * SipService's foreground notification (NOTIF_ID_ONGOING_CALL). Only SIM calls and
     * incoming ringing alerts need external / SimInCallService notification management.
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

    /**
     * Incoming calls only host inside MainActivity when MainActivity is actively
     * resumed in the foreground and the screen is unlocked and interactive. If the
     * user is away, in another app, or the screen is locked/off, incoming calls must
     * present via CallActivity + heads-up/full-screen notification instead.
     */
    fun shouldHostCallInMainActivity(
        direction: CallDirection,
        isMainActivityForeground: Boolean,
        isMainActivityActive: Boolean,
        isDeviceLockedOrScreenOff: Boolean
    ): Boolean {
        if (isDeviceLockedOrScreenOff) return false
        return when (direction) {
            CallDirection.INCOMING -> isMainActivityForeground
            CallDirection.OUTGOING -> isMainActivityActive
        }
    }
}
