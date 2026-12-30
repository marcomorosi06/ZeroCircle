package com.cuscus.zerocircle.assist

import kotlin.math.abs

/** A place between two letters. */
data class TextPoint(val word: Int, val offset: Int) : Comparable<TextPoint> {
    override fun compareTo(other: TextPoint): Int = compareValuesBy(this, other, { it.word }, { it.offset })
}

/** Selected letters, from [start] to [end]. The start always comes first. */
data class TextSelection(val start: TextPoint, val end: TextPoint) {

    /** The selected words. The first and the last one can be cut in the middle. */
    fun wordsOf(words: List<Word>): List<Word> {
        if (end.word > words.lastIndex) return emptyList()
        return (start.word..end.word).mapNotNull { index ->
            val word = words[index]
            val from = if (index == start.word) start.offset.coerceAtMost(word.text.length) else 0
            val to = if (index == end.word) end.offset.coerceAtMost(word.text.length) else word.text.length
            when {
                from >= to -> null
                from == 0 && to == word.text.length -> word
                else -> word.part(from, to)
            }
        }
    }

    fun textOf(words: List<Word>): String = joinWords(wordsOf(words))

    fun covers(index: Int): Boolean = index in start.word..end.word

    /**
     * The first tap takes a word. Other taps on the selection take the whole line, then
     * the lines around it that belong to the same text.
     */
    fun grownAt(index: Int, words: List<Word>): TextSelection {
        val word = of(index, index, words)
        if (!covers(index) || end.word > words.lastIndex) return word
        val line = lineOf(index, words)
        val block = blockOf(index, words)
        return when {
            !contains(line) -> line
            this == line && block != line -> block
            contains(block) -> word
            else -> block
        }
    }

    private fun contains(other: TextSelection) = start <= other.start && end >= other.end

    companion object {
        /** Whole words, from [first] to [last] included, in any order. */
        fun of(first: Int, last: Int, words: List<Word>): TextSelection {
            val from = minOf(first, last)
            val to = maxOf(first, last)
            return TextSelection(TextPoint(from, 0), TextPoint(to, words[to].text.length))
        }

        /** The letters between two places, or null when there are none. */
        fun between(a: TextPoint, b: TextPoint): TextSelection? =
            if (a == b) null else TextSelection(minOf(a, b), maxOf(a, b))

        private fun lineOf(index: Int, words: List<Word>): TextSelection {
            val line = words[index].line
            return of(words.indexOfFirst { it.line == line }, words.indexOfLast { it.line == line }, words)
        }

        private fun blockOf(index: Int, words: List<Word>): TextSelection {
            var first = lineOf(index, words)
            var last = first
            while (first.start.word > 0) {
                val above = lineOf(first.start.word - 1, words)
                if (!isSameText(above.boxIn(words), first.boxIn(words))) break
                first = above
            }
            while (last.end.word < words.lastIndex) {
                val below = lineOf(last.end.word + 1, words)
                if (!isSameText(last.boxIn(words), below.boxIn(words))) break
                last = below
            }
            return TextSelection(first.start, last.end)
        }

        private fun TextSelection.boxIn(words: List<Word>): Box =
            wordsOf(words).map { it.box }.reduce(Box::joinedWith)
    }
}

/** A piece of a word, with the space that it takes. */
private fun Word.part(from: Int, to: Int): Word {
    val a = edge(from)
    val b = edge(to)
    return copy(
        text = text.substring(from, to),
        box = box.copy(left = minOf(a, b), right = maxOf(a, b)),
        edges = edges?.let { all -> Edges(FloatArray(to - from + 1) { all[from + it] }) }
    )
}

/** True when a line looks like the continuation of the one above it. */
internal fun isSameText(above: Box, below: Box): Boolean {
    val height = minOf(above.height, below.height)
    if (maxOf(above.height, below.height) > height * 1.4f) return false
    val gap = below.top - above.bottom
    if (gap < -height * 0.6f || gap > height * 0.7f) return false
    val shared = minOf(above.right, below.right) - maxOf(above.left, below.left)
    return shared > 0.5f * minOf(above.width, below.width)
}

/** The place between two letters that is closest to a finger. */
fun textPointAt(words: List<Word>, x: Float, y: Float): TextPoint? {
    val word = nearestWord(words, x, y) ?: return null
    return TextPoint(word, words[word].offsetAt(x))
}

/** The same place in another list of words, for example after a better reading. */
fun TextSelection.movedTo(old: List<Word>, new: List<Word>): TextSelection? {
    if (end.word > old.lastIndex || new.isEmpty()) return null
    if (old === new) return this
    fun find(point: TextPoint): TextPoint? {
        val word = old[point.word]
        val y = (word.box.top + word.box.bottom) / 2f
        // Exactly the same word is the usual case: only its number changed.
        val same = new.indexOf(word)
        if (same >= 0) return TextPoint(same, point.offset)
        return textPointAt(new, word.edge(point.offset), y)
    }
    return TextSelection.between(find(start) ?: return null, find(end) ?: return null)
}

/**
 * Follows a finger that holds one end of the selection, in the way of the Android text
 * fields: it grows by whole words, because this is what people want most of the times,
 * and it goes letter by letter as soon as the finger turns back.
 *
 * @param fixed the other end of the selection, which does not move.
 */
class HandleDrag(private val fixed: TextPoint, start: TextPoint) {
    private var isPrecise = false
    private var isForward = start > fixed

    /** The farthest place reached while growing, to ignore a finger that trembles. */
    private var farthest = start
    private var current = start

    fun moveTo(aim: TextPoint, words: List<Word>): TextSelection? {
        // Past the other end, the two handles change their role.
        val isTurned = (aim > fixed) != isForward
        if (isTurned) {
            isForward = !isForward
            isPrecise = false
        }
        val isGrowing = isTurned || if (isForward) aim > farthest else aim < farthest
        if (isGrowing) {
            if (aim.word != current.word) isPrecise = false
            farthest = aim
        } else if (lettersBetween(farthest, aim, words) >= TREMBLE) {
            isPrecise = true
        }
        if (isPrecise) {
            current = aim
            if (isGrowing || lettersBetween(farthest, aim, words) >= TREMBLE) farthest = aim
        } else if (isGrowing) {
            current = wordEdge(aim, words)
        }
        return TextSelection.between(fixed, current)
    }

    /** The end of a word when at least half of it was passed, or else the previous one. */
    private fun wordEdge(aim: TextPoint, words: List<Word>): TextPoint {
        val length = words[aim.word].text.length
        val isPastHalf = if (isForward) aim.offset * 2 >= length else aim.offset * 2 <= length
        return when {
            isForward && isPastHalf -> TextPoint(aim.word, length)
            isForward && aim.word > fixed.word -> TextPoint(aim.word - 1, words[aim.word - 1].text.length)
            isForward -> aim
            isPastHalf -> TextPoint(aim.word, 0)
            aim.word < fixed.word -> TextPoint(aim.word + 1, 0)
            else -> aim
        }
    }

    private fun lettersBetween(a: TextPoint, b: TextPoint, words: List<Word>): Int {
        if (a.word == b.word) return abs(a.offset - b.offset)
        val first = minOf(a, b)
        val last = maxOf(a, b)
        return words[first.word].text.length - first.offset + last.offset + (last.word - first.word)
    }

    private companion object {
        const val TREMBLE = 2
    }
}
