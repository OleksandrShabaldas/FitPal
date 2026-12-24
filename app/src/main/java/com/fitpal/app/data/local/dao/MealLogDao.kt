package com.fitpal.app.data.local.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.fitpal.app.data.local.entity.MealLogEntity
import com.fitpal.app.data.local.entity.MealLogItemEntity
import kotlinx.coroutines.flow.Flow

/** A logged item together with the meal category (Breakfast/Lunch/…) and name it belongs to. */
data class MealLogItemWithType(
    @Embedded val item: MealLogItemEntity,
    val mealType: String,
    /** The name the user gave the whole meal, if any — the Home group card shows it. */
    val mealName: String? = null
)

/** One logged item with everything about its meal — FitLand's day facts ([com.fitpal.app.game.DayFacts]). */
data class LandItemRow(
    @Embedded val item: MealLogItemEntity,
    val date: String,
    val mealType: String,
    val timestamp: Long,
    val timeSource: String? = null,
    val context: String? = null,
    val feelings: String? = null,
    val plannedMealId: Long? = null
)

/** One logged food (name + calories + its day + meal) — for listing what was actually eaten. */
data class LoggedFoodRow(
    val date: String,
    val name: String,
    val calories: Float,
    val mealType: String,
    /** The parent meal-log id, so callers can regroup items back into their meal. */
    val mealLogId: Long = 0,
    /** The situation tag the user set on that meal ("Restaurant"/…), or null if untagged. */
    val context: String? = null,
    /** How the user felt at that meal ("Tired, Stressed"), or null (2.18). */
    val feelings: String? = null,
    /** When the meal was eaten (epoch millis) — so the coach sees timing, late meals and the fast. */
    val timestamp: Long = 0L,
    val isDrink: Boolean = false,
    /** The meal was logged with "log anyway" during a fast. */
    val loggedDuringFast: Boolean = false,
    /** The planned recipe this meal was cooked from, or null: the coach must know when a meal was its own idea. */
    val plannedMealId: Long? = null
)

/** One representative logged food per distinct name (its latest version) + the day last logged. */
data class DistinctLoggedFood(
    @Embedded val item: MealLogItemEntity,
    val lastDate: String
)

/** One row per day — used for analytics charts over a date range. */
data class DailyNutritionRow(
    val date: String,
    val calories: Float,
    val protein: Float,
    val fat: Float,
    val carbs: Float,
    val fiber: Float
)

/** One row per day — what the weight breakdown needs (spec 20 §1): energy, protein, carbs and salt. */
data class DailyBodyRow(
    val date: String,
    val calories: Float,
    val protein: Float,
    val carbs: Float,
    val sodium: Float
)

/** One row per day — total pure water (ml), for the analytics water chart. */
data class DailyWaterRow(
    val date: String,
    val water: Float
)

/** Protein summed per meal category over a range, with the count of days that had that meal —
 *  so the coach can see protein distribution (e.g. backloaded to dinner). */
data class MealTypeProteinRow(
    val mealType: String,
    val protein: Float,
    val days: Int
)

/** Summed macros (no date) — for "the day so far" before a given meal. */
data class MacroSums(
    val calories: Float,
    val protein: Float,
    val fat: Float,
    val carbs: Float,
    val fiber: Float
)

/** One row per day — water split by source (clear drinks vs. water in food). */
data class DailyWaterSplit(
    val date: String,
    val drinkWater: Float,
    val foodWater: Float
)

/** One day's calories in a food limit's category. */
data class DailyTaggedRow(val date: String, val kcal: Float)

/** A logged item tagged with a food limit, with the day it was logged on. */
data class TaggedItemRow(
    @Embedded val item: MealLogItemEntity,
    val date: String
)

/** One meal on a day, for the Fasting page: when it was eaten, what it was, and whether only drinks. */
data class DayMealRow(
    val mealLogId: Long,
    val mealType: String,
    val timestamp: Long,
    val loggedDuringFast: Boolean,
    val mealName: String?,
    val itemNames: String?,
    val drinkOnly: Boolean,
    val kcal: Float
) {
    val fastingIntake: com.fitpal.app.domain.model.FastingIntake
        get() = com.fitpal.app.domain.model.FastingIntake(drinkOnly, kcal)
}

