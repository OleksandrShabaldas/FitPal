package com.fitpal.app.reminder

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.fitpal.app.FitPalActivity
import com.fitpal.app.data.repository.HabitRepository
import com.fitpal.app.data.repository.MealRepository
import com.fitpal.app.data.repository.SettingsRepository
import com.fitpal.app.domain.MealTimePattern
import com.fitpal.app.domain.model.HabitParser
import com.fitpal.app.domain.model.MealTypes
import com.fitpal.app.ui.navigation.Screen
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * "Your new habit" notifications (spec 21), both off-able in Settings → Reminders, at most two a day together:
 *  - **Morning line** at the wake-up time (Profile → Your day): "Today: half first at dinner."
 *  - **Before the meal**: ten minutes before the habit's meal, only on a weekday whose times are predictable
 *    ([MealTimePattern], the user's per-weekday rule), never when that meal is already logged.
 * One alarm at a time: the next of the two; it re-arms itself when it fires.
 */
@Singleton
class HabitNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val meals: MealRepository,
    private val habitsProvider: dagger.Lazy<HabitRepository>
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Re-arm (after a habit starts or ends, a setting changes, the alarm fires, or a reboot). */
    fun reschedule() { scope.launch { runCatching { scheduleNext() } } }

    private suspend fun scheduleNext() {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = pending(context)
        am.cancel(pi)
        val habit = habitsProvider.get().activeNow() ?: return
        val now = LocalDateTime.now()
        val candidates = mutableListOf<LocalDateTime>()
        for (offset in 0..7) {
            val day = now.toLocalDate().plusDays(offset.toLong())
            if (settings.habitMorningLine.value) candidates += day.atTime(settings.wakeMinutes.value / 60, settings.wakeMinutes.value % 60)
            if (settings.habitBeforeMeal.value && habit.meal != HabitParser.ANY) {
                MealTimePattern.nudgeAt(firstBites(habit.meal), day.dayOfWeek)?.let { candidates += day.atTime(it / 60, it % 60) }
            }
        }
        val next = candidates.filter { it.isAfter(now) }.minOrNull() ?: return
        val at = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    /** Each day's first minute of [meal] in the last 4 weeks. */
    private suspend fun firstBites(meal: String): Map<LocalDate, Int> {
        val today = LocalDate.now()
        val zone = ZoneId.systemDefault()
        return meals.getLoggedFoodsInRange(today.minusDays(28).toString(), today.minusDays(1).toString())
            .filter { it.mealType == meal }
            .groupBy { it.date }
            .mapNotNull { (date, rows) ->
                val d = runCatching { LocalDate.parse(date) }.getOrNull() ?: return@mapNotNull null
                val m = rows.minOf { Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalTime().let { t -> t.hour * 60 + t.minute } }
                d to m
            }.toMap()
    }

    /** The alarm fired: post whichever is due now (within 2 minutes), under the cap, then re-arm. */
    suspend fun onFire() {
        try {
            val habit = habitsProvider.get().activeNow() ?: return
            val now = LocalDateTime.now()
            val minute = now.hour * 60 + now.minute
            val today = now.toLocalDate()
            if (!settings.claimHabitNotification(today.toString(), CAP)) return
            val wake = settings.wakeMinutes.value
            val morning = settings.habitMorningLine.value && kotlin.math.abs(minute - wake) <= 2
            val text = if (morning) {
                "Today: ${habit.short}" + if (habit.meal != HabitParser.ANY) " at ${MealTypes.label(habit.meal).lowercase()}." else "."
            } else {
                // Before the meal — unless that meal is already logged today.
                val logged = meals.getLoggedFoodsInRange(today.toString(), today.toString()).any { it.mealType == habit.meal }
                if (logged || habit.meal == HabitParser.ANY) return
                "${MealTypes.label(habit.meal)} soon: ${habit.short}."
            }
            post(text, habit.text)
        } finally {
            scheduleNext()
        }
    }

    private fun post(title: String, body: String) {
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            mgr.createNotificationChannel(NotificationChannel(CHANNEL, "Your new habit", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "The morning line and the nudge before the habit's meal"
            })
        }
        val open = Intent(context, FitPalActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            putExtra(FitPalActivity.EXTRA_NAV_ROUTE, Screen.Coach.route)
        }
        val pi = PendingIntent.getActivity(context, NOTIF_ID, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { mgr.notify(NOTIF_ID, n) }
    }

    companion object {
        const val ACTION = "com.fitpal.app.HABIT_NUDGE"
        private const val CHANNEL = "habit"
        private const val NOTIF_ID = 5301
        private const val REQUEST = 5300
        /** The user's cap: at most two habit notifications a day. */
        const val CAP = 2

        fun pending(context: Context): PendingIntent = PendingIntent.getBroadcast(
            context, REQUEST, Intent(context, HabitAlarmReceiver::class.java).setAction(ACTION),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface HabitNotifierEntryPoint {
    fun habitNotifier(): HabitNotifier
}

class HabitAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val notifier = EntryPointAccessors.fromApplication(context.applicationContext, HabitNotifierEntryPoint::class.java).habitNotifier()
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) { notifier.reschedule(); return }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { notifier.onFire() } finally { pending.finish() }
        }
    }
}
