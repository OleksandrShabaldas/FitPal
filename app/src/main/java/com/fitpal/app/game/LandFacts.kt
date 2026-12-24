package com.fitpal.app.game

import com.fitpal.app.data.local.MealJson
import com.fitpal.app.data.local.dao.ContextNoteDao
import com.fitpal.app.data.local.dao.LandItemRow
import com.fitpal.app.data.local.dao.MealLogDao
import com.fitpal.app.data.local.dao.PlannedMealDao
import com.fitpal.app.data.local.dao.WeightDao
import com.fitpal.app.data.local.entity.ContextNoteEntity
import com.fitpal.app.data.local.entity.LandEntity
import com.fitpal.app.data.repository.ExerciseRepository
import com.fitpal.app.data.repository.HabitRepository
import com.fitpal.app.data.repository.SettingsRepository
import com.fitpal.app.data.repository.StepRepository
import com.fitpal.app.domain.BmrCalculator
import com.fitpal.app.domain.DietaryTally
import com.fitpal.app.domain.StepHours
import com.fitpal.app.domain.model.DietaryRuleKind
import com.fitpal.app.domain.model.FastingDayResult
import com.fitpal.app.domain.model.FastingIntake
import com.fitpal.app.domain.model.FitnessGoal
import com.fitpal.app.domain.model.MealTypes
import com.fitpal.app.domain.model.adherenceByDay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Collects what FitLand has to know when it opens: the days since the last visit and the two weeks before, today so
 * far, the names of everything eaten in the last two months (a card may ask for something new), and what this person
 * can do at all, so nobody is asked for a step count by the hour that no source gives. Budgets are Home's:
 * base target + steps after the trim + workouts. See [DayFacts] for one day.
 */
