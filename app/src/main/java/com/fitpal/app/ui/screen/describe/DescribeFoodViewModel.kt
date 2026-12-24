package com.fitpal.app.ui.screen.describe

import com.fitpal.app.domain.model.namedLike
import com.fitpal.app.domain.model.combine
import com.fitpal.app.domain.model.withServings
import com.fitpal.app.domain.model.withWaterTotal
import com.fitpal.app.domain.model.withChoice
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitpal.app.data.local.entity.UsdaFoodEntity
import com.fitpal.app.data.repository.GalleryRepository
import com.fitpal.app.data.repository.MealRepository
import com.fitpal.app.data.repository.NutritionRepository
import com.fitpal.app.data.repository.SettingsRepository
import com.fitpal.app.data.repository.mealLogMeta
import com.fitpal.app.domain.MealLogContext
import com.fitpal.app.domain.model.DetectedFood
import com.fitpal.app.domain.model.DietaryWarning
import com.fitpal.app.domain.model.EatenAt
import com.fitpal.app.domain.model.EatenAtState
import com.fitpal.app.domain.model.Ingredient
import com.fitpal.app.domain.model.LogDecision
import com.fitpal.app.domain.model.MealContext
import com.fitpal.app.domain.model.ServingPreset
import com.fitpal.app.ml.AiSource
import com.fitpal.app.ml.AnalysisJobManager
import com.fitpal.app.ml.DietaryGate
import com.fitpal.app.ml.FoodAnalysisPipeline
import com.fitpal.app.ml.JobKind
import com.fitpal.app.ml.JobStatus
import com.fitpal.app.ml.ModelManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DescribeFoodUiState(
    val description: String = "",
    val isAnalyzing: Boolean = false,
    /** The live progress line while the AI works ("Waiting for the AI to reply… (6s)"). */
    val progressMessage: String = "",
    val hasAnalyzed: Boolean = false,
    val foods: List<DetectedFood> = emptyList(),
    val noMatchesFound: Boolean = false,
    /** Which engine produced this result — drives the "online / on-device" badge. */
    val aiSource: AiSource? = null,
    /** If it fell back to on-device, why online wasn't used (shown beneath the badge). */
    val onlineError: String? = null,
    /** Set when the online model failed and we're awaiting the user's choice (retry / on-device). */
    val onlineFailedReason: String? = null,
    /** True once the user cancels the on-device confirm prompt — the screen should pop back. */
    val cancelled: Boolean = false,
    val needsModel: Boolean = false,
    val isSaving: Boolean = false,
    val saved: Boolean = false,
    val searchQuery: String = "",
    val searchResults: List<UsdaFoodEntity> = emptyList(),
    /** True while the "Add with AI" describe-an-ingredient call is running. */
    val isAiAddingIngredient: Boolean = false,
    /** Labels of results already saved to the collection (for the filled-bookmark state). */
    val savedLabels: Set<String> = emptySet(),
    /** Pending dietary-rule warning shown before analysis; null when none. */
    val dietaryWarning: DietaryWarning? = null,
    /** The whole meal's name, if the user gave it one before logging (written by logMeal). */
    val mealName: String? = null,
    /** The dish an "Edit with AI" correction is being worked out for (null when none). */
    val aiEditingFoodIndex: Int? = null,
    /** One-shot after "Combine with…": the dishes as they were, for the Undo bar; then cleared. */
    val combinedFrom: List<DetectedFood>? = null,
    /** Words of the description the AI's answer doesn't cover; the results say so instead of hiding it. */
    val missing: List<String> = emptyList(),
    /** True while "Look again" asks for [missing]. */
    val lookingAgain: Boolean = false
) {
    val totalCalories: Float get() = foods.sumOf { it.totalCalories.toDouble() }.toFloat()

    /** Where the analysis is — the screen branches on this one value (docs/redesign/08). */
    val phase: com.fitpal.app.ui.component.AnalysisPhase
        get() = when {
            isSaving -> com.fitpal.app.ui.component.AnalysisPhase.SAVING
            onlineFailedReason != null -> com.fitpal.app.ui.component.AnalysisPhase.FAILED
            isAnalyzing -> com.fitpal.app.ui.component.AnalysisPhase.WORKING
            foods.isNotEmpty() -> com.fitpal.app.ui.component.AnalysisPhase.RESULTS
            noMatchesFound -> com.fitpal.app.ui.component.AnalysisPhase.FAILED
            else -> com.fitpal.app.ui.component.AnalysisPhase.READY
        }
}

