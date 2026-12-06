package com.ipdial.data.mybl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MyBlBalanceParserTest {

    @Test
    fun normalizeBanglalinkMsisdn_handlesLocalAndInternationalFormats() {
        assertEquals("01912345678", MyBlBalanceParser.normalizeBanglalinkMsisdn("01912345678"))
        assertEquals("01412345678", MyBlBalanceParser.normalizeBanglalinkMsisdn("+8801412-345678"))
        assertEquals("01712345678", MyBlBalanceParser.normalizeBanglalinkMsisdn("8801712345678"))
        assertEquals("01612345678", MyBlBalanceParser.normalizeBanglalinkMsisdn("008801612345678"))
        assertEquals("01512345678", MyBlBalanceParser.normalizeBanglalinkMsisdn("08801512345678"))
        assertEquals("01212345678", MyBlBalanceParser.normalizeBanglalinkMsisdn("01212345678"))
        assertEquals("01912345678", MyBlBalanceParser.normalizeBanglalinkMsisdn("1912345678"))
        assertEquals("8801912345678", MyBlBalanceParser.toInternationalMsisdn("01912345678"))
        assertEquals("01912-345678", MyBlBalanceParser.formatMsisdnDisplay("8801912345678"))

        assertNull(MyBlBalanceParser.normalizeBanglalinkMsisdn("019123"))
        assertNull(MyBlBalanceParser.normalizeBanglalinkMsisdn("02912345678"))
    }

    @Test
    fun extractAuthTokens_readsNestedTokenFields() {
        val json = """
            {
              "status": "success",
              "message": "Login successful",
              "data": {
                "msisdn": "8801912345678",
                "tokens": {
                  "access_token": "eyJhbGciOiJIUzI1NiJ9.payload.sig",
                  "refresh_token": "refresh_xyz"
                }
              }
            }
        """.trimIndent()

        val tokens = MyBlBalanceParser.extractAuthTokens(json)
        assertNotNull(tokens)
        assertEquals("eyJhbGciOiJIUzI1NiJ9.payload.sig", tokens!!.accessToken)
        assertEquals("refresh_xyz", tokens.refreshToken)
        assertEquals("01912345678", tokens.normalizedMsisdn)
        assertEquals("Login successful", tokens.message)
    }

    @Test
    fun parseBalanceDetails_parsesStructuredMainInternetVoiceSmsAndLoan() {
        val json = """
            {
              "status": "OK",
              "data": {
                "main_balance": 145.5,
                "connection_type": "Prepaid",
                "expiry_date": "2026-12-31",
                "emergency_balance": 20,
                "internet": {
                  "remaining": "2450",
                  "unit": "MB",
                  "expiry_date": "2026-12-20",
                  "packs": [
                    {
                      "name": "30-Day 4G Pack",
                      "remaining": "2.45",
                      "total": "5",
                      "unit": "GB",
                      "valid_till": "2026-12-20"
                    }
                  ]
                },
                "voice": {
                  "remaining": 120,
                  "unit": "Min",
                  "expiry_date": "2026-12-18"
                },
                "sms": {
                  "remaining": 45,
                  "unit": "SMS"
                }
              }
            }
        """.trimIndent()

        val summary = MyBlBalanceParser.parseBalanceDetails(json, fetchedAtMs = 123456789L)
        assertNotNull(summary)
        assertEquals("৳ 145.50", summary!!.mainBalanceText)
        assertEquals("Prepaid", summary.connectionType)
        assertEquals("2026-12-31", summary.expiryText)
        assertEquals("৳ 20.00", summary.loanBalanceText)
        assertEquals("2450 MB", summary.internetTotalText)
        assertEquals("120 Min", summary.voiceTotalText)
        assertEquals("45 SMS", summary.smsTotalText)
        assertEquals(123456789L, summary.fetchedAtMs)
        assertTrue(summary.packs.any { it.title == "30-Day 4G Pack" && it.amountText == "2.45 GB" })
        assertTrue(summary.packs.any { it.category == MyBlBalanceCategory.VOICE && it.amountText == "120 Min" })
        assertTrue(summary.packs.any { it.category == MyBlBalanceCategory.SMS && it.amountText == "45 SMS" })
    }

    @Test
    fun parseBalanceDetails_handlesBundlesArrayAndErrorPayload() {
        val bundlesJson = """
            {
              "data": {
                "core_balance": "৳ 72.25",
                "bundles": [
                  { "title": "Toffee Streaming", "remaining": "1024", "unit": "MB" },
                  { "title": "Any-Net Bundle", "remaining": "60", "unit": "Min" }
                ]
              }
            }
        """.trimIndent()

        val summary = MyBlBalanceParser.parseBalanceDetails(bundlesJson)
        assertNotNull(summary)
        assertEquals("৳ 72.25", summary!!.mainBalanceText)
        assertEquals("1024 MB", summary.internetTotalText)
        assertEquals("60 Min", summary.voiceTotalText)
        assertEquals(2, summary.packs.size)

        val errorJson = """{ "message": "Unauthenticated." }"""
        assertNull(MyBlBalanceParser.parseBalanceDetails(errorJson))
        assertEquals("Unauthenticated.", MyBlBalanceParser.extractMessage(errorJson))
    }

    @Test
    fun extractMessage_includesLaravelValidationErrors() {
        val errorJson = """
            {
              "message": "The given data was invalid.",
              "errors": {
                "phone": ["The phone field is required."],
                "otp": ["The otp must be 4 digits."]
              }
            }
        """.trimIndent()

        val msg = MyBlBalanceParser.extractMessage(errorJson)
        assertEquals(
            "The given data was invalid.: The phone field is required.; The otp must be 4 digits.",
            msg
        )
    }

    @Test
    fun extractOtpSendMetadata_capturesTokenAndRefFields() {
        val sendOtpJson = """
            {
              "status": "success",
              "message": "OTP sent successfully",
              "data": {
                "otp_token": "tok_abc123",
                "ref": "ref_987",
                "request_id": "req_456"
              }
            }
        """.trimIndent()

        val metadata = MyBlBalanceParser.extractOtpSendMetadata(sendOtpJson)
        assertEquals("tok_abc123", metadata["otp_token"])
        assertEquals("ref_987", metadata["ref"])
        assertEquals("req_456", metadata["request_id"])

        val arrayTokenJson = """
            {
              "status": "SUCCESS",
              "data": {
                "otp_token": ["tok_from_array"]
              }
            }
        """.trimIndent()
        assertEquals("tok_from_array", MyBlBalanceParser.extractOtpSendMetadata(arrayTokenJson)["otp_token"])

        val authJson = """
            {
              "token": "csrf_or_temp",
              "data": {
                "access_token": "real_bearer_jwt"
              }
            }
        """.trimIndent()
        assertEquals("real_bearer_jwt", MyBlBalanceParser.extractAuthTokens(authJson)?.accessToken)
    }

    @Test
    fun parseBalanceDetails_parsesLiveBanglalinkAllBalanceDetailsPayload() {
        val json = """
            {"status":"SUCCESS","status_code":200,"message":"All Balance Details","data":{"balance":{"connection_type":"PREPAID","remaining_balance":{"amount":0.23,"currency":"Tk.","expires_in":"2027-10-31 17:59:59"},"roaming_balance":{"amount":0,"currency":"TK","expires_in":null},"rate_cutter":null},"internet":[{"package_name":"BONUS","total":0,"remaining":0,"unit":"MB","expires_in":"9999-12-31 17:59:59","is_auto_renewable":false,"auto_renew":false,"product_code":null},{"package_name":"240GB+3000Min-365 Days-2999Tk","total":244794.37,"remaining":244794.37,"unit":"MB","expires_in":"2027-10-31 17:59:59","is_auto_renewable":false,"auto_renew":false,"product_code":"TK2999EV2026R"}],"sms":[],"minute":[{"package_name":"240GB+3000Min-365 Days-2999Tk","total":2833.66,"remaining":2833.66,"unit":"MIN","expires_in":"2027-10-31 17:59:59","is_auto_renewable":false,"auto_renew":false,"product_code":"TK2999EV2026R","is_satellite":false}],"roaming":[],"threshold":{"validity_threshold":86400,"internet_threshold":100,"internet_threshold_unit":"MB","minute_threshold":15,"minute_threshold_unit":"MIN","sms_threshold":10},"paygo":{"status":false,"desc_en":"Use up to 5 MB at Tk. 1.39\/MB when no internet pack is active.","desc_bn":"text","data":5,"amount":5}}}
        """.trimIndent()

        val summary = MyBlBalanceParser.parseBalanceDetails(json)
        assertNotNull(summary)
        assertEquals("৳ 0.23", summary!!.mainBalanceText)
        assertEquals("PREPAID", summary.connectionType)
        assertEquals("2027-10-31 17:59:59", summary.expiryText)
        assertEquals("239.06 GB", summary.internetTotalText)
        assertEquals("2833.66 MIN", summary.voiceTotalText)
        assertEquals("", summary.smsTotalText)
        assertEquals(2, summary.packs.size)
        assertTrue(summary.packs.any { it.title == "240GB+3000Min-365 Days-2999Tk" && it.amountText == "239.06 GB" })
        assertTrue(summary.packs.any { it.title == "240GB+3000Min-365 Days-2999Tk" && it.amountText == "2833.66 MIN" })
    }
}
