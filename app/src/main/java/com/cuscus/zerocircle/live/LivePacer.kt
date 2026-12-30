package com.cuscus.zerocircle.live

/** What to do next while the screen is translated as the user scrolls. */
internal sealed interface LiveStep {
    /** Take another picture after this time, unless the user touches the screen before. */
    data class Look(val afterMillis: Long) : LiveStep

    /** The screen stopped: translate it. */
    data object Read : LiveStep

    /** Nothing can change until the user touches the screen. */
    data object Wait : LiveStep
}

/**
 * How long to wait, in milliseconds.
 *
 * @param firstLook after a touch. A scroll is almost never shorter than this.
 * @param nextLook between two pictures of a page that moves.
 * @param checks after the translation, for late changes, less and less often.
 */
internal data class LiveTimes(
    val firstLook: Long = 400,
    val nextLook: Long = 250,
    val checks: List<Long> = listOf(500, 1_000, 2_000, 4_000)
)

/**
 * Decides when to look at the screen. Android tells the overlay only that a finger went
 * down, not when it goes up or how far it moves, so the end of the movement is found by
 * comparing pictures. They are as few as possible: for each one the app has to describe its
 * content, and Android shows a flash on the border of the screen.
 */
internal class LivePacer(private val times: LiveTimes = LiveTimes()) {
    private var isMoving = true
    private var looks = 0
    private var checks = 0

    /** True when the last reading started without waiting for the screen to stop. */
    var isRestless = false
        private set

    /** The user touched the app: the texts are about to move. */
    fun touched(): LiveStep {
        isMoving = true
        isRestless = false
        looks = 0
        return LiveStep.Look(times.firstLook)
    }

    /** @param isSame true when the last two pictures are the same. */
    fun looked(isSame: Boolean): LiveStep {
        if (!isMoving) {
            if (isSame) return nextCheck()
            // The finger was still on the screen, or a page was loading.
            isMoving = true
            looks = 0
            return LiveStep.Look(times.nextLook)
        }
        looks++
        if (isSame) return LiveStep.Read
        // Something like a video never stops: what is around it can be read anyway.
        if (looks >= MAX_LOOKS) {
            isRestless = true
            return LiveStep.Read
        }
        return LiveStep.Look(times.nextLook)
    }

    /** The translation is on the screen. */
    fun shown(): LiveStep {
        isMoving = false
        checks = 0
        return nextCheck()
    }

    private fun nextCheck(): LiveStep {
        val wait = times.checks.getOrNull(checks++) ?: return LiveStep.Wait
        return LiveStep.Look(wait)
    }

    internal companion object {
        const val MAX_LOOKS = 14
    }
}
