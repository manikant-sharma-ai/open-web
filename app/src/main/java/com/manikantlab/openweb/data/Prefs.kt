package com.manikantlab.openweb.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Single on-device preference + data store for Open Web.
 *
 * Security invariants in here are intentionally read-only: there is no setter that can weaken a
 * core protection. UI / theme / layout preferences are freely customizable and never influence
 * the locked-on protections.
 */
class Prefs private constructor(context: Context) {

    val appContext: Context = context.applicationContext
    val sp: SharedPreferences =
        appContext.getSharedPreferences("open_web_prefs", Context.MODE_PRIVATE)

    companion object {
        @Volatile
        private var instance: Prefs? = null

        /**
         * Preference keys that must never be exported or restored from an untrusted profile backup:
         * secrets, security switches that weaken locked-on protections (remote debugging, SSRF
         * whitelist), AI endpoint settings that could redirect existing vault credentials, and
         * runtime state that references local files or counters.
         */
        private val NON_RESTORABLE_PREFIXES = listOf(
            "vault", "ai_", "secret", "dev_whitelist", "web_debugging", "downloads",
            "saved_tabs", "saved_pages", "total_trackers"
        )

        /** True only for user preferences that are safe to export and restore from a backup. */
        fun isRestorablePrefKey(key: String): Boolean =
            key.isNotBlank() && NON_RESTORABLE_PREFIXES.none { key.startsWith(it) }

        fun get(context: Context): Prefs =
            instance ?: synchronized(this) {
                instance ?: Prefs(context).also { instance = it }
            }

        /** Public defaults only. No personal or self-hosted SearXNG URL is hardcoded. */
        val DEFAULT_ENGINES: List<SearchEngine> = listOf(
            SearchEngine("ddg", "DuckDuckGo", "https://duckduckgo.com/?q=%s", "d", true),
            SearchEngine("brave", "Brave Search", "https://search.brave.com/search?q=%s", "b", true),
            SearchEngine("startpage", "Startpage", "https://www.startpage.com/sp/search?query=%s", "s", true),
            SearchEngine("google", "Google", "https://www.google.com/search?q=%s", "g", true)
        )

        val DEFAULT_SHORTCUTS: List<Shortcut> = listOf(
            Shortcut("Wikipedia", "https://www.wikipedia.org", "W"),
            Shortcut("GitHub", "https://github.com", "G"),
            Shortcut("Hacker News", "https://news.ycombinator.com", "H"),
            Shortcut("MDN", "https://developer.mozilla.org", "M")
        )

        fun makeId(prefix: String): String =
            prefix + "_" + java.util.UUID.randomUUID().toString().replace("-", "").take(12)
    }

    // ------------------------------------------------------------------ appearance

    /**
     * 0 = Follow System, 1 = Light, 2 = Dark, 3 = Pure AMOLED Black.
     * Migrates the v0.1 key (0 Light / 1 Dark / 2 AMOLED) once.
     */
    var themeMode: Int
        get() {
            if (sp.contains("theme_mode_v2")) return sp.getInt("theme_mode_v2", 3).coerceIn(0, 3)
            if (sp.contains("theme_mode")) {
                val old = sp.getInt("theme_mode", 2).coerceIn(0, 2)
                val migrated = when (old) { 0 -> 1; 1 -> 2; else -> 3 }
                sp.edit().putInt("theme_mode_v2", migrated).apply()
                return migrated
            }
            return 3
        }
        set(v) = sp.edit().putInt("theme_mode_v2", v.coerceIn(0, 3)).apply()

    /** Last selected dark theme: 2 = Dark, 3 = Pure AMOLED. Migrates the v0.1 encoding once. */
    var lastDarkMode: Int
        get() {
            if (sp.contains("last_dark_mode_v2")) {
                return if (sp.getInt("last_dark_mode_v2", 3) == 2) 2 else 3
            }
            if (sp.contains("last_dark_mode")) {
                val old = sp.getInt("last_dark_mode", 2)
                // v0.1: 1 = Dark, 2 = AMOLED
                val migrated = if (old == 1) 2 else 3
                sp.edit().putInt("last_dark_mode_v2", migrated).apply()
                return migrated
            }
            return 3
        }
        set(v) = sp.edit().putInt("last_dark_mode_v2", if (v == 2) 2 else 3).apply()

    /** Liquid Glass blur intensity in dp (0–24; default 20, recommended 16–24). */
    var blurIntensityDp: Int
        get() = sp.getInt("blur_intensity_dp", 20).coerceIn(0, 24)
        set(v) = sp.edit().putInt("blur_intensity_dp", v.coerceIn(0, 24)).apply()

    /** Glass opacity percentage (35–100). */
    var glassOpacity: Int
        get() = sp.getInt("glass_opacity", 72).coerceIn(35, 100)
        set(v) = sp.edit().putInt("glass_opacity", v.coerceIn(35, 100)).apply()

