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
 * The iDroid's interference line: a soft bright band that keeps rolling up the projection from
 * bottom to top, with a thin core that buzzes (flickers and jitters sideways) as it travels.
 * Drawn above the HUD, faint enough to keep text readable, and off when animations are disabled.
 */
class IdroidRollLineView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val bandHeight = 90f * density
    private val bandPaint = Paint()
    private val corePaint = Paint().apply { color = Color.WHITE }
    private val random = Random(7)

    private var phase = 0f
    private var animator: ValueAnimator? = null

    init {
        isClickable = false
        isFocusable = false
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Faint glow that trails below the core as the line moves up
        bandPaint.shader = LinearGradient(
            0f, 0f, 0f, bandHeight,
            intArrayOf(Color.argb(0, 207, 243, 250), Color.argb(30, 207, 243, 250), Color.argb(10, 207, 243, 250), Color.argb(0, 207, 243, 250)),
            floatArrayOf(0f, 0.12f, 0.45f, 1f),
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
        if (animator != null || !ValueAnimator.areAnimatorsEnabled()) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 7000
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (animator == null) return
        val w = width.toFloat()
        val h = height.toFloat()
        // Travel from just below the bottom edge to just above the top, then pause off screen for a beat
        val travel = (phase / 0.8f).coerceAtMost(1f)
        if (phase > 0.8f) return
        val y = h + 8f * density - travel * (h + bandHeight + 16f * density)

        canvas.save()
        canvas.translate(0f, y)
        canvas.drawRect(0f, 0f, w, bandHeight, bandPaint)
        canvas.restore()

        // Buzzing core: flickers and splits into short offset segments, like a bad video line
        corePaint.alpha = 26 + random.nextInt(34)
        val jitter = (random.nextFloat() - 0.5f) * 6f * density
        val split = w * (0.25f + random.nextFloat() * 0.5f)
        val thickness = 1f * density + random.nextFloat() * density
        canvas.drawRect(0f, y, split, y + thickness, corePaint)
        canvas.drawRect(split + jitter, y + jitter * 0.3f, w, y + jitter * 0.3f + thickness, corePaint)
    }
}
