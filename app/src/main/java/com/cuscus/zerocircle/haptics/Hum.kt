package com.cuscus.zerocircle.haptics

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * A soft and continuous vibration that lasts while the finger moves.
 *
 * The system has only single ticks for this, so it needs the vibration permission. It is
 * marked as touch feedback, so it still follows the setting of the phone. Every vibration
 * has an end of its own: it can never stay on.
 */
internal class Hum(context: Context) {
    private val vibrator: Vibrator? =
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    private val attributes = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)
    private val handler = Handler(Looper.getMainLooper())
    private val pacer = HumPacer()
    private val fade = Runnable { fadeOut() }
    private var isOn = false

    /** Without control of the strength it would be a loud buzz. */
    val isAvailable: Boolean = vibrator?.hasVibrator() == true && vibrator.hasAmplitudeControl()

    fun move(distance: Float) {
        if (distance <= 0f) return
        if (pacer.move(distance, SystemClock.uptimeMillis())) {
            // A renewal goes on at full strength, without a second rise.
            play(if (isOn) STEADY else RISING)
            isOn = true
        }
        handler.removeCallbacks(fade)
        handler.postDelayed(fade, IDLE_MILLIS)
    }

    /** Ends at once, to leave the motor to the next effect. */
    fun stop() {
        handler.removeCallbacks(fade)
        pacer.reset()
        if (isOn) vibrator?.cancel()
        isOn = false
    }

    private fun fadeOut() {
        pacer.reset()
        if (isOn) play(FALLING)
        isOn = false
    }

    private fun play(wave: Wave) {
        vibrator?.vibrate(VibrationEffect.createWaveform(wave.timings, wave.strengths, -1), attributes)
    }

    private class Wave(val timings: LongArray, val strengths: IntArray)

    private companion object {
        /** Strength out of 255: just enough to feel it under the finger. */
        const val STRENGTH = 48

        /** The finger is still when it does not move for this long. */
        const val IDLE_MILLIS = 100L

        /** Longer than the time after which it is renewed. */
        const val LENGTH_MILLIS = 5_000L

        val RISING = Wave(
            longArrayOf(30L, 30L, LENGTH_MILLIS),
            intArrayOf(STRENGTH / 3, STRENGTH * 2 / 3, STRENGTH)
        )
        val STEADY = Wave(longArrayOf(LENGTH_MILLIS), intArrayOf(STRENGTH))
        val FALLING = Wave(longArrayOf(35L, 35L), intArrayOf(STRENGTH * 2 / 3, STRENGTH / 3))
    }
}
