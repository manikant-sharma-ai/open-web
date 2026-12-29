package com.manikantlab.openweb.ui

import android.content.Context
import android.graphics.PorterDuff
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.InputType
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
import com.manikantlab.openweb.addToHomeScreen
import com.manikantlab.openweb.data.Prefs
import com.manikantlab.openweb.data.SearchEngine
import com.manikantlab.openweb.data.Security
import com.manikantlab.openweb.data.SiteConfig
import com.manikantlab.openweb.editShortcutDialog as editShortcutAction
import com.manikantlab.openweb.openTranslate
import com.manikantlab.openweb.printCurrentPage
import com.manikantlab.openweb.readerMode
import com.manikantlab.openweb.reportCurrentPage
import com.manikantlab.openweb.saveCurrentPage
import com.manikantlab.openweb.setUserAgentMode
import com.manikantlab.openweb.shareCurrentPage
import com.manikantlab.openweb.toggleReadAloud
import com.manikantlab.openweb.viewSource

/**
 * Feature sheets: search-engine manager, per-site controls, user agent, text size, translation
 * and the bridge to every library / settings / page-tool surface.
 */
object FeatureSheets {

    private data class HubAction(val title: String, val sub: String, val icon: Int, val action: () -> Unit)

    // ------------------------------------------------------------------ page tool bridge

    fun printPage(activity: MainActivity) = activity.printCurrentPage()
    fun saveCurrentPage(activity: MainActivity) = activity.saveCurrentPage()
    fun viewSource(activity: MainActivity) = activity.viewSource()
    fun readerMode(activity: MainActivity) = activity.readerMode()
    fun readAloud(activity: MainActivity) = activity.toggleReadAloud()
    fun sharePage(activity: MainActivity) = activity.shareCurrentPage()
    fun addCurrentToHome(activity: MainActivity) = activity.addToHomeScreen()
    fun reportAbuse(activity: MainActivity) = activity.reportCurrentPage()
    fun editShortcutDialog(activity: MainActivity, index: Int) = activity.editShortcutAction(index)

    // ------------------------------------------------------------------ library bridge

    fun showTabs(activity: MainActivity) = LibrarySheets.showTabs(activity)
    fun showBookmarks(activity: MainActivity) = LibrarySheets.showBookmarks(activity)
    fun showHistory(activity: MainActivity) = LibrarySheets.showHistory(activity)
    fun showDownloads(activity: MainActivity) = LibrarySheets.showDownloads(activity)
    fun showSavedPages(activity: MainActivity) = LibrarySheets.showSavedPages(activity)
    fun showNetworkLog(activity: MainActivity) = LibrarySheets.showNetworkLog(activity)
    fun showSniffer(activity: MainActivity) = LibrarySheets.showSniffer(activity)
    fun showShortcutManager(activity: MainActivity) = LibrarySheets.showShortcutManager(activity)
    fun showScripts(activity: MainActivity) = LibrarySheets.showScripts(activity)

    // ------------------------------------------------------------------ search engines

    fun showSearchEngines(activity: MainActivity) {
        val ctx = activity
        val p = PaletteManager.current(ctx)
        val prefs = Prefs.get(ctx)
        var ref: BottomSheetDialog? = null
        val dialog = Sheets.show(
            activity,
            "Search engines",
            actionLabel = "Add custom",
            action = {
                ref?.dismiss()
                Handler(Looper.getMainLooper()).postDelayed({ editEngineDialog(activity, null) }, 160L)
            }
        ) { content, d ->
            ref = d
            val note = Controls.infoCard(
                ctx,
                "Private by default",
                "DuckDuckGo is the default. Type a shortcut (like d, b, s or g) followed by a space and a query to search with that engine. Custom engines must use an HTTPS endpoint with %s where the query goes.",
                R.drawable.ic_shield
            )
            Controls.addRow(ctx, content, note, 4)

            val engines = prefs.allEngines()
            engines.forEachIndexed { index, engine ->
                val selected = prefs.searchEngineId == engine.id
                val trailing = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                if (!engine.builtIn) {
                    trailing.addView(Controls.miniButton(ctx, R.drawable.ic_edit, "Edit ${engine.title}") {
                        d.dismiss()
                        Handler(Looper.getMainLooper()).postDelayed({ editEngineDialog(activity, engine) }, 160L)
                    }, LinearLayout.LayoutParams(Ui.dp(ctx, 36), Ui.dp(ctx, 36)))
                }
                if (selected) {
                    trailing.addView(
                        Ui.image(ctx, R.drawable.ic_check, p.accent, 18),
                        LinearLayout.LayoutParams(Ui.dp(ctx, 26), Ui.dp(ctx, 26)).apply { marginStart = Ui.dp(ctx, 4) }
                    )
                }
                var sub = "Shortcut \"${engine.shortcut}\" · ${Ui.prettyUrl(engine.template.replace("%s", "…"))}"
                if (!engine.builtIn) sub += " · custom"
                val row = Sheets.row(
                    ctx,
                    engine.title,
                    sub,
                    R.drawable.ic_globe,
                    if (trailing.childCount > 0) trailing else null
                ) {
                    prefs.searchEngineId = engine.id
                    Sheets.toast(ctx, "${engine.title} is now your search engine")
                    d.dismiss()
                    Handler(Looper.getMainLooper()).postDelayed({ showSearchEngines(activity) }, 140L)
                }
                if (!engine.builtIn) {
                    row.isLongClickable = true
                    row.setOnLongClickListener {
                        d.dismiss()
                        Handler(Looper.getMainLooper()).postDelayed({
                            Sheets.confirmDialog(
                                activity,
                                "Delete custom engine?",
                                "\"${engine.title}\" will be removed. If it was selected, search falls back to DuckDuckGo.",
                                positiveLabel = "Delete",
                                danger = true
                            ) {
                                prefs.deleteCustomEngine(engine.id)
                                Sheets.toast(ctx, "Custom engine deleted")
                                showSearchEngines(activity)
                            }
                        }, 160L)
                        true
                    }
                }
                Controls.addRow(ctx, content, row, if (index == 0) 12 else 0)
                if (index < engines.lastIndex) content.addView(Sheets.divider(ctx))
            }

            val addBtn = Sheets.pill(ctx, "Add custom search engine") {
                d.dismiss()
                Handler(Looper.getMainLooper()).postDelayed({ editEngineDialog(activity, null) }, 160L)
            }
            Controls.addRow(ctx, content, addBtn, 16)
        }
        activity.menuDialog = null
    }

