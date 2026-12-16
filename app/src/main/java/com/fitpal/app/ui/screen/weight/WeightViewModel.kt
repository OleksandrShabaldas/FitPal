package com.fitpal.app.ui.screen.weight

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitpal.app.data.local.entity.WeightEntryEntity
import com.fitpal.app.data.repository.SettingsRepository
import com.fitpal.app.data.repository.WeightRepository
import com.fitpal.app.domain.model.FitnessGoal
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

/** The Weight page (docs/redesign/09-fasting-weight-limits-pages.md). */
@HiltViewModel
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class WeightViewModel @Inject constructor(
    private val weightRepository: WeightRepository,
    private val settingsRepository: SettingsRepository,
    private val mealRepository: com.fitpal.app.data.repository.MealRepository,
    private val stepRepository: com.fitpal.app.data.repository.StepRepository,
    private val exerciseRepository: com.fitpal.app.data.repository.ExerciseRepository,
    private val healthConnect: com.fitpal.app.health.HealthConnectManager
) : ViewModel() {

    /** Every weigh-in, oldest first. */
    val weights: StateFlow<List<WeightEntryEntity>> = weightRepository.getAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val goal: StateFlow<FitnessGoal> = settingsRepository.userProfile
        .map { it.fitnessGoal }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), FitnessGoal.MAINTAIN)

    /** 30 days | All on the trend, remembered like the other tracker charts. */
    val trendView: StateFlow<Int> = settingsRepository.analyticsViews
        .map { it[TREND_VIEW_KEY] ?: 0 }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), settingsRepository.analyticsViews.value[TREND_VIEW_KEY] ?: 0)

    fun setTrendView(index: Int) = settingsRepository.setAnalyticsView(TREND_VIEW_KEY, index)

    /** Today's weigh-in (replaces one already logged today). */
    fun save(kg: Float) {
        viewModelScope.launch { weightRepository.logWeight(kg) }
    }

    fun delete(entry: WeightEntryEntity) {
        viewModelScope.launch { weightRepository.delete(entry.id) }
    }

    /** Undo a delete: the same weight back on its own day. */
    fun restore(entry: WeightEntryEntity) {
        viewModelScope.launch {
            runCatching { LocalDate.parse(entry.date) }.getOrNull()?.let { weightRepository.logWeight(entry.weightKg, it) }
        }
    }

    // ---- What's behind it (spec 20 §1) ----

    val breakdownOpen: StateFlow<Boolean> = settingsRepository.weightBreakdownOpen
    fun setBreakdownOpen(open: Boolean) = settingsRepository.setWeightBreakdownOpen(open)

    /** Everything the open breakdown draws: the period's result, a cause per segment, and the dashed fat trend. */
    data class Behind(
        val result: com.fitpal.app.domain.WeightBreakdown.Result?,
        val segments: List<com.fitpal.app.domain.WeightBreakdown.Segment>,
        val fatTrend: List<Float?>,
        /** Health Connect is there but body composition isn't allowed: offer it once (spec 20 §1). */
        val offerBodyComp: Boolean
    )

    val bodyCompPermissions: Set<String> get() = healthConnect.bodyPermissions
    fun hideBodyCompPrompt() = settingsRepository.hideBodyCompPrompt()
    private val bodyCompTick = kotlinx.coroutines.flow.MutableStateFlow(0)
    /** After the Health Connect permission screen: read again. */
    fun onBodyCompResult() { bodyCompTick.value++ }

    private val window = kotlinx.coroutines.flow.combine(trendView, weights) { view, all ->
        val today = LocalDate.now()
        val first = all.firstOrNull()?.date?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        (if (view == 1 && first != null) first else today.minusDays(29)) to today
    }.distinctUntilChanged()

    val behind: StateFlow<Behind?> = breakdownOpen.flatMapLatest { open ->
        if (!open) kotlinx.coroutines.flow.flowOf(null) else window.flatMapLatest { (from, to) ->
            // A few days before the window so the first weigh-in's water state (the 3 days before it) can be read.
            val qFrom = from.minusDays(35).toString()
            val qTo = to.toString()
            kotlinx.coroutines.flow.combine(
                mealRepository.getDailyBodyRange(qFrom, qTo),
                stepRepository.getDailySteps(qFrom, qTo),
                exerciseRepository.getDailyBurnRange(qFrom, qTo),
                weights,
                kotlinx.coroutines.flow.combine(settingsRepository.userProfile, settingsRepository.stepCalorieReductionPercent, bodyCompTick, settingsRepository.bodyCompPromptHidden) { p, t, _, h -> Triple(p, t, h) }
            ) { food, steps, burns, all, (profile, trim, promptHidden) ->
                Inputs(food, steps, burns, all, profile, trim, promptHidden)
            }.mapLatest { build(it, from, to) }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private data class Inputs(
        val food: List<com.fitpal.app.data.local.dao.DailyBodyRow>,
        val steps: List<com.fitpal.app.data.local.dao.DailyStepRow>,
        val burns: List<com.fitpal.app.data.local.dao.DailyBurnRow>,
        val weights: List<WeightEntryEntity>,
        val profile: com.fitpal.app.domain.model.UserProfile,
        val trim: Int,
        val promptHidden: Boolean
    )

    private suspend fun build(i: Inputs, from: LocalDate, to: LocalDate): Behind {
        val weighIns = i.weights.mapNotNull { w ->
            runCatching { LocalDate.parse(w.date) }.getOrNull()?.let { com.fitpal.app.domain.WeightBreakdown.WeighIn(it, w.weightKg) }
        }.sortedBy { it.date }
        fun weightOn(d: LocalDate): Float? = weighIns.lastOrNull { !it.date.isAfter(d) }?.kg ?: weighIns.firstOrNull()?.kg
        val qFrom = from.minusDays(35)
        val foodBy = i.food.associateBy { it.date }
        val stepBy = i.steps.associate { it.date to it.caloriesBurned * (100 - i.trim) / 100f }
        val exBy = i.burns.associate { it.date to it.burned }
        val strengthBy = runCatching { exerciseRepository.entriesInRange(qFrom.toString(), to.toString()) }.getOrDefault(emptyList())
            .filter { com.fitpal.app.domain.StrengthWords.isStrength(it.name, fromCalistapp = it.externalId != null) }
            .groupingBy { it.date }.eachCount()
        val days = generateSequence(qFrom) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.map { d ->
            val key = d.toString()
            val f = foodBy[key]
            val kg = weightOn(d) ?: 70f
            com.fitpal.app.domain.WeightBreakdown.Day(
                date = d,
                logged = f != null,
                eatenKcal = f?.calories ?: 0f,
                burnedKcal = com.fitpal.app.domain.BmrCalculator.restingBurn(i.profile, kg) + (stepBy[key] ?: 0f) + (exBy[key] ?: 0f),
                carbsG = f?.carbs ?: 0f,
                sodiumMg = f?.sodium ?: 0f,
                proteinG = f?.protein ?: 0f,
                strengthSessions = strengthBy[key] ?: 0
            )
        }.toList()
        val allowed = healthConnect.hasBodyPermissions()
        val lean = if (allowed) healthConnect.readLeanMass(from, to, ::weightOn).map { (d, kg) ->
            com.fitpal.app.domain.WeightBreakdown.LeanReading(d, kg)
        } else emptyList()
        val inWindow = weighIns.filter { !it.date.isBefore(from) }
        return Behind(
            result = com.fitpal.app.domain.WeightBreakdown.period(days, weighIns, lean, from, to),
            segments = com.fitpal.app.domain.WeightBreakdown.segments(days, inWindow),
            fatTrend = com.fitpal.app.domain.WeightBreakdown.fatTrend(days, weighIns, from, to),
            offerBodyComp = !allowed && !i.promptHidden && healthConnect.isAvailable()
        )
    }

    private companion object {
        const val TREND_VIEW_KEY = "tracker:weight"
    }
}
