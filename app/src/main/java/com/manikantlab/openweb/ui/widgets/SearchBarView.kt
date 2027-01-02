package com.manikantlab.openweb.ui.widgets

/*
 * Uiverse.io component: satyamchaudharydev/plastic-bobcat-37
 * https://uiverse.io/satyamchaudharydev/plastic-bobcat-37
 * MIT License — Copyright (c) Uiverse.io / satyamchaudharydev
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

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.PorterDuff
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.AttributeSet
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.view.animation.PathInterpolator
import com.manikantlab.openweb.R
import com.manikantlab.openweb.ui.Glass
import com.manikantlab.openweb.ui.GlassBackdropView
import com.manikantlab.openweb.ui.PaletteManager
import com.manikantlab.openweb.ui.Ui

class SearchBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    val editText: EditText
    private val clearButton: ImageButton
    private val underline: View
    private val searchIcon: ImageView
    private val backdrop: GlassBackdropView
    private val palette = PaletteManager.current(context)
    private val ease = PathInterpolator(0.2f, 0f, 0f, 1f)
    private var underlineAnim: ValueAnimator? = null
    private var underlineWidth = 0

    var onSearch: ((String) -> Unit)? = null
    var onFocusChanged: ((Boolean) -> Unit)? = null

    init {
        backdrop = GlassBackdropView(context)
        addView(backdrop, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        refreshGlassBackground(false)
        clipToOutline = true
        outlineProvider = Glass.roundOutline(Ui.dp(context, 28).toFloat())
        elevation = Ui.dp(context, 3).toFloat()
        isClickable = true

        val row = LinearLayout(context)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(Ui.dp(context, 16), 0, Ui.dp(context, 8), 0)
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        searchIcon = ImageView(context)
        searchIcon.setImageResource(R.drawable.ic_search)
        searchIcon.setColorFilter(palette.text2, PorterDuff.Mode.SRC_IN)
        searchIcon.scaleType = ImageView.ScaleType.FIT_CENTER
        row.addView(searchIcon, LinearLayout.LayoutParams(Ui.dp(context, 20), Ui.dp(context, 20)))

        editText = EditText(context)
        editText.background = null
        editText.hint = "Search or type URL"
        editText.setHintTextColor(palette.hint)
        editText.setTextColor(palette.text)
        editText.textSize = 16f
        editText.isSingleLine = true
        editText.maxLines = 1
        editText.ellipsize = TextUtils.TruncateAt.END
        editText.includeFontPadding = false
        editText.minWidth = 0
        editText.setPadding(0, 0, 0, 0)
        editText.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        editText.imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        editText.setImeActionLabel("Search", EditorInfo.IME_ACTION_SEARCH)
        Ui.font(editText, "medium")
        val editLp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        editLp.setMargins(Ui.dp(context, 10), 0, Ui.dp(context, 6), 0)
        row.addView(editText, editLp)

        clearButton = ImageButton(context)
        clearButton.setImageResource(R.drawable.ic_close)
        clearButton.setColorFilter(palette.text2, PorterDuff.Mode.SRC_IN)
        clearButton.scaleType = ImageView.ScaleType.FIT_CENTER
        clearButton.background = Ui.selectableBg(context, true)
        val cp = Ui.dp(context, 8)
        clearButton.setPadding(cp, cp, cp, cp)
        clearButton.contentDescription = "Clear search"
        clearButton.alpha = 0f
        clearButton.visibility = View.GONE
        row.addView(clearButton, LinearLayout.LayoutParams(Ui.dp(context, 34), Ui.dp(context, 34)))

        editText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = updateClearButton()
        })

        editText.setOnEditorActionListener { _, actionId, event ->
            val enter = event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_GO ||
                actionId == EditorInfo.IME_ACTION_DONE || enter
            ) {
                submit()
                true
            } else false
        }

        editText.setOnFocusChangeListener { _, hasFocus ->
            animateFocus(hasFocus)
            onFocusChanged?.invoke(hasFocus)
        }

        clearButton.setOnClickListener {
            editText.setText("")
            editText.requestFocus()
        }

        // Underline indicator (expands from the centre while focused)
        underline = View(context)
        underline.setBackgroundColor(palette.accent)
        underline.alpha = 0f
        addView(underline, LayoutParams(0, Ui.dp(context, 2), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = Ui.dp(context, 6)
        })
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = resolveSize(Ui.dp(context, 320), widthMeasureSpec)
        val h = resolveSize(Ui.dp(context, 54), heightMeasureSpec)
        super.onMeasure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val target = targetUnderlineWidth(w)
        if (editText.hasFocus()) {
            setUnderlineWidth(target)
            underline.alpha = 1f
        }
    }

    private fun targetUnderlineWidth(totalWidth: Int): Int =
        (totalWidth - Ui.dp(context, 64)).coerceAtLeast(0)

    private fun setUnderlineWidth(width: Int) {
        underlineWidth = width
        val lp = underline.layoutParams
        lp.width = width
        underline.layoutParams = lp
    }

    private fun animateFocus(hasFocus: Boolean) {
        val start = underlineWidth
        val target = if (hasFocus) targetUnderlineWidth(width) else 0
        underlineAnim?.cancel()
        underlineAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 220L
            interpolator = ease
            addUpdateListener {
                val f = it.animatedValue as Float
                setUnderlineWidth((start + (target - start) * f).toInt())
                underline.alpha = if (hasFocus) f else 1f - f
            }
            start()
        }
        refreshGlassBackground(hasFocus)
        clearButton.visibility = if (editText.text.isNotEmpty()) View.VISIBLE else clearButton.visibility
    }

    private fun refreshGlassBackground(focused: Boolean) {
        background = Glass.drawable(context, 28f, palette, level = if (focused) 1 else 0)
        elevation = Ui.dp(context, if (focused) 8 else 3).toFloat()
        backdrop.refreshEffect()
    }

    /** Re-applies the backdrop effect after blur / Reduce Transparency preference changes. */
    fun refreshGlass() {
        refreshGlassBackground(editText.hasFocus())
    }

    private fun updateClearButton() {
        val show = editText.text.isNotEmpty()
        clearButton.animate().cancel()
        if (show) {
            clearButton.visibility = View.VISIBLE
            clearButton.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160L).start()
        } else {
            clearButton.animate().alpha(0f).scaleX(0.6f).scaleY(0.6f).setDuration(140L)
                .withEndAction { if (editText.text.isEmpty()) clearButton.visibility = View.GONE }
                .start()
        }
    }

    private fun submit() {
        val query = editText.text.toString().trim()
        if (query.isEmpty()) return
        editText.clearFocus()
        Ui.hideKeyboard(editText)
        onSearch?.invoke(query)
    }

    fun setText(value: String) {
        editText.setText(value)
        editText.setSelection(editText.text.length)
    }

    fun text(): String = editText.text.toString()

    fun focusSearch() {
        editText.requestFocus()
        editText.setSelection(editText.text.length)
        Ui.showKeyboard(editText)
    }

    /** Programmatic submit (used by the address bar when the home pill is tapped). */
    fun submitExternal(value: String) {
        val query = value.trim()
        if (query.isEmpty()) return
        onSearch?.invoke(query)
    }
}
