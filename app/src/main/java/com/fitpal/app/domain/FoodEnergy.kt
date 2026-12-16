package com.fitpal.app.domain

import kotlin.math.roundToInt

/**
 * A database food's calories per 100 g, from whatever the source gave (the 16 Dec review, #5). USDA branded foods
 * and Open Food Facts often carry energy only in kJ, or only as USDA's "Atwater" energy, and used to come in at
 * 0 kcal although their carbs were right there (Fanta Grape: 0 kcal, 13 g sugar). In order: the kcal value, the
 * Atwater kcal values, kJ ÷ 4.184, and last the macros (4·protein + 9·fat + 4·(carbs − fibre) + 2·fibre, as
 * [com.fitpal.app.ml.FoodJsonParser.reconcileCalories] does). 0 only when nothing at all is known.
 */
object FoodEnergy {
    const val KJ_PER_KCAL = 4.184f

    fun kcalPer100g(
        kcal: Float,
        protein: Float,
        fat: Float,
        carbs: Float,
        fiber: Float = 0f,
        atwaterKcal: Float = 0f,
        kj: Float = 0f
    ): Float = when {
        kcal > 0f -> kcal
        atwaterKcal > 0f -> atwaterKcal
        kj > 0f -> ((kj / KJ_PER_KCAL) * 10f).roundToInt() / 10f
        else -> fromMacros(protein, fat, carbs, fiber)
    }

    /** Atwater from the macros, fibre at ~2 kcal/g (it's part of carbs, never added on top). */
    fun fromMacros(protein: Float, fat: Float, carbs: Float, fiber: Float = 0f): Float {
        val p = protein.coerceAtLeast(0f)
        val f = fat.coerceAtLeast(0f)
        val c = carbs.coerceAtLeast(0f)
        val fib = fiber.coerceIn(0f, c)
        val kcal = 4f * p + 9f * f + 4f * (c - fib) + 2f * fib
        return (kcal * 10f).roundToInt() / 10f
    }
}
