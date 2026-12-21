package com.fitpal.app.domain

import com.fitpal.app.domain.model.PlannedRecipe
import com.fitpal.app.domain.model.RecipeIngredient
import com.fitpal.app.domain.model.RecipeStep
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * The amounts inside a recipe's steps, tied to its ingredients (spec 22, bug 2). A step is stored as text with tokens,
 * `{{120 g|Blueberries}}`: the amount as written for ONE portion, and whose it is. [render] fills in today's amount: the
 * ingredient's grams now ÷ its grams when the step was written ([RecipeIngredient.baseGrams]) × the portions cooked.
 * The planner writes the tokens; [bind] adds them where it didn't, and to every recipe made before this. An amount
 * that can't be tied to an ingredient stays plain text. Pure and unit-tested.
 */
object RecipeAmounts {

    enum class Kind { TEXT, AMOUNT, REMOVED }
    data class Span(val text: String, val kind: Kind)

    /** One ingredient on a step's shelf; [removed] = the user took it out of the recipe. */
    data class Use(val name: String, val amount: String, val removed: Boolean = false, val added: Boolean = false)

    private val TOKEN = Regex("""\{\{\s*([^|{}]+?)\s*\|\s*([^|{}]+?)\s*\}\}""")
    private const val NUM = """(?:\d+(?:[.,]\d+)?(?:\s*/\s*\d+)?|[¼½¾⅓⅔])"""
    private const val SPOON = """(?:tsp|tbsp|teaspoons?|tablespoons?|cups?)"""
    /** "1 tbsp (10 g)", "120 g", "½ tsp" — never °C or minutes. */
    private val AMOUNT = Regex(
        """(?<![\p{L}\d.,/])(?:$NUM\s*(?:$SPOON|\p{L}+)?\s*\(\s*$NUM\s*(?:g|ml)\s*\)|$NUM\s*(?:kg|g|ml|$SPOON)(?![\p{L}\d]))""",
        RegexOption.IGNORE_CASE
    )
    private val GRAMS = Regex("""($NUM)\s*(kg|g|ml)(?![\p{L}])""", RegexOption.IGNORE_CASE)

    // ---- Tying ----

    /** Every step's amounts tied to an ingredient, and each ingredient's [RecipeIngredient.baseGrams] set. */
    fun bind(r: PlannedRecipe): PlannedRecipe {
        if (r.bound) return r
        val names = r.ingredients.map { it.ingredient.name }
        val steps = r.steps.map { it.copy(text = bindText(it.text, names)) }
        val perName = HashMap<String, MutableList<Float>>()
        steps.forEach { s -> TOKEN.findAll(s.text).forEach { m -> gramsOf(m.groupValues[1])?.let { perName.getOrPut(m.groupValues[2].lowercase()) { mutableListOf() }.add(it) } } }
        val ingredients = r.ingredients.map { ri ->
            if (ri.baseGrams != null || ri.added) return@map ri
            val now = ri.ingredient.grams
            val said = perName[ri.ingredient.name.lowercase()].orEmpty()
            val sum = said.sum()
            // Written for one portion (sum ≈ now), for the whole batch (sum ≈ now × portions), or the ingredient was
            // edited after the text was written (one mention, some other amount): the text's own figure is the base.
            val base = when {
                sum <= 0f || near(sum, now) -> now
                r.servings > 1 && near(sum, now * r.servings) -> sum
                said.size == 1 && sum in now * 0.2f..now * 5f && said.single() >= 15f -> sum
                else -> now
            }
            ri.copy(baseGrams = base)
        }
        return r.copy(steps = steps, ingredients = ingredients, bound = true)
    }

    private fun near(a: Float, b: Float) = b > 0f && abs(a - b) <= 0.1f * b

