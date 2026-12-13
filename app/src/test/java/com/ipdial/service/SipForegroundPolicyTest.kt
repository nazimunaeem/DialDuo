package com.ipdial.service

import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState
import com.ipdial.data.model.CallTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SipForegroundPolicyTest {

    @Test
    fun resolveForegroundMode_distinguishesIdleRingingAndActiveCalls() {
        assertEquals(SipForegroundPolicy.ForegroundMode.IDLE, SipForegroundPolicy.resolveForegroundMode(null))
        assertEquals(
            SipForegroundPolicy.ForegroundMode.IDLE,
            SipForegroundPolicy.resolveForegroundMode(CallSession(callId = 1, state = CallState.DISCONNECTED))
        )
        assertEquals(
            SipForegroundPolicy.ForegroundMode.INCOMING_RINGING,
            SipForegroundPolicy.resolveForegroundMode(
                CallSession(callId = 2, direction = CallDirection.INCOMING, state = CallState.INCOMING)
            )
        )
        assertEquals(
            SipForegroundPolicy.ForegroundMode.INCOMING_RINGING,
            SipForegroundPolicy.resolveForegroundMode(
                CallSession(callId = 3, direction = CallDirection.INCOMING, state = CallState.EARLY)
            )
        )
        assertEquals(
            SipForegroundPolicy.ForegroundMode.ACTIVE_CALL,
            SipForegroundPolicy.resolveForegroundMode(
                CallSession(callId = 4, direction = CallDirection.OUTGOING, state = CallState.EARLY)
            )
        )
        assertEquals(
            SipForegroundPolicy.ForegroundMode.ACTIVE_CALL,
            SipForegroundPolicy.resolveForegroundMode(
                CallSession(callId = 5, direction = CallDirection.OUTGOING, state = CallState.CALLING)
            )
        )
        assertEquals(
            SipForegroundPolicy.ForegroundMode.IDLE,
            SipForegroundPolicy.resolveForegroundMode(CallSession(callId = 7, state = CallState.IDLE))
        )
        assertEquals(
            SipForegroundPolicy.ForegroundMode.ACTIVE_CALL,
            SipForegroundPolicy.resolveForegroundMode(
                CallSession(callId = 6, direction = CallDirection.INCOMING, state = CallState.CONFIRMED)
            )
        )
    }

    @Test
    fun resolveForegroundNotificationId_usesDedicatedIdForActiveCallsAndServiceIdOtherwise() {
        assertEquals(
            NOTIF_ID_ONGOING_CALL,
            SipForegroundPolicy.resolveForegroundNotificationId(SipForegroundPolicy.ForegroundMode.ACTIVE_CALL)
        )
        assertEquals(
            NOTIF_ID_SERVICE,
            SipForegroundPolicy.resolveForegroundNotificationId(SipForegroundPolicy.ForegroundMode.IDLE)
        )
        assertEquals(
            NOTIF_ID_SERVICE,
            SipForegroundPolicy.resolveForegroundNotificationId(SipForegroundPolicy.ForegroundMode.INCOMING_RINGING)
        )
    }

    @Test
    fun resolveForegroundServiceType_grantsMicrophoneTypeForActiveCallsOnAndroid11Plus() {
        val activeR = SipForegroundPolicy.resolveForegroundServiceType(
            SipForegroundPolicy.ForegroundMode.ACTIVE_CALL,
            sdkInt = 30
        )
        val activeUpsideDown = SipForegroundPolicy.resolveForegroundServiceType(
            SipForegroundPolicy.ForegroundMode.ACTIVE_CALL,
            sdkInt = 35
        )
        val expectedActive = SipForegroundPolicy.FGS_TYPE_PHONE_CALL or SipForegroundPolicy.FGS_TYPE_MICROPHONE
        assertEquals(expectedActive, activeR)
        assertEquals(expectedActive, activeUpsideDown)

        // Incoming ringing remains PHONE_CALL only until answered
        assertEquals(
            SipForegroundPolicy.FGS_TYPE_PHONE_CALL,
            SipForegroundPolicy.resolveForegroundServiceType(
                SipForegroundPolicy.ForegroundMode.INCOMING_RINGING,
                sdkInt = 35
            )
        )

        // API 29 lacks FOREGROUND_SERVICE_TYPE_MICROPHONE
        assertEquals(
            SipForegroundPolicy.FGS_TYPE_PHONE_CALL,
            SipForegroundPolicy.resolveForegroundServiceType(
                SipForegroundPolicy.ForegroundMode.ACTIVE_CALL,
                sdkInt = 29
            )
        )

        // Idle falls back to SPECIAL_USE (API 34+) or DATA_SYNC (API 29..33)
        assertEquals(
            SipForegroundPolicy.FGS_TYPE_SPECIAL_USE,
            SipForegroundPolicy.resolveForegroundServiceType(SipForegroundPolicy.ForegroundMode.IDLE, sdkInt = 34)
        )
        assertEquals(
            SipForegroundPolicy.FGS_TYPE_DATA_SYNC,
            SipForegroundPolicy.resolveForegroundServiceType(SipForegroundPolicy.ForegroundMode.IDLE, sdkInt = 33)
        )
        assertEquals(
            SipForegroundPolicy.FGS_TYPE_NONE,
            SipForegroundPolicy.resolveForegroundServiceType(SipForegroundPolicy.ForegroundMode.ACTIVE_CALL, sdkInt = 28)
        )
    }

    @Test
    fun resolveFallbackForegroundServiceType_returnsExpectedFallbacksForActiveAndIdleApi34Plus() {
        assertEquals(
            SipForegroundPolicy.FGS_TYPE_PHONE_CALL,
            SipForegroundPolicy.resolveFallbackForegroundServiceType(SipForegroundPolicy.ForegroundMode.ACTIVE_CALL, 34)
        )
        assertEquals(
            SipForegroundPolicy.FGS_TYPE_DATA_SYNC,
            SipForegroundPolicy.resolveFallbackForegroundServiceType(SipForegroundPolicy.ForegroundMode.IDLE, 34)
        )
        assertNull(
            SipForegroundPolicy.resolveFallbackForegroundServiceType(SipForegroundPolicy.ForegroundMode.IDLE, 33)
        )
        assertNull(
            SipForegroundPolicy.resolveFallbackForegroundServiceType(SipForegroundPolicy.ForegroundMode.ACTIVE_CALL, 29)
        )
        assertNull(
            SipForegroundPolicy.resolveFallbackForegroundServiceType(SipForegroundPolicy.ForegroundMode.INCOMING_RINGING, 34)
        )
    }

    @Test
    fun resolveFallbackForegroundServiceTypes_providesOrderedResilienceForIncomingAndActiveCalls() {
        assertEquals(
            listOf(
                SipForegroundPolicy.FGS_TYPE_SPECIAL_USE,
                SipForegroundPolicy.FGS_TYPE_DATA_SYNC
            ),
            SipForegroundPolicy.resolveFallbackForegroundServiceTypes(
                SipForegroundPolicy.ForegroundMode.INCOMING_RINGING,
                sdkInt = 35
            )
        )
        assertEquals(
            listOf(
                SipForegroundPolicy.FGS_TYPE_PHONE_CALL,
                SipForegroundPolicy.FGS_TYPE_MICROPHONE,
                SipForegroundPolicy.FGS_TYPE_SPECIAL_USE,
                SipForegroundPolicy.FGS_TYPE_DATA_SYNC
            ),
            SipForegroundPolicy.resolveFallbackForegroundServiceTypes(
                SipForegroundPolicy.ForegroundMode.ACTIVE_CALL,
                sdkInt = 35
            )
        )
        assertEquals(
            listOf(
                SipForegroundPolicy.FGS_TYPE_PHONE_CALL,
                SipForegroundPolicy.FGS_TYPE_MICROPHONE,
                SipForegroundPolicy.FGS_TYPE_DATA_SYNC
            ),
            SipForegroundPolicy.resolveFallbackForegroundServiceTypes(
                SipForegroundPolicy.ForegroundMode.ACTIVE_CALL,
                sdkInt = 30
            )
        )
        assertEquals(
            listOf(SipForegroundPolicy.FGS_TYPE_DATA_SYNC),
            SipForegroundPolicy.resolveFallbackForegroundServiceTypes(
                SipForegroundPolicy.ForegroundMode.IDLE,
                sdkInt = 34
            )
        )
        assertTrue(
            SipForegroundPolicy.resolveFallbackForegroundServiceTypes(
                SipForegroundPolicy.ForegroundMode.ACTIVE_CALL,
                sdkInt = 28
            ).isEmpty()
        )
    }

    @Test
    fun inCallStyleEnum_exposesClassicAndRedPillEightOptions() {
        assertEquals(
            listOf(com.ipdial.data.model.InCallStyle.Classic, com.ipdial.data.model.InCallStyle.RedPillEight),
            com.ipdial.data.model.InCallStyle.entries
        )
    }

    @Test
    fun shouldAcquireCallWifiLock_onlyForActiveSipCalls() {
        assertTrue(
            SipForegroundPolicy.shouldAcquireCallWifiLock(
                CallSession(callId = 1, state = CallState.CONFIRMED, transport = CallTransport.SIP)
            )
        )
        assertFalse(
            SipForegroundPolicy.shouldAcquireCallWifiLock(
                CallSession(callId = 2, state = CallState.CONFIRMED, transport = CallTransport.SIM)
            )
        )
        assertFalse(
            SipForegroundPolicy.shouldAcquireCallWifiLock(
                CallSession(callId = 3, state = CallState.DISCONNECTED, transport = CallTransport.SIP)
            )
        )
        assertFalse(SipForegroundPolicy.shouldAcquireCallWifiLock(null))
    }

    @Test
    fun shouldAcquireSipProximityWakeLock_respectsSpeakerBluetoothHoldAndSetting() {
        val activeEarpiece = CallSession(callId = 1, state = CallState.CONFIRMED)
        assertTrue(
            SipForegroundPolicy.shouldAcquireSipProximityWakeLock(
                session = activeEarpiece,
                disableProximitySensor = false,
                isBluetoothRouteActive = false
            )
        )
        assertFalse(
            SipForegroundPolicy.shouldAcquireSipProximityWakeLock(
                session = activeEarpiece.copy(isSpeaker = true),
                disableProximitySensor = false,
                isBluetoothRouteActive = false
            )
        )
        assertFalse(
            SipForegroundPolicy.shouldAcquireSipProximityWakeLock(
                session = activeEarpiece.copy(isOnHold = true),
                disableProximitySensor = false,
                isBluetoothRouteActive = false
            )
        )
        assertFalse(
            SipForegroundPolicy.shouldAcquireSipProximityWakeLock(
                session = activeEarpiece,
                disableProximitySensor = true,
                isBluetoothRouteActive = false
            )
        )
        assertFalse(
            SipForegroundPolicy.shouldAcquireSipProximityWakeLock(
                session = activeEarpiece,
                disableProximitySensor = false,
                isBluetoothRouteActive = true
            )
        )
    }

    @Test
    fun shouldShowExternalOngoingNotification_skipsConfirmedSipOwnedByForegroundService() {
        assertFalse(
            SipForegroundPolicy.shouldShowExternalOngoingNotification(
                CallSession(callId = 1, direction = CallDirection.OUTGOING, state = CallState.CONFIRMED, transport = CallTransport.SIP)
            )
        )
        assertTrue(
            SipForegroundPolicy.shouldShowExternalOngoingNotification(
                CallSession(callId = 2, direction = CallDirection.INCOMING, state = CallState.INCOMING, transport = CallTransport.SIP)
            )
        )
        assertTrue(
            SipForegroundPolicy.shouldShowExternalOngoingNotification(
                CallSession(callId = 3, direction = CallDirection.OUTGOING, state = CallState.CONFIRMED, transport = CallTransport.SIM)
            )
        )
        assertFalse(SipForegroundPolicy.shouldShowExternalOngoingNotification(null))
    }

    @Test
    fun shouldHandleNetworkChangeDuringActiveCall_ignoresNonTransportRebuildFlips() {
        assertFalse(SipForegroundPolicy.shouldHandleNetworkChangeDuringActiveCall(shouldRebuildTransports = false))
        assertTrue(SipForegroundPolicy.shouldHandleNetworkChangeDuringActiveCall(shouldRebuildTransports = true))
    }

    @Test
    fun resolveSimInCallForegroundServiceType_returnsPhoneCallOnApi29Plus() {
        assertEquals(SipForegroundPolicy.FGS_TYPE_NONE, SipForegroundPolicy.resolveSimInCallForegroundServiceType(28))
        assertEquals(SipForegroundPolicy.FGS_TYPE_PHONE_CALL, SipForegroundPolicy.resolveSimInCallForegroundServiceType(29))
        assertEquals(SipForegroundPolicy.FGS_TYPE_PHONE_CALL, SipForegroundPolicy.resolveSimInCallForegroundServiceType(35))
    }

    @Test
    fun shouldPresentOngoingCallBanner_coversBothSipAndSimActiveOrDialingCalls() {
        assertFalse(SipForegroundPolicy.shouldPresentOngoingCallBanner(null))
        assertFalse(
            SipForegroundPolicy.shouldPresentOngoingCallBanner(
                CallSession(callId = 1, state = CallState.DISCONNECTED, transport = CallTransport.SIM)
            )
        )
        assertFalse(
            SipForegroundPolicy.shouldPresentOngoingCallBanner(
                CallSession(callId = 2, direction = CallDirection.INCOMING, state = CallState.INCOMING, transport = CallTransport.SIM)
            )
        )
        assertFalse(
            SipForegroundPolicy.shouldPresentOngoingCallBanner(
                CallSession(callId = 3, direction = CallDirection.INCOMING, state = CallState.EARLY, transport = CallTransport.SIP)
            )
        )
        assertTrue(
            SipForegroundPolicy.shouldPresentOngoingCallBanner(
                CallSession(callId = 4, direction = CallDirection.OUTGOING, state = CallState.CALLING, transport = CallTransport.SIM)
            )
        )
        assertTrue(
            SipForegroundPolicy.shouldPresentOngoingCallBanner(
                CallSession(callId = 5, direction = CallDirection.INCOMING, state = CallState.CONFIRMED, transport = CallTransport.SIM)
            )
        )
        assertTrue(
            SipForegroundPolicy.shouldPresentOngoingCallBanner(
                CallSession(callId = 6, direction = CallDirection.INCOMING, state = CallState.CONFIRMED, transport = CallTransport.SIP)
            )
        )
    }

    @Test
    fun shouldLaunchUiOnOutgoingSimCall_launchesOnlyOnceWhenBackgroundedAndDialing() {
        assertTrue(
            SipForegroundPolicy.shouldLaunchUiOnOutgoingSimCall(
                direction = CallDirection.OUTGOING,
                state = CallState.CALLING,
                isAppForeground = false,
                alreadyLaunchedForCall = false
            )
        )
        assertTrue(
            SipForegroundPolicy.shouldLaunchUiOnOutgoingSimCall(
                direction = CallDirection.OUTGOING,
                state = CallState.CONNECTING,
                isAppForeground = false,
                alreadyLaunchedForCall = false
            )
        )
        assertFalse(
            SipForegroundPolicy.shouldLaunchUiOnOutgoingSimCall(
                direction = CallDirection.OUTGOING,
                state = CallState.CALLING,
                isAppForeground = true,
                alreadyLaunchedForCall = false
            )
        )
        assertFalse(
            SipForegroundPolicy.shouldLaunchUiOnOutgoingSimCall(
                direction = CallDirection.OUTGOING,
                state = CallState.CALLING,
                isAppForeground = false,
                alreadyLaunchedForCall = true
            )
        )
        assertFalse(
            SipForegroundPolicy.shouldLaunchUiOnOutgoingSimCall(
                direction = CallDirection.INCOMING,
                state = CallState.INCOMING,
                isAppForeground = false,
                alreadyLaunchedForCall = false
            )
        )
        assertFalse(
            SipForegroundPolicy.shouldLaunchUiOnOutgoingSimCall(
                direction = CallDirection.OUTGOING,
                state = CallState.CONFIRMED,
                isAppForeground = false,
                alreadyLaunchedForCall = false
            )
        )
    }

    @Test
    fun shouldHostCallInMainActivity_neverHostsLockedOrPausedIncomingCalls() {
        // Incoming when MainActivity is resumed and unlocked -> can host in MainActivity
        assertTrue(
            SipForegroundPolicy.shouldHostCallInMainActivity(
                direction = CallDirection.INCOMING,
                isMainActivityForeground = true,
                isMainActivityActive = true,
                isDeviceLockedOrScreenOff = false
            )
        )
        // Incoming when MainActivity is only started/paused (e.g., Recents / overlay / backgrounding) -> must use CallActivity/Heads-up
        assertFalse(
            SipForegroundPolicy.shouldHostCallInMainActivity(
                direction = CallDirection.INCOMING,
                isMainActivityForeground = false,
                isMainActivityActive = true,
                isDeviceLockedOrScreenOff = false
            )
        )
        // Incoming when screen is locked or off -> must wake and launch CallActivity
        assertFalse(
            SipForegroundPolicy.shouldHostCallInMainActivity(
                direction = CallDirection.INCOMING,
                isMainActivityForeground = true,
                isMainActivityActive = true,
                isDeviceLockedOrScreenOff = true
            )
        )
        // Outgoing started while MainActivity active & unlocked -> allowed
        assertTrue(
            SipForegroundPolicy.shouldHostCallInMainActivity(
                direction = CallDirection.OUTGOING,
                isMainActivityForeground = false,
                isMainActivityActive = true,
                isDeviceLockedOrScreenOff = false
            )
        )
        // Outgoing on locked/screen-off device -> use CallActivity
        assertFalse(
            SipForegroundPolicy.shouldHostCallInMainActivity(
                direction = CallDirection.OUTGOING,
                isMainActivityForeground = true,
                isMainActivityActive = true,
                isDeviceLockedOrScreenOff = true
            )
        )
    }
}
