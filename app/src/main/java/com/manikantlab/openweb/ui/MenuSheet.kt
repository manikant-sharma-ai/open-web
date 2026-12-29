package com.manikantlab.openweb.ui

import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.manikantlab.openweb.MainActivity
import com.manikantlab.openweb.addCurrentBookmark
import com.manikantlab.openweb.requestQrScan
import com.manikantlab.openweb.toggleImages
import com.manikantlab.openweb.R
import com.manikantlab.openweb.data.Bookmark
import com.manikantlab.openweb.data.MenuCatalog
import com.manikantlab.openweb.data.MenuItem
import com.manikantlab.openweb.data.Security
import com.manikantlab.openweb.ui.widgets.StrokeCheckboxView

/**
 * Bottom-sheet menu: customizable 4-column grid of icons followed by quick access to
 * menu customization and settings.
 */
object MenuSheet {

    fun dispatch(activity: MainActivity, id: String) {
        MenuActions.run(activity, id)
    }

    fun show(activity: MainActivity, old: BottomSheetDialog? = null) {
        old?.dismiss()
        openMenu(activity)
    }

    private fun openMenu(activity: MainActivity) {
        val ctx = activity
        val p = activity.palette
        var dialogRef: BottomSheetDialog? = null
        val d = Sheets.show(
            activity,
            title = "Menu",
            actionLabel = "Customize",
            action = {
                dialogRef?.dismiss()
                Handler(Looper.getMainLooper()).postDelayed({ showCustomize(activity) }, 160L)
            }
        ) { content, dialog ->
            dialogRef = dialog

            // Security strip — locked-on protections
            val strip = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 8), Ui.dp(ctx, 12), Ui.dp(ctx, 8))
                background = Ui.round(ctx, 16f, p.surface2, p.line, 1f)
            }
            strip.addView(Ui.image(ctx, R.drawable.ic_shield, p.text2, 15), LinearLayout.LayoutParams(Ui.dp(ctx, 15), Ui.dp(ctx, 15)))
            val stripText = Ui.text(
                ctx,
                "${activity.prefs.totalTrackers} trackers blocked · HTTPS-only · zero telemetry",
                11.5f, p.text2, "medium"
            )
            stripText.isSingleLine = true
            stripText.ellipsize = TextUtils.TruncateAt.END
            strip.addView(stripText, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = Ui.dp(ctx, 8)
            })
            content.addView(strip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(ctx, 4)
                bottomMargin = Ui.dp(ctx, 8)
            })

            val order = activity.prefs.menuOrder().filter { MenuCatalog.exists(it) && activity.prefs.isMenuEnabled(it) }
            val items = order.mapNotNull { MenuCatalog.item(it) }
            if (items.isEmpty()) {
                val empty = Ui.text(ctx, "Every menu item is hidden. Tap Customize to bring some back.", 13f, p.text2, "regular")
                empty.setPadding(Ui.dp(ctx, 8), Ui.dp(ctx, 18), Ui.dp(ctx, 8), Ui.dp(ctx, 18))
                content.addView(empty)
            }
            var i = 0
            while (i < items.size) {
                val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                for (c in 0 until 4) {
                    if (i < items.size) {
                        val item = items[i]
                        i++
                        row.addView(menuTile(activity, item, dialog), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    } else {
                        row.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
                    }
                }
                content.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = Ui.dp(ctx, 2)
                })
            }

            content.addView(Sheets.divider(ctx), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
                topMargin = Ui.dp(ctx, 12)
            })
            val footer = Sheets.buttonRow(
                ctx,
                Sheets.pill(ctx, "Customize", primary = false) {
                    dialog.dismiss()
                    Handler(Looper.getMainLooper()).postDelayed({ showCustomize(activity) }, 160L)
                },
                Sheets.pill(ctx, "Settings", primary = true) {
                    dialog.dismiss()
                    Handler(Looper.getMainLooper()).postDelayed({ FeatureSheets.showSettings(activity) }, 160L)
                }
            )
            content.addView(footer, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(ctx, 14)
            })
        }
        activity.menuDialog = d
        d.setOnDismissListener { if (activity.menuDialog === d) activity.menuDialog = null }
    }

    private fun menuTile(activity: MainActivity, item: MenuItem, dialog: BottomSheetDialog): LinearLayout {
        val ctx = activity
        val p = activity.palette
        val tile = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(Ui.dp(ctx, 2), Ui.dp(ctx, 8), Ui.dp(ctx, 2), Ui.dp(ctx, 6))
            isClickable = true
            background = Ui.selectableBg(ctx, true)
        }
        val box = FrameLayout(ctx).apply { background = Ui.round(ctx, 16f, p.surface2, p.line, 1f) }
        box.addView(Ui.image(ctx, item.iconRes, p.text, 22), FrameLayout.LayoutParams(Ui.dp(ctx, 22), Ui.dp(ctx, 22), Gravity.CENTER))
        tile.addView(box, LinearLayout.LayoutParams(Ui.dp(ctx, 46), Ui.dp(ctx, 46)))
        val label = Ui.text(ctx, item.title, 10.5f, p.text2, "medium")
        label.gravity = Gravity.CENTER
        label.maxLines = 2
        label.ellipsize = TextUtils.TruncateAt.END
        tile.addView(label, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(ctx, 5)
        })
        tile.contentDescription = item.title
        tile.setOnClickListener {
            dialog.dismiss()
            Handler(Looper.getMainLooper()).postDelayed({ activity.runMenuAction(item.id) }, 170L)
        }
        tile.setOnLongClickListener {
            dialog.dismiss()
            Handler(Looper.getMainLooper()).postDelayed({ showCustomize(activity) }, 160L)
            true
        }
        return tile
    }

    fun showCustomize(activity: MainActivity, old: BottomSheetDialog? = null) {
        old?.dismiss()
        val ctx = activity
        val p = activity.palette
        val prefs = activity.prefs
        var dialogRef: BottomSheetDialog? = null
        val d = Sheets.show(
            activity,
            title = "Customize menu",
            actionLabel = "Reset",
            action = {
                prefs.saveMenuOrder(MenuCatalog.DEFAULT_ORDER)
                MenuCatalog.ITEMS.forEach { prefs.setMenuEnabled(it.id, true) }
                dialogRef?.dismiss()
                Handler(Looper.getMainLooper()).postDelayed({ showCustomize(activity) }, 160L)
            }
        ) { content, dialog ->
            dialogRef = dialog
            val hint = Ui.text(
                ctx,
                "Tap a row to show or hide it. Use the arrows to reorder. Long-press any menu tile to jump here.",
                12.5f, p.text2, "regular"
            )
            hint.setLineSpacing(Ui.dp(ctx, 2).toFloat(), 1f)
            content.addView(hint, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(Ui.dp(ctx, 6), Ui.dp(ctx, 4), Ui.dp(ctx, 6), Ui.dp(ctx, 8))
            })

            val order = prefs.menuOrder()
            var lastSection = ""
            order.forEachIndexed { index, id ->
                val item = MenuCatalog.item(id) ?: return@forEachIndexed
                if (item.section != lastSection) {
                    lastSection = item.section
                    content.addView(Sheets.section(ctx, item.section))
                }
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(Ui.dp(ctx, 4), Ui.dp(ctx, 4), Ui.dp(ctx, 4), Ui.dp(ctx, 4))
                    minimumHeight = Ui.dp(ctx, 52)
                }
                val cb = StrokeCheckboxView(ctx)
                cb.setChecked(prefs.isMenuEnabled(id), false)
                cb.contentDescription = "Show ${item.title}"
                cb.setOnClickListener {
                    prefs.setMenuEnabled(id, cb.checked)
                }
                val up = Ui.iconButton(ctx, R.drawable.ic_chevron_up, if (index > 0) p.text else p.line, 34, 18, Ui.selectableBg(ctx, true), 8)
                up.isEnabled = index > 0
                up.contentDescription = "Move up"
                up.setOnClickListener {
                    val orderNow = prefs.menuOrder()
                    if (index > 0 && index < orderNow.size) {
                        val tmp = orderNow[index - 1]
                        orderNow[index - 1] = orderNow[index]
                        orderNow[index] = tmp
                        prefs.saveMenuOrder(orderNow)
                        dialog.dismiss()
                        Handler(Looper.getMainLooper()).postDelayed({ showCustomize(activity) }, 160L)
                    }
                }
                val down = Ui.iconButton(ctx, R.drawable.ic_chevron_down, if (index < order.size - 1) p.text else p.line, 34, 18, Ui.selectableBg(ctx, true), 8)
                down.isEnabled = index < order.size - 1
                down.contentDescription = "Move down"
                down.setOnClickListener {
                    val orderNow = prefs.menuOrder()
                    if (index >= 0 && index < orderNow.size - 1) {
                        val tmp = orderNow[index + 1]
                        orderNow[index + 1] = orderNow[index]
                        orderNow[index] = tmp
                        prefs.saveMenuOrder(orderNow)
                        dialog.dismiss()
                        Handler(Looper.getMainLooper()).postDelayed({ showCustomize(activity) }, 160L)
                    }
                }
                val icon = Ui.image(ctx, item.iconRes, p.text2, 18)
                val title = Ui.text(ctx, item.title, 14f, p.text, "medium")
                title.isSingleLine = true
                title.ellipsize = TextUtils.TruncateAt.END
                row.addView(icon, LinearLayout.LayoutParams(Ui.dp(ctx, 22), Ui.dp(ctx, 22)).apply { marginEnd = Ui.dp(ctx, 10) })
                row.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(up, LinearLayout.LayoutParams(Ui.dp(ctx, 34), Ui.dp(ctx, 34)))
                row.addView(down, LinearLayout.LayoutParams(Ui.dp(ctx, 34), Ui.dp(ctx, 34)))
                row.addView(cb, LinearLayout.LayoutParams(Ui.dp(ctx, 26), Ui.dp(ctx, 26)).apply { marginStart = Ui.dp(ctx, 6) })
                row.setOnClickListener { cb.performClick() }
                content.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            }
        }
        activity.menuDialog = d
        d.setOnDismissListener { if (activity.menuDialog === d) activity.menuDialog = null }
    }
}

