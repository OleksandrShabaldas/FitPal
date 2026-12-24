package com.fitpal.app.ml

import android.graphics.RectF
import com.fitpal.app.domain.PortionSize
import com.fitpal.app.domain.model.CoachingTip
import com.fitpal.app.domain.model.DetectedFood
import com.fitpal.app.domain.model.ChoiceGroup
import com.fitpal.app.domain.model.HealthSwap
import com.fitpal.app.domain.model.Ingredient
import com.fitpal.app.domain.model.MealInsights
import com.fitpal.app.domain.model.Micronutrients
import com.fitpal.app.domain.model.ScoreFactor
import com.fitpal.app.domain.model.TipType
import org.json.JSONArray
import org.json.JSONObject

/** The online vision result: the plate's foods + optional candidate dishes to pick between. */
data class VisionResult(
    val foods: List<DetectedFood>,
    val dishCandidates: List<DetectedFood>
)

/**
 * The on-device dish step's answer (docs/redesign/08): either the plate's separate [dishes] (fish and
 * chips + a side salad = two), or — when it's one dish — likely names for it as [candidates], most
 * likely first, each holding all the loose items. At most one of the two is non-empty.
 */
data class DishResult(
    val dishes: List<DetectedFood> = emptyList(),
    val candidates: List<DetectedFood> = emptyList()
)

/**
 * Turns the AI's JSON reply into our domain models. Shared by the on-device engine
 * ([LlmIngredientEngine]) and the online engine ([RemoteIngredientEngine]) so both
 * speak one contract — see [FoodPrompts] for the JSON shape these expect.
 *
 * Deliberately forgiving: small/old models emit slightly malformed JSON, extra prose,
 * or alternate key spellings, so everything here degrades gracefully rather than throwing.
 */
object FoodJsonParser {

    val EMPTY_INSIGHTS = MealInsights(
        healthScore = 5,
        scoreFactors = emptyList(),
        healthSwaps = emptyList(),
        energyImpact = "",
        moodImpact = "",
        pairingRecommendations = emptyList()
    )

    // ---------------- Health swaps ----------------

    private val SWAP_LINE = Regex("SWAP:\\s*(.+?)\\s*->\\s*(.+?)\\s*\\|\\s*(.+)")

    /** Words too generic to prove a swap is talking about a food that's really in the meal. */
    private val SWAP_STOPWORDS = setOf(
        "with", "and", "the", "of", "your", "some", "fresh", "raw", "cooked", "plain",
        "whole", "large", "small", "medium", "regular", "white", "brown", "portion", "serving"
    )

    /**
     * Parse the `SWAP: x -> y | why` lines of a per-item insight, keeping only swaps that
     * name something actually in the meal.
     *
     * Models like to suggest replacing food that isn't there ("swap the mayo" on a plate with
     * no mayo). The prompt asks them not to; this makes sure. Pass every real name — the
     * dish plus its ingredients — in [presentFoods].
     */
    fun parseItemSwaps(response: String, presentFoods: List<String>): List<HealthSwap> {
        val swaps = SWAP_LINE.findAll(response)
            .map { HealthSwap(it.groupValues[1].trim(), it.groupValues[2].trim(), it.groupValues[3].trim()) }
            .toList()
        return groundSwaps(swaps, presentFoods)
    }

    /** Drop any swap whose "from" doesn't correspond to something in [presentFoods]. */
    fun groundSwaps(swaps: List<HealthSwap>, presentFoods: List<String>): List<HealthSwap> {
        val names = presentFoods.map(::normaliseFoodName).filter { it.isNotEmpty() }
        if (names.isEmpty()) return swaps   // nothing to check against — don't throw away advice
        val tokens = names.flatMap(::significantWords).toSet()
        return swaps.filter { swap ->
            val from = normaliseFoodName(swap.original)
            from.isNotEmpty() && (
                names.any { it.contains(from) || from.contains(it) } ||
                    significantWords(from).any { it in tokens }
                )
        }
    }

    private fun normaliseFoodName(raw: String): String =
        raw.lowercase().replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()

    private fun significantWords(normalised: String): List<String> =
        normalised.split(" ").filter { it.length >= 4 && it !in SWAP_STOPWORDS }

    /** Whether a reply carries a "choices" key at all — an empty list counts (Edit with AI, #8). */
    fun hasChoicesKey(raw: String): Boolean = Regex("\"choices\"\\s*:").containsMatchIn(raw)

