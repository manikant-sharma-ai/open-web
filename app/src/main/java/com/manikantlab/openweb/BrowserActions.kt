package com.manikantlab.openweb

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import androidx.core.content.FileProvider
import com.journeyapps.barcodescanner.ScanOptions
import com.manikantlab.openweb.data.Bookmark
import com.manikantlab.openweb.data.DownloadRecord
import com.manikantlab.openweb.data.Downloads
import com.manikantlab.openweb.data.Prefs
import com.manikantlab.openweb.data.Security
import com.manikantlab.openweb.data.SiteConfig
import com.manikantlab.openweb.data.Vault
import com.manikantlab.openweb.ui.PaletteManager
import com.manikantlab.openweb.ui.Sheets
import com.manikantlab.openweb.ui.Ui
import com.manikantlab.openweb.ui.widgets.DownloadButtonView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.Locale

// ---------------------------------------------------------------------------------------------
// Downloads (sandboxed), favorites, wallpaper & logo pickers, bookmarks import/export,
// full profile backup/restore, QR, translation, default-browser role, storage tools.
// ---------------------------------------------------------------------------------------------

internal fun MainActivity.handleDownload(
    url: String,
    contentDisposition: String?,
    mimetype: String?,
    contentLength: Long
) {
    val trimmed = url.trim()
    if (!trimmed.startsWith("https://", true) && !trimmed.startsWith("http://", true)) {
        Sheets.toast(this, "Blocked unsupported download source")
        return
    }
    val secure = Downloads.httpsOnly(trimmed)
    if (secure == null) {
        Sheets.toast(this, "Only HTTPS downloads are allowed")
        return
    }
    if (Security.isPrivateUrl(secure) && !prefs.isDevAllowed(secure)) {
        Sheets.toast(this, "Blocked download from a private / local-network host")
        return
    }
    if (!mimetype.isNullOrBlank() && mimetype.startsWith("video/", true) && prefs.externalVideoPlayer) {
        openExternalUrl(secure, mimetype)
        return
    }
    val guessed = runCatching { URLUtil.guessFileName(secure, contentDisposition, mimetype) }.getOrDefault("download")
    val safe = Downloads.sanitizeFilename(guessed, secure)
    if (safe == null) {
        Sheets.toast(this, "Blocked potentially unsafe download filename or type")
        return
    }
    startDownloadFlow(secure, safe, mimetype, contentLength)
}

