package com.ipdial

import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.ipdial.ui.screens.hideSoftKeyboard
import androidx.lifecycle.lifecycleScope
import com.ipdial.data.model.AudioDeviceMode
import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState
import com.ipdial.service.CallPresentationPolicy
import com.ipdial.service.CallPresentationTracker
import com.ipdial.service.CallVolumePolicy
import com.ipdial.service.IncomingCallPresentationHelper
import com.ipdial.service.MockIncomingCallManager
import com.ipdial.service.SipEngine
import com.ipdial.service.SipService
import com.ipdial.service.sim.SimCallManager
import com.ipdial.ui.SipViewModel
import com.ipdial.ui.screens.CallScreen
import com.ipdial.ui.screens.IncomingCallScreen
import com.ipdial.ui.theme.GlassCallBackdrop
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.IPDialTheme
import com.ipdial.ui.theme.LocalGlassMode
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Dedicated In-Call / Incoming-Call Activity running in its own excluded-from-recents task
 * ([taskAffinity = "com.ipdial.call"]). Separating call UI from [MainActivity] preserves
 * the caller's tab/screen without black flashes and ensures incoming calls when the app
 * was not open return cleanly to the previous app or Launcher Home.
 */
class CallActivity : ComponentActivity() {

    private val vm: SipViewModel by viewModels {
        object : androidx.lifecycle.ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                return SipViewModel(application, callUiOnly = true) as T
            }
        }
    }
    private val showDialpadSignal = mutableIntStateOf(0)
    private var initialShowDialpad = false
    private var finishingCall = false
    private var latchedStartedFromAppUi = false
    private var latchedUserLeftMidCall = false
    private var latchedCallKey: String? = null
    private var volumeSilenceConsumed = false

    private fun isSameCallOriginGroup(oldKey: String?, newKey: String, session: CallSession): Boolean {
        if (oldKey == null || oldKey == newKey) return true
        if (oldKey.substringBefore(':') != newKey.substringBefore(':')) return false
        if (oldKey.endsWith(":-1") || newKey.endsWith(":-1")) return true
        return session.isConference && CallPresentationTracker.isCallHostedInMainActivity(session)
    }

    private fun syncCallOriginLatch(session: CallSession?) {
        if (!isSessionLive(session) || session == null) return
        val key = CallPresentationTracker.callKeyFor(session)
        if (!isSameCallOriginGroup(latchedCallKey, key, session)) {
            latchedStartedFromAppUi = false
            latchedUserLeftMidCall = false
            initialShowDialpad = false
        }
        latchedCallKey = key
        if (CallPresentationTracker.startedFromAppUi) {
            latchedStartedFromAppUi = true
        }
        if (CallPresentationTracker.userLeftCallTaskMidCall) {
            latchedUserLeftMidCall = true
        }
    }

    private fun currentLiveSession(): CallSession? {
        val candidates = listOf(
            SipEngine.callSession.value,
            SimCallManager.callSession.value,
            MockIncomingCallManager.callSession.value,
            vm.callSession.value
        )
        return candidates.firstOrNull { isSessionLive(it) }
            ?: candidates.firstOrNull { it != null }
    }

    private fun isSessionLive(session: CallSession?): Boolean =
        session != null && session.state != CallState.DISCONNECTED && session.state != CallState.IDLE

    override fun onCreate(savedInstanceState: Bundle?) {
        try {
            enableEdgeToEdge()
        } catch (e: Throwable) {
            Log.e("CallActivity", "enableEdgeToEdge failed", e)
            WindowCompat.setDecorFitsSystemWindows(window, true)
        }
        applyCallWindowFlags(turnScreenOn = true)
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, R.anim.call_fade_in, R.anim.call_fade_out)
            } catch (_: Throwable) {}
        }

        handleCallIntent(intent)
        updateVolumeControlStream(currentLiveSession(), vm.audioDeviceMode.value)

        lifecycleScope.launch {
            combine(vm.callSession, vm.audioDeviceMode) { session, mode ->
                session to mode
            }.collect { (session, mode) ->
                updateVolumeControlStream(session, mode)
            }
        }

        setContent {
            val themeMode by vm.themeMode.collectAsState()
            val fontMultiplier by vm.fontSizeMultiplier.collectAsState()
            val liveSession by vm.callSession.collectAsState()

            LaunchedEffect(liveSession?.callId, liveSession?.state) {
                val cur = liveSession
                if (isSessionLive(cur)) {
                    syncCallOriginLatch(cur)
                } else if (!isSessionLive(currentLiveSession())) {
                    closeCallUiAndRestoreOrigin()
                }
            }

            BackHandler {
                if (!IncomingCallPresentationHelper.isDeviceLockedOrScreenOff(this)) {
                    CallPresentationTracker.markUserLeftCallTaskMidCall()
                    moveTaskToBack(true)
                }
            }

            IPDialTheme(
                themeMode = themeMode,
                fontMultiplier = fontMultiplier
            ) {
                val pendingSimSelection by SimCallManager.pendingAccountSelection.collectAsState()
                val active = liveSession
                val composeContext = LocalContext.current
                val composeView = LocalView.current
                val focusManager = LocalFocusManager.current
                val keyboardController = LocalSoftwareKeyboardController.current
                LaunchedEffect(active?.callId, active?.state, pendingSimSelection) {
                    hideSoftKeyboard(composeContext, composeView, focusManager, keyboardController)
                }
                when {
                    active != null && active.state != CallState.DISCONNECTED && active.state != CallState.IDLE -> {
                        if (active.direction == CallDirection.INCOMING &&
                            (active.state == CallState.INCOMING || active.state == CallState.EARLY)
                        ) {
                            IncomingCallScreen(
                                vm = vm,
                                session = active,
                                onDismiss = {
                                    if (!IncomingCallPresentationHelper.isDeviceLockedOrScreenOff(this@CallActivity)) {
                                        CallPresentationTracker.markUserLeftCallTaskMidCall()
                                        moveTaskToBack(true)
                                    } else {
                                        SipService.silenceRinger(this@CallActivity)
                                        SimCallManager.silenceRinger(this@CallActivity)
                                        MockIncomingCallManager.silenceRinger()
                                        com.ipdial.data.scheduler.ScheduledCallAlertService.silenceRinger()
                                    }
                                }
                            )
                        } else {
                            CallScreen(
                                vm = vm,
                                session = active,
                                initialShowDialpad = initialShowDialpad,
                                dialpadRequestTick = showDialpadSignal.intValue
                            )
                        }
                    }
                    else -> {
                        val glassMode = LocalGlassMode.current
                        if (glassMode != GlassMode.None) {
                            GlassCallBackdrop(mode = glassMode)
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.background)
                            )
                        }
                    }
                }

                pendingSimSelection?.let { pending ->
                    com.ipdial.ui.components.AccountSelectionDialog(
                        pendingNumber = pending.number,
                        pendingDisplayName = pending.displayName,
                        simLines = pending.simLines,
                        enabledAccounts = emptyList(),
                        title = "Select SIM Card",
                        onSimSelected = { sim -> SimCallManager.selectPhoneAccount(sim.handle) },
                        onAccountSelected = {},
                        onDismiss = { SimCallManager.cancelAccountSelection() }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        finishingCall = false
        val live = currentLiveSession()
        if (live != null && isSessionLive(live)) {
            val newKey = CallPresentationTracker.callKeyFor(live)
            if (!isSameCallOriginGroup(latchedCallKey, newKey, live)) {
                latchedStartedFromAppUi = false
                latchedUserLeftMidCall = false
                initialShowDialpad = false
            }
        } else {
            latchedStartedFromAppUi = false
            latchedUserLeftMidCall = false
            latchedCallKey = null
            initialShowDialpad = false
        }
        applyCallWindowFlags(turnScreenOn = IncomingCallPresentationHelper.isCallLaunchAction(intent.action))
        handleCallIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        AppState.isCallActivityForeground = true
        AppState.currentActivityRef = java.lang.ref.WeakReference(this)
        applyCallWindowFlags(turnScreenOn = false)
        hideSystemKeyboard()
        val live = currentLiveSession()
        updateVolumeControlStream(live, vm.audioDeviceMode.value)
        if (!isSessionLive(live)) {
            closeCallUiAndRestoreOrigin()
        } else if (live != null) {
            syncCallOriginLatch(live)
            CallPresentationTracker.onCallUiForegrounded(live)
        }
    }

    override fun onPause() {
        super.onPause()
        AppState.isCallActivityForeground = false
        if (AppState.currentActivityRef?.get() === this) {
            AppState.currentActivityRef = null
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val live = currentLiveSession()
        if (!isChangingConfigurations && !isFinishing && isSessionLive(live)) {
            if (!IncomingCallPresentationHelper.isDeviceLockedOrScreenOff(this)) {
                CallPresentationTracker.markUserLeftCallTaskMidCall()
            }
        }
    }

    override fun onStop() {
        super.onStop()
        val live = currentLiveSession()
        if (!isChangingConfigurations && !isFinishing && isSessionLive(live)) {
            if (!IncomingCallPresentationHelper.isDeviceLockedOrScreenOff(this)) {
                CallPresentationTracker.markUserLeftCallTaskMidCall()
            }
        }
    }

    override fun onDestroy() {
        AppState.isCallActivityForeground = false
        latchedStartedFromAppUi = false
        latchedUserLeftMidCall = false
        latchedCallKey = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (CallVolumePolicy.isVolumeKey(event.keyCode)) {
            val primary = currentLiveSession()
            val candidates = listOf(
                SipEngine.callSession.value,
                SimCallManager.callSession.value,
                MockIncomingCallManager.callSession.value,
                vm.callSession.value
            )
            val ringerPlaying = SipService.isRingerPlaying() ||
                SimCallManager.isRingerPlaying() ||
                MockIncomingCallManager.isRingerPlaying() ||
                com.ipdial.data.scheduler.ScheduledCallAlertService.isRingerPlaying()
            val shouldSilence = CallVolumePolicy.shouldSilenceRingerOnVolumeKey(
                primarySession = primary,
                candidateSessions = candidates,
                isRingerPlaying = ringerPlaying
            )
            when (event.action) {
                KeyEvent.ACTION_DOWN -> {
                    if (shouldSilence) {
                        volumeSilenceConsumed = true
                        if (event.repeatCount == 0) {
                            SipService.silenceRinger(this)
                            SimCallManager.silenceRinger(this)
                            MockIncomingCallManager.silenceRinger()
                            com.ipdial.data.scheduler.ScheduledCallAlertService.silenceRinger()
                        }
                        return true
                    }
                }
                KeyEvent.ACTION_UP -> {
                    if (volumeSilenceConsumed || shouldSilence) {
                        volumeSilenceConsumed = false
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun handleCallIntent(intent: Intent?) {
        hideSystemKeyboard()
        if (intent?.getBooleanExtra(CallPresentationPolicy.EXTRA_SHOW_DIALPAD, false) == true) {
            initialShowDialpad = true
            showDialpadSignal.intValue += 1
        }
        currentLiveSession()?.let {
            syncCallOriginLatch(it)
            CallPresentationTracker.markUiLaunchedForCall(it)
        }
    }

    private fun hideSystemKeyboard() {
        runCatching {
            val target = currentFocus ?: window.decorView
            target.clearFocus()
            val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(target.windowToken, 0)
        }
    }

    private fun applyCallWindowFlags(turnScreenOn: Boolean = false) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            if (turnScreenOn) {
                setTurnScreenOn(true)
            }
        }
        @Suppress("DEPRECATION")
        val flags = WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
            if (turnScreenOn) WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON else 0
        window.addFlags(flags)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
    }

    private fun isBluetoothScoActive(): Boolean =
        (getSystemService(AUDIO_SERVICE) as? AudioManager)?.isBluetoothScoOn == true

    private fun updateVolumeControlStream(
        session: CallSession?,
        audioMode: AudioDeviceMode = vm.audioDeviceMode.value
    ) {
        volumeControlStream = CallVolumePolicy.resolveVolumeControlStream(
            session = session,
            audioDeviceMode = audioMode,
            isBluetoothScoOn = isBluetoothScoActive()
        )
    }

    private fun closeCallUiAndRestoreOrigin() {
        if (finishingCall || isFinishing) return
        finishingCall = true

        val snapshotKey = latchedCallKey ?: currentLiveSession()?.let { CallPresentationTracker.callKeyFor(it) }
        val (endedStartedFromApp, endedLeftMidCall) = CallPresentationTracker.consumeEndedCallReturnOrigin(snapshotKey)
        val startedFromApp = latchedStartedFromAppUi || CallPresentationTracker.startedFromAppUi || endedStartedFromApp
        val leftMidCall = latchedUserLeftMidCall || CallPresentationTracker.userLeftCallTaskMidCall || endedLeftMidCall
        if (startedFromApp) {
            CallPresentationTracker.markReturningFromCallToMainUi()
        }
        val shouldBringMainFront = CallPresentationPolicy.shouldReturnToMainActivityOnCallEnd(
            startedFromAppUi = startedFromApp,
            userLeftCallTaskMidCall = leftMidCall
        )
        latchedStartedFromAppUi = false
        latchedUserLeftMidCall = false
        latchedCallKey = null
        CallPresentationTracker.onCallEndedCleanup()

        if (shouldBringMainFront) {
            try {
                val returnIntent = Intent(this, MainActivity::class.java).apply {
                    action = CallPresentationPolicy.ACTION_RETURN_FROM_CALL
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
                val animOpts = android.app.ActivityOptions.makeCustomAnimation(this, 0, 0).toBundle()
                startActivity(returnIntent, animOpts)
            } catch (e: Throwable) {
                Log.w("CallActivity", "Unable to bring MainActivity to front on call end: ${e.message}")
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
            } catch (_: Throwable) {}
        }
        finishAndRemoveTask()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
