package com.fitpal.app.ml

import com.fitpal.app.domain.DescriptionCoverage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Nothing the user typed may vanish (24 Dec 2026: five foods typed, two came back, and the sauce was its own dish). */
class DescriptionReaderTest {
    private val meal = "шашлык с аджыкой, салат мимоза, салат оливье, shrimps, orange juice"

    private fun item(name: String) = """{"name":"$name","grams":100,"kcalPer100g":100,"proteinPer100g":5,"fatPer100g":2,"carbsPer100g":15}"""
    private fun food(name: String, said: String?, items: List<String> = listOf(name), drink: Boolean = false) =
        """{"name":"$name",${said?.let { """"said":["$it"],""" } ?: ""}"isDrink":$drink,"grams":100,"items":[${items.joinToString(",") { item(it) }}],"choices":[]}"""

    private val shashlyk = food("Pork shashlyk", "шашлык")
    private val adjika = food("Adjika", "аджыкой")
    private val mimosa = food("Mimosa salad", "салат мимоза", listOf("Egg", "Canned fish", "Mayonnaise"))
    private val olivier = food("Olivier salad", "салат оливье", listOf("Potato", "Ham", "Mayonnaise"))
    private val shrimps = food("Shrimps", "shrimps")
    private val juice = food("Orange juice", "orange juice", drink = true)
    private val everything = listOf("Pork shashlyk with adjika", "Mimosa salad", "Olivier salad", "Shrimps", "Orange juice")

    private class Run(val names: List<String>, val missing: List<String>, val prompts: List<String>)

    private fun read(text: String, vararg answers: String, rounds: Int = 2): Run = runBlocking {
        val prompts = mutableListOf<String>()
        var missing = listOf("never reported")
        val foods = DescriptionReader(rounds, FoodPrompts::describeOnline, { missing = it }) { prompt, _ ->
            prompts += prompt
            answers.getOrNull(prompts.size - 1) ?: throw GeminiUnavailableException("no more answers")
        }.read(text)
        Run(foods.map { it.label }, missing, prompts)
    }

    private fun foods(vararg f: String) = """{"foods":[${f.joinToString(",")}]}"""

    @Test fun `the reported meal - two foods back, the rest is asked for and found`() {
        val r = read(meal, foods(shashlyk, adjika), foods(mimosa, olivier, shrimps, juice))
        assertEquals(everything, r.names)
        assertEquals(emptyList<String>(), r.missing)
        assertEquals(2, r.prompts.size)
        assertTrue(r.prompts[1].contains("\"салат мимоза\", \"салат оливье\", \"shrimps\", \"orange juice\""))
    }

    @Test fun `a full answer costs one request, and the sauce still joins its dish`() {
        val r = read(meal, foods(shashlyk, adjika, mimosa, olivier, shrimps, juice))
        assertEquals(everything, r.names)
        assertEquals(1, r.prompts.size)
    }

    @Test fun `a list closed too early keeps what came after it`() {
        val r = read(meal, """{"foods":[$shashlyk,$adjika]},$mimosa,$olivier,$shrimps,$juice]}""")
        assertEquals(everything, r.names)
        assertEquals(1, r.prompts.size)
    }

    @Test fun `a cut-off or broken answer is completed`() {
        val cut = read(meal, """{"foods":[$shashlyk,$adjika,{"name":"Mimosa salad","said":["салат ми""", foods(mimosa, olivier, shrimps, juice))
        assertEquals(everything, cut.names)
        val broken = read(meal, foods(shashlyk, adjika, mimosa.replace(",\"isDrink\"", " \"isDrink\""), olivier, shrimps, juice), foods(mimosa))
        assertEquals(everything.toSet(), broken.names.toSet())
        assertEquals(emptyList<String>(), broken.missing)
    }

    @Test fun `what can't be placed is reported, never hidden`() {
        val offline = read(meal, foods(shashlyk, adjika, mimosa, olivier))
        assertEquals(everything.take(3), offline.names)
        assertEquals(listOf("shrimps", "orange juice"), offline.missing)
        assertEquals(listOf("shrimps", "orange juice"), read(meal, foods(shashlyk, adjika, mimosa, olivier), foods()).missing)
    }

    @Test fun `one dish that claims the whole text isn't believed`() {
        val r = read(meal, foods(food("Pork shashlyk", meal)), """{"notFood":["шашлык"],"foods":[$adjika,$mimosa,$olivier,$shrimps,$juice]}""")
        assertEquals(emptyList<String>(), r.missing)
        assertTrue(r.names.containsAll(everything.drop(1)))
    }

