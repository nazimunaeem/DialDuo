package com.ipdial.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ipdial.data.truename.TRUE_NAME_COUNTRY_PRESETS
import com.ipdial.data.truename.TrueNameEntry
import com.ipdial.data.truename.TrueNameLookupState
import com.ipdial.data.truename.TrueNameOtpStage
import com.ipdial.ui.SipViewModel
import com.ipdial.ui.components.CallerNameWithTrueNameFlag
import com.ipdial.ui.components.ConfirmDeleteDialog
import com.ipdial.ui.components.ContactAvatar
import com.ipdial.ui.components.IPDialTopBar
import com.ipdial.ui.components.TrueNameSpamBadge
import com.ipdial.ui.theme.ForestGreen
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
import com.ipdial.ui.theme.glass
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private sealed interface PendingTrueNameConfirm {
    data object SignOut : PendingTrueNameConfirm
    data object ClearAllCache : PendingTrueNameConfirm
    data class DeleteEntry(val entry: TrueNameEntry) : PendingTrueNameConfirm
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrueNameScreen(
    vm: SipViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current
    val isGlass = LocalGlassMode.current != GlassMode.None

    val accounts by vm.accounts.collectAsState()
    val session by vm.trueNameSession.collectAsState()
    val otpStage by vm.trueNameOtpStage.collectAsState()
    val lookupState by vm.trueNameLookupState.collectAsState()
    val cachedEntries by vm.trueNameEntries.collectAsState()

    var phoneInput by rememberSaveable(session.phoneNumber) { mutableStateOf(session.phoneNumber) }
    var otpInput by rememberSaveable { mutableStateOf("") }
    var lookupInput by rememberSaveable { mutableStateOf("") }
    var cacheSearchQuery by rememberSaveable { mutableStateOf("") }
    var showCountryDropdown by remember { mutableStateOf(false) }
    var pendingConfirm by remember { mutableStateOf<PendingTrueNameConfirm?>(null) }

    val selectedCountry = remember(session.countryIso, session.dialingCode) {
        TRUE_NAME_COUNTRY_PRESETS.firstOrNull {
            it.iso.equals(session.countryIso, ignoreCase = true)
        } ?: TRUE_NAME_COUNTRY_PRESETS.first()
    }

    val filteredCache = remember(cachedEntries, cacheSearchQuery) {
        val q = cacheSearchQuery.trim()
        if (q.isBlank()) cachedEntries else {
            cachedEntries.filter { entry ->
                entry.callerName.contains(q, ignoreCase = true) ||
                    entry.displayNumber.contains(q, ignoreCase = true) ||
                    entry.address.contains(q, ignoreCase = true)
            }
        }
    }

    Scaffold(
        topBar = {
            IPDialTopBar(
                accounts = accounts,
                vm = vm,
                title = "TrueName Caller ID",
                onBack = onBack
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .navigationBarsPadding()
                    .imePadding(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (!session.hasClientSecret) {
                    item {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.8f)
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.WarningAmber,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "TRUECALLER_CLIENT_SECRET missing",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                    Text(
                                        text = "Add TRUECALLER_CLIENT_SECRET in AI Studio Secrets, .env, or GitHub Actions Secrets to enable OTP login.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        }
                    }
                }

                // 1. Account / OTP Authentication Card
                item {
                    val cardShape = RoundedCornerShape(22.dp)
                    Card(
                        shape = cardShape,
                        colors = CardDefaults.cardColors(
                            containerColor = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerLow
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (isGlass) Modifier.glass(cardShape) else Modifier)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (session.isLoggedIn) Icons.Default.VerifiedUser else Icons.Default.Shield,
                                    contentDescription = null,
                                    tint = if (session.isLoggedIn) ForestGreen else MaterialTheme.colorScheme.primary
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (session.isLoggedIn) "TrueName Connected" else "Sign In with TrueName OTP",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = if (session.isLoggedIn) {
                                            val numDisplay = session.phoneNumber.ifBlank { "Active session" }
                                            "+${session.dialingCode} $numDisplay • ${session.countryIso}"
                                        } else {
                                            "Verify your number once to unlock live SIM & SIP caller ID"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            if (session.isLoggedIn) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                        Text(
                                            text = "Auto-lookup unknown callers",
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = "Flags resolved callers with T in call screens & stores names in history cache",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = session.autoLookupEnabled,
                                        onCheckedChange = { vm.setTrueNameAutoLookup(it) },
                                        modifier = Modifier.testTag("truename_auto_lookup_switch")
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    OutlinedButton(
                                        onClick = { pendingConfirm = PendingTrueNameConfirm.SignOut },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("truename_sign_out_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.Logout,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text("Sign Out")
                                    }
                                }
                            } else {
                                val isOtpRequested = otpStage is TrueNameOtpStage.OtpSent ||
                                    otpStage is TrueNameOtpStage.VerifyingOtp
                                val isSending = otpStage is TrueNameOtpStage.SendingOtp
                                val isVerifying = otpStage is TrueNameOtpStage.VerifyingOtp

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box {
                                        OutlinedButton(
                                            onClick = { showCountryDropdown = true },
                                            enabled = !isSending && !isVerifying,
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier
                                                .heightIn(min = 56.dp)
                                                .testTag("truename_country_picker")
                                        ) {
                                            Text("${selectedCountry.iso} +${selectedCountry.dialingCode}")
                                            Icon(
                                                imageVector = Icons.Default.ArrowDropDown,
                                                contentDescription = "Select country code"
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = showCountryDropdown,
                                            onDismissRequest = { showCountryDropdown = false }
                                        ) {
                                            TRUE_NAME_COUNTRY_PRESETS.forEach { preset ->
                                                DropdownMenuItem(
                                                    text = { Text("${preset.name} (${preset.iso} +${preset.dialingCode})") },
                                                    onClick = {
                                                        showCountryDropdown = false
                                                        vm.setTrueNameCountry(preset.iso, preset.dialingCode)
                                                    }
                                                )
                                            }
                                        }
                                    }

                                    OutlinedTextField(
                                        value = phoneInput,
                                        onValueChange = { phoneInput = it },
                                        label = { Text("Phone number") },
                                        placeholder = { Text("01712345678") },
                                        singleLine = true,
                                        enabled = !isSending && !isVerifying,
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = KeyboardType.Phone,
                                            imeAction = ImeAction.Done
                                        ),
                                        keyboardActions = KeyboardActions(
                                            onDone = {
                                                vm.sendTrueNameOtp(
                                                    phoneInput,
                                                    selectedCountry.iso,
                                                    selectedCountry.dialingCode
                                                )
                                            }
                                        ),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("truename_phone_input")
                                    )
                                }

                                if (otpStage is TrueNameOtpStage.OtpSent) {
                                    val sent = otpStage as TrueNameOtpStage.OtpSent
                                    val methodLabel = sent.method.trim().uppercase(Locale.US).ifBlank { "SMS / Call" }
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "OTP dispatched via $methodLabel. ${sent.message}".trim(),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    }
                                }

                                if (otpStage is TrueNameOtpStage.Error) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = (otpStage as TrueNameOtpStage.Error).message,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    }
                                }

                                if (isOtpRequested) {
                                    OutlinedTextField(
                                        value = otpInput,
                                        onValueChange = { otpInput = it.filter { ch -> ch.isDigit() } },
                                        label = { Text("Verification OTP") },
                                        placeholder = { Text("Enter OTP code") },
                                        singleLine = true,
                                        enabled = !isVerifying,
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = KeyboardType.Number,
                                            imeAction = ImeAction.Done
                                        ),
                                        keyboardActions = KeyboardActions(
                                            onDone = { vm.verifyTrueNameOtp(otpInput) }
                                        ),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("truename_otp_input")
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    if (isOtpRequested) {
                                        OutlinedButton(
                                            onClick = {
                                                otpInput = ""
                                                vm.resetTrueNameOtpStage()
                                            },
                                            enabled = !isVerifying,
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("truename_resend_otp_button")
                                        ) {
                                            Text("Change / Resend")
                                        }
                                        Button(
                                            onClick = { vm.verifyTrueNameOtp(otpInput) },
                                            enabled = !isVerifying && otpInput.length >= 4,
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = ForestGreen,
                                                contentColor = Color.White
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("truename_verify_otp_button")
                                        ) {
                                            if (isVerifying) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(18.dp),
                                                    strokeWidth = 2.dp,
                                                    color = Color.White
                                                )
                                            } else {
                                                Text("Verify OTP")
                                            }
                                        }
                                    } else {
                                        Button(
                                            onClick = {
                                                vm.sendTrueNameOtp(
                                                    phoneInput,
                                                    selectedCountry.iso,
                                                    selectedCountry.dialingCode
                                                )
                                            },
                                            enabled = !isSending && phoneInput.count { it.isDigit() } >= 7,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                                .testTag("truename_send_otp_button")
                                        ) {
                                            if (isSending) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(18.dp),
                                                    strokeWidth = 2.dp,
                                                    color = MaterialTheme.colorScheme.onPrimary
                                                )
                                                Spacer(Modifier.width(8.dp))
                                            }
                                            Text(if (isSending) "Sending OTP..." else "Send OTP")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 2. Custom Number / SIP URI Lookup Card
                item {
                    val cardShape = RoundedCornerShape(22.dp)
                    Card(
                        shape = cardShape,
                        colors = CardDefaults.cardColors(
                            containerColor = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerLow
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (isGlass) Modifier.glass(cardShape) else Modifier)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Custom Number Lookup",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Check any phone number or SIP URI. Resolved names are saved locally so repeated calls & history don't re-query.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = lookupInput,
                                    onValueChange = { lookupInput = it },
                                    placeholder = { Text("+88017... or sip:...") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Text,
                                        imeAction = ImeAction.Search
                                    ),
                                    keyboardActions = KeyboardActions(
                                        onSearch = { vm.lookupTrueNameNumber(lookupInput, forceRefresh = false) }
                                    ),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("truename_custom_lookup_input")
                                )
                                Button(
                                    onClick = { vm.lookupTrueNameNumber(lookupInput, forceRefresh = false) },
                                    enabled = lookupState !is TrueNameLookupState.Loading,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .heightIn(min = 56.dp)
                                        .testTag("truename_custom_lookup_button")
                                ) {
                                    if (lookupState is TrueNameLookupState.Loading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    } else {
                                        Icon(Icons.Default.Search, contentDescription = "Lookup number")
                                    }
                                }
                            }

                            when (val state = lookupState) {
                                is TrueNameLookupState.Result -> {
                                    TrueNameLookupResultCard(
                                        entry = state.entry,
                                        fromCache = state.fromCache,
                                        onCall = { vm.makeCall(state.entry.displayNumber) },
                                        onCopy = {
                                            clipboardManager.setText(AnnotatedString(state.entry.displayNumber))
                                            Toast.makeText(context, "Number copied", Toast.LENGTH_SHORT).show()
                                        },
                                        onRefreshLive = {
                                            vm.lookupTrueNameNumber(state.entry.displayNumber, forceRefresh = true)
                                        }
                                    )
                                }
                                is TrueNameLookupState.NotFound -> {
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = state.message,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(12.dp)
                                        )
                                    }
                                }
                                is TrueNameLookupState.Error -> {
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = state.message,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.padding(12.dp)
                                        )
                                    }
                                }
                                else -> Unit
                            }
                        }
                    }
                }

                // 3. Stored TrueName Cache Header
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Stored TrueName Cache (${cachedEntries.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Reused automatically across calls & history",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (cachedEntries.isNotEmpty()) {
                            TextButton(
                                onClick = { pendingConfirm = PendingTrueNameConfirm.ClearAllCache },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("truename_clear_cache_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteSweep,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Clear All", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }

                if (cachedEntries.size >= 4) {
                    item {
                        OutlinedTextField(
                            value = cacheSearchQuery,
                            onValueChange = { cacheSearchQuery = it },
                            placeholder = { Text("Search stored TrueNames...") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("truename_cache_search_input")
                        )
                    }
                }

                if (filteredCache.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (isGlass) Modifier.glass(RoundedCornerShape(18.dp)) else Modifier)
                        ) {
                            Text(
                                text = if (cachedEntries.isEmpty()) {
                                    "No stored lookups yet. Look up a number above or receive/make a call with an unknown number."
                                } else {
                                    "No cached entries match \"$cacheSearchQuery\"."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(18.dp)
                            )
                        }
                    }
                } else {
                    items(filteredCache, key = { it.normalizedKey }) { entry ->
                        TrueNameCacheRow(
                            entry = entry,
                            isGlass = isGlass,
                            onCall = { vm.makeCall(entry.displayNumber) },
                            onCopy = {
                                clipboardManager.setText(AnnotatedString(entry.displayNumber))
                                Toast.makeText(context, "Number copied", Toast.LENGTH_SHORT).show()
                            },
                            onDelete = { pendingConfirm = PendingTrueNameConfirm.DeleteEntry(entry) }
                        )
                    }
                }
            }
        }
    }

    pendingConfirm?.let { target ->
        when (target) {
            PendingTrueNameConfirm.SignOut -> ConfirmDeleteDialog(
                title = "Sign Out of TrueName?",
                message = "DialDuo will stop performing live Truecaller lookups until you verify again with OTP. Stored names in your local cache will be kept.",
                confirmLabel = "Sign Out",
                confirmTestTag = "confirm_truename_sign_out_button",
                dismissTestTag = "cancel_truename_sign_out_button",
                onConfirm = {
                    pendingConfirm = null
                    vm.signOutTrueName()
                },
                onDismiss = { pendingConfirm = null }
            )
            PendingTrueNameConfirm.ClearAllCache -> ConfirmDeleteDialog(
                title = "Clear All TrueName Cache?",
                message = "Remove all ${cachedEntries.size} stored caller names? Call history will fall back to raw numbers unless saved in device contacts.",
                confirmLabel = "Clear All",
                confirmTestTag = "confirm_truename_clear_cache_button",
                dismissTestTag = "cancel_truename_clear_cache_button",
                onConfirm = {
                    pendingConfirm = null
                    vm.clearTrueNameCache()
                },
                onDismiss = { pendingConfirm = null }
            )
            is PendingTrueNameConfirm.DeleteEntry -> ConfirmDeleteDialog(
                title = "Delete Stored Name?",
                message = "Remove \"${target.entry.callerName}\" (${target.entry.displayNumber}) from the TrueName cache?",
                confirmLabel = "Delete",
                confirmTestTag = "confirm_truename_delete_entry_button",
                dismissTestTag = "cancel_truename_delete_entry_button",
                onConfirm = {
                    pendingConfirm = null
                    vm.deleteTrueNameCacheEntry(target.entry.normalizedKey)
                },
                onDismiss = { pendingConfirm = null }
            )
        }
    }
}

