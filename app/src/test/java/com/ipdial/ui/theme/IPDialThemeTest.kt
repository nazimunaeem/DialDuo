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

    @Test
    fun liquidGlassAngles_matchFixedCssSpecs() {
        assertEquals(-75f, LIQUID_GLASS_ANGLE_1_DEG, 0.001f)
        assertEquals(-45f, LIQUID_GLASS_ANGLE_2_DEG, 0.001f)
    }

    @Test
    fun angledLinearGradientOffsets_respectsCssAngleDirection() {
        val (s1, e1) = angledLinearGradientOffsets(200f, 100f, LIQUID_GLASS_ANGLE_1_DEG)
        // -75deg moves right-to-left and slightly bottom-to-top
        assertTrue(e1.x < s1.x)
        assertTrue(e1.y < s1.y)
        // Centered around box center (100, 50)
        assertEquals(100f, (s1.x + e1.x) * 0.5f, 0.01f)
        assertEquals(50f, (s1.y + e1.y) * 0.5f, 0.01f)

        val (s2, e2) = angledLinearGradientOffsets(120f, 120f, LIQUID_GLASS_ANGLE_2_DEG)
        // -45deg on a square maps bottom-right corner to top-left corner
        assertEquals(120f, s2.x, 0.01f)
        assertEquals(120f, s2.y, 0.01f)
        assertEquals(0f, e2.x, 0.01f)
        assertEquals(0f, e2.y, 0.01f)
    }

    @Test
    fun defaultThemeMode_isAutoGlass() {
        assertEquals(ThemeMode.GlassAuto, com.ipdial.data.repository.AccountRepository.DEFAULT_THEME_MODE)
        assertEquals(ThemeMode.GlassAuto, com.ipdial.data.repository.AccountRepository.parseThemeMode(null))
        assertEquals(ThemeMode.GlassAuto, com.ipdial.data.repository.AccountRepository.parseThemeMode(""))
        assertEquals(ThemeMode.GlassAuto, com.ipdial.data.repository.AccountRepository.parseThemeMode("UnknownTheme"))
        assertEquals(ThemeMode.Obsidian, com.ipdial.data.repository.AccountRepository.parseThemeMode("Obsidian"))
        assertEquals(ThemeMode.System, com.ipdial.data.repository.AccountRepository.parseThemeMode("System"))
    }
}
