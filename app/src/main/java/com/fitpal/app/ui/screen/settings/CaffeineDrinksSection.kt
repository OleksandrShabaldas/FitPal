package com.fitpal.app.ui.screen.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitpal.app.domain.Caffeine
import com.fitpal.app.domain.CaffeinePreset
import com.fitpal.app.ui.component.GlassButton
import com.fitpal.app.ui.component.GlassNumberField
import com.fitpal.app.ui.component.GoldButton
import com.fitpal.app.ui.component.SetupPill
import com.fitpal.app.ui.component.TrackerSheet
import com.fitpal.app.ui.theme.CaffeineColor
import com.fitpal.app.ui.theme.CreamFaint
import com.fitpal.app.ui.theme.CreamMuted
import com.fitpal.app.ui.theme.GoldLight
import com.fitpal.app.ui.theme.glass

/**
 * Settings → Caffeine → Your drinks (docs/redesign/12, #3): the drinks the caffeine planner offers,
 * least caffeine first. Add your own, remove any (never the last), bring back the ones that used to
 * ship. The three starred in the planner's "More…" sit on its card.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CaffeineDrinksSection(viewModel: SettingsViewModel) {
    val settings by viewModel.caffeineSettings.collectAsStateWithLifecycle()
    if (!settings.enabled) return
    val drinks by viewModel.caffeineDrinks.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<CaffeinePreset?>(null) }
    var confirmReset by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth().glass().padding(16.dp)) {
        Text("Your drinks", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(
            "What the planner on the Caffeine page offers. Star three in its \"More…\" to keep them on the card.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        drinks.forEach { d ->
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { editing = d }.padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(d.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    // Serving · size · calories; a drink without calories says so, since the planner can't log it yet.
                    val sub = listOfNotNull(
                        d.serving.takeIf { it.isNotBlank() },
                        d.ml?.let { "$it ml" },
                        d.kcal?.let { "${kotlin.math.round(it).toInt()} kcal" } ?: "add calories to log it"
                    ).joinToString(" · ")
                    Text(sub, style = MaterialTheme.typography.labelSmall, color = CreamFaint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text("${d.mg} mg", style = MaterialTheme.typography.labelLarge, color = CaffeineColor)
                if (drinks.size > 1) {
                    Icon(
                        Icons.Default.Close, contentDescription = "Remove ${d.label}", tint = CreamMuted,
                        modifier = Modifier.size(40.dp).clip(CircleShape).clickable { viewModel.removeCaffeineDrink(d.label) }.padding(11.dp)
                    )
                } else {
                    Spacer(Modifier.width(40.dp))
                }
            }
        }
        val missing = Caffeine.SUGGESTED_DRINKS.filter { s -> drinks.none { it.label.equals(s.label, ignoreCase = true) } }
        if (missing.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text("Add back", style = MaterialTheme.typography.labelLarge, color = CreamMuted)
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                missing.forEach { s -> SetupPill("+ ${s.label} · ${s.mg}", selected = false) { viewModel.addCaffeineDrink(s) } }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlassButton("+ Add a drink", onClick = { adding = true })
            Spacer(Modifier.weight(1f))
            if (confirmReset) {
                Text(
                    "Reset", style = MaterialTheme.typography.labelLarge, color = GoldLight,
                    modifier = Modifier.clip(CircleShape).clickable { viewModel.resetCaffeineDrinks(); confirmReset = false }.padding(8.dp)
                )
                Text(
                    "Cancel", style = MaterialTheme.typography.labelLarge, color = CreamMuted,
                    modifier = Modifier.clip(CircleShape).clickable { confirmReset = false }.padding(8.dp)
                )
            } else {
                Text(
                    "Back to the default seven", style = MaterialTheme.typography.labelMedium, color = GoldLight,
                    modifier = Modifier.clip(CircleShape).clickable { confirmReset = true }.padding(8.dp)
                )
            }
        }
    }
    if (adding) {
        DrinkSheet(initial = null, onSave = { viewModel.addCaffeineDrink(it); adding = false }, onDismiss = { adding = false })
    }
    editing?.let { d ->
        DrinkSheet(
            initial = d,
            onSave = { viewModel.replaceCaffeineDrink(d.label, it); editing = null },
            onDismiss = { editing = null }
        )
    }
}

/**
 * A drink of your own, or one being edited: name, serving, caffeine, and (spec 20 §2) its size and nutrition so
 * the planner's "Log it" can log it. Protein, fat and carbs fold under "More".
 */
