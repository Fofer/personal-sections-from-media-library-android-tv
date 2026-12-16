package com.fofer.personalsections

/** Ticking and unticking sections in Settings: any number, but never none. */
object SectionPicks {
    data class Result(val picked: List<String>, val note: String?)

    const val KEEP_ONE = "Keep at least one section"

    /**
     * Toggles [id]. The result keeps the server's order ([order]). Unticking the only
     * picked section is refused.
     */
    fun toggle(picked: List<String>, id: String, order: List<String>): Result {
        val now = picked.toMutableSet()
        if (id in now) {
            if (now.size == 1) return Result(sortedBy(picked, order), KEEP_ONE)
            now.remove(id)
        } else {
            now.add(id)
        }
        return Result(sortedBy(now.toList(), order), null)
    }

    fun sortedBy(ids: List<String>, order: List<String>): List<String> {
        val pos = order.withIndex().associate { it.value to it.index }
        return ids.distinct().filter { it in pos }.sortedBy { pos[it] }
    }
}
