package com.ipdial.data.sip

import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallLogEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class SipCdrSyncClientTest {

    private val sampleJson = """
        {
          "data": [
            {
              "id": 60368157,
              "call_uuid": "uuid-outbound-missed",
              "caller_number": "09649375465",
              "callee_number": "01729752392",
              "gateway_name": "IcxMnhIP@180",
              "status": "no_answer",
              "sip_status_code": 487,
              "hangup_cause": "trunk_cancel",
              "start_time": "2026-12-20T17:13:22.667000",
              "duration": 0,
              "client_name": "Md. Nazim Uddin"
            },
            {
              "id": 60367388,
              "call_uuid": "uuid-incoming-missed-recent",
              "caller_number": "+8801729752392",
              "callee_number": "09649375465",
              "gateway_name": "local",
              "status": "no_answer",
              "sip_status_code": 487,
              "hangup_cause": "trunk_cancel",
              "start_time": "2026-12-20T17:08:26.961000",
              "duration": 0,
              "client_name": "mnhincoming"
            },
            {
              "id": 60367352,
              "call_uuid": "uuid-outbound-completed",
              "caller_number": "09649375465",
              "callee_number": "01729752392",
              "gateway_name": "IcxMnhIP@180",
              "status": "completed",
              "sip_status_code": 200,
              "hangup_cause": "switch_bye",
              "start_time": "2026-12-20T17:08:02.121000",
              "duration": 4,
              "client_name": "Md. Nazim Uddin"
            },
            {
              "id": 60367263,
              "call_uuid": "uuid-incoming-missed-offline",
              "caller_number": "+8801729752392",
              "callee_number": "09649375465",
              "gateway_name": "local",
              "status": "no_answer",
              "sip_status_code": 500,
              "hangup_cause": "setup_failure",
              "start_time": "2026-12-20T17:07:11.710000",
              "duration": 0,
              "client_name": "mnhincoming"
            }
          ],
          "total": 4
        }
    """.trimIndent()

    @Test
    fun resolveCdrBaseUrls_mapsAmaripAndWebvoiceHosts() {
        assertEquals(
            listOf("https://sip.amarip.net", "https://billing.amarip.net"),
            SipCdrSyncClient.resolveCdrBaseUrls("sip.amarip.net")
        )
        assertEquals(
            listOf("https://sip.amarip.net", "https://billing.amarip.net"),
            SipCdrSyncClient.resolveCdrBaseUrls("103.170.231.10:5060")
        )
        assertEquals(
            listOf("https://billing.webvoice.net"),
            SipCdrSyncClient.resolveCdrBaseUrls("billing.webvoice.net")
        )
        assertEquals(
            listOf("https://billing.webvoice.net"),
            SipCdrSyncClient.resolveCdrBaseUrls("103.129.202.202")
        )
        assertTrue(SipCdrSyncClient.resolveCdrBaseUrls("sip.otherprovider.com").isEmpty())
    }

    @Test
    fun extractJwtToken_supportsCommonLoginResponseShapes() {
        val fakeJwt = "headerpart.payloadpart.signaturepart"
        assertEquals(fakeJwt, SipCdrSyncClient.extractJwtToken("""{"token":"$fakeJwt"}"""))
        assertEquals(fakeJwt, SipCdrSyncClient.extractJwtToken("""{"access_token":"Bearer $fakeJwt"}"""))
        assertEquals(fakeJwt, SipCdrSyncClient.extractJwtToken("""{"data":{"token":"$fakeJwt"}}"""))
        assertNull(SipCdrSyncClient.extractJwtToken("""{"token":"short"}"""))
        assertNull(SipCdrSyncClient.extractJwtToken("""{"ok":true}"""))
        assertNull(SipCdrSyncClient.extractJwtToken("not-json"))
    }

    @Test
    fun parseCdrTimestampMs_treatsNaiveServerIsoAsUtc() {
        val expected = Instant.parse("2026-12-20T17:13:22.667Z").toEpochMilli()
        assertEquals(expected, SipCdrSyncClient.parseCdrTimestampMs("2026-12-20T17:13:22.667000"))
        assertEquals(expected, SipCdrSyncClient.parseCdrTimestampMs("2026-12-20T17:13:22.667Z"))
        assertNotNull(SipCdrSyncClient.parseCdrTimestampMs("2026-12-20T23:13:22.667+06:00"))
        assertNull(SipCdrSyncClient.parseCdrTimestampMs(""))
    }

    @Test
    fun isMissedIncomingCall_filtersOnlyUnansweredInboundCalls() {
        val records = SipCdrSyncClient.parseCdrResponse(sampleJson)
        assertEquals(4, records.size)
        val matched = records.filter { SipCdrSyncClient.isMissedIncomingCall(it, "09649375465") }
        assertEquals(
            listOf("uuid-incoming-missed-recent", "uuid-incoming-missed-offline"),
            matched.map { it.callUuid }
        )
        assertFalse(SipCdrSyncClient.isMissedIncomingCall(records[0], "09649375465")) // outbound missed
        assertFalse(SipCdrSyncClient.isMissedIncomingCall(records[2], "09649375465")) // outbound completed
    }

    @Test
    fun numbersMatch_normalizesBangladeshCountryPrefixAndSipUri() {
        assertTrue(SipCdrSyncClient.numbersMatch("+8801729752392", "01729752392"))
        assertTrue(SipCdrSyncClient.numbersMatch("sip:+8801729752392@sip.amarip.net", "01729752392"))
        assertTrue(SipCdrSyncClient.numbersMatch("008801729752392", "01729752392"))
        assertFalse(SipCdrSyncClient.numbersMatch("01729752392", "01911000000"))
    }

    @Test
    fun filterUnseenMissedCalls_deduplicatesByLocalHistoryAndNotifiedUuids() {
        val records = SipCdrSyncClient.parseCdrResponse(sampleJson)
        val recentMs = Instant.parse("2026-12-20T17:08:26.961Z").toEpochMilli()
        val offlineMs = Instant.parse("2026-12-20T17:07:11.710Z").toEpochMilli()

        val existingLogs = listOf(
            CallLogEntry(
                id = "local-1",
                remoteUri = "sip:01729752392@sip.amarip.net",
                direction = CallDirection.INCOMING,
                missed = true,
                timestampMs = recentMs + 15_000L // within 90s duplicate window
            )
        )

        val unseen = SipCdrSyncClient.filterUnseenMissedCalls(
            records = records,
            accountId = "acc1",
            lineLabel = "AmarIP",
            accountUsername = "09649375465",
            existingLogs = existingLogs,
            notifiedUuids = emptySet(),
            lookbackSinceMs = offlineMs - 60_000L
        )
        assertEquals(1, unseen.size)
        assertEquals("uuid-incoming-missed-offline", unseen.first().callUuid)
        assertEquals("AmarIP", unseen.first().lineLabel)
        assertEquals("+8801729752392", unseen.first().callerNumber)

        val afterNotified = SipCdrSyncClient.filterUnseenMissedCalls(
            records = records,
            accountId = "acc1",
            lineLabel = "AmarIP",
            accountUsername = "09649375465",
            existingLogs = existingLogs,
            notifiedUuids = setOf("uuid-incoming-missed-offline"),
            lookbackSinceMs = offlineMs - 60_000L
        )
        assertTrue(afterNotified.isEmpty())
    }
}
