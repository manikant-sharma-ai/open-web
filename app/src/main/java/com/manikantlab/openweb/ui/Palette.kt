package com.manikantlab.openweb.ui

import android.app.Activity
import android.content.Context
import android.graphics.PorterDuff
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.manikantlab.openweb.R
import com.manikantlab.openweb.data.Prefs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ThemeMode {
    const val LIGHT = 0
    const val DARK = 1
    const val AMOLED = 2
}

/** Runtime monochrome palette. Pure AMOLED black (#000000) is a first-class mode. */
data class Palette(
    val mode: Int,
    val isLight: Boolean,
    val bg: Int,
    val surface: Int,
    val surface2: Int,
    val text: Int,
    val text2: Int,
    val hint: Int,
    val line: Int,
    val accent: Int,
    val onAccent: Int,
    val danger: Int,
    val scrim: Int
) {
    val isDark: Boolean get() = mode != ThemeMode.LIGHT
    val isAmoled: Boolean get() = mode == ThemeMode.AMOLED
}

object PaletteManager {
    fun current(context: Context): Palette = forMode(Prefs.get(context).themeMode)

    fun forMode(mode: Int): Palette = when (mode) {
        ThemeMode.AMOLED -> Palette(
            mode = ThemeMode.AMOLED, isLight = false,
            bg = 0xFF000000.toInt(), surface = 0xFF070707.toInt(), surface2 = 0xFF111111.toInt(),
            text = 0xFFFFFFFF.toInt(), text2 = 0xFFBDBDBD.toInt(), hint = 0xFF808080.toInt(),
            line = 0xFF1F1F1F.toInt(), accent = 0xFFFFFFFF.toInt(), onAccent = 0xFF000000.toInt(),
            danger = 0xFFFF6B6B.toInt(), scrim = 0xB3000000.toInt()
        )
        ThemeMode.DARK -> Palette(
            mode = ThemeMode.DARK, isLight = false,
            bg = 0xFF0D0D0D.toInt(), surface = 0xFF141414.toInt(), surface2 = 0xFF1C1C1C.toInt(),
            text = 0xFFF5F5F5.toInt(), text2 = 0xFFB8B8B8.toInt(), hint = 0xFF8A8A8A.toInt(),
            line = 0xFF2A2A2A.toInt(), accent = 0xFFF5F5F5.toInt(), onAccent = 0xFF0D0D0D.toInt(),
            danger = 0xFFF2B8B5.toInt(), scrim = 0xB3000000.toInt()
        )
        else -> Palette(
            mode = ThemeMode.LIGHT, isLight = true,
            bg = 0xFFFFFFFF.toInt(), surface = 0xFFFFFFFF.toInt(), surface2 = 0xFFF5F5F5.toInt(),
            text = 0xFF0D0D0D.toInt(), text2 = 0xFF4A4A4A.toInt(), hint = 0xFF8A8A8A.toInt(),
            line = 0xFFE4E4E4.toInt(), accent = 0xFF0D0D0D.toInt(), onAccent = 0xFFFFFFFF.toInt(),
            danger = 0xFFB3261E.toInt(), scrim = 0x66000000.toInt()
        )
    }

    fun nightModeFor(mode: Int): Int =
        if (mode == ThemeMode.LIGHT) AppCompatDelegate.MODE_NIGHT_NO else AppCompatDelegate.MODE_NIGHT_YES

    fun applySystemBars(activity: Activity, palette: Palette) {
        val controller = WindowInsetsControllerCompat(activity.window, activity.window.decorView)
        controller.isAppearanceLightStatusBars = palette.isLight
        controller.isAppearanceLightNavigationBars = palette.isLight
        activity.window.decorView.setBackgroundColor(palette.bg)
    }
}

/** Small UI construction helpers shared by every screen (all typography uses Plus Jakarta Sans). */
object Ui {
    fun dp(context: Context, value: Number): Int =
        (value.toFloat() * context.resources.displayMetrics.density + 0.5f).toInt()

    fun round(context: Context, radiusDp: Float, fill: Int, stroke: Int? = null, strokeDp: Float = 1f): GradientDrawable {
        val d = GradientDrawable()
        d.shape = GradientDrawable.RECTANGLE
        d.cornerRadius = dp(context, radiusDp).toFloat()
        d.setColor(fill)
        if (stroke != null) d.setStroke(dp(context, strokeDp).coerceAtLeast(1), stroke)
        return d
    }

    fun roundTop(context: Context, radiusDp: Float, fill: Int, stroke: Int? = null): GradientDrawable {
        val r = dp(context, radiusDp).toFloat()
        val d = GradientDrawable()
        d.shape = GradientDrawable.RECTANGLE
        d.cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        d.setColor(fill)
        if (stroke != null) d.setStroke(dp(context, 1f).coerceAtLeast(1), stroke)
        return d
    }