/** One item that added water on a day, with when it was eaten — the Water page's timeline. */
data class WaterTimelineRow(
    val itemId: Long,
    val mealLogId: Long,
    val name: String,
    val waterMl: Float,
    /** The part of [waterMl] from drink ingredients; the rest came from food. */
    val drinkWaterMl: Float,
    val isDrink: Boolean,
    val calories: Float,
    val mealType: String,
    val timestamp: Long
)

/** One row per logged meal — its day plus when it was eaten — for the fasting-adherence heatmap. */
data class MealTimeRow(
    val date: String,
    val timestamp: Long,
    /** Logged with "log anyway" during a fast — breaks the day whatever its time says. */
    val loggedDuringFast: Boolean = false,
    /** Every item in the meal is a drink (and it has at least one) — for the fasting drink rule. */
    val drinkOnly: Boolean = false,
    /** The meal's total kcal — the drink rule caps a fast-friendly drink log by it. */
    val kcal: Float = 0f
) {
    val fastingIntake: com.fitpal.app.domain.model.FastingIntake
        get() = com.fitpal.app.domain.model.FastingIntake(drinkOnly, kcal)
}

/** One logged item's caffeine + when it was eaten — the caffeine tracker's raw data. */
data class CaffeineRow(
    val itemId: Long,
    val name: String,
    val grams: Float,
    val isDrink: Boolean,
    /** Null = not known yet (the tracker falls back to a name-based estimate). */
    val caffeineMg: Float?,
    val timestamp: Long,
    val date: String
)

/** Daily micronutrient totals — one query returns all thirteen. */
data class DailyMicros(
    val vitaminA: Float,
    val vitaminC: Float,
    val vitaminD: Float,
    val calcium: Float,
    val iron: Float,
    val potassium: Float,
    val sodium: Float,
    val vitaminB12: Float,
    val folate: Float,
    val vitaminB6: Float,
    val magnesium: Float,
    val zinc: Float,
    val vitaminE: Float
)

@Dao
interface MealLogDao {

    @Query("DELETE FROM meal_logs")
    suspend fun clearAllMealLogs()

    @Query("DELETE FROM meal_log_items")
    suspend fun clearAllMealItems()

    // --- Meal logs ---

    @Query("SELECT * FROM meal_logs WHERE date = :date ORDER BY timestamp DESC")
    fun getMealsForDate(date: String): Flow<List<MealLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMealLog(mealLog: MealLogEntity): Long

    @Query("DELETE FROM meal_logs WHERE id = :id")
    suspend fun deleteMealLog(id: Long)

    /** Retag a whole meal log's category (Breakfast/Lunch/…). */
    @Query("UPDATE meal_logs SET mealType = :mealType WHERE id = :mealLogId")
    suspend fun updateMealLogType(mealLogId: Long, mealType: String)

    /** The calendar day a meal log belongs to. */
    @Query("SELECT date FROM meal_logs WHERE id = :mealLogId")
    suspend fun getMealDate(mealLogId: Long): String?

    /** Move a single item to a different meal log (keeps the item's own id). */
    @Query("UPDATE meal_log_items SET mealLogId = :mealLogId WHERE id = :itemId")
    suspend fun updateItemMealLog(itemId: Long, mealLogId: Long)

    // --- Meal log items ---

    @Query("SELECT * FROM meal_log_items WHERE mealLogId = :mealLogId")
    suspend fun getItemsForMeal(mealLogId: Long): List<MealLogItemEntity>

    /** Live items of one meal log — drives the multi-dish meal screen (group tap on Home). */
    @Query("SELECT * FROM meal_log_items WHERE mealLogId = :mealLogId")
    fun getItemsForMealFlow(mealLogId: Long): Flow<List<MealLogItemEntity>>

    /** The meal category for a whole meal log. */
    @Query("SELECT mealType FROM meal_logs WHERE id = :mealLogId")
    suspend fun getMealTypeForMeal(mealLogId: Long): String?

    @Query("SELECT * FROM meal_log_items WHERE id = :itemId")
    suspend fun getItemById(itemId: Long): MealLogItemEntity?

    /** Live item row — so a detail screen sees the AI overview the moment the background worker writes it. */
    @Query("SELECT * FROM meal_log_items WHERE id = :itemId")
    fun observeItemById(itemId: Long): Flow<MealLogItemEntity?>

