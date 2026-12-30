package com.cuscus.zerocircle.data

import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

/**
 * Gives a copied or shared piece of the screen to the app chosen by the user. The image is
 * only in memory: nothing is written to the phone. Android lets in only the app that
 * receives it, the address cannot be guessed, and it stops working after a few minutes.
 */
class ClipImages : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String? = if (find(uri) == null) null else MIME_TYPE

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val image = find(uri)
        if (image == null || mode != "r") throw FileNotFoundException()
        return openPipeHelper(uri, MIME_TYPE, null, image) { output, _, _, _, content ->
            try {
                FileOutputStream(output.fileDescriptor).write(content)
            } catch (error: IOException) {
                // The other app closed it before the end.
                Log.w(TAG, "Image not sent: ${error.javaClass.simpleName}")
            }
        }
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        val image = find(uri) ?: return null
        val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val row = columns.map { column ->
            when (column) {
                OpenableColumns.DISPLAY_NAME -> FILE_NAME
                OpenableColumns.SIZE -> image.size
                else -> null
            }
        }
        return MatrixCursor(columns, 1).apply { addRow(row) }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    private class Kept(val uri: Uri, val content: ByteArray)

    companion object {
        internal const val MIME_TYPE = "image/png"
        private const val TAG = "ZeroClip"
        private const val FILE_NAME = "ZeroCircle.png"
        private const val QUALITY = 100
        private const val LIFETIME_MILLIS = 10 * 60 * 1000L

        /** Only the last image: the one before it is forgotten. */
        @Volatile
        private var kept: Kept? = null

        /** Blocking: call it from a background thread. Null when the image is not valid. */
        internal fun keep(context: Context, bitmap: Bitmap): ClipData? {
            val content = ByteArrayOutputStream()
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, QUALITY, content)) return null
            val uri = Uri.Builder()
                .scheme("content")
                .authority("${context.packageName}.clip")
                .appendPath(UUID.randomUUID().toString())
                .build()
            val image = Kept(uri, content.toByteArray())
            kept = image
            Handler(Looper.getMainLooper()).postDelayed(
                { if (kept === image) kept = null }, LIFETIME_MILLIS
            )
            return ClipData.newUri(context.contentResolver, FILE_NAME, uri)
        }

        private fun find(uri: Uri): ByteArray? = kept?.takeIf { it.uri == uri }?.content
    }
}
