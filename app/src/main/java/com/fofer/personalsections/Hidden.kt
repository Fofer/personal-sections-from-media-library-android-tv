package com.fofer.personalsections

import android.content.Context
import java.io.File
import java.io.ObjectInputStream
import java.io.ObjectOutputStream

/**
 * Titles hidden on this TV. Nothing here is sent to the server.
 *
 * Two ways a title is hidden:
 * - by hand, with "Hide this title" (kept in hidden.bin, newest first), or
 * - by the "Hide watched titles" setting, for movies, episodes and videos that are watched
 *   (as the Resume progress mode sees it).
 * "Always show" marks a title to stay on screen even when it's watched and the setting is
 * on. On a show, season or video group the mark covers everything inside it. Unhiding a
 * title sets the same mark. Hiding it again clears the mark.
 */
object Hidden {
    private const val FILE = "hidden.bin"
    private const val KEEP = "hidden_keep"

    @Volatile private var hand: List<LibraryItem>? = null
    @Volatile private var keep: Set<String>? = null
    /** Goes up on every change, so home knows to redraw. */
    @Volatile var version = 0
        private set

    fun key(item: LibraryItem) = item.kind.name + ":" + (if (item.kind == Kind.GROUP) ChannelsApi.groupKey(item.id) else item.id)

    /**
     * What a title sits in, as keys: hiding a show hides its episodes (and its season
     * folders), hiding a season hides that season's episodes, hiding a group hides its videos.
     */
    fun parentKeys(item: LibraryItem): List<String> = when {
        item.kind == Kind.EPISODE && item.showId.isNotBlank() ->
            listOf("SHOW:" + item.showId, "SEASON:" + Seasons.id(item.showId, Seasons.key(item)))
        item.kind == Kind.SEASON && item.parentId.isNotBlank() -> listOf("SHOW:" + item.parentId)
        item.kind == Kind.VIDEO && item.parentId.isNotBlank() -> listOf("GROUP:" + item.parentId)
        else -> emptyList()
    }

    /** True when the show, season or group a title sits in is in [handKeys]. */
    fun inHidden(item: LibraryItem, handKeys: Set<String>): Boolean = parentKeys(item).any { it in handKeys }

    fun changed() {
        version++
        Changes.fire()
    }

    /** The rule on its own, without Android, for tests. */
    fun rule(key: String, parentKeys: List<String>, handKeys: Set<String>, keepKeys: Set<String>, hideWatched: Boolean, playable: Boolean, watched: Boolean): Boolean =
        key in handKeys || parentKeys.any { it in handKeys } ||
            (hideWatched && playable && watched && key !in keepKeys && parentKeys.none { it in keepKeys })

    /** A filter for many titles at once (reads the lists once). */
    fun filter(c: Context): (LibraryItem) -> Boolean {
        val handKeys = handList(c).mapTo(HashSet()) { key(it) }
        val keepKeys = keepSet(c)
        val hideWatched = Prefs.hideWatched(c)
        return { item ->
            rule(key(item), parentKeys(item), handKeys, keepKeys, hideWatched, item.kind.playable, hideWatched && item.kind.playable && Progress.watched(c, item))
        }
    }

    /** Titles hidden by hand, most recently hidden first. */
    @Synchronized
    fun handList(c: Context): List<LibraryItem> {
        hand?.let { return it }
        val list: List<LibraryItem> = try {
            val f = File(c.filesDir, FILE)
            if (!f.exists()) emptyList() else ObjectInputStream(f.inputStream().buffered()).use { s ->
                @Suppress("UNCHECKED_CAST")
                (s.readObject() as? ArrayList<LibraryItem>) ?: emptyList()
            }
        } catch (e: Exception) {
            emptyList()
        }
        hand = list
        return list
    }

    @Synchronized
    private fun keepSet(c: Context): Set<String> {
        keep?.let { return it }
        val s = prefs(c).getStringSet(KEEP, emptySet())!!.toSet()
        keep = s
        return s
    }

    private fun prefs(c: Context) = c.getSharedPreferences("hidden", Context.MODE_PRIVATE)

    @Synchronized
    fun hide(c: Context, item: LibraryItem) {
        val k = key(item)
        saveHand(c, listOf(item) + handList(c).filter { key(it) != k })
        saveKeep(c, keepSet(c) - k)
        changed()
    }

    /** True when the title is marked Always show. */
    fun isKept(c: Context, item: LibraryItem): Boolean = key(item) in keepSet(c)

    /** Always show on or off: a kept title isn't hidden by "Hide watched titles". */
    @Synchronized
    fun setKept(c: Context, item: LibraryItem, on: Boolean) {
        val k = key(item)
        saveKeep(c, if (on) keepSet(c) + k else keepSet(c) - k)
        changed()
    }

    /** Shows the title again, even if it's watched and "Hide watched titles" is on. */
    @Synchronized
    fun unhide(c: Context, item: LibraryItem) {
        val k = key(item)
        saveHand(c, handList(c).filter { key(it) != k })
        saveKeep(c, keepSet(c) + k)
        changed()
    }

    private fun saveHand(c: Context, list: List<LibraryItem>) {
        hand = list
        try {
            ObjectOutputStream(File(c.filesDir, FILE).outputStream().buffered()).use { it.writeObject(ArrayList(list)) }
        } catch (e: Exception) {
            android.util.Log.w("PersonalSections", "couldn't save hidden titles", e)
        }
    }

    private fun saveKeep(c: Context, s: Set<String>) {
        keep = s
        prefs(c).edit().putStringSet(KEEP, HashSet(s)).apply()
    }
}

/**
 * Tells the screens on view that something changed without leaving them (a title hidden or
 * taken off Continue Watching from the press-and-hold menu), so they redraw in place.
 */
object Changes {
    private val listeners = LinkedHashSet<() -> Unit>()
    private val main by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }

    fun add(l: () -> Unit) { synchronized(listeners) { listeners += l } }
    fun remove(l: () -> Unit) { synchronized(listeners) { listeners -= l } }

    fun fire() {
        main.post { synchronized(listeners) { listeners.toList() }.forEach { it() } }
    }
}
