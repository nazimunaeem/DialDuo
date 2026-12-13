package com.ipdial.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ipdial.ui.screens.home.historyDividerColor
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
import com.ipdial.ui.theme.glass
import com.ipdial.util.InAppLookupResult
import kotlin.math.roundToInt

private val TrueFlagBlue = Color(0xFF0087FF)
private val TrueFlagEmerald = Color(0xFF00C853)
private val TrueFlagGold = Color(0xFFFFB300)
private val TrueFlagCoral = Color(0xFFFF3D57)
private val TrueFlagShadow = Color(0x990A1220)

/**
 * Crisp, pixel-snapped, multi-color pennant/banner flag featuring a high-contrast geometric "T"
 * for in-app True Lookup actions. Uses drawWithCache to avoid per-frame allocations during
 * fast call-history scrolling.
 */
@Composable
fun ColorfulTrueFlagIcon(
    modifier: Modifier = Modifier,
    contentDescription: String? = null
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val borderColor = if (isDark) {
        Color.White.copy(alpha = 0.88f)
    } else {
        Color(0xFF0F172A).copy(alpha = 0.30f)
    }

    val baseModifier = if (contentDescription != null) {
        modifier.semantics { this.contentDescription = contentDescription }
    } else {
        modifier
    }

    Spacer(
        modifier = baseModifier.drawWithCache {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) {
                return@drawWithCache onDrawBehind {}
            }
            val insetX = (w * 0.07f).roundToInt().toFloat()
            val insetTop = (h * 0.05f).roundToInt().toFloat()
            val insetBottom = (h * 0.05f).roundToInt().toFloat()
            val rightX = w - insetX
            val shoulderY = (h * 0.72f).roundToInt().toFloat()
            val tipX = (w * 0.5f).roundToInt().toFloat()
            val tipY = h - insetBottom

            val flagPath = Path().apply {
                moveTo(insetX, insetTop)
                lineTo(rightX, insetTop)
                lineTo(rightX, shoulderY)
                lineTo(tipX, tipY)
                lineTo(insetX, shoulderY)
                close()
            }

            val cx = tipX
            val cy = (h * 0.43f).roundToInt().toFloat()

            val topQuad = Path().apply {
                moveTo(-2f, -2f)
                lineTo(w + 2f, -2f)
                lineTo(cx, cy)
                close()
            }
            val rightQuad = Path().apply {
                moveTo(w + 2f, -2f)
                lineTo(w + 2f, h + 2f)
                lineTo(cx, cy)
                close()
            }
            val bottomQuad = Path().apply {
                moveTo(w + 2f, h + 2f)
                lineTo(-2f, h + 2f)
                lineTo(cx, cy)
                close()
            }
            val leftQuad = Path().apply {
                moveTo(-2f, h + 2f)
                lineTo(-2f, -2f)
                lineTo(cx, cy)
                close()
            }

            val barW = (w * 0.54f).roundToInt().toFloat()
            val barH = (h * 0.145f).coerceAtLeast(2.2f).roundToInt().toFloat()
            val barLeft = ((w - barW) * 0.5f).roundToInt().toFloat()
            val barTop = (h * 0.21f).roundToInt().toFloat()

            val stemW = (w * 0.17f).coerceAtLeast(2.5f).roundToInt().toFloat()
            val stemH = (h * 0.37f).roundToInt().toFloat()
            val stemLeft = ((w - stemW) * 0.5f).roundToInt().toFloat()
            val stemTop = barTop + barH - 0.5f

            val strokePx = 1.15.dp.toPx().coerceAtLeast(1.25f)
            val outlineStroke = Stroke(width = strokePx, join = StrokeJoin.Miter)
            val shadowPad = (w * 0.045f).coerceAtLeast(1f)
            val sheenHeight = 1.25.dp.toPx()

            onDrawBehind {
                clipPath(flagPath) {
                    drawPath(topQuad, color = TrueFlagBlue)
                    drawPath(rightQuad, color = TrueFlagEmerald)
                    drawPath(bottomQuad, color = TrueFlagGold)
                    drawPath(leftQuad, color = TrueFlagCoral)

                    // Crisp top highlight edge
                    drawRect(
                        color = Color.White.copy(alpha = 0.32f),
                        topLeft = Offset(insetX, insetTop),
                        size = Size(rightX - insetX, sheenHeight)
                    )
                }

                drawPath(
                    path = flagPath,
                    color = borderColor,
                    style = outlineStroke
                )

                // Crisp shadow halo behind geometric "T" for maximum sharpness across all 4 colors
                drawRect(
                    color = TrueFlagShadow,
                    topLeft = Offset(barLeft - shadowPad * 0.5f, barTop + shadowPad * 0.7f),
                    size = Size(barW + shadowPad, barH + shadowPad * 0.8f)
                )
                drawRect(
                    color = TrueFlagShadow,
                    topLeft = Offset(stemLeft - shadowPad * 0.5f, stemTop),
                    size = Size(stemW + shadowPad, stemH + shadowPad * 0.8f)
                )

                // Razor-sharp pure white geometric "T"
                drawRect(
                    color = Color.White,
                    topLeft = Offset(barLeft, barTop),
                    size = Size(barW, barH)
                )
                drawRect(
                    color = Color.White,
                    topLeft = Offset(stemLeft, stemTop),
                    size = Size(stemW, stemH)
                )
            }
        }
    )
}

