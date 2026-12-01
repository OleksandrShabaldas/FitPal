package com.fitpal.app.reminder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.fitpal.app.FitPalActivity
import com.fitpal.app.data.repository.AiReviewRepository
import com.fitpal.app.data.repository.SettingsRepository
import com.fitpal.app.domain.model.ReminderKind
import com.fitpal.app.ml.ReviewGenerator
import com.fitpal.app.ui.navigation.Screen
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException

@EntryPoint
@InstallIn(SingletonComponent::class)
interface OverviewWorkerEntryPoint {
    fun reviewGenerator(): ReviewGenerator
    fun aiReviewRepository(): AiReviewRepository
    fun settingsRepository(): SettingsRepository
}

/**
 * Writes the evening (daily) or Sunday (weekly) AI overview, and only once it's saved posts "ready" (the 1 Dec
 * review, #2 + #4). It used to post first and write inside the alarm's receiver, which Android stops after about
 * ten seconds, so tapping "ready" usually opened an overview that was still being written.
 *
 * - Nothing logged → nothing written, nothing posted (the 4 Nov review, #3).
 * - Already written (by the user, earlier) and nothing logged since → nothing posted.
 * - Already written, but more was logged since → written again with the new food, then "updated" (#2, option B).
 *   The answer to its question is kept: it's stored apart from the text.
 * - Online first; no network or quota → the on-device model, like every background generation.
 */
class OverviewWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    private val entry = EntryPointAccessors.fromApplication(appContext, OverviewWorkerEntryPoint::class.java)

    // Only used before Android 12, where expedited work runs as a foreground service: a quiet, silent line.
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(
            NotificationChannel(CHANNEL_WORKING, "Writing overviews", NotificationManager.IMPORTANCE_MIN)
        )
        val n = NotificationCompat.Builder(applicationContext, CHANNEL_WORKING)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("Writing your overview…")
            .setSilent(true)
            .setOngoing(true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIF_WORKING, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else ForegroundInfo(NOTIF_WORKING, n)
    }

    override suspend fun doWork(): Result {
        val kind = ReminderKind.entries.firstOrNull { it.key == inputData.getString(KEY_KIND) } ?: return Result.failure()
        val period = inputData.getString(KEY_PERIOD) ?: return Result.failure()
        val key = inputData.getString(KEY_PERIOD_KEY) ?: return Result.failure()
        if (!entry.settingsRepository().coachEnabled.value) return Result.success()
        val generator = entry.reviewGenerator()
        return try {
            if (!runCatching { generator.hasSomethingToReview(period, key) }.getOrDefault(true)) return Result.success()
            val saved = entry.aiReviewRepository().get(period, key)
            val updated = saved != null
            if (saved != null) {
                // Written already. Only a new version if food was logged since it was written.
                val now = runCatching { generator.currentSignature(period, key) }.getOrNull()
                if (now == null || now == saved.dataSignature) return Result.success()
            }
            val text = generator.generateAndCache(period, key, replace = updated) ?: return Result.success()
            if (text.isNotBlank()) post(kind, period, key, updated)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.success()
        }
    }

    private fun post(kind: ReminderKind, period: String, key: String, updated: Boolean) {
        val manager = applicationContext.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_OVERVIEWS, "AI overviews", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val notifId = NOTIF_KIND_BASE + kind.ordinal
        val open = Intent(applicationContext, FitPalActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            putExtra(FitPalActivity.EXTRA_NAV_ROUTE, Screen.AiReview.buildRoute(period, key))
        }
        val pi = PendingIntent.getActivity(
            applicationContext, notifId, open,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val title = if (updated) kind.notifTitle.replace(" is ready", " is updated") else kind.notifTitle
        val text = if (updated) "Rewritten with what you logged since. Tap to read it." else kind.notifText
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_OVERVIEWS)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { manager.notify(notifId, notification) }
    }

    companion object {
        const val KEY_KIND = "kind"
        const val KEY_PERIOD = "period"
        const val KEY_PERIOD_KEY = "period_key"
        // Shared with ReminderReceiver so an older "ready" for the same kind is replaced, not doubled.
        const val CHANNEL_OVERVIEWS = "fitpal_overviews"
        const val NOTIF_KIND_BASE = 5220
        private const val CHANNEL_WORKING = "fitpal_overview_working"
        private const val NOTIF_WORKING = 5250

        fun enqueue(context: Context, kind: ReminderKind, period: String, key: String) {
            val work = OneTimeWorkRequestBuilder<OverviewWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setInputData(workDataOf(KEY_KIND to kind.key, KEY_PERIOD to period, KEY_PERIOD_KEY to key))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("overview_${kind.key}", ExistingWorkPolicy.KEEP, work)
        }
    }
}
