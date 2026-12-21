package com.fitpal.app.ui.screen.coach

import com.fitpal.app.ui.component.kit.aiGlow
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.fitpal.app.domain.model.PlanGoal
import com.fitpal.app.domain.model.PlanRequest
import com.fitpal.app.domain.model.PlanScope
import com.fitpal.app.ui.component.DatePickerDialog
import com.fitpal.app.ui.component.GlassButton
import com.fitpal.app.ui.component.GoldButton
import com.fitpal.app.ui.component.SetupPill
import com.fitpal.app.ui.component.TrackerSheet
import com.fitpal.app.ui.component.logDateLabel
import com.fitpal.app.ui.theme.Cream
import com.fitpal.app.ui.theme.CreamFaint
import com.fitpal.app.ui.theme.CreamMuted
import com.fitpal.app.ui.theme.GoldLight
import com.fitpal.app.ui.theme.filmColor
import com.fitpal.app.ui.theme.glassSoft
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** The form's steps; Budget only shows when they can buy more. */
private enum class PlanStep(val title: String) {
    WHAT("What to plan"), HAVE("What you have"), BUDGET("Budget"), FEEL("What do you feel like?"),
    GOAL("What's the meal for?"), CUISINE("Cuisine"), TIME("Cooking time"), SERVINGS("How many portions?")
}

/** The questions that can be skipped; the others need an answer before Next lights up. */
private val OPTIONAL = setOf(PlanStep.HAVE, PlanStep.BUDGET, PlanStep.FEEL)

