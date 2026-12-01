package com.fitpal.app.ui.screen.coach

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.fitpal.app.data.repository.CoachMemoryRepository
import com.fitpal.app.data.repository.SettingsRepository
import com.fitpal.app.domain.model.CoachMemoryParser
import com.fitpal.app.domain.model.CoachReason
import com.fitpal.app.domain.model.WorkStatus
import com.fitpal.app.ui.theme.FastingColor
import com.fitpal.app.ui.theme.ScoreGreen
import com.fitpal.app.ui.theme.ScoreRed
import androidx.compose.foundation.border
import com.fitpal.app.domain.model.MemoryLine
import com.fitpal.app.domain.model.MemorySection
import com.fitpal.app.ui.component.BackdropTheme
import com.fitpal.app.ui.component.GlassTopBar
import com.fitpal.app.ui.component.GoldButton
import com.fitpal.app.ui.component.GradientBackdrop
import com.fitpal.app.ui.component.SetupPill
import com.fitpal.app.ui.component.TrackerSheet
import com.fitpal.app.ui.theme.Cream
import com.fitpal.app.ui.theme.CreamFaint
import com.fitpal.app.ui.theme.CreamMuted
import com.fitpal.app.ui.theme.GoldLight
import com.fitpal.app.ui.theme.OverlaySurface
import com.fitpal.app.ui.theme.ScoreFair
import com.fitpal.app.ui.theme.filmColor
import com.fitpal.app.ui.theme.glass
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.inject.Inject

@HiltViewModel
class CoachMemoryViewModel @Inject constructor(
    private val memory: CoachMemoryRepository,
    private val settings: SettingsRepository
) : ViewModel() {
    val lines: StateFlow<List<MemoryLine>> = memory.lines.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    /** Profile → About your situation, shown as "In your own words". */
    val ownWords: StateFlow<String> = settings.personalContext

    fun add(section: MemorySection, text: String, work: CoachMemoryRepository.WorkFields? = null) =
        viewModelScope.launch { memory.add(section, text, work) }
    fun editWork(id: Long, text: String, work: CoachMemoryRepository.WorkFields) = viewModelScope.launch { memory.editWork(id, text, work) }
    fun edit(id: Long, text: String) = viewModelScope.launch { memory.edit(id, text) }
    fun remove(line: MemoryLine) = viewModelScope.launch { memory.remove(line.id) }
    fun restore(line: MemoryLine) = viewModelScope.launch { memory.restore(line) }
    fun setOwnWords(text: String) = settings.setPersonalContext(text)
}

