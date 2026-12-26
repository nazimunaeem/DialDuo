package com.ipdial.ui.screens.messages

import android.content.Intent
import android.net.Uri
import android.telephony.SmsManager
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.MarkEmailUnread
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ipdial.data.sms.ScheduledSmsManager
import com.ipdial.data.sms.SmsAddressMatcher
import com.ipdial.data.sms.SmsMessage
import com.ipdial.data.sms.SmsRepository
import com.ipdial.data.sms.SmsScheduleHelper
import com.ipdial.data.sms.SmsSegmentsCalculator
import com.ipdial.data.sms.SmsSendResult
import com.ipdial.data.sms.SmsTrueNameHelper
import com.ipdial.data.truename.TrueNameRepository
import com.ipdial.data.truename.TrueNameUtils
import com.ipdial.service.CallerNameResolver
import com.ipdial.service.sim.SimLine
import com.ipdial.service.sms.DefaultSmsHelper
import com.ipdial.ui.SipViewModel
import com.ipdial.ui.components.CallerNameWithTrueNameFlag
import com.ipdial.ui.components.ConfirmDeleteDialog
import com.ipdial.ui.components.ContactAvatar
import com.ipdial.ui.components.TrueNameSpamBadge
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val quickReplies = listOf("Ok", "On my way", "Call you later", "Thanks!")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessageThreadScreen(
    vm: SipViewModel,
    initialThreadId: Long,
    address: String,
    initialDisplayName: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val contacts by vm.contacts.collectAsState()
    val callLog by vm.callLog.collectAsState()
    val simLines by vm.simLines.collectAsState()
    val allScheduledSms by ScheduledSmsManager.scheduledFlow(context).collectAsState()
    val trueNameCacheIndex by vm.trueNameCacheIndex.collectAsState()
    val trueNameSession by vm.trueNameSession.collectAsState()
    val refreshTrigger by SmsRepository.refreshTrigger.collectAsState()
    val isDefaultSms = remember(refreshTrigger) { DefaultSmsHelper.isDefaultSmsApp(context) }
    val threadScheduledSms = remember(allScheduledSms, address) {
        SmsScheduleHelper.filterForAddress(allScheduledSms, address)
    }
    val glassMode = LocalGlassMode.current
    val isDark = isSmsDarkTheme()

    var threadId by remember(initialThreadId, address) { mutableLongStateOf(initialThreadId) }
    var messages by remember { mutableStateOf<List<SmsMessage>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var isSending by remember { mutableStateOf(false) }

    val draftKey = remember(address) { "draft_${address.trim()}" }
    var draftText by remember(draftKey) { mutableStateOf(SmsRepository.loadDraft(context, draftKey)) }

    var selectedSim by remember(simLines) {
        val defaultSmsSubId = runCatching { SmsManager.getDefaultSmsSubscriptionId() }.getOrDefault(-1)
        mutableStateOf(
            simLines.firstOrNull { it.subscriptionId == defaultSmsSubId }
                ?: simLines.firstOrNull()
        )
    }
    var initializedSimFromThread by remember(initialThreadId) { mutableStateOf(false) }

    var showSimPicker by remember { mutableStateOf(false) }
    var showAttachMenu by remember { mutableStateOf(false) }
    var activeAttachOption by remember { mutableStateOf<SmsAttachOption?>(null) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showThreadSearch by remember { mutableStateOf(false) }
    var threadSearchQuery by remember { mutableStateOf("") }
    var showDeleteThreadConfirm by remember { mutableStateOf(false) }
    var messagePendingDelete by remember { mutableStateOf<SmsMessage?>(null) }
    var isLookingUpTrueName by remember { mutableStateOf(false) }

    val matchedContact = remember(contacts, address) {
        contacts.firstOrNull { c ->
            c.numbers.any { SmsAddressMatcher.matches(it, address) }
        }
    }
    val isEligibleForTrueName = remember(matchedContact, address) {
        matchedContact == null && SmsTrueNameHelper.isEligibleSender(address)
    }
    val cachedTrueName = remember(isEligibleForTrueName, trueNameCacheIndex, trueNameSession.countryIso, address) {
        if (isEligibleForTrueName && trueNameCacheIndex.isNotEmpty()) {
            TrueNameUtils.lookupCandidateKeys(address, trueNameSession.countryIso)
                .firstNotNullOfOrNull { key -> trueNameCacheIndex[key] }
        } else {
            null
        }
    }
    val isTrueName = remember(cachedTrueName, address) {
        cachedTrueName != null &&
            cachedTrueName.callerName.isNotBlank() &&
            !CallerNameResolver.isPhoneLikeLabel(cachedTrueName.callerName, address)
    }
    val isTrueNameSpam = remember(isTrueName, cachedTrueName) {
        isTrueName && cachedTrueName != null &&
            SmsTrueNameHelper.isSpamEntry(cachedTrueName.isSpam, cachedTrueName.spamScore)
    }
    val displayName = remember(matchedContact, isTrueName, cachedTrueName, address, initialDisplayName) {
        when {
            !matchedContact?.name.isNullOrBlank() -> matchedContact!!.name
            isTrueName && !cachedTrueName?.callerName.isNullOrBlank() -> cachedTrueName!!.callerName
            else -> initialDisplayName.ifBlank { address }
        }
    }
    val avatarPhotoUri = remember(matchedContact, isTrueName, cachedTrueName) {
        when {
            matchedContact?.photoUri != null -> matchedContact.photoUri
            isTrueName && !cachedTrueName?.imageUrl.isNullOrBlank() -> Uri.parse(cachedTrueName!!.imageUrl)
            else -> null
        }
    }
    val headerSubtitle = remember(displayName, address, isTrueName, cachedTrueName) {
        val loc = if (isTrueName) cachedTrueName?.address?.trim().orEmpty() else ""
        when {
            displayName != address && loc.isNotEmpty() -> "$address · $loc"
            displayName != address -> address
            loc.isNotEmpty() -> loc
            else -> ""
        }
    }
    val isAlphanumericSender = remember(address) { address.any(Char::isLetter) }
    val segmentInfo = remember(draftText) { SmsSegmentsCalculator.calculate(draftText) }
    val listState = rememberLazyListState()

    // Save draft automatically on exit
    DisposableEffect(draftKey) {
        onDispose {
            SmsRepository.saveDraft(context, draftKey, draftText)
        }
    }

    LaunchedEffect(Unit) {
        vm.refreshSimAccounts()
    }

    // Automatically resolve TrueName when opening a thread from an unknown phone number.
    LaunchedEffect(address, isEligibleForTrueName, trueNameSession.isLoggedIn, trueNameSession.autoLookupEnabled) {
        if (isEligibleForTrueName &&
            cachedTrueName == null &&
            trueNameSession.isLoggedIn &&
            trueNameSession.autoLookupEnabled
        ) {
            vm.prefetchTrueNamesForHistory(listOf(address))
        }
    }

    fun triggerManualTrueNameLookup() {
        if (isLookingUpTrueName || !isEligibleForTrueName) return
        isLookingUpTrueName = true
        vm.lookupTrueNameForHandle(address, forceRefresh = isTrueName) { result ->
            isLookingUpTrueName = false
            val msg = when (result) {
                is TrueNameRepository.TrueNameLookupResult.Success -> {
                    if (result.entry.callerName.isNotBlank()) "TrueName: ${result.entry.callerName}"
                    else "TrueName entry updated"
                }
                is TrueNameRepository.TrueNameLookupResult.NotFound -> result.message.ifBlank { "No TrueName match found" }
                is TrueNameRepository.TrueNameLookupResult.Error -> result.message.ifBlank { "TrueName lookup failed" }
            }
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(threadId, address, refreshTrigger) {
        if (threadId < 0L && address.isNotBlank()) {
            threadId = SmsRepository.findThreadIdForAddress(context, address)
        }
        if (threadId >= 0L) {
            val loaded = SmsRepository.loadMessages(context, threadId)
            messages = loaded
            if (!initializedSimFromThread && loaded.isNotEmpty() && simLines.isNotEmpty()) {
                val lastSubId = loaded.lastOrNull { it.subscriptionId >= 0 }?.subscriptionId ?: -1
                simLines.firstOrNull { it.subscriptionId == lastSubId }?.let {
                    selectedSim = it
                    initializedSimFromThread = true
                }
            }
            if (loaded.any { !it.read && it.isIncoming } && DefaultSmsHelper.isDefaultSmsApp(context)) {
                withContext(Dispatchers.IO) {
                    SmsRepository.markThreadRead(context, threadId, true)
                }
            }
        }
        isLoading = false
    }

    val visibleMessages = remember(messages, threadSearchQuery) {
        val q = threadSearchQuery.trim().lowercase()
        if (q.isEmpty()) messages
        else messages.filter { it.body.lowercase().contains(q) }
    }

    LaunchedEffect(visibleMessages.size) {
        if (visibleMessages.isNotEmpty() && threadSearchQuery.isBlank()) {
            listState.animateScrollToItem(visibleMessages.lastIndex)
        }
    }

    val latestOtpInThread = remember(messages) {
        messages.asReversed().firstOrNull { it.isIncoming && !it.otpCode.isNullOrBlank() }?.otpCode
    }

    fun sendCurrentDraft() {
        val textToSend = draftText.trim()
        if (textToSend.isEmpty() || isSending) return
        val subId = selectedSim?.subscriptionId ?: -1
        isSending = true
        scope.launch {
            val result = SmsRepository.sendSms(
                context = context,
                address = address,
                body = textToSend,
                subscriptionId = subId
            )
            isSending = false
            when (result) {
                is SmsSendResult.Sent -> {
                    draftText = ""
                    SmsRepository.saveDraft(context, draftKey, "")
                    if (result.threadId >= 0L && threadId != result.threadId) {
                        threadId = result.threadId
                    }
                    if (!isDefaultSms) {
                        Toast.makeText(context, "SMS sent via ${selectedSim?.label ?: "SIM"}", Toast.LENGTH_SHORT).show()
                    }
                    SmsRepository.notifyChanged()
                }
                is SmsSendResult.Failed -> {
                    Toast.makeText(context, result.reason, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun appendToDraft(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        draftText = if (draftText.isBlank()) clean else "${draftText.trimEnd()}\n\n$clean"
    }

    if (showSimPicker) {
        SimSelectorBottomSheet(
            simLines = simLines,
            selectedSimId = selectedSim?.id,
            onSelect = { selectedSim = it },
            onDismiss = { showSimPicker = false }
        )
    }

    if (showAttachMenu) {
        SmsAttachMenuSheet(
            onSelect = { option -> activeAttachOption = option },
            onPasteClipboard = { text -> appendToDraft(text) },
            onDismiss = { showAttachMenu = false }
        )
    }

    when (activeAttachOption) {
        SmsAttachOption.CONTACT -> ContactAsTextPickerSheet(
            contacts = contacts,
            onContactFormatted = { formatted -> appendToDraft(formatted) },
            onDismiss = { activeAttachOption = null }
        )
        SmsAttachOption.LOCATION -> LocationInsertSheet(
            onInsertText = { text -> appendToDraft(text) },
            onDismiss = { activeAttachOption = null }
        )
        SmsAttachOption.SCHEDULE -> ScheduleMessageSheet(
            recipientLabel = displayName,
            initialText = draftText,
            selectedSim = selectedSim,
            onSchedule = { messageBody, scheduledAtMs ->
                val subId = selectedSim?.subscriptionId ?: -1
                ScheduledSmsManager.schedule(
                    context = context,
                    address = address,
                    displayName = displayName,
                    body = messageBody,
                    subscriptionId = subId,
                    scheduledAtMs = scheduledAtMs
                )
                if (draftText.trim() == messageBody.trim()) {
                    draftText = ""
                    SmsRepository.saveDraft(context, draftKey, "")
                }
                Toast.makeText(
                    context,
                    "Scheduled for ${SmsScheduleHelper.formatScheduledShort(scheduledAtMs)}",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onDismiss = { activeAttachOption = null }
        )
        SmsAttachOption.DATE_TIME -> DateTimeInsertSheet(
            onInsertText = { text -> appendToDraft(text) },
            onDismiss = { activeAttachOption = null }
        )
        SmsAttachOption.MEETING -> MeetingInsertSheet(
            onInsertText = { text -> appendToDraft(text) },
            onDismiss = { activeAttachOption = null }
        )
        SmsAttachOption.RECENT_CALL -> RecentCallAsTextPickerSheet(
            callLog = callLog,
            onInsertText = { text -> appendToDraft(text) },
            onDismiss = { activeAttachOption = null }
        )
        SmsAttachOption.MY_NUMBER -> MyNumberInsertSheet(
            simLines = simLines,
            selectedSim = selectedSim,
            onInsertText = { text -> appendToDraft(text) },
            onDismiss = { activeAttachOption = null }
        )
        SmsAttachOption.TEMPLATES -> SmsTemplatesSheet(
            onInsertText = { text -> appendToDraft(text) },
            onDismiss = { activeAttachOption = null }
        )
        SmsAttachOption.CLIPBOARD, null -> Unit
    }

    if (showDeleteThreadConfirm) {
        ConfirmDeleteDialog(
            title = "Delete conversation?",
            message = "Delete all messages with $displayName?",
            confirmLabel = "Delete",
            onConfirm = {
                showDeleteThreadConfirm = false
                scope.launch(Dispatchers.IO) {
                    val ok = SmsRepository.deleteThread(context, threadId)
                    withContext(Dispatchers.Main) {
                        if (ok) onBack()
                        else Toast.makeText(context, "Set DialDuo as Default SMS app to delete", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onDismiss = { showDeleteThreadConfirm = false }
        )
    }

    messagePendingDelete?.let { msg ->
        ConfirmDeleteDialog(
            title = "Delete message?",
            message = "Remove this message from the conversation?",
            confirmLabel = "Delete",
            onConfirm = {
                messagePendingDelete = null
                scope.launch(Dispatchers.IO) {
                    SmsRepository.deleteMessage(context, msg.id)
                }
            },
            onDismiss = { messagePendingDelete = null }
        )
    }

    val topBarContainerColor = when (glassMode) {
        GlassMode.Obsidian -> Color(0xE60E1726)
        GlassMode.Quartz -> Color(0xE6F4F8FD)
        GlassMode.None -> MaterialTheme.colorScheme.surface
    }
    val composerContainerColor = when (glassMode) {
        GlassMode.Obsidian -> Color(0xEB101929)
        GlassMode.Quartz -> Color(0xEBEDF3FB)
        GlassMode.None -> MaterialTheme.colorScheme.surfaceContainer
    }

    Scaffold(
        containerColor = if (glassMode != GlassMode.None) Color.Transparent else MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = topBarContainerColor,
                        scrolledContainerColor = topBarContainerColor,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                        navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                        actionIconContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("sms_thread_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ContactAvatar(
                            name = displayName,
                            photoUri = avatarPhotoUri,
                            size = 36.dp,
                            backgroundColor = if (isTrueNameSpam) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.primaryContainer
                            },
                            contentColor = if (isTrueNameSpam) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            }
                        )
                        Column {
                            CallerNameWithTrueNameFlag(
                                name = displayName,
                                isTrueName = isTrueName,
                                style = MaterialTheme.typography.titleMedium,
                                color = if (isTrueNameSpam) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                compactBadge = true
                            )
                            if (headerSubtitle.isNotEmpty() || isLookingUpTrueName) {
                                Text(
                                    text = if (isLookingUpTrueName) "Looking up TrueName…" else headerSubtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                },
                actions = {
                    if (!isAlphanumericSender && address.any(Char::isDigit)) {
                        IconButton(
                            onClick = { vm.makeCall(address) },
                            modifier = Modifier.testTag("sms_thread_call_button")
                        ) {
                            Icon(Icons.Default.Call, contentDescription = "Call $displayName")
                        }
                    }
                    Box {
                        IconButton(onClick = { showOverflowMenu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "More options")
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false },
                            containerColor = smsMenuContainerColor()
                        ) {
                            if (isEligibleForTrueName) {
                                DropdownMenuItem(
                                    text = { Text(if (isTrueName) "Refresh TrueName" else "Look up with TrueName") },
                                    leadingIcon = { Icon(Icons.Default.PersonSearch, contentDescription = null) },
                                    enabled = !isLookingUpTrueName,
                                    onClick = {
                                        showOverflowMenu = false
                                        triggerManualTrueNameLookup()
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Search in chat") },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    showThreadSearch = !showThreadSearch
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Copy number / sender") },
                                leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    copyTextWithFeedback(context, "Phone", address, "Copied $address")
                                }
                            )
                            if (isDefaultSms && threadId >= 0L) {
                                DropdownMenuItem(
                                    text = { Text("Mark as unread") },
                                    leadingIcon = { Icon(Icons.Default.MarkEmailUnread, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        scope.launch(Dispatchers.IO) {
                                            SmsRepository.markThreadRead(context, threadId, false)
                                            withContext(Dispatchers.Main) { onBack() }
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Delete conversation", color = MaterialTheme.colorScheme.error) },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.DeleteOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        showDeleteThreadConfirm = true
                                    }
                                )
                            }
                        }
                    }
                }
            )
                HorizontalDivider(color = smsDividerColor())
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .navigationBarsPadding()
        ) {
            AnimatedVisibility(visible = showThreadSearch) {
                OutlinedTextField(
                    value = threadSearchQuery,
                    onValueChange = { threadSearchQuery = it },
                    placeholder = { Text("Search in this conversation") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        IconButton(onClick = {
                            threadSearchQuery = ""
                            showThreadSearch = false
                        }) {
                            Icon(Icons.Default.Close, contentDescription = "Close search")
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    colors = smsFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }

            // TrueName spam warning banner when sender is flagged as spam
            if (isTrueNameSpam && cachedTrueName != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = if (isDark) 0.94f else 0.90f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sms_thread_spam_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = "Spam warning",
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            TrueNameSpamBadge(spamScore = cachedTrueName.spamScore)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = SmsTrueNameHelper.formatSpamBannerDetail(
                                    spamType = cachedTrueName.spamType,
                                    spamScore = cachedTrueName.spamScore,
                                    address = cachedTrueName.address
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.9f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.error.copy(alpha = if (isDark) 0.45f else 0.25f))
            }

            // Sticky quick OTP banner at top when the thread has a recent OTP
            if (latestOtpInThread != null) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = if (isDark) 0.92f else 0.82f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Latest verification code",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                            )
                            Text(
                                text = latestOtpInThread,
                                style = MaterialTheme.typography.titleMedium,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                        OtpCopyChip(
                            otpCode = latestOtpInThread,
                            compact = true,
                            onCopy = {
                                copyTextWithFeedback(context, "OTP", latestOtpInThread, "OTP copied: $latestOtpInThread")
                            }
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.tertiary.copy(alpha = if (isDark) 0.45f else 0.25f))
            }

            // Message list
            Box(modifier = Modifier.weight(1f)) {
                when {
                    isLoading -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    visibleMessages.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (threadSearchQuery.isNotBlank()) {
                                    "No messages match \"$threadSearchQuery\""
                                } else {
                                    "Start a conversation with $displayName using your selected SIM."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    else -> {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(visibleMessages.size, key = { visibleMessages[it].id.takeIf { id -> id >= 0 } ?: it }) { index ->
                                val msg = visibleMessages[index]
                                val showDateHeader = index == 0 ||
                                    !isSameDay(visibleMessages[index - 1].timestampMs, msg.timestampMs)
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (showDateHeader) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 4.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = smsSheetCardColor(),
                                                border = BorderStroke(1.dp, smsDividerColor())
                                            ) {
                                                Text(
                                                    text = formatSmsDateHeader(msg.timestampMs),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                                )
                                            }
                                        }
                                    }
                                    MessageBubble(
                                        message = msg,
                                        simLines = simLines,
                                        canDelete = isDefaultSms,
                                        onCopyText = {
                                            copyTextWithFeedback(context, "Message", msg.body, "Message copied")
                                        },
                                        onCopyOtp = { otp ->
                                            copyTextWithFeedback(context, "OTP", otp, "OTP copied: $otp")
                                        },
                                        onShare = {
                                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, msg.body)
                                            }
                                            runCatching {
                                                context.startActivity(Intent.createChooser(sendIntent, "Share message"))
                                            }
                                        },
                                        onDelete = { messagePendingDelete = msg }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Pending scheduled messages for this conversation
            if (threadScheduledSms.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    threadScheduledSms.forEach { item ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = if (isDark) 0.92f else 0.85f),
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.45f else 0.25f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("sms_scheduled_item")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Schedule,
                                    contentDescription = "Scheduled message",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Scheduled · ${SmsScheduleHelper.formatScheduledShort(item.scheduledAtMs)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = item.body,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.88f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            val res = ScheduledSmsManager.sendNow(context, item.id)
                                            when (res) {
                                                is SmsSendResult.Sent -> Toast.makeText(context, "Sent now", Toast.LENGTH_SHORT).show()
                                                is SmsSendResult.Failed -> Toast.makeText(context, res.reason, Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    },
                                    modifier = Modifier.testTag("sms_scheduled_send_now")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Send,
                                        contentDescription = "Send scheduled message now",
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        ScheduledSmsManager.removeById(context, item.id)
                                        Toast.makeText(context, "Scheduled message canceled", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.testTag("sms_scheduled_cancel")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Cancel scheduled message",
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Quick replies (when composer empty)
            AnimatedVisibility(visible = draftText.isEmpty() && !isAlphanumericSender) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp)
                ) {
                    items(quickReplies) { reply ->
                        SuggestionChip(
                            onClick = { draftText = reply },
                            label = { Text(reply) },
                            colors = SuggestionChipDefaults.suggestionChipColors(
                                containerColor = smsSheetCardColor(),
                                labelColor = MaterialTheme.colorScheme.onSurface
                            ),
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.62f else 0.45f)
                            ),
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
            }

            // Composer Area: "+" insert button + text box (with SIM toggle inside) + send button
            Surface(
                tonalElevation = 0.dp,
                color = composerContainerColor,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = smsDividerColor())
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (segmentInfo.charCount > 0) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 60.dp),
                            horizontalArrangement = Arrangement.End
                        ) {
                            Text(
                                text = "${segmentInfo.remainingInSegment}/${segmentInfo.segments}${if (segmentInfo.isUnicode) " U" else ""}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            onClick = { showAttachMenu = true },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.48f else 0.20f)
                            ),
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("messages_attach_plus_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = "Insert contact, location, or more",
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }

                        val simAccent = simBadgeAccent(selectedSim?.slotIndex)
                        val simSlotText = selectedSim?.slotIndex?.let { "${it + 1}" } ?: ""
                        val simDescription = selectedSim?.let { sim ->
                            val slot = sim.slotIndex?.let { "SIM ${it + 1}" } ?: "SIM"
                            if (sim.label.equals(slot, ignoreCase = true)) slot else "$slot · ${sim.label}"
                        } ?: "Select SIM"

                        OutlinedTextField(
                            value = draftText,
                            onValueChange = { draftText = it },
                            placeholder = { Text("Text message") },
                            maxLines = 5,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Sentences
                            ),
                            trailingIcon = {
                                IconButton(
                                    onClick = {
                                        vm.refreshSimAccounts()
                                        showSimPicker = true
                                    },
                                    modifier = Modifier
                                        .padding(end = 2.dp)
                                        .testTag("messages_sim_selector_button")
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = simAccent.copy(alpha = if (isDark) 0.24f else 0.14f),
                                        border = BorderStroke(1.dp, simAccent.copy(alpha = if (isDark) 0.72f else 0.45f))
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.SimCard,
                                                contentDescription = "$simDescription. Tap to change SIM",
                                                tint = simAccent,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            if (simSlotText.isNotEmpty()) {
                                                Text(
                                                    text = simSlotText,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = simAccent,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }
                            },
                            shape = RoundedCornerShape(24.dp),
                            colors = smsFieldColors(),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("messages_composer_input")
                        )

                        Surface(
                            onClick = { sendCurrentDraft() },
                            enabled = draftText.isNotBlank() && !isSending,
                            shape = CircleShape,
                            color = if (draftText.isNotBlank()) MaterialTheme.colorScheme.primary else smsSheetCardColor(),
                            border = if (draftText.isNotBlank()) null else BorderStroke(1.dp, smsDividerColor()),
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("messages_send_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (isSending) {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Send,
                                        contentDescription = "Send SMS",
                                        tint = if (draftText.isNotBlank()) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    message: SmsMessage,
    simLines: List<SimLine>,
    canDelete: Boolean,
    onCopyText: () -> Unit,
    onCopyOtp: (String) -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val isIncoming = message.isIncoming
    val simMatch = remember(message.subscriptionId, simLines) {
        if (message.subscriptionId < 0) null
        else simLines.firstOrNull { it.subscriptionId == message.subscriptionId }
    }
    val simLabel = simMatch?.let { it.slotIndex?.let { idx -> "SIM ${idx + 1}" } ?: it.label.take(8) }
    val timeStr = remember(message.timestampMs) {
        SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(message.timestampMs))
    }

    val bubbleShape = RoundedCornerShape(
        topStart = 18.dp,
        topEnd = 18.dp,
        bottomStart = if (isIncoming) 4.dp else 18.dp,
        bottomEnd = if (isIncoming) 18.dp else 4.dp
    )
    val glassMode = LocalGlassMode.current
    val isDark = isSmsDarkTheme()
    val bubbleColor = when {
        message.isFailed -> MaterialTheme.colorScheme.errorContainer
        isIncoming && glassMode == GlassMode.Obsidian -> Color(0xEB1D293C)
        isIncoming -> MaterialTheme.colorScheme.surfaceContainerHigh
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    val bubbleBorder = when {
        message.isFailed -> BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.62f))
        isIncoming -> BorderStroke(
            1.dp,
            if (isDark) MaterialTheme.colorScheme.outline.copy(alpha = 0.44f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
        )
        else -> BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.42f else 0.18f))
    }
    val textColor = when {
        message.isFailed -> MaterialTheme.colorScheme.onErrorContainer
        isIncoming -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.onPrimaryContainer
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isIncoming) Alignment.Start else Alignment.End
    ) {
        Box {
            Surface(
                shape = bubbleShape,
                color = bubbleColor,
                border = bubbleBorder,
                modifier = Modifier
                    .widthIn(max = 310.dp)
                    .combinedClickable(
                        onClick = {},
                        onLongClick = { menuExpanded = true }
                    )
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SelectionContainer {
                        Text(
                            text = message.body,
                            style = MaterialTheme.typography.bodyMedium,
                            color = textColor,
                            lineHeight = 20.sp
                        )
                    }
                    if (!message.otpCode.isNullOrBlank()) {
                        OtpCopyChip(
                            otpCode = message.otpCode,
                            onCopy = { onCopyOtp(message.otpCode) }
                        )
                    }
                }
            }

            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                containerColor = smsMenuContainerColor()
            ) {
                DropdownMenuItem(
                    text = { Text("Copy text") },
                    leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onCopyText()
                    }
                )
                if (!message.otpCode.isNullOrBlank()) {
                    DropdownMenuItem(
                        text = { Text("Copy OTP ${message.otpCode}") },
                        leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onCopyOtp(message.otpCode)
                        }
                    )
                }
                DropdownMenuItem(
                    text = { Text("Share") },
                    leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onShare()
                    }
                )
                if (canDelete && message.id >= 0L) {
                    DropdownMenuItem(
                        text = { Text("Delete message", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = {
                            Icon(
                                Icons.Default.DeleteOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(2.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.padding(horizontal = 4.dp)
        ) {
            if (message.isFailed) {
                Icon(
                    imageVector = Icons.Default.ErrorOutline,
                    contentDescription = "Failed",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = "Failed",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            } else if (message.isPending) {
                Icon(
                    imageVector = Icons.Default.Schedule,
                    contentDescription = "Sending",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(12.dp)
                )
            }
            if (simLabel != null) {
                SimBadgeChip(label = simLabel, slotIndex = simMatch.slotIndex)
            }
            Text(
                text = timeStr,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
