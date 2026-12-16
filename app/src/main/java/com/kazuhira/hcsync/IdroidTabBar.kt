package com.kazuhira.hcsync

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.util.AttributeSet
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat

/**
 * The iDroid tab strip ("MISSIONS | MAP | MOTHER BASE"): every tab is the same rounded box with its
 * label centred. Idle tabs are hairline outlines; the active tab is filled white with dark text.
 * Switching tabs crossfades the fill from the old tab to the new one.
 */
class IdroidTabBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var tabs: List<String> = listOf("SCAN", "LOG", "CONFIG")
        set(value) {
            field = value
            invalidate()
        }

    /** The selected tab. Changing it moves the white fill over with a short crossfade. */
    var activeIndex = 0
        set(value) {
            if (field == value) return
            previousIndex = field
            field = value
            crossfade()
            contentDescription = "${tabs.getOrNull(value)?.lowercase()?.replaceFirstChar { it.titlecase() }} tab selected"
        }

    /** Invoked with the tapped tab index. */
    var onTabClick: ((Int) -> Unit)? = null

    /** 0 = fill still on [previousIndex], 1 = fill fully on [activeIndex]. */
    private var fillProgress = 1f
    private var previousIndex = -1
    private var fadeAnimator: ValueAnimator? = null
    private var pressedIndex = -1

    private val density = resources.displayMetrics.density
    private val radius = resources.getDimension(R.dimen.idroid_radius_control)
    private fun sp(value: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.idroid_border)
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.idroid_btn_primary_bg)
    }
    private val pressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.idroid_prompt_pressed)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = ResourcesCompat.getFont(context, R.font.rajdhani_bold)
        textSize = sp(13f)
        letterSpacing = 0.12f
        textAlign = Paint.Align.CENTER
    }
    private val idleText = ContextCompat.getColor(context, R.color.idroid_line)
    private val activeText = ContextCompat.getColor(context, R.color.idroid_ink)
    private val argb = ArgbEvaluator()
    private val fillFullAlpha = fillPaint.alpha
    private val box = RectF()

    init {
        isClickable = true
        isFocusable = true
        contentDescription = "Scan tab selected"
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            getDefaultSize(suggestedMinimumWidth, widthMeasureSpec),
            resolveSize((40f * density).toInt(), heightMeasureSpec)
        )
    }

    private fun tabLeft(i: Int): Float = width.toFloat() * i / tabs.size

    /** How much of the white fill tab [i] carries right now. */
    private fun fillOf(i: Int): Float = when (i) {
        activeIndex -> fillProgress
        previousIndex -> 1f - fillProgress
        else -> 0f
    }

    override fun onDraw(canvas: Canvas) {
        if (tabs.isEmpty() || width == 0) return
        val gap = 6f * density
        val inset = framePaint.strokeWidth / 2f
        val top = 2f * density + inset
        val bottom = height - 2f * density - inset

        tabs.forEachIndexed { i, label ->
            box.set(tabLeft(i) + gap / 2f, top, tabLeft(i + 1) - gap / 2f, bottom)
            val fill = fillOf(i)
            if (i == pressedIndex && fill < 1f) canvas.drawRoundRect(box, radius, radius, pressPaint)
            if (fill < 1f) canvas.drawRoundRect(box, radius, radius, framePaint)
            if (fill > 0f) {
                fillPaint.alpha = (fillFullAlpha * fill).toInt()
                canvas.drawRoundRect(box, radius, radius, fillPaint)
            }
            labelPaint.color = argb.evaluate(fill, idleText, activeText) as Int
            val fm = labelPaint.fontMetrics
            canvas.drawText(label, box.centerX(), box.centerY() - (fm.ascent + fm.descent) / 2f, labelPaint)
        }
    }

    private fun crossfade() {
        fadeAnimator?.cancel()
        fillProgress = 1f
        if (IdroidMotion.enabled && isLaidOut) {
            fillProgress = 0f
            fadeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 140
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    fillProgress = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
        invalidate()
    }

    private fun tabAt(x: Float): Int =
        tabs.indices.firstOrNull { x >= tabLeft(it) && x < tabLeft(it + 1) } ?: -1

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                pressedIndex = tabAt(event.x)
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                val index = tabAt(event.x)
                pressedIndex = -1
                invalidate()
                if (index in tabs.indices) {
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onTabClick?.invoke(index)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                pressedIndex = -1
                invalidate()
            }
        }
        return super.onTouchEvent(event)
    }

    // TalkBack: a double-tap moves to the next tab, so every tab is reachable without touch exploration
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.TabWidget"
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        if (action == AccessibilityNodeInfo.ACTION_CLICK) {
            onTabClick?.invoke((activeIndex + 1) % tabs.size)
            return true
        }
        return super.performAccessibilityAction(action, arguments)
    }

    override fun onDetachedFromWindow() {
        fadeAnimator?.cancel()
        super.onDetachedFromWindow()
    }
}
