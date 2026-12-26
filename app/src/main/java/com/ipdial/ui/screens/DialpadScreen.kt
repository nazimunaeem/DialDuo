@file:Suppress("OPT_IN_USAGE", "EXPERIMENTAL_API_USAGE", "EXPERIMENTAL_IS_NOT_ENABLED")
package com.ipdial.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.ipdial.data.model.KeypadDesign
import com.ipdial.ui.SipViewModel
import com.ipdial.ui.screens.dialpad.DialpadKeypad
import com.ipdial.ui.screens.dialpad.SuggestedContactRow
import com.ipdial.ui.screens.dialpad.isOneHanded
import com.ipdial.ui.screens.dialpad.oneHandKeypadWidth
import com.ipdial.ui.screens.dialpad.queryDialpadSuggestions
import com.ipdial.ui.theme.ForestGreen
import com.ipdial.ui.theme.GlassBlurredButtonBackdrop
import com.ipdial.ui.theme.GlassColoredButtonBackdrop
import com.ipdial.ui.theme.GlassDropdownMenu
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
import com.ipdial.ui.theme.glassBottomPanel
import com.ipdial.ui.theme.glassColoredButtonContentColor
import kotlinx.coroutines.awaitCancellation
import kotlin.math.roundToInt

internal fun resolveDialpadSheetTransparency(customTransparency: Float?, isGlass: Boolean): Float =
    (customTransparency ?: if (isGlass) 0.62f else 0.0f).coerceIn(0f, 1f)

