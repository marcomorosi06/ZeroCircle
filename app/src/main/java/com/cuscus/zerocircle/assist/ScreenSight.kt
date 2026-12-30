package com.cuscus.zerocircle.assist

/** What Android gave of the screen under the overlay. */
enum class ScreenImage {
    /** Requested, not here yet. */
    WAITING,

    /** Not given at all. */
    MISSING,

    /** Given, but completely black: Android paints protected content like this. */
    BLANK,
    GOOD
}

/** What the user can do with this screen, and why not when it is not possible. */
enum class ScreenSight {
    LOADING,

    /** Everything works. */
    CLEAR,

    /** Without an image, only the text given by the app can be selected. */
    TEXT_ONLY,

    /** The app does not want to be captured by anyone. */
    PROTECTED,

    /** The user turned off the access in the assistant settings. */
    NO_ACCESS,

    /** Android did not say why, for example because of a rule of the company. */
    NOT_GIVEN
}

/**
 * @param isAllowed false when the user turned off the screenshot in the system settings.
 * @param isAppProtected true when the app told Android to hide its content.
 */
fun screenSight(
    image: ScreenImage,
    isAllowed: Boolean,
    isAppProtected: Boolean,
    hasText: Boolean
): ScreenSight = when {
    image == ScreenImage.GOOD -> ScreenSight.CLEAR
    hasText -> ScreenSight.TEXT_ONLY
    !isAllowed -> ScreenSight.NO_ACCESS
    isAppProtected -> ScreenSight.PROTECTED
    image == ScreenImage.WAITING -> ScreenSight.LOADING
    image == ScreenImage.BLANK -> ScreenSight.PROTECTED
    else -> ScreenSight.NOT_GIVEN
}

/** Dense enough to meet the letters of a short note in a black theme. */
private const val COLUMNS = 90
private const val ROWS = 300

/** The bars of the system are not part of the app, and are visible over a protected one. */
private const val SKIPPED_TOP = 0.08f
private const val SKIPPED_BOTTOM = 0.07f

/** Compression never makes black brighter than this. */
private const val DARK = 6

/** Something is always brighter, even in the darkest theme. */
private const val VISIBLE_SHARE = 0.0005f

/**
 * True when the image is black where the app should be.
 *
 * @param colorAt the ARGB color of a pixel.
 */
internal fun isBlank(width: Int, height: Int, colorAt: (Int, Int) -> Int): Boolean {
    val top = (height * SKIPPED_TOP).toInt()
    val bottom = (height * (1f - SKIPPED_BOTTOM)).toInt()
    var visible = 0
    for (row in 0 until ROWS) {
        val y = top + (bottom - top - 1) * row / (ROWS - 1)
        for (column in 0 until COLUMNS) {
            val color = colorAt((width - 1) * column / (COLUMNS - 1), y)
            val isDark = (color shr 16 and 0xFF) <= DARK && (color shr 8 and 0xFF) <= DARK &&
                (color and 0xFF) <= DARK
            if (!isDark) visible++
        }
    }
    return visible < ROWS * COLUMNS * VISIBLE_SHARE
}
