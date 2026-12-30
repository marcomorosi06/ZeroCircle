package com.cuscus.zerocircle.ocr

import com.cuscus.zerocircle.assist.Box
import com.cuscus.zerocircle.assist.Word

/**
 * @param shapes where the words of each line seem to be, even when they could not be read.
 * @param peak the highest probability of text in the image, from 0 to 1.
 */
internal class Reading(val words: List<Word>, val shapes: List<List<Box>>, val peak: Float)

/** Follows a reading that is still going on, and can change its order. */
internal interface ReadingProgress {
    /** False when nobody waits for the result any more. */
    val isWanted: Boolean

    /** Where the finger of the user is, in image pixels, or null. */
    val focus: Pair<Float, Float>?

    /** All the lines were found, in reading order. None of them was read yet. */
    fun onLines(lines: List<LineArea>)

    /** The words of some more lines. */
    fun onWords(words: List<Word>)
}

/** The reading was stopped because nobody waits for it. */
internal class ReadingStopped : Exception()

/**
 * Reads all the text of a screen. The lines come in reading order, except for the one under
 * the finger, which comes first. The order never changes the result.
 */
internal class ScreenReader(
    private val detector: TextDetector,
    private val recognizer: TextRecognizer
) {
    fun read(models: OcrModels, progress: ReadingProgress): Reading {
        val detected = detector.detect(models)
        val areas = inReadingOrder(detected.areas).take(MAX_LINES)
        progress.onLines(areas)
        val words = arrayOfNulls<List<Word>>(areas.size)
        val shapes = MutableList(areas.size) { emptyList<Box>() }
        val batch = mutableListOf<Word>()
        var isFirst = true
        while (true) {
            if (!progress.isWanted) throw ReadingStopped()
            val focused = progress.focus?.let { (x, y) -> closest(areas, words, x, y) }
            val line = focused ?: words.indexOfFirst { it == null }
            if (line < 0) break
            val read = recognizer.read(models, areas[line])
            val found = wordsOf(read, areas[line], line)
            words[line] = found
            shapes[line] = read.shapes
            batch += found
            // The user waits for the first line and for the one under the finger.
            if (batch.isNotEmpty() && (isFirst || focused != null || batch.size >= BATCH_WORDS)) {
                progress.onWords(batch.toList())
                batch.clear()
                isFirst = false
            }
        }
        return Reading(words.flatMap { it.orEmpty() }, shapes, detected.peak)
    }

    private fun wordsOf(read: ReadLine, area: LineArea, line: Int): List<Word> =
        read.words.map { word ->
            Word(
                text = word.text,
                box = Box(
                    left = word.left,
                    top = area.top.toFloat(),
                    right = minOf(word.right, area.right.toFloat()),
                    bottom = area.bottom.toFloat()
                ),
                line = line,
                edges = word.edges
            )
        }

    /** The line under the finger or very close to it, if it was not read yet. */
    private fun closest(areas: List<LineArea>, words: Array<List<Word>?>, x: Float, y: Float): Int? =
        areas.indices
            .filter { words[it] == null }
            .map { it to areas[it].distanceTo(x, y) }
            .filter { (index, distance) -> distance <= areas[index].height }
            .minByOrNull { it.second }?.first

    private companion object {
        /** Keeps the time and the size of the answer under control on unusual screens. */
        const val MAX_LINES = 200

        /** Sending each word alone would only slow down the reading. */
        const val BATCH_WORDS = 12
    }
}

internal fun LineArea.toBox() = Box(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())

private fun LineArea.distanceTo(x: Float, y: Float): Float = toBox().distanceTo(x, y)
