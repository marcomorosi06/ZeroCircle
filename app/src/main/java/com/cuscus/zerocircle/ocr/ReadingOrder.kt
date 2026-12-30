package com.cuscus.zerocircle.ocr

import kotlin.math.abs

/**
 * Orders the lines as a person reads them: each text from its first line to its last one,
 * then the next text. Cards and columns side by side do not mix, so a selection that goes
 * down inside one of them does not take the words of the others.
 */
internal fun inReadingOrder(areas: List<LineArea>): List<LineArea> {
    val texts = mutableListOf<MutableList<LineArea>>()
    for (row in rows(areas)) {
        // Each text takes one line at most from each row.
        val taken = mutableSetOf<MutableList<LineArea>>()
        for (area in row) {
            val above = texts
                .filter { it !in taken && continues(it.last(), area) }
                .minByOrNull { abs(area.top - it.last().bottom) + abs(area.left - it.last().left) }
            val text = above?.apply { add(area) } ?: mutableListOf(area).also { texts += it }
            taken += text
        }
    }
    return texts.flatten()
}

/** Top to bottom, and left to right for areas at about the same height. */
private fun rows(areas: List<LineArea>): List<List<LineArea>> {
    val rows = mutableListOf<MutableList<LineArea>>()
    for (area in areas.sortedWith(compareBy({ it.top + it.bottom }, { it.left }))) {
        val row = rows.lastOrNull()?.takeIf { last ->
            val first = last.first()
            (area.top + area.bottom) / 2 in first.top until first.bottom &&
                (first.top + first.bottom) / 2 in area.top until area.bottom
        }
        if (row == null) rows += mutableListOf(area) else row += area
    }
    return rows.map { row -> row.sortedBy { it.left } }
}

/** True when a line is probably the next one of the same text. */
private fun continues(above: LineArea, area: LineArea): Boolean {
    val height = minOf(above.height, area.height)
    if (maxOf(above.height, area.height) > height * 1.5f) return false
    val gap = area.top - above.bottom
    if (gap < -height * 0.6f || gap > height * 0.7f) return false
    val isAligned = abs(above.left - area.left) < height
    val isCentered = abs((above.left + above.right) - (area.left + area.right)) < height
    return isAligned || isCentered
}
