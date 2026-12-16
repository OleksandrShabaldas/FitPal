package com.fitpal.app.snack

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.fitpal.app.R

/** The quick-settings tile "Snack pause" (spec 21): one tap from anywhere, no button on FitPal's own screens. */
class SnackPauseTile : TileService() {
    override fun onStartListening() {
        qsTile?.apply { state = Tile.STATE_INACTIVE; label = "Snack pause"; updateTile() }
    }

    override fun onClick() {
        val intent = Intent(this, SnackPauseActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(intent)
        }
    }
}

/** The app icon's long-press shortcut "I want a snack" — dynamic, so it follows whichever app icon is chosen. */
object SnackShortcut {
    fun publish(context: android.content.Context) {
        runCatching {
            val shortcut = ShortcutInfoCompat.Builder(context, "snack_pause")
                .setShortLabel("I want a snack")
                .setLongLabel("Snack pause")
                .setIcon(IconCompat.createWithResource(context, R.drawable.ic_snack_pause))
                .setIntent(Intent(context, SnackPauseActivity::class.java).setAction(Intent.ACTION_VIEW))
                .build()
            ShortcutManagerCompat.pushDynamicShortcut(context, shortcut)
        }
    }
}
