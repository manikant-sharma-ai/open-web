package com.manikantlab.openweb

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.os.Build
import android.os.Bundle
import android.print.PrintAttributes
import android.print.PrintManager
import android.speech.tts.TextToSpeech
import android.widget.Toast
import com.manikantlab.openweb.data.LocalPages
import com.manikantlab.openweb.data.Prefs
import com.manikantlab.openweb.data.SavedPage
import com.manikantlab.openweb.data.Security
import com.manikantlab.openweb.ui.Sheets
import com.manikantlab.openweb.ui.Ui
import org.json.JSONObject
import java.io.File
import java.util.Locale

// ---------------------------------------------------------------------------------------------
// Page tools: save offline, view source, reader mode, print, read aloud, share and clipboard.
// All page mutations happen locally on-device; nothing is uploaded anywhere.
// ---------------------------------------------------------------------------------------------

internal fun MainActivity.decodeJsString(raw: String?): String {
    if (raw == null || raw == "null" || raw.isEmpty()) return ""
    return runCatching {
        val arr = org.json.JSONArray("[$raw]")
        if (arr.length() > 0) arr.optString(0, "") else ""
    }.getOrElse { raw.trim('"') }
}

internal fun MainActivity.printCurrentPage() {
    val tab = activeTab
    if (tab == null || tab.home) {
        Sheets.toast(this, "Open a page to print")
        return
    }
    val pm = getSystemService(Context.PRINT_SERVICE) as? PrintManager
    if (pm == null) {
        Sheets.toast(this, "Printing is not available on this device")
        return
    }
    try {
        val adapter = tab.webView.createPrintDocumentAdapter("Open Web - ${tab.title.take(40)}")
        pm.print("Open Web - ${tab.title.take(40)}", adapter, PrintAttributes.Builder().build())
    } catch (t: Throwable) {
        Sheets.toast(this, "Could not start print job")
    }
}

internal fun MainActivity.saveCurrentPage() {
    val tab = activeTab
    if (tab == null || tab.home) {
        Sheets.toast(this, "Open a page before saving it offline")
        return
    }
    if (tab.url.startsWith("view-source:", true) || tab.url.startsWith("https://${Security.LOCAL_HOST}/saved/", true)) {
        Sheets.toast(this, "This page is already local")
        return
    }
    tab.webView.evaluateJavascript(
        "(function(){try{return '<!DOCTYPE html>\\n' + document.documentElement.outerHTML;}catch(e){return '';}})()"
    ) { raw ->
        val html = decodeJsString(raw)
        if (html.isBlank()) {
            Sheets.toast(this, "Could not capture this page")
            return@evaluateJavascript
        }
        if (html.length > 8_000_000) {
            Sheets.toast(this, "Page is too large to save (8 MB limit)")
            return@evaluateJavascript
        }
        val clean = LocalPages.sanitizeSavedHtml(html)
        val id = Prefs.makeId("sp")
        val file = File(LocalPages.savedDir(this), "$id.html")
        val ok = runCatching { file.writeText(clean) }.isSuccess
        if (!ok) {
            Sheets.toast(this, "Could not write offline page")
            return@evaluateJavascript
        }
        prefs.addSavedPage(SavedPage(id, tab.title.ifBlank { Security.hostOf(tab.url) }, tab.url, System.currentTimeMillis(), false))
        homeView.refresh()
        Sheets.toast(this, "Page saved for offline reading")
    }
}

internal fun MainActivity.viewSource() {
    val tab = activeTab
    if (tab == null || tab.home) {
        Sheets.toast(this, "Open a page to view its source")
        return
    }
    tab.webView.evaluateJavascript("(function(){try{return document.documentElement.outerHTML;}catch(e){return '';}})()") { raw ->
        val source = decodeJsString(raw)
        if (source.isBlank()) {
            Sheets.toast(this, "Could not read page source")
            return@evaluateJavascript
        }
        val page = buildSourcePage(tab.url, source)
        val local = LocalPages.store(page)
        openLocalNewTab(local, "view-source:${tab.url}", "view-source:${tab.title.take(48)}")
    }
}

private fun buildSourcePage(url: String, source: String): String {
    val escUrl = Security.escapeHtml(url)
    val esc = Security.escapeHtml(source.take(1_200_000))
    return """<!doctype html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>View source</title><style>
:root{color-scheme:light dark}
*{box-sizing:border-box}
body{margin:0;font-family:system-ui,-apple-system,'Segoe UI',Roboto,sans-serif;background:#fff;color:#0d0d0d}
header{position:sticky;top:0;background:#fff;border-bottom:1px solid #e4e4e4;padding:14px 18px}
header .k{font-size:11px;font-weight:700;letter-spacing:.1em;text-transform:uppercase;color:#666}
header .u{font-size:12.5px;color:#333;margin-top:4px;word-break:break-all}
pre{margin:0;padding:18px;font-family:ui-monospace,SFMono-Regular,Menlo,Consolas,monospace;font-size:12.5px;line-height:1.55;white-space:pre-wrap;overflow-wrap:anywhere}
@media (prefers-color-scheme:dark){
body{background:#0d0d0d;color:#f5f5f5}header{background:#0d0d0d;border-color:#2a2a2a}header .k{color:#999}header .u{color:#bbb}
}
</style></head><body><header><div class="k">View source</div><div class="u">$escUrl</div></header><pre>$esc</pre></body></html>"""
}

