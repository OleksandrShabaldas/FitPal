package com.fitpal.app.domain.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * "Your new habit" (spec 21, the 16 Dec review): one if-then habit at a time, proposed by the coach inside an overview's
 * own reply (a `HABIT:` line, no extra call), accepted or edited by the person, shown where they'll see it, and
 * finished ("Habits you've built") when it runs on its own. Progress is read from what's logged — never asked.
 */
/** NEXT = "Up next": saved while another habit runs, offered when that one ends (spec 22, bug 5). At most one. */
enum class HabitStatus { PROPOSED, ACTIVE, NEXT, BUILT, STOPPED, DISMISSED }

/** What keeps it in mind outside the app: a physical cue (a note on the fridge), a phone cue (rare), or none. */
enum class CueKind { PHYSICAL, PHONE, NONE;
    companion object { fun from(raw: String?): CueKind = entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: NONE }
}

/**
 * How progress is read from the logs, chosen by the coach from a fixed set (spec 21 "Progress"). Stored as
 * "KIND:arg1:arg2". Unknown → [None].
 */
sealed interface HabitMeasure {
    /** The meal (a [MealTypes] id) stays under [kcal]. */
    data class MealUnder(val meal: String, val kcal: Int) : HabitMeasure
    /** Nothing eaten (plain water aside) after [minute] of the day. */
    data class NoEatingAfter(val minute: Int) : HabitMeasure
    /** At most [count] snacks a day. */
    data class SnacksAtMost(val count: Int) : HabitMeasure
    data class FibreAtLeast(val grams: Int) : HabitMeasure
    data class ProteinAtLeast(val grams: Int) : HabitMeasure
    /** A glass of water logged in the 30 minutes before [meal]. */
    data class WaterBefore(val meal: String) : HabitMeasure
    /** A food limit ([DietaryRuleKind] id) stays under its cap. */
    data class LimitUnder(val limit: String) : HabitMeasure
    data object None : HabitMeasure

    fun encode(): String = when (this) {
        is MealUnder -> "MEAL_UNDER_KCAL:$meal:$kcal"
        is NoEatingAfter -> "NO_EATING_AFTER:$minute"
        is SnacksAtMost -> "SNACKS_AT_MOST:$count"
        is FibreAtLeast -> "FIBRE_AT_LEAST:$grams"
        is ProteinAtLeast -> "PROTEIN_AT_LEAST:$grams"
        is WaterBefore -> "WATER_BEFORE:$meal"
        is LimitUnder -> "LIMIT_UNDER:$limit"
        None -> "NONE"
    }

    companion object {
        fun decode(raw: String?): HabitMeasure {
            val p = raw?.trim()?.split(':').orEmpty()
            fun int(i: Int) = p.getOrNull(i)?.trim()?.toIntOrNull()
            fun meal(i: Int) = p.getOrNull(i)?.trim()?.lowercase()?.takeIf { it in MealTypes.ALL }
            return when (p.firstOrNull()?.trim()?.uppercase()) {
                "MEAL_UNDER_KCAL" -> { val m = meal(1); val k = int(2); if (m != null && k != null && k in 100..3000) MealUnder(m, k) else None }
                "NO_EATING_AFTER" -> {
                    // "21:00" arrives as NO_EATING_AFTER:21:00 → minutes; a bare number is minutes.
                    val h = int(1); val m = int(2)
                    val minute = if (m != null && h != null) h * 60 + m else h
                    if (minute != null && minute in 0 until 24 * 60) NoEatingAfter(minute) else None
                }
                "SNACKS_AT_MOST" -> int(1)?.takeIf { it in 0..6 }?.let { SnacksAtMost(it) } ?: None
                "FIBRE_AT_LEAST" -> int(1)?.takeIf { it in 5..80 }?.let { FibreAtLeast(it) } ?: None
                "PROTEIN_AT_LEAST" -> int(1)?.takeIf { it in 20..300 }?.let { ProteinAtLeast(it) } ?: None
                "WATER_BEFORE" -> meal(1)?.let { WaterBefore(it) } ?: None
                "LIMIT_UNDER" -> p.getOrNull(1)?.trim()?.lowercase()?.takeIf { id -> DietaryRuleKind.entries.any { it.id == id } }?.let { LimitUnder(it) } ?: None
                else -> None
            }
        }
    }
}

