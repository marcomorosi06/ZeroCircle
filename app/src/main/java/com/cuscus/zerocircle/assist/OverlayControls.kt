package com.cuscus.zerocircle.assist

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cuscus.zerocircle.R
import com.cuscus.zerocircle.haptics.rememberHaptics
import com.cuscus.zerocircle.translate.TranslateFailure
import com.cuscus.zerocircle.translate.TranslateProblem
import com.cuscus.zerocircle.assist.Box as ScreenBox

private val MARGIN = 16.dp
private val GAP = 12.dp
private val PANEL_WIDTH = 480.dp
private val ENTRY_OFFSET = 64.dp

/** Problems that another language solves. */
internal val ADDABLE = listOf(TranslateProblem.NO_LANGUAGES, TranslateProblem.NO_ROUTE)

/**
 * The actions of the selection are next to it, and those of the whole screen are at the
 * bottom, where the thumb is.
 */
@Composable
internal fun OverlayControls(
    screen: CapturedScreen,
    touch: OverlayTouch,
    entry: () -> Float,
    hasLanguages: Boolean,
    actions: OverlayActions
) = Box(Modifier.fillMaxSize()) {
    if (!screen.sight.isUsable) {
        BlockedScreen(screen.sight, actions)
        return@Box
    }
    SelectionBar(screen, touch, actions)
    Announcement(screen)
    val transition = appearing() togetherWith disappearing()
    AnimatedContent(
        targetState = screen.textTranslation,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .safeDrawingPadding()
            .padding(MARGIN)
            .widthIn(max = PANEL_WIDTH)
            .graphicsLayer { translationY = (1f - entry()) * ENTRY_OFFSET.toPx() },
        transitionSpec = { transition },
        contentAlignment = Alignment.BottomCenter,
        label = "bottom",
        contentKey = { it != null }
    ) { panel ->
        if (panel != null) TextTranslationPanel(panel, actions)
        else ScreenActions(screen, touch, hasLanguages, actions)
    }
}

/** For the whole screen. They leave the place to the selection as soon as there is one. */
@Composable
private fun ScreenActions(
    screen: CapturedScreen,
    touch: OverlayTouch,
    hasLanguages: Boolean,
    actions: OverlayActions
) {
    val isQuiet by remember(screen, touch) {
        derivedStateOf { touch.isDragging || screen.region != null || screen.selection != null }
    }
    AnimatedVisibility(visible = !isQuiet, enter = appearing(), exit = disappearing()) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(GAP)
        ) {
            if (screen.translation.isShown) ScreenTranslationPanel(screen.translation, actions)
            else StatusPanel(screen, touch, actions)
            Dock(screen, hasLanguages, actions)
        }
    }
}

/** Without this, the space between two buttons would touch the screen below. */
internal fun Modifier.blockTouches(): Modifier = pointerInput(Unit) { }

@Composable
private fun appearing() =
    fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
        scaleIn(MaterialTheme.motionScheme.fastSpatialSpec(), initialScale = 0.85f)

@Composable
private fun disappearing() =
    fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
        scaleOut(MaterialTheme.motionScheme.fastEffectsSpec(), targetScale = 0.9f)

// Selection

