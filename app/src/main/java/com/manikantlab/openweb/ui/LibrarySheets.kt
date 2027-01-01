package com.manikantlab.openweb.ui

import android.content.Context
import android.graphics.PorterDuff
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.manikantlab.openweb.MainActivity
import com.manikantlab.openweb.R
import com.manikantlab.openweb.data.Bookmark
import com.manikantlab.openweb.data.DownloadRecord
import com.manikantlab.openweb.data.Downloads
import com.manikantlab.openweb.data.HistoryEntry
import com.manikantlab.openweb.data.NetworkLog
import com.manikantlab.openweb.data.Prefs
import com.manikantlab.openweb.data.SavedPage
import com.manikantlab.openweb.data.Security
import com.manikantlab.openweb.data.Sniffer
import com.manikantlab.openweb.data.TrackerStats
import com.manikantlab.openweb.data.UserScript
import com.manikantlab.openweb.data.TabViewMode
import com.manikantlab.openweb.addCurrentBookmark
import com.manikantlab.openweb.copyToClipboard
import com.manikantlab.openweb.deleteDownloadRecord
import com.manikantlab.openweb.editShortcutDialog
import com.manikantlab.openweb.exportDownloadRecord
import com.manikantlab.openweb.exportDownloadToPublic
import com.manikantlab.openweb.shareDownloadRecord
import com.manikantlab.openweb.openDownloadRecord
import com.manikantlab.openweb.saveCurrentPage
import com.manikantlab.openweb.ui.widgets.AddNewTabView
import com.manikantlab.openweb.ui.widgets.DownloadButtonView
import com.manikantlab.openweb.ui.widgets.SavedPageCardView
import com.manikantlab.openweb.ui.widgets.ToggleSwitchView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Library & data surfaces: bookmarks, history, downloads, saved pages, network log, sniffer,
 * favorites manager, userscripts and the tab switcher.
 */
object LibrarySheets {

    private fun reopen(activity: MainActivity, dialog: BottomSheetDialog, open: () -> Unit) {
        dialog.dismiss()
        Handler(Looper.getMainLooper()).postDelayed(open, 150L)
    }

    private fun openPicked(activity: MainActivity, url: String) {
        if (activity.activeTab?.home == true) activity.navigateInActive(url) else activity.openUrlNewTab(url)
    }

    private fun deleteButton(ctx: Context, description: String, onClick: () -> Unit): ImageButton {
        val p = PaletteManager.current(ctx)
        val b = ImageButton(ctx)
        b.setImageResource(R.drawable.ic_minus)
        b.setColorFilter(p.text2, PorterDuff.Mode.SRC_IN)
        b.scaleType = ImageView.ScaleType.FIT_CENTER
        val pad = Ui.dp(ctx, 8)
        b.setPadding(pad, pad, pad, pad)
        b.background = Ui.selectableBg(ctx, true)
        b.contentDescription = description
        b.setOnClickListener { onClick() }
        b.layoutParams = LinearLayout.LayoutParams(Ui.dp(ctx, 34), Ui.dp(ctx, 34))
        return b
    }

    // ------------------------------------------------------------------ bookmarks

