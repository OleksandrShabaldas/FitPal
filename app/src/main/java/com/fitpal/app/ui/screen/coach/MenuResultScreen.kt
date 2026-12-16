package com.fitpal.app.ui.screen.coach

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Cake
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Eco
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.fitpal.app.data.repository.SettingsRepository
import com.fitpal.app.domain.model.DetectedFood
import com.fitpal.app.domain.model.Ingredient
import com.fitpal.app.domain.model.MenuAnswer
import com.fitpal.app.domain.model.MenuCategory
import com.fitpal.app.domain.model.MenuDish
import com.fitpal.app.domain.model.MenuPick
import com.fitpal.app.ml.AiSource
import com.fitpal.app.ml.AnalysisJobManager
import com.fitpal.app.ml.MenuScanRepository
import com.fitpal.app.ml.PlannerContextBuilder
import com.fitpal.app.ui.component.AiSourceBadge
import com.fitpal.app.ui.component.BackdropTheme
import com.fitpal.app.ui.component.GlassTopBar
import com.fitpal.app.ui.component.GoldPill
import com.fitpal.app.ui.component.GradientBackdrop
import com.fitpal.app.ui.component.TrackerSheet
import com.fitpal.app.ui.component.kit.MarqueeText
import com.fitpal.app.ui.navigation.Screen
import com.fitpal.app.ui.theme.AccentTrends
import com.fitpal.app.ui.theme.CaffeineColor
import com.fitpal.app.ui.theme.CarbColor
import com.fitpal.app.ui.theme.Cream
import com.fitpal.app.ui.theme.CreamFaint
import com.fitpal.app.ui.theme.CreamMuted
import com.fitpal.app.ui.theme.FatColor
import com.fitpal.app.ui.theme.FiberColor
import com.fitpal.app.ui.theme.GoldLight
import com.fitpal.app.ui.theme.ProteinColor
import com.fitpal.app.ui.theme.ScoreFair
import com.fitpal.app.ui.theme.filmColor
import com.fitpal.app.ui.theme.glass
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.roundToInt

@HiltViewModel
class MenuResultViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    menus: MenuScanRepository,
    private val contextBuilder: PlannerContextBuilder,
    private val analysisJobs: AnalysisJobManager,
    private val settings: SettingsRepository
) : ViewModel() {
    private val scanId: Long = savedStateHandle.get<String>(Screen.MenuResult.ARG_ID)?.toLongOrNull() ?: -1L

    data class Ui(val answer: MenuAnswer, val source: AiSource?, val fancy: String)

    val ui: StateFlow<Ui?> = menus.observe(scanId).map { e ->
        e?.let { s -> MenuAnswer.fromJson(s.answerJson)?.let { Ui(it, AiSource.fromName(s.source, s.model), s.fancy) } }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** What's left of today now (Home's maths), for "510 left after"; null without a weight. */
    private val _kcalLeft = MutableStateFlow<Float?>(null)
    val kcalLeft: StateFlow<Float?> = _kcalLeft

    init {
        viewModelScope.launch { _kcalLeft.value = contextBuilder.kcalLeftToday() }
    }

    /**
     * "I'll have this" (L1): the meal page opens on the results with this dish filled in — one ingredient at the
     * menu's portion — so the usual review and Log apply.
     */
    fun prepareMeal(name: String, grams: Float, kcal: Float, protein: Float, fat: Float, carbs: Float, fiber: Float, isDrink: Boolean, source: AiSource?) {
        val g = grams.coerceAtLeast(1f)
        val per = 100f / g
        val ingredient = Ingredient(
            name = name, grams = g,
            caloriesPer100g = kcal * per, proteinPer100g = protein * per, fatPer100g = fat * per,
            carbsPer100g = carbs * per, fiberPer100g = fiber * per, isDrink = isDrink
        )
        val food = DetectedFood(
            label = name, confidence = 1f, boundingBox = android.graphics.RectF(),
            estimatedGrams = g, ingredients = listOf(ingredient), isDrink = isDrink
        )
        analysisJobs.prepareDoneTextJob(name, listOf(food), settings.mealTypeForNow(), source)
    }
}

