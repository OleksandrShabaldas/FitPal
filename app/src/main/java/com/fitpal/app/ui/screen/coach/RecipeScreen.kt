package com.fitpal.app.ui.screen.coach

import com.fitpal.app.domain.RecipeAmounts
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SoupKitchen
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.fitpal.app.data.local.entity.PlannedMealEntity
import com.fitpal.app.domain.Kitchen
import com.fitpal.app.domain.model.FastingIntake
import com.fitpal.app.domain.model.PlannedRecipe
import com.fitpal.app.ui.component.AddIngredientDialog
import com.fitpal.app.ui.component.AiSourceBadge
import com.fitpal.app.ui.component.AnalysingStrip
import com.fitpal.app.ui.component.BackdropTheme
import com.fitpal.app.ui.component.FloatingBottomBox
import com.fitpal.app.ui.component.GlassTopBar
import com.fitpal.app.ui.component.GoldButton
import com.fitpal.app.ui.component.GradientBackdrop
import com.fitpal.app.ui.component.GramsField
import com.fitpal.app.ui.component.KitchenIcon
import com.fitpal.app.ui.component.LogBar
import com.fitpal.app.ui.component.MacroRingsRow
import com.fitpal.app.ui.component.PhotoCaptureOverlay
import com.fitpal.app.ui.component.SegmentedPills
import com.fitpal.app.ui.component.SetupPill
import com.fitpal.app.ui.component.TrackerSheet
import com.fitpal.app.ui.component.floatingFrost
import com.fitpal.app.ui.component.kit.aiGlow
import com.fitpal.app.ui.component.rememberFastingGuard
import com.fitpal.app.ui.theme.Cream
import com.fitpal.app.ui.theme.CreamFaint
import com.fitpal.app.ui.theme.CreamMuted
import com.fitpal.app.ui.theme.Gold
import com.fitpal.app.ui.theme.GoldLight
import com.fitpal.app.ui.theme.MacroOver
import com.fitpal.app.ui.theme.OnGold
import com.fitpal.app.ui.theme.ScoreFair
import com.fitpal.app.ui.theme.glass
import com.fitpal.app.ui.theme.glassOverlay
import com.fitpal.app.ui.theme.glassSoft
import java.io.File
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private enum class RecipeTab(val label: String) { INGREDIENTS("Ingredients"), TOOLS("Tools"), STEPS("Steps"), TIPS("Tips") }

/** The portions you can say you ate. */
internal val ATE = listOf(0.5f to "½", 1f to "1", 1.5f to "1½", 2f to "2")

