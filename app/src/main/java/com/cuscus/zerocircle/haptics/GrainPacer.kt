package com.cuscus.zerocircle.haptics

/**
 * Decides when a moving finger should feel the next tick.
 *
 * Ticks follow the distance, so the stroke feels like a textured surface. A minimum
 * time between them keeps fast movements crisp instead of turning into a buzz.
 */
class GrainPacer(private val step: Float, private val minGapMillis: Long = MIN_GAP_MILLIS) {
    private var travelled = 0f
    private var lastTick: Long? = null

    fun reset() {
        travelled = 0f
        lastTick = null
    }

    /** Returns true when a tick is due after moving by [distance]. */
    fun move(distance: Float, timeMillis: Long): Boolean {
        travelled += distance
        if (travelled < step) return false
        val last = lastTick
        if (last != null && timeMillis - last < minGapMillis) return false
        // Drop the surplus: ticks skipped in a fast movement must not come later.
        travelled %= step
        lastTick = timeMillis
        return true
    }

    private companion object {
        const val MIN_GAP_MILLIS = 32L
    }
}
