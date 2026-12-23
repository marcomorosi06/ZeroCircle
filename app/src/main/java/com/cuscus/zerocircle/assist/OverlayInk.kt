package com.cuscus.zerocircle.assist

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import com.cuscus.zerocircle.assist.Box as ScreenBox

private const val SPIN_MILLIS = 2_400
private const val FULL_TURN = (2.0 * PI).toFloat()

/** How much the halo brightens at the moment the loop closes. */
private const val CLOSING_FLASH = 0.9f

private val CORE_WIDTH = 5.dp
private val HALO_WIDTH = 34.dp
private val GLOW_RADIUS = 56.dp
private val GLOW_ORBIT = 26.dp
private val TIP_RADIUS = 9.dp
private val CROP_RADIUS = 10.dp
private val CROP_LINE_WIDTH = 2.dp
private val CROP_HANDLE_WIDTH = 6.dp
private val CROP_ARM = 26.dp
private val TEXT_RADIUS = 6.dp
private val TEXT_KNOB = 7.dp
private const val TEXT_TINT = 0.32f

/** The handles hang below the text, so the finger does not hide it. */
internal val TEXT_KNOB_DISTANCE = 9.dp

/** Thin overlapping layers look like a soft blur, at a fraction of the cost. */
private const val HALO_LAYERS = 8
private const val HALO_LAYER_ALPHA = 0.1f
private const val GLOW_SATURATION = 2.2f

/**
 * Colors of the stroke and of the light under the finger. They come from the theme,
 * so they follow the wallpaper, or the lilac palette when dynamic colors are off.
 *
 * The "fixed" roles are the same in light and dark mode, which keeps the stroke bright
 * over the dimmed screen.
 */
internal class InkColors(scheme: ColorScheme) {
    val core: Color = lerp(scheme.primaryFixed, Color.White, 0.6f)
    val halo: Color = vivid(scheme.primaryFixedDim, scheme.onPrimaryFixedVariant)
    val glow: List<Color> = listOf(
        halo,
        vivid(scheme.tertiaryFixedDim, scheme.onTertiaryFixedVariant),
        vivid(scheme.secondaryFixedDim, scheme.onSecondaryFixedVariant)
    )

    /**
     * Theme tones are soft, while light needs strong colors: this takes a mid tone and
     * moves each channel away from gray. The hue stays the one of the theme.
     */
    private fun vivid(light: Color, dark: Color): Color {
        val tone = lerp(light, dark, 0.35f)
        val gray = (tone.red + tone.green + tone.blue) / 3f
        fun boost(channel: Float) = (gray + (channel - gray) * GLOW_SATURATION).coerceIn(0f, 1f)
        return Color(boost(tone.red), boost(tone.green), boost(tone.blue))
    }
}

/** The light that follows the finger: three theme colors turning around a bright tip. */
@Composable
internal fun FingerGlow(position: () -> Offset, isPressed: Boolean, ink: InkColors, isCalm: Boolean) {
    val presence by animateFloatAsState(
        targetValue = if (isPressed) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "glow"
    )
    // Nothing is composed, animated or drawn while no finger is down.
    if (presence <= 0.01f) return

    // Read only while drawing, so each frame repaints the light and nothing else.
    val turn = if (isCalm) null else glowTurn()
    val tip = remember(ink) { lerp(ink.core, Color.White, 0.5f) }
    Canvas(Modifier.fillMaxSize()) {
        val center = position()
        val alpha = presence.coerceIn(0f, 1f)
        val radius = GLOW_RADIUS.toPx() * presence
        val orbit = GLOW_ORBIT.toPx() * presence
        ink.glow.forEachIndexed { index, color ->
            val angle = FULL_TURN * ((turn?.value ?: 0f) + index.toFloat() / ink.glow.size)
            val blob = center + Offset(cos(angle) * orbit, sin(angle) * orbit)
            drawLight(color, blob, radius, alpha)
        }
        drawLight(ink.core, center, radius * 0.4f, alpha * 0.8f)
        drawCircle(tip, radius = TIP_RADIUS.toPx() * presence, center = center, alpha = alpha)
    }
}

@Composable
private fun glowTurn(): State<Float> {
    val transition = rememberInfiniteTransition(label = "glow turn")
    return transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(SPIN_MILLIS, easing = LinearEasing)),
        label = "turn"
    )
}

/** A soft round light. A gradient costs far less than a real blur. */
private fun DrawScope.drawLight(color: Color, center: Offset, radius: Float, alpha: Float) {
    if (radius <= 0f) return
    drawCircle(
        brush = Brush.radialGradient(
            0f to color.copy(alpha = 0.85f),
            0.45f to color.copy(alpha = 0.35f),
            1f to color.copy(alpha = 0f),
            center = center,
            radius = radius
        ),
        radius = radius,
        center = center,
        alpha = alpha,
        blendMode = BlendMode.Screen
    )
}

/**
 * Draws the stroke as a bright line inside a colored halo.
 *
 * @param flash from 0 to 1, extra light used when the loop closes.
 */
internal fun DrawScope.drawInk(path: Path, ink: InkColors, flash: Float, alpha: Float = 1f) {
    val boost = 1f + CLOSING_FLASH * flash.coerceIn(0f, 1f)
    for (layer in HALO_LAYERS downTo 1) {
        val width = CORE_WIDTH + (HALO_WIDTH - CORE_WIDTH) * (layer.toFloat() / HALO_LAYERS)
        drawLine(path, ink.halo, width, HALO_LAYER_ALPHA * boost * alpha, BlendMode.Screen)
    }
    drawLine(path, ink.core, CORE_WIDTH, alpha, BlendMode.SrcOver)
}

