package com.fitpal.app.ui.screen.coach

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import com.fitpal.app.ui.component.FloatingBottomBox
import com.fitpal.app.ui.theme.LookState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitpal.app.domain.model.RecipeStep
import com.fitpal.app.ml.CookTimers
import com.fitpal.app.ui.component.GlassButton
import com.fitpal.app.ui.component.GoldButton
import com.fitpal.app.ui.theme.Cream
import com.fitpal.app.ui.theme.CreamFaint
import com.fitpal.app.ui.theme.CreamMuted
import com.fitpal.app.ui.theme.GoldLight
import com.fitpal.app.ui.theme.NumberFamily
import com.fitpal.app.ui.theme.OnGold
import com.fitpal.app.ui.theme.accentGlass
import com.fitpal.app.ui.theme.filmColor
import com.fitpal.app.ui.theme.glassSoft
import kotlinx.coroutines.launch
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import com.fitpal.app.domain.Kitchen
import com.fitpal.app.domain.RecipeAmounts
import com.fitpal.app.domain.model.PlannedRecipe
import com.fitpal.app.ui.component.KitchenIcon
import com.fitpal.app.ui.theme.ScoreFair
import com.fitpal.app.ui.theme.glass

/*
 * A recipe's steps: the row on the recipe page, and cooking mode (spec 22): a "Get everything ready" page, then one
 * step per page with its live amounts, what it needs on two shelves (Ingredients, Tools) and its timer.
 */

internal fun phaseLabel(phase: String): String = when (phase) {
    RecipeStep.PREP -> "Prep"
    RecipeStep.SERVE -> "Serve"
    RecipeStep.COOK -> "Cook"
    else -> ""
}

/** "12:00", "4:32". */
internal fun clockOf(ms: Long): String {
    val s = (ms + 999L) / 1000L
    return "%d:%02d".format(s / 60L, s % 60L)
}

/** The step's words with today's amounts in gold; an ingredient you took out is struck through. */
@Composable
internal fun StepText(step: RecipeStep, recipe: PlannedRecipe, style: TextStyle) {
    val gold = GoldLight
    val faint = CreamMuted
    val text = remember(step, recipe, gold, faint) {
        buildAnnotatedString {
            RecipeAmounts.render(step.text, recipe).forEach { s ->
                when (s.kind) {
                    RecipeAmounts.Kind.TEXT -> append(s.text)
                    RecipeAmounts.Kind.AMOUNT -> withStyle(SpanStyle(color = gold, fontWeight = FontWeight.SemiBold)) { append(s.text) }
                    RecipeAmounts.Kind.REMOVED -> withStyle(SpanStyle(color = faint, textDecoration = TextDecoration.LineThrough)) { append(s.text) }
                }
            }
        }
    }
    Text(text, style = style, color = Cream)
}

