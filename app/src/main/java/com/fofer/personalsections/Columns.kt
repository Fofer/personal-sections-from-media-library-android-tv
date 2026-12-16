package com.fofer.personalsections

/** How many cards fit across the screen, with room for the side margins and gaps. */
object Columns {
    fun fit(screenPx: Int, cardPx: Int, marginsPx: Int, gapPx: Int, max: Int): Int {
        if (cardPx <= 0) return 1
        val avail = screenPx - marginsPx
        return ((avail + gapPx) / (cardPx + gapPx)).coerceIn(1, max)
    }
}
