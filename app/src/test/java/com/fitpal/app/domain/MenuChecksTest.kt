package com.fitpal.app.domain

import com.fitpal.app.domain.model.MenuAnswer
import com.fitpal.app.domain.model.MenuCategory
import com.fitpal.app.domain.model.MenuDish
import com.fitpal.app.domain.model.MenuPick
import com.fitpal.app.ml.FoodJsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuChecksTest {

    private fun dish(name: String, kcal: Float, desc: String = "") = MenuDish(name, description = desc, kcal = kcal, protein = 20f, fat = 10f, carbs = 30f)
    private fun pick(name: String, kcal: Float, c: MenuCategory) = MenuPick(name, c, c.id, "why", kcal = kcal, protein = 20f, fat = 10f, carbs = 30f)

    private fun today(left: Float? = 1000f, allergies: Set<String> = emptySet(), room: Map<String, Float> = emptyMap(), tags: (String) -> Set<String> = { emptySet() }, fasting: String? = null) =
        MenuChecks.Today(left, allergies, room, tags, fasting)

    private val answer = MenuAnswer(
        "Trattoria",
        listOf(dish("Sea bass", 610f), dish("Pesto pasta", 800f, "basil, pine nuts, parmesan"), dish("Tiramisu", 450f)),
        listOf(pick("Sea bass", 610f, MenuCategory.PROTEIN), pick("Pesto pasta", 800f, MenuCategory.HUNGRY), pick("Tiramisu", 450f, MenuCategory.SWEET))
    )

    @Test
    fun `allergens in the description drop the pick`() {
        val r = MenuChecks.apply(answer, today(allergies = setOf("nuts")))
        assertFalse(r.picks.any { it.dish == "Pesto pasta" })
    }

    @Test
    fun `picks over what's left are dropped`() {
        val r = MenuChecks.apply(answer, today(left = 700f))
        assertEquals(listOf("Sea bass", "Tiramisu"), r.picks.map { it.dish })
        assertFalse(r.nothingFits)
    }

    @Test
    fun `when nothing fits the closest stays and says so`() {
        val r = MenuChecks.apply(answer, today(left = 200f))
        assertEquals(listOf("Tiramisu"), r.picks.map { it.dish })
        assertTrue(r.nothingFits)
    }

    @Test
    fun `a food limit cap drops a pick that would cross it`() {
        val r = MenuChecks.apply(answer, today(room = mapOf("dessert" to 300f), tags = { if (it == "Tiramisu") setOf("dessert") else emptySet() }))
        assertFalse(r.picks.any { it.dish == "Tiramisu" })
    }

    @Test
    fun `fasting keeps picks with a note`() {
        val r = MenuChecks.apply(answer, today(fasting = "after your fast opens at 12:00"))
        assertTrue(r.picks.all { it.note.contains("12:00") })
    }

    @Test
    fun `parser reads a menu and drops picks naming no dish`() {
        val raw = """{"restaurant":"Nonna","dishes":[{"name":"Sea bass","grams":380,"kcal":0,"protein":42,"fat":24,"carbs":48,"fiber":4},{"name":"Cola","printedKcal":true,"kcal":139,"isDrink":true}],
            "picks":[{"dish":"sea bass","category":"protein","label":"Protein boost","why":"x"},{"dish":"Unicorn steak","category":"hungry"}]}"""
        val a = FoodJsonParser.parseMenu(raw)
        assertNotNull(a)
        a!!
        assertEquals(2, a.dishes.size)
        assertEquals(1, a.picks.size)
        assertEquals("Sea bass", a.picks[0].dish)
        assertEquals(MenuCategory.PROTEIN, a.picks[0].category)
        // Calories from the macros when not printed; printed ones kept.
        assertEquals(4f * 42 + 9f * 24 + 4f * 44 + 2f * 4, a.dishes[0].kcal, 0.5f)
        assertEquals(139f, a.dishes[1].kcal, 0.01f)
        assertEquals(380f, a.picks[0].grams, 0.01f)
        // Round trip through storage.
        assertEquals(a, MenuAnswer.fromJson(a.toJson()))
    }
}
