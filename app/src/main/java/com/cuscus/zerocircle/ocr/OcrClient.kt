package com.cuscus.zerocircle.ocr

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.SharedMemory
import android.system.OsConstants
import android.util.Log
import com.cuscus.zerocircle.assist.Box
import com.cuscus.zerocircle.assist.Word
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** What is already known while an image is being read. */
internal interface ReadingListener {
    /** Where the lines are, in reading order. */
    fun onLines(lines: List<Box>)

    /** Some more words, in any order. */
    fun onWords(words: List<Word>)
}

/**
 * Talks to [OcrService]. Use it from the main thread, and close it when done. It reads one
 * image at a time: a new request replaces the one before it.
 */
internal class OcrClient(context: Context) {
    private val context = context.applicationContext
    private var connection: Connection? = null
    private var request: Request? = null
    private val handler = Handler(Looper.getMainLooper())
    private val closeIdle = Runnable { close() }

    /** Starts the isolated process, which also begins to load the models. */
    fun open() {
        if (connection != null) return
        val opened = Connection()
        val isBound = context.bindService(
            Intent(context, OcrService::class.java), opened, Context.BIND_AUTO_CREATE
        )
        if (!isBound) opened.fail(OcrStage.START)
        connection = opened
    }

    /** Ends the isolated process and frees its memory. */
    fun close() {
        handler.removeCallbacks(closeIdle)
        connection?.let {
            it.fail(OcrStage.CRASH)
            context.unbindService(it)
        }
        connection = null
    }

    /** Asks to read the line at this point before the others. */
    fun focus(x: Float, y: Float) {
        val current = request ?: return
        current.send(OcrService.FOCUS) {
            data = Bundle().apply {
                putFloat(OcrService.KEY_X, x)
                putFloat(OcrService.KEY_Y, y)
            }
        }
    }

    /**
     * Returns the words with their position in the bitmap, or where reading failed.
     *
     * @param bitmap an image in ordinary memory, with 8 bits for each color.
     */
    suspend fun read(bitmap: Bitmap, listener: ReadingListener? = null): OcrResult {
        handler.removeCallbacks(closeIdle)
        // It was closed to save memory, or it crashed on the last image: this one is another.
        if (connection?.isBroken != false) {
            close()
            open()
        }
        val result = try {
            withTimeoutOrNull(TIMEOUT_MILLIS) { answer(bitmap, listener) }
                ?: OcrResult.Failed(OcrStage.TIMEOUT)
        } finally {
            // While a page is only being looked at, its models give their memory back.
            handler.removeCallbacks(closeIdle)
            if (connection != null) handler.postDelayed(closeIdle, IDLE_MILLIS)
        }
        if (result is OcrResult.Failed) Log.w(OcrService.TAG, "Reading failed: ${result.code}")
        return result
    }

    private suspend fun answer(bitmap: Bitmap, listener: ReadingListener?): OcrResult {
        val current = connection ?: return OcrResult.Failed(OcrStage.START)
        val service = current.service.await() ?: return current.failure
        val image = withContext(Dispatchers.Default) { runCatching { share(bitmap) } }
            .getOrElse {
                return OcrResult.Failed(
                    OcrStage.SHARE, it.javaClass.simpleName, it.stackTraceToString()
                )
            }
        return image.memory.use {
            val asked = Request(++lastId, service, listener)
            request = asked
            current.waiting = asked.answer
            try {
                val isSent = asked.send(OcrService.READ) {
                    data = image.data
                    replyTo = Messenger(
                        Handler(Looper.getMainLooper()) { reply ->
                            asked.receive(reply, image.facts)
                            true
                        }
                    )
                }
                if (!isSent) current.fail(OcrStage.CRASH)
                asked.answer.await()
            } finally {
                // Nobody waits any more, for example because the screen has already changed.
                if (!asked.answer.isCompleted) asked.send(OcrService.CANCEL)
                if (request === asked) request = null
            }
        }
    }

