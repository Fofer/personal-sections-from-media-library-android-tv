package com.fofer.personalsections

import java.text.Normalizer
import java.util.Locale

/**
 * Search over titles already loaded for the chosen sections (or one row). Nothing is fetched
 * per keystroke. Matches titles, show names, episode or video titles and cast, ignoring case
 * and accents; every word typed has to appear somewhere.
 */
object Search {
    private val MARKS = Regex("\\p{Mn}+")

    fun fold(s: String): String =
        MARKS.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "").lowercase(Locale.US)

    fun words(query: String): List<String> = fold(query).split(Regex("\\s+")).filter { it.isNotEmpty() }

    private fun haystack(i: LibraryItem): String =
        fold(listOf(i.title, i.episodeTitle, i.cast.joinToString(" ")).joinToString(" "))

    fun matches(i: LibraryItem, words: List<String>): Boolean {
        if (words.isEmpty()) return false
        val h = haystack(i)
        return words.all { h.contains(it) }
    }

    /** One title once, even when it's in several rows. */
    fun distinct(items: List<LibraryItem>): List<LibraryItem> = items.distinctBy { it.kind.name + ":" + it.id.ifBlank { it.title + it.episodeTitle } }

    /** Result groups in a fixed order; empty groups left out. */
    fun grouped(items: List<LibraryItem>, query: String): List<Pair<String, List<LibraryItem>>> {
        val w = words(query)
        val hits = items.filter { matches(it, w) }
        val groups = linkedMapOf(
            "Movies" to listOf(Kind.MOVIE),
            "Shows" to listOf(Kind.SHOW),
            "Episodes" to listOf(Kind.EPISODE, Kind.SEASON),
            "Videos" to listOf(Kind.VIDEO, Kind.GROUP),
            "Collections" to listOf(Kind.COLLECTION),
        )
        return groups.mapNotNull { (name, kinds) ->
            val list = hits.filter { it.kind in kinds }
            if (list.isEmpty()) null else name to list
        }
    }
}
