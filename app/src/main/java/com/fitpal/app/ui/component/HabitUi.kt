package com.fitpal.app.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.StickyNote2
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Eco
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.fitpal.app.data.local.entity.HabitEntity
import com.fitpal.app.data.repository.HabitRepository
import com.fitpal.app.domain.HabitProgress
import com.fitpal.app.domain.model.HabitMeasure
import com.fitpal.app.domain.model.HabitParser
import com.fitpal.app.ui.theme.Cream
import com.fitpal.app.ui.theme.CreamFaint
import com.fitpal.app.ui.theme.CreamMuted
import com.fitpal.app.ui.theme.GoldLight
import com.fitpal.app.ui.theme.ScoreFair
import com.fitpal.app.ui.theme.filmColor
import com.fitpal.app.ui.theme.glass
import com.fitpal.app.ui.theme.glassSoft
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** "Your new habit" everywhere it shows (spec 21): one view model, the same sheets from every entry point. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HabitViewModel @Inject constructor(private val repo: HabitRepository) : ViewModel() {
    val active: StateFlow<HabitEntity?> = repo.active().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val proposed: StateFlow<HabitEntity?> = repo.proposed().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val next: StateFlow<HabitEntity?> = repo.next().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val built: StateFlow<List<HabitEntity>> = repo.built().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** The active habit's progress, recomputed when it changes. */
    val progress: StateFlow<HabitProgress.Summary?> = active.flatMapLatest { h ->
        if (h == null) flowOf<HabitProgress.Summary?>(null) else flow<HabitProgress.Summary?> { emit(runCatching { repo.progress(h) }.getOrNull()) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun day(h: HabitEntity): Int = repo.dayNumber(h)
    fun start(h: HabitEntity, text: String = h.text, reason: String = h.reason, cue: String = h.cue) { viewModelScope.launch { repo.start(h, text, reason, cue) } }
    fun saveForNext(h: HabitEntity) { viewModelScope.launch { repo.saveForNext(h) } }
    fun dismiss(h: HabitEntity) { viewModelScope.launch { repo.dismiss(h) } }
    fun stop(h: HabitEntity) { viewModelScope.launch { repo.stop(h) } }
    fun build(h: HabitEntity) { viewModelScope.launch { repo.build(h) } }
    fun restore(h: HabitEntity) { viewModelScope.launch { repo.restore(h) } }
    fun setNotes(h: HabitEntity, notes: String) { viewModelScope.launch { repo.setNotes(h, notes) } }
    fun setCueDone(h: HabitEntity, done: Boolean) { viewModelScope.launch { repo.setCueDone(h, done) } }
}

/** Day + the short form, for one-line mentions: "Your new habit: half first". */
fun habitLine(h: HabitEntity): String = "Your new habit: ${h.short}"

/**
 * The coach's proposal, compact and filled in (round 3, R3·1): eyebrow, the habit, the reason, the cue, and
 * Start · Edit · Not now. No fields until Edit.
 */
@Composable
fun HabitProposalCard(h: HabitEntity, onStart: () -> Unit, onEdit: () -> Unit, onNotNow: () -> Unit, modifier: Modifier = Modifier, onSaveForNext: (() -> Unit)? = null) {
    Column(modifier.fillMaxWidth().glass().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = GoldLight, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(6.dp))
            Text("A NEW HABIT TO TRY", style = MaterialTheme.typography.labelSmall, color = GoldLight, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        }
        Text(h.text, style = MaterialTheme.typography.titleMedium, color = Cream)
        if (h.reason.isNotBlank()) IconLine(Icons.Default.Eco, h.reason)
        if (h.cue.isNotBlank()) IconLine(Icons.AutoMirrored.Filled.StickyNote2, h.cue)
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Another habit is running: this one can wait for its turn (Up next).
            if (onSaveForNext != null) GoldPill("Save for next", onClick = onSaveForNext)
            else {
                GoldPill("Start", onClick = onStart)
                Spacer(Modifier.width(8.dp))
                SetupPill("Edit", selected = false, onClick = onEdit)
            }
            Spacer(Modifier.weight(1f))
            Text("Not now", style = MaterialTheme.typography.labelLarge, color = CreamMuted, modifier = Modifier.clip(CircleShape).clickable(onClick = onNotNow).padding(8.dp))
        }
    }
}

@Composable
private fun IconLine(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, tint = CreamMuted, modifier = Modifier.padding(top = 2.dp).size(14.dp))
        Spacer(Modifier.width(7.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = CreamMuted)
    }
}

