package com.cuscus.zerocircle.assist

import android.content.Context
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.cuscus.zerocircle.R
import com.cuscus.zerocircle.haptics.GrainPacer
import com.cuscus.zerocircle.haptics.rememberHaptics
import com.cuscus.zerocircle.translate.Direction
import com.cuscus.zerocircle.translate.TranslateProblem
import com.cuscus.zerocircle.translate.drawTranslation
import com.cuscus.zerocircle.assist.Box as ScreenBox

private const val SCRIM_ALPHA = 0.45f
private const val READING_SCRIM_ALPHA = 0.08f
private const val HIGHLIGHT_ALPHA = 0.25f
private val ENTRY_OFFSET = 48.dp

/** Problems that another language solves. */
private val ADDABLE = listOf(TranslateProblem.NO_LANGUAGES, TranslateProblem.NO_ROUTE)

/** A tap this close to a word still selects it. */
private val TAP_REACH = 12.dp
private val MIN_CROP = 48.dp

/** Distance between two haptic ticks. Resizing is finer than drawing. */
private val INK_GRAIN = 18.dp
private val CROP_GRAIN = 10.dp

/** How far from the border a finger can still grab it. */
private val HANDLE_REACH = 28.dp

/** The frozen screen, the circle drawn by the user and the available actions. */
@Composable
internal fun OverlayScreen(
    screen: CapturedScreen,
    isCalm: Boolean,
    onCopy: (String) -> Unit,
    onCopyDetails: () -> Unit,
    onShare: (String) -> Unit,
    onSave: (ScreenBox) -> Unit,
    onTranslate: (Direction?) -> Unit,
    onShowOriginal: () -> Unit,
    onAddLanguage: () -> Unit,
    onClose: () -> Unit
) {
    val view = LocalView.current
    val screenWidth = displayWidth(LocalContext.current)
    val colorScheme = MaterialTheme.colorScheme
    val ink = remember(colorScheme) { InkColors(colorScheme) }
    val density = LocalDensity.current
    val haptics = rememberHaptics()
    val inkGrain = remember(density) { GrainPacer(with(density) { INK_GRAIN.toPx() }) }
    val cropGrain = remember(density) { GrainPacer(with(density) { CROP_GRAIN.toPx() }) }
    val minCrop = with(density) { MIN_CROP.toPx() }
    val reach = with(density) { HANDLE_REACH.toPx() }
    val tapReach = with(density) { TAP_REACH.toPx() }
    val knob = with(density) { TEXT_KNOB_DISTANCE.toPx() }
    val entrySpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val closeSpec = MaterialTheme.motionScheme.slowSpatialSpec<Float>()

    val entry = remember(screen.id) { Animatable(0f) }
    val closing = remember(screen.id, screen.selectionId) { Animatable(0f) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var finger by remember { mutableStateOf(Offset.Zero) }
    var isInking by remember(screen.id) { mutableStateOf(false) }
    var isDragging by remember(screen.id) { mutableStateOf(false) }

    LaunchedEffect(screen.id) {
        haptics.open()
        entry.animateTo(1f, entrySpec)
    }

    // Hero moment: the open stroke closes and becomes the selection.
    LaunchedEffect(closing) {
        if (!screen.hasSelection) return@LaunchedEffect
        // Felt exactly when the loop is seen closing. A tap already had its own effect.
        var isFelt = screen.stroke.isEmpty()
        closing.animateTo(1f, closeSpec) {
            if (!isFelt && value >= 1f) {
                isFelt = true
                haptics.loopClosed()
            }
        }
    }

    fun bounds() = ScreenBox(
        left = origin.x,
        top = origin.y,
        right = origin.x + viewSize.width,
        bottom = origin.y + viewSize.height
    )

    fun select(box: ScreenBox) = screen.select(fitCrop(box, bounds(), minCrop))

    /** Selects the text under the finger, which also removes the rectangle. */
    fun pick(point: Offset) {
        val index = wordAt(screen.words, point.x, point.y, tapReach)
        if (index != null) {
            haptics.pick()
            screen.select(
                screen.selection?.grownAt(index, screen.words) ?: TextSelection(index, index)
            )
        } else if (screen.region?.contains(point.x, point.y) != true) {
            if (screen.hasSelection) haptics.release()
            screen.clearSelection()
        }
    }

    // A tap made while the text was still being read is answered as soon as it is ready.
    LaunchedEffect(screen.isReading, screen.pendingTap) {
        val tap = screen.pendingTap
        if (tap != null && !screen.isReading) {
            screen.pendingTap = null
            pick(tap)
        }
    }

    val region = screen.region
    val selection = screen.selection
    val words = when {
        selection != null -> selection.wordsOf(screen.words)
        region != null -> wordsIn(screen.words, region)
        else -> emptyList()
    }
    val lines = lineBoxes(words)
    // The controls use the side with more free space.
    val areaTop = region?.top ?: lines.minOfOrNull { it.top }
    val areaBottom = region?.bottom ?: lines.maxOfOrNull { it.bottom }
    val controlsOnTop = areaTop != null && areaBottom != null &&
        areaTop - origin.y > viewSize.height - (areaBottom - origin.y)
    // A translation is there to be read, so it stays almost as bright as the screen.
    val scrim by animateFloatAsState(
        targetValue = if (screen.translation.isShown && !screen.hasSelection) READING_SCRIM_ALPHA
        else SCRIM_ALPHA,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "scrim"
    )
    // They fade while the finger works, so they never cover what is being adjusted.
    val controlsAlpha by animateFloatAsState(
        targetValue = if (isDragging) 0f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "controls"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned {
                val location = IntArray(2)
                view.getLocationOnScreen(location)
                origin = Offset(location[0].toFloat(), location[1].toFloat())
                viewSize = it.size
            }
    ) {
        // The screenshot is recorded once: drawing the stroke does not touch it.
        Canvas(Modifier.fillMaxSize()) {
            screen.image?.let { image ->
                val factor = screenWidth / image.width
                translate(-origin.x, -origin.y) {
                    scale(factor, pivot = Offset.Zero) { drawImage(image) }
                }
            }
        }
        if (screen.translation.isShown) {
            Canvas(Modifier.fillMaxSize()) {
                translate(-origin.x, -origin.y) {
                    drawIntoCanvas { it.nativeCanvas.drawTranslation(screen.translation.texts) }
                }
            }
        }
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(screen.id) {
                    // What the finger grabbed, and where the selection was at that moment.
                    var handle: CropHandle? = null
                    var start = ScreenBox(0f, 0f, 0f, 0f)
                    var grab = Offset.Zero
                    var isAtWall = false
                    // While a text handle moves, the other end of the selection stays here.
                    var fixedWord: Int? = null
                    var toWord = Offset.Zero
                    detectInk(
                        onDown = { point ->
                            val current = screen.region
                            val onScreen = point + origin
                            handle = current?.let {
                                cropHandleAt(it, onScreen.x, onScreen.y, reach)
                            }
                            val held = screen.selection
                                ?.let { textHandleAt(it, screen.words, onScreen, knob, reach) }
                            fixedWord = held?.fixedWord
                            toWord = held?.let { it.aim - onScreen } ?: Offset.Zero
                            start = current ?: start
                            grab = point
                            finger = point
                            isAtWall = false
                            inkGrain.reset()
                            cropGrain.reset()
                            isInking = handle == null && fixedWord == null
                        },
                        onStart = { point ->
                            isDragging = true
                            if (fixedWord != null) {
                                haptics.grab()
                            } else if (handle == null) {
                                haptics.drawStart()
                                screen.clearSelection()
                                screen.stroke.add(point)
                            } else {
                                haptics.grab()
                                // The stroke already became a rectangle.
                                screen.stroke.clear()
                            }
                        },
                        onMove = { point, time ->
                            val distance = (point - finger).getDistance()
                            finger = point
                            if (isDragging && !isAtWall && fixedWord == null) {
                                val grain = if (handle == null) inkGrain else cropGrain
                                if (grain.move(distance, time)) haptics.grain()
                            }
                        },
                        onDraw = { point ->
                            val held = handle
                            val fixed = fixedWord
                            if (fixed != null) {
                                val aim = point + origin + toWord
                                val moving = nearestWord(screen.words, aim.x, aim.y) ?: fixed
                                val next =
                                    TextSelection(minOf(fixed, moving), maxOf(fixed, moving))
                                if (next != screen.selection) haptics.step()
                                screen.selection = next
                            } else if (held == null) {
                                screen.stroke.add(point)
                            } else {
                                val move = point - grab
                                val crop =
                                    dragCrop(start, held, move.x, move.y, bounds(), minCrop)
                                val isBlocked =
                                    isCropBlocked(start, held, move.x, move.y, crop)
                                if (isBlocked && !isAtWall) haptics.wall()
                                isAtWall = isBlocked
                                screen.region = crop
                            }
                        },
                        onEnd = { result ->
                            isInking = false
                            isDragging = false
                            when (result) {
                                InkResult.DRAWN -> if (handle == null && fixedWord == null) {
                                    strokeBounds(screen.stroke, origin)?.let(::select)
                                } else {
                                    haptics.release()
                                }

                                InkResult.TAPPED ->
                                    if (screen.isReading) {
                                        haptics.click()
                                        screen.pendingTap = finger + origin
                                    } else {
                                        pick(finger + origin)
                                    }

                                InkResult.CANCELED ->
                                    if (handle != null) screen.region = start
                                    else if (fixedWord == null) screen.clearSelection()
                            }
                        }
                    )
                }
        ) {
            drawSelection(
                points = screen.stroke,
                region = region?.movedBy(-origin.x, -origin.y),
                lines = lines.map { it.movedBy(-origin.x, -origin.y) },
                isText = selection != null,
                closing = closing.value.coerceIn(0f, 1f),
                scrimAlpha = scrim * entry.value.coerceIn(0f, 1f),
                ink = ink
            )
        }
        FingerGlow(position = { finger }, isPressed = isInking, ink = ink, isCalm = isCalm)

        Column(
            modifier = Modifier
                .align(if (controlsOnTop) Alignment.TopCenter else Alignment.BottomCenter)
                .safeDrawingPadding()
                .padding(16.dp)
                .widthIn(max = 480.dp)
                .graphicsLayer {
                    translationY = (1f - entry.value) * ENTRY_OFFSET.toPx()
                    alpha = controlsAlpha
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val selected = joinWords(words)
            ResultPanel(message(screen, selected)) {
                if (screen.translation.isShown && !screen.hasSelection) {
                    LanguagePicker(screen.translation, onChoose = onTranslate)
                }
            }
            Controls(
                hasText = selected.isNotEmpty(),
                canSave = region != null && screen.image != null,
                canSelectAll = !screen.hasSelection && !screen.isReading && screen.words.isNotEmpty(),
                onSelectAll = {
                    haptics.pick()
                    screen.select(TextSelection(0, screen.words.lastIndex))
                },
                canCopyDetails = !screen.hasSelection && screen.isWithoutText,
                onCopyDetails = onCopyDetails,
                canAddLanguage = !screen.hasSelection && screen.translation.problem in ADDABLE,
                isTranslated = screen.translation.isShown,
                onTranslate = {
                    if (screen.translation.isShown) {
                        onShowOriginal()
                    } else {
                        haptics.pick()
                        onTranslate(null)
                    }
                },
                onAddLanguage = onAddLanguage,
                onCopy = { onCopy(selected) },
                onShare = { onShare(selected) },
                onSave = {
                    haptics.click()
                    screen.region?.let(onSave)
                },
                onClose = onClose
            )
        }
    }
}

@Composable
private fun Controls(
    hasText: Boolean,
    canSave: Boolean,
    canSelectAll: Boolean,
    canCopyDetails: Boolean,
    canAddLanguage: Boolean,
    isTranslated: Boolean,
    onTranslate: () -> Unit,
    onAddLanguage: () -> Unit,
    onSelectAll: () -> Unit,
    onCopyDetails: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit
) {
    HorizontalFloatingToolbar(
        expanded = true,
        colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors()
    ) {
        IconButton(onClick = onClose) {
            Icon(
                painter = painterResource(R.drawable.ic_close),
                contentDescription = stringResource(R.string.overlay_close)
            )
        }
        TranslateButton(isTranslated, onTranslate)
        if (canSelectAll) ToolbarTextButton(R.string.overlay_select_all, onSelectAll)
        if (canCopyDetails) ToolbarTextButton(R.string.overlay_copy_details, onCopyDetails)
        // Only one action is emphasized: copying text, or saving when there is none.
        if (canSave && hasText) ToolbarTextButton(R.string.overlay_save, onSave)
        if (hasText) {
            IconButton(onClick = onShare) {
                Icon(
                    painter = painterResource(R.drawable.ic_share),
                    contentDescription = stringResource(R.string.overlay_share)
                )
            }
            ToolbarMainButton(R.string.overlay_copy, onCopy)
        } else if (canSave) {
            ToolbarMainButton(R.string.overlay_save, onSave)
        } else if (canAddLanguage) {
            ToolbarMainButton(R.string.overlay_add_language, onAddLanguage)
        }
    }
}

/** Always there. The filled shape and its description say that the translation is on. */
@Composable
private fun TranslateButton(isTranslated: Boolean, onClick: () -> Unit) {
    val icon = @Composable {
        Icon(
            painter = painterResource(R.drawable.ic_translate),
            contentDescription = stringResource(
                if (isTranslated) R.string.overlay_show_original else R.string.overlay_translate
            )
        )
    }
    if (isTranslated) FilledIconButton(onClick = onClick, content = icon)
    else IconButton(onClick = onClick, content = icon)
}

@Composable
private fun ToolbarMainButton(text: Int, onClick: () -> Unit) {
    Button(onClick = onClick, shapes = ButtonDefaults.shapes()) {
        Text(stringResource(text))
    }
}

@Composable
private fun ToolbarTextButton(text: Int, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current)
    ) {
        Text(stringResource(text))
    }
}

