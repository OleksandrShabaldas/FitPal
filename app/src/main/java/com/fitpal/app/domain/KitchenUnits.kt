package com.fitpal.app.domain

import com.fitpal.app.domain.model.RecipeIngredient
import com.fitpal.app.domain.model.RecipeStep
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * How you'd count an ingredient in the kitchen, next to its grams (spec 23): "3×" eggs, "6 slices" of bread, "2 tbsp"
 * sour cream. One [KitchenUnit] is a word and what one of it weighs, so a count follows the portions and any edit.
 * Where it comes from, best first: the AI that wrote the recipe ([fromAi]), the recipe's own steps ("2 tbsp (30 g)",
 * [fromSteps]), then the table here. Foods you'd weigh anyway have none. No cups (the user's choice). Pure, unit-tested.
 */
data class KitchenUnit(val word: String, val grams: Float)

object KitchenUnits {
    const val PIECE = "piece"
    private const val SLICE = "slice"
    private const val CLOVE = "clove"
    private const val TBSP = "tbsp"
    private const val TSP = "tsp"
    private const val PINCH = "pinch"

    private fun word(raw: String): String? = when (raw.trim().lowercase().removeSuffix(".")) {
        "piece", "pieces", "pc", "pcs", "whole", "medium", "large", "small", "egg", "eggs", "x", "×" -> PIECE
        "slice", "slices" -> SLICE
        "clove", "cloves" -> CLOVE
        "tbsp", "tablespoon", "tablespoons" -> TBSP
        "tsp", "teaspoon", "teaspoons" -> TSP
        "pinch", "pinches" -> PINCH
        else -> null
    }

    /** The planner's `"unit"` and `"unitGrams"`; null when it isn't one of ours or can't be right. */
    fun fromAi(unit: String?, gramsOfOne: Float?): KitchenUnit? {
        val w = word(unit.orEmpty()) ?: return null
        val g = gramsOfOne?.takeIf { !it.isNaN() } ?: return null
        val sane = when (w) {
            TBSP -> 3f..25f
            TSP -> 1f..9f
            PINCH -> 0.1f..2f
            CLOVE -> 2f..10f
            SLICE -> 3f..150f
            else -> 1f..1500f
        }
        return if (g in sane) KitchenUnit(w, g) else null
    }

    private val COUNTED = Regex("""^\s*(\d+(?:[.,]\d+)?(?:\s*/\s*\d+)?|[¼½¾⅓⅔])\s*(\p{L}+)\s*\(\s*(\d+(?:[.,]\d+)?)\s*(?:g|ml)\s*\)\s*$""")

    /** "2 tbsp (30 g)" as the recipe's steps write it → 15 g a tablespoon. */
    fun fromAmount(written: String): KitchenUnit? {
        val m = COUNTED.find(written) ?: return null
        val n = RecipeAmounts.value(m.groupValues[1])?.takeIf { it > 0f } ?: return null
        return fromAi(m.groupValues[2], m.groupValues[3].replace(',', '.').toFloat() / n)
    }

    fun fromSteps(name: String, steps: List<RecipeStep>): KitchenUnit? =
        steps.firstNotNullOfOrNull { s -> RecipeAmounts.amountsOf(s.text, name).firstNotNullOfOrNull(::fromAmount) }

    // ---- The table: rough, well-known weights ----

    /** Prepared or mixed foods that share a word with something you'd count ("tomato sauce", "garlic powder"). */
    private val NOT_COUNTED = listOf(
        "sauce", "paste", "powder", "juice", "canned", "tinned", "chopped", "diced", "dried", "crushed", "grated", "puree", "purée", "soup", "salad", "chips",
        "noodle", "white", "yolk", "cherry", "baby", "frozen", "crumbs", "breadcrumb*", "mashed", "sweetcorn", "sun-dried", "flakes", "extract", "bread flour"
    )
    private val PIECES = listOf(
        listOf("egg") to 50f, listOf("banana") to 105f, listOf("apple") to 180f, listOf("pear") to 180f, listOf("orange") to 140f, listOf("peach", "nectarine") to 150f,
        listOf("kiwi") to 75f, listOf("mandarin", "tangerine", "clementine") to 75f, listOf("lemon") to 100f, listOf("lime") to 65f, listOf("avocado") to 150f,
        listOf("sweet potato") to 200f, listOf("potato") to 170f, listOf("carrot") to 65f, listOf("spring onion", "scallion") to 15f, listOf("shallot") to 30f, listOf("onion") to 110f,
        listOf("bell pepper", "red pepper", "green pepper", "yellow pepper") to 150f, listOf("tomato") to 120f, listOf("courgette", "zucchini") to 200f, listOf("cucumber") to 300f,
        listOf("tortilla", "wrap") to 60f, listOf("pita") to 60f, listOf("bagel") to 95f, listOf("bun", "bread roll") to 60f
    )
    private val NOT_SPOONED = listOf("chocolate", "ice cream", "snap", "lettuce", "cube", "cracker", "biscuit", "cookie", "bean", "chestnut", "bread", "cake", "rice", "chicken", "pancake", "popcorn")
    private val SPICES = listOf(
        "paprika", "cumin", "cinnamon", "oregano", "thyme", "curry powder", "chilli powder", "chili powder", "garlic powder", "onion powder", "turmeric", "nutmeg", "coriander powder",
        "ground coriander", "ground ginger", "chilli flakes", "chili flakes", "black pepper", "white pepper", "ground pepper", "pepper", "seasoning", "spice", "spices", "herbs", "rosemary", "cayenne"
    )

