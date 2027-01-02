package com.manikantlab.openweb.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.manikantlab.openweb.R
import com.manikantlab.openweb.data.Prefs
import com.manikantlab.openweb.data.SavedPage
import com.manikantlab.openweb.data.Shortcut
import com.manikantlab.openweb.data.TrackerStats
import com.manikantlab.openweb.ui.widgets.SavedPageCardView
import com.manikantlab.openweb.ui.widgets.SearchBarView
import java.io.File

/**
 * Minimalist, deeply customizable home screen:
 * logo + wordmark, Via-style centered search pill, tracker counter badge, shortcuts grid and
 * offline Saved Pages preview cards. Wallpaper lives in internal storage only.
 */
class HomeView(context: android.content.Context) : FrameLayout(context) {

    private val prefs = Prefs.get(context)
    private val palette = PaletteManager.current(context)

    var onSearch: ((String) -> Unit)? = null
    var onShortcut: ((Shortcut) -> Unit)? = null
    var onEditShortcut: ((Int) -> Unit)? = null
    var onAddShortcut: (() -> Unit)? = null
    var onEditShortcuts: (() -> Unit)? = null
    var onSavedPage: ((SavedPage) -> Unit)? = null
    var onSavedPageStar: ((SavedPage) -> Unit)? = null
    var onSavedPageLong: ((SavedPage) -> Unit)? = null
    var onSeeAllSaved: (() -> Unit)? = null
    var onTrackerBadge: (() -> Unit)? = null

    private val wallpaper: ImageView
    private val dimmer: View
    private val logo: ImageView
    private val searchBar: SearchBarView
    private val trackerText: TextView
    private val trackerBadge: LinearLayout
    private val shortcutGrid: LinearLayout
    private val savedContainer: LinearLayout
    private val savedEmpty: TextView
    private var wallpaperStamp: String = ""

    init {
        setBackgroundColor(palette.bg)
        clipChildren = true

        wallpaper = ImageView(context)
        wallpaper.scaleType = ImageView.ScaleType.CENTER_CROP
        wallpaper.visibility = View.GONE
        addView(wallpaper, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        wallpaper.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) applyWallpaper(forceDecode = false)
        }

        dimmer = View(context)
        dimmer.visibility = View.GONE
        addView(dimmer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val scroll = ScrollView(context)
        scroll.isFillViewport = true
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        scroll.isVerticalScrollBarEnabled = false
        scroll.clipToPadding = false
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val content = LinearLayout(context)
        content.orientation = LinearLayout.VERTICAL
        content.gravity = Gravity.CENTER_HORIZONTAL
        content.setPadding(Ui.dp(context, 20), Ui.dp(context, 26), Ui.dp(context, 20), Ui.dp(context, 32))
        scroll.addView(content, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // ---- Logo ----
        logo = ImageView(context)
        logo.setImageResource(R.drawable.ic_openweb_logo)
        logo.setColorFilter(palette.text)
        logo.scaleType = ImageView.ScaleType.FIT_CENTER
        logo.clipToOutline = true
        content.addView(logo, LinearLayout.LayoutParams(Ui.dp(context, 92), Ui.dp(context, 92)))

        val wordmark = Ui.text(context, "Open Web", 26f, palette.text, "extrabold")
        wordmark.letterSpacing = 0.005f
        content.addView(wordmark, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(context, 14)
        })

        val tagline = Ui.text(context, "Private by design. Yours to shape.", 13f, palette.text2, "medium")
        content.addView(tagline, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(context, 5)
        })

