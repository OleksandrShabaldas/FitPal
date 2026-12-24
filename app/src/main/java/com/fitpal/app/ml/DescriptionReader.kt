package com.fitpal.app.ml

import com.fitpal.app.domain.Condiments
import com.fitpal.app.domain.DescriptionCoverage
import com.fitpal.app.domain.model.DetectedFood
import com.fitpal.app.domain.model.combine
import com.fitpal.app.domain.model.combinedName
import kotlinx.coroutines.CancellationException

/** One food of a described meal and the user's own words it covers. */
data class SaidFood(val food: DetectedFood, val said: List<String>)

/** The AI's answer to a description: its foods, every food it noticed in the text, and the words that aren't food. */
data class DescribedMeal(val foods: List<SaidFood>, val parts: List<String> = emptyList(), val notFood: List<String> = emptyList())

/**
 * Turns a typed description into foods and makes sure nothing in it got lost, whichever engine answers ([ask]).
 * The first answer is compared with the text ([DescriptionCoverage]); what it left out is asked for on its own,
 * up to [rounds] times; and what's still unplaced is reported, so the screen can say so instead of hiding it.
 */
class DescriptionReader(
    private val rounds: Int,
    private val prompt: (String) -> String,
    /** Called with whatever couldn't be placed (empty when everything was). */
    private val onMissing: (List<String>) -> Unit = {},
    private val ask: suspend (prompt: String, followUp: Boolean) -> String
) {
    suspend fun read(text: String): List<DetectedFood> {
        val first = FoodJsonParser.parseDescription(ask(prompt(text), false))
        if (first.foods.isEmpty()) return emptyList()
        return finish(text, first.foods, missingIn(text, first))
    }

    /** "Look again": ask only for [missing], and add what comes back to the [foods] already on screen. */
    suspend fun lookAgain(text: String, foods: List<DetectedFood>, missing: List<String>): List<DetectedFood> =
        finish(text, foods.map { SaidFood(it, emptyList()) }, missing, foldFrom = foods.size)

    private suspend fun finish(text: String, start: List<SaidFood>, startMissing: List<String>, foldFrom: Int = 0): List<DetectedFood> {
        var foods = start
        var missing = startMissing
        for (round in 1..rounds) {
            if (missing.isEmpty()) break
            val answer = try {
                FoodJsonParser.parseDescription(ask(FoodPrompts.describeMissing(text, missing, foods.map { it.food }, prompt), true))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                break // The foods found so far are still good; the rest is reported below.
            }
            val added = answer.foods.filter { new -> foods.none { it.food.label.equals(new.food.label, ignoreCase = true) } }
            val left = stillMissing(missing, answer)
            foods = foods + added
            if (left.size == missing.size && added.isEmpty()) break
            missing = left
        }
        onMissing(missing)
        return foldSauces(text, foods, foldFrom)
    }

    companion object {
        /** What of [text] the first [answer] doesn't account for. */
        internal fun missingIn(text: String, answer: DescribedMeal): List<String> {
            val segments = DescriptionCoverage.segments(text)
            val pieces = DescriptionCoverage.pieces(text).size
            // An answer that never says what covers what (a small model): enough dishes, or one bowl with enough
            // items, is taken as complete; anything shorter is checked by name.
            if (answer.foods.all { it.said.isEmpty() } && answer.parts.isEmpty()) {
                val only = answer.foods.singleOrNull()?.food
                if (answer.foods.size >= pieces || (only != null && only.ingredients.size >= pieces)) return emptyList()
            }
            val evidence = evidence(answer)
            val missing = DescriptionCoverage.missing(segments, evidence)
            // Foods the model itself noticed but never returned, for text without commas.
            val noticed = DescriptionCoverage.missing(answer.parts, evidence)
                .filter { DescriptionCoverage.missing(listOf(it), missing).isNotEmpty() }
            return (missing + noticed).distinct()
        }

        /** What of [asked] a follow-up [answer] left open. */
        internal fun stillMissing(asked: List<String>, answer: DescribedMeal): List<String> =
            if (answer.foods.isNotEmpty() && answer.foods.all { it.said.isEmpty() } && answer.foods.size >= asked.size) emptyList()
            else DescriptionCoverage.missing(asked, evidence(answer))

        /**
         * The phrases an answer accounts for. A food that claims more pieces of the text than it has items (one dish
         * "covering" the whole description) isn't believed: only its own names count.
         */
        private fun evidence(answer: DescribedMeal): List<String> = answer.notFood + answer.foods.flatMap { (food, said) ->
            // "Chicken with rice" needs both items; a drink ("coffee with milk") is one item either way.
            val claimed = said.flatMap(if (food.isDrink) DescriptionCoverage::pieces else DescriptionCoverage::segments).size
            if (said.isNotEmpty() && claimed <= food.ingredients.size) said else listOf(food.label) + food.ingredients.map { it.name }
        }

        /**
         * A sauce is part of the dish it came with ("шашлык с аджыкой" is one dish), also when the AI returned it on
         * its own: it joins the dish from the same piece of the text, else the meal's only dish. With several dishes
         * and nothing to tell which, or beside a drink ("tea with honey"), it stays as it is.
         */
        internal fun foldSauces(text: String, foods: List<SaidFood>, from: Int = 0): List<DetectedFood> {
            val pieces = DescriptionCoverage.pieces(text)
            fun isSauce(f: SaidFood) = !f.food.isDrink && f.food.ingredients.size == 1 && Condiments.isCondiment(f.food.label)
            var out = foods
            foods.filterIndexed { i, f -> i >= from && isSauce(f) }.forEach { sauce ->
                val hosts = out.filter { !it.food.isDrink && !isSauce(it) }
                val piece = DescriptionCoverage.pieceOf(pieces, sauce.said)
                val beside = if (piece < 0) emptyList() else out.filter { it !== sauce && DescriptionCoverage.pieceOf(pieces, it.said) == piece }
                val host = beside.firstOrNull { it in hosts } ?: hosts.singleOrNull()?.takeIf { beside.isEmpty() } ?: return@forEach
                val into = out.indexOfFirst { it === host }
                val at = out.indexOfFirst { it === sauce }
                val joined = listOf(host.food, sauce.food).combine(0, listOf(1))?.single() ?: return@forEach
                // Named after the dish, even when the sauce has more calories; not twice if the name has it already.
                val label = if (host.food.label.contains(sauce.food.label, ignoreCase = true)) host.food.label
                    else combinedName(listOf(host.food.label to 2f, sauce.food.label to 1f))
                out = out.mapIndexedNotNull { i, f ->
                    when (i) {
                        into -> SaidFood(joined.copy(label = label), host.said + sauce.said)
                        at -> null
                        else -> f
                    }
                }
            }
            return out.map { it.food }
        }
    }
}
