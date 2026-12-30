package com.cuscus.zerocircle.assist

import androidx.compose.ui.geometry.Offset
import com.cuscus.zerocircle.translate.Direction

/** Everything that the overlay can do outside its own window. */
internal interface OverlayActions {
    /** The finger is waiting for the text at this point of the screen. */
    fun readFirst(point: Offset)

    fun copyText(text: String)
    fun shareText(text: String)

    fun saveImage()
    fun copyImage()
    fun shareImage()

    /** @param chosen languages picked by the user, or null to choose them from the text. */
    fun translateScreen(chosen: Direction? = null)
    fun showOriginal()
    fun translateText(chosen: Direction? = null)
    fun closeTextTranslation()
    fun startLive()

    /** The bar of the live translation is now here, in window coordinates. */
    fun onControlsMoved(area: Box)

    fun addLanguage()
    fun openAccessSettings()
    fun copyDetails()
    fun close()
}
