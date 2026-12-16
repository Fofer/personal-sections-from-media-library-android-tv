package com.fofer.personalsections

import android.content.Context

object Prefs {
    const val DEFAULT_PORT = 8089

    private fun sp(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)

    const val MULTI_TITLE = "Selected Personal Sections"

    /** Empty until setup has run. */
    fun server(c: Context): String = (sp(c).getString("server", "") ?: "").trim().trimEnd('/')

    /**
     * The chosen sections, in the order saved. Older builds kept one section under
     * "section"; that one is read as a list of one.
     */
    fun sectionIds(c: Context): List<String> {
        val p = sp(c)
        val raw = p.getString("sections", null) ?: p.getString("section", "") ?: ""
        return parseIds(raw)
    }

    /** Title for home before the server answers. */
    fun sectionTitle(c: Context): String = sp(c).getString("section_title", "") ?: ""

    /** "27, 28,27" -> [27, 28]. Blanks and repeats dropped. Any number of sections. */
    fun parseIds(raw: String): List<String> =
        raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /** One section: its own name. More than one: "Selected Personal Sections". */
    fun titleFor(titles: List<String>): String = when {
        titles.size == 1 -> titles[0]
        titles.size > 1 -> MULTI_TITLE
        else -> ""
    }

    /** Card size: 0 = Small (half the base size), 1 = Medium (Small x 1.35), 2 = Large (Medium x 1.35). */
    fun cardSize(c: Context): Int = sp(c).getInt("card_size", 0).coerceIn(0, 2)
    fun setCardSize(c: Context, size: Int) { sp(c).edit().putInt("card_size", size.coerceIn(0, 2)).apply() }
    fun cardScale(c: Context): Float = when (cardSize(c)) { 2 -> 0.5f * 1.35f * 1.35f; 1 -> 0.5f * 1.35f; else -> 0.5f }
    val CARD_SIZE_NAMES = listOf("Small", "Medium", "Large")

    /** Episode order when a show hasn't been flipped on its own: false = oldest first. */
    fun newestFirstDefault(c: Context): Boolean = sp(c).getBoolean("episodes_newest", false)
    fun setNewestFirstDefault(c: Context, v: Boolean) { sp(c).edit().putBoolean("episodes_newest", v).apply() }

    /** A show's own order once it's been flipped on screen; otherwise the Settings default. */
    fun newestFirst(c: Context, showId: String): Boolean {
        val p = sp(c)
        val k = "order_$showId"
        return if (showId.isNotBlank() && p.contains(k)) p.getBoolean(k, false) else newestFirstDefault(c)
    }
    fun setNewestFirst(c: Context, showId: String, v: Boolean) {
        if (showId.isNotBlank()) sp(c).edit().putBoolean("order_$showId", v).apply()
    }

    /**
     * Resume progress: "shared" reads the server's resume points and watched marks (other
     * Channels apps' progress shows here); "device" keeps this TV's own, and ignores the server's.
     */
    const val RESUME_SHARED = "shared"
    const val RESUME_DEVICE = "device"
    fun resumeMode(c: Context): String =
        if (sp(c).getString("resume_mode", RESUME_SHARED) == RESUME_DEVICE) RESUME_DEVICE else RESUME_SHARED
    fun setResumeMode(c: Context, v: String) { sp(c).edit().putString("resume_mode", v).apply() }

    /** Captions on whenever a video starts. Off unless ticked. */
    fun captionsOn(c: Context): Boolean = sp(c).getBoolean("captions_on", false)
    fun setCaptionsOn(c: Context, v: Boolean) { sp(c).edit().putBoolean("captions_on", v).apply() }

    /**
     * Caption size: 0 = Small (default), 1 = Medium, 2 = Large. Each is a share of the video's
     * height: Medium is the player's usual size, Large is what earlier builds always used.
     */
    fun captionSize(c: Context): Int = sp(c).getInt("caption_size", 0).coerceIn(0, 2)
    fun setCaptionSize(c: Context, v: Int) { sp(c).edit().putInt("caption_size", v.coerceIn(0, 2)).apply() }
    val CAPTION_SCALES = listOf(0.8f, 1.0f, 1.25f)
    val CAPTION_SIZE_NAMES = listOf("Small", "Medium", "Large")
    /** The player's usual caption height, as a share of the video's height (Media3's default). */
    const val DEFAULT_CAPTION_FRACTION = 0.0533f
    fun captionFraction(c: Context): Float = DEFAULT_CAPTION_FRACTION * CAPTION_SCALES[captionSize(c)]

