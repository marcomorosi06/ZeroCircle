package com.cuscus.zerocircle.translate

import ai.onnxruntime.OrtEnvironment
import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.RemoteException
import android.util.Log
import androidx.core.os.BundleCompat
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.FutureTask
import org.json.JSONObject

/**
 * Translates inside an isolated process, like the text recognition. The models are files
 * that the user downloaded, so they are opened and checked only here: a crafted one finds
 * no permissions, no network and no other file.
 */
class TranslateService : Service() {
    private val thread = HandlerThread("translate")
    private lateinit var messenger: Messenger

    /** The last model stays loaded, because a screen is usually in one language. */
    private var loadedId: String? = null
    private var loaded: OpusTranslator? = null

    /** Requests that are not needed any more. */
    private val stopped: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    override fun onCreate() {
        super.onCreate()
        thread.start()
        val worker = Handler(thread.looper)
        // Loads the native library at once. If it fails, the first request says why.
        worker.post { runCatching { OrtEnvironment.getEnvironment().setTelemetry(false) } }
        // Requests are received on another thread, so they can stop a translation in progress.
        messenger = Messenger(
            Handler(Looper.getMainLooper()) { message ->
                receive(message, worker)
                true
            }
        )
    }

    private fun receive(message: Message, worker: Handler) {
        val number = message.arg1
        when (message.what) {
            TRANSLATE -> {
                // Android reuses the message after this method: what it contains is taken now.
                val data = message.data
                val client = message.replyTo ?: return
                worker.post { answer(number, data, client) }
            }

            STOP -> stopped += number
        }
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onDestroy() {
        super.onDestroy()
        // The process only exists for this: ending it erases every trace of the texts.
        Process.killProcess(Process.myPid())
    }

    private fun answer(number: Int, request: Bundle, client: Messenger) {
        val reply = try {
            Message.obtain(null, DONE).apply { data = translate(number, request) }
        } catch (error: Exception) {
            failure(error)
        } catch (error: OutOfMemoryError) {
            failure(error)
        } catch (error: LinkageError) {
            failure(error)
        }
        stopped -= number
        try {
            client.send(reply)
        } catch (_: RemoteException) {
            // Nobody waits for it any more.
        }
    }

    private fun failure(error: Throwable): Message {
        // Only the type: a message could contain a part of the text.
        val type = error.javaClass.simpleName
        Log.e(TAG, "Not translated: $type")
        return Message.obtain(null, FAILED).apply {
            data = Bundle().apply { putString(KEY_ERROR, type) }
        }
    }

    private fun translate(number: Int, data: Bundle): Bundle {
        // The model is prepared in any case, because the next request will use it.
        val translator = translator(data)
        val target = data.getString(KEY_TARGET).orEmpty()
        val texts = data.getStringArray(KEY_TEXTS).orEmpty()
        return Bundle().apply {
            putStringArray(
                KEY_TEXTS,
                Array(texts.size) { index ->
                    // Nobody reads the answer of a request that was stopped.
                    if (number in stopped) "" else translator.translate(texts[index], target)
                }
            )
            putStringArray(KEY_TARGETS, translator.targets.toTypedArray())
        }
    }

    private fun translator(data: Bundle): OpusTranslator {
        val files = OpusMt.Kind.entries.associateWith { kind ->
            requireNotNull(
                BundleCompat.getParcelable(data, kind.name, ParcelFileDescriptor::class.java)
            )
        }
        try {
            val id = requireNotNull(data.getString(KEY_MODEL))
            loaded?.takeIf { loadedId == id }?.let { return it }
            // One model at a time: two of them could be too much for the memory.
            loaded?.close()
            loaded = null
            val networks = ModelNetworks(
                encoder = map(files.getValue(OpusMt.Kind.ENCODER)),
                decoder = map(files.getValue(OpusMt.Kind.DECODER)),
                choice = asset("translate/choose.onnx")
            )
            val pieces = bytes(files.getValue(OpusMt.Kind.SOURCE))
            val source = FutureTask { SentencePieceModel.parse(pieces) }
            Thread(source, "pieces").start()
            return OpusTranslator.open(networks) {
                val vocab = vocabulary(text(files.getValue(OpusMt.Kind.VOCAB)))
                MarianTokenizer(source.get(), vocab, MarianConfig.fromVocab(vocab))
            }.also {
                loaded = it
                loadedId = id
            }
        } finally {
            files.values.forEach { it.close() }
        }
    }

    private fun vocabulary(json: String): Map<String, Int> {
        val entries = JSONObject(json)
        return buildMap {
            for (token in entries.keys()) {
                val id = entries.getInt(token)
                // The size of an array depends on it, and the file is not trusted.
                require(id in 0 until MAX_TOKENS) { "Bad token" }
                put(token, id)
            }
        }
    }

    private fun asset(name: String): ByteBuffer {
        val content = assets.open(name).use { it.readBytes() }
        return ByteBuffer.allocateDirect(content.size).put(content).apply { rewind() }
    }

    private fun map(file: ParcelFileDescriptor): ByteBuffer =
        FileInputStream(file.fileDescriptor).channel.let {
            it.map(FileChannel.MapMode.READ_ONLY, 0, it.size())
        }

    private fun bytes(file: ParcelFileDescriptor): ByteArray {
        val buffer = map(file)
        require(buffer.remaining() <= MAX_TEXT_FILE) { "File too big" }
        return ByteArray(buffer.remaining()).also { buffer.get(it) }
    }

    private fun text(file: ParcelFileDescriptor): String = bytes(file).decodeToString()

    internal companion object {
        private const val TAG = "ZeroTranslate"
        private const val MAX_TOKENS = 1_000_000
        private const val MAX_TEXT_FILE = 32 * 1024 * 1024
        const val TRANSLATE = 1
        const val STOP = 2
        const val DONE = 3
        const val FAILED = 4
        const val KEY_MODEL = "model"
        const val KEY_TARGET = "target"
        const val KEY_TARGETS = "targets"
        const val KEY_TEXTS = "texts"
        const val KEY_ERROR = "error"
    }
}
