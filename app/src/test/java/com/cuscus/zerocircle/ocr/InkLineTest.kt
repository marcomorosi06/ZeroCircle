package com.cuscus.zerocircle.ocr

import com.cuscus.zerocircle.assist.Box
import com.cuscus.zerocircle.assist.Word
import com.cuscus.zerocircle.assist.letterEdges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InkLineTest {
    private val area = LineArea(100, 0, 400, 50)

    /** Two words, at 120..200 and 230..380, with small spaces between their letters. */
    private fun ink(x: Int, y: Int) = y in 10..40 && (x in 120 until 200 || x in 230 until 380) && x % 20 < 17

    private val read = listOf(ReadWord("abcd", 112f, 212f), ReadWord("efghij", 219f, 391f))

    @Test
    fun wordsEndWhereTheirLettersEnd() {
        for ((letters, page) in listOf(0 to 255, 230 to 30)) {
            val words = InkLine(area) { x, y -> if (ink(x, y)) letters else page }.refine(read)
            assertEquals(120f, words[0].left, 0f)
            assertEquals(197f, words[0].right, 0f)
            assertEquals(230f, words[1].left, 0f)
            assertEquals(377f, words[1].right, 0f)
            assertTrue(words[0].right < words[1].left)
        }
    }

    @Test
    fun findsTheShapesOfTheWords() {
        val shapes = InkLine(area) { x, y -> if (ink(x, y)) 0 else 255 }.shapes()
        assertEquals(listOf(Box(120f, 0f, 197f, 50f), Box(230f, 0f, 377f, 50f)), shapes)
        assertEquals(emptyList<Box>(), InkLine(area) { _, _ -> 9 }.shapes())
    }

    @Test
    fun onAPictureTheOldPositionsAreKept() {
        // Everything is ink here: there is no empty column to find.
        val words = InkLine(area) { x, y -> if (y == 0 || y == 49) 128 else x * 7 % 256 / 128 * 255 }.refine(read)
        assertEquals(read.map { it.text }, words.map { it.text })
        assertTrue(words.all { it.right > it.left })
        assertTrue(words[0].right <= words[1].left + 1f)
    }

    @Test
    fun anEmptyLineIsNotAProblem() {
        val words = InkLine(area) { _, _ -> 200 }.refine(read)
        assertEquals(read.map { it.left }, words.map { it.left })
        assertEquals(emptyList<ReadWord>(), InkLine(area) { _, _ -> 200 }.refine(emptyList()))
    }

    @Test
    fun lettersTravelBetweenTheProcesses() {
        val words = listOf(
            Word("ab", Box(0f, 0f, 20f, 10f), 0, letterEdges("ab", 0f, 20f)),
            Word("c", Box(30f, 0f, 40f, 10f), 0)
        )
        val edges = unpackEdges(words.map { it.text }, packEdges(words))
        assertEquals(words[0].edges, edges?.get(0))
        assertEquals(40f, edges!![1][1], 0f)
        assertNull(unpackEdges(listOf("abc"), FloatArray(3)))
        assertNull(unpackEdges(listOf("abc"), null))
        assertEquals(words.map { it.box }, unpackBoxes(packBoxes(words.map { it.box })))
        assertNull(unpackBoxes(FloatArray(5)))
        val boxes = words.map { it.box }
        assertEquals(listOf(emptyList(), boxes), unpackShapes(boxes, intArrayOf(0, 2)))
        assertNull(unpackShapes(boxes, intArrayOf(1, 2)))
        assertNull(unpackShapes(boxes, intArrayOf(-1, 3)))
    }
}
