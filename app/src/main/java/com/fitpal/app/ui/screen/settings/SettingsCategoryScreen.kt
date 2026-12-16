package com.fitpal.app.ui.screen.settings

import com.fitpal.app.ui.theme.LookStyle
import com.fitpal.app.ui.theme.LookState
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import com.fitpal.app.domain.BmrCalculator
import com.fitpal.app.domain.Macro
import com.fitpal.app.domain.MacroPlan
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocalDrink
import androidx.compose.material.icons.filled.Coffee
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.HourglassEmpty
import com.fitpal.app.ui.component.kit.FpAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import com.fitpal.app.ui.component.kit.FpSwitch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitpal.app.domain.model.FitnessGoal
import com.fitpal.app.domain.model.ServingPreset
import com.fitpal.app.domain.model.Sex
import com.fitpal.app.ui.component.BackdropTheme
import com.fitpal.app.ui.component.GlassTopBar
import com.fitpal.app.ui.component.GradientBackdrop
import com.fitpal.app.ui.component.MarkdownText
import com.fitpal.app.ui.component.fastingClockLabel
import com.fitpal.app.ui.component.fastingCountdownLabel
import com.fitpal.app.ui.theme.glass
import com.fitpal.app.ui.theme.accentGlass
import com.fitpal.app.ui.theme.glassSoft
import kotlin.math.roundToInt

/**
 * One settings category (see [SETTINGS_GROUPS] for what's where). [focus] is a section id from a
 * settings search: the screen scrolls it into view and outlines it in gold for a moment.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsCategoryScreen(
    category: String,
    onManageModels: () -> Unit,
    onCustomizeScreen: (String) -> Unit,
    onBack: () -> Unit,
    /** Open the first-run intro again (it starts from your current settings). */
    onReplayIntro: () -> Unit = {},
    focus: String? = null,
    /** Open another settings category at a section (category id, section anchor). */
    onOpenCategory: (String, String?) -> Unit = { _, _ -> },
    /** "Your food profile" — the meal planner's permanent form (docs/redesign/10). */
    onOpenFoodProfile: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel()
) {
    GradientBackdrop(theme = BackdropTheme.TODAY) {
        // Liquid glass and Material You pin the bar above the scrolling page (it collapses as the page
        // scrolls); Glow and Paper scroll it away with the content, as they always have.
        val pinnedBar = LookState.style == LookStyle.LIQUID || LookState.style == LookStyle.MATERIAL
        Column(Modifier.fillMaxSize()) {
        if (pinnedBar) GlassTopBar(title = settingsCategoryTitle(category), onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = if (pinnedBar) 4.dp else 16.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (!pinnedBar) GlassTopBar(title = settingsCategoryTitle(category), onBack = onBack)
            // Each section carries an anchor id, so a settings search can land right on it.
            when (category) {
                "profile" -> {
                    SettingsAnchor("profile", focus) { ProfileSection(viewModel) }
                    SettingsAnchor("your_day", focus) { YourDaySection(viewModel) }
                    SettingsAnchor("calorie_goal", focus) { CalorieGoalSection(viewModel) }
                    SettingsAnchor("macros", focus) { MacroTargetsSection(viewModel) }
                    SettingsAnchor("situation", focus) { PersonalContextSection(viewModel) }
                    SettingsAnchor("food-profile", focus) { FoodProfileLink(viewModel, onOpenFoodProfile) }
                }
                "presets" -> {
                    SettingsAnchor("presets", focus) { PresetsSection(viewModel) }
                    SettingsAnchor("water", focus) { WaterGoalSection(viewModel) }
                    SettingsAnchor("meal_times", focus) { MealTimesSection(viewModel) }
                    SettingsAnchor("tags", focus) { TagsSection(viewModel) }
                }
                "fasting" -> {
                    SettingsAnchor("fasting", focus) { FastingSection(viewModel, onWhereOnHome = { onOpenCategory("personalize", "trackers") }) }
                }
                "rules" -> {
                    SettingsAnchor("rules", focus) { DietaryRulesSection(viewModel) }
                }
                "caffeine" -> {
                    SettingsAnchor("caffeine", focus) { CaffeineSection(viewModel) }
                    SettingsAnchor("drinks", focus) { CaffeineDrinksSection(viewModel) }
                }
                "reminders" -> {
                    SettingsAnchor("reminder_daily", focus) { DailyReminderCard(viewModel) }
                    SettingsAnchor("reminder_meals", focus) { MealRemindersCard(viewModel) }
                    SettingsAnchor("reminder_overviews", focus) { OverviewRemindersCard(viewModel) }
                    SettingsAnchor("habit", focus) { HabitRemindersCard(viewModel) }
                    SettingsAnchor("reliability", focus) { BackgroundReliabilitySection(viewModel) }
                }
                "activity" -> {
                    SettingsAnchor("steps_goal", focus) { StepGoalSection(viewModel) }
                    SettingsAnchor("steps", focus) { StepCaloriesSection(viewModel) }
                    SettingsAnchor("health", focus) { SamsungHealthSection(viewModel) }
                    SettingsAnchor("watch", focus) { WatchSection(viewModel) }
                    SettingsAnchor("calistapp", focus) { CalistappSyncSection(viewModel) }
                }
                "ai" -> {
                    SettingsAnchor("online_ai", focus) { OnlineAiSection(viewModel) }
                    SettingsAnchor("ondevice", focus) { AiModelSection(onManageModels) }
                }
                "appearance" -> {
                    SettingsAnchor("look", focus) { AppearanceLookSection(viewModel) }
                    SettingsAnchor("background", focus) { AppearanceBackgroundSection(viewModel) }
                    SettingsAnchor("app_icon", focus) { AppIconSection() }
                    SettingsAnchor("look_tuning", focus) { AppearanceTuningSection(viewModel) }
                    SettingsAnchor("clock", focus) { ClockSection(viewModel) }
                }
                "features" -> {
                    SettingsAnchor("features", focus) { FeaturesSection(viewModel, onOpenCategory) }
                }
                "personalize" -> {
                    SettingsAnchor("trackers", focus) { TrackersOnHomeSection(viewModel) }
                    SettingsAnchor("customize", focus) { PersonalizeSection(onCustomizeScreen) }
                    SettingsAnchor("nav_bar", focus) { NavBarSection(viewModel) }
                    SettingsAnchor("layout_presets", focus) { LayoutPresetsSection(viewModel) }
                    SettingsAnchor("home_display", focus) { HomeDisplaySection(viewModel) }
                }
                "data" -> {
                    SettingsAnchor("backup", focus) { DataSection(viewModel) }
                }
                "about" -> {
                    SettingsAnchor("updates", focus) { UpdatesSection(viewModel) }
                    SettingsAnchor("about", focus) { AboutSection(viewModel, onReplayIntro) }
                }
            }
        }
        }
    }
}

