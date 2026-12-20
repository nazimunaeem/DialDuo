package com.ipdial.ui.screens

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ipdial.data.cirkle.CirkleLineAccount
import com.ipdial.data.gp.GpLineAccount
import com.ipdial.data.model.HeaderBalanceResolver
import com.ipdial.data.model.RegStatus
import com.ipdial.data.model.SipAccount
import com.ipdial.data.mybl.MyBlBalanceParser
import com.ipdial.data.mybl.MyBlBalanceSummary
import com.ipdial.data.mybl.MyBlSession
import com.ipdial.data.mybl.SipAccountBalanceState
import com.ipdial.data.robi.RobiLineAccount
import com.ipdial.data.sip.MizuBalanceEngine
import com.ipdial.data.sip.MizuBalanceSource
import com.ipdial.data.sip.MizuBalanceTone
import com.ipdial.data.teletalk.TeletalkLineAccount
import com.ipdial.ui.SipViewModel
import com.ipdial.ui.components.DotAmber
import com.ipdial.ui.components.DotGreen
import com.ipdial.ui.components.DotGrey
import com.ipdial.ui.components.DotRed
import com.ipdial.ui.components.SupportKoriBanner
import com.ipdial.ui.screens.balance.BalanceDetailTarget
import com.ipdial.ui.screens.balance.BalanceLineDetailSheet
import com.ipdial.ui.screens.balance.BalanceTwoColumnDragGrid
import com.ipdial.ui.screens.balance.CirkleAccent
import com.ipdial.ui.screens.balance.CirkleLineBalanceCard
import com.ipdial.ui.screens.balance.GpLineBalanceCard
import com.ipdial.ui.screens.balance.HeaderBalancePickerSheet
import com.ipdial.ui.screens.balance.RobiLineBalanceCard
import com.ipdial.ui.screens.balance.TeletalkLineBalanceCard
import com.ipdial.ui.screens.balance.mergeBalanceCardOrder
import com.ipdial.ui.theme.GlassAdaptiveButton
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
import com.ipdial.ui.theme.glass

private val BanglalinkAccent = Color(0xFFEA580C)

private sealed interface BalanceCardEntry {
    val key: String

    data class Cirkle(val line: CirkleLineAccount) : BalanceCardEntry {
        override val key: String = "cirkle:${line.id}"
    }

    data class Banglalink(val session: MyBlSession) : BalanceCardEntry {
        override val key: String = "banglalink"
    }

    data class Teletalk(val line: TeletalkLineAccount) : BalanceCardEntry {
        override val key: String = "teletalk:${line.id}"
    }

    data class Grameenphone(val line: GpLineAccount) : BalanceCardEntry {
        override val key: String = "gp:${line.id}"
    }

    data class Robi(val line: RobiLineAccount) : BalanceCardEntry {
        override val key: String = "robi:${line.id}"
    }

