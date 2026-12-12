package com.ipdial.data.backup

import com.google.gson.JsonObject
import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallLogEntry
import com.ipdial.data.model.CallTransport
import com.ipdial.data.model.PreferredCodec
import com.ipdial.data.model.RegStatus
import com.ipdial.data.model.SipAccount
import com.ipdial.data.model.Transport
import com.ipdial.data.scheduler.ScheduledCall
import com.ipdial.data.scheduler.ScheduledCallStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveBackupSerializationTest {

    @Test
    fun `portable backup roundtrip preserves settings accounts scheduled calls and history`() {
        val settings = JsonObject().apply {
            addProperty("themeMode", "Dark")
            addProperty("turnPassword", "turnSecret!")
            addProperty("notifyBackOnlineEnabled", true)
            addProperty("pushCallEnabled", true)
        }
        val accounts = listOf(
            SipAccount(
                id = "acc-1",
                label = "Office",
                username = "1001",
                password = "sipPassword123",
                domain = "sip.example.com",
                port = 5060,
                transport = Transport.UDP,
                codec = PreferredCodec.G711U,
                regStatus = RegStatus.REGISTERED,
                regStatusText = "Registered (200 OK)"
            )
        )
        val scheduled = listOf(
            ScheduledCall(
                id = "sched-1",
                contactName = "Alice",
                phoneNumber = "+8801700000000",
                scheduledAtMs = 1_900_000_000_000L,
                note = "Follow-up",
                status = ScheduledCallStatus.PENDING
            )
        )
        val history = listOf(
            CallLogEntry(
                id = "call-1",
                accountId = "acc-1",
                remoteUri = "sip:1002@sip.example.com",
                remoteDisplayName = "Bob",
                direction = CallDirection.INCOMING,
                timestampMs = 1_800_000_000_000L,
                durationSeconds = 42L,
                transport = CallTransport.SIP
            )
        )

        val json = BackupManager.buildPortableBackupJson(
            appVersion = "2.5.0",
            createdAtMs = 1_750_000_000_000L,
            settingsJson = settings,
            accounts = accounts,
            includeSipPasswords = true,
            scheduledCalls = scheduled,
            callHistory = history
        )

        val preview = BackupManager.inspectPortableBackupJson(json)
        assertNotNull(preview)
        assertTrue(preview!!.hasSettings)
        assertEquals(1, preview.sipAccountsCount)
        assertTrue(preview.includesSipPasswords)
        assertEquals(1, preview.scheduledCallsCount)
        assertEquals(1, preview.callHistoryCount)

        val parsed = BackupManager.parsePortableBackupJson(json)!!
        assertEquals("sipPassword123", parsed.accounts.single().password)
        assertEquals(RegStatus.UNREGISTERED, parsed.accounts.single().regStatus)
        assertEquals("turnSecret!", parsed.settings!!.get("turnPassword").asString)
        assertEquals("Alice", parsed.scheduledCalls.single().contactName)
        assertEquals("Bob", parsed.callHistory.single().remoteDisplayName)
    }

    @Test
    fun `portable backup scrubs SIP and TURN passwords when includeSipPasswords is false`() {
        val settings = JsonObject().apply {
            addProperty("turnPassword", "turnSecret!")
        }
        val accounts = listOf(
            SipAccount(
                id = "acc-1",
                username = "1001",
                password = "sipPassword123",
                domain = "sip.example.com"
            )
        )

        val json = BackupManager.buildPortableBackupJson(
            appVersion = "2.5.0",
            createdAtMs = 1_750_000_000_000L,
            settingsJson = settings,
            accounts = accounts,
            includeSipPasswords = false,
            scheduledCalls = null,
            callHistory = null
        )

        val preview = BackupManager.inspectPortableBackupJson(json)!!
        assertFalse(preview.includesSipPasswords)
        val parsed = BackupManager.parsePortableBackupJson(json)!!
        assertEquals("", parsed.accounts.single().password)
        assertEquals("", parsed.settings!!.get("turnPassword").asString)
    }
}
