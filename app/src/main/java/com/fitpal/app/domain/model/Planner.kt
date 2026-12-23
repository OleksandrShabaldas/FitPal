package com.fitpal.app.domain.model

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/*
 * The meal planner's shapes (docs/redesign/10): what to plan (the short form before each plan) and a
 * planned recipe (what comes back). Recipes keep the app's own Ingredient so a planned meal's numbers
 * mean exactly what a logged one's do.
 */

/** What to plan: one meal, a whole day or a whole week. */
enum class PlanScope(val label: String, val mealType: String?) {
    BREAKFAST("Breakfast", MealTypes.BREAKFAST),
    LUNCH("Lunch", MealTypes.LUNCH),
    DINNER("Dinner", MealTypes.DINNER),
    SNACK("Snack", MealTypes.SNACK),
    DAY("Whole day", null),
    WEEK("Whole week", null);

    val isOneMeal: Boolean get() = mealType != null
}

/** What the meal is for. COACH = let the coach decide (the default). */
enum class PlanGoal(val label: String, val prompt: String) {
    COACH("Let the coach decide", "whatever helps most today"),
    PROTEIN("Hit my protein", "plenty of protein toward the day's target"),
    COMFORT("Comfort after a long day", "a warm, comforting meal after a long day"),
    LOW_CAL("Low calorie but filling", "few calories but very filling (volume, protein, fibre)"),
    FIT_LEFT("Fit what's left today", "fitting what's left of today's calories and protein")
}

/**
 * The per-plan form, every step with a default so "Generate" works from step one. Kept as the last
 * request (JSON in settings) to prefill the next.
 */
data class PlanRequest(
    val scope: PlanScope = PlanScope.DINNER,
    /** The day to plan (one meal / whole day) or the first day (week). */
    val date: LocalDate = LocalDate.now(),
    val have: List<String> = emptyList(),
    val onlyHave: Boolean = false,
    /** Budget in the phone's currency per [budgetPer]; null = no budget. Only with [onlyHave] off. */
    val budget: Float? = null,
    val budgetPer: String = "meal",
    val feel: String = "",
    val feelPills: Set<String> = emptySet(),
    val goal: PlanGoal = PlanGoal.COACH,
    /** null = any cuisine. */
    val cuisine: String? = null,
    val timeMinutes: Int = 30,
    val servings: Int = 1,
    /** How big this one meal should be, when the user set it on the form; null = worked out ([com.fitpal.app.domain.MealSize]). */
    val kcal: Int? = null
) {
    /** The days this plan covers. */
    val days: List<LocalDate> get() = if (scope == PlanScope.WEEK) (0L until 7L).map { date.plusDays(it) } else listOf(date)

    fun toJson(): String = JSONObject()
        .put("scope", scope.name).put("date", date.toString())
        .put("have", JSONArray(have)).put("onlyHave", onlyHave)
        .apply { budget?.let { put("budget", it.toDouble()) } }
        .put("budgetPer", budgetPer).put("feel", feel).put("feelPills", JSONArray(feelPills.toList()))
        .put("goal", goal.name).apply { cuisine?.let { put("cuisine", it) } }
        .put("timeMinutes", timeMinutes).put("servings", servings).apply { kcal?.let { put("kcal", it) } }
        .toString()

    companion object {
        val FEEL_PILLS = listOf("Something warm", "Fresh & light", "Hearty", "Sweet", "Crunchy", "Spicy", "Surprise me")
        val TIMES = listOf(10, 20, 30, 45, 60)

        /** The last request, with its day moved to today when it's in the past. */
        fun fromJson(json: String?): PlanRequest {
            if (json.isNullOrBlank()) return PlanRequest()
            return runCatching {
                val o = JSONObject(json)
                fun strings(key: String) = o.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } }.orEmpty()
                val date = runCatching { LocalDate.parse(o.optString("date")) }.getOrNull()?.takeIf { !it.isBefore(LocalDate.now()) } ?: LocalDate.now()
                PlanRequest(
                    scope = PlanScope.entries.firstOrNull { it.name == o.optString("scope") } ?: PlanScope.DINNER,
                    date = date,
                    have = strings("have"),
                    onlyHave = o.optBoolean("onlyHave", false),
                    budget = if (o.has("budget")) o.optDouble("budget").toFloat().takeIf { it > 0f } else null,
                    budgetPer = o.optString("budgetPer", "meal").ifBlank { "meal" },
                    feel = o.optString("feel"),
                    feelPills = strings("feelPills").toSet(),
                    goal = PlanGoal.entries.firstOrNull { it.name == o.optString("goal") } ?: PlanGoal.COACH,
                    cuisine = o.optString("cuisine").takeIf { it.isNotBlank() },
                    timeMinutes = o.optInt("timeMinutes", 30),
                    servings = o.optInt("servings", 1).coerceIn(1, 8),
                    kcal = o.optInt("kcal", 0).takeIf { it > 0 }
                )
            }.getOrDefault(PlanRequest())
        }
    }
}

/** One ingredient of a recipe, per serving the user eats, and whether they already have it. */
data class RecipeIngredient(
    val ingredient: Ingredient,
    val have: Boolean,
    /** Its grams when the steps were written: what their amounts scale from ([com.fitpal.app.domain.RecipeAmounts]). */
    val baseGrams: Float? = null,
    /** Added by the user afterwards, so no step mentions it. */
    val added: Boolean = false,
    /** How you'd count it ("3×", "2 tbsp"), from the AI or the recipe's steps; null = the built-in table ([com.fitpal.app.domain.KitchenUnits]). */
    val unit: com.fitpal.app.domain.KitchenUnit? = null
)

