package com.fitpal.app.ui.screen.coach

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.fitpal.app.data.local.entity.MenuScanEntity
import com.fitpal.app.ml.MenuScanJobManager
import com.fitpal.app.ml.MenuScanRepository
import com.fitpal.app.ml.MenuStatus
import com.fitpal.app.ui.component.AnalysingStrip
import com.fitpal.app.ui.component.GlassButton
import com.fitpal.app.ui.component.GoldButton
import com.fitpal.app.ui.component.InlineMessageCard
import com.fitpal.app.ui.component.SetupPill
import com.fitpal.app.ui.component.TrackerSheet
import com.fitpal.app.ui.component.kit.aiGlow
import com.fitpal.app.ui.theme.Cream
import com.fitpal.app.ui.theme.CreamFaint
import com.fitpal.app.ui.theme.CreamMuted
import com.fitpal.app.ui.theme.GoldLight
import com.fitpal.app.ui.theme.filmColor
import com.fitpal.app.ui.theme.glass
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject

@HiltViewModel
class AskCoachViewModel @Inject constructor(
    private val jobs: MenuScanJobManager,
    private val menus: MenuScanRepository
) : ViewModel() {
    val job = jobs.state
    val recent: StateFlow<List<MenuScanEntity>> = menus.all().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    suspend fun start(pages: List<Uri>, pdf: Uri?, fancy: String): Boolean = jobs.start(pages, pdf, fancy)
    fun retryOnline() = jobs.chooseRetryOnline()
    fun useOnDevice() = jobs.chooseUseLocal()
    fun cancel() = jobs.cancel()
    fun clear() = jobs.clear()
    fun delete(scan: MenuScanEntity) { viewModelScope.launch { menus.delete(scan.id) } }
    fun restore(scan: MenuScanEntity) { viewModelScope.launch { menus.restore(scan) } }
}

