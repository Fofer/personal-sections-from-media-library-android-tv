package com.fofer.personalsections

import android.content.Context
import java.io.File
import java.io.ObjectInputStream
import java.io.ObjectOutputStream

/**
 * Titles marked as favorites on this TV, newest first. A favorite has a gold star in its
 * card's top right corner and shows on home's Favorites row (which Settings can turn off).
 * Nothing changes on the server.
 */
object Favorites {
    const val TITLE = "Favorites"
    private const val FILE = "favorites.bin"
    private var cache: List<LibraryItem>? = null

    /** Goes up on every change, so screens know to redraw. */
    @Volatile
    var version = 0
        private set

    @Synchronized
    fun list(c: Context): List<LibraryItem> {
        cache?.let { return it }
        val list: List<LibraryItem> = try {
            val f = File(c.filesDir, FILE)
            if (!f.exists()) emptyList() else ObjectInputStream(f.inputStream().buffered()).use { s ->
                @Suppress("UNCHECKED_CAST")
                (s.readObject() as? ArrayList<LibraryItem>) ?: emptyList()
            }
        } catch (e: Exception) {
            emptyList()
        }
        cache = list
        return list
    }

    fun isFavorite(c: Context, item: LibraryItem): Boolean {
        val k = Hidden.key(item)
        return list(c).any { Hidden.key(it) == k }
    }

    /** Adds or removes the title; returns whether it's a favorite now. */
    @Synchronized
    fun toggle(c: Context, item: LibraryItem): Boolean {
        val k = Hidden.key(item)
        val now = list(c)
        val on = now.none { Hidden.key(it) == k }
        val next = if (on) listOf(item) + now else now.filter { Hidden.key(it) != k }
        try {
            ObjectOutputStream(File(c.filesDir, FILE).outputStream().buffered()).use { it.writeObject(ArrayList(next)) }
        } catch (_: Exception) {
        }
        cache = next
        version++
        Changes.fire()
        return on
    }

    fun label(on: Boolean): String = if (on) "Remove from Favorites" else "Add to Favorites"
}