    internal fun bindText(text: String, names: List<String>): String {
        // A token whose name isn't one of the ingredients becomes plain text first.
        val known = TOKEN.replace(text) { m ->
            val name = match(m.groupValues[2], names)
            if (name == null) m.groupValues[1] else "{{${m.groupValues[1]}|$name}}"
        }
        if (TOKEN.containsMatchIn(known)) return known
        val out = StringBuilder()
        var last = 0
        for (m in AMOUNT.findAll(text)) {
            val inBrackets = m.range.first > 0 && text[m.range.first - 1] == '(' && text.getOrNull(m.range.last + 1) == ')'
            val name = if (inBrackets) {
                nearest(text.substring(0, m.range.first - 1).takeLast(45).split(Regex("[.;:,()]")).last(), names, fromEnd = true)
            } else {
                nearest(text.substring(m.range.last + 1).take(45).split(Regex("[.;:,()]")).first(), names, fromEnd = false)
            }
            out.append(text, last, m.range.first)
            if (name == null) out.append(m.value) else out.append("{{").append(m.value).append('|').append(name).append("}}")
            last = m.range.last + 1
        }
        return out.append(text.substring(last)).toString()
    }

    private val WORD = Regex("""[\p{L}]{3,}""")
    private val WEAK = setOf(
        "the", "and", "with", "into", "from", "fresh", "raw", "cooked", "dry", "dried", "large", "small", "low", "fat", "whole", "plain",
        "ground", "chopped", "sliced", "frozen", "canned", "light", "extra", "virgin", "skinless", "boneless", "white", "red", "green", "black"
    )

    private fun stem(w: String): String {
        val l = w.lowercase()
        return when {
            l.length > 4 && l.endsWith("ies") -> l.dropLast(3) + "y"
            l.length > 4 && l.endsWith("oes") -> l.dropLast(2)
            l.length > 3 && l.endsWith("s") && !l.endsWith("ss") -> l.dropLast(1)
            else -> l
        }
    }

    private fun words(s: String): List<String> {
        val all = WORD.findAll(s).map { stem(it.value) }.toList()
        return all.filter { it !in WEAK }.ifEmpty { all }
    }

    /** The ingredient named closest to the amount; among equally close ones, the one sharing the most words. */
    private fun nearest(part: String, names: List<String>, fromEnd: Boolean): String? {
        val said = WORD.findAll(part).map { stem(it.value) }.toList().let { if (fromEnd) it.reversed() else it }
        return names.mapNotNull { n ->
            val w = words(n)
            val at = said.indexOfFirst { it in w }
            if (at < 0) null else Triple(n, at, w.count { it in said })
        }.minWithOrNull(compareBy({ it.second - it.third }, { it.second }))?.first
    }

    /** The ingredient [said] means: the same name, else the one sharing the most words. */
    fun match(said: String, names: List<String>): String? {
        names.firstOrNull { it.equals(said.trim(), ignoreCase = true) }?.let { return it }
        val w = words(said).toSet()
        return names.map { it to words(it).count { x -> x in w } }.filter { it.second > 0 }.maxByOrNull { it.second }?.first
    }

    // ---- Showing ----

    private fun find(r: PlannedRecipe, name: String): RecipeIngredient? =
        r.ingredients.firstOrNull { it.ingredient.name.equals(name, ignoreCase = true) }

    private fun factor(r: PlannedRecipe, ri: RecipeIngredient): Float {
        val base = ri.baseGrams?.takeIf { it > 0f } ?: ri.ingredient.grams
        return (if (base > 0f) ri.ingredient.grams / base else 1f) * r.servings
    }

    fun render(text: String, r: PlannedRecipe): List<Span> {
        val out = ArrayList<Span>()
        var last = 0
        for (m in TOKEN.findAll(text)) {
            if (m.range.first > last) out += Span(text.substring(last, m.range.first), Kind.TEXT)
            val ri = find(r, m.groupValues[2])
            out += if (ri == null) Span(m.groupValues[1], Kind.REMOVED) else Span(scale(m.groupValues[1], factor(r, ri)), Kind.AMOUNT)
            last = m.range.last + 1
        }
        if (last < text.length) out += Span(text.substring(last), Kind.TEXT)
        return out
    }

    fun plain(text: String, r: PlannedRecipe): String = render(text, r).joinToString("") { it.text }

