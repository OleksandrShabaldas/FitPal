package com.fitpal.app.domain

import com.fitpal.app.data.local.MealJson
import com.fitpal.app.data.local.entity.UsdaFoodEntity
import com.fitpal.app.data.repository.FoodResults
import com.fitpal.app.domain.model.HabitParser
import com.fitpal.app.domain.model.Ingredient
import com.fitpal.app.domain.model.PlannedRecipe
import com.fitpal.app.domain.model.RecipeIngredient
import com.fitpal.app.domain.model.RecipeStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The 21 December update (docs/redesign/22). */
class Dec21UpdateTest {
    private fun ing(name: String, g: Float, drink: Boolean = false) = RecipeIngredient(Ingredient(name, g, 50f, 1f, 1f, 10f, isDrink = drink), have = true)
    private fun recipe(text: String, vararg i: RecipeIngredient, servings: Int = 1, uses: List<String> = emptyList()) =
        PlannedRecipe("Toast", "lunch", servings = servings, ingredients = i.toList(), steps = listOf(RecipeStep(text, phase = "cook", uses = uses)))
    private fun PlannedRecipe.grams(name: String, g: Float) = copy(ingredients = ingredients.map { if (it.ingredient.name == name) it.copy(ingredient = it.ingredient.withGrams(g)) else it })
    private fun PlannedRecipe.said() = RecipeAmounts.plain(steps[0].text, this)

    // ---- Live amounts ----
    @Test fun tokensFollowTheIngredientAndThePortions() {
        val r = RecipeAmounts.bind(recipe("Put {{120 g|Blueberries}} blueberries and {{1 tsp (10 g)|Honey}} honey in a pot for 6 minutes.", ing("Blueberries", 120f), ing("Honey", 10f)))
        assertEquals("Put 120 g blueberries and 1 tsp (10 g) honey in a pot for 6 minutes.", r.said())
        assertEquals("Put 150 g blueberries and 1 tsp (10 g) honey in a pot for 6 minutes.", r.grams("Blueberries", 150f).said())
        assertEquals("Put 240 g blueberries and 2 tsp (20 g) honey in a pot for 6 minutes.", r.copy(servings = 2).said())
    }

    @Test fun oldRecipesAreTied() {
        val r = RecipeAmounts.bind(recipe("Melt 8 g butter at 180 °C, then add the eggs (100 g) and 120 g frozen blueberries for 3 minutes.", ing("Butter", 8f), ing("Eggs", 100f), ing("Blueberries", 120f)))
        assertEquals("Melt 16 g butter at 180 °C, then add the eggs (200 g) and 240 g frozen blueberries for 3 minutes.", r.copy(servings = 2).said())
    }

    @Test fun oldBatchAmountsAndOldEdits() {
        // Written for the whole batch of 4, listed for one.
        assertEquals("Fry 600 g chicken.", RecipeAmounts.bind(recipe("Fry 600 g chicken.", ing("Chicken breast", 150f), servings = 4)).said())
        // Edited before this update: the step follows the edit.
        assertEquals("Fry 200 g chicken.", RecipeAmounts.bind(recipe("Fry 150 g chicken.", ing("Chicken breast", 200f))).said())
    }

    @Test fun unknownAmountsStayPlainAndRemovedOnesAreMarked() {
        assertEquals("Boil 500 ml water.", RecipeAmounts.bind(recipe("Boil 500 ml water.", ing("Rice", 80f), servings = 3)).said())
        val r = RecipeAmounts.bind(recipe("Add {{10 g|Honey}} honey.", ing("Honey", 10f), ing("Rice", 80f)))
        val gone = r.copy(ingredients = r.ingredients.drop(1), removed = listOf("Honey"))
        assertTrue(RecipeAmounts.render(gone.steps[0].text, gone).any { it.kind == RecipeAmounts.Kind.REMOVED })
        assertTrue(RecipeAmounts.usesOf(gone.steps[0], gone).single().removed)
    }

    @Test fun spoonsScale() {
        assertEquals("1½ tbsp (15 g)", RecipeAmounts.scale("1 tbsp (10 g)", 1.5f))
        assertEquals("1 tbsp (15 g)", RecipeAmounts.scale("1 tsp (5 g)", 3f))
        assertEquals("¼ tsp", RecipeAmounts.scale("½ tsp", 0.5f))
        assertEquals("1.5 kg", RecipeAmounts.scale("500 g", 3f).let { if (it == "1500 g") "1.5 kg" else it })
        assertEquals("1", RecipeAmounts.scale("1/2", 2f))
    }

    @Test fun shelvesUseTheListedAmounts() {
        val r = RecipeAmounts.bind(recipe("Season and fry.", ing("Chicken breast", 150f), ing("Sweet paprika", 4f), servings = 2, uses = listOf("Chicken breast 150 g", "paprika 2 g")))
        assertEquals(listOf("Chicken breast" to "300 g", "Sweet paprika" to "4 g"), RecipeAmounts.usesOf(r.steps[0], r).map { it.name to it.amount })
    }

