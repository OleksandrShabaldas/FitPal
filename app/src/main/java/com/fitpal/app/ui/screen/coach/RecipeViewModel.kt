package com.fitpal.app.ui.screen.coach

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitpal.app.data.local.MealJson
import com.fitpal.app.data.local.entity.PlannedMealEntity
import com.fitpal.app.data.local.entity.UsdaFoodEntity
import com.fitpal.app.data.repository.ExerciseRepository
import com.fitpal.app.data.repository.MealRepository
import com.fitpal.app.data.repository.NutritionRepository
import com.fitpal.app.data.repository.PlannerRepository
import com.fitpal.app.data.repository.SettingsRepository
import com.fitpal.app.data.repository.StepRepository
import com.fitpal.app.data.repository.WeightRepository
import com.fitpal.app.domain.Allergens
import com.fitpal.app.domain.BmrCalculator
import com.fitpal.app.domain.DailyTargets
import com.fitpal.app.domain.model.DetectedFood
import com.fitpal.app.domain.model.Ingredient
import com.fitpal.app.domain.model.LogDecision
import com.fitpal.app.domain.model.PlannedRecipe
import com.fitpal.app.domain.model.RecipeIngredient
import com.fitpal.app.ml.AiSource
import com.fitpal.app.ml.FoodAnalysisPipeline
import com.fitpal.app.ml.FoodJsonParser
import com.fitpal.app.ml.FoodPrompts
import com.fitpal.app.domain.RecipeAmounts
import com.fitpal.app.ui.navigation.Screen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import javax.inject.Inject
import kotlin.math.roundToInt

/**
 * One planned meal's recipe (docs/redesign/10): read it, change the ingredients if you cooked it
 * differently (saved as you go, the allergen check re-run), cook along, and log it — through the
 * normal log path, as one meal linked back to the plan.
 */
