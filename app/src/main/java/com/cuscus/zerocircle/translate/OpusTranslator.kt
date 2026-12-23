package com.cuscus.zerocircle.translate

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import java.nio.LongBuffer
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask

/** The files of a model, as direct buffers. */
internal class ModelNetworks(
    /** Reads the sentence. */
    val encoder: ByteBuffer,

    /** Writes one token at a time. */
    val decoder: ByteBuffer,

    /** Part of the app: finds the best token in the answer of the decoder. */
    val choice: ByteBuffer
)

/** Translates one sentence at a time with an Opus-MT model. */
internal class OpusTranslator private constructor(
    private val environment: OrtEnvironment,
    private val tokenizer: MarianTokenizer,
    private val encoder: OrtSession,
    private val decoder: OrtSession,
    private val choice: OrtSession
) : AutoCloseable {
    private val padding = tensor(longArrayOf(tokenizer.config.padId.toLong()), longArrayOf(1, 1))
    private val scores = setOf(decoder.outputNames.first())

    /** Languages to choose from, or empty when the model writes only one. */
    val targets: Set<String> get() = tokenizer.targetTokens.keys

    /** @param target used only by the models that write several languages. */
    fun translate(text: String, target: String): String {
        if (text.isBlank()) return text
        val ids = tokenizer.encode(text, target)
        val shape = longArrayOf(1, ids.size.toLong())
        return tensor(ids, shape).use { input ->
            tensor(LongArray(ids.size) { 1L }, shape).use { mask ->
                val reading = encoder.inputNames.associateWith { if ("mask" in it) mask else input }
                encoder.run(reading).use { result ->
                    // The encoder output stays in native memory: only its handle is passed on.
                    tokenizer.decode(write(result.get(0) as OnnxTensor, mask, ids.size))
                }
            }
        }
    }

    private fun write(states: OnnxTensor, mask: OnnxTensor, length: Int): IntArray =
        GreedyDecoder.decode(tokenizer.config, length * MAX_GROWTH + EXTRA_TOKENS) { written ->
            val ids = LongArray(written.size) { written[it].toLong() }
            tensor(ids, longArrayOf(1, ids.size.toLong())).use { input ->
                val feeds = decoder.inputNames.associateWith { name ->
                    when {
                        "hidden_states" in name -> states
                        "mask" in name -> mask
                        else -> input
                    }
                }
                decoder.run(feeds, scores).use { best(it.get(0) as OnnxTensor) }
            }
        }

    /** The scores are millions of bytes: they are never copied out of the native memory. */
    private fun best(logits: OnnxTensor): Int =
        choice.run(mapOf("logits" to logits, "padding" to padding)).use {
            (it.get(0) as OnnxTensor).longBuffer.get(0).toInt()
        }

    private fun tensor(values: LongArray, shape: LongArray): OnnxTensor =
        OnnxTensor.createTensor(environment, LongBuffer.wrap(values), shape)

    override fun close() {
        padding.close()
        encoder.close()
        decoder.close()
        choice.close()
    }

    companion object {
        private const val MAX_THREADS = 4

        /** A translation is never much longer than this: beyond it the model is stuck. */
        private const val MAX_GROWTH = 3
        private const val EXTRA_TOKENS = 16

        /**
         * Loads the parts at the same time, because the user is waiting.
         *
         * @param tokenizer reads the vocabulary, which also takes time.
         */
        fun open(networks: ModelNetworks, tokenizer: () -> MarianTokenizer): OpusTranslator {
            val environment = OrtEnvironment.getEnvironment().apply { setTelemetry(false) }
            val decoder = FutureTask { load(environment, networks.decoder) }
            val encoder = FutureTask { load(environment, networks.encoder) }
            listOf(decoder, encoder).forEach { Thread(it, "model").start() }
            val opened = mutableListOf<AutoCloseable>()
            try {
                val words = runCatching(tokenizer)
                // Both are awaited before anything can fail, so none is left open.
                val sessions = listOf(encoder, decoder).map { task -> runCatching { task.get() } }
                sessions.forEach { it.getOrNull()?.let(opened::add) }
                val (reading, writing) = sessions.map { it.getOrThrow() }
                val choosing = load(environment, networks.choice).also(opened::add)
                return OpusTranslator(environment, words.getOrThrow(), reading, writing, choosing)
            } catch (error: Throwable) {
                opened.forEach { it.close() }
                throw if (error is ExecutionException) error.cause ?: error else error
            }
        }

        private fun load(environment: OrtEnvironment, model: ByteBuffer): OrtSession =
            OrtSession.SessionOptions().use { options ->
                val cores = Runtime.getRuntime().availableProcessors()
                options.setIntraOpNumThreads(cores.coerceIn(1, MAX_THREADS))
                // Without this the vocabulary, 41 million numbers, is unpacked for every token.
                options.addConfigEntry("session.disable_quant_qdq", "1")
                environment.createSession(model, options)
            }
    }
}