/**
 * The questions before each plan (spec 22, bug 1): one per step, nothing picked for you, Next only once it's answered
 * (or Skip where it's optional), and Generate only on the last one. "Same as last time" fills in the last answers
 * and goes straight there. A single meal's size is worked out and shown under "What's the meal for?", yours to change.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlanRequestSheet(
    /** The last plan's answers, for "Same as last time"; null = none yet. */
    last: PlanRequest?,
    /** Open with [last] already filled in, on the last question ("Try again" after a failed plan). */
    startFilled: Boolean = false,
    /** How big this meal would be, worked out from the day (null = no weight logged yet). */
    suggestSize: suspend (PlanRequest) -> Int? = { null },
    onOpenFoodProfile: () -> Unit = {},
    favouriteCuisines: Set<String>,
    recentIngredients: List<String>,
    leftToday: Pair<Int, Int>?,
    onlineAvailable: Boolean,
    onGenerate: (PlanRequest) -> Unit,
    onDismiss: () -> Unit
) {
    var req by remember { mutableStateOf(if (startFilled && last != null) last else PlanRequest()) }
    var answered by remember { mutableStateOf(if (startFilled && last != null) PlanStep.entries.toSet() else emptySet()) }
    var dayPicked by remember { mutableStateOf(startFilled) }
    var stepIndex by remember { mutableIntStateOf(if (startFilled && last != null) Int.MAX_VALUE else 0) }
    var size by remember { mutableStateOf<Int?>(null) }
    fun answer(s: PlanStep, r: PlanRequest) { req = r; answered = answered + s }
    // The size follows the meal and the day until you set your own.
    androidx.compose.runtime.LaunchedEffect(req.scope, req.date) {
        size = if (req.scope.isOneMeal) suggestSize(req.copy(kcal = null)) else null
    }
    var pickingDay by remember { mutableStateOf(false) }
    val steps = PlanStep.entries.filter { it != PlanStep.BUDGET || !req.onlyHave }
    val at = stepIndex.coerceIn(0, steps.size - 1)
    val step = steps[at]
    val canGoOn = when (step) {
        PlanStep.WHAT -> step in answered && dayPicked
        in OPTIONAL -> true
        else -> step in answered
    }

    if (pickingDay) {
        DatePickerDialog(
            initialDate = req.date,
            title = if (req.scope == PlanScope.WEEK) "Start the week on" else "Plan for which day?",
            confirmLabel = "Use this day",
            onConfirm = { d -> req = req.copy(date = d, kcal = null); dayPicked = true; pickingDay = false },
            onDismiss = { pickingDay = false }
        )
    }

    TrackerSheet(title = step.title, onDismiss = onDismiss) {
        // Progress: one segment per step.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            steps.forEachIndexed { i, _ ->
                Box(
                    Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(50))
                        .background(if (i <= at) GoldLight else filmColor(0.12f))
                )
            }
        }
        Spacer(Modifier.height(16.dp))

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (step) {
                PlanStep.WHAT -> {
                    if (last != null) SetupPill("Same as last time: ${last.scope.label.lowercase()}", selected = false) {
                        req = last
                        answered = PlanStep.entries.toSet()
                        dayPicked = true
                        stepIndex = Int.MAX_VALUE
                    }
                    Pills(PlanScope.entries.map { it.label }, if (step in answered) req.scope.label else "") { label ->
                        val scope = PlanScope.entries.first { it.label == label }
                        // A week starts today or next Monday, so the day is asked again when that changes.
                        if ((scope == PlanScope.WEEK) != (req.scope == PlanScope.WEEK)) dayPicked = false
                        answer(step, req.copy(scope = scope, date = if (dayPicked) req.date else LocalDate.now(), kcal = null))
                    }
                    Label(if (req.scope == PlanScope.WEEK) "Starting" else "For")
                    val today = LocalDate.now()
                    val options = if (req.scope == PlanScope.WEEK) {
                        listOf("Today" to today, "Next Monday" to today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)))
                    } else listOf("Today" to today, "Tomorrow" to today.plusDays(1))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        options.forEach { (label, d) -> SetupPill(label, selected = dayPicked && req.date == d) { req = req.copy(date = d, kcal = null); dayPicked = true } }
                        SetupPill(
                            if (options.none { it.second == req.date }) logDateLabel(req.date) else "Pick a day",
                            selected = options.none { it.second == req.date }
                        ) { pickingDay = true }
                    }
                    if (req.scope == PlanScope.WEEK && !onlineAvailable) {
                        Text(
                            "Online AI isn't available, so your phone will plan the week — that takes a while.",
                            style = MaterialTheme.typography.bodySmall, color = CreamFaint
                        )
                    }
                    Text(
                        "Your food profile: allergies, likes, kitchen ›", style = MaterialTheme.typography.labelLarge, color = GoldLight,
                        modifier = Modifier.clip(CircleShape).clickable(onClick = onOpenFoodProfile).padding(vertical = 8.dp)
                    )
                }

                PlanStep.HAVE -> {
                    ChipInput(
                        chips = req.have,
                        placeholder = "e.g. chicken, rice, spinach",
                        onAdd = { req = req.copy(have = (req.have + it).distinct()) },
                        onRemove = { req = req.copy(have = req.have - it) }
                    )
                    val offer = recentIngredients.filter { it !in req.have }.take(8)
                    if (offer.isNotEmpty()) {
                        Label("From what you've logged")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            offer.forEach { name -> SetupPill("+ $name", selected = false) { req = req.copy(have = req.have + name) } }
                        }
                    }
                    Label("Shopping")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SetupPill("Only use what I have", selected = req.onlyHave) { req = req.copy(onlyHave = true) }
                        SetupPill("I can buy more", selected = !req.onlyHave) { req = req.copy(onlyHave = false) }
                    }
                }

                PlanStep.BUDGET -> {
                    NumberLine(
                        value = req.budget?.let { if (it % 1f == 0f) it.toInt().toString() else "%.2f".format(it) }.orEmpty(),
                        placeholder = "No budget",
                        onValue = { req = req.copy(budget = it.replace(',', '.').toFloatOrNull()?.takeIf { v -> v > 0f }) }
                    )
                    Pills(listOf("meal", "day", "week"), req.budgetPer, label = { "per $it" }) { req = req.copy(budgetPer = it) }
                }

                PlanStep.FEEL -> {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PlanRequest.FEEL_PILLS.forEach { p ->
                            SetupPill(p, selected = p in req.feelPills) {
                                req = req.copy(feelPills = if (p in req.feelPills) req.feelPills - p else req.feelPills + p)
                            }
                        }
                    }
                    TextLine(req.feel, "Anything else? e.g. something with eggs") { req = req.copy(feel = it) }
                }

                PlanStep.GOAL -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PlanGoal.entries.forEach { g -> SetupPill(g.label, selected = step in answered && req.goal == g) { answer(step, req.copy(goal = g)) } }
                    }
                    if (req.goal == PlanGoal.FIT_LEFT) {
                        Text(
                            leftToday?.let { (kcal, protein) -> "Left today: ${"%,d".format(kcal)} kcal and $protein g protein." }
                                ?: "Log a weight to see what's left today.",
                            style = MaterialTheme.typography.bodySmall, color = CreamMuted
                        )
                    }
                    // How big this meal should be: the coach's own rule keeps it sensible, and it's yours to change.
                    val kcal = req.kcal ?: size
                    if (req.scope.isOneMeal && kcal != null) {
                        Label("Size of this meal")
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("About $kcal kcal", style = MaterialTheme.typography.titleMedium, color = Cream)
                                Text(if (req.kcal == null) "Worked out from your day" else "Your choice", style = MaterialTheme.typography.bodySmall, color = CreamMuted)
                            }
                            RoundStep(Icons.Default.Remove, "Smaller meal") { req = req.copy(kcal = (kcal - 50).coerceAtLeast(100)) }
                            Spacer(Modifier.width(10.dp))
                            RoundStep(Icons.Default.Add, "Bigger meal") { req = req.copy(kcal = (kcal + 50).coerceAtMost(2000)) }
                        }
                    }
                }

                PlanStep.CUISINE -> {
                    val all = favouriteCuisines.toList() + com.fitpal.app.domain.model.FoodProfile.CUISINES.filter { it !in favouriteCuisines }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SetupPill("Any", selected = step in answered && req.cuisine == null) { answer(step, req.copy(cuisine = null)) }
                        all.forEach { c -> SetupPill(c, selected = step in answered && req.cuisine == c) { answer(step, req.copy(cuisine = c)) } }
                    }
                }

                PlanStep.TIME -> Pills(PlanRequest.TIMES.map { it.toString() }, if (step in answered) req.timeMinutes.toString() else "", label = { if (it == "60") "60+ min" else "$it min" }) {
                    answer(step, req.copy(timeMinutes = it.toInt()))
                }

                PlanStep.SERVINGS -> {
                    Pills((1..8).map { it.toString() }, if (step in answered) req.servings.toString() else "") { answer(step, req.copy(servings = it.toInt())) }
                    Text("Calories are always for the portion you eat. You can change this later.", style = MaterialTheme.typography.bodySmall, color = CreamFaint)
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (at > 0) GlassButton("Back", onClick = { stepIndex = at - 1 }, modifier = Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
            val empty = when (step) {
                PlanStep.HAVE -> req.have.isEmpty() && !req.onlyHave
                PlanStep.BUDGET -> req.budget == null
                PlanStep.FEEL -> req.feelPills.isEmpty() && req.feel.isBlank()
                else -> false
            }
            if (at < steps.size - 1) GoldButton(if (empty) "Skip" else "Next", onClick = { stepIndex = at + 1 }, enabled = canGoOn, modifier = Modifier.weight(1f))
            else GoldButton("✦ Generate", onClick = { onGenerate(req) }, enabled = canGoOn, modifier = Modifier.weight(1f).aiGlow(canGoOn))
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = GoldLight)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Pills(options: List<String>, selected: String, label: (String) -> String = { it }, onPick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o -> SetupPill(label(o), selected = o == selected) { onPick(o) } }
    }
}

