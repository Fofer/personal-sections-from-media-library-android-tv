package com.fofer.personalsections

import android.app.AlertDialog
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
import androidx.leanback.widget.OnItemViewClickedListener
import androidx.leanback.widget.OnItemViewSelectedListener
import androidx.leanback.widget.TitleViewAdapter
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Every title in one home row, as a grid, with Search, Sort and Filter at the top right.
 * The sort and filter are remembered for the row. Back returns to home where it was.
 */
class SeeAllActivity : FragmentActivity() {
    // Text size setting.
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(TextScale.wrap(newBase))
    }

    companion object {
        const val EXTRA_CARD = "card"
        fun start(c: Context, card: SeeAllCard) {
            c.startActivity(Intent(c, SeeAllActivity::class.java).putExtra(EXTRA_CARD, CardArgs(card.row, card.name)))
        }
    }

    /** What the page needs, passed in the intent. */
    data class CardArgs(val row: SectionRow, val name: String) : java.io.Serializable

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        val args = intent.getSerializableExtra(EXTRA_CARD) as? CardArgs
        if (args == null) {
            finish()
            return
        }
        setContentView(R.layout.activity_container)
        if (savedInstanceState == null) {
            val f = SeeAllFragment()
            f.arguments = Bundle().apply { putSerializable(SeeAllFragment.ARG, args) }
            supportFragmentManager.beginTransaction().replace(R.id.container, f).commit()
        }
    }
}

class SeeAllFragment : VerticalGridSupportFragment() {
    companion object {
        const val ARG = "args"
    }

    private val gridAdapter = ArrayObjectAdapter(CardPresenter())
    private lateinit var args: SeeAllActivity.CardArgs
    private lateinit var prefKey: String
    /** Every title in the row, in the row's own order. */
    private var all: List<LibraryItem> = emptyList()
    private var shown: List<LibraryItem> = emptyList()
    private var sort = SeeAll.Sort.ADDED_SECTION
    private var filter = SeeAll.ALL
    private var loadedGen = -1
    private var selected = 0
    private var applyJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        args = requireArguments().getSerializable(ARG) as SeeAllActivity.CardArgs
        val c = requireContext()
        prefKey = SeeAll.prefKey(args.name, args.row)
        sort = SeeAll.Sort.of(Prefs.seeAllSort(c, prefKey))
        filter = Prefs.seeAllFilter(c, prefKey).ifBlank { SeeAll.ALL }
        title = args.name
        // Same fit-to-width columns as the season grid: posters for movie rows, wide cards otherwise.
        val posters = args.row.contentType == "movies" || args.row.contentType == "movie_collections"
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
                    Action.NONE -> if (filter != SeeAll.ALL) setChoice(sort, SeeAll.ALL)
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

