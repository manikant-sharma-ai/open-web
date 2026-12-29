package com.manikantlab.openweb.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Single on-device preference + data store for Open Web.
 *
 * Security values in here are intentionally read-only: there is no setter that can weaken a core
 * protection. UI/theme/layout preferences are freely customizable and never influence security.
 */
class Prefs private constructor(context: Context) {

    val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("open_web_prefs", Context.MODE_PRIVATE)

    companion object {
        @Volatile
        private var instance: Prefs? = null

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

    /** 0 = Light, 1 = Dark, 2 = Pure AMOLED Black */
    var themeMode: Int
        get() = sp.getInt("theme_mode", 0).coerceIn(0, 2)
        set(v) = sp.edit().putInt("theme_mode", v.coerceIn(0, 2)).apply()

    var lastDarkMode: Int
        get() = if (sp.getInt("last_dark_mode", 1) == 2) 2 else 1
        set(v) = sp.edit().putInt("last_dark_mode", if (v == 2) 2 else 1).apply()

    /** Via-style one-handed mode: address pill sits just above the bottom toolbar. */
    var addressBarBottom: Boolean
        get() = sp.getBoolean("address_bar_bottom", true)
        set(v) = sp.edit().putBoolean("address_bar_bottom", v).apply()

    var logoVisible: Boolean
        get() = sp.getBoolean("logo_visible", true)
        set(v) = sp.edit().putBoolean("logo_visible", v).apply()

    var logoWidthDp: Int
        get() = sp.getInt("logo_width_dp", 92).coerceIn(48, 200)
        set(v) = sp.edit().putInt("logo_width_dp", v.coerceIn(48, 200)).apply()

    var logoHeightDp: Int
        get() = sp.getInt("logo_height_dp", 92).coerceIn(48, 200)
        set(v) = sp.edit().putInt("logo_height_dp", v.coerceIn(48, 200)).apply()

    var logoRadiusDp: Int
        get() = sp.getInt("logo_radius_dp", 26).coerceIn(0, 48)
        set(v) = sp.edit().putInt("logo_radius_dp", v.coerceIn(0, 48)).apply()

    var wallpaperDim: Int
        get() = sp.getInt("wallpaper_dim", 35).coerceIn(0, 80)
        set(v) = sp.edit().putInt("wallpaper_dim", v.coerceIn(0, 80)).apply()

    var wallpaperBlur: Int
        get() = sp.getInt("wallpaper_blur", 0).coerceIn(0, 25)
        set(v) = sp.edit().putInt("wallpaper_blur", v.coerceIn(0, 25)).apply()

    var tabViewGrid: Boolean
        get() = sp.getBoolean("tab_view_grid", true)
        set(v) = sp.edit().putBoolean("tab_view_grid", v).apply()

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

    var fontZoom: Int
        get() = sp.getInt("font_zoom", 100).coerceIn(50, 200)
        set(v) = sp.edit().putInt("font_zoom", v.coerceIn(50, 200)).apply()

    var restoreTabs: Boolean
        get() = sp.getBoolean("restore_tabs", true)
        set(v) = sp.edit().putBoolean("restore_tabs", v).apply()

    var undoCloseToast: Boolean
        get() = sp.getBoolean("undo_close_toast", true)
        set(v) = sp.edit().putBoolean("undo_close_toast", v).apply()

    var appLanguage: String
        get() = sp.getString("app_language", "system") ?: "system"
        set(v) = sp.edit().putString("app_language", v).apply()

    // ------------------------------------------------------------------ advanced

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

    // ------------------------------------------------------------------ security (LOCKED ON)

    /** Third-party cookies: always blocked. No setter exists. */
    val blockThirdPartyCookies: Boolean get() = true

    /** Built-in on-device ad/tracker blocker: always active. */
    val blockAdsAndTrackers: Boolean get() = true

    /** Downloads are always confined to the app's private external-files sandbox. */
    val safeDownloadSandbox: Boolean get() = true

    /** http:// navigations are always upgraded to https:// (and cleartext is blocked by the platform). */
    val httpsFirst: Boolean get() = true

    /** Certificate errors always cancel loading. */
    val blockSslErrors: Boolean get() = true

    /** "Ignore SSL certificate warnings" is permanently locked OFF. */
    val ignoreSslWarnings: Boolean get() = false

    /** Built-in download manager cannot be disabled or pointed outside the sandbox. */
    val builtInDownloadManager: Boolean get() = true

    // ------------------------------------------------------------------ search engines

    var searchEngineId: String
        get() = sp.getString("search_engine_id", "ddg") ?: "ddg"
        set(v) = sp.edit().putString("search_engine_id", v).apply()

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

    fun allEngines(): List<SearchEngine> = DEFAULT_ENGINES + customEngines()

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
    }

    fun deleteCustomEngine(id: String) {
        persistEngines(customEngines().filter { it.id != id })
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

    private fun persistBookmarks(list: List<Bookmark>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("title", it.title).put("url", it.url).put("time", it.time)) }
        sp.edit().putString("bookmarks", arr.toString()).apply()
    }

    /** Returns true when a new bookmark was added, false when it already existed. */
    fun addBookmark(bookmark: Bookmark): Boolean {
        val list = bookmarks()
        if (list.any { it.url == bookmark.url }) return false
        list.add(0, bookmark)
        persistBookmarks(list.take(500))
        return true
    }

    fun removeBookmark(url: String) {
        persistBookmarks(bookmarks().filter { it.url != url })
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
                if (url.isNotEmpty()) out.add(SavedTab(url, o.optString("title", url)))
            }
        }
        return out
    }

    fun saveSavedTabs(list: List<SavedTab>) {
        val arr = JSONArray()
        list.take(30).forEach { arr.put(JSONObject().put("url", it.url).put("title", it.title)) }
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
                    out.add(UserScript(id, o.optString("name", "Script"), o.optString("code", ""), o.optBoolean("enabled", true)))
                }
            }
        }
        return out
    }

    fun saveScripts(list: List<UserScript>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("id", it.id).put("name", it.name).put("code", it.code).put("enabled", it.enabled))
        }
        sp.edit().putString("user_scripts", arr.toString()).apply()
    }

    // ------------------------------------------------------------------ per-site configuration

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
                    out.add(DownloadRecord(id, name, o.optString("url"), o.optLong("time", 0L), o.optString("mime", "")))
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
            )
        }
        sp.edit().putString("downloads", arr.toString()).apply()
    }

    fun addDownload(record: DownloadRecord) {
        val list = downloads()
        list.add(0, record)
        saveDownloads(list)
    }

    fun removeDownload(id: Long) {
        saveDownloads(downloads().filter { it.id != id })
    }

    // ------------------------------------------------------------------ tracker statistics

    var totalTrackers: Long
        get() = sp.getLong("total_trackers", 0L)
        set(v) = sp.edit().putLong("total_trackers", v).apply()
}
