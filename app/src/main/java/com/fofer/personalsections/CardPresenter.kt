package com.fofer.personalsections

import android.graphics.drawable.ColorDrawable
import android.text.TextUtils
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.leanback.widget.ImageCardView
import androidx.leanback.widget.Presenter
import coil.dispose
import coil.load

/**
 * Simple cards: posters for movies, wide art for shows, episodes and videos.
 * Press and hold Select on a title's card for a small menu: Hide, Always show, Reset watch
 * progress, and on the Continue Watching row ([continueRow]), Remove from Continue Watching.
 * A title set to Always show has a pushpin in its picture's top right corner.
 */
class CardPresenter(
    private val continueRow: Boolean = false,
    /** Home's rows under Continue Watching are drawn a bit smaller, so that row stands out. */
    private val shrink: Float = 1f,
    /** True inside a season's screen: episodes then read "E3", without the season. */
    private val inSeason: () -> Boolean = { false },
) : Presenter() {

    companion object {
        /** Base size; Settings scales it (Small is half of this). */
        fun size(item: LibraryItem): Pair<Int, Int> = when (item.kind) {
            Kind.MOVIE -> 200 to 300
            Kind.SHOW, Kind.SEASON -> 280 to 210
            Kind.EPISODE, Kind.VIDEO, Kind.GROUP -> 280 to 158
            Kind.COLLECTION -> if (item.collectionType == "movies") 200 to 300 else 280 to 210
        }

        fun imageFor(item: LibraryItem): String? = when (item.kind) {
            Kind.EPISODE, Kind.VIDEO -> item.thumbnailUrl ?: item.imageUrl
            else -> item.imageUrl ?: item.thumbnailUrl
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup): ViewHolder {
        val card = ImageCardView(parent.context)
        card.isFocusable = true
        card.isFocusableInTouchMode = true
        card.setInfoAreaBackgroundColor(ContextCompat.getColor(parent.context, R.color.card_bg))
        // Scroll long titles (a setting): the title runs while this card has focus. Leanback
        // keeps its own focus listener on the card (for the zoom), so this watches focus instead.
        val watch = android.view.ViewTreeObserver.OnGlobalFocusChangeListener { _, now ->
            for (id in listOf(androidx.leanback.R.id.title_text, androidx.leanback.R.id.content_text)) {
                val t = card.findViewById<TextView>(id) ?: continue
                val on = now === card && t.ellipsize == TextUtils.TruncateAt.MARQUEE
                if (t.isSelected != on) t.isSelected = on
            }
        }
        card.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: android.view.View) { v.viewTreeObserver.addOnGlobalFocusChangeListener(watch) }
            override fun onViewDetachedFromWindow(v: android.view.View) { v.viewTreeObserver.removeOnGlobalFocusChangeListener(watch) }
        })
        return ViewHolder(card)
    }

    override fun onBindViewHolder(viewHolder: ViewHolder, item: Any?) {
        val card = viewHolder.view as ImageCardView
        val c = card.context
        val ph = ColorDrawable(ContextCompat.getColor(c, R.color.placeholder))
        val scale = Prefs.cardScale(c) * shrink
        fun px(v: Int) = Format.dp(c, (v * scale).toInt())
        when (item) {
            is LibraryItem -> {
                val (w, h) = size(item)
                card.setMainImageDimensions(px(w), px(h))
                fitText(card, px(w))
                card.setMainImageScaleType(ImageView.ScaleType.CENTER_CROP)
                card.titleText = Format.cardTitle(item, inSeason())
                card.contentText = Format.cardDetail(c, item)
                markLink(card, Playback.isStrmLink(item))
                markCard(card, item.kind != Kind.COLLECTION && Hidden.isKept(c, item), Format.playedFraction(c, item), Favorites.isFavorite(c, item))
                card.mainImage = ph
                card.mainImageView?.load(imageFor(item)) {
                    crossfade(true)
                    placeholder(ph)
                    error(ph)
                }
                card.setOnLongClickListener { showMenu(it.context, item); true }
            }
            is SeeAllCard -> {
                card.setMainImageDimensions(px(280), px(158))
                fitText(card, px(280))
                card.setMainImageScaleType(ImageView.ScaleType.CENTER_INSIDE)
                card.titleText = "See all"
                card.contentText = if (item.count == 1) "1 title" else "${item.count} titles"
                markLink(card, false)
                markCard(card, false, null)
                card.mainImageView?.dispose()
                card.mainImage = ContextCompat.getDrawable(c, android.R.drawable.ic_menu_more)
                noMenu(card)
            }
            is ActionCard -> {
                card.setMainImageDimensions(px(280), px(158))
                fitText(card, px(280), scrollDetail = true)
                card.setMainImageScaleType(ImageView.ScaleType.CENTER_INSIDE)
                card.titleText = item.title
                card.contentText = item.detail
                markLink(card, false)
                markCard(card, false, null)
                card.mainImageView?.dispose()
                val icon = when (item.action) {
                    Action.REFRESH, Action.RETRY, Action.RECHECK -> android.R.drawable.ic_popup_sync
                    Action.OPEN_TAILSCALE -> android.R.drawable.ic_menu_share
                    Action.SEARCH -> android.R.drawable.ic_menu_search
                    Action.SETTINGS -> android.R.drawable.ic_menu_preferences
                    Action.NONE -> android.R.drawable.ic_dialog_info
                    Action.HIDE -> android.R.drawable.ic_menu_close_clear_cancel
                    Action.KEEP -> R.drawable.ic_pin
                }
                card.mainImage = ContextCompat.getDrawable(c, icon)
                noMenu(card)
            }
        }
    }

    /** Cards are reused while scrolling, so one that isn't a title loses the menu. */
    private fun noMenu(card: ImageCardView) {
        card.setOnLongClickListener(null)
        card.isLongClickable = false
    }

    private fun showMenu(c: android.content.Context, item: LibraryItem) {
        val choices = ArrayList<Pair<String, () -> Unit>>()
        if (continueRow) {
            choices += "Remove from Continue Watching" to {
                ContinueWatching.remove(c, item)
                android.widget.Toast.makeText(c, "Removed from Continue Watching. It comes back if it's played again.", android.widget.Toast.LENGTH_LONG).show()
            }
        }
        choices += Favorites.label(Favorites.isFavorite(c, item)) to { Favorites.toggle(c, item) }
        choices += Format.hideLabel(item) to { askToHide(c, item) {} }
        if (item.kind != Kind.COLLECTION) {
            choices += Format.keepLabel(Hidden.isKept(c, item)) to { toggleKeep(c, item) }
        }
        Format.resetLabel(item)?.let { label -> choices += label to { askToReset(c, item) } }
        android.app.AlertDialog.Builder(c)
            .setTitle(Format.displayName(item))
            .setItems(choices.map { it.first }.toTypedArray()) { _, which -> choices[which].second() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /**
     * Stream link cards get a red X badge in the corner and a yellow detail line, so it's clear
     * before opening them that they won't play here. Other cards are put back to normal,
     * because cards are reused while scrolling.
     */
    private fun markLink(card: ImageCardView, link: Boolean) {
        val c = card.context
        card.badgeImage = if (link) ContextCompat.getDrawable(c, R.drawable.ic_no_play) else null
        val t = card.findViewById<TextView>(androidx.leanback.R.id.content_text) ?: return
        val normal = (t.getTag(R.id.link_notice) as? Int) ?: t.currentTextColor.also { t.setTag(R.id.link_notice, it) }
        t.setTextColor(if (link) ContextCompat.getColor(c, R.color.link_warning) else normal)
    }

    /**
     * Drawn over the picture (so the picture loading in doesn't remove it): a small pushpin in
     * the top right corner for a title set to Always show, and a thin green bar along the
     * bottom for a part-watched title, as wide as the share played. Cards are reused while
     * scrolling, so others are put back to none.
     */
    private fun markCard(card: ImageCardView, kept: Boolean, played: Float?, fav: Boolean = false) {
        val v = card.mainImageView ?: return
        if (!kept && played == null && !fav) {
            v.foreground = null
            return
        }
        val c = card.context
        v.foregroundGravity = android.view.Gravity.FILL
        v.foreground = CardOverlay(
            if (kept) ContextCompat.getDrawable(c, R.drawable.ic_kept_badge) else null,
            if (fav) ContextCompat.getDrawable(c, R.drawable.ic_star_badge) else null,
            played,
            Format.dp(c, 4).toFloat(),
            ContextCompat.getColor(c, R.color.progress_bar),
        )
    }

    /** Keeps the title and detail lines to the card's width, cut off with "…" if longer. */
    private fun fitText(card: ImageCardView, widthPx: Int, scrollDetail: Boolean = false) {
        val scroll = Prefs.scrollTitles(card.context)
        for (id in listOf(androidx.leanback.R.id.title_text, androidx.leanback.R.id.content_text)) {
            val t = card.findViewById<TextView>(id) ?: continue
            t.maxWidth = widthPx
            // Action cards' detail line always scrolls while highlighted, so it can be read in full.
            val runs = if (id == androidx.leanback.R.id.title_text) scroll else scrollDetail
            if (runs) {
                // One line that scrolls sideways while the card is highlighted.
                t.isSingleLine = true
                t.maxLines = 1
                t.setHorizontallyScrolling(true)
                t.ellipsize = TextUtils.TruncateAt.MARQUEE
                t.marqueeRepeatLimit = -1
            } else {
                t.isSingleLine = false
                // Smaller cards let a long title use a second line rather than cut it off.
                t.maxLines = if (shrink < 1f && id == androidx.leanback.R.id.title_text) 2 else 1
                t.ellipsize = TextUtils.TruncateAt.END
                t.isSelected = false
            }
        }
        card.findViewById<TextView>(androidx.leanback.R.id.title_text)?.isSelected = scroll && card.hasFocus()
        card.findViewById<TextView>(androidx.leanback.R.id.content_text)?.isSelected = scrollDetail && card.hasFocus()
    }

    override fun onUnbindViewHolder(viewHolder: ViewHolder) {
        val card = viewHolder.view as ImageCardView
        card.mainImageView?.dispose()
    }
}

/** The pushpin and the green played bar, drawn over a card's picture. */
class CardOverlay(
    private val pin: android.graphics.drawable.Drawable?,
    private val star: android.graphics.drawable.Drawable?,
    private val played: Float?,
    private val barPx: Float,
    barColor: Int,
) : android.graphics.drawable.Drawable() {
    private val bar = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = barColor }
    private val track = android.graphics.Paint().apply { color = 0x66000000 }

    override fun draw(canvas: android.graphics.Canvas) {
        val b = bounds
        if (played != null) {
            val top = b.bottom - barPx
            canvas.drawRect(b.left.toFloat(), top, b.right.toFloat(), b.bottom.toFloat(), track)
            canvas.drawRect(b.left.toFloat(), top, b.left + b.width() * played, b.bottom.toFloat(), bar)
        }
        // The star sits in the top right corner; the pin, when there's one too, just left of it.
        var right = b.right
        for (d in listOfNotNull(star, pin)) {
            val w = d.intrinsicWidth
            val h = d.intrinsicHeight
            d.setBounds(right - w, b.top, right, b.top + h)
            d.draw(canvas)
            right -= w - w / 6
        }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
}