/** Type a word, press enter or +: it becomes a chip; tap a chip to take it off. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChipInput(chips: List<String>, placeholder: String, onAdd: (String) -> Unit, onRemove: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    fun commit() {
        text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach(onAdd)
        text = ""
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).glassSoft(RoundedCornerShape(50)).padding(horizontal = 16.dp, vertical = 12.dp)) {
            if (text.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = CreamFaint)
            BasicTextField(
                value = text, onValueChange = { text = it }, singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = Cream),
                cursorBrush = SolidColor(GoldLight),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { commit() }),
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.width(8.dp))
        RoundStep(Icons.Default.Add, "Add") { commit() }
    }
    if (chips.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            chips.forEach { c -> SetupPill("$c  ×", selected = true) { onRemove(c) } }
        }
    }
}

@Composable
private fun TextLine(value: String, placeholder: String, onValue: (String) -> Unit) {
    Box(Modifier.fillMaxWidth().glassSoft(RoundedCornerShape(20.dp)).padding(horizontal = 16.dp, vertical = 12.dp)) {
        if (value.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = CreamFaint)
        BasicTextField(
            value = value, onValueChange = onValue,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = Cream),
            cursorBrush = SolidColor(GoldLight), modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun NumberLine(value: String, placeholder: String, onValue: (String) -> Unit) {
    var text by remember { mutableStateOf(value) }
    Box(Modifier.fillMaxWidth().glassSoft(RoundedCornerShape(50)).padding(horizontal = 16.dp, vertical = 12.dp)) {
        if (text.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = CreamFaint)
        BasicTextField(
            value = text,
            onValueChange = { v -> text = v.filter { it.isDigit() || it == '.' || it == ',' }.take(8); onValue(text) },
            singleLine = true,
            textStyle = MaterialTheme.typography.titleMedium.copy(color = Cream, fontWeight = FontWeight.SemiBold),
            cursorBrush = SolidColor(GoldLight),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun RoundStep(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit) {
    Box(Modifier.size(40.dp).glassSoft(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = description, tint = Cream, modifier = Modifier.size(18.dp))
    }
}