/**
 * The coach's picks for a menu (spec 20 §4, the user's layout A from round 2): the first pick open — an icon tile in
 * its kind's colour, the dish name, chips (kcal, the standout nutrient, "✓ N left after"), a thin macro bar, one
 * reason line that opens into the fuller one, "I'll have this" and the waiter tip — and the other two folded; tapping
 * one swaps which is open. "See all ›" lists every dish read.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MenuResultScreen(
    onBack: () -> Unit,
    onOpenMeal: () -> Unit,
    viewModel: MenuResultViewModel = hiltViewModel()
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val kcalLeft by viewModel.kcalLeft.collectAsStateWithLifecycle()
    var open by remember { mutableIntStateOf(0) }
    var seeAll by remember { mutableStateOf(false) }

    fun have(name: String, grams: Float, kcal: Float, p: Float, f: Float, c: Float, fi: Float, drink: Boolean) {
        viewModel.prepareMeal(name, grams, kcal, p, f, c, fi, drink, ui?.source)
        onOpenMeal()
    }

    GradientBackdrop(theme = BackdropTheme.TRENDS) {
        Column(Modifier.fillMaxSize()) {
            GlassTopBar(title = ui?.answer?.restaurant?.ifBlank { null } ?: "Your menu", onBack = onBack, marquee = true)
            val u = ui
            if (u == null) {
                Text("Loading…", style = MaterialTheme.typography.bodySmall, color = CreamFaint, modifier = Modifier.padding(20.dp))
                return@Column
            }
            val a = u.answer
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            buildString {
                                append(if (a.dishes.size == 1) "1 dish read" else "${a.dishes.size} dishes read")
                                kcalLeft?.let { append(" · ${it.roundToInt().coerceAtLeast(0)} kcal left") }
                            },
                            style = MaterialTheme.typography.bodySmall, color = CreamMuted, modifier = Modifier.weight(1f)
                        )
                        Text(
                            "See all ›", style = MaterialTheme.typography.labelLarge, color = GoldLight,
                            modifier = Modifier.clip(CircleShape).clickable { seeAll = true }.padding(8.dp)
                        )
                    }
                    if (a.nothingFits) {
                        Text(
                            "Nothing here fits today's numbers. This is the closest.",
                            style = MaterialTheme.typography.bodyMedium, color = Cream, modifier = Modifier.padding(top = 4.dp)
                        )
                    } else if (a.picks.isEmpty()) {
                        Text(
                            "No picks this time. Everything read is under See all.",
                            style = MaterialTheme.typography.bodyMedium, color = Cream, modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
                itemsIndexed(a.picks, key = { _, p -> p.dish + p.category.id }) { i, pick ->
                    val dish = a.dishes.firstOrNull { it.name.equals(pick.dish, ignoreCase = true) }
                    if (i == open) {
                        OpenPick(
                            pick, leftAfter = kcalLeft?.let { it - pick.kcal },
                            onHave = { have(pick.dish, pick.grams, pick.kcal, pick.protein, pick.fat, pick.carbs, pick.fiber, dish?.isDrink == true) }
                        )
                    } else {
                        FoldedPick(pick) { open = i }
                    }
                }
                item { u.source?.let { AiSourceBadge(it) } }
            }
        }
    }

    if (seeAll) {
        val a = ui?.answer
        TrackerSheet(title = "Everything on the menu", onDismiss = { seeAll = false }) {
            a?.dishes.orEmpty().groupBy { it.section.ifBlank { "Other" } }.forEach { (section, dishes) ->
                Text(section, style = MaterialTheme.typography.labelLarge, color = CreamFaint)
                dishes.forEach { d ->
                    DishRow(d) {
                        seeAll = false
                        have(d.name, d.grams, d.kcal, d.protein, d.fat, d.carbs, d.fiber, d.isDrink)
                    }
                }
            }
            Text("Tap a dish to have it.", style = MaterialTheme.typography.labelSmall, color = CreamFaint)
        }
    }
}

private data class Kind(val icon: ImageVector, val color: Color)

@Composable
private fun kindOf(c: MenuCategory): Kind = when (c) {
    MenuCategory.PROTEIN -> Kind(Icons.Default.FitnessCenter, ProteinColor)
    MenuCategory.FIBRE -> Kind(Icons.Default.Eco, FiberColor)
    MenuCategory.LIGHT -> Kind(Icons.Default.Spa, AccentTrends)
    MenuCategory.SWEET -> Kind(Icons.Default.Cake, CaffeineColor)
    MenuCategory.HUNGRY -> Kind(Icons.Default.LocalFireDepartment, FatColor)
    MenuCategory.QUICK -> Kind(Icons.Default.Bolt, GoldLight)
    MenuCategory.BALANCED -> Kind(Icons.Default.CheckCircle, ScoreFair)
}

@Composable
private fun KindTile(k: Kind) {
    Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(k.color.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
        Icon(k.icon, contentDescription = null, tint = k.color, modifier = Modifier.size(19.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OpenPick(pick: MenuPick, leftAfter: Float?, onHave: () -> Unit) {
    val k = kindOf(pick.category)
    var more by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().glass().padding(14.dp).animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            KindTile(k)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(pick.label.uppercase(), style = MaterialTheme.typography.labelSmall, color = k.color, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                MarqueeText(pick.dish, style = MaterialTheme.typography.titleMedium, color = Cream)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip("${pick.kcal.roundToInt()} kcal")
            standout(pick)?.let { Chip(it) }
            leftAfter?.let { left ->
                if (left >= 0f) Chip("${left.roundToInt()} left after", good = true)
                else Chip("${(-left).roundToInt()} over", over = true)
            }
            if (pick.habitFit.isNotBlank()) Chip(pick.habitFit, gold = true)
        }
        ThinMacroBar(pick.protein, pick.fat, pick.carbs)
        if (pick.why.isNotBlank()) {
            Text(
                pick.why, style = MaterialTheme.typography.bodyMedium, color = CreamMuted,
                modifier = if (pick.detail.isNotBlank()) Modifier.clickable { more = !more } else Modifier
            )
        }
        AnimatedVisibility(visible = more && pick.detail.isNotBlank()) {
            Text(pick.detail, style = MaterialTheme.typography.bodySmall, color = Cream)
        }
        if (pick.note.isNotBlank()) Text("Have it ${pick.note}.", style = MaterialTheme.typography.bodySmall, color = GoldLight)
        Row(verticalAlignment = Alignment.CenterVertically) {
            GoldPill("I'll have this", onClick = onHave)
            if (pick.tip.isNotBlank()) {
                Spacer(Modifier.width(10.dp))
                Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, tint = CreamFaint, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(5.dp))
                Text("Ask: ${pick.tip}", style = MaterialTheme.typography.labelMedium, color = CreamMuted, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun FoldedPick(pick: MenuPick, onClick: () -> Unit) {
    val k = kindOf(pick.category)
    Row(
        Modifier.fillMaxWidth().glass().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        KindTile(k)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(pick.label.uppercase(), style = MaterialTheme.typography.labelSmall, color = k.color, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(pick.dish, style = MaterialTheme.typography.bodyLarge, color = Cream, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Text("${pick.kcal.roundToInt()}", style = MaterialTheme.typography.labelLarge, color = Cream)
    }
}

/** The nutrient this pick stands out on, for its second chip. */
private fun standout(p: MenuPick): String? = when (p.category) {
    MenuCategory.PROTEIN -> "${p.protein.roundToInt()} g protein"
    MenuCategory.FIBRE -> "${p.fiber.roundToInt()} g fibre"
    else -> if (p.protein >= 25f) "${p.protein.roundToInt()} g protein" else null
}

