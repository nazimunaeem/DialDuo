package com.ipdial.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState
import com.ipdial.ui.SipViewModel
import com.ipdial.ui.screens.call.formatDuration
import com.ipdial.ui.theme.EndRed
import kotlinx.coroutines.delay

@Composable
fun OngoingCallBanner(
    vm: SipViewModel,
    session: CallSession,
    onTapBanner: () -> Unit,
    onEndCall: () -> Unit,
    modifier: Modifier = Modifier
) {
    val contacts by vm.contacts.collectAsState()
    val contact = remember(session.remoteUri, contacts) {
        val cleanNumber = vm.cleanUri(session.remoteUri)
        if (cleanNumber.count { it.isDigit() } < 3) null else vm.findContactByNumber(cleanNumber, contacts)
    }
    var fallbackContact by remember(session.remoteUri) { mutableStateOf<com.ipdial.data.model.Contact?>(null) }
    LaunchedEffect(session.remoteUri, contact) {
        if (contact == null) {
            val cleanNumber = vm.cleanUri(session.remoteUri)
            if (cleanNumber.count { it.isDigit() } >= 3) {
                fallbackContact = vm.lookupDeviceContact(cleanNumber)
            }
        } else {
            fallbackContact = null
        }
    }
    val displayName = (contact ?: fallbackContact)?.name
        ?: vm.cleanDisplayName(session.remoteDisplayName, session.remoteUri)

    val isActive = session.state == CallState.CONFIRMED
    var elapsedSeconds by remember(session.callId) {
        val startMs = com.ipdial.service.activeCallStartTime
        val initial = if (isActive && startMs > 0L) {
            ((System.currentTimeMillis() - startMs) / 1000L).coerceAtLeast(0L)
        } else 0L
        mutableLongStateOf(initial)
    }

    LaunchedEffect(session.callId, session.state) {
        if (session.state != CallState.CONFIRMED) {
            elapsedSeconds = 0L
            return@LaunchedEffect
        }
        val anchorFallback = com.ipdial.service.activeCallStartTime.takeIf { it > 0L }
            ?: System.currentTimeMillis()
        while (true) {
            val anchor = com.ipdial.service.activeCallStartTime.takeIf { it > 0L } ?: anchorFallback
            elapsedSeconds = ((System.currentTimeMillis() - anchor) / 1000L).coerceAtLeast(0L)
            delay(500)
        }
    }

    val statusText = when {
        session.isOnHold -> "On Hold • ${formatDuration(elapsedSeconds)}"
        session.state == CallState.CONFIRMED -> "Ongoing • ${formatDuration(elapsedSeconds)}"
        session.state == CallState.CALLING -> "Calling…"
        session.state == CallState.EARLY -> "Ringing…"
        session.state == CallState.CONNECTING -> "Connecting…"
        else -> "In Call"
    }

    val pulseTransition = rememberInfiniteTransition(label = "banner_pulse")
    val dotAlpha by pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "banner_dot_alpha"
    )

    val bannerBrush = if (session.isOnHold) {
        Brush.horizontalGradient(listOf(Color(0xFFB4690E), Color(0xFFD98218)))
    } else {
        Brush.horizontalGradient(listOf(Color(0xFF157A4C), Color(0xFF1E9B63)))
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(bannerBrush)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(onClick = onTapBanner)
                .testTag("ongoing_call_banner")
                .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.20f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (session.isOnHold) Icons.Default.Pause else Icons.Default.Call,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier
                        .size(16.dp)
                        .alpha(if (session.isOnHold) 1f else dotAlpha)
                )
            }

            Spacer(Modifier.width(10.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (session.lineLabel.isNotBlank()) "$statusText • ${session.lineLabel}" else "$statusText • Tap to return",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.90f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(
                modifier = Modifier
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .clickable(onClick = onEndCall)
                    .testTag("ongoing_call_banner_end_button"),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = EndRed
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CallEnd,
                            contentDescription = "End call",
                            tint = Color.White,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "End",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}
