package com.ipdial.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material3.Surface
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.ipdial.data.model.AudioDeviceMode
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState
import com.ipdial.ui.SipViewModel
import com.ipdial.ui.components.ContactAvatar
import com.ipdial.ui.screens.call.CallControls
import com.ipdial.ui.screens.call.HdAudioBadge
import com.ipdial.ui.screens.call.InCallDialpad
import com.ipdial.ui.screens.call.PulsingStateLabel
import com.ipdial.ui.screens.call.formatDuration
import com.ipdial.ui.theme.EndRed
import com.ipdial.ui.theme.GlassCallBackdrop
import com.ipdial.ui.theme.GlassBlurredSurfaceBackdrop
import com.ipdial.ui.theme.GlassColoredButtonBackdrop
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
import com.ipdial.ui.theme.glassColoredButtonContentColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import android.util.Log

@Composable
fun CallScreen(
    vm: SipViewModel,
    session: CallSession,
    initialShowDialpad: Boolean = false,
    dialpadRequestTick: Int = 0
) {
    val liveCallSession by vm.callSession.collectAsState()
    val isEndingCall by vm.isEndingCall.collectAsState()
    val activeSession = liveCallSession ?: session
    val glassMode = LocalGlassMode.current
    val isGlass = glassMode != GlassMode.None

    if (activeSession.state == CallState.DISCONNECTED || activeSession.state == CallState.IDLE) {
        Log.d("CallScreen", "Call ended banner shown briefly for callId=${activeSession.callId}")
        Box(
            modifier = Modifier
                .fillMaxSize()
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
            } else {
                Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
            }
        }
        return
    }

    val accounts by vm.accounts.collectAsState()
    val contacts by vm.contacts.collectAsState()
    val audioDeviceMode by vm.audioDeviceMode.collectAsState()
    val fullScreenPhotoEnabled by vm.fullScreenContactPhoto.collectAsState()

    val account = accounts.firstOrNull { it.id == activeSession.accountId }
    val simLabel = activeSession.lineLabel.ifBlank { account?.displayName ?: "" }

    // Contact matching logic using pre-computed index with contacts fallback
    val contact = remember(activeSession.remoteUri, contacts) {
        val cleanNumber = vm.cleanUri(activeSession.remoteUri)
        val cleanedSessionUriDigits = cleanNumber.filter { it.isDigit() }
        if (cleanedSessionUriDigits.length < 3) {
            null
        } else {
            vm.findContactByNumber(cleanNumber, contacts)
        }
    }
    var fallbackContact by remember(activeSession.remoteUri) { mutableStateOf<com.ipdial.data.model.Contact?>(null) }
    LaunchedEffect(activeSession.remoteUri, contact) {
        if (contact == null) {
            val cleanNumber = vm.cleanUri(activeSession.remoteUri)
            if (cleanNumber.count { it.isDigit() } >= 3) {
                fallbackContact = vm.lookupDeviceContact(cleanNumber)
            }
        } else {
            fallbackContact = null
        }
    }
    val resolvedContact = contact ?: fallbackContact
    val displayName = resolvedContact?.name ?: vm.cleanDisplayName(activeSession.remoteDisplayName, activeSession.remoteUri)

    // Resolve the contact's hi-res photo for full-screen mode off the main
    // thread. Full-screen is used only when the setting is ON and a photo
    // exists; otherwise we keep the normal avatar display.
    val context = LocalContext.current
    var fullScreenPhotoUri by remember { mutableStateOf<android.net.Uri?>(null) }
    LaunchedEffect(resolvedContact?.id, resolvedContact?.photoUri, fullScreenPhotoEnabled) {
        fullScreenPhotoUri = if (resolvedContact != null && fullScreenPhotoEnabled) {
            withContext(Dispatchers.IO) {
                com.ipdial.util.ContactPhotoUtil.resolveFullScreenUri(context, resolvedContact.id, resolvedContact.photoUri)
            }
        } else null
    }
    val showFullScreenPhoto = fullScreenPhotoEnabled && fullScreenPhotoUri != null

    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val view = LocalView.current

    var showDialpad by remember(activeSession.callId) { mutableStateOf(initialShowDialpad) }
    LaunchedEffect(activeSession.callId, activeSession.state, showDialpad) {
        hideSoftKeyboard(context, view, focusManager, keyboardController)
    }
    LaunchedEffect(dialpadRequestTick) {
        if (dialpadRequestTick > 0) {
            showDialpad = true
        }
    }

    val computeElapsed: () -> Long = {
        com.ipdial.service.CallPresentationPolicy.computeElapsedSeconds(
            activeCallStartTimeMs = com.ipdial.service.activeCallStartTime,
            nowMs = System.currentTimeMillis()
        )
    }
    var elapsedSeconds by remember(activeSession.callId) { mutableLongStateOf(computeElapsed()) }

    val isActive = activeSession.state == CallState.CONFIRMED
    val hdBadgeLabel = com.ipdial.service.CallAudioQualityHelper.hdBadgeText(activeSession)

    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    // Check for Bluetooth devices when call is active
    LaunchedEffect(isActive) {
        if (isActive) {
            vm.updateBluetoothAvailability()
        }
    }

    val textColor = if (showFullScreenPhoto) Color.White else MaterialTheme.colorScheme.onBackground
    val subtitleColor = if (showFullScreenPhoto) Color.White.copy(alpha = 0.82f) else MaterialTheme.colorScheme.onSurfaceVariant

    // Call timer — synced to activeCallStartTime so reopening CallActivity or rotating keeps exact duration.
    LaunchedEffect(activeSession.callId) {
        while (liveCallSession?.state != CallState.CONFIRMED) {
            delay(200)
            if (liveCallSession == null) return@LaunchedEffect
        }
        var fallbackStartMs = com.ipdial.service.activeCallStartTime
        if (fallbackStartMs <= 0L) {
            fallbackStartMs = System.currentTimeMillis()
        }
        while (liveCallSession?.state == CallState.CONFIRMED) {
            val anchor = com.ipdial.service.activeCallStartTime.takeIf { it > 0L } ?: fallbackStartMs
            elapsedSeconds = com.ipdial.service.CallPresentationPolicy.computeElapsedSeconds(
                activeCallStartTimeMs = anchor,
                nowMs = System.currentTimeMillis()
            )
            delay(500)
        }
    }

    Box(
        modifier = Modifier.fillMaxSize()
    ) {
        // Pointer-blocking background layer: prevents taps on empty areas from reaching
        // back layers behind the call overlay, and uses heavily frosted GlassCallBackdrop
        // in Glass themes so underlying UI is never sharply visible.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent(PointerEventPass.Main).changes.forEach { it.consume() }
                        }
                    }
                }
        ) {
            if (showFullScreenPhoto) {
                val photoTransition = rememberInfiniteTransition(label = "fullscreenPhotoZoom")
                val photoScale by photoTransition.animateFloat(
                    initialValue = 1.0f,
                    targetValue = 1.06f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 5000, easing = FastOutSlowInEasing),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "photoScale"
                )

                coil.compose.AsyncImage(
                    model = fullScreenPhotoUri,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(scaleX = photoScale, scaleY = photoScale)
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.65f),
                                    Color.Black.copy(alpha = 0.35f),
                                    Color.Black.copy(alpha = 0.55f),
                                    Color.Black.copy(alpha = 0.82f)
                                )
                            )
                        )
                )
            } else if (isGlass) {
                GlassCallBackdrop(mode = glassMode)
            } else {
                Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
            }
        }
        if (isLandscape) {
            // ── Landscape: two-pane layout. Header left, DTMF keypad / call
            // controls + end-call right, so the keypad stays usable on short,
            // wide screens and tablets.
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(0.85f)
                        .fillMaxHeight()
                        .padding(start = 16.dp, end = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CallHeader(
                        displayName = displayName,
                        number = vm.cleanUri(activeSession.remoteUri),
                        simLabel = simLabel,
                        hdBadgeLabel = hdBadgeLabel,
                        isActive = isActive,
                        isOnHold = activeSession.isOnHold,
                        state = activeSession.state,
                        elapsedSeconds = elapsedSeconds,
                        audioDeviceMode = audioDeviceMode,
                        contactPhotoUri = resolvedContact?.photoUri,
                        avatarName = displayName,
                        textColor = textColor,
                        subtitleColor = subtitleColor,
                        photoMode = showFullScreenPhoto,
                        compact = true
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1.15f)
                        .fillMaxHeight()
                        .padding(start = 4.dp, end = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(Modifier.weight(1f))
                    AnimatedContent(targetState = showDialpad, label = "dialpad_toggle_landscape") { showDp ->
                        if (showDp) {
                            InCallDialpad(vm = vm) {
                                showDialpad = false
                            }
                        } else {
                            CallControls(
                                session = activeSession,
                                isActive = isActive,
                                onKeypad = { showDialpad = true },
                                onMute = { vm.toggleMute() },
                                onSpeaker = { vm.cycleAudioDevice() },
                                onRecord = { vm.toggleRecording() },
                                onHold = { vm.toggleHold() },
                                audioDeviceMode = audioDeviceMode,
                                photoMode = showFullScreenPhoto
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    // Pill-shaped end-call action remains prominent without dominating the screen.
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .testTag("end_call_button")
                            .width(160.dp)
                            .height(60.dp)
                            .then(
                                if (isGlass) Modifier else Modifier.clip(RoundedCornerShape(30.dp)).background(EndRed)
                            )
                    ) {
                        if (isGlass) {
                            GlassColoredButtonBackdrop(
                                color = EndRed,
                                shape = RoundedCornerShape(30.dp),
                                modifier = Modifier.matchParentSize().zIndex(0f)
                            )
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .matchParentSize()
                                .zIndex(1f)
                                .clip(RoundedCornerShape(30.dp))
                                .clickableNoRipple {
                                    if (isEndingCall) vm.forceEndCall() else vm.hangup()
                                }
                        ) {
                            val endCallInk = glassColoredButtonContentColor(EndRed)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Default.CallEnd, contentDescription = "End call", tint = endCallInk, modifier = Modifier.size(22.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = if (isEndingCall) "Ending…" else "End call",
                                    color = endCallInk,
                                    style = MaterialTheme.typography.titleMedium.copy(letterSpacing = 0.2.sp),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                }
            }
        } else {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(40.dp))
            CallHeader(
                displayName = displayName,
                number = vm.cleanUri(activeSession.remoteUri),
                simLabel = simLabel,
                hdBadgeLabel = hdBadgeLabel,
                isActive = isActive,
                isOnHold = activeSession.isOnHold,
                state = activeSession.state,
                elapsedSeconds = elapsedSeconds,
                audioDeviceMode = audioDeviceMode,
                contactPhotoUri = resolvedContact?.photoUri,
                avatarName = displayName,
                textColor = textColor,
                subtitleColor = subtitleColor,
                photoMode = showFullScreenPhoto
            )

            Spacer(Modifier.weight(1f))

            // ── Call controls ─────────────────────────────────────────────
            AnimatedContent(targetState = showDialpad, label = "dialpad_toggle") { showDp ->
                if (showDp) {
                    InCallDialpad(vm = vm) {
                        showDialpad = false
                    }
                } else {
                    CallControls(
                        session = activeSession,
                        isActive = isActive,
                        onKeypad = { showDialpad = true },
                        onMute = { vm.toggleMute() },
                        onSpeaker = { vm.cycleAudioDevice() },
                        onRecord = { vm.toggleRecording() },
                        onHold = { vm.toggleHold() },
                        audioDeviceMode = audioDeviceMode,
                        photoMode = showFullScreenPhoto
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            // Pill-shaped end-call action remains prominent without dominating the screen.
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(bottom = 24.dp)
                    .testTag("end_call_button")
                    .width(160.dp)
                    .height(60.dp)
                    .then(
                        if (isGlass) Modifier else Modifier.clip(RoundedCornerShape(30.dp)).background(EndRed)
                    )
            ) {
                if (isGlass) {
                    GlassColoredButtonBackdrop(
                        color = EndRed,
                        shape = RoundedCornerShape(30.dp),
                        modifier = Modifier.matchParentSize().zIndex(0f)
                    )
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .matchParentSize()
                        .zIndex(1f)
                        .clip(RoundedCornerShape(30.dp))
                        .clickableNoRipple {
                            if (isEndingCall) vm.forceEndCall() else vm.hangup()
                        }
                ) {
                    val endCallInk = glassColoredButtonContentColor(EndRed)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Default.CallEnd, contentDescription = "End call", tint = endCallInk, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (isEndingCall) "Ending…" else "End call",
                            color = endCallInk,
                            style = MaterialTheme.typography.titleMedium.copy(letterSpacing = 0.2.sp),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun CallHeader(
    displayName: String,
    number: String,
    simLabel: String,
    hdBadgeLabel: String? = null,
    isActive: Boolean,
    isOnHold: Boolean = false,
    state: CallState,
    elapsedSeconds: Long,
    audioDeviceMode: AudioDeviceMode,
    contactPhotoUri: android.net.Uri?,
    avatarName: String,
    textColor: Color,
    subtitleColor: Color,
    photoMode: Boolean = false,
    compact: Boolean = false
) {
    val avatarSize = if (compact) 84.dp else 116.dp
    val ringFrameSize = if (compact) 112.dp else 152.dp
    val glowRingSize = if (compact) 96.dp else 132.dp
    val glowRingWidth = if (compact) 8.dp else 10.dp

    val transition = rememberInfiniteTransition(label = "avatar_glow")
    val glowScale by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Reverse),
        label = "glow_scale"
    )
    val avatarColors = listOf(
        Color(0xFF1E6B3C), Color(0xFF1769AA), Color(0xFF8E4A9B), Color(0xFFB05A2B), Color(0xFF4E5D8A)
    )
    val avatarColor = avatarColors[(avatarName.hashCode() and Int.MAX_VALUE) % avatarColors.size]
    val routeLabel = when (audioDeviceMode) {
        AudioDeviceMode.SPEAKER -> "Speaker"
        AudioDeviceMode.BLUETOOTH -> "Bluetooth"
        AudioDeviceMode.EARPIECE -> "Earpiece"
    }

    // In full-screen photo mode, the circular avatar is hidden to avoid redundancy
    // with the full-screen photo background. Text shadow ensures legibility on any image.
    val textShadow = if (photoMode) Shadow(
        color = Color.Black.copy(alpha = 0.85f),
        offset = Offset(0f, 2f),
        blurRadius = 6f
    ) else null

    val headerContent: @Composable () -> Unit = {
        Column(
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (simLabel.isNotBlank()) {
                Text(
                    simLabel,
                    style = MaterialTheme.typography.labelLarge.copy(shadow = textShadow),
                    color = subtitleColor
                )
                Spacer(Modifier.height(4.dp))
            }

            val isGlass = LocalGlassMode.current != GlassMode.None
            if (!photoMode) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(ringFrameSize)) {
                    if (isGlass) {
                        Box(
                            modifier = Modifier
                                .size(avatarSize + 20.dp)
                                .blur(18.dp, BlurredEdgeTreatment.Unbounded)
                                .background(avatarColor.copy(alpha = 0.36f), CircleShape)
                        )
                    }
                    if (isActive) {
                        Box(
                            modifier = Modifier
                                .size(glowRingSize)
                                .scale(glowScale)
                                .border(glowRingWidth, Color(0xFF35B978).copy(alpha = 0.18f), CircleShape)
                        )
                        AudioWaveform(
                            modifier = Modifier.fillMaxWidth(),
                            color = Color(0xFF35B978).copy(alpha = 0.65f),
                            waveHeight = if (compact) 28.dp else 42.dp
                        )
                    } else {
                        // Animated circular ripple around avatar while dialing (before call is received).
                        RippleRings(ringFrameSize = ringFrameSize, innerSize = avatarSize)
                    }
                    ContactAvatar(
                        name = avatarName,
                        photoUri = contactPhotoUri,
                        size = avatarSize,
                        backgroundColor = avatarColor,
                        contentColor = Color.White,
                        modifier = Modifier.border(if (compact) 2.dp else 3.dp, Color.White.copy(alpha = 0.85f), CircleShape)
                    )
                }
                Spacer(Modifier.height(if (compact) 6.dp else 10.dp))
            } else {
                Spacer(Modifier.height(if (compact) 12.dp else 24.dp))
            }

            Text(
                text = displayName,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    shadow = textShadow
                ),
                color = textColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
            if (number.isNotBlank() && displayName != number) {
                Text(
                    number,
                    style = MaterialTheme.typography.bodyMedium.copy(shadow = textShadow),
                    color = subtitleColor
                )
            }
            Spacer(Modifier.height(8.dp))
            if (isActive) {
                Text(
                    formatDuration(elapsedSeconds),
                    style = (if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium).copy(
                        fontWeight = FontWeight.Bold,
                        shadow = textShadow
                    ),
                    color = textColor
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        if (isOnHold) "On Hold  •  $routeLabel" else "Connected  •  $routeLabel",
                        style = MaterialTheme.typography.labelMedium.copy(shadow = textShadow),
                        color = subtitleColor
                    )
                    if (!hdBadgeLabel.isNullOrBlank()) {
                        HdAudioBadge(label = hdBadgeLabel, photoMode = photoMode)
                    }
                }
            } else {
                val hasHdBadge = !hdBadgeLabel.isNullOrBlank()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (hasHdBadge) {
                        HdAudioBadge(label = hdBadgeLabel!!, photoMode = photoMode)
                    }
                    PulsingStateLabel(
                        state = state,
                        showShadow = photoMode,
                        textColor = if (photoMode) Color.White else null,
                        showLeadingSpacer = !hasHdBadge
                    )
                }
            }
        }
    }

    val isGlassHeader = LocalGlassMode.current != GlassMode.None
    if (isGlassHeader) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
        ) {
            GlassBlurredSurfaceBackdrop(
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.matchParentSize().zIndex(0f),
                alpha = if (photoMode) 0.58f else 0.78f,
                fillBlurRadius = 14.dp,
                edgeBlurRadius = 20.dp
            )
            if (photoMode) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .zIndex(0.25f)
                        .clip(RoundedCornerShape(28.dp))
                        .background(Color.Black.copy(alpha = 0.42f))
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .zIndex(1f)
                    .padding(horizontal = 20.dp, vertical = if (compact) 12.dp else 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                headerContent()
            }
        }
    } else {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            shape = RoundedCornerShape(28.dp),
            color = if (photoMode) Color.Black.copy(alpha = 0.48f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
            border = if (photoMode) BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)) else null,
            tonalElevation = if (photoMode) 0.dp else 4.dp
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = if (compact) 12.dp else 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                headerContent()
            }
        }
    }
}

