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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhoneAndroid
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
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import com.ipdial.data.mybl.MyBlLoginMethod
import com.ipdial.ui.SipViewModel
import com.ipdial.ui.components.IPDialTopBar
import com.ipdial.ui.screens.balance.CirkleAccent
import com.ipdial.ui.screens.balance.CirkleVerificationCard
import com.ipdial.ui.screens.balance.GpAccent
import com.ipdial.ui.screens.balance.GpVerificationCard
import com.ipdial.ui.screens.balance.RobiAccent
import com.ipdial.ui.screens.balance.TeletalkAccent
import com.ipdial.ui.screens.balance.TeletalkLoginCard
import com.ipdial.ui.theme.GlassAdaptiveButton
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
import com.ipdial.ui.theme.glass
import com.ipdial.ui.theme.glassColoredButtonContentColor

enum class SimOperatorOption(
    val id: String,
    val displayName: String,
    val shortSubtitle: String,
    val subtitle: String,
    val brandColor: Color,
    val isSupportedNow: Boolean
) {
    CIRKLE(
        id = "cirkle",
        displayName = "Cirkle",
        shortSubtitle = "Airtel • OTP",
        subtitle = "Airtel • One-time 6-digit OTP & Cirkle balance",
        brandColor = CirkleAccent,
        isSupportedNow = true
    ),
    BANGLALINK(
        id = "banglalink",
        displayName = "Banglalink",
        shortSubtitle = "OTP / Pass",
        subtitle = "MyBL OTP or password",
        brandColor = Color(0xFFEA580C),
        isSupportedNow = true
    ),
    TELETALK(
        id = "teletalk",
        displayName = "Teletalk",
        shortSubtitle = "Selfcare",
        subtitle = "Teletalk e-Selfcare login",
        brandColor = TeletalkAccent,
        isSupportedNow = true
    ),
    GRAMEENPHONE(
        id = "grameenphone",
        displayName = "Grameenphone",
        shortSubtitle = "Unavailable",
        subtitle = "Temporarily unavailable",
        brandColor = GpAccent,
        isSupportedNow = false
    ),
    ROBI(
        id = "robi",
        displayName = "Robi",
        shortSubtitle = "Unavailable",
        subtitle = "Temporarily unavailable (OTP verification not working)",
        brandColor = RobiAccent,
        isSupportedNow = false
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

    val gpSendingOtp by vm.gpSendingOtp.collectAsState()
    val gpVerifyingOtp by vm.gpVerifyingOtp.collectAsState()
    val gpOtpPendingMsisdn by vm.gpOtpPendingMsisdn.collectAsState()
    val gpError by vm.gpError.collectAsState()
    val gpStatusMessage by vm.gpStatusMessage.collectAsState()

    var hasNavigatedBack by remember { mutableStateOf(false) }
    val safeOnBack: () -> Unit = {
        if (!hasNavigatedBack) {
            hasNavigatedBack = true
            onBack()
        }
    }

    val scrollState = rememberScrollState()
    val operatorRowState = rememberLazyListState()
    val operators = SimOperatorOption.entries
    val density = LocalDensity.current
    val isImeVisible = WindowInsets.ime.getBottom(density) > 0

    LaunchedEffect(selectedOperator) {
        val idx = operators.indexOf(selectedOperator)
        if (idx >= 0) {
            operatorRowState.animateScrollToItem(idx)
        }
    }

    Scaffold(
        containerColor = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.background,
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets.union(WindowInsets.ime),
        topBar = {
            IPDialTopBar(
                accounts = accounts,
                vm = vm,
                title = "Add SIM",
                onBack = safeOnBack
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Select SIM Operator",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (!isImeVisible) {
                        Text(
                            text = "Tap a SIM below",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                LazyRow(
                    state = operatorRowState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("operator_selector_grid"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(end = 4.dp)
                ) {
                    itemsIndexed(operators, key = { _, op -> op.id }) { _, operator ->
                        OperatorGridTile(
                            operator = operator,
                            isSelected = selectedOperator == operator,
                            isGlass = isGlass,
                            onClick = {
                                selectedOperator = operator
                                vm.clearCirkleFeedback()
                                vm.clearMyBlFeedback()
                                vm.clearTeletalkFeedback()
                                vm.clearGpFeedback()
                                vm.clearRobiFeedback()
                            }
                        )
                    }
                }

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
                                    safeOnBack()
                                }
                            },
                            onSaveSession = { msisdn, token, cookie, json, baseUrl ->
                                vm.saveCirkleSession(msisdn, token, cookie, json, baseUrl) {
                                    safeOnBack()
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
                            onLoginWithOtp = { msisdn, otp ->
                                vm.loginMyBlWithOtp(msisdn, otp) {
                                    safeOnBack()
                                }
                            },
                            onLoginWithPassword = { msisdn, pwd ->
                                vm.loginMyBlWithPassword(msisdn, pwd) {
                                    safeOnBack()
                                }
                            },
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
                                    safeOnBack()
                                }
                            }
                        )
                    }

                    SimOperatorOption.GRAMEENPHONE -> {
                        GpUnavailableCard(isGlass = isGlass)
                    }

                    SimOperatorOption.ROBI -> {
                        RobiUnavailableCard(isGlass = isGlass)
                    }
                }

                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun OperatorGridTile(
    operator: SimOperatorOption,
    isSelected: Boolean,
    isGlass: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    val borderColor = if (isSelected) {
        operator.brandColor
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    }

    Surface(
        shape = shape,
        color = when {
            isGlass -> Color.Transparent
            isSelected -> operator.brandColor.copy(alpha = 0.10f)
            else -> MaterialTheme.colorScheme.surface
        },
        tonalElevation = if (isGlass) 0.dp else if (isSelected) 2.dp else 1.dp,
        modifier = Modifier
            .width(114.dp)
            .heightIn(min = 78.dp)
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
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(operator.brandColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.SimCard,
                        contentDescription = operator.displayName,
                        tint = operator.brandColor,
                        modifier = Modifier.size(15.dp)
                    )
                }

                when {
                    isSelected && operator.isSupportedNow -> {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Selected",
                            tint = operator.brandColor,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    !operator.isSupportedNow -> {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = "Unavailable",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 9.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }
                    else -> {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(operator.brandColor.copy(alpha = 0.55f))
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = operator.displayName,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = operator.shortSubtitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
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
    val focusManager = LocalFocusManager.current
    val coroutineScope = rememberCoroutineScope()
    val msisdnSubmitBringIntoView = remember { BringIntoViewRequester() }
    val otpBringIntoView = remember { BringIntoViewRequester() }
    val passwordBringIntoView = remember { BringIntoViewRequester() }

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
                placeholder = { Text("01XXXXXXXXX or +8801XXXXXXXXX") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.PhoneAndroid,
                        contentDescription = null,
                        tint = blColor
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Phone,
                    imeAction = if (method == MyBlLoginMethod.PASSWORD) ImeAction.Next else ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        focusManager.clearFocus()
                        if (method == MyBlLoginMethod.OTP && otpSentToMsisdn == null && !isSendingOtp && !isLoading && msisdn.isNotBlank()) {
                            onSendOtp(msisdn)
                        }
                    }
                ),
                enabled = !isLoading && !isSendingOtp && (method != MyBlLoginMethod.OTP || otpSentToMsisdn == null),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusEvent { state ->
                        if (state.isFocused) {
                            coroutineScope.launch { msisdnSubmitBringIntoView.bringIntoView() }
                        }
                    }
                    .testTag("mybl_msisdn_input")
            )

            when (method) {
                MyBlLoginMethod.OTP -> {
                    AnimatedVisibility(visible = otpSentToMsisdn != null) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.bringIntoViewRequester(otpBringIntoView)
                        ) {
                            OutlinedTextField(
                                value = otpCode,
                                onValueChange = { otpCode = it.filter { ch -> ch.isDigit() }.take(8) },
                                label = { Text("OTP Code") },
                                placeholder = { Text("Enter SMS verification code") },
                                leadingIcon = { Icon(Icons.Default.Key, contentDescription = null) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Number,
                                    imeAction = ImeAction.Done
                                ),
                                keyboardActions = KeyboardActions(
                                    onDone = {
                                        focusManager.clearFocus()
                                        if (!isLoading && otpCode.trim().length >= 4) {
                                            onLoginWithOtp(msisdn, otpCode)
                                        }
                                    }
                                ),
                                enabled = !isLoading,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onFocusEvent { state ->
                                        if (state.isFocused) {
                                            coroutineScope.launch { otpBringIntoView.bringIntoView() }
                                        }
                                    }
                                    .testTag("mybl_otp_input")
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
                                    enabled = !isLoading && !isSendingOtp,
                                    outlined = true,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("mybl_resend_otp_button")
                                ) {
                                    Text("Change")
                                }
                                GlassAdaptiveButton(
                                    onClick = { onLoginWithOtp(msisdn, otpCode) },
                                    enabled = !isLoading && otpCode.trim().length >= 4,
                                    accentColor = blColor,
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .testTag("mybl_verify_otp_button")
                                ) {
                                    if (isLoading) {
                                        CircularProgressIndicator(
                                            color = glassColoredButtonContentColor(blColor),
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
                        GlassAdaptiveButton(
                            onClick = { onSendOtp(msisdn) },
                            enabled = !isSendingOtp && !isLoading && msisdn.isNotBlank(),
                            accentColor = blColor,
                            modifier = Modifier
                                .fillMaxWidth()
                                .bringIntoViewRequester(msisdnSubmitBringIntoView)
                                .minimumInteractiveComponentSize()
                                .testTag("mybl_send_otp_button")
                        ) {
                            if (isSendingOtp) {
                                CircularProgressIndicator(
                                    color = glassColoredButtonContentColor(blColor),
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
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.bringIntoViewRequester(passwordBringIntoView)
                    ) {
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
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    focusManager.clearFocus()
                                    if (!isLoading && msisdn.isNotBlank() && password.isNotBlank()) {
                                        onLoginWithPassword(msisdn, password)
                                    }
                                }
                            ),
                            enabled = !isLoading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusEvent { state ->
                                    if (state.isFocused) {
                                        coroutineScope.launch { passwordBringIntoView.bringIntoView() }
                                    }
                                }
                                .testTag("mybl_password_input")
                        )

                        GlassAdaptiveButton(
                            onClick = { onLoginWithPassword(msisdn, password) },
                            enabled = !isLoading && msisdn.isNotBlank() && password.isNotBlank(),
                            accentColor = blColor,
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("mybl_password_login_button")
                        ) {
                            if (isLoading) {
                                CircularProgressIndicator(
                                    color = glassColoredButtonContentColor(blColor),
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text("Sign In to MyBL")
                        }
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
private fun RobiUnavailableCard(isGlass: Boolean) {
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
            .testTag("robi_unavailable_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(RobiAccent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.SimCard,
                        contentDescription = "Robi",
                        tint = RobiAccent,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Robi Balance Unavailable",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Temporarily disabled",
                        style = MaterialTheme.typography.labelMedium,
                        color = RobiAccent
                    )
                }
            }
            Text(
                text = "Robi balance sync is currently unavailable because OTP verification is not working. It will be enabled again in a future update.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun GpUnavailableCard(isGlass: Boolean) {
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
            .testTag("gp_unavailable_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(GpAccent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.SimCard,
                        contentDescription = "Grameenphone",
                        tint = GpAccent,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Grameenphone Balance Unavailable",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Temporarily disabled",
                        style = MaterialTheme.typography.labelMedium,
                        color = GpAccent
                    )
                }
            }
            Text(
                text = "Grameenphone balance sync is currently unavailable. It will be enabled again in a future update.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
