package com.ipdial.ui.screens.call

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.ipdial.ui.theme.EndRed
import com.ipdial.ui.theme.ForestGreen
import com.ipdial.ui.theme.GlassBlurredButtonBackdrop
import com.ipdial.ui.theme.GlassColoredButtonBackdrop
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
import com.ipdial.ui.theme.glassColoredButtonContentColor
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.hypot

/**
 * Pure radial clamp keeping any-direction swipe drag smoothly inside a circle of radius [maxDragPx].
 */
internal fun clampOmniOffset(offset: Offset, maxDragPx: Float): Offset {
    if (maxDragPx <= 0f) return Offset.Zero
    val dist = hypot(offset.x, offset.y)
    if (dist <= maxDragPx || dist == 0f) return offset
    val scale = maxDragPx / dist
    return Offset(offset.x * scale, offset.y * scale)
}

internal fun resolveOmniDistance(offset: Offset): Float = hypot(offset.x, offset.y)

internal fun resolveOmniVelocity(velocity: Velocity): Float = hypot(velocity.x, velocity.y)

internal fun shouldTriggerOmniSwipe(
    distancePx: Float,
    thresholdPx: Float,
    velocityPxPerSec: Float,
    velocityThresholdPxPerSec: Float,
    minFlickDistancePx: Float
): Boolean = distancePx >= thresholdPx ||
    (distancePx >= minFlickDistancePx && velocityPxPerSec >= velocityThresholdPxPerSec)

internal fun clampVerticalAnswerOffset(
    offsetY: Float,
    maxUpPx: Float,
    maxDownPx: Float
): Float = offsetY.coerceIn(-maxUpPx, maxDownPx)

internal fun resolveUpwardSwipeDistance(offsetY: Float): Float = (-offsetY).coerceAtLeast(0f)

internal fun resolveUpwardSwipeVelocity(velocityY: Float): Float = (-velocityY).coerceAtLeast(0f)

internal fun shouldTriggerUpwardSwipe(
    distancePx: Float,
    thresholdPx: Float,
    upwardVelocityPxPerSec: Float,
    velocityThresholdPxPerSec: Float,
    minFlickDistancePx: Float
): Boolean = distancePx >= thresholdPx ||
    (distancePx >= minFlickDistancePx && upwardVelocityPxPerSec >= velocityThresholdPxPerSec)

/**
 * Incoming call style: Red & Green rounded buttons where swiping either button in any direction
 * triggers Decline or Answer. Includes minimal breathing rings, radial threshold feedback,
 * spring settle, and subtle haptics.
 */