/**
 * A label and its content in one rounded box (round 3, the user's note: labels used to look detached from what they
 * name) — the Settings-group look.
 */
@Composable
fun HabitGroup(label: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().glassSoft(RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = CreamMuted, fontWeight = FontWeight.SemiBold)
        content()
    }
}

@Composable
private fun GroupField(value: String, onChange: (String) -> Unit, placeholder: String, max: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = CreamFaint)
            BasicTextField(
                value = value, onValueChange = { onChange(it.take(max)) },
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = Cream),
                cursorBrush = SolidColor(GoldLight), modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.width(6.dp))
        Icon(Icons.Default.Edit, contentDescription = null, tint = CreamFaint, modifier = Modifier.size(14.dp))
    }
}

/** "Edit your new habit" — only after tapping Edit: the words, the reason (chips + your own), the cue. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HabitEditSheet(h: HabitEntity, starting: Boolean, onSave: (text: String, reason: String, cue: String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(h.text) }
    var reason by remember { mutableStateOf(h.reason) }
    var cue by remember { mutableStateOf(h.cue) }
    var ownReason by remember { mutableStateOf(false) }
    val reasons = (listOf(h.reason) + HabitParser.tipsFromJson(h.reasonsJson)).filter { it.isNotBlank() }.distinct()
    TrackerSheet(title = "Edit your new habit", onDismiss = onDismiss) {
        HabitGroup("In your words") { GroupField(text, { text = it }, "When I…, I…", HabitParser.MAX_TEXT) }
        HabitGroup("Why it matters to you") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                reasons.forEach { r -> SetupPill(r, selected = !ownReason && reason == r) { ownReason = false; reason = r } }
                SetupPill("+ Your own", selected = ownReason) { ownReason = true; if (reason in reasons) reason = "" }
            }
            if (ownReason) GroupField(reason, { reason = it }, "Your reason", HabitParser.MAX_REASON)
        }
        HabitGroup("Make it hard to forget") { GroupField(cue, { cue = it }, "A note somewhere you'll see it", HabitParser.MAX_CUE) }
        GoldButton(if (starting) "Start" else "Save", onClick = { onSave(text, reason, cue) }, enabled = text.trim().length >= 8, modifier = Modifier.fillMaxWidth())
    }
}

/**
 * The full habit (round 3, R3·2) — the same sheet from Home, Add food, the Coach tab and the widget: the habit, the
 * reason, why the coach suggested it, the cue with Done, tips, progress from the logs, your notes, and
 * Edit · It's automatic now · Stop this habit.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HabitSheet(onDismiss: () -> Unit, viewModel: HabitViewModel = hiltViewModel()) {
    val h by viewModel.active.collectAsStateWithLifecycle()
    val progress by viewModel.progress.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }
    var confirmStop by remember { mutableStateOf(false) }
    val habit = h
    if (habit == null) { LaunchedEffect(Unit) { onDismiss() }; return }
    var notes by remember(habit.id) { mutableStateOf(habit.notes) }
    fun close() { if (notes != habit.notes) viewModel.setNotes(habit, notes); onDismiss() }
    val measure = HabitMeasure.decode(habit.measure)

    TrackerSheet(title = null, onDismiss = ::close) {
        Text("YOUR NEW HABIT · DAY ${viewModel.day(habit)}", style = MaterialTheme.typography.labelSmall, color = GoldLight, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Text(habit.text, style = MaterialTheme.typography.titleLarge, color = Cream)
        if (habit.reason.isNotBlank()) Text(habit.reason, style = MaterialTheme.typography.bodySmall, color = CreamMuted)
        if (habit.why.isNotBlank()) HabitGroup("Why the coach suggested it") { Text(habit.why, style = MaterialTheme.typography.bodyMedium, color = Cream) }
        if (habit.cue.isNotBlank()) HabitGroup("Make it hard to forget") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.StickyNote2, contentDescription = null, tint = GoldLight, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(7.dp))
                Text(habit.cue, style = MaterialTheme.typography.bodyMedium, color = Cream, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                DoneChip(habit.cueDone) { viewModel.setCueDone(habit, !habit.cueDone) }
            }
        }
        // The lock-screen picture: only when the coach picked a phone cue (rare, the user's rule), and only on confirm.
        if (HabitRepository.cueKind(habit) == com.fitpal.app.domain.model.CueKind.PHONE) LockScreenPicture(habit.text)
        val tips = HabitParser.tipsFromJson(habit.tipsJson)
        if (tips.isNotEmpty()) HabitGroup("Tips from your coach") {
            tips.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium, color = Cream) }
        }
        progress?.let { p ->
            if (measure != HabitMeasure.None) HabitGroup(HabitProgress.title(measure)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    // At least two weeks of slots, so day 1 is one small bar, not one long one.
                    val shown = p.days.takeLast(28)
                    (shown + List((14 - shown.size).coerceAtLeast(0)) { null }).forEach { d ->
                        Box(
                            Modifier.weight(1f).height(7.dp).clip(RoundedCornerShape(3.dp)).background(
                                when (d) { true -> GoldLight.copy(alpha = 0.75f); false -> filmColor(0.14f); null -> filmColor(0.05f) }
                            )
                        )
                    }
                }
                Text(
                    HabitProgress.line(measure, p)?.let { "$it · from what you logged" } ?: "Nothing to go on yet: it fills in as you log.",
                    style = MaterialTheme.typography.labelSmall, color = CreamMuted
                )
            }
        }
        HabitGroup("Your notes") { GroupField(notes, { notes = it }, "Add a note for yourself or the coach…", 500) }
        if (confirmStop) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Stop this habit?", style = MaterialTheme.typography.bodyMedium, color = Cream, modifier = Modifier.weight(1f))
                SetupPill("Stop it", selected = false) { viewModel.stop(habit); onDismiss() }
                Spacer(Modifier.width(6.dp))
                SetupPill("Keep it", selected = false) { confirmStop = false }
            }
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SetupPill("Edit", selected = false) { editing = true }
                SetupPill("It's automatic now", selected = false) { viewModel.build(habit); onDismiss() }
                Text("Stop this habit", style = MaterialTheme.typography.labelLarge, color = CreamMuted, modifier = Modifier.clip(CircleShape).clickable { confirmStop = true }.padding(8.dp))
            }
        }
    }
    if (editing) {
        HabitEditSheet(habit, starting = false, onSave = { t, r, c -> viewModel.start(habit, t, r, c); editing = false }, onDismiss = { editing = false })
    }
}

@Composable
private fun DoneChip(done: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.clip(CircleShape).background(if (done) ScoreFair.copy(alpha = 0.14f) else filmColor(0.06f)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (done) { Icon(Icons.Default.Check, contentDescription = null, tint = ScoreFair, modifier = Modifier.size(12.dp)); Spacer(Modifier.width(4.dp)) }
        Text(if (done) "Done" else "Mark done", style = MaterialTheme.typography.labelMedium, color = if (done) ScoreFair else CreamMuted)
    }
}

/**
 * The habit on the Coach tab: a proposal waiting (compact card), or the active one ("Your new habit · day N"), plus
 * "Habits you've built". Nothing when there's neither.
 */