    /** What a step's Ingredients shelf shows, amounts for every portion being cooked. */
    fun usesOf(step: RecipeStep, r: PlannedRecipe): List<Use> {
        val names = r.ingredients.map { it.ingredient.name } + r.removed
        val out = LinkedHashMap<String, Use>()
        fun add(name: String, written: String?) {
            if (name.lowercase() in out) return
            val ri = find(r, name)
            out[name.lowercase()] = if (ri == null) Use(name, "", removed = true)
            else Use(name, written?.let { scale(it, factor(r, ri)) } ?: total(ri, r), added = ri.added)
        }
        TOKEN.findAll(step.text).forEach { add(it.groupValues[2], it.groupValues[1]) }
        step.uses.forEach { raw ->
            val written = AMOUNT.find(raw)?.value
            val name = match(raw.replace(written ?: "", " ").replace(Regex("[{}|()]"), " "), names) ?: return@forEach
            add(name, written)
        }
        return out.values.toList()
    }

    /** Ingredients the user added that no step mentions: shown on the last cooking step. */
    fun addedFor(index: Int, r: PlannedRecipe): List<Use> {
        val lastCook = r.steps.indexOfLast { it.phase != RecipeStep.SERVE }.let { if (it < 0) r.steps.lastIndex else it }
        return if (index != lastCook) emptyList()
        else r.ingredients.filter { it.added }.map { Use(it.ingredient.name, total(it, r), added = true) }
    }

    /** "360 g" / "300 ml": an ingredient's amount for every portion being cooked. */
    fun total(ri: RecipeIngredient, r: PlannedRecipe): String =
        nice(ri.ingredient.grams * r.servings) + if (ri.ingredient.isDrink) " ml" else " g"

    // ---- Scaling ----

    private fun value(s: String): Float? = when (val t = s.trim()) {
        "¼" -> .25f; "½" -> .5f; "¾" -> .75f; "⅓" -> 1f / 3; "⅔" -> 2f / 3
        else -> if ('/' in t) t.split('/').map { it.trim().replace(',', '.').toFloatOrNull() }.let { (a, b) -> if (a == null || b == null || b == 0f) null else a / b }
        else t.replace(',', '.').toFloatOrNull()
    }

    private fun gramsOf(s: String): Float? = GRAMS.find(s)?.let { m -> value(m.groupValues[1])?.let { if (m.groupValues[2].lowercase() == "kg") it * 1000 else it } }

    /** "1 tbsp (10 g)" × 1.5 → "1½ tbsp (15 g)"; ×1 keeps the words exactly as written. */
    fun scale(amount: String, by: Float): String {
        if (abs(by - 1f) < 0.01f) return amount
        val part = Regex("""($NUM)(\s*)(\p{L}*)""")
        return part.replace(amount) { m ->
            val v = (value(m.groupValues[1]) ?: return@replace m.value) * by
            val unit = m.groupValues[3]
            when (unit.lowercase()) {
                "g", "ml" -> nice(v) + m.groupValues[2] + unit
                "kg" -> if (v < 1f) nice(v * 1000) + " g" else trim(v) + " kg"
                "tsp", "teaspoon", "teaspoons" -> if (v >= 3f) quarters(v / 3f) + " tbsp" else quarters(v) + " tsp"
                else -> quarters(v) + m.groupValues[2] + unit
            }
        }
    }

    private fun trim(v: Float): String = ((v * 10).roundToInt() / 10f).let { if (it % 1f == 0f) it.toInt().toString() else it.toString() }
    private fun nice(v: Float): String = if (v >= 10f) v.roundToInt().toString() else trim(v)

    private fun quarters(v: Float): String {
        val q = (v * 4).roundToInt().coerceAtLeast(1)
        val whole = floor(q / 4f).toInt()
        val frac = when (q % 4) { 1 -> "¼"; 2 -> "½"; 3 -> "¾"; else -> "" }
        return (if (whole > 0) whole.toString() else "") + frac
    }
}
