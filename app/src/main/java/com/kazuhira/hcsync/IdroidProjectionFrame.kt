package com.kazuhira.hcsync

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.AttributeSet
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import androidx.core.content.ContextCompat

/**
 * Projection sweep: [project] draws the frame's content in from top to bottom behind a soft
 * light edge, like the iDroid projector painting a new image. Only clips while sweeping, so the
 * gyroscope tilt is never cut off. Off when system animations are disabled.
 */
class IdroidProjectionFrame @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val edgeColor = ContextCompat.getColor(context, R.color.idroid_cyan_bright)
    private val edgePaint = Paint()
    private val glowPaint = Paint()
    private val glowHeight = 14f * density

    /** 0 = nothing drawn yet, 1 = fully drawn (and not sweeping). */
    private var progress = 1f
    private var animator: ValueAnimator? = null

    init {
        setWillNotDraw(false)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Edge fades out towards the sides, like a projector beam
        edgePaint.shader = LinearGradient(
            0f, 0f, w.toFloat(), 0f,
            intArrayOf(Color.TRANSPARENT, edgeColor, edgeColor, Color.TRANSPARENT),
            floatArrayOf(0f, 0.15f, 0.85f, 1f),
            Shader.TileMode.CLAMP
        )
        glowPaint.shader = LinearGradient(
            0f, 0f, 0f, glowHeight,
            Color.TRANSPARENT, Color.argb(70, Color.red(edgeColor), Color.green(edgeColor), Color.blue(edgeColor)),
            Shader.TileMode.CLAMP
        )
    }

    fun project(duration: Long = 260) {
        animator?.cancel()
        if (!IdroidMotion.enabled) {
            progress = 1f
            invalidate()
            return
        }
        progress = 0f
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            this.duration = duration
            interpolator = PathInterpolator(0.2f, 0.7f, 0.2f, 1f)
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (progress >= 1f) {
            super.dispatchDraw(canvas)
            return
        }
        val w = width.toFloat()
        val y = height * progress
        canvas.save()
        canvas.clipRect(0f, 0f, w, y)
        super.dispatchDraw(canvas)
        canvas.restore()

        // Soft glow just above the edge, then the bright edge itself; both fade out as it lands
        val fade = ((1f - progress) / 0.25f).coerceIn(0f, 1f)
        glowPaint.alpha = (255 * fade).toInt()
        edgePaint.alpha = (230 * fade).toInt()
        canvas.save()
        canvas.translate(0f, y - glowHeight)
        canvas.drawRect(0f, 0f, w, glowHeight, glowPaint)
        canvas.restore()
        canvas.drawRect(0f, y - density, w, y + density, edgePaint)
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        progress = 1f
        super.onDetachedFromWindow()
    }
}
