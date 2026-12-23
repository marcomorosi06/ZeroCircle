package com.cuscus.zerocircle.ui

import android.widget.TextView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.cuscus.zerocircle.R
import com.cuscus.zerocircle.assist.SetupStatus

@Composable
internal fun PracticeScreen(
    status: SetupStatus,
    onStart: () -> Unit,
    onFixSetup: () -> Unit,
    onBack: () -> Unit
) {
    Page(title = stringResource(R.string.practice_title), onBack = onBack) { padding ->
        PageColumn(padding) {
            PracticeContent(status)
            if (status == SetupStatus.NOT_TRIED || status == SetupStatus.READY) {
                PrimaryButton(stringResource(R.string.action_start), onStart)
            } else {
                PrimaryButton(stringResource(R.string.action_open_settings), onFixSetup)
            }
        }
    }
}

/** Sample text to circle, with the result of the last attempt. */
@Composable
internal fun PracticeContent(status: SetupStatus) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text = stringResource(R.string.practice_text),
            style = MaterialTheme.typography.bodyLarge
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceBright
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                SampleText(stringResource(R.string.practice_sample_1))
                SampleText(stringResource(R.string.practice_sample_2))
                SampleText(stringResource(R.string.practice_sample_3))
            }
        }
        Text(
            text = stringResource(
                when (status) {
                    SetupStatus.UNSUPPORTED -> R.string.status_unsupported_title
                    SetupStatus.NEEDS_ASSISTANT -> R.string.status_assistant_title
                    SetupStatus.NEEDS_SCREEN_ACCESS -> R.string.practice_result_access
                    SetupStatus.NOT_TRIED -> R.string.practice_result_none
                    SetupStatus.READY -> R.string.practice_result_ready
                }
            ),
            style = MaterialTheme.typography.titleMediumEmphasized,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        )
    }
}

/** A platform text view, because it always reports its position to the assistant. */
@Composable
private fun SampleText(text: String) {
    val color = MaterialTheme.colorScheme.onSurface.toArgb()
    AndroidView(
        factory = { context -> TextView(context).apply { textSize = 20f } },
        update = { view ->
            view.text = text
            view.setTextColor(color)
        }
    )
}