    /** Play the next episode after a countdown. On unless unticked. */
    fun autoNext(c: Context): Boolean = sp(c).getBoolean("auto_next", true)
    fun setAutoNext(c: Context, v: Boolean) { sp(c).edit().putBoolean("auto_next", v).apply() }

    /** Hide watched titles from home, See all and Search (on this TV only). */
    /** Title page: show "Added to <section> ..." under the picture. */
    fun showDateInSection(c: Context): Boolean = sp(c).getBoolean("show_date_in_section", true)
    fun setShowDateInSection(c: Context, v: Boolean) { sp(c).edit().putBoolean("show_date_in_section", v).apply() }

    /** Title page: show "Added to Channels ..." (the library date) under the picture. */
    fun showDateAdded(c: Context): Boolean = sp(c).getBoolean("show_date_added", true)
    fun setShowDateAdded(c: Context, v: Boolean) { sp(c).edit().putBoolean("show_date_added", v).apply() }

    /** Title page: show "Last watched ..." under the picture. */
    fun showLastWatched(c: Context): Boolean = sp(c).getBoolean("show_last_watched", true)
    fun setShowLastWatched(c: Context, v: Boolean) { sp(c).edit().putBoolean("show_last_watched", v).apply() }

    fun hideWatched(c: Context): Boolean = sp(c).getBoolean("hide_watched", false)
    fun setHideWatched(c: Context, v: Boolean) {
        sp(c).edit().putBoolean("hide_watched", v).apply()
        Hidden.changed()
    }

    /** Text size: 0 = Small, 1 = Medium (default), 2 = Large. Scales every screen's text. */
    fun textSize(c: Context): Int = sp(c).getInt("text_size", 1).coerceIn(0, 2)
    fun setTextSize(c: Context, v: Int) { sp(c).edit().putInt("text_size", v.coerceIn(0, 2)).apply() }
    fun textScale(c: Context): Float = TEXT_SCALES[textSize(c)]
    val TEXT_SCALES = listOf(0.85f, 1.0f, 1.18f)
    val TEXT_SIZE_NAMES = listOf("Small", "Medium", "Large")

    /** "Turn Tailscale on while using this app": off unless ticked in Settings. */
    fun autoTailscale(c: Context): Boolean = sp(c).getBoolean("auto_tailscale", false)
    fun setAutoTailscale(c: Context, v: Boolean) { sp(c).edit().putBoolean("auto_tailscale", v).apply() }

    /** True only while Tailscale is on because this app turned it on, so the app turns it off again on leaving. */
    fun tailscaleByApp(c: Context): Boolean = sp(c).getBoolean("tailscale_by_app", false)
    fun setTailscaleByApp(c: Context, v: Boolean) { sp(c).edit().putBoolean("tailscale_by_app", v).apply() }

    /** See all page: the sort and filter last picked for a row ([key] from SeeAll.prefKey). */
    fun seeAllSort(c: Context, key: String): String = sp(c).getString("sa_sort_$key", "") ?: ""
    fun seeAllFilter(c: Context, key: String): String = sp(c).getString("sa_filter_$key", "") ?: ""
    fun setSeeAll(c: Context, key: String, sort: String, filter: String) {
        sp(c).edit().putString("sa_sort_$key", sort).putString("sa_filter_$key", filter).apply()
    }

    fun isSetUp(c: Context) = server(c).isNotEmpty() && sectionIds(c).isNotEmpty()

    fun save(c: Context, server: String, sectionIds: List<String>, title: String = "") {
        sp(c).edit()
            .putString("server", normalizeServer(server))
            .putString("sections", parseIds(sectionIds.joinToString(",")).joinToString(","))
            .remove("section")
            .putString("section_title", title)
            .apply()
    }

    /** Changes whenever the server, the chosen sections or the Resume progress setting change, so home reloads. */
    fun key(c: Context): String = server(c) + "#" + sectionIds(c).joinToString(",") + "#" + resumeMode(c) +
        "#" + showContinueRow(c) + "#" + showJustAddedRow(c) + "#" + justAddedDays(c) + "#" + showFavoritesRow(c)

    /** How many days a title stays on the Just Added row. */
    val JUST_ADDED_DAYS = listOf(3, 7, 14, 30)
    fun justAddedDays(c: Context): Int = sp(c).getInt("just_added_days", 14).takeIf { it in JUST_ADDED_DAYS } ?: 14
    fun setJustAddedDays(c: Context, v: Int) { sp(c).edit().putInt("just_added_days", v).apply() }

