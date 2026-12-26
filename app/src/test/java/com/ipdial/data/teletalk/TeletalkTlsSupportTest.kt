package com.ipdial.data.teletalk

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class TeletalkTlsSupportTest {

    @Test
    fun sslSocketFactory_initializesWithPlatformBackedTrustManager() {
        val tm = TeletalkTlsSupport.trustManager
        assertTrue(tm.acceptedIssuers.isNotEmpty())
        assertTrue(TeletalkTlsSupport.sslSocketFactory.supportedCipherSuites.isNotEmpty())
    }

    @Test
    fun filterStrongCipherSuites_excludesWeakSuitesAndKeepsModernSuites() {
        val input = arrayOf(
            "TLS_AES_256_GCM_SHA384",
            "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256",
            "TLS_RSA_WITH_RC4_128_SHA",
            "TLS_RSA_WITH_3DES_EDE_CBC_SHA",
            "SSL_RSA_WITH_DES_CBC_SHA",
            "TLS_DH_anon_WITH_AES_128_CBC_SHA",
            "TLS_RSA_WITH_NULL_SHA256",
            "TLS_RSA_EXPORT_WITH_RC4_40_MD5",
            "TLS_ECDHE_RSA_WITH_CHACHA20_POLY1305_SHA256"
        )
        val filtered = TeletalkTlsSupport.filterStrongCipherSuites(input)
        assertArrayEquals(
            arrayOf(
                "TLS_AES_256_GCM_SHA384",
                "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256",
                "TLS_ECDHE_RSA_WITH_CHACHA20_POLY1305_SHA256"
            ),
            filtered
        )
    }

    @Test
    fun readBytesUpTo_returnsDataWithinLimitAndNullWhenOversized() {
        val small = ByteArray(1024) { it.toByte() }
        val readOk = TeletalkTlsSupport.readBytesUpTo(ByteArrayInputStream(small), maxBytes = 2048)
        assertArrayEquals(small, readOk)

        val oversized = ByteArray(4097) { 1 }
        val readOversized = TeletalkTlsSupport.readBytesUpTo(ByteArrayInputStream(oversized), maxBytes = 4096)
        assertNull(readOversized)

        val empty = TeletalkTlsSupport.readBytesUpTo(ByteArrayInputStream(ByteArray(0)), maxBytes = 16)
        assertEquals(0, empty?.size)
    }
}