@Composable
internal fun OmniSwipeButtonsControls(
    showFullScreenPhoto: Boolean,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    modifier: Modifier = Modifier
) {
    val glassMode = LocalGlassMode.current
    val isGlass = glassMode != GlassMode.None
    val labelColor = resolveIncomingLabelColor(showFullScreenPhoto, isGlass)
    var activeHint by remember { mutableStateOf("Swipe any direction") }

    val pulseTransition = rememberInfiniteTransition(label = "omni_pulse")
    val declineRingScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.42f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "omni_decline_ring_scale"
    )
    val declineRingAlpha by pulseTransition.animateFloat(
        initialValue = 0.34f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "omni_decline_ring_alpha"
    )
    val answerRingScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.42f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, delayMillis = 450, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "omni_answer_ring_scale"
    )
    val answerRingAlpha by pulseTransition.animateFloat(
        initialValue = 0.34f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, delayMillis = 450, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "omni_answer_ring_alpha"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 58.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(68.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OmniSwipeRoundButton(
                color = EndRed,
                icon = Icons.Default.CallEnd,
                label = "Decline",
                labelColor = labelColor,
                isGlass = isGlass,
                ringScale = declineRingScale,
                ringAlpha = declineRingAlpha,
                testTag = "incoming_omni_decline_button",
                onDragHintChange = { dragging, ready ->
                    activeHint = when {
                        dragging && ready -> "Release to decline"
                        dragging -> "Keep swiping to decline"
                        else -> "Swipe any direction"
                    }
                },
                onTrigger = onDecline
            )

            OmniSwipeRoundButton(
                color = ForestGreen,
                icon = Icons.Default.Call,
                label = "Answer",
                labelColor = labelColor,
                isGlass = isGlass,
                ringScale = answerRingScale,
                ringAlpha = answerRingAlpha,
                testTag = "incoming_omni_answer_button",
                onDragHintChange = { dragging, ready ->
                    activeHint = when {
                        dragging && ready -> "Release to answer"
                        dragging -> "Keep swiping to answer"
                        else -> "Swipe any direction"
                    }
                },
                onTrigger = onAnswer
            )
        }

        Spacer(Modifier.height(14.dp))
        Text(
            text = activeHint,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.25.sp
            ),
            color = labelColor.copy(alpha = 0.78f),
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun OmniSwipeRoundButton(
    color: Color,
    icon: ImageVector,
    label: String,
    labelColor: Color,
    isGlass: Boolean,
    ringScale: Float,
    ringAlpha: Float,
    testTag: String,
    onDragHintChange: (dragging: Boolean, ready: Boolean) -> Unit,
    onTrigger: () -> Unit
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val currentOnTrigger by rememberUpdatedState(onTrigger)
    val currentOnHintChange by rememberUpdatedState(onDragHintChange)

    val buttonSize = 72.dp
    val maxDragPx = with(density) { 104.dp.toPx() }
    val thresholdPx = with(density) { 52.dp.toPx() }
    val minFlickPx = with(density) { 26.dp.toPx() }
    val velocityThresholdPx = with(density) { 480.dp.toPx() }

    val offset = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var isDragging by remember { mutableStateOf(false) }
    var thresholdHapticSent by remember { mutableStateOf(false) }
    var triggered by remember { mutableStateOf(false) }

    LaunchedEffect(triggered) {
        if (triggered) {
            delay(1500L)
            triggered = false
        }
    }

    val distance = resolveOmniDistance(offset.value)
    val progress = (distance / thresholdPx).coerceIn(0f, 1f)
    val isReady = distance >= thresholdPx
    val buttonScale by animateFloatAsState(
        targetValue = when {
            isReady -> 1.1f
            isDragging -> 1.04f
            else -> 1f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "omni_btn_scale"
    )
    val contentTint = glassColoredButtonContentColor(color)

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(buttonSize)
                .systemGestureExclusion(),
            contentAlignment = Alignment.Center
        ) {
            // Subtle breathing halo when idle
            if (!isDragging) {
                Box(
                    modifier = Modifier
                        .size(buttonSize)
                        .zIndex(0f)
                        .graphicsLayer {
                            scaleX = ringScale
                            scaleY = ringScale
                            alpha = ringAlpha
                        }
                        .clip(CircleShape)
                        .background(color)
                )
            }

            // Home anchor ring showing threshold readiness while dragging
            if (isDragging || distance > 1f) {
                Box(
                    modifier = Modifier
                        .size(buttonSize + 36.dp)
                        .zIndex(0f)
                        .graphicsLayer {
                            val anchorScale = 0.85f + progress * 0.2f
                            scaleX = anchorScale
                            scaleY = anchorScale
                            alpha = (0.14f + progress * 0.28f).coerceIn(0f, 0.45f)
                        }
                        .border(
                            width = if (isReady) 2.dp else 1.25.dp,
                            color = color,
                            shape = CircleShape
                        )
                )
            }

            // Draggable rounded button (any direction 360°)
            Box(
                modifier = Modifier
                    .size(buttonSize)
                    .zIndex(2f)
                    .graphicsLayer {
                        translationX = offset.value.x
                        translationY = offset.value.y
                        scaleX = buttonScale
                        scaleY = buttonScale
                    }
                    .testTag(testTag)
                    .semantics {
                        role = Role.Button
                        contentDescription = "$label, swipe in any direction"
                        onClick(label = label) {
                            if (!triggered) {
                                triggered = true
                                currentOnTrigger()
                            }
                            true
                        }
                    }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val tracker = VelocityTracker()
                            tracker.addPosition(down.uptimeMillis, down.position)
                            isDragging = true
                            thresholdHapticSent = false
                            currentOnHintChange(true, false)
                            var snapJob: Job? = null
                            var totalOffset = Offset.Zero

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    val velocity = tracker.calculateVelocity()
                                    val finalDist = resolveOmniDistance(totalOffset)
                                    val finalVel = resolveOmniVelocity(velocity)
                                    val shouldAct = shouldTriggerOmniSwipe(
                                        distancePx = finalDist,
                                        thresholdPx = thresholdPx,
                                        velocityPxPerSec = finalVel,
                                        velocityThresholdPxPerSec = velocityThresholdPx,
                                        minFlickDistancePx = minFlickPx
                                    )
                                    isDragging = false
                                    currentOnHintChange(false, false)
                                    if (shouldAct && !triggered) {
                                        triggered = true
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        currentOnTrigger()
                                    }
                                    scope.launch {
                                        offset.animateTo(
                                            targetValue = Offset.Zero,
                                            animationSpec = spring(
                                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                                stiffness = Spring.StiffnessMediumLow
                                            )
                                        )
                                    }
                                    break
                                }
                                val delta = change.positionChange()
                                if (delta != Offset.Zero) {
                                    change.consume()
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    totalOffset = clampOmniOffset(totalOffset + delta, maxDragPx)
                                    val currentDist = resolveOmniDistance(totalOffset)
                                    val readyNow = currentDist >= thresholdPx
                                    if (readyNow && !thresholdHapticSent) {
                                        thresholdHapticSent = true
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    } else if (!readyNow) {
                                        thresholdHapticSent = false
                                    }
                                    currentOnHintChange(true, readyNow)
                                    snapJob?.cancel()
                                    val target = totalOffset
                                    snapJob = scope.launch { offset.snapTo(target) }
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                if (isGlass) {
                    GlassColoredButtonBackdrop(
                        color = color,
                        shape = CircleShape,
                        edgeBlurRadius = 10.dp,
                        modifier = Modifier.matchParentSize().zIndex(0f)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .zIndex(0f)
                            .shadow(elevation = if (isReady) 14.dp else 8.dp, shape = CircleShape)
                            .clip(CircleShape)
                            .background(color)
                            .border(
                                width = if (isReady) 2.dp else 1.5.dp,
                                color = Color.White.copy(alpha = if (isReady) 0.72f else 0.38f),
                                shape = CircleShape
                            )
                    )
                }

                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentTint,
                    modifier = Modifier.zIndex(1f).size(30.dp)
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.25.sp
            ),
            color = labelColor
        )
    }
}

