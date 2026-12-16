package com.fofer.personalsections

/**
 * This app shows video only: movies, shows, episodes, videos and collections of them.
 * Button rows (that open other apps or links), live TV channel rows and any other kind of
 * row are left out.
 */
object RowSupport {
    private val LISTS = setOf("movies", "shows", "episodes", "videos", "video_groups", "show_collections", "movie_collections")

    fun supported(row: SectionRow): Boolean = when (row.contentType) {
        in LISTS -> true
        "video_group" -> row.parentId.isNotBlank() || RowQuery.value(row.query, "GroupID").isNotBlank()
        else -> false
    }

    fun contentRows(s: Section): List<SectionRow> = s.rows.filter { supported(it) }

    /** A section with no video rows at all isn't offered. */
    fun hasContent(s: Section): Boolean = s.rows.any { supported(it) }

    /** Short note for a section that has rows this app leaves out, or null when it has none. */
    fun note(s: Section): String? {
        val left = s.rows.filterNot { supported(it) }
        if (left.isEmpty()) return null
        val buttons = left.count { isButton(it) }
        val channels = left.count { !isButton(it) && isChannels(it) }
        val other = left.size - buttons - channels
        val parts = buildList {
            if (buttons > 0) add(if (buttons == 1) "1 button row" else "$buttons button rows")
            if (channels > 0) add(if (channels == 1) "1 live TV channel row" else "$channels live TV channel rows")
            if (other > 0) add(if (other == 1) "1 other row" else "$other other rows")
        }
        return parts.joinToString(", ") + " not shown"
    }

    private fun isButton(r: SectionRow) = r.contentType.contains("button", ignoreCase = true)

    /** channel_collection rows list live TV channels, which this app doesn't play. */
    private fun isChannels(r: SectionRow) = r.contentType.contains("channel", ignoreCase = true)
}
