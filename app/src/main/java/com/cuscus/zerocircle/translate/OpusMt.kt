package com.cuscus.zerocircle.translate

/**
 * The translation models: Opus-MT, by the University of Helsinki (CC BY 4.0), converted
 * to ONNX by Xenova. The app has no internet access, so the browser downloads the files
 * and the user imports them. A pair without its own model goes through English.
 */
internal object OpusMt {
    private const val HUB = "https://huggingface.co"
    private val REPO = Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")

    /** The files of a model. They have the same names for every pair. */
    enum class Kind(val fileName: String, val path: String) {
        VOCAB("vocab.json", "vocab.json"),
        SOURCE("source.spm", "source.spm"),
        ENCODER("encoder_model_quantized.onnx", "onnx/encoder_model_quantized.onnx"),
        DECODER("decoder_model_quantized.onnx", "onnx/decoder_model_quantized.onnx");

        companion object {
            /** Also accepts the names of repeated downloads, such as "vocab (1).json". */
            fun of(name: String): Kind? {
                val lower = name.lowercase()
                return when {
                    lower.startsWith("vocab") &&
                        (lower.endsWith(".json") || lower.endsWith(".txt")) -> VOCAB

                    lower.startsWith("source") && lower.endsWith(".spm") -> SOURCE
                    !lower.endsWith(".onnx") || "past" in lower || "merged" in lower -> null
                    lower.startsWith("encoder_model") -> ENCODER
                    lower.startsWith("decoder_model") -> DECODER
                    else -> null
                }
            }
        }
    }

    /** Phone browsers show a JSON file instead of saving it, but its page has a button. */
    fun link(repo: String, kind: Kind): String =
        if (kind == Kind.VOCAB) "$HUB/$repo/blob/main/${kind.path}"
        else "$HUB/$repo/resolve/main/${kind.path}?download=true"

    /** True for names like "owner/opus-mt-en-it". */
    fun isRepo(name: String): Boolean = REPO.matches(name) && Languages.pairOf(name) != null

    /** Models known to exist. Any other one can be added by name. */
    val SUGGESTED: List<String> = listOf(
        "en-it", "it-en", "en-es", "es-en", "en-fr", "fr-en", "en-de", "de-en",
        "en-nl", "nl-en", "en-ro", "en-ru", "ru-en", "en-sv", "sv-en", "en-fi", "fi-en",
        "en-zh", "zh-en", "en-ar", "ar-en", "en-hi", "hi-en", "en-af", "af-en",
        "it-es", "es-it", "es-fr", "fr-es", "de-fr", "fr-de", "de-es", "es-de",
        "ru-uk", "uk-ru", "mul-en", "en-mul"
    ).map { "Xenova/opus-mt-$it" }
}

/** @param sources languages it reads, or empty for any of them. */
internal data class InstalledModel(
    val id: String,
    val repo: String,
    val sources: Set<String>,
    val targets: Set<String>,
    val bytes: Long
) {
    val ability: TranslationAbility get() = TranslationAbility(id, sources, targets, targets.size > 1)
}
