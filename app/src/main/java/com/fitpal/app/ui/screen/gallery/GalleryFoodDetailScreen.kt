package com.fitpal.app.ui.screen.gallery

import com.fitpal.app.ui.component.FloatingBottomBox
import com.fitpal.app.ui.component.LogBar
import com.fitpal.app.ui.component.MealDetailsSheet
import com.fitpal.app.ui.component.MealTimeLine
import com.fitpal.app.ui.component.MealTypePills
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.fitpal.app.domain.HealthScorer
import com.fitpal.app.domain.model.DetectedFood
import com.fitpal.app.domain.model.Ingredient
import com.fitpal.app.domain.model.Micronutrients
import com.fitpal.app.ui.component.AddIngredientDialog
import com.fitpal.app.ui.component.AiInsightsArea
import com.fitpal.app.ui.component.AiSourceBadge
import com.fitpal.app.ui.component.BackdropTheme
import com.fitpal.app.ui.component.DatePickerDialog
import com.fitpal.app.ui.component.GlassTopBar
import com.fitpal.app.ui.component.GradientBackdrop
import com.fitpal.app.ui.component.IngredientsCard
import com.fitpal.app.ui.component.MacroBar
import com.fitpal.app.ui.component.MealInsightsSection
import com.fitpal.app.ui.component.MealTypeSelector
import com.fitpal.app.ui.component.MicronutrientBars
import com.fitpal.app.ui.component.MicronutrientCard
import com.fitpal.app.ui.component.logDateLabel
import com.fitpal.app.ui.component.rememberFastingGuard
import com.fitpal.app.ui.theme.CalorieColor
import com.fitpal.app.ui.theme.Cream
import com.fitpal.app.ui.theme.CreamMuted
import com.fitpal.app.ui.theme.GoldLight
import com.fitpal.app.ui.theme.glass
import com.fitpal.app.ui.theme.glassSoft

