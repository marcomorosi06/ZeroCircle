package com.cuscus.zerocircle.translate

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import java.nio.LongBuffer

/**
 * Translates one sentence at a time with an Opus-MT model.
 *
 * @param encoder a direct buffer with the network that reads the sentence.
 * @param decoder a direct buffer with the network that writes one token at a time.
 */
internal class OpusTranslator(
    private val tokenizer: MarianTokenizer,
    encoder: ByteBuffer,
    decoder: ByteBuffer
) : AutoCloseable {
    private val environment = OrtEnvironment.getEnvironment().apply { setTelemetry(false) }
    private val encoder = load(encoder)
    private val decoder = try {
        load(decoder)
    } catch (error: Throwable) {
        this.encoder.close()
        throw error
    }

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
                    val written = write(result.get(0) as OnnxTensor, mask, ids.size)
                    tokenizer.decode(written)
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
                decoder.run(feeds).use { result ->
                    // Only the scores of the token after the last one are needed.
                    val scores = result.get(0) as OnnxTensor
                    val size = scores.info.shape.last().toInt()
                    val buffer = scores.floatBuffer
                    buffer.position(buffer.limit() - size)
                    FloatArray(size).also { buffer.get(it) }
                }
            }
        }

    private fun tensor(values: LongArray, shape: LongArray): OnnxTensor =
        OnnxTensor.createTensor(environment, LongBuffer.wrap(values), shape)

    private fun load(model: ByteBuffer): OrtSession = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, MAX_THREADS))
        environment.createSession(model, options)
    }

    override fun close() {
        encoder.close()
        decoder.close()
    }

    private companion object {
        const val MAX_THREADS = 4

        /** A translation is never much longer than this: beyond it the model is stuck. */
        const val MAX_GROWTH = 3
        const val EXTRA_TOKENS = 16
    }
}
