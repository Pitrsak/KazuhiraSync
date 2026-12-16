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
import kotlin.math.roundToInt

/**
 * One macro line in an opened ration: label | bar | grams.
 * The bar is the macro's share of the ration's calories (protein and carbs 4 kcal/g, fat 9 kcal/g).
 */
class IdroidMacroBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = ResourcesCompat.getFont(context, R.font.rajdhani_medium)
        textSize = sp(12f)
        color = ContextCompat.getColor(context, R.color.idroid_line)
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = ResourcesCompat.getFont(context, R.font.share_tech_mono)
        textSize = sp(12f)
        color = ContextCompat.getColor(context, R.color.idroid_text_main)
        textAlign = Paint.Align.RIGHT
    }
    private val trackPaint = Paint().apply { color = ContextCompat.getColor(context, R.color.idroid_border_dim) }
    private val fillPaint = Paint().apply { color = ContextCompat.getColor(context, R.color.idroid_text_main) }

    private var label = ""
    private var value = ""
    private var share = 0f
    private var shown = 0f
    private var animator: ValueAnimator? = null

    fun set(label: String, grams: Double, share: Float, animate: Boolean) {
        this.label = label
        this.value = RationFormat.grams(grams)
        this.share = share.coerceIn(0f, 1f)
        val percent = (this.share * 100).roundToInt()
        contentDescription = "$label ${grams.roundToInt()} grams, $percent percent of calories"
        animator?.cancel()
        if (animate && ValueAnimator.areAnimatorsEnabled()) {
            animator = ValueAnimator.ofFloat(0f, this.share).apply {
                duration = 420
                startDelay = 80
                interpolator = DecelerateInterpolator(1.4f)
                addUpdateListener { shown = it.animatedValue as Float; invalidate() }
                start()
            }
        } else {
            shown = this.share
            invalidate()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            getDefaultSize(suggestedMinimumWidth, widthMeasureSpec),
            resolveSize((20f * density).toInt(), heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val cy = height / 2f
        val baseline = cy + labelPaint.textSize * 0.36f
        canvas.drawText(label, 0f, baseline, labelPaint)
        canvas.drawText(value, w, baseline, valuePaint)
        val left = 58f * density
        val right = w - 46f * density
        if (right <= left) return
        val half = 2f * density
        canvas.drawRect(left, cy - half, right, cy + half, trackPaint)
        canvas.drawRect(left, cy - half, left + (right - left) * shown, cy + half, fillPaint)
    }

    override fun onDetachedFromWindow() {
        animator?.end()
        super.onDetachedFromWindow()
    }
}
