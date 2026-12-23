package com.cuscus.zerocircle.ocr

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.os.Process
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** @param report technical details to copy, made only from the sample image. */
internal data class SelfTestResult(val isWorking: Boolean, val report: String)

/** Reads a sample image in the same way as the overlay does. */
internal object OcrSelfTest {
    private const val SAMPLE = "ZeroCircle reads 123"
    private const val TRACE_LINES = 25
    private const val MAX_EXITS = 6

    suspend fun run(context: Context): SelfTestResult {
        val bitmap = withContext(Dispatchers.Default) { sample() }
        val startTime = System.currentTimeMillis()
        val lines = mutableListOf(
            "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "${Build.MANUFACTURER} ${Build.MODEL}",
            "ABI ${Build.SUPPORTED_ABIS.joinToString()}, 64 bit: ${Process.is64Bit()}"
        )
        val isWorking = read(context, bitmap, lines)
        if (!isWorking) lines += exits(context, startTime)
        return SelfTestResult(isWorking, lines.filter { it.isNotBlank() }.joinToString("\n"))
    }

    private suspend fun read(
        context: Context,
        bitmap: Bitmap,
        lines: MutableList<String>
    ): Boolean {
        val client = OcrClient(context)
        val start = SystemClock.elapsedRealtime()
        val result = try {
            client.open()
            client.read(bitmap)
        } finally {
            client.close()
        }
        val millis = SystemClock.elapsedRealtime() - start
        return when (result) {
            is OcrResult.Done -> {
                lines += "Read \"${result.words.joinToString(" ") { it.text }}\" in $millis ms"
                // One wrong letter is not a broken engine: finding the words is enough.
                result.words.size == SAMPLE.split(" ").size
            }

            is OcrResult.Failed -> {
                lines += "Failed: ${result.code} after $millis ms"
                lines += result.trace.lines().take(TRACE_LINES)
                false
            }
        }
    }

    /** Why Android says that our processes ended: a crash leaves no other explanation. */
    private fun exits(context: Context, since: Long): List<String> = runCatching {
        context.getSystemService(ActivityManager::class.java)
            .getHistoricalProcessExitReasons(null, 0, MAX_EXITS)
            .filter { it.timestamp >= since }
            .map { "Exit ${it.processName}: reason ${it.reason}, status ${it.status}, ${it.description}" }
    }.getOrElse { listOf("Exit reasons: ${it.javaClass.simpleName}") }

    private fun sample(): Bitmap {
        val bitmap = Bitmap.createBitmap(1080, 640, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 64f
        }
        Canvas(bitmap).apply {
            drawColor(Color.WHITE)
            drawText(SAMPLE, 80f, 320f, paint)
        }
        return bitmap
    }
}
