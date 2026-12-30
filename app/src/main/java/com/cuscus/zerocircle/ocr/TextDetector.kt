package com.cuscus.zerocircle.ocr

import kotlin.math.roundToInt

/** @param peak the highest probability of text in the image, from 0 to 1. */
internal class DetectedText(val areas: List<LineArea>, val peak: Float)

/** Finds the lines of text in an image. */
internal class TextDetector {

    fun detect(models: OcrModels): DetectedText {
        val imageWidth = models.imageWidth
        val imageHeight = models.imageHeight
        val scale = minOf(1f, MAX_SIDE.toFloat() / maxOf(imageWidth, imageHeight))
        val map = models.findText(multipleOf32(imageWidth * scale), multipleOf32(imageHeight * scale))
        val areas = findAreas(map.values, map.width, map.height).map { area ->
            LineArea(
                left = (area.left * imageWidth / map.width).coerceIn(0, imageWidth),
                top = (area.top * imageHeight / map.height).coerceIn(0, imageHeight),
                right = (area.right * imageWidth / map.width).coerceIn(0, imageWidth),
                bottom = (area.bottom * imageHeight / map.height).coerceIn(0, imageHeight)
            )
        }
        return DetectedText(
            areas = mergeTouching(areas.filter { it.width > 0 && it.height > 0 }),
            peak = map.values.maxOrNull() ?: 0f
        )
    }

    private fun multipleOf32(size: Float): Int = maxOf(32, (size / 32f).roundToInt() * 32)

    companion object {
        private const val MAX_SIDE = 1280
        private const val PIXEL_THRESHOLD = 0.3f
        private const val AREA_THRESHOLD = 0.5f
        private const val MIN_PIXELS = 4
        private const val MIN_SIDE = 2

        /** The model marks a thinner area than the real text: this grows it back. */
        private const val GROWTH = 1.6f

        /** Groups the pixels that are likely to be text into rectangles. */
        internal fun findAreas(map: FloatArray, width: Int, height: Int): List<LineArea> {
            val isSeen = BooleanArray(width * height)
            // Each pixel enters the stack once at most.
            val stack = IntArray(width * height)
            val areas = mutableListOf<LineArea>()
            for (start in isSeen.indices) {
                if (isSeen[start] || map[start] <= PIXEL_THRESHOLD) continue
                var size = 0
                stack[size++] = start
                isSeen[start] = true
                var left = width
                var right = 0
                var top = height
                var bottom = 0
                var count = 0
                var sum = 0f
                while (size > 0) {
                    val at = stack[--size]
                    val x = at % width
                    val y = at / width
                    left = minOf(left, x)
                    right = maxOf(right, x)
                    top = minOf(top, y)
                    bottom = maxOf(bottom, y)
                    count++
                    sum += map[at]
                    for (ny in maxOf(0, y - 1)..minOf(height - 1, y + 1)) {
                        for (nx in maxOf(0, x - 1)..minOf(width - 1, x + 1)) {
                            val next = ny * width + nx
                            if (!isSeen[next] && map[next] > PIXEL_THRESHOLD) {
                                isSeen[next] = true
                                stack[size++] = next
                            }
                        }
                    }
                }
                val w = right - left + 1
                val h = bottom - top + 1
                if (count < MIN_PIXELS || minOf(w, h) < MIN_SIDE) continue
                if (sum / count < AREA_THRESHOLD) continue
                val margin = (w * h * GROWTH / (2f * (w + h))).roundToInt()
                areas += LineArea(
                    left = maxOf(0, left - margin),
                    top = maxOf(0, top - margin),
                    right = minOf(width, right + 1 + margin),
                    bottom = minOf(height, bottom + 1 + margin)
                )
            }
            return areas
        }

        /** Joins pieces of the same line that overlap, so no word is read twice. */
        internal fun mergeTouching(areas: List<LineArea>): List<LineArea> {
            val merged = areas.toMutableList()
            var index = 0
            while (index < merged.size) {
                val other = (index + 1 until merged.size).firstOrNull {
                    isSameLine(merged[index], merged[it])
                }
                if (other == null) {
                    index++
                } else {
                    val a = merged[index]
                    val b = merged.removeAt(other)
                    merged[index] = LineArea(
                        minOf(a.left, b.left), minOf(a.top, b.top),
                        maxOf(a.right, b.right), maxOf(a.bottom, b.bottom)
                    )
                    // The bigger area can now touch pieces that were already checked.
                    index = 0
                }
            }
            return merged
        }

        private fun isSameLine(a: LineArea, b: LineArea): Boolean {
            val shared = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
            val isAligned = shared > 0.6f * maxOf(a.height, b.height)
            return isAligned && a.left < b.right && b.left < a.right
        }
    }
}
