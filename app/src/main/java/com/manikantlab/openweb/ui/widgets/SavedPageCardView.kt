package com.manikantlab.openweb.ui.widgets

/*
 * Uiverse.io component: arthur_6104/grumpy-pug-86
 * https://uiverse.io/arthur_6104/grumpy-pug-86
 * MIT License — Copyright (c) Uiverse.io / arthur_6104
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of this software
 * and associated documentation files (the "Software"), to deal in the Software without
 * restriction, including without limitation the rights to use, copy, modify, merge, publish,
 * distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the
 * Software is furnished to do so, subject to the following conditions: The above copyright
 * notice and this permission notice shall be included in all copies or substantial portions of
 * the Software. THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND.
 *
 * Re-implemented natively in Kotlin for Open Web (Black & White + Liquid Glass).
 */

import android.content.Context
import android.graphics.PorterDuff
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.manikantlab.openweb.R
import com.manikantlab.openweb.data.SavedPage
import com.manikantlab.openweb.ui.Glass
import com.manikantlab.openweb.ui.PaletteManager
import com.manikantlab.openweb.ui.Ui

class SavedPageCardView(context: Context) : LinearLayout(context) {

    private val palette = PaletteManager.current(context)
    private val star: ImageButton
    private val urlPill: TextView
    private val titleView: TextView
    private val metaView: TextView
    private val pageChip: TextView

    var page: SavedPage? = null
        private set

    var onOpen: ((SavedPage) -> Unit)? = null
    var onStar: ((SavedPage) -> Unit)? = null
    var onLongPress: ((SavedPage) -> Unit)? = null

    init {
        orientation = VERTICAL
        background = Glass.drawable(context, 20f, palette, level = 1)
        outlineProvider = Glass.roundOutline(Ui.dp(context, 20).toFloat())
        clipToOutline = true
        isClickable = true
        isLongClickable = true

        // Rounded tab-header strip
        val header = LinearLayout(context)
        header.orientation = HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(Ui.dp(context, 12), Ui.dp(context, 8), Ui.dp(context, 6), Ui.dp(context, 8))
        header.background = Ui.roundTop(context, 16f, if (palette.isLight) 0x14000000 else 0x14FFFFFF)
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        val back = Ui.image(context, R.drawable.ic_arrow_back, palette.hint, 15)
        back.alpha = 0.55f
        header.addView(back, LayoutParams(Ui.dp(context, 16), Ui.dp(context, 16)).apply { marginEnd = Ui.dp(context, 6) })
        val fwd = Ui.image(context, R.drawable.ic_arrow_forward, palette.hint, 15)
        fwd.alpha = 0.4f
        header.addView(fwd, LayoutParams(Ui.dp(context, 16), Ui.dp(context, 16)).apply { marginEnd = Ui.dp(context, 10) })

        urlPill = TextView(context)
        urlPill.setTextColor(palette.text2)
        urlPill.textSize = 11.5f
        urlPill.isSingleLine = true
        urlPill.ellipsize = TextUtils.TruncateAt.END
        urlPill.includeFontPadding = false
        urlPill.setPadding(Ui.dp(context, 10), Ui.dp(context, 5), Ui.dp(context, 10), Ui.dp(context, 5))
        urlPill.background = Ui.round(context, 12f, palette.bg, palette.line, 1f)
        Ui.mono(urlPill)
        header.addView(urlPill, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        star = ImageButton(context)
        star.scaleType = ImageView.ScaleType.FIT_CENTER
        val sp = Ui.dp(context, 7)
        star.setPadding(sp, sp, sp, sp)
        star.background = Ui.selectableBg(context, true)
        star.setImageResource(R.drawable.ic_star)
        star.setColorFilter(palette.hint, PorterDuff.Mode.SRC_IN)
        header.addView(star, LayoutParams(Ui.dp(context, 34), Ui.dp(context, 34)).apply { marginStart = Ui.dp(context, 4) })

        // Body
        val body = LinearLayout(context)
        body.orientation = VERTICAL
        body.setPadding(Ui.dp(context, 16), Ui.dp(context, 14), Ui.dp(context, 16), Ui.dp(context, 14))
        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        titleView = Ui.text(context, "", 15f, palette.text, "semibold")
        titleView.maxLines = 2
        titleView.ellipsize = TextUtils.TruncateAt.END
        titleView.setLineSpacing(Ui.dp(context, 2).toFloat(), 1f)
        body.addView(titleView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // Browser-preview skeleton lines
        val line1 = View(context)
        line1.background = Ui.round(context, 4f, palette.surface2)
        body.addView(line1, LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(context, 8)).apply { topMargin = Ui.dp(context, 12) })
        val line2 = View(context)
        line2.background = Ui.round(context, 4f, palette.surface2)
        body.addView(line2, LayoutParams(Ui.dp(context, 148), Ui.dp(context, 8)).apply { topMargin = Ui.dp(context, 6) })

        val metaRow = LinearLayout(context)
        metaRow.orientation = HORIZONTAL
        metaRow.gravity = Gravity.CENTER_VERTICAL
        body.addView(metaRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(context, 12) })

        metaView = Ui.text(context, "", 11.5f, palette.hint, "medium")
        metaView.isSingleLine = true
        metaView.ellipsize = TextUtils.TruncateAt.END
        metaRow.addView(metaView, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = Ui.dp(context, 8) })

        pageChip = Ui.text(context, "Offline page", 10.5f, palette.text2, "semibold")
        pageChip.includeFontPadding = false
        pageChip.setPadding(Ui.dp(context, 9), Ui.dp(context, 4), Ui.dp(context, 9), Ui.dp(context, 4))
        pageChip.background = Ui.round(context, 10f, palette.surface2, palette.line, 1f)
        metaRow.addView(pageChip)

        setOnClickListener { page?.let { onOpen?.invoke(it) } }
        setOnLongClickListener {
            page?.let { onLongPress?.invoke(it) }
            true
        }
        star.setOnClickListener { page?.let { onStar?.invoke(it) } }
    }

    fun bind(p: SavedPage) {
        page = p
        titleView.text = p.title.ifBlank { "Saved page" }
        urlPill.text = Ui.prettyUrl(p.url).ifBlank { "openweb.local" }
        star.setImageResource(if (p.starred) R.drawable.ic_star_filled else R.drawable.ic_star)
        star.setColorFilter(if (p.starred) palette.accent else palette.hint, PorterDuff.Mode.SRC_IN)
        star.contentDescription = if (p.starred) "Remove star" else "Star page"
        metaView.text = "Saved " + Ui.formatTime(p.savedAt)
    }
}
