package com.fitpal.app.domain

import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.ln

/**
 * The caffeine tracker's settings (Settings → Caffeine). [halfLifeHours] is how long the body takes
 * to clear half of it — about 5 h for most adults, shorter for smokers, longer in pregnancy or on
 * some medicines — so it's a user setting rather than a constant.
 */
data class CaffeineSettings(
    val enabled: Boolean = false,
    /** Daily intake limit — 400 mg is the usual guidance for healthy adults. */
    val dailyLimitMg: Int = 400,
    val halfLifeHours: Float = 5f
) {
    companion object {
        /** Below roughly this much still in the body, caffeine is unlikely to disturb sleep. */
        const val SLEEP_FRIENDLY_MG = 40
        /** This much or more left at bedtime is likely to keep you up — the red verdict. */
        const val KEEPS_YOU_UP_MG = 65
    }
}

/**
 * A drink for the sleep calculator (Settings → Caffeine → Your drinks): name, serving, caffeine, and (since the
 * 16 Dec review, spec 20 §2) its size and nutrition so the planner can log it. Null = not known yet: such a drink
 * can't be logged until its calories are filled in (unless it's zero-calorie, see [Drinks.isZeroCalorie]).
 * [ml] null with [kcal] set = not a drink (a caffeine pill): logged as one 1 g item.
 */
data class CaffeinePreset(
    val label: String,
    val serving: String,
    val mg: Int,
    val ml: Int? = null,
    val kcal: Float? = null,
    val proteinG: Float? = null,
    val fatG: Float? = null,
    val carbsG: Float? = null
) {
    /** Enough to log it: calories known. */
    val canLog: Boolean get() = kcal != null

    /** "Latte · 250 ml · 130 kcal" — the planner's line under Log it. */
    fun logLine(): String = listOfNotNull(
        label,
        ml?.let { "$it ml" },
        kcal?.let { "${kotlin.math.round(it).toInt()} kcal" }
    ).joinToString(" · ")
}

/** What a (hypothetical) dose would mean for sleep — see [Caffeine.sleepVerdict]. */
sealed interface SleepVerdict {
    /** It never takes the level above the sleep-friendly line. */
    data object NeverAffects : SleepVerdict
    /** Sleep-friendly again from [atMillis]. */
    data class ClearAt(val atMillis: Long) : SleepVerdict
    /** Still above the line a day and a half later. */
    data object NotWithin36h : SleepVerdict
}

/** A stretch where caffeine is near its top — see [Caffeine.peakWindows]. */
data class PeakWindow(val startMillis: Long, val endMillis: Long, val peakAtMillis: Long, val peakMg: Float)

/** One caffeinated thing eaten or drunk: when, how much, and whether the amount is a rough guess. */
data class CaffeineDose(
    val atMillis: Long,
    val mg: Float,
    val name: String,
    /** True when [mg] came from the built-in name list, not a real check — shown as "about". */
    val estimated: Boolean
)

/**
 * The caffeine maths — all offline, all deterministic.
 *
 * Each dose follows the classic one-compartment curve (the Bateman function): it's absorbed over
 * roughly the first hour (peaking ~45–60 min after the drink) and then leaves the body with the
 * user's half-life. "In your body now" is the sum of what's left of every dose. It's an estimate —
 * people clear caffeine at very different speeds — which is why the half-life is adjustable.
 */
object Caffeine {
    /** Absorption half-life: most caffeine is absorbed within ~45 min of drinking it. */
    private const val ABSORPTION_HALF_LIFE_H = 0.2
    private const val HOUR_MS = 3_600_000.0

    /** How much of a single dose is still in the body [hoursSince] after it was taken (0..~0.9). */
    fun fractionRemaining(hoursSince: Double, halfLifeHours: Float): Double {
        if (hoursSince <= 0.0) return 0.0
        val ka = ln(2.0) / ABSORPTION_HALF_LIFE_H
        val ke = ln(2.0) / halfLifeHours.coerceIn(1f, 12f)
        return (ka / (ka - ke)) * (exp(-ke * hoursSince) - exp(-ka * hoursSince))
    }

