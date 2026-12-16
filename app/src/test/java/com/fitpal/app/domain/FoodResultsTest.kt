package com.fitpal.app.domain

import com.fitpal.app.data.local.entity.UsdaFoodEntity
import com.fitpal.app.data.repository.FoodResults
import org.junit.Assert.assertEquals
import org.junit.Test

class FoodResultsTest {
    private fun food(id: Int, name: String, kcal: Float, carbs: Float = 10f, cat: String? = "Branded", drink: Boolean = false) =
        UsdaFoodEntity(id, name, kcal, 0f, 0f, carbs, null, cat, 0f, drink)

    @Test fun packSizesMerge() {
        val out = FoodResults.tidy(listOf(
            food(1, "Fanta Grape Soda Can, 12 fl oz", 48f),
            food(2, "Fanta Grape Soda Can, 16 fl oz", 48f),
            food(3, "Fanta Apple Soda Can, 12 fl oz", 47f)
        ), 10)
        // A merged row is named without the sizes it stands for; a single row keeps its name.
        assertEquals(listOf("Fanta Grape Soda", "Fanta Apple Soda Can, 12 fl oz"), out.map { it.description })
    }

    /** The rows from the 2.20 test screenshot: one row per real recipe. */
    @Test fun pepsiSearchShowsOneRowPerRecipe() {
        val off = "Open Food Facts"
        val out = FoodResults.tidy(listOf(
            food(1, "Pepsi (Pepsi)", 42f, cat = off, drink = true),
            food(2, "Pepsi 0.5 (Pepsi)", 28f, cat = off, drink = true),
            food(3, "Pepsi 0.85 (Pepsi)", 28f, cat = off, drink = true),
            food(4, "Pepsi 1.5 (Pepsico)", 43f, cat = off, drink = true),
            food(5, "Pepsi puszka (Pepsi)", 28f, cat = off, drink = true),
            food(6, "Pepsi Zero (Pepsi)", 1f, cat = off, drink = true),
            food(7, "Pepsi 330ML Max Soft Drink (Pepsi)", 0f, cat = off, drink = true),
            food(8, "Pepsi, cola", 42f),
            food(9, "Pepsi next 12 fl oz can", 17f),
            food(10, "Pepsi next 20 oz pl bot", 17f),
            food(11, "Pepsi next 12 fl oz can", 16f),
            food(12, "Pepsi soda, 2 liter, 4 count", 41f)
        ), 30)
        assertEquals(
            listOf("Pepsi" to 42f, "Pepsi" to 28f, "Pepsi Zero" to 1f, "Pepsi 330ML Max Soft Drink" to 0f, "Pepsi next" to 17f),
            out.map { it.description to it.caloriesPer100g }
        )
    }

    @Test fun brandShownOnlyWhenItAddsSomething() {
        assertEquals("Pepsi", FoodResults.withoutRedundantBrand("Pepsi (Pepsi)"))
        assertEquals("Pepsi 1.5", FoodResults.withoutRedundantBrand("Pepsi 1.5 (Pepsico)"))
        assertEquals("Cola (Kofola)", FoodResults.withoutRedundantBrand("Cola (Kofola)"))
    }

    @Test fun differentCaloriesStayApart() {
        val out = FoodResults.tidy(listOf(food(1, "Fanta Orange", 29f), food(2, "Fanta Orange (Fanta)", 3f)), 10)
        // …and the redundant "(Fanta)" goes: both rows read "Fanta Orange", told apart by their calories.
        assertEquals(2, out.size)
    }

    @Test fun capitalsBecomeSentenceCase() {
        assertEquals("Fanta, soda, orange", FoodResults.displayName("FANTA, SODA, ORANGE"))
        assertEquals("Fanta 1L (Fante)", FoodResults.displayName("Fanta 1L (Fante)"))
    }

    @Test fun emptyProductsHiddenButZeroDrinksKept() {
        val out = FoodResults.tidy(listOf(
            food(1, "Mystery bar", 0f, carbs = 0f),
            food(2, "Still water", 0f, carbs = 0f, cat = "Open Food Facts", drink = true)
        ), 10)
        assertEquals(listOf("Still water"), out.map { it.description })
    }

    @Test fun energyFromKjThenMacros() {
        assertEquals(50f, FoodEnergy.kcalPer100g(0f, 0f, 0f, 12.5f), 0.01f)
        assertEquals(100f, FoodEnergy.kcalPer100g(0f, 0f, 0f, 0f, kj = 418.4f), 0.01f)
        assertEquals(29f, FoodEnergy.kcalPer100g(29f, 0f, 0f, 12.5f), 0.01f)
    }
}
