package com.fitpal.app.ml

import android.graphics.Bitmap
import com.fitpal.app.data.local.dao.DailyNutritionRow
import com.fitpal.app.data.local.entity.WeightEntryEntity
import com.fitpal.app.data.repository.NutritionRepository
import com.fitpal.app.domain.DailyTargets
import com.fitpal.app.domain.model.DetectedFood
import com.fitpal.app.domain.model.Ingredient
import com.fitpal.app.domain.model.MealInsights
import com.fitpal.app.domain.model.UserProfile
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Entry point for analyzing a food photo.
 *
 * With the multimodal model, this is a single step: the AI looks at the photo
 * and returns every food on the plate, each with its ingredients and nutrition.
 * (The old detect → classify → portion → ingredients pipeline is no longer
 * needed — the vision model does it all in one shot.)
 *
 * As a safety net, any ingredient the AI returns with 0 calories is looked up in
 * the offline USDA database so the user never ends up logging a "0 kcal" food — except the
 * drinks that really are 0 kcal (water, black coffee, plain tea, diet sodas), and only from a
 * database food that is the same food.
 */
@Singleton
class FoodAnalysisPipeline @Inject constructor(
    private val ingredientEngine: IngredientEngine,
    private val nutritionRepository: NutritionRepository,
    private val nutrientFiller: NutrientFiller
) {
    suspend fun analyze(
        image: Bitmap,
        note: String = "",
        depthData: FloatArray? = null,
        onProgress: (String) -> Unit = {}
    ): List<DetectedFood> {
        val foods = ingredientEngine.analyzeImage(image, note, onProgress)
        onProgress("Looking up nutrition…")
        return foods.map { enrichZeros(it) }
    }

    /** Text path (Describe-to-AI) -> foods, with the same 0-kcal safety net. */
    suspend fun describeMeal(text: String): List<DetectedFood> =
        ingredientEngine.describeMeal(text).map { enrichZeros(it) }

    // ---- Explicit online / on-device analysis (the service drives the choice, so it can offer
    //      a manual retry instead of silently falling back) ----

    private val routing: RoutingIngredientEngine?
        get() = ingredientEngine as? RoutingIngredientEngine

    /** Whether online is worth attempting right now. */
    fun canUseOnline(): Boolean = routing?.canUseOnline() ?: false

    /** Whether the user has the online AI master switch on (drives the on-device confirm prompt). */
    fun isOnlineAiEnabled(): Boolean = routing?.onlineEnabled() ?: false

    /** A short reason online can't be used (for the badge), when [canUseOnline] is false. */
    fun offlineReason(): String = routing?.offlineReason() ?: "On-device only"

    /** Pin the secondary steps (dish/insights) to on-device for the rest of this job. */
    fun setPreferLocal(value: Boolean) { routing?.setForceLocal(value) }

    /**
     * Online-only photo analysis — returns the plate's foods AND any candidate dishes (single
     * pass). Throws ([GeminiQuotaException]/[GeminiUnavailableException]) on failure. The 0-kcal
     * USDA safety net is applied to both lists. [onModel] reports which online model answered.
     */
    suspend fun analyzeImageOnline(
        image: Bitmap,
        note: String,
        onModel: (String) -> Unit = {},
        onProgress: (String) -> Unit = {}
    ): VisionResult {
        val r = routing ?: throw GeminiUnavailableException("Online engine unavailable")
        return try {
            val result = r.onlineEngine.analyzeImageWithCandidates(image, note, onModel, onProgress)
            VisionResult(
                foods = result.foods.map { enrichZeros(it) },
                dishCandidates = result.dishCandidates.map { enrichZeros(it) }
            )
        } catch (e: GeminiQuotaException) {
            throw e // GeminiClient already recorded per-model quota
        }
    }

    /** On-device-only photo analysis. */
    suspend fun analyzeImageLocal(image: Bitmap, note: String, onProgress: (String) -> Unit = {}): List<DetectedFood> {
        val engine = routing?.offlineEngine ?: ingredientEngine
        return engine.analyzeImage(image, note, onProgress).map { enrichZeros(it) }
    }

    /** Online-only text analysis. Throws on failure. [onModel] reports which model answered. */
    suspend fun describeMealOnline(
        text: String,
        onModel: (String) -> Unit = {},
        onMissing: (List<String>) -> Unit = {},
        onProgress: (String) -> Unit = {}
    ): List<DetectedFood> {
        val r = routing ?: throw GeminiUnavailableException("Online engine unavailable")
        return try {
            r.onlineEngine.describeMeal(text, onModel, onMissing, onProgress).map { enrichZeros(it) }
        } catch (e: GeminiQuotaException) {
            throw e // GeminiClient already recorded per-model quota
        }
    }

    /** On-device-only text analysis. */
    suspend fun describeMealLocal(text: String, onMissing: (List<String>) -> Unit = {}): List<DetectedFood> {
        val engine = routing?.offlineEngine ?: ingredientEngine
        val foods = (engine as? LlmIngredientEngine)?.describeMeal(text, onMissing) ?: engine.describeMeal(text)
        return foods.map { enrichZeros(it) }
    }

    /**
     * "Look again" on a description the AI didn't fully cover: asks for the [missing] words only and adds them to
     * [foods]. Returns the meal and what's still missing.
     */
    suspend fun describeAgain(text: String, foods: List<DetectedFood>, missing: List<String>): Pair<List<DetectedFood>, List<String>> {
        var left = missing
        val (all, _) = withSource(
            { engine, _ -> engine.describeAgain(text, foods, missing) { left = it } },
            { engine -> (engine as? LlmIngredientEngine)?.describeAgain(text, foods, missing) { left = it } ?: foods }
        )
        return all.map { if (it in foods) it else enrichZeros(it) } to left
    }

    /**
     * Second pass (on-device): group a photo's loose ingredients into the plate's separate dishes,
     * or — when it's one dish — name it, with candidate names (most likely first) and suggested
     * missing extras.
     */
    suspend fun identifyDish(
        ingredients: List<Ingredient>,
        image: Bitmap? = null,
        note: String = ""
    ): DishResult {
        val r = ingredientEngine.identifyDish(ingredients, image, note)
        return DishResult(dishes = r.dishes.map { enrichZeros(it) }, candidates = r.candidates.map { enrichZeros(it) })
    }

    /**
     * Fill in nutrition for any ingredient the AI returned with 0 kcal by looking it up by name
     * in the offline food database. Keeps the AI's portion size. Drinks that really are 0 kcal
     * keep their 0, and only a database food that is the same food counts: the old "first name
     * that contains the words" match turned a glass of tap water into 160 kcal.
     */
    /**
     * No real food at 0 kcal (the 16 Dec review, #4 — chocolate pancakes once came back as 0 kcal and stayed
     * that way). For every ingredient AND every "Not sure about" option at 0 kcal that isn't a drink that
     * really is 0 kcal (water, black coffee, plain tea, diet drinks): the same food from the database, else
     * one quick batched ask to the fast models (cached per food, so it's asked once). An option still at
     * 0 after that is dropped, so picking a chip can never zero a dish. An ingredient still at 0 stays —
     * it's on screen, where the user can fix it — rather than inventing a number.
     */
    private suspend fun enrichZeros(food: DetectedFood): DetectedFood {
        val zeroDrink = food.ingredients.size == 1 && com.fitpal.app.domain.Drinks.isZeroCalorie(food.label)
        fun needsKcal(ing: Ingredient) =
            ing.caloriesPer100g <= 0f && !zeroDrink && !com.fitpal.app.domain.Drinks.isZeroCalorie(ing.name)
        val options = food.choices.flatMap { it.options }
        if (food.ingredients.none(::needsKcal) && options.none(::needsKcal)) return food

        suspend fun fromDatabase(ing: Ingredient): Ingredient {
            if (!needsKcal(ing)) return ing
            val lookup = nutritionRepository.lookupIngredientStrict(ing.name, ing.grams)
            return if (lookup != null && lookup.caloriesPer100g > 0f) ing.copy(
                caloriesPer100g = lookup.caloriesPer100g,
                proteinPer100g = lookup.proteinPer100g,
                fatPer100g = lookup.fatPer100g,
                carbsPer100g = lookup.carbsPer100g
            ) else ing
        }
        var ingredients = food.ingredients.map { fromDatabase(it) }
        var choices = food.choices.map { g -> g.copy(options = g.options.map { fromDatabase(it) }) }

        // Whatever the database didn't know: one call to the fast models for all of it.
        val missing = (ingredients + choices.flatMap { it.options }).filter(::needsKcal).distinctBy { it.name.lowercase() }
        if (missing.isNotEmpty()) {
            val targets = missing.map { NutrientFiller.Target(nutrientFiller.nameKey(it), it, it.isDrink, NutrientFiller.ALL_FIELDS) }
            val answers = runCatching { nutrientFiller.check(targets) }.getOrNull().orEmpty()
            fun fill(ing: Ingredient): Ingredient {
                if (!needsKcal(ing)) return ing
                val values = answers[nutrientFiller.nameKey(ing)]?.takeIf { (it["kcal"] ?: 0f) > 0f } ?: return ing
                return ing.filledWith(values, zeroFill = true)
            }
            ingredients = ingredients.map(::fill)
            choices = choices.map { g -> g.copy(options = g.options.map(::fill)) }
        }

        // An option with no numbers can't be offered: picking it would zero the dish. The option in the dish
        // now (the selected one) mirrors its ingredient, so it's kept and takes that ingredient's numbers.
        choices = choices.mapNotNull { g ->
            val current = g.current
            val kept = g.options.withIndex().filter { (i, o) -> i == g.selected || !needsKcal(o) }
            val sel = kept.indexOfFirst { it.index == g.selected }.coerceAtLeast(0)
            val opts = kept.map { (i, o) ->
                if (i == g.selected) ingredients.firstOrNull { it.name.equals(current?.name, ignoreCase = true) } ?: o else o
            }
            if (opts.size < 2) null else g.copy(options = opts, selected = sel)
        }
        return food.copy(ingredients = ingredients, choices = choices)
    }

    /**
     * Third pass: generate health insights for identified foods — health score,
     * swaps, energy/mood impact, pairing recommendations.
     *
     * Swaps are grounded against the real ingredients before they're returned: the prompt asks
     * the model to only swap what's actually on the plate, and this makes sure it did.
     */
    suspend fun analyzeMealInsights(foods: List<DetectedFood>): MealInsights {
        val insights = ingredientEngine.analyzeMealInsights(foods)
        return insights.copy(
            healthSwaps = FoodJsonParser.groundSwaps(insights.healthSwaps, foodNames(foods))
        )
    }

    /** Every name the meal legitimately contains — dish labels plus their ingredients. */
    private fun foodNames(foods: List<DetectedFood>): List<String> =
        foods.map { it.label } + foods.flatMap { food -> food.ingredients.map { it.name } }

    /**
     * Deep AI nutrition review — daily, weekly, or monthly — with personalised,
     * goal-aware, psychologically-informed suggestions.
     */
    suspend fun generateNutritionReview(
        period: String,
        rows: List<DailyNutritionRow>,
        totalDays: Int,
        profile: UserProfile,
        targets: DailyTargets?,
        weights: List<WeightEntryEntity>,
        foodLog: String = "",
        extraContext: String = ""
    ): String = ingredientEngine.generateNutritionReview(period, rows, totalDays, profile, targets, weights, foodLog, extraContext)

    /** General-purpose text prompt passthrough. */
    suspend fun generateRawText(prompt: String): String =
        ingredientEngine.generateRawText(prompt)

    /**
     * "Edit with AI": apply a natural-language correction to a whole [food] (add / remove / rename /
     * re-weigh its ingredients, keeping the total realistic). Routes online → on-device like the
     * other secondary generations, applies the 0-kcal safety net, and returns the revised food (or
     * null if the model returned nothing usable). The caller keeps the original if this is null.
     */
    suspend fun refineFood(food: DetectedFood, instruction: String): DetectedFood? {
        if (instruction.isBlank()) return null
        val (response, _) = generateRawTextWithSource(FoodPrompts.editFood(food, instruction))
        val refined = FoodJsonParser.parseFoods(response).firstOrNull()?.let { enrichZeros(it) } ?: return null
        return withChoicesAfterEdit(food, refined, FoodJsonParser.hasChoicesKey(response))
    }

    companion object {
        /**
         * "Not sure about" after an Edit with AI (the 4 Nov review, #8): the AI was shown the dish's
         * groups and answers with what's still uncertain — a group the correction settled is gone. An
         * answer with no "choices" key at all (a model that ignored it) keeps the old groups that still
         * point at one of the dish's items, rather than wiping them.
         */
        internal fun withChoicesAfterEdit(before: DetectedFood, refined: DetectedFood, answered: Boolean): DetectedFood {
            if (answered || before.choices.isEmpty()) return refined
            val kept = before.choices.filter { g -> refined.ingredients.any { it.name.equals(g.current?.name, ignoreCase = true) } }
            return refined.copy(choices = kept)
        }
    }

    // ---- Source-reporting variants: try online, silently fall back to on-device, and tell the
    //      caller which engine AND model produced the result so the UI can name it on the badge.
    //      (These are for non-photo generations — review, per-item insights, exercise — where a
    //      silent fallback is fine; only the food primary analysis offers a manual choice.) ----

    /**
     * The online lambda is handed a `reportModel` callback: whichever model [GeminiClient] ended up
     * using reports itself through it, so the returned [AiSource] can name it rather than just
     * saying "online".
     */
    private suspend fun <T> withSource(
        online: suspend (RemoteIngredientEngine, (String) -> Unit) -> T,
        local: suspend (IngredientEngine) -> T
    ): Pair<T, AiSource> {
        val r = routing
        if (r != null && r.canUseOnline()) {
            try {
                var model: String? = null
                val result = online(r.onlineEngine) { model = it }
                return result to AiSource.online(model)
            } catch (e: GeminiQuotaException) {
                // GeminiClient already recorded per-model quota; fall through to on-device.
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // fall through to on-device
            }
        }
        val engine = r?.offlineEngine ?: ingredientEngine
        return local(engine) to AiSource.offline()
    }

    suspend fun generateNutritionReviewWithSource(
        period: String,
        rows: List<DailyNutritionRow>,
        totalDays: Int,
        profile: UserProfile,
        targets: DailyTargets?,
        weights: List<WeightEntryEntity>,
        foodLog: String = "",
        extraContext: String = "",
        onProgress: (String) -> Unit = {}
    ): Pair<String, AiSource> = withSource(
        // Online RemoteIngredientEngine has an onProgress-capable overload; the on-device path
        // has no fine-grained stages, so it just reports a single "thinking" message.
        { engine, reportModel ->
            engine.generateNutritionReview(
                period, rows, totalDays, profile, targets, weights, foodLog, extraContext,
                onModel = reportModel, onProgress = onProgress
            )
        },
        {
            onProgress("Thinking on your phone — this can take a moment…")
            it.generateNutritionReview(period, rows, totalDays, profile, targets, weights, foodLog, extraContext)
        }
    )

    /** The meal planner, online only — throws on failure so the caller can offer on-device. */
    suspend fun planOnline(prompt: String, onModel: (String) -> Unit, onProgress: (String) -> Unit): String {
        val r = routing ?: throw GeminiUnavailableException("Online engine unavailable")
        return r.onlineEngine.generatePlan(prompt, onModel, onProgress)
    }

    /** "What should I order?" online: every page or the PDF in one call (spec 20 §4). */
    suspend fun menuOnline(
        prompt: String,
        images: List<Bitmap>,
        files: List<GeminiClient.InlineFile>,
        onModel: (String) -> Unit,
        onProgress: (String) -> Unit
    ): String {
        val r = routing ?: throw GeminiUnavailableException("Online engine unavailable")
        return r.onlineEngine.readMenu(prompt, images, files, onModel, onProgress)
    }

    /** One menu page on the phone; null when there's no on-device model to ask. */
    suspend fun menuLocalPage(prompt: String, page: Bitmap): String? {
        val engine = routing?.offlineEngine ?: ingredientEngine
        return (engine as? LlmIngredientEngine)?.readMenuPage(prompt, page)
    }

    /** The meal planner on the phone. */
    suspend fun planLocal(prompt: String): String {
        val engine = routing?.offlineEngine ?: ingredientEngine
        return (engine as? LlmIngredientEngine)?.generatePlan(prompt) ?: engine.generateRawText(prompt)
    }

    suspend fun generateRawTextWithSource(prompt: String): Pair<String, AiSource> =
        withSource({ engine, reportModel -> engine.generateRawText(prompt, reportModel) }, { it.generateRawText(prompt) })

    fun close() {
        ingredientEngine.close()
    }
}
