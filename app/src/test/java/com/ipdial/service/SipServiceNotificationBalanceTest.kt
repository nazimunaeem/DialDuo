package com.ipdial.service

import com.ipdial.data.gp.GpLineAccount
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
}