private fun DrawScope.drawLine(
    path: Path,
    color: Color,
    width: Dp,
    alpha: Float,
    blendMode: BlendMode
) {
    drawPath(
        path = path,
        color = color,
        alpha = alpha,
        style = Stroke(width = width.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        blendMode = blendMode
    )
}

/** Turns raw touch points into a smooth curve that passes between them. */
internal fun smoothPath(points: List<Offset>): Path = Path().apply {
    if (points.isEmpty()) return@apply
    moveTo(points.first().x, points.first().y)
    for (index in 1 until points.lastIndex) {
        val control = points[index]
        val next = points[index + 1]
        quadraticTo(
            control.x,
            control.y,
            (control.x + next.x) / 2f,
            (control.y + next.y) / 2f
        )
    }
    lineTo(points.last().x, points.last().y)
}

/**
 * The stroke while it turns into the selection: each point slides towards the border
 * of [target], until the loop becomes a rectangle.
 */
internal fun morphToBox(points: List<Offset>, target: ScreenBox, progress: Float): List<Offset> {
    val center = Offset((target.left + target.right) / 2f, (target.top + target.bottom) / 2f)
    return points.map { point ->
        val ray = point - center
        val toSide = minOf(
            if (ray.x == 0f) Float.MAX_VALUE else target.width / 2f / abs(ray.x),
            if (ray.y == 0f) Float.MAX_VALUE else target.height / 2f / abs(ray.y)
        )
        val onBorder = if (toSide == Float.MAX_VALUE) point else center + ray * toSide
        point + (onBorder - point) * progress
    }
}

/** The selection border, with thick corners and sides that show where to drag. */
internal fun DrawScope.drawCropFrame(box: ScreenBox, ink: InkColors, alpha: Float) {
    val radius = minOf(CROP_RADIUS.toPx(), box.width / 2f, box.height / 2f)
    val outline = roundedBox(box, radius)
    drawLine(outline, ink.halo, HALO_WIDTH * 0.5f, 0.22f * alpha, BlendMode.Screen)
    drawLine(outline, ink.core, CROP_LINE_WIDTH, 0.8f * alpha, BlendMode.SrcOver)

    val arm = minOf(CROP_ARM.toPx(), box.width / 3f, box.height / 3f)
    val handles = Path().apply {
        for ((x, inX) in listOf(box.left to 1f, box.right to -1f)) {
            for ((y, inY) in listOf(box.top to 1f, box.bottom to -1f)) {
                val turn = minOf(radius, arm)
                moveTo(x, y + inY * arm)
                lineTo(x, y + inY * turn)
                quadraticTo(x, y, x + inX * turn, y)
                lineTo(x + inX * arm, y)
            }
        }
        val middle = Offset((box.left + box.right) / 2f, (box.top + box.bottom) / 2f)
        if (box.width > arm * 4f) {
            for (y in listOf(box.top, box.bottom)) {
                moveTo(middle.x - arm / 2f, y)
                lineTo(middle.x + arm / 2f, y)
            }
        }
        if (box.height > arm * 4f) {
            for (x in listOf(box.left, box.right)) {
                moveTo(x, middle.y - arm / 2f)
                lineTo(x, middle.y + arm / 2f)
            }
        }
    }
    drawLine(handles, ink.core, CROP_HANDLE_WIDTH, alpha, BlendMode.SrcOver)
}

/**
 * Selected text: the words stay bright, with a handle at each end.
 *
 * @param lines one box for each line, in reading order.
 */
internal fun DrawScope.drawTextSelection(
    lines: List<ScreenBox>,
    ink: InkColors,
    scrimAlpha: Float,
    presence: Float
) {
    val radius = TEXT_RADIUS.toPx()
    val shape = Path().apply {
        for (line in lines) addPath(roundedBox(line, minOf(radius, line.height / 2f, line.width / 2f)))
    }
    clipPath(shape, ClipOp.Difference) { drawRect(Color.Black, alpha = scrimAlpha) }
    drawPath(shape, ink.halo, alpha = TEXT_TINT * presence)
    if (lines.isEmpty()) return
    drawTextHandle(lines.first().left, lines.first(), ink, presence)
    drawTextHandle(lines.last().right, lines.last(), ink, presence)
}

private fun DrawScope.drawTextHandle(x: Float, line: ScreenBox, ink: InkColors, presence: Float) {
    val knob = Offset(x, line.bottom + TEXT_KNOB_DISTANCE.toPx())
    val stem = Path().apply {
        moveTo(x, line.top)
        lineTo(x, knob.y)
    }
    drawLine(stem, ink.halo, CROP_LINE_WIDTH * 2f, presence, BlendMode.SrcOver)
    // The colored ring keeps the handle visible on white pages too.
    drawCircle(ink.halo, TEXT_KNOB.toPx() * 1.35f * presence, knob, alpha = presence)
    drawCircle(ink.core, TEXT_KNOB.toPx() * presence, knob, alpha = presence)
}

/** Outline of the selection, also used to keep that area bright. */
internal fun DrawScope.cropOutline(box: ScreenBox): Path =
    roundedBox(box, minOf(CROP_RADIUS.toPx(), box.width / 2f, box.height / 2f))

private fun roundedBox(box: ScreenBox, radius: Float): Path = Path().apply {
    moveTo(box.left + radius, box.top)
    lineTo(box.right - radius, box.top)
    quadraticTo(box.right, box.top, box.right, box.top + radius)
    lineTo(box.right, box.bottom - radius)
    quadraticTo(box.right, box.bottom, box.right - radius, box.bottom)
    lineTo(box.left + radius, box.bottom)
    quadraticTo(box.left, box.bottom, box.left, box.bottom - radius)
    lineTo(box.left, box.top + radius)
    quadraticTo(box.left, box.top, box.left + radius, box.top)
    close()
}