/**
 * Wraps one section so a settings search can land on it: when [id] is the [focus] the screen was
 * opened with, it's scrolled into view and outlined in gold for a moment, then the outline fades.
 * A plain column otherwise (same 16dp rhythm as the screen), so sections that emit several cards
 * keep their spacing.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SettingsAnchor(id: String, focus: String?, content: @Composable () -> Unit) {
    val targeted = id == focus
    val requester = remember { BringIntoViewRequester() }
    var lit by remember { mutableStateOf(targeted) }
    val glow by animateFloatAsState(if (lit) 1f else 0f, animationSpec = tween(700), label = "settingsAnchor")
    if (targeted) {
        LaunchedEffect(Unit) {
            delay(250)  // let the screen lay out before scrolling
            requester.bringIntoView()
            delay(1600)
            lit = false
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(requester)
            .then(
                if (glow > 0f) Modifier.border(1.5.dp, com.fitpal.app.ui.theme.GoldLight.copy(alpha = 0.85f * glow), RoundedCornerShape(26.dp))
                else Modifier
            ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) { content() }
}

// ======================== SECTIONS ========================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileSection(viewModel: SettingsViewModel) {
    val profile by viewModel.userProfile.collectAsStateWithLifecycle()
    Box(modifier = Modifier.fillMaxWidth().glass()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Your profile", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Used to calculate your daily calorie and macro targets",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))

            var sexExpanded by remember { mutableStateOf(false) }
            ExposedDropdownMenuBox(expanded = sexExpanded, onExpandedChange = { sexExpanded = it }) {
                OutlinedTextField(
                    value = profile.sex.label,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Sex") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = sexExpanded) },
                    modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                )
                ExposedDropdownMenu(expanded = sexExpanded, onDismissRequest = { sexExpanded = false }) {
                    Sex.entries.forEach { sex ->
                        DropdownMenuItem(
                            text = { Text(sex.label) },
                            onClick = { viewModel.setSex(sex); sexExpanded = false }
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            var ageText by remember(profile.ageYears) { mutableStateOf(profile.ageYears.toString()) }
            var heightText by remember(profile.heightCm) { mutableStateOf(profile.heightCm.toInt().toString()) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = ageText,
                    onValueChange = { newText -> ageText = newText.filter { it.isDigit() }; ageText.toIntOrNull()?.let(viewModel::setAge) },
                    label = { Text("Age") },
                    suffix = { Text("years") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = heightText,
                    onValueChange = { newText -> heightText = newText.filter { it.isDigit() }; heightText.toFloatOrNull()?.let(viewModel::setHeight) },
                    label = { Text("Height") },
                    suffix = { Text("cm") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(8.dp))

            val latestWeight by viewModel.latestWeight.collectAsStateWithLifecycle()
            var weightText by remember(latestWeight?.weightKg) {
                mutableStateOf(latestWeight?.weightKg?.let { it.toInt().toString() } ?: "")
            }
            OutlinedTextField(
                value = weightText,
                onValueChange = { t ->
                    weightText = t.filter { it.isDigit() || it == '.' }
                    weightText.toFloatOrNull()?.let(viewModel::logWeight)
                },
                label = { Text("Current weight") },
                suffix = { Text("kg") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(8.dp))

            var goalExpanded by remember { mutableStateOf(false) }
            ExposedDropdownMenuBox(expanded = goalExpanded, onExpandedChange = { goalExpanded = it }) {
                OutlinedTextField(
                    value = profile.fitnessGoal.label,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Fitness goal") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = goalExpanded) },
                    modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                )
                ExposedDropdownMenu(expanded = goalExpanded, onDismissRequest = { goalExpanded = false }) {
                    FitnessGoal.entries.forEach { goal ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(goal.label, fontWeight = FontWeight.SemiBold)
                                    Text(goal.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            },
                            onClick = { viewModel.setFitnessGoal(goal); goalExpanded = false }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CalorieGoalSection(viewModel: SettingsViewModel) {
    val calorieGoal by viewModel.dailyCalorieGoal.collectAsStateWithLifecycle()
    Box(modifier = Modifier.fillMaxWidth().glass()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Daily calorie goal (override)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Leave at 0 to use your auto-calculated target from profile + weight",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = if (calorieGoal == 0) "" else calorieGoal.toString(),
                onValueChange = { text -> viewModel.setDailyCalorieGoal(text.toIntOrNull() ?: 0) },
                modifier = Modifier.width(140.dp),
                suffix = { Text("kcal") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true
            )
        }
    }
}

@Composable
private fun MacroTargetsSection(viewModel: SettingsViewModel) {
    val profile by viewModel.userProfile.collectAsStateWithLifecycle()
    val selection by viewModel.macroSelection.collectAsStateWithLifecycle()
    val weight by viewModel.latestWeight.collectAsStateWithLifecycle()
    val calorieGoal by viewModel.dailyCalorieGoal.collectAsStateWithLifecycle()
    val kg = weight?.weightKg
    val targets = kg?.let { BmrCalculator.dailyTargets(profile, it, calorieGoal, selection) }
    Box(modifier = Modifier.fillMaxWidth().glass()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Macro targets", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Set each macro, or leave it on Auto. ★ marks the pick we recommend for your goal (${profile.fitnessGoal.label}).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (kg == null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Log your weight first — protein, fat and carb targets scale with it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            } else {
                MacroTargetRow(Macro.PROTEIN, "Protein", selection.protein, targets?.proteinG, profile.fitnessGoal, viewModel)
                MacroTargetRow(Macro.FAT, "Fat", selection.fat, targets?.fatG, profile.fitnessGoal, viewModel)
                MacroTargetRow(Macro.CARBS, "Carbs", selection.carbs, targets?.carbsG, profile.fitnessGoal, viewModel)
                MacroTargetRow(Macro.FIBER, "Fiber", selection.fiber, targets?.fiberG, profile.fitnessGoal, viewModel)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MacroTargetRow(
    macro: Macro,
    label: String,
    selectedKey: String,
    grams: Int?,
    goal: com.fitpal.app.domain.model.FitnessGoal,
    viewModel: SettingsViewModel
) {
    val recommended = MacroPlan.recommendedKey(macro, goal)
    Spacer(Modifier.height(14.dp))
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        Text("${grams ?: "—"} g / day", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
    }
    Spacer(Modifier.height(6.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MacroPlan.optionsFor(macro).forEach { opt ->
            val isRecommended = opt.key == recommended
            FilterChip(
                selected = selectedKey == opt.key,
                onClick = { viewModel.setMacroTarget(macro, opt.key) },
                label = { Text(if (isRecommended) "${opt.label} ★" else opt.label) }
            )
        }
    }
}

@Composable
private fun StepCaloriesSection(viewModel: SettingsViewModel) {
    val stepTrimPercent by viewModel.stepCalorieReductionPercent.collectAsStateWithLifecycle()
    Box(modifier = Modifier.fillMaxWidth().glass()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Step calories", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    if (stepTrimPercent == 0) "No trim" else "−$stepTrimPercent%",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                "Fitness trackers tend to over-count steps (arm movements, bumps). " +
                    "Trim the calories burned from steps to compensate. Applies to every day, including past ones.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Slider(
                value = stepTrimPercent.toFloat(),
                onValueChange = { viewModel.setStepCalorieReductionPercent(it.roundToInt()) },
                valueRange = 0f..50f,
                steps = 9
            )
            Text(
                text = when {
                    stepTrimPercent == 0 -> "Showing the full estimate."
                    stepTrimPercent <= 10 -> "A light trim."
                    stepTrimPercent <= 20 -> "A balanced trim — good for most wrist trackers."
                    else -> "A heavy trim — for trackers that over-count a lot."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CalistappSyncSection(viewModel: SettingsViewModel) {
    val enabled by viewModel.calistappSyncEnabled.collectAsStateWithLifecycle()
    Box(modifier = Modifier.fillMaxWidth().glass()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Sync with Calistapp", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Wake Calistapp at the end of the day to hand over your steps. Your Calistapp workouts " +
                            "also show up here as calories burned. Turn off to stop nudging Calistapp — it can " +
                            "still pull steps on its own.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FpSwitch(checked = enabled, onCheckedChange = { viewModel.setCalistappSyncEnabled(it) })
            }
        }
    }
}

@Composable
private fun SamsungHealthSection(viewModel: SettingsViewModel) {
    val healthConnected by viewModel.healthConnected.collectAsStateWithLifecycle()
    val healthSyncMessage by viewModel.healthSyncMessage.collectAsStateWithLifecycle()
    val hcLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract()
    ) { _ -> viewModel.onHealthPermissionResult() }

    Box(modifier = Modifier.fillMaxWidth().glass()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Samsung Health", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Auto-sync your steps from Samsung Health via Health Connect — stays on your phone, no account needed.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            when {
                !viewModel.healthConnectAvailable -> {
                    Text(
                        "Health Connect isn't available on this device. Install or update it from the Play Store, " +
                            "then enable steps sharing in Samsung Health.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                healthConnected -> {
                    Text("Connected ✓", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { viewModel.syncSteps() }) { Text("Sync now") }
                }
                else -> {
                    Button(onClick = { hcLauncher.launch(viewModel.healthConnectPermissions) }) { Text("Connect") }
                }
            }
            healthSyncMessage?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun PresetsSection(viewModel: SettingsViewModel) {
    val mealPresets by viewModel.mealPresets.collectAsStateWithLifecycle()
    val drinkPresets by viewModel.drinkPresets.collectAsStateWithLifecycle()
    PresetEditorCard(
        title = "Meal presets",
        description = "Quick-tap amounts shown when logging food",
        unit = "g",
        presets = mealPresets,
        onAdd = viewModel::addMealPreset,
        onUpdate = viewModel::updateMealPreset,
        onRemove = viewModel::removeMealPreset
    )
    Spacer(Modifier.height(16.dp))
    PresetEditorCard(
        title = "Drink presets",
        description = "Quick-tap amounts shown when logging drinks",
        unit = "ml",
        presets = drinkPresets,
        onAdd = viewModel::addDrinkPreset,
        onUpdate = viewModel::updateDrinkPreset,
        onRemove = viewModel::removeDrinkPreset
    )
}

@Composable
private fun OnlineAiSection(viewModel: SettingsViewModel) {
    val onlineAiEnabled by viewModel.onlineAiEnabled.collectAsStateWithLifecycle()
    val geminiApiKey by viewModel.geminiApiKey.collectAsStateWithLifecycle()
    val geminiModel by viewModel.geminiModel.collectAsStateWithLifecycle()
    val geminiModel2 by viewModel.geminiModel2.collectAsStateWithLifecycle()
    val geminiModel3 by viewModel.geminiModel3.collectAsStateWithLifecycle()
    val fastModel by viewModel.fastModel.collectAsStateWithLifecycle()
    val fastModel2 by viewModel.fastModel2.collectAsStateWithLifecycle()
    val fastModel3 by viewModel.fastModel3.collectAsStateWithLifecycle()
    val onlineTesting by viewModel.onlineTesting.collectAsStateWithLifecycle()
    val onlineTestStatus by viewModel.onlineTestStatus.collectAsStateWithLifecycle()
    val modelTesting by viewModel.modelTesting.collectAsStateWithLifecycle()
    val modelTestStatus by viewModel.modelTestStatus.collectAsStateWithLifecycle()

    Box(modifier = Modifier.fillMaxWidth().glass()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Online AI", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Use Google Gemini for sharper photo and meal analysis. Falls back to the on-device model " +
                            "automatically when you're offline or out of free quota.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(12.dp))
                FpSwitch(checked = onlineAiEnabled, onCheckedChange = { viewModel.setOnlineAiEnabled(it) })
            }

            if (onlineAiEnabled) {
                Spacer(Modifier.height(12.dp))
                var keyText by remember { mutableStateOf(geminiApiKey.orEmpty()) }
                OutlinedTextField(
                    value = keyText,
                    onValueChange = { keyText = it; viewModel.setGeminiApiKey(it) },
                    label = { Text("Gemini API key") },
                    placeholder = { Text("Paste your key") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (geminiApiKey.isNullOrBlank())
                        "Get a free key at aistudio.google.com → \"API keys\", then paste it here. " +
                            "Heads-up: on Google's free tier, your prompts (and meal photos) may be reviewed to improve their AI."
                    else
                        "Key saved ✓ — online analysis runs when you have internet, with on-device fallback.",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (geminiApiKey.isNullOrBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
                )

                Spacer(Modifier.height(12.dp))
                var modelText by remember { mutableStateOf(geminiModel) }
                ModelFieldWithTest(
                    label = "Model",
                    value = modelText,
                    onValueChange = { modelText = it; viewModel.setGeminiModel(it) },
                    onTest = { viewModel.testModel(modelText) },
                    testing = modelTesting == modelText.trim(),
                    status = modelTestStatus[modelText.trim()],
                    enabled = !geminiApiKey.isNullOrBlank()
                )
                Text(
                    "Default: gemini-3-flash-preview. If a test fails with \"model not found\", try gemini-3-flash or gemini-flash-latest.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )

                Spacer(Modifier.height(12.dp))
                var model2Text by remember { mutableStateOf(geminiModel2) }
                ModelFieldWithTest(
                    label = "Fallback model 2",
                    value = model2Text,
                    onValueChange = { model2Text = it; viewModel.setGeminiModel2(it) },
                    onTest = { viewModel.testModel(model2Text) },
                    testing = modelTesting == model2Text.trim(),
                    status = modelTestStatus[model2Text.trim()],
                    enabled = !geminiApiKey.isNullOrBlank()
                )
                Spacer(Modifier.height(8.dp))
                var model3Text by remember { mutableStateOf(geminiModel3) }
                ModelFieldWithTest(
                    label = "Fallback model 3",
                    value = model3Text,
                    onValueChange = { model3Text = it; viewModel.setGeminiModel3(it) },
                    onTest = { viewModel.testModel(model3Text) },
                    testing = modelTesting == model3Text.trim(),
                    status = modelTestStatus[model3Text.trim()],
                    enabled = !geminiApiKey.isNullOrBlank()
                )
                Text(
                    "When the primary model runs out of today's free quota, FitPal tries model 2, then model 3, then your " +
                        "on-device AI. Leave a field blank to skip it. Use each Test button to check that model on its own.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                Text("Quick-check models", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "A separate, cheaper trio used only for the fast \"is this a dessert / fried / sugary drink?\" " +
                        "check under Food rules — kept apart so it never eats the free quota your food analysis needs.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
                )
                var fast1Text by remember { mutableStateOf(fastModel) }
                ModelFieldWithTest(
                    label = "Quick model",
                    value = fast1Text,
                    onValueChange = { fast1Text = it; viewModel.setFastModel(it) },
                    onTest = { viewModel.testModel(fast1Text) },
                    testing = modelTesting == fast1Text.trim(),
                    status = modelTestStatus[fast1Text.trim()],
                    enabled = !geminiApiKey.isNullOrBlank()
                )
                Spacer(Modifier.height(8.dp))
                var fast2Text by remember { mutableStateOf(fastModel2) }
                ModelFieldWithTest(
                    label = "Quick fallback 2",
                    value = fast2Text,
                    onValueChange = { fast2Text = it; viewModel.setFastModel2(it) },
                    onTest = { viewModel.testModel(fast2Text) },
                    testing = modelTesting == fast2Text.trim(),
                    status = modelTestStatus[fast2Text.trim()],
                    enabled = !geminiApiKey.isNullOrBlank()
                )
                Spacer(Modifier.height(8.dp))
                var fast3Text by remember { mutableStateOf(fastModel3) }
                ModelFieldWithTest(
                    label = "Quick fallback 3",
                    value = fast3Text,
                    onValueChange = { fast3Text = it; viewModel.setFastModel3(it) },
                    onTest = { viewModel.testModel(fast3Text) },
                    testing = modelTesting == fast3Text.trim(),
                    status = modelTestStatus[fast3Text.trim()],
                    enabled = !geminiApiKey.isNullOrBlank()
                )
                Text(
                    "Defaults use the flash-lite tier — quick and cheap, no \"thinking\". Leave blank to skip.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )

                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { viewModel.testOnlineConnection() }, enabled = !onlineTesting && !geminiApiKey.isNullOrBlank()) {
                        Text(if (onlineTesting) "Testing…" else "Test all models")
                    }
                    if (onlineTesting) {
                        Spacer(Modifier.width(12.dp))
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    }
                }
                onlineTestStatus?.let { status ->
                    Spacer(Modifier.height(8.dp))
                    val allOk = status.contains("✓") && !status.contains("✗")
                    val noneOk = status.contains("✗") && !status.contains("✓")
                    Text(
                        text = status,
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            allOk -> MaterialTheme.colorScheme.primary
                            noneOk -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
        }
    }
}

/**
 * Wear OS link status + a manual reconnect. The watch works without the phone app open (Play
 * Services wakes FitPal's listener for it) — this is here to confirm it's connected and to force a
 * refresh if the numbers ever look stale.
 */