@Composable
fun CoachHabitCard(modifier: Modifier = Modifier, viewModel: HabitViewModel = hiltViewModel()) {
    val proposed by viewModel.proposed.collectAsStateWithLifecycle()
    val active by viewModel.active.collectAsStateWithLifecycle()
    val built by viewModel.built.collectAsStateWithLifecycle()
    val next by viewModel.next.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<HabitEntity?>(null) }
    var sheet by remember { mutableStateOf(false) }
    var showBuilt by remember { mutableStateOf(false) }
    val p = proposed
    val a = active
    if (p == null && a == null && built.isEmpty()) return
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (a != null) {
            Column(Modifier.fillMaxWidth().glass().clickable { sheet = true }.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("YOUR NEW HABIT · DAY ${viewModel.day(a)}", style = MaterialTheme.typography.labelSmall, color = GoldLight, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Text(a.text, style = MaterialTheme.typography.titleMedium, color = Cream)
                if (a.reason.isNotBlank()) Text(a.reason, style = MaterialTheme.typography.bodySmall, color = CreamFaint)
                if (a.cue.isNotBlank()) {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(filmColor(0.05f)).padding(horizontal = 9.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Filled.StickyNote2, contentDescription = null, tint = GoldLight, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(7.dp))
                        Text(a.cue + if (a.cueDone) " · done" else "", style = MaterialTheme.typography.bodySmall, color = CreamMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            next?.let { n ->
                Row(Modifier.fillMaxWidth().glass().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                        Text("Up next", style = MaterialTheme.typography.labelMedium, color = GoldLight)
                        Text(n.text, style = MaterialTheme.typography.bodyMedium, color = Cream, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(
                        androidx.compose.material.icons.Icons.Default.Close, contentDescription = "Remove from Up next", tint = CreamMuted,
                        modifier = Modifier.size(44.dp).clip(CircleShape).clickable { viewModel.dismiss(n) }.padding(13.dp)
                    )
                }
            }
        }
        if (p != null) HabitProposalCard(
            p, onStart = { viewModel.start(p) }, onEdit = { editing = p }, onNotNow = { viewModel.dismiss(p) },
            onSaveForNext = if (a != null) ({ viewModel.saveForNext(p) }) else null
        )
        if (built.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().glass().clickable { showBuilt = true }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Habits you've built", style = MaterialTheme.typography.bodyLarge, color = Cream, modifier = Modifier.weight(1f))
                Text("${built.size}", style = MaterialTheme.typography.labelLarge, color = CreamMuted)
            }
        }
    }
    editing?.let { e -> HabitEditSheet(e, starting = true, onSave = { t, r, c -> viewModel.start(e, t, r, c); editing = null }, onDismiss = { editing = null }) }
    if (sheet) HabitSheet(onDismiss = { sheet = false }, viewModel = viewModel)
    if (showBuilt) HabitsBuiltSheet(built, onDismiss = { showBuilt = false })
}

@Composable
fun HabitsBuiltSheet(built: List<HabitEntity>, onDismiss: () -> Unit) {
    TrackerSheet(title = "Habits you've built", onDismiss = onDismiss) {
        built.forEach { h ->
            Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.Default.Check, contentDescription = null, tint = ScoreFair, modifier = Modifier.padding(top = 2.dp).size(16.dp))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(h.text, style = MaterialTheme.typography.bodyMedium, color = Cream)
                    Text(builtSince(h), style = MaterialTheme.typography.labelSmall, color = CreamFaint)
                }
            }
        }
    }
}