    fun showBookmarks(activity: MainActivity) {
        val ctx = activity
        val p = PaletteManager.current(ctx)
        val prefs = Prefs.get(ctx)
        var ref: BottomSheetDialog? = null
        val dialog = Sheets.show(
            ctx, "Bookmarks",
            actionLabel = "Add current",
            action = {
                ref?.dismiss()
                Handler(Looper.getMainLooper()).postDelayed({ activity.addCurrentBookmark() }, 160L)
            }
        ) { content, d ->
            ref = d
            val items = prefs.bookmarks()
            if (items.isEmpty()) {
                content.addView(
                    Sheets.emptyState(ctx, R.drawable.ic_bookmark, "No bookmarks yet", "Open a page and use Menu → Add bookmark. Bookmarks are stored only on this device."),
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                )
                return@show
            }
            val count = Ui.text(ctx, "${items.size} bookmark${if (items.size == 1) "" else "s"} · on-device", 12f, p.hint, "semibold")
            count.setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, 0), Ui.dp(ctx, 6), Ui.dp(ctx, 6))
            content.addView(count)
            items.forEachIndexed { index, b ->
                val del = deleteButton(ctx, "Delete ${b.title}") {
                    prefs.removeBookmark(b.url)
                    Sheets.toast(ctx, "Bookmark removed")
                    reopen(activity, d) { showBookmarks(activity) }
                }
                content.addView(
                    Sheets.row(ctx, b.title.ifBlank { Security.hostOf(b.url) }, Ui.prettyUrl(b.url), R.drawable.ic_bookmark_filled, del) {
                        d.dismiss()
                        Handler(Looper.getMainLooper()).postDelayed({ openPicked(activity, b.url) }, 150L)
                    }
                )
                if (index < items.lastIndex) content.addView(Sheets.divider(ctx))
            }
        }
    }

    // ------------------------------------------------------------------ history

    fun showHistory(activity: MainActivity) {
        val ctx = activity
        val p = PaletteManager.current(ctx)
        val prefs = Prefs.get(ctx)
        var ref: BottomSheetDialog? = null
        val dialog = Sheets.show(
            ctx, "History",
            actionLabel = "Clear",
            action = {
                ref?.dismiss()
                Handler(Looper.getMainLooper()).postDelayed({
                    Sheets.confirmDialog(
                        ctx, "Clear history?", "All locally stored browsing history will be removed. Bookmarks and saved pages stay intact.",
                        positiveLabel = "Clear", danger = true
                    ) {
                        prefs.clearHistory()
                        showHistory(activity)
                    }
                }, 160L)
            }
        ) { content, d ->
            ref = d
            val items = prefs.history()
            if (items.isEmpty()) {
                content.addView(
                    Sheets.emptyState(ctx, R.drawable.ic_history, "No history", "Pages you visit in normal tabs appear here. Incognito tabs never touch history."),
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                )
                return@show
            }
            val note = Ui.text(ctx, "Stored only on this device · incognito visits are never recorded", 12f, p.hint, "semibold")
            note.setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, 0), Ui.dp(ctx, 6), Ui.dp(ctx, 6))
            content.addView(note)
            val timeFmt = SimpleDateFormat("MMM d · HH:mm", Locale.getDefault())
            items.take(200).forEachIndexed { index, h ->
                val del = deleteButton(ctx, "Remove ${h.title}") {
                    prefs.removeHistory(h.url)
                    reopen(activity, d) { showHistory(activity) }
                }
                val sub = Ui.prettyUrl(h.url) + (if (h.time > 0) " · ${timeFmt.format(Date(h.time))}" else "")
                content.addView(Sheets.row(ctx, h.title.ifBlank { Security.hostOf(h.url) }, sub, R.drawable.ic_history, del) {
                    d.dismiss()
                    Handler(Looper.getMainLooper()).postDelayed({ openPicked(activity, h.url) }, 150L)
                })
                if (index < items.take(200).lastIndex) content.addView(Sheets.divider(ctx))
            }
        }
    }

    // ------------------------------------------------------------------ downloads

    fun showDownloads(activity: MainActivity) {
        val ctx = activity
        val p = PaletteManager.current(ctx)
        val prefs = Prefs.get(ctx)
        var ref: BottomSheetDialog? = null
        val dialog = Sheets.show(
            ctx, "Downloads",
            actionLabel = "Clear",
            action = {
                ref?.dismiss()
                Handler(Looper.getMainLooper()).postDelayed({
                    Sheets.confirmDialog(
                        ctx, "Remove all downloads?", "Every sandboxed file and the download list will be deleted. Files exported to public Downloads are not touched.",
                        positiveLabel = "Delete all", danger = true
                    ) {
                        prefs.downloads().forEach { Downloads.delete(ctx, it) }
                        showDownloads(activity)
                    }
                }, 160L)
            }
        ) { content, d ->
            ref = d
            val items = prefs.downloads()
            val info = Ui.text(ctx, "Sandboxed in ${Downloads.displayLocation()} · only HTTPS · SHA-256 on completion · tap for SHA / pause / resume / share / export", 12f, p.hint, "medium")
            info.setLineSpacing(Ui.dp(ctx, 2).toFloat(), 1f)
            info.setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, 0), Ui.dp(ctx, 6), Ui.dp(ctx, 10))
            content.addView(info)
            if (items.isEmpty()) {
                content.addView(
                    Sheets.emptyState(ctx, R.drawable.ic_download, "No downloads yet", "Files you download are inspected, sandboxed and listed here. Executable and double-extension files are refused."),
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                )
                return@show
            }
            items.forEachIndexed { index, rec ->
                val st = activity.downloadProgress[rec.id]
                val job = Downloads.jobOf(rec.id)
                val running = job != null && st != null && (st.state == Downloads.STATE_RUNNING || st.state == Downloads.STATE_PAUSED)
                val btn = DownloadButtonView(ctx)
                if (running) {
                    btn.setState(DownloadButtonView.State.PROGRESS, st?.progress ?: 0, animate = false)
                    btn.contentDescription = "Download in progress"
                    btn.setOnClickListener {
                        d.dismiss()
                        Handler(Looper.getMainLooper()).postDelayed({ showDownloadOptions(activity, rec) }, 150L)
                    }
                } else {
                    btn.setState(DownloadButtonView.State.OPEN, 100, animate = false)
                    btn.contentDescription = "Open ${rec.name}"
                    btn.setOnClickListener { d.dismiss(); Handler(Looper.getMainLooper()).postDelayed({ activity.openDownloadRecord(rec) }, 140L) }
                }
                val sub = when {
                    running && st?.state == Downloads.STATE_PAUSED -> "Paused · ${st.progress}% · tap for resume / cancel"
                    running -> "Downloading · ${st?.progress ?: 0}% · tap to pause or cancel"
                    else -> Ui.hostOf(rec.url) + " · " + Ui.formatTime(rec.time) + (if (rec.size > 0) " · " + Ui.formatBytes(rec.size) else "")
                }
                val row = Sheets.row(ctx, rec.name, sub, R.drawable.ic_download, btn) {
                    d.dismiss()
                    Handler(Looper.getMainLooper()).postDelayed({
                        if (running) showDownloadOptions(activity, rec) else activity.openDownloadRecord(rec)
                    }, 140L)
                }
                row.setOnLongClickListener {
                    d.dismiss()
                    Handler(Looper.getMainLooper()).postDelayed({ showDownloadOptions(activity, rec) }, 150L)
                    true
                }
                content.addView(row)
                if (index < items.lastIndex) content.addView(Sheets.divider(ctx))
            }
        }
    }

    fun showDownloadOptions(activity: MainActivity, record: DownloadRecord) {
        val ctx = activity
        val p = PaletteManager.current(ctx)
        var ref: BottomSheetDialog? = null
        val dialog = Sheets.show(ctx, record.name) { content, d ->
            ref = d
            val job = Downloads.jobOf(record.id)
            val st = activity.downloadProgress[record.id]
            val active = job != null && (job.state == Downloads.STATE_RUNNING || job.state == Downloads.STATE_PAUSED)

            val meta = Ui.monoText(
                ctx,
                "${Ui.hostOf(record.url)}\n${if (record.size > 0) Ui.formatBytes(record.size) + " · " else ""}${Ui.formatTime(record.time)}",
                11.5f, p.text2
            )
            meta.setLineSpacing(Ui.dp(ctx, 2).toFloat(), 1f)
            meta.setPadding(Ui.dp(ctx, 10), Ui.dp(ctx, 8), Ui.dp(ctx, 10), Ui.dp(ctx, 8))
            meta.background = Glass.drawable(ctx, 14f, p, level = 1)
            Controls.addRow(ctx, content, meta, 4)

            if (record.sha256.isNotBlank()) {
                val sha = Ui.monoText(ctx, "SHA-256\n${record.sha256}", 11f, p.text)
                sha.setLineSpacing(Ui.dp(ctx, 2).toFloat(), 1f)
                sha.setTextIsSelectable(true)
                sha.setPadding(Ui.dp(ctx, 10), Ui.dp(ctx, 8), Ui.dp(ctx, 10), Ui.dp(ctx, 8))
                sha.background = Glass.drawable(ctx, 14f, p, level = 1)
                Controls.addRow(ctx, content, sha, 8)
            } else {
                val shaNote = Ui.text(ctx, if (active) "SHA-256 is computed when the download completes." else "No SHA-256 recorded for this older download.", 11.5f, p.hint, "medium")
                Controls.addRow(ctx, content, shaNote, 8)
            }

            fun action(title: String, sub: String, icon: Int, danger: Boolean = false, run: () -> Unit) {
                content.addView(Sheets.row(ctx, title, sub, icon, if (danger) null else Sheets.chevron(ctx), danger = danger) {
                    d.dismiss()
                    Handler(Looper.getMainLooper()).postDelayed(run, 140L)
                })
                content.addView(Sheets.divider(ctx))
            }

            if (active) {
                val paused = job?.state == Downloads.STATE_PAUSED
                action(
                    if (paused) "Resume download" else "Pause download",
                    if (paused) "Continue from ${st?.progress ?: 0}%" else "Pause at ${st?.progress ?: 0}% · resume from the Manager",
                    if (paused) R.drawable.ic_reload else R.drawable.ic_download
                ) {
                    if (paused) {
                        if (Downloads.resume(record.id)) {
                            activity.downloadProgress[record.id] = MainActivity.DownloadUiState(st?.progress ?: 0, Downloads.STATE_RUNNING, null)
                            Sheets.toast(ctx, "Download resumed")
                        }
                    } else {
                        if (Downloads.pause(record.id)) {
                            activity.downloadProgress[record.id] = MainActivity.DownloadUiState(st?.progress ?: 0, Downloads.STATE_PAUSED, "Paused")
                            Sheets.toast(ctx, "Download paused")
                        }
                    }
                    showDownloadOptions(activity, record)
                }
                action("Cancel download", "Stop and delete the partial sandboxed file", R.drawable.ic_close, danger = true) {
                    Sheets.confirmDialog(ctx, "Cancel download?", "The partial file and its download record will be deleted.", positiveLabel = "Cancel download", negativeLabel = "Keep", danger = true) {
                        Downloads.cancel(ctx, record.id)
                        activity.downloadProgress.remove(record.id)
                        Sheets.toast(ctx, "Download cancelled")
                        showDownloads(activity)
                    }
                }
            } else {
                action("Open", "Open with a system app via secure FileProvider URI" + (if (Downloads.isExecutableName(record.name)) " · confirmation required" else ""), R.drawable.ic_external) {
                    activity.openDownloadRecord(record)
                }
            }

            action("Share file", "Send a copy through Android's share sheet (grants temporary read access)", R.drawable.ic_share) {
                activity.shareDownloadRecord(record)
            }
            action("Export with system picker", "Choose any destination folder through the Storage Access Framework", R.drawable.ic_export) {
                activity.exportDownloadRecord(record)
            }
            action("Export to /sdcard/Download/OpenWeb", "Copy a verified duplicate out of the sandbox (Android 10+)", R.drawable.ic_download) {
                activity.exportDownloadToPublic(record)
            }
            if (record.sha256.isNotBlank()) {
                action("Copy SHA-256", "Copy the on-device hash to the clipboard", R.drawable.ic_source) {
                    activity.copyToClipboard(record.sha256)
                    Sheets.toast(ctx, "SHA-256 copied")
                }
            }
            action("Delete file", "Remove from sandbox and download history", R.drawable.ic_minus, danger = true) {
                activity.deleteDownloadRecord(record)
                showDownloads(activity)
            }
        }
        activity.menuDialog = dialog
        dialog.setOnDismissListener { if (activity.menuDialog === dialog) activity.menuDialog = null }
    }

    // ------------------------------------------------------------------ saved pages

    fun showSavedPages(activity: MainActivity) {
        val ctx = activity
        val p = PaletteManager.current(ctx)
        val prefs = Prefs.get(ctx)
        var ref: BottomSheetDialog? = null
        val dialog = Sheets.show(
            ctx, "Saved pages",
            actionLabel = "Save current",
            action = {
                ref?.dismiss()
                Handler(Looper.getMainLooper()).postDelayed({ activity.saveCurrentPage() }, 160L)
            }
        ) { content, d ->
            ref = d
            val pages = prefs.savedPages()
            if (pages.isEmpty()) {
                content.addView(
                    Sheets.emptyState(ctx, R.drawable.ic_save, "No offline pages", "Use Menu → Save page on any article. Scripts and inline event handlers are stripped before the page is stored."),
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                )
                return@show
            }
            val count = Ui.text(ctx, "${pages.size} offline page${if (pages.size == 1) "" else "s"} · tap to read, star to pin, hold to delete", 12f, p.hint, "medium")
            count.setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, 0), Ui.dp(ctx, 6), Ui.dp(ctx, 8))
            content.addView(count)
            pages.forEach { page ->
                val card = SavedPageCardView(ctx)
                card.bind(page)
                card.onOpen = {
                    d.dismiss()
                    Handler(Looper.getMainLooper()).postDelayed({ activity.openSavedPage(it) }, 150L)
                }
                card.onStar = { pg ->
                    prefs.updateSavedPage(pg.copy(starred = !pg.starred))
                    activity.homeView.refresh()
                    reopen(activity, d) { showSavedPages(activity) }
                }
                card.onLongPress = { pg ->
                    d.dismiss()
                    Handler(Looper.getMainLooper()).postDelayed({
                        Sheets.confirmDialog(
                            ctx, "Delete saved page?", "\"${pg.title}\" will be removed from offline storage.",
                            positiveLabel = "Delete", danger = true
                        ) {
                            prefs.deleteSavedPage(pg.id)
                            runCatching { java.io.File(com.manikantlab.openweb.data.LocalPages.savedDir(ctx), "${pg.id}.html").delete() }
                            activity.homeView.refresh()
                            showSavedPages(activity)
                        }
                    }, 160L)
                }
                content.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = Ui.dp(ctx, 10)
                })
            }
        }
    }

    // ------------------------------------------------------------------ network log

    fun showNetworkLog(activity: MainActivity) {
        val ctx = activity
        val p = PaletteManager.current(ctx)
        var ref: BottomSheetDialog? = null
        val dialog = Sheets.show(
            ctx, "Network log",
            actionLabel = "Clear",
            action = {
                NetworkLog.clear()
                ref?.dismiss()
                Handler(Looper.getMainLooper()).postDelayed({ showNetworkLog(activity) }, 150L)
            }
        ) { content, d ->
            ref = d
            val total = TrackerStats.sessionCount
            val stats = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 12), Ui.dp(ctx, 14), Ui.dp(ctx, 12))
                background = Ui.round(ctx, 16f, p.surface2, p.line, 1f)
            }
            val shield = Ui.image(ctx, R.drawable.ic_shield, p.text, 20)
            stats.addView(shield, LinearLayout.LayoutParams(Ui.dp(ctx, 20), Ui.dp(ctx, 20)))
            val txt = Ui.text(ctx, "$total tracker${if (total == 1) "" else "s"} blocked this session · on-device only", 13f, p.text, "semibold")
            stats.addView(txt, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = Ui.dp(ctx, 10) })
            content.addView(stats, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(ctx, 4)
                bottomMargin = Ui.dp(ctx, 10)
            })
            val entries = NetworkLog.snapshot()
            if (entries.isEmpty()) {
                content.addView(
                    Sheets.emptyState(ctx, R.drawable.ic_network, "No requests captured", "Browse a page and its requests will appear here with blocked trackers clearly marked."),
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                )
                return@show
            }
            val fmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
            entries.take(180).forEachIndexed { index, e ->
                val blocked = e.blocked
                val title = if (e.host.isNotBlank()) e.host else "local request"
                val kind = e.kind.uppercase(Locale.US)
                val sub = (if (blocked) "BLOCKED · " else "") + kind + " · " + e.path.take(64) + " · " + fmt.format(Date(e.time))
                val row = Sheets.row(ctx, title, sub, if (blocked) R.drawable.ic_shield else R.drawable.ic_globe, danger = blocked) {
                    if (!blocked && e.url.startsWith("https://")) {
                        d.dismiss()
                        Handler(Looper.getMainLooper()).postDelayed({ activity.openUrlNewTab(e.url) }, 150L)
                    }
                }
                content.addView(row)
                if (index < entries.take(180).lastIndex) content.addView(Sheets.divider(ctx))
            }
        }
    }

    // ------------------------------------------------------------------ resource sniffer

    fun showSniffer(activity: MainActivity) {
        val ctx = activity
        val p = PaletteManager.current(ctx)
        val prefs = Prefs.get(ctx)
        val dialog = Sheets.show(ctx, "Resource sniffer") { content, d ->
            val entries = NetworkLog.snapshot().filter { !it.blocked && Sniffer.sniffable(it.url) }.distinctBy { it.url }
            val note = Ui.text(
                ctx,
                "Media, documents, images and archives seen in requests during this session. Nothing is uploaded; ${if (prefs.snifferAutoShow) "auto-show is on" else "auto-show is off"} in Advanced.",
                12.5f, p.text2, "medium"
            )
            note.setLineSpacing(Ui.dp(ctx, 2).toFloat(), 1f)
            note.setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, 2), Ui.dp(ctx, 6), Ui.dp(ctx, 10))
            content.addView(note)
            if (entries.isEmpty()) {
                content.addView(
                    Sheets.emptyState(ctx, R.drawable.ic_sniffer, "No sniffable resources yet", "Play a video, open an article with images or load a PDF, then come back here."),
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                )
                return@show
            }
            entries.take(120).forEachIndexed { index, e ->
                val icon = when (e.kind) {
                    "video" -> R.drawable.ic_monitor
                    "audio" -> R.drawable.ic_speaker
                    "image" -> R.drawable.ic_image
                    "file" -> R.drawable.ic_download
                    else -> R.drawable.ic_sniffer
                }
                val name = e.path.substringAfterLast('/').ifBlank { e.host }.take(56)
                val sub = e.kind.uppercase(Locale.US) + " · " + e.host + " · tap to open"
                content.addView(Sheets.row(ctx, name, sub, icon, Sheets.chevron(ctx)) {
                    d.dismiss()
                    Handler(Looper.getMainLooper()).postDelayed({
                        val mime = when (e.kind) {
                            "video" -> "video/*"
                            "audio" -> "audio/*"
                            "image" -> "image/*"
                            "file" -> Downloads.mimeFor(name, "")
                            else -> null
                        }
                        if ((e.kind == "video" || e.kind == "audio") && prefs.externalVideoPlayer && mime != null) {
                            activity.openExternalUrl(e.url, mime)
                        } else {
                            activity.openUrlNewTab(e.url)
                        }
                    }, 150L)
                })
                if (index < entries.take(120).lastIndex) content.addView(Sheets.divider(ctx))
            }
        }
    }

    // ------------------------------------------------------------------ favorites manager

    private fun smallIconButton(ctx: Context, iconRes: Int, description: String, enabled: Boolean = true, onClick: () -> Unit): ImageButton {
        val p = PaletteManager.current(ctx)
        val b = ImageButton(ctx)
        b.setImageResource(iconRes)
        b.setColorFilter(if (enabled) p.text2 else p.hint, PorterDuff.Mode.SRC_IN)
        b.scaleType = ImageView.ScaleType.FIT_CENTER
        b.background = Ui.selectableBg(ctx, true)
        val pad = Ui.dp(ctx, 8)
        b.setPadding(pad, pad, pad, pad)
        b.contentDescription = description
        b.isEnabled = enabled
        b.alpha = if (enabled) 1f else 0.25f
        b.setOnClickListener { onClick() }
        b.layoutParams = LinearLayout.LayoutParams(Ui.dp(ctx, 32), Ui.dp(ctx, 32))
        return b
    }

    fun showShortcutManager(activity: MainActivity) {
        val ctx = activity
        val p = PaletteManager.current(ctx)
        val prefs = Prefs.get(ctx)
        var ref: BottomSheetDialog? = null
        val dialog = Sheets.show(
            ctx, "Favorites",
            actionLabel = "Add",
            action = {
                ref?.dismiss()
                Handler(Looper.getMainLooper()).postDelayed({ activity.editShortcutDialog(-1) }, 160L)
            }
        ) { content, d ->
            ref = d
            val list = prefs.shortcuts()
            val note = Ui.text(ctx, "Up to 12 homescreen tiles · tap arrows to reorder · tap the pencil to rename or change URL", 12f, p.hint, "medium")
            note.setLineSpacing(Ui.dp(ctx, 2).toFloat(), 1f)
            note.setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, 0), Ui.dp(ctx, 6), Ui.dp(ctx, 8))
            content.addView(note)
            if (list.isEmpty()) {
                content.addView(
                    Sheets.emptyState(ctx, R.drawable.ic_plus, "No favorites", "Add your favorite sites for one-tap access from the home screen."),
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                )
                val addBtn = Sheets.pill(ctx, "Add favorite") {
                    d.dismiss()
                    Handler(Looper.getMainLooper()).postDelayed({ activity.editShortcutDialog(-1) }, 160L)
                }
                content.addView(addBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = Ui.dp(ctx, 6)
                })
                return@show
            }
            list.forEachIndexed { index, sc ->
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = Ui.dp(ctx, 58)
                    setPadding(Ui.dp(ctx, 4), Ui.dp(ctx, 6), Ui.dp(ctx, 2), Ui.dp(ctx, 6))
                }
                val glyph = TextView(ctx).apply {
                    text = sc.icon.ifEmpty { sc.label.take(1).uppercase(Locale.getDefault()) }
                    textSize = 17f
                    setTextColor(p.text)
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    Ui.font(this, "semibold")
                    background = Ui.round(ctx, 14f, p.surface2, p.line, 1f)
                }
                row.addView(glyph, LinearLayout.LayoutParams(Ui.dp(ctx, 42), Ui.dp(ctx, 42)))
                val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
                val title = Ui.text(ctx, sc.label, 14.5f, p.text, "semibold")
                title.isSingleLine = true
                title.ellipsize = TextUtils.TruncateAt.END
                col.addView(title, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
                val sub = Ui.text(ctx, Ui.prettyUrl(sc.url), 12f, p.text2, "medium")
                sub.isSingleLine = true
                sub.ellipsize = TextUtils.TruncateAt.END
                col.addView(sub, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = Ui.dp(ctx, 2)
                })
                row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = Ui.dp(ctx, 10)
                    marginEnd = Ui.dp(ctx, 2)
                })
                row.addView(smallIconButton(ctx, R.drawable.ic_chevron_up, "Move up", index > 0) {
                    val updated = list.toMutableList()
                    val moved = updated.removeAt(index)
                    updated.add(index - 1, moved)
                    prefs.saveShortcuts(updated)
                    activity.homeView.refresh()
                    reopen(activity, d) { showShortcutManager(activity) }
                })
                row.addView(smallIconButton(ctx, R.drawable.ic_chevron_down, "Move down", index < list.lastIndex) {
                    val updated = list.toMutableList()
                    val moved = updated.removeAt(index)
                    updated.add(index + 1, moved)
                    prefs.saveShortcuts(updated)
                    activity.homeView.refresh()
                    reopen(activity, d) { showShortcutManager(activity) }
                })
                row.addView(smallIconButton(ctx, R.drawable.ic_edit, "Edit ${sc.label}") {
                    d.dismiss()
                    Handler(Looper.getMainLooper()).postDelayed({ activity.editShortcutDialog(index) }, 160L)
                })
                row.addView(smallIconButton(ctx, R.drawable.ic_minus, "Delete ${sc.label}") {
                    val updated = list.toMutableList()
                    updated.removeAt(index)
                    prefs.saveShortcuts(updated)
                    activity.homeView.refresh()
                    Sheets.toast(ctx, "Favorite removed")
                    reopen(activity, d) { showShortcutManager(activity) }
                })
                content.addView(row)
                if (index < list.lastIndex) content.addView(Sheets.divider(ctx))
            }
            if (list.size < 12) {
                val addBtn = Sheets.pill(ctx, "Add favorite") {
                    d.dismiss()
                    Handler(Looper.getMainLooper()).postDelayed({ activity.editShortcutDialog(-1) }, 160L)
                }
                content.addView(addBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = Ui.dp(ctx, 16)
                })
            } else {
                val full = Ui.centerText(ctx, "12 favorite tiles is the home screen limit", 12f, p.hint, "medium")
                content.addView(full, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = Ui.dp(ctx, 14)
                })
            }
        }
    }

    // ------------------------------------------------------------------ userscripts

    private fun editScriptDialog(activity: MainActivity, existing: com.manikantlab.openweb.data.UserScript?) {
        val ctx = activity
        val prefs = Prefs.get(ctx)
        Sheets.formDialog(
            ctx,
            if (existing == null) "New script" else "Edit script",
            "JavaScript runs locally on HTTPS pages you open. Keep scripts small and only paste code you trust.",
            listOf(
                Sheets.FieldSpec("Name", existing?.name.orEmpty(), "e.g. Hide sticky headers"),
                Sheets.FieldSpec("Domain (optional)", existing?.domain.orEmpty(), "example.com · empty = all HTTPS pages"),
                Sheets.FieldSpec(
                    "JavaScript", existing?.code.orEmpty(), "document.querySelectorAll(...)",
                    android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                )
            ),
            positiveLabel = "Save script"
        ) { values ->
            val name = values[0].trim()
            val domain = values[1].trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore('/').take(120)
            val code = values[2].trim()
            if (name.isEmpty()) return@formDialog "Name is required"
            if (code.isEmpty()) return@formDialog "Script code is required"
            if (domain.any { it.isWhitespace() }) return@formDialog "Domain cannot contain spaces"
            if (code.length > 200_000) return@formDialog "Script is too large (200 KB limit)"
            val list = prefs.scripts().toMutableList()
            if (existing == null) {
                list.add(UserScript(Prefs.makeId("js"), name.take(60), code, true, domain))
            } else {
                val idx = list.indexOfFirst { it.id == existing.id }
                if (idx >= 0) list[idx] = existing.copy(name = name.take(60), code = code, domain = domain)
            }
            prefs.saveScripts(list)
            activity.activeTab?.takeIf { !it.home }?.let { tab ->
                if (prefs.scripts().any { it.enabled && it.name == name }) {
                    // Re-run all enabled scripts immediately, then reload to guarantee a clean slate.
                    tab.webView.reload()
                }
            }
            Sheets.toast(ctx, "Script saved")
            Handler(Looper.getMainLooper()).postDelayed({ showScripts(activity) }, 420L)
            null
        }
    }

    fun showScripts(activity: MainActivity) {
        val ctx = activity
        val p = PaletteManager.current(ctx)
        val prefs = Prefs.get(ctx)
        var ref: BottomSheetDialog? = null
        val dialog = Sheets.show(
            ctx, "Scripts manager",
            actionLabel = "Add",
            action = {
                ref?.dismiss()
                Handler(Looper.getMainLooper()).postDelayed({ editScriptDialog(activity, null) }, 160L)
            }
        ) { content, d ->
            ref = d
            val note = Ui.text(
                ctx,
                "User scripts are installed at document-start and run after page load for matching domains only. Empty domain = every HTTPS page. Tap to edit, hold to delete.",
                12.5f, p.text2, "medium"
            )
            note.setLineSpacing(Ui.dp(ctx, 2).toFloat(), 1f)
            note.setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, 0), Ui.dp(ctx, 6), Ui.dp(ctx, 8))
            content.addView(note)
            val list = prefs.scripts()
            if (list.isEmpty()) {
                content.addView(
                    Sheets.emptyState(ctx, R.drawable.ic_code, "No scripts installed", "Add small JavaScript snippets to adjust pages you visit. Everything runs on-device."),
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                )
                val addBtn = Sheets.pill(ctx, "Add script") {
                    d.dismiss()
                    Handler(Looper.getMainLooper()).postDelayed({ editScriptDialog(activity, null) }, 160L)
                }
                content.addView(addBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
                return@show
            }
            list.forEachIndexed { index, script ->
                val toggle = ToggleSwitchView(ctx)
                toggle.setChecked(script.enabled, animate = false)
                toggle.contentDescription = if (script.enabled) "Disable ${script.name}" else "Enable ${script.name}"
                toggle.setOnClickListener {
                    val next = !toggle.checked
                    toggle.setChecked(next, animate = true)
                    val updated = prefs.scripts().toMutableList()
                    val idx = updated.indexOfFirst { it.id == script.id }
                    if (idx >= 0) {
                        updated[idx] = updated[idx].copy(enabled = next)
                        prefs.saveScripts(updated)
                        if (next) activity.activeTab?.takeIf { !it.home }?.let { activity.injectUserScripts(it) }
                        Sheets.toast(ctx, if (next) "Script enabled · applies on next page load" else "Script disabled")
                    }
                }
                val codePreview = script.code.replace(Regex("\\s+"), " ").take(46)
                val scope = script.domain.ifBlank { "all HTTPS sites" }
                val row = Sheets.row(
                    ctx, script.name,
                    (if (script.enabled) "On · " else "Off · ") + scope + " · " + codePreview,
                    R.drawable.ic_code, toggle
                ) {
                    d.dismiss()
                    Handler(Looper.getMainLooper()).postDelayed({ editScriptDialog(activity, script) }, 160L)
                }
                row.setOnLongClickListener {
                    d.dismiss()
                    Handler(Looper.getMainLooper()).postDelayed({
                        Sheets.confirmDialog(
                            ctx, "Delete script?", "\"${script.name}\" will be removed permanently.",
                            positiveLabel = "Delete", danger = true
                        ) {
                            prefs.saveScripts(prefs.scripts().filter { it.id != script.id })
                            showScripts(activity)
                        }
                    }, 160L)
                    true
                }
                content.addView(row)
                if (index < list.lastIndex) content.addView(Sheets.divider(ctx))
            }
        }
    }

    // ------------------------------------------------------------------ tab switcher

    fun showTabs(activity: MainActivity) {
        val ctx = activity
        val p = PaletteManager.current(ctx)
        val prefs = Prefs.get(ctx)
        val dialog = Sheets.show(ctx, "Tabs") { content, d ->
            val incognitoCount = activity.tabs.count { it.incognito }

            // Live tracker pill
            val pill = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 7), Ui.dp(ctx, 12), Ui.dp(ctx, 7))
                background = Glass.drawable(ctx, 16f, p, level = 1)
            }
            pill.addView(Ui.image(ctx, R.drawable.ic_shield, p.text2, 14), LinearLayout.LayoutParams(Ui.dp(ctx, 14), Ui.dp(ctx, 14)))
            val pillText = Ui.text(ctx, "${TrackerStats.sessionCount} trackers blocked this session", 11.5f, p.text2, "semibold")
            pill.addView(pillText, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = Ui.dp(ctx, 7)
            })
            content.addView(pill, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(ctx, 2)
                bottomMargin = Ui.dp(ctx, 8)
            })

            val actions = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(Ui.dp(ctx, 4), Ui.dp(ctx, 2), Ui.dp(ctx, 4), Ui.dp(ctx, 8))
            }
            // Add New Tab micro-interaction: diagonal wipe + rotating "+" (Uiverse: angry-dragonfly-77, MIT).
            val add = AddNewTabView(ctx)
            add.onTabRequested = {
                d.dismiss()
                Handler(Looper.getMainLooper()).postDelayed({ activity.createTab(activate = true) }, 150L)
            }
            actions.addView(add, LinearLayout.LayoutParams(Ui.dp(ctx, 44), Ui.dp(ctx, 44)))
            val countCol = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            countCol.addView(Ui.text(ctx, "${activity.tabs.size} tab${if (activity.tabs.size == 1) "" else "s"}", 14.5f, p.text, "semibold"))
            countCol.addView(Ui.text(ctx, if (incognitoCount > 0) "$incognitoCount incognito · not saved · FLAG_SECURE" else "Long-press a tab to pin, group or close it", 11.5f, p.text2, "medium"))
            actions.addView(countCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = Ui.dp(ctx, 10)
            })
            val modeNames = listOf("Grid", "List", "Cards")
            val modeIcon = when (prefs.tabViewMode) {
                TabViewMode.LIST -> R.drawable.ic_list
                TabViewMode.CARDS -> R.drawable.ic_tabs
                else -> R.drawable.ic_grid
            }
            val layoutBtn = Ui.iconButton(ctx, modeIcon, p.text, 40, 20, Ui.selectableBg(ctx, true), 10)
            layoutBtn.contentDescription = "Switch tab layout (${modeNames[prefs.tabViewMode]})"
            layoutBtn.setOnClickListener {
                prefs.tabViewMode = (prefs.tabViewMode + 1) % 3
                Sheets.toast(ctx, "Tab layout: ${modeNames[prefs.tabViewMode]}")
                reopen(activity, d) { showTabs(activity) }
            }
            actions.addView(layoutBtn, LinearLayout.LayoutParams(Ui.dp(ctx, 40), Ui.dp(ctx, 40)))
            val incog = Ui.text(ctx, "Incognito +", 12.5f, p.text, "semibold")
            incog.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 9), Ui.dp(ctx, 12), Ui.dp(ctx, 9))
            incog.background = Ui.round(ctx, 18f, p.surface2, p.line, 1f)
            incog.isClickable = true
            incog.setOnClickListener {
                d.dismiss()
                Handler(Looper.getMainLooper()).postDelayed({ activity.openIncognitoWithAuth() }, 150L)
            }
            actions.addView(incog, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = Ui.dp(ctx, 6)
            })
            content.addView(actions, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

            val tabsNow = activity.tabs.toList()
            val activeIdx = activity.activeIndex
            val mode = prefs.tabViewMode

            fun openTab(index: Int) {
                d.dismiss()
                Handler(Looper.getMainLooper()).postDelayed({ activity.switchTo(index) }, 150L)
            }

            fun closeTabAt(index: Int) {
                d.dismiss()
                // Close from the Activity surface so the interactive UNDO toast is immediately visible.
                Handler(Looper.getMainLooper()).postDelayed({ activity.closeTab(index, allowUndo = true) }, 190L)
            }

            fun optionsFor(index: Int) {
                val t = tabsNow.getOrNull(index) ?: return
                d.dismiss()
                Handler(Looper.getMainLooper()).postDelayed({ showTabOptions(activity, t) }, 160L)
            }

            if (mode == TabViewMode.GRID) {
                var i = 0
                while (i < tabsNow.size) {
                    val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                    for (col in 0 until 2) {
                        if (i < tabsNow.size) {
                            val idx = i
                            val card = tabCard(ctx, tabsNow[i], idx, idx == activeIdx, p, TabViewMode.GRID, onOpen = { openTab(idx) }, onClose = { closeTabAt(idx) }, onLong = { optionsFor(idx) })
                            row.addView(card, LinearLayout.LayoutParams(0, Ui.dp(ctx, 122), 1f).apply {
                                if (col == 0) marginEnd = Ui.dp(ctx, 5) else marginStart = Ui.dp(ctx, 5)
                            })
                            i++
                        } else {
                            row.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
                        }
                    }
                    content.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = Ui.dp(ctx, 8)
                    })
                }
            } else {
                tabsNow.forEachIndexed { idx, tab ->
                    val card = tabCard(ctx, tab, idx, idx == activeIdx, p, mode, { openTab(idx) }, { closeTabAt(idx) }, { optionsFor(idx) })
                    content.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = Ui.dp(ctx, 8)
                    })
                }
            }

            if (tabsNow.size > 1) {
                val closeAll = Ui.centerText(ctx, "Close all tabs", 13f, p.danger, "semibold")
                closeAll.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 12), Ui.dp(ctx, 16), Ui.dp(ctx, 12))
                closeAll.isClickable = true
                closeAll.background = Ui.selectableBg(ctx, true)
                closeAll.setOnClickListener {
                    d.dismiss()
                    Handler(Looper.getMainLooper()).postDelayed({
                        Sheets.confirmDialog(ctx, "Close all tabs?", "Every open tab, including incognito tabs, will be closed.", positiveLabel = "Close all", danger = true) {
                            activity.closeAllTabsAndGoHome()
                            activity.homeView.refresh()
                        }
                    }, 160L)
                }
                content.addView(closeAll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = Ui.dp(ctx, 16)
                })
            }
        }
    }

    private fun showTabOptions(activity: MainActivity, tab: MainActivity.BrowserTab) {
        val ctx = activity
        val p = PaletteManager.current(ctx)
        val prefs = Prefs.get(ctx)
        if (!activity.tabs.contains(tab)) return
        Sheets.show(ctx, tab.title.ifBlank { if (tab.home) "New tab" else tab.host() }) { content, d ->
            content.addView(Sheets.row(
                ctx,
                if (tab.pinned) "Unpin tab" else "Pin tab",
                "Pinned tabs stay marked in the switcher and in saved sessions",
                R.drawable.ic_star
            ) {
                tab.pinned = !tab.pinned
                activity.saveSession(force = true)
                Sheets.toast(ctx, if (tab.pinned) "Tab pinned" else "Tab unpinned")
                reopen(activity, d) { showTabs(activity) }
            })
            content.addView(Sheets.divider(ctx))
            content.addView(Sheets.row(
                ctx, if (tab.group.isBlank()) "Add to tab group" else "Group: ${tab.group}",
                "Organise tabs into named groups (saved with the session)", R.drawable.ic_tabs
            ) {
                d.dismiss()
                Handler(Looper.getMainLooper()).postDelayed({
                    Sheets.formDialog(
                        activity, "Tab group", "Give this tab a group name. Leave blank to remove it from its group.",
                        listOf(Sheets.FieldSpec("Group name", tab.group, "e.g. Research"))
                    ) { values ->
                        tab.group = values[0].trim().take(28)
                        activity.saveSession(force = true)
                        null
                    }
                }, 150L)
            })
            content.addView(Sheets.divider(ctx))
            content.addView(Sheets.row(
                ctx, "Close tab", "Close this tab (incognito tabs never show UNDO)", R.drawable.ic_close, danger = true
            ) {
                val idx = activity.tabs.indexOf(tab)
                d.dismiss()
                if (idx >= 0) Handler(Looper.getMainLooper()).postDelayed({ activity.closeTab(idx, allowUndo = true) }, 160L)
            })
            val meta = Ui.monoText(ctx, "${tab.host().ifBlank { "home" }}\n${tab.url.ifBlank { "about:blank" }}", 11f, p.hint)
            meta.setLineSpacing(Ui.dp(ctx, 2).toFloat(), 1f)
            Controls.addRow(ctx, content, meta, 12)
        }
    }

    private fun tabCard(
        ctx: Context,
        tab: MainActivity.BrowserTab,
        index: Int,
        active: Boolean,
        p: Palette,
        mode: Int,
        onOpen: () -> Unit,
        onClose: () -> Unit,
        onLong: () -> Unit
    ): LinearLayout {
        val vertical = mode != TabViewMode.LIST
        val card = LinearLayout(ctx).apply {
            orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = if (vertical) Gravity.TOP else Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 10), Ui.dp(ctx, 8), Ui.dp(ctx, 10))
            background = Glass.drawable(ctx, 18f, p, level = if (active) 1 else 0)
            isClickable = true
            isLongClickable = true
            setOnClickListener { onOpen() }
            setOnLongClickListener { onLong(); true }
        }
        if (active) {
            val outline = android.graphics.drawable.GradientDrawable()
            outline.shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            outline.cornerRadius = Ui.dp(ctx, 18).toFloat()
            outline.setColor(android.graphics.Color.TRANSPARENT)
            outline.setStroke(Ui.dp(ctx, 1.4f).coerceAtLeast(1), p.accent)
            card.foreground = outline
        }
        if (!vertical) {
            val badge = TextView(ctx).apply {
                text = (index + 1).toString()
                textSize = 13f
                setTextColor(if (active) p.onAccent else p.text2)
                gravity = Gravity.CENTER
                includeFontPadding = false
                Ui.font(this, "bold")
                background = Ui.round(ctx, 10f, if (active) p.accent else p.surface2, if (active) null else p.line, 1f)
            }
            card.addView(badge, LinearLayout.LayoutParams(Ui.dp(ctx, 36), Ui.dp(ctx, 36)))
        }
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        if (vertical) {
            val topRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val num = TextView(ctx).apply {
                text = (index + 1).toString()
                textSize = 11f
                setTextColor(if (active) p.onAccent else p.text2)
                gravity = Gravity.CENTER
                includeFontPadding = false
                Ui.font(this, "bold")
                background = Ui.round(ctx, 8f, if (active) p.accent else p.surface2, if (active) null else p.line, 1f)
            }
            topRow.addView(num, LinearLayout.LayoutParams(Ui.dp(ctx, 24), Ui.dp(ctx, 24)))
            val labels = buildList {
                if (tab.incognito) add("INCOGNITO")
                if (tab.pinned) add("PINNED")
                if (tab.group.isNotBlank()) add(tab.group.uppercase(Locale.getDefault()))
                if (active) add("ACTIVE")
            }.joinToString(" · ")
            val flag = Ui.text(ctx, labels, 9.5f, if (tab.incognito) p.text else p.hint, "bold")
            flag.letterSpacing = 0.06f
            flag.isSingleLine = true
            flag.ellipsize = TextUtils.TruncateAt.END
            topRow.addView(flag, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = Ui.dp(ctx, 6)
            })
            topRow.addView(smallIconButton(ctx, R.drawable.ic_close, "Close tab ${index + 1}", true, onClose))
            card.addView(topRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            col.addView(Ui.text(ctx, tab.title.ifBlank { if (tab.home) "New tab" else tab.host() }, 13.5f, p.text, "semibold").apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setLineSpacing(Ui.dp(ctx, 1).toFloat(), 1f)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(ctx, 8)
            })
            val meta = Ui.text(ctx, if (tab.home) "Home surface" else tab.host(), 11f, p.text2, "medium")
            meta.isSingleLine = true
            meta.ellipsize = TextUtils.TruncateAt.END
            col.addView(meta, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(ctx, 4)
            })
            card.addView(col, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        } else {
            val labels = buildList {
                if (tab.incognito) add("Incognito")
                if (tab.pinned) add("Pinned")
                if (tab.group.isNotBlank()) add(tab.group)
            }.joinToString(" · ")
            col.addView(Ui.text(ctx, tab.title.ifBlank { if (tab.home) "New tab" else tab.host() }, 14.5f, p.text, "semibold").apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            val meta = Ui.text(ctx, (if (labels.isNotEmpty()) "$labels · " else "") + (if (tab.home) "Home surface" else tab.host()), 12f, p.text2, "medium")
            meta.isSingleLine = true
            meta.ellipsize = TextUtils.TruncateAt.END
            col.addView(meta, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(ctx, 3)
            })
            card.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = Ui.dp(ctx, 10)
            })
            card.addView(smallIconButton(ctx, R.drawable.ic_close, "Close tab ${index + 1}", true, onClose))
        }
        return card
    }
}