@Composable
internal fun DrinkSheet(initial: CaffeinePreset?, onSave: (CaffeinePreset) -> Unit, onDismiss: () -> Unit, title: String? = null) {
    var name by remember { mutableStateOf(initial?.label ?: "") }
    var serving by remember { mutableStateOf(initial?.serving ?: "") }
    var mgText by remember { mutableStateOf((initial?.mg ?: 80).toString()) }
    var mlText by remember { mutableStateOf(initial?.ml?.toString() ?: "") }
    var kcalText by remember { mutableStateOf(initial?.kcal?.let { fmt(it) } ?: "") }
    var pText by remember { mutableStateOf(initial?.proteinG?.let { fmt(it) } ?: "") }
    var fText by remember { mutableStateOf(initial?.fatG?.let { fmt(it) } ?: "") }
    var cText by remember { mutableStateOf(initial?.carbsG?.let { fmt(it) } ?: "") }
    var more by remember { mutableStateOf(false) }
    val mg = mgText.toIntOrNull()?.takeIf { it in 1..1000 }
    fun num(t: String): Float? = t.replace(',', '.').toFloatOrNull()?.takeIf { it >= 0f && it < 5000f }
    TrackerSheet(title = title ?: if (initial == null) "Add a drink" else "Edit ${initial.label}", onDismiss = onDismiss) {
        OutlinedTextField(
            value = name, onValueChange = { name = it.take(40) },
            label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = serving, onValueChange = { serving = it.take(30) },
            label = { Text("Serving (optional)") }, placeholder = { Text("e.g. 330 ml can") },
            singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        Text("Caffeine", style = MaterialTheme.typography.titleSmall)
        GlassNumberField(
            text = mgText, onText = { mgText = it },
            step = 5f, min = 0f, max = 1000f, fallback = 80f, maxChars = 4,
            modifier = Modifier.fillMaxWidth()
        )
        Text("mg", style = MaterialTheme.typography.titleMedium, color = CreamMuted, modifier = Modifier.align(Alignment.CenterHorizontally))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = mlText, onValueChange = { mlText = it.filter(Char::isDigit).take(4) },
                label = { Text("Size, ml") }, singleLine = true, modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
            OutlinedTextField(
                value = kcalText, onValueChange = { kcalText = it.take(6) },
                label = { Text("Calories") }, singleLine = true, modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            )
        }
        Text(
            if (more) "Less" else "More: protein, fat, carbs",
            style = MaterialTheme.typography.labelLarge, color = GoldLight,
            modifier = Modifier.clip(CircleShape).clickable { more = !more }.padding(vertical = 6.dp)
        )
        if (more) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Triple("Protein, g", pText) { v: String -> pText = v }, Triple("Fat, g", fText) { v: String -> fText = v }, Triple("Carbs, g", cText) { v: String -> cText = v })
                    .forEach { (label, value, set) ->
                        OutlinedTextField(
                            value = value, onValueChange = { set(it.take(5)) },
                            label = { Text(label) }, singleLine = true, modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        )
                    }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassButton("Cancel", onClick = onDismiss, modifier = Modifier.weight(1f))
            GoldButton(
                if (initial == null) "Add" else "Save",
                onClick = {
                    if (mg != null && name.isNotBlank()) onSave(
                        CaffeinePreset(
                            name.trim(), serving.trim(), mg,
                            ml = mlText.toIntOrNull()?.takeIf { it > 0 },
                            kcal = num(kcalText), proteinG = num(pText), fatG = num(fText), carbsG = num(cText)
                        )
                    )
                },
                enabled = mg != null && name.isNotBlank(),
                modifier = Modifier.weight(1f)
            )
        }
    }
}

private fun fmt(v: Float): String = if (v == kotlin.math.round(v)) kotlin.math.round(v).toInt().toString() else "%.1f".format(java.util.Locale.US, v)
