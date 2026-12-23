package com.cuscus.zerocircle.assist

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.cuscus.zerocircle.translate.Direction
import com.cuscus.zerocircle.translate.PaintedText
import com.cuscus.zerocircle.translate.Paragraph
import com.cuscus.zerocircle.translate.TranslateProblem

/** The translation drawn over the screen. Like the screen, it exists only in memory. */
internal class TranslationState {
    /** True while the overlay shows the translation, even if it is not complete. */
    var isShown by mutableStateOf(false)
    var isWorking by mutableStateOf(false)
    var progress by mutableFloatStateOf(0f)
    var direction by mutableStateOf<Direction?>(null)
    var sources by mutableStateOf<List<String?>>(emptyList())
    var targets by mutableStateOf<List<String>>(emptyList())
    var problem by mutableStateOf<TranslateProblem?>(null)
    var problemCode by mutableStateOf("")
    val texts = mutableStateListOf<PaintedText>()

    /** Not used until the translation is complete, because their positions change. */
    var words by mutableStateOf<List<Word>?>(null)
    var paragraphs: List<Paragraph> = emptyList()

    fun clear() {
        isShown = false
        isWorking = false
        progress = 0f
        direction = null
        sources = emptyList()
        targets = emptyList()
        problem = null
        problemCode = ""
        texts.clear()
        words = null
        paragraphs = emptyList()
    }
}