    var specularBorder: Boolean
        get() = sp.getBoolean("specular_border", true)
        set(v) = sp.edit().putBoolean("specular_border", v).apply()

    /** "Pure Solid OLED / Reduce Transparency" — fallback to solid/semi-opaque glass. */
    var reduceTransparency: Boolean
        get() = sp.getBoolean("reduce_transparency", false)
        set(v) = sp.edit().putBoolean("reduce_transparency", v).apply()

    /** Toolbar position: 0 = bottom, 1 = top. */
    var toolbarPosition: Int
        get() = sp.getInt("toolbar_position", 0).coerceIn(0, 1)
        set(v) = sp.edit().putInt("toolbar_position", v.coerceIn(0, 1)).apply()

    val toolbarAtTop: Boolean get() = toolbarPosition == 1

    /** v0.1 compatibility alias: true when the chrome sits at the bottom. */
    var addressBarBottom: Boolean
        get() = toolbarPosition == 0
        set(v) { toolbarPosition = if (v) 0 else 1 }

    var autoHideToolbar: Boolean
        get() = sp.getBoolean("auto_hide_toolbar", false)
        set(v) = sp.edit().putBoolean("auto_hide_toolbar", v).apply()

    var immersiveFullscreen: Boolean
        get() = sp.getBoolean("immersive_fullscreen", false)
        set(v) = sp.edit().putBoolean("immersive_fullscreen", v).apply()

    /** 0 = Plus Jakarta Sans, 1 = Inter, 2 = System, 3 = Monospace. */
    var fontFamily: Int
        get() = sp.getInt("font_family", 0).coerceIn(0, 3)
        set(v) = sp.edit().putInt("font_family", v.coerceIn(0, 3)).apply()

    /** 0 = Default (circular globe vector), 1 = Custom picked image, 2 = Hidden. */
    var logoMode: Int
        get() = sp.getInt("logo_mode", 0).coerceIn(0, 2)
        set(v) = sp.edit().putInt("logo_mode", v.coerceIn(0, 2)).apply()

    var logoVisible: Boolean
        get() = logoMode != 2
        set(v) { logoMode = if (v) (if (logoMode == 2) 0 else logoMode) else 2 }

    var logoWidthDp: Int
        get() = sp.getInt("logo_width_dp", 92).coerceIn(48, 200)
        set(v) = sp.edit().putInt("logo_width_dp", v.coerceIn(48, 200)).apply()

    var logoHeightDp: Int
        get() = sp.getInt("logo_height_dp", 92).coerceIn(48, 200)
        set(v) = sp.edit().putInt("logo_height_dp", v.coerceIn(48, 200)).apply()

    var logoRadiusDp: Int
        get() = sp.getInt("logo_radius_dp", 46).coerceIn(0, 100)
        set(v) = sp.edit().putInt("logo_radius_dp", v.coerceIn(0, 100)).apply()

    var wallpaperDim: Int
        get() = sp.getInt("wallpaper_dim", 35).coerceIn(0, 80)
        set(v) = sp.edit().putInt("wallpaper_dim", v.coerceIn(0, 80)).apply()

    var wallpaperBlur: Int
        get() = sp.getInt("wallpaper_blur", 0).coerceIn(0, 25)
        set(v) = sp.edit().putInt("wallpaper_blur", v.coerceIn(0, 25)).apply()

    var favColumns: Int
        get() = sp.getInt("fav_columns", 4).coerceIn(3, 6)
        set(v) = sp.edit().putInt("fav_columns", v.coerceIn(3, 6)).apply()

    // ------------------------------------------------------------------ tabs / gestures / reading

    /** 0 = Grid, 1 = List, 2 = Cards. */
    var tabViewMode: Int
        get() = sp.getInt("tab_view_mode", 0).coerceIn(0, 2)
        set(v) = sp.edit().putInt("tab_view_mode", v.coerceIn(0, 2)).apply()

    var tabViewGrid: Boolean
        get() = tabViewMode == 0
        set(v) { tabViewMode = if (v) 0 else 1 }

    var freezeInactiveTabs: Boolean
        get() = sp.getBoolean("freeze_inactive_tabs", true)
        set(v) = sp.edit().putBoolean("freeze_inactive_tabs", v).apply()

    /** 0 = Restore, 1 = Ask, 2 = Don't restore. */
    var restoreMode: Int
        get() = sp.getInt("restore_mode", 0).coerceIn(0, 2)
        set(v) = sp.edit().putInt("restore_mode", v.coerceIn(0, 2)).apply()

    var restoreTabs: Boolean
        get() = restoreMode == RestoreMode.RESTORE
        set(v) { restoreMode = if (v) RestoreMode.RESTORE else RestoreMode.NEVER }

    var undoCloseToast: Boolean
        get() = sp.getBoolean("undo_close_toast", true)
        set(v) = sp.edit().putBoolean("undo_close_toast", v).apply()

