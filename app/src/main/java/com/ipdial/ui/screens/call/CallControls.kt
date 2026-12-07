package com.ipdial.ui.screens.call

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.automirrored.filled.CallMerge
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SwapCalls
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.ipdial.data.model.AudioDeviceMode
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.ConferenceUiState
import com.ipdial.ui.theme.EndRed
import com.ipdial.ui.theme.GlassBlurredButtonBackdrop
import com.ipdial.ui.theme.GlassColoredButtonBackdrop
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
import com.ipdial.ui.theme.glassColoredButtonContentColor

private fun resolveAudioIconAndLabel(audioDeviceMode: AudioDeviceMode): Pair<ImageVector, String> =
    when (audioDeviceMode) {
        AudioDeviceMode.SPEAKER -> Icons.AutoMirrored.Filled.VolumeUp to "Speaker"
        AudioDeviceMode.BLUETOOTH -> Icons.Default.Bluetooth to "Bluetooth"
        AudioDeviceMode.EARPIECE -> Icons.Default.PhoneInTalk to "Earpiece"
    }

@Composable
fun CallControls(
    session: CallSession,
    isActive: Boolean,
    showMore: Boolean = false,
    onToggleMore: () -> Unit = {},
    onSpeaker: () -> Unit,
    onHold: () -> Unit = {},
    audioDeviceMode: AudioDeviceMode = AudioDeviceMode.EARPIECE,
    hasBluetoothDevice: Boolean = false,
    photoMode: Boolean = false,
    conferenceState: ConferenceUiState = ConferenceUiState(),
    onAddCall: () -> Unit = {},
    onMerge: () -> Unit = {},
    onSwap: () -> Unit = {},
    onManageParticipants: () -> Unit = {},
    compact: Boolean = false
) {
    val activeBlue = Color(0xFF2563EB)
    val activeGreen = Color(0xFF15803D)
    val activeAmber = Color(0xFFD97706)
    val buttonSize = if (compact) 70.dp else 86.dp
    val iconSize = if (compact) 28.dp else 34.dp
    val rowSpacing = if (compact) 12.dp else 16.dp
    val colSpacing = if (compact) 8.dp else 10.dp
    val count = conferenceState.conferenceParticipants.size

    val (audioIcon, audioLabel) = resolveAudioIconAndLabel(audioDeviceMode)
    val audioDescription = if (hasBluetoothDevice && audioDeviceMode != AudioDeviceMode.BLUETOOTH) {
        "$audioLabel (tap to cycle audio routes, Bluetooth ready)"
    } else {
        audioLabel
    }

    Column(
        modifier = Modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .padding(horizontal = if (compact) 12.dp else 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AnimatedVisibility(
            visible = showMore,
            enter = fadeIn(tween(180)) + expandVertically(tween(220), expandFrom = Alignment.Bottom),
            exit = fadeOut(tween(150)) + shrinkVertically(tween(200), shrinkTowards = Alignment.Bottom)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Extra Row 1: People, Conference, Merge
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(colSpacing),
                    verticalAlignment = Alignment.Top,
                ) {
                    CallControlButton(
                        icon = Icons.Default.Groups,
                        label = if (count >= 2) "People ($count)" else "People",
                        active = conferenceState.isInConference && conferenceState.primaryLeg?.inConference == true,
                        activeColor = activeBlue,
                        enabled = conferenceState.canManageParticipants,
                        modifier = Modifier.weight(1f),
                        photoMode = photoMode,
                        buttonSize = buttonSize,
                        iconSize = iconSize,
                        testTag = "call_control_manage_participants",
                        onClick = onManageParticipants
                    )
                    CallControlButton(
                        icon = Icons.Default.SwapCalls,
                        label = "Conference",
                        enabled = conferenceState.canSwap,
                        activeColor = activeAmber,
                        modifier = Modifier.weight(1f),
                        photoMode = photoMode,
                        buttonSize = buttonSize,
                        iconSize = iconSize,
                        testTag = "call_control_swap",
                        onClick = onSwap
                    )
                    CallControlButton(
                        icon = Icons.AutoMirrored.Filled.CallMerge,
                        label = "Merge",
                        enabled = conferenceState.canMerge,
                        activeColor = activeGreen,
                        modifier = Modifier.weight(1f),
                        photoMode = photoMode,
                        buttonSize = buttonSize,
                        iconSize = iconSize,
                        testTag = "call_control_merge",
                        onClick = onMerge
                    )
                }

                Spacer(Modifier.height(rowSpacing))

                // Extra Row 2 (centered): Add call, Hold
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(colSpacing),
                    verticalAlignment = Alignment.Top,
                ) {
                    Spacer(Modifier.weight(0.5f))
                    CallControlButton(
                        icon = Icons.Default.PersonAdd,
                        label = "Add call",
                        enabled = conferenceState.canAddCall,
                        activeColor = activeBlue,
                        modifier = Modifier.weight(1f),
                        photoMode = photoMode,
                        buttonSize = buttonSize,
                        iconSize = iconSize,
                        testTag = "call_control_add_call",
                        onClick = onAddCall
                    )
                    CallControlButton(
                        icon = if (session.isOnHold) Icons.Default.PlayArrow else Icons.Default.Pause,
                        label = if (session.isOnHold) "Resume" else "Hold",
                        active = session.isOnHold,
                        activeColor = activeAmber,
                        enabled = isActive,
                        modifier = Modifier.weight(1f),
                        photoMode = photoMode,
                        buttonSize = buttonSize,
                        iconSize = iconSize,
                        testTag = "call_control_hold",
                        onClick = onHold
                    )
                    Spacer(Modifier.weight(0.5f))
                }

                Spacer(Modifier.height(rowSpacing))
            }
        }

        // Always visible upper row (centered above Keypad / End / Mute): Audio & More
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(colSpacing),
            verticalAlignment = Alignment.Top,
        ) {
            Spacer(Modifier.weight(0.5f))
            CallControlButton(
                icon = audioIcon,
                label = audioLabel,
                contentDesc = audioDescription,
                active = audioDeviceMode != AudioDeviceMode.EARPIECE,
                activeColor = if (audioDeviceMode == AudioDeviceMode.BLUETOOTH) activeBlue else activeGreen,
                modifier = Modifier.weight(1f),
                photoMode = photoMode,
                buttonSize = buttonSize,
                iconSize = iconSize,
                testTag = "call_control_speaker",
                onClick = onSpeaker
            )
            CallControlButton(
                icon = if (showMore) Icons.Default.KeyboardArrowDown else Icons.Default.MoreHoriz,
                label = "More",
                contentDesc = if (showMore) "Hide extra controls" else "Show more controls",
                active = showMore,
                activeColor = activeBlue,
                modifier = Modifier.weight(1f),
                photoMode = photoMode,
                buttonSize = buttonSize,
                iconSize = iconSize,
                testTag = "call_control_more",
                onClick = onToggleMore
            )
            Spacer(Modifier.weight(0.5f))
        }
    }
}

