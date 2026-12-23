package com.fitpal.app.domain.model

import com.fitpal.app.domain.DietaryTally

/*
 * "Combine with…" on a dish (spec 23): the AI split one bowl into several dishes, and this puts them back together.
 * Pure, used before logging (DetectedFood) and on logged meals (MealRepository.combineItems).
 */

/**
 * The combined dish's name, without the AI: the dish with the most calories, "with" the others — "Low-fat cottage
 * cheese with sour cream & chocolate dressing". A name that already has a "with" gets the rest after "&".
 */
fun combinedName(dishes: List<Pair<String, Float>>): String {
    val named = dishes.filter { it.first.isNotBlank() }
    val main = named.maxByOrNull { it.second }?.first?.trim() ?: return "Meal"
    // A brand or an abbreviation ("BBQ sauce") keeps its capitals; an ordinary word doesn't start one mid-name.
    fun inside(s: String): String = s.trim().let { if (it.length > 1 && it[1].isLowerCase()) it.replaceFirstChar { c -> c.lowercase() } else it }
    val rest = named.map { it.first.trim() }.toMutableList().apply { remove(main) }.map(::inside).distinct().filterNot { it.equals(main, ignoreCase = true) }
    if (rest.isEmpty()) return main
    val joined = if (rest.size == 1) rest[0] else rest.dropLast(1).joinToString(", ") + " & " + rest.last()
    return if (Regex("(?i)\\bwith\\b").containsMatchIn(main)) (if (rest.size == 1) "$main & $joined" else "$main, $joined") else "$main with $joined"
}

/** The dishes at [indices] as one, in the place of [into]; amounts, water, drink parts and choices all stay. Null when there's nothing to join. */
fun List<DetectedFood>.combine(into: Int, others: Collection<Int>): List<DetectedFood>? {
    val base = getOrNull(into) ?: return null
    val add = others.filter { it != into && it in indices }.distinct().sorted()
    if (add.isEmpty()) return null
    val all = listOf(base) + add.map { get(it) }
    val parts = all.flatMap { it.drinkAwareIngredients }
    val dish = base.copy(
        label = combinedName(all.map { it.label to it.totalCalories }),
        ingredients = parts,
        estimatedGrams = parts.sumOf { it.grams.toDouble() }.toFloat(),
        choices = all.flatMap { it.choices },
        isDrink = parts.isNotEmpty() && parts.all { it.isDrink },
        // Every weight already has its dish's amount in it, so the new dish is one of itself.
        servings = 1
    )
    return mapIndexedNotNull { i, f -> if (i == into) dish else if (i in add) null else f }
}

/** A meal that became one dish takes the name the user gave the whole meal, if they did. */
fun List<DetectedFood>.namedLike(mealName: String?): List<DetectedFood> =
    if (size == 1 && !mealName.isNullOrBlank()) listOf(first().copy(label = mealName)) else this

/** One dish's food-limit tags with its ingredient names, for [combineRules]. */
class RuledDish(val kinds: Set<DietaryRuleKind>, val parts: Map<DietaryRuleKind, Set<String>>, val ingredients: List<String>)

/**
 * The food-limit tags of a combined dish: every dish's, each counting only what counted before, so joining 200 kcal of
 * fries with 1,000 kcal of other food still counts 200. A kind with no entry counts the whole dish.
 */
fun combineRules(dishes: List<RuledDish>): Pair<Set<DietaryRuleKind>, Map<DietaryRuleKind, Set<String>>> {
    val kinds = dishes.flatMap { it.kinds }.toSet()
    val parts = kinds.mapNotNull { k ->
        if (dishes.all { k in it.kinds && it.parts[k].isNullOrEmpty() }) null
        else k to dishes.filter { k in it.kinds }.flatMap { d -> d.parts[k]?.takeIf { it.isNotEmpty() } ?: d.ingredients.map(DietaryTally::key) }.toSet()
    }.toMap()
    return kinds to parts
}
