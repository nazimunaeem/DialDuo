package com.ipdial.data.truename

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrueNameRepositoryTest {

    @Test
    fun extractNumberFromSipOrSim_handlesSipSipsTelSpacesAndDoubleZero() {
        assertEquals("+8801712345678", TrueNameUtils.extractNumberFromSipOrSim("sip:+8801712345678@pbx.example.com"))
        assertEquals("+8801712345678", TrueNameUtils.extractNumberFromSipOrSim("sips:+8801712345678@sip.example.com;transport=tls"))
        assertEquals("01712345678", TrueNameUtils.extractNumberFromSipOrSim("tel:01712-345 678"))
        assertEquals("+8801712345678", TrueNameUtils.extractNumberFromSipOrSim("008801712345678"))
        assertEquals("", TrueNameUtils.extractNumberFromSipOrSim("sip:alice@example.com"))
    }

    @Test
    fun normalizeNumberForOtp_stripsNonDigitsAndLeadingZero() {
        assertEquals("1712345678", TrueNameUtils.normalizeNumberForOtp("01712-345 678"))
        assertEquals("1712345678", TrueNameUtils.normalizeNumberForOtp("1712345678"))
        assertEquals("012345", TrueNameUtils.normalizeNumberForOtp("012345"))
    }

    @Test
    fun canonicalKeyAndCandidateKeys_matchAcrossLocalInternationalAndSipFormats() {
        val canonicalLocal = TrueNameUtils.canonicalKey("01712345678", "BD")
        val canonicalIntl = TrueNameUtils.canonicalKey("+8801712345678", "BD")
        val canonicalSip = TrueNameUtils.canonicalKey("sip:+8801712345678@sip.amarip.net", "BD")
        val canonicalNoPlus = TrueNameUtils.canonicalKey("8801712345678", "BD")

        assertEquals("+8801712345678", canonicalLocal)
        assertEquals(canonicalLocal, canonicalIntl)
        assertEquals(canonicalLocal, canonicalSip)
        assertEquals(canonicalLocal, canonicalNoPlus)

        val sipCandidates = TrueNameUtils.lookupCandidateKeys("sip:01712345678@pbx.example", "BD")
        assertTrue(sipCandidates.contains("+8801712345678"))
        assertTrue(sipCandidates.contains("d10:1712345678"))
    }

    @Test
    fun isLookupablePhoneNumberAndValidOtp_validateBounds() {
        assertTrue(TrueNameUtils.isLookupablePhoneNumber("+8801712345678"))
        assertTrue(TrueNameUtils.isLookupablePhoneNumber("sip:01712345678@pbx.net"))
        assertFalse(TrueNameUtils.isLookupablePhoneNumber("101"))
        assertFalse(TrueNameUtils.isLookupablePhoneNumber("sip:support@pbx.net"))

        assertTrue(TrueNameUtils.isValidOtp("123456"))
        assertFalse(TrueNameUtils.isValidOtp("12"))
        assertFalse(TrueNameUtils.isValidOtp("12a456"))
    }

    @Test
    fun buildCacheIndex_resolvesCachedCallerAcrossSimAndSipFormats() {
        val stored = TrueNameEntry(
            normalizedKey = "+8801712345678",
            displayNumber = "+8801712345678",
            callerName = "Ariful Islam",
            imageUrl = "https://example.com/avatar.jpg",
            address = "Dhaka, Bangladesh",
            isSpam = false,
            spamScore = 0,
            updatedAtMs = 1_700_000_000_000L
        )
        val index = TrueNameRepository.buildCacheIndex(listOf(stored), "BD")

        val queries = listOf(
            "01712345678",
            "+8801712345678",
            "8801712345678",
            "008801712345678",
            "sip:+8801712345678@sip.example.com",
            "sip:01712345678@pbx.example.com"
        )
        for (query in queries) {
            val keys = TrueNameUtils.lookupCandidateKeys(query, "BD")
            val hit = keys.firstNotNullOfOrNull { index[it] }
            assertNotNull("Expected cache hit for $query", hit)
            assertEquals("Ariful Islam", hit?.callerName)
        }

        val missKeys = TrueNameUtils.lookupCandidateKeys("01899999999", "BD")
        assertNull(missKeys.firstNotNullOfOrNull { index[it] })
    }

    @Test
    fun trueNameEntry_roundTripsEntityFieldsAndFormatsDisplayPrefix() {
        val entry = TrueNameEntry(
            normalizedKey = "+8801811223344",
            displayNumber = "+8801811223344",
            callerName = "Rahim Uddin",
            imageUrl = "https://cdn.example.com/p.png",
            address = "Chattogram, Bangladesh",
            isSpam = true,
            spamType = "TELEMARKETER",
            spamScore = 42,
            updatedAtMs = 1_700_000_555_000L
        )
        val restored = TrueNameEntry.fromEntity(entry.toEntity())
        assertEquals(entry, restored)
        assertEquals("T Rahim Uddin", TrueNameUtils.formatTrueNameDisplay(restored.callerName))
        assertEquals("", TrueNameUtils.formatTrueNameDisplay("   "))
    }

    @Test
    fun selectUnknownHandlesForPrefetch_filtersContactsCachedFailedNonPhoneAndDuplicates() {
        val visible = listOf(
            "01711111111",                          // Saved contact -> skip
            "sip:+8801722222222@pbx.example.com",   // Cached TrueName -> skip
            "01733333333",                          // Recently attempted -> skip
            "sip:support@example.com",              // Non-phone SIP URI -> skip
            "101",                                  // Short code -> skip
            "01744444444",                          // Eligible #1
            "sip:+8801744444444@sip.amarip.net",    // Duplicate canonical key of #1 -> skip
            "+8801855555555"                        // Eligible #2
        )

        val selected = TrueNameRepository.selectUnknownHandlesForPrefetch(
            visibleHandles = visible,
            countryIso = "BD",
            isLoggedIn = true,
            autoLookupEnabled = true,
            isContact = { it.contains("1711111111") },
            isCached = { it.contains("1722222222") },
            isRecentlyAttempted = { it.contains("1733333333") }
        )

        assertEquals(listOf("01744444444", "+8801855555555"), selected)

        assertTrue(
            TrueNameRepository.selectUnknownHandlesForPrefetch(
                visibleHandles = visible,
                countryIso = "BD",
                isLoggedIn = false,
                autoLookupEnabled = true,
                isContact = { false },
                isCached = { false },
                isRecentlyAttempted = { false }
            ).isEmpty()
        )
        assertTrue(
            TrueNameRepository.selectUnknownHandlesForPrefetch(
                visibleHandles = visible,
                countryIso = "BD",
                isLoggedIn = true,
                autoLookupEnabled = false,
                isContact = { false },
                isCached = { false },
                isRecentlyAttempted = { false }
            ).isEmpty()
        )
    }

    @Test
    fun formatSearchErrorMessage_handlesHttp426AndDetails() {
        val json426 = """{"message":"Please update your app"}"""
        assertEquals(
            "Truecaller rejected this client version (HTTP 426): Please update your app",
            TrueNameApiClient.formatSearchErrorMessage(426, json426)
        )
        assertTrue(
            TrueNameApiClient.formatSearchErrorMessage(426, "<html>Upgrade Required</html>")
                .contains("HTTP 426")
        )
        assertTrue(
            TrueNameApiClient.formatSearchErrorMessage(426, "")
                .contains("OTP")
        )
        assertEquals("HTTP 503", TrueNameApiClient.formatSearchErrorMessage(503, ""))
        assertEquals(
            "HTTP 403 - Blocked",
            TrueNameApiClient.formatSearchErrorMessage(403, """{"error":"Blocked"}""")
        )
        assertTrue(TrueNameApiClient.DEFAULT_SEARCH_USER_AGENT.startsWith("Truecaller/26."))
        assertTrue(TrueNameApiClient.FALLBACK_SEARCH_USER_AGENT != TrueNameApiClient.DEFAULT_SEARCH_USER_AGENT)
    }
}
