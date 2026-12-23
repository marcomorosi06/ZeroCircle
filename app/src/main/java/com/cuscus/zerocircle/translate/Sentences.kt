package com.cuscus.zerocircle.translate

import java.util.Locale

private val SENTENCE_END = Regex("(?<=[.!?\\u2026])\\s+(?=[\\p{Lu}\\u00BF\\u00A1])")
private val ADDRESS = Regex("\\S+@\\S+|\\S+://\\S+|(www\\.)?[\\w-]+(\\.[\\w-]+)+(/\\S*)?")

/**
 * A text as the models want it: they translate one sentence at a time, and they do not
 * know words written only with capital letters.
 */
internal class PreparedText(text: String) {
    private val isShouted = text.count { it.isLetter() } > 3 && text.none { it.isLowerCase() } &&
        text.any { it.isUpperCase() }

    val sentences: List<String> = text.split(SENTENCE_END).map { sentence ->
        if (!isShouted) sentence
        else sentence.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
    }

    fun restore(translated: List<String>): String {
        val text = translated.joinToString(" ").trim()
        return if (isShouted) text.uppercase() else text
    }
}

/** Numbers, symbols and addresses are the same in every language. */
internal fun isTranslatable(text: String): Boolean =
    text.count { it.isLetter() } >= 2 && !ADDRESS.matches(text.trim())
