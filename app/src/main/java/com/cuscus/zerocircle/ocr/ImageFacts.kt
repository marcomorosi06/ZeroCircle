package com.cuscus.zerocircle.ocr

import android.graphics.Bitmap

private const val SAMPLES_PER_SIDE = 64

/**
 * Describes an image with a few numbers, to understand why nothing was read in it. An
 * empty or transparent image is recognized, but its content cannot be guessed.
 *
 * @param source the image as Android gave it.
 * @param copy the same image in ordinary memory, as the models receive it.
 */
internal fun imageFacts(source: Bitmap, copy: Bitmap): String {
    var darkest = 255
    var brightest = 0
    var leastOpaque = 255
    var mostOpaque = 0
    for (row in 0 until SAMPLES_PER_SIDE) {
        for (column in 0 until SAMPLES_PER_SIDE) {
            val pixel = copy.getPixel(
                column * copy.width / SAMPLES_PER_SIDE, row * copy.height / SAMPLES_PER_SIDE
            )
            val green = (pixel shr 8) and 0xFF
            val alpha = pixel ushr 24
            darkest = minOf(darkest, green)
            brightest = maxOf(brightest, green)
            leastOpaque = minOf(leastOpaque, alpha)
            mostOpaque = maxOf(mostOpaque, alpha)
        }
    }
    return "Image ${source.width}x${source.height} ${source.config}, ${source.colorSpace?.name}\n" +
        "Light $darkest-$brightest, opacity $leastOpaque-$mostOpaque"
}
