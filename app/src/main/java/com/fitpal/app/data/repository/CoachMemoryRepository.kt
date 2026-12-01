package com.fitpal.app.data.repository

import com.fitpal.app.data.local.dao.CoachMemoryDao
import com.fitpal.app.data.local.entity.CoachMemoryEntity
import com.fitpal.app.domain.model.CoachMemoryParser
import com.fitpal.app.domain.model.CoachReason
import com.fitpal.app.domain.model.WorkStatus
import com.fitpal.app.domain.model.MemoryDiff
import com.fitpal.app.domain.model.MemoryLine
import com.fitpal.app.domain.model.MemorySection
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What the AI coach knows about the user (the 17 Nov review, #2). The coach changes it only through
 * [apply] (a diff read off an overview's `MEMORY:` line); the user edits it on the Coach tab's
 * "What your coach knows" page, and every line they touch becomes theirs ([MemoryLine.mine]).
 */
@Singleton
class CoachMemoryRepository @Inject constructor(
    private val dao: CoachMemoryDao,
    private val settings: SettingsRepository
) {
    val lines: Flow<List<MemoryLine>> = dao.observeAll().map { rows -> rows.mapNotNull { it.toLine() } }

    suspend fun current(): List<MemoryLine> = dao.getAll().mapNotNull { it.toLine() }

    /**
     * Apply the coach's changes from one overview, and mark the answers it was shown as taken in
     * ([foldedAt] = when that overview started). Lines the user wrote are never changed (the parser
     * already dropped any such change).
     */
    suspend fun apply(diff: MemoryDiff, foldedAt: Long) {
        val now = System.currentTimeMillis()
        val rows = dao.getAll().associateBy { it.id }
        diff.remove.forEach { id -> if (rows[id]?.mine == false) dao.delete(id) }
        diff.update.forEach { (id, text) ->
            rows[id]?.takeIf { !it.mine }?.let { dao.update(it.copy(text = text, updatedAt = now)) }
        }
        // The loop (docs/redesign/19 §3): approach and status move on any working line, the reason only when the
        // user didn't set it (the parser checked; checked again here against the row as it is now).
        diff.work.forEach { (id, w) ->
            val row = dao.getAll().firstOrNull { it.id == id } ?: return@forEach
            if (row.section != MemorySection.WORKING.id) return@forEach
            dao.update(row.copy(
                reason = if (w.reason != null && !row.reasonMine) w.reason.id else row.reason,
                approach = w.approach ?: row.approach,
                status = w.status?.id ?: row.status,
                updatedAt = now
            ))
        }
        if (diff.add.isNotEmpty()) {
            dao.insertAll(diff.add.map {
                CoachMemoryEntity(
                    section = it.section.id, text = it.text, sourceDate = it.date,
                    reason = it.reason?.id, approach = it.approach, status = it.status?.id,
                    createdAt = now, updatedAt = now
                )
            })
        }
        // A dropped approach stays visible for two weeks, then goes (the user's own lines stay until they remove them).
        dao.getAll().filter { it.section == MemorySection.WORKING.id && it.status == WorkStatus.DROPPED.id && !it.mine && it.updatedAt < now - DROPPED_KEEP_MS }
            .forEach { dao.delete(it.id) }
        settings.setMemoryFoldedAt(foldedAt)
        // The old one-paragraph habit notes have been folded in; the memory replaces them.
        if (settings.habitSummary.value.isNotBlank()) settings.setHabitSummary("")
    }

    /** "+ Add something yourself": a line of the user's own, dated today (a working line with its why and approach). */
    suspend fun add(section: MemorySection, text: String, work: WorkFields? = null) {
        val clean = text.trim().take(CoachMemoryParser.MAX_LINE)
        if (clean.isEmpty()) return
        val w = work?.takeIf { section == MemorySection.WORKING }
        dao.insert(CoachMemoryEntity(
            section = section.id, text = clean, sourceDate = LocalDate.now().toString(), mine = true,
            reason = w?.let { (it.reason ?: CoachReason.UNKNOWN).id }, approach = w?.approach?.trim()?.take(CoachMemoryParser.MAX_APPROACH)?.ifEmpty { null },
            status = w?.let { (it.status ?: WorkStatus.TRYING).id }, reasonMine = w?.reason != null
        ))
    }

    /** What the user can set on a working line: why, what they're trying, how it's going. */
    data class WorkFields(val reason: CoachReason?, val approach: String?, val status: WorkStatus?)

    /**
     * Edit a working line: its words become the user's own (the coach won't rewrite them); a reason they pick
     * becomes theirs too. Approach and status stay open to the coach — that's the loop.
     */
    suspend fun editWork(id: Long, text: String, work: WorkFields) {
        val clean = text.trim().take(CoachMemoryParser.MAX_LINE)
        if (clean.isEmpty()) return
        val row = dao.getAll().firstOrNull { it.id == id } ?: return
        val reasonChanged = work.reason != null && work.reason.id != row.reason
        dao.update(row.copy(
            text = clean, mine = row.mine || clean != row.text,
            reason = work.reason?.id ?: row.reason,
            reasonMine = row.reasonMine || reasonChanged,
            approach = work.approach?.trim()?.take(CoachMemoryParser.MAX_APPROACH)?.ifEmpty { null },
            status = work.status?.id ?: row.status,
            updatedAt = System.currentTimeMillis()
        ))
    }

    /** Edit a line's words — it becomes the user's own, so the coach won't rewrite it. */
    suspend fun edit(id: Long, text: String) {
        val clean = text.trim().take(CoachMemoryParser.MAX_LINE)
        if (clean.isEmpty()) return
        val row = dao.getAll().firstOrNull { it.id == id } ?: return
        dao.update(row.copy(text = clean, mine = true, updatedAt = System.currentTimeMillis()))
    }

    suspend fun remove(id: Long) = dao.delete(id)

    /** Put a removed line back (Undo). */
    suspend fun restore(line: MemoryLine) {
        dao.insert(CoachMemoryEntity(
            section = line.section.id, text = line.text, sourceDate = line.sourceDate, mine = line.mine,
            reason = line.reason?.id, approach = line.approach, status = line.status?.id, reasonMine = line.reasonMine
        ))
    }

    private fun CoachMemoryEntity.toLine(): MemoryLine? =
        MemorySection.of(section)?.let {
            MemoryLine(
                id, it, text, sourceDate, mine,
                reason = CoachReason.of(reason), approach = approach, status = WorkStatus.of(status), reasonMine = reasonMine
            )
        }

    private companion object {
        const val DROPPED_KEEP_MS = 14L * 24 * 60 * 60 * 1000
    }
}
