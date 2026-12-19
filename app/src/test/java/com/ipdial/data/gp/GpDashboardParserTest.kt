package com.ipdial.data.gp

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GpDashboardParserTest {

    @Test
    fun normalizeMsisdn_acceptsBangladeshPrefixesAndRejectsInvalid() {
        assertEquals("01712345678", GpDashboardParser.normalizeMsisdn("01712345678"))
        assertEquals("01312345678", GpDashboardParser.normalizeMsisdn("+8801312-345678"))
        assertEquals("01912345678", GpDashboardParser.normalizeMsisdn("008801912345678"))
        assertEquals("01612345678", GpDashboardParser.normalizeMsisdn("08801612345678"))
        assertEquals("01212345678", GpDashboardParser.normalizeMsisdn("01212345678"))
        assertEquals("01712345678", GpDashboardParser.normalizeMsisdn("1712345678"))
        assertEquals("01712-345678", GpDashboardParser.formatMsisdnDisplay("+8801712345678"))

        assertNull(GpDashboardParser.normalizeMsisdn("02712345678"))
        assertNull(GpDashboardParser.normalizeMsisdn("0171234567"))
        assertNull(GpDashboardParser.normalizeMsisdn("017123456789"))
        assertNull(GpDashboardParser.normalizeMsisdn(""))
    }

    @Test
    fun isValidOtp_acceptsOneToEightDigitsOnly() {
        assertTrue(GpDashboardParser.isValidOtp("1"))
        assertTrue(GpDashboardParser.isValidOtp(" 123456 "))
        assertTrue(GpDashboardParser.isValidOtp("12345678"))

        assertFalse(GpDashboardParser.isValidOtp(""))
        assertFalse(GpDashboardParser.isValidOtp("123456789"))
        assertFalse(GpDashboardParser.isValidOtp("12a4"))
    }

    @Test
    fun parseJsonResponse_parsesErrorsDictAndMessageFormats() {
        val dictErrors = """{"message":{"msisdn":["Invalid GP number."],"otp":["OTP expired."]}}"""
        val dictRes = GpDashboardParser.parseJsonResponse(dictErrors, 422)
        assertTrue(dictRes is GpJsonParseResult.Failure)
        assertEquals(
            "Grameenphone returned HTTP 422: Invalid GP number.; OTP expired.",
            (dictRes as GpJsonParseResult.Failure).message
        )

        val listMessage = """{"message":["Bad token","Try again"]}"""
        val listRes = GpDashboardParser.parseJsonResponse(listMessage, 400)
        assertTrue(listRes is GpJsonParseResult.Failure)
        assertEquals(
            "Grameenphone returned HTTP 400: Bad token; Try again",
            (listRes as GpJsonParseResult.Failure).message
        )

        val nonDict200 = """[1, 2, 3]"""
        val arrRes = GpDashboardParser.parseJsonResponse(nonDict200, 200)
        assertTrue(arrRes is GpJsonParseResult.Failure)
        assertEquals(
            "Grameenphone returned an unexpected response format.",
            (arrRes as GpJsonParseResult.Failure).message
        )
    }

    @Test
    fun extractAccessToken_handlesDirectAndNestedTokensAndStripsCrlf() {
        val directObj = JsonParser.parseString("""{"status":true,"access_token":"Bearer abc\r\ndef"}""").asJsonObject
        assertEquals("abcdef", GpDashboardParser.extractAccessToken(directObj))

        val nestedObj = JsonParser.parseString("""{"status":true,"token":{"token":" nested_tok_123\n"}}""").asJsonObject
        assertEquals("nested_tok_123", GpDashboardParser.extractAccessToken(nestedObj))

        val missingObj = JsonParser.parseString("""{"status":true}""").asJsonObject
        assertNull(GpDashboardParser.extractAccessToken(missingObj))
    }

    @Test
    fun parseDashboardHtml_extractsNextDataBalanceAndReportsSchemaMismatch() {
        val html = """
            <html><body>
            <script id="__NEXT_DATA__" type="application/json">
            {"props":{"pageProps":{"dashboard_basic_data":{"balance":42.5,"int_available":"1.5 GB","voice_available":120,"sms_available":15}}}}
            </script>
            </body></html>
        """.trimIndent()

        val result = GpDashboardParser.parseDashboardHtml(
            pageHtml = html,
            accountTitle = "GP User",
            connectionType = "Prepaid",
            fetchedAtMs = 555666777L
        )
        assertTrue(result is GpDashboardParseResult.Success)
        val summary = (result as GpDashboardParseResult.Success).summary
        assertEquals(42.5, summary.mainBalance!!, 0.001)
        assertEquals("৳ 42.50", summary.mainBalanceText)
        assertEquals("1.5 GB", summary.internetAvailable)
        assertEquals("120 Min", summary.voiceDisplay)
        assertEquals("15 SMS", summary.smsDisplay)
        assertEquals("GP User", summary.accountTitle)
        assertEquals("Prepaid", summary.connectionType)
        assertEquals(555666777L, summary.fetchedAtMs)

        val roundTrip = GpDashboardParser.summaryFromJson(GpDashboardParser.summaryToJson(summary))
        assertNotNull(roundTrip)
        assertEquals(summary.mainBalanceText, roundTrip!!.mainBalanceText)

        val missingFieldHtml = """
            <script id="__NEXT_DATA__">
            {"props":{"pageProps":{"dashboard_basic_data":{"balance":10,"int_available":"500 MB"}}}}
            </script>
        """.trimIndent()
        val missingRes = GpDashboardParser.parseDashboardHtml(missingFieldHtml)
        assertTrue(missingRes is GpDashboardParseResult.Failure)
        val err = (missingRes as GpDashboardParseResult.Failure).message
        assertTrue(err.contains("voice_available"))
        assertTrue(err.contains("sms_available"))
        assertTrue(err.contains("dashboard_basic_data.balance: int"))

        val noScriptRes = GpDashboardParser.parseDashboardHtml("<html><body>No data</body></html>")
        assertTrue(noScriptRes is GpDashboardParseResult.Failure)
    }

    @Test
    fun parseDashboardHtml_acceptsNullBalanceAndInternetWhenKeysExistAndUsesFallbackBalance() {
        val partialNullHtml = """
            <html><body>
            <script id="__NEXT_DATA__" type="application/json">
            {
              "props": {
                "pageProps": {
                  "dashboard_basic_data": {
                    "balance": null,
                    "pack_name": null,
                    "pack_name_bn": null,
                    "currency": null,
                    "booster_packs_offer_ids": [],
                    "int_available": null,
                    "voice_available": 12,
                    "voice_available_bn": null,
                    "sms_available": 3,
                    "service_bundle": null,
                    "total_limit": null,
                    "totalBase": []
                  }
                }
              }
            }
            </script>
            </body></html>
        """.trimIndent()

        val result = GpDashboardParser.parseDashboardHtml(
            pageHtml = partialNullHtml,
            accountTitle = "GP User",
            connectionType = "Prepaid",
            fetchedAtMs = 12345L
        )
        assertTrue(result is GpDashboardParseResult.Success)
        val summary = (result as GpDashboardParseResult.Success).summary
        assertNull(summary.mainBalance)
        assertEquals("—", summary.mainBalanceText)
        assertEquals("0 MB", summary.internetAvailable)
        assertEquals("12 Min", summary.voiceDisplay)
        assertEquals("3 SMS", summary.smsDisplay)

        val fallbackResult = GpDashboardParser.parseDashboardHtml(
            pageHtml = partialNullHtml,
            fallbackBalance = 25.5
        )
        assertTrue(fallbackResult is GpDashboardParseResult.Success)
        val fbSummary = (fallbackResult as GpDashboardParseResult.Success).summary
        assertEquals(25.5, fbSummary.mainBalance!!, 0.001)
        assertEquals("৳ 25.50", fbSummary.mainBalanceText)
        assertEquals("0 MB", fbSummary.internetAvailable)

        val allNullHtml = """
            <script id="__NEXT_DATA__">
            {"props":{"pageProps":{"dashboard_basic_data":{"balance":null,"int_available":null,"voice_available":null,"sms_available":null}}}}
            </script>
        """.trimIndent()
        val allNullResult = GpDashboardParser.parseDashboardHtml(allNullHtml)
        assertTrue(allNullResult is GpDashboardParseResult.Failure)
    }

    @Test
    fun extractFallbackBalance_readsNestedAndTopLevelBalanceFields() {
        val nested = JsonParser.parseString("""{"status":true,"data":{"mainBalance":"19.75"}}""").asJsonObject
        assertEquals(19.75, GpDashboardParser.extractFallbackBalance(nested)!!, 0.001)

        val topLevel = JsonParser.parseString("""{"status":true,"account_balance":50}""").asJsonObject
        assertEquals(50.0, GpDashboardParser.extractFallbackBalance(topLevel)!!, 0.001)

        val absent = JsonParser.parseString("""{"status":true,"data":{"customerName":"Test"}}""").asJsonObject
        assertNull(GpDashboardParser.extractFallbackBalance(absent))
    }
}