@Composable
fun GalleryFoodDetailScreen(
    onBack: () -> Unit,
    onLogged: () -> Unit,
    viewModel: GalleryFoodDetailViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val mealType by viewModel.mealType.collectAsStateWithLifecycle()
    val logDate by viewModel.logDate.collectAsStateWithLifecycle()
    val fastingGuard = rememberFastingGuard()
    var showDatePicker by remember { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(false) }
    val eatenAt by viewModel.eatenAt.collectAsStateWithLifecycle()
    val tags by viewModel.tags.collectAsStateWithLifecycle()
    var showAddDialog by remember { mutableStateOf(false) }
    var replacingIndex by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(state.logged) { if (state.logged) onLogged() }
    LaunchedEffect(state.deleted) { if (state.deleted) onBack() }

    if (showDatePicker) {
        DatePickerDialog(
            initialDate = logDate,
            title = "Log to which day?",
            confirmLabel = "Log here",
            onConfirm = { date -> showDatePicker = false; viewModel.setLogDate(date) },
            onDismiss = { showDatePicker = false }
        )
    }

    if (showDetails) {
        MealDetailsSheet(
            logDate = logDate, onPickDay = { showDatePicker = true },
            eatenAt = eatenAt, onPickTime = viewModel::pickEatenTime,
            tags = tags, onToggleTag = viewModel::toggleTag,
            onDismiss = { showDetails = false }
        )
    }

    if (showAddDialog) {
        var aiStarted by remember { mutableStateOf(false) }
        LaunchedEffect(state.isAiAddingIngredient) {
            if (state.isAiAddingIngredient) aiStarted = true
            else if (aiStarted) { aiStarted = false; showAddDialog = false }
        }
        AddIngredientDialog(
            query = state.searchQuery,
            results = state.searchResults,
            isDrink = state.food?.isDrink == true,
            aiLoading = state.isAiAddingIngredient,
            onQueryChange = viewModel::onSearchQueryChange,
            onPick = { food -> viewModel.addIngredient(food); showAddDialog = false },
            onAiAdd = { text -> viewModel.addIngredientWithAi(text) },
            onDismiss = { viewModel.clearSearch(); showAddDialog = false }
        )
    }

    replacingIndex?.let { idx ->
        var aiStarted by remember { mutableStateOf(false) }
        LaunchedEffect(state.isAiAddingIngredient) {
            if (state.isAiAddingIngredient) aiStarted = true
            else if (aiStarted) { aiStarted = false; replacingIndex = null }
        }
        AddIngredientDialog(
            query = state.searchQuery,
            results = state.searchResults,
            isDrink = state.food?.isDrink == true,
            aiLoading = state.isAiAddingIngredient,
            onQueryChange = viewModel::onSearchQueryChange,
            onPick = { food -> viewModel.replaceIngredient(idx, food); replacingIndex = null },
            onAiAdd = { text -> viewModel.replaceIngredientWithAi(idx, text) },
            onDismiss = { viewModel.clearSearch(); replacingIndex = null },
            title = "Replace ingredient",
            aiVerb = "Use"
        )
    }

    GradientBackdrop(theme = BackdropTheme.TODAY) {
        Column(modifier = Modifier.fillMaxSize()) {
            GlassTopBar(
                title = "Saved food",
                onBack = onBack,
                actions = {
                    if (state.food != null) {
                        Box(
                            modifier = Modifier.size(40.dp).glass(CircleShape).clickable { viewModel.delete() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Cream, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            )

            // The meal page's bottom: the pills and the Log bar float over the food (spec 23).
            FloatingBottomBox(Modifier.weight(1f).fillMaxWidth(), content = { fade, bottomPad ->
            Box(Modifier.fillMaxSize()) {
                val food = state.food
                if (state.isLoading) {
                    Box(Modifier.fillMaxSize(), Alignment.Center) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                } else if (food == null) {
                    Box(Modifier.fillMaxSize(), Alignment.Center) {
                        Text("This saved food is no longer available.", color = CreamMuted)
                    }
                } else {
                    val micros = food.totalMicros
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().then(fade),
                        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = bottomPad),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        if (!state.photoPath.isNullOrBlank()) {
                            item {
                                // The ↖↘ icon opens the whole photo, uncropped; the photo itself doesn't
                                // react to a tap (the 4 Nov review, #5).
                                var viewing by remember { mutableStateOf(false) }
                                Box(Modifier.fillMaxWidth().height(210.dp).clip(RoundedCornerShape(20.dp))) {
                                    AsyncImage(
                                        model = state.photoPath, contentDescription = state.name,
                                        modifier = Modifier.fillMaxWidth().height(210.dp),
                                        contentScale = ContentScale.Crop
                                    )
                                    com.fitpal.app.ui.component.PhotoOpenButton(
                                        onClick = { viewing = true }, modifier = Modifier.align(Alignment.TopStart)
                                    )
                                }
                                if (viewing) com.fitpal.app.ui.component.PhotoViewer(state.photoPath) { viewing = false }
                            }
                        }
                        item { MealTimeLine(logDate, eatenAt, tags, onClick = { showDetails = true }) }
                        item {
                            Column(modifier = Modifier.fillMaxWidth().glass().padding(18.dp)) {
                                Text(state.name, style = MaterialTheme.typography.headlineSmall, color = Cream)
                                Spacer(Modifier.height(4.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    Text("${food.totalGrams.toInt()} ${if (food.isDrink) "ml" else "g"}", style = MaterialTheme.typography.bodyLarge, color = CreamMuted)
                                    Text("${food.totalCalories.toInt()} kcal", style = MaterialTheme.typography.bodyLarge, color = CalorieColor)
                                }
                                Spacer(Modifier.height(12.dp))
                                MacroBar(protein = food.totalProtein, fat = food.totalFat, carbs = food.totalCarbs, fiber = food.totalFiber)
                                if (food.isDrink && food.totalWaterMl > 0) {
                                    Spacer(Modifier.height(10.dp))
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Water content", style = MaterialTheme.typography.bodyMedium, color = CreamMuted)
                                        Text("${food.totalWaterMl.toInt()} ml", style = MaterialTheme.typography.bodyMedium, color = Cream)
                                    }
                                }
                                state.aiSource?.let {
                                    Spacer(Modifier.height(10.dp))
                                    AiSourceBadge(it)
                                }
                            }
                        }
                        item {
                            IngredientsCard(
                                ingredients = state.ingredients,
                                isDrink = food.isDrink,
                                onGramsChanged = viewModel::updateIngredientGrams,
                                onRemove = viewModel::removeIngredient,
                                onReplace = { index -> viewModel.clearSearch(); replacingIndex = index },
                                onAdd = { showAddDialog = true }
                            )
                        }
                        if (!micros.isEmpty) {
                            item { MicronutrientCard(micros) }
                        }
                        item {
                            AiInsightsArea(
                                isLoadingAi = state.isLoadingAi,
                                insights = state.insights,
                                insightsSource = state.insightsSource,
                                modelReady = state.modelReady,
                                breakdown = breakdownFor(food),
                                onGenerate = viewModel::generateAiInsights,
                                onRegenerate = viewModel::regenerateInsights,
                                subject = "food"
                            )
                        }
                    }
                }
            }
            }) {
                state.food?.let { food ->
                    MealTypePills(mealType, viewModel::setMealType, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
                    LogBar(
                        totalKcal = food.totalCalories.toInt(), status = null, actionLabel = "Log food", actionEnabled = !state.logged,
                        onAction = {
                            fastingGuard.attempt(
                                isForToday = logDate == java.time.LocalDate.now(), eatenAt = eatenAt.time,
                                intake = com.fitpal.app.domain.model.FastingIntake.ofFoods(listOf(food))
                            ) { d -> viewModel.logIt(d) }
                        }
                    )
                }
            }
        }
    }
}

private fun breakdownFor(food: DetectedFood): List<HealthScorer.Dimension> =
    HealthScorer.breakdown(
        calories = food.totalCalories,
        protein = food.totalProtein,
        fat = food.totalFat,
        carbs = food.totalCarbs,
        fiber = food.totalFiber,
        grams = food.totalGrams,
        isDrink = food.isDrink,
        micros = food.totalMicros
    )