internal fun MainActivity.startDownloadFlow(rawUrl: String, suggested: String, mime: String?, contentLength: Long) {
    val ctx = this
    val p = palette
    val button = DownloadButtonView(ctx)
    button.setState(DownloadButtonView.State.DOWNLOAD, 0, animate = false)
    var status: android.widget.TextView? = null
    var shaView: android.widget.TextView? = null
    var controls: android.widget.LinearLayout? = null
    var pauseBtn: android.widget.TextView? = null
    var currentRecord: DownloadRecord? = null
    var dialogRef: com.google.android.material.bottomsheet.BottomSheetDialog? = null

    val dialog = Sheets.show(ctx, "Download") { content, d ->
        dialogRef = d
        val title = Ui.text(ctx, suggested, 16f, p.text, "bold")
        title.maxLines = 2
        content.addView(title, android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        val host = Ui.text(ctx, Ui.hostOf(rawUrl), 12.5f, p.text2, "medium")
        content.addView(host, android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(ctx, 4) })

        val st = Ui.text(ctx, "Preparing secure download…", 13.5f, p.text2, "medium")
        st.setLineSpacing(Ui.dp(ctx, 2).toFloat(), 1f)
        status = st
        content.addView(st, android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(ctx, 16) })

        shaView = Ui.monoText(ctx, "", 11.5f, p.hint)
        shaView?.visibility = android.view.View.GONE
        content.addView(shaView, android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(ctx, 8) })

        button.layoutParams = android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(ctx, 46)
        ).apply { topMargin = Ui.dp(ctx, 14) }
        button.contentDescription = "Download controls"
        content.addView(button)

        val ctr = android.widget.LinearLayout(ctx).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            visibility = android.view.View.VISIBLE
        }
        pauseBtn = Sheets.pill(ctx, "Pause", primary = false) {
            val rec = currentRecord ?: return@pill
            val stNow = downloadProgress[rec.id]?.state ?: Downloads.STATE_RUNNING
            if (stNow == Downloads.STATE_PAUSED) {
                if (Downloads.resume(rec.id)) {
                    pauseBtn?.text = "Pause"
                    status?.text = "Resuming securely…"
                }
            } else {
                if (Downloads.pause(rec.id)) {
                    pauseBtn?.text = "Resume"
                    status?.text = "Paused · resume any time before leaving this sheet"
                }
            }
        }
        val cancelBtn = Sheets.pill(ctx, "Cancel", primary = false) {
            val rec = currentRecord
            if (rec != null) Downloads.cancel(ctx, rec.id)
            d.dismiss()
            Sheets.toast(ctx, "Download cancelled")
        }
        ctr.addView(pauseBtn, android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        ctr.addView(cancelBtn, android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = Ui.dp(ctx, 8)
        })
        controls = ctr
        content.addView(ctr, android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(ctx, 10) })

        button.setOnClickListener {
            if (button.state == DownloadButtonView.State.OPEN) {
                currentRecord?.let { openDownloadRecord(it) }
                d.dismiss()
            } else if (button.state == DownloadButtonView.State.DOWNLOAD) {
                d.dismiss()
            }
        }

        val note = Ui.text(
            ctx,
            "Sandboxed · saved inside ${Downloads.displayLocation()}. Executable and double-extension files are refused. Use Downloads to view the SHA-256, share, or export a copy.",
            11.5f, p.hint, "medium"
        )
        note.setLineSpacing(Ui.dp(ctx, 2).toFloat(), 1f)
        content.addView(note, android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(ctx, 14) })
    }

    val started = Downloads.start(ctx, rawUrl, suggested, mime, contentLength) { record, progress, state, message ->
        currentRecord = record
        downloadProgress[record.id] = MainActivity.DownloadUiState(progress, state, message)
        when (state) {
            Downloads.STATE_RUNNING -> {
                if (progress >= 0) {
                    button.setState(DownloadButtonView.State.PROGRESS, progress)
                    status?.text = "Downloading securely · $progress%"
                } else {
                    button.setState(DownloadButtonView.State.PROGRESS, 12)
                    status?.text = "Downloading securely…"
                }
                pauseBtn?.text = "Pause"
            }
            Downloads.STATE_PAUSED -> {
                button.setState(DownloadButtonView.State.PROGRESS, progress)
                pauseBtn?.text = "Resume"
                status?.text = "Paused · ${record.name}"
            }
            Downloads.STATE_DONE -> {
                button.setState(DownloadButtonView.State.OPEN, 100)
                status?.text = "Saved to sandbox · ${record.name}"
                controls?.visibility = android.view.View.GONE
                if (record.sha256.isNotBlank()) {
                    shaView?.text = "SHA-256\n${record.sha256}"
                    shaView?.visibility = android.view.View.VISIBLE
                }
                pauseBtn?.text = "Pause"
            }
            else -> {
                button.setState(DownloadButtonView.State.DOWNLOAD, 0)
                status?.text = "Download failed · ${message ?: "unknown error"}"
                controls?.visibility = android.view.View.GONE
            }
        }
    }
    if (!started) {
        dialog.dismiss()
        Sheets.toast(ctx, "Download blocked by security policy")
    }
}

internal fun MainActivity.openDownloadRecord(record: DownloadRecord) {
    fun proceed() {
        val file = Downloads.fileFor(this, record)
        if (file == null) {
            Sheets.toast(this, "File is no longer in the sandbox")
            return
        }
        val mime = Downloads.mimeFor(record.name, record.mime)
        val uri = try {
            FileProvider.getUriForFile(this, "$packageName.files", file)
        } catch (t: Throwable) {
            Sheets.toast(this, "Could not open sandboxed file")
            return
        }
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            startActivity(Intent.createChooser(view, "Open ${record.name}"))
        } catch (t: Throwable) {
            Sheets.toast(this, "No app can open this file")
        }
    }
    if (Downloads.isExecutableName(record.name)) {
        Sheets.confirmDialog(
            this,
            "Open executable file?",
            "\"${record.name}\" looks like an executable or installer. Opening it can run code outside Open Web. Only continue if you trust the source and verified its SHA-256.",
            positiveLabel = "Open anyway",
            danger = true
        ) { proceed() }
    } else {
        proceed()
    }
}

