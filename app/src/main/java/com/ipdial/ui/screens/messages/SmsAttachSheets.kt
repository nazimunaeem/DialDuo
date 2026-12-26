package com.ipdial.ui.screens.messages

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.ScheduleSend
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ipdial.data.model.CallLogEntry
import com.ipdial.data.sms.ContactTextFormatter
import com.ipdial.data.sms.SmsAddressMatcher
import com.ipdial.data.sms.SmsInsertFormatters
import com.ipdial.service.sim.SimLine
import com.ipdial.ui.components.ContactAvatar
import com.ipdial.ui.screens.cleanUri
import java.util.Calendar

enum class SmsAttachOption {
    CONTACT,
    LOCATION,
    SCHEDULE,
    DATE_TIME,
    MEETING,
    RECENT_CALL,
    MY_NUMBER,
    TEMPLATES,
    CLIPBOARD
}

private data class AttachTileSpec(
    val option: SmsAttachOption,
    val label: String,
    val icon: ImageVector,
    val tint: Color,
    val tag: String,
    val enabled: Boolean = true,
    val subtitle: String = ""
)

internal fun readClipboardPlainText(context: Context): String {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return ""
    val item = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0) ?: return ""
    return item.coerceToText(context)?.toString()?.trim().orEmpty()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmsAttachMenuSheet(
    onSelect: (SmsAttachOption) -> Unit,
    onPasteClipboard: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val isDark = isSmsDarkTheme()
    val clipboardText = remember { readClipboardPlainText(context) }

    val tiles = listOf(
        AttachTileSpec(SmsAttachOption.CONTACT, "Contact", Icons.Default.PersonAdd, if (isDark) Color(0xFF60A5FA) else Color(0xFF1565C0), "sms_attach_contact"),
        AttachTileSpec(SmsAttachOption.LOCATION, "Location", Icons.Default.LocationOn, if (isDark) Color(0xFF2DD4BF) else Color(0xFF00897B), "sms_attach_location"),
        AttachTileSpec(SmsAttachOption.SCHEDULE, "Schedule", Icons.Default.ScheduleSend, if (isDark) Color(0xFF34D399) else Color(0xFF00796B), "sms_attach_schedule"),
        AttachTileSpec(SmsAttachOption.DATE_TIME, "Date & Time", Icons.Default.Event, if (isDark) Color(0xFFFB923C) else Color(0xFFEF6C00), "sms_attach_datetime"),
        AttachTileSpec(SmsAttachOption.MEETING, "Meeting", Icons.Default.Schedule, if (isDark) Color(0xFFC4B5FD) else Color(0xFF5E35B1), "sms_attach_meeting"),
        AttachTileSpec(SmsAttachOption.RECENT_CALL, "Recent Call", Icons.Default.History, if (isDark) Color(0xFF38BDF8) else Color(0xFF0277BD), "sms_attach_recent"),
        AttachTileSpec(SmsAttachOption.MY_NUMBER, "My Number", Icons.Default.SimCard, if (isDark) Color(0xFF4ADE80) else Color(0xFF2E7D32), "sms_attach_my_number"),
        AttachTileSpec(SmsAttachOption.TEMPLATES, "Templates", Icons.Default.FormatQuote, if (isDark) Color(0xFFF472B6) else Color(0xFFAD1457), "sms_attach_templates"),
        AttachTileSpec(
            option = SmsAttachOption.CLIPBOARD,
            label = "Clipboard",
            icon = Icons.Default.ContentPaste,
            tint = if (isDark) Color(0xFFCBD5E1) else Color(0xFF455A64),
            tag = "sms_attach_clipboard",
            enabled = clipboardText.isNotEmpty(),
            subtitle = if (clipboardText.isNotEmpty()) clipboardText.take(18) else "Empty"
        )
    )

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = smsSheetContainerColor(),
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.testTag("sms_attach_menu_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Insert into Message",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            tiles.chunked(3).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowItems.forEach { tile ->
                        val alpha = if (tile.enabled) 1f else if (isDark) 0.52f else 0.45f
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 84.dp)
                                .clickable(enabled = tile.enabled) {
                                    onDismiss()
                                    if (tile.option == SmsAttachOption.CLIPBOARD) {
                                        onPasteClipboard(clipboardText)
                                    } else {
                                        onSelect(tile.option)
                                    }
                                }
                                .padding(vertical = 6.dp)
                                .testTag(tile.tag),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = tile.tint.copy(alpha = (if (isDark) 0.20f else 0.14f) * alpha),
                                border = BorderStroke(1.dp, tile.tint.copy(alpha = (if (isDark) 0.44f else 0.25f) * alpha)),
                                modifier = Modifier.size(52.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = tile.icon,
                                        contentDescription = tile.label,
                                        tint = tile.tint.copy(alpha = alpha),
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                            Text(
                                text = tile.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
                                maxLines = 1,
                                textAlign = TextAlign.Center,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (tile.subtitle.isNotEmpty()) {
                                Text(
                                    text = tile.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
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
fun DateTimeInsertSheet(
    onInsertText: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var selectedMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var includeDate by remember { mutableStateOf(true) }
    var includeTime by remember { mutableStateOf(true) }

    val preview = remember(selectedMs, includeDate, includeTime) {
        SmsInsertFormatters.formatDateTime(selectedMs, includeDate, includeTime)
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = smsSheetContainerColor(),
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Insert Date & Time", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = false,
                        onClick = { selectedMs = System.currentTimeMillis() },
                        label = { Text("Now") },
                        colors = smsFilterChipColors(),
                        border = smsFilterChipBorder(false),
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
                item {
                    FilterChip(
                        selected = false,
                        onClick = {
                            selectedMs = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }.timeInMillis
                        },
                        label = { Text("Tomorrow") },
                        colors = smsFilterChipColors(),
                        border = smsFilterChipBorder(false),
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
                item {
                    FilterChip(
                        selected = false,
                        onClick = {
                            selectedMs = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 7) }.timeInMillis
                        },
                        label = { Text("Next week") },
                        colors = smsFilterChipColors(),
                        border = smsFilterChipBorder(false),
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        val cal = Calendar.getInstance().apply { timeInMillis = selectedMs }
                        DatePickerDialog(
                            context,
                            { _, y, m, d ->
                                cal.set(Calendar.YEAR, y)
                                cal.set(Calendar.MONTH, m)
                                cal.set(Calendar.DAY_OF_MONTH, d)
                                selectedMs = cal.timeInMillis
                                includeDate = true
                            },
                            cal.get(Calendar.YEAR),
                            cal.get(Calendar.MONTH),
                            cal.get(Calendar.DAY_OF_MONTH)
                        ).show()
                    },
                    border = smsOutlinedButtonBorder(),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) { Text("Pick Date") }
                OutlinedButton(
                    onClick = {
                        val cal = Calendar.getInstance().apply { timeInMillis = selectedMs }
                        TimePickerDialog(
                            context,
                            { _, h, min ->
                                cal.set(Calendar.HOUR_OF_DAY, h)
                                cal.set(Calendar.MINUTE, min)
                                selectedMs = cal.timeInMillis
                                includeTime = true
                            },
                            cal.get(Calendar.HOUR_OF_DAY),
                            cal.get(Calendar.MINUTE),
                            false
                        ).show()
                    },
                    border = smsOutlinedButtonBorder(),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) { Text("Pick Time") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = includeDate,
                    onClick = { if (includeTime || !includeDate) includeDate = !includeDate },
                    label = { Text("Include date") },
                    colors = smsFilterChipColors(),
                    border = smsFilterChipBorder(includeDate),
                    modifier = Modifier.heightIn(min = 48.dp)
                )
                FilterChip(
                    selected = includeTime,
                    onClick = { if (includeDate || !includeTime) includeTime = !includeTime },
                    label = { Text("Include time") },
                    colors = smsFilterChipColors(),
                    border = smsFilterChipBorder(includeTime),
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = smsSheetCardColor(),
                border = BorderStroke(1.dp, smsDividerColor()),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = preview,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(14.dp)
                )
            }
            Button(
                onClick = {
                    if (preview.isNotEmpty()) {
                        onInsertText(preview)
                        onDismiss()
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) { Text("Insert") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeetingInsertSheet(
    onInsertText: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var title by remember { mutableStateOf("") }
    var place by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var whenMs by remember {
        mutableLongStateOf(Calendar.getInstance().apply { add(Calendar.HOUR_OF_DAY, 1); set(Calendar.MINUTE, 0) }.timeInMillis)
    }
    val whenText = remember(whenMs) { SmsInsertFormatters.formatDateTime(whenMs, true, true) }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = smsSheetContainerColor(),
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Insert Meeting Invite", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Title / Topic") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = smsFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        val cal = Calendar.getInstance().apply { timeInMillis = whenMs }
                        DatePickerDialog(
                            context,
                            { _, y, m, d ->
                                cal.set(Calendar.YEAR, y)
                                cal.set(Calendar.MONTH, m)
                                cal.set(Calendar.DAY_OF_MONTH, d)
                                whenMs = cal.timeInMillis
                            },
                            cal.get(Calendar.YEAR),
                            cal.get(Calendar.MONTH),
                            cal.get(Calendar.DAY_OF_MONTH)
                        ).show()
                    },
                    border = smsOutlinedButtonBorder(),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) { Text("Date") }
                OutlinedButton(
                    onClick = {
                        val cal = Calendar.getInstance().apply { timeInMillis = whenMs }
                        TimePickerDialog(
                            context,
                            { _, h, min ->
                                cal.set(Calendar.HOUR_OF_DAY, h)
                                cal.set(Calendar.MINUTE, min)
                                whenMs = cal.timeInMillis
                            },
                            cal.get(Calendar.HOUR_OF_DAY),
                            cal.get(Calendar.MINUTE),
                            false
                        ).show()
                    },
                    border = smsOutlinedButtonBorder(),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) { Text("Time") }
            }
            Text("When: $whenText", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(
                value = place,
                onValueChange = { place = it },
                label = { Text("Location or link (optional)") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = smsFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Note (optional)") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = smsFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = {
                    onInsertText(SmsInsertFormatters.formatMeetingText(title, whenText, place, notes))
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) { Text("Insert Invite") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecentCallAsTextPickerSheet(
    callLog: List<CallLogEntry>,
    onInsertText: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val recentUnique = remember(callLog) {
        val seen = HashSet<String>()
        callLog.mapNotNull { entry ->
            val number = cleanUri(entry.remoteUri).ifBlank { entry.remoteUri.trim() }
            val key = SmsAddressMatcher.normalizeKey(number)
            if (key.isEmpty() || !seen.add(key)) null else entry to number
        }.take(40)
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = smsSheetContainerColor(),
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp)
        ) {
            Text("Insert Recent Call Number", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            if (recentUnique.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("No recent calls yet", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn {
                    items(recentUnique, key = { it.first.id }) { (entry, number) ->
                        val label = entry.remoteDisplayName.trim().takeIf {
                            it.isNotEmpty() && !SmsAddressMatcher.matches(it, number)
                        } ?: ""
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val text = ContactTextFormatter.formatContactAsText(
                                        name = label,
                                        numbers = listOf(number)
                                    )
                                    onInsertText(text)
                                    onDismiss()
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ContactAvatar(name = label.ifBlank { number }, size = 40.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = label.ifBlank { number },
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (label.isNotEmpty()) "$number · ${formatSmsRelativeTime(entry.timestampMs)}" else formatSmsRelativeTime(entry.timestampMs),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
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
fun MyNumberInsertSheet(
    simLines: List<SimLine>,
    selectedSim: SimLine?,
    onInsertText: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val simNumberCandidates = remember(simLines) {
        simLines.mapNotNull { sim ->
            val num = SmsInsertFormatters.extractPhoneNumberCandidate(sim.subtitle)
                ?: SmsInsertFormatters.extractPhoneNumberCandidate(sim.label)
            if (num != null) Triple(sim, sim.slotIndex?.let { "SIM ${it + 1}" } ?: sim.label, num) else null
        }
    }
    var customNumber by remember(selectedSim, simNumberCandidates) {
        val defaultNum = simNumberCandidates.firstOrNull { it.first.id == selectedSim?.id }?.third
            ?: simNumberCandidates.firstOrNull()?.third.orEmpty()
        mutableStateOf(defaultNum)
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = smsSheetContainerColor(),
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Share My Phone Number", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (simNumberCandidates.isNotEmpty()) {
                simNumberCandidates.forEach { (_, slotLabel, num) ->
                    Surface(
                        onClick = {
                            onInsertText(SmsInsertFormatters.formatMyNumberText(num, slotLabel))
                            onDismiss()
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = smsSheetCardColor(),
                        border = BorderStroke(1.dp, smsDividerColor()),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Default.SimCard, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(slotLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(num, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
            OutlinedTextField(
                value = customNumber,
                onValueChange = { customNumber = it },
                label = { Text(if (simNumberCandidates.isEmpty()) "Enter your phone number" else "Or enter a different number") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = smsFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = {
                    val slotLabel = selectedSim?.slotIndex?.let { "SIM ${it + 1}" }.orEmpty()
                    onInsertText(SmsInsertFormatters.formatMyNumberText(customNumber, slotLabel))
                    onDismiss()
                },
                enabled = customNumber.filter(Char::isDigit).length >= 6,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) { Text("Insert Number") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmsTemplatesSheet(
    onInsertText: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val categories = remember { listOf("All") + SmsInsertFormatters.defaultTemplates.map { it.category }.distinct() }
    var selectedCategory by remember { mutableStateOf("All") }
    val filtered = remember(selectedCategory) {
        if (selectedCategory == "All") SmsInsertFormatters.defaultTemplates
        else SmsInsertFormatters.defaultTemplates.filter { it.category == selectedCategory }
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = smsSheetContainerColor(),
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Quick Templates", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(categories) { category ->
                    FilterChip(
                        selected = selectedCategory == category,
                        onClick = { selectedCategory = category },
                        label = { Text(category) },
                        colors = smsFilterChipColors(),
                        border = smsFilterChipBorder(selectedCategory == category),
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }
            LazyColumn {
                items(filtered) { item ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onInsertText(item.text)
                                onDismiss()
                            }
                            .padding(vertical = 12.dp, horizontal = 4.dp)
                    ) {
                        Text(item.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Text(item.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    HorizontalDivider(color = smsDividerColor())
                }
            }
        }
    }
}
