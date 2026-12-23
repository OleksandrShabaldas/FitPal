package com.fitpal.app.domain

import com.fitpal.app.domain.model.DetectedFood
import com.fitpal.app.domain.model.DietaryRuleKind
import com.fitpal.app.domain.model.Ingredient
import com.fitpal.app.domain.model.MealContext
import com.fitpal.app.domain.model.PlannedRecipe
import com.fitpal.app.domain.model.RecipeIngredient
import com.fitpal.app.domain.model.RecipeStep
import com.fitpal.app.domain.model.RuledDish
import com.fitpal.app.domain.model.TagItem
import com.fitpal.app.domain.model.TagSettings
import com.fitpal.app.domain.model.combine
import com.fitpal.app.domain.model.combineRules
import com.fitpal.app.domain.model.combinedName
import com.fitpal.app.domain.model.namedLike
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The 23 December changes (docs/redesign/23): Cola Zero, tags inside tags, combining dishes, kitchen units. */
class Dec23ChangesTest {

    // ---- Cola Zero ----

    @Test fun `a can of any coke zero is 32 mg, diet coke stays higher`() {
        listOf("Cola Zero", "Coke Zero", "Coca-Cola Zero", "Coca-Cola Zero Sugar", "Coca Cola Zero", "Cocacola zero").forEach {
            assertEquals(it, 32f, Caffeine.estimateMg(it, 330f)!!, 0.5f)
            assertTrue(it, Drinks.isZeroCalorie(it))
        }
        assertEquals(43f, Caffeine.estimateMg("Diet Coke", 330f)!!, 0.5f)
        assertEquals(33f, Caffeine.estimateMg("Coca-Cola", 330f)!!, 0.5f)
        assertFalse(Drinks.isZeroCalorie("Cola"))
    }

    @Test fun `cola zero sits between green and black tea and is not starred`() {
        assertEquals(listOf("Green tea", "Cola Zero", "Black tea"), Caffeine.DEFAULT_DRINKS.take(3).map { it.label })
        assertFalse(Caffeine.quickDrinks(Caffeine.DEFAULT_DRINKS, Caffeine.DEFAULT_QUICK_DRINKS).any { it.label == "Cola Zero" })
    }

    // ---- Tags inside tags ----

    private val party = MealContext.inside("Social", "Birthday party")
    private val movie = MealContext.inside("Social", "Movie night")

    @Test fun `an inside tag brings its main tag, and goes with it`() {
        val on = MealContext.toggle(MealContext.toggle(setOf("Home"), party), movie)
        assertEquals(setOf("Home", "Social", party, movie), on)
        assertEquals(setOf("Home", "Social", movie), MealContext.toggle(on, party))
        assertEquals(setOf("Home"), MealContext.toggle(on, "Social"))
    }

    @Test fun `tags survive the column and read well`() {
        val on = setOf("Social", party, movie, "Home")
        val column = MealContext.format(on)
        assertEquals("Home, Social > Birthday party, Social > Movie night", column)
        assertEquals(on, MealContext.parse(column))
        assertEquals("Home · Social: Birthday party, Movie night", MealContext.display(column))
        // Older meals, unchanged.
        assertEquals(setOf("Home", "Family meal"), MealContext.parse("Home, Family meal"))
        assertEquals("Restaurant", MealContext.display("Restaurant"))
        assertNull(MealContext.display(null as String?))
        assertNull(MealContext.format(emptySet()))
    }

    @Test fun `an inside tag never counts as a feeling`() {
        val tags = TagSettings(situation = listOf(TagItem("Work", inside = listOf(TagItem("Stressed")))))
        val (situation, feelings) = tags.split(setOf("Work", MealContext.inside("Work", "Stressed"), "Stressed"))
        assertEquals(setOf("Work", "Work > Stressed"), situation)
        assertEquals(setOf("Stressed"), feelings)
    }

    @Test fun `names cannot hold what separates tags`() {
        assertEquals("Mom Dad me", TagSettings.clean(" Mom, Dad > me "))
        assertEquals(TagSettings.MAX_NAME, TagSettings.clean("x".repeat(80)).length)
        val social = TagSettings.DEFAULT_SITUATION.first { it.name == "Social" }
        assertFalse(social.canAddInside("movie NIGHT"))
        assertFalse(social.canAddInside(" , "))
        assertTrue(social.canAddInside("Game night"))
        val own = TagSettings(situation = listOf(TagItem("Gym day"))).withInside("Gym day", "After, legs")
        assertEquals(listOf("After legs"), own.situation[0].shownInside)
    }