    override fun onInflateTitleView(inflater: LayoutInflater, parent: ViewGroup, savedInstanceState: Bundle?): View =
        SeeAllTitleView(parent.context)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val bar = titleView as? SeeAllTitleView ?: return
        bar.search.setOnClickListener { SearchActivity.start(requireContext(), args.row, args.name) }
        bar.sort.setOnClickListener { pickSort() }
        bar.filter.setOnClickListener { pickFilter() }
        showLabels()
    }

    private fun showLabels() {
        val bar = titleView as? SeeAllTitleView ?: return
        bar.sort.text = "Sort: ${sort.label}"
        val f = SeeAll.filters(all).firstOrNull { it.first == filter }?.second ?: "All"
        bar.filter.text = "Filter: $f"
        val count = if (filter == SeeAll.ALL || all.isEmpty()) "${all.size}" else "${shown.size} of ${all.size}"
        title = if (all.isEmpty()) args.name else "${args.name} · $count"
    }

    private fun pickSort() {
        val c = requireContext()
        val options = SeeAll.sorts(all)
        AlertDialog.Builder(c)
            .setTitle("Sort by")
            .setSingleChoiceItems(options.map { it.label }.toTypedArray(), options.indexOf(sort).coerceAtLeast(0)) { d, which ->
                d.dismiss()
                setChoice(options[which], filter)
            }
            .show()
    }

    private fun pickFilter() {
        val c = requireContext()
        val options = SeeAll.filters(all)
        AlertDialog.Builder(c)
            .setTitle("Show")
            .setSingleChoiceItems(options.map { it.second }.toTypedArray(), options.indexOfFirst { it.first == filter }.coerceAtLeast(0)) { d, which ->
                d.dismiss()
                setChoice(sort, options[which].first)
            }
            .show()
    }

    /** Saves the choice for this row and redraws from the top. */
    private fun setChoice(s: SeeAll.Sort, f: String) {
        sort = s
        filter = f
        Prefs.setSeeAll(requireContext(), prefKey, s.id, f)
        shown = emptyList()
        selected = 0
        redraw(top = true)
    }

    /** Sorts and filters off the main thread, then fills the grid. */
    private fun redraw(top: Boolean = false) {
        val c = requireContext()
        val items = all
        applyJob?.cancel()
        applyJob = lifecycleScope.launch {
            val f = SeeAll.validFilter(filter, items)
            val list = withContext(Dispatchers.Default) {
                SeeAll.apply(items, sort, f, { Progress.watched(c, it) }, { Progress.canResume(c, it) }, { FirstSeen.get(c, it) })
            }
            filter = f
            show(list)
            if (top) setSelectedPosition(0)
            showLabels()
        }
    }

    /** A title hidden from the press-and-hold menu leaves the grid at once. */
    private val onChange: () -> Unit = {
        if (isResumed) {
            dropHidden()
            // An Always show pin or a reset shows at once.
            for (i in 0 until gridAdapter.size()) gridAdapter.replace(i, gridAdapter.get(i))
        }
    }

    override fun onPause() {
        Changes.remove(onChange)
        super.onPause()
    }

    private fun dropHidden() {
        val left = all.filterNot(Hidden.filter(requireContext()))
        if (left.size != all.size) {
            all = left
            redraw()
        }
    }

    override fun onResume() {
        super.onResume()
        Changes.add(onChange)
        if (App.foregroundGen != loadedGen) {
            loadedGen = App.foregroundGen
            load()
        } else {
            // A title hidden on its detail page (or now watched, with Hide watched titles on) leaves the grid.
            dropHidden()
            // Back from playback: redraw cards so "x min left" and "Watched" stay current.
            for (i in 0 until gridAdapter.size()) gridAdapter.replace(i, gridAdapter.get(i))
        }
    }

    private fun show(items: List<LibraryItem>) {
        if (shown.isNotEmpty() && items == shown) return
        val keep = if (shown.isNotEmpty()) selected.coerceAtMost((items.size - 1).coerceAtLeast(0)) else 0
        gridAdapter.clear()
        if (items.isEmpty()) {
            gridAdapter.add(
                if (all.isNotEmpty()) ActionCard(Action.NONE, "Nothing matches this filter", "Press to show all")
                else ActionCard(Action.NONE, "Nothing here yet", "")
            )
        } else {
            gridAdapter.addAll(0, items)
        }
        shown = items
        if (keep > 0) setSelectedPosition(keep)
    }

    private fun load() {
        lifecycleScope.launch {
            val c = requireContext()
            if (all.isEmpty()) {
                try {
                    Repo.rowItems(c, args.row, Mode.CACHED_ONLY, full = true)?.let { all = it.items; redraw() }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
            try {
                val r = Repo.rowItems(c, args.row, Mode.NETWORK, full = true)
                if (r != null && r.items != all) {
                    all = r.items
                    redraw()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("PersonalSections", "see all ${args.name} failed", e)
                if (all.isEmpty()) {
                    gridAdapter.clear()
                    gridAdapter.add(ActionCard(Action.RETRY, "Try again", Errors.friendly(c, e)))
                }
            }
        }
    }
}

/**
 * Title bar for See all: the row's name on the left, then Search, Sort and Filter on the right.
 * Leanback sends Up from the first row of the grid here.
 */
class SeeAllTitleView(c: Context) : LinearLayout(c), TitleViewAdapter.Provider {
    private val titleText = TextView(c)
    val search = Button(c, null, 0, R.style.CompactButton)
    val sort = Button(c, null, 0, R.style.CompactButton)
    val filter = Button(c, null, 0, R.style.CompactButton)

    private val titleAdapter = object : TitleViewAdapter() {
        override fun getSearchAffordanceView(): View = search
        override fun setTitle(titleText: CharSequence?) {
            this@SeeAllTitleView.titleText.text = titleText
        }
        override fun updateComponentsVisibility(flags: Int) {}
    }

    init {
        id = androidx.leanback.R.id.browse_title_group
        layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT)
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(Format.dp(c, 48), Format.dp(c, 20), Format.dp(c, 48), Format.dp(c, 8))
        titleText.setTextColor(0xFFFFFFFF.toInt())
        titleText.textSize = 22f
        titleText.maxLines = 1
        titleText.ellipsize = TextUtils.TruncateAt.END
        titleText.layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        addView(titleText)
        search.text = "Search"
        for ((i, b) in listOf(search, sort, filter).withIndex()) {
            b.layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                if (i > 0) marginStart = Format.dp(c, 12) else marginStart = Format.dp(c, 24)
            }
            addView(b)
        }
    }

    override fun getTitleViewAdapter(): TitleViewAdapter = titleAdapter
}