    /** Caffeine in the body at [atMillis] (mg), summed over every dose. */
    fun amountAt(doses: List<CaffeineDose>, atMillis: Long, halfLifeHours: Float): Float =
        doses.sumOf { d ->
            d.mg * fractionRemaining((atMillis - d.atMillis) / HOUR_MS, halfLifeHours)
        }.toFloat().coerceAtLeast(0f)

    /**
     * When the level falls to [thresholdMg] or below and stays falling — i.e. "sleep-friendly by".
     * Null when it's already there and nothing is still being absorbed, or it won't get there within
     * a day and a half (so the UI never promises a time it can't back up).
     */
    fun clearTime(doses: List<CaffeineDose>, fromMillis: Long, halfLifeHours: Float, thresholdMg: Int): Long? {
        if (doses.isEmpty()) return null
        val step = 5 * 60_000L
        val now = amountAt(doses, fromMillis, halfLifeHours)
        val soon = amountAt(doses, fromMillis + step, halfLifeHours)
        if (now <= thresholdMg && soon <= now) return null
        var t = fromMillis
        val limit = fromMillis + 36 * HOUR_MS.toLong()
        while (t < limit) {
            t += step
            val a = amountAt(doses, t, halfLifeHours)
            if (a <= thresholdMg && amountAt(doses, t + step, halfLifeHours) <= a) return t
        }
        return null
    }

    /**
     * A logged item as a dose: its checked caffeine ([checkedMg]), else the built-in estimate from its
     * name (flagged as an estimate); null when it has none worth counting. The one rule Home's tracker
     * and the caffeine widget share.
     */
    fun dose(atMillis: Long, name: String, grams: Float, checkedMg: Float?): CaffeineDose? {
        val mg = checkedMg ?: estimateMg(name, grams) ?: return null
        if (mg < 1f) return null
        return CaffeineDose(atMillis, mg, name, estimated = checkedMg == null)
    }

    /**
     * The sleep calculator: if [extra] is added to [existing], when is the level back at or below
     * [thresholdMg] for good? The search starts at the later of [nowMillis] and the dose's own time —
     * starting earlier would report when the *earlier* caffeine clears, before this drink is even had.
     * A dose that never lifts the level over the line says so instead of a time.
     */
    fun sleepVerdict(
        existing: List<CaffeineDose>,
        extra: CaffeineDose,
        nowMillis: Long,
        halfLifeHours: Float,
        thresholdMg: Int
    ): SleepVerdict {
        val doses = existing + extra
        val from = maxOf(nowMillis, extra.atMillis)
        // The peak comes ~1 h after a dose; look a few hours ahead from the later of now / the dose.
        val peak = curve(doses, from, from + 4 * HOUR_MS.toLong(), 49, halfLifeHours).maxOrNull() ?: 0f
        if (peak <= thresholdMg) return SleepVerdict.NeverAffects
        return clearTime(doses, from, halfLifeHours, thresholdMg)?.let { SleepVerdict.ClearAt(it) }
            ?: SleepVerdict.NotWithin36h
    }

    /** The next time it's [bedMinute] (minute of the day) after [afterMillis]. */
    fun nextBedtime(afterMillis: Long, bedMinute: Int, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): Long {
        val after = java.time.Instant.ofEpochMilli(afterMillis).atZone(zone)
        var bed = after.toLocalDate().atTime(bedMinute / 60, bedMinute % 60).atZone(zone)
        if (!bed.isAfter(after)) bed = bed.plusDays(1)
        return bed.toInstant().toEpochMilli()
    }

