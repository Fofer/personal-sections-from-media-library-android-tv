package com.fofer.personalsections

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.leanback.app.VerticalGridSupportFragment
import androidx.leanback.widget.ArrayObjectAdapter
import androidx.leanback.widget.FocusHighlight
import androidx.leanback.widget.OnItemViewClickedListener
import androidx.leanback.widget.OnItemViewSelectedListener
import androidx.leanback.widget.TitleViewAdapter
import androidx.leanback.widget.VerticalGridPresenter
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * What a show, season, video group or collection holds, as a grid. A show with more
 * than one season shows season folders first; picking one opens its episodes.
 */
class ContainerActivity : FragmentActivity() {
    // Text size setting.
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(TextScale.wrap(newBase))
    }

    companion object {
        const val EXTRA_ITEM = "item"
        fun start(c: Context, item: LibraryItem) {
            c.startActivity(Intent(c, ContainerActivity::class.java).putExtra(EXTRA_ITEM, item))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val item = intent.libraryItem(EXTRA_ITEM)
        if (item == null) {
            finish()
            return
        }
        setContentView(R.layout.activity_container)
        if (savedInstanceState == null) {
            val f = ContainerFragment()
            f.arguments = Bundle().apply { putSerializable(ContainerFragment.ARG_ITEM, item) }
            supportFragmentManager.beginTransaction().replace(R.id.container, f).commit()
        }
    }
}

class ContainerFragment : VerticalGridSupportFragment() {
    companion object {
        const val ARG_ITEM = "item"
    }