/**
 * "What your coach knows" (the 17 Nov review, #2): the coach memory, readable and editable. Your own words
 * (Profile → About your situation) on top, then each section with its lines — the date each came from, or
 * "yours" for a line you wrote or edited (the coach never changes those). ⋯ on a line edits or removes it
 * (with Undo); "+ Add something yourself" adds a line of your own.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CoachMemoryScreen(onBack: () -> Unit, viewModel: CoachMemoryViewModel = hiltViewModel()) {
    val lines by viewModel.lines.collectAsStateWithLifecycle()
    val ownWords by viewModel.ownWords.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<MemoryLine?>(null) }
    var adding by remember { mutableStateOf(false) }
    var editingOwn by remember { mutableStateOf(false) }

    fun remove(line: MemoryLine) {
        viewModel.remove(line)
        scope.launch {
            if (snackbar.showSnackbar("Removed", actionLabel = "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                viewModel.restore(line)
            }
        }
    }

    GradientBackdrop(theme = BackdropTheme.TRENDS) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                GlassTopBar(title = "What your coach knows", onBack = onBack, marquee = true)
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 40.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        "Built from your answers to your coach. Edit or remove anything.",
                        style = MaterialTheme.typography.bodySmall, color = CreamMuted
                    )
                    Column(Modifier.fillMaxWidth().glass().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionLabel("In your own words")
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { editingOwn = true }.padding(vertical = 2.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                ownWords.ifBlank { "Anything your coach should always keep in mind — your situation, limits, what matters to you." },
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (ownWords.isBlank()) CreamFaint else Cream,
                                modifier = Modifier.weight(1f)
                            )
                            Text("Edit", style = MaterialTheme.typography.labelLarge, color = GoldLight, modifier = Modifier.padding(start = 10.dp))
                        }
                        // The coaching loop first (2.19, spec 19 §8): what keeps coming up, why, what's being tried.
                        Divider()
                        SectionLabel(MemorySection.WORKING.title)
                        val working = lines.filter { it.section == MemorySection.WORKING }
                        if (working.isEmpty()) {
                            Text(
                                "Nothing yet. When something keeps coming up, your coach will note why and what you're trying.",
                                style = MaterialTheme.typography.bodyMedium, color = CreamMuted
                            )
                        }
                        working.forEach { line -> WorkRow(line, onEdit = { editing = line }, onRemove = { remove(line) }) }
                        if (lines.none { it.section != MemorySection.WORKING }) {
                            Divider()
                            Text(
                                "Nothing else yet. Your coach adds to this after your overviews, from your answers.",
                                style = MaterialTheme.typography.bodyMedium, color = CreamMuted
                            )
                        }
                        MemorySection.entries.filter { it != MemorySection.WORKING }.forEach { section ->
                            val inSection = lines.filter { it.section == section }
                            if (inSection.isEmpty()) return@forEach
                            Divider()
                            SectionLabel(section.title)
                            inSection.forEach { line -> MemoryRow(line, onEdit = { editing = line }, onRemove = { remove(line) }) }
                        }
                    }
                    Text(
                        "+ Add something yourself", style = MaterialTheme.typography.labelLarge, color = GoldLight,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { adding = true }.padding(vertical = 8.dp, horizontal = 4.dp)
                    )
                }
            }
            SnackbarHost(snackbar, modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp)) { data ->
                androidx.compose.material3.Snackbar(
                    snackbarData = data, containerColor = OverlaySurface, contentColor = Cream,
                    actionColor = GoldLight, shape = RoundedCornerShape(16.dp)
                )
            }
        }
    }

    editing?.let { line ->
        if (line.section == MemorySection.WORKING) {
            WorkSheet(
                title = "Edit", line = line,
                onSave = { text, work -> viewModel.editWork(line.id, text, work); editing = null },
                onDismiss = { editing = null }
            )
        } else {
            LineSheet(
                title = "Edit", initial = line.text, section = null,
                onSave = { text, _, _ -> viewModel.edit(line.id, text); editing = null },
                onDismiss = { editing = null }
            )
        }
    }
    if (adding) {
        LineSheet(
            title = "Add something yourself", initial = "", section = MemorySection.LIFE,
            onSave = { text, section, work -> viewModel.add(section ?: MemorySection.LIFE, text, work); adding = false },
            onDismiss = { adding = false }
        )
    }
    if (editingOwn) {
        var text by remember { mutableStateOf(ownWords) }
        TrackerSheet(title = "In your own words", onDismiss = { editingOwn = false }) {
            OutlinedTextField(
                value = text, onValueChange = { text = it.take(600) },
                placeholder = { Text("e.g. I work 12-hour shifts on Tuesdays and Thursdays") },
                minLines = 3, maxLines = 8,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth()
            )
            Text("The same as Profile & goals → About your situation.", style = MaterialTheme.typography.bodySmall, color = CreamMuted)
            GoldButton("Save", onClick = { viewModel.setOwnWords(text); editingOwn = false }, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** One line: what the coach knows, when it came from (or "yours"), and a ⋯ to edit or remove it. */
