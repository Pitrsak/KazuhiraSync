package com.kazuhira.hcsync

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.BaseAdapter
import android.widget.TextView
import androidx.core.content.ContextCompat
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

sealed class LogRow {
    data class Header(val date: LocalDate, val totalKcal: Double) : LogRow()
    data class Meal(val record: LocalMealRecord) : LogRow()
}

/**
 * Ration log grouped by day, newest first. The selected ration shows as the white iDroid bar with
 * its detail (macro calorie shares, Kaz's notes, Health Connect state) opened underneath.
 */
class RationLogAdapter(private val context: Context) : BaseAdapter() {

    private var rows: List<LogRow> = emptyList()

    /** Id of a ration that was just logged or amended; its row slides in once on the next bind. */
    var highlightId: String? = null

    /** The opened ration, or null. */
    var selectedId: String? = null
        private set

    /** Set when the selection changes, so only a freshly opened detail animates. */
    private var animateDetailFor: String? = null

    fun submit(meals: List<LocalMealRecord>) {
        val zone = ZoneId.systemDefault()
        rows = meals
            .groupBy { it.instant.atZone(zone).toLocalDate() }
            .flatMap { (date, dayMeals) ->
                listOf<LogRow>(LogRow.Header(date, dayMeals.sumOf { it.calories })) + dayMeals.map { LogRow.Meal(it) }
            }
        if (selectedId != null && meals.none { it.id == selectedId }) selectedId = null
        notifyDataSetChanged()
    }

    fun select(id: String?) {
        if (selectedId == id) return
        selectedId = id
        animateDetailFor = id
        notifyDataSetChanged()
    }

    fun selectedRecord(): LocalMealRecord? =
        rows.firstNotNullOfOrNull { (it as? LogRow.Meal)?.record?.takeIf { r -> r.id == selectedId } }

    fun positionOf(id: String): Int = rows.indexOfFirst { it is LogRow.Meal && it.record.id == id }

    val mealCount: Int get() = rows.count { it is LogRow.Meal }

    override fun getCount(): Int = rows.size
    override fun getItem(position: Int): LogRow = rows[position]
    override fun getItemId(position: Int): Long = position.toLong()
    override fun getViewTypeCount(): Int = 2
    override fun getItemViewType(position: Int): Int = if (rows[position] is LogRow.Header) 0 else 1
    override fun areAllItemsEnabled(): Boolean = false
    override fun isEnabled(position: Int): Boolean = rows[position] is LogRow.Meal

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
        when (val row = rows[position]) {
            is LogRow.Header -> bindHeader(row, convertView ?: inflate(R.layout.item_log_header, parent))
            is LogRow.Meal -> bindMeal(row.record, convertView ?: inflate(R.layout.item_meal, parent))
        }

    private fun inflate(layout: Int, parent: ViewGroup): View =
        LayoutInflater.from(context).inflate(layout, parent, false)

    private fun bindHeader(row: LogRow.Header, view: View): View {
        view.findViewById<TextView>(R.id.tvDayLabel).text = RationFormat.dayLabel(row.date)
        view.findViewById<TextView>(R.id.tvDayTotal).text = "${RationFormat.kcal(row.totalKcal)} kcal"
        return view
    }

    private fun bindMeal(item: LocalMealRecord, view: View): View {
        val density = context.resources.displayMetrics.density
        // Recycled rows may still be mid-animation from a previous ration
        view.animate().cancel()
        view.alpha = 1f
        view.translationX = 0f
        if (item.id == highlightId) {
            highlightId = null
            if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                view.alpha = 0f
                view.translationX = -16f * density
                view.animate()
                    .alpha(1f)
                    .translationX(0f)
                    .setStartDelay(120)
                    .setDuration(340)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
            }
        }

        val selected = item.id == selectedId
        val pending = !item.syncedToHealthConnect && item.hcLinked
        // rowMain and its text mirror the item state, so the white bar follows activation and press
        view.isActivated = selected

        view.findViewById<TextView>(R.id.tvMealTitle).text = item.mealName
        view.findViewById<TextView>(R.id.tvMealCalories).text = RationFormat.kcal(item.calories)

        val time = item.instant.atZone(ZoneId.systemDefault())
        view.findViewById<TextView>(R.id.tvMealTime).apply {
            text = RationFormat.clock(context, time)
            layoutParams.width = RationFormat.timeColumnWidthPx(context)
        }
        val mealType = HealthConnectSync.mealTypeLabel(HealthConnectSync.resolveMealType(item))
            .lowercase(Locale.ENGLISH).replaceFirstChar { it.titlecase(Locale.ENGLISH) }
        view.findViewById<TextView>(R.id.tvMealType).apply {
            // The only coloured state in the list: a ration that still has to reach Health Connect
            if (pending && !selected) {
                text = "$mealType, not in Health Connect yet"
                setTextColor(ContextCompat.getColor(context, R.color.idroid_warn))
            } else {
                text = mealType
                setTextColor(ContextCompat.getColorStateList(context, R.color.idroid_row_text_sub))
            }
        }
        view.contentDescription = buildString {
            append("${item.mealName}, $mealType at ${RationFormat.clock(context, time)}, ${RationFormat.kcal(item.calories)} kcal")
            if (pending) append(", not in Health Connect yet")
            if (selected) append(", selected")
        }

        val detail = view.findViewById<View>(R.id.layoutDetail)
        if (!selected) {
            detail.visibility = View.GONE
            return view
        }
        detail.visibility = View.VISIBLE
        detail.setPaddingRelative(
            RationFormat.timeColumnWidthPx(context) + (20 * density).toInt(),
            detail.paddingTop, detail.paddingEnd, detail.paddingBottom
        )
        val opening = animateDetailFor == item.id
        animateDetailFor = null

        val proteinKcal = item.proteinG * 4
        val carbKcal = item.carbG * 4
        val fatKcal = item.fatG * 9
        val energy = (proteinKcal + carbKcal + fatKcal).takeIf { it > 0 } ?: 1.0
        view.findViewById<IdroidMacroBar>(R.id.barProtein).set("Protein", item.proteinG, (proteinKcal / energy).toFloat(), opening)
        view.findViewById<IdroidMacroBar>(R.id.barCarbs).set("Carbs", item.carbG, (carbKcal / energy).toFloat(), opening)
        view.findViewById<IdroidMacroBar>(R.id.barFat).set("Fat", item.fatG, (fatKcal / energy).toFloat(), opening)

        view.findViewById<TextView>(R.id.tvDetailNotes).apply {
            text = item.notes
            visibility = if (item.notes.isBlank()) View.GONE else View.VISIBLE
        }
        view.findViewById<TextView>(R.id.tvDetailSync).apply {
            text = when {
                pending -> "Not in Health Connect yet"
                !item.hcLinked -> "In Health Connect. Logged before v2.2, so edits here stay in this app."
                else -> "In Health Connect"
            }
            setTextColor(ContextCompat.getColor(context, if (pending) R.color.idroid_warn else R.color.idroid_line))
        }

        detail.animate().cancel()
        detail.alpha = 1f
        detail.translationY = 0f
        if (opening && android.animation.ValueAnimator.areAnimatorsEnabled()) {
            detail.alpha = 0f
            detail.translationY = -6f * density
            detail.animate().alpha(1f).translationY(0f).setDuration(240)
                .setInterpolator(DecelerateInterpolator()).start()
        }
        return view
    }
}