internal fun MainActivity.shareDownloadRecord(record: DownloadRecord) {
    val file = Downloads.fileFor(this, record) ?: run {
        Sheets.toast(this, "File is no longer in the sandbox")
        return
    }
    val uri = runCatching { FileProvider.getUriForFile(this, "$packageName.files", file) }.getOrNull() ?: run {
        Sheets.toast(this, "Could not share sandboxed file")
        return
    }
    val send = Intent(Intent.ACTION_SEND).apply {
        type = Downloads.mimeFor(record.name, record.mime)
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, record.name)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        startActivity(Intent.createChooser(send, "Share ${record.name}"))
    } catch (t: Throwable) {
        Sheets.toast(this, "No app can receive this file")
    }
}

/** SAF export — the user picks the destination through the system document picker. */
internal fun MainActivity.exportDownloadRecord(record: DownloadRecord) {
    if (Downloads.fileFor(this, record) == null) {
        Sheets.toast(this, "File is no longer in the sandbox")
        return
    }
    pendingExportRecord = record
    val mime = Downloads.mimeFor(record.name, record.mime)
    runCatching { exportDownloadLauncher.launch("${record.name}") }.onFailure {
        pendingExportRecord = null
        Sheets.toast(this, "No document picker available on this device")
    }
}

internal fun MainActivity.exportDownloadToPublic(record: DownloadRecord) {
    val path = Downloads.exportToPublicDownloads(this, record)
    if (path == null) {
        Sheets.toast(this, "Export to public Downloads needs Android 10+ and an intact sandboxed file")
    } else {
        Sheets.toast(this, "Exported to $path")
    }
}

internal fun MainActivity.deleteDownloadRecord(record: DownloadRecord) {
    Downloads.delete(this, record)
    downloadProgress.remove(record.id)
    Sheets.toast(this, "Download deleted")
}

// ------------------------------------------------------------------ favorites

internal fun MainActivity.editShortcutDialog(index: Int) {
    val list = prefs.shortcuts()
    val editing = if (index in list.indices) list[index] else null
    Sheets.formDialog(
        this,
        if (editing == null) "Add favorite" else "Edit favorite",
        "Favorites appear as a customizable grid on the home screen. URLs are always upgraded to HTTPS.",
        listOf(
            Sheets.FieldSpec("Name", editing?.label.orEmpty(), "e.g. Wikipedia"),
            Sheets.FieldSpec("URL", editing?.url.orEmpty(), "example.com or https://…", android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI),
            Sheets.FieldSpec("Icon letter (optional)", editing?.icon.orEmpty(), "One character")
        ),
        positiveLabel = if (editing == null) "Add" else "Save"
    ) { values ->
        val label = values[0].trim()
        val rawUrl = values[1].trim()
        if (label.isEmpty()) return@formDialog "Name is required"
        if (label.length > 28) return@formDialog "Keep the name under 28 characters"
        if (rawUrl.isEmpty()) return@formDialog "URL is required"
        val normalized = if (rawUrl.startsWith("http://", true) || rawUrl.startsWith("https://", true)) Security.httpsUpgrade(rawUrl) else "https://$rawUrl"
        if (!Security.looksLikeUrl(normalized)) return@formDialog "Enter a valid http(s) address"
        val icon = values[2].trim().take(1).uppercase(Locale.getDefault()).ifEmpty { label.take(1).uppercase(Locale.getDefault()) }
        val updated = list.toMutableList()
        val shortcut = com.manikantlab.openweb.data.Shortcut(label, normalized, icon)
        if (editing == null) updated.add(shortcut) else updated[index] = shortcut
        prefs.saveShortcuts(updated.take(12))
        homeView.refresh()
        null
    }
}

// ------------------------------------------------------------------ wallpaper & custom logo

internal fun MainActivity.pickWallpaper() {
    wallpaperLauncher.launch("image/*")
}

