package com.fofer.personalsections

import java.util.Locale

/**
 * Applies a Personal Section row's Smart Rules ("Query") and sort on the app side,
 * because the server ignores ?labels= on /api/v1 lists.
 *
 * Understood fields: labels, tags, genres, categories (list contains any value),
 * watched, favorited (true/false), import (true = file lives under an Imports folder).
 * "!=" negates. Lists look like labels=[A,B C]. Other fields (visibility and so on)
 * are ignored, so the row still shows with the rules this app understands.
 */
object RowQuery {
    private data class Term(val field: String, val negate: Boolean, val values: List<String>)

    private val LIST_FIELDS = setOf("labels", "tags", "genres", "categories")

    private fun tokens(q: String): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var depth = 0
        for (ch in q) {
            when {
                ch == '[' -> { depth++; cur.append(ch) }
                ch == ']' -> { depth = (depth - 1).coerceAtLeast(0); cur.append(ch) }
                ch.isWhitespace() && depth == 0 -> {
                    if (cur.isNotEmpty()) out += cur.toString()
                    cur.setLength(0)
                }
                else -> cur.append(ch)
            }
        }
        if (cur.isNotEmpty()) out += cur.toString()
        return out
    }

    /** True when the row's rules filter on labels, tags, genres or categories. */
    fun usesListFields(q: String): Boolean = parse(q).any { it.field in LIST_FIELDS }

    /** True when the row's rules name this field. */
    fun usesField(q: String, field: String): Boolean = parse(q).any { it.field == field.lowercase(Locale.US) }

    /** First value of a field in a query, e.g. GroupID=videos-abc -> "videos-abc". */
    fun value(q: String, field: String): String =
        parse(q).firstOrNull { it.field == field.lowercase(Locale.US) && !it.negate }?.values?.firstOrNull() ?: ""

    private fun parse(q: String): List<Term> = tokens(q).mapNotNull { tok ->
        val neg = tok.contains("!=")
        val idx = if (neg) tok.indexOf("!=") else tok.indexOf('=')
        if (idx <= 0) return@mapNotNull null
        val field = tok.substring(0, idx).trim().lowercase(Locale.US)
        var value = tok.substring(idx + if (neg) 2 else 1).trim()
        val values = if (value.startsWith("[") && value.endsWith("]")) {
            value = value.substring(1, value.length - 1)
            value.split(',').map { it.trim().trim('"') }.filter { it.isNotEmpty() }
        } else if (field in LIST_FIELDS && value.contains(',')) {
            value.split(',').map { it.trim().trim('"') }.filter { it.isNotEmpty() }
        } else {
            listOf(value.trim('"'))
        }
        Term(field, neg, values)
    }

    private fun listFor(item: LibraryItem, field: String): List<String> = when (field) {
        "labels" -> item.labels
        "tags" -> item.tags
        "genres" -> item.genres
        else -> item.categories
    }

    private fun matches(item: LibraryItem, t: Term, watched: (LibraryItem) -> Boolean): Boolean {
        val hit = when (t.field) {
            in LIST_FIELDS -> {
                val have = listFor(item, t.field)
                t.values.any { v -> have.any { it.equals(v, ignoreCase = true) } }
            }
            "watched" -> watched(item) == t.values.firstOrNull().toBoolean()
            "favorited" -> item.favorited == t.values.firstOrNull().toBoolean()
            // [Inference] Imported media sits under the server's Imports folder.
            "import" -> item.path.contains("/Imports/", ignoreCase = true) == t.values.firstOrNull().toBoolean()
            else -> return true
        }
        return if (t.negate) !hit else hit
    }

    fun sortTitle(s: String): String {
        val l = s.lowercase(Locale.US)
        for (p in listOf("the ", "a ", "an ")) if (l.startsWith(p)) return l.removePrefix(p)
        return l
    }

    /** Rows with no limit and no filter the app understands show this many, newest first. */
    const val DEFAULT_LIMIT = 20

    data class Result(
        val items: List<LibraryItem>,
        /** How many titles the server sent before the row's rules. */
        val total: Int,
        /** How many titles match the row's rules, before its limit. */
        val matched: Int = items.size,
    )

    /** The row's items after its rules, sort and limit. */
    fun apply(all: List<LibraryItem>, row: SectionRow): List<LibraryItem> = run(all, row).items

    /** [full]: every match, with no limit (for the See all page). */
    /**
     * [watched] and [lastWatched] come from Progress, so "watched" rules and "Recently watched"
     * order follow the Resume progress setting. The defaults use the server's own values.
     */
    fun run(
        all: List<LibraryItem>,
        row: SectionRow,
        full: Boolean = false,
        watched: (LibraryItem) -> Boolean = { it.watched },
        lastWatched: (LibraryItem) -> Long = { it.lastWatchedAt },
        hidden: (LibraryItem) -> Boolean = { false },
        added: (LibraryItem) -> Long = { it.createdAt },
    ): Result {
        val terms = parse(row.query)
        // Titles hidden on this TV are left out before the row's limit, so the row stays full.
        var items = all.filter { item -> !hidden(item) && terms.all { matches(item, it, watched) } }

        // [Inference] "forward" = newest first for dates, A to Z for titles.
        items = when (row.sortType) {
            "alpha" -> items.sortedBy { sortTitle(it.title) }
            // A row with no sort of its own shows what was added to the section most recently first.
            "date_added", "" -> items.sortedByDescending(added)
            "date_updated" -> items.sortedByDescending { it.updatedAt }
            "date_released" -> items.sortedByDescending { it.releaseDate.ifBlank { it.releaseYear.toString() } }
            "date_watched" -> items.sortedByDescending { lastWatched(it) }
            else -> items
        }
        if (row.sortOrder.isNotBlank() && row.sortOrder != "forward") items = items.reversed()
        val understood = terms.any { it.field in LIST_FIELDS || it.field in setOf("watched", "favorited", "import") }
        val limit = if (row.limit > 0) row.limit else if (!understood) DEFAULT_LIMIT else 0
        val matched = items.size
        if (limit > 0 && !full) items = items.take(limit)
        return Result(items, all.size, matched)
    }
}
