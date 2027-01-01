package com.manikantlab.openweb.ui

import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.manikantlab.openweb.R
import com.manikantlab.openweb.ui.widgets.ToggleSwitchView

/**
 * Reusable black-and-white settings controls built on top of [Sheets] and the live [Palette].
 * The [ToggleSwitchView] is the animated micro-interaction widget; locked security switches are
 * rendered but can never be flipped.
 */
internal object Controls {

    fun toggleRow(
        ctx: Context,
        title: String,
        subtitle: String?,
        checked: Boolean,
        locked: Boolean = false,
        onChange: ((Boolean) -> Unit)? = null
    ): LinearLayout {
        val toggle = ToggleSwitchView(ctx)
        toggle.setChecked(checked, animate = false)
        toggle.locked = locked
        toggle.contentDescription = title
        val row = Sheets.row(ctx, title, subtitle, trailing = toggle)
        row.isClickable = true
        row.background = Ui.selectableBg(ctx, false)
        val handle: () -> Unit = {
            if (locked) {
                Sheets.toast(
                    ctx,
                    if (checked) "Locked on for your security" else "Locked off by design — this can never be enabled"
                )
            } else {
                val next = !toggle.checked
                toggle.setChecked(next, animate = true)
                onChange?.invoke(next)
            }
        }
        row.setOnClickListener { handle() }
        if (!locked) toggle.setOnClickListener { handle() }
        return row
    }

    fun sliderRow(
        ctx: Context,
        title: String,
        min: Int,
        max: Int,
        step: Int,
        value: Int,
        format: (Int) -> String,
        onChange: (Int) -> Unit
    ): LinearLayout {
        val p = PaletteManager.current(ctx)
        val safeStep = step.coerceAtLeast(1)
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(ctx, 8), Ui.dp(ctx, 10), Ui.dp(ctx, 8), Ui.dp(ctx, 6))
        }
        val head = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleView = Ui.text(ctx, title, 14f, p.text, "semibold")
        head.addView(titleView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val valueView = Ui.text(ctx, format(value), 12.5f, p.text2, "semibold")
        head.addView(valueView)
        col.addView(head, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val bar = SeekBar(ctx)
        val steps = ((max - min) / safeStep).coerceAtLeast(1)
        bar.max = steps
        bar.progress = ((value.coerceIn(min, max) - min) / safeStep).coerceIn(0, steps)
        bar.progressTintList = ColorStateList.valueOf(p.accent)
        bar.thumbTintList = ColorStateList.valueOf(p.accent)
        bar.progressBackgroundTintList = ColorStateList.valueOf(p.line)
        bar.setPadding(Ui.dp(ctx, 4), Ui.dp(ctx, 6), Ui.dp(ctx, 4), Ui.dp(ctx, 6))
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser && progress == bar.progress) {
                    // still update label below for initial layout
                }
                val current = (min + progress * safeStep).coerceIn(min, max)
                valueView.text = format(current)
                if (fromUser) onChange(current)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        col.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        return col
    }

    fun segmented(ctx: Context, options: List<String>, selected: Int, onSelect: (Int) -> Unit): LinearLayout {
        val p = PaletteManager.current(ctx)
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        options.forEachIndexed { index, label ->
            val active = index == selected
            val tv = Ui.text(ctx, label, 13f, if (active) p.onAccent else p.text, "semibold")
            tv.gravity = Gravity.CENTER
            tv.setPadding(Ui.dp(ctx, 8), Ui.dp(ctx, 11), Ui.dp(ctx, 8), Ui.dp(ctx, 11))
            tv.background = Ui.round(ctx, 18f, if (active) p.accent else p.surface2, if (active) null else p.line, 1f)
            tv.isClickable = true
            tv.contentDescription = label
            tv.setOnClickListener { if (!active) onSelect(index) }
            row.addView(tv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (index > 0) marginStart = Ui.dp(ctx, 8)
            })
        }
        return row
    }

    /** Glass group card container used to group settings rows. */
    fun glassCard(ctx: Context, content: LinearLayout): LinearLayout {
        val p = PaletteManager.current(ctx)
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, 6), Ui.dp(ctx, 6), Ui.dp(ctx, 6))
            background = Glass.drawable(ctx, 20f, p, level = 1)
        }
        return card
    }

    fun infoCard(ctx: Context, title: String?, body: String, iconRes: Int? = null): LinearLayout {
        val p = PaletteManager.current(ctx)
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 12), Ui.dp(ctx, 14), Ui.dp(ctx, 12))
            background = Glass.drawable(ctx, 18f, p, level = 1)
        }
        if (iconRes != null) {
            val icon = Ui.image(ctx, iconRes, p.text, 18)
            row.addView(icon, LinearLayout.LayoutParams(Ui.dp(ctx, 18), Ui.dp(ctx, 18)).apply {
                topMargin = Ui.dp(ctx, 2)
                marginEnd = Ui.dp(ctx, 10)
            })
        }
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val safeTitle = title.orEmpty()
        if (safeTitle.isNotBlank()) {
            col.addView(Ui.text(ctx, safeTitle, 14f, p.text, "semibold"))
        }
        val bodyView = Ui.text(ctx, body, 12.5f, p.text2, "regular")
        bodyView.setLineSpacing(Ui.dp(ctx, 2).toFloat(), 1f)
        col.addView(bodyView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            if (safeTitle.isNotBlank()) topMargin = Ui.dp(ctx, 4)
        })
        row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        return row
    }

    fun miniButton(ctx: Context, iconRes: Int, description: String, onClick: () -> Unit): ImageButton {
        val p = PaletteManager.current(ctx)
        val b = ImageButton(ctx)
        b.setImageResource(iconRes)
        b.setColorFilter(p.text, android.graphics.PorterDuff.Mode.SRC_IN)
        b.scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        b.background = Ui.selectableBg(ctx, true)
        val pad = Ui.dp(ctx, 9)
        b.setPadding(pad, pad, pad, pad)
        b.contentDescription = description
        b.setOnClickListener { onClick() }
        b.layoutParams = LinearLayout.LayoutParams(Ui.dp(ctx, 38), Ui.dp(ctx, 38))
        return b
    }

    fun dividerSpacer(ctx: Context): View {
        val v = View(ctx)
        v.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
        return v
    }

    fun addSection(ctx: Context, content: LinearLayout, label: String, first: Boolean = false) {
        content.addView(Sheets.section(ctx, label, top = if (first) 6 else 18))
    }

    fun addRow(ctx: Context, content: LinearLayout, view: View, top: Int = 0) {
        content.addView(view, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(ctx, top) })
    }

    fun textButton(ctx: Context, label: String, onClick: () -> Unit): TextView {
        val p = PaletteManager.current(ctx)
        return Sheets.pill(ctx, label, primary = true, onClick = onClick)
    }
}
