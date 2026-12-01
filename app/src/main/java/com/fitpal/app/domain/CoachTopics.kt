package com.fitpal.app.domain

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What the coach has been saying, and whether it's working (2.19, docs/redesign/19 §4). Counts which topics the
 * last overviews' FOCUS / WATCH lines touched and, where the app can measure the topic, compares the week before it
 * was first raised with the latest week. Pure (unit-tested); the result is handed to the prompt as fact, so the coach
 * stops repeating advice that isn't moving anything and stops explaining what it has already explained.
 */
object CoachTopics {

    enum class Topic(val label: String, val words: List<String>) {
        PROTEIN("Protein", listOf("protein")),
        FIBRE("Fibre", listOf("fibre", "fiber", "vegetables", "veggies", "whole grain", "wholegrain", "legumes")),
        FAT("Fat", listOf("fat", "fats", "fried", "oily", "greasy")),
        CALORIES("Calories / portions", listOf("portion", "portions", "calorie budget", "over budget", "over your budget", "oversized", "large meal", "big meal", "calorie-dense", "calorie dense")),
        LATE("Late eating", listOf("late", "late-night", "evening eating", "after dinner", "before bed", "bedtime")),
        SNACKING("Snacking", listOf("snack", "snacks", "snacking", "grazing")),
        FASTING("Fasting", listOf("fast", "fasting", "eating window")),
        SUGAR("Sugar / treats", listOf("sugar", "sugary", "dessert", "desserts", "sweets", "treat", "treats")),
        WATER("Water", listOf("water", "hydration", "hydrated"));

        fun matches(text: String): Boolean = TextMatch.containsAny(text, words)
    }

    /** One earlier overview's advice: the day it covers (its period's last day) and its FOCUS + WATCH lines. */
    data class Advice(val date: LocalDate, val text: String)

    /** One day's measurable facts. Null = not known that day (it's left out of the average). */
    data class DayFacts(
        val date: LocalDate,
        val protein: Float? = null,
        val fibre: Float? = null,
        val fat: Float? = null,
        val overBudget: Boolean? = null,
        val lateMeals: Int? = null,
        val snacks: Int? = null,
        val fastBroken: Boolean? = null
    )

    data class Targets(val protein: Int = 0, val fibre: Int = 0, val fat: Int = 0)

    enum class Verdict { MOVING, NOT_MOVING, ON_TARGET, COUNT_ONLY }

    data class Raised(
        val topic: Topic,
        val times: Int,
        val outOf: Int,
        val firstRaised: LocalDate,
        /** The metric the week before it was first raised, and the latest week; null when it can't be measured. */
        val before: Float? = null,
        val recent: Float? = null,
        val unit: String = "",
        val target: Int? = null,
        val verdict: Verdict = Verdict.COUNT_ONLY
    )

    /** How many earlier overviews are looked at. */
    const val WINDOW = 10

    /** A topic needs this many mentions to be reported. */
    const val MIN_TIMES = 2

    /** A topic raised this often without moving means the approach failed (the prompt's rule). */
    const val FAILED_AFTER = 3

    /**
     * The topics raised [MIN_TIMES]+ times in [advice] (newest first; only the first [WINDOW] count), each with its
     * metric before it was first raised vs the 7 days up to [today], from [days].
     */
    fun raised(advice: List<Advice>, days: List<DayFacts>, targets: Targets, today: LocalDate): List<Raised> {
        val recentAdvice = advice.take(WINDOW)
        if (recentAdvice.isEmpty()) return emptyList()
        return Topic.entries.mapNotNull { topic ->
            val hits = recentAdvice.filter { topic.matches(it.text) }
            if (hits.size < MIN_TIMES) return@mapNotNull null
            val first = hits.minOf { it.date }
            val beforeDays = days.filter { !it.date.isBefore(first.minusDays(7)) && it.date.isBefore(first) }
            val recentDays = days.filter { it.date.isAfter(today.minusDays(7)) && !it.date.isAfter(today) }
            measure(topic, beforeDays, recentDays, targets, Raised(topic, hits.size, recentAdvice.size, first))
        }.sortedByDescending { it.times }
    }

