package com.fitpal.app.game

import com.fitpal.app.data.local.MealJson
import com.fitpal.app.data.local.dao.LandItemRow
import com.fitpal.app.data.local.entity.LandEntity
import com.fitpal.app.data.local.entity.MealLogItemEntity
import com.fitpal.app.data.repository.LandRepository
import com.fitpal.app.domain.model.FitnessGoal
import com.fitpal.app.domain.model.Ingredient
import com.fitpal.app.domain.model.NavConfig
import com.fitpal.app.domain.model.NavTab
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** What FitLand is told about a day, and what the app reads back from the land (docs/redesign/game/spec.md). */
class DayFactsTest {
    private val zone = ZoneId.of("Europe/Bratislava")
    private fun at(h: Int, m: Int = 0) = LocalDateTime.of(2027, 3, 2, h, m).atZone(zone).toInstant().toEpochMilli()

    private fun ing(name: String, grams: Float, group: String? = null) = Ingredient(name, grams, 150f, 10f, 5f, 15f, group = group)
    private fun row(
        name: String, kcal: Float, type: String = "lunch", hour: Int = 13, parts: List<Ingredient> = emptyList(), grams: Float = parts.sumOf { it.grams.toDouble() }.toFloat().takeIf { it > 0f } ?: 100f,
        drink: Boolean = false, water: Float = 0f, source: String? = null, tags: String? = null, photo: String? = null, mealLog: Long = hour.toLong()
    ) = LandItemRow(
        MealLogItemEntity(mealLogId = mealLog, name = name, grams = grams, calories = kcal, protein = 20f, fat = 10f, carbs = 40f, isDrink = drink, waterMl = water, drinkWaterMl = if (drink) water else 0f,
            photoPath = photo, ingredientsJson = parts.takeIf { it.isNotEmpty() }?.let { MealJson.encodeIngredients(it) }, caffeineMg = 0f),
        date = "2027-03-02", mealType = type, timestamp = at(hour), timeSource = source, context = tags
    )

    private fun around(budget: Int = 2200, goal: FitnessGoal = FitnessGoal.LOSE_FAT, fast: Boolean? = null, limits: List<String> = emptyList()) = DayFacts.Around(
        "2027-03-02", budget, budget, 1700f, goal, 110, 30, 2000, 8000, 8000, null, 420, 1380, fast, limits, emptyList(), emptyMap()
    )

    private fun kinds(o: JSONObject) = o.getJSONArray("slips").let { a -> (0 until a.length()).map { a.getJSONArray(it).getString(0) } }

    @Test
    fun aDayWithinTheGoalForEveryAim() {
        val lose = { k: Float -> DayFacts.verdict(FitnessGoal.LOSE_FAT, k, 2200, 2200, 1700f) }
        assertTrue(lose(2200f).good); assertTrue(lose(1700f).good); assertTrue(lose(2200.4f).good)
        assertFalse(lose(2201f).good); assertEquals(1, lose(2201f).over); assertFalse(lose(2201f).low)
        assertTrue(lose(900f).low); assertEquals(800, lose(900f).short); assertEquals(0, lose(900f).over)
        val gain = { k: Float -> DayFacts.verdict(FitnessGoal.BUILD_MUSCLE, k, 2800, 2800, 1700f) }
        assertTrue(gain(3000f).good); assertTrue(gain(2700f).low); assertEquals(100, gain(3500f).over)
        val same = { k: Float -> DayFacts.verdict(FitnessGoal.MAINTAIN, k, 2000, 2000, 1700f) }
        assertTrue(same(1850f).good); assertTrue(same(2190f).good); assertEquals(100, same(2300f).over); assertTrue(same(1700f).low)
    }

    @Test
    fun stepsNeverHaveToBeEatenBack() {
        // A long walk: 1,800 base, 2,500 with the steps. Eating the usual 1,800 is fine, and so is eating the steps too.
        for (goal in listOf(FitnessGoal.RECOMP, FitnessGoal.MAINTAIN, FitnessGoal.BUILD_MUSCLE)) {
            assertTrue(goal.name, DayFacts.verdict(goal, 1800f, 1800, 2500, 1500f).good)
            assertTrue(goal.name, DayFacts.verdict(goal, 2500f, 1800, 2500, 1500f).good)
        }
        assertEquals(120, DayFacts.verdict(FitnessGoal.RECOMP, 1500f, 1800, 2500, 1500f).short)
    }

    @Test
    fun withoutAWeightEveryLoggedDayCounts() {
        assertTrue(DayFacts.verdict(FitnessGoal.LOSE_FAT, 1500f, 0, 0, 0f).good)
        // A target below the resting burn (set by hand) can still be met.
        assertTrue(DayFacts.verdict(FitnessGoal.LOSE_FAT, 1500f, 1500, 1500, 1700f).good)
    }

