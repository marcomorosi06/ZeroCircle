package com.cuscus.zerocircle.ocr

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.RemoteException
import android.os.SharedMemory
import android.os.SystemClock
import android.util.Log
import androidx.core.os.BundleCompat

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

    override fun onCreate() {
        super.onCreate()
        thread.start()
        val handler = Handler(thread.looper) { message ->
            if (message.what == READ) answer(message)
            true
        }
        // Load the models now, while the user is still looking at the screen.
        handler.post { engine }
        messenger = Messenger(handler)
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onDestroy() {
        super.onDestroy()
        // The process only exists for this: ending it erases every trace of the screen.
        Process.killProcess(Process.myPid())
    }

    private fun answer(request: Message) {
        val start = SystemClock.elapsedRealtime()
        val loadError = engine.exceptionOrNull()
        val reply = if (loadError != null) {
            failure(OcrStage.LOAD, loadError)
        } else {
            runCatching { read(engine.getOrThrow(), request.data) }.fold(
                onSuccess = { reading ->
                    // Only numbers: the text of the screen is never logged.
                    val millis = SystemClock.elapsedRealtime() - start
                    Log.i(TAG, "Read ${reading.words.size} words in $millis ms")
                    Message.obtain(null, DONE).apply { data = pack(reading.words).apply {
                            putInt(KEY_LINES_FOUND, reading.lines)
                            putFloat(KEY_PEAK, reading.peak)
                        }
                    }
                },
                onFailure = { error ->
                    Log.e(TAG, "Image not read", error)
                    failure(OcrStage.READ, error)
                }
            )
        }
        try {
            request.replyTo.send(reply)
        } catch (_: RemoteException) {
            // The overlay was closed in the meantime.
        }
    }

    private fun failure(stage: OcrStage, error: Throwable): Message =
        Message.obtain(null, FAILED).apply {
            data = Bundle().apply {
                putString(KEY_STAGE, stage.name)
                putString(KEY_DETAIL, (error.cause ?: error).javaClass.simpleName)
                putString(KEY_TRACE, error.stackTraceToString().take(MAX_TRACE))
            }
        }

    private fun read(engine: OcrEngine, data: Bundle): Reading {
        // The compat version avoids a defect of this method in Android 13.
        val memory = requireNotNull(
            BundleCompat.getParcelable(data, KEY_PIXELS, SharedMemory::class.java)
        )
        return memory.use {
            val pixels = it.mapReadOnly()
            try {
                engine.read(
                    pixels, data.getInt(KEY_WIDTH), data.getInt(KEY_HEIGHT), data.getInt(KEY_STRIDE)
                )
            } finally {
                SharedMemory.unmap(pixels)
            }
        }
    }

    internal companion object {
        const val TAG = "ZeroOcr"
        const val READ = 1
        const val DONE = 2
        const val FAILED = 3
        const val KEY_PIXELS = "pixels"
        const val KEY_WIDTH = "width"
        const val KEY_HEIGHT = "height"
        const val KEY_STRIDE = "stride"
        const val KEY_LINES_FOUND = "linesFound"
        const val KEY_PEAK = "peak"
        const val KEY_STAGE = "stage"
        const val KEY_DETAIL = "detail"
        const val KEY_TRACE = "trace"
        private const val MAX_TRACE = 4_000
    }
}
