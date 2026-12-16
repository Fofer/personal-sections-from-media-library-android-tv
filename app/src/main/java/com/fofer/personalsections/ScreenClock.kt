package com.fofer.personalsections

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView

/**
 * The time, small, in the top right corner of every screen but the player (Settings > Clock,
 * off at first). Screens with a title bar move their title left a little to make room.
 */
object ScreenClock {
    private const val TAG = "screen_clock"

    fun attach(a: Activity) {
        if (a is PlayerActivity) return
        val root = a.findViewById<ViewGroup>(android.R.id.content) ?: return
        var tv = root.findViewWithTag<TextView>(TAG)
        if (!Prefs.showClock(a)) {
            tv?.let { root.removeView(it) }
            root.post { padTitles(root, 0) }
            return
        }
        if (tv == null) {
            val t = TextView(a)
            t.tag = TAG
            t.textSize = 16f
            t.setTextColor(0xD9FFFFFF.toInt())
            t.isFocusable = false
            t.setShadowLayer(4f, 0f, 1f, 0xCC000000.toInt())
            val tick = object : Runnable {
                override fun run() {
                    t.text = Format.timeOfDay(a)
                    // Next run just after the minute turns over.
                    val ms = 60_000 - (System.currentTimeMillis() % 60_000) + 200
                    t.removeCallbacks(this)
                    t.postDelayed(this, ms)
                }
            }
            t.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) { tick.run() }
                override fun onViewDetachedFromWindow(v: View) { v.removeCallbacks(tick) }
            })
            root.addView(t, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END,
            ).apply {
                topMargin = Format.dp(a, 18)
                marginEnd = Format.dp(a, 32)
            })
            tv = t
        }
        // Settings may have changed the format since this screen last showed.
        tv.text = Format.timeOfDay(a)
        tv.bringToFront()
        val clock = tv
        root.post { padTitles(root, clock.width + Format.dp(a, 24)) }
    }

    /** Moves the title bar's text left by [extra] pixels (0 puts it back). */
    private fun padTitles(root: ViewGroup, extra: Int) {
        val bars = ArrayList<View>()
        fun find(v: View) {
            if (v.id == androidx.leanback.R.id.browse_title_group) bars += v
            if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i))
        }
        find(root)
        for (bar in bars) {
            val base = (bar.getTag(R.id.clock_pad) as? Int) ?: bar.paddingEnd.also { bar.setTag(R.id.clock_pad, it) }
            if (bar.paddingEnd != base + extra) bar.setPaddingRelative(bar.paddingStart, bar.paddingTop, base + extra, bar.paddingBottom)
        }
    }
}
