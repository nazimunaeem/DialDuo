package com.ipdial.ui.screens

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
import androidx.compose.ui.platform.LocalContext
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
import com.ipdial.ui.screens.call.MinimalDeclineBlobShape
import com.ipdial.ui.screens.call.MinimalDeclineRed
import com.ipdial.ui.theme.EndRed
import com.ipdial.ui.theme.ForestGreen
import com.ipdial.ui.theme.GlassBlurredButtonBackdrop
import com.ipdial.ui.theme.GlassColoredButtonBackdrop
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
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

                // Preview card
                val previewShape = RoundedCornerShape(20.dp)
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                        .then(
                            if (isGlass && incomingCallMode != IncomingCallMode.MinimalWhite) {
                                Modifier.glass(previewShape)
                            } else Modifier
                        ),
                    shape = previewShape,
                    colors = CardDefaults.cardColors(
                        containerColor = when {
                            incomingCallMode == IncomingCallMode.MinimalWhite -> Color.White
                            isGlass -> Color.Transparent
                            else -> MaterialTheme.colorScheme.surface
                        }
                    ),
                    border = if (incomingCallMode == IncomingCallMode.MinimalWhite) {
                        CardDefaults.outlinedCardBorder().copy(
                            brush = SolidColor(Color(0xFFE6E8EC))
                        )
                    } else null
                ) {
                    if (incomingCallMode == IncomingCallMode.MinimalWhite) {
                        MinimalWhitePreviewCard()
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
                    title = "Minimal White",
                    subtitle = "Full white minimal screen with line details only",
                    selected = incomingCallMode == IncomingCallMode.MinimalWhite,
                    isGlass = isGlass,
                    testTag = "incoming_style_minimal_white",
                    onClick = { vm.setIncomingCallMode(context, IncomingCallMode.MinimalWhite) }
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
private fun MinimalWhitePreviewCard() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(360.dp)
            .background(Color.White)
            .padding(18.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Close,
            contentDescription = null,
            tint = Color(0xFF1F2229),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(18.dp)
        )

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .border(
                        width = 1.5.dp,
                        color = Color(0xFFD2D6DE),
                        shape = CircleShape
                    )
                    .clip(CircleShape),
                contentAlignment = Alignment.Center
            ) {
                ContactAvatar(
                    name = "Simon",
                    photoUri = null,
                    size = 72.dp,
                    backgroundColor = Color.White,
                    contentColor = Color(0xFF1F2229)
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Simon",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = 20.sp
                ),
                color = Color(0xFF1F2229),
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "SIM 1",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                color = Color(0xFF8A8F99),
                textAlign = TextAlign.Center
            )
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .size(108.dp)
                .clip(MinimalDeclineBlobShape)
                .background(MinimalDeclineRed),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.CallEnd,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier
                    .padding(start = 4.dp, top = 6.dp)
                    .size(24.dp)
            )
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 58.dp)
                .size(82.dp)
                .clip(MinimalAnswerPebbleShape)
                .background(MinimalAnswerGreen),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Call,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier
                    .padding(bottom = 3.dp)
                    .size(22.dp)
            )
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
