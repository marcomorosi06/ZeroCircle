package com.cuscus.zerocircle.assist

import java.text.Normalizer

/** Width of the characters from "!" to "~" in Roboto, in hundredths of the text size. */
private val ASCII = intArrayOf(
    26, 32, 62, 56, 73, 62, 17, 34, 35, 43, 57, 20, 28, 26, 41, 56, 56, 56, 56, 56, 56, 56, 56, 56,
    56, 24, 21, 51, 55, 52, 47, 90, 65, 62, 65, 66, 57, 55, 68, 71, 27, 55, 63, 54, 87, 71, 69, 63,
    69, 62, 59, 60, 65, 64, 89, 63, 60, 60, 27, 41, 27, 42, 45, 31, 54, 56, 52, 56, 53, 35, 56, 55,
    24, 24, 51, 24, 88, 55, 57, 56, 57, 34, 52, 33, 55, 48, 75, 50, 47, 50, 34, 24, 34, 68
)
private const val FIRST = '!'
private const val SPACE = 25
private const val USUAL = 56

/** Chinese, Japanese and Korean characters fill a square. */
internal const val WIDE = 100
private const val FIRST_WIDE = 0x2E80

/** Typical width of a character, in hundredths of the text size. */
internal fun letterWidth(letter: Char): Int = when {
    letter == ' ' -> SPACE
    letter in FIRST..'~' -> ASCII[letter - FIRST]
    letter.isLowSurrogate() || Character.getType(letter) == Character.NON_SPACING_MARK.toInt() -> 0
    letter.code >= FIRST_WIDE -> WIDE
    else -> {
        // An accent does not change the width of its letter.
        val base = Normalizer.normalize(letter.toString(), Normalizer.Form.NFD).first()
        if (base in FIRST..'~') ASCII[base - FIRST] else USUAL
    }
}

internal fun textWidth(text: String): Int = text.sumOf { letterWidth(it) }

/** Spreads the letters between the two sides of a word. The order of the sides matters. */
internal fun letterEdges(text: String, start: Float, end: Float): Edges {
    val total = textWidth(text).coerceAtLeast(1)
    var done = 0
    return Edges(
        FloatArray(text.length + 1) { index ->
            if (index > 0) done += letterWidth(text[index - 1])
            start + (end - start) * done / total
        }
    )
}
