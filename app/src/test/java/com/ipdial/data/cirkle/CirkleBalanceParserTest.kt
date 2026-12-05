package com.ipdial.data.cirkle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CirkleBalanceParserTest {

    @Test
    fun isValidSixDigitOtp_enforcesExactSixDigits() {
        assertTrue(CirkleBalanceParser.isValidSixDigitOtp("123456"))
        assertTrue(CirkleBalanceParser.isValidSixDigitOtp(" 004299 "))

        assertFalse(CirkleBalanceParser.isValidSixDigitOtp("12345"))
        assertFalse(CirkleBalanceParser.isValidSixDigitOtp("1234567"))
        assertFalse(CirkleBalanceParser.isValidSixDigitOtp("12a456"))
        assertFalse(CirkleBalanceParser.isValidSixDigitOtp(""))
    }

    @Test
    fun parseDashboard_parsesCirklePayloadAndIgnoresUndefinedSentinel() {
        val rawJson = """
            {"success":true,"data":{"availableBalance":"${'$'}undefined","mainBalance":0.87,"balanceUnit":"৳","balanceValidity":"2027-02-02","internetBalance":35.39,"internetBalanceStr":"35.39","internetUnit":"GB","voiceBalance":129,"voiceUnit":"Mins","smsBalance":0,"smsUnit":"SMS","points":266,"loyaltyCategory":"Treat Pro"}}
        """.trimIndent()

        val summary = CirkleBalanceParser.parseDashboard(rawJson, fetchedAtMs = 987654321L)
        assertNotNull(summary)
        assertEquals("", summary!!.availableBalance)
        assertEquals("৳ 0.87", summary.mainBalanceDisplay)
        assertEquals("35.39 GB", summary.internetBalanceDisplay)
        assertEquals("129 Mins", summary.voiceBalanceDisplay)
        assertEquals("0 SMS", summary.smsBalanceDisplay)
        assertEquals(266, summary.points)
        assertEquals("Treat Pro", summary.loyaltyCategory)
        assertEquals("2027-02-02", summary.balanceValidity)
        assertEquals(987654321L, summary.fetchedAtMs)
    }

    @Test
    fun parseDashboard_returnsNullOnUnsuccessfulResponseWithoutData() {
        val failureJson = """{"success":false,"message":"Invalid or expired OTP."}"""
        assertNull(CirkleBalanceParser.parseDashboard(failureJson))
        assertEquals("Invalid or expired OTP.", CirkleBalanceParser.extractMessage(failureJson))
    }

    @Test
    fun normalizeBaseUrl_addsHttpsWhenMissing() {
        assertEquals("https://cirkle.digital", CirkleBalanceParser.normalizeBaseUrl(""))
        assertEquals("https://cirkle.digital", CirkleBalanceParser.normalizeBaseUrl("cirkle.digital/"))
        assertEquals("https://api.cirkle.digital", CirkleBalanceParser.normalizeBaseUrl("https://api.cirkle.digital/"))
    }
}
