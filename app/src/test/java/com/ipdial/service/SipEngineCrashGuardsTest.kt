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
    fun sipLogger_handlesConcurrentMultiThreadLoggingWithoutThrowingAndCapsAt2000() {
        com.ipdial.util.SipLogger.clear()
        val threads = 8
        val iterationsPerThread = 300
        val latch = java.util.concurrent.CountDownLatch(threads)
        val errors = java.util.concurrent.ConcurrentLinkedQueue<Throwable>()

        repeat(threads) { threadIdx ->
            Thread {
                try {
                    repeat(iterationsPerThread) { iter ->
                        com.ipdial.util.SipLogger.log("StressTest", "t=$threadIdx i=$iter")
                    }
                } catch (t: Throwable) {
                    errors.add(t)
                } finally {
                    latch.countDown()
                }
            }.start()
        }

        assertTrue(latch.await(10, java.util.concurrent.TimeUnit.SECONDS))
        assertTrue("Expected zero logging exceptions, got: $errors", errors.isEmpty())
        val logged = com.ipdial.util.SipLogger.logs.value
        assertEquals(2000, logged.size)
        com.ipdial.util.SipLogger.clear()
    }

    @Test
    fun sipConnectionService_outgoingTelecomHandoffTracksWindowSafely() {
        SipConnectionService.clearOutgoingTelecomPending()
        assertFalse(SipConnectionService.isOutgoingTelecomInFlight(10_000L))

        SipConnectionService.markOutgoingTelecomRequested(nowMs = 10_000L)
        assertTrue(SipConnectionService.isOutgoingTelecomInFlight(nowMs = 10_500L))
        assertFalse(SipConnectionService.isOutgoingTelecomInFlight(nowMs = 20_000L))

        SipConnectionService.clearOutgoingTelecomPending()
        assertFalse(SipConnectionService.isOutgoingTelecomInFlight(nowMs = 10_500L))
    }

    @Test
    fun forceClearCallSession_andReopenAudio_noOpSafelyWhenEngineIdle() {
        SipEngine.forceClearCallSession()
        SipEngine.reopenAndBridgeCallAudio(targetCallId = -1, reason = "unitTest")
        SipEngine.forceAudioDevicesForCall()
        SipEngine.forceEcForCallAudio()
        SipEngine.swapCalls()
        SipEngine.mergeCalls()
        SipEngine.splitFromConference(targetCallId = 999)
        SipEngine.hangupCall(-1)
        SipEngine.hangupConferenceOrAll()
        SipEngine.destroy()
        SipAudioController.sendDtmf('1')
        SipAudioController.flushPendingDtmf()
        SipAudioController.clearPendingDtmf()
        assertNull(SipEngine.callSession.value)
        assertFalse(SipEngine.hasAnyLiveSipCall())
    }

    @Test
    fun shouldRestartAudioDevices_onlyTrueWhenCaptureOrPlaybackMissing() {
        assertFalse(SipEngine.shouldRestartAudioDevices(hasCaptureDev = true, hasPlaybackDev = true))
        assertTrue(SipEngine.shouldRestartAudioDevices(hasCaptureDev = false, hasPlaybackDev = true))
        assertTrue(SipEngine.shouldRestartAudioDevices(hasCaptureDev = true, hasPlaybackDev = false))
        assertTrue(SipEngine.shouldRestartAudioDevices(hasCaptureDev = false, hasPlaybackDev = false))
    }

    @Test
    fun postOnPjsipThreadDelayed_returnsFalseSafelyWhenThreadNotStarted() {
        var executed = false
        val posted = SipEngine.postOnPjsipThreadDelayed(50L) {
            executed = true
        }
        assertFalse(posted)
        assertFalse(executed)
    }
}
