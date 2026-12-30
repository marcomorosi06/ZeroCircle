package com.cuscus.zerocircle.assist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BarPlacementTest {
    private val room = Box(16f, 80f, 1064f, 2300f)

    private fun place(area: Box) = placeBar(area, room, width = 800f, height = 160f, gap = 30f, handles = 60f)

    @Test
    fun goesAboveTheSelection() {
        assertEquals(140f to 810f, place(Box(400f, 1000f, 680f, 1060f)))
    }

    @Test
    fun goesBelowTheHandlesWhenThereIsNoRoomAbove() {
        assertEquals(140f to 290f, place(Box(400f, 150f, 680f, 200f)))
    }

    @Test
    fun staysOnTheScreen() {
        assertEquals(16f, place(Box(0f, 1000f, 60f, 1060f)).first, 0f)
        assertEquals(264f, place(Box(1000f, 1000f, 1080f, 1060f)).first, 0f)
        val (_, top) = place(Box(0f, 90f, 1080f, 2290f))
        assertTrue(top >= room.top && top + 160f <= room.bottom)
    }
}
