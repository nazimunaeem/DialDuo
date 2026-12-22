package com.ipdial.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallerNameResolverTest {

    @Test
    fun isPhoneLikeLabel_detectsBlankPlaceholdersAndNumbers() {
        assertTrue(CallerNameResolver.isPhoneLikeLabel(""))
        assertTrue(CallerNameResolver.isPhoneLikeLabel("   "))
        assertTrue(CallerNameResolver.isPhoneLikeLabel("Unknown"))
        assertTrue(CallerNameResolver.isPhoneLikeLabel("anonymous"))
        assertTrue(CallerNameResolver.isPhoneLikeLabel("01712345678", "01712345678"))
        assertTrue(CallerNameResolver.isPhoneLikeLabel("+880 1712-345678", "01712345678"))
        assertTrue(CallerNameResolver.isPhoneLikeLabel("sip:01712345678@sip.amarip.net", "01712345678"))
        assertTrue(CallerNameResolver.isPhoneLikeLabel("+8801911223344", ""))
        assertFalse(CallerNameResolver.isPhoneLikeLabel("Alice", "01712345678"))
        assertFalse(CallerNameResolver.isPhoneLikeLabel("Dhaka Office", "09649375465"))
    }

    @Test
    fun formatNameWithNumber_combinesDistinctNameAndNumber() {
        assertEquals(
            "Alice (01712345678)",
            CallerNameResolver.formatNameWithNumber("Alice", "01712345678")
        )
        assertEquals(
            "01712345678",
            CallerNameResolver.formatNameWithNumber("01712345678", "01712345678")
        )
        assertEquals(
            "01712345678",
            CallerNameResolver.formatNameWithNumber("+880 1712-345678", "01712345678")
        )
        assertEquals(
            "Alice",
            CallerNameResolver.formatNameWithNumber("Alice", "")
        )
        assertEquals(
            "01712345678",
            CallerNameResolver.formatNameWithNumber("", "01712345678")
        )
        assertEquals(
            "Unknown",
            CallerNameResolver.formatNameWithNumber("", "")
        )
    }

    @Test
    fun formatPrimaryTitle_prefersResolvedNameElseDialNumber() {
        assertEquals(
            "Alice",
            CallerNameResolver.formatPrimaryTitle(
                ResolvedCallerInfo("Alice", "01712345678", CallerNameSource.CONTACT)
            )
        )
        assertEquals(
            "01712345678",
            CallerNameResolver.formatPrimaryTitle(
                ResolvedCallerInfo("", "01712345678", CallerNameSource.UNKNOWN)
            )
        )
        assertEquals(
            "01712345678",
            CallerNameResolver.formatPrimaryTitle(
                ResolvedCallerInfo("+8801712345678", "01712345678", CallerNameSource.CALLER_ID)
            )
        )
        assertEquals(
            "Unknown",
            CallerNameResolver.formatPrimaryTitle(
                ResolvedCallerInfo("", "", CallerNameSource.UNKNOWN)
            )
        )
    }

    @Test
    fun selectBestCallerInfo_enforcesPrecedenceAndPreservesTrueNameSource() {
        val contactWins = CallerNameResolver.selectBestCallerInfo(
            dialNumber = "01712345678",
            contactName = "Saved Alice",
            existingName = "CallerId Alice",
            trueName = "TrueName Alice"
        )
        assertEquals("Saved Alice", contactWins.name)
        assertEquals(CallerNameSource.CONTACT, contactWins.source)
        assertTrue(contactWins.hasResolvedName)
        assertFalse(contactWins.isTrueName)

        val callerIdWinsWhenDifferentFromTrueName = CallerNameResolver.selectBestCallerInfo(
            dialNumber = "01712345678",
            contactName = null,
            existingName = "CNAM Bob",
            trueName = "TrueName Bob"
        )
        assertEquals("CNAM Bob", callerIdWinsWhenDifferentFromTrueName.name)
        assertEquals(CallerNameSource.CALLER_ID, callerIdWinsWhenDifferentFromTrueName.source)
        assertFalse(callerIdWinsWhenDifferentFromTrueName.isTrueName)

        val preservesTrueNameWhenExistingMatches = CallerNameResolver.selectBestCallerInfo(
            dialNumber = "01712345678",
            contactName = null,
            existingName = "TrueName Carol",
            trueName = "trueName carol"
        )
        assertEquals("trueName carol", preservesTrueNameWhenExistingMatches.name)
        assertEquals(CallerNameSource.TRUENAME, preservesTrueNameWhenExistingMatches.source)
        assertTrue(preservesTrueNameWhenExistingMatches.isTrueName)

        val trueNameUsedWhenExistingIsPhoneLike = CallerNameResolver.selectBestCallerInfo(
            dialNumber = "01712345678",
            contactName = "01712345678",
            existingName = "+880 1712-345678",
            trueName = "TrueName Dave"
        )
        assertEquals("TrueName Dave", trueNameUsedWhenExistingIsPhoneLike.name)
        assertEquals(CallerNameSource.TRUENAME, trueNameUsedWhenExistingIsPhoneLike.source)
        assertTrue(trueNameUsedWhenExistingIsPhoneLike.isTrueName)

        val unknownWhenOnlyPhoneNumbers = CallerNameResolver.selectBestCallerInfo(
            dialNumber = "01712345678",
            contactName = "",
            existingName = "01712345678",
            trueName = "Unknown"
        )
        assertEquals("", unknownWhenOnlyPhoneNumbers.name)
        assertEquals(CallerNameSource.UNKNOWN, unknownWhenOnlyPhoneNumbers.source)
        assertFalse(unknownWhenOnlyPhoneNumbers.hasResolvedName)
        assertFalse(unknownWhenOnlyPhoneNumbers.isTrueName)
    }
}
