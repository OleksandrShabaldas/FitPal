package com.fitpal.app.ui.screen.manual

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import com.fitpal.app.ui.component.kit.FpAlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitpal.app.data.local.entity.UsdaFoodEntity
import com.fitpal.app.ui.component.BackdropTheme
import com.fitpal.app.ui.component.DatePickerDialog
import com.fitpal.app.ui.component.DietaryWarningDialog
import com.fitpal.app.ui.component.FoodPortionEditor
import com.fitpal.app.ui.component.GlassTopBar
import com.fitpal.app.ui.component.GradientBackdrop
import com.fitpal.app.ui.component.rememberFastingGuard
import androidx.compose.ui.text.font.FontWeight
import com.fitpal.app.ui.theme.Cream
import com.fitpal.app.ui.component.FloatingBottomBox
import com.fitpal.app.ui.component.LogBar
import com.fitpal.app.ui.component.MealDetailsSheet
import com.fitpal.app.ui.component.MealTimeLine
import com.fitpal.app.ui.component.MealTypePills
import androidx.compose.foundation.layout.PaddingValues
import com.fitpal.app.ui.theme.CreamFaint
import com.fitpal.app.ui.theme.CreamMuted
import com.fitpal.app.ui.theme.GoldLight
import com.fitpal.app.ui.theme.glassSoft

