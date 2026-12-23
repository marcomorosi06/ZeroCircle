package com.cuscus.zerocircle.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.cuscus.zerocircle.assist.isAssistantSupported
import com.cuscus.zerocircle.assist.setupStatus
import com.cuscus.zerocircle.data.AppPrefs
import com.cuscus.zerocircle.data.PrivacyFacts

private enum class Screen { HOME, PRACTICE, SETTINGS, LICENSES, OCR_TEST, LANGUAGES }

/** Chooses the page to show. The first run always starts from setup. */
@Composable
internal fun ZeroCircleApp(
    prefs: AppPrefs,
    isAssistant: Boolean,
    startsOnLanguages: Boolean,
    onOpenAssistantSettings: () -> Unit,
    onOpenOverlay: () -> Unit
) {
    val context = LocalContext.current
    val facts = remember { PrivacyFacts.read(context) }
    val isSupported = remember { isAssistantSupported(context) }
    val status = setupStatus(isSupported, isAssistant, prefs.screenAccess)

    val fixSetup = {
        prefs.forgetScreenAccess()
        onOpenAssistantSettings()
    }

    if (!prefs.setupDone) {
        SetupScreen(
            status = status,
            onOpenAssistantSettings = fixSetup,
            onStartPractice = onOpenOverlay,
            onFinish = { prefs.updateSetupDone(true) }
        )
        return
    }

    var screen by rememberSaveable { mutableStateOf(if (startsOnLanguages) Screen.LANGUAGES else Screen.HOME) }
    val goBack = {
        screen = when (screen) {
            Screen.LICENSES, Screen.OCR_TEST, Screen.LANGUAGES -> Screen.SETTINGS
            else -> Screen.HOME
        }
    }
    BackHandler(enabled = screen != Screen.HOME, onBack = goBack)

    when (screen) {
        Screen.HOME -> HomeScreen(
            status = status,
            facts = facts,
            onFixSetup = fixSetup,
            onTry = { screen = Screen.PRACTICE },
            onOpenSettings = { screen = Screen.SETTINGS }
        )

        Screen.PRACTICE -> PracticeScreen(
            status = status,
            onStart = onOpenOverlay,
            onFixSetup = fixSetup,
            onBack = goBack
        )

        Screen.SETTINGS -> SettingsScreen(
            prefs = prefs,
            facts = facts,
            onOpenAssistantSettings = fixSetup,
            onOpenLicenses = { screen = Screen.LICENSES },
            onOpenLanguages = { screen = Screen.LANGUAGES },
            onTestOcr = { screen = Screen.OCR_TEST },
            onBack = goBack
        )

        Screen.LICENSES -> LicensesScreen(onBack = goBack)

        Screen.OCR_TEST -> OcrTestScreen(onBack = goBack)

        Screen.LANGUAGES -> LanguagesScreen(onBack = goBack)
    }
}