/** Next to the selection, and hidden while the finger changes it. */
@Composable
private fun SelectionBar(screen: CapturedScreen, touch: OverlayTouch, actions: OverlayActions) {
    // Only the answer is read here, so moving the selection does not compose anything.
    val isVisible by remember(screen, touch) {
        derivedStateOf {
            screen.selectedArea != null && !touch.isDragging && screen.textTranslation == null
        }
    }
    val insets = WindowInsets.safeDrawing
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    // While the bar disappears there is no selection any more: it stays where it was.
    val last = remember { LastBar() }
    AnimatedVisibility(
        visible = isVisible,
        modifier = Modifier.layout { measurable, constraints ->
            val margin = MARGIN.toPx()
            val room = ScreenBox(
                left = insets.getLeft(density, direction) + margin,
                top = insets.getTop(density) + margin,
                right = constraints.maxWidth - insets.getRight(density, direction) - margin,
                bottom = constraints.maxHeight - insets.getBottom(density) - margin
            )
            val bar = measurable.measure(
                constraints.copy(
                    minWidth = 0, maxWidth = room.width.toInt().coerceAtLeast(0), minHeight = 0
                )
            )
            layout(constraints.maxWidth, constraints.maxHeight) {
                screen.selectedArea?.let { last.area = it.movedBy(-touch.origin.x, -touch.origin.y) }
                val handles = if (screen.selection == null) 0f else TEXT_HANDLE_RADIUS.toPx() * 2f
                val (left, top) = placeBar(
                    last.area, room, bar.width.toFloat(), bar.height.toFloat(), GAP.toPx(), handles
                )
                bar.place(left.toInt(), top.toInt())
            }
        },
        enter = appearing(),
        exit = disappearing()
    ) {
        val isText by remember(screen) {
            derivedStateOf {
                if (screen.selection != null) last.isText = true else if (screen.region != null) last.isText = false
                last.isText
            }
        }
        HorizontalFloatingToolbar(
            expanded = true,
            modifier = Modifier.blockTouches(),
            colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors()
        ) {
            if (isText) TextActions(screen, actions) else ImageActions(screen, actions)
        }
    }
}

/** The last selection that had a bar. */
private class LastBar(var area: ScreenBox = ScreenBox(0f, 0f, 0f, 0f), var isText: Boolean = true)

@Composable
private fun RowScope.TextActions(screen: CapturedScreen, actions: OverlayActions) {
    val haptics = rememberHaptics()
    val canCrop = screen.image != null
    BarButton(R.string.overlay_copy, R.drawable.ic_copy) { actions.copyText(joinWords(screen.selectedWords)) }
    BarIcon(R.string.overlay_translate, R.drawable.ic_translate) {
        haptics.pick()
        actions.translateText()
    }
    BarIcon(R.string.overlay_share, R.drawable.ic_share) { actions.shareText(joinWords(screen.selectedWords)) }
    BarIcon(R.string.overlay_select_all, R.drawable.ic_select_all) {
        haptics.pick()
        val words = screen.words
        if (words.isNotEmpty()) screen.select(TextSelection.of(0, words.lastIndex, words))
    }
    if (canCrop) {
        BarIcon(R.string.overlay_as_image, R.drawable.ic_crop) {
            haptics.pick()
            screen.selectedArea?.let(screen::select)
        }
    }
}

@Composable
private fun RowScope.ImageActions(screen: CapturedScreen, actions: OverlayActions) {
    val haptics = rememberHaptics()
    val hasText by remember(screen) { derivedStateOf { screen.selectedWords.isNotEmpty() } }
    BarButton(R.string.overlay_save, R.drawable.ic_save) {
        haptics.click()
        actions.saveImage()
    }
    BarIcon(R.string.overlay_copy_image, R.drawable.ic_copy) { actions.copyImage() }
    BarIcon(R.string.overlay_share_image, R.drawable.ic_share) { actions.shareImage() }
    if (hasText) {
        BarIcon(R.string.overlay_as_text, R.drawable.ic_text) {
            val chosen = screen.selectedWords
            val words = screen.words
            val first = words.indexOf(chosen.firstOrNull())
            val last = words.indexOf(chosen.lastOrNull())
            if (first >= 0 && last >= 0) {
                haptics.pick()
                screen.select(TextSelection.of(first, last, words))
            }
        }
    }
}