@Composable
private fun MemoryRow(line: MemoryLine, onEdit: () -> Unit, onRemove: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        DatePill(line)
        Spacer(Modifier.width(8.dp))
        Text(line.text, style = MaterialTheme.typography.bodyMedium, color = Cream, modifier = Modifier.weight(1f).padding(top = 1.dp))
        Box {
            Icon(
                Icons.Default.MoreHoriz, contentDescription = "More for this line", tint = CreamFaint,
                modifier = Modifier.size(32.dp).clip(CircleShape).clickable { menu = true }.padding(6.dp)
            )
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Edit") }, onClick = { menu = false; onEdit() })
                DropdownMenuItem(text = { Text("Remove") }, onClick = { menu = false; onRemove() })
            }
        }
    }
}

@Composable
private fun DatePill(line: MemoryLine) {
    val label = if (line.mine) "yours" else runCatching {
        LocalDate.parse(line.sourceDate).format(DateTimeFormatter.ofPattern("d MMM"))
    }.getOrDefault(line.sourceDate)
    val color = if (line.mine) ScoreFair else CreamFaint
    Text(
        label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = color, maxLines = 1,
        modifier = Modifier.padding(top = 2.dp).clip(RoundedCornerShape(50)).background(filmColor(0.06f)).padding(horizontal = 7.dp, vertical = 2.dp)
    )
}

@Composable
private fun SectionLabel(text: String) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = GoldLight, letterSpacing = 1.1.sp)
}

@Composable
private fun Divider() = androidx.compose.material3.HorizontalDivider(color = filmColor(0.08f))

