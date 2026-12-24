package com.fitpal.app.ui.screen.land

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitpal.app.data.repository.LandRepository
import com.fitpal.app.widget.WidgetUpdater
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import com.fitpal.app.game.DayFacts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import javax.inject.Inject

/** Holds FitLand's page for as long as the activity lives, and lets go of it when the phone needs the memory. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LandViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    lands: LandRepository,
    meals: com.fitpal.app.data.repository.MealRepository,
    private val widgets: WidgetUpdater
) : ViewModel() {
    /** A tile is waiting (or the very first visit is): a small dot on Home's streak button, gone once it's placed. */
    val waiting: StateFlow<Boolean> = today().flatMapLatest { day ->
        val yesterday = day.minusDays(1).toString()
        combine(lands.observe(), meals.getDailyNutritionRange(yesterday, yesterday)) { land, rows ->
            LandRepository.glance(land, day, rows.sumOf { it.calories.toDouble() } >= DayFacts.LOGGED_MIN_KCAL)?.waiting ?: true
        }
    }.distinctUntilChanged().flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val web = LandWeb(context, viewModelScope, lands) { viewModelScope.launch { runCatching { widgets.updateAll() } } }

    private val memory = object : ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) { if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) web.trim() }
        override fun onConfigurationChanged(newConfig: Configuration) {}
        @Deprecated("Deprecated in Java") override fun onLowMemory() = web.trim()
    }

    /** Today, again just after every midnight. */
    private fun today() = flow {
        while (true) {
            emit(LocalDate.now())
            val now = LocalDateTime.now()
            delay(Duration.between(now, now.toLocalDate().plusDays(1).atStartOfDay().plusSeconds(2)).toMillis().coerceAtLeast(1_000L))
        }
    }

    init { context.registerComponentCallbacks(memory) }

    override fun onCleared() { context.unregisterComponentCallbacks(memory); web.release() }
}
