package com.fitpal.app.snack

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.fitpal.app.FitPalActivity
import com.fitpal.app.data.repository.ContextNoteRepository
import com.fitpal.app.data.repository.HabitRepository
import com.fitpal.app.ui.component.BackdropTheme
import com.fitpal.app.ui.component.GlassButton
import com.fitpal.app.ui.component.GoldButton
import com.fitpal.app.ui.component.GradientBackdrop
import com.fitpal.app.ui.navigation.Screen
import com.fitpal.app.ui.theme.Cream
import com.fitpal.app.ui.theme.CreamFaint
import com.fitpal.app.ui.theme.CreamMuted
import com.fitpal.app.ui.theme.FitPalTheme
import com.fitpal.app.ui.theme.GoldLight
import com.fitpal.app.ui.theme.LookState
import com.fitpal.app.ui.theme.filmColor
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The snack pause (spec 21, the user's pick: reached from outside the app's screens — the app icon's long-press
 * shortcut, a quick-settings tile, the watch). About a minute: a slow breathing ring, "how hungry, really?" 1–5, then
 * Have it (opens Add food) or Not now. No guilt either way; the outcome is saved for the coach.
 */
@AndroidEntryPoint
class SnackPauseActivity : ComponentActivity() {
    @Inject lateinit var notes: ContextNoteRepository
    @Inject lateinit var habits: HabitRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            FitPalTheme {
                var habitShort by remember { mutableStateOf<String?>(null) }
                LaunchedEffect(Unit) { habitShort = runCatching { habits.activeNow()?.short }.getOrNull() }
                SnackPause(
                    habit = habitShort,
                    onDone = { hunger, hadIt ->
                        lifecycleScope.launch {
                            runCatching { notes.saveSnackPause(hunger, hadIt) }
                            if (hadIt) startActivity(
                                Intent(this@SnackPauseActivity, FitPalActivity::class.java)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                                    .putExtra(FitPalActivity.EXTRA_NAV_ROUTE, Screen.AddFood.route)
                            )
                            finish()
                        }
                    },
                    onClose = { finish() }
                )
            }
        }
    }
}

private enum class Step { BREATHE, HUNGER }

@Composable
private fun SnackPause(habit: String?, onDone: (Int?, Boolean) -> Unit, onClose: () -> Unit) {
    // Kept across rotation: where you are, and your answer.
    var step by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(Step.BREATHE) }
    var hunger by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    GradientBackdrop(theme = BackdropTheme.TODAY) {
        Column(
            Modifier.fillMaxSize().padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            when (step) {
                Step.BREATHE -> Breathe(habit, onNext = { step = Step.HUNGER })
                Step.HUNGER -> {
                    Text("How hungry, really?", style = MaterialTheme.typography.headlineSmall, color = Cream, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(6.dp))
                    Text("1 = not at all, 5 = really hungry", style = MaterialTheme.typography.bodySmall, color = CreamMuted)
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        (1..5).forEach { n ->
                            val on = hunger == n
                            Box(
                                Modifier.size(48.dp).clip(CircleShape)
                                    .background(if (on) GoldLight.copy(alpha = 0.18f) else filmColor(0.06f))
                                    .border(1.dp, if (on) GoldLight else filmColor(0.18f), CircleShape)
                                    .clickable { hunger = n },
                                contentAlignment = Alignment.Center
                            ) { Text("$n", style = MaterialTheme.typography.titleMedium, color = if (on) GoldLight else Cream) }
                        }
                    }
                    Spacer(Modifier.height(28.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        GlassButton("Not now", onClick = { onDone(hunger.takeIf { it > 0 }, false) }, modifier = Modifier.weight(1f))
                        GoldButton("Have it", onClick = { onDone(hunger.takeIf { it > 0 }, true) }, modifier = Modifier.weight(1f))
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            Text("Close", style = MaterialTheme.typography.labelLarge, color = CreamFaint, modifier = Modifier.clip(CircleShape).clickable(onClick = onClose).padding(10.dp))
        }
    }
}

/** Six slow breaths (4 s in, 6 s out). With Reduce motion: a still ring and a countdown. */
@Composable
private fun Breathe(habit: String?, onNext: () -> Unit) {
    val reduce = LookState.appearance.reduceMotion
    val scale = remember { Animatable(0.6f) }
    var inhale by remember { mutableStateOf(true) }
    // Kept across rotation, so turning the phone doesn't start the minute over.
    var left by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(60) }
    var breaths by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        if (reduce) {
            while (left > 0) { delay(1000); left-- }
        } else while (breaths < 6) {
            inhale = true
            scale.animateTo(1f, tween(4000, easing = FastOutSlowInEasing))
            inhale = false
            scale.animateTo(0.6f, tween(6000, easing = FastOutSlowInEasing))
            breaths++
        }
        onNext()
    }
    habit?.let {
        Text("Your new habit: $it", style = MaterialTheme.typography.labelLarge, color = GoldLight, textAlign = TextAlign.Center)
        Spacer(Modifier.height(20.dp))
    }
    val ring = GoldLight
    Box(Modifier.size(200.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(200.dp)) {
            val r = size.minDimension / 2f * (if (reduce) 0.85f else scale.value)
            drawCircle(ring.copy(alpha = 0.10f), radius = r)
            drawCircle(ring.copy(alpha = 0.7f), radius = r, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f))
        }
        Text(
            if (reduce) "$left" else if (inhale) "Breathe in…" else "…and out",
            style = MaterialTheme.typography.titleMedium, color = GoldLight
        )
    }
    Spacer(Modifier.height(20.dp))
    Text("A minute before you decide.", style = MaterialTheme.typography.bodyMedium, color = CreamMuted)
    Spacer(Modifier.height(8.dp))
    Text("Skip", style = MaterialTheme.typography.labelLarge, color = CreamFaint, modifier = Modifier.clip(CircleShape).clickable(onClick = onNext).padding(10.dp))
}
