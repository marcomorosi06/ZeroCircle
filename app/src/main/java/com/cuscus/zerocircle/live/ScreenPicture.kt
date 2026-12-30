package com.cuscus.zerocircle.live

import android.graphics.Bitmap
import com.cuscus.zerocircle.assist.isBlank
import com.cuscus.zerocircle.translate.BitmapPixels
import com.cuscus.zerocircle.translate.PixelSource

/** A picture of the screen, in memory only. */
internal interface ScreenPicture {
    /** From its pixels to those of the screen. Almost always 1. */
    val scale: Float

    /** Its colors, in the coordinates of the screen. */
    val pixels: PixelSource

    /** Slow the first time: call it from a background thread. */
    val light: LumaMap

    /** True when the app is protected and Android painted it black. Slow like [light]. */
    val isBlank: Boolean
}

/** @param bitmap in ordinary memory: the one that Android gives often cannot be read. */
internal class BitmapPicture private constructor(
    val bitmap: Bitmap,
    override val scale: Float
) : ScreenPicture {
    override val pixels: PixelSource = BitmapPixels(bitmap, scale)

    override val light: LumaMap by lazy {
        LumaMap.of(bitmap.width, bitmap.height) { row, colors ->
            bitmap.getPixels(colors, 0, bitmap.width, 0, row, bitmap.width, 1)
        }
    }

    override val isBlank: Boolean by lazy { isBlank(bitmap.width, bitmap.height, bitmap::getPixel) }

    companion object {
        /** Null when Android has no memory for it. Call it from a background thread. */
        fun of(screenshot: Bitmap, screenWidth: Float): BitmapPicture? =
            screenshot.copy(Bitmap.Config.ARGB_8888, false)
                ?.let { BitmapPicture(it, screenWidth / it.width) }
    }
}