/** One step on the recipe page. The timer chip starts, pauses and resets that step's timer. */
@Composable
internal fun RecipeStepRow(
    number: Int,
    step: RecipeStep,
    recipe: PlannedRecipe,
    timer: CookTimers.Timer?,
    now: Long,
    onTimerTap: () -> Unit
) {
    Row(Modifier.fillMaxWidth().glassSoft().padding(14.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(26.dp).clip(CircleShape).background(GoldLight), contentAlignment = Alignment.Center) {
            Text("$number", style = MaterialTheme.typography.labelLarge, color = OnGold, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (step.title.isNotBlank()) Text(step.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Cream)
            StepText(step, recipe, MaterialTheme.typography.bodyMedium)
            ChangeNotes(number - 1, step, recipe)
            step.minutes?.let { Box(Modifier.padding(top = 4.dp)) { TimerChip(it, timer, now, onTimerTap) } }
        }
    }
}

/** "You took out honey" / "You added feta, 30 g" on the step it concerns. */
@Composable
private fun ChangeNotes(index: Int, step: RecipeStep, recipe: PlannedRecipe) {
    val gone = RecipeAmounts.usesOf(step, recipe).filter { it.removed }.joinToString(", ") { it.name.lowercase() }
    if (gone.isNotEmpty()) Text("You took out $gone: skip it here.", style = MaterialTheme.typography.bodySmall, color = GoldLight)
    val new = RecipeAmounts.addedFor(index, recipe).joinToString(", ") { "${it.name.lowercase()} (${it.amount})" }
    if (new.isNotEmpty()) Text("You added $new: put it in here or where it suits.", style = MaterialTheme.typography.bodySmall, color = GoldLight)
}

/** "⏱ 12 min" → tap to start; "⏱ 4:32" running; "⏸ 4:32" paused; "✓ Done" when it's rung. */
@Composable
private fun TimerChip(minutes: Int, timer: CookTimers.Timer?, now: Long, onTap: () -> Unit) {
    val left = timer?.remaining(now)
    val text = when {
        timer == null -> "⏱ $minutes min"
        left == 0L -> "✓ Done"
        timer.running -> "⏱ ${clockOf(left!!)}"
        else -> "⏸ ${clockOf(left!!)}"
    }
    Text(
        text, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = GoldLight, maxLines = 1,
        modifier = Modifier.accentGlass(GoldLight, RoundedCornerShape(50)).clickable(onClick = onTap).padding(horizontal = 12.dp, vertical = 6.dp)
    )
}

/** One ingredient on a shelf: icon, name, how you'd count it, its weight at the edge ("(3×) 150 g", spec 23), tap to tick it off. */
@Composable
private fun IngredientLine(use: RecipeAmounts.Use, ticked: Boolean, onTick: () -> Unit) {
    val done = ticked || use.removed
    val strike = if (done) TextDecoration.LineThrough else null
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .toggleable(value = ticked, enabled = !use.removed, role = Role.Checkbox, onValueChange = { onTick() }).padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.alpha(if (done) 0.5f else 1f)) { KitchenIcon(use.name) }
        Spacer(Modifier.width(12.dp))
        Text(
            use.name, style = MaterialTheme.typography.bodyLarge, color = if (done) CreamMuted else Cream, textDecoration = strike,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
        )
        if (use.unit != null && !use.removed) {
            Spacer(Modifier.width(10.dp))
            Text(
                "(${use.unit})", style = MaterialTheme.typography.bodyMedium, color = CreamMuted, textAlign = TextAlign.End,
                maxLines = 2, modifier = Modifier.widthIn(max = 96.dp)
            )
        }
        Spacer(Modifier.width(if (use.unit != null) 8.dp else 10.dp))
        Text(
            if (use.removed) "taken out" else use.amount, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
            color = if (done) CreamMuted else GoldLight, textAlign = TextAlign.End, modifier = Modifier.widthIn(max = 130.dp)
        )
        if (!use.removed) {
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier.size(24.dp).clip(CircleShape)
                    .then(if (ticked) Modifier.background(ScoreFair) else Modifier.border(1.5.dp, filmColor(0.30f), CircleShape)),
                contentAlignment = Alignment.Center
            ) { if (ticked) Icon(Icons.Default.Check, contentDescription = null, tint = OnGold, modifier = Modifier.size(16.dp)) }
        }
    }
}

@Composable
private fun Shelf(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().glass().padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = CreamMuted)
        Spacer(Modifier.height(4.dp))
        content()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolsShelf(tools: List<String>) {
    if (tools.isEmpty()) return
    Shelf("Tools") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
            tools.forEach { ToolItem(it) }
        }
    }
}

@Composable
private fun ToolItem(name: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        KitchenIcon(name, isTool = true)
        Spacer(Modifier.width(10.dp))
        Text(name, style = MaterialTheme.typography.bodyLarge, color = Cream, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
    }
}

/** Before step 1: every ingredient by kind, and every tool. */
@Composable
private fun ReadyPage(recipe: PlannedRecipe, ticked: Set<String>, onTick: (String) -> Unit) {
    Text("Get everything ready", style = MaterialTheme.typography.headlineSmall, color = Cream)
    Text(if (recipe.servings == 1) "Amounts for 1 portion." else "Amounts for all ${recipe.servings} portions.", style = MaterialTheme.typography.bodyMedium, color = CreamMuted)
    val groups = remember(recipe) { recipe.ingredients.groupBy { Kitchen.group(it.ingredient.name) }.toSortedMap() }
    groups.forEach { (group, list) ->
        Shelf(group.label) {
            list.forEach { ri ->
                val key = "ready|${ri.ingredient.name}"
                IngredientLine(RecipeAmounts.shown(ri, recipe), key in ticked) { onTick(key) }
            }
        }
    }
    ToolsShelf(remember(recipe) { Kitchen.toolsOf(recipe) })
}

