package com.cuscus.zerocircle.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.cuscus.zerocircle.R
import com.cuscus.zerocircle.assist.SetupStatus
import com.cuscus.zerocircle.data.PrivacyFacts
import com.cuscus.zerocircle.haptics.rememberHaptics

@Composable
internal fun HomeScreen(
    status: SetupStatus,
    facts: PrivacyFacts,
    languageCount: Int,
    onFixSetup: () -> Unit,
    onTry: () -> Unit,
    onOpenLanguages: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Page(
        title = stringResource(R.string.app_name),
        actions = {
            HapticIconButton(onClick = onOpenSettings) {
                Icon(
                    painter = painterResource(R.drawable.ic_settings),
                    contentDescription = stringResource(R.string.settings_title)
                )
            }
        }
    ) { padding ->
        PageColumn(padding) {
            StatusCard(status, onFixSetup, onTry)
            GestureSection()
            TranslationSection(languageCount, onOpenLanguages)
            PrivacySection(facts)
        }
    }
}

@Composable
private fun StatusCard(status: SetupStatus, onFixSetup: () -> Unit, onTry: () -> Unit) {
    val content = when (status) {
        SetupStatus.UNSUPPORTED -> StatusContent(
            0.1f, R.string.status_unsupported_title, R.string.status_unsupported_text, null, {}
        )

        SetupStatus.NEEDS_ASSISTANT -> StatusContent(
            0.35f, R.string.status_assistant_title, R.string.status_assistant_text,
            R.string.action_set_assistant, onFixSetup
        )

        SetupStatus.NEEDS_SCREEN_ACCESS -> StatusContent(
            0.6f, R.string.status_access_title, R.string.status_access_text,
            R.string.action_allow_access, onFixSetup
        )

        SetupStatus.NOT_TRIED -> StatusContent(
            0.83f, R.string.status_try_title, R.string.status_try_text,
            R.string.action_try, onTry
        )

        SetupStatus.READY -> StatusContent(
            1f, R.string.status_ready_title, R.string.status_ready_text,
            R.string.action_try, onTry
        )
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLargeIncreased,
        color = MaterialTheme.colorScheme.primaryContainer
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircleMark(content.progress, Modifier.size(144.dp))
            Text(
                text = stringResource(content.title),
                style = MaterialTheme.typography.headlineMediumEmphasized,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 12.dp)
            )
            Text(
                text = stringResource(content.text),
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center
            )
            content.action?.let { action ->
                PrimaryButton(
                    text = stringResource(action),
                    onClick = content.onAction,
                    modifier = Modifier.padding(top = 12.dp)
                )
            }
        }
    }
}

private class StatusContent(
    val progress: Float,
    @param:StringRes val title: Int,
    @param:StringRes val text: Int,
    @param:StringRes val action: Int?,
    val onAction: () -> Unit
)

/** What can be done over any app. Nothing else explains it once the setup is over. */
@Composable
private fun GestureSection() {
    val rows = listOf(
        Triple(R.drawable.ic_gesture, R.string.gesture_circle, R.string.gesture_circle_text),
        Triple(R.drawable.ic_highlight, R.string.gesture_highlight, R.string.gesture_highlight_text),
        Triple(R.drawable.ic_touch, R.string.gesture_hold, R.string.gesture_hold_text)
    )
    Section(stringResource(R.string.gestures_title)) {
        rows.forEachIndexed { index, (icon, name, text) ->
            FactRow(index, rows.size, icon, stringResource(name), stringResource(text))
        }
    }
}

@Composable
private fun TranslationSection(languageCount: Int, onOpenLanguages: () -> Unit) {
    val haptics = rememberHaptics()
    Section(stringResource(R.string.settings_translation)) {
        FactRow(
            0, 3, R.drawable.ic_translate,
            stringResource(R.string.translate_screen), stringResource(R.string.translate_screen_text)
        )
        FactRow(
            1, 3, R.drawable.ic_scroll,
            stringResource(R.string.overlay_live), stringResource(R.string.translate_live_text)
        )
        SegmentedListItem(
            onClick = {
                haptics.click()
                onOpenLanguages()
            },
            shapes = ListItemDefaults.segmentedShapes(2, 3),
            colors = sectionColors(),
            leadingContent = { RowIcon(R.drawable.ic_save) },
            trailingContent = { Icon(painterResource(R.drawable.ic_forward), contentDescription = null) },
            supportingContent = {
                Text(
                    if (languageCount == 0) stringResource(R.string.translate_no_languages)
                    else pluralStringResource(R.plurals.translate_languages, languageCount, languageCount)
                )
            }
        ) {
            Text(stringResource(R.string.languages_title))
        }
    }
}

@Composable
private fun PrivacySection(facts: PrivacyFacts) {
    val rows = listOf(
        Triple(
            R.drawable.ic_offline, R.string.privacy_internet,
            if (facts.hasInternet) R.string.privacy_internet_yes else R.string.privacy_internet_no
        ),
        Triple(
            R.drawable.ic_backup, R.string.privacy_backup,
            if (facts.allowsBackup) R.string.privacy_backup_on else R.string.privacy_backup_off
        ),
        Triple(R.drawable.ic_memory, R.string.privacy_screen, R.string.privacy_screen_value),
        Triple(R.drawable.ic_hidden, R.string.privacy_protected, R.string.privacy_protected_value)
    )
    Section(stringResource(R.string.privacy_title)) {
        rows.forEachIndexed { index, (icon, name, value) ->
            FactRow(index, rows.size, icon, stringResource(name), stringResource(value))
        }
    }
}

@Composable
private fun FactRow(index: Int, count: Int, @DrawableRes icon: Int, name: String, value: String) {
    SegmentedListItem(
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = sectionColors(),
        leadingContent = { RowIcon(icon) },
        supportingContent = { Text(value) }
    ) {
        Text(name)
    }
}