    /**
     * The verdict a person actually wants — will tonight's sleep be fine? — judged at [bedMillis]
     * against the sleep-friendly line (40 mg): low enough already; under the line by a time before
     * bed; or roughly how much will still be in them at bedtime (red from [CaffeineSettings.KEEPS_YOU_UP_MG]).
     */
    fun bedtimeStatus(doses: List<CaffeineDose>, nowMillis: Long, bedMillis: Long, halfLifeHours: Float): TrackerStatus {
        val line = CaffeineSettings.SLEEP_FRIENDLY_MG
        // Nothing now and nothing still being absorbed over the next few hours.
        val ahead = curve(doses, nowMillis, nowMillis + 4 * HOUR_MS.toLong(), 25, halfLifeHours).maxOrNull() ?: 0f
        if (doses.isEmpty() || ahead < 1f) return TrackerStatus(StatusKind.OK, "Nothing in you")
        val atBed = amountAt(doses, bedMillis, halfLifeHours)
        val clear = clearTime(doses, nowMillis, halfLifeHours, line)
        return when {
            atBed <= line && clear == null -> TrackerStatus(StatusKind.OK, "Low enough for sleep")
            atBed <= line && clear != null -> TrackerStatus(StatusKind.OK, "Under $line mg by ${clockLabel(clear)}, ${gapBeforeBed(bedMillis - clear)}")
            atBed <= CaffeineSettings.KEEPS_YOU_UP_MG -> TrackerStatus(StatusKind.CLOSE, "About ${atBed.roundToInt()} mg left at bedtime")
            else -> TrackerStatus(StatusKind.OVER, "About ${atBed.roundToInt()} mg left at bedtime, it may keep you up")
        }
    }

    /**
     * "Planning another one?": what [extra] (called [what], e.g. "A coffee now") would do to tonight,
     * on top of what's already in the body. Bedtime is the next one after the drink.
     */
    fun planSentence(
        existing: List<CaffeineDose>,
        extra: CaffeineDose,
        what: String,
        nowMillis: Long,
        bedMinute: Int,
        halfLifeHours: Float
    ): String {
        val line = CaffeineSettings.SLEEP_FRIENDLY_MG
        val doses = existing + extra
        val from = maxOf(nowMillis, extra.atMillis)
        val bed = nextBedtime(from, bedMinute)
        val atBed = amountAt(doses, bed, halfLifeHours)
        return when (val v = sleepVerdict(existing, extra, nowMillis, halfLifeHours, line)) {
            SleepVerdict.NeverAffects -> "$what stays under $line mg, no problem for sleep."
            is SleepVerdict.ClearAt ->
                if (v.atMillis <= bed) "$what: under $line mg by ${clockLabel(v.atMillis)}, still before bed."
                else "$what leaves about ${atBed.roundToInt()} mg at bedtime" + (if (atBed > CaffeineSettings.KEEPS_YOU_UP_MG) ", enough to keep you up." else ".")
            SleepVerdict.NotWithin36h -> "$what leaves about ${atBed.roundToInt()} mg at bedtime, enough to keep you up."
        }
    }

    private fun gapBeforeBed(gapMillis: Long): String {
        val minutes = gapMillis / 60_000L
        return when {
            minutes < 45 -> "just before bed"
            minutes < 90 -> "an hour before bed"
            else -> "${(minutes / 60.0).roundToInt()} hours before bed"
        }
    }

    /** "11:20 PM". */
    private fun clockLabel(epochMillis: Long): String {
        val t = java.time.Instant.ofEpochMilli(epochMillis).atZone(java.time.ZoneId.systemDefault()).toLocalTime()
        return WaterPace.clockLabel(t.hour * 60 + t.minute)
    }

    /** Every list of drinks: least caffeine first, then by name. */
    val drinkOrder: Comparator<CaffeinePreset> = compareBy<CaffeinePreset> { it.mg }.thenBy { it.label.lowercase() }

    /** Added to everyone's list once (spec 23). About 9.7 mg per 100 ml, like regular Coke; Diet Coke has more. */
    val COLA_ZERO = CaffeinePreset("Cola Zero", "330 ml can", 32, ml = 330, kcal = 0f, proteinG = 0f, fatG = 0f, carbsG = 0f)