@Composable
fun RedPillEightControls(
    session: CallSession,
    isActive: Boolean,
    showDialpad: Boolean,
    showMore: Boolean = false,
    onToggleMore: () -> Unit = {},
    audioDeviceMode: AudioDeviceMode = AudioDeviceMode.EARPIECE,
    hasBluetoothDevice: Boolean = false,
    photoMode: Boolean = false,
    conferenceState: ConferenceUiState = ConferenceUiState(),
    onSpeaker: () -> Unit,
    onHold: () -> Unit = {},
    onToggleDialpad: () -> Unit,
    onMute: () -> Unit,
    onAddCall: () -> Unit = {},
    onMerge: () -> Unit = {},
    onSwap: () -> Unit = {},
    onManageParticipants: () -> Unit = {},
    compact: Boolean = false
) {
    val activeBlue = Color(0xFF2563EB)
    val activeGreen = Color(0xFF15803D)
    val activeAmber = Color(0xFFD97706)
    val buttonSize = if (compact) 56.dp else 68.dp
    val iconSize = if (compact) 23.dp else 28.dp
    val rowSpacing = if (compact) 10.dp else 14.dp
    val colSpacing = if (compact) 6.dp else 8.dp
    val count = conferenceState.conferenceParticipants.size

    val (audioIcon, audioLabel) = resolveAudioIconAndLabel(audioDeviceMode)
    val audioDescription = if (hasBluetoothDevice && audioDeviceMode != AudioDeviceMode.BLUETOOTH) {
        "$audioLabel (tap to cycle audio routes, Bluetooth ready)"
    } else {
        audioLabel
    }

    Column(
        modifier = Modifier
            .widthIn(max = 440.dp)
            .fillMaxWidth()
            .padding(horizontal = if (compact) 10.dp else 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AnimatedVisibility(
            visible = showMore,
            enter = fadeIn(tween(180)) + expandVertically(tween(220), expandFrom = Alignment.Bottom),
            exit = fadeOut(tween(150)) + shrinkVertically(tween(200), shrinkTowards = Alignment.Bottom)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Extra Row 1 (3 centered controls): People, Conf., Merge
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(colSpacing),
                    verticalAlignment = Alignment.Top
                ) {
                    Spacer(Modifier.weight(0.5f))
                    CallControlButton(
                        icon = Icons.Default.Groups,
                        label = if (count >= 2) "People ($count)" else "People",
                        active = conferenceState.isInConference && conferenceState.primaryLeg?.inConference == true,
                        activeColor = activeBlue,
                        enabled = conferenceState.canManageParticipants,
                        modifier = Modifier.weight(1f),
                        photoMode = photoMode,
                        buttonSize = buttonSize,
                        iconSize = iconSize,
                        testTag = "call_control_manage_participants",
                        onClick = onManageParticipants
                    )
                    CallControlButton(
                        icon = Icons.Default.SwapCalls,
                        label = "Conf.",
                        contentDesc = "Conference",
                        enabled = conferenceState.canSwap,
                        activeColor = activeAmber,
                        modifier = Modifier.weight(1f),
                        photoMode = photoMode,
                        buttonSize = buttonSize,
                        iconSize = iconSize,
                        testTag = "call_control_swap",
                        onClick = onSwap
                    )
                    CallControlButton(
                        icon = Icons.AutoMirrored.Filled.CallMerge,
                        label = "Merge",
                        enabled = conferenceState.canMerge,
                        activeColor = activeGreen,
                        modifier = Modifier.weight(1f),
                        photoMode = photoMode,
                        buttonSize = buttonSize,
                        iconSize = iconSize,
                        testTag = "call_control_merge",
                        onClick = onMerge
                    )
                    Spacer(Modifier.weight(0.5f))
                }

                Spacer(Modifier.height(rowSpacing))

                // Extra Row 2 (2 centered controls): Add call, Hold
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(colSpacing),
                    verticalAlignment = Alignment.Top
                ) {
                    Spacer(Modifier.weight(1f))
                    CallControlButton(
                        icon = Icons.Default.PersonAdd,
                        label = "Add",
                        contentDesc = "Add call",
                        enabled = conferenceState.canAddCall,
                        activeColor = activeBlue,
                        modifier = Modifier.weight(1f),
                        photoMode = photoMode,
                        buttonSize = buttonSize,
                        iconSize = iconSize,
                        testTag = "call_control_add_call",
                        onClick = onAddCall
                    )
                    CallControlButton(
                        icon = if (session.isOnHold) Icons.Default.PlayArrow else Icons.Default.Pause,
                        label = if (session.isOnHold) "Resume" else "Hold",
                        active = session.isOnHold,
                        activeColor = activeAmber,
                        enabled = isActive,
                        modifier = Modifier.weight(1f),
                        photoMode = photoMode,
                        buttonSize = buttonSize,
                        iconSize = iconSize,
                        testTag = "call_control_hold",
                        onClick = onHold
                    )
                    Spacer(Modifier.weight(1f))
                }

                Spacer(Modifier.height(rowSpacing))
            }
        }

        // Primary Row (4 always-visible controls): Audio/Speaker, Keypad, Mute, More
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(colSpacing),
            verticalAlignment = Alignment.Top
        ) {
            CallControlButton(
                icon = audioIcon,
                label = audioLabel,
                contentDesc = audioDescription,
                active = audioDeviceMode != AudioDeviceMode.EARPIECE,
                activeColor = if (audioDeviceMode == AudioDeviceMode.BLUETOOTH) activeBlue else activeGreen,
                modifier = Modifier.weight(1f),
                photoMode = photoMode,
                buttonSize = buttonSize,
                iconSize = iconSize,
                testTag = "call_control_speaker",
                onClick = onSpeaker
            )
            CallControlButton(
                icon = Icons.Default.Dialpad,
                label = "Keypad",
                active = showDialpad,
                activeColor = activeBlue,
                modifier = Modifier.weight(1f),
                photoMode = photoMode,
                buttonSize = buttonSize,
                iconSize = iconSize,
                testTag = "call_control_keypad",
                onClick = onToggleDialpad
            )
            CallControlButton(
                icon = if (session.isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                label = if (session.isMuted) "Unmute" else "Mute",
                active = session.isMuted,
                activeColor = activeBlue,
                modifier = Modifier.weight(1f),
                photoMode = photoMode,
                buttonSize = buttonSize,
                iconSize = iconSize,
                testTag = "call_control_mute",
                onClick = onMute
            )
            CallControlButton(
                icon = if (showMore) Icons.Default.KeyboardArrowDown else Icons.Default.MoreHoriz,
                label = "More",
                contentDesc = if (showMore) "Hide extra controls" else "Show more controls",
                active = showMore,
                activeColor = activeBlue,
                modifier = Modifier.weight(1f),
                photoMode = photoMode,
                buttonSize = buttonSize,
                iconSize = iconSize,
                testTag = "call_control_more",
                onClick = onToggleMore
            )
        }
    }
}