    private class Image(val memory: SharedMemory, val data: Bundle, val facts: String)

    /** Puts the pixels in memory that both processes can read, without any file. */
    private fun share(bitmap: Bitmap): Image {
        val memory = SharedMemory.create(null, bitmap.byteCount)
        val buffer = memory.mapReadWrite()
        bitmap.copyPixelsToBuffer(buffer)
        SharedMemory.unmap(buffer)
        memory.setProtect(OsConstants.PROT_READ)
        val data = Bundle().apply {
            putParcelable(OcrService.KEY_PIXELS, memory)
            putInt(OcrService.KEY_WIDTH, bitmap.width)
            putInt(OcrService.KEY_HEIGHT, bitmap.height)
            putInt(OcrService.KEY_STRIDE, bitmap.rowBytes / BYTES_PER_PIXEL)
        }
        return Image(memory, data, imageFacts(bitmap))
    }

    private class Request(
        private val id: Int,
        private val service: Messenger,
        private val listener: ReadingListener?
    ) {
        val answer = CompletableDeferred<OcrResult>()

        fun send(what: Int, content: Message.() -> Unit = {}): Boolean = runCatching {
            service.send(Message.obtain(null, what).apply { arg1 = id }.apply(content))
        }.isSuccess

        fun receive(reply: Message, facts: String) {
            if (reply.arg1 != id || answer.isCompleted) return
            when (reply.what) {
                OcrService.LINES -> unpackBoxes(reply.data.getFloatArray(OcrService.KEY_LINES))
                    ?.let { listener?.onLines(it) }

                OcrService.WORDS -> unpack(reply.data)?.let { listener?.onWords(it) }
                OcrService.DONE -> answer.complete(done(reply.data, facts))
                OcrService.FAILED -> answer.complete(failed(reply.data))
            }
        }

        private fun done(data: Bundle, facts: String): OcrResult {
            val words = unpack(data) ?: return OcrResult.Failed(OcrStage.READ, "answer")
            val shapes = unpackShapes(
                unpackBoxes(data.getFloatArray(OcrService.KEY_SHAPES)),
                data.getIntArray(OcrService.KEY_SHAPE_COUNTS)
            ) ?: return OcrResult.Failed(OcrStage.READ, "shapes")
            val peak = data.getFloat(OcrService.KEY_PEAK)
            return OcrResult.Done(
                words, shapes, "$facts\nLines ${shapes.size}, peak $peak, words ${words.size}"
            )
        }

        private fun failed(data: Bundle): OcrResult {
            val name = data.getString(OcrService.KEY_STAGE)
            return OcrResult.Failed(
                stage = OcrStage.entries.firstOrNull { it.name == name } ?: OcrStage.READ,
                detail = data.getString(OcrService.KEY_DETAIL).orEmpty(),
                trace = data.getString(OcrService.KEY_TRACE).orEmpty()
            )
        }
    }

    /** One process for each time the overlay is opened. */
    private class Connection : ServiceConnection {
        val service = CompletableDeferred<Messenger?>()
        var waiting: CompletableDeferred<OcrResult>? = null
        var failure = OcrResult.Failed(OcrStage.START)
            private set
        var isBroken = false
            private set

        fun fail(stage: OcrStage) {
            isBroken = true
            failure = OcrResult.Failed(stage)
            service.complete(null)
            waiting?.complete(failure)
        }

        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service.complete(Messenger(binder))
        }

        override fun onServiceDisconnected(name: ComponentName?) = fail(OcrStage.CRASH)

        override fun onBindingDied(name: ComponentName?) = fail(OcrStage.CRASH)

        override fun onNullBinding(name: ComponentName?) = fail(OcrStage.START)
    }

    private companion object {
        const val TIMEOUT_MILLIS = 30_000L
        const val IDLE_MILLIS = 60_000L
        const val BYTES_PER_PIXEL = 4

        /** Shared by all the clients, because the process that answers is only one. */
        var lastId = 0
    }
}
