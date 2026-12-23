package com.fitpal.app.domain.model

/**
 * The one-tap meal situation tags ("Home", "Family meal", …). A meal can carry several — a family
 * dinner at home is both — stored on [com.fitpal.app.data.local.entity.MealLogEntity.context] joined
 * as "Home, Family meal". A single older tag ("Restaurant") parses back as a one-tag set.
 *
 * A tag can have tags inside it (23 December, spec 23): "Birthday party" inside "Social" is held and stored as
 * `Social > Birthday party`, always together with its main tag in a set ("Social"), and shown to people and the
 * coach as "Social: Birthday party" ([display]).
 */
object MealContext {
    /** The built-in situation tags — the defaults of the user's own list ([TagSettings], 2.18). */
    val ALL = listOf("Home", "Restaurant", "Family meal", "Work/school", "Social", "On the go", "Travel")

    private const val SEPARATOR = ", "
    private const val INSIDE = " > "

    /** The tag [name] inside the main tag [parent]. */
    fun inside(parent: String, name: String): String = parent + INSIDE + name

    /** The main tag of a tag inside another, or null for a main tag. */
    fun parentOf(tag: String): String? = tag.indexOf(INSIDE).takeIf { it > 0 }?.let { tag.substring(0, it) }

    /** A tag's own word: "Birthday party" for `Social > Birthday party`. */
    fun nameOf(tag: String): String = if (parentOf(tag) == null) tag else tag.substringAfter(INSIDE)

    /** The tags stored in a context column (empty when untagged). An inside tag brings its main tag with it. */
    fun parse(value: String?): Set<String> =
        value?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
            ?.flatMap { listOfNotNull(parentOf(it), it) }?.toSet().orEmpty()

    /** The column value for a set of tags, in [order] (the user's list); null when empty. */
    fun format(tags: Set<String>, order: List<String> = ALL): String? {
        if (tags.isEmpty()) return null
        // "Social > Birthday party" already says Social.
        return grouped(tags, order).flatMap { (main, subs) -> if (subs.isEmpty()) listOf(main) else subs.map { inside(main, it) } }
            .joinToString(SEPARATOR)
    }

    /** "Home · Social: Birthday party, Movie night" — how tags read on a meal and in the coach's food log. */
    fun display(tags: Set<String>, order: List<String> = ALL): String? =
        grouped(tags, order).joinToString(" · ") { (main, subs) -> if (subs.isEmpty()) main else "$main: ${subs.joinToString(", ")}" }
            .takeIf { it.isNotEmpty() }

    /** [display] of a stored column. */
    fun display(value: String?): String? = display(parse(value), emptyList())

    /** Each main tag with what's picked inside it: [order] first, anything else after it. */
    private fun grouped(tags: Set<String>, order: List<String>): List<Pair<String, List<String>>> {
        val mains = tags.map { parentOf(it) ?: it }.distinct()
        val ordered = order.filter { it in mains } + mains.filter { it !in order }.let { if (order.isEmpty()) it else it.sorted() }
        return ordered.map { m -> m to tags.filter { parentOf(it) == m }.map(::nameOf) }
    }

    /** Flip one tag within [current]. Taking a main tag off takes off what's inside it; an inside tag puts its main tag on. */
    fun toggle(current: Set<String>, tag: String): Set<String> = when {
        tag in current -> current.filterNot { it == tag || parentOf(it) == tag }.toSet()
        else -> current + listOfNotNull(parentOf(tag), tag)
    }
}
