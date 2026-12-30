package com.cuscus.zerocircle.live

import com.cuscus.zerocircle.assist.Box
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LumaMapTest {
    private val everything = LumaMap.Ignored(FakePage.HEIGHT)
    private val app = LumaMap.Ignored(FakePage.HEIGHT, top = FakePage.BAR, bottom = FakePage.BAR)

    @Test
    fun theSameScreenIsStill() {
        val page = FakePage(0).light
        assertTrue(page.isStill(page.changes(FakePage(0).light, everything)))
        assertFalse(page.isStill(page.changes(FakePage(40).light, everything)))
    }

    @Test
    fun findsTheScrollToThePixel() {
        for (scroll in listOf(1, 7, 63, 250, 641, 1200, -90, -777)) {
            val start = 2_000
            val before = FakePage(start).light
            assertEquals(scroll, FakePage(start + scroll).light.scrolledSince(before, app))
        }
    }

    @Test
    fun anotherPageIsNotAScroll() {
        assertNull(FakePage(0, seed = 99).light.scrolledSince(FakePage(0).light, app))
        assertNull(FakePage(9_000).light.scrolledSince(FakePage(0).light, app))
    }

    @Test
    fun anEmptyPageSaysNothing() {
        val empty = LumaMap.of(FakePage.WIDTH, FakePage.HEIGHT) { _, row -> row.fill(0xFFFFFFFF.toInt()) }
        assertNull(empty.scrolledSince(empty, app))
    }

    @Test
    fun coveredPartsDoNotCount() {
        val page = FakePage(0)
        val covered = FakePage(0, cover = Box(100f, 800f, 900f, 1100f))
        val changes = covered.light.changes(page.light, everything)
        assertFalse(covered.light.isStill(changes))
        val ignored = LumaMap.Ignored(FakePage.HEIGHT, covers = listOf(Box(100f, 800f, 900f, 1100f)))
        assertTrue(covered.light.isStill(covered.light.changes(page.light, ignored)))
        // What moved is remembered as a whole area, like the one of a video.
        val restless = LumaMap.Ignored(FakePage.HEIGHT, restless = covered.light.areaAround(changes))
        assertTrue(covered.light.isStill(covered.light.changes(page.light, restless)))
    }

    @Test
    fun aTextIsFoundWhereItWent() {
        val before = FakePage(1_000)
        val now = FakePage(1_300)
        val line = before.lineAt(900)
        assertEquals(300f, shiftOf(line, 300f, before.pixels, now.pixels))
        // The bar at the top stands still while the page moves.
        val bar = Box(0f, 20f, 600f, 100f)
        assertEquals(0f, shiftOf(bar, 300f, before.pixels, now.pixels))
        assertNull(shiftOf(before.lineAt(300), 300f, before.pixels, now.pixels))
        assertNull(shiftOf(line, 220f, before.pixels, now.pixels))
    }
}