private const val READER_JS = """(function(){
try {
  var title = document.title || '';
  var clone = document.body ? document.body.cloneNode(true) : null;
  if (!clone) return '';
  var imgs = [];
  clone.querySelectorAll('img').forEach(function(im){
    try {
      var s = im.currentSrc || im.src || '';
      if (s && /^https?:\/\//i.test(s)) imgs.push({src: s, alt: im.alt || ''});
    } catch(e) {}
    im.remove();
  });
  var rm = 'script,style,noscript,svg,canvas,iframe,nav,header,footer,aside,form,button,input,select,textarea,video,audio,[role="navigation"],[role="banner"],[role="contentinfo"]';
  clone.querySelectorAll(rm).forEach(function(e){ e.remove(); });
  var text = (clone.innerText || clone.textContent || '').replace(/\r/g,'').replace(/[ \t]+\n/g,'\n').replace(/\n{3,}/g,'\n\n').trim();
  if (text.length > 120000) text = text.slice(0,120000);
  return JSON.stringify({title: title, text: text, imgs: imgs.slice(0, 24)});
} catch(e) { return ''; }
})()"""

internal fun MainActivity.readerMode() {
    val tab = activeTab
    if (tab == null || tab.home) {
        Sheets.toast(this, "Open an article to use Reader mode")
        return
    }
    tab.webView.evaluateJavascript(READER_JS) { raw ->
        val jsonText = decodeJsString(raw)
        val obj = runCatching { JSONObject(jsonText) }.getOrNull()
        val title = obj?.optString("title")?.ifBlank { null } ?: tab.title
        val text = obj?.optString("text").orEmpty()
        if (text.length < 80) {
            Sheets.toast(this, "Not enough readable text found on this page")
            return@evaluateJavascript
        }
        val images = mutableListOf<Pair<String, String>>()
        val arr = obj?.optJSONArray("imgs")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val src = o.optString("src")
                if (src.startsWith("https://", true)) images.add(src to o.optString("alt"))
            }
        }
        val local = LocalPages.store(
            buildReaderPage(
                title, Security.hostOf(tab.url), text,
                if (prefs.readerShowImages) images else emptyList(),
                prefs.readerLineHeight / 100f
            )
        )
        openReaderInTab(tab, local)
        Sheets.toast(this, "Reader mode on · tap Back to return")
    }
}

private fun buildReaderPage(
    title: String,
    host: String,
    text: String,
    images: List<Pair<String, String>>,
    lineHeight: Float
): String {
    val words = text.split(Regex("\\s+")).count { it.isNotBlank() }
    val minutes = (words / 220).coerceAtLeast(1)
    val paragraphs = text.split(Regex("\\n+"))
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .take(400)
    val lh = String.format(Locale.US, "%.2f", lineHeight.coerceIn(1.2f, 2.4f))
    val body = StringBuilder()
    val remaining = images.toMutableList()
    paragraphs.forEachIndexed { index, para ->
        body.append("<p>").append(Security.escapeHtml(para)).append("</p>")
        if ((index == 0 || index % 3 == 2) && remaining.isNotEmpty()) {
            val (src, alt) = remaining.removeAt(0)
            val escSrc = Security.escapeHtml(src)
            body.append("<figure><img loading=\"lazy\" referrerpolicy=\"no-referrer\" src=\"").append(escSrc)
                .append("\" alt=\"").append(Security.escapeHtml(alt)).append("\"></figure>")
        }
    }
    remaining.forEach { (src, alt) ->
        val escSrc = Security.escapeHtml(src)
        body.append("<figure><img loading=\"lazy\" referrerpolicy=\"no-referrer\" src=\"").append(escSrc)
            .append("\" alt=\"").append(Security.escapeHtml(alt)).append("\"></figure>")
    }
    return """<!doctype html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>${Security.escapeHtml(title)}</title><style>
:root{color-scheme:light dark}
*{box-sizing:border-box}
body{margin:0;background:#fff;color:#0d0d0d;font-family:system-ui,-apple-system,'Segoe UI',Roboto,sans-serif}
main{max-width:720px;margin:0 auto;padding:30px 22px 64px}
.kicker{font-size:11px;font-weight:700;letter-spacing:.12em;text-transform:uppercase;color:#666}
h1{font-size:28px;line-height:1.2;letter-spacing:-.02em;margin:12px 0 8px}
.meta{font-size:12.5px;color:#666;margin-bottom:26px}
p{font-size:17px;line-height:$lh;margin:0 0 18px;color:#1a1a1a}
figure{margin:0 0 20px}
img{display:block;max-width:100%;height:auto;border-radius:12px;background:#f2f2f2}
hr{border:0;border-top:1px solid #e4e4e4;margin:0 0 24px}
@media (prefers-color-scheme:dark){
body{background:#0d0d0d;color:#f5f5f5}.kicker,.meta{color:#a0a0a0}p{color:#e8e8e8}hr{border-color:#2a2a2a}img{background:#1a1a1a}
}
</style></head><body><main>
<div class="kicker">Open Web · Reader mode</div>
<h1>${Security.escapeHtml(title)}</h1>
<div class="meta">${Security.escapeHtml(host)} · $minutes min read</div>
<hr>$body
</main></body></html>"""
}

