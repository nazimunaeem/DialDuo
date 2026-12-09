package com.ipdial.ui.screens.home

import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallLogEntry
import com.ipdial.data.model.CallTransport
import com.ipdial.data.model.Contact
import com.ipdial.data.scheduler.ScheduledCallStatus
import com.ipdial.data.truename.TrueNameEntry
import com.ipdial.ui.screens.buildPrefilledScheduledCallDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class HistorySchedulePrefillTest {

    @Test
    fun resolveHistorySchedulePrefill_prioritizesContactThenTrueNameThenFallbackDisplayName() {
        val entry = CallLogEntry(
            id = "log_1",
            accountId = "sim_1",
            remoteUri = "sip:+8801711000111@sip.example.com",
            remoteDisplayName = "Raw Network Name",
            direction = CallDirection.INCOMING,
            timestampMs = 1_000L,
            transport = CallTransport.SIM,
            lineLabel = "SIM 1"
        )
        val contact = Contact(
            id = "c1",
            name = "Saved Alice",
            numbers = listOf("+8801711000111")
        )
        val trueName = TrueNameEntry(
            normalizedKey = "8801711000111",
            displayNumber = "+8801711000111",
            callerName = "TrueName Alice"
        )

        val fromContact = resolveHistorySchedulePrefill(entry, contact = contact, trueNameEntry = trueName)
        assertEquals("Saved Alice", fromContact.name)
        assertEquals("+8801711000111", fromContact.number)
        assertEquals("sim_1", fromContact.lineId)
        assertEquals("SIM 1", fromContact.lineLabel)

        val fromTrueName = resolveHistorySchedulePrefill(entry, contact = null, trueNameEntry = trueName)
        assertEquals("TrueName Alice", fromTrueName.name)

        val fromLogDisplay = resolveHistorySchedulePrefill(entry, contact = null, trueNameEntry = null)
        assertEquals("Raw Network Name", fromLogDisplay.name)

        val numericOnlyEntry = entry.copy(remoteDisplayName = "+8801711000111")
        val numericPrefill = resolveHistorySchedulePrefill(numericOnlyEntry, contact = null, trueNameEntry = null)
        assertEquals("", numericPrefill.name)
        assertEquals("+8801711000111", numericPrefill.number)
    }

    @Test
    fun buildPrefilledScheduledCallDraft_createsPendingOutgoingDraftWithBlankId() {
        assertNull(
            buildPrefilledScheduledCallDraft(
                name = "Alice",
                number = "   ",
                lineId = "sim_1",
                lineLabel = "SIM 1",
                nowMs = 10_000L
            )
        )

        val draft = buildPrefilledScheduledCallDraft(
            name = " Alice ",
            number = " +8801711000111 ",
            lineId = "sim_1",
            lineLabel = "SIM 1",
            nowMs = 10_000L
        )!!
        assertEquals("", draft.id)
        assertEquals("Alice", draft.contactName)
        assertEquals("+8801711000111", draft.phoneNumber)
        assertEquals(10_000L + 15 * 60_000L, draft.scheduledAtMs)
        assertEquals("sim_1", draft.lineId)
        assertEquals("SIM 1", draft.lineLabel)
        assertEquals(ScheduledCallStatus.PENDING, draft.status)
        assertFalse(draft.isMockIncoming)
    }
}
