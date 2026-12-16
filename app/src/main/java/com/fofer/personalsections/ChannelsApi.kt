package com.fofer.personalsections

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Client for the Channels DVR HTTP API. Everything here is a GET. The app's only writes
 * are in ServerProgress (Shared with Channels mode, where a title was stopped and whether it
 * was finished).
 */
class ChannelsApi(private val base: String) {

    fun getText(path: String): String {
        @Suppress("DEPRECATION")
        val conn = URL(base + path).openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 15_000
        conn.readTimeout = 60_000
        conn.setRequestProperty("Accept", "application/json")
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("The server answered $code for $path")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val SECTIONS = "/dvr/custom_sections"
        const val GROUPS = "/dvr/groups"

        fun listPath(contentType: String): String? = when (contentType) {
            "movies" -> "/api/v1/movies"
            "shows" -> "/api/v1/shows"
            "episodes" -> "/api/v1/episodes"
            "video_groups" -> "/api/v1/video_groups"
            "videos" -> "/api/v1/videos"
            "show_collections", "movie_collections", "collections" -> "/api/v1/collections"
            else -> null
        }

        fun kindFor(contentType: String): Kind? = when (contentType) {
            "movies" -> Kind.MOVIE
            "shows" -> Kind.SHOW
            "episodes" -> Kind.EPISODE
            "video_groups" -> Kind.GROUP
            "videos" -> Kind.VIDEO
            "show_collections", "movie_collections", "collections" -> Kind.COLLECTION
            else -> null
        }

        fun enc(id: String): String = URLEncoder.encode(id, "UTF-8").replace("+", "%20")

        /** Path of what a container holds, or null if it holds nothing playable. */
        fun childrenPath(item: LibraryItem): String? = when (item.kind) {
            Kind.SHOW -> "/api/v1/shows/${enc(item.id)}/episodes"
            Kind.SEASON -> "/api/v1/shows/${enc(item.parentId)}/episodes"
            Kind.GROUP -> "/api/v1/video_groups/${enc(item.id)}/videos"
            Kind.COLLECTION -> "/api/v1/collections/${enc(item.id)}/content"
            else -> null
        }

        fun childKind(item: LibraryItem): Kind? = when (item.kind) {
            Kind.SHOW, Kind.SEASON -> Kind.EPISODE
            Kind.GROUP -> Kind.VIDEO
            Kind.COLLECTION -> null // decided per item
            else -> null
        }

        /** Labels per server group, by ID and, for names that appear once, by name. */
        class GroupLabels(val byId: Map<String, List<String>>, val byName: Map<String, List<String>>)

        /** An online playlist group, like videos-online://3/youtube/playlist/PL... */
        fun isOnlineGroup(id: String): Boolean = id.trim().startsWith("videos-online://", ignoreCase = true)

        /** A video group ID without its "videos-" prefix, so either form matches. */
        fun groupKey(id: String): String = id.trim().removePrefix("videos-")

        /** Labels on the videos inside each group, keyed by groupKey(video_group_id). */
        fun videoLabelsByGroup(raw: String): Map<String, List<String>> {
            val arr = JSONArray(raw.trim())
            val out = HashMap<String, MutableList<String>>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val g = o.str("video_group_id")
                if (g.isBlank()) continue
                val labels = labelsOf(o)
                if (labels.isNotEmpty()) out.getOrPut(groupKey(g)) { ArrayList() } += labels
            }
            return out.mapValues { e -> e.value.distinctBy { it.lowercase() } }
        }

