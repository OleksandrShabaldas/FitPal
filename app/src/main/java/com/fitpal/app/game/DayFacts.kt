package com.fitpal.app.game

import com.fitpal.app.data.local.MealJson
import com.fitpal.app.data.local.dao.LandItemRow
import com.fitpal.app.domain.Caffeine
import com.fitpal.app.domain.Drinks
import com.fitpal.app.domain.FoodGroups
import com.fitpal.app.domain.GoalAdherence
import com.fitpal.app.domain.model.FitnessGoal
import com.fitpal.app.domain.model.MealContext
import com.fitpal.app.domain.model.MealTypes
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * What FitLand gets to know about one day (docs/redesign/game/spec.md). The short names are the ones the page's
 * rules and tasks read (`assets/fitland/rules.js`, `tasks.js`); keep the three in step. Everything here comes from
 * the log, so nothing in the game is ever taken on trust. Pure, so it's unit-tested.
 */
object DayFacts {

    /** How a day went against its budget (base target plus that day's activity). */
    data class Verdict(val good: Boolean, val over: Int, val low: Boolean, val short: Int)

    /** Less than this logged, and the day counts as not logged: a lone coffee says nothing about how it went. */
    const val LOGGED_MIN_KCAL = 200f

    /** [base] = the target before the day's activity, [budget] = with it. Eating the steps back is allowed, never asked for. */
    fun verdict(goal: FitnessGoal, kcal: Float, base: Int, budget: Int, bmr: Float): Verdict {
        // Nobody has told FitPal a weight yet: there is no goal to miss, so every logged day counts.
        if (budget <= 0) return Verdict(good = kcal > 0f, over = 0, low = false, short = 0)
        val eaten = kcal.roundToInt()
        val range = GoalAdherence.range(goal, base, budget, bmr)
        val from = range.start.roundToInt()
        val to = range.endInclusive.roundToInt()
        return Verdict(good = eaten in from..to, over = (eaten - to).coerceAtLeast(0), low = eaten < from, short = (from - eaten).coerceAtLeast(0))
    }

    /** Everything about a day that isn't in its food items. */
    data class Around(
        val date: String,
        val base: Int,
        val budget: Int,
        val bmr: Float,
        val goal: FitnessGoal,
        val proteinTarget: Int,
        val fiberTarget: Int,
        val waterTarget: Int,
        val steps: Int,
        val stepGoal: Int,
        val hours: List<Long>?,
        val wake: Int,
        val bed: Int,
        /** true = kept, false = broken, null = no fasting or nothing to judge. */
        val fastKept: Boolean?,
        /** Food limits passed that day, as the trouble they bring ("wisp", "slick", "fizz"). */
        val limitsPassed: List<String>,
        val workouts: List<Workout>,
        val flags: Map<String, Boolean>
    )

    data class Workout(val name: String, val minutes: Int, val kcal: Int)

