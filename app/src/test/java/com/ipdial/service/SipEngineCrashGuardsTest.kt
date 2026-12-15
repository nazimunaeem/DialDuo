package com.ipdial.service

import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SipEngineCrashGuardsTest {

    @Test
    fun runOnPjsipThread_swallowsExceptionsWhenEndpointUnavailable() {
        var invoked = false
        SipEngine.runOnPjsipThread {
            invoked = true
            throw IllegalStateException("Simulated native PJSIP error")
        }
        assertTrue(invoked)
    }

    @Test
    fun safeAudioDeviceMediaHelpers_returnNullWhenAdmIsNull() {
        assertNull(SipEngine.safeCaptureDevMedia(null))
        assertNull(SipEngine.safePlaybackDevMedia(null))
    }

    @Test
    fun hasActiveCall_returnsFalseForInvalidOrUnknownCallIds() {
        assertFalse(SipEngine.hasActiveCall(-1))
        assertFalse(SipEngine.hasActiveCall(99999))
    }

    @Test
    fun sipConnectionService_ignoresMissingOrNegativeConnectionsSafely() {
        SipConnectionService.updateCallState(-1, CallState.CONFIRMED, CallDirection.OUTGOING)
        SipConnectionService.updateCallState(99999, CallState.EARLY, CallDirection.INCOMING)
        @Suppress("DEPRECATION")
        SipConnectionService.setAudioRoute(-1, android.telecom.CallAudioState.ROUTE_SPEAKER)
        @Suppress("DEPRECATION")
        SipConnectionService.setAudioRoute(99999, android.telecom.CallAudioState.ROUTE_BLUETOOTH)
        SipConnectionService.disconnectCall(-1)
        SipConnectionService.disconnectCall(99999)
    }

    @Test
    fun shouldAttachOutgoingSession_requiresLiveActiveSipCall() {
        val activeSession = CallSession(
            callId = 3,
            accountId = "acc1",
            remoteUri = "sip:100@example.com",
            remoteDisplayName = "100",
            direction = CallDirection.OUTGOING,
            state = CallState.CALLING
        )
        assertTrue(SipConnectionService.shouldAttachOutgoingSession(activeSession, hasActiveCall = true))
        assertFalse(SipConnectionService.shouldAttachOutgoingSession(activeSession, hasActiveCall = false))
        assertFalse(
            SipConnectionService.shouldAttachOutgoingSession(
                activeSession.copy(callId = -1),
                hasActiveCall = true
            )
        )
        assertFalse(
            SipConnectionService.shouldAttachOutgoingSession(
                activeSession.copy(state = CallState.DISCONNECTED),
                hasActiveCall = true
            )
        )
        assertFalse(SipConnectionService.shouldAttachOutgoingSession(null, hasActiveCall = true))
    }

    @Test
    fun evaluateIncomingConnectionRequest_cancelsDuplicatesAndInactiveGhostCalls() {
        assertEquals(
            SipConnectionService.IncomingConnectionDecision.ATTACH_NEW,
            SipConnectionService.evaluateIncomingConnectionRequest(
                callId = 7,
                hasActiveCall = true,
                hasExistingConnection = false
            )
        )
        assertEquals(
            SipConnectionService.IncomingConnectionDecision.CANCEL_DUPLICATE,
            SipConnectionService.evaluateIncomingConnectionRequest(
                callId = 7,
                hasActiveCall = true,
                hasExistingConnection = true
            )
        )
        assertEquals(
            SipConnectionService.IncomingConnectionDecision.CANCEL_INACTIVE,
            SipConnectionService.evaluateIncomingConnectionRequest(
                callId = 7,
                hasActiveCall = false,
                hasExistingConnection = false
            )
        )
        assertEquals(
            SipConnectionService.IncomingConnectionDecision.CANCEL_INACTIVE,
            SipConnectionService.evaluateIncomingConnectionRequest(
                callId = -1,
                hasActiveCall = true,
                hasExistingConnection = false
            )
        )
    }

    @Test
    fun angledLinearGradientOffsets_neverProducesDegenerateEqualOffsets() {
        val pairs = listOf(
            com.ipdial.ui.theme.angledLinearGradientOffsets(0f, 0f, com.ipdial.ui.theme.LIQUID_GLASS_ANGLE_1_DEG),
            com.ipdial.ui.theme.angledLinearGradientOffsets(0f, 120f, com.ipdial.ui.theme.LIQUID_GLASS_ANGLE_2_DEG),
            com.ipdial.ui.theme.angledLinearGradientOffsets(120f, 0f, com.ipdial.ui.theme.LIQUID_GLASS_ANGLE_1_DEG),
            com.ipdial.ui.theme.angledLinearGradientOffsets(-10f, 50f, com.ipdial.ui.theme.LIQUID_GLASS_ANGLE_1_DEG),
            com.ipdial.ui.theme.angledLinearGradientOffsets(Float.NaN, 100f, com.ipdial.ui.theme.LIQUID_GLASS_ANGLE_2_DEG),
            com.ipdial.ui.theme.angledLinearGradientOffsets(200f, 80f, com.ipdial.ui.theme.LIQUID_GLASS_ANGLE_1_DEG)
        )
        pairs.forEach { (start, end) ->
            org.junit.Assert.assertNotEquals(start, end)
            assertTrue(start.x.isFinite() && start.y.isFinite())
            assertTrue(end.x.isFinite() && end.y.isFinite())
        }
    }

    @Test
    fun buildConfigTruecallerClientSecret_isAccessibleWithoutCompileError() {
        val secret = com.ipdial.BuildConfig.TRUECALLER_CLIENT_SECRET
        assertTrue(secret.isNotBlank())
    }

    @Test
    fun sipAccountDelegate_shouldAcceptIncomingCallback_rejectsDisposedOrMissingState() {
        assertFalse(
            SipAccountDelegate.shouldAcceptIncomingCallback(
                isDisposed = true,
                endpointReady = true,
                audioReady = true,
                callId = 1,
                hasAccountConfig = true
            )
        )
        assertFalse(
            SipAccountDelegate.shouldAcceptIncomingCallback(
                isDisposed = false,
                endpointReady = false,
                audioReady = true,
                callId = 1,
                hasAccountConfig = true
            )
        )
        assertFalse(
            SipAccountDelegate.shouldAcceptIncomingCallback(
                isDisposed = false,
                endpointReady = true,
                audioReady = false,
                callId = 1,
                hasAccountConfig = true
            )
        )
        assertFalse(
            SipAccountDelegate.shouldAcceptIncomingCallback(
                isDisposed = false,
                endpointReady = true,
                audioReady = true,
                callId = -1,
                hasAccountConfig = true
            )
        )
        assertTrue(
            SipAccountDelegate.shouldAcceptIncomingCallback(
                isDisposed = false,
                endpointReady = true,
                audioReady = true,
                callId = 0,
                hasAccountConfig = true
            )
        )
    }
}