    /** The drinks a new install starts with (Settings → Caffeine → Your drinks). Rough, well-known figures. */
    val DEFAULT_DRINKS: List<CaffeinePreset> = listOf(
        CaffeinePreset("Green tea", "250 ml", 28, ml = 250, kcal = 2f, proteinG = 0f, fatG = 0f, carbsG = 0f),
        COLA_ZERO,
        CaffeinePreset("Black tea", "250 ml", 47, ml = 250, kcal = 2f, proteinG = 0f, fatG = 0f, carbsG = 0.5f),
        CaffeinePreset("Espresso", "single shot", 63, ml = 30, kcal = 3f, proteinG = 0.1f, fatG = 0.2f, carbsG = 0.5f),
        CaffeinePreset("Latte / cappuccino", "1 shot", 63, ml = 250, kcal = 130f, proteinG = 7f, fatG = 5f, carbsG = 11f),
        CaffeinePreset("Red Bull", "250 ml can", 80, ml = 250, kcal = 112f, proteinG = 0f, fatG = 0f, carbsG = 27.5f),
        CaffeinePreset("Double espresso", "2 shots", 126, ml = 60, kcal = 5f, proteinG = 0.2f, fatG = 0.4f, carbsG = 1f),
        CaffeinePreset("Monster", "500 ml can", 160, ml = 500, kcal = 240f, proteinG = 0f, fatG = 0f, carbsG = 56f)
    ).sortedWith(drinkOrder)

    /** Offered as one-tap adds in Your drinks, when they're not in the list already. */
    val SUGGESTED_DRINKS: List<CaffeinePreset> = listOf(
        CaffeinePreset("Cola", "330 ml can", 32, ml = 330, kcal = 139f, proteinG = 0f, fatG = 0f, carbsG = 35f),
        CaffeinePreset("Matcha", "1 tsp", 70, ml = 250, kcal = 6f, proteinG = 0.6f, fatG = 0.1f, carbsG = 0.8f),
        CaffeinePreset("Coffee", "mug, 250 ml", 95, ml = 250, kcal = 2f, proteinG = 0.3f, fatG = 0f, carbsG = 0f),
        CaffeinePreset("Cold brew", "350 ml", 155, ml = 350, kcal = 5f, proteinG = 0.3f, fatG = 0f, carbsG = 0f),
        CaffeinePreset("Celsius", "355 ml can", 200, ml = 355, kcal = 10f, proteinG = 0f, fatG = 0f, carbsG = 2f),
        CaffeinePreset("Caffeine pill", "1 tablet", 200, ml = null, kcal = 0f, proteinG = 0f, fatG = 0f, carbsG = 0f)
    ).sortedWith(drinkOrder)

    /** The planner's quick picks on a new install (the user's stars replace them). */
    val DEFAULT_QUICK_DRINKS: List<String> = listOf("Espresso", "Latte / cappuccino", "Double espresso")

    /** How many drinks sit on the planner card; the rest are behind "More…". */
    const val QUICK_DRINK_COUNT = 3

    /**
     * The planner card's drinks: the starred ones that are still in [drinks], topped up with the first
     * unstarred ones so there are always [QUICK_DRINK_COUNT] (or as many as exist), least caffeine first.
     */
    fun quickDrinks(drinks: List<CaffeinePreset>, starred: List<String>): List<CaffeinePreset> {
        val sorted = drinks.sortedWith(drinkOrder)
        val picked = sorted.filter { d -> starred.any { it.equals(d.label, ignoreCase = true) } }.take(QUICK_DRINK_COUNT)
        // Cola Zero fills a gap last: it was added to everyone's list, so it shouldn't move what the card shows (spec 23).
        val fill = sorted.filterNot { it in picked }.sortedBy { it.label == COLA_ZERO.label }.take(QUICK_DRINK_COUNT - picked.size)
        return (picked + fill).sortedWith(drinkOrder)
    }

