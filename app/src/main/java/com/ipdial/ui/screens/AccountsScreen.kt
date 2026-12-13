package com.ipdial.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll

import com.ipdial.data.model.RegStatus
import com.ipdial.data.model.SipAccount
import com.ipdial.data.model.Transport
import com.ipdial.ui.components.ConfirmDeleteDialog
import com.ipdial.ui.components.IPDialTopBar
import com.ipdial.ui.components.RegStatusIndicator
import com.ipdial.ui.SipViewModel
import com.ipdial.ui.theme.ConfigureGlassSheetWindow
import com.ipdial.ui.theme.GlassAdaptiveButton
import com.ipdial.ui.theme.GlassDropdownMenu
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
import com.ipdial.ui.theme.glass
import com.ipdial.ui.theme.glassMenuContainerColor
import com.ipdial.ui.theme.glassMenuScrimColor
import androidx.compose.ui.platform.LocalUriHandler

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsScreen(
    vm: SipViewModel,
    onBack: () -> Unit = {},
    onOpenDrawer: (() -> Unit)? = null
) {
    val accounts by vm.accounts.collectAsState()
    val defaultDomain by vm.defaultDomain.collectAsState()
    var editingAccount by remember { mutableStateOf<SipAccount?>(null) }
    var showEditSheet by remember { mutableStateOf(false) }
    var accountPendingDelete by remember { mutableStateOf<SipAccount?>(null) }
    val context = LocalContext.current

    Scaffold(
        topBar = {
            IPDialTopBar(accounts = accounts, vm = vm, title = "SIP Accounts", onBack = onBack)
        },
        bottomBar = {},
        floatingActionButton = {}
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding)
        ) {
            item {
                GlassAdaptiveButton(
                    onClick = {
                        editingAccount = null
                        showEditSheet = true
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Icon(Icons.Default.Add, null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Add Account")
                }
            }

            // ── Donation ──────────────────────────────────────────────────
            item {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    TelegramSupportCard()
                }
            }

            items(accounts, key = { it.id }) { account ->
                AccountSettingsRow(
                    account = account,
                    vm = vm,
                    onEdit = { editingAccount = account; showEditSheet = true },
                    onDelete = { accountPendingDelete = account },
                    onSetDefault = { vm.setDefaultAccount(account.id) },
                    onToggleEnabled = { vm.saveAccount(account.copy(isEnabled = !account.isEnabled)) }
                )
            }

            item {
                com.ipdial.ui.components.SupportKoriBanner(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
            }
        }

        if (showEditSheet) {
            AccountEditSheet(
                vm = vm,
                existing = editingAccount,
                defaultDomain = defaultDomain,
                onSave = { account, forceRetry ->
                    vm.saveAccount(account, forceRetry = forceRetry)
                    // Sheet stays open: it observes live registration status and
                    // dismisses itself once the account registers successfully.
                },
                onDismiss = { showEditSheet = false }
            )
        }

        accountPendingDelete?.let { account ->
            ConfirmDeleteDialog(
                title = "Delete SIP Account?",
                message = "Remove ${account.displayName} (${account.username}@${account.domain})? You will need to enter its credentials again to reconnect.",
                confirmLabel = "Delete Account",
                confirmTestTag = "confirm_delete_account_button",
                dismissTestTag = "cancel_delete_account_button",
                onConfirm = {
                    vm.deleteAccount(account.id)
                    accountPendingDelete = null
                },
                onDismiss = { accountPendingDelete = null }
            )
        }
    }
}