@Composable
private fun ResultPanel(message: String, content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier.padding(vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier
                    .heightIn(max = 200.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp)
            )
            content()
        }
    }
}

@Composable
private fun message(screen: CapturedScreen, selected: String): String = when {
    selected.isNotEmpty() -> selected
    screen.pendingTap != null -> stringResource(R.string.overlay_reading)
    screen.region == null && screen.translation.isShown -> translationMessage(screen.translation)
    // Shown at once: a silent failure looks like a screen without text.
    screen.readError != null -> stringResource(R.string.overlay_read_failed, screen.readError.orEmpty())
    screen.imageBlocked -> stringResource(R.string.overlay_image_blocked)
    screen.region != null && screen.image != null -> stringResource(R.string.overlay_adjust)
    screen.region != null -> stringResource(R.string.overlay_no_text)
    screen.isWithoutText -> stringResource(R.string.overlay_no_words)
    else -> stringResource(R.string.overlay_hint)
}

@Composable
private fun translationMessage(state: TranslationState): String = when (state.problem) {
    TranslateProblem.NO_LANGUAGES -> stringResource(R.string.overlay_no_languages)
    TranslateProblem.NO_ROUTE -> stringResource(R.string.overlay_no_route)
    TranslateProblem.NOT_WORKING ->
        stringResource(R.string.overlay_translate_failed, state.problemCode)

    null -> stringResource(
        when {
            state.isWorking -> R.string.overlay_translating
            state.texts.isEmpty() -> R.string.overlay_nothing_translated
            else -> R.string.overlay_translated
        }
    )
}