    @Test
    fun landComesFromTheIngredients() {
        val o = DayFacts.toJson(
            listOf(row("Chicken with rice", 700f, parts = listOf(ing("Rice", 200f, "grain"), ing("Broccoli", 150f), ing("Chicken breast", 150f))), row("Apple", 80f, "snack", 16, grams = 150f)),
            around(), zone
        )
        assertEquals(200, o.getInt("grain")); assertEquals(300, o.getInt("plants"))
        val parts = o.getJSONArray("items").getJSONObject(0).getJSONArray("ing")
        assertEquals("veg", parts.getJSONObject(1).getString("g")); assertEquals(150, parts.getJSONObject(1).getInt("w"))
        assertEquals("fruit", o.getJSONArray("items").getJSONObject(1).getString("g"))
        assertEquals(13 * 60, o.getJSONArray("items").getJSONObject(0).getInt("t"))
    }

    @Test
    fun waterIsAGlassNotAMeal() {
        val o = DayFacts.toJson(listOf(row("Water", 0f, "water", 8, drink = true, water = 300f), row("Soup", 400f, parts = listOf(ing("Carrot", 300f)))), around(), zone)
        assertEquals(1, o.getJSONArray("items").length()); assertEquals(1, o.getJSONArray("water").length())
        assertTrue(o.getJSONArray("water").getJSONObject(0).getBoolean("pure")); assertEquals(300, o.getInt("drink"))
    }

    @Test
    fun aLoneCoffeeIsNotALoggedDay() {
        assertFalse(DayFacts.toJson(listOf(row("Black coffee", 5f, "breakfast", 8, drink = true, water = 240f)), around(), zone).getBoolean("logged"))
        val none = DayFacts.toJson(emptyList(), around(fast = false, limits = listOf("wisp")), zone)
        assertFalse(none.getBoolean("logged")); assertFalse(none.getBoolean("good")); assertEquals(emptyList<String>(), kinds(none))
    }

    @Test
    fun troubleNeedsMoreThanAFewCaloriesOver() {
        assertEquals(emptyList<String>(), kinds(DayFacts.toJson(listOf(row("Dinner", 2290f)), around(), zone)))
        assertEquals(listOf("bulk"), kinds(DayFacts.toJson(listOf(row("Dinner", 2400f)), around(), zone)))
        assertEquals(listOf("wisp", "moth"), kinds(DayFacts.toJson(listOf(row("Dinner", 2100f)), around(fast = false, limits = listOf("wisp")), zone)))
    }

    @Test
    fun aTimeTypedInLaterIsNotLoggedWhenEaten() {
        val o = DayFacts.toJson(listOf(row("A", 500f, source = "manual", tags = "Social > Birthday party"), row("B", 500f, hour = 19, source = "photo", photo = "x.jpg")), around(), zone).getJSONArray("items")
        assertFalse(o.getJSONObject(0).getBoolean("now")); assertTrue(o.getJSONObject(1).getBoolean("now")); assertTrue(o.getJSONObject(1).getBoolean("ph"))
        assertEquals("""["Social","Birthday party"]""", o.getJSONObject(0).getJSONArray("tg").toString())
    }

    @Test
    fun theWidgetReadsTheLand() {
        val state = """{"v":1,"date":"2027-03-02","next":"2027-03-02","queue":[],"tiles":{"0,0":{},"1,0":{"bad":{"k":"bulk"}},"2,0":{"bad":{"k":"moth"},"guard":1}},"cities":{"1":{"name":"Larkhill","sides":18},"2":{"name":"Oatley","sides":3}}}"""
        val land = LandEntity(id = 1, year = 2027, state = state, nextDate = "2027-03-02", playedDate = "2027-03-02")
        val g = LandRepository.glance(land, LocalDate.of(2027, 3, 2), loggedYesterday = true)!!
        assertEquals(3, g.tiles); assertEquals(1, g.foes); assertEquals("Larkhill", g.biggest); assertEquals("town", g.rank); assertFalse(g.waiting)
        assertTrue(LandRepository.glance(land, LocalDate.of(2027, 3, 3), loggedYesterday = true)!!.waiting)
        assertFalse(LandRepository.glance(land, LocalDate.of(2027, 3, 3), loggedYesterday = false)!!.waiting)
        assertNull(LandRepository.glance(null, LocalDate.of(2027, 3, 3), true)); assertNull(LandRepository.glance(land.copy(state = "broken"), LocalDate.of(2027, 3, 3), true))
    }

    @Test
    fun fitLandIsNotInTheBar() {
        assertEquals(listOf(NavTab.HOME, NavTab.ANALYTICS, NavTab.COACH, NavTab.SETTINGS), NavConfig().shownTabs)
        // 2.23.0 put it there and saved it; that bar reads back as it was before, in the user's own order.
        val saved = NavConfig.fromJson("""{"tabs":["HOME","COLLECTION","LAND","COACH","SETTINGS"],"labels":true}""")
        assertEquals(listOf(NavTab.HOME, NavTab.COLLECTION, NavTab.COACH, NavTab.SETTINGS), saved.shownTabs); assertTrue(saved.labels)
    }

    @Test
    fun questStoriesCarryNoPersonalData() {
        val p = LandStory.prompt(JSONObject("""{"id":4,"who":"otto","goal":"Reach your water target","count":3,"city":"Larkhill","rank":"town","season":"spring","hungry":true,"trouble":["Bulk"],"reward":"a lake","not":"Old one"}"""))
        assertTrue("Otto" in p && "Larkhill" in p && "Bulk" in p && "a lake" in p); assertTrue("Never mention calories" in p)
    }
}