/**
 * A recipe (spec 22): the photo and the summary on top (kcal per portion, macros, how many you cook for), then
 * Ingredients · Tools · Steps · Tips, one at a time (tap or swipe). At the bottom, how much of it you ate, Cook and Log.
 * Cooking mode is behind Cook and the hat in the top corner.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RecipeScreen(
    onBack: () -> Unit,
    onLogged: () -> Unit,
    startCooking: Boolean = false,
    viewModel: RecipeViewModel = hiltViewModel()
) {
    val entity by viewModel.entity.collectAsStateWithLifecycle()
    val recipe by viewModel.recipe.collectAsStateWithLifecycle()
    val targets by viewModel.targets.collectAsStateWithLifecycle()
    val left by viewModel.leftToday.collectAsStateWithLifecycle()
    val query by viewModel.searchQuery.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val aiAdding by viewModel.aiAdding.collectAsStateWithLifecycle()
    val logged by viewModel.logged.collectAsStateWithLifecycle()
    val saving by viewModel.saving.collectAsStateWithLifecycle()
    val rewriting by viewModel.rewriting.collectAsStateWithLifecycle()
    val ticked by viewModel.ticked.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val timers by viewModel.timers.collectAsStateWithLifecycle()
    val fastingGuard = rememberFastingGuard()
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf(false) }
    var cookMode by rememberSaveable { mutableStateOf(startCooking) }
    var ate by rememberSaveable { mutableFloatStateOf(1f) }
    var photoSheet by remember { mutableStateOf(false) }
    var camera by remember { mutableStateOf(false) }

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val anyRunning = timers.values.any { it.running }
    LaunchedEffect(anyRunning) {
        now = System.currentTimeMillis()
        while (anyRunning) { kotlinx.coroutines.delay(500L); now = System.currentTimeMillis() }
    }
    val context = LocalContext.current
    LaunchedEffect(message) {
        message?.let { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show(); viewModel.clearMessage() }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(viewModel::setPhoto) }

    // Cooking mode keeps the screen awake; Back leaves it before it leaves the recipe.
    val view = LocalView.current
    DisposableEffect(cookMode) {
        view.keepScreenOn = cookMode
        onDispose { view.keepScreenOn = false }
    }
    BackHandler(enabled = cookMode && !camera) { cookMode = false }

    if (adding) {
        var started by remember { mutableStateOf(false) }
        LaunchedEffect(aiAdding) { if (aiAdding) started = true else if (started) { started = false; adding = false } }
        AddIngredientDialog(
            query = query, results = results, isDrink = false, aiLoading = aiAdding,
            onQueryChange = viewModel::onSearch,
            onPick = { viewModel.addFromDatabase(it); adding = false },
            onAiAdd = viewModel::addWithAi,
            onDismiss = { viewModel.clearSearch(); adding = false }
        )
    }
    if (photoSheet) TrackerSheet(title = "Photo of this meal", onDismiss = { photoSheet = false }) {
        GoldButton("Take a photo", onClick = { photoSheet = false; camera = true }, modifier = Modifier.fillMaxWidth())
        com.fitpal.app.ui.component.GlassButton(
            "Choose from gallery",
            onClick = { photoSheet = false; picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            modifier = Modifier.fillMaxWidth()
        )
        if (entity?.photoPath != null) com.fitpal.app.ui.component.GlassButton(
            "Remove the photo", onClick = { photoSheet = false; viewModel.removePhoto() }, modifier = Modifier.fillMaxWidth()
        )
    }
    if (logged && !camera && !photoSheet) HowWasItSheet(
        rating = entity?.rating, photoPath = entity?.photoPath,
        onRate = viewModel::rate, onPhoto = { photoSheet = true }, onDone = onLogged
    )

    Box(Modifier.fillMaxSize()) {
        GradientBackdrop(theme = BackdropTheme.TODAY) {
            Column(Modifier.fillMaxSize()) {
                val r = recipe
                GlassTopBar(
                    title = r?.name ?: "Recipe", marquee = true,
                    onBack = { if (cookMode) cookMode = false else onBack() },
                    actions = {
                        if (r != null && r.steps.isNotEmpty()) Box(
                            Modifier.padding(start = 8.dp).size(40.dp).clip(CircleShape)
                                .then(if (cookMode) Modifier.background(GoldLight) else Modifier.glass(CircleShape))
                                .clickable { cookMode = !cookMode },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.SoupKitchen,
                                contentDescription = if (cookMode) "Leave cooking mode" else "Cooking mode: one step at a time, the screen stays on",
                                tint = if (cookMode) OnGold else Cream, modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                )
                if (r == null) { Box(Modifier.weight(1f)); return@Column }

                fun startTimer(i: Int) { r.steps[i].minutes?.let { viewModel.startTimer(i, r.steps[i].title.ifBlank { "Step ${i + 1}" }, it) } }
                if (cookMode && r.steps.isNotEmpty()) {
                    CookModePager(
                        recipe = r, ticked = ticked, onTick = viewModel::tick, timers = timers, keyFor = viewModel::timerKey, now = now,
                        onStart = ::startTimer, onPause = viewModel::pauseTimer, onReset = viewModel::resetTimer,
                        onDone = { cookMode = false }, modifier = Modifier.weight(1f)
                    )
                    return@Column
                }

                val tabs = RecipeTab.entries.filter { it != RecipeTab.TIPS || r.tips.isNotEmpty() }
                val pager = rememberPagerState(pageCount = { tabs.size })
                val photo = entity?.photoPath?.takeIf { File(it).exists() }
                FloatingBottomBox(Modifier.weight(1f).fillMaxWidth(), content = { fade, bottomPad ->
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().then(fade),
                        contentPadding = PaddingValues(top = 4.dp, bottom = bottomPad),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item(key = "photo") {
                            if (photo != null) AsyncImage(
                                model = File(photo), contentDescription = "Your photo of ${r.name}. Tap to change it.", contentScale = ContentScale.Crop,
                                modifier = Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(180.dp).clip(RoundedCornerShape(26.dp)).clickable { photoSheet = true }
                            )
                        }
                        item(key = "summary") {
                            Summary(
                                r, left, targets, hasPhoto = photo != null, source = viewModel.source,
                                onServings = viewModel::setServings, onPhoto = { photoSheet = true }, modifier = Modifier.padding(horizontal = 20.dp)
                            )
                        }
                        stickyHeader(key = "tabs") {
                            // On a solid base, so the list sliding under it never shows through.
                            Box(Modifier.padding(horizontal = 20.dp, vertical = 2.dp).glassOverlay(RoundedCornerShape(50))) {
                                SegmentedPills(
                                    labels = tabs.map { it.label }, selectedIndex = pager.targetPage.coerceIn(0, tabs.lastIndex), accent = GoldLight,
                                    onSelect = { scope.launch { pager.animateScrollToPage(it) } }
                                )
                            }
                        }
                        item(key = "pages") {
                            HorizontalPager(state = pager, verticalAlignment = Alignment.Top, contentPadding = PaddingValues(horizontal = 20.dp), pageSpacing = 20.dp) { page ->
                                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    when (tabs.getOrNull(page)) {
                                        RecipeTab.INGREDIENTS -> {
                                            r.ingredients.forEachIndexed { i, _ -> IngredientRow(r, i, { viewModel.setGrams(i, it) }, { viewModel.remove(i) }) }
                                            if (r.ingredients.isEmpty()) Text("Nothing left in this recipe. Add an ingredient to cook or log it.", style = MaterialTheme.typography.bodyMedium, color = CreamMuted)
                                            SetupPill("+ Add ingredient", selected = false) { adding = true }
                                        }
                                        RecipeTab.TOOLS -> {
                                            val tools = remember(r.steps) { Kitchen.toolsOf(r) }
                                            if (tools.isEmpty()) Text("No special tools needed.", style = MaterialTheme.typography.bodyMedium, color = CreamMuted)
                                            tools.forEach { t ->
                                                Row(Modifier.fillMaxWidth().glassSoft().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                                    KitchenIcon(t, isTool = true)
                                                    Spacer(Modifier.width(12.dp))
                                                    Text(t, style = MaterialTheme.typography.bodyLarge, color = Cream)
                                                }
                                            }
                                        }
                                        RecipeTab.STEPS -> Steps(r, timers, viewModel::timerKey, now, rewriting, viewModel::rewriteSteps) { i ->
                                            val t = timers[viewModel.timerKey(i)]
                                            when {
                                                t == null -> startTimer(i)
                                                t.remaining(System.currentTimeMillis()) == 0L -> viewModel.resetTimer(i)
                                                t.running -> viewModel.pauseTimer(i)
                                                else -> startTimer(i)
                                            }
                                        }
                                        RecipeTab.TIPS -> r.tips.forEach { tip ->
                                            Text(tip, style = MaterialTheme.typography.bodyLarge, color = Cream, modifier = Modifier.fillMaxWidth().glassSoft().padding(14.dp))
                                        }
                                        null -> Unit
                                    }
                                }
                            }
                        }
                    }
                }) {
                    AtePills(ate, { ate = it }, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
                    LogBar(
                        totalKcal = (r.kcal * ate).roundToInt(),
                        status = if (saving) "Saving…" else null,
                        actionLabel = if (entity?.status == PlannedMealEntity.LOGGED) "Log again" else "Log",
                        actionEnabled = !saving && !logged && r.ingredients.isNotEmpty(),
                        second = if (r.steps.isNotEmpty()) "Cook" to { cookMode = true } else null,
                        onAction = {
                            val food = viewModel.asFood(ate) ?: return@LogBar
                            fastingGuard.attempt(
                                isForToday = viewModel.logDate == LocalDate.now(), intake = FastingIntake.ofFoods(listOf(food))
                            ) { decision -> viewModel.log(ate, decision) }
                        }
                    )
                }
            }
        }
        if (camera) PhotoCaptureOverlay(
            tip = "Your finished meal",
            onCaptured = { path -> camera = false; viewModel.setPhoto(android.net.Uri.fromFile(File(path))) },
            onClose = { camera = false }
        )
    }
}

/** "I ate  ½ 1 1½ 2", floating above the Log bar like the meal pills. */
@Composable
internal fun AtePills(ate: Float, onAte: (Float) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().floatingFrost(RoundedCornerShape(50)).padding(start = 18.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("I ate", style = MaterialTheme.typography.labelLarge, color = CreamMuted, modifier = Modifier.weight(1f), maxLines = 1)
        ATE.forEach { (v, label) ->
            val on = v == ate
            Box(
                Modifier.size(width = 50.dp, height = 38.dp).clip(RoundedCornerShape(50))
                    .background(if (on) GoldLight.copy(alpha = 0.18f) else androidx.compose.ui.graphics.Color.Transparent).clickable { onAte(v) },
                contentAlignment = Alignment.Center
            ) { Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, color = if (on) GoldLight else Cream) }
        }
        Text(if (ate <= 1f) "portion" else "portions", style = MaterialTheme.typography.labelMedium, color = CreamMuted, modifier = Modifier.padding(horizontal = 8.dp).width(54.dp), maxLines = 1)
    }
}

