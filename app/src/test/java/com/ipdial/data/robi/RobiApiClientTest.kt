package com.ipdial.data.robi

import org.junit.Assert.assertEquals
import org.junit.Test

class RobiApiClientTest {

    @Test
    fun normalizeRobiRootUrl_stripsEnAndDashboardWithoutDoubleEn() {
        assertEquals("https://www.robi.com.bd", RobiApiClient.normalizeRobiRootUrl(""))
        assertEquals("https://www.robi.com.bd", RobiApiClient.normalizeRobiRootUrl("https://www.robi.com.bd/en"))
        assertEquals("https://www.robi.com.bd", RobiApiClient.normalizeRobiRootUrl("https://www.robi.com.bd/en/"))
        assertEquals("https://www.robi.com.bd", RobiApiClient.normalizeRobiRootUrl("www.robi.com.bd/en/dashboard"))
        assertEquals("https://www.robi.com.bd", RobiApiClient.normalizeRobiRootUrl("www.robi.com.bd"))

        assertEquals(
            "https://www.robi.com.bd/en",
            RobiApiClient.normalizeRobiDisplayBaseUrl("https://www.robi.com.bd/en/")
        )
        assertEquals(
            "https://www.robi.com.bd/en",
            RobiApiClient.normalizeRobiDisplayBaseUrl("www.robi.com.bd")
        )
    }
}
