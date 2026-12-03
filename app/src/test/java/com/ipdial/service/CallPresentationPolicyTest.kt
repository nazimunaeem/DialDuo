package com.ipdial.service

import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState
import com.ipdial.data.model.CallTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallPresentationPolicyTest {

    @Test
    fun shouldAutoLaunchCallActivity_incomingRingingRespectsAppAndLockState() {
        val ringing = CallSession(
            callId = 1,
            direction = CallDirection.INCOMING,
            state = CallState.INCOMING,
            transport = CallTransport.SIM
        )
        // App not open, unlocked on Launcher/another app -> rely on heads-up notification
        assertFalse(
            CallPresentationPolicy.shouldAutoLaunchCallActivity(
                session = ringing,
                alreadyLaunchedForCall = false,
                isCallActivityForeground = false,
                isMainActivityForeground = false,
                isKeyguardLocked = false,
                isScreenInteractive = true
            )
        )
        // App open in foreground -> open CallActivity directly
        assertTrue(
            CallPresentationPolicy.shouldAutoLaunchCallActivity(
                session = ringing,
                alreadyLaunchedForCall = false,
                isCallActivityForeground = false,
                isMainActivityForeground = true,
                isKeyguardLocked = false,
                isScreenInteractive = true
            )
        )
        // Device locked or screen off -> open CallActivity directly over lockscreen
        assertTrue(
            CallPresentationPolicy.shouldAutoLaunchCallActivity(
                session = ringing,
                alreadyLaunchedForCall = false,
                isCallActivityForeground = false,
                isMainActivityForeground = false,
                isKeyguardLocked = true,
                isScreenInteractive = true
            )
        )
    }

    @Test
    fun shouldAutoLaunchCallActivity_outgoingAndActiveLaunchOncePerCall() {
        val outgoingDialing = CallSession(
            callId = 2,
            direction = CallDirection.OUTGOING,
            state = CallState.CALLING,
            transport = CallTransport.SIM
        )
        assertTrue(
            CallPresentationPolicy.shouldAutoLaunchCallActivity(
                session = outgoingDialing,
                alreadyLaunchedForCall = false,
                isCallActivityForeground = false,
                isMainActivityForeground = false,
                isKeyguardLocked = false,
                isScreenInteractive = true
            )
        )
        // Never bounce back if user already saw CallActivity and minimized it
        assertFalse(
            CallPresentationPolicy.shouldAutoLaunchCallActivity(
                session = outgoingDialing,
                alreadyLaunchedForCall = true,
                isCallActivityForeground = false,
                isMainActivityForeground = true,
                isKeyguardLocked = false,
                isScreenInteractive = true
            )
        )
        // Never relaunch on Disconnected/Idle
        assertFalse(
            CallPresentationPolicy.shouldAutoLaunchCallActivity(
                session = outgoingDialing.copy(state = CallState.DISCONNECTED),
                alreadyLaunchedForCall = false,
                isCallActivityForeground = false,
                isMainActivityForeground = true,
                isKeyguardLocked = false,
                isScreenInteractive = true
            )
        )
    }

    @Test
    fun shouldReturnToMainActivityOnCallEnd_keepsExternalIncomingCallsInPriorApp() {
        // Incoming call when DialDuo was NOT open -> stays in prior app / launcher
        assertFalse(
            CallPresentationPolicy.shouldReturnToMainActivityOnCallEnd(
                startedFromAppUi = false,
                userLeftCallTaskMidCall = false
            )
        )
        assertFalse(
            CallPresentationPolicy.shouldReturnToMainActivityOnCallEnd(
                startedFromAppUi = false,
                userLeftCallTaskMidCall = true
            )
        )
        // Outgoing call from MainActivity without switching away -> finishAndRemoveTask() reveals MainActivity underneath
        assertFalse(
            CallPresentationPolicy.shouldReturnToMainActivityOnCallEnd(
                startedFromAppUi = true,
                userLeftCallTaskMidCall = false
            )
        )
        // Outgoing call from MainActivity where user switched apps mid-call -> bring MainActivity back cleanly
        assertTrue(
            CallPresentationPolicy.shouldReturnToMainActivityOnCallEnd(
                startedFromAppUi = true,
                userLeftCallTaskMidCall = true
            )
        )
    }

    @Test
    fun shouldMarkMainLeftToBackground_ignoresCoveringByCallActivity() {
        assertFalse(
            CallPresentationPolicy.shouldMarkMainLeftToBackground(
                isChangingConfigurations = false,
                isCallUiActiveOrLaunching = true
            )
        )
        assertTrue(
            CallPresentationPolicy.shouldMarkMainLeftToBackground(
                isChangingConfigurations = false,
                isCallUiActiveOrLaunching = false
            )
        )
    }

    @Test
    fun shouldIncrementReopenResetOnStart_preservesOriginTabOnCallReturn() {
        // Returning from CallActivity must not bump reopenTick to Home
        assertFalse(
            CallPresentationPolicy.shouldIncrementReopenResetOnStart(
                leftAppToBackground = true,
                suppressMainReopen = true,
                newIntentAction = null,
                isDeepLinkOrCallAction = false,
                isCallActive = false,
                isScheduledAlertActive = false
            )
        )
        assertFalse(
            CallPresentationPolicy.shouldIncrementReopenResetOnStart(
                leftAppToBackground = true,
                suppressMainReopen = false,
                newIntentAction = CallPresentationPolicy.ACTION_RETURN_FROM_CALL,
                isDeepLinkOrCallAction = true,
                isCallActive = false,
                isScheduledAlertActive = false
            )
        )
        // Genuine reopen from background (unrelated to a call) still resets to Home
        assertTrue(
            CallPresentationPolicy.shouldIncrementReopenResetOnStart(
                leftAppToBackground = true,
                suppressMainReopen = false,
                newIntentAction = null,
                isDeepLinkOrCallAction = false,
                isCallActive = false,
                isScheduledAlertActive = false
            )
        )
    }

    @Test
    fun shouldLaunchCallUiOnScreenWake_onlyWhenLockedActiveAndCallUiHidden() {
        assertTrue(
            CallPresentationPolicy.shouldLaunchCallUiOnScreenWake(
                hasActiveCall = true,
                isCallActivityForeground = false,
                isKeyguardLocked = true
            )
        )
        assertFalse(
            CallPresentationPolicy.shouldLaunchCallUiOnScreenWake(
                hasActiveCall = false,
                isCallActivityForeground = false,
                isKeyguardLocked = true
            )
        )
        assertFalse(
            CallPresentationPolicy.shouldLaunchCallUiOnScreenWake(
                hasActiveCall = true,
                isCallActivityForeground = true,
                isKeyguardLocked = true
            )
        )
        assertFalse(
            CallPresentationPolicy.shouldLaunchCallUiOnScreenWake(
                hasActiveCall = true,
                isCallActivityForeground = false,
                isKeyguardLocked = false
            )
        )
    }

    @Test
    fun computeElapsedSeconds_tracksClockAccurately() {
        assertEquals(0L, CallPresentationPolicy.computeElapsedSeconds(0L, 10_000L))
        assertEquals(0L, CallPresentationPolicy.computeElapsedSeconds(15_000L, 10_000L))
        assertEquals(42L, CallPresentationPolicy.computeElapsedSeconds(10_000L, 52_500L))
    }

    @Test
    fun shouldKeepOngoingCallNotification_trueOnlyForLiveCalls() {
        assertFalse(CallPresentationPolicy.shouldKeepOngoingCallNotification(null))
        assertFalse(
            CallPresentationPolicy.shouldKeepOngoingCallNotification(
                CallSession(callId = 1, state = CallState.DISCONNECTED, transport = CallTransport.SIM)
            )
        )
        assertTrue(
            CallPresentationPolicy.shouldKeepOngoingCallNotification(
                CallSession(callId = 1, state = CallState.CONFIRMED, transport = CallTransport.SIM)
            )
        )
    }

    @Test
    fun tracker_recordsAppOriginAndPreventsCrossCallLeak() {
        val outgoingSim = CallSession(
            callId = 101,
            direction = CallDirection.OUTGOING,
            state = CallState.CALLING,
            transport = CallTransport.SIM
        )
        CallPresentationTracker.onCallEndedCleanup()
        CallPresentationTracker.prepareOutgoingCallFromMainApp()
        CallPresentationTracker.onCallStarted(outgoingSim, isMainActivityForeground = false, nowMs = System.currentTimeMillis())
        assertTrue(CallPresentationTracker.startedFromAppUi)

        // End previous call and receive an external incoming call while app is closed
        CallPresentationTracker.onCallEndedCleanup()
        val externalIncoming = CallSession(
            callId = 102,
            direction = CallDirection.INCOMING,
            state = CallState.INCOMING,
            transport = CallTransport.SIM
        )
        CallPresentationTracker.onCallStarted(externalIncoming, isMainActivityForeground = false)
        assertFalse(CallPresentationTracker.startedFromAppUi)
        CallPresentationTracker.onCallEndedCleanup()
    }
}