    private val gridAdapter = ArrayObjectAdapter(CardPresenter(inSeason = { ::container.isInitialized && container.kind == Kind.SEASON }))
    private lateinit var container: LibraryItem
    private var shown: List<LibraryItem> = emptyList()
    private var loadedGen = -1
    private var loadedHidden = -1
    private var selected = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        container = requireArguments().libraryItem(ARG_ITEM)!!
        title = if (container.kind == Kind.SEASON) "${container.episodeTitle} · ${container.title}" else container.title
        val posters = container.kind == Kind.COLLECTION && container.collectionType == "movies"
        // Every column is set to exactly one card's width, and the column count is worked out
        // from the screen width minus the grid's own side padding and gaps, so cards can't
        // be squeezed into columns narrower than they are.
        val c = requireContext()
        val cardPx = Format.dp(c, ((if (posters) 200 else 280) * Prefs.cardScale(c)).toInt())
        gridPresenter = FitGridPresenter(cardPx, if (posters) 8 else 6)
        adapter = gridAdapter
        onItemViewClickedListener = OnItemViewClickedListener { _, item, _, _ ->
            when (item) {
                is LibraryItem ->
                    if (item.kind.playable) DetailActivity.start(requireContext(), item)
                    else ContainerActivity.start(requireContext(), item)
                is ActionCard -> when (item.action) {
                    Action.RETRY -> load()
                    Action.HIDE -> askToHide(requireContext(), container) { activity?.finish() }
                    Action.KEEP -> {
                        toggleKeep(requireContext(), container)
                        val i = gridAdapter.indexOf(item)
                        if (i >= 0) gridAdapter.replace(i, keepCard())
                    }
                    else -> Unit
                }
            }
        }
        setOnItemViewSelectedListener(OnItemViewSelectedListener { _, item, _, _ ->
            val i = gridAdapter.indexOf(item)
            if (i >= 0) selected = i
        })
        gridAdapter.add(ActionCard(Action.NONE, "Loading…", "One moment"))
    }

    /** The show whose episodes this screen lists, or "" when it isn't an episode list. */
    private val showId: String
        get() = when (container.kind) {
            Kind.SHOW -> container.id
            Kind.SEASON -> container.parentId
            else -> ""
        }

    /**
     * A show's episodes become season folders when there's more than one season. Episodes
     * and folders follow the show's order (oldest or newest first).
     */
    private suspend fun contents(mode: Mode): List<LibraryItem> {
        val c = requireContext()
        // Titles hidden by hand stay out, and so do episodes or videos of a hidden show or
        // group (in a collection). Watched episodes stay in, so a show can be rewatched.
        val hand = Hidden.handList(c).mapTo(HashSet(), Hidden::key)
        val list = Repo.children(c, container, mode).filter { Hidden.key(it) !in hand && !Hidden.inHidden(it, hand) }
        val newest = Prefs.newestFirst(c, showId)
        return when (container.kind) {
            Kind.SHOW -> Seasons.folders(container, list)?.let { EpisodeOrder.folders(it, newest) }
                ?: EpisodeOrder.episodes(list, newest)
            Kind.SEASON -> EpisodeOrder.episodes(list, newest)
            else -> list
        }
    }

    /**
     * Hide and Always show for the show, season, video group or collection itself sit as
     * cards after everything else, so the title bar keeps room for the title.
     */
    private fun keepCard(): ActionCard =
        if (Hidden.isKept(requireContext(), container)) ActionCard(Action.KEEP, "Always show is on", "Select to turn it off")
        else ActionCard(Action.KEEP, "Always show", "Stays here even after it's been watched")

    private fun pageCards(): List<ActionCard> {
        val (name, detail) = when (container.kind) {
            Kind.SHOW -> "Hide this show" to "And its episodes, on this TV"
            Kind.SEASON -> "Hide this season" to "And its episodes, on this TV"
            Kind.GROUP -> "Hide this video group" to "And its videos, on this TV"
            else -> "Hide this collection" to "On this TV only"
        }
        val hide = ActionCard(Action.HIDE, name, detail)
        return if (container.kind == Kind.COLLECTION) listOf(hide) else listOf(keepCard(), hide)
    }

    /** The order button sits in the title bar, so Up from the first row reaches it. */
    override fun onInflateTitleView(inflater: LayoutInflater, parent: ViewGroup, savedInstanceState: Bundle?): View =
        OrderTitleView(parent.context)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val bar = titleView as? OrderTitleView ?: return
        if (showId.isBlank()) {
            bar.button.visibility = View.GONE
            return
        }
        bar.button.visibility = View.VISIBLE
        bar.button.text = EpisodeOrder.label(Prefs.newestFirst(requireContext(), showId))
        bar.button.setOnClickListener { flipOrder(bar) }
    }

    /** Flips this show's order, remembers it for the show, and redraws from the top. */
    private fun flipOrder(bar: OrderTitleView) {
        val c = requireContext()
        val newest = !Prefs.newestFirst(c, showId)
        Prefs.setNewestFirst(c, showId, newest)
        bar.button.text = EpisodeOrder.label(newest)
        lifecycleScope.launch {
            val items = try {
                contents(Mode.CACHED_ONLY)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                try { contents(Mode.NETWORK) } catch (e: CancellationException) { throw e } catch (_: Exception) { return@launch }
            }
            shown = emptyList()
            selected = 0
            show(items)
            setSelectedPosition(0)
        }
    }

    /** A title hidden from the press-and-hold menu leaves the grid at once. */
    private val onChange: () -> Unit = { if (isResumed && Hidden.version != loadedHidden) redrawHidden() }

    private fun redrawHidden() {
        loadedHidden = Hidden.version
        lifecycleScope.launch {
            try { show(contents(Mode.CACHED_ONLY)) } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        }
    }

    override fun onPause() {
        Changes.remove(onChange)
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        Changes.add(onChange)
        if (App.foregroundGen != loadedGen) {
            loadedGen = App.foregroundGen
            loadedHidden = Hidden.version
            load()
        } else if (Hidden.version != loadedHidden) {
            // An episode was hidden on its detail page: redraw without it.
            redrawHidden()
        } else {
            for (i in 0 until gridAdapter.size()) {
                val x = gridAdapter.get(i)
                // The Always show card may have changed on a title's own page.
                gridAdapter.replace(i, if (x is ActionCard && x.action == Action.KEEP) keepCard() else x)
            }
        }
    }

    private fun show(items: List<LibraryItem>) {
        if (shown.isNotEmpty() && items == shown) {
            // Same titles: redraw them in place, so a reset or an Always show pin shows.
            for (i in 0 until gridAdapter.size()) gridAdapter.replace(i, gridAdapter.get(i))
            return
        }
        val keep = if (shown.isNotEmpty()) selected.coerceAtMost((items.size - 1).coerceAtLeast(0)) else 0
        gridAdapter.clear()
        if (items.isEmpty()) gridAdapter.add(ActionCard(Action.NONE, "Nothing here yet", ""))
        else gridAdapter.addAll(0, items)
        gridAdapter.addAll(gridAdapter.size(), pageCards())
        shown = items
        if (keep > 0) setSelectedPosition(keep)
    }

    private fun load() {
        lifecycleScope.launch {
            val c = requireContext()
            if (shown.isEmpty()) {
                try {
                    show(contents(Mode.CACHED_ONLY))
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
            try {
                show(contents(Mode.NETWORK))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("PersonalSections", "children failed", e)
                if (shown.isEmpty()) {
                    gridAdapter.clear()
                    gridAdapter.add(ActionCard(Action.RETRY, "Try again", Errors.friendly(c, e)))
                }
            }
        }
    }
}

/**
 * Title bar for the grid screens: a small order button on the left (hidden where there are
 * no episodes), then the screen's title. Leanback sends Up from the first row here. Hide and
 * Always show are cards at the end of the grid instead, so the title has room.
 */
class OrderTitleView(c: Context) : LinearLayout(c), TitleViewAdapter.Provider {
    val button = Button(c, null, 0, R.style.CompactButton)
    private val titleText = TextView(c)

    private val titleAdapter = object : TitleViewAdapter() {
        override fun getSearchAffordanceView(): View = button
        override fun setTitle(titleText: CharSequence?) {
            this@OrderTitleView.titleText.text = titleText
        }
        override fun updateComponentsVisibility(flags: Int) {}
    }

    init {
        id = androidx.leanback.R.id.browse_title_group
        layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT)
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(Format.dp(c, 48), Format.dp(c, 20), Format.dp(c, 48), Format.dp(c, 8))
        button.visibility = View.GONE
        addView(button)
        titleText.setTextColor(0xFFFFFFFF.toInt())
        titleText.textSize = 22f
        titleText.maxLines = 1
        titleText.ellipsize = TextUtils.TruncateAt.END
        titleText.gravity = Gravity.END
        titleText.layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = Format.dp(c, 24) }
        addView(titleText)
    }

    override fun getTitleViewAdapter(): TitleViewAdapter = titleAdapter
}

