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

    @Test
    fun shouldAutoLaunchCallActivity_suppressesDelayedLaunchWhenUserMinimizedMainApp() {
        val outgoing = CallSession(
            callId = 77,
            direction = CallDirection.OUTGOING,
            state = CallState.CALLING,
            transport = CallTransport.SIM
        )
        // User dialed from DialDuo UI then minimized before CallActivity appeared -> stay in user's new app
        assertFalse(
            CallPresentationPolicy.shouldAutoLaunchCallActivity(
                session = outgoing,
                alreadyLaunchedForCall = false,
                isCallActivityForeground = false,
                isMainActivityForeground = false,
                isKeyguardLocked = false,
                isScreenInteractive = true,
                startedFromAppUi = true
            )
        )
        // External ACTION_CALL (startedFromAppUi = false) still opens CallActivity
        assertTrue(
            CallPresentationPolicy.shouldAutoLaunchCallActivity(
                session = outgoing,
                alreadyLaunchedForCall = false,
                isCallActivityForeground = false,
                isMainActivityForeground = false,
                isKeyguardLocked = false,
                isScreenInteractive = true,
                startedFromAppUi = false
            )
        )
        // Locked screen still shows CallActivity even if MainActivity was not foreground
        assertTrue(
            CallPresentationPolicy.shouldAutoLaunchCallActivity(
                session = outgoing,
                alreadyLaunchedForCall = false,
                isCallActivityForeground = false,
                isMainActivityForeground = false,
                isKeyguardLocked = true,
                isScreenInteractive = true,
                startedFromAppUi = true
            )
        )
    }

    @Test
    fun tracker_tracksMinimizeBeforeCallUiAndSingleBannerAlertPerHide() {
        val session = CallSession(
            callId = 88,
            direction = CallDirection.OUTGOING,
            state = CallState.CALLING,
            transport = CallTransport.SIM
        )
        CallPresentationTracker.onCallEndedCleanup()
        CallPresentationTracker.prepareOutgoingCallFromMainApp(nowMs = 1_000L)
        CallPresentationTracker.markUserMinimizedBeforeCallUi(nowMs = 1_200L)
        assertTrue(CallPresentationTracker.userMinimizedBeforeCallUi)

        CallPresentationTracker.onCallStarted(session, isMainActivityForeground = false, nowMs = 1_400L)
        assertTrue(CallPresentationTracker.startedFromAppUi)
        assertTrue(CallPresentationTracker.userLeftCallTaskMidCall)

        // Banner fires once when suppressed to background, then deduplicates until user re-opens CallActivity
        assertTrue(CallPresentationTracker.consumeInitialBackgroundBannerAlert(session))
        assertFalse(CallPresentationTracker.consumeInitialBackgroundBannerAlert(session))

        CallPresentationTracker.onCallUiForegrounded(session)
        assertTrue(CallPresentationTracker.consumeInitialBackgroundBannerAlert(session))
        CallPresentationTracker.onCallEndedCleanup()
    }

    @Test
    fun hostedInMainActivity_suppressesCallActivityAndClearsOnCallEnd() {
        val simOutgoing = CallSession(
            callId = 201,
            direction = CallDirection.OUTGOING,
            state = CallState.CALLING,
            transport = CallTransport.SIM
        )
        val simIncoming = CallSession(
            callId = 202,
            direction = CallDirection.INCOMING,
            state = CallState.INCOMING,
            transport = CallTransport.SIM
        )
        CallPresentationTracker.onCallEndedCleanup()
        CallPresentationTracker.onCallStarted(simOutgoing, isMainActivityForeground = true)

        assertTrue(CallPresentationTracker.isCallHostedInMainActivity(simOutgoing))
        assertFalse(CallPresentationTracker.isCallHostedInMainActivity(simIncoming))
        assertFalse(
            CallPresentationPolicy.shouldAutoLaunchCallActivity(
                session = simOutgoing,
                alreadyLaunchedForCall = false,
                isCallActivityForeground = false,
                isMainActivityForeground = true,
                isKeyguardLocked = false,
                isScreenInteractive = true,
                startedFromAppUi = true,
                hostedInMainActivity = true
            )
        )

        // Ending call resets hosted-in-MainActivity tracking for future external calls
        CallPresentationTracker.onCallEndedCleanup()
        CallPresentationTracker.onCallStarted(simIncoming, isMainActivityForeground = false)
        assertFalse(CallPresentationTracker.isCallHostedInMainActivity(simIncoming))
        CallPresentationTracker.onCallEndedCleanup()
    }

    @Test
    fun persistentPanelAndMinimizedSimBanner_behaveAsExpected() {
        val activeSim = CallSession(
            callId = 301,
            direction = CallDirection.OUTGOING,
            state = CallState.CONFIRMED,
            transport = CallTransport.SIM
        )
        val ringingSim = CallSession(
            callId = 302,
            direction = CallDirection.INCOMING,
            state = CallState.INCOMING,
            transport = CallTransport.SIM
        )
        val activeSip = CallSession(
            callId = 303,
            direction = CallDirection.OUTGOING,
            state = CallState.CONFIRMED,
            transport = CallTransport.SIP
        )

        // Persistent panel notification stays active whenever any SIM or SIP call is ongoing
        assertTrue(CallPresentationPolicy.shouldKeepOngoingCallNotification(activeSim))
        assertTrue(CallPresentationPolicy.shouldKeepOngoingCallNotification(activeSip))
        assertFalse(
            CallPresentationPolicy.shouldKeepOngoingCallNotification(
                activeSim.copy(state = CallState.DISCONNECTED)
            )
        )

        // Foreground app -> no minimized banner
        assertFalse(
            CallPresentationPolicy.shouldShowMinimizedSimBannerNotification(
                session = activeSim,
                isAppForeground = true,
                isCallUiLaunching = false,
                isDeviceLockedOrScreenOff = false
            )
        )
        // Minimized while unlocked -> show minimized SIM heads-up banner
        assertTrue(
            CallPresentationPolicy.shouldShowMinimizedSimBannerNotification(
                session = activeSim,
                isAppForeground = false,
                isCallUiLaunching = false,
                isDeviceLockedOrScreenOff = false
            )
        )
        // Suppressed when locked/screen-off, launching call UI, ringing, disconnected, or SIP
        assertFalse(
            CallPresentationPolicy.shouldShowMinimizedSimBannerNotification(
                session = activeSim,
                isAppForeground = false,
                isCallUiLaunching = false,
                isDeviceLockedOrScreenOff = true
            )
        )
        assertFalse(
            CallPresentationPolicy.shouldShowMinimizedSimBannerNotification(
                session = activeSim,
                isAppForeground = false,
                isCallUiLaunching = true,
                isDeviceLockedOrScreenOff = false
            )
        )
        assertFalse(
            CallPresentationPolicy.shouldShowMinimizedSimBannerNotification(
                session = ringingSim,
                isAppForeground = false,
                isCallUiLaunching = false,
                isDeviceLockedOrScreenOff = false
            )
        )
        assertFalse(
            CallPresentationPolicy.shouldShowMinimizedSimBannerNotification(
                session = activeSip,
                isAppForeground = false,
                isCallUiLaunching = false,
                isDeviceLockedOrScreenOff = false
            )
        )
    }

    @Test
    fun shouldCancelCallNotificationsFromSip_preservesActiveSimNotifications() {
        assertFalse(
            CallPresentationPolicy.shouldCancelCallNotificationsFromSip(hasActiveSimCall = true)
        )
        assertTrue(
            CallPresentationPolicy.shouldCancelCallNotificationsFromSip(hasActiveSimCall = false)
        )
    }
}
