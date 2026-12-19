package com.ipdial.ui.screens

import android.content.Intent
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState
import com.ipdial.data.model.IncomingCallMode
import com.ipdial.data.model.ThemeMode
import com.ipdial.ui.SipViewModel
import com.ipdial.ui.components.CallerNameWithTrueNameFlag
import com.ipdial.ui.components.TrueNameSpamBadge
import com.ipdial.ui.screens.call.ForwardedCallBadge
import com.ipdial.ui.screens.call.HdAudioBadge
import com.ipdial.ui.screens.call.OmniSwipeButtonsControls
import com.ipdial.ui.screens.call.PulsingStateLabel
import com.ipdial.ui.screens.call.TriActionCenterSwipeControls
import com.ipdial.ui.screens.call.resolveFullScreenPhotoHeaderSpec
import com.ipdial.ui.theme.EndRed
import com.ipdial.ui.theme.ForestGreen
import com.ipdial.ui.theme.GlassBlurredButtonBackdrop
import com.ipdial.ui.theme.GlassCallBackdrop
import com.ipdial.ui.theme.GlassColoredButtonBackdrop
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
import com.ipdial.ui.theme.glassColoredButtonContentColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun IncomingCallScreen(
    vm: SipViewModel,
    session: CallSession,
    onDismiss: (() -> Unit)? = null
) {
    val liveSession by vm.callSession.collectAsState()
    val incomingCallMode by vm.incomingCallMode.collectAsState()
    val currentSnapshot = liveSession ?: session
    val glassMode = LocalGlassMode.current
    val isGlass = glassMode != GlassMode.None
    if (currentSnapshot.state == CallState.DISCONNECTED || currentSnapshot.state == CallState.IDLE || liveSession == null) {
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
            val isDark = com.ipdial.ui.theme.LocalIsDarkTheme.current
            when {
                isGlass -> GlassCallBackdrop(mode = glassMode)
                incomingCallMode == IncomingCallMode.MinimalWhite ||
                    incomingCallMode == IncomingCallMode.PebbleSwipe -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(if (isDark) com.ipdial.ui.screens.call.MinimalDarkBackground else Color.White)
                    )
                }
                else -> Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
            }
        }
        return
    }
    Log.d("IncomingCallScreen", "Rendering IncomingCallScreen for ${currentSnapshot.remoteUri}")
    val accounts by vm.accounts.collectAsState()
    val contacts by vm.contacts.collectAsState()
    
    val effectiveSession = liveSession ?: session
    val hdBadgeLabel = com.ipdial.service.CallAudioQualityHelper.hdBadgeText(effectiveSession)
    val isForwardedSimCall = effectiveSession.transport == com.ipdial.data.model.CallTransport.SIM && effectiveSession.isForwarded
    val forwardedNumber = if (isForwardedSimCall) effectiveSession.forwardedNumber else ""
    val account = accounts.firstOrNull { it.id == effectiveSession.accountId }
    val viaLine = effectiveSession.lineLabel.ifBlank {
        account?.label?.ifBlank { account.domain }
            ?: if (effectiveSession.transport == com.ipdial.data.model.CallTransport.SIM) "SIM" else "SIP"
    }
    
    val contact = remember(session.remoteUri, contacts) {
        val cleanNumber = vm.cleanUri(session.remoteUri)
        vm.findContactByNumber(cleanNumber, contacts)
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
    val resolvedContact = contact ?: fallbackContact
    val trueNameCacheIndex by vm.trueNameCacheIndex.collectAsState()
    val trueNameSession by vm.trueNameSession.collectAsState()
    val callerDisplay = remember(
        effectiveSession.remoteUri,
        effectiveSession.remoteDisplayName,
        resolvedContact,
        trueNameCacheIndex,
        trueNameSession
    ) {
        vm.resolveCallerDisplay(effectiveSession.remoteUri, effectiveSession.remoteDisplayName, resolvedContact)
    }
    val displayName = callerDisplay.name
    val resolvedPhotoUri = remember(resolvedContact?.photoUri, callerDisplay.imageUrl) {
        resolvedContact?.photoUri
            ?: callerDisplay.imageUrl.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
    }

    // Fallback avatar color derived from the caller's name — same palette as the dialing screen.
    val avatarColors = listOf(
        Color(0xFF1E6B3C), Color(0xFF1769AA), Color(0xFF8E4A9B), Color(0xFFB05A2B), Color(0xFF4E5D8A)
    )
    val avatarColor = avatarColors[(displayName.hashCode() and Int.MAX_VALUE) % avatarColors.size]

    val themeMode by vm.themeMode.collectAsState()
    val fullScreenPhotoEnabled by vm.fullScreenContactPhoto.collectAsState()
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    val isDarkOrObsidian = themeMode == ThemeMode.Dark ||
        glassMode == GlassMode.Obsidian ||
        ((themeMode == ThemeMode.System || themeMode == ThemeMode.Dynamic) && systemDark)

    // Resolve the caller's hi-res photo for full-screen mode off the main thread.
    // Full-screen shows only when the setting is ON and a photo exists.
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val view = LocalView.current
    LaunchedEffect(effectiveSession.callId, effectiveSession.state) {
        hideSoftKeyboard(context, view, focusManager, keyboardController)
    }

    if (incomingCallMode == IncomingCallMode.MinimalWhite || incomingCallMode == IncomingCallMode.PebbleSwipe) {
        val cleanCallerNumber = vm.cleanUri(effectiveSession.remoteUri)
        com.ipdial.ui.screens.call.MinimalIncomingCallContent(
            primaryLabel = displayName,
            secondaryNumber = if (incomingCallMode == IncomingCallMode.PebbleSwipe) cleanCallerNumber else "",
            lineDetails = viaLine,
            photoUri = resolvedPhotoUri,
            swipeToAct = incomingCallMode == IncomingCallMode.PebbleSwipe,
            isTrueName = callerDisplay.isTrueName,
            isSpam = callerDisplay.isSpam,
            spamScore = callerDisplay.spamScore,
            isForwarded = isForwardedSimCall,
            forwardedNumber = forwardedNumber,
            onAnswer = { vm.answerCall() },
            onDecline = { vm.hangup() }
        )
        return
    }
    var fullScreenPhotoUri by remember { mutableStateOf<android.net.Uri?>(null) }
    LaunchedEffect(resolvedContact?.id, resolvedContact?.photoUri, fullScreenPhotoEnabled) {
        fullScreenPhotoUri = if (resolvedContact != null && fullScreenPhotoEnabled) {
            withContext(Dispatchers.IO) {
                com.ipdial.util.ContactPhotoUtil.resolveFullScreenUri(context, resolvedContact.id, resolvedContact.photoUri)
            }
        } else null
    }
    val showFullScreenPhoto = fullScreenPhotoEnabled && fullScreenPhotoUri != null

    val textColor = if (showFullScreenPhoto) Color.White else MaterialTheme.colorScheme.onBackground
    val subtitleColor = if (showFullScreenPhoto) Color.White.copy(alpha = 0.90f) else MaterialTheme.colorScheme.onSurfaceVariant
    val textShadow = if (showFullScreenPhoto) Shadow(
        color = Color.Black.copy(alpha = 0.90f),
        offset = Offset(0f, 2f),
        blurRadius = 6f
    ) else null

    Box(modifier = Modifier.fillMaxSize()) {
        // Pointer-blocking background layer so back layers behind call screen are never accessible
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
                val photoTransition = rememberInfiniteTransition(label = "incomingPhotoZoom")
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
                                    Color.Black.copy(alpha = 0.85f)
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

        val cleanNumber = vm.cleanUri(session.remoteUri)
        val headerSpec = resolveFullScreenPhotoHeaderSpec(
            photoMode = showFullScreenPhoto,
            displayName = displayName,
            number = cleanNumber
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (showFullScreenPhoto) {
                Spacer(Modifier.height(24.dp))

                Text(
                    text = viaLine,
                    style = MaterialTheme.typography.labelLarge.copy(shadow = textShadow),
                    color = subtitleColor,
                    maxLines = 1
                )

                Spacer(Modifier.height(6.dp))

                CallerNameWithTrueNameFlag(
                    name = headerSpec.primaryText,
                    isTrueName = callerDisplay.isTrueName,
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        shadow = textShadow
                    ),
                    color = textColor,
                    photoMode = true,
                    compactBadge = false,
                    modifier = Modifier.padding(horizontal = 24.dp)
                )
                if (callerDisplay.isSpam) {
                    Spacer(Modifier.height(4.dp))
                    TrueNameSpamBadge(spamScore = callerDisplay.spamScore, photoMode = true)
                }

                Spacer(Modifier.height(8.dp))

                val hasLeadingBadge = !hdBadgeLabel.isNullOrBlank() || isForwardedSimCall
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isForwardedSimCall) {
                        ForwardedCallBadge(
                            forwardedNumber = forwardedNumber,
                            photoMode = true
                        )
                    }
                    if (!hdBadgeLabel.isNullOrBlank()) {
                        HdAudioBadge(label = hdBadgeLabel, photoMode = true)
                    }
                    PulsingStateLabel(
                        state = CallState.INCOMING,
                        showShadow = true,
                        textColor = Color.White,
                        showLeadingSpacer = !hasLeadingBadge
                    )
                }
                if (isForwardedSimCall && forwardedNumber.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Forwarded from $forwardedNumber",
                        style = MaterialTheme.typography.labelSmall.copy(shadow = textShadow),
                        color = subtitleColor,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                }
            } else {
                Spacer(Modifier.height(48.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Incoming Call via $viaLine",
                        style = MaterialTheme.typography.titleMedium.copy(shadow = textShadow),
                        color = subtitleColor,
                    )
                    if (isForwardedSimCall) {
                        ForwardedCallBadge(
                            forwardedNumber = forwardedNumber,
                            photoMode = false
                        )
                    }
                    if (!hdBadgeLabel.isNullOrBlank()) {
                        HdAudioBadge(label = hdBadgeLabel, photoMode = false)
                    }
                }
                if (isForwardedSimCall && forwardedNumber.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Forwarded from $forwardedNumber",
                        style = MaterialTheme.typography.labelSmall.copy(shadow = textShadow),
                        color = subtitleColor,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.height(40.dp))

                CallerNameWithTrueNameFlag(
                    name = displayName,
                    isTrueName = callerDisplay.isTrueName,
                    style = MaterialTheme.typography.displayMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = if (displayName.length > 12) 30.sp else 40.sp,
                        shadow = textShadow
                    ),
                    color = textColor,
                    photoMode = false,
                    compactBadge = false,
                    modifier = Modifier.padding(horizontal = 24.dp)
                )

                if (headerSpec.showSecondaryNumber) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = cleanNumber,
                        style = MaterialTheme.typography.titleLarge.copy(shadow = textShadow),
                        color = subtitleColor
                    )
                }
                if (callerDisplay.isSpam) {
                    Spacer(Modifier.height(8.dp))
                    TrueNameSpamBadge(spamScore = callerDisplay.spamScore, photoMode = false)
                }

                Spacer(Modifier.height(48.dp))

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(180.dp)
                ) {
                    IncomingRippleRings()
                    com.ipdial.ui.components.ContactAvatar(
                        name = displayName,
                        photoUri = resolvedPhotoUri,
                        size = 148.dp,
                        backgroundColor = avatarColor,
                        contentColor = Color.White,
                        modifier = Modifier.border(3.dp, Color.White.copy(alpha = 0.85f), CircleShape)
                    )
                }
                Spacer(Modifier.height(24.dp))

                // Pulsing status with animated dots — matches the dialing screen's
                // "Calling / Ringing" label during the pre-connected phase.
                PulsingStateLabel(
                    state = CallState.INCOMING,
                    showShadow = false,
                    textColor = null
                )
            }
        }

        if (incomingCallMode == IncomingCallMode.Slider) {
            var offsetX by remember { mutableFloatStateOf(0f) }
            val density = LocalDensity.current
            val dragRange = with(density) { 110.dp.toPx() }
            val swipeThreshold = dragRange * 0.5f

            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 110.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(320.dp)
                        .height(80.dp)
                        .then(
                            if (isGlass) {
                                Modifier
                            } else {
                                Modifier
                                    .clip(RoundedCornerShape(40.dp))
                                    .background(Color.White.copy(alpha = 0.18f))
                                    .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(40.dp))
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (isGlass) {
                        GlassBlurredButtonBackdrop(
                            shape = RoundedCornerShape(40.dp),
                            modifier = Modifier.matchParentSize().zIndex(0f),
                            alpha = 0.72f,
                            fillBlurRadius = 12.dp,
                            edgeBlurRadius = 18.dp,
                            rimBlurRadius = 3.dp
                        )
                    }
                    val infiniteTransition = rememberInfiniteTransition(label = "iconScale")
                    val scale by infiniteTransition.animateFloat(
                        initialValue = 1f,
                        targetValue = 1.3f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(1000, easing = FastOutSlowInEasing),
                            repeatMode = RepeatMode.Reverse
                        ),
                        label = "iconScale"
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth().zIndex(0.8f).padding(horizontal = 32.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val endCueColor = if (glassMode == GlassMode.Obsidian) Color(0xFFFDA4AF) else Color(0xFFB91C1C)
                        val answerCueColor = if (glassMode == GlassMode.Obsidian) Color(0xFF6EE7B7) else Color(0xFF047857)
                        Icon(
                            Icons.Default.CallEnd,
                            contentDescription = null,
                            tint = if (isGlass) {
                                endCueColor.copy(alpha = if (offsetX < -40) 1f else 0.88f)
                            } else {
                                if (offsetX < -40) EndRed else EndRed.copy(alpha = 0.65f)
                            },
                            modifier = Modifier.size(32.dp).let { if (offsetX <= 0) it.graphicsLayer(scaleX = scale, scaleY = scale) else it }
                        )
                        Icon(
                            Icons.Default.Call,
                            contentDescription = null,
                            tint = if (isGlass) {
                                answerCueColor.copy(alpha = if (offsetX > 40) 1f else 0.88f)
                            } else {
                                if (offsetX > 40) ForestGreen else ForestGreen.copy(alpha = 0.65f)
                            },
                            modifier = Modifier.size(32.dp).let { if (offsetX >= 0) it.graphicsLayer(scaleX = scale, scaleY = scale) else it }
                        )
                    }

                    val infiniteRipple = rememberInfiniteTransition(label = "ripple")
                    val rippleScale by infiniteRipple.animateFloat(
                        initialValue = 1f,
                        targetValue = 1.8f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(1500, easing = LinearEasing),
                            repeatMode = RepeatMode.Restart
                        ),
                        label = "rippleScale"
                    )
                    val rippleAlpha by infiniteRipple.animateFloat(
                        initialValue = 0.5f,
                        targetValue = 0f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(1500, easing = LinearEasing),
                            repeatMode = RepeatMode.Restart
                        ),
                        label = "rippleAlpha"
                    )

                    Box(modifier = Modifier.offset { IntOffset(offsetX.roundToInt(), 0) }, contentAlignment = Alignment.Center) {
                        if (offsetX == 0f) {
                            Box(
                                modifier = Modifier
                                    .size(96.dp)
                                    .graphicsLayer(scaleX = rippleScale, scaleY = rippleScale, alpha = rippleAlpha)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(96.dp)
                                .then(
                                    if (isGlass) {
                                        Modifier
                                    } else {
                                        Modifier
                                            .shadow(elevation = 12.dp, shape = CircleShape)
                                            .clip(CircleShape)
                                            .background(
                                                when {
                                                    offsetX < -40 -> EndRed
                                                    offsetX > 40 -> ForestGreen
                                                    isDarkOrObsidian -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f)
                                                    else -> MaterialTheme.colorScheme.surfaceVariant
                                                }
                                            )
                                            .border(2.dp, if (isDarkOrObsidian) Color.White.copy(alpha = 0.4f) else Color.White.copy(alpha = 0.5f), CircleShape)
                                    }
                                )
                                .testTag("incoming_call_slider")
                                .draggable(
                                    orientation = Orientation.Horizontal,
                                    state = rememberDraggableState { delta ->
                                        offsetX = (offsetX + delta).coerceIn(-dragRange, dragRange)
                                    },
                                    onDragStopped = {
                                        when {
                                            offsetX >= swipeThreshold -> vm.answerCall()
                                            offsetX <= -swipeThreshold -> vm.hangup()
                                        }
                                        offsetX = 0f
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isGlass) {
                                when {
                                    offsetX < -40 -> GlassColoredButtonBackdrop(
                                        color = EndRed,
                                        shape = CircleShape,
                                        modifier = Modifier.matchParentSize().zIndex(0f)
                                    )
                                    offsetX > 40 -> GlassColoredButtonBackdrop(
                                        color = ForestGreen,
                                        shape = CircleShape,
                                        modifier = Modifier.matchParentSize().zIndex(0f)
                                    )
                                    else -> GlassBlurredButtonBackdrop(
                                        shape = CircleShape,
                                        modifier = Modifier.matchParentSize().zIndex(0f),
                                        alpha = 0.84f,
                                        fillBlurRadius = 11.dp,
                                        edgeBlurRadius = 16.dp,
                                        rimBlurRadius = 3.dp
                                    )
                                }
                            }
                            val sliderThumbTint = when {
                                isGlass && offsetX < -40 -> glassColoredButtonContentColor(EndRed)
                                isGlass && offsetX > 40 -> glassColoredButtonContentColor(ForestGreen)
                                isGlass && glassMode == GlassMode.Obsidian -> Color(0xFF6EE7B7)
                                isGlass -> Color(0xFF065F46)
                                isDarkOrObsidian || offsetX < -40 || offsetX > 40 -> Color.White
                                else -> ForestGreen
                            }
                            Icon(
                                imageVector = when {
                                    offsetX < -40 -> Icons.Default.CallEnd
                                    else -> Icons.Default.Call
                                },
                                contentDescription = null,
                                tint = sliderThumbTint,
                                modifier = Modifier.zIndex(1f).size(36.dp)
                            )
                        }
                    }
                }
            }
        }

        if (incomingCallMode == IncomingCallMode.Buttons) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 64.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(64.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val buttonLabelColor = if (showFullScreenPhoto) {
                        Color.White.copy(alpha = 0.94f)
                    } else if (isGlass) {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.90f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(64.dp)
                        ) {
                            if (isGlass) {
                                GlassColoredButtonBackdrop(
                                    color = EndRed,
                                    shape = CircleShape,
                                    edgeBlurRadius = 10.dp,
                                    modifier = Modifier.matchParentSize().zIndex(0f)
                                )
                            }
                            IconButton(
                                onClick = { vm.hangup() },
                                modifier = Modifier
                                    .matchParentSize()
                                    .zIndex(1f)
                                    .then(
                                        if (isGlass) Modifier.clip(CircleShape)
                                        else Modifier
                                            .shadow(8.dp, CircleShape)
                                            .clip(CircleShape)
                                            .background(EndRed)
                                            .border(1.5.dp, Color.White.copy(alpha = 0.40f), CircleShape)
                                    )
                                    .testTag("incoming_decline_button")
                            ) {
                                Icon(
                                    Icons.Default.CallEnd,
                                    contentDescription = "Decline",
                                    tint = glassColoredButtonContentColor(EndRed),
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Decline",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Medium,
                                letterSpacing = 0.25.sp
                            ),
                            color = buttonLabelColor
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(64.dp)
                        ) {
                            if (isGlass) {
                                GlassColoredButtonBackdrop(
                                    color = ForestGreen,
                                    shape = CircleShape,
                                    edgeBlurRadius = 10.dp,
                                    modifier = Modifier.matchParentSize().zIndex(0f)
                                )
                            }
                            IconButton(
                                onClick = { vm.answerCall() },
                                modifier = Modifier
                                    .matchParentSize()
                                    .zIndex(1f)
                                    .then(
                                        if (isGlass) Modifier.clip(CircleShape)
                                        else Modifier
                                            .shadow(8.dp, CircleShape)
                                            .clip(CircleShape)
                                            .background(ForestGreen)
                                            .border(1.5.dp, Color.White.copy(alpha = 0.40f), CircleShape)
                                    )
                                    .testTag("incoming_answer_button")
                            ) {
                                Icon(
                                    Icons.Default.Call,
                                    contentDescription = "Answer",
                                    tint = glassColoredButtonContentColor(ForestGreen),
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Answer",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Medium,
                                letterSpacing = 0.25.sp
                            ),
                            color = buttonLabelColor
                        )
                    }
                }
            }
        }

        if (incomingCallMode == IncomingCallMode.OmniSwipe) {
            OmniSwipeButtonsControls(
                showFullScreenPhoto = showFullScreenPhoto,
                onAnswer = { vm.answerCall() },
                onDecline = { vm.hangup() },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }

        if (incomingCallMode == IncomingCallMode.TriAction) {
            var showQuickReplySheet by remember { mutableStateOf(false) }
            val cleanCallerNumber = remember(effectiveSession.remoteUri) {
                vm.cleanUri(effectiveSession.remoteUri)
            }
            TriActionCenterSwipeControls(
                showFullScreenPhoto = showFullScreenPhoto,
                onAnswer = { vm.answerCall() },
                onDecline = { vm.hangup() },
                onMessage = { showQuickReplySheet = true },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
            if (showQuickReplySheet) {
                IncomingQuickReplySheet(
                    callerName = displayName,
                    callerNumber = cleanCallerNumber,
                    onDismiss = { showQuickReplySheet = false },
                    onSendReply = { messageText ->
                        showQuickReplySheet = false
                        val target = cleanCallerNumber.trim()
                        if (target.isBlank()) {
                            Toast.makeText(context, "No phone number to message", Toast.LENGTH_SHORT).show()
                        } else {
                            val smsIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(target)}")).apply {
                                if (!messageText.isNullOrBlank()) {
                                    putExtra("sms_body", messageText)
                                }
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            val launched = runCatching { context.startActivity(smsIntent) }.isSuccess
                            if (launched) {
                                vm.hangup()
                            } else {
                                Toast.makeText(context, "No messaging app found", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IncomingQuickReplySheet(
    callerName: String,
    callerNumber: String,
    onDismiss: () -> Unit,
    onSendReply: (String?) -> Unit
) {
    val quickReplies = remember {
        listOf(
            "I'll call you right back",
            "Can't talk right now, please text",
            "On my way"
        )
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Reply with message",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (callerNumber.isNotBlank()) {
                Text(
                    text = if (callerName.isNotBlank() && callerName != callerNumber) {
                        "$callerName • $callerNumber"
                    } else {
                        callerNumber
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(4.dp))
            quickReplies.forEachIndexed { index, reply ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onSendReply(reply) }
                        .testTag("incoming_quick_reply_$index")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Message,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = reply,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onSendReply(null) }
                    .testTag("incoming_quick_reply_custom")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Write a custom message",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }
    }
}

/**
 * Animated concentric circular ripples that expand outward from the avatar
 * while the call is ringing / incoming (before the user answers).
 */
@Composable
private fun IncomingRippleRings() {
    val transition = rememberInfiniteTransition(label = "incoming_ripple")

    // Ring 1 — expands & fades.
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
    // Ring 2 — staggered 800ms behind Ring 1 for a continuous "ping" effect.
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

    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(180.dp)) {
        IncomingRippleRing(scale = ring1Scale, alpha = ring1Alpha, ringColor = Color(0xFF35B978))
        IncomingRippleRing(scale = ring2Scale, alpha = ring2Alpha, ringColor = Color(0xFF35B978))
    }
}

@Composable
private fun IncomingRippleRing(scale: Float, alpha: Float, ringColor: Color) {
    Box(
        modifier = Modifier
            .size(148.dp)
            .scale(scale)
            .border(3.dp, ringColor.copy(alpha = alpha), CircleShape)
    )
}
