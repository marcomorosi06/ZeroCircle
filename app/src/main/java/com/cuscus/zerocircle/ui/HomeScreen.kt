package com.cuscus.zerocircle.ui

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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.cuscus.zerocircle.R
import com.cuscus.zerocircle.assist.SetupStatus
import com.cuscus.zerocircle.data.PrivacyFacts

@Composable
internal fun HomeScreen(
    status: SetupStatus,
    facts: PrivacyFacts,
    onFixSetup: () -> Unit,
    onTry: () -> Unit,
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
            CapabilitySection(status)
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

@Composable
private fun CapabilitySection(status: SetupStatus) {
    val textState = when (status) {
        SetupStatus.READY -> R.string.capability_ready
        SetupStatus.NOT_TRIED -> R.string.capability_not_tried
        SetupStatus.UNSUPPORTED -> R.string.capability_unsupported
        else -> R.string.capability_needs_setup
    }
    // Only features that exist can be ready. The others say so clearly.
    val rows = listOf(
        R.string.capability_text to textState,
        R.string.capability_image_text to textState,
        R.string.capability_translate to R.string.capability_later,
        R.string.capability_objects to R.string.capability_later
    )
    Section(stringResource(R.string.capabilities_title)) {
        rows.forEachIndexed { index, (name, state) ->
            FactRow(index, rows.size, stringResource(name), stringResource(state))
        }
    }
}

@Composable
private fun PrivacySection(facts: PrivacyFacts) {
    val rows = listOf(
        R.string.privacy_internet to
            if (facts.hasInternet) R.string.privacy_internet_yes else R.string.privacy_internet_no,
        R.string.privacy_backup to
            if (facts.allowsBackup) R.string.privacy_backup_on else R.string.privacy_backup_off,
        R.string.privacy_screen to R.string.privacy_screen_value
    )
    Section(stringResource(R.string.privacy_title)) {
        rows.forEachIndexed { index, (name, value) ->
            FactRow(index, rows.size, stringResource(name), stringResource(value))
        }
    }
}

@Composable
private fun FactRow(index: Int, count: Int, name: String, value: String) {
    SegmentedListItem(
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = sectionColors(),
        supportingContent = { Text(value) }
    ) {
        Text(name)
    }
}
