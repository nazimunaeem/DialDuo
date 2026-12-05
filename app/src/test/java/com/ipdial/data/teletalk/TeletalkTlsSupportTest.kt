package com.ipdial.data.teletalk

import org.junit.Assert.assertTrue
import org.junit.Test

class TeletalkTlsSupportTest {

    @Test
    fun sslSocketFactory_initializesWithPlatformBackedTrustManager() {
        val tm = TeletalkTlsSupport.trustManager
        assertTrue(tm.acceptedIssuers.isNotEmpty())
        assertTrue(TeletalkTlsSupport.sslSocketFactory.supportedCipherSuites.isNotEmpty())
    }
}
