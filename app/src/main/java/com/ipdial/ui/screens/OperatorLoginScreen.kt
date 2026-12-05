package com.ipdial.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ipdial.data.mybl.MyBlLoginMethod
import com.ipdial.ui.SipViewModel
import com.ipdial.ui.components.IPDialTopBar
import com.ipdial.ui.screens.balance.CirkleAccent
import com.ipdial.ui.screens.balance.CirkleVerificationCard
import com.ipdial.ui.screens.balance.TeletalkAccent
import com.ipdial.ui.screens.balance.TeletalkLoginCard
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
import com.ipdial.ui.theme.glass

enum class SimOperatorOption(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val brandColor: Color,
    val isSupportedNow: Boolean
) {
    GRAMEENPHONE(
        id = "grameenphone",
        displayName = "Grameenphone",
        subtitle = "017 / 013 • MyGP balance sync",
        brandColor = Color(0xFF0078D4),
        isSupportedNow = false
    ),
    CIRKLE(
        id = "cirkle",
        displayName = "Cirkle",
        subtitle = "Airtel • One-time 6-digit OTP & Cirkle balance",
        brandColor = CirkleAccent,
        isSupportedNow = true
    ),
    ROBI(
        id = "robi",
        displayName = "Robi",
        subtitle = "018 • MyRobi balance sync",
        brandColor = Color(0xFFD92D20),
        isSupportedNow = false
    ),
    BANGLALINK(
        id = "banglalink",
        displayName = "Banglalink",
        subtitle = "019 / 014 • MyBL OTP or password",
        brandColor = Color(0xFFEA580C),
        isSupportedNow = true
    ),
    TELETALK(
        id = "teletalk",
        displayName = "Teletalk",
        subtitle = "015 • Teletalk e-Selfcare login",
        brandColor = TeletalkAccent,
        isSupportedNow = true
    );

    companion object {
        fun fromId(raw: String): SimOperatorOption? {
            val normalized = raw.trim()
            if (normalized.equals("circle", ignoreCase = true)) return CIRKLE
            return entries.firstOrNull { it.id.equals(normalized, ignoreCase = true) }
        }
    }
}

