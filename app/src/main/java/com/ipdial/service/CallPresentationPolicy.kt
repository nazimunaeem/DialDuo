package com.ipdial.service

import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState

/**
 * Pure, JVM-testable rules for where and when DialDuo's dedicated CallActivity
 * is presented and where the user returns once a call ends.
 */
object CallPresentationPolicy {

    const val ACTION_RETURN_FROM_CALL = "com.ipdial.ACTION_RETURN_FROM_CALL"
    const val EXTRA_SHOW_DIALPAD = "com.ipdial.EXTRA_SHOW_DIALPAD"

    fun shouldAutoLaunchCallActivity(
        session: CallSession?,
        alreadyLaunchedForCall: Boolean,
        isCallActivityForeground: Boolean,
        isMainActivityForeground: Boolean,
        isKeyguardLocked: Boolean,
        isScreenInteractive: Boolean,
        startedFromAppUi: Boolean = false,
        hostedInMainActivity: Boolean = false
    ): Boolean {
        if (session == null ||
            session.state == CallState.DISCONNECTED ||
            session.state == CallState.IDLE
        ) {
            return false
        }
        // Calls started while DialDuo is open are rendered directly inside MainActivity
        // with an in-app transition rather than launching CallActivity as a separate task.
        if (hostedInMainActivity) {
            return false
        }
        if (isCallActivityForeground || alreadyLaunchedForCall) {
            return false
        }
        val isIncomingRinging = session.direction == CallDirection.INCOMING &&
            (session.state == CallState.INCOMING || session.state == CallState.EARLY)

        return if (isIncomingRinging) {
            // Show full-screen incoming UI immediately when locked/screen-off OR when
            // MainActivity is already on screen; when unlocked in another app, rely on
            // the high-priority CallStyle heads-up notification.
            isKeyguardLocked || !isScreenInteractive || isMainActivityForeground
        } else {
            // If the user started this outgoing call from DialDuo's UI and then minimized
            // or switched to another app before CallActivity opened, keep them in their
            // chosen app and rely on the ongoing call banner notification instead.
            if (startedFromAppUi && !isMainActivityForeground && !isKeyguardLocked && isScreenInteractive) {
                false
            } else {
                true
            }
        }
    }

    fun shouldKeepOngoingCallNotification(session: CallSession?): Boolean =
        session != null &&
            session.state != CallState.DISCONNECTED &&
            session.state != CallState.IDLE

    fun shouldShowMinimizedSimBannerNotification(
        session: CallSession?,
        isAppForeground: Boolean,
        isCallUiLaunching: Boolean,
        isDeviceLockedOrScreenOff: Boolean
    ): Boolean {
        if (session == null ||
            session.transport != com.ipdial.data.model.CallTransport.SIM ||
            session.state == CallState.DISCONNECTED ||
            session.state == CallState.IDLE
        ) {
            return false
        }
        val isIncomingRinging = session.direction == CallDirection.INCOMING &&
            (session.state == CallState.INCOMING || session.state == CallState.EARLY)
        if (isIncomingRinging) return false
        return !isAppForeground && !isCallUiLaunching && !isDeviceLockedOrScreenOff
    }

    fun shouldCancelCallNotificationsFromSip(hasActiveSimCall: Boolean): Boolean =
        !hasActiveSimCall

    fun shouldLaunchCallUiOnScreenWake(
        hasActiveCall: Boolean,
        isCallActivityForeground: Boolean,
        isKeyguardLocked: Boolean
    ): Boolean = hasActiveCall && !isCallActivityForeground && isKeyguardLocked

    fun shouldReturnToMainActivityOnCallEnd(
        startedFromAppUi: Boolean,
        userLeftCallTaskMidCall: Boolean
    ): Boolean = startedFromAppUi && userLeftCallTaskMidCall

    fun shouldMarkMainLeftToBackground(
        isChangingConfigurations: Boolean,
        isCallUiActiveOrLaunching: Boolean
    ): Boolean = !isChangingConfigurations && !isCallUiActiveOrLaunching

    fun shouldIncrementReopenResetOnStart(
        leftAppToBackground: Boolean,
        suppressMainReopen: Boolean,
        newIntentAction: String?,
        isDeepLinkOrCallAction: Boolean,
        isCallActive: Boolean,
        isScheduledAlertActive: Boolean
    ): Boolean {
        if (!leftAppToBackground || suppressMainReopen) return false
        if (newIntentAction == ACTION_RETURN_FROM_CALL) return false
        if (isDeepLinkOrCallAction || isCallActive || isScheduledAlertActive) return false
        return true
    }

    fun computeElapsedSeconds(activeCallStartTimeMs: Long, nowMs: Long): Long {
        if (activeCallStartTimeMs <= 0L) return 0L
        return ((nowMs - activeCallStartTimeMs) / 1000L).coerceAtLeast(0L)
    }
}

