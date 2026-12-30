package com.cuscus.zerocircle.assist

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import com.cuscus.zerocircle.live.BitmapPicture

/** Screen content and selection, held in memory only while the overlay is visible. */
internal class CapturedScreen {
    /** Changes each time the overlay is opened, to reset the drawing. */
    var id by mutableIntStateOf(0)

    /** The frozen screen, or null when it cannot be shown. */
    var image by mutableStateOf<ImageBitmap?>(null)

    /** The same picture as [image], to read it and to save a part of it. */
    var picture: BitmapPicture? = null

    /** What can be done here. When it is not everything, the overlay says why. */
    var sight by mutableStateOf(ScreenSight.LOADING)

    /** True while the overlay follows the app below instead of the frozen screen. */
    var isLive by mutableStateOf(false)

    /** The stroke drawn by the user, in overlay coordinates. */
    val stroke = mutableStateListOf<Offset>()

    /** The selected area in screen pixels, or null when nothing is selected. */
    var region by mutableStateOf<Box?>(null)

    /** Changes with each new selection, but not while the same one is adjusted. */
    var selectionId by mutableIntStateOf(0)
        private set

    /** Lines found in the image that are still waiting to be read. */
    var pendingLines by mutableStateOf<List<Box>>(emptyList())

    /** Why the image could not be read, or null. */
    var readError by mutableStateOf<String?>(null)

    /** Numbers that explain an empty result, to copy when the user reports a problem. */
    var readDetails by mutableStateOf("")

    /** True until the reading ends. Taps made before then can wait in [pendingTap]. */
    var isReading by mutableStateOf(false)
    var pendingTap by mutableStateOf<Offset?>(null)

    /** Text that can be selected. It grows while the image is being read. */
    var originalWords by mutableStateOf<List<Word>>(emptyList())
        private set

    val translation = TranslationState()

    /** The panel with the translation of the selected text, or null when it is closed. */
    var textTranslation by mutableStateOf<TextTranslation?>(null)

    /** What is on the screen now: the translation, or the original. */
    val words: List<Word> by derivedStateOf {
        translation.words?.takeIf { translation.isShown } ?: originalWords
    }

    /** The selected text. It never exists together with [region]. */
    var selection by mutableStateOf<TextSelection?>(null)

    /** The words and the letters that are selected, one by one or inside the area. */
    val selectedWords: List<Word> by derivedStateOf {
        val text = selection
        val area = region
        when {
            text != null -> text.wordsOf(words)
            area != null -> wordsIn(words, area)
            else -> emptyList()
        }
    }

    /** One box for each selected line. */
    val selectedLines: List<Box> by derivedStateOf { lineBoxes(selectedWords) }

    /** Everything that is selected, to put the actions next to it. */
    val selectedArea: Box? by derivedStateOf {
        region ?: selectedLines.takeIf { it.isNotEmpty() }?.reduce(Box::joinedWith)
    }

    val hasSelection: Boolean by derivedStateOf {
        region != null || selection != null || pendingTap != null
    }

    /** Replaces the words without losing what is selected. */
    fun updateWords(words: List<Word>) {
        val old = originalWords
        val current = selection
        originalWords = words
        if (current != null && !isShowingTranslation) selection = current.movedTo(old, words)
    }

    private val isShowingTranslation: Boolean
        get() = translation.isShown && translation.words != null

    fun select(box: Box) {
        region = box
        selection = null
        textTranslation = null
        selectionId++
    }

    fun select(text: TextSelection) {
        clearSelection()
        selection = text
        selectionId++
    }

    fun clearSelection() {
        region = null
        selection = null
        pendingTap = null
        textTranslation = null
        stroke.clear()
    }

    fun clear() {
        clearSelection()
        isLive = false
        image = null
        picture = null
        sight = ScreenSight.LOADING
        pendingLines = emptyList()
        originalWords = emptyList()
        readError = null
        readDetails = ""
        isReading = false
        translation.clear()
    }
}
