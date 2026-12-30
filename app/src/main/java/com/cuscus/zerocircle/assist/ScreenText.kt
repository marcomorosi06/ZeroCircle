package com.cuscus.zerocircle.assist

import kotlin.math.abs
import kotlin.math.hypot

/** Axis-aligned rectangle in screen pixels. */
data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val isEmpty: Boolean get() = width <= 0f || height <= 0f

    fun contains(x: Float, y: Float): Boolean = x in left..right && y in top..bottom

    fun movedBy(dx: Float, dy: Float) = Box(left + dx, top + dy, right + dx, bottom + dy)

    fun scaled(by: Float) = Box(left * by, top * by, right * by, bottom * by)

    fun grownBy(dx: Float, dy: Float) = Box(left - dx, top - dy, right + dx, bottom + dy)

    fun touches(other: Box): Boolean =
        left < other.right && other.left < right && top < other.bottom && other.top < bottom

    /** The smallest box around both. */
    fun joinedWith(other: Box) = Box(
        minOf(left, other.left), minOf(top, other.top),
        maxOf(right, other.right), maxOf(bottom, other.bottom)
    )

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

/**
 * Where the letters of a word begin and end: the first value is the side where the word
 * starts and the last one where it finishes. In right to left scripts they decrease.
 */
class Edges(private val values: FloatArray) {
    val size: Int get() = values.size

    operator fun get(index: Int): Float = values[index]

    fun scaled(by: Float) = Edges(FloatArray(size) { values[it] * by })

    fun movedBy(dx: Float) = Edges(FloatArray(size) { values[it] + dx })

    fun copyInto(target: FloatArray, at: Int) {
        values.copyInto(target, at)
    }

    override fun equals(other: Any?): Boolean =
        other is Edges && values.contentEquals(other.values)

    override fun hashCode(): Int = values.contentHashCode()

    override fun toString(): String = values.contentToString()
}

/**
 * The smallest text that is selected with a tap. Words are kept in reading order.
 *
 * @param line number of the line, shared by the words next to each other.
 * @param edges position of each letter, or null when only the box is known.
 * @param isGlued true when no space separates it from the previous word, as in Chinese.
 */
data class Word(
    val text: String,
    val box: Box,
    val line: Int,
    val edges: Edges? = null,
    val isGlued: Boolean = false
) {
    /** Horizontal position between two letters. 0 is before the first one. */
    fun edge(offset: Int): Float =
        if (edges != null && offset < edges.size) edges[offset]
        else box.left + box.width * offset / text.length.coerceAtLeast(1)

    /** The place between two letters closest to [x]. It never splits a symbol in two. */
    fun offsetAt(x: Float): Int = (0..text.length)
        .filterNot { it in 1 until text.length && isInsideSymbol(it) }
        .minBy { abs(edge(it) - x) }

    private fun isInsideSymbol(offset: Int): Boolean =
        text[offset].isLowSurrogate() ||
            Character.getType(text[offset]) == Character.NON_SPACING_MARK.toInt()

    fun scaled(by: Float) = copy(box = box.scaled(by), edges = edges?.scaled(by))

    fun movedBy(dx: Float, dy: Float) =
        copy(box = box.movedBy(dx, dy), edges = edges?.movedBy(dx))
}

private const val MIN_COVERAGE = 0.5f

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
    var under: Int? = null
    var closest: Int? = null
    var distance = reach
    for (index in words.indices) {
        val box = words[index].box
        if (box.contains(x, y)) {
            val best = under?.let { words[it].box }
            if (best == null || box.width * box.height < best.width * best.height) under = index
        } else if (under == null) {
            val away = box.distanceTo(x, y)
            if (away <= distance) {
                distance = away
                closest = index
            }
        }
    }
    return under ?: closest
}

/** Leaving a line costs as much as this distance along it. */
private const val LINE_WEIGHT = 40f

/**
 * Position of the closest word. The line of the finger wins, as in any text selection, but
 * among columns with lines at different heights the closest one still wins.
 */
fun nearestWord(words: List<Word>, x: Float, y: Float): Int? {
    if (words.isEmpty()) return null
    val line = words.minBy {
        it.box.distanceTo(it.box.left, y) * LINE_WEIGHT + it.box.distanceTo(x, y)
    }.box
    return words.indices
        .filter { words[it].box.bottom > line.top && words[it].box.top < line.bottom }
        .minBy { words[it].box.distanceTo(x, y) }
}

/** Joins words with spaces, and lines with line breaks. */
fun joinWords(words: List<Word>, lineBreak: String = "\n"): String = buildString {
    words.forEachIndexed { index, word ->
        if (index > 0) {
            val isSameLine = word.line == words[index - 1].line
            if (!isSameLine) append(lineBreak) else if (!word.isGlued) append(' ')
        }
        append(word.text)
    }
}

/** One box for each selected line, to draw the highlight without gaps between words. */
fun lineBoxes(words: List<Word>): List<Box> =
    words.groupBy { it.line }.values.map { line -> line.map { it.box }.reduce(Box::joinedWith) }
