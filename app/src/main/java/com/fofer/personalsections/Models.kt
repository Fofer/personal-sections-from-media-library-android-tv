package com.fofer.personalsections

import java.io.Serializable

/**
 * MOVIE, EPISODE and VIDEO play. SHOW, GROUP (video group), COLLECTION and SEASON
 * open a grid of what they contain. SEASON is made by the app (see Seasons.kt).
 */
enum class Kind { MOVIE, SHOW, EPISODE, VIDEO, GROUP, COLLECTION, SEASON }

val Kind.playable: Boolean get() = this == Kind.MOVIE || this == Kind.EPISODE || this == Kind.VIDEO

/** One item from the Channels DVR /api/v1 library. */
data class LibraryItem(
    val id: String,
    val kind: Kind,
    /** Movie title, show or group name, or collection name. For episodes and videos, the show or group. */
    val title: String,
    /** Episode title, or a video's own title. */
    val episodeTitle: String,
    val season: Int,
    val episode: Int,
    val summary: String,
    val imageUrl: String?,
    val thumbnailUrl: String?,
    val durationSec: Double,
    val playbackTimeSec: Double,
    val watched: Boolean,
    val favorited: Boolean,
    val labels: List<String>,
    val tags: List<String>,
    val genres: List<String>,
    val categories: List<String>,
    val path: String,
    val releaseYear: Int,
    val releaseDate: String,
    val contentRating: String,
    val createdAt: Long,
    val updatedAt: Long,
    val lastWatchedAt: Long,
    /** Episodes in a show, videos in a group, titles in a collection. */
    val count: Int,
    /** "movies" or "shows" for a collection. */
    val collectionType: String,
    /** An episode's original air date as the server sent it (see ChannelsApi.AIR_DATE_FIELDS). */
    val airDate: String = "",
    /** For a SEASON: the show's id. For a VIDEO: its group (ChannelsApi.groupKey). */
    val parentId: String = "",
    /** For a SEASON: its episodes' ids, and which of them the server marks watched. */
    val childIds: List<String> = emptyList(),
    val serverWatchedIds: List<String> = emptyList(),
    /** Actors, when the server lists them. */
    val cast: List<String> = emptyList(),
    /** For an EPISODE: its show's id, used to find the next episode. */
    val showId: String = "",
) : Serializable

/** One row of a Personal Section, as returned by GET /dvr/custom_sections. */
data class SectionRow(
    val title: String,
    val contentType: String,
    val sortType: String,
    val sortOrder: String,
    val query: String,
    val limit: Int,
    val parentId: String,
    /** The row's "show more" switch on the server, when it sends one. */
    val showMore: Boolean = false,
) : Serializable

/** Last card of a long home row: opens the whole row as a grid with sort and filter. */
data class SeeAllCard(
    val row: SectionRow,
    /** The row's name as home shows it (with the section's name when there's more than one). */
    val name: String,
    /** How many titles the See all page lists. */
    val count: Int,
)

data class Section(
    val id: String,
    val title: String,
    val icon: String,
    val rows: List<SectionRow>,
)

enum class Action { REFRESH, SETTINGS, RETRY, RECHECK, OPEN_TAILSCALE, SEARCH, NONE, HIDE, KEEP }

/** A non-media card: refresh, settings, or a message. */
data class ActionCard(val action: Action, val title: String, val detail: String)

@Suppress("DEPRECATION")
fun android.content.Intent.libraryItem(key: String): LibraryItem? =
    getSerializableExtra(key) as? LibraryItem

@Suppress("DEPRECATION")
fun android.os.Bundle.libraryItem(key: String): LibraryItem? =
    getSerializable(key) as? LibraryItem