    /** Cards: a title too long for its card scrolls while the card is highlighted. */
    /** The time in the corner of every screen (off at first). */
    fun showClock(c: Context): Boolean = sp(c).getBoolean("show_clock", false)
    fun setShowClock(c: Context, v: Boolean) { sp(c).edit().putBoolean("show_clock", v).apply() }
    /** 24-hour time for the clock and "Ends at"; 12-hour otherwise. */
    fun clock24(c: Context): Boolean = sp(c).getBoolean("clock_24", false)
    fun setClock24(c: Context, v: Boolean) { sp(c).edit().putBoolean("clock_24", v).apply() }
    /** AM/PM after 12-hour times. */
    fun clockAmPm(c: Context): Boolean = sp(c).getBoolean("clock_am_pm", true)
    fun setClockAmPm(c: Context, v: Boolean) { sp(c).edit().putBoolean("clock_am_pm", v).apply() }
    /** "Ends at 8:00 PM" beside the gear while something plays. */
    fun showEndsAt(c: Context): Boolean = sp(c).getBoolean("show_ends_at", true)
    fun setShowEndsAt(c: Context, v: Boolean) { sp(c).edit().putBoolean("show_ends_at", v).apply() }

    fun scrollTitles(c: Context): Boolean = sp(c).getBoolean("scroll_titles", false)
    fun setScrollTitles(c: Context, v: Boolean) { sp(c).edit().putBoolean("scroll_titles", v).apply() }

    /** Home: the Continue Watching row. */
    fun showContinueRow(c: Context): Boolean = sp(c).getBoolean("show_continue_row", true)
    fun setShowContinueRow(c: Context, v: Boolean) { sp(c).edit().putBoolean("show_continue_row", v).apply() }

    /** Home: the Just Added row. */
    fun showJustAddedRow(c: Context): Boolean = sp(c).getBoolean("show_just_added_row", true)
    fun setShowJustAddedRow(c: Context, v: Boolean) { sp(c).edit().putBoolean("show_just_added_row", v).apply() }
    fun showFavoritesRow(c: Context): Boolean = sp(c).getBoolean("show_favorites_row", true)
    fun setShowFavoritesRow(c: Context, v: Boolean) { sp(c).edit().putBoolean("show_favorites_row", v).apply() }

    /**
     * "100.1.2.3" -> "http://100.1.2.3:8089". Keeps a scheme, port or path that was typed.
     * An https address with no port is left alone (port 443).
     */
    fun normalizeServer(input: String): String {
        var s = input.trim().trimEnd('/')
        if (s.isEmpty()) return ""
        if (!s.contains("://")) s = "http://$s"
        val scheme = s.substringBefore("://")
        val rest = s.substringAfter("://")
        val host = rest.substringBefore('/')
        val path = rest.removePrefix(host)
        val hostPort = if (host.contains(':') || host.isEmpty() || scheme == "https") host else "$host:$DEFAULT_PORT"
        return "$scheme://$hostPort$path".trimEnd('/')
    }
}

/**
 * Resume points and watched marks.
 *
 * "This TV only" (Prefs.RESUME_DEVICE): only what was watched on this TV counts. The server's
 * playback_time, watched and last_watched_at are ignored, so someone else's viewing on the
 * same server never shows here. Kept in their own store, apart from the shared mode's.
 *
 * "Shared with Channels" (Prefs.RESUME_SHARED): the server's values count, and so does what
 * was watched on this TV. When both have a value, the newer one wins. What's watched here is
 * also sent back to the server (ServerProgress), so other Channels apps pick up from the
 * same spot. "This TV only" never sends anything.
 */
object Progress {
    fun shared(c: Context) = Prefs.resumeMode(c) == Prefs.RESUME_SHARED

    private fun sp(c: Context) =
        c.getSharedPreferences(if (shared(c)) "progress" else "progress_device", Context.MODE_PRIVATE)

    /** Server times may be seconds or milliseconds; this makes them milliseconds. */
    fun serverMs(v: Long): Long = if (v in 1 until 100_000_000_000L) v * 1000 else v

