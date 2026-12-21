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
        else if (food.proteinPer100g <= 0f && food.fatPer100g <= 0f && food.carbsPer100g <= 0f && food.caloriesPer100g > 5f) 1
        else 0

    fun isEmpty(food: UsdaFoodEntity): Boolean =
        sourceRank(food) > 0 && !food.isDrink && food.caloriesPer100g <= 0f &&
            food.proteinPer100g <= 0f && food.fatPer100g <= 0f && food.carbsPer100g <= 0f

    /**
     * [query] teaches which words belong together: searching "cocacola" makes "Coca-Cola" and "Cocacola" one name.
     * Rows that can't be right are dropped ([implausible]); within one name a row far off a much more scanned one is
     * dropped too. The kept row is the most scanned, so its calories win (spec 22, bug 4).
     */
    fun tidy(results: List<UsdaFoodEntity>, limit: Int, query: String = ""): List<UsdaFoodEntity> {
        val joined = joinedWords(results, query)
        val groups = ArrayList<MutableList<UsdaFoodEntity>>()
        val keys = ArrayList<String>()
        for (food in results) {
            if (isEmpty(food) || implausible(food)) continue
            val key = mergeKey(food.description, joined)
            val at = keys.indices.firstOrNull { i -> keys[i] == key && groups[i].any { sameEnergy(it, food) } }
            if (at != null) groups[at].add(food) else { keys.add(key); groups.add(mutableListOf(food)) }
        }
        val scans = groups.map { g -> g.maxOf { it.scans } }
        return groups.indices.filter { i ->
            keys.indices.none { j -> j != i && keys[j] == keys[i] && scans[j] >= TRUSTED_SCANS && scans[j] >= 20 * maxOf(scans[i], 1) && sourceRank(groups[i].first()) > 0 }
        }.take(limit).map { i ->
            val g = groups[i]
            val best = g.minWith(compareBy<UsdaFoodEntity>({ incomplete(it) }, { sourceRank(it) }, { -it.scans }, { it.description.length }))
            val name = if (g.size > 1) withoutSizes(best.description) else best.description
            best.copy(description = displayName(withoutRedundantBrand(name)), scans = g.maxOf { it.scans })
        }
    }

    /** A product scanned this often is trusted over a rare one of the same name with other calories. */
    private const val TRUSTED_SCANS = 50

    private val BEER = listOf("beer", "pivo", "piwo", "birell", "radler", "nealko*", "lager", "ale", "wine", "alcohol*")
    private val ZERO_NAME = Regex("""(?<![\p{L}\p{N}])(?:zero|sugar[\s-]?free|no sugar|zero sugar|bez cukru|ohne zucker|sans sucres?|sin az[uú]car)(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)

    /**
     * A crowd-entered product whose numbers contradict its name or each other: a "zero" drink with sugar in it, more
     * energy than pure fat, a soft drink with 594 kcal, or macros worth far more than its calories.
     */
    fun implausible(f: UsdaFoodEntity): Boolean {
        if (sourceRank(f) == 0) return false
        val kcal = f.caloriesPer100g
        val soda = f.proteinPer100g < 1f && f.fatPer100g < 1f && kcal <= 70f
        val drink = f.isDrink || com.fitpal.app.domain.Drinks.isDrink(f.description, f.foodCategory)
        if ((drink || soda) && kcal > 8f && f.carbsPer100g > 2f && ZERO_NAME.containsMatchIn(f.description) &&
            !com.fitpal.app.domain.TextMatch.containsAny(f.description, BEER)) return true
        if (kcal > 910f || f.proteinPer100g + f.fatPer100g + f.carbsPer100g > 105f) return true
        val macros = com.fitpal.app.domain.FoodEnergy.fromMacros(f.proteinPer100g, f.fatPer100g, f.carbsPer100g, f.fiberPer100g)
        if (macros <= 0f) return false
        val known = listOf(f.proteinPer100g, f.fatPer100g, f.carbsPer100g).count { it > 0f }
        val over = kcal > macros * 1.6f + 40f && (known >= 2 || drink && kcal > 300f)
        // Sweeteners and fibre make macros read high, so only a wide gap counts.
        val under = kcal > 0f && macros > kcal * 2f + 60f
        return over || under
    }

    /** Pairs of words the query or another row writes as one: {"cocacola"}. */
    private fun joinedWords(results: List<UsdaFoodEntity>, query: String): Set<String> {
        val singles = (results.asSequence().map { it.description } + query).flatMap { wordsOf(it) }.filter { it.length >= 6 }.toSet()
        if (singles.isEmpty()) return emptySet()
        return results.asSequence().map { it.description }.plus(query).flatMap { d -> wordsOf(d).zipWithNext { a, b -> a + b } }.filter { it in singles }.toSet()
    }

    private fun wordsOf(s: String): List<String> = fold(s).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }

    /** Lower case, accents off: "Açúcar" = "acucar". */
    fun fold(s: String): String = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    // ---- Names ----

    private val SIZE = Regex("""\b\d+(?:[.,]\d+)?\s*(?:fl\.?\s*oz|oz|ml|cl|dl|l|lt|lit|ltr|litre|liter|litr|g|kg|lb|lbs|pack|pk|ct|x)\b""", RegexOption.IGNORE_CASE)
    /** Pack and container words, in the languages the food database has (English, Polish, Czech, Slovak, German, …). */
    private val PACK_WORDS = setOf(
        "can", "cans", "bottle", "bottles", "pack", "multipack", "carton", "box", "jar", "pet", "pl", "bot", "btl", "plastic",
        "count", "ct", "pcs", "pc", "piece", "pieces", "sleeve", "tin",
        "puszka", "puszki", "butelka", "butelki", "plechovka", "lahev", "flasche", "dose", "bouteille", "canette",
        "lata", "botella", "lattina", "bottiglia", "банка", "пляшка", "бутылка", "бутилка"
    )
    /** Words that only say what kind of thing it is: "Pepsi, cola" is still Pepsi. */
    private val GENERIC_WORDS = setOf(
        "original", "originale", "gust", "gusto", "classic", "taste", "gout", "sabor", "mini", "slim",
        "cola", "soda", "soft", "drink", "drinks", "beverage", "carbonated", "fizzy", "pop", "napoj", "gazowany", "limonada"
    )
    private val CAFFEINE = listOf("caffein", "koffein", "cafein", "kofein")
    private val ZERO_WORDS = setOf("zero", "null", "senza", "sugar", "sugars", "free", "no", "acucar", "azucar", "azucares", "zuccheri", "sucre", "sucres", "sans", "sin", "bez", "cukru", "ohne", "zucker")
    private val TRAILING_BRAND = Regex("""\s*\(([^()]*)\)\s*$""")
    private fun isNumber(w: String) = w.all { it.isDigit() }

    /** The words that name the product, sizes / numbers / packs / generic words / a trailing "(brand)" aside, in any order. */
    fun mergeKey(description: String, joined: Set<String> = emptySet()): String {
        val core = TRAILING_BRAND.replace(description, "").ifBlank { description }
        val raw = wordsOf(SIZE.replace(core, " "))
        val words = ArrayList<String>()
        var i = 0
        while (i < raw.size) {
            val pair = raw.getOrNull(i + 1)?.let { raw[i] + it }
            if (pair != null && pair in joined) { words += pair; i += 2 } else { words += raw[i]; i++ }
        }
        val kept = words.filter { it !in PACK_WORDS && !isNumber(it) }
        // "Zero", "zero sugar", "zero açúcar" are one drink; "sugar" alone still means something.
        val zero = kept.any { it == "zero" } || ZERO_NAME.containsMatchIn(core)
        // "Caffeine free", "zero caffeina", "koffeinfrei": its own drink, whatever the language.
        val noCaffeine = kept.any { w -> CAFFEINE.any { w.startsWith(it) } }
        val named = kept.filter { w -> w !in GENERIC_WORDS && !((zero || noCaffeine) && w in ZERO_WORDS) && CAFFEINE.none { w.startsWith(it) } }
        return (named.ifEmpty { kept }.distinct().sorted() + listOfNotNull("zero".takeIf { zero }, "nocaffeine".takeIf { noCaffeine })).joinToString(" ")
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
            val bare = fold(w.trim(',', '.', ';'))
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
