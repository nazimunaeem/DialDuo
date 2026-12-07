package com.ipdial.ui.screens.call

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PersonAdd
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

@Composable
fun CallControls(
    session: CallSession,
    isActive: Boolean,
    onSpeaker: () -> Unit,
    onHold: () -> Unit = {},
    audioDeviceMode: AudioDeviceMode = AudioDeviceMode.EARPIECE,
    photoMode: Boolean = false,
    conferenceState: ConferenceUiState = ConferenceUiState(),
    onAddCall: () -> Unit = {},
    onMerge: () -> Unit = {},
    onSwap: () -> Unit = {},
    onManageParticipants: () -> Unit = {},
    compact: Boolean = false
) {
    val activeBlue = Color(0xFF2563EB)
    val activeGreen = Color(0xFF16A34A)
    val activeAmber = Color(0xFFD97706)
    val buttonSize = if (compact) 64.dp else 76.dp
    val iconSize = if (compact) 25.dp else 30.dp
    val rowSpacing = if (compact) 12.dp else 16.dp
    val colSpacing = if (compact) 8.dp else 10.dp
    val count = conferenceState.conferenceParticipants.size

    Column(
        modifier = Modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .padding(horizontal = if (compact) 12.dp else 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(rowSpacing)
    ) {
        // Upper row: People, Conference (formerly Swap), Merge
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

        // Middle row: Add call, Bluetooth, Hold
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(colSpacing),
            verticalAlignment = Alignment.Top,
        ) {
            val audioIcon = when (audioDeviceMode) {
                AudioDeviceMode.SPEAKER -> Icons.AutoMirrored.Filled.VolumeUp
                AudioDeviceMode.BLUETOOTH, AudioDeviceMode.EARPIECE -> Icons.Default.Bluetooth
            }
            val audioLabel = when (audioDeviceMode) {
                AudioDeviceMode.SPEAKER -> "Speaker"
                AudioDeviceMode.BLUETOOTH, AudioDeviceMode.EARPIECE -> "Bluetooth"
            }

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
                icon = audioIcon,
                label = audioLabel,
                active = audioDeviceMode != AudioDeviceMode.EARPIECE,
                activeColor = activeGreen,
                modifier = Modifier.weight(1f),
                photoMode = photoMode,
                buttonSize = buttonSize,
                iconSize = iconSize,
                testTag = "call_control_speaker",
                onClick = onSpeaker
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
    val buttonSize = if (compact) 64.dp else 76.dp
    val iconSize = if (compact) 25.dp else 30.dp
    val colSpacing = if (compact) 8.dp else 10.dp
    val activeBlue = Color(0xFF2563EB)
    val pillShape = RoundedCornerShape(buttonSize / 2)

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

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.weight(1f)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .widthIn(max = if (compact) 114.dp else 124.dp)
                    .fillMaxWidth()
                    .height(buttonSize)
                    .testTag("end_call_button")
                    .then(
                        if (isGlass) Modifier else Modifier.clip(pillShape).background(EndRed)
                    )
            ) {
                if (isGlass) {
                    GlassColoredButtonBackdrop(
                        color = EndRed,
                        shape = pillShape,
                        modifier = Modifier.matchParentSize().zIndex(0f)
                    )
                }
                val endInteraction = remember { MutableInteractionSource() }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .matchParentSize()
                        .zIndex(1f)
                        .clip(pillShape)
                        .clickable(
                            interactionSource = endInteraction,
                            indication = ripple(bounded = true, color = Color.White),
                            onClick = onEndCall
                        )
                ) {
                    val endCallInk = glassColoredButtonContentColor(EndRed)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    ) {
                        Icon(
                            Icons.Default.CallEnd,
                            contentDescription = "End call",
                            tint = endCallInk,
                            modifier = Modifier.size(if (compact) 20.dp else 22.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = when {
                                isEndingCall -> "Ending…"
                                isForegroundConference -> if (compact) "End all" else "End conf."
                                else -> "End call"
                            },
                            color = endCallInk,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = if (compact) 13.sp else 14.sp,
                                letterSpacing = 0.1.sp
                            ),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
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
    active: Boolean = false,
    enabled: Boolean = true,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier,
    photoMode: Boolean = false,
    buttonSize: Dp = 76.dp,
    iconSize: Dp = 30.dp,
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
        targetValue = if (isPressed && enabled && isGlass) 0.93f else 1f,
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
                        photoMode -> 0.56f
                        else -> 0.72f
                    },
                    tintColor = activeColor,
                    isActive = active && enabled,
                    activeTintAlpha = if (label == "Recording") (0.48f + pulse * 0.24f) else 0.58f,
                    fillBlurRadius = 11.dp,
                    edgeBlurRadius = 16.dp,
                    rimBlurRadius = 3.dp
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
                            Modifier.background(
                                when {
                                    !enabled -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                                    active -> activeColor.copy(alpha = if (label == "Recording") pulse else 0.18f)
                                    else -> MaterialTheme.colorScheme.surfaceVariant
                                }
                            )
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
                    contentDescription = label,
                    tint = when {
                        !enabled -> MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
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
            style = (if (buttonSize >= 72.dp) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelSmall).copy(
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.2.sp
            ),
            color = when {
                photoMode -> Color.White.copy(alpha = if (enabled) 0.94f else 0.45f)
                isGlass -> MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 0.90f else 0.40f)
                enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
            }
        )
    }
}
