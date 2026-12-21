package com.fitpal.app.ui.screen.coach

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.fitpal.app.data.local.MealJson
import com.fitpal.app.data.local.dao.CookedRecipe
import com.fitpal.app.data.local.entity.PlannedMealEntity
import com.fitpal.app.data.repository.PlannerRepository
import com.fitpal.app.data.repository.RecipeLogger
import com.fitpal.app.domain.model.FastingIntake
import com.fitpal.app.domain.model.LogDecision
import com.fitpal.app.domain.model.MealTypes
import com.fitpal.app.ui.component.BackdropTheme
import com.fitpal.app.ui.component.GlassTopBar
import com.fitpal.app.ui.component.GoldButton
import com.fitpal.app.ui.component.GoldPill
import com.fitpal.app.ui.component.GradientBackdrop
import com.fitpal.app.ui.component.KitchenIcon
import com.fitpal.app.ui.component.SetupPill
import com.fitpal.app.ui.component.TrackerSheet
import com.fitpal.app.ui.component.logDateLabel
import com.fitpal.app.ui.component.rememberFastingGuard
import com.fitpal.app.ui.theme.Cream
import com.fitpal.app.ui.theme.CreamFaint
import com.fitpal.app.ui.theme.CreamMuted
import com.fitpal.app.ui.theme.GoldLight
import com.fitpal.app.ui.theme.glass
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlin.math.roundToInt

/** My recipes and My plans (spec 22): what "What should I cook?" keeps, and the collection's Recipes tab. */
@HiltViewModel
class MyRecipesViewModel @Inject constructor(planner: PlannerRepository, private val logger: RecipeLogger) : ViewModel() {
    private fun <T> kotlinx.coroutines.flow.Flow<T>.state(first: T): StateFlow<T> = stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), first)

    /** Null while loading, so an empty list isn't announced too early. */
    val cooked: StateFlow<List<CookedRecipe>?> = planner.cooked().state(null as List<CookedRecipe>?)
    val saved: StateFlow<List<PlannedMealEntity>> = planner.saved().state(emptyList())
    val upcoming: StateFlow<List<PlannedMealEntity>> = planner.upcoming().state(emptyList())
    val lastPlan: StateFlow<String?> = planner.latestOpenRequest().state(null)

    fun intake(m: PlannedMealEntity, ate: Float): FastingIntake? =
        MealJson.decodeRecipe(m.recipeJson)?.let { FastingIntake.ofFoods(listOf(logger.asFood(it, ate))) }

    fun logAgain(id: Long, ate: Float, date: LocalDate, decision: LogDecision, onDone: (Boolean) -> Unit) {
        viewModelScope.launch { onDone(logger.log(id, ate, decision, date) != null) }
    }
}

