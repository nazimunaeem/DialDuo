package com.ipdial.util

import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallLogEntry
import com.ipdial.data.model.CallTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TrueLookupHelperTest {

    @Test
    fun normalizeLookupCacheKey_matchesTenDigitSuffixWhenLonger() {
        assertEquals("1728867896", TrueLookupHelper.normalizeLookupCacheKey("+8801728867896"))
        assertEquals("1728867896", TrueLookupHelper.normalizeLookupCacheKey("01728867896"))
        assertEquals("16400", TrueLookupHelper.normalizeLookupCacheKey("16400"))
        assertEquals("", TrueLookupHelper.normalizeLookupCacheKey("Private"))
    }

    @Test
    fun inspectPhoneNumber_detectsBdCarriersAndInternationalRegions() {
        val gp = TrueLookupHelper.inspectPhoneNumber("+880 1728-867896")
        assertNotNull(gp)
        assertEquals("Bangladesh (+880)", gp?.countryName)
        assertEquals("BD", gp?.countryIso)
        assertEquals("Grameenphone", gp?.carrierName)
        assertEquals("Mobile", gp?.numberKind)

        val robiLocal = TrueLookupHelper.inspectPhoneNumber("01812345678", "BD")
        assertEquals("Robi", robiLocal?.carrierName)
        assertEquals("+8801812345678", robiLocal?.internationalNumber)

        val airtel = TrueLookupHelper.inspectPhoneNumber("01612345678", "BD")
        assertEquals("Airtel", airtel?.carrierName)

        val banglalink = TrueLookupHelper.inspectPhoneNumber("01912345678", "BD")
        assertEquals("Banglalink", banglalink?.carrierName)

        val teletalk = TrueLookupHelper.inspectPhoneNumber("01512345678", "BD")
        assertEquals("Teletalk", teletalk?.carrierName)

        val iptsp = TrueLookupHelper.inspectPhoneNumber("09612345678", "BD")
        assertEquals("BD IP Phone (IPTSP)", iptsp?.carrierName)
        assertEquals("IP Telephony", iptsp?.numberKind)

        val us = TrueLookupHelper.inspectPhoneNumber("+12025550199")
        assertEquals("United States / Canada (+1)", us?.countryName)
        assertEquals("US", us?.countryIso)
    }

    @Test
    fun inspectPhoneNumber_handlesSipAddressesAndRejectsInvalidTokens() {
        val sip = TrueLookupHelper.inspectPhoneNumber("sip:alice@example.com")
        assertNotNull(sip)
        assertEquals("SIP Address", sip?.numberKind)
        assertEquals("SIP / VoIP", sip?.carrierName)

        assertNull(TrueLookupHelper.inspectPhoneNumber(""))
        assertNull(TrueLookupHelper.inspectPhoneNumber("-1"))
        assertNull(TrueLookupHelper.inspectPhoneNumber("Private number"))
        assertNull(TrueLookupHelper.inspectPhoneNumber("Unknown"))
    }

    @Test
    fun resolveCachedNameFromHistory_findsPreviousCallerNameIgnoringPlaceholders() {
        val entries = listOf(
            CallLogEntry(
                id = "1",
                remoteUri = "+8801728867896",
                remoteDisplayName = "+8801728867896",
                direction = CallDirection.INCOMING,
                timestampMs = 2000L,
                durationSeconds = 0,
                missed = true,
                accountId = "sim_1",
                transport = CallTransport.SIM
            ),
            CallLogEntry(
                id = "2",
                remoteUri = "01728867896",
                remoteDisplayName = "Unknown",
                direction = CallDirection.INCOMING,
                timestampMs = 1500L,
                durationSeconds = 0,
                missed = false,
                accountId = "sim_1",
                transport = CallTransport.SIM
            ),
            CallLogEntry(
                id = "3",
                remoteUri = "01728867896",
                remoteDisplayName = "Tariq Hasan",
                direction = CallDirection.OUTGOING,
                timestampMs = 1000L,
                durationSeconds = 42,
                missed = false,
                accountId = "sip_1",
                transport = CallTransport.SIP
            )
        )

        assertEquals(
            "Tariq Hasan",
            TrueLookupHelper.resolveCachedNameFromHistory("+8801728867896", entries)
        )
        assertNull(TrueLookupHelper.resolveCachedNameFromHistory("+8801811111111", entries))
    }
}
