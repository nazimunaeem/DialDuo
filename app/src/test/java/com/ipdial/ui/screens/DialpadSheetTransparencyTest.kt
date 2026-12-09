package com.ipdial.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class DialpadSheetTransparencyTest {

    @Test
    fun defaultsUseGlassTransparencyOnlyInGlassTheme() {
        assertEquals(0.62f, resolveDialpadSheetTransparency(customTransparency = null, isGlass = true), 0.001f)
        assertEquals(0.38f, resolveDialpadSheetAlpha(customTransparency = null, isGlass = true), 0.001f)

        assertEquals(0.0f, resolveDialpadSheetTransparency(customTransparency = null, isGlass = false), 0.001f)
        assertEquals(1.0f, resolveDialpadSheetAlpha(customTransparency = null, isGlass = false), 0.001f)
    }

    @Test
    fun customTransparencyOverridesDefaultAndClampsBounds() {
        assertEquals(0.45f, resolveDialpadSheetTransparency(customTransparency = 0.45f, isGlass = false), 0.001f)
        assertEquals(0.55f, resolveDialpadSheetAlpha(customTransparency = 0.45f, isGlass = false), 0.001f)

        assertEquals(1.0f, resolveDialpadSheetTransparency(customTransparency = 1.6f, isGlass = true), 0.001f)
        assertEquals(0.0f, resolveDialpadSheetAlpha(customTransparency = 1.6f, isGlass = true), 0.001f)

        assertEquals(0.0f, resolveDialpadSheetTransparency(customTransparency = -0.3f, isGlass = true), 0.001f)
        assertEquals(1.0f, resolveDialpadSheetAlpha(customTransparency = -0.3f, isGlass = true), 0.001f)
    }
}