    @Test fun `a small model that never says what covers what goes by the count`() {
        val short = read("borscht, bread, tea", foods(food("Borscht", null, listOf("Beetroot", "Cabbage"))), foods(food("Bread", null), food("Tea", null, drink = true)), rounds = 4)
        assertEquals(listOf("Borscht", "Bread", "Tea"), short.names)
        assertEquals(emptyList<String>(), short.missing)
        assertEquals(1, read("борщ, хлеб", foods(food("Borscht", null), food("Bread", null))).prompts.size)
    }

    @Test fun `ordinary descriptions take one request`() {
        fun once(text: String, answer: String) = read(text, answer).let { assertEquals(text, 1, it.prompts.size); assertEquals(text, emptyList<String>(), it.missing); it.names }
        once("a can of coke", foods(food("Coca-Cola", "a can of coke", drink = true)))
        once("0,5 l beer", foods(food("Beer", "0,5 l beer", drink = true)))
        once("coffee with milk", foods(food("Coffee with milk", "coffee with milk", drink = true)))
        once("chicken, rice and broccoli", """{"parts":["chicken","rice","broccoli"],"notFood":[],"foods":[{"name":"Chicken with rice & broccoli","said":["chicken","rice","broccoli"],"items":[${item("Chicken")},${item("Rice")},${item("Broccoli")}]}]}""")
        once("borscht, very tasty, at home", """{"parts":["borscht"],"notFood":["very tasty","at home"],"foods":[${food("Borscht", "borscht", listOf("Beetroot", "Cabbage"))}]}""")
    }

    @Test fun `rice claimed but not returned is noticed, and so is text without commas`() {
        assertEquals(2, read("chicken with rice", foods(food("Chicken", "chicken with rice")), foods(food("Rice", "rice"))).prompts.size)
        val r = read("chicken rice kefir", """{"parts":["chicken","rice","kefir"],"foods":[${food("Chicken with rice", "chicken rice", listOf("Chicken", "Rice"))}]}""", foods(food("Kefir", "kefir", drink = true)))
        assertEquals(listOf("Chicken with rice", "Kefir"), r.names)
    }

    @Test fun `a sauce joins only the dish it came with`() {
        val fries = food("Fries", "fries")
        assertEquals(listOf("Mimosa salad", "Fries with ketchup"), read("салат мимоза, fries with ketchup", foods(mimosa, fries, food("Ketchup", "ketchup"))).names)
        assertEquals(listOf("Fries with mayonnaise"), read("fries, mayonnaise", foods(food("Mayonnaise", "mayonnaise"), fries)).names)
        // Which dish it belongs to isn't clear, or it went into a drink: left alone.
        assertEquals(3, read("fries, shrimps, ketchup", foods(fries, shrimps, food("Ketchup", "ketchup"))).names.size)
        assertEquals(3, read("fries, tea with honey", foods(fries, food("Tea", "tea", drink = true), food("Honey", "honey"))).names.size)
    }

    @Test fun `look again adds to the dishes on screen`() = runBlocking {
        val onScreen = FoodJsonParser.parseFoods(foods(mimosa))
        var left = listOf("?")
        val all = DescriptionReader(2, FoodPrompts::describeOnline, { left = it }) { _, _ -> foods(shrimps) }.lookAgain("салат мимоза, shrimps", onScreen, listOf("shrimps"))
        assertEquals(listOf("Mimosa salad", "Shrimps"), all.map { it.label })
        assertEquals(emptyList<String>(), left)
    }

    @Test fun `words are compared, not guessed`() {
        assertEquals(listOf("шашлык", "аджыкой", "салат мимоза", "салат оливье", "shrimps", "orange juice"), DescriptionCoverage.segments(meal))
        assertEquals(listOf("салат мимоза"), DescriptionCoverage.missing(listOf("салат мимоза", "салат оливье"), listOf("салат оливье")))
        assertEquals(emptyList<String>(), DescriptionCoverage.missing(listOf("аджыкой"), listOf("аджикой")))
        assertEquals(listOf("chickpeas"), DescriptionCoverage.missing(listOf("chickpeas"), listOf("chicken")))
        assertEquals(listOf("寿司"), DescriptionCoverage.segments("寿司"))
        assertEquals(emptyList<String>(), DescriptionCoverage.segments("🍕, 200 g, ..."))
    }

    @Test fun `both prompts ask for the user's words`() {
        assertTrue("\"said\"" in FoodPrompts.describe("x") && "\"said\"" in FoodPrompts.describeOnline("x") && "\"parts\"" in FoodPrompts.describeOnline("x"))
    }
}
