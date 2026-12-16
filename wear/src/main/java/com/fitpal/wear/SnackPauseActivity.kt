package com.fitpal.wear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import com.fitpal.wear.data.PhoneComms
import com.fitpal.wear.presentation.theme.FitPalWearTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The snack pause on the watch (spec 21): six slow breaths, "how hungry?" 1–5, then Have it / Not now. The outcome goes
 * to the phone for the coach; nothing is logged from the watch.
 */
class SnackPauseActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            FitPalWearTheme {
                WatchSnackPause { hunger, hadIt ->
                    lifecycleScope.launch {
                        runCatching { PhoneComms.snackPause(this@SnackPauseActivity, hunger, hadIt) }
                        finish()
                    }
                }
            }
        }
    }
}

private val Gold = Color(0xFFF3CE7C)

@Composable
private fun WatchSnackPause(onDone: (Int, Boolean) -> Unit) {
    var breathing by remember { mutableStateOf(true) }
    var hunger by remember { mutableIntStateOf(0) }
    if (breathing) {
        val scale = remember { Animatable(0.55f) }
        var inhale by remember { mutableStateOf(true) }
        LaunchedEffect(Unit) {
            repeat(6) {
                inhale = true; scale.animateTo(1f, tween(4000, easing = FastOutSlowInEasing))
                inhale = false; scale.animateTo(0.55f, tween(6000, easing = FastOutSlowInEasing))
            }
            breathing = false
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(150.dp)) {
                val r = size.minDimension / 2f * scale.value
                drawCircle(Gold.copy(alpha = 0.12f), radius = r)
                drawCircle(Gold.copy(alpha = 0.75f), radius = r, style = Stroke(width = 3f))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (inhale) "Breathe in…" else "…and out", color = Gold, style = MaterialTheme.typography.title3)
                Spacer(Modifier.height(36.dp))
                Text("Skip", style = MaterialTheme.typography.caption2, modifier = Modifier.clickable { breathing = false }.padding(8.dp))
            }
        }
    } else {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("How hungry?", style = MaterialTheme.typography.title3, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                (1..5).forEach { n ->
                    Button(
                        onClick = { hunger = n },
                        modifier = Modifier.size(ButtonDefaults.ExtraSmallButtonSize),
                        colors = ButtonDefaults.buttonColors(backgroundColor = if (hunger == n) Gold else MaterialTheme.colors.surface)
                    ) { Text("$n", color = if (hunger == n) Color.Black else MaterialTheme.colors.onSurface) }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row {
                Chip(onClick = { onDone(hunger, false) }, label = { Text("Not now") }, colors = ChipDefaults.secondaryChipColors(), modifier = Modifier.weight(1f))
                Spacer(Modifier.width(4.dp))
                Chip(onClick = { onDone(hunger, true) }, label = { Text("Have it") }, colors = ChipDefaults.primaryChipColors(backgroundColor = Gold, contentColor = Color.Black), modifier = Modifier.weight(1f))
            }
        }
    }
}
