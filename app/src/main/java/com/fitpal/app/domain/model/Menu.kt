package com.fitpal.app.domain.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * "What should I order?" (spec 20 §4): a restaurant menu as the AI read it, and up to three picks for this person
 * today, each in a different kind ([MenuCategory]). FitPal draws the icon and colour for a kind, so the AI only says
 * which kind it is.
 */
data class MenuDish(
    val name: String,
    val section: String = "",
    val description: String = "",
    val price: String = "",
    val kcal: Float,
    val protein: Float,
    val fat: Float,
    val carbs: Float,
    val fiber: Float = 0f,
    /** The menu printed the calories (not the AI's estimate). */
    val printedKcal: Boolean = false,
    val isDrink: Boolean = false,
    /** One portion's weight (g, or ml for a drink) — the AI's estimate. */
    val grams: Float = 350f
)

enum class MenuCategory(val id: String) {
    PROTEIN("protein"), FIBRE("fibre"), LIGHT("light"), SWEET("sweet"), HUNGRY("hungry"), QUICK("quick"), BALANCED("balanced");

    companion object {
        fun from(raw: String?): MenuCategory {
            val s = raw?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.id == s }
                ?: when {
                    "protein" in s -> PROTEIN
                    "fib" in s -> FIBRE
                    "light" in s || "low" in s -> LIGHT
                    "sweet" in s || "dessert" in s -> SWEET
                    "hungry" in s || "filling" in s -> HUNGRY
                    "quick" in s || "fast" in s -> QUICK
                    else -> BALANCED
                }
        }
    }
}

data class MenuPick(
    /** Exactly a dish's name from [MenuAnswer.dishes]. */
    val dish: String,
    val category: MenuCategory,
    /** The kind as a short title the coach wrote ("Protein boost", "Sweet tooth, kept light"). */
    val label: String,
    /** One line, why it's right today. */
    val why: String,
    /** The longer reason, shown when the line is tapped. */
    val detail: String = "",
    /** What to ask the waiter ("no oil drizzle"); empty = none. */
    val tip: String = "",
    /** How it suits the active habit (spec 21); empty = it doesn't touch it. */
    val habitFit: String = "",
    val kcal: Float,
    val protein: Float,
    val fat: Float,
    val carbs: Float,
    val fiber: Float = 0f,
    /** Set by [com.fitpal.app.domain.MenuChecks]: e.g. "after your fast opens at 12:00". */
    val note: String = "",
    val grams: Float = 350f
)

data class MenuAnswer(
    val restaurant: String,
    val dishes: List<MenuDish>,
    val picks: List<MenuPick>,
    /** Set by the checks when nothing on the menu fits today's numbers and the closest one is shown. */
    val nothingFits: Boolean = false
) {
    fun toJson(): String = JSONObject()
        .put("restaurant", restaurant)
        .put("nothingFits", nothingFits)
        .put("dishes", JSONArray().apply { dishes.forEach { put(dishJson(it)) } })
        .put("picks", JSONArray().apply { picks.forEach { put(pickJson(it)) } })
        .toString()

    companion object {
        private fun dishJson(d: MenuDish) = JSONObject()
            .put("name", d.name).put("section", d.section).put("description", d.description).put("price", d.price)
            .put("kcal", d.kcal.toDouble()).put("protein", d.protein.toDouble()).put("fat", d.fat.toDouble())
            .put("carbs", d.carbs.toDouble()).put("fiber", d.fiber.toDouble()).put("printedKcal", d.printedKcal).put("isDrink", d.isDrink)
            .put("grams", d.grams.toDouble())

        private fun pickJson(p: MenuPick) = JSONObject()
            .put("dish", p.dish).put("category", p.category.id).put("label", p.label).put("why", p.why).put("detail", p.detail)
            .put("tip", p.tip).put("habitFit", p.habitFit).put("note", p.note)
            .put("kcal", p.kcal.toDouble()).put("protein", p.protein.toDouble()).put("fat", p.fat.toDouble())
            .put("carbs", p.carbs.toDouble()).put("fiber", p.fiber.toDouble()).put("grams", p.grams.toDouble())

        fun fromJson(raw: String?): MenuAnswer? = runCatching {
            val o = JSONObject(raw ?: return null)
            val dishes = o.optJSONArray("dishes")?.let { a ->
                (0 until a.length()).mapNotNull { i ->
                    val d = a.optJSONObject(i) ?: return@mapNotNull null
                    MenuDish(
                        d.optString("name"), d.optString("section"), d.optString("description"), d.optString("price"),
                        d.optDouble("kcal", 0.0).toFloat(), d.optDouble("protein", 0.0).toFloat(), d.optDouble("fat", 0.0).toFloat(),
                        d.optDouble("carbs", 0.0).toFloat(), d.optDouble("fiber", 0.0).toFloat(), d.optBoolean("printedKcal"), d.optBoolean("isDrink"),
                        d.optDouble("grams", 350.0).toFloat()
                    )
                }
            }.orEmpty()
            val picks = o.optJSONArray("picks")?.let { a ->
                (0 until a.length()).mapNotNull { i ->
                    val p = a.optJSONObject(i) ?: return@mapNotNull null
                    MenuPick(
                        p.optString("dish"), MenuCategory.from(p.optString("category")), p.optString("label"), p.optString("why"),
                        p.optString("detail"), p.optString("tip"), p.optString("habitFit"),
                        p.optDouble("kcal", 0.0).toFloat(), p.optDouble("protein", 0.0).toFloat(), p.optDouble("fat", 0.0).toFloat(),
                        p.optDouble("carbs", 0.0).toFloat(), p.optDouble("fiber", 0.0).toFloat(), p.optString("note"),
                        p.optDouble("grams", 350.0).toFloat()
                    )
                }
            }.orEmpty()
            MenuAnswer(o.optString("restaurant"), dishes, picks, o.optBoolean("nothingFits"))
        }.getOrNull()
    }
}
