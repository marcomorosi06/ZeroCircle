package com.cuscus.zerocircle.ocr

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.res.AssetManager
import java.nio.ByteBuffer
import java.nio.FloatBuffer
import java.nio.LongBuffer

/** Loads the models included in the app and reads images with them. */
internal class OcrEngine(private val assets: AssetManager) {
    private val environment = OrtEnvironment.getEnvironment().apply { setTelemetry(false) }
    private val prepare = load("prepare.onnx")
    private val detector = load("detector.onnx")
    private val shrink = load("shrink.onnx")
    private val recognizer = load("recognizer.onnx")
    private val best = load("best.onnx")
    private val reader = ScreenReader(
        detector = TextDetector(),
        recognizer = TextRecognizer(
            bytes("characters.txt").decodeToString().trimEnd('\n').split('\n')
        )
    )

    /**
     * Reads an image given as red, green, blue and alpha bytes.
     *
     * @param pixels a direct buffer, which the native code uses without copying it.
     * @param stride pixels of a row in memory, which can be more than [width].
     */
    fun read(
        pixels: ByteBuffer,
        width: Int,
        height: Int,
        stride: Int,
        progress: ReadingProgress
    ): Reading {
        val shape = longArrayOf(height.toLong(), stride.toLong(), BYTES_PER_PIXEL.toLong())
        val brightness = Brightness { x, y ->
            pixels.get((y * stride + x) * BYTES_PER_PIXEL + GREEN).toInt() and 0xFF
        }
        return OnnxTensor.createTensor(environment, pixels, shape, OnnxJavaType.UINT8).use {
            reader.read(Models(it, brightness, width, height), progress)
        }
    }

    private inner class Models(
        private val pixels: OnnxTensor,
        override val brightness: Brightness,
        override val imageWidth: Int,
        override val imageHeight: Int
    ) : OcrModels {

        override fun findText(width: Int, height: Int): TextMap {
            val all = LineArea(0, 0, imageWidth, imageHeight)
            return prepared(all, width, height, DETECTOR_MEAN, DETECTOR_DEVIATION) { input ->
                detector.on(input) { map ->
                    shrink.on(map) { small ->
                        val (_, _, rows, columns) = small.info.shape
                        TextMap(small.floats(), columns.toInt(), rows.toInt())
                    }
                }
            }
        }

        override fun readLine(area: LineArea, width: Int, height: Int): LineSteps =
            prepared(area, width, height, RECOGNIZER_MEAN, RECOGNIZER_DEVIATION) { input ->
                recognizer.on(input) { scores ->
                    best.run(mapOf(best.inputNames.first() to scores)).use { result ->
                        val characters = (result.get("character").get() as OnnxTensor).longBuffer
                        LineSteps(
                            characters = IntArray(characters.remaining()) { characters.get().toInt() },
                            confidence = (result.get("confidence").get() as OnnxTensor).floats()
                        )
                    }
                }
            }

        private fun <T> prepared(
            area: LineArea,
            width: Int,
            height: Int,
            mean: FloatArray,
            deviation: FloatArray,
            block: (OnnxTensor) -> T
        ): T {
            val extra = mapOf(
                "start" to longs(area.top, area.left),
                "end" to longs(area.bottom, area.right),
                "size" to longs(1, COLORS, height, width),
                "mean" to colors(mean),
                "deviation" to colors(deviation)
            )
            try {
                return prepare.run(extra + ("pixels" to pixels)).use { block(it.get(0) as OnnxTensor) }
            } finally {
                extra.values.forEach { it.close() }
            }
        }
    }

    private fun longs(vararg values: Int): OnnxTensor {
        val data = LongBuffer.wrap(LongArray(values.size) { values[it].toLong() })
        return OnnxTensor.createTensor(environment, data, longArrayOf(values.size.toLong()))
    }

    private fun colors(values: FloatArray): OnnxTensor =
        OnnxTensor.createTensor(environment, FloatBuffer.wrap(values), longArrayOf(1, COLORS.toLong(), 1, 1))

    /** Runs a model with one input and one output. */
    private fun <T> OrtSession.on(input: OnnxTensor, block: (OnnxTensor) -> T): T =
        run(mapOf(inputNames.first() to input)).use { block(it.get(0) as OnnxTensor) }

    private fun OnnxTensor.floats(): FloatArray {
        val buffer = floatBuffer
        return FloatArray(buffer.remaining()).also { buffer.get(it) }
    }

    private fun bytes(name: String): ByteArray = assets.open("ocr/$name").use { it.readBytes() }

    private fun load(name: String): OrtSession = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, MAX_THREADS))
        environment.createSession(bytes(name), options)
    }

    private companion object {
        const val BYTES_PER_PIXEL = 4
        const val GREEN = 1
        const val COLORS = 3

        /** More threads would only wake the slow cores and use more battery. */
        const val MAX_THREADS = 4

        // Values used to train each model, for pixels from 0 to 255.
        val DETECTOR_MEAN = floatArrayOf(0.485f * 255f, 0.456f * 255f, 0.406f * 255f)
        val DETECTOR_DEVIATION = floatArrayOf(0.229f * 255f, 0.224f * 255f, 0.225f * 255f)
        val RECOGNIZER_MEAN = floatArrayOf(127.5f, 127.5f, 127.5f)
        val RECOGNIZER_DEVIATION = floatArrayOf(127.5f, 127.5f, 127.5f)
    }
}
