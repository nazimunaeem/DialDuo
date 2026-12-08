package com.ipdial.ui.screens.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FullScreenPhotoHeaderSpecTest {

    @Test
    fun photoModeWithContactNameHidesCardAndDuplicateNumber() {
        val spec = resolveFullScreenPhotoHeaderSpec(
            photoMode = true,
            displayName = "Alice",
            number = "+15551234567"
        )

        assertFalse(spec.showCardContainer)
        assertFalse(spec.showSecondaryNumber)
        assertEquals("Alice", spec.primaryText)
    }

    @Test
    fun photoModeWithoutContactNameFallsBackToNumberOnly() {
        val blankNameSpec = resolveFullScreenPhotoHeaderSpec(
            photoMode = true,
            displayName = "",
            number = "+15551234567"
        )
        assertFalse(blankNameSpec.showCardContainer)
        assertFalse(blankNameSpec.showSecondaryNumber)
        assertEquals("+15551234567", blankNameSpec.primaryText)

        val sameAsNumberSpec = resolveFullScreenPhotoHeaderSpec(
            photoMode = true,
            displayName = "+15551234567",
            number = "+15551234567"
        )
        assertFalse(sameAsNumberSpec.showCardContainer)
        assertFalse(sameAsNumberSpec.showSecondaryNumber)
        assertEquals("+15551234567", sameAsNumberSpec.primaryText)
    }

    @Test
    fun standardModeWithContactNamePreservesCardAndSecondaryNumber() {
        val spec = resolveFullScreenPhotoHeaderSpec(
            photoMode = false,
            displayName = "Alice",
            number = "+15551234567"
        )

        assertTrue(spec.showCardContainer)
        assertTrue(spec.showSecondaryNumber)
        assertEquals("Alice", spec.primaryText)
    }

    @Test
    fun standardModeWithoutSeparateNamePreservesCardWithoutDuplicateNumber() {
        val spec = resolveFullScreenPhotoHeaderSpec(
            photoMode = false,
            displayName = "+15551234567",
            number = "+15551234567"
        )

        assertTrue(spec.showCardContainer)
        assertFalse(spec.showSecondaryNumber)
        assertEquals("+15551234567", spec.primaryText)
    }
}
