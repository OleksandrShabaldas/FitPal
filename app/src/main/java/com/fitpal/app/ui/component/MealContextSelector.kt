package com.fitpal.app.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.Alignment
import com.fitpal.app.domain.model.MealContext
import com.fitpal.app.domain.model.TagItem
import com.fitpal.app.ui.theme.LookState
import com.fitpal.app.ui.theme.glassSoft
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.fitpal.app.domain.model.TagSettings
import com.fitpal.app.ui.theme.CreamMuted
import com.fitpal.app.ui.theme.GoldLight

/**
 * The user's meal tags and how to add one, for every meal panel (the 17 Nov review, #4). Filled once by
 * `FitPalActivity` from `SettingsRepository.tagSettings`, like the AI model slots, so the screens don't
 * each have to carry them.
 */
data class MealTagLists(
    val settings: TagSettings = TagSettings(),
    /** Add a new tag to a row ([feeling] = the "How you felt" row) at its end. */
    val add: (name: String, feeling: Boolean) -> Unit = { _, _ -> },
    /** Add a new tag inside the situation tag [parent]. */
    val addInside: (parent: String, name: String) -> Unit = { _, _ -> }
)

val LocalMealTags = compositionLocalOf { MealTagLists() }

/**
 * Optional one-tap tags for a meal, in two rows: **where and who with** and **how you felt**. Multi-select;
 * tapping a selected chip clears it. The rows are the user's own (Settings → Logging & meal times →
 * Situation tags); a tag the meal already has that isn't on the list any more (renamed, hidden or deleted)
 * still shows, selected, so it can be taken off. Each row ends with "+ New", which adds a tag to that row
 * and puts it on this meal. Feeds the AI coach, which reads both.
 *
 * A picked situation tag that has tags inside it (Social → Birthday party…) opens a panel with them under the row,
 * one panel per picked tag, so the main tags never move (spec 23). Picking inside is optional.
 *
 * Custom compact pills (not Material's chunky FilterChip) so a row fits tightly and matches the glass look.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MealContextSelector(
    selected: Set<String>,
    onToggle: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** The "How you felt" row and its label; the caller labels the first row. */
    feelingsLabel: (@Composable () -> Unit)? = null
) {
    val lists = LocalMealTags.current
    val tags = lists.settings
    var adding by remember { mutableStateOf<Boolean?>(null) } // null = closed, true = a feeling, false = situation
    var addingInside by remember { mutableStateOf<TagItem?>(null) }
    val known = (tags.situation + tags.feelings).map { it.name.lowercase() }.toSet()
    // Tags on this meal that aren't in either list any more go with the situation row.
    val strays = selected.filter { MealContext.parentOf(it) == null && it.lowercase() !in known }
    val still = LookState.appearance.reduceMotion

    androidx.compose.foundation.layout.Column(modifier.fillMaxWidth()) {
        TagRow(
            names = tags.shownSituation + tags.situation.filter { it.hidden && it.name in selected }.map { it.name } + strays,
            selected = selected, onToggle = onToggle,
            canAdd = tags.situation.size < TagSettings.MAX_PER_ROW, onAdd = { adding = false }
        )
        (tags.situation + strays.map { TagItem(it) }).forEach { main ->
            // What the meal has inside this tag that the list doesn't show any more (renamed, hidden, deleted) stays, picked.
            val picked = selected.filter { MealContext.parentOf(it) == main.name }.map(MealContext::nameOf)
            val names = main.shownInside + picked.filter { it !in main.shownInside }
            AnimatedVisibility(
                visible = main.name in selected && names.isNotEmpty(),
                enter = if (still) EnterTransition.None else expandVertically(tween(200), expandFrom = Alignment.Top) + fadeIn(tween(200)),
                exit = if (still) ExitTransition.None else shrinkVertically(tween(160), shrinkTowards = Alignment.Top) + fadeOut(tween(120))
            ) {
                androidx.compose.foundation.layout.Column(
                    Modifier.padding(top = 8.dp).fillMaxWidth().glassSoft(RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text(main.name, style = MaterialTheme.typography.labelMedium, color = CreamMuted, maxLines = 1)
                    Spacer(Modifier.height(8.dp))
                    TagRow(
                        names = names, selected = picked.toSet(), onToggle = { onToggle(MealContext.inside(main.name, it)) },
                        canAdd = main.inside.size < TagSettings.MAX_PER_ROW && tags.situation.any { it.name == main.name },
                        onAdd = { addingInside = main }
                    )
                }
            }
        }
        if (feelingsLabel != null) {
            Spacer(Modifier.height(10.dp))
            feelingsLabel()
            Spacer(Modifier.height(8.dp))
            TagRow(
                names = tags.shownFeelings + tags.feelings.filter { it.hidden && it.name in selected }.map { it.name },
                selected = selected, onToggle = onToggle,
                canAdd = tags.feelings.size < TagSettings.MAX_PER_ROW, onAdd = { adding = true }
            )
        }
    }

    addingInside?.let { main ->
        NewTagSheet(
            title = "New tag in ${main.name}", example = "e.g. Game night",
            canUse = main::canAddInside,
            onAdd = { name ->
                lists.addInside(main.name, name)
                val tag = MealContext.inside(main.name, name)
                if (tag !in selected) onToggle(tag)
                addingInside = null
            },
            onDismiss = { addingInside = null }
        )
    }
    adding?.let { feeling ->
        NewTagSheet(
            title = if (feeling) "New feeling" else "New tag", example = if (feeling) "e.g. Anxious" else "e.g. Gym day",
            canUse = tags::canAdd,
            onAdd = { name ->
                lists.add(name, feeling)
                if (name !in selected) onToggle(name)
                adding = null
            },
            onDismiss = { adding = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagRow(names: List<String>, selected: Set<String>, onToggle: (String) -> Unit, canAdd: Boolean, onAdd: () -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        names.distinct().forEach { tag -> ContextChip(tag = tag, selected = tag in selected, onClick = { onToggle(tag) }) }
        if (canAdd) NewChip(onAdd)
    }
}

/** "+ New": a dashed gold pill at the end of a row. */
@Composable
private fun NewChip(onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Text(
        text = "+ New",
        style = MaterialTheme.typography.labelMedium,
        color = GoldLight,
        modifier = Modifier
            .clip(shape)
            .border(BorderStroke(1.dp, GoldLight.copy(alpha = 0.45f)), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    )
}

/** A small sheet to name a new tag; it joins the end of its row (and the list in Settings). */
@Composable
private fun NewTagSheet(title: String, example: String, canUse: (String) -> Boolean, onAdd: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    val clean = TagSettings.clean(name)
    val ok = canUse(clean)
    TrackerSheet(title = title, onDismiss = onDismiss) {
        androidx.compose.material3.OutlinedTextField(
            value = name,
            onValueChange = { if (it.length <= TagSettings.MAX_NAME) name = it },
            label = { Text("Name") },
            placeholder = { Text(example) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth()
        )
        if (clean.isNotEmpty() && !ok) {
            Text("You already have that one.", style = MaterialTheme.typography.bodySmall, color = CreamMuted)
        }
        Spacer(Modifier.height(4.dp))
        GoldButton("Add", onClick = { if (ok) onAdd(clean) }, enabled = ok, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun ContextChip(tag: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    val base = if (selected) {
        Modifier.background(GoldLight.copy(alpha = 0.16f), shape)
            .border(BorderStroke(1.dp, GoldLight.copy(alpha = 0.55f)), shape)
    } else {
        Modifier.border(BorderStroke(1.dp, CreamMuted.copy(alpha = 0.35f)), shape)
    }
    Text(
        text = tag,
        style = MaterialTheme.typography.labelMedium,
        color = if (selected) GoldLight else CreamMuted,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier
            .clip(shape)
            .then(base)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    )
}
