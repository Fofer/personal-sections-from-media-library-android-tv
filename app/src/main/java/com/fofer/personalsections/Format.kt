package com.fofer.personalsections

import android.content.Context
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

object Format {
    fun duration(sec: Double): String {
        val m = (sec / 60.0).roundToInt().coerceAtLeast(1)
        return if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m"
    }

    /** "Show name · S2 E3 · Episode title", for the Up next box. */
    fun episodeLabel(item: LibraryItem): String {
        val num = when {
            item.season > 0 && item.episode > 0 -> "S${item.season} E${item.episode}"
            item.episode > 0 -> "E${item.episode}"
            else -> ""
        }
        return listOf(item.title, num, item.episodeTitle).filter { it.isNotBlank() }.joinToString(" · ")
    }

    fun clock(sec: Double): String {
        val t = sec.toLong().coerceAtLeast(0L)
        val h = t / 3600
        val m = (t % 3600) / 60
        val s = t % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%d:%02d", m, s)
    }

    /** The time of day as Settings > Clock says: 12 or 24 hour, with or without AM/PM. */
    fun timeOfDay(c: Context, ms: Long = System.currentTimeMillis()): String {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = ms }
        val h = cal.get(java.util.Calendar.HOUR_OF_DAY)
        val m = cal.get(java.util.Calendar.MINUTE)
        if (Prefs.clock24(c)) return String.format(Locale.US, "%d:%02d", h, m)
        val h12 = if (h % 12 == 0) 12 else h % 12
        val ampm = if (Prefs.clockAmPm(c)) (if (h < 12) " AM" else " PM") else ""
        return String.format(Locale.US, "%d:%02d", h12, m) + ampm
    }

    fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density).roundToInt()

    private fun plural(n: Int, one: String, many: String) = if (n == 1) "1 $one" else "$n $many"

    /** A title's own name: "Show · S2 E3 · Title" for an episode, the video's own title for a video. */
    fun displayName(item: LibraryItem): String = when (item.kind) {
        Kind.EPISODE -> episodeLabel(item)
        Kind.VIDEO -> item.episodeTitle.ifBlank { item.title }
        // A season folder carries its show's name in episodeTitle.
        Kind.SEASON -> if (item.episodeTitle.isBlank()) item.title else "${item.episodeTitle} · ${item.title}"
        else -> item.title
    }

    /** The words on the Hide button or menu line for this kind of title. */
    fun hideLabel(item: LibraryItem): String = when (item.kind) {
        Kind.SHOW -> "Hide this show and its episodes"
        Kind.SEASON -> "Hide this season and its episodes"
        Kind.GROUP -> "Hide this video group and its videos"
        Kind.COLLECTION -> "Hide this collection"
        else -> "Hide this title"
    }

    /**
     * How much of a part-watched title has been played, 0 to 1, for the green bar along the
     * bottom of its card; null when there's no bar (not started, watched, or no length). It uses
     * the same position and "can resume" rule as the "x min left" line.
     */
    fun playedFraction(c: android.content.Context, item: LibraryItem): Float? =
        if (!item.kind.playable || !Progress.canResume(c, item)) null
        else barFraction(Progress.position(c, item), item.durationSec)

    /** The bar's share on its own, without Android, for tests. */
    fun barFraction(positionSec: Double, durationSec: Double): Float? =
        if (durationSec <= 0 || positionSec <= 0) null
        else (positionSec / durationSec).toFloat().coerceIn(0.02f, 1f)

    /** The words for Reset watch progress, saying how much it covers; null where it isn't offered. */
    fun resetLabel(item: LibraryItem): String? = when (item.kind) {
        Kind.SHOW -> "Reset watch progress for all episodes"
        Kind.SEASON -> "Reset watch progress for this season's episodes"
        Kind.GROUP -> "Reset watch progress for all videos"
        Kind.COLLECTION -> null
        else -> "Reset watch progress"
    }

    /** The words for turning Always show on or off. */
    fun keepLabel(kept: Boolean): String = if (kept) "Stop always showing" else "Always show, even when watched"

    /** Main line on a card. */
    /** [inSeason]: the card is inside a season's screen, whose title already names the season. */
    fun cardTitle(item: LibraryItem, inSeason: Boolean = false): String = when (item.kind) {
        Kind.EPISODE -> {
            val num = if (inSeason && item.season > 0 && item.episode > 0) "E${item.episode}" else seasonEpisode(item)
            listOf(num, item.episodeTitle).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { item.title }
        }
        Kind.VIDEO -> item.episodeTitle.ifBlank { item.title }
        else -> item.title
    }

    /** Second line on a stream link card: the label, and the air date for an episode. */
    fun linkDetail(item: LibraryItem): String =
        listOf(Playback.STRMLINK_LABEL, if (item.kind == Kind.EPISODE) airDate(item) else "")
            .filter { it.isNotBlank() }.joinToString(" · ")

    /** Second line on a card. */
    fun cardDetail(c: Context, item: LibraryItem): String {
        when (item.kind) {
            Kind.SHOW -> return plural(item.count, "episode", "episodes")
            Kind.GROUP -> return plural(item.count, "video", "videos")
            Kind.COLLECTION -> return plural(item.count, "title", "titles")
            Kind.SEASON -> {
                val n = item.childIds.size
                val seen = item.childIds.count { Progress.watched(c, it, it in item.serverWatchedIds) }
                val eps = plural(n, "episode", "episodes")
                return when {
                    seen == 0 -> eps
                    seen == n -> "$eps · all watched"
                    else -> "$eps · $seen watched"
                }
            }
            else -> {}
        }
        if (Playback.isStrmLink(item)) return linkDetail(item)
        if (item.kind == Kind.EPISODE) {
            val date = airDate(item)
            val pos = Progress.position(c, item)
            val state = when {
                Progress.watched(c, item) -> "Watched ✓"
                Progress.canResume(c, item) && item.durationSec > pos -> "${duration(item.durationSec - pos)} left"
                item.durationSec > 0 -> duration(item.durationSec)
                else -> ""
            }
            return listOf(date, state).filter { it.isNotBlank() }.joinToString(" · ")
        }
        val pos = Progress.position(c, item)
        return when {
            Progress.watched(c, item) -> "Watched ✓"
            Progress.canResume(c, item) && item.durationSec > pos -> "${duration(item.durationSec - pos)} left"
            item.kind == Kind.EPISODE || item.kind == Kind.VIDEO ->
                if (item.durationSec > 0) duration(item.durationSec) else ""
            else -> {
                val year = item.releaseYear.takeIf { it > 0 && !item.title.contains(it.toString()) }?.toString()
                val len = item.durationSec.takeIf { it > 0 }?.let { duration(it) }
                listOfNotNull(year, len).joinToString(" · ")
            }
        }
    }

    /** "S6 E3", "Special 2", "E4", or "" when the server gave no numbers. */
    fun seasonEpisode(item: LibraryItem): String = when {
        item.season > 0 && item.episode > 0 -> "S${item.season} E${item.episode}"
        item.season > 0 -> "S${item.season}"
        item.season == 0 && item.episode > 0 -> "Special ${item.episode}"
        item.episode > 0 -> "E${item.episode}"
        else -> ""
    }

    /** "Sep 24, 2009" from an episode's air date, or "" if it can't be read. */
    fun airDate(item: LibraryItem): String {
        val d = parseDate(item.airDate) ?: return ""
        return d.format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault()))
    }

    /** "Dec 2, 2026 (2 weeks ago)" for an epoch time in seconds or milliseconds, or "" for none. */
    fun dateAgo(raw: Long, now: Long = System.currentTimeMillis()): String {
        if (raw <= 0L) return ""
        val ms = if (raw > 100_000_000_000L) raw else raw * 1000
        val zone = java.time.ZoneId.systemDefault()
        val day = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
        if (day.year !in 1990..2100) return ""
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val days = java.time.temporal.ChronoUnit.DAYS.between(day, today)
        val ago = when {
            days < 0 -> ""
            days == 0L -> "today"
            days == 1L -> "yesterday"
            days < 14 -> "$days days ago"
            days < 60 -> "${days / 7} weeks ago"
            days < 365 -> (days / 30).let { if (it == 1L) "1 month ago" else "$it months ago" }
            else -> (days / 365).let { if (it == 1L) "1 year ago" else "$it years ago" }
        }
        val date = day.format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault()))
        return if (ago.isEmpty()) date else "$date ($ago)"
    }

    /** Reads "2009-09-24", "2009-09-24T20:00:00Z", or epoch seconds or milliseconds. */
    fun parseDate(raw: String): LocalDate? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        if (s.all { it.isDigit() }) {
            // Short numbers (a bare year, an episode count) aren't timestamps.
            if (s.length < 9) return null
            val n = s.toLongOrNull() ?: return null
            val ms = if (n > 100_000_000_000L) n else n * 1000
            return Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().takeIf { it.year in 1900..2100 }
        }
        if (s.length < 10) return null
        return try {
            LocalDate.parse(s.substring(0, 10)).takeIf { it.year in 1900..2100 }
        } catch (e: Exception) {
            null
        }
    }

    /** Emoji for a Personal Section's icon name. */
    fun sectionIcon(icon: String): String {
        val i = icon.lowercase()
        return when {
            "book" in i || "library" in i -> "📚"
            "film" in i || "movie" in i || "popcorn" in i || "clapper" in i -> "🎬"
            "tv" in i || "television" in i -> "📺"
            "star" in i -> "⭐"
            "heart" in i -> "❤️"
            "music" in i || "note" in i -> "🎵"
            "sport" in i || "trophy" in i || "ball" in i -> "🏆"
            "kid" in i || "child" in i || "teddy" in i -> "🧸"
            "theater" in i || "theatre" in i || "mask" in i -> "🎭"
            "news" in i || "paper" in i -> "📰"
            else -> "📁"
        }
    }
}
