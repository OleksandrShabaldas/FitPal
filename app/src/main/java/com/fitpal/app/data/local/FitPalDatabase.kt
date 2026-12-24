package com.fitpal.app.data.local

import com.fitpal.app.data.local.dao.CoachMemoryDao
import com.fitpal.app.data.local.entity.CoachMemoryEntity
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.fitpal.app.data.local.dao.AiReviewDao
import com.fitpal.app.data.local.dao.PlannedMealDao
import com.fitpal.app.data.local.entity.PlannedMealEntity
import com.fitpal.app.data.local.dao.ContextNoteDao
import com.fitpal.app.data.local.dao.ExerciseDao
import com.fitpal.app.data.local.dao.FoodExtrasDao
import com.fitpal.app.data.local.dao.GalleryDao
import com.fitpal.app.data.local.dao.InsightsCacheDao
import com.fitpal.app.data.local.dao.MealLogDao
import com.fitpal.app.data.local.dao.NutritionDao
import com.fitpal.app.data.local.dao.StepDao
import com.fitpal.app.data.local.dao.WeightDao
import com.fitpal.app.data.local.entity.AiReviewEntity
import com.fitpal.app.data.local.entity.ContextNoteEntity
import com.fitpal.app.data.local.entity.ExerciseEntryEntity
import com.fitpal.app.data.local.entity.FoodExtrasEntity
import com.fitpal.app.data.local.entity.FoodInsightsCacheEntity
import com.fitpal.app.data.local.entity.GalleryCategoryEntity
import com.fitpal.app.data.local.entity.GalleryFoodEntity
import com.fitpal.app.data.local.entity.GalleryIngredientEntity
import com.fitpal.app.data.local.entity.MealLogEntity
import com.fitpal.app.data.local.entity.MealLogItemEntity
import com.fitpal.app.data.local.entity.SavedWorkoutEntity
import com.fitpal.app.data.local.entity.StepEntryEntity
import com.fitpal.app.data.local.entity.UsdaFoodEntity
import com.fitpal.app.data.local.entity.WeightEntryEntity

