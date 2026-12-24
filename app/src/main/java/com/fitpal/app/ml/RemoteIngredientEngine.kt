package com.fitpal.app.ml

import android.graphics.Bitmap
import com.fitpal.app.data.local.dao.DailyNutritionRow
import com.fitpal.app.data.local.entity.WeightEntryEntity
import com.fitpal.app.domain.DailyTargets
import com.fitpal.app.domain.PortionSize
import com.fitpal.app.domain.model.DetectedFood
import com.fitpal.app.domain.model.Ingredient
import com.fitpal.app.domain.model.MealInsights
import com.fitpal.app.domain.model.UserProfile
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Online engine powered by Google's Gemini (via [GeminiClient]). It implements the exact
 * same [IngredientEngine] interface as the on-device [LlmIngredientEngine] and reuses the
 * shared [FoodPrompts] and [FoodJsonParser], so its results are a drop-in for the offline ones.
 *
 * This engine makes no decisions about WHEN to run — it just runs and throws
 * ([GeminiQuotaException] / [GeminiUnavailableException]) when it can't. Choosing between
 * this and the offline engine (and falling back) is [RoutingIngredientEngine]'s job.
 *
 * Temperatures mirror the on-device engine per task so the two feel consistent.
 */
@Singleton
class RemoteIngredientEngine @Inject constructor(
    private val gemini: GeminiClient
) : IngredientEngine {

    override suspend fun describeMeal(text: String): List<DetectedFood> = describeMeal(text) {}

    /**
     * Like [describeMeal] but reports the live request stage for the UI tooltip, and which model
     * answered (the client may have cascaded past the first one) for the badge.
     */
    suspend fun describeMeal(
        text: String,
        onModel: (String) -> Unit = {},
        onMissing: (List<String>) -> Unit = {},
        onProgress: (String) -> Unit
    ): List<DetectedFood> = reader(onModel, onMissing, onProgress).read(text)

    /** Ask only for the words of a description that [foods] doesn't cover. */
    suspend fun describeAgain(
        text: String, foods: List<DetectedFood>, missing: List<String>, onMissing: (List<String>) -> Unit
    ): List<DetectedFood> = reader({}, onMissing, {}).lookAgain(text, foods, missing)

    private fun reader(onModel: (String) -> Unit, onMissing: (List<String>) -> Unit, onProgress: (String) -> Unit) =
        DescriptionReader(rounds = 2, prompt = FoodPrompts::describeOnline, onMissing = onMissing) { prompt, followUp ->
            if (followUp) onProgress("Adding what the first answer left out…")
            // Pure extraction (turn words into foods) — perception, not reasoning. Lean prompt, fast.
            gemini.generate(
                prompt, temperature = 0.15f, jsonMode = true, thinkingLevel = FAST,
                // The follow-up keeps its one line: a second count from 0 s would read as starting over.
                onProgress = if (followUp) ({}) else onProgress,
                // The badge names the model that read the meal, not the one that filled a gap.
                onModel = if (followUp) ({}) else onModel,
                hedgeAfterMs = HEDGE_TEXT_MS, readTimeoutMs = EXTRACTION_READ_TIMEOUT_MS
            )
        }

    override suspend fun analyzeImage(
        bitmap: Bitmap,
        note: String,
        onProgress: (String) -> Unit
    ): List<DetectedFood> = analyzeImageWithCandidates(bitmap, note, onProgress = onProgress).foods

    /**
     * Online single pass: identify ingredients AND name composite dishes AND offer choices for what it can't see
     * AND (when the plate is one ambiguous dish) offer 2-3 candidates to pick from — all from the
     * photo, in one call. No separate dish-naming pass (that two-pass design was an on-device
     * crutch). Extraction stays on the fast thinking level.
     */
    suspend fun analyzeImageWithCandidates(
        bitmap: Bitmap,
        note: String,
        onModel: (String) -> Unit = {},
        onProgress: (String) -> Unit = {}
    ): VisionResult {
        val raw = gemini.generate(
            prompt = FoodPrompts.visionOnline(note),
            images = listOf(bitmap),
            temperature = 0.2f,
            jsonMode = true,
            thinkingLevel = FAST,
            onProgress = onProgress,
            onModel = onModel,
            hedgeAfterMs = HEDGE_PHOTO_MS,
            readTimeoutMs = EXTRACTION_READ_TIMEOUT_MS
        )
        onProgress("Reading the AI's answer…")
        // A weight in the user's note is exact; measuring the photo would only move it away again.
        return FoodJsonParser.parseVisionResult(raw, measure = !PortionSize.statesWeight(note))
    }

    override suspend fun identifyDish(
        ingredients: List<Ingredient>,
        image: Bitmap?,
        note: String
    ): DishResult {
        // Not used by the online photo flow (analyzeImage already names dishes); kept for the
        // interface. Naming a dish is reasoning, so give it the deeper level if it's ever called.
        if (ingredients.isEmpty()) return DishResult()
        val raw = gemini.generate(
            prompt = FoodPrompts.dish(ingredients, note),
            images = listOfNotNull(image),
            temperature = 0.2f,
            jsonMode = true,
            thinkingLevel = DEEP
        )
        return FoodJsonParser.parseDishGroups(raw, ingredients)
    }

    override suspend fun analyzeMealInsights(foods: List<DetectedFood>): MealInsights =
        analyzeMealInsights(foods) {}

    /** Like [analyzeMealInsights] but reports which model answered, for the badge. */
    suspend fun analyzeMealInsights(foods: List<DetectedFood>, onModel: (String) -> Unit): MealInsights {
        // Health scoring / swaps / energy & mood — reasoning. Deeper prompt + deeper thinking.
        val raw = gemini.generate(
            FoodPrompts.insightsOnline(foods), temperature = 0.3f, jsonMode = true,
            thinkingLevel = DEEP, onModel = onModel
        )
        return FoodJsonParser.parseInsights(raw)
    }

    override suspend fun generateNutritionReview(
        period: String,
        rows: List<DailyNutritionRow>,
        totalDays: Int,
        profile: UserProfile,
        targets: DailyTargets?,
        weights: List<WeightEntryEntity>,
        foodLog: String,
        extraContext: String
    ): String = generateNutritionReview(period, rows, totalDays, profile, targets, weights, foodLog, extraContext) {}

    /**
     * Like [generateNutritionReview] but reports the live request stage for the UI tooltip, and
     * which model answered for the badge.
     */
    suspend fun generateNutritionReview(
        period: String,
        rows: List<DailyNutritionRow>,
        totalDays: Int,
        profile: UserProfile,
        targets: DailyTargets?,
        weights: List<WeightEntryEntity>,
        foodLog: String,
        extraContext: String,
        onModel: (String) -> Unit = {},
        onProgress: (String) -> Unit
    ): String {
        // Deep, personalised daily/weekly/monthly review — the showcase reasoning task. Leaner
        // online prompt, deeper thinking.
        return gemini.generate(
            prompt = FoodPrompts.reviewOnline(period, rows, totalDays, profile, targets, weights, foodLog, extraContext),
            temperature = 0.5f,
            jsonMode = false,
            thinkingLevel = DEEP,
            onProgress = onProgress,
            onModel = onModel
        ).trim()
    }

    override suspend fun generateRawText(prompt: String): String = generateRawText(prompt) {}

    /**
     * The meal planner (docs/redesign/10): one day's recipes as JSON. Planning is reasoning — deep
     * thinking, a little warmer than extraction so the ideas vary — and not hedged (nobody's watching
     * a plate; a day can take a while).
     */
    suspend fun generatePlan(prompt: String, onModel: (String) -> Unit, onProgress: (String) -> Unit): String =
        gemini.generate(
            prompt, temperature = 0.7f, jsonMode = true, thinkingLevel = DEEP, onProgress = onProgress, onModel = onModel
        ).trim()

    /** "What should I order?" (spec 20 §4): menu pages (photos) or a PDF, read and picked in one deep call. */
    suspend fun readMenu(
        prompt: String,
        images: List<android.graphics.Bitmap>,
        files: List<GeminiClient.InlineFile>,
        onModel: (String) -> Unit,
        onProgress: (String) -> Unit
    ): String = gemini.generate(
        prompt, images = images, temperature = 0.3f, jsonMode = true, thinkingLevel = DEEP,
        onProgress = onProgress, onModel = onModel, files = files
    ).trim()

    /** Like [generateRawText] but reports which model answered, for the badge. */
    suspend fun generateRawText(prompt: String, onModel: (String) -> Unit): String =
        gemini.generate(
            prompt, temperature = 0.5f, jsonMode = false, thinkingLevel = DEEP, onModel = onModel
        ).trim()

    override fun close() {
        // Nothing to release — calls are stateless HTTP requests.
    }

    companion object {
        /** Thinking levels: fast for perception/extraction, deep for analysis/reasoning. */
        private const val FAST = "low"
        private const val DEEP = "high"

        /**
         * The calls someone sits and watches (photo / description → foods) are hedged: if the model
         * is still silent after this long, the next model is asked in parallel and the first answer
         * wins (see [GeminiClient.generate]). A normal low-thinking extraction answers well inside it.
         */
        private const val HEDGE_PHOTO_MS = 25_000L
        private const val HEDGE_TEXT_MS = 20_000L

        /** An extraction that hasn't answered in 90 s has stalled — give up on that model, don't wait 180. */
        private const val EXTRACTION_READ_TIMEOUT_MS = 90_000
    }
}
