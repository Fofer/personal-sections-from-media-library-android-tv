package com.fofer.personalsections

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Poster size, server address, then a checklist of the server's Personal Sections.
 * Tick as many as you like (at least one). Each tick is saved at once, so home reloads
 * when you go back.
 */
class SetupActivity : FragmentActivity() {
    // Text size setting.
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(TextScale.wrap(newBase))
    }


    private lateinit var server: EditText
    private lateinit var find: Button
    private lateinit var status: TextView
    private lateinit var list: LinearLayout
    private lateinit var done: Button
    private var job: Job? = null
    private var firstRun = false
    private var sections: List<Section> = emptyList()
    private var address = ""
    private var picked: List<String> = emptyList()
    private val rows = HashMap<String, CheckBox>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_setup)
        server = findViewById(R.id.server)
        find = findViewById(R.id.find)
        status = findViewById(R.id.status)
        list = findViewById(R.id.sections)
        done = findViewById(R.id.done)
        firstRun = !Prefs.isSetUp(this)
        if (firstRun) {
            findViewById<TextView>(R.id.heading).text = "Welcome"
            done.text = "Continue"
        }
        done.setOnClickListener { finishSetup() }

        val sizeButtons: List<Button> = listOf(R.id.size_small, R.id.size_medium, R.id.size_large).map { findViewById<Button>(it) }
        fun showSize() {
            val current = Prefs.cardSize(this)
            sizeButtons.forEachIndexed { i, b ->
                b.text = (if (i == current) "✓ " else "") + Prefs.CARD_SIZE_NAMES[i]
            }
        }
        sizeButtons.forEachIndexed { i, b ->
            b.setOnClickListener {
                Prefs.setCardSize(this, i)
                showSize()
            }
        }
        showSize()

        // Default episode order; a show flipped on its own screen keeps its own order.
        val orderButtons = listOf(findViewById<Button>(R.id.order_oldest), findViewById<Button>(R.id.order_newest))
        fun showOrder() {
            val newest = Prefs.newestFirstDefault(this)
            orderButtons.forEachIndexed { i, b ->
                b.text = (if ((i == 1) == newest) "✓ " else "") + EpisodeOrder.label(i == 1)
            }
        }
        orderButtons.forEachIndexed { i, b ->
            b.setOnClickListener {
                Prefs.setNewestFirstDefault(this, i == 1)
                showOrder()
            }
        }
        showOrder()

        // Text size: the screen redraws at once so the change shows.
        val textButtons = listOf(R.id.text_small, R.id.text_medium, R.id.text_large).map { findViewById<Button>(it) }
        val textNow = Prefs.textSize(this)
        textButtons.forEachIndexed { i, b ->
            b.text = (if (i == textNow) "✓ " else "") + Prefs.TEXT_SIZE_NAMES[i]
            b.setOnClickListener {
                if (i != Prefs.textSize(this)) {
                    Prefs.setTextSize(this, i)
                    recreate()
                }
            }
        }

        // Resume progress: shared with the server, or this TV's own.
        val resumeButtons = listOf(findViewById<Button>(R.id.resume_shared), findViewById<Button>(R.id.resume_device))
        val resumeHint = findViewById<TextView>(R.id.resume_hint)
        fun showResume() {
            val device = Prefs.resumeMode(this) == Prefs.RESUME_DEVICE
            resumeButtons[0].text = (if (!device) "✓ " else "") + "Shared with Channels"
            resumeButtons[1].text = (if (device) "✓ " else "") + "This TV only"
            resumeHint.text = if (device) {
                "Resume points, Watched marks and Continue Watching come only from what's watched on this TV. Viewing on other Channels apps doesn't show here."
            } else {
                "Resume points and Watched marks from your Channels server show here, newest wins. What's watched on this TV is sent back too, so other Channels apps pick up from the same spot."
            }
        }
        resumeButtons.forEachIndexed { i, b ->
            b.setOnClickListener {
                Prefs.setResumeMode(this, if (i == 1) Prefs.RESUME_DEVICE else Prefs.RESUME_SHARED)
                showResume()
            }
        }
        showResume()

        // Caption size: takes effect the next time a video starts.
        val captionButtons = listOf(R.id.caption_small, R.id.caption_medium, R.id.caption_large).map { findViewById<Button>(it) }
        fun showCaptionSize() {
            val now = Prefs.captionSize(this)
            captionButtons.forEachIndexed { i, b -> b.text = (if (i == now) "✓ " else "") + Prefs.CAPTION_SIZE_NAMES[i] }
        }
        captionButtons.forEachIndexed { i, b ->
            b.setOnClickListener {
                Prefs.setCaptionSize(this, i)
                showCaptionSize()
            }
        }
        showCaptionSize()

        val captions = findViewById<CheckBox>(R.id.captions_on)
        captions.isChecked = Prefs.captionsOn(this)
        captions.setOnCheckedChangeListener { _, on -> Prefs.setCaptionsOn(this, on) }
        val autoNext = findViewById<CheckBox>(R.id.auto_next)
        autoNext.isChecked = Prefs.autoNext(this)
        autoNext.setOnCheckedChangeListener { _, on -> Prefs.setAutoNext(this, on) }
        val scrollTitles = findViewById<CheckBox>(R.id.scroll_titles)
        scrollTitles.isChecked = Prefs.scrollTitles(this)
        scrollTitles.setOnCheckedChangeListener { _, on -> Prefs.setScrollTitles(this, on) }
        // Clock: on or off, 12 or 24 hour, and AM/PM (12-hour only).
        val showClock = findViewById<CheckBox>(R.id.show_clock)
        val clock12 = findViewById<Button>(R.id.clock_12)
        val clock24 = findViewById<Button>(R.id.clock_24)
        val amPm = findViewById<CheckBox>(R.id.clock_am_pm)
        fun showClockFormat() {
            val is24 = Prefs.clock24(this)
            clock12.text = (if (!is24) "✓ " else "") + "12-hour"
            clock24.text = (if (is24) "✓ " else "") + "24-hour"
            amPm.isEnabled = !is24
            amPm.alpha = if (is24) 0.4f else 1f
            ScreenClock.attach(this)
        }
        showClock.isChecked = Prefs.showClock(this)
        showClock.setOnCheckedChangeListener { _, on -> Prefs.setShowClock(this, on); showClockFormat() }
        clock12.setOnClickListener { Prefs.setClock24(this, false); showClockFormat() }
        clock24.setOnClickListener { Prefs.setClock24(this, true); showClockFormat() }
        amPm.isChecked = Prefs.clockAmPm(this)
        amPm.setOnCheckedChangeListener { _, on -> Prefs.setClockAmPm(this, on); showClockFormat() }
        showClockFormat()
        val endsAt = findViewById<CheckBox>(R.id.show_ends_at)
        endsAt.isChecked = Prefs.showEndsAt(this)
        endsAt.setOnCheckedChangeListener { _, on -> Prefs.setShowEndsAt(this, on) }
        val continueRow = findViewById<CheckBox>(R.id.show_continue_row)
        continueRow.isChecked = Prefs.showContinueRow(this)
        continueRow.setOnCheckedChangeListener { _, on -> Prefs.setShowContinueRow(this, on) }
        val justAddedRow = findViewById<CheckBox>(R.id.show_just_added_row)
        justAddedRow.isChecked = Prefs.showJustAddedRow(this)
        // Just Added keeps only matters while the Just Added row is on, so it fades when off.
        val daysRow = findViewById<View>(R.id.just_added_days_row)
        fun showDaysEnabled(on: Boolean) {
            daysRow.alpha = if (on) 1f else 0.4f
            listOf(R.id.just_added_3, R.id.just_added_7, R.id.just_added_14, R.id.just_added_30)
                .forEach { findViewById<View>(it).isEnabled = on }
        }
        justAddedRow.setOnCheckedChangeListener { _, on -> Prefs.setShowJustAddedRow(this, on); showDaysEnabled(on) }
        showDaysEnabled(justAddedRow.isChecked)
        val favoritesRow = findViewById<CheckBox>(R.id.show_favorites_row)
        favoritesRow.isChecked = Prefs.showFavoritesRow(this)
        favoritesRow.setOnCheckedChangeListener { _, on -> Prefs.setShowFavoritesRow(this, on) }
        // How long a title stays on Just Added.
        val dayButtons = listOf(R.id.just_added_3, R.id.just_added_7, R.id.just_added_14, R.id.just_added_30).map { findViewById<Button>(it) }
        fun showDays() {
            val now = Prefs.justAddedDays(this)
            dayButtons.forEachIndexed { i, b ->
                val d = Prefs.JUST_ADDED_DAYS[i]
                b.text = (if (d == now) "✓ " else "") + "$d days"
            }
        }
        dayButtons.forEachIndexed { i, b ->
            b.setOnClickListener {
                Prefs.setJustAddedDays(this, Prefs.JUST_ADDED_DAYS[i])
                showDays()
            }
        }
        showDays()
        val dateInSection = findViewById<CheckBox>(R.id.show_date_in_section)
        dateInSection.isChecked = Prefs.showDateInSection(this)
        dateInSection.setOnCheckedChangeListener { _, on -> Prefs.setShowDateInSection(this, on) }
        val dateAdded = findViewById<CheckBox>(R.id.show_date_added)
        dateAdded.isChecked = Prefs.showDateAdded(this)
        dateAdded.setOnCheckedChangeListener { _, on -> Prefs.setShowDateAdded(this, on) }
        val lastWatched = findViewById<CheckBox>(R.id.show_last_watched)
        lastWatched.isChecked = Prefs.showLastWatched(this)
        lastWatched.setOnCheckedChangeListener { _, on -> Prefs.setShowLastWatched(this, on) }
        val hideWatched = findViewById<CheckBox>(R.id.hide_watched)
        hideWatched.isChecked = Prefs.hideWatched(this)
        hideWatched.setOnCheckedChangeListener { _, on -> Prefs.setHideWatched(this, on) }
        findViewById<Button>(R.id.hidden_titles).setOnClickListener {
            startActivity(Intent(this, HiddenActivity::class.java))
        }

        // Tailscale: offered only when the Tailscale app is on this TV.
        if (Reach.tailscaleInstalled(this)) {
            findViewById<View>(R.id.tailscale_row).visibility = View.VISIBLE
            findViewById<View>(R.id.tailscale_hint).visibility = View.VISIBLE
            val auto = findViewById<CheckBox>(R.id.auto_tailscale)
            auto.isChecked = Prefs.autoTailscale(this)
            auto.setOnCheckedChangeListener { _, on ->
                Prefs.setAutoTailscale(this, on)
                if (on) Reach.startIfNeeded(this)
            }
        }

        server.setText(Prefs.server(this))
        find.setOnClickListener { findSections() }
        server.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                findSections()
                true
            } else false
        }

        if (Prefs.server(this).isNotEmpty()) findSections() else server.requestFocus()
    }

    private fun findSections() {
        val typed = Prefs.normalizeServer(server.text.toString())
        if (typed.isEmpty()) {
            status.text = "Type the address of your server first."
            status.visibility = View.VISIBLE
            server.requestFocus()
            return
        }
        server.setText(typed)
        list.removeAllViews()
        rows.clear()
        done.visibility = View.GONE
        status.text = "Looking for Personal Sections on $typed…"
        status.visibility = View.VISIBLE
        job?.cancel()
        job = lifecycleScope.launch {
            try {
                val found = Repo.sections(this@SetupActivity, typed, Mode.NETWORK)
                showSections(typed, found)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status.text = Errors.friendly(this@SetupActivity, e, typed)
                find.requestFocus()
            }
        }
    }

    private fun showSections(addr: String, all: List<Section>) {
        list.removeAllViews()
        rows.clear()
        address = addr
        // Only sections with at least one movie, show or video row are offered.
        val found = all.filter { RowSupport.hasContent(it) }
        sections = found
        if (found.isEmpty()) {
            status.text = if (all.isEmpty())
                "This server has no Personal Sections yet. Make one on the server, then press Find sections again."
            else
                "None of this server's Personal Sections have movies, TV shows or videos. Button rows aren't supported."
            find.requestFocus()
            return
        }
        val order = found.map { it.id }
        // Same server: keep what was ticked before (minus any section that's gone).
        picked = if (addr == Prefs.server(this)) SectionPicks.sortedBy(Prefs.sectionIds(this), order) else emptyList()
        if (picked.isNotEmpty() && picked != Prefs.sectionIds(this)) save()
        var first: View? = null
        for (s in found) {
            val row = sectionRow(s)
            list.addView(row)
            if (first == null) first = row
        }
        showCount()
        done.visibility = View.VISIBLE
        if (picked.isEmpty()) {
            // Setting up: nothing chosen yet, so start on the sections to pick from.
            first?.requestFocus()
        } else {
            // Opening Settings again: start at the top of the page, like any settings screen.
            findViewById<View>(R.id.show_continue_row)?.requestFocus()
            (findViewById<View>(R.id.heading)?.parent?.parent as? android.widget.ScrollView)?.post {
                (findViewById<View>(R.id.heading)?.parent?.parent as? android.widget.ScrollView)?.scrollTo(0, 0)
            }
        }
    }

    /**
     * One compact row: a check box, the section's name and how many video rows it has, and on
     * the right a note when some of its rows (buttons and the like) won't be shown.
     */
    private fun sectionRow(s: Section): View {
        val textColors: ColorStateList? = ContextCompat.getColorStateList(this, R.color.big_button_text)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(this@SetupActivity, R.drawable.big_button_bg)
            isFocusable = true
            isClickable = true
            minimumHeight = Format.dp(this@SetupActivity, 44)
            setPadding(Format.dp(this@SetupActivity, 12), 0, Format.dp(this@SetupActivity, 20), 0)
        }
        val box = CheckBox(this).apply {
            isFocusable = false
            isClickable = false
            isDuplicateParentStateEnabled = true
            buttonTintList = textColors
            isChecked = s.id in picked
        }
        val label = TextView(this).apply {
            val n = RowSupport.contentRows(s).size
            val count = if (n == 1) "1 row" else "$n rows"
            text = "${Format.sectionIcon(s.icon)}  ${s.title.ifBlank { "Section ${s.id}" }}  ·  $count"
            textSize = 17f
            setTextColor(textColors)
            isDuplicateParentStateEnabled = true
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(Format.dp(this@SetupActivity, 8), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        row.addView(box)
        row.addView(label)
        RowSupport.note(s)?.let { note ->
            row.addView(TextView(this).apply {
                text = note
                textSize = 14f
                setTextColor(textColors)
                isDuplicateParentStateEnabled = true
                alpha = 0.75f
                maxLines = 1
                setPadding(Format.dp(this@SetupActivity, 16), 0, 0, 0)
            })
        }
        row.setOnClickListener { toggle(s.id) }
        rows[s.id] = box
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.topMargin = Format.dp(this, 6)
        row.layoutParams = lp
        return row
    }

    private fun toggle(id: String) {
        val r = SectionPicks.toggle(picked, id, sections.map { it.id })
        if (r.note != null) {
            Toast.makeText(this, r.note, Toast.LENGTH_SHORT).show()
            return
        }
        picked = r.picked
        for ((sid, box) in rows) box.isChecked = sid in picked
        save()
        showCount()
    }

    /** Saves the ticks right away and empties the saved copy, so home loads fresh. */
    private fun save() {
        val titles = picked.mapNotNull { id -> sections.firstOrNull { it.id == id }?.let { it.title.ifBlank { "Section ${it.id}" } } }
        Prefs.save(this, address, picked, Prefs.titleFor(titles))
        Repo.clear(this)
    }

    private fun showCount() {
        val picks = when (picked.size) {
            0 -> "Tick the Personal Sections to show on the home screen."
            1 -> "1 section picked. Tick any others to show on the home screen."
            else -> "${picked.size} sections picked. Each one shows on the home screen."
        }
        status.text = "Shows movies, TV shows and videos. Button rows aren't supported.\n$picks"
        done.isEnabled = picked.isNotEmpty()
    }

    private fun finishSetup() {
        if (picked.isEmpty()) {
            Toast.makeText(this, "Tick at least one section", Toast.LENGTH_SHORT).show()
            return
        }
        if (firstRun) {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
        }
        finish()
    }
}
