package com.ipdial.ui.screens.balance

import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import com.ipdial.data.gp.GpDashboardParser
import com.ipdial.data.gp.GpLineAccount
import com.ipdial.data.gp.GpLineUiState
import com.ipdial.ui.theme.GlassAdaptiveButton
import com.ipdial.ui.theme.glass
import com.ipdial.ui.theme.glassColoredButtonContentColor

val GpAccent = Color(0xFF0078D4)

@Composable
fun GpLineBalanceCard(
    line: GpLineAccount,
    uiState: GpLineUiState?,
    isGlass: Boolean,
    modifier: Modifier = Modifier,
    isDragging: Boolean = false,
    onReload: () -> Unit,
    onReverify: () -> Unit,
    onOpenDetails: () -> Unit = {}
) {
    val summary = uiState?.summary
    val isLoading = uiState?.isLoading == true
    val cardShape = RoundedCornerShape(16.dp)
    val displayNumber = GpDashboardParser.formatMsisdnDisplay(line.msisdn)
    val borderColor = if (isDragging) GpAccent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
    val borderWidth = if (isDragging) 2.dp else 0.75.dp

    Surface(
        shape = cardShape,
        color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surface,
        tonalElevation = if (isGlass) 0.dp else if (isDragging) 6.dp else 1.5.dp,
        shadowElevation = if (isDragging) 8.dp else 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (isGlass) Modifier.glass(cardShape).border(if (isDragging) 2.dp else 0.dp, if (isDragging) GpAccent else Color.Transparent, cardShape)
                else Modifier.border(borderWidth, borderColor, cardShape)
            )
            .clip(cardShape)
            .clickable(onClick = onOpenDetails)
            .testTag("gp_line_card_${line.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(
                            GpAccent.copy(alpha = if (isDragging) 0.18f else 0.12f),
                            Color.Transparent
                        )
                    )
                )
                .padding(horizontal = 11.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        GpBadge(
                            text = "Grameenphone",
                            containerColor = GpAccent.copy(alpha = 0.16f),
                            contentColor = GpAccent
                        )
                        Icon(
                            imageVector = Icons.Default.Verified,
                            contentDescription = "Connected Grameenphone line",
                            tint = Color(0xFF10B981),
                            modifier = Modifier.size(12.dp)
                        )
                    }

                    if (isLoading) {
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("gp_loading_${line.id}"),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = GpAccent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    } else {
                        IconButton(
                            onClick = onReload,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("gp_reload_${line.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Reload Grameenphone line $displayNumber",
                                tint = GpAccent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                if (isLoading) {
                    LinearProgressIndicator(
                        color = GpAccent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                }

                Text(
                    text = line.label.ifBlank { displayNumber },
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = summary?.mainBalanceText ?: if (isLoading) "Loading..." else "—",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 21.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Spacer(Modifier.height(2.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Internet",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                        Text(
                            text = summary?.internetAvailable ?: "—",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            ),
                            color = GpAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Voice",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                        Text(
                            text = summary?.voiceDisplay ?: "—",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            ),
                            color = Color(0xFF059669),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (!uiState?.errorMessage.isNullOrBlank()) {
                    Text(
                        text = if (uiState?.requiresReauth == true) "Session expired • Tap to re-verify" else uiState?.errorMessage.orEmpty(),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .clickable(enabled = uiState?.requiresReauth == true) { onReverify() }
                            .testTag("gp_reverify_${line.id}")
                    )
                } else {
                    val footer = summary?.smsDisplay?.takeIf { it != "—" && it.isNotBlank() } ?: run {
                        val fetchedAt = summary?.fetchedAtMs ?: line.lastFetchedAtMs
                        if (fetchedAt > 0L) {
                            "Updated " + DateUtils.getRelativeTimeSpanString(
                                fetchedAt,
                                System.currentTimeMillis(),
                                DateUtils.MINUTE_IN_MILLIS
                            )
                        } else "Tap for details"
                    }
                    Text(
                        text = footer,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun GpVerificationCard(
    initialMsisdn: String = "",
    isSendingOtp: Boolean,
    isVerifying: Boolean,
    otpPendingMsisdn: String?,
    statusMessage: String?,
    errorMessage: String?,
    isGlass: Boolean,
    onSendOtp: (msisdn: String) -> Unit,
    onVerifyOtp: (msisdn: String, otp: String) -> Unit,
    onResetOtpFlow: () -> Unit,
    onCancelAdd: (() -> Unit)? = null
) {
    var msisdn by rememberSaveable(initialMsisdn) { mutableStateOf(initialMsisdn) }
    var otpCode by rememberSaveable { mutableStateOf("") }

    val cardShape = RoundedCornerShape(20.dp)
    val isOtpValid = GpDashboardParser.isValidOtp(otpCode)
    val focusManager = LocalFocusManager.current
    val coroutineScope = rememberCoroutineScope()
    val sendOtpBringIntoView = remember { BringIntoViewRequester() }
    val verifyOtpBringIntoView = remember { BringIntoViewRequester() }

    Surface(
        shape = cardShape,
        color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surface,
        tonalElevation = if (isGlass) 0.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isGlass) Modifier.glass(cardShape)
                else Modifier.border(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), cardShape)
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Grameenphone (MyGP) Login",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Verify once with an SMS OTP to sync main balance, internet, voice, and SMS.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (onCancelAdd != null) {
                    IconButton(
                        onClick = onCancelAdd,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("gp_cancel_add_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Cancel adding Grameenphone line"
                        )
                    }
                }
            }

            OutlinedTextField(
                value = msisdn,
                onValueChange = { msisdn = it },
                label = { Text("Grameenphone Mobile Number") },
                placeholder = { Text("01XXXXXXXXX or +8801XXXXXXXXX") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.PhoneAndroid,
                        contentDescription = null,
                        tint = GpAccent
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Phone,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        focusManager.clearFocus()
                        if (otpPendingMsisdn == null && !isSendingOtp && !isVerifying && msisdn.isNotBlank()) {
                            onSendOtp(msisdn)
                        }
                    }
                ),
                enabled = !isSendingOtp && !isVerifying && otpPendingMsisdn == null,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusEvent { state ->
                        if (state.isFocused) {
                            coroutineScope.launch { sendOtpBringIntoView.bringIntoView() }
                        }
                    }
                    .testTag("gp_msisdn_input")
            )

            AnimatedVisibility(visible = otpPendingMsisdn != null) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.bringIntoViewRequester(verifyOtpBringIntoView)
                ) {
                    OutlinedTextField(
                        value = otpCode,
                        onValueChange = { otpCode = it.filter { ch -> ch.isDigit() }.take(8) },
                        label = { Text("OTP Code") },
                        placeholder = { Text("Enter OTP sent to your phone") },
                        leadingIcon = {
                            Icon(Icons.Default.Key, contentDescription = null)
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                focusManager.clearFocus()
                                if (!isVerifying && isOtpValid) {
                                    onVerifyOtp(msisdn, otpCode)
                                }
                            }
                        ),
                        enabled = !isVerifying,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusEvent { state ->
                                if (state.isFocused) {
                                    coroutineScope.launch { verifyOtpBringIntoView.bringIntoView() }
                                }
                            }
                            .testTag("gp_otp_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        GlassAdaptiveButton(
                            onClick = {
                                otpCode = ""
                                onResetOtpFlow()
                            },
                            enabled = !isSendingOtp && !isVerifying,
                            outlined = true,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("gp_change_number_button")
                        ) {
                            Text("Change")
                        }
                        GlassAdaptiveButton(
                            onClick = { onVerifyOtp(msisdn, otpCode) },
                            enabled = !isVerifying && isOtpValid,
                            accentColor = GpAccent,
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("gp_verify_otp_button")
                        ) {
                            if (isVerifying) {
                                CircularProgressIndicator(
                                    color = glassColoredButtonContentColor(GpAccent),
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text("Verify & Sync")
                        }
                    }
                }
            }

            if (otpPendingMsisdn == null) {
                GlassAdaptiveButton(
                    onClick = { onSendOtp(msisdn) },
                    enabled = !isSendingOtp && !isVerifying && msisdn.isNotBlank(),
                    accentColor = GpAccent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(sendOtpBringIntoView)
                        .minimumInteractiveComponentSize()
                        .testTag("gp_send_otp_button")
                ) {
                    if (isSendingOtp) {
                        CircularProgressIndicator(
                            color = glassColoredButtonContentColor(GpAccent),
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Sending OTP...")
                    } else {
                        Text("Send OTP")
                    }
                }
            }

            if (!statusMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun GpBadge(
    text: String,
    containerColor: Color,
    contentColor: Color
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = containerColor
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontSize = 10.sp
            ),
            color = contentColor,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            maxLines = 1
        )
    }
}
