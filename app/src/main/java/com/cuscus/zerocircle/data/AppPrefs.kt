package com.cuscus.zerocircle.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

/** What the system allows ZeroCircle to receive when it is opened over another app. */
data class ScreenAccess(val image: Boolean, val text: Boolean) {
    val isComplete: Boolean get() = image && text
}

/**
 * Settings that survive a restart. Screen content is never stored here: only
 * on/off choices and whether the last capture was allowed by the system.
 */
class AppPrefs private constructor(private val prefs: SharedPreferences) {
    var setupDone by mutableStateOf(prefs.getBoolean(KEY_SETUP_DONE, false))
        private set
    var calmMotion by mutableStateOf(prefs.getBoolean(KEY_CALM_MOTION, false))
        private set
    var dynamicColor by mutableStateOf(prefs.getBoolean(KEY_DYNAMIC_COLOR, true))
        private set

    /** Language of the translations, or null to follow the phone. */
    var translateTo by mutableStateOf(prefs.getString(KEY_TRANSLATE_TO, null))
        private set

    /** Null until ZeroCircle is opened over an app for the first time. */
    var screenAccess by mutableStateOf(readScreenAccess())
        private set

    fun updateSetupDone(value: Boolean) {
        setupDone = value
        prefs.edit { putBoolean(KEY_SETUP_DONE, value) }
    }

    fun updateCalmMotion(value: Boolean) {
        calmMotion = value
        prefs.edit { putBoolean(KEY_CALM_MOTION, value) }
    }

    fun updateDynamicColor(value: Boolean) {
        dynamicColor = value
        prefs.edit { putBoolean(KEY_DYNAMIC_COLOR, value) }
    }

    fun updateTranslateTo(value: String) {
        translateTo = value
        prefs.edit { putString(KEY_TRANSLATE_TO, value) }
    }

    fun updateScreenAccess(value: ScreenAccess) {
        screenAccess = value
        prefs.edit {
            putBoolean(KEY_ACCESS_IMAGE, value.image)
            putBoolean(KEY_ACCESS_TEXT, value.text)
        }
    }

    /** Call when the user goes to change the access: the old result is no longer valid. */
    fun forgetScreenAccess() {
        screenAccess = null
        prefs.edit {
            remove(KEY_ACCESS_IMAGE)
            remove(KEY_ACCESS_TEXT)
        }
    }

    private fun readScreenAccess(): ScreenAccess? {
        if (!prefs.contains(KEY_ACCESS_IMAGE)) return null
        return ScreenAccess(
            image = prefs.getBoolean(KEY_ACCESS_IMAGE, false),
            text = prefs.getBoolean(KEY_ACCESS_TEXT, false)
        )
    }

    companion object {
        private const val FILE_NAME = "settings"
        private const val KEY_SETUP_DONE = "setup_done"
        private const val KEY_CALM_MOTION = "calm_motion"
        private const val KEY_DYNAMIC_COLOR = "dynamic_color"
        private const val KEY_TRANSLATE_TO = "translate_to"
        private const val KEY_ACCESS_IMAGE = "access_image"
        private const val KEY_ACCESS_TEXT = "access_text"

        @Volatile
        private var instance: AppPrefs? = null

        /** Shared by the app and the overlay, which run in the same process. */
        fun get(context: Context): AppPrefs = instance ?: synchronized(this) {
            instance ?: AppPrefs(
                context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            ).also { instance = it }
        }
    }
}
