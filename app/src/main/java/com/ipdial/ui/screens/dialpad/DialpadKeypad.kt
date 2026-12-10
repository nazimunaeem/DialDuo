package com.ipdial.ui.screens.dialpad

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.ipdial.data.model.KeypadDesign
import com.ipdial.ui.theme.ForestGreen
import com.ipdial.ui.theme.GlassBlurredButtonBackdrop
import com.ipdial.ui.theme.GlassColoredButtonBackdrop
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
import com.ipdial.ui.theme.glassColoredButtonContentColor

fun KeypadDesign.isOneHanded(): Boolean =
    this == KeypadDesign.OneHandLeft || this == KeypadDesign.OneHandRight

fun oneHandKeypadWidth(availableWidth: Dp, isWide: Boolean, inSidePane: Boolean = false): Dp {
    if (inSidePane) {
        return minOf(availableWidth * 0.88f, 260.dp).coerceAtLeast(minOf(availableWidth, 180.dp))
    }
    val cap = if (isWide) 320.dp else 284.dp
    return minOf(availableWidth * 0.78f, cap)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DialpadKeypad(
    keys: List<Triple<String, String, Nothing?>>,
    design: KeypadDesign,
    onKeyPress: (Char) -> Unit,
    onZeroLongPress: () -> Unit,
    onCallClick: (() -> Unit)? = null,
    fitWithinWidth: Dp? = null,
    vibrateOnPress: Boolean = true,
    showDigits: Boolean = true,
    transparentGridContainer: Boolean = false
) {
    val haptic = LocalHapticFeedback.current
    val glassMode = LocalGlassMode.current
    val isGlass = glassMode != GlassMode.None
    val configuration = LocalConfiguration.current
    val isWide = configuration.screenWidthDp > 600
    val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val horizontalPadding = if (isWide && !isLandscape) (configuration.screenWidthDp * 0.2f).dp else 64.dp
    val baseKeySize = if (isWide) 80.dp else if (isLandscape) 52.dp else 68.dp
    val baseGridHeight = if (isWide) 64.dp else if (isLandscape) 40.dp else 52.dp
    val baseRowSpacing = if (isWide) 16.dp else if (isLandscape) 6.dp else 10.dp

    // When placed in a side pane (landscape two-pane), scale sizing down so the
    // keypad always fits the available width and height on any device.
    val paneWidth = fitWithinWidth
    val rowSpacing = if (paneWidth != null) 10.dp else baseRowSpacing
    val keySize = if (paneWidth != null) {
        maxOf(44.dp, minOf(52.dp, (paneWidth - 48.dp - rowSpacing * 2) / 3f))
    } else baseKeySize
    val gridHeight = if (paneWidth != null) 52.dp else baseGridHeight

    if (design == KeypadDesign.Rounded) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (paneWidth != null) 24.dp else if (isLandscape) 24.dp else horizontalPadding),
            verticalArrangement = Arrangement.spacedBy(rowSpacing)
        ) {
            keys.chunked(3).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(rowSpacing)
                ) {
                    row.forEach { (digit, sub, _) ->
                        DialKeyRounded(
                            digit = digit,
                            subLabel = sub,
                            keySize = keySize,
                            showDigit = showDigits,
                            onClick = {
                                if (vibrateOnPress) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onKeyPress(digit[0])
                            },
                            onLongClick = if (digit == "0") {
                                {
                                    if (vibrateOnPress) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onZeroLongPress()
                                }
                            } else null,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    } else if (design == KeypadDesign.Ring) {
        // Rotary dial: 0 at bottom, with * and # flanking it.
        val angularPos = mapOf(
            "1" to 150f, "2" to 180f, "3" to 210f, "4" to 240f,
            "5" to 270f, "6" to 300f, "7" to 330f, "8" to 0f, "9" to 30f,
            "#" to 60f, "0" to 90f, "*" to 120f
        )
        val rotarySizePx = if (paneWidth != null) {
            maxOf(210f, minOf(270f, paneWidth.value - 8f))
        } else if (isWide) 360f else if (isLandscape) 270f else 310f
        val rotarySize = rotarySizePx.dp
        val keyRadius = if (paneWidth != null) rotarySize * 0.18f else if (isWide) 58.dp else if (isLandscape) 46.dp else 56.dp
        val centerSize = if (paneWidth != null) rotarySize * 0.32f else if (isWide) 100.dp else 92.dp
        val ringPadding = (if (isLandscape) 14f else 16f).dp
        val orbitRadius = (rotarySizePx / 2f - keyRadius.value / 2f - ringPadding.value).dp

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(rotarySize),
            contentAlignment = Alignment.Center
        ) {
            keys.forEachIndexed { index, (digit, sub, _) ->
                val angleDeg = angularPos[digit] ?: (index * (360f / keys.size))
                val radians = Math.toRadians(angleDeg.toDouble())
                val dx = (kotlin.math.cos(radians) * orbitRadius.value).toFloat().dp
                val dy = (kotlin.math.sin(radians) * orbitRadius.value).toFloat().dp

                RotaryKey(
                    digit = digit,
                    subLabel = sub,
                    keySize = keyRadius,
                    showDigit = showDigits,
                    onClick = {
                        if (vibrateOnPress) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onKeyPress(digit[0])
                    },
                    onLongClick = if (digit == "0") {
                        {
                            if (vibrateOnPress) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onZeroLongPress()
                        }
                    } else null,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .offset(x = dx, y = dy)
                )
            }

            // Central green call button
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(centerSize)
            ) {
                if (isGlass) {
                    GlassColoredButtonBackdrop(
                        color = ForestGreen,
                        shape = CircleShape,
                        edgeBlurRadius = 10.dp,
                        modifier = Modifier.matchParentSize().zIndex(0f)
                    )
                }
                Surface(
                    onClick = { onCallClick?.invoke() },
                    shape = CircleShape,
                    color = if (isGlass) Color.Transparent else ForestGreen,
                    border = if (isGlass) null else androidx.compose.foundation.BorderStroke(
                        1.5.dp,
                        Color(0xFFA7F3D0).copy(alpha = 0.55f)
                    ),
                    modifier = Modifier
                        .matchParentSize()
                        .zIndex(1f)
                        .then(if (isGlass) Modifier else Modifier.shadow(elevation = 10.dp, shape = CircleShape))
                ) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Call,
                            contentDescription = "Call",
                            tint = glassColoredButtonContentColor(ForestGreen),
                            modifier = Modifier.size(centerSize * 0.42f)
                        )
                    }
                }
            }
        }
    } else if (design.isOneHanded()) {
        val isLeft = design == KeypadDesign.OneHandLeft
        val outerMargin = if (paneWidth != null) 4.dp else 14.dp
        val keyGap = if (paneWidth != null) 6.dp else 8.dp
        val oneHandHeight = if (paneWidth != null) 48.dp else if (isLandscape) 48.dp else 56.dp

        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth()
        ) {
            val availWidth = paneWidth ?: maxWidth
            val blockWidth = oneHandKeypadWidth(
                availableWidth = availWidth,
                isWide = isWide,
                inSidePane = paneWidth != null
            )
            val blockAlignment = if (isLeft) Alignment.CenterStart else Alignment.CenterEnd

            Column(
                modifier = Modifier
                    .align(blockAlignment)
                    .padding(
                        start = if (isLeft) outerMargin else 0.dp,
                        end = if (!isLeft) outerMargin else 0.dp
                    )
                    .width(blockWidth),
                verticalArrangement = Arrangement.spacedBy(keyGap)
            ) {
                keys.chunked(3).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(keyGap)
                    ) {
                        row.forEach { (digit, sub, _) ->
                            DialKeyOneHand(
                                digit = digit,
                                subLabel = sub,
                                height = oneHandHeight,
                                showDigit = showDigits,
                                onClick = {
                                    if (vibrateOnPress) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onKeyPress(digit[0])
                                },
                                onLongClick = if (digit == "0") {
                                    {
                                        if (vibrateOnPress) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onZeroLongPress()
                                    }
                                } else null,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    } else {
        val gridShape = RoundedCornerShape(16.dp)
        val gridBorderThickness = if (isGlass) 0.85.dp else 0.9.dp
        val gridBorderColor = when (glassMode) {
            GlassMode.Quartz -> Color(0xFF0F172A).copy(alpha = 0.18f)
            GlassMode.Obsidian -> Color.White.copy(alpha = 0.22f)
            GlassMode.None -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)
        }
        val rows = keys.chunked(3)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (paneWidth != null) 0.dp else 12.dp)
                .clip(gridShape)
                .background(if (isGlass || transparentGridContainer) Color.Transparent else MaterialTheme.colorScheme.surface)
                .border(gridBorderThickness, gridBorderColor, gridShape)
        ) {
            rows.forEachIndexed { rowIndex, row ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(gridHeight)
                ) {
                    row.forEachIndexed { colIndex, (digit, sub, _) ->
                        DialKey(
                            digit = digit,
                            subLabel = sub,
                            height = gridHeight,
                            showDigit = showDigits,
                            onClick = {
                                if (vibrateOnPress) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onKeyPress(digit[0])
                            },
                            onLongClick = if (digit == "0") {
                                {
                                    if (vibrateOnPress) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onZeroLongPress()
                                }
                            } else null,
                            modifier = Modifier.weight(1f)
                        )
                        if (colIndex < 2) {
                            VerticalDivider(
                                thickness = gridBorderThickness,
                                color = gridBorderColor,
                                modifier = Modifier.fillMaxHeight()
                            )
                        }
                    }
                }
                if (rowIndex < rows.lastIndex) {
                    HorizontalDivider(thickness = gridBorderThickness, color = gridBorderColor)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DialKeyRounded(
    digit: String,
    subLabel: String,
    keySize: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    showDigit: Boolean = true,
    modifier: Modifier = Modifier
) {
    val glassMode = LocalGlassMode.current
    val isGlass = glassMode != GlassMode.None
    val isQuartz = glassMode == GlassMode.Quartz
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed && isGlass) 0.94f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "dial_rounded_scale"
    )
    Box(
        modifier = modifier.height(keySize),
        contentAlignment = Alignment.Center
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(keySize)
                .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
        ) {
            if (isGlass) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .zIndex(0f)
                        .clip(CircleShape)
                        .background(
                            if (isQuartz) Color.White.copy(alpha = 0.56f)
                            else Color(0xFF0B1220).copy(alpha = 0.68f)
                        )
                )
                GlassBlurredButtonBackdrop(
                    shape = CircleShape,
                    modifier = Modifier.matchParentSize().zIndex(0.5f),
                    alpha = 0.85f,
                    fillBlurRadius = 10.dp,
                    edgeBlurRadius = 14.dp,
                    rimBlurRadius = 3.dp
                )
            }
            Surface(
                shape = CircleShape,
                color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier
                    .matchParentSize()
                    .zIndex(1f)
                    .clip(CircleShape)
                    .combinedClickable(
                        interactionSource = interactionSource,
                        indication = androidx.compose.material3.ripple(bounded = true),
                        onClick = onClick,
                        onLongClick = onLongClick
                    )
            ) {
            Box(contentAlignment = Alignment.Center) {
                val textShadow = if (isGlass) {
                    Shadow(
                        color = if (isQuartz) Color.White.copy(alpha = 0.75f) else Color.Black.copy(alpha = 0.85f),
                        offset = Offset(0f, 1f),
                        blurRadius = 5f
                    )
                } else null
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    if (showDigit) {
                        Text(
                            text = digit,
                            style = MaterialTheme.typography.displaySmall.copy(
                                fontWeight = if (isGlass) FontWeight.SemiBold else FontWeight.Normal,
                                fontSize = if (keySize > 70.dp) 38.sp else 32.sp,
                                shadow = textShadow
                            ),
                            color = if (isGlass) {
                                if (isQuartz) Color(0xFF0F172A) else Color.White
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            lineHeight = if (keySize > 70.dp) 38.sp else 32.sp
                        )
                    }
                    if (subLabel.isNotBlank() && digit.any { it.isDigit() }) {
                        Text(
                            text = subLabel,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Medium,
                                letterSpacing = 0.6.sp,
                                shadow = textShadow
                            ),
                            color = if (isGlass) {
                                if (isQuartz) Color(0xFF334155).copy(alpha = 0.92f) else Color.White.copy(alpha = 0.88f)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.9f)
                            },
                            fontSize = if (keySize > 70.dp) 13.sp else 11.sp,
                            lineHeight = if (keySize > 70.dp) 13.sp else 11.sp
                        )
                    }
                }
            }
        }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RotaryKey(
    digit: String,
    subLabel: String,
    keySize: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    showDigit: Boolean = true,
    modifier: Modifier = Modifier
) {
    val glassMode = LocalGlassMode.current
    val isGlass = glassMode != GlassMode.None
    val isQuartz = glassMode == GlassMode.Quartz
    val ringColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed && isGlass) 0.94f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "rotary_scale"
    )
    Box(
        modifier = modifier
            .size(keySize)
            .graphicsLayer { scaleX = pressScale; scaleY = pressScale },
        contentAlignment = Alignment.Center
    ) {
        if (isGlass) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .zIndex(0f)
                    .clip(CircleShape)
                    .background(
                        if (isQuartz) Color.White.copy(alpha = 0.56f)
                        else Color(0xFF0B1220).copy(alpha = 0.68f)
                    )
            )
            GlassBlurredButtonBackdrop(
                shape = CircleShape,
                modifier = Modifier.matchParentSize().zIndex(0.5f),
                alpha = 0.85f,
                fillBlurRadius = 9.dp,
                edgeBlurRadius = 13.dp,
                rimBlurRadius = 3.dp
            )
        }
        Surface(
            shape = CircleShape,
            color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier
                .fillMaxSize()
                .zIndex(1f)
                .clip(CircleShape)
                .then(if (isGlass) Modifier else Modifier.border(2.dp, ringColor, CircleShape))
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = androidx.compose.material3.ripple(bounded = true),
                    onClick = onClick,
                    onLongClick = onLongClick
                )
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                val textShadow = if (isGlass) {
                    Shadow(
                        color = if (isQuartz) Color.White.copy(alpha = 0.75f) else Color.Black.copy(alpha = 0.85f),
                        offset = Offset(0f, 1f),
                        blurRadius = 5f
                    )
                } else null
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    if (showDigit) {
                        Text(
                            text = digit,
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = if (keySize > 45.dp) 24.sp else 20.sp,
                                shadow = textShadow
                            ),
                            color = if (isGlass) {
                                if (isQuartz) Color(0xFF0F172A) else Color.White
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            lineHeight = if (keySize > 45.dp) 24.sp else 20.sp
                        )
                    }
                    if (subLabel.isNotBlank() && digit.any { it.isDigit() }) {
                        Text(
                            text = subLabel,
                            style = MaterialTheme.typography.labelSmall.copy(
                                letterSpacing = 0.4.sp,
                                shadow = textShadow
                            ),
                            color = if (isGlass) {
                                if (isQuartz) Color(0xFF334155).copy(alpha = 0.92f) else Color.White.copy(alpha = 0.88f)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                            },
                            fontSize = if (keySize > 45.dp) 10.sp else 9.sp,
                            lineHeight = if (keySize > 45.dp) 10.sp else 9.sp
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DialKey(
    digit: String,
    subLabel: String,
    height: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    showDigit: Boolean = true,
    modifier: Modifier = Modifier
) {
    val glassMode = LocalGlassMode.current
    val isGlass = glassMode != GlassMode.None
    val isQuartz = glassMode == GlassMode.Quartz
    val glassCellFill = when (glassMode) {
        GlassMode.Quartz -> Color.White.copy(alpha = 0.44f)
        GlassMode.Obsidian -> Color(0xFF0B1220).copy(alpha = 0.48f)
        GlassMode.None -> Color.Transparent
    }
    val textShadow = if (isGlass) {
        Shadow(
            color = if (isQuartz) Color.White.copy(alpha = 0.75f) else Color.Black.copy(alpha = 0.85f),
            offset = Offset(0f, 1f),
            blurRadius = 5f
        )
    } else null
    Box(
        modifier = modifier
            .height(height)
            .background(glassCellFill)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (showDigit) {
                Text(
                    text = digit,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = if (isGlass) FontWeight.SemiBold else FontWeight.Normal,
                        fontSize = if (height > 60.dp) 28.sp else 24.sp,
                        shadow = textShadow
                    ),
                    color = if (isGlass) {
                        if (isQuartz) Color(0xFF0F172A) else Color.White
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
            }
            if (subLabel.isNotBlank()) {
                Text(
                    text = subLabel,
                    style = MaterialTheme.typography.labelSmall.copy(shadow = textShadow),
                    color = if (isGlass) {
                        if (isQuartz) Color(0xFF334155).copy(alpha = 0.92f) else Color.White.copy(alpha = 0.88f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    },
                    fontSize = if (height > 60.dp) 12.sp else 10.sp
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DialKeyOneHand(
    digit: String,
    subLabel: String,
    height: Dp,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    showDigit: Boolean = true,
    modifier: Modifier = Modifier
) {
    val glassMode = LocalGlassMode.current
    val isGlass = glassMode != GlassMode.None
    val isQuartz = glassMode == GlassMode.Quartz
    val shape = if (isGlass) RoundedCornerShape(50) else RoundedCornerShape(18.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed && isGlass) 0.94f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "onehand_scale"
    )
    Box(
        modifier = modifier
            .height(height)
            .graphicsLayer { scaleX = pressScale; scaleY = pressScale },
        contentAlignment = Alignment.Center
    ) {
        if (isGlass) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .zIndex(0f)
                    .clip(shape)
                    .background(
                        if (isQuartz) Color.White.copy(alpha = 0.56f)
                        else Color(0xFF0B1220).copy(alpha = 0.68f)
                    )
            )
            GlassBlurredButtonBackdrop(
                shape = shape,
                modifier = Modifier.matchParentSize().zIndex(0.5f),
                alpha = 0.85f,
                fillBlurRadius = 10.dp,
                edgeBlurRadius = 14.dp,
                rimBlurRadius = 3.dp
            )
        }
        Surface(
            shape = shape,
            color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
            modifier = Modifier
                .fillMaxSize()
                .zIndex(1f)
                .clip(shape)
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = androidx.compose.material3.ripple(bounded = true),
                    onClick = onClick,
                    onLongClick = onLongClick
                )
        ) {
        Box(contentAlignment = Alignment.Center) {
            val textShadow = if (isGlass) {
                Shadow(
                    color = if (isQuartz) Color.White.copy(alpha = 0.75f) else Color.Black.copy(alpha = 0.85f),
                    offset = Offset(0f, 1f),
                    blurRadius = 5f
                )
            } else null
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                if (showDigit) {
                    Text(
                        text = digit,
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = if (isGlass) FontWeight.SemiBold else FontWeight.Normal,
                            fontSize = if (height >= 54.dp) 26.sp else 22.sp,
                            shadow = textShadow
                        ),
                        color = if (isGlass) {
                            if (isQuartz) Color(0xFF0F172A) else Color.White
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        lineHeight = if (height >= 54.dp) 26.sp else 22.sp
                    )
                }
                if (subLabel.isNotBlank() && digit.any { it.isDigit() }) {
                    Text(
                        text = subLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 0.5.sp,
                            shadow = textShadow
                        ),
                        color = if (isGlass) {
                            if (isQuartz) Color(0xFF334155).copy(alpha = 0.92f) else Color.White.copy(alpha = 0.88f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                        },
                        fontSize = if (height >= 54.dp) 11.sp else 10.sp,
                        lineHeight = if (height >= 54.dp) 11.sp else 10.sp
                    )
                }
            }
        }
        }
    }
}
