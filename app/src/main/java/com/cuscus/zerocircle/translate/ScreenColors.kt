package com.cuscus.zerocircle.translate

import com.cuscus.zerocircle.assist.Box
import kotlin.math.abs

/** Pixels of the screen as ARGB numbers, in the same coordinates as the words. */
internal interface PixelSource {
    val width: Int
    val height: Int

    /** The point must be inside the image. */
    fun at(x: Int, y: Int): Int
}

internal data class TextColors(val text: Int, val background: Int)

private const val SAMPLES = 24
private const val BLACK = 0xFF000000.toInt()
private const val WHITE = 0xFFFFFFFF.toInt()

/** Differences smaller than this are compression or a soft gradient. */
private const val SAME_COLOR = 36

/** Sum of the differences of red, green and blue, from 0 to 765. */
internal fun colorDistance(a: Int, b: Int): Int =
    abs(red(a) - red(b)) + abs(green(a) - green(b)) + abs(blue(a) - blue(b))

/**
 * The background is the most common color around the text, and the letters are what
 * differs the most from it inside.
 */
internal fun textColors(box: Box, image: PixelSource): TextColors {
    val border = mutableListOf<Int>()
    val inside = mutableListOf<Int>()
    for (row in 0..SAMPLES) {
        val y = box.top + box.height * row / SAMPLES
        for (column in 0..SAMPLES * 3) {
            val x = box.left + box.width * column / (SAMPLES * 3)
            val color = image.near(x, y)
            val isBorder = row == 0 || row == SAMPLES || column == 0 || column == SAMPLES * 3
            if (isBorder) border += color else inside += color
        }
    }
    val background = average(border.groupBy { it and 0xF0F0F0 }.values.maxBy { it.size })
    val farthest = inside.maxOfOrNull { colorDistance(it, background) } ?: 0
    // Too little contrast to see letters: any readable color is better than a wrong one.
    if (farthest < 60) {
        val isLight = red(background) + green(background) + blue(background) > 384
        return TextColors(if (isLight) BLACK else WHITE, background)
    }
    val letters = inside.filter { colorDistance(it, background) > farthest * 0.7f }
    return TextColors(average(letters), background)
}

/**
 * Grows the box to the right and to the bottom while the background stays the same. A
 * translation is often longer than the original, and this is the room that it can use
 * without covering anything.
 */
internal fun freeRoom(box: Box, background: Int, image: PixelSource): Box {
    fun isFree(x: Float, y: Float): Boolean =
        x < image.width && y < image.height &&
            colorDistance(image.near(x, y), background) < SAME_COLOR

    val margin = box.height.coerceAtMost(image.width * 0.03f)
    val step = 3f
    var right = box.right
    while (right + margin < image.width &&
        (0..4).all { isFree(right + margin, box.top + box.height * it / 4f) }
    ) {
        right += step
    }
    var bottom = box.bottom
    val columns = (box.width / 6f).toInt().coerceIn(8, 160)
    while (bottom < box.bottom + box.height &&
        (0..columns).all { isFree(box.left + box.width * it / columns, bottom + margin * 0.3f) }
    ) {
        bottom += step
    }
    return Box(box.left, box.top, right, bottom)
}

private fun PixelSource.near(x: Float, y: Float): Int =
    at(x.toInt().coerceIn(0, width - 1), y.toInt().coerceIn(0, height - 1))

private fun average(colors: List<Int>): Int {
    val red = colors.sumOf { red(it) } / colors.size
    val green = colors.sumOf { green(it) } / colors.size
    val blue = colors.sumOf { blue(it) } / colors.size
    return BLACK or (red shl 16) or (green shl 8) or blue
}

private fun red(color: Int): Int = (color shr 16) and 0xFF
private fun green(color: Int): Int = (color shr 8) and 0xFF
private fun blue(color: Int): Int = color and 0xFF
