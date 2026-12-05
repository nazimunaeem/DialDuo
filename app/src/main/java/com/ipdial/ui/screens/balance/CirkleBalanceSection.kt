package com.ipdial.ui.screens.balance

import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ipdial.data.cirkle.CirkleAuthMethod
import com.ipdial.data.cirkle.CirkleBalanceParser
import com.ipdial.data.cirkle.CirkleLineAccount
import com.ipdial.data.cirkle.CirkleLineUiState
import com.ipdial.data.cirkle.DEFAULT_CIRKLE_BASE_URL
import com.ipdial.ui.theme.glass

val CirkleAccent = Color(0xFFE11D48)

@Composable
fun CirkleLineBalanceCard(
    line: CirkleLineAccount,
    uiState: CirkleLineUiState?,
    isGlass: Boolean,
    onReload: () -> Unit,
    onReverify: () -> Unit,
    onRemove: () -> Unit
) {
    val summary = uiState?.summary
    val isLoading = uiState?.isLoading == true
    val cardShape = RoundedCornerShape(18.dp)
    val displayNumber = CirkleBalanceParser.formatMsisdnDisplay(line.msisdn)

    Surface(
        shape = cardShape,
        color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surface,
        tonalElevation = if (isGlass) 0.dp else 1.5.dp,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isGlass) Modifier.glass(cardShape)
                else Modifier.border(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f), cardShape)
            )
            .testTag("cirkle_line_card_${line.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        listOf(
                            CirkleAccent.copy(alpha = 0.11f),
                            Color.Transparent
                        )
                    )
                )
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top Line Identity + Small Per-Line Reload Button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    CirkleBadge(
                        text = "Cirkle",
                        containerColor = CirkleAccent.copy(alpha = 0.16f),
                        contentColor = CirkleAccent
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = line.label.ifBlank { displayNumber },
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(
                                imageVector = Icons.Default.Verified,
                                contentDescription = "Verified one-time session",
                                tint = Color(0xFF10B981),
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        if (line.label.isNotBlank()) {
                            Text(
                                text = displayNumber,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isLoading) {
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("cirkle_loading_${line.id}"),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = CirkleAccent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    } else {
                        IconButton(
                            onClick = onReload,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("cirkle_reload_${line.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Reload Cirkle line $displayNumber",
                                tint = CirkleAccent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = onRemove,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("cirkle_remove_${line.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Remove Cirkle line $displayNumber",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            if (isLoading) {
                LinearProgressIndicator(
                    color = CirkleAccent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(4.dp))
                )
            }

            // Main Balance + Loyalty + Validity
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "Main Balance",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = summary?.mainBalanceDisplay ?: "—",
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 28.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    val loyaltyText = summary?.loyaltyCategory.orEmpty()
                    val pointsVal = summary?.points
                    if (loyaltyText.isNotBlank() || pointsVal != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.75f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Star,
                                    contentDescription = "Loyalty points",
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.size(12.dp)
                                )
                                val chipLabel = buildString {
                                    if (pointsVal != null) append("$pointsVal pts")
                                    if (pointsVal != null && loyaltyText.isNotBlank()) append(" • ")
                                    if (loyaltyText.isNotBlank()) append(loyaltyText)
                                }
                                Text(
                                    text = chipLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    val validity = summary?.balanceValidity.orEmpty()
                    if (validity.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Valid until $validity",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            // 3 Compact Line Metrics: Internet, Voice, SMS
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CirkleQuotaPill(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Default.DataUsage,
                    label = "Internet",
                    value = summary?.internetBalanceDisplay ?: "—",
                    accent = Color(0xFF0284C7)
                )
                CirkleQuotaPill(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Default.Call,
                    label = "Voice",
                    value = summary?.voiceBalanceDisplay ?: "—",
                    accent = Color(0xFF059669)
                )
                CirkleQuotaPill(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Default.Sms,
                    label = "SMS",
                    value = summary?.smsBalanceDisplay ?: "—",
                    accent = Color(0xFF7C3AED)
                )
            }

            val fetchedAt = summary?.fetchedAtMs ?: line.lastFetchedAtMs
            if (fetchedAt > 0L) {
                val rel = DateUtils.getRelativeTimeSpanString(
                    fetchedAt,
                    System.currentTimeMillis(),
                    DateUtils.MINUTE_IN_MILLIS
                )
                Text(
                    text = "Updated $rel",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
                )
            }

            if (!uiState?.errorMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = uiState?.errorMessage.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        if (uiState?.requiresReauth == true) {
                            TextButton(
                                onClick = onReverify,
                                modifier = Modifier.testTag("cirkle_reverify_${line.id}")
                            ) {
                                Text("Re-verify")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CirkleVerificationCard(
    initialMsisdn: String = "",
    isSendingOtp: Boolean,
    isVerifying: Boolean,
    otpPendingMsisdn: String?,
    statusMessage: String?,
    errorMessage: String?,
    isGlass: Boolean,
    onSendOtp: (msisdn: String, baseUrl: String) -> Unit,
    onVerifyOtp: (msisdn: String, otp: String, baseUrl: String) -> Unit,
    onSaveSession: (msisdn: String, token: String, cookie: String, json: String, baseUrl: String) -> Unit,
    onResetOtpFlow: () -> Unit,
    onClearFeedback: () -> Unit,
    onCancelAdd: (() -> Unit)? = null
) {
    var method by rememberSaveable { mutableStateOf(CirkleAuthMethod.OTP) }
    var msisdn by rememberSaveable(initialMsisdn) { mutableStateOf(initialMsisdn) }
    var otpCode by rememberSaveable { mutableStateOf("") }
    var tokenInput by rememberSaveable { mutableStateOf("") }
    var cookieInput by rememberSaveable { mutableStateOf("") }
    var jsonInput by rememberSaveable { mutableStateOf("") }
    var baseUrl by rememberSaveable { mutableStateOf(DEFAULT_CIRKLE_BASE_URL) }
    var showAdvanced by rememberSaveable { mutableStateOf(false) }

    val cardShape = RoundedCornerShape(20.dp)
    val isSixDigitValid = CirkleBalanceParser.isValidSixDigitOtp(otpCode)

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
                        text = "Cirkle Digital — One-Time Setup",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Verify once with a 6-digit OTP to keep live balance visible anytime.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (onCancelAdd != null) {
                    IconButton(
                        onClick = onCancelAdd,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("cirkle_cancel_add_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Cancel adding Cirkle line"
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = method == CirkleAuthMethod.OTP,
                    onClick = {
                        method = CirkleAuthMethod.OTP
                        onClearFeedback()
                    },
                    label = { Text("One-Time OTP") },
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("cirkle_mode_otp")
                )
                FilterChip(
                    selected = method == CirkleAuthMethod.SESSION,
                    onClick = {
                        method = CirkleAuthMethod.SESSION
                        onClearFeedback()
                    },
                    label = { Text("Session / JSON") },
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("cirkle_mode_session")
                )
            }

            OutlinedTextField(
                value = msisdn,
                onValueChange = { msisdn = it },
                label = { Text("Cirkle Mobile Number") },
                placeholder = { Text("016XXXXXXXX or +88016XXXXXXXX") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.PhoneAndroid,
                        contentDescription = null,
                        tint = CirkleAccent
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                enabled = !isSendingOtp && !isVerifying && (method != CirkleAuthMethod.OTP || otpPendingMsisdn == null),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("cirkle_msisdn_input")
            )

            when (method) {
                CirkleAuthMethod.OTP -> {
                    AnimatedVisibility(visible = otpPendingMsisdn != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = otpCode,
                                onValueChange = { otpCode = it.filter { ch -> ch.isDigit() }.take(6) },
                                label = { Text("6-Digit OTP") },
                                placeholder = { Text("Enter 6-digit OTP") },
                                supportingText = { Text("${otpCode.length} / 6 digits") },
                                leadingIcon = {
                                    Icon(Icons.Default.Key, contentDescription = null)
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                enabled = !isVerifying,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("cirkle_otp_input")
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        otpCode = ""
                                        onResetOtpFlow()
                                    },
                                    enabled = !isSendingOtp && !isVerifying,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("cirkle_change_number_button")
                                ) {
                                    Text("Change")
                                }
                                Button(
                                    onClick = { onVerifyOtp(msisdn, otpCode, baseUrl) },
                                    enabled = !isVerifying && isSixDigitValid,
                                    colors = ButtonDefaults.buttonColors(containerColor = CirkleAccent),
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .testTag("cirkle_verify_otp_button")
                                ) {
                                    if (isVerifying) {
                                        CircularProgressIndicator(
                                            color = Color.White,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                    }
                                    Text("Verify OTP")
                                }
                            }
                        }
                    }

                    if (otpPendingMsisdn == null) {
                        Button(
                            onClick = { onSendOtp(msisdn, baseUrl) },
                            enabled = !isSendingOtp && !isVerifying && msisdn.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = CirkleAccent),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("cirkle_send_otp_button")
                        ) {
                            if (isSendingOtp) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Sending OTP...")
                            } else {
                                Text("Send 6-Digit OTP")
                            }
                        }
                    }
                }

                CirkleAuthMethod.SESSION -> {
                    OutlinedTextField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        label = { Text("Bearer Token (optional)") },
                        placeholder = { Text("Paste Cirkle access token") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cirkle_session_token_input")
                    )
                    OutlinedTextField(
                        value = cookieInput,
                        onValueChange = { cookieInput = it },
                        label = { Text("Session Cookie (optional)") },
                        placeholder = { Text("Paste Cookie header if required") },
                        maxLines = 2,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cirkle_session_cookie_input")
                    )
                    OutlinedTextField(
                        value = jsonInput,
                        onValueChange = { jsonInput = it },
                        label = { Text("Dashboard JSON Snapshot (optional)") },
                        placeholder = { Text("{\"success\":true,\"data\":{...}}") },
                        maxLines = 3,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cirkle_session_json_input")
                    )
                    Button(
                        onClick = {
                            onSaveSession(msisdn, tokenInput, cookieInput, jsonInput, baseUrl)
                        },
                        enabled = !isVerifying && msisdn.isNotBlank() &&
                            (tokenInput.isNotBlank() || cookieInput.isNotBlank() || jsonInput.isNotBlank()),
                        colors = ButtonDefaults.buttonColors(containerColor = CirkleAccent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("cirkle_save_session_button")
                    ) {
                        if (isVerifying) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text("Save Verified Cirkle Line")
                    }
                }
            }

            TextButton(
                onClick = { showAdvanced = !showAdvanced },
                modifier = Modifier
                    .align(Alignment.End)
                    .testTag("cirkle_advanced_toggle")
            ) {
                Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (showAdvanced) "Hide API URL" else "Custom Cirkle API URL")
            }

            AnimatedVisibility(visible = showAdvanced) {
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("Cirkle API Base URL") },
                    placeholder = { Text(DEFAULT_CIRKLE_BASE_URL) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cirkle_base_url_input")
                )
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
private fun CirkleQuotaPill(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    label: String,
    value: String,
    accent: Color
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = accent,
                        modifier = Modifier.size(11.dp)
                    )
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CirkleBadge(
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
