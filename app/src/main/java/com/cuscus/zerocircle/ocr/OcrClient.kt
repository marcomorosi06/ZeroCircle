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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Talks to [OcrService]. Use it from the main thread, and close it when done. */
internal class OcrClient(context: Context) {
    private val context = context.applicationContext
    private var connection: Connection? = null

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
        connection?.let {
            it.fail(OcrStage.CRASH)
            context.unbindService(it)
        }
        connection = null
    }

    /** Returns the words with their position in the bitmap, or where reading failed. */
    suspend fun read(bitmap: Bitmap): OcrResult {
        val result = withTimeoutOrNull(TIMEOUT_MILLIS) { request(bitmap) }
            ?: OcrResult.Failed(OcrStage.TIMEOUT)
        if (result is OcrResult.Failed) Log.w(OcrService.TAG, "Reading failed: ${result.code}")
        return result
    }

    private suspend fun request(bitmap: Bitmap): OcrResult {
        val current = connection ?: return OcrResult.Failed(OcrStage.START)
        val service = current.service.await() ?: return current.failure
        val request = withContext(Dispatchers.Default) { runCatching { share(bitmap) } }
            .getOrElse {
                return OcrResult.Failed(
                    OcrStage.SHARE, it.javaClass.simpleName, it.stackTraceToString()
                )
            }
        return request.memory.use {
            val message = Message.obtain(null, OcrService.READ).apply {
                data = request.data
                replyTo = Messenger(
                    Handler(Looper.getMainLooper()) { reply ->
                        current.answer.complete(resultOf(reply, request.facts))
                        true
                    }
                )
            }
            runCatching { service.send(message) }.onFailure { current.fail(OcrStage.CRASH) }
            current.answer.await()
        }
    }

    private fun resultOf(reply: Message, facts: String): OcrResult {
        if (reply.what == OcrService.DONE) {
            val lines = reply.data.getInt(OcrService.KEY_LINES_FOUND)
            val peak = reply.data.getFloat(OcrService.KEY_PEAK)
            return unpack(reply.data)
                ?.let { OcrResult.Done(it, "$facts\nLines $lines, peak $peak, words ${it.size}") }
                ?: OcrResult.Failed(OcrStage.READ, "answer")
        }
        val name = reply.data.getString(OcrService.KEY_STAGE)
        return OcrResult.Failed(
            stage = OcrStage.entries.firstOrNull { it.name == name } ?: OcrStage.READ,
            detail = reply.data.getString(OcrService.KEY_DETAIL).orEmpty(),
            trace = reply.data.getString(OcrService.KEY_TRACE).orEmpty()
        )
    }

    private class Request(val memory: SharedMemory, val data: Bundle, val facts: String)

    /** Puts the pixels in memory that both processes can read, without any file. */
    private fun share(bitmap: Bitmap): Request {
        // The screenshot often lives in graphics memory, which cannot be read directly.
        val copy = requireNotNull(bitmap.copy(Bitmap.Config.ARGB_8888, false))
        try {
            val memory = SharedMemory.create(null, copy.byteCount)
            val buffer = memory.mapReadWrite()
            copy.copyPixelsToBuffer(buffer)
            SharedMemory.unmap(buffer)
            memory.setProtect(OsConstants.PROT_READ)
            val data = Bundle().apply {
                putParcelable(OcrService.KEY_PIXELS, memory)
                putInt(OcrService.KEY_WIDTH, copy.width)
                putInt(OcrService.KEY_HEIGHT, copy.height)
                putInt(OcrService.KEY_STRIDE, copy.rowBytes / Int.SIZE_BYTES)
            }
            return Request(memory, data, imageFacts(bitmap, copy))
        } finally {
            copy.recycle()
        }
    }

    /** One connection reads one screen: the overlay opens a new one each time. */
    private class Connection : ServiceConnection {
        val service = CompletableDeferred<Messenger?>()
        val answer = CompletableDeferred<OcrResult>()
        var failure = OcrResult.Failed(OcrStage.START)
            private set

        fun fail(stage: OcrStage) {
            failure = OcrResult.Failed(stage)
            service.complete(null)
            answer.complete(failure)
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
    }
}