    /**
     * Every non-water meal's day + eaten time in a range — for fasting adherence (excludes plain water
     * quick-adds) — plus whether it was only drinks and its kcal, so the drink rule can let it through.
     */
    @Query(
        """SELECT m.date AS date, m.timestamp AS timestamp, m.loggedDuringFast AS loggedDuringFast,
           (EXISTS (SELECT 1 FROM meal_log_items i WHERE i.mealLogId = m.id)
             AND NOT EXISTS (SELECT 1 FROM meal_log_items i2 WHERE i2.mealLogId = m.id AND i2.isDrink = 0)) AS drinkOnly,
           COALESCE((SELECT SUM(i3.calories) FROM meal_log_items i3 WHERE i3.mealLogId = m.id), 0) AS kcal
           FROM meal_logs m WHERE m.date BETWEEN :from AND :to AND m.mealType != 'water'"""
    )
    fun getMealTimesInRange(from: String, to: String): Flow<List<MealTimeRow>>

    /** The day's meals (not plain water), oldest first, with their eaten times and what was in them. */
    @Query(
        """SELECT m.id AS mealLogId, m.mealType AS mealType, m.timestamp AS timestamp,
           m.loggedDuringFast AS loggedDuringFast, m.name AS mealName,
           (SELECT GROUP_CONCAT(i.name, ', ') FROM meal_log_items i WHERE i.mealLogId = m.id) AS itemNames,
           (EXISTS (SELECT 1 FROM meal_log_items i WHERE i.mealLogId = m.id)
             AND NOT EXISTS (SELECT 1 FROM meal_log_items i2 WHERE i2.mealLogId = m.id AND i2.isDrink = 0)) AS drinkOnly,
           COALESCE((SELECT SUM(i3.calories) FROM meal_log_items i3 WHERE i3.mealLogId = m.id), 0) AS kcal
           FROM meal_logs m WHERE m.date = :date AND m.mealType != 'water' ORDER BY m.timestamp ASC"""
    )
    fun getMealsForDay(date: String): Flow<List<DayMealRow>>

    /** Move a whole meal to another day (and its eaten time with it) — the 1 Dec review, #6. */
    @Query("UPDATE meal_logs SET date = :date, timestamp = :timestamp WHERE id = :mealLogId")
    suspend fun moveMeal(mealLogId: Long, date: String, timestamp: Long)

    /** Move a whole meal to a new eaten time (same day) — the post-log time editor. */
    @Query("UPDATE meal_logs SET timestamp = :timestamp, timeSource = :timeSource WHERE id = :mealLogId")
    suspend fun updateMealTime(mealLogId: Long, timestamp: Long, timeSource: String?)

    /**
     * Every non-water item logged on the days in [from]..[to], with its caffeine and the meal's
     * eaten time — the caffeine tracker works out what's still in the body from these.
     */
    @Query("""
        SELECT i.id AS itemId, i.name AS name, i.grams AS grams, i.isDrink AS isDrink,
               i.caffeineMg AS caffeineMg, m.timestamp AS timestamp, m.date AS date
        FROM meal_log_items i JOIN meal_logs m ON i.mealLogId = m.id
        WHERE m.date BETWEEN :from AND :to AND m.mealType != 'water'
        ORDER BY m.timestamp
    """)
    fun getCaffeineRowsInRange(from: String, to: String): Flow<List<CaffeineRow>>

    /** Set an item's caffeine directly (items with no ingredient breakdown to recompute from). */
    @Query("UPDATE meal_log_items SET caffeineMg = :caffeineMg WHERE id = :id")
    suspend fun updateItemCaffeine(id: Long, caffeineMg: Float?)

    /** Logged items made (at least partly) from a built-in database food — seed ids are negative. */
    @Query("SELECT * FROM meal_log_items WHERE ingredientsJson LIKE '%\"src\":-%'")
    suspend fun getItemsWithSeedIngredients(): List<MealLogItemEntity>

    /** Rewrite an item's dietary-rule tags (the background AI refinement after a log). */
    @Query("UPDATE meal_log_items SET ruleTags = :ruleTags WHERE id = :id")
    suspend fun updateItemRuleTags(id: Long, ruleTags: String?)

