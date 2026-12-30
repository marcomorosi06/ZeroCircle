package com.cuscus.zerocircle.ocr

/** An area of the image, in whole pixels. Right and bottom are excluded. */
data class LineArea(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

/** How likely each point of the image is to be text, row by row. */
class TextMap(val values: FloatArray, val width: Int, val height: Int)

/** The most likely character at each step of a line, from left to right. */
class LineSteps(val characters: IntArray, val confidence: FloatArray)

/** The trained models, already bound to one image. All the heavy work happens there. */
internal interface OcrModels {
    val imageWidth: Int
    val imageHeight: Int

    /** The pixels, to find the exact place of the letters. */
    val brightness: Brightness

    /** @param width size given to the detector, a multiple of 32 like [height]. */
    fun findText(width: Int, height: Int): TextMap

    /** @param width width of the line after resizing it to the height of the model. */
    fun readLine(area: LineArea, width: Int, height: Int): LineSteps
}