@HiltViewModel
class RecipeViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val planner: PlannerRepository,
    private val meals: MealRepository,
    private val nutrition: NutritionRepository,
    private val pipeline: FoodAnalysisPipeline,
    private val settings: SettingsRepository,
    private val weights: WeightRepository,
    private val steps: StepRepository,
    private val exercise: ExerciseRepository,
    private val cookTimers: com.fitpal.app.ml.CookTimers,
    private val logger: com.fitpal.app.data.repository.RecipeLogger
) : ViewModel() {

    private val id: Long = savedState.get<String>(Screen.PlannedMeal.ARG_ID)?.toLongOrNull()
        ?: savedState.get<Long>(Screen.PlannedMeal.ARG_ID) ?: -1L

    /** Cook mode's step timers (docs/redesign/14), by [timerKey]. */
    val timers: StateFlow<Map<String, com.fitpal.app.ml.CookTimers.Timer>> = cookTimers.timers
    fun timerKey(step: Int): String = com.fitpal.app.ml.CookTimers.keyFor(id, step)
    fun startTimer(step: Int, label: String, minutes: Int) = cookTimers.start(timerKey(step), label, minutes, id)
    fun pauseTimer(step: Int) = cookTimers.pause(timerKey(step))
    fun resetTimer(step: Int) = cookTimers.reset(timerKey(step))

    private val _entity = MutableStateFlow<PlannedMealEntity?>(null)
    val entity: StateFlow<PlannedMealEntity?> = _entity
    private val _recipe = MutableStateFlow<PlannedRecipe?>(null)
    val recipe: StateFlow<PlannedRecipe?> = _recipe

    val searchQuery = MutableStateFlow("")
    private val _results = MutableStateFlow<List<UsdaFoodEntity>>(emptyList())
    val results: StateFlow<List<UsdaFoodEntity>> = _results
    private val _aiAdding = MutableStateFlow(false)
    val aiAdding: StateFlow<Boolean> = _aiAdding
    private val _logged = MutableStateFlow(false)
    val logged: StateFlow<Boolean> = _logged
    private val _saving = MutableStateFlow(false)
    val saving: StateFlow<Boolean> = _saving
    private var searchJob: Job? = null

    val targets: StateFlow<DailyTargets?> = combine(weights.getLatest(), settings.userProfile) { w, profile ->
        w?.let { BmrCalculator.dailyTargets(profile, it.weightKg, settings.dailyCalorieGoal.value, settings.macroSelection.value) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _leftToday = MutableStateFlow<Int?>(null)
    /** Kcal left today (Home ring's maths) — for "fits your day". */
    val leftToday: StateFlow<Int?> = _leftToday

    init {
        viewModelScope.launch {
            val e = planner.get(id) ?: return@launch
            _entity.value = e
            _recipe.value = MealJson.decodeRecipe(e.recipeJson)
            val kg = weights.getLatest().first()?.weightKg
            if (kg != null) {
                val t = BmrCalculator.dailyTargets(settings.userProfile.value, kg, settings.dailyCalorieGoal.value, settings.macroSelection.value)
                val iso = LocalDate.now().toString()
                val activity = steps.getCaloriesBurned(iso).first() + exercise.getTotalBurnedForDate(iso).first()
                _leftToday.value = (t.calories + activity - meals.getDailyNutrition(iso).first().calories).roundToInt()
            }
        }
    }

    val source: AiSource? get() = _entity.value?.let { AiSource.fromName(it.aiSource, it.aiModel) }

    /** The day it logs to ([RecipeLogger.dateFor]). */
    val logDate: LocalDate get() = _entity.value?.let { logger.dateFor(it) } ?: LocalDate.now()

    // ---- Edits (saved straight away; the allergen check follows) ----

    private fun edit(change: (List<RecipeIngredient>) -> List<RecipeIngredient>) {
        val r = _recipe.value ?: return
        val ingredients = change(r.ingredients)
        val next = r.copy(
            ingredients = ingredients,
            allergens = Allergens.found(ingredients.map { it.ingredient.name }, settings.foodProfile.value.allAllergies)
        )
        save(next)
    }

    private val writing = kotlinx.coroutines.sync.Mutex()

    private fun save(next: PlannedRecipe) {
        _recipe.value = next
        // One write at a time, always the newest version.
        viewModelScope.launch { writing.withLock { _recipe.value?.let { planner.updateRecipe(id, it) } } }
    }

    fun setGrams(index: Int, grams: Float) = edit { list -> list.mapIndexed { i, ri -> if (i == index) ri.copy(ingredient = ri.ingredient.withGrams(grams)) else ri } }
    fun remove(index: Int) {
        val gone = _recipe.value?.ingredients?.getOrNull(index) ?: return
        edit { list -> list.filterIndexed { i, _ -> i != index } }
        // The steps still mention it, so they mark it (one the user added was never in them).
        if (!gone.added) _recipe.value?.let { save(it.copy(removed = (it.removed + gone.ingredient.name).distinct())) }
    }

    private fun added(list: List<Ingredient>) {
        edit { it + list.map { ing -> RecipeIngredient(ing, have = true, added = true) } }
        // Putting back something you took out: the steps know it again.
        _recipe.value?.let { r ->
            val back = r.removed.filter { n -> list.any { it.name.equals(n, ignoreCase = true) } }
            if (back.isNotEmpty()) save(r.copy(removed = r.removed - back.toSet(), ingredients = r.ingredients.map { if (it.added && it.ingredient.name in back) it.copy(added = false) else it }))
        }
    }

    fun onSearch(query: String) {
        searchQuery.value = query
        searchJob?.cancel()
        if (query.isBlank()) { _results.value = emptyList(); return }
        searchJob = viewModelScope.launch {
            delay(250)
            _results.value = nutrition.searchFoodsOnline(query, limit = 30)
        }
    }

    fun clearSearch() { searchQuery.value = ""; _results.value = emptyList() }

    fun addFromDatabase(food: UsdaFoodEntity) {
        val ingredient = Ingredient(
            name = food.description,
            grams = food.commonServingGrams ?: 100f,
            caloriesPer100g = food.caloriesPer100g,
            proteinPer100g = food.proteinPer100g,
            fatPer100g = food.fatPer100g,
            carbsPer100g = food.carbsPer100g,
            fiberPer100g = food.fiberPer100g,
            sourceFoodId = food.fdcId,
            isDrink = com.fitpal.app.domain.Drinks.isDrink(food.description, food.foodCategory)
        )
        added(listOf(ingredient))
        clearSearch()
    }

    fun addWithAi(text: String) {
        if (text.isBlank()) return
        viewModelScope.launch {
            _aiAdding.value = true
            added(runCatching { pipeline.describeMeal(text).flatMap { it.ingredients } }.getOrDefault(emptyList()))
            _aiAdding.value = false
            clearSearch()
        }
    }

    // ---- Portions, cooking mode, the photo and "How was it?" (spec 22) ----

    /** Cook for [n] portions: the list, the steps and the shopping list follow. */
    fun setServings(n: Int) {
        val r = _recipe.value ?: return
        save(r.copy(servings = n.coerceIn(1, 12)))
    }

    private val _ticked = MutableStateFlow<Set<String>>(emptySet())
    /** Ingredients ticked off while cooking ("step|name"); gone when you leave the recipe. */
    val ticked: StateFlow<Set<String>> = _ticked
    fun tick(key: String) { _ticked.value = _ticked.value.let { if (key in it) it - key else it + key } }

    private val _rewriting = MutableStateFlow(false)
    val rewriting: StateFlow<Boolean> = _rewriting
    private val _message = MutableStateFlow<String?>(null)
    /** One line for the user (a rewrite or a photo that didn't work). */
    val message: StateFlow<String?> = _message
    fun clearMessage() { _message.value = null }

    /** The steps written again for the ingredients as they are now. */
    fun rewriteSteps() {
        val r = _recipe.value ?: return
        if (_rewriting.value) return
        viewModelScope.launch {
            _rewriting.value = true
            val prompt = FoodPrompts.rewriteSteps(
                r.name,
                r.ingredients.map { "${it.ingredient.name} ${it.ingredient.grams.roundToInt()} ${if (it.ingredient.isDrink) "ml" else "g"}" },
                r.steps.map { RecipeAmounts.plain(it.text, r.copy(servings = 1)) },
                r.ingredients.filter { it.added }.map { it.ingredient.name }, r.removed
            )
            val steps = try {
                FoodJsonParser.parseSteps(
                    if (pipeline.canUseOnline()) pipeline.planOnline(prompt, onModel = { }) { } else pipeline.planLocal(prompt)
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            val now = _recipe.value ?: r
            when {
                steps.isEmpty() -> _message.value = "Couldn't rewrite the steps. Your recipe is unchanged."
                now.ingredients != r.ingredients -> _message.value = "The ingredients changed meanwhile. Try the rewrite again."
                else -> {
                    // Timers belong to the old steps.
                    r.steps.indices.forEach { resetTimer(it) }
                    save(
                        RecipeAmounts.bind(
                            now.copy(
                                steps = steps, removed = emptyList(), bound = false,
                                ingredients = now.ingredients.map { it.copy(baseGrams = it.ingredient.grams, added = false) }
                            )
                        )
                    )
                }
            }
            _rewriting.value = false
        }
    }

    fun setPhoto(uri: android.net.Uri) {
        viewModelScope.launch {
            if (logger.setPhoto(id, uri)) _entity.value = planner.get(id) else _message.value = "Couldn't open that photo."
        }
    }
    fun removePhoto() { viewModelScope.launch { planner.setPhoto(id, null); _entity.value = planner.get(id) } }
    fun rate(rating: String?) { viewModelScope.launch { planner.rate(id, rating); _entity.value = planner.get(id) } }

    /** Log the [ate] portions you had, as one meal linked back to the recipe. */
    fun log(ate: Float, decision: LogDecision) {
        if (_saving.value) return
        viewModelScope.launch {
            _saving.value = true
            val done = writing.withLock { logger.log(id, ate, decision) } != null
            _entity.value = planner.get(id)
            _saving.value = false
            if (done) _logged.value = true
        }
    }

    /** The food as it would be logged — for the fasting check's intake. */
    fun asFood(ate: Float): DetectedFood? = _recipe.value?.let { logger.asFood(it, ate) }
}
