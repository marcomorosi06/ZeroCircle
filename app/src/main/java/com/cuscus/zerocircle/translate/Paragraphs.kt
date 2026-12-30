package com.cuscus.zerocircle.translate

import com.cuscus.zerocircle.assist.Box
import com.cuscus.zerocircle.assist.Word
import com.cuscus.zerocircle.assist.joinWords
import com.cuscus.zerocircle.assist.lineBoxes
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Text that has to be translated together, because its lines are one sentence that did
 * not fit in the width.
 *
 * @param words position of its words in the list they come from.
 */
internal class Paragraph(
    val text: String,
    val box: Box,
    val words: List<Int>,
    val textSize: Float,
    val colors: TextColors
) {
    fun withTextSize(size: Float) = Paragraph(text, box, words, size, colors)

    fun movedBy(dy: Float) = Paragraph(text, box.movedBy(0f, dy), words, textSize, colors)
}

/** A letter is this much of the height of the line around it. */
private const val LETTER_SIZE = 0.72f

/** Groups the lines of the screen into paragraphs, in reading order. */
internal fun paragraphsOf(words: List<Word>, image: PixelSource): List<Paragraph> {
    val open = mutableListOf<MutableList<Line>>()
    for (indices in words.indices.groupBy { words[it].line }.values) {
        val box = lineBoxes(indices.map { words[it] }).first()
        val line = Line(indices, box, words[indices.first()], words[indices.last()], textColors(box, image))
        val above = open.lastOrNull { continues(it, line) }
        if (above == null) open += mutableListOf(line) else above += line
    }
    val paragraphs = open.map { lines ->
        val indices = lines.flatMap { it.words }
        // The languages without spaces do not have them between two lines either.
        val lineBreak = if (indices.any { words[it].isGlued }) "" else " "
        val text = joinWords(indices.map { words[it] }, lineBreak)
        val box = lineBoxes(indices.map { words[it].copy(line = 0) }).first()
        Paragraph(text, box, indices, textSize(text, lines, indices.size), lines.first().colors)
    }
    return paragraphs.map { it.withTextSize(commonSize(it, paragraphs)) }
}

/** The height of a line changes with its letters, so similar texts share their size. */
private fun commonSize(paragraph: Paragraph, all: List<Paragraph>): Float {
    val sizes = all.filter {
        it.textSize in paragraph.textSize * 0.78f..paragraph.textSize * 1.28f &&
            colorDistance(it.colors.text, paragraph.colors.text) < 40
    }.map { it.textSize }.sorted()
    return sizes[sizes.size / 2]
}

private class Line(
    val words: List<Int>,
    val box: Box,
    val first: Word,
    val last: Word,
    val colors: TextColors
)

/** Lines that only follow each other, like the items of a menu, must stay apart. */
private fun continues(lines: List<Line>, line: Line): Boolean {
    val above = lines.last()
    val height = minOf(above.box.height, line.box.height)
    val gap = line.box.top - above.box.bottom
    val isBelow = gap > -height * 0.5f && gap < height * 0.6f
    val isAligned = abs(line.box.left - above.box.left) < height * 0.6f
    val ratio = maxOf(above.box.height, line.box.height) / height
    val isSameStyle = ratio < 1.3f && colorDistance(above.colors.text, line.colors.text) < 70
    if (!isBelow || !isAligned || !isSameStyle) return false
    if (line.first.text.first().isLowerCase()) return true
    // A line is only full when the next word had no room there.
    val end = maxOf(lines.maxOf { it.box.right }, line.box.right)
    val isFull = above.box.right + height * 0.2f + line.first.box.width > end
    return isFull && ratio < 1.15f && above.box.width > height * 6f
}

private fun textSize(text: String, lines: List<Line>, wordCount: Int): Float {
    val height = lines.map { it.box.height }.sorted()[lines.size / 2]
    val size = height * LETTER_SIZE
    // A block given by an app is one "word" with any number of lines in it.
    if (wordCount > 1 || !text.contains(' ')) return size
    val box = lines.first().box
    return minOf(size, sqrt(box.width * box.height / (text.length * 0.65f)))
}