internal fun resolveDialpadSheetAlpha(customTransparency: Float?, isGlass: Boolean): Float =
    (1f - resolveDialpadSheetTransparency(customTransparency, isGlass)).coerceIn(0f, 1f)

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun DialpadScreen(
    vm: SipViewModel,
    onOpenDrawer: () -> Unit,
    onNavigateToAccounts: () -> Unit = {}
) {
    val dialTextFieldValue by vm.dialString.collectAsState()
    val dialString = dialTextFieldValue.text
    val lastDialedNumber by vm.lastDialedNumber.collectAsState()
    val dialpadSearchIndex by vm.dialpadSearchIndex.collectAsState()
    val mostCalled by vm.mostCalledContacts.collectAsState()
    val keypadDesign by vm.keypadDesign.collectAsState()
    val customSheetTransparency by vm.dialpadSheetTransparency.collectAsState()
    val dialpadVibrate by vm.dialpadVibrate.collectAsState()
    val dialpadBeep by vm.dialpadBeep.collectAsState()
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val haptic = LocalHapticFeedback.current
    val isWide = configuration.screenWidthDp > 600
    val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    var showMenu by remember { mutableStateOf(false) }
    var showSheetTransparencySlider by remember { mutableStateOf(false) }
    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current

    // DTMF feedback for key presses when "Dialpad beeps" is enabled.
    val toneGenerator = remember(dialpadBeep) {
        if (!dialpadBeep) null
        else runCatching {
            android.media.ToneGenerator(android.media.AudioManager.STREAM_DTMF, 80)
        }.getOrNull()
    }
    DisposableEffect(toneGenerator) {
        onDispose {
            runCatching { toneGenerator?.release() }
        }
    }
    val playTone: (Char) -> Unit = { char ->
        if (dialpadBeep && toneGenerator != null) {
            val tone = when (char) {
                '0' -> android.media.ToneGenerator.TONE_DTMF_0
                '1' -> android.media.ToneGenerator.TONE_DTMF_1
                '2' -> android.media.ToneGenerator.TONE_DTMF_2
                '3' -> android.media.ToneGenerator.TONE_DTMF_3
                '4' -> android.media.ToneGenerator.TONE_DTMF_4
                '5' -> android.media.ToneGenerator.TONE_DTMF_5
                '6' -> android.media.ToneGenerator.TONE_DTMF_6
                '7' -> android.media.ToneGenerator.TONE_DTMF_7
                '8' -> android.media.ToneGenerator.TONE_DTMF_8
                '9' -> android.media.ToneGenerator.TONE_DTMF_9
                '*' -> android.media.ToneGenerator.TONE_DTMF_S
                '#' -> android.media.ToneGenerator.TONE_DTMF_P
                else -> -1
            }
            if (tone != -1) {
                runCatching { toneGenerator.startTone(tone, 120) }
            }
        }
    }
    val onDigit: (Char) -> Unit = { char ->
        playTone(char)
        vm.dialPad(char)
    }

    val suggestedContacts = remember(dialString, dialpadSearchIndex) {
        queryDialpadSuggestions(dialpadSearchIndex, dialString)
    }

    val glassMode = LocalGlassMode.current
    val isGlass = glassMode != GlassMode.None
    val sheetTransparency = resolveDialpadSheetTransparency(customSheetTransparency, isGlass)
    val sheetAlpha = resolveDialpadSheetAlpha(customSheetTransparency, isGlass)

    // Landscape: two-pane — keypad on the left, suggestions on the right
    if (isLandscape) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .navigationBarsPadding()
        ) {
            // ── LEFT pane: dial display + keypad + call button ──
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                BoxWithConstraints(
                    Modifier
                        .widthIn(max = 430.dp)
                        .fillMaxWidth()
                        .fillMaxHeight()
                ) {
                    val fitW = minOf(430.dp, maxWidth)
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        // Dial display row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Box {
                                IconButton(onClick = { showMenu = true }) {
                                    Icon(
                                        imageVector = Icons.Default.MoreVert,
                                        contentDescription = "More",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                GlassDropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                                    if (clipboardManager.hasText()) {
                                        DropdownMenuItem(
                                            text = { Text("Paste") },
                                            onClick = {
                                                showMenu = false
                                                clipboardManager.getText()?.text?.let { text ->
                                                    text.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }.forEach { vm.dialPad(it) }
                                                }
                                            }
                                        )
                                    }
                                    if (dialString.isNotEmpty()) {
                                        DropdownMenuItem(
                                            text = { Text("Add to contact") },
                                            onClick = {
                                                showMenu = false
                                                try {
                                                    val intent = android.content.Intent(android.content.Intent.ACTION_INSERT).apply {
                                                        type = android.provider.ContactsContract.Contacts.CONTENT_TYPE
                                                        putExtra(android.provider.ContactsContract.Intents.Insert.PHONE, dialString)
                                                    }
                                                    context.startActivity(intent)
                                                } catch (_: Exception) {
                                                    android.widget.Toast.makeText(context, "Contacts app unavailable", android.widget.Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                            val isQuartz = glassMode == GlassMode.Quartz
                            val digitsColor = if (isGlass) {
                                if (isQuartz) Color(0xFF0F172A) else Color.White
                            } else {
                                MaterialTheme.colorScheme.onBackground
                            }
                            val digitsShadow = if (isGlass) {
                                Shadow(
                                    color = if (isQuartz) Color.White.copy(alpha = 0.85f) else Color.Black.copy(alpha = 0.85f),
                                    offset = Offset(0f, 1.5f),
                                    blurRadius = 6f
                                )
                            } else null
                            InterceptPlatformTextInput(interceptor = { _, _ -> awaitCancellation() }) {
                                BasicTextField(
                                    value = dialTextFieldValue,
                                    onValueChange = {
                                        vm.setDialString(it.copy(text = it.text.filter { c -> c.isDigit() || c == '+' || c == '*' || c == '#' }))
                                    },
                                    visualTransformation = PhoneNumberTransformation(),
                                    textStyle = MaterialTheme.typography.headlineMedium.copy(
                                        fontSize = 36.sp,
                                        fontWeight = if (isGlass) FontWeight.Medium else FontWeight.Normal,
                                        color = digitsColor,
                                        shadow = digitsShadow,
                                        textAlign = TextAlign.Center
                                    ),
                                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                                    maxLines = 1,
                                    singleLine = true,
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary)
                                )
                            }
                            AnimatedVisibility(visible = dialString.isNotEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .combinedClickable(
                                            onClick = { vm.backspace() },
                                            onLongClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                vm.clearDial()
                                            }
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Backspace,
                                        contentDescription = "Backspace",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (dialString.isEmpty()) Spacer(Modifier.size(48.dp))
                        }

                        Spacer(Modifier.height(8.dp))

                        // Keypad grid
                        val keys = listOf(
                            Triple("1", "⠀", null),
                            Triple("2", "ABC", null),
                            Triple("3", "DEF", null),
                            Triple("4", "GHI", null),
                            Triple("5", "JKL", null),
                            Triple("6", "MNO", null),
                            Triple("7", "PQRS", null),
                            Triple("8", "TUV", null),
                            Triple("9", "WXYZ", null),
                            Triple("*", "", null),
                            Triple("0", "+", null),
                            Triple("#", "", null),
                        )

                        val callAction = {
                            val lastNumber = lastDialedNumber
                            if (dialString.isEmpty() && !lastNumber.isNullOrEmpty()) {
                                vm.setDialString(androidx.compose.ui.text.input.TextFieldValue(lastNumber))
                            } else if (dialString.isNotEmpty()) {
                                vm.makeCall()
                            }
                        }

                        if (keypadDesign == KeypadDesign.Ring) {
                            DialpadKeypad(
                                keys = keys,
                                design = keypadDesign,
                                onKeyPress = onDigit,
                                onZeroLongPress = { onDigit('+') },
                                onCallClick = callAction,
                                fitWithinWidth = fitW,
                                vibrateOnPress = dialpadVibrate,
                            )
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                DialpadKeypad(
                                    keys = keys,
                                    design = keypadDesign,
                                    onKeyPress = onDigit,
                                    onZeroLongPress = { onDigit('+') },
                                    onCallClick = null,
                                    fitWithinWidth = fitW - 68.dp,
                                    vibrateOnPress = dialpadVibrate,
                                )
                                Spacer(Modifier.width(8.dp))
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.size(60.dp)
                                ) {
                                    if (isGlass) {
                                        GlassColoredButtonBackdrop(
                                            color = ForestGreen,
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
                                                        .background(ForestGreen)
                                                        .border(1.5.dp, Color(0xFFA7F3D0).copy(alpha = 0.52f), CircleShape)
                                                }
                                            )
                                            .clickableWithRipple(onClick = callAction)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Call,
                                            contentDescription = "Call",
                                            tint = glassColoredButtonContentColor(ForestGreen),
                                            modifier = Modifier.size(30.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            VerticalDivider(
                thickness = if (isGlass) 0.5.dp else 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isGlass) 0.35f else 0.5f)
            )

            // ── RIGHT pane: suggestions (Most Called / matches) + ad ──
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                        .clipToBounds()
                ) {
                    if (dialString.isEmpty() && mostCalled.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                        ) {
                            Text(
                                text = "Most Called",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp)
                            )
                            mostCalled.forEach { contact ->
                                key(contact.id) {
                                    SuggestedContactRow(contact) { num ->
                                        vm.prefillDialer(num)
                                        vm.makeCall()
                                    }
                                }
                            }
                        }
                    } else if (suggestedContacts.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                        ) {
                            suggestedContacts.forEach { contact ->
                                key(contact.id) {
                                    SuggestedContactRow(contact) { num ->
                                        vm.prefillDialer(num)
                                        vm.makeCall()
                                    }
                                }
                            }
                        }
                    } else if (dialString.isNotEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                "No matching contacts",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                    } else {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                "Frequently called contacts appear here",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                    }
                }
            }
        }
    } else {
        // Portrait: suggestions layer behind, dialpad overlaid from bottom
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .navigationBarsPadding()
        ) {
            // ── Suggestion layer: fills portrait canvas so contacts appear cleanly behind transparent sheet ──
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .align(Alignment.TopCenter)
                    .padding(top = 4.dp)
                    .clipToBounds()
            ) {
                if (dialString.isEmpty() && mostCalled.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = "Most Called",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp)
                        )
                        mostCalled.forEach { contact ->
                            key(contact.id) {
                                SuggestedContactRow(contact) { num ->
                                    vm.prefillDialer(num)
                                    vm.makeCall()
                                }
                            }
                        }
                        Spacer(Modifier.height(340.dp))
                    }
                } else if (suggestedContacts.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                    ) {
                        suggestedContacts.forEach { contact ->
                            key(contact.id) {
                                SuggestedContactRow(contact) { num ->
                                    vm.prefillDialer(num)
                                    vm.makeCall()
                                }
                            }
                        }
                        Spacer(Modifier.height(340.dp))
                    }
                } else if (dialString.isNotEmpty()) {
                    Box(modifier = Modifier.fillMaxWidth().padding(top = 64.dp), contentAlignment = Alignment.Center) {
                        Text(
                            "No matching contacts",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            }

            // ── Dialpad layer: anchored to bottom, overlays suggestions ──
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .then(
                        if (isGlass) {
                            Modifier.glassBottomPanel(panelAlpha = sheetAlpha)
                        } else {
                            Modifier.background(MaterialTheme.colorScheme.surface.copy(alpha = sheetAlpha))
                        }
                    )
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent(PointerEventPass.Main).changes.forEach { it.consume() }
                            }
                        }
                    },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (!isGlass && sheetAlpha > 0.02f) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = sheetAlpha)
                    )
                }
                AnimatedVisibility(visible = showSheetTransparencySlider) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (isGlass) 0.88f else 0.96f),
                        tonalElevation = 2.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Sheet transparency",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "${(sheetTransparency * 100).roundToInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                if (customSheetTransparency != null) {
                                    TextButton(
                                        onClick = { vm.setDialpadSheetTransparency(null) },
                                        modifier = Modifier.testTag("dialpad_sheet_slider_reset")
                                    ) {
                                        Text("Reset")
                                    }
                                }
                                IconButton(
                                    onClick = { showSheetTransparencySlider = false },
                                    modifier = Modifier.testTag("dialpad_sheet_slider_close")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Close transparency slider"
                                    )
                                }
                            }
                            Slider(
                                value = sheetTransparency,
                                onValueChange = { vm.previewDialpadSheetTransparency(it) },
                                onValueChangeFinished = { vm.setDialpadSheetTransparency(sheetTransparency) },
                                valueRange = 0f..1f,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(end = 8.dp)
                                    .testTag("dialpad_sheet_transparency_slider")
                            )
                        }
                    }
                }
                // Dial display row
                val displayRowStartPad = when (keypadDesign) {
                    KeypadDesign.OneHandLeft -> 12.dp
                    KeypadDesign.OneHandRight -> 56.dp
                    else -> 24.dp
                }
                val displayRowEndPad = when (keypadDesign) {
                    KeypadDesign.OneHandLeft -> 56.dp
                    KeypadDesign.OneHandRight -> 12.dp
                    else -> 24.dp
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = displayRowStartPad, end = displayRowEndPad),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val isQuartz = glassMode == GlassMode.Quartz
                    val showIconBackdrop = isGlass && sheetTransparency > 0.2f
                    val displayRowIconTint = if (isGlass) {
                        if (isQuartz) Color(0xFF0F172A) else Color.White
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Box {
                        if (showIconBackdrop) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .align(Alignment.Center)
                                    .clip(CircleShape)
                                    .background(
                                        if (isQuartz) Color.White.copy(alpha = 0.56f)
                                        else Color(0xFF0B1220).copy(alpha = 0.60f)
                                    )
                            )
                            GlassBlurredButtonBackdrop(
                                shape = CircleShape,
                                alpha = 0.80f,
                                fillBlurRadius = 8.dp,
                                edgeBlurRadius = 10.dp,
                                rimBlurRadius = 2.5.dp,
                                modifier = Modifier.size(40.dp).align(Alignment.Center)
                            )
                        }
                        IconButton(
                            onClick = { showMenu = true },
                            modifier = Modifier.testTag("dialpad_more_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "More",
                                tint = displayRowIconTint
                            )
                        }
                        GlassDropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(if (showSheetTransparencySlider) "Hide sheet slider" else "Sheet transparency") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Opacity,
                                        contentDescription = null
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    showSheetTransparencySlider = !showSheetTransparencySlider
                                },
                                modifier = Modifier.testTag("dialpad_menu_sheet_transparency")
                            )
                            if (clipboardManager.hasText()) {
                                DropdownMenuItem(
                                    text = { Text("Paste") },
                                    onClick = {
                                        showMenu = false
                                        clipboardManager.getText()?.text?.let { text ->
                                            text.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }.forEach { vm.dialPad(it) }
                                        }
                                    }
                                )
                            }
                            if (dialString.isNotEmpty()) {
                                DropdownMenuItem(
                                    text = { Text("Add to contact") },
                                    onClick = {
                                        showMenu = false
                                        try {
                                            val intent = android.content.Intent(android.content.Intent.ACTION_INSERT).apply {
                                                type = android.provider.ContactsContract.Contacts.CONTENT_TYPE
                                                putExtra(android.provider.ContactsContract.Intents.Insert.PHONE, dialString)
                                            }
                                            context.startActivity(intent)
                                        } catch (_: Exception) {
                                            android.widget.Toast.makeText(context, "Contacts app unavailable", android.widget.Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                )
                            }
                        }
                    }
                    val showDigitsPill = dialString.isNotEmpty() && (isGlass || sheetTransparency > 0.1f)
                    val digitsColor = if (isGlass) {
                        if (isQuartz) Color(0xFF0F172A) else Color.White
                    } else {
                        MaterialTheme.colorScheme.onBackground
                    }
                    val digitsShadow = if (isGlass) {
                        Shadow(
                            color = if (isQuartz) Color.White.copy(alpha = 0.85f) else Color.Black.copy(alpha = 0.85f),
                            offset = Offset(0f, 1.5f),
                            blurRadius = 6f
                        )
                    } else null
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (showDigitsPill) {
                            if (isGlass) {
                                Box(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .clip(RoundedCornerShape(24.dp))
                                        .background(
                                            if (isQuartz) Color.White.copy(alpha = 0.72f)
                                            else Color(0xFF0B1220).copy(alpha = 0.72f)
                                        )
                                )
                                GlassBlurredButtonBackdrop(
                                    shape = RoundedCornerShape(24.dp),
                                    alpha = 0.86f,
                                    fillBlurRadius = 10.dp,
                                    edgeBlurRadius = 12.dp,
                                    rimBlurRadius = 3.dp,
                                    modifier = Modifier.matchParentSize()
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .clip(RoundedCornerShape(24.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f))
                                )
                            }
                        }
                        InterceptPlatformTextInput(interceptor = { _, _ -> awaitCancellation() }) {
                            BasicTextField(
                                value = dialTextFieldValue,
                                onValueChange = {
                                    vm.setDialString(it.copy(text = it.text.filter { c -> c.isDigit() || c == '+' || c == '*' || c == '#' }))
                                },
                                visualTransformation = PhoneNumberTransformation(),
                                textStyle = MaterialTheme.typography.headlineMedium.copy(
                                    fontSize = if (isWide) 36.sp else 28.sp,
                                    fontWeight = if (isGlass) FontWeight.Medium else FontWeight.Normal,
                                    color = digitsColor,
                                    shadow = digitsShadow,
                                    textAlign = TextAlign.Center
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = if (showDigitsPill) 12.dp else 0.dp, vertical = 4.dp)
                                    .horizontalScroll(rememberScrollState()),
                                maxLines = 1,
                                singleLine = true,
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary)
                            )
                        }
                    }
                    AnimatedVisibility(visible = dialString.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .combinedClickable(
                                    onClick = { vm.backspace() },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        vm.clearDial()
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (showIconBackdrop) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isQuartz) Color.White.copy(alpha = 0.56f)
                                            else Color(0xFF0B1220).copy(alpha = 0.60f)
                                        )
                                )
                                GlassBlurredButtonBackdrop(
                                    shape = CircleShape,
                                    alpha = 0.80f,
                                    fillBlurRadius = 8.dp,
                                    edgeBlurRadius = 10.dp,
                                    rimBlurRadius = 2.5.dp,
                                    modifier = Modifier.size(40.dp)
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Backspace,
                                contentDescription = "Backspace",
                                tint = displayRowIconTint
                            )
                        }
                    }
                    if (dialString.isEmpty()) Spacer(Modifier.size(48.dp))
                }

                Spacer(Modifier.height(8.dp))

                // Keypad grid
                val keys = listOf(
                    Triple("1", "⠀", null),
                    Triple("2", "ABC", null),
                    Triple("3", "DEF", null),
                    Triple("4", "GHI", null),
                    Triple("5", "JKL", null),
                    Triple("6", "MNO", null),
                    Triple("7", "PQRS", null),
                    Triple("8", "TUV", null),
                    Triple("9", "WXYZ", null),
                    Triple("*", "", null),
                    Triple("0", "+", null),
                    Triple("#", "", null),
                )

                val callAction = {
                    val lastNumber = lastDialedNumber
                    if (dialString.isEmpty() && !lastNumber.isNullOrEmpty()) {
                        vm.setDialString(androidx.compose.ui.text.input.TextFieldValue(lastNumber))
                    } else if (dialString.isNotEmpty()) {
                        vm.makeCall()
                    }
                }

                DialpadKeypad(
                    keys = keys,
                    design = keypadDesign,
                    onKeyPress = onDigit,
                    onZeroLongPress = { onDigit('+') },
                    onCallClick = if (keypadDesign == KeypadDesign.Ring) callAction else null,
                    vibrateOnPress = dialpadVibrate,
                    transparentGridContainer = true
                )

                if (keypadDesign != KeypadDesign.Ring) {
                    Spacer(Modifier.height(13.dp))

                    if (keypadDesign.isOneHanded()) {
                        val isLeft = keypadDesign == KeypadDesign.OneHandLeft
                        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                            val blockWidth = oneHandKeypadWidth(maxWidth, isWide = isWide)
                            Box(
                                modifier = Modifier
                                    .align(if (isLeft) Alignment.CenterStart else Alignment.CenterEnd)
                                    .padding(
                                        start = if (isLeft) 14.dp else 0.dp,
                                        end = if (!isLeft) 14.dp else 0.dp
                                    )
                                    .width(blockWidth),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .width(if (isWide) 180.dp else 136.dp)
                                        .height(if (isWide) 64.dp else 56.dp)
                                ) {
                                    if (isGlass) {
                                        GlassColoredButtonBackdrop(
                                            color = ForestGreen,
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
                                                        .background(ForestGreen)
                                                        .border(1.5.dp, Color(0xFFA7F3D0).copy(alpha = 0.52f), CircleShape)
                                                }
                                            )
                                            .clickableWithRipple(onClick = callAction)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Call,
                                            contentDescription = "Call",
                                            tint = glassColoredButtonContentColor(ForestGreen),
                                            modifier = Modifier.size(if (isWide) 32.dp else 26.dp)
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .width(if (isWide) 220.dp else 150.dp)
                                .height(if (isWide) 72.dp else 62.dp)
                        ) {
                            if (isGlass) {
                                GlassColoredButtonBackdrop(
                                    color = ForestGreen,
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
                                                .background(ForestGreen)
                                                .border(1.5.dp, Color(0xFFA7F3D0).copy(alpha = 0.52f), CircleShape)
                                        }
                                    )
                                    .clickableWithRipple(onClick = callAction)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Call,
                                    contentDescription = "Call",
                                    tint = glassColoredButtonContentColor(ForestGreen),
                                    modifier = Modifier.size(if (isWide) 34.dp else 28.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(66.dp))
            } // end portrait dialpad Column
        } // end portrait Box
    } // end if/else landscape/portrait
}
