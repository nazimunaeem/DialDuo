package com.ipdial.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import com.ipdial.NavDest
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState
import com.ipdial.ui.theme.GlassBlurredButtonBackdrop
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
import kotlinx.coroutines.launch
import kotlin.math.abs

data class PillNavItem(
    val title: String,
    val icon: ImageVector,
    val route: String
)

@Composable
fun FloatingPillNavBar(
    navController: NavController,
    pagerState: PagerState,
    currentRoute: String,
    callSession: CallSession?,
    showFullIncomingScreen: Boolean,
    messagesTabEnabled: Boolean = false,
    unreadSmsCount: Int = 0,
    onOpenMenu: () -> Unit,
    modifier: Modifier = Modifier
) {
    val coroutineScope = rememberCoroutineScope()
    val isMainScreen = currentRoute == NavDest.Home.route ||
            currentRoute == NavDest.Keypad.route ||
            currentRoute == NavDest.Contacts.route ||
            currentRoute == NavDest.Messages.route ||
            currentRoute == NavDest.Balance.route

    if (!isMainScreen) return

    val items = remember(messagesTabEnabled) {
        buildList {
            add(PillNavItem("Recents", Icons.Default.Home, NavDest.Home.route))
            add(PillNavItem("Keypad", Icons.Default.Dialpad, NavDest.Keypad.route))
            add(PillNavItem("Contacts", Icons.Default.Contacts, NavDest.Contacts.route))
            if (messagesTabEnabled) {
                add(PillNavItem("Messages", Icons.Default.Sms, NavDest.Messages.route))
            }
            add(PillNavItem("Balance", Icons.Default.AccountBalanceWallet, NavDest.Balance.route))
        }
    }
    val tabCount = items.size
    val maxIndex = (tabCount - 1).coerceAtLeast(1).toFloat()

    val glassMode = LocalGlassMode.current
    val isGlass = glassMode != GlassMode.None
    val isQuartz = glassMode == GlassMode.Quartz

    val containerShape = RoundedCornerShape(28.dp)
    val containerBgColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)
    val borderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.18f)

    val activeIndicatorBg = when {
        isQuartz -> Color.White.copy(alpha = 0.88f)
        isGlass -> Color(0xFF2563EB).copy(alpha = 0.42f)
        else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
    }

    val activeContentColor = when {
        isQuartz -> Color(0xFF1D4ED8)
        isGlass -> Color.White
        else -> MaterialTheme.colorScheme.primary
    }

    val inactiveContentColor = when {
        isQuartz -> Color(0xFF1E293B).copy(alpha = 0.85f)
        isGlass -> Color.White.copy(alpha = 0.88f)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    // Continuous page position for sliding animations
    val scrollPosition = if (isMainScreen) {
        (pagerState.currentPage + pagerState.currentPageOffsetFraction).coerceIn(0f, maxIndex)
    } else {
        when (currentRoute) {
            NavDest.Home.route -> 0f
            NavDest.Keypad.route -> 1f
            NavDest.Contacts.route -> 2f
            NavDest.Messages.route -> if (messagesTabEnabled) 3f else 0f
            NavDest.Balance.route -> maxIndex
            else -> 0f
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 1. Compact Main Navigation Pill with Sliding Background Indicator
        Box(
            modifier = Modifier
                .width(if (messagesTabEnabled) 262.dp else 216.dp)
                .height(50.dp)
        ) {
            if (isGlass) {
                GlassBlurredButtonBackdrop(
                    shape = containerShape,
                    modifier = Modifier.matchParentSize().zIndex(0f),
                    alpha = 0.68f,
                    fillBlurRadius = 11.dp,
                    edgeBlurRadius = 16.dp,
                    rimBlurRadius = 3.dp
                )
            }
            Surface(
                modifier = Modifier
                    .matchParentSize()
                    .zIndex(1f)
                    .then(
                        if (isGlass) {
                            Modifier
                        } else {
                            Modifier
                                .shadow(
                                    elevation = 10.dp,
                                    shape = containerShape,
                                    ambientColor = Color.Black.copy(alpha = 0.12f),
                                    spotColor = Color.Black.copy(alpha = 0.18f)
                                )
                                .clip(containerShape)
                                .background(containerBgColor)
                                .border(1.dp, borderColor, containerShape)
                        }
                    ),
                shape = containerShape,
                color = Color.Transparent,
                tonalElevation = 0.dp
            ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(4.dp)
            ) {
                val tabWidth = maxWidth / tabCount.toFloat()

                // Sliding Indicator Capsule
                Box(
                    modifier = Modifier
                        .offset(x = tabWidth * scrollPosition)
                        .width(tabWidth)
                        .fillMaxHeight()
                        .then(
                            if (isQuartz) {
                                Modifier
                                    .shadow(
                                        elevation = 3.dp,
                                        shape = RoundedCornerShape(22.dp),
                                        ambientColor = Color(0xFF3B82F6).copy(alpha = 0.14f),
                                        spotColor = Color(0xFF64748B).copy(alpha = 0.12f)
                                    )
                                    .clip(RoundedCornerShape(22.dp))
                                    .background(
                                        Brush.linearGradient(
                                            listOf(
                                                Color.White.copy(alpha = 0.92f),
                                                Color(0xFFE5F0FF).copy(alpha = 0.86f)
                                            )
                                        )
                                    )
                                    .border(
                                        0.9.dp,
                                        Brush.linearGradient(
                                            listOf(
                                                Color.White.copy(alpha = 0.98f),
                                                Color(0xFF93C5FD).copy(alpha = 0.60f),
                                                Color.White.copy(alpha = 0.80f)
                                            )
                                        ),
                                        RoundedCornerShape(22.dp)
                                    )
                            } else if (isGlass) {
                                Modifier
                                    .clip(RoundedCornerShape(22.dp))
                                    .background(
                                        Brush.linearGradient(
                                            listOf(
                                                Color(0xFF3B82F6).copy(alpha = 0.44f),
                                                Color(0xFF1D4ED8).copy(alpha = 0.36f)
                                            )
                                        )
                                    )
                                    .border(
                                        0.9.dp,
                                        Brush.linearGradient(
                                            listOf(
                                                Color.White.copy(alpha = 0.72f),
                                                Color(0xFF60A5FA).copy(alpha = 0.34f),
                                                Color.White.copy(alpha = 0.46f)
                                            )
                                        ),
                                        RoundedCornerShape(22.dp)
                                    )
                            } else {
                                Modifier
                                    .clip(RoundedCornerShape(22.dp))
                                    .background(activeIndicatorBg)
                            }
                        )
                )

                // 3 Nav Icon Items (No text)
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items.forEachIndexed { index, item ->
                        val distance = abs(scrollPosition - index.toFloat()).coerceIn(0f, 1f)
                        val progress = 1f - distance

                        val contentColor = lerp(inactiveContentColor, activeContentColor, progress)
                        val iconSize = (20f + 3f * progress).dp

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .testTag("nav_tab_${item.route}")
                                .clip(RoundedCornerShape(22.dp))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = ripple(bounded = true, radius = 24.dp)
                                ) {
                                    if (isMainScreen) {
                                        coroutineScope.launch {
                                            pagerState.animateScrollToPage(index)
                                        }
                                    } else {
                                        navController.popBackStack(
                                            route = navController.graph.findStartDestination().route ?: NavDest.Home.route,
                                            inclusive = false
                                        )
                                        coroutineScope.launch {
                                            pagerState.scrollToPage(index)
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = item.icon,
                                    contentDescription = item.title,
                                    tint = contentColor,
                                    modifier = Modifier.size(iconSize)
                                )
                                if (item.route == NavDest.Messages.route && unreadSmsCount > 0) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .offset(x = 5.dp, y = (-3).dp)
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.error)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        }

        // 2. Separate Rounded 3-Dot Button Beside the Navigation Pill
        Box(
            modifier = Modifier.size(50.dp),
            contentAlignment = Alignment.Center
        ) {
            if (isGlass) {
                GlassBlurredButtonBackdrop(
                    shape = CircleShape,
                    modifier = Modifier.matchParentSize().zIndex(0f),
                    alpha = 0.68f,
                    fillBlurRadius = 11.dp,
                    edgeBlurRadius = 16.dp,
                    rimBlurRadius = 3.dp
                )
            }
            Surface(
                onClick = onOpenMenu,
                modifier = Modifier
                    .matchParentSize()
                    .zIndex(1f)
                    .testTag("nav_menu_button")
                    .then(
                        if (isGlass) {
                            Modifier
                        } else {
                            Modifier
                                .shadow(
                                    elevation = 10.dp,
                                    shape = CircleShape,
                                    ambientColor = Color.Black.copy(alpha = 0.12f),
                                    spotColor = Color.Black.copy(alpha = 0.18f)
                                )
                                .clip(CircleShape)
                                .background(containerBgColor)
                                .border(1.dp, borderColor, CircleShape)
                        }
                    ),
                shape = CircleShape,
                color = Color.Transparent,
                tonalElevation = 0.dp
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreHoriz,
                        contentDescription = "Menu",
                        tint = inactiveContentColor,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