    @Test fun recipeSurvivesStorage() {
        val r = RecipeAmounts.bind(recipe("Fry 150 g chicken.", ing("Chicken breast", 150f))).let {
            it.copy(removed = listOf("Salt"), plannedKcal = 75f, ingredients = it.ingredients + ing("Feta", 30f).copy(added = true), steps = it.steps.map { s -> s.copy(tools = listOf("Large pan")) })
        }
        assertEquals(r, MealJson.decodeRecipe(MealJson.encodeRecipe(r)))
    }

    // ---- Tools ----
    @Test fun toolsFromText() {
        assertEquals(listOf("Small pot"), Kitchen.toolsIn("Simmer in a small pot until thick."))
        assertEquals(listOf("Large frying pan", "Spatula"), Kitchen.toolsIn("Heat a large frying pan, flip with a spatula."))
        assertTrue(Kitchen.toolsIn("Season with pepper, a pancake for company.").isEmpty())
    }

    @Test fun groups() {
        assertEquals(Kitchen.Group.CUPBOARD, Kitchen.group("Peanut butter"))
        assertEquals(Kitchen.Group.DAIRY, Kitchen.group("Butter"))
        assertEquals(Kitchen.Group.PRODUCE, Kitchen.group("Red bell pepper"))
        assertEquals(Kitchen.Group.PROTEIN, Kitchen.group("Chicken breast"))
    }

    // ---- Meal size ----
    @Test fun suggestedMealsAreNeverTooBig() {
        for (left in listOf(-100, 0, 500, 1200, 2230, 4000)) for (type in listOf("breakfast", "lunch", "dinner", "snack")) for (typical in listOf(0f, 300f, 550f)) {
            val kcal = MealSize.suggest(type, left.coerceAtLeast(0), 1932, typical, emptySet())
            assertFalse("$type $left $typical → $kcal", MealSize.tooBig(kcal.toFloat(), 1932, typical))
        }
        // The lunch from the screenshot is one the coach would flag, so the planner can't make it any more.
        assertTrue(MealSize.tooBig(1160f, 1932, 0f))
    }

    // ---- Food search ----
    private var id = 0
    private fun off(name: String, kcal: Float, carbs: Float, scans: Int = 0, drink: Boolean = true) =
        UsdaFoodEntity(++id, name, kcal, 0f, 0f, carbs, null, "Open Food Facts", 0f, drink, scans)

    @Test fun cocacolaIsOneRowPerRealDrink() {
        val out = FoodResults.tidy(listOf(
            off("Coca-Cola Original (Coca-Cola)", 42f, 10.6f, 640), off("Coca-Cola Zero 500ml (coca-cola)", 0.2f, 0f, 440),
            off("Coca Cola Original Taste 1.5L (coca-cola)", 45f, 11.2f, 391), off("Coca-Cola Zero Caffeine Free", 0.3f, 0f, 358),
            off("zero cocacola (可口可乐)", 0f, 0f, 5), off("Cocacola zero (Cocacola)", 44f, 10.9f, 20),
            off("Cocacola zero sugar (Coca-Cola)", 0f, 0f, 9), off("Coca Cola Zero Açúcar", 0f, 0f), off("Cocacola mini zero sugar (Coke ZERO)", 0f, 0f, 37),
            off("Coca-Cola Zero zuccheri Zero caffeina", 0.2f, 0f, 131), off("Coca-Cola Zero Null Zucker", 0.2f, 0f, 90), off("Coca-Cola Gust Original", 42f, 10.6f, 80),
            off("Cocacola 3lt (Coca-Cola)", 30f, 7.5f), off("cocacola 2 lit (Coca Cola®)", 0f, 0f), off("Cocacola", 594f, 35f, 1), off("Cocacola", 0.6f, 0.1f, 2), off("Cocacola", 30f, 7.5f, 1), off("Cocacola original  500 (Coca Cola Life)", 42f, 10.6f)
        ), 20, "cocacola")
        assertEquals(listOf(42f, 0.2f, 0.3f), out.map { it.caloriesPer100g })
    }

    @Test fun onlyImpossibleRowsAreHidden() {
        assertFalse(FoodResults.implausible(off("Birell zero beer", 21f, 5f)))
        assertFalse(FoodResults.implausible(off("Vodka", 231f, 0f)))
        assertFalse(FoodResults.implausible(off("Zero sugar chocolate", 450f, 50f, drink = false).copy(fatPer100g = 35f, proteinPer100g = 8f)))
        assertTrue(FoodResults.implausible(off("Pepsi Zero Sugar", 43f, 11f)))
    }

    // ---- Habits ----
    @Test fun habitLineSurvivesFormatting() {
        val json = "{\"text\":\"When I get bored, I leave the kitchen\",\n\"short\":\"step out\"}"
        val (rest, raw) = HabitParser.split("Good day.\nFOCUS: x\n**HABIT:** $json\nMEMORY: {}")
        assertEquals("step out", HabitParser.parse(raw)!!.short)
        assertEquals("Good day.\nFOCUS: x\nMEMORY: {}", rest)
    }
}
