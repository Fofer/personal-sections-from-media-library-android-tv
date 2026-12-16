package com.fofer.personalsections

import android.content.Context
import android.content.res.Configuration
import java.io.File
import java.io.ObjectInputStream
import java.io.ObjectOutputStream

/**
 * The titles behind the Continue Watching row. Whatever is played on this TV is kept here
 * (the title itself, so an episode deep inside a show can be shown without loading the show).
 * In "Shared with Channels" mode, titles already on screen that the server says are part
 * watched are added too. One list per Resume progress mode.
 */
object ContinueWatching {
    const val TITLE = "Continue Watching"
    const val MAX_SHOWN = 15
    private const val MAX_KEPT = 40

    private fun file(c: Context) = File(c.filesDir, if (Progress.shared(c)) "continue_shared.bin" else "continue_device.bin")

    @Synchronized
    fun stored(c: Context): List<LibraryItem> = try {
        val f = file(c)
        if (!f.exists()) emptyList() else ObjectInputStream(f.inputStream().buffered()).use { s ->
            @Suppress("UNCHECKED_CAST")
            (s.readObject() as? ArrayList<LibraryItem>) ?: emptyList()
        }
    } catch (e: Exception) {
        // A list saved by an older build may not read back; start a new one.
        emptyList()
    }

    @Synchronized
    fun record(c: Context, item: LibraryItem, watched: Boolean) {
        val list = ArrayList(stored(c).filter { it.id != item.id })
        if (!watched) list.add(0, item)
        try {
            ObjectOutputStream(file(c).outputStream().buffered()).use { it.writeObject(ArrayList(list.take(MAX_KEPT))) }
        } catch (e: Exception) {
            android.util.Log.w("PersonalSections", "couldn't save Continue Watching", e)
        }
    }

    /**
     * What the row shows, most recently watched first. [onScreen] is every title already on
     * home; in shared mode those the server has as part watched join the list.
     */
    fun items(c: Context, onScreen: List<LibraryItem>): List<LibraryItem> {
        val hidden = Hidden.filter(c)
        val gone = dismissals(c)
        // "Keep out of Continue Watching", and titles set to Repeat, never show on this row.
        val out: (LibraryItem) -> Boolean = { NoContinue.excluded(c, it) }
        return pick(
            stored(c).filter { !hidden(it) && !out(it) },
            if (Progress.shared(c)) onScreen.filter { it.kind.playable && !out(it) } else emptyList(),
            { Progress.canResume(c, it) },
            { Progress.lastWatched(c, it) },
            { gone.getLong(key(it), 0L) },
        )
    }

    private fun key(item: LibraryItem) = item.kind.name + ":" + item.id

    private fun dismissals(c: Context) =
        c.getSharedPreferences(if (Progress.shared(c)) "cw_removed_shared" else "cw_removed_device", Context.MODE_PRIVATE)

    /**
     * "Remove from Continue Watching": takes the title off this row only, on this TV. Its
     * resume spot stays, and nothing changes on the server. Playing it again later brings it
     * back, because it's then watched more recently than it was removed.
     */
    @Synchronized
    fun remove(c: Context, item: LibraryItem) {
        dismissals(c).edit().putLong(key(item), System.currentTimeMillis()).apply()
        val list = ArrayList(stored(c).filter { it.id != item.id })
        try {
            ObjectOutputStream(file(c).outputStream().buffered()).use { it.writeObject(list) }
        } catch (e: Exception) {
            android.util.Log.w("PersonalSections", "couldn't save Continue Watching", e)
        }
        Changes.fire()
    }

    /**
     * True when this title would show on the row now: part watched, not kept out, not hidden,
     * and not removed since it was last played.
     */
    fun isOnRow(c: Context, item: LibraryItem): Boolean {
        if (!item.kind.playable || !Progress.canResume(c, item) || NoContinue.excluded(c, item)) return false
        if (Hidden.filter(c)(item)) return false
        val removed = dismissals(c).getLong(key(item), 0L)
        return removed == 0L || Progress.lastWatched(c, item) > removed
    }

    /** Drops a title from the saved row without marking it removed (after a reset). */
    @Synchronized
    fun forget(c: Context, item: LibraryItem) {
        val all = stored(c)
        val list = ArrayList(all.filter { it.id != item.id })
        if (list.size == all.size) return
        try {
            ObjectOutputStream(file(c).outputStream().buffered()).use { it.writeObject(list) }
        } catch (e: Exception) {
            android.util.Log.w("PersonalSections", "couldn't save Continue Watching", e)
        }
    }

    /** The rule on its own, without Android, for tests. */
    fun pick(
        stored: List<LibraryItem>,
        extra: List<LibraryItem>,
        canResume: (LibraryItem) -> Boolean,
        lastWatched: (LibraryItem) -> Long,
        removedAt: (LibraryItem) -> Long = { 0L },
    ): List<LibraryItem> =
        (stored + extra).distinctBy { it.kind.name + ":" + it.id }
            .filter(canResume)
            .filter { removedAt(it) == 0L || lastWatched(it) > removedAt(it) }
            .sortedByDescending(lastWatched)
            .take(MAX_SHOWN)
}

/** Finds the episode after this one, in story order (oldest first), whatever order the show is browsed in. */
object NextUp {
    fun after(episodes: List<LibraryItem>, current: LibraryItem): LibraryItem? {
        val ordered = EpisodeOrder.episodes(episodes, newestFirst = false)
        val i = ordered.indexOfFirst { it.id == current.id }
        return if (i < 0) null else ordered.getOrNull(i + 1)
    }

    /** The show behind an episode, as a container to list its episodes. */
    fun showOf(ep: LibraryItem): LibraryItem? {
        if (ep.kind != Kind.EPISODE || ep.showId.isBlank()) return null
        return ep.copy(
            id = ep.showId, kind = Kind.SHOW, episodeTitle = "", season = 0, episode = 0,
            playbackTimeSec = 0.0, watched = false, childIds = emptyList(), showId = "",
        )
    }

    /** The saved list first, then the server. Null when there's no next episode or it can't be read. */
    suspend fun find(c: Context, ep: LibraryItem): LibraryItem? {
        val show = showOf(ep) ?: return null
        for (mode in listOf(Mode.CACHED_ONLY, Mode.NETWORK)) {
            try {
                val eps = Repo.children(c, show, mode)
                if (eps.any { it.id == ep.id }) return after(eps, ep)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        return null
    }
}

/** Applies the Text size setting to a screen: every activity wraps its context with this. */
object TextScale {
    fun wrap(base: Context): Context {
        val scale = Prefs.textScale(base)
        if (scale == 1.0f) return base
        val conf = Configuration(base.resources.configuration)
        conf.fontScale = conf.fontScale * scale
        return base.createConfigurationContext(conf)
    }
}
