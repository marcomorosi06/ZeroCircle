package com.cuscus.zerocircle.ocr

import com.cuscus.zerocircle.assist.Word
import com.cuscus.zerocircle.assist.joinWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenReaderTest {
    private val reader = ScreenReader(TextDetector(), TextRecognizer(listOf("a", "b", "c", "d", "e")))

    /**
     * A page of 320x320 pixels with five lines. Line 1 is made of the letter 1 and so on, so
     * the result says which line was read, and [order] says when.
     */
    private class Page : OcrModels {
        val order = mutableListOf<Int>()
        override val imageWidth = 320
        override val imageHeight = 320
        override val brightness = Brightness { x, y ->
            val line = y / 64
            if (y % 64 in 20..40 && x in 40..(80 + line * 10) && x % 8 < 5) 0 else 255
        }

        override fun findText(width: Int, height: Int): TextMap {
            val map = FloatArray(width * height)
            for (line in 0..4) for (y in line * 64 + 26..line * 64 + 34) for (x in 48..200) map[y * width + x] = 0.9f
            return TextMap(map, width, height)
        }

        override fun readLine(area: LineArea, width: Int, height: Int): LineSteps {
            val line = area.top / 64
            order += line
            return LineSteps(intArrayOf(0, line + 1, 0, line + 1, 0), FloatArray(5) { 1f })
        }
    }

    private class Progress(override val focus: Pair<Float, Float>? = null, var left: Int = 100) : ReadingProgress {
        var lines = 0
        val parts = mutableListOf<List<Word>>()
        override val isWanted: Boolean get() = left-- > 0
        override fun onLines(lines: List<LineArea>) {
            this.lines = lines.size
        }

        override fun onWords(words: List<Word>) {
            parts += words
        }
    }

    @Test
    fun theLinesComeBeforeTheWords() {
        val progress = Progress()
        val reading = reader.read(Page(), progress)
        assertEquals(5, progress.lines)
        assertEquals("aa\nbb\ncc\ndd\nee", joinWords(reading.words))
        assertEquals("aa", joinWords(progress.parts.first()))
    }

    @Test
    fun theLineUnderTheFingerIsFirstAndTheResultIsTheSame() {
        val page = Page()
        val progress = Progress(focus = 100f to 3 * 64f + 30f)
        val reading = reader.read(page, progress)
        assertEquals(listOf(3, 0, 1, 2, 4), page.order)
        assertEquals("dd", joinWords(progress.parts.first()))
        assertEquals(reader.read(Page(), Progress()).words, reading.words)
    }

    @Test
    fun stopsWhenNobodyWaits() {
        val page = Page()
        val error = runCatching { reader.read(page, Progress(left = 2)) }.exceptionOrNull()
        assertTrue(error is ReadingStopped)
        assertEquals(2, page.order.size)
    }

    @Test
    fun wordsKnowWhereTheirLettersAre() {
        val word = reader.read(Page(), Progress()).words.first()
        assertNotNull(word.edges)
        assertEquals(word.box.left, word.edge(0), 0.01f)
        assertEquals(word.box.right, word.edge(2), 0.01f)
        assertTrue(word.edge(1) > word.edge(0) && word.edge(1) < word.edge(2))
    }
}
