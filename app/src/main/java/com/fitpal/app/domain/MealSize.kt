package com.fitpal.app.domain

import com.fitpal.app.domain.model.MealTypes
import kotlin.math.roundToInt

/**
 * How big one planned meal should be, and when a meal counts as too big (spec 22, bug 6). The planner and the coach
 * use the SAME "too big" rule, so FitPal can't plan a meal its own coach would then flag. Pure and unit-tested.
 */
object MealSize {
    /** A meal at or above this share of the day's base target is a big one… */
    const val BIG_SHARE = 0.6f
    /** …or from this share when it's also well above their usual meal. */
    const val BIG_SHARE_IF_UNUSUAL = 0.4f
    const val BIG_VS_TYPICAL = 1.5f

    private val SHARE = mapOf(MealTypes.BREAKFAST to 0.25f, MealTypes.LUNCH to 0.35f, MealTypes.DINNER to 0.30f, MealTypes.SNACK to 0.10f)

    fun tooBig(kcal: Float, base: Int, typical: Float): Boolean {
        if (base <= 0) return false
        val share = kcal / base
        return share >= BIG_SHARE || (share >= BIG_SHARE_IF_UNUSUAL && typical > 0f && kcal >= typical * BIG_VS_TYPICAL)
    }

    /**
     * Kcal for [type]: its share of what's [left], split with the meals still to come ([done] = already logged, or not
     * eaten that day). Rounded to 10, never into "too big" territory, never under 100.
     */
    fun suggest(type: String, left: Int, base: Int, typical: Float, done: Set<String>): Int {
        val order = MealTypes.ALL.filter { it != MealTypes.SNACK }
        val from = order.indexOf(type)
        val coming = SHARE.filterKeys { t -> t == type || (t !in done && (t == MealTypes.SNACK || order.indexOf(t) >= from)) }
        var kcal = left * (SHARE[type] ?: 0.3f) / coming.values.sum()
        if (type == MealTypes.SNACK) kcal = minOf(kcal, base * 0.15f)
        if (base > 0) kcal = minOf(kcal, base * 0.5f)
        if (tooBig(kcal, base, typical)) kcal = typical * BIG_VS_TYPICAL * 0.95f
        return ((kcal / 10f).roundToInt() * 10).coerceAtLeast(100)
    }
}
