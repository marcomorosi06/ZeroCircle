package com.cuscus.zerocircle.assist

import java.text.BreakIterator
import java.util.Locale
import kotlin.math.ceil

/**
 * A piece of text that the current app gave to Android, with its position.
 *
 * @param lineStarts where each line begins in the text, when the app says it.
 */
data class TextBlock(val text: String, val box: Box, val lineStarts: List<Int> = emptyList())

/** @param isProtected true when the app told Android to hide its content. */
data class AppText(val blocks: List<TextBlock> = emptyList(), val isProtected: Boolean = false)

/** Share of a line that must be inside a block to belong to it. */
private const val LINE_INSIDE = 0.7f

/** Two readings of the same text agree at least this much. */
private const val AGREEMENT = 0.6f

/** A line with less text than this is made of letters guessed here and there. */
private const val READ_SHARE = 0.6f
private const val ENOUGH_ROOM = 0.75f

/** Beyond this product of lengths, comparing two texts would take too long. */
private const val MAX_COMPARISON = 4_000_000

/** A letter is this much of the height of the line around it. */
private const val LETTER_SIZE = 0.72f

/** Words written with ideograms are almost never longer than this. */
private const val MAX_IDEOGRAMS = 4

/** A typical line of an app, compared with the size of its letters. */
private const val USUAL_LINE = 48f

/**
 * Joins what was read in the image with what the app says. The image knows where every word
 * is, and the app knows exactly how it is written, also in the alphabets that the models
 * cannot read. Text of the app that is not seen in the image is ignored: it may be hidden.
 *
 * @param read words found in the image.
 * @param lines all the lines found in the image, also those that could not be read. The
 * number of a line is its position here.
 * @param shapes where the words of each line seem to be, even when they were not read.
 */
fun fuseText(
    read: List<Word>,
    lines: List<Box>,
    blocks: List<TextBlock>,
    shapes: List<List<Box>> = emptyList()
): List<Word> {
    if (blocks.isEmpty()) return read
    if (lines.isEmpty() && read.isEmpty()) return wordsFromBlocks(blocks)
    val byLine = read.groupBy { it.line }
    val result = HashMap<Int, List<Word>>(byLine)
    val free = lines.indices.toMutableSet()
    // The smallest block comes first: a big one is often a container that repeats it.
    for (block in visible(blocks).sortedBy { it.box.width * it.box.height }) {
        val own = lines.indices.filter { index ->
            val room = lines[index].height * 0.3f
            index in free && lines[index].coveredBy(block.box.grownBy(room, room)) >= LINE_INSIDE
        }
        if (own.isEmpty()) continue
        val seen = own.map { Line(it, lines[it], byLine[it].orEmpty(), shapes.getOrElse(it) { emptyList() }) }
        val used = if (isForeign(block.text)) unreadLines(block.text, seen) else seen
        val better = if (isForeign(block.text)) {
            flow(block.text, used)
        } else {
            align(block.text, used.flatMap { it.words })
        } ?: continue
        for (line in used) {
            free -= line.index
            result[line.index] = emptyList()
        }
        better.groupBy { it.line }.forEach { (line, fixed) -> result[line] = fixed }
    }
    return result.toSortedMap().values.flatten()
}

/** A line found in the image, with what is known about it. */
private class Line(val index: Int, val box: Box, val words: List<Word>, val shapes: List<Box>) {
    /** How much text fits here, in the unit of [textWidth]. */
    val room: Float get() = box.width / (box.height * LETTER_SIZE) * 100f

    /** True when the words that were read fill the line, so they are probably right. */
    val isReadable: Boolean get() = textWidth(joinWords(words)) > room * READ_SHARE
}

/**
 * The lines of a text that the model cannot read. A line that it could read very well is of
 * something else in the same place, as long as the others are enough for the whole text.
 */
private fun unreadLines(text: String, lines: List<Line>): List<Line> {
    val needed = textWidth(text) * ENOUGH_ROOM
    var kept = lines
    for (line in lines.filter { it.isReadable }.asReversed()) {
        val others = kept - line
        if (others.sumOf { it.room.toDouble() } >= needed) kept = others
    }
    return kept
}

/** Used when there is no image: each block is divided in the lines that it should have. */
fun wordsFromBlocks(blocks: List<TextBlock>): List<Word> {
    val words = mutableListOf<Word>()
    var line = 0
    for (block in visible(blocks).sortedWith(compareBy({ it.box.top }, { it.box.left })).distinctBy { it.text }) {
        val lines = guessLines(block)
        words += lines.flatMapIndexed { index, (text, box) -> place(tokens(text), line + index, box) }
        line += lines.size
    }
    return words
}

