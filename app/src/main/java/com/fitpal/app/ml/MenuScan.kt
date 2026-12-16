package com.fitpal.app.ml

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.fitpal.app.FitPalActivity
import com.fitpal.app.data.local.dao.MenuScanDao
import com.fitpal.app.data.local.entity.MenuScanEntity
import com.fitpal.app.data.repository.SettingsRepository
import com.fitpal.app.domain.MenuChecks
import com.fitpal.app.domain.model.MenuAnswer
import com.fitpal.app.ui.component.fastingClockLabel
import com.fitpal.app.ui.navigation.Screen
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** The menus the coach read (spec 20 §4, "Recent menus"). */
@Singleton
class MenuScanRepository @Inject constructor(private val dao: MenuScanDao) {
    fun all(): Flow<List<MenuScanEntity>> = dao.all()
    fun observe(id: Long): Flow<MenuScanEntity?> = dao.observe(id)
    suspend fun get(id: Long): MenuScanEntity? = dao.get(id)
    suspend fun save(answer: MenuAnswer, source: AiSource?, fancy: String): Long = dao.insert(
        MenuScanEntity(restaurant = answer.restaurant, answerJson = answer.toJson(), source = source?.engine?.name, model = source?.model, fancy = fancy)
    )
    suspend fun delete(id: Long) = dao.delete(id)
    suspend fun restore(scan: MenuScanEntity) { dao.insert(scan) }
}

/** Where the one menu job is. */
sealed interface MenuStatus {
    data class Running(val message: String, val source: AiSource? = null) : MenuStatus
    /** Online failed while watching; [canUseOnDevice] = photos (a PDF has only Retry). */
    data class OnlineFailed(val reason: String, val canUseOnDevice: Boolean) : MenuStatus
    data class Done(val scanId: Long) : MenuStatus
    data class Failed(val message: String) : MenuStatus
}

data class MenuJob(val id: String, val status: MenuStatus)

class MenuCancelledException : Exception()

/**
 * "What should I order?" runs in [MenuScanWorker] (a deep call over several pages can take a minute; you can lock the
 * phone). The pages are copied into the app's cache first, since a picked photo's permission doesn't reach the worker.
 */
