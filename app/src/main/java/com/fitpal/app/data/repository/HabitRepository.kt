package com.fitpal.app.data.repository

import com.fitpal.app.data.local.dao.HabitDao
import com.fitpal.app.data.local.dao.MealLogDao
import com.fitpal.app.data.local.entity.HabitEntity
import com.fitpal.app.domain.DietaryTally
import com.fitpal.app.domain.HabitProgress
import com.fitpal.app.domain.model.CueKind
import com.fitpal.app.domain.model.DietaryRuleKind
import com.fitpal.app.domain.model.HabitMeasure
import com.fitpal.app.domain.model.HabitParser
import com.fitpal.app.domain.model.HabitProposal
import com.fitpal.app.domain.model.HabitStatus
import com.fitpal.app.ml.AiSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * "Your new habit" (spec 21): one ACTIVE habit at most, one PROPOSED at most, and the BUILT ones ("Habits you've
 * built"). The coach proposes inside an overview (`HABIT:` line), the person starts / edits / dismisses; progress is
 * read from the logs ([HabitProgress]).
 */
@Singleton
class HabitRepository @Inject constructor(
    private val dao: HabitDao,
    private val mealLogDao: MealLogDao,
    private val settings: SettingsRepository,
    private val notifier: dagger.Lazy<com.fitpal.app.reminder.HabitNotifier>,
    private val watch: dagger.Lazy<com.fitpal.app.wear.WearStatsPublisher>,
    private val widgets: dagger.Lazy<com.fitpal.app.widget.WidgetUpdater>
) {
    /** A habit started, changed or ended: re-arm its notifications and refresh the watch tile. */
    private suspend fun changed() {
        notifier.get().reschedule()
        runCatching { watch.get().publishNow() }
        runCatching { if (widgets.get().hasAnyWidget()) widgets.get().updateAll() }
    }

    fun active(): Flow<HabitEntity?> = dao.observeLatest(HabitStatus.ACTIVE.name)
    fun proposed(): Flow<HabitEntity?> = dao.observeLatest(HabitStatus.PROPOSED.name)
    fun built(): Flow<List<HabitEntity>> = dao.observeAll(HabitStatus.BUILT.name)

    suspend fun activeNow(): HabitEntity? = dao.latest(HabitStatus.ACTIVE.name)
    suspend fun proposedNow(): HabitEntity? = dao.latest(HabitStatus.PROPOSED.name)

    fun next(): Flow<HabitEntity?> = dao.observeLatest(HabitStatus.NEXT.name)

    /**
     * Whether the coach may propose one now. "Not now" only dismisses that habit, never the others (spec 22, bug 5).
     * While one is running it's rare: nothing waiting in Up next, and none proposed in the last [QUIET_DAYS] days (the
     * overview adds the other half of the rule: only a [strong] pattern).
     */
    suspend fun canPropose(strong: Boolean = false): Boolean {
        if (proposedNow() != null) return false
        if (activeNow() == null) return true
        if (!strong || dao.latest(HabitStatus.NEXT.name) != null) return false
        return System.currentTimeMillis() - (dao.lastProposedAt() ?: 0L) >= QUIET_DAYS * 24 * 3600 * 1000
    }

    /** "Save for next": waits in Up next until the running habit ends. Nothing running → it simply starts. */
    suspend fun saveForNext(h: HabitEntity) {
        if (activeNow() == null) { start(h); return }
        dao.latest(HabitStatus.NEXT.name)?.takeIf { it.id != h.id }?.let { dao.update(it.copy(status = HabitStatus.DISMISSED.name, endedAt = System.currentTimeMillis())) }
        dao.update(h.copy(status = HabitStatus.NEXT.name))
    }

    /** The habits the coach must not propose again: built ones, and ones stopped or dismissed in the last 60 days. */
    suspend fun recentlyEnded(): List<HabitEntity> = dao.endedSince(System.currentTimeMillis() - 60L * 24 * 3600 * 1000)

    suspend fun saveProposal(p: HabitProposal, source: AiSource?): Long? {
        if (proposedNow() != null) return null
        return dao.insert(
            HabitEntity(
                text = p.text, short = p.short, reason = p.reason, reasonsJson = HabitParser.tipsToJson(p.reasons),
                cue = p.cue, cueKind = p.cueKind.name, why = p.why, tipsJson = HabitParser.tipsToJson(p.tips),
                meal = p.meal, measure = p.measure.encode(), status = HabitStatus.PROPOSED.name,
                source = source?.engine?.name, model = source?.model
            )
        )
    }

    /** Start (or save an edit of) a habit; the wording becomes "theirs" when they changed it. */
    suspend fun start(h: HabitEntity, text: String = h.text, reason: String = h.reason, cue: String = h.cue) {
        val active = activeNow()
        if (active != null && active.id != h.id) return
        dao.update(
            h.copy(
                text = text.trim().take(HabitParser.MAX_TEXT).ifEmpty { h.text },
                reason = reason.trim().take(HabitParser.MAX_REASON),
                cue = cue.trim().take(HabitParser.MAX_CUE),
                mineText = h.mineText || text.trim() != h.text,
                status = HabitStatus.ACTIVE.name,
                startedAt = h.startedAt ?: System.currentTimeMillis()
            )
        )
        changed()
    }

    suspend fun dismiss(h: HabitEntity) = end(h, HabitStatus.DISMISSED)
    suspend fun stop(h: HabitEntity) = end(h, HabitStatus.STOPPED)
    suspend fun build(h: HabitEntity) = end(h, HabitStatus.BUILT)
    /** Undo of stop / build / dismiss: back as it was. */
    suspend fun restore(h: HabitEntity) {
        // Undoing the end of the running habit puts the one it let through back in Up next.
        if (h.status == HabitStatus.ACTIVE.name) proposedNow()?.let { dao.update(it.copy(status = HabitStatus.NEXT.name)) }
        dao.update(h); changed()
    }

    private suspend fun end(h: HabitEntity, status: HabitStatus) {
        dao.update(h.copy(status = status.name, endedAt = System.currentTimeMillis()))
        // The running habit ended: what waited in Up next is offered now.
        if (h.status == HabitStatus.ACTIVE.name && proposedNow() == null) {
            dao.latest(HabitStatus.NEXT.name)?.let { dao.update(it.copy(status = HabitStatus.PROPOSED.name, proposedAt = System.currentTimeMillis())) }
        }
        changed()
    }

    suspend fun setNotes(h: HabitEntity, notes: String) = dao.update(h.copy(notes = notes.take(500)))
    suspend fun setCueDone(h: HabitEntity, done: Boolean) = dao.update(h.copy(cueDone = done))
    suspend fun markGraduationAsked(h: HabitEntity, periodKey: String) = dao.update(h.copy(graduationAskedFor = periodKey))

    /**
     * The person answered an overview's question. If it was the graduation question for the active habit: "Yes…" →
     * built, "It's not working…" → stopped (the coach will try something else). "Not yet" keeps it going.
     */
    suspend fun onAnswer(periodKey: String, answer: String) {
        val h = activeNow() ?: return
        if (h.graduationAskedFor != periodKey) return
        val a = answer.trim().lowercase()
        when {
            a.startsWith("yes") -> build(h)
            a.contains("not working") -> stop(h)
            else -> dao.update(h.copy(graduationAskedFor = null))
        }
    }

    fun dayNumber(h: HabitEntity): Int {
        val start = h.startedAt ?: return 0
        val d = Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault()).toLocalDate()
        return (ChronoUnit.DAYS.between(d, LocalDate.now()) + 1).toInt().coerceAtLeast(1)
    }

    /** Progress since the habit started (up to today), read from the logs. */
    suspend fun progress(h: HabitEntity): HabitProgress.Summary {
        val zone = ZoneId.systemDefault()
        val from = Instant.ofEpochMilli(h.startedAt ?: System.currentTimeMillis()).atZone(zone).toLocalDate()
        val to = LocalDate.now()
        val measure = HabitMeasure.decode(h.measure)
        val rows = mealLogDao.getLoggedFoodsInRange(from.toString(), to.toString())
        val items = rows.mapNotNull { r ->
            val d = runCatching { LocalDate.parse(r.date) }.getOrNull() ?: return@mapNotNull null
            val t = Instant.ofEpochMilli(r.timestamp).atZone(zone).toLocalTime()
            HabitProgress.Item(d, r.mealLogId, r.mealType, r.name, r.calories, t.hour * 60 + t.minute, r.isDrink)
        }
        val totals = mealLogDao.getDailyNutritionRange(from.toString(), to.toString()).first().mapNotNull { r ->
            runCatching { LocalDate.parse(r.date) }.getOrNull()?.let { HabitProgress.DayTotals(it, r.protein, r.fiber) }
        }
        var limitKcal = emptyMap<LocalDate, Float>()
        var cap: Int? = null
        if (measure is HabitMeasure.LimitUnder) {
            val kind = DietaryRuleKind.entries.firstOrNull { it.id == measure.limit }
            if (kind != null) {
                cap = settings.dietaryRules.value.firstOrNull { it.kind == kind }?.dailyLimitKcal
                limitKcal = mealLogDao.getTaggedItemsInRange(from.toString(), to.toString(), kind.likePattern).first()
                    .groupBy { row -> row.date }
                    .mapNotNull { (date, list) ->
                        runCatching { LocalDate.parse(date) }.getOrNull()?.let { it to DietaryTally.countedKcal(list.map { r -> r.item }, kind) }
                    }.toMap()
            }
        }
        return HabitProgress.days(measure, from, to, items, totals, limitKcal, cap)
    }

    /**
     * What the coach and the other features are told about the active habit (spec 21 "Features follow the habit"),
     * or null when there's none.
     */
    suspend fun promptBlock(): String? {
        val h = activeNow() ?: return null
        val measure = HabitMeasure.decode(h.measure)
        val p = progress(h)
        return buildString {
            appendLine("THEIR NEW HABIT (fact; day ${dayNumber(h)}, one habit at a time): \"${h.text}\"" +
                (if (h.reason.isNotBlank()) " — because: ${h.reason}" else ""))
            HabitProgress.line(measure, p)?.let { appendLine("- So far, from their logs: $it") }
            if (h.notes.isNotBlank()) appendLine("- Their own notes on it: ${h.notes.trim()}")
            append("- Where it applies (the habit's meal: ${h.meal}), suggest things that make it easy; never contradict it.")
        }
    }

    companion object {
        /** Days between suggestions while a habit is running. */
        const val QUIET_DAYS = 7L

        fun cueKind(h: HabitEntity): CueKind = CueKind.from(h.cueKind)
    }
}
