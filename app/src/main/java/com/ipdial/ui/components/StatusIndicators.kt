package com.ipdial.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ipdial.data.model.HeaderBalanceOptionItem
import com.ipdial.data.model.HeaderBalanceResolver
import com.ipdial.data.model.RegStatus
import com.ipdial.data.model.SipAccount
import com.ipdial.data.sip.MizuBalanceEngine
import com.ipdial.data.sip.MizuBalanceSource
import com.ipdial.data.sip.MizuBalanceTone
import com.ipdial.ui.SipViewModel
import com.ipdial.ui.screens.balance.HeaderBalancePickerSheet
import com.ipdial.ui.theme.GlassDropdownMenu
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
import com.ipdial.ui.theme.glass
import kotlinx.coroutines.delay

val DotGreen = Color(0xFF4CAF50)
val DotRed = Color(0xFFF44336)
val DotAmber = Color(0xFFFF9800)
val DotGrey = Color(0xFF9E9E9E)

val ColorPro = Color(0xFFBC4749) // User requested deep red for Pro accent

@Composable
fun TopBarBalanceChip(
    account: SipAccount?,
    vm: SipViewModel?,
    onClick: (() -> Unit)? = null,
    onReverifySim: ((operatorId: String, msisdn: String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (vm == null) return

    val context = LocalContext.current
    val accounts by vm.accounts.collectAsState()
    val balanceMap by vm.balances.collectAsState()
    val sipBalanceStates by vm.sipBalanceStates.collectAsState()
    val myBlSession by vm.myBlSession.collectAsState()
    val myBlBalance by vm.myBlBalance.collectAsState()
    val gpLines by vm.gpLines.collectAsState()
    val gpStates by vm.gpStates.collectAsState()
    val robiLines by vm.robiLines.collectAsState()
    val robiStates by vm.robiStates.collectAsState()
    val cirkleLines by vm.cirkleLines.collectAsState()
    val cirkleStates by vm.cirkleStates.collectAsState()
    val teletalkLines by vm.teletalkLines.collectAsState()
    val teletalkStates by vm.teletalkStates.collectAsState()
    val selectedKeys by vm.headerBalanceSelections.collectAsState()
    val isCustomized by vm.headerBalanceCustomized.collectAsState()

    val groups = remember(
        accounts,
        balanceMap,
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
            accounts = accounts,
            balances = balanceMap,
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

    val selectedItems = remember(groups, selectedKeys, isCustomized, account?.id) {
        HeaderBalanceResolver.resolveSelectedItems(
            groups = groups,
            selectedKeys = selectedKeys,
            isCustomized = isCustomized,
            activeSipAccountId = account?.id
        )
    }

    val defaultFallbackKeys = remember(groups, account?.id) {
        HeaderBalanceResolver.defaultFallbackKeys(groups, account?.id)
    }

    LaunchedEffect(account?.id, account?.username) {
        if (account != null) {
            vm.fetchBalance(account, context)
        }
    }

    var menuExpanded by remember { mutableStateOf(false) }
    var showPickerSheet by remember { mutableStateOf(false) }

    val distinctSourceCount = remember(selectedItems) {
        selectedItems.map { it.sourceId }.distinct().size
    }

    val expiredSimGroups = remember(groups) {
        HeaderBalanceResolver.expiredSimGroups(groups)
    }
    val hasExpiredSim = expiredSimGroups.isNotEmpty()
    val blinkAlpha = if (hasExpiredSim) {
        val transition = rememberInfiniteTransition(label = "expired_sim_blink")
        val anim by transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.2f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 550),
                repeatMode = RepeatMode.Reverse
            ),
            label = "expired_sim_alpha"
        )
        anim
    } else {
        1f
    }

    val isGlass = LocalGlassMode.current != GlassMode.None
    val shape = RoundedCornerShape(16.dp)

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        BoxWithConstraints(contentAlignment = Alignment.CenterEnd) {
            val itemsPerPage = if (selectedItems.size > 1) 4 else 1
            val pages = remember(selectedItems, itemsPerPage) {
                if (selectedItems.isEmpty()) emptyList()
                else selectedItems.chunked(itemsPerPage)
            }
            var pageIndex by remember(pages.size) { mutableIntStateOf(0) }

            LaunchedEffect(pages.size) {
                if (pages.size > 1) {
                    while (true) {
                        delay(3100L)
                        pageIndex = (pageIndex + 1) % pages.size
                    }
                } else {
                    pageIndex = 0
                }
            }

            Surface(
                shape = shape,
                color = if (isGlass) {
                    Color.Transparent
                } else if (hasExpiredSim) {
                    DotRed.copy(alpha = 0.08f)
                } else {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.09f)
                },
                modifier = Modifier
                    .widthIn(max = maxWidth)
                    .then(if (isGlass) Modifier.glass(shape, borderWidth = 0.5.dp, alpha = 0.45f) else Modifier)
                    .then(
                        if (hasExpiredSim) {
                            Modifier.border(
                                width = 1.dp,
                                color = DotRed.copy(alpha = 0.85f * blinkAlpha),
                                shape = shape
                            )
                        } else {
                            Modifier
                        }
                    )
                    .clip(shape)
                    .clickable {
                        vm.refreshHeaderSelectedBalances(context)
                        menuExpanded = true
                    }
                    .testTag("top_bar_balance_chip")
            ) {
                if (selectedItems.isEmpty()) {
                    if (hasExpiredSim) {
                        val tags = expiredSimGroups.map { it.shortTag }.distinct().joinToString("/")
                        Row(
                            modifier = Modifier
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .graphicsLayer { alpha = blinkAlpha }
                                .testTag("header_expired_sim_badge"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.WarningAmber,
                                contentDescription = "SIM session expired, tap to re-verify",
                                tint = DotRed,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (tags.isNotBlank()) "$tags !" else "!",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                ),
                                color = DotRed,
                                maxLines = 1
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = "Select header balances",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Balance",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp
                                ),
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1
                            )
                        }
                    }
                } else {
                    val safePage = pageIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                    val currentPage = pages[safePage]
                    val isMultiRow = currentPage.size > 2
                    val visibleExpiredSourceIds = currentPage.filter { it.requiresReauth }.map { it.sourceId }.toSet()
                    val hiddenExpiredGroups = expiredSimGroups.filter { it.sourceId !in visibleExpiredSourceIds }

                    Column(
                        modifier = Modifier.padding(
                            horizontal = 9.dp,
                            vertical = if (isMultiRow || pages.size > 1) 4.dp else 6.dp
                        ),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AnimatedContent(
                                targetState = currentPage,
                                transitionSpec = {
                                    (slideInVertically { it / 2 } + fadeIn()) togetherWith
                                        (slideOutVertically { -it / 2 } + fadeOut())
                                },
                                label = "header_balance_ticker"
                            ) { visibleItems ->
                                val rows = visibleItems.chunked(2)
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                    horizontalAlignment = Alignment.End
                                ) {
                                    rows.forEach { rowItems ->
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            rowItems.forEach { item ->
                                                HeaderBalanceChipEntry(
                                                    item = item,
                                                    showSourceTag = item.isSim || distinctSourceCount > 1,
                                                    compact = visibleItems.size > 2,
                                                    blinkAlpha = if (item.requiresReauth) blinkAlpha else 1f
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (hiddenExpiredGroups.isNotEmpty() || visibleExpiredSourceIds.isNotEmpty()) {
                                val badgeLabel = if (hiddenExpiredGroups.isNotEmpty()) {
                                    hiddenExpiredGroups.map { it.shortTag }.distinct().joinToString("/") + " !"
                                } else {
                                    null
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    modifier = Modifier
                                        .graphicsLayer { alpha = blinkAlpha }
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(DotRed.copy(alpha = 0.16f))
                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                        .testTag("header_expired_sim_badge")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.WarningAmber,
                                        contentDescription = "Session expired, tap to re-verify",
                                        tint = DotRed,
                                        modifier = Modifier.size(11.dp)
                                    )
                                    if (badgeLabel != null) {
                                        Text(
                                            text = badgeLabel,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 9.sp
                                            ),
                                            color = DotRed,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }

                        if (pages.size > 1) {
                            Spacer(Modifier.height(2.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val dotCount = pages.size.coerceAtMost(6)
                                val activeDot = safePage % dotCount
                                repeat(dotCount) { dotIdx ->
                                    Box(
                                        modifier = Modifier
                                            .size(width = if (dotIdx == activeDot) 7.dp else 3.dp, height = 3.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (dotIdx == activeDot) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                            )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        GlassDropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            modifier = Modifier
                .widthIn(min = 232.dp, max = 300.dp)
                .testTag("top_bar_balance_menu")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Header Balances",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                IconButton(
                    onClick = { vm.refreshHeaderSelectedBalances(context) },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh balances",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            if (expiredSimGroups.isNotEmpty()) {
                expiredSimGroups.forEach { expiredGroup ->
                    val opId = HeaderBalanceResolver.operatorIdForSource(expiredGroup.sourceId)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                menuExpanded = false
                                if (onReverifySim != null && opId.isNotBlank()) {
                                    onReverifySim(opId, expiredGroup.rawMsisdn)
                                } else {
                                    onClick?.invoke()
                                }
                            }
                            .background(DotRed.copy(alpha = 0.11f))
                            .padding(horizontal = 14.dp, vertical = 9.dp)
                            .testTag("top_bar_reverify_${expiredGroup.sourceId}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.WarningAmber,
                            contentDescription = "Session expired",
                            tint = DotRed,
                            modifier = Modifier
                                .size(16.dp)
                                .graphicsLayer { alpha = blinkAlpha }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${expiredGroup.title} (${expiredGroup.subtitle})",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Session expired • Tap to re-verify",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                                maxLines = 1
                            )
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            }

            if (selectedItems.isEmpty()) {
                Text(
                    text = "No balances ticked. Choose Main, Data, Minutes, or SMS below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            } else {
                selectedItems.forEach { item ->
                    val accent = Color(item.accentHex)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = accent.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = item.shortTag,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp
                                    ),
                                    color = accent,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }
                            Text(
                                text = item.metric.label,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = item.fullValue,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            DropdownMenuItem(
                text = { Text("Select Balances (Tick)") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Checklist,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                },
                onClick = {
                    menuExpanded = false
                    showPickerSheet = true
                },
                modifier = Modifier.testTag("top_bar_balance_pick_item")
            )

            if (onClick != null) {
                DropdownMenuItem(
                    text = { Text("Open Balances Tab") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onClick()
                    },
                    modifier = Modifier.testTag("top_bar_balance_open_tab_item")
                )
            }
        }
    }

    if (showPickerSheet) {
        HeaderBalancePickerSheet(
            groups = groups,
            selectedKeys = selectedKeys,
            isCustomized = isCustomized,
            activeSipAccountId = account?.id,
            onToggleKey = { key ->
                vm.toggleHeaderBalanceSelection(key, defaultFallbackKeys)
            },
            onSelectKeys = { keys ->
                vm.saveHeaderBalanceSelections(keys)
            },
            onRefreshAll = {
                vm.refreshAllBalances()
            },
            onDismiss = { showPickerSheet = false }
        )
    }
}

@Composable
private fun HeaderBalanceChipEntry(
    item: HeaderBalanceOptionItem,
    showSourceTag: Boolean,
    compact: Boolean = false,
    blinkAlpha: Float = 1f
) {
    val accent = if (item.requiresReauth) DotRed else Color(item.accentHex)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(if (compact) 5.dp else 6.dp)
                .graphicsLayer { alpha = blinkAlpha }
                .clip(CircleShape)
                .background(accent)
        )
        if (showSourceTag) {
            Text(
                text = if (item.requiresReauth) "${item.shortTag}!" else item.shortTag,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = if (compact) 9.sp else 10.sp
                ),
                color = accent,
                maxLines = 1,
                modifier = if (item.requiresReauth) Modifier.graphicsLayer { alpha = blinkAlpha } else Modifier
            )
        }
        Text(
            text = item.compactValue,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Bold,
                fontSize = if (compact) 11.sp else 12.sp
            ),
            color = if (item.requiresReauth) DotRed else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun TopBarAccountIndicator(
    accounts: List<SipAccount>,
    vm: SipViewModel? = null,
    onClick: (() -> Unit)? = null,
    showName: Boolean = false,
    modifier: Modifier = Modifier
) {
    val vmActiveAccount by (vm?.activeAccount?.collectAsState() ?: remember { mutableStateOf(null) })
    val activeAccount = vmActiveAccount ?: accounts.firstOrNull { it.isEnabled } ?: accounts.firstOrNull()

    val regDotColor = when {
        activeAccount != null -> when (activeAccount.regStatus) {
            RegStatus.REGISTERED  -> DotGreen
            RegStatus.REGISTERING -> DotAmber
            RegStatus.ERROR       -> DotRed
            else                  -> DotGrey
        }
        accounts.any { it.regStatus == RegStatus.REGISTERED }    -> DotGreen
        accounts.any { it.regStatus == RegStatus.REGISTERING }   -> DotAmber
        accounts.any { it.regStatus == RegStatus.ERROR }         -> DotRed
        else                                                      -> DotGrey
    }

    if (activeAccount == null) return

    val isGlass = LocalGlassMode.current != GlassMode.None
    val chipShape = RoundedCornerShape(14.dp)
    Surface(
        shape = chipShape,
        color = Color.Transparent,
        modifier = modifier
            .then(if (isGlass && showName) Modifier.glass(chipShape, borderWidth = 0.5.dp, alpha = 0.40f) else Modifier)
            .clip(chipShape)
            .then(if (onClick != null) Modifier.clickable { onClick.invoke() } else Modifier)
            .testTag("top_bar_account_indicator")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = if (showName) 6.dp else 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (showName) {
                Text(
                    text = activeAccount.displayName.ifBlank { activeAccount.username },
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 96.dp)
                )
                Spacer(Modifier.width(6.dp))
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(16.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(regDotColor.copy(alpha = 0.25f))
                )
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(regDotColor)
                )
            }
        }
    }
}

@Composable
fun EmptyState(message: String, icon: ImageVector = Icons.Default.Info) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            textAlign = TextAlign.Center
        )
    }
}

@Composable
fun RegStatusIndicator(
    accounts: List<SipAccount>,
    vm: SipViewModel? = null,
    showAccountInfo: SipAccount? = null
) {
    val vmActiveAccount by (vm?.activeAccount?.collectAsState() ?: remember { mutableStateOf(null) })
    val activeAccount = showAccountInfo ?: vmActiveAccount ?: accounts.firstOrNull { it.isEnabled } ?: accounts.firstOrNull()

    val regDotColor = when {
        activeAccount != null -> when (activeAccount.regStatus) {
            RegStatus.REGISTERED  -> DotGreen
            RegStatus.REGISTERING -> DotAmber
            RegStatus.ERROR       -> DotRed
            else                  -> DotGrey
        }
        accounts.any { it.regStatus == RegStatus.REGISTERED }    -> DotGreen
        accounts.any { it.regStatus == RegStatus.REGISTERING }   -> DotAmber
        accounts.any { it.regStatus == RegStatus.ERROR }         -> DotRed
        else                                                      -> DotGrey
    }
    val context = LocalContext.current

    Column(
        modifier = Modifier.padding(start = 12.dp),
        horizontalAlignment = Alignment.Start
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(16.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(regDotColor.copy(alpha = 0.2f))
                )
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(regDotColor)
                )
            }
            if (activeAccount != null) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = activeAccount.displayName,
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 140.dp)
                )
            }
        }

        if (activeAccount != null && vm != null) {
            val balanceMap by vm.balances.collectAsState()
            val sipBalanceStates by vm.sipBalanceStates.collectAsState()
            val sipState = sipBalanceStates[activeAccount.id]
            val rawBalance = sipState?.balanceText ?: balanceMap[activeAccount.id]

            val (displayBalance, tone) = remember(sipState?.amount, sipState?.currency, rawBalance) {
                when {
                    sipState?.amount != null -> {
                        MizuBalanceEngine.formatBalanceDisplay(
                            sipState.amount,
                            sipState.currency,
                            compact = true
                        ) to MizuBalanceEngine.classifyTone(sipState.amount)
                    }
                    !rawBalance.isNullOrBlank() && rawBalance.trim() != "—" -> {
                        val parsed = MizuBalanceEngine.parseRawBalancePayload(
                            rawBalance,
                            MizuBalanceSource.HTTPS_URL
                        )
                        if (parsed != null) {
                            parsed.compactText to parsed.tone
                        } else {
                            rawBalance.trim() to MizuBalanceTone.NEUTRAL
                        }
                    }
                    else -> "..." to MizuBalanceTone.NEUTRAL
                }
            }
            val chipFg = when (tone) {
                MizuBalanceTone.CRITICAL -> Color(0xFFDC2626)
                MizuBalanceTone.LOW -> Color(0xFFD97706)
                MizuBalanceTone.NORMAL -> Color(0xFF059669)
                MizuBalanceTone.NEUTRAL -> MaterialTheme.colorScheme.primary
            }

            LaunchedEffect(activeAccount.id) {
                vm.fetchBalance(activeAccount, context)
            }

            Row(
                modifier = Modifier
                    .padding(top = 1.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(chipFg.copy(alpha = 0.12f))
                    .clickable {
                        vm.fetchBalance(activeAccount, context)
                    }
                    .padding(horizontal = 6.dp, vertical = 2.dp)
                    .widthIn(min = 52.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = displayBalance,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = chipFg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
