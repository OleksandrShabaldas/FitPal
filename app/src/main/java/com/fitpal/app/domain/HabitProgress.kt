package com.fitpal.app.domain

import com.fitpal.app.domain.model.HabitMeasure
import com.fitpal.app.domain.model.MealTypes
import java.time.LocalDate

/**
 * How a habit is going, read only from what's logged (spec 21 — the user dropped the "Did you do it?" taps). One entry
 * per day since the habit started: true = on track, false = not, null = nothing to judge (not logged, or that meal
 * wasn't eaten). Pure and unit-tested.
 */
object HabitProgress {

    /** One logged item, enough for every measure. */
    data class Item(
        val date: LocalDate,
        val mealLogId: Long,
        val mealType: String,
        val name: String,
        val kcal: Float,
        /** Minute of the day it was eaten. */
        val minute: Int,
        val isDrink: Boolean
    )

    data class DayTotals(val date: LocalDate, val protein: Float, val fiber: Float)

    data class Summary(val days: List<Boolean?>, val onTrack: Int, val judged: Int) {
        val share: Float get() = if (judged == 0) 0f else onTrack.toFloat() / judged
    }

    fun days(
        measure: HabitMeasure,
        from: LocalDate,
        to: LocalDate,
        items: List<Item>,
        totals: List<DayTotals>,
        /** Calories counted toward a food limit per day ([DietaryTally.countedKcal]), for [HabitMeasure.LimitUnder]. */
        limitKcal: Map<LocalDate, Float> = emptyMap(),
        limitCap: Int? = null
    ): Summary {
        val byDay = items.groupBy { it.date }
        val totalsBy = totals.associateBy { it.date }
        val dates = generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.toList()
        val out = dates.map { d ->
            val day = byDay[d].orEmpty()
            val food = day.filter { it.mealType != MealTypes.WATER && !Drinks.isPlainWater(it.name) }
            if (food.isEmpty() && measure !is HabitMeasure.None) return@map null
            when (measure) {
                is HabitMeasure.MealUnder -> {
                    val meal = food.filter { it.mealType == measure.meal }
                    if (meal.isEmpty()) null else meal.sumOf { it.kcal.toDouble() } <= measure.kcal
                }
                is HabitMeasure.NoEatingAfter -> food.none { !it.isDrinkOnlyAllowed() && it.minute >= measure.minute }
                is HabitMeasure.SnacksAtMost -> food.filter { it.mealType == MealTypes.SNACK }.map { it.mealLogId }.distinct().size <= measure.count
                is HabitMeasure.FibreAtLeast -> (totalsBy[d]?.fiber ?: 0f) >= measure.grams
                is HabitMeasure.ProteinAtLeast -> (totalsBy[d]?.protein ?: 0f) >= measure.grams
                is HabitMeasure.WaterBefore -> {
                    val first = food.filter { it.mealType == measure.meal }.minOfOrNull { it.minute } ?: return@map null
                    day.any { (it.mealType == MealTypes.WATER || Drinks.isPlainWater(it.name)) && it.minute in (first - 30)..first }
                }
                is HabitMeasure.LimitUnder -> limitCap?.let { cap -> (limitKcal[d] ?: 0f) <= cap }
                HabitMeasure.None -> null
            }
        }
        return Summary(out, out.count { it == true }, out.count { it != null })
    }

    /** "7 of 9 dinners under 700 kcal" — the sheet's line under the bars; null when nothing's judged yet. */
    fun line(measure: HabitMeasure, s: Summary): String? {
        if (s.judged == 0) return null
        val clock = { m: Int -> ClockFormat.minuteOfDay(m) }
        return "${s.onTrack} of ${s.judged} " + when (measure) {
            is HabitMeasure.MealUnder -> "${plural(measure.meal)} under ${measure.kcal} kcal"
            is HabitMeasure.NoEatingAfter -> "days with nothing after ${clock(measure.minute)}"
            is HabitMeasure.SnacksAtMost -> "days with ${if (measure.count == 0) "no snacks" else "at most ${measure.count} snack${if (measure.count == 1) "" else "s"}"}"
            is HabitMeasure.FibreAtLeast -> "days with ${measure.grams} g of fibre"
            is HabitMeasure.ProteinAtLeast -> "days with ${measure.grams} g of protein"
            is HabitMeasure.WaterBefore -> "${plural(measure.meal)} with water first"
            is HabitMeasure.LimitUnder -> "days under the limit"
            HabitMeasure.None -> return null
        }
    }

    /** The sheet's section title: "Dinners since you started" / "Days since you started". */
    fun title(measure: HabitMeasure): String = when (measure) {
        is HabitMeasure.MealUnder -> "${plural(measure.meal).replaceFirstChar { it.uppercase() }} since you started"
        is HabitMeasure.WaterBefore -> "${plural(measure.meal).replaceFirstChar { it.uppercase() }} since you started"
        else -> "Days since you started"
    }

    /** Ready to ask "does it happen on its own now?": three weeks in and on track at least 70 % of judged days. */
    fun readyToGraduate(daysActive: Int, s: Summary, measure: HabitMeasure): Boolean =
        if (measure == HabitMeasure.None) daysActive >= 28 else daysActive >= 21 && s.judged >= 10 && s.share >= 0.7f

    private fun plural(meal: String) = when (meal) {
        MealTypes.BREAKFAST -> "breakfasts"; MealTypes.LUNCH -> "lunches"; MealTypes.DINNER -> "dinners"; MealTypes.SNACK -> "snacks"
        else -> "meals"
    }

    /** A plain zero-calorie drink late at night doesn't break "nothing after 21:00". */
    private fun Item.isDrinkOnlyAllowed(): Boolean = isDrink && kcal <= 15f
}
