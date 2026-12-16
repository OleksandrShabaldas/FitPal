package com.fitpal.app.data.repository

import com.fitpal.app.data.local.dao.ContextNoteDao
import com.fitpal.app.data.local.entity.ContextNoteEntity
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stores the user's answers to the AI coach's per-period check-in questions, and reads them back
 * so later reviews remember the context (a family dinner, a stressful week) the numbers can't show.
 */
@Singleton
class ContextNoteRepository @Inject constructor(
    private val contextNoteDao: ContextNoteDao,
    private val habits: HabitRepository
) {
    /** Record an answer (or "skipped"). */
    suspend fun save(date: String, period: String, question: String, answer: String) {
        contextNoteDao.insert(
            ContextNoteEntity(date = date, period = period, question = question, answer = answer)
        )
    }

    /** The answer already given for this period+date, if any — so the screen doesn't re-ask. */
    suspend fun getForPeriod(period: String, date: String): ContextNoteEntity? =
        contextNoteDao.getForPeriod(period, date)

    /** Recent real check-in answers (newest first) since [sinceDate], for feeding into a review. */
    suspend fun getRecentAnswers(sinceDate: String, limit: Int = 10): List<ContextNoteEntity> =
        contextNoteDao.getRecentAnswers(sinceDate, limit)

    /**
     * Record the user's answer to the coach's end-of-overview question. Stored against that overview
     * ([period] + [periodKey]) so the next overview can read "you asked X, they said Y". Answering
     * again just adds a newer row; the latest one wins.
     */
    /** A snack pause's outcome (spec 21), dated today: "Hunger 2 of 5 · not now". */
    suspend fun saveSnackPause(hunger: Int?, hadIt: Boolean) {
        val time = java.time.LocalTime.now().let { com.fitpal.app.domain.ClockFormat.minuteOfDay(it.hour * 60 + it.minute) }
        contextNoteDao.insert(
            ContextNoteEntity(
                date = java.time.LocalDate.now().toString(), period = "daily",
                question = "Snack pause at $time: how hungry, and did you have it?",
                answer = listOfNotNull(hunger?.let { "Hunger $it of 5" }, if (hadIt) "had it" else "not now").joinToString(" · "),
                kind = ContextNoteEntity.KIND_SNACK_PAUSE
            )
        )
    }

    suspend fun saveFollowUp(period: String, periodKey: String, question: String, answer: String) {
        contextNoteDao.insert(
            ContextNoteEntity(
                date = periodKey, period = period, question = question, answer = answer,
                kind = ContextNoteEntity.KIND_FOLLOW_UP
            )
        )
        // The graduation question for "Your new habit" (spec 21): its answer can finish or stop the habit.
        runCatching { habits.onAnswer(periodKey, answer) }
    }

    /** Answers given after [sinceMillis] within the last [days] days, newest first (the coach memory's pending ones). */
    suspend fun answersSince(sinceMillis: Long, days: Long = 60, limit: Int = 40): List<ContextNoteEntity> =
        contextNoteDao.getAnswersSince(sinceMillis, java.time.LocalDate.now().minusDays(days).toString(), limit)

    /** The answer to an overview's end-of-overview question, if the user gave one. */
    suspend fun getFollowUp(period: String, periodKey: String): ContextNoteEntity? =
        contextNoteDao.getFollowUp(period, periodKey)
}
