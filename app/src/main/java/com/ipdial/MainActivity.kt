package com.ipdial

import android.Manifest
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.ipdial.R
import com.ipdial.data.model.AudioDeviceMode
import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState
import com.ipdial.service.CallVolumePolicy
import com.ipdial.ui.SipViewModel
import com.ipdial.ui.components.AppMenuBottomSheet
import com.ipdial.ui.components.FloatingPillNavBar
import com.ipdial.ui.screens.AboutScreen
import com.ipdial.ui.screens.AccountsScreen
import com.ipdial.ui.screens.ActivityLogScreen
import com.ipdial.ui.screens.AudioCodecScreen
import com.ipdial.ui.screens.BackupScreen
import com.ipdial.ui.screens.BalanceScreen
import com.ipdial.data.scheduler.CallSchedulerManager
import com.ipdial.data.scheduler.ScheduledCall
import com.ipdial.data.scheduler.ScheduledCallAlertState
import com.ipdial.data.scheduler.ScheduledCallStatus
import com.ipdial.ui.screens.CallSchedulerScreen
import com.ipdial.ui.screens.CallScreen
import com.ipdial.ui.screens.CallStatsScreen
import com.ipdial.ui.screens.ContactDetailsScreen
import com.ipdial.ui.screens.ContactsScreen
import com.ipdial.ui.screens.DialpadScreen
import com.ipdial.ui.screens.DialpadStyleScreen
import com.ipdial.ui.screens.home.HomeScreen
import com.ipdial.ui.screens.IncomingCallScreen
import com.ipdial.ui.screens.IncomingCallSettingsScreen
import com.ipdial.ui.screens.OperatorLoginScreen
import com.ipdial.ui.screens.PrivacyPolicyScreen
import com.ipdial.ui.screens.RecordingsScreen
import com.ipdial.ui.screens.ScheduledCallConfirmOverlay
import com.ipdial.ui.screens.ServerInspectorScreen
import com.ipdial.ui.screens.SettingsScreen
import com.ipdial.ui.screens.ThemeSettingsScreen
import com.ipdial.ui.screens.TrueNameScreen
import com.ipdial.ui.screens.WidgetsScreen
import com.ipdial.ui.theme.IPDialTheme
import com.ipdial.ui.theme.glass
import com.ipdial.widget.WidgetContract
import kotlinx.coroutines.launch

object AppState {
    @Volatile var isMainActivityStarted = false
    @Volatile var isMainActivityForeground = false
    @Volatile var isCallActivityForeground = false
    val isMainActivityActive: Boolean
        get() = isMainActivityForeground || isMainActivityStarted
    val isForeground: Boolean
        get() = isMainActivityForeground || isCallActivityForeground
    // Mirrors the "Disable proximity sensor" setting so the SIP service can skip the
    // proximity wake lock without touching DataStore from the service thread.
    @Volatile var disableProximitySensor = false
    @Volatile var cachedThemeMode: com.ipdial.data.model.ThemeMode? = null
    @Volatile var cachedFontMultiplier: Float? = null
    var currentActivityRef: java.lang.ref.WeakReference<android.app.Activity>? = null
}

class MainActivity : ComponentActivity() {

    companion object {
        private const val KEY_STARTUP_FLOW_RAN = "startup_flow_ran"
    }

    private var startupPermissionFlowRan = false