/** The main action of a bar, the only one with its name. */
@Composable
internal fun RowScope.BarButton(text: Int, icon: Int, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier.weight(1f, fill = false).padding(horizontal = 4.dp)
    ) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
        Text(
            text = stringResource(text),
            modifier = Modifier.padding(start = ButtonDefaults.IconSpacing),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun BarIcon(text: Int, icon: Int, onClick: () -> Unit) {
    IconButton(onClick = onClick, shapes = IconButtonDefaults.shapes()) {
        Icon(painterResource(icon), contentDescription = stringResource(text))
    }
}

/** A selection is only seen: this says it to who uses a screen reader. */
@Composable
private fun Announcement(screen: CapturedScreen) {
    val text by remember(screen) { derivedStateOf { joinWords(screen.selectedWords) } }
    Box(
        Modifier.size(1.dp).semantics {
            liveRegion = LiveRegionMode.Polite
            contentDescription = text
        }
    )
}

// Whole screen

@Composable
private fun Dock(screen: CapturedScreen, hasLanguages: Boolean, actions: OverlayActions) {
    val haptics = rememberHaptics()
    val isTranslated = screen.translation.isShown
    HorizontalFloatingToolbar(
        expanded = true,
        modifier = Modifier.blockTouches(),
        colors = FloatingToolbarDefaults.standardFloatingToolbarColors()
    ) {
        BarIcon(R.string.overlay_close, R.drawable.ic_close, actions::close)
        if (isTranslated) {
            FilledIconToggleButton(
                checked = true,
                onCheckedChange = { actions.showOriginal() },
                shapes = IconButtonDefaults.toggleableShapes()
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_translate),
                    contentDescription = stringResource(R.string.overlay_show_original)
                )
            }
            val problem = screen.translation.failure?.problem
            if (problem in ADDABLE) {
                BarButton(R.string.overlay_add_language, R.drawable.ic_save, actions::addLanguage)
            } else if (hasLanguages && screen.image != null) {
                BarButton(R.string.overlay_live, R.drawable.ic_scroll, actions::startLive)
            }
        } else {
            BarIcon(R.string.overlay_select_all, R.drawable.ic_select_all) {
                val words = screen.words
                if (words.isEmpty()) {
                    haptics.failure()
                } else {
                    haptics.pick()
                    screen.select(TextSelection.of(0, words.lastIndex, words))
                }
            }
            BarButton(R.string.overlay_translate, R.drawable.ic_translate) {
                haptics.pick()
                actions.translateScreen()
            }
        }
    }
}

/** What to do, until the first touch, or why something does not work. */
@Composable
private fun ColumnScope.StatusPanel(screen: CapturedScreen, touch: OverlayTouch, actions: OverlayActions) {
    val error = screen.readError
    val isEmpty = !screen.isReading && screen.words.isEmpty() && screen.sight != ScreenSight.LOADING
    val message = when {
        screen.pendingTap != null -> stringResource(R.string.overlay_reading)
        // Shown at once: a silent failure looks like a screen without text.
        error != null -> stringResource(R.string.overlay_read_failed, error)
        isEmpty -> stringResource(R.string.overlay_no_words)
        screen.sight == ScreenSight.TEXT_ONLY -> stringResource(R.string.overlay_text_only)
        else -> stringResource(R.string.overlay_hint)
    }
    val isVisible = !touch.isUsed || error != null || isEmpty || screen.pendingTap != null
    AnimatedVisibility(
        visible = isVisible,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically()
    ) {
        Panel {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
            if (error != null || isEmpty) {
                TextButton(onClick = actions::copyDetails, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.overlay_copy_details))
                }
            }
        }
    }
}

@Composable
private fun ScreenTranslationPanel(state: TranslationState, actions: OverlayActions) {
    val failure = state.failure
    val languages = state.languages
    Panel {
        if (state.isWorking) {
            LinearWavyProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
        }
        val message = when {
            failure != null -> failureText(failure)
            state.isWorking && languages == null -> stringResource(R.string.overlay_reading)
            !state.isWorking && state.texts.isEmpty() -> stringResource(R.string.overlay_nothing_translated)
            else -> null
        }
        if (message != null) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
        if (languages != null) LanguageBar(languages, onChoose = actions::translateScreen)
    }
}