    /** In shared mode, this TV's mark counts only when it's at least as new as the server's last watch. */
    private fun localCounts(c: Context, p: android.content.SharedPreferences, id: String, serverLast: Long): Boolean =
        !shared(c) || maxOf(p.getLong("t_$id", 0L), p.getLong("r_$id", 0L) + RESET_GRACE_MS) >= serverMs(serverLast)

    /**
     * After "Reset watch progress", the server may note our own reset call as a new watch a
     * moment later; that note shouldn't undo the reset, so a reset counts this much longer.
     */
    const val RESET_GRACE_MS = 2 * 60 * 1000L

    fun position(c: Context, item: LibraryItem): Double {
        val p = sp(c)
        val k = "pos_${item.id}"
        if (p.contains(k) && localCounts(c, p, item.id, item.lastWatchedAt)) return p.getLong(k, 0L).toDouble()
        return if (shared(c)) item.playbackTimeSec else 0.0
    }

    fun watched(c: Context, item: LibraryItem): Boolean {
        val p = sp(c)
        val k = "w_${item.id}"
        if (p.contains(k) && localCounts(c, p, item.id, item.lastWatchedAt)) return p.getBoolean(k, false)
        return shared(c) && item.watched
    }

    /** Watched mark by id alone, for counting a season's episodes. */
    fun watched(c: Context, id: String, serverWatched: Boolean): Boolean {
        val p = sp(c)
        return if (p.contains("w_$id")) p.getBoolean("w_$id", false) else shared(c) && serverWatched
    }

    /** When it was last watched, in epoch milliseconds (0 = never), for "Recently watched" order. */
    fun lastWatched(c: Context, item: LibraryItem): Long {
        val local = sp(c).getLong("t_${item.id}", 0L)
        return if (shared(c)) maxOf(local, serverMs(item.lastWatchedAt)) else local
    }

    fun save(c: Context, item: LibraryItem, positionSec: Long, watched: Boolean) {
        sp(c).edit()
            .putLong("pos_${item.id}", if (watched) 0L else positionSec)
            .putBoolean("w_${item.id}", watched)
            .putLong("t_${item.id}", System.currentTimeMillis())
            .apply()
        ContinueWatching.record(c, item, watched)
        ServerProgress.send(c, item, positionSec, watched)
        // With "Hide watched titles" on, a title just finished leaves home on the way back.
        if (watched && Prefs.hideWatched(c)) Hidden.changed()
    }

    /**
     * "Reset watch progress": back to the start and not watched, on this TV, for each title.
     * Its last-watched time stays, so "Recently watched" order doesn't change. In Shared
     * mode the server is told the spot is 0 (PUT playback_time/0). [Unverified] No call is
     * known that clears the server's own watched mark, so other Channels apps may still show
     * it as watched; this TV goes by its own reset.
     */
    fun reset(c: Context, items: List<LibraryItem>) {
        val now = System.currentTimeMillis()
        val e = sp(c).edit()
        for (item in items) {
            e.putLong("pos_${item.id}", 0L).putBoolean("w_${item.id}", false).putLong("r_${item.id}", now)
        }
        e.apply()
        for (item in items) {
            ContinueWatching.forget(c, item)
            ServerProgress.send(c, item, 0L, false)
        }
        Hidden.changed()
    }

    fun canResume(c: Context, item: LibraryItem): Boolean {
        val pos = position(c, item)
        return !watched(c, item) && pos >= 60 &&
            (item.durationSec <= 0 || pos < item.durationSec - 60)
    }
}

/**
 * The only writes this app makes to the server. In "Shared with Channels" mode, when a title
 * is stopped or finished on this TV, the server is told where it stopped
 * (PUT /dvr/files/{id}/playback_time/{seconds}) or that it was finished
 * (PUT /dvr/files/{id}/watch), so other Channels apps pick up from the same spot.
 * [Unverified] Neither call is in a published API document; both come from the Channels
 * community forum. It runs in the background, and if the server doesn't take it, nothing is
 * shown and this TV's own mark stays as it is. "This TV only" never sends anything.
 */
object ServerProgress {
    fun path(id: String, positionSec: Long, watched: Boolean): String {
        val f = "/dvr/files/" + ChannelsApi.enc(id)
        return if (watched) "$f/watch" else "$f/playback_time/${positionSec.coerceAtLeast(0L)}"
    }

