package com.cuscus.zerocircle.assist

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.cuscus.zerocircle.MainActivity
import com.cuscus.zerocircle.R
import com.cuscus.zerocircle.data.AppPrefs
import com.cuscus.zerocircle.data.ClipImages
import com.cuscus.zerocircle.data.ScreenAccess
import com.cuscus.zerocircle.data.ScreenshotStore
import com.cuscus.zerocircle.haptics.Haptics
import com.cuscus.zerocircle.live.BitmapPicture
import com.cuscus.zerocircle.live.LiveHost
import com.cuscus.zerocircle.live.LiveTranslation
import com.cuscus.zerocircle.live.ScreenPicture
import com.cuscus.zerocircle.ocr.OcrClient
import com.cuscus.zerocircle.ocr.OcrResult
import com.cuscus.zerocircle.ocr.ReadingListener
import com.cuscus.zerocircle.ocr.imageSource
import com.cuscus.zerocircle.translate.Direction
import com.cuscus.zerocircle.translate.ModelStore
import com.cuscus.zerocircle.translate.PaintedText
import com.cuscus.zerocircle.translate.PixelSource
import com.cuscus.zerocircle.translate.PlainPixels
import com.cuscus.zerocircle.translate.ScreenTranslator
import com.cuscus.zerocircle.translate.TranslateFailure
import com.cuscus.zerocircle.translate.TranslateProblem
import com.cuscus.zerocircle.translate.drawTranslation
import com.cuscus.zerocircle.translate.paragraphsOf
import com.cuscus.zerocircle.translate.translatedWords
import com.cuscus.zerocircle.ui.theme.ZeroCircleTheme
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The overlay shown over the current app. The system hands over a screenshot and
 * the on-screen text, so no accessibility or screen recording access is needed.
 */