/**
 * Incoming call style:
 * - Left: Message button (tap to message / quick reply)
 * - Center: Slightly larger green rounded button (swipe UP to answer)
 * - Right: Red rounded button (tap to decline)
 * Includes minimal breathing bob, rising chevron hint, spring snap-back, and tactile haptics.
 */
@Composable
internal fun TriActionCenterSwipeControls(
    showFullScreenPhoto: Boolean,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    onMessage: () -> Unit,
    modifier: Modifier = Modifier
) {
    val glassMode = LocalGlassMode.current
    val isGlass = glassMode != GlassMode.None
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val currentOnAnswer by rememberUpdatedState(onAnswer)

    val labelColor = resolveIncomingLabelColor(showFullScreenPhoto, isGlass)
    val sideButtonSize = 58.dp
    val centerButtonSize = 78.dp
    val maxUpPx = with(density) { 108.dp.toPx() }
    val maxDownPx = with(density) { 14.dp.toPx() }
    val thresholdPx = with(density) { 54.dp.toPx() }
    val minFlickPx = with(density) { 26.dp.toPx() }
    val velocityThresholdPx = with(density) { 480.dp.toPx() }

    val answerOffsetY = remember { Animatable(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var thresholdHapticSent by remember { mutableStateOf(false) }
    var answered by remember { mutableStateOf(false) }

    LaunchedEffect(answered) {
        if (answered) {
            delay(1500L)
            answered = false
        }
    }

    val upwardDistance = resolveUpwardSwipeDistance(answerOffsetY.value)
    val progress = (upwardDistance / thresholdPx).coerceIn(0f, 1f)
    val isReady = upwardDistance >= thresholdPx

    val idleTransition = rememberInfiniteTransition(label = "tri_action_idle")
    val idleBobDp by idleTransition.animateFloat(
        initialValue = 0f,
        targetValue = -6f,
        animationSpec = infiniteRepeatable(
            animation = tween(1350, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "tri_bob"
    )
    val chevronRiseDp by idleTransition.animateFloat(
        initialValue = 4f,
        targetValue = -6f,
        animationSpec = infiniteRepeatable(
            animation = tween(1150, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "tri_chevron_rise"
    )
    val chevronAlpha by idleTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(1150, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "tri_chevron_alpha"
    )
    val ringScale by idleTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.46f,
        animationSpec = infiniteRepeatable(
            animation = tween(1750, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "tri_ring_scale"
    )
    val ringAlpha by idleTransition.animateFloat(
        initialValue = 0.36f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1750, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "tri_ring_alpha"
    )

    val centerScale by animateFloatAsState(
        targetValue = when {
            isReady -> 1.09f
            isDragging -> 1.04f
            else -> 1f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "tri_center_scale"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 380.dp)
            .navigationBarsPadding()
            .padding(horizontal = 24.dp)
            .padding(bottom = 58.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            // Left: Message (tap)
            TriSideTapButton(
                size = sideButtonSize,
                icon = Icons.AutoMirrored.Filled.Message,
                label = "Message",
                labelColor = labelColor,
                containerColor = if (showFullScreenPhoto) {
                    Color.White.copy(alpha = 0.22f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                },
                iconTint = if (showFullScreenPhoto) {
                    Color.White
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                isColored = false,
                isGlass = isGlass,
                testTag = "incoming_tri_message_button",
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onMessage()
                }
            )

            // Center: Bigger green button (swipe UP to answer)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .size(width = centerButtonSize, height = centerButtonSize + 32.dp)
                        .systemGestureExclusion(),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    // Minimal rising chevron cue above the center green button
                    if (!isDragging) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 2.dp)
                                .graphicsLayer {
                                    translationY = with(density) { chevronRiseDp.dp.toPx() }
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy((-8).dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowUp,
                                contentDescription = null,
                                tint = labelColor.copy(alpha = chevronAlpha * 0.5f),
                                modifier = Modifier.size(18.dp)
                            )
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowUp,
                                contentDescription = null,
                                tint = labelColor.copy(alpha = chevronAlpha),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    // Faint vertical guide capsule while dragging
                    if (isDragging || upwardDistance > 1f) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .size(width = centerButtonSize + 10.dp, height = centerButtonSize + 68.dp)
                                .zIndex(0f)
                                .graphicsLayer {
                                    alpha = (0.14f + progress * 0.2f).coerceIn(0f, 0.35f)
                                }
                                .clip(CircleShape)
                                .background(ForestGreen)
                        )
                    }

                    // Breathing halo when idle
                    if (!isDragging) {
                        Box(
                            modifier = Modifier
                                .size(centerButtonSize)
                                .zIndex(0f)
                                .graphicsLayer {
                                    scaleX = ringScale
                                    scaleY = ringScale
                                    alpha = ringAlpha
                                }
                                .clip(CircleShape)
                                .background(ForestGreen)
                        )
                    }

                    val idleBobPx = if (!isDragging) with(density) { idleBobDp.dp.toPx() } else 0f
                    Box(
                        modifier = Modifier
                            .size(centerButtonSize)
                            .zIndex(2f)
                            .graphicsLayer {
                                translationY = answerOffsetY.value + idleBobPx
                                scaleX = centerScale
                                scaleY = centerScale
                            }
                            .testTag("incoming_tri_answer_button")
                            .semantics {
                                role = Role.Button
                                contentDescription = "Answer, swipe up"
                                onClick(label = "Answer") {
                                    if (!answered) {
                                        answered = true
                                        currentOnAnswer()
                                    }
                                    true
                                }
                            }
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val tracker = VelocityTracker()
                                    tracker.addPosition(down.uptimeMillis, down.position)
                                    isDragging = true
                                    thresholdHapticSent = false
                                    var snapJob: Job? = null
                                    var currentY = 0f

                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) {
                                            tracker.addPosition(change.uptimeMillis, change.position)
                                            val velY = tracker.calculateVelocity().y
                                            val shouldAnswer = shouldTriggerUpwardSwipe(
                                                distancePx = resolveUpwardSwipeDistance(currentY),
                                                thresholdPx = thresholdPx,
                                                upwardVelocityPxPerSec = resolveUpwardSwipeVelocity(velY),
                                                velocityThresholdPxPerSec = velocityThresholdPx,
                                                minFlickDistancePx = minFlickPx
                                            )
                                            isDragging = false
                                            if (shouldAnswer && !answered) {
                                                answered = true
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                currentOnAnswer()
                                            }
                                            scope.launch {
                                                answerOffsetY.animateTo(
                                                    targetValue = 0f,
                                                    animationSpec = spring(
                                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                                        stiffness = Spring.StiffnessMediumLow
                                                    )
                                                )
                                            }
                                            break
                                        }
                                        val dy = change.positionChange().y
                                        if (dy != 0f) {
                                            change.consume()
                                            tracker.addPosition(change.uptimeMillis, change.position)
                                            currentY = clampVerticalAnswerOffset(
                                                offsetY = currentY + dy,
                                                maxUpPx = maxUpPx,
                                                maxDownPx = maxDownPx
                                            )
                                            val readyNow = resolveUpwardSwipeDistance(currentY) >= thresholdPx
                                            if (readyNow && !thresholdHapticSent) {
                                                thresholdHapticSent = true
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            } else if (!readyNow) {
                                                thresholdHapticSent = false
                                            }
                                            snapJob?.cancel()
                                            val target = currentY
                                            snapJob = scope.launch { answerOffsetY.snapTo(target) }
                                        }
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (isGlass) {
                            GlassColoredButtonBackdrop(
                                color = ForestGreen,
                                shape = CircleShape,
                                edgeBlurRadius = 11.dp,
                                modifier = Modifier.matchParentSize().zIndex(0f)
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .zIndex(0f)
                                    .shadow(elevation = if (isReady) 14.dp else 10.dp, shape = CircleShape)
                                    .clip(CircleShape)
                                    .background(ForestGreen)
                                    .border(
                                        width = if (isReady) 2.dp else 1.5.dp,
                                        color = Color.White.copy(alpha = if (isReady) 0.72f else 0.42f),
                                        shape = CircleShape
                                    )
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.Call,
                            contentDescription = null,
                            tint = glassColoredButtonContentColor(ForestGreen),
                            modifier = Modifier.zIndex(1f).size(34.dp)
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = if (isDragging && isReady) "Release" else "Swipe up",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.25.sp
                    ),
                    color = labelColor
                )
            }

            // Right: Decline (tap)
            TriSideTapButton(
                size = sideButtonSize,
                icon = Icons.Default.CallEnd,
                label = "Decline",
                labelColor = labelColor,
                containerColor = EndRed,
                iconTint = glassColoredButtonContentColor(EndRed),
                isColored = true,
                isGlass = isGlass,
                testTag = "incoming_tri_decline_button",
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onDecline()
                }
            )
        }
    }
}

@Composable
private fun TriSideTapButton(
    size: Dp,
    icon: ImageVector,
    label: String,
    labelColor: Color,
    containerColor: Color,
    iconTint: Color,
    isColored: Boolean,
    isGlass: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier.size(size),
            contentAlignment = Alignment.Center
        ) {
            if (isGlass) {
                if (isColored) {
                    GlassColoredButtonBackdrop(
                        color = containerColor,
                        shape = CircleShape,
                        edgeBlurRadius = 9.dp,
                        modifier = Modifier.matchParentSize().zIndex(0f)
                    )
                } else {
                    GlassBlurredButtonBackdrop(
                        shape = CircleShape,
                        modifier = Modifier.matchParentSize().zIndex(0f),
                        alpha = 0.78f
                    )
                }
            }
            IconButton(
                onClick = onClick,
                modifier = Modifier
                    .matchParentSize()
                    .zIndex(1f)
                    .then(
                        if (isGlass) {
                            Modifier.clip(CircleShape)
                        } else {
                            Modifier
                                .shadow(if (isColored) 8.dp else 4.dp, CircleShape)
                                .clip(CircleShape)
                                .background(containerColor)
                                .border(
                                    1.25.dp,
                                    Color.White.copy(alpha = if (isColored) 0.38f else 0.25f),
                                    CircleShape
                                )
                        }
                    )
                    .testTag(testTag)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = iconTint,
                    modifier = Modifier.size(25.dp)
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.25.sp
            ),
            color = labelColor
        )
    }
}

@Composable
private fun resolveIncomingLabelColor(showFullScreenPhoto: Boolean, isGlass: Boolean): Color = when {
    showFullScreenPhoto -> Color.White.copy(alpha = 0.94f)
    isGlass -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.90f)
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}
