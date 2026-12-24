package com.fitpal.app.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.sqlite.db.SupportSQLiteDatabase
import com.fitpal.app.data.local.FitPalDatabase
import com.fitpal.app.data.repository.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Backup / restore / wipe of the user's own data — meals, weights, steps,
 * exercises, trail progress and saved foods. Deliberately EXCLUDES the bundled USDA food
 * database (`usda_foods`), which can be hundreds of MB and is re-downloadable.
 *
 * Export/import use a generic cursor↔JSON dump so they don't need per-table code.
 */
@Singleton
class DataManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: FitPalDatabase,
    private val settings: SettingsRepository
) {
    private val userTables = listOf(
        "meal_logs", "meal_log_items", "weight_entries", "step_entries",
        "exercise_entries", "gallery_foods", "gallery_ingredients",
        "gallery_categories", "saved_workouts",
        "ai_reviews",
        // The coach's memory: your check-in answers and your answers to its end-of-overview questions.
        // (Older backups don't have it — restore skips a table the file doesn't contain.)
        "context_notes",
        // The meal planner's ideas and scheduled meals (2.13).
        "planned_meals",
        // What the AI coach knows about you (2.18).
        "coach_memory",
        // Menus the coach read for "What should I order?" (2.20, text only).
        "menu_scans",
        // Your new habit and the habits you've built (2.20).
        "habits",
        // FitLand: the land being played and the finished ones (2.23). Pictures are redrawn, not backed up.
        "lands"
    )

    /** Write all user data as JSON to [uri]. Returns true on success. */
    suspend fun export(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val db = database.openHelper.writableDatabase
            val root = JSONObject().apply {
                put("app", "FitPal")
                put("schema", 11)
                put("exportedAt", System.currentTimeMillis())
            }
            for (table in userTables) root.put(table, dumpTable(db, table))
            // Custom barcode foods live in usda_foods (which we otherwise skip) — back up just those.
            root.put("custom_foods", dumpQuery(db, "SELECT * FROM usda_foods WHERE foodCategory = 'Custom'"))
            // Foods hidden from search are a preferences flag, not a table — back them up alongside.
            root.put("hidden_foods", JSONArray(settings.hiddenFoodIds.value.toList()))
            // "I ate earlier" fasting grace days are also a preferences flag.
            root.put("fasting_grace", JSONObject().apply { settings.fastingGrace.value.forEach { (k, v) -> put(k, v) } })
            // How the app looks and is laid out (Settings → Appearance / Home & screens). The launcher
            // icon isn't included — switching it can drop the home-screen shortcut, so it's never
            // changed without asking.
            root.put("appearance", JSONObject(settings.appearance.value.toJson()))
            root.put("widget_layouts", JSONObject(settings.exportWidgetLayoutsJson()))
            root.put("nav_config", JSONObject(settings.navConfig.value.toJson()))
            // Your day (Profile): wake-up and bedtime, in minutes of the day.
            root.put("your_day", JSONObject().put("wake", settings.wakeMinutes.value).put("bed", settings.bedMinutes.value))
            root.put("step_goal", settings.stepGoalManual.value)
            settings.homeStripBigger.value?.let { root.put("home_strip_bigger", it) }
            root.put("analytics_collapsed", JSONArray(settings.analyticsCollapsed.value.toList()))
            settings.clock24h.value?.let { root.put("clock_24h", it) }
            // The coach and the meal planner (docs/redesign/10).
            root.put("coach_enabled", settings.coachEnabled.value)
            root.put("planner_enabled", settings.plannerEnabled.value)
            root.put("land_enabled", settings.landEnabled.value)
            root.put("food_profile", JSONObject(settings.foodProfile.value.toJson()))
            settings.lastPlanRequest.takeIf { it.isNotBlank() }?.let { root.put("last_plan_request", JSONObject(it)) }
            root.put("dismissed_suggestions", JSONArray(settings.dismissedSuggestions.value.toList()))
            // Skipped weeks and months removed from the Coach tab (2.18).
            root.put("dismissed_reviews", JSONArray(settings.dismissedReviews.value.toList()))
            // Your meal tags, and when the coach memory last took in your answers (2.18).
            root.put("tag_settings", settings.tagSettings.value.toJson())
            root.put("memory_folded_at", settings.memoryFoldedAt.value)
            // Your drinks and the three on the caffeine planner (2.15).
            root.put("caffeine_drinks", JSONArray(com.fitpal.app.domain.Caffeine.drinksToJson(settings.caffeineDrinks.value)))
            root.put("caffeine_quick_drinks", JSONArray(settings.caffeineQuickDrinks.value))
            // The caffeine planner left open or folded (2.17).
            root.put("caffeine_planner_open", settings.caffeinePlannerOpen.value)
            root.put("weight_breakdown_open", settings.weightBreakdownOpen.value)
            root.put("habit_morning_line", settings.habitMorningLine.value)
            root.put("habit_before_meal", settings.habitBeforeMeal.value)
            // The Maintenance estimate card on resting or with activity (2.19).
            root.put("maintenance_with_activity", settings.maintenanceWithActivity.value)
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(root.toString().toByteArray(Charsets.UTF_8))
            } ?: return@withContext false
            true
        } catch (e: Exception) {
            false
        }
    }

    /** Replace user data with the contents of the JSON at [uri]. Returns true on success. */
    suspend fun import(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val text = context.contentResolver.openInputStream(uri)?.use {
                it.readBytes().toString(Charsets.UTF_8)
            } ?: return@withContext false
            val root = JSONObject(text)
            val db = database.openHelper.writableDatabase
            db.beginTransaction()
            try {
                for (table in userTables) {
                    val rows = root.optJSONArray(table) ?: continue
                    db.execSQL("DELETE FROM $table")
                    for (i in 0 until rows.length()) {
                        val obj = rows.optJSONObject(i) ?: continue
                        db.insert(table, SQLiteDatabase.CONFLICT_REPLACE, rowToValues(obj))
                    }
                }
                // Backups from before 2.16 have no drinkWaterMl: a drink's water was all "drinks".
                db.execSQL("UPDATE meal_log_items SET drinkWaterMl = waterMl WHERE isDrink = 1 AND drinkWaterMl = 0")
                // Custom barcode foods: upsert into usda_foods WITHOUT wiping the food table.
                root.optJSONArray("custom_foods")?.let { rows ->
                    for (i in 0 until rows.length()) {
                        val obj = rows.optJSONObject(i) ?: continue
                        db.insert("usda_foods", SQLiteDatabase.CONFLICT_REPLACE, rowToValues(obj))
                    }
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            // Hidden-food flags live in preferences, not the DB — restore them after the DB import.
            root.optJSONArray("hidden_foods")?.let { arr ->
                val ids = (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }.toSet()
                settings.setHiddenFoodIds(ids)
            }
            root.optJSONObject("fasting_grace")?.let { obj ->
                val grace = buildMap { obj.keys().forEach { k -> put(k, obj.optInt(k)) } }
                settings.setFastingGrace(grace)
            }
            // Backups from before 2.5 have none of these — the current look and layout stay as they are.
            root.optJSONObject("appearance")?.let { settings.setAppearance(com.fitpal.app.ui.theme.Appearance.fromJson(it.toString())) }
            root.optJSONObject("widget_layouts")?.let { settings.importWidgetLayoutsJson(it.toString()) }
            root.optJSONObject("nav_config")?.let { settings.setNavConfig(com.fitpal.app.domain.model.NavConfig.fromJson(it.toString())) }
            if (root.has("step_goal")) settings.setStepGoalManual(root.optInt("step_goal", 0))
            if (root.has("clock_24h")) settings.setClock24h(root.optBoolean("clock_24h", false))
            if (root.has("coach_enabled")) settings.setCoachEnabled(root.optBoolean("coach_enabled", true))
            if (root.has("planner_enabled")) settings.setPlannerEnabled(root.optBoolean("planner_enabled", true))
            if (root.has("land_enabled")) settings.setLandEnabled(root.optBoolean("land_enabled", true))
            root.optJSONObject("food_profile")?.let { settings.setFoodProfile(com.fitpal.app.domain.model.FoodProfile.fromJson(it.toString())) }
            root.optJSONObject("last_plan_request")?.let { settings.lastPlanRequest = it.toString() }
            root.optJSONArray("dismissed_suggestions")?.let { arr ->
                settings.setDismissedSuggestions((0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }.toSet())
            }
            root.optJSONArray("dismissed_reviews")?.let { arr ->
                settings.setDismissedReviews((0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }.toSet())
            }
            root.optString("tag_settings").takeIf { it.isNotBlank() }?.let {
                settings.setTagSettings(com.fitpal.app.domain.model.TagSettings.fromJson(it))
            }
            if (root.has("memory_folded_at")) settings.setMemoryFoldedAt(root.optLong("memory_folded_at", 0L))
            root.optJSONArray("caffeine_drinks")?.let { arr ->
                com.fitpal.app.domain.Caffeine.drinksFromJson(arr.toString())?.let(settings::setCaffeineDrinks)
            }
            root.optJSONArray("caffeine_quick_drinks")?.let { arr ->
                settings.setCaffeineQuickDrinks((0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } })
            }
            if (root.has("caffeine_planner_open")) settings.setCaffeinePlannerOpen(root.optBoolean("caffeine_planner_open", true))
            if (root.has("weight_breakdown_open")) settings.setWeightBreakdownOpen(root.optBoolean("weight_breakdown_open", false))
            if (root.has("habit_morning_line")) settings.setHabitMorningLine(root.optBoolean("habit_morning_line", true))
            if (root.has("habit_before_meal")) settings.setHabitBeforeMeal(root.optBoolean("habit_before_meal", true))
            if (root.has("maintenance_with_activity")) settings.setMaintenanceWithActivity(root.optBoolean("maintenance_with_activity", false))
            root.optJSONArray("analytics_collapsed")?.let { arr ->
                settings.setAnalyticsCollapsed((0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }.toSet())
            }
            if (root.has("home_strip_bigger")) settings.setHomeStripBigger(root.optString("home_strip_bigger").takeIf { it.isNotBlank() })
            root.optJSONObject("your_day")?.let { day ->
                if (day.has("wake")) settings.setWakeMinutes(day.optInt("wake", SettingsRepository.DEFAULT_WAKE_MINUTES))
                if (day.has("bed")) settings.setBedMinutes(day.optInt("bed", SettingsRepository.DEFAULT_BED_MINUTES))
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Delete all user data (keeps the downloaded food database). Goes through the
     * Room DAOs so every observing screen (Home, Analytics…) refreshes at once.
     */
    suspend fun clearUserData() = withContext(Dispatchers.IO) {
        database.mealLogDao().clearAllMealItems()
        database.mealLogDao().clearAllMealLogs()
        database.weightDao().clearAll()
        database.stepDao().clearAll()
        database.exerciseDao().clearAll()
        database.exerciseDao().clearAllSavedWorkouts()
        database.galleryDao().clearAllIngredients()
        database.galleryDao().clearAllFoods()
        database.galleryDao().clearAllCategories()
        // What the retired Trail left behind (its tables stay on older installs; new ones never had them).
        listOf("trail_state", "trail_projects", "trail_unlocks", "challenges").forEach { table ->
            runCatching { database.openHelper.writableDatabase.execSQL("DELETE FROM $table") }
        }
        database.aiReviewDao().clearAll()
        // FitLand starts over with the log it grew from.
        database.landDao().clearAll()
    }

    private fun dumpTable(db: SupportSQLiteDatabase, table: String): JSONArray =
        dumpQuery(db, "SELECT * FROM $table")

    private fun dumpQuery(db: SupportSQLiteDatabase, sql: String): JSONArray {
        val arr = JSONArray()
        db.query(sql).use { c ->
            while (c.moveToNext()) {
                val row = JSONObject()
                for (i in 0 until c.columnCount) {
                    val name = c.getColumnName(i)
                    when (c.getType(i)) {
                        Cursor.FIELD_TYPE_NULL -> row.put(name, JSONObject.NULL)
                        Cursor.FIELD_TYPE_INTEGER -> row.put(name, c.getLong(i))
                        Cursor.FIELD_TYPE_FLOAT -> row.put(name, c.getDouble(i))
                        else -> row.put(name, c.getString(i))
                    }
                }
                arr.put(row)
            }
        }
        return arr
    }

    private fun rowToValues(obj: JSONObject): ContentValues {
        val cv = ContentValues()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (obj.isNull(k)) {
                cv.putNull(k)
                continue
            }
            when (val v = obj.get(k)) {
                is Int -> cv.put(k, v)
                is Long -> cv.put(k, v)
                is Double -> cv.put(k, v)
                is Boolean -> cv.put(k, if (v) 1 else 0)
                else -> cv.put(k, v.toString())
            }
        }
        return cv
    }
}
