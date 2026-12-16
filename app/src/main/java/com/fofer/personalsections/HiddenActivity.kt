package com.fofer.personalsections

import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings > Hidden titles. Lists every title hidden on this TV, and brings them back one at
 * a time (there is deliberately no "unhide all"). Nothing is changed on the server.
 */
class HiddenActivity : FragmentActivity() {
    // Text size setting.
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(TextScale.wrap(newBase))
    }

    companion object {
        /** Watched titles listed at most, newest first, so the page stays quick. */
        const val MAX_WATCHED = 200
    }

    private lateinit var list: LinearLayout
    private val unhideButtons = ArrayList<Button>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        list = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Format.dp(c, 64), Format.dp(c, 28), Format.dp(c, 64), Format.dp(c, 28))
        }
        setContentView(ScrollView(c).apply {
            setBackgroundColor(ContextCompat.getColor(c, R.color.screen_bg))
            addView(list)
        })
        list.addView(text("Hidden titles", 24f, bold = true))
        list.addView(note("Hidden on this TV only. Nothing changes on the server. Press Unhide to bring a title back."))

        val hand = Hidden.handList(c)
        list.addView(section("Hidden by you"))
        val handBox = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        list.addView(handBox)
        if (hand.isEmpty()) handBox.addView(note("None")) else hand.forEach { addRow(handBox, it) }

        if (Prefs.hideWatched(c)) {
            list.addView(section("Hidden because they're watched"))
            val watchedBox = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
            list.addView(watchedBox)
            val loading = note("Loading…")
            watchedBox.addView(loading)
            lifecycleScope.launch {
                val watched = try {
                    watchedHidden(Mode.CACHED_ONLY).ifEmpty { watchedHidden(Mode.NETWORK) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    try { watchedHidden(Mode.NETWORK) } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
                }
                watchedBox.removeView(loading)
                if (watched.isEmpty()) watchedBox.addView(note("None"))
                else {
                    watched.take(MAX_WATCHED).forEach { addRow(watchedBox, it) }
                    if (watched.size > MAX_WATCHED) {
                        watchedBox.addView(note("Showing the $MAX_WATCHED most recently watched of ${watched.size}."))
                    }
                }
                if (unhideButtons.isNotEmpty() && currentFocus == null) unhideButtons.first().requestFocus()
            }
        }
        unhideButtons.firstOrNull()?.requestFocus()
    }

    /** Watched titles in the chosen sections that the setting hides, most recently watched first. */
    private suspend fun watchedHidden(mode: Mode): List<LibraryItem> {
        val c = this
        val rows = Repo.selectedSections(c, mode).flatMap { RowSupport.contentRows(it) }
        val all = ArrayList<LibraryItem>()
        for (r in rows) {
            try {
                Repo.rowItems(c, r, mode, full = true, showHidden = true)?.let { all += it.items }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        return withContext(Dispatchers.Default) {
            val hidden = Hidden.filter(c)
            val hand = Hidden.handList(c).mapTo(HashSet(), Hidden::key)
            Search.distinct(all)
                .filter { hidden(it) && Hidden.key(it) !in hand && Hidden.parentKey(it) !in hand }
                .sortedByDescending { Progress.lastWatched(c, it) }
        }
    }

    private fun addRow(box: LinearLayout, item: LibraryItem) {
        val c = this
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Format.dp(c, 6), 0, Format.dp(c, 6))
        }
        val button = Button(c, null, 0, R.style.CompactButton).apply { text = "Unhide" }
        val label = text(labelFor(item), 17f).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = Format.dp(c, 16)
            }
        }
        row.addView(button)
        row.addView(label)
        box.addView(row)
        unhideButtons += button
        button.setOnClickListener {
            Hidden.unhide(c, item)
            val i = unhideButtons.indexOf(button)
            unhideButtons.remove(button)
            box.removeView(row)
            if (box.childCount == 0) box.addView(note("None"))
            // Focus moves to the next title (or the one before), so he can keep going.
            (unhideButtons.getOrNull(i) ?: unhideButtons.getOrNull(i - 1))?.requestFocus()
        }
    }

    private fun labelFor(item: LibraryItem): String {
        val name = when (item.kind) {
            Kind.EPISODE -> Format.episodeLabel(item)
            Kind.VIDEO -> item.episodeTitle.ifBlank { item.title }
            else -> item.title
        }
        val kind = when (item.kind) {
            Kind.MOVIE -> "Movie"
            Kind.SHOW -> "Show"
            Kind.EPISODE -> "Episode"
            Kind.VIDEO -> "Video"
            Kind.GROUP -> "Video group"
            Kind.COLLECTION -> "Collection"
            Kind.SEASON -> "Season"
        }
        return "$name  ·  $kind"
    }

    private fun text(s: String, sp: Float, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = sp
        setTextColor(0xFFFFFFFF.toInt())
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun section(s: String) = text(s, 19f, bold = true).apply {
        setPadding(0, Format.dp(context, 22), 0, Format.dp(context, 6))
    }

    private fun note(s: String) = TextView(this).apply {
        text = s
        textSize = 15f
        setTextColor(ContextCompat.getColor(context, R.color.info_text))
        setPadding(0, Format.dp(context, 6), 0, Format.dp(context, 6))
    }
}
