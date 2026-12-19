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

    data class OngoingNotificationText(
        val callerTitle: String,
        val secondaryLine: String
    )

    fun formatOngoingCallNotificationText(
        session: CallSession,
        callerNameOverride: String = ""
    ): OngoingNotificationText {
        val isSimCall = session.transport == com.ipdial.data.model.CallTransport.SIM
        val callerTitle = callerNameOverride.ifBlank { session.remoteDisplayName }.ifBlank {
            session.remoteUri.removePrefix("sip:").substringBefore("@")
        }.ifBlank { "Unknown" }

        val statusText = when {
            session.isOnHold -> "On Hold"
            session.state == CallState.CONFIRMED -> "Active Call"
            session.state == CallState.CALLING -> "Calling..."
            session.state == CallState.EARLY -> "Ringing..."
            session.state == CallState.CONNECTING -> "Connecting..."
            else -> "Active Call"
        }

        val simLabel = if (isSimCall) session.lineLabel.trim() else ""
        val forwardedLabel = if (isSimCall && session.isForwarded) "Forwarded" else ""
        val showStatus = !(simLabel.isNotBlank() && session.state == CallState.CONFIRMED && !session.isOnHold)
        val secondaryLine = buildList {
            if (simLabel.isNotBlank()) add(simLabel)
            if (forwardedLabel.isNotBlank()) add(forwardedLabel)
            if (showStatus) add(statusText)
        }.joinToString(" · ").ifBlank { statusText }
        return OngoingNotificationText(
            callerTitle = callerTitle,
            secondaryLine = secondaryLine
        )
    }

    fun formatIncomingCallNotificationText(
        session: CallSession,
        callerNameOverride: String = ""
    ): OngoingNotificationText {
        val isSimCall = session.transport == com.ipdial.data.model.CallTransport.SIM
        val callerTitle = callerNameOverride.ifBlank { session.remoteDisplayName }.ifBlank {
            session.remoteUri.removePrefix("sip:").substringBefore("@")
        }.ifBlank { "Unknown" }
        val simLabel = if (isSimCall) session.lineLabel.trim() else ""
        val forwardedLabel = if (isSimCall && session.isForwarded) "Forwarded" else ""
        val secondaryLine = buildList {
            if (simLabel.isNotBlank()) add(simLabel)
            if (forwardedLabel.isNotBlank()) add(forwardedLabel)
            add("Incoming Call")
        }.joinToString(" · ")
        return OngoingNotificationText(
            callerTitle = callerTitle,
            secondaryLine = secondaryLine
        )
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
    ): Boolean = startedFromAppUi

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
    private const val OUTGOING_FROM_APP_WINDOW_MS = 8_000L

    private val stateLock = Any()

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
    private var lastEndedCallKey: String? = null

    @Volatile
    private var lastEndedStartedFromAppUi: Boolean = false

    @Volatile
    private var lastEndedUserLeftMidCall: Boolean = false

    private val lastEndedHostedKeys = mutableSetOf<String>()

    @Volatile
    private var trackedCallKey: String? = null

    private val hostedCallKeys = mutableSetOf<String>()

    @Volatile
    private var launchedUiForCallKey: String? = null

    @Volatile
    private var lastCallLaunchRequestedAtMs: Long = 0L

    @Volatile
    private var outgoingFromAppPreparedAtMs: Long = 0L

    fun callKeyFor(session: CallSession): String = "${session.transport.name}:${session.callId}"

    fun prepareOutgoingCallFromMainApp(nowMs: Long = System.currentTimeMillis()) {
        synchronized(stateLock) {
            outgoingFromAppPreparedAtMs = nowMs
            userMinimizedBeforeCallUi = false
        }
    }

    fun markOutgoingSystemHandoffFromMainApp() {
        synchronized(stateLock) {
            outgoingFromAppPreparedAtMs = 0L
            userMinimizedBeforeCallUi = false
            suppressNextMainReopen = true
        }
    }

    fun isOutgoingPreparationPending(nowMs: Long = System.currentTimeMillis()): Boolean =
        synchronized(stateLock) {
            val preparedAt = outgoingFromAppPreparedAtMs
            preparedAt > 0L && (nowMs - preparedAt) in 0L..OUTGOING_FROM_APP_WINDOW_MS
        }

    fun markUserMinimizedBeforeCallUi(nowMs: Long = System.currentTimeMillis()) {
        synchronized(stateLock) {
            val preparedAt = outgoingFromAppPreparedAtMs
            if (preparedAt > 0L && (nowMs - preparedAt) in 0L..OUTGOING_FROM_APP_WINDOW_MS) {
                userMinimizedBeforeCallUi = true
            }
        }
    }

    fun onCallStarted(
        session: CallSession,
        isMainActivityForeground: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (session.state == CallState.DISCONNECTED || session.state == CallState.IDLE) return
        val key = callKeyFor(session)
        synchronized(stateLock) {
            val preparedAt = outgoingFromAppPreparedAtMs
            val preparedFromMainApp = session.direction == CallDirection.OUTGOING &&
                preparedAt > 0L && (nowMs - preparedAt) in 0L..OUTGOING_FROM_APP_WINDOW_MS
            val existingTrackedKey = trackedCallKey
            if (existingTrackedKey == key || key in hostedCallKeys) {
                if (!startedFromAppUi && (isMainActivityForeground || preparedFromMainApp)) {
                    if (preparedFromMainApp) outgoingFromAppPreparedAtMs = 0L
                    startedFromAppUi = true
                    hostedInMainActivity = true
                    hostedCallKeys.add(key)
                }
                return
            }
            if (existingTrackedKey != null && existingTrackedKey.startsWith("${session.transport.name}:")) {
                if (hostedInMainActivity) {
                    hostedCallKeys.add(key)
                    return
                }
                if (!(session.direction == CallDirection.OUTGOING && (preparedFromMainApp || isMainActivityForeground))) {
                    return
                }
            }
            if (preparedFromMainApp) {
                outgoingFromAppPreparedAtMs = 0L
            }
            lastEndedCallKey = null
            lastEndedStartedFromAppUi = false
            lastEndedUserLeftMidCall = false
            lastEndedHostedKeys.clear()
            trackedCallKey = key
            startedFromAppUi = isMainActivityForeground || preparedFromMainApp
            hostedInMainActivity = startedFromAppUi
            hostedCallKeys.clear()
            if (hostedInMainActivity) {
                hostedCallKeys.add(key)
            }
            userLeftCallTaskMidCall = userMinimizedBeforeCallUi && startedFromAppUi
            launchedUiForCallKey = null
            suppressNextMainReopen = false
        }
    }

    fun isCallHostedInMainActivity(session: CallSession?): Boolean {
        if (session == null) return false
        val key = callKeyFor(session)
        synchronized(stateLock) {
            if (!hostedInMainActivity) return false
            if (trackedCallKey == key || key in hostedCallKeys) return true
            return trackedCallKey == "${session.transport.name}:-1"
        }
    }

    fun hasLaunchedUiForCall(session: CallSession): Boolean {
        val key = callKeyFor(session)
        return synchronized(stateLock) { launchedUiForCallKey == key }
    }

    fun markUiLaunchedForCall(session: CallSession, nowMs: Long = System.currentTimeMillis()) {
        val key = callKeyFor(session)
        synchronized(stateLock) {
            launchedUiForCallKey = key
            lastCallLaunchRequestedAtMs = nowMs
        }
    }

    fun onCallUiForegrounded(session: CallSession) {
        synchronized(stateLock) {
            lastCallLaunchRequestedAtMs = 0L
        }
    }

    fun markLaunchRequested(nowMs: Long = System.currentTimeMillis()) {
        synchronized(stateLock) {
            lastCallLaunchRequestedAtMs = nowMs
        }
    }

    fun isCallUiLaunching(nowMs: Long = System.currentTimeMillis()): Boolean =
        synchronized(stateLock) {
            val requestedAt = lastCallLaunchRequestedAtMs
            requestedAt > 0L && (nowMs - requestedAt) in 0L..LAUNCH_IN_FLIGHT_WINDOW_MS
        }

    fun markUserLeftCallTaskMidCall() {
        synchronized(stateLock) {
            if (trackedCallKey != null) {
                userLeftCallTaskMidCall = true
            }
        }
    }

    fun markReturningFromCallToMainUi() {
        synchronized(stateLock) {
            suppressNextMainReopen = true
        }
    }

    fun consumeSuppressMainReopen(): Boolean =
        synchronized(stateLock) {
            val value = suppressNextMainReopen
            suppressNextMainReopen = false
            value
        }

    fun consumeEndedCallReturnOrigin(callKey: String? = null): Pair<Boolean, Boolean> =
        synchronized(stateLock) {
            if (trackedCallKey != null) {
                return@synchronized startedFromAppUi to userLeftCallTaskMidCall
            }
            val endedKey = lastEndedCallKey
            val placeholderMatch = callKey != null && endedKey != null &&
                callKey.substringBefore(':') == endedKey.substringBefore(':') &&
                (endedKey.endsWith(":-1") || callKey.endsWith(":-1"))
            val matches = lastEndedStartedFromAppUi && (
                callKey == null ||
                    endedKey == null ||
                    callKey == endedKey ||
                    callKey in lastEndedHostedKeys ||
                    placeholderMatch
                )
            val result = if (matches) {
                lastEndedStartedFromAppUi to lastEndedUserLeftMidCall
            } else {
                false to false
            }
            lastEndedCallKey = null
            lastEndedStartedFromAppUi = false
            lastEndedUserLeftMidCall = false
            lastEndedHostedKeys.clear()
            result
        }

    fun onCallEndedCleanup(callKey: String? = null) {
        synchronized(stateLock) {
            if (callKey == null || trackedCallKey == callKey || callKey in hostedCallKeys) {
                if (trackedCallKey != null) {
                    lastEndedCallKey = callKey ?: trackedCallKey
                    lastEndedStartedFromAppUi = startedFromAppUi
                    lastEndedUserLeftMidCall = userLeftCallTaskMidCall
                    lastEndedHostedKeys.clear()
                    lastEndedHostedKeys.addAll(hostedCallKeys)
                }
                trackedCallKey = null
                hostedCallKeys.clear()
                launchedUiForCallKey = null
                startedFromAppUi = false
                hostedInMainActivity = false
                userLeftCallTaskMidCall = false
                userMinimizedBeforeCallUi = false
                lastCallLaunchRequestedAtMs = 0L
                outgoingFromAppPreparedAtMs = 0L
            }
        }
    }
}
