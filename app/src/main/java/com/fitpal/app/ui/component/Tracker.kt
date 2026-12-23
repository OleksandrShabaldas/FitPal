package com.fitpal.app.ui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import com.fitpal.app.ui.component.kit.liquidPress
import com.fitpal.app.ui.component.kit.liquidWindowBlur
import com.fitpal.app.ui.theme.LookState
import com.fitpal.app.ui.theme.LookStyle
import com.fitpal.app.ui.theme.glassOverlay
import com.fitpal.app.domain.GoalKind
import com.fitpal.app.domain.StatusKind
import com.fitpal.app.domain.TrackerStatus
import com.fitpal.app.ui.theme.CardGap
import com.fitpal.app.ui.theme.Cream
import com.fitpal.app.ui.theme.CreamFaint
import com.fitpal.app.ui.theme.CreamMuted
import com.fitpal.app.ui.theme.Gold
import com.fitpal.app.ui.theme.GoldLight
import com.fitpal.app.ui.theme.MacroOver
import com.fitpal.app.ui.theme.OnGold
import com.fitpal.app.ui.theme.OverlaySurface
import com.fitpal.app.ui.theme.ScoreFair
import com.fitpal.app.ui.theme.accentGlass
import com.fitpal.app.ui.theme.glass
import com.fitpal.app.ui.theme.glassSoft

/*
 * The tracker template (docs/redesign/01-tracker-template.md): every tracker page — water first —
 * is the same blocks in the same order, so learning one teaches them all.
 *
 *   top bar (back · title · info · settings)
 *   hero (a visual + the number now + one status pill)
 *   quick actions
 *   one chart that switches Today ⇄ Week
 *   extra sections, then today's entries
 */

/**
 * A tracker page's frame: backdrop, top bar with the (i) and the gear, and a scrolling column for the
 * blocks. [snackbarHost] shows undo messages above the content.
 */
@Composable
fun TrackerScaffold(
    title: String,
    onBack: () -> Unit,
    infoTitle: String,
    infoText: String,
    onOpenSettings: (() -> Unit)?,
    snackbarHost: SnackbarHostState? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    var showInfo by remember { mutableStateOf(false) }
    GradientBackdrop(theme = BackdropTheme.TODAY) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                GlassTopBar(title = title, onBack = onBack) {
                    TopBarIcon(Icons.Outlined.Info, "How $title works") { showInfo = true }
                    if (onOpenSettings != null) {
                        Spacer(Modifier.width(8.dp))
                        TopBarIcon(Icons.Outlined.Settings, "$title settings", onOpenSettings)
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(CardGap),
                    content = content
                )
            }
            if (snackbarHost != null) {
                SnackbarHost(
                    hostState = snackbarHost,
                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp)
                ) { data ->
                    Snackbar(
                        snackbarData = data,
                        containerColor = OverlaySurface,
                        contentColor = Cream,
                        actionColor = GoldLight,
                        shape = RoundedCornerShape(16.dp)
                    )
                }
            }
        }
    }
    if (showInfo) InfoSheet(title = infoTitle, text = infoText, onDismiss = { showInfo = false })
}

@Composable
private fun TopBarIcon(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(40.dp).glass(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = description, tint = CreamMuted, modifier = Modifier.size(20.dp))
    }
}

/**
 * The top of a tracker page: a visual (usually a ring) on the left, the numbers and the status on the
 * right — straight on the background, without a card of its own (docs/redesign/12, #11), so the
 * page's cards start below it.
 */
