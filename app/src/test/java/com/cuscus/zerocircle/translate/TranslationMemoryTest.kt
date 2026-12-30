package com.cuscus.zerocircle.translate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TranslationMemoryTest {
    @Test
    fun remembersEachLanguageSeparately() {
        val memory = TranslationMemory()
        memory.keep("model", "it", "Hello", "Ciao")
        assertEquals("Ciao", memory.find("model", "it", "Hello"))
        assertNull(memory.find("model", "fr", "Hello"))
        assertNull(memory.find("other", "it", "Hello"))
        assertNull(memory.findAll("model", "it", listOf("Hello", "World")))
        memory.keep("model", "it", "World", "Mondo")
        assertEquals(listOf("Mondo", "Ciao"), memory.findAll("model", "it", listOf("World", "Hello")))
        memory.clear()
        assertNull(memory.find("model", "it", "Hello"))
    }

    @Test
    fun forgetsWhatWasNotUsedForLonger() {
        val memory = TranslationMemory(limit = 2)
        memory.keep("m", "it", "a", "1")
        memory.keep("m", "it", "b", "2")
        memory.find("m", "it", "a")
        memory.keep("m", "it", "c", "3")
        assertEquals("1", memory.find("m", "it", "a"))
        assertNull(memory.find("m", "it", "b"))
    }
}
