package com.cuscus.zerocircle.assist

import android.content.Context
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.magnifier
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.cuscus.zerocircle.haptics.GrainPacer
import com.cuscus.zerocircle.haptics.rememberHaptics
import com.cuscus.zerocircle.translate.drawTranslation
import com.cuscus.zerocircle.assist.Box as ScreenBox

private const val SCRIM_ALPHA = 0.45f

/** A translation is there to be read, so it stays almost as bright as the screen. */
private const val READING_SCRIM_ALPHA = 0.08f

/** A tap this close to a word still selects it. */
private val TAP_REACH = 12.dp
private val MIN_CROP = 48.dp

/** Distance between two haptic ticks, only for motors without a continuous vibration. */
private val INK_GRAIN = 18.dp
private val CROP_GRAIN = 32.dp

/** Resizing lasts longer than drawing: rare ticks are softer to the hand. */
private const val CROP_GAP_MILLIS = 140L
private val INK_STEP = 2.5.dp

/** How far from a border or a handle a finger can still grab it. */
private val HANDLE_REACH = 28.dp

private const val PENDING_MILLIS = 900
private const val PENDING_ALPHA = 0.16f

/** The frozen screen with its selection or, in the live translation, only the texts. */
@Composable
internal fun OverlayScreen(
    screen: CapturedScreen,
    isCalm: Boolean,
    hasLanguages: Boolean,
    actions: OverlayActions
) {
    val haptics = rememberHaptics()
    val density = LocalDensity.current
    val view = LocalView.current
    val touch = remember(screen, density, haptics) {
        with(density) {
            OverlayTouch(
                screen = screen,
                haptics = haptics,
                sizes = TouchSizes(
                    minCrop = MIN_CROP.toPx(),
                    reach = HANDLE_REACH.toPx(),
                    tapReach = TAP_REACH.toPx(),
                    handleRadius = TEXT_HANDLE_RADIUS.toPx(),
                    inkStep = INK_STEP.toPx()
                ),
                inkGrain = GrainPacer(INK_GRAIN.toPx()),
                cropGrain = GrainPacer(CROP_GRAIN.toPx(), CROP_GAP_MILLIS),
                onReadFirst = actions::readFirst
            )
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned {
                val location = IntArray(2)
                view.getLocationOnScreen(location)
                val origin = Offset(location[0].toFloat(), location[1].toFloat())
                touch.origin = origin
                touch.bounds = ScreenBox(
                    origin.x, origin.y, origin.x + it.size.width, origin.y + it.size.height
                )
            }
    ) {
        if (screen.isLive) {
            TranslatedTexts(screen, touch)
            LiveControls(screen, touch, isCalm, actions)
        } else {
            FrozenScreen(screen, touch, isCalm, hasLanguages, actions)
        }
    }
}

@Composable
private fun FrozenScreen(
    screen: CapturedScreen,
    touch: OverlayTouch,
    isCalm: Boolean,
    hasLanguages: Boolean,
    actions: OverlayActions
) {
    val haptics = rememberHaptics()
    val colorScheme = MaterialTheme.colorScheme
    val ink = remember(colorScheme) { InkColors(colorScheme) }
    val screenWidth = displayWidth(LocalContext.current)
    val entry = remember(screen.id) { Animatable(0f) }
    val entrySpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    LaunchedEffect(screen.id) {
        touch.reset()
        haptics.open()
        entry.animateTo(1f, entrySpec)
    }
    LaunchedEffect(screen.words, screen.isReading, screen.pendingTap) { touch.answerPendingTap() }

    // The screenshot is recorded once: drawing the stroke does not touch it.
    Canvas(Modifier.fillMaxSize()) {
        screen.image?.let { image ->
            val factor = screenWidth / image.width
            translate(-touch.origin.x, -touch.origin.y) {
                scale(factor, pivot = Offset.Zero) { drawImage(image) }
            }
        }
    }
    TranslatedTexts(screen, touch)
    if (screen.sight.isUsable) {
        SelectionLayer(screen, touch, ink, entry = { entry.value.coerceIn(0f, 1f) })
        PendingLines(screen, touch, ink, isCalm)
        FingerGlow(position = { touch.finger }, isPressed = touch.isInking, ink = ink, isCalm = isCalm)
    }
    if (!isCalm) OpeningWave(screen.id, ink)
    OverlayControls(screen, touch, entry = { entry.value }, hasLanguages, actions)
}

internal val ScreenSight.isUsable: Boolean
    get() = this == ScreenSight.LOADING || this == ScreenSight.CLEAR || this == ScreenSight.TEXT_ONLY

/** The translations in the place of the original texts. */
@Composable
private fun TranslatedTexts(screen: CapturedScreen, touch: OverlayTouch) {
    val state = screen.translation
    if (!state.isShown) return
    // They disappear at once, because the page is already moving under them.
    val presence by animateFloatAsState(
        targetValue = if (state.isMoving) 0f else 1f,
        animationSpec = if (state.isMoving) snap() else MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "texts"
    )
    Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = presence }) {
        translate(-touch.origin.x, -touch.origin.y) {
            drawIntoCanvas { it.nativeCanvas.drawTranslation(state.texts) }
        }
    }
}

