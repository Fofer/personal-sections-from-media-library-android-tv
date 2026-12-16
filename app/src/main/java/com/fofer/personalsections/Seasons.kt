package com.fofer.personalsections

/**
 * Splits a show's episodes into season folders. A show with one folder's worth of
 * episodes stays a flat list. Specials (season 0) go after the numbered seasons, and
 * episodes with no season number go last, in "Other".
 */
object Seasons {
    const val SPECIALS = 0
    const val OTHER = -1

    /** A season folder's id: the show's id and the folder number. */
    fun id(showId: String, k: Int) = "$showId#season$k"

    /** Which folder an episode goes in. */
    fun key(ep: LibraryItem): Int = when {
        ep.season > 0 -> ep.season
        ep.season == 0 -> SPECIALS
        else -> OTHER
    }

    /** Folder order: 1, 2, 3 …, then Specials, then Other. */
    private fun order(k: Int): Int = when (k) {
        SPECIALS -> Int.MAX_VALUE - 1
        OTHER -> Int.MAX_VALUE
        else -> k
    }

    fun sorted(eps: List<LibraryItem>): List<LibraryItem> =
        eps.sortedWith(compareBy({ order(key(it)) }, { it.episode }, { it.createdAt }))

    fun title(k: Int): String = when (k) {
        SPECIALS -> "Specials"
        OTHER -> "Other"
        else -> "Season $k"
    }

    /** Season folders for a show, or null when it has only one, so the episodes show flat. */
    fun folders(show: LibraryItem, eps: List<LibraryItem>): List<LibraryItem>? {
        val byKey = sorted(eps).groupBy { key(it) }
        if (byKey.size <= 1) return null
        return byKey.keys.sortedBy { order(it) }.map { k ->
            val list = byKey.getValue(k)
            val first = list.first()
            LibraryItem(
                id = id(show.id, k),
                kind = Kind.SEASON,
                title = title(k),
                episodeTitle = show.title,
                season = k,
                episode = 0,
                summary = "",
                imageUrl = show.imageUrl ?: first.imageUrl ?: first.thumbnailUrl,
                thumbnailUrl = null,
                durationSec = 0.0,
                playbackTimeSec = 0.0,
                watched = false,
                favorited = false,
                labels = emptyList(),
                tags = emptyList(),
                genres = emptyList(),
                categories = emptyList(),
                path = "",
                releaseYear = 0,
                releaseDate = "",
                contentRating = "",
                createdAt = 0L,
                updatedAt = 0L,
                lastWatchedAt = 0L,
                count = list.size,
                collectionType = "",
                parentId = show.id,
                childIds = list.map { it.id },
                serverWatchedIds = list.filter { it.watched }.map { it.id },
            )
        }
    }
}