    /** What a tablespoon weighs. A teaspoon is a third of it. */
    private val SPOONS = listOf(
        listOf("oil", "ghee") to 14f, listOf("peanut butter", "almond butter", "nut butter", "tahini", "hummus", "pesto") to 16f, listOf("butter", "margarine") to 14f,
        listOf("honey", "syrup", "jam", "molasses") to 21f, listOf("soy sauce", "fish sauce", "worcestershire", "vinegar", "lemon juice", "lime juice", "ketchup", "mustard", "tomato paste", "sriracha", "hot sauce") to 16f,
        listOf("mayo*", "sour cream", "crème fraîche", "creme fraiche", "cream", "yogurt", "yoghurt", "skyr", "milk", "cream cheese", "water", "stock", "broth") to 15f,
        listOf("flour", "starch", "cornflour", "cocoa") to 8f, listOf("sugar", "sweetener") to 12f, listOf("chia", "flax*", "sesame", "sunflower seed", "pumpkin seed") to 10f,
        listOf("baking powder", "baking soda", "yeast") to 12f, listOf("vanilla") to 12f, listOf("parmesan") to 6f
    )

    private fun fromTable(name: String, grams: Float): KitchenUnit? {
        fun has(terms: List<String>) = TextMatch.containsAny(name, terms)
        if (TextMatch.containsAny(name, listOf("salt")) && !has(listOf("salted butter", "unsalted"))) return if (grams <= 2f) KitchenUnit(PINCH, 1f) else KitchenUnit(TSP, 6f)
        if (has(SPICES) && !has(listOf("bell pepper", "red pepper", "green pepper", "yellow pepper", "chilli pepper", "chili pepper", "peppers", "sausage"))) {
            return if (grams <= 1f) KitchenUnit(PINCH, 0.5f) else KitchenUnit(TSP, 2.5f)
        }
        if (has(listOf("garlic")) && !has(NOT_COUNTED + "bread")) return KitchenUnit(CLOVE, 4f)
        // "Tuna in oil", "milk chocolate", "sugar snap peas" aren't spooned.
        val spooned = if (has(NOT_SPOONED) || TextMatch.containsTerm(name, "in")) null else SPOONS.firstOrNull { (terms, _) -> has(terms) }
        spooned?.let { (_, tbsp) ->
            return if (grams < tbsp * 0.85f) KitchenUnit(TSP, tbsp / 3f) else KitchenUnit(TBSP, tbsp)
        }
        if (has(listOf("bread", "toast")) && !has(listOf("breadcrumb*", "crumbs", "flour", "roll", "pita", "garlic bread", "breaded"))) return KitchenUnit(SLICE, 30f)
        if (has(listOf("ham", "salami", "prosciutto")) || (has(listOf("cheese")) && has(listOf("slice", "sliced")))) return KitchenUnit(SLICE, 20f)
        if (has(listOf("bacon"))) return KitchenUnit(SLICE, 20f)
        if (has(NOT_COUNTED)) return null
        return PIECES.firstOrNull { (terms, _) -> has(terms) }?.let { KitchenUnit(PIECE, it.second) }
    }

    /** More spoons than this and you'd weigh it. */
    private const val MAX_SPOONS = 8f

    /**
     * "3×", "6 slices", "about 1½ tbsp" for [grams] of [name], or null when it's better weighed. The nearest half; "about"
     * when that's off by more than a little; nothing when it's off by a lot (30 g of banana isn't "½ banana").
     */
    fun label(name: String, grams: Float, unit: KitchenUnit?): String? {
        if (grams <= 0f) return null
        val known = unit ?: fromTable(name, grams) ?: return null
        // Spoons change size with the amount: 3 tsp is a tablespoon, a third of a tablespoon is a teaspoon.
        val u = when {
            known.word == TSP && grams / known.grams >= 2.9f -> KitchenUnit(TBSP, known.grams * 3f)
            known.word == TBSP && grams / known.grams < 0.45f -> KitchenUnit(TSP, known.grams / 3f)
            known.word == PINCH && grams / known.grams > 4f -> return null
            else -> known
        }
        val exact = grams / u.grams
        val n = if (u.word == PINCH) exact.roundToInt().coerceAtLeast(1).toFloat() else ((exact * 2f).roundToInt() / 2f).coerceAtLeast(0.5f)
        if ((u.word == TBSP || u.word == TSP) && n > MAX_SPOONS) return null
        val off = abs(exact - n) / n
        if (u.word != PINCH && off > 0.28f) return null
        val about = if (u.word != PINCH && off > 0.1f) "about " else ""
        val count = (if (n >= 1f) n.toInt().toString() else "") + if (n % 1f != 0f) "½" else ""
        return about + when (u.word) {
            PIECE -> "$count×"
            PINCH -> if (n > 1f) "$count pinches" else "$count pinch"
            SLICE, CLOVE -> "$count ${u.word}" + if (n > 1f) "s" else ""
            else -> "$count ${u.word}"
        }
    }

    /** [label] for a recipe's ingredient at [grams]. */
    fun label(ri: RecipeIngredient, grams: Float): String? = label(ri.ingredient.name, grams, ri.unit)

    /** ml for a drink, and for water and milk in a recipe. */
    fun massUnit(name: String, isDrink: Boolean): String =
        if (isDrink || Drinks.isPlainWater(name) || (TextMatch.containsTerm(name, "milk") && !TextMatch.containsAny(name, listOf("powder", "condensed", "chocolate")))) "ml" else "g"
}
