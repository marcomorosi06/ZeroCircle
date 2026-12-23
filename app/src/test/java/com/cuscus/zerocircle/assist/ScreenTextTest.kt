package com.cuscus.zerocircle.assist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenTextTest {
    private fun word(text: String, left: Float, line: Int) =
        Word(text, Box(left, line * 50f, left + 80f, line * 50f + 40f), line)

    // The quick fox
    // jumps over
    private val words = listOf(
        word("The", 0f, 0), word("quick", 100f, 0), word("fox", 200f, 0),
        word("jumps", 0f, 1), word("over", 100f, 1)
    )

    @Test
    fun joinsWordsAndLines() {
        assertEquals("The quick fox\njumps over", joinWords(words))
        assertEquals("", joinWords(emptyList()))
    }

    @Test
    fun regionTakesWordsCoveredByHalf() {
        assertEquals("quick fox", joinWords(wordsIn(words, Box(90f, -5f, 300f, 45f))))
        assertEquals("The", joinWords(wordsIn(words, Box(0f, 0f, 120f, 40f))))
    }

    @Test
    fun smallRegionTakesTheWordUnderIt() {
        assertEquals("over", joinWords(wordsIn(words, Box(130f, 60f, 140f, 70f))))
        assertEquals("", joinWords(wordsIn(words, Box(900f, 900f, 910f, 910f))))
    }

    @Test
    fun tapWorksOnTheWordAndJustOutside() {
        assertEquals(1, wordAt(words, 140f, 20f, 0f))
        assertEquals(1, wordAt(words, 183f, 20f, 10f))
        assertNull(wordAt(words, 600f, 20f, 10f))
        assertNull(wordAt(emptyList(), 0f, 0f, 10f))
    }

    @Test
    fun handleFollowsTheClosestLineFirst() {
        // Far to the right of the short second line: still its last word.
        assertEquals(4, nearestWord(words, 900f, 70f))
        assertEquals(2, nearestWord(words, 900f, -300f))
    }

    @Test
    fun tapsGrowFromWordToLineAndBack() {
        val word = TextSelection(1, 1)
        val line = word.grownAt(1, words)
        assertEquals(TextSelection(0, 2), line)
        assertEquals(TextSelection(2, 2), line.grownAt(2, words))
        assertEquals(TextSelection(4, 4), line.grownAt(4, words))
    }

    @Test
    fun highlightHasOneBoxForEachLine() {
        assertEquals(
            listOf(Box(0f, 0f, 280f, 40f), Box(0f, 50f, 180f, 90f)),
            lineBoxes(words)
        )
    }

    @Test
    fun appTextIsUsedWithoutAnImage() {
        val blocks = listOf(
            TextBlock("Body", Box(0f, 30f, 100f, 200f)),
            TextBlock("Title", Box(0f, 0f, 100f, 20f)),
            TextBlock("Title", Box(0f, 0f, 200f, 25f)),
            TextBlock("Unplaced", Box(0f, 0f, 0f, 0f))
        )
        assertEquals("Title\nBody", joinWords(wordsFromBlocks(blocks)))
    }
}
