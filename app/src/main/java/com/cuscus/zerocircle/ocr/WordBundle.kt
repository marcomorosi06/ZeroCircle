package com.cuscus.zerocircle.ocr

import android.os.Bundle
import com.cuscus.zerocircle.assist.Box
import com.cuscus.zerocircle.assist.Word

private const val KEY_TEXTS = "texts"
private const val KEY_LINES = "lines"
private const val KEY_BOXES = "boxes"
private const val BOX_SIDES = 4

/** Packs words in plain arrays, which are small and quick to send between processes. */
internal fun pack(words: List<Word>): Bundle = Bundle().apply {
    putStringArray(KEY_TEXTS, Array(words.size) { words[it].text })
    putIntArray(KEY_LINES, IntArray(words.size) { words[it].line })
    putFloatArray(
        KEY_BOXES,
        words.flatMap { listOf(it.box.left, it.box.top, it.box.right, it.box.bottom) }.toFloatArray()
    )
}

/** Null when the arrays do not match, which would mean a broken answer. */
internal fun unpack(bundle: Bundle): List<Word>? {
    val texts = bundle.getStringArray(KEY_TEXTS) ?: return null
    val lines = bundle.getIntArray(KEY_LINES) ?: return null
    val sides = bundle.getFloatArray(KEY_BOXES) ?: return null
    if (lines.size != texts.size || sides.size != texts.size * BOX_SIDES) return null
    return texts.mapIndexed { index, text ->
        val at = index * BOX_SIDES
        Word(text, Box(sides[at], sides[at + 1], sides[at + 2], sides[at + 3]), lines[index])
    }
}
