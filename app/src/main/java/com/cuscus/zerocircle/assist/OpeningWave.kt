package com.cuscus.zerocircle.assist

import android.graphics.RuntimeShader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.unit.dp

private const val WAVE_MILLIS = 1_100

/** Distance between two points of light. */
private val GRAIN = 5.dp

/**
 * A band of light that goes up from the bottom, with a grain that sparkles inside it. The
 * graphics processor draws it, and it exists only for the second in which it is visible.
 */
private const val WAVE = """
uniform float2 size;
uniform float progress;
uniform float cell;
layout(color) uniform half4 first;
layout(color) uniform half4 second;

float grain(float2 cell) {
    return fract(sin(dot(cell, float2(12.9898, 78.233))) * 43758.5453);
}

half4 main(float2 point) {
    float2 place = point / size;
    float bend = 0.06 * sin(place.x * 5.0 + progress * 6.0);
    float front = 1.25 - progress * 1.6 + bend;
    float away = (place.y - front) / 0.28;
    float band = exp(-away * away * 2.5);
    float2 home = floor(point / cell);
    float chance = grain(home);
    float beat = 0.5 + 0.5 * sin(progress * 22.0 + chance * 40.0);
    float spot = 1.0 - smoothstep(0.10, 0.34, distance(fract(point / cell), float2(0.5)));
    float sparkle = spot * step(0.72, chance) * beat;
    float light = band * (0.34 + 0.60 * sparkle) * (1.0 - progress * progress);
    half4 color = mix(first, second, half(clamp(place.x + bend * 3.0, 0.0, 1.0)));
    return half4(color.rgb * half(light), half(light));
}
"""

/** Says that the overlay is open, before anything else is ready. */
@Composable
internal fun OpeningWave(id: Int, ink: InkColors) {
    val progress = remember(id) { Animatable(0f) }
    LaunchedEffect(progress) {
        progress.animateTo(1f, tween(WAVE_MILLIS, easing = LinearOutSlowInEasing))
    }
    val isOver by remember(progress) { derivedStateOf { progress.value >= 1f } }
    if (isOver) return
    // Only a decoration: a graphics driver that refuses it must not stop anything.
    val shader = remember { runCatching { RuntimeShader(WAVE) }.getOrNull() } ?: return
    val brush = remember(shader) { ShaderBrush(shader) }
    Canvas(Modifier.fillMaxSize()) {
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("progress", progress.value)
        shader.setFloatUniform("cell", GRAIN.toPx())
        shader.setColorUniform("first", ink.halo.toArgbColor())
        shader.setColorUniform("second", ink.glow[1].toArgbColor())
        drawRect(brush, blendMode = BlendMode.Screen)
    }
}

private fun Color.toArgbColor(): Int = android.graphics.Color.argb(alpha, red, green, blue)
