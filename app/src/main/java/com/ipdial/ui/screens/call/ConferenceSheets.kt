package com.ipdial.ui.screens.call

import android.net.Uri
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.CallMerge
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapCalls
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.ipdial.data.model.CallLegInfo
import com.ipdial.data.model.CallTransport
import com.ipdial.data.model.ConferenceUiState
import com.ipdial.data.model.Contact
import com.ipdial.data.model.SipAccount
import com.ipdial.data.truename.TrueNameEntry
import com.ipdial.data.truename.TrueNameUtils
import com.ipdial.service.CallConferencePolicy
import com.ipdial.ui.components.CallerNameWithTrueNameFlag
import com.ipdial.ui.components.ContactAvatar
import com.ipdial.ui.theme.EndRed
import com.ipdial.ui.theme.ForestGreen
import com.ipdial.ui.theme.GlassBlurredSurfaceBackdrop
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
import com.ipdial.ui.theme.LocalIsDarkTheme

@Composable
fun SecondaryHeldCallPill(
    conferenceState: ConferenceUiState,
    cleanUri: (String) -> String,
    cleanDisplayName: (String, String) -> String,
    photoMode: Boolean,
    contacts: List<Contact> = emptyList(),
    resolveTrueName: (String) -> TrueNameEntry? = { null },
    onSwap: () -> Unit,
    onMerge: () -> Unit,
    modifier: Modifier = Modifier
) {
    val heldLeg = conferenceState.secondaryHeldLeg ?: return
    val isGlass = LocalGlassMode.current != GlassMode.None
    val heldConferenceSummary = conferenceState.isInConference && conferenceState.primaryLeg?.inConference == false
    val heldCleaned = cleanUri(heldLeg.remoteUri)
    val heldDigits = heldCleaned.filter { it.isDigit() }
    val heldContact = remember(heldCleaned, contacts, heldConferenceSummary) {
        if (heldConferenceSummary || heldDigits.length < 3) null else {
            contacts.firstOrNull { c ->
                c.numbers.any { num ->
                    val d = num.filter { it.isDigit() }
                    d.isNotBlank() && (d.endsWith(heldDigits) || heldDigits.endsWith(d))
                }
            }
        }
    }
    val heldTrueName = if (!heldConferenceSummary && heldContact == null) resolveTrueName(heldLeg.remoteUri) else null
    val title = if (heldConferenceSummary) {
        CallConferencePolicy.formatConferenceTitle(conferenceState.conferenceParticipants)
    } else {
        heldContact?.name
            ?: heldTrueName?.callerName
            ?: cleanDisplayName(heldLeg.remoteDisplayName, heldLeg.remoteUri).ifBlank { heldCleaned }
    }
    val statusText = if (heldConferenceSummary) {
        val participantsSummary = conferenceState.conferenceParticipants.joinToString(", ") { p ->
            val pCleaned = cleanUri(p.remoteUri)
            val pDigits = pCleaned.filter { it.isDigit() }
            val pContact = if (pDigits.length >= 3) {
                contacts.firstOrNull { c ->
                    c.numbers.any { num ->
                        val d = num.filter { it.isDigit() }
                        d.isNotBlank() && (d.endsWith(pDigits) || pDigits.endsWith(d))
                    }
                }
            } else null
            val pTn = if (pContact == null) resolveTrueName(p.remoteUri) else null
            pContact?.name
                ?: pTn?.let { TrueNameUtils.formatTrueNameDisplay(it.callerName) }
                ?: cleanDisplayName(p.remoteDisplayName, p.remoteUri).ifBlank { pCleaned }
        }
        if (participantsSummary.isNotBlank()) "$participantsSummary • On Hold" else "On Hold"
    } else {
        if (heldLeg.lineLabel.isNotBlank()) "${heldLeg.lineLabel} • On Hold" else "On Hold"
    }
    val contentInk = if (photoMode) Color.White else MaterialTheme.colorScheme.onSurface
    val subtitleInk = if (photoMode) Color.White.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .testTag("secondary_held_call_pill")
    ) {
        if (isGlass) {
            GlassBlurredSurfaceBackdrop(
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.matchParentSize().zIndex(0f),
                alpha = if (photoMode) 0.56f else 0.78f,
                fillBlurRadius = 12.dp,
                edgeBlurRadius = 18.dp
            )
        }
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = when {
                isGlass && photoMode -> Color.Black.copy(alpha = 0.36f)
                isGlass -> Color.Transparent
                photoMode -> Color.Black.copy(alpha = 0.52f)
                else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.90f)
            },
            border = BorderStroke(
                1.dp,
                if (photoMode || isGlass) Color.White.copy(alpha = 0.28f) else MaterialTheme.colorScheme.outlineVariant
            ),
            modifier = Modifier
                .fillMaxWidth()
                .zIndex(1f)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = if (heldConferenceSummary) Icons.Default.Groups else Icons.Default.Pause,
                    contentDescription = "Held call",
                    tint = Color(0xFFF59E0B),
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    CallerNameWithTrueNameFlag(
                        name = title,
                        isTrueName = !heldConferenceSummary && heldContact == null && heldTrueName != null,
                        style = MaterialTheme.typography.labelLarge,
                        color = contentInk,
                        fontWeight = FontWeight.Bold,
                        photoMode = photoMode
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (heldConferenceSummary) FontWeight.Bold else FontWeight.Normal,
                        color = subtitleInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val isDarkPillSurface = LocalIsDarkTheme.current ||
                    LocalGlassMode.current == GlassMode.Obsidian ||
                    photoMode
                val swapInk = if (photoMode && !LocalIsDarkTheme.current && LocalGlassMode.current == GlassMode.None) {
                    Color(0xFF8BCF8F)
                } else {
                    MaterialTheme.colorScheme.primary
                }
                val conferenceInk = if (isDarkPillSurface) Color(0xFF4ADE80) else ForestGreen
                val conferenceContainer = if (isDarkPillSurface) {
                    Color(0xFF22C55E).copy(alpha = 0.22f)
                } else {
                    ForestGreen.copy(alpha = 0.18f)
                }
                if (conferenceState.canSwap) {
                    Surface(
                        onClick = onSwap,
                        shape = RoundedCornerShape(16.dp),
                        color = swapInk.copy(alpha = 0.16f),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("top_swap_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.SwapCalls,
                                contentDescription = "Swap calls",
                                tint = swapInk,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "Swap",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = swapInk,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
                if (conferenceState.canMerge) {
                    Surface(
                        onClick = onMerge,
                        shape = RoundedCornerShape(16.dp),
                        color = conferenceContainer,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("top_merge_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.CallMerge,
                                contentDescription = "Conference calls",
                                tint = conferenceInk,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "Conference",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = conferenceInk,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CallWaitingBanner(
    waitingLeg: CallLegInfo,
    cleanUri: (String) -> String,
    cleanDisplayName: (String, String) -> String,
    photoMode: Boolean,
    contacts: List<Contact> = emptyList(),
    resolveTrueName: (String) -> TrueNameEntry? = { null },
    onHoldAndAnswer: () -> Unit,
    onEndAndAnswer: () -> Unit,
    onDecline: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isGlass = LocalGlassMode.current != GlassMode.None
    val callerNum = cleanUri(waitingLeg.remoteUri)
    val waitingDigits = callerNum.filter { it.isDigit() }
    val waitingContact = remember(callerNum, contacts) {
        if (waitingDigits.length < 3) null else {
            contacts.firstOrNull { c ->
                c.numbers.any { num ->
                    val d = num.filter { it.isDigit() }
                    d.isNotBlank() && (d.endsWith(waitingDigits) || waitingDigits.endsWith(d))
                }
            }
        }
    }
    val waitingTrueName = if (waitingContact == null) resolveTrueName(waitingLeg.remoteUri) else null
    val callerName = waitingContact?.name
        ?: waitingTrueName?.callerName
        ?: cleanDisplayName(waitingLeg.remoteDisplayName, waitingLeg.remoteUri)
    val subtitle = buildString {
        if (waitingLeg.lineLabel.isNotBlank()) {
            append(waitingLeg.lineLabel)
            append(" • ")
        }
        append("Call waiting")
        if (callerNum.isNotBlank() && callerNum != callerName) {
            append(" • ")
            append(callerNum)
        }
    }
    val inkColor = if (photoMode) Color.White else MaterialTheme.colorScheme.onSurface
    val subInkColor = if (photoMode) Color.White.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .testTag("call_waiting_banner")
    ) {
        if (isGlass) {
            GlassBlurredSurfaceBackdrop(
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.matchParentSize().zIndex(0f),
                alpha = if (photoMode) 0.65f else 0.84f,
                fillBlurRadius = 14.dp,
                edgeBlurRadius = 20.dp
            )
        }
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = when {
                isGlass && photoMode -> Color.Black.copy(alpha = 0.48f)
                isGlass -> Color.Transparent
                photoMode -> Color.Black.copy(alpha = 0.68f)
                else -> MaterialTheme.colorScheme.surfaceContainerHigh
            },
            border = BorderStroke(
                1.dp,
                if (photoMode || isGlass) Color.White.copy(alpha = 0.30f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            ),
            shadowElevation = if (isGlass) 0.dp else 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .zIndex(1f)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(ForestGreen.copy(alpha = 0.18f))
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhoneInTalk,
                            contentDescription = "Incoming waiting call",
                            tint = ForestGreen,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        CallerNameWithTrueNameFlag(
                            name = callerName,
                            isTrueName = waitingContact == null && waitingTrueName != null,
                            style = MaterialTheme.typography.titleSmall,
                            color = inkColor,
                            fontWeight = FontWeight.SemiBold,
                            photoMode = photoMode
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = subInkColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onHoldAndAnswer,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ForestGreen,
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1.25f)
                            .heightIn(min = 48.dp)
                            .testTag("call_waiting_hold_answer_button")
                    ) {
                        Text(
                            text = "Hold & Answer",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = onEndAndAnswer,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        border = BorderStroke(
                            1.dp,
                            if (photoMode) Color.White.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier
                            .weight(1.1f)
                            .heightIn(min = 48.dp)
                            .testTag("call_waiting_end_answer_button")
                    ) {
                        Text(
                            text = "End & Answer",
                            style = MaterialTheme.typography.labelMedium,
                            color = inkColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = onDecline,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = EndRed,
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(0.85f)
                            .heightIn(min = 48.dp)
                            .testTag("call_waiting_decline_button")
                    ) {
                        Text(
                            text = "Decline",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConferenceParticipantsSheet(
    conferenceState: ConferenceUiState,
    contacts: List<Contact>,
    cleanUri: (String) -> String,
    cleanDisplayName: (String, String) -> String,
    resolveTrueName: (String) -> TrueNameEntry? = { null },
    onSplitParticipant: (Int) -> Unit,
    onDropParticipant: (Int) -> Unit,
    onEndConference: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val participants = conferenceState.conferenceParticipants
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
                .testTag("conference_participants_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Groups,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = CallConferencePolicy.formatConferenceTitle(participants),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (participants.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            onEndConference()
                            onDismiss()
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("end_conference_sheet_button")
                    ) {
                        Text(
                            text = "End All",
                            color = EndRed,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (participants.isNotEmpty() &&
                (!conferenceState.conferenceSplitSupported || !conferenceState.conferenceDropSupported)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Carrier IMS limitation: individual split or drop controls are disabled for some SIM conference legs.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            if (participants.isEmpty()) {
                Text(
                    text = "No active conference participants.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(participants, key = { it.callId }) { leg ->
                        val cleaned = cleanUri(leg.remoteUri)
                        val cleanDigits = cleaned.filter { it.isDigit() }
                        val matchedContact = remember(cleaned, contacts) {
                            if (cleanDigits.length < 3) null else {
                                contacts.firstOrNull { c ->
                                    c.numbers.any { num ->
                                        val d = num.filter { it.isDigit() }
                                        d.isNotBlank() && (d.endsWith(cleanDigits) || cleanDigits.endsWith(d))
                                    }
                                }
                            }
                        }
                        val matchedTrueName = if (matchedContact == null) resolveTrueName(leg.remoteUri) else null
                        val displayTitle = matchedContact?.name
                            ?: matchedTrueName?.callerName
                            ?: cleanDisplayName(leg.remoteDisplayName, leg.remoteUri).ifBlank { cleaned }
                        val participantPhoto = matchedContact?.photoUri
                            ?: matchedTrueName?.imageUrl?.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
                        val meta = buildList {
                            if (cleaned.isNotBlank() && cleaned != displayTitle) add(cleaned)
                            if (leg.lineLabel.isNotBlank()) add(leg.lineLabel)
                            if (leg.isOnHold) add("On Hold")
                        }.joinToString(" • ")

                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("conference_participant_row_${leg.callId}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                ContactAvatar(
                                    name = displayTitle,
                                    photoUri = participantPhoto,
                                    size = 40.dp
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        CallerNameWithTrueNameFlag(
                                            name = displayTitle,
                                            isTrueName = matchedContact == null && matchedTrueName != null,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (leg.transport == CallTransport.SIM && leg.isForwarded) {
                                            CompactForwardedBadge(forwardedNumber = leg.forwardedNumber)
                                        }
                                        if (leg.isHdAudio) {
                                            CompactHdBadge()
                                        }
                                    }
                                    if (meta.isNotBlank()) {
                                        Text(
                                            text = meta,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        onSplitParticipant(leg.callId)
                                        onDismiss()
                                    },
                                    enabled = leg.canSplit,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("split_participant_${leg.callId}")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.CallSplit,
                                        contentDescription = "Private split with $displayTitle",
                                        tint = if (leg.canSplit) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                    )
                                }
                                IconButton(
                                    onClick = { onDropParticipant(leg.callId) },
                                    enabled = leg.canDrop,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("drop_participant_${leg.callId}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CallEnd,
                                        contentDescription = "Drop $displayTitle",
                                        tint = if (leg.canDrop) EndRed
                                        else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddCallerSheet(
    transport: CallTransport,
    currentAccountId: String,
    enabledSipAccounts: List<SipAccount>,
    contacts: List<Contact>,
    onDialNumber: (number: String, sipAccountId: String?) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var inputText by rememberSaveable { mutableStateOf("") }
    var activeTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Contacts, 1 = Keypad
    var selectedSipId by rememberSaveable(currentAccountId) {
        mutableStateOf(
            enabledSipAccounts.firstOrNull { it.id == currentAccountId }?.id
                ?: enabledSipAccounts.firstOrNull()?.id
        )
    }

    val filteredContacts = remember(contacts, inputText) {
        val q = inputText.trim()
        if (q.isBlank()) {
            contacts.take(40)
        } else {
            val digits = q.filter { it.isDigit() }
            contacts.filter { c ->
                c.name.contains(q, ignoreCase = true) ||
                    (digits.isNotBlank() && c.numbers.any { n -> n.replace(" ", "").contains(digits) })
            }.take(40)
        }
    }

    val placeCall: (String) -> Unit = { number ->
        val trimmed = number.trim()
        if (trimmed.isNotBlank()) {
            onDialNumber(trimmed, if (transport == CallTransport.SIP) selectedSipId else null)
            onDismiss()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp)
                .testTag("add_caller_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Add Caller",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close add caller sheet")
                }
            }

            // Cross-account SIP selector when multiple SIP lines are enabled
            if (transport == CallTransport.SIP && enabledSipAccounts.size > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Dial second caller via SIP account",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(enabledSipAccounts, key = { it.id }) { acc ->
                            val selected = acc.id == selectedSipId
                            FilterChip(
                                selected = selected,
                                onClick = { selectedSipId = acc.id },
                                label = {
                                    Text(
                                        text = acc.displayName,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("add_caller_account_chip_${acc.id}")
                            )
                        }
                    }
                }
            }

            // Tab toggle: Contacts vs Keypad
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    leadingIcon = {
                        Icon(Icons.Default.People, contentDescription = null, modifier = Modifier.size(18.dp))
                    },
                    label = { Text("Contacts") },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("add_caller_tab_contacts")
                )
                FilterChip(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    leadingIcon = {
                        Icon(Icons.Default.Dialpad, contentDescription = null, modifier = Modifier.size(18.dp))
                    },
                    label = { Text("Keypad") },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("add_caller_tab_keypad")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = {
                        Text(if (activeTab == 0) "Search name or enter number" else "Enter number")
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (activeTab == 0) Icons.Default.Search else Icons.Default.Dialpad,
                            contentDescription = null
                        )
                    },
                    trailingIcon = {
                        if (inputText.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    inputText = if (activeTab == 1) inputText.dropLast(1) else ""
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = if (activeTab == 1) Icons.AutoMirrored.Filled.Backspace else Icons.Default.Close,
                                    contentDescription = "Clear or backspace"
                                )
                            }
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (activeTab == 1) KeyboardType.Phone else KeyboardType.Text,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { placeCall(inputText) }),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("add_caller_input")
                )
                Button(
                    onClick = { placeCall(inputText) },
                    enabled = inputText.trim().isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ForestGreen,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .heightIn(min = 56.dp)
                        .testTag("add_caller_dial_button")
                ) {
                    Icon(Icons.Default.Call, contentDescription = "Call number", modifier = Modifier.size(20.dp))
                }
            }

            if (activeTab == 0) {
                var expandedContactId by remember { mutableStateOf<String?>(null) }
                if (filteredContacts.isEmpty()) {
                    Text(
                        text = if (inputText.isBlank()) "No contacts found. Use Keypad or enter a number above." else "No matching contacts.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 20.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(filteredContacts, key = { it.id }) { contact ->
                            val isExpanded = expandedContactId == contact.id
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Surface(
                                    onClick = {
                                        when {
                                            contact.numbers.size == 1 -> placeCall(contact.numbers.first())
                                            contact.numbers.size > 1 -> {
                                                expandedContactId = if (isExpanded) null else contact.id
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 56.dp)
                                        .testTag("add_caller_contact_${contact.id}")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        ContactAvatar(
                                            name = contact.name,
                                            photoUri = contact.photoUri,
                                            size = 40.dp
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = contact.name,
                                                style = MaterialTheme.typography.bodyLarge,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val numberLabel = when {
                                                contact.numbers.size == 1 -> contact.numbers.first()
                                                contact.numbers.size > 1 -> "${contact.numbers.first()} (+${contact.numbers.size - 1} more)"
                                                else -> "No number"
                                            }
                                            Text(
                                                text = numberLabel,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (contact.numbers.isNotEmpty()) {
                                            Icon(
                                                imageVector = Icons.Default.Call,
                                                contentDescription = "Add ${contact.name}",
                                                tint = ForestGreen,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                }
                                if (isExpanded && contact.numbers.size > 1) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 52.dp, top = 4.dp, bottom = 4.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        contact.numbers.forEach { num ->
                                            Surface(
                                                onClick = { placeCall(num) },
                                                shape = RoundedCornerShape(10.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainer,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Text(
                                                        text = num,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Icon(
                                                        imageVector = Icons.Default.Call,
                                                        contentDescription = "Dial $num",
                                                        tint = ForestGreen,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            }
                                        }
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // Compact in-sheet keypad for dialing additional callers
                val keypadRows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf("*", "0", "#")
                )
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    keypadRows.forEach { rowDigits ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowDigits.forEach { digit ->
                                Surface(
                                    onClick = { inputText += digit },
                                    shape = RoundedCornerShape(26.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(52.dp)
                                        .testTag("add_caller_key_$digit")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = digit,
                                            style = MaterialTheme.typography.headlineSmall,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                }
            }
        }
    }
}