@Singleton
class LandFacts @Inject constructor(
    private val meals: MealLogDao,
    private val notes: ContextNoteDao,
    private val planned: PlannedMealDao,
    private val weights: WeightDao,
    private val steps: StepRepository,
    private val exercise: ExerciseRepository,
    private val habits: HabitRepository,
    private val settings: SettingsRepository,
    private val story: LandStory
) {
    private val zone: ZoneId get() = ZoneId.systemDefault()

    suspend fun collect(land: LandEntity?, today: LocalDate = LocalDate.now()): JSONObject = withContext(Dispatchers.Default) {
        val since = land?.let { parse(it.nextDate) } ?: today.minusDays(1)
        // Two weeks for the golden week and "like yesterday"; further back only for days still without a tile.
        val from = minOf(since, today.minusDays(LOOK_BACK)).coerceAtLeast(today.minusDays(MAX_BACK))
        val rows = meals.getLandItems(today.minusDays(NAMES_BACK).coerceAtMost(from).toString(), today.toString())
        val byDay = rows.groupBy { it.date }
        val iso = from.toString() to today.toString()

        val profile = settings.userProfile.value
        val weight = weights.getLatest().first()?.weightKg
        val targets = weight?.let { BmrCalculator.dailyTargets(profile, it, settings.dailyCalorieGoal.value, settings.macroSelection.value) }
        // No weight yet, but a calorie goal typed by hand is still a goal.
        val base = targets?.calories ?: settings.dailyCalorieGoal.value.coerceAtLeast(0)
        val bmr = weight?.let { BmrCalculator.bmr(profile, it) } ?: (base * 0.6f)
        val waterTarget = settings.waterGoalOverrideMl.value.takeIf { it > 0 } ?: SettingsRepository.autoWaterGoal(weight ?: 70f)

        val trim = settings.stepCalorieReductionPercent.value
        val stepRows = steps.getDailySteps(iso.first, iso.second).first().associateBy { it.date }
        val workouts = exercise.entriesInRange(today.minusDays(MOVES_BACK).coerceAtMost(from).toString(), iso.second).groupBy { it.date }

        val schedule = settings.fastingSchedule.value
        val times = meals.getMealTimesInRange(iso.first, iso.second).first()
        val fasts = schedule.adherenceByDay(
            times.filterNot { schedule.allowsDuringFast(FastingIntake(it.drinkOnly, it.kcal)) }.map { it.date to minuteOf(it.timestamp) },
            settings.fastingGrace.value.keys,
            times.filter { it.loggedDuringFast }.map { it.date }.toSet()
        )
        val rules = settings.dietaryRules.value.filter { it.enabled }

        // Hours only where a card can still ask for them: today, yesterday and the day of the last visit.
        val hourDays = listOfNotNull(today, today.minusDays(1), land?.let { parse(it.playedDate) }).distinct().filter { !it.isBefore(from) }
        val hours = hourDays.associate { d -> d.toString() to steps.stepsByHour(d.toString())?.hours?.let { h -> StepHours.scaleTo(h, (stepRows[d.toString()]?.steps ?: 0).toLong()) } }

        val answered = notes.getAnswersSince(startOf(from), LocalDate.EPOCH.toString(), 200)
            .filter { it.kind == ContextNoteEntity.KIND_FOLLOW_UP }.map { dayOf(it.timestamp) }.toSet()
        val paused = notes.getAnswersSince(startOf(from), LocalDate.EPOCH.toString(), 200)
            .filter { it.kind == ContextNoteEntity.KIND_SNACK_PAUSE }.map { dayOf(it.timestamp) }.toSet()
        val weighed = weights.getRange(iso.first, iso.second).first().map { it.date }.toSet()
        // "Plan a meal for tomorrow": a recipe scheduled for the day after, made by the end of this one.
        val plans = planned.all().filter { it.date != null && it.status in setOf("SCHEDULED", "LOGGED") }
        val habit = habits.activeNow()
        val habitDays = habit?.let { h -> habitDays(h.startedAt, habits.progress(h).days) }.orEmpty()

        val days = JSONArray()
        var d = from
        while (!d.isAfter(today)) {
            val key = d.toString()
            val dayRows = byDay[key].orEmpty()
            val work = workouts[key].orEmpty()
            val stepKcal = (stepRows[key]?.caloriesBurned ?: 0f) * (100 - trim) / 100f
            val activity = (stepKcal + work.sumOf { it.caloriesBurned.toDouble() }).toInt()
            days.put(
                DayFacts.toJson(
                    dayRows,
                    DayFacts.Around(
                        date = key,
                        base = base,
                        budget = if (base > 0) base + activity else 0,
                        bmr = bmr,
                        goal = profile.fitnessGoal,
                        proteinTarget = targets?.proteinG ?: 80,
                        fiberTarget = targets?.fiberG ?: 25,
                        waterTarget = waterTarget,
                        steps = stepRows[key]?.steps ?: 0,
                        stepGoal = settings.stepGoal.value,
                        hours = hours[key],
                        wake = settings.wakeMinutes.value,
                        bed = settings.bedMinutes.value,
                        fastKept = fasts[key]?.let { it == FastingDayResult.HELD },
                        limitsPassed = rules.filter { r -> DietaryTally.countedKcal(dayRows.map { it.item }, r.kind) > r.dailyLimitKcal }.map { TROUBLE.getValue(it.kind) },
                        workouts = work.map { DayFacts.Workout(it.name, it.minutes, it.caloriesBurned.toInt()) },
                        flags = mapOf(
                            "answered" to (key in answered), "pause" to (key in paused), "weighed" to (key in weighed),
                            "planned" to plans.any { it.date == d.plusDays(1).toString() && dayOf(it.createdAt) <= key },
                            "habit" to (habitDays[key] == true)
                        )
                    ),
                    zone
                )
            )
            d = d.plusDays(1)
        }

        JSONObject()
            .put("today", today.toString()).put("days", days)
            .put("names", names(rows, today)).put("moves", moves(workouts.mapValues { (_, l) -> l.map { it.name } }, today))
            .put("aim", when (profile.fitnessGoal) { FitnessGoal.LOSE_FAT -> "lose"; FitnessGoal.BUILD_MUSCLE -> "gain"; else -> "same" })
            .put("seed", ((land?.createdAt ?: System.currentTimeMillis()) % 1_000_000L).toInt() + 7)
            .put(
                "can",
                JSONObject().put("hours", hours.values.any { it != null }).put("fast", schedule.enabled).put("nofast", !schedule.enabled)
                    .put("limits", rules.isNotEmpty()).put("habit", habit != null).put("coach", settings.coachEnabled.value)
                    .put("planner", settings.coachEnabled.value && settings.plannerEnabled.value)
                    .put("company", settings.tagSettings.value.shownSituation.any { COMPANY.containsMatchIn(it) })
                    .put("ai", story.available())
            )
    }

    /** What was eaten on each of the last days, lower case: dishes and their ingredients. Today is left out. */
    private fun names(rows: List<LandItemRow>, today: LocalDate): JSONObject = JSONObject().apply {
        rows.filter { it.mealType != MealTypes.WATER && it.date != today.toString() }.groupBy { it.date }.forEach { (day, l) ->
            put(day, JSONArray(l.flatMap { r -> listOf(r.item.name) + MealJson.decodeIngredients(r.item.ingredientsJson).map { it.name } }.map { it.trim().lowercase() }.distinct()))
        }
    }

    private fun moves(byDay: Map<String, List<String>>, today: LocalDate): JSONObject = JSONObject().apply {
        byDay.filterKeys { it != today.toString() }.forEach { (day, l) -> put(day, JSONArray(l.map { it.trim().lowercase() }.distinct())) }
    }

    private fun habitDays(startedAt: Long?, days: List<Boolean?>): Map<String, Boolean?> {
        val start = LocalDate.parse(dayOf(startedAt ?: return emptyMap()))
        return days.mapIndexed { i, on -> start.plusDays(i.toLong()).toString() to on }.toMap()
    }

    private fun parse(iso: String): LocalDate? = runCatching { LocalDate.parse(iso) }.getOrNull()
    private fun dayOf(millis: Long): String = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().toString()
    private fun minuteOf(millis: Long): Int = Instant.ofEpochMilli(millis).atZone(zone).let { it.hour * 60 + it.minute }
    private fun startOf(d: LocalDate): Long = d.atStartOfDay(zone).toInstant().toEpochMilli()

    private companion object {
        const val LOOK_BACK = 14L
        /** Longer away than this, and the oldest days stay without a tile. */
        const val MAX_BACK = 60L
        const val NAMES_BACK = 60L
        const val MOVES_BACK = 31L
        val TROUBLE = mapOf(DietaryRuleKind.DESSERT to "wisp", DietaryRuleKind.FRIED to "slick", DietaryRuleKind.SUGARY_DRINK to "fizz")
        val COMPANY = Regex("family|friend|partner|social|date|colleague|together|company|party", RegexOption.IGNORE_CASE)
    }
}
