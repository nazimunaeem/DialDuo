package com.ipdial.ui.screens.call

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import com.ipdial.ui.components.CallerNameWithTrueNameFlag
import com.ipdial.ui.components.ContactAvatar
import com.ipdial.ui.components.TrueNameSpamBadge
import com.ipdial.ui.theme.EndRed
import com.ipdial.ui.theme.ForestGreen
import com.ipdial.ui.theme.GlassBlurredButtonBackdrop
import com.ipdial.ui.theme.GlassCallBackdrop
import com.ipdial.ui.theme.GlassColoredButtonBackdrop
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
import com.ipdial.ui.theme.LocalIsDarkTheme
import com.ipdial.ui.theme.glassColoredButtonContentColor
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.hypot

internal val MinimalDeclineRed = Color(0xFFDC2626)
internal val MinimalAnswerGreen = Color(0xFF15803D)
internal val MinimalDarkDeclineRed = Color(0xFFE11D48)
internal val MinimalDarkAnswerGreen = Color(0xFF16A34A)
internal val MinimalDarkBackground = Color(0xFF0E1116)
private val MinimalPrimaryText = Color(0xFF1F2229)
private val MinimalSecondaryText = Color(0xFF8A8F99)
private val MinimalAvatarBg = Color(0xFFF1F3F5)

/**
 * Flush bottom-left organic decline pebble extending cleanly to the left & bottom screen edges
 * with generous rightward sweep for comfortable single-handed & right-hand reach.
 */
internal val MinimalDeclineBlobShape = GenericShape { size, _ ->
    val w = size.width
    val h = size.height
    moveTo(0f, h * 0.06f)
    cubicTo(w * 0.28f, 0f, w * 0.56f, h * 0.08f, w * 0.74f, h * 0.25f)
    cubicTo(w * 0.92f, h * 0.43f, w * 1.00f, h * 0.62f, w * 0.96f, h * 0.82f)
    cubicTo(w * 0.93f, h * 0.94f, w * 0.84f, h, w * 0.68f, h)
    lineTo(0f, h)
    close()
}

/**
 * Pebble Swipe decline shape matching Pebble Tap's smooth organic curvature with rounded
 * top-left and bottom-left corners. While ringing, [unseenPx] sits off-screen past the
 * left and bottom edges so the bottom-left corner stays solidly filled; swiping up-and-right
 * glides those rounded organic corners cleanly into view.
 */
internal fun createPebbleSwipeDeclineShape(unseenPx: Float): GenericShape = GenericShape { size, _ ->
    val w = size.width
    val h = size.height
    val u = unseenPx.coerceAtLeast(1f)
    val leftTopY = (h * 0.34f).coerceIn(u * 1.05f, h * 0.44f)
    val leftBottomY = (h * 0.64f).coerceIn(leftTopY + h * 0.12f, h - u * 1.05f)
    val topApexX = maxOf(u * 1.75f, w * 0.34f).coerceAtMost(w * 0.48f)
    val bottomApexX = maxOf(u * 1.65f, w * 0.30f).coerceAtMost(w * 0.46f)

    moveTo(0f, leftTopY)
    cubicTo(
        0f, leftTopY * 0.28f,
        topApexX * 0.38f, 0f,
        topApexX, 0f
    )
    cubicTo(
        w * 0.56f, 0f,
        w * 0.78f, h * 0.16f,
        w * 0.92f, h * 0.40f
    )
    cubicTo(
        w * 1.01f, h * 0.56f,
        w * 0.98f, h * 0.80f,
        w * 0.84f, h * 0.94f
    )
    cubicTo(
        w * 0.74f, h,
        w * 0.56f, h,
        bottomApexX, h
    )
    cubicTo(
        bottomApexX * 0.38f, h,
        0f, h - (h - leftBottomY) * 0.28f,
        0f, leftBottomY
    )
    cubicTo(
        0f, leftBottomY - (leftBottomY - leftTopY) * 0.35f,
        0f, leftTopY + (leftBottomY - leftTopY) * 0.35f,
        0f, leftTopY
    )
    close()
}

