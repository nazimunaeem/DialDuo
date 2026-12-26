package com.ipdial.ui.screens.messages

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ipdial.data.sms.SmsScheduleHelper
import com.ipdial.service.sim.SimLine
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleMessageSheet(
    recipientLabel: String,
    initialText: String,
    selectedSim: SimLine?,
    onSchedule: (messageBody: String, scheduledAtMs: Long) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var body by remember(initialText) { mutableStateOf(initialText) }
    var scheduledAtMs by remember {
        mutableLongStateOf(System.currentTimeMillis() + 30 * 60_000L)
    }
    var validationError by remember { mutableStateOf<String?>(null) }

    val simLabel = selectedSim?.let { sim ->
        val slot = sim.slotIndex?.let { "SIM ${it + 1}" } ?: "SIM"
        if (sim.label.equals(slot, ignoreCase = true)) slot else "$slot · ${sim.label}"
    } ?: "Default SIM"
    val simAccent = simBadgeAccent(selectedSim?.slotIndex)
    val previewTime = remember(scheduledAtMs) { SmsScheduleHelper.formatScheduledShort(scheduledAtMs) }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = smsSheetContainerColor(),
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.testTag("sms_schedule_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Schedule Message",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.SimCard,
                    contentDescription = null,
                    tint = simAccent,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "To $recipientLabel · via $simLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            OutlinedTextField(
                value = body,
                onValueChange = {
                    body = it
                    validationError = null
                },
                label = { Text("Message") },
                placeholder = { Text("Type message to send later") },
                minLines = 2,
                maxLines = 4,
                shape = RoundedCornerShape(16.dp),
                colors = smsFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sms_schedule_message_input")
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = false,
                        onClick = {
                            scheduledAtMs = System.currentTimeMillis() + 30 * 60_000L
                            validationError = null
                        },
                        label = { Text("In 30m") },
                        colors = smsFilterChipColors(),
                        border = smsFilterChipBorder(false),
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
                item {
                    FilterChip(
                        selected = false,
                        onClick = {
                            scheduledAtMs = System.currentTimeMillis() + 60 * 60_000L
                            validationError = null
                        },
                        label = { Text("In 1h") },
                        colors = smsFilterChipColors(),
                        border = smsFilterChipBorder(false),
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
                item {
                    FilterChip(
                        selected = false,
                        onClick = {
                            scheduledAtMs = SmsScheduleHelper.computeTonight8PmMs()
                            validationError = null
                        },
                        label = { Text("Tonight 8 PM") },
                        colors = smsFilterChipColors(),
                        border = smsFilterChipBorder(false),
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
                item {
                    FilterChip(
                        selected = false,
                        onClick = {
                            scheduledAtMs = SmsScheduleHelper.computeTomorrow9AmMs()
                            validationError = null
                        },
                        label = { Text("Tomorrow 9 AM") },
                        colors = smsFilterChipColors(),
                        border = smsFilterChipBorder(false),
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        val cal = Calendar.getInstance().apply { timeInMillis = scheduledAtMs }
                        DatePickerDialog(
                            context,
                            { _, y, m, d ->
                                cal.set(Calendar.YEAR, y)
                                cal.set(Calendar.MONTH, m)
                                cal.set(Calendar.DAY_OF_MONTH, d)
                                scheduledAtMs = cal.timeInMillis
                                validationError = null
                            },
                            cal.get(Calendar.YEAR),
                            cal.get(Calendar.MONTH),
                            cal.get(Calendar.DAY_OF_MONTH)
                        ).apply {
                            datePicker.minDate = System.currentTimeMillis() - 60_000L
                        }.show()
                    },
                    border = smsOutlinedButtonBorder(),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Text("Pick Date")
                }
                OutlinedButton(
                    onClick = {
                        val cal = Calendar.getInstance().apply { timeInMillis = scheduledAtMs }
                        TimePickerDialog(
                            context,
                            { _, h, min ->
                                cal.set(Calendar.HOUR_OF_DAY, h)
                                cal.set(Calendar.MINUTE, min)
                                cal.set(Calendar.SECOND, 0)
                                cal.set(Calendar.MILLISECOND, 0)
                                scheduledAtMs = cal.timeInMillis
                                validationError = null
                            },
                            cal.get(Calendar.HOUR_OF_DAY),
                            cal.get(Calendar.MINUTE),
                            false
                        ).show()
                    },
                    border = smsOutlinedButtonBorder(),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Text("Pick Time")
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = smsSheetCardColor(),
                border = BorderStroke(1.dp, smsDividerColor()),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = previewTime,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            validationError?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Button(
                onClick = {
                    val trimmed = body.trim()
                    when {
                        trimmed.isEmpty() -> validationError = "Enter a message to schedule."
                        !SmsScheduleHelper.isValidFutureTime(scheduledAtMs) ->
                            validationError = "Choose a time in the future."
                        else -> {
                            onSchedule(trimmed, scheduledAtMs)
                            onDismiss()
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("sms_schedule_confirm_button")
            ) {
                Text("Schedule SMS")
            }
        }
    }
}
