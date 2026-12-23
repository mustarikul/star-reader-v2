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
    fun <T> spatialFast() = spring<T>(dampingRatio = 0.58f, stiffness = 780f)
    fun <T> spatialDefault() = spring<T>(dampingRatio = 0.66f, stiffness = 420f)
    fun <T> spatialSlow() = spring<T>(dampingRatio = 0.74f, stiffness = 240f)
    fun <T> bouncy() = spring<T>(dampingRatio = 0.44f, stiffness = 520f)
    fun <T> effectsFast() = spring<T>(dampingRatio = 1f, stiffness = 1200f)
    fun <T> effectsDefault() = spring<T>(dampingRatio = 1f, stiffness = 420f)

    val dpSpatialFast = spring<Dp>(dampingRatio = 0.54f, stiffness = 640f)
    val intOffsetSpatial = spring<IntOffset>(dampingRatio = 0.68f, stiffness = 360f)
    val floatSpatial = spring<Float>(dampingRatio = 0.60f, stiffness = 420f)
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

    /** Crisp double-latch feel when saving a story: light click -> firm lock-in confirmation. */
    fun bookmarkAdd(view: View) {
        val first = if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_TICK
        else HapticFeedbackConstants.CLOCK_TICK
        val second = if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM
        else HapticFeedbackConstants.VIRTUAL_KEY
        view.performHapticFeedback(first)
        view.postDelayed({ view.performHapticFeedback(second) }, 55L)
    }

    /** Soft single release pulse when removing a bookmark — unmistakably distinct from adding. */
    fun bookmarkRemove(view: View) {
        val code = if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.TOGGLE_OFF
        else HapticFeedbackConstants.CLOCK_TICK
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

    fun refreshDone(view: View) {
        val code = if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.GESTURE_END
        else HapticFeedbackConstants.CLOCK_TICK
        view.performHapticFeedback(code)
    }
}
