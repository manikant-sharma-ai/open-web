package com.manikantlab.openweb.ui

import android.content.Context
import android.graphics.PorterDuff
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.manikantlab.openweb.MainActivity
import com.manikantlab.openweb.R
import com.manikantlab.openweb.addCurrentBookmark
import com.manikantlab.openweb.addToHomeScreen
import com.manikantlab.openweb.copyToClipboard
import com.manikantlab.openweb.openAskAi
import com.manikantlab.openweb.data.Credential
import com.manikantlab.openweb.data.Prefs
import com.manikantlab.openweb.data.SearchEngine
import com.manikantlab.openweb.data.Security
import com.manikantlab.openweb.data.SiteConfig
import com.manikantlab.openweb.data.SitePerm
import com.manikantlab.openweb.data.Vault
import com.manikantlab.openweb.data.VaultResult
import com.manikantlab.openweb.editShortcutDialog
import com.manikantlab.openweb.openTranslate
import com.manikantlab.openweb.printCurrentPage
import com.manikantlab.openweb.readerMode
import com.manikantlab.openweb.reportCurrentPage
import com.manikantlab.openweb.saveCurrentPage
import com.manikantlab.openweb.shareCurrentPage
import com.manikantlab.openweb.toggleReadAloud
import com.manikantlab.openweb.viewSource
import com.manikantlab.openweb.ui.widgets.ToggleSwitchView

/**
 * Feature sheets: search-engine manager, per-site permissions & configuration, text size,
 * translation, password vault and the bridge to every library / settings / page-tool surface.
 */
object FeatureSheets {

    // ------------------------------------------------------------------ page tool bridge

    fun printPage(activity: MainActivity) = activity.printCurrentPage()
    fun saveCurrentPage(activity: MainActivity) = activity.saveCurrentPage()
    fun viewSource(activity: MainActivity) = activity.viewSource()
    fun readerMode(activity: MainActivity) = activity.readerMode()
    fun readAloud(activity: MainActivity) = activity.toggleReadAloud()
    fun sharePage(activity: MainActivity) = activity.shareCurrentPage()
    fun addCurrentToHome(activity: MainActivity) = activity.addToHomeScreen()
    fun reportAbuse(activity: MainActivity) = activity.reportCurrentPage()
    fun editShortcutDialog(activity: MainActivity, index: Int) = activity.editShortcutDialog(index)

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
    fun showSettings(activity: MainActivity) = SettingsSheets.showSettings(activity)
    fun showAiTools(activity: MainActivity) = SettingsSheets.showAiDevTools(activity)

    private fun openAfter(dialog: BottomSheetDialog?, delay: Long = 150L, action: () -> Unit) {
        dialog?.dismiss()
        Handler(Looper.getMainLooper()).postDelayed(action, delay)
    }

    private fun reopen(activity: MainActivity, dialog: BottomSheetDialog, action: () -> Unit) {
        openAfter(dialog, 150L, action)
    }

    // ------------------------------------------------------------------ search engines

    fun showSearchEngines(activity: MainActivity) {
        val ctx = activity
        val p = PaletteManager.current(ctx)
        val prefs = Prefs.get(ctx)
        var ref: BottomSheetDialog? = null
        val dialog = Sheets.show(
            activity,
            "Search engines",
            actionLabel = "New engine",
            action = {
                ref?.dismiss()
                Handler(Looper.getMainLooper()).postDelayed({ editEngineDialog(activity, null) }, 150L)
            }
        ) { content, d ->
            ref = d
            val note = Ui.text(
                ctx,
                "Public defaults (DuckDuckGo default, Brave, Startpage, Google) plus your own HTTPS engines. Tap to make active · arrows reorder · custom engines can be edited or deleted.",
                12.5f, p.text2, "medium"
            )
            note.setLineSpacing(Ui.dp(ctx, 2).toFloat(), 1f)
            note.setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, 2), Ui.dp(ctx, 6), Ui.dp(ctx, 8))
            content.addView(note)

