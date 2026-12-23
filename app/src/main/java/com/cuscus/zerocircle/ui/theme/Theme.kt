package com.cuscus.zerocircle.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/**
 * App theme based on Material 3 Expressive.
 *
 * @param dynamicColor uses the system colors, otherwise the lilac fallback palettes.
 * @param calmMotion uses the standard motion scheme, which has minimal bounce.
 */
@Composable
fun ZeroCircleTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    calmMotion: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> LilacDarkColorScheme
        else -> LilacLightColorScheme
    }

    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = if (calmMotion) MotionScheme.standard() else MotionScheme.expressive(),
        content = content
    )
}