    /** Meals on [from]..[to] with at least one item whose caffeine isn't known yet (tracker backfill). */
    @Query("""
        SELECT DISTINCT i.mealLogId FROM meal_log_items i JOIN meal_logs m ON i.mealLogId = m.id
        WHERE m.date BETWEEN :from AND :to AND i.caffeineMg IS NULL AND m.mealType != 'water'
    """)
    suspend fun getMealLogIdsMissingCaffeine(from: String, to: String): List<Long>

    /** Get the meal type for a specific log item (via its parent meal log). */
    @Query("""
        SELECT m.mealType FROM meal_logs m
        JOIN meal_log_items i ON i.mealLogId = m.id
        WHERE i.id = :itemId
    """)
    suspend fun getMealTypeForItem(itemId: Long): String?

    @Query("SELECT * FROM meal_log_items WHERE mealLogId IN (SELECT id FROM meal_logs WHERE date = :date)")
    fun getAllItemsForDate(date: String): Flow<List<MealLogItemEntity>>

    /** One-shot version of [getAllItemsForDate] — used by the dietary-rule gate at log time. */
    @Query("SELECT * FROM meal_log_items WHERE mealLogId IN (SELECT id FROM meal_logs WHERE date = :date)")
    suspend fun getItemsForDateOnce(date: String): List<MealLogItemEntity>

    /** Rewrite an item's dietary-rule tags and which of its ingredients count (the background AI refinement). */
    @Query("UPDATE meal_log_items SET ruleTags = :ruleTags, ruleParts = :ruleParts WHERE id = :id")
    suspend fun updateItemRuleTagging(id: Long, ruleTags: String?, ruleParts: String?)

    /**
     * Items on [from]..[to] carrying a given dietary-rule tag, with their day. [tagPattern] is the
     * comma-wrapped `LIKE` pattern for one kind, e.g. `"%,dessert,%"` — see
     * [com.fitpal.app.domain.model.DietaryRuleKind.likePattern]. The calories that count are worked
     * out from these by `DietaryTally` (a dish may count only in part), not summed here. Live.
     */
    @Query("""
        SELECT i.*, m.date AS date
        FROM meal_log_items i JOIN meal_logs m ON i.mealLogId = m.id
        WHERE m.date BETWEEN :from AND :to AND i.ruleTags LIKE :tagPattern
    """)
    fun getTaggedItemsInRange(from: String, to: String, tagPattern: String): Flow<List<TaggedItemRow>>

    /**
     * The most recently logged real food per distinct name (newest first) — drives the
     * "Your usuals" one-tap re-log row on the Add screen. Skips water-only and zero-calorie rows;
     * de-dupes by name (case-insensitive) keeping the latest version of each.
     */
    @Query("""
        SELECT * FROM meal_log_items WHERE id IN (
            SELECT MAX(i.id) FROM meal_log_items i
            JOIN meal_logs m ON i.mealLogId = m.id
            WHERE i.calories > 0 AND m.mealType != 'water'
            GROUP BY i.name COLLATE NOCASE
        )
        ORDER BY id DESC
        LIMIT :limit
    """)
    fun getRecentDistinctItems(limit: Int): Flow<List<MealLogItemEntity>>

    /**
     * Every distinct food name the user has ever logged (real food only), each carrying its most
     * recent logged version and the day it was last logged. Powers the global search — de-dupes by
     * name (case-insensitive), newest first.
     */
    @Query("""
        SELECT i.*, m.date AS lastDate FROM meal_log_items i
        JOIN meal_logs m ON i.mealLogId = m.id
        WHERE i.id IN (
            SELECT MAX(i2.id) FROM meal_log_items i2
            JOIN meal_logs m2 ON i2.mealLogId = m2.id
            WHERE i2.calories > 0 AND m2.mealType != 'water'
            GROUP BY i2.name COLLATE NOCASE
        )
        ORDER BY i.id DESC
    """)
    fun getDistinctLoggedFoods(): Flow<List<DistinctLoggedFood>>

    /**
     * Distinct days (newest first) on which the user logged real food (calories > 0).
     * Drives the logging streak — water-only days don't count as tracking.
     */
    @Query("""
        SELECT DISTINCT m.date FROM meal_logs m
        JOIN meal_log_items i ON i.mealLogId = m.id
        WHERE i.calories > 0
        ORDER BY m.date DESC
    """)
    fun getLoggedDatesDesc(): Flow<List<String>>