            val order = prefs.engineOrder()
            val engines = order.mapNotNull { id -> prefs.allEngines().firstOrNull { it.id == id } }
            engines.forEachIndexed { index, engine ->
                val active = engine.id == prefs.searchEngineId
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = Ui.dp(ctx, 60)
                    setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, 6), Ui.dp(ctx, 4), Ui.dp(ctx, 6))
                    isClickable = true
                    background = Ui.selectableBg(ctx, false)
                }
                val mark = Ui.image(ctx, if (active) R.drawable.ic_check else R.drawable.ic_globe, if (active) p.text else p.text2, 18)
                row.addView(mark, LinearLayout.LayoutParams(Ui.dp(ctx, 24), Ui.dp(ctx, 24)))
                val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
                val title = Ui.text(ctx, engine.title, 14.5f, p.text, "semibold")
                title.isSingleLine = true
                title.ellipsize = TextUtils.TruncateAt.END
                col.addView(title)
                val sub = Ui.text(
                    ctx,
                    (if (engine.builtIn) "Built-in" else "Custom") + " · shortcut “${engine.shortcut.ifBlank { "—" }}”" + (if (active) " · active" else ""),
                    11.5f, p.text2, "medium"
                )
                sub.isSingleLine = true
                sub.ellipsize = TextUtils.TruncateAt.END
                col.addView(sub)
                row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = Ui.dp(ctx, 8)
                })

                fun smallBtn(icon: Int, desc: String, enabled: Boolean, action: () -> Unit): ImageButton {
                    val b = ImageButton(ctx)
                    b.setImageResource(icon)
                    b.setColorFilter(if (enabled) p.text2 else p.hint, PorterDuff.Mode.SRC_IN)
                    b.scaleType = ImageView.ScaleType.FIT_CENTER
                    b.background = Ui.selectableBg(ctx, true)
                    val pad = Ui.dp(ctx, 7)
                    b.setPadding(pad, pad, pad, pad)
                    b.contentDescription = desc
                    b.isEnabled = enabled
                    b.alpha = if (enabled) 1f else 0.3f
                    b.setOnClickListener { action() }
                    return b
                }

                row.addView(smallBtn(R.drawable.ic_chevron_up, "Move up", index > 0) {
                    prefs.moveEngine(engine.id, -1)
                    reopen(activity, d) { showSearchEngines(activity) }
                }, LinearLayout.LayoutParams(Ui.dp(ctx, 30), Ui.dp(ctx, 30)))
                row.addView(smallBtn(R.drawable.ic_chevron_down, "Move down", index < engines.lastIndex) {
                    prefs.moveEngine(engine.id, 1)
                    reopen(activity, d) { showSearchEngines(activity) }
                }, LinearLayout.LayoutParams(Ui.dp(ctx, 30), Ui.dp(ctx, 30)))
                if (!engine.builtIn) {
                    row.addView(smallBtn(R.drawable.ic_edit, "Edit ${engine.title}", true) {
                        d.dismiss()
                        Handler(Looper.getMainLooper()).postDelayed({ editEngineDialog(activity, engine) }, 150L)
                    }, LinearLayout.LayoutParams(Ui.dp(ctx, 30), Ui.dp(ctx, 30)))
                    row.addView(smallBtn(R.drawable.ic_minus, "Delete ${engine.title}", true) {
                        Sheets.confirmDialog(
                            ctx, "Delete “${engine.title}”?",
                            "This removes the custom search engine. If it was active, DuckDuckGo becomes the default.",
                            positiveLabel = "Delete", danger = true
                        ) {
                            val wasActive = prefs.searchEngineId == engine.id
                            prefs.deleteCustomEngine(engine.id)
                            if (wasActive) prefs.searchEngineId = "ddg"
                            showSearchEngines(activity)
                        }
                    }, LinearLayout.LayoutParams(Ui.dp(ctx, 30), Ui.dp(ctx, 30)))
                }
                row.setOnClickListener {
                    prefs.searchEngineId = engine.id
                    Sheets.toast(ctx, "Search engine: ${engine.title}")
                    reopen(activity, d) { showSearchEngines(activity) }
                }
                content.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
                if (index < engines.lastIndex) content.addView(Sheets.divider(ctx))
            }

            val configRow = Sheets.row(
                ctx, "Search behaviour", "Suggestions: ${if (prefs.searchSuggestions) "on" else "off"} · tracking strip: ${if (prefs.stripTrackingParams) "on" else "off"}",
                R.drawable.ic_search, Sheets.chevron(ctx)
            ) {
                openAfter(d) { SettingsSheets.showSearch(activity) }
            }
            content.addView(configRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(ctx, 10)
            })
        }
        activity.menuDialog = dialog
        dialog.setOnDismissListener { if (activity.menuDialog === dialog) activity.menuDialog = null }
    }

    /** "New Search Engine" dialog: Title, HTTPS URL template with %s, shortcut (max 16 chars, no spaces). */
    fun editEngineDialog(activity: MainActivity, existing: SearchEngine?) {
        val ctx = activity
        val prefs = Prefs.get(ctx)
        Sheets.formDialog(
            ctx,
            if (existing == null) "New Search Engine" else "Edit Search Engine",
            "Enter a title, an HTTPS search URL template containing %s where the query goes, and a shortcut of up to 16 characters with no spaces (e.g. “ddg open web”).",
            listOf(
                Sheets.FieldSpec("Title", existing?.title.orEmpty(), "e.g. Wikipedia"),
                Sheets.FieldSpec(
                    "URL template (%s)", existing?.template.orEmpty(), "https://en.wikipedia.org/w/index.php?search=%s",
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
                ),
                Sheets.FieldSpec("Shortcut (max 16, no spaces)", existing?.shortcut.orEmpty(), "wiki")
            ),
            positiveLabel = if (existing == null) "Add engine" else "Save engine"
        ) { values ->
            val title = values[0].trim()
            val template = values[1].trim()
            val shortcut = values[2].trim().lowercase()
            if (title.isEmpty()) return@formDialog "Title is required"
            if (title.length > 32) return@formDialog "Keep the title under 32 characters"
            if (!template.startsWith("https://", true)) return@formDialog "URL template must use HTTPS"
            if (!template.contains("%s")) return@formDialog "URL template must contain %s for the query"
            if (template.any { it.isWhitespace() }) return@formDialog "URL template cannot contain spaces"
            if (shortcut.isNotEmpty()) {
                if (shortcut.length > 16) return@formDialog "Shortcut must be 16 characters or fewer"
                if (shortcut.any { it.isWhitespace() }) return@formDialog "Shortcut cannot contain spaces"
                if (!shortcut.all { it.isLetterOrDigit() || it == '_' || it == '-' || it == '.' }) return@formDialog "Shortcut may only use letters, digits, _ - ."
                val clash = prefs.allEngines().any { it.shortcut.equals(shortcut, true) && it.id != existing?.id }
                if (clash) return@formDialog "That shortcut is already used by another engine"
            }
            val engine = if (existing == null) {
                SearchEngine(Prefs.makeId("se"), title, template, shortcut, false)
            } else {
                existing.copy(title = title, template = template, shortcut = shortcut)
            }
            prefs.saveCustomEngine(engine)
            Sheets.toast(ctx, if (existing == null) "Added ${engine.title}" else "Saved ${engine.title}")
            Handler(Looper.getMainLooper()).postDelayed({ showSearchEngines(activity) }, 380L)
            null
        }
    }

    // ------------------------------------------------------------------ text size

    fun showTextSizeDialog(activity: MainActivity) {
        val ctx = activity
        val prefs = Prefs.get(ctx)
        val p = PaletteManager.current(ctx)
        var ref: BottomSheetDialog? = null
        val dialog = Sheets.show(activity, "Text size & font") { content, d ->
            ref = d
            Controls.addRow(ctx, content, Controls.sliderRow(ctx, "Page text zoom", 50, 200, 5, prefs.fontZoom, { "$it%" }) {
                prefs.fontZoom = it
                activity.applySettingsToAllTabs(false)
            }, 4)
            val chips = listOf(85, 100, 115, 130, 150)
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            chips.forEachIndexed { i, z ->
                val chip = Sheets.pill(ctx, "$z%", primary = prefs.fontZoom == z) {
                    prefs.fontZoom = z
                    activity.applySettingsToAllTabs(false)
                    reopen(activity, d) { showTextSizeDialog(activity) }
                }
                chip.textSize = 12.5f
                chip.setPadding(Ui.dp(ctx, 4), Ui.dp(ctx, 9), Ui.dp(ctx, 4), Ui.dp(ctx, 9))
                row.addView(chip, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i > 0) marginStart = Ui.dp(ctx, 6)
                })
            }
            Controls.addRow(ctx, content, row, 8)
            val label = Ui.text(ctx, "App font family", 13.5f, p.text, "semibold")
            Controls.addRow(ctx, content, label, 14)
            Controls.addRow(ctx, content, Controls.segmented(ctx, listOf("Jakarta", "Inter", "System", "Mono"), prefs.fontFamily) { idx ->
                prefs.fontFamily = idx
                activity.recreate()
            }, 8)
            val note = Ui.text(ctx, "Text zoom applies to every open tab immediately. Font family changes apply across the app after the screen refreshes.", 11.5f, p.hint, "medium")
            note.setLineSpacing(Ui.dp(ctx, 2).toFloat(), 1f)
            Controls.addRow(ctx, content, note, 10)
        }
        activity.menuDialog = dialog
        dialog.setOnDismissListener { if (activity.menuDialog === dialog) activity.menuDialog = null }
    }

    // ------------------------------------------------------------------ translation

    fun translatePage(activity: MainActivity) {
        val tab = activity.activeTab
        if (tab == null || tab.home) {
            Sheets.toast(activity, "Open a web page to translate")
            return
        }
        val langs = listOf(
            "English" to "en", "हिन्दी (Hindi)" to "hi", "Español" to "es", "Français" to "fr",
            "Deutsch" to "de", "Português" to "pt", "Русский" to "ru", "العربية" to "ar",
            "日本語" to "ja", "中文 (简体)" to "zh-CN"
        )
        Sheets.simpleListDialog(activity, "Translate page", langs.map { it.first to "Translate into ${it.first}" }, -1) { idx ->
            activity.openTranslate(langs[idx].second)
        }
    }

    // ------------------------------------------------------------------ per-site permissions

    fun showSitePermissions(activity: MainActivity, host: String) {
        val ctx = activity
        val p = PaletteManager.current(ctx)
        val prefs = Prefs.get(ctx)
        val cleanHost = host.lowercase().trim()
        var ref: BottomSheetDialog? = null
        val dialog = Sheets.show(
            activity,
            "Site permissions",
            actionLabel = "Revoke all",
            action = {
                prefs.revokeSitePermissions(cleanHost)
                activity.applySettingsToAllTabs(true)
                Sheets.toast(ctx, "All permissions revoked for $cleanHost")
                val current = ref
                if (current != null) reopen(activity, current) { showSitePermissions(activity, cleanHost) }
            }
        ) { content, d ->
            ref = d
            val global = if (prefs.globalPermissionPolicy == 1) "Block" else "Ask"
            val head = Controls.infoCard(
                ctx,
                if (cleanHost.isBlank()) "No site selected" else cleanHost,
                "Deny-by-default. Sensitive permissions (camera, microphone, location, clipboard, pop-ups, notifications) follow the global policy ($global) unless you set an explicit rule here. Other permissions are allowed unless blocked.",
                R.drawable.ic_shield
            )
            Controls.addRow(ctx, content, head, 4)

            SitePerm.ALL.forEach { key ->
                val state = prefs.sitePerm(cleanHost, key)
                val resolved = prefs.sitePermDecision(cleanHost, key)
                val valueText = when (state) {
                    SitePerm.STATE_ALLOW -> "Allow"
                    SitePerm.STATE_BLOCK -> "Block"
                    else -> "Default · ${SitePerm.stateLabel(resolved)}"
                }
                val trailing = Ui.text(ctx, valueText, 12f, if (state == SitePerm.STATE_DEFAULT) p.text2 else p.text, "semibold")
                content.addView(Sheets.row(ctx, SitePerm.label(key), SitePerm.subtitle(key), null, trailing) {
                    val options = listOf(
                        "Default" to "Follow the global policy${if (key in SitePerm.SENSITIVE) " (currently $global)" else " (allowed)"}",
                        "Allow" to "Always allow for $cleanHost",
                        "Block" to "Always block for $cleanHost"
                    )
                    Sheets.simpleListDialog(activity, SitePerm.label(key), options, state) { idx ->
                        prefs.setSitePerm(cleanHost, key, idx)
                        activity.applySettingsToAllTabs(true)
                        Sheets.toast(ctx, "${SitePerm.label(key)}: ${SitePerm.stateLabel(idx)} for $cleanHost")
                        showSitePermissions(activity, cleanHost)
                    }
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
                content.addView(Sheets.divider(ctx))
            }

            val revoke = Sheets.pill(ctx, "Revoke All Permissions for This Site", primary = false) {
                prefs.revokeSitePermissions(cleanHost)
                activity.applySettingsToAllTabs(true)
                Sheets.toast(ctx, "All permissions revoked for $cleanHost")
                d.dismiss()
            }
            Controls.addRow(ctx, content, revoke, 14)
            val note = Ui.text(ctx, "Changing a rule reloads the current page so WebView settings (JavaScript, cookies, desktop UA, autoplay) take effect.", 11.5f, p.hint, "medium")
            note.setLineSpacing(Ui.dp(ctx, 2).toFloat(), 1f)
            Controls.addRow(ctx, content, note, 10)
        }
        activity.menuDialog = dialog
        dialog.setOnDismissListener { if (activity.menuDialog === dialog) activity.menuDialog = null }
    }

    // ------------------------------------------------------------------ site configuration (menu 28)

    fun showSiteConfig(activity: MainActivity) {
        val ctx = activity
        val tab = activity.activeTab
        val p = PaletteManager.current(ctx)
        val prefs = Prefs.get(ctx)
        if (tab == null || tab.home) {
            Sheets.toast(ctx, "Open a web page to configure it")
            return
        }
        val host = tab.host()
        if (host.isEmpty()) {
            Sheets.toast(ctx, "This page has no site host")
            return
        }
        var ref: BottomSheetDialog? = null
        val dialog = Sheets.show(activity, host) { content, d ->
            ref = d
            val cfg = prefs.siteConfig(host) ?: SiteConfig(host)
            val head = Ui.monoText(ctx, tab.url, 11.5f, p.text2)
            head.setLineSpacing(Ui.dp(ctx, 2).toFloat(), 1f)
            head.setPadding(Ui.dp(ctx, 10), Ui.dp(ctx, 8), Ui.dp(ctx, 10), Ui.dp(ctx, 8))
            head.background = Glass.drawable(ctx, 14f, p, level = 1)
            Controls.addRow(ctx, content, head, 4)

            val rows = mutableListOf<View>()
            rows.add(Sheets.row(ctx, "Site permissions", "Camera, mic, location, clipboard, pop-ups, JS, autoplay, notifications, desktop, cookies", R.drawable.ic_shield, Sheets.chevron(ctx)) {
                openAfter(d) { showSitePermissions(activity, host) }
            })
            rows.add(Controls.toggleRow(ctx, "Desktop site", "Request desktop layout & user agent for $host", cfg.desktop || prefs.sitePermDecision(host, SitePerm.DESKTOP) == SitePerm.STATE_ALLOW) { on ->
                prefs.saveSiteConfig(cfg.copy(desktop = on))
                prefs.setSitePerm(host, SitePerm.DESKTOP, if (on) SitePerm.STATE_ALLOW else SitePerm.STATE_BLOCK)
                tab.uaMode = if (on) 1 else 0
                activity.applyTabSettings(tab)
                activity.reloadActive()
            })
            rows.add(Controls.toggleRow(ctx, "Block images", "Save data by hiding images on $host", cfg.blockImages) { on ->
                prefs.saveSiteConfig(cfg.copy(blockImages = on))
                activity.applyTabSettings(tab)
                activity.reloadActive()
            })
            rows.add(Controls.toggleRow(ctx, "Disable JavaScript", "Blocks all page scripts on $host", prefs.sitePermDecision(host, SitePerm.JAVASCRIPT) == SitePerm.STATE_BLOCK) { on ->
                prefs.setSitePerm(host, SitePerm.JAVASCRIPT, if (on) SitePerm.STATE_BLOCK else SitePerm.STATE_ALLOW)
                activity.applyTabSettings(tab)
                activity.reloadActive()
            })
            rows.add(Controls.toggleRow(ctx, "Open AI tools", "Summarize or ask about this page with your own model", prefs.aiEnabled) { on ->
                prefs.aiEnabled = on
                if (on) openAfter(d) { activity.openAskAi() } else Sheets.toast(ctx, "Ask AI disabled")
            })
            Controls.addRow(ctx, content, Sheets.row(ctx, "Ask AI about this page", "Summarize, extract code / links, translate or ask a custom question", R.drawable.ic_globe, Sheets.chevron(ctx)) {
                openAfter(d) { activity.openAskAi() }
            }, 10)
            rows.forEachIndexed { i, row ->
                Controls.addRow(ctx, content, row, if (i == 0) 10 else 0)
                if (i < rows.lastIndex) content.addView(Sheets.divider(ctx))
            }
            Controls.addRow(ctx, content, Sheets.row(ctx, "Open site permissions in Settings", "Edit every remembered allow / block rule", R.drawable.ic_settings, Sheets.chevron(ctx)) {
                openAfter(d) { SettingsSheets.showSecurity(activity) }
            }, 12)
        }
        activity.menuDialog = dialog
        dialog.setOnDismissListener { if (activity.menuDialog === dialog) activity.menuDialog = null }
    }

    // ------------------------------------------------------------------ biometric password vault

    fun showVault(activity: MainActivity) {
        if (Prefs.get(activity).biometricLockPasswords) {
            Vault.requireAuth(
                activity,
                "Unlock password vault",
                "Confirm it's you to view saved credentials",
                onDenied = { result -> Sheets.toast(activity, Vault.authMessage(result)) }
            ) {
                showVaultSheet(activity)
            }
        } else {
            showVaultSheet(activity)
        }
    }

    private fun showVaultSheet(activity: MainActivity) {
        val ctx = activity
        val p = PaletteManager.current(ctx)
        var ref: BottomSheetDialog? = null
        val dialog = Sheets.show(
            activity,
            "Password vault",
            actionLabel = "Add",
            action = {
                ref?.dismiss()
                Handler(Looper.getMainLooper()).postDelayed({ editCredentialDialog(activity, null) }, 150L)
            }
        ) { content, d ->
            ref = d
            val info = Controls.infoCard(
                ctx,
                "Keystore-encrypted vault",
                "Credentials are encrypted with an AES-256-GCM key held by the Android Keystore. No plaintext is written to prefs or disk, and the vault is never included in profile backups.",
                R.drawable.ic_lock_filled
            )
            Controls.addRow(ctx, content, info, 4)

            val loaded = Vault.loadCredentialsChecked(ctx)
            if (loaded is VaultResult.Failure) {
                val message = Vault.failureMessage(loaded.reason)
                Sheets.toast(ctx, message)
                content.addView(
                    Sheets.emptyState(ctx, R.drawable.ic_lock, "Vault unavailable", message),
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                )
                return@show
            }
            val list = (loaded as? VaultResult.Success)?.value.orEmpty()
            if (list.isEmpty()) {
                content.addView(
                    Sheets.emptyState(ctx, R.drawable.ic_lock, "No saved credentials", "Store logins locally for the sites you use. Nothing is synced or uploaded."),
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                )
                return@show
            }
            list.forEachIndexed { index, cred ->
                val dots = "•".repeat(cred.password.length.coerceAtMost(12))
                content.addView(Sheets.row(ctx, cred.site.ifBlank { "Untitled login" }, "${cred.username} · $dots", R.drawable.ic_lock, Sheets.chevron(ctx)) {
                    openAfter(d) { editCredentialDialog(activity, cred) }
                })
                if (index < list.lastIndex) content.addView(Sheets.divider(ctx))
            }
            val note = Ui.text(ctx, "Tap a credential to view, copy, edit or delete it.", 11.5f, p.hint, "medium")
            Controls.addRow(ctx, content, note, 10)
        }
        activity.menuDialog = dialog
        dialog.setOnDismissListener { if (activity.menuDialog === dialog) activity.menuDialog = null }
    }

    private fun editCredentialDialog(activity: MainActivity, existing: Credential?) {
        val ctx = activity
        val p = PaletteManager.current(ctx)
        val prefs = Prefs.get(ctx)
        var ref: BottomSheetDialog? = null
        val dialog = Sheets.show(activity, existing?.site ?: "New credential") { content, d ->
            ref = d
            val (siteCol, siteEdit) = Sheets.field(ctx, "Site", existing?.site.orEmpty(), "example.com")
            Controls.addRow(ctx, content, siteCol, 4)
            val (userCol, userEdit) = Sheets.field(ctx, "Username / email", existing?.username.orEmpty(), "you@example.com")
            Controls.addRow(ctx, content, userCol, 10)
            val (passCol, passEdit) = Sheets.field(
                ctx, "Password", existing?.password.orEmpty(), "••••••••",
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            )
            Controls.addRow(ctx, content, passCol, 10)
            val (noteCol, noteEdit) = Sheets.field(ctx, "Note (optional)", existing?.note.orEmpty(), "Recovery hints, etc.")
            Controls.addRow(ctx, content, noteCol, 10)

            val save = Sheets.pill(ctx, "Save to vault") {
                val site = siteEdit.text.toString().trim()
                val username = userEdit.text.toString().trim()
                val password = passEdit.text.toString()
                if (site.isEmpty() || username.isEmpty() || password.isEmpty()) {
                    Sheets.toast(ctx, "Site, username and password are required")
                    return@pill
                }
                val loaded = Vault.loadCredentialsChecked(ctx)
                if (loaded is VaultResult.Failure) {
                    Sheets.toast(ctx, Vault.failureMessage(loaded.reason))
                    return@pill
                }
                val list = (loaded as? VaultResult.Success)?.value.orEmpty().toMutableList()
                val updated = Credential(
                    id = existing?.id ?: Prefs.makeId("cred"),
                    site = site.take(120),
                    username = username.take(160),
                    password = password,
                    note = noteEdit.text.toString().trim().take(400),
                    updatedAt = System.currentTimeMillis()
                )
                val idx = list.indexOfFirst { it.id == updated.id }
                if (idx >= 0) list[idx] = updated else list.add(updated)
                val saved = Vault.saveCredentialsChecked(ctx, list)
                if (saved is VaultResult.Failure) {
                    Sheets.toast(ctx, Vault.failureMessage(saved.reason))
                    return@pill
                }
                Ui.hideKeyboard(passEdit)
                Sheets.toast(ctx, "Credential encrypted in the vault")
                d.dismiss()
                Handler(Looper.getMainLooper()).postDelayed({ showVaultSheet(activity) }, 160L)
            }
            Controls.addRow(ctx, content, save, 16)
            if (existing != null) {
                if (prefs.biometricLockPasswords) {
                    val reveal = Sheets.pill(ctx, "Reveal password", primary = false) {
                        Vault.requireAuth(
                            activity,
                            "Reveal password",
                            "Confirm it's you to show ${existing.site}",
                            onDenied = { result -> Sheets.toast(activity, Vault.authMessage(result)) }
                        ) {
                            passEdit.setText(existing.password)
                            Sheets.toast(ctx, "Password revealed")
                        }
                    }
                    Controls.addRow(ctx, content, reveal, 8)
                }
                val copy = Sheets.pill(ctx, "Copy username", primary = false) {
                    activity.copyToClipboard(existing.username)
                    Sheets.toast(ctx, "Username copied")
                }
                Controls.addRow(ctx, content, copy, 8)
                val del = Sheets.pill(ctx, "Delete credential", primary = false) {
                    val loaded = Vault.loadCredentialsChecked(ctx)
                    if (loaded is VaultResult.Failure) {
                        Sheets.toast(ctx, Vault.failureMessage(loaded.reason))
                        return@pill
                    }
                    val list = (loaded as? VaultResult.Success)?.value.orEmpty().filter { it.id != existing.id }
                    val saved = Vault.saveCredentialsChecked(ctx, list)
                    if (saved is VaultResult.Failure) {
                        Sheets.toast(ctx, Vault.failureMessage(saved.reason))
                        return@pill
                    }
                    Sheets.toast(ctx, "Credential deleted")
                    d.dismiss()
                    Handler(Looper.getMainLooper()).postDelayed({ showVaultSheet(activity) }, 160L)
                }
                del.setTextColor(p.danger)
                Controls.addRow(ctx, content, del, 8)
            }
        }
        activity.menuDialog = dialog
        dialog.setOnDismissListener { if (activity.menuDialog === dialog) activity.menuDialog = null }
    }
}
