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

    @Test
    fun resolveCdrBaseUrlsForAccount_usesProxyFallbackAndStripsTransport() {
        assertEquals(
            listOf("https://sip.amarip.net", "https://billing.amarip.net"),
            SipCdrSyncClient.resolveCdrBaseUrlsForAccount("custom.local", "sip:103.170.231.10:5060;transport=udp")
        )
        assertEquals(
            listOf("https://billing.webvoice.net"),
            SipCdrSyncClient.resolveCdrBaseUrlsForAccount("", "103.129.202.202:5060")
        )
    }

    @Test
    fun extractJwtToken_supportsNestedAndOpaqueTokens() {
        val opaque = "opaque_bearer_token_1234567890"
        assertEquals(opaque, SipCdrSyncClient.extractJwtToken("""{"data":{"auth":{"jwt_token":"$opaque"}}}"""))
        assertEquals(opaque, SipCdrSyncClient.extractJwtToken("""{"auth_token":"Bearer $opaque"}"""))
    }

    @Test
    fun parseCdrResponse_handlesNestedDataRecordsTopLevelArrayAndAliases() {
        val nestedJson = """
            {
              "data": {
                "records": [
                  {
                    "uuid": "u-nested-1",
                    "src": "+8801711223344",
                    "dst": "09649375465",
                    "disposition": "NO ANSWER",
                    "sip_code": 487,
                    "created_at": "2026-12-20 17:13:22",
                    "billsec": 0,
                    "direction": "inbound"
                  }
                ]
              }
            }
        """.trimIndent()
        val nestedRecords = SipCdrSyncClient.parseCdrResponse(nestedJson)
        assertEquals(1, nestedRecords.size)
        assertEquals("u-nested-1", nestedRecords[0].callUuid)
        assertEquals("inbound", nestedRecords[0].direction)
        assertTrue(SipCdrSyncClient.isMissedIncomingCall(nestedRecords[0], "09649375465"))

        val arrayJson = """
            [
              {
                "id": "u-arr-1",
                "from_number": "01811223344",
                "to_number": "did_alias",
                "status": "unknown",
                "hangup_cause": "originator_cancel",
                "timestamp": "1766250802",
                "duration": 0,
                "direction": "incoming"
              }
            ]
        """.trimIndent()
        val arrayRecords = SipCdrSyncClient.parseCdrResponse(arrayJson)
        assertEquals(1, arrayRecords.size)
        assertEquals(1766250802000L, arrayRecords[0].timestampMs)
        assertTrue(SipCdrSyncClient.isMissedIncomingCall(arrayRecords[0], "09649375465"))
    }

    @Test
    fun parseCdrTimestampMs_supportsSpaceOffsetAndEpoch() {
        val expected = Instant.parse("2026-12-20T17:13:22Z").toEpochMilli()
        assertEquals(expected, SipCdrSyncClient.parseCdrTimestampMs("2026-12-20 17:13:22"))
        assertEquals(expected, SipCdrSyncClient.parseCdrTimestampMs("2026-12-20T23:13:22+0600"))
        assertEquals(expected, SipCdrSyncClient.parseCdrTimestampMs((expected / 1000L).toString()))
        assertEquals(expected, SipCdrSyncClient.parseCdrTimestampMs(expected.toString()))
    }

    @Test
    fun buildCdrUrl_defaultsToPerPage100() {
        val url = SipCdrSyncClient.buildCdrUrl(
            baseUrl = "https://billing.webvoice.net/",
            dateFromUtc = "2026-12-20T00:00",
            dateToUtc = "2026-12-22T23:59"
        )
        assertTrue(url.contains("per_page=100"))
        assertTrue(url.startsWith("https://billing.webvoice.net/api/cdr?"))
    }

    @Test
    fun filterUnseenMissedCalls_collapsesDuplicateBurstLegsForSameCaller() {
        val baseMs = Instant.parse("2026-12-27T10:00:00Z").toEpochMilli()
        val burstRecords = (0 until 6).map { idx ->
            SipCdrRecord(
                callUuid = "leg-$idx",
                callerNumber = if (idx % 2 == 0) "+8801729752392" else "01729752392",
                calleeNumber = "09649375465",
                status = "no_answer",
                sipStatusCode = 487,
                hangupCause = "trunk_cancel",
                startTimeIso = "2026-12-27T10:00:0${idx}Z",
                timestampMs = baseMs + (idx * 2_000L), // 6 retry legs within 10s
                durationSeconds = 0L,
                clientName = "test",
                gatewayName = "gw-$idx",
                direction = "inbound"
            )
        } + SipCdrRecord(
            callUuid = "later-call",
            callerNumber = "01729752392",
            calleeNumber = "09649375465",
            status = "no_answer",
            sipStatusCode = 487,
            hangupCause = "trunk_cancel",
            startTimeIso = "2026-12-27T10:02:00Z",
            timestampMs = baseMs + 120_000L, // distinct missed call 2 minutes later
            durationSeconds = 0L,
            clientName = "test",
            gatewayName = "gw-later",
            direction = "inbound"
        )

        val unseen = SipCdrSyncClient.filterUnseenMissedCalls(
            records = burstRecords,
            accountId = "acc1",
            lineLabel = "AmarIP",
            accountUsername = "09649375465",
            existingLogs = emptyList(),
            notifiedUuids = emptySet(),
            lookbackSinceMs = baseMs - 60_000L
        )
        assertEquals(2, unseen.size)
        assertEquals("later-call", unseen[0].callUuid)
        assertEquals("leg-5", unseen[1].callUuid)
    }
}
