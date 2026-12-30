package com.cuscus.zerocircle.ocr

import com.cuscus.zerocircle.assist.Box
import com.cuscus.zerocircle.assist.Edges
import kotlin.math.ceil

/**
 * A word and the horizontal space that it takes, in image pixels.
 *
 * @param edges position of each letter, or null before looking at the pixels.
 */
data class ReadWord(val text: String, val left: Float, val right: Float, val edges: Edges? = null)

/** @param shapes where the words seem to be, even when they could not be read. */
internal class ReadLine(val words: List<ReadWord>, val shapes: List<Box>)

/**
 * Reads one line of text at a time.
 *
 * @param characters what each output class of the model means, without the blank class.
 */
internal class TextRecognizer(private val characters: List<String>) {

    fun read(models: OcrModels, area: LineArea): ReadLine {
        val width = ceil(HEIGHT.toFloat() * area.width / area.height).toInt()
            .coerceIn(MIN_WIDTH, MAX_WIDTH)
        val steps = models.readLine(area, width, HEIGHT)
        val words = decode(steps, area.left.toFloat(), area.width.toFloat())
        val ink = InkLine(area, models.brightness)
        return ReadLine(ink.refine(words), ink.shapes())
    }

    /**
     * The model gives the most likely character at each step from left to right. Repeated
     * steps are one character, and the step tells where that character is.
     */
    internal fun decode(steps: LineSteps, left: Float, width: Float): List<ReadWord> {
        val letters = mutableListOf<Letter>()
        var previous = BLANK
        var confidence = 0f
        for (step in steps.characters.indices) {
            val best = steps.characters[step]
            if (best != BLANK) {
                if (best == previous) {
                    letters[letters.lastIndex].last = step
                } else {
                    letters += Letter(characters.getOrElse(best - 1) { " " }, step, step)
                    confidence += steps.confidence[step]
                }
            }
            previous = best
        }
        if (letters.isEmpty() || confidence / letters.size < MIN_CONFIDENCE) return emptyList()
        return splitWords(letters, left, width / steps.characters.size)
    }

    private fun splitWords(letters: List<Letter>, left: Float, stepWidth: Float): List<ReadWord> {
        val words = mutableListOf<ReadWord>()
        var index = 0
        while (index < letters.size) {
            if (letters[index].text.isBlank()) {
                index++
                continue
            }
            var end = index
            while (end + 1 < letters.size && letters[end + 1].text.isNotBlank()) end++
            val text = (index..end).joinToString("") { letters[it].text }
            // Steps mark the middle of a letter, so half a letter is added on each side.
            val half = if (end > index) {
                (letters[end].middle - letters[index].middle) / (end - index) / 2f
            } else {
                1f
            }
            words += ReadWord(
                text = text,
                left = left + (letters[index].middle - half).coerceAtLeast(0f) * stepWidth,
                right = left + (letters[end].middle + half) * stepWidth
            )
            index = end + 1
        }
        return words
    }

    private class Letter(val text: String, val first: Int, var last: Int) {
        val middle: Float get() = (first + last + 1) / 2f
    }

    companion object {
        private const val HEIGHT = 48
        private const val MIN_WIDTH = 16
        private const val MAX_WIDTH = 3_200
        private const val BLANK = 0

        /** Below this the model is guessing, usually on icons and pictures. */
        private const val MIN_CONFIDENCE = 0.6f
    }
}
