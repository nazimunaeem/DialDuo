package com.ipdial.ui.screens

import android.app.Activity
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.ipdial.R
import com.ipdial.data.model.*
import com.ipdial.ui.components.ConfirmDeleteDialog
import com.ipdial.ui.components.IPDialTopBar
import com.ipdial.ui.SipViewModel
import com.ipdial.ui.theme.LocalGlassMode
import com.ipdial.ui.theme.glass
import com.ipdial.util.AppShareHelper
import com.ipdial.util.UpdateChecker
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.roundToInt

val fontSizeOptions = listOf(
    "Small" to 0.85f,
    "Normal" to 1.0f,
    "Large" to 1.15f,
    "Extra Large" to 1.3f
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    vm: SipViewModel,
    onBack: () -> Unit = {},
    onOpenDrawer: (() -> Unit)? = null,
    onNavigateToLogs: () -> Unit,
    onNavigateToCodecs: () -> Unit,
    onNavigateToTheme: () -> Unit = {},
    onNavigateToDialpadStyle: () -> Unit = {},
    onNavigateToIncomingCallStyle: () -> Unit = {},
    onNavigateToPrivacy: () -> Unit = {},
    onNavigateToAbout: () -> Unit = {},
    onNavigateToServerInspector: () -> Unit = {},
    onNavigateToBackup: () -> Unit = {},
    onNavigateToTrueName: () -> Unit = {},
    onNavigateToWidgets: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val accounts by vm.accounts.collectAsState()
    val globalRingtone by vm.globalRingtone.collectAsState()
    val activeAccount by vm.activeAccount.collectAsState()
    val fontSizeMultiplier by vm.fontSizeMultiplier.collectAsState()
    val appIconAlias by vm.appIconAlias.collectAsState()
    val keypadDesign by vm.keypadDesign.collectAsState()

    var isDefaultDialer by remember {
        mutableStateOf(com.ipdial.service.sim.DefaultDialerHelper.isDefaultDialer(context))
    }
    var canUseFullScreenIntent by remember {
        mutableStateOf(com.ipdial.service.IncomingCallPresentationHelper.canUseFullScreenIntent(context))
    }
    var isBatteryUnrestricted by remember {
        val pm = context.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager
        mutableStateOf(
            try { pm?.isIgnoringBatteryOptimizations(context.packageName) == true } catch (_: Throwable) { true }
        )
    }
    var canScheduleExactKeepAlive by remember {
        mutableStateOf(com.ipdial.service.SipKeepAliveScheduler.canScheduleExactAlarms(context))
    }
    val defaultDialerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        isDefaultDialer = com.ipdial.service.sim.DefaultDialerHelper.isDefaultDialer(context)
        canUseFullScreenIntent = com.ipdial.service.IncomingCallPresentationHelper.canUseFullScreenIntent(context)
        vm.refreshSimAccounts()
    }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                isDefaultDialer = com.ipdial.service.sim.DefaultDialerHelper.isDefaultDialer(context)
                canUseFullScreenIntent = com.ipdial.service.IncomingCallPresentationHelper.canUseFullScreenIntent(context)
                val pm = context.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager
                isBatteryUnrestricted = try {
                    pm?.isIgnoringBatteryOptimizations(context.packageName) == true
                } catch (_: Throwable) { true }
                canScheduleExactKeepAlive = com.ipdial.service.SipKeepAliveScheduler.canScheduleExactAlarms(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var showRestartDialog by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    var showClearHistoryDialog by remember { mutableStateOf(false) }
    var showCallAudioInfo by remember { mutableStateOf(false) }
    var showNatDialog by remember { mutableStateOf(false) }

    // Global NAT traversal (TURN relay) — universal, applies to ALL accounts.
    val turnServer by vm.turnServer.collectAsState()
    val turnUsername by vm.turnUsername.collectAsState()
    val turnPassword by vm.turnPassword.collectAsState()
    val turnTransport by vm.turnTransport.collectAsState()

    if (showCallAudioInfo) {
        CallAudioQualityDialog(
            ecEnabled = vm.globalEcEnabled.collectAsState().value,
            nsEnabled = vm.globalNsEnabled.collectAsState().value,
            agcEnabled = vm.globalAgcEnabled.collectAsState().value,
            onEcChange = { vm.setGlobalEcEnabled(context, it) },
            onNsChange = { vm.setGlobalNsEnabled(context, it) },
            onAgcChange = { vm.setGlobalAgcEnabled(context, it) },
            onDismiss = { showCallAudioInfo = false }
        )
    }
    if (showRestartDialog) {
        AlertDialog(
            onDismissRequest = { showRestartDialog = false },
            title = { Text("Restart Required") },
            text = { Text("The app icon has been updated. Please restart the app or check your home screen after a few seconds to see the change.") },
            confirmButton = {
                TextButton(onClick = {
                    showRestartDialog = false
                    val pm = context.packageManager
                    val intent = pm.getLaunchIntentForPackage(context.packageName)
                    if (intent != null) {
                        val pendingIntent = PendingIntent.getActivity(
                            context, 0, intent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        val am = context.getSystemService(Activity.ALARM_SERVICE) as AlarmManager
                        am.set(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 500, pendingIntent)
                    }
                    (context as? Activity)?.finishAffinity()
                }) { Text("OK") }
            }
        )
    }
    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Reset Settings") },
            text = { Text("Reset theme, font size, ringtone, and display preferences to defaults? Accounts and call history are preserved.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        vm.repo.resetSettings()
                        android.widget.Toast.makeText(context, "Settings reset to defaults", android.widget.Toast.LENGTH_SHORT).show()
                    }
                    showResetDialog = false
                }) { Text("Reset") }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) { Text("Cancel") }
            }
        )
    }
    if (showClearHistoryDialog) {
        ConfirmDeleteDialog(
            title = "Clear Call History?",
            message = "Remove all locally saved call history entries? This cannot be undone.",
            confirmLabel = "Clear All",
            confirmTestTag = "confirm_clear_history_button",
            dismissTestTag = "cancel_clear_history_button",
            onConfirm = {
                showClearHistoryDialog = false
                scope.launch {
                    vm.clearCallHistory()
                    android.widget.Toast.makeText(context, "Call history cleared", android.widget.Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { showClearHistoryDialog = false }
        )
    }
    if (showNatDialog) {
        NatTraversalDialog(
            turnServer = turnServer,
            turnUsername = turnUsername,
            turnPassword = turnPassword,
            turnTransport = turnTransport,
            onServerChange = { vm.setTurnServer(it) },
            onUsernameChange = { vm.setTurnUsername(it) },
            onPasswordChange = { vm.setTurnPassword(it) },
            onTransportChange = { vm.setTurnTransport(it) },
            onDismiss = { showNatDialog = false }
        )
    }

    val ringtonePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, android.net.Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                result.data?.getParcelableExtra<android.net.Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
            scope.launch {
                vm.repo.setGlobalRingtone(uri?.toString() ?: "silent")
                withContext(kotlinx.coroutines.Dispatchers.Main) {
                    val label = if (uri == null) "Silent" else "Ringtone updated"
                    android.widget.Toast.makeText(context, label, android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // Export / import the full call history (app + device log) as JSON.
    val exportHistoryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val count = withContext(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    val entries = vm.callLog.value
                    val array = org.json.JSONArray()
                    entries.forEach { entry ->
                        array.put(org.json.JSONObject().apply {
                            put("id", entry.id)
                            put("accountId", entry.accountId)
                            put("remoteUri", entry.remoteUri)
                            put("remoteDisplayName", entry.remoteDisplayName)
                            put("direction", entry.direction.name)
                            put("missed", entry.missed)
                            put("timestampMs", entry.timestampMs)
                            put("durationSeconds", entry.durationSeconds)
                            put("transport", entry.transport.name)
                            put("lineLabel", entry.lineLabel)
                            put("isHdAudio", entry.isHdAudio)
                        })
                    }
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(array.toString(2).toByteArray())
                    }
                    entries.size
                } catch (e: Exception) {
                    -1
                }
            }
            android.widget.Toast.makeText(
                context,
                if (count >= 0) "Exported $count call(s)" else "Export failed",
                android.widget.Toast.LENGTH_SHORT
            ).show()
        }
    }

    val importHistoryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val count = withContext(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    val text = context.contentResolver.openInputStream(uri)
                        ?.bufferedReader()
                        ?.use { it.readText() }
                        .orEmpty()
                    val array = org.json.JSONArray(text)
                    val entries = ArrayList<CallLogEntry>(array.length())
                    for (i in 0 until array.length()) {
                        val obj = array.optJSONObject(i) ?: continue
                        entries.add(
                            CallLogEntry(
                                id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                                accountId = obj.optString("accountId"),
                                remoteUri = obj.optString("remoteUri"),
                                remoteDisplayName = obj.optString("remoteDisplayName"),
                                direction = runCatching {
                                    CallDirection.valueOf(obj.optString("direction"))
                                }.getOrDefault(CallDirection.OUTGOING),
                                missed = obj.optBoolean("missed", false),
                                timestampMs = obj.optLong("timestampMs", System.currentTimeMillis()),
                                durationSeconds = obj.optLong("durationSeconds", 0L),
                                transport = runCatching {
                                    CallTransport.valueOf(obj.optString("transport"))
                                }.getOrDefault(CallTransport.SIP),
                                lineLabel = obj.optString("lineLabel"),
                                isHdAudio = obj.optBoolean("isHdAudio", false),
                            )
                        )
                    }
                    vm.importCallLog(entries)
                    entries.size
                } catch (e: Exception) {
                    -1
                }
            }
            android.widget.Toast.makeText(
                context,
                if (count >= 0) "Imported $count call(s)" else "Import failed — invalid file",
                android.widget.Toast.LENGTH_SHORT
            ).show()
        }
    }

    val currentVersion = remember { UpdateChecker.getCurrentVersionName(context) }

    var checkingUpdate by remember { mutableStateOf(false) }
    var updateRelease by remember { mutableStateOf<UpdateChecker.GitHubRelease?>(null) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var showFontSizeDialog by remember { mutableStateOf(false) }
    var showAppIconDialog by remember { mutableStateOf(false) }

    if (showFontSizeDialog) {
        AlertDialog(
            onDismissRequest = { showFontSizeDialog = false },
            title = { Text("Select Font Size") },
            text = {
                Column {
                    fontSizeOptions.forEach { (label, multiplier) ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                vm.setFontSize(context, multiplier)
                                showFontSizeDialog = false
                            }.padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = fontSizeMultiplier == multiplier, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(label)
                        }
                    }
                }
            },
            confirmButton = {}
        )
    }

    if (showAppIconDialog) {
        AlertDialog(
            onDismissRequest = { showAppIconDialog = false },
            title = { Text("Choose App Icon") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    val icons = listOf(
                        "Default" to R.drawable.dialduo_icon_fg,
                        "Green" to R.drawable.ic_phone_green,
                        "Blue" to R.drawable.ic_phone_blue,
                        "Red" to R.drawable.ic_phone_red
                    )

                    icons.chunked(2).forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            row.forEach { (alias, resId) ->
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (appIconAlias == alias) MaterialTheme.colorScheme.primaryContainer
                                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                                        )
                                        .clickable {
                                            vm.setAppIcon(context, alias)
                                            com.ipdial.util.AppIconHelper.setAppIcon(context, alias)
                                            showAppIconDialog = false
                                            showRestartDialog = true
                                        }
                                        .padding(12.dp)
                                ) {
                                    androidx.compose.foundation.Image(
                                        painter = androidx.compose.ui.res.painterResource(resId),
                                        contentDescription = alias,
                                        modifier = Modifier
                                            .size(64.dp)
                                            .clip(RoundedCornerShape(16.dp))
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = alias,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (appIconAlias == alias) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                            }
                            if (row.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            },
            confirmButton = {}
        )
    }

    if (showUpdateDialog) {
        updateRelease?.let { release ->
            com.ipdial.ui.components.AppUpdateDialog(
                release = release,
                onDismiss = { showUpdateDialog = false }
            )
        }
    }

    Scaffold(
        topBar = {
            IPDialTopBar(accounts = accounts, vm = vm, title = "All Settings", onBack = onBack)
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 760.dp)
                    .align(Alignment.TopCenter),
                contentPadding = PaddingValues(bottom = 80.dp)
            ) {
            item {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    TelegramSupportCard()
                }
            }

            // ── Accounts & Lines ──
            stickyHeader { SettingsSection("Accounts & Lines") }
            item {
                SettingsRow(
                    icon = Icons.Default.PhoneAndroid,
                    title = "Set Default Dialer",
                    subtitle = if (isDefaultDialer) {
                        "Default dialer active — handles SIM & SIP call screens"
                    } else {
                        "Tap to set DialDuo as your default phone app"
                    },
                    trailing = {
                        if (isDefaultDialer) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Active",
                                tint = Color(0xFF2E7D32)
                            )
                        }
                    },
                    onClick = {
                        val intent = com.ipdial.service.sim.DefaultDialerHelper.createRequestDefaultDialerIntent(context)
                        if (intent != null) {
                            try {
                                defaultDialerLauncher.launch(intent)
                            } catch (_: Exception) {
                                android.widget.Toast.makeText(
                                    context,
                                    "Could not open Default Phone App settings",
                                    android.widget.Toast.LENGTH_SHORT
                                ).show()
                            }
                        } else {
                            android.widget.Toast.makeText(
                                context,
                                if (isDefaultDialer) "DialDuo is already your Default Phone App" else "Default dialer prompt unavailable",
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                )
            }

            // ── Dialpad ──
            stickyHeader { SettingsSection("Dialpad") }
            item {
                SettingsRow(
                    icon = Icons.Default.GridOn,
                    title = "Keypad Design",
                    subtitle = when (keypadDesign) {
                        KeypadDesign.Rounded -> "Fully Rounded"
                        KeypadDesign.Ring -> "Ring (Rotary)"
                        KeypadDesign.Grid -> "Grid"
                        KeypadDesign.OneHandLeft -> "One Hand — Left"
                        KeypadDesign.OneHandRight -> "One Hand — Right"
                    },
                    trailing = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = { onNavigateToDialpadStyle() }
                )
            }

            item {
                val customSheetTransparency by vm.dialpadSheetTransparency.collectAsState()
                val isGlass = LocalGlassMode.current != com.ipdial.ui.theme.GlassMode.None
                val sheetTransparency = resolveDialpadSheetTransparency(customSheetTransparency, isGlass)
                DialpadSheetTransparencySettingItem(
                    transparency = sheetTransparency,
                    isCustomized = customSheetTransparency != null,
                    isGlass = isGlass,
                    onPreviewChange = { vm.previewDialpadSheetTransparency(it) },
                    onCommitChange = { vm.setDialpadSheetTransparency(sheetTransparency) },
                    onReset = { vm.setDialpadSheetTransparency(null) }
                )
            }

            item {
                val dialpadVibrate by vm.dialpadVibrate.collectAsState()
                SettingsRow(
                    icon = Icons.Default.Vibration,
                    title = "Vibrate on Keypress",
                    subtitle = "Haptic feedback while dialing",
                    trailing = {
                        Switch(
                            checked = dialpadVibrate,
                            onCheckedChange = { vm.setDialpadVibrate(it) }
                        )
                    },
                    onClick = { vm.setDialpadVibrate(!dialpadVibrate) }
                )
            }

            item {
                val dialpadBeep by vm.dialpadBeep.collectAsState()
                SettingsRow(
                    icon = Icons.Default.VolumeUp,
                    title = "Dialpad Beeps",
                    subtitle = "Play a DTMF tone for each key press",
                    trailing = {
                        Switch(
                            checked = dialpadBeep,
                            onCheckedChange = { vm.setDialpadBeep(it) }
                        )
                    },
                    onClick = { vm.setDialpadBeep(!dialpadBeep) }
                )
            }

            item {
                val openDialpadAtLaunch by vm.openDialpadAtLaunch.collectAsState()
                SettingsRow(
                    icon = Icons.Default.Dialpad,
                    title = "Open Dialpad at Launch",
                    subtitle = "Start on the keypad instead of recents",
                    trailing = {
                        Switch(
                            checked = openDialpadAtLaunch,
                            onCheckedChange = { vm.setOpenDialpadAtLaunch(it) }
                        )
                    },
                    onClick = { vm.setOpenDialpadAtLaunch(!openDialpadAtLaunch) }
                )
            }

            // ── Calls ──
            stickyHeader { SettingsSection("Calls") }
            item {
                val trueNameSession by vm.trueNameSession.collectAsState()
                val trueNameEntries by vm.trueNameEntries.collectAsState()
                SettingsRow(
                    icon = Icons.Default.VerifiedUser,
                    title = "TrueName Caller ID",
                    subtitle = if (trueNameSession.isLoggedIn) {
                        val autoLabel = if (trueNameSession.autoLookupEnabled) "Auto-lookup ON" else "Manual only"
                        "Connected • $autoLabel • ${trueNameEntries.size} stored"
                    } else {
                        "OTP sign-in, custom lookup & offline cache"
                    },
                    onClick = onNavigateToTrueName
                )
            }
            item {
                if (isDefaultDialer) {
                    SettingsRow(
                        icon = Icons.Default.PhoneInTalk,
                        title = "Phone Call Settings",
                        subtitle = "SIM, VoLTE, call forwarding & carrier options",
                        onClick = {
                            try {
                                context.startActivity(
                                    Intent(android.telecom.TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS)
                                )
                            } catch (_: Exception) {
                                try {
                                    context.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
                                } catch (_: Exception) {
                                    android.widget.Toast.makeText(
                                        context,
                                        "Call settings unavailable on this device",
                                        android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        }
                    )
                }
            }
            item {
                val ringtoneLabel = when {
                    globalRingtone == null -> "Default"
                    globalRingtone == "silent" -> "Silent"
                    else -> {
                        try {
                            globalRingtone?.let { uri ->
                                RingtoneManager.getRingtone(context, Uri.parse(uri))?.getTitle(context)
                            } ?: "Default"
                        } catch (_: Exception) { "Default" }
                    }
                }

                SettingsRow(
                    icon = Icons.Default.NotificationsActive,
                    title = "Ringtone",
                    subtitle = ringtoneLabel,
                    onClick = {
                        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_RINGTONE)
                            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Select Ringtone")
                            if (!globalRingtone.isNullOrBlank() && globalRingtone != "silent") {
                                putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(globalRingtone))
                            }
                            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                        }
                        ringtonePickerLauncher.launch(intent)
                    }
                )
            }

            item {
                val globalVibrate by vm.globalVibrate.collectAsState()
                SettingsRow(
                    icon = Icons.Default.Vibration,
                    title = "Vibrate on Ring",
                    subtitle = "Vibrate when receiving incoming calls",
                    trailing = { Switch(checked = globalVibrate, onCheckedChange = { vm.setGlobalVibrate(it) }) },
                    onClick = { vm.setGlobalVibrate(!globalVibrate) }
                )
            }

            item {
                SettingsRow(
                    icon = Icons.Default.HeadsetMic,
                    title = "Call Audio Quality",
                    subtitle = "How echo, background noise & mic gain are handled",
                    onClick = { showCallAudioInfo = true }
                )
            }

            item {
                val fullScreenPhoto by vm.fullScreenContactPhoto.collectAsState()
                SettingsRow(
                    icon = Icons.Default.Image,
                    title = "Full Screen Contact Photo",
                    subtitle = "Show hi-res contact photo full screen during calls",
                    trailing = {
                        Switch(
                            checked = fullScreenPhoto,
                            onCheckedChange = { vm.setFullScreenContactPhoto(it) }
                        )
                    },
                    onClick = { vm.setFullScreenContactPhoto(!fullScreenPhoto) }
                )
            }

            item {
                val mode by vm.incomingCallMode.collectAsState()
                val inCallStyle by vm.inCallStyle.collectAsState()
                val incomingLabel = when (mode) {
                    IncomingCallMode.Slider -> "Slider"
                    IncomingCallMode.Buttons -> "Buttons"
                    IncomingCallMode.MinimalWhite -> "Pebble Tap"
                    IncomingCallMode.PebbleSwipe -> "Pebble Swipe"
                }
                val inCallLabel = when (inCallStyle) {
                    com.ipdial.data.model.InCallStyle.Classic -> "Marble"
                    com.ipdial.data.model.InCallStyle.RedPillEight -> "Jasper"
                }
                SettingsRow(
                    icon = Icons.Default.Call,
                    title = "Call Style",
                    subtitle = "$incomingLabel • In-call: $inCallLabel",
                    onClick = {
                        onNavigateToIncomingCallStyle()
                    }
                )
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                item {
                    SettingsRow(
                        icon = Icons.Default.ScreenLockPortrait,
                        title = "Lock-Screen Incoming Calls",
                        subtitle = if (canUseFullScreenIntent) {
                            "Allowed — incoming calls wake & appear over lock screen"
                        } else {
                            "Permission required — tap to allow full-screen call alerts"
                        },
                        trailing = {
                            if (canUseFullScreenIntent) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = "Allowed",
                                    tint = Color(0xFF2E7D32)
                                )
                            }
                        },
                        onClick = {
                            val intent = com.ipdial.service.IncomingCallPresentationHelper.createManageFullScreenIntentSettingsIntent(context)
                            if (intent != null) {
                                try {
                                    context.startActivity(intent)
                                } catch (_: Exception) {
                                    android.widget.Toast.makeText(
                                        context,
                                        "Open App Info → Notifications → Full screen notifications",
                                        android.widget.Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        }
                    )
                }
            }

            item {
                val bgReliable = isBatteryUnrestricted && canScheduleExactKeepAlive
                val bgSubtitle = when {
                    bgReliable -> "Unrestricted battery & exact keep-alive enabled"
                    !isBatteryUnrestricted && !canScheduleExactKeepAlive ->
                        "Battery optimization & exact alarms needed for background SIP"
                    !isBatteryUnrestricted ->
                        "Battery optimized — tap to set DialDuo to Unrestricted"
                    else ->
                        "Exact keep-alive alarms off — tap to allow Alarms & reminders"
                }
                SettingsRow(
                    icon = Icons.Default.BatteryChargingFull,
                    title = "Background SIP Calls",
                    subtitle = bgSubtitle,
                    trailing = {
                        if (bgReliable) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Unrestricted",
                                tint = Color(0xFF2E7D32)
                            )
                        }
                    },
                    onClick = {
                        val opened = try {
                            if (!isBatteryUnrestricted) {
                                val optIntent = Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                val target = if (optIntent.resolveActivity(context.packageManager) != null) {
                                    optIntent
                                } else {
                                    Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                        data = Uri.fromParts("package", context.packageName, null)
                                    }
                                }
                                context.startActivity(target)
                                true
                            } else if (!canScheduleExactKeepAlive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                val alarmIntent = Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                    data = Uri.fromParts("package", context.packageName, null)
                                }
                                context.startActivity(alarmIntent)
                                true
                            } else {
                                context.startActivity(
                                    Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                        data = Uri.fromParts("package", context.packageName, null)
                                    }
                                )
                                true
                            }
                        } catch (_: Throwable) {
                            false
                        }
                        if (!opened) {
                            android.widget.Toast.makeText(
                                context,
                                "Open App Info → Battery → Unrestricted",
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                )
            }

            item {
                val dndEnabled by vm.dndEnabled.collectAsState()
                SettingsRow(
                    icon = Icons.Default.DoNotDisturbOn,
                    title = "Do Not Disturb",
                    subtitle = "Silence ringtone & vibration (calls still received)",
                    trailing = { Switch(checked = dndEnabled, onCheckedChange = { vm.setDnd(it) }) },
                    onClick = { vm.setDnd(!dndEnabled) }
                )
            }

            item {
                val disableProximity by vm.disableProximitySensor.collectAsState()
                SettingsRow(
                    icon = Icons.Default.Sensors,
                    title = "Disable Proximity Sensor",
                    subtitle = "Keep the screen on during calls (prevents black-screen issues)",
                    trailing = {
                        Switch(
                            checked = disableProximity,
                            onCheckedChange = { vm.setDisableProximitySensor(it) }
                        )
                    },
                    onClick = { vm.setDisableProximitySensor(!disableProximity) }
                )
            }

            // ── Push Calls & Alerts ──
            stickyHeader { SettingsSection("Push Calls & Alerts") }
            item {
                val notifyBackOnline by vm.notifyBackOnlineEnabled.collectAsState()
                SettingsRow(
                    icon = Icons.Default.Wifi,
                    title = "Back Online Notification",
                    subtitle = "Alert when internet and SIP calling recover after being offline (on by default)",
                    trailing = {
                        Switch(
                            checked = notifyBackOnline,
                            onCheckedChange = { vm.setNotifyBackOnlineEnabled(it) },
                            modifier = Modifier.testTag("settings_back_online_notif_switch")
                        )
                    },
                    onClick = { vm.setNotifyBackOnlineEnabled(!notifyBackOnline) }
                )
            }
            item {
                val pushCallEnabled by vm.pushCallEnabled.collectAsState()
                SettingsRow(
                    icon = Icons.Default.NotificationsActive,
                    title = "Push Call Alert",
                    subtitle = "Automatically register device push token with SIP and wake DialDuo on incoming calls (on by default)",
                    trailing = {
                        Switch(
                            checked = pushCallEnabled,
                            onCheckedChange = { vm.setPushCallEnabled(it) },
                            modifier = Modifier.testTag("settings_push_call_switch")
                        )
                    },
                    onClick = { vm.setPushCallEnabled(!pushCallEnabled) }
                )
            }
            item {
                val pushCallEnabled by vm.pushCallEnabled.collectAsState()
                val fcmToken by vm.fcmPushToken.collectAsState()
                var refreshingToken by remember { mutableStateOf(false) }
                var tokenError by remember { mutableStateOf<String?>(null) }
                val tokenSubtitle = when {
                    !pushCallEnabled ->
                        "Paused while Push Call Alert is turned off"
                    fcmToken.isNotBlank() ->
                        "Auto-synced with SIP (${fcmToken.take(14)}…${fcmToken.takeLast(6)}) • Tap to copy"
                    tokenError != null ->
                        "Auto-sync unavailable: $tokenError"
                    else ->
                        "Syncing automatically… Tap Refresh to retry"
                }
                SettingsRow(
                    icon = Icons.Default.Key,
                    title = "Device Push Token (FCM)",
                    subtitle = tokenSubtitle,
                    trailing = {
                        IconButton(
                            onClick = {
                                if (!refreshingToken) {
                                    refreshingToken = true
                                    tokenError = null
                                    scope.launch {
                                        val res = vm.refreshFcmPushToken()
                                        refreshingToken = false
                                        res.onSuccess {
                                            android.widget.Toast.makeText(
                                                context,
                                                "FCM token updated",
                                                android.widget.Toast.LENGTH_SHORT
                                            ).show()
                                        }.onFailure { err ->
                                            tokenError = err.message ?: "Unavailable"
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.testTag("settings_push_token_refresh_button")
                        ) {
                            if (refreshingToken) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Refresh FCM token"
                                )
                            }
                        }
                    },
                    onClick = {
                        if (fcmToken.isNotBlank()) {
                            val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                            cm?.setPrimaryClip(android.content.ClipData.newPlainText("DialDuo FCM Token", fcmToken))
                            android.widget.Toast.makeText(
                                context,
                                "FCM push token copied",
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        } else if (!refreshingToken) {
                            refreshingToken = true
                            tokenError = null
                            scope.launch {
                                val res = vm.refreshFcmPushToken()
                                refreshingToken = false
                                res.onFailure { err ->
                                    tokenError = err.message ?: "Unavailable"
                                }
                            }
                        }
                    },
                    modifier = Modifier.testTag("settings_push_token_row")
                )
            }

            // ── Backup & Restore ──
            stickyHeader { SettingsSection("Backup & Restore") }
            item {
                val backupSettings by vm.backupSettings.collectAsState()
                val backupSubtitle = if (backupSettings.autoBackupEnabled) {
                    "Auto backup: ${backupSettings.frequency.label} • ${backupSettings.autoBackupFolderLabel.ifBlank { "Folder set" }}"
                } else {
                    "Google Drive, local folder & auto backup"
                }
                SettingsRow(
                    icon = Icons.Default.Folder,
                    title = "Backup & Restore",
                    subtitle = backupSubtitle,
                    trailing = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = { onNavigateToBackup() }
                )
            }

            // ── Call History ──
            stickyHeader { SettingsSection("Call History") }
            item {
                val groupCalls by vm.groupSubsequentCalls.collectAsState()
                SettingsRow(
                    icon = Icons.Default.CallMerge,
                    title = "Group Subsequent Calls",
                    subtitle = "Combine repeated calls with the same contact",
                    trailing = {
                        Switch(
                            checked = groupCalls,
                            onCheckedChange = { vm.setGroupSubsequentCalls(it) }
                        )
                    },
                    onClick = { vm.setGroupSubsequentCalls(!groupCalls) }
                )
            }
            item {
                SettingsRow(
                    icon = Icons.Default.FileUpload,
                    title = "Export Call History",
                    subtitle = "Save all call history to a JSON file",
                    onClick = { exportHistoryLauncher.launch("ipdial-call-history.json") }
                )
            }

            item {
                SettingsRow(
                    icon = Icons.Default.FileDownload,
                    title = "Import Call History",
                    subtitle = "Restore call history from a JSON backup",
                    onClick = { importHistoryLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
                )
            }

            item {
                SettingsRow(
                    icon = Icons.Default.DeleteSweep,
                    title = "Clear Call History",
                    subtitle = "Remove all call log entries",
                    onClick = { showClearHistoryDialog = true }
                )
            }

            // ── Recording ──
            stickyHeader { SettingsSection("Recording") }
            item {
                val autoRecordEnabled by vm.autoRecordEnabled.collectAsState()
                SettingsRow(
                    icon = Icons.Default.RadioButtonChecked,
                    title = "Auto Record Calls",
                    subtitle = "Automatically record every call",
                    trailing = {
                        Switch(
                            checked = autoRecordEnabled,
                            onCheckedChange = { vm.setAutoRecord(context, it) },
                            enabled = true
                        )
                    },
                    onClick = { vm.setAutoRecord(context, !autoRecordEnabled) }
                )
            }
            item {
                val recordingAnnouncementEnabled by vm.recordingAnnouncementEnabled.collectAsState()
                SettingsRow(
                    icon = Icons.Default.RecordVoiceOver,
                    title = "Recording Start Voice",
                    subtitle = "Play \"This call is now being recorded\" so everyone on the call hears it",
                    trailing = {
                        Switch(
                            checked = recordingAnnouncementEnabled,
                            onCheckedChange = { vm.setRecordingAnnouncementEnabled(it) },
                            modifier = Modifier.testTag("recording_announcement_switch")
                        )
                    },
                    onClick = { vm.setRecordingAnnouncementEnabled(!recordingAnnouncementEnabled) }
                )
            }

            // ── Appearance ──
            stickyHeader { SettingsSection("Appearance") }
            item {
                val fontSizeLabel = fontSizeOptions.find { it.second == fontSizeMultiplier }?.first ?: "Normal"
                SettingsRow(
                    icon = Icons.Default.TextFields,
                    title = "Font Size",
                    subtitle = fontSizeLabel,
                    onClick = { showFontSizeDialog = true }
                )
            }

            item {
                val themeMode by vm.themeMode.collectAsState()
                val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
                SettingsRow(
                    icon = Icons.Default.DisplaySettings,
                    title = "App Theme",
                    subtitle = when(themeMode) {
                        ThemeMode.Dark -> "Dark"
                        ThemeMode.Light -> "Light"
                        ThemeMode.GlassAuto -> "Auto Glass (${if (systemDark) "Obsidian" else "Quartz"})"
                        ThemeMode.Obsidian -> "Obsidian"
                        ThemeMode.Quartz -> "Quartz"
                        ThemeMode.Dynamic -> "Dynamic (Wallpaper)"
                        ThemeMode.System -> "System (${if(systemDark) "Dark" else "Light"})"
                    },
                    onClick = { onNavigateToTheme() }
                )
            }

            item {
                SettingsRow(
                    icon = Icons.Default.Brush,
                    title = "Choose App Icon",
                    subtitle = appIconAlias,
                    onClick = {
                        showAppIconDialog = true
                    }
                )
            }

            item {
                SettingsRow(
                    icon = Icons.Default.Widgets,
                    title = "Home Screen Widgets",
                    subtitle = "Add balance, favorites & quick-call widgets",
                    modifier = Modifier.testTag("settings_widgets_row"),
                    onClick = { onNavigateToWidgets() }
                )
            }

            // ── Audio & Codecs ──
            stickyHeader { SettingsSection("Audio & Codecs") }
            item {
                SettingsRow(
                    icon = Icons.Default.Audiotrack,
                    title = "Audio Codecs",
                    subtitle = activeAccount?.codec?.name ?: "Configure Codecs",
                    onClick = {
                        onNavigateToCodecs()
                    }
                )
            }

            // ── Network ──
            stickyHeader { SettingsSection("Network") }
            item {
                SettingsRow(
                    icon = Icons.Default.NetworkCheck,
                    title = "Server Inspector",
                    subtitle = "Test call quality, DTMF & connectivity for any host",
                    onClick = { onNavigateToServerInspector() }
                )
            }
            item {
                val subtitle = when {
                    turnUsername.isNotBlank() && turnServer.isNotBlank() -> "TURN: $turnServer (${turnTransport.name})"
                    else -> "ICE + STUN — TURN not configured (optional)"
                }
                SettingsRow(
                    icon = Icons.Default.Wifi,
                    title = "NAT Traversal / TURN",
                    subtitle = subtitle,
                    onClick = { showNatDialog = true }
                )
            }

            // ── System ──
            stickyHeader { SettingsSection("System") }
            item {
                SettingsRow(
                    icon = Icons.AutoMirrored.Filled.List,
                    title = "Activity Log",
                    subtitle = "View full system activity logs",
                    onClick = { onNavigateToLogs() }
                )
            }

            item {
                SettingsRow(
                    icon = Icons.Default.Restore,
                    title = "Reset Settings",
                    subtitle = "Restore all preferences to defaults",
                    onClick = { showResetDialog = true }
                )
            }

            // ── About ──
            stickyHeader { SettingsSection("About") }
            item {
                SettingsRow(
                    icon = Icons.Default.SystemUpdate,
                    title = "Check for Updates",
                    subtitle = if (checkingUpdate) "Checking…" else "Current version: $currentVersion",
                    trailing = { if (checkingUpdate) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) },
                    modifier = Modifier.testTag("settings_check_updates_row"),
                    onClick = {
                        if (!checkingUpdate) {
                            checkingUpdate = true
                            scope.launch {
                                when (val result = UpdateChecker.checkForUpdateStatus(currentVersion)) {
                                    is UpdateChecker.UpdateCheckResult.UpdateAvailable -> {
                                        checkingUpdate = false
                                        updateRelease = result.release
                                        showUpdateDialog = true
                                    }
                                    is UpdateChecker.UpdateCheckResult.UpToDate -> {
                                        checkingUpdate = false
                                        UpdateChecker.cleanupCachedUpdates(context)
                                        android.widget.Toast.makeText(
                                            context,
                                            "You're on the latest version ($currentVersion)!",
                                            android.widget.Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                    is UpdateChecker.UpdateCheckResult.Error -> {
                                        checkingUpdate = false
                                        android.widget.Toast.makeText(
                                            context,
                                            result.message,
                                            android.widget.Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            }
                        }
                    }
                )
            }

            item {
                SettingsRow(
                    icon = Icons.Default.Share,
                    title = "Share App",
                    subtitle = "Share DialDuo download link with friends",
                    modifier = Modifier.testTag("settings_share_app_row"),
                    onClick = { AppShareHelper.shareApp(context) }
                )
            }

            item {
                SettingsRow(
                    icon = Icons.Default.PrivacyTip,
                    title = "Privacy Policy",
                    subtitle = "Data usage & permissions",
                    onClick = { onNavigateToPrivacy() }
                )
            }

            item {
                SettingsRow(
                    icon = Icons.Default.Info,
                    title = "About DialDuo",
                    subtitle = "Version, developer & updates",
                    onClick = { onNavigateToAbout() }
                )
            }
            item {
                com.ipdial.ui.components.SupportKoriBanner(modifier = Modifier.padding(16.dp))
            }
            }
        }
    }
}

@Composable
fun NatTraversalDialog(
    turnServer: String,
    turnUsername: String,
    turnPassword: String,
    turnTransport: TurnTransport,
    onServerChange: (String) -> Unit,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onTransportChange: (TurnTransport) -> Unit,
    onDismiss: () -> Unit
) {
    var showTurnPass by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("NAT Traversal / TURN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Calls connect directly via ICE (host) or STUN (srflx) for free. " +
                        "TURN relay is only needed on symmetric NAT / carrier NAT " +
                        "(common on mobile data) where a direct connection is impossible. " +
                        "Leave username/password blank to skip TURN — most users never need it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = turnServer,
                    onValueChange = onServerChange,
                    label = { Text("TURN Server") },
                    placeholder = { Text("e.g. staticauth.openrelay.metered.ca:80") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = turnUsername,
                    onValueChange = onUsernameChange,
                    label = { Text("TURN Username") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = turnPassword,
                    onValueChange = onPasswordChange,
                    label = { Text("TURN Password") },
                    singleLine = true,
                    visualTransformation = if (showTurnPass) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showTurnPass = !showTurnPass }) {
                            Icon(if (showTurnPass) Icons.Default.VisibilityOff else Icons.Default.Visibility, null)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Column {
                    Text(
                        text = "TURN Transport",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TurnTransport.entries.forEach { tp ->
                            FilterChip(
                                selected = turnTransport == tp,
                                onClick = { onTransportChange(tp) },
                                label = { Text(tp.name) }
                            )
                        }
                    }
                    Text(
                        text = "UDP is fastest. Choose TCP or TLS if your network blocks UDP.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                Text(
                    text = "Get free TURN credentials (20 GB/month) → Open Relay",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            try {
                                uriHandler.openUri("https://www.metered.ca/tools/openrelay/")
                            } catch (_: Throwable) {
                                android.widget.Toast.makeText(context, "Unable to open browser", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                        .padding(vertical = 4.dp)
                )
                Text(
                    text = "Changes apply to all SIP accounts automatically. Your TURN password is stored encrypted.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}

@Composable
fun CallAudioQualityDialog(
    ecEnabled: Boolean,
    nsEnabled: Boolean,
    agcEnabled: Boolean,
    onEcChange: (Boolean) -> Unit,
    onNsChange: (Boolean) -> Unit,
    onAgcChange: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Call Audio Quality") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "These processing levels apply to all SIP accounts.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                AudioQualityToggleRow(
                    title = "Noise Suppression",
                    subtitle = "Reduces background sounds like traffic or wind",
                    checked = nsEnabled,
                    onCheckedChange = onNsChange
                )
                AudioQualityToggleRow(
                    title = "Echo Cancellation",
                    subtitle = "Stops you from hearing your own voice repeated",
                    checked = ecEnabled,
                    onCheckedChange = onEcChange
                )
                AudioQualityToggleRow(
                    title = "Auto Gain Control",
                    subtitle = "Adjusts how loud your voice is picked up",
                    checked = agcEnabled,
                    onCheckedChange = onAgcChange
                )
                if (nsEnabled || ecEnabled) {
                    Text(
                        text = "Warning: noise suppression & echo cancellation can keep the microphone muted/silent on some devices. Turn them off if callers can't hear you.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}

@Composable
private fun AudioQualityToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun SettingsSection(title: String) {
    Surface(color = MaterialTheme.colorScheme.background) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp, end = 16.dp)
        )
    }
}

@Composable
fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    trailing: @Composable (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val isGlass = LocalGlassMode.current != com.ipdial.ui.theme.GlassMode.None

    if (isGlass) {
        Card(
            onClick = onClick,
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(
                containerColor = Color.Transparent
            ),
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .glass(RoundedCornerShape(14.dp))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                trailing?.invoke()
            }
        }
    } else {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickableWithRipple { onClick() }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                trailing?.invoke()
            }
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                modifier = Modifier.padding(start = 56.dp)
            )
        }
    }
}

@Composable
private fun DialpadSheetTransparencySettingItem(
    transparency: Float,
    isCustomized: Boolean,
    isGlass: Boolean,
    onPreviewChange: (Float) -> Unit,
    onCommitChange: () -> Unit,
    onReset: () -> Unit
) {
    val pct = (transparency * 100).roundToInt()
    val statusText = if (isCustomized) "$pct% transparent" else "Default ($pct%)"
    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.Opacity,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Dialpad Sheet Transparency",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "$statusText • Background sheet only",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (isCustomized) {
                    TextButton(
                        onClick = onReset,
                        modifier = Modifier.testTag("settings_dialpad_transparency_reset")
                    ) {
                        Text("Reset")
                    }
                }
            }
            Slider(
                value = transparency,
                onValueChange = onPreviewChange,
                onValueChangeFinished = onCommitChange,
                valueRange = 0f..1f,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 40.dp)
                    .testTag("settings_dialpad_transparency_slider")
            )
        }
    }

    if (isGlass) {
        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = Color.Transparent),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .glass(RoundedCornerShape(14.dp))
        ) {
            content()
        }
    } else {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                content()
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                    modifier = Modifier.padding(start = 56.dp)
                )
            }
        }
    }
}
