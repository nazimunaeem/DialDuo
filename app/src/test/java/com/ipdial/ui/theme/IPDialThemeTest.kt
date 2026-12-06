package com.ipdial.ui.theme

import androidx.compose.ui.graphics.Color
import com.ipdial.data.model.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IPDialThemeTest {

    @Test
    fun resolveGlassMode_switchesAutoGlassBetweenQuartzAndObsidian() {
        assertEquals(GlassMode.Quartz, resolveGlassMode(ThemeMode.GlassAuto, systemDark = false))
        assertEquals(GlassMode.Obsidian, resolveGlassMode(ThemeMode.GlassAuto, systemDark = true))
    }

    @Test
    fun resolveGlassMode_respectsExplicitGlassAndStandardModes() {
        assertEquals(GlassMode.Quartz, resolveGlassMode(ThemeMode.Quartz, systemDark = true))
        assertEquals(GlassMode.Obsidian, resolveGlassMode(ThemeMode.Obsidian, systemDark = false))
        assertEquals(GlassMode.None, resolveGlassMode(ThemeMode.System, systemDark = false))
        assertEquals(GlassMode.None, resolveGlassMode(ThemeMode.System, systemDark = true))
        assertEquals(GlassMode.None, resolveGlassMode(ThemeMode.Light, systemDark = true))
        assertEquals(GlassMode.None, resolveGlassMode(ThemeMode.Dark, systemDark = false))
        assertEquals(GlassMode.None, resolveGlassMode(ThemeMode.Dynamic, systemDark = true))
    }

    @Test
    fun themePreviewForMode_reflectsAutoGlassInLightAndDark() {
        val lightAuto = themePreviewForMode(ThemeMode.GlassAuto, systemDark = false)
        val darkAuto = themePreviewForMode(ThemeMode.GlassAuto, systemDark = true)
        val quartz = themePreviewForMode(ThemeMode.Quartz)
        val obsidian = themePreviewForMode(ThemeMode.Obsidian)

        assertEquals(ThemeMode.GlassAuto, lightAuto.mode)
        assertEquals("Auto Glass", lightAuto.label)
        assertEquals(quartz.background, lightAuto.background)
        assertEquals(quartz.primary, lightAuto.primary)

        assertEquals(ThemeMode.GlassAuto, darkAuto.mode)
        assertEquals("Auto Glass", darkAuto.label)
        assertEquals(obsidian.background, darkAuto.background)
        assertEquals(obsidian.primary, darkAuto.primary)
    }

    @Test
    fun glassFallbackSurfaceColor_isOpaqueForGlassModes() {
        assertTrue(glassFallbackSurfaceColor(GlassMode.Quartz).alpha == 1f)
        assertTrue(glassFallbackSurfaceColor(GlassMode.Obsidian).alpha == 1f)
        assertEquals(Color.Transparent, glassFallbackSurfaceColor(GlassMode.None))
    }
}
