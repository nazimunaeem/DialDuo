package com.ipdial.service

import com.ipdial.data.gp.GpLineAccount
import com.ipdial.data.model.RegStatus
import com.ipdial.data.model.SipAccount
import com.ipdial.data.mybl.MyBlSession
import com.ipdial.data.sip.MizuBalanceSource
import com.ipdial.data.sip.MizuParsedBalance
import com.ipdial.data.teletalk.TeletalkLineAccount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SipServiceNotificationBalanceTest {

    @Test
    fun buildServiceNotificationBalanceSummary_returnsNullWhenNoBalancesAvailable() {
        val summary = buildServiceNotificationBalanceSummary(
            accounts = listOf(SipAccount(id = "acc1", label = "KS", username = "09652", domain = "110.76.128.122")),
            detectedSipBalances = emptyMap(),
            cachedSipBalances = emptyMap(),
            myBlSession = MyBlSession(),
            gpLines = emptyList(),
            robiLines = emptyList(),
            cirkleLines = emptyList(),
            teletalkLines = emptyList()
        )
        assertNull(summary)
    }

    @Test
    fun buildServiceNotificationBalanceSummary_formatsSipAndOperatorBalancesWithSipStatusEmojis() {
        val ttJson = """
            {
              "mainBalance": "৳45.50",
              "remainingData": "2.5 GB"
            }
        """.trimIndent()
        val accounts = listOf(
            SipAccount(
                id = "ks",
                label = "KS Network",
                username = "09652",
                domain = "110.76.128.122",
                isEnabled = true,
                regStatus = RegStatus.ERROR,
                regStatusText = "Error (503): Service Unavailable"
            ),
            SipAccount(
                id = "amar",
                label = "AmarIP",
                username = "09600",
                domain = "sip.amarip.net",
                isEnabled = true,
                regStatus = RegStatus.REGISTERED,
                regStatusText = "Registered (200 OK)"
            ),
            SipAccount(
                id = "reg",
                label = "Webvoice",
                username = "09699",
                domain = "sip.webvoice.net",
                isEnabled = true,
                regStatus = RegStatus.REGISTERING
            )
        )
        val summary = buildServiceNotificationBalanceSummary(
            accounts = accounts,
            detectedSipBalances = mapOf(
                "ks" to MizuParsedBalance(amount = 14.24, currency = "BDT", rawText = "14.24", source = MizuBalanceSource.SIP_REGISTER)
            ),
            cachedSipBalances = mapOf("amar" to "৳120.00", "reg" to "৳50.00"),
            myBlSession = MyBlSession(),
            gpLines = listOf(GpLineAccount(id = "gp1", msisdn = "01711000000", lastSummaryJson = """{"mainBalanceText":"৳99.00"}""", lastFetchedAtMs = 1L)),
            robiLines = emptyList(),
            cirkleLines = emptyList(),
            teletalkLines = listOf(TeletalkLineAccount(id = "tt1", msisdn = "01511000000", lastSummaryJson = ttJson, lastFetchedAtMs = 1L)),
            isConnected = true
        )
        assertNotNull(summary)
        val collapsedParts = summary!!.collapsedText.split(" • ")
        assertTrue(collapsedParts.none { it.startsWith("GP:") })
        assertTrue(collapsedParts.any { it.startsWith("TT:") })
        assertTrue(collapsedParts.any { it.startsWith("🔴 KSN ") && !it.startsWith("🔴 KSN:") })
        assertTrue(collapsedParts.any { it.startsWith("🟢 AMA ") && !it.startsWith("🟢 AMA:") })
        assertTrue(collapsedParts.any { it.startsWith("🟠 WEB ") && !it.startsWith("🟠 WEB:") })
        assertEquals(4, summary.expandedLines.size)
        assertTrue(summary.expandedLines.any { it.startsWith("Teletalk:") && it.contains("Data: 2.5 GB") })
        assertTrue(summary.expandedLines.any { it.startsWith("🔴 KSN ") && it.contains("14.24") })
        assertTrue(summary.expandedLines.any { it.startsWith("🟢 AMA ") && it.contains("120") })
        assertTrue(summary.expandedLines.any { it.startsWith("🟠 WEB ") && it.contains("50") })
        assertTrue(summary.unbalancedSipLines.isEmpty())

        val offlineSummary = buildServiceNotificationBalanceSummary(
            accounts = accounts,
            detectedSipBalances = mapOf(
                "ks" to MizuParsedBalance(amount = 14.24, currency = "BDT", rawText = "14.24", source = MizuBalanceSource.SIP_REGISTER)
            ),
            cachedSipBalances = mapOf("amar" to "৳120.00", "reg" to "৳50.00"),
            myBlSession = MyBlSession(),
            gpLines = emptyList(),
            robiLines = emptyList(),
            cirkleLines = emptyList(),
            teletalkLines = listOf(TeletalkLineAccount(id = "tt1", msisdn = "01511000000", lastSummaryJson = ttJson, lastFetchedAtMs = 1L)),
            isConnected = false
        )
        assertNotNull(offlineSummary)
        val offlineParts = offlineSummary!!.collapsedText.split(" • ")
        assertTrue(offlineParts.any { it.startsWith("TT:") })
        assertTrue(offlineParts.any { it.startsWith("🔴 KSN ") })
        assertTrue(offlineParts.any { it.startsWith("🔴 AMA ") })
        assertTrue(offlineParts.any { it.startsWith("🔴 WEB ") })
        assertTrue(offlineSummary.expandedLines.any { it.startsWith("Teletalk:") })
        assertTrue(offlineSummary.expandedLines.any { it.startsWith("🔴 AMA ") })
    }

    @Test
    fun buildServiceNotificationBalanceSummary_tracksEnabledUnbalancedSipLines() {
        val summary = buildServiceNotificationBalanceSummary(
            accounts = listOf(
                SipAccount(
                    id = "amar",
                    label = "AmarIP",
                    username = "09600",
                    domain = "sip.amarip.net",
                    isEnabled = true,
                    regStatus = RegStatus.REGISTERED
                ),
                SipAccount(
                    id = "ks",
                    label = "KS Network",
                    username = "09652",
                    domain = "110.76.128.122",
                    isEnabled = true,
                    regStatus = RegStatus.ERROR,
                    regStatusText = "Error (503): Service Unavailable"
                ),
                SipAccount(
                    id = "off",
                    label = "Old Line",
                    username = "1001",
                    domain = "old.example.com",
                    isEnabled = false,
                    regStatus = RegStatus.UNREGISTERED
                )
            ),
            detectedSipBalances = emptyMap(),
            cachedSipBalances = mapOf("amar" to "৳120.00"),
            myBlSession = MyBlSession(),
            gpLines = emptyList(),
            robiLines = emptyList(),
            cirkleLines = emptyList(),
            teletalkLines = emptyList(),
            isConnected = true
        )
        assertNotNull(summary)
        assertEquals(listOf("🔴 KSN"), summary!!.unbalancedSipLines)
    }

    @Test
    fun buildServiceNotificationBalanceSummary_respectsCustomizedSelectionsForCollapsedLine() {
        val ttJson = """
            {
              "mainBalance": "৳45.50",
              "remainingData": "2.5 GB"
            }
        """.trimIndent()
        val summary = buildServiceNotificationBalanceSummary(
            accounts = listOf(
                SipAccount(
                    id = "ks",
                    label = "KS",
                    username = "09652",
                    domain = "110.76.128.122",
                    isEnabled = true,
                    regStatus = RegStatus.REGISTERED
                )
            ),
            detectedSipBalances = mapOf(
                "ks" to MizuParsedBalance(amount = 14.24, currency = "BDT", rawText = "14.24", source = MizuBalanceSource.SIP_REGISTER)
            ),
            cachedSipBalances = emptyMap(),
            myBlSession = MyBlSession(),
            gpLines = emptyList(),
            robiLines = emptyList(),
            cirkleLines = emptyList(),
            teletalkLines = listOf(TeletalkLineAccount(id = "tt1", msisdn = "01511000000", lastSummaryJson = ttJson, lastFetchedAtMs = 1L)),
            selectedKeys = setOf("teletalk:tt1:DATA", "sip:ks:MAIN"),
            isCustomized = true,
            isConnected = true
        )
        assertNotNull(summary)
        assertTrue(summary!!.collapsedText.startsWith("TT Data: 2.5G • 🟢 KS "))
        assertEquals(2, summary.expandedLines.size)
        assertTrue(summary.expandedLines.any { it.startsWith("Teletalk:") })
        assertTrue(summary.expandedLines.any { it.startsWith("🟢 KS ") })
    }

    @Test
    fun formatServiceNotificationSipStatus_mapsCommonRegistrationStates() {
        fun acc(
            status: RegStatus,
            text: String = "",
            enabled: Boolean = true
        ) = SipAccount(
            id = "a1",
            label = "AmarIP",
            username = "09600",
            domain = "sip.amarip.net",
            isEnabled = enabled,
            regStatus = status,
            regStatusText = text
        )

        assertEquals("Disabled", formatServiceNotificationSipStatus(acc(RegStatus.UNREGISTERED, enabled = false)))
        assertEquals("Online", formatServiceNotificationSipStatus(acc(RegStatus.REGISTERED, "Registered (200 OK)")))
        assertEquals("Registering…", formatServiceNotificationSipStatus(acc(RegStatus.REGISTERING, "Registering...")))
        assertEquals("Waiting…", formatServiceNotificationSipStatus(acc(RegStatus.UNREGISTERED)))
        assertEquals("Offline", formatServiceNotificationSipStatus(acc(RegStatus.UNREGISTERED), isConnected = false))
        assertEquals("Offline", formatServiceNotificationSipStatus(acc(RegStatus.ERROR, "Offline (no internet)")))
        assertEquals("Server busy (503)", formatServiceNotificationSipStatus(acc(RegStatus.ERROR, "Error (503): Service Unavailable")))
        assertEquals("Server busy (486)", formatServiceNotificationSipStatus(acc(RegStatus.ERROR, "Error (486): Busy Here")))
        assertEquals("Unavailable (502)", formatServiceNotificationSipStatus(acc(RegStatus.ERROR, "Error (502): Bad Gateway")))
        assertEquals("Unavailable (timeout)", formatServiceNotificationSipStatus(acc(RegStatus.ERROR, "Error (408): Request Timeout")))
        assertEquals("Auth failed (403)", formatServiceNotificationSipStatus(acc(RegStatus.ERROR, "Error (403): Forbidden")))
        assertEquals("DNS error", formatServiceNotificationSipStatus(acc(RegStatus.ERROR, "DNS resolution failed")))
    }

    @Test
    fun buildServiceNotificationRegistrationSummary_handlesEmptyDisabledSingleAndMultipleAccounts() {
        val empty = buildServiceNotificationRegistrationSummary(emptyList(), isConnected = true)
        assertEquals("No SIP accounts", empty.collapsedText)
        assertEquals("", empty.headerBadge)
        assertTrue(empty.expandedLines.isEmpty())

        val disabled = buildServiceNotificationRegistrationSummary(
            listOf(SipAccount(id = "a1", label = "AmarIP", username = "09600", domain = "sip.amarip.net", isEnabled = false)),
            isConnected = true
        )
        assertEquals("SIP disabled", disabled.collapsedText)
        assertEquals("", disabled.headerBadge)
        assertTrue(disabled.expandedLines.isEmpty())

        val singleOnline = buildServiceNotificationRegistrationSummary(
            listOf(
                SipAccount(
                    id = "a1",
                    label = "AmarIP",
                    username = "09600",
                    domain = "sip.amarip.net",
                    isEnabled = true,
                    regStatus = RegStatus.REGISTERED,
                    regStatusText = "Registered (200 OK)"
                )
            ),
            isConnected = true
        )
        assertEquals("🟢 AmarIP", singleOnline.collapsedText)
        assertEquals("🟢 1/1", singleOnline.headerBadge)
        assertTrue(singleOnline.expandedLines.isEmpty())

        val singleError = buildServiceNotificationRegistrationSummary(
            listOf(
                SipAccount(
                    id = "a1",
                    label = "AmarIP",
                    username = "09600",
                    domain = "sip.amarip.net",
                    isEnabled = true,
                    regStatus = RegStatus.ERROR,
                    regStatusText = "Error (503): Service Unavailable"
                )
            ),
            isConnected = true
        )
        assertEquals("🔴 AmarIP · Server busy (503)", singleError.collapsedText)
        assertTrue(singleError.expandedLines.isEmpty())

        val singleOffline = buildServiceNotificationRegistrationSummary(
            listOf(
                SipAccount(
                    id = "a1",
                    label = "AmarIP",
                    username = "09600",
                    domain = "sip.amarip.net",
                    isEnabled = true,
                    regStatus = RegStatus.ERROR,
                    regStatusText = "Offline (no internet)"
                )
            ),
            isConnected = false
        )
        assertEquals("🔴 Offline", singleOffline.collapsedText)
        assertEquals("🔴 Offline", singleOffline.headerBadge)
        assertTrue(singleOffline.expandedLines.isEmpty())

        val multiPartial = buildServiceNotificationRegistrationSummary(
            listOf(
                SipAccount(
                    id = "a1",
                    label = "AmarIP",
                    username = "09600",
                    domain = "sip.amarip.net",
                    isEnabled = true,
                    regStatus = RegStatus.REGISTERED,
                    regStatusText = "Registered (200 OK)"
                ),
                SipAccount(
                    id = "a2",
                    label = "KS Network",
                    username = "09652",
                    domain = "110.76.128.122",
                    isEnabled = true,
                    regStatus = RegStatus.ERROR,
                    regStatusText = "Error (503): Service Unavailable"
                )
            ),
            isConnected = true
        )
        assertEquals("🟢 AmarIP  🔴 KS Network", multiPartial.collapsedText)
        assertEquals(
            listOf("🟢 AmarIP — Online", "🔴 KS Network — Server busy (503)"),
            multiPartial.expandedLines
        )

        val duplicateLabels = buildServiceNotificationRegistrationSummary(
            listOf(
                SipAccount(
                    id = "a1",
                    label = "Office",
                    username = "1001",
                    domain = "pbx.example.com",
                    isEnabled = true,
                    regStatus = RegStatus.REGISTERED
                ),
                SipAccount(
                    id = "a2",
                    label = "Office",
                    username = "1002",
                    domain = "pbx.example.com",
                    isEnabled = true,
                    regStatus = RegStatus.REGISTERING
                )
            ),
            isConnected = true
        )
        assertEquals("🟢 1001  🟠 1002", duplicateLabels.collapsedText)
        assertEquals(
            listOf("🟢 Office (1001) — Online", "🟠 Office (1002) — Registering…"),
            duplicateLabels.expandedLines
        )

        val allRegistering = buildServiceNotificationRegistrationSummary(
            listOf(
                SipAccount(id = "a1", label = "Line 1", username = "1001", domain = "pbx.example.com", isEnabled = true, regStatus = RegStatus.REGISTERING),
                SipAccount(id = "a2", label = "Line 2", username = "1002", domain = "pbx.example.com", isEnabled = true, regStatus = RegStatus.REGISTERING)
            ),
            isConnected = true
        )
        assertEquals("🟠 Registering", allRegistering.headerBadge)
        assertEquals("🟠 Line 1  🟠 Line 2", allRegistering.collapsedText)

        val fourMixed = buildServiceNotificationRegistrationSummary(
            listOf(
                SipAccount(id = "a1", label = "L1", username = "1", domain = "d", isEnabled = true, regStatus = RegStatus.REGISTERED),
                SipAccount(id = "a2", label = "L2", username = "2", domain = "d", isEnabled = true, regStatus = RegStatus.REGISTERED),
                SipAccount(id = "a3", label = "L3", username = "3", domain = "d", isEnabled = true, regStatus = RegStatus.REGISTERING),
                SipAccount(id = "a4", label = "L4", username = "4", domain = "d", isEnabled = true, regStatus = RegStatus.ERROR)
            ),
            isConnected = true
        )
        assertEquals("🟢 2/4 · 🟠 1 · 🔴 1", fourMixed.collapsedText)
        assertEquals(4, fourMixed.expandedLines.size)
    }

    @Test
    fun formatServiceNotificationSipStatusEmoji_mapsStates() {
        fun acc(status: RegStatus, enabled: Boolean = true) = SipAccount(
            id = "a1",
            label = "AmarIP",
            username = "09600",
            domain = "sip.amarip.net",
            isEnabled = enabled,
            regStatus = status
        )

        assertEquals("🟢", formatServiceNotificationSipStatusEmoji(acc(RegStatus.REGISTERED)))
        assertEquals("🟠", formatServiceNotificationSipStatusEmoji(acc(RegStatus.REGISTERING)))
        assertEquals("🔴", formatServiceNotificationSipStatusEmoji(acc(RegStatus.UNREGISTERED)))
        assertEquals("🔴", formatServiceNotificationSipStatusEmoji(acc(RegStatus.ERROR)))
        assertEquals("🔴", formatServiceNotificationSipStatusEmoji(acc(RegStatus.REGISTERED, enabled = false)))
        assertEquals("🔴", formatServiceNotificationSipStatusEmoji(acc(RegStatus.REGISTERED), isConnected = false))
    }

    @Test
    fun extractDialableNumberFromSipTarget_parsesCommonFormatsAndRejectsUnknown() {
        assertEquals("01712345678", extractDialableNumberFromSipTarget("sip:01712345678@sip.amarip.net"))
        assertEquals("+8801712345678", extractDialableNumberFromSipTarget("<sip:+8801712345678@110.76.128.122;user=phone>"))
        assertEquals("1001", extractDialableNumberFromSipTarget("sips:1001@pbx.example.com?header=1"))
        assertEquals("01712345678", extractDialableNumberFromSipTarget("tel:01712345678"))
        assertEquals("01712345678", extractDialableNumberFromSipTarget("01712345678"))
        assertEquals("", extractDialableNumberFromSipTarget("sip:anonymous@sip.amarip.net"))
        assertEquals("", extractDialableNumberFromSipTarget("Unknown"))
        assertEquals("", extractDialableNumberFromSipTarget("   "))
    }

    @Test
    fun resolveMissedCallDialNumber_prefersUriAndSafelyFallsBackToNumericCallerName() {
        assertEquals(
            "01712345678",
            resolveMissedCallDialNumber("sip:01712345678@sip.amarip.net", "Alice")
        )
        assertEquals(
            "01712345678",
            resolveMissedCallDialNumber("sip:anonymous@sip.amarip.net", "01712345678")
        )
        assertEquals(
            "",
            resolveMissedCallDialNumber("sip:anonymous@sip.amarip.net", "Alice 2")
        )
    }

    @Test
    fun formatServiceNotificationSipStatus_mapsCommonRegistrationStates() {
        fun acc(
            status: RegStatus,
            text: String = "",
            enabled: Boolean = true
        ) = SipAccount(
            id = "a1",
            label = "AmarIP",
            username = "09600",
            domain = "sip.amarip.net",
            isEnabled = enabled,
            regStatus = status,
            regStatusText = text
        )

        assertEquals("Disabled", formatServiceNotificationSipStatus(acc(RegStatus.UNREGISTERED, enabled = false)))
        assertEquals("Online", formatServiceNotificationSipStatus(acc(RegStatus.REGISTERED, "Registered (200 OK)")))
        assertEquals("Registering…", formatServiceNotificationSipStatus(acc(RegStatus.REGISTERING, "Registering...")))
        assertEquals("Waiting…", formatServiceNotificationSipStatus(acc(RegStatus.UNREGISTERED)))
        assertEquals("Offline", formatServiceNotificationSipStatus(acc(RegStatus.UNREGISTERED), isConnected = false))
        assertEquals("Offline", formatServiceNotificationSipStatus(acc(RegStatus.ERROR, "Offline (no internet)")))
        assertEquals("Server busy (503)", formatServiceNotificationSipStatus(acc(RegStatus.ERROR, "Error (503): Service Unavailable")))
        assertEquals("Server busy (486)", formatServiceNotificationSipStatus(acc(RegStatus.ERROR, "Error (486): Busy Here")))
        assertEquals("Unavailable (502)", formatServiceNotificationSipStatus(acc(RegStatus.ERROR, "Error (502): Bad Gateway")))
        assertEquals("Unavailable (timeout)", formatServiceNotificationSipStatus(acc(RegStatus.ERROR, "Error (408): Request Timeout")))
        assertEquals("Auth failed (403)", formatServiceNotificationSipStatus(acc(RegStatus.ERROR, "Error (403): Forbidden")))
        assertEquals("DNS error", formatServiceNotificationSipStatus(acc(RegStatus.ERROR, "DNS resolution failed")))
    }

    @Test
    fun buildServiceNotificationRegistrationSummary_handlesEmptyDisabledSingleAndMultipleAccounts() {
        val empty = buildServiceNotificationRegistrationSummary(emptyList(), isConnected = true)
        assertEquals("No active SIP accounts", empty.collapsedText)
        assertEquals("No SIP accounts", empty.headerBadge)

        val disabled = buildServiceNotificationRegistrationSummary(
            listOf(SipAccount(id = "a1", label = "AmarIP", username = "09600", domain = "sip.amarip.net", isEnabled = false)),
            isConnected = true
        )
        assertEquals("SIP accounts disabled", disabled.collapsedText)
        assertEquals("SIP disabled", disabled.headerBadge)

        val singleOnline = buildServiceNotificationRegistrationSummary(
            listOf(
                SipAccount(
                    id = "a1",
                    label = "AmarIP",
                    username = "09600",
                    domain = "sip.amarip.net",
                    isEnabled = true,
                    regStatus = RegStatus.REGISTERED,
                    regStatusText = "Registered (200 OK)"
                )
            ),
            isConnected = true
        )
        assertEquals("🟢 AmarIP: Online", singleOnline.collapsedText)
        assertEquals("🟢 AmarIP: Online", singleOnline.headerBadge)
        assertEquals(listOf("🟢 AmarIP — Online"), singleOnline.expandedLines)

        val singleOffline = buildServiceNotificationRegistrationSummary(
            listOf(
                SipAccount(
                    id = "a1",
                    label = "AmarIP",
                    username = "09600",
                    domain = "sip.amarip.net",
                    isEnabled = true,
                    regStatus = RegStatus.ERROR,
                    regStatusText = "Offline (no internet)"
                )
            ),
            isConnected = false
        )
        assertEquals("🔴 Offline • No internet", singleOffline.collapsedText)
        assertEquals("🔴 Offline", singleOffline.headerBadge)
        assertEquals(listOf("🔴 AmarIP — Offline"), singleOffline.expandedLines)

        val multiPartial = buildServiceNotificationRegistrationSummary(
            listOf(
                SipAccount(
                    id = "a1",
                    label = "AmarIP",
                    username = "09600",
                    domain = "sip.amarip.net",
                    isEnabled = true,
                    regStatus = RegStatus.REGISTERED,
                    regStatusText = "Registered (200 OK)"
                ),
                SipAccount(
                    id = "a2",
                    label = "KS Network",
                    username = "09652",
                    domain = "110.76.128.122",
                    isEnabled = true,
                    regStatus = RegStatus.ERROR,
                    regStatusText = "Error (503): Service Unavailable"
                )
            ),
            isConnected = true
        )
        assertTrue(multiPartial.collapsedText.contains("🟢 1/2 Online"))
        assertTrue(multiPartial.collapsedText.contains("🔴 KS Network: Server busy (503)"))
        assertEquals(
            listOf("🟢 AmarIP — Online", "🔴 KS Network — Server busy (503)"),
            multiPartial.expandedLines
        )

        val duplicateLabels = buildServiceNotificationRegistrationSummary(
            listOf(
                SipAccount(
                    id = "a1",
                    label = "Office",
                    username = "1001",
                    domain = "pbx.example.com",
                    isEnabled = true,
                    regStatus = RegStatus.REGISTERED
                ),
                SipAccount(
                    id = "a2",
                    label = "Office",
                    username = "1002",
                    domain = "pbx.example.com",
                    isEnabled = true,
                    regStatus = RegStatus.REGISTERING
                )
            ),
            isConnected = true
        )
        assertEquals("🟢 1/2 Online • 🟠 Office: Registering…", duplicateLabels.headerBadge)
        assertEquals(
            listOf("🟢 Office (1001) — Online", "🟠 Office (1002) — Registering…"),
            duplicateLabels.expandedLines
        )

        val allRegistering = buildServiceNotificationRegistrationSummary(
            listOf(
                SipAccount(id = "a1", label = "Line 1", username = "1001", domain = "pbx.example.com", isEnabled = true, regStatus = RegStatus.REGISTERING),
                SipAccount(id = "a2", label = "Line 2", username = "1002", domain = "pbx.example.com", isEnabled = true, regStatus = RegStatus.REGISTERING)
            ),
            isConnected = true
        )
        assertEquals("🟠 Registering (2)…", allRegistering.headerBadge)
        assertEquals("🟠 Registering 2 SIP accounts…", allRegistering.collapsedText)
    }

    @Test
    fun formatServiceNotificationSipStatusEmoji_mapsStates() {
        fun acc(status: RegStatus, enabled: Boolean = true) = SipAccount(
            id = "a1",
            label = "AmarIP",
            username = "09600",
            domain = "sip.amarip.net",
            isEnabled = enabled,
            regStatus = status
        )

        assertEquals("🟢", formatServiceNotificationSipStatusEmoji(acc(RegStatus.REGISTERED)))
        assertEquals("🟠", formatServiceNotificationSipStatusEmoji(acc(RegStatus.REGISTERING)))
        assertEquals("🔴", formatServiceNotificationSipStatusEmoji(acc(RegStatus.UNREGISTERED)))
        assertEquals("🔴", formatServiceNotificationSipStatusEmoji(acc(RegStatus.ERROR)))
        assertEquals("🔴", formatServiceNotificationSipStatusEmoji(acc(RegStatus.REGISTERED, enabled = false)))
        assertEquals("🔴", formatServiceNotificationSipStatusEmoji(acc(RegStatus.REGISTERED), isConnected = false))
    }
}
