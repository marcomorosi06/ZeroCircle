package com.cuscus.zerocircle.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.cuscus.zerocircle.R
import com.cuscus.zerocircle.assist.SetupStatus
import com.cuscus.zerocircle.haptics.rememberHaptics

private const val PAGE_PROMISE = 0
private const val PAGE_ASSISTANT = 1
private const val PAGE_PRACTICE = 2
private const val PAGE_COUNT = 3

/** First run: the promise, the assistant choice and a real test. */
@Composable
internal fun SetupScreen(
    status: SetupStatus,
    onOpenAssistantSettings: () -> Unit,
    onStartPractice: () -> Unit,
    onFinish: () -> Unit
) {
    var page by rememberSaveable { mutableIntStateOf(PAGE_PROMISE) }
    val haptics = rememberHaptics()
    val isMissing = status == SetupStatus.NEEDS_ASSISTANT
    var wasMissing by remember { mutableStateOf(isMissing) }

    // Felt when the user comes back after choosing ZeroCircle in the settings.
    LaunchedEffect(isMissing) {
        if (wasMissing && !isMissing) haptics.success()
        wasMissing = isMissing
    }
    BackHandler(enabled = page > PAGE_PROMISE) { page-- }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            modifier = Modifier
                .safeDrawingPadding()
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = MaxContentWidth)
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                val isLast = page == PAGE_PRACTICE
                val isReady = status == SetupStatus.READY
                CircleMark(
                    progress = if (isLast && isReady) 1f else (page + 1) * 0.28f,
                    modifier = Modifier.size(if (isLast) 96.dp else 176.dp),
                    ringColor = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = stringResource(R.string.setup_step, page + 1, PAGE_COUNT),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                when (page) {
                    PAGE_PROMISE -> PromisePage(onNext = { page = PAGE_ASSISTANT })
                    PAGE_ASSISTANT -> AssistantPage(
                        status = status,
                        onOpenSettings = onOpenAssistantSettings,
                        onNext = { page = PAGE_PRACTICE },
                        onSkip = onFinish
                    )

                    else -> PracticePage(
                        status = status,
                        onOpenSettings = onOpenAssistantSettings,
                        onStart = onStartPractice,
                        onFinish = onFinish
                    )
                }
            }
        }
    }
}

@Composable
private fun PromisePage(onNext: () -> Unit) {
    PageText(R.string.setup_promise_title, R.string.setup_promise_text)
    PrimaryButton(stringResource(R.string.action_continue), onNext)
}

@Composable
private fun AssistantPage(
    status: SetupStatus,
    onOpenSettings: () -> Unit,
    onNext: () -> Unit,
    onSkip: () -> Unit
) {
    when (status) {
        SetupStatus.UNSUPPORTED -> {
            PageText(R.string.status_unsupported_title, R.string.status_unsupported_text)
            PrimaryButton(stringResource(R.string.action_finish), onSkip)
        }

        SetupStatus.NEEDS_ASSISTANT -> {
            PageText(R.string.setup_assistant_title, R.string.setup_assistant_text)
            AssistantSteps()
            PrimaryButton(stringResource(R.string.action_open_settings), onOpenSettings)
            SecondaryButton(R.string.action_not_now, onSkip)
        }

        else -> {
            PageText(R.string.setup_assistant_done_title, R.string.setup_assistant_done_text)
            PrimaryButton(stringResource(R.string.action_continue), onNext)
        }
    }
}

/** What to do in the system settings, since Android offers no direct dialog. */
@Composable
private fun AssistantSteps() {
    val steps = listOf(
        R.string.setup_step_choose to R.string.setup_step_choose_text,
        R.string.setup_step_text to R.string.setup_step_text_text,
        R.string.setup_step_image to R.string.setup_step_image_text
    )
    Column(
        modifier = Modifier.padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
    ) {
        steps.forEachIndexed { index, (name, text) ->
            SegmentedListItem(
                shapes = ListItemDefaults.segmentedShapes(index, steps.size),
                colors = sectionColors(),
                leadingContent = {
                    Text(
                        text = (index + 1).toString(),
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        color = MaterialTheme.colorScheme.primary
                    )
                },
                supportingContent = { Text(stringResource(text)) }
            ) {
                Text(stringResource(name))
            }
        }
    }
}

@Composable
private fun PracticePage(
    status: SetupStatus,
    onOpenSettings: () -> Unit,
    onStart: () -> Unit,
    onFinish: () -> Unit
) {
    PracticeContent(status)
    when (status) {
        SetupStatus.READY -> {
            PrimaryButton(stringResource(R.string.action_finish), onFinish)
            SecondaryButton(R.string.action_try_again, onStart)
        }

        SetupStatus.NOT_TRIED -> {
            PrimaryButton(stringResource(R.string.action_start), onStart)
            SecondaryButton(R.string.action_not_now, onFinish)
        }

        else -> {
            PrimaryButton(stringResource(R.string.action_open_settings), onOpenSettings)
            if (status == SetupStatus.NEEDS_SCREEN_ACCESS) {
                SecondaryButton(R.string.action_try_again, onStart)
            }
            SecondaryButton(R.string.action_not_now, onFinish)
        }
    }
}

@Composable
private fun PageText(title: Int, text: Int) {
    Text(
        text = stringResource(title),
        style = MaterialTheme.typography.headlineLargeEmphasized,
        textAlign = TextAlign.Center,
        modifier = Modifier.semantics { heading() }
    )
    Text(
        text = stringResource(text),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(bottom = 16.dp)
    )
}

@Composable
private fun SecondaryButton(text: Int, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    TextButton(
        onClick = {
            haptics.click()
            onClick()
        },
        shapes = ButtonDefaults.shapes()
    ) {
        Text(stringResource(text))
    }
}
