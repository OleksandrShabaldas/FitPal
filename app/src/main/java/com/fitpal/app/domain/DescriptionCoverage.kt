package com.fitpal.app.domain

/**
 * Did the AI account for everything the user typed? It once answered "шашлык с аджыкой, салат мимоза, салат
 * оливье, shrimps, orange juice" with two foods, and the rest was silently gone. So each food now says which of the
 * user's own words it covers ("said"), and this compares those with the text. It works in any language, because it
 * only ever compares the user's words with themselves. Pure; used by [com.fitpal.app.ml.DescriptionReader].
 */
object DescriptionCoverage {
    // A comma inside a number ("0,5 l") isn't a separator, and neither is the dot in "1.5".
    private val COMMAS = Regex("(?<!\\d),|,(?!\\d)|[;\\n•]|\\.(?=\\s|$)")
    private val JOINERS = Regex("\\s[+&]\\s|(?<![\\p{L}\\p{N}])(?:and|with|plus|then|и|с|со|та|і|й|з|із|зі|se|s|a|i)(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
    private val WORD = Regex("[\\p{L}\\p{M}]+")

    /** Words that say nothing about which food it is. */
    private val EMPTY_WORDS = setOf(
        "a", "an", "the", "of", "with", "and", "plus", "then", "some", "my", "in", "on", "for", "g", "gr", "kg", "ml", "l", "oz", "pcs",
        "и", "с", "со", "та", "і", "й", "з", "із", "зі", "в", "у", "на", "г", "гр", "мл", "л", "кг", "шт", "se", "s", "i", "na", "v", "ks"
    )

    /** The comma-separated pieces: "шашлык с аджыкой", "салат мимоза"… A sauce belongs to the dish in its own piece. */
    fun pieces(text: String): List<String> = text.split(COMMAS).map { it.trim() }.filter { words(it).isNotEmpty() }

    /** The finest pieces: [pieces], also cut at "with" / "and" / "с" / "и". */
    fun segments(text: String): List<String> = pieces(text).flatMap { it.split(JOINERS) }.map { it.trim() }.filter { words(it).isNotEmpty() }

    /**
     * The [segments] none of the [evidence] phrases mention. Judged by the words that set a segment apart: with "салат
     * мимоза" and "салат оливье" in one meal, "салат" proves nothing.
     */
    fun missing(segments: List<String>, evidence: List<String>): List<String> {
        val seen = evidence.flatMap(::words)
        val all = segments.map(::words)
        return segments.filterIndexed { i, _ ->
            val others = all.filterIndexed { j, w -> j != i && w != all[i] }.flatten()
            val own = all[i].filter { w -> others.none { same(it, w) } }.ifEmpty { all[i] }
            own.isNotEmpty() && own.none { w -> seen.any { same(it, w) } }
        }
    }

    /** Which of [pieces] a food that covers [said] came from, or -1. */
    fun pieceOf(pieces: List<String>, said: List<String>): Int =
        if (said.isEmpty()) -1 else pieces.indices.firstOrNull { i -> missing(pieces, said).none { it == pieces[i] } } ?: -1

    private fun words(s: String): List<String> =
        WORD.findAll(s.lowercase()).map { it.value }.filter { it !in EMPTY_WORDS }.toList()

    /** The same word, give or take an ending or a typo the AI corrected ("аджыкой" / "аджика"). */
    private fun same(a: String, b: String): Boolean {
        if (a == b) return true
        val short = minOf(a.length, b.length)
        val long = maxOf(a.length, b.length)
        if (short < 4) return false
        if (a.commonPrefixWith(b).length >= maxOf(4f, long * 0.75f)) return true
        return distance(a, b) <= if (short >= 6) 2 else 1
    }

    private fun distance(a: String, b: String): Int {
        var row = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val next = IntArray(b.length + 1)
            next[0] = i
            for (j in 1..b.length) next[j] = minOf(row[j] + 1, next[j - 1] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            row = next
        }
        return row[b.length]
    }
}
