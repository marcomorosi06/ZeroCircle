package com.cuscus.zerocircle.translate

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal sealed interface Translated {
    /** @param targets languages the model can write, or empty when it is only one. */
    class Done(val texts: List<String>, val targets: Set<String>) : Translated

    /** @param code type of the error. It never contains the text. */
    class Failed(val code: String) : Translated
}

/** Talks to [TranslateService]. Use it from the main thread, and close it when done. */
internal class TranslateClient(context: Context) {
    private val context = context.applicationContext
    private var connection: Connection? = null
    private val handler = Handler(Looper.getMainLooper())
    private val closeIdle = Runnable { close() }

    /** Starts the isolated process, so it is ready for the first request. */
    fun open() {
        connect()
        closeLater()
    }

    /** @param folder where the files of the model are, with their standard names. */
    suspend fun translate(
        id: String,
        folder: File,
        texts: List<String>,
        target: String
    ): Translated {
        val current = connect()
        handler.removeCallbacks(closeIdle)
        val answer = CompletableDeferred<Translated>()
        current.waiting += answer
        val number = ++lastNumber
        var isAnswered = false
        try {
            val result = withTimeoutOrNull(TIMEOUT_MILLIS) {
                val service = current.service.await() ?: return@withTimeoutOrNull null
                send(service, number, id, folder, texts, target, answer)
                answer.await()
            }
            isAnswered = true
            // A process that ended or hangs is of no use to the next request.
            if (connection === current && (result == null || current.isBroken)) close()
            return result ?: Translated.Failed(if (current.isBroken) "CRASH" else "TIMEOUT")
        } finally {
            current.waiting -= answer
            // The model stays loaded: only this request is not needed any more.
            if (!isAnswered) current.stop(number)
            if (current.waiting.isEmpty()) closeLater()
        }
    }

    /** A model takes hundreds of megabytes: they go back to the phone when nobody uses it. */
    private fun closeLater() {
        handler.removeCallbacks(closeIdle)
        if (connection != null) handler.postDelayed(closeIdle, IDLE_MILLIS)
    }

    /** Ends the isolated process and frees its memory. */
    fun close() {
        handler.removeCallbacks(closeIdle)
        connection?.let {
            it.fail()
            context.unbindService(it)
        }
        connection = null
    }

    private fun connect(): Connection = connection ?: Connection().also {
        val intent = Intent(context, TranslateService::class.java)
        if (!context.bindService(intent, it, Context.BIND_AUTO_CREATE)) it.fail()
        connection = it
    }

    private suspend fun send(
        service: Messenger,
        number: Int,
        id: String,
        folder: File,
        texts: List<String>,
        target: String,
        answer: CompletableDeferred<Translated>
    ) {
        val files = mutableListOf<ParcelFileDescriptor>()
        try {
            val request = Bundle().apply {
                putString(TranslateService.KEY_MODEL, id)
                putString(TranslateService.KEY_TARGET, target)
                putStringArray(TranslateService.KEY_TEXTS, texts.toTypedArray())
            }
            withContext(Dispatchers.IO) {
                for (kind in OpusMt.Kind.entries) {
                    val file = ParcelFileDescriptor.open(
                        File(folder, kind.fileName), ParcelFileDescriptor.MODE_READ_ONLY
                    )
                    files += file
                    request.putParcelable(kind.name, file)
                }
            }
            service.send(
                Message.obtain(null, TranslateService.TRANSLATE).apply {
                    arg1 = number
                    data = request
                    replyTo = Messenger(
                        Handler(Looper.getMainLooper()) { reply ->
                            answer.complete(resultOf(reply))
                            true
                        }
                    )
                }
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            answer.complete(Translated.Failed(error.javaClass.simpleName))
        } finally {
            files.forEach { it.close() }
        }
    }

    private fun resultOf(reply: Message): Translated {
        val texts = reply.data.getStringArray(TranslateService.KEY_TEXTS)
        if (reply.what != TranslateService.DONE || texts == null) {
            return Translated.Failed(
                reply.data.getString(TranslateService.KEY_ERROR) ?: "ANSWER"
            )
        }
        val targets = reply.data.getStringArray(TranslateService.KEY_TARGETS).orEmpty()
        return Translated.Done(texts.toList(), targets.toSet())
    }

    private class Connection : ServiceConnection {
        val service = CompletableDeferred<Messenger?>()
        val waiting = mutableListOf<CompletableDeferred<Translated>>()
        var isBroken = false
            private set

        fun fail() {
            isBroken = true
            service.complete(null)
            waiting.forEach { it.complete(Translated.Failed("CRASH")) }
        }

        /** Tells the process not to finish a request, when it is there to listen. */
        @OptIn(ExperimentalCoroutinesApi::class)
        fun stop(number: Int) {
            if (!service.isCompleted) return
            runCatching {
                service.getCompleted()?.send(
                    Message.obtain(null, TranslateService.STOP).apply { arg1 = number }
                )
            }
        }

        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service.complete(Messenger(binder))
        }

        override fun onServiceDisconnected(name: ComponentName?) = fail()

        override fun onBindingDied(name: ComponentName?) = fail()

        override fun onNullBinding(name: ComponentName?) = fail()
    }

    private companion object {
        const val TIMEOUT_MILLIS = 120_000L
        const val IDLE_MILLIS = 60_000L

        /** Shared by all the clients, because the process that answers is only one. */
        var lastNumber = 0
    }
}
