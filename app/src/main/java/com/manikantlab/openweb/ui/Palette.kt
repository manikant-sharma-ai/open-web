package com.manikantlab.openweb.ui

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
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
    const val SYSTEM = 0
    const val LIGHT = 1
    const val DARK = 2
    const val AMOLED = 3
}

/** Runtime monochrome palette. Dark and Pure AMOLED both sit on a #000000 base. */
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
    val isDark: Boolean get() = !isLight
    val isAmoled: Boolean get() = mode == ThemeMode.AMOLED
}

object PaletteManager {
    fun current(context: Context): Palette {
        val prefs = Prefs.get(context)
        val mode = prefs.themeMode
        val resolved = if (mode == ThemeMode.SYSTEM) {
            val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            if (night) ThemeMode.DARK else ThemeMode.LIGHT
        } else mode
        return forMode(resolved)
    }

    fun forMode(mode: Int): Palette = when (mode) {
        ThemeMode.AMOLED -> Palette(
            mode = ThemeMode.AMOLED, isLight = false,
            bg = 0xFF000000.toInt(), surface = 0xFF0E0E0E.toInt(), surface2 = 0xFF181818.toInt(),
            text = 0xFFFFFFFF.toInt(), text2 = 0xFFA3A3A3.toInt(), hint = 0xFF737373.toInt(),
            line = 0x26FFFFFF, accent = 0xFFFFFFFF.toInt(), onAccent = 0xFF000000.toInt(),
            danger = 0xFFFFFFFF.toInt(), scrim = 0xB3000000.toInt()
        )
        ThemeMode.DARK -> Palette(
            mode = ThemeMode.DARK, isLight = false,
            bg = 0xFF000000.toInt(), surface = 0xFF0E0E0E.toInt(), surface2 = 0xFF181818.toInt(),
            text = 0xFFFFFFFF.toInt(), text2 = 0xFFA3A3A3.toInt(), hint = 0xFF737373.toInt(),
            line = 0x26FFFFFF, accent = 0xFFFFFFFF.toInt(), onAccent = 0xFF000000.toInt(),
            danger = 0xFFFFFFFF.toInt(), scrim = 0xB3000000.toInt()
        )
        else -> Palette(
            mode = ThemeMode.LIGHT, isLight = true,
            bg = 0xFFFFFFFF.toInt(), surface = 0xFFFFFFFF.toInt(), surface2 = 0xFFF5F5F5.toInt(),
            text = 0xFF000000.toInt(), text2 = 0xFF5A5A5A.toInt(), hint = 0xFF8A8A8A.toInt(),
            line = 0x1A000000, accent = 0xFF000000.toInt(), onAccent = 0xFFFFFFFF.toInt(),
            danger = 0xFF000000.toInt(), scrim = 0x66000000.toInt()
        )
    }

    fun nightModeFor(mode: Int): Int = when (mode) {
        ThemeMode.SYSTEM -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        ThemeMode.LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
        else -> AppCompatDelegate.MODE_NIGHT_YES
    }

    fun applySystemBars(activity: Activity, palette: Palette) {
        val controller = WindowInsetsControllerCompat(activity.window, activity.window.decorView)
        controller.isAppearanceLightStatusBars = palette.isLight
        controller.isAppearanceLightNavigationBars = palette.isLight
        activity.window.decorView.setBackgroundColor(palette.bg)
    }
}

/** Small UI construction helpers shared by every screen (Plus Jakarta Sans / Inter + mono utility). */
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

    private fun jakartaRes(weight: String): Int = when (weight) {
        "bold" -> R.font.jakarta_bold
        "semibold" -> R.font.jakarta_semibold
        "medium" -> R.font.jakarta_medium
        "extrabold" -> R.font.jakarta_extrabold
        else -> R.font.jakarta_regular
    }

    private fun systemTypeface(weight: String): Typeface {
        val w = when (weight) {
            "bold" -> 700
            "extrabold" -> 800
            "semibold" -> 600
            "medium" -> 500
            else -> 400
        }
        return if (Build.VERSION.SDK_INT >= 28) {
            Typeface.create(Typeface.SANS_SERIF, w, false)
        } else {
            Typeface.create(
                if (w >= 600) "sans-serif-medium" else "sans-serif",
                if (w >= 700) Typeface.BOLD else Typeface.NORMAL
            )
        }
    }

    /** Applies the selected UI typeface family (Plus Jakarta Sans / Inter / System / Monospace). */
    fun font(tv: TextView, weight: String = "regular") {
        val family = runCatching { Prefs.get(tv.context).fontFamily }.getOrDefault(0)
        runCatching {
            tv.typeface = when (family) {
                1 -> ResourcesCompat.getFont(tv.context, R.font.inter_variable) ?: systemTypeface(weight)
                2 -> systemTypeface(weight)
                3 -> Typeface.MONOSPACE
                else -> ResourcesCompat.getFont(tv.context, jakartaRes(weight)) ?: systemTypeface(weight)
            }
        }
    }

    /** Monospace typeface for URLs, logs and SHA-256 hashes. */
    fun mono(tv: TextView) {
        runCatching { tv.typeface = Typeface.MONOSPACE }
    }

    /** Monospace EditText (address bar / URL inputs). */
    fun mono(edit: android.widget.EditText) {
        runCatching { edit.typeface = Typeface.MONOSPACE }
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

    fun monoText(context: Context, value: CharSequence, sizeSp: Float, color: Int, weight: String = "regular"): TextView {
        val tv = text(context, value, sizeSp, color, weight)
        mono(tv)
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