    private val defaultDialerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        vm.refreshSimAccounts()
        vm.refreshCallHistory()
        requestRequiredPermissions()
    }

    private val permissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results[Manifest.permission.READ_CONTACTS] == true) {
            vm.syncContacts()
        }
        if (results[Manifest.permission.READ_PHONE_STATE] == true ||
            results[Manifest.permission.READ_PHONE_NUMBERS] == true
        ) {
            vm.refreshSimAccounts()
        }
        if (results[Manifest.permission.READ_CALL_LOG] == true) {
            vm.refreshCallHistory()
        }
        if (results[Manifest.permission.RECORD_AUDIO] == true) {
            startSipServiceIfPermitted()
        }
        checkBatteryOptimizationsIfNeeded()
    }

    private val vm: SipViewModel by viewModels()

    private fun currentLiveSession(): CallSession? {
        val candidates = listOf(
            com.ipdial.service.SipEngine.callSession.value,
            com.ipdial.service.sim.SimCallManager.callSession.value,
            com.ipdial.service.MockIncomingCallManager.callSession.value,
            vm.callSession.value
        )
        return candidates.firstOrNull { isCallScreenVisible(it) }
            ?: candidates.firstOrNull { it != null }
    }

    private fun isScheduledAlertPresentationActive(action: String? = intent?.action): Boolean =
        ScheduledCallAlertState.activeAlert.value != null ||
            action == CallSchedulerManager.ACTION_SCHEDULED_CALL_ALERT

    private var leftAppToBackground = false
    private var lastNewIntentAction: String? = null
    private val reopenTick = mutableStateOf(0)
    private val pendingTabNavRequest = mutableStateOf<Pair<String, Int>?>(null)
    private val callOverlayShowTick = mutableIntStateOf(0)
    private val callOverlayDialpadTick = mutableIntStateOf(0)
    private var initialCallOverlayDialpad = false
    private var volumeSilenceConsumed = false

    private fun requestTabNavigation(route: String) {
        val nextTick = (pendingTabNavRequest.value?.second ?: 0) + 1
        pendingTabNavRequest.value = route to nextTick
    }

    private fun isDeepLinkOrCallAction(action: String?): Boolean =
        action == Intent.ACTION_DIAL ||
            action == Intent.ACTION_VIEW ||
            action == Intent.ACTION_CALL ||
            action == Intent.ACTION_CALL_BUTTON ||
            action == Intent.ACTION_PROCESS_TEXT ||
            action == CallSchedulerManager.ACTION_SCHEDULED_CALL_ALERT ||
            action == com.ipdial.service.CallPresentationPolicy.ACTION_RETURN_FROM_CALL ||
            com.ipdial.service.IncomingCallPresentationHelper.isCallLaunchAction(action) ||
            WidgetContract.isWidgetAction(action) ||
            action == "com.ipdial.TEST_CALL" ||
            action == "com.ipdial.TEST_HANGUP"

    override fun onStart() {
        super.onStart()
        AppState.isMainActivityStarted = true
        if (isScheduledAlertPresentationActive()) {
            applyLockScreenFlags()
        }
        val newAction = lastNewIntentAction
        lastNewIntentAction = null
        val suppressReopen = com.ipdial.service.CallPresentationTracker.consumeSuppressMainReopen()
        val wasLeft = leftAppToBackground
        leftAppToBackground = false
        if (com.ipdial.service.CallPresentationPolicy.shouldIncrementReopenResetOnStart(
                leftAppToBackground = wasLeft,
                suppressMainReopen = suppressReopen,
                newIntentAction = newAction,
                isDeepLinkOrCallAction = isDeepLinkOrCallAction(newAction),
                isCallActive = isCallScreenVisible(currentLiveSession()),
                isScheduledAlertActive = isScheduledAlertPresentationActive(newAction)
            )
        ) {
            reopenTick.value += 1
        }
    }

    override fun onResume() {
        super.onResume()
        AppState.isMainActivityForeground = true
        AppState.currentActivityRef = java.lang.ref.WeakReference(this)
        vm.refreshSimAccounts()
        vm.refreshCallHistory()
        vm.refreshStaleOperatorSessionsOnResume()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            vm.syncContacts()
        }
        window.decorView.post {
            if (!isFinishing && !isDestroyed) {
                com.ipdial.service.SipService.checkRegistration(this)
            }
        }
        val session = currentLiveSession()
        updateVolumeControlStream(session, vm.audioDeviceMode.value)
        val hostedHere = isCallScreenVisible(session) &&
            com.ipdial.service.CallPresentationTracker.isCallHostedInMainActivity(session)
        when {
            isScheduledAlertPresentationActive() -> applyLockScreenFlags(turnScreenOn = true)
            hostedHere -> applyLockScreenFlags(turnScreenOn = false)
            else -> clearLockScreenFlags()
        }
        if (isCallScreenVisible(session) && session != null) {
            if (hostedHere) {
                com.ipdial.service.CallPresentationTracker.onCallUiForegrounded(session)
            } else {
                com.ipdial.service.IncomingCallPresentationHelper.launchCallActivityIfPolicyAllows(this, session)
            }
        }
    }

    override fun onPause() {
        super.onPause()
        AppState.isMainActivityForeground = false
        if (AppState.currentActivityRef?.get() === this) {
            AppState.currentActivityRef = null
        }
    }

    override fun onStop() {
        AppState.isMainActivityStarted = false
        super.onStop()
        val callUiBusy = AppState.isCallActivityForeground ||
            com.ipdial.service.CallPresentationTracker.isCallUiLaunching() ||
            com.ipdial.service.CallPresentationTracker.isOutgoingPreparationPending()
        if (com.ipdial.service.CallPresentationPolicy.shouldMarkMainLeftToBackground(
                isChangingConfigurations = isChangingConfigurations,
                isCallUiActiveOrLaunching = callUiBusy
            )
        ) {
            leftAppToBackground = true
            lastNewIntentAction = null
            com.ipdial.service.CallPresentationTracker.markUserMinimizedBeforeCallUi()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (CallVolumePolicy.isVolumeKey(event.keyCode)) {
            val primary = currentLiveSession()
            val candidates = listOf(
                com.ipdial.service.SipEngine.callSession.value,
                com.ipdial.service.sim.SimCallManager.callSession.value,
                com.ipdial.service.MockIncomingCallManager.callSession.value,
                vm.callSession.value
            )
            val ringerPlaying = com.ipdial.service.SipService.isRingerPlaying() ||
                com.ipdial.service.sim.SimCallManager.isRingerPlaying() ||
                com.ipdial.service.MockIncomingCallManager.isRingerPlaying() ||
                com.ipdial.data.scheduler.ScheduledCallAlertService.isRingerPlaying()
            val shouldSilence = CallVolumePolicy.shouldSilenceRingerOnVolumeKey(
                primarySession = primary,
                candidateSessions = candidates,
                isRingerPlaying = ringerPlaying
            )
            when (event.action) {
                android.view.KeyEvent.ACTION_DOWN -> {
                    if (shouldSilence) {
                        volumeSilenceConsumed = true
                        if (event.repeatCount == 0) {
                            com.ipdial.service.SipService.silenceRinger(this)
                            com.ipdial.service.sim.SimCallManager.silenceRinger(this)
                            com.ipdial.service.MockIncomingCallManager.silenceRinger()
                            com.ipdial.data.scheduler.ScheduledCallAlertService.silenceRinger()
                        }
                        return true
                    }
                }
                android.view.KeyEvent.ACTION_UP -> {
                    if (volumeSilenceConsumed || shouldSilence) {
                        volumeSilenceConsumed = false
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun isBluetoothScoActive(): Boolean =
        (getSystemService(AUDIO_SERVICE) as? AudioManager)?.isBluetoothScoOn == true

    fun updateVolumeControlStream(
        session: CallSession?,
        audioMode: AudioDeviceMode = vm.audioDeviceMode.value
    ) {
        volumeControlStream = CallVolumePolicy.resolveVolumeControlStream(
            session = session,
            audioDeviceMode = audioMode,
            isBluetoothScoOn = isBluetoothScoActive()
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        try {
            enableEdgeToEdge()
        } catch (e: Throwable) {
            // Devices whose framework is missing API 29+ WindowInsets$Type" /
            // Type.systemOverlays() (e.g. fake/upgraded Android images) throw a
            // NoSuchMethodError here and again on the first insets read. Fall back
            // to legacy decor-fits-system-windows so the app still renders.
            Log.e("MainActivity", "enableEdgeToEdge failed", e)
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, true)
        }
        super.onCreate(savedInstanceState)

        if (isScheduledAlertPresentationActive(intent?.action)) {
            applyLockScreenFlags()
        }

        startupPermissionFlowRan = savedInstanceState?.getBoolean(KEY_STARTUP_FLOW_RAN, false) ?: false
        val isCallOrAlertLaunch = isCallScreenVisible(currentLiveSession()) ||
            isScheduledAlertPresentationActive(intent?.action) ||
            intent?.action == Intent.ACTION_CALL ||
            intent?.action == WidgetContract.ACTION_WIDGET_CALL ||
            com.ipdial.service.IncomingCallPresentationHelper.isCallLaunchAction(intent?.action)

        handleIntent(intent)

        setContent {
            val vm: SipViewModel = viewModel()
            val themeMode by vm.themeMode.collectAsState()
            val fontMultiplier by vm.fontSizeMultiplier.collectAsState()

            val callSession by vm.callSession.collectAsState()
            val audioDeviceMode by vm.audioDeviceMode.collectAsState()
            val activeScheduledAlert by ScheduledCallAlertState.activeAlert.collectAsState()
            val localView = LocalView.current

            LaunchedEffect(callSession?.callId, callSession?.state, audioDeviceMode, activeScheduledAlert) {
                val activity = localView.context as? MainActivity
                activity?.updateVolumeControlStream(callSession, audioDeviceMode)
                val hostedHere = isCallScreenVisible(callSession) &&
                    com.ipdial.service.CallPresentationTracker.isCallHostedInMainActivity(callSession)
                when {
                    activeScheduledAlert != null -> activity?.applyLockScreenFlags(turnScreenOn = true)
                    hostedHere -> activity?.applyLockScreenFlags(turnScreenOn = false)
                    else -> activity?.clearLockScreenFlags()
                }
            }

            LaunchedEffect(themeMode, fontMultiplier) {
                AppState.cachedThemeMode = themeMode
                AppState.cachedFontMultiplier = fontMultiplier
            }

            IPDialTheme(
                themeMode = themeMode,
                fontMultiplier = fontMultiplier
            ) {
                IPDialApp(
                    reopenTrigger = reopenTick.value,
                    tabNavRequest = pendingTabNavRequest.value,
                    onTabNavHandled = { pendingTabNavRequest.value = null },
                    callOverlayShowTrigger = callOverlayShowTick.intValue,
                    initialCallOverlayDialpad = initialCallOverlayDialpad,
                    callOverlayDialpadTrigger = callOverlayDialpadTick.intValue
                )

                if (showBatteryDialog.value) {
                    AlertDialog(
                        onDismissRequest = { showBatteryDialog.value = false },
                        title = { Text("Battery Optimization") },
                        text = {
                            Text(
                                "DialDuo needs to run in the background to receive incoming calls. " +
                                "Battery optimization may prevent calls from reaching you.\n\n" +
                                "Please disable battery optimization for DialDuo to ensure reliable call reception."
                            )
                        },
                        confirmButton = {
                            Button(onClick = {
                                showBatteryDialog.value = false
                                try {
                                    val batteryIntent = Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                    val target = if (batteryIntent.resolveActivity(packageManager) != null) {
                                        batteryIntent
                                    } else {
                                        Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                            data = android.net.Uri.fromParts("package", packageName, null)
                                        }
                                    }
                                    startActivity(target)
                                } catch (_: Throwable) {}
                            }) {
                                Text("Open Settings")
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showBatteryDialog.value = false }) {
                                Text("Later")
                            }
                        }
                    )
                }
            }
        }

        // Defer startup permission/role prompts and service checks until after the first frame
        // renders so VRI SurfaceSyncGroup completes well under 1000ms without dialog contention.
        window.decorView.post {
            if (!isFinishing && !isDestroyed) {
                syncAlreadyGrantedStartupState()
                runStartupOnboardingIfNeeded(isCallOrAlertLaunch)
            }
        }
    }

    private fun runStartupOnboardingIfNeeded(isCallOrAlertLaunch: Boolean) {
        val defaultDialerIntent = com.ipdial.service.sim.DefaultDialerHelper.createRequestDefaultDialerIntent(
            this,
            allowSettingsFallback = false
        )
        when (
            com.ipdial.service.sim.DefaultDialerHelper.resolveStartupOnboardingStep(
                alreadyRanThisLaunch = startupPermissionFlowRan,
                isCallOrAlertLaunch = isCallOrAlertLaunch,
                isDefaultDialer = com.ipdial.service.sim.DefaultDialerHelper.isDefaultDialer(this),
                hasStartupPromptIntent = defaultDialerIntent != null
            )
        ) {
            com.ipdial.service.sim.DefaultDialerHelper.StartupOnboardingStep.ASK_DEFAULT_DIALER -> {
                startupPermissionFlowRan = true
                try {
                    val promptIntent = defaultDialerIntent
                    if (promptIntent != null) {
                        defaultDialerLauncher.launch(promptIntent)
                    } else {
                        requestRequiredPermissions()
                    }
                } catch (_: Throwable) {
                    requestRequiredPermissions()
                }
            }
            com.ipdial.service.sim.DefaultDialerHelper.StartupOnboardingStep.ASK_REQUIRED_PERMISSIONS -> {
                startupPermissionFlowRan = true
                requestRequiredPermissions()
            }
            com.ipdial.service.sim.DefaultDialerHelper.StartupOnboardingStep.SYNC_ONLY -> Unit
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        lastNewIntentAction = intent.action
        if (intent.action == Intent.ACTION_MAIN &&
            !isCallScreenVisible(currentLiveSession()) &&
            !isScheduledAlertPresentationActive(intent.action)
        ) {
            leftAppToBackground = false
            if (!com.ipdial.service.CallPresentationTracker.consumeSuppressMainReopen()) {
                reopenTick.value += 1
            }
        }
        if (com.ipdial.service.IncomingCallPresentationHelper.isCallLaunchAction(intent.action) ||
            isScheduledAlertPresentationActive(intent.action)
        ) {
            if (isScheduledAlertPresentationActive(intent.action)) {
                applyLockScreenFlags()
            }
        }
        handleIntent(intent)
    }

    private fun applyLockScreenFlags(turnScreenOn: Boolean = true) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(turnScreenOn)
        }
        @Suppress("DEPRECATION")
        val flagsToAdd = android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
            if (turnScreenOn) android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON else 0
        window.addFlags(flagsToAdd)
        if (!turnScreenOn) {
            @Suppress("DEPRECATION")
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
    }

    private fun clearLockScreenFlags() {
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setTurnScreenOn(false)
            setShowWhenLocked(false)
        }
        @Suppress("DEPRECATION")
        window.clearFlags(
            android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
            android.view.WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
        )
    }

    private fun handleIntent(intent: Intent?) {
        intent?.let { i ->
            if (i.action == "com.ipdial.TEST_CALL") {
                val num = i.getStringExtra("number")
                if (!num.isNullOrBlank()) {
                    vm.makeCall(num)
                }
            } else if (i.action == "com.ipdial.TEST_HANGUP") {
                vm.hangup()
            } else if (i.action == "com.ipdial.ACTION_INCOMING_CALL" || i.action == "com.ipdial.ACTION_SHOW_CALL") {
                val session = currentLiveSession()
                val showDialpadExtra = i.getBooleanExtra(
                    com.ipdial.service.CallPresentationPolicy.EXTRA_SHOW_DIALPAD,
                    false
                )
                if (isCallScreenVisible(session) && session != null) {
                    if (com.ipdial.service.CallPresentationTracker.isCallHostedInMainActivity(session)) {
                        callOverlayShowTick.intValue += 1
                        if (showDialpadExtra) {
                            initialCallOverlayDialpad = true
                            callOverlayDialpadTick.intValue += 1
                        }
                        if (i.action == "com.ipdial.ACTION_INCOMING_CALL") {
                            applyLockScreenFlags(turnScreenOn = true)
                        }
                    } else {
                        com.ipdial.service.IncomingCallPresentationHelper.launchCallActivity(
                            context = this,
                            callId = session.callId,
                            isIncomingRinging = i.action == "com.ipdial.ACTION_INCOMING_CALL",
                            showDialpad = showDialpadExtra
                        )
                    }
                }
            } else if (i.action == CallSchedulerManager.ACTION_SCHEDULED_CALL_ALERT) {
                val callId = i.getStringExtra(CallSchedulerManager.EXTRA_SCHEDULED_CALL_ID).orEmpty()
                val name = i.getStringExtra(CallSchedulerManager.EXTRA_SCHEDULED_CALL_NAME).orEmpty()
                val number = i.getStringExtra(CallSchedulerManager.EXTRA_SCHEDULED_CALL_NUMBER).orEmpty()
                val note = i.getStringExtra(CallSchedulerManager.EXTRA_SCHEDULED_CALL_NOTE).orEmpty()
                val lineId = i.getStringExtra(CallSchedulerManager.EXTRA_SCHEDULED_CALL_LINE_ID)?.takeIf { it.isNotBlank() }
                val lineLabel = i.getStringExtra(CallSchedulerManager.EXTRA_SCHEDULED_CALL_LINE_LABEL)?.takeIf { it.isNotBlank() }
                if (number.isNotBlank() && ScheduledCallAlertState.activeAlert.value?.id != callId) {
                    ScheduledCallAlertState.trigger(
                        ScheduledCall(
                            id = callId,
                            contactName = name,
                            phoneNumber = number,
                            scheduledAtMs = System.currentTimeMillis(),
                            note = note,
                            lineId = lineId,
                            lineLabel = lineLabel,
                            status = ScheduledCallStatus.TRIGGERED
                        )
                    )
                }
            } else if (i.action == Intent.ACTION_DIAL) {
                val data = i.data
                val dialNumber = if (data != null && (data.scheme == "tel" || data.scheme == "voicemail")) {
                    data.schemeSpecificPart.orEmpty()
                } else {
                    ""
                }
                if (dialNumber.isNotBlank()) {
                    vm.setDialString(androidx.compose.ui.text.input.TextFieldValue(
                        text = dialNumber,
                        selection = androidx.compose.ui.text.TextRange(dialNumber.length)
                    ))
                }
                if (i.getBooleanExtra(com.ipdial.service.EXTRA_FROM_MISSED_CALL_NOTIF, false)) {
                    val missedNum = i.getStringExtra(com.ipdial.service.EXTRA_MISSED_CALLER_NUMBER)
                        ?.takeIf { it.isNotBlank() } ?: dialNumber
                    if (missedNum.isNotBlank()) {
                        val appCtx = applicationContext
                        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                            com.ipdial.service.dismissMissedCallNotificationsForNumber(appCtx, missedNum)
                        }
                    }
                }
                requestTabNavigation(NavDest.Keypad.route)
            } else if (i.action == Intent.ACTION_CALL) {
                val data = i.data
                if (data != null && (data.scheme == "tel" || data.scheme == "voicemail")) {
                    val number = data.schemeSpecificPart
                    if (!number.isNullOrBlank()) {
                        vm.makeCall(number)
                    }
                }
                requestTabNavigation(NavDest.Keypad.route)
            } else if (i.action == Intent.ACTION_VIEW) {
                val data = i.data
                if (data != null && (data.scheme == "tel" || data.scheme == "voicemail")) {
                    val number = data.schemeSpecificPart
                    if (!number.isNullOrBlank()) {
                        vm.setDialString(androidx.compose.ui.text.input.TextFieldValue(
                            text = number,
                            selection = androidx.compose.ui.text.TextRange(number.length)
                        ))
                    }
                    requestTabNavigation(NavDest.Keypad.route)
                } else if (i.type == "vnd.android.cursor.dir/calls" || i.type == "vnd.android.cursor.item/calls") {
                    vm.refreshCallHistory()
                    requestTabNavigation(NavDest.Home.route)
                }
            } else if (i.action == Intent.ACTION_CALL_BUTTON) {
                val activeSession = currentLiveSession()
                if (isCallScreenVisible(activeSession) && activeSession != null) {
                    if (com.ipdial.service.CallPresentationTracker.isCallHostedInMainActivity(activeSession)) {
                        callOverlayShowTick.intValue += 1
                    } else {
                        com.ipdial.service.IncomingCallPresentationHelper.launchCallActivityIfPolicyAllows(
                            context = this,
                            session = activeSession
                        )
                    }
                } else {
                    if (vm.dialString.value.text.isBlank()) {
                        val lastNum = vm.lastDialedNumber.value
                        if (!lastNum.isNullOrBlank()) {
                            vm.prefillDialer(lastNum)
                        }
                    }
                    requestTabNavigation(NavDest.Keypad.route)
                }
            } else if (i.action == Intent.ACTION_PROCESS_TEXT) {
                val text = i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.trim()
                if (!text.isNullOrBlank()) {
                    vm.setDialString(androidx.compose.ui.text.input.TextFieldValue(
                        text = text,
                        selection = androidx.compose.ui.text.TextRange(text.length)
                    ))
                    requestTabNavigation(NavDest.Keypad.route)
                }
            } else if (i.action == WidgetContract.ACTION_WIDGET_CALL) {
                val number = i.getStringExtra(WidgetContract.EXTRA_WIDGET_CALL_NUMBER).orEmpty().trim()
                val name = i.getStringExtra(WidgetContract.EXTRA_WIDGET_CALL_NAME).orEmpty().trim()
                val lineId = i.getStringExtra(WidgetContract.EXTRA_WIDGET_CALL_LINE_ID).orEmpty().trim()
                val lineLabel = i.getStringExtra(WidgetContract.EXTRA_WIDGET_CALL_LINE_LABEL).orEmpty().trim()
                if (number.isNotBlank()) {
                    vm.placeWidgetCall(
                        number = number,
                        name = name,
                        preferredLineId = lineId,
                        preferredLabel = lineLabel
                    )
                }
                requestTabNavigation(NavDest.Home.route)
            } else if (i.action == WidgetContract.ACTION_WIDGET_OPEN_BALANCE) {
                requestTabNavigation(NavDest.Balance.route)
            } else if (i.action == WidgetContract.ACTION_WIDGET_OPEN_DIALPAD) {
                requestTabNavigation(NavDest.Keypad.route)
            } else if (i.action == WidgetContract.ACTION_WIDGET_OPEN_CONTACTS) {
                requestTabNavigation(NavDest.Contacts.route)
            } else if (i.action == WidgetContract.ACTION_WIDGET_OPEN_HOME) {
                vm.refreshCallHistory()
                requestTabNavigation(NavDest.Home.route)
            } else if (i.action == WidgetContract.ACTION_WIDGET_OPEN_SCHEDULER) {
                requestTabNavigation(NavDest.CallScheduler.route())
            } else if (i.action == com.ipdial.service.sms.SmsNotificationHelper.ACTION_OPEN_SMS_THREAD) {
                val threadId = i.getLongExtra(com.ipdial.service.sms.SmsNotificationHelper.EXTRA_THREAD_ID, -1L)
                val addr = i.getStringExtra(com.ipdial.service.sms.SmsNotificationHelper.EXTRA_ADDRESS).orEmpty()
                val name = i.getStringExtra(com.ipdial.service.sms.SmsNotificationHelper.EXTRA_DISPLAY_NAME).orEmpty()
                com.ipdial.service.sms.SmsNotificationHelper.cancelSmsNotification(
                    context = this,
                    threadId = threadId,
                    address = addr
                )
                if (addr.isNotBlank()) {
                    requestTabNavigation(NavDest.MessageThread.route(threadId, addr, name))
                } else {
                    requestTabNavigation(NavDest.Messages.route)
                }
            } else if ((i.action == Intent.ACTION_SENDTO || i.action == Intent.ACTION_VIEW || i.action == Intent.ACTION_SEND) &&
                i.data?.scheme in setOf("sms", "smsto", "mms", "mmsto")
            ) {
                val target = i.data?.schemeSpecificPart?.substringBefore('?')?.trim().orEmpty()
                if (target.isNotBlank()) {
                    requestTabNavigation(NavDest.MessageThread.route(-1L, target, target))
                } else {
                    requestTabNavigation(NavDest.Messages.route)
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_STARTUP_FLOW_RAN, startupPermissionFlowRan)
    }

    private fun syncAlreadyGrantedStartupState() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            vm.syncContacts()
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startSipServiceIfPermitted()
        }
    }

    private fun checkBatteryOptimizationsIfNeeded() {
        lifecycleScope.launch {
            val shown = vm.repo.batteryNoticeShown.first()
            if (!shown) {
                checkBatteryOptimizations()
            }
        }
    }

    private fun requestRequiredPermissions() {
        val required = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.READ_PHONE_NUMBERS,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.ANSWER_PHONE_CALLS,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.WRITE_CALL_LOG,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            required.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = required.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        syncAlreadyGrantedStartupState()
        if (missing.isNotEmpty()) {
            permissionsLauncher.launch(missing.toTypedArray())
        } else {
            checkBatteryOptimizationsIfNeeded()
        }
    }

    private fun startSipServiceIfPermitted() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            com.ipdial.service.SipService.start(this)
        } else {
            Log.w("MainActivity", "SIP service delayed until microphone permission is granted")
        }
    }

    private var showBatteryDialog = mutableStateOf(false)

    private fun checkBatteryOptimizations() {
        try {
            val pm = getSystemService(POWER_SERVICE) as? android.os.PowerManager
            if (pm != null && !pm.isIgnoringBatteryOptimizations(packageName)) {
                showBatteryDialog.value = true
            }
            lifecycleScope.launch {
                vm.setBatteryNoticeShown(true)
            }
        } catch (t: Throwable) {
            Log.w("MainActivity", "Battery optimization check skipped: ${t.message}")
        }
    }
}

