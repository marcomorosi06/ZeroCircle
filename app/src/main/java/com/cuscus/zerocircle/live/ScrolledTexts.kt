package com.cuscus.zerocircle.live

import com.cuscus.zerocircle.assist.Box
import com.cuscus.zerocircle.translate.PixelSource
import com.cuscus.zerocircle.translate.colorDistance

private const val COLUMNS = 24
private const val ROWS = 8

/** Differences smaller than this are compression. */
private const val SAME_COLOR = 48
private const val SAME_SHARE = 0.92f

/**
 * Finds where a text went after the user scrolled: it moved with the page, or it is part of
 * a bar that stands still. The pixels are compared in both cases, so a translation is never
 * put over something else.
 *
 * @param shift how far the page moved up, in screen pixels.
 * @return how far the text moved up, or null when it is not on the screen any more.
 */
internal fun shiftOf(box: Box, shift: Float, before: PixelSource, now: PixelSource): Float? = when {
    isSameAt(box, shift, before, now) -> shift
    shift != 0f && isSameAt(box, 0f, before, now) -> 0f
    else -> null
}

private fun isSameAt(box: Box, shift: Float, before: PixelSource, now: PixelSource): Boolean {
    if (box.top - shift < 0f || box.bottom - shift > now.height) return false
    if (before.width != now.width || before.height != now.height) return false
    var same = 0
    for (row in 0 until ROWS) {
        val y = box.top + (box.height - 1f) * row / (ROWS - 1)
        for (column in 0 until COLUMNS) {
            val x = (box.left + (box.width - 1f) * column / (COLUMNS - 1)).toInt()
            if (x !in 0 until now.width || y < 0f || y >= before.height) continue
            val old = before.at(x, y.toInt())
            val new = now.at(x, (y - shift).toInt().coerceIn(0, now.height - 1))
            if (colorDistance(old, new) < SAME_COLOR) same++
        }
    }
    return same >= COLUMNS * ROWS * SAME_SHARE
}