    // ---- Combine ----

    private fun ing(name: String, grams: Float, kcal: Float, drink: Boolean = false, water: Float = 0f) =
        Ingredient(name, grams, kcal, 0f, 0f, 0f, waterMlPer100g = water, isDrink = drink)

    @Test fun `the name comes from the parts`() {
        assertEquals(
            "Low-fat cottage cheese with sour cream & calorie-free chocolate dressing",
            combinedName(listOf("Low-fat cottage cheese" to 183f, "Sour cream" to 90f, "Calorie-free chocolate dressing" to 0f))
        )
        assertEquals("Cod with chips & peas", combinedName(listOf("Peas" to 40f, "Cod with chips" to 700f)))
        assertEquals("Ribs with BBQ sauce", combinedName(listOf("Ribs" to 700f, "BBQ sauce" to 60f)))
        assertEquals("Egg", combinedName(listOf("Egg" to 70f, "egg" to 70f)))
    }

    // ---- Food limits when combining ----

    @Test fun `joining never makes more of a dish count toward a limit`() {
        val fries = RuledDish(setOf(DietaryRuleKind.FRIED), emptyMap(), listOf("Fries", "Oil"))
        val salad = RuledDish(emptySet(), emptyMap(), listOf("Lettuce"))
        val (kinds, parts) = combineRules(listOf(salad, fries))
        assertEquals(setOf(DietaryRuleKind.FRIED), kinds)
        assertEquals(setOf("fries", "oil"), parts[DietaryRuleKind.FRIED])
        assertTrue(combineRules(listOf(fries, fries)).second.isEmpty())
    }

    // ---- Units ----

    @Test fun `units as people count them`() {
        fun u(name: String, g: Float) = KitchenUnits.label(name, g, null)
        assertEquals("3×", u("Eggs", 150f))
        assertEquals("2 tbsp", u("Sour cream", 30f))
        assertEquals("1×", u("Banana", 100f))
        assertEquals("½×", u("Banana", 50f))
        assertEquals("4 slices", u("Bread", 120f))
        assertEquals("1 tsp", u("Vegetable oil", 5f))
        assertEquals("1 pinch", u("Salt", 1f))
        assertEquals("1 pinch", u("Salt", 0.5f))
        assertEquals("2 tbsp", u("Water", 30f))
        assertEquals("2 cloves", u("Garlic", 8f))
        assertEquals("about 1½×", u("Eggs", 85f))
    }

    @Test fun `what you would weigh has no unit`() {
        listOf(
            "Low fat cottage cheese" to 250f, "Frozen blueberries" to 150f, "Chicken breast" to 180f, "Water" to 500f, "Tuna in oil" to 100f, "Milk chocolate" to 20f,
            "Ice cream" to 60f, "Tomato sauce" to 120f, "Canned tomatoes" to 200f, "Basmati rice" to 70f, "Egg noodles" to 80f, "Sugar snap peas" to 60f, "Bell pepper" to 25f, "Banana" to 0f
        ).forEach { (n, g) -> assertNull(n, KitchenUnits.label(n, g, null)) }
    }

    @Test fun `the AI unit wins, a silly one is ignored`() {
        assertEquals("6 slices", KitchenUnits.label("Bread", 120f, KitchenUnits.fromAi("slices", 20f)))
        assertNull(KitchenUnits.fromAi("cup", 150f))
        assertNull(KitchenUnits.fromAi("tbsp", 200f))
        assertNull(KitchenUnits.fromAi("piece", null))
        assertNull(KitchenUnits.fromAi("", 50f))
        assertEquals(15f, KitchenUnits.fromAmount("2 tbsp (30 g)")!!.grams, 0.01f)
        assertNull(KitchenUnits.fromAmount("250 g"))
    }

    @Test fun `ml for what pours`() {
        assertEquals("ml", KitchenUnits.massUnit("Water", false))
        assertEquals("ml", KitchenUnits.massUnit("Whole milk", false))
        assertEquals("g", KitchenUnits.massUnit("Milk powder", false))
        assertEquals("g", KitchenUnits.massUnit("Watermelon", false))
    }

