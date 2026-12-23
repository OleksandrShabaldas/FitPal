package com.fitpal.app.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fitpal.app.ui.theme.CalorieColor
import com.fitpal.app.ui.theme.Cream
import com.fitpal.app.ui.theme.CreamMuted
import com.fitpal.app.ui.theme.GoldLight
import com.fitpal.app.ui.theme.OverlaySurface
import com.fitpal.app.ui.theme.glassSoft

/** One dish of a meal, for [CombineSheet]: [id] is whatever the screen knows it by. */
data class CombineDish<T>(val id: T, val name: String, val kcal: Int, val isDrink: Boolean)

/**
 * "Combine with…" (spec 23): which of the meal's other dishes [dish] joins. One tap joins that one; with two or more
 * other foods, the first row joins them all (drinks stay their own unless picked by name).
 */
@Composable
fun <T> CombineSheet(dish: CombineDish<T>, others: List<CombineDish<T>>, onPick: (List<T>) -> Unit, onDismiss: () -> Unit) {
    val foods = others.filterNot { it.isDrink }
    TrackerSheet(title = "Combine with…", onDismiss = onDismiss) {
        Text(
            "It joins \"${dish.name}\" as one dish. The amounts stay as they are.",
            style = MaterialTheme.typography.bodyMedium, color = CreamMuted, maxLines = 4, overflow = TextOverflow.Ellipsis
        )
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (foods.size > 1) DishRow(if (foods.size == 2) "Both other ${if (others.size == 2) "dishes" else "foods"}" else "All ${foods.size} other ${if (foods.size == others.size) "dishes" else "foods"}", foods.sumOf { it.kcal }, gold = true) { onPick(foods.map { it.id }) }
            others.forEach { d -> DishRow(d.name, d.kcal, gold = false) { onPick(listOf(d.id)) } }
        }
    }
}

@Composable
private fun DishRow(name: String, kcal: Int, gold: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().glassSoft().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(name, style = MaterialTheme.typography.titleSmall, color = if (gold) GoldLight else Cream, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text("$kcal kcal", style = MaterialTheme.typography.labelLarge, color = CalorieColor, maxLines = 1)
    }
}

/** After a combine: "Combined into one dish · Undo", once per [before]. */
@Composable
fun <T : Any> CombinedUndo(before: T?, host: SnackbarHostState, onShown: () -> Unit, onUndo: (T) -> Unit) {
    LaunchedEffect(before) {
        val was = before ?: return@LaunchedEffect
        // Shown first, cleared after: clearing it would cancel this effect.
        val result = host.showSnackbar("Combined into one dish", actionLabel = "Undo", duration = SnackbarDuration.Long)
        if (result == SnackbarResult.ActionPerformed) onUndo(was)
        onShown()
    }
}

/** The app's snackbar look; [modifier] places it above a page's floating controls. */
@Composable
fun FpSnackbarHost(host: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(host, modifier) { data ->
        Snackbar(snackbarData = data, containerColor = OverlaySurface, contentColor = Cream, actionColor = GoldLight, shape = RoundedCornerShape(16.dp))
    }
}
