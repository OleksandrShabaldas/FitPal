package com.fitpal.app.ml

import com.fitpal.app.data.local.dao.DailyNutritionRow
import com.fitpal.app.data.local.dao.LoggedFoodRow
import com.fitpal.app.data.repository.AiReviewRepository
import com.fitpal.app.data.repository.ContextNoteRepository
import com.fitpal.app.data.repository.ExerciseRepository
import com.fitpal.app.data.repository.MealRepository
import com.fitpal.app.data.repository.PastReview
import com.fitpal.app.data.repository.SettingsRepository
import com.fitpal.app.data.repository.StepRepository
import com.fitpal.app.data.repository.WeightRepository
import com.fitpal.app.domain.BmrCalculator
import com.fitpal.app.domain.DailyTargets
import com.fitpal.app.domain.model.FastingDayResult
import com.fitpal.app.domain.model.FastingIntake
import com.fitpal.app.domain.model.FastingSchedule
import com.fitpal.app.domain.model.adherenceByDay
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/**
 * Generates + caches an AI nutrition overview for a period (daily/weekly/monthly). Shared by the
 * AI-review screen (on-demand) and the reminder receiver (auto-generate at the scheduled time), so
 * the logic lives in one place.
 *
 * Three things keep the coach honest and moving forward (all fed through the prompt's extra context):
 *  - a **TARGET CHECK** computed here, exactly, so the model can't say a target was missed when the
 *    numbers say it was met (it once told a user fibre fell short on a 51 g day against a 30 g goal);
 *  - its **memory** — what it knows about the user ([CoachMemoryRepository], 2.18: patterns, triggers,
 *    what helps, their life), folded in inside this same call from the answers given since the last
 *    overview; plus the advice from the last few overviews, so it checks follow-through;
 *  - an **in-progress** note when the period isn't over, plus a [dataSignature] saved with the review
 *    so a later visit can tell it was written before the rest of the day was logged.
 */
