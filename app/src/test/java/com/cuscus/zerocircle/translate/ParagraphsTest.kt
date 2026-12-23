package com.cuscus.zerocircle.translate

import com.cuscus.zerocircle.assist.Box
import com.cuscus.zerocircle.assist.Word
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ParagraphsTest {
    /** White page with a gray bubble on the left, and black letters every few pixels. */
    private val page = object : PixelSource {
        override val width = 1000
        override val height = 1000
        override fun at(x: Int, y: Int): Int = when {
            x in 100..500 && y in 100..180 && x % 4 == 0 && y % 40 in 10..30 -> 0xFF101010.toInt()
            x in 60..620 && y in 60..240 -> 0xFFEEEEEE.toInt()
            else -> 0xFFFFFFFF.toInt()
        }
    }

    private fun line(index: Int, top: Float, left: Float, vararg words: Pair<String, Float>): List<Word> {
        var x = left
        return words.map { (text, width) ->
            Word(text, Box(x, top, x + width, top + 40f), index).also { x += width + 10f }
        }
    }

    @Test
    fun `a sentence that did not fit in one line stays together`() {
        val words = line(0, 100f, 100f, "Perfect," to 180f, "see you" to 200f) +
            line(1, 142f, 100f, "tomorrow" to 170f, "then" to 80f)
        val paragraph = paragraphsOf(words, page).single()
        assertEquals("Perfect, see you tomorrow then", paragraph.text)
        assertEquals(listOf(0, 1, 2, 3), paragraph.words)
    }

    @Test
    fun `the items of a menu are different texts`() {
        val words = line(0, 100f, 100f, "Battery" to 140f) +
            line(1, 142f, 100f, "87%" to 60f, "About one day" to 260f)
        assertEquals(listOf("Battery", "87% About one day"), paragraphsOf(words, page).map { it.text })
    }

    @Test
    fun `columns do not mix`() {
        val words = line(0, 100f, 100f, "Left" to 300f) + line(1, 100f, 600f, "Right" to 300f) +
            line(2, 142f, 100f, "side" to 90f) + line(3, 142f, 600f, "column" to 90f)
        assertEquals(listOf("Left side", "Right column"), paragraphsOf(words, page).map { it.text })
    }

    @Test
    fun `colors come from the screen and the room ends with the bubble`() {
        val box = Box(100f, 100f, 500f, 180f)
        val colors = textColors(box, page)
        assertEquals(0xFFEEEEEE.toInt(), colors.background)
        assertEquals(0xFF101010.toInt(), colors.text)
        val room = freeRoom(box, colors.background, page)
        assertTrue(room.right > 560f && room.right <= 620f)
        assertTrue(room.bottom > 200f && room.bottom <= 240f)
    }

    @Test
    fun `sentences and capital letters are prepared for the model`() {
        assertEquals(listOf("Hi!", "How are you?"), PreparedText("Hi! How are you?").sentences)
        val shouted = PreparedText("GRAND OPENING")
        assertEquals(listOf("Grand opening"), shouted.sentences)
        assertEquals("GRANDE APERTURA", shouted.restore(listOf("Grande apertura")))
        assertFalse(isTranslatable("12:30"))
        assertFalse(isTranslatable("name@example.com"))
        assertFalse(isTranslatable("www.example.com/page"))
        assertTrue(isTranslatable("Settings"))
    }

    @Test
    fun `the language is chosen among the installed ones`() {
        val texts = listOf("Dispositivi connessi", "Circa 1 giorno e 4 ore")
        assertEquals("it", LanguageGuess.guess(texts, setOf("it", "en"))?.language)
    }
}
