package com.fitpal.app.ui.screen.land

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.fitpal.app.ui.component.GoldButton
import com.fitpal.app.ui.theme.LookState

/**
 * FitLand, behind Home's streak button (docs/redesign/game/spec.md): the game is a page of its own ([LandWeb]) and looks the same in every
 * look, a place rather than a screen. This only gives it room: insets, Back, a calm cover while it wakes up.
 * The page draws its own back arrow; [onBack] is where it leads.
 */
@Composable
fun LandScreen(web: LandWeb, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val activity = LocalContext.current.findActivity()
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val gesture = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val calm = LookState.look.appearance.reduceMotion

    SideEffect { web.onOpen = { if (it == "back") onBack() else onOpen(it) } }
    LaunchedEffect(top, gesture, web.generation) { web.setInsets(top.value, gesture.value, gesture.value) }
    BackHandler(enabled = web.deep) { web.back() }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { web.hide() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { web.show() }
    LightBars(activity)

    Box(Modifier.fillMaxSize().background(Color(LandWeb.BACKDROP))) {
        if (!web.dead && activity != null) {
            key(web.generation) {
                AndroidView(
                    factory = { web.attach(activity, calm) ?: android.view.View(activity) },
                    modifier = Modifier.fillMaxSize(),
                    onRelease = { web.detach() }
                )
            }
        }
        AnimatedVisibility(visible = !web.ready && !web.dead, exit = fadeOut(tween(350))) { Cover("FitLand", "Your land is waking up") }
        if (web.dead) {
            Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("FitLand can't draw here", style = MaterialTheme.typography.headlineSmall, color = LIGHT, textAlign = TextAlign.Center)
                Text(
                    "It needs 3D graphics and Android System WebView. Update \"Android System WebView\" in the Play Store, then try again. Your land is safe.",
                    style = MaterialTheme.typography.bodyMedium, color = LIGHT.copy(alpha = 0.8f), textAlign = TextAlign.Center
                )
                GoldButton("Try again", onClick = { web.retry() })
                Text("Back", style = MaterialTheme.typography.labelLarge, color = LIGHT, modifier = Modifier.clip(CircleShape).clickable(onClick = onBack).padding(horizontal = 20.dp, vertical = 12.dp))
            }
        }
    }
}

@Composable
private fun Cover(title: String, line: String) {
    Box(Modifier.fillMaxSize().background(Color(LandWeb.BACKDROP)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.headlineMedium, color = LIGHT)
            Text(line, style = MaterialTheme.typography.bodyMedium, color = LIGHT.copy(alpha = 0.75f))
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** The land's sky is dark in every look, so the clock and the battery are light while it shows. */
@Composable
private fun LightBars(activity: Activity?) {
    DisposableEffect(activity) {
        val window = activity?.window ?: return@DisposableEffect onDispose {}
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        val was = bars.isAppearanceLightStatusBars
        bars.isAppearanceLightStatusBars = false
        onDispose { bars.isAppearanceLightStatusBars = was }
    }
}

/** The page's own cream, not a look token: the page doesn't change with the look either. */
private val LIGHT = Color(0xFFF5ECE0)
