package com.ipdial.ui.screens.messages

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ipdial.data.model.Contact
import com.ipdial.data.sms.ContactTextFormatter
import com.ipdial.service.sim.SimLine
import com.ipdial.ui.components.ContactAvatar
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
import com.ipdial.ui.theme.LocalIsDarkTheme
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

internal fun formatSmsRelativeTime(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    if (timestampMs <= 0L) return ""
    val diffMs = (nowMs - timestampMs).coerceAtLeast(0L)
    return when {
        diffMs < 60_000L -> "Now"
        diffMs < 60 * 60_000L -> "${diffMs / 60_000L}m"
        isSameDay(timestampMs, nowMs) -> SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(timestampMs))
        isYesterday(timestampMs, nowMs) -> "Yesterday"
        diffMs < 7 * 24 * 60 * 60_000L -> SimpleDateFormat("EEE", Locale.getDefault()).format(Date(timestampMs))
        else -> SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(timestampMs))
    }
}

internal fun formatSmsDateHeader(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String = when {
    isSameDay(timestampMs, nowMs) -> "Today"
    isYesterday(timestampMs, nowMs) -> "Yesterday"
    else -> SimpleDateFormat("EEE, d MMM yyyy", Locale.getDefault()).format(Date(timestampMs))
}

internal fun isSameDay(aMs: Long, bMs: Long): Boolean {
    val ca = Calendar.getInstance().apply { timeInMillis = aMs }
    val cb = Calendar.getInstance().apply { timeInMillis = bMs }
    return ca.get(Calendar.YEAR) == cb.get(Calendar.YEAR) &&
        ca.get(Calendar.DAY_OF_YEAR) == cb.get(Calendar.DAY_OF_YEAR)
}

private fun isYesterday(tsMs: Long, nowMs: Long): Boolean {
    val cTarget = Calendar.getInstance().apply { timeInMillis = tsMs }
    val cPrev = Calendar.getInstance().apply {
        timeInMillis = nowMs
        add(Calendar.DAY_OF_YEAR, -1)
    }
    return cTarget.get(Calendar.YEAR) == cPrev.get(Calendar.YEAR) &&
        cTarget.get(Calendar.DAY_OF_YEAR) == cPrev.get(Calendar.DAY_OF_YEAR)
}

internal fun copyTextWithFeedback(context: Context, label: String, text: String, toastMessage: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
}

internal fun resolveSimShortLabel(subscriptionId: Int, simLines: List<SimLine>): String? {
    if (subscriptionId < 0) return null
    val match = simLines.firstOrNull { it.subscriptionId == subscriptionId } ?: return null
    return match.slotIndex?.let { "SIM ${it + 1}" } ?: match.label.take(10)
}

@Composable
internal fun isSmsDarkTheme(): Boolean =
    LocalIsDarkTheme.current || MaterialTheme.colorScheme.surface.luminance() < 0.5f

@Composable
internal fun smsSheetContainerColor(): Color {
    val glassMode = LocalGlassMode.current
    return when (glassMode) {
        GlassMode.Obsidian -> Color(0xF5141E2E)
        GlassMode.Quartz -> Color(0xF7F4F8FD)
        GlassMode.None -> MaterialTheme.colorScheme.surfaceContainerLow
    }
}

@Composable
internal fun smsMenuContainerColor(): Color {
    val glassMode = LocalGlassMode.current
    return when (glassMode) {
        GlassMode.Obsidian -> Color(0xF5162133)
        GlassMode.Quartz -> Color(0xF7F4F8FD)
        GlassMode.None -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
}

@Composable
internal fun smsSheetCardColor(): Color {
    val glassMode = LocalGlassMode.current
    return when (glassMode) {
        GlassMode.Obsidian -> Color(0xFF1F2D42)
        GlassMode.Quartz -> Color(0xFFEAF1FA)
        GlassMode.None -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
}

@Composable
internal fun smsDividerColor(): Color {
    val isDark = isSmsDarkTheme()
    return if (isDark) {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.42f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    }
}

@Composable
internal fun smsFieldColors(): TextFieldColors {
    val isDark = isSmsDarkTheme()
    val glassMode = LocalGlassMode.current
    val container = when (glassMode) {
        GlassMode.Obsidian -> Color(0xE61B2638)
        GlassMode.Quartz -> Color(0xE8FFFFFF)
        GlassMode.None -> if (isDark) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface
    }
    return OutlinedTextFieldDefaults.colors(
        focusedContainerColor = container,
        unfocusedContainerColor = container,
        focusedTextColor = MaterialTheme.colorScheme.onSurface,
        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
        focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
        unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.80f),
        focusedLabelColor = MaterialTheme.colorScheme.primary,
        unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        focusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        unfocusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        focusedTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        unfocusedTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        cursorColor = MaterialTheme.colorScheme.primary,
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = if (isDark) {
            MaterialTheme.colorScheme.outline.copy(alpha = 0.72f)
        } else {
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)
        }
    )
}

@Composable
internal fun smsFilterChipColors(): SelectableChipColors {
    val isDark = isSmsDarkTheme()
    val glassMode = LocalGlassMode.current
    val unselectedContainer = when (glassMode) {
        GlassMode.Obsidian -> Color(0xCC182334)
        GlassMode.Quartz -> Color(0xCCEBF2FC)
        GlassMode.None -> if (isDark) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent
    }
    return FilterChipDefaults.filterChipColors(
        containerColor = unselectedContainer,
        labelColor = MaterialTheme.colorScheme.onSurface,
        iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
        selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer
    )
}

@Composable
internal fun smsFilterChipBorder(selected: Boolean): BorderStroke {
    val isDark = isSmsDarkTheme()
    return if (selected) {
        BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.75f else 0.45f))
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.60f else 0.45f))
    }
}