@Composable
private fun Summary(
    r: PlannedRecipe, left: Int?, targets: com.fitpal.app.domain.DailyTargets?, hasPhoto: Boolean, source: com.fitpal.app.ml.AiSource?,
    onServings: (Int) -> Unit, onPhoto: () -> Unit, modifier: Modifier
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                listOfNotNull(
                    r.cuisine.takeIf { it.isNotBlank() }, r.timeMinutes.takeIf { it > 0 }?.let { "$it min" }, r.difficulty.takeIf { it.isNotBlank() }
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium, color = CreamMuted, modifier = Modifier.weight(1f)
            )
            if (!hasPhoto) Row(
                Modifier.clip(CircleShape).clickable(onClick = onPhoto).padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.AddAPhoto, contentDescription = null, tint = GoldLight, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add photo", style = MaterialTheme.typography.labelLarge, color = GoldLight)
            }
            source?.let { AiSourceBadge(it) }
        }
        if (r.allergens.isNotEmpty()) Text(
            "Contains ${r.allergens.joinToString(", ") { it.lowercase() }}. Take it out below before you schedule or eat this.",
            style = MaterialTheme.typography.bodyMedium, color = MacroOver, modifier = Modifier.fillMaxWidth().glassSoft().padding(14.dp)
        )
        Column(Modifier.fillMaxWidth().glass().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${"%,d".format(r.kcal.roundToInt())} kcal per portion", style = MaterialTheme.typography.titleMedium, color = Cream, modifier = Modifier.weight(1f))
                left?.let { l ->
                    val fits = r.kcal <= l
                    Text(
                        if (fits) "Fits today" else "${(r.kcal - l).roundToInt()} kcal over today",
                        style = MaterialTheme.typography.labelMedium, color = if (fits) ScoreFair else Gold
                    )
                }
            }
            targets?.let { t ->
                MacroRingsRow(
                    protein = r.protein, proteinTarget = t.proteinG.toFloat(), fat = r.fat, fatTarget = t.fatG.toFloat(),
                    carbs = r.carbs, carbTarget = t.carbsG.toFloat(), fiber = r.fiber, fiberTarget = t.fiberG.toFloat()
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Cooking for", style = MaterialTheme.typography.titleSmall, color = Cream)
                    Text(if (r.servings == 1) "Amounts for 1 portion" else "Amounts for all ${r.servings}", style = MaterialTheme.typography.bodySmall, color = CreamMuted)
                }
                Round(Icons.Default.Remove, "Fewer portions", r.servings > 1) { onServings(r.servings - 1) }
                Text("${r.servings}", style = MaterialTheme.typography.titleLarge, color = Cream, textAlign = TextAlign.Center, modifier = Modifier.width(44.dp))
                Round(Icons.Default.Add, "More portions", r.servings < 12) { onServings(r.servings + 1) }
            }
            if (r.servings > 2) Text("A bigger batch may need a few more minutes.", style = MaterialTheme.typography.bodySmall, color = CreamFaint)
            if (r.whyItFits.isNotBlank()) Text("“${r.whyItFits}”", style = MaterialTheme.typography.bodySmall, color = CreamMuted)
        }
    }
}

