package com.manikantlab.openweb.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.manikantlab.openweb.R
import com.manikantlab.openweb.data.Prefs

/**
 * Small, dependency-free builders for Open Web's bottom sheets and dialogs.
 * Everything is constructed in code against the live [Palette] so Light / Dark / AMOLED
 * switch instantly without fighting XML themes.
 */
object Sheets {

    fun show(
        activity: AppCompatActivity,
        title: String,
        actionLabel: String? = null,
        action: (() -> Unit)? = null,
        builder: (LinearLayout, BottomSheetDialog) -> Unit
    ): BottomSheetDialog {
        // Activity lifecycle guard: never build/show a sheet on a finishing or destroyed activity.
        if (activity.isFinishing || activity.isDestroyed) return BottomSheetDialog(activity)
        val p = PaletteManager.current(activity)
        val ctx = activity
        val dialog = BottomSheetDialog(ctx)
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = Glass.drawable(ctx, 26f, p)
            clipToOutline = true
            outlineProvider = Glass.roundOutline(Ui.dp(ctx, 26f).toFloat())
        }

        val handle = View(ctx)
        handle.background = Ui.round(ctx, 3f, p.line)
        root.addView(handle, LinearLayout.LayoutParams(Ui.dp(ctx, 38), Ui.dp(ctx, 4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = Ui.dp(ctx, 10)
            bottomMargin = Ui.dp(ctx, 4)
        })

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(ctx, 20), Ui.dp(ctx, 8), Ui.dp(ctx, 14), Ui.dp(ctx, 8))
        }
        val titleView = Ui.text(ctx, title, 19f, p.text, "bold")
        titleView.isSingleLine = true
        titleView.ellipsize = TextUtils.TruncateAt.END
        header.addView(titleView, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        if (actionLabel != null && action != null) {
            val act = Ui.text(ctx, actionLabel, 13f, p.text, "semibold")
            act.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 8), Ui.dp(ctx, 12), Ui.dp(ctx, 8))
            act.background = Ui.round(ctx, 16f, p.surface2, p.line, 1f)
            act.isClickable = true
            act.setOnClickListener { action() }
            header.addView(act)
        }
        val close = Ui.iconButton(ctx, R.drawable.ic_close, p.text2, 36, 18, Ui.selectableBg(ctx, true), 9)
        close.contentDescription = "Close"
        close.setOnClickListener { dialog.dismiss() }
        header.addView(close, LinearLayout.LayoutParams(Ui.dp(ctx, 36), Ui.dp(ctx, 36)).apply {
            marginStart = Ui.dp(ctx, 6)
        })
        root.addView(header, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        val scroll = ScrollView(ctx).apply {
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            isVerticalScrollBarEnabled = false
            clipToPadding = false
        }
        val content = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 2), Ui.dp(ctx, 16), Ui.dp(ctx, 22))
        }
        scroll.addView(content, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // Keep sheet content clear of the status bar / display cutout at the top and gesture /
        // 3-button navigation bars at the bottom, including edge-to-edge Android 15 windows.
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            v.setPadding(0, maxOf(bars.top, cutout.top), 0, bars.bottom)
            insets
        }

        dialog.setContentView(root)
        builder(content, dialog)
        dialog.setOnShowListener {
            val sheetView = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            sheetView?.setBackgroundColor(Color.TRANSPARENT)
            sheetView?.let {
                val behavior = BottomSheetBehavior.from(it)
                behavior.isFitToContents = true
                behavior.skipCollapsed = true
                behavior.state = BottomSheetBehavior.STATE_EXPANDED
                behavior.maxHeight = (ctx.resources.displayMetrics.heightPixels * 0.92f).toInt()
            }
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            applyGlassWindow(dialog)
            ViewCompat.requestApplyInsets(root)
        }
        dialog.show()
        return dialog
    }

    /** Dismiss [old] and open a fresh sheet on the next frame (avoids overlapping window animations). */
    fun replace(old: BottomSheetDialog?, open: () -> Unit) {
        old?.dismiss()
        Handler(Looper.getMainLooper()).postDelayed(open, 140L)
    }

    fun section(ctx: Context, label: String, top: Int = 16): TextView {
        val p = PaletteManager.current(ctx)
        val tv = Ui.text(ctx, label.uppercase(), 11f, p.hint, "semibold")
        tv.letterSpacing = 0.12f
        tv.setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, top), Ui.dp(ctx, 6), Ui.dp(ctx, 8))
        return tv
    }

    fun divider(ctx: Context): View {
        val p = PaletteManager.current(ctx)
        val v = View(ctx)
        v.setBackgroundColor(p.line)
        v.layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 1).apply {
            setMargins(Ui.dp(ctx, 6), 0, Ui.dp(ctx, 6), 0)
        }
        return v
    }

    fun row(
        ctx: Context,
        title: String,
        subtitle: String? = null,
        iconRes: Int? = null,
        trailing: View? = null,
        danger: Boolean = false,
        onClick: (() -> Unit)? = null
    ): LinearLayout {
        val p = PaletteManager.current(ctx)
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = Ui.dp(ctx, 56)
            setPadding(Ui.dp(ctx, if (iconRes == null) 8 else 6), Ui.dp(ctx, 9), Ui.dp(ctx, 8), Ui.dp(ctx, 9))
        }
        if (iconRes != null) {
            val box = FrameLayout(ctx)
            box.background = Ui.round(ctx, 12f, p.surface2, p.line, 1f)
            val icon = Ui.image(ctx, iconRes, if (danger) p.danger else p.text, 20)
            box.addView(icon, FrameLayout.LayoutParams(Ui.dp(ctx, 20), Ui.dp(ctx, 20), Gravity.CENTER))
            row.addView(box, LinearLayout.LayoutParams(Ui.dp(ctx, 38), Ui.dp(ctx, 38)).apply {
                marginEnd = Ui.dp(ctx, 12)
            })
        }
        val textCol = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val titleView = Ui.text(ctx, title, 15f, if (danger) p.danger else p.text, "semibold")
        textCol.addView(titleView, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        if (!subtitle.isNullOrBlank()) {
            val sub = Ui.text(ctx, subtitle, 12f, p.text2, "regular")
            sub.setLineSpacing(Ui.dp(ctx, 1).toFloat(), 1f)
            textCol.addView(sub, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(ctx, 2)
            })
        }
        row.addView(textCol, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        if (trailing != null) {
            row.addView(trailing, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginStart = Ui.dp(ctx, 10)
            })
        }
        if (onClick != null) {
            row.isClickable = true
            row.background = Ui.selectableBg(ctx, false)
            row.setOnClickListener { onClick() }
            row.setPadding(Ui.dp(ctx, if (iconRes == null) 10 else 6), Ui.dp(ctx, 9), Ui.dp(ctx, 10), Ui.dp(ctx, 9))
        }
        return row
    }

    fun chevron(ctx: Context): ImageView {
        val p = PaletteManager.current(ctx)
        return Ui.image(ctx, R.drawable.ic_chevron_right, p.hint, 18)
    }

    fun pill(ctx: Context, label: String, primary: Boolean = true, onClick: () -> Unit): TextView {
        val p = PaletteManager.current(ctx)
        val tv = Ui.text(ctx, label, 14f, if (primary) p.onAccent else p.text, "semibold")
        tv.gravity = Gravity.CENTER
        tv.setPadding(Ui.dp(ctx, 20), Ui.dp(ctx, 12), Ui.dp(ctx, 20), Ui.dp(ctx, 12))
        tv.background = if (primary) Ui.round(ctx, 24f, p.accent) else Ui.round(ctx, 24f, Color.TRANSPARENT, p.line, 1.2f)
        tv.isClickable = true
        tv.setOnClickListener { onClick() }
        return tv
    }

    fun buttonRow(ctx: Context, vararg views: View): LinearLayout {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        views.forEachIndexed { i, v ->
            row.addView(v, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i > 0) marginStart = Ui.dp(ctx, 10)
            })
        }
        return row
    }

    fun field(
        ctx: Context,
        label: String,
        value: String = "",
        hint: String = "",
        inputType: Int = InputType.TYPE_CLASS_TEXT
    ): Pair<LinearLayout, EditText> {
        val p = PaletteManager.current(ctx)
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val labelView = Ui.text(ctx, label, 12f, p.text2, "semibold")
        col.addView(labelView, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val multiline = (inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
        val edit = EditText(ctx).apply {
            setText(value)
            setHint(hint)
            setHintTextColor(p.hint)
            setTextColor(p.text)
            textSize = if (multiline) 13.5f else 15f
            if (multiline) {
                setSingleLine(false)
                minLines = 5
                gravity = Gravity.TOP or Gravity.START
                setHorizontallyScrolling(false)
            } else {
                setSingleLine(true)
            }
            setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 12), Ui.dp(ctx, 14), Ui.dp(ctx, 12))
            background = Ui.round(ctx, 14f, p.surface2, p.line, 1.2f)
            this.inputType = inputType
            Ui.font(this, "medium")
        }
        col.addView(edit, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(ctx, 6)
        })
        return col to edit
    }

    fun spacer(ctx: Context, heightDp: Int): View {
        val v = View(ctx)
        v.layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(ctx, heightDp))
        return v
    }

    fun emptyState(ctx: Context, iconRes: Int, title: String, subtitle: String): LinearLayout {
        val p = PaletteManager.current(ctx)
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(Ui.dp(ctx, 20), Ui.dp(ctx, 34), Ui.dp(ctx, 20), Ui.dp(ctx, 34))
        }
        val box = FrameLayout(ctx)
        box.background = Ui.round(ctx, 22f, p.surface2, p.line, 1f)
        box.addView(Ui.image(ctx, iconRes, p.text2, 28), FrameLayout.LayoutParams(Ui.dp(ctx, 28), Ui.dp(ctx, 28), Gravity.CENTER))
        col.addView(box, LinearLayout.LayoutParams(Ui.dp(ctx, 64), Ui.dp(ctx, 64)))
        val t = Ui.centerText(ctx, title, 16f, p.text, "semibold")
        col.addView(t, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(ctx, 14) })
        val s = Ui.centerText(ctx, subtitle, 13f, p.text2, "regular")
        s.setLineSpacing(Ui.dp(ctx, 2).toFloat(), 1f)
        col.addView(s, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(ctx, 5) })
        return col
    }

    // ------------------------------------------------------------------ dialogs

    class FieldSpec(
        val label: String,
        val value: String = "",
        val hint: String = "",
        val inputType: Int = InputType.TYPE_CLASS_TEXT
    )

    /**
     * Styled multi-field dialog. [onSubmit] returns an error string to keep the dialog open,
     * or null when the input has been accepted.
     */
    fun formDialog(
        activity: AppCompatActivity,
        title: String,
        message: String? = null,
        fields: List<FieldSpec>,
        positiveLabel: String = "Save",
        negativeLabel: String = "Cancel",
        onSubmit: (List<String>) -> String?
    ): Dialog {
        if (activity.isFinishing || activity.isDestroyed) return Dialog(activity)
        val ctx = activity
        val p = PaletteManager.current(ctx)
        val dialog = Dialog(ctx)
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = Glass.drawable(ctx, 24f, p, level = 1)
            setPadding(Ui.dp(ctx, 22), Ui.dp(ctx, 22), Ui.dp(ctx, 22), Ui.dp(ctx, 18))
        }
        root.addView(Ui.text(ctx, title, 19f, p.text, "bold"))
        if (!message.isNullOrBlank()) {
            val msg = Ui.text(ctx, message, 13f, p.text2, "regular")
            msg.setLineSpacing(Ui.dp(ctx, 2).toFloat(), 1f)
            root.addView(msg, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(ctx, 6)
            })
        }
        val edits = mutableListOf<EditText>()
        fields.forEachIndexed { i, spec ->
            val (col, edit) = field(ctx, spec.label, spec.value, spec.hint, spec.inputType)
            edits.add(edit)
            root.addView(col, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = if (i == 0) Ui.dp(ctx, 16) else Ui.dp(ctx, 12)
            })
        }
        val error = Ui.text(ctx, "", 12.5f, p.danger, "medium")
        error.visibility = View.GONE
        root.addView(error, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(ctx, 10)
        })
        val buttons = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setGravity(Gravity.END)
        }
        val cancel = Ui.text(ctx, negativeLabel, 14f, p.text2, "semibold")
        cancel.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 11), Ui.dp(ctx, 16), Ui.dp(ctx, 11))
        cancel.isClickable = true
        cancel.setOnClickListener { dialog.dismiss() }
        buttons.addView(cancel)
        val ok = Ui.text(ctx, positiveLabel, 14f, p.onAccent, "semibold")
        ok.setPadding(Ui.dp(ctx, 20), Ui.dp(ctx, 11), Ui.dp(ctx, 20), Ui.dp(ctx, 11))
        ok.background = Ui.round(ctx, 22f, p.accent)
        ok.isClickable = true
        buttons.addView(ok, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginStart = Ui.dp(ctx, 6)
        })
        root.addView(buttons, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(ctx, 16)
        })

        ok.setOnClickListener {
            val values = edits.map { it.text.toString() }
            val err = onSubmit(values)
            if (err == null) dialog.dismiss() else {
                error.text = err
                error.visibility = View.VISIBLE
            }
        }
        dialog.setContentView(root)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog.setOnShowListener { applyGlassWindow(dialog) }
        dialog.show()
        val width = (ctx.resources.displayMetrics.widthPixels * 0.9f).toInt()
        dialog.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        if (edits.isNotEmpty()) {
            edits.first().requestFocus()
            edits.first().setSelection(edits.first().text.length)
        }
        return dialog
    }

    fun confirmDialog(
        activity: AppCompatActivity,
        title: String,
        message: String,
        positiveLabel: String = "Confirm",
        negativeLabel: String = "Cancel",
        danger: Boolean = false,
        onConfirm: () -> Unit
    ): Dialog {
        if (activity.isFinishing || activity.isDestroyed) return Dialog(activity)
        val ctx = activity
        val p = PaletteManager.current(ctx)
        val dialog = Dialog(ctx)
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = Glass.drawable(ctx, 24f, p, level = 1)
            setPadding(Ui.dp(ctx, 22), Ui.dp(ctx, 22), Ui.dp(ctx, 22), Ui.dp(ctx, 18))
        }
        root.addView(Ui.text(ctx, title, 19f, p.text, "bold"))
        val msg = Ui.text(ctx, message, 13.5f, p.text2, "regular")
        msg.setLineSpacing(Ui.dp(ctx, 2).toFloat(), 1f)
        root.addView(msg, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(ctx, 8)
        })
        val buttons = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val cancel = Ui.text(ctx, negativeLabel, 14f, p.text2, "semibold")
        cancel.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 11), Ui.dp(ctx, 16), Ui.dp(ctx, 11))
        cancel.isClickable = true
        cancel.setOnClickListener { dialog.dismiss() }
        buttons.addView(cancel)
        val ok = Ui.text(ctx, positiveLabel, 14f, p.onAccent, "semibold")
        ok.setPadding(Ui.dp(ctx, 20), Ui.dp(ctx, 11), Ui.dp(ctx, 20), Ui.dp(ctx, 11))
        ok.background = Ui.round(ctx, 22f, if (danger) p.danger else p.accent)
        ok.isClickable = true
        ok.setOnClickListener {
            dialog.dismiss()
            onConfirm()
        }
        buttons.addView(ok, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginStart = Ui.dp(ctx, 6)
        })
        root.addView(buttons, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(ctx, 16)
        })
        dialog.setContentView(root)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.setOnShowListener { applyGlassWindow(dialog) }
        dialog.show()
        dialog.window?.setLayout((ctx.resources.displayMetrics.widthPixels * 0.88f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        return dialog
    }

    fun simpleListDialog(
        activity: AppCompatActivity,
        title: String,
        options: List<Pair<String, String?>>,
        selectedIndex: Int = -1,
        onPick: (Int) -> Unit
    ): BottomSheetDialog {
        return show(activity, title) { content, dialog ->
            val ctx = activity
            options.forEachIndexed { i, (label, sub) ->
                val p = PaletteManager.current(ctx)
                val trailing = if (i == selectedIndex) {
                    Ui.image(ctx, R.drawable.ic_check, p.accent, 18)
                } else null
                content.addView(
                    row(ctx, label, sub, trailing = trailing) {
                        dialog.dismiss()
                        Handler(Looper.getMainLooper()).postDelayed({
                            if (!activity.isFinishing && !activity.isDestroyed) onPick(i)
                        }, 140L)
                    }
                )
                if (i < options.size - 1) content.addView(divider(ctx))
            }
        }
    }

    /** Enables real blur-behind on Android 12+ for dialogs and bottom sheets. */
    private fun applyGlassWindow(dialog: Dialog) {
        val w = dialog.window ?: return
        if (Build.VERSION.SDK_INT >= 31) {
            val ctx = dialog.context.applicationContext ?: dialog.context
            val spec = Glass.spec(ctx)
            val radiusPx = if (spec.solid || spec.blurDp <= 0) 0 else (spec.blurDp * ctx.resources.displayMetrics.density).toInt()
            runCatching {
                if (radiusPx > 0) w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                w.attributes = w.attributes.apply { blurBehindRadius = radiusPx }
            }
        }
    }

    fun toast(ctx: Context, message: String) {
        runCatching {
            android.widget.Toast.makeText(ctx.applicationContext ?: ctx, message, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    fun colorFilter(ctx: Context, view: ImageButton, color: Int) {
        view.setColorFilter(color, PorterDuff.Mode.SRC_IN)
    }
}
