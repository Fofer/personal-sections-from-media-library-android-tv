package com.fofer.personalsections

import java.util.Locale

/**
 * Long rows: home shows the first [HOME_MAX] titles and ends the row with a See all card.
 * The See all page lists every title matching the row's rules (its limit left off), with a
 * sort and a filter that are remembered for each row.
 */
object SeeAll {
    const val HOME_MAX = 15

    enum class Sort(val id: String, val label: String) {
        ROW("row", "Row order"),
        TITLE("title", "Title A–Z"),
        ADDED_SECTION("added_section", "Recently added to this section"),
        ADDED("added", "Recently added to Channels"),
        RELEASED_NEW("released_new", "Release or air date, newest"),
        RELEASED_OLD("released_old", "Release or air date, oldest"),
        YEAR_NEW("year_new", "Year, newest"),
        YEAR_OLD("year_old", "Year, oldest"),
        SHORTEST("shortest", "Length, shortest"),
        LONGEST("longest", "Length, longest"),
        UPDATED("updated", "Recently updated");

        companion object {
            /** Until a sort is picked for the row, See all shows the newest to the section first. */
            fun of(id: String?): Sort = values().firstOrNull { it.id == id } ?: ADDED_SECTION
        }
    }

    const val ALL = "all"
    const val UNWATCHED = "unwatched"
    const val IN_PROGRESS = "in_progress"
    const val FAVORITES = "favorites"
    const val GENRE = "genre:"
    const val RATING = "rating:"
    const val DECADE = "decade:"

    /** What home shows of a row: its first titles, and whether to end it with See all. */
    fun home(r: RowQuery.Result, showMore: Boolean): Pair<List<LibraryItem>, Boolean> {
        val items = r.items.take(HOME_MAX)
        return items to (r.matched > items.size || (showMore && r.matched > 0))
    }

    /** Remembered per row, by its name, type and rules. */
    fun prefKey(name: String, row: SectionRow): String =
        listOf(name, row.contentType, row.query, row.parentId).joinToString("|")

    /** Sorts that make sense for these titles: length only when lengths are known, "Recently updated" only for shows. */
    fun sorts(items: List<LibraryItem>): List<Sort> = Sort.values().filter {
        when (it) {
            Sort.UPDATED -> items.any { i -> i.kind == Kind.SHOW }
            Sort.SHORTEST, Sort.LONGEST -> items.any { i -> i.durationSec > 0 }
            Sort.YEAR_NEW, Sort.YEAR_OLD -> items.any { i -> year(i) != null }
            else -> true
        }
    }

    /** The title's year, from its year field or its release or air date. */
    fun year(i: LibraryItem): Int? {
        if (i.releaseYear in 1800..2200) return i.releaseYear
        return dateKey(i)?.let { java.time.LocalDate.ofEpochDay(it).year }
    }

    fun decade(i: LibraryItem): Int? = year(i)?.let { it / 10 * 10 }

    fun ratings(items: List<LibraryItem>): List<String> =
        items.map { it.contentRating.trim() }.filter { it.isNotEmpty() }
            .distinctBy { it.uppercase(Locale.US) }.sortedBy { it.uppercase(Locale.US) }

    fun decades(items: List<LibraryItem>): List<Int> = items.mapNotNull { decade(it) }.distinct().sortedDescending()

    fun genres(items: List<LibraryItem>): List<String> =
        items.flatMap { it.genres }.map { it.trim() }.filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.US) }.sortedBy { it.lowercase(Locale.US) }

    /**
     * Filter choices as (id, label), each only when these titles carry that kind of data:
     * Unwatched and In progress for titles that play, Favorites, ratings, decades, genres.
     */
    fun filters(items: List<LibraryItem>): List<Pair<String, String>> {
        val out = mutableListOf(ALL to "All")
        if (items.any { it.kind.playable }) {
            out += UNWATCHED to "Unwatched"
            out += IN_PROGRESS to "In progress"
        }
        if (items.any { it.favorited }) out += FAVORITES to "Favorites"
        ratings(items).forEach { out += (RATING + it) to "Rated $it" }
        decades(items).forEach { out += (DECADE + it) to "${it}s" }
        genres(items).forEach { out += (GENRE + it) to "Genre: $it" }
        return out
    }

    /** A saved filter that no longer fits these titles (a genre that's gone) falls back to All. */
    fun validFilter(id: String, items: List<LibraryItem>): String =
        if (filters(items).any { it.first == id }) id else ALL

    /** Release date, else air date, else the year; null when none is known. */
    fun dateKey(i: LibraryItem): Long? {
        Format.parseDate(i.releaseDate)?.let { return it.toEpochDay() }
        Format.parseDate(i.airDate)?.let { return it.toEpochDay() }
        if (i.releaseYear in 1800..2200) return java.time.LocalDate.of(i.releaseYear, 1, 1).toEpochDay()
        return null
    }

    fun apply(
        items: List<LibraryItem>,
        sort: Sort,
        filter: String,
        watched: (LibraryItem) -> Boolean,
        inProgress: (LibraryItem) -> Boolean,
        addedToSection: (LibraryItem) -> Long = { it.createdAt },
    ): List<LibraryItem> {
        val kept = when {
            filter == UNWATCHED -> items.filter { !it.kind.playable || !watched(it) }
            filter == IN_PROGRESS -> items.filter { it.kind.playable && inProgress(it) }
            filter == FAVORITES -> items.filter { it.favorited }
            filter.startsWith(RATING) -> {
                val r = filter.removePrefix(RATING)
                items.filter { it.contentRating.trim().equals(r, ignoreCase = true) }
            }
            filter.startsWith(DECADE) -> {
                val d = filter.removePrefix(DECADE).toIntOrNull()
                items.filter { decade(it) == d }
            }
            filter.startsWith(GENRE) -> {
                val g = filter.removePrefix(GENRE)
                items.filter { i -> i.genres.any { it.trim().equals(g, ignoreCase = true) } }
            }
            else -> items
        }
        return when (sort) {
            Sort.ROW -> kept
            Sort.TITLE -> kept.sortedBy { RowQuery.sortTitle(it.title + " " + it.episodeTitle) }
            Sort.ADDED_SECTION -> kept.sortedByDescending(addedToSection)
            Sort.ADDED -> kept.sortedByDescending { it.createdAt }
            Sort.UPDATED -> kept.sortedByDescending { it.updatedAt }
            // Titles with no date go last either way.
            Sort.RELEASED_NEW -> kept.sortedWith(compareBy<LibraryItem> { dateKey(it) == null }.thenByDescending { dateKey(it) ?: 0L })
            Sort.RELEASED_OLD -> kept.sortedWith(compareBy<LibraryItem> { dateKey(it) == null }.thenBy { dateKey(it) ?: 0L })
            Sort.YEAR_NEW -> kept.sortedWith(compareBy<LibraryItem> { year(it) == null }.thenByDescending { year(it) ?: 0 })
            Sort.YEAR_OLD -> kept.sortedWith(compareBy<LibraryItem> { year(it) == null }.thenBy { year(it) ?: 0 })
            // Unknown lengths go last.
            Sort.SHORTEST -> kept.sortedWith(compareBy<LibraryItem> { it.durationSec <= 0 }.thenBy { it.durationSec })
            Sort.LONGEST -> kept.sortedWith(compareBy<LibraryItem> { it.durationSec <= 0 }.thenByDescending { it.durationSec })
        }
    }
}
