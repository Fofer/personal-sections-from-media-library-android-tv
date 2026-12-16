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
class CardPresenter(private val continueRow: Boolean = false) : Presenter() {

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
        return ViewHolder(card)
    }

    override fun onBindViewHolder(viewHolder: ViewHolder, item: Any?) {
        val card = viewHolder.view as ImageCardView
        val c = card.context
        val ph = ColorDrawable(ContextCompat.getColor(c, R.color.placeholder))
        val scale = Prefs.cardScale(c)
        fun px(v: Int) = Format.dp(c, (v * scale).toInt())
        when (item) {
            is LibraryItem -> {
                val (w, h) = size(item)
                card.setMainImageDimensions(px(w), px(h))
                fitText(card, px(w))
                card.setMainImageScaleType(ImageView.ScaleType.CENTER_CROP)
                card.titleText = Format.cardTitle(item)
                card.contentText = Format.cardDetail(c, item)
                markLink(card, Playback.isStrmLink(item))
                markKept(card, item.kind != Kind.COLLECTION && Hidden.isKept(c, item))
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
                markKept(card, false)
                card.mainImageView?.dispose()
                card.mainImage = ContextCompat.getDrawable(c, android.R.drawable.ic_menu_more)
                noMenu(card)
            }
            is ActionCard -> {
                card.setMainImageDimensions(px(280), px(158))
                fitText(card, px(280))
                card.setMainImageScaleType(ImageView.ScaleType.CENTER_INSIDE)
                card.titleText = item.title
                card.contentText = item.detail
                markLink(card, false)
                markKept(card, false)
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
     * Titles set to Always show get a small pushpin in the picture's top right corner, drawn
     * over the picture (so the picture loading in doesn't remove it). Cards are reused while
     * scrolling, so others are put back to none.
     */
    private fun markKept(card: ImageCardView, kept: Boolean) {
        val v = card.mainImageView ?: return
        v.foreground = if (kept) ContextCompat.getDrawable(card.context, R.drawable.ic_kept_badge) else null
        v.foregroundGravity = android.view.Gravity.TOP or android.view.Gravity.END
    }

    /** Keeps the title and detail lines to the card's width, cut off with "…" if longer. */
    private fun fitText(card: ImageCardView, widthPx: Int) {
        for (id in listOf(androidx.leanback.R.id.title_text, androidx.leanback.R.id.content_text)) {
            val t = card.findViewById<TextView>(id) ?: continue
            t.maxWidth = widthPx
            t.maxLines = 1
            t.ellipsize = TextUtils.TruncateAt.END
        }
    }

    override fun onUnbindViewHolder(viewHolder: ViewHolder) {
        val card = viewHolder.view as ImageCardView
        card.mainImageView?.dispose()
    }
}
