package com.fitpal.app.ui.screen.custom

import com.fitpal.app.ui.component.FloatingBottomBox
import com.fitpal.app.ui.component.LogBar
import com.fitpal.app.ui.component.MealDetailsSheet
import com.fitpal.app.ui.component.MealTimeLine
import com.fitpal.app.ui.component.MealTypePills
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitpal.app.ui.component.BackdropTheme
import com.fitpal.app.ui.component.DatePickerDialog
import com.fitpal.app.ui.component.GlassTopBar
import com.fitpal.app.ui.component.GradientBackdrop
import com.fitpal.app.ui.component.MealTypeSelector
import com.fitpal.app.ui.component.PhotoCaptureOverlay
import com.fitpal.app.ui.component.logDateLabel
import com.fitpal.app.ui.component.rememberFastingGuard
import com.fitpal.app.ui.theme.CreamFaint
import com.fitpal.app.ui.theme.CreamMuted
import com.fitpal.app.ui.theme.GoldLight
import com.fitpal.app.ui.theme.glass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Copy a picked image Uri into a cache file so [CustomFoodViewModel.readLabel] can decode it off a path. */
private fun copyLabelToCache(context: android.content.Context, uri: android.net.Uri): String? = runCatching {
    val dest = java.io.File(context.cacheDir, "label_${System.currentTimeMillis()}.jpg")
    (context.contentResolver.openInputStream(uri) ?: return null).use { input ->
        dest.outputStream().use { output -> input.copyTo(output) }
    }
    dest.absolutePath
}.getOrNull()

@Composable
fun CustomFoodScreen(
    onLogged: () -> Unit,
    onBack: () -> Unit,
    viewModel: CustomFoodViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val mealType by viewModel.mealType.collectAsStateWithLifecycle()
    val logDate by viewModel.logDate.collectAsStateWithLifecycle()
    val eatenAt by viewModel.eatenAt.collectAsStateWithLifecycle()
    val fastingGuard = rememberFastingGuard()
    var showDatePicker by remember { mutableStateOf(false) }
    var showLabelCamera by remember { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(false) }
    val tags by viewModel.tags.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val labelPickScope = rememberCoroutineScope()
    // Pick a photo of the nutrition label from the gallery, then read it exactly like a fresh snap.
    val pickLabel = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) labelPickScope.launch {
            val path = withContext(Dispatchers.IO) { copyLabelToCache(context, uri) }
            if (path != null) viewModel.readLabel(path)
            else Toast.makeText(context, "Couldn't open that image", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(state.saved) { if (state.saved) onLogged() }
    LaunchedEffect(state.labelError) {
        state.labelError?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            viewModel.clearLabelError()
        }
    }

    if (showDatePicker) {
        DatePickerDialog(
            initialDate = logDate,
            title = "Log to which day?",
            confirmLabel = "Log here",
            onConfirm = { date -> showDatePicker = false; viewModel.setLogDate(date) },
            onDismiss = { showDatePicker = false }
        )
    }

    if (showDetails) {
        MealDetailsSheet(
            logDate = logDate, onPickDay = { showDatePicker = true },
            eatenAt = eatenAt, onPickTime = viewModel::pickEatenTime,
            tags = tags, onToggleTag = viewModel::toggleTag,
            onDismiss = { showDetails = false }
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
    GradientBackdrop(theme = BackdropTheme.TODAY) {
        Column(modifier = Modifier.fillMaxSize()) {
            GlassTopBar(title = "Custom food", onBack = onBack)

            // The meal page's bottom: the pills and the Log bar float over the form (spec 23).
            FloatingBottomBox(Modifier.weight(1f).fillMaxWidth(), content = { fade, bottomPad ->
            Column(
                modifier = Modifier.fillMaxSize().then(fade).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = bottomPad),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MealTimeLine(logDate, eatenAt, tags, onClick = { showDetails = true })
                Text(
                    "Type in a food and its values for the amount you ate. Only a name and calories are required.",
                    style = MaterialTheme.typography.bodyMedium, color = CreamMuted
                )
                viewModel.barcode?.let { code ->
                    Text(
                        "Linked to barcode $code — once you log it, scanning this product again will find it automatically.",
                        style = MaterialTheme.typography.bodySmall, color = GoldLight
                    )
                }

                // Snap the product's nutrition label (or pick a photo of it from inside the camera)
                // and let the AI fill the values below.
                OutlinedButton(
                    onClick = { showLabelCamera = true },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.isReadingLabel
                ) {
                    Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (state.isReadingLabel) "Reading…" else "Snap label")
                }

                Column(
                    modifier = Modifier.fillMaxWidth().glass().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = state.name,
                        onValueChange = viewModel::onName,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Name") },
                        placeholder = { Text("e.g. Horalka") },
                        singleLine = true
                    )
                    // A drink is measured in ml and counts toward the day's water.
                    com.fitpal.app.ui.component.SegmentedPills(
                        labels = listOf("Food", "Drink"),
                        selectedIndex = if (state.isDrink) 1 else 0,
                        accent = GoldLight,
                        onSelect = { viewModel.setDrink(it == 1) }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NumberField(if (state.isDrink) "Amount (ml)" else "Amount (g)", state.amount, viewModel::onAmount, Modifier.weight(1f))
                        NumberField("Calories (kcal)", state.calories, viewModel::onCalories, Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NumberField("Protein (g)", state.protein, viewModel::onProtein, Modifier.weight(1f))
                        NumberField("Fat (g)", state.fat, viewModel::onFat, Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NumberField("Carbs (g)", state.carbs, viewModel::onCarbs, Modifier.weight(1f))
                        NumberField("Fiber (g)", state.fiber, viewModel::onFiber, Modifier.weight(1f))
                    }
                }
                Text(
                    "Amount defaults to one serving if left blank. The calories and macros you enter are logged exactly.",
                    style = MaterialTheme.typography.labelSmall, color = CreamFaint
                )
                TextButton(onClick = { viewModel.saveToGallery() }, enabled = state.canSave) {
                    Icon(
                        if (state.savedToGallery) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                        contentDescription = null,
                        tint = if (state.savedToGallery) GoldLight else LocalContentColor.current,
                        modifier = Modifier.padding(end = 4.dp)
                    )
                    Text(if (state.savedToGallery) "Saved to collection" else "Save to collection")
                }
            }
            }) {
                MealTypePills(mealType, viewModel::setMealType, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
                LogBar(
                    totalKcal = (state.calories.toFloatOrNull() ?: 0f).toInt(),
                    status = if (state.isSaving) "Saving…" else null,
                    actionLabel = "Log food",
                    actionEnabled = state.canSave && !state.isSaving,
                    onAction = {
                        fastingGuard.attempt(
                            isForToday = logDate == java.time.LocalDate.now(),
                            eatenAt = eatenAt.time,
                            intake = viewModel.fastingIntake()
                        ) { decision -> viewModel.log(decision) }
                    }
                )
            }
        }
    }

        if (showLabelCamera) {
            PhotoCaptureOverlay(
                tip = "Point at the product's nutrition facts label",
                onCaptured = { path -> showLabelCamera = false; viewModel.readLabel(path) },
                onClose = { showLabelCamera = false },
                onPickFromGallery = {
                    showLabelCamera = false
                    pickLabel.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
            )
        }
        if (state.isReadingLabel) {
            Box(
                modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = GoldLight)
                    Spacer(Modifier.height(12.dp))
                    Text("Reading the label…", color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier,
        label = { Text(label, style = MaterialTheme.typography.bodySmall, color = CreamMuted) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true
    )
}
