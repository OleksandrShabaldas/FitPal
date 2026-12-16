package com.fitpal.app.ui.screen.addfood

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.MonitorWeight
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitpal.app.data.local.entity.MealLogItemEntity
import com.fitpal.app.ui.component.BackdropTheme
import com.fitpal.app.ui.component.FastingTakeover
import com.fitpal.app.ui.component.GlassTopBar
import com.fitpal.app.ui.component.GradientBackdrop
import com.fitpal.app.ui.component.LocalFastingSchedule
import com.fitpal.app.ui.component.rememberFastingGuard
import com.fitpal.app.ui.component.rememberFastingState
import com.fitpal.app.ui.theme.CalorieColor
import com.fitpal.app.ui.theme.Cream
import com.fitpal.app.ui.theme.CreamMuted
import com.fitpal.app.ui.theme.GoldLight
import com.fitpal.app.ui.theme.glass

@Composable
fun AddFoodScreen(
    onTakePhoto: () -> Unit,
    onImagePicked: (Uri) -> Unit,
    onDescribeToAI: () -> Unit,
    onScanBarcode: () -> Unit,
    onSelectSaved: () -> Unit,
    onManualEntry: () -> Unit,
    onCustomFood: () -> Unit,
    onLogExercise: () -> Unit,
    /** The shared weigh-in (the same one the notification and the weight cards open). */
    onOpenWeighIn: () -> Unit,
    onLogged: () -> Unit,
    onBack: () -> Unit,
    viewModel: AddFoodViewModel = hiltViewModel()
) {
    val recentFoods by viewModel.recentFoods.collectAsStateWithLifecycle()
    val layout by viewModel.layout.collectAsStateWithLifecycle()
    val fastingGuard = rememberFastingGuard()
    val logged by viewModel.logged.collectAsStateWithLifecycle()

    LaunchedEffect(logged) { if (logged) onLogged() }

    val pickMedia = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) onImagePicked(uri) }

    // INTENSE fasting: during a fast, a full-screen stop covers the options until it's swiped past.
    // Only for today (a back-fill of a past day isn't eating now), and once per visit — coming back
    // here from the camera or a search doesn't ask again. It lifts by itself if the window opens.
    val fastingSchedule = LocalFastingSchedule.current
    val fastingState = rememberFastingState(fastingSchedule)
    var passedFastingStop by rememberSaveable { mutableStateOf(false) }
    val showFastingStop = fastingSchedule.isIntense && fastingState.isFasting &&
        viewModel.loggingForToday && !passedFastingStop

    Box(Modifier.fillMaxSize()) {
        GradientBackdrop(
            // Hidden from screen readers while the stop covers it, like it's hidden from sight.
            modifier = if (showFastingStop) Modifier.clearAndSetSemantics { } else Modifier,
            theme = BackdropTheme.TODAY
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                GlassTopBar(title = "Add food", onBack = onBack)
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(com.fitpal.app.ui.theme.CardGap)
                ) {
                    // The ways to log, in the user's order and sizes (Settings → Home & screens → Add food).
                    // "Your usuals" is a row of its own; two Small tiles share a row.
                    val tile: @Composable (com.fitpal.app.domain.model.ResolvedCard, Modifier) -> Unit = { card, m ->
                        val small = card.size == com.fitpal.app.domain.model.CardSize.S
                        val spec: Triple<ImageVector, String, String>? = when (card.key) {
                            "photo" -> Triple(Icons.Default.CameraAlt, "Take photo", "Snap your plate")
                            "gallery" -> Triple(Icons.Default.PhotoLibrary, "From gallery", "Pick a photo")
                            "describe" -> Triple(Icons.Default.ChatBubble, "Describe to AI", "Just type what you ate")
                            "barcode" -> Triple(Icons.Default.QrCodeScanner, "Scan barcode", "Packaged product")
                            "saved" -> Triple(Icons.Default.Bookmark, "Collection", "Your saved foods")
                            "search" -> Triple(Icons.Default.Search, "Search foods", "Find any food — online & imported")
                            "custom" -> Triple(Icons.Default.Edit, "Custom food", "Type in your own calories & macros")
                            "exercise" -> Triple(Icons.Default.FitnessCenter, "Exercise", "Calories burned")
                            "weight" -> Triple(Icons.Default.MonitorWeight, "Weight", "Log current weight")
                            else -> null
                        }
                        val action: () -> Unit = when (card.key) {
                            "photo" -> onTakePhoto
                            "gallery" -> { { pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } }
                            "describe" -> onDescribeToAI
                            "barcode" -> onScanBarcode
                            "saved" -> onSelectSaved
                            "search" -> onManualEntry
                            "custom" -> onCustomFood
                            "exercise" -> onLogExercise
                            "weight" -> onOpenWeighIn
                            else -> { {} }
                        }
                        if (spec != null) {
                            if (small) SquareTile(spec.first, spec.second, spec.third, action, m)
                            else WideTile(spec.first, spec.second, spec.third, modifier = m, onClick = action)
                        }
                    }
                    var labelShown = false
                    com.fitpal.app.domain.model.ScreenWidgets.rows(layout.filter { it.enabled }).forEach { row ->
                        val first = row.first()
                        if (first.key == "usuals") {
                            // One-tap re-log of foods eaten before (auto, from history) — the fastest daily path.
                            if (recentFoods.isNotEmpty()) {
                                SectionLabel("Your usuals — tap to log again")
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    recentFoods.forEach { item ->
                                        RecentChip(item = item, onClick = {
                                            fastingGuard.attempt(
                                                isForToday = viewModel.loggingForToday,
                                                intake = com.fitpal.app.domain.model.FastingIntake.of(listOf(item.isDrink to item.calories))
                                            ) { decision -> viewModel.quickLog(item, decision) }
                                        })
                                    }
                                }
                            }
                            return@forEach
                        }
                        if (!labelShown) {
                            // "Your new habit" (spec 21): one quiet line, only when it's about the meal you'd log now.
                            com.fitpal.app.ui.component.HabitMention(onlyForMeal = viewModel.mealTypeNow)
                            SectionLabel("Add something new"); labelShown = true
                        }
                        when {
                            row.size == 2 -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                row.forEach { tile(it, Modifier.weight(1f)) }
                            }
                            first.size == com.fitpal.app.domain.model.CardSize.S -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                tile(first, Modifier.weight(1f))
                                Spacer(Modifier.weight(1f))
                            }
                            else -> tile(first, Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showFastingStop,
            enter = fadeIn(),
            exit = fadeOut(tween(350)) + slideOutVertically(tween(350)) { it / 8 }
        ) {
            FastingTakeover(
                schedule = fastingSchedule,
                onLeave = onBack,
                onContinue = { passedFastingStop = true },
                onLogExercise = onLogExercise,
                onLogWeight = onOpenWeighIn
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = CreamMuted,
        modifier = Modifier.padding(top = 4.dp)
    )
}

/** A one-tap "log this again" chip for a recently eaten food. */
@Composable
private fun RecentChip(item: MealLogItemEntity, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .widthIn(min = 96.dp, max = 150.dp)
            .glass(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Text(
            text = item.name,
            style = MaterialTheme.typography.bodyMedium,
            color = Cream,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "${item.calories.toInt()} kcal · +",
            style = MaterialTheme.typography.labelMedium,
            color = CalorieColor,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun SquareTile(icon: ImageVector, label: String, description: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.height(140.dp).glass().clickable(onClick = onClick).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = label, tint = GoldLight, modifier = Modifier.size(34.dp))
        Spacer(Modifier.height(10.dp))
        Text(label, style = MaterialTheme.typography.titleSmall, color = Cream, textAlign = TextAlign.Center)
        Text(description, style = MaterialTheme.typography.labelSmall, color = CreamMuted, textAlign = TextAlign.Center)
    }
}

@Composable
private fun WideTile(
    icon: ImageVector,
    label: String,
    description: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    onClick: () -> Unit
) {
    Row(
        modifier = modifier.glass().clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = label, tint = GoldLight, modifier = Modifier.size(28.dp))
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleMedium, color = Cream, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(description, style = MaterialTheme.typography.bodySmall, color = CreamMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