    var swipeAddressBar: Boolean
        get() = sp.getBoolean("swipe_address_bar", true)
        set(v) = sp.edit().putBoolean("swipe_address_bar", v).apply()

    var edgeSwipeNavigation: Boolean
        get() = sp.getBoolean("edge_swipe_navigation", true)
        set(v) = sp.edit().putBoolean("edge_swipe_navigation", v).apply()

    var pullToRefresh: Boolean
        get() = sp.getBoolean("pull_to_refresh", true)
        set(v) = sp.edit().putBoolean("pull_to_refresh", v).apply()

    var volumeKeyScroll: Boolean
        get() = sp.getBoolean("volume_key_scroll", false)
        set(v) = sp.edit().putBoolean("volume_key_scroll", v).apply()

    var readerLineHeight: Int
        get() = sp.getInt("reader_line_height", 172).coerceIn(120, 240)
        set(v) = sp.edit().putInt("reader_line_height", v.coerceIn(120, 240)).apply()

    var readerShowImages: Boolean
        get() = sp.getBoolean("reader_show_images", true)
        set(v) = sp.edit().putBoolean("reader_show_images", v).apply()

    var backgroundAudio: Boolean
        get() = sp.getBoolean("background_audio", false)
        set(v) = sp.edit().putBoolean("background_audio", v).apply()

    // ------------------------------------------------------------------ general

    /** 0 = Auto, 1 = Portrait, 2 = Landscape */
    var orientation: Int
        get() = sp.getInt("orientation", 0).coerceIn(0, 2)
        set(v) = sp.edit().putInt("orientation", v.coerceIn(0, 2)).apply()

    var externalVideoPlayer: Boolean
        get() = sp.getBoolean("external_video_player", false)
        set(v) = sp.edit().putBoolean("external_video_player", v).apply()

    var systemSharing: Boolean
        get() = sp.getBoolean("system_sharing", true)
        set(v) = sp.edit().putBoolean("system_sharing", v).apply()

    var clearDataOnExit: Boolean
        get() = sp.getBoolean("clear_data_on_exit", false)
        set(v) = sp.edit().putBoolean("clear_data_on_exit", v).apply()

    var clearExitHistory: Boolean
        get() = sp.getBoolean("clear_exit_history", true)
        set(v) = sp.edit().putBoolean("clear_exit_history", v).apply()

    var clearExitCache: Boolean
        get() = sp.getBoolean("clear_exit_cache", true)
        set(v) = sp.edit().putBoolean("clear_exit_cache", v).apply()

    var clearExitCookies: Boolean
        get() = sp.getBoolean("clear_exit_cookies", true)
        set(v) = sp.edit().putBoolean("clear_exit_cookies", v).apply()

    var clearExitStorage: Boolean
        get() = sp.getBoolean("clear_exit_storage", true)
        set(v) = sp.edit().putBoolean("clear_exit_storage", v).apply()

    var clearExitTabs: Boolean
        get() = sp.getBoolean("clear_exit_tabs", true)
        set(v) = sp.edit().putBoolean("clear_exit_tabs", v).apply()

    var fontZoom: Int
        get() = sp.getInt("font_zoom", 100).coerceIn(50, 200)
        set(v) = sp.edit().putInt("font_zoom", v.coerceIn(50, 200)).apply()

    var appLanguage: String
        get() = sp.getString("app_language", "system") ?: "system"
        set(v) = sp.edit().putString("app_language", v).apply()

    // ------------------------------------------------------------------ appearance-adjacent advanced

    var forceZoom: Boolean
        get() = sp.getBoolean("force_zoom", false)
        set(v) = sp.edit().putBoolean("force_zoom", v).apply()

    var snifferAutoShow: Boolean
        get() = sp.getBoolean("sniffer_auto_show", false)
        set(v) = sp.edit().putBoolean("sniffer_auto_show", v).apply()

    var disablePredictiveBack: Boolean
        get() = sp.getBoolean("disable_predictive_back", false)
        set(v) = sp.edit().putBoolean("disable_predictive_back", v).apply()

    var disableCustomTabs: Boolean
        get() = sp.getBoolean("disable_custom_tabs", false)
        set(v) = sp.edit().putBoolean("disable_custom_tabs", v).apply()

    var blockImages: Boolean
        get() = sp.getBoolean("block_images", false)
        set(v) = sp.edit().putBoolean("block_images", v).apply()

    var longPressContextMenu: Boolean
        get() = sp.getBoolean("long_press_context_menu", true)
        set(v) = sp.edit().putBoolean("long_press_context_menu", v).apply()

    // ------------------------------------------------------------------ search

    var searchEngineId: String
        get() = sp.getString("search_engine_id", "ddg") ?: "ddg"
        set(v) = sp.edit().putString("search_engine_id", v).apply()

    /** Search suggestions are OFF by default (no keystroke leaves the device). */
    var searchSuggestions: Boolean
        get() = sp.getBoolean("search_suggestions", false)
        set(v) = sp.edit().putBoolean("search_suggestions", v).apply()

