package com.cuscus.zerocircle.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Environment
import android.provider.MediaStore
import com.cuscus.zerocircle.assist.PixelArea
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Saves a selection next to the other screenshots. The system media store accepts new
 * images without any permission, and gives no access to the existing ones.
 */
internal object ScreenshotStore {
    private const val MIME_TYPE = "image/png"
    private const val QUALITY = 100
    private val timeFormat = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT)

    /** Blocking: call it from a background thread. Returns false when saving fails. */
    fun save(context: Context, screen: Bitmap, area: PixelArea): Boolean {
        val resolver = context.contentResolver
        val collection =
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val name = "Screenshot_${LocalDateTime.now().format(timeFormat)}_ZeroCircle.png"
        val folder = "${Environment.DIRECTORY_PICTURES}/${Environment.DIRECTORY_SCREENSHOTS}"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, MIME_TYPE)
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            // Hidden from other apps until the file is complete.
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = runCatching { resolver.insert(collection, values) }.getOrNull() ?: return false
        return runCatching {
            val crop = Bitmap.createBitmap(screen, area.x, area.y, area.width, area.height)
            val isWritten = resolver.openOutputStream(uri)?.use { stream ->
                crop.compress(Bitmap.CompressFormat.PNG, QUALITY, stream)
            }
            if (isWritten != true) throw IOException("Image not written")
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }.onFailure {
            // Leave no empty file behind.
            runCatching { resolver.delete(uri, null, null) }
        }.isSuccess
    }
}
