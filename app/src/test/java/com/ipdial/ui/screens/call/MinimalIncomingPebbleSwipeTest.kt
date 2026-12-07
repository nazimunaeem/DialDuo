package com.ipdial.ui.screens.call

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