    fun font(tv: TextView, weight: String = "regular") {
        val res = when (weight) {
            "bold" -> R.font.jakarta_bold
            "semibold" -> R.font.jakarta_semibold
            "medium" -> R.font.jakarta_medium
            "extrabold" -> R.font.jakarta_extrabold
            else -> R.font.jakarta_regular
        }
        runCatching { tv.typeface = ResourcesCompat.getFont(tv.context, res) }
    }

    fun text(context: Context, value: CharSequence, sizeSp: Float, color: Int, weight: String = "regular"): TextView {
        val tv = TextView(context)
        tv.text = value
        tv.textSize = sizeSp
        tv.setTextColor(color)
        tv.includeFontPadding = false
        font(tv, weight)
        return tv
    }

    fun iconButton(
        context: Context,
        iconRes: Int,
        tint: Int,
        sizeDp: Int = 40,
        iconDp: Int = 24,
        bg: android.graphics.drawable.Drawable? = null,
        paddingDp: Int = 8
    ): ImageButton {
        val b = ImageButton(context)
        b.setImageResource(iconRes)
        b.setColorFilter(tint, PorterDuff.Mode.SRC_IN)
        b.background = bg
        b.scaleType = ImageView.ScaleType.FIT_CENTER
        val p = dp(context, paddingDp)
        b.setPadding(p, p, p, p)
        b.layoutParams = LinearLayout.LayoutParams(dp(context, sizeDp), dp(context, sizeDp))
        return b
    }

    fun image(context: Context, iconRes: Int, tint: Int, sizeDp: Int = 24, paddingDp: Int = 0): ImageView {
        val v = ImageView(context)
        v.setImageResource(iconRes)
        v.setColorFilter(tint, PorterDuff.Mode.SRC_IN)
        v.scaleType = ImageView.ScaleType.FIT_CENTER
        val p = dp(context, paddingDp)
        v.setPadding(p, p, p, p)
        return v
    }

    fun lp(w: Int, h: Int, left: Int = 0, top: Int = 0, right: Int = 0, bottom: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(w, h).apply { setMargins(left, top, right, bottom) }

    fun flp(
        w: Int, h: Int, gravity: Int = -1,
        left: Int = 0, top: Int = 0, right: Int = 0, bottom: Int = 0
    ): android.widget.FrameLayout.LayoutParams = android.widget.FrameLayout.LayoutParams(w, h).apply {
        if (gravity >= 0) this.gravity = gravity
        setMargins(left, top, right, bottom)
    }

    fun margins(view: View, l: Int, t: Int, r: Int, b: Int) {
        val lp = view.layoutParams
        if (lp is ViewGroup.MarginLayoutParams) {
            lp.setMargins(l, t, r, b)
            view.layoutParams = lp
        }
    }

    fun divider(context: Context, color: Int, heightDp: Float = 1f): View {
        val v = View(context)
        v.setBackgroundColor(color)
        v.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(context, heightDp).coerceAtLeast(1))
        return v
    }

    fun hostOf(url: String): String =
        runCatching { android.net.Uri.parse(url).host }.getOrNull()?.removePrefix("www.") ?: url

    fun prettyUrl(url: String): String {
        val cleaned = url.removePrefix("https://").removePrefix("http://").removePrefix("www.")
        return if (cleaned.length > 64) cleaned.take(61) + "…" else cleaned
    }

    fun formatTime(ts: Long): String {
        if (ts <= 0L) return ""
        return SimpleDateFormat("MMM d, yyyy · HH:mm", Locale.getDefault()).format(Date(ts))
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val kb = 1024.0
        if (bytes < kb) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes / kb
        var idx = 0
        while (value >= kb && idx < units.size - 1) {
            value /= kb
            idx++
        }
        return String.format(Locale.US, "%.1f %s", value, units[idx])
    }

    fun clickable(view: View, onClick: () -> Unit) {
        view.isClickable = true
        view.setOnClickListener { onClick() }
    }

    fun centerText(context: Context, value: CharSequence, sizeSp: Float, color: Int, weight: String = "regular"): TextView {
        val tv = text(context, value, sizeSp, color, weight)
        tv.gravity = Gravity.CENTER
        return tv
    }

    /** Native ripple background (borderless or bounded) resolved from the current theme. */
    fun selectableBg(context: Context, borderless: Boolean = true): android.graphics.drawable.Drawable? {
        val tv = android.util.TypedValue()
        val attr = if (borderless) android.R.attr.selectableItemBackgroundBorderless else android.R.attr.selectableItemBackground
        return if (context.theme.resolveAttribute(attr, tv, true)) {
            androidx.core.content.ContextCompat.getDrawable(context, tv.resourceId)
        } else null
    }

    fun hideKeyboard(view: View) {
        val imm = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
        imm?.hideSoftInputFromWindow(view.windowToken, 0)
    }

    fun showKeyboard(view: View) {
        val imm = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
        imm?.showSoftInput(view, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
    }
}