@Composable
fun AccountSettingsRow(
    account: SipAccount,
    vm: SipViewModel,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onSetDefault: () -> Unit,
    onToggleEnabled: () -> Unit
) {
    var showMenu by remember { mutableStateOf(false) }
    val isGlass = LocalGlassMode.current != GlassMode.None
    val cardShape = RoundedCornerShape(14.dp)

    Surface(
        shape = if (isGlass) cardShape else RoundedCornerShape(0.dp),
        color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isGlass) {
                    Modifier
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .glass(cardShape)
                } else Modifier
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickableWithRipple { onEdit() }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RegStatusIndicator(accounts = listOf(account), vm = vm, showAccountInfo = account)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        account.displayName,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = if (account.isEnabled) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.outline
                    )
                    if (account.isDefault) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "●",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Text(
                    "${account.username}@${account.domain}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (account.regStatusText.isNotBlank()) {
                    Text(
                        account.regStatusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (account.regStatus == RegStatus.ERROR) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (account.regStatus == RegStatus.ERROR) {
                        registrationTroubleshootingHint(account.regStatusText)?.let { hint ->
                            Text(
                                text = hint,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                    }
                }
            }

            if (account.isEnabled && account.regStatus != RegStatus.REGISTERED) {
                IconButton(
                    onClick = { vm.retryRegistration(account) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Retry registration",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Switch(
                checked = account.isEnabled,
                onCheckedChange = { onToggleEnabled() },
                modifier = Modifier.minimumInteractiveComponentSize()
            )

            Box {
                IconButton(
                    onClick = { showMenu = true },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Account options")
                }
                GlassDropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("Edit") },
                        onClick = { showMenu = false; onEdit() }
                    )
                    if (account.isEnabled && account.regStatus != RegStatus.REGISTERED) {
                        DropdownMenuItem(
                            text = { Text("Retry registration") },
                            onClick = { showMenu = false; vm.retryRegistration(account) }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Set as default") },
                        onClick = { showMenu = false; onSetDefault() }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                        onClick = { showMenu = false; onDelete() }
                    )
                }
            }
        }
        if (!isGlass) {
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                modifier = Modifier.padding(start = 40.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountEditSheet(
    vm: SipViewModel,
    existing: SipAccount?,
    defaultDomain: String,
    onSave: (SipAccount, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var label        by remember { mutableStateOf(existing?.label ?: "") }
    var username     by remember { mutableStateOf(existing?.username ?: "") }
    var authUsername by remember { mutableStateOf(existing?.authUsername ?: "") }
    var password     by remember { mutableStateOf(existing?.password ?: "") }
    var domain    by remember { mutableStateOf(existing?.domain ?: "") }
    var proxy      by remember { mutableStateOf(existing?.proxy ?: "") }
    var port       by remember { mutableStateOf(existing?.port?.toString() ?: "") }
    var balanceUrl by remember { mutableStateOf(existing?.balanceUrl ?: "") }
    var transport  by remember { mutableStateOf(existing?.transport ?: Transport.UDP) }
    var userManuallySelectedTransport by remember { mutableStateOf(existing != null) }
    var showPass  by remember { mutableStateOf(false) }

    // Inline validation error states
    var usernameError by remember { mutableStateOf(false) }
    var passwordError by remember { mutableStateOf(false) }
    var domainError  by remember { mutableStateOf(false) }

    // Save/registration feedback
    var isSaving by remember { mutableStateOf(false) }
    var regStatusText by remember { mutableStateOf<String?>(null) }
    var regStatusError by remember { mutableStateOf(false) }
    var savedAccountId by remember { mutableStateOf<String?>(null) }
    var lastObservedStatus by remember { mutableStateOf<RegStatus?>(null) }
    var sawRegisteringTransition by remember { mutableStateOf(false) }
    var regAttemptCounter by remember { mutableStateOf(0) }
    var initialErrorSnapshot by remember { mutableStateOf<String?>(null) }

    val keyboard = LocalSoftwareKeyboardController.current

    // Observe live registration status so the sheet can show progress and auto-close
    // once the account actually registers (or show the error and let the user fix it).
    val allAccounts by vm.accounts.collectAsState()
    LaunchedEffect(savedAccountId, regAttemptCounter, allAccounts) {
        val id = savedAccountId ?: return@LaunchedEffect
        val live = allAccounts.firstOrNull { it.id == id } ?: return@LaunchedEffect
        when (live.regStatus) {
            RegStatus.REGISTERED -> {
                isSaving = false
                regStatusText = "Registered (200 OK)"
                regStatusError = false
                savedAccountId = null
                onDismiss()
            }
            RegStatus.REGISTERING -> {
                sawRegisteringTransition = true
                regStatusText = "Registering..."
                regStatusError = false
            }
            RegStatus.ERROR -> {
                if (sawRegisteringTransition ||
                    lastObservedStatus != RegStatus.ERROR ||
                    live.regStatusText != initialErrorSnapshot
                ) {
                    isSaving = false
                    regStatusText = live.regStatusText.ifBlank {
                        "Registration failed — check username/password"
                    }
                    regStatusError = true
                    savedAccountId = null
                }
            }
            else -> {}
        }
        lastObservedStatus = live.regStatus
    }

    // Reconcile immediate persistent errors (e.g., offline -> still offline, or missing mic -> still missing mic)
    // and guard against any missing service callback so the Register button never hangs permanently.
    LaunchedEffect(savedAccountId, regAttemptCounter) {
        val id = savedAccountId ?: return@LaunchedEffect
        kotlinx.coroutines.delay(800L)
        if (isSaving && savedAccountId == id) {
            val live = vm.accounts.value.firstOrNull { it.id == id }
            if (live != null && live.regStatus == RegStatus.ERROR && !sawRegisteringTransition) {
                isSaving = false
                regStatusText = live.regStatusText.ifBlank {
                    "Registration failed — check username/password"
                }
                regStatusError = true
                savedAccountId = null
                return@LaunchedEffect
            }
        }
        kotlinx.coroutines.delay(49_200L)
        if (isSaving && savedAccountId == id) {
            isSaving = false
            val live = vm.accounts.value.firstOrNull { it.id == id }
            if (live?.regStatus == RegStatus.REGISTERED) {
                regStatusText = "Registered (200 OK)"
                regStatusError = false
                savedAccountId = null
                onDismiss()
            } else {
                regStatusText = live?.regStatusText?.takeIf { it.isNotBlank() && it != "Registering..." }
                    ?: "Registration timed out — check network and server settings"
                regStatusError = true
                savedAccountId = null
            }
        }
    }

    val savedLabels by vm.repo.savedLabels.collectAsState(initial = emptyList<String>())
    val savedHosts by vm.repo.savedHosts.collectAsState(initial = emptyList<String>())
    val suggestedLabels = listOf("iCallBD", "BanglaCall", "KS Network").plus(savedLabels).distinct()
    val suggestedHosts = listOf("103.129.202.202", "103.170.231.10", "sip.amarip.net", "110.76.128.122").plus(savedHosts).distinct()

    // Auto-detect transport based on domain, proxy, and port unless user manually changed it
    // Note: on edit (existing != null) we leave the account's stored transport untouched —
    // auto-detect only kicks in for newly typed values after the user edits them.
    LaunchedEffect(domain, proxy, port) {
        if (!userManuallySelectedTransport && existing == null) {
            val isSips = domain.startsWith("sips:", ignoreCase = true) || proxy.startsWith("sips:", ignoreCase = true) || domain.contains("transport=tls", ignoreCase = true) || proxy.contains("transport=tls", ignoreCase = true)
            val isTcp = domain.contains("transport=tcp", ignoreCase = true) || proxy.contains("transport=tcp", ignoreCase = true)
            val parsedPort = port.toIntOrNull()
            
            transport = when {
                isSips || parsedPort == 5061 -> Transport.TLS
                isTcp -> Transport.TCP
                else -> Transport.UDP
            }
        }
    }

    val glassMode = LocalGlassMode.current
    val isGlass = glassMode != GlassMode.None
    val sheetBgColor = glassMenuContainerColor(glassMode, MaterialTheme.colorScheme.surface)
    val sheetScrimColor = glassMenuScrimColor(glassMode, BottomSheetDefaults.ScrimColor)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        dragHandle = { BottomSheetDefaults.DragHandle() },
        containerColor = sheetBgColor,
        scrimColor = sheetScrimColor,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        ConfigureGlassSheetWindow(
            isLightBackground = sheetBgColor.luminance() > 0.5f,
            enableGlassBlur = isGlass
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (existing == null) "Add SIP Account" else "Edit Account",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(bottom = 4.dp)
            )

            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                label = { Text("Display Name (e.g. Work, Home)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            SuggestionChips(suggestions = suggestedLabels, current = label) { label = it }
            OutlinedTextField(
                value = username, onValueChange = { username = it; if (it.isNotBlank()) usernameError = false },
                label = { Text("SIP Username *") },
                singleLine = true,
                isError = usernameError,
                supportingText = if (usernameError) {
                    { Text("Username is required") }
                } else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = authUsername,
                onValueChange = { authUsername = it },
                label = { Text("Auth Username / ID (optional)") },
                placeholder = { Text("Leave blank to use SIP Username") },
                supportingText = { Text("Optional digest auth ID if different from username") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = password, onValueChange = { password = it; if (it.isNotBlank()) passwordError = false },
                label = { Text("Password *") },
                singleLine = true,
                isError = passwordError,
                supportingText = if (passwordError) {
                    { Text("Password is required") }
                } else null,
                visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showPass = !showPass }) {
                        Icon(if (showPass) Icons.Default.VisibilityOff else Icons.Default.Visibility, null)
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = domain,
                onValueChange = { domain = it; if (it.isNotBlank()) domainError = false },
                label = { Text("SIP Domain / Server *") },
                singleLine = true,
                isError = domainError,
                supportingText = if (domainError) {
                    { Text("Domain is required") }
                } else null,
                modifier = Modifier.fillMaxWidth()
            )
            SuggestionChips(suggestions = suggestedHosts, current = domain) { domain = it }

            OutlinedTextField(
                value = proxy, onValueChange = { proxy = it },
                label = { Text("Outbound Proxy (optional)") },
                singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = port, onValueChange = { port = it.filter(Char::isDigit) },
                label = { Text("Port (optional)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = balanceUrl,
                onValueChange = { balanceUrl = it },
                label = { Text("Balance URL Template (optional)") },
                placeholder = { Text("https://.../balance?user=USERNAME&md5=MD5CHECKSUM") },
                supportingText = {
                    Text("Optional HTTPS balance URL; supports USERNAME, PASSWORD, AUTHUSER, DOMAIN, MD5CHECKSUM")
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("account_balance_url_input")
            )

            Column {
                Text(
                    text = "Transport",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Transport.entries.forEach { tp ->
                        FilterChip(
                            selected = transport == tp,
                            onClick = {
                                userManuallySelectedTransport = true
                                transport = tp
                            },
                            label = { Text(tp.name) }
                        )
                    }
                }
            }

            // Audio quality is configured globally in Settings (Call Audio Quality).
            // NAT traversal / TURN is ALSO configured globally (Settings → Network),
            // so there is nothing per-account here beyond the SIP transport above.

            Spacer(Modifier.height(8.dp))

            if (regStatusText != null) {
                Text(
                    text = regStatusText ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (regStatusError) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                )
                if (regStatusError) {
                    registrationTroubleshootingHint(regStatusText ?: "")?.let { hint ->
                        Text(
                            text = hint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassAdaptiveButton(
                    onClick = { keyboard?.hide(); onDismiss() },
                    outlined = true,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Cancel")
                }
                GlassAdaptiveButton(
                    onClick = {
                        keyboard?.hide()
                        val trimmedUser = username.trim()
                        val trimmedAuthUser = authUsername.trim().ifBlank { null }
                        val trimmedPass = password.trim()
                        val trimmedDomain = domain.trim()
                        usernameError = trimmedUser.isBlank()
                        passwordError = trimmedPass.isBlank()
                        domainError = trimmedDomain.isBlank()
                        if (usernameError || passwordError || domainError) return@GlassAdaptiveButton

                        val currentAccounts = vm.accounts.value
                        val isFirstAccount = existing == null && currentAccounts.isEmpty()
                        val regAccount = (existing ?: SipAccount()).copy(
                            label = label.trim(),
                            username = trimmedUser,
                            authUsername = trimmedAuthUser,
                            password = trimmedPass,
                            domain = trimmedDomain,
                            proxy = proxy.trim(),
                            port = port.trim().toIntOrNull(),
                            balanceUrl = balanceUrl.trim(),
                            transport = transport,
                            isEnabled = true,
                            isDefault = if (isFirstAccount || (existing == null && currentAccounts.none { it.isDefault })) true else (existing?.isDefault ?: false),
                            codec = existing?.codec,
                            enabledCodecs = existing?.enabledCodecs ?: com.ipdial.data.model.DEFAULT_ENABLED_CODECS
                        )
                        val credentialsChanged = existing == null ||
                            !existing.isEnabled ||
                            existing.username != regAccount.username ||
                            (existing.authUsername ?: "") != (regAccount.authUsername ?: "") ||
                            existing.password != regAccount.password ||
                            existing.domain != regAccount.domain ||
                            existing.proxy != regAccount.proxy ||
                            existing.port != regAccount.port ||
                            existing.transport != regAccount.transport
                        val registrationChanged = credentialsChanged ||
                            existing?.regStatus != RegStatus.REGISTERED

                        val forceRetry = !credentialsChanged && registrationChanged
                        onSave(regAccount, forceRetry)
                        if (!registrationChanged) {
                            onDismiss()
                        } else {
                            isSaving = true
                            regStatusText = "Registering..."
                            regStatusError = false
                            sawRegisteringTransition = false
                            lastObservedStatus = existing?.regStatus
                            initialErrorSnapshot = if (existing?.regStatus == RegStatus.ERROR) existing.regStatusText else null
                            savedAccountId = regAccount.id
                            regAttemptCounter++
                        }
                    },
                    enabled = !isSaving,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (isSaving) "Saving…" else "Register")
                }
            }
        }
    }
}

@Composable
private fun SuggestionChips(
    suggestions: List<String>,
    current: String,
    onPick: (String) -> Unit
) {
    val filtered = suggestions.filter {
        it.equals(current, ignoreCase = true).not() &&
        (current.isEmpty() || it.contains(current, ignoreCase = true))
    }
    if (filtered.isEmpty()) return
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        filtered.forEach { suggestion ->
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.clickableWithRipple { onPick(suggestion) }
            ) {
                Text(
                    text = suggestion,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

private fun registrationTroubleshootingHint(statusText: String): String? = when {
    statusText.contains("403") || statusText.contains("Ip not allowed", ignoreCase = true) ->
        "Provider rejected this IP or device. Check IP whitelisting in your provider portal or ask support to allow your IP."
    statusText.contains("401") ->
        "Authentication failed — double-check your SIP username, Auth ID, password, and domain."
    statusText.contains("503") ||
        statusText.contains("502") ||
        statusText.contains("504") ||
        statusText.contains("408") ||
        statusText.contains("Offline", ignoreCase = true) ||
        statusText.contains("network", ignoreCase = true) ||
        statusText.contains("timeout", ignoreCase = true) ||
        statusText.contains("unavailable", ignoreCase = true) ||
        statusText.contains("unreachable", ignoreCase = true) ||
        statusText.contains("dns", ignoreCase = true) ||
        statusText.contains("refused", ignoreCase = true) ->
        "Server unreachable — check your internet connection, server host/port, or wait for the server to recover."
    else -> null
}
