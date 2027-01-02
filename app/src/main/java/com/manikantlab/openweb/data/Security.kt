package com.manikantlab.openweb.data

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URLEncoder
import java.text.Normalizer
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
    private val URL_SCHEME_REGEX = Regex("^[a-z][a-z0-9+.-]*$")
    private val HOST_LABEL_REGEX = Regex("^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$")
    private val LOOPBACK_INPUT_REGEX = Regex("^(localhost|127\\.0\\.0\\.1)(:\\d{1,5})?([/?#].*)?$", RegexOption.IGNORE_CASE)
    private val COSMETIC_MARKERS = listOf("##", "#@#", "#?#", "#@?#", "#$#", "#@$#", "#%#", "#@%#")

    /** Canonicalizes whitelist entries to lowercase host:port; returns null for anything else. */
    fun normalizeDevWhitelistEntry(raw: String): String? {
        val entry = raw.trim().lowercase()
        val m = DEV_WHITELIST_REGEX.matchEntire(entry) ?: return null
        val port = m.groupValues[2].toIntOrNull() ?: return null
        if (port !in 1..65535) return null
        return "${m.groupValues[1]}:$port"
    }

    /** Only explicit loopback host:port entries such as localhost:8080 or 127.0.0.1:3000 are valid. */
    fun isValidDevWhitelistEntry(entry: String): Boolean = normalizeDevWhitelistEntry(entry) != null

    /** Pure parsed URL authority used by the security gates (no Android Uri dependency). */
    data class UrlParts(
        val scheme: String,
        val host: String,
        val port: Int,
        val explicitPort: Boolean,
        val hasUserInfo: Boolean
    )

    /**
     * Parses scheme/host/port for security checks. Malformed authorities, backslashes, control
     * characters, invalid ports and malformed percent-encoded hosts are rejected (fail closed).
     */
    fun parseUrlParts(rawUrl: String): UrlParts? {
        val url = rawUrl.trim()
        if (url.isEmpty()) return null
        val sep = url.indexOf("://")
        if (sep <= 0) return null
        val scheme = url.substring(0, sep).lowercase()
        if (!URL_SCHEME_REGEX.matches(scheme)) return null
        val rest = url.substring(sep + 3)
        val end = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }
        val authority = if (end < 0) rest else rest.substring(0, end)
        if (authority.isEmpty()) return null
        if (authority.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return null
        val at = authority.lastIndexOf('@')
        val hasUserInfo = at >= 0
        val hostPort = if (hasUserInfo) authority.substring(at + 1) else authority
        if (hostPort.isEmpty()) return null
        var host: String
        var port = -1
        var explicitPort = false
        if (hostPort.startsWith("[")) {
            val close = hostPort.indexOf(']')
            if (close <= 1) return null
            val after = hostPort.substring(close + 1)
            if (after.isNotEmpty()) {
                if (!after.startsWith(":")) return null
                port = parsePort(after.substring(1)) ?: return null
                explicitPort = true
            }
            host = decodePercentHost(hostPort.substring(1, close)).lowercase()
            if (!host.contains(':')) return null
        } else {
            val colon = hostPort.indexOf(':')
            val hostPart: String
            if (colon >= 0) {
                if (hostPort.indexOf(':', colon + 1) >= 0) return null
                hostPart = hostPort.substring(0, colon)
                port = parsePort(hostPort.substring(colon + 1)) ?: return null
                explicitPort = true
            } else {
                hostPart = hostPort
            }
            host = decodePercentHost(hostPart).lowercase()
            if (host.isEmpty() || host.contains(':')) return null
        }
        if (host.any {
                it.isWhitespace() || it.isISOControl() || it == '/' || it == '?' || it == '#' ||
                    it == '@' || it == '\\' || it == '[' || it == ']'
            }
        ) return null
        if (!host.contains(':') && host.contains('%')) return null
        return UrlParts(scheme, host, port, explicitPort, hasUserInfo)
    }

    private fun parsePort(text: String): Int? {
        if (text.isEmpty() || text.length > 5 || !text.all { it.isDigit() }) return null
        val port = text.toIntOrNull() ?: return null
        return if (port in 1..65535) port else null
    }

    private fun decodePercentHost(input: String): String {
        var current = input
        repeat(3) {
            if ('%' !in current) return current
            val out = ByteArrayOutputStream()
            var i = 0
            var changed = false
            while (i < current.length) {
                val c = current[i]
                if (c == '%' && i + 2 < current.length) {
                    val hi = Character.digit(current[i + 1], 16)
                    val lo = Character.digit(current[i + 2], 16)
                    if (hi >= 0 && lo >= 0) {
                        out.write((hi shl 4) or lo)
                        i += 3
                        changed = true
                        continue
                    }
                }
                out.write(c.toString().toByteArray(Charsets.UTF_8))
                i++
            }
            if (!changed) return current
            val next = String(out.toByteArray(), Charsets.UTF_8)
            if (next == current) return current
            current = next
        }
        return current
    }

    private fun parseIpv4Number(host: String): Long? {
        val parts = host.split('.')
        if (parts.isEmpty() || parts.size > 4) return null
        val vals = LongArray(parts.size)
        for (i in parts.indices) {
            val p = parts[i]
            if (p.isEmpty()) return null
            val radix: Int
            val digits: String
            when {
                p.startsWith("0x", ignoreCase = true) -> {
                    radix = 16
                    digits = p.substring(2)
                }
                p.length > 1 && p.startsWith("0") -> {
                    radix = 8
                    digits = p.substring(1)
                }
                else -> {
                    radix = 10
                    digits = p
                }
            }
            if (digits.isEmpty()) return null
            val valid = when (radix) {
                16 -> digits.all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' }
                8 -> digits.all { it in '0'..'7' }
                else -> digits.all { it.isDigit() }
            }
            if (!valid) return null
            vals[i] = digits.toLongOrNull(radix) ?: return null
        }
        if (parts.size == 1) return if (vals[0] in 0..0xFFFFFFFFL) vals[0] else null
        for (i in 0 until parts.size - 1) if (vals[i] !in 0..255) return null
        val last = vals.last()
        val lastMax = when (parts.size) {
            2 -> 0xFFFFFFL
            3 -> 0xFFFFL
            else -> 0xFFL
        }
        if (last !in 0..lastMax) return null
        var value = 0L
        for (i in 0 until parts.size - 1) value = (value shl 8) or vals[i]
        value = (value shl (8 * (5 - parts.size))) or last
        return if (value in 0..0xFFFFFFFFL) value else null
    }

    private fun looksNumericHost(host: String): Boolean {
        val parts = host.split('.')
        if (parts.isEmpty() || parts.size > 4) return false
        return parts.all { p ->
            p.isNotEmpty() && (
                p.all { it.isDigit() } ||
                    (p.length > 2 && (p.startsWith("0x") || p.startsWith("0X")) &&
                        p.substring(2).all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' })
                )
        }
    }

    private fun isPrivateIpv4(value: Long): Boolean {
        val a = ((value ushr 24) and 0xFF).toInt()
        val b = ((value ushr 16) and 0xFF).toInt()
        val c = ((value ushr 8) and 0xFF).toInt()
        return a == 0 || a == 10 || a == 127 ||
            (a == 169 && b == 254) ||
            (a == 172 && b in 16..31) ||
            (a == 192 && b == 168) ||
            (a == 100 && b in 64..127) ||
            (a == 192 && b == 0 && c == 0) ||
            (a == 192 && b == 0 && c == 2) ||
            (a == 192 && b == 88 && c == 99) ||
            (a == 198 && (b == 18 || b == 19)) ||
            (a == 198 && b == 51 && c == 100) ||
            (a == 203 && b == 0 && c == 113) ||
            a >= 224
    }

    private fun parseIpv6(host: String): IntArray? {
        var s = host
        if (s.startsWith("[") && s.endsWith("]")) s = s.substring(1, s.length - 1)
        val zone = s.indexOf('%')
        if (zone >= 0) s = s.substring(0, zone)
        if (s.isEmpty() || ':' !in s) return null
        val halves = s.split("::", limit = 2)
        if (halves.size > 2) return null
        fun parseGroups(seg: String): MutableList<Int>? {
            val out = mutableListOf<Int>()
            if (seg.isEmpty()) return out
            val tokens = seg.split(':')
            for ((idx, tok) in tokens.withIndex()) {
                if (tok.isEmpty()) return null
                if (tok.contains('.')) {
                    if (idx != tokens.lastIndex) return null
                    val v4 = parseIpv4Number(tok) ?: return null
                    if (v4 !in 0..0xFFFFFFFFL) return null
                    out.add(((v4 ushr 16) and 0xFFFFL).toInt())
                    out.add((v4 and 0xFFFFL).toInt())
                } else {
                    if (tok.length > 4) return null
                    if (!tok.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
                    out.add(tok.toInt(16))
                }
            }
            return out
        }
        val left = parseGroups(halves[0]) ?: return null
        if (halves.size == 1) {
            if (left.size != 8) return null
            return left.toIntArray()
        }
        val right = parseGroups(halves[1]) ?: return null
        if (left.size + right.size >= 8) return null
        val result = ArrayList<Int>(8)
        result.addAll(left)
        repeat(8 - left.size - right.size) { result.add(0) }
        result.addAll(right)
        return if (result.size == 8) result.toIntArray() else null
    }

    private fun isPrivateIpv6(groups: IntArray): Boolean {
        if (groups.size != 8) return true
        val prefixZero = groups[0] == 0 && groups[1] == 0 && groups[2] == 0 && groups[3] == 0 && groups[4] == 0
        if (prefixZero && groups[5] == 0 && groups[6] == 0 && groups[7] == 0) return true // ::
        if (prefixZero && groups[5] == 0 && groups[6] == 0 && groups[7] == 1) return true // ::1
        if (prefixZero && groups[5] == 0xFFFF) {
            val v4 = ((groups[6].toLong() and 0xFFFFL) shl 16) or (groups[7].toLong() and 0xFFFFL)
            return isPrivateIpv4(v4)
        }
        if (prefixZero && groups[5] == 0) {
            val v4 = ((groups[6].toLong() and 0xFFFFL) shl 16) or (groups[7].toLong() and 0xFFFFL)
            return isPrivateIpv4(v4)
        }
        val g0 = groups[0] and 0xFFFF
        val g1 = groups[1] and 0xFFFF
        if ((g0 and 0xFE00) == 0xFC00) return true // fc00::/7 unique local
        if ((g0 and 0xFFC0) == 0xFE80) return true // fe80::/10 link-local
        if ((g0 and 0xFFC0) == 0xFEC0) return true // fec0::/10 site-local (deprecated)
        if ((g0 and 0xFF00) == 0xFF00) return true // ff00::/8 multicast
        if (g0 == 0x2001 && g1 == 0x0DB8) return true // 2001:db8::/32 documentation
        if (g0 == 0x2002) { // 6to4 embeds an IPv4 address in groups 1..2
            val v4 = ((g1.toLong() and 0xFFFFL) shl 16) or (groups[2].toLong() and 0xFFFFL)
            return isPrivateIpv4(v4)
        }
        if (g0 == 0x0064 && g1 == 0xFF9B) { // NAT64 well-known/local-use prefixes
            if (groups[2] == 1) return true
            if (groups[2] == 0 && groups[3] == 0 && groups[4] == 0 && groups[5] == 0) {
                val v4 = ((groups[6].toLong() and 0xFFFFL) shl 16) or (groups[7].toLong() and 0xFFFFL)
                return isPrivateIpv4(v4)
            }
        }
        return false
    }

    private fun canonicalizeHost(rawHost: String): String {
        var host = decodePercentHost(rawHost.trim().trim('[', ']').lowercase())
        if (host.any { it.code > 0x7F }) {
            host = runCatching { Normalizer.normalize(host, Normalizer.Form.NFKC) }.getOrDefault(host).lowercase()
        }
        host = host.replace('\u3002', '.').replace('\uFF0E', '.').replace('\uFF61', '.')
        return host.trimEnd('.')
    }

    /** Local network / SSRF shield: loopback, RFC1918, link-local, CGNAT, IPv6 ULA/link-local, metadata. */
    fun isPrivateHost(rawHost: String): Boolean {
        val host = canonicalizeHost(rawHost)
        if (host.isEmpty()) return false
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local")) return true
        if (host == "metadata.google.internal" || host == "metadata") return true
        if (host.contains(':')) {
            val groups = parseIpv6(host) ?: return true
            return isPrivateIpv6(groups)
        }
        if (looksNumericHost(host)) {
            val v4 = parseIpv4Number(host) ?: return true
            if (!host.contains('.')) return true // bare numeric/hex/octal host forms are blocked
            return isPrivateIpv4(v4)
        }
        return false
    }

    fun firstPartyHost(url: String): String = parseUrlParts(url)?.host ?: ""

    /** Keeps local messages purely monochrome. */

    const val REPORT_ABUSE_URL = "https://safebrowsing.google.com/safebrowsing/report_phish/?url="
    const val TRANSLATE_URL = "https://translate.google.com/translate?sl=auto&tl=en&u="

    private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "svg", "avif", "ico")

    private fun isValidHostName(host: String, requireDot: Boolean): Boolean {
        if (host.isEmpty() || host.length > 253) return false
        if (requireDot && !host.contains('.')) return false
        if (host.startsWith('.') || host.endsWith('.') || host.contains("..")) return false
        return host.split('.').all { HOST_LABEL_REGEX.matches(it) }
    }

    private fun cleanRuleLine(raw: String): String = raw.trim().removePrefix("\uFEFF").trim()

    private fun isCosmeticRule(rule: String): Boolean = COSMETIC_MARKERS.any { rule.contains(it) }

    /**
     * Extracts a host-only domain from either the bundled `domain|CATEGORY` format or
     * host-only EasyList rules (`||example.com^`). Path/option-specific EasyList rules are
     * intentionally skipped because a domain-only blocklist cannot enforce their scope safely.
     */
    private fun extractBlocklistHost(rule: String): String? {
        if (rule.startsWith("@@")) return null
        if (rule.startsWith("||")) {
            val body = rule.removePrefix("||").trim()
            if (body.isEmpty() || body.contains('$')) return null
            if (body.any { it == '/' || it == '*' || it == '?' || it == ':' || it == '|' }) return null
            var host = body
            if (host.endsWith('^')) host = host.dropLast(1)
            if (host.contains('^')) return null
            return host.trim().lowercase().trimEnd('.').ifEmpty { null }
        }
        if ('|' in rule) {
            return rule.substringBefore('|').trim().lowercase().trimEnd('.').ifEmpty { null }
        }
        if (rule.startsWith("|") || rule.any { it.isWhitespace() } || rule.contains('$')) return null
        if (rule.any { it == '/' || it == '*' || it == '^' || it == '=' || it == ':' }) return null
        return rule.trim().lowercase().trimEnd('.').ifEmpty { null }
    }

    /** Parses bundled blocklist lines (domain|CATEGORY), ignoring comments and malformed hosts. */
    fun parseBlocklistLines(lines: Sequence<String>): Set<String> {
        val set = HashSet<String>()
        lines.forEach { line ->
            val trimmed = cleanRuleLine(line)
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("!") || trimmed.startsWith("[")) return@forEach
            if (isCosmeticRule(trimmed)) return@forEach
            val rule = trimmed.substringBefore('#').trim()
            if (rule.isEmpty() || rule.startsWith("@@")) return@forEach
            val host = extractBlocklistHost(rule) ?: return@forEach
            if (isValidHostName(host, requireDot = true)) set.add(host)
        }
        return set
    }

    /** Loads the bundled on-device blocklist (domain|CATEGORY). No network fetch, ever. */
    fun loadBlocklist(context: Context): Set<String> =
        runCatching {
            context.assets.open("blocklist.txt").bufferedReader().useLines { lines ->
                parseBlocklistLines(lines)
            }
        }.getOrDefault(emptySet())

    /** Exact host or any parent domain match, e.g. ads.example.doubleclick.net -> doubleclick.net. */
    fun hostOf(url: String): String =
        parseUrlParts(url)?.host?.trimEnd('.')?.removePrefix("www.") ?: ""

    fun isBlocked(host: String, blocklist: Set<String>): Boolean {
        var cur = host.trim().trim('[', ']').lowercase().trimEnd('.')
        if (cur.isEmpty() || cur.contains(':') || cur.contains('/') || cur.any { it.isWhitespace() }) return false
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
        if (LOOPBACK_INPUT_REGEX.matches(s)) return true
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
        if (looksLikeUrl(s)) {
            val whitelist = prefs.devWhitelist()
            // Preserve cleartext only for explicitly whitelisted loopback host:port entries, or for
            // an exact localhost candidate so the Error Card "Allow localhost" action can retry the
            // same scheme after whitelisting (the SSRF shield still blocks it until then).
            if (s.startsWith("http://", true) && isDevAllowedParts(whitelist, s)) return s
            if (s.startsWith("http://", true) && localhostWhitelistEntry(s) != null) return s
            if (!s.contains("://") && isDevAllowedParts(whitelist, "http://$s")) return "http://$s"
            if (!s.contains("://") && localhostWhitelistEntry("http://$s") != null) return "http://$s"
            return normalizeAddress(s)
        }
        return buildSearchUrl(prefs.engine(prefs.searchEngineId).template, s)
    }

    /** True when the URL targets loopback / private LAN / cloud metadata (SSRF shield). */
    fun isPrivateUrl(url: String): Boolean {
        val parts = parseUrlParts(url) ?: return false
        return isPrivateHost(parts.host)
    }

    /** Explicit local dev whitelist check: http/https localhost/127.0.0.1 with a listed port. */
    fun isDevAllowedParts(whitelist: Set<String>, url: String): Boolean {
        val parts = parseUrlParts(url) ?: return false
        if (parts.hasUserInfo) return false
        if (parts.scheme != "http" && parts.scheme != "https") return false
        val host = parts.host
        if (host != "localhost" && host != "127.0.0.1") return false
        val port = when {
            parts.explicitPort -> parts.port
            parts.scheme == "https" -> 443
            else -> 80
        }
        if (port !in 1..65535) return false
        val canonical = "$host:$port"
        return whitelist.any { normalizeDevWhitelistEntry(it) == canonical }
    }

    fun isDevAllowedUrl(prefs: Prefs, url: String): Boolean = isDevAllowedParts(prefs.devWhitelist(), url)

    /**
     * Canonical `host:port` entry for the Error Card one-tap "Allow localhost" action.
     * Only exact http/https `localhost` or `127.0.0.1` URLs with an explicit valid port qualify;
     * LAN, private, metadata, IPv6, subdomain, userinfo and default-port-only URLs return null.
     */
    fun localhostWhitelistEntry(url: String): String? {
        val parts = parseUrlParts(url) ?: return null
        if (parts.hasUserInfo) return null
        if (parts.scheme != "http" && parts.scheme != "https") return null
        if (!parts.explicitPort) return null
        if (parts.host != "localhost" && parts.host != "127.0.0.1") return null
        return normalizeDevWhitelistEntry("${parts.host}:${parts.port}")
    }

    /** True only for exact internal pages served under https://openweb.local. */
    fun isLocalPageUrl(url: String): Boolean {
        val parts = parseUrlParts(url) ?: return false
        if (parts.hasUserInfo) return false
        if (parts.scheme != "https" || parts.host != LOCAL_HOST) return false
        if (parts.explicitPort && parts.port != 443) return false
        return true
    }

    /** HTTPS-first unless the URL is an explicitly whitelisted local development server. */
    fun secureUrl(whitelist: Set<String>, url: String): String {
        val raw = url.trim()
        if (raw.startsWith("http://", true) && isDevAllowedParts(whitelist, raw)) return raw
        return httpsUpgrade(raw)
    }

    fun secureUrl(prefs: Prefs, url: String): String = secureUrl(prefs.devWhitelist(), url)

    /** SSRF shield: public hosts pass; loopback/LAN/metadata pass only as explicit dev whitelist. */
    fun passesSsrfShield(whitelist: Set<String>, url: String): Boolean {
        val parts = parseUrlParts(url) ?: return false
        if (parts.scheme != "http" && parts.scheme != "https") return false
        if (isLocalPageUrl(url)) return true
        if (!isPrivateHost(parts.host)) return true
        return isDevAllowedParts(whitelist, url)
    }

    fun passesSsrfShield(prefs: Prefs, url: String): Boolean = passesSsrfShield(prefs.devWhitelist(), url)

    /**
     * Strict endpoint gate for user-configured remote services (e.g. Ask AI): public HTTPS only,
     * no userinfo, no app-local pages and no loopback/LAN/metadata destinations.
     */
    fun isPublicHttpsUrl(raw: String): Boolean {
        val url = raw.trim()
        if (url.isEmpty()) return false
        val parts = parseUrlParts(url) ?: return false
        if (parts.scheme != "https" || parts.host.isEmpty() || parts.hasUserInfo) return false
        if (isLocalPageUrl(url) || isPrivateHost(parts.host)) return false
        return passesSsrfShield(emptySet(), url)
    }

    private fun wildcardRegex(
        pattern: String,
        anchoredStart: Boolean,
        anchoredEnd: Boolean,
        ignoreCase: Boolean = true
    ): Regex? = runCatching {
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
        Regex(sb.toString(), if (ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet())
    }.getOrNull()

    /** Resource types used by EasyList `$` type options. */
    enum class FilterResourceType {
        DOCUMENT, SCRIPT, IMAGE, STYLESHEET, FONT, MEDIA, XMLHTTPREQUEST, SUBDOCUMENT, OBJECT, WEBSOCKET, PING, OTHER, UNKNOWN
    }

    /** Per-request context needed to evaluate EasyList `$third-party`, `$domain=` and type options. */
    data class FilterRequest(
        val pageHost: String = "",
        val resourceType: FilterResourceType = FilterResourceType.UNKNOWN
    )

    /** Maps a WebView request (main-frame flag, Sec-Fetch-Dest, URL fallback) to a filter resource type. */
    fun filterResourceType(url: String, isMainFrame: Boolean, secFetchDest: String?): FilterResourceType {
        if (isMainFrame) return FilterResourceType.DOCUMENT
        when (secFetchDest?.trim()?.lowercase()) {
            "document" -> return FilterResourceType.SUBDOCUMENT
            "iframe", "frame" -> return FilterResourceType.SUBDOCUMENT
            "embed", "object" -> return FilterResourceType.OBJECT
            "script", "worker", "sharedworker", "serviceworker" -> return FilterResourceType.SCRIPT
            "image" -> return FilterResourceType.IMAGE
            "style" -> return FilterResourceType.STYLESHEET
            "font" -> return FilterResourceType.FONT
            "video", "audio", "track" -> return FilterResourceType.MEDIA
            "empty" -> return FilterResourceType.XMLHTTPREQUEST
            "websocket" -> return FilterResourceType.WEBSOCKET
        }
        val pathEnd = url.indexOfFirst { it == '?' || it == '#' }.let { if (it < 0) url.length else it }
        val schemeEnd = url.indexOf("://")
        val pathStart = if (schemeEnd >= 0) url.indexOf('/', schemeEnd + 3).let { if (it < 0 || it >= pathEnd) pathEnd else it } else 0
        val path = url.substring(pathStart, pathEnd).substringBefore('?').substringBefore('#')
        return when (path.substringAfterLast('.', "").lowercase()) {
            "js", "mjs", "cjs" -> FilterResourceType.SCRIPT
            "css" -> FilterResourceType.STYLESHEET
            "png", "jpg", "jpeg", "gif", "webp", "svg", "avif", "ico", "bmp" -> FilterResourceType.IMAGE
            "woff", "woff2", "ttf", "otf", "eot" -> FilterResourceType.FONT
            "mp4", "webm", "mkv", "mov", "m4v", "m3u8", "mpd", "mp3", "m4a", "ogg", "wav", "flac", "aac", "opus" ->
                FilterResourceType.MEDIA
            else -> FilterResourceType.OTHER
        }
    }

    private data class ParsedFilterOptions(
        val supported: Boolean,
        val caseSensitive: Boolean,
        val requiredTypes: Set<FilterResourceType>,
        val excludedTypes: Set<FilterResourceType>,
        val thirdParty: Boolean?,
        val domainIncludes: List<String>,
        val domainExcludes: List<String>
    )

    private fun filterTypeForToken(token: String): FilterResourceType? = when (token) {
        "script" -> FilterResourceType.SCRIPT
        "image" -> FilterResourceType.IMAGE
        "stylesheet", "css" -> FilterResourceType.STYLESHEET
        "font" -> FilterResourceType.FONT
        "media" -> FilterResourceType.MEDIA
        "object" -> FilterResourceType.OBJECT
        "xmlhttprequest", "xhr" -> FilterResourceType.XMLHTTPREQUEST
        "subdocument", "frame" -> FilterResourceType.SUBDOCUMENT
        "document", "doc" -> FilterResourceType.DOCUMENT
        "websocket" -> FilterResourceType.WEBSOCKET
        "ping" -> FilterResourceType.PING
        "other" -> FilterResourceType.OTHER
        else -> null
    }

    private fun parseFilterOptions(tokens: List<String>): ParsedFilterOptions {
        var supported = true
        var caseSensitive = false
        var thirdParty: Boolean? = null
        val requiredTypes = mutableSetOf<FilterResourceType>()
        val excludedTypes = mutableSetOf<FilterResourceType>()
        val domainIncludes = mutableListOf<String>()
        val domainExcludes = mutableListOf<String>()
        for (rawToken in tokens) {
            if (rawToken.startsWith("domain=")) {
                val rawDomains = rawToken.removePrefix("domain=").split('|').map { it.trim() }.filter { it.isNotEmpty() }
                if (rawDomains.isEmpty()) {
                    supported = false
                    continue
                }
                for (item in rawDomains) {
                    val negated = item.startsWith("~")
                    val domain = if (negated) item.removePrefix("~") else item
                    if (!isValidHostName(domain, requireDot = false)) {
                        supported = false
                        continue
                    }
                    if (negated) domainExcludes.add(domain) else domainIncludes.add(domain)
                }
                continue
            }
            var negated = false
            var token = rawToken
            if (token.startsWith("~")) {
                negated = true
                token = token.removePrefix("~")
            }
            when {
                token == "third-party" || token == "3p" -> thirdParty = !negated
                token == "first-party" || token == "1p" -> thirdParty = negated
                token == "match-case" -> if (negated) supported = false else caseSensitive = true
                token == "important" || token == "all" -> if (negated) supported = false
                else -> {
                    val type = filterTypeForToken(token)
                    if (type == null) {
                        // Unsupported modifiers ($csp, $redirect, $removeparam, $header, ...) cannot be
                        // enforced by request matching here; skip the whole rule instead of over-blocking.
                        supported = false
                    } else if (negated) {
                        excludedTypes.add(type)
                    } else {
                        requiredTypes.add(type)
                    }
                }
            }
        }
        return ParsedFilterOptions(
            supported, caseSensitive, requiredTypes, excludedTypes, thirdParty,
            domainIncludes, domainExcludes
        )
    }

    private fun sameSiteHost(a: String, b: String): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        return a == b || a.endsWith(".$b") || b.endsWith(".$a")
    }

    private fun hostWithinDomain(host: String, domain: String): Boolean =
        host == domain || host.endsWith(".$domain")

    private fun ParsedFilterOptions.appliesTo(host: String, request: FilterRequest): Boolean {
        if (!supported) return false
        if (requiredTypes.isNotEmpty() && request.resourceType !in requiredTypes) return false
        if (request.resourceType in excludedTypes) return false
        val pageHost = request.pageHost.trim().lowercase().trimEnd('.')
        if (thirdParty != null) {
            if (pageHost.isEmpty()) return false
            val isThirdParty = !sameSiteHost(pageHost, host)
            if (isThirdParty != thirdParty) return false
        }
        if (domainIncludes.isNotEmpty() || domainExcludes.isNotEmpty()) {
            if (pageHost.isEmpty()) return false
            if (domainIncludes.isNotEmpty() && domainIncludes.none { hostWithinDomain(pageHost, it) }) return false
            if (domainExcludes.any { hostWithinDomain(pageHost, it) }) return false
        }
        return true
    }

    /**
     * Minimal EasyList-compatible matcher for user-supplied custom rules:
     *  - `@@` rules are exceptions and win over blocking rules;
     *  - `||domain^` / `||domain` match the host or any subdomain;
     *  - `|` anchors, `^` is a separator and `*` is a wildcard;
     *  - `/regex/` lines are matched as regular expressions;
     *  - anything else is a case-insensitive substring match against the full URL.
     *  - `$options` are enforced when a [FilterRequest] context is supplied: `$third-party`,
     *    `$first-party`, `$domain=a|~b`, resource types and `$match-case`; unsupported modifiers make
     *    the rule inapplicable. Without a request context, options are ignored for backward compat.
     */
    fun matchesCustomFilter(prefs: Prefs, url: String, request: FilterRequest? = null): Boolean =
        matchesCustomRules(prefs.customFilters(), url, null, request)

    /** Splits EasyList `$options` while keeping regex rules such as `/banner\d+/$script` intact. */
    private fun splitRuleBody(rawBody: String): Pair<String, String> {
        if (rawBody.startsWith("/")) {
            val lastSlash = rawBody.lastIndexOf('/')
            if (lastSlash > 0) {
                val after = rawBody.substring(lastSlash + 1)
                if (after.isEmpty()) return rawBody to ""
                if (after.startsWith("$")) {
                    return rawBody.substring(0, lastSlash + 1).trim() to after.substring(1)
                }
            }
        }
        val dollar = rawBody.indexOf('$')
        return if (dollar >= 0) {
            Pair(rawBody.substring(0, dollar).trim(), rawBody.substring(dollar + 1))
        } else {
            Pair(rawBody, "")
        }
    }

    /** Pure EasyList-style matcher for unit testing; exceptions (@@) always win over blocks. */
    fun matchesCustomRules(
        rules: List<String>,
        url: String,
        hostOverride: String? = null,
        request: FilterRequest? = null
    ): Boolean {
        if (rules.isEmpty()) return false
        val target = url.trim()
        if (target.isEmpty()) return false
        val host = (hostOverride ?: firstPartyHost(target)).lowercase().trimEnd('.')
        var blocked = false
        for (raw in rules) {
            val rule = cleanRuleLine(raw)
            if (rule.isEmpty() || rule.startsWith("!") || rule.startsWith("[") || rule.startsWith("#")) continue
            if (isCosmeticRule(rule)) continue
            val exception = rule.startsWith("@@")
            val rawBody = if (exception) rule.removePrefix("@@").trim() else rule
            if (rawBody.isEmpty()) continue
            val (parsedBody, optionsRaw) = splitRuleBody(rawBody)
            val optionTokens = optionsRaw.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            if (optionTokens.any { it == "badfilter" }) continue
            val options = if (request != null) parseFilterOptions(optionTokens) else null
            if (options != null && (!options.supported || !options.appliesTo(host, request!!))) continue
            val body = parsedBody.trim()
            if (body.isEmpty() || body == "/" || body == "//") continue
            val caseSensitive = options?.caseSensitive == true
            val isRegexRule = body.length > 2 && body.startsWith("/") && body.endsWith("/")
            val matched = when {
                isRegexRule -> runCatching {
                    val pattern = body.substring(1, body.length - 1)
                    val regex = if (caseSensitive) Regex(pattern) else Regex(pattern, RegexOption.IGNORE_CASE)
                    regex.containsMatchIn(target)
                }.getOrDefault(false)
                body.startsWith("||") -> matchesDomainRule(body.removePrefix("||"), target, host, !caseSensitive)
                body.startsWith("|") -> {
                    val pattern = body.removePrefix("|").removeSuffix("|")
                    val regex = wildcardRegex(
                        pattern,
                        anchoredStart = true,
                        anchoredEnd = body.endsWith("|"),
                        ignoreCase = !caseSensitive
                    )
                    regex != null && regex.containsMatchIn(target)
                }
                else -> matchesUrlPattern(body, target, !caseSensitive)
            }
            if (matched) {
                if (exception) return false
                blocked = true
            }
        }
        return blocked
    }

    private fun matchesDomainRule(ruleBody: String, url: String, host: String, ignoreCase: Boolean = true): Boolean {
        var body = ruleBody
        if (body.startsWith("*.")) body = body.removePrefix("*.")
        if (body.isEmpty()) return false
        var hostEnd = body.length
        for (i in body.indices) {
            val c = body[i]
            if (c == '/' || c == '^' || c == '*' || c == '?' || c == ':' || c == '|') {
                hostEnd = i
                break
            }
        }
        var domain = body.substring(0, hostEnd).trim().lowercase()
        if (domain.endsWith('.')) domain = domain.dropLast(1)
        if (!isValidHostName(domain, requireDot = false)) return false
        if (!(host == domain || host.endsWith(".$domain"))) return false
        var tail = body.substring(hostEnd)
        if (tail.startsWith("^")) tail = tail.substring(1)
        if (tail.isEmpty() || tail == "|" || tail == "^") return true
        val anchoredEnd = tail.endsWith("|")
        val pattern = if (anchoredEnd) tail.dropLast(1) else tail
        if (pattern.isEmpty()) return true
        val regex = wildcardRegex(pattern, anchoredStart = false, anchoredEnd = anchoredEnd, ignoreCase = ignoreCase) ?: return false
        return regex.containsMatchIn(url)
    }

    private fun matchesUrlPattern(body: String, url: String, ignoreCase: Boolean = true): Boolean {
        val anchoredEnd = body.endsWith("|")
        val pattern = if (anchoredEnd) body.dropLast(1) else body
        if (pattern.isEmpty()) return false
        val regex = wildcardRegex(pattern, anchoredStart = false, anchoredEnd = anchoredEnd, ignoreCase = ignoreCase) ?: return false
        return regex.containsMatchIn(url)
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
    const val ALLOW_LOCALHOST_PATH = "/__allow_localhost"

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

    /** Defense-in-depth CSP for every local page: no scripts, frames, objects, forms or base changes. */
    private const val LOCAL_PAGE_CSP =
        "default-src 'none'; img-src https: data:; style-src 'unsafe-inline'; font-src https: data:; " +
            "media-src https: data:; base-uri 'none'; form-action 'none'"

    private fun htmlResponse(html: String): WebResourceResponse = WebResourceResponse(
        "text/html", "utf-8", 200, "OK",
        mapOf(
            "Cache-Control" to "no-store",
            "X-Content-Type-Options" to "nosniff",
            "Content-Security-Policy" to LOCAL_PAGE_CSP
        ),
        ByteArrayInputStream(html.toByteArray(Charsets.UTF_8))
    )

    private fun notFound(): WebResourceResponse = WebResourceResponse(
        "text/plain", "utf-8", 404, "Not Found",
        mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(ByteArray(0))
    )

    /** Clean monochrome local message page (SSL blocked / network error). */
    fun messagePage(
        tag: String,
        title: String,
        message: String,
        url: String?,
        retryHref: String?,
        allowLocalhost: Boolean = false
    ): String {
        val escapedUrl = if (url.isNullOrBlank()) "" else "<p class=\"muted\">${Security.escapeHtml(url)}</p>"
        val retry = if (!retryHref.isNullOrBlank()) {
            "<a class=\"btn\" href=\"${Security.escapeHtml(retryHref)}\">Try again</a>"
        } else ""
        val allow = if (allowLocalhost) {
            "<a class=\"btn ghost\" href=\"https://${Security.LOCAL_HOST}$ALLOW_LOCALHOST_PATH\">Allow localhost</a>"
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
<div class="actions">$allow$retry$home</div></div></body></html>"""
    }

    fun errorUrl(
        tag: String,
        title: String,
        message: String,
        url: String?,
        retryHref: String?,
        allowLocalhost: Boolean = false
    ): String = store(messagePage(tag, title, message, url, retryHref, allowLocalhost))

    private val DROP_WITH_CONTENT = setOf(
        "script", "iframe", "frameset", "object", "applet", "svg", "math", "template"
    )
    private val DROP_VOID_TAGS = setOf("base", "link", "meta", "embed", "frame", "param")
    private val URL_ATTRIBUTES = setOf(
        "href", "src", "action", "formaction", "poster", "background", "cite", "data",
        "xlink:href", "longdesc", "usemap", "manifest"
    )
    private val IMAGE_URL_ATTRIBUTES = setOf("src", "poster", "background")
    private val SAFE_ATTR_NAME = Regex("^[A-Za-z_:][A-Za-z0-9_.:-]*$")
    private val SAFE_DATA_IMAGE = Regex("^data:image/(png|jpe?g|gif|webp)[;,]")
    private val HTML_ENTITIES = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'",
        "nbsp" to "\u00A0", "colon" to ":", "semi" to ";", "sol" to "/", "bsol" to "\\",
        "quest" to "?", "num" to "#", "percnt" to "%", "lpar" to "(", "rpar" to ")",
        "commat" to "@", "period" to ".", "comma" to ",", "tab" to "\t", "newline" to "\n",
        "equals" to "=", "plus" to "+", "excl" to "!", "ast" to "*", "dollar" to "$",
        "lowbar" to "_", "hyphen" to "-", "grave" to "`", "tilde" to "~", "vert" to "|"
    )

    private class ParsedTag(val attributes: List<Pair<String, String?>>, val nextIndex: Int)

    private fun parseTagAttributes(html: String, start: Int): ParsedTag? {
        val attrs = ArrayList<Pair<String, String?>>()
        var p = start
        val n = html.length
        while (p < n) {
            while (p < n && (html[p].isWhitespace() || html[p] == '/')) p++
            if (p >= n) return null
            if (html[p] == '>') return ParsedTag(attrs, p + 1)
            val nameStart = p
            while (p < n) {
                val c = html[p]
                if (c.isWhitespace() || c == '=' || c == '>' || c == '/') break
                p++
            }
            if (p == nameStart) {
                p++
                continue
            }
            val name = html.substring(nameStart, p)
            var q = p
            while (q < n && html[q].isWhitespace()) q++
            var value: String? = null
            if (q < n && html[q] == '=') {
                q++
                while (q < n && html[q].isWhitespace()) q++
                if (q >= n) return null
                if (html[q] == '"' || html[q] == '\'') {
                    val quote = html[q]
                    q++
                    val valueStart = q
                    while (q < n && html[q] != quote) q++
                    if (q >= n) return null
                    value = html.substring(valueStart, q)
                    q++
                } else {
                    val valueStart = q
                    while (q < n && !html[q].isWhitespace() && html[q] != '>') q++
                    value = html.substring(valueStart, q)
                }
            }
            attrs.add(name to value)
            p = q
        }
        return null
    }

    private fun findClosingTag(html: String, from: Int, tag: String): IntArray? {
        val needle = "</$tag"
        var search = from
        while (true) {
            val idx = html.indexOf(needle, search, ignoreCase = true)
            if (idx < 0) return null
            val afterName = idx + needle.length
            val c = if (afterName < html.length) html[afterName] else '>'
            if (c == '>' || c == '/' || c.isWhitespace()) {
                val gt = html.indexOf('>', afterName)
                return if (gt < 0) intArrayOf(idx, html.length) else intArrayOf(idx, gt + 1)
            }
            search = idx + 1
        }
    }

    private fun decodeHtmlEntities(raw: String): String {
        if ('&' !in raw) return raw
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '&' && i + 1 < raw.length) {
                if (raw[i + 1] == '#') {
                    var j = i + 2
                    val hex = j < raw.length && (raw[j] == 'x' || raw[j] == 'X')
                    if (hex) j++
                    val digitsStart = j
                    while (j < raw.length) {
                        val ch = raw[j]
                        val ok = if (hex) ch.isDigit() || ch.lowercaseChar() in 'a'..'f' else ch.isDigit()
                        if (!ok) break
                        j++
                    }
                    if (j > digitsStart) {
                        val cp = raw.substring(digitsStart, j).toIntOrNull(if (hex) 16 else 10)
                        if (cp != null && cp in 0..0x10FFFF && cp !in 0xD800..0xDFFF) {
                            sb.append(String(Character.toChars(cp)))
                        }
                        if (j < raw.length && raw[j] == ';') j++
                        i = j
                        continue
                    }
                } else {
                    val semi = raw.indexOf(';', i + 1)
                    if (semi in (i + 1)..(i + 12)) {
                        val name = raw.substring(i + 1, semi).lowercase()
                        val replacement = HTML_ENTITIES[name]
                        if (replacement != null) {
                            sb.append(replacement)
                            i = semi + 1
                            continue
                        }
                    } else {
                        var handled = false
                        for ((name, replacement) in HTML_ENTITIES) {
                            if (raw.regionMatches(i + 1, name, 0, name.length, ignoreCase = true)) {
                                sb.append(replacement)
                                i += 1 + name.length
                                handled = true
                                break
                            }
                        }
                        if (handled) continue
                    }
                }
            }
            sb.append(c)
            i++
        }
        return sb.toString()
    }

    private fun sanitizeCss(css: String): String {
        var s = css.replace(Regex("(?is)@import[^;]*(?:;|\\z)"), "")
        s = s.replace(Regex("(?i)(javascript|vbscript)\\s*:"), "blocked:")
        s = s.replace(Regex("(?i)expression\\s*\\("), "blocked(")
        s = s.replace(Regex("(?i)(?:-moz-binding|behavior)\\s*:[^;]*;?"), "")
        s = s.replace(Regex("(?i)data\\s*:\\s*text/html"), "blocked")
        return s.replace("<", "")
    }

    private fun isSafeUrlValue(attrName: String, rawValue: String): Boolean {
        val decoded = decodeHtmlEntities(rawValue)
        val compact = buildString {
            for (ch in decoded) {
                if (!ch.isWhitespace() && !ch.isISOControl() && ch != '\u0000' && ch != '\uFEFF') append(ch)
            }
        }.lowercase()
        if (compact.isEmpty()) return true
        val colon = compact.indexOf(':')
        if (colon < 0) return true
        val firstDelimiter = compact.indexOfFirst { it == '/' || it == '?' || it == '#' }
        if (firstDelimiter in 0 until colon) return true
        val scheme = compact.substring(0, colon)
        return when (scheme) {
            "http", "https", "mailto", "tel" -> true
            "data" -> attrName in IMAGE_URL_ATTRIBUTES && SAFE_DATA_IMAGE.containsMatchIn(compact)
            else -> false
        }
    }

    /**
     * Strips active content from captured HTML before it is stored as an offline page.
     *
     * Removes dangerous elements together with their content (script, frames, plugins, SVG/MathML,
     * templates), drops comments/doctypes, strips event-handler and URL-spoofing attributes, checks
     * URL schemes after entity decoding, sanitizes inline CSS, and drops unterminated tags instead of
     * leaving them for the HTML parser. Local pages also carry a script-free CSP header.
     */
    fun sanitizeSavedHtml(html: String): String {
        val out = StringBuilder(html.length)
        val n = html.length
        var i = 0
        while (i < n) {
            val lt = html.indexOf('<', i)
            if (lt < 0) {
                out.append(html, i, n)
                break
            }
            if (lt > i) out.append(html, i, lt)
            i = lt
            if (html.startsWith("<!--", i)) {
                val end = html.indexOf("-->", i + 4)
                i = if (end < 0) n else end + 3
                continue
            }
            if (html.startsWith("<![CDATA[", i, ignoreCase = true)) {
                val end = html.indexOf("]]>", i + 9)
                i = if (end < 0) n else end + 3
                continue
            }
            if (html.startsWith("<!", i) || html.startsWith("<?", i)) {
                val end = html.indexOf('>', i + 2)
                i = if (end < 0) n else end + 1
                continue
            }
            if (html.startsWith("</", i)) {
                var j = i + 2
                while (j < n && (html[j].isLetterOrDigit() || html[j] == '-')) j++
                val end = html.indexOf('>', j)
                if (end < 0) {
                    i = n
                    continue
                }
                val tag = html.substring(i + 2, j).lowercase()
                if (tag.isNotEmpty() && tag !in DROP_WITH_CONTENT && tag !in DROP_VOID_TAGS && tag != "style") {
                    out.append("</").append(tag).append('>')
                }
                i = end + 1
                continue
            }
            if (i + 1 >= n || !html[i + 1].isLetter()) {
                out.append("&lt;")
                i++
                continue
            }
            var j = i + 1
            while (j < n && (html[j].isLetterOrDigit() || html[j] == '-')) j++
            val tag = html.substring(i + 1, j).lowercase()
            val parsed = parseTagAttributes(html, j)
            if (parsed == null) break
            if (tag in DROP_VOID_TAGS) {
                i = parsed.nextIndex
                continue
            }
            if (tag in DROP_WITH_CONTENT) {
                val close = findClosingTag(html, parsed.nextIndex, tag)
                i = close?.get(1) ?: n
                continue
            }
            if (tag == "style") {
                val close = findClosingTag(html, parsed.nextIndex, "style")
                val css = if (close == null) html.substring(parsed.nextIndex) else html.substring(parsed.nextIndex, close[0])
                out.append("<style>").append(sanitizeCss(css)).append("</style>")
                i = close?.get(1) ?: n
                continue
            }
            out.append('<').append(tag)
            for ((rawName, rawValue) in parsed.attributes) {
                if (!SAFE_ATTR_NAME.matches(rawName)) continue
                val lowerName = rawName.lowercase()
                if (lowerName.startsWith("on")) continue
                if (lowerName == "srcdoc" || lowerName == "srcset" || lowerName == "ping" ||
                    lowerName == "is" || lowerName == "nonce"
                ) continue
                if (lowerName == "style") {
                    if (rawValue != null) {
                        val css = sanitizeCss(decodeHtmlEntities(rawValue))
                        out.append(" style=\"").append(Security.escapeHtml(css)).append('"')
                    }
                    continue
                }
                if (lowerName in URL_ATTRIBUTES) {
                    if (rawValue == null || !isSafeUrlValue(lowerName, rawValue)) continue
                }
                if (rawValue == null) {
                    out.append(' ').append(lowerName)
                } else {
                    val value = decodeHtmlEntities(rawValue)
                    out.append(' ').append(lowerName).append("=\"").append(Security.escapeHtml(value)).append('"')
                }
            }
            out.append('>')
            i = parsed.nextIndex
        }
        return out.toString()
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
