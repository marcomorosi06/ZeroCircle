package com.cuscus.zerocircle.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LivePacerTest {
    private val times = LiveTimes(firstLook = 300, nextLook = 180, checks = listOf(500, 1_000))
    private val pacer = LivePacer(times)

    @Test
    fun readsWhenThePageStops() {
        assertEquals(LiveStep.Look(300), pacer.touched())
        assertEquals(LiveStep.Look(180), pacer.looked(isSame = false))
        assertEquals(LiveStep.Look(180), pacer.looked(isSame = false))
        assertEquals(LiveStep.Read, pacer.looked(isSame = true))
        assertFalse(pacer.isRestless)
    }

    @Test
    fun checksAFewTimesThenWaitsForATouch() {
        pacer.touched()
        assertEquals(LiveStep.Look(500), pacer.shown())
        assertEquals(LiveStep.Look(1_000), pacer.looked(isSame = true))
        assertEquals(LiveStep.Wait, pacer.looked(isSame = true))
    }

    @Test
    fun aLateChangeStartsAgain() {
        pacer.shown()
        assertEquals(LiveStep.Look(180), pacer.looked(isSame = false))
        assertEquals(LiveStep.Read, pacer.looked(isSame = true))
    }

    @Test
    fun aVideoDoesNotStopItForever() {
        pacer.touched()
        var looks = 1
        while (pacer.looked(isSame = false) is LiveStep.Look) looks++
        assertEquals(LivePacer.MAX_LOOKS, looks)
        assertTrue(pacer.isRestless)
        pacer.touched()
        assertFalse(pacer.isRestless)
    }
}