internal fun MainActivity.handleWallpaperPicked(uri: Uri) {
    val target = File(filesDir, "wallpaper.jpg")
    val tmp = File(cacheDir, "wallpaper_import.tmp")
    val ok = runCatching {
        val input = contentResolver.openInputStream(uri) ?: return@runCatching false
        input.use { inp ->
            tmp.outputStream().use { out ->
                val buf = ByteArray(32 * 1024)
                var total = 0L
                while (true) {
                    val n = inp.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > 25L * 1024L * 1024L) return@runCatching false
                    out.write(buf, 0, n)
                }
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(tmp.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching false
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        true
    }.getOrDefault(false)
    if (!ok) {
        runCatching { tmp.delete() }
        Sheets.toast(this, "Could not use that image as wallpaper")
        return
    }
    homeView.refresh()
    Sheets.toast(this, "Wallpaper updated · adjust dim and blur in Appearance")
}

internal fun MainActivity.resetWallpaper() {
    val file = File(filesDir, "wallpaper.jpg")
    if (file.exists()) file.delete()
    homeView.refresh()
    Sheets.toast(this, "Wallpaper reset to plain background")
}

internal fun MainActivity.pickCustomLogo() {
    customLogoLauncher.launch("image/*")
}

internal fun MainActivity.handleCustomLogoPicked(uri: Uri) {
    val target = File(filesDir, "custom_logo.img")
    val tmp = File(cacheDir, "logo_import.tmp")
    val ok = runCatching {
        val input = contentResolver.openInputStream(uri) ?: return@runCatching false
        input.use { inp ->
            tmp.outputStream().use { out ->
                val buf = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val n = inp.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > 5L * 1024L * 1024L) return@runCatching false
                    out.write(buf, 0, n)
                }
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(tmp.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching false
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        true
    }.getOrDefault(false)
    if (!ok) {
        runCatching { tmp.delete() }
        Sheets.toast(this, "Could not use that image as the logo")
        return
    }
    prefs.logoMode = 1
    homeView.refresh()
    Sheets.toast(this, "Custom home logo updated")
}

// ------------------------------------------------------------------ bookmarks import / export

internal fun MainActivity.requestBookmarkExport(format: String) {
    if (prefs.bookmarks().isEmpty()) {
        Sheets.toast(this, "No bookmarks to export yet")
        return
    }
    if (format == "html") exportHtmlLauncher.launch("open-web-bookmarks.html") else exportJsonLauncher.launch("open-web-bookmarks.json")
}

internal fun MainActivity.requestBookmarkImport() {
    importBookmarksLauncher.launch(arrayOf("application/json", "text/html", "text/plain", "*/*"))
}

internal fun MainActivity.writeBookmarkExport(uri: Uri, format: String) {
    val items = prefs.bookmarks()
    val text = if (format == "html") {
        val sb = StringBuilder()
        sb.append("<!DOCTYPE NETSCAPE-Bookmark-file-1>\n")
        sb.append("<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">\n")
        sb.append("<TITLE>Open Web Bookmarks</TITLE>\n<H1>Open Web Bookmarks</H1>\n<DL><p>\n")
        items.forEach { b ->
            sb.append("    <DT><A HREF=\"${Security.escapeHtml(b.url)}\" ADD_DATE=\"${b.time / 1000}\">${Security.escapeHtml(b.title)}</A>\n")
        }
        sb.append("</DL><p>\n")
        sb.toString()
    } else {
        val arr = JSONArray()
        items.forEach { b ->
            arr.put(JSONObject().put("title", b.title).put("url", b.url).put("time", b.time))
        }
        JSONObject().put("app", "Open Web").put("format", 1).put("exportedAt", System.currentTimeMillis()).put("bookmarks", arr).toString(2)
    }
    val ok = runCatching {
        contentResolver.openOutputStream(uri, "wt")?.bufferedWriter(Charsets.UTF_8)?.use { it.write(text) }
            ?: error("no stream")
    }.isSuccess
    Sheets.toast(this, if (ok) "Bookmarks exported as ${format.uppercase(Locale.US)}" else "Could not export bookmarks")
}

internal fun MainActivity.importBookmarksFrom(uri: Uri) {
    val text = readTextUri(uri, 5_000_000)
    if (text.isBlank()) {
        Sheets.toast(this, "Could not read that file")
        return
    }
    val found = mutableListOf<Bookmark>()
    val trimmed = text.trimStart()
    if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
        runCatching {
            val arr: JSONArray = if (trimmed.startsWith("{")) {
                val obj = JSONObject(trimmed)
                obj.optJSONArray("bookmarks") ?: obj.optJSONArray("items") ?: JSONArray()
            } else JSONArray(trimmed)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val raw = o.optString("url").trim()
                if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) {
                    val url = Security.httpsUpgrade(raw)
                    found.add(Bookmark(o.optString("title").ifBlank { Security.hostOf(url) }.take(160), url, o.optLong("time", System.currentTimeMillis())))
                }
            }
        }
    }
    if (found.isEmpty()) {
        val regex = Regex("""<a\s+[^>]*href\s*=\s*["']([^"']+)["'][^>]*>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        regex.findAll(text).forEach { m ->
            val raw = m.groupValues[1].trim()
            if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) {
                val url = Security.httpsUpgrade(raw)
                val title = m.groupValues[2].replace(Regex("<[^>]+>"), "").let { unescapeHtml(it) }.trim().ifBlank { Security.hostOf(url) }
                found.add(Bookmark(title.take(160), url, System.currentTimeMillis()))
            }
        }
    }
    var added = 0
    found.take(1000).forEach { b -> if (prefs.addBookmark(b)) added++ }
    Sheets.toast(this, if (found.isEmpty()) "No bookmarks found in that file" else "Imported $added new bookmark${if (added == 1) "" else "s"}")
}

private fun MainActivity.readTextUri(uri: Uri, maxChars: Int): String = runCatching {
    contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { reader ->
        val sb = StringBuilder()
        val buf = CharArray(8192)
        var total = 0
        while (true) {
            val n = reader.read(buf)
            if (n < 0) break
            total += n
            if (total > maxChars) break
            sb.append(buf, 0, n)
        }
        sb.toString()
    } ?: ""
}.getOrDefault("")

private fun unescapeHtml(s: String): String = s
    .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
    .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")

// ------------------------------------------------------------------ full profile backup / restore

internal fun MainActivity.requestProfileExport() {
    val launch = { profileExportLauncher.launch("open-web-profile-backup.json") }
    if (prefs.biometricLockExport) {
        Vault.requireAuth(
            this,
            "Unlock profile export",
            "Confirm it's you to export your settings backup",
            onDenied = { result -> Sheets.toast(this, Vault.authMessage(result)) }
        ) { launch() }
    } else {
        launch()
    }
}

internal fun MainActivity.requestProfileImport() {
    profileImportLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
}

/** Writes settings, search engines, menu order, site permissions, user scripts and filters. No secrets. */
internal fun MainActivity.writeProfileExport(uri: Uri) {
    val root = JSONObject()
    root.put("app", "Open Web")
    root.put("format", "profile")
    root.put("version", 2)
    root.put("exportedAt", System.currentTimeMillis())
    val prefsObj = JSONObject()
    prefs.exportablePrefs().forEach { (k, v) ->
        when (v) {
            is Set<*> -> prefsObj.put(k, JSONArray(v.toList()))
            else -> prefsObj.put(k, v)
        }
    }
    root.put("prefs", prefsObj)
    val engines = JSONArray()
    prefs.allEngines().forEach { e ->
        engines.put(JSONObject().put("id", e.id).put("title", e.title).put("template", e.template).put("shortcut", e.shortcut).put("builtIn", e.builtIn))
    }
    root.put("searchEngines", engines)
    val scripts = JSONArray()
    prefs.scripts().forEach { s ->
        scripts.put(JSONObject().put("id", s.id).put("name", s.name).put("code", s.code).put("enabled", s.enabled).put("domain", s.domain))
    }
    root.put("userScripts", scripts)
    root.put("sitePermissions", prefs.allSitePermissions())
    root.put("customFilters", JSONArray(prefs.customFilters()))
    root.put("menuOrder", JSONArray(prefs.menuOrder()))
    val ok = runCatching {
        contentResolver.openOutputStream(uri, "wt")?.bufferedWriter(Charsets.UTF_8)?.use { it.write(root.toString(2)) }
            ?: error("no stream")
    }.isSuccess
    Sheets.toast(this, if (ok) "Profile backup exported (passwords and API keys excluded)" else "Could not export profile backup")
}

@Suppress("UNCHECKED_CAST")
internal fun MainActivity.importProfileFrom(uri: Uri) {
    val text = readTextUri(uri, 8_000_000)
    if (text.isBlank()) {
        Sheets.toast(this, "Could not read that backup file")
        return
    }
    val root = runCatching { JSONObject(text) }.getOrNull()
    if (root == null || root.optString("format") != "profile") {
        Sheets.toast(this, "Not an Open Web profile backup")
        return
    }
    val apply = {
        val prefsObj = root.optJSONObject("prefs")
        if (prefsObj != null) {
            val map = LinkedHashMap<String, Any?>()
            val keys = prefsObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                if (prefs.SECRET_KEY_PREFIXES.any { k.startsWith(it) }) continue
                when (val v = prefsObj.opt(k)) {
                    is JSONArray -> {
                        val set = mutableSetOf<String>()
                        for (i in 0 until v.length()) v.optString(i).let { if (it.isNotBlank()) set.add(it) }
                        map[k] = set
                    }
                    is Boolean -> map[k] = v
                    is Int -> map[k] = v
                    is Long -> map[k] = v
                    is Double -> map[k] = v.toLong()
                    is String -> map[k] = v
                }
            }
            prefs.restorePrefs(map)
        }
        // Explicit sections (mirrors of prefs) overwrite with validated values.
        root.optJSONObject("sitePermissions")?.let { prefs.restoreSitePermissions(it) }
        root.optJSONArray("customFilters")?.let { arr ->
            val lines = mutableListOf<String>()
            for (i in 0 until arr.length()) lines.add(arr.optString(i))
            prefs.saveCustomFilters(lines)
        }
        root.optJSONArray("menuOrder")?.let { arr ->
            val order = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val id = arr.optString(i)
                if (com.manikantlab.openweb.data.MenuCatalog.exists(id)) order.add(id)
            }
            if (order.isNotEmpty()) prefs.saveMenuOrder(order)
        }
        root.optJSONArray("userScripts")?.let { arr ->
            val list = mutableListOf<com.manikantlab.openweb.data.UserScript>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").ifBlank { Prefs.makeId("js") }
                val name = o.optString("name").ifBlank { "Script" }
                val code = o.optString("code")
                if (code.isBlank()) continue
                list.add(com.manikantlab.openweb.data.UserScript(id, name.take(60), code, o.optBoolean("enabled", true), o.optString("domain")))
            }
            prefs.saveScripts(list)
        }
        blocklist = Security.loadBlocklist(this)
        applyPrefsChanged(reloadPages = true)
        Sheets.toast(this, "Profile restored · secrets were not included")
        recreate()
    }
    if (prefs.biometricLockExport) {
        Vault.requireAuth(
            this,
            "Unlock profile restore",
            "Confirm it's you to import a settings backup",
            onDenied = { result -> Sheets.toast(this, Vault.authMessage(result)) }
        ) { apply() }
    } else {
        apply()
    }
}

// ------------------------------------------------------------------ storage & cache tools

internal fun formatStorageBreakdown(context: Context): String {
    fun dirSize(f: File): Long {
        if (!f.exists()) return 0L
        if (f.isFile) return f.length()
        return f.listFiles()?.sumOf { dirSize(it) } ?: 0L
    }
    val cache = dirSize(context.cacheDir)
    val files = dirSize(context.filesDir)
    val sandbox = dirSize(Downloads.dir(context))
    val webview = dirSize(File(context.applicationInfo.dataDir, "app_webview"))
    return "Cache · ${Ui.formatBytes(cache)}\nSite data & profile · ${Ui.formatBytes(files + webview)}\nDownload sandbox · ${Ui.formatBytes(sandbox)}"
}

internal fun MainActivity.cleanCacheNow() {
    runCatching { deleteTree(cacheDir) }
    tabs.forEach { runCatching { it.webView.clearCache(true) } }
    homeView.refresh()
    Sheets.toast(this, "Cache cleared · cookies and site data kept")
}

internal fun MainActivity.deleteTree(file: File) {
    if (!file.exists()) return
    if (file.isDirectory) file.listFiles()?.forEach { deleteTree(it) }
    runCatching { file.delete() }
}

// ------------------------------------------------------------------ QR, translation, defaults

internal fun MainActivity.requestQrScan() {
    val options = ScanOptions()
        .setPrompt("Align a QR code inside the frame")
        .setBeepEnabled(false)
        .setOrientationLocked(false)
        .setBarcodeImageEnabled(false)
    try {
        qrLauncher.launch(options)
    } catch (t: Throwable) {
        Sheets.toast(this, "Camera / QR scanner is unavailable")
    }
}

internal fun MainActivity.handleScanned(contents: String) {
    val value = contents.trim()
    if (value.isEmpty()) return
    if (value.startsWith("https://", true) || value.startsWith("http://", true) || Security.looksLikeUrl(value)) {
        navigateInput(value)
    } else {
        val engine = prefs.engine(prefs.searchEngineId)
        navigateInActive(Security.buildSearchUrl(engine.template, value))
    }
}

internal fun MainActivity.openTranslate(targetLanguage: String) {
    val tab = activeTab
    if (tab == null || tab.home || !tab.url.startsWith("https://", true)) {
        Sheets.toast(this, "Open a web page to translate")
        return
    }
    val encoded = runCatching { URLEncoder.encode(tab.url, "UTF-8") }.getOrNull() ?: return
    openUrlNewTab("https://translate.google.com/translate?sl=auto&tl=$targetLanguage&u=$encoded")
}

internal fun MainActivity.setDefaultBrowser() {
    try {
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_BROWSER)) {
                if (rm.isRoleHeld(RoleManager.ROLE_BROWSER)) {
                    Sheets.toast(this, "Open Web is already your default browser")
                } else {
                    startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_BROWSER), 9201)
                }
                return
            }
        }
        startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
    } catch (t: Throwable) {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        } catch (e: Throwable) {
            Sheets.toast(this, "Open system settings to choose a default browser")
        }
    }
}

internal fun MainActivity.reportCurrentPage() {
    val tab = activeTab
    if (tab == null || tab.home || !tab.url.startsWith("https://", true)) {
        Sheets.toast(this, "Open a page to report it")
        return
    }
    val encoded = runCatching { URLEncoder.encode(tab.url, "UTF-8") }.getOrNull() ?: return
    openUrlNewTab(Security.REPORT_ABUSE_URL + encoded)
}

internal fun MainActivity.confirmClearData() {
    Sheets.confirmDialog(
        this,
        "Clear browsing data?",
        "Cookies, cache, site storage, form data, open tabs and history will be cleared. Bookmarks, favorites, saved pages and downloads stay on this device.",
        positiveLabel = "Clear data", danger = true
    ) {
        clearBrowsingData(clearHistory = true, keepSession = false)
        closeAllTabsAndGoHome()
        homeView.refresh()
        Sheets.toast(this, "Browsing data cleared")
    }
}

internal fun MainActivity.confirmResetAllSettings() {
    Sheets.confirmDialog(
        this,
        "Reset all settings?",
        "Theme, layout, search engines, site permissions, user scripts, custom filters and the encrypted vault (passwords, AI key) return to defaults. Bookmarks, history, saved pages and downloads are kept.",
        positiveLabel = "Reset everything", danger = true
    ) {
        prefs.resetAllSettings()
        blocklist = Security.loadBlocklist(this)
        Sheets.toast(this, "All settings reset")
        recreate()
    }
}

internal fun MainActivity.toggleImages() {
    prefs.blockImages = !prefs.blockImages
    applySettingsToAllTabs(reload = true)
    if (activeTab?.home == true) homeView.refresh()
    Sheets.toast(this, if (prefs.blockImages) "Images hidden on all pages" else "Images shown on all pages")
}

internal fun MainActivity.setUserAgentMode(mode: Int) {
    val tab = activeTab
    if (tab == null || tab.home) {
        Sheets.toast(this, "Open a page before switching user agent")
        return
    }
    tab.uaMode = mode.coerceIn(0, 2)
    val host = tab.host()
    if (host.isNotEmpty()) {
        val cfg = prefs.siteConfig(host) ?: SiteConfig(host)
        prefs.saveSiteConfig(cfg.copy(desktop = tab.uaMode == 1))
    }
    applyTabSettings(tab)
    tab.webView.reload()
    Sheets.toast(
        this,
        when (tab.uaMode) {
            1 -> "Desktop site requested"
            2 -> "iPhone user agent requested"
            else -> "Mobile site requested"
        }
    )
}

internal fun MainActivity.mimeLabel(name: String, fallback: String): String {
    val ext = Downloads.extensionOf(name)
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: fallback.ifBlank { "application/octet-stream" }
}
