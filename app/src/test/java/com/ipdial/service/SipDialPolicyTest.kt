package com.ipdial.service

import com.ipdial.data.model.SipAccount
import com.ipdial.data.model.Transport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SipDialPolicyTest {

    @Test
    fun formatDialUri_stripsControlAndZeroWidthCharacters() {
        val account = SipAccount(domain = "sip.example.com", transport = Transport.UDP)
        assertEquals(
            "sip:1001@sip.example.com",
            SipDialPolicy.formatDialUri("1001\r\n\u0000", account)
        )
        assertEquals(
            "sip:01711223344@sip.example.com",
            SipDialPolicy.formatDialUri("\u200B01711-223344\uFEFF", account)
        )
    }

    @Test
    fun formatDialUri_sanitizesDirtyAccountDomainAndIpv6Hosts() {
        val dirtyAccount = SipAccount(
            domain = " https://pbx.example.com:5080/api ",
            port = null,
            transport = Transport.TCP
        )
        assertEquals(
            "sip:1002@pbx.example.com:5080;transport=tcp",
            SipDialPolicy.formatDialUri("1002", dirtyAccount)
        )

        val ipv6Account = SipAccount(
            domain = "2001:db8::1",
            port = 5061,
            transport = Transport.TLS
        )
        assertEquals(
            "sip:alice@[2001:db8::1]:5061;transport=tls",
            SipDialPolicy.formatDialUri("alice", ipv6Account)
        )
    }

    @Test
    fun formatDialUri_normalizesExplicitSipAndSipsUrisWithSpacesAndBrackets() {
        val tlsAccount = SipAccount(domain = "ignored.example.com", transport = Transport.TLS)
        assertEquals(
            "sips:bob@pbx.company.com:5061;transport=tls",
            SipDialPolicy.formatDialUri(" <sips:bob @ https://pbx.company.com:5061> ", tlsAccount)
        )
        assertEquals(
            "sip:1001@sip.example.com;transport=tls",
            SipDialPolicy.formatDialUri("\"John Doe\" <sip:1001@sip.example.com>", tlsAccount)
        )
        assertEquals(
            "sip:charlie@voip.example.com;transport=tcp",
            SipDialPolicy.formatDialUri("sip:charlie@voip.example.com;transport=tcp", tlsAccount)
        )
    }

    @Test
    fun formatDialUri_returnsEmptyForBlankSymbolOnlyOrMissingDomain() {
        val validAccount = SipAccount(domain = "sip.example.com", transport = Transport.UDP)
        assertEquals("", SipDialPolicy.formatDialUri("   \u200B\n", validAccount))
        assertEquals("", SipDialPolicy.formatDialUri("---()...", validAccount))
        assertEquals("", SipDialPolicy.formatDialUri("sip:@sip.example.com", validAccount))

        val blankDomainAccount = SipAccount(domain = "   ", transport = Transport.UDP)
        assertEquals("", SipDialPolicy.formatDialUri("1001", blankDomainAccount))
        assertEquals("", SipDialPolicy.formatDialUri("1001", null))
    }

    @Test
    fun hasDialableUserPart_validatesBothUserAndHostParts() {
        assertTrue(SipDialPolicy.hasDialableUserPart("sip:1001@sip.example.com"))
        assertTrue(SipDialPolicy.hasDialableUserPart("SIPS:alice@[2001:db8::1]:5061;transport=tls"))
        assertFalse(SipDialPolicy.hasDialableUserPart(""))
        assertFalse(SipDialPolicy.hasDialableUserPart("sip:1001"))
        assertFalse(SipDialPolicy.hasDialableUserPart("sip:@sip.example.com"))
        assertFalse(SipDialPolicy.hasDialableUserPart("sip:1001@"))
        assertFalse(SipDialPolicy.hasDialableUserPart("sip:;transport=tcp@"))
    }
}
