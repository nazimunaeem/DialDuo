package com.ipdial.ui.screens.call

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Velocity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class ModernIncomingCallStylesTest {

    @Test
    fun clampOmniOffset_leavesOffsetInsideRadiusUnchanged() {
        val input = Offset(30f, -40f)
        val clamped = clampOmniOffset(input, maxDragPx = 100f)
        assertEquals(30f, clamped.x, 0.001f)
        assertEquals(-40f, clamped.y, 0.001f)
    }

    @Test
    fun clampOmniOffset_clampsRadiallyPreservingDirection() {
        val input = Offset(120f, 160f) // dist = 200
        val clamped = clampOmniOffset(input, maxDragPx = 100f)
        assertEquals(60f, clamped.x, 0.001f)
        assertEquals(80f, clamped.y, 0.001f)
        assertEquals(100f, hypot(clamped.x, clamped.y), 0.001f)
    }

    @Test
    fun clampOmniOffset_returnsZeroForNonPositiveRadius() {
        assertEquals(Offset.Zero, clampOmniOffset(Offset(10f, 20f), maxDragPx = 0f))
        assertEquals(Offset.Zero, clampOmniOffset(Offset(-10f, 20f), maxDragPx = -5f))
    }

    @Test
    fun omniHelpers_computeDistanceAndVelocityMagnitude() {
        assertEquals(50f, resolveOmniDistance(Offset(-30f, 40f)), 0.001f)
        assertEquals(500f, resolveOmniVelocity(Velocity(-300f, -400f)), 0.001f)
    }

    @Test
    fun shouldTriggerOmniSwipe_supportsAnyDirectionByThresholdOrFlick() {
        // Past distance threshold regardless of velocity
        assertTrue(
            shouldTriggerOmniSwipe(
                distancePx = 55f,
                thresholdPx = 52f,
                velocityPxPerSec = 0f,
                velocityThresholdPxPerSec = 480f,
                minFlickDistancePx = 26f
            )
        )
        // Fast flick past minimum distance
        assertTrue(
            shouldTriggerOmniSwipe(
                distancePx = 30f,
                thresholdPx = 52f,
                velocityPxPerSec = 520f,
                velocityThresholdPxPerSec = 480f,
                minFlickDistancePx = 26f
            )
        )
        // Too short even if fast
        assertFalse(
            shouldTriggerOmniSwipe(
                distancePx = 20f,
                thresholdPx = 52f,
                velocityPxPerSec = 900f,
                velocityThresholdPxPerSec = 480f,
                minFlickDistancePx = 26f
            )
        )
        // Too slow and below threshold
        assertFalse(
            shouldTriggerOmniSwipe(
                distancePx = 40f,
                thresholdPx = 52f,
                velocityPxPerSec = 200f,
                velocityThresholdPxPerSec = 480f,
                minFlickDistancePx = 26f
            )
        )
    }

    @Test
    fun clampVerticalAnswerOffset_respectsUpAndDownLimits() {
        assertEquals(-108f, clampVerticalAnswerOffset(-180f, maxUpPx = 108f, maxDownPx = 14f), 0.001f)
        assertEquals(14f, clampVerticalAnswerOffset(60f, maxUpPx = 108f, maxDownPx = 14f), 0.001f)
        assertEquals(-42f, clampVerticalAnswerOffset(-42f, maxUpPx = 108f, maxDownPx = 14f), 0.001f)
    }

    @Test
    fun upwardHelpers_ignoreDownwardMotion() {
        assertEquals(0f, resolveUpwardSwipeDistance(25f), 0.001f)
        assertEquals(35f, resolveUpwardSwipeDistance(-35f), 0.001f)
        assertEquals(0f, resolveUpwardSwipeVelocity(400f), 0.001f)
        assertEquals(650f, resolveUpwardSwipeVelocity(-650f), 0.001f)
    }

    @Test
    fun shouldTriggerUpwardSwipe_triggersOnlyOnUpwardThresholdOrFlick() {
        assertTrue(
            shouldTriggerUpwardSwipe(
                distancePx = 54f,
                thresholdPx = 54f,
                upwardVelocityPxPerSec = 0f,
                velocityThresholdPxPerSec = 480f,
                minFlickDistancePx = 26f
            )
        )
        assertTrue(
            shouldTriggerUpwardSwipe(
                distancePx = 28f,
                thresholdPx = 54f,
                upwardVelocityPxPerSec = 500f,
                velocityThresholdPxPerSec = 480f,
                minFlickDistancePx = 26f
            )
        )
        assertFalse(
            shouldTriggerUpwardSwipe(
                distancePx = 0f,
                thresholdPx = 54f,
                upwardVelocityPxPerSec = 0f,
                velocityThresholdPxPerSec = 480f,
                minFlickDistancePx = 26f
            )
        )
        assertFalse(
            shouldTriggerUpwardSwipe(
                distancePx = 30f,
                thresholdPx = 54f,
                upwardVelocityPxPerSec = 100f,
                velocityThresholdPxPerSec = 480f,
                minFlickDistancePx = 26f
            )
        )
    }

    @Test
    fun computeChevronWaveFrame_peaksAtMatchingAnchorAndHandlesZeroCount() {
        val empty = computeChevronWaveFrame(phase = 0.5f, index = 0, totalCount = 0)
        assertEquals(0f, empty.alpha, 0.001f)

        val bottomAtStart = computeChevronWaveFrame(phase = 0f, index = 0, totalCount = 5)
        val topAtStart = computeChevronWaveFrame(phase = 0f, index = 4, totalCount = 5)
        assertTrue(bottomAtStart.alpha > topAtStart.alpha)
        assertTrue(bottomAtStart.scale > topAtStart.scale)
        assertTrue(bottomAtStart.offsetYDp < 0f)

        val midAtHalf = computeChevronWaveFrame(phase = 0.5f, index = 2, totalCount = 5)
        val bottomAtHalf = computeChevronWaveFrame(phase = 0.5f, index = 0, totalCount = 5)
        assertTrue(midAtHalf.alpha > bottomAtHalf.alpha)

        val wrappedNearZero = computeChevronWaveFrame(phase = 1.0f, index = 0, totalCount = 5)
        assertEquals(bottomAtStart.alpha, wrappedNearZero.alpha, 0.001f)
    }
}
