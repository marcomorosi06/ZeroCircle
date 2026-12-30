package com.cuscus.zerocircle.assist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenSightTest {
    private fun sight(
        image: ScreenImage,
        isAllowed: Boolean = true,
        isAppProtected: Boolean = false,
        hasText: Boolean = false
    ) = screenSight(image, isAllowed, isAppProtected, hasText)

    @Test
    fun saysWhyThereIsNothing() {
        assertEquals(ScreenSight.CLEAR, sight(ScreenImage.GOOD))
        assertEquals(ScreenSight.LOADING, sight(ScreenImage.WAITING))
        assertEquals(ScreenSight.PROTECTED, sight(ScreenImage.BLANK))
        assertEquals(ScreenSight.PROTECTED, sight(ScreenImage.MISSING, isAppProtected = true))
        assertEquals(ScreenSight.NO_ACCESS, sight(ScreenImage.MISSING, isAllowed = false))
        assertEquals(ScreenSight.NOT_GIVEN, sight(ScreenImage.MISSING))
    }

    @Test
    fun theTextIsUsedEvenWithoutAnImage() {
        assertEquals(ScreenSight.TEXT_ONLY, sight(ScreenImage.MISSING, hasText = true))
        assertEquals(ScreenSight.TEXT_ONLY, sight(ScreenImage.BLANK, hasText = true))
    }

    private val black = 0xFF000000.toInt()
    private val white = 0xFFFFFFFF.toInt()

    @Test
    fun aProtectedAppIsBlackUnderTheBars() {
        // The clock and the navigation bar are still visible.
        assertTrue(isBlank(1080, 2400) { _, y -> if (y < 100 || y > 2340) white else black })
    }

    @Test
    fun aDarkAppIsNotProtected() {
        // Only one short line of text on a black page.
        assertFalse(isBlank(1080, 2400) { x, y -> if (y in 600..640 && x in 100..500 && x % 12 < 5) white else black })
        assertFalse(isBlank(1080, 2400) { _, _ -> 0xFF121212.toInt() })
    }
}
