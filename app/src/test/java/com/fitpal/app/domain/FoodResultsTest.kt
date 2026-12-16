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
        assertEquals(listOf("Fanta Grape Soda Can, 12 fl oz", "Fanta Apple Soda Can, 12 fl oz"), out.map { it.description })
    }

    @Test fun differentCaloriesStayApart() {
        val out = FoodResults.tidy(listOf(food(1, "Fanta Orange", 29f), food(2, "Fanta Orange (Fanta)", 3f)), 10)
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
