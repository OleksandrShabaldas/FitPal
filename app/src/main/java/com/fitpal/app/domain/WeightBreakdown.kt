package com.fitpal.app.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * What's behind a weight change (spec 20 §1, the 16 Dec review): fat from the energy balance, water from carbs
 * (stored glycogen holds water) and salt, muscle from a body-composition reading when there is one, else a likely
 * range, and the rest shown as "unexplained". Pure and unit-tested; never AI.
 *
 * A weigh-in on day D reflects what was eaten up to the day before, so the energy between two weigh-ins is summed
 * over [from, to) and the water state is read from the days before each weigh-in.
 */
object WeightBreakdown {

    /** One calendar day's inputs. [logged] = any food logged that day; the rest are 0 when not. */
    data class Day(
        val date: LocalDate,
        val logged: Boolean,
        val eatenKcal: Float,
        /** Home's burn for that day: resting + steps (after the trim) + workouts. */
        val burnedKcal: Float,
        val carbsG: Float,
        val sodiumMg: Float,
        val proteinG: Float,
        val strengthSessions: Int
    )

    data class WeighIn(val date: LocalDate, val kg: Float)

    /** A body-composition reading (Health Connect, e.g. a Galaxy Watch): lean mass in kg. */
    data class LeanReading(val date: LocalDate, val leanKg: Float)

    enum class Cause { FAT, WATER, MUSCLE, UNCLEAR }

    data class Muscle(val kg: Float, val lowKg: Float, val highKg: Float, val measured: Boolean, val reason: String)

    data class Result(
        val from: LocalDate,
        val to: LocalDate,
        val scaleKg: Float,
        val fatKg: Float,
        val fatReason: String,
        val waterKg: Float,
        val waterReason: String,
        val muscle: Muscle,
        val unexplainedKg: Float,
        val loggedDays: Int,
        val totalDays: Int
    ) {
        /** Fewer than two-thirds of the days logged: the fat line is a rough estimate. */
        val rough: Boolean get() = totalDays > 0 && loggedDays * 3 < totalDays * 2
    }

    /** The change between two consecutive weigh-ins, for the coloured chart line and its tap line. */
    data class Segment(val from: WeighIn, val to: WeighIn, val cause: Cause, val line: String)

    const val KCAL_PER_KG = 7700f
    /** Glycogen stored per g/day change in carbs (3-day averages), and its cap either way. */
    private const val GLYCOGEN_PER_CARB_G = 1.5f
    private const val GLYCOGEN_CAP_G = 450f
    /** Each gram of glycogen is stored with about 3 g of water; the whole 4 g counts as "water" here. */
    private const val GLYCOGEN_MASS_FACTOR = 4f
    /** Extra sodium holds roughly isotonic water: ~0.3 g per mg above the person's usual, capped. */
    private const val WATER_PER_SODIUM_MG = 0.3f
    private const val SODIUM_WATER_CAP_KG = 1.0f
    /** A segment gets a cause's colour only when that cause explains this much of it. */
    private const val CAUSE_SHARE = 0.6f

    /** The breakdown for the weigh-ins inside [from]..[to] (the chart's period). Null with fewer than two. */
    fun period(days: List<Day>, weighIns: List<WeighIn>, lean: List<LeanReading>, from: LocalDate, to: LocalDate): Result? {
        val inside = weighIns.filter { !it.date.isBefore(from) && !it.date.isAfter(to) }.sortedBy { it.date }
        if (inside.size < 2) return null
        val a = inside.first()
        val b = inside.last()
        val byDate = days.associateBy { it.date }
        val span = dates(a.date, b.date).map { byDate[it] }
        val loggedSpan = span.filterNotNull().filter { it.logged }
        val scale = b.kg - a.kg
        val energy = loggedSpan.sumOf { (it.eatenKcal - it.burnedKcal).toDouble() }.toFloat()
        val fat = energy / KCAL_PER_KG
        val usual = usual(days, b.date)
        val water = waterAt(byDate, b.date, usual) - waterAt(byDate, a.date, usual)
        val muscle = muscle(loggedSpan, inside, lean, a, b, fat, water)
        return Result(
            from = a.date, to = b.date,
            scaleKg = scale,
            fatKg = fat,
            fatReason = if (loggedSpan.isEmpty()) "nothing logged" else
                "you ate ${groupedKcal(abs(energy))} kcal ${if (energy <= 0f) "under" else "over"}",
            waterKg = water,
            waterReason = waterReason(byDate, a.date, b.date),
            muscle = muscle,
            unexplainedKg = scale - fat - water - muscle.kg,
            loggedDays = span.count { it?.logged == true },
            totalDays = span.size
        )
    }

