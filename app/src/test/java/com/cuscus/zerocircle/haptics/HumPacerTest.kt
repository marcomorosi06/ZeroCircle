package com.cuscus.zerocircle.haptics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HumPacerTest {
    private val pacer = HumPacer(delayMillis = 60L, renewMillis = 4_000L)

    @Test
    fun oneVibrationCoversALongMovement() {
        val starts = (0L..3_000L step 8).filter { pacer.move(5f, it) }
        assertEquals(listOf(64L), starts)
    }

    @Test
    fun itIsRenewedBeforeItEnds() {
        val starts = (0L..5_000L step 10).filter { pacer.move(5f, it) }
        assertEquals(listOf(60L, 4_060L), starts)
    }

    @Test
    fun stillFingerFeelsNothing() {
        assertFalse((0L..1_000L).any { pacer.move(0f, it) })
    }

    @Test
    fun resetWaitsAgain() {
        pacer.move(5f, 0L)
        assertTrue(pacer.move(5f, 100L))
        pacer.reset()
        assertFalse(pacer.move(5f, 110L))
        assertTrue(pacer.move(5f, 170L))
    }
}
