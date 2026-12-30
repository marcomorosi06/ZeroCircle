package com.cuscus.zerocircle.assist

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.cuscus.zerocircle.live.LiveStage
import com.cuscus.zerocircle.translate.Direction
import com.cuscus.zerocircle.translate.PaintedText
import com.cuscus.zerocircle.translate.Paragraph
import com.cuscus.zerocircle.translate.TranslateFailure

/** Languages in use, and those that the user can choose. */
internal data class LanguageChoice(
    val direction: Direction,
    val sources: List<String?>,
    val targets: List<String>
)

/** The translation drawn over the screen. Like the screen, it exists only in memory. */
internal class TranslationState : LiveStage<PaintedText> {
    /** True while the overlay shows the translation, even if it is not complete. */
    var isShown by mutableStateOf(false)
    override var isWorking by mutableStateOf(false)
    var progress by mutableFloatStateOf(0f)
    var languages by mutableStateOf<LanguageChoice?>(null)
    override var failure by mutableStateOf<TranslateFailure?>(null)
    val texts = mutableStateListOf<PaintedText>()

    override val shown: List<PaintedText> get() = texts
    override var isMoving by mutableStateOf(false)

    /** Languages picked by the user, or null when they are chosen from the text. */
    var chosen: Direction? = null

    /** Not used until the translation is complete, because their positions change. */
    var words by mutableStateOf<List<Word>?>(null)
    var paragraphs: List<Paragraph> = emptyList()

    override fun replace(texts: List<PaintedText>) {
        val old = this.texts
        if (old.size == texts.size && old.indices.all { old[it] === texts[it] }) return
        old.clear()
        old.addAll(texts)
    }

    override fun add(texts: List<PaintedText>) {
        this.texts += texts
    }

    fun clear() {
        isShown = false
        isWorking = false
        progress = 0f
        languages = null
        failure = null
        texts.clear()
        isMoving = false
        chosen = null
        words = null
        paragraphs = emptyList()
    }
}

/** The translation of a selected text, in its own panel. */
internal class TextTranslation(val source: String) {
    var text by mutableStateOf("")
    var isWorking by mutableStateOf(true)
    var languages by mutableStateOf<LanguageChoice?>(null)
    var failure by mutableStateOf<TranslateFailure?>(null)
}