    fun parseFoods(raw: String, measure: Boolean = false): List<DetectedFood> {
        val json = extractJsonObject(raw)

        val bareItems = json?.optJSONArray("items")
        if (json?.optJSONArray("foods") == null && bareItems != null) {
            return (0 until bareItems.length())
                .mapNotNull { bareItems.optJSONObject(it) }
                .mapNotNull { obj ->
                    parseIngredientObject(obj, measure)?.let {
                        val drink = drinkFlag(obj, it.name)
                        buildFood(it.name, it.grams, withDrinkWater(listOf(it), drink), emptyList(), drink)
                    }
                }
        }

        val foodObjects: List<JSONObject> = json?.optJSONArray("foods")
            ?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) } }
            ?: salvageArrayObjects(raw)

        return allFoodObjects(raw, foodObjects).mapNotNull { foodFromObject(it, measure) }
    }

    /**
     * Every food in the reply. A model that closes its list too early and carries on ("]}, {"name":…") still parses,
     * as only the first part, and the rest used to vanish without a trace. So the raw text is read too, and wins when
     * it holds more foods.
     */
    private fun allFoodObjects(raw: String, parsed: List<JSONObject>): List<JSONObject> {
        val found = salvageArrayObjects(raw).filter { o ->
            o.optString("name").isNotBlank() && (o.optJSONArray("items") ?: o.optJSONArray("ingredients") ?: o.opt("kcalPer100g")) != null
        }
        return if (found.size > parsed.size) found else parsed
    }

    /** A described meal: the foods with the user's words each one covers ([DescriptionReader] checks them). */
    fun parseDescription(raw: String): DescribedMeal {
        val json = extractJsonObject(raw)
        val array = json?.optJSONArray("foods")
        // The bare {"items":[…]} shape has nowhere to say it.
        if (array == null && json?.optJSONArray("items") != null) return DescribedMeal(parseFoods(raw).map { SaidFood(it, emptyList()) })
        val objects = array?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } } ?: salvageArrayObjects(raw)
        return DescribedMeal(
            foods = allFoodObjects(raw, objects).mapNotNull { o -> foodFromObject(o)?.let { SaidFood(it, phrases(o, "said")) } },
            parts = json?.let { phrases(it, "parts") }.orEmpty(),
            notFood = json?.let { phrases(it, "notFood") }.orEmpty()
        )
    }

    /** A list of phrases, or a single one written as a plain string. */
    private fun phrases(obj: JSONObject, key: String): List<String> {
        val list = obj.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.optString(it) } }
            ?: listOfNotNull(obj.opt(key) as? String)
        return list.map { it.trim() }.filter { it.isNotEmpty() }
    }

    /**
     * Parse the richer ONLINE vision reply ({"foods":[...],"dishCandidates":[...]}): the confident
     * plate decomposition, plus — only when the plate is one ambiguous dish — 2-3 candidate dishes
     * to pick from. Each candidate re-names the same ingredients and carries its own choices.
     *
     * With [measure] the weights come from the sizes the model gave ([com.fitpal.app.domain.PortionSize]);
     * off when the user's note already says the weight.
     */
    fun parseVisionResult(raw: String, measure: Boolean = true): VisionResult {
        val foods = parseFoods(raw, measure)
        val json = extractJsonObject(raw)
        val arr = json?.optJSONArray("dishCandidates")
        val candidates = mutableListOf<DetectedFood>()
        // Drinks are never merged into a candidate dish — they stay their own foods next to it.
        val dishFoods = foods.filterNot { it.isDrink }
        if (arr != null && dishFoods.isNotEmpty()) {
            val baseIngredients = dishFoods.flatMap { it.ingredients }
            val totalGrams = baseIngredients.sumOf { it.grams.toDouble() }.toFloat()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name").trim()
                if (name.isEmpty()) continue
                candidates.add(
                    buildFood(
                        label = name,
                        grams = totalGrams,
                        ingredients = baseIngredients,
                        choices = parseChoices(obj.optJSONArray("choices"), baseIngredients),
                        isDrink = false
                    )
                )
            }
        }
        return VisionResult(foods, candidates)
    }

    /**
     * Read the dish step's groups: `{"dishes":[{"name","items":[…],"also":[…],"choices":[…]}]}` —
     * one entry per separate dish, naming which of the loose [baseIngredients] belong to it. Two or
     * more groups with items → that many dishes (an item no group claimed joins the first, so nothing
     * is lost). One group → one dish of everything, with its name and its "also" names as candidates.
     * An answer in the older shape (several names, no "items") is read as candidates, as before.
     */
    fun parseDishGroups(raw: String, baseIngredients: List<Ingredient>): DishResult {
        val json = extractJsonObject(raw) ?: return DishResult()
        val arr = json.optJSONArray("dishes") ?: return DishResult()
        val groups = (0 until arr.length()).mapNotNull { i ->
            val obj = arr.optJSONObject(i) ?: return@mapNotNull null
            val name = obj.optString("name").trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            fun strings(key: String) = obj.optJSONArray(key)?.let { a ->
                (0 until a.length()).mapNotNull { a.optString(it).trim().takeIf { s -> s.isNotEmpty() } }
            }.orEmpty()
            DishGroup(name, strings("items"), strings("also"), obj.optJSONArray("choices"))
        }
        if (groups.isEmpty()) return DishResult()
        val totalGrams = baseIngredients.sumOf { it.grams.toDouble() }.toFloat()
        fun wholePlate(name: String, choices: JSONArray?) = buildFood(
            label = name, grams = totalGrams, ingredients = baseIngredients,
            choices = parseChoices(choices, baseIngredients, ON_DEVICE_CHOICE_GROUPS), isDrink = false
        )

        // The older answer: every entry is a guess at the same one dish.
        if (groups.none { it.items.isNotEmpty() }) return DishResult(candidates = groups.map { wholePlate(it.name, it.choices) })

        // Hand each loose item to the group that names it: the exact name first, then a containing one.
        val owner = IntArray(baseIngredients.size) { -1 }
        fun norm(s: String) = s.lowercase().trim()
        groups.forEachIndexed { g, group ->
            group.items.forEach { item ->
                val n = norm(item)
                val i = baseIngredients.indices.firstOrNull { owner[it] == -1 && norm(baseIngredients[it].name) == n }
                    ?: baseIngredients.indices.firstOrNull {
                        val b = norm(baseIngredients[it].name)
                        owner[it] == -1 && (b.contains(n) || n.contains(b))
                    }
                if (i != null) owner[i] = g
            }
        }
        val claimed = groups.indices.filter { g -> owner.any { it == g } }
        if (claimed.size <= 1) {
            val main = groups[claimed.firstOrNull() ?: 0]
            return DishResult(candidates = listOf(wholePlate(main.name, main.choices)) + main.also.map { wholePlate(it, null) })
        }
        baseIngredients.indices.forEach { if (owner[it] == -1) owner[it] = claimed.first() }
        val dishes = claimed.map { g ->
            val items = baseIngredients.filterIndexed { i, _ -> owner[i] == g }
            buildFood(
                label = groups[g].name,
                grams = items.sumOf { it.grams.toDouble() }.toFloat(),
                ingredients = items,
                choices = parseChoices(groups[g].choices, items, ON_DEVICE_CHOICE_GROUPS),
                isDrink = false
            )
        }
        return DishResult(dishes = dishes)
    }

    /** The planner's answer: the day's recipes and its shopping list (docs/redesign/10). */
    data class ParsedPlan(
        val meals: List<com.fitpal.app.domain.model.PlannedRecipe>,
        val shopping: List<com.fitpal.app.domain.model.ShoppingItem>
    )

    /**
     * Read a plan: `{"meals":[{mealType,name,cuisine,timeMinutes,servings,difficulty,whyItFits,
     * ingredients[],steps[],tips[]}],"shopping":[…]}`. Ingredients go through the same lenient item
     * reader as food recognition (calories reconciled to the macros, caffeine kept), so a planned
     * meal's numbers mean what a logged one's do. [fallbackMealType] fills a missing / unknown type.
     */
    /**
     * A menu read (spec 20 §4): `{"restaurant","dishes":[{name,section,description,price,kcal,protein,fat,carbs,fiber,
     * printedKcal,isDrink}],"picks":[{dish,category,label,why,detail,tip,habitFit,kcal,protein,fat,carbs,fiber}]}`.
     * Lenient: a dish without a name is dropped; calories missing (or not printed) are worked out from the macros the
     * same way as food recognition; a pick naming no dish on the menu is dropped.
     */
    fun parseMenu(raw: String): com.fitpal.app.domain.model.MenuAnswer? {
        val json = extractJsonObject(raw) ?: return null
        fun num(o: JSONObject, k: String): Float = o.optDouble(k, 0.0).toFloat().takeIf { !it.isNaN() && it >= 0f } ?: 0f
        fun kcalOf(o: JSONObject, printed: Boolean): Float {
            val given = num(o, "kcal")
            val p = num(o, "protein"); val f = num(o, "fat"); val c = num(o, "carbs"); val fi = num(o, "fiber").coerceAtMost(c)
            val atwater = 4f * p + 9f * f + 4f * (c - fi) + 2f * fi
            return when {
                printed && given > 0f -> given
                atwater > 0f -> atwater
                else -> given
            }
        }
        val dishes = json.optJSONArray("dishes")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val name = o.optString("name").trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val printed = o.optBoolean("printedKcal", false)
                com.fitpal.app.domain.model.MenuDish(
                    name = name, section = o.optString("section").trim(), description = o.optString("description").trim(),
                    price = o.optString("price").trim(), kcal = kcalOf(o, printed), protein = num(o, "protein"), fat = num(o, "fat"),
                    carbs = num(o, "carbs"), fiber = num(o, "fiber"), printedKcal = printed, isDrink = o.optBoolean("isDrink", false),
                    grams = num(o, "grams").takeIf { it in 20f..2500f } ?: 350f
                )
            }
        }.orEmpty().distinctBy { it.name.lowercase() }
        val byName = dishes.associateBy { it.name.lowercase() }
        val picks = json.optJSONArray("picks")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val dish = byName[o.optString("dish").trim().lowercase()] ?: return@mapNotNull null
                val has = num(o, "kcal") > 0f || num(o, "protein") + num(o, "fat") + num(o, "carbs") > 0f
                com.fitpal.app.domain.model.MenuPick(
                    dish = dish.name,
                    category = com.fitpal.app.domain.model.MenuCategory.from(o.optString("category")),
                    label = o.optString("label").trim().take(28).ifEmpty { "A good pick" },
                    why = o.optString("why").trim().take(120),
                    detail = o.optString("detail").trim().take(600),
                    tip = o.optString("tip").trim().take(48),
                    habitFit = o.optString("habitFit").trim().take(48),
                    kcal = if (has) kcalOf(o, dish.printedKcal) else dish.kcal,
                    protein = if (has) num(o, "protein") else dish.protein,
                    fat = if (has) num(o, "fat") else dish.fat,
                    carbs = if (has) num(o, "carbs") else dish.carbs,
                    fiber = if (has) num(o, "fiber") else dish.fiber,
                    grams = num(o, "grams").takeIf { it in 20f..2500f } ?: dish.grams
                )
            }
        }.orEmpty()
        if (dishes.isEmpty()) return null
        return com.fitpal.app.domain.model.MenuAnswer(json.optString("restaurant").trim().take(60), dishes, picks)
    }

    fun parsePlan(raw: String, fallbackMealType: String, dayOffset: Int = 0): ParsedPlan {
        val json = extractJsonObject(raw) ?: return ParsedPlan(emptyList(), emptyList())
        val known = com.fitpal.app.domain.model.MealTypes.ALL
        val meals = json.optJSONArray("meals")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val name = o.optString("name").trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val items = o.optJSONArray("ingredients")
                val ingredients = (0 until (items?.length() ?: 0)).mapNotNull { j ->
                    val io = items!!.optJSONObject(j) ?: return@mapNotNull null
                    parseIngredientObject(io)?.let { 
                        com.fitpal.app.domain.model.RecipeIngredient(
                            it, io.optBoolean("have", false),
                            unit = com.fitpal.app.domain.KitchenUnits.fromAi(io.optString("unit"), io.optDouble("unitGrams", Double.NaN).toFloat())
                        )
                    }
                }
                if (ingredients.isEmpty()) return@mapNotNull null
                fun strings(key: String) = o.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() } }.orEmpty()
                com.fitpal.app.domain.model.PlannedRecipe(
                    name = name.replaceFirstChar { it.uppercase() },
                    mealType = o.optString("mealType").lowercase().trim().takeIf { it in known } ?: fallbackMealType,
                    dayOffset = dayOffset,
                    cuisine = o.optString("cuisine").trim(),
                    timeMinutes = o.optInt("timeMinutes", 0).coerceAtLeast(0),
                    servings = o.optInt("servings", 1).coerceIn(1, 12),
                    difficulty = o.optString("difficulty").trim(),
                    whyItFits = o.optString("whyItFits").trim(),
                    ingredients = ingredients,
                    // Step objects (phase, title, text, uses, minutes) or plain strings; any "1." the
                    // model numbered itself is dropped — the screen numbers the steps.
                    steps = com.fitpal.app.domain.model.RecipeStep.listFrom(o.optJSONArray("steps")),
                    tips = strings("tips")
                )
            }
        }.orEmpty()
        val shopping = json.optJSONArray("shopping")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val name = o.optString("name").trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                com.fitpal.app.domain.model.ShoppingItem(
                    name, o.optString("amount").trim(),
                    if (o.has("estimatedCost") && !o.isNull("estimatedCost")) o.optDouble("estimatedCost").toFloat().takeIf { !it.isNaN() && it > 0f } else null
                )
            }
        }.orEmpty()
        return ParsedPlan(meals, shopping)
    }

    /** The rewritten steps of a recipe; empty when the answer wasn't usable. */
    fun parseSteps(raw: String): List<com.fitpal.app.domain.model.RecipeStep> =
        com.fitpal.app.domain.model.RecipeStep.listFrom(extractJsonObject(raw)?.optJSONArray("steps"))

    private class DishGroup(val name: String, val items: List<String>, val also: List<String>, val choices: JSONArray?)

    fun parseInsights(raw: String): MealInsights {
        val json = extractJsonObject(raw) ?: return EMPTY_INSIGHTS

        val score = json.optInt("healthScore", 5).coerceIn(1, 10)

        val factors = mutableListOf<ScoreFactor>()
        json.optJSONArray("scoreFactors")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val text = obj.optString("text").trim()
                if (text.isNotEmpty()) {
                    factors.add(ScoreFactor(text, obj.optBoolean("positive", true)))
                }
            }
        }

        val swaps = mutableListOf<HealthSwap>()
        json.optJSONArray("swaps")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val from = obj.optString("from").trim()
                val to = obj.optString("to").trim()
                val why = obj.optString("why").trim()
                if (from.isNotEmpty() && to.isNotEmpty()) {
                    swaps.add(HealthSwap(from, to, why))
                }
            }
        }

        return MealInsights(
            healthScore = score,
            scoreFactors = factors,
            healthSwaps = swaps,
            energyImpact = json.optString("energy").trim(),
            moodImpact = json.optString("mood").trim(),
            pairingRecommendations = json.optJSONArray("pairings")
                ?.let { arr -> (0 until arr.length()).mapNotNull { arr.optString(it)?.trim()?.takeIf(String::isNotEmpty) } }
                ?: emptyList(),
            energyScore = json.optInt("energyScore", 0).coerceIn(0, 5),
            moodScore = json.optInt("moodScore", 0).coerceIn(0, 5)
        )
    }

    /**
     * Parse a meal coaching tip: `{"type":..,"message":..}` → [CoachingTip], or null when the model
     * declines (a bare "null", empty object, or blank message). Lenient about extra prose around it.
     */
    fun parseCoachingTip(raw: String): CoachingTip? {
        val json = extractJsonObject(raw) ?: return null
        val message = json.optString("message").trim()
        if (message.isBlank() || message.equals("null", ignoreCase = true)) return null
        return CoachingTip(type = TipType.fromString(json.optString("type")), message = message)
    }

    /** One food's AI text from a batch reply — the score itself is computed deterministically elsewhere. */
    data class ItemAiText(
        val swaps: List<HealthSwap>,
        val energy: String,
        val energyScore: Int,
        val mood: String,
        val moodScore: Int,
        val pairings: List<String>
    ) {
        companion object { val EMPTY = ItemAiText(emptyList(), "", 0, "", 0, emptyList()) }
    }

    /**
     * Parse the JSON array from [batchItemInsights][FoodPrompts.batchItemInsights] into one
     * [ItemAiText] per food, aligned to [presentPerItem] (each item's food name + its ingredients,
     * for grounding swaps). Always returns exactly `presentPerItem.size` entries — a missing/short
     * reply yields [ItemAiText.EMPTY] for the gaps, so the deterministic score still shows.
     */
    fun parseBatchItemInsights(raw: String, presentPerItem: List<List<String>>): List<ItemAiText> {
        val arr = firstJsonArray(raw)
        return presentPerItem.indices.map { i ->
            val o = arr?.optJSONObject(i) ?: return@map ItemAiText.EMPTY
            val swaps = o.optJSONArray("swaps")?.let { s ->
                (0 until s.length()).mapNotNull { j ->
                    val sw = s.optJSONObject(j) ?: return@mapNotNull null
                    val from = sw.optString("from").trim()
                    val to = sw.optString("to").trim()
                    if (from.isNotEmpty() && to.isNotEmpty()) HealthSwap(from, to, sw.optString("why").trim()) else null
                }
            } ?: emptyList()
            val pairings = o.optJSONArray("pairings")?.let { p ->
                (0 until p.length()).mapNotNull { j -> p.optString(j).trim().takeIf { it.isNotEmpty() } }
            } ?: emptyList()
            ItemAiText(
                swaps = groundSwaps(swaps, presentPerItem[i]),
                energy = o.optString("energy").trim(),
                energyScore = o.optInt("energyScore", 0).coerceIn(0, 5),
                mood = o.optString("mood").trim(),
                moodScore = o.optInt("moodScore", 0).coerceIn(0, 5),
                pairings = pairings
            )
        }
    }

    /** First top-level `[ … ]` in the text, tolerant of prose/code fences around it. */
    private fun firstJsonArray(raw: String): JSONArray? {
        val start = raw.indexOf('[')
        val end = raw.lastIndexOf(']')
        if (start < 0 || end <= start) return null
        return runCatching { JSONArray(raw.substring(start, end + 1)) }.getOrNull()
    }

    // ========================== HELPERS ==========================

    private fun foodFromObject(obj: JSONObject, measure: Boolean = false): DetectedFood? {
        val name = obj.optString("name").trim()
        val items = obj.optJSONArray("items") ?: obj.optJSONArray("ingredients")
        var ingredients = parseIngredientArray(items, measure)
        if (measure && ingredients.isNotEmpty()) ingredients = weighedAsOne(obj, name, items, ingredients)
        if (ingredients.isEmpty()) {
            parseIngredientObject(obj, measure)?.let { ing ->
                ingredients = listOf(if (name.isNotEmpty()) ing.copy(name = name) else ing)
            }
        }
        if (ingredients.isEmpty()) return null
        val label = name.ifEmpty { ingredients.first().name }
        // A ready-made sauce the model broke into its recipe goes back to being one item.
        if (ingredients.size > 1 && com.fitpal.app.domain.Condiments.isCondiment(label)) {
            ingredients = listOf(collapseCondiment(label, ingredients))
        }
        val drink = drinkFlag(obj, label)
        val finalIngredients = withDrinkWater(ingredients, drink)
        return buildFood(
            label = label,
            // The model's own total no longer fits once its items were measured: 0 = add them up.
            grams = if (measure) 0f else obj.optDouble("grams", 0.0).toFloat(),
            ingredients = finalIngredients,
            choices = parseChoices(obj.optJSONArray("choices"), finalIngredients),
            isDrink = drink
        )
    }

    /**
     * Is this food a drink? The model's flag, read leniently (true / "true" / 1, a few alternate keys,
     * or "type":"drink"). Left out → the name decides ([Drinks.isDrink]); an explicit "false" only loses
     * to a name that's unmistakably a drink ("Red Bull", "Espresso") — small models get that wrong.
     */
    private fun drinkFlag(obj: JSONObject, name: String): Boolean {
        val explicit: Boolean? = listOf("isDrink", "is_drink", "drink").firstNotNullOfOrNull { k ->
            if (!obj.has(k) || obj.isNull(k)) null
            else when (val v = obj.opt(k)) {
                is Boolean -> v
                is Number -> v.toInt() != 0
                is String -> v.trim().lowercase().let { it == "true" || it == "yes" || it == "1" }
                else -> null
            }
        } ?: obj.optString("type").takeIf { it.isNotBlank() }
            ?.let { it.equals("drink", ignoreCase = true) || it.equals("beverage", ignoreCase = true) }
        return when (explicit) {
            true -> true
            false -> com.fitpal.app.domain.Drinks.isDefinitelyDrink(name)
            null -> com.fitpal.app.domain.Drinks.isDrink(name, null)
        }
    }

    /** A drink the model gave no water for still counts toward hydration — estimated from its macros. */
    /**
     * One item named [name] carrying the combined nutrition of [parts], per 100 g — "Tartar sauce,
     * 30 g" instead of mayonnaise + pickles + capers (see [com.fitpal.app.domain.Condiments]). The
     * parts are already calorie-reconciled, and a weighted average keeps them so.
     */
    private fun collapseCondiment(name: String, parts: List<Ingredient>): Ingredient {
        val grams = parts.sumOf { it.grams.toDouble() }.toFloat()
        if (grams <= 0f) return parts.first().copy(name = name)
        fun per100(total: Double) = (total / grams * 100.0).toFloat()
        val knownCaffeine = parts.mapNotNull { it.caffeineMg }
        return Ingredient(
            name = name,
            grams = grams,
            caloriesPer100g = per100(parts.sumOf { it.calories.toDouble() }),
            proteinPer100g = per100(parts.sumOf { it.protein.toDouble() }),
            fatPer100g = per100(parts.sumOf { it.fat.toDouble() }),
            carbsPer100g = per100(parts.sumOf { it.carbs.toDouble() }),
            fiberPer100g = per100(parts.sumOf { it.fiber.toDouble() }),
            waterMlPer100g = per100(parts.sumOf { it.waterMl.toDouble() }),
            // scaledTo(g) multiplies by g/100, so 10 000/g turns the summed amounts back into per-100 g.
            microsPer100g = parts.map { it.microsPer100g.scaledTo(it.grams) }
                .reduce { a, b -> a + b }
                .scaledTo(10_000f / grams),
            caffeineMgPer100g = if (knownCaffeine.isEmpty()) null else per100(knownCaffeine.sumOf { it.toDouble() }),
            group = com.fitpal.app.domain.FoodGroups.OTHER
        )
    }

    // A drink's parts are drinks and a food's are food (docs/redesign/16: the flag lives on each
    // ingredient, and a dish is a drink when all of them are); a drink part with no water gets an estimate.
    private fun withDrinkWater(ingredients: List<Ingredient>, drink: Boolean): List<Ingredient> =
        if (!drink) ingredients.map { it.copy(isDrink = false) }
        else ingredients.map { ing ->
            if (ing.waterMlPer100g > 0f) ing.copy(isDrink = true)
            else ing.copy(
                isDrink = true,
                waterMlPer100g = com.fitpal.app.domain.Drinks.estimateWaterPer100(ing.carbsPer100g, ing.proteinPer100g, ing.fatPer100g)
            )
        }

    private fun salvageArrayObjects(text: String): List<JSONObject> {
        val keyIdx = listOf("\"foods\"", "\"items\"", "\"ingredients\"")
            .map { text.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: return emptyList()
        val bracket = text.indexOf('[', keyIdx)
        if (bracket < 0) return emptyList()
        val objs = mutableListOf<JSONObject>()
        var depth = 0
        var start = -1
        var inString = false
        var escaped = false
        for (i in bracket until text.length) {
            val c = text[i]
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> { if (depth == 0) start = i; depth++ }
                '}' -> {
                    if (depth > 0) {
                        depth--
                        if (depth == 0 && start >= 0) {
                            try { objs.add(JSONObject(text.substring(start, i + 1))) } catch (_: Exception) {}
                            start = -1
                        }
                    }
                }
            }
        }
        return objs
    }

    private fun buildFood(
        label: String,
        grams: Float,
        ingredients: List<Ingredient>,
        choices: List<ChoiceGroup> = emptyList(),
        isDrink: Boolean = false
    ): DetectedFood = DetectedFood(
        label = label.replaceFirstChar { it.uppercase() },
        confidence = 1f,
        boundingBox = RectF(),
        estimatedGrams = if (grams > 0f) grams else ingredients.sumOf { it.grams.toDouble() }.toFloat(),
        ingredients = ingredients,
        choices = choices,
        isDrink = isDrink
    )

    /**
     * A mixed dish (soup, stew, pasta in sauce) is measured as a whole, and its items only say how it splits:
     * they're all scaled to the dish's measured weight. Not when every item has a size of its own.
     */
    private fun weighedAsOne(dish: JSONObject, name: String, items: JSONArray?, ingredients: List<Ingredient>): List<Ingredient> {
        val size = parseSize(dish) ?: return ingredients
        val objects = items?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
        if (objects.isNotEmpty() && objects.all { parseSize(it) != null }) return ingredients
        val now = ingredients.sumOf { it.grams.toDouble() }.toFloat()
        if (now <= 0f) return ingredients
        // A mix isn't as airy as the bread in its name: "Chicken soup with bread" weighs what soup does.
        val food = if (ingredients.size == 1) name else ""
        val factor = PortionSize.combine(now, PortionSize.weigh(food, size)) / now
        return ingredients.map { it.withGrams(it.grams * factor) }
    }

    /** `"size":{"n":3,"form":"slab","cm":[8,5,1],"gPerMl":0.25}`, or null when it's missing or can't be right. */
    private fun parseSize(obj: JSONObject): PortionSize.Size? {
        val size = obj.optJSONObject("size") ?: return null
        val cm = size.optJSONArray("cm")?.let { a -> (0 until a.length()).map { a.optDouble(it, Double.NaN).toFloat() } } ?: return null
        val pieces = optNumOrNull(size, "n", "pieces", "count") ?: 1f
        return PortionSize.size(pieces, size.optString("form"), cm, optNumOrNull(size, "gPerMl", "density"))
    }

    private fun parseIngredientArray(items: JSONArray?, measure: Boolean = false): List<Ingredient> {
        if (items == null) return emptyList()
        val result = mutableListOf<Ingredient>()
        for (i in 0 until items.length()) {
            val obj = items.optJSONObject(i) ?: continue
            parseIngredientObject(obj, measure)?.let { result.add(it) }
        }
        return result
    }

    private fun parseIngredientObject(obj: JSONObject, measure: Boolean = false): Ingredient? {
        val name = obj.optString("name").trim()
        if (name.isEmpty()) return null
        // Use the model's weight, or a realistic per-food default when it's missing — a flat 100 g
        // silently mis-sizes things like one egg (≈50 g) or a slice of bread (≈30 g).
        val guess = optNum(obj, "grams")
        val size = if (measure) parseSize(obj) else null
        val grams = if (size != null) PortionSize.combine(guess, PortionSize.weigh(name, size))
            else if (guess <= 0f) defaultServingGrams(name) else guess
        // Accept the variety of keys a small model might emit, and ignore non-numeric
        // placeholders (e.g. "<kcal>") which would read as 0.
        val protein = optNum(obj, "proteinPer100g", "protein")
        val fat = optNum(obj, "fatPer100g", "fat")
        val carbs = optNum(obj, "carbsPer100g", "carbs", "carbohydrates")
        val fiber = optNum(obj, "fiberPer100g", "fiber", "fibre")
        val modelKcal = optNum(obj, "kcalPer100g", "caloriesPer100g", "kcal", "calories", "energy")
        val calories = reconcileCalories(protein, fat, carbs, fiber, modelKcal)
        return Ingredient(
            name = name.replaceFirstChar { it.uppercase() },
            grams = grams,
            caloriesPer100g = calories,
            proteinPer100g = protein,
            fatPer100g = fat,
            carbsPer100g = carbs,
            fiberPer100g = fiber,
            waterMlPer100g = optNum(obj, "waterMlPer100", "waterMlPer100g", "water"),
            microsPer100g = Micronutrients(
                vitaminAMcg = optNum(obj, "vitA", "vitaminA"),
                vitaminCMg = optNum(obj, "vitC", "vitaminC"),
                vitaminDMcg = optNum(obj, "vitD", "vitaminD"),
                calciumMg = optNum(obj, "calcium"),
                ironMg = optNum(obj, "iron"),
                potassiumMg = optNum(obj, "potassium"),
                sodiumMg = optNum(obj, "sodium"),
                vitaminB12Mcg = optNum(obj, "b12", "vitaminB12", "vitB12"),
                folateMcg = optNum(obj, "folate", "fol", "b9"),
                vitaminB6Mg = optNum(obj, "b6", "vitaminB6", "vitB6"),
                magnesiumMg = optNum(obj, "magnesium", "mg"),
                zincMg = optNum(obj, "zinc", "zn"),
                vitaminEMg = optNum(obj, "vitE", "vitaminE")
            ),
            // Null (not 0) when the model left caffeine out, so the tracker knows it's unchecked
            // rather than trusting a silent "none" for a coffee.
            caffeineMgPer100g = optNumOrNull(obj, "caffeine", "caffeineMg", "caffeinePer100g"),
            // One word for what it mostly is (FitLand); anything unknown is left out and guessed by name later.
            group = com.fitpal.app.domain.FoodGroups.clean(obj.optString("group", obj.optString("foodGroup")))
        )
    }

    /** Like [optNum] but null when none of the keys holds a usable number. */
    private fun optNumOrNull(obj: JSONObject, vararg keys: String): Float? {
        for (k in keys) {
            if (!obj.has(k) || obj.isNull(k)) continue
            val d = obj.optDouble(k, Double.NaN)
            if (!d.isNaN()) return d.toFloat().coerceAtLeast(0f)
            obj.optString(k).trim().toFloatOrNull()?.let { return it.coerceAtLeast(0f) }
        }
        return null
    }

    /**
     * Read a numeric field that may appear under several keys and may be a
     * number, a numeric string, or a non-numeric placeholder. Returns the first
     * valid number found, else 0.
     */
    private fun optNum(obj: JSONObject, vararg keys: String): Float {
        for (k in keys) {
            if (!obj.has(k) || obj.isNull(k)) continue
            val d = obj.optDouble(k, Double.NaN)
            if (!d.isNaN()) return d.toFloat()
            obj.optString(k).trim().toFloatOrNull()?.let { return it }
        }
        return 0f
    }

    /** Max plausible energy density: pure oil/fat ≈ 900 kcal/100 g. Anything higher = broken macros. */
    private const val MAX_KCAL_PER_100G = 900f

    /**
     * Reconcile per-100g calories from the macros so the per-macro breakdown sums to the total.
     *
     * Atwater 4/9/4, but dietary fibre is counted at ~2 kcal/g (it's poorly digested): carbs already
     * INCLUDE fibre, so we count the digestible part at 4 and the fibre part at 2 — never on top.
     *
     * We still trust the macros over the model's own kcal (small models routinely report a kcal that
     * disagrees with their own macros). The one exception is a SANITY GUARD: if the macros are
     * physically impossible (>100 g of macro per 100 g of food, or a density above pure oil) the
     * estimate is broken, so we fall back to the model's kcal when it's plausible, else clamp.
     */
    private fun reconcileCalories(protein: Float, fat: Float, carbs: Float, fiber: Float, modelKcal: Float): Float {
        val digestibleCarbs = (carbs - fiber).coerceAtLeast(0f)
        val atwater = protein * 4f + fat * 9f + digestibleCarbs * 4f + fiber * 2f
        val macroGrams = protein + fat + carbs
        val modelOk = modelKcal in 1f..MAX_KCAL_PER_100G
        return when {
            macroGrams > 105f || atwater > MAX_KCAL_PER_100G ->
                if (modelOk) modelKcal else atwater.coerceIn(0f, MAX_KCAL_PER_100G)
            atwater > 0f -> atwater
            else -> modelKcal      // no usable macros — the 0-kcal USDA safety net can still fill in
        }
    }

    /** A realistic default weight (g/ml) for a single serving when the model omits one. */
    private fun defaultServingGrams(name: String): Float {
        val n = name.lowercase()
        return SERVING_DEFAULTS.firstOrNull { n.contains(it.first) }?.second ?: 100f
    }

    /** Keyword → typical single-serving size. First match wins, so list specifics before generics. */
    private val SERVING_DEFAULTS = listOf(
        // drinks (ml)
        "smoothie" to 300f, "milkshake" to 300f, "juice" to 250f, "milk" to 250f,
        "coffee" to 240f, "latte" to 300f, "tea" to 240f, "cola" to 330f, "soda" to 330f,
        "beer" to 330f, "wine" to 150f, "water" to 250f,
        // foods / common units (g)
        "chicken breast" to 150f, "egg" to 50f, "toast" to 30f, "bread" to 30f, "slice" to 30f,
        "banana" to 120f, "apple" to 180f, "orange" to 130f, "rice" to 150f, "pasta" to 150f,
        "potato" to 150f, "cookie" to 25f, "biscuit" to 25f, "chocolate" to 30f, "nuts" to 30f,
        "cheese" to 30f, "yogurt" to 150f, "yoghurt" to 150f, "soup" to 300f, "salad" to 200f
    )

    /** At most this many "Not sure about" rows per dish online; the on-device model gets fewer. */
    private const val MAX_CHOICE_GROUPS = 3
    const val ON_DEVICE_CHOICE_GROUPS = 2
    /** Options per row, the dish's own item included. */
    private const val MAX_CHOICE_OPTIONS = 6

    /**
     * Read a dish's "choices" (docs/redesign/15): `[{"label","item","options":[item objects]}]` — a
     * part of the dish the model couldn't tell, as alternatives for ONE ingredient already in
     * [items]. The dish's own item is always the first option (the group starts on it). Dropped: a
     * group that doesn't point at one of the dish's items, an option that is another item of the
     * dish (an addition in disguise), and a group left with fewer than two options.
     */
    internal fun parseChoices(arr: JSONArray?, items: List<Ingredient>, maxGroups: Int = MAX_CHOICE_GROUPS): List<ChoiceGroup> {
        if (arr == null || items.isEmpty()) return emptyList()
        fun norm(s: String) = s.lowercase().trim()
        val groups = mutableListOf<ChoiceGroup>()
        val claimed = mutableSetOf<Int>()
        for (i in 0 until arr.length()) {
            if (groups.size >= maxGroups) break
            val obj = arr.optJSONObject(i) ?: continue
            val item = norm(obj.optString("item"))
            if (item.isEmpty()) continue
            val idx = items.indices.firstOrNull { it !in claimed && norm(items[it].name) == item }
                ?: items.indices.firstOrNull { it !in claimed && norm(items[it].name).let { n -> n.contains(item) || item.contains(n) } }
                ?: continue
            val current = items[idx]
            val others = items.filterIndexed { j, _ -> j != idx }.map { norm(it.name) }.toSet()
            val options = mutableListOf(current)
            for (o in parseIngredientArray(obj.optJSONArray("options"))) {
                if (options.size >= MAX_CHOICE_OPTIONS) break
                val n = norm(o.name)
                if (n in others || options.any { norm(it.name) == n }) continue
                options.add(o)
            }
            if (options.size < 2) continue
            val label = obj.optString("label").trim().ifEmpty { current.name }
            groups.add(ChoiceGroup(label.replaceFirstChar { it.uppercase() }, options, selected = 0))
            claimed.add(idx)
        }
        return groups
    }

    private fun extractJsonObject(text: String): JSONObject? {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return try {
            JSONObject(text.substring(start, end + 1))
        } catch (e: Exception) {
            null
        }
    }
}