/**
 * "Ask your coach" (spec 20 §4) — the new first section of the Coach tab, and its first tool, "What should I order?":
 * snap the menu, pick photos, or a PDF; an optional "anything you fancy?"; then the job runs in the background and the
 * picks open when they're ready. More tools will join this section later (the user's plan), so the tile is one of
 * possibly several.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AskYourCoachSection(
    onOpenMenu: (Long) -> Unit,
    onUndoSnackbar: suspend (String) -> Boolean,
    /** "What should I cook?" under the menu tile. */
    cook: @Composable () -> Unit = {},
    viewModel: AskCoachViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val job by viewModel.job.collectAsStateWithLifecycle()
    val recent by viewModel.recent.collectAsStateWithLifecycle()
    val pages = remember { mutableStateListOf<Uri>() }
    var pdf by remember { mutableStateOf<Uri?>(null) }
    var sending by remember { mutableStateOf(false) }
    var showRecent by remember { mutableStateOf(false) }
    var pendingCamera by remember { mutableStateOf<Uri?>(null) }
    var startError by remember { mutableStateOf<String?>(null) }

    // A finished job opens its picks once, then clears.
    LaunchedEffect(job?.status) {
        val s = job?.status
        if (s is MenuStatus.Done) { viewModel.clear(); onOpenMenu(s.scanId) }
    }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = pendingCamera
        if (ok && uri != null && pages.size < MenuScanJobManager.MAX_PAGES) { pdf = null; pages += uri; sending = true }
        pendingCamera = null
    }
    fun snap() {
        val dir = File(context.cacheDir, "menu_camera").apply { mkdirs() }
        val file = File(dir, "page_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        pendingCamera = uri
        camera.launch(uri)
    }
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MenuScanJobManager.MAX_PAGES)) { uris ->
        if (uris.isNotEmpty()) {
            pdf = null
            pages += uris.take(MenuScanJobManager.MAX_PAGES - pages.size)
            sending = true
        }
    }
    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { pages.clear(); pdf = uri; sending = true }
    }

    Column(Modifier.fillMaxWidth().glass().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text("Ask your coach", style = MaterialTheme.typography.titleMedium, color = Cream)
        Spacer(Modifier.height(10.dp))
        AskTile(
            icon = Icons.AutoMirrored.Filled.MenuBook, title = "What should I order?",
            subtitle = "Show me the menu and I'll pick three, for today and for you."
        ) {
            val busy = job?.status is MenuStatus.Running || job?.status is MenuStatus.OnlineFailed
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SetupPill("Snap the menu", selected = false, modifier = Modifier.aiGlow(!busy)) { if (!busy) { pages.clear(); pdf = null; snap() } }
                SetupPill("Photos", selected = false) { if (!busy) { pages.clear(); pdf = null; photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } }
                SetupPill("PDF", selected = false) { if (!busy) pdfPicker.launch(arrayOf("application/pdf")) }
            }
        }
        when (val s = job?.status) {
            is MenuStatus.Running -> { Spacer(Modifier.height(10.dp)); AnalysingStrip(message = s.message, source = s.source) }
            is MenuStatus.OnlineFailed -> {
                Spacer(Modifier.height(10.dp))
                InlineMessageCard(
                    title = "Online AI isn't available",
                    reason = if (s.canUseOnDevice) s.reason else "${s.reason}. A PDF can only be read online.",
                    primary = "Try online again" to { viewModel.retryOnline() },
                    secondary = if (s.canUseOnDevice) "Use on-device" to { viewModel.useOnDevice() } else null,
                    tertiary = "Cancel" to { viewModel.cancel() }
                )
            }
            is MenuStatus.Failed -> {
                Spacer(Modifier.height(10.dp))
                InlineMessageCard(title = "Couldn't read the menu", reason = s.message, primary = null, tertiary = "Dismiss" to { viewModel.clear() })
            }
            else -> Unit
        }
        startError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = com.fitpal.app.ui.theme.MacroOver, modifier = Modifier.padding(top = 8.dp)) }
        if (recent.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            HorizontalDivider(color = filmColor(0.08f))
            Row(Modifier.fillMaxWidth().clickable { showRecent = true }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Recent menus", style = MaterialTheme.typography.bodyLarge, color = Cream)
                    Text(recent.take(2).joinToString(" · ") { menuTitle(it) }, style = MaterialTheme.typography.bodySmall, color = CreamMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(Icons.Default.ChevronRight, contentDescription = null, tint = CreamFaint)
            }
        }
        Spacer(Modifier.height(10.dp))
        cook()
        Spacer(Modifier.height(4.dp))
    }

    if (sending) {
        MenuSendSheet(
            pages = pages, pdf = pdf,
            onAddPhoto = { if (pages.size < MenuScanJobManager.MAX_PAGES) snap() },
            onAddFromPhotos = { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onRemove = { pages.remove(it) },
            onSend = { fancy ->
                scope.launch {
                    val ok = viewModel.start(pages.toList(), pdf, fancy)
                    startError = if (ok) null else "Couldn't open those pages. Try again."
                    pages.clear(); pdf = null; sending = false
                }
            },
            onDismiss = { pages.clear(); pdf = null; sending = false }
        )
    }
    if (showRecent) {
        TrackerSheet(title = "Recent menus", onDismiss = { showRecent = false }) {
            if (recent.isEmpty()) Text("None yet.", style = MaterialTheme.typography.bodySmall, color = CreamFaint)
            recent.forEach { scan ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { showRecent = false; onOpenMenu(scan.id) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(menuTitle(scan), style = MaterialTheme.typography.bodyLarge, color = Cream, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(menuDate(scan.createdAt), style = MaterialTheme.typography.bodySmall, color = CreamMuted)
                    }
                    Icon(
                        Icons.Default.Close, contentDescription = "Remove ${menuTitle(scan)}", tint = CreamMuted,
                        modifier = Modifier.size(40.dp).clip(CircleShape).clickable {
                            viewModel.delete(scan)
                            scope.launch { if (onUndoSnackbar("${menuTitle(scan)} removed")) viewModel.restore(scan) }
                        }.padding(11.dp)
                    )
                }
            }
        }
    }
}