@Singleton
class ReviewGenerator @Inject constructor(
    private val mealRepository: MealRepository,
    private val settingsRepository: SettingsRepository,
    private val weightRepository: WeightRepository,
    private val exerciseRepository: ExerciseRepository,
    private val stepRepository: StepRepository,
    private val aiReviewRepository: AiReviewRepository,
    private val contextNoteRepository: ContextNoteRepository,
    private val coachMemory: com.fitpal.app.data.repository.CoachMemoryRepository,
    private val nutritionAnalytics: NutritionAnalytics,
    private val pipeline: FoodAnalysisPipeline,
    private val modelManager: ModelManager,
    private val habits: com.fitpal.app.data.repository.HabitRepository,
    private val planner: com.fitpal.app.data.repository.PlannerRepository
) {
    private val isoFormat = DateTimeFormatter.ISO_LOCAL_DATE

    /** Whether a review can be produced right now (online available, or the on-device model ready). */
    fun canGenerate(): Boolean = pipeline.canUseOnline() || modelManager.isLlmReady

    /**
     * Return the cached review for [period]/[key] if present, otherwise generate, cache and return
     * it. Returns null if generation isn't possible or fails.
     */
    suspend fun generateAndCache(
        period: String,
        key: String,
        /** Write a new one even when one is saved; the saved one stays until the new one is ready. */
        replace: Boolean = false,
        onProgress: (String) -> Unit = {}
    ): String? {
        if (!replace) aiReviewRepository.get(period, key)?.let { return it.text }
        if (!canGenerate()) return null
        return try {
            onProgress("Gathering your meals and totals…")
            val (from, to, totalDays) = rangeFor(period, key)
            val rows = mealRepository.getDailyNutritionRange(from, to).first()
            // Items grouped back into their meals, so each line carries when it was eaten, the meal
            // category, the user's situation tag ([Restaurant]/[Family meal]/…) and whether it fell in
            // their fast — the context the coach reasons from.
            val meals = coachMeals(mealRepository.getLoggedFoodsInRange(from, to))
            val planned = plannedFacts(meals)
            val schedule = settingsRepository.fastingSchedule.value
            val grace = settingsRepository.fastingGrace.value.keys
            val foodLog = meals.groupBy { it.date }.entries.joinToString("\n") { (date, dayMeals) ->
                "$date — " + dayMeals.joinToString("; ") { m ->
                    val ctx = m.context?.let { " [$it]" } ?: ""
                    val fast = if (breaksFast(m, schedule, grace)) " [eaten during their fast]" else ""
                    val own = planned[m.mealLogId]?.let { " [YOUR OWN PLAN: ${it.note}]" } ?: ""
                    "${clock(m.minute)} ${m.typeLabel}$ctx, ${m.kcal.roundToInt()} kcal$fast$own: " +
                        m.items.joinToString(", ") { "${it.name} (${it.calories.toInt()} kcal)" }
                }
            }
            val profile = settingsRepository.userProfile.value
            val manualGoal = settingsRepository.dailyCalorieGoal.value
            val weight = weightRepository.getLatest().first()
            val targets = weight?.let {
                BmrCalculator.dailyTargets(profile, it.weightKg, manualGoal, settingsRepository.macroSelection.value)
            }
            val weights = weightRepository.getAll().first()
            val isDaily = period.equals("daily", ignoreCase = true) || totalDays <= 1
            val reviewLabel = reviewLabelFor(period, from, to, isDaily)
            onProgress("Looking back at your earlier overviews…")
            // The coach memory and the answers it hasn't taken in yet, read once so the diff it writes back
            // is checked against exactly what it was shown (2.18, the 17 Nov review #2).
            val startedAt = System.currentTimeMillis()
            val memory = runCatching { coachMemory.current() }.getOrDefault(emptyList())
            val pending = runCatching { contextNoteRepository.answersSince(settingsRepository.memoryFoldedAt.value) }.getOrDefault(emptyList())
            val oldNotes = settingsRepository.habitSummary.value.trim()
            // Only ask for memory changes when there's something to fold in: new answers, the old notes,
            // or a week/month to learn patterns from. A plain daily overview spends no tokens on it.
            // …or something "What we're working on" is being tried, so a daily overview can move its status (2.19).
            val trying = memory.any {
                it.section == com.fitpal.app.domain.model.MemorySection.WORKING &&
                    (it.status ?: com.fitpal.app.domain.model.WorkStatus.TRYING) == com.fitpal.app.domain.model.WorkStatus.TRYING
            }
            val askMemory = pending.isNotEmpty() || oldNotes.isNotEmpty() || !isDaily || trying
            val baseContext = buildExtraContext(period, key, from, to, isDaily, reviewLabel, rows, targets, meals, memory, pending, oldNotes, askMemory)
            // "Your new habit" (spec 21): the active one as a fact (the overview opens with how it went), the graduation
            // question when it's time, or — none running — the coach may propose one in this same reply (HABIT: line).
            val activeHabit = runCatching { habits.activeNow() }.getOrNull()
            val askGraduation = activeHabit != null && activeHabit.graduationAskedFor == null && runCatching {
                com.fitpal.app.domain.HabitProgress.readyToGraduate(
                    habits.dayNumber(activeHabit), habits.progress(activeHabit),
                    com.fitpal.app.domain.model.HabitMeasure.decode(activeHabit.measure)
                )
            }.getOrDefault(false)
            val working = memory.any {
                it.section == com.fitpal.app.domain.model.MemorySection.WORKING &&
                    (it.status ?: com.fitpal.app.domain.model.WorkStatus.TRYING) in
                    setOf(com.fitpal.app.domain.model.WorkStatus.TRYING, com.fitpal.app.domain.model.WorkStatus.NOT_HELPING)
            }
            // While a habit runs, another is suggested only for a strong pattern: the coach has raised it 3+ times and it
            // isn't moving (spec 22, bug 5) — and [HabitRepository.canPropose] keeps those a week or more apart.
            val strong = activeHabit != null && runCatching {
                coachTopics(period, key, to, targets).any { it.times >= com.fitpal.app.domain.CoachTopics.FAILED_AFTER && it.verdict == com.fitpal.app.domain.CoachTopics.Verdict.NOT_MOVING }
            }.getOrDefault(false)
            val askHabit = working && !askGraduation && runCatching { habits.canPropose(strong) }.getOrDefault(false)
            val extraContext = baseContext + habitContext(activeHabit, askGraduation, askHabit)

            val (rawReview, source) = pipeline.generateNutritionReviewWithSource(
                period, rows, totalDays, profile, targets, weights, foodLog, extraContext
            ) { msg -> onProgress(msg) }

            // The private "MEMORY:" line (and an older model's "HABITS:" line) never reach the user.
            val (withoutMemory, memoryRaw) = com.fitpal.app.domain.model.CoachMemoryParser.split(rawReview)
            // …nor the "HABIT:" proposal (spec 21), saved as a PROPOSED habit for the overview's card.
            val (withoutHabit, habitRaw) = com.fitpal.app.domain.model.HabitParser.split(withoutMemory)
            if (askHabit) com.fitpal.app.domain.model.HabitParser.parse(habitRaw)?.let { p -> runCatching { habits.saveProposal(p, source) } }
            if (askGraduation && activeHabit != null) runCatching { habits.markGraduationAsked(activeHabit, key) }
            val review = splitHabits(withoutHabit).first
            if (askMemory) {
                com.fitpal.app.domain.model.CoachMemoryParser.parse(memoryRaw, memory, to)?.let { diff ->
                    runCatching { coachMemory.apply(diff, startedAt) }
                }
            }
            aiReviewRepository.save(period, key, review, source, dataSignature(rows))
            review
        } catch (e: Exception) {
            null
        }
    }

    /**
     * The logged totals [period]/[key] covers right now, in the same form saved with a review — so
     * the screen can tell when an overview was written before food that's since been logged.
     */
    /**
     * Whether [period]/[key] has anything to review: any food or drink but plain water
     * ([com.fitpal.app.domain.OverviewRule], the 4 Nov review #3). False → the automatic overview
     * isn't written or announced, and the overview screen says "Nothing logged yet".
     */
    suspend fun hasSomethingToReview(period: String, key: String): Boolean {
        val (from, to, _) = rangeFor(period, key)
        return com.fitpal.app.domain.OverviewRule.hasSomething(
            mealRepository.getLoggedFoodsInRange(from, to).map { it.mealType to it.name }
        )
    }

    suspend fun currentSignature(period: String, key: String): String {
        val (from, to, _) = rangeFor(period, key)
        return dataSignature(mealRepository.getDailyNutritionRange(from, to).first())
    }

    /** A compact fingerprint of the period's logged totals (per day: kcal, protein, fat, carbs, fibre). */
    private fun dataSignature(rows: List<DailyNutritionRow>): String =
        rows.sortedBy { it.date }.joinToString("|") {
            "${it.date}:${it.calories.roundToInt()}:${it.protein.roundToInt()}:${it.fat.roundToInt()}:" +
                "${it.carbs.roundToInt()}:${it.fiber.roundToInt()}"
        }

    /** One day's activity: steps, their (trimmed) burn, and any workouts. */
    private class DayActivity(val steps: Int, val stepKcal: Int, val workouts: String?, val workoutKcal: Int) {
        val totalKcal: Int get() = stepKcal + workoutKcal
    }

    private suspend fun activityByDate(from: String, to: String): Map<String, DayActivity> {
        val exByDate = exerciseRepository.entriesInRange(from, to).groupBy { it.date }
        val trim = settingsRepository.stepCalorieReductionPercent.value
        val stepRows = stepRepository.getDailySteps(from, to).first()
        val stepCountByDate = stepRows.associate { it.date to it.steps }
        val stepBurnByDate = stepRows.associate { it.date to (it.caloriesBurned * (100 - trim) / 100f) }
        return (exByDate.keys + stepBurnByDate.keys).toSortedSet().associateWith { d ->
            val ex = exByDate[d].orEmpty()
            DayActivity(
                steps = stepCountByDate[d] ?: 0,
                stepKcal = stepBurnByDate[d]?.toInt() ?: 0,
                // Calistapp-imported workouts carry richer detail (intensity, HR, reps, exercises) —
                // fold it in so the coach reasons from the real session, not just a kcal number.
                workouts = if (ex.isEmpty()) null else ex.joinToString(", ") {
                    "${it.name} ${it.minutes}min ~${it.caloriesBurned.toInt()}kcal" +
                        com.fitpal.app.sync.CalistappDetails.promptSuffix(it)
                },
                workoutKcal = ex.sumOf { it.caloriesBurned.toDouble() }.toInt()
            )
        }
    }

    /**
     * The extra block appended to the review prompt: per-day activity + calories burned (so intake
     * is judged net of exercise), the exact target check, the user's personal limitations, the
     * long-term habit notes, the coach's own earlier advice and the user's answers to it, and — for
     * weekly/monthly — an instruction to distil an updated, short habit summary at the end.
     */
    private suspend fun buildExtraContext(
        period: String,
        key: String,
        from: String,
        to: String,
        isDaily: Boolean,
        reviewLabel: String,
        rows: List<DailyNutritionRow>,
        targets: DailyTargets?,
        meals: List<CoachMeal>,
        memory: List<com.fitpal.app.domain.model.MemoryLine>,
        pending: List<com.fitpal.app.data.local.entity.ContextNoteEntity>,
        oldNotes: String,
        askMemory: Boolean
    ): String {
        val schedule = settingsRepository.fastingSchedule.value
        val grace = settingsRepository.fastingGrace.value.keys
        val activity = activityByDate(from, to)
        val activityLines = activity.entries.joinToString("\n") { (d, a) ->
            // The raw step COUNT is the strongest "unusual day" signal — a huge count almost always
            // means a hike/long walk/event that shaped the eating (improvised snacks, no real meals).
            // Flag it so the coach reasons from it instead of only seeing a burn number.
            val activeFlag = when {
                a.steps >= 25000 -> " [UNUSUALLY ACTIVE DAY — a huge step count like this usually means a long hike/walk/event; real meals were probably not an option, so judge the food choices in that light]"
                a.steps >= 15000 -> " [very active day]"
                else -> ""
            }
            "$d: ${a.workouts ?: "no workout"}; ${"%,d".format(a.steps)} steps (~${a.stepKcal}kcal); total burned ~${a.totalKcal}kcal$activeFlag"
        }

        return buildString {
            appendLine("REVIEWING: $reviewLabel. Refer to the day/period by this weekday/date. Do NOT say " +
                "\"today\"/\"yesterday\"/\"tomorrow\" — this overview is cached and may be read days later; use " +
                "the date, \"that day\", \"going forward\", or \"next time\" instead.")
            inProgressNote(period, from, to, isDaily, schedule)?.let { appendLine(it) }
            appendLine()
            appendLine(dayAndFastingBlock(meals, schedule, grace, from, to))
            appendLine()
            plannedBlock(meals)?.let { appendLine(it); appendLine() }
            if (activityLines.isNotBlank()) {
                appendLine("ACTIVITY & CALORIES BURNED (per day — judge intake NET of this; a big step count is a real signal, not a footnote):")
                appendLine(activityLines)
            } else {
                appendLine("ACTIVITY & CALORIES BURNED: no workouts or step data logged this period.")
            }

            targetCheck(rows, targets, activity.mapValues { it.value.totalKcal }, isDaily, reviewLabel)
                .takeIf { it.isNotBlank() }?.let {
                    appendLine()
                    appendLine(it)
                }

            runCatching {
                notableMoments(meals, rows, targets, activity.mapValues { it.value.totalKcal }, schedule, grace, period, from, to, isDaily)
            }.getOrNull()?.let {
                appendLine()
                appendLine(it)
            }

            settingsRepository.personalContext.value.trim().takeIf { it.isNotBlank() }?.let {
                appendLine()
                appendLine("PERSONAL CONTEXT / LIMITATIONS (respect these, never suggest what they rule out): $it")
            }
            // What the coach knows about this person — its memory (2.18).
            appendLine()
            if (memory.isEmpty()) {
                appendLine("WHAT YOU KNOW ABOUT THIS PERSON: nothing yet — this is where your memory of them starts.")
            } else {
                appendLine("WHAT YOU KNOW ABOUT THIS PERSON (your memory of them — background for understanding, not a verdict on this period; each line has the date it came from; \"their words\" = written by them):")
                appendLine(com.fitpal.app.domain.model.CoachMemoryParser.promptBlock(memory, withIds = askMemory))
            }
            if (pending.isNotEmpty()) {
                appendLine()
                appendLine("NEW SINCE YOUR MEMORY WAS LAST UPDATED (their own answers, newest first — weigh these heavily when explaining WHY):")
                pending.forEach { appendLine("- ${it.date} (${it.period}): \"${it.question}\" → \"${it.answer}\"") }
            }
            if (oldNotes.isNotEmpty()) {
                appendLine()
                appendLine("OLDER NOTES (from before your memory existed — fold what's still true into it): $oldNotes")
            }

            // Pre-computed pattern/trend brief — lets the coach judge "is this unusual / does it matter".
            runCatching { nutritionAnalytics.computeBrief(to, isDaily) }.getOrNull()
                ?.toPromptBlock()?.takeIf { it.isNotBlank() }?.let {
                    appendLine()
                    appendLine(it)
                }

            // What the coach has been saying and whether it moved anything — computed, as fact (2.19, spec 19 §4).
            runCatching { com.fitpal.app.domain.CoachTopics.promptBlock(coachTopics(period, key, to, targets)) }
                .getOrDefault("").takeIf { it.isNotBlank() }?.let {
                    appendLine()
                    appendLine(it)
                }

            // The coach's own earlier advice + the user's answers to its questions.
            runCatching { previousCoaching(period, key, to) }.getOrDefault("").takeIf { it.isNotBlank() }?.let {
                appendLine()
                appendLine(it)
            }

            if (askMemory) {
                appendLine()
                append(memoryInstruction(isDaily))
            }
        }.trim()
    }

    /**
     * "Your new habit" in the overview prompt (spec 21; shared by both engines, since the extra context is). The rules
     * for a proposal are the user's: a concrete when-then, a cue that fits their life (don't assume a kitchen — if you
     * don't know where they eat, use no cue and find out with the QUESTION), a phone cue only rarely, never one that's
     * built or recently stopped.
     */
    private suspend fun habitContext(active: com.fitpal.app.data.local.entity.HabitEntity?, askGraduation: Boolean, askHabit: Boolean): String = buildString {
        if (active != null) {
            runCatching { habits.promptBlock() }.getOrNull()?.let { appendLine(); appendLine(it) }
            appendLine("- Open the overview with ONE short line on how their new habit went this period, from the 'So far' fact.")
            if (askGraduation) {
                appendLine(
                    "- They've kept it up for weeks. This overview's question MUST be: QUESTION (check): Does \"${active.short}\" " +
                        "happen on its own now? and ANSWERS: Yes, it's automatic | Not yet | It's not working"
                )
            }
        }
        if (askHabit) {
            val ended = runCatching { habits.recentlyEnded() }.getOrDefault(emptyList())
            appendLine()
            appendLine(
                (if (active == null) "NEW HABIT: they have no habit to practise right now. "
                else "A SECOND HABIT, only if it's a really strong one: they're already practising \"${active.text}\". Propose another ONLY for a " +
                    "clearly different pattern that keeps hurting their goal and that one small habit would really change; it waits until this " +
                    "one is done. If you're not sure, write no HABIT line at all. ") +
                    "From WHAT WE'RE WORKING ON, turn the most useful line into " +
                    "ONE small if-then habit they can do in the moment (a concrete trigger: \"When I serve dinner, I…\"). On its own " +
                    "line, just BEFORE the MEMORY line (or last if there is none), write exactly HABIT: followed by one line of JSON: " +
                    "{\"text\":\"<the when-then, max 140 chars, in plain words>\",\"short\":\"<2-4 words, e.g. half first>\"," +
                    "\"reason\":\"<why it matters to THEM, max 60 chars>\",\"reasons\":[\"<another possible reason>\",\"<another>\"]," +
                    "\"cue\":\"<one way to make it hard to forget that FITS THEIR LIFE, max 100 chars>\",\"cueKind\":\"physical|phone|none\"," +
                    "\"why\":\"<why you suggest it: the evidence, max 200 chars>\",\"tips\":[\"<short tip>\",\"<short tip>\"]," +
                    "\"meal\":\"breakfast|lunch|dinner|snack|any\",\"measure\":\"<one of: MEAL_UNDER_KCAL:<meal>:<kcal> | " +
                    "NO_EATING_AFTER:<HH>:<MM> | SNACKS_AT_MOST:<n> | FIBRE_AT_LEAST:<g> | PROTEIN_AT_LEAST:<g> | WATER_BEFORE:<meal> | " +
                    "LIMIT_UNDER:<dessert|fried|drink> | NONE>\"}. The cue: a physical one they can really do where they live and eat " +
                    "(use WHAT YOU KNOW about their home, e.g. a dorm or shared kitchen means their own fridge or room, not the " +
                    "kitchen); if you don't know where they eat, use \"none\" and make finding out your QUESTION. A phone cue (a " +
                    "lock-screen picture) only rarely, when nothing physical fits. Pick the measure FitPal can read from their logs; " +
                    "NONE when it can't be seen in food logs. Don't mention the habit in the overview text itself; FitPal shows it."
            )
            if (ended.isNotEmpty()) appendLine("Never propose these again: " + ended.joinToString("; ") { "\"${it.text}\"" })
        }
    }

    /**
     * How the coach updates its memory, inside this same reply (no extra call): one `MEMORY:` line of JSON
     * after the closing lines, read by [com.fitpal.app.domain.model.CoachMemoryParser].
     */
    private fun memoryInstruction(isDaily: Boolean): String {
        val sections = com.fitpal.app.domain.model.MemorySection.entries.joinToString("; ") { "\"${it.id}\" = ${it.title} (${it.hint})" }
        return "AFTER the FOCUS, WATCH, QUESTION and ANSWERS lines, as the very last line of all, on a new line starting " +
            "exactly with \"MEMORY:\", update your memory of this person as ONE line of JSON: " +
            "{\"add\":[{\"section\":\"<id>\",\"text\":\"<one plain sentence>\",\"date\":\"YYYY-MM-DD\"}]," +
            "\"update\":[{\"id\":<id>,\"text\":\"<new sentence>\"}],\"remove\":[<id>]} (the ids are the numbers in " +
            "square brackets in WHAT YOU KNOW). Sections: $sections. " +
            "Fold in EVERY new answer above: understand the context behind it (a short answer is a hint about their " +
            "situation, not the whole story) and write what it tells you about them — a trigger, a pattern, what " +
            "helps, their life right now — not a transcript of what they said. " +
            (if (isDaily) "" else "Add the patterns this period shows. ") +
            "WHAT WE'RE WORKING ON (section \"working\", at most 6 lines): one line per pattern that keeps coming up and " +
            "matters for their goal, with your read of WHY and what you're trying: add as {\"section\":\"working\"," +
            "\"text\":\"<the pattern, one sentence>\",\"reason\":\"knowledge|habit|situation|feelings|choice|unknown\"," +
            "\"approach\":\"<what you're trying, a short phrase>\",\"status\":\"trying\"}; move one with {\"id\":<id>," +
            "\"status\":\"trying|helping|not_helping|dropped\"} and, when you change tack, a new \"approach\" (and a new " +
            "\"reason\" if the evidence says it's not what you thought). Use WHAT YOU'VE BEEN SAYING: MOVING → helping; NOT " +
            "MOVING after a few tries → not_helping, then a new approach or dropped. Never change a reason marked \"their words\". " +
            "Merge duplicates, update lines that changed, remove what's no longer true or was answered (an open " +
            "question they've answered becomes a fact). Never change or remove a line marked \"their words\". " +
            "Keep the whole memory under 40 lines, plain and kind, no diagnosis words. Use [] for parts with no " +
            "change. That line is private memory; keep it out of the overview the user reads."
    }

    /**
     * When the reviewed period isn't over yet, say so — otherwise a midday overview reads protein
     * "missed" when dinner simply hasn't been logged (and that's then cached as the day's verdict).
     */
    private fun inProgressNote(
        period: String,
        from: String,
        to: String,
        isDaily: Boolean,
        schedule: FastingSchedule
    ): String? = runCatching {
        val today = LocalDate.now()
        val start = LocalDate.parse(from)
        val end = LocalDate.parse(to)
        if (today.isBefore(start) || today.isAfter(end)) return@runCatching null
        if (isDaily) {
            val nowMin = LocalTime.now().let { it.hour * 60 + it.minute }
            val now = clock(nowMin)
            val bed = settingsRepository.bedMinutes.value
            val windowClosed = schedule.enabled && !schedule.isEatingAt(nowMin) &&
                schedule.eatEndMin > schedule.eatStartMin && nowMin >= schedule.eatEndMin
            // Bedtime is close (or just passed): whatever the clock says, the day's eating is done.
            val late = minutesBetween(nowMin, bed) <= LATE_BEFORE_BED_MIN || minutesBetween(bed, nowMin) <= AFTER_BED_MIN
            when {
                windowClosed ->
                    "THE DAY'S EATING IS DONE: it's $now and their eating window closed at ${clock(schedule.eatEndMin)} — " +
                        "they won't eat again until it opens tomorrow. Treat every total as final for this day: a protein " +
                        "or fibre shortfall is something to plan for next time (inside the window), NEVER something to " +
                        "fix with food tonight."
                late ->
                    "THE DAY'S EATING IS ESSENTIALLY DONE: it's $now and they go to bed around ${clock(bed)}. Don't " +
                        "suggest another meal or snack tonight to reach a target — talk about next time instead."
                else -> {
                    val window = if (schedule.enabled) {
                        if (schedule.isEatingAt(nowMin)) " Their eating window is open until ${clock(schedule.eatEndMin)} — anything you suggest adding has to fit before then."
                        else " Their eating window opens at ${clock(schedule.eatStartMin)}."
                    } else ""
                    "IN PROGRESS: this day isn't over — it's $now and more food may still be logged. For the reach " +
                        "goals (protein, fibre) talk about what's left to reach them; never call them missed yet.$window"
                }
            }
        } else {
            val elapsed = ChronoUnit.DAYS.between(start, today) + 1
            val total = ChronoUnit.DAYS.between(start, end) + 1
            "IN PROGRESS: this $period isn't over — it's day $elapsed of $total. Judge the trend so far, not a final verdict."
        }
    }.getOrNull()

    /** One logged meal (not plain water) as the coach reads it: when, what, how much, and whether it was only drinks. */
    private class CoachMeal(
        val date: String,
        val type: String,
        val context: String?,
        val timestamp: Long,
        val kcal: Float,
        val items: List<LoggedFoodRow>,
        val drinkOnly: Boolean,
        val loggedDuringFast: Boolean,
        val mealLogId: Long = 0,
        val plannedMealId: Long? = null
    ) {
        val minute: Int get() = minuteOfDay(timestamp)
        val typeLabel: String get() = type.replaceFirstChar { it.uppercase() }
    }

    private fun coachMeals(rows: List<LoggedFoodRow>): List<CoachMeal> =
        rows.filter { it.mealType != "water" }
            .groupBy { it.mealLogId }.values
            .map { items ->
                val head = items.first()
                CoachMeal(
                    date = head.date,
                    type = head.mealType,
                    // "Home · Social: Birthday party · felt Tired": where and who with, then how they felt (2.18, #4).
                    context = listOfNotNull(
                        com.fitpal.app.domain.model.MealContext.display(head.context),
                        head.feelings?.takeIf { it.isNotBlank() }?.let { "felt $it" }
                    ).joinToString(" · ").takeIf { it.isNotEmpty() },
                    timestamp = head.timestamp,
                    kcal = items.sumOf { it.calories.toDouble() }.toFloat(),
                    items = items,
                    drinkOnly = items.all { it.isDrink },
                    loggedDuringFast = items.any { it.loggedDuringFast },
                    mealLogId = head.mealLogId,
                    plannedMealId = head.plannedMealId
                )
            }
            .sortedWith(compareBy({ it.date }, { it.timestamp }))

    /** What to say about a meal cooked from FitPal's own plan: as planned, or how it differs. */
    private class PlannedFact(val asPlanned: Boolean, val note: String)

    private suspend fun plannedFacts(meals: List<CoachMeal>): Map<Long, PlannedFact> = meals.mapNotNull { m ->
        val r = m.plannedMealId?.let { runCatching { planner.get(it) }.getOrNull() }
            ?.let { com.fitpal.app.data.local.MealJson.decodeRecipe(it.recipeJson) } ?: return@mapNotNull null
        val kcal = r.plannedKcal.takeIf { it > 0f } ?: r.kcal
        val same = kcal <= 0f || kotlin.math.abs(m.kcal - kcal) <= maxOf(40f, 0.10f * kcal)
        m.mealLogId to PlannedFact(
            same,
            if (same) "you planned this meal and they ate it as planned"
            else "you planned ${kcal.roundToInt()} kcal, they ate ${m.kcal.roundToInt()} kcal"
        )
    }.toMap()

    /** The rule about meals FitPal planned (spec 22, bug 6): the coach owns its own idea, and talks only about a difference. */
    private suspend fun plannedBlock(meals: List<CoachMeal>): String? {
        val planned = plannedFacts(meals)
        if (planned.isEmpty()) return null
        return buildString {
            appendLine("MEALS YOU PLANNED FOR THEM (fact; you and FitPal's meal planner are the same coach):")
            meals.filter { it.mealLogId in planned }.forEach { m ->
                appendLine("- ${dayLabel(m.date)}, ${m.typeLabel.lowercase()}: ${m.items.first().name}: ${planned.getValue(m.mealLogId).note}")
            }
            append(
                "- NEVER criticise them for eating what you planned: not its size, its sweetness, its protein or its timing. If such a meal was " +
                    "too heavy or short of something, say it was YOUR plan and that you'll plan it better next time, in one sentence, and don't " +
                    "make it the FOCUS, the WATCH or the QUESTION. Where they ate more or changed it, you may talk about that DIFFERENCE only."
            )
        }
    }

    /**
     * Whether [meal] broke the fast — the same rules as Analytics and the Fasting page: a drink log the
     * drink rule allows never does, an "I ate earlier" day never does, a "log anyway" meal always does.
     */
    private fun breaksFast(meal: CoachMeal, schedule: FastingSchedule, grace: Set<String>): Boolean =
        schedule.enabled && meal.date !in grace &&
            !schedule.allowsDuringFast(FastingIntake(meal.drinkOnly, meal.kcal)) &&
            (meal.loggedDuringFast || !schedule.isEatingAt(meal.minute))

    /**
     * When this person eats: their day (Profile wake-up / bedtime) and, when fasting is on, the eating
     * window, the drink rule and how each reviewed day's fast went — plus the rule that follows from it.
     * The coach once suggested a protein meal at 11 PM, mid-fast, to reach the protein target.
     */
    private fun dayAndFastingBlock(
        meals: List<CoachMeal>,
        schedule: FastingSchedule,
        grace: Set<String>,
        from: String,
        to: String
    ): String = buildString {
        val wake = settingsRepository.wakeMinutes.value
        val bed = settingsRepository.bedMinutes.value
        appendLine("YOUR DAY & FASTING:")
        appendLine("- Their day: up around ${clock(wake)}, in bed around ${clock(bed)} (from their profile).")
        if (schedule.enabled) {
            val fastHours = schedule.fastingLengthMin() / 60f
            val hoursText = if (fastHours % 1f == 0f) fastHours.toInt().toString() else "%.1f".format(fastHours)
            appendLine("- They do intermittent fasting: they eat only between ${clock(schedule.eatStartMin)} and " +
                "${clock(schedule.eatEndMin)} (a $hoursText-hour fast). Drinks during the fast: ${schedule.drinkRule.blurb}")
            val breaking = meals.filter { breaksFast(it, schedule, grace) }
            val results = schedule.adherenceByDay(
                meals.filterNot { schedule.allowsDuringFast(FastingIntake(it.drinkOnly, it.kcal)) }.map { it.date to it.minute },
                grace,
                meals.filter { it.loggedDuringFast }.map { it.date }.toSet()
            )
            if (results.isNotEmpty()) {
                val kept = results.count { it.value == FastingDayResult.HELD }
                appendLine("- This period the fast was kept on $kept of ${results.size} day(s) with food logged.")
                results.filterValues { it == FastingDayResult.BROKE }.keys.sorted().take(MAX_LISTED_DAYS).forEach { d ->
                    val what = breaking.filter { it.date == d }.joinToString(", ") { m ->
                        "${m.typeLabel} at ${clock(m.minute)} (${m.kcal.roundToInt()} kcal)" +
                            if (m.loggedDuringFast && schedule.isEatingAt(m.minute)) ", logged during the fast" else ""
                    }.ifBlank { "a meal logged during the fast" }
                    appendLine("  · ${dayLabel(d)}: broken — $what")
                }
                grace.filter { it in from..to && it in results }.sorted().forEach { d ->
                    appendLine("  · ${dayLabel(d)}: kept with an \"I ate earlier\" pass")
                }
            }
        } else {
            appendLine("- No fasting schedule.")
        }
        append("RULE: never suggest eating ")
        if (schedule.enabled) append("outside the eating window or ")
        append("within about 2 hours of bedtime just to reach a target. Anything you'd add (protein, fibre) goes into ")
        append(if (schedule.enabled) "meals inside the window" else "meals they already eat")
        append(", or the shortfall is simply let go for that day — a missed target does far less harm than a late meal")
        append(if (schedule.enabled) " or a broken fast." else ".")
    }

    /**
     * What stood out in the period, computed from the log and ranked by impact on their goal — the
     * oversized meal, the over-budget day, eating after the budget was used up, late or fast-breaking
     * meals, food limits passed. The coach is told to lead with these and to ask about the top one:
     * it used to circle protein for days while saying nothing about an 1,800 kcal dinner.
     */
    private suspend fun notableMoments(
        meals: List<CoachMeal>,
        rows: List<DailyNutritionRow>,
        targets: DailyTargets?,
        burnByDate: Map<String, Int>,
        schedule: FastingSchedule,
        grace: Set<String>,
        period: String,
        from: String,
        to: String,
        isDaily: Boolean
    ): String {
        val base = targets?.calories ?: 0
        val bed = settingsRepository.bedMinutes.value
        val typical = typicalMealKcal(to)
        val planned = plannedFacts(meals)

        class Moment(val weight: Float, val text: String)
        val moments = mutableListOf<Moment>()

        // Meals: one line each, with everything notable about it.
        meals.groupBy { it.date }.forEach { (date, dayMeals) ->
            val budget = base + (burnByDate[date] ?: 0)
            var before = 0f
            dayMeals.forEach { m ->
                if (m.drinkOnly || m.kcal < MIN_MEAL_KCAL) {
                    before += m.kcal
                    return@forEach
                }
                val flags = mutableListOf<String>()
                var weight = 0f
                if (base > 0) {
                    val share = m.kcal / base
                    val bigVsUsual = typical > 0f && m.kcal >= typical * com.fitpal.app.domain.MealSize.BIG_VS_TYPICAL
                    // A meal eaten as FitPal planned it is FitPal's doing, never something they did.
                    if (planned[m.mealLogId]?.asPlanned != true && com.fitpal.app.domain.MealSize.tooBig(m.kcal, base, typical)) {
                        flags += "${(share * 100).roundToInt()}% of the day's base target in one meal" +
                            if (bigVsUsual) " (about ${"%.1f".format(m.kcal / typical)}× their usual meal)" else ""
                        weight += m.kcal
                    }
                    if (before >= budget && budget > 0) {
                        flags += "eaten after the day's ${budget} kcal budget was already used up"
                        weight += m.kcal * 0.8f
                    }
                } else if (m.kcal >= BIG_MEAL_NO_TARGET) {
                    flags += "a very large meal"
                    weight += m.kcal
                }
                if (minutesBetween(m.minute, bed) <= LATE_BEFORE_BED_MIN || minutesBetween(bed, m.minute) <= AFTER_BED_MIN) {
                    flags += "late — bedtime is around ${clock(bed)}"
                    weight += m.kcal * 0.4f
                }
                if (breaksFast(m, schedule, grace)) {
                    flags += "broke their fast"
                    weight += m.kcal * 0.5f + 100f
                }
                before += m.kcal
                if (flags.isNotEmpty()) {
                    val ctx = m.context?.let { " [$it]" } ?: ""
                    val foods = m.items.sortedByDescending { it.calories }.take(3).joinToString(", ") { it.name }
                    moments += Moment(
                        weight,
                        "${dayLabel(date)}, ${m.typeLabel.lowercase()} at ${clock(m.minute)}$ctx: ${m.kcal.roundToInt()} kcal " +
                            "($foods) — ${flags.joinToString("; ")}"
                    )
                }
            }
        }

        // Days over the calorie budget (base + that day's activity, as on Home).
        if (base > 0) rows.filter { it.calories > 0f }.forEach { r ->
            val budget = base + (burnByDate[r.date] ?: 0)
            val over = r.calories - budget
            if (over > budget * OVER_BUDGET_SHARE) {
                moments += Moment(over, "${dayLabel(r.date)}: ${over.roundToInt()} kcal over the ${budget} kcal budget for the day")
            }
        }

        // Food limits passed (the exact tally, partly-counted dishes included).
        settingsRepository.dietaryRules.value.filter { it.enabled && it.dailyLimitKcal > 0 }.forEach { rule ->
            mealRepository.dietaryConsumedByDay(from, to, rule.kind).first()
                .filter { it.kcal > rule.dailyLimitKcal }
                .forEach {
                    moments += Moment(
                        (it.kcal - rule.dailyLimitKcal) * 0.5f,
                        "${dayLabel(it.date)}: ${rule.kind.title.lowercase()} came to ${it.kcal.roundToInt()} kcal against their own ${rule.dailyLimitKcal} kcal limit"
                    )
                }
        }

        val scope = if (isDaily) "day" else period
        if (moments.isEmpty()) {
            return "WHAT STOOD OUT: nothing unusual — no oversized or late meals, no eating past the budget, no " +
                "broken fast or food limit. A steady $scope: don't invent a problem; use the QUESTION to learn what " +
                "made it work or what would make the next one easier."
        }
        return buildString {
            appendLine("WHAT STOOD OUT (computed from the log, biggest impact on their goal first — this is where the " +
                "coaching and your QUESTION start, unless their notes already explain it):")
            moments.sortedByDescending { it.weight }.take(if (isDaily) 5 else 8).forEach { appendLine("- ${it.text}") }
            append("A meal much bigger than usual, eating after the budget was used up, or eating late are often about " +
                "more than hunger (stress, boredom, tiredness, a social setting, or simply not eating enough earlier) — " +
                "be curious about the WHY, not only the food.")
        }
    }

    /** The median kcal of a real meal over the 30 days up to [to] — what "bigger than usual" is measured against. */
    internal suspend fun typicalMealKcal(to: String): Float = runCatching {
        val from = LocalDate.parse(to).minusDays(30).toString()
        val sizes = coachMeals(mealRepository.getLoggedFoodsInRange(from, to))
            .filter { !it.drinkOnly && it.kcal >= MIN_MEAL_KCAL }.map { it.kcal }.sorted()
        if (sizes.size < 5) 0f else sizes[sizes.size / 2]
    }.getOrDefault(0f)

    private fun clock(minute: Int): String =
        LocalTime.of((minute / 60).mod(24), minute.mod(60)).format(DateTimeFormatter.ofPattern("h:mm a"))

    private fun dayLabel(date: String): String = runCatching {
        LocalDate.parse(date).format(DateTimeFormatter.ofPattern("EEE d MMM"))
    }.getOrDefault(date)

    /**
     * The exact verdict on every target, computed from the same totals the Home rings show (the calorie
     * budget includes the day's activity, as on Home). Handed to the model as fact: when it disagrees
     * with the habit notes or earlier coaching, this wins.
     */
    private fun targetCheck(
        rows: List<DailyNutritionRow>,
        targets: DailyTargets?,
        burnByDate: Map<String, Int>,
        isDaily: Boolean,
        label: String
    ): String {
        if (targets == null) return ""
        val logged = rows.filter { it.calories > 0f }
        if (logged.isEmpty()) return ""
        return buildString {
            appendLine("TARGET CHECK for $label — computed exactly from the log; treat it as FACT and never contradict it. " +
                "Protein and fibre are goals to REACH; calories, fat and carbs are LIMITS to stay under.")
            if (isDaily) {
                val r = logged.first()
                val burn = burnByDate[r.date] ?: 0
                val budget = targets.calories + burn
                appendLine("- Calories: ${r.calories.roundToInt()} eaten vs a $budget kcal budget (${targets.calories} base + $burn activity) → ${calorieVerdict(r.calories, budget)}")
                appendLine("- Protein: ${grams(r.protein)} of ${targets.proteinG} g → ${reachVerdict(r.protein, targets.proteinG)}")
                appendLine("- Fibre: ${grams(r.fiber)} of ${targets.fiberG} g → ${reachVerdict(r.fiber, targets.fiberG)}")
                appendLine("- Fat: ${grams(r.fat)} of a ${targets.fatG} g limit → ${limitVerdict(r.fat, targets.fatG)}")
                appendLine("- Carbs: ${grams(r.carbs)} of a ${targets.carbsG} g limit → ${limitVerdict(r.carbs, targets.carbsG)}")
            } else {
                val n = logged.size
                fun avg(pick: (DailyNutritionRow) -> Float) = logged.sumOf { pick(it).toDouble() }.toFloat() / n
                val underBudget = logged.count { it.calories <= targets.calories + (burnByDate[it.date] ?: 0) }
                val avgBudget = logged.sumOf { targets.calories + (burnByDate[it.date] ?: 0) } / n
                appendLine("- Calories: at or under budget on $underBudget of $n logged days; average ${avg { it.calories }.roundToInt()} eaten vs a ${avgBudget} kcal average budget")
                appendLine("- Protein: met on ${logged.count { reached(it.protein, targets.proteinG) }} of $n days; average ${grams(avg { it.protein })} vs ${targets.proteinG} g (${percent(avg { it.protein }, targets.proteinG)})")
                appendLine("- Fibre: met on ${logged.count { reached(it.fiber, targets.fiberG) }} of $n days; average ${grams(avg { it.fiber })} vs ${targets.fiberG} g (${percent(avg { it.fiber }, targets.fiberG)})")
                appendLine("- Fat: within the limit on ${logged.count { it.fat <= targets.fatG }} of $n days; average ${grams(avg { it.fat })} vs ${targets.fatG} g")
                appendLine("- Carbs: within the limit on ${logged.count { it.carbs <= targets.carbsG }} of $n days; average ${grams(avg { it.carbs })} vs ${targets.carbsG} g")
            }
            append("If the habit notes, the analytics brief or your earlier coaching describe a pattern this check " +
                "contradicts (say \"fibre is usually low\" in a period where fibre was met), the check wins — never " +
                "carry an old pattern into a period where the numbers show otherwise.")
        }
    }

    private fun reached(actual: Float, target: Int) = target > 0 && actual >= target

    private fun reachVerdict(actual: Float, target: Int): String {
        if (target <= 0) return "no target set"
        val ratio = actual / target
        val short = (target - actual).roundToInt()
        return when {
            ratio >= 1f -> "MET (${percent(actual, target)})"
            ratio >= 0.9f -> "just under — ${short} g short (${percent(actual, target)}), close rather than a miss"
            ratio >= 0.7f -> "under — ${short} g short (${percent(actual, target)})"
            else -> "well under — ${short} g short (${percent(actual, target)})"
        }
    }

    private fun limitVerdict(actual: Float, limit: Int): String {
        if (limit <= 0) return "no limit set"
        val over = (actual - limit).roundToInt()
        return when {
            actual <= limit -> "within the limit (${percent(actual, limit)})"
            actual <= limit * 1.1f -> "slightly over (+$over g)"
            else -> "over (+$over g, ${percent(actual, limit)})"
        }
    }

    private fun calorieVerdict(eaten: Float, budget: Int): String {
        val diff = (eaten - budget).roundToInt()
        return when {
            diff <= 0 -> "${-diff} kcal under budget"
            diff <= budget * 0.05f -> "$diff kcal over (within 5%)"
            else -> "$diff kcal over budget"
        }
    }

    private fun grams(v: Float) = "${v.roundToInt()} g"

    private fun percent(actual: Float, target: Int) =
        if (target <= 0) "—" else "${(actual / target * 100f).roundToInt()}%"

    /**
     * Which topics the coach's recent FOCUS / WATCH lines kept raising, and whether the numbers moved (2.19, spec 19
     * §4). The measurable facts per day come from the same sources as the rest of the prompt: daily totals, the meals
     * with their times and types, the budget with that day's activity, and the fasting rules.
     */
    internal suspend fun coachTopics(period: String, key: String, to: String, targets: DailyTargets?): List<com.fitpal.app.domain.CoachTopics.Raised> {
        val end = runCatching { LocalDate.parse(to) }.getOrNull() ?: return emptyList()
        val advice = aiReviewRepository.recent(RECENT_POOL)
            .filter { !(it.period == period && it.periodKey == key) }
            .filter { p -> startOf(p.period, p.periodKey)?.let { !it.isAfter(end) } ?: false }
            .sortedByDescending { it.generatedAt }
            .mapNotNull { p ->
                val parsed = ReviewText.parse(p.text)
                val text = listOfNotNull(parsed.focus, parsed.watch).joinToString(" ")
                val day = runCatching { LocalDate.parse(rangeFor(p.period, p.periodKey).to) }.getOrNull()
                if (text.isBlank() || day == null) null else com.fitpal.app.domain.CoachTopics.Advice(day, text)
            }
        if (advice.size < com.fitpal.app.domain.CoachTopics.MIN_TIMES) return emptyList()
        val from = (advice.take(com.fitpal.app.domain.CoachTopics.WINDOW).minOf { it.date }.minusDays(7))
            .let { if (it.isAfter(end.minusDays(7))) end.minusDays(7) else it }.toString()
        val rows = mealRepository.getDailyNutritionRange(from, to).first().associateBy { it.date }
        val meals = coachMeals(mealRepository.getLoggedFoodsInRange(from, to)).groupBy { it.date }
        val activity = activityByDate(from, to)
        val schedule = settingsRepository.fastingSchedule.value
        val grace = settingsRepository.fastingGrace.value.keys
        val bed = settingsRepository.bedMinutes.value
        val lateFrom = (bed - 180).mod(24 * 60)
        val days = rows.keys.mapNotNull { d ->
            val r = rows[d] ?: return@mapNotNull null
            if (r.calories <= 0f) return@mapNotNull null
            val date = runCatching { LocalDate.parse(d) }.getOrNull() ?: return@mapNotNull null
            val dayMeals = meals[d].orEmpty()
            val budget = targets?.calories?.takeIf { it > 0 }?.let { it + (activity[d]?.totalKcal ?: 0) }
            com.fitpal.app.domain.CoachTopics.DayFacts(
                date = date,
                protein = r.protein, fibre = r.fiber, fat = r.fat,
                overBudget = budget?.let { r.calories > it * 1.05f },
                // From three hours before bedtime until 4 AM counts as late.
                lateMeals = dayMeals.count { !it.drinkOnly && minutesBetween(lateFrom, it.minute) < minutesBetween(lateFrom, 4 * 60) },
                snacks = dayMeals.count { it.type.equals("snack", ignoreCase = true) },
                fastBroken = if (schedule.enabled) dayMeals.any { breaksFast(it, schedule, grace) } else null
            )
        }
        val t = com.fitpal.app.domain.CoachTopics.Targets(
            protein = targets?.proteinG ?: 0, fibre = targets?.fiberG ?: 0, fat = targets?.fatG ?: 0
        )
        return com.fitpal.app.domain.CoachTopics.raised(advice, days, t, end)
    }

    /**
     * The coach's memory: the advice from the last few overviews written before this period ended
     * (up to two of the same kind + two others), and the user's answers to the questions they ended
     * with — plus how to use it. Empty when there's no history yet.
     */
    private suspend fun previousCoaching(period: String, key: String, to: String): String {
        val end = runCatching { LocalDate.parse(to) }.getOrNull() ?: return ""
        val past = aiReviewRepository.recent(RECENT_POOL)
            .filter { !(it.period == period && it.periodKey == key) }
            .filter { p -> startOf(p.period, p.periodKey)?.let { !it.isAfter(end) } ?: false }
        val chosen = (past.filter { it.period == period }.take(2) + past.filter { it.period != period }.take(2))
            .sortedByDescending { it.generatedAt }
        // A refresh rewrites this period's overview — but the answer they gave to its question stays.
        val ownAnswer = contextNoteRepository.getFollowUp(period, key)
        if (chosen.isEmpty() && ownAnswer == null) return ""
        // Every recent question, whatever the overview kind — so the coach can see itself circling one theme.
        val asked = past.sortedByDescending { it.generatedAt }.take(RECENT_QUESTIONS).mapNotNull { p ->
            val parsed = ReviewText.parse(p.text)
            val purpose = parsed.questionPurpose?.let { "($it) " } ?: ""
            val answer = contextNoteRepository.getFollowUp(p.period, p.periodKey)
            when {
                answer != null -> "$purpose\"${answer.question}\" → \"${answer.answer}\""
                else -> parsed.question?.let { "$purpose\"$it\" (not answered)" }
            }
        }

        return buildString {
            appendLine("PREVIOUS COACHING (your own earlier overviews for this user, newest first — this is your memory):")
            chosen.forEach { p -> appendLine("- " + describePast(p)) }
            if (ownAnswer != null) {
                appendLine("- An earlier version of THIS overview asked \"${ownAnswer.question}\" → they answered \"${ownAnswer.answer}\".")
            }
            if (asked.isNotEmpty()) {
                appendLine("QUESTIONS YOU ASKED RECENTLY (newest first): ${asked.joinToString("; ")}")
                appendLine("- Never rephrase one of these, and never use the same purpose three times in a row (the purpose " +
                    "is in brackets; older questions have none and were all \"understand\"). If several circle one theme, ask " +
                    "about something else unless it is the top item in WHAT STOOD OUT.")
            }
            appendLine("HOW TO USE THIS MEMORY:")
            appendLine("- Before any new advice, check this period's data against what you advised last time and say " +
                "plainly whether they followed it and whether it showed — point to the food or number that proves it. " +
                "Give real credit for follow-through.")
            appendLine("- WHAT YOU'VE BEEN SAYING is the fact of what you've told them and whether it moved. A topic raised 3+ " +
                "times and NOT MOVING means the approach failed: don't repeat it in new words. Change the approach (and your " +
                "read of why it happens, if the evidence points elsewhere), or let it go for now — and say so in one plain " +
                "sentence. MOVING: credit it and keep going. Never explain again what you've already explained.")
            appendLine("- Use WHAT YOU KNOW ABOUT THIS PERSON to understand them: tailor your advice to their real situation, " +
                "the triggers that apply and what has helped them before. When this period matches a pattern you know, " +
                "connect it and suggest what fits their life. Read their answers for the context behind them, not word " +
                "for word, and never contradict them.")
            append("- Never quote them back (\"you said…\", \"yesterday you mentioned…\") and don't carry on a conversation: " +
                "your QUESTION is always about THIS period, never a follow-up to their last answer. A check question asks " +
                "whether something you're trying happened this period — that's allowed.")
        }
    }

    private suspend fun describePast(p: PastReview): String {
        val parsed = ReviewText.parse(p.text)
        val said = buildList {
            parsed.focus?.let { add("you advised \"$it\"") }
            parsed.watch?.let { add("you flagged \"$it\"") }
        }.ifEmpty { listOf("you wrote: \"${parsed.prose.replace('\n', ' ').take(240).trim()}…\"") }
        val answer = contextNoteRepository.getFollowUp(p.period, p.periodKey)
        val exchange = when {
            answer != null -> " You asked \"${answer.question}\" → they answered \"${answer.answer}\"."
            parsed.question != null -> " You asked \"${parsed.question}\" (not answered)."
            else -> ""
        }
        return "${pastLabel(p.period, p.periodKey)}: ${said.joinToString("; ")}.$exchange"
    }

    private fun pastLabel(period: String, key: String): String = runCatching {
        when (period) {
            "weekly" -> {
                val start = LocalDate.parse(key)
                "Weekly overview, ${start.format(DateTimeFormatter.ofPattern("d MMM"))}–" +
                    start.plusDays(6).format(DateTimeFormatter.ofPattern("d MMM"))
            }
            "monthly" -> "Monthly overview, " + YearMonth.parse(key).atDay(1).format(DateTimeFormatter.ofPattern("MMMM yyyy"))
            else -> "Daily overview, " + LocalDate.parse(key).format(DateTimeFormatter.ofPattern("EEE d MMM"))
        }
    }.getOrDefault("$period overview ($key)")

    private fun startOf(period: String, key: String): LocalDate? = runCatching {
        if (period == "monthly") YearMonth.parse(key).atDay(1) else LocalDate.parse(key)
    }.getOrNull()

    /**
     * Split a trailing "HABITS:" line off the review: (review-for-user, new-habit-notes-or-null).
     * Anchored to the start of a line (and takes the LAST such line) so an in-prose "…your habits:"
     * can't truncate the review the user sees.
     */
    private fun splitHabits(text: String): Pair<String, String?> {
        val lines = text.lines()
        val idx = lines.indexOfLast { it.trimStart().startsWith("HABITS:", ignoreCase = true) }
        if (idx < 0) return text to null
        val before = lines.subList(0, idx).joinToString("\n").trimEnd()
        val habits = lines.subList(idx, lines.size).joinToString("\n").substringAfter(":").trim()
        return before to habits.ifBlank { null }
    }

    /** A human, absolute label for the reviewed period — so the coach never says a stale "today". */
    private fun reviewLabelFor(period: String, from: String, to: String, isDaily: Boolean): String = runCatching {
        when {
            isDaily -> LocalDate.parse(to).format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy"))
            period.equals("weekly", ignoreCase = true) ->
                "the week of ${LocalDate.parse(from).format(DateTimeFormatter.ofPattern("d MMM"))} – " +
                    LocalDate.parse(to).format(DateTimeFormatter.ofPattern("d MMM yyyy"))
            else -> LocalDate.parse(from).format(DateTimeFormatter.ofPattern("MMMM yyyy"))
        }
    }.getOrDefault(to)

    private data class Range(val from: String, val to: String, val totalDays: Int)

    private fun rangeFor(period: String, key: String): Range = when (period) {
        "weekly" -> {
            val start = parseDateOr(key, LocalDate.now().minusDays(6))
            Range(start.format(isoFormat), start.plusDays(6).format(isoFormat), 7)
        }
        "monthly" -> {
            val ym = parseMonthOr(key, YearMonth.now())
            Range(ym.atDay(1).format(isoFormat), ym.atEndOfMonth().format(isoFormat), ym.lengthOfMonth())
        }
        else -> {
            val d = parseDateOr(key, LocalDate.now())
            Range(d.format(isoFormat), d.format(isoFormat), 1)
        }
    }

    private fun parseDateOr(s: String, fallback: LocalDate): LocalDate =
        try { LocalDate.parse(s) } catch (e: Exception) { fallback }

    private fun parseMonthOr(s: String, fallback: YearMonth): YearMonth =
        try { YearMonth.parse(s) } catch (e: Exception) { fallback }

    private companion object {
        /** How many recent overviews to look through when picking the coach's memory. */
        const val RECENT_POOL = 12
        /** How many of the coach's recent questions it's shown, so it stops asking about one theme. */
        const val RECENT_QUESTIONS = 6

        // ---- What stood out ----
        /** Smaller than this isn't a meal worth flagging (a coffee, a piece of fruit). */
        const val MIN_MEAL_KCAL = 150f
        /** With no calorie target set, a meal this big is flagged. */
        const val BIG_MEAL_NO_TARGET = 1200f
        /** A day this far over its budget (share of the budget) is flagged. */
        const val OVER_BUDGET_SHARE = 0.05f
        /** "Late": within this long before bedtime… */
        const val LATE_BEFORE_BED_MIN = 120
        /** …or up to this long after it. */
        const val AFTER_BED_MIN = 240
        const val MAX_LISTED_DAYS = 6
    }
}

private fun minuteOfDay(epochMillis: Long): Int =
    java.time.Instant.ofEpochMilli(epochMillis).atZone(java.time.ZoneId.systemDefault()).let { it.hour * 60 + it.minute }

/** Minutes forward from [fromMin] to [toMin] on the clock (0–1439), wrapping past midnight. */
private fun minutesBetween(fromMin: Int, toMin: Int): Int = (toMin - fromMin).mod(24 * 60)