@Composable
private fun Chip(text: String, good: Boolean = false, over: Boolean = false, gold: Boolean = false) {
    val color = when { good -> ScoreFair; over -> com.fitpal.app.ui.theme.MacroOver; gold -> GoldLight; else -> Cream }
    Row(
        Modifier.clip(CircleShape).background(if (good || over || gold) color.copy(alpha = 0.12f) else filmColor(0.06f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (good || gold) {
            Icon(Icons.Default.Check, contentDescription = null, tint = color, modifier = Modifier.size(12.dp))
            Spacer(Modifier.width(4.dp))
        }
        Text(text, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ThinMacroBar(protein: Float, fat: Float, carbs: Float) {
    val total = protein + fat + carbs
    if (total <= 0f) return
    Row(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        listOf(protein to ProteinColor, fat to FatColor, carbs to CarbColor).forEach { (v, c) ->
            if (v > 0f) Box(Modifier.weight(v / total).fillMaxHeight().background(c))
        }
    }
}

@Composable
private fun DishRow(d: MenuDish, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(d.name, style = MaterialTheme.typography.bodyLarge, color = Cream, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (d.description.isNotBlank()) Text(d.description, style = MaterialTheme.typography.bodySmall, color = CreamFaint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text((if (d.printedKcal) "" else "≈ ") + "${d.kcal.roundToInt()} kcal", style = MaterialTheme.typography.labelLarge, color = Cream)
            if (d.printedKcal) Text("on the menu", style = MaterialTheme.typography.labelSmall, color = CreamFaint)
        }
    }
    HorizontalDivider(color = filmColor(0.06f))
}