sealed class NavDest(val route: String, val label: String, val icon: ImageVector) {
    object Home    : NavDest("home",    "Home",     Icons.Default.Home)
    object Keypad  : NavDest("keypad",  "Keypad",   Icons.Default.Dialpad)
    object Contacts: NavDest("contacts","Contacts", Icons.Default.Contacts)
    object Messages: NavDest("messages","Messages", Icons.Default.Sms)
    object MessageThread : NavDest(
        "message_thread?threadId={threadId}&address={address}&displayName={displayName}",
        "Message",
        Icons.Default.Sms
    ) {
        fun route(threadId: Long = -1L, address: String = "", displayName: String = ""): String =
            "message_thread?threadId=$threadId&address=${android.net.Uri.encode(address)}&displayName=${android.net.Uri.encode(displayName)}"
    }
    object Balance : NavDest("balance", "Balance",  Icons.Default.AccountBalanceWallet)
    object Settings: NavDest("settings","Settings", Icons.Default.Settings)
    object Accounts: NavDest("accounts","Accounts", Icons.Default.AccountBalance)
    object About   : NavDest("about",   "About",    Icons.Default.Info)
    object Recordings: NavDest("recordings", "Recordings", Icons.Default.Mic)
    object Logs    : NavDest("logs",    "Activity Log", Icons.AutoMirrored.Filled.List)
    object Privacy : NavDest("privacy",  "Privacy Policy", Icons.Default.PrivacyTip)
    object AudioCodecs : NavDest("audio_codecs", "Audio Codecs", Icons.Default.Audiotrack)
    object ThemeSettings : NavDest("theme_settings", "Theme", Icons.Default.Settings)
    object Backup : NavDest("backup", "Backup & Restore", Icons.Default.Folder)
    object CallScheduler : NavDest(
        "call_scheduler?name={name}&number={number}&lineId={lineId}&lineLabel={lineLabel}&openEditor={openEditor}",
        "Call Scheduler",
        Icons.Default.Schedule
    ) {
        fun route(
            name: String = "",
            number: String = "",
            lineId: String = "",
            lineLabel: String = "",
            openEditor: Boolean = false
        ): String =
            "call_scheduler?name=${android.net.Uri.encode(name)}&number=${android.net.Uri.encode(number)}&lineId=${android.net.Uri.encode(lineId)}&lineLabel=${android.net.Uri.encode(lineLabel)}&openEditor=$openEditor"
    }
    object IncomingCallStyle : NavDest("incoming_call_style", "Call Style", Icons.Default.Call)
    object DialpadStyle : NavDest("dialpad_style", "Dialpad Style", Icons.Default.Dialpad)
    object ServerInspector : NavDest("server_inspector", "Server Inspector", Icons.Default.NetworkCheck)
    object TrueName : NavDest("truename", "TrueName", Icons.Default.VerifiedUser)
    object CallStats : NavDest("call_stats?contactId={contactId}&number={number}&title={title}", "Call Statistics", Icons.Default.BarChart) {
        fun route(contactId: String = "", number: String = "", title: String = ""): String =
            "call_stats?contactId=${android.net.Uri.encode(contactId)}&number=${android.net.Uri.encode(number)}&title=${android.net.Uri.encode(title)}"
    }
    object ContactDetails : NavDest(
        "contact_details?contactId={contactId}&number={number}&displayName={displayName}",
        "Contact Details",
        Icons.Default.Person
    ) {
        fun route(
            contactId: String = "",
            number: String = "",
            displayName: String = ""
        ): String =
            "contact_details?contactId=${android.net.Uri.encode(contactId)}&number=${android.net.Uri.encode(number)}&displayName=${android.net.Uri.encode(displayName)}"
    }
    object OperatorLogin : NavDest(
        "operator_login?operator={operator}&msisdn={msisdn}",
        "Add SIM",
        Icons.Default.SimCard
    ) {
        fun route(operator: String = "", msisdn: String = ""): String =
            "operator_login?operator=${android.net.Uri.encode(operator)}&msisdn=${android.net.Uri.encode(msisdn)}"
    }
    object Widgets : NavDest("widgets", "Widgets", Icons.Default.Widgets)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IPDialApp(
    reopenTrigger: Int = 0,
    tabNavRequest: Pair<String, Int>? = null,
    onTabNavHandled: () -> Unit = {},
    callOverlayShowTrigger: Int = 0,
    initialCallOverlayDialpad: Boolean = false,
    callOverlayDialpadTrigger: Int = 0
) {
    val vm: SipViewModel = viewModel()
    val callSession by vm.callSession.collectAsState()
    val showFullIncomingScreen by vm.showFullIncomingScreen.collectAsState()
    val activeScheduledAlert by ScheduledCallAlertState.activeAlert.collectAsState()
    
    val navController = rememberNavController()
    val navBackStack by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStack?.destination?.route ?: NavDest.Home.route

    val messagesTabEnabled by vm.messagesTabEnabled.collectAsState()
    val unreadSmsCount by com.ipdial.data.sms.SmsRepository.unreadCount.collectAsState()
    val pagerPageCount = if (messagesTabEnabled) 5 else 4
    val pagerState = rememberPagerState(pageCount = { pagerPageCount })
    LaunchedEffect(messagesTabEnabled) {
        if (!messagesTabEnabled && pagerState.currentPage >= 4) {
            pagerState.scrollToPage(3)
        }
    }

    // Pager tab state is managed directly by swipe, FloatingPillNavBar, IPDialTopBar,
    // and explicit tab-navigation triggers below so popping back from sub-screens
    // (such as Add SIM / OperatorLoginScreen) keeps the user on their active tab.

    var showMenuBottomSheet by remember { mutableStateOf(false) }

    UpdateCheckDialog()

    val showAccountSelection by vm.showAccountSelectionDialog.collectAsState()
    val pendingCallNumber by vm.pendingCallNumber.collectAsState()
    val pendingCallName by vm.pendingCallName.collectAsState()
    val simLines by vm.simLines.collectAsState()
    val accounts by vm.accounts.collectAsState()
    val balances by vm.balances.collectAsState()
    val selectedLineId by vm.selectedAccountId.collectAsState()
    val ussdSession by vm.ussdDialog.collectAsState()
    val enabledAccounts = remember(accounts) {
        accounts.filter { it.isEnabled }
    }

    if (showAccountSelection && (enabledAccounts.isNotEmpty() || simLines.isNotEmpty())) {
        com.ipdial.ui.components.AccountSelectionDialog(
            pendingNumber = pendingCallNumber,
            pendingDisplayName = pendingCallName,
            simLines = simLines,
            enabledAccounts = enabledAccounts,
            balances = balances,
            selectedLineId = selectedLineId,
            onSimSelected = { vm.proceedWithSimCall(it) },
            onAccountSelected = { vm.proceedWithCallAfterAccountSelection(it) },
            onDismiss = { vm.dismissAccountSelection() }
        )
    }

    ussdSession?.let { session ->
        AlertDialog(
            onDismissRequest = { vm.dismissUssdDialog() },
            title = { Text("USSD · ${session.request}") },
            text = {
                Text(
                    session.error
                        ?: session.response?.takeIf { it.isNotBlank() }
                        ?: "Request sent. No response from the network."
                )
            },
            confirmButton = {
                TextButton(onClick = { vm.dismissUssdDialog() }) { Text("OK") }
            }
        )
    }

    // "Open dialpad at launch" — jump to the keypad the first time the setting resolves.
    val openDialpadAtLaunch by vm.openDialpadAtLaunch.collectAsState()
    var appliedLaunchTab by remember { mutableStateOf(false) }
    LaunchedEffect(openDialpadAtLaunch, currentRoute, tabNavRequest) {
        if (!appliedLaunchTab && tabNavRequest == null && openDialpadAtLaunch && currentRoute == NavDest.Home.route) {
            appliedLaunchTab = true
            if (pagerState.currentPage != 1) {
                pagerState.scrollToPage(1)
            }
        }
    }

    // Route system dialer/view/widget intents (tel:, voicemail:, CALL_BUTTON, call log shortcut, PROCESS_TEXT, widgets).
    LaunchedEffect(tabNavRequest) {
        val req = tabNavRequest ?: return@LaunchedEffect
        appliedLaunchTab = true
        showMenuBottomSheet = false
        val targetRoute = req.first
        val isPagerTab = targetRoute == NavDest.Home.route ||
            targetRoute == NavDest.Keypad.route ||
            targetRoute == NavDest.Contacts.route ||
            (targetRoute == NavDest.Messages.route && messagesTabEnabled) ||
            targetRoute == NavDest.Balance.route
        if (isPagerTab) {
            val targetPage = when (targetRoute) {
                NavDest.Keypad.route -> 1
                NavDest.Contacts.route -> 2
                NavDest.Messages.route -> 3
                NavDest.Balance.route -> if (messagesTabEnabled) 4 else 3
                else -> 0
            }
            if (currentRoute != targetRoute) {
                navController.navigate(targetRoute) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        inclusive = true
                    }
                    launchSingleTop = true
                }
            }
            if (pagerState.currentPage != targetPage) {
                pagerState.scrollToPage(targetPage)
            }
        } else {
            navController.navigate(targetRoute) {
                launchSingleTop = true
            }
        }
        onTabNavHandled()
    }

    // When reopened from background or launcher, return to the Home/History tab (or Keypad if configured),
    // unless the user is actively completing SIM login / OTP entry.
    LaunchedEffect(reopenTrigger) {
        if (reopenTrigger > 0 && tabNavRequest == null && !currentRoute.startsWith("operator_login")) {
            showMenuBottomSheet = false
            val targetRoute = if (openDialpadAtLaunch) NavDest.Keypad.route else NavDest.Home.route
            val targetPage = if (openDialpadAtLaunch) 1 else 0
            if (currentRoute != targetRoute) {
                navController.navigate(targetRoute) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        inclusive = true
                    }
                    launchSingleTop = true
                }
            }
            if (pagerState.currentPage != targetPage) {
                pagerState.scrollToPage(targetPage)
            }
        }
    }

    val isGlass = com.ipdial.ui.theme.LocalGlassMode.current != com.ipdial.ui.theme.GlassMode.None
    val context = androidx.compose.ui.platform.LocalContext.current
    val isHostedInMain = isCallScreenVisible(callSession) &&
        com.ipdial.service.CallPresentationTracker.isCallHostedInMainActivity(callSession)
    var inAppCallVisible by remember { mutableStateOf(false) }
    var lastHostedSession by remember { mutableStateOf<CallSession?>(null) }
    var lastOpenedCallId by remember { mutableIntStateOf(Int.MIN_VALUE) }

    LaunchedEffect(isHostedInMain, callSession?.callId) {
        val active = callSession
        if (isHostedInMain && active != null) {
            lastHostedSession = active
            if (lastOpenedCallId != active.callId) {
                lastOpenedCallId = active.callId
                showMenuBottomSheet = false
                inAppCallVisible = true
                com.ipdial.service.CallPresentationTracker.onCallUiForegrounded(active)
            }
        } else {
            inAppCallVisible = false
            if (active == null || active.state == CallState.DISCONNECTED || active.state == CallState.IDLE) {
                lastOpenedCallId = Int.MIN_VALUE
            }
        }
    }

    LaunchedEffect(inAppCallVisible, callSession?.state) {
        if (!inAppCallVisible &&
            (callSession == null || callSession?.state == CallState.DISCONNECTED || callSession?.state == CallState.IDLE)
        ) {
            kotlinx.coroutines.delay(220)
            lastHostedSession = null
        }
    }

    LaunchedEffect(callOverlayShowTrigger) {
        val active = callSession
        if (callOverlayShowTrigger > 0 && isHostedInMain && active != null) {
            lastHostedSession = active
            showMenuBottomSheet = false
            inAppCallVisible = true
            com.ipdial.service.CallPresentationTracker.onCallUiForegrounded(active)
        }
    }

    LaunchedEffect(callSession?.callId, callSession?.state) {
        val activeSession = callSession
        if (isCallScreenVisible(activeSession) && activeSession != null) {
            if (activeSession.direction == CallDirection.OUTGOING &&
                (AppState.isMainActivityActive || com.ipdial.service.CallPresentationTracker.isOutgoingPreparationPending())
            ) {
                com.ipdial.service.CallPresentationTracker.onCallStarted(
                    session = activeSession,
                    isMainActivityForeground = AppState.isMainActivityActive
                )
            }
            if (!com.ipdial.service.CallPresentationTracker.isOutgoingPreparationPending()) {
                com.ipdial.service.IncomingCallPresentationHelper.launchCallActivityIfPolicyAllows(
                    context = context,
                    session = activeSession
                )
            }
        }
    }

    val showingInAppOverlay = inAppCallVisible && isHostedInMain && callSession != null

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (showingInAppOverlay) {
                        Modifier.blur(if (isGlass) 28.dp else 18.dp, BlurredEdgeTreatment.Rectangle)
                    } else Modifier
                )
                .then(
                    if (showingInAppOverlay) {
                        Modifier.pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        }
                    } else Modifier
                )
        ) {
            AppScaffold(
                vm = vm,
                navController = navController,
                pagerState = pagerState,
                currentRoute = currentRoute,
                callSession = callSession,
                activeScheduledAlert = activeScheduledAlert,
                showFullIncomingScreen = showFullIncomingScreen,
                messagesTabEnabled = messagesTabEnabled,
                unreadSmsCount = unreadSmsCount,
                isMenuOpen = showMenuBottomSheet,
                onOpenMenu = { showMenuBottomSheet = true }
            )
        }

        if (showMenuBottomSheet && !showingInAppOverlay) {
            AppMenuBottomSheet(
                onDismissRequest = { showMenuBottomSheet = false },
                onNavigate = { route ->
                    navController.graph.let { graph ->
                        navController.navigate(route) {
                            popUpTo(graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                },
                vm = vm
            )
        }

        val pendingSimSelection by com.ipdial.service.sim.SimCallManager.pendingAccountSelection.collectAsState()
        val overlaySession = if (showingInAppOverlay) callSession else lastHostedSession
        val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
        val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
        val view = androidx.compose.ui.platform.LocalView.current

        LaunchedEffect(
            showingInAppOverlay,
            showAccountSelection,
            pendingSimSelection,
            callSession?.callId,
            callSession?.state
        ) {
            if (showingInAppOverlay || showAccountSelection || pendingSimSelection != null || isCallScreenVisible(callSession)) {
                com.ipdial.ui.screens.hideSoftKeyboard(context, view, focusManager, keyboardController)
            }
        }

        AnimatedVisibility(
            visible = showingInAppOverlay,
            enter = fadeIn(animationSpec = tween(durationMillis = 190)) +
                slideInVertically(
                    animationSpec = tween(durationMillis = 230),
                    initialOffsetY = { fullHeight -> fullHeight / 10 }
                ),
            exit = fadeOut(animationSpec = tween(durationMillis = 160)) +
                slideOutVertically(
                    animationSpec = tween(durationMillis = 190),
                    targetOffsetY = { fullHeight -> fullHeight / 10 }
                )
        ) {
            val active = overlaySession
            if (active != null) {
                BackHandler(enabled = showingInAppOverlay) {
                    inAppCallVisible = false
                }
                if (active.direction == CallDirection.INCOMING &&
                    (active.state == CallState.INCOMING || active.state == CallState.EARLY)
                ) {
                    IncomingCallScreen(
                        vm = vm,
                        session = active,
                        onDismiss = { inAppCallVisible = false }
                    )
                } else {
                    CallScreen(
                        vm = vm,
                        session = active,
                        initialShowDialpad = initialCallOverlayDialpad,
                        dialpadRequestTick = callOverlayDialpadTrigger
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
                onSimSelected = { sim -> com.ipdial.service.sim.SimCallManager.selectPhoneAccount(sim.handle) },
                onAccountSelected = {},
                onDismiss = { com.ipdial.service.sim.SimCallManager.cancelAccountSelection() }
            )
        }
    }
}

@Composable
fun UpdateCheckDialog() {
    var updateRelease by remember { mutableStateOf<com.ipdial.util.UpdateChecker.GitHubRelease?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current

    LaunchedEffect(Unit) {
        try {
            val currentVersion = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0"
            val release = com.ipdial.util.UpdateChecker.checkForUpdates(currentVersion)
            if (release == null) {
                com.ipdial.util.UpdateChecker.cleanupCachedUpdates(context)
            }
            updateRelease = release
        } catch (_: Exception) {}
    }

    updateRelease?.let { release ->
        com.ipdial.ui.components.AppUpdateDialog(
            release = release,
            onDismiss = { updateRelease = null }
        )
    }
}

@Composable
fun AppScaffold(
    vm: SipViewModel,
    navController: androidx.navigation.NavHostController,
    pagerState: PagerState,
    currentRoute: String,
    callSession: CallSession?,
    activeScheduledAlert: ScheduledCall?,
    showFullIncomingScreen: Boolean,
    messagesTabEnabled: Boolean = false,
    unreadSmsCount: Int = 0,
    isMenuOpen: Boolean = false,
    onOpenMenu: () -> Unit
) {
    val isGlass = com.ipdial.ui.theme.LocalGlassMode.current != com.ipdial.ui.theme.GlassMode.None

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isGlass) Color.Transparent else MaterialTheme.colorScheme.background)
    ) {
        AppMainContent(
            vm = vm,
            navController = navController,
            pagerState = pagerState,
            innerPadding = PaddingValues(0.dp),
            activeScheduledAlert = activeScheduledAlert,
            messagesTabEnabled = messagesTabEnabled,
            onOpenMenu = onOpenMenu
        )

        if (!isMenuOpen && activeScheduledAlert == null) {
            FloatingPillNavBar(
                navController = navController,
                pagerState = pagerState,
                currentRoute = currentRoute,
                callSession = callSession,
                showFullIncomingScreen = showFullIncomingScreen,
                messagesTabEnabled = messagesTabEnabled,
                unreadSmsCount = unreadSmsCount,
                onOpenMenu = onOpenMenu,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(2f)
            )
        }
    }
}

/**
 * True while ANY call screen is active (incoming call, outgoing dialing/ringing,
 * or connected call).
 */
private fun isCallScreenVisible(session: CallSession?): Boolean =
    session != null && session.state != CallState.DISCONNECTED && session.state != CallState.IDLE

@Composable
fun AppMainContent(
    vm: SipViewModel,
    navController: androidx.navigation.NavHostController,
    pagerState: PagerState,
    innerPadding: PaddingValues,
    activeScheduledAlert: ScheduledCall?,
    messagesTabEnabled: Boolean = false,
    onOpenMenu: () -> Unit
) {
    Box(modifier = Modifier.fillMaxSize()) {
        if (activeScheduledAlert != null) {
            ScheduledCallConfirmOverlay(
                vm = vm,
                call = activeScheduledAlert,
                onConfirmCall = { call -> vm.confirmScheduledCallAndDial(call) },
                onRejectCall = { call -> vm.dismissScheduledCallAlert(call.id) },
                onSnoozeCall = { call -> vm.snoozeScheduledCallAlert(call.id, 5) }
            )
        } else {
            // Keep AppNavHost permanently mounted so History/Dialpad/Contacts state
            // is never destroyed while a call overlay is shown.
            AppNavHost(vm, navController, pagerState, innerPadding, messagesTabEnabled, onOpenMenu)
        }
    }
}

@Composable
fun MainPagerScreen(
    vm: SipViewModel,
    navController: androidx.navigation.NavHostController,
    pagerState: PagerState,
    messagesTabEnabled: Boolean = false,
    onOpenMenu: () -> Unit
) {
    val accounts by vm.accounts.collectAsState()
    val coroutineScope = rememberCoroutineScope()

    Column(modifier = Modifier.fillMaxSize()) {
        com.ipdial.ui.components.IPDialTopBar(
            accounts = accounts,
            vm = vm,
            onAddAccount = { navController.navigate(NavDest.Accounts.route) },
            onBalanceClick = {
                coroutineScope.launch {
                    pagerState.animateScrollToPage(if (messagesTabEnabled) 4 else 3)
                }
            },
            onReverifySim = { operatorId, msisdn ->
                navController.navigate(NavDest.OperatorLogin.route(operatorId, msisdn))
            }
        )

        var prewarmAdjacentTabs by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(350)
            prewarmAdjacentTabs = true
        }

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f),
            beyondViewportPageCount = if (prewarmAdjacentTabs) 1 else 0
        ) { page ->
            when (page) {
                0 -> HomeScreen(
                    vm = vm, 
                    onOpenDrawer = onOpenMenu,
                    onNavigateToAccounts = { navController.navigate(NavDest.Accounts.route) },
                    onEditBeforeCall = { number ->
                        vm.prefillDialer(number)
                        coroutineScope.launch {
                            pagerState.animateScrollToPage(1)
                        }
                    },
                    onOpenContactDetails = { contactId, number, displayName ->
                        navController.navigate(
                            NavDest.ContactDetails.route(
                                contactId = contactId,
                                number = number,
                                displayName = displayName
                            )
                        )
                    },
                    onOpenStats = { contactId, number, title ->
                        navController.navigate(NavDest.CallStats.route(contactId, number, title))
                    },
                    onScheduleCall = { name, number, lineId, lineLabel ->
                        navController.navigate(
                            NavDest.CallScheduler.route(
                                name = name,
                                number = number,
                                lineId = lineId,
                                lineLabel = lineLabel,
                                openEditor = true
                            )
                        )
                    }
                )
                1 -> DialpadScreen(
                    vm = vm, 
                    onOpenDrawer = onOpenMenu,
                    onNavigateToAccounts = { navController.navigate(NavDest.Accounts.route) }
                )
                2 -> ContactsScreen(
                    vm = vm, 
                    onOpenDrawer = onOpenMenu,
                    onNavigateToAccounts = { navController.navigate(NavDest.Accounts.route) },
                    onOpenContactDetails = { contact ->
                        navController.navigate(NavDest.ContactDetails.route(contact.id))
                    },
                    onOpenInDialpad = { number ->
                        vm.prefillDialer(number)
                        coroutineScope.launch {
                            pagerState.animateScrollToPage(1)
                        }
                    },
                    onOpenContactStats = { contact ->
                        navController.navigate(
                            NavDest.CallStats.route(
                                contactId = contact.id,
                                number = contact.numbers.firstOrNull().orEmpty(),
                                title = "${contact.name} · Stats"
                            )
                        )
                    }
                )
                3 -> if (messagesTabEnabled) {
                    com.ipdial.ui.screens.messages.MessagesListScreen(
                        vm = vm,
                        onOpenThread = { threadId, address, displayName ->
                            navController.navigate(
                                NavDest.MessageThread.route(threadId, address, displayName)
                            )
                        }
                    )
                } else {
                    BalanceScreen(
                        vm = vm,
                        onOpenOperatorLogin = { operatorId, msisdn ->
                            navController.navigate(NavDest.OperatorLogin.route(operatorId, msisdn))
                        }
                    )
                }
                4 -> BalanceScreen(
                    vm = vm,
                    onOpenOperatorLogin = { operatorId, msisdn ->
                        navController.navigate(NavDest.OperatorLogin.route(operatorId, msisdn))
                    }
                )
            }
        }
    }
}

