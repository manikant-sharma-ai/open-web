package com.manikantlab.openweb.ui.widgets

import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.TextView
import com.manikantlab.openweb.data.Prefs
import com.manikantlab.openweb.ui.Glass
import com.manikantlab.openweb.ui.PaletteManager
import com.manikantlab.openweb.ui.Ui

/**
 * Lightweight pull-to-refresh container for the WebView page surface.
 * Only intercepts when the page is scrolled to the very top and the user drags down.
 */
class PullRefreshLayout(context: Context) : FrameLayout(context) {

    var onRefresh: (() -> Unit)? = null
    var canScrollUp: () -> Boolean = { false }

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val threshold = Ui.dp(context, 72)
    private var startY = 0f
    private var dragging = false
    private var pull = 0f
    private var indicator: TextView? = null

    private fun ensureIndicator(): TextView {
        indicator?.let { return it }
        val p = PaletteManager.current(context)
        val tv = Ui.text(context, "Pull to refresh", 12f, p.text, "semibold")
        tv.gravity = Gravity.CENTER
        tv.setPadding(Ui.dp(context, 16), Ui.dp(context, 8), Ui.dp(context, 16), Ui.dp(context, 8))
        tv.background = Glass.drawable(context, 18f, p, level = 1)
        tv.elevation = Ui.dp(context, 8).toFloat()
        tv.visibility = View.GONE
        val lp = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        lp.topMargin = Ui.dp(context, 14)
        addView(tv, lp)
        indicator = tv
        return tv
    }


    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        val prefs = runCatching { Prefs.get(context) }.getOrNull()
        if (prefs?.pullToRefresh != true) return super.onInterceptTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startY = ev.y
                dragging = false
                pull = 0f
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) {
                    val dy = ev.y - startY
                    if (dy > touchSlop && canScrollUp()) {
                        dragging = true
                        startY = ev.y
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = false
        }
        return dragging || super.onInterceptTouchEvent(ev)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (dragging) {
                    pull = (event.y - startY).coerceAtLeast(0f)
                    val tv = ensureIndicator()
                    tv.bringToFront()
                    tv.visibility = android.view.View.VISIBLE
                    tv.text = if (pull >= threshold) "Release to refresh" else "Pull to refresh"
                    tv.alpha = (0.45f + (pull / threshold).coerceIn(0f, 1f) * 0.55f)
                    tv.translationY = (pull * 0.35f).coerceAtMost(Ui.dp(context, 46).toFloat())
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasDragging = dragging
                dragging = false
                val tv = indicator
                if (wasDragging && pull >= threshold && event.actionMasked == MotionEvent.ACTION_UP) {
                    tv?.text = "Refreshing…"
                    onRefresh?.invoke()
                    postDelayed({ tv?.visibility = android.view.View.GONE }, 650L)
                } else {
                    tv?.visibility = android.view.View.GONE
                }
                pull = 0f
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
