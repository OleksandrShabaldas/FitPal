package com.fitpal.app.ui.navigation

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import com.fitpal.app.ui.theme.LookState
import com.fitpal.app.ui.theme.LookStyle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.compose.ui.window.DialogProperties
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.dialog
import com.fitpal.app.ui.screen.feedback.FeedbackScreen
import com.fitpal.app.ui.screen.weighin.WeighInRoute
import com.fitpal.app.ui.screen.widgets.WidgetGalleryScreen
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.fitpal.app.R
import com.fitpal.app.ui.screen.addfood.AddFoodScreen
import com.fitpal.app.ui.screen.aireview.AiReviewScreen
import com.fitpal.app.ui.screen.analysis.AnalysisScreen
import com.fitpal.app.ui.screen.analytics.AnalyticsScreen
import com.fitpal.app.ui.screen.caloriedetail.CalorieDetailScreen
import com.fitpal.app.ui.screen.barcode.BarcodeScreen
import com.fitpal.app.ui.screen.camera.CameraScreen
import com.fitpal.app.ui.screen.collection.CollectionScreen
import com.fitpal.app.ui.screen.custom.CustomFoodScreen
import com.fitpal.app.ui.screen.customize.CustomizeWidgetsScreen
import com.fitpal.app.ui.screen.describe.DescribeFoodScreen
import com.fitpal.app.ui.screen.exercise.DescribeExerciseScreen
import com.fitpal.app.ui.screen.exercise.ExerciseDetailScreen
import com.fitpal.app.ui.screen.gallery.GalleryFoodDetailScreen
import com.fitpal.app.ui.screen.home.HomeScreen
import com.fitpal.app.ui.screen.search.SearchScreen
import com.fitpal.app.ui.screen.manual.ManualEntryScreen
import com.fitpal.app.ui.screen.meal.MealScreen
import com.fitpal.app.ui.screen.modelsetup.ModelSetupScreen
import com.fitpal.app.ui.screen.onboarding.OnboardingScreen
import com.fitpal.app.ui.screen.settings.SettingsScreen
import com.fitpal.app.ui.screen.settings.SettingsCategoryScreen
import com.fitpal.app.ui.screen.water.WaterDetailScreen

/** Bottom space the floating/docked bar takes on the current screen (0 when there's no bar). */
val LocalBottomBarInset = androidx.compose.runtime.compositionLocalOf { 0.dp }

/** The screen behind a bottom-bar tab. */
private fun com.fitpal.app.domain.model.NavTab.route(): String = when (this) {
    com.fitpal.app.domain.model.NavTab.HOME -> Screen.Home.route
    com.fitpal.app.domain.model.NavTab.ANALYTICS -> Screen.Analytics.route
    com.fitpal.app.domain.model.NavTab.LAND -> Screen.Land.route
    com.fitpal.app.domain.model.NavTab.COACH -> Screen.Coach.route
    com.fitpal.app.domain.model.NavTab.COLLECTION -> Screen.Collection.route
    com.fitpal.app.domain.model.NavTab.SETTINGS -> Screen.Settings.route
}

