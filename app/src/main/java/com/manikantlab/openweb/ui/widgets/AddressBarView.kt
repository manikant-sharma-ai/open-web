package com.manikantlab.openweb.ui.widgets

import android.content.Context
import android.graphics.PorterDuff
import android.text.InputType
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import com.manikantlab.openweb.R
import com.manikantlab.openweb.ui.PaletteManager
import com.manikantlab.openweb.ui.Ui

/**
 * Address pill: lock/search glyph, editable URL field and a reload/stop button.
 * Also shows the HTTPS lock for every loaded page (cleartext HTTP is never loaded).
 */
class AddressBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    private val palette = PaletteManager.current(context)
    val editText: EditText
    private val lead: ImageView
    private val reload: ImageButton

    private var currentUrl = ""
    private var loading = false
    private var homeMode = true

    var onGo: ((String) -> Unit)? = null
    var onReload: (() -> Unit)? = null
    var onFocusChanged: ((Boolean) -> Unit)? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(Ui.dp(context, 4), 0, Ui.dp(context, 4), 0)
        setBackground(Ui.round(context, 24f, palette.surface2, palette.line, 1f))

        lead = ImageView(context)
        lead.setColorFilter(palette.text2, PorterDuff.Mode.SRC_IN)
        lead.scaleType = ImageView.ScaleType.FIT_CENTER
        lead.setImageResource(R.drawable.ic_search)
        addView(
            lead,
            LayoutParams(Ui.dp(context, 18), Ui.dp(context, 18)).apply {
                marginStart = Ui.dp(context, 10)
                marginEnd = Ui.dp(context, 4)
            }
        )

        editText = EditText(context)
        editText.background = null
        editText.hint = "Search or type URL"
        editText.setHintTextColor(palette.hint)
        editText.setTextColor(palette.text)
        editText.textSize = 14f
        editText.isSingleLine = true
        editText.maxLines = 1
        editText.ellipsize = TextUtils.TruncateAt.END
        editText.includeFontPadding = false
        editText.setPadding(0, 0, 0, 0)
        editText.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        editText.imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        editText.setSelectAllOnFocus(true)
        Ui.font(editText, "medium")
        addView(editText, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))

        reload = ImageButton(context)
        reload.scaleType = ImageView.ScaleType.FIT_CENTER
        reload.background = Ui.selectableBg(context, true)
        val rp = Ui.dp(context, 9)
        reload.setPadding(rp, rp, rp, rp)
        reload.setColorFilter(palette.text2, PorterDuff.Mode.SRC_IN)
        reload.setImageResource(R.drawable.ic_reload)
        reload.contentDescription = "Reload"
        addView(reload, LayoutParams(Ui.dp(context, 38), Ui.dp(context, 38)))

        editText.setOnEditorActionListener { _, actionId, event ->
            val enter = event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE ||
                actionId == EditorInfo.IME_ACTION_SEARCH || enter
            ) {
                submit()
                true
            } else false
        }

        editText.setOnFocusChangeListener { _, hasFocus ->
            setBackground(
                Ui.round(
                    context, 24f, palette.surface2,
                    if (hasFocus) palette.accent else palette.line,
                    if (hasFocus) 1.6f else 1f
                )
            )
            if (hasFocus) {
                editText.selectAll()
                postDelayed({ if (editText.hasFocus()) Ui.showKeyboard(editText) }, 90L)
            } else {
                editText.setText(currentUrl)
                editText.setSelection(0)
            }
            onFocusChanged?.invoke(hasFocus)
        }

        reload.setOnClickListener {
            if (editText.hasFocus()) {
                editText.setText(currentUrl)
                clearFocusAndHide()
            } else {
                onReload?.invoke()
            }
        }
    }

    private fun submit() {
        val text = editText.text.toString().trim()
        clearFocusAndHide()
        if (text.isNotEmpty()) onGo?.invoke(text)
    }

    fun clearFocusAndHide() {
        editText.clearFocus()
        Ui.hideKeyboard(editText)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = resolveSize(Ui.dp(context, 320), widthMeasureSpec)
        val h = resolveSize(Ui.dp(context, 46), heightMeasureSpec)
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
        )
    }

    /** Updates the shown URL. Never overwrites what the user is currently typing. */
    fun setUrl(url: String) {
        currentUrl = url
        if (!editText.hasFocus()) {
            editText.setText(url)
            editText.setSelection(0)
        }
    }

    fun url(): String = currentUrl

    fun setHomeMode(home: Boolean) {
        homeMode = home
        lead.setImageResource(if (home) R.drawable.ic_search else R.drawable.ic_lock)
        editText.hint = if (home) "Search or type URL" else null
        if (home) {
            currentUrl = ""
            if (!editText.hasFocus()) editText.setText("")
        }
    }

    fun setLoading(isLoading: Boolean) {
        loading = isLoading
        reload.setImageResource(if (isLoading) R.drawable.ic_close else R.drawable.ic_reload)
        reload.contentDescription = if (isLoading) "Stop loading" else "Reload"
    }

    fun isLoading(): Boolean = loading
}