    data class Sip(val account: SipAccount) : BalanceCardEntry {
        override val key: String = "sip:${account.id}"
    }
}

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

    val teletalkLines by vm.teletalkLines.collectAsState()
    val teletalkStates by vm.teletalkStates.collectAsState()

    val gpLines by vm.gpLines.collectAsState()
    val gpStates by vm.gpStates.collectAsState()

    val robiLines by vm.robiLines.collectAsState()
    val robiStates by vm.robiStates.collectAsState()

    val savedOrder by vm.balanceCardOrder.collectAsState()
    val headerSelections by vm.headerBalanceSelections.collectAsState()
    val headerCustomized by vm.headerBalanceCustomized.collectAsState()
    val activeSipAccount by vm.activeAccount.collectAsState()
    val balanceSupportBannerDismissed by vm.balanceSupportBannerDismissed.collectAsState()

    var activeDetailTarget by remember { mutableStateOf<BalanceDetailTarget?>(null) }
    var showHeaderPicker by remember { mutableStateOf(false) }

    val sortedAccounts = remember(accounts) {
        accounts.sortedWith(
            compareByDescending<SipAccount> { it.isDefault }
                .thenByDescending { it.isEnabled }
                .thenBy { it.displayName.lowercase() }
        )
    }

    val rawBalanceEntries = remember(
        cirkleLines,
        myBlSession,
        teletalkLines,
        gpLines,
        robiLines,
        sortedAccounts
    ) {
        buildList {
            cirkleLines.forEach { add(BalanceCardEntry.Cirkle(it)) }
            if (myBlSession.isSignedIn) add(BalanceCardEntry.Banglalink(myBlSession))
            teletalkLines.forEach { add(BalanceCardEntry.Teletalk(it)) }
            // Grameenphone balance temporarily unavailable (codebase preserved)
            // Robi balance temporarily unavailable (OTP verification disabled; codebase preserved)
            sortedAccounts.forEach { add(BalanceCardEntry.Sip(it)) }
        }
    }

    val orderedBalanceEntries = remember(rawBalanceEntries, savedOrder) {
        val byKey = rawBalanceEntries.associateBy { it.key }
        val orderedKeys = mergeBalanceCardOrder(rawBalanceEntries.map { it.key }, savedOrder)
        orderedKeys.mapNotNull { byKey[it] }
    }

    val isGlass = LocalGlassMode.current != GlassMode.None

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .widthIn(max = 640.dp)
                .fillMaxWidth()
        ) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 12.dp,
                    bottom = 12.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
            item(key = "header") {
                val activeHeaderCount = if (headerCustomized) headerSelections.size else 1
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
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
                                text = if (orderedBalanceEntries.isNotEmpty()) {
                                    "${orderedBalanceEntries.size} connected • SIMs & SIP accounts"
                                } else {
                                    "SIM & SIP balances"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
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

                            GlassAdaptiveButton(
                                onClick = { onOpenOperatorLogin("", "") },
                                tonal = true,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("balance_open_operator_login_button"),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Login,
                                    contentDescription = "Add SIM",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Add SIM", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }

                    val pickerShape = RoundedCornerShape(14.dp)
                    Surface(
                        onClick = { showHeaderPicker = true },
                        shape = pickerShape,
                        color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .then(
                                if (isGlass) Modifier.glass(pickerShape, borderWidth = 0.75.dp, alpha = 0.55f)
                                else Modifier.border(
                                    width = 0.75.dp,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                                    shape = pickerShape
                                )
                            )
                            .testTag("balance_header_picker_button")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = "Customize Balance Header",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Customize Balance Header",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (activeHeaderCount > 0) {
                                        "Pick balances shown in top header ($activeHeaderCount active)"
                                    } else {
                                        "Pick balances shown in top header"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            if (orderedBalanceEntries.isEmpty()) {
                item(key = "balances_empty") {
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
                                text = "No accounts connected",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Tap Add SIM above to connect Cirkle, Banglalink, Teletalk, or Grameenphone, or add a SIP account to track all balances here.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                if (orderedBalanceEntries.size > 1) {
                    item(key = "drag_hint_balances") {
                        DragHintStrip()
                    }
                }

                item(key = "unified_balances_grid") {
                    BalanceTwoColumnDragGrid(
                        items = orderedBalanceEntries,
                        keyOf = { it.key },
                        onOrderCommitted = { newOrder ->
                            vm.saveBalanceCardOrder(newOrder)
                        }
                    ) { entry, isDragging, cardModifier ->
                        when (entry) {
                            is BalanceCardEntry.Cirkle -> {
                                CirkleLineBalanceCard(
                                    line = entry.line,
                                    uiState = cirkleStates[entry.line.id],
                                    isGlass = isGlass,
                                    modifier = cardModifier,
                                    isDragging = isDragging,
                                    onReload = { vm.refreshCirkleLine(entry.line.id) },
                                    onReverify = { onOpenOperatorLogin("cirkle", entry.line.msisdn) },
                                    onOpenDetails = { activeDetailTarget = BalanceDetailTarget.Cirkle(entry.line.id) }
                                )
                            }
                            is BalanceCardEntry.Banglalink -> {
                                MyBlCompactCard(
                                    session = entry.session,
                                    summary = myBlBalance,
                                    isLoading = myBlLoading,
                                    errorMessage = myBlError,
                                    isGlass = isGlass,
                                    modifier = cardModifier,
                                    isDragging = isDragging,
                                    onRefresh = { vm.fetchMyBlBalance() },
                                    onRelogin = { onOpenOperatorLogin("banglalink", entry.session.msisdn) },
                                    onOpenDetails = { activeDetailTarget = BalanceDetailTarget.Banglalink }
                                )
                            }
                            is BalanceCardEntry.Teletalk -> {
                                TeletalkLineBalanceCard(
                                    line = entry.line,
                                    uiState = teletalkStates[entry.line.id],
                                    isGlass = isGlass,
                                    modifier = cardModifier,
                                    isDragging = isDragging,
                                    onReload = { vm.refreshTeletalkLine(entry.line.id) },
                                    onRelogin = { onOpenOperatorLogin("teletalk", entry.line.msisdn) },
                                    onOpenDetails = { activeDetailTarget = BalanceDetailTarget.Teletalk(entry.line.id) }
                                )
                            }
                            is BalanceCardEntry.Grameenphone -> {
                                GpLineBalanceCard(
                                    line = entry.line,
                                    uiState = gpStates[entry.line.id],
                                    isGlass = isGlass,
                                    modifier = cardModifier,
                                    isDragging = isDragging,
                                    onReload = { vm.refreshGpLine(entry.line.id) },
                                    onReverify = { onOpenOperatorLogin("grameenphone", entry.line.msisdn) },
                                    onOpenDetails = { activeDetailTarget = BalanceDetailTarget.Grameenphone(entry.line.id) }
                                )
                            }
                            is BalanceCardEntry.Robi -> {
                                RobiLineBalanceCard(
                                    line = entry.line,
                                    uiState = robiStates[entry.line.id],
                                    isGlass = isGlass,
                                    modifier = cardModifier,
                                    isDragging = isDragging,
                                    onReload = { vm.refreshRobiLine(entry.line.id) },
                                    onReverify = { onOpenOperatorLogin("robi", entry.line.msisdn) },
                                    onOpenDetails = { activeDetailTarget = BalanceDetailTarget.Robi(entry.line.id) }
                                )
                            }
                            is BalanceCardEntry.Sip -> {
                                SipAccountBalanceCard(
                                    account = entry.account,
                                    state = sipBalanceStates[entry.account.id],
                                    fallbackBalance = balances[entry.account.id] ?: balances[entry.account.username.trim()],
                                    isGlass = isGlass,
                                    isDragging = isDragging,
                                    modifier = cardModifier,
                                    onRefresh = { vm.fetchBalance(entry.account, context) }
                                )
                            }
                        }
                    }
                }
            }
            }

            if (!balanceSupportBannerDismissed) {
                SupportKoriBanner(
                    onDismiss = { vm.dismissBalanceSupportBanner() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 70.dp)
                        .testTag("balance_support_kori_banner")
                )
            }
        }
    }

    val target = activeDetailTarget
    if (target != null) {
        BalanceLineDetailSheet(
            target = target,
            cirkleLine = (target as? BalanceDetailTarget.Cirkle)?.let { t -> cirkleLines.firstOrNull { it.id == t.lineId } },
            cirkleState = (target as? BalanceDetailTarget.Cirkle)?.let { t -> cirkleStates[t.lineId] },
            myBlSession = myBlSession,
            myBlSummary = myBlBalance,
            myBlLoading = myBlLoading,
            myBlError = myBlError,
            teletalkLine = (target as? BalanceDetailTarget.Teletalk)?.let { t -> teletalkLines.firstOrNull { it.id == t.lineId } },
            teletalkState = (target as? BalanceDetailTarget.Teletalk)?.let { t -> teletalkStates[t.lineId] },
            gpLine = (target as? BalanceDetailTarget.Grameenphone)?.let { t -> gpLines.firstOrNull { it.id == t.lineId } },
            gpState = (target as? BalanceDetailTarget.Grameenphone)?.let { t -> gpStates[t.lineId] },
            robiLine = (target as? BalanceDetailTarget.Robi)?.let { t -> robiLines.firstOrNull { it.id == t.lineId } },
            robiState = (target as? BalanceDetailTarget.Robi)?.let { t -> robiStates[t.lineId] },
            onDismiss = { activeDetailTarget = null },
            onReloadCirkle = { vm.refreshCirkleLine(it) },
            onReverifyCirkle = { msisdn -> onOpenOperatorLogin("cirkle", msisdn) },
            onRemoveCirkle = { vm.removeCirkleLine(it) },
            onReloadBanglalink = { vm.fetchMyBlBalance() },
            onReloginBanglalink = { msisdn -> onOpenOperatorLogin("banglalink", msisdn) },
            onLogoutBanglalink = { vm.logoutMyBl() },
            onReloadTeletalk = { vm.refreshTeletalkLine(it) },
            onReloginTeletalk = { msisdn -> onOpenOperatorLogin("teletalk", msisdn) },
            onRemoveTeletalk = { vm.removeTeletalkLine(it) },
            onReloadGp = { vm.refreshGpLine(it) },
            onReverifyGp = { msisdn -> onOpenOperatorLogin("grameenphone", msisdn) },
            onRemoveGp = { vm.removeGpLine(it) },
            onReloadRobi = { vm.refreshRobiLine(it) },
            onReverifyRobi = { msisdn -> onOpenOperatorLogin("robi", msisdn) },
            onRemoveRobi = { vm.removeRobiLine(it) }
        )
    }

    if (showHeaderPicker) {
        val headerGroups = remember(
            sortedAccounts,
            balances,
            sipBalanceStates,
            myBlSession,
            myBlBalance,
            gpLines,
            gpStates,
            robiLines,
            robiStates,
            cirkleLines,
            cirkleStates,
            teletalkLines,
            teletalkStates
        ) {
            HeaderBalanceResolver.buildSourceGroups(
                accounts = sortedAccounts,
                balances = balances,
                sipBalanceStates = sipBalanceStates,
                myBlSession = myBlSession,
                myBlBalance = myBlBalance,
                gpLines = gpLines,
                gpStates = gpStates,
                robiLines = robiLines,
                robiStates = robiStates,
                cirkleLines = cirkleLines,
                cirkleStates = cirkleStates,
                teletalkLines = teletalkLines,
                teletalkStates = teletalkStates
            )
        }
        val fallbackKeys = remember(headerGroups, activeSipAccount?.id) {
            HeaderBalanceResolver.defaultFallbackKeys(headerGroups, activeSipAccount?.id)
        }
        HeaderBalancePickerSheet(
            groups = headerGroups,
            selectedKeys = headerSelections,
            isCustomized = headerCustomized,
            activeSipAccountId = activeSipAccount?.id,
            onToggleKey = { key -> vm.toggleHeaderBalanceSelection(key, fallbackKeys) },
            onSelectKeys = { keys -> vm.saveHeaderBalanceSelections(keys) },
            onRefreshAll = { vm.refreshAllBalances() },
            onDismiss = { showHeaderPicker = false }
        )
    }
}

@Composable
private fun DragHintStrip() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier.padding(horizontal = 2.dp)
    ) {
        Icon(
            imageVector = Icons.Default.DragIndicator,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = "Hold and drag any card to rearrange • Tap a card for full details",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MyBlCompactCard(
    session: MyBlSession,
    summary: MyBlBalanceSummary?,
    isLoading: Boolean,
    errorMessage: String?,
    isGlass: Boolean,
    modifier: Modifier = Modifier,
    isDragging: Boolean = false,
    onRefresh: () -> Unit,
    onRelogin: () -> Unit,
    onOpenDetails: () -> Unit
) {
    val cardShape = RoundedCornerShape(16.dp)
    val displayNumber = if (session.msisdn.isNotBlank()) {
        MyBlBalanceParser.formatMsisdnDisplay(session.msisdn)
    } else {
        "MyBL Session"
    }
    val borderColor = if (isDragging) BanglalinkAccent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
    val borderWidth = if (isDragging) 2.dp else 0.75.dp

    Surface(
        shape = cardShape,
        color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surface,
        tonalElevation = if (isGlass) 0.dp else if (isDragging) 6.dp else 1.5.dp,
        shadowElevation = if (isDragging) 8.dp else 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (isGlass) Modifier.glass(cardShape).border(if (isDragging) 2.dp else 0.dp, if (isDragging) BanglalinkAccent else Color.Transparent, cardShape)
                else Modifier.border(borderWidth, borderColor, cardShape)
            )
            .clip(cardShape)
            .clickable(onClick = onOpenDetails)
            .testTag("mybl_dashboard_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(
                            BanglalinkAccent.copy(alpha = if (isDragging) 0.2f else 0.13f),
                            Color.Transparent
                        )
                    )
                )
                .padding(horizontal = 11.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        StatusBadge(
                            text = "Banglalink",
                            containerColor = BanglalinkAccent.copy(alpha = 0.18f),
                            contentColor = BanglalinkAccent
                        )
                        Icon(
                            imageVector = Icons.Default.Verified,
                            contentDescription = "Connected MyBL session",
                            tint = Color(0xFF10B981),
                            modifier = Modifier.size(12.dp)
                        )
                    }

                    if (isLoading) {
                        Box(
                            modifier = Modifier.minimumInteractiveComponentSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = BanglalinkAccent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    } else {
                        IconButton(
                            onClick = onRefresh,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("mybl_card_refresh_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Reload Banglalink balance",
                                tint = BanglalinkAccent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                if (isLoading) {
                    LinearProgressIndicator(
                        color = BanglalinkAccent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                }

                Text(
                    text = displayNumber,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = summary?.mainBalanceText ?: if (isLoading) "Loading..." else "—",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 21.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Spacer(Modifier.height(2.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Internet",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                        Text(
                            text = summary?.internetTotalText?.ifBlank { "0 MB" } ?: "—",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            ),
                            color = Color(0xFF0284C7),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Minutes",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                        Text(
                            text = summary?.voiceTotalText?.ifBlank { "0 Min" } ?: "—",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            ),
                            color = Color(0xFF059669),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = "$errorMessage • Tap to re-login",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable(onClick = onRelogin)
                    )
                } else if (session.requiresReauth) {
                    Text(
                        text = "Session expired • Tap to re-verify",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable(onClick = onRelogin)
                    )
                } else {
                    val footer = buildString {
                        val sms = summary?.smsTotalText.orEmpty()
                        if (sms.isNotBlank()) append(sms)
                        val packCount = summary?.packs?.size ?: 0
                        if (packCount > 0) {
                            if (isNotEmpty()) append(" • ")
                            append("$packCount packs")
                        }
                    }.ifBlank {
                        val fetchedAt = summary?.fetchedAtMs ?: session.lastFetchedAtMs
                        if (fetchedAt > 0L) {
                            "Updated " + DateUtils.getRelativeTimeSpanString(
                                fetchedAt,
                                System.currentTimeMillis(),
                                DateUtils.MINUTE_IN_MILLIS
                            )
                        } else "Tap for details"
                    }
                    Text(
                        text = footer,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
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
    isDragging: Boolean = false,
    modifier: Modifier = Modifier,
    onRefresh: () -> Unit
) {
    val isLoading = state?.isLoading == true
    val dotColor = when {
        !account.isEnabled -> DotGrey
        account.regStatus == RegStatus.REGISTERED -> DotGreen
        account.regStatus == RegStatus.REGISTERING -> DotAmber
        account.regStatus == RegStatus.ERROR -> DotRed
        else -> DotGrey
    }

    val statusText = when {
        !account.isEnabled -> "Off"
        account.regStatus == RegStatus.REGISTERED -> "Registered"
        account.regStatus == RegStatus.REGISTERING -> "Connecting"
        account.regStatus == RegStatus.ERROR -> "Error"
        else -> "Offline"
    }

    val balanceRaw = state?.balanceText ?: fallbackBalance
    val parsedBalance = remember(state?.amount, state?.currency, balanceRaw) {
        when {
            state?.amount != null -> {
                MizuBalanceEngine.formatBalanceDisplay(
                    state.amount,
                    state.currency,
                    compact = false
                ) to MizuBalanceEngine.classifyTone(state.amount)
            }
            !balanceRaw.isNullOrBlank() && balanceRaw.trim() != "—" -> {
                val parsed = MizuBalanceEngine.parseRawBalancePayload(
                    balanceRaw,
                    MizuBalanceSource.HTTPS_URL
                )
                if (parsed != null) {
                    parsed.displayText to parsed.tone
                } else {
                    balanceRaw.trim() to MizuBalanceTone.NEUTRAL
                }
            }
            else -> null to MizuBalanceTone.NEUTRAL
        }
    }
    val displayBalance = parsedBalance.first
    val balanceTone = parsedBalance.second
    val heroBalanceColor = when (balanceTone) {
        MizuBalanceTone.CRITICAL -> Color(0xFFDC2626)
        MizuBalanceTone.LOW -> Color(0xFFD97706)
        else -> MaterialTheme.colorScheme.onSurface
    }

    val cardShape = RoundedCornerShape(16.dp)
    val accent = MaterialTheme.colorScheme.primary
    val borderColor = if (isDragging) accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
    val borderWidth = if (isDragging) 2.dp else 0.75.dp

    Surface(
        shape = cardShape,
        color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surface,
        tonalElevation = if (isGlass) 0.dp else if (isDragging) 6.dp else 1.5.dp,
        shadowElevation = if (isDragging) 8.dp else 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (isGlass) Modifier.glass(cardShape).border(if (isDragging) 2.dp else 0.dp, if (isDragging) accent else Color.Transparent, cardShape)
                else Modifier.border(borderWidth, borderColor, cardShape)
            )
            .clip(cardShape)
            .clickable(enabled = !isLoading, onClick = onRefresh)
            .testTag("sip_balance_card_${account.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(
                            accent.copy(alpha = if (isDragging) 0.18f else 0.12f),
                            Color.Transparent
                        )
                    )
                )
                .padding(horizontal = 11.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        StatusBadge(
                            text = if (account.isDefault) "SIP • Default" else "SIP",
                            containerColor = accent.copy(alpha = 0.16f),
                            contentColor = accent
                        )
                        if (account.isEnabled && account.regStatus == RegStatus.REGISTERED) {
                            Icon(
                                imageVector = Icons.Default.Verified,
                                contentDescription = "Registered SIP line",
                                tint = DotGreen,
                                modifier = Modifier.size(12.dp)
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                        }
                    }

                    if (isLoading) {
                        Box(
                            modifier = Modifier.minimumInteractiveComponentSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = accent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    } else {
                        IconButton(
                            onClick = onRefresh,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("sip_balance_refresh_${account.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Reload balance for ${account.displayName}",
                                tint = accent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                if (isLoading) {
                    LinearProgressIndicator(
                        color = accent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                }

                Text(
                    text = account.displayName.ifBlank { "${account.username}@${account.domain}" },
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = displayBalance ?: if (isLoading) "Loading..." else "—",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 21.sp
                    ),
                    color = heroBalanceColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Spacer(Modifier.height(2.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Status",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            ),
                            color = dotColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Account",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                        Text(
                            text = account.username.ifBlank { account.transport.name },
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            ),
                            color = accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (displayBalance == null && !state?.errorMessage.isNullOrBlank()) {
                    Text(
                        text = state?.errorMessage.orEmpty(),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    val fetchedAt = state?.updatedAtMs ?: 0L
                    val footer = buildString {
                        val src = state?.sourceLabel?.takeIf { it.isNotBlank() }
                        val host = account.domain.takeIf { it.isNotBlank() }
                        when {
                            fetchedAt > 0L -> {
                                append("Updated ")
                                append(
                                    DateUtils.getRelativeTimeSpanString(
                                        fetchedAt,
                                        System.currentTimeMillis(),
                                        DateUtils.MINUTE_IN_MILLIS
                                    )
                                )
                            }
                            src != null -> append(src)
                            host != null -> append(host)
                            else -> append("Tap to refresh")
                        }
                    }
                    Text(
                        text = footer,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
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
