package com.ipdial.ui.screens.balance

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ipdial.data.cirkle.CirkleBalanceParser
import com.ipdial.data.cirkle.CirkleLineAccount
import com.ipdial.data.cirkle.CirkleLineUiState
import com.ipdial.data.gp.GpDashboardParser
import com.ipdial.data.gp.GpLineAccount
import com.ipdial.data.gp.GpLineUiState
import com.ipdial.data.mybl.MyBlBalanceCategory
import com.ipdial.data.mybl.MyBlBalancePack
import com.ipdial.data.mybl.MyBlBalanceParser
import com.ipdial.data.mybl.MyBlBalanceSummary
import com.ipdial.data.mybl.MyBlSession
import com.ipdial.data.robi.RobiLineAccount
import com.ipdial.data.robi.RobiLineUiState
import com.ipdial.data.teletalk.TeletalkHtmlParser
import com.ipdial.data.teletalk.TeletalkLineAccount
import com.ipdial.data.teletalk.TeletalkLineUiState
import com.ipdial.ui.components.ConfirmDeleteDialog
import com.ipdial.ui.theme.ConfigureGlassSheetWindow
import com.ipdial.ui.theme.GlassAdaptiveButton
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
import com.ipdial.ui.theme.glassMenuContainerColor
import com.ipdial.ui.theme.glassMenuScrimColor

private val BanglalinkDetailAccent = Color(0xFFEA580C)

sealed interface BalanceDetailTarget {
    data class Cirkle(val lineId: String) : BalanceDetailTarget
    data object Banglalink : BalanceDetailTarget
    data class Teletalk(val lineId: String) : BalanceDetailTarget
    data class Grameenphone(val lineId: String) : BalanceDetailTarget
    data class Robi(val lineId: String) : BalanceDetailTarget
}

