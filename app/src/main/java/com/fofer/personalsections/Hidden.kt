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
 * Unhiding a title takes it off the hand list and marks it "keep showing", so it stays on
 * screen even when it's watched and the setting is on. Hiding it again clears that mark.
 */
object Hidden {
    private const val FILE = "hidden.bin"
    private const val KEEP = "hidden_keep"

    @Volatile private var hand: List<LibraryItem>? = null
    @Volatile private var keep: Set<String>? = null
    /** Goes up on every change, so home knows to redraw. */
    @Volatile var version = 0
        private set

    fun key(item: LibraryItem) = item.kind.name + ":" + item.id

    fun changed() { version++ }

    /** The rule on its own, without Android, for tests. */
    fun rule(key: String, handKeys: Set<String>, keepKeys: Set<String>, hideWatched: Boolean, playable: Boolean, watched: Boolean): Boolean =
        key in handKeys || (hideWatched && playable && watched && key !in keepKeys)

    fun isHidden(c: Context, item: LibraryItem): Boolean {
        val k = key(item)
        val handKeys = handList(c).mapTo(HashSet()) { key(it) }
        val hideWatched = Prefs.hideWatched(c)
        return rule(k, handKeys, keepSet(c), hideWatched, item.kind.playable, hideWatched && Progress.watched(c, item))
    }

    /** A filter for many titles at once (reads the lists once). */
    fun filter(c: Context): (LibraryItem) -> Boolean {
        val handKeys = handList(c).mapTo(HashSet()) { key(it) }
        val keepKeys = keepSet(c)
        val hideWatched = Prefs.hideWatched(c)
        return { item ->
            rule(key(item), handKeys, keepKeys, hideWatched, item.kind.playable, hideWatched && item.kind.playable && Progress.watched(c, item))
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
