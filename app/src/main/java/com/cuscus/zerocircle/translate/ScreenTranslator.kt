package com.cuscus.zerocircle.translate

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.os.PowerManager
import com.cuscus.zerocircle.assist.Word
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** @param from null when the language is not known, and a model for any of them is used. */
internal data class Direction(val from: String?, val to: String)

internal enum class TranslateProblem { NO_LANGUAGES, NO_ROUTE, NOT_WORKING }

/** Translates a screen paragraph by paragraph, giving each one as soon as it is ready. */
internal class ScreenTranslator(private val context: Context, private val store: ModelStore) {
    private val client = TranslateClient(context)

    private val abilities: List<TranslationAbility> get() = store.models.map { it.ability }

    /** Languages that can be read. Null stands for all the others, when a model allows it. */
    fun sources(): List<String?> {
        val named = abilities.flatMap { it.sources }.distinct().sorted()
        return if (abilities.any { it.sources.isEmpty() }) named + null else named
    }

    /** Languages with their own model come first, because they are translated better. */
    fun targets(from: String?): List<String> {
        val own = abilities.filter { it.targets.size == 1 }.flatMap { it.targets }.toSet()
        return TranslationRoute.reachable(abilities, from)
            .sortedWith(compareBy({ it !in own }, { it }))
    }

    /** Another language to read from can make the one to write impossible. */
    fun possible(chosen: Direction): Direction? {
        val targets = targets(chosen.from)
        val target = chosen.to.takeIf { it in targets } ?: targets.firstOrNull()
        return target?.let { chosen.copy(to = it) }
    }

    /**
     * Chooses the languages when the user did not.
     *
     * @param wanted languages to translate to, from the most to the least desired.
     */
    fun direction(texts: List<String>, wanted: List<String>): Direction? {
        val known = sources().filterNotNull().toSet()
        val source = LanguageGuess.guess(texts, known.ifEmpty { null })?.language
            ?: TranslationRoute.PIVOT.takeIf { it in known }
        val targets = targets(source)
        val target = (wanted + TranslationRoute.PIVOT).firstOrNull { it in targets && it != source }
            ?: targets.firstOrNull()
        return target?.let { Direction(source, it) }
    }

    /** Working in advance can be useless, so it must not cost what the phone has little of. */
    private fun canPrepare(): Boolean =
        !context.getSystemService(PowerManager::class.java).isPowerSaveMode &&
            !context.getSystemService(ActivityManager::class.java).isLowRamDevice

    /** Loads the first model that these texts need, unless they are already understood. */
    suspend fun prepare(texts: List<String>, wanted: List<String>) {
        if (store.models.isEmpty() || texts.isEmpty() || !canPrepare()) return
        // This alone costs little memory, and it is a good part of the wait.
        client.open()
        val known = sources().filterNotNull().toSet()
        val guess = LanguageGuess.guess(texts, known + wanted) ?: return
        if (guess.language in wanted || guess.language !in known) return
        val direction = direction(texts, wanted) ?: return
        val step = TranslationRoute.plan(abilities, direction.from, direction.to)?.firstOrNull() ?: return
        val model = store.models.firstOrNull { it.id == step.model } ?: return
        client.translate(model.id, store.folder(model), emptyList(), step.to)
    }

    /**
     * @param onProgress how much is done, from 0 to 1.
     * @return what went wrong, with a technical detail, or null.
     */
    suspend fun translate(
        paragraphs: List<Paragraph>,
        image: PixelSource,
        direction: Direction,
        onProgress: (Float) -> Unit,
        onText: (PaintedText) -> Unit
    ): Pair<TranslateProblem, String>? {
        val steps = TranslationRoute.plan(abilities, direction.from, direction.to)
        if (steps.isNullOrEmpty()) return TranslateProblem.NO_ROUTE to ""
        val pending = paragraphs.filter { isTranslatable(it.text) && !isAlready(it.text, direction) }
        val prepared = pending.map { PreparedText(it.text) }
        val current = prepared.map { it.sentences }.toMutableList()
        steps.forEachIndexed { step, way ->
            val model = store.models.firstOrNull { it.id == way.model }
                ?: return TranslateProblem.NO_ROUTE to ""
            pending.forEachIndexed { index, paragraph ->
                val result = client.translate(model.id, store.folder(model), current[index], way.to)
                if (result is Translated.Failed) return TranslateProblem.NOT_WORKING to result.code
                current[index] = (result as Translated.Done).texts
                if (step == steps.lastIndex) {
                    val text = prepared[index].restore(current[index])
                    // Names and numbers stay as they are, with their own look.
                    if (text.isNotEmpty() && !text.equals(paragraph.text, ignoreCase = true)) {
                        onText(withContext(Dispatchers.Default) { paint(paragraph, text, image) })
                    }
                }
                val done = step * pending.size + index + 1
                onProgress(done.toFloat() / (steps.size * pending.size))
            }
        }
        return null
    }

    /** Ends the isolated process, which frees a lot of memory. */
    fun close() = client.close()

    private fun paint(paragraph: Paragraph, text: String, image: PixelSource): PaintedText =
        PaintedText.of(paragraph, text, freeRoom(paragraph.box, paragraph.colors.background, image))

    /** On mixed screens some texts are in the wanted language from the beginning. */
    private fun isAlready(text: String, direction: Direction): Boolean {
        val from = direction.from ?: return false
        val guess = LanguageGuess.guess(listOf(text), setOf(from, direction.to)) ?: return false
        return guess.language == direction.to && guess.confidence > 0.5f
    }
}

/** Reads the screenshot with the coordinates of the screen. */
internal class BitmapPixels(private val bitmap: Bitmap, private val scale: Float) : PixelSource {
    override val width = (bitmap.width * scale).toInt()
    override val height = (bitmap.height * scale).toInt()

    override fun at(x: Int, y: Int): Int = bitmap.getPixel(
        (x / scale).toInt().coerceAtMost(bitmap.width - 1),
        (y / scale).toInt().coerceAtMost(bitmap.height - 1)
    )
}

/** Used without a screenshot: the texts get a plain dark background. */
internal class PlainPixels(override val width: Int, override val height: Int) : PixelSource {
    override fun at(x: Int, y: Int): Int = 0xFF1D1B20.toInt()
}

/** The words of the translated screen: the new ones, and those that did not change. */
internal fun translatedWords(
    words: List<Word>,
    paragraphs: List<Paragraph>,
    texts: List<PaintedText>
): List<Word> {
    val byParagraph = texts.associateBy { it.paragraph }
    val result = mutableListOf<Word>()
    for (paragraph in paragraphs) {
        val firstLine = (result.lastOrNull()?.line ?: -1) + 1
        val text = byParagraph[paragraph]
        if (text != null) {
            result += text.words(firstLine)
        } else {
            val lines = paragraph.words.map { words[it].line }.distinct()
            result += paragraph.words.map { index ->
                val word = words[index]
                word.copy(line = firstLine + lines.indexOf(word.line))
            }
        }
    }
    return result
}
