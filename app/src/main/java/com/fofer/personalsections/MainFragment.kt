package com.fofer.personalsections

import android.content.Context
import android.content.Intent
import android.view.View
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.leanback.app.BrowseSupportFragment
import androidx.leanback.widget.ArrayObjectAdapter
import androidx.leanback.widget.FocusHighlight
import androidx.leanback.widget.HeaderItem
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.ListRowPresenter
import androidx.leanback.widget.OnItemViewClickedListener
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Home screen: the chosen Personal Sections, drawn row by row. With more than
 * one section, each row title starts with its section's name.
 *
 * Every time the app comes to the front it shows the copy saved on the TV right away,
 * then asks the server for new titles and updates only the rows that changed.
 */
class MainFragment : BrowseSupportFragment() {

    /** One row on screen: titles, or a single note card saying why the row is empty. */
    private data class RowData(val title: String, val items: List<Any>)

    private val rowsAdapter = ArrayObjectAdapter(ListRowPresenter(FocusHighlight.ZOOM_FACTOR_MEDIUM))
    private var loadJob: Job? = null
    private var loadedKey: String? = null
    private var loadedGen = -1
    private var loadedHidden = -1
    private var loadedFav = -1
    private var drawnSize = -1
    /** What the media rows show right now (message and Options rows not included). */
    private var shown: List<RowData> = emptyList()
    /** Rows left off the screen last time because they were empty, so they don't flash up as "Loading…". */
    private var hiddenNames: Set<String> = emptySet()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        headersState = HEADERS_DISABLED
        isHeadersTransitionOnBackEnabled = false
        val c = requireContext()
        title = Prefs.sectionTitle(c).ifBlank { getString(R.string.app_name) }
        brandColor = ContextCompat.getColor(c, R.color.brand)
        adapter = rowsAdapter
        // Search sits at the top left of the title bar; Up from the first row reaches it.
        searchAffordanceColor = ContextCompat.getColor(c, R.color.accent_text)
        setOnSearchClickedListener { SearchActivity.start(requireContext(), null, "") }
        onItemViewClickedListener = OnItemViewClickedListener { vh, item, _, _ -> onClick(item, vh?.view) }
        showMessage(ActionCard(Action.NONE, "Loading…", "One moment"))
    }

    /** A title hidden, or taken off Continue Watching, from the press-and-hold menu. */
    private val onChange: () -> Unit = {
        if (isResumed) {
            if (Hidden.version != loadedHidden || Favorites.version != loadedFav) {
                loadedHidden = Hidden.version
                loadedFav = Favorites.version
                // Redraw what's on screen now (an Always show pin, a reset), then reload.
                refreshCards()
                load(keyChanged = false)
            } else if (loadJob?.isActive != true) {
                refreshContinue()
            }
        }
    }

    override fun onPause() {
        Changes.remove(onChange)
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        Changes.add(onChange)
        val c = requireContext()
        val key = Prefs.key(c)
        val gen = App.foregroundGen
        val hiddenNow = Hidden.version
        val favNow = Favorites.version
        if (key != loadedKey || gen != loadedGen || hiddenNow != loadedHidden || favNow != loadedFav) {
            // A title hidden or unhidden reloads the rows in place, without "Loading…".
            val keyChanged = key != loadedKey
            loadedKey = key
            loadedGen = gen
            loadedHidden = hiddenNow
            loadedFav = favNow
            load(keyChanged)
        } else if (drawnSize != Prefs.cardSize(c)) {
            // Card size changed in Settings: draw the same rows again at the new size.
            val rows = shown
            shown = emptyList()
            if (rows.isNotEmpty()) render(rows) else refreshCards()
        } else if (loadJob?.isActive != true) {
            refreshContinue()
            refreshCards()
        }
        drawnSize = Prefs.cardSize(c)
    }

    /** The Refresh card's arrows spin while it checks the server. */
    private var spin: android.animation.ObjectAnimator? = null

    private fun spinRefresh(view: View?) {
        val icon = (view as? androidx.leanback.widget.ImageCardView)?.mainImageView ?: return
        spin?.cancel()
        spin = android.animation.ObjectAnimator.ofFloat(icon, View.ROTATION, 0f, 360f).apply {
            duration = 900L
            repeatCount = android.animation.ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            start()
        }
        val started = System.currentTimeMillis()
        loadJob?.invokeOnCompletion {
            // Spin for at least a second, so a quick check still shows that it happened.
            val wait = (1000L - (System.currentTimeMillis() - started)).coerceAtLeast(0L)
            icon.postDelayed({
                spin?.cancel()
                spin = null
                icon.rotation = 0f
            }, wait)
        }
    }

    private fun onClick(item: Any?, view: View? = null) {
        val c = requireContext()
        when (item) {
            is LibraryItem ->
                if (item.kind.playable) DetailActivity.start(c, item) else ContainerActivity.start(c, item)
            is SeeAllCard -> SeeAllActivity.start(c, item)
            is ActionCard -> when (item.action) {
                Action.REFRESH, Action.RETRY -> {
                    Repo.clear(c)
                    load(keyChanged = false)
                    if (item.action == Action.REFRESH) spinRefresh(view)
                }
                Action.RECHECK -> load(keyChanged = false)
                Action.SEARCH -> SearchActivity.start(c, null, "")
                Action.OPEN_TAILSCALE -> if (!Reach.openTailscale(c)) {
                    Toast.makeText(c, "Tailscale isn't installed on this TV.", Toast.LENGTH_LONG).show()
                }
                Action.SETTINGS -> startActivity(Intent(c, SetupActivity::class.java))
                Action.NONE, Action.HIDE, Action.KEEP -> Unit
            }
        }
    }

    private fun load(keyChanged: Boolean) {
        loadJob?.cancel()
        if (keyChanged) {
            shown = emptyList()
            showMessage(ActionCard(Action.NONE, "Loading…", "One moment"))
        }
        loadJob = lifecycleScope.launch {
            val c = requireContext()
            // 0. Make sure the server answers before loading anything.
            if (!checkServer(c, Prefs.server(c))) return@launch
            // 1. The saved copy, so something shows at once.
            if (shown.isEmpty()) {
                try {
                    val rows = build(Mode.CACHED_ONLY)
                    if (rows.isNotEmpty()) render(rows)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Nothing saved yet; the server load below fills it in.
                }
            }
            // 2. The server, for anything new. Rows appear one by one as they arrive.
            try {
                render(build(Mode.NETWORK, live = true))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("PersonalSections", "refresh failed", e)
                if (shown.isNotEmpty() && e !is SectionMissingException) {
                    Toast.makeText(c, "Couldn't check for new titles. Showing what was saved.", Toast.LENGTH_LONG).show()
                } else {
                    shown = emptyList()
                    rowsAdapter.clear()
                    val card = if (e is SectionMissingException) {
                        ActionCard(Action.SETTINGS, "Choose a section", e.message ?: "")
                    } else {
                        ActionCard(Action.RETRY, "Try again", Errors.friendly(c, e))
                    }
                    rowsAdapter.add(messageRow("Couldn't load", card))
                    rowsAdapter.add(optionsRow())
                    // Nothing ticked can be shown any more: open the section picker.
                    if (e is SectionMissingException) startActivity(Intent(c, SetupActivity::class.java))
                }
            }
        }
    }

    /**
     * A quick check that the server answers (a few seconds at most). When it doesn't and the
     * Tailscale setting applies, Tailscale is asked to connect and the server is checked again.
     * If it still doesn't answer, a "Can't reach your server" screen takes the place of the rows.
     */
    private suspend fun checkServer(c: Context, server: String): Boolean {
        if (Reach.reachable(server)) return true
        if (Reach.autoApplies(c, server)) {
            Reach.startIfNeeded(c, server)
            if (shown.isEmpty()) showMessage(ActionCard(Action.NONE, "Turning on Tailscale…", "One moment"))
            else Toast.makeText(c, "Turning on Tailscale…", Toast.LENGTH_SHORT).show()
            if (Reach.waitForServer(server)) return true
        }
        Log.i("PersonalSections", "server didn't answer: $server")
        showUnreachable(c, server)
        return false
    }

    private fun showUnreachable(c: Context, server: String) {
        shown = emptyList()
        rowsAdapter.clear()
        val ts = Reach.isTailscaleServer(server)
        val why = if (ts) "Tailscale may be off on this device." else "Check that the server is on and the address is right."
        val a = ArrayObjectAdapter(CardPresenter())
        a.add(ActionCard(Action.NONE, "Can't reach your server", why))
        if (ts && Reach.tailscaleInstalled(c)) a.add(ActionCard(Action.OPEN_TAILSCALE, "Open Tailscale", "Turn it on, then come back"))
        a.add(ActionCard(Action.RECHECK, "Try again", "Check the server again"))
        a.add(ActionCard(Action.SETTINGS, "Settings", "Server, sections, size"))
        rowsAdapter.add(ListRow(HeaderItem(3000L, "Can't reach your server"), a))
    }

    /**
     * Fetches every row in the ticked sections. A row that matches nothing, or is an online
     * playlist, is left off the screen (logged with why). A row that fails on its own still
     * appears, with one card saying why.
     */
    private suspend fun build(mode: Mode, live: Boolean = false): List<RowData> {
        val c = requireContext()
        val sections = Repo.selectedSections(c, mode)
        val names = sections.map { it.title.ifBlank { "Section ${it.id}" } }
        Prefs.titleFor(names).takeIf { it.isNotBlank() }?.let { title = it }
        // All rows load at the same time, so many sections don't add up to a long wait.
        // Rows that read the same list share one fetch (see Repo.text).
        val jobs = sections.withIndex().flatMap { (si, section) ->
            // Button rows and other rows that aren't video are left out entirely.
            RowSupport.contentRows(section).map { row -> RowNames.name(names[si], row.title, sections.size > 1) to row }
        }
        // Live: put every row on screen now (its saved copy, or "Loading…"), then fill each
        // row in as soon as its own list arrives, instead of waiting for the slowest row.
        if (live) {
            val placeholder = listOf(ActionCard(Action.NONE, "Loading…", "One moment"))
            val now = jobs.filter { (name, _) -> name !in hiddenNames }
                .map { (name, _) -> shown.firstOrNull { it.title == name } ?: RowData(name, placeholder) }
            val withContinue = topRows(c, now) + now
            if (withContinue.map { it.title } != shown.map { it.title }) render(withContinue)
        }
        val hiddenNow = mutableSetOf<String>()
        val results: List<Pair<RowData?, Exception?>> = coroutineScope {
            jobs.map { (name, row) ->
                async {
                    try {
                        val r = Repo.rowItems(c, row, mode)
                        // Empty rows are left off the screen rather than shown as "Nothing matches".
                        val data = when {
                            r == null -> { hiddenNow += name; hidden(row, "not a video row", mode); null }
                            r.items.isEmpty() -> {
                                hiddenNow += name
                                hidden(row, "0 of ${r.total} match '${row.query.ifBlank { "no rules" }}'", mode); null
                            }
                            else -> {
                                // Long rows show their first titles and end with See all.
                                val (first, more) = SeeAll.home(r, row.showMore)
                                RowData(name, if (more) first + SeeAllCard(row, name, r.matched) else first)
                            }
                        }
                        if (live) if (data != null) updateRow(name, data) else removeRow(name)
                        data to null
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: NotCachedException) {
                        // Saved copy doesn't have this row yet; the server pass fills it in.
                        null to null
                    } catch (e: OnlinePlaylistException) {
                        hiddenNow += name
                        hidden(row, "online playlist, not supported yet", mode)
                        if (live) removeRow(name)
                        null to null
                    } catch (e: Exception) {
                        Log.w("PersonalSections", "row ${row.title} (${row.contentType}) failed", e)
                        val failed = RowData(name, listOf(ActionCard(Action.RETRY, "Couldn't load", Errors.friendly(c, e))))
                        if (live) updateRow(name, failed)
                        failed to e
                    }
                }
            }.awaitAll()
        }
        hiddenNames = hiddenNow
        val out = results.mapNotNull { it.first }
        val firstError = results.firstNotNullOfOrNull { it.second }
        val anyLoaded = results.any { it.first != null && it.second == null }
        if (!anyLoaded && firstError != null) throw firstError
        // Continue Watching goes first, right under Search, then Just added.
        return topRows(c, out) + out
    }

    /** Continue Watching and Just added, whichever have titles, for the top of home. */
    private fun topRows(c: Context, rows: List<RowData>): List<RowData> {
        val out = ArrayList<RowData>()
        continueRow(c, rows)?.let { out += it }
        if (Prefs.showJustAddedRow(c)) Repo.justAdded(c).takeIf { it.isNotEmpty() }?.let { out += RowData(JustAdded.TITLE, it) }
        if (Prefs.showFavoritesRow(c)) {
            val hidden = Hidden.filter(c)
            Favorites.list(c).filterNot(hidden).take(SeeAll.HOME_MAX).takeIf { it.isNotEmpty() }?.let { out += RowData(Favorites.TITLE, it) }
        }
        return out
    }

    /** The Continue Watching row for these rows, or null when nothing is part watched. */
    private fun continueRow(c: Context, rows: List<RowData>): RowData? {
        if (!Prefs.showContinueRow(c)) return null
        val onScreen = rows.filter { it.title != ContinueWatching.TITLE && it.title != JustAdded.TITLE && it.title != Favorites.TITLE }
            .flatMap { r -> r.items.filterIsInstance<LibraryItem>() }
        val items = ContinueWatching.items(c, onScreen)
        return if (items.isEmpty()) null else RowData(ContinueWatching.TITLE, items)
    }

    /** After playback: bring Continue Watching up to date without reloading home. */
    private fun refreshContinue() {
        val c = requireContext()
        val rest = shown.filter { it.title != ContinueWatching.TITLE }
        if (rest.isEmpty()) return
        val row = continueRow(c, rest)
        val has = shown.firstOrNull()?.title == ContinueWatching.TITLE
        when {
            row != null && has -> updateRow(ContinueWatching.TITLE, row)
            // Added or taken away in place, so the rest of home stays where it was.
            row != null -> {
                val a = ArrayObjectAdapter(CardPresenter(continueRow = true))
                a.addAll(0, row.items)
                rowsAdapter.add(0, ListRow(HeaderItem(500L, row.title), a))
                shown = listOf(row) + rest
            }
            has -> {
                rowsAdapter.removeItems(0, 1)
                shown = rest
            }
        }
    }

    /** Puts rows on screen, touching only the rows whose titles changed. */
    private fun render(rows: List<RowData>) {
        if (shown.isNotEmpty() && rows == shown) return
        val sameShape = shown.isNotEmpty() && rows.map { it.title } == shown.map { it.title }
        if (sameShape) {
            rows.forEachIndexed { i, r ->
                if (r.items != shown[i].items) {
                    val a = (rowsAdapter.get(i) as ListRow).adapter as ArrayObjectAdapter
                    a.clear()
                    a.addAll(0, r.items)
                }
            }
        } else {
            rowsAdapter.clear()
            rows.forEachIndexed { i, r ->
                val a = ArrayObjectAdapter(cardsFor(r.title))
                a.addAll(0, r.items)
                rowsAdapter.add(ListRow(HeaderItem(i.toLong(), r.title), a))
            }
            if (rows.isEmpty()) {
                rowsAdapter.add(messageRow("Nothing here yet", ActionCard(Action.NONE, "Nothing to watch yet", "This section is empty")))
            }
            rowsAdapter.add(optionsRow())
        }
        shown = rows
    }

    /** Replaces one row's cards in place, when that row is on screen under the same name. */
    private fun updateRow(name: String, r: RowData) {
        val i = shown.indexOfFirst { it.title == name }
        if (i < 0 || shown[i].items == r.items) return
        val a = (rowsAdapter.get(i) as? ListRow)?.adapter as? ArrayObjectAdapter ?: return
        a.clear()
        a.addAll(0, r.items)
        shown = shown.toMutableList().also { it[i] = r }
    }

    /** Continue Watching at full size; the rows under it 15% smaller. */
    private fun cardsFor(title: String): CardPresenter =
        if (title == ContinueWatching.TITLE) CardPresenter(continueRow = true) else CardPresenter(shrink = 0.85f)

    /** Takes a row that turned out empty off the screen. */
    private fun removeRow(name: String) {
        val i = shown.indexOfFirst { it.title == name }
        if (i < 0 || shown.size <= 1) return // the last row goes in the final render instead
        rowsAdapter.removeItems(i, 1)
        shown = shown.toMutableList().also { it.removeAt(i) }
    }

    /** One logcat line for each row left off the screen, with why. */
    private fun hidden(row: SectionRow, why: String, mode: Mode) {
        if (mode == Mode.NETWORK) Log.i("PersonalSections", "hidden row '${row.title}' (${row.contentType}): $why")
    }

    private fun showMessage(card: ActionCard) {
        rowsAdapter.clear()
        rowsAdapter.add(messageRow("", card))
    }

    private fun messageRow(header: String, card: ActionCard): ListRow {
        val a = ArrayObjectAdapter(CardPresenter())
        a.add(card)
        return ListRow(HeaderItem(1000L, header), a)
    }

    private fun optionsRow(): ListRow {
        val a = ArrayObjectAdapter(CardPresenter())
        a.add(ActionCard(Action.REFRESH, "Refresh", "Check for new titles"))
        a.add(ActionCard(Action.SETTINGS, "Settings", "Server, sections, size"))
        return ListRow(HeaderItem(2000L, "Options"), a)
    }

    /** Re-draw cards so "x min left" and "Watched" stay current after playback. */
    private fun refreshCards() {
        for (r in 0 until rowsAdapter.size()) {
            val row = rowsAdapter.get(r) as? ListRow ?: continue
            val a = row.adapter as? ArrayObjectAdapter ?: continue
            for (i in 0 until a.size()) a.replace(i, a.get(i))
        }
    }
}
