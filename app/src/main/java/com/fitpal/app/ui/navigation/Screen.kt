package com.fitpal.app.ui.navigation

import android.net.Uri

/**
 * All screens in the app. Used for navigation routing.
 */
sealed class Screen(val route: String) {
    /**
     * First-run intro + setup. [ARG_REPLAY] = opened again from Settings: it starts from your current
     * settings and returns to where you came from, instead of landing on Home.
     */
    data object Onboarding : Screen("onboarding?replay={replay}") {
        const val ARG_REPLAY = "replay"
        fun buildRoute(replay: Boolean = false): String = if (replay) "onboarding?replay=true" else "onboarding"
    }
    data object Home : Screen("home")
    /**
     * The weigh-in, as a dialog over whatever's behind it — opened by the weigh-in notification and
     * both weight cards, so there's one way in and it can't get lost.
     */
    data object WeighIn : Screen("weigh_in")
    /** Write feedback to the developer (opens the email app, pre-filled). */
    data object Feedback : Screen("feedback")
    /** Every home-screen widget, previewed in the look you pick, with "Add to home screen". */
    data object WidgetGallery : Screen("widget_gallery")
    data object AddFood : Screen("add_food")
    /** Global fuzzy search over everything the user has ever logged (foods + exercises). */
    data object Search : Screen("search")
    data object Camera : Screen("camera")
    data object Gallery : Screen("gallery")
    data object ManualEntry : Screen("manual_entry")
    data object CustomFood : Screen("custom_food?barcode={barcode}") {
        const val ARG_BARCODE = "barcode"
        /** Optionally pre-link the custom food to a scanned barcode (so the next scan finds it). */
        fun buildRoute(barcode: String? = null): String =
            if (barcode == null) "custom_food" else "custom_food?barcode=$barcode"
    }
    data object DescribeFood : Screen("describe_food")
    data object LogExercise : Screen("log_exercise")
    data object Barcode : Screen("barcode")
    data object Analytics : Screen("analytics")
    data object Collection : Screen("collection")
    /** The Coach tab (docs/redesign/10): today's overview, reviews and the meal planner. */
    data object Coach : Screen("coach")
    /** "Your food profile" — the planner's permanent form. */
    data object FoodProfile : Screen("food_profile")
    /** What the AI coach knows about the user (the 17 Nov review, #2). */
    data object CoachMemory : Screen("coach_memory")
    /** "What should I order?" — the coach's picks for one read menu (spec 20 §4). */
    data object MenuResult : Screen("menu_result/{scanId}") {
        const val ARG_ID = "scanId"
        fun buildRoute(scanId: Long): String = "menu_result/$scanId"
    }
    /** One plan's recipes (a meal, a day or a week); "saved" lists the ideas kept for later. */
    data object PlanResults : Screen("plan_results/{requestId}") {
        const val ARG_REQUEST_ID = "requestId"
        const val SAVED = "saved"
        fun buildRoute(requestId: String): String = "plan_results/$requestId"
    }
    /** A planned meal's recipe — read, adjust the ingredients, cook, log. */
    data object PlannedMeal : Screen("planned_meal/{id}?cook={cook}") {
        const val ARG_ID = "id"
        const val ARG_COOK = "cook"
        /** [cook] opens it in cooking mode ("Cook again"). */
        fun buildRoute(id: Long, cook: Boolean = false): String = "planned_meal/$id" + if (cook) "?cook=true" else ""
    }
    data object MyPlans : Screen("my_plans")
    data object MyRecipes : Screen("my_recipes")
    /** "The Trail" — the motivation game (see GAME_DESIGN.md). Replaced the old garden. */
    data object Trail : Screen("trail")
    data object Settings : Screen("settings")
    data object ModelSetup : Screen("model_setup")

    /** Detail view for a logged meal entry, navigated from Home. */
    data object EntryDetail : Screen("entry_detail/{entryId}") {
        const val ARG_ENTRY_ID = "entryId"
        fun buildRoute(entryId: Long): String = "entry_detail/$entryId"
    }

    /** Multi-dish view of a whole logged meal (one photo/describe generation), from Home. */
    data object MealGroup : Screen("meal_group/{mealLogId}") {
        const val ARG_MEAL_LOG_ID = "mealLogId"
        fun buildRoute(mealLogId: Long): String = "meal_group/$mealLogId"
    }

