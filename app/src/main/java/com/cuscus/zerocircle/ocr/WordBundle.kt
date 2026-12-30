package com.cuscus.zerocircle.ocr

import android.os.Bundle
import com.cuscus.zerocircle.assist.Box
import com.cuscus.zerocircle.assist.Edges
import com.cuscus.zerocircle.assist.Word

private const val KEY_TEXTS = "texts"
private const val KEY_LINES = "lines"
private const val KEY_BOXES = "boxes"
private const val KEY_EDGES = "edges"
private const val BOX_SIDES = 4

/** Packs words in plain arrays, which are small and quick to send between processes. */
internal fun pack(words: List<Word>): Bundle = Bundle().apply {
    putStringArray(KEY_TEXTS, Array(words.size) { words[it].text })
    putIntArray(KEY_LINES, IntArray(words.size) { words[it].line })
    putFloatArray(KEY_BOXES, packBoxes(words.map { it.box }))
    putFloatArray(KEY_EDGES, packEdges(words))
}

/** Null when the arrays do not match, which would mean a broken answer. */
internal fun unpack(bundle: Bundle): List<Word>? {
    val texts = bundle.getStringArray(KEY_TEXTS) ?: return null
    val lines = bundle.getIntArray(KEY_LINES) ?: return null
    val boxes = unpackBoxes(bundle.getFloatArray(KEY_BOXES)) ?: return null
    if (lines.size != texts.size || boxes.size != texts.size) return null
    val edges = unpackEdges(texts.toList(), bundle.getFloatArray(KEY_EDGES)) ?: return null
    return texts.mapIndexed { index, text -> Word(text, boxes[index], lines[index], edges[index]) }
}

internal fun packBoxes(boxes: List<Box>): FloatArray =
    boxes.flatMap { listOf(it.left, it.top, it.right, it.bottom) }.toFloatArray()

internal fun unpackBoxes(sides: FloatArray?): List<Box>? {
    if (sides == null || sides.size % BOX_SIDES != 0) return null
    return List(sides.size / BOX_SIDES) { index ->
        val at = index * BOX_SIDES
        Box(sides[at], sides[at + 1], sides[at + 2], sides[at + 3])
    }
}

/** Each word takes one place more than its letters. */
internal fun packEdges(words: List<Word>): FloatArray {
    val all = FloatArray(words.sumOf { it.text.length + 1 })
    var at = 0
    for (word in words) {
        for (offset in 0..word.text.length) all[at++] = word.edge(offset)
    }
    return all
}

internal fun unpackEdges(texts: List<String>, all: FloatArray?): List<Edges>? {
    if (all == null || all.size != texts.sumOf { it.length + 1 }) return null
    var at = 0
    return texts.map { text ->
        Edges(all.copyOfRange(at, at + text.length + 1)).also { at += text.length + 1 }
    }
}

/** The shapes of all the lines travel together, with how many there are in each line. */
internal fun unpackShapes(boxes: List<Box>?, counts: IntArray?): List<List<Box>>? {
    if (boxes == null || counts == null || counts.any { it < 0 } || counts.sum() != boxes.size) return null
    var at = 0
    return counts.map { count -> boxes.subList(at, at + count).also { at += count } }
}
