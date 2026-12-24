package com.fitpal.app.data.repository

import android.content.Context
import com.fitpal.app.domain.model.FitnessGoal
import com.fitpal.app.domain.model.ServingPreset
import com.fitpal.app.domain.model.Sex
import com.fitpal.app.domain.model.UserProfile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Simple persisted app settings backed by SharedPreferences.
 * Exposes values as StateFlows so the UI updates immediately when they change.
 */
@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs = context.getSharedPreferences("fitpal_settings", Context.MODE_PRIVATE)

    // --- Daily calorie goal (manual override — 0 = use BMR-derived target) ---

    private val _dailyCalorieGoal = MutableStateFlow(
        prefs.getInt(KEY_CALORIE_GOAL, 0)
    )
    val dailyCalorieGoal: StateFlow<Int> = _dailyCalorieGoal

    fun setDailyCalorieGoal(value: Int) {
        val clamped = value.coerceIn(0, 20000)
        prefs.edit().putInt(KEY_CALORIE_GOAL, clamped).apply()
        _dailyCalorieGoal.value = clamped
    }

    // --- Step-calorie trim (compensate for trackers that over-count steps) ---
    // Stored as a percentage to shave off the raw step-calorie estimate (0–50%).

    private val _stepCalorieReductionPercent = MutableStateFlow(
        prefs.getInt(KEY_STEP_CAL_REDUCTION, 15)
    )
    val stepCalorieReductionPercent: StateFlow<Int> = _stepCalorieReductionPercent

    fun setStepCalorieReductionPercent(value: Int) {
        val clamped = value.coerceIn(0, 50)
        prefs.edit().putInt(KEY_STEP_CAL_REDUCTION, clamped).apply()
        _stepCalorieReductionPercent.value = clamped
    }

    // --- Calistapp bridge: whether FitPal wakes Calistapp to hand over steps ---

    private val _calistappSyncEnabled = MutableStateFlow(prefs.getBoolean(KEY_CALISTAPP_SYNC, true))
    /**
     * When on, FitPal nudges Calistapp (a silent broadcast) to pull the day's steps after each step
     * sync and once a day. Turning it off only stops the nudge — Calistapp can still pull on its own
     * schedule and the provider keeps serving it. On by default.
     */
    val calistappSyncEnabled: StateFlow<Boolean> = _calistappSyncEnabled

    fun setCalistappSyncEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CALISTAPP_SYNC, enabled).apply()
        _calistappSyncEnabled.value = enabled
    }

    // --- Steps last-synced time ---
    // When we last pulled Health Connect (epoch millis; 0 = never). Lets the UI show freshness, so
    // "synced" reads as "we checked Health Connect at HH:mm", not "Samsung Health is up to date".

    private val _stepsLastSyncedAt = MutableStateFlow(prefs.getLong(KEY_STEPS_SYNCED_AT, 0L))
    val stepsLastSyncedAt: StateFlow<Long> = _stepsLastSyncedAt

    fun setStepsLastSyncedAt(epochMillis: Long) {
        prefs.edit().putLong(KEY_STEPS_SYNCED_AT, epochMillis).apply()
        _stepsLastSyncedAt.value = epochMillis
    }

    // --- User Profile (body stats + goal) ---

    private val _userProfile = MutableStateFlow(loadProfile())
    val userProfile: StateFlow<UserProfile> = _userProfile

    fun setUserProfile(profile: UserProfile) {
        prefs.edit()
            .putString(KEY_SEX, profile.sex.name)
            .putInt(KEY_AGE, profile.ageYears)
            .putFloat(KEY_HEIGHT, profile.heightCm)
            .putString(KEY_FITNESS_GOAL, profile.fitnessGoal.name)
            .apply()
        _userProfile.value = profile
    }

    private fun loadProfile(): UserProfile = UserProfile(
        sex = Sex.fromString(prefs.getString(KEY_SEX, Sex.MALE.name) ?: Sex.MALE.name),
        ageYears = prefs.getInt(KEY_AGE, 25),
        heightCm = prefs.getFloat(KEY_HEIGHT, 175f),
        fitnessGoal = FitnessGoal.fromString(
            prefs.getString(KEY_FITNESS_GOAL, FitnessGoal.RECOMP.name) ?: FitnessGoal.RECOMP.name
        )
    )

    // --- Hugging Face token (used once to download the gated Gemma model) ---

    private val _hfToken = MutableStateFlow(prefs.getString(KEY_HF_TOKEN, null))
    val hfToken: StateFlow<String?> = _hfToken

    fun setHfToken(token: String) {
        val clean = token.trim()
        prefs.edit().putString(KEY_HF_TOKEN, clean).apply()
        _hfToken.value = clean.ifEmpty { null }
    }

    // --- Online AI (Gemini) — optional; falls back to the on-device model when off/unavailable ---

    private val _geminiApiKey = MutableStateFlow(prefs.getString(KEY_GEMINI_KEY, null))
    /** The user's own Gemini API key (pasted in Settings). Null/blank = online AI can't run. */
    val geminiApiKey: StateFlow<String?> = _geminiApiKey

    fun setGeminiApiKey(token: String) {
        val clean = token.trim()
        prefs.edit().putString(KEY_GEMINI_KEY, clean).apply()
        _geminiApiKey.value = clean.ifEmpty { null }
        // A fresh key deserves a fresh chance — clear any "out of quota" back-off.
        clearGeminiQuotaExhausted()
    }

    private val _onlineAiEnabled = MutableStateFlow(prefs.getBoolean(KEY_ONLINE_AI_ENABLED, true))
    /** Master switch for using the online model at all. On by default; the router still needs a key. */
    val onlineAiEnabled: StateFlow<Boolean> = _onlineAiEnabled

    fun setOnlineAiEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ONLINE_AI_ENABLED, enabled).apply()
        _onlineAiEnabled.value = enabled
    }

    // --- App updates (sideloaded builds check GitHub Releases) ---

    private val _autoCheckUpdates = MutableStateFlow(prefs.getBoolean(KEY_AUTO_CHECK_UPDATES, true))
    /** Look for a newer release once a day on app start. On by default. */
    val autoCheckUpdates: StateFlow<Boolean> = _autoCheckUpdates

    fun setAutoCheckUpdates(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_CHECK_UPDATES, enabled).apply()
        _autoCheckUpdates.value = enabled
    }

    private val _autoInstallUpdates = MutableStateFlow(prefs.getBoolean(KEY_AUTO_INSTALL_UPDATES, false))
    /**
     * Download a found update immediately and open the system installer, instead of waiting for
     * the user to tap Download. Android still shows its own confirm screen — nothing installs
     * silently — so this only removes the extra in-app tap.
     */
    val autoInstallUpdates: StateFlow<Boolean> = _autoInstallUpdates

    fun setAutoInstallUpdates(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_INSTALL_UPDATES, enabled).apply()
        _autoInstallUpdates.value = enabled
    }

    private val _lastUpdateCheck = MutableStateFlow(prefs.getLong(KEY_LAST_UPDATE_CHECK, 0L))
    val lastUpdateCheck: StateFlow<Long> = _lastUpdateCheck

    fun setLastUpdateCheck(timestamp: Long) {
        prefs.edit().putLong(KEY_LAST_UPDATE_CHECK, timestamp).apply()
        _lastUpdateCheck.value = timestamp
    }

    private val _skippedUpdateVersion = MutableStateFlow(prefs.getString(KEY_SKIPPED_UPDATE, "") ?: "")
    /** A version the user chose to skip — don't nag about this one again. */
    val skippedUpdateVersion: StateFlow<String> = _skippedUpdateVersion

    fun setSkippedUpdateVersion(version: String) {
        prefs.edit().putString(KEY_SKIPPED_UPDATE, version).apply()
        _skippedUpdateVersion.value = version
    }

    // --- Personal context / limitations the AI overview should respect (free text) ---
    // e.g. "living with parents", "lunches at school", "vegetarian", "on a tight budget".

    private val _personalContext = MutableStateFlow(prefs.getString(KEY_PERSONAL_CONTEXT, "") ?: "")
    val personalContext: StateFlow<String> = _personalContext

    fun setPersonalContext(value: String) {
        val clean = value.take(600)
        prefs.edit().putString(KEY_PERSONAL_CONTEXT, clean).apply()
        _personalContext.value = clean
    }

    // --- Watch-reported daily steps (date -> count), sent by the Wear companion ---
    // The watch reads its own pedometer via Health Services and reports it over the Data Layer,
    // so step totals don't depend on Samsung Health writing watch data into Health Connect.
    // Kept to the most recent few days; the day's synced steps = max(Health Connect, this).

    fun setWatchSteps(dateIso: String, steps: Int) {
        if (steps <= 0) return
        val map = watchStepsMap()
        // Watch daily totals are monotonic — never let a stale batch lower the day's count.
        if (steps <= (map[dateIso] ?: 0)) return
        map[dateIso] = steps
        val pruned = map.entries.sortedByDescending { it.key }.take(5)
        val obj = JSONObject()
        pruned.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString(KEY_WATCH_STEPS, obj.toString()).apply()
    }

    /** The watch's reported step count for a day, or 0 if it never reported. */
    fun watchStepsFor(dateIso: String): Int = watchStepsMap()[dateIso] ?: 0

    private fun watchStepsMap(): MutableMap<String, Int> {
        val raw = prefs.getString(KEY_WATCH_STEPS, null) ?: return mutableMapOf()
        return try {
            val o = JSONObject(raw)
            buildMap { o.keys().forEach { k -> put(k, o.optInt(k)) } }.toMutableMap()
        } catch (e: Exception) {
            mutableMapOf()
        }
    }

    // --- Long-term habit notes the AI maintains across overviews (kept short to save tokens) ---
    // Distilled by the review model itself (a "HABITS:" line it appends), fed back into future reviews.

    private val _habitSummary = MutableStateFlow(prefs.getString(KEY_HABIT_SUMMARY, "") ?: "")
    val habitSummary: StateFlow<String> = _habitSummary

    fun setHabitSummary(value: String) {
        // ~200 words of structured habit notes; 1600 chars leaves headroom so it isn't cut mid-sentence.
        val clean = value.trim().take(1600)
        prefs.edit().putString(KEY_HABIT_SUMMARY, clean).apply()
        _habitSummary.value = clean
    }

    // --- What the coach knows: when its memory last took in the user's answers (2.18, the 17 Nov review #2) ---

    private val _memoryFoldedAt = MutableStateFlow(prefs.getLong(KEY_MEMORY_FOLDED_AT, 0L))
    /**
     * When the coach memory last took in the user's answers (epoch ms, 0 = never). Answers newer than this
     * are "pending" and go into the next overview's call, which folds them into the memory (no extra call).
     */
    val memoryFoldedAt: StateFlow<Long> = _memoryFoldedAt

    fun setMemoryFoldedAt(millis: Long) {
        prefs.edit().putLong(KEY_MEMORY_FOLDED_AT, millis).apply()
        _memoryFoldedAt.value = millis
    }

    // --- Meal tags: where and who with, how you felt (2.18, the 17 Nov review #4) ---

    private val _tagSettings = MutableStateFlow(com.fitpal.app.domain.model.TagSettings.fromJson(prefs.getString(KEY_TAG_SETTINGS, null)))
    /** The two rows of tags on a meal's panel, in the user's order (Settings → Logging & meal times). */
    val tagSettings: StateFlow<com.fitpal.app.domain.model.TagSettings> = _tagSettings

    fun setTagSettings(value: com.fitpal.app.domain.model.TagSettings) {
        prefs.edit().putString(KEY_TAG_SETTINGS, value.toJson()).apply()
        _tagSettings.value = value
    }

    // --- Daily log reminder (off by default; time stored as minutes since midnight) ---

    private val _reminderEnabled = MutableStateFlow(prefs.getBoolean(KEY_REMINDER_ENABLED, false))
    val reminderEnabled: StateFlow<Boolean> = _reminderEnabled

    fun setReminderEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_REMINDER_ENABLED, enabled).apply()
        _reminderEnabled.value = enabled
    }

    private val _reminderMinutes = MutableStateFlow(prefs.getInt(KEY_REMINDER_MINUTES, DEFAULT_REMINDER_MINUTES))
    /** Reminder time as minutes since midnight (e.g. 20:00 = 1200). */
    val reminderMinutes: StateFlow<Int> = _reminderMinutes

    fun setReminderMinutes(minutes: Int) {
        val clamped = minutes.coerceIn(0, 24 * 60 - 1)
        prefs.edit().putInt(KEY_REMINDER_MINUTES, clamped).apply()
        _reminderMinutes.value = clamped
    }

    // --- One-time data repairs (each runs once per install, then remembers it's done) ---

    fun isRepairDone(name: String): Boolean = prefs.getBoolean("repair_$name", false)

    fun markRepairDone(name: String) {
        prefs.edit().putBoolean("repair_$name", true).apply()
    }

    // --- Extra reminders (meals, weigh-in, AI overviews) — generic, keyed by ReminderKind ---

    private fun loadReminders(): Map<String, com.fitpal.app.domain.model.ReminderState> =
        com.fitpal.app.domain.model.ReminderKind.entries.associate { k ->
            k.key to com.fitpal.app.domain.model.ReminderState(
                enabled = prefs.getBoolean("rem_${k.key}_on", k.defaultEnabled),
                minutes = prefs.getInt("rem_${k.key}_min", k.defaultMinutes),
                days = com.fitpal.app.domain.model.ReminderState.daysFromMask(
                    prefs.getInt("rem_${k.key}_days", com.fitpal.app.domain.model.ReminderState.ALL_DAYS_MASK)
                )
            )
        }

    private val _reminders = MutableStateFlow(loadReminders())
    /** Enabled + time for every extra reminder, keyed by [com.fitpal.app.domain.model.ReminderKind.key]. */
    val reminders: StateFlow<Map<String, com.fitpal.app.domain.model.ReminderState>> = _reminders

    fun reminderStateFor(kind: com.fitpal.app.domain.model.ReminderKind): com.fitpal.app.domain.model.ReminderState =
        _reminders.value[kind.key] ?: com.fitpal.app.domain.model.ReminderState(kind.defaultEnabled, kind.defaultMinutes)

    fun setReminder(kind: com.fitpal.app.domain.model.ReminderKind, enabled: Boolean, minutes: Int) {
        prefs.edit()
            .putBoolean("rem_${kind.key}_on", enabled)
            .putInt("rem_${kind.key}_min", minutes.coerceIn(0, 24 * 60 - 1))
            .apply()
        _reminders.value = loadReminders()
    }

    /** The weekdays a reminder fires on. An empty set is ignored, so at least one day always stays on. */
    fun setReminderDays(kind: com.fitpal.app.domain.model.ReminderKind, days: Set<java.time.DayOfWeek>) {
        if (days.isEmpty()) return
        prefs.edit()
            .putInt("rem_${kind.key}_days", com.fitpal.app.domain.model.ReminderState.daysToMask(days))
            .apply()
        _reminders.value = loadReminders()
    }

    // --- Meal time windows (when a logged food counts as breakfast/lunch/dinner; else snack) ---

    private fun loadMealWindows() = com.fitpal.app.domain.model.MealWindows(
        breakfastStart = prefs.getInt(KEY_BFAST_START, 5 * 60),
        breakfastEnd = prefs.getInt(KEY_BFAST_END, 11 * 60),
        lunchStart = prefs.getInt(KEY_LUNCH_START, 11 * 60),
        lunchEnd = prefs.getInt(KEY_LUNCH_END, 16 * 60),
        dinnerStart = prefs.getInt(KEY_DINNER_START, 16 * 60),
        dinnerEnd = prefs.getInt(KEY_DINNER_END, 21 * 60)
    )

    private val _mealWindows = MutableStateFlow(loadMealWindows())
    /** The user's breakfast/lunch/dinner time windows. */
    val mealWindows: StateFlow<com.fitpal.app.domain.model.MealWindows> = _mealWindows

    fun setMealWindows(w: com.fitpal.app.domain.model.MealWindows) {
        prefs.edit()
            .putInt(KEY_BFAST_START, w.breakfastStart)
            .putInt(KEY_BFAST_END, w.breakfastEnd)
            .putInt(KEY_LUNCH_START, w.lunchStart)
            .putInt(KEY_LUNCH_END, w.lunchEnd)
            .putInt(KEY_DINNER_START, w.dinnerStart)
            .putInt(KEY_DINNER_END, w.dinnerEnd)
            .apply()
        _mealWindows.value = w
    }

    /** The meal category for the current time of day, per the user's [mealWindows]. */
    fun mealTypeForNow(): String =
        _mealWindows.value.mealTypeForMinutes(java.time.LocalTime.now().let { it.hour * 60 + it.minute })

    // --- Intermittent fasting (a daily eating window; everything outside it is a fast) ---
    // Stateless: the current phase + countdown are derived from the clock, so nothing to persist
    // beyond the window itself. See [com.fitpal.app.domain.model.FastingSchedule].

    private fun loadFastingSchedule() = com.fitpal.app.domain.model.FastingSchedule(
        enabled = prefs.getBoolean(KEY_FASTING_ENABLED, false),
        eatStartMin = prefs.getInt(KEY_FAST_EAT_START, 12 * 60),
        eatEndMin = prefs.getInt(KEY_FAST_EAT_END, 20 * 60),
        warnOnLog = prefs.getBoolean(KEY_FASTING_WARN, true),
        notify = prefs.getBoolean(KEY_FASTING_NOTIFY, false),
        intensity = com.fitpal.app.domain.model.FastingIntensity.entries
            .firstOrNull { it.name == prefs.getString(KEY_FASTING_INTENSITY, null) }
            ?: com.fitpal.app.domain.model.FastingIntensity.NORMAL,
        style = com.fitpal.app.domain.model.FastingStyle.entries
            .firstOrNull { it.name == prefs.getString(KEY_FASTING_STYLE, null) }
            ?: com.fitpal.app.domain.model.FastingStyle.BAR,
        drinkRule = com.fitpal.app.domain.model.FastingDrinkRule.entries
            .firstOrNull { it.name == prefs.getString(KEY_FASTING_DRINK_RULE, null) }
            ?: com.fitpal.app.domain.model.FastingDrinkRule.CALORIE_FREE
    )

    private val _fastingSchedule = MutableStateFlow(loadFastingSchedule())
    /** The user's fasting schedule: the eating window + whether to warn when logging during a fast. */
    val fastingSchedule: StateFlow<com.fitpal.app.domain.model.FastingSchedule> = _fastingSchedule

    fun setFastingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_FASTING_ENABLED, enabled).apply()
        _fastingSchedule.value = _fastingSchedule.value.copy(enabled = enabled)
    }

    fun setFastingWindow(eatStartMin: Int, eatEndMin: Int) {
        val s = eatStartMin.coerceIn(0, 24 * 60 - 1)
        val e = eatEndMin.coerceIn(0, 24 * 60 - 1)
        prefs.edit().putInt(KEY_FAST_EAT_START, s).putInt(KEY_FAST_EAT_END, e).apply()
        _fastingSchedule.value = _fastingSchedule.value.copy(eatStartMin = s, eatEndMin = e)
    }

    fun setFastingWarnOnLog(warn: Boolean) {
        prefs.edit().putBoolean(KEY_FASTING_WARN, warn).apply()
        _fastingSchedule.value = _fastingSchedule.value.copy(warnOnLog = warn)
    }

    fun setFastingNotify(notify: Boolean) {
        prefs.edit().putBoolean(KEY_FASTING_NOTIFY, notify).apply()
        _fastingSchedule.value = _fastingSchedule.value.copy(notify = notify)
    }

    /** Normal = the quiet timer + log check; Intense adds the full-screen stop and the Home reminder. */
    fun setFastingIntensity(intensity: com.fitpal.app.domain.model.FastingIntensity) {
        prefs.edit().putString(KEY_FASTING_INTENSITY, intensity.name).apply()
        _fastingSchedule.value = _fastingSchedule.value.copy(intensity = intensity)
    }

    /** Horizontal bar above the calorie ring, or an arc around it. */
    fun setFastingStyle(style: com.fitpal.app.domain.model.FastingStyle) {
        prefs.edit().putString(KEY_FASTING_STYLE, style.name).apply()
        _fastingSchedule.value = _fastingSchedule.value.copy(style = style)
    }

    /** Which drinks don't break the fast (off / calorie-free / light / any). */
    fun setFastingDrinkRule(rule: com.fitpal.app.domain.model.FastingDrinkRule) {
        prefs.edit().putString(KEY_FASTING_DRINK_RULE, rule.name).apply()
        _fastingSchedule.value = _fastingSchedule.value.copy(drinkRule = rule)
    }

    // --- Dietary rules (per-category daily kcal caps: dessert / fried / sugary drinks) ---
    // Each rule is a small config (enabled + cap + warn + notify + a free-text "what counts" note),
    // keyed by DietaryRuleKind.id — the same generic, keyed pattern as the extra reminders above.
    // How much you've had *today* is derived from the tagged logged items, not stored here.

    private fun loadDietaryRules(): List<com.fitpal.app.domain.model.DietaryRule> =
        com.fitpal.app.domain.model.DietaryRuleKind.entries.map { kind ->
            com.fitpal.app.domain.model.DietaryRule(
                kind = kind,
                enabled = prefs.getBoolean("rule_${kind.id}_on", false),
                dailyLimitKcal = prefs.getInt("rule_${kind.id}_kcal", kind.defaultLimitKcal),
                warnOnLog = prefs.getBoolean("rule_${kind.id}_warn", true),
                notify = prefs.getBoolean("rule_${kind.id}_notify", true),
                definition = prefs.getString("rule_${kind.id}_def", "") ?: ""
            )
        }

    private val _dietaryRules = MutableStateFlow(loadDietaryRules())
    /** The user's dietary rules, one per [com.fitpal.app.domain.model.DietaryRuleKind]. */
    val dietaryRules: StateFlow<List<com.fitpal.app.domain.model.DietaryRule>> = _dietaryRules

    fun dietaryRuleFor(kind: com.fitpal.app.domain.model.DietaryRuleKind): com.fitpal.app.domain.model.DietaryRule =
        _dietaryRules.value.firstOrNull { it.kind == kind } ?: com.fitpal.app.domain.model.DietaryRule(kind)

    /** True if any rule is switched on — a cheap gate so the feature costs nothing when unused. */
    fun anyDietaryRuleEnabled(): Boolean = _dietaryRules.value.any { it.enabled }

    fun setDietaryRuleEnabled(kind: com.fitpal.app.domain.model.DietaryRuleKind, enabled: Boolean) {
        prefs.edit().putBoolean("rule_${kind.id}_on", enabled).apply()
        _dietaryRules.value = loadDietaryRules()
    }

    fun setDietaryRuleLimit(kind: com.fitpal.app.domain.model.DietaryRuleKind, kcal: Int) {
        prefs.edit().putInt("rule_${kind.id}_kcal", kcal.coerceIn(0, 10000)).apply()
        _dietaryRules.value = loadDietaryRules()
    }

    fun setDietaryRuleWarn(kind: com.fitpal.app.domain.model.DietaryRuleKind, warn: Boolean) {
        prefs.edit().putBoolean("rule_${kind.id}_warn", warn).apply()
        _dietaryRules.value = loadDietaryRules()
    }

    fun setDietaryRuleNotify(kind: com.fitpal.app.domain.model.DietaryRuleKind, notify: Boolean) {
        prefs.edit().putBoolean("rule_${kind.id}_notify", notify).apply()
        _dietaryRules.value = loadDietaryRules()
    }

    fun setDietaryRuleDefinition(kind: com.fitpal.app.domain.model.DietaryRuleKind, text: String) {
        prefs.edit().putString("rule_${kind.id}_def", text.take(300)).apply()
        _dietaryRules.value = loadDietaryRules()
    }

    // Per-rule "already notified today" stamp (date), so the over-limit notification fires once a day.
    fun isDietaryNotifiedToday(kind: com.fitpal.app.domain.model.DietaryRuleKind): Boolean =
        dietaryNotifiedMap()[kind.id] == java.time.LocalDate.now().toString()

    fun markDietaryNotified(kind: com.fitpal.app.domain.model.DietaryRuleKind) {
        val map = dietaryNotifiedMap().apply { put(kind.id, java.time.LocalDate.now().toString()) }
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString(KEY_DIETARY_NOTIFIED, obj.toString()).apply()
    }

    private fun dietaryNotifiedMap(): MutableMap<String, String> {
        val raw = prefs.getString(KEY_DIETARY_NOTIFIED, null) ?: return mutableMapOf()
        return try {
            val o = JSONObject(raw)
            buildMap { o.keys().forEach { k -> put(k, o.optString(k)) } }.toMutableMap()
        } catch (e: Exception) {
            mutableMapOf()
        }
    }

    // --- Caffeine tracker (off by default): shows what's still in your body + today's total ---

    private fun loadCaffeineSettings() = com.fitpal.app.domain.CaffeineSettings(
        enabled = prefs.getBoolean(KEY_CAFFEINE_ENABLED, false),
        dailyLimitMg = prefs.getInt(KEY_CAFFEINE_LIMIT, 400),
        halfLifeHours = prefs.getFloat(KEY_CAFFEINE_HALF_LIFE, 5f)
    )

    private val _caffeineSettings = MutableStateFlow(loadCaffeineSettings())
    val caffeineSettings: StateFlow<com.fitpal.app.domain.CaffeineSettings> = _caffeineSettings

    fun setCaffeineEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CAFFEINE_ENABLED, enabled).apply()
        _caffeineSettings.value = _caffeineSettings.value.copy(enabled = enabled)
    }

    fun setCaffeineDailyLimit(mg: Int) {
        val clamped = mg.coerceIn(0, 2000)
        prefs.edit().putInt(KEY_CAFFEINE_LIMIT, clamped).apply()
        _caffeineSettings.value = _caffeineSettings.value.copy(dailyLimitMg = clamped)
    }

    fun setCaffeineHalfLife(hours: Float) {
        val clamped = hours.coerceIn(2f, 10f)
        prefs.edit().putFloat(KEY_CAFFEINE_HALF_LIFE, clamped).apply()
        _caffeineSettings.value = _caffeineSettings.value.copy(halfLifeHours = clamped)
    }

    // --- Your drinks (Settings → Caffeine): the planner's list, and the three on its card ---

    private val _caffeineDrinks = MutableStateFlow(
        com.fitpal.app.domain.Caffeine.drinksFromJson(prefs.getString(KEY_CAFFEINE_DRINKS, null))
            ?: com.fitpal.app.domain.Caffeine.DEFAULT_DRINKS
    )
    val caffeineDrinks: StateFlow<List<com.fitpal.app.domain.CaffeinePreset>> = _caffeineDrinks

    /** Saves the list sorted and de-duplicated; an empty list is ignored so the planner always has drinks. */
    fun setCaffeineDrinks(drinks: List<com.fitpal.app.domain.CaffeinePreset>) {
        val clean = drinks.filter { it.label.isNotBlank() && it.mg > 0 }
            .distinctBy { it.label.trim().lowercase() }
            .sortedWith(com.fitpal.app.domain.Caffeine.drinkOrder)
        if (clean.isEmpty()) return
        prefs.edit().putString(KEY_CAFFEINE_DRINKS, com.fitpal.app.domain.Caffeine.drinksToJson(clean)).apply()
        _caffeineDrinks.value = clean
    }

    /** Once per install: Cola Zero joins a list saved before it was built in (spec 23). Deleting it later sticks. */
    fun migrateColaZero() {
        if (prefs.getBoolean(KEY_COLA_ZERO_ADDED, false)) return
        val zero = com.fitpal.app.domain.Caffeine.COLA_ZERO
        val names = setOf("cola zero", "coke zero", "coca-cola zero", "coca cola zero")
        if (_caffeineDrinks.value.none { it.label.trim().lowercase() in names }) setCaffeineDrinks(_caffeineDrinks.value + zero)
        prefs.edit().putBoolean(KEY_COLA_ZERO_ADDED, true).apply()
    }

    private val _caffeineQuickDrinks = MutableStateFlow(
        prefs.getString(KEY_CAFFEINE_QUICK, null)?.split('\n')?.map { it.trim() }?.filter { it.isNotEmpty() }
            ?: com.fitpal.app.domain.Caffeine.DEFAULT_QUICK_DRINKS
    )
    /** The starred drinks (labels, at most three) shown on the planner card. */
    val caffeineQuickDrinks: StateFlow<List<String>> = _caffeineQuickDrinks

    fun setCaffeineQuickDrinks(labels: List<String>) {
        val clean = labels.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
            .take(com.fitpal.app.domain.Caffeine.QUICK_DRINK_COUNT)
        prefs.edit().putString(KEY_CAFFEINE_QUICK, clean.joinToString("\n")).apply()
        _caffeineQuickDrinks.value = clean
    }

    // ---- "Your new habit" notifications (spec 21): both on by default, off-able; at most two a day. Backed up. ----
    private val _habitMorningLine = MutableStateFlow(prefs.getBoolean(KEY_HABIT_MORNING, true))
    val habitMorningLine: StateFlow<Boolean> = _habitMorningLine
    fun setHabitMorningLine(on: Boolean) { prefs.edit().putBoolean(KEY_HABIT_MORNING, on).apply(); _habitMorningLine.value = on }
    private val _habitBeforeMeal = MutableStateFlow(prefs.getBoolean(KEY_HABIT_BEFORE_MEAL, true))
    val habitBeforeMeal: StateFlow<Boolean> = _habitBeforeMeal
    fun setHabitBeforeMeal(on: Boolean) { prefs.edit().putBoolean(KEY_HABIT_BEFORE_MEAL, on).apply(); _habitBeforeMeal.value = on }

    /** Count one habit notification for [date]; false when [cap] were already sent that day. */
    @Synchronized
    fun claimHabitNotification(date: String, cap: Int): Boolean {
        val stored = prefs.getString(KEY_HABIT_NOTIF_DAY, null)
        val count = if (stored?.substringBefore('|') == date) stored.substringAfter('|').toIntOrNull() ?: 0 else 0
        if (count >= cap) return false
        prefs.edit().putString(KEY_HABIT_NOTIF_DAY, "$date|${count + 1}").apply()
        return true
    }

    // ---- Weight page: "What's behind it" (spec 20 §1). Open/closed is backed up; the body-composition prompt's × isn't. ----
    private val _weightBreakdownOpen = MutableStateFlow(prefs.getBoolean(KEY_WEIGHT_BREAKDOWN_OPEN, false))
    val weightBreakdownOpen: StateFlow<Boolean> = _weightBreakdownOpen
    fun setWeightBreakdownOpen(open: Boolean) {
        prefs.edit().putBoolean(KEY_WEIGHT_BREAKDOWN_OPEN, open).apply()
        _weightBreakdownOpen.value = open
    }
    private val _bodyCompPromptHidden = MutableStateFlow(prefs.getBoolean(KEY_BODY_COMP_PROMPT_HIDDEN, false))
    val bodyCompPromptHidden: StateFlow<Boolean> = _bodyCompPromptHidden
    fun hideBodyCompPrompt() {
        prefs.edit().putBoolean(KEY_BODY_COMP_PROMPT_HIDDEN, true).apply()
        _bodyCompPromptHidden.value = true
    }

    // ---- Weigh-in only on home Wi-Fi (spec 20 §3). Device-specific, like the reminders: not in the backup. ----
    private val _weighInWifiOnly = MutableStateFlow(prefs.getBoolean(KEY_WEIGH_IN_WIFI_ONLY, false))
    /** On: the weigh-in reminder fires every day at its time, but only while on [weighInWifiSsid]; the days are ignored. */
    val weighInWifiOnly: StateFlow<Boolean> = _weighInWifiOnly
    private val _weighInWifiSsid = MutableStateFlow(prefs.getString(KEY_WEIGH_IN_WIFI_SSID, null))
    val weighInWifiSsid: StateFlow<String?> = _weighInWifiSsid

    fun setWeighInWifi(on: Boolean, ssid: String? = _weighInWifiSsid.value) {
        prefs.edit().putBoolean(KEY_WEIGH_IN_WIFI_ONLY, on).putString(KEY_WEIGH_IN_WIFI_SSID, ssid).apply()
        _weighInWifiOnly.value = on
        _weighInWifiSsid.value = ssid
    }

    private val _caffeinePlannerOpen = MutableStateFlow(prefs.getBoolean(KEY_CAFFEINE_PLANNER_OPEN, true))
    /**
     * The Caffeine page's "Planning another one?" (2.17, the 4 Nov review #1): open until you fold it,
     * then folded on every visit until you open it again. Backed up.
     */
    val caffeinePlannerOpen: StateFlow<Boolean> = _caffeinePlannerOpen

    fun setCaffeinePlannerOpen(open: Boolean) {
        prefs.edit().putBoolean(KEY_CAFFEINE_PLANNER_OPEN, open).apply()
        _caffeinePlannerOpen.value = open
    }

    private val _maintenanceWithActivity = MutableStateFlow(prefs.getBoolean(KEY_MAINTENANCE_WITH_ACTIVITY, false))
    /**
     * Analytics' Maintenance estimate card (2.19, the 1 Dec review #1): false = the resting estimate (your body
     * just existing, no steps or workouts), true = with your usual activity. A tap flips it; remembered, backed up.
     */
    val maintenanceWithActivity: StateFlow<Boolean> = _maintenanceWithActivity

    fun setMaintenanceWithActivity(on: Boolean) {
        prefs.edit().putBoolean(KEY_MAINTENANCE_WITH_ACTIVITY, on).apply()
        _maintenanceWithActivity.value = on
    }

    // --- Home hero: the little drawer of food-limit + caffeine rings, open or closed ---
    // Persisted (not a remember) so it stays the way you left it across screens and restarts.

    // --- Appearance (Settings → Appearance): the look — style × palette × mode — and its knobs ---

    private val _appearance = MutableStateFlow(com.fitpal.app.ui.theme.Appearance.fromJson(prefs.getString(KEY_APPEARANCE, null)))
    val appearance: StateFlow<com.fitpal.app.ui.theme.Appearance> = _appearance

    fun setAppearance(appearance: com.fitpal.app.ui.theme.Appearance) {
        prefs.edit().putString(KEY_APPEARANCE, appearance.toJson()).apply()
        _appearance.value = appearance
    }

    fun updateAppearance(change: (com.fitpal.app.ui.theme.Appearance) -> com.fitpal.app.ui.theme.Appearance) =
        setAppearance(change(_appearance.value))

    // --- The bottom bar: tabs, labels, what "+" does, floating or docked ---

    private val _navConfig = MutableStateFlow(com.fitpal.app.domain.model.NavConfig.fromJson(prefs.getString(KEY_NAV_CONFIG, null)))
    val navConfig: StateFlow<com.fitpal.app.domain.model.NavConfig> = _navConfig

    fun setNavConfig(config: com.fitpal.app.domain.model.NavConfig) {
        prefs.edit().putString(KEY_NAV_CONFIG, config.toJson()).apply()
        _navConfig.value = config
    }

    // --- The coach and the meal planner (docs/redesign/10) ---

    private val _coachEnabled = MutableStateFlow(prefs.getBoolean(KEY_COACH_ENABLED, true))
    /** The AI coach: the Coach tab, Home's AI overview card and the overview notifications. */
    val coachEnabled: StateFlow<Boolean> = _coachEnabled

    fun setCoachEnabled(on: Boolean) {
        prefs.edit().putBoolean(KEY_COACH_ENABLED, on).apply()
        _coachEnabled.value = on
        // The planner lives inside the coach.
        if (!on) setPlannerEnabled(false)
    }

    private val _plannerEnabled = MutableStateFlow(prefs.getBoolean(KEY_PLANNER_ENABLED, true))
    /** The meal planner (inside Coach), and planned meals on Home. Needs the coach. */
    val plannerEnabled: StateFlow<Boolean> = _plannerEnabled

    fun setPlannerEnabled(on: Boolean) {
        prefs.edit().putBoolean(KEY_PLANNER_ENABLED, on).apply()
        _plannerEnabled.value = on
    }

    private val _landEnabled = MutableStateFlow(prefs.getBoolean(KEY_LAND_ENABLED, true))
    /** FitLand, the game (docs/redesign/game/spec.md): its tab, its widget and its line on Home. The land itself stays when it's off. */
    val landEnabled: StateFlow<Boolean> = _landEnabled

    fun setLandEnabled(on: Boolean) {
        prefs.edit().putBoolean(KEY_LAND_ENABLED, on).apply()
        _landEnabled.value = on
    }

    private val _foodProfile = MutableStateFlow(com.fitpal.app.domain.model.FoodProfile.fromJson(prefs.getString(KEY_FOOD_PROFILE, null)))
    /** "Your food profile" — the planner's permanent form. */
    val foodProfile: StateFlow<com.fitpal.app.domain.model.FoodProfile> = _foodProfile

    fun setFoodProfile(profile: com.fitpal.app.domain.model.FoodProfile) {
        prefs.edit().putString(KEY_FOOD_PROFILE, profile.toJson()).apply()
        _foodProfile.value = profile
    }

    private val _seenReviews = MutableStateFlow(prefs.getStringSet(KEY_SEEN_REVIEWS, emptySet())?.toSet() ?: emptySet())
    /** Reviews opened since they were written, as "<period>|<key>|<generatedAt>" — drives the Coach's "ready" dot. */
    val seenReviews: StateFlow<Set<String>> = _seenReviews

    fun markReviewSeen(id: String) {
        // Only the latest few matter; keep the set small.
        val next = (_seenReviews.value + id).toList().takeLast(60).toSet()
        prefs.edit().putStringSet(KEY_SEEN_REVIEWS, next).apply()
        _seenReviews.value = next
    }

    /** The last plan request (JSON), to prefill the next one. */
    var lastPlanRequest: String
        get() = prefs.getString(KEY_LAST_PLAN_REQUEST, "") ?: ""
        set(v) { prefs.edit().putString(KEY_LAST_PLAN_REQUEST, v).apply() }

    private val _shoppingChecked = MutableStateFlow(prefs.getStringSet(KEY_SHOPPING_CHECKED, emptySet())?.toSet() ?: emptySet())
    /** Ticked shopping-list lines, as "<requestId>|<item name>". */
    val shoppingChecked: StateFlow<Set<String>> = _shoppingChecked

    fun setShoppingChecked(keys: Set<String>) {
        prefs.edit().putStringSet(KEY_SHOPPING_CHECKED, keys).apply()
        _shoppingChecked.value = keys
    }

    /**
     * Once per install: the Coach tab takes Collection's place in the bottom bar (docs/redesign/10).
     * Collection stays available as a tab in the bar editor and through + → Collection.
     */
    fun migrateNavToCoach() {
        if (prefs.getBoolean(KEY_NAV_COACH_MIGRATED, false)) return
        val config = _navConfig.value
        val tabs = config.tabs
        if (com.fitpal.app.domain.model.NavTab.COACH !in tabs) {
            val i = tabs.indexOf(com.fitpal.app.domain.model.NavTab.COLLECTION)
            if (i >= 0) setNavConfig(config.copy(tabs = tabs.toMutableList().apply { set(i, com.fitpal.app.domain.model.NavTab.COACH) }))
        }
        prefs.edit().putBoolean(KEY_NAV_COACH_MIGRATED, true).apply()
    }

    /** Once per install: FitLand's tab joins a bar saved before there was one, next to the +. Taking it out later sticks. */
    fun migrateNavToLand() {
        if (prefs.getBoolean(KEY_NAV_LAND_MIGRATED, false)) return
        // Only a bar the user has changed is stored; everybody else already gets the new default.
        if (prefs.contains(KEY_NAV_CONFIG)) {
            val config = _navConfig.value
            val tabs = config.shownTabs
            val land = com.fitpal.app.domain.model.NavTab.LAND
            if (land !in tabs) setNavConfig(config.copy(tabs = tabs.toMutableList().apply { add((size + 1) / 2, land) }))
        }
        prefs.edit().putBoolean(KEY_NAV_LAND_MIGRATED, true).apply()
    }

    // --- Clock: 12- or 24-hour (docs/redesign/16). Unset = the phone's own format. ---

    private val appContext = context.applicationContext
    private val _clock24h = MutableStateFlow(if (prefs.contains(KEY_CLOCK_24H)) prefs.getBoolean(KEY_CLOCK_24H, false) else null)
    /** The user's clock choice, or null while they haven't made one (then the phone decides). */
    val clock24h: StateFlow<Boolean?> = _clock24h

    fun setClock24h(on: Boolean) {
        prefs.edit().putBoolean(KEY_CLOCK_24H, on).apply()
        _clock24h.value = on
        applyClockFormat()
    }

    /** Points every clock label at the user's choice, or the phone's format until they make one. */
    fun applyClockFormat() {
        com.fitpal.app.domain.ClockFormat.use24h =
            _clock24h.value ?: android.text.format.DateFormat.is24HourFormat(appContext)
    }

    init { applyClockFormat() }

    // --- Optional features (docs/redesign/06) ---

    private val _dismissedSuggestions = MutableStateFlow(
        prefs.getStringSet(KEY_DISMISSED_SUGGESTIONS, emptySet())?.toSet() ?: emptySet()
    )
    /** Features whose suggestion on Home was dismissed with × — never suggested again (feature ids). */
    val dismissedSuggestions: StateFlow<Set<String>> = _dismissedSuggestions

    fun setDismissedSuggestions(ids: Set<String>) {
        prefs.edit().putStringSet(KEY_DISMISSED_SUGGESTIONS, ids).apply()
        _dismissedSuggestions.value = ids
    }

    private val _dismissedReviews = MutableStateFlow(
        prefs.getStringSet(KEY_DISMISSED_REVIEWS, emptySet())?.toSet() ?: emptySet()
    )
    /**
     * Skipped weeks and months removed from the Coach tab with × (the 17 Nov review, #3), as
     * `SkippedReviews.Skipped.id` ("weekly|2026-11-03"). They don't come back. In the backup.
     */
    val dismissedReviews: StateFlow<Set<String>> = _dismissedReviews

    fun setDismissedReviews(ids: Set<String>) {
        prefs.edit().putStringSet(KEY_DISMISSED_REVIEWS, ids).apply()
        _dismissedReviews.value = ids
    }

    /** The day the current week's suggestion was first shown (ISO), and the day "Not now" hid it. */
    var suggestionShownOn: String
        get() = prefs.getString(KEY_SUGGESTION_SHOWN, "") ?: ""
        set(v) { prefs.edit().putString(KEY_SUGGESTION_SHOWN, v).apply() }
    private val _suggestionHiddenOn = MutableStateFlow(prefs.getString(KEY_SUGGESTION_HIDDEN, "") ?: "")
    val suggestionHiddenOn: StateFlow<String> = _suggestionHiddenOn

    fun hideSuggestionToday(dateIso: String) {
        prefs.edit().putString(KEY_SUGGESTION_HIDDEN, dateIso).apply()
        _suggestionHiddenOn.value = dateIso
    }

    // --- Home's strip (docs/redesign/05; it replaced the hero's drawer) ---

    private val _homeStripBigger = MutableStateFlow(prefs.getString(KEY_HOME_STRIP_BIGGER, null))
    /** The tracker drawn bigger in a strip row of three (a card key); null = the row's first. */
    val homeStripBigger: StateFlow<String?> = _homeStripBigger

    fun setHomeStripBigger(key: String?) {
        prefs.edit().putString(KEY_HOME_STRIP_BIGGER, key).apply()
        _homeStripBigger.value = key
    }

    private val _homeStripTip = MutableStateFlow(prefs.getBoolean(KEY_HOME_STRIP_TIP, false))
    /** True until a user who had the drawer dismisses the one-time "it moved to the strip" tip. */
    val homeStripTip: StateFlow<Boolean> = _homeStripTip

    fun dismissHomeStripTip() {
        prefs.edit().putBoolean(KEY_HOME_STRIP_TIP, false).apply()
        _homeStripTip.value = false
    }

    private val _homeHoldTip = MutableStateFlow(prefs.getBoolean(KEY_HOME_HOLD_TIP, true))
    /**
     * True until the one-time "Hold any card to arrange Home" tip is gone (2.17, the 4 Nov review #2:
     * the Arrange icon left the date line). Shown on updated and new installs alike.
     */
    val homeHoldTip: StateFlow<Boolean> = _homeHoldTip

    fun dismissHomeHoldTip() {
        if (!_homeHoldTip.value) return
        prefs.edit().putBoolean(KEY_HOME_HOLD_TIP, false).apply()
        _homeHoldTip.value = false
    }

    /**
     * Once per install: a Home layout from before the strip gets placements, with the drawer's
     * contents in a strip under the hero (`ScreenWidgets.migrateHomeToStrip`). A user who never
     * customized Home but has used the app gets the old default migrated, so nothing moves around
     * on them; a brand-new install keeps the new default. Call at app start.
     */
    fun migrateHomeLayoutToStrip() {
        if (prefs.getBoolean(KEY_HOME_STRIP_MIGRATED, false)) return
        val home = com.fitpal.app.domain.model.ScreenWidgets.HOME
        val saved = _widgetLayouts.value[home].orEmpty()
        if (saved.isNotEmpty() || _hasOnboarded.value) {
            setWidgetLayout(home, com.fitpal.app.domain.model.ScreenWidgets.migrateHomeToStrip(saved))
            prefs.edit().putBoolean(KEY_HOME_STRIP_TIP, true).apply()
            _homeStripTip.value = true
        }
        prefs.edit().putBoolean(KEY_HOME_STRIP_MIGRATED, true).apply()
    }

    // --- Foods the user hid from the database search (fdcId strings; a local-only "don't show" flag,
    // since the shared food DB can't be edited). Included in backup/restore. ---

    private val _hiddenFoodIds = MutableStateFlow(
        prefs.getStringSet(KEY_HIDDEN_FOODS, emptySet())?.toSet() ?: emptySet()
    )
    /** fdcIds the user removed from search — filtered out of every food-database search. */
    val hiddenFoodIds: StateFlow<Set<String>> = _hiddenFoodIds

    fun hideFood(fdcId: Int) = setHiddenFoodIds(_hiddenFoodIds.value + fdcId.toString())

    fun setHiddenFoodIds(ids: Set<String>) {
        // SharedPreferences returns a shared instance for a StringSet, so always store a fresh copy.
        prefs.edit().putStringSet(KEY_HIDDEN_FOODS, HashSet(ids)).apply()
        _hiddenFoodIds.value = ids.toSet()
    }

    fun restoreAllHiddenFoods() = setHiddenFoodIds(emptySet())

    // --- "I ate earlier" fasting grace: days the user attested were within-window (dateIso -> the
    // eating time), forcing that day's fast to count as kept. Capped at FASTING_BACKDATE_LIMIT new
    // days per calendar month; kept ~120 days for the heatmap. Included in backup/restore. ---

    private val _fastingGrace = MutableStateFlow(fastingGraceMap().toMap())
    val fastingGrace: StateFlow<Map<String, Int>> = _fastingGrace

    /** Record a grace day (idempotent per date). No-op once this month's limit is used up. */
    fun recordFastingGrace(dateIso: String, eatenMinute: Int) {
        val map = fastingGraceMap()
        if (dateIso !in map) {
            val month = dateIso.take(7)
            if (map.keys.count { it.take(7) == month } >= FASTING_BACKDATE_LIMIT) return
        }
        map[dateIso] = eatenMinute
        val cutoff = java.time.LocalDate.now().minusDays(120).toString()
        setFastingGrace(map.filterKeys { it >= cutoff })
    }

    fun setFastingGrace(map: Map<String, Int>) {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString(KEY_FASTING_GRACE, obj.toString()).apply()
        _fastingGrace.value = map.toMap()
    }

    private fun fastingGraceMap(): MutableMap<String, Int> {
        val raw = prefs.getString(KEY_FASTING_GRACE, null) ?: return mutableMapOf()
        return try {
            val o = JSONObject(raw)
            buildMap { o.keys().forEach { k -> put(k, o.optInt(k)) } }.toMutableMap()
        } catch (e: Exception) {
            mutableMapOf()
        }
    }

    // --- Per-macro target presets ("auto" = derive from goal + weight) ---

    private fun loadMacroSelection() = com.fitpal.app.domain.MacroSelection(
        protein = prefs.getString(KEY_MACRO_PROTEIN, "auto") ?: "auto",
        fat = prefs.getString(KEY_MACRO_FAT, "auto") ?: "auto",
        carbs = prefs.getString(KEY_MACRO_CARBS, "auto") ?: "auto",
        fiber = prefs.getString(KEY_MACRO_FIBER, "auto") ?: "auto"
    )

    private val _macroSelection = MutableStateFlow(loadMacroSelection())
    val macroSelection: StateFlow<com.fitpal.app.domain.MacroSelection> = _macroSelection

    fun setMacroTarget(macro: com.fitpal.app.domain.Macro, key: String) {
        val cur = _macroSelection.value
        val next = when (macro) {
            com.fitpal.app.domain.Macro.PROTEIN -> cur.copy(protein = key)
            com.fitpal.app.domain.Macro.FAT -> cur.copy(fat = key)
            com.fitpal.app.domain.Macro.CARBS -> cur.copy(carbs = key)
            com.fitpal.app.domain.Macro.FIBER -> cur.copy(fiber = key)
        }
        val prefKey = when (macro) {
            com.fitpal.app.domain.Macro.PROTEIN -> KEY_MACRO_PROTEIN
            com.fitpal.app.domain.Macro.FAT -> KEY_MACRO_FAT
            com.fitpal.app.domain.Macro.CARBS -> KEY_MACRO_CARBS
            com.fitpal.app.domain.Macro.FIBER -> KEY_MACRO_FIBER
        }
        prefs.edit().putString(prefKey, key).apply()
        _macroSelection.value = next
    }

    // --- First-run onboarding ---

    private val _hasOnboarded = MutableStateFlow(prefs.getBoolean(KEY_ONBOARDED, false))
    /** True once the user has completed (or skipped) first-run setup. */
    val hasOnboarded: StateFlow<Boolean> = _hasOnboarded

    fun setOnboarded() {
        prefs.edit().putBoolean(KEY_ONBOARDED, true).apply()
        _hasOnboarded.value = true
    }

    // --- Daily water goal (ml). 0 = auto from body weight (~35 ml/kg). ---

    private val _waterGoalOverrideMl = MutableStateFlow(prefs.getInt(KEY_WATER_GOAL, 0))
    /** Manual hydration target in ml; 0 means derive it from weight (35 ml/kg). */
    val waterGoalOverrideMl: StateFlow<Int> = _waterGoalOverrideMl

    fun setWaterGoalOverrideMl(value: Int) {
        val clamped = value.coerceIn(0, 10000)
        prefs.edit().putInt(KEY_WATER_GOAL, clamped).apply()
        _waterGoalOverrideMl.value = clamped
    }

    // --- Step goal (Settings → Activity & devices). 0 = automatic: your recent average + 10%,
    // worked out at most once a day (StepRepository.refreshAutoStepGoal) so it holds steady all day. ---

    private val _stepGoalManual = MutableStateFlow(prefs.getInt(KEY_STEP_GOAL, 0))
    /** A step goal set by hand; 0 = automatic. */
    val stepGoalManual: StateFlow<Int> = _stepGoalManual

    fun setStepGoalManual(steps: Int) {
        val v = steps.coerceIn(0, 50_000)
        prefs.edit().putInt(KEY_STEP_GOAL, v).apply()
        _stepGoalManual.value = v
        recomputeStepGoal()
    }

    private val _stepGoalAuto = MutableStateFlow(prefs.getInt(KEY_STEP_GOAL_AUTO, com.fitpal.app.domain.StepGoal.FALLBACK))
    /** The last automatic goal worked out, and the day it was worked out on. */
    val stepGoalAuto: StateFlow<Int> = _stepGoalAuto
    val stepGoalAutoDate: String get() = prefs.getString(KEY_STEP_GOAL_AUTO_DATE, "") ?: ""

    fun setStepGoalAuto(steps: Int, dateIso: String) {
        prefs.edit().putInt(KEY_STEP_GOAL_AUTO, steps).putString(KEY_STEP_GOAL_AUTO_DATE, dateIso).apply()
        _stepGoalAuto.value = steps
        recomputeStepGoal()
    }

    private val _stepGoal = MutableStateFlow(if (_stepGoalManual.value > 0) _stepGoalManual.value else _stepGoalAuto.value)
    /** The goal in effect: the hand-set one, or the automatic one. */
    val stepGoal: StateFlow<Int> = _stepGoal

    private fun recomputeStepGoal() {
        _stepGoal.value = if (_stepGoalManual.value > 0) _stepGoalManual.value else _stepGoalAuto.value
    }

    // --- Your day (Profile): when the day starts and ends, in minutes of the day. Water's pace is
    // spread between the two; caffeine will judge sleep against the bedtime. ---

    private val _wakeMinutes = MutableStateFlow(prefs.getInt(KEY_WAKE_MINUTES, DEFAULT_WAKE_MINUTES))
    /** When the user usually wakes up (default 7:00 AM). */
    val wakeMinutes: StateFlow<Int> = _wakeMinutes

    fun setWakeMinutes(minutes: Int) {
        val m = minutes.coerceIn(0, 24 * 60 - 1)
        prefs.edit().putInt(KEY_WAKE_MINUTES, m).apply()
        _wakeMinutes.value = m
    }

    private val _bedMinutes = MutableStateFlow(prefs.getInt(KEY_BED_MINUTES, DEFAULT_BED_MINUTES))
    /** When the user usually goes to bed (default 11:00 PM). */
    val bedMinutes: StateFlow<Int> = _bedMinutes

    fun setBedMinutes(minutes: Int) {
        val m = minutes.coerceIn(0, 24 * 60 - 1)
        prefs.edit().putInt(KEY_BED_MINUTES, m).apply()
        _bedMinutes.value = m
    }

    // --- Home: collapse empty meal panels into a slim "add" row (off = always show all four) ---

    private val _compactEmptyMeals = MutableStateFlow(prefs.getBoolean(KEY_COMPACT_EMPTY_MEALS, false))
    /** When true, empty Breakfast/Lunch/Dinner/Snack panels shrink to a one-line add row on Home. */
    val compactEmptyMeals: StateFlow<Boolean> = _compactEmptyMeals

    fun setCompactEmptyMeals(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_COMPACT_EMPTY_MEALS, enabled).apply()
        _compactEmptyMeals.value = enabled
    }

    /**
     * Up to three Gemini models tried in order. When one hits its daily free quota (429), the next
     * is tried, then the third, before falling back to on-device. All editable because Google
     * renames/retires model ids often.
     */
    private val _geminiModel = MutableStateFlow(
        prefs.getString(KEY_GEMINI_MODEL, DEFAULT_GEMINI_MODEL)?.ifBlank { DEFAULT_GEMINI_MODEL } ?: DEFAULT_GEMINI_MODEL
    )
    val geminiModel: StateFlow<String> = _geminiModel
    private val _geminiModel2 = MutableStateFlow(prefs.getString(KEY_GEMINI_MODEL2, DEFAULT_GEMINI_MODEL2) ?: DEFAULT_GEMINI_MODEL2)
    val geminiModel2: StateFlow<String> = _geminiModel2
    private val _geminiModel3 = MutableStateFlow(prefs.getString(KEY_GEMINI_MODEL3, DEFAULT_GEMINI_MODEL3) ?: DEFAULT_GEMINI_MODEL3)
    val geminiModel3: StateFlow<String> = _geminiModel3

    fun setGeminiModel(model: String) {
        val clean = model.trim().ifEmpty { DEFAULT_GEMINI_MODEL }
        prefs.edit().putString(KEY_GEMINI_MODEL, clean).apply()
        _geminiModel.value = clean
        clearGeminiQuotaExhausted()
    }

    fun setGeminiModel2(model: String) {
        val clean = model.trim()
        prefs.edit().putString(KEY_GEMINI_MODEL2, clean).apply()
        _geminiModel2.value = clean
        clearGeminiQuotaExhausted()
    }

    fun setGeminiModel3(model: String) {
        val clean = model.trim()
        prefs.edit().putString(KEY_GEMINI_MODEL3, clean).apply()
        _geminiModel3.value = clean
        clearGeminiQuotaExhausted()
    }

    /** The active models in fallback order (blank slots dropped, duplicates removed). */
    fun activeModels(): List<String> =
        listOf(_geminiModel.value, _geminiModel2.value, _geminiModel3.value)
            .map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /**
     * A **separate** trio of quick, non-thinking models for the fast dietary-rule check (is this a
     * dessert / fried / sugary drink?). Kept apart from the analysis models so this lightweight
     * check — which can run on every log — never eats the free quota the real food analysis needs.
     * Default to the flash-lite tier; editable in Settings because Google renames ids often.
     */
    private val _fastModel = MutableStateFlow(
        prefs.getString(KEY_FAST_MODEL, DEFAULT_FAST_MODEL)?.ifBlank { DEFAULT_FAST_MODEL } ?: DEFAULT_FAST_MODEL
    )
    val fastModel: StateFlow<String> = _fastModel
    private val _fastModel2 = MutableStateFlow(prefs.getString(KEY_FAST_MODEL2, DEFAULT_FAST_MODEL2) ?: DEFAULT_FAST_MODEL2)
    val fastModel2: StateFlow<String> = _fastModel2
    private val _fastModel3 = MutableStateFlow(prefs.getString(KEY_FAST_MODEL3, DEFAULT_FAST_MODEL3) ?: DEFAULT_FAST_MODEL3)
    val fastModel3: StateFlow<String> = _fastModel3

    fun setFastModel(model: String) {
        val clean = model.trim().ifEmpty { DEFAULT_FAST_MODEL }
        prefs.edit().putString(KEY_FAST_MODEL, clean).apply()
        _fastModel.value = clean
        clearGeminiQuotaExhausted()
    }

    fun setFastModel2(model: String) {
        val clean = model.trim()
        prefs.edit().putString(KEY_FAST_MODEL2, clean).apply()
        _fastModel2.value = clean
        clearGeminiQuotaExhausted()
    }

    fun setFastModel3(model: String) {
        val clean = model.trim()
        prefs.edit().putString(KEY_FAST_MODEL3, clean).apply()
        _fastModel3.value = clean
        clearGeminiQuotaExhausted()
    }

    /** The active fast models in fallback order (blank slots dropped, duplicates removed). */
    fun activeFastModels(): List<String> =
        listOf(_fastModel.value, _fastModel2.value, _fastModel3.value)
            .map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    // --- Per-model daily free-quota back-off (a map of model id -> the date it ran out). ---

    fun markModelQuotaExhausted(model: String) {
        val map = quotaMap().apply { put(model, java.time.LocalDate.now().toString()) }
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString(KEY_GEMINI_QUOTA_MAP, obj.toString()).apply()
    }

    fun isModelQuotaExhaustedToday(model: String): Boolean =
        quotaMap()[model] == java.time.LocalDate.now().toString()

    /** True if at least one active model still has free quota today. */
    fun anyModelHasQuotaToday(): Boolean = activeModels().any { !isModelQuotaExhaustedToday(it) }

    private fun clearGeminiQuotaExhausted() {
        prefs.edit().remove(KEY_GEMINI_QUOTA_MAP).apply()
    }

    private fun quotaMap(): MutableMap<String, String> {
        val raw = prefs.getString(KEY_GEMINI_QUOTA_MAP, null) ?: return mutableMapOf()
        return try {
            val o = JSONObject(raw)
            buildMap { o.keys().forEach { k -> put(k, o.optString(k)) } }.toMutableMap()
        } catch (e: Exception) {
            mutableMapOf()
        }
    }

    // --- Serving presets (quick-tap portion sizes) — separate for meals (g) & drinks (ml) ---

    private val _mealPresets = MutableStateFlow(loadPresets(KEY_MEAL_PRESETS, DEFAULT_MEAL_PRESETS))
    val mealPresets: StateFlow<List<ServingPreset>> = _mealPresets

    fun setMealPresets(presets: List<ServingPreset>) {
        prefs.edit().putString(KEY_MEAL_PRESETS, serializePresets(presets)).apply()
        _mealPresets.value = presets
    }

    private val _drinkPresets = MutableStateFlow(loadPresets(KEY_DRINK_PRESETS, DEFAULT_DRINK_PRESETS))
    val drinkPresets: StateFlow<List<ServingPreset>> = _drinkPresets

    fun setDrinkPresets(presets: List<ServingPreset>) {
        prefs.edit().putString(KEY_DRINK_PRESETS, serializePresets(presets)).apply()
        _drinkPresets.value = presets
    }

    // --- Water quick-add amounts (ml) shown on the Water widget, editable from its detail screen ---
    private val _waterPresets = MutableStateFlow(loadWaterPresets())
    val waterPresets: StateFlow<List<Int>> = _waterPresets

    fun setWaterPresets(values: List<Int>) {
        val clean = values.filter { it > 0 }.distinct().sorted().ifEmpty { DEFAULT_WATER_PRESETS }
        prefs.edit().putString(KEY_WATER_PRESETS, clean.joinToString(",")).apply()
        _waterPresets.value = clean
    }

    private fun loadWaterPresets(): List<Int> {
        val raw = prefs.getString(KEY_WATER_PRESETS, null) ?: return DEFAULT_WATER_PRESETS
        return raw.split(",").mapNotNull { it.trim().toIntOrNull() }.filter { it > 0 }
            .ifEmpty { DEFAULT_WATER_PRESETS }
    }

    private fun loadPresets(key: String, default: List<ServingPreset>): List<ServingPreset> {
        val raw = prefs.getString(key, null) ?: return default
        return try {
            val parsed = deserializePresets(raw)
            parsed.ifEmpty { default }
        } catch (e: Exception) {
            default
        }
    }

    private fun serializePresets(presets: List<ServingPreset>): String {
        val arr = JSONArray()
        presets.forEach { p ->
            arr.put(JSONObject().put("label", p.label).put("grams", p.grams.toDouble()))
        }
        return arr.toString()
    }

    private fun deserializePresets(raw: String): List<ServingPreset> {
        val arr = JSONArray(raw)
        val result = mutableListOf<ServingPreset>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val label = obj.optString("label").trim()
            val grams = obj.optDouble("grams", 0.0).toFloat()
            if (label.isNotEmpty() && grams > 0f) result.add(ServingPreset(label, grams))
        }
        return result
    }

    // --- Per-screen widget layout (order + show/hide) ---

    private val _widgetLayouts = MutableStateFlow(loadWidgetLayouts())
    /** Map of screenId -> saved widget order/visibility. Merge with the code registry to render. */
    val widgetLayouts: StateFlow<Map<String, List<com.fitpal.app.domain.model.WidgetSetting>>> = _widgetLayouts

    fun setWidgetLayout(screenId: String, settings: List<com.fitpal.app.domain.model.WidgetSetting>) {
        val updated = _widgetLayouts.value.toMutableMap().apply { put(screenId, settings) }
        prefs.edit().putString(KEY_WIDGET_LAYOUTS, serializeWidgetLayouts(updated)).apply()
        _widgetLayouts.value = updated
    }

    /** All screens' layouts as JSON (for the backup file). */
    fun exportWidgetLayoutsJson(): String = serializeWidgetLayouts(_widgetLayouts.value)

    /** Restore layouts from a backup's JSON; unknown cards are dropped when each screen resolves. */
    fun importWidgetLayoutsJson(json: String) {
        prefs.edit().putString(KEY_WIDGET_LAYOUTS, json).apply()
        _widgetLayouts.value = loadWidgetLayouts()
        // A backup from before the strip: give its Home the same move every install got.
        val home = com.fitpal.app.domain.model.ScreenWidgets.HOME
        _widgetLayouts.value[home]?.takeIf { it.isNotEmpty() }?.let { saved ->
            val migrated = com.fitpal.app.domain.model.ScreenWidgets.migrateHomeToStrip(saved)
            if (migrated != saved) setWidgetLayout(home, migrated)
        }
    }

    private fun loadWidgetLayouts(): Map<String, List<com.fitpal.app.domain.model.WidgetSetting>> {
        val raw = prefs.getString(KEY_WIDGET_LAYOUTS, null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            buildMap {
                obj.keys().forEach { screenId ->
                    val arr = obj.optJSONArray(screenId) ?: return@forEach
                    val list = ArrayList<com.fitpal.app.domain.model.WidgetSetting>(arr.length())
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val key = o.optString("key").takeIf { it.isNotBlank() } ?: continue
                        list.add(
                            com.fitpal.app.domain.model.WidgetSetting(
                                key = key,
                                enabled = o.optBoolean("on", true),
                                size = com.fitpal.app.domain.model.CardSize.entries.firstOrNull { it.name == o.optString("size") },
                                variant = o.optString("variant").takeIf { it.isNotBlank() },
                                placement = com.fitpal.app.domain.model.TrackerPlacement.entries.firstOrNull { it.name == o.optString("placement") }
                            )
                        )
                    }
                    put(screenId, list)
                }
            }
        } catch (e: Exception) {
            emptyMap()
        }
    }

    private fun serializeWidgetLayouts(map: Map<String, List<com.fitpal.app.domain.model.WidgetSetting>>): String {
        val obj = JSONObject()
        map.forEach { (screenId, list) ->
            val arr = JSONArray()
            list.forEach { s ->
                val o = JSONObject().put("key", s.key).put("on", s.enabled)
                s.size?.let { o.put("size", it.name) }
                s.variant?.let { o.put("variant", it) }
                s.placement?.let { o.put("placement", it.name) }
                arr.put(o)
            }
            obj.put(screenId, arr)
        }
        return obj.toString()
    }

    /**
     * Once per install: the Analytics summary tiles go off (docs/redesign/07 — the takeaways card
     * replaced them at the top). They can be switched back on in the layout editor.
     */
    fun migrateAnalyticsTilesOff() {
        if (prefs.getBoolean(KEY_ANALYTICS_TILES_MIGRATED, false)) return
        val id = com.fitpal.app.domain.model.ScreenWidgets.ANALYTICS
        _widgetLayouts.value[id]?.takeIf { it.isNotEmpty() }?.let {
            setWidgetLayout(id, com.fitpal.app.domain.model.ScreenWidgets.migrateAnalyticsTilesOff(it))
        }
        prefs.edit().putBoolean(KEY_ANALYTICS_TILES_MIGRATED, true).apply()
    }

    // --- Analytics sections the user folded away (default: all open) ---

    private val _analyticsCollapsed = MutableStateFlow(
        prefs.getStringSet(KEY_ANALYTICS_COLLAPSED, emptySet())?.toSet() ?: emptySet()
    )
    val analyticsCollapsed: StateFlow<Set<String>> = _analyticsCollapsed

    fun setAnalyticsCollapsed(sections: Set<String>) {
        prefs.edit().putStringSet(KEY_ANALYTICS_COLLAPSED, sections).apply()
        _analyticsCollapsed.value = sections
    }

    // --- Analytics: spotlighted widgets + switchable-card view choices ---
    // Persisted so a long-press highlight and the last-picked card mode survive a restart.

    private val _analyticsSpotlight = MutableStateFlow(
        prefs.getStringSet(KEY_ANALYTICS_SPOTLIGHT, emptySet())?.toSet() ?: emptySet()
    )
    val analyticsSpotlight: StateFlow<Set<String>> = _analyticsSpotlight

    fun setAnalyticsSpotlight(set: Set<String>) {
        prefs.edit().putStringSet(KEY_ANALYTICS_SPOTLIGHT, set).apply()
        _analyticsSpotlight.value = set
    }

    /**
     * Analytics cards the user switched to their "Lifetime" view (weight / macros / micros).
     * Persisted so the choice survives leaving the tab and a full restart.
     */
    private val _analyticsLifetime = MutableStateFlow(
        prefs.getStringSet(KEY_ANALYTICS_LIFETIME, emptySet())?.toSet() ?: emptySet()
    )
    val analyticsLifetime: StateFlow<Set<String>> = _analyticsLifetime

    fun setAnalyticsLifetime(set: Set<String>) {
        prefs.edit().putStringSet(KEY_ANALYTICS_LIFETIME, set).apply()
        _analyticsLifetime.value = set
    }

    // --- Collection: which category / subcategory sections are collapsed ---
    // Persisted so collapsing a category actually sticks across app restarts.

    private val _collectionCollapsed = MutableStateFlow(
        prefs.getStringSet(KEY_COLLECTION_COLLAPSED, emptySet())?.toSet() ?: emptySet()
    )
    val collectionCollapsed: StateFlow<Set<String>> = _collectionCollapsed

    fun setCollectionCollapsed(set: Set<String>) {
        prefs.edit().putStringSet(KEY_COLLECTION_COLLAPSED, set).apply()
        _collectionCollapsed.value = set
    }

    private val _analyticsViews = MutableStateFlow(loadViews())
    val analyticsViews: StateFlow<Map<String, Int>> = _analyticsViews

    fun setAnalyticsView(title: String, index: Int) {
        val updated = _analyticsViews.value.toMutableMap().apply { put(title, index) }
        prefs.edit().putString(KEY_ANALYTICS_VIEWS, serializeViews(updated)).apply()
        _analyticsViews.value = updated
    }

    private fun loadViews(): Map<String, Int> {
        val raw = prefs.getString(KEY_ANALYTICS_VIEWS, null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            buildMap { obj.keys().forEach { k -> put(k, obj.optInt(k, 0)) } }
        } catch (e: Exception) {
            emptyMap()
        }
    }

    private fun serializeViews(map: Map<String, Int>): String {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        return obj.toString()
    }

    companion object {
        private const val KEY_CALORIE_GOAL = "daily_calorie_goal"
        private const val KEY_STEP_CAL_REDUCTION = "step_cal_reduction_pct"
        private const val KEY_CALISTAPP_SYNC = "calistapp_sync_enabled"
        private const val KEY_STEPS_SYNCED_AT = "steps_last_synced_at"
        private const val KEY_HF_TOKEN = "hf_token"
        private const val KEY_GEMINI_KEY = "gemini_api_key"
        private const val KEY_ONLINE_AI_ENABLED = "online_ai_enabled"
        private const val KEY_PERSONAL_CONTEXT = "personal_context"
        private const val KEY_HABIT_SUMMARY = "habit_summary"
        private const val KEY_MEMORY_FOLDED_AT = "memory_folded_at"
        private const val KEY_TAG_SETTINGS = "tag_settings"
        private const val KEY_WATCH_STEPS = "watch_steps_by_date"
        private const val KEY_AUTO_CHECK_UPDATES = "auto_check_updates"
        private const val KEY_AUTO_INSTALL_UPDATES = "auto_install_updates"
        private const val KEY_LAST_UPDATE_CHECK = "last_update_check"
        private const val KEY_SKIPPED_UPDATE = "skipped_update_version"
        private const val KEY_COMPACT_EMPTY_MEALS = "compact_empty_meals"
        private const val KEY_WATER_GOAL = "water_goal_ml"
        private const val KEY_STEP_GOAL = "step_goal"
        private const val KEY_STEP_GOAL_AUTO = "step_goal_auto"
        private const val KEY_STEP_GOAL_AUTO_DATE = "step_goal_auto_date"
        private const val KEY_WAKE_MINUTES = "your_day_wake_min"
        private const val KEY_BED_MINUTES = "your_day_bed_min"
        const val DEFAULT_WAKE_MINUTES = 7 * 60
        const val DEFAULT_BED_MINUTES = 23 * 60
        private const val KEY_ONBOARDED = "has_onboarded"
        private const val KEY_REMINDER_ENABLED = "reminder_enabled"
        private const val KEY_REMINDER_MINUTES = "reminder_minutes"
        private const val DEFAULT_REMINDER_MINUTES = 20 * 60  // 8:00 pm
        private const val KEY_BFAST_START = "meal_breakfast_start"
        private const val KEY_BFAST_END = "meal_breakfast_end"
        private const val KEY_LUNCH_START = "meal_lunch_start"
        private const val KEY_LUNCH_END = "meal_lunch_end"
        private const val KEY_DINNER_START = "meal_dinner_start"
        private const val KEY_DINNER_END = "meal_dinner_end"
        private const val KEY_FASTING_ENABLED = "fasting_enabled"
        private const val KEY_FAST_EAT_START = "fasting_eat_start"
        private const val KEY_FAST_EAT_END = "fasting_eat_end"
        private const val KEY_FASTING_WARN = "fasting_warn_on_log"
        private const val KEY_FASTING_NOTIFY = "fasting_notify"
        private const val KEY_FASTING_INTENSITY = "fasting_intensity"
        private const val KEY_FASTING_STYLE = "fasting_style"
        private const val KEY_FASTING_DRINK_RULE = "fasting_drink_rule"
        private const val KEY_HIDDEN_FOODS = "hidden_food_ids"
        private const val KEY_FASTING_GRACE = "fasting_grace"
        private const val KEY_CAFFEINE_ENABLED = "caffeine_enabled"
        private const val KEY_CAFFEINE_LIMIT = "caffeine_daily_limit_mg"
        private const val KEY_CAFFEINE_HALF_LIFE = "caffeine_half_life_h"
        private const val KEY_CAFFEINE_DRINKS = "caffeine_drinks"
        private const val KEY_CAFFEINE_QUICK = "caffeine_quick_drinks"
        private const val KEY_COLA_ZERO_ADDED = "cola_zero_added"
        private const val KEY_CAFFEINE_PLANNER_OPEN = "caffeine_planner_open"
        private const val KEY_WEIGH_IN_WIFI_ONLY = "weigh_in_wifi_only"
        private const val KEY_WEIGHT_BREAKDOWN_OPEN = "weight_breakdown_open"
        private const val KEY_HABIT_MORNING = "habit_morning_line"
        private const val KEY_HABIT_BEFORE_MEAL = "habit_before_meal"
        private const val KEY_HABIT_NOTIF_DAY = "habit_notif_day"
        private const val KEY_BODY_COMP_PROMPT_HIDDEN = "body_comp_prompt_hidden"
        private const val KEY_WEIGH_IN_WIFI_SSID = "weigh_in_wifi_ssid"
        private const val KEY_MAINTENANCE_WITH_ACTIVITY = "maintenance_with_activity"
        // "hero_drawer_open" (the drawer's open/closed state) is no longer read — the strip replaced it.
        private const val KEY_HOME_STRIP_BIGGER = "home_strip_bigger"
        private const val KEY_HOME_STRIP_TIP = "home_strip_tip"
        private const val KEY_HOME_HOLD_TIP = "home_hold_tip"
        private const val KEY_HOME_STRIP_MIGRATED = "home_strip_migrated"
        private const val KEY_ANALYTICS_TILES_MIGRATED = "analytics_tiles_off_migrated"
        private const val KEY_ANALYTICS_COLLAPSED = "analytics_collapsed"
        private const val KEY_CLOCK_24H = "clock_24h"
        private const val KEY_COACH_ENABLED = "coach_enabled"
        private const val KEY_PLANNER_ENABLED = "planner_enabled"
        private const val KEY_LAND_ENABLED = "land_enabled"
        private const val KEY_NAV_LAND_MIGRATED = "nav_land_migrated"
        private const val KEY_FOOD_PROFILE = "food_profile"
        private const val KEY_LAST_PLAN_REQUEST = "last_plan_request"
        private const val KEY_SHOPPING_CHECKED = "shopping_checked"
        private const val KEY_NAV_COACH_MIGRATED = "nav_coach_migrated"
        private const val KEY_SEEN_REVIEWS = "seen_reviews"
        private const val KEY_DISMISSED_SUGGESTIONS = "dismissed_suggestions"
        private const val KEY_DISMISSED_REVIEWS = "dismissed_reviews"
        private const val KEY_SUGGESTION_SHOWN = "suggestion_shown_on"
        private const val KEY_SUGGESTION_HIDDEN = "suggestion_hidden_on"
        private const val KEY_APPEARANCE = "appearance"
        private const val KEY_NAV_CONFIG = "nav_config"

        /** How many "I ate earlier" fasting corrections are allowed per calendar month. */
        const val FASTING_BACKDATE_LIMIT = 3
        private const val KEY_MACRO_PROTEIN = "macro_protein"
        private const val KEY_MACRO_FAT = "macro_fat"
        private const val KEY_MACRO_CARBS = "macro_carbs"
        private const val KEY_MACRO_FIBER = "macro_fiber"

        /** Auto hydration target: ~35 ml of water per kg of body weight. */
        const val WATER_ML_PER_KG = 35f
        fun autoWaterGoal(weightKg: Float): Int = (WATER_ML_PER_KG * (if (weightKg > 0f) weightKg else 70f)).toInt()
        private const val KEY_GEMINI_QUOTA_MAP = "gemini_quota_exhausted_map"
        private const val KEY_GEMINI_MODEL = "gemini_model"
        private const val KEY_GEMINI_MODEL2 = "gemini_model_2"
        private const val KEY_GEMINI_MODEL3 = "gemini_model_3"
        // The plain "gemini-3-flash" id can 404 depending on account/region; the "-preview"
        // id is the reliably-available Gemini 3 Flash. Editable in Settings if this changes.
        const val DEFAULT_GEMINI_MODEL = "gemini-3-flash-preview"
        const val DEFAULT_GEMINI_MODEL2 = "gemini-flash-latest"
        const val DEFAULT_GEMINI_MODEL3 = "gemini-2.5-flash"

        // The dedicated fast trio for the dietary-rule check — quick, cheap, non-thinking models.
        private const val KEY_FAST_MODEL = "fast_model"
        private const val KEY_FAST_MODEL2 = "fast_model_2"
        private const val KEY_FAST_MODEL3 = "fast_model_3"
        const val DEFAULT_FAST_MODEL = "gemini-flash-lite-latest"
        const val DEFAULT_FAST_MODEL2 = "gemini-2.5-flash-lite"
        const val DEFAULT_FAST_MODEL3 = "gemini-2.0-flash"
        // Per-rule "already notified today" stamps, so the over-limit notification fires once a day.
        private const val KEY_DIETARY_NOTIFIED = "dietary_notified_map"
        private const val KEY_SEX = "profile_sex"
        private const val KEY_AGE = "profile_age"
        private const val KEY_HEIGHT = "profile_height_cm"
        private const val KEY_FITNESS_GOAL = "fitness_goal"

        // Reuse the old key for meals so existing custom presets carry over.
        private const val KEY_MEAL_PRESETS = "serving_presets"
        private const val KEY_DRINK_PRESETS = "drink_presets"
        private const val KEY_WATER_PRESETS = "water_presets"
        private val DEFAULT_WATER_PRESETS = listOf(200, 330, 500)

        private const val KEY_ANALYTICS_SPOTLIGHT = "analytics_spotlight"
        private const val KEY_ANALYTICS_VIEWS = "analytics_views"
        private const val KEY_ANALYTICS_LIFETIME = "analytics_lifetime"
        private const val KEY_COLLECTION_COLLAPSED = "collection_collapsed"
        private const val KEY_WIDGET_LAYOUTS = "widget_layouts"

        private val DEFAULT_MEAL_PRESETS = listOf(
            ServingPreset("Small", 100f),
            ServingPreset("Medium", 200f),
            ServingPreset("Large", 350f)
        )

        private val DEFAULT_DRINK_PRESETS = listOf(
            ServingPreset("Glass", 250f),
            ServingPreset("Can", 330f),
            ServingPreset("Bottle", 500f)
        )
    }
}
