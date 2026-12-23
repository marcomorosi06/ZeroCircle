package com.cuscus.zerocircle.assist

import kotlin.math.hypot
import kotlin.math.roundToInt

/** The part of the selection held by the finger. Factors say which sides follow it. */
enum class CropHandle(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    MOVE(1, 1, 1, 1),
    LEFT(1, 0, 0, 0),
    TOP(0, 1, 0, 0),
    RIGHT(0, 0, 1, 0),
    BOTTOM(0, 0, 0, 1),
    TOP_LEFT(1, 1, 0, 0),
    TOP_RIGHT(0, 1, 1, 0),
    BOTTOM_LEFT(1, 0, 0, 1),
    BOTTOM_RIGHT(0, 0, 1, 1)
}

/** Area of a bitmap, in whole pixels. */
data class PixelArea(val x: Int, val y: Int, val width: Int, val height: Int)

/**
 * Finds what a finger at the given point would grab, or null when it is far away.
 *
 * Corners win over sides, and sides over the inside. On a small selection the center
 * always moves it, even when a corner is within [reach].
 */
fun cropHandleAt(box: Box, x: Float, y: Float, reach: Float): CropHandle? {
    val centerX = (box.left + box.right) / 2f
    val centerY = (box.top + box.bottom) / 2f
    val points = listOf(
        listOf(
            CropHandle.TOP_LEFT to hypot(x - box.left, y - box.top),
            CropHandle.TOP_RIGHT to hypot(x - box.right, y - box.top),
            CropHandle.BOTTOM_LEFT to hypot(x - box.left, y - box.bottom),
            CropHandle.BOTTOM_RIGHT to hypot(x - box.right, y - box.bottom)
        ),
        listOf(
            CropHandle.LEFT to distanceToSide(x, y, box.left, box.top, box.bottom),
            CropHandle.RIGHT to distanceToSide(x, y, box.right, box.top, box.bottom),
            CropHandle.TOP to distanceToSide(y, x, box.top, box.left, box.right),
            CropHandle.BOTTOM to distanceToSide(y, x, box.bottom, box.left, box.right)
        )
    )
    val isInside = box.contains(x, y)
    val toCenter = hypot(x - centerX, y - centerY)
    for (group in points) {
        val (handle, distance) = group.minBy { it.second }
        if (distance <= reach && !(isInside && toCenter < distance)) return handle
    }
    return if (isInside) CropHandle.MOVE else null
}

/** Distance from a side placed at [side], which runs from [start] to [end]. */
private fun distanceToSide(across: Float, along: Float, side: Float, start: Float, end: Float) =
    if (along in start..end) kotlin.math.abs(across - side) else Float.MAX_VALUE

/** Result of dragging [handle] from the [start] position, kept inside [bounds]. */
fun dragCrop(
    start: Box,
    handle: CropHandle,
    dx: Float,
    dy: Float,
    bounds: Box,
    minSize: Float
): Box {
    if (handle == CropHandle.MOVE) {
        val x = dx.coerceBetween(bounds.left - start.left, bounds.right - start.right)
        val y = dy.coerceBetween(bounds.top - start.top, bounds.bottom - start.bottom)
        return Box(start.left + x, start.top + y, start.right + x, start.bottom + y)
    }
    return Box(
        left = if (handle.left == 0) start.left else
            (start.left + dx).coerceBetween(bounds.left, start.right - minSize),
        top = if (handle.top == 0) start.top else
            (start.top + dy).coerceBetween(bounds.top, start.bottom - minSize),
        right = if (handle.right == 0) start.right else
            (start.right + dx).coerceBetween(start.left + minSize, bounds.right),
        bottom = if (handle.bottom == 0) start.bottom else
            (start.bottom + dy).coerceBetween(start.top + minSize, bounds.bottom)
    )
}

/** True when a drag wanted to go further than [result], which stopped at a limit. */
fun isCropBlocked(start: Box, handle: CropHandle, dx: Float, dy: Float, result: Box): Boolean {
    val wanted = Box(
        left = start.left + handle.left * dx,
        top = start.top + handle.top * dy,
        right = start.right + handle.right * dx,
        bottom = start.bottom + handle.bottom * dy
    )
    return wanted != result
}

/** Makes the box at least [minSize] wide and tall, then keeps it inside [bounds]. */
fun fitCrop(box: Box, bounds: Box, minSize: Float): Box {
    val width = maxOf(box.width, minSize).coerceAtMost(bounds.width)
    val height = maxOf(box.height, minSize).coerceAtMost(bounds.height)
    val left = ((box.left + box.right - width) / 2f)
        .coerceBetween(bounds.left, bounds.right - width)
    val top = ((box.top + box.bottom - height) / 2f)
        .coerceBetween(bounds.top, bounds.bottom - height)
    return Box(left, top, left + width, top + height)
}

/** Converts screen pixels to bitmap pixels, or null when nothing is left to save. */
fun toPixelArea(box: Box, scale: Float, imageWidth: Int, imageHeight: Int): PixelArea? {
    val left = (box.left * scale).roundToInt().coerceIn(0, imageWidth)
    val top = (box.top * scale).roundToInt().coerceIn(0, imageHeight)
    val right = (box.right * scale).roundToInt().coerceIn(0, imageWidth)
    val bottom = (box.bottom * scale).roundToInt().coerceIn(0, imageHeight)
    if (right <= left || bottom <= top) return null
    return PixelArea(left, top, right - left, bottom - top)
}

/** Like coerceIn, but it does not fail when the range is empty. */
private fun Float.coerceBetween(low: Float, high: Float): Float = maxOf(low, minOf(this, high))