@Composable
private fun WatchSection(viewModel: SettingsViewModel) {
    val status by viewModel.watchStatus.collectAsStateWithLifecycle()
    val checking by viewModel.watchChecking.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.refreshWatchStatus() }

    Box(modifier = Modifier.fillMaxWidth().glass()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Wear OS watch", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(10.dp).clip(CircleShape).background(
                        when {
                            checking -> MaterialTheme.colorScheme.onSurfaceVariant
                            status.connected -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.error
                        }
                    )
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = when {
                        checking -> "Checking…"
                        status.connected -> "Connected: ${status.names.joinToString(", ").ifBlank { "watch" }}"
                        else -> "No watch connected"
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (status.connected)
                    "Your watch can log water, meals and exercise even when this app is closed. Tap " +
                        "Sync to push today's numbers to it right now."
                else
                    "Pair your watch in the Galaxy Wearable app and make sure FitPal is installed on " +
                        "it. Bluetooth must be on.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            status.lastPushOk?.let { ok ->
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (ok) "Sent today's numbers to your watch ✓" else "Couldn't reach the watch — try again.",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                )
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = { viewModel.reconnectWatch() }, enabled = !checking) {
                Text(if (checking) "Checking…" else "Reconnect & sync")
            }
        }
    }
}

@Composable
private fun PersonalContextSection(viewModel: SettingsViewModel) {
    val personalContext by viewModel.personalContext.collectAsStateWithLifecycle()
    var text by remember(personalContext) { mutableStateOf(personalContext) }
    Box(modifier = Modifier.fillMaxWidth().glass()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("About your situation", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Anything the AI overview should keep in mind — living with parents, school or work " +
                    "lunches, a tight budget, allergies, vegetarian/halal, a medical condition… It'll " +
                    "tailor advice to fit and won't suggest things this rules out.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = text,
                onValueChange = { if (it.length <= 600) { text = it; viewModel.setPersonalContext(it) } },
                label = { Text("Your context & limitations") },
                placeholder = { Text("e.g. I live with my parents and eat school lunches on weekdays; vegetarian; on a budget") },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                "${text.length}/600",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.End).padding(top = 4.dp)
            )
        }
    }
}

