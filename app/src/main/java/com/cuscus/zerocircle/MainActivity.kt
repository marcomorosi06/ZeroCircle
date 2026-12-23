package com.cuscus.zerocircle

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.cuscus.zerocircle.assist.isDefaultAssistant
import com.cuscus.zerocircle.assist.openAssistantSettings
import com.cuscus.zerocircle.data.AppPrefs
import com.cuscus.zerocircle.translate.ModelStore
import com.cuscus.zerocircle.ui.ZeroCircleApp
import com.cuscus.zerocircle.ui.theme.ZeroCircleTheme

class MainActivity : ComponentActivity() {
    private var isAssistant by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = AppPrefs.get(this)
        val pack = intent.data?.takeIf { intent.action == Intent.ACTION_VIEW }
        // Not after a rotation, which delivers the same intent again.
        if (pack != null && savedInstanceState == null) ModelStore.get(this).importPack(pack)
        isAssistant = isDefaultAssistant(this)
        setContent {
            ZeroCircleTheme(
                dynamicColor = prefs.dynamicColor,
                calmMotion = prefs.calmMotion
            ) {
                ZeroCircleApp(
                    prefs = prefs,
                    isAssistant = isAssistant,
                    startsOnLanguages = pack != null || intent.action == ACTION_LANGUAGES,
                    onOpenAssistantSettings = { openAssistantSettings(this) },
                    onOpenOverlay = ::openOverlay
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // The choice is made in system settings, so check it again on return.
        isAssistant = isDefaultAssistant(this)
    }

    private fun openOverlay() {
        if (!showAssist(null)) {
            Toast.makeText(this, R.string.overlay_open_failed, Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        /** Opens the translation languages. */
        const val ACTION_LANGUAGES = "com.cuscus.zerocircle.action.LANGUAGES"
    }
}
