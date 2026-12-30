package com.cuscus.zerocircle.live

import com.cuscus.zerocircle.assist.Box
import com.cuscus.zerocircle.assist.ScreenSight
import com.cuscus.zerocircle.translate.TranslateFailure
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** A translation that is drawn over the screen. */
internal interface LiveText<T> {
    /** Where the original text is, and the area that the translation covers. */
    val place: Box
    val cover: Box

    fun movedBy(dy: Float): T

    /** True when the user would not see a difference between the two. */
    fun looksLike(other: T): Boolean
}

/** The translations that the user sees. */
internal interface LiveStage<T> {
    val shown: List<T>

    /** True while the page moves under the translations, which would be in the wrong place. */
    var isMoving: Boolean
    var isWorking: Boolean
    var failure: TranslateFailure?

    /** All at once, without a moment in which there are none. */
    fun replace(texts: List<T>)
    fun add(texts: List<T>)
}

/** What the live translation needs from the overlay. */
internal interface LiveHost<T> {
    /** Controls of the overlay, in screen pixels: they are visible in every picture. */
    val controls: List<Box>

    /** Height of the system bars, in screen pixels. */
    val topBar: Int
    val bottomBar: Int

    /** A new picture of the screen, or null when Android does not give it. */
    suspend fun look(): ScreenPicture?

    /** Reads and translates a picture. New texts are given in groups, the first one at once. */
    suspend fun translate(
        picture: ScreenPicture,
        onTexts: (texts: List<T>, isFirst: Boolean) -> Unit
    ): TranslateFailure?

    fun onSight(sight: ScreenSight)
}

/**
 * Keeps the translation in place while the user goes on using the app. The touches go to the
 * app, not to the overlay: it only knows that there was one, then it hides the translations,
 * waits for the page to stop and puts them back where the texts went.
 */
