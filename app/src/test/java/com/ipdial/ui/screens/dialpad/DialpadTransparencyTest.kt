package com.ipdial.ui.screens.dialpad

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DialpadTransparencyTest {

    @Test
    fun dialpadPanelAlpha_clampsAndMonotonicallyDecreasesWithTransparency() {
        assertEquals(1f, dialpadPanelAlpha(-0.5f), 0.001f)
        assertEquals(1f, dialpadPanelAlpha(0f), 0.001f)
        assertEquals(0.5f, dialpadPanelAlpha(0.5f), 0.001f)
        assertEquals(0.04f, dialpadPanelAlpha(1f), 0.001f)
        assertEquals(0.04f, dialpadPanelAlpha(2f), 0.001f)
    }

    @Test
    fun dialpadKeyBackdropAlpha_remainsVisibleAtMaxTransparencyAndScalesSmoothly() {
        val opaque = dialpadKeyBackdropAlpha(transparency = 0f, baseAlpha = 0.72f)
        val half = dialpadKeyBackdropAlpha(transparency = 0.5f, baseAlpha = 0.72f)
        val clear = dialpadKeyBackdropAlpha(transparency = 1f, baseAlpha = 0.72f)

        assertEquals(0.72f, opaque, 0.001f)
        assertTrue(half < opaque)
        assertTrue(clear < half)
        assertTrue(clear >= 0.08f)
    }

    @Test
    fun clampDialpadHeightScale_enforcesBoundsAndHandlesNaN() {
        assertEquals(DEFAULT_DIALPAD_HEIGHT_SCALE, clampDialpadHeightScale(Float.NaN), 0.001f)
        assertEquals(MIN_DIALPAD_HEIGHT_SCALE, clampDialpadHeightScale(0.2f), 0.001f)
        assertEquals(1.0f, clampDialpadHeightScale(1.0f), 0.001f)
        assertEquals(MAX_DIALPAD_HEIGHT_SCALE, clampDialpadHeightScale(2.5f), 0.001f)
    }

    @Test
    fun scaledDialpadDp_scalesProportionallyAcrossRange() {
        assertEquals(39f, scaledDialpadDp(52f, 0.75f), 0.001f)
        assertEquals(52f, scaledDialpadDp(52f, 1.0f), 0.001f)
        assertEquals(65f, scaledDialpadDp(52f, 1.25f), 0.001f)
        assertEquals(39f, scaledDialpadDp(52f, 0.1f), 0.001f)
        assertEquals(65f, scaledDialpadDp(52f, 3.0f), 0.001f)
    }

    @Test
    fun defaultDialpadTransparency_enablesSubtleTranslucencyByDefault() {
        assertEquals(0.25f, DEFAULT_DIALPAD_TRANSPARENCY, 0.001f)
        val panelAlpha = dialpadPanelAlpha(DEFAULT_DIALPAD_TRANSPARENCY)
        assertTrue(panelAlpha < 1f && panelAlpha >= 0.7f)
        val keyAlpha = dialpadKeyBackdropAlpha(DEFAULT_DIALPAD_TRANSPARENCY, 0.78f)
        assertTrue(keyAlpha < 0.78f && keyAlpha >= 0.5f)
    }
}
