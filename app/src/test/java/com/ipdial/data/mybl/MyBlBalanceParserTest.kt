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
}
