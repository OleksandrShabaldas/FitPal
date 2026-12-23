package com.fitpal.app.ui.screen.analysis

import com.fitpal.app.domain.model.namedLike
import com.fitpal.app.domain.model.combine
import com.fitpal.app.domain.model.withChoice
import com.fitpal.app.domain.model.withServings
import com.fitpal.app.domain.model.withWaterTotal
import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitpal.app.data.local.entity.UsdaFoodEntity
import com.fitpal.app.data.repository.GalleryRepository
import com.fitpal.app.data.repository.MealRepository
import com.fitpal.app.data.repository.NutritionRepository
import com.fitpal.app.data.repository.mealLogMeta
import com.fitpal.app.domain.MealLogContext
import com.fitpal.app.domain.HealthScorer
import com.fitpal.app.domain.model.DetectedFood
import com.fitpal.app.domain.model.DietaryWarning
import com.fitpal.app.domain.model.EatenAt
import com.fitpal.app.domain.model.EatenAtState
import com.fitpal.app.domain.model.LogDecision
import com.fitpal.app.domain.model.MealContext
import com.fitpal.app.domain.model.Micronutrients
import com.fitpal.app.domain.model.Ingredient
import com.fitpal.app.domain.model.MealInsights
import com.fitpal.app.ml.AiSource
import com.fitpal.app.ml.AnalysisJobManager
import com.fitpal.app.ml.DietaryGate
import com.fitpal.app.ml.FoodAnalysisPipeline
import com.fitpal.app.ml.JobKind
import com.fitpal.app.ml.JobStatus
import com.fitpal.app.ml.ModelManager
import com.fitpal.app.ml.PhotoTimestamp
import com.fitpal.app.ui.navigation.Screen
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject

data class AnalysisUiState(
    val isAnalyzing: Boolean = false,
    val progressMessage: String = "",
    /** Optional note the user adds before generation (ingredients, size, grammage…). */
    val note: String = "",
    /** True once a photo is ready but the user hasn't started analysis yet. */
    val readyToAnalyze: Boolean = false,
    val detectedFoods: List<DetectedFood> = emptyList(),
    // Candidate dishes the loose photo ingredients might form (most likely first).
    val dishCandidates: List<DetectedFood> = emptyList(),
    val selectedDishIndex: Int = 0,
    val error: String? = null,
    val isSaving: Boolean = false,
    val savedSuccessfully: Boolean = false,
    val savedFoodIndices: Set<Int> = emptySet(),
    /** Maps food index → gallery DB id so we can unsave. */
    val savedGalleryIds: Map<Int, Long> = emptyMap(),
    val needsModel: Boolean = false,
    val needsImage: Boolean = false,
    /** The source photo being analyzed — shown at the top of the screen. */
    val imageUri: String? = null,
    // AI insights — health score, swaps, energy/mood, pairings
    val isLoadingInsights: Boolean = false,
    val insights: MealInsights? = null,
    /** Which engine produced this result — drives the "online / on-device" badge. */
    val aiSource: AiSource? = null,
    /** If it fell back to on-device, why online wasn't used (shown beneath the badge). */
    val onlineError: String? = null,
    /** Set when the online model failed and we're awaiting the user's choice (retry / on-device). */
    val onlineFailedReason: String? = null,
    /** True once the user cancels the on-device confirm prompt — the screen should pop back. */
    val cancelled: Boolean = false,
    // Add-ingredient search (before logging)
    val searchQuery: String = "",
    val searchResults: List<UsdaFoodEntity> = emptyList(),
    /** True while the "Add with AI" describe-an-ingredient call is running. */
    val isAiAddingIngredient: Boolean = false,
    /** Which food card is being re-evaluated by "Edit with AI" (null = none) — drives its spinner. */
    val aiEditingFoodIndex: Int? = null,
    /** One-shot confirmation after "copy to another date" — shown as a toast, then cleared. */
    val copyConfirmation: String? = null,
    /** Pending dietary-rule warning shown before analysis; null when none. */
    val dietaryWarning: DietaryWarning? = null,
    /** The whole meal's name, if the user gave it one before logging (written by logMeal). */
    val mealName: String? = null,
    /** One-shot after "Combine with…": the state's dishes as they were, for the Undo bar; then cleared. */
    val combinedFrom: BeforeCombine? = null
) {
    /** Where the analysis is — the screen branches on this one value (docs/redesign/08). */
    val phase: com.fitpal.app.ui.component.AnalysisPhase
        get() = when {
            isSaving -> com.fitpal.app.ui.component.AnalysisPhase.SAVING
            onlineFailedReason != null -> com.fitpal.app.ui.component.AnalysisPhase.FAILED
            isAnalyzing -> com.fitpal.app.ui.component.AnalysisPhase.WORKING
            detectedFoods.isNotEmpty() -> com.fitpal.app.ui.component.AnalysisPhase.RESULTS
            error != null -> com.fitpal.app.ui.component.AnalysisPhase.FAILED
            readyToAnalyze -> com.fitpal.app.ui.component.AnalysisPhase.READY
            else -> com.fitpal.app.ui.component.AnalysisPhase.WORKING
        }
}