    /** Strip utm_* / fbclid / gclid / si / igshid / ref_src tracking params before loading. */
    var stripTrackingParams: Boolean
        get() = sp.getBoolean("strip_tracking_params", true)
        set(v) = sp.edit().putBoolean("strip_tracking_params", v).apply()

    fun customEngines(): MutableList<SearchEngine> {
        val out = mutableListOf<SearchEngine>()
        runCatching {
            val arr = JSONArray(sp.getString("custom_engines", "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                val title = o.optString("title")
                val template = o.optString("template")
                val shortcut = o.optString("shortcut")
                if (id.isNotEmpty() && title.isNotEmpty() && template.contains("%s")) {
                    out.add(SearchEngine(id, title, template, shortcut, false))
                }
            }
        }
        return out
    }

    fun engineOrder(): List<String> {
        val allIds = (DEFAULT_ENGINES.map { it.id } + customEngines().map { it.id }).toSet()
        val out = mutableListOf<String>()
        runCatching {
            val arr = JSONArray(sp.getString("engine_order", "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val id = arr.optString(i)
                if (id.isNotEmpty() && id in allIds && !out.contains(id)) out.add(id)
            }
        }
        DEFAULT_ENGINES.forEach { if (!out.contains(it.id)) out.add(it.id) }
        customEngines().forEach { if (!out.contains(it.id)) out.add(it.id) }
        return out
    }

    fun saveEngineOrder(order: List<String>) {
        val arr = JSONArray()
        order.forEach { arr.put(it) }
        sp.edit().putString("engine_order", arr.toString()).apply()
    }

    fun moveEngine(id: String, delta: Int) {
        val order = engineOrder().toMutableList()
        val idx = order.indexOf(id)
        val target = idx + delta
        if (idx < 0 || target !in order.indices) return
        val tmp = order[target]
        order[target] = order[idx]
        order[idx] = tmp
        saveEngineOrder(order)
    }

    fun allEngines(): List<SearchEngine> {
        val byId = (DEFAULT_ENGINES + customEngines()).associateBy { it.id }
        return engineOrder().mapNotNull { byId[it] }
    }

    fun engine(id: String): SearchEngine =
        allEngines().firstOrNull { it.id == id } ?: DEFAULT_ENGINES[0]

    fun engineForShortcut(shortcut: String): SearchEngine? =
        allEngines().firstOrNull { it.shortcut.isNotEmpty() && it.shortcut.equals(shortcut, ignoreCase = true) }

    fun saveCustomEngine(engine: SearchEngine) {
        val list = customEngines()
        val idx = list.indexOfFirst { it.id == engine.id }
        val clean = engine.copy(builtIn = false)
        if (idx >= 0) list[idx] = clean else list.add(clean)
        persistEngines(list)
        if (!engineOrder().contains(engine.id)) saveEngineOrder(engineOrder() + engine.id)
    }

    fun deleteCustomEngine(id: String) {
        persistEngines(customEngines().filter { it.id != id })
        saveEngineOrder(engineOrder().filter { it != id })
        if (searchEngineId == id) searchEngineId = "ddg"
    }

    private fun persistEngines(list: List<SearchEngine>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("title", it.title)
                    .put("template", it.template)
                    .put("shortcut", it.shortcut)
            )
        }
        sp.edit().putString("custom_engines", arr.toString()).apply()
    }

    // ------------------------------------------------------------------ security (LOCKED ON invariants)

    /** Third-party cookies: always blocked. No setter exists. */
    val blockThirdPartyCookies: Boolean get() = true

    /** Built-in on-device ad/tracker blocker: always active. */
    val blockAdsAndTrackers: Boolean get() = true

    /** Downloads are always confined to the app's private external-files sandbox. */
    val safeDownloadSandbox: Boolean get() = true

    /** http:// navigations are always upgraded to https:// (whitelisted local dev aside). */
    val httpsFirst: Boolean get() = true

    /** Certificate errors always cancel loading. */
    val blockSslErrors: Boolean get() = true

    /** "Ignore SSL certificate warnings" is permanently locked OFF. */
    val ignoreSslWarnings: Boolean get() = false

    /** Built-in download manager cannot be disabled or pointed outside the sandbox. */
    val builtInDownloadManager: Boolean get() = true

    /** Local-network / SSRF shield is always on. */
    val ssrfShield: Boolean get() = true

    /** Zero telemetry: nothing can turn analytics or remote logging on. */
    val zeroTelemetry: Boolean get() = true

    // ------------------------------------------------------------------ local dev whitelist & SSRF opt-in

    fun devWhitelist(): MutableSet<String> =
        sp.getStringSet("dev_whitelist", emptySet()).orEmpty().toMutableSet()

    /** Validates & adds an explicit opt-in entry such as "localhost:8080" or "127.0.0.1:3000". */
    fun addDevWhitelist(raw: String): Boolean {
        val entry = Security.normalizeDevWhitelistEntry(raw) ?: return false
        val set = devWhitelist()
        set.add(entry)
        sp.edit().putStringSet("dev_whitelist", set).apply()
        return true
    }

