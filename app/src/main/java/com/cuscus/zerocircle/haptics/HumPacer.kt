package com.cuscus.zerocircle.haptics

/**
 * Decides when the continuous vibration of a moving finger has to start.
 *
 * It waits a moment, so it does not cut the effect of the grab, and then asks for a new
 * vibration only when the last one is about to end.
 */
class HumPacer(
    private val delayMillis: Long = DELAY_MILLIS,
    private val renewMillis: Long = RENEW_MILLIS
) {
    private var movingSince: Long? = null
    private var startedAt: Long? = null

    fun reset() {
        movingSince = null
        startedAt = null
    }

    /** Returns true when a vibration must start after moving by [distance]. */
    fun move(distance: Float, timeMillis: Long): Boolean {
        if (distance <= 0f) return false
        val since = movingSince ?: timeMillis.also { movingSince = it }
        if (timeMillis - since < delayMillis) return false
        val started = startedAt
        if (started != null && timeMillis - started < renewMillis) return false
        startedAt = timeMillis
        return true
    }

    private companion object {
        const val DELAY_MILLIS = 60L
        const val RENEW_MILLIS = 4_000L
    }
}
