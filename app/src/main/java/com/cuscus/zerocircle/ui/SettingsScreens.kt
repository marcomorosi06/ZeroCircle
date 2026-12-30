package com.cuscus.zerocircle.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.cuscus.zerocircle.R
import com.cuscus.zerocircle.data.AppPrefs
import com.cuscus.zerocircle.data.PrivacyFacts
import com.cuscus.zerocircle.haptics.ScrollEdgeHaptics
import com.cuscus.zerocircle.haptics.rememberHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val LICENSE_ASSETS = listOf(
    "zerocircle_license.txt", "third_party_licenses.txt", "onnxruntime_third_party_notices.txt"
)

@Composable
internal fun SettingsScreen(
    prefs: AppPrefs,
    facts: PrivacyFacts,
    onOpenAssistantSettings: () -> Unit,
    onOpenLicenses: () -> Unit,
    onOpenLanguages: () -> Unit,
    onTestOcr: () -> Unit,
    onBack: () -> Unit
) {
    Page(title = stringResource(R.string.settings_title), onBack = onBack) { padding ->
        PageColumn(padding) {
            Section(stringResource(R.string.settings_appearance)) {
                SwitchRow(
                    index = 0,
                    icon = R.drawable.ic_palette,
                    name = stringResource(R.string.settings_dynamic_color),
                    description = stringResource(R.string.settings_dynamic_color_text),
                    checked = prefs.dynamicColor,
                    onCheckedChange = prefs::updateDynamicColor
                )
                SwitchRow(
                    index = 1,
                    icon = R.drawable.ic_motion,
                    name = stringResource(R.string.settings_calm_motion),
                    description = stringResource(R.string.settings_calm_motion_text),
                    checked = prefs.calmMotion,
                    onCheckedChange = prefs::updateCalmMotion
                )
            }
            Section(stringResource(R.string.settings_translation)) {
                ActionRow(0, 1, R.drawable.ic_translate, stringResource(R.string.languages_title), onOpenLanguages)
            }
            Section(stringResource(R.string.settings_about)) {
                ActionRow(0, 4, R.drawable.ic_assistant, stringResource(R.string.settings_assistant), onOpenAssistantSettings)
                ActionRow(1, 4, R.drawable.ic_test, stringResource(R.string.ocr_test_title), onTestOcr)
                ActionRow(2, 4, R.drawable.ic_license, stringResource(R.string.licenses_title), onOpenLicenses)
                SegmentedListItem(
                    shapes = ListItemDefaults.segmentedShapes(3, 4),
                    colors = sectionColors(),
                    leadingContent = { RowIcon(R.drawable.ic_info) },
                    supportingContent = { Text(facts.versionName) }
                ) {
                    Text(stringResource(R.string.settings_version))
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(
    index: Int,
    icon: Int,
    name: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val haptics = rememberHaptics()
    SegmentedListItem(
        checked = checked,
        onCheckedChange = { isOn ->
            haptics.toggle(isOn)
            onCheckedChange(isOn)
        },
        shapes = ListItemDefaults.segmentedShapes(index, 2),
        colors = sectionColors(),
        leadingContent = { RowIcon(icon) },
        supportingContent = { Text(description) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) }
    ) {
        Text(name)
    }
}

@Composable
private fun ActionRow(index: Int, count: Int, icon: Int, name: String, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    SegmentedListItem(
        onClick = {
            haptics.click()
            onClick()
        },
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = sectionColors(),
        leadingContent = { RowIcon(icon) }
    ) {
        Text(name)
    }
}

@Composable
internal fun LicensesScreen(onBack: () -> Unit) {
    val assets = LocalContext.current.assets
    val paragraphs by produceState(emptyList<String>()) {
        value = withContext(Dispatchers.IO) {
            LICENSE_ASSETS.flatMap { name ->
                assets.open(name).bufferedReader().use { it.readText() }.split("\n\n")
            }
        }
    }
    Page(title = stringResource(R.string.licenses_title), onBack = onBack) { padding ->
        val list = rememberLazyListState()
        ScrollEdgeHaptics(list)
        LazyColumn(
            state = list,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(24.dp)
        ) {
            items(paragraphs) { paragraph ->
                Text(
                    text = paragraph,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            }
        }
    }
}
