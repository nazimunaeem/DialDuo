package com.ipdial.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallMerge
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.SwapCalls
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.ipdial.data.model.InCallStyle
import com.ipdial.data.model.IncomingCallMode
import com.ipdial.ui.SipViewModel
import com.ipdial.ui.components.ContactAvatar
import com.ipdial.ui.screens.call.MinimalAnswerGreen
import com.ipdial.ui.screens.call.MinimalAnswerPebbleShape
import com.ipdial.ui.screens.call.MinimalDarkAnswerGreen
import com.ipdial.ui.screens.call.MinimalDarkBackground
import com.ipdial.ui.screens.call.MinimalDarkDeclineRed
import com.ipdial.ui.screens.call.MinimalDeclineBlobShape
import com.ipdial.ui.screens.call.MinimalDeclineRed
import com.ipdial.ui.theme.EndRed
import com.ipdial.ui.theme.ForestGreen
import com.ipdial.ui.theme.GlassBlurredButtonBackdrop
import com.ipdial.ui.theme.GlassColoredButtonBackdrop
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
import com.ipdial.ui.theme.LocalIsDarkTheme
import com.ipdial.ui.theme.glass
import com.ipdial.ui.theme.glassColoredButtonContentColor
import com.ipdial.ui.theme.glassTopBar
import com.ipdial.ui.theme.glassTopBarColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IncomingCallSettingsScreen(
    vm: SipViewModel,
    onBack: () -> Unit
) {
    val incomingCallMode by vm.incomingCallMode.collectAsState()
    val inCallStyle by vm.inCallStyle.collectAsState()
    val context = LocalContext.current
    val isGlass = LocalGlassMode.current != GlassMode.None
    val scrollState = rememberScrollState()

    Scaffold(
        containerColor = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Call Style") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = glassTopBarColors(),
                modifier = Modifier.then(if (isGlass) Modifier.glassTopBar() else Modifier)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(if (isGlass) Color.Transparent else MaterialTheme.colorScheme.background)
                .verticalScroll(scrollState)
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(6.dp))

                Text(
                    text = "Incoming Call Style",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)
                )

                Spacer(Modifier.height(6.dp))

                val previewShape = RoundedCornerShape(16.dp)
                val isDark = LocalIsDarkTheme.current
                val isPebbleMode = incomingCallMode == IncomingCallMode.MinimalWhite ||
                    incomingCallMode == IncomingCallMode.PebbleSwipe
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .then(
                            if (isGlass) Modifier.glass(previewShape) else Modifier
                        ),
                    shape = previewShape,
                    colors = CardDefaults.cardColors(
                        containerColor = when {
                            isGlass -> Color.Transparent
                            isPebbleMode -> if (isDark) MinimalDarkBackground else Color.White
                            else -> MaterialTheme.colorScheme.surface
                        }
                    ),
                    border = if (isPebbleMode && !isGlass) {
                        CardDefaults.outlinedCardBorder().copy(
                            brush = SolidColor(if (isDark) Color(0xFF2B313C) else Color(0xFFE6E8EC))
                        )
                    } else null
                ) {
                    if (isPebbleMode) {
                        PebblePreviewCard(swipeMode = incomingCallMode == IncomingCallMode.PebbleSwipe)
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(188.dp)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = "Incoming Call",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "John Doe",
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontWeight = FontWeight.SemiBold
                                ),
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.weight(1f))

                            if (incomingCallMode == IncomingCallMode.Slider) {
                                Box(
                                    modifier = Modifier
                                        .width(204.dp)
                                        .height(44.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isGlass) {
                                        GlassBlurredButtonBackdrop(
                                            shape = RoundedCornerShape(22.dp),
                                            modifier = Modifier.matchParentSize().zIndex(0f),
                                            alpha = 0.72f
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .matchParentSize()
                                                .clip(RoundedCornerShape(22.dp))
                                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth().zIndex(1f).padding(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.Default.CallEnd,
                                            contentDescription = null,
                                            tint = if (isGlass) Color(0xFFBE123C).copy(alpha = 0.75f) else EndRed.copy(alpha = 0.4f),
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Box(
                                            modifier = Modifier.size(44.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (isGlass) {
                                                GlassBlurredButtonBackdrop(
                                                    shape = CircleShape,
                                                    modifier = Modifier.matchParentSize().zIndex(0f),
                                                    alpha = 0.88f
                                                )
                                            } else {
                                                Box(
                                                    modifier = Modifier
                                                        .matchParentSize()
                                                        .clip(CircleShape)
                                                        .background(MaterialTheme.colorScheme.surface)
                                                        .border(
                                                            1.dp,
                                                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f),
                                                            CircleShape
                                                        )
                                                )
                                            }
                                            Icon(
                                                Icons.Default.Call,
                                                contentDescription = null,
                                                tint = if (isGlass) Color(0xFF065F46) else ForestGreen,
                                                modifier = Modifier.zIndex(1f).size(19.dp)
                                            )
                                        }
                                        Icon(
                                            Icons.Default.Call,
                                            contentDescription = null,
                                            tint = if (isGlass) Color(0xFF047857).copy(alpha = 0.75f) else ForestGreen.copy(alpha = 0.4f),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            } else {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(32.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Box(
                                            modifier = Modifier.size(44.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (isGlass) {
                                                GlassColoredButtonBackdrop(
                                                    color = EndRed,
                                                    shape = CircleShape,
                                                    modifier = Modifier.matchParentSize().zIndex(0f)
                                                )
                                            } else {
                                                Box(
                                                    modifier = Modifier
                                                        .matchParentSize()
                                                        .clip(CircleShape)
                                                        .background(EndRed)
                                                )
                                            }
                                            Icon(
                                                Icons.Default.CallEnd,
                                                contentDescription = null,
                                                tint = glassColoredButtonContentColor(EndRed),
                                                modifier = Modifier.zIndex(1f).size(20.dp)
                                            )
                                        }
                                        Spacer(Modifier.height(3.dp))
                                        Text(
                                            "Decline",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Box(
                                            modifier = Modifier.size(44.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (isGlass) {
                                                GlassColoredButtonBackdrop(
                                                    color = ForestGreen,
                                                    shape = CircleShape,
                                                    modifier = Modifier.matchParentSize().zIndex(0f)
                                                )
                                            } else {
                                                Box(
                                                    modifier = Modifier
                                                        .matchParentSize()
                                                        .clip(CircleShape)
                                                        .background(ForestGreen)
                                                )
                                            }
                                            Icon(
                                                Icons.Default.Call,
                                                contentDescription = null,
                                                tint = glassColoredButtonContentColor(ForestGreen),
                                                modifier = Modifier.zIndex(1f).size(20.dp)
                                            )
                                        }
                                        Spacer(Modifier.height(3.dp))
                                        Text(
                                            "Answer",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = if (incomingCallMode == IncomingCallMode.Slider) {
                                    "Swipe left to decline, right to answer"
                                } else {
                                    "Tap to answer or decline"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                Text(
                    text = "Choose Style",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)
                )

                Spacer(Modifier.height(4.dp))

                IncomingStyleOptionCard(
                    title = "Slider",
                    subtitle = "Swipe-to-answer pill with gesture controls",
                    selected = incomingCallMode == IncomingCallMode.Slider,
                    isGlass = isGlass,
                    testTag = "incoming_style_slider",
                    onClick = { vm.setIncomingCallMode(context, IncomingCallMode.Slider) }
                )

                IncomingStyleOptionCard(
                    title = "Buttons",
                    subtitle = "Two distinct Answer & Decline buttons",
                    selected = incomingCallMode == IncomingCallMode.Buttons,
                    isGlass = isGlass,
                    testTag = "incoming_style_buttons",
                    onClick = { vm.setIncomingCallMode(context, IncomingCallMode.Buttons) }
                )

                IncomingStyleOptionCard(
                    title = "Pebble Tap",
                    subtitle = "Tap organic pebble buttons with minimal line details",
                    selected = incomingCallMode == IncomingCallMode.MinimalWhite,
                    isGlass = isGlass,
                    testTag = "incoming_style_minimal_white",
                    onClick = { vm.setIncomingCallMode(context, IncomingCallMode.MinimalWhite) }
                )

                IncomingStyleOptionCard(
                    title = "Pebble Swipe",
                    subtitle = "Swipe red up & right, green up & left",
                    selected = incomingCallMode == IncomingCallMode.PebbleSwipe,
                    isGlass = isGlass,
                    testTag = "incoming_style_pebble_swipe",
                    onClick = { vm.setIncomingCallMode(context, IncomingCallMode.PebbleSwipe) }
                )

                Spacer(Modifier.height(14.dp))

                Text(
                    text = "In-Call Style",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)
                )

                Spacer(Modifier.height(6.dp))

                InCallStylePreviewCard(
                    style = inCallStyle,
                    isGlass = isGlass
                )

                Spacer(Modifier.height(6.dp))

                IncomingStyleOptionCard(
                    title = "Basalt",
                    subtitle = "Keypad, End Call & Mute with Audio & More above",
                    selected = inCallStyle == InCallStyle.Classic,
                    isGlass = isGlass,
                    testTag = "incall_style_classic",
                    onClick = { vm.setInCallStyle(context, InCallStyle.Classic) }
                )

                IncomingStyleOptionCard(
                    title = "Garnet",
                    subtitle = "Compact red hangup pill with Audio, Keypad, Mute & More",
                    selected = inCallStyle == InCallStyle.RedPillEight,
                    isGlass = isGlass,
                    testTag = "incall_style_red_pill_eight",
                    onClick = { vm.setInCallStyle(context, InCallStyle.RedPillEight) }
                )

                Spacer(Modifier.height(10.dp))

                com.ipdial.ui.components.SupportKoriBanner(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }
        }
    }
}

@Composable
private fun PebblePreviewCard(swipeMode: Boolean = false) {
    val glassMode = LocalGlassMode.current
    val isGlass = glassMode != GlassMode.None
    val isQuartz = glassMode == GlassMode.Quartz
    val isDark = LocalIsDarkTheme.current
    val density = LocalDensity.current

    val primaryColor = when {
        isQuartz -> Color(0xFF0F172A)
        isGlass || isDark -> Color(0xFFF3F4F6)
        else -> Color(0xFF1F2229)
    }
    val secondaryColor = when {
        isQuartz -> Color(0xFF475569)
        isGlass || isDark -> Color(0xFF9CA3AF)
        else -> Color(0xFF8A8F99)
    }
    val avatarOutline = when {
        isQuartz -> Color.White.copy(alpha = 0.88f)
        isGlass -> Color.White.copy(alpha = 0.34f)
        isDark -> Color(0xFF343B48)
        else -> Color(0xFFD2D6DE)
    }
    val avatarBg = when {
        isGlass -> Color.Transparent
        isDark -> Color(0xFF151922)
        else -> Color.White
    }

    val previewTransition = rememberInfiniteTransition(label = "pebble_preview")
    val previewBobDp by previewTransition.animateFloat(
        initialValue = 0f,
        targetValue = if (swipeMode) -6f else 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "preview_bob"
    )
    val chevronRiseDp by previewTransition.animateFloat(
        initialValue = 2f,
        targetValue = -4f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "preview_chevron"
    )
    val chevronAlpha by previewTransition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "preview_chevron_alpha"
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(188.dp)
            .then(
                if (isGlass) Modifier else Modifier.background(
                    if (isDark) MinimalDarkBackground else Color.White
                )
            )
    ) {
        Icon(
            imageVector = Icons.Default.Close,
            contentDescription = null,
            tint = primaryColor,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 12.dp, end = 12.dp)
                .size(15.dp)
        )

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 18.dp, start = 16.dp, end = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .border(
                        width = 1.2.dp,
                        color = avatarOutline,
                        shape = CircleShape
                    )
                    .clip(CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (isGlass) {
                    GlassBlurredButtonBackdrop(
                        shape = CircleShape,
                        modifier = Modifier.matchParentSize().zIndex(0f),
                        alpha = if (isQuartz) 0.78f else 0.70f
                    )
                }
                ContactAvatar(
                    name = "Simon",
                    photoUri = null,
                    size = 46.dp,
                    backgroundColor = avatarBg,
                    contentColor = primaryColor,
                    modifier = Modifier.zIndex(1f)
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Simon",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = 15.sp
                ),
                color = primaryColor,
                textAlign = TextAlign.Center
            )
            Text(
                text = "SIM 1",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = secondaryColor,
                textAlign = TextAlign.Center
            )
        }

        // Flush bottom-left Hangup Pebble in preview
        val declineTint = if (isGlass) glassColoredButtonContentColor(EndRed) else Color.White
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .width(96.dp)
                .height(80.dp)
                .graphicsLayer {
                    if (swipeMode) {
                        val step = with(density) { (previewBobDp * 0.4f).dp.toPx() }
                        translationX = -step
                        translationY = step
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            if (isGlass) {
                GlassColoredButtonBackdrop(
                    color = EndRed,
                    shape = MinimalDeclineBlobShape,
                    modifier = Modifier.matchParentSize().zIndex(0f)
                )
            } else {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .zIndex(0f)
                        .clip(MinimalDeclineBlobShape)
                        .background(if (isDark) MinimalDarkDeclineRed else MinimalDeclineRed)
                )
            }
            Column(
                modifier = Modifier
                    .zIndex(1f)
                    .padding(end = 4.dp, top = if (swipeMode) 2.dp else 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (swipeMode) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowUp,
                        contentDescription = null,
                        tint = declineTint.copy(alpha = chevronAlpha),
                        modifier = Modifier
                            .size(13.dp)
                            .graphicsLayer {
                                rotationZ = 45f
                                val step = with(density) { (chevronRiseDp * 0.55f).dp.toPx() }
                                translationX = -step
                                translationY = step
                            }
                    )
                }
                Icon(
                    imageVector = Icons.Default.CallEnd,
                    contentDescription = null,
                    tint = declineTint,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // Enlarged Green Answer Pebble in preview
        val answerTint = if (isGlass) glassColoredButtonContentColor(ForestGreen) else Color.White
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 12.dp, bottom = 22.dp)
                .size(64.dp)
                .graphicsLayer {
                    if (swipeMode) {
                        val step = with(density) { (previewBobDp * 0.55f).dp.toPx() }
                        translationX = step
                        translationY = step
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            if (isGlass) {
                GlassColoredButtonBackdrop(
                    color = ForestGreen,
                    shape = MinimalAnswerPebbleShape,
                    modifier = Modifier.matchParentSize().zIndex(0f)
                )
            } else {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .zIndex(0f)
                        .clip(MinimalAnswerPebbleShape)
                        .background(if (isDark) MinimalDarkAnswerGreen else MinimalAnswerGreen)
                )
            }
            Column(
                modifier = Modifier
                    .zIndex(1f)
                    .padding(bottom = 1.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (swipeMode) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowUp,
                        contentDescription = null,
                        tint = answerTint.copy(alpha = chevronAlpha),
                        modifier = Modifier
                            .size(13.dp)
                            .graphicsLayer {
                                rotationZ = -45f
                                val step = with(density) { (chevronRiseDp * 0.55f).dp.toPx() }
                                translationX = step
                                translationY = step
                            }
                    )
                }
                Icon(
                    imageVector = Icons.Default.Call,
                    contentDescription = null,
                    tint = answerTint,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}

@Composable
private fun IncomingStyleOptionCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    isGlass: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val optionShape = RoundedCornerShape(12.dp)
    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 2.dp)
            .heightIn(min = 48.dp)
            .testTag(testTag)
            .then(if (isGlass) Modifier.glass(optionShape) else Modifier),
        shape = optionShape,
        colors = CardDefaults.cardColors(
            containerColor = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surface
        ),
        border = if (selected) {
            CardDefaults.outlinedCardBorder().copy(
                brush = SolidColor(MaterialTheme.colorScheme.primary)
            )
        } else null
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = selected,
                onClick = null
            )
            Spacer(Modifier.width(10.dp))
            Column {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun InCallStylePreviewCard(
    style: InCallStyle,
    isGlass: Boolean
) {
    val previewShape = RoundedCornerShape(16.dp)
    var showMorePreview by remember(style) { mutableStateOf(false) }

    Card(
        onClick = { showMorePreview = !showMorePreview },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .then(if (isGlass) Modifier.glass(previewShape) else Modifier),
        shape = previewShape,
        colors = CardDefaults.cardColors(
            containerColor = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surface
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = if (showMorePreview) "01:24  •  Tap to collapse" else "01:24  •  Tap More to preview",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))

            if (style == InCallStyle.Classic) {
                val extraRow1 = listOf(
                    Icons.Default.Groups,
                    Icons.Default.SwapCalls,
                    Icons.AutoMirrored.Filled.CallMerge
                )
                val extraRow2 = listOf(
                    Icons.Default.PersonAdd,
                    Icons.Default.Pause
                )
                AnimatedVisibility(
                    visible = showMorePreview,
                    enter = fadeIn(tween(180)) + expandVertically(tween(200), expandFrom = Alignment.Bottom),
                    exit = fadeOut(tween(140)) + shrinkVertically(tween(180), shrinkTowards = Alignment.Bottom)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            extraRow1.forEach { ic ->
                                PreviewControlCircle(icon = ic, isGlass = isGlass, size = 32.dp, iconSize = 15.dp)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            extraRow2.forEach { ic ->
                                PreviewControlCircle(icon = ic, isGlass = isGlass, size = 32.dp, iconSize = 15.dp)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PreviewControlCircle(icon = Icons.Default.PhoneInTalk, isGlass = isGlass, size = 32.dp, iconSize = 15.dp)
                    PreviewControlCircle(
                        icon = if (showMorePreview) Icons.Default.KeyboardArrowDown else Icons.Default.MoreHoriz,
                        isGlass = isGlass,
                        size = 32.dp,
                        iconSize = 15.dp
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PreviewControlCircle(icon = Icons.Default.Dialpad, isGlass = isGlass, size = 32.dp, iconSize = 15.dp)
                    Box(
                        modifier = Modifier.size(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isGlass) {
                            GlassColoredButtonBackdrop(
                                color = EndRed,
                                shape = CircleShape,
                                edgeBlurRadius = 6.dp,
                                modifier = Modifier.matchParentSize().zIndex(0f)
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .clip(CircleShape)
                                    .background(EndRed)
                                    .border(1.dp, Color.White.copy(alpha = 0.38f), CircleShape)
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.CallEnd,
                            contentDescription = null,
                            tint = glassColoredButtonContentColor(EndRed),
                            modifier = Modifier.zIndex(1f).size(15.dp)
                        )
                    }
                    PreviewControlCircle(icon = Icons.Default.Mic, isGlass = isGlass, size = 32.dp, iconSize = 15.dp)
                }
            } else {
                val extraRow1 = listOf(
                    Icons.Default.Groups,
                    Icons.Default.SwapCalls,
                    Icons.AutoMirrored.Filled.CallMerge
                )
                val extraRow2 = listOf(
                    Icons.Default.PersonAdd,
                    Icons.Default.Pause
                )
                val primaryRow = listOf(
                    Icons.AutoMirrored.Filled.VolumeUp,
                    Icons.Default.Dialpad,
                    Icons.Default.Mic,
                    if (showMorePreview) Icons.Default.KeyboardArrowDown else Icons.Default.MoreHoriz
                )
                AnimatedVisibility(
                    visible = showMorePreview,
                    enter = fadeIn(tween(180)) + expandVertically(tween(200), expandFrom = Alignment.Bottom),
                    exit = fadeOut(tween(140)) + shrinkVertically(tween(180), shrinkTowards = Alignment.Bottom)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            extraRow1.forEach { ic ->
                                PreviewControlCircle(icon = ic, isGlass = isGlass, size = 30.dp, iconSize = 14.dp)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            extraRow2.forEach { ic ->
                                PreviewControlCircle(icon = ic, isGlass = isGlass, size = 30.dp, iconSize = 14.dp)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    primaryRow.forEach { ic ->
                        PreviewControlCircle(icon = ic, isGlass = isGlass, size = 30.dp, iconSize = 14.dp)
                    }
                }
                Spacer(Modifier.height(8.dp))
                val pillShape = RoundedCornerShape(50)
                Box(
                    modifier = Modifier
                        .width(78.dp)
                        .height(28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (isGlass) {
                        GlassColoredButtonBackdrop(
                            color = EndRed,
                            shape = pillShape,
                            edgeBlurRadius = 6.dp,
                            modifier = Modifier.matchParentSize().zIndex(0f)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .clip(pillShape)
                                .background(EndRed)
                                .border(1.dp, Color.White.copy(alpha = 0.38f), pillShape)
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.zIndex(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CallEnd,
                            contentDescription = null,
                            tint = glassColoredButtonContentColor(EndRed),
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "End call",
                            color = glassColoredButtonContentColor(EndRed),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewControlCircle(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isGlass: Boolean,
    size: androidx.compose.ui.unit.Dp = 44.dp,
    iconSize: androidx.compose.ui.unit.Dp = 20.dp
) {
    Box(
        modifier = Modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        if (isGlass) {
            GlassBlurredButtonBackdrop(
                shape = CircleShape,
                modifier = Modifier.matchParentSize().zIndex(0f),
                alpha = 0.74f,
                fillBlurRadius = 7.dp,
                edgeBlurRadius = 11.dp
            )
        } else {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f), CircleShape)
            )
        }
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.zIndex(1f).size(iconSize)
        )
    }
}

