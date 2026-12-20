package com.ipdial.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.ManageAccounts
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ipdial.ui.SipViewModel
import com.ipdial.ui.components.IPDialTopBar
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
import com.ipdial.ui.theme.glass

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyPolicyScreen(
    vm: SipViewModel,
    onBack: () -> Unit = {},
    onOpenDrawer: (() -> Unit)? = null
) {
    val accounts by vm.accounts.collectAsState()
    val isGlass = LocalGlassMode.current != GlassMode.None
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current

    Scaffold(
        topBar = {
            IPDialTopBar(accounts = accounts, vm = vm, title = "Privacy Policy", onBack = onBack)
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(if (isGlass) Color.Transparent else MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 760.dp)
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Hero summary card
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (isGlass) Modifier.glass(RoundedCornerShape(20.dp)) else Modifier)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            modifier = Modifier.size(46.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.VerifiedUser,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Local-First & Zero Tracking",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "No developer backend, no sign-in, no ads, and no analytics. Sensitive credentials and call recordings stay encrypted and excluded from cloud backups.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 18.sp
                            )
                        }
                    }
                }

                PrivacyPolicyCard(
                    icon = Icons.Default.CloudOff,
                    title = "Information We Do Not Collect",
                    isGlass = isGlass,
                    bullets = listOf(
                        "DialDuo operates zero developer-hosted servers and never asks you to create an account with us.",
                        "We collect zero usage analytics, zero crash telemetry, zero advertising IDs, and zero call audio.",
                        "Zero Google Play Services, zero Firebase/FCM push notification tokens, and zero ad or tracking SDKs are included.",
                        "Your device contacts list is never uploaded, scraped, or sold."
                    )
                )

                PrivacyPolicyCard(
                    icon = Icons.Default.Lock,
                    title = "On-Device Encryption & Backup Exclusion",
                    isGlass = isGlass,
                    bullets = listOf(
                        "SIP and TURN relay passwords are encrypted at rest with AES-256-GCM keys protected by the Android Keystore.",
                        "Android Auto Backup and device-transfer rules explicitly exclude credential storage and call recordings from syncing to cloud backups.",
                        "Manual and scheduled backups write only your chosen categories into the local folder you grant via Android Storage Access Framework.",
                        "Call history (including locally flagged forwarded SIM calls), statistics, TrueName cache, scheduled reminders, widget snapshots, and diagnostic logs remain strictly on your device."
                    )
                )

                PrivacyPolicyCard(
                    icon = Icons.Default.RecordVoiceOver,
                    title = "Call Recording & Consent Announcement",
                    isGlass = isGlass,
                    bullets = listOf(
                        "Call recordings are saved exclusively in app-private storage (IPDialRecordings) with zero broad storage permissions, and leave your device only when you tap Share or include them in a backup.",
                        "When Recording Start Voice is enabled, DialDuo generates \"This call is now being recorded\" locally via on-device Text-to-Speech (or a bundled audio cue) and plays it into the call so all participants are notified.",
                        "Please follow all applicable local call-recording consent laws when recording calls."
                    )
                )

                PrivacyPolicyCard(
                    icon = Icons.Default.Security,
                    title = "Permissions We Request",
                    isGlass = isGlass,
                    bullets = listOf(
                        "Microphone & Audio: Captures voice during VoIP calls, records SIP calls on request, and routes earpiece/speaker/Bluetooth audio.",
                        "Contacts (Read): Displays your phonebook, matches caller names/photos locally, and powers speed-dial widgets. Edits open your system Contacts app.",
                        "Phone, Telecom & Call Log: Manages SIM & SIP calls via Android Telecom, switches SIM lines, and updates unified call history.",
                        "Notifications, Alerts & Alarms: Displays incoming/ongoing call controls, keeps SIP registration reliable across reboots, and fires scheduled call alerts.",
                        "Network & App Updates: Connects to your servers or opt-in services and installs signed GitHub Releases APKs only with your approval."
                    )
                )

                PrivacyPolicyCard(
                    icon = Icons.Default.Block,
                    title = "Sensitive Permissions Never Requested",
                    isGlass = isGlass,
                    bullets = listOf(
                        "Zero Location permissions (GPS/fine/coarse location are never requested).",
                        "Zero Camera permission.",
                        "Zero SMS permissions (SEND_SMS / READ_SMS are never requested; quick replies open your messaging app with a draft).",
                        "Zero broad External Storage or Media permissions (READ_EXTERNAL_STORAGE / READ_MEDIA_* are never requested)."
                    )
                )

                PrivacyPolicyCard(
                    icon = Icons.Default.Public,
                    title = "Opt-In External Services",
                    isGlass = isGlass,
                    bullets = listOf(
                        "Your Configured SIP, STUN & TURN Servers: Registration, calls, voice media, optional balance URLs, and (toggleable for AmarIP/Webvoice) offline missed-call CDR checks talk directly to your own providers—never via Google or Firebase push relays.",
                        "Opt-In TrueName Caller ID: Only if you sign in via OTP in Settings, verification and unknown caller numbers query Truecaller APIs over HTTPS. Your address book is never uploaded.",
                        "Opt-In SIM Operator Balances: Only if you link Banglalink, Grameenphone, Cirkle/Airtel, Robi, or Teletalk in Balance, credentials/tokens talk directly to that carrier's portal over HTTPS.",
                        "GitHub Releases & App Handoffs: Public GitHub APIs check for app updates. External apps, SMS quick-reply drafts (smsto:), and links (WhatsApp, Telegram, Signal, Meet, SupportKori) open only on your tap."
                    )
                )

                PrivacyPolicyCard(
                    icon = Icons.Default.ManageAccounts,
                    title = "Retention, Deletion & Your Control",
                    isGlass = isGlass,
                    bullets = listOf(
                        "Delete individual recordings, clear call history, wipe TrueName cache, unlink operator lines, remove SIP accounts, or reset all settings anytime inside DialDuo.",
                        "Revoke any runtime permission anytime in Android system settings, or uninstall DialDuo to permanently wipe all app-private data.",
                        "DialDuo is intended for general audiences and is not directed to children under 13."
                    )
                )

                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .then(if (isGlass) Modifier.glass(RoundedCornerShape(16.dp)) else Modifier)
                        .clickable {
                            try {
                                uriHandler.openUri("https://github.com/nazimunaeem/IPDial/blob/main/privacy_policy.md")
                            } catch (_: Exception) {
                                Toast.makeText(context, "No browser app found", Toast.LENGTH_SHORT).show()
                            }
                        }
                        .testTag("privacy_github_link")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "View full policy on GitHub",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Last updated December 2026",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = "Open in browser",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun PrivacyPolicyCard(
    icon: ImageVector,
    title: String,
    isGlass: Boolean,
    bullets: List<String>
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerLow
        ),
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isGlass) Modifier.glass(RoundedCornerShape(18.dp)) else Modifier)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                bullets.forEach { bullet ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = "•",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(end = 8.dp)
                        )
                        Text(
                            text = bullet,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 19.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}