    fun removeDevWhitelist(entry: String) {
        val set = devWhitelist()
        set.remove(entry.trim().lowercase())
        Security.normalizeDevWhitelistEntry(entry)?.let { set.remove(it) }
        sp.edit().putStringSet("dev_whitelist", set).apply()
    }

    // ------------------------------------------------------------------ custom ad/tracker filter rules

    fun customFilters(): MutableList<String> {
        val raw = sp.getString("custom_filters", "") ?: ""
        return raw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
    }

    fun saveCustomFilters(lines: List<String>) {
        val cleaned = lines.map { it.trim() }.filter { it.isNotEmpty() && it.length < 400 }.distinct().take(2000)
        sp.edit().putString("custom_filters", cleaned.joinToString("\n")).apply()
    }

    // ------------------------------------------------------------------ per-site permissions

    private fun sitePermMap(): JSONObject {
        val raw = sp.getString("site_permissions", "{}") ?: "{}"
        return runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
    }

    fun sitePerm(host: String, key: String): Int {
        if (host.isBlank()) return SitePerm.STATE_DEFAULT
        val o = sitePermMap().optJSONObject(host.lowercase()) ?: return SitePerm.STATE_DEFAULT
        return o.optInt(key, SitePerm.STATE_DEFAULT).coerceIn(0, 2)
    }

    fun setSitePerm(host: String, key: String, state: Int) {
        if (host.isBlank()) return
        val map = sitePermMap()
        val h = host.lowercase()
        val o = map.optJSONObject(h) ?: JSONObject()
        if (state == SitePerm.STATE_DEFAULT) o.remove(key) else o.put(key, state.coerceIn(0, 2))
        if (o.length() == 0) map.remove(h) else map.put(h, o)
        sp.edit().putString("site_permissions", map.toString()).apply()
    }

    fun sitePermsFor(host: String): Map<String, Int> {
        val out = mutableMapOf<String, Int>()
        if (host.isBlank()) return out
        val o = sitePermMap().optJSONObject(host.lowercase()) ?: return out
        SitePerm.ALL.forEach { key -> out[key] = o.optInt(key, SitePerm.STATE_DEFAULT) }
        return out
    }

    fun revokeSitePermissions(host: String) {
        val map = sitePermMap()
        map.remove(host.lowercase())
        sp.edit().putString("site_permissions", map.toString()).apply()
    }

    fun allSitePermissions(): JSONObject = sitePermMap()

    fun restoreSitePermissions(obj: JSONObject?) {
        if (obj == null) return
        sp.edit().putString("site_permissions", obj.toString()).apply()
    }

    /** Global default policy for sensitive permissions: 0 = Ask, 1 = Block (deny-by-default). */
    var globalPermissionPolicy: Int
        get() = sp.getInt("global_permission_policy", 1).coerceIn(0, 1)
        set(v) = sp.edit().putInt("global_permission_policy", v.coerceIn(0, 1)).apply()

    /**
     * Resolves a permission for [host] into ALLOW / BLOCK / ASK.
     * Sensitive permissions (camera, mic, location, clipboard, pop-ups, notifications) are
     * deny-by-default: an explicit per-site choice wins, otherwise the global Ask/Block policy
     * applies. Permissions that would break normal browsing (JavaScript, autoplay, desktop UA,
     * cookies) are on unless explicitly blocked for that site.
     */
    fun sitePermDecision(host: String, key: String): Int {
        val state = sitePerm(host, key)
        if (state == SitePerm.STATE_ALLOW || state == SitePerm.STATE_BLOCK) return state
        return if (key in SitePerm.SENSITIVE) {
            if (globalPermissionPolicy == 1) SitePerm.STATE_BLOCK else SitePerm.STATE_ASK
        } else SitePerm.STATE_ALLOW
    }

    /** True when [key] is explicitly blocked for [host] (used for content settings). */
    fun sitePermBlocked(host: String, key: String): Boolean = sitePerm(host, key) == SitePerm.STATE_BLOCK

    /** True when [key] is explicitly allowed for [host]. */
    fun sitePermAllowed(host: String, key: String): Boolean = sitePerm(host, key) == SitePerm.STATE_ALLOW

    /**
     * Explicit opt-in Local Dev Whitelist check. Only loopback hosts (localhost / 127.0.0.1) with
     * an explicit host:port entry added by the user are eligible — public HTTP and every other
     * private/LAN address stays blocked by the SSRF shield and HTTPS-first.
     */
    fun isDevAllowed(url: String): Boolean = Security.isDevAllowedParts(devWhitelist(), url)

    // ------------------------------------------------------------------ anti-fingerprint & DoH

    var webrtcProtect: Boolean
        get() = sp.getBoolean("af_webrtc", true)
        set(v) = sp.edit().putBoolean("af_webrtc", v).apply()