@Composable
private fun TrueNameLookupResultCard(
    entry: TrueNameEntry,
    fromCache: Boolean,
    onCall: () -> Unit,
    onCopy: () -> Unit,
    onRefreshLive: () -> Unit
) {
    val photoUri = remember(entry.imageUrl) {
        entry.imageUrl.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
    }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("truename_lookup_result_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ContactAvatar(
                    name = entry.callerName,
                    photoUri = photoUri,
                    size = 52.dp
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    CallerNameWithTrueNameFlag(
                        name = entry.callerName,
                        isTrueName = true,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold,
                        compactBadge = false
                    )
                    Text(
                        text = entry.displayNumber,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (entry.address.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.LocationOn,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = entry.address,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = if (fromCache) "From Cache" else "Live Lookup",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
                if (entry.isSpam) {
                    TrueNameSpamBadge(spamScore = entry.spamScore)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onCall,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ForestGreen,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("truename_result_call_button")
                ) {
                    Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Call")
                }
                IconButton(
                    onClick = onCopy,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("truename_result_copy_button")
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy number")
                }
                IconButton(
                    onClick = onRefreshLive,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("truename_result_refresh_button")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh from server")
                }
            }
        }
    }
}

@Composable
private fun TrueNameCacheRow(
    entry: TrueNameEntry,
    isGlass: Boolean,
    onCall: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit
) {
    val photoUri = remember(entry.imageUrl) {
        entry.imageUrl.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
    }
    val dateLabel = remember(entry.updatedAtMs) {
        SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(entry.updatedAtMs))
    }
    val cardShape = RoundedCornerShape(18.dp)

    Surface(
        shape = cardShape,
        color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isGlass) Modifier.glass(cardShape) else Modifier)
            .testTag("truename_cache_item_${entry.normalizedKey}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ContactAvatar(
                name = entry.callerName,
                photoUri = photoUri,
                size = 44.dp
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                CallerNameWithTrueNameFlag(
                    name = entry.callerName,
                    isTrueName = true,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    compactBadge = true
                )
                Text(
                    text = entry.displayNumber,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val meta = buildString {
                        if (entry.address.isNotBlank()) {
                            append(entry.address)
                            append(" • ")
                        }
                        append(dateLabel)
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (entry.isSpam) {
                        TrueNameSpamBadge(spamScore = entry.spamScore)
                    }
                }
            }

            IconButton(
                onClick = onCall,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("truename_cache_call_${entry.normalizedKey}")
            ) {
                Icon(
                    imageVector = Icons.Default.Call,
                    contentDescription = "Call ${entry.callerName}",
                    tint = ForestGreen
                )
            }
            IconButton(
                onClick = onCopy,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("truename_cache_copy_${entry.normalizedKey}")
            ) {
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = "Copy ${entry.displayNumber}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("truename_cache_delete_${entry.normalizedKey}")
            ) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = "Delete ${entry.callerName} from cache",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