@Composable
fun TrackerHero(
    visual: @Composable (() -> Unit)?,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (visual != null) {
            visual()
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

/**
 * The hero ring of a tracker page: one [color] arc for [fraction] of the goal over a faint track,
 * the number ([value]) and a small line ([caption]) in the middle. A small gold dot marks the end
 * once the goal is reached ([reached]) — a reached goal is something to celebrate, not an alarm.
 */
@Composable
fun TrackerRing(
    fraction: Float?,
    color: Color,
    value: String,
    caption: String,
    modifier: Modifier = Modifier,
    reached: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val animated by androidx.compose.animation.core.animateFloatAsState(
        (fraction ?: 0f).coerceIn(0f, 1f), androidx.compose.animation.core.tween(650), label = "trackerRing"
    )
    val track = com.fitpal.app.ui.theme.filmColor(0.10f)
    Box(
        modifier = modifier.size(112.dp).clip(CircleShape).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize().padding(6.dp)) {
            val stroke = 9.dp.toPx()
            val arcSize = Size(size.width - stroke, size.height - stroke)
            val topLeft = Offset(stroke / 2f, stroke / 2f)
            drawArc(track, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
            if (fraction != null && animated > 0f) {
                drawArc(color, -90f, 360f * animated, false, topLeft, arcSize, style = Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round))
            }
            if (reached) {
                // A gold dot at the top of a full ring.
                drawCircle(GoldLight, stroke * 0.42f, Offset(size.width / 2f, stroke / 2f))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                value,
                style = androidx.compose.ui.text.TextStyle(
                    fontFamily = com.fitpal.app.ui.theme.NumberFamily, fontWeight = FontWeight.ExtraBold,
                    fontSize = androidx.compose.ui.unit.TextUnit(22f, androidx.compose.ui.unit.TextUnitType.Sp),
                    fontFeatureSettings = "tnum"
                ),
                color = Cream, maxLines = 1
            )
            Text(caption, style = MaterialTheme.typography.labelSmall, color = CreamMuted, maxLines = 1)
        }
    }
}

/** One short sentence with a state colour — the tracker's verdict on right now. */
@Composable
fun StatusPill(status: TrackerStatus, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(50)
    val surface = when (status.kind) {
        StatusKind.OK -> Modifier.accentGlass(ScoreFair, shape)
        StatusKind.CLOSE -> Modifier.accentGlass(Gold, shape)
        StatusKind.OVER -> Modifier.accentGlass(MacroOver, shape)
        StatusKind.NEUTRAL -> Modifier.glassSoft(shape)
    }
    Text(
        status.text,
        style = MaterialTheme.typography.labelLarge,
        color = Cream,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.then(surface).padding(horizontal = 12.dp, vertical = 6.dp)
    )
}

/**
 * The tracker's one chart, switching between [today] and [week] (the view is the caller's to persist).
 * Both views get the same height, so switching doesn't move the page. [takeaway] is the line under it.
 */
@Composable
fun TrackerChart(
    todayTitle: String,
    weekTitle: String,
    view: Int,
    onView: (Int) -> Unit,
    accent: Color,
    takeaway: String?,
    today: @Composable BoxScope.() -> Unit,
    week: @Composable BoxScope.() -> Unit
) {
    Column(Modifier.fillMaxWidth().glass().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (view == 0) todayTitle else weekTitle,
                style = MaterialTheme.typography.titleMedium, color = Cream,
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            SegmentedPills(
                labels = listOf("Today", "Week"),
                selectedIndex = view,
                accent = accent,
                onSelect = onView,
                modifier = Modifier.width(150.dp)
            )
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(150.dp)) { if (view == 0) today() else week() }
        if (!takeaway.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(takeaway, style = MaterialTheme.typography.bodySmall, color = CreamMuted)
        }
    }
}

/**
 * Seven bars, Monday to Sunday, against a dashed [goal] line. For a [GoalKind.REACH] goal a bar short
 * of it is drawn faint; for a [GoalKind.LIMIT] a bar past it turns red. [todayIndex] is outlined while
 * the day is still going. Tapping a bar calls [onDay] with its index.
 */
@Composable
fun WeekBars(
    values: List<Float?>,
    goal: Float?,
    goalKind: GoalKind,
    color: Color,
    todayIndex: Int?,
    goalLabel: String?,
    modifier: Modifier = Modifier,
    onDay: ((Int) -> Unit)? = null
) {
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = CreamFaint)
    val todayStyle = MaterialTheme.typography.labelSmall.copy(color = Cream, fontWeight = FontWeight.Bold)
    val goalStyle = MaterialTheme.typography.labelSmall.copy(color = CreamMuted)
    val days = listOf("M", "T", "W", "T", "F", "S", "S")
    val track = com.fitpal.app.ui.theme.filmColor(0.08f)
    Canvas(
        modifier = modifier.fillMaxSize().then(
            if (onDay == null) Modifier
            else Modifier.pointerInput(values) {
                detectTapGestures { p -> onDay((p.x / (size.width / 7f)).toInt().coerceIn(0, 6)) }
            }
        )
    ) {
        val labelH = 16.dp.toPx()
        val top = 14.dp.toPx()
        val plotH = size.height - labelH - top
        val slot = size.width / 7f
        val barW = slot * 0.56f
        val max = (listOfNotNull(goal) + values.filterNotNull()).maxOrNull()?.takeIf { it > 0f }?.times(1.12f) ?: 1f
        fun yOf(v: Float) = top + plotH - (v / max).coerceIn(0f, 1f) * plotH
        val radius = CornerRadius(4.dp.toPx())
        for (i in 0 until 7) {
            val x = slot * i + (slot - barW) / 2f
            val v = values.getOrNull(i)
            // A faint track behind every bar, so empty days still read as days.
            drawRoundRect(track, Offset(x, top), Size(barW, plotH), radius)
            if (v != null && v > 0f) {
                val y = yOf(v)
                val reached = goal == null || v >= goal
                val barColor = when (goalKind) {
                    GoalKind.REACH -> if (reached) color else color.copy(alpha = 0.5f)
                    GoalKind.LIMIT -> if (goal != null && v > goal) MacroOver else color
                }
                if (i == todayIndex) {
                    drawRoundRect(barColor.copy(alpha = 0.35f), Offset(x, y), Size(barW, top + plotH - y), radius)
                    drawRoundRect(
                        barColor, Offset(x, y), Size(barW, top + plotH - y), radius,
                        style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))
                    )
                } else {
                    drawRoundRect(barColor, Offset(x, y), Size(barW, top + plotH - y), radius)
                }
            }
            val lbl = measurer.measure(days[i], if (i == todayIndex) todayStyle else labelStyle)
            drawText(lbl, topLeft = Offset(slot * i + (slot - lbl.size.width) / 2f, size.height - lbl.size.height))
        }
        if (goal != null && goal > 0f) {
            val gy = yOf(goal)
            drawLine(
                Cream.copy(alpha = 0.5f), Offset(0f, gy), Offset(size.width, gy), 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
            )
            goalLabel?.let {
                val g = measurer.measure(it, goalStyle)
                drawText(g, topLeft = Offset(size.width - g.size.width, (gy - g.size.height - 1.dp.toPx()).coerceAtLeast(0f)))
            }
        }
    }
}

