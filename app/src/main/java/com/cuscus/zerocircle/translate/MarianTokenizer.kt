package com.cuscus.zerocircle.translate

/*
 * The text side of an Opus-MT model (Marian, as Hugging Face ships it): the
 * pieces of the source language's SentencePiece model looked up in the
 * model's vocabulary, the end-of-sentence token after them; on the way back,
 * the pieces of the ids the model gave, joined, their spaces put back.
 */

/** The special tokens of a model, which Opus-MT always names in the same way. */
class MarianConfig(val eosId: Int, val padId: Int) {
    /** The padding also starts the decoder, and is never written. */
    val decoderStartId: Int get() = padId

    companion object {
        fun fromVocab(vocab: Map<String, Int>): MarianConfig = MarianConfig(
            eosId = requireNotNull(vocab["</s>"]) { "No end of sentence" },
            padId = requireNotNull(vocab["<pad>"]) { "No padding" }
        )
    }
}

class MarianTokenizer(
    private val source: SentencePieceModel,
    /** Every token's id (vocab.json). */
    private val vocab: Map<String, Int>,
    val config: MarianConfig,
) {
    private val pieces: Array<String?> = arrayOfNulls<String>((vocab.values.maxOrNull() ?: -1) + 1).also { array ->
        for ((piece, id) in vocab) if (id >= 0) array[id] = piece
    }

    private val unknownId: Int = vocab["<unk>"] ?: 1

    /**
     * The target languages the model writes, when it writes several: the
     * tokens like ">>ita<<" its vocabulary has (one goes before the text), by
     * the language each names (as a two-letter code where there is one).
     */
    val targetTokens: Map<String, String> = vocab.keys.mapNotNull { token ->
        TARGET_TOKEN.matchEntire(token)?.let { Languages.normalize(it.groupValues[1]) to token }
    }.toMap()

    /**
     * The ids of [text], for the encoder: [target]'s token first when the model
     * writes several languages, then the text's pieces, then the end of the
     * sentence. At most [maxTokens] in all.
     */
    fun encode(text: String, target: String? = null, maxTokens: Int = 256): LongArray {
        val out = ArrayList<Long>()
        target?.let { lang -> targetTokens[Languages.normalize(lang)]?.let { token -> vocab[token]?.let { out += it.toLong() } } }
        for (piece in source.encode(text)) {
            if (out.size >= maxTokens - 1) break
            out += (vocab[piece] ?: unknownId).toLong()
        }
        out += config.eosId.toLong()
        return out.toLongArray()
    }

    /** The text the model wrote as [ids]: special tokens left out, its spaces put back. */
    fun decode(ids: IntArray): String {
        val text = StringBuilder()
        for (id in ids) {
            if (id == config.eosId || id == config.padId || id == unknownId) continue
            val piece = pieces.getOrNull(id) ?: continue
            if (TARGET_TOKEN.matches(piece) || (piece.startsWith("<") && piece.endsWith(">"))) continue
            text.append(piece)
        }
        return text.toString().replace(SentencePieceModel.SPACE, " ").replace(Regex(" +"), " ").trim()
    }

    companion object {
        private val TARGET_TOKEN = Regex(">>([A-Za-z_]+)<<")
    }
}

/**
 * The model's words one at a time, each the likeliest (greedy search): [next]
 * gives, for the ids written so far (the decoder's start first), the scores
 * of every id for the next one. Ends at the end-of-sentence id, after
 * [maxNew] ids, or when the same id comes [MAX_REPEAT] times in a row (a
 * model stuck on a word). The ids written, without the start.
 */
object GreedyDecoder {

    const val MAX_REPEAT = 4

    fun decode(config: MarianConfig, maxNew: Int, next: (IntArray) -> FloatArray): IntArray {
        val out = ArrayList<Int>()
        out += config.decoderStartId
        var run = 0
        repeat(maxNew) {
            val scores = next(out.toIntArray())
            var best = -1
            var bestScore = Float.NEGATIVE_INFINITY
            for (i in scores.indices) {
                if (i == config.padId) continue
                val s = scores[i]
                if (s > bestScore) {
                    bestScore = s
                    best = i
                }
            }
            if (best < 0 || best == config.eosId) return out.drop(1).toIntArray()
            run = if (best == out.last()) run + 1 else 1
            if (run >= MAX_REPEAT) return out.drop(1).toIntArray()
            out += best
        }
        return out.drop(1).toIntArray()
    }
}