    fun editEngineDialog(activity: MainActivity, existing: SearchEngine?) {
        val prefs = Prefs.get(activity)
        Sheets.formDialog(
            activity,
            if (existing == null) "Add search engine" else "Edit search engine",
            "Enter an HTTPS search URL. Use %s exactly once where the search terms should be inserted (most engines accept it in the query string, e.g. https://example.com/search?q=%s).",
            listOf(
                Sheets.FieldSpec("Name", existing?.title.orEmpty(), "e.g. My Search"),
                Sheets.FieldSpec(
                    "Search URL template",
                    existing?.template.orEmpty(),
                    "https://example.com/search?q=%s",
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
                ),
                Sheets.FieldSpec(
                    "Shortcut (max 16 chars)",
                    existing?.shortcut.orEmpty(),
                    "e.g. ms",
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                )
            ),
            positiveLabel = if (existing == null) "Add engine" else "Save changes"
        ) { values ->
            val title = values[0].trim()
            val template = values[1].trim()
            val shortcut = values[2].trim()
            if (title.isEmpty()) return@formDialog "Name is required"
            if (title.length > 40) return@formDialog "Keep the name under 40 characters"
            if (!template.startsWith("https://", true)) return@formDialog "Only HTTPS search URLs are allowed"
            if (template.split("%s").size - 1 != 1) return@formDialog "Template must contain %s exactly once for the search terms"
            val probe = template.replace("%s", "test")
            val host = runCatching { Uri.parse(probe).host }.getOrNull()
            if (host.isNullOrBlank()) return@formDialog "Enter a valid HTTPS URL"
            if (shortcut.isEmpty()) return@formDialog "Shortcut is required"
            if (shortcut.length > 16) return@formDialog "Shortcut must be 16 characters or fewer"
            if (shortcut.any { it.isWhitespace() }) return@formDialog "Shortcut cannot contain spaces"
            val clash = prefs.allEngines().firstOrNull {
                it.shortcut.equals(shortcut, ignoreCase = true) && it.id != existing?.id
            }
            if (clash != null) return@formDialog "Shortcut \"${clash.shortcut}\" is already used by ${clash.title}"
            val engine = SearchEngine(
                id = existing?.id ?: Prefs.makeId("se"),
                title = title,
                template = template,
                shortcut = shortcut,
                builtIn = false
            )
            prefs.saveCustomEngine(engine)
            Sheets.toast(activity, if (existing == null) "Custom engine added" else "Search engine updated")
            Handler(Looper.getMainLooper()).postDelayed({ showSearchEngines(activity) }, 220L)
            null
        }
    }

    // ------------------------------------------------------------------ user agent

    fun showUserAgent(activity: MainActivity) {
        val ctx = activity
        val tab = activity.activeTab
        if (tab == null || tab.home) {
            Sheets.toast(ctx, "Open a page before switching user agent")
            return
        }
        val host = tab.host()
        Sheets.simpleListDialog(
            activity,
            "User agent",
            listOf(
                "Mobile (Android)" to "Default privacy-preserving mobile identity",
                "Desktop site" to "Request desktop layouts for ${host.ifBlank { "this site" }}",
                "iPhone" to "Safari mobile user agent"
            ),
            selectedIndex = tab.uaMode.coerceIn(0, 2)
        ) { idx ->
            activity.setUserAgentMode(idx)
        }
    }

