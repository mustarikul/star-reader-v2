package app.starreader.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset

/**
 * Material 3 Expressive motion language: crisp spatial springs (bounce allowed)
 * vs. calm effects springs (no overshoot on opacity or color).
 */
object ExpressiveMotion {
    fun <T> spatialFast() = spring<T>(dampingRatio = 0.62f, stiffness = 750f)
    fun <T> spatialDefault() = spring<T>(dampingRatio = 0.72f, stiffness = 420f)
    fun <T> spatialSlow() = spring<T>(dampingRatio = 0.78f, stiffness = 240f)
    fun <T> bouncy() = spring<T>(dampingRatio = 0.48f, stiffness = 480f)
    fun <T> effectsFast() = spring<T>(dampingRatio = 1f, stiffness = 1200f)
    fun <T> effectsDefault() = spring<T>(dampingRatio = 1f, stiffness = 450f)

    val dpSpatialFast = spring<Dp>(dampingRatio = 0.58f, stiffness = 620f)
    val intOffsetSpatial = spring<IntOffset>(dampingRatio = 0.76f, stiffness = 380f)
    val floatSpatial = spring<Float>(dampingRatio = 0.68f, stiffness = 420f)
    val floatEffects = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 600f)
}

/** API-aware tactile feedback palette aligned with M3 Expressive gestures. */
object ExpressiveHaptics {
    fun segmentTick(view: View) {
        val code = if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_TICK
        else HapticFeedbackConstants.CLOCK_TICK
        view.performHapticFeedback(code)
    }

    fun cardTap(view: View) {
        val code = if (Build.VERSION.SDK_INT >= 27) HapticFeedbackConstants.VIRTUAL_KEY
        else HapticFeedbackConstants.KEYBOARD_TAP
        view.performHapticFeedback(code)
    }

    fun toggle(view: View, on: Boolean) {
        val code = if (Build.VERSION.SDK_INT >= 34) {
            if (on) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.TOGGLE_OFF
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        view.performHapticFeedback(code)
    }

    fun confirm(view: View) {
        val code = if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM
        else HapticFeedbackConstants.VIRTUAL_KEY
        view.performHapticFeedback(code)
    }

    fun threshold(view: View) {
        val code = if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE
        else HapticFeedbackConstants.CLOCK_TICK
        view.performHapticFeedback(code)
    }
}