    /** Your drinks as stored: `[{"label","serving","mg","ml","kcal","p","f","c"}]` (the last five optional). */
    fun drinksToJson(drinks: List<CaffeinePreset>): String = org.json.JSONArray().apply {
        drinks.forEach { d ->
            val o = org.json.JSONObject().put("label", d.label).put("serving", d.serving).put("mg", d.mg)
            d.ml?.let { o.put("ml", it) }
            d.kcal?.let { o.put("kcal", it.toDouble()) }
            d.proteinG?.let { o.put("p", it.toDouble()) }
            d.fatG?.let { o.put("f", it.toDouble()) }
            d.carbsG?.let { o.put("c", it.toDouble()) }
            put(o)
        }
    }.toString()

    /**
     * A drink saved before drinks had sizes (pre-2.20) gets the built-in size and nutrition when its name and
     * caffeine still match a built-in one, so the planner can log it without the user filling anything in.
     */
    fun withKnownNutrition(d: CaffeinePreset): CaffeinePreset {
        if (d.kcal != null) return d
        val known = (DEFAULT_DRINKS + SUGGESTED_DRINKS).firstOrNull { it.label.equals(d.label, ignoreCase = true) && it.mg == d.mg }
            ?: return d
        return d.copy(ml = known.ml, kcal = known.kcal, proteinG = known.proteinG, fatG = known.fatG, carbsG = known.carbsG)
    }