    /** One segment per pair of consecutive weigh-ins (sorted), with its likely cause. */
    fun segments(days: List<Day>, weighIns: List<WeighIn>): List<Segment> {
        val sorted = weighIns.sortedBy { it.date }
        if (sorted.size < 2) return emptyList()
        val byDate = days.associateBy { it.date }
        val usualEnd = sorted.last().date
        val usual = usual(days, usualEnd)
        return sorted.zipWithNext { a, b ->
            val delta = b.kg - a.kg
            val logged = dates(a.date, b.date).mapNotNull { byDate[it] }.filter { it.logged }
            val fat = logged.sumOf { (it.eatenKcal - it.burnedKcal).toDouble() }.toFloat() / KCAL_PER_KG
            val water = waterAt(byDate, b.date, usual) - waterAt(byDate, a.date, usual)
            val cause = causeOf(delta, fat, water)
            Segment(a, b, cause, segmentLine(b.date, delta, cause, byDate, a.date))
        }
    }

    /**
     * The dashed "fat trend" (per day of [from]..[to]): the first weigh-in in the period plus the running fat change.
     * Null before that weigh-in.
     */
    fun fatTrend(days: List<Day>, weighIns: List<WeighIn>, from: LocalDate, to: LocalDate): List<Float?> {
        val start = weighIns.filter { !it.date.isBefore(from) && !it.date.isAfter(to) }.minByOrNull { it.date }
            ?: return dates(from, to.plusDays(1)).map { null }
        val byDate = days.associateBy { it.date }
        var level = start.kg
        return dates(from, to.plusDays(1)).map { d ->
            when {
                d.isBefore(start.date) -> null
                d == start.date -> level
                else -> {
                    val prev = byDate[d.minusDays(1)]
                    if (prev != null && prev.logged) level += (prev.eatenKcal - prev.burnedKcal) / KCAL_PER_KG
                    level
                }
            }
        }
    }

    // ---------------------------------------------------------------- water

    private data class Usual(val carbsG: Float, val sodiumMg: Float)

    /** The person's own usual carbs and salt: medians of the logged days in the 30 days up to [end]. */
    private fun usual(days: List<Day>, end: LocalDate): Usual {
        val recent = days.filter { it.logged && !it.date.isAfter(end) && it.date.isAfter(end.minusDays(31)) }
            .ifEmpty { days.filter { it.logged } }
        return Usual(median(recent.map { it.carbsG }), median(recent.map { it.sodiumMg }))
    }

    /** Water (with glycogen) held on the morning of [date], relative to the usual, in kg. */
    private fun waterAt(byDate: Map<LocalDate, Day>, date: LocalDate, usual: Usual): Float {
        val carbs = avgBefore(byDate, date, 3) { it.carbsG } ?: return 0f
        val glycogen = ((carbs - usual.carbsG) * GLYCOGEN_PER_CARB_G).coerceIn(-GLYCOGEN_CAP_G, GLYCOGEN_CAP_G)
        val sodium = avgBefore(byDate, date, 2) { it.sodiumMg }
        val salt = sodium?.let { ((it - usual.sodiumMg) * WATER_PER_SODIUM_MG / 1000f).coerceIn(-SODIUM_WATER_CAP_KG, SODIUM_WATER_CAP_KG) } ?: 0f
        return glycogen * GLYCOGEN_MASS_FACTOR / 1000f + salt
    }

    /** Average of [pick] over the logged days among the [n] days before [date]; null if none were logged. */
    private fun avgBefore(byDate: Map<LocalDate, Day>, date: LocalDate, n: Int, pick: (Day) -> Float): Float? {
        val vals = (1..n).mapNotNull { byDate[date.minusDays(it.toLong())] }.filter { it.logged }.map(pick)
        return if (vals.isEmpty()) null else vals.average().toFloat()
    }

    private fun waterReason(byDate: Map<LocalDate, Day>, a: LocalDate, b: LocalDate): String {
        val carbs = change(avgBefore(byDate, a, 3) { it.carbsG }, avgBefore(byDate, b, 3) { it.carbsG }, 0.15f)
        val salt = change(avgBefore(byDate, a, 2) { it.sodiumMg }, avgBefore(byDate, b, 2) { it.sodiumMg }, 0.15f)
        val parts = listOfNotNull(
            when (carbs) { 1 -> "more carbs"; -1 -> "fewer carbs"; else -> null },
            when (salt) { 1 -> "more salt"; -1 -> "less salt"; else -> null }
        )
        return if (parts.isEmpty()) "carbs and salt about the same" else parts.joinToString(", ")
    }

    /** +1 / −1 when [after] differs from [before] by more than [share] of it, else 0. */
    private fun change(before: Float?, after: Float?, share: Float): Int {
        if (before == null || after == null || before <= 0f) return 0
        val d = (after - before) / before
        return if (d > share) 1 else if (d < -share) -1 else 0
    }

    // ---------------------------------------------------------------- muscle

