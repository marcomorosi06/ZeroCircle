package com.cuscus.zerocircle.ocr

import com.cuscus.zerocircle.assist.Box
import com.cuscus.zerocircle.assist.Word

/** @param lines areas that looked like text, even when nothing could be read there. */
class Reading(val words: List<Word>, val lines: Int, val peak: Float)

/** Reads all the text of a screen, in reading order. */
class ScreenReader(private val detector: TextDetector, private val recognizer: TextRecognizer) {

    fun read(models: OcrModels): Reading {
        val detected = detector.detect(models)
        val areas = inReadingOrder(detected.areas).take(MAX_LINES)
        val words = areas.flatMapIndexed { line, area ->
            recognizer.read(models, area).map { word ->
                Word(
                    text = word.text,
                    box = Box(
                        left = word.left,
                        top = area.top.toFloat(),
                        right = minOf(word.right, area.right.toFloat()),
                        bottom = area.bottom.toFloat()
                    ),
                    line = line
                )
            }
        }
        return Reading(words, areas.size, detected.peak)
    }

    companion object {
        /** Keeps the time and the size of the answer under control on unusual screens. */
        private const val MAX_LINES = 200

        /** Top to bottom, and left to right for areas at about the same height. */
        internal fun inReadingOrder(areas: List<LineArea>): List<LineArea> {
            val rows = mutableListOf<MutableList<LineArea>>()
            for (area in areas.sortedBy { it.top + it.bottom }) {
                val row = rows.lastOrNull()?.takeIf { last ->
                    val first = last.first()
                    (area.top + area.bottom) / 2 in first.top until first.bottom &&
                        (first.top + first.bottom) / 2 in area.top until area.bottom
                }
                if (row == null) rows += mutableListOf(area) else row += area
            }
            return rows.flatMap { row -> row.sortedBy { it.left } }
        }
    }
}