    // ------------------------------------------------------------------ text size

    fun showTextSizeDialog(activity: MainActivity) {
        val ctx = activity
        val p = PaletteManager.current(ctx)
        val prefs = Prefs.get(ctx)
        Sheets.show(activity, "Text size") { content, _ ->
            val note = Controls.infoCard(
                ctx,
                "Page text zoom",
                "Scales text on every open page without changing layout width. Pinch-to-zoom stays independent. Current value: ${prefs.fontZoom}%.",
                R.drawable.ic_text_size
            )
            Controls.addRow(ctx, content, note, 4)

            val previewCard = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 14), Ui.dp(ctx, 16), Ui.dp(ctx, 14))
                background = Ui.round(ctx, 18f, p.surface, p.line, 1f)
            }
            val previewTitle = Ui.text(ctx, "The quick brown fox", 16f * prefs.fontZoom / 100f, p.text, "bold")
            val previewBody = Ui.text(
                ctx,
                "Open Web keeps every page readable. Adjust text size to suit your eyes, then return to any page — the change applies immediately.",
                13f * prefs.fontZoom / 100f,
                p.text2,
                "regular"
            )
            previewBody.setLineSpacing(Ui.dp(ctx, 3).toFloat(), 1f)
            previewCard.addView(previewTitle)
            previewCard.addView(previewBody, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(ctx, 8) })
            Controls.addRow(ctx, content, previewCard, 14)

            val sliderHolder = FrameLayout(ctx)
            sliderHolder.addView(
                Controls.sliderRow(ctx, "Text zoom", 50, 200, 5, prefs.fontZoom, { "$it%" }) { value ->
                    prefs.fontZoom = value
                    activity.applySettingsToAllTabs(reload = false)
                    previewTitle.textSize = 16f * value / 100f
                    previewBody.textSize = 13f * value / 100f
                },
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT)
            )
            Controls.addRow(ctx, content, sliderHolder, 6)

            val reset = Sheets.pill(ctx, "Reset to 100%", primary = false) {
                prefs.fontZoom = 100
                activity.applySettingsToAllTabs(reload = false)
                previewTitle.textSize = 16f
                previewBody.textSize = 13f
                Sheets.toast(ctx, "Text size reset to 100%")
            }
            Controls.addRow(ctx, content, reset, 14)
        }
    }

    fun showTextSettings(activity: MainActivity) = showTextSizeDialog(activity)

    // ------------------------------------------------------------------ translation

    private val TRANSLATE_LANGS = listOf(
        "English" to "en",
        "हिन्दी (Hindi)" to "hi",
        "বাংলা (Bengali)" to "bn",
        "Español" to "es",
        "Français" to "fr",
        "Deutsch" to "de",
        "Português" to "pt",
        "Italiano" to "it",
        "Русский" to "ru",
        "العربية" to "ar",
        "日本語" to "ja",
        "한국어" to "ko",
        "中文 (简体)" to "zh-CN",
        "Türkçe" to "tr",
        "Indonesia" to "id"
    )

    fun translatePage(activity: MainActivity) {
        val ctx = activity
        val tab = activity.activeTab
        if (tab == null || tab.home || !tab.url.startsWith("https://", true)) {
            Sheets.toast(ctx, "Open a web page to translate")
            return
        }
        var ref: BottomSheetDialog? = null
        val dialog = Sheets.show(activity, "Translate page") { content, d ->
            ref = d
            val note = Controls.infoCard(
                ctx,
                "Choose a language",
                "The current page URL is opened in a Google Translate tab. Nothing is uploaded by Open Web itself; the translation request goes directly from your device over HTTPS.",
                R.drawable.ic_translate
            )
            Controls.addRow(ctx, content, note, 4)
            TRANSLATE_LANGS.forEachIndexed { index, (label, code) ->
                val row = Sheets.row(ctx, label, code, R.drawable.ic_globe) {
                    d.dismiss()
                    Handler(Looper.getMainLooper()).postDelayed({ activity.openTranslate(code) }, 160L)
                }
                Controls.addRow(ctx, content, row, if (index == 0) 12 else 0)
                if (index < TRANSLATE_LANGS.lastIndex) content.addView(Sheets.divider(ctx))
            }
        }
        activity.menuDialog = null
    }

    fun showTranslate(activity: MainActivity) = translatePage(activity)

    // ------------------------------------------------------------------ per-site configuration

    fun showSiteConfig(activity: MainActivity) {
        val ctx = activity
        val tab = activity.activeTab
        if (tab == null || tab.home || tab.url.isBlank()) {
            Sheets.toast(ctx, "Open a web page to configure its site settings")
            return
        }
        val host = tab.host()
        if (host.isBlank() || host == Security.LOCAL_HOST) {
            Sheets.toast(ctx, "This local page has no site-specific settings")
            return
        }
        val prefs = Prefs.get(ctx)
        val existing = prefs.siteConfig(host) ?: SiteConfig(host)
        var desktop = existing.desktop
        var blockImages = existing.blockImages
        var disableJs = existing.disableJs

        fun apply() {
            prefs.saveSiteConfig(SiteConfig(host, desktop, blockImages, disableJs))
            val target = activity.activeTab ?: return
            if (target.host() == host) {
                target.uaMode = if (desktop) 1 else 0
                activity.applyTabSettings(target)
                target.webView.reload()
            }
        }

        Sheets.show(activity, "Site configuration") { content, d ->
            val note = Controls.infoCard(
                ctx,
                host,
                "Overrides below apply only to this host. HTTPS-first, the tracker blocker, third-party cookie blocking and SSL error blocking are global protections and can never be disabled per site.",
                R.drawable.ic_settings
            )
            Controls.addRow(ctx, content, note, 4)

            val rows = listOf(
                Controls.toggleRow(
                    ctx, "Desktop site",
                    "Request desktop layout and user agent for $host",
                    desktop
                ) {
                    desktop = it
                    apply()
                },
                Controls.toggleRow(
                    ctx, "Block images",
                    "Stop images on this site from loading",
                    blockImages
                ) {
                    blockImages = it
                    apply()
                },
                Controls.toggleRow(
                    ctx, "Disable JavaScript",
                    "Stronger isolation, but some sites will stop working",
                    disableJs
                ) {
                    disableJs = it
                    apply()
                }
            )
            rows.forEachIndexed { i, row ->
                Controls.addRow(ctx, content, row, if (i == 0) 12 else 0)
                if (i < rows.lastIndex) content.addView(Sheets.divider(ctx))
            }

            val clear = Sheets.pill(ctx, "Reset settings for $host", primary = false) {
                desktop = false
                blockImages = false
                disableJs = false
                apply()
                d.dismiss()
                Sheets.toast(ctx, "Site settings cleared for $host")
            }
            Controls.addRow(ctx, content, clear, 18)
        }
    }

    // ------------------------------------------------------------------ settings / hub bridge

    fun showSettings(activity: MainActivity) = SettingsSheets.showSettings(activity)

    fun showSavePageHub(activity: MainActivity) {
        val ctx = activity
        val p = PaletteManager.current(ctx)
        Sheets.show(activity, "Save page") { content, d ->
            val note = Controls.infoCard(
                ctx,
                "Offline reading",
                "Saved pages are stored only on this device with scripts and inline handlers stripped. Use the menu on any open page to save it instantly.",
                R.drawable.ic_save
            )
            Controls.addRow(ctx, content, note, 4)
            val actions = listOf(
                HubAction("Save current page", "Capture the open page for offline reading", R.drawable.ic_save) { activity.saveCurrentPage() },
                HubAction("Reader mode", "Extract a clean text-only version", R.drawable.ic_reader) { activity.readerMode() },
                HubAction("Saved pages", "Open and manage offline pages", R.drawable.ic_tabs) { LibrarySheets.showSavedPages(activity) },
                HubAction("View source", "Inspect the page HTML locally", R.drawable.ic_source) { activity.viewSource() }
            )
            actions.forEachIndexed { index, entry ->
                val row = Sheets.row(ctx, entry.title, entry.sub, entry.icon) {
                    d.dismiss()
                    Handler(Looper.getMainLooper()).postDelayed({ entry.action() }, 160L)
                }
                Controls.addRow(ctx, content, row, if (index == 0) 12 else 0)
                if (index < actions.lastIndex) content.addView(Sheets.divider(ctx))
            }
        }
    }

    // ------------------------------------------------------------------ small helper

    internal fun iconAction(ctx: Context, iconRes: Int, description: String, onClick: () -> Unit): ImageButton {
        val p = PaletteManager.current(ctx)
        val b = ImageButton(ctx)
        b.setImageResource(iconRes)
        b.setColorFilter(p.text2, PorterDuff.Mode.SRC_IN)
        b.scaleType = ImageView.ScaleType.FIT_CENTER
        b.background = Ui.selectableBg(ctx, true)
        val pad = Ui.dp(ctx, 8)
        b.setPadding(pad, pad, pad, pad)
        b.contentDescription = description
        b.setOnClickListener { onClick() }
        b.layoutParams = LinearLayout.LayoutParams(Ui.dp(ctx, 36), Ui.dp(ctx, 36))
        return b
    }
}
