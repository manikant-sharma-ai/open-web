package com.manikantlab.openweb.data

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Locked-on security helpers. Nothing in this file is influenced by theme, layout or UI prefs.
 */
object Security {
    const val LOCAL_HOST = "openweb.local"

    const val MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    const val DESKTOP_UA =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    const val IPHONE_UA =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 17_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Mobile/15E148 Safari/604.1"

    const val REPORT_ABUSE_URL = "https://safebrowsing.google.com/safebrowsing/report_phish/?url="
    const val TRANSLATE_URL = "https://translate.google.com/translate?sl=auto&tl=en&u="

    private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "svg", "avif", "ico")

    /** Loads the bundled on-device blocklist (domain|CATEGORY). No network fetch, ever. */
    fun loadBlocklist(context: Context): Set<String> {
        val set = HashSet<String>()
        runCatching {
            context.assets.open("blocklist.txt").bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    val t = line.trim()
                    if (t.isNotEmpty() && !t.startsWith("#")) {
                        val host = t.substringBefore('|').trim().lowercase()
                        if (host.isNotEmpty() && !host.contains(' ')) set.add(host)
                    }
                }
            }
        }
        return set
    }

    /** Exact host or any parent domain match, e.g. ads.example.doubleclick.net -> doubleclick.net. */
    fun hostOf(url: String): String =
        runCatching { Uri.parse(url).host }.getOrNull()?.lowercase()?.removePrefix("www.") ?: ""

    fun isBlocked(host: String, blocklist: Set<String>): Boolean {
        var cur = host.lowercase().trimEnd('.')
        while (cur.isNotEmpty()) {
            if (cur in blocklist) return true
            val dot = cur.indexOf('.')
            if (dot < 0) return false
            cur = cur.substring(dot + 1)
        }
        return false
    }

    fun noContent(): WebResourceResponse = WebResourceResponse(
        "text/plain", "utf-8", 204, "No Content",
        mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(ByteArray(0))
    )

    fun isImageUrl(url: String): Boolean {
        val path = runCatching { Uri.parse(url).path }.getOrNull()?.lowercase() ?: return false
        val ext = path.substringAfterLast('.', "")
        return ext in IMAGE_EXTS
    }

    fun isVideoUrl(url: String): Boolean {
        val path = runCatching { Uri.parse(url).path }.getOrNull()?.lowercase() ?: return false
        return path.substringAfterLast('.', "") in setOf("mp4", "webm", "mkv", "m3u8", "mpd", "mov", "m4v", "3gp")
    }

    /** True when raw address-bar input should be treated as a URL (http/https only). */
    fun looksLikeUrl(input: String): Boolean {
        val s = input.trim()
        if (s.isEmpty() || s.any { it.isWhitespace() }) return false
        if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(s)) {
            return s.startsWith("http://", true) || s.startsWith("https://", true)
        }
        if (s.startsWith("localhost", true)) return true
        val domain = Regex("^([a-zA-Z0-9-]+\\.)+[a-zA-Z]{2,}(:\\d{1,5})?([/?#].*)?$")
        val ipv4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d{1,5})?([/?#].*)?$")
        return domain.matches(s) || ipv4.matches(s)
    }

    /** HTTPS-first: every http:// navigation is upgraded before it is loaded. */
    fun httpsUpgrade(url: String): String =
        if (url.startsWith("http://", true)) "https://" + url.substring(7) else url

    fun normalizeAddress(input: String): String {
        val s = input.trim()
        return when {
            s.startsWith("https://", true) -> s
            s.startsWith("http://", true) -> httpsUpgrade(s)
            else -> "https://$s"
        }
    }

    fun buildSearchUrl(template: String, query: String): String =
        template.replace("%s", URLEncoder.encode(query, "UTF-8"))

    /**
     * Resolves address-bar input:
     *  1. "shortcut query" uses the matching search engine (e.g. "g open web").
     *  2. URL-like input is normalized HTTPS-first.
     *  3. Everything else searches with the selected engine.
     */
    fun resolveInput(prefs: Prefs, input: String): String {
        val s = input.trim()
        if (s.isEmpty()) return "https://duckduckgo.com/"
        val space = s.indexOf(' ')
        if (space > 0) {
            val head = s.substring(0, space)
            val rest = s.substring(space + 1).trim()
            if (rest.isNotEmpty()) {
                val engine = prefs.engineForShortcut(head)
                if (engine != null) return buildSearchUrl(engine.template, rest)
            }
        }
        if (looksLikeUrl(s)) return normalizeAddress(s)
        return buildSearchUrl(prefs.engine(prefs.searchEngineId).template, s)
    }

    fun escapeHtml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")
}