/**
 * One step of a planned recipe (docs/redesign/14): its phase (prep / cook / serve), a short title,
 * the full instruction (how much, how hot, how long, how to tell it's done), the ingredients it uses
 * with their amounts, and [minutes] when the step is waiting (simmer, bake, rest) — what cook mode's
 * timer counts down. Recipes planned before 2.15 have only [text].
 */
data class RecipeStep(
    val text: String,
    val title: String = "",
    val phase: String = "",
    val uses: List<String> = emptyList(),
    val minutes: Int? = null,
    /** The tools this step needs ("Small pot"); empty = read from the text ([com.fitpal.app.domain.Kitchen]). */
    val tools: List<String> = emptyList()
) {
    fun toJson(): JSONObject = JSONObject()
        .put("text", text).put("title", title).put("phase", phase).put("uses", JSONArray(uses)).put("tools", JSONArray(tools))
        .apply { minutes?.let { put("minutes", it) } }

    companion object {
        const val PREP = "prep"
        const val COOK = "cook"
        const val SERVE = "serve"

        /** The order phases are shown in. */
        val PHASES = listOf(PREP, COOK, SERVE)

        /** A model's phase word as prep / cook / serve ("" when it gave none). */
        fun phaseOf(raw: String): String = when (raw.trim().lowercase()) {
            "" -> ""
            "prep", "preparation", "prepare", "mise en place", "before you start" -> PREP
            "serve", "serving", "to serve", "plate", "plating", "finish" -> SERVE
            else -> COOK
        }

        /**
         * A step as a model or a stored recipe wrote it: a plain string (every recipe before 2.15)
         * or an object `{phase, title, text, uses, minutes}`. Leading "1." numbering is dropped (the
         * screen numbers the steps); a timer only from 1 to 600 minutes. Null for an empty one.
         */
        fun from(value: Any?): RecipeStep? = when (value) {
            is String -> clean(value).takeIf { it.isNotEmpty() }?.let { RecipeStep(text = it) }
            is JSONObject -> {
                val text = clean(value.optString("text").ifBlank { value.optString("step") }.ifBlank { value.optString("instruction") })
                val title = clean(value.optString("title"))
                if (text.isEmpty() && title.isEmpty()) null
                else RecipeStep(
                    text = text.ifEmpty { title },
                    title = if (text.isEmpty()) "" else title,
                    phase = phaseOf(value.optString("phase")),
                    uses = value.optJSONArray("uses")?.let { a ->
                        (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() }
                    }.orEmpty(),
                    minutes = (if (value.has("minutes")) value.optInt("minutes", 0) else value.optInt("timer", 0))
                        .takeIf { it in 1..600 },
                    tools = value.optJSONArray("tools")?.let { a ->
                        (0 until a.length()).map { a.optString(it).trim().take(40) }.filter { it.isNotEmpty() }.map { it.replaceFirstChar { c -> c.uppercase() } }
                    }.orEmpty()
                )
            }
            else -> null
        }

        /** Every readable step of a JSON array, in order. */
        fun listFrom(array: JSONArray?): List<RecipeStep> =
            if (array == null) emptyList() else (0 until array.length()).mapNotNull { from(array.opt(it)) }

        private fun clean(s: String): String = s.trim().replace(Regex("^\\d+[.)]\\s*"), "")
    }
}

/** A complete planned meal: what to cook, how, and what it brings per serving. */
data class PlannedRecipe(
    val name: String,
    val mealType: String,
    /** Which day of the plan (0 = its first day). */
    val dayOffset: Int = 0,
    val cuisine: String = "",
    val timeMinutes: Int = 0,
    val servings: Int = 1,
    val difficulty: String = "",
    val whyItFits: String = "",
    val ingredients: List<RecipeIngredient> = emptyList(),
    val steps: List<RecipeStep> = emptyList(),
    val tips: List<String> = emptyList(),
    /** Allergies found in the ingredients by the code check (see `Allergens`) — blocks scheduling. */
    val allergens: Set<String> = emptySet(),
    /** Ingredients the user took out; the steps still mention them, marked. */
    val removed: List<String> = emptyList(),
    /** Kcal per portion as FitPal planned it, before any edit; 0 = not known. The coach compares what was eaten with it. */
    val plannedKcal: Float = 0f,
    /** The steps' amounts are tied to the ingredients ([com.fitpal.app.domain.RecipeAmounts.bind]). */
    val bound: Boolean = false
) {
    val kcal: Float get() = ingredients.sumOf { it.ingredient.calories.toDouble() }.toFloat()
    val protein: Float get() = ingredients.sumOf { it.ingredient.protein.toDouble() }.toFloat()
    val fat: Float get() = ingredients.sumOf { it.ingredient.fat.toDouble() }.toFloat()
    val carbs: Float get() = ingredients.sumOf { it.ingredient.carbs.toDouble() }.toFloat()
    val fiber: Float get() = ingredients.sumOf { it.ingredient.fiber.toDouble() }.toFloat()
}

/** One line of a plan's shopping list. */
data class ShoppingItem(val name: String, val amount: String, val estimatedCost: Float? = null)
