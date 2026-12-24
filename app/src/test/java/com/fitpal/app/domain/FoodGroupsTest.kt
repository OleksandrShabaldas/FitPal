package com.fitpal.app.domain

import com.fitpal.app.domain.FoodGroups.DAIRY
import com.fitpal.app.domain.FoodGroups.DRINK
import com.fitpal.app.domain.FoodGroups.EGG
import com.fitpal.app.domain.FoodGroups.FAT
import com.fitpal.app.domain.FoodGroups.FISH
import com.fitpal.app.domain.FoodGroups.FRUIT
import com.fitpal.app.domain.FoodGroups.GRAIN
import com.fitpal.app.domain.FoodGroups.LEGUME
import com.fitpal.app.domain.FoodGroups.MEAT
import com.fitpal.app.domain.FoodGroups.NUT
import com.fitpal.app.domain.FoodGroups.OTHER
import com.fitpal.app.domain.FoodGroups.SWEET
import com.fitpal.app.domain.FoodGroups.VEG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What an ingredient mostly is (FitLand, docs/redesign/game/spec.md). */
class FoodGroupsTest {

    @Test
    fun namesFindTheirGroup() {
        val want = mapOf(
            "Rolled oats" to GRAIN, "Whole wheat bread" to GRAIN, "Cooked white rice" to GRAIN, "Mashed potatoes" to GRAIN, "Spaghetti" to GRAIN, "Cheese pizza" to GRAIN,
            "Broccoli" to VEG, "Cherry tomatoes" to VEG, "Sweet potato" to VEG, "Red onion" to VEG, "Green beans" to VEG, "Butternut squash" to VEG, "Bell peppers" to VEG,
            "Blueberries" to FRUIT, "Apple" to FRUIT, "Bananas" to FRUIT, "Lemon" to FRUIT,
            "Chicken breast" to MEAT, "Ground beef" to MEAT, "Prague ham" to MEAT, "Baked salmon fillet" to FISH, "Shrimps" to FISH, "Canned tuna in water" to FISH,
            "Scrambled eggs" to EGG, "Boiled egg" to EGG, "Cheddar cheese" to DAIRY, "Greek yogurt" to DAIRY, "Cottage cheese" to DAIRY,
            "Lentils" to LEGUME, "Chickpeas" to LEGUME, "Tofu" to LEGUME, "Black beans" to LEGUME, "Peanut butter" to NUT, "Walnuts" to NUT, "Chia seeds" to NUT,
            "Milk chocolate" to SWEET, "Apple pie" to SWEET, "Honey" to SWEET, "Olive oil" to FAT, "Butter" to FAT, "Mayonnaise" to FAT,
            "Orange juice" to DRINK, "Latte" to DRINK, "Coca-Cola" to DRINK, "Fish sauce" to OTHER, "Chicken stock" to OTHER, "Salt" to OTHER
        )
        val wrong = want.filter { (name, group) -> FoodGroups.guess(name) != group }.map { "${it.key}: ${FoodGroups.guess(it.key)}, want ${it.value}" }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun theAisWordWinsAndIsReadLeniently() {
        assertEquals(VEG, FoodGroups.of("Mystery thing", "Vegetables"))
        assertEquals(GRAIN, FoodGroups.of("Apple", "grain"))
        assertEquals(FISH, FoodGroups.clean(" Seafood "))
        assertNull(FoodGroups.clean("<group>"))
        assertNull(FoodGroups.clean(""))
        assertNull(FoodGroups.clean("null"))
        assertEquals(FRUIT, FoodGroups.of("Apple", "<group>"))
    }

    @Test
    fun aMixedDishIsOnlyPartlyGrain() {
        assertEquals(0.5f, FoodGroups.grainShare("Margherita pizza"), 0f)
        assertEquals(1f, FoodGroups.grainShare("Rice"), 0f)
    }
}