    /** Today's items, each tagged with its meal category and name, for grouping on Home. */
    @Query(
        """
        SELECT i.*, m.mealType AS mealType, m.name AS mealName
        FROM meal_log_items i
        JOIN meal_logs m ON i.mealLogId = m.id
        WHERE m.date = :date
        ORDER BY m.timestamp
        """
    )
    fun getItemsWithTypeForDate(date: String): Flow<List<MealLogItemWithType>>

    /** Every item (water too) of a stretch of days with its meal's time and tags, oldest first — FitLand. */
    @Query(
        """SELECT i.*, m.date AS date, m.mealType AS mealType, m.timestamp AS timestamp, m.timeSource AS timeSource,
           m.context AS context, m.feelings AS feelings, m.plannedMealId AS plannedMealId
           FROM meal_log_items i JOIN meal_logs m ON i.mealLogId = m.id
           WHERE m.date BETWEEN :from AND :to ORDER BY m.date, m.timestamp, i.id"""
    )
    suspend fun getLandItems(from: String, to: String): List<LandItemRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItems(items: List<MealLogItemEntity>)

    @Query("DELETE FROM meal_log_items WHERE id = :id")
    suspend fun deleteItem(id: Long)

    /** [save] in place of itself and the [delete]d ones, then [finish], in one step: nothing in between is ever shown. */
    @Transaction
    suspend fun replaceItems(save: MealLogItemEntity, delete: List<Long>, finish: suspend () -> Unit) {
        insertItems(listOf(save))
        delete.forEach { deleteItem(it) }
        finish()
    }

    /** Save (or clear) cached AI insights for an item. */
    @Query("UPDATE meal_log_items SET insightsJson = :insightsJson, insightsGeneratedAt = :generatedAt WHERE id = :id")
    suspend fun updateInsights(id: Long, insightsJson: String?, generatedAt: Long)

    /** Food / Drink switch on a logged item: the flag plus the water it now counts toward the day. */
    @Query("UPDATE meal_log_items SET isDrink = :isDrink, waterMl = :waterMl, drinkWaterMl = :drinkWaterMl WHERE id = :id")
    suspend fun updateItemDrink(id: Long, isDrink: Boolean, waterMl: Float, drinkWaterMl: Float)

    /** Rename a logged item — the user can, and "Edit with AI" can re-identify the dish. */
    @Query("UPDATE meal_log_items SET name = :name WHERE id = :id")
    suspend fun updateItemName(id: Long, name: String)

    /** Persist the meal-detail +/− "Amount" multiplier so reopening the entry remembers it. */
    @Query("UPDATE meal_log_items SET servings = :servings WHERE id = :id")
    suspend fun updateServings(id: Long, servings: Int)

    /** Name (or clear the name of) a whole meal — the group of dishes logged in one go. */
    @Query("UPDATE meal_logs SET name = :name WHERE id = :mealLogId")
    suspend fun updateMealLogName(mealLogId: Long, name: String?)

    /** The name the user gave a meal, if any. */
    @Query("SELECT name FROM meal_logs WHERE id = :mealLogId")
    suspend fun getMealName(mealLogId: Long): String?

    /** Set (or clear) the one-tap situation tag on a whole meal ("Home"/"Restaurant"/…). */
    @Query("UPDATE meal_logs SET context = :context WHERE id = :mealLogId")
    suspend fun updateMealContext(mealLogId: Long, context: String?)

    /** Both rows of a meal's tags at once: where and who with, and how the user felt (2.18). */
    @Query("UPDATE meal_logs SET context = :context, feelings = :feelings WHERE id = :mealLogId")
    suspend fun updateMealTags(mealLogId: Long, context: String?, feelings: String?)

    /** Save (or clear) the cached meal-level coaching tip JSON on a whole meal. */
    @Query("UPDATE meal_logs SET coachingTipJson = :coachingTipJson WHERE id = :mealLogId")
    suspend fun updateCoachingTip(mealLogId: Long, coachingTipJson: String?)

    /** The whole meal row (for its context tag + cached coaching tip). */
    @Query("SELECT * FROM meal_logs WHERE id = :mealLogId LIMIT 1")
    suspend fun getMealLogById(mealLogId: Long): MealLogEntity?

    /** Live meal row — so the meal-group screen picks up the coaching tip the background worker writes. */
    @Query("SELECT * FROM meal_logs WHERE id = :mealLogId LIMIT 1")
    fun observeMealLogById(mealLogId: Long): Flow<MealLogEntity?>

