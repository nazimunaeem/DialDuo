package com.ipdial.ui.screens.call

import android.net.Uri
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Hd
import androidx.compose.material.icons.filled.PhoneForwarded
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ipdial.data.model.CallState
import com.ipdial.service.CallPresentationPolicy
import kotlinx.coroutines.delay

@Composable
fun HdAudioBadge(
    label: String = "HD",
    photoMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val containerColor = if (photoMode) {
        Color.White.copy(alpha = 0.22f)
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val contentColor = if (photoMode) {
        Color.White
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }
    val border = if (photoMode) {
        BorderStroke(1.dp, Color.White.copy(alpha = 0.45f))
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
    }

    Surface(
        modifier = modifier
            .testTag("hd_audio_badge")
            .semantics { contentDescription = "$label Voice active" },
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
        border = border
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Hd,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(15.dp)
            )
            if (label != "HD") {
                Text(
                    text = label.removePrefix("HD · ").removePrefix("HD"),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.4.sp
                    ),
                    color = contentColor
                )
            }
        }
    }
}

@Composable
fun CompactHdBadge(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier
            .testTag("call_history_hd_badge")
            .semantics { contentDescription = "HD Audio" },
        shape = RoundedCornerShape(4.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f),
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
    ) {
        Text(
            text = "HD",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.3.sp
            ),
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
        )
    }
}

@Composable
fun ForwardedCallBadge(
    label: String = "Forwarded",
    forwardedNumber: String = "",
    photoMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val containerColor = if (photoMode) {
        Color.White.copy(alpha = 0.22f)
    } else {
        MaterialTheme.colorScheme.tertiaryContainer
    }
    val contentColor = if (photoMode) {
        Color.White
    } else {
        MaterialTheme.colorScheme.onTertiaryContainer
    }
    val border = if (photoMode) {
        BorderStroke(1.dp, Color.White.copy(alpha = 0.45f))
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f))
    }
    val a11yDescription = com.ipdial.service.sim.CallForwardingHelper.detailLabel(
        isForwarded = true,
        forwardedNumber = forwardedNumber
    ) ?: "Forwarded call"

    Surface(
        modifier = modifier
            .testTag("forwarded_call_badge")
            .semantics { contentDescription = a11yDescription },
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
        border = border
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Default.PhoneForwarded,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.3.sp
                ),
                color = contentColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
