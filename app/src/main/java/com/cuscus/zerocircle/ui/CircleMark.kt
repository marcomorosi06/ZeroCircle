package com.cuscus.zerocircle.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val START_ANGLE = 75f
private const val CORE_STEPS = 96

/**
 * The app symbol, with a ring that closes as setup progresses. It is decorative:
 * the same state must always be written in text next to it.
 *
 * @param progress from 0 to 1, where 1 is a closed ring.
 */
@Composable
fun CircleMark(
    progress: Float,
    modifier: Modifier = Modifier,
    ringColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    coreColor: Color = MaterialTheme.colorScheme.tertiary
) {
    val sweep by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f) * 360f,
        animationSpec = MaterialTheme.motionScheme.slowSpatialSpec(),
        label = "ring"
    )
    Canvas(modifier) {
        // Same proportions as the launcher icon: radius 21, stroke 8, core 10.
        val unit = size.minDimension / 50f
        val radius = 21f * unit
        drawArc(
            color = ringColor,
            startAngle = START_ANGLE,
            sweepAngle = sweep.coerceIn(0f, 360f),
            useCenter = false,
            topLeft = Offset(center.x - radius, center.y - radius),
            size = Size(radius * 2f, radius * 2f),
            style = Stroke(width = 8f * unit, cap = StrokeCap.Round)
        )
        drawPath(corePath(center, 10f * unit), coreColor)
    }
}

private fun corePath(center: Offset, radius: Float): Path = Path().apply {
    for (step in 0 until CORE_STEPS) {
        val angle = 2.0 * PI * step / CORE_STEPS
        val r = radius * (1.0 + 0.13 * cos(4.0 * angle))
        val x = center.x + (r * cos(angle)).toFloat()
        val y = center.y + (r * sin(angle)).toFloat()
        if (step == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}
