package com.cuscus.zerocircle.live

import com.cuscus.zerocircle.assist.Box
import com.cuscus.zerocircle.translate.PixelSource

/**
 * A long page of text on a phone, scrolled by some pixels, under a bar that stands still.
 *
 * @param cover something drawn over the page, like a translation.
 * @param video changes the content of an area that never stops moving.
 */
internal class FakePage(
    private val scroll: Int,
    private val seed: Int = 1,
    private val cover: Box? = null,
    private val video: Int = 0,
    override val isBlank: Boolean = false
) : ScreenPicture {
    override val scale = 1f

    override val pixels: PixelSource = object : PixelSource {
        override val width = WIDTH
        override val height = HEIGHT
        override fun at(x: Int, y: Int): Int = gray(brightness(x, y))
    }

    override val light: LumaMap by lazy {
        LumaMap.of(WIDTH, HEIGHT) { row, colors -> for (x in 0 until WIDTH) colors[x] = pixels.at(x, row) }
    }

    /** Position on the screen of the line of text closest to [y]. */
    fun lineAt(y: Int): Box {
        val line = (y + scroll - BAR) / LINE
        val top = (line * LINE + BAR - scroll).toFloat()
        return Box(60f, top + 8f, 60f + wordsEnd(line), top + 48f)
    }

    private fun brightness(x: Int, y: Int): Int {
        if (isBlank) return 0
        if (cover?.contains(x.toFloat(), y.toFloat()) == true) return 180
        if (video > 0 && x in 200..900 && y in 1500..2000) return hash(x / 40, y / 40, video) and 0xFF
        if (y < BAR) return if (x % 90 < 30 && y in 40..80) 40 else 210
        val line = Math.floorDiv(y + scroll - BAR, LINE)
        val inLine = Math.floorMod(y + scroll - BAR, LINE)
        val isLetter = inLine in 12..44 && x in 60 until 60 + wordsEnd(line) &&
            hash(x / 6, inLine / 8, line) and 3 != 0 && hash(x / 60, line, 7) and 7 != 0
        return if (isLetter) 30 else 250
    }

    private fun wordsEnd(line: Int): Int = 300 + (hash(line, 3, 5) and 0x1FF)

    private fun hash(a: Int, b: Int, c: Int): Int {
        var value = a * 73_856_093 xor b * 19_349_663 xor c * 83_492_791 xor seed * 2_654_435
        value = value xor (value ushr 13)
        value *= 1_274_126_177
        return value xor (value ushr 16)
    }

    private fun gray(light: Int): Int = 0xFF000000.toInt() or (light shl 16) or (light shl 8) or light

    companion object {
        const val WIDTH = 1080
        const val HEIGHT = 2400
        const val BAR = 120
        private const val LINE = 64
    }
}
