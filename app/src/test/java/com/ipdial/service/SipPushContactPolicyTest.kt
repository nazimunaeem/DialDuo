package com.ipdial.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SipPushContactPolicyTest {

    @Test
    fun `buildContactUriParams emits standard RFC 8599 parameters when enabled and token present`() {
        val token = "eAbC123_xyz-9:APA91bF0123456789_TestToken"
        val cfg = SipPushContactPolicy.PushRegistrationConfig(
            enabled = true,
            fcmToken = token,
            senderId = "750652547225"
        )
        assertEquals(
            ";pn-provider=fcm;pn-param=750652547225;pn-prid=$token",
            SipPushContactPolicy.buildContactUriParams(cfg)
        )
    }

    @Test
    fun `buildContactUriParams omits pn-param when senderId is blank`() {
        val token = "abc:APA91bTest"
        val cfg = SipPushContactPolicy.PushRegistrationConfig(
            enabled = true,
            fcmToken = token,
            senderId = ""
        )
        assertEquals(
            ";pn-provider=fcm;pn-prid=$token",
            SipPushContactPolicy.buildContactUriParams(cfg)
        )
    }

    @Test
    fun `buildContactUriParams and fallback headers return empty when disabled or token blank`() {
        val disabledCfg = SipPushContactPolicy.PushRegistrationConfig(
            enabled = false,
            fcmToken = "abc:123",
            senderId = "750652547225"
        )
        assertEquals("", SipPushContactPolicy.buildContactUriParams(disabledCfg))
        assertTrue(SipPushContactPolicy.buildFallbackRegisterHeaders(disabledCfg).isEmpty())

        val blankTokenCfg = SipPushContactPolicy.PushRegistrationConfig(
            enabled = true,
            fcmToken = "   \n ",
            senderId = "750652547225"
        )
        assertEquals("", SipPushContactPolicy.buildContactUriParams(blankTokenCfg))
        assertTrue(SipPushContactPolicy.buildFallbackRegisterHeaders(blankTokenCfg).isEmpty())
    }

    @Test
    fun `sanitizeParamValue strips unsafe URI characters while preserving colon and dash and underscore`() {
        val dirty = "  \"abc-123_XYZ:APA91b;injected=1<>\"\n "
        assertEquals(
            "abc-123_XYZ:APA91binjected=1".filter { it != '=' },
            SipPushContactPolicy.sanitizeParamValue(dirty)
        )
    }

    @Test
    fun `buildFallbackRegisterHeaders includes provider, token, and param`() {
        val cfg = SipPushContactPolicy.PushRegistrationConfig(
            enabled = true,
            fcmToken = "tok:123",
            senderId = "750652547225"
        )
        assertEquals(
            listOf(
                "X-Push-Provider" to "fcm",
                "X-Push-Token" to "tok:123",
                "X-Push-Param" to "750652547225"
            ),
            SipPushContactPolicy.buildFallbackRegisterHeaders(cfg)
        )
    }

    @Test
    fun `hasEffectiveConfigChanged detects token arrival, rotation, and toggle state`() {
        val empty = SipPushContactPolicy.PushRegistrationConfig(enabled = true, fcmToken = "", senderId = "750652547225")
        val withToken = SipPushContactPolicy.PushRegistrationConfig(enabled = true, fcmToken = "t1:abc", senderId = "750652547225")
        val rotated = SipPushContactPolicy.PushRegistrationConfig(enabled = true, fcmToken = "t2:xyz", senderId = "750652547225")
        val disabled = SipPushContactPolicy.PushRegistrationConfig(enabled = false, fcmToken = "t2:xyz", senderId = "750652547225")

        assertFalse(SipPushContactPolicy.hasEffectiveConfigChanged(null, empty))
        assertTrue(SipPushContactPolicy.hasEffectiveConfigChanged(null, withToken))
        assertTrue(SipPushContactPolicy.hasEffectiveConfigChanged(empty, withToken))
        assertFalse(SipPushContactPolicy.hasEffectiveConfigChanged(withToken, withToken.copy()))
        assertTrue(SipPushContactPolicy.hasEffectiveConfigChanged(withToken, rotated))
        assertTrue(SipPushContactPolicy.hasEffectiveConfigChanged(rotated, disabled))
        assertFalse(
            SipPushContactPolicy.hasEffectiveConfigChanged(
                disabled,
                disabled.copy(fcmToken = "different_while_disabled")
            )
        )
    }

    @Test
    fun `isContactUriTooLongError matches PJSIP 171039 and URI too long messages`() {
        assertTrue(
            SipPushContactPolicy.isContactUriTooLongError(
                RuntimeException("Title: pjsua_acc_add Code: 171039 Description: URI too long")
            )
        )
        assertTrue(
            SipPushContactPolicy.isContactUriTooLongError(
                IllegalStateException("wrapper", RuntimeException("PJSIP_EURITOOLONG"))
            )
        )
        assertFalse(
            SipPushContactPolicy.isContactUriTooLongError(
                RuntimeException("401 Unauthorized")
            )
        )
    }

    @Test
    fun `shouldFallbackToCleanContact triggers on 408 400 414 501 only when push was sent without non-timeout native err`() {
        assertTrue(SipPushContactPolicy.shouldFallbackToCleanContact(statusCode = 408, regLastErr = 0, usedPushInLastAttempt = true))
        assertTrue(SipPushContactPolicy.shouldFallbackToCleanContact(statusCode = 408, regLastErr = 70009, usedPushInLastAttempt = true))
        assertTrue(SipPushContactPolicy.shouldFallbackToCleanContact(statusCode = 408, regLastErr = 171040, usedPushInLastAttempt = true))
        assertTrue(SipPushContactPolicy.shouldFallbackToCleanContact(statusCode = 400, regLastErr = 0, usedPushInLastAttempt = true))
        assertTrue(SipPushContactPolicy.shouldFallbackToCleanContact(statusCode = 414, regLastErr = 0, usedPushInLastAttempt = true))
        assertTrue(SipPushContactPolicy.shouldFallbackToCleanContact(statusCode = 501, regLastErr = 0, usedPushInLastAttempt = true))

        assertFalse(SipPushContactPolicy.shouldFallbackToCleanContact(statusCode = 408, regLastErr = 0, usedPushInLastAttempt = false))
        assertFalse(SipPushContactPolicy.shouldFallbackToCleanContact(statusCode = 408, regLastErr = 70018, usedPushInLastAttempt = true))
        assertFalse(SipPushContactPolicy.shouldFallbackToCleanContact(statusCode = 400, regLastErr = 70009, usedPushInLastAttempt = true))
        assertFalse(SipPushContactPolicy.shouldFallbackToCleanContact(statusCode = 401, regLastErr = 0, usedPushInLastAttempt = true))
        assertFalse(SipPushContactPolicy.shouldFallbackToCleanContact(statusCode = 503, regLastErr = 0, usedPushInLastAttempt = true))
    }

    @Test
    fun `shouldFallbackStalledPushRegistration triggers at threshold only for active push attempt`() {
        val start = 100_000L
        assertFalse(
            SipPushContactPolicy.shouldFallbackStalledPushRegistration(
                usedPushInLastAttempt = true,
                alreadyInCleanFallback = false,
                startedAtMs = start,
                nowMs = start + SipPushContactPolicy.PUSH_REGISTER_STALL_FALLBACK_MS - 1L
            )
        )
        assertTrue(
            SipPushContactPolicy.shouldFallbackStalledPushRegistration(
                usedPushInLastAttempt = true,
                alreadyInCleanFallback = false,
                startedAtMs = start,
                nowMs = start + SipPushContactPolicy.PUSH_REGISTER_STALL_FALLBACK_MS
            )
        )
        assertFalse(
            SipPushContactPolicy.shouldFallbackStalledPushRegistration(
                usedPushInLastAttempt = false,
                alreadyInCleanFallback = false,
                startedAtMs = start,
                nowMs = start + 20_000L
            )
        )
        assertFalse(
            SipPushContactPolicy.shouldFallbackStalledPushRegistration(
                usedPushInLastAttempt = true,
                alreadyInCleanFallback = true,
                startedAtMs = start,
                nowMs = start + 20_000L
            )
        )
        assertFalse(
            SipPushContactPolicy.shouldFallbackStalledPushRegistration(
                usedPushInLastAttempt = true,
                alreadyInCleanFallback = false,
                startedAtMs = null,
                nowMs = start + 20_000L
            )
        )
    }

    @Test
    fun `cleanContactAccountKey changes on server or transport edits and ignores label or codec edits`() {
        val base = com.ipdial.data.model.SipAccount(
            id = "acc-amarip",
            label = "AmarIP",
            username = "09649375465",
            domain = "sip.amarip.net",
            proxy = "",
            port = null,
            transport = com.ipdial.data.model.Transport.UDP
        )
        val sameServerDifferentLabel = base.copy(
            label = "AmarIP HD",
            domain = " SIP.AMARIP.NET ",
            codec = com.ipdial.data.model.PreferredCodec.G729
        )
        assertEquals(
            SipPushContactPolicy.cleanContactAccountKey(base),
            SipPushContactPolicy.cleanContactAccountKey(sameServerDifferentLabel)
        )

        val changedTransport = base.copy(transport = com.ipdial.data.model.Transport.TCP)
        val changedPort = base.copy(port = 5080)
        val changedDomain = base.copy(domain = "103.129.202.202")
        assertFalse(SipPushContactPolicy.cleanContactAccountKey(base) == SipPushContactPolicy.cleanContactAccountKey(changedTransport))
        assertFalse(SipPushContactPolicy.cleanContactAccountKey(base) == SipPushContactPolicy.cleanContactAccountKey(changedPort))
        assertFalse(SipPushContactPolicy.cleanContactAccountKey(base) == SipPushContactPolicy.cleanContactAccountKey(changedDomain))
    }
}
