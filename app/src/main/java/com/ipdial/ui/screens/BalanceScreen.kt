package com.ipdial.ui.screens

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.WifiCalling3
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ipdial.data.model.RegStatus
import com.ipdial.data.model.SipAccount
import com.ipdial.data.mybl.MyBlBalanceCategory
import com.ipdial.data.mybl.MyBlBalancePack
import com.ipdial.data.mybl.MyBlBalanceParser
import com.ipdial.data.mybl.MyBlBalanceSummary
import com.ipdial.data.mybl.MyBlSession
import com.ipdial.data.mybl.SipAccountBalanceState
import com.ipdial.ui.SipViewModel
import com.ipdial.ui.components.DotAmber
import com.ipdial.ui.components.DotGreen
import com.ipdial.ui.components.DotGrey
import com.ipdial.ui.components.DotRed
import com.ipdial.ui.screens.balance.CirkleAccent
import com.ipdial.ui.screens.balance.CirkleLineBalanceCard
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
import com.ipdial.ui.theme.glass

private val BanglalinkAccent = Color(0xFFEA580C)

@Composable
fun BalanceScreen(
    vm: SipViewModel,
    onOpenOperatorLogin: (operatorId: String, msisdn: String) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val accounts by vm.accounts.collectAsState()
    val balances by vm.balances.collectAsState()
    val sipBalanceStates by vm.sipBalanceStates.collectAsState()

    val cirkleLines by vm.cirkleLines.collectAsState()
    val cirkleStates by vm.cirkleStates.collectAsState()

    val myBlSession by vm.myBlSession.collectAsState()
    val myBlBalance by vm.myBlBalance.collectAsState()
    val myBlLoading by vm.myBlLoading.collectAsState()
    val myBlError by vm.myBlError.collectAsState()

    val sortedAccounts = remember(accounts) {
        accounts.sortedWith(
            compareByDescending<SipAccount> { it.isDefault }
                .thenByDescending { it.isEnabled }
                .thenBy { it.displayName.lowercase() }
        )
    }

    val connectedOperatorCount = cirkleLines.size + if (myBlSession.isSignedIn) 1 else 0
    val isGlass = LocalGlassMode.current != GlassMode.None

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 12.dp,
                bottom = 108.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Balances",
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = if (sortedAccounts.isNotEmpty()) "SIP lines & SIM operators" else "SIM operator balances",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        IconButton(
                            onClick = { vm.refreshAllBalances() },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("balance_refresh_all_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Reload all lines",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }

                        FilledTonalButton(
                            onClick = { onOpenOperatorLogin("", "") },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("balance_open_operator_login_button"),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Login,
                                contentDescription = "SIM Operator Login",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("SIM Login", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }

            // ── Section 1: SIM Operators (Circle, Banglalink, etc.) ─────────
            item(key = "sim_operators_header") {
                SectionHeaderRow(
                    icon = Icons.Default.SimCard,
                    title = if (connectedOperatorCount == 0) "SIM Operators" else "SIM Operators ($connectedOperatorCount)",
                    tint = CirkleAccent,
                    actionLabel = if (connectedOperatorCount > 0) "+ Login Operator" else null,
                    onAction = { onOpenOperatorLogin("", "") },
                    actionTag = "balance_add_operator_button"
                )
            }

            if (connectedOperatorCount == 0) {
                item(key = "sim_operators_empty") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surface,
                        tonalElevation = if (isGlass) 0.dp else 1.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (isGlass) Modifier.glass(RoundedCornerShape(18.dp))
                                else Modifier.border(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
                            )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(CirkleAccent.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SimCard,
                                    contentDescription = null,
                                    tint = CirkleAccent,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Text(
                                text = "No SIM operator connected",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Verify once for Circle or Banglalink to keep your balance always visible with quick per-line reload.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(2.dp))
                            Button(
                                onClick = { onOpenOperatorLogin("", "") },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("balance_connect_operator_button")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Select SIM Operator")
                            }
                        }
                    }
                }
            } else {
                items(cirkleLines, key = { "cirkle_${it.id}" }) { line ->
                    CirkleLineBalanceCard(
                        line = line,
                        uiState = cirkleStates[line.id],
                        isGlass = isGlass,
                        onReload = { vm.refreshCirkleLine(line.id) },
                        onReverify = { onOpenOperatorLogin("circle", line.msisdn) },
                        onRemove = { vm.removeCirkleLine(line.id) }
                    )
                }

                if (myBlSession.isSignedIn) {
                    item(key = "mybl_dashboard_card") {
                        MyBlSignedInDashboard(
                            session = myBlSession,
                            summary = myBlBalance,
                            isLoading = myBlLoading,
                            errorMessage = myBlError,
                            isGlass = isGlass,
                            onRefresh = { vm.fetchMyBlBalance() },
                            onRelogin = { onOpenOperatorLogin("banglalink", myBlSession.msisdn) },
                            onLogout = { vm.logoutMyBl() }
                        )
                    }
                }
            }

            // ── Section 2: SIP Accounts (shown only when configured) ────────
            if (sortedAccounts.isNotEmpty()) {
                item(key = "sip_section_header") {
                    Spacer(Modifier.height(2.dp))
                    SectionHeaderRow(
                        icon = Icons.Default.WifiCalling3,
                        title = "SIP Accounts (${sortedAccounts.size})",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }

                items(sortedAccounts, key = { "sip_${it.id}" }) { account ->
                    SipAccountBalanceCard(
                        account = account,
                        state = sipBalanceStates[account.id],
                        fallbackBalance = balances[account.id] ?: balances[account.username.trim()],
                        isGlass = isGlass,
                        onRefresh = { vm.fetchBalance(account, context) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeaderRow(
    icon: ImageVector,
    title: String,
    tint: Color,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
    actionTag: String = ""
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(tint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(16.dp)
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground
            )
        }
        if (actionLabel != null) {
            TextButton(
                onClick = onAction,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .then(if (actionTag.isNotEmpty()) Modifier.testTag(actionTag) else Modifier)
            ) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun SipAccountBalanceCard(
    account: SipAccount,
    state: SipAccountBalanceState?,
    fallbackBalance: String?,
    isGlass: Boolean,
    onRefresh: () -> Unit
) {
    val dotColor = when {
        !account.isEnabled -> DotGrey
        account.regStatus == RegStatus.REGISTERED -> DotGreen
        account.regStatus == RegStatus.REGISTERING -> DotAmber
        account.regStatus == RegStatus.ERROR -> DotRed
        else -> DotGrey
    }

    val statusText = when {
        !account.isEnabled -> "Disabled"
        account.regStatus == RegStatus.REGISTERED -> "Registered"
        account.regStatus == RegStatus.REGISTERING -> "Registering..."
        account.regStatus == RegStatus.ERROR -> account.regStatusText.ifBlank { "Error" }
        else -> "Unregistered"
    }

    val balanceRaw = state?.balanceText ?: fallbackBalance
    val cleanBalance = balanceRaw
        ?.replace("BDT", "", ignoreCase = true)
        ?.replace("৳", "")
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

    val cardShape = RoundedCornerShape(16.dp)

    Surface(
        shape = cardShape,
        color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surface,
        tonalElevation = if (isGlass) 0.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isGlass) Modifier.glass(cardShape)
                else Modifier.border(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), cardShape)
            )
            .testTag("sip_balance_card_${account.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(dotColor.copy(alpha = 0.25f))
                )
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }

            Spacer(Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = account.displayName,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (account.isDefault) {
                        StatusBadge(
                            text = "Default",
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    if (!account.isEnabled) {
                        StatusBadge(
                            text = "Off",
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(2.dp))

                Text(
                    text = "${account.username}@${account.domain} • $statusText",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (cleanBalance == null && state?.isLoading != true && !state?.errorMessage.isNullOrBlank()) {
                    Text(
                        text = state?.errorMessage.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.width(8.dp))

            if (state?.isLoading == true) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .size(18.dp),
                    strokeWidth = 2.dp
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (cleanBalance != null) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                    }
                ) {
                    Text(
                        text = if (cleanBalance != null) "৳ $cleanBalance" else "—",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        ),
                        color = if (cleanBalance != null) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            IconButton(
                onClick = onRefresh,
                enabled = state?.isLoading != true,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("sip_balance_refresh_${account.id}")
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Reload balance for ${account.displayName}",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun MyBlSignedInDashboard(
    session: MyBlSession,
    summary: MyBlBalanceSummary?,
    isLoading: Boolean,
    errorMessage: String?,
    isGlass: Boolean,
    onRefresh: () -> Unit,
    onRelogin: () -> Unit,
    onLogout: () -> Unit
) {
    val cardShape = RoundedCornerShape(20.dp)
    val displayNumber = if (session.msisdn.isNotBlank()) {
        MyBlBalanceParser.formatMsisdnDisplay(session.msisdn)
    } else {
        "MyBL Session"
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            shape = cardShape,
            color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surface,
            tonalElevation = if (isGlass) 0.dp else 1.5.dp,
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isGlass) Modifier.glass(cardShape)
                    else Modifier.border(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), cardShape)
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.linearGradient(
                            listOf(
                                BanglalinkAccent.copy(alpha = 0.14f),
                                Color.Transparent
                            )
                        )
                    )
                    .padding(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusBadge(
                            text = "Banglalink",
                            containerColor = BanglalinkAccent.copy(alpha = 0.18f),
                            contentColor = BanglalinkAccent
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = displayNumber,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onRefresh,
                            enabled = !isLoading,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("mybl_card_refresh_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Reload Banglalink balance",
                                tint = BanglalinkAccent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = onLogout,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("mybl_logout_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Logout,
                                contentDescription = "Sign out from Banglalink",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                if (isLoading) {
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        color = BanglalinkAccent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                    )
                }

                Spacer(Modifier.height(8.dp))

                Text(
                    text = "Main Balance",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text(
                    text = summary?.mainBalanceText ?: if (isLoading) "Loading..." else "—",
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 30.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )

                Spacer(Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!summary?.connectionType.isNullOrBlank()) {
                        StatusBadge(
                            text = summary!!.connectionType,
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    if (!summary?.expiryText.isNullOrBlank()) {
                        Text(
                            text = "Valid till ${summary!!.expiryText}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (!summary?.loanBalanceText.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Emergency Loan Due: ${summary!!.loanBalanceText}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                val fetchedAt = summary?.fetchedAtMs ?: session.lastFetchedAtMs
                if (fetchedAt > 0L) {
                    Spacer(Modifier.height(4.dp))
                    val relTime = DateUtils.getRelativeTimeSpanString(
                        fetchedAt,
                        System.currentTimeMillis(),
                        DateUtils.MINUTE_IN_MILLIS
                    )
                    Text(
                        text = "Updated $relTime",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
                    )
                }
            }
        }

        if (!errorMessage.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onRelogin) {
                        Text("Re-login")
                    }
                }
            }
        }

        if (summary != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuotaKpiTile(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Default.DataUsage,
                    label = "Internet",
                    value = summary.internetTotalText.ifBlank { "0 MB" },
                    accent = Color(0xFF0284C7),
                    isGlass = isGlass
                )
                QuotaKpiTile(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Default.Call,
                    label = "Minutes",
                    value = summary.voiceTotalText.ifBlank { "0 Min" },
                    accent = Color(0xFF059669),
                    isGlass = isGlass
                )
                QuotaKpiTile(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Default.Sms,
                    label = "SMS",
                    value = summary.smsTotalText.ifBlank { "0 SMS" },
                    accent = Color(0xFF7C3AED),
                    isGlass = isGlass
                )
            }

            if (summary.packs.isNotEmpty()) {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surface
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isGlass) Modifier.glass(RoundedCornerShape(18.dp))
                            else Modifier.border(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
                        )
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Active Packs & Balance Details",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
                        )
                        summary.packs.forEachIndexed { index, pack ->
                            MyBlPackRow(pack)
                            if (index < summary.packs.lastIndex) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuotaKpiTile(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    label: String,
    value: String,
    accent: Color,
    isGlass: Boolean
) {
    val shape = RoundedCornerShape(16.dp)
    Surface(
        shape = shape,
        color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surface,
        tonalElevation = if (isGlass) 0.dp else 1.dp,
        modifier = modifier.then(
            if (isGlass) Modifier.glass(shape)
            else Modifier.border(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), shape)
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = accent,
                    modifier = Modifier.size(15.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MyBlPackRow(pack: MyBlBalancePack) {
    val accent = when (pack.category) {
        MyBlBalanceCategory.MAIN -> BanglalinkAccent
        MyBlBalanceCategory.INTERNET -> Color(0xFF0284C7)
        MyBlBalanceCategory.VOICE -> Color(0xFF059669)
        MyBlBalanceCategory.SMS -> Color(0xFF7C3AED)
        MyBlBalanceCategory.LOAN -> MaterialTheme.colorScheme.error
        MyBlBalanceCategory.OTHER -> MaterialTheme.colorScheme.primary
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = pack.title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val meta = listOfNotNull(
                pack.subtitle.takeIf { it.isNotBlank() },
                pack.expiryText.takeIf { it.isNotBlank() }?.let { "Exp: $it" }
            ).joinToString(" • ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = pack.amountText,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = accent,
            maxLines = 1
        )
    }
}

@Composable
private fun StatusBadge(
    text: String,
    containerColor: Color,
    contentColor: Color
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = containerColor
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontSize = 10.sp
            ),
            color = contentColor,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            maxLines = 1
        )
    }
}
