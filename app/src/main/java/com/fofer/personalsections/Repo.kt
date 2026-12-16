package com.fofer.personalsections

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Two ways to load:
 *  CACHED_ONLY  reads the copy saved on the TV from the last visit (fails if none).
 *  NETWORK      asks the server, saves the reply, and reuses replies under a minute old
 *               so one refresh pass fetches each list once.
 */
enum class Mode { CACHED_ONLY, NETWORK }

class NotCachedException : IOException("Not cached yet")

/** A video_group row that points at an online playlist (videos-online://...), which isn't supported yet. */
class OnlinePlaylistException : IOException("Online playlist, not supported yet")

class SectionMissingException : IOException("The sections you picked aren't on this server any more, or have no movies, shows or videos. Choose others in Settings.")

object Repo {
    private const val FRESH_MS = 60_000L
    /** One lock per address, so rows that need the same list share one fetch, while
     *  different lists load at the same time. */
    private val locks = HashMap<String, Mutex>()
    private fun lockFor(key: String): Mutex = synchronized(locks) { locks.getOrPut(key) { Mutex() } }
    private val memory = HashMap<String, Pair<Long, String>>()
    private val parsed = HashMap<String, Pair<String, Any>>()

    /** Every title each row matched on its last load, for the Just added row. */
    private val lastMatches = HashMap<String, List<LibraryItem>>()

    /** Titles added to the section in the last [days] days (as noticed by this app), newest first. */
    fun justAdded(c: Context, days: Int = JustAdded.DAYS): List<LibraryItem> {
        val since = System.currentTimeMillis() - days * 86_400_000L
        val hidden = Hidden.filter(c)
        val all = synchronized(lastMatches) { lastMatches.values.flatten() }
        return all.distinctBy { Hidden.key(it) }
            .filter { FirstSeen.noticed(c, it) && FirstSeen.get(c, it) >= since && !hidden(it) }
            .sortedByDescending { FirstSeen.get(c, it) }
            .take(SeeAll.HOME_MAX)
    }

    fun clear(c: Context) {
        synchronized(memory) { memory.clear(); parsed.clear() }
        cacheDir(c).listFiles()?.forEach { it.delete() }
    }

    /**
     * Marks everything fetched so far as old, so the next load asks the server again. Called
     * each time the app comes to the front, so new titles show without pressing Refresh.
     * The saved copies stay, so the screen still fills at once.
     */
    fun stale() {
        synchronized(memory) { for (k in memory.keys.toList()) memory[k] = 0L to memory[k]!!.second }
    }

    private fun cacheDir(c: Context) = File(c.cacheDir, "channels").also { it.mkdirs() }

