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
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat

/**
 * The iDroid tab strip ("MISSIONS | MAP | MOTHER BASE"): idle tabs are open-bottomed hairline
 * frames; the active tab is a raised solid white block with dark text. Switching tabs snaps the
 * block to the new tab, where it flickers on.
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

    /** The raised tab. Changing it snaps the white block over and flickers it on. */
    var activeIndex = 0
        set(value) {
            if (field == value) return
            field = value
            flickerBlock()
            contentDescription = "${tabs.getOrNull(value)?.lowercase()?.replaceFirstChar { it.titlecase() }} tab selected"
        }

    /** Invoked with the tapped tab index. */
    var onTabClick: ((Int) -> Unit)? = null

    /** Opacity of the white block while it flickers on; 1 at rest. */
    private var blockAlpha = 1f
    private var flickerAnimator: ValueAnimator? = null
    private var pressedIndex = -1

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
    private val blockFullAlpha = blockPaint.alpha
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

    private fun tabLeft(i: Int): Float = width.toFloat() * i / tabs.size

    override fun onDraw(canvas: Canvas) {
        if (tabs.isEmpty() || width == 0) return
        val w = width.toFloat()
        val h = height.toFloat()
        val gap = 4f * density
        val bottom = h - 1f * density
        val idleTop = 12f * density
        val activeTop = 2f * density

        tabs.forEachIndexed { i, label ->
            val left = tabLeft(i) + gap / 2f
            val right = tabLeft(i + 1) - gap / 2f
            val active = i == activeIndex
            if (active) {
                blockPaint.alpha = (blockFullAlpha * blockAlpha).toInt()
                canvas.drawRect(left, activeTop, right, bottom, blockPaint)
            } else {
                if (i == pressedIndex) canvas.drawRect(left, idleTop, right, bottom, pressPaint)
                // Open-bottomed frame
                path.reset()
                path.moveTo(left, bottom)
                path.lineTo(left, idleTop)
                path.lineTo(right, idleTop)
                path.lineTo(right, bottom)
                canvas.drawPath(path, framePaint)
            }
            labelPaint.color = if (active) argb.evaluate(blockAlpha, idleText, activeText) as Int else idleText
            val top = if (active) activeTop else idleTop
            canvas.drawText(label, (left + right) / 2f, (top + bottom) / 2f + labelPaint.textSize * 0.36f, labelPaint)
        }

        canvas.drawLine(0f, h - 0.5f * density, w, h - 0.5f * density, baselinePaint)
    }

    private fun flickerBlock() {
        flickerAnimator?.cancel()
        blockAlpha = 1f
        if (IdroidMotion.enabled && isLaidOut) {
            val frames = floatArrayOf(0f, 1f, 0.3f, 1f)
            flickerAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 120
                addUpdateListener {
                    val step = ((it.animatedValue as Float) * frames.size).toInt().coerceAtMost(frames.size - 1)
                    blockAlpha = frames[step]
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
        flickerAnimator?.cancel()
        super.onDetachedFromWindow()
    }
}
