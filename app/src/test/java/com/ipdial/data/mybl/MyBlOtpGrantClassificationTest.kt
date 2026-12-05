package com.ipdial.data.mybl

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MyBlOtpGrantClassificationTest {

    @Test
    fun grantTypeErrors_triggerSchemaFallbackInsteadOfTerminalAbortEvenOn401Or500() {
        val grantError = "The authorization grant type is not supported by the authorization server."
        assertTrue(MyBlApiClient.isGrantTypeError(grantError))
        assertFalse(MyBlApiClient.isTerminalOtpError(401, grantError))
        assertFalse(MyBlApiClient.isTerminalOtpError(400, grantError))
        assertTrue(MyBlApiClient.isSchemaValidationError(400, grantError))
        assertTrue(MyBlApiClient.isSchemaValidationError(401, grantError))
        assertTrue(MyBlApiClient.isSchemaValidationError(500, grantError))

        assertTrue(MyBlApiClient.isTerminalOtpError(401, "Invalid OTP code"))
        assertTrue(MyBlApiClient.isTerminalOtpError(422, "Wrong OTP entered"))
        assertFalse(MyBlApiClient.isSchemaValidationError(422, "Invalid OTP"))
    }

    @Test
    fun buildOtpFallbackPayloads_includesOAuthGrantTypeVariantsAndOtpToken() {
        val payloads = MyBlApiClient.buildOtpFallbackPayloads(
            local = "01912345678",
            intl = "8801912345678",
            cleanOtp = "943458",
            otpToken = "tok_123",
            extraFields = mapOf("ref" to "ref_abc")
        )
        val grantTypes = payloads
            .mapNotNull { it.get("grant_type")?.asString }
        assertTrue(grantTypes.containsAll(listOf("otp", "otp_login", "otp_grant", "mobile_otp", "password")))
        assertTrue(payloads.first().get("otp_token")?.asString == "tok_123")
        assertTrue(payloads.first().get("ref")?.asString == "ref_abc")
    }
}