/** The dishes and what belongs to them before a combine, for Undo. */
class BeforeCombine(
    val foods: List<DetectedFood>, val candidates: List<DetectedFood>, val selected: Int, val saved: Set<Int>, val savedIds: Map<Int, Long>
)

@HiltViewModel
class AnalysisViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    savedStateHandle: SavedStateHandle,
    private val mealRepository: MealRepository,
    private val galleryRepository: GalleryRepository,
    private val nutritionRepository: NutritionRepository,
    private val modelManager: ModelManager,
    private val jobManager: AnalysisJobManager,
    private val pipeline: FoodAnalysisPipeline,
    private val dietaryGate: DietaryGate,
    mealLogContext: MealLogContext
) : ViewModel() {

    private val _uiState = MutableStateFlow(AnalysisUiState())
    val uiState: StateFlow<AnalysisUiState> = _uiState

    private val _mealType =
        MutableStateFlow(mealLogContext.consume() ?: mealRepository.defaultMealType())
    val mealType: StateFlow<String> = _mealType
    fun setMealType(type: String) {
        _mealType.value = type
        if (ownsJob()) jobManager.updateMealType(type)
    }

    /** When the meal was eaten — the photo's own time when it's recent, else "now" until picked. */
    private val eatenAtState = EatenAtState()
    val eatenAt: StateFlow<EatenAt> = eatenAtState.value

    /** Situation tags ("Home", "Family meal"…) — pickable while the AI works. */
    private val _tags = MutableStateFlow<Set<String>>(emptySet())
    val tags: StateFlow<Set<String>> = _tags

    fun pickEatenTime(time: java.time.LocalTime) {
        eatenAtState.pick(time)
        if (ownsJob()) jobManager.updateEatenAt(eatenAtState.current)
    }

    /** Apply an older photo's capture time that was only offered (moves the log date to match). */
    fun usePhotoSuggestion() {
        val taken = eatenAtState.current.photoSuggestion ?: return
        setLogDate(taken.toLocalDate())
        eatenAtState.usePhotoTime(taken.toLocalTime())
        if (ownsJob()) jobManager.updateEatenAt(eatenAtState.current)
    }

    fun toggleTag(tag: String) {
        _tags.value = MealContext.toggle(_tags.value, tag)
        if (ownsJob()) jobManager.updateTags(_tags.value)
    }

    /** True when the background job is this screen's photo (so on-screen edits apply to it). */
    private fun ownsJob(): Boolean =
        jobManager.current?.let { it.kind == JobKind.IMAGE && it.imageUri == sourceImageUri } == true

    /**
     * On-demand health analysis for the current foods, shown right here before logging. The service
     * also generates this automatically after recognition; this is the explicit "Generate / Refresh"
     * path so it's always available and re-runnable from the review screen.
     */
    fun generateInsights() {
        val foods = _uiState.value.detectedFoods
        if (foods.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingInsights = true) }
            val ai = runCatching { pipeline.analyzeMealInsights(foods) }.getOrNull()
            _uiState.update { it.copy(isLoadingInsights = false, insights = ai ?: deterministicInsights(foods)) }
        }
    }

    /** A guaranteed result when the AI text can't be produced: the deterministic score + factors. */
    private fun deterministicInsights(foods: List<DetectedFood>): MealInsights {
        val micros = foods.fold(Micronutrients()) { acc, f -> acc + f.totalMicros }
        val scored = HealthScorer.score(
            calories = foods.sumOf { it.totalCalories.toDouble() }.toFloat(),
            protein = foods.sumOf { it.totalProtein.toDouble() }.toFloat(),
            fat = foods.sumOf { it.totalFat.toDouble() }.toFloat(),
            carbs = foods.sumOf { it.totalCarbs.toDouble() }.toFloat(),
            fiber = foods.sumOf { it.totalFiber.toDouble() }.toFloat(),
            grams = foods.sumOf { it.totalGrams.toDouble() }.toFloat(),
            isDrink = foods.all { it.isDrink },
            micros = micros
        )
        return MealInsights(scored.score, scored.factors, emptyList(), "", "", emptyList())
    }

    /** The day Home was showing when "+" was tapped, if any (a photo mustn't move the meal off it). */
    private val pendingDate: java.time.LocalDate? =
        mealLogContext.consumeDate()?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }

    /** The day this meal will be logged to — starts from Home's "+" (or today), user-editable. */
    private val _logDate = MutableStateFlow(pendingDate ?: java.time.LocalDate.now())
    val logDate: StateFlow<java.time.LocalDate> = _logDate

    private fun logDateIso(): String = _logDate.value.format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE)

    fun setLogDate(date: java.time.LocalDate) {
        _logDate.value = date
        if (ownsJob()) jobManager.updateTargetDate(logDateIso())
    }

    private val sourceImageUri: String? = savedStateHandle.get<String>(Screen.Analysis.ARG_IMAGE_URI)

    /** So we only copy the generated result into editable state once (then the user owns it). */
    private var adoptedJobId: String? = null

    init {
        val imageUri = sourceImageUri
        _uiState.update { it.copy(imageUri = imageUri) }
        val existing = jobManager.current
        when {
            // A background analysis for THIS photo is already running or finished — adopt it
            // (e.g. the user tapped the "meal analysed" notification). A different photo
            // falls through and starts fresh.
            existing != null && existing.kind == JobKind.IMAGE && existing.imageUri == imageUri -> {
                _mealType.value = existing.mealType
                existing.targetDate?.let { iso -> runCatching { java.time.LocalDate.parse(iso) }.getOrNull()?.let { _logDate.value = it } }
                eatenAtState.set(existing.eatenAt)
                _tags.value = existing.tags
                _uiState.update { it.copy(imageUri = existing.imageUri ?: imageUri) }
            }
            imageUri == null -> _uiState.update { it.copy(needsImage = true) }
            !modelManager.isLlmReady -> _uiState.update { it.copy(needsModel = true) }
            else -> {
                _uiState.update { it.copy(readyToAnalyze = true) }
                readPhotoTime(imageUri)
            }
        }
        observeJob()
    }

    /**
     * File the meal at the photo's own capture time: applied on its own when the photo is recent (a
     * meal you're logging now), otherwise only offered — a re-used old photo shouldn't back-date
     * today's meal. The photo's time also counts as proof for the fasting warning.
     */
    private fun readPhotoTime(uri: String) {
        viewModelScope.launch {
            val taken = withContext(Dispatchers.IO) {
                runCatching { PhotoTimestamp.read(context, Uri.parse(uri)) }.getOrNull()
            } ?: return@launch
            // Don't overrule a time the user already picked by hand while this was loading.
            if (eatenAtState.current.time != null) return@launch
            val today = java.time.LocalDate.now()
            val explicitDate = pendingDate != null && pendingDate != today
            val applied = EatenAt.autoApply(taken, _logDate.value, explicitDate)
            if (applied != null) {
                val (date, time) = applied
                if (date != _logDate.value) setLogDate(date)
                eatenAtState.usePhotoTime(time)
            } else {
                eatenAtState.suggestPhoto(taken)
            }
            if (ownsJob()) jobManager.updateEatenAt(eatenAtState.current)
        }
    }

    fun setNote(text: String) {
        _uiState.update { it.copy(note = text) }
    }

    /**
     * Called when the user navigates away from this screen (back). If a FINISHED result was never
     * logged, drop it so it isn't auto-saved on app close (the user reviewed it and declined).
     * A still-running analysis is left alone — it finishes in the background and can be resumed
     * from the notification, and leaving the whole app (home) doesn't dispose this screen.
     */
    fun onLeaveWithoutLogging() {
        val job = jobManager.current ?: return
        if (job.kind != JobKind.IMAGE || job.saved) return
        if (job.status !is JobStatus.Running) jobManager.discard()
    }

    /** From the "online failed" prompt: try the online model again. */
    fun retryOnline() {
        _uiState.update { it.copy(onlineFailedReason = null, isAnalyzing = true, progressMessage = "Retrying online…") }
        jobManager.chooseRetryOnline()
    }

    /** From the "online failed" prompt: give up on online and run the on-device model. */
    fun useOnDevice() {
        _uiState.update { it.copy(onlineFailedReason = null, isAnalyzing = true, progressMessage = "Switching to on-device…") }
        jobManager.chooseUseLocal()
    }

    /** From the "online failed" prompt: cancel the analysis entirely and leave the screen. */
    fun cancelAnalysis() {
        jobManager.chooseCancel()
        _uiState.update { it.copy(onlineFailedReason = null, isAnalyzing = false, cancelled = true) }
    }

    /**
     * Cancel while the AI works (docs/redesign/16): the request stops and the screen goes back to
     * before Analyse, with the photo, note and details as they were — ready to try again.
     */
    fun stopAnalysis() {
        jobManager.discard()
        _uiState.update {
            it.copy(isAnalyzing = false, onlineFailedReason = null, error = null, progressMessage = "", readyToAnalyze = true)
        }
    }

    /** Hand the photo to the background service; it survives leaving the screen/app. */
    fun startAnalysis() {
        val uri = sourceImageUri ?: return
        // Dietary-rule pre-check first (only when a rule is near/over). If the photo looks like a
        // dessert etc. and the user backs out, the expensive analysis is never sent.
        viewModelScope.launch {
            val isToday = _logDate.value == java.time.LocalDate.now()
            val warning = dietaryGate.checkPhoto(uri, _uiState.value.note, isToday)
            if (warning != null) _uiState.update { it.copy(dietaryWarning = warning) }
            else startAnalysisJob()
        }
    }

    private fun startAnalysisJob() {
        val uri = sourceImageUri ?: return
        _uiState.update { it.copy(readyToAnalyze = false, isAnalyzing = true, error = null, progressMessage = "Starting…") }
        jobManager.startImageJob(
            uri, _uiState.value.note, _mealType.value, logDateIso(),
            eatenAt = eatenAtState.current, tags = _tags.value
        )
    }

    /** User chose to analyse despite the dietary-rule warning. */
    fun confirmDietaryWarning() {
        _uiState.update { it.copy(dietaryWarning = null) }
        startAnalysisJob()
    }

    /** User backed out at the dietary-rule warning — stay on the photo, spend nothing. */
    fun dismissDietaryWarning() {
        _uiState.update { it.copy(dietaryWarning = null, readyToAnalyze = true) }
    }

    /** Mirror the background job's progress / result into the screen state. */
    private fun observeJob() {
        viewModelScope.launch {
            jobManager.state.collect { job ->
                if (job == null || job.kind != JobKind.IMAGE) return@collect
                when (val s = job.status) {
                    is JobStatus.Running -> _uiState.update {
                        it.copy(
                            isAnalyzing = true, readyToAnalyze = false, error = null,
                            progressMessage = s.message, aiSource = s.source, onlineFailedReason = null
                        )
                    }
                    is JobStatus.OnlineFailed -> _uiState.update {
                        it.copy(isAnalyzing = false, onlineFailedReason = s.reason)
                    }
                    is JobStatus.Done -> {
                        if (adoptedJobId != job.id) {
                            adoptedJobId = job.id
                            _uiState.update {
                                it.copy(
                                    isAnalyzing = false, readyToAnalyze = false,
                                    detectedFoods = s.foods, dishCandidates = withOwnGuessFirst(s.foods, s.dishCandidates), selectedDishIndex = 0
                                )
                            }
                        }
                        // Insights arrive a little after the foods — track them live without
                        // disturbing any edits the user has made to the foods.
                        _uiState.update {
                            it.copy(
                                aiSource = s.source, onlineError = s.onlineError, onlineFailedReason = null,
                                insights = s.insights, isLoadingInsights = s.insights == null
                            )
                        }
                    }
                    is JobStatus.Failed -> _uiState.update { it.copy(isAnalyzing = false, error = s.message) }
                }
            }
        }
    }

    fun updateIngredientGrams(foodIndex: Int, ingredientIndex: Int, newGrams: Float) {
        _uiState.update { state ->
            val foods = state.detectedFoods.toMutableList()
            if (foodIndex in foods.indices) {
                val food = foods[foodIndex]
                val ingredients = food.ingredients.toMutableList()
                if (ingredientIndex in ingredients.indices) {
                    ingredients[ingredientIndex] = ingredients[ingredientIndex].withGrams(newGrams)
                    foods[foodIndex] = food.copy(ingredients = ingredients)
                }
            }
            state.copy(detectedFoods = foods)
        }
    }

    /** Override a food's identified water content (ml), spread across its ingredients by weight. */
    fun setFoodWater(foodIndex: Int, newTotalMl: Float) {
        _uiState.update { state ->
            val foods = state.detectedFoods.toMutableList()
            val food = foods.getOrNull(foodIndex) ?: return@update state
            foods[foodIndex] = food.withWaterTotal(newTotalMl) ?: return@update state
            state.copy(detectedFoods = foods)
        }
    }

    /**
     * Set how many of this item were eaten (the +/− "Amount" stepper). Scales every ingredient's
     * weight by the change so the totals track it — grams stay the single source of truth, so
     * logging needs no special handling. If the user later hand-edits a weight, the count is just a
     * shortcut that already applied; the next +/− scales from whatever's currently there.
     */
    fun setServings(foodIndex: Int, newServings: Int) {
        _uiState.update { state ->
            val foods = state.detectedFoods.toMutableList()
            val food = foods.getOrNull(foodIndex) ?: return@update state
            foods[foodIndex] = food.withServings(newServings) ?: return@update state
            state.copy(detectedFoods = foods)
        }
    }

    /** Rename a dish before it's logged — what the AI called it is a suggestion, not a verdict. */
    fun renameFood(foodIndex: Int, name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        _uiState.update { state ->
            val foods = state.detectedFoods.toMutableList()
            val food = foods.getOrNull(foodIndex) ?: return@update state
            foods[foodIndex] = food.copy(label = clean)
            state.copy(detectedFoods = foods)
        }
    }

    /** Set the whole dish's weight, scaling every ingredient proportionally. */
    fun scaleFoodToGrams(foodIndex: Int, newTotalGrams: Float) {
        if (newTotalGrams <= 0f) return
        _uiState.update { state ->
            val foods = state.detectedFoods.toMutableList()
            val food = foods.getOrNull(foodIndex) ?: return@update state
            val current = food.ingredients.sumOf { it.grams.toDouble() }.toFloat()
            if (current <= 0f) return@update state
            val factor = newTotalGrams / current
            foods[foodIndex] = food.copy(ingredients = food.ingredients.map { it.withGrams(it.grams * factor) })
            state.copy(detectedFoods = foods)
        }
    }

    /** Remove one ingredient from a dish; if it was the last, drop the whole food. */
    fun removeIngredient(foodIndex: Int, ingredientIndex: Int) {
        _uiState.update { state ->
            val foods = state.detectedFoods.toMutableList()
            val food = foods.getOrNull(foodIndex) ?: return@update state
            val ingredients = food.ingredients.toMutableList()
            if (ingredientIndex in ingredients.indices) ingredients.removeAt(ingredientIndex)
            if (ingredients.isEmpty()) foods.removeAt(foodIndex)
            else foods[foodIndex] = food.copy(ingredients = ingredients)
            state.copy(detectedFoods = foods)
        }
    }

    /**
     * "Not sure about" (docs/redesign/15): put option [optionIndex] of choice [groupIndex] in the
     * dish in place of the one there now, at its weight. Nothing is ever added.
     */
    fun pickChoice(foodIndex: Int, groupIndex: Int, optionIndex: Int) {
        _uiState.update { state ->
            val foods = state.detectedFoods.toMutableList()
            val food = foods.getOrNull(foodIndex) ?: return@update state
            foods[foodIndex] = food.withChoice(groupIndex, optionIndex) ?: return@update state
            state.copy(detectedFoods = foods)
        }
    }

    /** Log everything on screen as a meal. [decision] = what the fasting check decided. */
    fun logMeal(decision: LogDecision = LogDecision.NONE) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            try {
                val savedPhoto = withContext(Dispatchers.IO) { persistImage(sourceImageUri) }
                mealRepository.logMeal(
                    foods = _uiState.value.detectedFoods,
                    mealType = _mealType.value,
                    photoPath = savedPhoto,
                    insights = _uiState.value.insights,
                    date = logDateIso(),
                    source = _uiState.value.aiSource,
                    meta = mealLogMeta(_logDate.value, eatenAtState.current, decision, _tags.value)
                        .copy(name = _uiState.value.mealName)
                )
                // The user handled it — stop the background service so it doesn't auto-save again.
                jobManager.completeByUser()
                _uiState.update { it.copy(isSaving = false, savedSuccessfully = true) }
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false, error = "Failed to save: ${e.message}") }
            }
        }
    }

    /**
     * #2 — "copy to another date": log the current meal to an ADDITIONAL day, without leaving the
     * screen (so the user can still log it to the primary date too). Sets a one-shot confirmation.
     */
    fun copyToDate(
        date: java.time.LocalDate,
        mealType: String? = null,
        copies: Int = 1,
        decision: LogDecision = LogDecision.NONE
    ) {
        val n = copies.coerceIn(1, 20)
        viewModelScope.launch {
            try {
                repeat(n) {
                    // Each copy persists its own photo file so deleting one meal can't orphan another's image.
                    val savedPhoto = withContext(Dispatchers.IO) { persistImage(sourceImageUri) }
                    mealRepository.logMeal(
                        foods = _uiState.value.detectedFoods,
                        mealType = mealType ?: _mealType.value,
                        photoPath = savedPhoto,
                        insights = _uiState.value.insights,
                        date = date.format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE),
                        source = _uiState.value.aiSource,
                        // A copy is another way to log — it lands "now" on its day, keeps the tags.
                        meta = mealLogMeta(date, EatenAt(), decision, _tags.value)
                    )
                }
                val label = com.fitpal.app.ui.component.logDateLabel(date).lowercase()
                _uiState.update {
                    it.copy(copyConfirmation = if (n == 1) "Copied to $label" else "$n copies to $label")
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(copyConfirmation = "Couldn't copy: ${e.message}") }
            }
        }
    }

    fun clearCopyConfirmation() {
        _uiState.update { it.copy(copyConfirmation = null) }
    }

    private fun persistImage(uriString: String?): String? {
        if (uriString.isNullOrBlank()) return null
        return try {
            val uri = Uri.parse(uriString)
            val dir = File(context.filesDir, "meal_photos").also { it.mkdirs() }
            val dest = File(dir, "meal_${UUID.randomUUID()}.jpg")
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            } ?: return uriString
            dest.absolutePath
        } catch (e: Exception) {
            uriString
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
            val foods = state.detectedFoods.toMutableList()
            foods.getOrNull(foodIndex)?.let { f ->
                foods[foodIndex] = f.copy(ingredients = f.ingredients + ingredient)
            }
            state.copy(detectedFoods = foods, searchQuery = "", searchResults = emptyList())
        }
    }

    /** Describe an ingredient to the AI (online or on-device) and add what it returns. */
    fun addIngredientWithAi(foodIndex: Int, text: String) {
        if (text.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isAiAddingIngredient = true) }
            val added = runCatching { pipeline.describeMeal(text).flatMap { it.ingredients } }.getOrDefault(emptyList())
            _uiState.update { state ->
                val foods = state.detectedFoods.toMutableList()
                foods.getOrNull(foodIndex)?.let { f -> foods[foodIndex] = f.copy(ingredients = f.ingredients + added) }
                state.copy(detectedFoods = foods, searchQuery = "", searchResults = emptyList(), isAiAddingIngredient = false)
            }
        }
    }

    /**
     * "Edit with AI": re-evaluate a whole food from a free-text correction ("there are also beans",
     * "no cheese", "it's grilled not fried"). Unlike add-ingredient, the AI rebalances every
     * ingredient's weight to fit the original total and may add/remove/rename items — then it
     * replaces the food in place. On failure (no AI / unparseable) the food is left unchanged.
     * The AI also sees the dish's "Not sure about" groups (the 4 Nov review, #8), so "add everything
     * from those variations" works, and the answer's `choices` are what's still unsure afterwards.
     */
    fun refineFoodWithAi(foodIndex: Int, instruction: String) {
        if (instruction.isBlank()) return
        val food = _uiState.value.detectedFoods.getOrNull(foodIndex) ?: return
        _uiState.update { it.copy(aiEditingFoodIndex = foodIndex) }
        viewModelScope.launch {
            val refined = runCatching { pipeline.refineFood(food, instruction) }.getOrNull()
            _uiState.update { state ->
                val foods = state.detectedFoods.toMutableList()
                if (refined != null && foodIndex in foods.indices) {
                    // A correction shouldn't flip food↔drink or blank the name; keep those anchored.
                    foods[foodIndex] = refined.copy(
                        label = refined.label.ifBlank { food.label },
                        isDrink = food.isDrink
                    )
                }
                state.copy(detectedFoods = foods, aiEditingFoodIndex = null)
            }
        }
    }

    /** Remove a food the AI got wrong (common with a full plate of several items). */
    /**
     * "Combine with…" (spec 23): the dishes [others] become part of [foodIndex]. The other likely names were for one
     * of the parts, and the collection marks go by position, so both go (Undo brings them back).
     */
    fun combineFoods(foodIndex: Int, others: List<Int>) = _uiState.update { state ->
        val joined = state.detectedFoods.combine(foodIndex, others) ?: return@update state
        state.copy(
            detectedFoods = joined.namedLike(state.mealName), dishCandidates = emptyList(), selectedDishIndex = 0,
            savedFoodIndices = emptySet(), savedGalleryIds = emptyMap(),
            combinedFrom = BeforeCombine(state.detectedFoods, state.dishCandidates, state.selectedDishIndex, state.savedFoodIndices, state.savedGalleryIds)
        )
    }

    fun undoCombine(before: BeforeCombine) = _uiState.update {
        it.copy(
            detectedFoods = before.foods, dishCandidates = before.candidates, selectedDishIndex = before.selected,
            savedFoodIndices = before.saved, savedGalleryIds = before.savedIds
        )
    }

    fun clearCombined() = _uiState.update { it.copy(combinedFrom = null) }

    fun removeFood(foodIndex: Int) {
        _uiState.update { state ->
            val foods = state.detectedFoods.toMutableList()
            if (foodIndex in foods.indices) foods.removeAt(foodIndex)
            state.copy(detectedFoods = foods)
        }
    }

    /** Pick which candidate dish to log — swaps in its ingredients + choices (drinks stay put). */
    /** Name the whole meal before logging (empty = no name; the meal type shows instead). */
    fun renameMeal(name: String) = _uiState.update { it.copy(mealName = name.trim().takeIf { n -> n.isNotEmpty() }) }

    /** The ⋯ menu's "Save all to collection": every dish not saved yet. */
    fun saveAllToGallery() {
        _uiState.value.detectedFoods.indices.forEach { if (it !in _uiState.value.savedFoodIndices) saveToGallery(it) }
    }

    /**
     * The candidates with the dish as the AI first named it in slot 0 (the 16 Dec review, #4): the "Dish" row
     * shows them all with the current one picked, so the first guess must be one of them to go back to.
     */
    private fun withOwnGuessFirst(foods: List<DetectedFood>, candidates: List<DetectedFood>): List<DetectedFood> {
        if (candidates.isEmpty()) return candidates
        val own = foods.firstOrNull { !it.isDrink } ?: return candidates
        val rest = candidates.filterNot { it.label.trim().equals(own.label.trim(), ignoreCase = true) }
        val same = candidates.firstOrNull { it.label.trim().equals(own.label.trim(), ignoreCase = true) }
        return listOf(same ?: own) + rest
    }

    fun selectDish(index: Int) {
        _uiState.update { state ->
            val candidate = state.dishCandidates.getOrNull(index) ?: return@update state
            state.copy(selectedDishIndex = index, detectedFoods = listOf(candidate) + state.detectedFoods.filter { it.isDrink })
        }
    }

    /** The Food / Drink switch on a review card: ml vs g, drink presets, and counting toward water. */
    fun setFoodDrink(foodIndex: Int, drink: Boolean) {
        _uiState.update { state ->
            val foods = state.detectedFoods.toMutableList()
            val food = foods.getOrNull(foodIndex) ?: return@update state
            foods[foodIndex] = food.asDrink(drink)
            state.copy(detectedFoods = foods)
        }
    }

    /** The cup on one ingredient (docs/redesign/16): that part is a drink (ml, counts as drinks) or food. */
    fun setIngredientDrink(foodIndex: Int, ingredientIndex: Int, drink: Boolean) {
        _uiState.update { state ->
            val foods = state.detectedFoods.toMutableList()
            val food = foods.getOrNull(foodIndex) ?: return@update state
            foods[foodIndex] = food.withIngredientDrink(ingredientIndex, drink)
            state.copy(detectedFoods = foods)
        }
    }

    /** Save a single detected food item to the gallery for future quick-logging — with its photo
     *  and the generated AI analysis, so opening the saved food shows the full screen. */
    fun saveToGallery(foodIndex: Int) {
        if (_uiState.value.savedFoodIndices.contains(foodIndex)) return
        viewModelScope.launch {
            val food = _uiState.value.detectedFoods.getOrNull(foodIndex) ?: return@launch
            val photo = withContext(Dispatchers.IO) { persistImage(sourceImageUri) }
            val galleryId = galleryRepository.saveDetectedFood(
                food = food,
                photoPath = photo,
                insights = _uiState.value.insights,
                aiSource = _uiState.value.aiSource
            )
            _uiState.update {
                it.copy(
                    savedFoodIndices = it.savedFoodIndices + foodIndex,
                    savedGalleryIds = it.savedGalleryIds + (foodIndex to galleryId)
                )
            }
        }
    }

    /** Remove a previously-saved food from the gallery (toggle off). */
    fun removeFromGallery(foodIndex: Int) {
        val galleryId = _uiState.value.savedGalleryIds[foodIndex] ?: return
        viewModelScope.launch {
            val pair = galleryRepository.getFoodWithIngredients(galleryId)
            if (pair != null) galleryRepository.deleteFood(pair.first)
            _uiState.update {
                it.copy(
                    savedFoodIndices = it.savedFoodIndices - foodIndex,
                    savedGalleryIds = it.savedGalleryIds - foodIndex
                )
            }
        }
    }
}
