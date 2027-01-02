package com.manikantlab.openweb.ui.widgets

import android.content.Context
import android.graphics.PorterDuff
import android.text.InputType
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import com.manikantlab.openweb.R
import com.manikantlab.openweb.data.Prefs
import com.manikantlab.openweb.ui.Glass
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
    /** Horizontal swipe on the pill: -1 = previous tab, +1 = next tab. */
    var onSwipeTab: ((Int) -> Unit)? = null
    private var touchDownX = 0f
    private var touchDownY = 0f
    private var swipeHandled = false
    private var glassFocused = false

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(Ui.dp(context, 4), 0, Ui.dp(context, 4), 0)
        elevation = Ui.dp(context, 4).toFloat()
        applyGlassBackground(false)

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
        editText.minWidth = 0
        editText.setPadding(0, 0, 0, 0)
        editText.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        editText.imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        editText.setSelectAllOnFocus(true)
        Ui.mono(editText)
        editText.setTextSize(13.5f)
        addView(editText, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply {
            marginEnd = Ui.dp(context, 4)
        })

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
            glassFocused = hasFocus
            applyGlassBackground(hasFocus)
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

    private fun applyGlassBackground(focused: Boolean) {
        val p = PaletteManager.current(context)
        background = Glass.drawable(context, 24f, p, level = 0)
        outlineProvider = Glass.roundOutline(Ui.dp(context, 24f).toFloat())
        clipToOutline = true
        alpha = if (focused) 1f else 0.96f
    }

    /** Refresh the glass fill when the theme or transparency settings changed. */
    fun refreshGlass() {
        applyGlassBackground(glassFocused)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        val prefs = runCatching { Prefs.get(context) }.getOrNull()
        if (prefs?.swipeAddressBar != true) return super.onInterceptTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchDownX = ev.x
                touchDownY = ev.y
                swipeHandled = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!swipeHandled) {
                    val dx = ev.x - touchDownX
                    val dy = ev.y - touchDownY
                    if (kotlin.math.abs(dx) > Ui.dp(context, 56) && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.6f) {
                        swipeHandled = true
                        editText.clearFocus()
                        Ui.hideKeyboard(editText)
                        onSwipeTab?.invoke(if (dx < 0) 1 else -1)
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> swipeHandled = false
        }
        return super.onInterceptTouchEvent(ev)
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