/**
 * Cooking mode: "Get everything ready", then one step per page — where you are, the step big, its two shelves, and
 * its timer with a big countdown. Back / Next float over the page like the meal screens' controls (spec 23): no strip
 * behind them. Next on the last step leaves cooking mode.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CookModePager(
    recipe: PlannedRecipe,
    ticked: Set<String>,
    onTick: (String) -> Unit,
    timers: Map<String, CookTimers.Timer>,
    keyFor: (Int) -> String,
    now: Long,
    onStart: (Int) -> Unit,
    onPause: (Int) -> Unit,
    onReset: (Int) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val steps = recipe.steps
    val pages = steps.size + 1
    val pager = rememberPagerState(pageCount = { pages })
    val scope = rememberCoroutineScope()
    FloatingBottomBox(modifier.fillMaxSize(), content = { fade, bottomPad ->
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize().then(fade)) { page ->
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = bottomPad),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (page == 0) { ReadyPage(recipe, ticked, onTick); return@Column }
                val i = page - 1
                val step = steps[i]
                val phase = phaseLabel(step.phase)
                Text(
                    "Step ${i + 1} of ${steps.size}" + (if (phase.isNotEmpty()) " · $phase" else ""),
                    style = MaterialTheme.typography.labelLarge, color = CreamMuted
                )
                Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)).background(filmColor(0.10f))) {
                    Box(Modifier.fillMaxWidth((i + 1f) / steps.size).height(4.dp).clip(RoundedCornerShape(50)).background(GoldLight))
                }
                if (step.title.isNotBlank()) Text(step.title, style = MaterialTheme.typography.headlineSmall, color = Cream)
                StepText(step, recipe, MaterialTheme.typography.titleLarge)
                step.minutes?.let { StepTimer(it, timers[keyFor(i)], now, { onStart(i) }, { onPause(i) }, { onReset(i) }) }
                val uses = remember(step, recipe) { RecipeAmounts.usesOf(step, recipe) + RecipeAmounts.addedFor(i, recipe) }
                if (uses.isNotEmpty()) Shelf("Ingredients") {
                    uses.forEach { u -> val key = "$i|${u.name}"; IngredientLine(u, key in ticked) { onTick(key) } }
                }
                if (uses.any { it.added }) ChangeNotes(i, step, recipe)
                ToolsShelf(remember(step) { Kitchen.toolsOf(step) })
            }
        }
    }) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
            val page = pager.currentPage
            fun go(to: Int) { scope.launch { pager.animateScrollToPage(to) } }
            // Start is full width; Back grows in beside it from step 1.
            val back by animateFloatAsState(if (page > 0) 1f else 0f, if (LookState.appearance.reduceMotion) snap() else tween(220), label = "cookBack")
            if (back > 0.02f) {
                GlassButton("‹ Back", onClick = { go(page - 1) }, modifier = Modifier.weight(back).alpha(back), floating = true)
                Spacer(Modifier.width(10.dp * back))
            }
            GoldButton(
                when (page) { 0 -> "Start ›"; pages - 1 -> "Done"; else -> "Next ›" },
                onClick = { if (page < pages - 1) go(page + 1) else onDone() }, modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun StepTimer(minutes: Int, timer: CookTimers.Timer?, now: Long, onStart: () -> Unit, onPause: () -> Unit, onReset: () -> Unit) {
    val left = timer?.remaining(now) ?: (minutes * 60_000L)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            if (timer != null && left == 0L) "Done" else clockOf(left),
            style = TextStyle(fontFamily = NumberFamily, fontWeight = FontWeight.ExtraBold, fontSize = 52.sp, fontFeatureSettings = "tnum"),
            color = if (timer?.running == true) GoldLight else Cream
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            when {
                timer == null -> GoldButton("Start timer", onClick = onStart)
                left == 0L -> GlassButton("Reset", onClick = onReset)
                timer.running -> { GlassButton("Pause", onClick = onPause); GlassButton("Reset", onClick = onReset) }
                else -> { GoldButton("Resume", onClick = onStart); GlassButton("Reset", onClick = onReset) }
            }
        }
        Text("You'll get a notification when it's done.", style = MaterialTheme.typography.labelSmall, color = CreamFaint)
    }
}
