package com.cuscus.zerocircle.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import com.cuscus.zerocircle.assist.isAssistantSupported
import com.cuscus.zerocircle.assist.setupStatus
import com.cuscus.zerocircle.data.AppPrefs
import com.cuscus.zerocircle.data.PrivacyFacts
import com.cuscus.zerocircle.translate.ModelStore

private enum class Screen { HOME, PRACTICE, SETTINGS, LICENSES, OCR_TEST, LANGUAGES }

/** The page moves only by a part of its width, together with a fade. */
private const val SLIDE_PART = 8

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

    val store = ModelStore.get(context)
    // Where the user is, and how to go back from there.
    var path by rememberSaveable {
        mutableStateOf(if (startsOnLanguages) listOf(Screen.HOME, Screen.LANGUAGES) else listOf(Screen.HOME))
    }
    val open = { screen: Screen -> path = path + screen }
    val goBack = { if (path.size > 1) path = path.dropLast(1) }
    BackHandler(enabled = path.size > 1, onBack = goBack)

    val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val slide = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    AnimatedContent(
        targetState = path,
        transitionSpec = {
            // Forward comes from the end of the screen, back from its start.
            val side = if (targetState.size >= initialState.size) SLIDE_PART else -SLIDE_PART
            (fadeIn(fade) + slideInHorizontally(slide) { it / side }) togetherWith
                (fadeOut(fade) + slideOutHorizontally(slide) { -it / side })
        },
        label = "page",
        contentKey = { it.last() }
    ) { current ->
        when (current.last()) {
            Screen.HOME -> HomeScreen(
                status = status,
                facts = facts,
                languageCount = store.models.size,
                onFixSetup = fixSetup,
                onTry = { open(Screen.PRACTICE) },
                onOpenLanguages = { open(Screen.LANGUAGES) },
                onOpenSettings = { open(Screen.SETTINGS) }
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
                onOpenLicenses = { open(Screen.LICENSES) },
                onOpenLanguages = { open(Screen.LANGUAGES) },
                onTestOcr = { open(Screen.OCR_TEST) },
                onBack = goBack
            )

            Screen.LICENSES -> LicensesScreen(onBack = goBack)

            Screen.OCR_TEST -> OcrTestScreen(onBack = goBack)

            Screen.LANGUAGES -> LanguagesScreen(onBack = goBack)
        }
    }
}
