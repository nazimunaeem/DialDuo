package com.ipdial.ui.screens.messages

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.MarkEmailUnread
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ipdial.data.sms.SmsConversation
import com.ipdial.data.sms.SmsFilter
import com.ipdial.data.sms.SmsRepository
import com.ipdial.data.sms.SmsTrueNameHelper
import com.ipdial.data.truename.TrueNameRepository
import com.ipdial.service.sim.SimLine
import com.ipdial.service.sms.DefaultSmsHelper
import com.ipdial.ui.SipViewModel
import com.ipdial.ui.components.CallerNameWithTrueNameFlag
import com.ipdial.ui.components.ConfirmDeleteDialog
import com.ipdial.ui.components.ContactAvatar
import com.ipdial.ui.components.TrueNameSpamBadge
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
import com.ipdial.ui.theme.glass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun MessagesListScreen(
    vm: SipViewModel,
    onOpenThread: (threadId: Long, address: String, displayName: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val contacts by vm.contacts.collectAsState()
    val simLines by vm.simLines.collectAsState()
    val trueNameCacheIndex by vm.trueNameCacheIndex.collectAsState()
    val trueNameSession by vm.trueNameSession.collectAsState()
    val refreshTrigger by SmsRepository.refreshTrigger.collectAsState()
    val isGlass = LocalGlassMode.current != GlassMode.None

    var isDefaultSms by remember { mutableStateOf(DefaultSmsHelper.isDefaultSmsApp(context)) }
    var hasReadSms by remember { mutableStateOf(DefaultSmsHelper.hasReadSmsPermission(context)) }
    var conversations by remember { mutableStateOf<List<SmsConversation>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf(SmsFilter.ALL) }
    var showNewMessageSheet by remember { mutableStateOf(false) }
    var threadPendingDelete by remember { mutableStateOf<SmsConversation?>(null) }
    var showMarkAllReadConfirm by remember { mutableStateOf(false) }

    val defaultSmsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        isDefaultSms = DefaultSmsHelper.isDefaultSmsApp(context)
        hasReadSms = DefaultSmsHelper.hasReadSmsPermission(context)
        SmsRepository.notifyChanged()
    }

    val smsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasReadSms = DefaultSmsHelper.hasReadSmsPermission(context)
        SmsRepository.notifyChanged()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isDefaultSms = DefaultSmsHelper.isDefaultSmsApp(context)
                hasReadSms = DefaultSmsHelper.hasReadSmsPermission(context)
                SmsRepository.notifyChanged()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(refreshTrigger, contacts, trueNameCacheIndex, isDefaultSms, hasReadSms) {
        if (!hasReadSms && !isDefaultSms) {
            conversations = emptyList()
            isLoading = false
            return@LaunchedEffect
        }
        isLoading = conversations.isEmpty()
        conversations = SmsRepository.loadConversations(
            context = context,
            contacts = contacts,
            trueNameCache = trueNameCacheIndex,
            countryIso = trueNameSession.countryIso
        )
        isLoading = false
    }

    val totalUnread = remember(conversations) { conversations.sumOf { it.unreadCount } }
    val filteredConversations = remember(conversations, searchQuery, selectedFilter) {
        val q = searchQuery.trim().lowercase()
        conversations.filter { conv ->
            val matchesFilter = when (selectedFilter) {
                SmsFilter.ALL -> true
                SmsFilter.UNREAD -> conv.unreadCount > 0
                SmsFilter.OTP -> conv.isOtp
                SmsFilter.CONTACTS -> conv.isSavedContact
            }
            if (!matchesFilter) return@filter false
            if (q.isEmpty()) true
            else conv.displayName.lowercase().contains(q) ||
                conv.address.lowercase().contains(q) ||
                conv.snippet.lowercase().contains(q)
        }
    }

    val listState = rememberLazyListState()
    val currentFilteredByThread by rememberUpdatedState(
        filteredConversations.associateBy { it.threadId }
    )

    // Auto-lookup visible unknown phone-number conversations (never alphanumeric sender IDs).
    LaunchedEffect(listState, vm, trueNameSession.isLoggedIn, trueNameSession.autoLookupEnabled) {
        if (!trueNameSession.isLoggedIn || !trueNameSession.autoLookupEnabled) return@LaunchedEffect
        snapshotFlow {
            val map = currentFilteredByThread
            listState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
                (info.key as? Long)?.let { id -> map[id] }
            }
        }
            .distinctUntilChanged()
            .collect { visible ->
                val unknownHandles = visible
                    .filter { conv ->
                        !conv.isSavedContact &&
                            !conv.isTrueName &&
                            SmsTrueNameHelper.isEligibleSender(conv.address)
                    }
                    .map { it.address }
                if (unknownHandles.isNotEmpty()) {
                    vm.prefetchTrueNamesForHistory(unknownHandles)
                }
            }
    }

    fun lookupConversationTrueName(conv: SmsConversation) {
        Toast.makeText(
            context,
            if (conv.isTrueName) "Refreshing TrueName…" else "Looking up with TrueName…",
            Toast.LENGTH_SHORT
        ).show()
        vm.lookupTrueNameForHandle(conv.address, forceRefresh = conv.isTrueName) { result ->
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

    if (showNewMessageSheet) {
        NewMessageBottomSheet(
            contacts = contacts,
            onStartConversation = { address, displayName ->
                scope.launch {
                    val threadId = SmsRepository.findThreadIdForAddress(context, address)
                    onOpenThread(threadId, address, displayName)
                }
            },
            onDismiss = { showNewMessageSheet = false }
        )
    }

    threadPendingDelete?.let { conv ->
        ConfirmDeleteDialog(
            title = "Delete conversation?",
            message = "Delete all messages with ${conv.displayName}?",
            confirmLabel = "Delete",
            onConfirm = {
                threadPendingDelete = null
                scope.launch(Dispatchers.IO) {
                    val ok = SmsRepository.deleteThread(context, conv.threadId)
                    withContext(Dispatchers.Main) {
                        if (!ok) {
                            Toast.makeText(
                                context,
                                "Set DialDuo as Default SMS app to delete messages",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            },
            onDismiss = { threadPendingDelete = null }
        )
    }

    if (showMarkAllReadConfirm) {
        AlertDialog(
            onDismissRequest = { showMarkAllReadConfirm = false },
            title = { Text("Mark all as read?") },
            text = { Text("Mark all unread SMS conversations as read.") },
            confirmButton = {
                TextButton(onClick = {
                    showMarkAllReadConfirm = false
                    scope.launch(Dispatchers.IO) {
                        conversations.filter { it.unreadCount > 0 }.forEach {
                            SmsRepository.markThreadRead(context, it.threadId, true)
                        }
                        com.ipdial.service.sms.SmsNotificationHelper.cancelAllSmsNotifications(context)
                    }
                }) { Text("Mark All") }
            },
            dismissButton = {
                TextButton(onClick = { showMarkAllReadConfirm = false }) { Text("Cancel") }
            }
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Search Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search messages or OTP") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(28.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = if (isGlass) MaterialTheme.colorScheme.surface.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                        unfocusedContainerColor = if (isGlass) MaterialTheme.colorScheme.surface.copy(alpha = 0.35f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                        focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                        unfocusedBorderColor = Color.Transparent
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("messages_search_input")
                )
                if (totalUnread > 0 && isDefaultSms) {
                    IconButton(
                        onClick = { showMarkAllReadConfirm = true },
                        modifier = Modifier.testTag("messages_mark_all_read_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.DoneAll,
                            contentDescription = "Mark all as read",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Filter chips (All / Unread / OTP / Contacts)
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(SmsFilter.entries) { filter ->
                    val label = if (filter == SmsFilter.UNREAD && totalUnread > 0) {
                        "Unread ($totalUnread)"
                    } else {
                        filter.label
                    }
                    FilterChip(
                        selected = selectedFilter == filter,
                        onClick = { selectedFilter = filter },
                        label = { Text(label) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("messages_filter_${filter.name.lowercase()}")
                    )
                }
            }

            // Prompt banner only if not yet Default SMS / missing permission
            if (!isDefaultSms || !hasReadSms) {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .glass(RoundedCornerShape(18.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (!isDefaultSms) "Set DialDuo as Default SMS App" else "Allow SMS Permission",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = "Needed to receive incoming messages, send replies with your chosen SIM, and show one-tap OTP copy alerts.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.88f)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    if (!isDefaultSms) {
                                        val intent = DefaultSmsHelper.createRequestDefaultSmsIntent(context)
                                        if (intent != null) {
                                            runCatching { defaultSmsLauncher.launch(intent) }
                                        }
                                    } else {
                                        val missing = DefaultSmsHelper.missingRuntimePermissions(context)
                                        if (missing.isNotEmpty()) {
                                            smsPermissionLauncher.launch(missing.toTypedArray())
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("messages_set_default_sms_button")
                            ) {
                                Text(if (!isDefaultSms) "Set Default" else "Allow SMS")
                            }
                            if (!isDefaultSms && !hasReadSms) {
                                TextButton(
                                    onClick = {
                                        smsPermissionLauncher.launch(DefaultSmsHelper.SMS_RUNTIME_PERMISSIONS)
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Read Only")
                                }
                            }
                        }
                    }
                }
            }

            when {
                isLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                filteredConversations.isEmpty() -> {
                    MessagesEmptyState(
                        hasPermission = hasReadSms || isDefaultSms,
                        filter = selectedFilter,
                        hasQuery = searchQuery.isNotBlank()
                    )
                }
                else -> {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(top = 4.dp, bottom = 148.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(filteredConversations, key = { it.threadId }) { conv ->
                            ConversationRow(
                                conversation = conv,
                                simLines = simLines,
                                isDefaultSms = isDefaultSms,
                                onClick = { onOpenThread(conv.threadId, conv.address, conv.displayName) },
                                onCopyOtp = { otp ->
                                    copyTextWithFeedback(context, "OTP", otp, "OTP copied: $otp")
                                },
                                onCall = {
                                    vm.makeCall(conv.address)
                                },
                                onLookupTrueName = {
                                    lookupConversationTrueName(conv)
                                },
                                onToggleRead = {
                                    val markRead = conv.unreadCount > 0
                                    scope.launch(Dispatchers.IO) {
                                        SmsRepository.markThreadRead(context, conv.threadId, markRead)
                                        if (markRead) {
                                            com.ipdial.service.sms.SmsNotificationHelper.cancelSmsNotification(
                                                context = context,
                                                threadId = conv.threadId,
                                                address = conv.address
                                            )
                                        }
                                    }
                                },
                                onCopyNumber = {
                                    copyTextWithFeedback(context, "Phone", conv.address, "Copied ${conv.address}")
                                },
                                onDelete = { threadPendingDelete = conv }
                            )
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                                modifier = Modifier.padding(start = 76.dp, end = 16.dp)
                            )
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showNewMessageSheet = true },
            shape = RoundedCornerShape(18.dp),
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 18.dp, bottom = 84.dp)
                .testTag("messages_new_fab")
        ) {
            Icon(
                imageVector = Icons.Default.Edit,
                contentDescription = "New message"
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConversationRow(
    conversation: SmsConversation,
    simLines: List<SimLine>,
    isDefaultSms: Boolean,
    onClick: () -> Unit,
    onCopyOtp: (String) -> Unit,
    onCall: () -> Unit,
    onLookupTrueName: () -> Unit,
    onToggleRead: () -> Unit,
    onCopyNumber: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val isUnread = conversation.unreadCount > 0
    val isEligibleForTrueName = !conversation.isSavedContact && SmsTrueNameHelper.isEligibleSender(conversation.address)
    val avatarPhotoUri = remember(conversation.contactPhotoUri, conversation.trueNameImageUrl) {
        conversation.contactPhotoUri ?: conversation.trueNameImageUrl.takeIf { it.isNotBlank() }?.let(Uri::parse)
    }
    val simMatch = remember(conversation.subscriptionId, simLines) {
        if (conversation.subscriptionId < 0) null
        else simLines.firstOrNull { it.subscriptionId == conversation.subscriptionId }
    }
    val simLabel = simMatch?.let { it.slotIndex?.let { idx -> "SIM ${idx + 1}" } ?: it.label.take(8) }

    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = { menuExpanded = true }
                )
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ContactAvatar(
                name = conversation.displayName,
                photoUri = avatarPhotoUri,
                size = 48.dp,
                backgroundColor = if (conversation.isTrueNameSpam) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
                contentColor = if (conversation.isTrueNameSpam) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                }
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CallerNameWithTrueNameFlag(
                        name = conversation.displayName,
                        isTrueName = conversation.isTrueName,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (conversation.isTrueNameSpam) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        fontWeight = if (isUnread) FontWeight.Bold else FontWeight.SemiBold,
                        maxLines = 1,
                        compactBadge = true,
                        modifier = Modifier.weight(1f)
                    )
                    if (simLabel != null) {
                        SimBadgeChip(label = simLabel, slotIndex = simMatch.slotIndex)
                    }
                    Text(
                        text = formatSmsRelativeTime(conversation.timestampMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isUnread) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (isUnread) FontWeight.SemiBold else FontWeight.Normal
                    )
                }

                Spacer(Modifier.height(2.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (conversation.isOutgoingLast) "You: ${conversation.snippet}" else conversation.snippet,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isUnread) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (isUnread) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (isUnread) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary
                        ) {
                            Text(
                                text = if (conversation.unreadCount > 99) "99+" else conversation.unreadCount.toString(),
                                color = MaterialTheme.colorScheme.onPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                val showNumberMeta = conversation.isTrueName && conversation.displayName != conversation.address
                if (conversation.isTrueNameSpam || showNumberMeta || !conversation.otpCode.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (conversation.isTrueNameSpam) {
                            TrueNameSpamBadge(spamScore = conversation.trueNameSpamScore)
                        }
                        if (showNumberMeta) {
                            Text(
                                text = conversation.address,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        conversation.otpCode?.let { otp ->
                            OtpCopyChip(
                                otpCode = otp,
                                compact = true,
                                onCopy = { onCopyOtp(otp) }
                            )
                        }
                    }
                }
            }
        }

        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false }
        ) {
            if (conversation.otpCode != null) {
                DropdownMenuItem(
                    text = { Text("Copy OTP ${conversation.otpCode}") },
                    leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onCopyOtp(conversation.otpCode)
                    }
                )
            }
            if (isEligibleForTrueName) {
                DropdownMenuItem(
                    text = { Text(if (conversation.isTrueName) "Refresh TrueName" else "Look up with TrueName") },
                    leadingIcon = { Icon(Icons.Default.PersonSearch, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onLookupTrueName()
                    }
                )
            }
            if (conversation.address.any(Char::isDigit)) {
                DropdownMenuItem(
                    text = { Text("Call ${conversation.address}") },
                    leadingIcon = { Icon(Icons.Default.Call, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onCall()
                    }
                )
            }
            DropdownMenuItem(
                text = { Text("Copy number / sender") },
                leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                onClick = {
                    menuExpanded = false
                    onCopyNumber()
                }
            )
            if (isDefaultSms) {
                DropdownMenuItem(
                    text = { Text(if (isUnread) "Mark as read" else "Mark as unread") },
                    leadingIcon = {
                        Icon(
                            if (isUnread) Icons.Default.MarkEmailRead else Icons.Default.MarkEmailUnread,
                            contentDescription = null
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onToggleRead()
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
                        menuExpanded = false
                        onDelete()
                    }
                )
            }
        }
    }
}

@Composable
private fun MessagesEmptyState(
    hasPermission: Boolean,
    filter: SmsFilter,
    hasQuery: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp)
            .padding(bottom = 96.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
            modifier = Modifier.size(72.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.Sms,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(34.dp)
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = when {
                !hasPermission -> "SMS access needed"
                hasQuery -> "No matching messages"
                filter == SmsFilter.UNREAD -> "All caught up!"
                filter == SmsFilter.OTP -> "No OTP messages found"
                filter == SmsFilter.CONTACTS -> "No messages from saved contacts"
                else -> "No messages yet"
            },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = when {
                !hasPermission -> "Set DialDuo as Default SMS or grant SMS permission to view your inbox."
                hasQuery -> "Try a different contact name, number, or keyword."
                filter == SmsFilter.OTP -> "Incoming OTP & verification codes will appear here with one-tap copy."
                else -> "Tap the button below to start a new SMS using your SIM card."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}