    /**
     * Update an item's ingredient list and all the totals derived from it.
     * Used by the meal-detail editor when the user changes/removes/adds ingredients.
     */
    @Query(
        """UPDATE meal_log_items SET ingredientsJson = :ingredientsJson,
           grams = :grams, calories = :calories, protein = :protein, fat = :fat,
           carbs = :carbs, fiber = :fiber, waterMl = :waterMl,
           isDrink = :isDrink, drinkWaterMl = :drinkWaterMl,
           vitaminA = :vitaminA, vitaminC = :vitaminC, vitaminD = :vitaminD,
           calcium = :calcium, iron = :iron, potassium = :potassium, sodium = :sodium,
           vitaminB12 = :vitaminB12, folate = :folate, vitaminB6 = :vitaminB6,
           magnesium = :magnesium, zinc = :zinc, vitaminE = :vitaminE,
           caffeineMg = :caffeineMg
           WHERE id = :id"""
    )
    suspend fun updateItemWithIngredients(
        id: Long,
        ingredientsJson: String?,
        grams: Float,
        calories: Float,
        protein: Float,
        fat: Float,
        carbs: Float,
        fiber: Float,
        waterMl: Float,
        isDrink: Boolean,
        drinkWaterMl: Float,
        vitaminA: Float,
        vitaminC: Float,
        vitaminD: Float,
        calcium: Float,
        iron: Float,
        potassium: Float,
        sodium: Float,
        vitaminB12: Float,
        folate: Float,
        vitaminB6: Float,
        magnesium: Float,
        zinc: Float,
        vitaminE: Float,
        caffeineMg: Float?
    )

    @Query(
        """UPDATE meal_log_items SET grams = :grams, calories = :calories,
           protein = :protein, fat = :fat, carbs = :carbs, fiber = :fiber,
           waterMl = :waterMl, drinkWaterMl = :drinkWaterMl,
           vitaminA = :vitaminA, vitaminC = :vitaminC, vitaminD = :vitaminD,
           calcium = :calcium, iron = :iron, potassium = :potassium, sodium = :sodium,
           vitaminB12 = :vitaminB12, folate = :folate, vitaminB6 = :vitaminB6,
           magnesium = :magnesium, zinc = :zinc, vitaminE = :vitaminE,
           caffeineMg = :caffeineMg
           WHERE id = :id"""
    )
    suspend fun updateItem(
        id: Long,
        grams: Float,
        calories: Float,
        protein: Float,
        fat: Float,
        carbs: Float,
        fiber: Float,
        waterMl: Float,
        drinkWaterMl: Float,
        vitaminA: Float,
        vitaminC: Float,
        vitaminD: Float,
        calcium: Float,
        iron: Float,
        potassium: Float,
        sodium: Float,
        vitaminB12: Float,
        folate: Float,
        vitaminB6: Float,
        magnesium: Float,
        zinc: Float,
        vitaminE: Float,
        caffeineMg: Float?
    )

    /**
     * Log a full meal (e.g. after scanning a plate) in one transaction.
     */
    @Transaction
    suspend fun logMealWithItems(
        mealLog: MealLogEntity,
        items: List<MealLogItemEntity>
    ): Long {
        val mealId = insertMealLog(mealLog)
        val itemsWithMealId = items.map { it.copy(mealLogId = mealId) }
        insertItems(itemsWithMealId)
        return mealId
    }

    // --- Daily totals ---

    @Query("""
        SELECT COALESCE(SUM(calories), 0) FROM meal_log_items
        WHERE mealLogId IN (SELECT id FROM meal_logs WHERE date = :date)
    """)
    fun getTotalCaloriesForDate(date: String): Flow<Float>

    @Query("""
        SELECT COALESCE(SUM(protein), 0) FROM meal_log_items
        WHERE mealLogId IN (SELECT id FROM meal_logs WHERE date = :date)
    """)
    fun getTotalProteinForDate(date: String): Flow<Float>

    @Query("""
        SELECT COALESCE(SUM(fat), 0) FROM meal_log_items
        WHERE mealLogId IN (SELECT id FROM meal_logs WHERE date = :date)
    """)
    fun getTotalFatForDate(date: String): Flow<Float>