/**
 * Edit a line, or write a new one (then [section] picks where it goes). Saving makes it yours. Picking "What we're
 * working on" adds its why / trying / how-it's-going fields.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LineSheet(
    title: String,
    initial: String,
    section: MemorySection?,
    onSave: (String, MemorySection?, CoachMemoryRepository.WorkFields?) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf(initial) }
    var picked by remember { mutableStateOf(section) }
    var reason by remember { mutableStateOf<CoachReason?>(null) }
    var approach by remember { mutableStateOf("") }
    var status by remember { mutableStateOf(WorkStatus.TRYING) }
    TrackerSheet(title = title, onDismiss = onDismiss) {
        if (section != null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MemorySection.entries.forEach { s -> SetupPill(s.title, selected = picked == s) { picked = s } }
            }
        }
        OutlinedTextField(
            value = text, onValueChange = { text = it.take(CoachMemoryParser.MAX_LINE) },
            placeholder = { Text(if (picked == MemorySection.WORKING) "The pattern, e.g. Evening snacking after long days" else "One plain sentence") },
            minLines = 2, maxLines = 5,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth()
        )
        if (picked == MemorySection.WORKING) {
            WorkFieldsEditor(reason, { reason = it }, approach, { approach = it }, status, { status = it })
        }
        Text("Your coach reads this but won't change your words.", style = MaterialTheme.typography.bodySmall, color = CreamMuted)
        Spacer(Modifier.height(2.dp))
        GoldButton(
            "Save",
            onClick = {
                val work = if (picked == MemorySection.WORKING) CoachMemoryRepository.WorkFields(reason, approach, status) else null
                onSave(text, picked, work)
            },
            enabled = text.isNotBlank(), modifier = Modifier.fillMaxWidth()
        )
    }
}

/**
 * One "What we're working on" line (2.19, spec 19 §8): the pattern, then the coach's read of why (violet; "· yours"
 * when you set it), what's being tried, and how it's going, with the day it started. ⋯ edits or removes it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkRow(line: MemoryLine, onEdit: () -> Unit, onRemove: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val status = line.status ?: WorkStatus.TRYING
    val dropped = status == WorkStatus.DROPPED
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(filmColor(0.04f))
            .padding(start = 12.dp, top = 8.dp, bottom = 10.dp, end = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Text(
                line.text, style = MaterialTheme.typography.bodyMedium,
                color = if (dropped) CreamFaint else Cream, modifier = Modifier.weight(1f).padding(top = 5.dp)
            )
            Box {
                Icon(
                    Icons.Default.MoreHoriz, contentDescription = "More for this line", tint = CreamFaint,
                    modifier = Modifier.size(32.dp).clip(CircleShape).clickable { menu = true }.padding(6.dp)
                )
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Edit") }, onClick = { menu = false; onEdit() })
                    DropdownMenuItem(text = { Text("Remove") }, onClick = { menu = false; onRemove() })
                }
            }
        }
        FlowRow(
            Modifier.padding(end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val reason = line.reason ?: CoachReason.UNKNOWN
            WorkChip("Why: ${reason.label}" + if (line.reasonMine) " · yours" else "", FastingColor, dropped)
            line.approach?.takeIf { it.isNotBlank() }?.let { WorkChip("Trying: $it", CreamMuted, dropped) }
            WorkChip(status.label, statusColor(status), dropped)
            val since = runCatching { LocalDate.parse(line.sourceDate).format(DateTimeFormatter.ofPattern("d MMM")) }.getOrDefault(line.sourceDate)
            Text(
                "since $since", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = CreamFaint,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
        }
    }
}

@Composable
private fun WorkChip(text: String, color: androidx.compose.ui.graphics.Color, faded: Boolean) {
    val c = if (faded) CreamFaint else color
    Text(
        text, style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp), color = c, maxLines = 2,
        modifier = Modifier.clip(RoundedCornerShape(50)).border(1.dp, c.copy(alpha = 0.4f), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

private fun statusColor(status: WorkStatus): androidx.compose.ui.graphics.Color = when (status) {
    WorkStatus.HELPING -> ScoreGreen
    WorkStatus.NOT_HELPING -> ScoreRed
    WorkStatus.TRYING -> CreamMuted
    WorkStatus.DROPPED -> CreamFaint
}

/** Edit a working line: its words, why (six chips), what's being tried, and how it's going. */
@Composable
private fun WorkSheet(
    title: String,
    line: MemoryLine,
    onSave: (String, CoachMemoryRepository.WorkFields) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf(line.text) }
    var reason by remember { mutableStateOf(line.reason) }
    var approach by remember { mutableStateOf(line.approach.orEmpty()) }
    var status by remember { mutableStateOf(line.status ?: WorkStatus.TRYING) }
    TrackerSheet(title = title, onDismiss = onDismiss) {
        OutlinedTextField(
            value = text, onValueChange = { text = it.take(CoachMemoryParser.MAX_LINE) },
            placeholder = { Text("The pattern") },
            minLines = 2, maxLines = 5,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth()
        )
        WorkFieldsEditor(reason, { reason = it }, approach, { approach = it }, status, { status = it })
        Text(
            "Your words and the reason you pick stay yours. Your coach can still update what you're trying and how it's going.",
            style = MaterialTheme.typography.bodySmall, color = CreamMuted
        )
        Spacer(Modifier.height(2.dp))
        GoldButton(
            "Save",
            onClick = { onSave(text, CoachMemoryRepository.WorkFields(reason.takeIf { it != line.reason }, approach, status)) },
            enabled = text.isNotBlank(), modifier = Modifier.fillMaxWidth()
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkFieldsEditor(
    reason: CoachReason?, onReason: (CoachReason) -> Unit,
    approach: String, onApproach: (String) -> Unit,
    status: WorkStatus, onStatus: (WorkStatus) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel("Why it happens")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CoachReason.entries.forEach { r -> SetupPill(r.label, selected = reason == r) { onReason(r) } }
        }
        SectionLabel("What we're trying")
        OutlinedTextField(
            value = approach, onValueChange = { onApproach(it.take(CoachMemoryParser.MAX_APPROACH)) },
            placeholder = { Text("e.g. a protein snack before going out") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth()
        )
        SectionLabel("How it's going")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            WorkStatus.entries.forEach { st -> SetupPill(st.label, selected = status == st) { onStatus(st) } }
        }
    }
}
