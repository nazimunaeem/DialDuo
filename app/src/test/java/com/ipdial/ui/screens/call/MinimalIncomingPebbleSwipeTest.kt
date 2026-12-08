package com.ipdial.ui.screens.call

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Velocity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MinimalIncomingPebbleSwipeTest {

    @Test
    fun declinePebbleTriggersOnUpOrRightAndNotOppositeDirections() {
        val threshold = 100f

        // Straight Up (-y)
        val up = clampPebbleDeclineOffset(Offset(0f, -110f), maxDragPx = 200f, maxBackPx = 30f)
        assertTrue(shouldTriggerPebbleSwipe(resolvePebbleDeclineSwipeDistance(up), threshold))

        // Straight Right (+x)
        val right = clampPebbleDeclineOffset(Offset(110f, 0f), maxDragPx = 200f, maxBackPx = 30f)
        assertTrue(shouldTriggerPebbleSwipe(resolvePebbleDeclineSwipeDistance(right), threshold))

        // Diagonal Up-Right
        val diag = clampPebbleDeclineOffset(Offset(75f, -75f), maxDragPx = 200f, maxBackPx = 30f)
        assertTrue(shouldTriggerPebbleSwipe(resolvePebbleDeclineSwipeDistance(diag), threshold))

        // Opposite directions (Left / Down) must clamp and never trigger
        val opposite = clampPebbleDeclineOffset(Offset(-200f, 200f), maxDragPx = 200f, maxBackPx = 30f)
        assertEquals(-30f, opposite.x, 0.01f)
        assertEquals(30f, opposite.y, 0.01f)
        assertFalse(shouldTriggerPebbleSwipe(resolvePebbleDeclineSwipeDistance(opposite), threshold))
    }

    @Test
    fun answerPebbleTriggersOnUpOrLeftAndNotOppositeDirections() {
        val threshold = 100f

        // Straight Up (-y)
        val up = clampPebbleAnswerOffset(Offset(0f, -110f), maxDragPx = 200f, maxBackPx = 30f)
        assertTrue(shouldTriggerPebbleSwipe(resolvePebbleAnswerSwipeDistance(up), threshold))

        // Straight Left (-x)
        val left = clampPebbleAnswerOffset(Offset(-110f, 0f), maxDragPx = 200f, maxBackPx = 30f)
        assertTrue(shouldTriggerPebbleSwipe(resolvePebbleAnswerSwipeDistance(left), threshold))

        // Diagonal Up-Left
        val diag = clampPebbleAnswerOffset(Offset(-75f, -75f), maxDragPx = 200f, maxBackPx = 30f)
        assertTrue(shouldTriggerPebbleSwipe(resolvePebbleAnswerSwipeDistance(diag), threshold))

        // Opposite directions (Right / Down) must clamp and never trigger
        val opposite = clampPebbleAnswerOffset(Offset(200f, 200f), maxDragPx = 200f, maxBackPx = 30f)
        assertEquals(30f, opposite.x, 0.01f)
        assertEquals(30f, opposite.y, 0.01f)
        assertFalse(shouldTriggerPebbleSwipe(resolvePebbleAnswerSwipeDistance(opposite), threshold))
    }

    @Test
    fun pebbleSwipeTriggersOnFastDirectionalFlickAfterMinDistance() {
        val threshold = 140f
        val minFlickDist = 60f
        val velocityThreshold = 1200f

        val declineFlickVel = resolvePebbleDeclineSwipeVelocity(Velocity(950f, -950f))
        assertTrue(
            shouldTriggerPebbleSwipeOrFlick(
                distancePx = 75f,
                thresholdPx = threshold,
                directionalVelocityPxPerSec = declineFlickVel,
                velocityThresholdPxPerSec = velocityThreshold,
                minFlickDistancePx = minFlickDist
            )
        )

        val answerFlickVel = resolvePebbleAnswerSwipeVelocity(Velocity(-1300f, -200f))
        assertTrue(
            shouldTriggerPebbleSwipeOrFlick(
                distancePx = 70f,
                thresholdPx = threshold,
                directionalVelocityPxPerSec = answerFlickVel,
                velocityThresholdPxPerSec = velocityThreshold,
                minFlickDistancePx = minFlickDist
            )
        )

        // Micro-tap below minFlickDistance must never trigger even with high velocity
        assertFalse(
            shouldTriggerPebbleSwipeOrFlick(
                distancePx = 20f,
                thresholdPx = threshold,
                directionalVelocityPxPerSec = 2500f,
                velocityThresholdPxPerSec = velocityThreshold,
                minFlickDistancePx = minFlickDist
            )
        )

        // Wrong-direction velocity returns zero directional speed
        assertEquals(0f, resolvePebbleDeclineSwipeVelocity(Velocity(-900f, 800f)), 0.01f)
        assertEquals(0f, resolvePebbleAnswerSwipeVelocity(Velocity(900f, 800f)), 0.01f)
    }

    @Test
    fun createPebbleSwipeDeclineShape_constructsCleanRoundedShape() {
        assertNotNull(createPebbleSwipeDeclineShape(105f))
    }
}
