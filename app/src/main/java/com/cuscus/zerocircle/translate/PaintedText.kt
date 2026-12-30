package com.cuscus.zerocircle.translate

import android.graphics.Canvas
import android.graphics.Paint
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.cuscus.zerocircle.assist.Box
import com.cuscus.zerocircle.assist.Edges
import com.cuscus.zerocircle.assist.Word
import com.cuscus.zerocircle.live.LiveText
import kotlin.math.abs

/** A translation ready to be drawn in the place of a paragraph, with the same look. */
internal class PaintedText(
    val paragraph: Paragraph,
    private val layout: StaticLayout,
    private val left: Float,
    private val top: Float,
    private val patch: Box
) : LiveText<PaintedText> {
    private val patchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = paragraph.colors.background }

    override val place: Box get() = paragraph.box
    override val cover: Box get() = patch

    /** Hides the original text. */
    fun drawPatch(canvas: Canvas) {
        val radius = minOf(paragraph.textSize * 0.3f, patch.height / 2f)
        canvas.drawRoundRect(patch.left, patch.top, patch.right, patch.bottom, radius, radius, patchPaint)
    }

    override fun movedBy(dy: Float) = PaintedText(
        paragraph = paragraph.movedBy(dy),
        layout = layout,
        left = left,
        top = top + dy,
        patch = patch.movedBy(0f, dy)
    )

    override fun looksLike(other: PaintedText): Boolean {
        val limit = paragraph.textSize * 0.2f
        return layout.text.toString() == other.layout.text.toString() &&
            abs(left - other.left) < limit && abs(top - other.top) < limit &&
            abs(paragraph.textSize - other.paragraph.textSize) < limit
    }

    fun drawText(canvas: Canvas) {
        canvas.save()
        canvas.translate(left, top)
        layout.draw(canvas)
        canvas.restore()
    }

    /** The translated words with their position, so that they can be selected and copied. */
    fun words(firstLine: Int): List<Word> = (0 until layout.lineCount).flatMap { line ->
        val start = layout.getLineStart(line)
        val end = layout.getLineEnd(line)
        WORD.findAll(layout.text.subSequence(start, end)).map { match ->
            val from = layout.getPrimaryHorizontal(start + match.range.first)
            val next = start + match.range.last + 1
            // After the last letter of a line, Android already answers for the next one.
            val to = when {
                next < end || line == layout.lineCount - 1 -> layout.getPrimaryHorizontal(next)
                layout.getParagraphDirection(line) == Layout.DIR_RIGHT_TO_LEFT -> layout.getLineLeft(line)
                else -> layout.getLineRight(line)
            }
            val box = Box(
                left = left + minOf(from, to),
                top = top + layout.getLineTop(line),
                right = left + maxOf(from, to),
                bottom = top + layout.getLineBottom(line)
            )
            val edges = FloatArray(match.value.length + 1) { offset ->
                when (offset) {
                    0 -> left + from
                    match.value.length -> left + to
                    else -> left + layout.getPrimaryHorizontal(start + match.range.first + offset)
                }
            }
            Word(match.value, box, firstLine + line, Edges(edges))
        }.toList()
    }

    companion object {
        private val WORD = Regex("\\S+")
        private const val SMALLEST = 0.6f
        private const val SHRINK = 0.95f

        /** @param room the area that the translation can take without covering anything. */
        fun of(paragraph: Paragraph, text: String, room: Box): PaintedText {
            val margin = paragraph.textSize * 0.1f
            val width = (room.width - margin).toInt().coerceAtLeast(1)
            var size = paragraph.textSize
            var layout = layout(text, size, width, paragraph.colors.text)
            while (size > paragraph.textSize * SMALLEST && !fits(layout, room, width)) {
                size *= SHRINK
                layout = layout(text, size, width, paragraph.colors.text)
            }
            val box = paragraph.box
            val height = maxOf(box.height, layout.height.toFloat())
            val left = box.left + margin
            val lines = 0 until layout.lineCount
            // The box of the original is a little tight: this also hides the edge of its letters.
            val side = paragraph.textSize * 0.25f
            val patch = Box(
                left = minOf(box.left, left + lines.minOf { layout.getLineLeft(it) }) - side,
                top = box.top,
                right = maxOf(box.right, left + lines.maxOf { layout.getLineRight(it) }) + side,
                bottom = box.top + height
            )
            return PaintedText(
                paragraph, layout, left, box.top + (height - layout.height) / 2f, patch
            )
        }

        private fun fits(layout: StaticLayout, room: Box, width: Int): Boolean =
            layout.height <= room.height &&
                WORD.findAll(layout.text).all { layout.paint.measureText(it.value) <= width }

        private fun layout(text: String, size: Float, width: Int, color: Int): StaticLayout {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size
                this.color = color
            }
            return StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setIncludePad(false)
                .build()
        }
    }
}

/** All the patches come first: lines are so close that one could cover the next text. */
internal fun Canvas.drawTranslation(texts: List<PaintedText>) {
    texts.forEach { it.drawPatch(this) }
    texts.forEach { it.drawText(this) }
}
