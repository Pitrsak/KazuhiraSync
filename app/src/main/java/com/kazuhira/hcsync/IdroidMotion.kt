package com.kazuhira.hcsync

import android.animation.ValueAnimator
import android.view.View
import android.view.animation.DecelerateInterpolator

/**
 * The HUD's motion vocabulary, kept small and calm (nothing blinks):
 * - Panels are drawn in by a light edge sweeping down them ([IdroidProjectionFrame]).
 * - Smaller things that appear (an opened ration, a highlight, the reticle) fade in briefly.
 * Everything is skipped when system animations are off.
 */
object IdroidMotion {

    val enabled: Boolean get() = ValueAnimator.areAnimatorsEnabled()

    fun fadeIn(view: View, duration: Long = 160, delay: Long = 0) {
        view.animate().cancel()
        if (!enabled) {
            view.alpha = 1f
            return
        }
        view.alpha = 0f
        view.animate()
            .alpha(1f)
            .setStartDelay(delay)
            .setDuration(duration)
            .setInterpolator(DecelerateInterpolator())
            .withLayer()
            .start()
    }
}
