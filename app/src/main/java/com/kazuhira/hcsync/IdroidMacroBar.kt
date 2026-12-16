package com.kazuhira.hcsync

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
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
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(context, R.color.idroid_border_dim) }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(context, R.color.idroid_text_main) }

    private var label = ""
    private var value = ""
    private var share = 0f

    fun set(label: String, grams: Double, share: Float) {
        this.label = label
        this.value = RationFormat.grams(grams)
        this.share = share.coerceIn(0f, 1f)
        contentDescription = "$label ${grams.roundToInt()} grams, ${(this.share * 100).roundToInt()} percent of calories"
        invalidate()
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
        canvas.drawRoundRect(left, cy - half, right, cy + half, half, half, trackPaint)
        val end = left + (right - left) * share.coerceIn(0f, 1f)
        if (end - left >= half * 2f) canvas.drawRoundRect(left, cy - half, end, cy + half, half, half, fillPaint)
    }
}