@Composable
private fun AiModelSection(onManageModels: () -> Unit) {
    Box(modifier = Modifier.fillMaxWidth().glass().clickable(onClick = onManageModels)) {
        Row(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("On-device AI & food database", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Download or update the offline AI, and European foods for offline search",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PersonalizeSection(onCustomizeScreen: (String) -> Unit) {
    Box(modifier = Modifier.fillMaxWidth().glass()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Customize screens", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("Order, show or hide, and size each screen's cards. Home can also be arranged in place from the slider icon in its header.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            com.fitpal.app.domain.model.ScreenWidgets.screens.forEach { screenId ->
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { onCustomizeScreen(screenId) }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        com.fitpal.app.domain.model.ScreenWidgets.titles[screenId] ?: screenId,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Profile & goals → "Your food profile ›" — what the meal planner cooks around. */
@Composable
private fun FoodProfileLink(viewModel: SettingsViewModel, onOpen: () -> Unit) {
    val profile by viewModel.foodProfile.collectAsStateWithLifecycle()
    Row(
        modifier = Modifier.fillMaxWidth().glass().clickable(onClick = onOpen).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text("Your food profile", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Diet, allergies, what you love, cooking skill — the meal planner cooks around it. ${profile.summary}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The legacy once-a-day "log your day" reminder. */
@Composable
private fun DailyReminderCard(viewModel: SettingsViewModel) {
    val enabled by viewModel.reminderEnabled.collectAsStateWithLifecycle()
    val minutes by viewModel.reminderMinutes.collectAsStateWithLifecycle()
    Box(modifier = Modifier.fillMaxWidth().glass()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Daily reminder", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("A gentle once-a-day nudge to log your meals.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(12.dp))
                FpSwitch(checked = enabled, onCheckedChange = { viewModel.setReminderEnabled(it) })
            }
            if (enabled) {
                Spacer(Modifier.height(4.dp))
                TimePickRow("Reminder time", minutes) { viewModel.setReminderTime(it) }
            }
        }
    }
}

/** Breakfast / lunch / dinner nudges, and the weigh-in (which can be limited to some weekdays). */
@Composable
private fun MealRemindersCard(viewModel: SettingsViewModel) {
    val reminders by viewModel.reminders.collectAsStateWithLifecycle()
    Box(modifier = Modifier.fillMaxWidth().glass()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Meal & weigh-in reminders", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("Nudges to log each meal and your weight. Turn on the ones you want.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            listOf(
                com.fitpal.app.domain.model.ReminderKind.BREAKFAST,
                com.fitpal.app.domain.model.ReminderKind.LUNCH,
                com.fitpal.app.domain.model.ReminderKind.DINNER,
                com.fitpal.app.domain.model.ReminderKind.WEIGHT
            ).forEach { kind ->
                ReminderRow(kind, reminders[kind.key], viewModel)
            }
        }
    }
}

/** The daily / weekly AI overviews: written automatically at the set time, then a notification. */
@Composable
private fun OverviewRemindersCard(viewModel: SettingsViewModel) {
    val reminders by viewModel.reminders.collectAsStateWithLifecycle()
    Box(modifier = Modifier.fillMaxWidth().glass()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("AI overviews", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("Automatically write an AI overview and notify you — daily, and a weekly one on Sundays. Tapping the notification opens it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            listOf(
                com.fitpal.app.domain.model.ReminderKind.DAILY_OVERVIEW,
                com.fitpal.app.domain.model.ReminderKind.WEEKLY_OVERVIEW
            ).forEach { kind ->
                ReminderRow(kind, reminders[kind.key], viewModel)
            }
        }
    }
}

/** "Your new habit" notifications (spec 21): the morning line and the nudge before the meal — at most two a day. */
@Composable
private fun HabitRemindersCard(viewModel: SettingsViewModel) {
    val morning by viewModel.habitMorningLine.collectAsStateWithLifecycle()
    val beforeMeal by viewModel.habitBeforeMeal.collectAsStateWithLifecycle()
    Box(modifier = Modifier.fillMaxWidth().glass()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Your new habit", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("While you're practising a habit from your coach. Never more than two a day.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Morning line", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    Text("At your wake-up time", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FpSwitch(checked = morning, onCheckedChange = viewModel::setHabitMorningLine)
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Before the meal", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    Text("Only on days when you usually eat it at the same time", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FpSwitch(checked = beforeMeal, onCheckedChange = viewModel::setHabitBeforeMeal)
            }
        }
    }
}

/**
 * Grants the permissions scheduled reminders/overviews need to fire on time: exact alarms and a
 * battery-optimisation exemption. Without these, Android's Doze mode drops the alarms after a day or
 * two — which is why "it worked the first couple of times, then stopped".
 */
@Composable
private fun BackgroundReliabilitySection(viewModel: SettingsViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    // Read once per visit to this screen (re-read on next navigation in — good enough for a status hint).
    val exactOk = remember { viewModel.canScheduleExactAlarms() }
    val batteryOk = remember {
        val pm = context.getSystemService(android.os.PowerManager::class.java)
        pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
    }

    Box(modifier = Modifier.fillMaxWidth().glass()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Background reliability", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "For the automatic overviews and reminders to fire on time, Android needs to let FitPal " +
                    "run on schedule. If they stop after a day or two, grant these:",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))

            ReliabilityRow(
                label = "Alarms & reminders",
                granted = exactOk,
                onFix = {
                    if (android.os.Build.VERSION.SDK_INT >= 31) {
                        runCatching {
                            context.startActivity(
                                android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                                    .setData(android.net.Uri.parse("package:${context.packageName}"))
                            )
                        }.onFailure {
                            runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)) }
                        }
                    }
                }
            )
            Spacer(Modifier.height(8.dp))
            ReliabilityRow(
                label = "Ignore battery optimisation",
                granted = batteryOk,
                onFix = {
                    runCatching {
                        @android.annotation.SuppressLint("BatteryLife")
                        val intent = android.content.Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                            .setData(android.net.Uri.parse("package:${context.packageName}"))
                        context.startActivity(intent)
                    }.onFailure {
                        runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                    }
                }
            )
        }
    }
}

@Composable
private fun ReliabilityRow(label: String, granted: Boolean, onFix: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(
                if (granted) "Allowed ✓" else "Not allowed — tap to fix",
                style = MaterialTheme.typography.bodySmall,
                color = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
            )
        }
        if (!granted) {
            OutlinedButton(onClick = onFix) { Text("Allow") }
        }
    }
}