private fun builtSince(h: HabitEntity): String {
    val zone = java.time.ZoneId.systemDefault()
    val start = h.startedAt?.let { java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalDate() } ?: return ""
    val end = h.endedAt?.let { java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalDate() } ?: java.time.LocalDate.now()
    val weeks = (java.time.temporal.ChronoUnit.DAYS.between(start, end) / 7).coerceAtLeast(1)
    return "Since ${start.format(java.time.format.DateTimeFormatter.ofPattern("d MMM"))} · $weeks week${if (weeks == 1L) "" else "s"}"
}

/**
 * The one-line mention (Home under the greeting = H1, Add food above the tiles), tapping opens the full sheet.
 * [onlyForMeal] = a meal type: shown only when the habit is about that meal (or any meal).
 */
@Composable
fun HabitMention(modifier: Modifier = Modifier, onlyForMeal: String? = null, viewModel: HabitViewModel = hiltViewModel()) {
    val h by viewModel.active.collectAsStateWithLifecycle()
    val habit = h ?: return
    if (onlyForMeal != null && habit.meal != HabitParser.ANY && habit.meal != onlyForMeal) return
    var sheet by remember { mutableStateOf(false) }
    Row(
        modifier.clip(RoundedCornerShape(10.dp)).clickable { sheet = true }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.AutoMirrored.Filled.StickyNote2, contentDescription = null, tint = GoldLight, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(6.dp))
        Text(habitLine(habit), style = MaterialTheme.typography.labelLarge, color = GoldLight, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (sheet) HabitSheet(onDismiss = { sheet = false }, viewModel = viewModel)
}


@Composable
private fun LockScreenPicture(text: String) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var preview by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var result by remember { mutableStateOf<String?>(null) }
    HabitGroup("On your lock screen") {
        val bmp = preview
        if (bmp == null) {
            Text("A picture of your habit for the lock screen, in your look.", style = MaterialTheme.typography.bodySmall, color = CreamMuted)
            SetupPill("Make a lock-screen picture", selected = false) { preview = HabitLockScreen.render(context, text) }
        } else {
            androidx.compose.foundation.Image(
                bitmap = bmp.asImageBitmap(), contentDescription = "Lock-screen picture with your habit",
                modifier = Modifier.height(220.dp).clip(RoundedCornerShape(14.dp))
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                GoldPill("Set as lock screen", onClick = {
                    result = if (HabitLockScreen.apply(context, bmp)) "Done. Lock your phone to see it." else "Your phone didn't allow it."
                })
                Spacer(Modifier.width(8.dp))
                Text("Not now", style = MaterialTheme.typography.labelLarge, color = CreamMuted, modifier = Modifier.clip(CircleShape).clickable { preview = null }.padding(8.dp))
            }
            result?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Cream) }
        }
    }
}
