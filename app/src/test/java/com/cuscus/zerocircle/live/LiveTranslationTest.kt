package com.cuscus.zerocircle.live

import com.cuscus.zerocircle.assist.Box
import com.cuscus.zerocircle.assist.ScreenSight
import com.cuscus.zerocircle.translate.TranslateFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs the whole live translation over pages that are scrolled, without a phone. */
class LiveTranslationTest {
    private data class Text(val id: String, override val place: Box) : LiveText<Text> {
        override val cover: Box get() = place.grownBy(8f, 8f)
        override fun movedBy(dy: Float) = copy(place = place.movedBy(0f, dy))
        override fun looksLike(other: Text) = other == this
    }

    private class Stage : LiveStage<Text> {
        override var shown: List<Text> = emptyList()
        override var isMoving = false
        override var isWorking = false
        override var failure: TranslateFailure? = null
        override fun replace(texts: List<Text>) {
            shown = texts
        }

        override fun add(texts: List<Text>) {
            shown = shown + texts
        }
    }

    /** What the app under the overlay shows at each picture. */
    private inner class Phone(var page: () -> FakePage?) : LiveHost<Text> {
        override val controls = listOf(Box(200f, 2100f, 900f, 2250f))
        override val topBar = FakePage.BAR
        override val bottomBar = 60
        var looks = 0
        var sight: ScreenSight? = null
        val translated = mutableListOf<ScreenPicture>()
        var stopped = 0

        /** How long a translation takes, and what is shown before it ends. */
        var work: suspend () -> Unit = {}

        /** Pictures in which the translations were visible: they must never be translated. */
        val dirty = mutableListOf<ScreenPicture>()

        override suspend fun look(): ScreenPicture? {
            looks++
            val picture = page() ?: return null
            if (!stage.isMoving && stage.shown.isNotEmpty()) dirty += picture
            return picture
        }

        override suspend fun translate(
            picture: ScreenPicture,
            onTexts: (List<Text>, Boolean) -> Unit
        ): TranslateFailure? {
            translated += picture
            try {
                work()
            } catch (error: CancellationException) {
                stopped++
                throw error
            }
            onTexts(listOf(text(picture as FakePage, 700)), true)
            onTexts(listOf(text(picture, 1300)), false)
            return null
        }

        override fun onSight(sight: ScreenSight) {
            this.sight = sight
        }
    }

    private fun text(page: FakePage, y: Int) = page.lineAt(y).let { Text("t${it.width}", it) }

    private val stage = Stage()
    private val times = LiveTimes(firstLook = 5, nextLook = 2, checks = List(40) { 5L })

    private fun live(phone: Phone, test: suspend (LiveTranslation<Text>) -> Unit) = runBlocking {
        val live = LiveTranslation(phone, stage, times)
        val job = launch { live.run(null) }
        withTimeout(20_000) { test(live) }
        job.cancel()
    }

    private suspend fun until(condition: () -> Boolean) {
        while (!condition()) delay(2)
    }

    private fun isShown() = stage.shown.isNotEmpty() && !stage.isMoving && !stage.isWorking

    @Test
    fun translatesThePageWhenItStops() {
        var scroll = 0
        val phone = Phone { FakePage(scroll) }
        live(phone) { live ->
            until(::isShown)
            assertEquals(1, phone.translated.size)
            // Five pictures of a page that moves, then it stands still.
            var moves = 5
            phone.page = { if (moves-- > 0) scroll += 130; FakePage(scroll) }
            live.onTouch()
            until { phone.translated.size == 2 && isShown() }
            assertEquals(text(FakePage(650), 700), stage.shown.first())
            assertEquals(ScreenSight.CLEAR, phone.sight)
        }
    }

    @Test
    fun knownTextsComeBackBeforeTheNewReading() {
        val phone = Phone { FakePage(0) }
        live(phone) { live ->
            until(::isShown)
            val before = stage.shown
            val reading = CompletableDeferred<Unit>()
            phone.work = { reading.await() }
            phone.page = { FakePage(300) }
            live.onTouch()
            until { phone.translated.size == 2 }
            // The new reading has not finished, but the texts are already in the new place.
            assertFalse(stage.isMoving)
            assertEquals(before.map { it.movedBy(-300f) }, stage.shown)
            reading.complete(Unit)
            until { !stage.isWorking }
        }
    }