@Singleton
class MenuScanJobManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appForeground: AppForegroundState
) {
    private val _state = MutableStateFlow<MenuJob?>(null)
    val state: StateFlow<MenuJob?> = _state
    private var choiceSignal: CompletableDeferred<FallbackChoice>? = null

    /** Copy the pages (photos or one PDF) and start. Returns false when nothing could be read. */
    suspend fun start(pages: List<Uri>, pdf: Uri?, fancy: String): Boolean {
        val id = UUID.randomUUID().toString()
        val dir = File(context.cacheDir, "menu/$id").apply { mkdirs() }
        val copied = withContext(Dispatchers.IO) {
            var n = 0
            if (pdf != null) {
                runCatching { context.contentResolver.openInputStream(pdf)?.use { inp -> File(dir, PDF).outputStream().use { inp.copyTo(it) } } }
                    .onSuccess { if (File(dir, PDF).length() > 0) n++ }
            }
            pages.take(MAX_PAGES).forEachIndexed { i, uri ->
                runCatching { context.contentResolver.openInputStream(uri)?.use { inp -> File(dir, "page_$i.jpg").outputStream().use { inp.copyTo(it) } } }
                    .onSuccess { n++ }
            }
            n
        }
        if (copied == 0) { dir.deleteRecursively(); return false }
        _state.value = MenuJob(id, MenuStatus.Running("Starting…"))
        val work = OneTimeWorkRequestBuilder<MenuScanWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setInputData(workDataOf(MenuScanWorker.KEY_DIR to dir.absolutePath, MenuScanWorker.KEY_FANCY to fancy.take(120)))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(MenuScanWorker.UNIQUE_NAME, ExistingWorkPolicy.REPLACE, work)
        return true
    }

    fun setProgress(message: String, source: AiSource?) = _state.update { it?.copy(status = MenuStatus.Running(message, source)) }
    fun setDone(scanId: Long) = _state.update { it?.copy(status = MenuStatus.Done(scanId)) }
    fun setFailed(message: String) = _state.update { it?.copy(status = MenuStatus.Failed(message)) }
    fun clear() { _state.value = null }

    suspend fun awaitFallbackChoice(reason: String, canUseOnDevice: Boolean): FallbackChoice {
        if (!appForeground.isForeground) return if (canUseOnDevice) FallbackChoice.USE_ON_DEVICE else FallbackChoice.CANCEL
        val deferred = CompletableDeferred<FallbackChoice>()
        choiceSignal = deferred
        _state.update { it?.copy(status = MenuStatus.OnlineFailed(reason, canUseOnDevice)) }
        return try { deferred.await() } finally { if (choiceSignal === deferred) choiceSignal = null }
    }

    fun chooseRetryOnline() { choiceSignal?.complete(FallbackChoice.RETRY_ONLINE) }
    fun chooseUseLocal() { choiceSignal?.complete(FallbackChoice.USE_ON_DEVICE) }
    fun cancel() {
        choiceSignal?.complete(FallbackChoice.CANCEL)
        WorkManager.getInstance(context).cancelUniqueWork(MenuScanWorker.UNIQUE_NAME)
        clear()
    }

    companion object {
        const val PDF = "menu.pdf"
        const val MAX_PAGES = 6
        /** Gemini takes about 20 MB inline per request. */
        const val MAX_PDF_BYTES = 19L * 1024 * 1024
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface MenuScanWorkerEntryPoint {
    fun pipeline(): FoodAnalysisPipeline
    fun menuJobs(): MenuScanJobManager
    fun menuRepository(): MenuScanRepository
    fun contextBuilder(): PlannerContextBuilder
    fun settingsRepository(): SettingsRepository
    fun dietaryClassifier(): DietaryClassifier
}

/**
 * Reads the menu and picks (spec 20 §4). Online: every page (or the PDF) in one deep call. If online fails, the user
 * chooses (foreground) or — photos only, the user's O2 — it goes on-device page by page in the background. The picks
 * are then checked in code ([MenuChecks]) and the result is saved as text.
 */
class MenuScanWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    private val entry = EntryPointAccessors.fromApplication(appContext, MenuScanWorkerEntryPoint::class.java)
    private val pipeline = entry.pipeline()
    private val jobs = entry.menuJobs()

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo(MenuNotifications.progress(applicationContext, "Reading the menu…"))

    override suspend fun doWork(): Result {
        MenuNotifications.ensureChannel(applicationContext)
        val dir = File(inputData.getString(KEY_DIR) ?: return Result.failure())
        val fancy = inputData.getString(KEY_FANCY).orEmpty()
        runCatching { setForeground(getForegroundInfo()) }
        return try {
            val pdf = File(dir, MenuScanJobManager.PDF).takeIf { it.exists() && it.length() > 0 }
            if (pdf != null && pdf.length() > MenuScanJobManager.MAX_PDF_BYTES) {
                fail("That PDF is too big to send (over 19 MB). A photo or screenshot of the pages works too.")
                return Result.success()
            }
            val pages = withContext(Dispatchers.IO) {
                dir.listFiles { f -> f.name.startsWith("page_") }.orEmpty().sortedBy { it.name }
                    .mapNotNull { decodeUprightBitmap(it.absolutePath, maxDim = 3072) }
            }
            if (pdf == null && pages.isEmpty()) { fail("Couldn't open those pages."); return Result.success() }
            progress("Gathering what your coach knows…", null)
            val builder = entry.contextBuilder()
            val facts = builder.buildForMenu()
            val (answer, source) = read(facts, fancy, pages, pdf) ?: return Result.success()
            val checked = MenuChecks.apply(answer, today(builder))
            val scanId = entry.menuRepository().save(checked, source, fancy)
            jobs.setDone(scanId)
            MenuNotifications.postDone(applicationContext, scanId, checked.picks.size)
            Result.success()
        } catch (e: MenuCancelledException) {
            jobs.clear()
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(e.message ?: "Couldn't read the menu")
            Result.failure()
        } finally {
            dir.deleteRecursively()
        }
    }

    /** Online first; then the user's choice (or on-device in the background, photos only). Null = failed/cancelled. */
    private suspend fun read(facts: String, fancy: String, pages: List<Bitmap>, pdf: File?): Pair<MenuAnswer, AiSource>? {
        val canLocal = pdf == null && pages.isNotEmpty()
        var useOnline = pipeline.canUseOnline()
        var reason: String = if (useOnline) "" else pipeline.offlineReason()
        while (true) {
            if (useOnline) {
                try {
                    var model: String? = null
                    progress(if (pages.size > 1) "Reading ${pages.size} pages…" else "Reading the menu…", null)
                    val files = pdf?.let { listOf(GeminiClient.InlineFile("application/pdf", withContext(Dispatchers.IO) { it.readBytes() })) }.orEmpty()
                    val raw = pipeline.menuOnline(FoodPrompts.menuOnline(facts, fancy), pages, files, onModel = { model = it }) { msg ->
                        jobs.setProgress(msg, AiSource.online(model))
                    }
                    val parsed = FoodJsonParser.parseMenu(raw)
                    if (parsed == null) { fail("The AI couldn't make out a menu there. Try a sharper photo, or the PDF."); return null }
                    return parsed to AiSource.online(model)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    reason = if (e is GeminiQuotaException) "Daily free quota reached" else e.message ?: "Online request failed"
                    useOnline = false
                }
            }
            if (!useOnline) {
                if (pipeline.isOnlineAiEnabled() || !canLocal) {
                    when (jobs.awaitFallbackChoice(reason.ifBlank { "Online AI isn't available" }, canLocal)) {
                        FallbackChoice.RETRY_ONLINE -> { useOnline = pipeline.canUseOnline(); if (!useOnline) reason = pipeline.offlineReason(); continue }
                        FallbackChoice.CANCEL -> throw MenuCancelledException()
                        FallbackChoice.USE_ON_DEVICE -> if (!canLocal) throw MenuCancelledException()
                    }
                }
                return readOnDevice(facts, fancy, pages)
            }
        }
    }

    /** Page by page on the phone; the pages' dishes merged, one pick per kind. */
    private suspend fun readOnDevice(facts: String, fancy: String, pages: List<Bitmap>): Pair<MenuAnswer, AiSource>? {
        val answers = pages.mapIndexedNotNull { i, page ->
            progress("Reading page ${i + 1} of ${pages.size} on your phone — this takes a while…", AiSource.offline())
            pipeline.menuLocalPage(FoodPrompts.menu(facts, fancy), page)?.let { FoodJsonParser.parseMenu(it) }
        }
        if (answers.isEmpty()) { fail("Your phone's AI couldn't read this menu. Try again online."); return null }
        val merged = MenuAnswer(
            restaurant = answers.firstOrNull { it.restaurant.isNotBlank() }?.restaurant.orEmpty(),
            dishes = answers.flatMap { it.dishes }.distinctBy { it.name.lowercase() },
            picks = answers.flatMap { it.picks }.distinctBy { it.category }.take(3)
        )
        return merged to AiSource.offline()
    }

    private suspend fun today(builder: PlannerContextBuilder): MenuChecks.Today {
        val settings = entry.settingsRepository()
        val room = builder.limitRoomToday()
        val kinds = room.keys
        val classifier = entry.dietaryClassifier()
        val f = settings.fastingSchedule.value
        val now = java.time.LocalTime.now().let { it.hour * 60 + it.minute }
        return MenuChecks.Today(
            kcalLeft = builder.kcalLeftToday(),
            allergies = settings.foodProfile.value.allAllergies,
            limitRoom = room.mapKeys { it.key.id },
            limitTags = { name -> if (kinds.isEmpty()) emptySet() else classifier.quickTags(listOf(name), kinds).first().map { it.id }.toSet() },
            fastingNote = if (f.enabled && !f.isEatingAt(now)) "after your fast opens at ${fastingClockLabel(f.eatStartMin)}" else null
        )
    }

    private suspend fun progress(message: String, source: AiSource?) {
        jobs.setProgress(message, source)
        runCatching { setForeground(foregroundInfo(MenuNotifications.progress(applicationContext, message))) }
    }

    private fun fail(message: String) {
        jobs.setFailed(message)
        MenuNotifications.postFailed(applicationContext)
    }

    private fun foregroundInfo(notification: Notification): ForegroundInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(MenuNotifications.NOTIF_PROGRESS, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else ForegroundInfo(MenuNotifications.NOTIF_PROGRESS, notification)

    companion object {
        const val KEY_DIR = "dir"
        const val KEY_FANCY = "fancy"
        const val UNIQUE_NAME = "menu_scan"
    }
}

object MenuNotifications {
    private const val CHANNEL = "menu_scan"
    const val NOTIF_PROGRESS = 4225
    private const val NOTIF_DONE = 4226

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = context.getSystemService(NotificationManager::class.java)
        if (mgr.getNotificationChannel(CHANNEL) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(CHANNEL, "What should I order?", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Reading a menu and the coach's picks"
                    setShowBadge(false)
                }
            )
        }
    }

    fun progress(context: Context, message: String): Notification =
        NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Reading the menu…")
            .setContentText(message)
            .setContentIntent(open(context, Screen.Coach.route))
            .setProgress(0, 0, true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

    fun postDone(context: Context, scanId: Long, picks: Int) = notify(
        context,
        NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(if (picks == 0) "Your menu is read" else "Your coach's picks are ready")
            .setContentText(if (picks == 1) "1 pick — tap to see it" else "$picks picks — tap to see them")
            .setContentIntent(open(context, Screen.MenuResult.buildRoute(scanId)))
            .setAutoCancel(true)
            .build()
    )

    fun postFailed(context: Context) = notify(
        context,
        NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("Couldn't read the menu")
            .setContentText("Open FitPal to try again")
            .setContentIntent(open(context, Screen.Coach.route))
            .setAutoCancel(true)
            .build()
    )

    private fun notify(context: Context, notification: Notification) {
        runCatching { NotificationManagerCompat.from(context).notify(NOTIF_DONE, notification) }
    }

    private fun open(context: Context, route: String): PendingIntent {
        val intent = Intent(context, FitPalActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            putExtra(FitPalActivity.EXTRA_NAV_ROUTE, route)
        }
        return PendingIntent.getActivity(context, route.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
