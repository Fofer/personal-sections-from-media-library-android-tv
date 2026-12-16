package com.fofer.personalsections

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.leanback.app.RowsSupportFragment
import androidx.leanback.widget.ArrayObjectAdapter
import androidx.leanback.widget.FocusHighlight
import androidx.leanback.widget.HeaderItem
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.ListRowPresenter
import androidx.leanback.widget.OnItemViewClickedListener
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Search inside the chosen Personal Sections, or inside one row when opened from its See all
 * page. The titles are read once when the page opens (from the copy saved on the TV, or the
 * server if nothing is saved); typing only filters that list, so no request is made per letter.
 * Results come in rows: Movies, Shows, Episodes, Videos, Collections.
 */
class SearchActivity : FragmentActivity() {
    // Text size setting.
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(TextScale.wrap(newBase))
    }

    companion object {
        private const val EXTRA_ROW = "row"
        private const val EXTRA_NAME = "name"

        /** [row] null: every row of the chosen sections. */
        fun start(c: Context, row: SectionRow?, name: String) {
            val i = Intent(c, SearchActivity::class.java).putExtra(EXTRA_NAME, name)
            if (row != null) i.putExtra(EXTRA_ROW, row)
            c.startActivity(i)
        }
    }

    private lateinit var input: EditText
    private val rowsAdapter = ArrayObjectAdapter(ListRowPresenter(FocusHighlight.ZOOM_FACTOR_MEDIUM))
    private var row: SectionRow? = null
    private var pool: List<LibraryItem> = emptyList()
    private var loaded = false
    private var typingJob: Job? = null

    /** A title hidden from the press-and-hold menu leaves the results at once. */
    private val onChange: () -> Unit = { dropHidden() }

    private fun dropHidden() {
        if (!loaded) return
        val left = pool.filterNot(Hidden.filter(this))
        if (left.size != pool.size) {
            pool = left
            search(delayMs = 0)
        }
    }

    override fun onPause() {
        Changes.remove(onChange)
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        Changes.add(onChange)
        // A title hidden on its detail page leaves the results on the way back.
        dropHidden()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        row = intent.getSerializableExtra(EXTRA_ROW) as? SectionRow
        val name = intent.getStringExtra(EXTRA_NAME).orEmpty()
        val where = if (row != null) name else Prefs.sectionTitle(this).ifBlank { "these sections" }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@SearchActivity, R.color.screen_bg))
            setPadding(Format.dp(this@SearchActivity, 48), Format.dp(this@SearchActivity, 24), Format.dp(this@SearchActivity, 24), 0)
        }
        input = EditText(this).apply {
            hint = "Search $where"
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(ContextCompat.getColor(this@SearchActivity, R.color.info_text))
            textSize = 22f
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setCompoundDrawablesRelativeWithIntrinsicBounds(android.R.drawable.ic_menu_search, 0, 0, 0)
            compoundDrawablePadding = Format.dp(this@SearchActivity, 12)
        }
        root.addView(input, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val holder = FrameLayout(this).apply { id = View.generateViewId() }
        root.addView(holder, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        val rows = RowsSupportFragment()
        rows.adapter = rowsAdapter
        rows.onItemViewClickedListener = OnItemViewClickedListener { _, item, _, _ ->
            if (item is LibraryItem) {
                if (item.kind.playable) DetailActivity.start(this, item) else ContainerActivity.start(this, item)
            }
        }
        supportFragmentManager.beginTransaction().replace(holder.id, rows).commit()

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = search(delayMs = 200)
        })
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                search(delayMs = 0)
                getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(input.windowToken, 0)
                if (rowsAdapter.size() > 0) rows.view?.requestFocus()
                true
            } else false
        }
        message("Type to search", "Titles, shows, episodes and cast")
        input.requestFocus()
        loadPool()
    }

    /** Reads every title once: the saved copy first, the server only if nothing is saved. */
    private fun loadPool() {
        lifecycleScope.launch {
            pool = try {
                gather(Mode.CACHED_ONLY).ifEmpty { gather(Mode.NETWORK) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                try { gather(Mode.NETWORK) } catch (e2: CancellationException) { throw e2 } catch (_: Exception) { emptyList() }
            }
            loaded = true
            if (pool.isEmpty()) message("Couldn't read the titles", "Go back and try again")
            else search(delayMs = 0)
        }
    }

    private suspend fun gather(mode: Mode): List<LibraryItem> {
        val c = this
        val rows = row?.let { listOf(it) }
            ?: Repo.selectedSections(c, mode).flatMap { RowSupport.contentRows(it) }
        val all = ArrayList<LibraryItem>()
        for (r in rows) {
            try {
                Repo.rowItems(c, r, mode, full = true)?.let { all += it.items }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // A row that can't be read (not saved yet, online playlist) is skipped.
            }
        }
        return Search.distinct(all)
    }

    private fun search(delayMs: Long) {
        typingJob?.cancel()
        typingJob = lifecycleScope.launch {
            if (delayMs > 0) delay(delayMs)
            val q = input.text.toString()
            if (Search.words(q).isEmpty()) {
                message("Type to search", "Titles, shows, episodes and cast")
                return@launch
            }
            if (!loaded) {
                message("Loading…", "One moment")
                return@launch
            }
            val groups = withContext(Dispatchers.Default) { Search.grouped(pool, q) }
            rowsAdapter.clear()
            if (groups.isEmpty()) {
                message("No matches", "Try fewer or different words")
                return@launch
            }
            groups.forEachIndexed { i, (title, items) ->
                val a = ArrayObjectAdapter(CardPresenter())
                a.addAll(0, items)
                rowsAdapter.add(ListRow(HeaderItem(i.toLong(), "$title (${items.size})"), a))
            }
        }
    }

    private fun message(title: String, detail: String) {
        rowsAdapter.clear()
        val a = ArrayObjectAdapter(CardPresenter())
        a.add(ActionCard(Action.NONE, title, detail))
        rowsAdapter.add(ListRow(HeaderItem(9000L, ""), a))
    }
}