internal fun MainActivity.readAloud() {
    val tab = activeTab
    if (tab == null || tab.home) {
        Sheets.toast(this, "Open a page to read aloud")
        return
    }
    tab.webView.evaluateJavascript("(function(){try{return document.body?document.body.innerText:'';}catch(e){return '';}})()") { raw ->
        val text = decodeJsString(raw).trim()
        if (text.length < 2) {
            Sheets.toast(this, "No readable text found")
            return@evaluateJavascript
        }
        speakText(text.take(4500))
    }
}

internal fun MainActivity.toggleReadAloud() {
    if (tts?.isSpeaking == true) {
        tts?.stop()
        Sheets.toast(this, "Read aloud stopped")
    } else {
        readAloud()
    }
}

internal fun MainActivity.shareCurrentPage() {
    val tab = activeTab
    if (tab == null || tab.home) {
        Sheets.toast(this, "Nothing to share yet")
        return
    }
    val url = tab.url
    if (!prefs.systemSharing) {
        copyToClipboard(url)
        Sheets.toast(this, "System sharing is off · link copied")
        return
    }
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, tab.title)
        putExtra(Intent.EXTRA_TEXT, "$url")
    }
    try {
        startActivity(Intent.createChooser(send, "Share page"))
    } catch (t: Throwable) {
        copyToClipboard(url)
        Sheets.toast(this, "No share sheet available · link copied")
    }
}

internal fun MainActivity.copyToClipboard(label: String, value: String = label) {
    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("Open Web", value))
}

internal fun MainActivity.openCurrentExternally() {
    val tab = activeTab
    if (tab == null || tab.home || !tab.url.startsWith("https://", true)) {
        Sheets.toast(this, "Open an HTTPS page first")
        return
    }
    openExternalUrl(tab.url)
}

internal fun MainActivity.addToHomeScreen() {
    val tab = activeTab
    if (tab == null || tab.home || !tab.url.startsWith("https://", true) || tab.url.startsWith("view-source:", true)) {
        Sheets.toast(this, "Open a web page first")
        return
    }
    val mgr = getSystemService(ShortcutManager::class.java)
    if (mgr == null || !mgr.isRequestPinShortcutSupported) {
        Sheets.toast(this, "This launcher does not support pinned shortcuts")
        return
    }
    val shortcut = ShortcutInfo.Builder(this, "page_" + Math.abs(tab.url.hashCode()))
        .setShortLabel(tab.title.ifBlank { Security.hostOf(tab.url) }.take(24))
        .setLongLabel(tab.title.ifBlank { tab.url }.take(60))
        .setIcon(android.graphics.drawable.Icon.createWithResource(this, R.mipmap.ic_launcher))
        .setIntent(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(tab.url), this, MainActivity::class.java))
        .build()
    val ok = runCatching { mgr.requestPinShortcut(shortcut, null) }.getOrDefault(false)
    Sheets.toast(this, if (ok) "Shortcut requested · confirm on your home screen" else "Could not request home screen shortcut")
}

internal fun MainActivity.launchIntentSafe(intent: Intent, fallbackMessage: String) {
    try {
        startActivity(intent)
    } catch (t: Throwable) {
        Sheets.toast(this, fallbackMessage)
    }
}

internal fun MainActivity.addCurrentBookmark() {
    val tab = activeTab
    if (tab == null || tab.home || tab.url.isBlank() || !tab.url.startsWith("https://", true)) {
        Sheets.toast(this, "Open an HTTPS page to bookmark it")
        return
    }
    val title = tab.title.ifBlank { Security.hostOf(tab.url) }
    if (prefs.isBookmarked(tab.url)) {
        prefs.removeBookmark(tab.url)
        Sheets.toast(this, "Bookmark removed")
    } else {
        prefs.addBookmark(com.manikantlab.openweb.data.Bookmark(title, tab.url, System.currentTimeMillis()))
        Sheets.toast(this, "Bookmark added")
    }
}