private data class PendingBalanceLineRemoval(
    val title: String,
    val message: String,
    val confirmLabel: String,
    val onConfirm: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BalanceLineDetailSheet(
    target: BalanceDetailTarget,
    cirkleLine: CirkleLineAccount?,
    cirkleState: CirkleLineUiState?,
    myBlSession: MyBlSession,
    myBlSummary: MyBlBalanceSummary?,
    myBlLoading: Boolean,
    myBlError: String?,
    teletalkLine: TeletalkLineAccount?,
    teletalkState: TeletalkLineUiState?,
    gpLine: GpLineAccount?,
    gpState: GpLineUiState?,
    robiLine: RobiLineAccount?,
    robiState: RobiLineUiState?,
    onDismiss: () -> Unit,
    onReloadCirkle: (String) -> Unit,
    onReverifyCirkle: (String) -> Unit,
    onRemoveCirkle: (String) -> Unit,
    onReloadBanglalink: () -> Unit,
    onReloginBanglalink: (String) -> Unit,
    onLogoutBanglalink: () -> Unit,
    onReloadTeletalk: (String) -> Unit,
    onReloginTeletalk: (String) -> Unit,
    onRemoveTeletalk: (String) -> Unit,
    onReloadGp: (String) -> Unit,
    onReverifyGp: (String) -> Unit,
    onRemoveGp: (String) -> Unit,
    onReloadRobi: (String) -> Unit,
    onReverifyRobi: (String) -> Unit,
    onRemoveRobi: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val glassMode = LocalGlassMode.current
    val isGlass = glassMode != GlassMode.None
    val sheetBgColor = glassMenuContainerColor(glassMode, BottomSheetDefaults.ContainerColor)
    val sheetScrimColor = glassMenuScrimColor(glassMode, BottomSheetDefaults.ScrimColor)
    var pendingRemoval by remember { mutableStateOf<PendingBalanceLineRemoval?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = sheetBgColor,
        scrimColor = sheetScrimColor,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        ConfigureGlassSheetWindow(
            isLightBackground = sheetBgColor.luminance() > 0.5f,
            enableGlassBlur = isGlass
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (target) {
                is BalanceDetailTarget.Cirkle -> {
                    val line = cirkleLine
                    if (line == null) {
                        Text("Line removed", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        val summary = cirkleState?.summary
                        val displayNumber = CirkleBalanceParser.formatMsisdnDisplay(line.msisdn)
                        SheetHeader(
                            badgeText = "Cirkle",
                            badgeColor = CirkleAccent,
                            title = line.label.ifBlank { displayNumber },
                            subtitle = if (line.label.isNotBlank()) displayNumber else "Cirkle Digital",
                            fetchedAtMs = summary?.fetchedAtMs ?: line.lastFetchedAtMs
                        )
                        SheetHeroBalance(
                            balance = summary?.mainBalanceDisplay ?: "—",
                            secondary = summary?.balanceValidity?.takeIf { it.isNotBlank() }?.let { "Valid until $it" }
                        )
                        val loyalty = summary?.loyaltyCategory.orEmpty()
                        val pts = summary?.points
                        if (loyalty.isNotBlank() || pts != null) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Default.Star, contentDescription = null, modifier = Modifier.size(16.dp))
                                    val label = buildString {
                                        if (pts != null) append("$pts Points")
                                        if (pts != null && loyalty.isNotBlank()) append(" • ")
                                        if (loyalty.isNotBlank()) append(loyalty)
                                    }
                                    Text(label, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DetailMetricTile(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.DataUsage,
                                label = "Internet",
                                value = summary?.internetBalanceDisplay ?: "—",
                                accent = Color(0xFF0284C7)
                            )
                            DetailMetricTile(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.Call,
                                label = "Voice",
                                value = summary?.voiceBalanceDisplay ?: "—",
                                accent = Color(0xFF059669)
                            )
                            DetailMetricTile(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.Sms,
                                label = "SMS",
                                value = summary?.smsBalanceDisplay ?: "—",
                                accent = Color(0xFF7C3AED)
                            )
                        }
                        cirkleState?.errorMessage?.takeIf { it.isNotBlank() }?.let { err ->
                            SheetErrorBanner(message = err)
                        }
                        SheetActionRow(
                            accent = CirkleAccent,
                            isLoading = cirkleState?.isLoading == true,
                            reauthLabel = "Re-verify",
                            removeLabel = "Remove",
                            removeIcon = Icons.Default.DeleteOutline,
                            onReload = { onReloadCirkle(line.id) },
                            onReauth = {
                                onDismiss()
                                onReverifyCirkle(line.msisdn)
                            },
                            onRemove = {
                                pendingRemoval = PendingBalanceLineRemoval(
                                    title = "Remove Cirkle Line?",
                                    message = "Remove ${line.label.ifBlank { displayNumber }} from balance tracking?",
                                    confirmLabel = "Remove",
                                    onConfirm = { onRemoveCirkle(line.id) }
                                )
                            }
                        )
                    }
                }

                BalanceDetailTarget.Banglalink -> {
                    val displayNumber = if (myBlSession.msisdn.isNotBlank()) {
                        MyBlBalanceParser.formatMsisdnDisplay(myBlSession.msisdn)
                    } else {
                        "MyBL Session"
                    }
                    SheetHeader(
                        badgeText = "Banglalink",
                        badgeColor = BanglalinkDetailAccent,
                        title = displayNumber,
                        subtitle = myBlSummary?.connectionType?.ifBlank { "MyBL Account" } ?: "MyBL Account",
                        fetchedAtMs = myBlSummary?.fetchedAtMs ?: myBlSession.lastFetchedAtMs
                    )
                    SheetHeroBalance(
                        balance = myBlSummary?.mainBalanceText ?: if (myBlLoading) "Loading..." else "—",
                        secondary = myBlSummary?.expiryText?.takeIf { it.isNotBlank() }?.let { "Valid till $it" }
                    )
                    myBlSummary?.loanBalanceText?.takeIf { it.isNotBlank() }?.let { loan ->
                        Text(
                            text = "Emergency Loan Due: $loan",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (myBlSummary != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DetailMetricTile(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.DataUsage,
                                label = "Internet",
                                value = myBlSummary.internetTotalText.ifBlank { "0 MB" },
                                accent = Color(0xFF0284C7)
                            )
                            DetailMetricTile(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.Call,
                                label = "Minutes",
                                value = myBlSummary.voiceTotalText.ifBlank { "0 Min" },
                                accent = Color(0xFF059669)
                            )
                            DetailMetricTile(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.Sms,
                                label = "SMS",
                                value = myBlSummary.smsTotalText.ifBlank { "0 SMS" },
                                accent = Color(0xFF7C3AED)
                            )
                        }

                        if (myBlSummary.packs.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = "Active Packs & Details",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                    )
                                    myBlSummary.packs.forEachIndexed { idx, pack ->
                                        DetailPackRow(pack)
                                        if (idx < myBlSummary.packs.lastIndex) {
                                            HorizontalDivider(
                                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                                modifier = Modifier.padding(horizontal = 14.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    myBlError?.takeIf { it.isNotBlank() }?.let { err ->
                        SheetErrorBanner(message = err)
                    }
                    SheetActionRow(
                        accent = BanglalinkDetailAccent,
                        isLoading = myBlLoading,
                        reauthLabel = "Re-login",
                        removeLabel = "Sign Out",
                        removeIcon = Icons.AutoMirrored.Filled.Logout,
                        onReload = onReloadBanglalink,
                        onReauth = {
                            onDismiss()
                            onReloginBanglalink(myBlSession.msisdn)
                        },
                        onRemove = {
                            pendingRemoval = PendingBalanceLineRemoval(
                                title = "Sign Out of MyBL?",
                                message = "Sign out of $displayNumber? You will need to log in again to check balance.",
                                confirmLabel = "Sign Out",
                                onConfirm = onLogoutBanglalink
                            )
                        }
                    )
                }

                is BalanceDetailTarget.Teletalk -> {
                    val line = teletalkLine
                    if (line == null) {
                        Text("Line removed", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        val summary = teletalkState?.summary
                        val displayNumber = TeletalkHtmlParser.formatMsisdnDisplay(line.msisdn)
                        SheetHeader(
                            badgeText = "Teletalk",
                            badgeColor = TeletalkAccent,
                            title = displayNumber,
                            subtitle = summary?.subscriberName
                                ?.takeIf { it.isNotBlank() && it != "Subscriber" }
                                ?: "Teletalk e-Selfcare",
                            fetchedAtMs = summary?.fetchedAtMs ?: line.lastFetchedAtMs
                        )
                        SheetHeroBalance(
                            balance = summary?.mainBalance ?: "—",
                            secondary = summary?.mainValidTill
                                ?.takeIf { it.isNotBlank() && it != "N/A" }
                                ?.let { "Main valid till $it" }
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DetailMetricTile(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.DataUsage,
                                label = "Remaining Data",
                                value = summary?.remainingData ?: "—",
                                accent = Color(0xFF0284C7)
                            )
                            DetailMetricTile(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.Schedule,
                                label = "Data Package",
                                value = summary?.dataPackage ?: "—",
                                accent = TeletalkAccent
                            )
                        }
                        summary?.dataValidTill?.takeIf { it.isNotBlank() && it != "N/A" }?.let { dt ->
                            Text(
                                text = "Data Valid Till: $dt",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        teletalkState?.errorMessage?.takeIf { it.isNotBlank() }?.let { err ->
                            SheetErrorBanner(message = err)
                        }
                        SheetActionRow(
                            accent = TeletalkAccent,
                            isLoading = teletalkState?.isLoading == true,
                            reauthLabel = "Re-login",
                            removeLabel = "Remove",
                            removeIcon = Icons.Default.DeleteOutline,
                            onReload = { onReloadTeletalk(line.id) },
                            onReauth = {
                                onDismiss()
                                onReloginTeletalk(line.msisdn)
                            },
                            onRemove = {
                                pendingRemoval = PendingBalanceLineRemoval(
                                    title = "Remove Teletalk Line?",
                                    message = "Remove $displayNumber from balance tracking?",
                                    confirmLabel = "Remove",
                                    onConfirm = { onRemoveTeletalk(line.id) }
                                )
                            }
                        )
                    }
                }

                is BalanceDetailTarget.Grameenphone -> {
                    val line = gpLine
                    if (line == null) {
                        Text("Line removed", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        val summary = gpState?.summary
                        val displayNumber = GpDashboardParser.formatMsisdnDisplay(line.msisdn)
                        val metaSubtitle = listOfNotNull(
                            summary?.accountTitle?.takeIf { it.isNotBlank() },
                            summary?.connectionType?.takeIf { it.isNotBlank() }
                        ).joinToString(" • ").ifBlank {
                            if (line.label.isNotBlank()) displayNumber else "Grameenphone MyGP"
                        }
                        SheetHeader(
                            badgeText = "Grameenphone",
                            badgeColor = GpAccent,
                            title = line.label.ifBlank { displayNumber },
                            subtitle = metaSubtitle,
                            fetchedAtMs = summary?.fetchedAtMs ?: line.lastFetchedAtMs
                        )
                        SheetHeroBalance(
                            balance = summary?.mainBalanceText ?: "—",
                            secondary = null
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DetailMetricTile(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.DataUsage,
                                label = "Internet",
                                value = summary?.internetAvailable ?: "—",
                                accent = Color(0xFF0284C7)
                            )
                            DetailMetricTile(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.Call,
                                label = "Voice",
                                value = summary?.voiceDisplay ?: "—",
                                accent = Color(0xFF059669)
                            )
                            DetailMetricTile(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.Sms,
                                label = "SMS",
                                value = summary?.smsDisplay ?: "—",
                                accent = Color(0xFF7C3AED)
                            )
                        }
                        gpState?.errorMessage?.takeIf { it.isNotBlank() }?.let { err ->
                            SheetErrorBanner(message = err)
                        }
                        SheetActionRow(
                            accent = GpAccent,
                            isLoading = gpState?.isLoading == true,
                            reauthLabel = "Re-verify",
                            removeLabel = "Remove",
                            removeIcon = Icons.Default.DeleteOutline,
                            onReload = { onReloadGp(line.id) },
                            onReauth = {
                                onDismiss()
                                onReverifyGp(line.msisdn)
                            },
                            onRemove = {
                                pendingRemoval = PendingBalanceLineRemoval(
                                    title = "Remove Grameenphone Line?",
                                    message = "Remove ${line.label.ifBlank { displayNumber }} from balance tracking?",
                                    confirmLabel = "Remove",
                                    onConfirm = { onRemoveGp(line.id) }
                                )
                            }
                        )
                    }
                }

                is BalanceDetailTarget.Robi -> {
                    val line = robiLine
                    if (line == null) {
                        Text("Line removed", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        val summary = robiState?.summary
                        val displayNumber = CirkleBalanceParser.formatMsisdnDisplay(line.msisdn)
                        SheetHeader(
                            badgeText = "Robi",
                            badgeColor = RobiAccent,
                            title = line.label.ifBlank { displayNumber },
                            subtitle = if (line.label.isNotBlank()) displayNumber else "Robi Digital",
                            fetchedAtMs = summary?.fetchedAtMs ?: line.lastFetchedAtMs
                        )
                        SheetHeroBalance(
                            balance = summary?.mainBalanceDisplay ?: "—",
                            secondary = summary?.balanceValidity?.takeIf { it.isNotBlank() }?.let { "Valid until $it" }
                        )
                        val loyalty = summary?.loyaltyCategory.orEmpty()
                        val pts = summary?.points
                        if (loyalty.isNotBlank() || pts != null) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Default.Star, contentDescription = null, modifier = Modifier.size(16.dp))
                                    val label = buildString {
                                        if (pts != null) append("$pts Points")
                                        if (pts != null && loyalty.isNotBlank()) append(" • ")
                                        if (loyalty.isNotBlank()) append(loyalty)
                                    }
                                    Text(label, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DetailMetricTile(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.DataUsage,
                                label = "Internet",
                                value = summary?.internetBalanceDisplay ?: "—",
                                accent = Color(0xFF0284C7)
                            )
                            DetailMetricTile(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.Call,
                                label = "Voice",
                                value = summary?.voiceBalanceDisplay ?: "—",
                                accent = Color(0xFF059669)
                            )
                            DetailMetricTile(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Default.Sms,
                                label = "SMS",
                                value = summary?.smsBalanceDisplay ?: "—",
                                accent = Color(0xFF7C3AED)
                            )
                        }
                        robiState?.errorMessage?.takeIf { it.isNotBlank() }?.let { err ->
                            SheetErrorBanner(message = err)
                        }
                        SheetActionRow(
                            accent = RobiAccent,
                            isLoading = robiState?.isLoading == true,
                            reauthLabel = "Re-verify",
                            removeLabel = "Remove",
                            removeIcon = Icons.Default.DeleteOutline,
                            onReload = { onReloadRobi(line.id) },
                            onReauth = {
                                onDismiss()
                                onReverifyRobi(line.msisdn)
                            },
                            onRemove = {
                                pendingRemoval = PendingBalanceLineRemoval(
                                    title = "Remove Robi Line?",
                                    message = "Remove ${line.label.ifBlank { displayNumber }} from balance tracking?",
                                    confirmLabel = "Remove",
                                    onConfirm = { onRemoveRobi(line.id) }
                                )
                            }
                        )
                    }
                }
            }
        }
    }

    pendingRemoval?.let { removal ->
        ConfirmDeleteDialog(
            title = removal.title,
            message = removal.message,
            confirmLabel = removal.confirmLabel,
            confirmTestTag = "confirm_remove_balance_line_button",
            dismissTestTag = "cancel_remove_balance_line_button",
            onConfirm = {
                removal.onConfirm()
                pendingRemoval = null
                onDismiss()
            },
            onDismiss = { pendingRemoval = null }
        )
    }
}

@Composable
private fun SheetHeader(
    badgeText: String,
    badgeColor: Color,
    title: String,
    subtitle: String,
    fetchedAtMs: Long
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = badgeColor.copy(alpha = 0.16f)
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = badgeColor,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (fetchedAtMs > 0L) {
            val rel = DateUtils.getRelativeTimeSpanString(
                fetchedAtMs,
                System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS
            )
            Text(
                text = "Updated $rel",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SheetHeroBalance(
    balance: String,
    secondary: String?
) {
    Column {
        Text(
            text = "Main Balance",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = balance,
            style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.ExtraBold)
        )
        if (!secondary.isNullOrBlank()) {
            Text(
                text = secondary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DetailMetricTile(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    label: String,
    value: String,
    accent: Color
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = label, tint = accent, modifier = Modifier.size(13.dp))
            }
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun DetailPackRow(pack: MyBlBalancePack) {
    val accent = when (pack.category) {
        MyBlBalanceCategory.MAIN -> BanglalinkDetailAccent
        MyBlBalanceCategory.INTERNET -> Color(0xFF0284C7)
        MyBlBalanceCategory.VOICE -> Color(0xFF059669)
        MyBlBalanceCategory.SMS -> Color(0xFF7C3AED)
        MyBlBalanceCategory.LOAN -> MaterialTheme.colorScheme.error
        MyBlBalanceCategory.OTHER -> MaterialTheme.colorScheme.primary
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = pack.title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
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
        Spacer(Modifier.width(8.dp))
        Text(
            text = pack.amountText,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = accent
        )
    }
}

@Composable
private fun SheetErrorBanner(message: String) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(12.dp)
        )
    }
}

@Composable
private fun SheetActionRow(
    accent: Color,
    isLoading: Boolean,
    reauthLabel: String,
    removeLabel: String,
    removeIcon: ImageVector,
    onReload: () -> Unit,
    onReauth: () -> Unit,
    onRemove: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GlassAdaptiveButton(
            onClick = onReload,
            enabled = !isLoading,
            accentColor = accent,
            modifier = Modifier
                .weight(1f)
                .minimumInteractiveComponentSize()
                .testTag("sheet_reload_button")
        ) {
            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (isLoading) "Loading..." else "Reload")
        }
        GlassAdaptiveButton(
            onClick = onReauth,
            outlined = true,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("sheet_reauth_button")
        ) {
            Text(reauthLabel)
        }
        TextButton(
            onClick = onRemove,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("sheet_remove_button")
        ) {
            Icon(removeIcon, contentDescription = removeLabel, modifier = Modifier.size(18.dp))
        }
    }
}