/** The translation of the selected text only. */
@Composable
private fun TextTranslationPanel(state: TextTranslation, actions: OverlayActions) {
    val failure = state.failure
    val languages = state.languages
    Panel(alignment = Alignment.Start) {
        if (state.isWorking) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
        Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
            Text(
                text = state.source,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            SelectionContainer(Modifier.padding(top = 8.dp)) {
                Text(
                    text = if (failure == null) state.text else failureText(failure),
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
        }
        if (languages != null) LanguageBar(languages, onChoose = actions::translateText)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BarIcon(R.string.overlay_close_translation, R.drawable.ic_close, actions::closeTextTranslation)
            if (failure?.problem in ADDABLE) {
                BarButton(R.string.overlay_add_language, R.drawable.ic_save, actions::addLanguage)
            } else if (state.text.isNotEmpty()) {
                BarIcon(R.string.overlay_share, R.drawable.ic_share) { actions.shareText(state.text) }
                BarButton(R.string.overlay_copy, R.drawable.ic_copy) { actions.copyText(state.text) }
            }
        }
    }
}

@Composable
internal fun failureText(failure: TranslateFailure): String = when (failure.problem) {
    TranslateProblem.NO_LANGUAGES -> stringResource(R.string.overlay_no_languages)
    TranslateProblem.NO_ROUTE -> stringResource(R.string.overlay_no_route)
    TranslateProblem.NOT_WORKING -> stringResource(R.string.overlay_translate_failed, failure.code)
}

@Composable
internal fun Panel(
    modifier: Modifier = Modifier,
    alignment: Alignment.Horizontal = Alignment.CenterHorizontally,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 3.dp
    ) {
        Column(
            modifier = Modifier
                .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = alignment,
            verticalArrangement = Arrangement.spacedBy(GAP),
            content = content
        )
    }
}

// Nothing to see

/** Explains why the screen cannot be used, over the app and not in its place. */
@Composable
private fun BoxScope.BlockedScreen(sight: ScreenSight, actions: OverlayActions) {
    val content = when (sight) {
        ScreenSight.NO_ACCESS ->
            Triple(R.drawable.ic_hidden, R.string.blocked_access_title, R.string.blocked_access_text)

        ScreenSight.PROTECTED ->
            Triple(R.drawable.ic_protected, R.string.blocked_protected_title, R.string.blocked_protected_text)

        else -> Triple(R.drawable.ic_hidden, R.string.blocked_other_title, R.string.blocked_other_text)
    }
    val (icon, title, text) = content
    // The app stays visible around the message, and touching it closes the overlay.
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { actions.close() } })
    Surface(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .safeDrawingPadding()
            .padding(MARGIN)
            .widthIn(max = PANEL_WIDTH)
            .fillMaxWidth()
            // The message itself is not a way out.
            .pointerInput(Unit) { detectTapGestures { } },
        shape = MaterialTheme.shapes.extraLargeIncreased,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp
    ) {
        Column(
            modifier = Modifier
                .padding(24.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(GAP)
        ) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.tertiaryContainer
            ) {
                Icon(
                    painter = painterResource(icon),
                    contentDescription = null,
                    modifier = Modifier.padding(16.dp).size(32.dp)
                )
            }
            Text(
                text = stringResource(title),
                style = MaterialTheme.typography.headlineSmallEmphasized,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = stringResource(text),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (sight == ScreenSight.NO_ACCESS) {
                    TextButton(onClick = actions::close, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(R.string.overlay_close))
                    }
                    Button(onClick = actions::openAccessSettings, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(R.string.action_open_settings))
                    }
                } else {
                    Button(onClick = actions::close, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(R.string.overlay_close))
                    }
                }
            }
        }
    }
}
