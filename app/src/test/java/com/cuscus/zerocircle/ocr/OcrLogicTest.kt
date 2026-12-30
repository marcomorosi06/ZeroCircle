package com.cuscus.zerocircle.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class OcrLogicTest {
    /** One step for each letter of [steps], where '_' is the blank class. */
    private fun decode(steps: String, confidence: Float = 1f): List<ReadWord> {
        val line = LineSteps(
            characters = IntArray(steps.length) { "_abc ".indexOf(steps[it]) },
            confidence = FloatArray(steps.length) { confidence }
        )
        return TextRecognizer(listOf("a", "b", "c")).decode(line, 100f, steps.length * 10f)
    }

    @Test
    fun repeatedStepsAreOneLetter() {
        assertEquals(listOf("abb"), decode("aa_bb_b").map { it.text })
    }

    @Test
    fun wordsKeepTheirPosition() {
        val words = decode("_a_b__ __c_a_")
        assertEquals(listOf("ab", "ca"), words.map { it.text })
        assertEquals(105f, words[0].left, 0.01f)
        assertEquals(145f, words[0].right, 0.01f)
        assertTrue(words[0].right < words[1].left)
    }

    @Test
    fun guessesAreIgnored() {
        assertEquals(emptyList<ReadWord>(), decode("_a_b_", confidence = 0.3f))
        assertEquals(emptyList<ReadWord>(), decode("_____"))
    }

    @Test
    fun findsSeparateAreas() {
        val width = 40
        val map = FloatArray(width * 20)
        for (y in 5..9) for (x in 5..14) map[y * width + x] = 0.9f
        for (y in 5..9) for (x in 25..34) map[y * width + x] = 0.9f
        map[0] = 0.9f
        val areas = TextDetector.findAreas(map, width, 20)
        assertEquals(2, areas.size)
        assertTrue(areas.all { it.top < 5 && it.bottom > 10 })
    }

    @Test
    fun joinsPiecesOfTheSameLineOnly() {
        val merged = TextDetector.mergeTouching(
            listOf(LineArea(0, 0, 60, 20), LineArea(50, 1, 100, 21), LineArea(0, 18, 100, 40))
        )
        assertEquals(listOf(LineArea(0, 0, 100, 21), LineArea(0, 18, 100, 40)), merged)
    }

    @Test
    fun readsLeftToRightInsideARow() {
        val right = LineArea(200, 0, 300, 20)
        val left = LineArea(0, 3, 100, 23)
        val below = LineArea(0, 40, 100, 60)
        assertEquals(
            listOf(left, right, below), inReadingOrder(listOf(below, right, left))
        )
    }

    @Test
    fun columnsDoNotMix() {
        val left = (0..2).map { LineArea(0, it * 24, 300, it * 24 + 20) }
        val right = (0..1).map { LineArea(400, it * 24 + 2, 700, it * 24 + 22) }
        assertEquals(left + right, inReadingOrder((right + left).reversed()))
    }

    @Test
    fun theOrderNeverChangesByItself() {
        val areas = (0 until 40).map { LineArea(it % 3 * 340, it / 3 * 37, it % 3 * 340 + 200 + it, it / 3 * 37 + 24) }
        val expected = inReadingOrder(areas)
        assertEquals(areas.size, expected.size)
        repeat(20) { seed -> assertEquals(expected, inReadingOrder(areas.shuffled(Random(seed)))) }
    }
}
