package com.kazuhira.hcsync

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.view.View
import kotlin.math.floor

/**
 * The iDroid's motion vocabulary, kept deliberately small:
 * - Highlights and tabs snap; nothing slides or eases into place.
 * - New content appears with a short digital flicker: hard on/off steps, no fades.
 * Everything is skipped when system animations are off.
 */
object IdroidMotion {

    val enabled: Boolean get() = ValueAnimator.areAnimatorsEnabled()

    /** On, dip, on, dip, on: the projection catching a new image. */
    private val FLICKER = floatArrayOf(0f, 1f, 0.25f, 1f, 0.6f, 1f)

    /** Holds each keyframe for a whole step, so the flicker reads as frames switching, not a fade. */
    private fun stepped(steps: Int) = TimeInterpolator { t -> if (t >= 1f) 1f else floor(t * steps) / (steps - 1) }

    /** Flickers [view] in. Restarting cancels a flicker already running on the same view. */
    fun flickerIn(view: View, duration: Long = 160, delay: Long = 0, values: FloatArray = FLICKER) {
        (view.getTag(R.id.idroid_flicker) as? Animator)?.cancel()
        if (!enabled) {
            view.alpha = 1f
            return
        }
        view.alpha = 0f
        val animator = ObjectAnimator.ofFloat(view, View.ALPHA, *values).apply {
            this.duration = duration
            startDelay = delay
            interpolator = stepped(values.size)
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    view.alpha = 1f
                    view.setTag(R.id.idroid_flicker, null)
                }
            })
        }
        view.setTag(R.id.idroid_flicker, animator)
        animator.start()
    }

    /** Longer power-on flicker for the whole HUD when the app opens. */
    fun powerOn(view: View) = flickerIn(
        view, duration = 300, delay = 60,
        values = floatArrayOf(0f, 0.8f, 0f, 1f, 0.3f, 1f, 0.7f, 1f)
    )
}
