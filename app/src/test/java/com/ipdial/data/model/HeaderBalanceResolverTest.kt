package com.ipdial.data.model

import com.ipdial.data.mybl.MyBlBalanceSummary
import com.ipdial.data.mybl.MyBlSession
import com.ipdial.data.mybl.SipAccountBalanceState
import com.ipdial.data.teletalk.TeletalkBalanceSummary
import com.ipdial.data.teletalk.TeletalkLineAccount
import com.ipdial.data.teletalk.TeletalkLineUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HeaderBalanceResolverTest {

    @Test
    fun condenseForHeader_formatsMainDataMinAndSmsCompactly() {
        assertEquals("৳0.23", HeaderBalanceResolver.condenseForHeader("৳ 0.23", HeaderBalanceMetric.MAIN))
        assertEquals("৳42.50", HeaderBalanceResolver.condenseForHeader("BDT 42.50", HeaderBalanceMetric.MAIN))
        assertEquals("239G", HeaderBalanceResolver.condenseForHeader("238.99 GB", HeaderBalanceMetric.DATA))
        assertEquals("1.5G", HeaderBalanceResolver.condenseForHeader("1.50 GB", HeaderBalanceMetric.DATA))
        assertEquals("500M", HeaderBalanceResolver.condenseForHeader("500 MB", HeaderBalanceMetric.DATA))
        assertEquals("2834m", HeaderBalanceResolver.condenseForHeader("2833.66 MIN", HeaderBalanceMetric.MIN))
        assertEquals("50sms", HeaderBalanceResolver.condenseForHeader("50 SMS", HeaderBalanceMetric.SMS))
        assertEquals("—", HeaderBalanceResolver.condenseForHeader("N/A", HeaderBalanceMetric.DATA))
    }

    @Test
    fun buildSourceGroups_andResolveSelectedItems_supportsSimAndSipSelections() {
        val sipAccount = SipAccount(
            id = "sip-1",
            label = "Work",
            username = "1001",
            domain = "pbx.example.com"
        )
        val blSession = MyBlSession(msisdn = "01911223344", accessToken = "tok")
        val blSummary = MyBlBalanceSummary(
            mainBalanceText = "৳ 0.23",
            internetTotalText = "238.99 GB",
            voiceTotalText = "2833.66 MIN",
            smsTotalText = "0 SMS"
        )
        val ttLine = TeletalkLineAccount(id = "tt-1", msisdn = "01511223344", password = "pw")
        val ttState = TeletalkLineUiState(
            lineId = "tt-1",
            summary = TeletalkBalanceSummary(mainBalance = "৳ 42.50", remainingData = "1.50 GB")
        )

        val groups = HeaderBalanceResolver.buildSourceGroups(
            accounts = listOf(sipAccount),
            balances = mapOf("sip-1" to "125.00"),
            sipBalanceStates = mapOf("sip-1" to SipAccountBalanceState("sip-1", balanceText = "125.00")),
            myBlSession = blSession,
            myBlBalance = blSummary,
            gpLines = emptyList(),
            gpStates = emptyMap(),
            robiLines = emptyList(),
            robiStates = emptyMap(),
            cirkleLines = emptyList(),
            cirkleStates = emptyMap(),
            teletalkLines = listOf(ttLine),
            teletalkStates = mapOf("tt-1" to ttState)
        )

        // Default uncustomized picks active SIP main (currency-neutral when no currency token present)
        val defaultItems = HeaderBalanceResolver.resolveSelectedItems(
            groups = groups,
            selectedKeys = emptySet(),
            isCustomized = false,
            activeSipAccountId = "sip-1"
        )
        assertEquals(1, defaultItems.size)
        assertEquals("sip:sip-1:MAIN", defaultItems.first().key)
        assertEquals("125.00", defaultItems.first().compactValue)

        // Customized multi-tick SIM + SIP selections
        val customItems = HeaderBalanceResolver.resolveSelectedItems(
            groups = groups,
            selectedKeys = setOf("banglalink:MAIN", "banglalink:DATA", "banglalink:MIN", "teletalk:tt-1:DATA", "sip:sip-1:MAIN"),
            isCustomized = true,
            activeSipAccountId = "sip-1"
        )
        assertEquals(5, customItems.size)
        assertEquals(listOf("৳0.23", "239G", "2834m", "1.5G", "125.00"), customItems.map { it.compactValue })

        // Explicit empty custom selection stays empty (user cleared all ticks)
        val cleared = HeaderBalanceResolver.resolveSelectedItems(
            groups = groups,
            selectedKeys = emptySet(),
            isCustomized = true,
            activeSipAccountId = "sip-1"
        )
        assertTrue(cleared.isEmpty())
    }

    @Test
    fun buildSourceGroups_propagatesExpiredSimStatusToGroupsAndItems() {
        val blExpired = MyBlSession(msisdn = "01911223344", accessToken = "tok", requiresReauth = true)
        val gpLine = com.ipdial.data.gp.GpLineAccount(
            id = "gp_01711223344",
            msisdn = "01711223344",
            accessToken = "gp_tok",
            requiresReauth = true
        )
        val ckLine = com.ipdial.data.cirkle.CirkleLineAccount(
            id = "ck_01811223344",
            msisdn = "01811223344",
            accessToken = "ck_tok",
            requiresReauth = false
        )
        val ttLine = TeletalkLineAccount(id = "tt-1", msisdn = "01511223344", password = "pw")
        val ttState = TeletalkLineUiState(lineId = "tt-1", requiresReauth = true)
        val sip = SipAccount(id = "sip-1", label = "SIP", username = "1001", domain = "pbx.example.com")

        val groups = HeaderBalanceResolver.buildSourceGroups(
            accounts = listOf(sip),
            balances = emptyMap(),
            sipBalanceStates = emptyMap(),
            myBlSession = blExpired,
            myBlBalance = null,
            gpLines = listOf(gpLine),
            gpStates = emptyMap(),
            robiLines = emptyList(),
            robiStates = emptyMap(),
            cirkleLines = listOf(ckLine),
            cirkleStates = emptyMap(),
            teletalkLines = listOf(ttLine),
            teletalkStates = mapOf("tt-1" to ttState)
        )

        val expired = HeaderBalanceResolver.expiredSimGroups(groups)
        assertEquals(listOf("banglalink", "gp:gp_01711223344", "teletalk:tt-1"), expired.map { it.sourceId })
        assertTrue(expired.all { group -> group.items.all { it.requiresReauth } })
        assertEquals("banglalink", HeaderBalanceResolver.operatorIdForSource("banglalink"))
        assertEquals("grameenphone", HeaderBalanceResolver.operatorIdForSource("gp:gp_01711223344"))
        assertEquals("cirkle", HeaderBalanceResolver.operatorIdForSource("cirkle:ck_01811223344"))
        assertEquals("teletalk", HeaderBalanceResolver.operatorIdForSource("teletalk:tt-1"))
    }
}
