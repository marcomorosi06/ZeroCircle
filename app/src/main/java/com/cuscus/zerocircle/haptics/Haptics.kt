package com.cuscus.zerocircle.haptics

import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView

/**
 * One feeling for each meaning, so the same event always feels the same.
 *
 * It uses the effects that the phone maker tuned for its own motor. Only [glide] is made
 * here, because the system has no continuous effect. All of them follow the touch feedback
 * setting of the system.
 */
class Haptics(private val view: View) {
    private val hum by lazy { Hum(view.context) }
    private var lastStep = 0L

    /** A light touch: something appeared or was opened. */
    fun open() = perform(HapticFeedbackConstants.CLOCK_TICK)

    /** An ordinary button. */
    fun click() = perform(HapticFeedbackConstants.CONTEXT_CLICK)

    /** The finger starts to draw. */
    fun drawStart() = perform(
        HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE,
        HapticFeedbackConstants.GESTURE_START
    )

    /** The grain of the stroke: very soft, repeated while the finger moves. */
    fun grain() = perform(
        HapticFeedbackConstants.SEGMENT_FREQUENT_TICK,
        HapticFeedbackConstants.TEXT_HANDLE_MOVE
    )

    /**
     * The finger draws or drags something: one soft vibration for the whole movement. Returns
     * false when the motor of the phone can only make ticks.
     */
    fun glide(distance: Float): Boolean {
        if (hum.isAvailable) hum.move(distance)
        return hum.isAvailable
    }

    /** The movement ended. It comes before the effect that says why. */
    fun glideEnd() = hum.stop()

    /** The loop closes: the most important moment, and the fullest effect. */
    fun loopClosed() = perform(HapticFeedbackConstants.CONFIRM)

    /** A text was picked with a tap. */
    fun pick() = perform(
        HapticFeedbackConstants.SEGMENT_TICK,
        HapticFeedbackConstants.CONTEXT_CLICK
    )

    /** A text was selected by holding it, as everywhere in Android. */
    fun hold() = perform(HapticFeedbackConstants.LONG_PRESS)

    /** The text selection grows or shrinks. Letters passed in a hurry are not all felt. */
    fun step() {
        val now = SystemClock.uptimeMillis()
        if (now - lastStep < STEP_GAP_MILLIS) return
        lastStep = now
        perform(HapticFeedbackConstants.TEXT_HANDLE_MOVE)
    }

    /** A list arrived at its start or at its end. */
    fun edge() = grain()

    /** A border or the whole selection was grabbed. */
    fun grab() = perform(
        HapticFeedbackConstants.DRAG_START,
        HapticFeedbackConstants.GESTURE_START
    )

    /** The selection hit the edge of the screen or its smallest size. */
    fun wall() = perform(
        HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE,
        HapticFeedbackConstants.CONTEXT_CLICK
    )

    /** The finger let go, or something was closed. */
    fun release() = perform(HapticFeedbackConstants.GESTURE_END)

    fun toggle(isOn: Boolean) = perform(
        if (isOn) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.TOGGLE_OFF,
        HapticFeedbackConstants.CONTEXT_CLICK
    )

    fun success() = perform(HapticFeedbackConstants.CONFIRM)

    fun failure() = perform(HapticFeedbackConstants.REJECT)

    /** @param fallback used before Android 14, where the richer effects do not exist. */
    private fun perform(effect: Int, fallback: Int = effect) {
        val isRich = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        view.performHapticFeedback(if (isRich) effect else fallback)
    }

    private companion object {
        const val STEP_GAP_MILLIS = 50L
    }
}

@Composable
internal fun rememberHaptics(): Haptics {
    val view = LocalView.current
    return remember(view) { Haptics(view) }
}
