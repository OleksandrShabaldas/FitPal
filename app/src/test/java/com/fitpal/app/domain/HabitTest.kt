package com.fitpal.app.domain

import com.fitpal.app.domain.model.CueKind
import com.fitpal.app.domain.model.HabitMeasure
import com.fitpal.app.domain.model.HabitParser
import com.fitpal.app.domain.model.MealTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class HabitTest {

    @Test
    fun `the HABIT line is split off and read`() {
        val reply = "Good day overall.\nFOCUS: protein\nHABIT: {\"text\":\"When I serve dinner, I take half first\",\"short\":\"half first\"," +
            "\"reason\":\"Not stuffed at night\",\"reasons\":[\"Sleep better\"],\"cue\":\"A note on your mini-fridge\",\"cueKind\":\"physical\"," +
            "\"why\":\"Big dinners three weeks running\",\"tips\":[\"Water first\"],\"meal\":\"dinner\",\"measure\":\"MEAL_UNDER_KCAL:dinner:700\"}\nMEMORY: {}"
        val (rest, raw) = HabitParser.split(reply)
        assertFalse(rest.contains("HABIT:"))
        assertTrue(rest.contains("MEMORY:"))
        val p = HabitParser.parse(raw)!!
        assertEquals("half first", p.short)
        assertEquals(CueKind.PHYSICAL, p.cueKind)
        assertEquals(MealTypes.DINNER, p.meal)
        assertEquals(HabitMeasure.MealUnder(MealTypes.DINNER, 700), p.measure)
        assertEquals(listOf("Sleep better"), p.reasons)
    }

    @Test
    fun `a broken or empty habit is ignored, and HABITS is not HABIT`() {
        assertNull(HabitParser.parse("{\"text\":\"Eat\"}"))
        assertNull(HabitParser.parse("not json"))
        assertNull(HabitParser.split("HABITS: old notes").second)
    }

    @Test
    fun `measures round-trip and unknown ones are None`() {
        listOf(
            HabitMeasure.MealUnder("lunch", 650), HabitMeasure.NoEatingAfter(21 * 60), HabitMeasure.SnacksAtMost(1),
            HabitMeasure.FibreAtLeast(30), HabitMeasure.ProteinAtLeast(120), HabitMeasure.WaterBefore("dinner"),
            HabitMeasure.LimitUnder("dessert"), HabitMeasure.None
        ).forEach { assertEquals(it, HabitMeasure.decode(it.encode())) }
        assertEquals(HabitMeasure.NoEatingAfter(21 * 60 + 30), HabitMeasure.decode("NO_EATING_AFTER:21:30"))
        assertEquals(HabitMeasure.None, HabitMeasure.decode("SLEEP_MORE:8"))
        assertEquals(HabitMeasure.None, HabitMeasure.decode("MEAL_UNDER_KCAL:brunch:500"))
    }

    private val d0 = LocalDate.of(2026, 12, 1)
    private fun item(day: Int, meal: String, kcal: Float, minute: Int, id: Long = day * 10L + meal.length, name: String = "Food", drink: Boolean = false) =
        HabitProgress.Item(d0.plusDays(day.toLong()), id, meal, name, kcal, minute, drink)

    @Test
    fun `dinner under a cap counts dinners only, and days without dinner aren't judged`() {
        val items = listOf(
            item(0, "dinner", 600f, 19 * 60), item(1, "dinner", 900f, 19 * 60),
            item(2, "lunch", 500f, 13 * 60), item(3, "dinner", 300f, 19 * 60), item(3, "dinner", 300f, 19 * 60 + 10)
        )
        val s = HabitProgress.days(HabitMeasure.MealUnder("dinner", 700), d0, d0.plusDays(4), items, emptyList())
        assertEquals(listOf(true, false, null, true, null), s.days)
        assertEquals(2, s.onTrack)
        assertEquals(3, s.judged)
        assertEquals("2 of 3 dinners under 700 kcal", HabitProgress.line(HabitMeasure.MealUnder("dinner", 700), s))
    }

    @Test
    fun `nothing after a time allows a zero-calorie drink`() {
        val items = listOf(item(0, "snack", 0f, 22 * 60, name = "Herbal tea", drink = true), item(0, "dinner", 600f, 19 * 60), item(1, "snack", 200f, 22 * 60))
        val s = HabitProgress.days(HabitMeasure.NoEatingAfter(21 * 60), d0, d0.plusDays(1), items, emptyList())
        assertEquals(listOf(true, false), s.days)
    }

    @Test
    fun `graduation needs three weeks at seventy percent`() {
        val good = HabitProgress.Summary(List(21) { it % 10 != 0 }, 18, 21)
        assertTrue(HabitProgress.readyToGraduate(21, good, HabitMeasure.SnacksAtMost(1)))
        assertFalse(HabitProgress.readyToGraduate(14, good, HabitMeasure.SnacksAtMost(1)))
        assertFalse(HabitProgress.readyToGraduate(25, HabitProgress.Summary(emptyList(), 6, 12), HabitMeasure.SnacksAtMost(1)))
        assertTrue(HabitProgress.readyToGraduate(28, HabitProgress.Summary(emptyList(), 0, 0), HabitMeasure.None))
    }

    @Test
    fun `meal times are judged per weekday`() {
        // Mondays: lunch at 12:30 ±15; Wednesdays all over the place.
        val mondays = (0 until 4).associate { LocalDate.of(2026, 11, 2).plusWeeks(it.toLong()) to (12 * 60 + 20 + it * 5) }
        val wednesdays = listOf(11 * 60, 13 * 60 + 30, 15 * 60, 12 * 60).mapIndexed { i, m -> LocalDate.of(2026, 11, 4).plusWeeks(i.toLong()) to m }.toMap()
        val all = mondays + wednesdays
        assertEquals(12 * 60 + 10, MealTimePattern.nudgeAt(all, DayOfWeek.MONDAY))
        assertNull(MealTimePattern.nudgeAt(all, DayOfWeek.WEDNESDAY))
        assertNull(MealTimePattern.nudgeAt(all, DayOfWeek.FRIDAY))
    }
}
