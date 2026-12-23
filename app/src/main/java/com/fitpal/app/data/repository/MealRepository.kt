package com.fitpal.app.data.repository

import com.fitpal.app.data.local.MealJson
import com.fitpal.app.data.local.dao.DailyMicros
import com.fitpal.app.data.local.dao.DailyNutritionRow
import com.fitpal.app.data.local.dao.DailyWaterRow
import com.fitpal.app.data.local.dao.DailyWaterSplit
import com.fitpal.app.data.local.dao.DistinctLoggedFood
import com.fitpal.app.data.local.dao.LoggedFoodRow
import com.fitpal.app.data.local.dao.MealLogDao
import com.fitpal.app.data.local.dao.MealLogItemWithType
import com.fitpal.app.data.local.entity.MealLogEntity
import com.fitpal.app.data.local.entity.MealLogItemEntity
import com.fitpal.app.domain.DietaryTally
import com.fitpal.app.domain.model.DetectedFood
import com.fitpal.app.domain.model.DietaryRuleKind
import com.fitpal.app.domain.model.Ingredient
import com.fitpal.app.domain.model.asDrinkPart
import com.fitpal.app.domain.model.LogDecision
import com.fitpal.app.domain.model.MealInsights
import com.fitpal.app.domain.model.Micronutrients
import com.fitpal.app.domain.model.MealTypes
import com.fitpal.app.domain.model.NutritionInfo
import com.fitpal.app.domain.model.TimeSource
import com.fitpal.app.domain.model.totalCaffeineOf
import com.fitpal.app.ml.AiSource
import com.fitpal.app.ml.DietaryClassifier
import com.fitpal.app.ml.NutrientCheckWorker
import com.fitpal.app.ml.NutrientFiller
import com.fitpal.app.ml.RuleFood
import com.fitpal.app.ml.RuleTagging
import com.fitpal.app.reminder.DietaryNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The facts about a meal being logged beyond its foods — when it was eaten, the situation tags, and
 * what the fasting check decided. Every logging path passes one (defaults = "now, untagged").
 */
data class MealLogMeta(
    /** When it was eaten (epoch millis); null = now (or now's clock time when logging another day). */
    val eatenAt: Long? = null,
    val timeSource: TimeSource = TimeSource.LOGGED,
    /** Situation tags, already joined (see [com.fitpal.app.domain.model.MealContext.format]). */
    val context: String? = null,
    /**
     * Every tag chosen on the screen, both rows; split into situation and feelings when the meal is
     * written, by the user's lists (2.18). Wins over [context] when not empty.
     */
    val tags: Set<String> = emptySet(),
    /** "Log anyway" during a fast — see [MealLogEntity.loggedDuringFast]. */
    val loggedDuringFast: Boolean = false,
    /** The whole meal's own name, when the user gave it one before logging ([MealLogEntity.name]). */
    val name: String? = null,
    /** The planner's meal this log comes from ([MealLogEntity.plannedMealId]). */
    val plannedMealId: Long? = null
)

/**
 * Build the [MealLogMeta] for a log from what the screen holds: the chosen meal time, the fasting
 * check's decision (a pass spent on a time wins over the screen's time), and the situation tags.
 */
fun mealLogMeta(
    logDate: LocalDate,
    eatenAt: com.fitpal.app.domain.model.EatenAt,
    decision: LogDecision = LogDecision.NONE,
    tags: Set<String> = emptySet()
): MealLogMeta {
    val time = decision.overrideTime ?: eatenAt.time
    val source = when {
        decision.overrideTime != null -> TimeSource.MANUAL
        eatenAt.time != null -> eatenAt.source
        else -> TimeSource.LOGGED
    }
    return MealLogMeta(
        eatenAt = time?.let { com.fitpal.app.domain.model.EatenAt(it).epochMillis(logDate) },
        timeSource = source,
        context = com.fitpal.app.domain.model.MealContext.format(tags),
        tags = tags,
        loggedDuringFast = decision.loggedDuringFast
    )
}

