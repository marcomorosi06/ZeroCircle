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
    fun highlightHasOneBoxForEachLine() {
        assertEquals(
            listOf(Box(0f, 0f, 280f, 40f), Box(0f, 50f, 180f, 90f)),
            lineBoxes(words)
        )
    }

    @Test
    fun lettersHaveTheirOwnPlace() {
        val word = Word("abcd", Box(100f, 0f, 180f, 40f), 0)
        assertEquals(120f, word.edge(1), 0.01f)
        assertEquals(0, word.offsetAt(90f))
        assertEquals(2, word.offsetAt(141f))
        assertEquals(4, word.offsetAt(500f))
        val exact = word.copy(edges = Edges(floatArrayOf(100f, 105f, 110f, 170f, 180f)))
        assertEquals(2, exact.offsetAt(125f))
        assertEquals(3, exact.offsetAt(145f))
    }

    @Test
    fun aSymbolIsNeverCutInTwo() {
        val word = Word("a\uD83D\uDE00b", Box(0f, 0f, 80f, 40f), 0)
        assertEquals(setOf(0, 1, 3, 4), (0..80).map { word.offsetAt(it.toFloat()) }.toSet())
    }

    @Test
    fun wordsWithoutSpacesStayTogether() {
        val words = listOf(
            Word("\u4F60\u597D", Box(0f, 0f, 40f, 20f), 0),
            Word("\u4E16\u754C", Box(40f, 0f, 80f, 20f), 0, isGlued = true)
        )
        assertEquals("\u4F60\u597D\u4E16\u754C", joinWords(words))
    }
}
