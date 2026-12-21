@file:OptIn(ExperimentalMaterial3Api::class)

package com.fitpal.app.ui.screen.collection

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.filled.Add
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SoupKitchen
import androidx.compose.material.icons.filled.Tune
import com.fitpal.app.ui.component.kit.FpAlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.rememberAsyncImagePainter
import com.fitpal.app.data.local.entity.GalleryCategoryEntity
import com.fitpal.app.data.local.entity.GalleryFoodEntity
import com.fitpal.app.data.local.entity.SavedWorkoutEntity
import com.fitpal.app.ui.component.BackdropTheme
import com.fitpal.app.ui.component.CategorizedFoodList
import com.fitpal.app.ui.component.GlassTopBar
import com.fitpal.app.ui.component.GradientBackdrop
import com.fitpal.app.ui.component.swipeNavigation
import com.fitpal.app.ui.screen.coach.cookedRecipes
import com.fitpal.app.ui.theme.Cream
import com.fitpal.app.ui.theme.CreamMuted
import com.fitpal.app.ui.theme.GoldLight
import com.fitpal.app.ui.theme.glass
import java.io.File

@Composable
fun CollectionScreen(
    onOpenFood: (Long) -> Unit = {},
    onOpenRecipe: (id: Long, cook: Boolean) -> Unit = { _, _ -> },
    onSwipeToAnalytics: () -> Unit = {},
    onSwipeToSettings: () -> Unit = {},
    /**
     * Quick log (opened from Add food → Collection, the user's request on 16 Dec): the same screen, with a back arrow, a
     * small day chip, a + on each food that logs it (fasting check) and goes Home, a hold on a food for the editing menu,
     * and a tap on a saved workout logs it. Off = the Collection tab as it always was.
     */
    logMode: Boolean = false,
    onBack: () -> Unit = {},
    onLogged: () -> Unit = {},
    viewModel: CollectionViewModel = hiltViewModel()
) {
    // Logging (day, meal type from Home's "+", one-tap log) lives in the gallery view model — only made in quick log.
    val logVm: com.fitpal.app.ui.screen.gallery.GalleryViewModel? = if (logMode) hiltViewModel() else null
    val logDate = logVm?.logDate?.collectAsStateWithLifecycle()?.value ?: java.time.LocalDate.now()
    val logged = logVm?.logged?.collectAsStateWithLifecycle()?.value ?: false
    LaunchedEffect(logged) { if (logged) onLogged() }
    val fastingGuard = com.fitpal.app.ui.component.rememberFastingGuard()
    var pickingDay by remember { mutableStateOf(false) }
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val topCategories by viewModel.topCategories.collectAsStateWithLifecycle()
    val selectedCategoryId by viewModel.selectedCategoryId.collectAsStateWithLifecycle()
    val view by viewModel.collectionView.collectAsStateWithLifecycle()
    val allCategories by viewModel.allCategories.collectAsStateWithLifecycle()
    val savedWorkouts by viewModel.savedWorkouts.collectAsStateWithLifecycle()
    val logConfirmation by viewModel.logConfirmation.collectAsStateWithLifecycle()

    var editingFood by remember { mutableStateOf<GalleryFoodEntity?>(null) }
    var nameText by remember { mutableStateOf("") }
    var notesText by remember { mutableStateOf("") }
    var assigningFood by remember { mutableStateOf<GalleryFoodEntity?>(null) }
    var showManageCategories by remember { mutableStateOf(false) }

    // Which category / subcategory sections are collapsed (default: expanded). Keyed by a string so
    // top categories ("cat_<id>"), subcategories ("sub_<id>") and "unsorted" never collide. The set
    // is persisted in settings, so folding a category shut survives an app restart.
    val collapsed by viewModel.collapsedSections.collectAsStateWithLifecycle()

    // Confirm a saved-workout log with a toast (item: clearer "it was logged" feedback).
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(logConfirmation) {
        logConfirmation?.let {
            android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show()
            viewModel.clearLogConfirmation()
        }
    }

    var thumbnailFoodId by remember { mutableStateOf<Long?>(null) }
    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null && thumbnailFoodId != null) viewModel.setThumbnail(thumbnailFoodId!!, uri)
        thumbnailFoodId = null
    }

    GradientBackdrop(theme = BackdropTheme.GARDEN) {
        Column(
            modifier = Modifier.fillMaxSize().then(
                if (logMode) Modifier else Modifier.swipeNavigation(onSwipeLeft = onSwipeToSettings, onSwipeRight = onSwipeToAnalytics)
            )
        ) {
            if (logMode) {
                GlassTopBar(title = "My collection", onBack = onBack, actions = {
                    // The day this logs to: a quiet chip (the user's pick), tap for another day.
                    com.fitpal.app.ui.component.SetupPill(
                        com.fitpal.app.ui.component.logDateLabel(logDate) + " ▾", selected = false
                    ) { pickingDay = true }
                })
            } else {
                GlassTopBar(title = "My collection")
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CollectionTab.entries.forEach { tab ->
                    FilterChip(
                        selected = selectedTab == tab,
                        onClick = { viewModel.selectTab(tab) },
                        label = { Text(tab.label) },
                        leadingIcon = {
                            Icon(
                                imageVector = when (tab) {
                                    CollectionTab.FOOD -> Icons.Default.Restaurant
                                    CollectionTab.EXERCISE -> Icons.Default.FitnessCenter
                                    CollectionTab.RECIPES -> Icons.Default.SoupKitchen
                                },
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    )
                }
            }

            when (selectedTab) {
                CollectionTab.RECIPES -> {
                    val recipesVm: com.fitpal.app.ui.screen.coach.MyRecipesViewModel = hiltViewModel()
                    val cooked by recipesVm.cooked.collectAsStateWithLifecycle()
                    var again by remember { mutableStateOf<com.fitpal.app.data.local.dao.CookedRecipe?>(null) }
                    val list = cooked
                    if (list != null && list.isEmpty()) EmptyState(
                        message = "No recipes cooked yet", hint = "Cook and log a recipe from Coach and it's kept here"
                    ) else LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 110.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (list != null) cookedRecipes(list, { onOpenRecipe(it, false) }, { onOpenRecipe(it, true) }) { again = it }
                    }
                    again?.let {
                        com.fitpal.app.ui.screen.coach.LogAgainSheet(it, logDate, recipesVm, onDismiss = { again = null }, onLogged = { if (logMode) onLogged() })
                    }
                }
                CollectionTab.FOOD -> {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = viewModel::onSearchQueryChanged,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        placeholder = {
                            Text(
                                if (selectedCategoryId == null) "Search foods..."
                                else "Search in this category..."
                            )
                        },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        singleLine = true
                    )

                    CategoryTabs(
                        categories = topCategories,
                        selectedId = selectedCategoryId,
                        onSelect = viewModel::selectCategory,
                        onManage = { showManageCategories = true }
                    )

                    // One place to build a food card, reused by every list path below.
                    val foodCard: @Composable (GalleryFoodEntity) -> Unit = if (logMode) { food ->
                        QuickLogFoodCard(
                            food = food,
                            onOpen = { onOpenFood(food.id) },
                            onLog = {
                                fastingGuard.attempt(
                                    isForToday = logDate == java.time.LocalDate.now(),
                                    intake = com.fitpal.app.domain.model.FastingIntake.of(listOf(food.isDrink to food.totalCalories))
                                ) { d -> logVm?.quickLog(food.id, d) }
                            },
                            onDelete = { viewModel.deleteFood(food) },
                            onEdit = { editingFood = food; nameText = food.name; notesText = food.notes },
                            onAddThumbnail = { thumbnailFoodId = food.id; imagePicker.launch("image/*") },
                            onAssign = { assigningFood = food }
                        )
                    } else { food ->
                        CollectionFoodCard(
                            food = food,
                            onOpen = { onOpenFood(food.id) },
                            onDelete = { viewModel.deleteFood(food) },
                            onEdit = { editingFood = food; nameText = food.name; notesText = food.notes },
                            onAddThumbnail = { thumbnailFoodId = food.id; imagePicker.launch("image/*") },
                            onAssign = { assigningFood = food }
                        )
                    }

                    val isEmpty = if (selectedCategoryId == null) view.groups.isEmpty()
                        else view.directFoods.isEmpty() && view.sections.all { it.foods.isEmpty() }
                    if (isEmpty) {
                        EmptyState(
                            message = when {
                                searchQuery.isNotBlank() -> "No foods matching \"$searchQuery\""
                                selectedCategoryId != null -> "Nothing filed here yet"
                                else -> "Your food collection is empty"
                            },
                            hint = when {
                                searchQuery.isNotBlank() -> null
                                selectedCategoryId != null -> "Tap the label icon on a food to file it here"
                                else -> "Save foods after scanning to build it up"
                            }
                        )
                    } else {
                        CategorizedFoodList(
                            view = view,
                            collapsed = collapsed,
                            onToggleCollapsed = viewModel::toggleCollapsed,
                            foodCard = foodCard
                        )
                    }
                }
                CollectionTab.EXERCISE -> {
                    if (savedWorkouts.isEmpty()) {
                        EmptyState(
                            message = "No saved workouts yet",
                            hint = "Open a logged workout and tap the bookmark to save it here"
                        )
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 110.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(savedWorkouts, key = { it.id }) { workout ->
                                SavedWorkoutCard(
                                    workout = workout,
                                    onLog = { viewModel.quickLogWorkout(workout); if (logMode) onLogged() },
                                    onDelete = { viewModel.deleteWorkout(workout) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (pickingDay && logVm != null) {
        com.fitpal.app.ui.component.DatePickerDialog(
            initialDate = logDate,
            title = "Log to which day?",
            confirmLabel = "Log here",
            onConfirm = { date -> pickingDay = false; logVm.setLogDate(date) },
            onDismiss = { pickingDay = false }
        )
    }

    if (editingFood != null) {
        FpAlertDialog(
            onDismissRequest = { editingFood = null },
            title = { Text("Edit food") },
            text = {
                Column {
                    OutlinedTextField(
                        value = nameText,
                        onValueChange = { nameText = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Name") },
                        singleLine = true
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = notesText,
                        onValueChange = { notesText = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Notes") },
                        placeholder = { Text("Add your notes...") },
                        minLines = 3,
                        maxLines = 6
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        editingFood?.let { food ->
                            if (nameText.isNotBlank() && nameText.trim() != food.name) viewModel.renameFood(food.id, nameText)
                            viewModel.updateNotes(food.id, notesText)
                        }
                        editingFood = null
                    },
                    enabled = nameText.isNotBlank()
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editingFood = null }) { Text("Cancel") } }
        )
    }

    assigningFood?.let { food ->
        AssignCategoryDialog(
            food = food,
            categories = allCategories,
            onAssign = { categoryId -> viewModel.assignFoodToCategory(food.id, categoryId); assigningFood = null },
            onManage = { assigningFood = null; showManageCategories = true },
            onDismiss = { assigningFood = null }
        )
    }

    if (showManageCategories) {
        ManageCategoriesDialog(
            categories = allCategories,
            onAdd = { name, parentId -> viewModel.addCategory(name, parentId) },
            onRename = { category, newName -> viewModel.renameCategory(category, newName) },
            onDelete = { id -> viewModel.deleteCategory(id) },
            onDismiss = { showManageCategories = false }
        )
    }
}

/** "All" + each top-level category as selectable chips, with a trailing manage button. */
@Composable
private fun CategoryTabs(
    categories: List<GalleryCategoryEntity>,
    selectedId: Long?,
    onSelect: (Long?) -> Unit,
    onManage: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FilterChip(selected = selectedId == null, onClick = { onSelect(null) }, label = { Text("All") })
        categories.forEach { cat ->
            FilterChip(
                selected = selectedId == cat.id,
                onClick = { onSelect(cat.id) },
                label = { Text(cat.name) }
            )
        }
        AssistChip(
            onClick = onManage,
            label = { Text(if (categories.isEmpty()) "New category" else "Edit") },
            leadingIcon = { Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp)) }
        )
    }
}

/** Bold, collapsible header for a top-level category group in the "All" view. */
@Composable
private fun CollectionFoodCard(
    food: GalleryFoodEntity,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    onEdit: () -> Unit,
    onAddThumbnail: () -> Unit,
    onAssign: () -> Unit
) {
    Box(modifier = Modifier.fillMaxWidth().glass().clickable(onClick = onOpen)) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            val thumb = when {
                food.thumbnailPath.isNotEmpty() && File(food.thumbnailPath).exists() -> food.thumbnailPath
                food.photoPath != null -> food.photoPath
                else -> null
            }
            if (thumb != null) {
                Image(
                    painter = rememberAsyncImagePainter(thumb),
                    contentDescription = food.name,
                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)),
                    contentScale = ContentScale.Crop
                )
                Spacer(Modifier.width(12.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(food.name, style = MaterialTheme.typography.titleSmall, color = Cream, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${food.totalCalories.toInt()} kcal • ${food.defaultPortionGrams.toInt()} ${if (food.isDrink) "ml" else "g"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = CreamMuted
                )
                if (food.notes.isNotEmpty()) {
                    Text(food.notes, style = MaterialTheme.typography.bodySmall, color = GoldLight, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            IconButton(onClick = onAssign, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.Label, contentDescription = "File in a category", modifier = Modifier.size(18.dp), tint = CreamMuted)
            }
            IconButton(onClick = onAddThumbnail, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.AddAPhoto, contentDescription = "Add photo", modifier = Modifier.size(18.dp), tint = CreamMuted)
            }
            IconButton(onClick = onEdit, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.Edit, contentDescription = "Rename & edit notes", modifier = Modifier.size(18.dp), tint = CreamMuted)
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete", modifier = Modifier.size(18.dp), tint = CreamMuted)
            }
        }
    }
}

/**
 * A food in quick log: the same look as the Collection tab's card, but only a gold + on the right (logs it). Tap opens
 * the food to adjust the portion; hold opens the editing menu (file, photo, rename & notes, delete).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun QuickLogFoodCard(
    food: GalleryFoodEntity,
    onOpen: () -> Unit,
    onLog: () -> Unit,
    onDelete: () -> Unit,
    onEdit: () -> Unit,
    onAddThumbnail: () -> Unit,
    onAssign: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    Box(
        modifier = Modifier.fillMaxWidth().glass().combinedClickable(
            onClick = onOpen,
            onLongClick = { haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); menu = true },
            onLongClickLabel = "Edit ${food.name}"
        )
    ) {
        Row(modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val thumb = when {
                food.thumbnailPath.isNotEmpty() && File(food.thumbnailPath).exists() -> food.thumbnailPath
                food.photoPath != null -> food.photoPath
                else -> null
            }
            if (thumb != null) {
                Image(
                    painter = rememberAsyncImagePainter(thumb),
                    contentDescription = food.name,
                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)),
                    contentScale = ContentScale.Crop
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(food.name, style = MaterialTheme.typography.titleSmall, color = Cream, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${food.totalCalories.toInt()} kcal • ${food.defaultPortionGrams.toInt()} ${if (food.isDrink) "ml" else "g"}",
                    style = MaterialTheme.typography.bodySmall, color = CreamMuted
                )
                if (food.notes.isNotEmpty()) {
                    Text(food.notes, style = MaterialTheme.typography.bodySmall, color = GoldLight, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(onClick = onLog) {
                Icon(androidx.compose.material.icons.Icons.Default.Add, contentDescription = "Log ${food.name}", tint = GoldLight)
            }
        }
        androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            listOf(
                Triple("File in a category", Icons.Default.Label, onAssign),
                Triple("Add photo", Icons.Default.AddAPhoto, onAddThumbnail),
                Triple("Rename & notes", Icons.Default.Edit, onEdit),
                Triple("Delete", Icons.Default.DeleteOutline, onDelete)
            ).forEach { (label, icon, action) ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(label) },
                    leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = { menu = false; action() }
                )
            }
        }
    }
}

/** Pick which category/subcategory a food is filed under. */
@Composable
private fun AssignCategoryDialog(
    food: GalleryFoodEntity,
    categories: List<GalleryCategoryEntity>,
    onAssign: (Long?) -> Unit,
    onManage: () -> Unit,
    onDismiss: () -> Unit
) {
    val tops = categories.filter { it.parentId == null }
    FpAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("File \"${food.name}\"") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()).heightIn(max = 380.dp)) {
                CategoryChoiceRow("Unsorted", selected = food.categoryId == null) { onAssign(null) }
                if (tops.isEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("No categories yet — create one first.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                tops.forEach { top ->
                    CategoryChoiceRow(top.name, selected = food.categoryId == top.id, bold = true) { onAssign(top.id) }
                    categories.filter { it.parentId == top.id }.forEach { sub ->
                        CategoryChoiceRow("    ${sub.name}", selected = food.categoryId == sub.id) { onAssign(sub.id) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onManage) {
                Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Manage")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
private fun CategoryChoiceRow(label: String, selected: Boolean, bold: Boolean = false, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        if (selected) Icon(Icons.Default.Label, contentDescription = "Filed here", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
    }
}

/** Create / rename / delete categories and subcategories. */
@Composable
private fun ManageCategoriesDialog(
    categories: List<GalleryCategoryEntity>,
    onAdd: (name: String, parentId: Long?) -> Unit,
    onRename: (GalleryCategoryEntity, String) -> Unit,
    onDelete: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val tops = categories.filter { it.parentId == null }
    var newTop by remember { mutableStateOf("") }
    var addSubFor by remember { mutableStateOf<Long?>(null) }
    var newSub by remember { mutableStateOf("") }

    FpAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Manage categories") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()).heightIn(max = 440.dp)) {
                tops.forEach { top ->
                    CategoryEditRow(category = top, bold = true, onRename = onRename, onDelete = onDelete, onAddSub = { addSubFor = if (addSubFor == top.id) null else top.id })
                    categories.filter { it.parentId == top.id }.forEach { sub ->
                        Row(modifier = Modifier.padding(start = 16.dp)) {
                            CategoryEditRow(category = sub, bold = false, onRename = onRename, onDelete = onDelete, onAddSub = null)
                        }
                    }
                    if (addSubFor == top.id) {
                        Row(modifier = Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = newSub,
                                onValueChange = { newSub = it },
                                label = { Text("New subcategory") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { if (newSub.isNotBlank()) { onAdd(newSub, top.id); newSub = ""; addSubFor = null } }) { Text("Add") }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newTop,
                        onValueChange = { newTop = it },
                        label = { Text("New category") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { if (newTop.isNotBlank()) { onAdd(newTop, null); newTop = "" } }) { Text("Add") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}

@Composable
private fun CategoryEditRow(
    category: GalleryCategoryEntity,
    bold: Boolean,
    onRename: (GalleryCategoryEntity, String) -> Unit,
    onDelete: (Long) -> Unit,
    onAddSub: (() -> Unit)?
) {
    var name by remember(category.id) { mutableStateOf(category.name) }
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it; if (it.isNotBlank()) onRename(category, it) },
            singleLine = true,
            textStyle = if (bold) MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold) else MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        if (onAddSub != null) {
            IconButton(onClick = onAddSub) {
                Icon(Icons.Default.CreateNewFolder, contentDescription = "Add subcategory", tint = MaterialTheme.colorScheme.primary)
            }
        }
        IconButton(onClick = { onDelete(category.id) }) {
            Icon(Icons.Default.DeleteOutline, contentDescription = "Delete ${category.name}", tint = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun SavedWorkoutCard(
    workout: SavedWorkoutEntity,
    onLog: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().glass().clickable(onClick = onLog).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.FitnessCenter, contentDescription = null, tint = GoldLight, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(workout.name.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleMedium, color = Cream)
            Text(
                "${workout.minutes} min · MET ${"%.1f".format(workout.met)} · tap to log today",
                style = MaterialTheme.typography.bodySmall, color = CreamMuted
            )
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Default.DeleteOutline, contentDescription = "Remove ${workout.name}", tint = CreamMuted)
        }
    }
}

@Composable
private fun EmptyState(message: String, hint: String?) {
    Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(message, style = MaterialTheme.typography.bodyLarge, color = CreamMuted)
            if (hint != null) {
                Spacer(Modifier.height(8.dp))
                Text(hint, style = MaterialTheme.typography.bodyMedium, color = CreamMuted.copy(alpha = 0.7f))
            }
        }
    }
}
