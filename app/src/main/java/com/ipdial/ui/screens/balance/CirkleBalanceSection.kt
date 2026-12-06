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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import com.ipdial.data.cirkle.CirkleAuthMethod
import com.ipdial.data.cirkle.CirkleBalanceParser
import com.ipdial.data.cirkle.CirkleLineAccount
import com.ipdial.data.cirkle.CirkleLineUiState
import com.ipdial.data.cirkle.DEFAULT_CIRKLE_BASE_URL
import com.ipdial.ui.theme.GlassAdaptiveButton
import com.ipdial.ui.theme.glass
import com.ipdial.ui.theme.glassColoredButtonContentColor

val CirkleAccent = Color(0xFFE11D48)

@Composable
fun CirkleLineBalanceCard(
    line: CirkleLineAccount,
    uiState: CirkleLineUiState?,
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
    val displayNumber = CirkleBalanceParser.formatMsisdnDisplay(line.msisdn)
    val borderColor = if (isDragging) CirkleAccent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
    val borderWidth = if (isDragging) 2.dp else 0.75.dp

    Surface(
        shape = cardShape,
        color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surface,
        tonalElevation = if (isGlass) 0.dp else if (isDragging) 6.dp else 1.5.dp,
        shadowElevation = if (isDragging) 8.dp else 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (isGlass) Modifier.glass(cardShape).border(if (isDragging) 2.dp else 0.dp, if (isDragging) CirkleAccent else Color.Transparent, cardShape)
                else Modifier.border(borderWidth, borderColor, cardShape)
            )
            .clip(cardShape)
            .clickable(onClick = onOpenDetails)
            .testTag("cirkle_line_card_${line.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(
                            CirkleAccent.copy(alpha = if (isDragging) 0.18f else 0.11f),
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
                        CirkleBadge(
                            text = "Cirkle",
                            containerColor = CirkleAccent.copy(alpha = 0.16f),
                            contentColor = CirkleAccent
                        )
                        Icon(
                            imageVector = Icons.Default.Verified,
                            contentDescription = "Verified one-time session",
                            tint = Color(0xFF10B981),
                            modifier = Modifier.size(12.dp)
                        )
                    }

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
                                modifier = Modifier.size(15.dp)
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
                    text = summary?.mainBalanceDisplay ?: "—",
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
                    CompactCardStat(
                        modifier = Modifier.weight(1f),
                        label = "Internet",
                        value = summary?.internetBalanceDisplay ?: "—",
                        accent = Color(0xFF0284C7)
                    )
                    CompactCardStat(
                        modifier = Modifier.weight(1f),
                        label = "Voice",
                        value = summary?.voiceBalanceDisplay ?: "—",
                        accent = Color(0xFF059669)
                    )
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
                            .testTag("cirkle_reverify_${line.id}")
                    )
                } else {
                    val footer = listOfNotNull(
                        summary?.smsBalance?.let { "$it SMS" },
                        summary?.points?.let { "$it pts" }
                    ).joinToString(" • ").ifBlank {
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
private fun CompactCardStat(
    modifier: Modifier = Modifier,
    label: String,
    value: String,
    accent: Color
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
            ),
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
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
    val focusManager = LocalFocusManager.current
    val coroutineScope = rememberCoroutineScope()
    val sendOtpBringIntoView = remember { BringIntoViewRequester() }
    val verifyOtpBringIntoView = remember { BringIntoViewRequester() }
    val saveSessionBringIntoView = remember { BringIntoViewRequester() }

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
                label = { Text("Cirkle (Airtel) Mobile Number") },
                placeholder = { Text("01XXXXXXXXX or +8801XXXXXXXXX") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.PhoneAndroid,
                        contentDescription = null,
                        tint = CirkleAccent
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Phone,
                    imeAction = if (method == CirkleAuthMethod.SESSION) ImeAction.Next else ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        focusManager.clearFocus()
                        if (method == CirkleAuthMethod.OTP && otpPendingMsisdn == null && !isSendingOtp && !isVerifying && msisdn.isNotBlank()) {
                            onSendOtp(msisdn, baseUrl)
                        }
                    }
                ),
                enabled = !isSendingOtp && !isVerifying && (method != CirkleAuthMethod.OTP || otpPendingMsisdn == null),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusEvent { state ->
                        if (state.isFocused) {
                            coroutineScope.launch { sendOtpBringIntoView.bringIntoView() }
                        }
                    }
                    .testTag("cirkle_msisdn_input")
            )

            when (method) {
                CirkleAuthMethod.OTP -> {
                    AnimatedVisibility(visible = otpPendingMsisdn != null) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.bringIntoViewRequester(verifyOtpBringIntoView)
                        ) {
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
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Number,
                                    imeAction = ImeAction.Done
                                ),
                                keyboardActions = KeyboardActions(
                                    onDone = {
                                        focusManager.clearFocus()
                                        if (!isVerifying && isSixDigitValid) {
                                            onVerifyOtp(msisdn, otpCode, baseUrl)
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
                                    .testTag("cirkle_otp_input")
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
                                        .testTag("cirkle_change_number_button")
                                ) {
                                    Text("Change")
                                }
                                GlassAdaptiveButton(
                                    onClick = { onVerifyOtp(msisdn, otpCode, baseUrl) },
                                    enabled = !isVerifying && isSixDigitValid,
                                    accentColor = CirkleAccent,
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .testTag("cirkle_verify_otp_button")
                                ) {
                                    if (isVerifying) {
                                        CircularProgressIndicator(
                                            color = glassColoredButtonContentColor(CirkleAccent),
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
                        GlassAdaptiveButton(
                            onClick = { onSendOtp(msisdn, baseUrl) },
                            enabled = !isSendingOtp && !isVerifying && msisdn.isNotBlank(),
                            accentColor = CirkleAccent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .bringIntoViewRequester(sendOtpBringIntoView)
                                .minimumInteractiveComponentSize()
                                .testTag("cirkle_send_otp_button")
                        ) {
                            if (isSendingOtp) {
                                CircularProgressIndicator(
                                    color = glassColoredButtonContentColor(CirkleAccent),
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
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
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
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cirkle_session_cookie_input")
                    )
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.bringIntoViewRequester(saveSessionBringIntoView)
                    ) {
                        OutlinedTextField(
                            value = jsonInput,
                            onValueChange = { jsonInput = it },
                            label = { Text("Dashboard JSON Snapshot (optional)") },
                            placeholder = { Text("{\"success\":true,\"data\":{...}}") },
                            maxLines = 3,
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusEvent { state ->
                                    if (state.isFocused) {
                                        coroutineScope.launch { saveSessionBringIntoView.bringIntoView() }
                                    }
                                }
                                .testTag("cirkle_session_json_input")
                        )
                        GlassAdaptiveButton(
                            onClick = {
                                onSaveSession(msisdn, tokenInput, cookieInput, jsonInput, baseUrl)
                            },
                            enabled = !isVerifying && msisdn.isNotBlank() &&
                                (tokenInput.isNotBlank() || cookieInput.isNotBlank() || jsonInput.isNotBlank()),
                            accentColor = CirkleAccent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("cirkle_save_session_button")
                        ) {
                            if (isVerifying) {
                                CircularProgressIndicator(
                                    color = glassColoredButtonContentColor(CirkleAccent),
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text("Save Verified Cirkle Line")
                        }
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
