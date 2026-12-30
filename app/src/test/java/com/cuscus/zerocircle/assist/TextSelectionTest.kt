package com.cuscus.zerocircle.assist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TextSelectionTest {
    /** Each letter is 10 pixels wide and each line is 50 pixels high. */
    private fun lines(vararg lines: String, left: Float = 0f): List<Word> = lines.flatMapIndexed { line, text ->
        var x = left
        text.split(' ').map { word ->
            val width = word.length * 10f
            Word(word, Box(x, line * 50f, x + width, line * 50f + 40f), line).also { x += width + 10f }
        }
    }

    private val words = lines("The quick fox", "jumps over", "the lazy dog")

    private fun select(first: Int, last: Int = first) = TextSelection.of(first, last, words)

    @Test
    fun tapsGrowFromWordToLineToTextAndBack() {
        val word = select(1)
        assertEquals("quick", word.textOf(words))
        val line = word.grownAt(1, words)
        assertEquals("The quick fox", line.textOf(words))
        val text = line.grownAt(1, words)
        assertEquals("The quick fox\njumps over\nthe lazy dog", text.textOf(words))
        assertEquals("quick", text.grownAt(1, words).textOf(words))
    }

    @Test
    fun aTapElsewhereStartsAgain() {
        assertEquals("over", select(0, 2).grownAt(4, words).textOf(words))
    }

    @Test
    fun aTitleIsNotPartOfTheTextBelow() {
        val title = Word("Big", Box(0f, 0f, 200f, 90f), 0)
        val body = Word("small", Box(0f, 100f, 100f, 130f), 1)
        val all = listOf(title, body)
        assertEquals("Big", TextSelection.of(0, 0, all).grownAt(0, all).textOf(all))
    }

    @Test
    fun cutsTheFirstAndTheLastWord() {
        val selection = TextSelection(TextPoint(1, 2), TextPoint(3, 3))
        assertEquals("ick fox\njum", selection.textOf(words))
        val first = selection.wordsOf(words).first()
        assertEquals(60f, first.box.left, 0.01f)
        assertEquals(90f, first.box.right, 0.01f)
    }

    @Test
    fun cutWordsKeepTheirLetters() {
        val word = Word("wide", Box(0f, 0f, 100f, 40f), 0, Edges(floatArrayOf(0f, 60f, 70f, 85f, 100f)))
        val part = TextSelection(TextPoint(0, 1), TextPoint(0, 3)).wordsOf(listOf(word)).single()
        assertEquals("id", part.text)
        assertEquals(Edges(floatArrayOf(60f, 70f, 85f)), part.edges)
        assertEquals(Box(60f, 0f, 85f, 40f), part.box)
    }

    @Test
    fun theHandleGrowsByWords() {
        val drag = HandleDrag(fixed = TextPoint(0, 0), start = TextPoint(0, 3))
        // One letter inside the next word is not enough, half of it is.
        assertEquals("The", drag.moveTo(TextPoint(1, 1), words)?.textOf(words))
        assertEquals("The quick", drag.moveTo(TextPoint(1, 3), words)?.textOf(words))
        assertEquals("The quick", drag.moveTo(TextPoint(1, 4), words)?.textOf(words))
    }

    @Test
    fun theHandleGoesBackByLetters() {
        val drag = HandleDrag(fixed = TextPoint(0, 0), start = TextPoint(0, 3))
        drag.moveTo(TextPoint(1, 4), words)
        // A trembling finger changes nothing.
        assertEquals("The quick", drag.moveTo(TextPoint(1, 3), words)?.textOf(words))
        assertEquals("The qu", drag.moveTo(TextPoint(1, 2), words)?.textOf(words))
        assertEquals("The qui", drag.moveTo(TextPoint(1, 3), words)?.textOf(words))
        // The next word is taken as a whole again.
        assertEquals("The quick fox", drag.moveTo(TextPoint(2, 2), words)?.textOf(words))
    }

    @Test
    fun theFirstHandleWorksInTheSameWay() {
        val end = TextPoint(4, 4)
        val drag = HandleDrag(fixed = end, start = TextPoint(4, 0))
        assertEquals("over", drag.moveTo(TextPoint(3, 4), words)?.textOf(words))
        assertEquals("jumps over", drag.moveTo(TextPoint(3, 2), words)?.textOf(words))
        drag.moveTo(TextPoint(3, 3), words)
        assertEquals("s over", drag.moveTo(TextPoint(3, 4), words)?.textOf(words))
    }

    @Test
    fun theHandlesCanCross() {
        val drag = HandleDrag(fixed = TextPoint(2, 0), start = TextPoint(2, 3))
        assertNull(drag.moveTo(TextPoint(2, 0), words))
        assertEquals("quick", drag.moveTo(TextPoint(1, 1), words)?.textOf(words))
        assertEquals("fox", drag.moveTo(TextPoint(2, 3), words)?.textOf(words))
    }

    @Test
    fun theSelectionStaysOnTheSameWordsAfterABetterReading() {
        val old = lines("jumps over", "the lazy dog")
        val new = lines("The quick fox", "jumps over", "the lazy dog")
        val moved = old.map { word -> word.copy(box = word.box.movedBy(0f, 50f), line = word.line + 1) }
        val selection = TextSelection(TextPoint(1, 1), TextPoint(3, 2))
        assertEquals("ver\nthe la", selection.textOf(moved))
        assertEquals("ver\nthe la", selection.movedTo(moved, new)?.textOf(new))
    }

    @Test
    fun theSelectionFollowsAWordThatWasCorrected() {
        val old = lines("he1lo there")
        val new = lines("hello there")
        assertEquals("hello", TextSelection.of(0, 0, old).movedTo(old, new)?.textOf(new))
        assertNull(TextSelection.of(0, 0, old).movedTo(old, emptyList()))
    }

    @Test
    fun aHighlightTakesTheWordsUnderIt() {
        val stroke = (0..20).map { 45f + it * 6f to 20f + it % 3 }
        assertEquals("quick fox", (strokeIntent(stroke, words) as StrokeIntent.Text).selection.textOf(words))
    }

    @Test
    fun aFastHighlightWithFewPointsWorksToo() {
        val stroke = listOf(2f to 70f, 118f to 72f)
        assertEquals("jumps over", (strokeIntent(stroke, words) as StrokeIntent.Text).selection.textOf(words))
    }

    @Test
    fun aLineUnderTheTextIsAHighlight() {
        val stroke = (0..10).map { it * 10f to 95f }
        assertEquals("jumps over", (strokeIntent(stroke, words) as StrokeIntent.Text).selection.textOf(words))
    }

    private fun circle(box: Box) = (0..40).map {
        val angle = it / 40.0 * 2 * Math.PI
        val x = (box.left + box.right) / 2 + box.width / 2 * Math.cos(angle)
        val y = (box.top + box.bottom) / 2 + box.height / 2 * Math.sin(angle)
        x.toFloat() to y.toFloat()
    }

    @Test
    fun aCircleAroundTextSelectsIt() {
        val stroke = circle(Box(-5f, 45f, 125f, 145f))
        val intent = strokeIntent(stroke, words) as StrokeIntent.Text
        assertEquals("jumps over\nthe lazy dog", intent.selection.textOf(words))
    }

    private fun Box.rounded() = Box(
        Math.round(left).toFloat(), Math.round(top).toFloat(),
        Math.round(right).toFloat(), Math.round(bottom).toFloat()
    )

    @Test
    fun aCircleAroundAPictureIsAnImage() {
        // The caption is only a small part of the circle.
        val caption = listOf(Word("caption", Box(200f, 500f, 300f, 530f), 0))
        val intent = strokeIntent(circle(Box(100f, 100f, 500f, 550f)), caption) as StrokeIntent.Area
        assertEquals(Box(100f, 100f, 500f, 550f), intent.box.rounded())
        assertNull(strokeIntent(listOf(1f to 1f), caption))
    }
}
