package com.cuscus.zerocircle.assist

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import com.cuscus.zerocircle.haptics.GrainPacer
import com.cuscus.zerocircle.haptics.Haptics
import com.cuscus.zerocircle.assist.Box as ScreenBox

internal enum class TouchResult { DRAWN, TAPPED, CANCELED }

/** What happens to one finger, from the first touch to the last one. */
internal interface TouchListener {
    /** Returns true when the finger grabbed something, which then moves at once. */
    fun onDown(point: Offset): Boolean

    /** The finger stayed in the same place. Returns false when there is nothing to hold there. */
    fun onHold(point: Offset): Boolean

    /** The finger left its place. */
    fun onStart(point: Offset)

    /** Every point of the movement, also those between two frames. */
    fun onDrag(point: Offset)
    fun onMove(point: Offset, timeMillis: Long)
    fun onEnd(result: TouchResult)
}

/**
 * Follows one finger from the first touch, so the light appears at once. A touch that stays
 * in place is a tap or, when it is long, a hold. Any other movement is a drawing.
 */
internal suspend fun PointerInputScope.detectTouches(listener: TouchListener) = awaitEachGesture {
    val down = awaitFirstDown()
    down.consume()
    val isGrabbed = listener.onDown(down.position)
    var result = TouchResult.CANCELED
    try {
        val slop = viewConfiguration.touchSlop
        val first = if (isGrabbed) {
            awaitFirst(down, slop * GRABBED_SLOP, listener)
        } else {
            withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                awaitFirst(down, slop, listener)
            } ?: if (listener.onHold(down.position)) FirstMove.HELD else awaitFirst(down, slop, listener)
        }
        if (first == FirstMove.UP) result = TouchResult.TAPPED
        if (first == FirstMove.MOVED) listener.onStart(down.position)
        if (first == FirstMove.MOVED || first == FirstMove.HELD) {
            val isCompleted = drag(down.id) { change ->
                // Points between two frames keep fast strokes round.
                change.historical.forEach { listener.onDrag(it.position) }
                listener.onDrag(change.position)
                listener.onMove(change.position, change.uptimeMillis)
                change.consume()
            }
            if (isCompleted) result = TouchResult.DRAWN
        }
    } finally {
        // Also runs when the gesture is interrupted, so the light never stays on.
        listener.onEnd(result)
    }
}

/** A handle follows the finger almost at once. */
private const val GRABBED_SLOP = 0.25f

private enum class FirstMove { MOVED, HELD, UP, LOST }

private suspend fun AwaitPointerEventScope.awaitFirst(
    down: PointerInputChange,
    slop: Float,
    listener: TouchListener
): FirstMove {
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return FirstMove.LOST
        change.consume()
        if (!change.pressed) return FirstMove.UP
        listener.onMove(change.position, change.uptimeMillis)
        if ((change.position - down.position).getDistance() > slop) return FirstMove.MOVED
    }
}

/** Sizes that depend on the density of the screen, in pixels. */
internal class TouchSizes(
    val minCrop: Float,
    val reach: Float,
    val tapReach: Float,
    val handleRadius: Float,
    val inkStep: Float
)

/**
 * Turns the movements of the finger into a drawing, a selection or a change of the one that
 * is already there. Its state is read only while drawing, never to compose the screen again.
 */
