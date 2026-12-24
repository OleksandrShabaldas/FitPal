package com.fitpal.app.domain

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * A food's weight from its size (24 Dec 2026).
 *
 * Vision models know what a food is but weigh it badly: asked for grams they drift to a typical serving, so
 * a thin slice of bread came back as 30-50 g instead of 10-20 and a full 650 g plate as 350. The online photo
 * prompt therefore asks for what can be SEEN first (how many, which shape, how many centimetres), and the
 * sum is done here instead of by the model. Pure; the prompt is `FoodPrompts.visionOnline`, the reading is
 * `FoodJsonParser.parseVisionResult`.
 */
object PortionSize {

    /** The shapes the prompt offers; [fill] = the share of its length × width × height box each one takes up. */
    enum class Form(val fill: Float, val words: List<String>) {
        /** A flat or square-sided piece: bread, cheese, steak, lasagne. Corners are never quite square. */
        SLAB(0.85f, listOf("slab", "slice", "flat", "box", "block", "square", "cube")),
        /** A disc, or a stick or sausage lying down: a circle one way (π/4). */
        ROUND(0.785f, listOf("round", "disc", "disk", "cylinder", "stick", "tube", "sausage")),
        /** A ball or an oval: egg, apple, potato, meatball (π/6). */
        BALL(0.524f, listOf("ball", "sphere", "oval", "egg")),
        /** Food piled on a plate, highest in the middle: rice, pasta, salad. */
        HEAP(0.45f, listOf("heap", "pile", "mound", "dome")),
        /** Food filling a bowl with sloping sides: soup, porridge, stew. */
        BOWL(0.5f, listOf("bowl")),
        /** Drink in a glass or mug, a little narrower at the bottom. */
        GLASS(0.72f, listOf("glass", "cup", "mug", "bottle", "can"));

        companion object {
            fun of(word: String): Form? = word.trim().lowercase().let { w -> entries.firstOrNull { w in it.words } }
        }
    }

    /** What the model measured: [pieces] of one shape, each [cm] big. [gPerMl] is its own idea of the density. */
    data class Size(val pieces: Float, val form: Form, val cm: List<Float>, val gPerMl: Float? = null) {
        val ml: Float get() = pieces * form.fill * cm[0] * cm[1] * cm[2]
    }

    /**
     * A usable [Size], or null when the numbers can't be a portion of food (a missing side, millimetres, a
     * metre-long plate), so the model's own weight is kept. Two numbers are a width and a height; one is a ball.
     */
    fun size(pieces: Float, form: String, cm: List<Float>, gPerMl: Float?): Size? {
        val shape = Form.of(form) ?: return null
        val sides = when {
            cm.size == 3 -> cm
            cm.size == 2 && shape != Form.SLAB -> listOf(cm[0], cm[0], cm[1])
            cm.size == 1 && shape == Form.BALL -> listOf(cm[0], cm[0], cm[0])
            else -> return null
        }
        if (sides.any { it.isNaN() || it !in 0.1f..MAX_SIDE_CM } || pieces.isNaN() || pieces !in 0.05f..MAX_PIECES) return null
        return Size(pieces, shape, sides, gPerMl?.takeIf { it > 0f }).takeIf { it.ml in 0.5f..MAX_ML }
    }

    /** Grams of [name] at this [size]. */
    fun weigh(name: String, size: Size): Float = size.ml * density(name, size)

    /**
     * Grams per ml as served, air included. The model is good at this, so its number is used, held to what's
     * possible for the airy foods, where a wrong one hurts most (bread is a quarter as heavy as water).
     */
    internal fun density(name: String, size: Size): Float {
        val airy = AIRY.firstOrNull { TextMatch.containsAny(name, it.words.asList()) }
        val given = size.gPerMl
        return when {
            airy != null -> given?.coerceIn(airy.min, airy.max) ?: airy.usual
            given != null -> given.coerceIn(0.1f, 1.4f)
            size.form == Form.GLASS || size.form == Form.BOWL -> 1f
            else -> 0.85f
        }
    }

    /**
     * The weight to show, from the model's own [guess] and the [measured] one. The guess leans to a typical
     * serving and the measurement can be off on a side, so they're averaged (as ratios) with the measurement
     * counting double. Too far apart to be the same food means a slip in the measuring: the guess stands.
     */
    fun combine(guess: Float, measured: Float): Float {
        if (measured <= 0f) return guess
        if (guess <= 0f) return rounded(measured)
        if (measured / guess !in MIN_RATIO..MAX_RATIO) return guess
        return rounded(guess * (measured / guess).pow(MEASURED_SHARE))
    }

    /** The user's note gives a weight ("650 g in total", "хліб 15 г"): that beats any measuring. */
    fun statesWeight(note: String): Boolean = WEIGHT.containsMatchIn(note)

    private fun rounded(g: Float): Float = g.roundToInt().coerceAtLeast(1).toFloat()

    private class Airy(val min: Float, val max: Float, val usual: Float, vararg val words: String)

    /** First match wins, so the dense breads come before the plain ones. */
    private val AIRY = listOf(
        Airy(0.35f, 0.85f, 0.55f, "rye bread", "dark bread", "black bread", "pumpernickel", "seeded bread"),
        Airy(0.15f, 0.6f, 0.27f, "bread", "toast", "baguette", "bun", "bread roll", "ciabatta", "focaccia", "brioche", "pita", "bagel", "crouton"),
        Airy(0.1f, 0.5f, 0.22f, "croissant", "puff pastry", "meringue", "wafer"),
        Airy(0.03f, 0.25f, 0.08f, "crisps", "potato chips", "tortilla chips", "nachos", "popcorn"),
        Airy(0.04f, 0.4f, 0.1f, "lettuce", "rocket", "arugula", "salad leaves", "mixed leaves", "mixed greens", "leafy greens")
    )

    private const val MAX_SIDE_CM = 60f
    private const val MAX_PIECES = 60f
    private const val MAX_ML = 5_000f
    private const val MEASURED_SHARE = 2f / 3f
    private const val MIN_RATIO = 0.2f
    private const val MAX_RATIO = 4f

    private val WEIGHT = Regex("\\d\\s*(?:g|gr|grams?|kg|ml|cl|dl|l|oz|lbs?|г|гр|грам\\p{L}*|кг|мл|л)(?!\\p{L})", RegexOption.IGNORE_CASE)
}