private fun visible(blocks: List<TextBlock>): List<TextBlock> =
    blocks.filterNot { it.box.isEmpty || it.text.isBlank() }.distinct()

/** The lines of a block as the app describes them, or as they probably are. */
private fun guessLines(block: TextBlock): List<Pair<String, Box>> {
    val text = block.text
    val starts = block.lineStarts
    val isValid = starts.size > 1 && starts.first() == 0 && starts.last() < text.length &&
        starts.zipWithNext().all { (a, b) -> a < b }
    val parts = if (isValid) {
        starts.indices.map { text.substring(starts[it], starts.getOrElse(it + 1) { text.length }) }
    } else {
        wrap(text, block.box)
    }.map { it.trim() }.filter { it.isNotEmpty() }
    val height = block.box.height / parts.size.coerceAtLeast(1)
    // Only a full line reaches the end of the block.
    val widest = parts.maxOfOrNull { textWidth(it) }?.coerceAtLeast(1) ?: 1
    val fullWidth = block.box.width / widest
    val room = if (parts.size > 1) fullWidth else minOf(fullWidth, height * LETTER_SIZE / 100f)
    return parts.mapIndexed { index, part ->
        val top = block.box.top + height * index
        val width = textWidth(part) * room
        val box = if (isRightToLeft(part)) {
            Box(block.box.right - width, top, block.box.right, top + height)
        } else {
            Box(block.box.left, top, block.box.left + width, top + height)
        }
        part to box
    }
}

/** Finds how many lines fit best in the box, then cuts the text between its words. */
private fun wrap(text: String, box: Box): List<String> {
    val paragraphs = text.split('\n').filter { it.isNotBlank() }
    val size = minOf(box.height / paragraphs.size.coerceAtLeast(1) * LETTER_SIZE, USUAL_LINE)
    val perLine = (box.width / size * 100f).coerceAtLeast(1f)
    return paragraphs.flatMap { paragraph ->
        val lines = ceil(textWidth(paragraph) / perLine).toInt().coerceAtLeast(1)
        if (lines == 1) listOf(paragraph)
        else spread(tokens(paragraph), List(lines) { 1f }).map { line -> line.joinToString("") { it.spaced } }
    }
}

/** @param isGlued true when no space comes before it. */
private class Token(val text: String, val isGlued: Boolean) {
    val spaced: String get() = if (isGlued) text else " $text"
    val width: Int get() = textWidth(text) + if (isGlued) 0 else letterWidth(' ')
}

/** Cuts a text into words. Chinese, Japanese and Thai do not put spaces between them. */
private fun tokens(text: String): List<Token> {
    val result = mutableListOf<Token>()
    for (piece in text.split(Regex("\\s+")).filter { it.isNotEmpty() }) {
        if (piece.none { hasNoSpaces(it) }) {
            result += Token(piece, isGlued = false)
            continue
        }
        val breaks = BreakIterator.getWordInstance(Locale.ROOT).apply { setText(piece) }
        var from = breaks.first()
        var to = breaks.next()
        while (to != BreakIterator.DONE) {
            val word = piece.substring(from, to)
            // Not every system knows these words: a whole sentence is not one of them.
            val parts = if (word.length > MAX_IDEOGRAMS && word.all { letterWidth(it) == WIDE }) {
                word.map { it.toString() }
            } else {
                listOf(word)
            }
            parts.forEachIndexed { index, part -> result += Token(part, isGlued = from > 0 || index > 0) }
            from = to
            to = breaks.next()
        }
    }
    return result
}

private fun hasNoSpaces(letter: Char): Boolean = when (Character.UnicodeScript.of(letter.code)) {
    Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA,
    Character.UnicodeScript.THAI, Character.UnicodeScript.LAO, Character.UnicodeScript.KHMER,
    Character.UnicodeScript.MYANMAR -> true

    else -> false
}

/** True when most letters are of an alphabet that the recognition model does not know. */
internal fun isForeign(text: String): Boolean {
    val letters = text.filter { it.isLetter() }
    val foreign = letters.count { Character.UnicodeScript.of(it.code) != Character.UnicodeScript.LATIN }
    return foreign * 2 > letters.length
}

