package com.ipdial.service

import com.ipdial.data.model.PreferredCodec
import com.ipdial.data.model.RegStatus
import com.ipdial.data.model.SipAccount
import com.ipdial.data.model.Transport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SipRegistrationPolicyTest {

    @Test
    fun extractSipStatusCode_parsesSwigEnumErrorFallback() {
        val code = SipRegistrationPolicy.extractSipStatusCode(
            rawEnumValue = null,
            exceptionMessage = "No enum class org.pjsip.pjsua2.pjsip_status_code with value 502"
        )
        assertEquals(502, code)
    }

    @Test
    fun classifyRegistrationOutcome_flagsTransportErrorsInsteadOfStuckRegistering() {
        assertEquals(
            RegStatus.ERROR,
            SipRegistrationPolicy.classifyRegistrationOutcome(
                statusCode = 0,
                isActive = false,
                regLastErr = 171060,
                reason = ""
            )
        )
        assertEquals(
            RegStatus.ERROR,
            SipRegistrationPolicy.classifyRegistrationOutcome(
                statusCode = 0,
                isActive = false,
                regLastErr = 0,
                reason = "Request Timeout"
            )
        )
        assertEquals(
            RegStatus.REGISTERING,
            SipRegistrationPolicy.classifyRegistrationOutcome(
                statusCode = 0,
                isActive = false,
                regLastErr = 0,
                reason = ""
            )
        )
    }

    @Test
    fun computeRetryDelayMs_growsAndCapsAt30Seconds() {
        assertEquals(5_000L, SipRegistrationPolicy.computeRetryDelayMs(1))
        assertEquals(10_000L, SipRegistrationPolicy.computeRetryDelayMs(2))
        assertEquals(20_000L, SipRegistrationPolicy.computeRetryDelayMs(3))
        assertEquals(30_000L, SipRegistrationPolicy.computeRetryDelayMs(4))
        assertEquals(30_000L, SipRegistrationPolicy.computeRetryDelayMs(9))
    }

    @Test
    fun isRegisteringStuck_respectsTimeoutThreshold() {
        assertFalse(SipRegistrationPolicy.isRegisteringStuck(null, 100_000L))
        assertFalse(SipRegistrationPolicy.isRegisteringStuck(60_000L, 104_999L))
        assertTrue(SipRegistrationPolicy.isRegisteringStuck(60_000L, 105_000L))
    }

    @Test
    fun hasAccountRegistrationConfigChanged_ignoresLabelAndNormalizedBlankAuthUser() {
        val base = SipAccount(
            id = "acc-1",
            label = "Work",
            username = "1001",
            authUsername = null,
            password = "secret",
            domain = "sip.example.com",
            transport = Transport.UDP,
            enabledCodecs = setOf(PreferredCodec.G711A, PreferredCodec.G729)
        )
        val sameWithBlankAuth = base.copy(label = "Office", authUsername = "", isDefault = true)
        assertFalse(SipRegistrationPolicy.hasAccountRegistrationConfigChanged(base, sameWithBlankAuth))

        val changedDomain = base.copy(domain = "sip2.example.com")
        assertTrue(SipRegistrationPolicy.hasAccountRegistrationConfigChanged(base, changedDomain))

        val changedTransport = base.copy(transport = Transport.TCP)
        assertTrue(SipRegistrationPolicy.hasAccountRegistrationConfigChanged(base, changedTransport))
    }

    @Test
    fun shouldReconnectOnNetworkTransition_detectsIpOrLinkChanges() {
        assertFalse(
            SipRegistrationPolicy.shouldReconnectOnNetworkTransition(
                prevNetworkKey = "100|v=true|t=wifi|a=192.168.1.10",
                nextNetworkKey = "100|v=true|t=wifi|a=192.168.1.10",
                isOnline = true,
                hasUnregisteredOrMissingAccount = false
            )
        )
        assertTrue(
            SipRegistrationPolicy.shouldReconnectOnNetworkTransition(
                prevNetworkKey = "100|v=true|t=wifi|a=192.168.1.10",
                nextNetworkKey = "100|v=true|t=wifi|a=192.168.1.44",
                isOnline = true,
                hasUnregisteredOrMissingAccount = false
            )
        )
        assertFalse(
            SipRegistrationPolicy.shouldReconnectOnNetworkTransition(
                prevNetworkKey = "100|v=true|t=wifi|a=192.168.1.10",
                nextNetworkKey = "200|v=true|t=cell|a=10.0.0.2",
                isOnline = false,
                hasUnregisteredOrMissingAccount = true
            )
        )
    }
}
