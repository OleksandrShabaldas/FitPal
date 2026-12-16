package com.fitpal.app.data.repository

import com.fitpal.app.data.local.entity.UsdaFoodEntity
import kotlin.math.abs
import kotlin.math.max

/**
 * Food search results made readable (the 16 Dec review, #5). Pure, so it's unit-tested
 * (`FoodResultsTest`). Three jobs, in [tidy]:
 * - **Hide the empty**: a database product with no calories and no macros at all is missing data, not a food
 *   (a drink keeps its 0: water, diet soda).
 * - **Merge duplicates**: the same product saved once per pack size or source ("Fanta Grape Soda Can, 12 fl oz"
 *   / "…, 16 fl oz") shows once — same words once sizes, packs and a trailing "(brand)" are set aside, and
 *   calories within 5 %. The kept row is the most complete one, from the best source.
 * - **Tidy names**: a name in capitals ("FANTA, SODA, ORANGE") is shown in sentence case ("Fanta, soda, orange").
 * The order is the caller's (closeness to the query); [sourceRank] and [incomplete] are its tie-breaks.
 */
object FoodResults {

    /** Basic and USDA generic foods first, then Open Food Facts (European products), then US branded. */
    fun sourceRank(food: UsdaFoodEntity): Int = when (food.foodCategory) {
        "Open Food Facts" -> 1
        "Branded" -> 2
        else -> 0
    }

    /** 1 when the row has gaps (no calories, or no macros at all) — complete rows go first. */
    fun incomplete(food: UsdaFoodEntity): Int =
        if (food.caloriesPer100g <= 0f && !food.isDrink) 1
        else if (food.proteinPer100g <= 0f && food.fatPer100g <= 0f && food.carbsPer100g <= 0f && food.caloriesPer100g > 0f) 1
        else 0

    fun isEmpty(food: UsdaFoodEntity): Boolean =
        sourceRank(food) > 0 && !food.isDrink && food.caloriesPer100g <= 0f &&
            food.proteinPer100g <= 0f && food.fatPer100g <= 0f && food.carbsPer100g <= 0f

    fun tidy(results: List<UsdaFoodEntity>, limit: Int): List<UsdaFoodEntity> {
        val groups = ArrayList<MutableList<UsdaFoodEntity>>()
        val keys = ArrayList<String>()
        for (food in results) {
            if (isEmpty(food)) continue
            val key = mergeKey(food.description)
            val at = keys.indices.firstOrNull { i -> keys[i] == key && sameEnergy(groups[i].first(), food) }
            if (at != null) groups[at].add(food) else { keys.add(key); groups.add(mutableListOf(food)) }
        }
        return groups.take(limit).map { g ->
            val best = g.minWith(compareBy<UsdaFoodEntity>({ incomplete(it) }, { sourceRank(it) }, { it.description.length }))
            best.copy(description = displayName(best.description))
        }
    }

    // ---- Names ----

    private val SIZE = Regex("""\b\d+(?:[.,]\d+)?\s*(?:fl\.?\s*oz|oz|ml|cl|dl|l|ltr|litre|liter|g|kg|lb|lbs|pack|pk|ct|x)\b""", RegexOption.IGNORE_CASE)
    private val PACK_WORDS = setOf("can", "cans", "bottle", "bottles", "pack", "multipack", "carton", "box", "jar", "pet")
    private val TRAILING_BRAND = Regex("""\s*\([^()]*\)\s*$""")

    /** The words that name the product, sizes / packs / a trailing "(brand)" aside, in any order. */
    fun mergeKey(description: String): String {
        val core = TRAILING_BRAND.replace(description, "")
        val words = SIZE.replace(core, " ").lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() && it !in PACK_WORDS }
        return words.distinct().sorted().joinToString(" ")
    }

    private fun sameEnergy(a: UsdaFoodEntity, b: UsdaFoodEntity): Boolean {
        val x = a.caloriesPer100g; val y = b.caloriesPer100g
        if (x < 5f && y < 5f) return true
        return abs(x - y) <= 0.05f * max(x, y)
    }

    /** "FANTA, SODA, ORANGE" → "Fanta, soda, orange"; a name with lower-case letters is left as it is. */
    fun displayName(description: String): String {
        val letters = description.filter { it.isLetter() }
        if (letters.length < 3 || letters.count { it.isUpperCase() } < letters.length * 0.8) return description
        return description.lowercase().replaceFirstChar { it.uppercase() }
    }
}