    fun send(c: Context, item: LibraryItem, positionSec: Long, watched: Boolean) {
        if (!Progress.shared(c) || !item.kind.playable || item.id.isBlank()) return
        val server = Prefs.server(c)
        if (server.isBlank()) return
        val url = server + path(item.id, positionSec, watched)
        Thread {
            try {
                val code = put(url)
                if (code !in 200..299) android.util.Log.w("PersonalSections", "server didn't take progress: $code")
            } catch (e: Exception) {
                android.util.Log.w("PersonalSections", "couldn't send progress", e)
            }
        }.start()
    }

    private fun put(url: String): Int {
        @Suppress("DEPRECATION")
        val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        conn.requestMethod = "PUT"
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        conn.doOutput = true
        conn.setFixedLengthStreamingMode(0)
        try {
            conn.outputStream.close()
            return conn.responseCode
        } finally {
            conn.disconnect()
        }
    }
}

/**
 * Captions on or off for one title, chosen with the player's CC button. It wins over
 * "Captions always on" for that title. Episodes share their show's choice, and videos their
 * video group's, so turning captions off once covers the whole show. On this TV only.
 */
object CaptionChoice {
    private const val ON = "cc_choice_on"
    private const val OFF = "cc_choice_off"

    fun key(item: LibraryItem): String = when {
        item.kind == Kind.EPISODE && item.showId.isNotEmpty() -> "SHOW:" + item.showId
        item.kind == Kind.VIDEO && !item.parentId.isNullOrEmpty() -> "GROUP:" + item.parentId
        else -> Hidden.key(item)
    }

    /** True or false when a choice was made for this title (or its show), null when none was. */
    fun get(c: Context, item: LibraryItem): Boolean? {
        val sp = c.getSharedPreferences("captions", Context.MODE_PRIVATE)
        val k = key(item)
        return when {
            k in sp.getStringSet(ON, emptySet())!! -> true
            k in sp.getStringSet(OFF, emptySet())!! -> false
            else -> null
        }
    }

    /** Remembers a choice. One that matches "Captions always on" is dropped, so Settings rules again. */
    fun set(c: Context, item: LibraryItem, on: Boolean) {
        val sp = c.getSharedPreferences("captions", Context.MODE_PRIVATE)
        val k = key(item)
        val onSet = sp.getStringSet(ON, emptySet())!!.toMutableSet().apply { remove(k) }
        val offSet = sp.getStringSet(OFF, emptySet())!!.toMutableSet().apply { remove(k) }
        if (on != Prefs.captionsOn(c)) (if (on) onSet else offSet).add(k)
        sp.edit().putStringSet(ON, onSet).putStringSet(OFF, offSet).apply()
    }

    /** What the player starts with for this title. */
    fun startOn(c: Context, item: LibraryItem): Boolean = get(c, item) ?: Prefs.captionsOn(c)
}

/**
 * Repeat for one title, on this TV only: off, replay it once, twice or three times, or loop
 * it until someone stops it. Remembered per title, so a fireplace or aquarium video set to
 * loop keeps looping the next time it's played, until it's set back to Off.
 *
 * The number is how many extra times it plays after the first: "Replay twice" plays it
 * 3 times in all. FOREVER loops with no end.
 */
object Repeat {
    const val OFF = 0
    const val FOREVER = -1
    val CHOICES = listOf(OFF, 1, 2, 3, FOREVER)

    private fun sp(c: Context) = c.getSharedPreferences("repeat", Context.MODE_PRIVATE)

    fun get(c: Context, item: LibraryItem): Int =
        sp(c).getInt(Hidden.key(item), OFF).let { if (it in CHOICES) it else OFF }

    fun set(c: Context, item: LibraryItem, n: Int) {
        val e = sp(c).edit()
        if (n == OFF || n !in CHOICES) e.remove(Hidden.key(item)) else e.putInt(Hidden.key(item), n)
        e.apply()
    }

    /** Short name of a choice. */
    fun label(n: Int): String = when (n) {
        OFF -> "Off"
        1 -> "Replay once"
        2 -> "Replay twice"
        3 -> "Replay 3 times"
        else -> "Loop until stopped"
    }

    /** A choice in the list, with what it means in plays. */
    fun choiceLine(n: Int): String = when (n) {
        OFF -> "Off (plays once)"
        FOREVER -> "Loop until stopped (plays over and over)"
        else -> "${label(n)} (plays ${n + 1} times in all)"
    }

    /** The detail page's button. */
    fun buttonLabel(n: Int): String = "Repeat: " + label(n)