internal val MinimalAnswerPebbleShape = GenericShape { size, _ ->
    val w = size.width
    val h = size.height
    moveTo(w * 0.50f, h * 0.04f)
    cubicTo(w * 0.78f, h * 0.04f, w * 0.96f, h * 0.16f, w * 0.96f, h * 0.36f)
    cubicTo(w * 0.96f, h * 0.60f, w * 0.84f, h * 0.84f, w * 0.68f, h * 0.92f)
    cubicTo(w * 0.52f, h * 1.00f, w * 0.36f, h * 0.96f, w * 0.24f, h * 0.86f)
    cubicTo(w * 0.10f, h * 0.74f, w * 0.03f, h * 0.58f, w * 0.04f, h * 0.42f)
    cubicTo(w * 0.05f, h * 0.20f, w * 0.22f, h * 0.04f, w * 0.50f, h * 0.04f)
    close()
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

internal fun clampPebbleDeclineOffset(
    offset: Offset,
    maxDragPx: Float,
    maxBackPx: Float
): Offset = Offset(
    x = offset.x.coerceIn(-maxBackPx, maxDragPx),
    y = offset.y.coerceIn(-maxDragPx, maxBackPx)
)

internal fun clampPebbleAnswerOffset(
    offset: Offset,
    maxDragPx: Float,
    maxBackPx: Float
): Offset = Offset(
    x = offset.x.coerceIn(-maxDragPx, maxBackPx),
    y = offset.y.coerceIn(-maxDragPx, maxBackPx)
)

internal fun resolvePebbleDeclineSwipeDistance(offset: Offset): Float = hypot(
    offset.x.coerceAtLeast(0f),
    (-offset.y).coerceAtLeast(0f)
)

internal fun resolvePebbleAnswerSwipeDistance(offset: Offset): Float = hypot(
    (-offset.x).coerceAtLeast(0f),
    (-offset.y).coerceAtLeast(0f)
)

internal fun resolvePebbleDeclineSwipeVelocity(velocity: Velocity): Float = hypot(
    velocity.x.coerceAtLeast(0f),
    (-velocity.y).coerceAtLeast(0f)
)

internal fun resolvePebbleAnswerSwipeVelocity(velocity: Velocity): Float = hypot(
    (-velocity.x).coerceAtLeast(0f),
    (-velocity.y).coerceAtLeast(0f)
)

internal fun shouldTriggerPebbleSwipe(
    distancePx: Float,
    thresholdPx: Float
): Boolean = distancePx >= thresholdPx

internal fun shouldTriggerPebbleSwipeOrFlick(
    distancePx: Float,
    thresholdPx: Float,
    directionalVelocityPxPerSec: Float,
    velocityThresholdPxPerSec: Float,
    minFlickDistancePx: Float
): Boolean = distancePx >= thresholdPx ||
    (distancePx >= minFlickDistancePx && directionalVelocityPxPerSec >= velocityThresholdPxPerSec)

@Composable
internal fun MinimalIncomingCallContent(
    primaryLabel: String,
    secondaryNumber: String = "",
    lineDetails: String,
    photoUri: Uri?,
    swipeToAct: Boolean = false,
    isTrueName: Boolean = false,
    isSpam: Boolean = false,
    spamScore: Int = 0,
    isForwarded: Boolean = false,
    forwardedNumber: String = "",
    onAnswer: () -> Unit,
    onDecline: () -> Unit
) {
    val glassMode = LocalGlassMode.current
    val isGlass = glassMode != GlassMode.None
    val isQuartz = glassMode == GlassMode.Quartz
    val isDark = LocalIsDarkTheme.current
    val lightSystemBars = if (isGlass) isQuartz else !isDark

    val primaryTextColor = when {
        isQuartz -> Color(0xFF0F172A)
        isGlass || isDark -> Color(0xFFF3F4F6)
        else -> MinimalPrimaryText
    }
    val secondaryTextColor = when {
        isQuartz -> Color(0xFF475569)
        isGlass || isDark -> Color(0xFF9CA3AF)
        else -> MinimalSecondaryText
    }
    val avatarOutlineColor = when {
        isQuartz -> Color.White.copy(alpha = 0.88f)
        isGlass -> Color.White.copy(alpha = 0.34f)
        isDark -> Color(0xFF343B48)
        else -> Color(0xFFD2D6DE)
    }
    val avatarBgColor = when {
        isGlass -> Color.Transparent
        photoUri != null && !isDark -> MinimalAvatarBg
        isDark -> Color(0xFF151922)
        else -> Color.White
    }

    val view = LocalView.current
    DisposableEffect(view, lightSystemBars) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val prevLightStatus = controller?.isAppearanceLightStatusBars
        val prevLightNav = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = lightSystemBars
        controller?.isAppearanceLightNavigationBars = lightSystemBars
        onDispose {
            if (prevLightStatus != null) controller.isAppearanceLightStatusBars = prevLightStatus
            if (prevLightNav != null) controller.isAppearanceLightNavigationBars = prevLightNav
        }
    }

    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val currentOnAnswer by rememberUpdatedState(onAnswer)
    val currentOnDecline by rememberUpdatedState(onDecline)
    val swipeThresholdPx = with(density) { 56.dp.toPx() }
    val minFlickDistancePx = with(density) { 28.dp.toPx() }
    val flickVelocityThresholdPx = with(density) { 520.dp.toPx() }
    val maxDragPx = with(density) { 148.dp.toPx() }
    val maxBackPx = with(density) { 24.dp.toPx() }

    val declineOffset = remember(swipeToAct) { Animatable(Offset.Zero, Offset.VectorConverter) }
    val answerOffset = remember(swipeToAct) { Animatable(Offset.Zero, Offset.VectorConverter) }
    var isDeclineDragging by remember(swipeToAct) { mutableStateOf(false) }
    var isAnswerDragging by remember(swipeToAct) { mutableStateOf(false) }
    var declineTriggered by remember(swipeToAct) { mutableStateOf(false) }
    var answerTriggered by remember(swipeToAct) { mutableStateOf(false) }
    var declineHapticSent by remember { mutableStateOf(false) }
    var answerHapticSent by remember { mutableStateOf(false) }

    LaunchedEffect(declineTriggered) {
        if (declineTriggered) {
            delay(1500L)
            declineTriggered = false
        }
    }
    LaunchedEffect(answerTriggered) {
        if (answerTriggered) {
            delay(1500L)
            answerTriggered = false
        }
    }

    val ringTransition = rememberInfiniteTransition(label = "pebble_ring_anim")
    val answerFloatDp by ringTransition.animateFloat(
        initialValue = 0f,
        targetValue = if (swipeToAct) -10f else 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "answer_float"
    )
    val declineFloatDp by ringTransition.animateFloat(
        initialValue = 0f,
        targetValue = if (swipeToAct) -7f else 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1350, delayMillis = 220, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "decline_float"
    )
    val chevronRiseDp by ringTransition.animateFloat(
        initialValue = 3f,
        targetValue = -6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "chevron_rise"
    )
    val chevronAlpha by ringTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "chevron_alpha"
    )
    val haloScale by ringTransition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.24f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "halo_scale"
    )
    val haloAlpha by ringTransition.animateFloat(
        initialValue = 0.38f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "halo_alpha"
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (isGlass) Modifier else Modifier.background(
                    if (isDark) MinimalDarkBackground else Color.White
                )
            )
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Main).changes.forEach { it.consume() }
                    }
                }
            }
    ) {
        if (isGlass) {
            GlassCallBackdrop(mode = glassMode)
        }

        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val isCompactHeight = (maxHeight - navBottom) < 580.dp
        val avatarSize = if (isCompactHeight) 104.dp else 138.dp
        val topSpacer = if (isCompactHeight) 32.dp else 104.dp

        val declineWidth = minOf(if (isCompactHeight) 202.dp else 238.dp, maxWidth * 0.62f)
        val declineHeight = (if (isCompactHeight) 170.dp else 200.dp) + navBottom
        val answerSize = if (isCompactHeight) 128.dp else 156.dp
        val answerBottomOffset = (if (isCompactHeight) 96.dp else 128.dp) + navBottom

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 32.dp)
                .zIndex(2f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Top
        ) {
            Spacer(Modifier.height(topSpacer))

            Box(
                modifier = Modifier
                    .size(avatarSize)
                    .then(
                        when {
                            photoUri != null -> Modifier.shadow(
                                elevation = 18.dp,
                                shape = CircleShape,
                                ambientColor = Color.Black.copy(alpha = if (isDark || (isGlass && !isQuartz)) 0.45f else 0.16f),
                                spotColor = Color.Black.copy(alpha = if (isDark || (isGlass && !isQuartz)) 0.55f else 0.22f)
                            )
                            else -> Modifier.border(
                                width = 1.5.dp,
                                color = avatarOutlineColor,
                                shape = CircleShape
                            )
                        }
                    )
                    .clip(CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (photoUri == null && isGlass) {
                    GlassBlurredButtonBackdrop(
                        shape = CircleShape,
                        modifier = Modifier.matchParentSize().zIndex(0f),
                        alpha = if (isQuartz) 0.78f else 0.70f
                    )
                }
                ContactAvatar(
                    name = primaryLabel,
                    photoUri = photoUri,
                    size = avatarSize,
                    backgroundColor = avatarBgColor,
                    contentColor = primaryTextColor,
                    modifier = Modifier.zIndex(1f)
                )
            }

            Spacer(Modifier.height(if (isCompactHeight) 16.dp else 28.dp))

            CallerNameWithTrueNameFlag(
                name = primaryLabel,
                isTrueName = isTrueName,
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = if (primaryLabel.length > 16) 24.sp else 28.sp
                ),
                color = primaryTextColor,
                maxLines = 2,
                photoMode = false,
                compactBadge = false
            )

            if (swipeToAct && secondaryNumber.isNotBlank() && secondaryNumber != primaryLabel) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = secondaryNumber,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = secondaryTextColor,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("pebble_caller_number")
                )
            }

            if (lineDetails.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = lineDetails,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Normal
                    ),
                    color = secondaryTextColor,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isForwarded) {
                Spacer(Modifier.height(6.dp))
                ForwardedCallBadge(
                    forwardedNumber = forwardedNumber,
                    photoMode = false
                )
                if (forwardedNumber.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Forwarded from $forwardedNumber",
                        style = MaterialTheme.typography.labelSmall,
                        color = secondaryTextColor,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (isSpam) {
                Spacer(Modifier.height(6.dp))
                TrueNameSpamBadge(spamScore = spamScore, photoMode = false)
            }
        }

        val declineUnseenDp = if (swipeToAct) 42.dp else 0.dp
        val declineUnseenPx = with(density) { declineUnseenDp.toPx() }
        val declineShape = remember(swipeToAct, declineUnseenPx) {
            if (swipeToAct) createPebbleSwipeDeclineShape(declineUnseenPx) else MinimalDeclineBlobShape
        }

        // Flush bottom-left anchor silhouette when Decline pebble is lifted/swiped upward
        if (swipeToAct) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .width(declineWidth + declineUnseenDp)
                    .height(declineHeight + declineUnseenDp)
                    .zIndex(1f)
                    .graphicsLayer {
                        translationX = -declineUnseenPx
                        translationY = declineUnseenPx
                    }
                    .clip(declineShape)
                    .background(
                        (if (isDark) MinimalDarkDeclineRed else MinimalDeclineRed).copy(alpha = 0.22f)
                    )
            )
        }

        // Flush bottom-left Hangup Pebble (Tap or Up & Right Swipe)
        val declineIdlePx = if (swipeToAct && !isDeclineDragging) with(density) { declineFloatDp.dp.toPx() } else 0f
        val declineDistancePx = resolvePebbleDeclineSwipeDistance(declineOffset.value)
        val declineDragProgress = (declineDistancePx / swipeThresholdPx).coerceIn(0f, 1.25f)
        val declineReady = shouldTriggerPebbleSwipe(declineDistancePx, swipeThresholdPx)
        val declineTint = if (isGlass) glassColoredButtonContentColor(EndRed) else Color.White

        // Visual pebble (translates/scales freely without moving the pointer-input coordinate space)
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .width(declineWidth + declineUnseenDp)
                .height(declineHeight + declineUnseenDp)
                .zIndex(2f)
                .graphicsLayer {
                    val diagonalIdle = declineIdlePx * 0.7f
                    translationX = if (swipeToAct) -declineUnseenPx + declineOffset.value.x - diagonalIdle else 0f
                    translationY = if (swipeToAct) declineUnseenPx + declineOffset.value.y + diagonalIdle else 0f
                    val scale = 1f + declineDragProgress * 0.05f
                    scaleX = scale
                    scaleY = scale
                },
            contentAlignment = Alignment.Center
        ) {
            if (isGlass) {
                GlassColoredButtonBackdrop(
                    color = EndRed,
                    shape = declineShape,
                    edgeBlurRadius = 10.dp,
                    modifier = Modifier.matchParentSize().zIndex(0f)
                )
            } else {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .zIndex(0f)
                        .shadow(8.dp, declineShape)
                        .clip(declineShape)
                        .background(if (isDark) MinimalDarkDeclineRed else MinimalDeclineRed)
                        .border(1.5.dp, Color.White.copy(alpha = if (isDark) 0.24f else 0.34f), declineShape)
                )
            }
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .zIndex(1f)
                    .clip(declineShape)
                    .then(
                        if (!swipeToAct) {
                            Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = ripple(color = declineTint),
                                role = Role.Button,
                                onClick = currentOnDecline
                            )
                        } else Modifier
                    )
                    .then(if (!swipeToAct) Modifier.testTag("incoming_decline_button") else Modifier),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier.padding(
                        start = declineUnseenDp,
                        end = 10.dp,
                        top = if (swipeToAct) 4.dp else 12.dp,
                        bottom = declineUnseenDp + navBottom
                    ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    if (swipeToAct) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowUp,
                            contentDescription = null,
                            tint = declineTint.copy(alpha = if (declineReady) 1f else chevronAlpha),
                            modifier = Modifier
                                .size(20.dp)
                                .graphicsLayer {
                                    rotationZ = 45f
                                    if (!isDeclineDragging) {
                                        val step = with(density) { (chevronRiseDp * 0.7f).dp.toPx() }
                                        translationX = -step
                                        translationY = step
                                    }
                                }
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.CallEnd,
                        contentDescription = "Decline",
                        tint = declineTint,
                        modifier = Modifier.size(if (isCompactHeight) 30.dp else 34.dp)
                    )
                    if (swipeToAct) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (declineReady) "Release" else "Up / Right",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            color = declineTint.copy(alpha = 0.90f)
                        )
                    }
                }
            }
        }

        // Stationary Decline gesture overlay (Pebble Swipe only) so finger coordinates never jitter with graphicsLayer
        if (swipeToAct) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .width(declineWidth + 14.dp)
                    .height(declineHeight + 14.dp)
                    .zIndex(3f)
                    .systemGestureExclusion()
                    .pointerInput(swipeToAct, swipeThresholdPx, minFlickDistancePx, flickVelocityThresholdPx, maxDragPx, maxBackPx) {
                        var snapJob: Job? = null
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            snapJob?.cancel()
                            val velocityTracker = VelocityTracker()
                            velocityTracker.addPosition(down.uptimeMillis, down.position)
                            var rawOffset = Offset.Zero
                            var currentDragOffset = declineOffset.value
                            var dragStarted = false
                            val touchSlop = viewConfiguration.touchSlop * 0.65f
                            isDeclineDragging = true
                            declineHapticSent = shouldTriggerPebbleSwipe(
                                resolvePebbleDeclineSwipeDistance(currentDragOffset),
                                swipeThresholdPx
                            )
                            var liftedCleanly = false
                            try {
                                val pointerId = down.id
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Main)
                                    val change = event.changes.firstOrNull { it.id == pointerId }
                                        ?: event.changes.firstOrNull()
                                    if (change == null) break
                                    if (!change.pressed) {
                                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                                        change.consume()
                                        liftedCleanly = true
                                        break
                                    }
                                    val delta = change.positionChange()
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    change.consume()
                                    if (delta != Offset.Zero) {
                                        rawOffset += delta
                                        if (!dragStarted && rawOffset.getDistance() >= touchSlop) {
                                            dragStarted = true
                                        }
                                        val target = clampPebbleDeclineOffset(
                                            currentDragOffset + delta,
                                            maxDragPx = maxDragPx,
                                            maxBackPx = maxBackPx
                                        )
                                        currentDragOffset = target
                                        val dist = resolvePebbleDeclineSwipeDistance(target)
                                        if (shouldTriggerPebbleSwipe(dist, swipeThresholdPx) && !declineHapticSent) {
                                            declineHapticSent = true
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        }
                                        snapJob?.cancel()
                                        snapJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                            declineOffset.snapTo(target)
                                        }
                                    }
                                }
                            } finally {
                                isDeclineDragging = false
                                val currentDist = resolvePebbleDeclineSwipeDistance(currentDragOffset)
                                val flickVel = if (liftedCleanly) {
                                    resolvePebbleDeclineSwipeVelocity(velocityTracker.calculateVelocity())
                                } else 0f
                                val shouldAct = if (liftedCleanly) {
                                    shouldTriggerPebbleSwipeOrFlick(
                                        distancePx = currentDist,
                                        thresholdPx = swipeThresholdPx,
                                        directionalVelocityPxPerSec = flickVel,
                                        velocityThresholdPxPerSec = flickVelocityThresholdPx,
                                        minFlickDistancePx = minFlickDistancePx
                                    )
                                } else {
                                    shouldTriggerPebbleSwipe(currentDist, swipeThresholdPx)
                                }
                                if (shouldAct && !declineTriggered) {
                                    declineTriggered = true
                                    currentOnDecline()
                                } else {
                                    declineHapticSent = false
                                    snapJob?.cancel()
                                    snapJob = scope.launch {
                                        declineOffset.animateTo(
                                            Offset.Zero,
                                            spring(dampingRatio = Spring.DampingRatioMediumBouncy)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    .semantics {
                        onClick(label = "Swipe up or right to decline call") {
                            currentOnDecline()
                            true
                        }
                    }
                    .testTag("incoming_decline_button")
            )
        }

        // Expanding pulse halo behind Green Answer Pebble while ringing in Pebble Swipe mode
        if (swipeToAct && !isAnswerDragging) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 22.dp, bottom = answerBottomOffset)
                    .size(answerSize)
                    .zIndex(1f)
                    .graphicsLayer {
                        scaleX = haloScale
                        scaleY = haloScale
                        alpha = haloAlpha
                    }
                    .clip(MinimalAnswerPebbleShape)
                    .background(if (isDark) MinimalDarkAnswerGreen else MinimalAnswerGreen)
            )
        }

        // Enlarged Green Answer Pebble (Tap or Up & Left Swipe)
        val answerIdlePx = if (swipeToAct && !isAnswerDragging) with(density) { answerFloatDp.dp.toPx() } else 0f
        val answerDistancePx = resolvePebbleAnswerSwipeDistance(answerOffset.value)
        val answerDragProgress = (answerDistancePx / swipeThresholdPx).coerceIn(0f, 1.25f)
        val answerReady = shouldTriggerPebbleSwipe(answerDistancePx, swipeThresholdPx)
        val answerTint = if (isGlass) glassColoredButtonContentColor(ForestGreen) else Color.White

        // Visual pebble (translates/scales freely without affecting stationary pointer tracking)
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 22.dp, bottom = answerBottomOffset)
                .size(answerSize)
                .zIndex(2f)
                .graphicsLayer {
                    val diagonalIdle = answerIdlePx * 0.7f
                    translationX = if (swipeToAct) answerOffset.value.x + diagonalIdle else 0f
                    translationY = if (swipeToAct) answerOffset.value.y + diagonalIdle else 0f
                    val scale = 1f + answerDragProgress * 0.08f
                    scaleX = scale
                    scaleY = scale
                },
            contentAlignment = Alignment.Center
        ) {
            if (isGlass) {
                GlassColoredButtonBackdrop(
                    color = ForestGreen,
                    shape = MinimalAnswerPebbleShape,
                    edgeBlurRadius = 10.dp,
                    modifier = Modifier.matchParentSize().zIndex(0f)
                )
            } else {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .zIndex(0f)
                        .shadow(10.dp, MinimalAnswerPebbleShape)
                        .clip(MinimalAnswerPebbleShape)
                        .background(if (isDark) MinimalDarkAnswerGreen else MinimalAnswerGreen)
                        .border(1.5.dp, Color.White.copy(alpha = if (isDark) 0.24f else 0.34f), MinimalAnswerPebbleShape)
                )
            }
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .zIndex(1f)
                    .clip(MinimalAnswerPebbleShape)
                    .then(
                        if (!swipeToAct) {
                            Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = ripple(color = answerTint),
                                role = Role.Button,
                                onClick = currentOnAnswer
                            )
                        } else Modifier
                    )
                    .then(if (!swipeToAct) Modifier.testTag("incoming_answer_button") else Modifier),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier.padding(bottom = if (swipeToAct) 0.dp else 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    if (swipeToAct) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowUp,
                            contentDescription = null,
                            tint = answerTint.copy(alpha = if (answerReady) 1f else chevronAlpha),
                            modifier = Modifier
                                .size(20.dp)
                                .graphicsLayer {
                                    rotationZ = -45f
                                    if (!isAnswerDragging) {
                                        val step = with(density) { (chevronRiseDp * 0.7f).dp.toPx() }
                                        translationX = step
                                        translationY = step
                                    }
                                }
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.Call,
                        contentDescription = "Answer",
                        tint = answerTint,
                        modifier = Modifier.size(if (isCompactHeight) 28.dp else 32.dp)
                    )
                    if (swipeToAct) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (answerReady) "Release" else "Up / Left",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            color = answerTint.copy(alpha = 0.90f)
                        )
                    }
                }
            }
        }

        // Stationary Answer gesture overlay (Pebble Swipe only) with generous hit cushion
        if (swipeToAct) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(
                        end = 10.dp,
                        bottom = (answerBottomOffset - 12.dp).coerceAtLeast(0.dp)
                    )
                    .size(answerSize + 24.dp)
                    .zIndex(3f)
                    .systemGestureExclusion()
                    .pointerInput(swipeToAct, swipeThresholdPx, minFlickDistancePx, flickVelocityThresholdPx, maxDragPx, maxBackPx) {
                        var snapJob: Job? = null
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            snapJob?.cancel()
                            val velocityTracker = VelocityTracker()
                            velocityTracker.addPosition(down.uptimeMillis, down.position)
                            var rawOffset = Offset.Zero
                            var currentDragOffset = answerOffset.value
                            var dragStarted = false
                            val touchSlop = viewConfiguration.touchSlop * 0.65f
                            isAnswerDragging = true
                            answerHapticSent = shouldTriggerPebbleSwipe(
                                resolvePebbleAnswerSwipeDistance(currentDragOffset),
                                swipeThresholdPx
                            )
                            var liftedCleanly = false
                            try {
                                val pointerId = down.id
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Main)
                                    val change = event.changes.firstOrNull { it.id == pointerId }
                                        ?: event.changes.firstOrNull()
                                    if (change == null) break
                                    if (!change.pressed) {
                                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                                        change.consume()
                                        liftedCleanly = true
                                        break
                                    }
                                    val delta = change.positionChange()
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    change.consume()
                                    if (delta != Offset.Zero) {
                                        rawOffset += delta
                                        if (!dragStarted && rawOffset.getDistance() >= touchSlop) {
                                            dragStarted = true
                                        }
                                        val target = clampPebbleAnswerOffset(
                                            currentDragOffset + delta,
                                            maxDragPx = maxDragPx,
                                            maxBackPx = maxBackPx
                                        )
                                        currentDragOffset = target
                                        val dist = resolvePebbleAnswerSwipeDistance(target)
                                        if (shouldTriggerPebbleSwipe(dist, swipeThresholdPx) && !answerHapticSent) {
                                            answerHapticSent = true
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        }
                                        snapJob?.cancel()
                                        snapJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                            answerOffset.snapTo(target)
                                        }
                                    }
                                }
                            } finally {
                                isAnswerDragging = false
                                val currentDist = resolvePebbleAnswerSwipeDistance(currentDragOffset)
                                val flickVel = if (liftedCleanly) {
                                    resolvePebbleAnswerSwipeVelocity(velocityTracker.calculateVelocity())
                                } else 0f
                                val shouldAct = if (liftedCleanly) {
                                    shouldTriggerPebbleSwipeOrFlick(
                                        distancePx = currentDist,
                                        thresholdPx = swipeThresholdPx,
                                        directionalVelocityPxPerSec = flickVel,
                                        velocityThresholdPxPerSec = flickVelocityThresholdPx,
                                        minFlickDistancePx = minFlickDistancePx
                                    )
                                } else {
                                    shouldTriggerPebbleSwipe(currentDist, swipeThresholdPx)
                                }
                                if (shouldAct && !answerTriggered) {
                                    answerTriggered = true
                                    currentOnAnswer()
                                } else {
                                    answerHapticSent = false
                                    snapJob?.cancel()
                                    snapJob = scope.launch {
                                        answerOffset.animateTo(
                                            Offset.Zero,
                                            spring(dampingRatio = Spring.DampingRatioMediumBouncy)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    .semantics {
                        onClick(label = "Swipe up or left to answer call") {
                            currentOnAnswer()
                            true
                        }
                    }
                    .testTag("incoming_answer_button")
            )
        }
    }
}