internal class LiveTranslation<T : LiveText<T>>(
    private val host: LiveHost<T>,
    private val stage: LiveStage<T>,
    private val times: LiveTimes = LiveTimes()
) {
    private val touches = Channel<Unit>(Channel.CONFLATED)

    /** The last picture, and the last one that was translated. */
    private var seen: ScreenPicture? = null
    private var read: ScreenPicture? = null

    /** False when the last translation was interrupted by a touch. */
    private var isComplete = true
    private var restless: Set<Int> = emptySet()

    /** The user touched the app under the overlay. */
    fun onTouch() {
        touches.trySend(Unit)
    }

    /** Runs until it is canceled. @param first the picture whose translation is on the screen. */
    suspend fun run(first: ScreenPicture?): Nothing {
        val pacer = LivePacer(times)
        seen = first
        read = first
        isComplete = first != null
        restless = emptySet()
        // A touch of the last time says nothing about this one.
        touches.tryReceive()
        var failures = 0
        var step: LiveStep = if (first == null) LiveStep.Look(0) else pacer.shown()
        while (true) {
            step = when (val current = step) {
                LiveStep.Wait -> {
                    touches.receive()
                    hide(pacer)
                }

                LiveStep.Read -> {
                    if (!pacer.isRestless) restless = emptySet()
                    if (translateWhileStill(checkNotNull(seen))) pacer.shown() else hide(pacer)
                }

                is LiveStep.Look -> {
                    val isTouched =
                        withTimeoutOrNull(current.afterMillis) { touches.receive() } != null
                    val picture = if (isTouched) null else host.look()
                    when {
                        isTouched -> hide(pacer)
                        picture != null -> {
                            failures = 0
                            pacer.looked(isSameAsBefore(picture))
                        }

                        // Nothing is known about the page, so nothing changes.
                        ++failures < MAX_FAILURES -> LiveStep.Look(times.nextLook)
                        else -> {
                            failures = 0
                            host.onSight(ScreenSight.NOT_GIVEN)
                            LiveStep.Wait
                        }
                    }
                }
            }
        }
    }

    private fun hide(pacer: LivePacer): LiveStep {
        stage.isMoving = true
        restless = emptySet()
        return pacer.touched()
    }

    private suspend fun isSameAsBefore(picture: ScreenPicture): Boolean {
        val before = seen
        seen = picture
        if (before == null) return false
        // Read here because the user interface belongs to this thread.
        val covers = if (stage.isMoving) emptyList() else stage.shown.map { it.cover }
        val known = if (stage.isMoving) emptySet() else restless
        return withContext(Dispatchers.Default) {
            val ignored = ignoredIn(picture, covers, known)
            val changes = picture.light.changes(before.light, ignored)
            val isStill = picture.light.isStill(changes)
            // Remembered in case it never stops: it is not a reason to read again.
            if (!isStill) restless = picture.light.areaAround(changes)
            isStill
        }.also { if (!it && !stage.isMoving) stage.isMoving = true }
    }

    /** Only the app counts: not the bars, the controls or the texts drawn over it. */
    private fun ignoredIn(
        picture: ScreenPicture,
        covers: List<Box> = emptyList(),
        restless: Set<Int> = emptySet()
    ) = LumaMap.Ignored(
        height = picture.light.height,
        top = barIn(picture, host.topBar),
        bottom = barIn(picture, host.bottomBar),
        covers = (covers + host.controls).map { it.scaled(1f / picture.scale) },
        restless = restless
    )

    /** Even without a bar, the border can have the flash that Android shows for each picture. */
    private fun barIn(picture: ScreenPicture, bar: Int): Int =
        maxOf(bar / picture.scale, picture.light.height * BORDER).toInt()

    /**
     * Translates a picture, unless the page moves before the end. A finger that was already
     * on the screen gives no new touch, so the page is also checked from time to time.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun translateWhileStill(picture: ScreenPicture): Boolean = coroutineScope {
        val work = async { translate(picture) }
        var isStill = true
        var checks = 0
        while (isStill && !work.isCompleted) {
            val wait = times.checks[minOf(checks++, times.checks.lastIndex)]
            isStill = select {
                work.onAwait { true }
                touches.onReceive { false }
                onTimeout(wait) { true }
            }
            // While the texts are hidden there is nothing that could be in the wrong place.
            if (isStill && !work.isCompleted && !stage.isMoving) {
                isStill = host.look()?.let { isSameAsBefore(it) } ?: true
            }
        }
        work.cancelAndJoin()
        isStill
    }

    private suspend fun translate(picture: ScreenPicture) {
        if (withContext(Dispatchers.Default) { picture.isBlank }) {
            stage.replace(emptyList())
            stage.isMoving = false
            read = null
            isComplete = false
            host.onSight(ScreenSight.PROTECTED)
            return
        }
        host.onSight(ScreenSight.CLEAR)
        if (isComplete && isAlreadyRead(picture)) {
            // Only a tap, or a menu that was closed: the translations are still right.
            stage.isMoving = false
            return
        }
        val moved = movedTexts(picture)
        // The picture of these texts is the new one from now on.
        read = picture
        isComplete = false
        stage.replace(moved)
        stage.isMoving = false
        stage.isWorking = true
        try {
            stage.failure = host.translate(picture) { texts, isFirst ->
                val same = texts.map { new -> moved.firstOrNull { it.looksLike(new) } ?: new }
                if (isFirst) stage.replace(same) else stage.add(same)
            }
            isComplete = true
        } finally {
            stage.isWorking = false
        }
    }

    private suspend fun isAlreadyRead(picture: ScreenPicture): Boolean {
        val before = read ?: return false
        return withContext(Dispatchers.Default) {
            picture.light.isStill(picture.light.changes(before.light, ignoredIn(picture)))
        }
    }

    /** The translations that are still on the screen, where the scroll took them. */
    private suspend fun movedTexts(picture: ScreenPicture): List<T> {
        val before = read ?: return emptyList()
        val texts = stage.shown.toList()
        return withContext(Dispatchers.Default) {
            val shift = picture.light.scrolledSince(before.light, ignoredIn(picture)) ?: 0
            texts.mapNotNull { text ->
                shiftOf(text.place, shift * picture.scale, before.pixels, picture.pixels)
                    ?.let { if (it == 0f) text else text.movedBy(-it) }
            }
        }
    }

    private companion object {
        const val MAX_FAILURES = 3
        const val BORDER = 0.02f
    }
}
