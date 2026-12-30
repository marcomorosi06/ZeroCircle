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

/** What went wrong. The code is technical and never contains text from the screen. */
internal data class TranslateFailure(val problem: TranslateProblem, val code: String = "")

/** Translates a screen paragraph by paragraph, giving each one as soon as it is ready. */
internal class ScreenTranslator(private val context: Context, private val store: ModelStore) {
    private val client = TranslateClient(context)
    private val memory = TranslationMemory()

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

    /**
     * The languages for another page, when the user goes on with the same translation: the
     * language to write never changes by itself.
     *
     * @return null when the page is already in that language.
     */
    fun nextDirection(texts: List<String>, before: Direction): Direction? {
        val known = sources().filterNotNull().toSet()
        val source = LanguageGuess.guess(texts, known + before.to)?.language ?: before.from
        if (source == before.to) return null
        return possible(Direction(source, before.to))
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
        val step = route(direction)?.firstOrNull() ?: return
        val model = store.models.firstOrNull { it.id == step.model } ?: return
        client.translate(model.id, store.folder(model), emptyList(), step.to)
    }

    /**
     * Translates the paragraphs of a screen. Those that are already known come first and all
     * together, then the others from top to bottom.
     *
     * @param onProgress how much is done, from 0 to 1.
     * @return what went wrong, or null.
     */
    suspend fun translate(
        paragraphs: List<Paragraph>,
        image: PixelSource,
        direction: Direction,
        onProgress: (Float) -> Unit,
        onTexts: (List<PaintedText>) -> Unit
    ): TranslateFailure? {
        val steps = route(direction)
        if (steps.isNullOrEmpty()) return TranslateFailure(TranslateProblem.NO_ROUTE)
        val texts = paragraphs
            .filter { isTranslatable(it.text) && !isAlready(it.text, direction) }
            .map { it to PreparedText(it.text) }
        val (known, unknown) = texts.partition { (_, text) -> recall(text.sentences, steps) != null }
        onTexts(
            known.mapNotNull { (paragraph, text) ->
                painted(paragraph, text, recall(text.sentences, steps).orEmpty(), image)
            }
        )
        val current = unknown.map { it.second.sentences }.toMutableList()
        steps.forEachIndexed { step, way ->
            unknown.forEachIndexed { index, (paragraph, text) ->
                val result = run(way, current[index])
                if (result is Translated.Failed) {
                    return TranslateFailure(TranslateProblem.NOT_WORKING, result.code)
                }
                current[index] = (result as Translated.Done).texts
                if (step == steps.lastIndex) {
                    painted(paragraph, text, current[index], image)?.let { onTexts(listOf(it)) }
                }
                val done = step * unknown.size + index + 1
                onProgress(done.toFloat() / (steps.size * unknown.size))
            }
        }
        return null
    }

    /** Translates a selected text, keeping its lines. The answer is the text or a failure. */
    suspend fun translate(text: String, direction: Direction): Pair<String, TranslateFailure?> {
        val steps = route(direction)
        if (steps.isNullOrEmpty()) return "" to TranslateFailure(TranslateProblem.NO_ROUTE)
        val lines = text.lines().map { it.trim() }
        val translated = lines.map { line ->
            if (!isTranslatable(line)) return@map line
            val prepared = PreparedText(line)
            var current = prepared.sentences
            for (way in steps) {
                when (val result = run(way, current)) {
                    is Translated.Done -> current = result.texts
                    is Translated.Failed ->
                        return "" to TranslateFailure(TranslateProblem.NOT_WORKING, result.code)
                }
            }
            prepared.restore(current)
        }
        return translated.joinToString("\n") to null
    }

    /** Ends the isolated process, which frees a lot of memory, and forgets every text. */
    fun close() {
        client.close()
        memory.clear()
    }

    private fun route(direction: Direction): List<TranslationStep>? =
        TranslationRoute.plan(abilities, direction.from, direction.to)

    /** One model over some sentences. Only the new ones are really translated. */
    private suspend fun run(way: TranslationStep, sentences: List<String>): Translated {
        val missing = sentences.distinct().filter { memory.find(way.model, way.to, it) == null }
        if (missing.isNotEmpty()) {
            val model = store.models.firstOrNull { it.id == way.model }
                ?: return Translated.Failed("MODEL")
            when (val result = client.translate(model.id, store.folder(model), missing, way.to)) {
                is Translated.Failed -> return result
                is Translated.Done -> missing.zip(result.texts).forEach { (sentence, translation) ->
                    memory.keep(way.model, way.to, sentence, translation)
                }
            }
        }
        val all = memory.findAll(way.model, way.to, sentences) ?: return Translated.Failed("ANSWER")
        return Translated.Done(all, emptySet())
    }

    private fun recall(sentences: List<String>, steps: List<TranslationStep>): List<String>? {
        var current = sentences
        for (way in steps) current = memory.findAll(way.model, way.to, current) ?: return null
        return current
    }

    private suspend fun painted(
        paragraph: Paragraph,
        text: PreparedText,
        translated: List<String>,
        image: PixelSource
    ): PaintedText? {
        val result = text.restore(translated)
        // Names and numbers stay as they are, with their own look.
        if (result.isEmpty() || result.equals(paragraph.text, ignoreCase = true)) return null
        return withContext(Dispatchers.Default) {
            val room = freeRoom(paragraph.box, paragraph.colors.background, image)
            PaintedText.of(paragraph, result, room)
        }
    }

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
        (x / scale).toInt().coerceIn(0, bitmap.width - 1),
        (y / scale).toInt().coerceIn(0, bitmap.height - 1)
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