@Composable
private fun Round(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).glassSoft(CircleShape).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = description, tint = if (enabled) Cream else CreamFaint, modifier = Modifier.size(18.dp))
    }
}

/** An ingredient, its amount for every portion being cooked; its calories are for the one you eat. */
@Composable
private fun IngredientRow(r: PlannedRecipe, index: Int, onGrams: (Float) -> Unit, onRemove: () -> Unit) {
    val ri = r.ingredients[index]
    Row(Modifier.fillMaxWidth().glassSoft().padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        KitchenIcon(ri.ingredient.name)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(ri.ingredient.name, style = MaterialTheme.typography.bodyLarge, color = Cream, maxLines = 3, overflow = TextOverflow.Ellipsis)
            // The unit sits here rather than beside the weight, which is a field to type in on this tab.
            Text(
                (RecipeAmounts.shown(ri, r).unit?.let { "$it · " } ?: "") + "${ri.ingredient.calories.roundToInt()} kcal" + (if (r.servings > 1) " a portion" else "") + if (ri.have) "" else " · to buy",
                style = MaterialTheme.typography.labelMedium, color = if (ri.have) CreamMuted else GoldLight
            )
        }
        // Rebuilt when the portions change, so the field shows the new total at once.
        androidx.compose.runtime.key(r.servings) {
            GramsField(
                grams = ri.ingredient.grams * r.servings, onGramsChanged = { onGrams(it / r.servings) },
                unit = com.fitpal.app.domain.KitchenUnits.massUnit(ri.ingredient.name, ri.ingredient.isDrink), modifier = Modifier.width(104.dp)
            )
        }
        Icon(
            Icons.Default.Close, contentDescription = "Remove ${ri.ingredient.name}", tint = CreamMuted,
            modifier = Modifier.size(42.dp).clip(CircleShape).clickable(onClick = onRemove).padding(12.dp)
        )
    }
}