@Composable
internal fun smsOutlinedButtonBorder(): BorderStroke {
    val isDark = isSmsDarkTheme()
    return BorderStroke(
        width = 1.dp,
        color = MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.78f else 0.65f)
    )
}

@Composable
internal fun simBadgeAccent(slotIndex: Int?): Color {
    val isDark = isSmsDarkTheme()
    return when (slotIndex) {
        0 -> if (isDark) Color(0xFF60A5FA) else Color(0xFF1565C0)
        1 -> if (isDark) Color(0xFF2DD4BF) else Color(0xFF00796B)
        else -> if (isDark) Color(0xFFC4B5FD) else Color(0xFF5E35B1)
    }
}

@Composable
fun OtpCopyChip(
    otpCode: String,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val haptics = LocalHapticFeedback.current
    val isDark = isSmsDarkTheme()
    Surface(
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onCopy()
        },
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = if (isDark) 0.68f else 0.35f)),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .testTag("otp_copy_button")
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (compact) 10.dp else 12.dp,
                vertical = if (compact) 6.dp else 8.dp
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Default.ContentCopy,
                contentDescription = "Copy OTP $otpCode",
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(if (compact) 14.dp else 16.dp)
            )
            Text(
                text = if (compact) "Copy $otpCode" else "Copy OTP · $otpCode",
                style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun SimBadgeChip(
    label: String,
    slotIndex: Int?,
    modifier: Modifier = Modifier
) {
    val isDark = isSmsDarkTheme()
    val accent = simBadgeAccent(slotIndex)
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = accent.copy(alpha = if (isDark) 0.22f else 0.14f),
        border = if (isDark) BorderStroke(0.5.dp, accent.copy(alpha = 0.45f)) else null,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Icon(
                imageVector = Icons.Default.SimCard,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(10.dp)
            )
            Text(
                text = label,
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = accent,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SimSelectorBottomSheet(
    simLines: List<SimLine>,
    selectedSimId: String?,
    onSelect: (SimLine) -> Unit,
    onDismiss: () -> Unit
) {
    val isDark = isSmsDarkTheme()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = smsSheetContainerColor(),
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.testTag("sms_sim_picker_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Select SIM Card",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "SMS messages are sent strictly over your chosen cellular SIM.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            if (simLines.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = smsSheetCardColor(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No active SIM card detected. Insert a SIM card or grant phone permission to choose a SIM.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                simLines.forEach { sim ->
                    val isSelected = sim.id == selectedSimId
                    val accent = simBadgeAccent(sim.slotIndex)
                    val slotLabel = sim.slotIndex?.let { "SIM ${it + 1}" } ?: "SIM"
                    Surface(
                        onClick = {
                            onSelect(sim)
                            onDismiss()
                        },
                        shape = RoundedCornerShape(16.dp),
                        color = if (isSelected) accent.copy(alpha = if (isDark) 0.22f else 0.14f) else smsSheetCardColor(),
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) accent else smsDividerColor()
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sms_sim_option_${sim.slotIndex ?: 0}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = accent.copy(alpha = if (isDark) 0.24f else 0.18f),
                                modifier = Modifier.size(40.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.SimCard,
                                        contentDescription = slotLabel,
                                        tint = accent,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (sim.label.equals(slotLabel, ignoreCase = true)) slotLabel else "$slotLabel · ${sim.label}",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (sim.subtitle.isNotBlank()) {
                                    Text(
                                        text = sim.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = accent,
                                    modifier = Modifier.size(22.dp)
                                )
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
fun ContactAsTextPickerSheet(
    contacts: List<Contact>,
    onContactFormatted: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(contacts, query) {
        val q = query.trim().lowercase()
        val withNumbers = contacts.filter { it.numbers.isNotEmpty() }
        if (q.isEmpty()) withNumbers
        else withNumbers.filter { c ->
            c.name.lowercase().contains(q) || c.numbers.any { it.lowercase().contains(q) }
        }
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = smsSheetContainerColor(),
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.testTag("sms_contact_as_text_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 540.dp)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp)
        ) {
            Text(
                text = "Insert Contact as Text",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Adds the contact's name and phone number(s) into your message.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search contacts") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                colors = smsFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sms_contact_picker_search")
            )
            Spacer(Modifier.height(8.dp))
            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (contacts.isEmpty()) "No contacts loaded yet" else "No matching contacts",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                    items(filtered, key = { it.id }) { contact ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val text = ContactTextFormatter.formatContactAsText(
                                        name = contact.name,
                                        numbers = contact.numbers
                                    )
                                    onContactFormatted(text)
                                    onDismiss()
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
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
                                Text(
                                    text = contact.numbers.joinToString(", "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.PersonAdd,
                                contentDescription = "Insert ${contact.name}",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        HorizontalDivider(color = smsDividerColor())
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewMessageBottomSheet(
    contacts: List<Contact>,
    onStartConversation: (address: String, displayName: String) -> Unit,
    onDismiss: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    val filteredContacts = remember(contacts, input) {
        val q = input.trim().lowercase()
        val withNumbers = contacts.filter { it.numbers.isNotEmpty() }
        if (q.isEmpty()) withNumbers.take(50)
        else withNumbers.filter { c ->
            c.name.lowercase().contains(q) || c.numbers.any { it.lowercase().contains(q) }
        }.take(50)
    }
    val canStartDirect = input.trim().let { raw ->
        raw.length >= 2 && (raw.any(Char::isDigit) || raw.all { it.isLetterOrDigit() })
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = smsSheetContainerColor(),
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.testTag("sms_new_message_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp)
        ) {
            Text(
                text = "New Message",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("Enter number or search contact") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (input.isNotEmpty()) {
                            IconButton(onClick = { input = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear")
                            }
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Text,
                        imeAction = ImeAction.Send
                    ),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (canStartDirect) {
                                onStartConversation(input.trim(), input.trim())
                                onDismiss()
                            }
                        }
                    ),
                    shape = RoundedCornerShape(24.dp),
                    colors = smsFieldColors(),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sms_new_recipient_input")
                )
            }
            if (canStartDirect) {
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        onStartConversation(input.trim(), input.trim())
                        onDismiss()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("sms_start_direct_button")
                ) {
                    Text("Message ${input.trim()}")
                }
            }
            Spacer(Modifier.height(10.dp))
            LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                items(filteredContacts, key = { it.id }) { contact ->
                    val primaryNumber = contact.numbers.firstOrNull().orEmpty()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onStartConversation(primaryNumber, contact.name)
                                onDismiss()
                            }
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ContactAvatar(
                            name = contact.name,
                            photoUri = contact.photoUri,
                            size = 42.dp
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = contact.name,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = primaryNumber,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    HorizontalDivider(color = smsDividerColor())
                }
            }
        }
    }
}