/** Every recipe you've cooked, one card each; used by My recipes and by My collection → Recipes. */
internal fun LazyListScope.cookedRecipes(list: List<CookedRecipe>, onOpen: (Long) -> Unit, onCook: (Long) -> Unit, onLogAgain: (CookedRecipe) -> Unit) {
    if (list.isEmpty()) item(key = "cooked_empty") {
        Text("Recipes you cook and log will collect here.", style = MaterialTheme.typography.bodyMedium, color = CreamMuted, modifier = Modifier.padding(vertical = 8.dp))
    }
    items(list, key = { "cooked_${it.meal.id}" }) { c -> CookedCard(c, { onOpen(c.meal.id) }, { onCook(c.meal.id) }, { onLogAgain(c) }) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CookedCard(c: CookedRecipe, onOpen: () -> Unit, onCook: () -> Unit, onLogAgain: () -> Unit) {
    val last = Instant.ofEpochMilli(c.lastCooked).atZone(ZoneId.systemDefault()).toLocalDate()
    Column(Modifier.fillMaxWidth().glass().clickable(onClick = onOpen).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RecipePicture(c.meal)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(c.meal.name, style = MaterialTheme.typography.titleMedium, color = Cream, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "${c.meal.kcalPerServing.roundToInt()} kcal · " + when (c.times) { 1 -> "cooked once"; 2 -> "cooked twice"; else -> "cooked ${c.times} times" } + " · ${logDateLabel(last)}",
                    style = MaterialTheme.typography.bodySmall, color = CreamMuted
                )
                RATINGS.firstOrNull { it.first == c.meal.rating }?.let { Text(it.second, style = MaterialTheme.typography.labelMedium, color = GoldLight) }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            GoldPill("Cook again", onCook)
            SetupPill("Log again", selected = false, onClick = onLogAgain)
        }
    }
}

/** The user's photo, or the dish's drawn icon. */
@Composable
internal fun RecipePicture(m: PlannedMealEntity) {
    val photo = m.photoPath?.let { File(it) }?.takeIf { it.exists() }
    if (photo != null) AsyncImage(model = photo, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(60.dp).clip(RoundedCornerShape(16.dp)))
    else KitchenIcon(m.name, size = 52.dp)
}

/** "Log again": how much you had, then the normal log with its fasting check. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LogAgainSheet(c: CookedRecipe, date: LocalDate, viewModel: MyRecipesViewModel, onDismiss: () -> Unit, onLogged: () -> Unit) {
    var ate by remember { mutableFloatStateOf(1f) }
    var busy by remember { mutableStateOf(false) }
    val guard = rememberFastingGuard()
    val context = LocalContext.current
    TrackerSheet(title = "How much did you eat?", onDismiss = onDismiss) {
        Text(c.meal.name, style = MaterialTheme.typography.bodyLarge, color = CreamMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ATE.forEach { (v, label) -> SetupPill(label + if (v <= 1f) " portion" else " portions", selected = v == ate) { ate = v } }
        }
        GoldButton(
            "Log ${(c.meal.kcalPerServing * ate).roundToInt()} kcal", enabled = !busy, modifier = Modifier.fillMaxWidth(),
            onClick = {
                val intake = viewModel.intake(c.meal, ate) ?: return@GoldButton
                guard.attempt(isForToday = date == LocalDate.now(), intake = intake) { d ->
                    busy = true
                    viewModel.logAgain(c.meal.id, ate, date, d) { ok ->
                        busy = false
                        android.widget.Toast.makeText(context, if (ok) "${c.meal.name} logged" else "Couldn't log it", android.widget.Toast.LENGTH_SHORT).show()
                        onDismiss()
                        if (ok) onLogged()
                    }
                }
            }
        )
    }
}

@Composable
private fun Heading(text: String) { Text(text, style = MaterialTheme.typography.titleMedium, color = Cream, modifier = Modifier.padding(top = 8.dp)) }

@Composable
private fun RecipeRow(m: PlannedMealEntity, subtitle: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().glass().clickable(onClick = onClick).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        RecipePicture(m)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(m.name, style = MaterialTheme.typography.titleSmall, color = Cream, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = CreamMuted)
        }
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = CreamFaint)
    }
}

/** My recipes: cooked, then the ideas you saved. */
@Composable
fun MyRecipesScreen(onBack: () -> Unit, onOpen: (id: Long, cook: Boolean) -> Unit, onOpenIdeas: () -> Unit, viewModel: MyRecipesViewModel = hiltViewModel()) {
    val cooked by viewModel.cooked.collectAsStateWithLifecycle()
    val saved by viewModel.saved.collectAsStateWithLifecycle()
    var again by remember { mutableStateOf<CookedRecipe?>(null) }
    GradientBackdrop(theme = BackdropTheme.TRENDS) {
        Column(Modifier.fillMaxSize()) {
            GlassTopBar(title = "My recipes", onBack = onBack)
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { Heading("Recipes you've cooked") }
                cooked?.let { list -> cookedRecipes(list, { onOpen(it, false) }, { onOpen(it, true) }) { again = it } }
                item { Heading("Saved ideas") }
                if (saved.isEmpty()) item { Text("Save an idea from a plan with ⋯, then Save idea.", style = MaterialTheme.typography.bodyMedium, color = CreamMuted) }
                items(saved, key = { "saved_${it.id}" }) { m -> RecipeRow(m, "${m.kcalPerServing.roundToInt()} kcal · ${m.proteinPerServing.roundToInt()} g protein") { onOpen(m.id, false) } }
                if (saved.isNotEmpty()) item { SetupPill("Schedule or remove ideas", selected = false, onClick = onOpenIdeas) }
            }
        }
    }
    again?.let { LogAgainSheet(it, LocalDate.now(), viewModel, onDismiss = { again = null }, onLogged = {}) }
}

/** My plans: what's coming up, and the last plan with its shopping list. */
@Composable
fun MyPlansScreen(onBack: () -> Unit, onOpen: (Long) -> Unit, onOpenPlan: (String) -> Unit, viewModel: MyRecipesViewModel = hiltViewModel()) {
    val upcoming by viewModel.upcoming.collectAsStateWithLifecycle()
    val last by viewModel.lastPlan.collectAsStateWithLifecycle()
    GradientBackdrop(theme = BackdropTheme.TRENDS) {
        Column(Modifier.fillMaxSize()) {
            GlassTopBar(title = "My plans", onBack = onBack)
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { Heading("Coming up") }
                if (upcoming.isEmpty()) item { Text("Nothing scheduled. Schedule a recipe and it shows here and on Home.", style = MaterialTheme.typography.bodyMedium, color = CreamMuted) }
                items(upcoming, key = { it.id }) { m ->
                    val day = m.date?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                    val word = when (day) { null -> ""; LocalDate.now() -> "Today"; LocalDate.now().plusDays(1) -> "Tomorrow"; else -> logDateLabel(day) }
                    RecipeRow(m, "$word · ${MealTypes.label(m.mealType ?: MealTypes.DINNER).lowercase()} · ${m.kcalPerServing.roundToInt()} kcal") { onOpen(m.id) }
                }
                item { Heading("Last plan") }
                item {
                    val id = last
                    if (id == null) Text("No open plan.", style = MaterialTheme.typography.bodyMedium, color = CreamMuted)
                    else Row(Modifier.fillMaxWidth().glass().clickable { onOpenPlan(id) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Your last plan", style = MaterialTheme.typography.titleSmall, color = Cream)
                            Text("Recipes you haven't scheduled yet, and the shopping list", style = MaterialTheme.typography.bodySmall, color = CreamMuted)
                        }
                        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = CreamFaint)
                    }
                }
            }
        }
    }
}