    var canvasResist: Boolean
        get() = sp.getBoolean("af_canvas", true)
        set(v) = sp.edit().putBoolean("af_canvas", v).apply()

    var webglResist: Boolean
        get() = sp.getBoolean("af_webgl", true)
        set(v) = sp.edit().putBoolean("af_webgl", v).apply()

    var audioResist: Boolean
        get() = sp.getBoolean("af_audio", true)
        set(v) = sp.edit().putBoolean("af_audio", v).apply()

    var strictReferrer: Boolean
        get() = sp.getBoolean("af_referrer", true)
        set(v) = sp.edit().putBoolean("af_referrer", v).apply()

    /** 0 = System, 1 = Quad9, 2 = Cloudflare, 3 = NextDNS, 4 = Custom URL. */
    var dohProvider: Int
        get() = sp.getInt("doh_provider", 0).coerceIn(0, 4)
        set(v) = sp.edit().putInt("doh_provider", v.coerceIn(0, 4)).apply()

    var dohCustomUrl: String
        get() = sp.getString("doh_custom_url", "") ?: ""
        set(v) = sp.edit().putString("doh_custom_url", v.trim()).apply()

    fun dohUrl(): String {
        val idx = dohProvider
        return if (idx == DohProvider.CUSTOM) dohCustomUrl else DohProvider.URLS.getOrElse(idx) { "" }
    }

    // ------------------------------------------------------------------ biometric locks

    var biometricLockIncognito: Boolean
        get() = sp.getBoolean("bio_lock_incognito", true)
        set(v) = sp.edit().putBoolean("bio_lock_incognito", v).apply()

    var biometricLockPasswords: Boolean
        get() = sp.getBoolean("bio_lock_passwords", true)
        set(v) = sp.edit().putBoolean("bio_lock_passwords", v).apply()

    var biometricLockExport: Boolean
        get() = sp.getBoolean("bio_lock_export", true)
        set(v) = sp.edit().putBoolean("bio_lock_export", v).apply()

    // ------------------------------------------------------------------ menu customization