@Composable
private fun Steps(
    r: PlannedRecipe, timers: Map<String, com.fitpal.app.ml.CookTimers.Timer>, keyFor: (Int) -> String, now: Long,
    rewriting: Boolean, onRewrite: () -> Unit, onTimer: (Int) -> Unit
) {
    if (r.steps.isEmpty()) { Text("This recipe came without steps.", style = MaterialTheme.typography.bodyMedium, color = CreamMuted); return }
    if (rewriting) AnalysingStrip(message = "Rewriting the steps…", source = null)
    else if (r.removed.isNotEmpty() || r.ingredients.any { it.added }) {
        Column(Modifier.fillMaxWidth().glass().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("You changed the ingredients, so the steps mark what's different.", style = MaterialTheme.typography.bodyMedium, color = Cream)
            SetupPill("✦ Rewrite the steps", selected = false, modifier = Modifier.aiGlow(), onClick = onRewrite)
        }
    }
    r.steps.forEachIndexed { i, step ->
        val phase = phaseLabel(step.phase)
        if (phase.isNotEmpty() && (i == 0 || r.steps[i - 1].phase != step.phase)) {
            Text(phase, style = MaterialTheme.typography.titleSmall, color = GoldLight, modifier = Modifier.padding(top = 4.dp))
        }
        RecipeStepRow(number = i + 1, step = step, recipe = r, timer = timers[keyFor(i)], now = now, onTimerTap = { onTimer(i) })
    }
}

/** After logging: one tap on how it was, and your photo if there's none yet. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HowWasItSheet(rating: String?, photoPath: String?, onRate: (String?) -> Unit, onPhoto: () -> Unit, onDone: () -> Unit) {
    TrackerSheet(title = "Logged. How was it?", onDismiss = onDone) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            RATINGS.forEach { (id, label) -> SetupPill(label, selected = rating == id) { onRate(if (rating == id) null else id) } }
        }
        Text("Your next plans lean towards what you loved.", style = MaterialTheme.typography.bodySmall, color = CreamMuted)
        if (photoPath != null) AsyncImage(
            model = File(photoPath), contentDescription = "Your photo", contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().height(140.dp).clip(RoundedCornerShape(20.dp))
        ) else com.fitpal.app.ui.component.GlassButton("Add a photo", onClick = onPhoto, modifier = Modifier.fillMaxWidth())
        GoldButton("Done", onClick = onDone, modifier = Modifier.fillMaxWidth())
    }
}

internal val RATINGS = listOf(PlannedMealEntity.LOVED to "Loved it", PlannedMealEntity.FINE to "OK", PlannedMealEntity.NOT_AGAIN to "Not again")
