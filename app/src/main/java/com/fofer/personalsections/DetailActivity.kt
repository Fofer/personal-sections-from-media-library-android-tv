package com.fofer.personalsections

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import coil.load
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Poster, title, summary and one big Play (or Resume) button. */
class DetailActivity : FragmentActivity() {
    // Text size setting.
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(TextScale.wrap(newBase))
    }

    companion object {
        const val EXTRA_ITEM = "item"
        fun start(c: Context, item: LibraryItem) {
            c.startActivity(Intent(c, DetailActivity::class.java).putExtra(EXTRA_ITEM, item))
        }
    }

    private lateinit var item: LibraryItem
    private lateinit var play: Button
    private lateinit var startOver: Button
    private lateinit var progress: TextView
    private lateinit var keep: Button
    private lateinit var favorite: Button
    private lateinit var repeat: Button
    private lateinit var noContinue: Button
    private lateinit var removeContinue: Button
    private lateinit var more: Button
    private lateinit var extras: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val it = intent.libraryItem(EXTRA_ITEM)
        if (it == null) {
            finish()
            return
        }
        item = it
        setContentView(R.layout.activity_detail)

        val poster = findViewById<ImageView>(R.id.poster)
        val wide = item.kind == Kind.EPISODE || item.kind == Kind.VIDEO
        val (w, h) = if (wide) 317 to 178 else 207 to 310
        poster.layoutParams = poster.layoutParams.apply {
            width = Format.dp(this@DetailActivity, w)
            height = Format.dp(this@DetailActivity, h)
        }
        poster.load(CardPresenter.imageFor(item)) { crossfade(true) }

        findViewById<TextView>(R.id.title).text =
            if (item.kind == Kind.VIDEO) item.episodeTitle.ifBlank { item.title } else item.title
        val info = ArrayList<String>()
        if (item.kind == Kind.VIDEO) {
            if (item.episodeTitle.isNotBlank() && item.title.isNotBlank()) info += item.title
        } else if (item.kind == Kind.EPISODE) {
            when {
                item.season > 0 && item.episode > 0 -> info += "Season ${item.season}, Episode ${item.episode}"
                item.season > 0 -> info += "Season ${item.season}"
                item.season == 0 && item.episode > 0 -> info += "Special ${item.episode}"
                item.episode > 0 -> info += "Episode ${item.episode}"
            }
            if (item.episodeTitle.isNotBlank()) info += item.episodeTitle
            Format.airDate(item).takeIf { it.isNotBlank() }?.let { info += "Aired $it" }
        } else if (item.releaseYear > 0 && !item.title.contains(item.releaseYear.toString())) {
            info += item.releaseYear.toString()
        }
        if (item.durationSec > 0) info += Format.duration(item.durationSec)
        if (item.contentRating.isNotBlank()) info += item.contentRating
        // A label for titles that are links to a video elsewhere. For a .strm, the host
        // the stream comes from is added once the link has been read (one small GET).
        when {
            Playback.isStrm(item) -> info += "Stream"
            Playback.isStrmLink(item) -> info += Playback.STRMLINK_LABEL
        }
        val infoView = findViewById<TextView>(R.id.info)
        infoView.text = info.joinToString("  ·  ")
        if (Playback.isStrm(item)) {
            val server = Prefs.server(this)
            lifecycleScope.launch {
                val host = withContext(Dispatchers.IO) {
                    try { Playback.readStrmLink(server, item)?.let { Playback.hostOf(it) } } catch (e: Exception) { null }
                }
                if (!host.isNullOrBlank()) {
                    info[info.indexOf("Stream")] = "Stream from $host"
                    infoView.text = info.joinToString("  ·  ")
                }
            }
        }
        // A stream link says up front, in yellow and apart from the description, that it
        // won't play here.
        val notice = findViewById<TextView>(R.id.link_notice)
        if (Playback.isStrmLink(item)) {
            notice.text = Playback.STRMLINK_MESSAGE
            notice.visibility = View.VISIBLE
        } else {
            notice.visibility = View.GONE
        }
        findViewById<TextView>(R.id.summary).apply {
            text = item.summary
            // When the description is cut off, it can take focus (Up from the buttons), and OK
            // opens the whole text. A description that fits is left alone.
            setOnClickListener { showFullSummary() }
            addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> markCutOff(v as TextView) }
        }
        // Genres, then cast, on one line under the details.
        val credits = findViewById<TextView>(R.id.credits)
        val creditParts = ArrayList<String>()
        if (item.genres.isNotEmpty()) creditParts += item.genres.take(3).joinToString(", ")
        if (item.cast.isNotEmpty()) creditParts += "With " + item.cast.take(4).joinToString(", ")
        credits.text = creditParts.joinToString("  ·  ")
        credits.visibility = if (creditParts.isEmpty()) View.GONE else View.VISIBLE

        play = findViewById(R.id.play)
        startOver = findViewById(R.id.start_over)
        progress = findViewById(R.id.progress)
        startOver.setOnClickListener { PlayerActivity.start(this, item, 0.0) }
        findViewById<Button>(R.id.hide).setOnClickListener { askToHide(this, item) { finish() } }
        more = findViewById(R.id.more)
        extras = findViewById(R.id.extras)
        more.setOnClickListener { setExtras(extras.visibility != View.VISIBLE) }
        favorite = findViewById(R.id.favorite)
        favorite.setOnClickListener {
            Favorites.toggle(this, item)
            showFavorite()
        }
        showFavorite()
        keep = findViewById(R.id.keep)
        keep.setOnClickListener {
            toggleKeep(this, item)
            showKeep()
        }
        noContinue = findViewById(R.id.no_continue)
        // Only something that plays here can be on Continue Watching.
        noContinue.visibility = if (item.kind.playable && !Playback.isStrmLink(item)) View.VISIBLE else View.GONE
        noContinue.setOnClickListener {
            toggleNoContinue(this, item)
            showNoContinue()
        }
        removeContinue = findViewById(R.id.remove_continue)
        removeContinue.setOnClickListener {
            ContinueWatching.remove(this, item)
            android.widget.Toast.makeText(this, "Removed from Continue Watching. It comes back if it's played again.", android.widget.Toast.LENGTH_LONG).show()
            noContinue.requestFocus()
            showNoContinue()
        }
        repeat = findViewById(R.id.repeat)
        // A stream link doesn't play here, so it has nothing to repeat.
        repeat.visibility = if (Playback.isStrmLink(item)) View.GONE else View.VISIBLE
        repeat.compoundDrawableTintList = repeat.textColors
        repeat.setOnClickListener { askRepeat(this, item) { showRepeat(); showNoContinue() } }
    }

    /**
     * Opens or closes the extra settings (Always show, Keep out of Continue Watching, Repeat).
     * Closed each time the page opens, so the page stays tidy.
     */
    private fun setExtras(open: Boolean) {
        extras.visibility = if (open) View.VISIBLE else View.INVISIBLE
        more.text = if (open) "Fewer options \u25C2" else "More options \u25B8"
        // Closed, the options still hold their space, so opening them moves nothing.
        if (open) favorite.requestFocus() else more.requestFocus()
    }

    /** The Continue Watching button, saying whether this title stays off that row. */
    private fun showNoContinue() {
        noContinue.text = NoContinue.buttonLabel(this, item)
        // Remove from Continue Watching shows only while the title is on that row.
        removeContinue.visibility = if (ContinueWatching.isOnRow(this, item)) View.VISIBLE else View.GONE
    }

    /** The Repeat button, saying what it's set to for this title. */
    private fun showRepeat() {
        repeat.text = Repeat.buttonLabel(Repeat.get(this, item))
    }

    /**
     * The same green played bar as on the cards, along the bottom of the big picture, when the
     * title is part watched (same position and rule as "Resume from").
     */
    private fun showPlayedBar() {
        val poster = findViewById<ImageView>(R.id.poster) ?: return
        val played = Format.playedFraction(this, item)
        poster.foregroundGravity = android.view.Gravity.FILL
        poster.foreground = if (played == null) null else CardOverlay(
            null, null, played, Format.dp(this, 5).toFloat(),
            androidx.core.content.ContextCompat.getColor(this, R.color.progress_bar),
        )
    }

    /** The Favorites button, with the star beside it while it's a favorite. */
    private fun showFavorite() {
        val on = Favorites.isFavorite(this, item)
        favorite.text = Favorites.label(on)
        favorite.setCompoundDrawablesRelativeWithIntrinsicBounds(if (on) R.drawable.ic_star else 0, 0, 0, 0)
        favorite.compoundDrawablePadding = Format.dp(this, 8)
    }

    /** The Always show button, with the pushpin beside it while it's on. */
    private fun showKeep() {
        val kept = Hidden.isKept(this, item)
        keep.text = Format.keepLabel(kept)
        keep.setCompoundDrawablesRelativeWithIntrinsicBounds(if (kept) R.drawable.ic_pin else 0, 0, 0, 0)
        keep.compoundDrawablePadding = Format.dp(this, 8)
        // A stream link never plays here, so Always show only matters when "Hide watched titles"
        // is on (it could be marked watched elsewhere). Favorites still applies, so More options stays.
        if (Playback.isStrmLink(item)) {
            keep.visibility = if (Prefs.hideWatched(this)) View.VISIBLE else View.GONE
        }
    }

    /**
     * Under the picture: when the title was added, and when it was last watched. Each line can be
     * turned off in Settings, under Title page.
     */
    private fun showDates() {
        val dates = findViewById<TextView>(R.id.dates) ?: return
        val lines = ArrayList<String>()
        val section = Prefs.sectionTitle(this).ifBlank { "this section" }
        val inSection = Prefs.showDateInSection(this)
        if (inSection) {
            // When it came into this section here, which can be later than it reached Channels.
            Format.dateAgo(FirstSeen.get(this, item)).takeIf { it.isNotEmpty() }?.let { lines += "Added to $section $it" }
        }
        // The library date, unless it's the same day as the section line just shown.
        if (Prefs.showDateAdded(this) && (!inSection || FirstSeen.noticed(this, item))) {
            Format.dateAgo(item.createdAt).takeIf { it.isNotEmpty() }?.let { lines += "Added to Channels $it" }
        }
        if (item.kind.playable && Prefs.showLastWatched(this)) {
            Format.dateAgo(Progress.lastWatched(this, item)).takeIf { it.isNotEmpty() }?.let { lines += "Last watched $it" }
        }
        dates.text = lines.joinToString("\n")
        dates.visibility = if (lines.isEmpty()) View.GONE else View.VISIBLE
        findViewById<ImageView>(R.id.poster)?.layoutParams?.width?.takeIf { it > 0 }?.let { dates.maxWidth = it }
    }

    /** Lets the description take focus only while some of it is hidden. */
    private fun markCutOff(t: TextView) {
        val l = t.layout ?: return
        val last = l.lineCount - 1
        val cut = last >= 0 && (l.getEllipsisCount(last) > 0 || t.lineCount > t.maxLines)
        if (t.isFocusable == cut) return
        t.isFocusable = cut
        t.isClickable = cut
        if (!cut && t.hasFocus()) play.requestFocus()
    }

    /** The whole description in a window. Up and Down scroll it; Back closes it. */
    private fun showFullSummary() {
        val pad = Format.dp(this, 24)
        val text = TextView(this).apply {
            text = item.summary
            textSize = 17f
            setLineSpacing(Format.dp(this@DetailActivity, 4).toFloat(), 1f)
            setTextColor(0xFFECEFF1.toInt())
            setPadding(pad, Format.dp(this@DetailActivity, 8), pad, pad)
        }
        val scroll = android.widget.ScrollView(this).apply {
            isFocusable = true
            isFocusableInTouchMode = true
            addView(text)
        }
        android.app.AlertDialog.Builder(this)
            .setTitle(item.title)
            .setView(scroll)
            .setPositiveButton("Close", null)
            .show()
        scroll.requestFocus()
    }

    override fun onResume() {
        super.onResume()
        showKeep()
        showRepeat()
        showNoContinue()
        showPlayedBar()
        showDates()
        val pos = Progress.position(this, item)
        val resume = Progress.canResume(this, item)
        play.text = if (resume) "Resume from ${Format.clock(pos)}" else "Play"
        play.setOnClickListener { PlayerActivity.start(this, item, if (resume) pos else 0.0) }
        startOver.visibility = if (resume) View.VISIBLE else View.GONE
        when {
            Progress.watched(this, item) -> {
                progress.text = "You've watched this"
                progress.visibility = View.VISIBLE
            }
            resume && item.durationSec > pos -> {
                progress.text = "${Format.duration(item.durationSec - pos)} left"
                progress.visibility = View.VISIBLE
            }
            else -> progress.visibility = View.GONE
        }
        play.requestFocus()
        if (extras.visibility == View.VISIBLE) {
            extras.visibility = View.INVISIBLE
            more.text = "More options \u25B8"
        }
        fitButtons()
        fitHeight()
    }

    /**
     * With a long description (or the Large text size) the buttons at the bottom could be cut
     * off. This shortens the description, never below 2 lines, until the last button fits.
     */
    private fun fitHeight() {
        val summary = findViewById<TextView>(R.id.summary)
        val column = summary.parent as? android.widget.LinearLayout ?: return
        column.post {
            val room = (column.parent as? View)?.let { it.height - it.paddingTop - it.paddingBottom } ?: return@post
            if (room <= 0 || column.width <= 0) return@post
            column.measure(
                View.MeasureSpec.makeMeasureSpec(column.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            val over = column.measuredHeight - room
            if (over <= 0 || summary.lineHeight <= 0) return@post
            val shown = minOf(summary.lineCount, summary.maxLines)
            val drop = (over + summary.lineHeight - 1) / summary.lineHeight
            summary.maxLines = maxOf(2, shown - drop)
            summary.requestLayout()
        }
    }

    /**
     * Resume and Start over sit side by side. If both don't fit across (a long time, or the
     * Large text size), they stack, so Start over is never cut off or pushed off screen.
     */
    private fun fitButtons() {
        val row = findViewById<android.widget.LinearLayout>(R.id.buttons)
        row.orientation = android.widget.LinearLayout.HORIZONTAL
        (startOver.layoutParams as android.widget.LinearLayout.LayoutParams).apply {
            marginStart = Format.dp(this@DetailActivity, 16); topMargin = 0
        }
        if (startOver.visibility != View.VISIBLE) return
        row.post {
            // The options column sits to the right of the buttons, so take its width off.
            val column = findViewById<View>(R.id.summary).parent as? View ?: return@post
            val room = column.width - extras.width - Format.dp(this, 16)
            fun want(b: Button) = b.paint.measureText(b.text.toString()) + b.paddingStart + b.paddingEnd
            val needed = want(play) + want(startOver) + Format.dp(this, 16)
            if (needed > room) {
                row.orientation = android.widget.LinearLayout.VERTICAL
                (startOver.layoutParams as android.widget.LinearLayout.LayoutParams).apply {
                    marginStart = 0; topMargin = Format.dp(this@DetailActivity, 12)
                }
                // Keep everything on screen: a shorter summary makes room for the second button.
                findViewById<TextView>(R.id.summary).maxLines = 4
                startOver.requestLayout()
            }
        }
    }
}

/**
 * Asks before hiding a title on this TV. Hidden titles come back one at a time from
 * Settings > Hidden titles. Nothing is changed on the server.
 */
fun askToHide(c: Context, item: LibraryItem, after: () -> Unit) {
    val name = Format.displayName(item)
    val (title, what) = when (item.kind) {
        Kind.SHOW -> "Hide this show?" to "\"$name\" and all its episodes won't show on this TV any more."
        Kind.SEASON -> "Hide this season?" to "\"$name\" and all its episodes won't show on this TV any more. The show's other seasons stay."
        Kind.GROUP -> "Hide this video group?" to "\"$name\" and all its videos won't show on this TV any more."
        Kind.COLLECTION -> "Hide this collection?" to "\"$name\" won't show on this TV any more. What's in it still shows elsewhere."
        else -> "Hide this title?" to "\"$name\" won't show on this TV any more."
    }
    android.app.AlertDialog.Builder(c)
        .setTitle(title)
        .setMessage("$what You can bring it back in Settings, under Hidden titles. Nothing changes on the server.")
        .setPositiveButton("Hide") { _, _ ->
            Hidden.hide(c, item)
            android.widget.Toast.makeText(c, "Hidden. Settings > Hidden titles brings it back.", android.widget.Toast.LENGTH_LONG).show()
            after()
        }
        .setNegativeButton("Cancel", null)
        .show()
}

/**
 * Asks, then resets watch progress: the title goes back to the start and to not watched on
 * this TV. On a show, season or video group every episode or video inside is reset (the
 * label says which). In Shared mode the server is told each spot is 0; see [Progress.reset].
 */
fun askToReset(c: Context, item: LibraryItem) {
    val name = Format.displayName(item)
    val what = when (item.kind) {
        Kind.SHOW -> "Every episode of \"$name\""
        Kind.SEASON -> "Every episode in \"$name\""
        Kind.GROUP -> "Every video in \"$name\""
        else -> "\"$name\""
    }
    val server = if (Progress.shared(c)) " Channels is told to start from the beginning too, but other Channels apps may still show it as watched." else ""
    android.app.AlertDialog.Builder(c)
        .setTitle("Reset watch progress?")
        .setMessage("$what will start from the beginning and show as not watched on this TV.$server")
        .setPositiveButton("Reset") { _, _ ->
            if (item.kind.playable) {
                Progress.reset(c, listOf(item))
                android.widget.Toast.makeText(c, "Watch progress reset.", android.widget.Toast.LENGTH_LONG).show()
                return@setPositiveButton
            }
            // A card's context can be a theme wrapper around the screen, so look through it.
            var owner: Context? = c
            while (owner != null && owner !is androidx.lifecycle.LifecycleOwner) owner = (owner as? android.content.ContextWrapper)?.baseContext
            val scope = (owner as? androidx.lifecycle.LifecycleOwner)?.lifecycleScope ?: kotlinx.coroutines.MainScope()
            scope.launch {
                val all = try {
                    Repo.children(c, item, Mode.NETWORK)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    try { Repo.children(c, item, Mode.CACHED_ONLY) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
                }
                val kids = all.filter { it.kind.playable }
                if (kids.isEmpty()) {
                    android.widget.Toast.makeText(c, "Couldn't load what's inside, so nothing was reset. Try again.", android.widget.Toast.LENGTH_LONG).show()
                    return@launch
                }
                Progress.reset(c, kids)
                val n = if (kids.size == 1) "1 title" else "${kids.size} titles"
                android.widget.Toast.makeText(c, "Watch progress reset for $n.", android.widget.Toast.LENGTH_LONG).show()
            }
        }
        .setNegativeButton("Cancel", null)
        .show()
}

/**
 * Asks how this title should repeat: off, replay once, twice or 3 times, or loop until
 * stopped. Remembered for this title on this TV. [after] gets the new choice.
 */
fun askRepeat(c: Context, item: LibraryItem, after: (Int) -> Unit) {
    val now = Repeat.get(c, item)
    val choices = Repeat.CHOICES
    android.app.AlertDialog.Builder(c)
        .setTitle("Repeat \"${Format.displayName(item)}\"")
        .setSingleChoiceItems(choices.map { Repeat.choiceLine(it) }.toTypedArray(), choices.indexOf(now)) { d, i ->
            val n = choices[i]
            Repeat.set(c, item, n)
            // A new Repeat choice resets Keep out of Continue Watching: on for Repeat, off for Off.
            NoContinue.reset(c, item)
            d.dismiss()
            if (n == Repeat.OFF) {
                after(n)
            } else {
                android.app.AlertDialog.Builder(c)
                    .setTitle("Kept out of Continue Watching")
                    .setMessage("Videos set to Repeat are kept out of Continue Watching automatically. You can change this under More options on the title's page.")
                    .setPositiveButton("OK", null)
                    .setNegativeButton("Keep it in Continue Watching") { _, _ -> NoContinue.set(c, item, false) }
                    .setOnDismissListener { after(n) }
                    .show()
            }
        }
        .setNegativeButton("Cancel", null)
        .show()
}

/** Always show on or off, with a short note on what it means. */
fun toggleKeep(c: Context, item: LibraryItem) {
    val on = !Hidden.isKept(c, item)
    Hidden.setKept(c, item, on)
    val what = when (item.kind) {
        Kind.SHOW, Kind.SEASON -> "it and its episodes"
        Kind.GROUP -> "it and its videos"
        else -> "it"
    }
    val msg = if (on) "Always show is on: $what stay on screen even when watched." else "Always show is off for this title."
    android.widget.Toast.makeText(c, msg, android.widget.Toast.LENGTH_LONG).show()
}

/** "Keep out of Continue Watching" on or off, with a short note on what it means. */
fun toggleNoContinue(c: Context, item: LibraryItem) {
    val on = !NoContinue.excluded(c, item)
    NoContinue.set(c, item, on)
    val msg = if (on) "Kept out of Continue Watching. Resume from still works on this page."
        else "This title can show in Continue Watching."
    android.widget.Toast.makeText(c, msg, android.widget.Toast.LENGTH_LONG).show()
}