    @Query("""
        SELECT COALESCE(SUM(carbs), 0) FROM meal_log_items
        WHERE mealLogId IN (SELECT id FROM meal_logs WHERE date = :date)
    """)
    fun getTotalCarbsForDate(date: String): Flow<Float>

    @Query("""
        SELECT COALESCE(SUM(fiber), 0) FROM meal_log_items
        WHERE mealLogId IN (SELECT id FROM meal_logs WHERE date = :date)
    """)
    fun getTotalFiberForDate(date: String): Flow<Float>

    @Query("""
        SELECT COALESCE(SUM(waterMl), 0) FROM meal_log_items
        WHERE mealLogId IN (SELECT id FROM meal_logs WHERE date = :date)
    """)
    fun getTotalWaterForDate(date: String): Flow<Float>

    /** Every item that added water on [date], newest first, with its meal's eaten time. */
    @Query("""
        SELECT i.id AS itemId, i.mealLogId AS mealLogId, i.name AS name, i.waterMl AS waterMl,
               i.drinkWaterMl AS drinkWaterMl, i.isDrink AS isDrink, i.calories AS calories, m.mealType AS mealType, m.timestamp AS timestamp
        FROM meal_log_items i
        JOIN meal_logs m ON i.mealLogId = m.id
        WHERE m.date = :date AND i.waterMl > 0
        ORDER BY m.timestamp DESC, i.id DESC
    """)
    fun getWaterTimeline(date: String): Flow<List<WaterTimelineRow>>

    /** Per-day nutrition totals for a date range — used by Analytics charts. */
    @Query("""
        SELECT m.date,
               COALESCE(SUM(i.calories), 0)  AS calories,
               COALESCE(SUM(i.protein), 0)   AS protein,
               COALESCE(SUM(i.fat), 0)       AS fat,
               COALESCE(SUM(i.carbs), 0)     AS carbs,
               COALESCE(SUM(i.fiber), 0)     AS fiber
        FROM meal_logs m
        JOIN meal_log_items i ON i.mealLogId = m.id
        WHERE m.date BETWEEN :from AND :to
        GROUP BY m.date
        ORDER BY m.date ASC
    """)
    fun getDailyNutritionRange(from: String, to: String): Flow<List<DailyNutritionRow>>

    @Query("""
        SELECT m.date AS date,
               COALESCE(SUM(i.calories), 0) AS calories,
               COALESCE(SUM(i.protein), 0)  AS protein,
               COALESCE(SUM(i.carbs), 0)    AS carbs,
               COALESCE(SUM(i.sodium), 0)   AS sodium
        FROM meal_logs m
        JOIN meal_log_items i ON i.mealLogId = m.id
        WHERE m.date BETWEEN :from AND :to
        GROUP BY m.date
        ORDER BY m.date ASC
    """)
    fun getDailyBodyRange(from: String, to: String): Flow<List<DailyBodyRow>>

    /** Every logged food in a date range (so the AI review can see WHAT was eaten, not just totals). */
    @Query("""
        SELECT m.date AS date, i.name AS name, i.calories AS calories, m.mealType AS mealType,
               m.id AS mealLogId, m.context AS context, m.feelings AS feelings, m.timestamp AS timestamp,
               i.isDrink AS isDrink, m.loggedDuringFast AS loggedDuringFast, m.plannedMealId AS plannedMealId
        FROM meal_log_items i JOIN meal_logs m ON i.mealLogId = m.id
        WHERE m.date BETWEEN :from AND :to
        ORDER BY m.date ASC, m.timestamp ASC, m.id ASC
    """)
    suspend fun getLoggedFoodsInRange(from: String, to: String): List<LoggedFoodRow>

    /** Protein per meal category over a range + how many days each occurred — protein distribution. */
    @Query("""
        SELECT m.mealType AS mealType,
               COALESCE(SUM(i.protein), 0) AS protein,
               COUNT(DISTINCT m.date) AS days
        FROM meal_log_items i JOIN meal_logs m ON i.mealLogId = m.id
        WHERE m.date BETWEEN :from AND :to AND m.mealType != 'water'
        GROUP BY m.mealType
    """)
    suspend fun getProteinByMealTypeInRange(from: String, to: String): List<MealTypeProteinRow>

