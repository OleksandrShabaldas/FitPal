package com.fitpal.app.ui.screen.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.net.Uri
import com.fitpal.app.data.DataManager
import com.fitpal.app.data.repository.SettingsRepository
import com.fitpal.app.data.repository.StepRepository
import com.fitpal.app.data.repository.WeightRepository
import com.fitpal.app.domain.model.FitnessGoal
import com.fitpal.app.domain.model.ServingPreset
import com.fitpal.app.domain.model.Sex
import com.fitpal.app.domain.model.UserProfile
import com.fitpal.app.ml.GeminiClient
import com.fitpal.app.ml.NetworkMonitor
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val stepRepository: StepRepository,
    private val weightRepository: WeightRepository,
    private val dataManager: DataManager,
    private val geminiClient: GeminiClient,
    private val networkMonitor: NetworkMonitor,
    private val reminderManager: com.fitpal.app.reminder.ReminderManager,
    private val watchLink: com.fitpal.app.wear.WatchLink,
    private val updateManager: com.fitpal.app.update.UpdateManager,
    private val mealRepository: com.fitpal.app.data.repository.MealRepository,
    private val featureSwitches: com.fitpal.app.data.repository.FeatureSwitches
) : ViewModel() {

    // ---- Optional features (Settings → Features, docs/redesign/06) ----
    val featuresOn: StateFlow<Set<com.fitpal.app.domain.model.Feature>> = featureSwitches.on
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5000),
            com.fitpal.app.domain.model.Feature.entries.filter { featureSwitches.isOn(it) }.toSet())
    fun featureSetup(): com.fitpal.app.domain.model.FeatureSetup = featureSwitches.current()
    fun turnFeatureOn(feature: com.fitpal.app.domain.model.Feature, setup: com.fitpal.app.domain.model.FeatureSetup) =
        featureSwitches.turnOn(feature, setup)
    fun turnFeatureOff(feature: com.fitpal.app.domain.model.Feature) = featureSwitches.turnOff(feature)
    val trailEnabled: StateFlow<Boolean> = settingsRepository.trailEnabled
    val clock24h: StateFlow<Boolean?> = settingsRepository.clock24h
    fun setClock24h(on: Boolean) = settingsRepository.setClock24h(on)
    val foodProfile: StateFlow<com.fitpal.app.domain.model.FoodProfile> = settingsRepository.foodProfile

    // ---- Caffeine tracker ----
    val caffeineSettings: StateFlow<com.fitpal.app.domain.CaffeineSettings> = settingsRepository.caffeineSettings

    fun setCaffeineEnabled(enabled: Boolean) {
        settingsRepository.setCaffeineEnabled(enabled)
        // Check the last two days' drinks right away, so "in your body now" is right from the start.
        if (enabled) viewModelScope.launch { runCatching { mealRepository.backfillCaffeine() } }
    }

    fun setCaffeineDailyLimit(mg: Int) = settingsRepository.setCaffeineDailyLimit(mg)
    fun setCaffeineHalfLife(hours: Float) = settingsRepository.setCaffeineHalfLife(hours)

    // ---- Your drinks (the caffeine planner's list) ----
    val caffeineDrinks: StateFlow<List<com.fitpal.app.domain.CaffeinePreset>> = settingsRepository.caffeineDrinks

    /** The two rows of meal tags (Settings → Logging & meal times → Situation tags, 2.18). */
    val tagSettings: StateFlow<com.fitpal.app.domain.model.TagSettings> = settingsRepository.tagSettings
    fun setTagSettings(value: com.fitpal.app.domain.model.TagSettings) = settingsRepository.setTagSettings(value)

    /** Adds a drink, or replaces the one with the same name. */
    fun addCaffeineDrink(drink: com.fitpal.app.domain.CaffeinePreset) =
        settingsRepository.setCaffeineDrinks(caffeineDrinks.value.filterNot { it.label.equals(drink.label, ignoreCase = true) } + drink)

    /** Saves an edited drink in place of [oldLabel]; a rename carries its star along. */
    fun replaceCaffeineDrink(oldLabel: String, drink: com.fitpal.app.domain.CaffeinePreset) {
        val rest = caffeineDrinks.value.filterNot { it.label.equals(oldLabel, ignoreCase = true) || it.label.equals(drink.label, ignoreCase = true) }
        settingsRepository.setCaffeineDrinks(rest + drink)
        if (!oldLabel.equals(drink.label, ignoreCase = true)) {
            settingsRepository.setCaffeineQuickDrinks(
                settingsRepository.caffeineQuickDrinks.value.map { if (it.equals(oldLabel, ignoreCase = true)) drink.label else it }
            )
        }
    }

    /** Removes a drink (never the last one) and its star. */
    fun removeCaffeineDrink(label: String) {
        val rest = caffeineDrinks.value.filterNot { it.label.equals(label, ignoreCase = true) }
        if (rest.isEmpty()) return
        settingsRepository.setCaffeineDrinks(rest)
        settingsRepository.setCaffeineQuickDrinks(settingsRepository.caffeineQuickDrinks.value.filterNot { it.equals(label, ignoreCase = true) })
    }

    fun resetCaffeineDrinks() {
        settingsRepository.setCaffeineDrinks(com.fitpal.app.domain.Caffeine.DEFAULT_DRINKS)
        settingsRepository.setCaffeineQuickDrinks(com.fitpal.app.domain.Caffeine.DEFAULT_QUICK_DRINKS)
    }

    // ---- App updates (GitHub releases; this build is sideloaded) ----
    val updateState: StateFlow<com.fitpal.app.update.UpdateUiState> = updateManager.state
    val autoCheckUpdates: StateFlow<Boolean> = settingsRepository.autoCheckUpdates
    val autoInstallUpdates: StateFlow<Boolean> = settingsRepository.autoInstallUpdates

    fun checkForUpdates() = updateManager.check(userInitiated = true)
    fun downloadAndInstallUpdate() = updateManager.downloadAndInstallPhone()
    fun installDownloadedUpdate() = updateManager.installDownloadedPhoneApk()
    fun updateWatchApp() = updateManager.updateWatch()
    fun dismissUpdate() = updateManager.dismiss()
    fun setAutoCheckUpdates(enabled: Boolean) = settingsRepository.setAutoCheckUpdates(enabled)
    fun setAutoInstallUpdates(enabled: Boolean) = settingsRepository.setAutoInstallUpdates(enabled)

    // ---- Daily reminder ----
    val reminderEnabled: StateFlow<Boolean> = settingsRepository.reminderEnabled
    val reminderMinutes: StateFlow<Int> = settingsRepository.reminderMinutes
    fun setReminderEnabled(enabled: Boolean) = reminderManager.setEnabled(enabled)
    fun setReminderTime(minutesSinceMidnight: Int) = reminderManager.setTime(minutesSinceMidnight)

    // ---- Meal / weigh-in / AI-overview reminders (keyed by ReminderKind) ----
    val reminders: StateFlow<Map<String, com.fitpal.app.domain.model.ReminderState>> = settingsRepository.reminders
    fun setReminder(kind: com.fitpal.app.domain.model.ReminderKind, enabled: Boolean, minutes: Int) =
        reminderManager.setReminder(kind, enabled, minutes)

    // ---- "Your new habit" notifications (spec 21) ----
    val habitMorningLine: StateFlow<Boolean> = settingsRepository.habitMorningLine
    val habitBeforeMeal: StateFlow<Boolean> = settingsRepository.habitBeforeMeal
    fun setHabitMorningLine(on: Boolean) { settingsRepository.setHabitMorningLine(on); reminderManager.reschedule() }
    fun setHabitBeforeMeal(on: Boolean) { settingsRepository.setHabitBeforeMeal(on); reminderManager.reschedule() }

    // ---- Weigh-in only on home Wi-Fi (spec 20 §3) ----
    val weighInWifiOnly: StateFlow<Boolean> = settingsRepository.weighInWifiOnly
    val weighInWifiSsid: StateFlow<String?> = settingsRepository.weighInWifiSsid

    fun setWeighInWifi(on: Boolean, ssid: String? = settingsRepository.weighInWifiSsid.value) {
        settingsRepository.setWeighInWifi(on, ssid)
        reminderManager.reschedule()
    }

    fun setReminderDays(kind: com.fitpal.app.domain.model.ReminderKind, days: Set<java.time.DayOfWeek>) =
        reminderManager.setReminderDays(kind, days)

    /** Whether exact alarms are currently permitted (drives the "Background reliability" prompt). */
    fun canScheduleExactAlarms(): Boolean = reminderManager.canScheduleExactAlarms()
    /** Re-apply the schedule (e.g. after the user grants the exact-alarm permission). */
    fun rescheduleReminders() = reminderManager.reschedule()

    // ---- Meal time windows (which meal a logged food falls into) ----
    // Step goal: 0 = automatic (recent average + 10%).
    val stepGoalManual: StateFlow<Int> = settingsRepository.stepGoalManual
    val stepGoalAuto: StateFlow<Int> = settingsRepository.stepGoalAuto
    fun setStepGoalManual(steps: Int) = settingsRepository.setStepGoalManual(steps)

    // Your day: when it starts and ends (water's pace, and later caffeine's bedtime check).
    val wakeMinutes: StateFlow<Int> = settingsRepository.wakeMinutes
    val bedMinutes: StateFlow<Int> = settingsRepository.bedMinutes
    fun setWakeMinutes(m: Int) = settingsRepository.setWakeMinutes(m)
    fun setBedMinutes(m: Int) = settingsRepository.setBedMinutes(m)

    // Water goal: 0 = automatic (~35 ml per kg).
    val waterGoalOverride: StateFlow<Int> = settingsRepository.waterGoalOverrideMl
    val waterPresets: StateFlow<List<Int>> = settingsRepository.waterPresets
    fun setWaterGoal(ml: Int) = settingsRepository.setWaterGoalOverrideMl(ml)

    val mealWindows: StateFlow<com.fitpal.app.domain.model.MealWindows> = settingsRepository.mealWindows
    fun setMealWindows(w: com.fitpal.app.domain.model.MealWindows) = settingsRepository.setMealWindows(w)

    // ---- Intermittent fasting (eating window + log warning + notifications) ----
    val fastingSchedule: StateFlow<com.fitpal.app.domain.model.FastingSchedule> = settingsRepository.fastingSchedule
    // Any change to the window or the enable/notify flags re-arms the fasting alarms.
    fun setFastingEnabled(enabled: Boolean) { settingsRepository.setFastingEnabled(enabled); reminderManager.reschedule() }
    fun setFastingWindow(eatStartMin: Int, eatEndMin: Int) { settingsRepository.setFastingWindow(eatStartMin, eatEndMin); reminderManager.reschedule() }
    fun setFastingWarnOnLog(warn: Boolean) = settingsRepository.setFastingWarnOnLog(warn)
    fun setFastingNotify(notify: Boolean) { settingsRepository.setFastingNotify(notify); reminderManager.reschedule() }
    fun setFastingIntensity(intensity: com.fitpal.app.domain.model.FastingIntensity) = settingsRepository.setFastingIntensity(intensity)
    fun setFastingStyle(style: com.fitpal.app.domain.model.FastingStyle) = settingsRepository.setFastingStyle(style)
    fun setFastingDrinkRule(rule: com.fitpal.app.domain.model.FastingDrinkRule) = settingsRepository.setFastingDrinkRule(rule)

    // ---- Layout: the bottom bar and presets ----
    val navConfig: StateFlow<com.fitpal.app.domain.model.NavConfig> = settingsRepository.navConfig
    fun setNavConfig(config: com.fitpal.app.domain.model.NavConfig) = settingsRepository.setNavConfig(config)

    // ---- Trackers on Home (docs/redesign/05): where each shows, the strip's style and its "bigger" pick ----
    val homeLayout: StateFlow<List<com.fitpal.app.domain.model.ResolvedCard>> = settingsRepository.widgetLayouts
        .map { com.fitpal.app.domain.model.ScreenWidgets.resolveCards(com.fitpal.app.domain.model.ScreenWidgets.HOME, it[com.fitpal.app.domain.model.ScreenWidgets.HOME].orEmpty()) }
        .stateIn(
            viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5000),
            com.fitpal.app.domain.model.ScreenWidgets.resolveCards(
                com.fitpal.app.domain.model.ScreenWidgets.HOME,
                settingsRepository.widgetLayouts.value[com.fitpal.app.domain.model.ScreenWidgets.HOME].orEmpty()
            )
        )
    val homeStripBigger: StateFlow<String?> = settingsRepository.homeStripBigger
    fun setHomeStripBigger(key: String?) = settingsRepository.setHomeStripBigger(key)

    private fun editHome(change: (List<com.fitpal.app.domain.model.WidgetSetting>) -> List<com.fitpal.app.domain.model.WidgetSetting>) {
        val home = com.fitpal.app.domain.model.ScreenWidgets.HOME
        val current = com.fitpal.app.domain.model.ScreenWidgets.resolve(
            settingsRepository.widgetLayouts.value[home].orEmpty(), com.fitpal.app.domain.model.ScreenWidgets.defaultsFor(home)
        )
        settingsRepository.setWidgetLayout(home, change(current))
    }

    fun setTrackerPlacement(key: String, placement: com.fitpal.app.domain.model.TrackerPlacement) =
        editHome { com.fitpal.app.domain.model.LayoutEdits.place(it, key, placement) }

    /** "rings" or "numbers"; also puts the strip back on Home if it was hidden. */
    fun setStripStyle(variant: String) = editHome { l ->
        com.fitpal.app.domain.model.LayoutEdits.update(l, com.fitpal.app.domain.model.ScreenWidgets.STRIP) { it.copy(variant = variant, enabled = true) }
    }

    fun applyLayoutPreset(preset: com.fitpal.app.domain.model.LayoutPreset) {
        settingsRepository.setWidgetLayout(com.fitpal.app.domain.model.ScreenWidgets.HOME, preset.home())
        settingsRepository.setWidgetLayout(com.fitpal.app.domain.model.ScreenWidgets.ADD_FOOD, preset.addFood())
        settingsRepository.setNavConfig(preset.nav())
    }

    // ---- Appearance ----
    val appearance: StateFlow<com.fitpal.app.ui.theme.Appearance> = settingsRepository.appearance
    fun updateAppearance(change: (com.fitpal.app.ui.theme.Appearance) -> com.fitpal.app.ui.theme.Appearance) =
        settingsRepository.updateAppearance(change)

    // ---- Foods hidden from database search ----
    val hiddenFoodIds: StateFlow<Set<String>> = settingsRepository.hiddenFoodIds
    fun restoreHiddenFoods() = settingsRepository.restoreAllHiddenFoods()

    // ---- Per-macro target presets ----
    val macroSelection: StateFlow<com.fitpal.app.domain.MacroSelection> = settingsRepository.macroSelection
    fun setMacroTarget(macro: com.fitpal.app.domain.Macro, key: String) = settingsRepository.setMacroTarget(macro, key)

    val dailyCalorieGoal: StateFlow<Int> = settingsRepository.dailyCalorieGoal
    val mealPresets: StateFlow<List<ServingPreset>> = settingsRepository.mealPresets
    val drinkPresets: StateFlow<List<ServingPreset>> = settingsRepository.drinkPresets
    val userProfile: StateFlow<UserProfile> = settingsRepository.userProfile
    val stepCalorieReductionPercent: StateFlow<Int> = settingsRepository.stepCalorieReductionPercent

    // ---- Calistapp bridge ----
    val calistappSyncEnabled: StateFlow<Boolean> = settingsRepository.calistappSyncEnabled
    fun setCalistappSyncEnabled(enabled: Boolean) = settingsRepository.setCalistappSyncEnabled(enabled)

    /** Latest weight — shown in Profile & goals so setup includes the number targets need most. */
    val latestWeight: StateFlow<com.fitpal.app.data.local.entity.WeightEntryEntity?> =
        weightRepository.getLatest()
            .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5000), null)

    fun logWeight(kg: Float) {
        viewModelScope.launch { weightRepository.logWeight(kg) }
    }

    // ---- Home display ----
    val compactEmptyMeals: StateFlow<Boolean> = settingsRepository.compactEmptyMeals
    fun setCompactEmptyMeals(enabled: Boolean) = settingsRepository.setCompactEmptyMeals(enabled)

    // ---- Online AI (Gemini) ----
    val geminiApiKey: StateFlow<String?> = settingsRepository.geminiApiKey
    val onlineAiEnabled: StateFlow<Boolean> = settingsRepository.onlineAiEnabled
    val geminiModel: StateFlow<String> = settingsRepository.geminiModel
    val geminiModel2: StateFlow<String> = settingsRepository.geminiModel2
    val geminiModel3: StateFlow<String> = settingsRepository.geminiModel3

    fun setGeminiApiKey(token: String) {
        settingsRepository.setGeminiApiKey(token)
    }

    fun setOnlineAiEnabled(enabled: Boolean) {
        settingsRepository.setOnlineAiEnabled(enabled)
    }

    fun setGeminiModel(model: String) {
        settingsRepository.setGeminiModel(model)
    }

    fun setGeminiModel2(model: String) {
        settingsRepository.setGeminiModel2(model)
    }

    fun setGeminiModel3(model: String) {
        settingsRepository.setGeminiModel3(model)
    }

    // ---- Fast models for the dietary-rule check (a separate, cheap trio) ----
    val fastModel: StateFlow<String> = settingsRepository.fastModel
    val fastModel2: StateFlow<String> = settingsRepository.fastModel2
    val fastModel3: StateFlow<String> = settingsRepository.fastModel3
    fun setFastModel(model: String) = settingsRepository.setFastModel(model)
    fun setFastModel2(model: String) = settingsRepository.setFastModel2(model)
    fun setFastModel3(model: String) = settingsRepository.setFastModel3(model)

    // ---- Dietary rules (dessert / fried / sugary-drink daily calorie caps) ----
    val dietaryRules: StateFlow<List<com.fitpal.app.domain.model.DietaryRule>> = settingsRepository.dietaryRules
    fun setDietaryRuleEnabled(kind: com.fitpal.app.domain.model.DietaryRuleKind, enabled: Boolean) =
        settingsRepository.setDietaryRuleEnabled(kind, enabled)
    fun setDietaryRuleLimit(kind: com.fitpal.app.domain.model.DietaryRuleKind, kcal: Int) =
        settingsRepository.setDietaryRuleLimit(kind, kcal)
    fun setDietaryRuleWarn(kind: com.fitpal.app.domain.model.DietaryRuleKind, warn: Boolean) =
        settingsRepository.setDietaryRuleWarn(kind, warn)
    fun setDietaryRuleNotify(kind: com.fitpal.app.domain.model.DietaryRuleKind, notify: Boolean) =
        settingsRepository.setDietaryRuleNotify(kind, notify)
    fun setDietaryRuleDefinition(kind: com.fitpal.app.domain.model.DietaryRuleKind, text: String) =
        settingsRepository.setDietaryRuleDefinition(kind, text)

    // ---- Personal context / limitations for AI overviews ----
    val personalContext: StateFlow<String> = settingsRepository.personalContext
    fun setPersonalContext(value: String) = settingsRepository.setPersonalContext(value)

    // ---- Wear OS watch link ----

    private val _watchStatus = MutableStateFlow(com.fitpal.app.wear.WatchStatus())
    val watchStatus: StateFlow<com.fitpal.app.wear.WatchStatus> = _watchStatus

    private val _watchChecking = MutableStateFlow(false)
    val watchChecking: StateFlow<Boolean> = _watchChecking

    /** Refresh the "is my watch connected" indicator. */
    fun refreshWatchStatus() {
        viewModelScope.launch {
            _watchChecking.value = true
            _watchStatus.value = watchLink.status()
            _watchChecking.value = false
        }
    }

    /** Re-check the link and push today's numbers to the watch now. */
    fun reconnectWatch() {
        viewModelScope.launch {
            _watchChecking.value = true
            _watchStatus.value = watchLink.reconnectAndPush()
            _watchChecking.value = false
        }
    }

    // ---- Online AI connection test (diagnostics) ----

    private val _onlineTesting = MutableStateFlow(false)
    val onlineTesting: StateFlow<Boolean> = _onlineTesting

    private val _onlineTestStatus = MutableStateFlow<String?>(null)
    val onlineTestStatus: StateFlow<String?> = _onlineTestStatus

    /**
     * Hit Gemini directly (bypassing the router) so we can see the REAL result instead of a
     * silent fallback: a green "Connected" or the exact error (bad model id, invalid key, …).
     * Also reports whether the device looks online and whether today's quota flag is set, which
     * are the other two reasons real analysis would quietly use the on-device model.
     */
    fun testOnlineConnection() {
        viewModelScope.launch {
            _onlineTesting.value = true
            _onlineTestStatus.value = null
            val online = networkMonitor.isOnline()
            val models = settingsRepository.activeModels()
            if (models.isEmpty()) {
                _onlineTesting.value = false
                _onlineTestStatus.value = "No model set — add one in the Model field above."
                return@launch
            }
            // Test the primary AND both fallback models, reporting each separately.
            val report = StringBuilder()
            for (model in models) {
                val result = runCatching { geminiClient.pingModel(model) }
                result.fold(
                    onSuccess = { reply -> report.append("✓ $model — replied \"${reply.take(20)}\"\n") },
                    onFailure = { e -> report.append("✗ $model — ${e.message ?: "unknown error"}\n") }
                )
            }
            if (!online) report.append("Note: the phone looks offline, so live analysis will use on-device.\n")
            _onlineTesting.value = false
            _onlineTestStatus.value = report.toString().trim()
        }
    }

    // ---- Per-model connection test ----

    /** Which model id is currently being tested (null = none). */
    private val _modelTesting = MutableStateFlow<String?>(null)
    val modelTesting: StateFlow<String?> = _modelTesting

    /** Last test result per model id ("✓ …" / "✗ …"). */
    private val _modelTestStatus = MutableStateFlow<Map<String, String>>(emptyMap())
    val modelTestStatus: StateFlow<Map<String, String>> = _modelTestStatus

    /** Test a single model directly (its own button next to the field). */
    fun testModel(model: String) {
        val id = model.trim()
        if (id.isEmpty()) return
        viewModelScope.launch {
            _modelTesting.value = id
            _modelTestStatus.value = _modelTestStatus.value - id  // drop the stale result while testing
            val result = runCatching { geminiClient.pingModel(id) }
            _modelTesting.value = null
            _modelTestStatus.value = _modelTestStatus.value + (id to result.fold(
                onSuccess = { reply -> "✓ Connected — replied \"${reply.take(20)}\"" },
                onFailure = { e -> "✗ ${e.message ?: "failed"}" }
            ))
        }
    }

    fun setDailyCalorieGoal(value: Int) {
        settingsRepository.setDailyCalorieGoal(value)
    }

    fun setStepCalorieReductionPercent(value: Int) {
        settingsRepository.setStepCalorieReductionPercent(value)
    }

    // ---- Data export / import / clear ----

    private val _dataMessage = MutableStateFlow<String?>(null)
    val dataMessage: StateFlow<String?> = _dataMessage

    fun exportData(uri: Uri) {
        viewModelScope.launch {
            _dataMessage.value = if (dataManager.export(uri)) "Data exported" else "Export failed"
        }
    }

    fun importData(uri: Uri) {
        viewModelScope.launch {
            _dataMessage.value =
                if (dataManager.import(uri)) "Data imported — reopen the app to see everything" else "Import failed"
        }
    }

    fun clearData() {
        viewModelScope.launch {
            dataManager.clearUserData()
            _dataMessage.value = "All your data was cleared"
        }
    }

    // ---- Health Connect (Samsung Health steps) ----

    val healthConnectAvailable: Boolean = stepRepository.healthConnectAvailable()
    val healthConnectPermissions: Set<String> = stepRepository.healthConnectPermissions

    private val _healthConnected = MutableStateFlow(false)
    val healthConnected: StateFlow<Boolean> = _healthConnected

    private val _healthSyncMessage = MutableStateFlow<String?>(null)
    val healthSyncMessage: StateFlow<String?> = _healthSyncMessage

    init {
        refreshHealthConnect()
    }

    fun refreshHealthConnect() {
        viewModelScope.launch { _healthConnected.value = stepRepository.hasHealthConnectPermission() }
    }

    /** Called after the Health Connect permission dialog returns. */
    fun onHealthPermissionResult() {
        viewModelScope.launch {
            val granted = stepRepository.hasHealthConnectPermission()
            _healthConnected.value = granted
            if (granted) syncSteps()
        }
    }

    fun syncSteps() {
        viewModelScope.launch {
            val kg = weightRepository.getLatest().first()?.weightKg ?: 70f
            val n = stepRepository.syncFromHealthConnect(kg)
            _healthSyncMessage.value =
                if (n > 0) "Synced $n day${if (n == 1) "" else "s"} of steps"
                else "Connected — no step data found yet"
        }
    }

    fun setUserProfile(profile: UserProfile) {
        settingsRepository.setUserProfile(profile)
    }

    fun setSex(sex: Sex) {
        setUserProfile(userProfile.value.copy(sex = sex))
    }

    fun setAge(age: Int) {
        if (age in 10..120) setUserProfile(userProfile.value.copy(ageYears = age))
    }

    fun setHeight(cm: Float) {
        if (cm in 50f..300f) setUserProfile(userProfile.value.copy(heightCm = cm))
    }

    fun setFitnessGoal(goal: FitnessGoal) {
        setUserProfile(userProfile.value.copy(fitnessGoal = goal))
    }

    // --- Meal presets (grams) ---

    fun addMealPreset(label: String, grams: Float) {
        val clean = label.trim()
        if (clean.isEmpty() || grams <= 0f) return
        settingsRepository.setMealPresets(
            settingsRepository.mealPresets.value + ServingPreset(clean, grams)
        )
    }

    fun updateMealPreset(index: Int, label: String, grams: Float) {
        val clean = label.trim()
        if (clean.isEmpty() || grams <= 0f) return
        val list = settingsRepository.mealPresets.value.toMutableList()
        if (index in list.indices) {
            list[index] = ServingPreset(clean, grams)
            settingsRepository.setMealPresets(list)
        }
    }

    fun removeMealPreset(preset: ServingPreset) {
        settingsRepository.setMealPresets(settingsRepository.mealPresets.value - preset)
    }

    // --- Drink presets (millilitres) ---

    fun addDrinkPreset(label: String, ml: Float) {
        val clean = label.trim()
        if (clean.isEmpty() || ml <= 0f) return
        settingsRepository.setDrinkPresets(
            settingsRepository.drinkPresets.value + ServingPreset(clean, ml)
        )
    }

    fun updateDrinkPreset(index: Int, label: String, ml: Float) {
        val clean = label.trim()
        if (clean.isEmpty() || ml <= 0f) return
        val list = settingsRepository.drinkPresets.value.toMutableList()
        if (index in list.indices) {
            list[index] = ServingPreset(clean, ml)
            settingsRepository.setDrinkPresets(list)
        }
    }

    fun removeDrinkPreset(preset: ServingPreset) {
        settingsRepository.setDrinkPresets(settingsRepository.drinkPresets.value - preset)
    }
}
