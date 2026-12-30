package com.cuscus.zerocircle.ocr

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.RemoteException
import android.os.SharedMemory
import android.os.SystemClock
import android.util.Log
import androidx.core.os.BundleCompat
import com.cuscus.zerocircle.assist.Word
import java.util.concurrent.ConcurrentHashMap

/**
 * Reads screens inside an isolated process: it has no permissions, no network and no
 * access to the files of the app. If a crafted image ever broke the native code, there
 * would be nothing to take from here.
 */
class OcrService : Service() {
    private val thread = HandlerThread("ocr")

    /** Kept as a result: after a failure Java hides the first and only useful error. */
    private val engine by lazy {
        runCatching { OcrEngine(assets) }.onFailure { Log.e(TAG, "Models not loaded", it) }
    }
    private lateinit var messenger: Messenger

    /** Images that nobody waits for any more. */
    private val stopped: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    /** Where the finger is, for each image that is being read. */
    private val focus = ConcurrentHashMap<Int, Pair<Float, Float>>()

    override fun onCreate() {
        super.onCreate()
        thread.start()
        val worker = Handler(thread.looper)
        // Load the models now, while the user is still looking at the screen.
        worker.post { engine }
        // Requests are received on another thread, so they can change a reading in progress.
        messenger = Messenger(
            Handler(Looper.getMainLooper()) { message ->
                receive(message, worker)
                true
            }
        )
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onDestroy() {
        super.onDestroy()
        // The process only exists for this: ending it erases every trace of the screen.
        Process.killProcess(Process.myPid())
    }

    private fun receive(message: Message, worker: Handler) {
        val id = message.arg1
        when (message.what) {
            READ -> {
                // Android reuses the message after this method: what it contains is taken now.
                val data = message.data
                val client = message.replyTo ?: return
                worker.post { answer(id, data, client) }
            }

            FOCUS -> focus[id] = message.data.getFloat(KEY_X) to message.data.getFloat(KEY_Y)
            CANCEL -> stopped += id
        }
    }

    private fun answer(id: Int, data: Bundle, client: Messenger) {
        val start = SystemClock.elapsedRealtime()
        val loadError = engine.exceptionOrNull()
        val reply = if (loadError != null) {
            failure(OcrStage.LOAD, loadError)
        } else {
            runCatching { read(engine.getOrThrow(), data, Progress(id, client)) }.fold(
                onSuccess = { reading ->
                    // Only numbers: the text of the screen is never logged.
                    val millis = SystemClock.elapsedRealtime() - start
                    Log.i(TAG, "Read ${reading.words.size} words in $millis ms")
                    Message.obtain(null, DONE).apply {
                        this.data = pack(reading.words).apply {
                            putFloatArray(KEY_SHAPES, packBoxes(reading.shapes.flatten()))
                            putIntArray(KEY_SHAPE_COUNTS, IntArray(reading.shapes.size) { reading.shapes[it].size })
                            putFloat(KEY_PEAK, reading.peak)
                        }
                    }
                },
                onFailure = { error ->
                    if (error is ReadingStopped) return forget(id)
                    Log.e(TAG, "Image not read", error)
                    failure(OcrStage.READ, error)
                }
            )
        }
        client.reply(id, reply)
        forget(id)
    }

    private fun forget(id: Int) {
        stopped -= id
        focus -= id
    }

    private fun Messenger.reply(id: Int, message: Message) {
        message.arg1 = id
        try {
            send(message)
        } catch (_: RemoteException) {
            // The overlay was closed in the meantime.
            stopped += id
        }
    }

    private inner class Progress(
        private val id: Int,
        private val client: Messenger
    ) : ReadingProgress {
        override val isWanted: Boolean get() = id !in stopped
        override val focus: Pair<Float, Float>? get() = this@OcrService.focus[id]

        override fun onLines(lines: List<LineArea>) = client.reply(
            id,
            Message.obtain(null, LINES).apply {
                data = Bundle().apply { putFloatArray(KEY_LINES, packBoxes(lines.map { it.toBox() })) }
            }
        )

        override fun onWords(words: List<Word>) =
            client.reply(id, Message.obtain(null, WORDS).apply { data = pack(words) })
    }

    private fun failure(stage: OcrStage, error: Throwable): Message =
        Message.obtain(null, FAILED).apply {
            data = Bundle().apply {
                putString(KEY_STAGE, stage.name)
                putString(KEY_DETAIL, (error.cause ?: error).javaClass.simpleName)
                putString(KEY_TRACE, error.stackTraceToString().take(MAX_TRACE))
            }
        }

    private fun read(engine: OcrEngine, data: Bundle, progress: ReadingProgress): Reading {
        // The compat version avoids a defect of this method in Android 13.
        val memory = requireNotNull(
            BundleCompat.getParcelable(data, KEY_PIXELS, SharedMemory::class.java)
        )
        return memory.use {
            val pixels = it.mapReadOnly()
            try {
                engine.read(
                    pixels = pixels,
                    width = data.getInt(KEY_WIDTH),
                    height = data.getInt(KEY_HEIGHT),
                    stride = data.getInt(KEY_STRIDE),
                    progress = progress
                )
            } finally {
                SharedMemory.unmap(pixels)
            }
        }
    }

    internal companion object {
        const val TAG = "ZeroOcr"

        // Requests. The first argument of every message is the number of the image.
        const val READ = 1
        const val FOCUS = 2
        const val CANCEL = 3

        // Answers. The first two can come before the final one.
        const val LINES = 4
        const val WORDS = 5
        const val DONE = 6
        const val FAILED = 7

        const val KEY_PIXELS = "pixels"
        const val KEY_WIDTH = "width"
        const val KEY_HEIGHT = "height"
        const val KEY_STRIDE = "stride"
        const val KEY_X = "x"
        const val KEY_Y = "y"
        const val KEY_LINES = "lineBoxes"
        const val KEY_SHAPES = "shapes"
        const val KEY_SHAPE_COUNTS = "shapeCounts"
        const val KEY_PEAK = "peak"
        const val KEY_STAGE = "stage"
        const val KEY_DETAIL = "detail"
        const val KEY_TRACE = "trace"
        private const val MAX_TRACE = 4_000
    }
}