internal fun isRightToLeft(text: String): Boolean {
    for (letter in text) {
        when (Character.getDirectionality(letter)) {
            Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
            Character.DIRECTIONALITY_RIGHT_TO_LEFT,
            Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
        }
    }
    return false
}

/** Shares the words among lines of the given widths, filling each one before the next. */
private fun spread(tokens: List<Token>, widths: List<Float>): List<List<Token>> {
    val scale = tokens.sumOf { it.width } / widths.sum().coerceAtLeast(1f)
    val lines = List(widths.size) { mutableListOf<Token>() }
    var line = 0
    var used = 0f
    for (token in tokens) {
        val isFull = used + token.width / 2f > widths[line] * scale
        if (isFull && line < widths.lastIndex && lines[line].isNotEmpty()) {
            // What did not fit here is less room for the next lines, and the other way round.
            used -= widths[line] * scale
            line++
        }
        lines[line] += token
        used += token.width
    }
    return lines
}

/** Puts words side by side so that they fill the box, with each letter in its place. */
private fun place(tokens: List<Token>, line: Int, box: Box): List<Word> {
    if (tokens.isEmpty()) return emptyList()
    val total = (tokens.sumOf { it.width } - if (tokens.first().isGlued) 0 else letterWidth(' ')).coerceAtLeast(1)
    val isReversed = isRightToLeft(tokens.joinToString(" ") { it.text })
    val scale = box.width / total
    var done = 0
    return tokens.mapIndexed { index, token ->
        if (index > 0 && !token.isGlued) done += letterWidth(' ')
        val from = done * scale
        done += textWidth(token.text)
        val to = done * scale
        val start = if (isReversed) box.right - from else box.left + from
        val end = if (isReversed) box.right - to else box.left + to
        Word(
            text = token.text,
            box = box.copy(left = minOf(start, end), right = maxOf(start, end)),
            line = line,
            edges = letterEdges(token.text, start, end),
            isGlued = index > 0 && token.isGlued
        )
    }
}

/** Writes a text over lines that were seen but not read. */
private fun flow(text: String, lines: List<Line>): List<Word>? {
    val all = tokens(text)
    if (all.isEmpty()) return null
    // The usual case: the image has exactly the words of the text, one after the other.
    if (all.none { it.isGlued } && lines.sumOf { it.shapes.size } == all.size) {
        var at = 0
        return lines.flatMap { line ->
            over(all.subList(at, at + line.shapes.size), line).also { at += line.shapes.size }
        }
    }
    // More text than what these lines can contain is scrolled away: only the first part is here.
    val room = lines.sumOf { it.room.toDouble() }
    var used = 0
    val seen = if (all.sumOf { it.width } > room * 1.6) all.takeWhile { used += it.width; used <= room } else all
    return spread(seen, lines.map { it.box.width }).flatMapIndexed { index, words ->
        val line = lines[index]
        val hasShapes = words.size == line.shapes.size && words.none { it.isGlued }
        if (hasShapes) over(words, line) else place(words, line.index, line.box)
    }.takeIf { it.isNotEmpty() }
}

/** Puts each word exactly over its shape. */
private fun over(tokens: List<Token>, line: Line): List<Word> {
    val isReversed = isRightToLeft(tokens.joinToString(" ") { it.text })
    val shapes = if (isReversed) line.shapes.asReversed() else line.shapes
    return tokens.mapIndexed { index, token ->
        val box = shapes[index]
        val edges = if (isReversed) letterEdges(token.text, box.right, box.left)
        else letterEdges(token.text, box.left, box.right)
        Word(token.text, box, line.index, edges)
    }
}

/** How much two letters differ, from 0 to 2. */
private fun difference(a: Char, b: Char): Int = when {
    a == b -> 0
    a.equals(b, ignoreCase = true) || lookalike(a) == lookalike(b) -> 1
    else -> 2
}

/** Letters that a reader mistakes for one another become the same. */
private fun lookalike(letter: Char): Char = when (letter) {
    'l', 'I', '1', '|', 'i', '!', '\u00EC', '\u00ED', '\u0131' -> 'l'
    'O', 'o', '0', 'Q', '\u00F2', '\u00F3', '\u00F6' -> 'o'
    'a', '\u00E0', '\u00E1', '\u00E4', '\u00E2' -> 'a'
    'e', '\u00E8', '\u00E9', '\u00EA', '\u00EB' -> 'e'
    'u', '\u00F9', '\u00FA', '\u00FC', '\u00FB' -> 'u'
    '\'', '`', '\u2018', '\u2019', '\u00B4' -> '\''
    '"', '\u201C', '\u201D' -> '"'
    '-', '\u2013', '\u2014' -> '-'
    'S', 's', '5' -> 's'
    'B', '8' -> 'b'
    else -> letter
}

