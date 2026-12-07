package com.ipdial.data.sip

import com.ipdial.data.model.SipAccount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MizuBalanceEngineTest {

    @Test
    fun parseKeyValueSoftswitchBalance_handlesKsNetworkAndItelSwitchFormats() {
        val bdt = MizuBalanceEngine.parseKeyValueSoftswitchBalance(
            "Balance=14.2416 Credit-Limit=0.0 Total-Limit=14.2416 Currency=BDT",
            MizuBalanceSource.SIP_REGISTER
        )
        assertNotNull(bdt)
        assertEquals(14.2416, bdt!!.amount, 0.0001)
        assertEquals("BDT", bdt.currency)
        assertEquals("৳ 14.24", bdt.displayText)
        assertEquals(MizuBalanceTone.NORMAL, bdt.tone)

        val usd = MizuBalanceEngine.parseKeyValueSoftswitchBalance(
            "Registered. 14.2416 Credit-Limit=0.0 Total-Limit=14.2416 Currency=USD",
            MizuBalanceSource.SIP_REGISTER
        )
        assertNotNull(usd)
        assertEquals(14.2416, usd!!.amount, 0.0001)
        assertEquals("USD", usd.currency)
        assertEquals("$ 14.24", usd.displayText)
        assertEquals("$14.24", usd.compactText)
    }

    @Test
    fun extractFromRawSipMessage_handlesHeadersReasonWarningContactAndBody() {
        val registerHeaders = """
            SIP/2.0 200 OK
            Via: SIP/2.0/UDP 10.0.2.15:5060;branch=z9hG4bK1
            From: <sip:09652123456@110.76.128.122>;tag=1
            To: <sip:09652123456@110.76.128.122>;tag=2
            X-Currency: EUR
            X-Balance: 4.50
            Content-Length: 0

        """.trimIndent()
        val resHeader = MizuBalanceEngine.extractFromRawSipMessage(registerHeaders, MizuBalanceSource.SIP_REGISTER)
        assertNotNull(resHeader)
        assertEquals(4.50, resHeader!!.amount, 0.001)
        assertEquals("EUR", resHeader.currency)
        assertEquals(MizuBalanceTone.LOW, resHeader.tone)
        assertEquals("€ 4.50", resHeader.displayText)

        val registerReason = """
            SIP/2.0 200 Registered. 0.75 Credit-Limit=0.0 Total-Limit=0.75 Currency=BDT
            CSeq: 2 REGISTER
            Content-Length: 0

        """.trimIndent()
        val resReason = MizuBalanceEngine.extractFromRawSipMessage(registerReason, MizuBalanceSource.SIP_REGISTER)
        assertNotNull(resReason)
        assertEquals(0.75, resReason!!.amount, 0.001)
        assertEquals("BDT", resReason.currency)
        assertEquals(MizuBalanceTone.CRITICAL, resReason.tone)

        val warningAndContact = """
            SIP/2.0 200 OK
            Contact: <sip:1001@10.0.0.1:5060>;expires=300;x-balance=9.95
            Content-Length: 0

        """.trimIndent()
        val resContact = MizuBalanceEngine.extractFromRawSipMessage(warningAndContact, MizuBalanceSource.SIP_REGISTER)
        assertNotNull(resContact)
        assertEquals(9.95, resContact!!.amount, 0.001)

        val notifyPacket = """
            NOTIFY sip:09652123456@10.0.2.15:5060 SIP/2.0
            Event: balance
            Content-Type: application/json

            {"data":{"balance":"18.40","currency":"BDT"}}
        """.trimIndent()
        val resNotify = MizuBalanceEngine.extractFromRawSipMessage(notifyPacket, MizuBalanceSource.SIP_SUBSCRIBE_NOTIFY)
        assertNotNull(resNotify)
        assertEquals(18.40, resNotify!!.amount, 0.001)
        assertEquals("BDT", resNotify.currency)
    }

    @Test
    fun extractFromRawSipMessage_doesNotFalseMatchGenericServerVersionOrChatMessage() {
        val vosServerHeader = """
            SIP/2.0 200 OK
            Server-Info: VOS3000 V2.1.8.0
            VOS3000: Active
            Content-Length: 0

        """.trimIndent()
        assertNull(MizuBalanceEngine.extractFromRawSipMessage(vosServerHeader, MizuBalanceSource.SIP_REGISTER))

        val normalChatMessage = """
            MESSAGE sip:user@110.76.128.122 SIP/2.0
            From: <sip:friend@110.76.128.122>
            Content-Type: text/plain

            See you at 5
        """.trimIndent()
        assertNull(MizuBalanceEngine.extractFromRawSipMessage(normalChatMessage, MizuBalanceSource.SIP_MESSAGE))

        val serverPushBalance = """
            MESSAGE sip:user@110.76.128.122 SIP/2.0
            From: <sip:110.76.128.122>
            Content-Type: text/plain

            Your balance is $12.30
        """.trimIndent()
        val resPush = MizuBalanceEngine.extractFromRawSipMessage(serverPushBalance, MizuBalanceSource.SIP_MESSAGE)
        assertNotNull(resPush)
        assertEquals(12.30, resPush!!.amount, 0.001)
        assertEquals("USD", resPush.currency)
    }

    @Test
    fun extractFromRawSipLogMessage_andMatchAccountId() {
        val ksAccount = SipAccount(
            id = "acc_ks",
            label = "KS Network",
            username = "09652112233",
            password = "secret",
            domain = "110.76.128.122"
        )
        val amarIpAccount = SipAccount(
            id = "acc_amar",
            label = "AmarIP",
            username = "09611001122",
            password = "secret",
            domain = "sip.amarip.net"
        )

        val rxLog = """
            12:00:01.234 pjsua_core.c .RX 512 bytes Response msg 200/REGISTER/cseq=10 (rdata0x7f1234) from UDP 110.76.128.122:5060:
            SIP/2.0 200 OK
            To: <sip:09652112233@110.76.128.122>;tag=99
            From: <sip:09652112233@110.76.128.122>;tag=11
            CSeq: 10 REGISTER
            iTelSwitchPlus: Balance=22.50 Currency=BDT
            Content-Length: 0

            --end msg--
        """.trimIndent()

        val parsed = MizuBalanceEngine.extractFromRawSipLogMessage(rxLog)
        assertNotNull(parsed)
        assertEquals(22.50, parsed!!.amount, 0.001)
        assertEquals(MizuBalanceSource.SIP_REGISTER, parsed.source)

        val matchedId = MizuBalanceEngine.matchAccountIdForRawSipPacket(rxLog, listOf(amarIpAccount, ksAccount))
        assertEquals("acc_ks", matchedId)

        val txLog = """
            12:00:01.100 pjsua_core.c .TX 410 bytes Request msg REGISTER/cseq=10 to UDP 110.76.128.122:5060:
            REGISTER sip:110.76.128.122 SIP/2.0
            X-Balance: 999.00

        """.trimIndent()
        assertNull(MizuBalanceEngine.extractFromRawSipLogMessage(txLog))
    }

    @Test
    fun parseRawBalancePayload_supportsJsonXmlBareAndFormatting() {
        val json = """{"status":true,"client":{"balance_text":"25.50 USD"}}"""
        val resJson = MizuBalanceEngine.parseRawBalancePayload(json, MizuBalanceSource.HTTPS_URL)
        assertNotNull(resJson)
        assertEquals(25.50, resJson!!.amount, 0.001)
        assertEquals("USD", resJson.currency)

        val xml = "<response><currency>GBP</currency><balance>120000</balance></response>"
        val resXml = MizuBalanceEngine.parseRawBalancePayload(xml, MizuBalanceSource.HTTPS_URL)
        assertNotNull(resXml)
        assertEquals(120000.0, resXml!!.amount, 0.001)
        assertEquals("GBP", resXml.currency)
        assertEquals("£ 120K", resXml.displayText)

        val bare = MizuBalanceEngine.parseRawBalancePayload("14.2416", MizuBalanceSource.HTTPS_URL, fallbackCurrency = "BDT")
        assertNotNull(bare)
        assertEquals("৳ 14.24", bare!!.displayText)
        assertEquals("৳14.24", bare.compactText)
    }

    @Test
    fun expandUrlTemplate_andIsBillingRestProvider_workCorrectly() {
        val account = SipAccount(
            username = "09652112233",
            authUsername = "auth09652",
            password = "p@ss word",
            domain = "110.76.128.122:5060"
        )
        val expanded = MizuBalanceEngine.expandUrlTemplate(
            "https://portal.example.com/bal?u=USERNAME&a={authuser}&p=%PASSWORD%&d=DOMAIN&sig=MD5CHECKSUM",
            account
        )
        val expectedMd5 = MizuBalanceEngine.md5Hex("09652112233p@ss word")
        assertTrue(expanded.contains("u=09652112233"))
        assertTrue(expanded.contains("a=auth09652"))
        assertTrue(expanded.contains("p=p%40ss+word"))
        assertTrue(expanded.contains("d=110.76.128.122"))
        assertTrue(expanded.contains("sig=$expectedMd5"))

        assertTrue(MizuBalanceEngine.isBillingRestProvider("sip.amarip.net"))
        assertTrue(MizuBalanceEngine.isBillingRestProvider("103.129.202.202"))
        assertFalse(MizuBalanceEngine.isBillingRestProvider("110.76.128.122"))
    }
}