    @Test
    fun aTapDoesNotReadThePageAgain() {
        val phone = Phone { FakePage(0) }
        live(phone) { live ->
            until(::isShown)
            val shown = stage.shown
            live.onTouch()
            until { stage.isMoving }
            until { !stage.isMoving }
            assertEquals(1, phone.translated.size)
            assertEquals(shown, stage.shown)
        }
    }

    @Test
    fun aTouchStopsATranslationThatIsNotNeededAnyMore() {
        val phone = Phone { FakePage(0) }
        phone.work = { delay(60_000) }
        live(phone) { live ->
            until { phone.translated.size == 1 }
            phone.work = {}
            phone.page = { FakePage(500) }
            live.onTouch()
            until(::isShown)
            assertEquals(1, phone.stopped)
            assertEquals(text(FakePage(500), 700), stage.shown.first())
        }
    }

    @Test
    fun aFingerThatNeverLeftTheScreenIsNoticed() {
        // There is only one touch: then the page stops for a moment and moves again.
        val phone = Phone { FakePage(0) }
        live(phone) {
            until(::isShown)
            phone.page = { FakePage(900) }
            until { phone.translated.size == 2 && isShown() }
            assertEquals(text(FakePage(900), 700), stage.shown.first())
        }
    }

    @Test
    fun aPageThatMovesDuringTheTranslationIsNoticedToo() {
        val phone = Phone { FakePage(0) }
        live(phone) { live ->
            until(::isShown)
            phone.work = { delay(60_000) }
            phone.page = { FakePage(200) }
            live.onTouch()
            until { phone.translated.size == 2 }
            phone.work = {}
            phone.page = { FakePage(420) }
            until { phone.translated.size == 3 && isShown() }
            assertEquals(1, phone.stopped)
            assertEquals(text(FakePage(420), 700), stage.shown.first())
        }
    }

    @Test
    fun theTranslationIsNeverReadAsIfItWereTheApp() {
        var scroll = 0
        val phone = Phone { FakePage(scroll) }
        live(phone) { live ->
            until(::isShown)
            repeat(6) { round ->
                val done = phone.translated.size
                scroll += 333
                // Sometimes there is a touch, sometimes the page moves by itself.
                if (round % 2 == 0) live.onTouch()
                until { phone.translated.size > done && isShown() }
            }
            assertTrue(phone.dirty.isNotEmpty())
            assertTrue(phone.translated.none { it in phone.dirty })
        }
    }

    @Test
    fun aProtectedAppIsRecognizedAndLeftAlone() {
        val phone = Phone { FakePage(0) }
        live(phone) { live ->
            until(::isShown)
            phone.page = { FakePage(0, isBlank = true) }
            live.onTouch()
            until { phone.sight == ScreenSight.PROTECTED }
            until { stage.shown.isEmpty() }
            assertEquals(1, phone.translated.size)
            // Back to an ordinary app.
            phone.page = { FakePage(0) }
            live.onTouch()
            until(::isShown)
            assertEquals(ScreenSight.CLEAR, phone.sight)
        }
    }

    @Test
    fun aVideoOnThePageDoesNotPreventTheTranslation() {
        var frame = 1
        val phone = Phone { FakePage(0, video = frame++) }
        live(phone) {
            until(::isShown)
            val done = phone.translated.size
            delay(300)
            // The video goes on, but it is not a reason to read the page again and again.
            assertEquals(done, phone.translated.size)
            assertTrue(isShown())
        }
    }

    @Test
    fun stopsAskingWhenAndroidGivesNothing() {
        val phone = Phone { null }
        live(phone) { live ->
            until { phone.sight == ScreenSight.NOT_GIVEN }
            val looks = phone.looks
            delay(100)
            assertEquals(looks, phone.looks)
            phone.page = { FakePage(0) }
            live.onTouch()
            until(::isShown)
        }
    }
}
