package com.kazuhira.hcsync

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import kotlin.math.min

/**
 * Viewfinder on the SCAN tab: four corner brackets framing the plate, with a caption underneath.
 * [lockIn] fades the brackets in, like an iDroid marker appearing; they never move or scale.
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
            if (field == value) return
            field = value
            contentDescription = value
            invalidate()
        }

    init {
        contentDescription = caption
    }

    fun lockIn(delay: Long = 0) = IdroidMotion.fadeIn(this, duration = 220, delay = delay)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val rw = min(w * 0.64f, 280f * density)
        val rh = min(rw * 0.74f, h * 0.62f)
        val cx = w / 2f
        val cy = h * 0.46f
        val l = cx - rw / 2f
        val t = cy - rh / 2f
        val r = cx + rw / 2f
        val b = cy + rh / 2f
        val arm = 22f * density

        canvas.drawLine(l, t, l + arm, t, bracketPaint); canvas.drawLine(l, t, l, t + arm, bracketPaint)
        canvas.drawLine(r, t, r - arm, t, bracketPaint); canvas.drawLine(r, t, r, t + arm, bracketPaint)
        canvas.drawLine(l, b, l + arm, b, bracketPaint); canvas.drawLine(l, b, l, b - arm, bracketPaint)
        canvas.drawLine(r, b, r - arm, b, bracketPaint); canvas.drawLine(r, b, r, b - arm, bracketPaint)

        canvas.drawText(caption, l, b + 22f * density, captionPaint)
    }
}
