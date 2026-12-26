package com.fitpal.app.ui.screen.settings

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitpal.app.reminder.HomeWifi
import com.fitpal.app.ui.component.GlassButton
import com.fitpal.app.ui.component.GoldButton
import com.fitpal.app.ui.component.TrackerSheet
import com.fitpal.app.ui.component.kit.FpSwitch
import com.fitpal.app.ui.theme.CreamMuted
import com.fitpal.app.ui.theme.GoldLight
import com.fitpal.app.ui.theme.MacroOver
import kotlinx.coroutines.launch

/**
 * The weigh-in reminder's "Only when I'm home" (spec 20 §3, the user's picks: by the Wi-Fi name, at the reminder time
 * only, and it replaces the day picker). Turning it on explains why Android wants location "all the time", asks for it,
 * then remembers the network the phone is on. More networks can be added the same way, each while on it (two routers, a
 * second home); being on any of them counts. The last one can't be removed: turn the switch off for that. A missing permission or location being off is shown with a fix, since the
 * reminder then stays quiet.
 */
@Composable
internal fun HomeWifiRow(viewModel: SettingsViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val on by viewModel.weighInWifiOnly.collectAsStateWithLifecycle()
    val networks by viewModel.weighInWifis.collectAsStateWithLifecycle()
    var explain by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) } // "Add this Wi-Fi" was tapped, not just the switch or a fix
    // Re-read permissions and location when coming back from the system's settings.
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val problem = remember(tick, on) { if (on) HomeWifi.problem(context) else null }

    // Switch on. The network the phone is on now joins the list when asked for, or when the list is still empty.
    fun takeCurrentNetwork() {
        if (!adding && networks.isNotEmpty()) {
            viewModel.setWeighInWifi(true)
            tick++
            return
        }
        adding = false
        scope.launch {
            val current = HomeWifi.currentSsid(context)
            if (current == null) {
                message = if (!HomeWifi.locationOn(context)) "Turn on location, then try again." else "Connect to the Wi-Fi you want to add, then try again."
            } else {
                message = null
                val saved = viewModel.weighInWifis.value
                note = if (HomeWifi.isHome(current, saved)) "$current is already on your list. Connect to another one to add it." else null
                viewModel.setWeighInWifi(true, saved + current)
            }
            tick++
        }
    }

    val background = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { takeCurrentNetwork() }
    val foreground = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !HomeWifi.hasBackgroundPermission(context)) {
                background.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            } else takeCurrentNetwork()
        } else {
            adding = false
            message = "Without location permission FitPal can't see your Wi-Fi name."
        }
    }
    fun askPermissions() {
        when {
            !HomeWifi.hasForegroundPermission(context) -> foreground.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            )
            !HomeWifi.hasBackgroundPermission(context) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                background.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            else -> takeCurrentNetwork()
        }
    }

    Column(Modifier.padding(top = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Only when I'm home", style = MaterialTheme.typography.bodyLarge)
                Text("On any Wi-Fi you add here", style = MaterialTheme.typography.bodySmall, color = CreamMuted)
            }
            Spacer(Modifier.width(12.dp))
            FpSwitch(checked = on, onCheckedChange = { want ->
                message = null
                note = null
                adding = false
                if (!want) viewModel.setWeighInWifi(false)
                else if (HomeWifi.problem(context) == null) takeCurrentNetwork()
                else explain = true
            })
        }
        if (on) {
            Column(Modifier.padding(top = 6.dp)) {
                networks.forEach { name ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            name, style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                        )
                        if (networks.size > 1) {
                            IconButton(onClick = { note = null; viewModel.setWeighInWifi(true, networks - name) }, modifier = Modifier.size(40.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "Remove $name", tint = CreamMuted, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
            Text(
                "+ Add the Wi-Fi I'm on now", style = MaterialTheme.typography.labelLarge, color = GoldLight,
                modifier = Modifier.clip(CircleShape).clickable {
                    note = null
                    adding = true
                    if (problem == null) takeCurrentNetwork() else askPermissions()
                }.padding(vertical = 10.dp)
            )
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = CreamMuted, modifier = Modifier.padding(bottom = 6.dp)) }
            Text(
                "Reminds you at your time if you're on one of them, every day. Not on any = no reminder that day.",
                style = MaterialTheme.typography.bodySmall, color = CreamMuted
            )
            problem?.let { p ->
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when (p) {
                            HomeWifi.Problem.NO_PERMISSION -> "Location permission is off, so the reminder can't see your Wi-Fi."
                            HomeWifi.Problem.NO_BACKGROUND_PERMISSION -> "Location needs \"Allow all the time\" for the reminder to see your Wi-Fi."
                            HomeWifi.Problem.LOCATION_OFF -> "Location is off on your phone, so the reminder can't see your Wi-Fi."
                        },
                        style = MaterialTheme.typography.bodySmall, color = MacroOver, modifier = Modifier.weight(1f)
                    )
                    Text(
                        "Fix", style = MaterialTheme.typography.labelLarge, color = GoldLight,
                        modifier = Modifier.clip(CircleShape).clickable {
                            when (p) {
                                HomeWifi.Problem.LOCATION_OFF -> context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                                HomeWifi.Problem.NO_BACKGROUND_PERMISSION -> context.startActivity(
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                                )
                                HomeWifi.Problem.NO_PERMISSION -> { adding = false; askPermissions() }
                            }
                        }.padding(8.dp)
                    )
                }
            }
        }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MacroOver, modifier = Modifier.padding(top = 4.dp)) }
    }

    if (explain) {
        TrackerSheet(title = "Remind me only at home", onDismiss = { explain = false }) {
            Text(
                "At your reminder time FitPal checks which Wi-Fi you're on. Android treats a Wi-Fi name as location, so it only " +
                    "shares it with apps allowed to use location all the time.",
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                "FitPal reads the network's name and nothing else: never where you are. Be on your home Wi-Fi now, so it can " +
                    "remember it. You can add more later.",
                style = MaterialTheme.typography.bodyMedium, color = CreamMuted
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton("Not now", onClick = { explain = false }, modifier = Modifier.weight(1f))
                GoldButton("Continue", onClick = { explain = false; askPermissions() }, modifier = Modifier.weight(1f))
            }
        }
    }
}
