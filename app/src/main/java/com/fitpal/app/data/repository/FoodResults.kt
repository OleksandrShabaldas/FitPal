package com.fitpal.app.data.repository

import com.fitpal.app.data.local.entity.UsdaFoodEntity
import kotlin.math.abs
import kotlin.math.max

/**
 * Food search results made readable (the 16 Dec review, #5). Pure, so it's unit-tested
 * (`FoodResultsTest`). Three jobs, in [tidy]:
 * - **Hide the empty**: a database product with no calories and no macros at all is missing data, not a food
 *   (a drink keeps its 0: water, diet soda).
 * - **Merge duplicates** (one row per real recipe, the user's pick after the 2.20 test): the same product saved once
 *   per pack size, language or source ("Pepsi 0.5 (Pepsi)" / "Pepsi puszka" / "Pepsi, cola") shows once — same
 *   words once sizes and bare numbers, pack words in several languages, generic words (cola, soda, soft drink) and a
 *   trailing "(brand)" are set aside, and calories within 10 % (or 2 kcal for near-zero drinks). A different recipe
 *   under the same name (Pepsi 42 kcal vs a 28 kcal one) stays its own row. The kept row is the most complete one,
 *   from the best source, named without the sizes it merged.
 * - **Brand only when it adds something**: "Pepsi (Pepsi)" → "Pepsi"; "Cola (Kofola)" keeps its brand.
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
            val at = keys.indices.firstOrNull { i -> keys[i] == key && groups[i].any { sameEnergy(it, food) } }
            if (at != null) groups[at].add(food) else { keys.add(key); groups.add(mutableListOf(food)) }
        }
        return groups.take(limit).map { g ->
            val best = g.minWith(compareBy<UsdaFoodEntity>({ incomplete(it) }, { sourceRank(it) }, { it.description.length }))
            val name = if (g.size > 1) withoutSizes(best.description) else best.description
            best.copy(description = displayName(withoutRedundantBrand(name)))
        }
    }

    // ---- Names ----

    private val SIZE = Regex("""\b\d+(?:[.,]\d+)?\s*(?:fl\.?\s*oz|oz|ml|cl|dl|l|ltr|litre|liter|litr|g|kg|lb|lbs|pack|pk|ct|x)\b""", RegexOption.IGNORE_CASE)
    /** Pack and container words, in the languages the food database has (English, Polish, Czech, Slovak, German, …). */
    private val PACK_WORDS = setOf(
        "can", "cans", "bottle", "bottles", "pack", "multipack", "carton", "box", "jar", "pet", "pl", "bot", "btl", "plastic",
        "count", "ct", "pcs", "pc", "piece", "pieces", "sleeve", "tin",
        "puszka", "puszki", "butelka", "butelki", "plechovka", "lahev", "láhev", "flasche", "dose", "bouteille", "canette",
        "lata", "botella", "lattina", "bottiglia", "банка", "пляшка", "бутылка", "бутилка"
    )
    /** Words that only say what kind of thing it is: "Pepsi, cola" is still Pepsi. */
    private val GENERIC_WORDS = setOf(
        "cola", "soda", "soft", "drink", "drinks", "beverage", "carbonated", "fizzy", "pop", "napój", "napoj", "gazowany", "limonáda"
    )
    private val TRAILING_BRAND = Regex("""\s*\(([^()]*)\)\s*$""")
    private fun isNumber(w: String) = w.all { it.isDigit() }

    /** The words that name the product, sizes / numbers / packs / generic words / a trailing "(brand)" aside, in any order. */
    fun mergeKey(description: String): String {
        val core = TRAILING_BRAND.replace(description, "")
        val words = SIZE.replace(core, " ").lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() && it !in PACK_WORDS && !isNumber(it) }
        val named = words.filter { it !in GENERIC_WORDS }.ifEmpty { words }
        return named.distinct().sorted().joinToString(" ")
    }

    private fun sameEnergy(a: UsdaFoodEntity, b: UsdaFoodEntity): Boolean {
        val x = a.caloriesPer100g; val y = b.caloriesPer100g
        if (abs(x - y) <= 2f) return true
        return abs(x - y) <= 0.10f * max(x, y)
    }

    /** "Pepsi 0.5 (Pepsi)" → "Pepsi (Pepsi)": the sizes, numbers and pack words a merged row stood for. */
    fun withoutSizes(description: String): String {
        val brand = TRAILING_BRAND.find(description)?.value.orEmpty()
        val core = SIZE.replace(TRAILING_BRAND.replace(description, ""), " ")
        val kept = core.split(' ').filter { w ->
            val bare = w.trim(',', '.', ';').lowercase()
            bare.isNotEmpty() && bare !in PACK_WORDS && !isNumber(bare.replace(".", "").replace(",", ""))
        }
        val cleaned = kept.joinToString(" ").replace(Regex("\\s*,\\s*(,\\s*)*"), ", ").trim(' ', ',')
        return if (cleaned.isEmpty()) description else cleaned + brand
    }

    /** Drops a trailing "(brand)" the name already says: "Pepsi (Pepsi)", "Pepsi 1.5 (Pepsico)". */
    fun withoutRedundantBrand(description: String): String {
        val m = TRAILING_BRAND.find(description) ?: return description
        val name = description.substring(0, m.range.first).trim()
        val brand = m.groupValues[1].trim().lowercase()
        if (name.isEmpty()) return description
        val words = name.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }
        val brandWords = brand.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }
        val redundant = brand.isEmpty() || brandWords.all { it in words } ||
            (words.isNotEmpty() && brandWords.firstOrNull()?.startsWith(words.first()) == true)
        return if (redundant) name else description
    }

    /** "FANTA, SODA, ORANGE" → "Fanta, soda, orange"; a name with lower-case letters is left as it is. */
    fun displayName(description: String): String {
        val letters = description.filter { it.isLetter() }
        if (letters.length < 3 || letters.count { it.isUpperCase() } < letters.length * 0.8) return description
        return description.lowercase().replaceFirstChar { it.uppercase() }
    }
}
