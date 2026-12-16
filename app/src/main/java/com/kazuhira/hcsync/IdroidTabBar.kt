package com.kazuhira.hcsync

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.Bundle
import android.util.AttributeSet
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.PathInterpolator
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import kotlin.math.abs
import kotlin.math.max

/**
 * The iDroid tab strip ("MISSIONS | MAP | MOTHER BASE"): idle tabs are open-bottomed hairline
 * frames; the active tab is a raised solid white block with dark text. Switching tabs slides the
 * white block across to the new tab.
 */
class IdroidTabBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var tabs: List<String> = listOf("SCAN", "LOG", "CONFIG")
        set(value) {
            field = value
            position = activeIndex.toFloat()
            invalidate()
        }

    /** The raised tab. Changing it slides the white block over. */
    var activeIndex = 0
        set(value) {
            if (field == value) return
            field = value
            animateTo(value)
            contentDescription = "${tabs.getOrNull(value)?.lowercase()?.replaceFirstChar { it.titlecase() }} tab selected"
        }

    /** Invoked with the tapped tab index. */
    var onTabClick: ((Int) -> Unit)? = null

    /** Fractional index of the white block, animated between tabs. */
    private var position = 0f
    private var slideAnimator: ValueAnimator? = null

    private var pressedIndex = -1
    private var pressGlow = 0f
    private var pressAnimator: ValueAnimator? = null

    private val density = resources.displayMetrics.density
    private fun sp(value: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.idroid_border)
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val baselinePaint = Paint().apply {
        color = ContextCompat.getColor(context, R.color.idroid_border_dim)
        strokeWidth = 1f * density
    }
    private val blockPaint = Paint().apply {
        color = ContextCompat.getColor(context, R.color.idroid_btn_primary_bg)
    }
    private val pressPaint = Paint().apply {
        color = ContextCompat.getColor(context, R.color.idroid_prompt_pressed)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = ResourcesCompat.getFont(context, R.font.rajdhani_bold)
        textSize = sp(12.5f)
        letterSpacing = 0.14f
        textAlign = Paint.Align.CENTER
    }
    private val idleText = ContextCompat.getColor(context, R.color.idroid_line)
    private val activeText = ContextCompat.getColor(context, R.color.idroid_ink)
    private val argb = ArgbEvaluator()
    private val pressAlpha = pressPaint.alpha
    private val path = Path()

    init {
        isClickable = true
        isFocusable = true
        contentDescription = "Scan tab selected"
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            getDefaultSize(suggestedMinimumWidth, widthMeasureSpec),
            resolveSize((44f * density).toInt(), heightMeasureSpec)
        )
    }

    private fun tabLeft(i: Float): Float = width * i / tabs.size

    override fun onDraw(canvas: Canvas) {
        if (tabs.isEmpty() || width == 0) return
        val w = width.toFloat()
        val h = height.toFloat()
        val gap = 4f * density
        val bottom = h - 1f * density
        val idleTop = 12f * density
        val activeTop = 2f * density

        // How "raised" each tab is: 1 under the white block, fading out as it slides away
        fun lift(i: Int) = max(0f, 1f - abs(position - i))

        tabs.forEachIndexed { i, _ ->
            val left = tabLeft(i.toFloat()) + gap / 2f
            val right = tabLeft(i + 1f) - gap / 2f
            if (i == pressedIndex && pressGlow > 0f) {
                pressPaint.alpha = (pressAlpha * pressGlow).toInt()
                canvas.drawRect(left, idleTop, right, bottom, pressPaint)
            }
            // Open-bottomed frame for idle tabs, faded out under the block
            framePaint.alpha = (255 * 0.35f * (1f - lift(i))).toInt()
            path.reset()
            path.moveTo(left, bottom)
            path.lineTo(left, idleTop)
            path.lineTo(right, idleTop)
            path.lineTo(right, bottom)
            canvas.drawPath(path, framePaint)
        }

        // The white block, sliding between tabs; it rises a little as it settles
        val settle = 1f - abs(position - Math.round(position)) * 2f
        val blockTop = idleTop + (activeTop - idleTop) * settle.coerceIn(0f, 1f)
        val blockLeft = tabLeft(position) + gap / 2f
        val blockRight = tabLeft(position + 1f) - gap / 2f
        canvas.drawRect(blockLeft, blockTop, blockRight, bottom, blockPaint)

        tabs.forEachIndexed { i, label ->
            val f = lift(i)
            labelPaint.color = argb.evaluate(f, idleText, activeText) as Int
            val top = idleTop + (activeTop - idleTop) * f
            val cx = (tabLeft(i.toFloat()) + tabLeft(i + 1f)) / 2f
            canvas.drawText(label, cx, (top + bottom) / 2f + labelPaint.textSize * 0.36f, labelPaint)
        }

        canvas.drawLine(0f, h - 0.5f * density, w, h - 0.5f * density, baselinePaint)
    }

    private fun animateTo(index: Int) {
        slideAnimator?.cancel()
        if (!ValueAnimator.areAnimatorsEnabled() || !isLaidOut) {
            position = index.toFloat()
            invalidate()
            return
        }
        slideAnimator = ValueAnimator.ofFloat(position, index.toFloat()).apply {
            duration = 280
            interpolator = PathInterpolator(0.2f, 0.8f, 0.2f, 1f)
            addUpdateListener {
                position = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun tabAt(x: Float): Int =
        tabs.indices.firstOrNull { x >= tabLeft(it.toFloat()) && x < tabLeft(it + 1f) } ?: -1

    private fun releaseGlow() {
        pressAnimator?.cancel()
        pressAnimator = ValueAnimator.ofFloat(pressGlow, 0f).apply {
            duration = 220
            addUpdateListener {
                pressGlow = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                pressAnimator?.cancel()
                pressedIndex = tabAt(event.x)
                pressGlow = if (pressedIndex == activeIndex) 0f else 1f
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                val index = tabAt(event.x)
                releaseGlow()
                if (index in tabs.indices) {
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onTabClick?.invoke(index)
                }
            }
            MotionEvent.ACTION_CANCEL -> releaseGlow()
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
        slideAnimator?.cancel()
        pressAnimator?.cancel()
        super.onDetachedFromWindow()
    }
}
