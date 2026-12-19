package com.ipdial.ui.screens

import android.net.Uri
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.RadioButtonChecked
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
import com.ipdial.data.model.CallTransport
import com.ipdial.data.model.InCallStyle
import com.ipdial.service.CallConferencePolicy
import com.ipdial.ui.SipViewModel
import com.ipdial.ui.components.CallerNameWithTrueNameFlag
import com.ipdial.ui.components.ContactAvatar
import com.ipdial.ui.components.TrueNameSpamBadge
import com.ipdial.ui.screens.call.AddCallerSheet
import com.ipdial.ui.screens.call.AudioRoutePickerSheet
import com.ipdial.ui.screens.call.CallBottomActionRow
import com.ipdial.ui.screens.call.CallControls
import com.ipdial.ui.screens.call.CallWaitingBanner
import com.ipdial.ui.screens.call.ConferenceParticipantsSheet
import com.ipdial.ui.screens.call.ForwardedCallBadge
import com.ipdial.ui.screens.call.HdAudioBadge
import com.ipdial.ui.screens.call.InCallDialpad
import com.ipdial.ui.screens.call.PulsingStateLabel
import com.ipdial.ui.screens.call.RedPillEightControls
import com.ipdial.ui.screens.call.RedPillHangupBar
import com.ipdial.ui.screens.call.SecondaryHeldCallPill
import com.ipdial.ui.screens.call.formatDuration
import com.ipdial.ui.screens.call.resolveFullScreenPhotoHeaderSpec
import com.ipdial.ui.theme.GlassCallBackdrop
import com.ipdial.ui.theme.GlassBlurredSurfaceBackdrop
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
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
    val activeSession = liveCallSession?.takeUnless {
        it.state == CallState.DISCONNECTED || it.state == CallState.IDLE
    } ?: session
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
    val hasBluetoothDevice by vm.hasBluetoothDevice.collectAsState()
    val bluetoothDeviceName by vm.bluetoothDeviceName.collectAsState()
    val hasWiredHeadset by vm.hasWiredHeadset.collectAsState()
    val inCallStyle by vm.inCallStyle.collectAsState()
    val fullScreenPhotoEnabled by vm.fullScreenContactPhoto.collectAsState()
    val conferenceState by vm.conferenceState.collectAsState()

    val isForegroundConference = conferenceState.isInConference &&
        (activeSession.isConference || conferenceState.primaryLeg?.inConference == true)

    val account = accounts.firstOrNull { it.id == activeSession.accountId }
    val distinctConferenceLines = conferenceState.conferenceParticipants
        .mapNotNull { it.lineLabel.takeIf(String::isNotBlank) }
        .distinct()
    val simLabel = when {
        isForegroundConference && distinctConferenceLines.size > 1 -> "Multi-Account SIP"
        else -> activeSession.lineLabel.ifBlank { account?.displayName ?: "" }
    }

    // Contact matching logic using pre-computed index with contacts fallback
    val contact = remember(activeSession.remoteUri, contacts, isForegroundConference) {
        if (isForegroundConference) {
            null
        } else {
            val cleanNumber = vm.cleanUri(activeSession.remoteUri)
            val cleanedSessionUriDigits = cleanNumber.filter { it.isDigit() }
            if (cleanedSessionUriDigits.length < 3) {
                null
            } else {
                vm.findContactByNumber(cleanNumber, contacts)
            }
        }
    }
    var fallbackContact by remember(activeSession.remoteUri, isForegroundConference) {
        mutableStateOf<com.ipdial.data.model.Contact?>(null)
    }
    LaunchedEffect(activeSession.remoteUri, contact, isForegroundConference) {
        if (!isForegroundConference && contact == null) {
            val cleanNumber = vm.cleanUri(activeSession.remoteUri)
            if (cleanNumber.count { it.isDigit() } >= 3) {
                fallbackContact = vm.lookupDeviceContact(cleanNumber)
            }
        } else {
            fallbackContact = null
        }
    }
    val resolvedContact = if (isForegroundConference) null else (contact ?: fallbackContact)
    val trueNameCacheIndex by vm.trueNameCacheIndex.collectAsState()
    val trueNameSession by vm.trueNameSession.collectAsState()
    val callerDisplay = remember(
        activeSession.remoteUri,
        activeSession.remoteDisplayName,
        resolvedContact,
        isForegroundConference,
        trueNameCacheIndex,
        trueNameSession
    ) {
        if (isForegroundConference) {
            com.ipdial.data.truename.ResolvedCallerDisplay(
                name = CallConferencePolicy.formatConferenceTitle(conferenceState.conferenceParticipants),
                isTrueName = false
            )
        } else {
            vm.resolveCallerDisplay(activeSession.remoteUri, activeSession.remoteDisplayName, resolvedContact)
        }
    }
    val resolvedPhotoUri = remember(resolvedContact?.photoUri, callerDisplay.imageUrl, isForegroundConference) {
        if (isForegroundConference) null
        else resolvedContact?.photoUri
            ?: callerDisplay.imageUrl.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
    }
    val displayName = callerDisplay.name
    val headerSubtitle = if (isForegroundConference) {
        val participantLabels = conferenceState.conferenceParticipants.map { leg ->
            val cleanedNum = vm.cleanUri(leg.remoteUri)
            val matched = if (cleanedNum.count { it.isDigit() } >= 3) {
                vm.findContactByNumber(cleanedNum, contacts)
            } else null
            val tn = if (matched == null) vm.resolveTrueNameCached(leg.remoteUri) else null
            matched?.name
                ?: tn?.let { com.ipdial.data.truename.TrueNameUtils.formatTrueNameDisplay(it.callerName) }
                ?: vm.cleanDisplayName(leg.remoteDisplayName, leg.remoteUri).ifBlank { cleanedNum }
                    .ifBlank { "Participant" }
        }
        when {
            participantLabels.isEmpty() -> ""
            participantLabels.size <= 2 -> participantLabels.joinToString(", ")
            else -> "${participantLabels[0]}, ${participantLabels[1]} +${participantLabels.size - 2}"
        }
    } else {
        vm.cleanUri(activeSession.remoteUri)
    }

    // Resolve the contact's hi-res photo for full-screen mode off the main
    // thread. Full-screen is used only when the setting is ON and a photo
    // exists; otherwise we keep the normal avatar display.
    val context = LocalContext.current
    var fullScreenPhotoUri by remember { mutableStateOf<android.net.Uri?>(null) }
    LaunchedEffect(resolvedContact?.id, resolvedContact?.photoUri, fullScreenPhotoEnabled, isForegroundConference) {
        fullScreenPhotoUri = if (!isForegroundConference && resolvedContact != null && fullScreenPhotoEnabled) {
            withContext(Dispatchers.IO) {
                com.ipdial.util.ContactPhotoUtil.resolveFullScreenUri(context, resolvedContact.id, resolvedContact.photoUri)
            }
        } else null
    }
    val showFullScreenPhoto = !isForegroundConference && fullScreenPhotoEnabled && fullScreenPhotoUri != null

    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val view = LocalView.current

    var showDialpad by remember(activeSession.callId) { mutableStateOf(initialShowDialpad) }
    var showAddCallerSheet by remember(activeSession.callId) { mutableStateOf(false) }
    var showParticipantsSheet by remember(activeSession.callId) { mutableStateOf(false) }
    var showAudioRouteSheet by remember(activeSession.callId) { mutableStateOf(false) }
    LaunchedEffect(hasBluetoothDevice) {
        if (!hasBluetoothDevice) {
            showAudioRouteSheet = false
        }
    }
    val onAudioControlClick: () -> Unit = {
        vm.updateBluetoothAvailability()
        if (hasBluetoothDevice) {
            showAudioRouteSheet = true
        } else {
            vm.toggleSpeaker()
        }
    }
    LaunchedEffect(conferenceState.conferenceParticipants.size) {
        if (conferenceState.conferenceParticipants.isEmpty()) {
            showParticipantsSheet = false
        }
    }
    LaunchedEffect(activeSession.callId, activeSession.state, showDialpad) {
        if (!showAddCallerSheet) {
            hideSoftKeyboard(context, view, focusManager, keyboardController)
        }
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
    val isForwardedSimCall = activeSession.transport == CallTransport.SIM && activeSession.isForwarded
    val forwardedNumber = if (isForwardedSimCall) activeSession.forwardedNumber else ""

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
            val cur = liveCallSession
            if (cur == null || cur.state == CallState.DISCONNECTED || cur.state == CallState.IDLE) return@LaunchedEffect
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
                    .statusBarsPadding()
                    .navigationBarsPadding(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(0.85f)
                        .fillMaxHeight()
                        .padding(start = 16.dp, end = 8.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CallHeader(
                        displayName = displayName,
                        number = headerSubtitle,
                        simLabel = simLabel,
                        hdBadgeLabel = hdBadgeLabel,
                        isForwarded = isForwardedSimCall,
                        forwardedNumber = forwardedNumber,
                        isActive = isActive,
                        isOnHold = activeSession.isOnHold,
                        isConference = isForegroundConference,
                        participantCount = conferenceState.conferenceParticipants.size,
                        onManageParticipants = { showParticipantsSheet = true },
                        isSipTransport = activeSession.transport == CallTransport.SIP,
                        isRecording = activeSession.isRecording,
                        isRecordingPending = activeSession.isRecordingPending,
                        onRecord = { vm.toggleRecording() },
                        state = activeSession.state,
                        elapsedSeconds = elapsedSeconds,
                        audioDeviceMode = audioDeviceMode,
                        hasWiredHeadset = hasWiredHeadset,
                        contactPhotoUri = resolvedPhotoUri,
                        avatarName = displayName,
                        isTrueName = !isForegroundConference && callerDisplay.isTrueName,
                        isSpam = !isForegroundConference && callerDisplay.isSpam,
                        spamScore = callerDisplay.spamScore,
                        textColor = textColor,
                        subtitleColor = subtitleColor,
                        photoMode = showFullScreenPhoto,
                        compact = true
                    )
                    if (conferenceState.secondaryHeldLeg != null) {
                        Spacer(Modifier.height(8.dp))
                        SecondaryHeldCallPill(
                            conferenceState = conferenceState,
                            cleanUri = { vm.cleanUri(it) },
                            cleanDisplayName = { n, u -> vm.cleanDisplayName(n, u) },
                            photoMode = showFullScreenPhoto,
                            contacts = contacts,
                            resolveTrueName = { vm.resolveTrueNameCached(it) },
                            onSwap = { vm.swapCalls() },
                            onMerge = { vm.mergeCalls() }
                        )
                    }
                    conferenceState.callWaitingLeg?.let { waitingLeg ->
                        Spacer(Modifier.height(8.dp))
                        CallWaitingBanner(
                            waitingLeg = waitingLeg,
                            cleanUri = { vm.cleanUri(it) },
                            cleanDisplayName = { n, u -> vm.cleanDisplayName(n, u) },
                            photoMode = showFullScreenPhoto,
                            contacts = contacts,
                            resolveTrueName = { vm.resolveTrueNameCached(it) },
                            onHoldAndAnswer = { vm.answerWaitingHoldCurrent() },
                            onEndAndAnswer = { vm.answerWaitingEndCurrent() },
                            onDecline = { vm.declineWaitingCall() }
                        )
                    }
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
                        } else if (inCallStyle == InCallStyle.RedPillEight) {
                            RedPillEightControls(
                                session = activeSession,
                                isActive = isActive,
                                showDialpad = showDialpad,
                                audioDeviceMode = audioDeviceMode,
                                hasBluetoothDevice = hasBluetoothDevice,
                                hasWiredHeadset = hasWiredHeadset,
                                photoMode = showFullScreenPhoto,
                                conferenceState = conferenceState,
                                onSpeaker = onAudioControlClick,
                                onHold = { vm.toggleHold() },
                                onToggleDialpad = { showDialpad = !showDialpad },
                                onMute = { vm.toggleMute() },
                                onAddCall = { showAddCallerSheet = true },
                                compact = true
                            )
                        } else {
                            CallControls(
                                session = activeSession,
                                isActive = isActive,
                                onSpeaker = onAudioControlClick,
                                onHold = { vm.toggleHold() },
                                audioDeviceMode = audioDeviceMode,
                                hasBluetoothDevice = hasBluetoothDevice,
                                hasWiredHeadset = hasWiredHeadset,
                                photoMode = showFullScreenPhoto,
                                conferenceState = conferenceState,
                                onAddCall = { showAddCallerSheet = true },
                                compact = true
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    if (inCallStyle == InCallStyle.RedPillEight) {
                        RedPillHangupBar(
                            isEndingCall = isEndingCall,
                            isForegroundConference = isForegroundConference,
                            compact = true,
                            onEndCall = { if (isEndingCall) vm.forceEndCall() else vm.hangup() }
                        )
                    } else {
                        CallBottomActionRow(
                            isMuted = activeSession.isMuted,
                            showDialpad = showDialpad,
                            isEndingCall = isEndingCall,
                            isForegroundConference = isForegroundConference,
                            photoMode = showFullScreenPhoto,
                            compact = true,
                            onToggleDialpad = { showDialpad = !showDialpad },
                            onEndCall = { if (isEndingCall) vm.forceEndCall() else vm.hangup() },
                            onMute = { vm.toggleMute() }
                        )
                    }
                    Spacer(Modifier.weight(1f))
                }
            }
        } else {
            val useCompactPortrait = configuration.screenHeightDp < 680
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(if (useCompactPortrait) 6.dp else 12.dp))
                CallHeader(
                    displayName = displayName,
                    number = headerSubtitle,
                    simLabel = simLabel,
                    hdBadgeLabel = hdBadgeLabel,
                    isForwarded = isForwardedSimCall,
                    forwardedNumber = forwardedNumber,
                    isActive = isActive,
                    isOnHold = activeSession.isOnHold,
                    isConference = isForegroundConference,
                    participantCount = conferenceState.conferenceParticipants.size,
                    onManageParticipants = { showParticipantsSheet = true },
                    isSipTransport = activeSession.transport == CallTransport.SIP,
                    isRecording = activeSession.isRecording,
                    isRecordingPending = activeSession.isRecordingPending,
                    onRecord = { vm.toggleRecording() },
                    state = activeSession.state,
                    elapsedSeconds = elapsedSeconds,
                    audioDeviceMode = audioDeviceMode,
                    hasWiredHeadset = hasWiredHeadset,
                    contactPhotoUri = resolvedPhotoUri,
                    avatarName = displayName,
                    isTrueName = !isForegroundConference && callerDisplay.isTrueName,
                    isSpam = !isForegroundConference && callerDisplay.isSpam,
                    spamScore = callerDisplay.spamScore,
                    textColor = textColor,
                    subtitleColor = subtitleColor,
                    photoMode = showFullScreenPhoto,
                    compact = useCompactPortrait
                )
                if (conferenceState.secondaryHeldLeg != null) {
                    Spacer(Modifier.height(8.dp))
                    SecondaryHeldCallPill(
                        conferenceState = conferenceState,
                        cleanUri = { vm.cleanUri(it) },
                        cleanDisplayName = { n, u -> vm.cleanDisplayName(n, u) },
                        photoMode = showFullScreenPhoto,
                        contacts = contacts,
                        resolveTrueName = { vm.resolveTrueNameCached(it) },
                        onSwap = { vm.swapCalls() },
                        onMerge = { vm.mergeCalls() }
                    )
                }

                conferenceState.callWaitingLeg?.let { waitingLeg ->
                    Spacer(Modifier.height(10.dp))
                    CallWaitingBanner(
                        waitingLeg = waitingLeg,
                        cleanUri = { vm.cleanUri(it) },
                        cleanDisplayName = { n, u -> vm.cleanDisplayName(n, u) },
                        photoMode = showFullScreenPhoto,
                        contacts = contacts,
                        resolveTrueName = { vm.resolveTrueNameCached(it) },
                        onHoldAndAnswer = { vm.answerWaitingHoldCurrent() },
                        onEndAndAnswer = { vm.answerWaitingEndCurrent() },
                        onDecline = { vm.declineWaitingCall() }
                    )
                }

                Spacer(Modifier.weight(1f))

                // ── Call controls (upper 3x2 grid) ──────────────────────────
                AnimatedContent(targetState = showDialpad, label = "dialpad_toggle") { showDp ->
                    if (showDp) {
                        InCallDialpad(vm = vm) {
                            showDialpad = false
                        }
                    } else if (inCallStyle == InCallStyle.RedPillEight) {
                        RedPillEightControls(
                            session = activeSession,
                            isActive = isActive,
                            showDialpad = showDialpad,
                            audioDeviceMode = audioDeviceMode,
                            hasBluetoothDevice = hasBluetoothDevice,
                            hasWiredHeadset = hasWiredHeadset,
                            photoMode = showFullScreenPhoto,
                            conferenceState = conferenceState,
                            onSpeaker = onAudioControlClick,
                            onHold = { vm.toggleHold() },
                            onToggleDialpad = { showDialpad = !showDialpad },
                            onMute = { vm.toggleMute() },
                            onAddCall = { showAddCallerSheet = true },
                            compact = useCompactPortrait
                        )
                    } else {
                        CallControls(
                            session = activeSession,
                            isActive = isActive,
                            onSpeaker = onAudioControlClick,
                            onHold = { vm.toggleHold() },
                            audioDeviceMode = audioDeviceMode,
                            hasBluetoothDevice = hasBluetoothDevice,
                            hasWiredHeadset = hasWiredHeadset,
                            photoMode = showFullScreenPhoto,
                            conferenceState = conferenceState,
                            onAddCall = { showAddCallerSheet = true },
                            compact = useCompactPortrait
                        )
                    }
                }

                Spacer(Modifier.height(if (useCompactPortrait) 12.dp else 16.dp))

                if (inCallStyle == InCallStyle.RedPillEight) {
                    RedPillHangupBar(
                        isEndingCall = isEndingCall,
                        isForegroundConference = isForegroundConference,
                        compact = useCompactPortrait,
                        onEndCall = { if (isEndingCall) vm.forceEndCall() else vm.hangup() },
                        modifier = Modifier
                            .navigationBarsPadding()
                            .padding(bottom = if (useCompactPortrait) 14.dp else 24.dp)
                    )
                } else {
                    // Bottom action row: [Keypad] [Hangup] [Mute]
                    CallBottomActionRow(
                        isMuted = activeSession.isMuted,
                        showDialpad = showDialpad,
                        isEndingCall = isEndingCall,
                        isForegroundConference = isForegroundConference,
                        photoMode = showFullScreenPhoto,
                        compact = useCompactPortrait,
                        onToggleDialpad = { showDialpad = !showDialpad },
                        onEndCall = { if (isEndingCall) vm.forceEndCall() else vm.hangup() },
                        onMute = { vm.toggleMute() },
                        modifier = Modifier
                            .navigationBarsPadding()
                            .padding(bottom = if (useCompactPortrait) 12.dp else 20.dp)
                    )
                }
            }
        }

        if (showAddCallerSheet) {
            AddCallerSheet(
                transport = activeSession.transport,
                currentAccountId = activeSession.accountId,
                enabledSipAccounts = accounts.filter { it.isEnabled },
                contacts = contacts,
                onDialNumber = { number, sipAccountId ->
                    vm.addParticipantCall(number, sipAccountId)
                },
                onDismiss = { showAddCallerSheet = false }
            )
        }

        if (showParticipantsSheet) {
            ConferenceParticipantsSheet(
                conferenceState = conferenceState,
                contacts = contacts,
                cleanUri = { vm.cleanUri(it) },
                cleanDisplayName = { n, u -> vm.cleanDisplayName(n, u) },
                resolveTrueName = { vm.resolveTrueNameCached(it) },
                onSplitParticipant = { callId -> vm.splitParticipant(callId) },
                onDropParticipant = { callId -> vm.dropParticipant(callId) },
                onEndConference = { vm.endConference() },
                onDismiss = { showParticipantsSheet = false }
            )
        }

        if (showAudioRouteSheet && hasBluetoothDevice) {
            AudioRoutePickerSheet(
                currentMode = audioDeviceMode,
                bluetoothDeviceName = bluetoothDeviceName,
                hasWiredHeadset = hasWiredHeadset,
                onSelectRoute = { mode -> vm.selectAudioDevice(mode) },
                onDismiss = { showAudioRouteSheet = false }
            )
        }
    }
}