    @Test fun `the units of a recipe follow its steps, portions and edits`() {
        val r = RecipeAmounts.bind(
            PlannedRecipe(
                name = "Toast", mealType = "breakfast",
                ingredients = listOf("Bread" to 120f, "Eggs" to 150f, "Sour cream" to 30f).map { RecipeIngredient(ing(it.first, it.second, 100f), have = true) },
                steps = listOf(RecipeStep("Cut {{6 slices (120 g)|Bread}} of bread. Beat {{100 g|Eggs}} of eggs, keep {{50 g|Eggs}} for later, with {{2 tbsp (30 g)|Sour cream}} sour cream."))
            )
        )
        fun shown(x: PlannedRecipe) = x.ingredients.map { RecipeAmounts.shown(it, x).let { u -> u.unit to u.amount } }
        assertEquals(listOf("6 slices" to "120 g", "3×" to "150 g", "2 tbsp" to "30 g"), shown(r))
        assertEquals(listOf("12 slices" to "240 g", "6×" to "300 g", "4 tbsp" to "60 g"), shown(r.copy(servings = 2)))
        // What the step itself uses.
        assertEquals(listOf("6 slices" to "120 g", "2×" to "100 g", "2 tbsp" to "30 g"), RecipeAmounts.usesOf(r.steps[0], r).map { it.unit to it.amount })
    }
}

/** Dishes as the review pages hold them, and what is stored as JSON. */
class Dec23AndroidTest {
    private fun dish(label: String, vararg i: Ingredient, drink: Boolean = false, servings: Int = 1) =
        DetectedFood(label, 1f, android.graphics.RectF(), i.sumOf { it.grams.toDouble() }.toFloat(), i.toList(), isDrink = drink, servings = servings)

    @Test fun `combining keeps every amount and drops the joined dishes`() {
        val foods = listOf(
            dish("Low-fat cottage cheese", Ingredient("Cottage cheese", 250f, 73f, 12f, 1f, 3f), servings = 2),
            dish("Coffee", Ingredient("Coffee", 200f, 1f, 0f, 0f, 0f, waterMlPer100g = 99f), drink = true),
            dish("Sour cream", Ingredient("Sour cream", 45f, 200f, 2f, 19f, 4f))
        )
        val joined = foods.combine(0, listOf(2))!!
        assertEquals(listOf("Low-fat cottage cheese with sour cream", "Coffee"), joined.map { it.label })
        assertEquals(foods.sumOf { it.totalCalories.toDouble() }, joined.sumOf { it.totalCalories.toDouble() }, 0.01)
        assertEquals(1, joined[0].servings)
        assertFalse(joined[0].isDrink)
        // Milk-in-the-cereal: a drink joined by hand still counts its water as drinks.
        val mixed = foods.combine(0, listOf(1))!!
        assertEquals(198f, mixed[0].drinkWaterMl, 0.1f)
        assertNull(foods.combine(0, emptyList()))
        assertNull(foods.combine(9, listOf(1)))
        assertEquals("Sunday", foods.combine(0, listOf(1, 2))!!.namedLike("Sunday")[0].label)
    }

    @Test fun `tag lists saved before 2_22 get the built-in inside tags, later ones keep the users own`() {
        val old = TagSettings.fromJson("""{"situation":[{"name":"Social","builtIn":true,"hidden":false},{"name":"Gym","builtIn":false}],"feelings":[]}""")
        assertTrue("Movie night" in old.situation[0].shownInside)
        assertTrue(old.situation[1].inside.isEmpty())
        val emptied = old.copy(situation = listOf(old.situation[0].copy(inside = emptyList())))
        assertTrue(TagSettings.fromJson(emptied.toJson()).situation[0].inside.isEmpty())
        assertEquals(old, TagSettings.fromJson(old.toJson()))
    }

    @Test fun `units survive saving a recipe`() {
        val r = PlannedRecipe("T", "lunch", ingredients = listOf(RecipeIngredient(Ingredient("Bread", 120f, 250f, 8f, 3f, 45f), true, unit = KitchenUnit("slice", 20f))), bound = true)
        val back = com.fitpal.app.data.local.MealJson.decodeRecipe(com.fitpal.app.data.local.MealJson.encodeRecipe(r))!!
        assertEquals(KitchenUnit("slice", 20f), back.ingredients[0].unit)
    }
}
