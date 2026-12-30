package com.cuscus.zerocircle.assist

/**
 * Where to put the actions of a selection. Above it when there is room, as Android does,
 * then below it, and inside it only when it takes almost the whole screen.
 *
 * @param area the selection, and [room] the part of the overlay that can be used.
 * @param gap distance from the selection.
 * @param handles space taken by the handles under the selection.
 * @return the top left corner.
 */
internal fun placeBar(
    area: Box,
    room: Box,
    width: Float,
    height: Float,
    gap: Float,
    handles: Float
): Pair<Float, Float> {
    val left = ((area.left + area.right - width) / 2f)
        .coerceAtMost(room.right - width)
        .coerceAtLeast(room.left)
    val above = area.top - gap - height
    val below = area.bottom + handles + gap
    val top = when {
        above >= room.top -> above
        below + height <= room.bottom -> below
        else -> (minOf(area.bottom, room.bottom) - gap - height).coerceAtLeast(room.top)
    }
    return left to top
}