fun CompactForwardedBadge(
    forwardedNumber: String = "",
    modifier: Modifier = Modifier
) {
    val a11yDescription = com.ipdial.service.sim.CallForwardingHelper.detailLabel(
        isForwarded = true,
        forwardedNumber = forwardedNumber
    ) ?: "Forwarded call"

    Surface(
        modifier = modifier
            .testTag("call_history_forwarded_badge")
            .semantics { contentDescription = a11yDescription },
        shape = RoundedCornerShape(4.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.85f),
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Icon(
                imageVector = Icons.Default.PhoneForwarded,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(10.dp)
            )
            Text(
                text = "FWD",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.3.sp
                ),
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
fun PulsingStateLabel(
    state: CallState,
    showShadow: Boolean = false,
    textColor: Color? = null,
    showLeadingSpacer: Boolean = true
) {
    val infiniteTransition = rememberInfiniteTransition(label = "statePulse")

    // Keep State<Float> references and read them only inside graphicsLayer so
    // animated alpha updates never recompose text layout at 60-120Hz.
    val alphaState = infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.4f,
        animationSpec = infiniteRepeatable(
            animation = tween(800),
            repeatMode = RepeatMode.Reverse
        ),
        label = "alpha"
    )
    val dot1AlphaState = infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(600, delayMillis = 0),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot1"
    )
    val dot2AlphaState = infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(600, delayMillis = 200),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot2"
    )
    val dot3AlphaState = infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(600, delayMillis = 400),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot3"
    )

    val label = remember(state) {
        when (state) {
            CallState.CALLING -> "Calling"
            CallState.INCOMING -> "Incoming"
            CallState.EARLY -> "Ringing"
            CallState.CONNECTING -> "Connecting"
            else -> ""
        }
    }

    val color = textColor ?: when (state) {
        CallState.INCOMING -> MaterialTheme.colorScheme.primary
        CallState.CONNECTING -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.onBackground
    }

    val baseStyle = MaterialTheme.typography.titleLarge
    val style = remember(baseStyle, showShadow) {
        if (showShadow) baseStyle.copy(shadow = Shadow(Color.Black, Offset(1f, 1f), 4f)) else baseStyle
    }

    Box(contentAlignment = Alignment.Center) {
        Row(
            modifier = Modifier
                .width(IntrinsicSize.Min)
                .graphicsLayer { alpha = alphaState.value },
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showLeadingSpacer) {
                Box(modifier = Modifier.width(24.dp))
            }
            Text(
                text = label,
                style = style,
                color = color
            )
            Box(modifier = Modifier.width(24.dp)) {
                Row {
                    Text(
                        text = ".",
                        style = style,
                        color = color,
                        modifier = Modifier.graphicsLayer { alpha = dot1AlphaState.value }
                    )
                    Text(
                        text = ".",
                        style = style,
                        color = color,
                        modifier = Modifier.graphicsLayer { alpha = dot2AlphaState.value }
                    )
                    Text(
                        text = ".",
                        style = style,
                        color = color,
                        modifier = Modifier.graphicsLayer { alpha = dot3AlphaState.value }
                    )
                }
            }
        }
    }
}

/**
 * Isolated leaf timer for active calls so ticking every second recomposes ONLY this Text
 * instead of the entire CallScreen / CallHeader / CallControls tree.
 */
@Composable
fun CallDurationText(
    callId: Int,
    isActive: Boolean,
    isOnHold: Boolean,
    photoMode: Boolean,
    style: TextStyle,
    color: Color
) {
    var elapsedSeconds by remember(callId) {
        mutableLongStateOf(
            CallPresentationPolicy.computeElapsedSeconds(
                activeCallStartTimeMs = com.ipdial.service.activeCallStartTime,
                nowMs = System.currentTimeMillis()
            )
        )
    }

    LaunchedEffect(callId, isActive) {
        if (!isActive) return@LaunchedEffect
        var fallbackStartMs = com.ipdial.service.activeCallStartTime
        if (fallbackStartMs <= 0L) {
            fallbackStartMs = System.currentTimeMillis()
        }
        while (true) {
            val anchor = com.ipdial.service.activeCallStartTime.takeIf { it > 0L } ?: fallbackStartMs
            val nowMs = System.currentTimeMillis()
            val sec = CallPresentationPolicy.computeElapsedSeconds(
                activeCallStartTimeMs = anchor,
                nowMs = nowMs
            )
            if (sec != elapsedSeconds) {
                elapsedSeconds = sec
            }
            val msIntoSecond = ((nowMs - anchor).coerceAtLeast(0L)) % 1000L
            delay((1000L - msIntoSecond + 15L).coerceIn(150L, 1000L))
        }
    }

    val formatted = formatDuration(elapsedSeconds)
    Text(
        text = if (photoMode && isOnHold) "$formatted • On Hold" else formatted,
        style = style,
        color = color
    )
}

/**
 * Shared full-screen contact photo background with a GPU-only Ken Burns zoom and cached gradient veil.
 */