/** Executes any of the 29 customizable menu actions against the running browser. */
object MenuActions {

    fun run(activity: MainActivity, id: String) {
        val tab = activity.activeTab
        val prefs = activity.prefs
        when (id) {
            "new_tab" -> activity.createTab(activate = true)

            "night_mode" -> activity.toggleNightMode()

            "desktop_site" -> {
                if (tab == null || tab.home) {
                    Sheets.toast(activity, "Open a page first")
                    return
                }
                Sheets.simpleListDialog(
                    activity,
                    "User agent",
                    listOf(
                        "Mobile (Android)" to "Default mobile browser identity",
                        "Desktop site" to "Request desktop layouts",
                        "iPhone" to "Safari mobile identity"
                    ),
                    selectedIndex = tab.uaMode
                ) { idx ->
                    tab.uaMode = idx
                    activity.applyTabSettings(tab)
                    activity.reloadActive()
                    Sheets.toast(activity, "User agent updated")
                }
            }

            "print" -> FeatureSheets.printPage(activity)

            "bookmarks" -> FeatureSheets.showBookmarks(activity)

            "add_bookmark" -> activity.addCurrentBookmark()

            "history" -> FeatureSheets.showHistory(activity)

            "downloads" -> FeatureSheets.showDownloads(activity)

            "incognito" -> {
                activity.createTab(incognito = true, activate = true)
                Sheets.toast(activity, "Incognito tab — pages are not saved to history")
            }

            "find_in_page" -> activity.openFindBar()

            "text_size" -> FeatureSheets.showTextSizeDialog(activity)

            "scripts" -> FeatureSheets.showScripts(activity)

            "save_page" -> FeatureSheets.saveCurrentPage(activity)

            "translate" -> FeatureSheets.translatePage(activity)

            "view_source" -> FeatureSheets.viewSource(activity)

            "fullscreen" -> activity.toggleFullscreen()

            "add_to_home" -> FeatureSheets.addCurrentToHome(activity)

            "reader_mode" -> FeatureSheets.readerMode(activity)

            "toggle_images" -> activity.toggleImages()

            "resource_sniffer" -> FeatureSheets.showSniffer(activity)

            "network_log" -> FeatureSheets.showNetworkLog(activity)

            "scan_qr" -> activity.requestQrScan()

            "read_aloud" -> FeatureSheets.readAloud(activity)

            "share" -> FeatureSheets.sharePage(activity)

            "open_external" -> {
                if (tab == null || tab.home || tab.url.isBlank()) {
                    Sheets.toast(activity, "Open a page first")
                    return
                }
                activity.openExternalUrl(tab.url)
            }

            "clear_data" -> Sheets.confirmDialog(
                activity,
                "Clear browsing data?",
                "Cookies, cache, site storage, history and the network log will be erased from this device. Bookmarks, saved pages and preferences are kept.",
                positiveLabel = "Clear data",
                danger = true
            ) {
                activity.clearBrowsingData(clearHistory = true)
                Sheets.toast(activity, "Browsing data cleared")
            }

            "site_config" -> FeatureSheets.showSiteConfig(activity)

            "reload" -> activity.reloadActive()

            "report_abuse" -> FeatureSheets.reportAbuse(activity)
        }
    }

}
