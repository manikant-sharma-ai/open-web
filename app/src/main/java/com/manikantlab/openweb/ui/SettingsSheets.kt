package com.manikantlab.openweb.ui

import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.manikantlab.openweb.MainActivity
import com.manikantlab.openweb.R
import com.manikantlab.openweb.confirmClearData
import com.manikantlab.openweb.data.Prefs
import com.manikantlab.openweb.data.TrackerStats
import com.manikantlab.openweb.pickWallpaper
import com.manikantlab.openweb.requestBookmarkExport
import com.manikantlab.openweb.requestBookmarkImport
import com.manikantlab.openweb.resetWallpaper
import com.manikantlab.openweb.setDefaultBrowser

/**
 * Settings hub and its sub-sheets: Appearance, General, Advanced, Privacy & security, About.
 * Security switches are rendered as locked ToggleSwitchView instances backed by read-only Prefs.
 */
object SettingsSheets {

    private data class Entry(val title: String, val sub: String, val icon: Int, val action: () -> Unit)

    private fun openAfter(dialog: BottomSheetDialog?, delay: Long = 160L, action: () -> Unit) {
        dialog?.dismiss()
        Handler(Looper.getMainLooper()).postDelayed(action, delay)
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
        }, 160L)
    }

    // ------------------------------------------------------------------ hub

    fun showSettings(activity: MainActivity) {
        val ctx = activity
        val p = PaletteManager.current(ctx)
        val prefs = Prefs.get(ctx)
        var ref: BottomSheetDialog? = null
        val dialog = Sheets.show(activity, "Settings") { content, d ->
            ref = d
            val top = Controls.infoCard(
                ctx,
                "Open Web",
                "Hardened security stays on. Layout, theme, search engines and privacy tooling are yours to shape.",
                R.drawable.ic_openweb_logo
            )
            Controls.addRow(ctx, content, top, 4)

            val entries = listOf(
                Entry("Appearance", "Light / Dark / AMOLED, address bar, logo, wallpaper, tabs layout", R.drawable.ic_sun) {
                    openAfter(d) { showAppearance(activity) }
                },
                Entry("General", "Orientation, language, video player, sharing, startup & data", R.drawable.ic_settings) {
                    openAfter(d) { showGeneral(activity) }
                },
                Entry("Advanced", "Images, zoom, resource sniffer, network log, site configuration", R.drawable.ic_code) {
                    openAfter(d) { showAdvanced(activity) }
                },
                Entry("Privacy & security", "Locked protections, clear data, tracker stats", R.drawable.ic_shield) {
                    openAfter(d) { showPrivacy(activity) }
                },
                Entry("Search engines", "Current: ${prefs.engine(prefs.searchEngineId).title} · built-in + custom", R.drawable.ic_globe) {
                    openAfter(d) { FeatureSheets.showSearchEngines(activity) }
                },
                Entry("Favorites", "${prefs.shortcuts().size} home screen tiles · reorder, edit, delete", R.drawable.ic_star) {
                    openAfter(d) { LibrarySheets.showShortcutManager(activity) }
                },
                Entry("Downloads", "${prefs.downloads().size} sandboxed files · HTTPS only", R.drawable.ic_download) {
                    openAfter(d) { LibrarySheets.showDownloads(activity) }
                },
                Entry("About", "Version, privacy promise, open-source credits", R.drawable.ic_openweb_logo) {
                    openAfter(d) { showAbout(activity) }
                }
            )
            entries.forEachIndexed { index, e ->
                Controls.addRow(ctx, content, Sheets.row(ctx, e.title, e.sub, e.icon, Sheets.chevron(ctx)) {
                    e.action()
                }, if (index == 0) 12 else 0)
                if (index < entries.lastIndex) content.addView(Sheets.divider(ctx))
            }
            val foot = Ui.centerText(ctx, "Zero telemetry · on-device storage only", 11.5f, p.hint, "medium")
            Controls.addRow(ctx, content, foot, 18)
        }
        activity.menuDialog = null
    }

    // ------------------------------------------------------------------ appearance

    fun showAppearance(activity: MainActivity) {
        val ctx = activity
        val p = PaletteManager.current(ctx)
        val prefs = Prefs.get(ctx)
        Sheets.show(activity, "Appearance") { content, d ->
            Controls.addSection(ctx, content, "Theme", first = true)
            val themeSeg = Controls.segmented(ctx, listOf("Light", "Dark", "AMOLED"), prefs.themeMode) { idx ->
                activity.setThemeMode(idx)
            }
            Controls.addRow(ctx, content, themeSeg, 2)
            val themeNote = Ui.text(
                ctx,
                "AMOLED uses pure #000000 black. Monochrome ink only — no colour accents.",
                12f, p.text2, "regular"
            )
            themeNote.setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, 8), Ui.dp(ctx, 6), Ui.dp(ctx, 2))
            Controls.addRow(ctx, content, themeNote)

            Controls.addSection(ctx, content, "Toolbar")
            Controls.addRow(ctx, content, Controls.toggleRow(
                ctx, "Address bar at bottom",
                "One-handed Via-style layout: address pill sits just above the toolbar",
                prefs.addressBarBottom
            ) {
                prefs.addressBarBottom = it
                activity.applyPrefsChanged(false)
            }, 2)

            Controls.addSection(ctx, content, "Home screen")
            Controls.addRow(ctx, content, Controls.toggleRow(
                ctx, "Show logo",
                "Display the Open Web glyph above the wordmark",
                prefs.logoVisible
            ) {
                prefs.logoVisible = it
                activity.homeView.refresh()
            }, 2)
            Controls.addRow(ctx, content, Controls.sliderRow(
                ctx, "Logo width", 48, 200, 4, prefs.logoWidthDp, { "${it}dp" }
            ) {
                prefs.logoWidthDp = it
                activity.homeView.refresh()
            })
            Controls.addRow(ctx, content, Controls.sliderRow(
                ctx, "Logo height", 48, 200, 4, prefs.logoHeightDp, { "${it}dp" }
            ) {
                prefs.logoHeightDp = it
                activity.homeView.refresh()
            })
            Controls.addRow(ctx, content, Controls.sliderRow(
                ctx, "Logo corner radius", 0, 48, 2, prefs.logoRadiusDp, { "${it}dp" }
            ) {
                prefs.logoRadiusDp = it
                activity.homeView.refresh()
            })

            Controls.addSection(ctx, content, "Wallpaper")
            val chooseWall = Sheets.row(
                ctx, "Choose wallpaper", "Pick an image from this device · stored in private app storage",
                R.drawable.ic_wallpaper, Sheets.chevron(ctx)
            ) {
                openAfter(d) { activity.pickWallpaper() }
            }
            Controls.addRow(ctx, content, chooseWall, 2)
            val resetWall = Sheets.row(
                ctx, "Remove wallpaper", "Return to the plain monochrome background",
                R.drawable.ic_close
            ) {
                activity.resetWallpaper()
            }
            Controls.addRow(ctx, content, resetWall)
            Controls.addRow(ctx, content, Sheets.divider(ctx), 4)
            Controls.addRow(ctx, content, Controls.sliderRow(
                ctx, "Wallpaper dim", 0, 80, 5, prefs.wallpaperDim, { "$it%" }
            ) {
                prefs.wallpaperDim = it
                activity.homeView.refresh()
            })
            Controls.addRow(ctx, content, Controls.sliderRow(
                ctx, "Wallpaper blur", 0, 25, 1, prefs.wallpaperBlur, { "$it" }
            ) {
                prefs.wallpaperBlur = it
                activity.homeView.refresh()
            })
            val blurNote = Ui.text(
                ctx,
                "Blur requires Android 12 or newer; older versions keep the image sharp and dim it instead.",
                11.5f, p.hint, "regular"
            )
            blurNote.setPadding(Ui.dp(ctx, 8), Ui.dp(ctx, 2), Ui.dp(ctx, 8), Ui.dp(ctx, 6))
            Controls.addRow(ctx, content, blurNote)

            Controls.addSection(ctx, content, "Tabs & favorites")
            Controls.addRow(ctx, content, Controls.toggleRow(
                ctx, "Tab grid view",
                "Show open tabs as cards in a two-column grid (off = list)",
                prefs.tabViewGrid
            ) {
                prefs.tabViewGrid = it
                Sheets.toast(ctx, if (it) "Tabs will open in grid view" else "Tabs will open in list view")
            }, 2)
            val manageFav = Sheets.row(
                ctx, "Manage favorites", "Add, edit, reorder or remove home screen shortcuts",
                R.drawable.ic_star, Sheets.chevron(ctx)
            ) {
                openAfter(d) { LibrarySheets.showShortcutManager(activity) }
            }
            Controls.addRow(ctx, content, manageFav)
        }
        activity.menuDialog = null
    }

    // ------------------------------------------------------------------ general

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

    fun showGeneral(activity: MainActivity) {
        val ctx = activity
        val p = PaletteManager.current(ctx)
        val prefs = Prefs.get(ctx)
        Sheets.show(activity, "General") { content, d ->
            Controls.addSection(ctx, content, "Layout & language", first = true)
            val orientationNames = listOf("Auto (follow system)", "Portrait", "Landscape")
            val orientRow = Sheets.row(
                ctx, "Screen orientation", "Current: ${orientationNames[prefs.orientation]}",
                R.drawable.ic_tabs, Sheets.chevron(ctx)
            ) {
                choose(
                    activity, d, "Screen orientation",
                    listOf(
                        orientationNames[0] to "Rotate with the device",
                        orientationNames[1] to "Lock portrait",
                        orientationNames[2] to "Lock landscape"
                    ),
                    prefs.orientation
                ) { idx ->
                    prefs.orientation = idx
                    activity.applyOrientation()
                    Sheets.toast(activity, "Orientation: ${orientationNames[idx]}")
                }
            }
            Controls.addRow(ctx, content, orientRow, 2)

            val langName = LANGUAGES.firstOrNull { it.second == prefs.appLanguage }?.first ?: "System default"
            val langRow = Sheets.row(
                ctx, "App language", "Current: $langName · app text uses the selected locale where available",
                R.drawable.ic_translate, Sheets.chevron(ctx)
            ) {
                choose(
                    activity, d, "App language",
                    LANGUAGES.map { it.first to if (it.second == "system") "Follow system setting" else it.second },
                    LANGUAGES.indexOfFirst { it.second == prefs.appLanguage }.coerceAtLeast(0)
                ) { idx ->
                    val tag = LANGUAGES[idx].second
                    prefs.appLanguage = tag
                    val locales = if (tag == "system") LocaleListCompat.getEmptyLocaleList()
                    else LocaleListCompat.forLanguageTags(tag)
                    AppCompatDelegate.setApplicationLocales(locales)
                    Sheets.toast(activity, if (tag == "system") "Language follows system" else "Language: ${LANGUAGES[idx].first}")
                }
            }
            Controls.addRow(ctx, content, langRow)

            Controls.addSection(ctx, content, "Reading & downloads")
            Controls.addRow(ctx, content, Controls.sliderRow(
                ctx, "Font / zoom", 50, 200, 5, prefs.fontZoom, { "$it%" }
            ) { value ->
                prefs.fontZoom = value
                activity.applySettingsToAllTabs(reload = false)
            }, 2)
            val downloadLocRow = Sheets.row(
                ctx, "Download location", "Exports go to /sdcard/Download/OpenWeb · files download into the private sandbox first",
                R.drawable.ic_download, Sheets.chevron(ctx)
            ) {
                openAfter(d) { LibrarySheets.showDownloads(activity) }
            }
            Controls.addRow(ctx, content, downloadLocRow)
            Controls.addRow(ctx, content, Controls.toggleRow(
                ctx, "Built-in download manager",
                "Locked on · HTTPS-only, executable file types refused, 512 MB limit, sandboxed files",
                checked = true,
                locked = true
            ))

            Controls.addSection(ctx, content, "Media & sharing")
            Controls.addRow(ctx, content, Controls.toggleRow(
                ctx, "External video player",
                "Open video links and video downloads in a separate installed player app",
                prefs.externalVideoPlayer
            ) {
                prefs.externalVideoPlayer = it
            }, 2)
            Controls.addRow(ctx, content, Controls.toggleRow(
                ctx, "System sharing",
                "Use the Android share sheet for Share. Off = copy the link to the clipboard instead",
                prefs.systemSharing
            ) {
                prefs.systemSharing = it
            })

            Controls.addSection(ctx, content, "Startup & tabs")
            Controls.addRow(ctx, content, Controls.toggleRow(
                ctx, "Restore tabs on startup",
                "Reopen normal HTTPS tabs from your last session. Incognito tabs are never restored",
                prefs.restoreTabs
            ) {
                prefs.restoreTabs = it
            }, 2)
            Controls.addRow(ctx, content, Controls.toggleRow(
                ctx, "Undo-close toast",
                "Show an interactive UNDO pill after closing a tab",
                prefs.undoCloseToast
            ) {
                prefs.undoCloseToast = it
            })

            Controls.addSection(ctx, content, "Data")
            Controls.addRow(ctx, content, Controls.toggleRow(
                ctx, "Clear data on exit",
                "Wipe cookies, cache, storage, history, network log and session when Open Web is closed",
                prefs.clearDataOnExit
            ) {
                prefs.clearDataOnExit = it
                Sheets.toast(ctx, if (it) "Data will be cleared when you exit Open Web" else "Data will be kept on this device")
            }, 2)
            val clearRow = Sheets.row(
                ctx, "Clear browsing data now", "Cookies, cache, site storage, history, open tabs and network log",
                R.drawable.ic_clear_data, danger = true
            ) {
                openAfter(d) { activity.confirmClearData() }
            }
            Controls.addRow(ctx, content, clearRow)

            Controls.addSection(ctx, content, "Gestures & shortcuts")
            val shortcutRow = Sheets.row(
                ctx, "Gestures & shortcuts", "Home screen tiles, quick search shortcuts and toolbar actions",
                R.drawable.ic_star, Sheets.chevron(ctx)
            ) {
                openAfter(d) { LibrarySheets.showShortcutManager(activity) }
            }
            Controls.addRow(ctx, content, shortcutRow, 2)

            Controls.addSection(ctx, content, "Bookmarks backup")
            val backupRow = Sheets.row(
                ctx, "Import / export bookmarks", "Back up as JSON or HTML, or import bookmarks from a file",
                R.drawable.ic_export, Sheets.chevron(ctx)
            ) {
                choose(
                    activity, d, "Bookmarks backup",
                    listOf(
                        "Export as JSON" to "Save a JSON backup via the system file picker",
                        "Export as HTML" to "Save a Netscape HTML bookmarks file",
                        "Import bookmarks" to "Read bookmarks from a JSON or HTML file"
                    ),
                    -1
                ) { idx ->
                    when (idx) {
                        0 -> activity.requestBookmarkExport("json")
                        1 -> activity.requestBookmarkExport("html")
                        2 -> activity.requestBookmarkImport()
                    }
                }
            }
            Controls.addRow(ctx, content, backupRow, 2)

            Controls.addSection(ctx, content, "Browser role")
            val defaultRow = Sheets.row(
                ctx, "Set Open Web as default browser", "Handles http(s) links from other apps · HTTPS-first always applies",
                R.drawable.ic_globe, Sheets.chevron(ctx)
            ) {
                activity.setDefaultBrowser()
            }
            Controls.addRow(ctx, content, defaultRow, 2)
        }
        activity.menuDialog = null
    }

    // ------------------------------------------------------------------ advanced

    fun showAdvanced(activity: MainActivity) {
        val ctx = activity
        val p = PaletteManager.current(ctx)
        val prefs = Prefs.get(ctx)
        Sheets.show(activity, "Advanced") { content, d ->
            Controls.addSection(ctx, content, "Page rendering", first = true)
            Controls.addRow(ctx, content, Controls.toggleRow(
                ctx, "Block images everywhere",
                "Hide images on all pages for faster, lighter browsing",
                prefs.blockImages
            ) {
                prefs.blockImages = it
                activity.applySettingsToAllTabs(reload = true)
                if (activity.activeTab?.home == true) activity.homeView.refresh()
                Sheets.toast(ctx, if (prefs.blockImages) "Images hidden on all pages" else "Images shown on all pages")
            }, 2)
            Controls.addRow(ctx, content, Controls.toggleRow(
                ctx, "Force pinch zoom",
                "Allow zoom controls on pages that disable zooming",
                prefs.forceZoom
            ) {
                prefs.forceZoom = it
                activity.applySettingsToAllTabs(reload = false)
            })
            val siteRow = Sheets.row(
                ctx, "Site configuration", "Per-site desktop mode, image blocking and JavaScript off",
                R.drawable.ic_settings, Sheets.chevron(ctx)
            ) {
                openAfter(d) { FeatureSheets.showSiteConfig(activity) }
            }
            Controls.addRow(ctx, content, siteRow)

            Controls.addSection(ctx, content, "Tooling")
            Controls.addRow(ctx, content, Controls.toggleRow(
                ctx, "Auto-show resource sniffer",
                "Surface sniffable media and documents when a page exposes them",
                prefs.snifferAutoShow
            ) {
                prefs.snifferAutoShow = it
            }, 2)
            val sniffRow = Sheets.row(
                ctx, "Resource sniffer", "Videos, audio, documents, images and archives seen this session",
                R.drawable.ic_sniffer, Sheets.chevron(ctx)
            ) {
                openAfter(d) { LibrarySheets.showSniffer(activity) }
            }
            Controls.addRow(ctx, content, sniffRow)
            val logRow = Sheets.row(
                ctx, "Network log", "Every request from this session with blocked trackers marked",
                R.drawable.ic_network, Sheets.chevron(ctx)
            ) {
                openAfter(d) { LibrarySheets.showNetworkLog(activity) }
            }
            Controls.addRow(ctx, content, logRow)
            val scriptsRow = Sheets.row(
                ctx, "Scripts manager", "${prefs.scripts().size} local user script${if (prefs.scripts().size == 1) "" else "s"} · run on HTTPS pages",
                R.drawable.ic_code, Sheets.chevron(ctx)
            ) {
                openAfter(d) { LibrarySheets.showScripts(activity) }
            }
            Controls.addRow(ctx, content, scriptsRow)

            Controls.addSection(ctx, content, "Back & links")
            Controls.addRow(ctx, content, Controls.toggleRow(
                ctx, "Disable predictive back",
                "Prefer classic back handling in Open Web; stored for devices that honor app opt-out",
                prefs.disablePredictiveBack
            ) {
                prefs.disablePredictiveBack = it
            }, 2)
            Controls.addRow(ctx, content, Controls.toggleRow(
                ctx, "Disable Custom Tabs",
                "Open Web never uses Custom Tabs — every link stays in its sandboxed in-app WebView",
                prefs.disableCustomTabs
            ) {
                prefs.disableCustomTabs = it
            })
        }
        activity.menuDialog = null
    }

    // ------------------------------------------------------------------ privacy & security

    fun showPrivacy(activity: MainActivity) {
        val ctx = activity
        val p = PaletteManager.current(ctx)
        val prefs = Prefs.get(ctx)
        Sheets.show(activity, "Privacy & security") { content, d ->
            val banner = Controls.infoCard(
                ctx,
                "Security is always on",
                "These protections are locked by design. No setting, website or file can weaken them. Open Web has zero telemetry, no analytics and no network calls except the pages you open.",
                R.drawable.ic_shield
            )
            Controls.addRow(ctx, content, banner, 4)

            Controls.addSection(ctx, content, "Locked-on protections")
            val lockedOn = listOf(
                "Block third-party cookies" to "Cross-site cookies are refused in every WebView, including incognito",
                "Block ads & trackers" to "On-device host blocklist · ${prefs.totalTrackers} requests blocked all-time",
                "HTTPS-first & no cleartext" to "http:// upgrades to https:// and cleartext traffic is blocked at platform level",
                "Block SSL certificate errors" to "Invalid or untrusted certificates cancel immediately",
                "Safe download sandbox" to "Downloads stay in app-private storage · executable file types refused",
                "Built-in download manager" to "HTTPS-only, size-capped at 512 MB, no external download managers"
            )
            lockedOn.forEachIndexed { index, (title, sub) ->
                Controls.addRow(ctx, content, Controls.toggleRow(ctx, title, sub, checked = true, locked = true), if (index == 0) 2 else 0)
                if (index < lockedOn.lastIndex) content.addView(Sheets.divider(ctx))
            }

            Controls.addSection(ctx, content, "Locked OFF")
            Controls.addRow(ctx, content, Controls.toggleRow(
                ctx, "Ignore SSL certificate warnings",
                "Permanently locked OFF. There is no bypass — not in settings, menus or hidden preferences.",
                checked = false,
                locked = true
            ), 2)

            Controls.addSection(ctx, content, "Telemetry")
            val telemetry = Controls.infoCard(
                ctx, null,
                "Zero telemetry: no crash reporting SDK, no analytics, no accounts, no sync, no advertising ID access. Bookmarks, history, saved pages, downloads and preferences never leave this device.",
                R.drawable.ic_lock
            )
            Controls.addRow(ctx, content, telemetry, 2)

            Controls.addSection(ctx, content, "Data controls")
            val clearRow = Sheets.row(
                ctx, "Clear browsing data", "Cookies, cache, storage, history, open tabs and network log",
                R.drawable.ic_clear_data, danger = true
            ) {
                openAfter(d) { activity.confirmClearData() }
            }
            Controls.addRow(ctx, content, clearRow, 2)
            val logRow = Sheets.row(
                ctx, "Tracker & network log", "${TrackerStats.sessionCount} blocked this session · view requests",
                R.drawable.ic_network, Sheets.chevron(ctx)
            ) {
                openAfter(d) { LibrarySheets.showNetworkLog(activity) }
            }
            Controls.addRow(ctx, content, logRow)
            val defaultRow = Sheets.row(
                ctx, "Set as default browser", "Open links from other apps with these protections",
                R.drawable.ic_globe, Sheets.chevron(ctx)
            ) {
                activity.setDefaultBrowser()
            }
            Controls.addRow(ctx, content, defaultRow)
        }
        activity.menuDialog = null
    }

    // ------------------------------------------------------------------ about

    fun showAbout(activity: MainActivity) {
        val ctx = activity
        val p = PaletteManager.current(ctx)
        val version = runCatching {
            activity.packageManager.getPackageInfo(activity.packageName, 0).versionName
        }.getOrNull() ?: "0.1"
        val prefs = Prefs.get(ctx)
        Sheets.show(activity, "About") { content, _ ->
            val header = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 18), Ui.dp(ctx, 12), Ui.dp(ctx, 10))
            }
            val logoBox = android.widget.FrameLayout(ctx).apply {
                background = Ui.round(ctx, 24f, p.surface2, p.line, 1f)
            }
            logoBox.addView(Ui.image(ctx, R.drawable.ic_openweb_logo, p.text, 34), android.widget.FrameLayout.LayoutParams(Ui.dp(ctx, 34), Ui.dp(ctx, 34), Gravity.CENTER))
            header.addView(logoBox, LinearLayout.LayoutParams(Ui.dp(ctx, 78), Ui.dp(ctx, 78)))
            header.addView(Ui.text(ctx, "Open Web", 22f, p.text, "extrabold"), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(ctx, 12) })
            header.addView(Ui.text(ctx, "Version $version", 12.5f, p.text2, "semibold"), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(ctx, 4) })
            header.addView(Ui.text(ctx, "Private by design. Yours to shape.", 12.5f, p.hint, "medium"), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(ctx, 6) })
            Controls.addRow(ctx, content, header, 0)

            Controls.addSection(ctx, content, "Privacy promise")
            Controls.addRow(ctx, content, Controls.infoCard(
                ctx, "Zero telemetry",
                "No analytics, no crash SDK, no accounts, no cloud sync, no ads. ${prefs.totalTrackers} tracker requests blocked on this install. Search engines: DuckDuckGo (default), Brave, Startpage, Google and any custom HTTPS engines you add.",
                R.drawable.ic_shield
            ), 2)

            Controls.addSection(ctx, content, "Security model")
            Controls.addRow(ctx, content, Controls.infoCard(
                ctx, "Locked protections",
                "Third-party cookies blocked · on-device ad/tracker blocklist · HTTPS-first with cleartext blocked · SSL errors always cancel · sandboxed downloads with executable types refused · ignore-SSL-warning permanently locked OFF.",
                R.drawable.ic_lock_filled
            ), 2)

            Controls.addSection(ctx, content, "Open-source credits")
            Controls.addRow(ctx, content, Controls.infoCard(
                ctx, "Libraries & assets",
                "Plus Jakarta Sans (SIL Open Font License). AndroidX, Material Components and ZXing Android Embedded (Apache 2.0). Micro-interaction concepts adapted from Uiverse.io community snippets (MIT): search underline, rotating night-mode switch, stroke checkbox, toggle switch, pixel page loader, morphing download button, diagonal-wipe new-tab button and saved-page preview card.",
                R.drawable.ic_code
            ), 2)
            val foot = Ui.centerText(ctx, "Made for a calmer, more private web.", 12f, p.hint, "medium")
            Controls.addRow(ctx, content, foot, 22)
        }
        activity.menuDialog = null
    }
}