/** In-memory + on-disk pages served under https://openweb.local through shouldInterceptRequest. */
object LocalPages {
    private val pages = ConcurrentHashMap<String, String>()
    private val order = ArrayDeque<String>()

    @Synchronized
    fun store(html: String): String {
        val id = UUID.randomUUID().toString().replace("-", "").take(16)
        pages[id] = html
        order.addLast(id)
        while (order.size > 30) {
            val old = order.removeFirst()
            pages.remove(old)
        }
        return "https://${Security.LOCAL_HOST}/p/$id"
    }

    fun savedDir(context: Context): File = File(context.filesDir, "saved").apply { mkdirs() }

    fun savedUrl(id: String): String = "https://${Security.LOCAL_HOST}/saved/$id.html"

    fun response(context: Context, uri: Uri): WebResourceResponse {
        val path = uri.path ?: return notFound()
        runCatching {
            if (path.startsWith("/p/")) {
                val html = pages[path.removePrefix("/p/")]
                if (html != null) return htmlResponse(html)
            }
            if (path.startsWith("/saved/")) {
                val name = path.removePrefix("/saved/")
                if (name.matches(Regex("[a-zA-Z0-9_-]+\\.html"))) {
                    val dir = savedDir(context)
                    val file = File(dir, name)
                    if (file.exists() && file.canonicalPath.startsWith(dir.canonicalPath + File.separator)) {
                        return htmlResponse(file.readText())
                    }
                }
            }
        }
        return notFound()
    }

    private fun htmlResponse(html: String): WebResourceResponse = WebResourceResponse(
        "text/html", "utf-8", 200, "OK",
        mapOf("Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff"),
        ByteArrayInputStream(html.toByteArray(Charsets.UTF_8))
    )

    private fun notFound(): WebResourceResponse = WebResourceResponse(
        "text/plain", "utf-8", 404, "Not Found",
        mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(ByteArray(0))
    )

    /** Clean monochrome local message page (SSL blocked / network error). */
    fun messagePage(tag: String, title: String, message: String, url: String?, retryHref: String?): String {
        val escapedUrl = if (url.isNullOrBlank()) "" else "<p class=\"muted\">${Security.escapeHtml(url)}</p>"
        val retry = if (!retryHref.isNullOrBlank()) {
            "<a class=\"btn\" href=\"${Security.escapeHtml(retryHref)}\">Try again</a>"
        } else ""
        val home = "<a class=\"btn\" href=\"https://duckduckgo.com/\">Go to home page</a>"
        return """<!doctype html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>${Security.escapeHtml(title)}</title><style>
:root{color-scheme:light dark}
body{margin:0;font-family:system-ui,-apple-system,'Segoe UI',Roboto,sans-serif;background:#fff;color:#0d0d0d;display:flex;min-height:100vh;align-items:center;justify-content:center;padding:24px;box-sizing:border-box}
.card{max-width:440px;width:100%;border:1px solid #e4e4e4;border-radius:24px;padding:26px;background:#fff}
.tag{display:inline-block;font-size:11px;font-weight:700;letter-spacing:.09em;text-transform:uppercase;border:1px solid currentColor;border-radius:999px;padding:4px 10px;margin-bottom:14px}
h1{font-size:24px;margin:0 0 10px;line-height:1.2}
p{font-size:15px;line-height:1.55;margin:0 0 10px}
.muted{color:#4a4a4a;font-size:13px;word-break:break-all}
.actions{display:flex;flex-wrap:wrap;gap:10px;margin-top:16px}
a.btn{display:inline-block;background:#0d0d0d;color:#fff;text-decoration:none;font-weight:600;font-size:14px;padding:12px 20px;border-radius:999px}
a.btn.ghost{background:transparent;color:inherit;border:1px solid currentColor}
@media (prefers-color-scheme:dark){
body{background:#0d0d0d;color:#f5f5f5}.card{background:#141414;border-color:#2a2a2a}.muted{color:#b8b8b8}
a.btn{background:#f5f5f5;color:#0d0d0d}
}
</style></head><body><div class="card"><div class="tag">${Security.escapeHtml(tag)}</div>
<h1>${Security.escapeHtml(title)}</h1><p>${Security.escapeHtml(message)}</p>$escapedUrl
<div class="actions">$retry$home</div></div></body></html>"""
    }

