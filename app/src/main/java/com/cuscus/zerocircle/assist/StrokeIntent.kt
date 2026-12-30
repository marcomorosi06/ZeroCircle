package com.cuscus.zerocircle.assist

import kotlin.math.hypot

/** What the user wants from a stroke. */
sealed interface StrokeIntent {
    /** Text that was highlighted, or that fills almost all of a circle. */
    data class Text(val selection: TextSelection) : StrokeIntent

    /** Anything else inside a circle, as an image. */
    data class Area(val box: Box) : StrokeIntent
}

/** Below this share of text, a circle was made for the picture and not for its words. */
private const val TEXT_SHARE = 0.35f

/** A straight line is as long as its width. Going back and forth makes it longer. */
private const val STRAIGHTNESS = 1.35f

/**
 * Tells a highlight from a circle. It depends only on the shape of the stroke and on the
 * text under it, so the same gesture always gives the same result.
 *
 * @param points the stroke as x and y values, in the coordinates of [words].
 */
fun strokeIntent(points: List<Pair<Float, Float>>, words: List<Word>): StrokeIntent? {
    if (points.size < 2) return null
    val box = Box(
        points.minOf { it.first }, points.minOf { it.second },
        points.maxOf { it.first }, points.maxOf { it.second }
    )
    highlighted(points, box, words)?.let { return StrokeIntent.Text(it) }
    val inside = words.indices.filter { words[it].box.coveredBy(box) >= 0.5f }
    if (inside.isNotEmpty()) {
        val text = lineBoxes(inside.map { words[it] }).sumOf { (it.width * it.height).toDouble() }
        // A selection is made of consecutive words: a circle on one column is an area.
        val isTogether = inside.last() - inside.first() + 1 == inside.size
        if (isTogether && text >= TEXT_SHARE * box.width * box.height) {
            return StrokeIntent.Text(TextSelection.of(inside.first(), inside.last(), words))
        }
    }
    return StrokeIntent.Area(box)
}

private fun highlighted(points: List<Pair<Float, Float>>, box: Box, words: List<Word>): TextSelection? {
    val crossed = words.indices.filter { index ->
        val word = words[index].box
        // Also a line drawn just under the letters is meant for them.
        val room = Box(word.left, word.top - word.height * 0.1f, word.right, word.bottom + word.height * 0.35f)
        points.any { (x, y) -> room.contains(x, y) } || crosses(points, room)
    }
    if (crossed.isEmpty()) return null
    val height = crossed.map { words[it].box.height }.sorted()[crossed.size / 2]
    val length = points.zipWithNext { a, b -> hypot(b.first - a.first, b.second - a.second) }.sum()
    val isFlat = box.height <= height && box.width >= height
    if (!isFlat || length > box.width * STRAIGHTNESS) return null
    return TextSelection.of(crossed.first(), crossed.last(), words)
}

/** Fast strokes have few points: this also finds the words between two of them. */
private fun crosses(points: List<Pair<Float, Float>>, box: Box): Boolean = points
    .zipWithNext()
    .any { (a, b) ->
        val x = (box.left + box.right) / 2f
        if (x < minOf(a.first, b.first) || x > maxOf(a.first, b.first) || a.first == b.first) return@any false
        val y = a.second + (b.second - a.second) * (x - a.first) / (b.first - a.first)
        y in box.top..box.bottom
    }
