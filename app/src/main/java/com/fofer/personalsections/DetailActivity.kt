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
        val (w, h) = if (wide) 352 to 198 else 230 to 345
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
        findViewById<TextView>(R.id.summary).text = item.summary

        play = findViewById(R.id.play)
        startOver = findViewById(R.id.start_over)
        progress = findViewById(R.id.progress)
        startOver.setOnClickListener { PlayerActivity.start(this, item, 0.0) }
        findViewById<Button>(R.id.hide).setOnClickListener { askToHide(this, item) { finish() } }
        keep = findViewById(R.id.keep)
        keep.setOnClickListener {
            toggleKeep(this, item)
            keep.text = Format.keepLabel(Hidden.isKept(this, item))
        }
    }

    override fun onResume() {
        super.onResume()
        keep.text = Format.keepLabel(Hidden.isKept(this, item))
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
        fitButtons()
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
            val column = row.parent as? View ?: return@post
            fun want(b: Button) = b.paint.measureText(b.text.toString()) + b.paddingStart + b.paddingEnd
            val needed = want(play) + want(startOver) + Format.dp(this, 16)
            if (needed > column.width) {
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