@Composable
fun RedPillHangupBar(
    isEndingCall: Boolean,
    isForegroundConference: Boolean,
    compact: Boolean = false,
    onEndCall: () -> Unit,
    modifier: Modifier = Modifier
) {
    val glassMode = LocalGlassMode.current
    val isGlass = glassMode != GlassMode.None
    val endInteraction = remember { MutableInteractionSource() }
    val isEndPressed by endInteraction.collectIsPressedAsState()
    val endPressScale by animateFloatAsState(
        targetValue = if (isEndPressed) 0.96f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "end_pill_scale"
    )
    val pillShape = RoundedCornerShape(50)
    val endCallInk = glassColoredButtonContentColor(EndRed)
    val endLabel = when {
        isEndingCall -> "Ending…"
        isForegroundConference -> "End all"
        else -> "End call"
    }
    val pillWidth = if (compact) 136.dp else 160.dp
    val pillHeight = if (compact) 54.dp else 62.dp

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .width(pillWidth)
            .height(pillHeight)
            .testTag("end_call_button")
            .graphicsLayer { scaleX = endPressScale; scaleY = endPressScale }
    ) {
        if (isGlass) {
            GlassColoredButtonBackdrop(
                color = EndRed,
                shape = pillShape,
                edgeBlurRadius = 10.dp,
                modifier = Modifier.matchParentSize().zIndex(0f)
            )
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .matchParentSize()
                .zIndex(1f)
                .then(
                    if (isGlass) {
                        Modifier.clip(pillShape)
                    } else {
                        Modifier
                            .shadow(8.dp, pillShape)
                            .clip(pillShape)
                            .background(EndRed)
                            .border(1.5.dp, Color(0xFFFFCDD2).copy(alpha = 0.45f), pillShape)
                    }
                )
                .clickable(
                    interactionSource = endInteraction,
                    indication = ripple(bounded = true, color = endCallInk),
                    onClick = onEndCall
                )
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 16.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.CallEnd,
                    contentDescription = endLabel,
                    tint = endCallInk,
                    modifier = Modifier.size(if (compact) 22.dp else 24.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = endLabel,
                    color = endCallInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.3.sp
                    )
                )
            }
        }
    }
}

