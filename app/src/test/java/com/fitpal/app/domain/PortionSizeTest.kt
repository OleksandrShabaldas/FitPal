package com.fitpal.app.domain

import com.fitpal.app.ml.FoodJsonParser
import com.fitpal.app.ml.FoodPrompts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Weights from measured sizes (24 Dec 2026): thin bread came back as 30-50 g, a 650 g plate as 350. */
class PortionSizeTest {

    private fun grams(name: String, n: Number, form: String, vararg cm: Number, density: Number? = null): Float =
        PortionSize.weigh(name, PortionSize.size(n.toFloat(), form, cm.map { it.toFloat() }, density?.toFloat())!!)

    private fun assertBetween(low: Number, high: Number, actual: Float) =
        assertTrue("$actual should be between $low and $high", actual in low.toFloat()..high.toFloat())

    @Test
    fun knownFoodsComeOutNearTheirRealWeight() {
        assertBetween(26, 38, grams("Toast", 1, "slab", 12, 11, 1.2, density = 0.25))
        assertBetween(48, 65, grams("Boiled egg", 1, "ball", 5.7, 4.4, 4.4, density = 1.03))
        assertBetween(150, 200, grams("Apple", 1, "ball", 7.5, 7.5, 7, density = 0.85))
        assertBetween(105, 145, grams("Banana", 1, "round", 17, 3.2, 3.2, density = 0.95))
        assertBetween(190, 250, grams("Steak", 1, "slab", 14, 9, 2, density = 1.05))
        assertBetween(100, 130, grams("Burger patty", 1, "round", 10, 10, 1.5, density = 1))
        assertBetween(150, 210, grams("Cooked rice", 1, "heap", 12, 11, 4, density = 0.75))
        assertBetween(270, 360, grams("Tea", 1, "glass", 7.5, 7.5, 8))
        assertBetween(330, 480, grams("Tomato soup", 1, "bowl", 17, 3, density = 1))
    }

    @Test
    fun airyFoodsCantBeHeavy() {
        // The model called bread as heavy as water: held to what bread can be.
        assertBetween(7, 21, grams("White bread", 1, "slab", 8, 5, 1, density = 1))
        assertBetween(5, 12, grams("Bread", 1, "slab", 8, 5, 1))
        // Dark rye really is heavier, and breaded chicken isn't bread.
        assertTrue(grams("Rye bread", 1, "slab", 8, 5, 1) > grams("Bread", 1, "slab", 8, 5, 1))
        assertBetween(130, 145, grams("Breaded chicken", 1, "slab", 16, 10, 1, density = 1))
    }

    @Test
    fun impossibleSizesAreIgnored() {
        assertNull(PortionSize.size(1f, "slab", listOf(80f, 50f, 10f), 0.3f))       // millimetres
        assertNull(PortionSize.size(1f, "slab", listOf(8f, 5f), 0.3f))              // no thickness
        assertNull(PortionSize.size(1f, "slab", listOf(8f, 5f, 0f), 0.3f))
        assertNull(PortionSize.size(1f, "slab", listOf(8f, 5f, Float.NaN), 0.3f))
        assertNull(PortionSize.size(0f, "slab", listOf(8f, 5f, 1f), 0.3f))
        assertNull(PortionSize.size(1f, "wavy", listOf(8f, 5f, 1f), 0.3f))
        assertNull(PortionSize.size(1f, "heap", listOf(50f, 50f, 20f), 0.8f))       // a bucket of food
    }

    @Test
    fun theMeasurementPullsTheGuessBothWays() {
        assertBetween(10, 20, PortionSize.combine(guess = 35f, measured = 12f))
        assertBetween(500, 600, PortionSize.combine(guess = 350f, measured = 650f))
        assertEquals(100f, PortionSize.combine(100f, 100f), 0f)
        // Ten times apart is a slip in the measuring, not a portion.
        assertEquals(100f, PortionSize.combine(100f, 1_000f), 0f)
        assertEquals(100f, PortionSize.combine(100f, 5f), 0f)
        // Nothing to go on, on one side.
        assertEquals(80f, PortionSize.combine(80f, 0f), 0f)
        assertEquals(80f, PortionSize.combine(0f, 80f), 0f)
    }

    @Test
    fun aWeightInTheNoteIsNoticed() {
        listOf("650g", "650 g in total", "about 1.5 kg", "330ml", "12 oz steak", "хліб 15 г", "200 грамів", "Bread is 15 g each")
            .forEach { assertTrue(it, PortionSize.statesWeight(it)) }
        listOf("", "Ate half", "Large portion", "3 large eggs", "2 glasses of milk", "2 good slices", "Homemade")
            .forEach { assertFalse(it, PortionSize.statesWeight(it)) }
    }

    // ---- Through the reader, as the online AI answers ----

    private fun item(name: String, grams: Int, size: String? = null) =
        """{"name":"$name",${size?.let { "\"size\":$it," }.orEmpty()}"grams":$grams,"kcalPer100g":100,"proteinPer100g":0,"fatPer100g":0,"carbsPer100g":25}"""

    private fun plate(vararg foods: String) = """{"scale":"fork 19 cm, so the plate is 26 cm","foods":[${foods.joinToString(",")}],"dishCandidates":[]}"""

