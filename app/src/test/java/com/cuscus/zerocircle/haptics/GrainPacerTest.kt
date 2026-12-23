package com.cuscus.zerocircle.haptics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GrainPacerTest {
    @Test
    fun ticksFollowTheDistance() {
        val pacer = GrainPacer(step = 10f, minGapMillis = 0L)
        val ticks = (1..100).count { pacer.move(1f, it.toLong()) }
        assertEquals(10, ticks)
    }

    @Test
    fun fastMovementNeverBuzzes() {
        val pacer = GrainPacer(step = 10f, minGapMillis = 30L)
        // One second at a tick due for every frame.
        val ticks = (0 until 1000 step 8).count { pacer.move(50f, it.toLong()) }
        assertTrue("$ticks", ticks <= 34)
    }

    @Test
    fun stillFingerFeelsNothing() {
        val pacer = GrainPacer(step = 10f, minGapMillis = 0L)
        assertFalse((0L..1000L).any { pacer.move(0f, it) })
    }

    @Test
    fun resetForgetsThePath() {
        val pacer = GrainPacer(step = 10f, minGapMillis = 0L)
        pacer.move(9f, 0L)
        pacer.reset()
        assertFalse(pacer.move(5f, 1L))
    }
}