    fun menuOrder(): MutableList<String> {
        val defaults = MenuCatalog.DEFAULT_ORDER
        val raw = sp.getString("menu_order", null) ?: return defaults.toMutableList()
        val out = mutableListOf<String>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val id = arr.optString(i)
                if (id.isNotEmpty() && MenuCatalog.exists(id) && !out.contains(id)) out.add(id)
            }
        }
        for (d in defaults) if (!out.contains(d)) out.add(d)
        return out
    }

    fun saveMenuOrder(order: List<String>) {
        val arr = JSONArray()
        order.forEach { arr.put(it) }
        sp.edit().putString("menu_order", arr.toString()).apply()
    }

    fun menuDisabled(): MutableSet<String> =
        sp.getStringSet("menu_disabled", emptySet()).orEmpty().toMutableSet()

    fun setMenuEnabled(id: String, enabled: Boolean) {
        val set = menuDisabled()
        if (enabled) set.remove(id) else set.add(id)
        sp.edit().putStringSet("menu_disabled", set).apply()
    }

    fun isMenuEnabled(id: String): Boolean = !menuDisabled().contains(id)

    // ------------------------------------------------------------------ shortcuts / favorites

    fun shortcuts(): MutableList<Shortcut> {
        val raw = sp.getString("shortcuts", null) ?: return DEFAULT_SHORTCUTS.toMutableList()
        val out = mutableListOf<Shortcut>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val label = o.optString("label")
                val url = o.optString("url")
                val icon = o.optString("icon")
                if (label.isNotEmpty() && url.isNotEmpty()) out.add(Shortcut(label, url, icon.ifEmpty { label.take(1).uppercase() }))
            }
        }
        return out
    }

    fun saveShortcuts(list: List<Shortcut>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("label", it.label).put("url", it.url).put("icon", it.icon))
        }
        sp.edit().putString("shortcuts", arr.toString()).apply()
    }

    // ------------------------------------------------------------------ bookmarks

    fun bookmarks(): MutableList<Bookmark> {
        val out = mutableListOf<Bookmark>()
        runCatching {
            val arr = JSONArray(sp.getString("bookmarks", "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val url = o.optString("url")
                if (url.isNotEmpty()) out.add(Bookmark(o.optString("title", url), url, o.optLong("time", 0L)))
            }
        }
        return out
    }

    fun replaceBookmarks(list: List<Bookmark>) {
        val arr = JSONArray()
        list.take(1000).forEach { arr.put(JSONObject().put("title", it.title).put("url", it.url).put("time", it.time)) }
        sp.edit().putString("bookmarks", arr.toString()).apply()
    }

    /** Returns true when a new bookmark was added, false when it already existed. */
    fun addBookmark(bookmark: Bookmark): Boolean {
        val list = bookmarks()
        if (list.any { it.url == bookmark.url }) return false
        list.add(0, bookmark)
        replaceBookmarks(list.take(500))
        return true
    }

    fun removeBookmark(url: String) {
        replaceBookmarks(bookmarks().filter { it.url != url })
    }

    fun isBookmarked(url: String): Boolean = bookmarks().any { it.url == url }

    // ------------------------------------------------------------------ history

    fun history(): MutableList<HistoryEntry> {
        val out = mutableListOf<HistoryEntry>()
        runCatching {
            val arr = JSONArray(sp.getString("history", "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val url = o.optString("url")
                if (url.isNotEmpty()) out.add(HistoryEntry(o.optString("title", url), url, o.optLong("time", 0L)))
            }
        }
        return out
    }

    private fun persistHistory(list: List<HistoryEntry>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("title", it.title).put("url", it.url).put("time", it.time)) }
        sp.edit().putString("history", arr.toString()).apply()
    }

    fun addHistory(entry: HistoryEntry) {
        val list = history()
        list.removeAll { it.url == entry.url }
        list.add(0, entry)
        persistHistory(list.take(250))
    }

    fun removeHistory(url: String) {
        persistHistory(history().filter { it.url != url })
    }

    fun clearHistory() {
        sp.edit().remove("history").apply()
    }

    // ------------------------------------------------------------------ saved pages / offline reader

    fun savedPages(): MutableList<SavedPage> {
        val out = mutableListOf<SavedPage>()
        runCatching {
            val arr = JSONArray(sp.getString("saved_pages", "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.isNotEmpty()) {
                    out.add(
                        SavedPage(
                            id,
                            o.optString("title", "Saved page"),
                            o.optString("url", ""),
                            o.optLong("savedAt", 0L),
                            o.optBoolean("starred", false)
                        )
                    )
                }
            }
        }
        return out
    }

    private fun persistSavedPages(list: List<SavedPage>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("title", it.title)
                    .put("url", it.url)
                    .put("savedAt", it.savedAt)
                    .put("starred", it.starred)
            )
        }
        sp.edit().putString("saved_pages", arr.toString()).apply()
    }

    fun addSavedPage(page: SavedPage) {
        val list = savedPages()
        list.add(0, page)
        persistSavedPages(list.take(100))
    }

    fun updateSavedPage(page: SavedPage) {
        val list = savedPages()
        val idx = list.indexOfFirst { it.id == page.id }
        if (idx >= 0) {
            list[idx] = page
            persistSavedPages(list)
        }
    }

    fun deleteSavedPage(id: String) {
        persistSavedPages(savedPages().filter { it.id != id })
    }

    // ------------------------------------------------------------------ tabs session

    fun savedTabs(): List<SavedTab> {
        val out = mutableListOf<SavedTab>()
        runCatching {
            val arr = JSONArray(sp.getString("saved_tabs", "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val url = o.optString("url")
                if (url.isNotEmpty()) out.add(
                    SavedTab(url, o.optString("title", url), o.optBoolean("pinned", false), o.optString("group", ""))
                )
            }
        }
        return out
    }

    fun saveSavedTabs(list: List<SavedTab>) {
        val arr = JSONArray()
        list.take(30).forEach {
            arr.put(
                JSONObject()
                    .put("url", it.url)
                    .put("title", it.title)
                    .put("pinned", it.pinned)
                    .put("group", it.group)
            )
        }
        sp.edit().putString("saved_tabs", arr.toString()).apply()
    }

    // ------------------------------------------------------------------ user scripts

    fun scripts(): MutableList<UserScript> {
        val out = mutableListOf<UserScript>()
        runCatching {
            val arr = JSONArray(sp.getString("user_scripts", "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.isNotEmpty()) {
                    out.add(
                        UserScript(
                            id,
                            o.optString("name", "Script"),
                            o.optString("code", ""),
                            o.optBoolean("enabled", true),
                            o.optString("domain", "")
                        )
                    )
                }
            }
        }
        return out
    }

    fun saveScripts(list: List<UserScript>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("name", it.name)
                    .put("code", it.code)
                    .put("enabled", it.enabled)
                    .put("domain", it.domain)
            )
        }
        sp.edit().putString("user_scripts", arr.toString()).apply()
    }

    // ------------------------------------------------------------------ per-site configuration (legacy desktop/images/js)

    private fun siteMap(): JSONObject {
        val raw = sp.getString("site_configs", "{}") ?: "{}"
        return runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
    }

    fun siteConfig(host: String): SiteConfig? {
        val o = siteMap().optJSONObject(host.lowercase()) ?: return null
        return SiteConfig(
            host.lowercase(),
            o.optBoolean("desktop", false),
            o.optBoolean("blockImages", false),
            o.optBoolean("disableJs", false)
        )
    }

    fun saveSiteConfig(config: SiteConfig) {
        val map = siteMap()
        val host = config.host.lowercase()
        if (!config.desktop && !config.blockImages && !config.disableJs) {
            map.remove(host)
        } else {
            map.put(
                host,
                JSONObject()
                    .put("desktop", config.desktop)
                    .put("blockImages", config.blockImages)
                    .put("disableJs", config.disableJs)
            )
        }
        sp.edit().putString("site_configs", map.toString()).apply()
    }

    // ------------------------------------------------------------------ downloads

    fun downloads(): MutableList<DownloadRecord> {
        val out = mutableListOf<DownloadRecord>()
        runCatching {
            val arr = JSONArray(sp.getString("downloads", "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optLong("id", -1L)
                val name = o.optString("name")
                if (id >= 0 && name.isNotEmpty()) {
                    out.add(
                        DownloadRecord(
                            id, name, o.optString("url"), o.optLong("time", 0L), o.optString("mime", ""),
                            o.optString("sha256", ""), o.optLong("size", 0L)
                        )
                    )
                }
            }
        }
        return out
    }

    fun saveDownloads(list: List<DownloadRecord>) {
        val arr = JSONArray()
        list.take(80).forEach {
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("name", it.name)
                    .put("url", it.url)
                    .put("time", it.time)
                    .put("mime", it.mime)
                    .put("sha256", it.sha256)
                    .put("size", it.size)
            )
        }
        sp.edit().putString("downloads", arr.toString()).apply()
    }

    fun addDownload(record: DownloadRecord) {
        val list = downloads()
        list.add(0, record)
        saveDownloads(list)
    }

    fun updateDownload(record: DownloadRecord) {
        val list = downloads()
        val idx = list.indexOfFirst { it.id == record.id }
        if (idx >= 0) {
            list[idx] = record
            saveDownloads(list)
        }
    }

    fun removeDownload(id: Long) {
        saveDownloads(downloads().filter { it.id != id })
    }

    // ------------------------------------------------------------------ AI (BYOM) — key encrypted in Keystore vault

    var aiEnabled: Boolean
        get() = sp.getBoolean("ai_enabled", false)
        set(v) = sp.edit().putBoolean("ai_enabled", v).apply()

    var aiEndpoint: String
        get() = sp.getString("ai_endpoint", "https://api.openai.com/v1") ?: "https://api.openai.com/v1"
        set(v) = sp.edit().putString("ai_endpoint", v.trim()).apply()

    var aiModel: String
        get() = sp.getString("ai_model", "gpt-4o-mini") ?: "gpt-4o-mini"
        set(v) = sp.edit().putString("ai_model", v.trim()).apply()

    var aiApiKey: String
        get() = Vault.getSecret(appContext, "ai_api_key")
        set(v) = Vault.putSecret(appContext, "ai_api_key", v.trim())

    // ------------------------------------------------------------------ UA / dev tools

    /** 0 Android Mobile, 1 Windows Chrome, 2 Linux Firefox, 3 Minimal, 4 Custom. */
    var uaPreset: Int
        get() = sp.getInt("ua_preset", 0).coerceIn(0, 4)
        set(v) = sp.edit().putInt("ua_preset", v.coerceIn(0, 4)).apply()

    var uaCustom: String
        get() = sp.getString("ua_custom", "") ?: ""
        set(v) = sp.edit().putString("ua_custom", v.trim()).apply()

    var webDebugging: Boolean
        get() = sp.getBoolean("web_debugging", false)
        set(v) = sp.edit().putBoolean("web_debugging", v).apply()

    // ------------------------------------------------------------------ backup helpers

    /** Keys that must never leave the device via backup (secrets / vault internals). */
    val SECRET_KEY_PREFIXES = listOf("vault", "ai_api_key", "secret")

    /** Snapshot of every non-secret preference for the Full Profile Backup JSON. */
    fun exportablePrefs(): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        sp.all.forEach { (k, v) ->
            if (SECRET_KEY_PREFIXES.none { k.startsWith(it) } && isRestorablePrefKey(k)) out[k] = v
        }
        return out
    }

    @Suppress("UNCHECKED_CAST")
    fun restorePrefs(map: Map<String, Any?>) {
        val edit = sp.edit()
        map.forEach { (k, v) ->
            if (SECRET_KEY_PREFIXES.none { k.startsWith(it) } && isRestorablePrefKey(k)) {
                when (v) {
                    is Boolean -> edit.putBoolean(k, v)
                    is Int -> edit.putInt(k, v)
                    is Long -> edit.putLong(k, v)
                    is Float -> edit.putFloat(k, v)
                    is String -> edit.putString(k, v)
                    is Collection<*> -> edit.putStringSet(k, v.mapNotNull { it?.toString() }.toSet())
                }
            }
        }
        edit.apply()
    }

    fun resetAllSettings() {
        sp.edit().clear().apply()
        Vault.clear(appContext)
    }

    // ------------------------------------------------------------------ tracker statistics

    var totalTrackers: Long
        get() = sp.getLong("total_trackers", 0L)
        set(v) = sp.edit().putLong("total_trackers", v).apply()
}