@Singleton
class MealRepository @Inject constructor(
    private val mealLogDao: MealLogDao,
    private val settingsRepository: SettingsRepository,
    private val insightsCacheDao: com.fitpal.app.data.local.dao.InsightsCacheDao,
    private val dietaryClassifier: DietaryClassifier,
    private val dietaryNotifier: DietaryNotifier,
    private val nutrientFiller: NutrientFiller,
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context
) {
    private val dateFormat = DateTimeFormatter.ISO_LOCAL_DATE

    /**
     * Follow-up work a log kicks off but must not wait for (the AI refining its food-rule tags). The
     * repository's own scope, so leaving the logging screen doesn't cancel it.
     */
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun todayString(): String = LocalDate.now().format(dateFormat)

    /**
     * The eaten time for a meal logged to [logDate] with no time given: right now for today, else
     * now's clock time on that day (so the stored instant belongs to the day it's filed under).
     */
    private fun defaultTimestamp(logDate: String): Long {
        val now = LocalDateTime.now()
        val day = runCatching { LocalDate.parse(logDate) }.getOrNull() ?: return System.currentTimeMillis()
        if (day == now.toLocalDate()) return System.currentTimeMillis()
        return day.atTime(now.toLocalTime()).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    /** Epoch millis for [time] on [logDate] (the meal-time pickers work in local clock time). */
    fun timestampFor(logDate: String, time: LocalTime): Long {
        val day = runCatching { LocalDate.parse(logDate) }.getOrNull() ?: LocalDate.now()
        return day.atTime(time.withSecond(0).withNano(0)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    // ---- Background AI overview (generated by InsightsWorker after each log) ----

    /** All items of a logged meal (one-shot), for the background overview generator. */
    suspend fun itemsForMeal(mealLogId: Long): List<MealLogItemEntity> = mealLogDao.getItemsForMeal(mealLogId)

    /** A cached AI overview for a food signature, or null if never generated. */
    suspend fun cachedInsights(signature: String): com.fitpal.app.data.local.entity.FoodInsightsCacheEntity? =
        insightsCacheDao.getBySignature(signature)

    /** Remember a food signature's AI overview so the same food reuses it instead of regenerating. */
    suspend fun cacheInsights(signature: String, insightsJson: String) =
        insightsCacheDao.upsert(
            com.fitpal.app.data.local.entity.FoodInsightsCacheEntity(signature, insightsJson, System.currentTimeMillis())
        )

    /** Enqueue the background overview generation for a just-logged meal (survives leaving the app). */
    private fun enqueueInsights(mealLogId: Long) {
        val request = androidx.work.OneTimeWorkRequestBuilder<com.fitpal.app.ml.InsightsWorker>()
            .setInputData(androidx.work.workDataOf(com.fitpal.app.ml.InsightsWorker.KEY_MEAL_LOG_ID to mealLogId))
            .build()
        androidx.work.WorkManager.getInstance(appContext)
            .enqueueUniqueWork("insights_$mealLogId", androidx.work.ExistingWorkPolicy.KEEP, request)
    }

    fun getMealsForDate(date: String): Flow<List<MealLogEntity>> =
        mealLogDao.getMealsForDate(date)

    fun getItemsForDate(date: String): Flow<List<MealLogItemEntity>> =
        mealLogDao.getAllItemsForDate(date)

    /** Today's items tagged with their meal category, for grouped display. */
    fun getItemsWithTypeForDate(date: String): Flow<List<MealLogItemWithType>> =
        mealLogDao.getItemsWithTypeForDate(date)

    /** The meal category for right now, per the user's configurable meal-time windows (#3). */
    fun defaultMealType(): String = settingsRepository.mealTypeForNow()

    /**
     * Get today's nutritional totals as a live-updating flow.
     */
    fun getDailyNutrition(date: String): Flow<NutritionInfo> = combine(
        mealLogDao.getTotalCaloriesForDate(date),
        mealLogDao.getTotalProteinForDate(date),
        mealLogDao.getTotalFatForDate(date),
        mealLogDao.getTotalCarbsForDate(date),
        mealLogDao.getTotalFiberForDate(date)
    ) { cal, pro, fat, carb, fib ->
        NutritionInfo(calories = cal, protein = pro, fat = fat, carbs = carb, fiber = fib)
    }

    /** Per-day energy, protein, carbs and sodium — the weight breakdown's inputs (spec 20 §1). */
    fun getDailyBodyRange(from: String, to: String): Flow<List<com.fitpal.app.data.local.dao.DailyBodyRow>> =
        mealLogDao.getDailyBodyRange(from, to)

    /** Daily micronutrient totals (all seven in one query). */
    fun getDailyMicros(date: String): Flow<DailyMicros> =
        mealLogDao.getDailyMicrosForDate(date)

    /** Summed micronutrients across a date range — analytics deficiency breakdown. */
    fun getMicrosForRange(from: String, to: String): Flow<DailyMicros> =
        mealLogDao.getMicrosForRange(from, to)

    /** Per-day nutrition rows for a date range — drives analytics charts. */
    fun getDailyNutritionRange(from: String, to: String): Flow<List<DailyNutritionRow>> =
        mealLogDao.getDailyNutritionRange(from, to)

    /** Every logged food in a date range (name + calories + day) — so the AI review sees the meals. */
    suspend fun getLoggedFoodsInRange(from: String, to: String): List<LoggedFoodRow> =
        mealLogDao.getLoggedFoodsInRange(from, to)

    /** Protein summed per meal category over a range (+ days seen) — protein-distribution analysis. */
    suspend fun getProteinByMealTypeInRange(from: String, to: String): List<com.fitpal.app.data.local.dao.MealTypeProteinRow> =
        mealLogDao.getProteinByMealTypeInRange(from, to)

    /** Macros already eaten on [date] before [beforeTs] — "the day so far" for the meal coaching tip. */
    suspend fun macrosBefore(date: String, beforeTs: Long): com.fitpal.app.data.local.dao.MacroSums =
        mealLogDao.getMacrosBefore(date, beforeTs)

    /** Live item row — lets the detail screen show the AI overview the moment the background worker writes it. */
    fun observeItem(itemId: Long): Flow<MealLogItemEntity?> = mealLogDao.observeItemById(itemId)

    /** Each non-water meal's (day, log time) in a range — the fasting-adherence heatmap's raw data. */
    fun getMealTimesInRange(from: String, to: String): Flow<List<com.fitpal.app.data.local.dao.MealTimeRow>> =
        mealLogDao.getMealTimesInRange(from, to)

    /** The day's meals with eaten times — the Fasting page's "today's meals". */
    fun getMealsForDay(date: String): Flow<List<com.fitpal.app.data.local.dao.DayMealRow>> =
        mealLogDao.getMealsForDay(date)

    /** Per-day water totals for a date range — analytics water chart. */
    fun getDailyWaterRange(from: String, to: String): Flow<List<DailyWaterRow>> =
        mealLogDao.getDailyWaterRange(from, to)

    /** Per-day water split into clear drinks vs. water from food. */
    fun getDailyWaterSplitRange(from: String, to: String): Flow<List<DailyWaterSplit>> =
        mealLogDao.getDailyWaterSplitRange(from, to)

    /** Days (newest first) the user logged real food — for the streak. */
    fun getLoggedDatesDesc(): Flow<List<String>> = mealLogDao.getLoggedDatesDesc()

    /** Recently logged distinct foods (newest first) — the Add screen's one-tap "Your usuals" row. */
    fun recentDistinctFoods(limit: Int = 12): Flow<List<MealLogItemEntity>> =
        mealLogDao.getRecentDistinctItems(limit)

    /** Every distinct food ever logged (real food only) — the global search's food source. */
    fun distinctLoggedFoods(): Flow<List<DistinctLoggedFood>> = mealLogDao.getDistinctLoggedFoods()

    /**
     * Re-log a previously logged item as a fresh one-food meal (one tap from "Your usuals"). Uses
     * the saved ingredient breakdown when present so it re-logs as the same composite dish, else
     * rebuilds a single ingredient from the item's totals.
     */
    suspend fun quickLogRecent(
        item: MealLogItemEntity,
        mealType: String,
        date: String? = null,
        meta: MealLogMeta = MealLogMeta()
    ): Long {
        val ingredients = ingredientsForItem(item).ifEmpty { listOf(itemAsIngredient(item)) }
        val food = DetectedFood(
            label = item.name,
            confidence = 1f,
            boundingBox = android.graphics.RectF(),
            estimatedGrams = item.grams,
            ingredients = ingredients,
            isDrink = item.isDrink
        )
        return logMeal(listOf(food), mealType, date = date, meta = meta)
    }

    /** Rebuild a single per-100g ingredient from a logged item that has no saved breakdown. */
    private fun itemAsIngredient(item: MealLogItemEntity): Ingredient {
        val g = item.grams.takeIf { it > 0f } ?: 100f
        val f = 100f / g
        return Ingredient(
            name = item.name,
            grams = item.grams,
            caloriesPer100g = item.calories * f,
            proteinPer100g = item.protein * f,
            fatPer100g = item.fat * f,
            carbsPer100g = item.carbs * f,
            fiberPer100g = item.fiber * f,
            waterMlPer100g = item.waterMl * f,
            isDrink = item.isDrink,
            microsPer100g = Micronutrients(
                vitaminAMcg = item.vitaminA * f,
                vitaminCMg = item.vitaminC * f,
                vitaminDMcg = item.vitaminD * f,
                calciumMg = item.calcium * f,
                ironMg = item.iron * f,
                potassiumMg = item.potassium * f,
                sodiumMg = item.sodium * f,
                vitaminB12Mcg = item.vitaminB12 * f,
                folateMcg = item.folate * f,
                vitaminB6Mg = item.vitaminB6 * f,
                magnesiumMg = item.magnesium * f,
                zincMg = item.zinc * f,
                vitaminEMg = item.vitaminE * f
            )
        )
    }

    /**
     * Log a list of detected foods as a meal (e.g. everything on the plate).
     */
    suspend fun logMeal(
        foods: List<DetectedFood>,
        mealType: String,
        photoPath: String? = null,
        insights: MealInsights? = null,
        date: String? = null,
        source: AiSource? = null,
        meta: MealLogMeta = MealLogMeta()
    ): Long {
        val logDate = date ?: todayString()
        val mealLog = newMealLog(logDate, mealType, meta)
        // Fill any gaps we already know the answer to (a database food checked before) — instant,
        // offline; whatever's still unknown is queued for the background check below.
        val filledFoods = foods.map { it.copy(ingredients = nutrientFiller.applyCached(it.ingredients)) }
        // Carry the meal's AI analysis onto each item so opening it later shows the
        // saved review instead of regenerating.
        val insightsJson = insights?.let { MealJson.encodeInsights(it) }
        val insightsAt = if (insights != null) System.currentTimeMillis() else 0L
        // Tag each item with the dietary-rule categories it counts toward (dessert / fried / drink) —
        // instantly, from what's already known; the AI refines them right after the save.
        val ruleTags = quickTagsFor(filledFoods.map { food -> RuleFood(food.label, food.ingredients.map { it.name }) })
        val items = filledFoods.mapIndexed { index, food ->
            val micros = food.totalMicros
            MealLogItemEntity(
                mealLogId = 0, // set by DAO
                name = food.label,
                grams = food.totalGrams,
                calories = food.totalCalories,
                protein = food.totalProtein,
                fat = food.totalFat,
                carbs = food.totalCarbs,
                fiber = food.totalFiber,
                isDrink = food.isDrink,
                // Count water from every source — drinks AND watery foods (fruit, soup…).
                waterMl = food.totalWaterMl,
                drinkWaterMl = food.drinkWaterMl,
                vitaminA = micros.vitaminAMcg,
                vitaminC = micros.vitaminCMg,
                vitaminD = micros.vitaminDMcg,
                calcium = micros.calciumMg,
                iron = micros.ironMg,
                potassium = micros.potassiumMg,
                sodium = micros.sodiumMg,
                vitaminB12 = micros.vitaminB12Mcg,
                folate = micros.folateMcg,
                vitaminB6 = micros.vitaminB6Mg,
                magnesium = micros.magnesiumMg,
                zinc = micros.zincMg,
                vitaminE = micros.vitaminEMg,
                photoPath = photoPath,
                // Keep the ingredient breakdown so the detail screen can show/edit it (with each part's
                // food/drink flag made consistent with the dish).
                ingredientsJson = MealJson.encodeIngredients(food.drinkAwareIngredients),
                insightsJson = insightsJson,
                insightsGeneratedAt = insightsAt,
                aiSource = source?.storedName,
                aiModel = source?.model,
                ruleTags = DietaryRuleKind.tagsToDb(ruleTags[index].kinds),
                ruleParts = DietaryTally.partsToDb(ruleTags[index].parts),
                caffeineMg = food.totalCaffeineMg
            )
        }
        val mealLogId = mealLogDao.logMealWithItems(mealLog, items)
        enqueueInsights(mealLogId)
        maybeEnqueueNutrientCheck(mealLogId, filledFoods.flatMap { it.ingredients })
        maybeNotifyDietary(logDate)
        refineRuleTagsLater(mealLogId, logDate)
        return mealLogId
    }

    /**
     * Log a list of individual food items as one meal.
     * Used by Manual Entry and Describe-to-AI, where each item is a single ingredient.
     */
    suspend fun logItems(
        items: List<Ingredient>,
        mealType: String,
        date: String? = null,
        meta: MealLogMeta = MealLogMeta()
    ): Long {
        val logDate = date ?: todayString()
        val mealLog = newMealLog(logDate, mealType, meta)
        val filled = nutrientFiller.applyCached(items)
        val ruleTags = quickTagsFor(filled.map { RuleFood(it.name) })
        val logItems = filled.mapIndexed { index, ingredient ->
            val m = ingredient.micros
            MealLogItemEntity(
                mealLogId = 0, // set by DAO
                name = ingredient.name,
                grams = ingredient.grams,
                calories = ingredient.calories,
                protein = ingredient.protein,
                fat = ingredient.fat,
                carbs = ingredient.carbs,
                fiber = ingredient.fiber,
                isDrink = ingredient.isDrink,
                waterMl = ingredient.waterMl,
                drinkWaterMl = if (ingredient.isDrink) ingredient.waterMl else 0f,
                vitaminA = m.vitaminAMcg,
                vitaminC = m.vitaminCMg,
                vitaminD = m.vitaminDMcg,
                calcium = m.calciumMg,
                iron = m.ironMg,
                potassium = m.potassiumMg,
                sodium = m.sodiumMg,
                vitaminB12 = m.vitaminB12Mcg,
                folate = m.folateMcg,
                vitaminB6 = m.vitaminB6Mg,
                magnesium = m.magnesiumMg,
                zinc = m.zincMg,
                vitaminE = m.vitaminEMg,
                // Store the item itself as its single ingredient so the detail editor works.
                ingredientsJson = MealJson.encodeIngredients(listOf(ingredient)),
                ruleTags = DietaryRuleKind.tagsToDb(ruleTags[index].kinds),
                caffeineMg = ingredient.caffeineMg
            )
        }
        val mealLogId = mealLogDao.logMealWithItems(mealLog, logItems)
        enqueueInsights(mealLogId)
        maybeEnqueueNutrientCheck(mealLogId, filled)
        maybeNotifyDietary(logDate)
        refineRuleTagsLater(mealLogId, logDate)
        return mealLogId
    }

    /** The meal row for a new log, carrying its eaten time, tags and fasting outcome. */
    private fun newMealLog(logDate: String, mealType: String, meta: MealLogMeta): MealLogEntity {
        val (context, feelings) = if (meta.tags.isNotEmpty()) tagColumns(meta.tags) else meta.context to null
        return newMealLogRow(logDate, mealType, meta, context, feelings)
    }

    /** A meal's tag set as its two columns: (situation tags, feelings), each joined in the user's order. */
    fun tagColumns(tags: Set<String>): Pair<String?, String?> {
        val lists = settingsRepository.tagSettings.value
        val (situation, feelings) = lists.split(tags)
        return com.fitpal.app.domain.model.MealContext.format(situation, lists.situation.map { it.name }) to
            com.fitpal.app.domain.model.MealContext.format(feelings, lists.feelings.map { it.name })
    }

    /** Set every tag on a whole meal (both rows) — the meal page's "When and where" panel. */
    suspend fun updateMealTags(mealLogId: Long, tags: Set<String>) {
        val (context, feelings) = tagColumns(tags)
        mealLogDao.updateMealTags(mealLogId, context, feelings)
    }

    private fun newMealLogRow(logDate: String, mealType: String, meta: MealLogMeta, context: String?, feelings: String?) = MealLogEntity(
        date = logDate,
        mealType = mealType,
        context = context,
        feelings = feelings,
        timestamp = meta.eatenAt ?: defaultTimestamp(logDate),
        timeSource = if (meta.eatenAt == null) null else meta.timeSource.dbValue,
        loggedDuringFast = meta.loggedDuringFast,
        name = meta.name?.trim()?.takeIf { it.isNotEmpty() },
        plannedMealId = meta.plannedMealId
    )

    // ---- Filling database foods' gaps (fibre, vitamins, caffeine…) — see NutrientFiller ----

    /** Queue the background nutrient check when anything just logged still has a gap to fill. */
    private suspend fun maybeEnqueueNutrientCheck(mealLogId: Long, ingredients: List<Ingredient>) {
        if (!nutrientFiller.isConfigured()) return
        val caffeineOn = settingsRepository.caffeineSettings.value.enabled
        val needed = ingredients.any { nutrientFiller.needOf(it, caffeineOn) != NutrientFiller.Need.NONE }
        if (needed) runCatching { NutrientCheckWorker.enqueue(appContext, mealLogId) }
    }

    /**
     * The background check for one logged meal: ask the quick AI about every ingredient that still
     * has gaps (database foods: their zero fields + caffeine; anything else: caffeine, while the
     * tracker is on), cache the answers per food, and rewrite the items with the filled values —
     * only zeros are ever filled. Returns true when there's nothing (more) to do, false when the AI
     * couldn't run and it's worth retrying later.
     */
    suspend fun fillNutrientGaps(mealLogId: Long): Boolean {
        val items = mealLogDao.getItemsForMeal(mealLogId)
        // Nothing to do, or no way to ever do it (online AI off / no key) — don't keep retrying.
        if (items.isEmpty() || !nutrientFiller.isConfigured()) return true
        val caffeineOn = settingsRepository.caffeineSettings.value.enabled

        class Plan(val item: MealLogItemEntity, val ingredients: List<Ingredient>, val legacy: Boolean)
        val plans = items.mapNotNull { item ->
            val ings = ingredientsForItem(item)
            when {
                ings.isNotEmpty() -> Plan(item, nutrientFiller.applyCached(ings), legacy = false)
                // An older entry with no breakdown: only its caffeine can be checked, by name.
                caffeineOn && item.caffeineMg == null && item.calories >= 0f ->
                    Plan(item, listOf(itemAsIngredient(item).copy(caffeineMgPer100g = null)), legacy = true)
                else -> null
            }
        }
        val targets = plans.flatMap { plan ->
            plan.ingredients.mapNotNull { ing ->
                val need = nutrientFiller.needOf(ing, caffeineOn)
                nutrientFiller.targetFor(ing, plan.item.isDrink || ing.isDrink, need)
            }
        }
        val answers = if (targets.isEmpty()) emptyMap() else nutrientFiller.check(targets) ?: return false

        plans.forEach { plan ->
            // Re-apply from the cache (now holding the fresh answers) so every ingredient that shares
            // a food — or was answered in an earlier run — is filled the same way.
            val filled = nutrientFiller.applyCached(plan.ingredients)
            if (plan.legacy) {
                filled.first().caffeineMg?.let { mealLogDao.updateItemCaffeine(plan.item.id, it) }
            } else if (filled != ingredientsForItem(plan.item)) {
                updateItemIngredients(plan.item.id, filled)
            }
        }
        // Done when every target got an answer; otherwise leave the rest for a retry.
        return targets.all { answers.containsKey(it.key) }
    }

    /**
     * When the caffeine tracker is switched on: queue the caffeine check for the last two days'
     * meals that don't know their caffeine yet, so "in your body now" is right from the start.
     */
    suspend fun backfillCaffeine() {
        if (!nutrientFiller.isConfigured()) return
        val from = LocalDate.now().minusDays(1).format(dateFormat)
        mealLogDao.getMealLogIdsMissingCaffeine(from, todayString()).forEach { id ->
            runCatching { NutrientCheckWorker.enqueue(appContext, id) }
        }
    }

    /**
     * One-time repair: foods logged from the built-in database before it carried fibre were saved with
     * 0 g (an apple's 2.4 g/100 g simply missing), and stayed that way whenever the online check
     * couldn't run. Give each such ingredient its shipped fibre and recompute the item. Only a 0 is
     * ever filled, so anything the user or the check already set is left alone. Returns items fixed.
     */
    suspend fun backfillSeedFiber(): Int {
        var fixed = 0
        mealLogDao.getItemsWithSeedIngredients().forEach { item ->
            val ingredients = ingredientsForItem(item)
            val filled = ingredients.map { ing ->
                val shipped = ing.sourceFoodId?.let { com.fitpal.app.data.local.FoodSeedData.fiberFor(it) }
                if (shipped == null || ing.fiberPer100g != 0f) ing
                else ing.copy(fiberPer100g = if (ing.carbsPer100g > 0f) shipped.coerceAtMost(ing.carbsPer100g) else shipped)
            }
            if (filled != ingredients) {
                updateItemIngredients(item.id, filled)
                fixed++
            }
        }
        return fixed
    }

    /** Logged items with their caffeine + eaten time over [from]..[to] — the caffeine tracker's data. */
    fun caffeineRowsInRange(from: String, to: String): Flow<List<com.fitpal.app.data.local.dao.CaffeineRow>> =
        mealLogDao.getCaffeineRowsInRange(from, to)

    // ---- Meal time (when it was eaten) ----

    /**
     * Move a logged meal to a new eaten time on its own day — the post-log time editor. Free by
     * design: it never spends or refunds an "ate earlier" pass, and a "log anyway" meal keeps
     * breaking its day's fast wherever its time goes (see [MealLogEntity.loggedDuringFast]).
     */
    suspend fun updateMealTime(mealLogId: Long, time: LocalTime) {
        val date = mealLogDao.getMealDate(mealLogId) ?: return
        mealLogDao.updateMealTime(mealLogId, timestampFor(date, time), TimeSource.MANUAL.dbValue)
    }

    /**
     * Move a logged meal to [date], keeping its clock time (the 1 Dec review, #6). Everything counted per day
     * (totals, food limits, water, caffeine, fasting verdicts) follows, since it's all read from the meal's day.
     * Like a time edit it's free: no pass is spent or refunded, a "Log anyway" flag stays on the meal, and the
     * coach's note stays (the user's choice). Returns the day it was on, for Undo; null if the meal is gone.
     */
    suspend fun moveMealToDate(mealLogId: Long, date: LocalDate): LocalDate? {
        val from = mealLogDao.getMealDate(mealLogId) ?: return null
        val meal = mealLogDao.getMealLogById(mealLogId) ?: return null
        val clock = java.time.Instant.ofEpochMilli(meal.timestamp).atZone(ZoneId.systemDefault()).toLocalTime()
        val to = date.toString()
        if (to == from) return runCatching { LocalDate.parse(from) }.getOrNull()
        mealLogDao.moveMeal(mealLogId, to, timestampFor(to, clock))
        maybeNotifyDietary(to)
        return runCatching { LocalDate.parse(from) }.getOrNull()
    }

    // ---- Dietary rules: tagging, live totals, and the over-limit notification ----

    private fun enabledRuleKinds(): Set<DietaryRuleKind> =
        settingsRepository.dietaryRules.value.filter { it.enabled }.map { it.kind }.toSet()

    /**
     * Classify [names] into their enabled dietary-rule categories (empty when no rules are on) with no
     * network: the AI's remembered answer for a food, else the keyword match. Saving a meal used to
     * wait on an online classify here — on a slow connection that held "Saving…" for up to a minute.
     */
    private fun quickTagsFor(foods: List<RuleFood>): List<RuleTagging> {
        val enabled = enabledRuleKinds()
        if (enabled.isEmpty() || foods.isEmpty()) return foods.map { RuleTagging(emptySet()) }
        return runCatching { dietaryClassifier.quickTagging(foods, enabled) }
            .getOrElse { foods.map { RuleTagging(emptySet()) } }
    }

    /**
     * After a log is saved: ask the AI about its foods in the background and rewrite any tag it
     * disagrees with — and, for a dish, which of its ingredients are the part that counts (a little
     * fried food in a big dish counts only that part, see [DietaryTally]). The tally is worked out from
     * the tags, so the Home rings correct themselves a moment later; then the over-limit notification
     * gets another look, since the refined tags may cross a limit the instant ones didn't. Fails
     * quiet — the instant tags simply stay.
     */
    private fun refineRuleTagsLater(mealLogId: Long, logDate: String) {
        val enabled = enabledRuleKinds()
        if (enabled.isEmpty()) return
        backgroundScope.launch {
            runCatching {
                val items = mealLogDao.getItemsForMeal(mealLogId)
                if (items.isEmpty()) return@runCatching
                val foods = items.map { item -> RuleFood(item.name, ingredientsForItem(item).map { it.name }) }
                val tagging = dietaryClassifier.tagItems(foods, enabled)
                var changed = false
                items.forEachIndexed { i, item ->
                    val refined = tagging.getOrElse(i) { RuleTagging(emptySet()) }
                    val tags = DietaryRuleKind.tagsToDb(refined.kinds)
                    val parts = DietaryTally.partsToDb(refined.parts)
                    if (tags != item.ruleTags || parts != item.ruleParts) {
                        mealLogDao.updateItemRuleTagging(item.id, tags, parts)
                        changed = true
                    }
                }
                if (changed) maybeNotifyDietary(logDate)
            }
        }
    }

    /** After a log lands on today, notify (once/day) for any enabled rule whose cap was just passed. */
    private suspend fun maybeNotifyDietary(logDate: String) {
        if (logDate != todayString()) return
        val rules = settingsRepository.dietaryRules.value.filter { it.enabled && it.notify }
        if (rules.isEmpty()) return
        val items = mealLogDao.getItemsForDateOnce(logDate)
        rules.forEach { rule ->
            val consumed = DietaryTally.countedKcal(items, rule.kind).toInt()
            if (rule.dailyLimitKcal in 1..consumed && !settingsRepository.isDietaryNotifiedToday(rule.kind)) {
                dietaryNotifier.notifyLimitReached(rule.kind, consumed, rule.dailyLimitKcal)
                settingsRepository.markDietaryNotified(rule.kind)
            }
        }
    }

    /** Live total calories on [date] counting toward one dietary rule — drives the Home rings. */
    fun dietaryConsumedForDate(date: String, kind: DietaryRuleKind): Flow<Float> =
        mealLogDao.getTaggedItemsInRange(date, date, kind.likePattern)
            .map { rows -> DietaryTally.countedKcal(rows.map { it.item }, kind) }

    /** Calories per day counting toward one dietary rule over [from]..[to] — the food-limits page's week. */
    fun dietaryConsumedByDay(from: String, to: String, kind: DietaryRuleKind): Flow<List<com.fitpal.app.data.local.dao.DailyTaggedRow>> =
        mealLogDao.getTaggedItemsInRange(from, to, kind.likePattern).map { rows ->
            rows.groupBy { it.date }.map { (date, dayRows) ->
                com.fitpal.app.data.local.dao.DailyTaggedRow(date, DietaryTally.countedKcal(dayRows.map { it.item }, kind))
            }.sortedBy { it.date }
        }

    /**
     * Correct an item's food-limit tags by hand ("this isn't dessert"). The tally is worked out from the
     * tags, so every total that counts the item follows on its own.
     */
    suspend fun setItemRuleTags(itemId: Long, kinds: Set<DietaryRuleKind>) =
        mealLogDao.updateItemRuleTags(itemId, DietaryRuleKind.tagsToDb(kinds))

    /** One-shot per-rule consumed totals for [date] — used by the pre-log gate. */
    suspend fun dietaryConsumedTodayOnce(date: String): Map<DietaryRuleKind, Int> {
        val items = mealLogDao.getItemsForDateOnce(date)
        return DietaryRuleKind.entries.associateWith { kind -> DietaryTally.countedKcal(items, kind).toInt() }
    }

    /** Log plain water (a quick-add). Counts fully toward water intake, never shown among meals. */
    /**
     * Log plain water. [timestamp] is when it was drunk (default now) — passed when undoing a removal,
     * so the glass goes back where it was on the day's timeline. Returns the new meal log's id.
     */
    suspend fun logWater(ml: Float, date: String? = null, timestamp: Long? = null): Long {
        val logDate = date ?: todayString()
        // Tag with the "water" sentinel category so it stays out of Breakfast/Lunch/… on Home.
        val mealLog = MealLogEntity(date = logDate, mealType = MealTypes.WATER, timestamp = timestamp ?: System.currentTimeMillis())
        val item = MealLogItemEntity(
            mealLogId = 0,
            name = "Water",
            grams = ml,
            calories = 0f,
            protein = 0f,
            fat = 0f,
            carbs = 0f,
            fiber = 0f,
            isDrink = true,
            waterMl = ml,
            drinkWaterMl = ml
        )
        return mealLogDao.logMealWithItems(mealLog, listOf(item))
    }

    fun getTotalWaterForDate(date: String): Flow<Float> =
        mealLogDao.getTotalWaterForDate(date)

    /** The day's water, item by item with eaten times (newest first) — the Water page's timeline. */
    fun getWaterTimeline(date: String): Flow<List<com.fitpal.app.data.local.dao.WaterTimelineRow>> =
        mealLogDao.getWaterTimeline(date)

    suspend fun getItemById(itemId: Long): MealLogItemEntity? = mealLogDao.getItemById(itemId)

    suspend fun getMealTypeForItem(itemId: Long): String? = mealLogDao.getMealTypeForItem(itemId)

    suspend fun deleteMeal(id: Long) = mealLogDao.deleteMealLog(id)

    suspend fun deleteItem(id: Long) = mealLogDao.deleteItem(id)

    /**
     * Duplicate a single logged item onto another day, keeping its meal category. Used by the
     * "copy to another date" action. The copy gets fresh ids (id/mealLogId reset to 0).
     */
    suspend fun copyItemToDate(
        item: MealLogItemEntity,
        date: String,
        mealType: String? = null,
        decision: LogDecision = LogDecision.NONE
    ) {
        val type = mealType ?: mealLogDao.getMealTypeForItem(item.id) ?: defaultMealType()
        // Carry the coach's note from the item's meal onto the copy — copying is to a nearby day, so a
        // day-relative note stays sensible, and losing it on every copy was the complaint. (Copies go
        // straight to the DAO without enqueueing InsightsWorker, so nothing regenerates over it.)
        val coachingTipJson = mealLogDao.getMealLogById(item.mealLogId)?.coachingTipJson
        val mealLog = copyMealLog(date, type, decision).copy(coachingTipJson = coachingTipJson)
        mealLogDao.logMealWithItems(mealLog, listOf(item.copy(id = 0, mealLogId = 0)))
    }

    /**
     * A copy lands "now" on its day — it's another way to log — unless the fasting check spent a pass
     * on a specific time; and a "log anyway" copy during a fast carries that flag like any log.
     */
    private fun copyMealLog(date: String, mealType: String, decision: LogDecision): MealLogEntity {
        val override = decision.overrideTime
        return MealLogEntity(
            date = date,
            mealType = mealType,
            timestamp = override?.let { timestampFor(date, it) } ?: defaultTimestamp(date),
            timeSource = if (override != null) TimeSource.MANUAL.dbValue else null,
            loggedDuringFast = decision.loggedDuringFast
        )
    }

    // ---- Change meal category (Breakfast/Lunch/Dinner/Snack) after logging ----

    /** Change a whole logged meal's category (all its dishes move together). */
    suspend fun setMealMealType(mealLogId: Long, newMealType: String) =
        mealLogDao.updateMealLogType(mealLogId, newMealType)

    /**
     * Change a single logged item's category. If it's the only item in its meal log, just retag
     * the log; otherwise move the item to its own new meal log of the new category (same day),
     * keeping the item's id stable so any open detail screen stays valid.
     */
    suspend fun setItemMealType(item: MealLogItemEntity, newMealType: String) {
        val siblings = mealLogDao.getItemsForMeal(item.mealLogId)
        if (siblings.size <= 1) {
            mealLogDao.updateMealLogType(item.mealLogId, newMealType)
        } else {
            val date = mealLogDao.getMealDate(item.mealLogId) ?: todayString()
            val newLogId = mealLogDao.insertMealLog(MealLogEntity(date = date, mealType = newMealType))
            mealLogDao.updateItemMealLog(item.id, newLogId)
        }
    }

    // ---- Whole meal group (one generation = one photo/describe), for the multi-dish meal screen ----

    /** Live items of one meal log. */
    fun getItemsForMealFlow(mealLogId: Long): Flow<List<MealLogItemEntity>> =
        mealLogDao.getItemsForMealFlow(mealLogId)

    /** The meal category of a whole meal log. */
    suspend fun getMealTypeForMeal(mealLogId: Long): String? =
        mealLogDao.getMealTypeForMeal(mealLogId)

    /** The calendar day (ISO) a meal log belongs to. */
    suspend fun getMealDate(mealLogId: Long): String? =
        mealLogDao.getMealDate(mealLogId)

    /** Duplicate a whole meal (all its dishes) onto another day. Keeps its category unless one is given. */
    suspend fun copyMealToDate(
        mealLogId: Long,
        date: String,
        mealType: String? = null,
        decision: LogDecision = LogDecision.NONE
    ) {
        val items = mealLogDao.getItemsForMeal(mealLogId)
        if (items.isEmpty()) return
        val type = mealType ?: mealLogDao.getMealTypeForMeal(mealLogId) ?: defaultMealType()
        // Carry the meal's name + situation tag too — a copy of "Sunday roast" is still Sunday roast.
        val original = mealLogDao.getMealLogById(mealLogId)
        val mealLog = copyMealLog(date, type, decision).copy(
            name = mealLogDao.getMealName(mealLogId),
            context = original?.context,
            feelings = original?.feelings,
            // Carry the coach's note too — a copy of the meal keeps its note (it's judged against the
            // day, and a copy lands on a nearby day, so it stays relevant). Copies bypass
            // InsightsWorker, so nothing overwrites it.
            coachingTipJson = original?.coachingTipJson
        )
        mealLogDao.logMealWithItems(mealLog, items.map { it.copy(id = 0, mealLogId = 0) })
    }

    // ---- Meal situation tag ("Home"/"Restaurant"/…) + cached meal-level coaching tip ----

    /** Live meal row — the group screen watches it for the coaching tip the worker writes. */
    fun observeMealLog(mealLogId: Long): Flow<MealLogEntity?> =
        mealLogDao.observeMealLogById(mealLogId)

    /** One-shot meal row, for reading its context / coaching tip. */
    suspend fun getMealLog(mealLogId: Long): MealLogEntity? = mealLogDao.getMealLogById(mealLogId)

    /** Set (or clear, with null) the one-tap situation tag on a whole meal. */
    suspend fun updateMealContext(mealLogId: Long, context: String?) =
        mealLogDao.updateMealContext(mealLogId, context?.takeIf { it.isNotBlank() })

    /** Save (or clear) the cached meal-level coaching tip. */
    suspend fun saveCoachingTip(mealLogId: Long, tip: com.fitpal.app.domain.model.CoachingTip?) =
        mealLogDao.updateCoachingTip(mealLogId, tip?.let { MealJson.encodeCoachingTip(it) })

    /** Decode a meal's cached coaching tip, or null if none / unparseable. */
    fun coachingTipFor(meal: MealLogEntity): com.fitpal.app.domain.model.CoachingTip? =
        MealJson.decodeCoachingTip(meal.coachingTipJson)

    // ---- Ingredient breakdown + cached AI insights (meal detail screen) ----

    /**
     * The ingredients that make up a logged item (empty if none were saved). Items logged before
     * food/drink went per ingredient (docs/redesign/16) have no per-part flag: a drink's parts read as
     * drinks.
     */
    fun ingredientsForItem(item: MealLogItemEntity): List<Ingredient> {
        val list = MealJson.decodeIngredients(item.ingredientsJson)
        return if (item.isDrink && list.none { it.isDrink }) list.map { it.copy(isDrink = true) } else list
    }

    /** Cached AI insights for an item, or null if none / wiped by retention. */
    fun insightsForItem(item: MealLogItemEntity): MealInsights? =
        MealJson.decodeInsights(item.insightsJson)

    /** Save freshly generated insights so we don't regenerate next time. */
    suspend fun saveInsights(itemId: Long, insights: MealInsights) {
        mealLogDao.updateInsights(itemId, MealJson.encodeInsights(insights), System.currentTimeMillis())
    }

    /** Forget cached insights (used by the 1-month retention sweep). */
    suspend fun clearInsights(itemId: Long) {
        mealLogDao.updateInsights(itemId, null, 0L)
    }

    /**
     * Rename a logged item — by hand from the meal screens, or when an AI edit re-identifies the
     * dish. Works for anything logged, including foods that came from the database under a long
     * catalogue name. Blank names are ignored (a nameless entry helps nobody).
     */
    suspend fun renameItem(itemId: Long, name: String) {
        val clean = name.trim()
        if (clean.isNotEmpty()) mealLogDao.updateItemName(itemId, clean)
    }

    /**
     * The Food / Drink switch on a logged item — for when the AI or a database name got it wrong.
     * A drink counts toward the day's water, so one with no water recorded gets an estimate from its
     * macros; turning it back into a food keeps its water (it still counts, as water from food).
     * Fasting adherence reads the flag at query time, so the day's fast is re-judged automatically.
     */
    suspend fun setItemDrink(itemId: Long, drink: Boolean) {
        val item = mealLogDao.getItemById(itemId) ?: return
        val parts = ingredientsForItem(item)
        if (parts.isNotEmpty()) {
            if (parts.all { it.isDrink == drink }) return
            updateItemIngredients(itemId, parts.map { it.asDrinkPart(drink) })
            return
        }
        if (item.isDrink == drink) return
        val water = if (drink && item.waterMl <= 0f && item.grams > 0f) {
            val per100 = 100f / item.grams
            com.fitpal.app.domain.Drinks.estimateWaterPer100(item.carbs * per100, item.protein * per100, item.fat * per100) * item.grams / 100f
        } else item.waterMl
        mealLogDao.updateItemDrink(itemId, drink, water, if (drink) water else 0f)
    }

    /**
     * The cup on one ingredient of a logged item (docs/redesign/16): that part becomes a drink — in ml,
     * its water counting as drinks — or food again. The item is a drink only when every part is, and
     * fasting adherence reads that at query time, so the day is re-judged by itself.
     */
    suspend fun setIngredientDrink(itemId: Long, index: Int, drink: Boolean) {
        val item = mealLogDao.getItemById(itemId) ?: return
        val parts = ingredientsForItem(item).toMutableList()
        val part = parts.getOrNull(index) ?: return
        if (part.isDrink == drink) return
        parts[index] = part.asDrinkPart(drink)
        updateItemIngredients(itemId, parts)
    }

    /**
     * "Combine with…" on a logged meal (spec 23): the dishes [others] become part of [into] — every ingredient at its
     * weight, the food limits still counting what they counted — under [name] (null = made from the parts). A health
     * overview about one of the parts goes; the whole meal's own one, which every dish carries, stays. Returns the
     * dishes as they were, for [restoreItems], or null when there was nothing to join.
     */
    suspend fun combineItems(into: Long, others: List<Long>, name: String? = null): List<MealLogItemEntity>? {
        val base = mealLogDao.getItemById(into) ?: return null
        val add = others.distinct().filter { it != into }.mapNotNull { mealLogDao.getItemById(it) }.filter { it.mealLogId == base.mealLogId }
        if (add.isEmpty()) return null
        val all = listOf(base) + add
        val parts = all.map { item -> ingredientsForItem(item).ifEmpty { listOf(itemAsIngredient(item)) } }
        val (kinds, counted) = com.fitpal.app.domain.model.combineRules(all.mapIndexed { i, item ->
            com.fitpal.app.domain.model.RuledDish(DietaryRuleKind.tagsFromDb(item.ruleTags), DietaryTally.partsFromDb(item.ruleParts), parts[i].map { it.name })
        })
        val sameOverview = all.all { it.insightsJson == base.insightsJson }
        mealLogDao.replaceItems(
            save = base.copy(
                name = name?.trim()?.takeIf { it.isNotEmpty() } ?: com.fitpal.app.domain.model.combinedName(all.map { it.name to it.calories }),
                // It's not the saved food it may have come from any more.
                galleryFoodId = null, servings = 1,
                photoPath = all.firstNotNullOfOrNull { it.photoPath },
                ruleTags = DietaryRuleKind.tagsToDb(kinds), ruleParts = DietaryTally.partsToDb(counted),
                insightsJson = if (sameOverview) base.insightsJson else null,
                insightsGeneratedAt = if (sameOverview) base.insightsGeneratedAt else 0L
            ),
            delete = add.map { it.id }
        ) { updateItemIngredients(into, parts.flatten()) }
        return all
    }

    /** Undo [combineItems]: the dishes back as they were. */
    suspend fun restoreItems(items: List<MealLogItemEntity>) = mealLogDao.insertItems(items)

    /** Persist the meal-detail +/− "Amount" stepper so it survives reopening the entry. */
    suspend fun updateItemServings(itemId: Long, servings: Int) {
        mealLogDao.updateServings(itemId, servings.coerceAtLeast(1))
    }

    /**
     * Name a whole meal — the dishes logged together in one go ("Sunday roast"). A blank name
     * clears it, so the meal goes back to being described by its dishes.
     */
    suspend fun renameMeal(mealLogId: Long, name: String?) {
        mealLogDao.updateMealLogName(mealLogId, name?.trim()?.takeIf { it.isNotEmpty() })
    }

    /** The name the user gave a meal, or null if it's unnamed. */
    suspend fun getMealName(mealLogId: Long): String? = mealLogDao.getMealName(mealLogId)

    /**
     * Replace an item's ingredient list and recompute every total from it.
     * Drives the add/remove/edit-grams controls on the meal detail screen.
     */
    suspend fun updateItemIngredients(itemId: Long, ingredients: List<Ingredient>) {
        val micros = ingredients.fold(Micronutrients()) { acc, ing -> acc + ing.micros }
        mealLogDao.updateItemWithIngredients(
            id = itemId,
            ingredientsJson = MealJson.encodeIngredients(ingredients),
            grams = ingredients.sumOf { it.grams.toDouble() }.toFloat(),
            calories = ingredients.sumOf { it.calories.toDouble() }.toFloat(),
            protein = ingredients.sumOf { it.protein.toDouble() }.toFloat(),
            fat = ingredients.sumOf { it.fat.toDouble() }.toFloat(),
            carbs = ingredients.sumOf { it.carbs.toDouble() }.toFloat(),
            fiber = ingredients.sumOf { it.fiber.toDouble() }.toFloat(),
            waterMl = ingredients.sumOf { it.waterMl.toDouble() }.toFloat(),
            // A dish is a drink when every part is; the drink parts' water counts as drinks.
            isDrink = ingredients.isNotEmpty() && ingredients.all { it.isDrink },
            drinkWaterMl = ingredients.filter { it.isDrink }.sumOf { it.waterMl.toDouble() }.toFloat(),
            vitaminA = micros.vitaminAMcg,
            vitaminC = micros.vitaminCMg,
            vitaminD = micros.vitaminDMcg,
            calcium = micros.calciumMg,
            iron = micros.ironMg,
            potassium = micros.potassiumMg,
            sodium = micros.sodiumMg,
            vitaminB12 = micros.vitaminB12Mcg,
            folate = micros.folateMcg,
            vitaminB6 = micros.vitaminB6Mg,
            magnesium = micros.magnesiumMg,
            zinc = micros.zincMg,
            vitaminE = micros.vitaminEMg,
            caffeineMg = totalCaffeineOf(ingredients)
        )
        // A database food added to a logged meal gets its gaps checked like a fresh log (a no-op
        // when everything's already known — the check never re-asks a cached food).
        mealLogDao.getItemById(itemId)?.let { maybeEnqueueNutrientCheck(it.mealLogId, ingredients) }
    }

    /**
     * Change a logged item's weight, scaling its calories and macros proportionally.
     *
     * If the item has a saved ingredient breakdown, scale that too and re-persist through the same
     * path the detail editor uses — otherwise `ingredientsJson` would keep the OLD weight, and the
     * detail screen (which reads the breakdown) would silently revert this edit the next time it's
     * touched. For older entries with no breakdown we scale the stored totals directly.
     */
    suspend fun updateItemGrams(item: MealLogItemEntity, newGrams: Float) {
        if (newGrams <= 0f || item.grams <= 0f) return
        val breakdown = ingredientsForItem(item)
        val breakdownGrams = breakdown.sumOf { it.grams.toDouble() }.toFloat()
        if (breakdown.isNotEmpty() && breakdownGrams > 0f) {
            // Scale the breakdown so it sums to the new total (relative to the breakdown's own
            // weight, which also heals any row left inconsistent by the old code path), then
            // re-persist through the detail editor's path so ingredientsJson stays consistent.
            val f = newGrams / breakdownGrams
            updateItemIngredients(item.id, breakdown.map { it.withGrams(it.grams * f) })
            return
        }
        val factor = newGrams / item.grams
        mealLogDao.updateItem(
            id = item.id,
            grams = newGrams,
            calories = item.calories * factor,
            protein = item.protein * factor,
            fat = item.fat * factor,
            carbs = item.carbs * factor,
            fiber = item.fiber * factor,
            waterMl = item.waterMl * factor,
            drinkWaterMl = item.drinkWaterMl * factor,
            vitaminA = item.vitaminA * factor,
            vitaminC = item.vitaminC * factor,
            vitaminD = item.vitaminD * factor,
            calcium = item.calcium * factor,
            iron = item.iron * factor,
            potassium = item.potassium * factor,
            sodium = item.sodium * factor,
            vitaminB12 = item.vitaminB12 * factor,
            folate = item.folate * factor,
            vitaminB6 = item.vitaminB6 * factor,
            magnesium = item.magnesium * factor,
            zinc = item.zinc * factor,
            vitaminE = item.vitaminE * factor,
            caffeineMg = item.caffeineMg?.times(factor)
        )
    }
}
