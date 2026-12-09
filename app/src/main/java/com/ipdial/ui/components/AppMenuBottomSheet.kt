package com.ipdial.ui.components

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.DisplaySettings
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ipdial.NavDest
import com.ipdial.data.model.RegStatus
import com.ipdial.data.scheduler.ScheduledCallStatus
import com.ipdial.ui.SipViewModel
import com.ipdial.ui.theme.ConfigureGlassSheetWindow
import com.ipdial.ui.theme.EndRed
import com.ipdial.ui.theme.GlassAdaptiveButton
import com.ipdial.ui.theme.GlassColoredButtonBackdrop
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
import com.ipdial.ui.theme.glass
import com.ipdial.ui.theme.glassColoredButtonContentColor
import com.ipdial.ui.theme.glassMenuContainerColor
import com.ipdial.util.AppShareHelper

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppMenuBottomSheet(
    onDismissRequest: () -> Unit,
    onNavigate: (String) -> Unit,
    vm: SipViewModel = viewModel(),
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
) {
    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var isDefaultDialer by remember {
        mutableStateOf(com.ipdial.service.sim.DefaultDialerHelper.isDefaultDialer(context))
    }
    var showExitDialog by remember { mutableStateOf(false) }

    androidx.compose.runtime.DisposableEffect(lifecycleOwner, context) {
        isDefaultDialer = com.ipdial.service.sim.DefaultDialerHelper.isDefaultDialer(context)
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                isDefaultDialer = com.ipdial.service.sim.DefaultDialerHelper.isDefaultDialer(context)
                if (isDefaultDialer) {
                    showExitDialog = false
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val accounts by vm.accounts.collectAsState()
    val activeAccount by vm.activeAccount.collectAsState()
    val scheduledCalls by vm.scheduledCalls.collectAsState()
    val trueNameSession by vm.trueNameSession.collectAsState()
    val trueNameEntries by vm.trueNameEntries.collectAsState()
    val glassMode = LocalGlassMode.current
    val isGlass = glassMode != GlassMode.None
    val isQuartz = glassMode == GlassMode.Quartz

    val sheetBgColor = glassMenuContainerColor(glassMode, MaterialTheme.colorScheme.surface)
    val sheetScrimColor = when (glassMode) {
        GlassMode.Quartz -> Color(0x1E0F172A)
        GlassMode.Obsidian -> Color(0x33020617)
        GlassMode.None -> BottomSheetDefaults.ScrimColor.copy(alpha = 0.20f)
    }
    val cardShape = RoundedCornerShape(if (isGlass) 28.dp else 14.dp)

    val upcomingCount = remember(scheduledCalls) {
        scheduledCalls.count {
            it.status == ScheduledCallStatus.PENDING || it.status == ScheduledCallStatus.TRIGGERED
        }
    }

    val currentAccount = activeAccount ?: accounts.firstOrNull { it.isEnabled } ?: accounts.firstOrNull()
    val regDotColor = when (currentAccount?.regStatus) {
        RegStatus.REGISTERED  -> DotGreen
        RegStatus.REGISTERING -> DotAmber
        RegStatus.ERROR       -> DotRed
        else                  -> DotGrey
    }
    val regStatusText = when (currentAccount?.regStatus) {
        RegStatus.REGISTERED  -> "Online"
        RegStatus.REGISTERING -> "Registering..."
        RegStatus.ERROR       -> currentAccount.regStatusText.ifBlank { "Error / Offline" }
        else                  -> if (currentAccount != null) "Unregistered" else "No Account"
    }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        containerColor = sheetBgColor,
        scrimColor = sheetScrimColor,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        ConfigureGlassSheetWindow(
            isLightBackground = sheetBgColor.luminance() > 0.5f,
            enableGlassBlur = false
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                text = "Menu",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 10.dp)
            )

            // 1. Active Account Banner Card
            AccountStatusCard(
                accountName = currentAccount?.displayName ?: "No Account",
                sipUri = if (currentAccount != null) "${currentAccount.username}@${currentAccount.domain}" else "Tap to set up SIP account",
                statusColor = regDotColor,
                statusText = regStatusText,
                onClick = {
                    onDismissRequest()
                    onNavigate(NavDest.Accounts.route)
                }
            )

            Spacer(Modifier.height(14.dp))

            // 2. Core Actions (6-Item Grid: 2 rows x 3 columns)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MenuGridItem(
                    modifier = Modifier
                        .weight(1f)
                        .testTag("menu_call_scheduler"),
                    icon = Icons.Default.Schedule,
                    title = "Call Scheduler",
                    subtitle = if (upcomingCount > 0) "$upcomingCount upcoming" else "Plan calls",
                    tint = if (isQuartz) Color(0xFF0F766E) else Color(0xFF2DD4BF),
                    onClick = {
                        onDismissRequest()
                        onNavigate(NavDest.CallScheduler.route())
                    }
                )
                MenuGridItem(
                    modifier = Modifier
                        .weight(1f)
                        .testTag("menu_theme"),
                    icon = Icons.Default.DisplaySettings,
                    title = "Theme",
                    subtitle = "App look",
                    tint = MaterialTheme.colorScheme.primary,
                    onClick = {
                        onDismissRequest()
                        onNavigate(NavDest.ThemeSettings.route)
                    }
                )
                MenuGridItem(
                    modifier = Modifier
                        .weight(1f)
                        .testTag("menu_recordings"),
                    icon = Icons.Default.Mic,
                    title = "Recordings",
                    subtitle = "Audio files",
                    tint = if (isQuartz) Color(0xFFC62828) else Color(0xFFF87171),
                    onClick = {
                        onDismissRequest()
                        onNavigate(NavDest.Recordings.route)
                    }
                )
            }

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MenuGridItem(
                    modifier = Modifier
                        .weight(1f)
                        .testTag("menu_truename"),
                    icon = Icons.Default.VerifiedUser,
                    title = "TrueName",
                    subtitle = if (trueNameSession.isLoggedIn) "${trueNameEntries.size} stored" else "Caller ID",
                    tint = if (isQuartz) Color(0xFF0A66C2) else Color(0xFF38BDF8),
                    onClick = {
                        onDismissRequest()
                        onNavigate(NavDest.TrueName.route)
                    }
                )
                MenuGridItem(
                    modifier = Modifier
                        .weight(1f)
                        .testTag("menu_call_style"),
                    icon = Icons.Default.Call,
                    title = "Call Style",
                    subtitle = "Answer UI",
                    tint = if (isQuartz) Color(0xFF0066CC) else Color(0xFF60A5FA),
                    onClick = {
                        onDismissRequest()
                        onNavigate(NavDest.IncomingCallStyle.route)
                    }
                )
                MenuGridItem(
                    modifier = Modifier
                        .weight(1f)
                        .testTag("menu_dialer_style"),
                    icon = Icons.Default.Dialpad,
                    title = "Dialer Style",
                    subtitle = "Keypad look",
                    tint = if (isQuartz) Color(0xFF7E22CE) else Color(0xFFC084FC),
                    onClick = {
                        onDismissRequest()
                        onNavigate(NavDest.DialpadStyle.route)
                    }
                )
            }

            Spacer(Modifier.height(14.dp))

            // Home Screen Widgets (Full Horizontal)
            Surface(
                onClick = {
                    onDismissRequest()
                    onNavigate(NavDest.Widgets.route)
                },
                color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                shape = cardShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .zIndex(1f)
                    .then(if (isGlass) Modifier.glass(cardShape, alpha = 0.80f) else Modifier)
                    .testTag("menu_widgets")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val widgetsTint = if (isQuartz) Color(0xFF0F766E) else Color(0xFF2DD4BF)
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(widgetsTint.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Widgets,
                            contentDescription = "Home Screen Widgets",
                            tint = widgetsTint,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Home Screen Widgets",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.Medium,
                                letterSpacing = 0.2.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Balances, speed dial & shortcuts",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForwardIos,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // 3. All Settings (Full Horizontal)
            Surface(
                onClick = {
                    onDismissRequest()
                    onNavigate(NavDest.Settings.route)
                },
                color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                shape = cardShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .zIndex(1f)
                    .then(if (isGlass) Modifier.glass(cardShape, alpha = 0.80f) else Modifier)
                    .testTag("menu_settings")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "All Settings",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Text(
                        text = "All Settings",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 0.2.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForwardIos,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // Share App (Full Horizontal)
            Surface(
                onClick = {
                    onDismissRequest()
                    AppShareHelper.shareApp(context)
                },
                color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                shape = cardShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .zIndex(1f)
                    .then(if (isGlass) Modifier.glass(cardShape, alpha = 0.80f) else Modifier)
                    .testTag("menu_share_app")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = "Share App",
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Text(
                        text = "Share App",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 0.2.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForwardIos,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            // 4. Exit App Button (hidden when DialDuo is the default call app)
            if (!isDefaultDialer) {
                Spacer(Modifier.height(10.dp))

                if (isGlass) {
                    val exitInk = glassColoredButtonContentColor(EndRed)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .zIndex(1f)
                    ) {
                        GlassColoredButtonBackdrop(
                            color = EndRed,
                            shape = cardShape,
                            modifier = Modifier.matchParentSize().zIndex(0f)
                        )
                        Surface(
                            onClick = { showExitDialog = true },
                            color = Color.Transparent,
                            shape = cardShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .zIndex(1f)
                                .testTag("menu_exit_app")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(exitInk.copy(alpha = 0.12f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ExitToApp,
                                        contentDescription = "Exit",
                                        tint = exitInk,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(Modifier.width(14.dp))
                                Text(
                                    text = "Exit & Stop Background Service",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Medium,
                                        letterSpacing = 0.2.sp
                                    ),
                                    color = exitInk
                                )
                            }
                        }
                    }
                } else {
                    Surface(
                        onClick = { showExitDialog = true },
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.1f),
                        shape = cardShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .zIndex(1f)
                            .testTag("menu_exit_app")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.error.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ExitToApp,
                                    contentDescription = "Exit",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(Modifier.width(14.dp))
                            Text(
                                text = "Exit & Stop Background Service",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }

    if (showExitDialog && !isDefaultDialer) {
        AlertDialog(
            onDismissRequest = { showExitDialog = false },
            title = { Text("Exit DialDuo?") },
            text = { Text("This will close the app and stop all background processes. You will not receive incoming calls.") },
            confirmButton = {
                GlassAdaptiveButton(
                    onClick = {
                        showExitDialog = false
                        onDismissRequest()
                        context.stopService(Intent(context, com.ipdial.service.SipService::class.java))
                        com.ipdial.service.SipConnectionService.destroyAll()
                        com.ipdial.service.SipEngine._callSession.value = null
                        (context as? android.app.Activity)?.finishAffinity()
                        android.os.Process.killProcess(android.os.Process.myPid())
                        System.exit(0)
                    },
                    accentColor = EndRed
                ) {
                    Text("Exit")
                }
            },
            dismissButton = {
                TextButton(onClick = { showExitDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun AccountStatusCard(
    accountName: String,
    sipUri: String,
    statusColor: Color,
    statusText: String,
    onClick: () -> Unit
) {
    val isGlass = LocalGlassMode.current != GlassMode.None
    val shape = RoundedCornerShape(if (isGlass) 22.dp else 14.dp)
    Surface(
        onClick = onClick,
        color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        shape = shape,
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(1f)
            .then(if (isGlass) Modifier.glass(shape, alpha = 0.80f) else Modifier)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.AccountBalance,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
            }

            Spacer(Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = accountName,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                }
                Text(
                    text = "$sipUri • $statusText",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isGlass) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f) else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForwardIos,
                contentDescription = "Manage",
                modifier = Modifier.size(12.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
            )
        }
    }
}

@Composable
private fun MenuGridItem(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    title: String,
    subtitle: String,
    tint: Color,
    onClick: () -> Unit
) {
    val isGlass = LocalGlassMode.current != GlassMode.None
    val shape = RoundedCornerShape(if (isGlass) 22.dp else 14.dp)
    Surface(
        onClick = onClick,
        color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        shape = shape,
        modifier = modifier
            .zIndex(1f)
            .then(if (isGlass) Modifier.glass(shape, alpha = 0.78f) else Modifier)
    ) {
        Column(
            modifier = Modifier.padding(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(tint.copy(alpha = if (isGlass) 0.16f else 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = 13.sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp
                ),
                color = if (isGlass) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.76f) else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
