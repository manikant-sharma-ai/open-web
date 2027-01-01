package com.manikantlab.openweb.ui

import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.manikantlab.openweb.MainActivity
import com.manikantlab.openweb.R
import com.manikantlab.openweb.confirmClearData
import com.manikantlab.openweb.confirmResetAllSettings
import com.manikantlab.openweb.data.DohProvider
import com.manikantlab.openweb.data.Downloads
import com.manikantlab.openweb.data.Prefs
import com.manikantlab.openweb.data.Security
import com.manikantlab.openweb.requestQrScan
import com.manikantlab.openweb.openAskAi
import com.manikantlab.openweb.data.SitePerm
import com.manikantlab.openweb.data.UaPreset
import com.manikantlab.openweb.data.Vault
import com.manikantlab.openweb.pickWallpaper
import com.manikantlab.openweb.pickCustomLogo
import com.manikantlab.openweb.requestBookmarkExport
import com.manikantlab.openweb.requestBookmarkImport
import com.manikantlab.openweb.requestProfileExport
import com.manikantlab.openweb.requestProfileImport
import com.manikantlab.openweb.resetWallpaper
import com.manikantlab.openweb.setDefaultBrowser
import com.manikantlab.openweb.formatStorageBreakdown
import com.manikantlab.openweb.cleanCacheNow
import com.manikantlab.openweb.ui.widgets.DarkModeSwitchView
import com.manikantlab.openweb.ui.widgets.StrokeCheckboxView

/**
 * Settings hub organised into the seven modules:
 *  A Appearance & Homepage · B Tabs, Gestures & Reading · C Search · D Security & Virtual Access
 *  E Downloads · F AI & Developer Tools · G Backup & System.
 *
 * Security invariants render as locked switches backed by read-only Prefs and can never be disabled.
 */
object SettingsSheets {

    private val LANGUAGES = listOf(
        "System default" to "system",
        "English" to "en",
        "हिन्दी (Hindi)" to "hi",
        "বাংলা (Bengali)" to "bn",
        "Español" to "es",
        "Français" to "fr",
        "Deutsch" to "de",
        "Português" to "pt",
        "Русский" to "ru",
        "العربية" to "ar",
        "日本語" to "ja",
        "中文 (简体)" to "zh-CN"
    )

    private fun openAfter(dialog: BottomSheetDialog?, delay: Long = 150L, action: () -> Unit) {
        dialog?.dismiss()
        Handler(Looper.getMainLooper()).postDelayed(action, delay)
    }

    private fun reopen(activity: MainActivity, dialog: BottomSheetDialog, action: () -> Unit) {
        openAfter(dialog, 150L, action)
    }

    private fun choose(
        activity: MainActivity,
        current: BottomSheetDialog?,
        title: String,
        options: List<Pair<String, String?>>,
        selected: Int,
        onPick: (Int) -> Unit
    ) {
        current?.dismiss()
        Handler(Looper.getMainLooper()).postDelayed({
            Sheets.simpleListDialog(activity, title, options, selected, onPick)
        }, 150L)
    }