@Composable
fun CallBottomActionRow(
    isMuted: Boolean,
    showDialpad: Boolean,
    isEndingCall: Boolean,
    isForegroundConference: Boolean,
    photoMode: Boolean = false,
    compact: Boolean = false,
    onToggleDialpad: () -> Unit,
    onEndCall: () -> Unit,
    onMute: () -> Unit,
    modifier: Modifier = Modifier
) {
    val glassMode = LocalGlassMode.current
    val isGlass = glassMode != GlassMode.None
    val buttonSize = if (compact) 70.dp else 86.dp
    val iconSize = if (compact) 28.dp else 34.dp
    val colSpacing = if (compact) 8.dp else 10.dp
    val activeBlue = Color(0xFF2563EB)

    Row(
        modifier = modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .padding(horizontal = if (compact) 12.dp else 20.dp),
        horizontalArrangement = Arrangement.spacedBy(colSpacing),
        verticalAlignment = Alignment.Top
    ) {
        CallControlButton(
            icon = Icons.Default.Dialpad,
            label = "Keypad",
            active = showDialpad,
            activeColor = activeBlue,
            modifier = Modifier.weight(1f),
            photoMode = photoMode,
            buttonSize = buttonSize,
            iconSize = iconSize,
            testTag = "call_control_keypad",
            onClick = onToggleDialpad
        )

        val endInteraction = remember { MutableInteractionSource() }
        val isEndPressed by endInteraction.collectIsPressedAsState()
        val endPressScale by animateFloatAsState(
            targetValue = if (isEndPressed) 0.93f else 1f,
            animationSpec = spring(stiffness = Spring.StiffnessMedium),
            label = "end_call_scale"
        )
        val endCallInk = glassColoredButtonContentColor(EndRed)
        val endLabel = when {
            isEndingCall -> "Ending…"
            isForegroundConference -> if (compact) "End all" else "End conf."
            else -> "End call"
        }

        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(buttonSize)
                    .testTag("end_call_button")
                    .graphicsLayer { scaleX = endPressScale; scaleY = endPressScale }
            ) {
                if (isGlass) {
                    GlassColoredButtonBackdrop(
                        color = EndRed,
                        shape = CircleShape,
                        edgeBlurRadius = 10.dp,
                        modifier = Modifier.matchParentSize().zIndex(0f)
                    )
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .matchParentSize()
                        .zIndex(1f)
                        .then(
                            if (isGlass) {
                                Modifier.clip(CircleShape)
                            } else {
                                Modifier
                                    .shadow(8.dp, CircleShape)
                                    .clip(CircleShape)
                                    .background(EndRed)
                                    .border(1.5.dp, Color(0xFFFFCDD2).copy(alpha = 0.45f), CircleShape)
                            }
                        )
                        .clickable(
                            interactionSource = endInteraction,
                            indication = ripple(bounded = true, color = endCallInk),
                            onClick = onEndCall
                        )
                ) {
                    Icon(
                        imageVector = Icons.Default.CallEnd,
                        contentDescription = "End call",
                        tint = endCallInk,
                        modifier = Modifier.size(iconSize)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = endLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = (if (buttonSize >= 72.dp) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelSmall).copy(
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.2.sp
                ),
                color = when {
                    photoMode -> Color.White.copy(alpha = 0.94f)
                    isGlass -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.90f)
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }

        CallControlButton(
            icon = if (isMuted) Icons.Default.MicOff else Icons.Default.Mic,
            label = if (isMuted) "Unmute" else "Mute",
            active = isMuted,
            activeColor = activeBlue,
            modifier = Modifier.weight(1f),
            photoMode = photoMode,
            buttonSize = buttonSize,
            iconSize = iconSize,
            testTag = "call_control_mute",
            onClick = onMute
        )
    }
}

@Composable
fun CallControlButton(
    icon: ImageVector,
    label: String,
    contentDesc: String = label,
    active: Boolean = false,
    enabled: Boolean = true,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier,
    photoMode: Boolean = false,
    buttonSize: Dp = 86.dp,
    iconSize: Dp = 34.dp,
    testTag: String = "",
    onClick: () -> Unit
) {
    val transition = rememberInfiniteTransition(label = "control_pulse_$label")
    val pulse by transition.animateFloat(
        initialValue = 0.72f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "control_alpha"
    )
    val glassMode = LocalGlassMode.current
    val isGlass = glassMode != GlassMode.None
    val defaultTint = when {
        photoMode -> Color.White
        isGlass -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.93f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "call_ctrl_scale"
    )
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(buttonSize)
                .then(if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier)
                .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
        ) {
            if (isGlass) {
                GlassBlurredButtonBackdrop(
                    shape = CircleShape,
                    modifier = Modifier.matchParentSize().zIndex(0f),
                    alpha = when {
                        !enabled -> 0.30f
                        photoMode -> 0.62f
                        else -> 0.78f
                    },
                    tintColor = activeColor,
                    isActive = active && enabled,
                    activeTintAlpha = if (label == "Recording") (0.58f + pulse * 0.24f) else 0.72f,
                    fillBlurRadius = 7.dp,
                    edgeBlurRadius = 11.dp,
                    rimBlurRadius = 3.2.dp
                )
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .matchParentSize()
                    .zIndex(1f)
                    .clip(CircleShape)
                    .then(
                        if (!isGlass) {
                            val borderColor = when {
                                !enabled -> MaterialTheme.colorScheme.outline.copy(alpha = 0.16f)
                                active -> activeColor.copy(alpha = 0.70f)
                                else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.30f)
                            }
                            Modifier
                                .background(
                                    when {
                                        !enabled -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
                                        active -> activeColor.copy(alpha = if (label == "Recording") pulse else 0.24f)
                                        else -> MaterialTheme.colorScheme.surfaceVariant
                                    }
                                )
                                .border(1.25.dp, borderColor, CircleShape)
                        } else Modifier
                    )
                    .then(
                        if (enabled) {
                            Modifier.clickable(
                                interactionSource = interactionSource,
                                indication = ripple(bounded = true)
                            ) { onClick() }
                        } else Modifier
                    )
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDesc,
                    tint = when {
                        !enabled -> MaterialTheme.colorScheme.outline.copy(alpha = 0.42f)
                        active && isGlass -> Color.White
                        active -> activeColor
                        else -> defaultTint
                    },
                    modifier = Modifier.size(iconSize)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = (if (buttonSize >= 68.dp) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelSmall).copy(
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.2.sp
            ),
            color = when {
                photoMode -> Color.White.copy(alpha = if (enabled) 0.94f else 0.45f)
                isGlass -> MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 0.92f else 0.40f)
                enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.42f)
            }
        )
    }
}