/**
 * The bottom sheet every small tracker input uses (an amount, a goal) — instead of a plain dialog.
 * Opaque like the app's other overlays, with a drag handle; content scrolls above the keyboard.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackerSheet(title: String?, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val body: @Composable ColumnScope.() -> Unit = {
        Column(
            Modifier.fillMaxWidth().imePadding().padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // No title (the habit sheet draws its own eyebrow) = no empty row.
            if (!title.isNullOrBlank()) Text(title, style = MaterialTheme.typography.headlineSmall, color = Cream)
            content()
        }
    }
    when (LookState.style) {
        // Liquid glass: a floating glass sheet, inset from the edges with big round corners, over
        // the blurred page (the panel stays opaque where the phone can't blur).
        LookStyle.LIQUID -> ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = state,
            modifier = Modifier.padding(horizontal = 8.dp).navigationBarsPadding().padding(bottom = 8.dp),
            shape = RoundedCornerShape(34.dp),
            containerColor = Color.Transparent,
            contentColor = Cream,
            tonalElevation = 0.dp,
            dragHandle = null
        ) {
            val frosted = liquidWindowBlur()
            Column(
                Modifier
                    .fillMaxWidth()
                    .then(if (frosted) Modifier.background(OverlaySurface.copy(alpha = 0.72f), RoundedCornerShape(34.dp)) else Modifier.glassOverlay(RoundedCornerShape(34.dp)))
            ) {
                BottomSheetDefaults.DragHandle(color = CreamFaint, modifier = Modifier.align(Alignment.CenterHorizontally))
                body()
            }
        }
        // Material You: Material's own sheet, in its colours, with its drag handle.
        LookStyle.MATERIAL -> ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) { body() }
        else -> ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = state,
            containerColor = OverlaySurface,
            contentColor = Cream,
            dragHandle = { BottomSheetDefaults.DragHandle(color = CreamFaint) }
        ) { body() }
    }
}

/**
 * A tracker in its smallest form: a mini ring (its identity [color], the [icon] inside) over the
 * number and a label. The border turns amber when close and red when over. Used for the food-limit
 * picker now, and by Home's strip later (docs/redesign/05-home-tracker-layout.md).
 */