@Database(
    entities = [
        AiReviewEntity::class,
        CoachMemoryEntity::class,
        ContextNoteEntity::class,
        ExerciseEntryEntity::class,
        FoodExtrasEntity::class,
        FoodInsightsCacheEntity::class,
        GalleryCategoryEntity::class,
        GalleryFoodEntity::class,
        GalleryIngredientEntity::class,
        com.fitpal.app.data.local.entity.HabitEntity::class,
        com.fitpal.app.data.local.entity.LandEntity::class,
        MealLogEntity::class,
        MealLogItemEntity::class,
        com.fitpal.app.data.local.entity.MenuScanEntity::class,
        PlannedMealEntity::class,
        SavedWorkoutEntity::class,
        StepEntryEntity::class,
        UsdaFoodEntity::class,
        WeightEntryEntity::class
    ],
    version = 42,
    exportSchema = true
)
abstract class FitPalDatabase : RoomDatabase() {
    abstract fun aiReviewDao(): AiReviewDao
    abstract fun coachMemoryDao(): CoachMemoryDao
    abstract fun contextNoteDao(): ContextNoteDao
    abstract fun exerciseDao(): ExerciseDao
    abstract fun foodExtrasDao(): FoodExtrasDao
    abstract fun galleryDao(): GalleryDao
    abstract fun insightsCacheDao(): InsightsCacheDao
    abstract fun landDao(): com.fitpal.app.data.local.dao.LandDao
    abstract fun mealLogDao(): MealLogDao
    abstract fun nutritionDao(): NutritionDao
    abstract fun plannedMealDao(): PlannedMealDao
    abstract fun menuScanDao(): com.fitpal.app.data.local.dao.MenuScanDao
    abstract fun habitDao(): com.fitpal.app.data.local.dao.HabitDao
    abstract fun stepDao(): StepDao
    abstract fun weightDao(): WeightDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE meal_log_items ADD COLUMN isDrink INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE meal_log_items ADD COLUMN waterMl REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE gallery_foods ADD COLUMN isDrink INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE gallery_ingredients ADD COLUMN waterMlPer100g REAL NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE meal_log_items ADD COLUMN fiber REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE meal_log_items ADD COLUMN vitaminA REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE meal_log_items ADD COLUMN vitaminC REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE meal_log_items ADD COLUMN vitaminD REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE meal_log_items ADD COLUMN calcium REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE meal_log_items ADD COLUMN iron REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE meal_log_items ADD COLUMN potassium REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE meal_log_items ADD COLUMN sodium REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE gallery_ingredients ADD COLUMN fiberPer100g REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE gallery_ingredients ADD COLUMN vitaminAPer100g REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE gallery_ingredients ADD COLUMN vitaminCPer100g REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE gallery_ingredients ADD COLUMN vitaminDPer100g REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE gallery_ingredients ADD COLUMN calciumPer100g REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE gallery_ingredients ADD COLUMN ironPer100g REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE gallery_ingredients ADD COLUMN potassiumPer100g REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE gallery_ingredients ADD COLUMN sodiumPer100g REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE gallery_foods ADD COLUMN totalFiber REAL NOT NULL DEFAULT 0")
            }
        }

        /** v3 -> v4: weight tracking table. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS weight_entries (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        date TEXT NOT NULL,
                        weightKg REAL NOT NULL,
                        timestamp INTEGER NOT NULL
                    )
                """)
            }
        }

        /** v4 -> v5: notes + thumbnail for gallery foods, step tracking table. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE gallery_foods ADD COLUMN notes TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE gallery_foods ADD COLUMN thumbnailPath TEXT NOT NULL DEFAULT ''")
                // Step tracking
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS step_entries (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        date TEXT NOT NULL,
                        steps INTEGER NOT NULL,
                        source TEXT NOT NULL DEFAULT 'manual',
                        caloriesBurned REAL NOT NULL DEFAULT 0,
                        timestamp INTEGER NOT NULL
                    )
                """)
            }
        }

        /**
         * v5 -> v6: cache ingredients + AI insights on logged items (so the meal
         * detail can show/edit them and not regenerate), plus a table of saved
         * AI period overviews (daily/weekly/monthly).
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE meal_log_items ADD COLUMN ingredientsJson TEXT")
                db.execSQL("ALTER TABLE meal_log_items ADD COLUMN insightsJson TEXT")
                db.execSQL("ALTER TABLE meal_log_items ADD COLUMN insightsGeneratedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS ai_reviews (
                        period TEXT NOT NULL,
                        periodKey TEXT NOT NULL,
                        review TEXT NOT NULL,
                        generatedAt INTEGER NOT NULL,
                        PRIMARY KEY(period, periodKey)
                    )
                """)
            }
        }

        /** v6 -> v7: the garden (a single state row + a collection of bloomed plants). */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS garden_state (
                        id INTEGER PRIMARY KEY NOT NULL,
                        growthPoints INTEGER NOT NULL DEFAULT 0,
                        wiltLevel INTEGER NOT NULL DEFAULT 0,
                        buffers INTEGER NOT NULL DEFAULT 2,
                        bufferProgress INTEGER NOT NULL DEFAULT 0,
                        loggedThisPlant INTEGER NOT NULL DEFAULT 0,
                        onGoalThisPlant INTEGER NOT NULL DEFAULT 0,
                        lastEvaluatedDate TEXT,
                        bloomCount INTEGER NOT NULL DEFAULT 0
                    )
                """)
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS collected_plants (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        speciesId TEXT NOT NULL,
                        rarity TEXT NOT NULL,
                        bloomedDate TEXT NOT NULL,
                        orderIndex INTEGER NOT NULL
                    )
                """)
            }
        }

        /** v7 -> v8: logged exercise / activity entries. */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS exercise_entries (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        date TEXT NOT NULL,
                        name TEXT NOT NULL,
                        minutes INTEGER NOT NULL,
                        met REAL NOT NULL,
                        caloriesBurned REAL NOT NULL,
                        source TEXT NOT NULL DEFAULT 'manual',
                        timestamp INTEGER NOT NULL
                    )
                """)
            }
        }

        /** v8 -> v9: garden weekly-bonus + bloom-celebration bookkeeping. */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE garden_state ADD COLUMN lastWeeklyEvalWeek TEXT")
                db.execSQL("ALTER TABLE garden_state ADD COLUMN onTrackWeeks INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE garden_state ADD COLUMN lastSeenBloomCount INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v9 -> v10: garden currency loop — 💧 water + ⭐ points + last-watered. */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE garden_state ADD COLUMN water INTEGER NOT NULL DEFAULT 3")
                db.execSQL("ALTER TABLE garden_state ADD COLUMN points INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE garden_state ADD COLUMN lastWateredDate TEXT")
            }
        }

        /**
         * v10 -> v11: six more tracked micronutrients (B12, folate, B6, magnesium,
         * zinc, vitamin E) on logged items and on gallery ingredients.
         */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE meal_log_items ADD COLUMN vitaminB12 REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE meal_log_items ADD COLUMN folate REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE meal_log_items ADD COLUMN vitaminB6 REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE meal_log_items ADD COLUMN magnesium REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE meal_log_items ADD COLUMN zinc REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE meal_log_items ADD COLUMN vitaminE REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE gallery_ingredients ADD COLUMN vitaminB12Per100g REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE gallery_ingredients ADD COLUMN folatePer100g REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE gallery_ingredients ADD COLUMN vitaminB6Per100g REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE gallery_ingredients ADD COLUMN magnesiumPer100g REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE gallery_ingredients ADD COLUMN zincPer100g REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE gallery_ingredients ADD COLUMN vitaminEPer100g REAL NOT NULL DEFAULT 0")
            }
        }

        /** v11 -> v12: remember which AI (online Gemini vs on-device) produced a logged item. */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE meal_log_items ADD COLUMN aiSource TEXT")
            }
        }

        /** v12 -> v13: remember which AI produced a saved daily/weekly/monthly review. */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE ai_reviews ADD COLUMN source TEXT")
            }
        }

        /** v13 -> v14: keep a saved food's generated AI analysis + which engine made it. */
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE gallery_foods ADD COLUMN insightsJson TEXT")
                db.execSQL("ALTER TABLE gallery_foods ADD COLUMN aiSource TEXT")
            }
        }

        /** v14 -> v15: keep a logged exercise's AI analysis (engine + coaching tips). */
        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE exercise_entries ADD COLUMN aiSource TEXT")
                db.execSQL("ALTER TABLE exercise_entries ADD COLUMN suggestionsJson TEXT")
            }
        }

        /** v15 -> v16: user-created collection categories + subcategories, and a food's filing. */
        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS gallery_categories (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        parentId INTEGER,
                        sortOrder INTEGER NOT NULL DEFAULT 0,
                        createdAt INTEGER NOT NULL
                    )
                """)
                db.execSQL("ALTER TABLE gallery_foods ADD COLUMN categoryId INTEGER")
            }
        }

        /** v16 -> v17: saved workout templates (the exercise side of the collection). */
        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS saved_workouts (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        met REAL NOT NULL,
                        minutes INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL,
                        lastUsed INTEGER NOT NULL
                    )
                """)
            }
        }

        /** v17 -> v18: "The Trail" game — one state row + the projects you've built. */
        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS trail_state (
                        id INTEGER PRIMARY KEY NOT NULL,
                        siteIndex INTEGER NOT NULL DEFAULT 0,
                        growth INTEGER NOT NULL DEFAULT 0,
                        bankedGrowth INTEGER NOT NULL DEFAULT 0,
                        water INTEGER NOT NULL DEFAULT 3,
                        points INTEGER NOT NULL DEFAULT 0,
                        vitality REAL NOT NULL DEFAULT 1.0,
                        lastEvaluatedDate TEXT,
                        lastTickDate TEXT,
                        legacyMultiplier REAL NOT NULL DEFAULT 1.0
                    )
                """)
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS trail_projects (
                        projectId TEXT PRIMARY KEY NOT NULL,
                        builtAt INTEGER NOT NULL
                    )
                """)
            }
        }

        /** v18 -> v19: trail challenges (the only source of ⭐). */
        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS challenges (
                        periodKey TEXT NOT NULL,
                        slot TEXT NOT NULL,
                        period TEXT NOT NULL,
                        kind TEXT NOT NULL,
                        typeName TEXT,
                        threshold REAL NOT NULL DEFAULT 0,
                        text TEXT NOT NULL,
                        rewardPoints INTEGER NOT NULL,
                        completedAt INTEGER NOT NULL DEFAULT 0,
                        claimedAt INTEGER NOT NULL DEFAULT 0,
                        verdictNote TEXT,
                        PRIMARY KEY(periodKey, slot)
                    )
                """)
            }
        }

        /** v19 -> v20: trail shop — owned themes/curios + the equipped theme. */
        val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS trail_unlocks (
                        id TEXT PRIMARY KEY NOT NULL,
                        kind TEXT NOT NULL,
                        count INTEGER NOT NULL DEFAULT 1,
                        unlockedAt INTEGER NOT NULL
                    )
                """)
                db.execSQL("ALTER TABLE trail_state ADD COLUMN activeTheme TEXT NOT NULL DEFAULT 'meadow'")
            }
        }

        /**
         * v20 -> v21: the old garden is retired — the Trail replaced it entirely.
         *
         * Nothing is dropped. Room ignores tables it doesn't know about, so `garden_state`
         * and `collected_plants` simply sit there unused rather than taking the user's old
         * bloom history with them. This migration exists only because removing entities
         * changes Room's schema hash, which needs a version bump to acknowledge.
         */
        val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Intentionally empty — see above.
            }
        }

        /** v21 -> v22: remember which trail tutorial coach-marks have been shown. */
        val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trail_state ADD COLUMN tutorialSeen INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v22 -> v23: which style the player chose for each restoration project. */
        val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trail_projects ADD COLUMN variantIndex INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v23 -> v24: name the exact AI model behind every generation (the old aiSource only said
         * online-vs-on-device, and "online" cascades through several models), plus a user-given
         * name for a whole meal.
         */
        val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE meal_log_items ADD COLUMN aiModel TEXT")
                db.execSQL("ALTER TABLE ai_reviews ADD COLUMN model TEXT")
                db.execSQL("ALTER TABLE gallery_foods ADD COLUMN aiModel TEXT")
                db.execSQL("ALTER TABLE exercise_entries ADD COLUMN aiModel TEXT")
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN name TEXT")
            }
        }

        /** v24 -> v25: a content-signature cache of AI food overviews, so the same food (database,
         *  collection, or hand-typed) reuses its overview instead of regenerating. */
        val MIGRATION_24_25 = object : Migration(24, 25) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS food_insights_cache (
                        signature TEXT PRIMARY KEY NOT NULL,
                        insightsJson TEXT NOT NULL,
                        generatedAt INTEGER NOT NULL
                    )
                """)
            }
        }

        /** v25 -> v26: tag a logged item with the dietary-rule categories it counts toward
         *  (dessert / fried / sugary drink), for the per-rule daily calorie caps. */
        val MIGRATION_25_26 = object : Migration(25, 26) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE meal_log_items ADD COLUMN ruleTags TEXT")
            }
        }

        /**
         * v26 -> v27: the AI-coach upgrade.
         *  - `meal_logs.context`: an optional one-tap situation tag ("Home"/"Restaurant"/…) so the
         *    review can see WHERE a meal happened, not just what it was.
         *  - `meal_logs.coachingTipJson`: a cached, meal-aware coaching tip (one green note per meal).
         *  - `context_notes`: the user's answers to the AI's per-period check-in questions, fed back
         *    into later reviews as remembered context.
         */
        val MIGRATION_26_27 = object : Migration(26, 27) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN context TEXT")
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN coachingTipJson TEXT")
                // No column DEFAULTs — matches the entity (defaults are applied in Kotlin), so the
                // schema hash lines up with what Room generates (cf. weight_entries / ai_reviews).
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS context_notes (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        date TEXT NOT NULL,
                        period TEXT NOT NULL,
                        question TEXT NOT NULL,
                        answer TEXT NOT NULL,
                        timestamp INTEGER NOT NULL
                    )
                """)
                db.execSQL("CREATE INDEX IF NOT EXISTS index_context_notes_date ON context_notes(date)")
            }
        }

        /** v27 -> v28: remember the meal-detail +/− "Amount" multiplier so it survives reopening
         *  the entry instead of resetting to 1 (grams/macros were already persisted; only the
         *  display count was forgotten). */
        val MIGRATION_27_28 = object : Migration(27, 28) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE meal_log_items ADD COLUMN servings INTEGER NOT NULL DEFAULT 1")
            }
        }

        /**
         * v28 -> v29: the Calistapp bridge. Exercise entries gain an `externalId` (the Calistapp
         * session id — a stable de-dupe key so re-transfers update rather than duplicate) and a
         * `detailsJson` blob (Calistapp's per-exercise breakdown + intensity, opaque to FitPal).
         * A UNIQUE index on `externalId` backs the upsert; NULLs (all pre-existing manual rows)
         * are distinct in SQLite so they don't collide.
         */
        val MIGRATION_28_29 = object : Migration(28, 29) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE exercise_entries ADD COLUMN externalId TEXT")
                db.execSQL("ALTER TABLE exercise_entries ADD COLUMN detailsJson TEXT")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_exercise_entries_externalId ON exercise_entries(externalId)")
            }
        }

        /**
         * v29 -> v30: meal times, caffeine, and the food-gap cache.
         *  - `meal_logs.timeSource`: where the meal's time came from (logged / photo / picked).
         *  - `meal_logs.loggedDuringFast`: logged while fasting with "log anyway" — breaks that day's
         *    fast even if the time is edited later (so a free time edit can't stand in for a pass).
         *  - `meal_log_items.caffeineMg`: caffeine in the portion; NULL = not known yet.
         *  - `food_extras`: the background check's per-food answers (fibre, vitamins, caffeine…) so
         *    each food is only checked once.
         */
        val MIGRATION_29_30 = object : Migration(29, 30) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN timeSource TEXT")
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN loggedDuringFast INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE meal_log_items ADD COLUMN caffeineMg REAL")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS food_extras (
                        `key` TEXT PRIMARY KEY NOT NULL,
                        valuesJson TEXT NOT NULL,
                        model TEXT,
                        checkedAt INTEGER NOT NULL
                    )
                """)
            }
        }

        /**
         * v30 -> v31: fibre in the food database, and a coach that remembers.
         *  - `usda_foods.fiberPer100g`: database foods carry their fibre (0 = unknown), so a database
         *    apple isn't logged with 0 g fibre.
         *  - `context_notes.kind`: "checkin" (the question asked before an unusual day's overview) or
         *    "followup" (the coach's question at the end of an overview, answered for the next one).
         *  - `ai_reviews.dataSignature`: the logged totals an overview was written from, so a later
         *    visit can tell it's out of date (food logged after it was written).
         */
        val MIGRATION_30_31 = object : Migration(30, 31) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE usda_foods ADD COLUMN fiberPer100g REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE context_notes ADD COLUMN kind TEXT NOT NULL DEFAULT 'checkin'")
                db.execSQL("ALTER TABLE ai_reviews ADD COLUMN dataSignature TEXT")
            }
        }

        /**
         * v32: `usda_foods.isDrink` — a database/barcode food known to be a drink from its source
         * (Open Food Facts beverage categories or an ml quantity; the built-in "Drinks" rows), so a
         * cached scan of water or a diet soda stays a drink even though its name says nothing.
         */
        val MIGRATION_31_32 = object : Migration(31, 32) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE usda_foods ADD COLUMN isDrink INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE usda_foods SET isDrink = 1 WHERE foodCategory = 'Drinks'")
            }
        }

        /**
         * v33: `meal_log_items.ruleParts` — which ingredients of a dish count toward each food limit, so
         * a dish with a little fried food in it counts only that part (see `DietaryTally`). NULL = the
         * whole item counts, which is what every older row did.
         */
        val MIGRATION_32_33 = object : Migration(32, 33) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE meal_log_items ADD COLUMN ruleParts TEXT")
            }
        }

        /**
         * 33 → 34 (docs/redesign/10): the meal planner's `planned_meals` (kept apart from meal_logs so
         * nothing planned ever counts) and `meal_logs.plannedMealId`, linking a logged meal to its recipe.
         */
        val MIGRATION_33_34 = object : Migration(33, 34) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS planned_meals (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, createdAt INTEGER NOT NULL, " +
                        "requestId TEXT NOT NULL, status TEXT NOT NULL, date TEXT, mealType TEXT, name TEXT NOT NULL, " +
                        "recipeJson TEXT NOT NULL, kcalPerServing REAL NOT NULL, proteinPerServing REAL NOT NULL, " +
                        "servings INTEGER NOT NULL, aiSource TEXT, aiModel TEXT, loggedMealLogId INTEGER)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_planned_meals_requestId ON planned_meals (requestId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_planned_meals_date ON planned_meals (date)")
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN plannedMealId INTEGER")
            }
        }

        /**
         * 34 → 35 (docs/redesign/16): food and drink per ingredient, so a dish can hold both. Water from
         * an item's drink ingredients gets its own column; every older item was all-drink or all-food.
         */
        val MIGRATION_34_35 = object : Migration(34, 35) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE meal_log_items ADD COLUMN drinkWaterMl REAL NOT NULL DEFAULT 0")
                db.execSQL("UPDATE meal_log_items SET drinkWaterMl = waterMl WHERE isDrink = 1")
            }
        }

        /**
         * 35 → 36 (docs/redesign/18): a meal's "how you felt" tags get their own column (#4), and what the
         * AI coach knows about the user gets its own table (#2).
         */
        val MIGRATION_35_36 = object : Migration(35, 36) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE meal_logs ADD COLUMN feelings TEXT")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS coach_memory (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, section TEXT NOT NULL, text TEXT NOT NULL, " +
                        "sourceDate TEXT NOT NULL, mine INTEGER NOT NULL DEFAULT 0, createdAt INTEGER NOT NULL, " +
                        "updatedAt INTEGER NOT NULL)"
                )
            }
        }

        /** 2.19 (the 1 Dec review, #3): "What we're working on" — why, what's tried, how it's going. */
        val MIGRATION_36_37 = object : Migration(36, 37) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE coach_memory ADD COLUMN reason TEXT")
                db.execSQL("ALTER TABLE coach_memory ADD COLUMN approach TEXT")
                db.execSQL("ALTER TABLE coach_memory ADD COLUMN status TEXT")
                db.execSQL("ALTER TABLE coach_memory ADD COLUMN reasonMine INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** 2.20 (spec 20 §4): menus the coach read, kept as text for "Recent menus". */
        val MIGRATION_37_38 = object : Migration(37, 38) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `menu_scans` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, `restaurant` TEXT NOT NULL, `answerJson` TEXT NOT NULL, " +
                        "`source` TEXT, `model` TEXT, `fancy` TEXT NOT NULL)"
                )
            }
        }

        /** 2.20 (spec 21): "Your new habit" — one habit at a time, and the ones you've built. */
        val MIGRATION_38_39 = object : Migration(38, 39) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `habits` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `text` TEXT NOT NULL, " +
                        "`short` TEXT NOT NULL, `reason` TEXT NOT NULL, `reasonsJson` TEXT NOT NULL, `cue` TEXT NOT NULL, " +
                        "`cueKind` TEXT NOT NULL, `cueDone` INTEGER NOT NULL, `why` TEXT NOT NULL, `tipsJson` TEXT NOT NULL, " +
                        "`meal` TEXT NOT NULL, `measure` TEXT NOT NULL, `status` TEXT NOT NULL, `proposedAt` INTEGER NOT NULL, " +
                        "`startedAt` INTEGER, `endedAt` INTEGER, `notes` TEXT NOT NULL, `mineText` INTEGER NOT NULL, " +
                        "`graduationAskedFor` TEXT, `source` TEXT, `model` TEXT)"
                )
            }
        }

        /** 39 → 40 (spec 22): scan counts on foods; a photo and a "How was it?" on recipes. */
        val MIGRATION_39_40 = object : Migration(39, 40) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE usda_foods ADD COLUMN scans INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE planned_meals ADD COLUMN photoPath TEXT")
                db.execSQL("ALTER TABLE planned_meals ADD COLUMN rating TEXT")
            }
        }

        /**
         * v40 -> v41: the Trail is retired (a new game replaces it later).
         *
         * Nothing is dropped, like the garden before it (v20 -> v21): Room ignores tables it doesn't declare, so
         * `trail_state`, `trail_projects`, `trail_unlocks` and `challenges` stay with whatever was in them. This
         * exists only because removing entities changes Room's schema hash.
         */
        val MIGRATION_40_41 = object : Migration(40, 41) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Intentionally empty, see above.
            }
        }

        /** v41 -> v42: FitLand's worlds, one row per year (docs/redesign/game/spec.md). */
        val MIGRATION_41_42 = object : Migration(41, 42) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `lands` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `year` INTEGER NOT NULL, " +
                        "`state` TEXT NOT NULL, `nextDate` TEXT NOT NULL, `playedDate` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, `endedAt` INTEGER, `picturePath` TEXT)"
                )
            }
        }
    }
}