@Composable
fun FitPalNavHost(
    navConfig: com.fitpal.app.domain.model.NavConfig = com.fitpal.app.domain.model.NavConfig(),
    pendingRoute: String? = null,
    onPendingRouteHandled: () -> Unit = {},
    startOnboarding: Boolean = false
) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    // Shared blur source: the nav bar samples whatever the screens draw behind it.
    val hazeState = remember { HazeState() }

    // Ask once for notification permission (Android 13+) so background-analysis updates show. On a
    // first launch the intro asks at its reminders step instead (with the reason next to it), so the
    // system prompt doesn't pop over the welcome screen.
    val context = LocalContext.current
    val notifPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(Unit) {
        if (!startOnboarding &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val safeBack: () -> Unit = {
        if (navController.previousBackStackEntry != null) {
            navController.popBackStack()
        }
    }

    val goHome: () -> Unit = {
        navController.navigate(Screen.Home.route) {
            popUpTo(Screen.Home.route) { inclusive = true }
        }
    }

    val currentRoute = currentDestination?.route
    // The bottom bar's tabs, in the user's order (Settings → Home & screens → Bottom bar).
    val tabs = navConfig.shownTabs
    val tabRoutes = tabs.map { it.route() }
    val currentTab = tabs.firstOrNull { it.route() == currentRoute }
    val showBottomBar = currentTab != null
    // FitLand's page lives here, above the destinations, so leaving its tab and coming back doesn't load it again.
    val landModel = androidx.hilt.navigation.compose.hiltViewModel<com.fitpal.app.ui.screen.land.LandViewModel>()
    val land = landModel.web
    val tileWaits by landModel.waiting.collectAsStateWithLifecycle()
    val onLand = currentRoute == Screen.Land.route

    val navTo: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    // Swiping sideways on a tab moves to its neighbour in the bar's order (nothing past the ends).
    fun neighbour(tab: com.fitpal.app.domain.model.NavTab, step: Int): () -> Unit = {
        val i = tabs.indexOf(tab)
        tabs.getOrNull(i + step)?.let { navTo(it.route()) }
    }
    val openAddMenu: () -> Unit = { navController.navigate(Screen.AddFood.route) }
    val onPlus: () -> Unit = {
        when (navConfig.plus) {
            com.fitpal.app.domain.model.PlusAction.MENU -> openAddMenu()
            com.fitpal.app.domain.model.PlusAction.CAMERA -> navController.navigate(Screen.Camera.route)
            com.fitpal.app.domain.model.PlusAction.DESCRIBE -> navController.navigate(Screen.DescribeFood.route)
        }
    }

    // A notification ("meal analysed — tap to review") or a home-screen widget asked for a screen.
    // A main tab lands on the tab itself, clearing whatever was open over it — not a tab-bar switch,
    // which would restore that tab's saved sub-screens (a widget tap would reopen the last screen
    // instead of Home). Anything else opens over whatever's showing.
    LaunchedEffect(pendingRoute) {
        if (pendingRoute != null) {
            val mainRoutes = setOf(Screen.Home.route, Screen.Analytics.route, Screen.Collection.route, Screen.Settings.route) + tabRoutes
            if (pendingRoute in mainRoutes) {
                navController.navigate(pendingRoute) {
                    popUpTo(navController.graph.findStartDestination().id)
                    launchSingleTop = true
                }
            } else {
                navController.navigate(pendingRoute) { launchSingleTop = true }
            }
            onPendingRouteHandled()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        // No system-bar insets here: each screen's backdrop draws under the status and gesture bars and
        // pads its own content (GradientBackdrop), so no strip of window colour shows above it (#11).
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        // How much of the bottom the bar covers on this screen, for screens that weren't built as tabs.
        androidx.compose.runtime.CompositionLocalProvider(LocalBottomBarInset provides (if (showBottomBar) 110.dp else 0.dp)) {
        // Material You grows a new page out of what was tapped, so it watches where taps land.
        val tapWatch = if (LookState.style == LookStyle.MATERIAL) with(LookTransitions) { Modifier.watchTaps() } else Modifier
        val tabRouteSet = tabRoutes.toSet()
        Box(modifier = Modifier.fillMaxSize().then(tapWatch)) {
        NavHost(
            navController = navController,
            startDestination = if (startOnboarding) Screen.Onboarding.route else Screen.Home.route,
            modifier = Modifier.padding(innerPadding)
                // A web page can't be blurred, and trying to is slow: over FitLand the bar is a film instead.
                .then(if (onLand) Modifier else Modifier.hazeSource(hazeState)),
            // Per look (LookTransitions): Glow and Paper keep Navigation's own 700 ms cross-fade.
            enterTransition = { LookTransitions.enter(this, tabRouteSet, pop = false) },
            exitTransition = { LookTransitions.exit(this, tabRouteSet, pop = false) },
            popEnterTransition = { LookTransitions.enter(this, tabRouteSet, pop = true) },
            popExitTransition = { LookTransitions.exit(this, tabRouteSet, pop = true) }
        ) {
            composable(
                route = Screen.Onboarding.route,
                arguments = listOf(
                    navArgument(Screen.Onboarding.ARG_REPLAY) {
                        type = NavType.BoolType
                        defaultValue = false
                    }
                )
            ) { entry ->
                val replay = entry.arguments?.getBoolean(Screen.Onboarding.ARG_REPLAY) == true
                OnboardingScreen(
                    replay = replay,
                    onFinish = {
                        if (replay) {
                            safeBack()
                        } else {
                            navController.navigate(Screen.Home.route) {
                                popUpTo(Screen.Onboarding.route) { inclusive = true }
                            }
                        }
                    }
                )
            }

            // The weigh-in floats over whatever's behind it — the notification, the Home weight card
            // and the Analytics weight card all open this one destination.
            dialog(
                route = Screen.WeighIn.route,
                dialogProperties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                WeighInRoute(
                    onDone = safeBack,
                    onOpenTrend = {
                        navController.popBackStack()
                        navController.navigate(Screen.Weight.route)
                    }
                )
            }

            composable(Screen.Feedback.route) {
                FeedbackScreen(onBack = safeBack)
            }

            composable(Screen.WidgetGallery.route) {
                WidgetGalleryScreen(onBack = safeBack)
            }

            composable(Screen.Home.route) {
                HomeScreen(
                    onOpenWeighIn = { navController.navigate(Screen.WeighIn.route) },
                    onAddFood = { navController.navigate(Screen.AddFood.route) },
                    onOpenSearch = { navController.navigate(Screen.Search.route) },
                    onEntryClick = { entryId ->
                        navController.navigate(Screen.EntryDetail.buildRoute(entryId))
                    },
                    onGroupClick = { mealLogId ->
                        navController.navigate(Screen.MealGroup.buildRoute(mealLogId))
                    },
                    onOpenReview = { period, key ->
                        navController.navigate(Screen.AiReview.buildRoute(period, key))
                    },
                    onOpenAnalytics = { navTo(Screen.Analytics.route) },
                    onOpenPlannedMeal = { id -> navController.navigate(Screen.PlannedMeal.buildRoute(id)) },
                    onLogExercise = { navController.navigate(Screen.LogExercise.route) },
                    onExerciseClick = { id -> navController.navigate(Screen.ExerciseDetail.buildRoute(id)) },
                    onOpenWater = { date -> navController.navigate(Screen.WaterDetail.buildRoute(date)) },
                    onOpenSteps = { date -> navController.navigate(Screen.Steps.buildRoute(date)) },
                    onOpenCaffeine = { date -> navController.navigate(Screen.Caffeine.buildRoute(date)) },
                    onOpenFasting = { date -> navController.navigate(Screen.Fasting.buildRoute(date)) },
                    onOpenWeight = { navController.navigate(Screen.Weight.route) },
                    onOpenLimits = { date, kind -> navController.navigate(Screen.Limits.buildRoute(date, kind)) },
                    onSwipeToNextScreen = neighbour(com.fitpal.app.domain.model.NavTab.HOME, +1)
                )
            }

            composable(Screen.Search.route) {
                SearchScreen(onBack = safeBack)
            }

            composable(Screen.Analytics.route) {
                AnalyticsScreen(
                    onOpenReview = { period, key ->
                        navController.navigate(Screen.AiReview.buildRoute(period, key))
                    },
                    onSwipeToHome = neighbour(com.fitpal.app.domain.model.NavTab.ANALYTICS, -1),
                    onSwipeToCollection = neighbour(com.fitpal.app.domain.model.NavTab.ANALYTICS, +1),
                    onOpenDay = { navTo(Screen.Home.route) },
                    onOpenCalorieDetail = { range, anchor ->
                        navController.navigate(Screen.CalorieDetail.buildRoute(range, anchor))
                    },
                    onOpenWeight = { navController.navigate(Screen.Weight.route) },
                    onOpenFasting = { date -> navController.navigate(Screen.Fasting.buildRoute(date)) },
                    onOpenCaffeine = { date -> navController.navigate(Screen.Caffeine.buildRoute(date)) },
                    onOpenLimits = { date, kind -> navController.navigate(Screen.Limits.buildRoute(date, kind)) }
                )
            }

            composable(
                route = Screen.CalorieDetail.route,
                arguments = listOf(
                    navArgument(Screen.CalorieDetail.ARG_RANGE) { type = NavType.StringType },
                    navArgument(Screen.CalorieDetail.ARG_ANCHOR) { type = NavType.StringType }
                )
            ) {
                CalorieDetailScreen(
                    onBack = safeBack,
                    onOpenDay = { navTo(Screen.Home.route) }
                )
            }

            composable(Screen.Collection.route) {
                CollectionScreen(
                    onOpenRecipe = { id, cook -> navController.navigate(Screen.PlannedMeal.buildRoute(id, cook)) },
                    onOpenFood = { foodId -> navController.navigate(Screen.GalleryFoodDetail.buildRoute(foodId)) },
                    onSwipeToAnalytics = neighbour(com.fitpal.app.domain.model.NavTab.COLLECTION, -1),
                    onSwipeToSettings = neighbour(com.fitpal.app.domain.model.NavTab.COLLECTION, +1)
                )
            }

            composable(Screen.Land.route) {
                com.fitpal.app.ui.screen.land.LandScreen(
                    web = land,
                    // What the bar covers above the gesture bar: Material's is a plain bar, the others have the raised +.
                    barHeight = if (!showBottomBar) 0.dp else if (LookState.style == LookStyle.MATERIAL && navConfig.style != com.fitpal.app.domain.model.NavStyle.FLOATING) 84.dp else 98.dp,
                    onOpen = { route -> navController.navigate(route) { launchSingleTop = true } }
                )
            }

            // ---- The Coach tab and the meal planner (docs/redesign/10) ----
            composable(Screen.Coach.route) {
                com.fitpal.app.ui.screen.coach.CoachScreen(
                    onOpenReview = { period, key -> navController.navigate(Screen.AiReview.buildRoute(period, key)) },
                    onOpenPlan = { id -> navController.navigate(Screen.PlanResults.buildRoute(id)) },
                    onOpenPlans = { navController.navigate(Screen.MyPlans.route) },
                    onOpenRecipes = { navController.navigate(Screen.MyRecipes.route) },
                    onOpenFoodProfile = { navController.navigate(Screen.FoodProfile.route) },
                    onOpenMemory = { navController.navigate(Screen.CoachMemory.route) },
                    onOpenMenu = { id -> navController.navigate(Screen.MenuResult.buildRoute(id)) },
                    onSwipeRight = neighbour(com.fitpal.app.domain.model.NavTab.COACH, -1),
                    onSwipeLeft = neighbour(com.fitpal.app.domain.model.NavTab.COACH, +1)
                )
            }
            composable(Screen.FoodProfile.route) {
                com.fitpal.app.ui.screen.coach.FoodProfileScreen(onBack = safeBack)
            }
            composable(
                route = Screen.MenuResult.route,
                arguments = listOf(navArgument(Screen.MenuResult.ARG_ID) { type = NavType.StringType })
            ) {
                com.fitpal.app.ui.screen.coach.MenuResultScreen(
                    onBack = safeBack,
                    onOpenMeal = { navController.navigate(Screen.DescribeFood.route) }
                )
            }
            composable(Screen.CoachMemory.route) {
                com.fitpal.app.ui.screen.coach.CoachMemoryScreen(onBack = safeBack)
            }
            composable(
                route = Screen.PlanResults.route,
                arguments = listOf(navArgument(Screen.PlanResults.ARG_REQUEST_ID) { type = NavType.StringType })
            ) {
                com.fitpal.app.ui.screen.coach.PlanResultsScreen(
                    onBack = safeBack,
                    onOpenRecipe = { id -> navController.navigate(Screen.PlannedMeal.buildRoute(id)) }
                )
            }
            composable(
                route = Screen.PlannedMeal.route,
                arguments = listOf(
                    navArgument(Screen.PlannedMeal.ARG_ID) { type = NavType.StringType },
                    navArgument(Screen.PlannedMeal.ARG_COOK) { type = NavType.BoolType; defaultValue = false }
                )
            ) { entry ->
                com.fitpal.app.ui.screen.coach.RecipeScreen(
                    onBack = safeBack, onLogged = safeBack, startCooking = entry.arguments?.getBoolean(Screen.PlannedMeal.ARG_COOK) == true
                )
            }
            composable(Screen.MyPlans.route) {
                com.fitpal.app.ui.screen.coach.MyPlansScreen(
                    onBack = safeBack,
                    onOpen = { id -> navController.navigate(Screen.PlannedMeal.buildRoute(id)) },
                    onOpenPlan = { id -> navController.navigate(Screen.PlanResults.buildRoute(id)) }
                )
            }
            composable(Screen.MyRecipes.route) {
                com.fitpal.app.ui.screen.coach.MyRecipesScreen(
                    onBack = safeBack,
                    onOpen = { id, cook -> navController.navigate(Screen.PlannedMeal.buildRoute(id, cook)) },
                    onOpenIdeas = { navController.navigate(Screen.PlanResults.buildRoute(Screen.PlanResults.SAVED)) }
                )
            }

            composable(Screen.AddFood.route) {
                AddFoodScreen(
                    onTakePhoto = { navController.navigate(Screen.Camera.route) },
                    onImagePicked = { uri ->
                        navController.navigate(Screen.Analysis.buildRoute(uri.toString()))
                    },
                    onDescribeToAI = { navController.navigate(Screen.DescribeFood.route) },
                    onScanBarcode = { navController.navigate(Screen.Barcode.route) },
                    onSelectSaved = { navController.navigate(Screen.Gallery.route) },
                    onManualEntry = { navController.navigate(Screen.ManualEntry.route) },
                    onCustomFood = { navController.navigate(Screen.CustomFood.buildRoute()) },
                    onLogExercise = { navController.navigate(Screen.LogExercise.route) },
                    onOpenWeighIn = { navController.navigate(Screen.WeighIn.route) },
                    onLogged = goHome,
                    onBack = safeBack
                )
            }

            composable(Screen.Camera.route) {
                CameraScreen(
                    onPhotoCaptured = { uri ->
                        navController.navigate(Screen.Analysis.buildRoute(uri.toString())) {
                            popUpTo(Screen.Camera.route) { inclusive = true }
                        }
                    },
                    onBack = safeBack
                )
            }

            composable(
                route = Screen.Analysis.route,
                arguments = listOf(
                    navArgument(Screen.Analysis.ARG_IMAGE_URI) {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                )
            ) {
                AnalysisScreen(
                    onMealLogged = goHome,
                    onSetupModel = { navController.navigate(Screen.ModelSetup.route) },
                    onBack = safeBack
                )
            }

            // Add food → Collection: the real "My collection" screen in quick log (the user's request, 16 Dec 2026).
            composable(Screen.Gallery.route) {
                CollectionScreen(
                    logMode = true,
                    onOpenRecipe = { id, cook -> navController.navigate(Screen.PlannedMeal.buildRoute(id, cook)) },
                    onLogged = goHome,
                    onBack = safeBack,
                    onOpenFood = { foodId -> navController.navigate(Screen.GalleryFoodDetail.buildRoute(foodId)) }
                )
            }

            composable(
                route = Screen.GalleryFoodDetail.route,
                arguments = listOf(navArgument(Screen.GalleryFoodDetail.ARG_FOOD_ID) { type = NavType.LongType })
            ) {
                GalleryFoodDetailScreen(onBack = safeBack, onLogged = goHome)
            }

            composable(Screen.ManualEntry.route) {
                ManualEntryScreen(
                    onLogged = goHome,
                    onBack = safeBack
                )
            }

            composable(
                route = Screen.CustomFood.route,
                arguments = listOf(
                    navArgument(Screen.CustomFood.ARG_BARCODE) {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                )
            ) {
                CustomFoodScreen(
                    onLogged = goHome,
                    onBack = safeBack
                )
            }

            composable(Screen.DescribeFood.route) {
                DescribeFoodScreen(
                    onLogged = goHome,
                    onGoToManual = { navController.navigate(Screen.ManualEntry.route) },
                    onSetupModel = { navController.navigate(Screen.ModelSetup.route) },
                    onBack = safeBack
                )
            }

            composable(Screen.Barcode.route) {
                BarcodeScreen(
                    onLogged = goHome,
                    onBack = safeBack,
                    onAddManually = { code -> navController.navigate(Screen.CustomFood.buildRoute(code)) }
                )
            }

            composable(Screen.Settings.route) {
                SettingsScreen(
                    onOpenCategory = { id, focus -> navController.navigate(Screen.SettingsCategory.buildRoute(id, focus)) },
                    onOpenFeedback = { navController.navigate(Screen.Feedback.route) },
                    onOpenWidgets = { navController.navigate(Screen.WidgetGallery.route) },
                    onSwipeToCollection = neighbour(com.fitpal.app.domain.model.NavTab.SETTINGS, -1),
                    onBack = safeBack
                )
            }

            composable(
                route = Screen.SettingsCategory.route,
                arguments = listOf(
                    navArgument(Screen.SettingsCategory.ARG_CATEGORY) { type = NavType.StringType },
                    navArgument(Screen.SettingsCategory.ARG_FOCUS) {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                )
            ) { backStackEntry ->
                val category = backStackEntry.arguments?.getString(Screen.SettingsCategory.ARG_CATEGORY) ?: ""
                SettingsCategoryScreen(
                    category = category,
                    focus = backStackEntry.arguments?.getString(Screen.SettingsCategory.ARG_FOCUS),
                    onManageModels = { navController.navigate(Screen.ModelSetup.route) },
                    onCustomizeScreen = { screenId -> navController.navigate(Screen.CustomizeWidgets.buildRoute(screenId)) },
                    onReplayIntro = { navController.navigate(Screen.Onboarding.buildRoute(replay = true)) },
                    onOpenCategory = { cat, focus -> navController.navigate(Screen.SettingsCategory.buildRoute(cat, focus)) },
                    onOpenFoodProfile = { navController.navigate(Screen.FoodProfile.route) },
                    onBack = safeBack
                )
            }

            composable(
                route = Screen.CustomizeWidgets.route,
                arguments = listOf(
                    navArgument(Screen.CustomizeWidgets.ARG_SCREEN_ID) { type = NavType.StringType }
                )
            ) {
                CustomizeWidgetsScreen(onBack = safeBack)
            }

            composable(Screen.ModelSetup.route) {
                ModelSetupScreen(onBack = safeBack)
            }

            composable(
                route = Screen.WaterDetail.route,
                arguments = listOf(navArgument(Screen.WaterDetail.ARG_DATE) { type = NavType.StringType })
            ) {
                WaterDetailScreen(
                    onBack = safeBack,
                    onOpenSettings = { navController.navigate(Screen.SettingsCategory.buildRoute("presets", "water")) },
                    onOpenEntry = { id -> navController.navigate(Screen.EntryDetail.buildRoute(id)) },
                    onOpenDay = { day -> navController.navigate(Screen.WaterDetail.buildRoute(day.toString())) }
                )
            }

            composable(
                route = Screen.Steps.route,
                arguments = listOf(navArgument(Screen.Steps.ARG_DATE) { type = NavType.StringType })
            ) {
                com.fitpal.app.ui.screen.steps.StepsScreen(
                    onBack = safeBack,
                    onOpenSettings = { navController.navigate(Screen.SettingsCategory.buildRoute("activity", "steps_goal")) },
                    onOpenDay = { day -> navController.navigate(Screen.Steps.buildRoute(day.toString())) }
                )
            }

            composable(
                route = Screen.Caffeine.route,
                arguments = listOf(navArgument(Screen.Caffeine.ARG_DATE) { type = NavType.StringType })
            ) {
                com.fitpal.app.ui.screen.caffeine.CaffeineScreen(
                    onBack = safeBack,
                    onOpenSettings = { navController.navigate(Screen.SettingsCategory.buildRoute("caffeine")) },
                    onOpenEntry = { id -> navController.navigate(Screen.EntryDetail.buildRoute(id)) },
                    onOpenDay = { day -> navController.navigate(Screen.Caffeine.buildRoute(day.toString())) }
                )
            }

            composable(
                route = Screen.Fasting.route,
                arguments = listOf(navArgument(Screen.Fasting.ARG_DATE) { type = NavType.StringType })
            ) {
                com.fitpal.app.ui.screen.fasting.FastingScreen(
                    onBack = safeBack,
                    onOpenSettings = { navController.navigate(Screen.SettingsCategory.buildRoute("fasting")) },
                    onOpenMeal = { id -> navController.navigate(Screen.MealGroup.buildRoute(id)) },
                    onOpenDay = { day -> navController.navigate(Screen.Fasting.buildRoute(day.toString())) }
                )
            }

            composable(Screen.Weight.route) {
                com.fitpal.app.ui.screen.weight.WeightScreen(
                    onBack = safeBack,
                    onOpenSettings = { navController.navigate(Screen.SettingsCategory.buildRoute("profile", "profile")) }
                )
            }

            composable(
                route = Screen.Limits.route,
                arguments = listOf(
                    navArgument(Screen.Limits.ARG_DATE) { type = NavType.StringType },
                    navArgument(Screen.Limits.ARG_FOCUS) { type = NavType.StringType; nullable = true; defaultValue = null }
                )
            ) {
                com.fitpal.app.ui.screen.limits.LimitsScreen(
                    onBack = safeBack,
                    onOpenSettings = { navController.navigate(Screen.SettingsCategory.buildRoute("rules")) },
                    onOpenEntry = { id -> navController.navigate(Screen.EntryDetail.buildRoute(id)) },
                    onOpenDay = { day -> navController.navigate(Screen.Limits.buildRoute(day.toString())) }
                )
            }

            composable(
                route = Screen.EntryDetail.route,
                arguments = listOf(
                    navArgument(Screen.EntryDetail.ARG_ENTRY_ID) {
                        type = NavType.LongType
                    }
                )
            ) {
                // One Meal page for every logged meal (docs/redesign/16): opened at this item's dish.
                MealScreen(
                    onBack = safeBack,
                    onOpenRecipe = { id -> navController.navigate(Screen.PlannedMeal.buildRoute(id)) }
                )
            }

            composable(
                route = Screen.MealGroup.route,
                arguments = listOf(
                    navArgument(Screen.MealGroup.ARG_MEAL_LOG_ID) {
                        type = NavType.LongType
                    }
                )
            ) {
                MealScreen(
                    onBack = safeBack,
                    onOpenRecipe = { id -> navController.navigate(Screen.PlannedMeal.buildRoute(id)) }
                )
            }

            composable(
                route = Screen.AiReview.route,
                arguments = listOf(
                    navArgument(Screen.AiReview.ARG_PERIOD) { type = NavType.StringType },
                    navArgument(Screen.AiReview.ARG_PERIOD_KEY) { type = NavType.StringType }
                )
            ) {
                AiReviewScreen(onBack = safeBack)
            }

            composable(Screen.LogExercise.route) {
                DescribeExerciseScreen(
                    onLogged = goHome,
                    onSetupModel = { navController.navigate(Screen.ModelSetup.route) },
                    onBack = safeBack
                )
            }

            composable(
                route = Screen.ExerciseDetail.route,
                arguments = listOf(navArgument(Screen.ExerciseDetail.ARG_ID) { type = NavType.LongType })
            ) {
                ExerciseDetailScreen(onBack = safeBack, onDeleted = safeBack)
            }
        }

            // In a fight or on a sheet the game has the whole screen; the bar slides back when it's over.
            androidx.compose.animation.AnimatedVisibility(
                visible = showBottomBar && !(onLand && land.full),
                enter = if (onLand) androidx.compose.animation.slideInVertically { it } else androidx.compose.animation.EnterTransition.None,
                exit = if (onLand) androidx.compose.animation.slideOutVertically { it } else androidx.compose.animation.ExitTransition.None,
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                FloatingGlassNav(
                    tabs = tabs,
                    current = currentTab,
                    onTab = { navTo(it.route()) },
                    onAdd = onPlus,
                    onAddLong = openAddMenu,
                    hazeState = hazeState,
                    showLabels = navConfig.labels,
                    style = navConfig.style,
                    overLand = onLand,
                    dotOn = if (tileWaits && !onLand) com.fitpal.app.domain.model.NavTab.LAND else null
                )
            }
        }
    }
    }
}
