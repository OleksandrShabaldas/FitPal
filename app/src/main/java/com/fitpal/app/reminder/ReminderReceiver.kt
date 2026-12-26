package com.fitpal.app.reminder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.fitpal.app.FitPalActivity
import com.fitpal.app.data.repository.WeightRepository
import com.fitpal.app.domain.model.ReminderKind
import com.fitpal.app.ml.ReviewGenerator
import com.fitpal.app.ui.navigation.Screen
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Fires the app's reminders, re-arms alarms after a reboot, and (for the AI-overview kinds)
 * generates the overview in the background before its notification deep-links into it.
 */
class ReminderReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface ReminderEntryPoint {
        fun reminderManager(): ReminderManager
        fun reviewGenerator(): ReviewGenerator
        fun weightRepository(): WeightRepository
        fun settingsRepository(): com.fitpal.app.data.repository.SettingsRepository
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> entryPoint(context).reminderManager().reschedule()
            ReminderManager.ACTION_FIRE -> {
                postLogReminder(context)
                // One-shot alarm — arm the next day's occurrence now that this one has fired.
                entryPoint(context).reminderManager().reschedule()
            }
            ReminderManager.ACTION_FIRE_KIND -> {
                val kind = ReminderKind.entries.firstOrNull { it.key == intent.getStringExtra(ReminderManager.EXTRA_KIND) }
                if (kind != null) handleKind(context, kind)
                // One-shot alarm — arm the next occurrence (re-schedules every enabled reminder).
                entryPoint(context).reminderManager().reschedule()
            }
            ReminderManager.ACTION_FIRE_FASTING -> {
                postFastingNotification(context, intent.getStringExtra(ReminderManager.EXTRA_FASTING_EVENT))
                // One-shot alarm — arm tomorrow's occurrence.
                entryPoint(context).reminderManager().reschedule()
            }
        }
    }

    private fun handleKind(context: Context, kind: ReminderKind) {
        // An alarm armed before the coach was turned off (Settings → Features) stays quiet.
        if (kind.isOverview && !entryPoint(context).settingsRepository().coachEnabled.value) return
        if (kind.isOverview) {
            // Written in a background job that Android lets finish; it posts "ready" only once the overview is
            // saved, and stays quiet when there's nothing logged or it's already written (the 1 Dec review, #2 + #4).
            val (period, key) = overviewTarget(kind)
            OverviewWorker.enqueue(context, kind, period, key)
        } else if (kind == ReminderKind.WEIGHT) {
            // The weigh-in nudge opens the weigh-in itself (its own destination, so it can't get
            // lost on the way in) — but only if today's weight isn't logged yet, so we don't nag.
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val alreadyLogged = runCatching {
                        entryPoint(context).weightRepository().hasLoggedOn(LocalDate.now())
                    }.getOrDefault(false)
                    val settings = entryPoint(context).settingsRepository()
                    val wifiOnly = settings.weighInWifiOnly.value
                    // Only on the weekdays the user picked (guards an alarm armed before they changed them) —
                    // unless "Only when I'm home" is on, which replaces the days (spec 20 §3).
                    val pickedToday = wifiOnly || LocalDate.now().dayOfWeek in settings.reminderStateFor(kind).days
                    // At home = on one of the saved Wi-Fis right now. Can't read the name (no permission, location off,
                    // not on Wi-Fi) = not home: no reminder, never a guess.
                    val home = !wifiOnly || (!alreadyLogged && pickedToday &&
                        HomeWifi.isHome(HomeWifi.currentSsid(context), settings.weighInWifis.value))
                    if (!alreadyLogged && pickedToday && home) {
                        postNotification(context, kind, Screen.WeighIn.route, CHANNEL_REMINDERS, "Reminders")
                    }
                } finally {
                    pending.finish()
                }
            }
        } else {
            // Meals nudge the Add screen.
            postNotification(context, kind, Screen.AddFood.route, CHANNEL_REMINDERS, "Reminders")
        }
    }

    /** daily → today; weekly → the start (Monday) of the week that just ended. */
    private fun overviewTarget(kind: ReminderKind): Pair<String, String> {
        val today = LocalDate.now()
        return if (kind == ReminderKind.WEEKLY_OVERVIEW) {
            val weekStart = today.minusDays((today.dayOfWeek.value - 1).toLong())
            "weekly" to weekStart.toString()
        } else {
            "daily" to today.toString()
        }
    }

    /** The legacy "log your day" reminder. */
    private fun postLogReminder(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_REMINDERS, "Reminders", NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = "Gentle nudges to log your day" }
        )
        val pi = openIntent(context, Screen.AddFood.route, NOTIF_LOG)
        val notification = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("Log today's meals")
            .setContentText("Keep your streak going — tap to add what you've eaten.")
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { manager.notify(NOTIF_LOG, notification) }
    }

    /** The two fasting-window notifications (eating opens / fast begins), driven by the schedule times. */
    private fun postFastingNotification(context: Context, event: String?) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_REMINDERS, "Reminders", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val fastBegin = event == ReminderManager.FASTING_FAST_BEGIN
        val notifId = if (fastBegin) NOTIF_FAST_BEGIN else NOTIF_EAT_OPEN
        val title = if (fastBegin) "Fasting time" else "You can eat now"
        val text = if (fastBegin) "Your eating window has closed — time to start your fast."
            else "Your eating window is open. Enjoy your first meal."
        val pi = openIntent(context, Screen.Home.route, notifId)
        val notification = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { manager.notify(notifId, notification) }
    }

    private fun postNotification(
        context: Context,
        kind: ReminderKind,
        route: String,
        channelId: String,
        channelName: String
    ) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(channelId, channelName, NotificationManager.IMPORTANCE_DEFAULT)
        )
        val notifId = NOTIF_KIND_BASE + kind.ordinal
        val pi = openIntent(context, route, notifId)
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(kind.notifTitle)
            .setContentText(kind.notifText)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { manager.notify(notifId, notification) }
    }

    private fun openIntent(context: Context, route: String, requestCode: Int): PendingIntent {
        val open = Intent(context, FitPalActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            putExtra(FitPalActivity.EXTRA_NAV_ROUTE, route)
        }
        return PendingIntent.getActivity(
            context, requestCode, open,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun entryPoint(context: Context): ReminderEntryPoint =
        EntryPointAccessors.fromApplication(context.applicationContext, ReminderEntryPoint::class.java)

    companion object {
        private const val CHANNEL_REMINDERS = "fitpal_reminders"
        private const val NOTIF_LOG = 5202
        private const val NOTIF_KIND_BASE = 5220
        private const val NOTIF_EAT_OPEN = 5240
        private const val NOTIF_FAST_BEGIN = 5241
    }
}