    /** Null when [raw] is missing or unreadable (the defaults apply); never an empty list. */
    fun drinksFromJson(raw: String?): List<CaffeinePreset>? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val arr = org.json.JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val label = o.optString("label").trim()
                val mg = o.optInt("mg", 0)
                fun num(k: String): Float? = if (o.has(k) && !o.isNull(k)) o.optDouble(k).toFloat().takeIf { !it.isNaN() && it >= 0f } else null
                if (label.isEmpty() || mg <= 0) null else withKnownNutrition(
                    CaffeinePreset(
                        label, o.optString("serving").trim(), mg,
                        ml = num("ml")?.toInt()?.takeIf { it > 0 },
                        kcal = num("kcal"), proteinG = num("p"), fatG = num("f"), carbsG = num("c")
                    )
                )
            }.distinctBy { it.label.lowercase() }.sortedWith(drinkOrder).takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    /**
     * Where caffeine does its job — the "peak focus" columns on the caffeine curve (the 17 Nov review, #1).
     * The alertness effect follows how much is in the blood, strongest around the top of the curve, so each
     * local top of the summed level that reaches [CaffeineSettings.SLEEP_FRIENDLY_MG] (below that, caffeine
     * does little either way) gets a window: the stretch around it where the level stays at or above
     * [PEAK_SHARE] of that top. It follows the user's half-life by itself. Windows that touch merge.
     */
    fun peakWindows(
        doses: List<CaffeineDose>,
        fromMillis: Long,
        toMillis: Long,
        halfLifeHours: Float,
        stepMinutes: Int = 5
    ): List<PeakWindow> {
        if (doses.isEmpty() || toMillis <= fromMillis || stepMinutes <= 0) return emptyList()
        val step = stepMinutes * 60_000L
        val times = generateSequence(fromMillis) { it + step }.takeWhile { it <= toMillis }.toList()
        if (times.size < 3) return emptyList()
        val levels = times.map { amountAt(doses, it, halfLifeHours) }
        val found = mutableListOf<PeakWindow>()
        for (i in 1 until levels.size - 1) {
            val top = levels[i]
            if (top < CaffeineSettings.SLEEP_FRIENDLY_MG || top <= levels[i - 1] || top < levels[i + 1]) continue
            var a = i
            var b = i
            while (a > 0 && levels[a - 1] >= PEAK_SHARE * top) a--
            while (b < levels.size - 1 && levels[b + 1] >= PEAK_SHARE * top) b++
            found += PeakWindow(times[a], times[b], times[i], top)
        }
        // Overlapping or touching windows (two drinks close together) become one, keeping the higher top.
        return found.sortedBy { it.startMillis }.fold(mutableListOf()) { acc, w ->
            val last = acc.lastOrNull()
            if (last != null && w.startMillis <= last.endMillis + step) {
                acc[acc.lastIndex] = PeakWindow(
                    last.startMillis, maxOf(last.endMillis, w.endMillis),
                    if (w.peakMg > last.peakMg) w.peakAtMillis else last.peakAtMillis, maxOf(last.peakMg, w.peakMg)
                )
            } else acc += w
            acc
        }
    }

    /** How close to its top the level must stay to count as "peak focus" — within a quarter (the user's pick). */
    const val PEAK_SHARE = 0.75f

    /** The level sampled evenly from [fromMillis] to [toMillis] — the detail chart's line. */
    fun curve(doses: List<CaffeineDose>, fromMillis: Long, toMillis: Long, points: Int, halfLifeHours: Float): List<Float> {
        if (points < 2 || toMillis <= fromMillis) return emptyList()
        val span = (toMillis - fromMillis).toDouble()
        return (0 until points).map { i ->
            amountAt(doses, fromMillis + (span * i / (points - 1)).toLong(), halfLifeHours)
        }
    }

    /**
     * A rough built-in guess (mg) for a food whose caffeine hasn't been checked yet, from its name —
     * the offline fallback so the tracker is never blind to a plain coffee or an energy drink. Null
     * when the name gives no clue (most foods have none). Deliberately conservative: specific,
     * well-known drinks only, and caffeine-free lookalikes (decaf, herbal tea) first.
     */
    fun estimateMg(name: String, grams: Float): Float? {
        if (grams <= 0f) return null
        // Whole words only (TextMatch) — "cola" mustn't match "chocolate", nor "tea" "steak".
        val per100 = ESTIMATES.firstOrNull { (words, _) -> TextMatch.containsAny(name, words) }?.second ?: return null
        return per100 * grams / 100f
    }

    /** Keyword → mg per 100 ml/g. First match wins, so caffeine-free and specific entries come first. */
    private val ESTIMATES: List<Pair<List<String>, Float>> = listOf(
        listOf("decaf*", "caffeine free", "koffeinfrei", "bez kofeinu", "bezkofeinov*") to 1f,
        listOf("herbal", "rooibos", "chamomile", "camomile", "peppermint tea", "mint tea", "fruit tea",
            "hibiscus", "turmeric latte", "golden milk", "coffee cake", "creamer", "coffee mate", "hot chocolate") to 0f,
        listOf("dark chocolate", "hořká čokoláda", "horká čokoláda") to 60f,
        listOf("milk chocolate", "mléčná čokoláda", "mliečna čokoláda") to 20f,
        listOf("tiramisu") to 8f,
        listOf("espresso", "ristretto", "doppio") to 210f,
        listOf("cold brew") to 45f,
        listOf("celsius", "bang energy", "reign") to 60f,
        listOf("red bull", "monster", "rockstar", "energy drink", "hell energy", "burn energy", "tiger energy",
            "big shock", "semtex", "енергетик", "енергетичний напій") to 32f,
        listOf("matcha") to 25f,
        listOf("yerba", "mate tea", "club-mate", "club mate") to 30f,
        listOf("chai") to 15f,
        listOf("flat white") to 45f,
        listOf("americano", "long black", "cappuccino", "latte", "macchiato", "cortado", "mocha", "frappuccino", "iced coffee") to 30f,
        listOf("instant coffee") to 25f,
        listOf("coffee", "káv*", "kava", "кава", "кофе") to 40f,
        listOf("green tea", "white tea", "oolong") to 12f,
        listOf("iced tea", "ice tea") to 8f,
        listOf("black tea", "earl grey", "english breakfast", "assam", "darjeeling", "tea", "čaj", "чай") to 20f,
        listOf("mountain dew") to 15f,
        listOf("cola zero", "coke zero", "cocacola zero") to 9.7f,
        listOf("diet coke", "coca-cola light", "coke light", "pepsi max") to 13f,
        listOf("kofola", "dr pepper", "cola", "coca-cola", "coke", "pepsi") to 10f
    )
}