/**
 * Coordinates runtime call-origin and launch state between [com.ipdial.MainActivity],
 * [com.ipdial.CallActivity], [com.ipdial.service.sim.SimCallManager], and [SipService].
 */
object CallPresentationTracker {

    private const val LAUNCH_IN_FLIGHT_WINDOW_MS = 2_000L
    private const val OUTGOING_FROM_APP_WINDOW_MS = 4_000L

    @Volatile
    var startedFromAppUi: Boolean = false
        private set

    @Volatile
    var hostedInMainActivity: Boolean = false
        private set

    @Volatile
    var userLeftCallTaskMidCall: Boolean = false
        private set

    @Volatile
    var userMinimizedBeforeCallUi: Boolean = false
        private set

    @Volatile
    private var suppressNextMainReopen: Boolean = false

    @Volatile
    private var trackedCallKey: String? = null

    @Volatile
    private var launchedUiForCallKey: String? = null

    @Volatile
    private var bannerAlertedForCallKey: String? = null

    @Volatile
    private var lastCallLaunchRequestedAtMs: Long = 0L

    @Volatile
    private var outgoingFromAppPreparedAtMs: Long = 0L

    fun callKeyFor(session: CallSession): String = "${session.transport.name}:${session.callId}"

    fun prepareOutgoingCallFromMainApp(nowMs: Long = System.currentTimeMillis()) {
        outgoingFromAppPreparedAtMs = nowMs
        userMinimizedBeforeCallUi = false
    }

    fun isOutgoingPreparationPending(nowMs: Long = System.currentTimeMillis()): Boolean =
        (nowMs - outgoingFromAppPreparedAtMs) in 0L..OUTGOING_FROM_APP_WINDOW_MS

    fun markUserMinimizedBeforeCallUi(nowMs: Long = System.currentTimeMillis()) {
        if (isOutgoingPreparationPending(nowMs)) {
            userMinimizedBeforeCallUi = true
        }
    }

    fun onCallStarted(
        session: CallSession,
        isMainActivityForeground: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val key = callKeyFor(session)
        if (trackedCallKey == key) return
        val preparedFromMainApp = session.direction == CallDirection.OUTGOING &&
            (nowMs - outgoingFromAppPreparedAtMs) in 0L..OUTGOING_FROM_APP_WINDOW_MS
        if (preparedFromMainApp) {
            outgoingFromAppPreparedAtMs = 0L
        }
        trackedCallKey = key
        startedFromAppUi = isMainActivityForeground || preparedFromMainApp
        hostedInMainActivity = startedFromAppUi
        userLeftCallTaskMidCall = userMinimizedBeforeCallUi && startedFromAppUi
        launchedUiForCallKey = null
        bannerAlertedForCallKey = null
        suppressNextMainReopen = false
    }

    fun isCallHostedInMainActivity(session: CallSession?): Boolean {
        if (session == null) return false
        return trackedCallKey == callKeyFor(session) && hostedInMainActivity
    }

    fun hasLaunchedUiForCall(session: CallSession): Boolean =
        launchedUiForCallKey == callKeyFor(session)

    fun markUiLaunchedForCall(session: CallSession, nowMs: Long = System.currentTimeMillis()) {
        launchedUiForCallKey = callKeyFor(session)
        lastCallLaunchRequestedAtMs = nowMs
    }

    fun onCallUiForegrounded(session: CallSession) {
        lastCallLaunchRequestedAtMs = 0L
        if (bannerAlertedForCallKey == callKeyFor(session)) {
            bannerAlertedForCallKey = null
        }
    }

    fun consumeInitialBackgroundBannerAlert(session: CallSession): Boolean {
        val key = callKeyFor(session)
        if (bannerAlertedForCallKey == key) return false
        bannerAlertedForCallKey = key
        return true
    }

    fun markLaunchRequested(nowMs: Long = System.currentTimeMillis()) {
        lastCallLaunchRequestedAtMs = nowMs
    }

    fun isCallUiLaunching(nowMs: Long = System.currentTimeMillis()): Boolean =
        (nowMs - lastCallLaunchRequestedAtMs) in 0L..LAUNCH_IN_FLIGHT_WINDOW_MS

    fun markUserLeftCallTaskMidCall() {
        if (trackedCallKey != null) {
            userLeftCallTaskMidCall = true
        }
    }

    fun markReturningFromCallToMainUi() {
        suppressNextMainReopen = true
    }

    fun consumeSuppressMainReopen(): Boolean {
        val value = suppressNextMainReopen
        suppressNextMainReopen = false
        return value
    }

    fun onCallEndedCleanup(callKey: String? = null) {
        if (callKey == null || trackedCallKey == callKey) {
            trackedCallKey = null
            launchedUiForCallKey = null
            bannerAlertedForCallKey = null
            startedFromAppUi = false
            hostedInMainActivity = false
            userLeftCallTaskMidCall = false
            userMinimizedBeforeCallUi = false
            lastCallLaunchRequestedAtMs = 0L
            outgoingFromAppPreparedAtMs = 0L
        }
    }
}
