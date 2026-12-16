package com.fitpal.app.ui.screen.caffeine

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitpal.app.data.repository.MealRepository
import com.fitpal.app.data.repository.SettingsRepository
import com.fitpal.app.domain.CaffeineSettings
import com.fitpal.app.ui.navigation.Screen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject

/** The Caffeine page for one day (docs/redesign/04-caffeine-page.md). */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CaffeineViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val mealRepository: MealRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val dateIso: String = savedStateHandle.get<String>(Screen.Caffeine.ARG_DATE) ?: LocalDate.now().toString()
    val date: LocalDate = runCatching { LocalDate.parse(dateIso) }.getOrDefault(LocalDate.now())
    val isToday: Boolean get() = date == LocalDate.now()

    val settings: StateFlow<CaffeineSettings> = settingsRepository.caffeineSettings

    /** The day's tracker, or null while the tracker is off. */
    val day: StateFlow<CaffeineDay?> = settingsRepository.caffeineSettings
        .flatMapLatest { s -> if (!s.enabled) flowOf(null) else caffeineDayFlow(mealRepository, s, date) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val weekStart: LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val week: StateFlow<List<Float?>> = caffeineWeekFlow(mealRepository, weekStart)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), List(7) { null })

    /** The Profile bedtime (11:00 PM until set) — what the verdict is judged against. */
    val bedMinutes: StateFlow<Int> = settingsRepository.bedMinutes

    /** Today | Week, remembered like the other tracker charts. */
    val chartView: StateFlow<Int> = settingsRepository.analyticsViews
        .map { it[CHART_VIEW_KEY] ?: 0 }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), settingsRepository.analyticsViews.value[CHART_VIEW_KEY] ?: 0)

    fun setChartView(index: Int) = settingsRepository.setAnalyticsView(CHART_VIEW_KEY, index)

    /** Your drinks (Settings → Caffeine), least caffeine first. */
    val drinks: StateFlow<List<com.fitpal.app.domain.CaffeinePreset>> = settingsRepository.caffeineDrinks

    /** The starred drinks (labels) — the planner card shows them, topped up to three. */
    val quickDrinks: StateFlow<List<String>> = settingsRepository.caffeineQuickDrinks

    /**
     * Star / unstar a drink for the planner card. False when it can't be starred because three
     * already are (the sheet says so); unstarring always works.
     */
    fun toggleQuickDrink(label: String): Boolean {
        val current = quickDrinks.value.filter { q -> drinks.value.any { it.label.equals(q, ignoreCase = true) } }
        val on = current.any { it.equals(label, ignoreCase = true) }
        if (!on && current.size >= com.fitpal.app.domain.Caffeine.QUICK_DRINK_COUNT) return false
        settingsRepository.setCaffeineQuickDrinks(if (on) current.filterNot { it.equals(label, ignoreCase = true) } else current + label)
        return true
    }

    /** "Planning another one?" open or folded — remembered, so a fold stays until it's opened again. */
    val plannerOpen: StateFlow<Boolean> = settingsRepository.caffeinePlannerOpen

    fun setPlannerOpen(open: Boolean) = settingsRepository.setCaffeinePlannerOpen(open)

    /**
     * "Log it" in the planner (spec 20 §2): logs [drink] today at [atMinute] (now when null) — a later time today
     * is logged at that time, the user's pick — with the meal type for that time of day, as one item.
     * Returns the new meal log's id (for Undo).
     */
    suspend fun logDrink(
        drink: com.fitpal.app.domain.CaffeinePreset,
        atMinute: Int?,
        decision: com.fitpal.app.domain.model.LogDecision
    ): Long {
        val minute = atMinute ?: java.time.LocalTime.now().let { it.hour * 60 + it.minute }
        val time = java.time.LocalTime.of(minute / 60, minute % 60)
        val mealType = settingsRepository.mealWindows.value.mealTypeForMinutes(minute)
        val food = drinkAsFood(drink)
        val meta = com.fitpal.app.data.repository.mealLogMeta(
            LocalDate.now(),
            com.fitpal.app.domain.model.EatenAt(time = time, source = com.fitpal.app.domain.model.TimeSource.MANUAL),
            decision
        )
        return mealRepository.logMeal(listOf(food), mealType, meta = meta)
    }

    /** The drink editor opened from Log it: saves [drink] in place of [oldLabel] in Your drinks. */
    fun saveDrink(oldLabel: String, drink: com.fitpal.app.domain.CaffeinePreset) {
        settingsRepository.setCaffeineDrinks(
            drinks.value.filterNot { it.label.equals(oldLabel, ignoreCase = true) || it.label.equals(drink.label, ignoreCase = true) } + drink
        )
    }

    fun undoLog(mealLogId: Long) {
        viewModelScope.launch { mealRepository.deleteMeal(mealLogId) }
    }

    private companion object {
        const val CHART_VIEW_KEY = "tracker:caffeine"
    }
}

/**
 * A drink from Your drinks as one loggable dish of one ingredient (per 100 g/ml). A drink without a size (a pill)
 * is one 1 g item and isn't a drink. Water ≈ 90 % of the volume, so it counts toward the day's water.
 */
internal fun drinkAsFood(d: com.fitpal.app.domain.CaffeinePreset): com.fitpal.app.domain.model.DetectedFood {
    val isDrink = d.ml != null
    val grams = (d.ml ?: 1).toFloat()
    val per = 100f / grams
    val ingredient = com.fitpal.app.domain.model.Ingredient(
        name = d.label,
        grams = grams,
        caloriesPer100g = (d.kcal ?: 0f) * per,
        proteinPer100g = (d.proteinG ?: 0f) * per,
        fatPer100g = (d.fatG ?: 0f) * per,
        carbsPer100g = (d.carbsG ?: 0f) * per,
        waterMlPer100g = if (isDrink) 90f else 0f,
        isDrink = isDrink,
        caffeineMgPer100g = d.mg * per
    )
    return com.fitpal.app.domain.model.DetectedFood(
        label = d.label,
        confidence = 1f,
        boundingBox = android.graphics.RectF(),
        estimatedGrams = grams,
        ingredients = listOf(ingredient),
        isDrink = isDrink
    )
}
