package com.fitpal.app.domain

import com.fitpal.app.domain.WeightBreakdown.Cause
import com.fitpal.app.domain.WeightBreakdown.Day
import com.fitpal.app.domain.WeightBreakdown.WeighIn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WeightBreakdownTest {

    private val start = LocalDate.of(2026, 11, 1)

    private fun day(
        i: Int, eaten: Float = 1500f, burned: Float = 2270f, carbs: Float = 200f, sodium: Float = 2400f,
        protein: Float = 150f, strength: Int = 0, logged: Boolean = true
    ) = Day(start.plusDays(i.toLong()), logged, eaten, burned, carbs, sodium, protein, strength)

    @Test
    fun `a steady deficit with usual carbs and salt is fat`() {
        val days = (0 until 30).map { day(it, strength = if (it % 2 == 0) 1 else 0) }
        val weighIns = listOf(WeighIn(start.plusDays(10), 80f), WeighIn(start.plusDays(24), 78.6f))
        val r = WeightBreakdown.period(days, weighIns, emptyList(), start, start.plusDays(29))!!
        assertEquals(-1.4f, r.fatKg, 0.01f)
        assertEquals(0f, r.waterKg, 0.01f)
        assertEquals(0f, r.muscle.kg, 0.01f) // plenty of protein, strength 3–4× a week
        assertEquals("likely kept", r.muscle.reason)
        assertEquals(0f, r.unexplainedKg, 0.02f)
        assertEquals(14, r.totalDays)
        assertFalse(r.rough)
    }

    @Test
    fun `dropping carbs shows as water`() {
        val days = (0 until 30).map { day(it, eaten = 2270f, carbs = if (it >= 21) 50f else 250f) }
        val weighIns = listOf(WeighIn(start.plusDays(20), 80f), WeighIn(start.plusDays(24), 78.9f))
        val r = WeightBreakdown.period(days, weighIns, emptyList(), start, start.plusDays(29))!!
        assertEquals(0f, r.fatKg, 0.01f)
        assertTrue("water ${r.waterKg}", r.waterKg < -0.8f)
        assertTrue(r.waterReason.contains("fewer carbs"))
    }

    @Test
    fun `a salty dinner makes the next weigh-in a water segment`() {
        val days = (0 until 10).map { day(it, eaten = 2270f, sodium = if (it == 8) 6000f else 2400f) }
        val weighIns = listOf(WeighIn(start.plusDays(8), 80f), WeighIn(start.plusDays(9), 80.7f))
        val seg = WeightBreakdown.segments(days, weighIns).single()
        assertEquals(Cause.WATER, seg.cause)
        assertTrue(seg.line, seg.line.contains("mostly water") && seg.line.contains("more salt"))
    }

    @Test
    fun `a change nothing explains is unclear`() {
        val days = (0 until 10).map { day(it, eaten = 2270f) }
        val weighIns = listOf(WeighIn(start.plusDays(5), 80f), WeighIn(start.plusDays(6), 80.6f))
        assertEquals(Cause.UNCLEAR, WeightBreakdown.segments(days, weighIns).single().cause)
    }

    @Test
    fun `one weigh-in is not enough`() {
        val days = (0 until 10).map { day(it) }
        assertNull(WeightBreakdown.period(days, listOf(WeighIn(start, 80f)), emptyList(), start, start.plusDays(9)))
    }

    @Test
    fun `few logged days are marked rough and only logged days count`() {
        val days = (0 until 10).map { day(it, logged = it < 3) }
        val r = WeightBreakdown.period(days, listOf(WeighIn(start, 80f), WeighIn(start.plusDays(9), 79f)), emptyList(), start, start.plusDays(9))!!
        assertEquals(3, r.loggedDays)
        assertTrue(r.rough)
        assertEquals(-3 * 770f / WeightBreakdown.KCAL_PER_KG, r.fatKg, 0.001f)
    }

    @Test
    fun `watch readings replace the muscle estimate`() {
        val days = (0 until 30).map { day(it) }
        val lean = listOf(WeightBreakdown.LeanReading(start.plusDays(1), 60f), WeightBreakdown.LeanReading(start.plusDays(20), 60.3f))
        val r = WeightBreakdown.period(days, listOf(WeighIn(start, 80f), WeighIn(start.plusDays(21), 78.2f)), lean, start, start.plusDays(29))!!
        assertTrue(r.muscle.measured)
        assertEquals(0.3f, r.muscle.kg, 0.01f)
    }

    @Test
    fun `the fat trend starts at the first weigh-in and follows the balance`() {
        val days = (0 until 5).map { day(it) }
        val trend = WeightBreakdown.fatTrend(days, listOf(WeighIn(start.plusDays(1), 80f), WeighIn(start.plusDays(4), 79.7f)), start, start.plusDays(4))
        assertNull(trend[0])
        assertEquals(80f, trend[1]!!, 0.001f)
        assertEquals(80f - 770f / 7700f, trend[2]!!, 0.001f)
        assertEquals(5, trend.size)
    }

    @Test
    fun `strength workouts are recognised by name`() {
        assertTrue(StrengthWords.isStrength("Gym session"))
        assertTrue(StrengthWords.isStrength("Kettlebell swings"))
        assertTrue(StrengthWords.isStrength("Evening run", fromCalistapp = true))
        assertFalse(StrengthWords.isStrength("Evening run"))
        assertFalse(StrengthWords.isStrength("Gymnastics show"))
    }
}
