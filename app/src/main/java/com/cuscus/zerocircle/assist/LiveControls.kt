package com.cuscus.zerocircle.assist

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.cuscus.zerocircle.R
import com.cuscus.zerocircle.haptics.rememberHaptics
import com.cuscus.zerocircle.translate.TranslateFailure
import kotlin.math.abs
import kotlin.math.roundToInt
import com.cuscus.zerocircle.assist.Box as ScreenBox

private val MARGIN = 16.dp

/** How far up the bar can go, as a part of the screen. It always stays visible. */
private const val MAX_LIFT = 0.8f

/**
 * The only thing that receives touches during the live translation. It says that the overlay
 * is still there, and it can be moved when it covers something.
 */
@Composable
internal fun LiveControls(
    screen: CapturedScreen,
    touch: OverlayTouch,
    isCalm: Boolean,
    actions: OverlayActions
) = Box(Modifier.fillMaxSize()) {
    val haptics = rememberHaptics()
    val state = screen.translation
    val languages = state.languages
    val failure = state.failure
    var areLanguagesOpen by remember { mutableStateOf(false) }
    // How far the bar was moved up from its place.
    var lift by remember { mutableFloatStateOf(0f) }
    var barHeight by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(languages) { areLanguagesOpen = false }
    LaunchedEffect(failure) { if (failure != null) haptics.failure() }
    Column(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .offset { IntOffset(0, -lift.roundToInt()) }
            .safeDrawingPadding()
            .padding(MARGIN)
            .widthIn(max = 480.dp)
            .onGloballyPositioned {
                barHeight = it.size.height.toFloat()
                val bounds = it.boundsInWindow()
                actions.onControlsMoved(ScreenBox(bounds.left, bounds.top, bounds.right, bounds.bottom))
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AnimatedVisibility(visible = areLanguagesOpen && languages != null) {
            if (languages != null) {
                Panel { LanguageBar(languages, onChoose = actions::translateScreen) }
            }
        }
        if (failure != null) LiveProblem(failure, actions)
        HorizontalFloatingToolbar(
            expanded = true,
            modifier = Modifier.draggable(
                orientation = Orientation.Vertical,
                state = rememberDraggableState { moved ->
                    val limit = (touch.bounds.height * MAX_LIFT - barHeight).coerceAtLeast(0f)
                    val next = (lift - moved).coerceIn(0f, limit)
                    if (next != lift) {
                        haptics.glide(abs(next - lift))
                        if (next == 0f || next == limit) {
                            haptics.glideEnd()
                            haptics.wall()
                        }
                    }
                    lift = next
                },
                onDragStarted = { haptics.grab() },
                onDragStopped = {
                    haptics.glideEnd()
                    haptics.release()
                }
            ),
            colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors()
        ) {
            // The toolbar measures its margins from the first touch target. Without one here it
            // takes the width of this icon as a margin and becomes more than twice as tall.
            Box(
                modifier = Modifier.minimumInteractiveComponentSize().size(48.dp),
                contentAlignment = Alignment.Center
            ) {
                if (state.isWorking || state.isMoving) LiveIndicator(isCalm)
                else Icon(painterResource(R.drawable.ic_scroll), contentDescription = null)
            }
            TextButton(
                onClick = {
                    haptics.click()
                    // Without languages there is nothing to choose: the page is read again.
                    if (languages != null) areLanguagesOpen = !areLanguagesOpen else actions.translateScreen()
                },
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current),
                modifier = Modifier
                    .weight(1f, fill = false)
                    .semantics { liveRegion = LiveRegionMode.Polite }
            ) {
                Text(liveText(screen), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BarIcon(R.string.overlay_live_stop, R.drawable.ic_close, actions::close)
        }
    }
}

@Composable
private fun LiveProblem(failure: TranslateFailure, actions: OverlayActions) = Panel {
    Text(
        text = failureText(failure),
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center
    )
    if (failure.problem in ADDABLE) {
        Button(onClick = actions::addLanguage, shapes = ButtonDefaults.shapes()) {
            Text(stringResource(R.string.overlay_add_language))
        }
    }
}

@Composable
private fun LiveIndicator(isCalm: Boolean) {
    if (isCalm) CircularWavyProgressIndicator(Modifier.size(28.dp), amplitude = 0f)
    else CircularWavyProgressIndicator(Modifier.size(28.dp))
}

@Composable
private fun liveText(screen: CapturedScreen): String {
    val languages = screen.translation.languages
    return when {
        screen.sight == ScreenSight.PROTECTED -> stringResource(R.string.blocked_protected_title)
        screen.sight == ScreenSight.NOT_GIVEN -> stringResource(R.string.blocked_other_title)
        languages == null -> stringResource(R.string.overlay_live_working)
        else -> stringResource(
            R.string.languages_pair,
            languageName(languages.direction.from),
            languageName(languages.direction.to)
        )
    }
}
