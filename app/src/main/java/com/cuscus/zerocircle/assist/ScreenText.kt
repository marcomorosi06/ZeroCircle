package com.cuscus.zerocircle.assist

import kotlin.math.hypot

/** Axis-aligned rectangle in screen pixels. */
data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val isEmpty: Boolean get() = width <= 0f || height <= 0f

    fun contains(x: Float, y: Float): Boolean = x in left..right && y in top..bottom

    fun movedBy(dx: Float, dy: Float) = Box(left + dx, top + dy, right + dx, bottom + dy)

    fun scaled(by: Float) = Box(left * by, top * by, right * by, bottom * by)

    /** Distance from the closest point of the box, which is 0 inside it. */
    fun distanceTo(x: Float, y: Float): Float = hypot(
        maxOf(left - x, 0f, x - right),
        maxOf(top - y, 0f, y - bottom)
    )

    /** Fraction of this box covered by [other], from 0 to 1. */
    fun coveredBy(other: Box): Float {
        if (isEmpty) return 0f
        val w = minOf(right, other.right) - maxOf(left, other.left)
        val h = minOf(bottom, other.bottom) - maxOf(top, other.top)
        return if (w <= 0f || h <= 0f) 0f else (w * h) / (width * height)
    }
}

/** A piece of text that the current app gave to Android, with its position. */
data class TextBlock(val text: String, val box: Box)

/**
 * The smallest text that can be selected. Words are kept in reading order.
 *
 * @param line number of the line, shared by the words next to each other.
 */
data class Word(val text: String, val box: Box, val line: Int)

private const val MIN_COVERAGE = 0.5f

/**
 * Used when the image cannot be read: each block given by the app counts as one word.
 * Blocks without a position and repeated texts are dropped.
 */
fun wordsFromBlocks(blocks: List<TextBlock>): List<Word> = blocks
    .filterNot { it.box.isEmpty }
    .sortedWith(compareBy({ it.box.top }, { it.box.left }))
    .distinctBy { it.text }
    .mapIndexed { index, block -> Word(block.text, block.box, index) }

/**
 * Returns the words inside [region]: those covered at least by half or, if there are none,
 * the word under its center, so that a small circle inside a big text still works.
 */
fun wordsIn(words: List<Word>, region: Box): List<Word> {
    val covered = words.filter { it.box.coveredBy(region) >= MIN_COVERAGE }
    if (covered.isNotEmpty()) return covered
    val x = (region.left + region.right) / 2f
    val y = (region.top + region.bottom) / 2f
    return listOfNotNull(wordAt(words, x, y, 0f)?.let { words[it] })
}

/**
 * Position in the list of the word under the given point, or null. When no word is
 * exactly there, the closest one within [reach] is used, because fingers are not precise.
 */
fun wordAt(words: List<Word>, x: Float, y: Float, reach: Float): Int? {
    val under = words.indices.filter { words[it].box.contains(x, y) }
    if (under.isNotEmpty()) return under.minBy { words[it].box.width * words[it].box.height }
    return nearestWord(words, x, y)?.takeIf { words[it].box.distanceTo(x, y) <= reach }
}

/** Position of the closest word. Lines count more, as in any text selection. */
fun nearestWord(words: List<Word>, x: Float, y: Float): Int? {
    if (words.isEmpty()) return null
    val line = words.minBy { it.box.distanceTo(it.box.left, y) }.box
    return words.indices
        .filter { words[it].box.bottom > line.top && words[it].box.top < line.bottom }
        .minBy { words[it].box.distanceTo(x, y) }
}

/** Joins words with spaces, and lines with line breaks. */
fun joinWords(words: List<Word>): String = buildString {
    words.forEachIndexed { index, word ->
        if (index > 0) append(if (word.line == words[index - 1].line) ' ' else '\n')
        append(word.text)
    }
}

/** One box for each selected line, to draw the highlight without gaps between words. */
fun lineBoxes(words: List<Word>): List<Box> =
    words.groupBy { it.line }.values.map { line ->
        Box(
            left = line.minOf { it.box.left },
            top = line.minOf { it.box.top },
            right = line.maxOf { it.box.right },
            bottom = line.maxOf { it.box.bottom }
        )
    }

/** Selected words, from [first] to [last] included. */
data class TextSelection(val first: Int, val last: Int) {
    fun wordsOf(words: List<Word>): List<Word> =
        words.filterIndexed { index, _ -> index in first..last }

    /** The first tap takes a word. Another tap on the selection takes the whole line. */
    fun grownAt(index: Int, words: List<Word>): TextSelection {
        val line = lineOf(index, words)
        return if (index in first..last && this != line) line else TextSelection(index, index)
    }

    companion object {
        private fun lineOf(index: Int, words: List<Word>): TextSelection {
            val line = words[index].line
            return TextSelection(
                words.indexOfFirst { it.line == line },
                words.indexOfLast { it.line == line }
            )
        }
    }
}