        /** Every video in /api/v1/videos, grouped by groupKey(video_group_id). */
        fun videosByGroup(raw: String, base: String): Map<String, List<LibraryItem>> {
            val arr = JSONArray(raw.trim())
            val out = HashMap<String, MutableList<LibraryItem>>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val g = o.str("video_group_id")
                if (g.isBlank()) continue
                out.getOrPut(groupKey(g)) { ArrayList() } += parseItem(o, Kind.VIDEO, base)
            }
            return out
        }

        /** A group with the labels from /dvr/groups and from the videos inside it added. */
        fun withGroupLabels(g: LibraryItem, info: GroupLabels?, fromVideos: Map<String, List<String>>): LibraryItem {
            val key = groupKey(g.id)
            val server = info?.let { it.byId[g.id] ?: it.byId[key] ?: it.byName[g.title.trim().lowercase()] }.orEmpty()
            val extra = server + fromVideos[key].orEmpty()
            if (extra.isEmpty()) return g
            return g.copy(labels = (g.labels + extra).distinctBy { it.lowercase() })
        }

        /** Reads /dvr/groups, which may be a list or an object keyed by ID. */
        fun parseGroupLabels(raw: String): GroupLabels {
            val text = raw.trim()
            val objs = ArrayList<JSONObject>()
            if (text.startsWith("[")) {
                val a = JSONArray(text)
                for (i in 0 until a.length()) a.optJSONObject(i)?.let { objs += it }
            } else if (text.startsWith("{")) {
                val o = JSONObject(text)
                for (k in o.keys()) o.optJSONObject(k)?.let { objs += it }
            }
            val byId = HashMap<String, List<String>>()
            val names = HashMap<String, MutableList<List<String>>>()
            for (o in objs) {
                val id = o.optString("ID").ifEmpty { o.optString("id") }
                val labels = labelsOf(o)
                if (id.isNotEmpty()) {
                    byId[id] = labels
                    // [Inference] /dvr/groups may give the ID with or without the "videos-" prefix.
                    byId.putIfAbsent(groupKey(id), labels)
                }
                val name = (o.optString("Name").ifEmpty { o.optString("Title") }).trim().lowercase()
                if (name.isNotEmpty()) names.getOrPut(name) { ArrayList() } += labels
            }
            val byName = names.filterValues { it.size == 1 }.mapValues { it.value[0] }
            return GroupLabels(byId, byName)
        }

        /**
         * Labels on an item. [Unverified] /api/v1/videos leaves the key out on videos with no
         * labels, so a missing key means none. Accepts a JSON list or a comma-separated string,
         * under "labels" or "Labels".
         */
        fun labelsOf(o: JSONObject): List<String> {
            for (k in listOf("labels", "Labels")) {
                if (!o.has(k) || o.isNull(k)) continue
                val a = o.optJSONArray(k)
                val list = if (a != null) {
                    (0 until a.length()).filterNot { a.isNull(it) }.map { a.optString(it) }
                } else {
                    o.optString(k).split(',')
                }
                val out = list.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
                if (out.isNotEmpty()) return out
            }
            return emptyList()
        }

        /**
         * [Unverified] Labels from /dvr/files/{id}. The shape isn't confirmed, so this looks at the
         * top level and at an "Airing" object inside it. Used only when /api/v1/videos sends no
         * labels on any video.
         */
        fun parseFileLabels(raw: String): List<String> {
            val text = raw.trim()
            if (!text.startsWith("{")) return emptyList()
            val o = JSONObject(text)
            return labelsOf(o).ifEmpty { o.optJSONObject("Airing")?.let { labelsOf(it) } ?: emptyList() }
        }

        /**
         * [Unverified] Field names that may hold an episode's original air date, tried in order.
         * If the server uses another name, add it here. A value that isn't a date is ignored.
         */
        val AIR_DATE_FIELDS = listOf(
            "original_air_date", "originally_aired_at", "original_date", "air_date", "aired_at", "release_date",
        )

        fun parseSections(raw: String): List<Section> {
            val text = raw.trim()
            val arr: JSONArray = when {
                text.startsWith("[") -> JSONArray(text)
                text.startsWith("{") -> {
                    val o = JSONObject(text)
                    o.optJSONArray("sections") ?: JSONArray().also { a ->
                        val keys = o.keys()
                        while (keys.hasNext()) o.optJSONObject(keys.next())?.let { a.put(it) }
                    }
                }
                else -> throw IOException("Unexpected reply from $SECTIONS")
            }
            val out = ArrayList<Section>()
            for (i in 0 until arr.length()) {
                val s = arr.optJSONObject(i) ?: continue
                val rowsArr = s.optJSONArray("Rows") ?: JSONArray()
                val rows = ArrayList<SectionRow>()
                for (j in 0 until rowsArr.length()) {
                    val r = rowsArr.optJSONObject(j) ?: continue
                    rows += SectionRow(
                        title = r.str("Title"),
                        contentType = r.str("ContentType"),
                        sortType = r.str("SortType"),
                        sortOrder = r.str("SortOrder"),
                        query = r.str("Query").trim().let { if (it == "null" || it == "None") "" else it },
                        limit = r.int("Limit"),
                        parentId = r.str("ParentID"),
                        // [Unverified] field name; a row without it just follows the 15-title rule.
                        showMore = r.bool("ShowMoreButton"),
                    )
                }
                out += Section(id = s.str("ID").trim(), title = s.str("Title"), icon = s.str("Icon"), rows = rows)
            }
            return out
        }

        /** kind = null means work it out per item (collection contents). */
        fun parseItems(raw: String, kind: Kind?, base: String): List<LibraryItem> {
            val arr = JSONArray(raw.trim())
            val out = ArrayList<LibraryItem>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out += parseItem(o, kind ?: guessKind(o), base)
            }
            return out
        }

        private fun guessKind(o: JSONObject): Kind = when {
            o.has("episode_title") || o.has("show_id") -> Kind.EPISODE
            o.has("video_group_id") -> Kind.VIDEO
            o.has("episode_count") || (o.has("name") && !o.has("title")) -> Kind.SHOW
            else -> Kind.MOVIE
        }

        private val SERVER_PATH = Regex("^https?://[^/]+(/(?:dvr|api)/.*)$")

        /**
         * Relative paths, and server paths that name another host (the server's own
         * LAN address or localhost), are pointed at the address this app uses.
         */
        fun resolve(url: String, base: String): String? {
            if (url.isBlank()) return null
            if (url.startsWith("/")) return base + url
            val m = SERVER_PATH.find(url) ?: return url
            return base + m.groupValues[1]
        }

        private fun parseItem(o: JSONObject, kind: Kind, base: String): LibraryItem {
            val name = o.str("name")
            val title = o.str("title")
            return LibraryItem(
                id = o.str("id"),
                kind = kind,
                title = when (kind) {
                    Kind.SHOW, Kind.GROUP, Kind.COLLECTION -> name.ifBlank { title }
                    else -> title.ifBlank { name }
                },
                episodeTitle = if (kind == Kind.VIDEO) o.str("video_title") else o.str("episode_title"),
                // Episodes with no season number get -1, so they can go in an "Other" folder.
                season = if (kind == Kind.EPISODE && o.isNull("season_number")) -1 else o.int("season_number"),
                episode = o.int("episode_number"),
                summary = o.str("summary").ifBlank { o.str("full_summary") },
                imageUrl = resolve(o.str("image_url"), base),
                thumbnailUrl = resolve(o.str("thumbnail_url"), base),
                durationSec = o.dbl("duration"),
                playbackTimeSec = o.dbl("playback_time"),
                watched = o.bool("watched"),
                favorited = o.bool("favorited"),
                labels = labelsOf(o),
                tags = o.strs("tags"),
                genres = o.strs("genres"),
                categories = o.strs("categories"),
                path = o.str("path"),
                releaseYear = o.int("release_year"),
                releaseDate = o.str("release_date").ifBlank { o.str("original_air_date") },
                contentRating = o.str("content_rating"),
                createdAt = o.lng("created_at"),
                updatedAt = o.lng("updated_at"),
                lastWatchedAt = o.lng("last_watched_at"),
                count = maxOf(o.int("episode_count"), o.int("video_count"), o.int("content_count")),
                collectionType = o.str("collection_type"),
                // [Unverified] field name for actors; an empty list when the server sends none.
                cast = o.strs("cast"),
                showId = if (kind == Kind.EPISODE) o.str("show_id") else "",
                // A video's group, so hiding the group hides its videos too.
                parentId = if (kind == Kind.VIDEO) groupKey(o.str("video_group_id")) else "",
                airDate = if (kind == Kind.EPISODE) AIR_DATE_FIELDS.map { o.str(it) }.firstOrNull { it.isNotBlank() }.orEmpty() else "",
            )
        }
    }
}

private fun JSONObject.str(k: String): String = if (isNull(k)) "" else optString(k, "")
private fun JSONObject.int(k: String): Int = if (isNull(k)) 0 else optInt(k, 0)
private fun JSONObject.lng(k: String): Long = if (isNull(k)) 0L else optLong(k, 0L)
private fun JSONObject.bool(k: String): Boolean = !isNull(k) && optBoolean(k, false)
private fun JSONObject.dbl(k: String): Double {
    if (isNull(k)) return 0.0
    val d = optDouble(k, 0.0)
    return if (d.isNaN()) 0.0 else d
}
private fun JSONObject.strs(k: String): List<String> {
    val a = optJSONArray(k) ?: return emptyList()
    val out = ArrayList<String>(a.length())
    for (i in 0 until a.length()) if (!a.isNull(i)) out += a.optString(i)
    return out
}
