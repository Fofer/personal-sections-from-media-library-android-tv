package com.fofer.personalsections

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.Toast
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.lifecycle.lifecycleScope
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import java.util.Locale

/**
 * Full-screen player. Tries the sources in Playback.sources(item) in order, moving to the
 * next one when a source can't be loaded. For a .strm import it plays the link inside the
 * .strm directly, since the server's HLS answers HTTP 500 for those.
 * Left/right skip back 10 s and ahead 30 s. Back hides the controls, then exits.
 * A big Captions button shows with the controls (Up from the controls reaches it).
 * When an episode ends, the next one starts after a 10 second countdown that can be cancelled.
 */
class PlayerActivity : FragmentActivity() {
    // Text size setting.
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(TextScale.wrap(newBase))
    }

    companion object {
        const val EXTRA_ITEM = "item"
        const val EXTRA_START = "start"
        const val UP_NEXT_SECONDS = 10
        fun start(c: Context, item: LibraryItem, startSec: Double) {
            if (Playback.isStrmLink(item)) {
                AlertDialog.Builder(c)
                    .setTitle(Playback.STRMLINK_LABEL)
                    .setMessage(Playback.STRMLINK_MESSAGE)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
                return
            }
            c.startActivity(
                Intent(c, PlayerActivity::class.java)
                    .putExtra(EXTRA_ITEM, item)
                    .putExtra(EXTRA_START, (startSec * 1000).toLong())
            )
        }
    }

    private lateinit var item: LibraryItem
    private lateinit var playerView: PlayerView
    private lateinit var errorText: TextView
    private var player: ExoPlayer? = null
    private var resumeMs = 0L
    private var finished = false
    private var sources: List<Playback.Source> = emptyList()
    private var sourceIndex = 0

    private lateinit var captionsButton: Button
    /** Starts from the "Captions always on" setting; the button flips it for the rest of this visit. */
    private var captionsOn = false
    /** Null until the tracks are known; then whether the video has any captions. */
    private var hasCaptions: Boolean? = null
    private lateinit var dataSource: DefaultDataSource.Factory

    private lateinit var upNext: View
    private var nextLookup: Deferred<LibraryItem?>? = null
    private var countdown: Job? = null
    /** Replays left for this title (Repeat.FOREVER loops until stopped; 0 stops at the end). */
    private var repeatLeft = Repeat.OFF

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val it = intent.libraryItem(EXTRA_ITEM)
        if (it == null) {
            finish()
            return
        }
        item = it
        if (Playback.isStrmLink(it)) {
            finish()
            return
        }
        resumeMs = savedInstanceState?.getLong(EXTRA_START) ?: intent.getLongExtra(EXTRA_START, 0L)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_player)
        playerView = findViewById(R.id.player_view)
        errorText = findViewById(R.id.error)
        playerView.setShowSubtitleButton(false)
        // Caption size from Settings (Small, Medium or Large).
        playerView.subtitleView?.setFractionalTextSize(Prefs.captionFraction(this))

        captionsOn = savedInstanceState?.getBoolean("captions") ?: CaptionChoice.startOn(this, item)
        captionsButton = findViewById(R.id.captions)
        captionsButton.setOnClickListener { chooseCaptions(!captionsOn) }
        playerView.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { visibility ->
            captionsButton.visibility = visibility
            if (visibility != View.VISIBLE && captionsButton.hasFocus()) playerView.requestFocus()
        })
        captionsButton.nextFocusDownId = androidx.media3.ui.R.id.exo_play_pause
        showCaptionsLabel()

        upNext = findViewById(R.id.up_next)
        findViewById<Button>(R.id.cancel_next).setOnClickListener { finish() }

        repeatLeft = savedInstanceState?.getInt("repeatLeft", Repeat.get(this, item)) ?: Repeat.get(this, item)
        // The gear in the controls opens this app's settings: Captions, Speed, Audio and Repeat.
        playerView.findViewById<View>(androidx.media3.ui.R.id.exo_settings)?.setOnClickListener { showSettings() }
        setUpEndsAt()
    }

    // ---- "Ends at" beside the gear ----

    private var endsAt: TextView? = null
    private val endsTick = object : Runnable {
        override fun run() {
            showEndsAt()
            endsAt?.postDelayed(this, 1000)
        }
    }

    /** "Ends at 8:00 PM" just left of the gear, showing and hiding with the controls (a setting). */
    private fun setUpEndsAt() {
        if (!Prefs.showEndsAt(this)) return
        val gear = playerView.findViewById<View>(androidx.media3.ui.R.id.exo_settings) ?: return
        val bar = gear.parent as? android.view.ViewGroup ?: return
        val t = TextView(this)
        t.textSize = 18f
        t.setTextColor(0xFFFFFFFF.toInt())
        t.gravity = android.view.Gravity.CENTER_VERTICAL
        t.setPaddingRelative(Format.dp(this, 8), 0, Format.dp(this, 12), 0)
        t.isFocusable = false
        t.visibility = View.GONE
        bar.addView(t, bar.indexOfChild(gear), android.view.ViewGroup.LayoutParams(
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT,
        ))
        t.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { v.removeCallbacks(endsTick); v.post(endsTick) }
            override fun onViewDetachedFromWindow(v: View) { v.removeCallbacks(endsTick) }
        })
        endsAt = t
    }

    /** When it ends at the speed it's playing now. Hidden for anything with no known length. */
    private fun showEndsAt() {
        val t = endsAt ?: return
        val p = player
        val dur = p?.duration ?: C.TIME_UNSET
        if (p == null || dur == C.TIME_UNSET || dur <= 0) {
            t.visibility = View.GONE
            return
        }
        val speed = p.playbackParameters.speed.takeIf { it > 0f } ?: 1f
        val left = ((dur - p.currentPosition).coerceAtLeast(0L) / speed).toLong()
        t.text = "Ends at " + Format.timeOfDay(this, System.currentTimeMillis() + left)
        t.visibility = View.VISIBLE
    }

    override fun onStart() {
        super.onStart()
        if (!::item.isInitialized) return
        // Links inside .strm files can redirect between http and https (archive.org does).
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
        dataSource = DefaultDataSource.Factory(this, http)
        val p = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource, Captions.extractors()))
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(30_000)
            .build()
        player = p
        playerView.player = p
        playerView.requestFocus()
        applyCaptions(p)
        applyRepeat(p)
        linkControlsToCaptions()

        sources = Playback.sources(item)
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) {
                    errorText.visibility = View.GONE
                    lookForNext()
                }
                // Repeat is on but the video still ended (a stream the player can't loop by
                // itself): start it again from the top.
                if (state == Player.STATE_ENDED && !finished && Repeat.loops(repeatLeft)) {
                    replayStarted(p)
                    p.seekTo(0)
                    p.play()
                    return
                }
                if (state == Player.STATE_ENDED && !finished) {
                    finished = true
                    Progress.save(this@PlayerActivity, item, 0L, watched = true)
                    endOfEpisode()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // The player went back to the start by itself because Repeat is on.
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) replayStarted(p)
            }

            override fun onTracksChanged(tracks: Tracks) {
                hasCaptions = tracks.containsType(C.TRACK_TYPE_TEXT)
                showCaptionsLabel()
            }

            override fun onPlayerError(error: PlaybackException) {
                if (player !== p) return
                val source = sources.getOrNull(sourceIndex)
                Log.w("PersonalSections", "playback failed for ${item.id} via $source: ${error.errorCodeName}", error)
                if (Playback.worthTryingNext(error) && sourceIndex + 1 < sources.size) {
                    sourceIndex++
                    play(p, keepPosition = true)
                    return
                }
                showFailure()
            }
        })
        play(p, keepPosition = false)
    }

    private fun play(p: ExoPlayer, keepPosition: Boolean) {
        val source = sources[sourceIndex]
        val startMs = if (keepPosition && p.currentPosition > 0) p.currentPosition else resumeMs
        if (source != Playback.Source.STRM_LINK) {
            start(p, Playback.url(Prefs.server(this), item, source), Playback.mimeFor(source), startMs)
            return
        }
        val server = Prefs.server(this)
        lifecycleScope.launch {
            val link = withContext(Dispatchers.IO) {
                try { Playback.readStrmLink(server, item) } catch (e: Exception) {
                    Log.w("PersonalSections", "couldn't read the .strm link for ${item.id}", e)
                    null
                }
            }
            if (player !== p) return@launch
            if (link != null) {
                start(p, link, Playback.mimeForLink(link), startMs)
            } else if (sourceIndex + 1 < sources.size) {
                sourceIndex++
                play(p, keepPosition)
            } else {
                showFailure()
            }
        }
    }

    private fun start(p: ExoPlayer, url: String, mimeType: String?, startMs: Long) {
        val b = MediaItem.Builder().setUri(url)
        mimeType?.let { b.setMimeType(it) }
        val mediaItem = b.build()
        if (mimeType == MimeTypes.APPLICATION_M3U8) {
            // HLS reads with Captions.hlsExtractors(), so a recording's captions are found.
            // Chunkless preparation is off: with it on, the player lists only the tracks the
            // playlist names, and a playlist that names no captions hides the CC track the
            // video carries. Off, it reads the first segment and lists what is really there.
            @Suppress("DEPRECATION")
            val hls = HlsMediaSource.Factory(dataSource)
                .setAllowChunklessPreparation(false)
                .setExtractorFactory(Captions.hlsExtractors())
                .experimentalParseSubtitlesDuringExtraction(true)
            p.setMediaSource(hls.createMediaSource(mediaItem), startMs)
        } else {
            p.setMediaItem(mediaItem, startMs)
        }
        p.playWhenReady = true
        p.prepare()
    }

    private fun showFailure() {
        errorText.text = Playback.message(item)
        errorText.visibility = View.VISIBLE
    }

    override fun onStop() {
        super.onStop()
        // Leaving while "Up next" counts down: don't start it in the background.
        if (::upNext.isInitialized && upNext.visibility == View.VISIBLE) {
            countdown?.cancel()
            finish()
        }
        val p = player ?: return
        // While a .strm link is still being read, nothing is loaded yet; keep the old position.
        val loaded = p.currentMediaItem != null
        if (!finished && loaded) saveProgress(p)
        if (loaded) resumeMs = p.currentPosition
        p.release()
        player = null
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(EXTRA_START, player?.takeIf { it.currentMediaItem != null }?.currentPosition ?: resumeMs)
        outState.putBoolean("captions", captionsOn)
        outState.putInt("repeatLeft", repeatLeft)
    }

    // ---- Repeat and the gear menu ----

    /** The player loops on its own while replays are left; with none left it stops at the end. */
    private fun applyRepeat(p: ExoPlayer) {
        p.repeatMode = if (Repeat.loops(repeatLeft)) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }

    /** One more replay has started: count it, and stop looping after the last one. */
    private fun replayStarted(p: ExoPlayer) {
        repeatLeft = Repeat.afterReplay(repeatLeft)
        applyRepeat(p)
    }

    /**
     * The gear: Captions, Speed, Audio when the video has more than one audio track, and
     * Repeat last. It takes the place of the player's own gear menu, which had Speed and Audio.
     */
    private fun showSettings() {
        val p = player ?: return
        val rows = ArrayList<Pair<String, () -> Unit>>()
        val captionsRow = when {
            hasCaptions == false -> "Captions: none in this video"
            captionsOn -> "Captions: On"
            else -> "Captions: Off"
        }
        rows += captionsRow to { chooseCaptions(!captionsOn) }
        rows += "Speed: ${speedLabel(p.playbackParameters.speed)}" to { chooseSpeed() }
        val audio = audioGroups(p)
        if (audio.size > 1) {
            val now = audio.indexOfFirst { it.isSelected }
            rows += "Audio: ${if (now >= 0) audioLabel(audio[now], now) else "Automatic"}" to { chooseAudio() }
        }
        // Repeat is always the last line.
        rows += Repeat.playerRow(Repeat.get(this, item), repeatLeft) to { chooseRepeat() }
        AlertDialog.Builder(this)
            .setTitle("Settings")
            .setItems(rows.map { it.first }.toTypedArray()) { _, i -> rows[i].second() }
            .show()
    }

    private fun chooseRepeat() {
        askRepeat(this, item) { n ->
            repeatLeft = n
            player?.let { applyRepeat(it) }
            val msg = if (n == Repeat.OFF) "Repeat is off for this title." else "Repeat: ${Repeat.label(n)}. This title keeps this setting."
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }
    }

    private val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

    private fun speedLabel(x: Float): String = if (x == 1f) "Normal" else (if (x % 1f == 0f) "${x.toInt()}x" else "${x}x")

    private fun chooseSpeed() {
        val p = player ?: return
        val now = speeds.indexOfFirst { it == p.playbackParameters.speed }
        AlertDialog.Builder(this)
            .setTitle("Speed")
            .setSingleChoiceItems(speeds.map { speedLabel(it) }.toTypedArray(), now) { d, i ->
                player?.setPlaybackSpeed(speeds[i])
                d.dismiss()
            }
            .show()
    }

    private fun audioGroups(p: ExoPlayer): List<Tracks.Group> =
        p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.isSupported }

    private fun audioLabel(g: Tracks.Group, i: Int): String {
        val f = g.getTrackFormat(0)
        val lang = f.language?.takeIf { it.isNotBlank() && it != C.LANGUAGE_UNDETERMINED }
            ?.let { Locale(it).getDisplayLanguage(Locale.getDefault()) }
        return f.label?.takeIf { it.isNotBlank() } ?: lang ?: "Track ${i + 1}"
    }

    private fun chooseAudio() {
        val p = player ?: return
        val audio = audioGroups(p)
        if (audio.isEmpty()) return
        AlertDialog.Builder(this)
            .setTitle("Audio")
            .setSingleChoiceItems(audio.mapIndexed { i, g -> audioLabel(g, i) }.toTypedArray(), audio.indexOfFirst { it.isSelected }) { d, i ->
                val q = player
                if (q != null && i < audio.size) {
                    q.trackSelectionParameters = q.trackSelectionParameters.buildUpon()
                        .setOverrideForType(TrackSelectionOverride(audio[i].mediaTrackGroup, 0))
                        .build()
                }
                d.dismiss()
            }
            .show()
    }

    // ---- Captions ----

    private fun setCaptions(on: Boolean) {
        captionsOn = on
        player?.let { applyCaptions(it) }
        showCaptionsLabel()
    }

    /** The CC button or a remote's captions key: flip captions and remember it for this title or show. */
    private fun chooseCaptions(on: Boolean) {
        setCaptions(on)
        CaptionChoice.set(this, item, on)
        val what = when (item.kind) {
            Kind.EPISODE -> "this show"
            Kind.VIDEO -> if (item.parentId.isNullOrEmpty()) "this video" else "this video group"
            else -> "this title"
        }
        Toast.makeText(this, "Captions ${if (on) "on" else "off"} for $what from now on.", Toast.LENGTH_SHORT).show()
    }

    /** Turns caption tracks on (the TV's language, or captions with no language) or off. */
    private fun applyCaptions(p: ExoPlayer) {
        val b = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !captionsOn)
        if (captionsOn) {
            b.setPreferredTextLanguage(Locale.getDefault().language)
            b.setSelectUndeterminedTextLanguage(true)
        }
        p.trackSelectionParameters = b.build()
    }

    private fun showCaptionsLabel() {
        if (!::captionsButton.isInitialized) return
        captionsButton.text = when {
            hasCaptions == false -> "CC   No captions in this video"
            captionsOn -> "CC   Captions on"
            else -> "CC   Captions off"
        }
    }

    /** Up from the progress bar or the control buttons goes to the Captions button. */
    private fun linkControlsToCaptions() {
        val ids = listOf(
            androidx.media3.ui.R.id.exo_progress,
            androidx.media3.ui.R.id.exo_play_pause,
            androidx.media3.ui.R.id.exo_prev,
            androidx.media3.ui.R.id.exo_next,
            androidx.media3.ui.R.id.exo_rew,
            androidx.media3.ui.R.id.exo_ffwd,
        )
        for (id in ids) playerView.findViewById<View>(id)?.nextFocusUpId = R.id.captions
    }

    // ---- Next episode ----

    /** Starts looking up the next episode while this one plays, so it's ready at the end. */
    private fun lookForNext() {
        if (nextLookup != null || item.kind != Kind.EPISODE || !Prefs.autoNext(this)) return
        val current = item
        nextLookup = lifecycleScope.async { NextUp.find(this@PlayerActivity, current) }
    }

    private fun endOfEpisode() {
        val lookup = nextLookup
        if (lookup == null || !Prefs.autoNext(this)) {
            finish()
            return
        }
        lifecycleScope.launch {
            val next = try { lookup.await() } catch (e: Exception) { null }
            if (next == null || Playback.isStrmLink(next)) finish() else showUpNext(next)
        }
    }

    private fun showUpNext(next: LibraryItem) {
        playerView.hideController()
        findViewById<TextView>(R.id.up_next_title).text = Format.episodeLabel(next)
        val count = findViewById<TextView>(R.id.up_next_count)
        val playNow = findViewById<Button>(R.id.play_now)
        playNow.setOnClickListener { playNext(next) }
        upNext.visibility = View.VISIBLE
        playNow.requestFocus()
        countdown?.cancel()
        countdown = lifecycleScope.launch {
            for (s in UP_NEXT_SECONDS downTo 1) {
                count.text = "Starts in $s"
                delay(1000)
            }
            playNext(next)
        }
    }

    private fun playNext(next: LibraryItem) {
        countdown?.cancel()
        upNext.visibility = View.GONE
        val p = player ?: return
        item = next
        // So a later screen turn or return to this player keeps the new episode.
        intent.putExtra(EXTRA_ITEM, next)
        finished = false
        repeatLeft = Repeat.get(this, next)
        applyRepeat(p)
        nextLookup = null
        hasCaptions = null
        // The next episode follows its show's choice (usually the same as this one's).
        setCaptions(CaptionChoice.startOn(this, next))
        sources = Playback.sources(next)
        sourceIndex = 0
        resumeMs = if (Progress.canResume(this, next)) (Progress.position(this, next) * 1000).toLong() else 0L
        errorText.visibility = View.GONE
        playerView.requestFocus()
        play(p, keepPosition = false)
    }

    private fun saveProgress(p: ExoPlayer) {
        val posSec = p.currentPosition / 1000.0
        val durSec = if (p.duration != C.TIME_UNSET && p.duration > 0) p.duration / 1000.0 else item.durationSec
        val watched = durSec > 0 && posSec >= durSec * 0.95
        if (posSec >= 30 || watched) {
            Progress.save(this, item, posSec.toLong(), watched)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // "Up next" showing: its two buttons take the keys; Back cancels.
        if (::upNext.isInitialized && upNext.visibility == View.VISIBLE) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP) finish()
                return true
            }
            return super.dispatchKeyEvent(event)
        }
        // A remote with a Menu or Settings key opens the same settings as the gear.
        if (event.keyCode == KeyEvent.KEYCODE_MENU || event.keyCode == KeyEvent.KEYCODE_SETTINGS) {
            if (event.action == KeyEvent.ACTION_UP) showSettings()
            return true
        }
        // A remote with a captions key flips captions directly.
        if (event.keyCode == KeyEvent.KEYCODE_CAPTIONS) {
            if (event.action == KeyEvent.ACTION_UP) chooseCaptions(!captionsOn)
            return true
        }
        // The Captions button has focus: let it take OK and the arrows.
        if (::captionsButton.isInitialized && captionsButton.hasFocus() && event.keyCode != KeyEvent.KEYCODE_BACK) {
            return super.dispatchKeyEvent(event)
        }
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (::playerView.isInitialized && playerView.isControllerFullyVisible) {
                if (event.action == KeyEvent.ACTION_UP) playerView.hideController()
                return true
            }
            return super.dispatchKeyEvent(event)
        }
        if (::playerView.isInitialized && playerView.dispatchKeyEvent(event)) return true
        return super.dispatchKeyEvent(event)
    }
}