/**
 * A vertical grid whose columns are exactly [cardPx] wide. The column count comes from the
 * screen width, the grid's side padding and the gap between cards. Logs what it measured
 * (tag PersonalSections) so a layout problem can be read with adb logcat.
 */
class FitGridPresenter(private val cardPx: Int, private val maxColumns: Int) :
    VerticalGridPresenter(FocusHighlight.ZOOM_FACTOR_MEDIUM) {

    init {
        numberOfColumns = 1
    }

    override fun initializeGridViewHolder(vh: VerticalGridPresenter.ViewHolder) {
        super.initializeGridViewHolder(vh)
        val grid = vh.gridView
        val c = grid.context
        val gap = grid.horizontalSpacing.coerceAtLeast(Format.dp(c, 12))
        grid.horizontalSpacing = gap
        val screen = c.resources.displayMetrics.widthPixels
        val n = Columns.fit(screen, cardPx, grid.paddingLeft + grid.paddingRight, gap, maxColumns)
        numberOfColumns = n
        grid.setNumColumns(n)
        grid.setColumnWidth(cardPx)
        var logged = false
        grid.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            if (logged || grid.childCount == 0) return@addOnLayoutChangeListener
            logged = true
            val child = grid.getChildAt(0)
            Log.i("PersonalSections", "grid screen=$screen gridW=${v.width} padL=${grid.paddingLeft} " +
                "padR=${grid.paddingRight} gap=$gap cols=$n cardPx=$cardPx firstCardW=${child.width} " +
                "density=${c.resources.displayMetrics.density}")
        }
    }
}