        // ---- Search bar ----
        searchBar = SearchBarView(context)
        searchBar.onSearch = { query -> onSearch?.invoke(query) }
        content.addView(searchBar, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(context, 24)
        })

        // ---- Trackers blocked badge ----
        trackerBadge = LinearLayout(context)
        trackerBadge.orientation = LinearLayout.HORIZONTAL
        trackerBadge.gravity = Gravity.CENTER_VERTICAL
        trackerBadge.setPadding(Ui.dp(context, 12), Ui.dp(context, 7), Ui.dp(context, 13), Ui.dp(context, 7))
        trackerBadge.background = Glass.drawable(context, 18f, palette, level = 1)
        trackerBadge.isClickable = true
        trackerBadge.setOnClickListener { onTrackerBadge?.invoke() }
        val badgeIcon = Ui.image(context, R.drawable.ic_shield, palette.text2, 15)
        trackerBadge.addView(badgeIcon, LinearLayout.LayoutParams(Ui.dp(context, 15), Ui.dp(context, 15)))
        trackerText = Ui.text(context, "", 12f, palette.text2, "medium")
        trackerBadge.addView(trackerText, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginStart = Ui.dp(context, 6)
        })
        content.addView(trackerBadge, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(context, 14)
        })

        // ---- Favorites / shortcuts ----
        val favHeader = sectionHeader("Favorites", "Edit") { onEditShortcuts?.invoke() }
        content.addView(favHeader, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(context, 26)
        })

        shortcutGrid = LinearLayout(context)
        shortcutGrid.orientation = LinearLayout.VERTICAL
        content.addView(shortcutGrid, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(context, 6)
        })

        // ---- Saved pages ----
        val savedHeader = sectionHeader("Saved pages", "See all") { onSeeAllSaved?.invoke() }
        content.addView(savedHeader, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(context, 22)
        })

        savedContainer = LinearLayout(context)
        savedContainer.orientation = LinearLayout.VERTICAL
        content.addView(savedContainer, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        savedEmpty = Ui.text(
            context,
            "No saved pages yet.\nUse Menu → Save page to keep a page for offline reading.",
            12.5f, palette.hint, "medium"
        )
        savedEmpty.gravity = Gravity.CENTER
        savedEmpty.setLineSpacing(Ui.dp(context, 3).toFloat(), 1f)
        savedEmpty.setPadding(Ui.dp(context, 16), Ui.dp(context, 18), Ui.dp(context, 16), Ui.dp(context, 18))

        refresh()
    }

    fun focusSearch() {
        searchBar.focusSearch()
    }

    /** Full refresh of every customizable home element. */
    fun refresh() {
        applyLogo()
        applyWallpaper(forceDecode = false)
        updateTrackerBadge()
        refreshShortcuts()
        refreshSaved()
        searchBar.refreshGlass()
    }

    /** Re-applies backdrop blur after appearance prefs or Reduce Transparency changes. */
    fun refreshGlass() {
        searchBar.refreshGlass()
        applyWallpaper(forceDecode = false)
    }

    private fun applyLogo() {
        val visible = prefs.logoVisible
        logo.visibility = if (visible) View.VISIBLE else View.GONE
        val w = Ui.dp(context, prefs.logoWidthDp)
        val h = Ui.dp(context, prefs.logoHeightDp)
        val lp = logo.layoutParams
        lp.width = w
        lp.height = h
        logo.layoutParams = lp
        val radius = prefs.logoRadiusDp.toFloat()
        logo.background = Glass.drawable(context, radius, palette, level = 1)
        logo.clipToOutline = true
        logo.outlineProvider = Glass.roundOutline(Ui.dp(context, radius).toFloat())
        val custom = File(context.filesDir, "custom_logo.img")
        if (prefs.logoMode == 1 && custom.exists()) {
            val bmp = decodeScaled(custom, 512)
            if (bmp != null) {
                logo.clearColorFilter()
                logo.setImageBitmap(bmp)
                logo.scaleType = ImageView.ScaleType.CENTER_CROP
                val pad = Ui.dp(context, 4)
                logo.setPadding(pad, pad, pad, pad)
                return
            }
        }
        logo.colorFilter = android.graphics.PorterDuffColorFilter(palette.text, android.graphics.PorterDuff.Mode.SRC_IN)
        logo.setImageResource(R.drawable.ic_openweb_logo)
        logo.scaleType = ImageView.ScaleType.FIT_CENTER
        val pad = Ui.dp(context, if (radius >= 24) 18 else 14)
        logo.setPadding(pad, pad, pad, pad)
    }

    private fun applyWallpaper(forceDecode: Boolean) {
        val file = File(context.filesDir, "wallpaper.jpg")
        val stamp = if (file.exists()) "${file.lastModified()}_${file.length()}" else ""
        if (forceDecode || stamp != wallpaperStamp) {
            wallpaperStamp = stamp
            if (stamp.isEmpty()) {
                wallpaper.setImageDrawable(null)
                wallpaper.visibility = View.GONE
                Glass.clearBlur(wallpaper)
            } else {
                val bmp = decodeScaled(file, 1600)
                if (bmp != null) {
                    wallpaper.setImageBitmap(bmp)
                    wallpaper.visibility = View.VISIBLE
                } else {
                    wallpaper.setImageDrawable(null)
                    wallpaper.visibility = View.GONE
                }
            }
        }

        if (wallpaper.visibility == View.VISIBLE) {
            dimmer.visibility = View.VISIBLE
            dimmer.setBackgroundColor(if (palette.isLight) 0xFFFFFFFF.toInt() else 0xFF000000.toInt())
            val dim = prefs.wallpaperDim / 100f
            dimmer.alpha = (dim * (if (palette.isLight) 0.9f else 0.92f)).coerceIn(0f, 0.92f)
            val blur = prefs.wallpaperBlur
            if (prefs.reduceTransparency || blur <= 0) {
                Glass.clearBlur(wallpaper)
            } else {
                Glass.applyBlurRadius(wallpaper, blur * context.resources.displayMetrics.density)
            }
        } else {
            dimmer.visibility = View.GONE
            Glass.clearBlur(wallpaper)
        }
    }

    private fun decodeScaled(file: File, maxDim: Int): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        }.getOrNull()
    }

    fun updateTrackerBadge() {
        trackerText.text = context.getString(R.string.trackers_blocked, TrackerStats.sessionCount)
    }

    private fun refreshShortcuts() {
        shortcutGrid.removeAllViews()
        val shortcuts = prefs.shortcuts()
        val columns = prefs.favColumns.coerceIn(3, 6)
        val gutter = Ui.dp(context, 6)
        val available = (resources.displayMetrics.widthPixels - Ui.dp(context, 40) - gutter * columns)
            .coerceAtLeast(0)
        val cellWidth = available / columns
        val tileBox = minOf(Ui.dp(context, 54), (cellWidth - Ui.dp(context, 4)).coerceAtLeast(0))
            .coerceAtLeast(Ui.dp(context, 28))
        val tiles = mutableListOf<View>()
        shortcuts.forEachIndexed { index, sc ->
            tiles.add(
                buildTile(
                    glyph = sc.icon.ifEmpty { sc.label.take(1).uppercase() },
                    label = sc.label,
                    boxSize = tileBox,
                    onClick = { onShortcut?.invoke(sc) },
                    onLong = { onEditShortcut?.invoke(index) }
                )
            )
        }
        if (shortcuts.size < 12) {
            tiles.add(buildTile("+", "Add", boxSize = tileBox, onClick = { onAddShortcut?.invoke() }, onLong = null))
        }
        var i = 0
        while (i < tiles.size) {
            val row = LinearLayout(context)
            row.orientation = LinearLayout.HORIZONTAL
            for (col in 0 until columns) {
                if (i < tiles.size) {
                    val tile = tiles[i]
                    i++
                    row.addView(tile, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                        setMargins(Ui.dp(context, 3), 0, Ui.dp(context, 3), 0)
                    })
                } else {
                    row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
                }
            }
            shortcutGrid.addView(row, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(context, 4)
            })
        }
    }

    private fun buildTile(
        glyph: String,
        label: String,
        boxSize: Int,
        onClick: () -> Unit,
        onLong: (() -> Unit)?
    ): LinearLayout {
        val tile = LinearLayout(context)
        tile.orientation = LinearLayout.VERTICAL
        tile.gravity = Gravity.CENTER_HORIZONTAL
        tile.isClickable = true
        tile.background = Ui.selectableBg(context, true)
        tile.setPadding(Ui.dp(context, 2), Ui.dp(context, 6), Ui.dp(context, 2), Ui.dp(context, 6))
        tile.setOnClickListener { onClick() }
        if (onLong != null) {
            tile.isLongClickable = true
            tile.setOnLongClickListener {
                onLong()
                true
            }
        }

        val box = TextView(context)
        box.text = glyph
        box.textSize = when {
            glyph == "+" -> 24f
            boxSize < Ui.dp(context, 42) -> 16f
            else -> 20f
        }
        box.setTextColor(palette.text)
        box.gravity = Gravity.CENTER
        box.includeFontPadding = false
        box.isSingleLine = true
        box.maxLines = 1
        box.minimumWidth = 0
        box.minimumHeight = 0
        Ui.font(box, "semibold")
        box.background = Glass.drawable(context, 17f, palette, level = 1)
        tile.addView(box, LinearLayout.LayoutParams(boxSize, boxSize))

        val name = TextView(context)
        name.text = label
        name.textSize = 11.5f
        name.setTextColor(palette.text2)
        name.gravity = Gravity.CENTER
        name.isSingleLine = true
        name.ellipsize = TextUtils.TruncateAt.END
        name.includeFontPadding = false
        Ui.font(name, "medium")
        tile.addView(name, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(context, 7)
        })
        return tile
    }

    private fun refreshSaved() {
        savedContainer.removeAllViews()
        val pages = prefs.savedPages()
        if (pages.isEmpty()) {
            savedContainer.addView(savedEmpty, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(context, 10)
            })
            return
        }
        pages.take(2).forEach { p ->
            val card = SavedPageCardView(context)
            card.bind(p)
            card.onOpen = { onSavedPage?.invoke(it) }
            card.onStar = { onSavedPageStar?.invoke(it) }
            card.onLongPress = { onSavedPageLong?.invoke(it) }
            savedContainer.addView(card, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(context, 12)
            })
        }
    }

    private fun sectionHeader(title: String, actionLabel: String?, action: () -> Unit): LinearLayout {
        val row = LinearLayout(context)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val titleView = Ui.text(context, title, 14f, palette.text, "semibold")
        row.addView(titleView, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        if (actionLabel != null) {
            val a = Ui.text(context, actionLabel, 12.5f, palette.text2, "semibold")
            a.includeFontPadding = false
            a.setPadding(Ui.dp(context, 12), Ui.dp(context, 8), Ui.dp(context, 12), Ui.dp(context, 8))
            a.background = Ui.selectableBg(context, true)
            a.isClickable = true
            a.setOnClickListener { action() }
            row.addView(a, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginEnd = Ui.dp(context, -8)
            })
        }
        return row
    }
}