    private fun muscle(
        logged: List<Day>,
        weighIns: List<WeighIn>,
        lean: List<LeanReading>,
        a: WeighIn,
        b: WeighIn,
        fat: Float,
        water: Float
    ): Muscle {
        val readings = lean.filter { !it.date.isBefore(a.date) && !it.date.isAfter(b.date) }.sortedBy { it.date }
        if (readings.size >= 2) {
            // Lean mass includes water; take the water estimate off so it isn't counted twice.
            val m = (readings.last().leanKg - readings.first().leanKg) - water
            return Muscle(m, m, m, measured = true, reason = "measured by your watch")
        }
        val days = ChronoUnit.DAYS.between(a.date, b.date).coerceAtLeast(1).toFloat()
        val months = days / 30f
        val avgKg = weighIns.map { it.kg }.average().toFloat().coerceAtLeast(30f)
        val proteinPerKg = if (logged.isEmpty()) 0f else logged.map { it.proteinG }.average().toFloat() / avgKg
        val strengthPerWeek = logged.sumOf { it.strengthSessions } / (days / 7f)
        val wellFed = proteinPerKg >= 1.6f
        val training = strengthPerWeek >= 2f
        return if (fat <= 0f) {
            // Eating under: how much lean tissue might go with the fat.
            val lossShare = when {
                wellFed && training -> 0f
                proteinPerKg >= 1.2f || strengthPerWeek >= 1f -> 0.1f
                else -> 0.25f
            }
            val central = fat * lossShare
            val spread = (0.1f * months).coerceAtLeast(0.05f) + abs(central) * 0.5f
            Muscle(
                central, central - spread, (central + spread).coerceAtMost(0.1f * months), measured = false,
                reason = when {
                    lossShare == 0f -> "likely kept"
                    lossShare < 0.2f -> "mostly kept"
                    else -> "some may go: protein ${"%.1f".format(proteinPerKg)} g per kg"
                }
            )
        } else {
            val central = if (wellFed && training) 0.2f * months else 0f
            val spread = if (wellFed && training) 0.2f * months else 0.05f * months.coerceAtLeast(1f)
            Muscle(
                central, (central - spread).coerceAtLeast(if (wellFed && training) 0f else -spread), central + spread, measured = false,
                reason = if (wellFed && training) "likely gained a little" else "likely about the same"
            )
        }
    }

    // ---------------------------------------------------------------- segments

    private fun causeOf(delta: Float, fat: Float, water: Float): Cause {
        if (abs(delta) < 0.05f) return Cause.UNCLEAR
        val candidates = listOf(Cause.FAT to fat, Cause.WATER to water)
            .filter { (_, v) -> v * delta > 0f && abs(v) >= CAUSE_SHARE * abs(delta) }
        return candidates.maxByOrNull { abs(it.second) }?.first ?: Cause.UNCLEAR
    }

    private fun segmentLine(date: LocalDate, delta: Float, cause: Cause, byDate: Map<LocalDate, Day>, prevDate: LocalDate): String {
        val day = date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault())
        val sign = if (delta > 0f) "+" else if (delta < 0f) "−" else "±"
        val head = "$day $sign${"%.1f".format(abs(delta))} kg"
        return when (cause) {
            Cause.WATER -> "$head, mostly water: ${waterReason(byDate, prevDate, date)}."
            Cause.FAT -> "$head, mostly fat: ${if (delta < 0f) "you ate under what you burned" else "you ate over what you burned"}."
            Cause.MUSCLE -> "$head, mostly muscle."
            Cause.UNCLEAR -> "$head, no clear cause: scale noise, timing or food not logged."
        }
    }

    // ---------------------------------------------------------------- helpers

    /** Every date from [from] (inclusive) to [toExclusive]. */
    private fun dates(from: LocalDate, toExclusive: LocalDate): List<LocalDate> =
        generateSequence(from) { it.plusDays(1) }.takeWhile { it.isBefore(toExclusive) }.toList()

    private fun median(v: List<Float>): Float {
        if (v.isEmpty()) return 0f
        val s = v.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2f
    }

    private fun groupedKcal(v: Float): String = "%,d".format(java.util.Locale.US, kotlin.math.round(v).toInt())
}

/** Workouts that build or keep muscle, recognised by name (spec 20 §1). Calistapp imports always count. */
object StrengthWords {
    private val WORDS = listOf(
        "gym", "weights", "weight training", "weightlifting", "lifting", "strength", "resistance", "calisthenics",
        "push-ups", "push ups", "pushups", "pull-ups", "pull ups", "pullups", "dips", "squat", "squats", "deadlift",
        "bench press", "kettlebell", "dumbbell", "barbell", "crossfit", "bodyweight",
        "posilovna", "posilování", "činky", "kliky", "shyby", "dřepy",
        "тренажер", "тренажерний зал", "силове", "силова", "штанга", "гантелі", "віджимання", "підтягування", "присідання"
    )

    fun isStrength(name: String, fromCalistapp: Boolean = false): Boolean =
        fromCalistapp || TextMatch.containsAny(name, WORDS)
}