    private fun hash(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    /** Raw reply text for a GET path on the given server. */
    suspend fun text(c: Context, server: String, path: String, mode: Mode): String = withContext(Dispatchers.IO) {
        val key = "$server$path"
        val file = File(cacheDir(c), hash(key) + ".json")
        if (mode == Mode.CACHED_ONLY) {
            synchronized(memory) { memory[key]?.let { return@withContext it.second } }
            if (file.exists()) {
                // Kept in memory as stale (time 0), so every row shares one copy and one parse,
                // and the server pass still fetches a fresh one.
                val body = file.readText()
                synchronized(memory) { memory.getOrPut(key) { 0L to body } }.let { return@withContext it.second }
            }
            throw NotCachedException()
        }
        lockFor(key).withLock {
            synchronized(memory) {
                memory[key]?.let { if (System.currentTimeMillis() - it.first < FRESH_MS) return@withLock it.second }
            }
            val body = ChannelsApi(server).getText(path)
            synchronized(memory) { memory[key] = System.currentTimeMillis() to body }
            runCatching { file.writeText(body) }
            body
        }
    }

    private val parseLocks = HashMap<String, Any>()

    /**
     * Parses a reply once and shares the result. Rows that need the same list wait for the
     * one parse in progress instead of each parsing it again.
     */
    @Suppress("UNCHECKED_CAST")
    private fun <T : Any> parse(key: String, body: String, make: () -> T): T {
        val lock = synchronized(parseLocks) { parseLocks.getOrPut(key) { Any() } }
        synchronized(lock) {
            synchronized(memory) {
                parsed[key]?.let { if (it.first === body || it.first == body) return it.second as T }
            }
            val v = make()
            synchronized(memory) { parsed[key] = body to v }
            return v
        }
    }

    suspend fun sections(c: Context, server: String, mode: Mode): List<Section> {
        val body = text(c, server, ChannelsApi.SECTIONS, mode)
        return parse("s:$server", body) { ChannelsApi.parseSections(body) }
    }

    /**
     * The chosen sections, in the order the server lists them. A chosen section that's
     * gone from the server, or has no video rows, is skipped; if none are left, that's an error.
     */
    suspend fun selectedSections(c: Context, mode: Mode): List<Section> {
        val ids = Prefs.sectionIds(c).toSet()
        val found = sections(c, Prefs.server(c), mode).filter { it.id in ids && RowSupport.hasContent(it) }
        if (found.isEmpty()) throw SectionMissingException()
        return found
    }

    private suspend fun items(c: Context, path: String, kind: Kind?, mode: Mode): List<LibraryItem> {
        val server = Prefs.server(c)
        val body = text(c, server, path, mode)
        return parse("i:$server$path:$kind", body) { ChannelsApi.parseItems(body, kind, server) }
    }

    /**
     * Items for one row, or null when this app can't show that kind of row
     * (channel collections, buttons, anything new).
     */
    suspend fun rowItems(c: Context, row: SectionRow, mode: Mode, full: Boolean = false, showHidden: Boolean = false): RowQuery.Result? =
        // Parsing and filtering big lists stays off the main thread, so scrolling stays smooth.
        withContext(Dispatchers.Default) { rowItemsNow(c, row, mode, full, showHidden) }

    private suspend fun rowItemsNow(c: Context, row: SectionRow, mode: Mode, full: Boolean, showHidden: Boolean): RowQuery.Result? {
        if (!RowSupport.supported(row)) return null
        val t = row.contentType
        val all: List<LibraryItem> = when (t) {
            "movies", "shows", "episodes" ->
                items(c, ChannelsApi.listPath(t)!!, ChannelsApi.kindFor(t), mode)
            "videos" -> {
                val videos = items(c, ChannelsApi.listPath(t)!!, Kind.VIDEO, mode)
                if (RowQuery.usesField(row.query, "labels") && videos.none { it.labels.isNotEmpty() }) {
                    withFileLabels(c, videos, mode)
                } else videos
            }
            "video_groups" -> {
                val groups = items(c, ChannelsApi.listPath(t)!!, Kind.GROUP, mode)
                val out = if (RowQuery.usesListFields(row.query)) withServerGroupLabels(c, groups, mode) else groups
                if (mode == Mode.NETWORK) {
                    log("video_groups row='${row.title}' query='${row.query}' groups=${groups.size}")
                    for (g in out) log("  group id=${g.id} name='${g.title}' labels=${g.labels}")
                }
                out
            }
            "video_group" -> {
                val id = row.parentId.ifBlank { RowQuery.value(row.query, "GroupID") }
                if (id.isBlank()) return null
                groupVideos(c, row, id, mode)
            }
            "show_collections", "movie_collections" -> {
                if (row.parentId.isNotBlank()) {
                    items(c, "/api/v1/collections/${ChannelsApi.enc(row.parentId)}/content", null, mode)
                } else {
                    val want = if (t == "show_collections") "shows" else "movies"
                    items(c, "/api/v1/collections", Kind.COLLECTION, mode)
                        .filter { it.collectionType.isBlank() || it.collectionType == want }
                }
            }
            else -> return null
        }
        val hidden: (LibraryItem) -> Boolean = if (showHidden) { _ -> false } else Hidden.filter(c)
        val watched: (LibraryItem) -> Boolean = { Progress.watched(c, it) }
        val lastWatched: (LibraryItem) -> Long = { Progress.lastWatched(c, it) }
        // Note what's in the row now, from the server, so a title just added comes first.
        val matches = RowQuery.run(all, row, true, watched, lastWatched).items
        if (mode == Mode.NETWORK) FirstSeen.note(c, row, matches)
        synchronized(lastMatches) { lastMatches[row.contentType + "|" + row.parentId + "|" + row.query] = matches }
        return RowQuery.run(all, row, full, watched, lastWatched, hidden, { FirstSeen.get(c, it) })
    }

    /**
     * /api/v1/video_groups sends no labels. A group takes labels from two places: its entry in
     * /dvr/groups (by ID, with or without the "videos-" prefix, or by name), and the labels on
     * the videos inside it in /api/v1/videos. Both lists are fetched once per refresh and shared
     * by every row. Either one failing leaves the group with what the other gave.
     */
    private suspend fun withServerGroupLabels(c: Context, groups: List<LibraryItem>, mode: Mode): List<LibraryItem> {
        val server = Prefs.server(c)
        val info = try {
            val body = text(c, server, ChannelsApi.GROUPS, mode)
            parse("g:$server", body) { ChannelsApi.parseGroupLabels(body) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        val fromVideos = try {
            val path = ChannelsApi.listPath("videos")!!
            val body = text(c, server, path, mode)
            parse("vg:$server", body) { ChannelsApi.videoLabelsByGroup(body) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyMap()
        }
        if (mode == Mode.NETWORK) {
            log("dvr/groups entries=${info?.byId?.size ?: -1} sample ids=${info?.byId?.keys?.take(5)} " +
                "groups with labels from videos=${fromVideos.keys}")
        }
        return groups.map { g -> ChannelsApi.withGroupLabels(g, info, fromVideos) }
    }

    private fun log(msg: String) = android.util.Log.i("PersonalSections", msg)

    /**
     * Videos in one group. Tries the shared /api/v1/videos list first (already fetched for
     * other rows), matching video_group_id with or without the "videos-" prefix, then the
     * group's own endpoint. Logs what it tried, for checking with logcat.
     */
    private suspend fun groupVideos(c: Context, row: SectionRow, id: String, mode: Mode): List<LibraryItem> {
        val key = ChannelsApi.groupKey(id)
        val note = "video_group row='${row.title}' parentId='${row.parentId}' query='${row.query}' id='$id'"
        if (ChannelsApi.isOnlineGroup(id)) {
            // [Inference] Online YouTube playlists aren't in /api/v1/video_groups or /api/v1/videos.
            if (mode == Mode.NETWORK) log("$note -> online playlist, not supported yet (no request made)")
            throw OnlinePlaylistException()
        }
        val shared = try {
            val path = ChannelsApi.listPath("videos")!!
            val server = Prefs.server(c)
            val body = text(c, server, path, mode)
            parse("vbg:$server", body) { ChannelsApi.videosByGroup(body, server) }[key].orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: NotCachedException) {
            emptyList()
        } catch (e: Exception) {
            if (mode == Mode.NETWORK) log("$note /api/v1/videos failed: ${e.message}")
            emptyList()
        }
        if (shared.isNotEmpty()) {
            if (mode == Mode.NETWORK) log("$note -> ${shared.size} from /api/v1/videos")
            return shared
        }
        val path = "/api/v1/video_groups/${ChannelsApi.enc(id)}/videos"
        return try {
            val list = items(c, path, Kind.VIDEO, mode)
            if (mode == Mode.NETWORK) log("$note -> ${list.size} from $path")
            list
        } catch (e: CancellationException) {
            throw e
        } catch (e: NotCachedException) {
            throw e
        } catch (e: Exception) {
            if (mode == Mode.NETWORK) log("$note $path failed: ${e.message}")
            throw e
        }
    }

    /** Most files read one by one for labels in one refresh. */
    private const val FILE_LABEL_LIMIT = 300

    /**
     * Fallback for a "videos" row filtered by labels when /api/v1/videos sent no labels at all:
     * reads each video's /dvr/files/{id} (GET only, cached like every other read).
     * [Unverified] that endpoint's shape; see ChannelsApi.parseFileLabels.
     */
    private suspend fun withFileLabels(c: Context, videos: List<LibraryItem>, mode: Mode): List<LibraryItem> {
        val server = Prefs.server(c)
        return videos.mapIndexed { i, v ->
            if (i >= FILE_LABEL_LIMIT || v.id.isBlank()) return@mapIndexed v
            val path = "/dvr/files/${ChannelsApi.enc(v.id)}"
            val labels = try {
                val body = text(c, server, path, mode)
                parse("f:$server$path", body) { ChannelsApi.parseFileLabels(body) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            if (labels.isEmpty()) v else v.copy(labels = labels)
        }
    }

    /** What a show, video group or collection holds. */
    suspend fun children(c: Context, container: LibraryItem, mode: Mode): List<LibraryItem> =
        withContext(Dispatchers.Default) { childrenNow(c, container, mode) }

    private suspend fun childrenNow(c: Context, container: LibraryItem, mode: Mode): List<LibraryItem> {
        val path = ChannelsApi.childrenPath(container) ?: return emptyList()
        val list = items(c, path, ChannelsApi.childKind(container), mode)
        return when (container.kind) {
            Kind.SHOW -> Seasons.sorted(list)
            Kind.SEASON -> Seasons.sorted(list).filter { Seasons.key(it) == container.season }
            else -> list
        }
    }
}

object JustAdded {
    const val TITLE = "Just Added"
    /** How long a title stays on the Just added row after it's added to the section. */
    const val DAYS = 14
}