    fun toJson(rows: List<LandItemRow>, a: Around, zone: ZoneId = ZoneId.systemDefault()): JSONObject {
        val kcal = rows.sumOf { it.item.calories.toDouble() }.toFloat()
        val logged = kcal >= LOGGED_MIN_KCAL && rows.any { it.mealType != MealTypes.WATER && !Drinks.isPlainWater(it.item.name) }
        val v = verdict(a.goal, kcal, a.base, a.budget, a.bmr)
        var grain = 0.0
        var plants = 0.0
        val items = JSONArray()
        val water = JSONArray()
        rows.forEach { r ->
            val item = r.item
            val minute = Instant.ofEpochMilli(r.timestamp).atZone(zone).let { it.hour * 60 + it.minute }
            if (item.drinkWaterMl > 0f) {
                water.put(JSONObject().put("t", minute).put("ml", item.drinkWaterMl.roundToInt()).put("pure", Drinks.isPlainWater(item.name)))
            }
            if (r.mealType == MealTypes.WATER) return@forEach
            val parts = MealJson.decodeIngredients(item.ingredientsJson)
            val ing = JSONArray()
            if (parts.isEmpty()) {
                val g = FoodGroups.of(item.name)
                if (g == FoodGroups.GRAIN) grain += item.grams * FoodGroups.grainShare(item.name)
                if (g == FoodGroups.VEG || g == FoodGroups.FRUIT) plants += item.grams
            } else {
                // A portion rescaled by hand keeps its ingredients in step, but older rows may not: scale to be sure.
                val total = parts.sumOf { it.grams.toDouble() }
                val scale = if (total > 0) item.grams / total else 1.0
                parts.forEach { p ->
                    val g = FoodGroups.of(p.name, p.group)
                    val w = p.grams * scale
                    if (g == FoodGroups.GRAIN) grain += w * FoodGroups.grainShare(p.name)
                    if (g == FoodGroups.VEG || g == FoodGroups.FRUIT) plants += w
                    ing.put(JSONObject().put("n", p.name).put("g", g).put("w", w.roundToInt()))
                }
            }
            items.put(
                JSONObject()
                    .put("m", r.item.mealLogId).put("t", minute).put("y", r.mealType).put("n", item.name)
                    .put("k", item.calories.roundToInt()).put("p", tenth(item.protein)).put("dr", item.isDrink)
                    .put("caf", (item.caffeineMg ?: Caffeine.estimateMg(item.name, item.grams) ?: 0f).roundToInt())
                    .put("tg", JSONArray(MealContext.parse(r.context).map(MealContext::nameOf)))
                    .put("fl", JSONArray(MealContext.parse(r.feelings).toList()))
                    .put("ph", item.photoPath != null)
                    // The time is the moment it was logged, or the photo's own: not typed in afterwards.
                    .put("now", r.timeSource != com.fitpal.app.domain.model.TimeSource.MANUAL.dbValue)
                    .put("ck", r.plannedMealId != null).put("g", FoodGroups.of(item.name)).put("ing", ing)
            )
        }
        val slips = JSONArray()
        // A few kcal over is a wild tile, not a visitor: trouble starts at more than 5% over.
        if (logged && v.over > 0 && kcal > a.budget * 1.05f) slips.put(JSONArray().put("bulk").put(v.over))
        if (logged) a.limitsPassed.forEach { slips.put(JSONArray().put(it).put(0)) }
        if (logged && a.fastKept == false) slips.put(JSONArray().put("moth").put(0))
        return JSONObject()
            .put("d", a.date).put("logged", logged).put("kcal", kcal.roundToInt()).put("goal", if (a.budget > 0) a.budget else kcal.roundToInt()).put("base", if (a.budget > 0) a.base else kcal.roundToInt())
            .put("good", logged && v.good).put("over", if (logged) v.over else 0).put("low", logged && v.low).put("short", if (logged) v.short else 0)
            .put("p", rows.sumOf { it.item.protein.toDouble() }.roundToInt()).put("pT", a.proteinTarget)
            .put("fib", rows.sumOf { it.item.fiber.toDouble() }.roundToInt()).put("fibT", a.fiberTarget)
            .put("grain", grain.roundToInt()).put("plants", plants.roundToInt())
            .put("drink", rows.sumOf { it.item.drinkWaterMl.toDouble() }.roundToInt())
            .put("wet", rows.sumOf { it.item.waterMl.toDouble() }.roundToInt()).put("waterT", a.waterTarget)
            .put("steps", a.steps).put("stepG", a.stepGoal).put("hours", a.hours?.let { JSONArray(it) } ?: JSONObject.NULL)
            .put("wake", a.wake).put("bed", a.bed)
            .put("fast", when (a.fastKept) { true -> 1; false -> 0; null -> JSONObject.NULL })
            .put("slips", slips).put("items", items).put("water", water)
            .put("work", JSONArray(a.workouts.map { JSONObject().put("n", it.name).put("min", it.minutes).put("kcal", it.kcal) }))
            .put("flags", JSONObject().apply { a.flags.forEach { (k, on) -> if (on) put(k, true) } })
    }

    private fun tenth(v: Float): Double = (v * 10).roundToInt() / 10.0
}