@Composable
fun TrackerChip(
    icon: ImageVector,
    color: Color,
    value: String,
    label: String,
    fraction: Float?,
    status: StatusKind?,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(16.dp)
    val ringColor = if (status == StatusKind.OVER) MacroOver else color
    val border = when {
        selected -> Modifier.accentGlass(color, shape)
        status == StatusKind.OVER -> Modifier.accentGlass(MacroOver, shape)
        status == StatusKind.CLOSE -> Modifier.accentGlass(Gold, shape)
        else -> Modifier.glassSoft(shape)
    }
    val track = com.fitpal.app.ui.theme.filmColor(0.10f)
    Column(
        modifier = modifier
            .then(border)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 4.dp.toPx()
                val arcSize = Size(size.width - stroke, size.height - stroke)
                val topLeft = Offset(stroke / 2f, stroke / 2f)
                drawArc(track, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
                if (fraction != null && fraction > 0f) {
                    drawArc(ringColor, -90f, 360f * fraction.coerceIn(0f, 1f), false, topLeft, arcSize, style = Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                }
            }
            Icon(icon, contentDescription = null, tint = ringColor, modifier = Modifier.size(18.dp))
        }
        Text(value, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = Cream, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = CreamFaint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The main action of a sheet or block: a gold pill. */
@Composable
fun GoldButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    if (LookState.style == LookStyle.MATERIAL) {
        // Material You: Material's filled button.
        Button(onClick = onClick, modifier = modifier, enabled = enabled) { Text(text, maxLines = 1) }
        return
    }
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .liquidPress(interaction)
            .clip(RoundedCornerShape(50))
            .background(if (enabled) GoldLight else GoldLight.copy(alpha = 0.35f))
            .then(if (LookState.style == LookStyle.LIQUID) Modifier.liquidSheen() else Modifier)
            .clickable(interactionSource = interaction, indication = LocalIndication.current, enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = OnGold)
    }
}

/** Liquid glass's accent capsule catches the light too: a soft sheen along its top. */
private fun Modifier.liquidSheen(): Modifier = this.drawWithContent {
    drawContent()
    drawRect(
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.28f), Color.Transparent), endY = size.height * 0.55f)
    )
}

/**
 * A done state where the main action was: a quiet grey pill with a tick that does nothing ("✓ Weighed
 * in today"). Change what it would save and the page shows a [GoldButton] again.
 */
@Composable
fun DoneButton(text: String, modifier: Modifier = Modifier) {
    if (LookState.style == LookStyle.MATERIAL) {
        // Material You: a disabled tonal button reads as "nothing to do".
        FilledTonalButton(onClick = {}, enabled = false, modifier = modifier) { Text("✓ $text", maxLines = 1) }
        return
    }
    Box(
        modifier = modifier
            .glassSoft(RoundedCornerShape(50))
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text("✓ $text", style = MaterialTheme.typography.labelLarge, color = CreamMuted, maxLines = 1)
    }
}

/** A secondary action: a glass pill. */
@Composable
fun GlassButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, floating: Boolean = false) {
    if (LookState.style == LookStyle.MATERIAL) {
        // Material You: Material's tonal button.
        FilledTonalButton(onClick = onClick, modifier = modifier) { Text(text, maxLines = 1) }
        return
    }
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .liquidPress(interaction)
            // Over a scrolling page it blurs what's behind it, like the meal pills (the app-wide rule, spec 23).
            .then(if (floating) Modifier.floatingFrost(RoundedCornerShape(50)).clip(RoundedCornerShape(50)) else Modifier.glassSoft(RoundedCornerShape(50)))
            .clickable(interactionSource = interaction, indication = LocalIndication.current, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = Cream, maxLines = if (floating) 1 else Int.MAX_VALUE, softWrap = !floating)
    }
}

/** A titled glass card for a tracker page block, with an optional action at the end of its title. */
@Composable
fun TrackerSection(
    title: String,
    modifier: Modifier = Modifier,
    action: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier.fillMaxWidth().glass().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Cream, modifier = Modifier.weight(1f))
            action?.invoke(this)
        }
        Spacer(Modifier.height(10.dp))
        content()
    }
}

/**
 * A row you swipe away to delete (the Weight and Water pages, docs/redesign/12 #9). The red layer
 * with [label] appears only while the row is being swiped and grows with the swipe: rows on these
 * pages are see-through, so a layer drawn all the time showed through every one of them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeToDeleteRow(
    label: String,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val state = androidx.compose.material3.rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value != androidx.compose.material3.SwipeToDismissBoxValue.Settled) {
                onDelete()
                true
            } else false
        }
    )
    androidx.compose.material3.SwipeToDismissBox(
        state = state,
        modifier = modifier,
        backgroundContent = {
            val fromStart = state.dismissDirection == androidx.compose.material3.SwipeToDismissBoxValue.StartToEnd
            Box(
                Modifier
                    .fillMaxSize()
                    // Read in the draw phase: nothing at rest, fully there after ~96 dp of swipe.
                    .graphicsLayer {
                        val offset = runCatching { state.requireOffset() }.getOrDefault(0f)
                        alpha = (kotlin.math.abs(offset) / 96.dp.toPx()).coerceIn(0f, 1f)
                    }
                    .clip(RoundedCornerShape(12.dp))
                    .background(com.fitpal.app.ui.theme.MacroOver.copy(alpha = 0.18f))
                    .padding(horizontal = 14.dp),
                contentAlignment = if (fromStart) Alignment.CenterStart else Alignment.CenterEnd
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = com.fitpal.app.ui.theme.MacroOver)
            }
        }
    ) { content() }
}