@Composable
fun OperatorLoginScreen(
    vm: SipViewModel,
    initialOperatorId: String = "",
    initialMsisdn: String = "",
    onBack: () -> Unit
) {
    val accounts by vm.accounts.collectAsState()
    val isGlass = LocalGlassMode.current != GlassMode.None

    val defaultSelected = SimOperatorOption.fromId(initialOperatorId) ?: SimOperatorOption.CIRKLE
    var selectedOperator by rememberSaveable { mutableStateOf(defaultSelected) }

    val cirkleSendingOtp by vm.cirkleSendingOtp.collectAsState()
    val cirkleVerifyingOtp by vm.cirkleVerifyingOtp.collectAsState()
    val cirkleOtpPendingMsisdn by vm.cirkleOtpPendingMsisdn.collectAsState()
    val cirkleError by vm.cirkleError.collectAsState()
    val cirkleStatusMessage by vm.cirkleStatusMessage.collectAsState()

    val myBlSession by vm.myBlSession.collectAsState()
    val myBlLoading by vm.myBlLoading.collectAsState()
    val myBlSendingOtp by vm.myBlSendingOtp.collectAsState()
    val myBlOtpSentToMsisdn by vm.myBlOtpSentToMsisdn.collectAsState()
    val myBlError by vm.myBlError.collectAsState()
    val myBlStatusMessage by vm.myBlStatusMessage.collectAsState()

    val teletalkLoading by vm.teletalkLoading.collectAsState()
    val teletalkError by vm.teletalkError.collectAsState()
    val teletalkStatusMessage by vm.teletalkStatusMessage.collectAsState()

    // Navigate back cleanly if Banglalink login succeeds while Banglalink is selected
    var startedWithBlSignedIn by rememberSaveable { mutableStateOf(myBlSession.isSignedIn) }
    LaunchedEffect(myBlSession.isSignedIn) {
        if (!startedWithBlSignedIn && myBlSession.isSignedIn && selectedOperator == SimOperatorOption.BANGLALINK) {
            onBack()
        }
    }

    Scaffold(
        containerColor = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.background,
        topBar = {
            IPDialTopBar(
                accounts = accounts,
                vm = vm,
                title = "Add SIM",
                onBack = onBack
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .widthIn(max = 640.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "operator_picker_header") {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Add SIM",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "Choose your mobile operator to verify once and keep your live balance visible.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                item(key = "operator_selector_list") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SimOperatorOption.entries.forEach { operator ->
                            OperatorChoiceTile(
                                operator = operator,
                                isSelected = selectedOperator == operator,
                                isGlass = isGlass,
                                onClick = {
                                    selectedOperator = operator
                                    vm.clearCirkleFeedback()
                                    vm.clearMyBlFeedback()
                                    vm.clearTeletalkFeedback()
                                }
                            )
                        }
                    }
                }

                item(key = "operator_login_form") {
                    Spacer(Modifier.height(4.dp))
                    when (selectedOperator) {
                        SimOperatorOption.CIRKLE -> {
                            CirkleVerificationCard(
                                initialMsisdn = initialMsisdn,
                                isSendingOtp = cirkleSendingOtp,
                                isVerifying = cirkleVerifyingOtp,
                                otpPendingMsisdn = cirkleOtpPendingMsisdn,
                                statusMessage = cirkleStatusMessage,
                                errorMessage = cirkleError,
                                isGlass = isGlass,
                                onSendOtp = { msisdn, baseUrl -> vm.sendCirkleOtp(msisdn, baseUrl) },
                                onVerifyOtp = { msisdn, otp, baseUrl ->
                                    vm.verifyCirkleOtp(msisdn, otp, baseUrl) {
                                        onBack()
                                    }
                                },
                                onSaveSession = { msisdn, token, cookie, json, baseUrl ->
                                    vm.saveCirkleSession(msisdn, token, cookie, json, baseUrl) {
                                        onBack()
                                    }
                                },
                                onResetOtpFlow = { vm.resetCirkleOtpFlow() },
                                onClearFeedback = { vm.clearCirkleFeedback() }
                            )
                        }

                        SimOperatorOption.BANGLALINK -> {
                            BanglalinkLoginCard(
                                savedMsisdn = initialMsisdn.ifBlank { myBlSession.msisdn },
                                isLoading = myBlLoading,
                                isSendingOtp = myBlSendingOtp,
                                otpSentToMsisdn = myBlOtpSentToMsisdn,
                                statusMessage = myBlStatusMessage,
                                errorMessage = myBlError,
                                isGlass = isGlass,
                                onSendOtp = { msisdn -> vm.sendMyBlOtp(msisdn) },
                                onLoginWithOtp = { msisdn, otp -> vm.loginMyBlWithOtp(msisdn, otp) },
                                onLoginWithPassword = { msisdn, pwd -> vm.loginMyBlWithPassword(msisdn, pwd) },
                                onResetOtpFlow = { vm.resetMyBlOtpFlow() },
                                onClearFeedback = { vm.clearMyBlFeedback() }
                            )
                        }

                        SimOperatorOption.TELETALK -> {
                            TeletalkLoginCard(
                                initialMsisdn = initialMsisdn,
                                isLoading = teletalkLoading,
                                statusMessage = teletalkStatusMessage,
                                errorMessage = teletalkError,
                                isGlass = isGlass,
                                onLogin = { msisdn, pwd ->
                                    vm.loginTeletalk(msisdn, pwd) {
                                        onBack()
                                    }
                                }
                            )
                        }

                        SimOperatorOption.GRAMEENPHONE,
                        SimOperatorOption.ROBI -> {
                            ComingSoonOperatorCard(
                                operator = selectedOperator,
                                isGlass = isGlass
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OperatorChoiceTile(
    operator: SimOperatorOption,
    isSelected: Boolean,
    isGlass: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    val borderColor = when {
        isSelected -> operator.brandColor
        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    }

    Surface(
        shape = shape,
        color = when {
            isGlass -> Color.Transparent
            isSelected -> operator.brandColor.copy(alpha = 0.08f)
            else -> MaterialTheme.colorScheme.surface
        },
        tonalElevation = if (isGlass) 0.dp else if (isSelected) 2.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isGlass) Modifier.glass(shape) else Modifier)
            .border(
                width = if (isSelected) 1.5.dp else 0.75.dp,
                color = borderColor,
                shape = shape
            )
            .clip(shape)
            .clickable(onClick = onClick)
            .minimumInteractiveComponentSize()
            .testTag("operator_option_${operator.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(operator.brandColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.SimCard,
                    contentDescription = operator.displayName,
                    tint = operator.brandColor,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = operator.displayName,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = operator.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.width(8.dp))

            if (operator.isSupportedNow) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Selected",
                        tint = operator.brandColor,
                        modifier = Modifier.size(22.dp)
                    )
                } else {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = operator.brandColor.copy(alpha = 0.12f)
                    ) {
                        Text(
                            text = "Available",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 10.sp
                            ),
                            color = operator.brandColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = "Later",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Medium,
                            fontSize = 10.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ComingSoonOperatorCard(
    operator: SimOperatorOption,
    isGlass: Boolean
) {
    val cardShape = RoundedCornerShape(20.dp)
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
            .testTag("operator_coming_soon_card_${operator.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(operator.brandColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Schedule,
                    contentDescription = null,
                    tint = operator.brandColor,
                    modifier = Modifier.size(22.dp)
                )
            }
            Text(
                text = "${operator.displayName} Login Coming Soon",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Other operators including ${operator.displayName} will be added in a future update. Right now you can connect Cirkle, Banglalink, and Teletalk.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun BanglalinkLoginCard(
    savedMsisdn: String,
    isLoading: Boolean,
    isSendingOtp: Boolean,
    otpSentToMsisdn: String?,
    statusMessage: String?,
    errorMessage: String?,
    isGlass: Boolean,
    onSendOtp: (String) -> Unit,
    onLoginWithOtp: (String, String) -> Unit,
    onLoginWithPassword: (String, String) -> Unit,
    onResetOtpFlow: () -> Unit,
    onClearFeedback: () -> Unit
) {
    var method by rememberSaveable { mutableStateOf(MyBlLoginMethod.OTP) }
    var msisdn by rememberSaveable(savedMsisdn) { mutableStateOf(savedMsisdn) }
    var otpCode by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }

    val blColor = SimOperatorOption.BANGLALINK.brandColor
    val cardShape = RoundedCornerShape(20.dp)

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
            Column {
                Text(
                    text = "Banglalink (MyBL) Login",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Sign in once via OTP or password to show Banglalink balances.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = method == MyBlLoginMethod.OTP,
                    onClick = {
                        method = MyBlLoginMethod.OTP
                        onClearFeedback()
                    },
                    label = { Text("OTP") },
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("mybl_mode_otp")
                )
                FilterChip(
                    selected = method == MyBlLoginMethod.PASSWORD,
                    onClick = {
                        method = MyBlLoginMethod.PASSWORD
                        onClearFeedback()
                    },
                    label = { Text("Password") },
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("mybl_mode_password")
                )
            }

            OutlinedTextField(
                value = msisdn,
                onValueChange = { msisdn = it },
                label = { Text("Banglalink Mobile Number") },
                placeholder = { Text("019XXXXXXXX or +88019XXXXXXXX") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.PhoneAndroid,
                        contentDescription = null,
                        tint = blColor
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                enabled = !isLoading && !isSendingOtp && (method != MyBlLoginMethod.OTP || otpSentToMsisdn == null),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("mybl_msisdn_input")
            )

            when (method) {
                MyBlLoginMethod.OTP -> {
                    AnimatedVisibility(visible = otpSentToMsisdn != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = otpCode,
                                onValueChange = { otpCode = it.filter { ch -> ch.isDigit() }.take(8) },
                                label = { Text("OTP Code") },
                                placeholder = { Text("Enter SMS verification code") },
                                leadingIcon = { Icon(Icons.Default.Key, contentDescription = null) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                enabled = !isLoading,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("mybl_otp_input")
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
                                    enabled = !isLoading && !isSendingOtp,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("mybl_resend_otp_button")
                                ) {
                                    Text("Change")
                                }
                                Button(
                                    onClick = { onLoginWithOtp(msisdn, otpCode) },
                                    enabled = !isLoading && otpCode.trim().length >= 4,
                                    colors = ButtonDefaults.buttonColors(containerColor = blColor),
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .testTag("mybl_verify_otp_button")
                                ) {
                                    if (isLoading) {
                                        CircularProgressIndicator(
                                            color = Color.White,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                    }
                                    Text("Verify & Login")
                                }
                            }
                        }
                    }

                    if (otpSentToMsisdn == null) {
                        Button(
                            onClick = { onSendOtp(msisdn) },
                            enabled = !isSendingOtp && !isLoading && msisdn.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = blColor),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("mybl_send_otp_button")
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
                                Text("Send OTP")
                            }
                        }
                    }
                }

                MyBlLoginMethod.PASSWORD -> {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("MyBL Password") },
                        leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null) },
                        trailingIcon = {
                            IconButton(
                                onClick = { passwordVisible = !passwordVisible },
                                modifier = Modifier.testTag("mybl_password_visibility_toggle")
                            ) {
                                Icon(
                                    imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (passwordVisible) "Hide password" else "Show password"
                                )
                            }
                        },
                        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        enabled = !isLoading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("mybl_password_input")
                    )

                    Button(
                        onClick = { onLoginWithPassword(msisdn, password) },
                        enabled = !isLoading && msisdn.isNotBlank() && password.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = blColor),
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("mybl_password_login_button")
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text("Sign In to MyBL")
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