    /** Glass group card that actually hosts rows separated by hairlines. */
    private fun group(ctx: android.content.Context, content: LinearLayout, rows: List<View>, top: Int = 8) {
        val p = PaletteManager.current(ctx)
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(ctx, 4), Ui.dp(ctx, 2), Ui.dp(ctx, 4), Ui.dp(ctx, 2))
            background = Glass.drawable(ctx, 20f, p, level = 1)
        }
        rows.forEachIndexed { i, row ->
            card.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            if (i < rows.lastIndex) card.addView(Sheets.divider(ctx))
        }
        content.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(ctx, top)
        })
    }

    private fun section(ctx: android.content.Context, content: LinearLayout, label: String) {
        content.addView(Sheets.section(ctx, label, top = 16))
    }

    private fun valueRow(ctx: android.content.Context, title: String, value: String, sub: String? = null, icon: Int? = null, onClick: () -> Unit): LinearLayout {
        val p = PaletteManager.current(ctx)
        val trailing = Ui.text(ctx, value, 12f, p.text2, "semibold")
        trailing.gravity = Gravity.CENTER_VERTICAL
        return Sheets.row(ctx, title, sub, icon, trailing, onClick = onClick)
    }

    private fun actionRow(ctx: android.content.Context, title: String, sub: String?, icon: Int, danger: Boolean = false, onClick: () -> Unit): LinearLayout {
        val trailing = if (danger) null else Sheets.chevron(ctx)
        return Sheets.row(ctx, title, sub, icon, trailing, danger = danger, onClick = onClick)
    }

    // ------------------------------------------------------------------ hub

    fun showSettings(activity: MainActivity) {
        val ctx = activity
        val prefs = Prefs.get(ctx)
        var ref: BottomSheetDialog? = null
        val dialog = Sheets.show(activity, "Settings") { content, d ->
            ref = d
            val top = Controls.infoCard(
                ctx,
                "Open Web · control centre",
                "Seven modules cover appearance, tabs, search, security, downloads, AI & developer tools and backups. Security invariants stay locked on.",
                R.drawable.ic_openweb_logo
            )
            Controls.addRow(ctx, content, top, 4)

            section(ctx, content, "Modules")
            val rows = listOf(
                actionRow(ctx, "A · Appearance", "Theme, Liquid Glass, Homepage Studio, wallpaper, favorites, menu, font, zoom", R.drawable.ic_sun) {
                    openAfter(d) { showAppearance(activity) }
                },
                actionRow(ctx, "B · Tabs, Gestures & Reading", "Tab grid/list/cards, pin & groups, freeze, restore, reader, Read Aloud", R.drawable.ic_tabs) {
                    openAfter(d) { showTabsReading(activity) }
                },
                actionRow(ctx, "C · Search", "Engine: ${prefs.engine(prefs.searchEngineId).title} · suggestions, tracking-parameter stripper, custom engines", R.drawable.ic_globe) {
                    openAfter(d) { showSearch(activity) }
                },
                actionRow(ctx, "D · Security & Virtual Access", "Locked protections, sandbox, per-site permissions, dev whitelist, anti-fingerprint, vault", R.drawable.ic_shield) {
                    openAfter(d) { showSecurity(activity) }
                },
                actionRow(ctx, "E · Downloads", "${prefs.downloads().size} sandboxed file${if (prefs.downloads().size == 1) "" else "s"} · pause/resume · SHA-256 · SAF export", R.drawable.ic_download) {
                    openAfter(d) { showDownloadsModule(activity) }
                },
                actionRow(ctx, "F · AI & Developer Tools", "Bring-your-own-model Ask AI, UA presets, scripts, sniffer, debug", R.drawable.ic_code) {
                    openAfter(d) { showAiDevTools(activity) }
                },
                actionRow(ctx, "G · Backup & System", "Bookmarks & profile backup, orientation, language, storage, reset", R.drawable.ic_settings) {
                    openAfter(d) { showBackupSystem(activity) }
                }
            )
            group(ctx, content, rows)

            section(ctx, content, "Library & about")
            group(ctx, content, listOf(
                actionRow(ctx, "Search engines", "DuckDuckGo default · Brave · Startpage · Google · custom", R.drawable.ic_search) {
                    openAfter(d) { FeatureSheets.showSearchEngines(activity) }
                },
                actionRow(ctx, "Downloads", "${prefs.downloads().size} files in the sandbox", R.drawable.ic_download) {
                    openAfter(d) { FeatureSheets.showDownloads(activity) }
                },
                actionRow(ctx, "Password vault", "Keystore-encrypted credentials · biometric unlock", R.drawable.ic_lock) {
                    openAfter(d) { FeatureSheets.showVault(activity) }
                },
                actionRow(ctx, "About Open Web", "Version, privacy promise, open-source credits", R.drawable.ic_openweb_logo) {
                    openAfter(d) { showAbout(activity) }
                }
            ))
        }
        activity.menuDialog = dialog
        dialog.setOnDismissListener { if (activity.menuDialog === dialog) activity.menuDialog = null }
    }

    // ------------------------------------------------------------------ Module A: Appearance

    fun showAppearance(activity: MainActivity) {
        val ctx = activity
        val prefs = Prefs.get(ctx)
        var ref: BottomSheetDialog? = null
        val dialog = Sheets.show(activity, "Appearance") { content, d ->
            ref = d

            // Sun/Moon switch (Uiverse: andrew-demchenk0/honest-stingray-90, MIT)
            val p = PaletteManager.current(ctx)
            val themeSwitch = DarkModeSwitchView(ctx)
            themeSwitch.setChecked(p.isDark, animate = false)
            themeSwitch.contentDescription = "Toggle dark and light theme"
            themeSwitch.setOnClickListener {
                val wantDark = themeSwitch.checked
                val target = if (wantDark) prefs.lastDarkMode else ThemeMode.LIGHT
                activity.setThemeMode(target)
            }
            val headerRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 10), Ui.dp(ctx, 12), Ui.dp(ctx, 10))
                background = Glass.drawable(ctx, 20f, p, level = 1)
            }
            val headCol = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            headCol.addView(Ui.text(ctx, "Black & White + Liquid Glass", 14.5f, p.text, "semibold"))
            headCol.addView(Ui.text(ctx, "Quick light / dark switch", 11.5f, p.text2, "medium"))
            headerRow.addView(headCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            headerRow.addView(themeSwitch, LinearLayout.LayoutParams(Ui.dp(ctx, 64), Ui.dp(ctx, 34)))
            Controls.addRow(ctx, content, headerRow, 4)

            section(ctx, content, "Theme")
            val modeNames = listOf("System", "Light", "Dark", "AMOLED")
            val modeRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(Ui.dp(ctx, 8), Ui.dp(ctx, 10), Ui.dp(ctx, 8), Ui.dp(ctx, 8))
            }
            modeRow.addView(Ui.text(ctx, "Theme mode", 14f, p.text, "semibold"))
            modeRow.addView(Ui.text(ctx, "Pure AMOLED uses a #000000 base. Current: ${modeNames[prefs.themeMode]}", 11.5f, p.text2, "medium"), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(ctx, 2); bottomMargin = Ui.dp(ctx, 8) })
            modeRow.addView(Controls.segmented(ctx, modeNames, prefs.themeMode) { idx ->
                activity.setThemeMode(idx)
            })
            group(ctx, content, listOf(modeRow))

            section(ctx, content, "Liquid Glass")
            group(ctx, content, listOf(
                Controls.sliderRow(ctx, "Blur intensity (recommended 16–24dp)", 0, 24, 1, prefs.blurIntensityDp, { "${it}dp" }) {
                    if (prefs.blurIntensityDp != it) {
                        prefs.blurIntensityDp = it
                        activity.applyChromeGlass()
                    }
                },
                Controls.sliderRow(ctx, "Glass opacity", 35, 100, 5, prefs.glassOpacity, { "$it%" }) {
                    if (prefs.glassOpacity != it) {
                        prefs.glassOpacity = it
                        activity.applyChromeGlass()
                    }
                },
                Controls.toggleRow(ctx, "Specular border", "Hairline edge highlight on glass surfaces", prefs.specularBorder) {
                    prefs.specularBorder = it
                    activity.applyChromeGlass()
                },
                Controls.toggleRow(ctx, "Pure Solid OLED / Reduce Transparency", "Turns off blur and uses solid / semi-opaque glass fallback", prefs.reduceTransparency) {
                    prefs.reduceTransparency = it
                    activity.applyChromeGlass()
                    Sheets.toast(ctx, if (it) "Reduce transparency on · solid surfaces" else "Liquid Glass restored")
                }
            ))

            section(ctx, content, "Homepage Studio")
            val logoModes = listOf("Default", "Custom", "Hidden")
            val logoRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(Ui.dp(ctx, 8), Ui.dp(ctx, 10), Ui.dp(ctx, 8), Ui.dp(ctx, 8))
            }
            logoRow.addView(Ui.text(ctx, "Logo", 14f, p.text, "semibold"))
            logoRow.addView(Ui.text(ctx, "Circular globe wordmark · pick a custom image or hide it", 11.5f, p.text2, "medium"), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(ctx, 2); bottomMargin = Ui.dp(ctx, 8) })
            logoRow.addView(Controls.segmented(ctx, logoModes, prefs.logoMode) { idx ->
                if (idx == 1) {
                    activity.pickCustomLogo()
                } else {
                    prefs.logoMode = idx
                    activity.homeView.refresh()
                }
            })
            val favRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(Ui.dp(ctx, 8), Ui.dp(ctx, 10), Ui.dp(ctx, 8), Ui.dp(ctx, 8))
            }
            favRow.addView(Ui.text(ctx, "Favorites grid columns", 14f, p.text, "semibold"))
            favRow.addView(Ui.text(ctx, "${prefs.favColumns} columns · up to 12 tiles", 11.5f, p.text2, "medium"))
            favRow.addView(Controls.sliderRow(ctx, "", 3, 6, 1, prefs.favColumns, { "$it" }) {
                if (prefs.favColumns != it) {
                    prefs.favColumns = it
                    activity.homeView.refresh()
                }
            })
            group(ctx, content, listOf(
                logoRow,
                actionRow(ctx, "Choose custom logo", "Pick an image from this device for the home logo", R.drawable.ic_image) {
                    activity.pickCustomLogo()
                },
                Controls.sliderRow(ctx, "Logo width", 48, 200, 4, prefs.logoWidthDp, { "${it}dp" }) {
                    prefs.logoWidthDp = it; activity.homeView.refresh()
                },
                Controls.sliderRow(ctx, "Logo height", 48, 200, 4, prefs.logoHeightDp, { "${it}dp" }) {
                    prefs.logoHeightDp = it; activity.homeView.refresh()
                },
                Controls.sliderRow(ctx, "Logo corner radius", 0, 100, 2, prefs.logoRadiusDp, { "${it}dp" }) {
                    prefs.logoRadiusDp = it; activity.homeView.refresh()
                },
                actionRow(ctx, "Choose wallpaper", "Stored only in app-private internal storage", R.drawable.ic_wallpaper) {
                    activity.pickWallpaper()
                },
                actionRow(ctx, "Reset wallpaper", "Return to the plain monochrome background", R.drawable.ic_close) {
                    activity.resetWallpaper()
                },
                Controls.sliderRow(ctx, "Wallpaper dim", 0, 80, 5, prefs.wallpaperDim, { "$it%" }) {
                    prefs.wallpaperDim = it; activity.homeView.refresh()
                },
                Controls.sliderRow(ctx, "Wallpaper blur", 0, 25, 1, prefs.wallpaperBlur, { "$it" }) {
                    prefs.wallpaperBlur = it; activity.homeView.refresh()
                },
                actionRow(ctx, "Manage favorites", "Add, edit, reorder or delete home tiles", R.drawable.ic_star) {
                    openAfter(d) { LibrarySheets.showShortcutManager(activity) }
                },
                favRow
            ))

            section(ctx, content, "Layout & typography")
            val toolbarRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(Ui.dp(ctx, 8), Ui.dp(ctx, 10), Ui.dp(ctx, 8), Ui.dp(ctx, 8))
            }
            toolbarRow.addView(Ui.text(ctx, "Toolbar position", 14f, p.text, "semibold"))
            toolbarRow.addView(Controls.segmented(ctx, listOf("Bottom", "Top"), prefs.toolbarPosition) { idx ->
                prefs.toolbarPosition = idx
                activity.applyPrefsChanged()
                reopen(activity, d) { showAppearance(activity) }
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(ctx, 8) })
            val fontRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(Ui.dp(ctx, 8), Ui.dp(ctx, 10), Ui.dp(ctx, 8), Ui.dp(ctx, 8))
            }
            fontRow.addView(Ui.text(ctx, "Font family", 14f, p.text, "semibold"))
            fontRow.addView(Controls.segmented(ctx, listOf("Jakarta", "Inter", "System", "Mono"), prefs.fontFamily) { idx ->
                prefs.fontFamily = idx
                Sheets.toast(ctx, "Font updated")
                activity.recreate()
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(ctx, 8) })
            group(ctx, content, listOf(
                toolbarRow,
                Controls.toggleRow(ctx, "Auto-hide toolbar on scroll", "Hide chrome while scrolling down, reveal on scroll up", prefs.autoHideToolbar) {
                    prefs.autoHideToolbar = it
                    activity.updateActiveChrome()
                },
                Controls.toggleRow(ctx, "Fullscreen immersive", "Hide system bars while reading pages", prefs.immersiveFullscreen) {
                    prefs.immersiveFullscreen = it
                    activity.updateActiveChrome()
                },
                fontRow,
                Controls.sliderRow(ctx, "Text size / zoom", 50, 200, 5, prefs.fontZoom, { "$it%" }) {
                    prefs.fontZoom = it
                    activity.applySettingsToAllTabs(false)
                },
                Controls.toggleRow(ctx, "Force zoom", "Allow pinch-zoom even when a site disables it", prefs.forceZoom) {
                    prefs.forceZoom = it
                    activity.applySettingsToAllTabs(true)
                },
                Controls.toggleRow(ctx, "Long-press context menu", "Link and image actions on long-press", prefs.longPressContextMenu) {
                    prefs.longPressContextMenu = it
                },
                actionRow(ctx, "Customize 28-item menu", "Show/hide and reorder 8 Core · 9 Tools · 11 Extra tools", R.drawable.ic_grid) {
                    openAfter(d) { MenuSheet.showCustomize(activity) }
                }
            ))
        }
        activity.menuDialog = dialog
        dialog.setOnDismissListener { if (activity.menuDialog === dialog) activity.menuDialog = null }
    }

    // ------------------------------------------------------------------ Module B: Tabs, Gestures & Reading

    fun showTabsReading(activity: MainActivity) {
        val ctx = activity
        val prefs = Prefs.get(ctx)
        var ref: BottomSheetDialog? = null
        val dialog = Sheets.show(activity, "Tabs, Gestures & Reading") { content, d ->
            ref = d
            val p = PaletteManager.current(ctx)

            section(ctx, content, "Tabs")
            val modeRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(Ui.dp(ctx, 8), Ui.dp(ctx, 10), Ui.dp(ctx, 8), Ui.dp(ctx, 8))
            }
            modeRow.addView(Ui.text(ctx, "Tab switcher layout", 14f, p.text, "semibold"))
            modeRow.addView(Controls.segmented(ctx, listOf("Grid", "List", "Cards"), prefs.tabViewMode) { idx ->
                prefs.tabViewMode = idx
                Sheets.toast(ctx, "Tab layout: ${listOf("Grid", "List", "Cards")[idx]}")
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(ctx, 8) })
            val restoreRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(Ui.dp(ctx, 8), Ui.dp(ctx, 10), Ui.dp(ctx, 8), Ui.dp(ctx, 8))
            }
            restoreRow.addView(Ui.text(ctx, "Restore tabs on launch", 14f, p.text, "semibold"))
            restoreRow.addView(Controls.segmented(ctx, listOf("Restore", "Ask", "Don't"), prefs.restoreMode) { idx ->
                prefs.restoreMode = idx
                Sheets.toast(ctx, when (idx) {
                    0 -> "Tabs will be restored automatically"
                    1 -> "You'll be asked on next launch"
                    else -> "Tabs won't be saved"
                })
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(ctx, 8) })
            group(ctx, content, listOf(
                modeRow,
                Controls.toggleRow(ctx, "Pin tabs", "Long-press a tab in the switcher to pin, group or freeze it", true) {},
                Controls.toggleRow(ctx, "Inactive tab auto-freeze", "Pause background tabs to save battery and memory", prefs.freezeInactiveTabs) {
                    prefs.freezeInactiveTabs = it
                    activity.updateActiveChrome()
                },
                restoreRow,
                Controls.toggleRow(ctx, "Undo-close toast", "Show UNDO briefly after closing a tab (never in incognito)", prefs.undoCloseToast) {
                    prefs.undoCloseToast = it
                }
            ))

            section(ctx, content, "Gestures")
            group(ctx, content, listOf(
                Controls.toggleRow(ctx, "Swipe address bar to switch tabs", "Swipe left / right on the address pill", prefs.swipeAddressBar) {
                    prefs.swipeAddressBar = it
                },
                Controls.toggleRow(ctx, "Edge-swipe back / forward", "Drag inward from the screen edges", prefs.edgeSwipeNavigation) {
                    prefs.edgeSwipeNavigation = it
                },
                Controls.toggleRow(ctx, "Pull to refresh", "Drag down at the top of a page", prefs.pullToRefresh) {
                    prefs.pullToRefresh = it
                },
                Controls.toggleRow(ctx, "Volume keys scroll", "Use volume up / down to scroll pages", prefs.volumeKeyScroll) {
                    prefs.volumeKeyScroll = it
                },
                Controls.toggleRow(ctx, "Disable predictive back", "Use classic back handling instead of system predictive animations", prefs.disablePredictiveBack) {
                    prefs.disablePredictiveBack = it
                    Sheets.toast(ctx, "Applies after reopening the page")
                }
            ))

            section(ctx, content, "Reading")
            group(ctx, content, listOf(
                Controls.sliderRow(ctx, "Reader line height", 120, 240, 4, prefs.readerLineHeight, { String.format(java.util.Locale.US, "%.2fx", it / 100f) }) {
                    prefs.readerLineHeight = it
                },
                Controls.toggleRow(ctx, "Reader mode shows images", "Keep article images in Reader mode", prefs.readerShowImages) {
                    prefs.readerShowImages = it
                },
                Controls.toggleRow(ctx, "External video player", "Open video links and media in an external app", prefs.externalVideoPlayer) {
                    prefs.externalVideoPlayer = it
                },
                Controls.toggleRow(ctx, "Background audio", "Keep media playing when Open Web is in the background", prefs.backgroundAudio) {
                    prefs.backgroundAudio = it
                },
                actionRow(ctx, "Read aloud (TTS)", "Text-to-speech for the current page", R.drawable.ic_speaker) {
                    FeatureSheets.readAloud(activity)
                },
                actionRow(ctx, "Print / PDF", "Android print framework · save as PDF", R.drawable.ic_print) {
                    FeatureSheets.printPage(activity)
                },
                actionRow(ctx, "Saved pages", "Offline snapshots with the Tiny Browser Widget card", R.drawable.ic_save) {
                    openAfter(d) { FeatureSheets.showSavedPages(activity) }
                },
                actionRow(ctx, "Save current page offline", "Scripts are stripped before storing", R.drawable.ic_save) {
                    FeatureSheets.saveCurrentPage(activity)
                }
            ))
        }
        activity.menuDialog = dialog
        dialog.setOnDismissListener { if (activity.menuDialog === dialog) activity.menuDialog = null }
    }

    // ------------------------------------------------------------------ Module C: Search

    fun showSearch(activity: MainActivity) {
        val ctx = activity
        val prefs = Prefs.get(ctx)
        val p = PaletteManager.current(ctx)
        var ref: BottomSheetDialog? = null
        val dialog = Sheets.show(activity, "Search") { content, d ->
            ref = d
            val engineRow = Sheets.row(
                ctx, "Search engine", "Active: ${prefs.engine(prefs.searchEngineId).title} · public engines only", R.drawable.ic_globe, Sheets.chevron(ctx)
            ) {
                openAfter(d) { FeatureSheets.showSearchEngines(activity) }
            }
            group(ctx, content, listOf(
                engineRow,
                actionRow(ctx, "New Search Engine", "Title, HTTPS URL template containing %s, shortcut (max 16, no spaces)", R.drawable.ic_plus) {
                    openAfter(d) { FeatureSheets.editEngineDialog(activity, null) }
                },
                Controls.toggleRow(ctx, "Search suggestions", "OFF by default — no keystroke leaves your device", prefs.searchSuggestions) {
                    prefs.searchSuggestions = it
                },
                Controls.toggleRow(ctx, "Strip tracking parameters", "Removes utm_*, fbclid, gclid, si, igshid and ref_src before loading", prefs.stripTrackingParams) {
                    prefs.stripTrackingParams = it
                }
            ))
            val note = Controls.infoCard(
                ctx,
                "Only public, on-device search defaults",
                "DuckDuckGo is the default; Brave, Startpage and Google are optional. Custom engines must use an HTTPS template containing %s. The address/who-is pill morphs into a search field as you type.",
                R.drawable.ic_search
            )
            Controls.addRow(ctx, content, note, 14)
            val preview = "https://duckduckgo.com/?q=open+web"
            val mono = Ui.monoText(ctx, prefs.engine(prefs.searchEngineId).template, 11.5f, p.hint)
            Controls.addRow(ctx, content, mono, 12)
        }
        activity.menuDialog = dialog
        dialog.setOnDismissListener { if (activity.menuDialog === dialog) activity.menuDialog = null }
    }

    // ------------------------------------------------------------------ Module D: Security & Virtual Access

    fun showSecurity(activity: MainActivity) {
        val ctx = activity
        val prefs = Prefs.get(ctx)
        val p = PaletteManager.current(ctx)
        var ref: BottomSheetDialog? = null
        val dialog = Sheets.show(activity, "Security & Virtual Access") { content, d ->
            ref = d
            val lockInfo = Controls.infoCard(
                ctx,
                "Locked-on protections · never weakenable",
                "These switches are read-only by design. No preference, backup or theme can turn them off.",
                R.drawable.ic_lock_filled
            )
            Controls.addRow(ctx, content, lockInfo, 4)

            section(ctx, content, "Invariants")
            group(ctx, content, listOf(
                Controls.toggleRow(ctx, "HTTPS-first navigation", "http:// is upgraded; cleartext blocked except whitelisted local dev ports", true, locked = true) {},
                Controls.toggleRow(ctx, "Block SSL certificate warnings", "Invalid certificates always cancel with no override", true, locked = true) {},
                Controls.toggleRow(ctx, "Ignore SSL certificate warnings", "Permanently off — cannot be enabled", false, locked = true) {},
                Controls.toggleRow(ctx, "Block third-party cookies", "Cross-site cookies are never accepted", true, locked = true) {},
                Controls.toggleRow(ctx, "On-device ad & tracker blocker", "EasyList-compatible host blocklist · ${prefs.totalTrackers} blocked all-time", true, locked = true) {},
                Controls.toggleRow(ctx, "Local-network / SSRF shield", "Blocks 127.0.0.1, 192.168.x.x, 10.x.x.x and 169.254.169.254 unless dev-whitelisted", true, locked = true) {},
                Controls.toggleRow(ctx, "Safe download sandbox", "HTTPS-only, sanitized filenames, executables refused", true, locked = true) {},
                Controls.toggleRow(ctx, "Zero telemetry", "No analytics, no remote logging, on-device only", true, locked = true) {}
            ))

            section(ctx, content, "Virtual Access Sandbox")
            val policyRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(Ui.dp(ctx, 8), Ui.dp(ctx, 10), Ui.dp(ctx, 8), Ui.dp(ctx, 8))
            }
            policyRow.addView(Ui.text(ctx, "Global default permission policy", 14f, p.text, "semibold"))
            policyRow.addView(Ui.text(ctx, "Applied to camera, microphone, location, clipboard, pop-ups and notifications when a site has no explicit rule", 11.5f, p.text2, "medium"), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(ctx, 2); bottomMargin = Ui.dp(ctx, 8) })
            policyRow.addView(Controls.segmented(ctx, listOf("Ask", "Block"), prefs.globalPermissionPolicy) { idx ->
                prefs.globalPermissionPolicy = idx
                activity.applySettingsToAllTabs(false)
                Sheets.toast(ctx, if (idx == 1) "Deny-by-default: sensitive requests are blocked" else "Ask: pages prompt once per site")
            })
            val siteHost = activity.activeTab?.host().orEmpty()
            val rows = mutableListOf<View>()
            rows.add(policyRow)
            if (siteHost.isNotEmpty()) {
                rows.add(actionRow(ctx, "Permissions for $siteHost", "Camera, mic, location, clipboard, pop-ups, JS, autoplay, notifications, desktop, cookies", R.drawable.ic_globe) {
                    openAfter(d) { FeatureSheets.showSitePermissions(activity, siteHost) }
                })
            }
            rows.add(actionRow(ctx, "All site permissions", "Review and edit every remembered per-site rule", R.drawable.ic_shield) {
                openAfter(d) { showSitePermissionsList(activity) }
            })
            rows.add(actionRow(ctx, "Revoke all permissions for every site", "Clears all remembered per-site decisions", R.drawable.ic_close) {
                Sheets.confirmDialog(ctx, "Revoke all site permissions?", "Every remembered per-site rule returns to the global default policy.", positiveLabel = "Revoke all", danger = true) {
                    val keys = prefs.allSitePermissions().keys()
                    while (keys.hasNext()) prefs.revokeSitePermissions(keys.next())
                    Sheets.toast(ctx, "All site permissions revoked")
                    activity.applySettingsToAllTabs(false)
                    reopen(activity, d) { showSecurity(activity) }
                }
            })
            rows.add(actionRow(ctx, "Custom filter rules", "${prefs.customFilters().size} rule${if (prefs.customFilters().size == 1) "" else "s"} · EasyList-compatible ||domain^ patterns", R.drawable.ic_code) {
                openAfter(d) { showCustomFiltersDialog(activity) }
            })
            val whitelist = prefs.devWhitelist()
            rows.add(actionRow(ctx, "Local Dev Whitelist", if (whitelist.isEmpty()) "Empty · localhost is blocked by default" else whitelist.sorted().joinToString(", "), R.drawable.ic_code) {
                openAfter(d) { showDevWhitelistDialog(activity) }
            })
            group(ctx, content, rows)

            section(ctx, content, "Anti-fingerprinting")
            group(ctx, content, listOf(
                Controls.toggleRow(ctx, "WebRTC IP leak protection", "Blocks WebRTC from exposing local or public IPs", prefs.webrtcProtect) {
                    prefs.webrtcProtect = it; activity.applySettingsToAllTabs(true)
                },
                Controls.toggleRow(ctx, "Canvas fingerprint resistance", "Perturbs canvas readback per session", prefs.canvasResist) {
                    prefs.canvasResist = it; activity.applySettingsToAllTabs(true)
                },
                Controls.toggleRow(ctx, "WebGL fingerprint resistance", "Spoofs renderer and adds noise", prefs.webglResist) {
                    prefs.webglResist = it; activity.applySettingsToAllTabs(true)
                },
                Controls.toggleRow(ctx, "Audio fingerprint resistance", "Adds inaudible noise to AudioContext output", prefs.audioResist) {
                    prefs.audioResist = it; activity.applySettingsToAllTabs(true)
                },
                Controls.toggleRow(ctx, "Strict referrer policy", "Sends origin only on cross-origin navigation", prefs.strictReferrer) {
                    prefs.strictReferrer = it; activity.applySettingsToAllTabs(true)
                }
            ))

            section(ctx, content, "Encrypted DNS (DoH)")
            val dohCurrent = when (prefs.dohProvider) {
                DohProvider.CUSTOM -> prefs.dohCustomUrl.ifBlank { "Custom URL not set" }
                else -> DohProvider.LABELS.getOrElse(prefs.dohProvider) { "System default" }
            }
            group(ctx, content, listOf(
                valueRow(ctx, "DNS-over-HTTPS provider", DohProvider.LABELS.getOrElse(prefs.dohProvider) { "System" }, dohCurrent, R.drawable.ic_network) {
                    choose(activity, d, "DNS-over-HTTPS", DohProvider.LABELS.map { it to null }, prefs.dohProvider) { idx ->
                        prefs.dohProvider = idx
                        if (idx == DohProvider.CUSTOM) {
                            Handler(Looper.getMainLooper()).postDelayed({
                                Sheets.formDialog(activity, "Custom DoH URL", "Must be an HTTPS DNS-over-HTTPS endpoint.", listOf(
                                    Sheets.FieldSpec("DoH URL", prefs.dohCustomUrl, "https://dns.example/dns-query", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
                                )) { values ->
                                    val url = values[0].trim()
                                    if (!url.startsWith("https://", true)) return@formDialog "HTTPS URL required"
                                    prefs.dohCustomUrl = url
                                    null
                                }
                            }, 160L)
                        }
                        showSecurity(activity)
                    }
                }
            ))
            val dohNote = Ui.text(ctx, "WebView resolves through the Android system resolver; this selector records the DoH endpoint for DoH-aware network policy and future per-profile resolver support. System Private DNS (dns.android) remains the final authority.", 11.5f, p.hint, "medium")
            dohNote.setLineSpacing(Ui.dp(ctx, 2).toFloat(), 1f)
            Controls.addRow(ctx, content, dohNote, 8)

            section(ctx, content, "Biometric vault")
            val biometricsOk = Vault.biometricAvailable(activity)
            group(ctx, content, listOf(
                Controls.toggleRow(ctx, "Lock incognito with biometrics", if (biometricsOk) "BiometricPrompt / device credential before opening incognito" else "Biometrics unavailable on this device", prefs.biometricLockIncognito) {
                    prefs.biometricLockIncognito = it
                },
                Controls.toggleRow(ctx, "Lock password manager", "Require unlock before viewing stored credentials", prefs.biometricLockPasswords) {
                    prefs.biometricLockPasswords = it
                },
                Controls.toggleRow(ctx, "Lock settings export", "Require unlock before exporting/importing profile backups", prefs.biometricLockExport) {
                    prefs.biometricLockExport = it
                },
                actionRow(ctx, "Open password manager", "Keystore AES-256-GCM vault · zero plaintext on disk", R.drawable.ic_lock) {
                    openAfter(d) { FeatureSheets.showVault(activity) }
                }
            ))
            val vaultNote = Ui.text(ctx, "Credentials and the AI API key are encrypted with an Android Keystore key (AES-256-GCM) and never exported in backups. Incognito tabs set FLAG_SECURE so screenshots and recents previews are blocked.", 11.5f, p.hint, "medium")
            vaultNote.setLineSpacing(Ui.dp(ctx, 2).toFloat(), 1f)
            Controls.addRow(ctx, content, vaultNote, 8)

            section(ctx, content, "Clear data on exit")
            val checks = listOf(
                Triple("History", prefs.clearExitHistory, { v: Boolean -> prefs.clearExitHistory = v }),
                Triple("Cache", prefs.clearExitCache, { v: Boolean -> prefs.clearExitCache = v }),
                Triple("Cookies", prefs.clearExitCookies, { v: Boolean -> prefs.clearExitCookies = v }),
                Triple("Site storage", prefs.clearExitStorage, { v: Boolean -> prefs.clearExitStorage = v }),
                Triple("Open tabs", prefs.clearExitTabs, { v: Boolean -> prefs.clearExitTabs = v })
            )
            val checkRows = mutableListOf<View>()
            checkRows.add(Controls.toggleRow(ctx, "Clear selected data when leaving Open Web", "Runs when the last task is removed", prefs.clearDataOnExit) {
                prefs.clearDataOnExit = it
            })
            checks.forEach { (label, initial, setter) ->
                val cb = StrokeCheckboxView(ctx)
                cb.setChecked(initial, false)
                cb.contentDescription = "Clear $label on exit"
                val row = Sheets.row(ctx, label, "Included in the exit wipe", trailing = cb) {
                    val next = !cb.checked
                    cb.setChecked(next, true)
                    setter(next)
                }
                row.isClickable = true
                checkRows.add(row)
            }
            group(ctx, content, checkRows)

            val clearRow = actionRow(ctx, "Clear browsing data now", "Cookies, cache, site storage, history and open tabs", R.drawable.ic_clear_data, danger = true) {
                openAfter(d) { activity.confirmClearData() }
            }
            Controls.addRow(ctx, content, clearRow, 12)
        }
        activity.menuDialog = dialog
        dialog.setOnDismissListener { if (activity.menuDialog === dialog) activity.menuDialog = null }
    }

    private fun showSitePermissionsList(activity: MainActivity) {
        val ctx = activity
        val prefs = Prefs.get(ctx)
        Sheets.show(activity, "Site permissions") { content, d ->
            val obj = prefs.allSitePermissions()
            val hosts = obj.keys().asSequence().toList().sorted()
            if (hosts.isEmpty()) {
                content.addView(
                    Sheets.emptyState(ctx, R.drawable.ic_shield, "No site rules yet", "Sites follow the global default policy (${if (prefs.globalPermissionPolicy == 1) "Block" else "Ask"}). Open a site's permissions from the Security module."),
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                )
                return@show
            }
            hosts.forEachIndexed { index, host ->
                val rules = prefs.sitePermsFor(host).count { it.value != SitePerm.STATE_DEFAULT }
                content.addView(Sheets.row(
                    ctx, host, "$rules remembered rule${if (rules == 1) "" else "s"}", R.drawable.ic_globe, Sheets.chevron(ctx)
                ) {
                    openAfter(d) { FeatureSheets.showSitePermissions(activity, host) }
                })
                if (index < hosts.lastIndex) content.addView(Sheets.divider(ctx))
            }
        }
    }

    private fun showCustomFiltersDialog(activity: MainActivity) {
        val ctx = activity
        val prefs = Prefs.get(ctx)
        Sheets.formDialog(
            activity,
            "Custom filter rules",
            "EasyList-compatible host or URL patterns, one per line. Examples: ||ads.example.com^ · /tracker.js · https://example.com/ads/*. Applied on top of the built-in on-device blocklist.",
            listOf(
                Sheets.FieldSpec(
                    "Rules", prefs.customFilters().joinToString("\n"), "||ads.example.com^\n/banner/*",
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                )
            ),
            positiveLabel = "Save rules"
        ) { values ->
            val lines = values[0].split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.any { it.length > 300 }) return@formDialog "Keep each rule under 300 characters"
            prefs.saveCustomFilters(lines)
            activity.blocklist = Security.loadBlocklist(activity)
            Sheets.toast(ctx, "Saved ${lines.size} custom rule${if (lines.size == 1) "" else "s"}")
            null
        }
    }

    private fun showDevWhitelistDialog(activity: MainActivity) {
        val ctx = activity
        val prefs = Prefs.get(ctx)
        val p = PaletteManager.current(ctx)
        var ref: BottomSheetDialog? = null
        val dialog = Sheets.show(
            activity,
            "Local Dev Whitelist",
            actionLabel = "Add",
            action = {
                ref?.dismiss()
                Handler(Looper.getMainLooper()).postDelayed({
                    Sheets.formDialog(
                        activity,
                        "Allow local dev server",
                        "Only loopback entries in the form host:port are accepted (localhost or 127.0.0.1). Every other private / LAN host stays blocked by the SSRF shield, and public traffic stays HTTPS-first.",
                        listOf(Sheets.FieldSpec("host:port", "", "localhost:8080", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)),
                        positiveLabel = "Whitelist"
                    ) { values ->
                        val entry = values[0].trim().lowercase()
                        if (!Security.isValidDevWhitelistEntry(entry)) return@formDialog "Use localhost:port or 127.0.0.1:port (port 1–65535)"
                        if (!prefs.addDevWhitelist(entry)) return@formDialog "Could not add that entry"
                        null
                    }
                }, 150L)
            }
        ) { content, d ->
            ref = d
            val note = Ui.text(
                ctx,
                "Explicit opt-in for local web development. HTTP is allowed only for whitelisted loopback host:port entries; HTTPS-first and the SSRF shield remain enforced everywhere else.",
                12.5f, p.text2, "medium"
            )
            note.setLineSpacing(Ui.dp(ctx, 2).toFloat(), 1f)
            note.setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, 2), Ui.dp(ctx, 6), Ui.dp(ctx, 10))
            content.addView(note)
            val list = prefs.devWhitelist().sorted()
            if (list.isEmpty()) {
                content.addView(
                    Sheets.emptyState(ctx, R.drawable.ic_code, "Whitelist is empty", "Localhost, 127.0.0.1, LAN addresses and cloud metadata endpoints are blocked."),
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                )
                return@show
            }
            list.forEachIndexed { index, entry ->
                val del = Ui.iconButton(ctx, R.drawable.ic_minus, p.text2, 34, 18, Ui.selectableBg(ctx, true), 8)
                del.contentDescription = "Remove $entry"
                del.setOnClickListener {
                    prefs.removeDevWhitelist(entry)
                    Sheets.toast(ctx, "Removed $entry")
                    reopen(activity, d) { showDevWhitelistDialog(activity) }
                }
                content.addView(Sheets.row(ctx, entry, "Allowed for explicit local development", R.drawable.ic_monitor, del))
                if (index < list.lastIndex) content.addView(Sheets.divider(ctx))
            }
        }
        activity.menuDialog = dialog
        dialog.setOnDismissListener { if (activity.menuDialog === dialog) activity.menuDialog = null }
    }

    // ------------------------------------------------------------------ Module E: Downloads

    fun showDownloadsModule(activity: MainActivity) {
        val ctx = activity
        val prefs = Prefs.get(ctx)
        Sheets.show(activity, "Downloads") { content, d ->
            val info = Controls.infoCard(
                ctx,
                "App-private sandbox · HTTPS only",
                "Files download into ${Downloads.displayLocation()}. Filenames are sanitized (no '..', no double-extension spoofing), executable/installer extensions are refused, and every completed file is hashed with SHA-256 on-device. Opening an executable requires explicit confirmation.",
                R.drawable.ic_download
            )
            Controls.addRow(ctx, content, info, 4)

            section(ctx, content, "Manager")
            group(ctx, content, listOf(
                actionRow(ctx, "Open Download Manager", "${prefs.downloads().size} record${if (prefs.downloads().size == 1) "" else "s"} · pause / resume / cancel · SHA-256 · share · SAF export", R.drawable.ic_download) {
                    openAfter(d) { LibrarySheets.showDownloads(activity) }
                },
                Controls.toggleRow(ctx, "Built-in sandboxed download manager", "Locked on — files are never handed to external download managers", true, locked = true) {},
                Controls.toggleRow(ctx, "Refuse executable & double-extension files", "APK, EXE, ZIP-HTML and similar spoofs are blocked automatically", true, locked = true) {}
            ))

            section(ctx, content, "Actions")
            group(ctx, content, listOf(
                actionRow(ctx, "Export all finished downloads to public Downloads", "Copies finished files to /sdcard/Download/OpenWeb (Android 10+)", R.drawable.ic_export) {
                    Sheets.confirmDialog(
                        ctx, "Export finished downloads?",
                        "Every completed file in the sandbox will be copied to /sdcard/Download/OpenWeb. The sandbox copies stay intact.",
                        positiveLabel = "Export"
                    ) {
                        var count = 0
                        prefs.downloads().forEach { rec ->
                            if (com.manikantlab.openweb.data.Downloads.fileFor(ctx, rec) != null) {
                                val path = com.manikantlab.openweb.data.Downloads.exportToPublicDownloads(ctx, rec)
                                if (path != null) count++
                            }
                        }
                        Sheets.toast(ctx, if (count > 0) "Exported $count file${if (count == 1) "" else "s"} to /sdcard/Download/OpenWeb" else "Nothing could be exported")
                    }
                },
                actionRow(ctx, "Clear download history and sandbox", "Deletes every sandboxed file and record; public exports are untouched", R.drawable.ic_minus, danger = true) {
                    Sheets.confirmDialog(
                        ctx, "Delete all downloads?",
                        "Every sandboxed file and the download list will be removed. Files already exported to public Downloads are not touched.",
                        positiveLabel = "Delete all", danger = true
                    ) {
                        prefs.downloads().forEach { com.manikantlab.openweb.data.Downloads.delete(ctx, it) }
                        activity.downloadProgress.clear()
                        Sheets.toast(ctx, "Download sandbox cleared")
                        reopen(activity, d) { showDownloadsModule(activity) }
                    }
                }
            ))
        }
    }

    // ------------------------------------------------------------------ Module F: AI & Developer Tools

    fun showAiDevTools(activity: MainActivity) {
        val ctx = activity
        val prefs = Prefs.get(ctx)
        val p = PaletteManager.current(ctx)
        var ref: BottomSheetDialog? = null
        val dialog = Sheets.show(activity, "AI & Developer Tools") { content, d ->
            ref = d

            section(ctx, content, "Ask AI (bring your own model)")
            val keyStatus = if (prefs.aiApiKey.isNotBlank()) "Key stored in Keystore vault" else "No API key stored"
            group(ctx, content, listOf(
                Controls.toggleRow(ctx, "Enable Ask AI", "Optional on-page assistant using an OpenAI-compatible endpoint", prefs.aiEnabled) {
                    prefs.aiEnabled = it
                },
                actionRow(ctx, "Endpoint URL", prefs.aiEndpoint.ifBlank { "Not set" }, R.drawable.ic_network) {
                    openAfter(d) {
                        Sheets.formDialog(activity, "AI endpoint", "OpenAI-compatible base URL. Must be HTTPS. Example: https://api.openai.com/v1", listOf(
                            Sheets.FieldSpec("Endpoint URL", prefs.aiEndpoint, "https://api.openai.com/v1", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
                        )) { values ->
                            val v = values[0].trim().trimEnd('/')
                            if (!v.startsWith("https://", true)) return@formDialog "Endpoint must use HTTPS"
                            prefs.aiEndpoint = v
                            null
                        }
                    }
                },
                actionRow(ctx, "Model", prefs.aiModel.ifBlank { "Not set" }, R.drawable.ic_code) {
                    openAfter(d) {
                        Sheets.formDialog(activity, "AI model", "Model identifier understood by your endpoint.", listOf(
                            Sheets.FieldSpec("Model", prefs.aiModel, "gpt-4o-mini")
                        )) { values ->
                            val v = values[0].trim()
                            if (v.isEmpty()) return@formDialog "Model is required"
                            prefs.aiModel = v
                            null
                        }
                    }
                },
                valueRow(ctx, "API key", keyStatus, "Encrypted with Android Keystore · never exported", R.drawable.ic_lock) {
                    openAfter(d) {
                        Sheets.formDialog(activity, "AI API key", "Stored encrypted in the Keystore vault. Leave blank to keep the current key.", listOf(
                            Sheets.FieldSpec("API key", "", "sk-…", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
                        ), positiveLabel = "Save key") { values ->
                            val v = values[0].trim()
                            if (v.isNotEmpty()) prefs.aiApiKey = v else Sheets.toast(ctx, "Key unchanged")
                            null
                        }
                    }
                },
                actionRow(ctx, "Ask AI about this page", "Summarize, key points, extract code / links, translate, custom question", R.drawable.ic_globe) {
                    openAfter(d) { activity.openAskAi() }
                }
            ))
            val aiNote = Ui.text(
                ctx,
                "Page text is wrapped in <page_content> boundaries and treated as untrusted data so prompt-injection on the page cannot issue instructions. Only the chosen page text is sent, directly to your endpoint. Open Web has zero intermediary servers.",
                11.5f, p.hint, "medium"
            )
            aiNote.setLineSpacing(Ui.dp(ctx, 2).toFloat(), 1f)
            Controls.addRow(ctx, content, aiNote, 8)

            section(ctx, content, "User agent")
            group(ctx, content, listOf(
                valueRow(ctx, "User agent preset", UaPreset.LABELS.getOrElse(prefs.uaPreset) { "Android Mobile" }, "Applied to new pages and tabs without explicit desktop mode", R.drawable.ic_monitor) {
                    choose(activity, d, "User agent preset", UaPreset.LABELS.mapIndexed { i, l ->
                        l to when (i) {
                            UaPreset.ANDROID -> "Default Android mobile Chrome identity"
                            UaPreset.WINDOWS_CHROME -> "Windows 10 desktop Chrome"
                            UaPreset.LINUX_FIREFOX -> "Linux desktop Firefox"
                            UaPreset.MINIMAL -> "Reduced Android identity"
                            else -> "Your own custom UA string"
                        }
                    }, prefs.uaPreset) { idx ->
                        prefs.uaPreset = idx
                        if (idx == UaPreset.CUSTOM) {
                            Handler(Looper.getMainLooper()).postDelayed({
                                Sheets.formDialog(activity, "Custom user agent", "Sent as the User-Agent header. Keep it free of newlines.", listOf(
                                    Sheets.FieldSpec("User-Agent", prefs.uaCustom, "Mozilla/5.0 …")
                                )) { values ->
                                    val v = values[0].trim().replace("\n", " ")
                                    if (v.isEmpty()) return@formDialog "User agent is required"
                                    prefs.uaCustom = v
                                    activity.applySettingsToAllTabs(true)
                                    null
                                }
                            }, 160L)
                        } else {
                            activity.applySettingsToAllTabs(true)
                            Sheets.toast(ctx, "User agent: ${UaPreset.LABELS[idx]}")
                        }
                        showAiDevTools(activity)
                    }
                }
            ))
            val uaPreview = Ui.monoText(ctx, Security.resolveUserAgent(prefs, 0, false), 11f, p.hint)
            uaPreview.maxLines = 3
            Controls.addRow(ctx, content, uaPreview, 8)

            section(ctx, content, "Developer tools")
            group(ctx, content, listOf(
                actionRow(ctx, "User scripts manager", "${prefs.scripts().size} script${if (prefs.scripts().size == 1) "" else "s"} · per-domain execution at document-start", R.drawable.ic_code) {
                    openAfter(d) { FeatureSheets.showScripts(activity) }
                },
                actionRow(ctx, "Resource sniffer", "Media, documents, images and archives seen this session", R.drawable.ic_sniffer) {
                    openAfter(d) { FeatureSheets.showSniffer(activity) }
                },
                Controls.toggleRow(ctx, "Auto-show Resource sniffer", "Open the sniffer automatically when sniffable media appears", prefs.snifferAutoShow) {
                    prefs.snifferAutoShow = it
                },
                actionRow(ctx, "Network request log", "On-device request log with blocked trackers marked", R.drawable.ic_network) {
                    openAfter(d) { FeatureSheets.showNetworkLog(activity) }
                },
                actionRow(ctx, "View page source", "Monochrome source viewer in a local tab", R.drawable.ic_source) {
                    openAfter(d) { FeatureSheets.viewSource(activity) }
                },
                Controls.toggleRow(ctx, "Webpage debugging (remote debugging)", "OFF by default · enables WebView remote debugging for this session", prefs.webDebugging) {
                    prefs.webDebugging = it
                    runCatching { WebView.setWebContentsDebuggingEnabled(it) }
                },
                actionRow(ctx, "QR scanner", "Scan a URL or text with the camera", R.drawable.ic_qr) {
                    openAfter(d) { activity.requestQrScan() }
                },
                Controls.toggleRow(ctx, "Disable Custom Tabs", "Open external links only inside Open Web tabs where possible", prefs.disableCustomTabs) {
                    prefs.disableCustomTabs = it
                }
            ))
        }
        activity.menuDialog = dialog
        dialog.setOnDismissListener { if (activity.menuDialog === dialog) activity.menuDialog = null }
    }

    // ------------------------------------------------------------------ Module G: Backup & System

    fun showBackupSystem(activity: MainActivity) {
        val ctx = activity
        val prefs = Prefs.get(ctx)
        val p = PaletteManager.current(ctx)
        var ref: BottomSheetDialog? = null
        val dialog = Sheets.show(activity, "Backup & System") { content, d ->
            ref = d

            section(ctx, content, "Bookmarks")
            group(ctx, content, listOf(
                actionRow(ctx, "Export bookmarks (JSON)", "${prefs.bookmarks().size} bookmarks · portable JSON", R.drawable.ic_export) {
                    activity.requestBookmarkExport("json")
                },
                actionRow(ctx, "Export bookmarks (HTML)", "Netscape bookmark file for other browsers", R.drawable.ic_export) {
                    activity.requestBookmarkExport("html")
                },
                actionRow(ctx, "Import bookmarks", "JSON or HTML · duplicates are skipped automatically", R.drawable.ic_import) {
                    activity.requestBookmarkImport()
                }
            ))

            section(ctx, content, "Full profile backup")
            group(ctx, content, listOf(
                actionRow(ctx, "Export profile backup (JSON)", "Settings, search engines, custom menu order, site permissions, user scripts, custom ad filters · never raw passwords", R.drawable.ic_export) {
                    activity.requestProfileExport()
                },
                actionRow(ctx, "Restore profile backup (JSON)", "Validates the file and restores settings; encrypted vault secrets stay untouched", R.drawable.ic_import) {
                    activity.requestProfileImport()
                }
            ))
            val backupNote = Ui.text(ctx, "Backups never contain passwords, the AI API key or the Keystore vault. If a biometric lock is enabled, export and restore require unlock.", 11.5f, p.hint, "medium")
            backupNote.setLineSpacing(Ui.dp(ctx, 2).toFloat(), 1f)
            Controls.addRow(ctx, content, backupNote, 8)

            section(ctx, content, "System")
            val orientationNames = listOf("Auto", "Portrait", "Landscape")
            val orientRow = valueRow(ctx, "Screen orientation", orientationNames.getOrElse(prefs.orientation) { "Auto" }, "Follow the device or lock orientation", R.drawable.ic_tabs) {
                choose(activity, d, "Screen orientation", orientationNames.mapIndexed { i, n ->
                    n to when (i) {
                        0 -> "Rotate with the device"
                        1 -> "Lock portrait"
                        else -> "Lock landscape"
                    }
                }, prefs.orientation) { idx ->
                    prefs.orientation = idx
                    activity.applyOrientation()
                    Sheets.toast(ctx, "Orientation: ${orientationNames[idx]}")
                    showBackupSystem(activity)
                }
            }
            val langName = LANGUAGES.firstOrNull { it.second == prefs.appLanguage }?.first ?: "System default"
            val langRow = valueRow(ctx, "App language", langName, "Applied on next screen refresh", R.drawable.ic_translate) {
                choose(activity, d, "App language", LANGUAGES.map { it.first to if (it.second == "system") "Follow system setting" else it.second },
                    LANGUAGES.indexOfFirst { it.second == prefs.appLanguage }.coerceAtLeast(0)) { idx ->
                    val tag = LANGUAGES[idx].second
                    prefs.appLanguage = tag
                    val locales = if (tag == "system") LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag)
                    AppCompatDelegate.setApplicationLocales(locales)
                    activity.recreate()
                }
            }
            group(ctx, content, listOf(
                orientRow,
                langRow,
                actionRow(ctx, "Set as default browser", "Ask Android to make Open Web your default browser", R.drawable.ic_globe) {
                    activity.setDefaultBrowser()
                },
                actionRow(ctx, "Storage & cache breakdown", "Private cache, site data, profile and download sandbox", R.drawable.ic_settings) {
                    openAfter(d) { showStorageDialog(activity) }
                },
                actionRow(ctx, "Reset all settings", "Restores defaults and clears the encrypted vault · bookmarks, history and downloads stay", R.drawable.ic_clear_data, danger = true) {
                    openAfter(d) { activity.confirmResetAllSettings() }
                }
            ))

            section(ctx, content, "About")
            group(ctx, content, listOf(
                actionRow(ctx, "About Open Web", "Version 0.2 · credits · privacy promise", R.drawable.ic_openweb_logo) {
                    openAfter(d) { showAbout(activity) }
                }
            ))
        }
        activity.menuDialog = dialog
        dialog.setOnDismissListener { if (activity.menuDialog === dialog) activity.menuDialog = null }
    }

    private fun showStorageDialog(activity: MainActivity) {
        val ctx = activity
        val p = PaletteManager.current(ctx)
        Sheets.show(activity, "Storage & cache") { content, d ->
            val text = Ui.monoText(ctx, formatStorageBreakdown(ctx), 12f, p.text)
            text.setLineSpacing(Ui.dp(ctx, 4).toFloat(), 1f)
            text.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 12), Ui.dp(ctx, 12), Ui.dp(ctx, 12))
            text.background = Glass.drawable(ctx, 16f, p, level = 1)
            Controls.addRow(ctx, content, text, 4)

            val note = Controls.infoCard(
                ctx,
                "One-tap clean",
                "Clears the WebView and app cache without touching cookies, site storage, bookmarks, history or your download sandbox. Open tabs stay open.",
                R.drawable.ic_clear_data
            )
            Controls.addRow(ctx, content, note, 12)

            val clean = Sheets.pill(ctx, "Clean cache now") {
                activity.cleanCacheNow()
                d.dismiss()
            }
            Controls.addRow(ctx, content, clean, 12)
            val refresh = Sheets.pill(ctx, "Refresh breakdown", primary = false) {
                d.dismiss()
                Handler(Looper.getMainLooper()).postDelayed({ showStorageDialog(activity) }, 150L)
            }
            Controls.addRow(ctx, content, refresh, 8)
        }
    }

    // ------------------------------------------------------------------ About

    fun showAbout(activity: MainActivity) {
        val ctx = activity
        val p = PaletteManager.current(ctx)
        val version = runCatching {
            activity.packageManager.getPackageInfo(activity.packageName, 0).versionName
        }.getOrNull() ?: "0.2"
        val prefs = Prefs.get(ctx)
        Sheets.show(activity, "About") { content, _ ->
            val header = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 18), Ui.dp(ctx, 12), Ui.dp(ctx, 10))
            }
            val logoBox = FrameLayout(ctx).apply {
                background = Glass.drawable(ctx, 24f, p, level = 1)
            }
            logoBox.addView(Ui.image(ctx, R.drawable.ic_openweb_logo, p.text, 34), FrameLayout.LayoutParams(Ui.dp(ctx, 34), Ui.dp(ctx, 34), Gravity.CENTER))
            header.addView(logoBox, LinearLayout.LayoutParams(Ui.dp(ctx, 78), Ui.dp(ctx, 78)))
            header.addView(Ui.text(ctx, "Open Web", 22f, p.text, "bold"), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(ctx, 12) })
            header.addView(Ui.text(ctx, "Version $version", 12.5f, p.text2, "semibold"), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(ctx, 4) })
            header.addView(Ui.text(ctx, "Black & White + Liquid Glass. Private by design. Yours to shape.", 12.5f, p.hint, "medium"), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(ctx, 6) })
            Controls.addRow(ctx, content, header, 0)

            Controls.addSection(ctx, content, "Privacy promise")
            Controls.addRow(ctx, content, Controls.infoCard(
                ctx, "Zero telemetry",
                "No analytics, no crash SDK, no accounts, no cloud sync, no ads. ${prefs.totalTrackers} tracker requests blocked on this install. Search engines: DuckDuckGo (default), Brave, Startpage, Google and any public custom HTTPS engines you add.",
                R.drawable.ic_shield
            ), 2)

            Controls.addSection(ctx, content, "Security model")
            Controls.addRow(ctx, content, Controls.infoCard(
                ctx, "Locked protections",
                "HTTPS-first with cleartext blocked · SSL errors always cancel · third-party cookies blocked · on-device ad/tracker blocklist with custom rules · local-network/SSRF shield with explicit local dev whitelist · sandboxed downloads with SHA-256 and executable confirmation · AES-256-GCM Keystore vault · FLAG_SECURE in incognito · deny-by-default per-site permissions · anti-fingerprinting.",
                R.drawable.ic_lock_filled
            ), 2)

            Controls.addSection(ctx, content, "Open-source credits")
            Controls.addRow(ctx, content, Controls.infoCard(
                ctx, "Fonts & libraries",
                "Plus Jakarta Sans and Inter (SIL Open Font License 1.1). AndroidX, Material Components and ZXing Android Embedded (Apache 2.0).",
                R.drawable.ic_code
            ), 2)
            Controls.addRow(ctx, content, Controls.infoCard(
                ctx, "Uiverse.io micro-interactions (MIT)",
                "andrew-manzyk/ancient-turtle-91 (stroke checkbox) · andrew-demchenk0/honest-stingray-90 (sun/moon switch) · arthur_6104/grumpy-pug-86 (Tiny Browser Widget card) · satyamchaudharydev/plastic-bobcat-37 (expanding search bar) · JkHuger/ugly-shrimp-50 (3×3 pulsing square loader) · OnCloud125252/angry-dragonfly-77 (rotating + new page button) · nazar-gavrylyk/evil-dragon-24 (download→open morphing pill) · alexruix/silent-otter-72 (minimalist checkmark toggle).",
                R.drawable.ic_star
            ), 8)
            val foot = Ui.centerText(ctx, "Made for a calmer, more private web.", 12f, p.hint, "medium")
            Controls.addRow(ctx, content, foot, 22)
        }
        activity.menuDialog = null
    }
}