internal class ZeroSession(context: Context) :
    VoiceInteractionSession(context), SavedStateRegistryOwner, OverlayActions, LiveHost<PaintedText> {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    private val screen = CapturedScreen()
    private val prefs = AppPrefs.get(context)
    private val ocr = OcrClient(context)
    private val store = ModelStore.get(context)
    private val translator = ScreenTranslator(context, store)
    private val live = LiveTranslation(this, screen.translation)
    private val jobs = mutableListOf<Job>()
    private var saveJob: Job? = null
    private var translateJob: Job? = null
    private var readingJob: Job? = null
    private var liveJob: Job? = null
    private var haptics: Haptics? = null

    /** Text given by the apps for the current picture. It can come before or after it. */
    private var appText = PendingText()

    /** The picture that the live translation is waiting for, or null. */
    private var nextLook: CompletableDeferred<Bitmap?>? = null
    private var screenSize = 0 to 0

    /** Where the controls are during the live translation. Touches elsewhere go to the app. */
    private var liveControls: Box? = null

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry

    override fun onCreate() {
        super.onCreate()
        savedStateController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
    }

    @SuppressLint("ClickableViewAccessibility") // Only touches outside, which are never clicks.
    override fun onCreateContentView(): View {
        window?.window?.let { window ->
            // The app has to be visible under the overlay when there is no picture of it.
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window.setFormat(PixelFormat.TRANSLUCENT)
            // Compose looks these owners up from the root of the window.
            window.decorView.setViewTreeLifecycleOwner(this)
            window.decorView.setViewTreeSavedStateRegistryOwner(this)
            window.decorView.setOnTouchListener { _, event ->
                val isOutside = event.actionMasked == MotionEvent.ACTION_OUTSIDE
                if (isOutside) live.onTouch()
                isOutside
            }
        }
        return ComposeView(context).apply {
            haptics = Haptics(this)
            setViewTreeLifecycleOwner(this@ZeroSession)
            setViewTreeSavedStateRegistryOwner(this@ZeroSession)
            setContent {
                ZeroCircleTheme(
                    dynamicColor = prefs.dynamicColor,
                    calmMotion = prefs.calmMotion
                ) {
                    OverlayScreen(
                        screen = screen,
                        isCalm = prefs.calmMotion,
                        hasLanguages = store.models.isNotEmpty(),
                        actions = this@ZeroSession
                    )
                }
            }
        }
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        // The live translation asks for new pictures in this way, without opening again.
        if (args?.getBoolean(KEY_LOOK) == true) return
        forgetScreen()
        screen.id++
        screenSize = displaySize()
        val disabled = userDisabledShowContext
        prefs.updateScreenAccess(
            ScreenAccess(
                image = disabled and SHOW_WITH_SCREENSHOT == 0,
                text = disabled and SHOW_WITH_ASSIST == 0
            )
        )
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        // Without this flag Android never calls onHandleScreenshot, not even with null.
        if (showFlags and SHOW_WITH_SCREENSHOT == 0) openWithoutPicture(ScreenImage.MISSING) else ocr.open()
    }

    override fun onHandleScreenshot(screenshot: Bitmap?) {
        val look = nextLook
        if (look != null) {
            nextLook = null
            look.complete(screenshot)
        } else if (screen.isLive) {
            // A picture that came too late.
            return
        } else if (screenshot == null) {
            openWithoutPicture(ScreenImage.MISSING)
        } else {
            openPicture(screenshot)
        }
    }

    override fun onHandleAssist(state: AssistState) {
        val structure = state.assistStructure
        val waiting = appText
        lifecycleScope.launch {
            val text = withContext(Dispatchers.Default) {
                // The other app can send a broken structure: ignore it instead of crashing.
                runCatching { structure?.let(AssistTextReader::read) }.getOrNull() ?: AppText()
            }
            waiting.add(text, state.count)
        }.also(::endWithTheScreen)
    }

    /** Work about this screen has no reason to go on after it. */
    private fun endWithTheScreen(job: Job) {
        jobs.removeAll { it.isCompleted }
        jobs += job
    }

    /** Android gives the text of each visible app separately, in any order. */
    private class PendingText {
        private val isComplete = CompletableDeferred<Unit>()
        private var received = 0
        private var text = AppText()

        fun add(part: AppText, count: Int) {
            text = AppText(text.blocks + part.blocks, text.isProtected || part.isProtected)
            if (++received >= count) isComplete.complete(Unit)
        }

        /** What came in time: this text is a help, not something to wait for. */
        suspend fun await(): AppText {
            withTimeoutOrNull(APP_TEXT_MILLIS) { isComplete.await() }
            return text
        }
    }

    // Frozen screen

    private fun openPicture(screenshot: Bitmap) {
        screen.isReading = true
        readingJob = lifecycleScope.launch {
            val picture = withContext(Dispatchers.Default) {
                BitmapPicture.of(screenshot, screenSize.first.toFloat())?.also { it.isBlank }
            }
            if (picture == null || picture.isBlank) {
                screen.isReading = false
                val image = if (picture == null) ScreenImage.MISSING else ScreenImage.BLANK
                openWithoutPicture(image)
                return@launch
            }
            screen.picture = picture
            screen.image = screenshot.asImageBitmap()
            screen.sight = ScreenSight.CLEAR
            val source = imageSource(screenshot)
            val words = read(picture, source) { screen.updateWords(it) }
            screen.pendingLines = emptyList()
            screen.updateWords(words)
            screen.isReading = false
            // The screen is read once: its models would only take memory from the translation.
            ocr.close()
            prepareTranslation()
        }.also(::endWithTheScreen)
    }

    /** The text of the app is still useful, when there is some. */
    private fun openWithoutPicture(image: ScreenImage) {
        // There is nothing to read.
        ocr.close()
        readingJob = lifecycleScope.launch {
            val text = appText.await()
            val words = withContext(Dispatchers.Default) { wordsFromBlocks(text.blocks) }
            screen.updateWords(words)
            screen.sight = screenSight(
                image = image,
                // Android gives no image either when only the text is turned off.
                isAllowed = userDisabledShowContext and (SHOW_WITH_SCREENSHOT or SHOW_WITH_ASSIST) == 0,
                isAppProtected = text.isProtected,
                hasText = words.isNotEmpty()
            )
            if (words.isEmpty()) haptics?.failure() else prepareTranslation()
        }.also(::endWithTheScreen)
    }

    /** Reads a picture, then corrects the result with the text of the app. */
    private suspend fun read(
        picture: BitmapPicture,
        source: String = "",
        onPart: (List<Word>) -> Unit = {}
    ): List<Word> {
        var found = emptyList<Box>()
        val parts = mutableListOf<Word>()
        val listener = object : ReadingListener {
            override fun onLines(lines: List<Box>) {
                found = lines.map { it.scaled(picture.scale) }
                if (!screen.isLive) screen.pendingLines = found
            }

            override fun onWords(words: List<Word>) {
                parts += words.map { it.scaled(picture.scale) }
                val ready = parts.map { it.line }.toSet()
                if (!screen.isLive) {
                    screen.pendingLines = found.filterIndexed { index, _ -> index !in ready }
                }
                onPart(parts.sortedBy { it.line })
            }
        }
        var shapes = emptyList<List<Box>>()
        val words = when (val result = ocr.read(picture.bitmap, listener)) {
            is OcrResult.Done -> {
                screen.readDetails = "$source\n${result.details}"
                shapes = result.shapes.map { line -> line.map { it.scaled(picture.scale) } }
                result.words.map { it.scaled(picture.scale) }
            }

            is OcrResult.Failed -> {
                screen.readError = result.code
                emptyList()
            }
        }
        val text = appText.await()
        return withContext(Dispatchers.Default) { fuseText(words, found, text.blocks, shapes) }
    }

    override fun readFirst(point: Offset) {
        val scale = screen.picture?.scale ?: return
        ocr.focus(point.x / scale, point.y / scale)
    }

    /** Loads the model before the button is touched, but only for a foreign screen. */
    private fun prepareTranslation() {
        val texts = screen.originalWords.map { it.text }
        lifecycleScope.launch { translator.prepare(texts, wantedLanguages()) }.also(::endWithTheScreen)
    }

    /** From the most to the least desired. */
    private fun wantedLanguages(): List<String> =
        listOfNotNull(prefs.translateTo, Locale.getDefault().language)

    // Closing

    /**
     * Back first closes what was opened last: the panel, the selection, the translation, then
     * the overlay. Closing destroys the session, so no screen content is kept for later.
     */
    override fun onBackPressed() {
        when {
            screen.textTranslation != null -> closeTextTranslation()
            screen.hasSelection -> {
                haptics?.release()
                screen.clearSelection()
            }

            screen.translation.isShown && !screen.isLive -> showOriginal()
            else -> close()
        }
    }

    override fun close() {
        haptics?.release()
        finishNow()
    }

    private fun finishNow() {
        // Asking for a picture now would open the overlay again.
        liveJob?.cancel()
        nextLook = null
        finish()
    }

    /** The live translation goes on in the next app. The lock screen always ends it. */
    override fun onCloseSystemDialogs() {
        if (!screen.isLive) super.onCloseSystemDialogs()
    }

    override fun onLockscreenShown() {
        finishNow()
        super.onLockscreenShown()
    }

    /** After a rotation the frozen screen is not the one of the app any more. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val size = displaySize()
        if (size == screenSize) return
        screenSize = size
        if (screen.isLive) live.onTouch() else if (screen.id > 0) finishNow()
    }

    override fun onHide() {
        super.onHide()
        forgetScreen()
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
    }

    override fun onDestroy() {
        forgetScreen()
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        super.onDestroy()
    }

    private fun forgetScreen() {
        jobs.forEach { it.cancel() }
        jobs.clear()
        translateJob?.cancel()
        liveJob?.cancel()
        nextLook = null
        appText = PendingText()
        translator.close()
        ocr.close()
        screen.clear()
        setPassThrough(false)
    }

    // Text

    override fun copyText(text: String) {
        val label = context.getString(R.string.app_name)
        copy(ClipData.newPlainText(label, text))
    }

    private fun copy(content: ClipData) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(content)
        haptics?.success()
        finishNow()
    }

    /** Only numbers, so the user can safely send them to report a problem. */
    override fun copyDetails() = copyText(
        "Android API ${Build.VERSION.SDK_INT}, ${Build.MODEL}\n" +
            "${screen.readDetails}\nWords ${screen.originalWords.size}, sight ${screen.sight}"
    )

    /** Nothing is sent by ZeroCircle: Android asks the user which app gets the text. */
    override fun shareText(text: String) = share(
        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    )

    private fun share(send: Intent) {
        haptics?.click()
        context.startActivity(
            Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        finishNow()
    }

    // Image

    /** The only way screen content is written to the phone, and only when the user asks. */
    override fun saveImage() = withSelectedImage { image ->
        val isSaved = withContext(Dispatchers.IO) { ScreenshotStore.save(context, image) }
        if (isSaved) haptics?.success() else haptics?.failure()
        val message = if (isSaved) R.string.overlay_saved else R.string.overlay_save_failed
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        if (isSaved) finishNow()
    }

    override fun copyImage() = withSelectedImage { image ->
        val content = withContext(Dispatchers.Default) { ClipImages.keep(context, image) }
        if (content == null) haptics?.failure() else copy(content)
    }

    override fun shareImage() = withSelectedImage { image ->
        val content = withContext(Dispatchers.Default) { ClipImages.keep(context, image) }
        if (content == null) {
            haptics?.failure()
        } else {
            share(
                Intent(Intent.ACTION_SEND)
                    .setType(ClipImages.MIME_TYPE)
                    .putExtra(Intent.EXTRA_STREAM, content.getItemAt(0).uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    .apply { clipData = content }
            )
        }
    }

    private fun withSelectedImage(action: suspend (Bitmap) -> Unit) {
        val picture = screen.picture ?: return
        val region = screen.region ?: return
        if (saveJob?.isActive == true) return
        val texts = screen.translation.run { if (isShown) texts.toList() else emptyList() }
        saveJob = lifecycleScope.launch {
            val image = withContext(Dispatchers.Default) { cut(picture, region, texts) }
            if (image == null) haptics?.failure() else action(image)
        }
    }

    /** The image as it is seen, with the translation over the original texts. */
    private fun cut(picture: BitmapPicture, region: Box, texts: List<PaintedText>): Bitmap? {
        val bitmap = picture.bitmap
        val area = toPixelArea(region, 1f / picture.scale, bitmap.width, bitmap.height) ?: return null
        val part = Bitmap.createBitmap(bitmap, area.x, area.y, area.width, area.height)
        if (texts.isEmpty()) return part
        val copy = part.copy(Bitmap.Config.ARGB_8888, true) ?: return null
        Canvas(copy).apply {
            translate(-area.x.toFloat(), -area.y.toFloat())
            scale(1f / picture.scale, 1f / picture.scale)
            drawTranslation(texts)
        }
        return copy
    }

    // Translation

    /** @param chosen languages picked by the user, or null to choose them from the text. */
    override fun translateScreen(chosen: Direction?) {
        val state = screen.translation
        if (screen.isLive) {
            restartLive(chosen)
            return
        }
        screen.clearSelection()
        // The same translation is still there when the user only looked at the original.
        if (chosen == null && state.words != null) {
            state.isShown = true
            return
        }
        // The languages stay visible while the new translation is being made.
        val languages = state.languages
        state.clear()
        state.languages = languages
        state.isShown = true
        state.isWorking = true
        state.chosen = chosen
        if (chosen != null) prefs.updateTranslateTo(chosen.to)
        val previous = translateJob
        translateJob = lifecycleScope.launch {
            // Both write in the same place, so the old request has to end first.
            previous?.cancelAndJoin()
            // The button is there from the beginning, even while the text is being read.
            readingJob?.join()
            val words = screen.originalWords
            val failure = translate(words, screen.picture?.pixels ?: plainPixels()) { texts, _ ->
                if (texts.isNotEmpty()) haptics?.step()
                state.texts += texts
            }
            state.isWorking = false
            state.failure = failure
            if (failure == null) {
                screen.clearSelection()
                state.words = translatedWords(words, state.paragraphs, state.texts)
                haptics?.success()
            } else {
                haptics?.failure()
            }
        }
    }

    private suspend fun translate(
        words: List<Word>,
        image: PixelSource,
        onTexts: (List<PaintedText>, Boolean) -> Unit
    ): TranslateFailure? {
        val state = screen.translation
        val texts = words.map { it.text }
        // On the next pages the target stays the same, whatever they are written in.
        val before = state.languages?.direction?.takeIf { screen.isLive && state.chosen == null }
        val next = before?.let { translator.nextDirection(texts, it) }
        if (words.isEmpty() || before != null && next == null) {
            onTexts(emptyList(), true)
            return null
        }
        val languages = when (val choice = languagesFor(texts, next ?: state.chosen)) {
            is Choice.Found -> choice.languages
            is Choice.Missing -> return TranslateFailure(choice.problem)
        }
        state.languages = languages
        state.paragraphs = withContext(Dispatchers.Default) { paragraphsOf(words, image) }
        var isFirst = true
        return translator.translate(
            paragraphs = state.paragraphs,
            image = image,
            direction = languages.direction,
            onProgress = { state.progress = it },
            onTexts = {
                onTexts(it, isFirst)
                isFirst = false
            }
        )
    }

    private sealed interface Choice {
        class Found(val languages: LanguageChoice) : Choice
        class Missing(val problem: TranslateProblem) : Choice
    }

    private fun languagesFor(texts: List<String>, chosen: Direction?): Choice {
        if (store.models.isEmpty()) return Choice.Missing(TranslateProblem.NO_LANGUAGES)
        val direction = chosen?.let(translator::possible)
            ?: translator.direction(texts, wantedLanguages())
            ?: return Choice.Missing(TranslateProblem.NO_ROUTE)
        return Choice.Found(
            LanguageChoice(direction, translator.sources(), translator.targets(direction.from))
        )
    }

    /** Without a picture the colors of the app are not known. */
    private fun plainPixels(): PixelSource = PlainPixels(screenSize.first, screenSize.second)

    override fun showOriginal() {
        haptics?.release()
        translateJob?.cancel()
        screen.clearSelection()
        val state = screen.translation
        if (state.words == null) state.clear() else state.isShown = false
    }

    override fun translateText(chosen: Direction?) {
        val source = screen.textTranslation?.source
            ?: joinWords(screen.selectedWords).ifEmpty { return }
        val panel = TextTranslation(source)
        // The languages stay visible while the new translation is being made.
        panel.languages = screen.textTranslation?.languages
        screen.textTranslation = panel
        if (chosen != null) prefs.updateTranslateTo(chosen.to)
        val previous = translateJob
        translateJob = lifecycleScope.launch {
            previous?.cancelAndJoin()
            when (val choice = languagesFor(listOf(source), chosen)) {
                is Choice.Missing -> panel.failure = TranslateFailure(choice.problem)
                is Choice.Found -> {
                    panel.languages = choice.languages
                    // The end of a line on the screen is not the end of a sentence.
                    val text = source.replace('\n', ' ')
                    val (result, failure) = translator.translate(text, choice.languages.direction)
                    panel.text = result
                    panel.failure = failure
                }
            }
            panel.isWorking = false
            if (panel.failure == null) haptics?.success() else haptics?.failure()
        }
    }

    override fun closeTextTranslation() {
        haptics?.release()
        translateJob?.cancel()
        screen.textTranslation = null
    }

    override fun addLanguage() {
        haptics?.click()
        openApp(MainActivity.ACTION_LANGUAGES)
    }

    override fun openAccessSettings() {
        haptics?.click()
        openAssistantSettings(context, Intent.FLAG_ACTIVITY_NEW_TASK)
        finishNow()
    }

    private fun openApp(action: String) {
        context.startActivity(
            Intent(context, MainActivity::class.java)
                .setAction(action)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finishNow()
    }

    // Live translation

    /**
     * From now on the overlay is only the translation and a small bar: the touches reach the
     * app below, and new pictures are taken when the page stops.
     */
    override fun startLive() {
        if (screen.isLive) return
        haptics?.pick()
        screen.clearSelection()
        val state = screen.translation
        val first = screen.picture.takeIf { state.words != null }
        val chosen = state.chosen
        if (first == null) {
            translateJob?.cancel()
            state.clear()
            state.chosen = chosen
            state.isShown = true
        }
        screen.isLive = true
        screen.image = null
        setPassThrough(true)
        liveJob = lifecycleScope.launch {
            readingJob?.cancelAndJoin()
            // From now on there is a new page to read after every scroll.
            ocr.open()
            live.run(first)
        }
    }

    /** Starts again from the current page, with other languages. */
    private fun restartLive(chosen: Direction?) {
        val state = screen.translation
        if (chosen != null) {
            state.chosen = chosen
            prefs.updateTranslateTo(chosen.to)
        }
        state.replace(emptyList())
        val previous = liveJob
        liveJob = lifecycleScope.launch {
            previous?.cancelAndJoin()
            live.run(null)
        }
    }

    /** Lets the touches through, except on the controls, and gives the keyboard to the app. */
    private fun setPassThrough(isOn: Boolean) {
        val target = window?.window ?: return
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        liveControls = null
        if (isOn) target.addFlags(flags) else target.clearFlags(flags)
        target.decorView.requestLayout()
    }

    override fun onControlsMoved(area: Box) {
        if (area == liveControls) return
        liveControls = area
        // Android asks for the touchable area again only after a layout.
        window?.window?.decorView?.requestLayout()
    }

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        if (!screen.isLive) return
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        liveControls?.let {
            outInsets.touchableRegion.set(
                it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt()
            )
        }
    }

    override val controls: List<Box>
        get() {
            val location = IntArray(2)
            window?.window?.decorView?.getLocationOnScreen(location)
            return listOfNotNull(liveControls?.movedBy(location[0].toFloat(), location[1].toFloat()))
        }
    override val topBar: Int get() = systemBars().first
    override val bottomBar: Int get() = systemBars().second

    private fun systemBars(): Pair<Int, Int> {
        val insets = window?.window?.decorView?.rootWindowInsets
            ?.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars()) ?: return 0 to 0
        return insets.top to insets.bottom
    }

    override suspend fun look(): ScreenPicture? {
        val waiting = CompletableDeferred<Bitmap?>()
        nextLook = waiting
        appText = PendingText()
        // Android refuses to give the image alone, without the text of the app.
        show(Bundle().apply { putBoolean(KEY_LOOK, true) }, SHOW_WITH_SCREENSHOT or SHOW_WITH_ASSIST)
        val screenshot = withTimeoutOrNull(LOOK_MILLIS) { waiting.await() }
        if (nextLook === waiting) nextLook = null
        return screenshot?.let {
            withContext(Dispatchers.Default) { BitmapPicture.of(it, screenSize.first.toFloat()) }
        }
    }

    override suspend fun translate(
        picture: ScreenPicture,
        onTexts: (texts: List<PaintedText>, isFirst: Boolean) -> Unit
    ): TranslateFailure? = translate(read(picture as BitmapPicture), picture.pixels, onTexts)

    override fun onSight(sight: ScreenSight) {
        screen.sight = sight
    }

    private fun displaySize(): Pair<Int, Int> =
        context.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
            .let { it.width() to it.height() }

    private companion object {
        const val KEY_LOOK = "com.cuscus.zerocircle.LOOK"

        const val APP_TEXT_MILLIS = 700L
        const val LOOK_MILLIS = 1_500L
    }
}
