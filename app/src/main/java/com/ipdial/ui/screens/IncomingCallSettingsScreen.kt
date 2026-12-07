package com.ipdial.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowUp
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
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
    val context = LocalContext.current
    val isGlass = LocalGlassMode.current != GlassMode.None
    val scrollState = rememberScrollState()

    Scaffold(
        containerColor = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Incoming Call Style") },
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
                Spacer(Modifier.height(16.dp))

                Text(
                    text = "Preview",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(16.dp))

                val previewShape = RoundedCornerShape(20.dp)
                val isDark = LocalIsDarkTheme.current
                val isPebbleMode = incomingCallMode == IncomingCallMode.MinimalWhite ||
                    incomingCallMode == IncomingCallMode.PebbleSwipe
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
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
                                .height(360.dp)
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = "Incoming Call",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(24.dp))
                            Text(
                                text = "John Doe",
                                style = MaterialTheme.typography.displaySmall.copy(
                                    fontWeight = FontWeight.SemiBold
                                ),
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.weight(1f))

                            if (incomingCallMode == IncomingCallMode.Slider) {
                                Box(
                                    modifier = Modifier
                                        .width(240.dp)
                                        .height(56.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isGlass) {
                                        GlassBlurredButtonBackdrop(
                                            shape = RoundedCornerShape(28.dp),
                                            modifier = Modifier.matchParentSize().zIndex(0f),
                                            alpha = 0.72f
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .matchParentSize()
                                                .clip(RoundedCornerShape(28.dp))
                                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth().zIndex(1f).padding(horizontal = 20.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.Default.CallEnd,
                                            contentDescription = null,
                                            tint = if (isGlass) Color(0xFFBE123C).copy(alpha = 0.75f) else EndRed.copy(alpha = 0.4f),
                                            modifier = Modifier.size(24.dp)
                                        )
                                        Box(
                                            modifier = Modifier.size(56.dp),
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
                                                modifier = Modifier.zIndex(1f).size(24.dp)
                                            )
                                        }
                                        Icon(
                                            Icons.Default.Call,
                                            contentDescription = null,
                                            tint = if (isGlass) Color(0xFF047857).copy(alpha = 0.75f) else ForestGreen.copy(alpha = 0.4f),
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }
                                }
                            } else {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(40.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Box(
                                            modifier = Modifier.size(56.dp),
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
                                                modifier = Modifier.zIndex(1f).size(24.dp)
                                            )
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            "Decline",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Box(
                                            modifier = Modifier.size(56.dp),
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
                                                modifier = Modifier.zIndex(1f).size(24.dp)
                                            )
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            "Answer",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = if (incomingCallMode == IncomingCallMode.Slider) {
                                    "Swipe left to decline, right to answer"
                                } else {
                                    "Tap to answer or decline"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                Spacer(Modifier.height(28.dp))

                Text(
                    text = "Choose Style",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)
                )

                Spacer(Modifier.height(8.dp))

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
                    subtitle = "Swipe pebbles upward to answer or decline with ringing pulse",
                    selected = incomingCallMode == IncomingCallMode.PebbleSwipe,
                    isGlass = isGlass,
                    testTag = "incoming_style_pebble_swipe",
                    onClick = { vm.setIncomingCallMode(context, IncomingCallMode.PebbleSwipe) }
                )

                Spacer(Modifier.height(16.dp))

                com.ipdial.ui.components.SupportKoriBanner(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp)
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
            .height(360.dp)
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
                .padding(top = 18.dp, end = 18.dp)
                .size(18.dp)
        )

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 46.dp, start = 18.dp, end = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .border(
                        width = 1.5.dp,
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
                    size = 72.dp,
                    backgroundColor = avatarBg,
                    contentColor = primaryColor,
                    modifier = Modifier.zIndex(1f)
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Simon",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = 20.sp
                ),
                color = primaryColor,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "SIM 1",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                color = secondaryColor,
                textAlign = TextAlign.Center
            )
        }

        // Flush bottom-left Hangup Pebble in preview
        val declineTint = if (isGlass) glassColoredButtonContentColor(EndRed) else Color.White
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .width(142.dp)
                .height(122.dp)
                .graphicsLayer {
                    if (swipeMode) translationY = with(density) { (previewBobDp * 0.7f).dp.toPx() }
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
                    .padding(end = 6.dp, top = if (swipeMode) 2.dp else 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (swipeMode) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowUp,
                        contentDescription = null,
                        tint = declineTint.copy(alpha = chevronAlpha),
                        modifier = Modifier
                            .size(16.dp)
                            .graphicsLayer { translationY = with(density) { chevronRiseDp.dp.toPx() } }
                    )
                }
                Icon(
                    imageVector = Icons.Default.CallEnd,
                    contentDescription = null,
                    tint = declineTint,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        // Enlarged Green Answer Pebble in preview
        val answerTint = if (isGlass) glassColoredButtonContentColor(ForestGreen) else Color.White
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 14.dp, bottom = 52.dp)
                .size(96.dp)
                .graphicsLayer {
                    if (swipeMode) translationY = with(density) { previewBobDp.dp.toPx() }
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
                    .padding(bottom = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (swipeMode) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowUp,
                        contentDescription = null,
                        tint = answerTint.copy(alpha = chevronAlpha),
                        modifier = Modifier
                            .size(16.dp)
                            .graphicsLayer { translationY = with(density) { chevronRiseDp.dp.toPx() } }
                    )
                }
                Icon(
                    imageVector = Icons.Default.Call,
                    contentDescription = null,
                    tint = answerTint,
                    modifier = Modifier.size(22.dp)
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
    val optionShape = RoundedCornerShape(14.dp)
    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 4.dp)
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
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = selected,
                onClick = null
            )
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