/** The dark layer, the drawing and the selection. It also receives the touches. */
@Composable
private fun SelectionLayer(
    screen: CapturedScreen,
    touch: OverlayTouch,
    ink: InkColors,
    entry: () -> Float
) {
    val haptics = rememberHaptics()
    val closing = remember(screen.id, screen.selectionId) { Animatable(0f) }
    val closeSpec = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    val textSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    // Hero moment: the open stroke closes and becomes the selection.
    LaunchedEffect(closing) {
        if (!screen.hasSelection) return@LaunchedEffect
        // Felt exactly when the loop is seen closing. A tap already had its own effect.
        var isFelt = screen.stroke.isEmpty()
        closing.animateTo(1f, if (isFelt) textSpec else closeSpec) {
            if (!isFelt && value >= 1f) {
                isFelt = true
                haptics.loopClosed()
            }
        }
    }
    val isReadingTranslation = screen.translation.isShown && !screen.hasSelection
    val scrim by animateFloatAsState(
        targetValue = if (isReadingTranslation) READING_SCRIM_ALPHA else SCRIM_ALPHA,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "scrim"
    )
    val latestTouch by rememberUpdatedState(touch)
    Spacer(
        Modifier
            .fillMaxSize()
            .magnifier(sourceCenter = { touch.magnified ?: Offset.Unspecified })
            .pointerInput(screen.id) { detectTouches(latestTouch) }
            .drawWithCache {
                // Built again only when the selection changes, not at each frame.
                val origin = touch.origin
                val region = screen.region?.movedBy(-origin.x, -origin.y)
                val selection = screen.selection
                val lines = withoutOverlaps(screen.selectedLines).map { it.movedBy(-origin.x, -origin.y) }
                val words = screen.words
                onDrawBehind {
                    drawSelection(
                        points = screen.stroke,
                        region = region,
                        lines = lines,
                        isText = selection != null,
                        closing = closing.value.coerceIn(0f, 1f),
                        scrimAlpha = scrim * entry(),
                        ink = ink
                    )
                    val first = selection?.let { words.getOrNull(it.start.word) }
                    val last = selection?.let { words.getOrNull(it.end.word) }
                    if (selection != null && first != null && last != null) {
                        val presence = closing.value.coerceIn(0f, 1.2f)
                        val start = Offset(first.edge(selection.start.offset), first.box.bottom) - origin
                        val end = Offset(last.edge(selection.end.offset), last.box.bottom) - origin
                        drawTextHandle(start.x, start.y, isStart = true, ink, presence)
                        drawTextHandle(end.x, end.y, isStart = false, ink, presence)
                    }
                }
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
        drawPath(scrimAround(lines, textRadius()), Color.Black, alpha = scrimAlpha)
        drawTextTint(lines, ink, isText = true, presence = closing)
        // A highlight becomes the selection of its text.
        if (points.size > 1 && closing < 1f) drawInk(smoothPath(points), ink, flash = 1f - closing, alpha = 1f - closing)
        return
    }
    if (region == null) {
        drawRect(Color.Black, alpha = scrimAlpha)
        if (points.size > 1) drawInk(smoothPath(points), ink, flash = 0f)
        return
    }
    val isMorphing = points.size > 1 && closing < 1f
    // The light grows together with the line that closes around it.
    val hole = if (isMorphing) scrimAlpha * closing else scrimAlpha
    drawPath(scrimAround(listOf(region), cropRadius()), Color.Black, alpha = scrimAlpha)
    if (isMorphing) drawRect(Color.Black, region.topLeft(), region.size(), alpha = scrimAlpha - hole)
    drawTextTint(lines, ink, isText = false, presence = closing)
    // The stroke fades only in the last part, when it already has the final shape.
    if (isMorphing) {
        val loop = smoothPath(morphToBox(points, region, closing)).apply { close() }
        drawInk(loop, ink, flash = 1f - closing, alpha = ((1f - closing) * 3f).coerceAtMost(1f))
    }
    drawCropFrame(region, ink, alpha = closing * closing)
}

private fun ScreenBox.topLeft() = Offset(left, top)

private fun ScreenBox.size() = Size(width, height)

/** A soft light on the lines that are still being read, so it is clear that they are text. */
@Composable
private fun PendingLines(screen: CapturedScreen, touch: OverlayTouch, ink: InkColors, isCalm: Boolean) {
    if (screen.pendingLines.isEmpty()) return
    val pulse = if (isCalm) null else rememberInfiniteTransition(label = "pending").animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(PENDING_MILLIS, easing = LinearEasing), RepeatMode.Reverse),
        label = "pulse"
    )
    Canvas(Modifier.fillMaxSize()) {
        for (line in screen.pendingLines) {
            drawRoundRect(
                color = ink.core,
                topLeft = line.topLeft() - touch.origin,
                size = line.size(),
                cornerRadius = CornerRadius(textRadius()),
                alpha = PENDING_ALPHA * (pulse?.value ?: 0.6f)
            )
        }
    }
}

internal fun displayWidth(context: Context): Float =
    context.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds.width().toFloat()
