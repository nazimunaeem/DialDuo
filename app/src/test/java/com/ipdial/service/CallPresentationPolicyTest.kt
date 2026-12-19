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
    fun shouldReturnToMainActivityOnCallEnd_returnsToAppForCallsStartedFromAppUi() {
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
        // Any call started from app UI that showed CallActivity returns to MainActivity on end
        assertTrue(
            CallPresentationPolicy.shouldReturnToMainActivityOnCallEnd(
                startedFromAppUi = true,
                userLeftCallTaskMidCall = false
            )
        )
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
    fun tracker_tracksMinimizeBeforeCallUiAndMidCallLeave() {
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
    fun persistentOngoingNotificationAndSimLabelPlacement_behaveAsExpected() {
        val activeSim = CallSession(
            callId = 301,
            direction = CallDirection.OUTGOING,
            state = CallState.CONFIRMED,
            remoteUri = "+15551234567",
            remoteDisplayName = "Alice",
            transport = CallTransport.SIM,
            lineLabel = "SIM 1"
        )
        val callingSim = activeSim.copy(
            state = CallState.CALLING,
            remoteDisplayName = ""
        )
        val heldSim = activeSim.copy(isOnHold = true)
        val ringingSim = CallSession(
            callId = 302,
            direction = CallDirection.INCOMING,
            state = CallState.INCOMING,
            remoteUri = "+15559876543",
            remoteDisplayName = "Bob",
            transport = CallTransport.SIM,
            lineLabel = "SIM 2"
        )
        val activeSip = CallSession(
            callId = 303,
            direction = CallDirection.OUTGOING,
            state = CallState.CONFIRMED,
            remoteUri = "sip:1001@pbx.example.com",
            remoteDisplayName = "Support",
            transport = CallTransport.SIP,
            lineLabel = "SIM 1"
        )

        // Persistent panel notification stays active whenever any SIM or SIP call is ongoing
        assertTrue(CallPresentationPolicy.shouldKeepOngoingCallNotification(activeSim))
        assertTrue(CallPresentationPolicy.shouldKeepOngoingCallNotification(activeSip))
        assertFalse(
            CallPresentationPolicy.shouldKeepOngoingCallNotification(
                activeSim.copy(state = CallState.DISCONNECTED)
            )
        )
        assertFalse(CallPresentationPolicy.shouldKeepOngoingCallNotification(null))

        // Caller name/number stays clean on line 1; SIM label moves to the smaller secondary line
        val activeText = CallPresentationPolicy.formatOngoingCallNotificationText(activeSim)
        org.junit.Assert.assertEquals("Alice", activeText.callerTitle)
        org.junit.Assert.assertEquals("SIM 1", activeText.secondaryLine)

        val callingText = CallPresentationPolicy.formatOngoingCallNotificationText(callingSim)
        org.junit.Assert.assertEquals("+15551234567", callingText.callerTitle)
        org.junit.Assert.assertEquals("SIM 1 · Calling...", callingText.secondaryLine)

        val heldText = CallPresentationPolicy.formatOngoingCallNotificationText(heldSim)
        org.junit.Assert.assertEquals("Alice", heldText.callerTitle)
        org.junit.Assert.assertEquals("SIM 1 · On Hold", heldText.secondaryLine)

        val incomingText = CallPresentationPolicy.formatIncomingCallNotificationText(ringingSim)
        org.junit.Assert.assertEquals("Bob", incomingText.callerTitle)
        org.junit.Assert.assertEquals("SIM 2 · Incoming Call", incomingText.secondaryLine)

        // SIP calls do not display a SIM label on the secondary line
        val sipText = CallPresentationPolicy.formatOngoingCallNotificationText(activeSip)
        org.junit.Assert.assertEquals("Support", sipText.callerTitle)
        org.junit.Assert.assertEquals("Active Call", sipText.secondaryLine)

        // Forwarded SIM calls surface "Forwarded" on the secondary line
        val forwardedActiveSimText = CallPresentationPolicy.formatOngoingCallNotificationText(
            activeSim.copy(isForwarded = true)
        )
        org.junit.Assert.assertEquals("SIM 1 · Forwarded", forwardedActiveSimText.secondaryLine)

        val forwardedCallingSimText = CallPresentationPolicy.formatOngoingCallNotificationText(
            callingSim.copy(isForwarded = true)
        )
        org.junit.Assert.assertEquals("SIM 1 · Forwarded · Calling...", forwardedCallingSimText.secondaryLine)

        val forwardedIncomingSimText = CallPresentationPolicy.formatIncomingCallNotificationText(
            ringingSim.copy(isForwarded = true)
        )
        org.junit.Assert.assertEquals("SIM 2 · Forwarded · Incoming Call", forwardedIncomingSimText.secondaryLine)

        // Forwarded flag is SIM-only in notification text
        val forwardedSipText = CallPresentationPolicy.formatOngoingCallNotificationText(
            activeSip.copy(isForwarded = true)
        )
        org.junit.Assert.assertEquals("Active Call", forwardedSipText.secondaryLine)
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

    @Test
    fun tracker_keepsMainActivityHostedAcrossSecondLegAndConferenceMerge() {
        val firstLeg = CallSession(
            callId = 401,
            direction = CallDirection.OUTGOING,
            state = CallState.CONFIRMED,
            transport = CallTransport.SIM
        )
        val secondLeg = CallSession(
            callId = 402,
            direction = CallDirection.OUTGOING,
            state = CallState.CALLING,
            transport = CallTransport.SIM
        )
        val mergedConf = CallSession(
            callId = 499,
            direction = CallDirection.OUTGOING,
            state = CallState.CONFIRMED,
            transport = CallTransport.SIM,
            isConference = true,
            participantCount = 2
        )
        CallPresentationTracker.onCallEndedCleanup()
        CallPresentationTracker.onCallStarted(firstLeg, isMainActivityForeground = true)
        assertTrue(CallPresentationTracker.isCallHostedInMainActivity(firstLeg))

        // Second leg or synthetic SIM conference started later while hosted remains hosted
        CallPresentationTracker.onCallStarted(secondLeg, isMainActivityForeground = false)
        CallPresentationTracker.onCallStarted(mergedConf, isMainActivityForeground = false)
        assertTrue(CallPresentationTracker.isCallHostedInMainActivity(secondLeg))
        assertTrue(CallPresentationTracker.isCallHostedInMainActivity(mergedConf))

        CallPresentationTracker.onCallEndedCleanup()
        assertFalse(CallPresentationTracker.isCallHostedInMainActivity(mergedConf))
    }

    @Test
    fun tracker_keepsSipCallHostedAcrossPlaceholderToRealCallIdPromotion() {
        val placeholderSip = CallSession(
            callId = -1,
            direction = CallDirection.OUTGOING,
            state = CallState.CALLING,
            transport = CallTransport.SIP
        )
        val assignedSip = placeholderSip.copy(callId = 7)

        CallPresentationTracker.onCallEndedCleanup()
        CallPresentationTracker.prepareOutgoingCallFromMainApp()
        CallPresentationTracker.onCallStarted(placeholderSip, isMainActivityForeground = true)

        assertTrue(CallPresentationTracker.isCallHostedInMainActivity(placeholderSip))
        assertTrue(CallPresentationTracker.isCallHostedInMainActivity(assignedSip))

        CallPresentationTracker.onCallEndedCleanup()
    }

    @Test
    fun tracker_preservesEndedCallOriginUntilCallActivityConsumesIt() {
        val outgoingFromApp = CallSession(
            callId = 501,
            direction = CallDirection.OUTGOING,
            state = CallState.CALLING,
            transport = CallTransport.SIM
        )
        CallPresentationTracker.onCallEndedCleanup()
        CallPresentationTracker.prepareOutgoingCallFromMainApp()
        CallPresentationTracker.onCallStarted(outgoingFromApp, isMainActivityForeground = true)
        assertTrue(CallPresentationTracker.startedFromAppUi)

        // SimCallManager / SipService often cleans up before CallActivity finishes its delay
        CallPresentationTracker.onCallEndedCleanup(CallPresentationTracker.callKeyFor(outgoingFromApp))
        assertFalse(CallPresentationTracker.startedFromAppUi)

        val (startedFromApp, _) = CallPresentationTracker.consumeEndedCallReturnOrigin(
            CallPresentationTracker.callKeyFor(outgoingFromApp)
        )
        assertTrue(startedFromApp)

        // Consuming clears it so a subsequent external call does not inherit app return
        val externalIncoming = CallSession(
            callId = 502,
            direction = CallDirection.INCOMING,
            state = CallState.INCOMING,
            transport = CallTransport.SIM
        )
        CallPresentationTracker.onCallStarted(externalIncoming, isMainActivityForeground = false)
        assertFalse(CallPresentationTracker.startedFromAppUi)
        CallPresentationTracker.onCallEndedCleanup()
        val (secondReturn, _) = CallPresentationTracker.consumeEndedCallReturnOrigin(
            CallPresentationTracker.callKeyFor(externalIncoming)
        )
        assertFalse(secondReturn)
    }

    @Test
    fun tracker_promotesNewOutgoingFromAppEvenIfPreviousNonHostedKeyStillTracked() {
        val priorExternal = CallSession(
            callId = 601,
            direction = CallDirection.INCOMING,
            state = CallState.INCOMING,
            transport = CallTransport.SIP
        )
        CallPresentationTracker.onCallEndedCleanup()
        CallPresentationTracker.onCallStarted(priorExternal, isMainActivityForeground = false)
        assertFalse(CallPresentationTracker.isCallHostedInMainActivity(priorExternal))

        // Immediately place a new outgoing call from MainActivity before prior cleanup finishes
        val newOutgoing = CallSession(
            callId = 602,
            direction = CallDirection.OUTGOING,
            state = CallState.CALLING,
            transport = CallTransport.SIP
        )
        CallPresentationTracker.prepareOutgoingCallFromMainApp()
        CallPresentationTracker.onCallStarted(newOutgoing, isMainActivityForeground = true)
        assertTrue(CallPresentationTracker.startedFromAppUi)
        assertTrue(CallPresentationTracker.isCallHostedInMainActivity(newOutgoing))

        // Disconnected states never overwrite or re-register
        CallPresentationTracker.onCallEndedCleanup()
        CallPresentationTracker.onCallStarted(
            newOutgoing.copy(state = CallState.DISCONNECTED),
            isMainActivityForeground = true
        )
        assertFalse(CallPresentationTracker.startedFromAppUi)
    }

    @Test
    fun tracker_systemHandoffSuppressesReopenWithoutLeakingOutgoingPreparation() {
        CallPresentationTracker.onCallEndedCleanup()
        CallPresentationTracker.prepareOutgoingCallFromMainApp(nowMs = 1_000L)
        assertTrue(CallPresentationTracker.isOutgoingPreparationPending(nowMs = 1_200L))

        // Non-default-dialer hands off to system Phone -> suppress next MainActivity reopen
        // and clear outgoing preparation so future external calls don't inherit app origin.
        CallPresentationTracker.markOutgoingSystemHandoffFromMainApp()
        assertFalse(CallPresentationTracker.isOutgoingPreparationPending(nowMs = 1_200L))
        assertTrue(CallPresentationTracker.consumeSuppressMainReopen())
        assertFalse(CallPresentationTracker.consumeSuppressMainReopen())

        val externalIncoming = CallSession(
            callId = 701,
            direction = CallDirection.INCOMING,
            state = CallState.INCOMING,
            transport = CallTransport.SIM
        )
        CallPresentationTracker.onCallStarted(externalIncoming, isMainActivityForeground = false, nowMs = 1_300L)
        assertFalse(CallPresentationTracker.startedFromAppUi)
        CallPresentationTracker.onCallEndedCleanup()
    }

    @Test
    fun tracker_inAppSimCallThenExternalIncomingSimCallNeverLeaksOrigin() {
        val inAppSim = CallSession(
            callId = 801,
            direction = CallDirection.OUTGOING,
            state = CallState.CONFIRMED,
            transport = CallTransport.SIM
        )
        val externalIncomingSim = CallSession(
            callId = 802,
            direction = CallDirection.INCOMING,
            state = CallState.INCOMING,
            transport = CallTransport.SIM
        )
        CallPresentationTracker.onCallEndedCleanup()
        CallPresentationTracker.prepareOutgoingCallFromMainApp()
        CallPresentationTracker.onCallStarted(inAppSim, isMainActivityForeground = true)
        assertTrue(CallPresentationTracker.isCallHostedInMainActivity(inAppSim))

        // In-app SIM call hangs up (without CallActivity ever consuming lastEndedStartedFromAppUi)
        CallPresentationTracker.onCallEndedCleanup(CallPresentationTracker.callKeyFor(inAppSim))

        // Later, user is in another app and receives an external incoming SIM call
        CallPresentationTracker.onCallStarted(externalIncomingSim, isMainActivityForeground = false)
        assertFalse(CallPresentationTracker.startedFromAppUi)
        assertFalse(CallPresentationTracker.isCallHostedInMainActivity(externalIncomingSim))

        // External call ends -> CallActivity must NOT bring MainActivity to front
        CallPresentationTracker.onCallEndedCleanup(CallPresentationTracker.callKeyFor(externalIncomingSim))
        val (shouldReturnToApp, _) = CallPresentationTracker.consumeEndedCallReturnOrigin(
            CallPresentationTracker.callKeyFor(externalIncomingSim)
        )
        assertFalse(shouldReturnToApp)
    }

    @Test
    fun ongoingCallService_onlyAcceptsLiveNonRingingSimCalls() {
        val activeSim = CallSession(
            callId = 901,
            direction = CallDirection.OUTGOING,
            state = CallState.CONFIRMED,
            transport = CallTransport.SIM
        )
        assertTrue(com.ipdial.service.sim.SimOngoingCallService.shouldAcceptOngoingServiceStart(activeSim))
        assertFalse(
            com.ipdial.service.sim.SimOngoingCallService.shouldAcceptOngoingServiceStart(
                activeSim.copy(state = CallState.DISCONNECTED)
            )
        )
        assertFalse(
            com.ipdial.service.sim.SimOngoingCallService.shouldAcceptOngoingServiceStart(
                activeSim.copy(direction = CallDirection.INCOMING, state = CallState.INCOMING)
            )
        )
        assertFalse(
            com.ipdial.service.sim.SimOngoingCallService.shouldAcceptOngoingServiceStart(
                activeSim.copy(transport = CallTransport.SIP)
            )
        )
        assertFalse(com.ipdial.service.sim.SimOngoingCallService.shouldAcceptOngoingServiceStart(null))
    }
}