/** One toggle + time row for a [com.fitpal.app.domain.model.ReminderKind]. */
@Composable
private fun ReminderRow(
    kind: com.fitpal.app.domain.model.ReminderKind,
    state: com.fitpal.app.domain.model.ReminderState?,
    viewModel: SettingsViewModel
) {
    val enabled = state?.enabled ?: kind.defaultEnabled
    val minutes = state?.minutes ?: kind.defaultMinutes
    HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(kind.settingTitle, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(kind.settingDesc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        FpSwitch(checked = enabled, onCheckedChange = { viewModel.setReminder(kind, it, minutes) })
    }
    if (enabled) {
        TimePickRow(if (kind.weekly) "Sunday time" else "Time", minutes) { viewModel.setReminder(kind, true, it) }
        // The weigh-in: "Only when I'm home" replaces the days when on (spec 20 §3).
        val wifiOnly by viewModel.weighInWifiOnly.collectAsStateWithLifecycle()
        val homeWifi = kind == com.fitpal.app.domain.model.ReminderKind.WEIGHT
        if (kind.supportsDays && !(homeWifi && wifiOnly)) {
            val days = state?.days ?: com.fitpal.app.domain.model.ReminderState.ALL_DAYS
            WeekdayPicker(days) { viewModel.setReminderDays(kind, it) }
        }
        if (homeWifi) HomeWifiRow(viewModel)
    }
}

/**
 * Seven round day toggles (Mon–Sun, in the phone's language) plus a plain summary underneath —
 * "Every day", "Weekdays", "Mondays and Thursdays". The last picked day can't be switched off; turn
 * the reminder itself off for that.
 */
@Composable
private fun WeekdayPicker(days: Set<java.time.DayOfWeek>, onChange: (Set<java.time.DayOfWeek>) -> Unit) {
    val locale = java.util.Locale.getDefault()
    Column(modifier = Modifier.padding(top = 2.dp, bottom = 4.dp)) {
        Text("On these days", style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            java.time.DayOfWeek.entries.forEach { day ->
                val on = day in days
                val fullName = day.getDisplayName(java.time.format.TextStyle.FULL, locale)
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .then(
                            if (on) Modifier.accentGlass(com.fitpal.app.ui.theme.GoldLight, CircleShape)
                            else Modifier.glassSoft(CircleShape)
                        )
                        .clickable {
                            val next = if (on) days - day else days + day
                            if (next.isNotEmpty()) onChange(next)
                        }
                        .semantics {
                            contentDescription = fullName
                            selected = on
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        day.getDisplayName(java.time.format.TextStyle.NARROW, locale),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (on) com.fitpal.app.ui.theme.GoldLight else com.fitpal.app.ui.theme.CreamMuted
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            weekdaySummary(days, locale),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** "Every day" / "Weekdays" / "Weekends" / "Mondays and Thursdays" / "Mon, Wed and Fri". */
private fun weekdaySummary(days: Set<java.time.DayOfWeek>, locale: java.util.Locale): String {
    val weekend = setOf(java.time.DayOfWeek.SATURDAY, java.time.DayOfWeek.SUNDAY)
    val sorted = days.sorted()
    return when {
        days.size == 7 -> "Every day"
        days == java.time.DayOfWeek.entries.toSet() - weekend -> "Weekdays"
        days == weekend -> "Weekends"
        sorted.size <= 2 -> sorted.joinToString(" and ") {
            it.getDisplayName(java.time.format.TextStyle.FULL, locale) + "s"
        }
        else -> sorted.dropLast(1).joinToString(", ") { it.getDisplayName(java.time.format.TextStyle.SHORT, locale) } +
            " and " + sorted.last().getDisplayName(java.time.format.TextStyle.SHORT, locale)
    }
}

/** Tap-to-pick-a-time row, showing the current time formatted. */
@Composable
private fun TimePickRow(label: String, minutes: Int, onPick: (Int) -> Unit) {
    val timePicker = com.fitpal.app.ui.component.kit.rememberTimePicker()
    Row(
        modifier = Modifier.fillMaxWidth().clickable {
            timePicker.open(minutes, title = label) { m -> onPick(m) }
        }.padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Text(minutesToLabel(minutes), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
    }
}

private fun minutesToLabel(minutes: Int): String = com.fitpal.app.domain.ClockFormat.minuteOfDay(minutes)

/** The fast:eat ratio label, e.g. "16:8" or "13:11" (whole hours; one decimal only when needed). */
private fun fastEatRatio(schedule: com.fitpal.app.domain.model.FastingSchedule): String {
    fun h(min: Int): String {
        val hrs = min / 60f
        return if (hrs == hrs.toLong().toFloat()) hrs.toInt().toString() else "%.1f".format(hrs)
    }
    return "${h(schedule.fastingLengthMin())}:${h(schedule.eatingLengthMin())}"
}

/** Type the eating-window length in hours; the caller moves the "Until" time to match the "From" time. */
@Composable
private fun EatingHoursRow(schedule: com.fitpal.app.domain.model.FastingSchedule, onSetHours: (Float) -> Unit) {
    val eatingHours = schedule.eatingLengthMin() / 60f
    fun fmt(h: Float) = if (h == h.toLong().toFloat()) h.toInt().toString() else "%.1f".format(h)
    var text by remember { mutableStateOf(fmt(eatingHours)) }
    // Re-sync from the schedule only when it changed to something the field isn't already showing
    // (the user moved From/Until, or tapped a preset) — so typing a decimal here isn't clobbered.
    LaunchedEffect(schedule.eatStartMin, schedule.eatEndMin) {
        if (text.toFloatOrNull() != eatingHours) text = fmt(eatingHours)
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Or set eating hours", style = MaterialTheme.typography.bodyLarge)
        OutlinedTextField(
            value = text,
            onValueChange = { new ->
                val cleaned = new.filter { it.isDigit() || it == '.' }
                text = cleaned
                cleaned.toFloatOrNull()?.let { h -> if (h in 0.5f..23.5f) onSetHours(h) }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            suffix = { Text("h") },
            modifier = Modifier.width(120.dp)
        )
    }
}

/** The daily step goal: automatic (your recent average + 10%) unless you set one. */
@Composable
private fun StepGoalSection(viewModel: SettingsViewModel) {
    val manual by viewModel.stepGoalManual.collectAsStateWithLifecycle()
    val auto by viewModel.stepGoalAuto.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxWidth().glass()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Step goal", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Automatic is your average over the last two weeks plus 10%, so it grows with you.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth().clickable { editing = true }.padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Daily goal", style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (manual > 0) "%,d steps".format(manual) else "%,d steps · automatic".format(auto),
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
    if (editing) {
        var text by remember { mutableStateOf((if (manual > 0) manual else auto).toString()) }
        val steps = text.toIntOrNull()?.takeIf { it in 1000..50_000 }
        com.fitpal.app.ui.component.TrackerSheet(title = "Daily step goal", onDismiss = { editing = false }) {
            com.fitpal.app.ui.component.GlassNumberField(
                text = text, onText = { text = it },
                step = 500f, min = 1000f, max = 50_000f, fallback = auto.toFloat(), maxChars = 5,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                "Automatic right now: %,d steps.".format(auto),
                style = MaterialTheme.typography.bodySmall, color = com.fitpal.app.ui.theme.CreamMuted
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                com.fitpal.app.ui.component.GlassButton("Use automatic", onClick = { viewModel.setStepGoalManual(0); editing = false }, modifier = Modifier.weight(1f))
                com.fitpal.app.ui.component.GoldButton("Save", onClick = { steps?.let { viewModel.setStepGoalManual(it) }; editing = false }, enabled = steps != null, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** Your day: when it starts and ends. Water's pace is spread between the two. */
@Composable
private fun YourDaySection(viewModel: SettingsViewModel) {
    val wake by viewModel.wakeMinutes.collectAsStateWithLifecycle()
    val bed by viewModel.bedMinutes.collectAsStateWithLifecycle()
    Box(modifier = Modifier.fillMaxWidth().glass()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Your day", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "When you usually wake up and go to bed. Your water's pace is spread between the two.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            TimePickRow("Wake up", wake) { viewModel.setWakeMinutes(it) }
            TimePickRow("Bedtime", bed) { viewModel.setBedMinutes(it) }
        }
    }
}

/** The daily water goal (automatic from your weight, or your own) and where the quick-add buttons live. */
@Composable
private fun WaterGoalSection(viewModel: SettingsViewModel) {
    val override by viewModel.waterGoalOverride.collectAsStateWithLifecycle()
    val latest by viewModel.latestWeight.collectAsStateWithLifecycle()
    val presets by viewModel.waterPresets.collectAsStateWithLifecycle()
    val auto = com.fitpal.app.data.repository.SettingsRepository.autoWaterGoal(latest?.weightKg ?: 70f)
    val goal = if (override > 0) override else auto
    var editing by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxWidth().glass()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Water", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(
                modifier = Modifier.fillMaxWidth().clickable { editing = true }.padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Daily goal", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "%,d ml".format(goal) + if (override > 0) "" else " · automatic",
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                "Quick-add buttons: " + presets.joinToString(" · ") { "+$it" } + ". Change them on the Water page with Edit.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    if (editing) {
        com.fitpal.app.ui.screen.water.WaterGoalSheet(
            goalMl = goal,
            isAutomatic = override <= 0,
            autoGoalMl = auto,
            onSave = { viewModel.setWaterGoal(it); editing = false },
            onDismiss = { editing = false }
        )
    }
}

/** #3 — editable breakfast/lunch/dinner time windows; outside them a logged food is a snack. */
@Composable
private fun MealTimesSection(viewModel: SettingsViewModel) {
    val windows by viewModel.mealWindows.collectAsStateWithLifecycle()
    Box(modifier = Modifier.fillMaxWidth().glass()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Meal times", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "When you log or copy a food, its meal is set from the time of day. Anything outside every window — including gaps between meals — becomes a snack.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Text("Breakfast", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            TimePickRow("From", windows.breakfastStart) { viewModel.setMealWindows(windows.copy(breakfastStart = it)) }
            TimePickRow("Until", windows.breakfastEnd) { viewModel.setMealWindows(windows.copy(breakfastEnd = it)) }
            Spacer(Modifier.height(6.dp))
            Text("Lunch", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            TimePickRow("From", windows.lunchStart) { viewModel.setMealWindows(windows.copy(lunchStart = it)) }
            TimePickRow("Until", windows.lunchEnd) { viewModel.setMealWindows(windows.copy(lunchEnd = it)) }
            Spacer(Modifier.height(6.dp))
            Text("Dinner", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            TimePickRow("From", windows.dinnerStart) { viewModel.setMealWindows(windows.copy(dinnerStart = it)) }
            TimePickRow("Until", windows.dinnerEnd) { viewModel.setMealWindows(windows.copy(dinnerEnd = it)) }
        }
    }
}

/**
 * Intermittent fasting: a single daily eating window (everything outside it is a fast). Home shows a
 * live countdown, and logging a meal during a fast asks for confirmation. Reuses [TimePickRow].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FastingSection(viewModel: SettingsViewModel, onWhereOnHome: () -> Unit = {}) {
    val schedule by viewModel.fastingSchedule.collectAsStateWithLifecycle()
    Box(modifier = Modifier.fillMaxWidth().glass()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Intermittent fasting", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Set the hours you eat. Everything outside is a fast — Home shows a live timer, and logging during a fast asks first.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(12.dp))
                FpSwitch(checked = schedule.enabled, onCheckedChange = { viewModel.setFastingEnabled(it) })
            }

            if (schedule.enabled) {
                Spacer(Modifier.height(10.dp))
                // A "right now" snapshot so setup shows exactly what today looks like.
                val nowMin = java.time.LocalTime.now().let { it.hour * 60 + it.minute }
                val state = schedule.stateAt(nowMin)
                Text(
                    text = if (state.isFasting)
                        "Right now: fasting · ${fastingCountdownLabel(state.minutesLeftInPhase)} until your window opens at ${fastingClockLabel(state.nextChangeMin)}"
                    else
                        "Right now: eating window open · ${fastingCountdownLabel(state.minutesLeftInPhase)} left (closes ${fastingClockLabel(state.nextChangeMin)})",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )

                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Eating window", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Text("${fastEatRatio(schedule)} · fast : eat", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TimePickRow("From", schedule.eatStartMin) { viewModel.setFastingWindow(it, schedule.eatEndMin) }
                TimePickRow("Until", schedule.eatEndMin) { viewModel.setFastingWindow(schedule.eatStartMin, it) }
                // Type the eating-window length in hours; the "Until" time follows from the "From" time.
                EatingHoursRow(schedule) { hours ->
                    viewModel.setFastingWindow(schedule.eatStartMin, (schedule.eatStartMin + (hours * 60f).roundToInt()).mod(24 * 60))
                }

                Spacer(Modifier.height(8.dp))
                Text("Quick presets", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    com.fitpal.app.domain.model.FastingPreset.entries.forEach { preset ->
                        val selected = schedule.eatStartMin == preset.eatStartMin && schedule.eatEndMin == preset.eatEndMin
                        FilterChip(
                            selected = selected,
                            onClick = { viewModel.setFastingWindow(preset.eatStartMin, preset.eatEndMin) },
                            label = { Text(preset.label) }
                        )
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                // Where the timer shows (main card ring or bar, a card, the strip) is set with the other
                // trackers, in Home & screens.
                Row(
                    modifier = Modifier.fillMaxWidth().clickable(onClick = onWhereOnHome).padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Timer on Home", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        Text(
                            "Ring, bar, a card or the strip — in Home & screens",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(14.dp))
                Text("Intensity", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    com.fitpal.app.domain.model.FastingIntensity.entries.forEach { level ->
                        val selected = schedule.intensity == level
                        FastingChoiceTile(
                            selected = selected,
                            title = level.label,
                            blurb = level.blurb,
                            onClick = { viewModel.setFastingIntensity(level) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (level == com.fitpal.app.domain.model.FastingIntensity.INTENSE)
                                    Icons.Default.Bolt else Icons.Default.HourglassEmpty,
                                contentDescription = null,
                                tint = if (selected) com.fitpal.app.ui.theme.GoldLight else com.fitpal.app.ui.theme.CreamMuted,
                                modifier = Modifier.padding(vertical = 14.dp).size(30.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text("Drinks during a fast", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text(
                    "Which drinks you can log without breaking the fast. Counted per log, so a black coffee is a few kcal and a latte is well over a hundred.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                com.fitpal.app.domain.model.FastingDrinkRule.entries.chunked(2).forEach { pair ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        pair.forEach { rule ->
                            val selected = schedule.drinkRule == rule
                            FastingChoiceTile(
                                selected = selected,
                                title = rule.label,
                                blurb = rule.blurb,
                                onClick = { viewModel.setFastingDrinkRule(rule) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = when (rule) {
                                        com.fitpal.app.domain.model.FastingDrinkRule.OFF -> Icons.Default.Block
                                        com.fitpal.app.domain.model.FastingDrinkRule.CALORIE_FREE -> Icons.Default.WaterDrop
                                        com.fitpal.app.domain.model.FastingDrinkRule.LIGHT -> Icons.Default.Coffee
                                        com.fitpal.app.domain.model.FastingDrinkRule.ANY -> Icons.Default.LocalDrink
                                    },
                                    contentDescription = null,
                                    tint = if (selected) com.fitpal.app.ui.theme.GoldLight else com.fitpal.app.ui.theme.CreamMuted,
                                    modifier = Modifier.padding(vertical = 10.dp).size(26.dp)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Warn me when I log during a fast", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Ask before logging food while you should be fasting.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    FpSwitch(checked = schedule.warnOnLog, onCheckedChange = { viewModel.setFastingWarnOnLog(it) })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Notify me when it starts and ends", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                        Text(
                            "A reminder when your eating window opens, and when your fast begins.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    FpSwitch(checked = schedule.notify, onCheckedChange = { viewModel.setFastingNotify(it) })
                }
            }
        }
    }
}

/**
 * One selectable tile in the fasting pickers (timer style, intensity): a small picture, a title and
 * one line on what it does. The chosen one lights up gold, like the feedback screen's topic tiles.
 */
@Composable
internal fun FastingChoiceTile(
    selected: Boolean,
    title: String,
    blurb: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    art: @Composable () -> Unit
) {
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp)
    Column(
        modifier = modifier
            .then(
                if (selected) Modifier.accentGlass(com.fitpal.app.ui.theme.GoldLight, shape)
                else Modifier.glassSoft(shape)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        art()
        Spacer(Modifier.height(6.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) com.fitpal.app.ui.theme.GoldLight else com.fitpal.app.ui.theme.Cream
        )
        Spacer(Modifier.height(2.dp))
        Text(
            blurb,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

/**
 * Food rules: per-category daily calorie caps (dessert / fried & fast food / sugary drinks). Each is
 * a card — enable it, set the cap, and choose whether to be warned before logging and notified when
 * you pass it. An optional "what counts" note tunes the AI's judgement to your own idea of the food.
 */
@Composable
private fun DietaryRulesSection(viewModel: SettingsViewModel) {
    val rules by viewModel.dietaryRules.collectAsStateWithLifecycle()
    Text(
        "Set a daily calorie limit for a kind of food. FitPal quietly flags it on Home as you get " +
            "close, asks before logging once you're near or over, and sends one reminder when you pass " +
            "it. What counts is judged by the quick AI, with an offline word-match as a fallback.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    rules.forEach { rule -> DietaryRuleCard(rule, viewModel) }
}

@Composable
private fun DietaryRuleCard(rule: com.fitpal.app.domain.model.DietaryRule, viewModel: SettingsViewModel) {
    val kind = rule.kind
    Box(modifier = Modifier.fillMaxWidth().glass()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(kind.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(kind.blurb, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(12.dp))
                FpSwitch(checked = rule.enabled, onCheckedChange = { viewModel.setDietaryRuleEnabled(kind, it) })
            }

            if (rule.enabled) {
                Spacer(Modifier.height(12.dp))
                var limitText by remember(kind) { mutableStateOf(rule.dailyLimitKcal.toString()) }
                OutlinedTextField(
                    value = limitText,
                    onValueChange = { t ->
                        limitText = t.filter { it.isDigit() }.take(5)
                        viewModel.setDietaryRuleLimit(kind, limitText.toIntOrNull() ?: 0)
                    },
                    label = { Text("Daily limit (kcal)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(10.dp))
                var defText by remember(kind) { mutableStateOf(rule.definition) }
                OutlinedTextField(
                    value = defText,
                    onValueChange = { defText = it; viewModel.setDietaryRuleDefinition(kind, it) },
                    label = { Text("What counts (optional)") },
                    placeholder = { Text(dietaryDefinitionHint(kind)) },
                    modifier = Modifier.fillMaxWidth()
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Ask before logging", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Once you're near or over, confirm before adding a matching food.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    FpSwitch(checked = rule.warnOnLog, onCheckedChange = { viewModel.setDietaryRuleWarn(kind, it) })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Notify when I pass it", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                        Text(
                            "A single reminder the moment you go over for the day.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    FpSwitch(checked = rule.notify, onCheckedChange = { viewModel.setDietaryRuleNotify(kind, it) })
                }
            }
        }
    }
}

/** Placeholder hint for a rule's "what counts" note. */
private fun dietaryDefinitionHint(kind: com.fitpal.app.domain.model.DietaryRuleKind): String = when (kind) {
    com.fitpal.app.domain.model.DietaryRuleKind.DESSERT -> "e.g. fruit never counts; protein bars do"
    com.fitpal.app.domain.model.DietaryRuleKind.FRIED -> "e.g. air-fried is fine; count crisps"
    com.fitpal.app.domain.model.DietaryRuleKind.SUGARY_DRINK -> "e.g. diet soda doesn't count; count sweet lattes"
}

@Composable
private fun HomeDisplaySection(viewModel: SettingsViewModel) {
    val compactEmptyMeals by viewModel.compactEmptyMeals.collectAsStateWithLifecycle()
    Box(modifier = Modifier.fillMaxWidth().glass()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Compact empty meals", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Shrink empty Breakfast/Lunch/Dinner/Snack panels to a slim add row on Home.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(12.dp))
                FpSwitch(checked = compactEmptyMeals, onCheckedChange = { viewModel.setCompactEmptyMeals(it) })
            }
        }
    }
}

/**
 * Update check for this sideloaded build. FitPal isn't on the Play Store, so it watches its own
 * GitHub releases. Android never allows a silent install, so even "auto update" ends at the
 * system's own confirm screen — the toggle just removes the in-app tap before it.
 */
@Composable
private fun UpdatesSection(viewModel: SettingsViewModel) {
    val state by viewModel.updateState.collectAsStateWithLifecycle()
    val autoCheck by viewModel.autoCheckUpdates.collectAsStateWithLifecycle()
    val autoInstall by viewModel.autoInstallUpdates.collectAsStateWithLifecycle()
    val busy = state.phase == com.fitpal.app.update.UpdatePhase.CHECKING ||
        state.phase == com.fitpal.app.update.UpdatePhase.DOWNLOADING_PHONE ||
        state.phase == com.fitpal.app.update.UpdatePhase.DOWNLOADING_WATCH ||
        state.phase == com.fitpal.app.update.UpdatePhase.SENDING_WATCH

    Box(modifier = Modifier.fillMaxWidth().glass()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("App updates", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "You're on ${state.currentVersion}" +
                    (state.watchVersion?.let { " · watch on $it" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(12.dp))
            when (state.phase) {
                com.fitpal.app.update.UpdatePhase.CHECKING ->
                    UpdateProgressRow("Checking GitHub…", null)

                com.fitpal.app.update.UpdatePhase.DOWNLOADING_PHONE ->
                    UpdateProgressRow("Downloading update…", state.progress)

                com.fitpal.app.update.UpdatePhase.DOWNLOADING_WATCH ->
                    UpdateProgressRow("Downloading watch update…", state.progress)

                com.fitpal.app.update.UpdatePhase.SENDING_WATCH ->
                    UpdateProgressRow("Sending to your watch…", state.progress)

                com.fitpal.app.update.UpdatePhase.UP_TO_DATE -> Text(
                    "You're on the latest version ✓",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )

                com.fitpal.app.update.UpdatePhase.WATCH_SENT -> Text(
                    "Sent to your watch — tap the notification on the watch to install it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )

                com.fitpal.app.update.UpdatePhase.READY_PHONE -> Text(
                    "Downloaded — finish in the installer Android opened. If you dismissed it, tap Install again.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )

                com.fitpal.app.update.UpdatePhase.FAILED -> Text(
                    state.message ?: "Something went wrong.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )

                else -> state.available?.let { u ->
                    Text(
                        "FitPal ${u.version} is available.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            state.available?.let { u ->
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (u.phoneApkUrl != null) {
                        OutlinedButton(
                            onClick = {
                                if (state.phase == com.fitpal.app.update.UpdatePhase.READY_PHONE) {
                                    viewModel.installDownloadedUpdate()
                                } else viewModel.downloadAndInstallUpdate()
                            },
                            enabled = !busy,
                            modifier = Modifier.weight(1f)
                        ) { Text("Install ${u.version}") }
                    }
                    if (state.watchNeedsUpdate) {
                        OutlinedButton(
                            onClick = { viewModel.updateWatchApp() },
                            enabled = !busy && state.watchConnected,
                            modifier = Modifier.weight(1f)
                        ) { Text("Update watch") }
                    }
                }
                if (u.releaseNotes.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    MarkdownText(
                        markdown = u.releaseNotes.lineSequence().take(10).joinToString("\n").trim(),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = { viewModel.checkForUpdates() }, enabled = !busy) {
                Text(if (state.phase == com.fitpal.app.update.UpdatePhase.CHECKING) "Checking…" else "Check for updates")
            }

            Spacer(Modifier.height(4.dp))
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Check automatically", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Look for a new version once a day.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FpSwitch(checked = autoCheck, onCheckedChange = { viewModel.setAutoCheckUpdates(it) })
            }
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Download automatically", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Fetch the update as soon as it's found and jump straight to the installer. " +
                            "Android still asks you to confirm — nothing installs on its own.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FpSwitch(
                    checked = autoInstall,
                    enabled = autoCheck,
                    onCheckedChange = { viewModel.setAutoInstallUpdates(it) }
                )
            }
        }
    }
}

@Composable
private fun UpdateProgressRow(label: String, progress: Float?) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text(label, style = MaterialTheme.typography.bodyMedium)
        }
        if (progress != null) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun DataSection(viewModel: SettingsViewModel) {
    val dataMessage by viewModel.dataMessage.collectAsStateWithLifecycle()
    val hiddenFoods by viewModel.hiddenFoodIds.collectAsStateWithLifecycle()
    var showClearConfirm by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> uri?.let(viewModel::exportData) }
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let(viewModel::importData) }

    Box(modifier = Modifier.fillMaxWidth().glass()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Your data", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Back up your meals, weights, steps, exercises and trail progress — plus your look, screen layouts and bottom bar — or restore from a backup. The downloaded food database and the app icon aren't included.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { exportLauncher.launch("fitpal-backup.json") }, modifier = Modifier.weight(1f)) { Text("Export") }
                OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json")) }, modifier = Modifier.weight(1f)) { Text("Import") }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { showClearConfirm = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Clear all data", color = MaterialTheme.colorScheme.error)
            }
            if (hiddenFoods.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { viewModel.restoreHiddenFoods() }, modifier = Modifier.fillMaxWidth()) {
                    Text("Restore ${hiddenFoods.size} hidden food" + if (hiddenFoods.size == 1) "" else "s")
                }
            }
            dataMessage?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    if (showClearConfirm) {
        FpAlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Clear all data?") },
            text = { Text("This permanently deletes all your logged meals, weights, steps, exercises, trail progress and saved foods. Your downloaded food database stays. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = { showClearConfirm = false; viewModel.clearData() }) {
                    Text("Delete everything", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { showClearConfirm = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun AboutSection(viewModel: SettingsViewModel, onReplayIntro: () -> Unit) {
    val onlineAiEnabled by viewModel.onlineAiEnabled.collectAsStateWithLifecycle()
    val geminiApiKey by viewModel.geminiApiKey.collectAsStateWithLifecycle()
    Box(modifier = Modifier.fillMaxWidth().glass()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("About", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            SettingRow(label = "App", value = "FitPal")
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            SettingRow(label = "Version", value = com.fitpal.app.BuildConfig.VERSION_NAME)
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            SettingRow(
                label = "Mode",
                value = if (onlineAiEnabled && !geminiApiKey.isNullOrBlank()) "Online + offline fallback" else "Fully offline"
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onReplayIntro, modifier = Modifier.fillMaxWidth()) {
                Text("Replay the intro")
            }
            Text(
                "Walks through what FitPal does again, starting from your current settings — nothing is reset.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}

/**
 * The caffeine tracker: on/off, the daily limit, and how fast this person clears caffeine (its
 * half-life) — which is what "still in your body" is worked out from. Shown in the drawer on Home's
 * main card.
 */
@Composable
private fun CaffeineSection(viewModel: SettingsViewModel) {
    val s by viewModel.caffeineSettings.collectAsStateWithLifecycle()
    Box(modifier = Modifier.fillMaxWidth().glass()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Caffeine tracker", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "See how much caffeine is still in your body, today's total, and roughly when it'll " +
                            "be low enough not to get in the way of sleep. It shows on Home and has its own page.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(12.dp))
                FpSwitch(checked = s.enabled, onCheckedChange = { viewModel.setCaffeineEnabled(it) })
            }

            if (s.enabled) {
                Spacer(Modifier.height(12.dp))
                var limitText by remember { mutableStateOf(s.dailyLimitMg.toString()) }
                OutlinedTextField(
                    value = limitText,
                    onValueChange = { t ->
                        limitText = t.filter { it.isDigit() }.take(4)
                        limitText.toIntOrNull()?.let(viewModel::setCaffeineDailyLimit)
                    },
                    label = { Text("Daily limit") },
                    suffix = { Text("mg") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "400 mg a day is the usual limit for healthy adults — about four cups of brewed coffee. " +
                        "Less if you're pregnant or sensitive to it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                Text("How fast you clear it", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                val speeds = listOf(3f, 5f, 7f)
                val selected = speeds.indices.minByOrNull { kotlin.math.abs(speeds[it] - s.halfLifeHours) } ?: 1
                com.fitpal.app.ui.component.SegmentedPills(
                    labels = listOf("Fast · 3 h", "Average · 5 h", "Slow · 7 h"),
                    selectedIndex = selected,
                    accent = com.fitpal.app.ui.theme.GoldLight,
                    onSelect = { viewModel.setCaffeineHalfLife(speeds[it]) }
                )
                Text(
                    "The time your body takes to clear half of it. About 5 hours for most people — faster if " +
                        "you smoke, slower in pregnancy, on some medicines, or if an afternoon coffee still " +
                        "keeps you up.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                Text("Where the numbers come from", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    "The AI estimates caffeine for your photos and descriptions. Foods from the database, " +
                        "barcodes and your collection get a quick one-time check (with the quick models from " +
                        "AI settings), saved per food so each one is only checked once. Offline, coffee, tea, " +
                        "colas and energy drinks use typical values until that check runs.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

// ======================== SHARED HELPERS ========================

/** A model id field with its own inline "Test" button + result, for testing each model alone. */
@Composable
private fun ModelFieldWithTest(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    onTest: () -> Unit,
    testing: Boolean,
    status: String?,
    enabled: Boolean
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(value = value, onValueChange = onValueChange, label = { Text(label) }, singleLine = true, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        OutlinedButton(onClick = onTest, enabled = enabled && value.isNotBlank() && !testing) {
            if (testing) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp) else Text("Test")
        }
    }
    status?.let {
        Text(
            text = it,
            style = MaterialTheme.typography.bodySmall,
            color = if (it.startsWith("✓")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 2.dp, start = 4.dp)
        )
    }
}

/**
 * A self-contained preset list editor: lists each preset with edit/remove, plus a
 * row to add a new one (or save the one being edited). Reused for meals (g) & drinks (ml).
 */
@Composable
private fun PresetEditorCard(
    title: String,
    description: String,
    unit: String,
    presets: List<ServingPreset>,
    onAdd: (String, Float) -> Unit,
    onUpdate: (Int, String, Float) -> Unit,
    onRemove: (ServingPreset) -> Unit
) {
    var newLabel by remember { mutableStateOf("") }
    var newAmount by remember { mutableStateOf("") }
    var editingIndex by remember { mutableStateOf<Int?>(null) }

    Box(modifier = Modifier.fillMaxWidth().glass()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))

            presets.forEachIndexed { index, preset ->
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(preset.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Text("${preset.grams.toInt()} $unit", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    IconButton(onClick = { editingIndex = index; newLabel = preset.label; newAmount = preset.grams.toInt().toString() }) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit ${preset.label}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { onRemove(preset) }) {
                        Icon(Icons.Default.Close, contentDescription = "Remove ${preset.label}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(value = newLabel, onValueChange = { newLabel = it }, label = { Text("Name") }, modifier = Modifier.weight(1f), singleLine = true)
                Spacer(Modifier.width(8.dp))
                OutlinedTextField(
                    value = newAmount,
                    onValueChange = { newAmount = it },
                    label = { Text(unit) },
                    modifier = Modifier.width(90.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
                IconButton(onClick = {
                    val amount = newAmount.toFloatOrNull() ?: 0f
                    val idx = editingIndex
                    if (idx == null) onAdd(newLabel, amount) else onUpdate(idx, newLabel, amount)
                    newLabel = ""; newAmount = ""; editingIndex = null
                }) {
                    Icon(
                        if (editingIndex == null) Icons.Default.Add else Icons.Default.Check,
                        contentDescription = if (editingIndex == null) "Add preset" else "Save preset",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
        Text(text = value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
