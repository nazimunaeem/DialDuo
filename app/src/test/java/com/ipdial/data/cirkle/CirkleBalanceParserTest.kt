package com.ipdial.data.cirkle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CirkleBalanceParserTest {

    @Test
    fun normalizeMsisdn_acceptsAnyBangladeshOperatorPrefixForMnp() {
        assertEquals("01712345678", CirkleBalanceParser.normalizeMsisdn("01712345678"))
        assertEquals("01812345678", CirkleBalanceParser.normalizeMsisdn("+8801812345678"))
        assertEquals("01912345678", CirkleBalanceParser.normalizeMsisdn("008801912345678"))
        assertEquals("01512345678", CirkleBalanceParser.normalizeMsisdn("1512345678"))
        assertEquals("01212345678", CirkleBalanceParser.normalizeMsisdn("01212345678"))
        assertNull(CirkleBalanceParser.normalizeMsisdn("02712345678"))
        assertNull(CirkleBalanceParser.normalizeMsisdn("01612345"))
    }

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

    @Test
    fun parseActionResponse_extractsOtpRefFromNextJsRscStream() {
        val rscStream = """
            0:{"a":"${'$'}@1","f":"","b":"build123"}
            1:{"success":true,"ref":"otp-ref-987","message":"OTP sent to your number."}
        """.trimIndent()

        val result = CirkleBalanceParser.parseActionResponse(rscStream, httpCode = 200)
        assertTrue(result is CirkleActionParseResult.Success)
        val payload = (result as CirkleActionParseResult.Success).payload
        assertEquals("otp-ref-987", payload.get("ref").asString)
        assertEquals("OTP sent to your number.", CirkleBalanceParser.extractMessage(payload))
    }

    @Test
    fun parseActionResponse_returnsActionErrorWhenSuccessFalse() {
        val rscStream = """
            0:{"a":"${'$'}@1","f":""}
            1:{"success":false,"message":"Invalid or expired OTP."}
        """.trimIndent()

        val result = CirkleBalanceParser.parseActionResponse(rscStream, httpCode = 200)
        assertTrue(result is CirkleActionParseResult.ActionError)
        assertEquals("Invalid or expired OTP.", (result as CirkleActionParseResult.ActionError).message)
    }

    @Test
    fun parseDashboard_parsesDashboardFromNextJsRscStream() {
        val rscStream = """
            0:{"a":"${'$'}@1","f":"","b":"build123"}
            1:{"success":true,"data":{"availableBalance":"${'$'}undefined","mainBalance":12.5,"balanceUnit":"৳","balanceValidity":"2027-03-10","internetBalance":10.25,"internetBalanceStr":"10.25","internetUnit":"GB","voiceBalance":45,"voiceUnit":"Mins","smsBalance":12,"smsUnit":"SMS","points":120,"loyaltyCategory":"Gold"}}
        """.trimIndent()

        val summary = CirkleBalanceParser.parseDashboard(rscStream, fetchedAtMs = 111222333L)
        assertNotNull(summary)
        assertEquals("৳ 12.50", summary!!.mainBalanceDisplay)
        assertEquals("10.25 GB", summary.internetBalanceDisplay)
        assertEquals("45 Mins", summary.voiceBalanceDisplay)
        assertEquals("12 SMS", summary.smsBalanceDisplay)
        assertEquals(120, summary.points)
        assertEquals("Gold", summary.loyaltyCategory)
        assertEquals("2027-03-10", summary.balanceValidity)
    }
}
