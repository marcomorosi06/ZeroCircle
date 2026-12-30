package com.cuscus.zerocircle.live

import com.cuscus.zerocircle.assist.Box
import kotlin.math.abs

/** Vertical stripes of the screen. Enough to tell two lines of text apart. */
internal const val STRIPES = 32

/** Rows of pixels that become one row of the small map. */
private const val PACKED_ROWS = 4

/** A smaller difference is only compression. */
private const val SAME_LIGHT = 7

/** A row with less contrast than this is an empty background. */
private const val EMPTY_LIGHT = 5

/** Share of the map that can change on a screen that is standing still. */
private const val STILL_SHARE = 0.004f

/**
 * The brightness of a screen, as the average of each stripe on each row. It is small enough
 * to compare two screens in a few milliseconds, and it never leaves the memory.
 *
 * @param width and [height] size of the image in pixels.
 */
internal class LumaMap(val width: Int, val height: Int, private val rows: ByteArray) {
    private val packedHeight = height / PACKED_ROWS
    private val packed = ByteArray(packedHeight * STRIPES) { index ->
        val row = index / STRIPES * PACKED_ROWS
        val stripe = index % STRIPES
        ((0 until PACKED_ROWS).sumOf { light(row + it, stripe) } / PACKED_ROWS).toByte()
    }

    fun light(row: Int, stripe: Int): Int = rows[row * STRIPES + stripe].toInt() and 0xFF

    private fun packedLight(row: Int, stripe: Int): Int =
        packed[row * STRIPES + stripe].toInt() and 0xFF

    /** Cells of the small map that are not the same in the two screens. */
    fun changes(other: LumaMap, ignored: Ignored): Set<Int> {
        if (other.width != width || other.height != height) return packed.indices.toSet()
        val changed = HashSet<Int>()
        for (row in 0 until packedHeight) {
            for (stripe in 1 until STRIPES - 1) {
                val cell = row * STRIPES + stripe
                if (abs(packedLight(row, stripe) - other.packedLight(row, stripe)) <= SAME_LIGHT) continue
                if (!ignored.has(cell, row, stripe, width)) changed += cell
            }
        }
        return changed
    }

    fun isStill(changes: Set<Int>): Boolean = changes.size < packed.size * STILL_SHARE

    /** All the cells of the rectangle around some of them, for example a whole video. */
    fun areaAround(cells: Set<Int>): Set<Int> {
        if (cells.isEmpty()) return emptySet()
        val rows = cells.minOf { it / STRIPES }..cells.maxOf { it / STRIPES }
        val stripes = cells.minOf { it % STRIPES }..cells.maxOf { it % STRIPES }
        return rows.flatMap { row -> stripes.map { row * STRIPES + it } }.toSet()
    }

    /**
     * How far the content moved up since [before], in pixels, or null when this is another
     * screen. A negative number means that it moved down.
     */
    fun scrolledSince(before: LumaMap, ignored: Ignored): Int? {
        if (before.width != width || before.height != height) return null
        val usable = (0 until packedHeight).filter { ignored.isFree(it) }
        val textured = usable.filter { before.hasTexture(it) }
        if (textured.size < MIN_ROWS) return null
        val limit = packedHeight * 9 / 10
        val candidates = (-limit..limit)
            .mapNotNull { shift -> packedCost(before, textured, shift, ignored)?.let { shift to it } }
            .sortedBy { it.second }
            .take(CANDIDATES)
        val exact = candidates.flatMap { (shift, _) ->
            val middle = shift * PACKED_ROWS
            (middle - PACKED_ROWS + 1 until middle + PACKED_ROWS).map { it to exactCost(before, textured, it, ignored) }
        }.minByOrNull { it.second } ?: return null
        return exact.first.takeIf { exact.second < GOOD_COST }
    }

