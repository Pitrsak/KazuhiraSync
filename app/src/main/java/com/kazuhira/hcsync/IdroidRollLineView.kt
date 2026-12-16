package com.kazuhira.hcsync

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.random.Random

/**
 * The iDroid's interference line: a faint bright band that keeps rolling up the projection from
 * bottom to top, its thin core buzzing (flickering and tearing sideways) as it travels.
 *
 * The view is only the strip itself; it moves with translationY, so the travel costs no redraw.
 * Only the strip repaints, a few times per second, for the buzz. Drawn above the HUD, faint enough
 * to keep text readable, and off when animations are disabled.
 */
class IdroidRollLineView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val bandPaint = Paint()
    private val corePaint = Paint().apply { color = Color.WHITE }
    private val random = Random(7)

    private var animator: ValueAnimator? = null
    private var coreAlpha = 40
    private var tearX = 0f
    private var tearOffset = 0f
    private var lastBuzz = 0L

    init {
        isClickable = false
        isFocusable = false
        visibility = INVISIBLE
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Core near the top, glow trailing below it as the line moves up
        bandPaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(Color.argb(0, 207, 243, 250), Color.argb(26, 207, 243, 250), Color.argb(8, 207, 243, 250), Color.argb(0, 207, 243, 250)),
            floatArrayOf(0f, 0.15f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        start()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) animator?.resume() else animator?.pause()
    }

    private fun start() {
        if (animator != null || !IdroidMotion.enabled) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 9000
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { onFrame(it.animatedValue as Float) }
            start()
        }
    }

    private fun onFrame(phase: Float) {
        val parentHeight = (parent as? View)?.height ?: return
        // Rolls up over the first 75% of the cycle, then stays off screen for a beat
        if (phase > 0.75f || parentHeight == 0) {
            if (visibility != INVISIBLE) visibility = INVISIBLE
            return
        }
        if (visibility != VISIBLE) visibility = VISIBLE
        val travel = phase / 0.75f
        translationY = parentHeight - travel * (parentHeight + height)

        // Buzz at ~12 Hz rather than every frame: reads as video noise, and keeps redraws rare
        val now = System.currentTimeMillis()
        if (now - lastBuzz > 80) {
            lastBuzz = now
            coreAlpha = 22 + random.nextInt(36)
            tearX = width * (0.2f + random.nextFloat() * 0.6f)
            tearOffset = (random.nextFloat() - 0.5f) * 5f * density
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        canvas.drawRect(0f, 0f, w, height.toFloat(), bandPaint)
        val coreY = height * 0.15f
        val thickness = 1.2f * density
        corePaint.alpha = coreAlpha
        canvas.drawRect(0f, coreY, tearX, coreY + thickness, corePaint)
        canvas.drawRect(tearX + tearOffset, coreY + tearOffset * 0.3f, w, coreY + tearOffset * 0.3f + thickness, corePaint)
    }
}