/**
 * In-app True Lookup dialog that keeps the user inside DialDuo while inspecting
 * contacts, call-history caller names, region/carrier info, and call statistics.
 */
@Composable
fun TrueLookupDialog(
    targetNumber: String,
    performLookup: suspend (String) -> InAppLookupResult?,
    onCall: (String) -> Unit,
    onOpenInDialpad: ((String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current
    val isGlass = LocalGlassMode.current != GlassMode.None

    val lookupState by produceState<InAppLookupResult?>(initialValue = null, key1 = targetNumber) {
        value = performLookup(targetNumber)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            tonalElevation = if (isGlass) 0.dp else 6.dp,
            color = if (isGlass) {
                MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
            } else {
                MaterialTheme.colorScheme.surface
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .widthIn(max = 420.dp)
                .then(if (isGlass) Modifier.glass(RoundedCornerShape(26.dp)) else Modifier)
                .testTag("true_lookup_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp, start = 18.dp, end = 14.dp, bottom = 10.dp)
            ) {
                // Header with sharpened colorful T flag + Close button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ColorfulTrueFlagIcon(modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "True Lookup",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("true_lookup_close_icon")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))

                val result = lookupState
                if (result == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(30.dp))
                    }
                } else {
                    val statusLabel = when {
                        result.contact != null -> "Saved Contact"
                        !result.cachedLogName.isNullOrBlank() -> "History Caller ID"
                        else -> "Unsaved Number"
                    }
                    val statusColor = when {
                        result.contact != null -> TrueFlagEmerald
                        !result.cachedLogName.isNullOrBlank() -> TrueFlagBlue
                        else -> TrueFlagGold
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        ContactAvatar(
                            name = result.displayName,
                            photoUri = result.contact?.photoUri,
                            size = 52.dp,
                            backgroundColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = result.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = result.formattedNumber,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(4.dp))
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = statusColor.copy(alpha = 0.14f),
                                border = BorderStroke(0.6.dp, statusColor.copy(alpha = 0.35f))
                            ) {
                                Text(
                                    text = statusLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = statusColor,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = historyDividerColor())
                    Spacer(Modifier.height(10.dp))

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        result.meta?.let { meta ->
                            LookupMetaRow(
                                icon = Icons.Default.Public,
                                label = "Region",
                                value = meta.countryName
                            )
                            val networkValue = listOfNotNull(
                                meta.carrierName,
                                meta.numberKind.takeIf { it.isNotBlank() }
                            ).joinToString(" • ")
                            if (networkValue.isNotBlank()) {
                                LookupMetaRow(
                                    icon = Icons.Default.CellTower,
                                    label = "Network",
                                    value = networkValue
                                )
                            }
                        }
                        if (!result.organization.isNullOrBlank()) {
                            LookupMetaRow(
                                icon = Icons.Default.Business,
                                label = "Organization",
                                value = result.organization
                            )
                        }
                        val historySummary = if (result.totalCalls == 0) {
                            "No prior call history in DialDuo"
                        } else {
                            "${result.totalCalls} calls • ${result.incomingCalls} in • ${result.outgoingCalls} out • ${result.missedCalls} missed"
                        }
                        LookupMetaRow(
                            icon = Icons.Default.History,
                            label = "DialDuo Log",
                            value = historySummary
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = historyDividerColor())
                    Spacer(Modifier.height(4.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = onDismiss,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("true_lookup_close_button")
                        ) {
                            Text("Close")
                        }
                        Spacer(Modifier.weight(1f))
                        IconButton(
                            onClick = {
                                clipboardManager.setText(AnnotatedString(result.rawInput))
                                Toast.makeText(context, "Number copied", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("true_lookup_copy_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = "Copy number",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        if (onOpenInDialpad != null) {
                            IconButton(
                                onClick = {
                                    onDismiss()
                                    onOpenInDialpad(result.rawInput)
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("true_lookup_dialpad_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Dialpad,
                                    contentDescription = "Edit in dialpad",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                onDismiss()
                                onCall(result.rawInput)
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("true_lookup_call_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Call,
                                contentDescription = "Call",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LookupMetaRow(
    icon: ImageVector,
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = 76.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}
