package com.fitpal.app.ml

import com.fitpal.app.data.local.MealJson
import com.fitpal.app.domain.FoodGroups
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** FitLand grows from each ingredient's food group: every prompt has to ask for it, and the answer has to survive. */
class FoodGroupParsingTest {
    private fun item(name: String, group: String?) =
        """{"name":"$name","grams":100,"kcalPer100g":100,"proteinPer100g":5,"fatPer100g":2,"carbsPer100g":15${group?.let { ""","group":"$it"""" } ?: ""}}"""

    @Test
    fun theGroupIsReadAndSaved() {
        val food = FoodJsonParser.parseFoods("""{"foods":[{"name":"Bowl","isDrink":false,"grams":400,"items":[${item("Kasha", "grain")},${item("Pepper strips", "Vegetable")},${item("Thing", "<group>")},${item("Tofu", null)}]}]}""").single()
        assertEquals(listOf("grain", "veg", null, null), food.ingredients.map { it.group })
        val back = MealJson.decodeIngredients(MealJson.encodeIngredients(food.ingredients))
        assertEquals(food.ingredients.map { it.group }, back.map { it.group })
        assertEquals("legume", FoodGroups.of(back[3].name, back[3].group))
        // Meals saved before there were groups.
        assertNull(MealJson.decodeIngredients("""[{"name":"Rice","grams":100,"kcal100":130}]""").single().group)
    }

    @Test
    fun everyFoodPromptAsksForIt() {
        val soup = FoodJsonParser.parseFoods("""{"foods":[{"name":"Soup","grams":100,"items":[${item("Carrot", "veg")}]}]}""").single()
        val prompts = mapOf(
            "describe" to FoodPrompts.describe("soup"), "describeOnline" to FoodPrompts.describeOnline("soup"), "vision" to FoodPrompts.vision(""), "visionOnline" to FoodPrompts.visionOnline(""),
            "editFood" to FoodPrompts.editFood(soup, "more carrot"), "plannerOnline" to FoodPrompts.plannerOnline("", "today", listOf("lunch"), emptyList()), "planner" to FoodPrompts.planner("", "today", listOf("lunch"), emptyList())
        )
        prompts.forEach { (name, text) ->
            assertTrue("$name lacks the rule", FoodGroups.PROMPT_RULE in text)
            assertTrue("$name lacks the field", "\"group\":" in text)
        }
    }
}