    /** Average difference of the rows that are visible in both screens. */
    private fun packedCost(before: LumaMap, rows: List<Int>, shift: Int, ignored: Ignored): Float? {
        var cost = 0L
        var count = 0
        for (row in rows) {
            val now = row - shift
            if (now !in 0 until packedHeight || !ignored.isFree(now)) continue
            for (stripe in 1 until STRIPES - 1) {
                cost += abs(packedLight(now, stripe) - before.packedLight(row, stripe)).coerceAtMost(CLIP)
            }
            count++
        }
        // A few rows in common could look the same by chance.
        if (count < maxOf(MIN_ROWS, rows.size / 8)) return null
        return cost.toFloat() / (count * (STRIPES - 2))
    }

    private fun exactCost(before: LumaMap, rows: List<Int>, shift: Int, ignored: Ignored): Float {
        var cost = 0L
        var count = 0
        for (packedRow in rows) {
            val row = packedRow * PACKED_ROWS
            val now = row - shift
            if (now !in 0 until height || !ignored.isFree(now / PACKED_ROWS)) continue
            for (stripe in 1 until STRIPES - 1) {
                cost += abs(light(now, stripe) - before.light(row, stripe)).coerceAtMost(CLIP)
            }
            count++
        }
        return if (count == 0) Float.MAX_VALUE else cost.toFloat() / (count * (STRIPES - 2))
    }

    private fun hasTexture(row: Int): Boolean {
        var darkest = 255
        var brightest = 0
        for (stripe in 1 until STRIPES - 1) {
            val light = packedLight(row, stripe)
            darkest = minOf(darkest, light)
            brightest = maxOf(brightest, light)
        }
        return brightest - darkest > EMPTY_LIGHT
    }

    /**
     * The parts of the screen that say nothing about the app: the bars of the system, the
     * controls of the overlay, the translations drawn over the texts, and what never stops
     * moving, like a video.
     */
    class Ignored(
        height: Int,
        top: Int = 0,
        bottom: Int = 0,
        private val covers: List<Box> = emptyList(),
        private val restless: Set<Int> = emptySet()
    ) {
        private val free = (top + PACKED_ROWS - 1) / PACKED_ROWS until (height - bottom) / PACKED_ROWS

        fun isFree(row: Int): Boolean = row in free

        fun has(cell: Int, row: Int, stripe: Int, width: Int): Boolean {
            if (row !in free || cell in restless) return true
            if (covers.isEmpty()) return false
            val area = Box(
                left = stripe * width / STRIPES.toFloat(),
                top = (row * PACKED_ROWS).toFloat(),
                right = (stripe + 1) * width / STRIPES.toFloat(),
                bottom = ((row + 1) * PACKED_ROWS).toFloat()
            )
            return covers.any { it.touches(area) }
        }
    }

    companion object {
        private const val MIN_ROWS = 12
        private const val CANDIDATES = 4
        private const val CLIP = 48
        private const val GOOD_COST = 7f

        /** @param readRow writes the ARGB colors of a row of pixels in the given array. */
        fun of(width: Int, height: Int, readRow: (Int, IntArray) -> Unit): LumaMap {
            val pixels = IntArray(width)
            val rows = ByteArray(height * STRIPES)
            val sums = IntArray(STRIPES)
            val counts = IntArray(STRIPES) { stripe ->
                (stripe + 1) * width / STRIPES - stripe * width / STRIPES
            }
            for (row in 0 until height) {
                readRow(row, pixels)
                for (stripe in 0 until STRIPES) {
                    var sum = 0
                    for (x in stripe * width / STRIPES until (stripe + 1) * width / STRIPES) {
                        // Green alone is close enough to what the eye sees.
                        sum += pixels[x] shr 8 and 0xFF
                    }
                    sums[stripe] = sum
                }
                for (stripe in 0 until STRIPES) {
                    rows[row * STRIPES + stripe] = (sums[stripe] / counts[stripe].coerceAtLeast(1)).toByte()
                }
            }
            return LumaMap(width, height, rows)
        }
    }
}
