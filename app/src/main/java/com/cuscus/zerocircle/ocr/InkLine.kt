package com.cuscus.zerocircle.ocr

import com.cuscus.zerocircle.assist.Box
import com.cuscus.zerocircle.assist.letterEdges
import kotlin.math.abs

/** Brightness of a pixel, from 0 to 255. Green alone is close enough. */
internal fun interface Brightness {
    fun at(x: Int, y: Int): Int
}

private const val LEVELS = 256

/** Less than this is compression, not a letter. */
private const val MIN_CONTRAST = 24

/** Part of the strongest contrast in the line, so that soft edges are not ink. */
private const val INK_SHARE = 0.35f

/** How far from its expected place a space can be, compared with the height of the line. */
private const val GAP_REACH = 0.4f
private const val SIDE_REACH = 0.6f

/** The space between two words, compared with the height of the line. */
private const val WORD_SPACE = 0.14f

/** A wide space farther away is worth as much as a narrower and closer one. */
private const val DISTANCE_COST = 0.5f

/**
 * The columns of a line where there is a letter. The recognition model says which letters
 * there are but not exactly where, and the empty columns tell where words begin and end.
 */
internal class InkLine(private val area: LineArea, image: Brightness) {
    private val isInk: BooleanArray
    private val gaps: List<IntRange>

    init {
        val background = background(image)
        var strongest = 0
        for (y in area.top until area.bottom) {
            for (x in area.left until area.right) {
                strongest = maxOf(strongest, abs(image.at(x, y) - background))
            }
        }
        val limit = maxOf(MIN_CONTRAST.toFloat(), strongest * INK_SHARE)
        isInk = BooleanArray(area.width) { column ->
            (area.top until area.bottom).any { abs(image.at(area.left + column, it) - background) > limit }
        }
        gaps = findGaps()
    }

    /** The most common value on the first and last row, where there are no letters. */
    private fun background(image: Brightness): Int {
        val counts = IntArray(LEVELS)
        for (x in area.left until area.right) {
            counts[image.at(x, area.top)]++
            counts[image.at(x, area.bottom - 1)]++
        }
        return counts.indices.maxBy { counts[it] }
    }

    private fun findGaps(): List<IntRange> {
        val found = mutableListOf<IntRange>()
        var start = -1
        for (column in 0..isInk.size) {
            val isEmpty = column < isInk.size && !isInk[column]
            if (isEmpty && start < 0) start = column
            if (!isEmpty && start >= 0) {
                // The space at the two ends of the line is not between words.
                if (start > 0 && column < isInk.size) found += start until column
                start = -1
            }
        }
        return found
    }

    /**
     * The groups of letters that are far enough from each other to be words. They are known
     * also when the letters are of an alphabet that the model cannot read.
     */
    fun shapes(): List<Box> {
        val first = isInk.indexOfFirst { it }
        if (first < 0) return emptyList()
        val spaces = gaps.filter { size(it) >= area.height * WORD_SPACE }
        val starts = listOf(first) + spaces.map { it.last + 1 }
        val ends = spaces.map { it.first } + (isInk.indexOfLast { it } + 1)
        return starts.zip(ends) { start, end ->
            Box(
                left = (area.left + start).toFloat(),
                top = area.top.toFloat(),
                right = (area.left + end).toFloat(),
                bottom = area.bottom.toFloat()
            )
        }
    }

    /** Moves the sides of the words to the real spaces, then places their letters. */
    fun refine(words: List<ReadWord>): List<ReadWord> {
        if (words.isEmpty()) return words
        val lefts = FloatArray(words.size) { words[it].left }
        val rights = FloatArray(words.size) { words[it].right }
        for (index in 0 until words.lastIndex) {
            val from = words[index].right - area.left - area.height * GAP_REACH
            val to = words[index + 1].left - area.left + area.height * GAP_REACH
            val expected = (from + to) / 2f
            val gap = gaps
                .filter { middle(it) in from..to }
                .maxByOrNull { size(it) - DISTANCE_COST * abs(middle(it) - expected) } ?: continue
            rights[index] = (area.left + gap.first).toFloat()
            lefts[index + 1] = (area.left + gap.last + 1).toFloat()
        }
        val first = isInk.indexOfFirst { it }
        val last = isInk.indexOfLast { it }
        if (first >= 0) {
            val reach = area.height * SIDE_REACH
            if (abs(area.left + first - lefts[0]) < reach) lefts[0] = (area.left + first).toFloat()
            val end = (area.left + last + 1).toFloat()
            if (abs(end - rights.last()) < reach) rights[rights.lastIndex] = end
        }
        return words.mapIndexed { index, word ->
            // On a picture everything can look like ink: a wrong result is never used.
            val isValid = rights[index] > lefts[index]
            val left = if (isValid) lefts[index] else word.left
            val right = if (isValid) rights[index] else word.right
            word.copy(left = left, right = right, edges = letterEdges(word.text, left, right))
        }
    }

    private fun size(gap: IntRange): Int = gap.last - gap.first + 1

    private fun middle(gap: IntRange): Float = (gap.first + gap.last + 1) / 2f
}
