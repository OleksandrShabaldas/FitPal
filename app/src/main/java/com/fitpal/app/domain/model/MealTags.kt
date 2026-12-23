package com.fitpal.app.domain.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * The user's meal tags (the 17 Nov review, #4): two rows on a meal's "When and where" panel — **where and
 * who with** (Home, Family meal, …) and **how you felt** (Hungry, Stressed, …). Both are edited in Settings →
 * Logging & meal times → Situation tags: renamed, reordered, hidden, and added to. Built-in tags can be hidden
 * but not deleted; the user's own can be deleted.
 *
 * A meal stores its tags as text ([MealContext] for the situation tags in `meal_logs.context`, the feelings in
 * `meal_logs.feelings`), so renaming a tag changes the list for new meals only (the user's choice) and an old
 * meal keeps the words it was logged with.
 *
 * A situation tag can have tags [inside] it (spec 23): Social → Birthday party, Movie night… They work like the main
 * ones (reorder, rename, hide, add your own) and are stored with their main tag ([MealContext.inside]).
 */
data class TagItem(val name: String, val builtIn: Boolean = false, val hidden: Boolean = false, val inside: List<TagItem> = emptyList()) {
    val shownInside: List<String> get() = inside.filterNot { it.hidden }.map { it.name }

    /** Is [name] free to use inside this tag? */
    fun canAddInside(name: String): Boolean {
        val n = TagSettings.clean(name)
        return n.isNotEmpty() && inside.size < TagSettings.MAX_PER_ROW && inside.none { it.name.equals(n, ignoreCase = true) }
    }
}

data class TagSettings(
    val situation: List<TagItem> = DEFAULT_SITUATION,
    val feelings: List<TagItem> = DEFAULT_FEELINGS
) {
    /** The tags offered as chips, in the user's order. */
    val shownSituation: List<String> get() = situation.filterNot { it.hidden }.map { it.name }
    val shownFeelings: List<String> get() = feelings.filterNot { it.hidden }.map { it.name }

    /** Is [tag] one of the feelings (so it's stored in `feelings`, not `context`)? Case-insensitive. */
    fun isFeeling(tag: String): Boolean = MealContext.parentOf(tag) == null && feelings.any { it.name.equals(tag, ignoreCase = true) }

    /** A meal's one tag set split into (situation, feelings) for storage. */
    fun split(tags: Set<String>): Pair<Set<String>, Set<String>> = tags.partition { !isFeeling(it) }.let { (a, b) -> a.toSet() to b.toSet() }

    /** Is [name] free to use as a new tag (not blank, not too long, not already in either row)? */
    fun canAdd(name: String): Boolean {
        val n = clean(name)
        return n.isNotEmpty() &&
            (situation + feelings).none { it.name.equals(n, ignoreCase = true) }
    }

    /** This list with [name] added inside the situation tag [parent] (unchanged when it can't be). */
    fun withInside(parent: String, name: String): TagSettings = copy(situation = situation.map {
        if (it.name.equals(parent, ignoreCase = true) && it.canAddInside(name)) it.copy(inside = it.inside + TagItem(clean(name))) else it
    })

    fun toJson(): String = JSONObject()
        .put("situation", itemsJson(situation))
        .put("feelings", itemsJson(feelings))
        .toString()

    companion object {
        /** Up to this many tags in a row, so tagging stays one quick tap. */
        const val MAX_PER_ROW = 16
        const val MAX_NAME = 24

        /** A tag name as it can be stored: no commas or ">" (they separate tags in a meal's column), one line, not too long. */
        fun clean(name: String): String = name.replace(Regex("[,>\\s]+"), " ").trim().take(MAX_NAME).trim()

        /** What's inside the built-in situation tags to start with (the user's pick on the 23 December review). */
        val DEFAULT_INSIDE: Map<String, List<String>> = mapOf(
            "Home" to listOf("Cooked myself", "Leftovers", "Takeaway", "With my partner", "Alone", "In front of a screen"),
            "Restaurant" to listOf("Fast food", "Café", "Buffet", "Bar or pub", "Fine dining"),
            "Family meal" to listOf("Sunday lunch", "Holiday meal", "At grandparents'"),
            "Work/school" to listOf("Canteen", "Packed lunch", "At my desk", "Work lunch"),
            "Social" to listOf("Birthday party", "Christmas dinner", "Movie night", "House party", "Date", "Wedding", "Drinks with friends"),
            "On the go" to listOf("Car", "Train or bus", "Walking"),
            "Travel" to listOf("Hotel", "Airport or plane", "Abroad")
        )

        private fun defaultInside(tag: String): List<TagItem> = DEFAULT_INSIDE[tag].orEmpty().map { TagItem(it, builtIn = true) }

        val DEFAULT_SITUATION = MealContext.ALL.map { TagItem(it, builtIn = true, inside = defaultInside(it)) }
        val DEFAULT_FEELINGS = listOf("Hungry", "Stressed", "Tired", "Bored", "Celebrating", "Rushed")
            .map { TagItem(it, builtIn = true) }

        /** Reads the stored JSON; anything missing or unreadable falls back to the defaults. */
        fun fromJson(raw: String?): TagSettings {
            if (raw.isNullOrBlank()) return TagSettings()
            return runCatching {
                val o = JSONObject(raw)
                TagSettings(
                    situation = readItems(o.optJSONArray("situation")) ?: DEFAULT_SITUATION,
                    feelings = readItems(o.optJSONArray("feelings")) ?: DEFAULT_FEELINGS
                )
            }.getOrDefault(TagSettings())
        }

        private fun itemsJson(items: List<TagItem>): JSONArray = JSONArray().apply {
            items.forEach { put(JSONObject().put("name", it.name).put("builtIn", it.builtIn).put("hidden", it.hidden).put("inside", itemsJson(it.inside))) }
        }

        private fun readItems(arr: JSONArray?): List<TagItem>? {
            arr ?: return null
            val seen = mutableSetOf<String>()
            return (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val name = o.optString("name").trim().take(MAX_NAME)
                if (name.isEmpty() || !seen.add(name.lowercase())) return@mapNotNull null
                val builtIn = o.optBoolean("builtIn", false)
                // Lists saved before tags had tags inside them (2.21 and older) get the built-in ones.
                val inside = if (o.has("inside")) readItems(o.optJSONArray("inside")).orEmpty() else if (builtIn) defaultInside(name) else emptyList()
                TagItem(name, builtIn, o.optBoolean("hidden", false), inside)
            }.take(MAX_PER_ROW)
        }
    }
}