    /** Macros already eaten on [date] before [beforeTs] (excludes water) — "the day so far". */
    @Query("""
        SELECT COALESCE(SUM(i.calories), 0) AS calories,
               COALESCE(SUM(i.protein), 0)  AS protein,
               COALESCE(SUM(i.fat), 0)      AS fat,
               COALESCE(SUM(i.carbs), 0)    AS carbs,
               COALESCE(SUM(i.fiber), 0)    AS fiber
        FROM meal_log_items i JOIN meal_logs m ON i.mealLogId = m.id
        WHERE m.date = :date AND m.timestamp < :beforeTs AND m.mealType != 'water'
    """)
    suspend fun getMacrosBefore(date: String, beforeTs: Long): MacroSums

    /** Per-day pure-water totals for a date range — drives the analytics water chart. */
    @Query("""
        SELECT m.date AS date, COALESCE(SUM(i.waterMl), 0) AS water
        FROM meal_logs m
        JOIN meal_log_items i ON i.mealLogId = m.id
        WHERE m.date BETWEEN :from AND :to
        GROUP BY m.date
        ORDER BY m.date ASC
    """)
    fun getDailyWaterRange(from: String, to: String): Flow<List<DailyWaterRow>>

    /** Per-day water split into clear drinks vs. water from food — analytics breakdown. */
    @Query("""
        SELECT m.date AS date,
               COALESCE(SUM(i.drinkWaterMl), 0) AS drinkWater,
               COALESCE(SUM(i.waterMl - i.drinkWaterMl), 0) AS foodWater
        FROM meal_logs m
        JOIN meal_log_items i ON i.mealLogId = m.id
        WHERE m.date BETWEEN :from AND :to
        GROUP BY m.date
        ORDER BY m.date ASC
    """)
    fun getDailyWaterSplitRange(from: String, to: String): Flow<List<DailyWaterSplit>>

    /** All thirteen micronutrient daily totals in one query. */
    @Query("""
        SELECT COALESCE(SUM(vitaminA), 0) AS vitaminA,
               COALESCE(SUM(vitaminC), 0) AS vitaminC,
               COALESCE(SUM(vitaminD), 0) AS vitaminD,
               COALESCE(SUM(calcium), 0)  AS calcium,
               COALESCE(SUM(iron), 0)     AS iron,
               COALESCE(SUM(potassium), 0) AS potassium,
               COALESCE(SUM(sodium), 0)   AS sodium,
               COALESCE(SUM(vitaminB12), 0) AS vitaminB12,
               COALESCE(SUM(folate), 0)   AS folate,
               COALESCE(SUM(vitaminB6), 0) AS vitaminB6,
               COALESCE(SUM(magnesium), 0) AS magnesium,
               COALESCE(SUM(zinc), 0)     AS zinc,
               COALESCE(SUM(vitaminE), 0) AS vitaminE
        FROM meal_log_items
        WHERE mealLogId IN (SELECT id FROM meal_logs WHERE date = :date)
    """)
    fun getDailyMicrosForDate(date: String): Flow<DailyMicros>

    /**
     * Summed micronutrients across a whole date range — for the analytics
     * deficiency/proficiency breakdown. Divide by the number of logged days to get
     * a daily average to compare against each nutrient's target.
     */
    @Query("""
        SELECT COALESCE(SUM(i.vitaminA), 0) AS vitaminA,
               COALESCE(SUM(i.vitaminC), 0) AS vitaminC,
               COALESCE(SUM(i.vitaminD), 0) AS vitaminD,
               COALESCE(SUM(i.calcium), 0)  AS calcium,
               COALESCE(SUM(i.iron), 0)     AS iron,
               COALESCE(SUM(i.potassium), 0) AS potassium,
               COALESCE(SUM(i.sodium), 0)   AS sodium,
               COALESCE(SUM(i.vitaminB12), 0) AS vitaminB12,
               COALESCE(SUM(i.folate), 0)   AS folate,
               COALESCE(SUM(i.vitaminB6), 0) AS vitaminB6,
               COALESCE(SUM(i.magnesium), 0) AS magnesium,
               COALESCE(SUM(i.zinc), 0)     AS zinc,
               COALESCE(SUM(i.vitaminE), 0) AS vitaminE
        FROM meal_logs m
        JOIN meal_log_items i ON i.mealLogId = m.id
        WHERE m.date BETWEEN :from AND :to
    """)
    fun getMicrosForRange(from: String, to: String): Flow<DailyMicros>
}
