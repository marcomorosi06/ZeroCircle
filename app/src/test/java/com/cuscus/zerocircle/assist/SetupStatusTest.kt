package com.cuscus.zerocircle.assist

import com.cuscus.zerocircle.data.ScreenAccess
import org.junit.Assert.assertEquals
import org.junit.Test

class SetupStatusTest {
    private val full = ScreenAccess(image = true, text = true)

    @Test
    fun missingRoleComesFirst() {
        assertEquals(SetupStatus.NEEDS_ASSISTANT, setupStatus(true, false, full))
        assertEquals(SetupStatus.NEEDS_ASSISTANT, setupStatus(true, false, null))
    }

    @Test
    fun neverReadyBeforeTheFirstTry() {
        assertEquals(SetupStatus.NOT_TRIED, setupStatus(true, true, null))
    }

    @Test
    fun partialAccessIsNotReady() {
        assertEquals(SetupStatus.NEEDS_SCREEN_ACCESS, setupStatus(true, true, full.copy(text = false)))
        assertEquals(SetupStatus.NEEDS_SCREEN_ACCESS, setupStatus(true, true, full.copy(image = false)))
    }

    @Test
    fun fullAccessIsReady() {
        assertEquals(SetupStatus.READY, setupStatus(true, true, full))
    }

    @Test
    fun unsupportedDeviceWinsOverEverything() {
        assertEquals(SetupStatus.UNSUPPORTED, setupStatus(false, true, full))
    }
}