    private fun measure(topic: Topic, before: List<DayFacts>, recent: List<DayFacts>, t: Targets, base: Raised): Raised {
        fun avg(list: List<DayFacts>, pick: (DayFacts) -> Float?): Float? =
            list.mapNotNull(pick).takeIf { it.isNotEmpty() }?.average()?.toFloat()
        fun share(list: List<DayFacts>, pick: (DayFacts) -> Boolean?): Float? =
            list.mapNotNull(pick).takeIf { it.isNotEmpty() }?.let { v -> v.count { it } * 100f / v.size }
        return when (topic) {
            Topic.PROTEIN -> towards(base, avg(before) { it.protein }, avg(recent) { it.protein }, "g a day", t.protein, higherIsBetter = true)
            Topic.FIBRE -> towards(base, avg(before) { it.fibre }, avg(recent) { it.fibre }, "g a day", t.fibre, higherIsBetter = true)
            Topic.FAT -> towards(base, avg(before) { it.fat }, avg(recent) { it.fat }, "g a day", t.fat, higherIsBetter = false)
            Topic.CALORIES -> lower(base, share(before) { it.overBudget }, share(recent) { it.overBudget }, "% of days over budget")
            Topic.LATE -> lower(base, avg(before) { it.lateMeals?.toFloat() }, avg(recent) { it.lateMeals?.toFloat() }, "late meals a day")
            Topic.SNACKING -> lower(base, avg(before) { it.snacks?.toFloat() }, avg(recent) { it.snacks?.toFloat() }, "snacks a day")
            Topic.FASTING -> lower(base, share(before) { it.fastBroken }, share(recent) { it.fastBroken }, "% of days the fast broke")
            else -> base
        }
    }

    /** A metric with a target: moving when the latest week closed at least a tenth of the gap it started with. */
    private fun towards(base: Raised, before: Float?, recent: Float?, unit: String, target: Int, higherIsBetter: Boolean): Raised {
        if (before == null || recent == null) return base.copy(before = before, recent = recent, unit = unit, target = target.takeIf { it > 0 })
        val withTarget = base.copy(before = before, recent = recent, unit = unit, target = target.takeIf { it > 0 })
        if (target <= 0) return lower(base, before, recent, unit, higherIsBetter)
        val gapBefore = if (higherIsBetter) target - before else before - target
        val gapNow = if (higherIsBetter) target - recent else recent - target
        val verdict = when {
            gapNow <= 0f -> Verdict.ON_TARGET
            gapBefore <= 0f -> Verdict.NOT_MOVING            // was on target, slipped
            gapBefore - gapNow >= gapBefore * 0.10f -> Verdict.MOVING
            else -> Verdict.NOT_MOVING
        }
        return withTarget.copy(verdict = verdict)
    }

    /** A metric without a target, where less is better (or more, with [higherIsBetter]): moving on a 10 % change. */
    private fun lower(base: Raised, before: Float?, recent: Float?, unit: String, higherIsBetter: Boolean = false): Raised {
        if (before == null || recent == null) return base.copy(before = before, recent = recent, unit = unit)
        val better = if (higherIsBetter) recent - before else before - recent
        val verdict = when {
            !higherIsBetter && recent <= 0.05f -> Verdict.ON_TARGET
            better >= abs(before) * 0.10f && better > 0f -> Verdict.MOVING
            else -> Verdict.NOT_MOVING
        }
        return base.copy(before = before, recent = recent, unit = unit, verdict = verdict)
    }

    /** The block for the overview prompt; empty when nothing was raised twice. */
    fun promptBlock(raised: List<Raised>): String {
        if (raised.isEmpty()) return ""
        return buildString {
            appendLine("WHAT YOU'VE BEEN SAYING (computed from your last ${raised.first().outOf} overviews — fact, not a guess):")
            raised.forEach { r ->
                append("- ${r.topic.label.uppercase()}: in ${r.times} of ${r.outOf} (first ${r.firstRaised}).")
                if (r.before != null && r.recent != null) {
                    append(" ${fmt(r.before)} → ${fmt(r.recent)} ${r.unit} (the week before you first raised it → the last 7 days)")
                    r.target?.let { append(", target $it") }
                    append(".")
                }
                append(" " + when (r.verdict) {
                    Verdict.MOVING -> "MOVING."
                    Verdict.NOT_MOVING -> if (r.times >= FAILED_AFTER) "NOT MOVING — the approach so far hasn't worked." else "NOT MOVING."
                    Verdict.ON_TARGET -> "ON TARGET now."
                    Verdict.COUNT_ONLY -> "(can't be measured — judge it from the food log)."
                })
                appendLine()
            }
        }.trimEnd()
    }

    /** The short version for the meal coach's note: topic and verdict only. */
    fun shortBlock(raised: List<Raised>): String =
        if (raised.isEmpty()) "" else "ALREADY RAISED IN RECENT OVERVIEWS (don't explain these again): " +
            raised.joinToString("; ") { "${it.topic.label} (${it.times}×, ${it.verdict.name.lowercase().replace('_', ' ')})" }

    private fun fmt(v: Float): String = if (v >= 10f || v == v.roundToInt().toFloat()) v.roundToInt().toString() else "%.1f".format(v)
}