    /** The row in the player's settings, with how many replays are left. */
    fun playerRow(setting: Int, left: Int): String = when {
        setting == OFF && left == 0 -> "Repeat: Off"
        left == FOREVER -> "Repeat: Loop until stopped"
        left == 0 -> "Repeat: ${label(setting)} (last play now)"
        left == 1 -> "Repeat: ${label(setting)} (1 more play after this)"
        else -> "Repeat: ${label(setting)} ($left more plays after this)"
    }

    /** Replays left after one more replay starts. FOREVER stays FOREVER; 0 means stop at the end. */
    fun afterReplay(left: Int): Int = when {
        left == FOREVER -> FOREVER
        left > 0 -> left - 1
        else -> 0
    }

    /** True while the end of the video should start it again. */
    fun loops(left: Int): Boolean = left != OFF
}

/**
 * "Keep out of Continue Watching" for one title, on this TV only. Off by default, except for a
 * title set to Repeat (any replay or loop), where it starts on so a fireplace or aquarium video doesn't
 * sit on that row. Either way it can be turned on or off on the title's page. Its resume spot,
 * its played bar and anything on the server stay as they are.
 */
object NoContinue {
    private fun sp(c: Context) = c.getSharedPreferences("no_continue", Context.MODE_PRIVATE)

    /** What it is when nobody has chosen: on for any title set to Repeat. */
    fun default(c: Context, item: LibraryItem): Boolean = Repeat.get(c, item) != Repeat.OFF

    /** True when Continue Watching should leave this title out. */
    fun excluded(c: Context, item: LibraryItem): Boolean {
        val k = Hidden.key(item)
        val p = sp(c)
        return if (p.contains(k)) p.getBoolean(k, false) else default(c, item)
    }

    /** Sets it; a choice that matches the default isn't stored, so the default can follow Repeat. */
    fun set(c: Context, item: LibraryItem, on: Boolean) {
        val e = sp(c).edit()
        if (on == default(c, item)) e.remove(Hidden.key(item)) else e.putBoolean(Hidden.key(item), on)
        e.apply()
        Changes.fire()
    }

    /**
     * Drops any earlier choice, so it follows Repeat again. Called whenever Repeat changes: a
     * title put on Repeat goes back to kept out, and one set back to Off goes back in.
     */
    fun reset(c: Context, item: LibraryItem) {
        sp(c).edit().remove(Hidden.key(item)).apply()
        Changes.fire()
    }

    /** The title page's button. */
    fun buttonLabel(c: Context, item: LibraryItem): String =
        "Keep out of Continue Watching: " + if (excluded(c, item)) "On" else "Off"
}

/**
 * When this app first saw each title in the section, which is when it was added to the
 * section here (a tag or rule on the server), not when the file reached Channels DVR.
 * "Recently added" rows sort by this, so a title just added to the section comes first.
 *
 * The first time a row is loaded, its titles are recorded with their Channels "added" date,
 * so the order of what was already there doesn't change. After that, anything new in the row
 * is recorded with the time the app noticed it. On this TV only.
 */
object FirstSeen {
    private fun sp(c: Context) = c.getSharedPreferences("first_seen", Context.MODE_PRIVATE)

    /** Milliseconds; Channels may send seconds. */
    private fun ms(v: Long): Long = if (v in 1 until 100_000_000_000L) v * 1000 else v

    /** When the title was added to the section here, or its Channels date if not recorded. */
    fun get(c: Context, item: LibraryItem): Long =
        sp(c).getLong("t:" + Hidden.key(item), 0L).takeIf { it > 0 } ?: ms(item.createdAt)

    /** Whether the date is the app's own (the title came in after its row was first loaded). */
    fun noticed(c: Context, item: LibraryItem): Boolean =
        sp(c).getLong("t:" + Hidden.key(item), 0L) > ms(item.createdAt) + 1000

    /** Records any title in [items] not seen before in this row. */
    @Synchronized
    fun note(c: Context, row: SectionRow, items: List<LibraryItem>) {
        val p = sp(c)
        val rowKey = "row:" + row.contentType + "|" + row.parentId + "|" + row.query
        val firstTime = !p.getBoolean(rowKey, false)
        val now = System.currentTimeMillis()
        val e = p.edit()
        var changed = firstTime
        for (item in items) {
            val k = "t:" + Hidden.key(item)
            if (p.contains(k)) continue
            e.putLong(k, if (firstTime) ms(item.createdAt) else now)
            changed = true
        }
        if (firstTime) e.putBoolean(rowKey, true)
        if (changed) e.apply()
    }
}
