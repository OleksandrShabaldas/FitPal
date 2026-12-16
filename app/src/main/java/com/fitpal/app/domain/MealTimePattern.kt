package com.fitpal.app.domain

import java.time.DayOfWeek
import java.time.LocalDate

/**
 * When someone is about to eat a meal, for the habit's before-the-meal nudge (spec 21) — judged **per weekday** (the
 * user's note: the same lunch can sit at different times on different days). Only a predictable weekday gets a nudge:
 * at least [MIN_SAMPLES] of that weekday in the last 4 weeks, and [SHARE] of them inside one [WINDOW]-minute window.
 * Pure and unit-tested.
 */
object MealTimePattern {
    const val MIN_SAMPLES = 3
    const val SHARE = 0.7f
    const val WINDOW = 60
    /** The nudge comes this long before the window opens. */
    const val LEAD = 10

    /**
     * The start (minute of day) of the window that holds most of [weekday]'s meals among [firstBites] (each date's
     * first minute of that meal, any weekday, last 4 weeks), or null when that weekday isn't predictable.
     */
    fun windowStart(firstBites: Map<LocalDate, Int>, weekday: DayOfWeek): Int? {
        val minutes = firstBites.filterKeys { it.dayOfWeek == weekday }.values.sorted()
        if (minutes.size < MIN_SAMPLES) return null
        var best = -1
        var bestCount = 0
        for (start in minutes) {
            val count = minutes.count { it in start..(start + WINDOW) }
            if (count > bestCount) { bestCount = count; best = start }
        }
        return if (bestCount >= MIN_SAMPLES && bestCount >= SHARE * minutes.size) best else null
    }

    /** The nudge's minute of day for [weekday], or null. */
    fun nudgeAt(firstBites: Map<LocalDate, Int>, weekday: DayOfWeek): Int? =
        windowStart(firstBites, weekday)?.let { (it - LEAD).coerceAtLeast(0) }
}