@Composable
private fun CallHeader(
    displayName: String,
    number: String,
    simLabel: String,
    hdBadgeLabel: String? = null,
    isForwarded: Boolean = false,
    forwardedNumber: String = "",
    isActive: Boolean,
    isOnHold: Boolean = false,
    isConference: Boolean = false,
    participantCount: Int = 1,
    onManageParticipants: () -> Unit = {},
    isSipTransport: Boolean = false,
    isRecording: Boolean = false,
    isRecordingPending: Boolean = false,
    onRecord: () -> Unit = {},
    state: CallState,
    elapsedSeconds: Long,
    audioDeviceMode: AudioDeviceMode,
    hasWiredHeadset: Boolean = false,
    contactPhotoUri: android.net.Uri?,
    avatarName: String,
    isTrueName: Boolean = false,
    isSpam: Boolean = false,
    spamScore: Int = 0,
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
        AudioDeviceMode.EARPIECE -> if (hasWiredHeadset) "Wired headset" else "Earpiece"
    }

    // In full-screen photo mode, the circular avatar is hidden to avoid redundancy
    // with the full-screen photo background. Text shadow ensures legibility on any image.
    val textShadow = if (photoMode) Shadow(
        color = Color.Black.copy(alpha = 0.85f),
        offset = Offset(0f, 2f),
        blurRadius = 6f
    ) else null

    val headerSpec = resolveFullScreenPhotoHeaderSpec(
        photoMode = photoMode,
        displayName = displayName,
        number = number
    )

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
                    color = subtitleColor,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(if (photoMode) (if (compact) 4.dp else 6.dp) else 4.dp))
            }

            val isGlass = LocalGlassMode.current != GlassMode.None
            if (!photoMode) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(ringFrameSize)) {
                    if (isGlass) {
                        Box(
                            modifier = Modifier
                                .size(avatarSize + 36.dp)
                                .background(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            avatarColor.copy(alpha = 0.34f),
                                            avatarColor.copy(alpha = 0.14f),
                                            Color.Transparent
                                        )
                                    ),
                                    shape = CircleShape
                                )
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
                    if (isConference) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(avatarSize)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .border(if (compact) 2.dp else 3.dp, Color.White.copy(alpha = 0.85f), CircleShape)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Groups,
                                contentDescription = "Conference call",
                                tint = Color.White,
                                modifier = Modifier.size(avatarSize * 0.52f)
                            )
                        }
                    } else {
                        ContactAvatar(
                            name = avatarName,
                            photoUri = contactPhotoUri,
                            size = avatarSize,
                            backgroundColor = avatarColor,
                            contentColor = Color.White,
                            modifier = Modifier.border(if (compact) 2.dp else 3.dp, Color.White.copy(alpha = 0.85f), CircleShape)
                        )
                    }
                }
                Spacer(Modifier.height(if (compact) 6.dp else 10.dp))
            }

            CallerNameWithTrueNameFlag(
                name = headerSpec.primaryText,
                isTrueName = isTrueName && !isConference,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = if (isConference) FontWeight.Bold else FontWeight.SemiBold,
                    shadow = textShadow
                ),
                color = textColor,
                photoMode = photoMode,
                compactBadge = false
            )
            if (isSpam && !isConference) {
                Spacer(Modifier.height(4.dp))
                TrueNameSpamBadge(spamScore = spamScore, photoMode = photoMode)
            }
            if (headerSpec.showSecondaryNumber) {
                Text(
                    number,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (isConference) FontWeight.Bold else FontWeight.Normal,
                        shadow = textShadow
                    ),
                    color = if (isConference) textColor else subtitleColor,
                    maxLines = if (isConference) 2 else 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
            Spacer(Modifier.height(if (photoMode) (if (compact) 4.dp else 6.dp) else 8.dp))
            if (isActive) {
                if (photoMode) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isForwarded) {
                            ForwardedCallBadge(
                                forwardedNumber = forwardedNumber,
                                photoMode = true
                            )
                        }
                        if (!hdBadgeLabel.isNullOrBlank()) {
                            HdAudioBadge(label = hdBadgeLabel, photoMode = true)
                        }
                        Text(
                            text = if (isOnHold) "${formatDuration(elapsedSeconds)} • On Hold" else formatDuration(elapsedSeconds),
                            style = (if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium).copy(
                                fontWeight = FontWeight.Bold,
                                shadow = textShadow
                            ),
                            color = textColor
                        )
                    }
                } else {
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
                        if (isForwarded) {
                            ForwardedCallBadge(
                                forwardedNumber = forwardedNumber,
                                photoMode = false
                            )
                        }
                        if (!hdBadgeLabel.isNullOrBlank()) {
                            HdAudioBadge(label = hdBadgeLabel, photoMode = false)
                        }
                    }
                }
            } else {
                val hasLeadingBadge = !hdBadgeLabel.isNullOrBlank() || isForwarded
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isForwarded) {
                        ForwardedCallBadge(
                            forwardedNumber = forwardedNumber,
                            photoMode = photoMode
                        )
                    }
                    if (!hdBadgeLabel.isNullOrBlank()) {
                        HdAudioBadge(label = hdBadgeLabel, photoMode = photoMode)
                    }
                    PulsingStateLabel(
                        state = state,
                        showShadow = photoMode,
                        textColor = if (photoMode) Color.White else null,
                        showLeadingSpacer = !hasLeadingBadge
                    )
                }
            }
            if (isForwarded && forwardedNumber.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Forwarded from $forwardedNumber",
                    style = MaterialTheme.typography.labelSmall.copy(shadow = textShadow),
                    color = subtitleColor,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }

            val showManageParticipants = !photoMode && isActive && isConference && participantCount >= 2
            if (showManageParticipants || isSipTransport) {
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (showManageParticipants) {
                        Surface(
                            onClick = onManageParticipants,
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.32f)),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("header_manage_conference_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Groups,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Manage ($participantCount)",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    if (isSipTransport) {
                        val recPulseTransition = rememberInfiniteTransition(label = "rec_dot_pulse")
                        val recDotAlpha by recPulseTransition.animateFloat(
                            initialValue = 1f,
                            targetValue = 0.45f,
                            animationSpec = infiniteRepeatable(tween(750), RepeatMode.Reverse),
                            label = "rec_dot_alpha"
                        )
                        val recContainerColor = when {
                            isRecording -> Color(0xFFDC2626)
                            isRecordingPending -> Color(0xFFD97706)
                            photoMode -> Color.Black.copy(alpha = 0.45f)
                            else -> MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
                        }
                        val recBorderColor = when {
                            isRecording -> Color(0xFFFCA5A5).copy(alpha = 0.85f)
                            isRecordingPending -> Color(0xFFFDE68A).copy(alpha = 0.85f)
                            photoMode -> Color.White.copy(alpha = 0.42f)
                            else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                        }
                        val recContentColor = when {
                            isRecording || isRecordingPending -> Color.White
                            photoMode -> Color.White
                            else -> textColor.copy(alpha = 0.90f)
                        }
                        Surface(
                            onClick = onRecord,
                            shape = RoundedCornerShape(18.dp),
                            color = recContainerColor,
                            border = BorderStroke(if (isRecording) 1.5.dp else 1.dp, recBorderColor),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("call_control_record")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.RadioButtonChecked,
                                    contentDescription = when {
                                        isRecording -> "Stop recording"
                                        isRecordingPending -> "Cancel queued recording"
                                        else -> "Record call"
                                    },
                                    tint = if (isRecording) recContentColor.copy(alpha = recDotAlpha) else recContentColor,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = when {
                                        isRecording -> "Recording"
                                        isRecordingPending -> "Will Record"
                                        else -> "Record"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = recContentColor
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val isGlassHeader = LocalGlassMode.current != GlassMode.None
    when {
        !headerSpec.showCardContainer -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = if (compact) 8.dp else 14.dp)
                    .testTag("call_header_fullscreen_photo"),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                headerContent()
            }
        }
        isGlassHeader -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
            ) {
                GlassBlurredSurfaceBackdrop(
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier.matchParentSize().zIndex(0f),
                    alpha = 0.78f,
                    fillBlurRadius = 14.dp,
                    edgeBlurRadius = 20.dp
                )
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
        }
        else -> {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                tonalElevation = 4.dp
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