/** One tool's tile: gold-tinted, so it reads as the thing to tap in the moment. */
@Composable
internal fun AskTile(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, actions: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(GoldLight.copy(alpha = 0.08f))
            .border(1.dp, GoldLight.copy(alpha = 0.28f), RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = GoldLight, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, color = Cream)
        }
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = CreamMuted)
        actions()
    }
}

/** The pages about to be sent (thumbnails, × each, add another), an optional "anything you fancy?", and Read the menu. */
@Composable
private fun MenuSendSheet(
    pages: List<Uri>,
    pdf: Uri?,
    onAddPhoto: () -> Unit,
    onAddFromPhotos: () -> Unit,
    onRemove: (Uri) -> Unit,
    onSend: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var fancy by remember { mutableStateOf("") }
    TrackerSheet(title = "What should I order?", onDismiss = onDismiss) {
        if (pdf != null) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.glass().padding(12.dp).fillMaxWidth()) {
                Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = GoldLight)
                Spacer(Modifier.width(10.dp))
                val context = LocalContext.current
                val name = remember(pdf) { pdfName(context, pdf) }
                Text(name, style = MaterialTheme.typography.bodyMedium, color = Cream, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pages.forEach { uri ->
                    Box {
                        AsyncImage(
                            model = uri, contentDescription = "Menu page", contentScale = ContentScale.Crop,
                            modifier = Modifier.size(width = 72.dp, height = 96.dp).clip(RoundedCornerShape(10.dp)).background(filmColor(0.08f))
                        )
                        Icon(
                            Icons.Default.Close, contentDescription = "Remove this page", tint = Cream,
                            modifier = Modifier.align(Alignment.TopEnd).padding(2.dp).size(22.dp).clip(CircleShape)
                                .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.55f)).clickable { onRemove(uri) }.padding(3.dp)
                        )
                    }
                }
                if (pages.size < MenuScanJobManager.MAX_PAGES) {
                    Column(
                        Modifier.size(width = 72.dp, height = 96.dp).clip(RoundedCornerShape(10.dp))
                            .border(1.dp, GoldLight.copy(alpha = 0.45f), RoundedCornerShape(10.dp)).clickable(onClick = onAddPhoto),
                        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("+", style = MaterialTheme.typography.titleLarge, color = GoldLight)
                        Text("Page", style = MaterialTheme.typography.labelSmall, color = GoldLight)
                    }
                }
            }
            if (pages.size < MenuScanJobManager.MAX_PAGES) {
                Text(
                    "Add from photos", style = MaterialTheme.typography.labelLarge, color = GoldLight,
                    modifier = Modifier.clip(CircleShape).clickable(onClick = onAddFromPhotos).padding(vertical = 4.dp)
                )
            }
        }
        OutlinedTextField(
            value = fancy, onValueChange = { fancy = it.take(120) },
            label = { Text("Anything you fancy? (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassButton("Cancel", onClick = onDismiss, modifier = Modifier.weight(1f))
            GoldButton(
                "Read the menu", onClick = { onSend(fancy) }, enabled = pdf != null || pages.isNotEmpty(),
                modifier = Modifier.weight(1f).aiGlow(pdf != null || pages.isNotEmpty())
            )
        }
    }
}

internal fun menuTitle(scan: MenuScanEntity): String = scan.restaurant.ifBlank { "Menu from ${menuDate(scan.createdAt)}" }

internal fun menuDate(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate().format(DateTimeFormatter.ofPattern("d MMM"))

/** A picked document's real name ("Menu-Nonna.pdf"), not its content-URI id; "Menu PDF" when Android won't say. */
private fun pdfName(context: android.content.Context, uri: Uri): String = runCatching {
    context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } else null
    }
}.getOrNull() ?: "Menu PDF"