/** What the coach proposed (the `HABIT:` line), before it's saved. */
data class HabitProposal(
    val text: String,
    val short: String,
    val reason: String,
    /** Two more reasons to offer as chips in Edit. */
    val reasons: List<String>,
    val cue: String,
    val cueKind: CueKind,
    val why: String,
    val tips: List<String>,
    /** A [MealTypes] id, or "any". */
    val meal: String,
    val measure: HabitMeasure
)

/**
 * The `HABIT:` line: split off the reply, then read leniently. Pure and unit-tested.
 * `{"text","short","reason","reasons":[…],"cue","cueKind","why","tips":[…],"meal","measure"}`.
 */
object HabitParser {
    const val MAX_TEXT = 140
    const val MAX_SHORT = 28
    const val MAX_REASON = 60
    const val MAX_CUE = 100
    const val MAX_WHY = 200
    const val MAX_TIP = 80

    /** (the reply without the line, the raw JSON or null). Anchored to the start of a line. */
    fun split(text: String): Pair<String, String?> {
        val lines = text.lines()
        // "**HABIT:**" and JSON spread over several lines are read too: they used to be lost without a word.
        val head = Regex("^[\\s*_#>-]*HABIT:[\\s*_]*", RegexOption.IGNORE_CASE)
        val idx = lines.indexOfLast { head.containsMatchIn(it) }
        if (idx < 0) return text to null
        var end = idx
        var raw = head.replace(lines[idx], "").trim()
        fun open(s: String) = s.isEmpty() || s.count { it == '{' } > s.count { it == '}' }
        while (open(raw) && end + 1 < lines.size && end - idx < 30 && !Regex("^[A-Z]{4,}\\b.*:").containsMatchIn(lines[end + 1])) {
            end++
            raw = (raw + "\n" + lines[end]).trim()
        }
        val rest = (lines.subList(0, idx) + lines.subList(end + 1, lines.size)).joinToString("\n").trimEnd()
        return rest to raw.ifBlank { null }
    }

    fun parse(raw: String?): HabitProposal? {
        if (raw.isNullOrBlank()) return null
        val start = raw.indexOf('{'); val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val o = runCatching { JSONObject(raw.substring(start, end + 1)) }.getOrNull() ?: return null
        val text = o.optString("text").trim().take(MAX_TEXT)
        if (text.length < 8) return null
        fun list(k: String, max: Int, n: Int) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it).trim().take(max) }.filter { it.isNotEmpty() } }.orEmpty().take(n)
        val meal = o.optString("meal").trim().lowercase().let { if (it in MealTypes.ALL) it else ANY }
        return HabitProposal(
            text = text,
            short = o.optString("short").trim().take(MAX_SHORT).ifEmpty { text.take(MAX_SHORT) },
            reason = o.optString("reason").trim().take(MAX_REASON),
            reasons = list("reasons", MAX_REASON, 2),
            cue = o.optString("cue").trim().take(MAX_CUE),
            cueKind = CueKind.from(o.optString("cueKind")),
            why = o.optString("why").trim().take(MAX_WHY),
            tips = list("tips", MAX_TIP, 3),
            meal = meal,
            measure = HabitMeasure.decode(o.optString("measure"))
        )
    }

    const val ANY = "any"

    fun tipsToJson(tips: List<String>): String = JSONArray(tips).toString()
    fun tipsFromJson(raw: String?): List<String> = runCatching {
        val a = JSONArray(raw ?: return emptyList()); (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }
    }.getOrDefault(emptyList())
}
