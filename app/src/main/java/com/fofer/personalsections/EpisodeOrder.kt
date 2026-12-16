package com.fofer.personalsections

/** Oldest-first or newest-first order for a show's episodes and season folders. */
object EpisodeOrder {
    /**
     * Episodes by air date when every one has a date; otherwise by season and episode
     * number. Newest first is the same list reversed.
     */
    fun episodes(eps: List<LibraryItem>, newestFirst: Boolean): List<LibraryItem> {
        val base = Seasons.sorted(eps)
        val dates = base.map { Format.parseDate(it.airDate) }
        val oldestFirst = if (base.isNotEmpty() && dates.all { it != null }) {
            base.zip(dates).sortedBy { it.second!! }.map { it.first }
        } else base
        return if (newestFirst) oldestFirst.reversed() else oldestFirst
    }

    /** Numbered seasons flip with the order; Specials and Other stay at the end. */
    fun folders(folders: List<LibraryItem>, newestFirst: Boolean): List<LibraryItem> {
        if (!newestFirst) return folders
        val numbered = folders.filter { it.season > 0 }
        return numbered.reversed() + folders.filter { it.season <= 0 }
    }

    fun label(newestFirst: Boolean) = if (newestFirst) "Newest first" else "Oldest first"
}
