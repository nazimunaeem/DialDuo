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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
import com.ipdial.ui.theme.EndRed
import com.ipdial.ui.theme.GlassBlurredSurfaceBackdrop
import com.ipdial.ui.theme.GlassCallBackdrop
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.IPDialTheme
import com.ipdial.ui.theme.LocalGlassMode
import kotlinx.coroutines.delay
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

    private fun syncCallOriginLatch(session: CallSession?) {
        if (!isSessionLive(session) || session == null) return
        val key = CallPresentationTracker.callKeyFor(session)
        val sameTransportOrFirst = latchedCallKey == null ||
            latchedCallKey == key ||
            latchedCallKey?.substringBefore(':') == key.substringBefore(':')
        if (!sameTransportOrFirst) {
            latchedStartedFromAppUi = false
            latchedUserLeftMidCall = false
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

            var lastSessionSnapshot by remember { mutableStateOf(liveSession) }
            LaunchedEffect(liveSession) {
                if (liveSession != null && liveSession?.state != CallState.DISCONNECTED && liveSession?.state != CallState.IDLE) {
                    lastSessionSnapshot = liveSession
                    syncCallOriginLatch(liveSession)
                }
            }

            // Close CallActivity automatically when no live call remains.
            LaunchedEffect(liveSession?.callId, liveSession?.state) {
                val cur = liveSession
                if (cur == null || cur.state == CallState.DISCONNECTED || cur.state == CallState.IDLE) {
                    delay(if (cur?.state == CallState.DISCONNECTED) 160L else 60L)
                    val recheck = currentLiveSession()
                    if (!isSessionLive(recheck)) {
                        closeCallUiAndRestoreOrigin()
                    }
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
                                        SimCallManager.silenceRinger()
                                        MockIncomingCallManager.silenceRinger()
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
                        val endedLabel = lastSessionSnapshot?.let {
                            vm.cleanDisplayName(it.remoteDisplayName, it.remoteUri)
                        }.orEmpty()
                        CallEndedSurface(displayName = endedLabel)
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
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
            keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
            keyCode == KeyEvent.KEYCODE_VOLUME_MUTE
        ) {
            val session = currentLiveSession()
            if (CallVolumePolicy.isIncomingRinging(session)) {
                SipService.silenceRinger(this)
                SimCallManager.silenceRinger()
                MockIncomingCallManager.silenceRinger()
            }
        }
        return super.onKeyDown(keyCode, event)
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

@Composable
private fun CallEndedSurface(displayName: String) {
    val glassMode = LocalGlassMode.current
    val isGlass = glassMode != GlassMode.None
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        if (isGlass) {
            GlassCallBackdrop(mode = glassMode)
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            )
        }
        Box(modifier = Modifier.padding(horizontal = 32.dp)) {
            if (isGlass) {
                GlassBlurredSurfaceBackdrop(
                    shape = MaterialTheme.shapes.extraLarge,
                    modifier = Modifier.matchParentSize()
                )
            }
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(EndRed),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.CallEnd,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    if (displayName.isNotBlank()) {
                        Text(
                            text = displayName,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(
                        text = "Call ended",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
