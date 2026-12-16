package com.kazuhira.hcsync

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import kotlin.math.min
import kotlin.math.sin

/**
 * Viewfinder on the SCAN tab: four corner brackets framing the plate, with a caption underneath.
 * [lockIn] contracts the brackets onto the target; while [scanning] they breathe in and out.
 */
class IdroidReticleView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density

    private val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.idroid_text_main)
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        strokeCap = Paint.Cap.SQUARE
    }
    private val captionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.idroid_text_main)
        typeface = ResourcesCompat.getFont(context, R.font.rajdhani_semibold)
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, resources.displayMetrics)
    }

    var caption: String = "Fill the frame with the plate"
        set(value) {
            field = value
            contentDescription = value
            invalidate()
        }

    /** 1 = resting size; larger while locking in. */
    private var spread = 1f
    private var visibility01 = 1f
    private var lockAnimator: ValueAnimator? = null
    private var breathAnimator: ValueAnimator? = null
    private var breath = 0f

    init {
        contentDescription = caption
    }

    fun lockIn() {
        lockAnimator?.cancel()
        if (!ValueAnimator.areAnimatorsEnabled()) {
            spread = 1f; visibility01 = 1f; invalidate(); return
        }
        lockAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 620
            interpolator = DecelerateInterpolator(1.8f)
            addUpdateListener {
                val t = it.animatedValue as Float
                spread = 1.45f - 0.45f * t
                visibility01 = min(1f, t * 2.5f)
                invalidate()
            }
            start()
        }
    }

    var scanning = false
        set(value) {
            if (field == value) return
            field = value
            breathAnimator?.cancel()
            breathAnimator = null
            breath = 0f
            if (value && ValueAnimator.areAnimatorsEnabled()) {
                breathAnimator = ValueAnimator.ofFloat(0f, (2 * Math.PI).toFloat()).apply {
                    duration = 1300
                    repeatCount = ValueAnimator.INFINITE
                    addUpdateListener {
                        breath = sin(it.animatedValue as Float)
                        invalidate()
                    }
                    start()
                }
            }
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val baseW = min(w * 0.64f, 280f * density)
        val baseH = min(baseW * 0.74f, h * 0.62f)
        val s = spread * (1f - 0.035f * breath)
        val rw = baseW * s
        val rh = baseH * s
        val cx = w / 2f
        val cy = h * 0.46f
        val l = cx - rw / 2f
        val t = cy - rh / 2f
        val r = cx + rw / 2f
        val b = cy + rh / 2f
        val arm = 22f * density

        val alpha = (255 * visibility01).toInt()
        bracketPaint.alpha = alpha
        captionPaint.alpha = alpha
        canvas.drawLine(l, t, l + arm, t, bracketPaint); canvas.drawLine(l, t, l, t + arm, bracketPaint)
        canvas.drawLine(r, t, r - arm, t, bracketPaint); canvas.drawLine(r, t, r, t + arm, bracketPaint)
        canvas.drawLine(l, b, l + arm, b, bracketPaint); canvas.drawLine(l, b, l, b - arm, bracketPaint)
        canvas.drawLine(r, b, r - arm, b, bracketPaint); canvas.drawLine(r, b, r, b - arm, bracketPaint)

        canvas.drawText(caption, cx - baseW / 2f, cy + baseH / 2f + 22f * density, captionPaint)
    }

    override fun onDetachedFromWindow() {
        lockAnimator?.cancel()
        breathAnimator?.cancel()
        super.onDetachedFromWindow()
    }
}