/** A letter read in the image: its word and its position there. */
private class Seen(val letter: Char, val word: Int, val offset: Int)

/**
 * Corrects the words with the text of the app. It finds where the words are in the text,
 * then each word of the text takes the place of the letters that it matches. Null when the
 * two are about something else.
 */
private fun align(text: String, words: List<Word>): List<Word>? {
    val seen = words.flatMapIndexed { index, word ->
        word.text.mapIndexed { offset, letter -> Seen(letter, index, offset) }
    }
    val tokens = tokens(text)
    val target = tokens.joinToString("") { it.text }
    if (seen.isEmpty() || target.isEmpty()) return null
    if (seen.size.toLong() * target.length > MAX_COMPARISON) return null
    val matches = match(seen, target) ?: return null
    val isMatched = BooleanArray(seen.size)
    matches.values.forEach { isMatched[it] = true }

    val result = mutableListOf<Word>()
    val isUsed = BooleanArray(words.size)
    var at = 0
    for (token in tokens) {
        val own = (at until at + token.text.length).mapNotNull { matches[it] }
        at += token.text.length
        if (own.isEmpty() || own.size * 2 < token.text.length) continue
        // A word cut by the end of a line belongs to the line with most of it.
        val line = own.groupBy { words[seen[it].word].line }.maxBy { it.value.size }.key
        val letters = own.filter { words[seen[it].word].line == line }
        val first = seen[letters.first()]
        val last = seen[letters.last()]
        letters.forEach { isUsed[seen[it].word] = true }
        val before = words[first.word]
        val after = words[last.word]
        // Letters at the ends that were read wrong are still part of the word.
        val missing = after.text.length - 1 - last.offset
        val isFirst = first.offset <= 1 &&
            (letters.first() - first.offset until letters.first()).none { isMatched[it] }
        val isLast = missing <= 1 && (letters.last() + 1..letters.last() + missing).none { isMatched[it] }
        val left = if (isFirst) before.edge(0) else before.edge(first.offset)
        val right = if (isLast) after.edge(after.text.length) else after.edge(last.offset + 1)
        if (right <= left) continue
        result += Word(
            text = token.text,
            box = Box(left, before.box.top, right, before.box.bottom),
            line = line,
            edges = letterEdges(token.text, left, right),
            isGlued = token.isGlued && result.lastOrNull()?.line == line
        )
    }
    // Something else in the same place, like an icon with a number, is kept as it was read.
    result += words.filterIndexed { index, _ -> !isUsed[index] }
    return result.sortedWith(compareBy({ it.line }, { it.box.left }))
}

private const val STEP_BOTH: Byte = 0
private const val STEP_SEEN: Byte = 1
private const val STEP_TARGET: Byte = 2

/**
 * For each letter of [target], the position of the letter of [seen] that matches it. The
 * target can continue before and after what is seen, at no cost.
 */
private fun match(seen: List<Seen>, target: String): Map<Int, Int>? {
    val width = target.length + 1
    val steps = ByteArray((seen.size + 1) * width)
    var above = IntArray(width)
    var costs = IntArray(width)
    for (row in 1..seen.size) {
        costs[0] = row * 2
        steps[row * width] = STEP_SEEN
        for (column in 1 until width) {
            val both = above[column - 1] + difference(seen[row - 1].letter, target[column - 1])
            val onlySeen = above[column] + 2
            val onlyTarget = costs[column - 1] + 2
            val best = minOf(both, onlySeen, onlyTarget)
            costs[column] = best
            steps[row * width + column] = when (best) {
                both -> STEP_BOTH
                onlySeen -> STEP_SEEN
                else -> STEP_TARGET
            }
        }
        val old = above
        above = costs
        costs = old
    }
    var column = above.indices.minBy { above[it] }
    if (above[column] > (1f - AGREEMENT) * 2f * seen.size) return null
    var row = seen.size
    val result = HashMap<Int, Int>()
    while (row > 0 && column >= 0) {
        when (steps[row * width + column]) {
            STEP_BOTH -> {
                row--
                column--
                if (difference(seen[row].letter, target[column]) < 2) result[column] = row
            }

            STEP_SEEN -> row--
            else -> column--
        }
    }
    return result
}