internal class OverlayTouch(
    private val screen: CapturedScreen,
    private val haptics: Haptics,
    private val sizes: TouchSizes,
    private val inkGrain: GrainPacer,
    private val cropGrain: GrainPacer,
    private val onReadFirst: (Offset) -> Unit
) : TouchListener {
    /** Position of the overlay on the screen, and its size. */
    var origin by mutableStateOf(Offset.Zero)
    var bounds by mutableStateOf(ScreenBox(0f, 0f, 0f, 0f))

    var finger by mutableStateOf(Offset.Zero)
        private set
    var isInking by mutableStateOf(false)
        private set
    var isDragging by mutableStateOf(false)
        private set

    /** True after the first touch, when the user already knows what to do. */
    var isUsed by mutableStateOf(false)
        private set

    /** Where the magnifier looks, in overlay coordinates, or null when it is not needed. */
    var magnified by mutableStateOf<Offset?>(null)
        private set

    private var cropHandle: CropHandle? = null
    private var startCrop = ScreenBox(0f, 0f, 0f, 0f)
    private var grab = Offset.Zero
    private var isAtWall = false

    /** Set while an end of the text selection moves. */
    private var textDrag: HandleDrag? = null
    private var toText = Offset.Zero

    /** The first word of a selection made by holding a text and moving. */
    private var heldWord: Int? = null

    fun reset() {
        isInking = false
        isDragging = false
        isUsed = false
        magnified = null
    }

    override fun onDown(point: Offset): Boolean {
        val onScreen = point + origin
        isUsed = true
        finger = point
        grab = point
        isAtWall = false
        heldWord = null
        inkGrain.reset()
        cropGrain.reset()
        val end = screen.selection?.let { textEndAt(it, screen.words, onScreen) }
        textDrag = end?.let { HandleDrag(it.fixed, it.moving) }
        toText = end?.let { it.anchor - onScreen } ?: Offset.Zero
        val crop = screen.region
        cropHandle = crop?.let { cropHandleAt(it, onScreen.x, onScreen.y, sizes.reach) }
        startCrop = crop ?: startCrop
        val isGrabbed = textDrag != null || cropHandle != null
        isInking = !isGrabbed
        if (!isGrabbed && screen.isReading) onReadFirst(onScreen)
        return isGrabbed
    }

    override fun onHold(point: Offset): Boolean {
        val onScreen = point + origin
        val word = wordAt(screen.words, onScreen.x, onScreen.y, sizes.tapReach) ?: return false
        haptics.hold()
        screen.select(TextSelection.of(word, word, screen.words))
        heldWord = word
        isInking = false
        isDragging = true
        magnify(point, word)
        return true
    }

    override fun onStart(point: Offset) {
        isDragging = true
        if (textDrag != null || cropHandle != null) {
            haptics.grab()
            // The stroke already became a rectangle.
            screen.stroke.clear()
        } else {
            haptics.drawStart()
            screen.clearSelection()
            screen.stroke.add(point)
        }
    }

    override fun onMove(point: Offset, timeMillis: Long) {
        val distance = (point - finger).getDistance()
        finger = point
        if (!isDragging || isAtWall || textDrag != null || heldWord != null) return
        if (haptics.glide(distance)) return
        val grain = if (cropHandle == null) inkGrain else cropGrain
        if (grain.move(distance, timeMillis)) haptics.grain()
    }

    override fun onDrag(point: Offset) {
        when {
            heldWord != null -> extendWords(point)
            textDrag != null -> moveTextEnd(point)
            cropHandle != null -> resize(point)
            else -> {
                // Points closer than this change nothing in the drawing.
                val last = screen.stroke.lastOrNull()
                if (last == null || (point - last).getDistance() >= sizes.inkStep) screen.stroke.add(point)
            }
        }
    }

    private fun extendWords(point: Offset) {
        val first = heldWord ?: return
        val onScreen = point + origin
        val last = nearestWord(screen.words, onScreen.x, onScreen.y) ?: return
        update(TextSelection.of(first, last, screen.words))
        magnify(point, last)
    }

    private fun moveTextEnd(point: Offset) {
        val aim = point + origin + toText
        val place = textPointAt(screen.words, aim.x, aim.y) ?: return
        textDrag?.moveTo(place, screen.words)?.let(::update)
        magnify(point + toText, place.word)
    }

    private fun update(selection: TextSelection) {
        if (selection == screen.selection) return
        haptics.step()
        screen.selection = selection
    }

    /** The magnifier stays on the line of the word, whatever the height of the finger. */
    private fun magnify(point: Offset, word: Int) {
        val box = screen.words.getOrNull(word)?.box ?: return
        magnified = Offset(point.x, (box.top + box.bottom) / 2f - origin.y)
    }

    private fun resize(point: Offset) {
        val handle = cropHandle ?: return
        val move = point - grab
        val crop = dragCrop(startCrop, handle, move.x, move.y, bounds, sizes.minCrop)
        val isBlocked = isCropBlocked(startCrop, handle, move.x, move.y, crop)
        if (isBlocked && !isAtWall) {
            haptics.glideEnd()
            haptics.wall()
        }
        isAtWall = isBlocked
        screen.region = crop
    }

    override fun onEnd(result: TouchResult) {
        val wasDrawing = textDrag == null && cropHandle == null && heldWord == null
        isInking = false
        isDragging = false
        magnified = null
        haptics.glideEnd()
        when (result) {
            TouchResult.DRAWN -> if (wasDrawing) finishStroke() else haptics.release()
            TouchResult.TAPPED -> tap(finger + origin)
            TouchResult.CANCELED -> when {
                cropHandle != null -> screen.region = startCrop
                wasDrawing -> screen.clearSelection()
            }
        }
        textDrag = null
        cropHandle = null
        heldWord = null
    }

    private fun finishStroke() {
        val points = screen.stroke.map { it.x + origin.x to it.y + origin.y }
        when (val intent = strokeIntent(points, screen.words)) {
            is StrokeIntent.Text -> {
                haptics.pick()
                screen.select(intent.selection)
            }

            is StrokeIntent.Area -> if (screen.picture == null) {
                // Without an image there is nothing to cut.
                haptics.release()
                screen.clearSelection()
            } else {
                screen.select(fitCrop(intent.box, bounds, sizes.minCrop))
            }

            null -> screen.clearSelection()
        }
    }

    private fun tap(point: Offset) {
        val index = wordAt(screen.words, point.x, point.y, sizes.tapReach)
        val isWaiting = screen.pendingLines.any { it.distanceTo(point.x, point.y) <= sizes.tapReach }
        if (index == null && (isWaiting || screen.isReading && screen.words.isEmpty())) {
            haptics.click()
            screen.clearSelection()
            screen.pendingTap = point
        } else {
            pick(index, point)
        }
    }

    /** Selects the text under the finger, which also removes the rectangle. */
    private fun pick(index: Int?, point: Offset) {
        if (index != null) {
            haptics.pick()
            val words = screen.words
            screen.select(screen.selection?.grownAt(index, words) ?: TextSelection.of(index, index, words))
        } else if (screen.region?.contains(point.x, point.y) != true) {
            if (screen.hasSelection) haptics.release()
            screen.clearSelection()
        }
    }

    /** A tap made before the text was read is answered as soon as that line is ready. */
    fun answerPendingTap() {
        val point = screen.pendingTap ?: return
        val index = wordAt(screen.words, point.x, point.y, sizes.tapReach)
        val isWaiting = screen.isReading &&
            (screen.pendingLines.isEmpty() || screen.pendingLines.any { it.distanceTo(point.x, point.y) <= sizes.tapReach })
        if (index == null && isWaiting) return
        screen.pendingTap = null
        pick(index, point)
    }

    /**
     * @param anchor point of the text that the handle marks.
     * @param moving the end of the selection that the handle moves, [fixed] the other one.
     */
    private class TextEnd(val anchor: Offset, val moving: TextPoint, val fixed: TextPoint)

    /** Finds the handle of the text selection near the finger. The closest one wins. */
    private fun textEndAt(selection: TextSelection, words: List<Word>, point: Offset): TextEnd? {
        val first = words.getOrNull(selection.start.word) ?: return null
        val last = words.getOrNull(selection.end.word) ?: return null
        val startX = first.edge(selection.start.offset)
        val endX = last.edge(selection.end.offset)
        val radius = sizes.handleRadius
        val toStart = (point - Offset(startX - radius, first.box.bottom + radius)).getDistance()
        val toEnd = (point - Offset(endX + radius, last.box.bottom + radius)).getDistance()
        return when {
            minOf(toStart, toEnd) > sizes.reach -> null
            toStart < toEnd -> TextEnd(
                Offset(startX, (first.box.top + first.box.bottom) / 2f), selection.start, selection.end
            )

            else -> TextEnd(
                Offset(endX, (last.box.top + last.box.bottom) / 2f), selection.end, selection.start
            )
        }
    }
}