@Composable
fun FullScreenCallPhotoBackdrop(
    photoUri: Uri?,
    overlayBottomAlpha: Float = 0.82f,
    transitionLabel: String = "fullscreenPhotoZoom"
) {
    if (photoUri == null) return
    val context = LocalContext.current
    val request = remember(photoUri) {
        coil.request.ImageRequest.Builder(context)
            .data(photoUri)
            .crossfade(180)
            .diskCachePolicy(coil.request.CachePolicy.ENABLED)
            .memoryCachePolicy(coil.request.CachePolicy.ENABLED)
            .build()
    }
    val photoTransition = rememberInfiniteTransition(label = transitionLabel)
    val photoScaleState = photoTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "photoScale"
    )

    coil.compose.AsyncImage(
        model = request,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val s = photoScaleState.value
                scaleX = s
                scaleY = s
            }
    )
    Spacer(
        modifier = Modifier
            .fillMaxSize()
            .drawWithCache {
                if (size.width <= 0f || size.height <= 0f) {
                    return@drawWithCache onDrawBehind {}
                }
                val veilBrush = Brush.verticalGradient(
                    colors = listOf(
                        Color.Black.copy(alpha = 0.65f),
                        Color.Black.copy(alpha = 0.35f),
                        Color.Black.copy(alpha = 0.55f),
                        Color.Black.copy(alpha = overlayBottomAlpha)
                    )
                )
                onDrawBehind {
                    drawRect(brush = veilBrush)
                }
            }
    )
}

/**
 * Draw-phase concentric circular ripples expanding outward from a caller avatar.
 * Runs entirely in Canvas onDraw without recomposing or relayouting at 60-120Hz.
 */
@Composable
fun CallRippleRings(
    ringFrameSize: Dp,
    innerSize: Dp,
    ringColor: Color = Color(0xFF35B978),
    transitionLabel: String = "call_ripple"
) {
    val transition = rememberInfiniteTransition(label = transitionLabel)
    val ring1ScaleState = transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.9f,
        animationSpec = infiniteRepeatable(tween(1600), RepeatMode.Restart),
        label = "ring1_scale"
    )
    val ring1AlphaState = transition.animateFloat(
        initialValue = 0.5f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(1600), RepeatMode.Restart),
        label = "ring1_alpha"
    )
    val ring2ScaleState = transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.9f,
        animationSpec = infiniteRepeatable(tween(1600, delayMillis = 800), RepeatMode.Restart),
        label = "ring2_scale"
    )
    val ring2AlphaState = transition.animateFloat(
        initialValue = 0.5f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(1600, delayMillis = 800), RepeatMode.Restart),
        label = "ring2_alpha"
    )

    Canvas(modifier = Modifier.size(ringFrameSize)) {
        val baseRadius = innerSize.toPx() * 0.5f
        val strokePx = 3.dp.toPx()
        val strokeStyle = Stroke(width = strokePx)
        val a1 = ring1AlphaState.value
        if (a1 > 0.01f) {
            drawCircle(
                color = ringColor.copy(alpha = a1),
                radius = baseRadius * ring1ScaleState.value,
                style = strokeStyle
            )
        }
        val a2 = ring2AlphaState.value
        if (a2 > 0.01f) {
            drawCircle(
                color = ringColor.copy(alpha = a2),
                radius = baseRadius * ring2ScaleState.value,
                style = strokeStyle
            )
        }
    }
}

fun formatDuration(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) "%02d:%02d:%02d".format(h, m, s)
    else "%02d:%02d".format(m, s)
}

fun formatHistoryDurationSuffix(missed: Boolean, durationSeconds: Long): String =
    if (missed || durationSeconds <= 0L) "" else " • ${formatDuration(durationSeconds)}"

internal data class FullScreenHeaderSpec(
    val showCardContainer: Boolean,
    val showSecondaryNumber: Boolean,
    val primaryText: String
)

internal fun resolveFullScreenPhotoHeaderSpec(
    photoMode: Boolean,
    displayName: String,
    number: String
): FullScreenHeaderSpec = FullScreenHeaderSpec(
    showCardContainer = !photoMode,
    showSecondaryNumber = !photoMode && number.isNotBlank() && displayName != number,
    primaryText = displayName.ifBlank { number }
)