@HiltViewModel
class DescribeFoodViewModel @Inject constructor(
    private val modelManager: ModelManager,
    private val mealRepository: MealRepository,
    private val galleryRepository: GalleryRepository,
    private val nutritionRepository: NutritionRepository,
    private val jobManager: AnalysisJobManager,
    private val pipeline: FoodAnalysisPipeline,
    private val dietaryGate: DietaryGate,
    settingsRepository: SettingsRepository,
    mealLogContext: MealLogContext
) : ViewModel() {

    private val _uiState = MutableStateFlow(DescribeFoodUiState())
    val uiState: StateFlow<DescribeFoodUiState> = _uiState

    val mealPresets: StateFlow<List<ServingPreset>> = settingsRepository.mealPresets
    val drinkPresets: StateFlow<List<ServingPreset>> = settingsRepository.drinkPresets

    private val _mealType =
        MutableStateFlow(mealLogContext.consume() ?: mealRepository.defaultMealType())
    val mealType: StateFlow<String> = _mealType
    fun setMealType(type: String) {
        _mealType.value = type
        if (ownsJob()) jobManager.updateMealType(type)
    }

    /** When the meal was eaten — "now" until picked. */
    private val eatenAtState = EatenAtState()
    val eatenAt: StateFlow<EatenAt> = eatenAtState.value

    /** Situation tags ("Home", "Family meal"…) — pickable while the AI works. */
    private val _tags = MutableStateFlow<Set<String>>(emptySet())
    val tags: StateFlow<Set<String>> = _tags

    fun pickEatenTime(time: java.time.LocalTime) {
        eatenAtState.pick(time)
        if (ownsJob()) jobManager.updateEatenAt(eatenAtState.current)
    }

    fun toggleTag(tag: String) {
        _tags.value = MealContext.toggle(_tags.value, tag)
        if (ownsJob()) jobManager.updateTags(_tags.value)
    }

    /** True when the background job is a description (this screen's kind of job). */
    private fun ownsJob(): Boolean = jobManager.current?.kind == JobKind.TEXT

    /** The day to log to — starts from Home's "+" (or today), user-editable. */
    private val _logDate = MutableStateFlow(
        mealLogContext.consumeDate()?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
            ?: java.time.LocalDate.now()
    )
    val logDate: StateFlow<java.time.LocalDate> = _logDate

    private fun logDateIso(): String = _logDate.value.format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE)

    fun setLogDate(date: java.time.LocalDate) {
        _logDate.value = date
        if (ownsJob()) jobManager.updateTargetDate(logDateIso())
    }

    private var adoptedJobId: String? = null

    init {
        // If a background text analysis is already running/finished, adopt it.
        jobManager.current?.takeIf { it.kind == JobKind.TEXT }?.let { job ->
            _mealType.value = job.mealType
            job.targetDate?.let { iso -> runCatching { java.time.LocalDate.parse(iso) }.getOrNull()?.let { _logDate.value = it } }
            eatenAtState.set(job.eatenAt)
            _tags.value = job.tags
            _uiState.update { it.copy(description = job.description) }
        }
        observeJob()
    }

    fun onDescriptionChange(text: String) {
        _uiState.update { it.copy(description = text) }
    }

    /**
     * Called when the user navigates away (back). Drop a finished-but-unlogged result so it isn't
     * auto-saved on app close; leave a still-running analysis alone (it finishes in the background).
     */
    fun onLeaveWithoutLogging() {
        val job = jobManager.current ?: return
        if (job.kind != JobKind.TEXT || job.saved) return
        if (job.status !is JobStatus.Running) jobManager.discard()
    }

    /** From the "online failed" prompt: try the online model again. */
    fun retryOnline() {
        _uiState.update { it.copy(onlineFailedReason = null, isAnalyzing = true) }
        jobManager.chooseRetryOnline()
    }

    /** From the "online failed" prompt: give up on online and run the on-device model. */
    fun useOnDevice() {
        _uiState.update { it.copy(onlineFailedReason = null, isAnalyzing = true) }
        jobManager.chooseUseLocal()
    }

    /** From the "online failed" prompt: cancel the analysis entirely and leave the screen. */
    fun cancelAnalysis() {
        jobManager.chooseCancel()
        _uiState.update { it.copy(onlineFailedReason = null, isAnalyzing = false, cancelled = true) }
    }

    /**
     * Cancel while the AI works (docs/redesign/16): the request stops and the screen goes back to the
     * description, as it was — ready to try again.
     */
    fun stopAnalysis() {
        jobManager.discard()
        _uiState.update { it.copy(isAnalyzing = false, onlineFailedReason = null, progressMessage = "") }
    }

    /** Hand the description to the background service so it survives leaving the screen/app. */
    fun analyze() {
        val text = _uiState.value.description
        if (text.isBlank()) return
        if (!modelManager.isLlmReady) {
            _uiState.update { it.copy(needsModel = true) }
            return
        }
        // Dietary-rule pre-check runs *before* the expensive analysis — so if the user's near a limit
        // and this reads like a matching food, backing out never spends the analysis call.
        viewModelScope.launch {
            val isToday = _logDate.value == java.time.LocalDate.now()
            val warning = dietaryGate.checkText(text, isToday)
            if (warning != null) _uiState.update { it.copy(dietaryWarning = warning) }
            else startAnalysisJob()
        }
    }

    private fun startAnalysisJob() {
        val text = _uiState.value.description
        if (text.isBlank()) return
        _uiState.update { it.copy(isAnalyzing = true, noMatchesFound = false, needsModel = false) }
        jobManager.startTextJob(text, _mealType.value, logDateIso(), eatenAt = eatenAtState.current, tags = _tags.value)
    }

    /** User chose to analyse despite the dietary-rule warning. */
    fun confirmDietaryWarning() {
        _uiState.update { it.copy(dietaryWarning = null) }
        startAnalysisJob()
    }

    /** User backed out at the dietary-rule warning — stay on the description, spend nothing. */
    fun dismissDietaryWarning() {
        _uiState.update { it.copy(dietaryWarning = null) }
    }

    private fun observeJob() {
        viewModelScope.launch {
            jobManager.state.collect { job ->
                if (job == null || job.kind != JobKind.TEXT) return@collect
                when (val s = job.status) {
                    is JobStatus.Running -> _uiState.update {
                        it.copy(isAnalyzing = true, aiSource = s.source, onlineFailedReason = null, progressMessage = s.message)
                    }
                    is JobStatus.OnlineFailed -> _uiState.update {
                        it.copy(isAnalyzing = false, onlineFailedReason = s.reason)
                    }
                    is JobStatus.Done -> {
                        if (adoptedJobId != job.id) {
                            adoptedJobId = job.id
                            _uiState.update {
                                it.copy(
                                    isAnalyzing = false, hasAnalyzed = true,
                                    foods = s.foods, noMatchesFound = s.foods.isEmpty(),
                                    aiSource = s.source, onlineError = s.onlineError,
                                    missing = s.missing, lookingAgain = false
                                )
                            }
                        }
                    }
                    is JobStatus.Failed -> _uiState.update {
                        it.copy(isAnalyzing = false, hasAnalyzed = true, noMatchesFound = true)
                    }
                }
            }
        }
    }

    /** Set one ingredient's weight directly. */
    fun updateIngredientGrams(foodIndex: Int, ingredientIndex: Int, grams: Float) {
        if (grams < 0f) return
        _uiState.update { state ->
            val foods = state.foods.toMutableList()
            val food = foods.getOrNull(foodIndex) ?: return@update state
            val ingredients = food.ingredients.toMutableList()
            if (ingredientIndex in ingredients.indices) {
                ingredients[ingredientIndex] = ingredients[ingredientIndex].withGrams(grams)
                foods[foodIndex] = food.copy(ingredients = ingredients)
            }
            state.copy(foods = foods)
        }
    }

    /** Rename a dish before it's logged — what the AI called it is a suggestion, not a verdict. */
    /** The Food / Drink switch on a review card. */
    fun setFoodDrink(foodIndex: Int, drink: Boolean) {
        _uiState.update { state ->
            val foods = state.foods.toMutableList()
            val food = foods.getOrNull(foodIndex) ?: return@update state
            foods[foodIndex] = food.asDrink(drink)
            state.copy(foods = foods)
        }
    }

    /** The cup on one ingredient (docs/redesign/16): that part is a drink (ml, counts as drinks) or food. */
    fun setIngredientDrink(foodIndex: Int, ingredientIndex: Int, drink: Boolean) {
        _uiState.update { state ->
            val foods = state.foods.toMutableList()
            val food = foods.getOrNull(foodIndex) ?: return@update state
            foods[foodIndex] = food.withIngredientDrink(ingredientIndex, drink)
            state.copy(foods = foods)
        }
    }

    fun renameFood(foodIndex: Int, name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        _uiState.update { state ->
            val foods = state.foods.toMutableList()
            val food = foods.getOrNull(foodIndex) ?: return@update state
            foods[foodIndex] = food.copy(label = clean)
            state.copy(foods = foods)
        }
    }

    /** Set the whole dish's weight, scaling every ingredient proportionally. */
    fun scaleFoodToGrams(foodIndex: Int, newTotalGrams: Float) {
        if (newTotalGrams <= 0f) return
        _uiState.update { state ->
            val foods = state.foods.toMutableList()
            val food = foods.getOrNull(foodIndex) ?: return@update state
            val current = food.ingredients.sumOf { it.grams.toDouble() }.toFloat()
            if (current <= 0f) return@update state
            val factor = newTotalGrams / current
            foods[foodIndex] = food.copy(ingredients = food.ingredients.map { it.withGrams(it.grams * factor) })
            state.copy(foods = foods)
        }
    }

    /** Remove one ingredient; if it was the last one, drop the whole food. */
    fun removeIngredient(foodIndex: Int, ingredientIndex: Int) {
        _uiState.update { state ->
            val foods = state.foods.toMutableList()
            val food = foods.getOrNull(foodIndex) ?: return@update state
            val ingredients = food.ingredients.toMutableList()
            if (ingredientIndex in ingredients.indices) ingredients.removeAt(ingredientIndex)
            if (ingredients.isEmpty()) {
                foods.removeAt(foodIndex)
            } else {
                foods[foodIndex] = food.copy(ingredients = ingredients)
            }
            state.copy(foods = foods)
        }
    }

    /** The 💧 field: this dish's water (ml), spread over its ingredients — as on the photo review (#5, #8). */
    fun setFoodWater(foodIndex: Int, newTotalMl: Float) {
        _uiState.update { state ->
            val foods = state.foods.toMutableList()
            val food = foods.getOrNull(foodIndex) ?: return@update state
            foods[foodIndex] = food.withWaterTotal(newTotalMl) ?: return@update state
            state.copy(foods = foods)
        }
    }

    /** The Amount stepper: how many of this dish, scaling every ingredient — as on the photo review (#5). */
    fun setServings(foodIndex: Int, newServings: Int) {
        _uiState.update { state ->
            val foods = state.foods.toMutableList()
            val food = foods.getOrNull(foodIndex) ?: return@update state
            foods[foodIndex] = food.withServings(newServings) ?: return@update state
            state.copy(foods = foods)
        }
    }

    /**
     * "Edit with AI" on a described dish (#5): the same correction as the photo review — the AI rebalances
     * the dish from a free-text note and sees its "Not sure about" groups; the dish is replaced in place.
     * On failure it's left unchanged.
     */
    fun refineFoodWithAi(foodIndex: Int, instruction: String) {
        if (instruction.isBlank()) return
        val food = _uiState.value.foods.getOrNull(foodIndex) ?: return
        _uiState.update { it.copy(aiEditingFoodIndex = foodIndex) }
        viewModelScope.launch {
            val refined = runCatching { pipeline.refineFood(food, instruction) }.getOrNull()
            _uiState.update { state ->
                val foods = state.foods.toMutableList()
                if (refined != null && foodIndex in foods.indices) {
                    // A correction shouldn't flip food↔drink or blank the name; keep those anchored.
                    foods[foodIndex] = refined.copy(label = refined.label.ifBlank { food.label }, isDrink = food.isDrink)
                }
                state.copy(foods = foods, aiEditingFoodIndex = null)
            }
        }
    }

    /** "Not sure about": swap in another option for an ingredient the AI had to guess (docs/redesign/15). */
    fun pickChoice(foodIndex: Int, groupIndex: Int, optionIndex: Int) {
        _uiState.update { state ->
            val foods = state.foods.toMutableList()
            val food = foods.getOrNull(foodIndex) ?: return@update state
            foods[foodIndex] = food.withChoice(groupIndex, optionIndex) ?: return@update state
            state.copy(foods = foods)
        }
    }

    /** Save a found food to the personal gallery for one-tap re-logging. */
    fun saveToGallery(foodIndex: Int) {
        val food = _uiState.value.foods.getOrNull(foodIndex) ?: return
        val source = _uiState.value.aiSource
        viewModelScope.launch {
            galleryRepository.saveDetectedFood(food, aiSource = source)
            _uiState.update { it.copy(savedLabels = it.savedLabels + food.label) }
        }
    }

    /** "Combine with…" (spec 23): the dishes [others] become part of [foodIndex]. */
    fun combineFoods(foodIndex: Int, others: List<Int>) = _uiState.update { state ->
        val joined = state.foods.combine(foodIndex, others) ?: return@update state
        state.copy(foods = joined.namedLike(state.mealName), combinedFrom = state.foods)
    }

    fun undoCombine(before: List<DetectedFood>) = _uiState.update { it.copy(foods = before) }

    fun clearCombined() = _uiState.update { it.copy(combinedFrom = null) }

    /** Ask the AI for the words it left out, and add them to the dishes as they are now. */
    fun lookAgain() {
        val before = _uiState.value
        if (before.lookingAgain || before.missing.isEmpty()) return
        val job = adoptedJobId
        _uiState.update { it.copy(lookingAgain = true) }
        viewModelScope.launch {
            val answer = runCatching { pipeline.describeAgain(before.description, before.foods, before.missing) }.getOrNull()
            _uiState.update { now ->
                when {
                    // Analysed again, or logged, in the meantime: this answer belongs to the old meal.
                    adoptedJobId != job || now.isAnalyzing -> now.copy(lookingAgain = false)
                    // Dishes edited while it looked keep their edits; only the new ones are added.
                    answer != null -> now.copy(
                        foods = if (now.foods == before.foods) answer.first else now.foods + answer.first.filter { a -> before.foods.none { it.label == a.label } },
                        missing = answer.second, lookingAgain = false
                    )
                    else -> now.copy(lookingAgain = false)
                }
            }
        }
    }

    fun dismissMissing() = _uiState.update { it.copy(missing = emptyList()) }

    fun removeFood(foodIndex: Int) {
        _uiState.update { state ->
            val foods = state.foods.toMutableList()
            if (foodIndex in foods.indices) foods.removeAt(foodIndex)
            state.copy(foods = foods)
        }
    }

    // ---- Add an ingredient (searches the offline food DB), before logging ----

    private var searchJob: Job? = null

    fun onSearchQueryChange(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        searchJob?.cancel()
        if (query.isBlank()) {
            _uiState.update { it.copy(searchResults = emptyList()) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(250)
            // Only the built-in simple, non-branded foods (branded products come via barcode).
            _uiState.update { it.copy(searchResults = nutritionRepository.searchFoodsOnline(query, limit = 30)) }
        }
    }

    fun clearSearch() {
        searchJob?.cancel()
        _uiState.update { it.copy(searchQuery = "", searchResults = emptyList()) }
    }

    /** Add a searched food as a new ingredient of [foodIndex] (in-memory, before logging). */
    fun addIngredient(foodIndex: Int, food: UsdaFoodEntity) {
        val ingredient = Ingredient(
            name = food.description,
            grams = food.commonServingGrams ?: 100f,
            caloriesPer100g = food.caloriesPer100g,
            proteinPer100g = food.proteinPer100g,
            fatPer100g = food.fatPer100g,
            carbsPer100g = food.carbsPer100g,
            fiberPer100g = food.fiberPer100g,
            // Linked to its database row so the background check can fill its fibre/vitamins once.
            sourceFoodId = food.fdcId
        )
        _uiState.update { state ->
            val foods = state.foods.toMutableList()
            foods.getOrNull(foodIndex)?.let { f ->
                foods[foodIndex] = f.copy(ingredients = f.ingredients + ingredient)
            }
            state.copy(foods = foods, searchQuery = "", searchResults = emptyList())
        }
    }

    /** Describe an ingredient to the AI (online or on-device) and add what it returns. */
    fun addIngredientWithAi(foodIndex: Int, text: String) {
        if (text.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isAiAddingIngredient = true) }
            val added = runCatching { pipeline.describeMeal(text).flatMap { it.ingredients } }.getOrDefault(emptyList())
            _uiState.update { state ->
                val foods = state.foods.toMutableList()
                foods.getOrNull(foodIndex)?.let { f -> foods[foodIndex] = f.copy(ingredients = f.ingredients + added) }
                state.copy(foods = foods, searchQuery = "", searchResults = emptyList(), isAiAddingIngredient = false)
            }
        }
    }

    /** Name the whole meal before logging (empty = no name; the meal type shows instead). */
    fun renameMeal(name: String) = _uiState.update { it.copy(mealName = name.trim().takeIf { n -> n.isNotEmpty() }) }

    /** The ⋯ menu's "Save all to collection": every dish not saved yet. */
    fun saveAllToGallery() {
        _uiState.value.foods.forEachIndexed { i, food -> if (food.label !in _uiState.value.savedLabels) saveToGallery(i) }
    }

    /** Log the found foods. [decision] = what the fasting check decided. */
    fun logMeal(decision: LogDecision = LogDecision.NONE) {
        val foods = _uiState.value.foods
        if (foods.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            try {
                mealRepository.logMeal(
                    foods, _mealType.value,
                    date = logDateIso(),
                    source = _uiState.value.aiSource,
                    meta = mealLogMeta(_logDate.value, eatenAtState.current, decision, _tags.value)
                        .copy(name = _uiState.value.mealName)
                )
                jobManager.completeByUser()
                _uiState.update { it.copy(isSaving = false, saved = true) }
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }
}