    /** Reorder / show-hide the widgets of a given screen (Home, Analytics, …). */
    data object CustomizeWidgets : Screen("customize_widgets/{screenId}") {
        const val ARG_SCREEN_ID = "screenId"
        fun buildRoute(screenId: String): String = "customize_widgets/$screenId"
    }

    /** Water detail for a day: sources breakdown, entries, and editable quick-add presets. */
    data object WaterDetail : Screen("water_detail/{date}") {
        const val ARG_DATE = "date"
        fun buildRoute(date: String): String = "water_detail/$date"
    }

    // ---- Tracker pages (docs/redesign/01-tracker-template.md): one per tracker, for a day ----

    /** Steps for a day: the goal ring, the week, where the count comes from. */
    data object Steps : Screen("steps/{date}") {
        const val ARG_DATE = "date"
        fun buildRoute(date: String): String = "steps/$date"
    }

    /** Caffeine for a day, judged against bedtime. */
    data object Caffeine : Screen("caffeine/{date}") {
        const val ARG_DATE = "date"
        fun buildRoute(date: String): String = "caffeine/$date"
    }

    /** The fasting window for a day: the band, the week, the streak and passes. */
    data object Fasting : Screen("fasting/{date}") {
        const val ARG_DATE = "date"
        fun buildRoute(date: String): String = "fasting/$date"
    }

    /** Weight: log today, the trend, every weigh-in. */
    data object Weight : Screen("weight")

    /** The food limits for a day; [focus] picks which limit's week to show first. */
    data object Limits : Screen("limits/{date}?focus={focus}") {
        const val ARG_DATE = "date"
        const val ARG_FOCUS = "focus"
        fun buildRoute(date: String, focus: String? = null): String = "limits/$date" + (focus?.let { "?focus=$it" } ?: "")
    }

    /**
     * Calories in vs. out for a period, opened from the Analytics "Calorie balance" card.
     * range = WEEK/MONTH, anchor = the ISO date the period is built around (so it opens on
     * exactly the week/30 days Analytics was showing).
     */
    data object CalorieDetail : Screen("calorie_detail/{range}/{anchor}") {
        const val ARG_RANGE = "range"
        const val ARG_ANCHOR = "anchor"
        fun buildRoute(range: String, anchor: String): String = "calorie_detail/$range/$anchor"
    }

    /** Full detail of a saved (gallery) food — image, ingredients, AI analysis — with log/delete. */
    data object GalleryFoodDetail : Screen("gallery_food/{foodId}") {
        const val ARG_FOOD_ID = "foodId"
        fun buildRoute(foodId: Long): String = "gallery_food/$foodId"
    }

    /** Analysis of a logged exercise — breakdown, intensity, AI tips. */
    data object ExerciseDetail : Screen("exercise_detail/{id}") {
        const val ARG_ID = "id"
        fun buildRoute(id: Long): String = "exercise_detail/$id"
    }

    /**
     * One category of settings opened from the Settings hub (Android-style sub-screen). [ARG_FOCUS]
     * (optional) is a section to scroll to and highlight — set by a settings search result.
     */
    data object SettingsCategory : Screen("settings_category/{category}?focus={focus}") {
        const val ARG_CATEGORY = "category"
        const val ARG_FOCUS = "focus"
        fun buildRoute(category: String, focus: String? = null): String =
            "settings_category/$category" + (focus?.let { "?focus=$it" } ?: "")
    }

    /**
     * A saved AI overview for a period. period = daily/weekly/monthly,
     * periodKey identifies which one (a date, a week-start date, or "YYYY-MM").
     */
    data object AiReview : Screen("ai_review/{period}/{periodKey}") {
        const val ARG_PERIOD = "period"
        const val ARG_PERIOD_KEY = "periodKey"
        fun buildRoute(period: String, periodKey: String): String = "ai_review/$period/$periodKey"
    }

    /**
     * Analysis screen takes an optional image URI to analyze.
     * Navigating with no URI (e.g. from the camera stub) is allowed.
     */
    data object Analysis : Screen("analysis?imageUri={imageUri}") {
        const val ARG_IMAGE_URI = "imageUri"

        /** Build the navigation route, optionally with an image to analyze. */
        fun buildRoute(imageUri: String? = null): String =
            if (imageUri == null) "analysis"
            else "analysis?imageUri=${Uri.encode(imageUri)}"
    }
}