@Composable
fun AppNavHost(
    vm: SipViewModel,
    navController: androidx.navigation.NavHostController,
    pagerState: PagerState,
    innerPadding: PaddingValues,
    messagesTabEnabled: Boolean = false,
    onOpenMenu: () -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    NavHost(
        navController = navController,
        startDestination = NavDest.Home.route,
        modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)
    ) {
        composable(NavDest.Home.route) { 
            MainPagerScreen(vm, navController, pagerState, messagesTabEnabled, onOpenMenu)
        }
        composable(NavDest.Keypad.route) { 
            MainPagerScreen(vm, navController, pagerState, messagesTabEnabled, onOpenMenu)
        }
        composable(NavDest.Contacts.route) { 
            MainPagerScreen(vm, navController, pagerState, messagesTabEnabled, onOpenMenu)
        }
        composable(NavDest.Messages.route) {
            MainPagerScreen(vm, navController, pagerState, messagesTabEnabled, onOpenMenu)
        }
        composable(NavDest.Balance.route) {
            MainPagerScreen(vm, navController, pagerState, messagesTabEnabled, onOpenMenu)
        }
        composable(
            route = NavDest.MessageThread.route,
            arguments = listOf(
                navArgument("threadId") { type = NavType.LongType; defaultValue = -1L },
                navArgument("address") { type = NavType.StringType; defaultValue = "" },
                navArgument("displayName") { type = NavType.StringType; defaultValue = "" }
            )
        ) { backStackEntry ->
            val threadId = backStackEntry.arguments?.getLong("threadId") ?: -1L
            val address = android.net.Uri.decode(backStackEntry.arguments?.getString("address").orEmpty())
            val displayName = android.net.Uri.decode(backStackEntry.arguments?.getString("displayName").orEmpty())
            com.ipdial.ui.screens.messages.MessageThreadScreen(
                vm = vm,
                initialThreadId = threadId,
                address = address,
                initialDisplayName = displayName,
                onBack = { navController.popBackStack() }
            )
        }
        composable(NavDest.Settings.route) { 
            SettingsScreen(
                vm = vm, 
                onBack = { navController.popBackStack() },
                onOpenDrawer = onOpenMenu,
                onNavigateToLogs = { navController.navigate(NavDest.Logs.route) },
                onNavigateToCodecs = { navController.navigate(NavDest.AudioCodecs.route) },
                onNavigateToTheme = { navController.navigate(NavDest.ThemeSettings.route) },
                onNavigateToDialpadStyle = { navController.navigate(NavDest.DialpadStyle.route) },
                onNavigateToIncomingCallStyle = { navController.navigate(NavDest.IncomingCallStyle.route) },
                onNavigateToPrivacy = { navController.navigate(NavDest.Privacy.route) },
                onNavigateToAbout = { navController.navigate(NavDest.About.route) },
                onNavigateToServerInspector = { navController.navigate(NavDest.ServerInspector.route) },
                onNavigateToBackup = { navController.navigate(NavDest.Backup.route) },
                onNavigateToTrueName = { navController.navigate(NavDest.TrueName.route) },
                onNavigateToWidgets = { navController.navigate(NavDest.Widgets.route) }
            ) 
        }
        composable(NavDest.Widgets.route) {
            WidgetsScreen(
                vm = vm,
                onBack = { navController.popBackStack() }
            )
        }
        composable(NavDest.TrueName.route) {
            TrueNameScreen(
                vm = vm,
                onBack = { navController.popBackStack() }
            )
        }
        composable(NavDest.Backup.route) {
            BackupScreen(
                vm = vm,
                onBack = { navController.popBackStack() }
            )
        }
        composable(
            route = NavDest.CallScheduler.route,
            arguments = listOf(
                navArgument("name") { type = NavType.StringType; defaultValue = "" },
                navArgument("number") { type = NavType.StringType; defaultValue = "" },
                navArgument("lineId") { type = NavType.StringType; defaultValue = "" },
                navArgument("lineLabel") { type = NavType.StringType; defaultValue = "" },
                navArgument("openEditor") { type = NavType.BoolType; defaultValue = false }
            )
        ) { backStackEntry ->
            val name = android.net.Uri.decode(backStackEntry.arguments?.getString("name").orEmpty())
            val number = android.net.Uri.decode(backStackEntry.arguments?.getString("number").orEmpty())
            val lineId = android.net.Uri.decode(backStackEntry.arguments?.getString("lineId").orEmpty())
            val lineLabel = android.net.Uri.decode(backStackEntry.arguments?.getString("lineLabel").orEmpty())
            val openEditor = backStackEntry.arguments?.getBoolean("openEditor") ?: false
            CallSchedulerScreen(
                vm = vm,
                onBack = { navController.popBackStack() },
                initialPrefillName = name,
                initialPrefillNumber = number,
                initialPrefillLineId = lineId,
                initialPrefillLineLabel = lineLabel,
                autoOpenEditor = openEditor
            )
        }
        composable(NavDest.ThemeSettings.route) {
            ThemeSettingsScreen(
                vm = vm,
                onOpenDrawer = onOpenMenu,
                onBack = { navController.popBackStack() }
            )
        }
        composable(NavDest.IncomingCallStyle.route) {
            IncomingCallSettingsScreen(
                vm = vm,
                onBack = { navController.popBackStack() }
            )
        }
        composable(NavDest.AudioCodecs.route) {
            AudioCodecScreen(
                vm = vm,
                onBack = { navController.popBackStack() },
                onOpenDrawer = onOpenMenu
            )
        }
        composable(NavDest.Accounts.route) { 
            AccountsScreen(
                vm = vm,
                onBack = { navController.popBackStack() },
                onOpenDrawer = onOpenMenu
            ) 
        }
        composable(NavDest.Recordings.route) {
            RecordingsScreen(
                vm = vm,
                onBack = { navController.popBackStack() },
                onOpenDrawer = onOpenMenu
            )
        }
        composable(NavDest.Logs.route) {
            ActivityLogScreen(
                vm = vm,
                onBack = { navController.popBackStack() },
                onOpenDrawer = onOpenMenu
            )
        }
        composable(NavDest.DialpadStyle.route) {
            DialpadStyleScreen(
                vm = vm,
                onBack = { navController.popBackStack() },
                onOpenDrawer = onOpenMenu
            )
        }
        composable(NavDest.About.route) { 
            AboutScreen(
                vm = vm,
                onBack = { navController.popBackStack() },
                onOpenDrawer = onOpenMenu
            )
        }
        composable(NavDest.Privacy.route) {
            PrivacyPolicyScreen(
                vm = vm,
                onBack = { navController.popBackStack() },
                onOpenDrawer = onOpenMenu
            )
        }
        composable(NavDest.ServerInspector.route) {
            ServerInspectorScreen(
                vm = vm,
                onBack = { navController.popBackStack() }
            )
        }
        composable(
            route = NavDest.CallStats.route,
            arguments = listOf(
                navArgument("contactId") { type = NavType.StringType; defaultValue = "" },
                navArgument("number") { type = NavType.StringType; defaultValue = "" },
                navArgument("title") { type = NavType.StringType; defaultValue = "" }
            )
        ) { backStackEntry ->
            val contactId = android.net.Uri.decode(backStackEntry.arguments?.getString("contactId").orEmpty())
            val number = android.net.Uri.decode(backStackEntry.arguments?.getString("number").orEmpty())
            val title = android.net.Uri.decode(backStackEntry.arguments?.getString("title").orEmpty())
            CallStatsScreen(
                vm = vm,
                contactId = contactId,
                targetNumber = number,
                customTitle = title,
                onBack = { navController.popBackStack() },
                onOpenContactDetails = { contactId, number, displayName ->
                    navController.navigate(
                        NavDest.ContactDetails.route(
                            contactId = contactId,
                            number = number,
                            displayName = displayName
                        )
                    )
                }
            )
        }
        composable(
            route = NavDest.ContactDetails.route,
            arguments = listOf(
                navArgument("contactId") { type = NavType.StringType; defaultValue = "" },
                navArgument("number") { type = NavType.StringType; defaultValue = "" },
                navArgument("displayName") { type = NavType.StringType; defaultValue = "" }
            )
        ) { backStackEntry ->
            val contactId = android.net.Uri.decode(
                backStackEntry.arguments?.getString("contactId").orEmpty()
            )
            val number = android.net.Uri.decode(
                backStackEntry.arguments?.getString("number").orEmpty()
            )
            val displayName = android.net.Uri.decode(
                backStackEntry.arguments?.getString("displayName").orEmpty()
            )
            ContactDetailsScreen(
                contactId = contactId,
                unknownNumber = number,
                unknownDisplayName = displayName,
                vm = vm,
                onBack = { navController.popBackStack() },
                onOpenInDialpad = { dialNumber ->
                    vm.prefillDialer(dialNumber)
                    navController.popBackStack(
                        route = navController.graph.findStartDestination().route ?: NavDest.Home.route,
                        inclusive = false
                    )
                    coroutineScope.launch {
                        pagerState.scrollToPage(1)
                    }
                },
                onOpenStats = { statsContactId, statsNumber, statsTitle ->
                    navController.navigate(
                        NavDest.CallStats.route(
                            contactId = statsContactId,
                            number = statsNumber,
                            title = statsTitle
                        )
                    )
                }
            )
        }
        composable(
            route = NavDest.OperatorLogin.route,
            arguments = listOf(
                navArgument("operator") { type = NavType.StringType; defaultValue = "" },
                navArgument("msisdn") { type = NavType.StringType; defaultValue = "" }
            )
        ) { backStackEntry ->
            val operator = android.net.Uri.decode(
                backStackEntry.arguments?.getString("operator").orEmpty()
            )
            val msisdn = android.net.Uri.decode(
                backStackEntry.arguments?.getString("msisdn").orEmpty()
            )
            OperatorLoginScreen(
                vm = vm,
                initialOperatorId = operator,
                initialMsisdn = msisdn,
                onBack = { navController.popBackStack() }
            )
        }
    }
}



