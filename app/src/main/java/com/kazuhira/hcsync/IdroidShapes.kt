package com.kazuhira.hcsync

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import androidx.annotation.ColorRes
import androidx.core.content.ContextCompat

/** Prompt bar button backgrounds, built in code because their outer corners follow the screen. */
object IdroidShapes {

    enum class Kind { PRIMARY, NORMAL, ALERT }

    /**
     * @param radii corner radii in px as top-left, top-right, bottom-right, bottom-left.
     */
    fun prompt(context: Context, kind: Kind, radii: FloatArray): StateListDrawable {
        val corners = floatArrayOf(radii[0], radii[0], radii[1], radii[1], radii[2], radii[2], radii[3], radii[3])
        val stroke = (1f * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
        fun shape(@ColorRes fill: Int, @ColorRes line: Int?) = GradientDrawable().apply {
            cornerRadii = corners
            setColor(ContextCompat.getColor(context, fill))
            if (line != null) setStroke(stroke, ContextCompat.getColor(context, line))
        }
        return StateListDrawable().apply {
            setEnterFadeDuration(90)
            setExitFadeDuration(140)
            when (kind) {
                Kind.PRIMARY -> {
                    addState(intArrayOf(-android.R.attr.state_enabled), shape(R.color.idroid_prompt_pressed, null))
                    addState(intArrayOf(android.R.attr.state_pressed), shape(R.color.idroid_cyan, null))
                    addState(intArrayOf(), shape(R.color.idroid_btn_primary_bg, null))
                }
                Kind.NORMAL -> {
                    addState(intArrayOf(android.R.attr.state_pressed), shape(R.color.idroid_prompt_pressed, R.color.idroid_border_glow))
                    addState(intArrayOf(), shape(R.color.idroid_prompt_bg, R.color.idroid_border))
                }
                Kind.ALERT -> {
                    addState(intArrayOf(android.R.attr.state_pressed), shape(R.color.idroid_warn_bg, R.color.idroid_warn))
                    addState(intArrayOf(), shape(R.color.idroid_prompt_bg, R.color.idroid_warn))
                }
            }
        }
    }
}
