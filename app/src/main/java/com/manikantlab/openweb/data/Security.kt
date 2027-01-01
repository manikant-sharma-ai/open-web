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
    const val WINDOWS_CHROME_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    const val LINUX_FIREFOX_UA =
        "Mozilla/5.0 (X11; Linux x86_64; rv:133.0) Gecko/20100101 Firefox/133.0"
    const val MINIMAL_UA =
        "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    /** Resolves the effective user agent from the UA preset, per-tab mode and desktop permission. */
    fun resolveUserAgent(prefs: Prefs, tabUaMode: Int, desktop: Boolean): String {
        if (tabUaMode == 2) return IPHONE_UA
        if (desktop || tabUaMode == 1) return DESKTOP_UA
        return when (prefs.uaPreset) {
            UaPreset.WINDOWS_CHROME -> WINDOWS_CHROME_UA
            UaPreset.LINUX_FIREFOX -> LINUX_FIREFOX_UA
            UaPreset.MINIMAL -> MINIMAL_UA
            UaPreset.CUSTOM -> prefs.uaCustom.ifBlank { MOBILE_UA }
            else -> MOBILE_UA
        }
    }

    private val TRACKING_PARAMS = setOf("fbclid", "gclid", "si", "igshid", "ref_src")

    private fun isTrackingParam(key: String): Boolean {
        val k = key.lowercase()
        return k.startsWith("utm_") || k in TRACKING_PARAMS
    }

    /** Removes utm_*, fbclid, gclid, si, igshid and ref_src query parameters, preserving the rest. */
    fun stripTrackingParams(rawUrl: String): String {
        if (!rawUrl.startsWith("http://", true) && !rawUrl.startsWith("https://", true)) return rawUrl
        return runCatching {
            val uri = Uri.parse(rawUrl)
            val query = uri.encodedQuery ?: return rawUrl
            val kept = query.split('&').filter { pair ->
                val key = Uri.decode(pair.substringBefore('='))
                key.isNotBlank() && !isTrackingParam(key)
            }
            if (kept.size == query.split('&').size) return rawUrl
            val builder = uri.buildUpon().encodedQuery(if (kept.isEmpty()) null else kept.joinToString("&"))
            builder.build().toString()
        }.getOrDefault(rawUrl)
    }

    private val DEV_WHITELIST_REGEX = Regex("^(localhost|127\\.0\\.0\\.1):(\\d{1,5})$")

    /** Only explicit loopback host:port entries such as localhost:8080 or 127.0.0.1:3000 are valid. */
    fun isValidDevWhitelistEntry(entry: String): Boolean {
        val m = DEV_WHITELIST_REGEX.matchEntire(entry.trim().lowercase()) ?: return false
        val port = m.groupValues[2].toIntOrNull() ?: return false
        return port in 1..65535
    }

    /** Local network / SSRF shield: loopback, RFC1918, link-local, CGNAT, IPv6 ULA/link-local, metadata. */
    fun isPrivateHost(rawHost: String): Boolean {
        val host = rawHost.trim().trim('[', ']').lowercase().trimEnd('.')
        if (host.isEmpty()) return false
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local")) return true
        if (host == "metadata.google.internal" || host == "metadata") return true
        if (host == "::1" || host == "0:0:0:0:0:0:0:1") return true
        if (host.startsWith("fc") || host.startsWith("fd") || host.startsWith("fe80:")) return true
        val parts = host.split('.')
        if (parts.size == 4 && parts.all { it.isNotEmpty() && it.length <= 3 && it.all { c -> c.isDigit() } }) {
            val octets = parts.map { it.toInt() }
            if (octets.any { it !in 0..255 }) return false
            val a = octets[0]
            val b = octets[1]
            return a == 0 || a == 10 || a == 127 ||
                (a == 169 && b == 254) ||
                (a == 172 && b in 16..31) ||
                (a == 192 && b == 168) ||
                (a == 100 && b in 64..127)
        }
        // Numeric forms such as 2130706433 or 0x7f000001 resolve to loopback on many stacks.
        val numeric = host.toLongOrNull() ?: runCatching { host.removePrefix("0x").toLong(16) }.getOrNull()
        if (numeric != null) return numeric in 0..0xFFFFFFFFL
        return false
    }

    fun firstPartyHost(url: String): String = runCatching { Uri.parse(url).host }.getOrNull()?.lowercase() ?: ""

    /** Keeps local messages purely monochrome. */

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

    /** True when the URL targets loopback / private LAN / cloud metadata (SSRF shield). */
    fun isPrivateUrl(url: String): Boolean {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val host = uri.host ?: return false
        return isPrivateHost(host)
    }

    /** Explicit local dev whitelist check: http/https localhost/127.0.0.1 with a listed port. */
    fun isDevAllowedUrl(prefs: Prefs, url: String): Boolean {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != "http" && scheme != "https") return false
        val host = uri.host?.lowercase() ?: return false
        if (host != "localhost" && host != "127.0.0.1") return false
        val port = if (uri.port > 0) uri.port else if (scheme == "https") 443 else 80
        return prefs.devWhitelist().contains("$host:$port")
    }

    /** HTTPS-first unless the URL is an explicitly whitelisted local development server. */
    fun secureUrl(prefs: Prefs, url: String): String {
        val raw = url.trim()
        if (raw.startsWith("http://", true) && isDevAllowedUrl(prefs, raw)) return raw
        return httpsUpgrade(raw)
    }

    /** SSRF shield: public hosts pass; loopback/LAN/metadata pass only as explicit dev whitelist. */
    fun passesSsrfShield(prefs: Prefs, url: String): Boolean {
        if (!isPrivateUrl(url)) return true
        return isDevAllowedUrl(prefs, url)
    }

    private fun wildcardRegex(pattern: String, anchoredStart: Boolean, anchoredEnd: Boolean): Regex? = runCatching {
        val sb = StringBuilder()
        if (anchoredStart) sb.append("^")
        for (c in pattern) {
            when (c) {
                '*' -> sb.append(".*")
                '^' -> sb.append("(?:[^A-Za-z0-9_.%-]|$)")
                else -> sb.append(Regex.escape(c.toString()))
            }
        }
        if (anchoredEnd) sb.append("$")
        Regex(sb.toString(), RegexOption.IGNORE_CASE)
    }.getOrNull()

    /**
     * Minimal EasyList-compatible matcher for user-supplied custom rules:
     *  - `@@` rules are exceptions and win over blocking rules;
     *  - `||domain^` / `||domain` match the host or any subdomain;
     *  - `|` anchors, `^` is a separator and `*` is a wildcard;
     *  - `/regex/` lines are matched as regular expressions;
     *  - anything else is a case-insensitive substring match against the full URL.
     */
    fun matchesCustomFilter(prefs: Prefs, url: String): Boolean {
        val rules = prefs.customFilters()
        if (rules.isEmpty()) return false
        val host = firstPartyHost(url)
        var blocked = false
        for (raw in rules) {
            val rule = raw.trim()
            if (rule.isEmpty() || rule.startsWith("!") || rule.startsWith("[")) continue
            val exception = rule.startsWith("@@")
            val body = if (exception) rule.removePrefix("@@") else rule
            if (body.isEmpty()) continue
            val matched = when {
                body.length > 2 && body.startsWith("/") && body.endsWith("/") -> runCatching {
                    Regex(body.substring(1, body.length - 1), RegexOption.IGNORE_CASE).containsMatchIn(url)
                }.getOrDefault(false)
                body.startsWith("||") -> {
                    val domain = body.removePrefix("||").substringBefore('^').substringBefore('/').substringBefore('*').lowercase()
                    domain.isNotEmpty() && (host == domain || host.endsWith(".$domain"))
                }
                body.startsWith("|") -> {
                    val pattern = body.removePrefix("|").removeSuffix("|")
                    wildcardRegex(pattern, anchoredStart = true, anchoredEnd = body.endsWith("|"))?.containsMatchIn(url) ?: false
                }
                else -> {
                    val clean = if (body.endsWith("|")) body.removeSuffix("|") else body
                    val regex = wildcardRegex(clean, anchoredStart = false, anchoredEnd = body.endsWith("|"))
                    if (regex != null && regex.containsMatchIn(url)) true else url.contains(body, ignoreCase = true)
                }
            }
            if (matched) {
                if (exception) return false
                blocked = true
            }
        }
        return blocked
    }

    /**
     * On-device anti-fingerprint hardening injected at document start. Each toggle only adds
     * resistance; nothing here contacts a server.
     */
    fun antiFingerprintScript(prefs: Prefs): String {
        if (!prefs.webrtcProtect && !prefs.canvasResist && !prefs.webglResist && !prefs.audioResist && !prefs.strictReferrer) return ""
        val sb = StringBuilder()
        sb.append("(function(){try{")
        if (prefs.strictReferrer) {
            sb.append("try{Object.defineProperty(document,'referrer',{get:function(){return '';}});}catch(e){}")
        }
        if (prefs.webrtcProtect) {
            sb.append("try{var W=window.RTCPeerConnection||window.webkitRTCPeerConnection;if(W){window.RTCPeerConnection=function(c){var p=new W(c);try{p.createDataChannel=function(){return null;};}catch(e){}return p;};}}catch(e){}")
            sb.append("try{if(navigator.mediaDevices&&navigator.mediaDevices.enumerateDevices){navigator.mediaDevices.enumerateDevices=function(){return Promise.resolve([]);};}}catch(e){}")
        }
        if (prefs.canvasResist) {
            sb.append("try{var g=HTMLCanvasElement.prototype.getContext;HTMLCanvasElement.prototype.getContext=function(t,a){var c=g.call(this,t,a);if(c&&t==='2d'){var f=c.getImageData;c.getImageData=function(x,y,w,h){var d=f.call(this,x,y,w,h);if(d&&d.data&&d.data.length>0){d.data[0]=(d.data[0]+1)%256;}return d;};}return c;};}catch(e){}")
            sb.append("try{var td=HTMLCanvasElement.prototype.toDataURL;HTMLCanvasElement.prototype.toDataURL=function(){var r=td.apply(this,arguments);return String(r).replace(/=+$/,'=')+'A';};}catch(e){}")
        }
        if (prefs.webglResist) {
            sb.append("try{var gp=WebGLRenderingContext&&WebGLRenderingContext.prototype;if(gp){var pr=gp.getParameter;gp.getParameter=function(v){if(v===37445||v===37446)return 'Open Web';return pr.call(this,v);};}}catch(e){}")
            sb.append("try{var g2=WebGL2RenderingContext&&WebGL2RenderingContext.prototype;if(g2){var pr2=g2.getParameter;g2.getParameter=function(v){if(v===37445||v===37446)return 'Open Web';return pr2.call(this,v);};}}catch(e){}")
        }
        if (prefs.audioResist) {
            sb.append("try{var ac=window.AudioContext||window.webkitAudioContext;if(ac&&ac.prototype){var og=ac.prototype.createGain;ac.prototype.createGain=function(){var g=og.apply(this,arguments);try{g.gain.value=0.999;}catch(e){}return g;};}}catch(e){}")
        }
        sb.append("}catch(e){}})();")
        return sb.toString()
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