@Composable
fun ManualEntryScreen(
    onLogged: () -> Unit,
    onBack: () -> Unit,
    viewModel: ManualEntryViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val presets by viewModel.servingPresets.collectAsStateWithLifecycle()
    val drinkPresets by viewModel.drinkPresets.collectAsStateWithLifecycle()
    val mealType by viewModel.mealType.collectAsStateWithLifecycle()
    val logDate by viewModel.logDate.collectAsStateWithLifecycle()
    val eatenAt by viewModel.eatenAt.collectAsStateWithLifecycle()
    val fastingGuard = rememberFastingGuard()
    val context = androidx.compose.ui.platform.LocalContext.current
    var showDatePicker by remember { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(false) }
    val tags by viewModel.tags.collectAsStateWithLifecycle()
    // A search result the user long-pressed and is confirming they want to hide from search.
    var foodToHide by remember { mutableStateOf<UsdaFoodEntity?>(null) }

    LaunchedEffect(state.saved) { if (state.saved) onLogged() }

    foodToHide?.let { food ->
        FpAlertDialog(
            onDismissRequest = { foodToHide = null },
            title = { Text("Hide from search?") },
            text = { Text("\"${food.description}\" won't show up in food search again. You can restore hidden foods in Settings → Data & about.") },
            confirmButton = { TextButton(onClick = { viewModel.hideFood(food); foodToHide = null }) { Text("Hide") } },
            dismissButton = { TextButton(onClick = { foodToHide = null }) { Text("Cancel") } }
        )
    }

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

    state.dietaryWarning?.let { warning ->
        DietaryWarningDialog(
            warning = warning,
            onConfirm = viewModel::confirmDietaryWarning,
            onDismiss = viewModel::dismissDietaryWarning
        )
    }

    GradientBackdrop(theme = BackdropTheme.TODAY) {
        Column(modifier = Modifier.fillMaxSize()) {
            GlassTopBar(title = "Manual entry", onBack = onBack)

            OutlinedTextField(
                value = state.query,
                onValueChange = viewModel::onQueryChange,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                placeholder = { Text("Search foods (e.g. chicken, rice)…") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true
            )

            // Searching hides the meal you've already built, so keep its running total in view
            // and offer a way back to it without adding anything.
            if (state.searchResults.isNotEmpty() && state.draft.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp)
                        .glassSoft()
                        .clickable { viewModel.clearSearch() }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${state.draft.size} in your meal · ${state.totalCalories.toInt()} kcal",
                        style = MaterialTheme.typography.labelLarge, color = Cream
                    )
                    Text("Done", style = MaterialTheme.typography.labelLarge, color = GoldLight)
                }
            }

            // The meal page's bottom (the 1 Dec review, #8): the list runs to the bottom and fades under the
            // frosted meal pills and Log bar, instead of stopping above a band of stock buttons.
            val listArea: @Composable (Modifier, androidx.compose.ui.unit.Dp) -> Unit = { fade, bottomPad ->
                when {
                    state.searchResults.isNotEmpty() -> LazyColumn(
                        modifier = Modifier.fillMaxSize().then(fade),
                        contentPadding = PaddingValues(bottom = bottomPad)
                    ) {
                        items(state.searchResults, key = { it.fdcId }) { food ->
                            SearchResultRow(
                                food = food,
                                addedCount = state.draft.count { it.base.name == food.description },
                                onClick = { viewModel.pickFood(food) },
                                onLongClick = { foodToHide = food }
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }

                    state.draft.isNotEmpty() -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize().then(fade),
                            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = bottomPad),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            item {
                                Text("Your meal", style = MaterialTheme.typography.titleMedium, color = Cream, modifier = Modifier.padding(top = 8.dp))
                            }
                            // Day, time and tags in one line, as on the meal page; a tap opens "When and where".
                            item {
                                MealTimeLine(logDate, eatenAt, tags, onClick = { showDetails = true })
                            }
                            itemsIndexed(state.draft) { index, item ->
                                FoodPortionEditor(
                                    base = item.base,
                                    count = item.count,
                                    mealPresets = presets,
                                    drinkPresets = drinkPresets,
                                    onPortionChange = { viewModel.setDraftPortion(index, it) },
                                    onCountChange = { viewModel.setDraftCount(index, it) },
                                    onDrinkChange = { viewModel.setDraftDrink(index, it) },
                                    onNameChange = { viewModel.renameDraftItem(index, it) },
                                    onRemove = { viewModel.removeItem(index) },
                                    onSave = {
                                        viewModel.saveToGallery(index)
                                        Toast.makeText(context, "Saved to collection", Toast.LENGTH_SHORT).show()
                                    },
                                    saved = item.base.name in state.savedNames,
                                    maxCount = DraftItem.MAX_COUNT
                                )
                            }
                        }
                    }

                    else -> Column(
                        modifier = Modifier.fillMaxSize().padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            "Search for a food above to add it to your meal",
                            style = MaterialTheme.typography.bodyLarge, color = CreamMuted,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "For thousands more foods (incl. apricots) and European brands, download the " +
                                "full food database in Settings → AI model setup. Searches also check Open " +
                                "Food Facts online.",
                            style = MaterialTheme.typography.bodySmall, color = CreamFaint,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            }
            if (state.draft.isNotEmpty()) {
                FloatingBottomBox(Modifier.weight(1f).fillMaxWidth(), content = { fade, bottomPad -> listArea(fade, bottomPad) }) {
                    MealTypePills(mealType, viewModel::setMealType, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
                    LogBar(
                        totalKcal = state.totalCalories.toInt(),
                        status = if (state.isSaving) "Saving…" else null,
                        actionLabel = "Log meal",
                        actionEnabled = !state.isSaving,
                        onAction = {
                            fastingGuard.attempt(
                                isForToday = logDate == java.time.LocalDate.now(),
                                eatenAt = eatenAt.time,
                                intake = com.fitpal.app.domain.model.FastingIntake.of(state.draft.map { it.total.isDrink to it.total.calories })
                            ) { decision -> viewModel.logMeal(decision) }
                        },
                        modifier = Modifier
                    )
                }
            } else {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) { listArea(Modifier, 0.dp) }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun SearchResultRow(food: UsdaFoodEntity, addedCount: Int, onClick: () -> Unit, onLongClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(food.description, style = MaterialTheme.typography.bodyLarge, color = Cream)
            Text(
                text = "${food.caloriesPer100g.toInt()} kcal / 100g" + (food.foodCategory?.let { " · $it" } ?: ""),
                style = MaterialTheme.typography.labelMedium, color = CreamMuted
            )
        }
        // Already in the meal from an earlier search — worth knowing before adding it twice.
        if (addedCount > 0) {
            Text(
                "×$addedCount",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = GoldLight,
                modifier = Modifier.padding(end = 10.dp)
            )
        }
        // Tapping adds it straight to the meal, where its portion & amount are editable inline.
        Icon(
            Icons.Default.Add,
            contentDescription = "Add ${food.description} to your meal",
            tint = GoldLight
        )
    }
}