/**
 * Animated concentric circular ripples that expand outward from the avatar
 * while the call is in the dialing / ringing phase.
 */
@Composable
private fun RippleRings(ringFrameSize: androidx.compose.ui.unit.Dp = 152.dp, innerSize: androidx.compose.ui.unit.Dp = 116.dp) {
    val transition = rememberInfiniteTransition(label = "dialing_ripple")

    // Ring 1 — expands & fades, immediately followed by ring 2.
    val ring1Scale by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.9f,
        animationSpec = infiniteRepeatable(tween(1600), RepeatMode.Restart),
        label = "ring1_scale"
    )
    val ring1Alpha by transition.animateFloat(
        initialValue = 0.5f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(1600), RepeatMode.Restart),
        label = "ring1_alpha"
    )
    val ring2Scale by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.9f,
        animationSpec = infiniteRepeatable(tween(1600, delayMillis = 800), RepeatMode.Restart),
        label = "ring2_scale"
    )
    val ring2Alpha by transition.animateFloat(
        initialValue = 0.5f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(1600, delayMillis = 800), RepeatMode.Restart),
        label = "ring2_alpha"
    )

    // Two concentric rings expand outward from the avatar with a staggered delay
    // to create a continuous "ping" ripple effect.
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(ringFrameSize)) {
        RippleRing(scale = ring1Scale, alpha = ring1Alpha, ringColor = Color(0xFF35B978), size = innerSize)
        RippleRing(scale = ring2Scale, alpha = ring2Alpha, ringColor = Color(0xFF35B978), size = innerSize)
    }
}

@Composable
private fun RippleRing(scale: Float, alpha: Float, ringColor: Color, size: androidx.compose.ui.unit.Dp) {
    Box(
        modifier = Modifier
            .size(size)
            .scale(scale)
            .border(3.dp, ringColor.copy(alpha = alpha), CircleShape)
    )
}

@Composable
private fun AudioWaveform(modifier: Modifier = Modifier, color: Color, waveHeight: androidx.compose.ui.unit.Dp = 42.dp) {
    val transition = rememberInfiniteTransition(label = "audio_waveform")
    Row(
        modifier = modifier.height(waveHeight),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(9) { index ->
            val fraction by transition.animateFloat(
                initialValue = 0.25f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    tween(700, delayMillis = index * 70),
                    RepeatMode.Reverse
                ),
                label = "wave_$index"
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height((waveHeight.value * fraction).dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(color)
            )
        }
    }
}