private fun DrawScope.drawSelection(
    points: List<Offset>,
    region: ScreenBox?,
    lines: List<ScreenBox>,
    isText: Boolean,
    closing: Float,
    scrimAlpha: Float,
    ink: InkColors
) {
    if (isText) {
        drawTextSelection(lines, ink, scrimAlpha, closing)
        return
    }
    if (region == null) {
        drawRect(Color.Black, alpha = scrimAlpha)
        if (points.size > 1) drawInk(smoothPath(points), ink, flash = 0f)
        return
    }
    val isMorphing = points.size > 1 && closing < 1f
    val loop = if (isMorphing) {
        smoothPath(morphToBox(points, region, closing)).apply { close() }
    } else {
        cropOutline(region)
    }
    clipPath(loop, ClipOp.Difference) { drawRect(Color.Black, alpha = scrimAlpha) }
    for (box in lines) {
        drawRoundRect(
            color = ink.halo,
            topLeft = Offset(box.left, box.top),
            size = Size(box.width, box.height),
            cornerRadius = CornerRadius(8.dp.toPx()),
            alpha = HIGHLIGHT_ALPHA * closing
        )
    }
    // The stroke fades only in the last part, when it already has the final shape.
    if (isMorphing) {
        drawInk(loop, ink, flash = 1f - closing, alpha = ((1f - closing) * 3f).coerceAtMost(1f))
    }
    drawCropFrame(region, ink, alpha = closing * closing)
}

