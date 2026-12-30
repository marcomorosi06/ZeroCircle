package com.cuscus.zerocircle.translate

/**
 * Sentences already translated while the overlay is open. When the user scrolls, most of
 * the screen is the same as before and comes back at once. It is only in memory, and it
 * ends with the overlay like everything else about the screen.
 */
internal class TranslationMemory(private val limit: Int = MAX_SENTENCES) {
    private data class Key(val model: String, val target: String, val sentence: String)

    /** The sentences not used for the longest time are forgotten first. */
    private val sentences = object : LinkedHashMap<Key, String>(INITIAL, LOAD, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, String>?): Boolean =
            size > limit
    }

    fun find(model: String, target: String, sentence: String): String? =
        sentences[Key(model, target, sentence)]

    /** All the translations, or null when even one of them is missing. */
    fun findAll(model: String, target: String, texts: List<String>): List<String>? {
        val found = texts.map { find(model, target, it) ?: return null }
        return found
    }

    fun keep(model: String, target: String, sentence: String, translation: String) {
        sentences[Key(model, target, sentence)] = translation
    }

    fun clear() = sentences.clear()

    private companion object {
        const val MAX_SENTENCES = 2_000
        const val INITIAL = 256
        const val LOAD = 0.75f
    }
}