    private val bread = """{"n":3,"form":"slab","cm":[8,5,1],"gPerMl":0.28}"""

    @Test
    fun threeThinSlicesOfBread() {
        val raw = plate("""{"name":"Bread","isDrink":false,"grams":105,"items":[${item("White bread", 105, bread)}],"choices":[]}""")
        val food = FoodJsonParser.parseVisionResult(raw).foods.single()
        // 10-20 g each, where it used to say 35.
        assertBetween(30, 60, food.totalGrams)
        assertEquals("the dish's weight is its items'", food.totalGrams, food.estimatedGrams, 0.01f)
        // With a weight in the note, nothing is measured.
        assertEquals(105f, FoodJsonParser.parseVisionResult(raw, measure = false).foods.single().totalGrams, 0.01f)
    }

    @Test
    fun aHeapedPlateGrows() {
        val raw = plate("""{"name":"Chicken with rice and broccoli","isDrink":false,"grams":350,"items":[
            ${item("Cooked rice", 150, """{"n":1,"form":"heap","cm":[17,14,4],"gPerMl":0.78}""")},
            ${item("Chicken breast", 120, """{"n":2,"form":"slab","cm":[11,7,1.8],"gPerMl":1.05}""")},
            ${item("Broccoli", 75, """{"n":6,"form":"ball","cm":[4.5,4.5,4.5],"gPerMl":0.4}""")},
            ${item("Olive oil", 5)}],"choices":[]}""")
        val food = FoodJsonParser.parseVisionResult(raw).foods.single()
        assertBetween(550, 700, food.totalGrams)
        assertEquals("oil has no size and keeps its weight", 5f, food.ingredients.last().grams, 0f)
    }

    @Test
    fun aMixedDishIsMeasuredAsAWhole() {
        val raw = plate("""{"name":"Okroshka","isDrink":false,"size":{"n":1,"form":"bowl","cm":[18,18,5],"gPerMl":1},"grams":400,
            "items":[${item("Kefir", 200)},${item("Potato", 100)},${item("Ham", 100)}],"choices":[]}""")
        val food = FoodJsonParser.parseVisionResult(raw).foods.single()
        assertBetween(600, 780, food.totalGrams)
        // The split stays: kefir is half of it.
        assertEquals(0.5f, food.ingredients[0].grams / food.totalGrams, 0.001f)
    }

    @Test
    fun aSoupWithBreadInItsNameWeighsLikeSoup() {
        fun total(name: String) = FoodJsonParser.parseVisionResult(plate("""{"name":"$name","isDrink":false,
            "size":{"n":1,"form":"bowl","cm":[17,17,4],"gPerMl":1},"grams":500,
            "items":[${item("Chicken broth", 400)},${item("White bread", 100)}],"choices":[]}""")).foods.single().totalGrams
        assertEquals(total("Chicken soup"), total("Chicken soup with bread"), 0f)
        assertBetween(500, 620, total("Chicken soup with bread"))
    }

    @Test
    fun aDishWhoseItemsWereAllMeasuredIsNotMeasuredTwice() {
        val dishSize = """"size":{"n":1,"form":"heap","cm":[26,26,8],"gPerMl":1},"""
        fun raw(size: String) = plate("""{"name":"Bread","isDrink":false,$size"grams":105,"items":[${item("White bread", 105, bread)}],"choices":[]}""")
        assertEquals(
            FoodJsonParser.parseVisionResult(raw("")).foods.single().totalGrams,
            FoodJsonParser.parseVisionResult(raw(dishSize)).foods.single().totalGrams, 0f
        )
    }

    @Test
    fun anAnswerWithoutSizesReadsAsBefore() {
        val raw = """{"foods":[{"name":"Bread","isDrink":false,"grams":60,"items":[${item("White bread", 60)}],"choices":[]}],"dishCandidates":[]}"""
        assertEquals(60f, FoodJsonParser.parseVisionResult(raw).foods.single().totalGrams, 0f)
        // Broken sizes too.
        listOf("null", "\"big\"", "{}", """{"form":"slab","cm":"8x5"}""", """{"form":"slab","cm":["a",5,1]}""").forEach { size ->
            val odd = plate("""{"name":"Bread","isDrink":false,"grams":60,"items":[${item("White bread", 60, size)}],"choices":[]}""")
            assertEquals(size, 60f, FoodJsonParser.parseVisionResult(odd).foods.single().totalGrams, 0f)
        }
    }

    @Test
    fun theOnlinePromptOffersOnlyFormsTheReaderKnows() {
        val prompt = FoodPrompts.visionOnline("")
        listOf("slab", "round", "ball", "heap", "bowl", "glass").forEach {
            assertTrue(it, Regex("\\b$it \\(").containsMatchIn(prompt))
            assertTrue(it, PortionSize.Form.of(it) != null)
        }
        // The worked example has to agree with our own sum, or it teaches the model the wrong one.
        assertEquals(122f, grams("Crepe", 2, "round", 20, 20, 0.3, density = 0.65), 1f)
        assertTrue(prompt.contains(""""size":{"n":2,"form":"round","cm":[20,20,0.3],"gPerMl":0.65},"grams":122"""))
    }
}