/** @param aim point of the text that the handle marks, @param fixedWord the other end. */
private class HeldText(val aim: Offset, val fixedWord: Int)

/** Finds the handle of the text selection near the finger. The closest one wins. */
private fun textHandleAt(
    selection: TextSelection,
    words: List<Word>,
    point: Offset,
    knob: Float,
    reach: Float
): HeldText? {
    val first = words.getOrNull(selection.first)?.box ?: return null
    val last = words.getOrNull(selection.last)?.box ?: return null
    val toStart = (point - Offset(first.left, first.bottom + knob)).getDistance()
    val toEnd = (point - Offset(last.right, last.bottom + knob)).getDistance()
    return when {
        minOf(toStart, toEnd) > reach -> null
        toStart < toEnd ->
            HeldText(Offset(first.left, (first.top + first.bottom) / 2f), selection.last)
        else -> HeldText(Offset(last.right, (last.top + last.bottom) / 2f), selection.first)
    }
}

private enum class InkResult { DRAWN, TAPPED, CANCELED }

/**
 * Follows one finger from the first touch, so the light appears at once. A touch that
 * stays in place is a tap, any longer movement is a drawing.
 */
private suspend fun PointerInputScope.detectInk(
    onDown: (Offset) -> Unit,
    onStart: (Offset) -> Unit,
    onMove: (Offset, Long) -> Unit,
    onDraw: (Offset) -> Unit,
    onEnd: (InkResult) -> Unit
) = awaitEachGesture {
    val down = awaitFirstDown()
    down.consume()
    onDown(down.position)
    var isDrawing = false
    var result = InkResult.CANCELED
    try {
        val isCompleted = drag(down.id) { change ->
            val distance = (change.position - down.position).getDistance()
            if (!isDrawing && distance > viewConfiguration.touchSlop) {
                isDrawing = true
                onStart(down.position)
            }
            if (isDrawing) {
                // Points between two frames keep fast strokes round.
                change.historical.forEach { onDraw(it.position) }
                onDraw(change.position)
            }
            onMove(change.position, change.uptimeMillis)
            change.consume()
        }
        if (isCompleted) result = if (isDrawing) InkResult.DRAWN else InkResult.TAPPED
    } finally {
        // Also runs when the gesture is interrupted, so the light never stays on.
        onEnd(result)
    }
}

/** Bounds of the drawn stroke in screen pixels, or null when nothing was drawn. */
private fun strokeBounds(points: List<Offset>, origin: Offset): ScreenBox? {
    if (points.size < 2) return null
    return ScreenBox(
        left = points.minOf { it.x } + origin.x,
        top = points.minOf { it.y } + origin.y,
        right = points.maxOf { it.x } + origin.x,
        bottom = points.maxOf { it.y } + origin.y
    )
}

internal fun displayWidth(context: Context): Float =
    context.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds.width().toFloat()
