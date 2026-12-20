package com.ipdial.service

import com.ipdial.data.gp.GpLineAccount
import com.ipdial.data.model.RegStatus
import com.ipdial.data.model.SipAccount
import com.ipdial.data.mybl.MyBlSession
import com.ipdial.data.sip.MizuBalanceSource
import com.ipdial.data.sip.MizuParsedBalance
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
    fun buildServiceNotificationBalanceSummary_formatsSipAndOperatorBalances() {
        val gpJson = """
            {
              "mainBalanceText": "৳45.50",
              "internetAvailable": "2.5 GB",
              "voiceDisplay": "30 Min",
              "smsDisplay": "10 SMS"
            }
        """.trimIndent()
        val summary = buildServiceNotificationBalanceSummary(
            accounts = listOf(
                SipAccount(id = "ks", label = "KS Network", username = "09652", domain = "110.76.128.122"),
                SipAccount(id = "amar", label = "AmarIP", username = "09600", domain = "sip.amarip.net")
            ),
            detectedSipBalances = mapOf(
                "ks" to MizuParsedBalance(amount = 14.24, currency = "BDT", rawText = "14.24", source = MizuBalanceSource.SIP_REGISTER)
            ),
            cachedSipBalances = mapOf("amar" to "৳120.00"),
            myBlSession = MyBlSession(),
            gpLines = listOf(GpLineAccount(id = "gp1", msisdn = "01711000000", lastSummaryJson = gpJson, lastFetchedAtMs = 1L)),
            robiLines = emptyList(),
            cirkleLines = emptyList(),
            teletalkLines = emptyList()
        )
        assertNotNull(summary)
        assertTrue(summary!!.collapsedText.contains("GP:"))
        assertTrue(summary.collapsedText.contains("KSN:"))
        assertTrue(summary.collapsedText.contains("AMA:"))
        assertEquals(3, summary.expandedLines.size)
        assertTrue(summary.expandedLines.any { it.startsWith("Grameenphone:") && it.contains("Data: 2.5 GB") })
        assertTrue(summary.expandedLines.any { it.startsWith("KS Network:") })
        assertTrue(summary.expandedLines.any { it.startsWith("AmarIP:") && it.contains("120") })
    }

    @Test
    fun buildServiceNotificationBalanceSummary_respectsCustomizedSelectionsForCollapsedLine() {
        val gpJson = """
            {
              "mainBalanceText": "৳45.50",
              "internetAvailable": "2.5 GB",
              "voiceDisplay": "",
              "smsDisplay": ""
            }
        """.trimIndent()
        val summary = buildServiceNotificationBalanceSummary(
            accounts = listOf(SipAccount(id = "ks", label = "KS", username = "09652", domain = "110.76.128.122")),
            detectedSipBalances = mapOf(
                "ks" to MizuParsedBalance(amount = 14.24, currency = "BDT", rawText = "14.24", source = MizuBalanceSource.SIP_REGISTER)
            ),
            cachedSipBalances = emptyMap(),
            myBlSession = MyBlSession(),
            gpLines = listOf(GpLineAccount(id = "gp1", msisdn = "01711000000", lastSummaryJson = gpJson, lastFetchedAtMs = 1L)),
            robiLines = emptyList(),
            cirkleLines = emptyList(),
            teletalkLines = emptyList(),
            selectedKeys = setOf("gp:gp1:DATA"),
            isCustomized = true
        )
        assertNotNull(summary)
        assertEquals("GP Data: 2.5G", summary!!.collapsedText)
        assertEquals(2, summary.expandedLines.size)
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
}
