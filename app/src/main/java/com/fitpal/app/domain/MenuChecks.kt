package com.fitpal.app.domain

import com.fitpal.app.domain.model.MenuAnswer
import com.fitpal.app.domain.model.MenuPick

/**
 * The menu picks are checked in code before they're shown (spec 20 §4) — the AI is told all of this, but isn't trusted
 * with it. Pure and unit-tested.
 *
 *  - an allergen in the dish's name or description → dropped;
 *  - it would take a food limit over its cap today → dropped;
 *  - over what's left of today's budget → dropped, unless no pick fits, then the closest one stays and the answer says
 *    nothing fits;
 *  - inside a fast right now → kept, with a note saying when the window opens.
 * At most three, one per kind.
 */
object MenuChecks {

    data class Today(
        /** Calories left today (Home's budget minus what's eaten); null = unknown (no weight yet). */
        val kcalLeft: Float?,
        val allergies: Set<String>,
        /** Per enabled food limit: calories still allowed today (cap − counted). */
        val limitRoom: Map<String, Float>,
        /** Which limits a dish name would count toward (the classifier's quick tags), by limit id. */
        val limitTags: (String) -> Set<String>,
        /** "after your fast opens at 12:00" while fasting now; null otherwise. */
        val fastingNote: String?
    )

    fun apply(answer: MenuAnswer, today: Today): MenuAnswer {
        val byName = answer.dishes.associateBy { it.name.trim().lowercase() }
        val safe = answer.picks
            .distinctBy { it.category }
            .filter { pick ->
                val dish = byName[pick.dish.trim().lowercase()]
                val text = listOfNotNull(pick.dish, dish?.description).joinToString(" ")
                Allergens.found(listOf(text), today.allergies).isEmpty()
            }
            .filter { pick ->
                today.limitTags(pick.dish).none { id -> today.limitRoom[id]?.let { room -> pick.kcal > room } == true }
            }
        val left = today.kcalLeft
        val fitting = if (left == null) safe else safe.filter { it.kcal <= left }
        val nothingFits = left != null && fitting.isEmpty() && safe.isNotEmpty()
        val shown = (if (nothingFits) listOf(safe.minBy { it.kcal }) else fitting).take(3)
            .map { p -> if (today.fastingNote != null) p.copy(note = today.fastingNote) else p }
        return answer.copy(picks = shown, nothingFits = nothingFits)
    }

    /** How the day looks after this pick: calories left once it's eaten, or null when unknown. */
    fun leftAfter(pick: MenuPick, kcalLeft: Float?): Float? = kcalLeft?.let { it - pick.kcal }
}
