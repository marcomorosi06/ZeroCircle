package com.cuscus.zerocircle.assist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppTextTest {
    /** Words as the image gives them: each letter is 10 pixels wide. */
    private fun read(line: Int, left: Float, vararg texts: String): List<Word> {
        var x = left
        return texts.map { text ->
            val width = text.length * 10f
            val box = Box(x, line * 50f, x + width, line * 50f + 40f)
            Word(text, box, line, letterEdges(text, box.left, box.right)).also { x += width + 10f }
        }
    }

    private fun lines(vararg widths: Float) = widths.mapIndexed { index, width ->
        Box(0f, index * 50f, width, index * 50f + 40f)
    }

    private val page = Box(0f, 0f, 400f, 200f)

    @Test
    fun theAppCorrectsWhatWasReadWrong() {
        val words = read(0, 0f, "He1lo", "wor1d,") + read(1, 0f, "citta", "Vlva")
        val fused = fuseText(words, lines(120f, 100f), listOf(TextBlock("Hello world, citt\u00E0 Viva", page)))
        assertEquals("Hello world,\ncitt\u00E0 Viva", joinWords(fused))
        // The positions are still those of the image.
        assertEquals(words[1].box.left, fused[1].box.left, 1f)
        assertEquals(words[1].box.right, fused[1].box.right, 1f)
    }

    @Test
    fun wordsThatWereJoinedAreSeparated() {
        val words = read(0, 0f, "Openthe", "door")
        val fused = fuseText(words, lines(120f), listOf(TextBlock("Open the door", page)))
        assertEquals(listOf("Open", "the", "door"), fused.map { it.text })
        assertTrue(fused[0].box.right <= fused[1].box.left + 1f)
        assertEquals(70f, fused[1].box.right, 1f)
    }

    @Test
    fun textThatIsNotVisibleIsNotAdded() {
        val words = read(0, 0f, "second", "line")
        val text = "The first line is scrolled away, then the second line and more text below it"
        assertEquals("second line", joinWords(fuseText(words, lines(120f), listOf(TextBlock(text, page)))))
    }

    @Test
    fun anotherTextChangesNothing() {
        val words = read(0, 0f, "Battery", "low")
        assertEquals(words, fuseText(words, lines(120f), listOf(TextBlock("Completely different content", page))))
        assertEquals(words, fuseText(words, lines(120f), emptyList()))
    }

    @Test
    fun theSmallestBlockWins() {
        val words = read(0, 0f, "Sett1ngs")
        val blocks = listOf(
            TextBlock("Settings and many other things of the container", page),
            TextBlock("Settings", Box(0f, 0f, 100f, 40f))
        )
        assertEquals("Settings", joinWords(fuseText(words, lines(90f), blocks)))
    }

    @Test
    fun otherAlphabetsComeFromTheApp() {
        // The model only knows Latin letters, and reads nonsense here.
        val words = read(0, 0f, "TpnBeT", "Mup")
        val text = "\u041F\u0440\u0438\u0432\u0435\u0442 \u043C\u0438\u0440, \u043A\u0430\u043A \u0434\u0435\u043B\u0430"
        val fused = fuseText(words, lines(130f, 110f), listOf(TextBlock(text, page)))
        assertEquals(text, joinWords(fused, " "))
        assertEquals(setOf(0, 1), fused.map { it.line }.toSet())
        assertEquals(130f, fused.last { it.line == 0 }.box.right, 0.5f)
    }

    @Test
    fun eachWordGoesOverItsShape() {
        val shapes = listOf(listOf(Box(0f, 0f, 70f, 40f), Box(90f, 0f, 130f, 40f)), listOf(Box(5f, 50f, 45f, 90f)))
        val text = "\u041F\u0440\u0438\u0432\u0435\u0442 \u043C\u0438\u0440 \u043A\u0430\u043A"
        val fused = fuseText(emptyList(), lines(130f, 110f), listOf(TextBlock(text, page)), shapes)
        assertEquals(shapes.flatten(), fused.map { it.box })
        assertEquals(listOf(0, 0, 1), fused.map { it.line })
        val arabic = "\u0645\u0631\u062D\u0628\u0627 \u0628\u0643 \u0647\u0646\u0627"
        val reversed = fuseText(emptyList(), lines(130f, 110f), listOf(TextBlock(arabic, page)), shapes)
        assertEquals(listOf(shapes[0][1], shapes[0][0], shapes[1][0]), reversed.map { it.box })
    }

    @Test
    fun aLineThatCanBeReadIsNotOfAnotherAlphabet() {
        val words = read(2, 0f, "Last", "updated", "today")
        val text = "\u041F\u0440\u0438\u0432\u0435\u0442 \u043C\u0438\u0440, \u043A\u0430\u043A \u0434\u0435\u043B\u0430"
        val fused = fuseText(words, lines(260f, 200f, 180f), listOf(TextBlock(text, page)))
        assertEquals("$text Last updated today", joinWords(fused, " "))
    }

    @Test
    fun arabicGoesFromRightToLeft() {
        val text = "\u0645\u0631\u062D\u0628\u0627 \u0628\u0643"
        val fused = fuseText(emptyList(), lines(100f), listOf(TextBlock(text, page)))
        assertEquals(2, fused.size)
        assertTrue(fused[0].box.left > fused[1].box.right)
        assertTrue(fused[0].edge(0) > fused[0].edge(1))
        assertEquals(100f, fused[0].edge(0), 0.5f)
    }

    @Test
    fun chineseHasNoSpaces() {
        val text = "\u4F60\u597D\u4E16\u754C\u4F60\u597D"
        val fused = fuseText(emptyList(), lines(120f), listOf(TextBlock(text, page)))
        assertEquals(text, joinWords(fused))
        assertTrue(fused.size > 1)
    }

    @Test
    fun withoutAnImageTheBlocksAreCutInLines() {
        val blocks = listOf(
            TextBlock("Body", Box(0f, 30f, 100f, 90f)),
            TextBlock("Title", Box(0f, 0f, 100f, 20f)),
            TextBlock("Title", Box(0f, 0f, 200f, 25f)),
            TextBlock("Unplaced", Box(0f, 0f, 0f, 0f))
        )
        assertEquals("Title\nBody", joinWords(wordsFromBlocks(blocks)))
    }

    @Test
    fun theLinesOfTheAppAreUsedWhenTheyAreRight() {
        val block = TextBlock("One two three four", Box(0f, 0f, 300f, 100f), listOf(0, 8))
        val words = wordsFromBlocks(listOf(block))
        assertEquals("One two\nthree four", joinWords(words))
        assertEquals(50f, words[2].box.top, 0.01f)
        val broken = block.copy(lineStarts = listOf(5, 900))
        assertEquals("One two three four", joinWords(wordsFromBlocks(listOf(broken)), " "))
    }

    @Test
    fun knowsWhichAlphabetTheModelReads() {
        assertFalse(isForeign("Ciao, perch\u00E9 no? 123"))
        assertTrue(isForeign("\u041F\u0440\u0438\u0432\u0435\u0442 OK"))
        assertFalse(isForeign("12:30"))
    }

    @Test
    fun letterEdgesFollowTheShapeOfTheLetters() {
        val edges = letterEdges("iW", 0f, 100f)
        assertEquals(0f, edges[0], 0.01f)
        assertTrue(edges[1] < 30f)
        assertEquals(100f, edges[2], 0.01f)
        assertEquals(letterWidth('e'), letterWidth('\u00E9'))
    }
}
