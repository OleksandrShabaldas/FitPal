package com.fitpal.app.domain

import com.fitpal.app.domain.model.CoachMemoryParser
import com.fitpal.app.domain.model.CoachReason
import com.fitpal.app.domain.model.MemoryLine
import com.fitpal.app.domain.model.MemorySection
import com.fitpal.app.domain.model.WorkStatus
import com.fitpal.app.ml.ReviewText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The coaching loop (docs/redesign/19): working lines, what the coach keeps saying, question purposes. */
class CoachingLoopTest {

    private val today = LocalDate.parse("2026-12-01")

    private fun advice(daysAgo: Long, text: String) = CoachTopics.Advice(today.minusDays(daysAgo), text)

    @Test
    fun proteinRaisedOftenAndNotMovingIsReportedAsFailed() {
        val advice = (1L..9L).map { advice(it, "FOCUS: add protein at lunch, e.g. Greek yoghurt.") } + advice(10, "Drink more water.")
        val days = (0L..20L).map { CoachTopics.DayFacts(today.minusDays(it), protein = 100f) }
        val raised = CoachTopics.raised(advice, days, CoachTopics.Targets(protein = 153), today)
        val protein = raised.first { it.topic == CoachTopics.Topic.PROTEIN }
        assertEquals(9, protein.times)
        assertEquals(CoachTopics.Verdict.NOT_MOVING, protein.verdict)
        assertTrue(CoachTopics.promptBlock(raised).contains("the approach so far hasn't worked"))
        // Water was raised once: not reported.
        assertTrue(raised.none { it.topic == CoachTopics.Topic.WATER })
    }

    @Test
    fun closingAtLeastATenthOfTheGapIsMoving() {
        val advice = listOf(advice(1, "more fibre"), advice(5, "add vegetables"))
        val days = (0L..14L).map { d -> CoachTopics.DayFacts(today.minusDays(d), fibre = if (d < 7) 22f else 15f) }
        val fibre = CoachTopics.raised(advice, days, CoachTopics.Targets(fibre = 30), today).single { it.topic == CoachTopics.Topic.FIBRE }
        assertEquals(CoachTopics.Verdict.MOVING, fibre.verdict)
    }

    @Test
    fun wordsMatchWholeWordsOnly() {
        assertTrue(CoachTopics.Topic.FASTING.matches("Keep your fast until noon"))
        assertTrue(!CoachTopics.Topic.FASTING.matches("A bigger breakfast"))
        assertTrue(!CoachTopics.Topic.LATE.matches("dark chocolate"))
    }

    private val working = MemoryLine(
        7, MemorySection.WORKING, "Protein stays around 100 g", "2026-11-12", mine = true,
        reason = CoachReason.HABIT, approach = "protein first at lunch", status = WorkStatus.TRYING, reasonMine = true
    )

    @Test
    fun coachMovesApproachAndStatusButNotTheUsersReasonOrWords() {
        val raw = """{"update":[{"id":7,"text":"changed","reason":"knowledge","approach":"a protein snack at 16:00","status":"not helping"}]}"""
        val diff = CoachMemoryParser.parse(raw, listOf(working), "2026-12-01")!!
        assertTrue(diff.update.isEmpty())
        val w = diff.work.getValue(7)
        assertNull(w.reason)
        assertEquals("a protein snack at 16:00", w.approach)
        assertEquals(WorkStatus.NOT_HELPING, w.status)
    }

    @Test
    fun newWorkingLinesGetDefaultsAndAreCapped() {
        val six = (1L..6L).map { MemoryLine(it, MemorySection.WORKING, "Pattern $it", "2026-11-01", mine = false) }
        val raw = """{"add":[{"section":"working","text":"A seventh pattern","reason":"situation"}]}"""
        assertTrue(CoachMemoryParser.parse(raw, six, "2026-12-01")!!.add.isEmpty())
        val added = CoachMemoryParser.parse("""{"add":[{"section":"working","text":"Days out","reason":"oops"}]}""", emptyList(), "2026-12-01")!!.add.single()
        assertEquals(CoachReason.UNKNOWN, added.reason)
        assertEquals(WorkStatus.TRYING, added.status)
    }

    @Test
    fun theUsersWorkingLineCanNotBeRemoved() {
        assertTrue(CoachMemoryParser.parse("""{"remove":[7]}""", listOf(working), "2026-12-01")!!.remove.isEmpty())
    }

    @Test
    fun workingLinesShowTheirFieldsInThePrompt() {
        val block = CoachMemoryParser.promptBlock(listOf(working), withIds = true)
        assertTrue(block.contains("[7] (since 2026-11-12, their words) Protein stays around 100 g · why: habit (their words) · trying: protein first at lunch · status: trying"))
    }

    @Test
    fun questionPurposeIsReadAndHidden() {
        val parsed = ReviewText.parse("Prose.\nQUESTION (plan): Anything social coming up this week?\nANSWERS: Yes | No")
        assertEquals("plan", parsed.questionPurpose)
        assertEquals("Anything social coming up this week?", parsed.question)
        val old = ReviewText.parse("QUESTION: What happened at 9 PM?")
        assertNull(old.questionPurpose)
        assertEquals("What happened at 9 PM?", old.question)
    }
}