    fun errorUrl(tag: String, title: String, message: String, url: String?, retryHref: String?): String =
        store(messagePage(tag, title, message, url, retryHref))

    /** Strips active content from captured HTML before it is stored as an offline page. */
    fun sanitizeSavedHtml(html: String): String {
        var out = Regex("(?is)<script[^>]*>.*?</script>").replace(html, "")
        out = Regex("(?is)<script[^>]*/>").replace(out, "")
        out = Regex("(?i)\\son[a-z]+\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)").replace(out, "")
        out = Regex("(?i)javascript\\s*:").replace(out, "blocked:")
        return out
    }
}

/** Rolling on-device network log + resource sniffer. Nothing leaves the device. */
object NetworkLog {
    data class Entry(
        val host: String,
        val path: String,
        val blocked: Boolean,
        val kind: String,
        val time: Long,
        val url: String
    )

    private val entries = ArrayDeque<Entry>()
    private const val MAX = 300

    @Synchronized
    fun add(entry: Entry) {
        entries.addFirst(entry)
        while (entries.size > MAX) entries.removeLast()
    }

    @Synchronized
    fun snapshot(): List<Entry> = entries.toList()

    @Synchronized
    fun clear() = entries.clear()

    fun kindOf(url: String): String {
        val path = runCatching { Uri.parse(url).path }.getOrNull()?.lowercase() ?: return "other"
        val ext = path.substringAfterLast('.', "")
        return when (ext) {
            "mp4", "m3u8", "mpd", "webm", "mkv", "mov", "avi", "m4v" -> "video"
            "mp3", "m4a", "aac", "ogg", "opus", "wav", "flac" -> "audio"
            "jpg", "jpeg", "png", "gif", "webp", "svg", "avif", "ico" -> "image"
            "js", "mjs" -> "script"
            "css" -> "style"
            "woff", "woff2", "ttf", "otf" -> "font"
            "json", "xml" -> "data"
            "pdf", "zip", "apk", "epub", "doc", "docx", "xls", "xlsx", "ppt", "pptx" -> "file"
            "html", "htm" -> "page"
            else -> "other"
        }
    }

    fun recordRequest(url: String, mainFrame: Boolean) {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return
        add(
            Entry(
                host = uri.host ?: "",
                path = uri.encodedPath ?: "/",
                blocked = false,
                kind = if (mainFrame) "page" else kindOf(url),
                time = System.currentTimeMillis(),
                url = url
            )
        )
    }
}

/** Per-tab list of interesting resource URLs (video / audio / docs / images). */
object Sniffer {
    private val exts = setOf(
        "mp4", "m3u8", "mpd", "webm", "mkv", "mov", "avi", "m4v",
        "mp3", "m4a", "aac", "ogg", "opus", "wav", "flac",
        "pdf", "zip", "apk", "epub", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
        "jpg", "jpeg", "png", "gif", "webp", "svg"
    )

    fun sniffable(url: String): Boolean {
        val path = runCatching { Uri.parse(url).path }.getOrNull()?.lowercase() ?: return false
        return path.substringAfterLast('.', "") in exts
    }
}

/** Session + lifetime tracker block counters (on-device only). */
object TrackerStats {
    @Volatile
    var sessionCount: Int = 0
        private set

    @Volatile
    var onChange: (() -> Unit)? = null

    fun record(context: Context, host: String, url: String) {
        sessionCount += 1
        val prefs = Prefs.get(context)
        prefs.totalTrackers = prefs.totalTrackers + 1
        val path = runCatching { Uri.parse(url).encodedPath }.getOrNull() ?: "/"
        NetworkLog.add(
            NetworkLog.Entry(host, path, true, "tracker", System.currentTimeMillis(), url)
        )
        onChange?.invoke()
    }

    fun resetSession() {
        sessionCount = 0
        onChange?.invoke()
    }
}
