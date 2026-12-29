package com.manikantlab.openweb

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Color
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient.FileChooserParams
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.manikantlab.openweb.data.Bookmark
import com.manikantlab.openweb.data.DownloadRecord
import com.manikantlab.openweb.data.Downloads
import com.manikantlab.openweb.data.Prefs
import com.manikantlab.openweb.data.SavedPage
import com.manikantlab.openweb.data.Security
import com.manikantlab.openweb.data.TrackerStats
import com.manikantlab.openweb.ui.FeatureSheets
import com.manikantlab.openweb.ui.HomeView
import com.manikantlab.openweb.ui.MenuSheet
import com.manikantlab.openweb.ui.Palette
import com.manikantlab.openweb.ui.PaletteManager
import com.manikantlab.openweb.ui.Sheets
import com.manikantlab.openweb.ui.ThemeMode
import com.manikantlab.openweb.ui.Ui
import com.manikantlab.openweb.ui.widgets.AddressBarView
import com.manikantlab.openweb.ui.widgets.PageLoaderView
import java.io.File
import java.util.Locale

private typealias LayoutParams = FrameLayout.LayoutParams

/**
 * Open Web — private, hardened, deeply customizable Android browser.
 *
 * UI chrome lives in a single edge-to-edge vertical column. Tabs are real WebView instances that
 * live in [pageContainer]; every security guarantee is enforced inside [BrowserTab] / the custom
 * WebViewClient below and can never be weakened by a UI preference or theme.
 */
class MainActivity : AppCompatActivity() {

    internal lateinit var prefs: Prefs
    internal lateinit var palette: Palette

    internal lateinit var root: FrameLayout
    internal lateinit var column: LinearLayout
    internal lateinit var topSlot: FrameLayout
    internal lateinit var bottomSlot: FrameLayout
    internal lateinit var pageArea: FrameLayout
    internal lateinit var pageContainer: FrameLayout
    internal lateinit var dock: LinearLayout
    internal lateinit var homeView: HomeView
    internal lateinit var addressBar: AddressBarView
    internal lateinit var loader: PageLoaderView
    internal lateinit var loaderCard: FrameLayout
    internal lateinit var tabBadge: TextView
    internal lateinit var backButton: ImageButton
    internal lateinit var forwardButton: ImageButton
    internal lateinit var homeButton: ImageButton
    internal lateinit var findBar: LinearLayout
    internal lateinit var findInput: android.widget.EditText
    internal lateinit var findCount: TextView
    internal lateinit var fullscreenExit: TextView

    internal val tabs = mutableListOf<BrowserTab>()
    internal var activeIndex: Int = -1
    internal val activeTab: BrowserTab? get() = tabs.getOrNull(activeIndex)
    internal var fullscreen: Boolean = false
    internal var blocklist: Set<String> = emptySet()
    internal var menuDialog: BottomSheetDialog? = null
    internal var lastClosed: ClosedTab? = null

    internal var filePathCallback: ValueCallback<Array<Uri>>? = null
    internal var tts: android.speech.tts.TextToSpeech? = null
    internal var ttsReady: Boolean = false
    internal var pendingSpeechText: String? = null

    internal var overlayView: View? = null
    internal var overlayKind: String = ""
    internal var overlayBackHandler: (() -> Boolean)? = null

    data class DownloadUiState(val progress: Int, val state: Int, val message: String?)

    internal val downloadProgress = java.util.concurrent.ConcurrentHashMap<Long, DownloadUiState>()
    internal var downloadUiUpdater: (() -> Unit)? = null
    internal val sniffedUrls: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())

    data class ClosedTab(val url: String, val title: String, val incognito: Boolean)

    /** One browser tab = one isolated WebView + its own UA / incognito flags. */
    inner class BrowserTab(
        val id: String,
        val incognito: Boolean,
        var home: Boolean,
        var url: String,
        var title: String,
        val webView: android.webkit.WebView
    ) {
        var loading: Boolean = false
        var retryUrl: String? = null
        var retryTitle: String? = null
        var uaMode: Int = 0 // 0 = mobile, 1 = desktop, 2 = iPhone
        var lastHistoryUrl: String = ""
        var fromReader: Boolean = false

        fun host(): String = runCatching { Uri.parse(url).host }.getOrNull()?.lowercase(Locale.US) ?: ""
    }

    // ------------------------------------------------------------------ activity result launchers

    internal val wallpaperLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) handleWallpaperPicked(uri)
    }

    internal val exportJsonLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) writeBookmarkExport(uri, "json")
    }

    internal val exportHtmlLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { uri ->
        if (uri != null) writeBookmarkExport(uri, "html")
    }

    internal val importBookmarksLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importBookmarksFrom(uri)
    }

    private val fileChooserLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val cb = filePathCallback
        filePathCallback = null
        if (cb == null) return@registerForActivityResult
        val uris = mutableListOf<Uri>()
        val data = result.data
        if (data != null) {
            val clip = data.clipData
            if (clip != null) {
                for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let { uris.add(it) }
            } else {
                data.data?.let { uris.add(it) }
            }
        }
        cb.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
    }

    internal val qrLauncher = registerForActivityResult(ScanContract()) { result ->
        val contents = result.contents
        if (!contents.isNullOrBlank()) handleScanned(contents)
    }

    // ------------------------------------------------------------------ lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = Prefs.get(applicationContext)
        androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(PaletteManager.nightModeFor(prefs.themeMode))
        val startupLang = prefs.appLanguage
        val startupLocales = if (startupLang == "system" || startupLang.isBlank()) {
            androidx.core.os.LocaleListCompat.getEmptyLocaleList()
        } else {
            androidx.core.os.LocaleListCompat.forLanguageTags(startupLang)
        }
        if (androidx.appcompat.app.AppCompatDelegate.getApplicationLocales() != startupLocales) {
            androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(startupLocales)
        }
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        prefs = Prefs.get(this)
        palette = PaletteManager.current(this)
        blocklist = Security.loadBlocklist(this)

        root = buildUi()
        setContentView(root)

        // Android 15 edge-to-edge: pad the whole app surface by system bars (+ cutout / IME) so
        // the header / address bar and bottom toolbar can never sit under status or nav bars.
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(
                maxOf(bars.left, cutout.left),
                maxOf(bars.top, cutout.top),
                maxOf(bars.right, cutout.right),
                maxOf(bars.bottom, ime.bottom)
            )
            insets
        }
        ViewCompat.requestApplyInsets(root)

        applySystemBars()

        TrackerStats.onChange = {
            runOnUiThread { if (::homeView.isInitialized) homeView.updateTrackerBadge() }
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = handleBack()
        })
        applyOrientation()
        restoreOrCreateTabs()
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val data = intent?.data ?: return
        val raw = data.toString()
        if (raw.isBlank() || raw == "about:blank") return
        val url = Security.httpsUpgrade(raw)
        if (url.startsWith("https://", true)) {
            if (tabs.size == 1 && tabs[0].home && activeTab == tabs[0]) {
                navigateInActive(url)
            } else {
                openUrlNewTab(url)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        tabs.forEach { runCatching { it.webView.onResume() } }
        if (activeTab?.home == true) homeView.refresh()
        if (::homeView.isInitialized) homeView.updateTrackerBadge()
    }

    override fun onPause() {
        saveSession()
        tabs.forEach { runCatching { it.webView.onPause() } }
        super.onPause()
    }

    override fun onDestroy() {
        TrackerStats.onChange = null
        if (isFinishing) {
            if (prefs.clearDataOnExit) {
                clearBrowsingData(clearHistory = true, keepSession = false)
            }
            // Incognito tabs are never persisted and are wiped from memory with the task.
            lastClosed = null
        }
        runCatching { tts?.shutdown() }
        tts = null
        if (isFinishing && !prefs.clearDataOnExit) saveSession()
        tabs.forEach { runCatching { it.webView.stopLoading(); it.webView.destroy() } }
        super.onDestroy()
    }

    internal fun applySystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = palette.isLight
        controller.isAppearanceLightNavigationBars = palette.isLight
        window.decorView.setBackgroundColor(palette.bg)
    }

    internal fun applyOrientation() {
        requestedOrientation = when (prefs.orientation) {
            1 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            2 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // ------------------------------------------------------------------ UI construction

    private fun buildUi(): FrameLayout {
        val ctx = this
        val p = palette
        val rootView = FrameLayout(ctx).apply { setBackgroundColor(p.bg) }

        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(p.bg)
        }
        rootView.addView(col, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        column = col

        topSlot = FrameLayout(ctx)
        col.addView(topSlot, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // ---- page area: home, live web tabs, loader, find bar, fullscreen exit ----
        pageArea = FrameLayout(ctx).apply { setBackgroundColor(p.bg) }
        col.addView(pageArea, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        pageContainer = FrameLayout(ctx)
        pageArea.addView(pageContainer, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        homeView = HomeView(ctx)
        pageArea.addView(homeView, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        loader = PageLoaderView(ctx)
        loaderCard = FrameLayout(ctx).apply {
            background = Ui.round(ctx, 22f, p.surface, p.line, 1f)
            elevation = Ui.dp(ctx, 6).toFloat()
        }
        loaderCard.addView(loader, FrameLayout.LayoutParams(Ui.dp(ctx, 52), Ui.dp(ctx, 52), Gravity.CENTER))
        loaderCard.visibility = View.GONE
        pageArea.addView(loaderCard, FrameLayout.LayoutParams(Ui.dp(ctx, 74), Ui.dp(ctx, 74), Gravity.CENTER))

        // Find-in-page bar (hidden until used from the menu)
        findBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(ctx, 10), Ui.dp(ctx, 6), Ui.dp(ctx, 6), Ui.dp(ctx, 6))
            background = Ui.round(ctx, 26f, p.surface, p.line, 1f)
            elevation = Ui.dp(ctx, 8).toFloat()
            visibility = View.GONE
        }
        val findIcon = Ui.image(ctx, R.drawable.ic_find, p.text2, 18)
        findBar.addView(findIcon, LinearLayout.LayoutParams(Ui.dp(ctx, 18), Ui.dp(ctx, 18)).apply { marginStart = Ui.dp(ctx, 6) })
        findInput = android.widget.EditText(ctx).apply {
            hint = "Find in page"
            setHintTextColor(p.hint)
            setTextColor(p.text)
            textSize = 14.5f
            background = null
            isSingleLine = true
            setPadding(Ui.dp(ctx, 10), 0, Ui.dp(ctx, 6), 0)
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            Ui.font(this, "medium")
        }
        findBar.addView(findInput, LinearLayout.LayoutParams(0, Ui.dp(ctx, 42), 1f))
        findCount = Ui.text(ctx, "", 12f, p.text2, "semibold")
        findBar.addView(findCount, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = Ui.dp(ctx, 4)
        })
        val findPrev = Ui.iconButton(ctx, R.drawable.ic_chevron_up, p.text, 34, 18, Ui.selectableBg(ctx, true), 8)
        val findNext = Ui.iconButton(ctx, R.drawable.ic_chevron_down, p.text, 34, 18, Ui.selectableBg(ctx, true), 8)
        val findClose = Ui.iconButton(ctx, R.drawable.ic_close, p.text, 34, 18, Ui.selectableBg(ctx, true), 8)
        findPrev.contentDescription = "Previous match"
        findNext.contentDescription = "Next match"
        findClose.contentDescription = "Close find bar"
        findBar.addView(findPrev, LinearLayout.LayoutParams(Ui.dp(ctx, 34), Ui.dp(ctx, 34)))
        findBar.addView(findNext, LinearLayout.LayoutParams(Ui.dp(ctx, 34), Ui.dp(ctx, 34)))
        findBar.addView(findClose, LinearLayout.LayoutParams(Ui.dp(ctx, 34), Ui.dp(ctx, 34)))
        pageArea.addView(findBar, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP).apply {
            setMargins(Ui.dp(ctx, 12), Ui.dp(ctx, 10), Ui.dp(ctx, 12), 0)
        })
        findPrev.setOnClickListener { activeTab?.webView?.findNext(false) }
        findNext.setOnClickListener { activeTab?.webView?.findNext(true) }
        findClose.setOnClickListener { closeFindBar() }
        findInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                activeTab?.webView?.findNext(true); true
            } else false
        }
        findInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                val q = s?.toString().orEmpty()
                val wv = activeTab?.webView ?: return
                if (q.isEmpty()) {
                    wv.clearMatches()
                    findCount.text = ""
                } else {
                    wv.findAllAsync(q)
                }
            }
        })

        // Floating exit chip used only in fullscreen mode
        fullscreenExit = Ui.text(ctx, "Exit full screen", 12.5f, p.onAccent, "semibold")
        fullscreenExit.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 8), Ui.dp(ctx, 14), Ui.dp(ctx, 8))
        fullscreenExit.background = Ui.round(ctx, 18f, p.accent)
        fullscreenExit.elevation = Ui.dp(ctx, 8).toFloat()
        fullscreenExit.visibility = View.GONE
        fullscreenExit.setOnClickListener { exitFullscreen() }
        pageArea.addView(fullscreenExit, FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
            setMargins(0, Ui.dp(ctx, 14), Ui.dp(ctx, 14), 0)
        })

        // ---- address bar (single instance, moved between top and bottom slot) ----
        addressBar = AddressBarView(ctx)
        addressBar.onGo = { input -> navigateInput(input) }
        addressBar.onReload = { if (activeTab?.loading == true) activeTab?.webView?.stopLoading() else reloadActive() }
        addressBar.onFocusChanged = { focused -> if (focused) addressBar.editText.selectAll() }

        bottomSlot = FrameLayout(ctx)
        col.addView(bottomSlot, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // ---- bottom toolbar dock ----
        dock = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val line = View(ctx).apply { setBackgroundColor(p.line) }
        dock.addView(line, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 1))
        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(ctx, 8), Ui.dp(ctx, 6), Ui.dp(ctx, 8), Ui.dp(ctx, 6))
        }
        backButton = toolbarButton(R.drawable.ic_arrow_back, "Back") { goBack() }
        forwardButton = toolbarButton(R.drawable.ic_arrow_forward, "Forward") { goForward() }
        homeButton = toolbarButton(R.drawable.ic_home, "Home") { goHome() }

        val badgeWrap = FrameLayout(ctx).apply {
            isClickable = true
            background = Ui.selectableBg(ctx, true)
            contentDescription = "Tabs"
            setOnClickListener { showTabSwitcher() }
        }
        val badgeBox = FrameLayout(ctx).apply { background = Ui.round(ctx, 9f, p.surface2, p.line, 1.3f) }
        tabBadge = Ui.centerText(ctx, "1", 12f, p.text, "bold")
        badgeBox.addView(tabBadge, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        badgeWrap.addView(badgeBox, FrameLayout.LayoutParams(Ui.dp(ctx, 27), Ui.dp(ctx, 27), Gravity.CENTER))
        val menuButton = toolbarButton(R.drawable.ic_menu, "Menu") { MenuSheet.show(this, menuDialog) }

        listOf(backButton, forwardButton, homeButton, badgeWrap, menuButton).forEach { v ->
            bar.addView(v, LinearLayout.LayoutParams(0, Ui.dp(ctx, 46), 1f))
        }
        dock.addView(bar, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        col.addView(dock, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        placeAddressBar()
        setupHomeCallbacks()
        return rootView
    }

    private fun toolbarButton(iconRes: Int, description: String, onClick: () -> Unit): ImageButton {
        val b = ImageButton(this)
        b.setImageResource(iconRes)
        b.setColorFilter(palette.text, android.graphics.PorterDuff.Mode.SRC_IN)
        b.scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        b.background = Ui.selectableBg(this, true)
        val pad = Ui.dp(this, 11)
        b.setPadding(pad, pad, pad, pad)
        b.contentDescription = description
        b.setOnClickListener { onClick() }
        return b
    }

    internal fun placeAddressBar() {
        (addressBar.parent as? ViewGroup)?.removeView(addressBar)
        if (prefs.addressBarBottom) {
            bottomSlot.addView(addressBar, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(this, 46)).apply {
                setMargins(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 2))
            })
        } else {
            topSlot.addView(addressBar, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(this, 46)).apply {
                setMargins(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 4))
            })
        }
    }

    private fun setupHomeCallbacks() {
        homeView.onSearch = { query -> navigateInput(query) }
        homeView.onShortcut = { sc -> navigateInput(sc.url) }
        homeView.onEditShortcut = { index -> editShortcutDialog(index) }
        homeView.onAddShortcut = { editShortcutDialog(-1) }
        homeView.onEditShortcuts = { com.manikantlab.openweb.ui.FeatureSheets.showShortcutManager(this) }
        homeView.onSavedPage = { page -> openSavedPage(page) }
        homeView.onSavedPageStar = { page ->
            prefs.updateSavedPage(page.copy(starred = !page.starred))
            homeView.refresh()
        }
        homeView.onSavedPageLong = { page ->
            Sheets.confirmDialog(
                this, "Delete saved page?",
                "\"${page.title}\" will be removed from offline storage. This cannot be undone.",
                positiveLabel = "Delete", danger = true
            ) {
                prefs.deleteSavedPage(page.id)
                runCatching { File(com.manikantlab.openweb.data.LocalPages.savedDir(this), "${page.id}.html").delete() }
                homeView.refresh()
            }
        }
        homeView.onSeeAllSaved = { com.manikantlab.openweb.ui.FeatureSheets.showSavedPages(this) }
        homeView.onTrackerBadge = { com.manikantlab.openweb.ui.FeatureSheets.showNetworkLog(this) }
    }

    // ------------------------------------------------------------------ tabs & WebView engine

    private fun isLocalUrl(url: String): Boolean {
        val host = runCatching { Uri.parse(url).host }.getOrNull()?.lowercase(Locale.US)
        return host == Security.LOCAL_HOST
    }

    private fun siteConfigFor(url: String) = prefs.siteConfig(runCatching { Uri.parse(url).host }.getOrNull()?.lowercase(Locale.US) ?: "")

    internal fun createTab(
        incognito: Boolean = false,
        url: String? = null,
        activate: Boolean = true,
        titleOpt: String? = null,
        localLoadUrl: String? = null,
        readerMode: Boolean = false
    ): BrowserTab {
        if (tabs.size >= 20) {
            Sheets.toast(this, "Tab limit reached (20). Close a tab first.")
            val existing = activeTab ?: tabs.first()
            if (activate) switchTo(tabs.indexOf(existing))
            return existing
        }
        val wv = android.webkit.WebView(this)
        wv.setBackgroundColor(palette.bg)
        wv.visibility = View.GONE
        wv.layoutParams = FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        pageContainer.addView(wv)
        val finalUrl = url ?: ""
        val home = url == null
        val tab = BrowserTab(
            id = Prefs.makeId("tab"),
            incognito = incognito,
            home = home,
            url = finalUrl,
            title = titleOpt ?: if (home) "New tab" else Security.hostOf(finalUrl),
            webView = wv
        )
        tab.fromReader = readerMode
        configureTab(tab)
        tabs.add(tab)
        if (activate) {
            activeIndex = tabs.lastIndex
            updateActiveChrome()
            if (home) homeView.refresh()
        }
        val toLoad = localLoadUrl ?: url
        if (toLoad != null) {
            tab.loading = true
            tab.webView.loadUrl(Security.httpsUpgrade(toLoad))
            if (tab === activeTab) {
                addressBar.setUrl(tab.url)
                syncLoading()
                updateNav()
            }
        }
        updateTabBadge()
        saveSession()
        return tab
    }

    @SuppressLint("SetJavaScriptEnabled")
    internal fun applyTabSettings(tab: BrowserTab) {
        val wv = tab.webView
        val s = wv.settings
        val site = siteConfigFor(tab.url)
        val desktop = site?.desktop == true || tab.uaMode == 1
        s.javaScriptEnabled = site?.disableJs != true
        s.domStorageEnabled = true
        s.databaseEnabled = true
        s.allowFileAccess = false
        s.allowContentAccess = false
        @Suppress("DEPRECATION")
        runCatching {
            s.allowFileAccessFromFileURLs = false
            s.allowUniversalAccessFromFileURLs = false
        }
        s.javaScriptCanOpenWindowsAutomatically = false
        s.setSupportMultipleWindows(false)
        s.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
        s.loadsImagesAutomatically = !(prefs.blockImages || site?.blockImages == true)
        s.blockNetworkImage = prefs.blockImages || site?.blockImages == true
        s.setSupportZoom(true)
        s.builtInZoomControls = prefs.forceZoom
        s.displayZoomControls = false
        s.useWideViewPort = true
        s.loadWithOverviewMode = true
        s.textZoom = prefs.fontZoom
        s.mediaPlaybackRequiresUserGesture = true
        s.setGeolocationEnabled(false)
        if (Build.VERSION.SDK_INT >= 26) s.safeBrowsingEnabled = true
        val ua = when {
            tab.uaMode == 2 -> Security.IPHONE_UA
            desktop -> Security.DESKTOP_UA
            else -> Security.MOBILE_UA
        }
        s.userAgentString = ua
        // Hardened cookie policy: third-party cookies are never accepted on any WebView.
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(wv, false)
    }

    internal fun applySettingsToAllTabs(reload: Boolean = false) {
        tabs.forEach { tab ->
            applyTabSettings(tab)
            if (reload && !tab.home) tab.webView.reload()
        }
    }

    private fun configureTab(tab: BrowserTab) {
        val wv = tab.webView
        applyTabSettings(tab)

        wv.webViewClient = object : android.webkit.WebViewClient() {
            override fun shouldOverrideUrlLoading(view: android.webkit.WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                val req = request ?: return false
                val uri = req.url ?: return false
                return handleNavigation(tab, uri, req.isForMainFrame)
            }

            @Suppress("DEPRECATION")
            override fun shouldOverrideUrlLoading(view: android.webkit.WebView?, url: String?): Boolean {
                if (url == null) return false
                return handleNavigation(tab, Uri.parse(url), true)
            }

            override fun shouldInterceptRequest(view: android.webkit.WebView?, request: android.webkit.WebResourceRequest?): android.webkit.WebResourceResponse? {
                return interceptRequest(tab, request)
            }

            override fun onPageStarted(view: android.webkit.WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                val startedUrl = url ?: return
                val local = isLocalUrl(startedUrl)
                if (!local) {
                    tab.url = Security.httpsUpgrade(startedUrl)
                    tab.retryUrl = null
                    tab.retryTitle = null
                    tab.fromReader = false
                    tab.lastHistoryUrl = ""
                }
                tab.home = false
                tab.loading = true
                if (tab === activeTab) {
                    addressBar.setUrl(tab.url)
                    updateActiveChrome()
                    syncLoading()
                    updateNav()
                }
            }

            override fun onPageFinished(view: android.webkit.WebView?, url: String?) {
                tab.loading = false
                val pageTitle = view?.title
                if (!pageTitle.isNullOrBlank()) tab.title = pageTitle
                if (tab.title.isBlank()) tab.title = Security.hostOf(tab.url)
                if (tab === activeTab) {
                    syncLoading()
                    updateNav()
                    if (!tab.home) addressBar.setUrl(tab.url)
                }
                recordHistory(tab, url)
                if (tab === activeTab && url != null && !isLocalUrl(url)) injectUserScripts(tab)
                saveSession()
            }

            override fun onReceivedTitle(view: android.webkit.WebView?, title: String?) {
                if (!title.isNullOrBlank() && tab.title != title) {
                    tab.title = title
                }
            }

            override fun onReceivedError(view: android.webkit.WebView?, request: android.webkit.WebResourceRequest?, error: android.webkit.WebResourceError?) {
                val req = request ?: return
                if (!req.isForMainFrame) return
                val failedUrl = req.url?.toString() ?: return
                if (isLocalUrl(failedUrl)) return
                if (error?.errorCode == android.webkit.WebViewClient.ERROR_CANCELED) return
                tab.loading = false
                tab.retryUrl = failedUrl
                tab.retryTitle = tab.title
                val msg = error?.description?.toString()?.take(160) ?: "The page could not be loaded."
                loadErrorPage(tab, "Connection error", "This page could not be loaded", msg, failedUrl, failedUrl)
            }

            override fun onReceivedSslError(view: android.webkit.WebView?, handler: android.webkit.SslErrorHandler?, error: android.net.http.SslError?) {
                // Non-negotiable: every TLS certificate error is cancelled, with no UI override.
                handler?.cancel()
                val badUrl = error?.url ?: tab.url
                if (!isLocalUrl(badUrl) && (tab.home.not()) && tab.retryUrl == null) {
                    tab.loading = false
                    tab.retryUrl = null
                    loadErrorPage(
                        tab, "TLS blocked", "Connection is not secure",
                        "Open Web cancelled this connection because the site's SSL/TLS certificate is invalid or untrusted. Certificate warnings can never be ignored.",
                        badUrl, null
                    )
                }
            }

            override fun onRenderProcessGone(view: android.webkit.WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    val idx = tabs.indexOfFirst { it === tab }
                    if (idx >= 0) {
                        Sheets.toast(this@MainActivity, "The page renderer stopped. Tab closed.")
                        closeTab(idx, allowUndo = false)
                    }
                }
                return true
            }
        }

        wv.webChromeClient = object : android.webkit.WebChromeClient() {
            override fun onProgressChanged(view: android.webkit.WebView?, newProgress: Int) {
                if (tab === activeTab) {
                    addressBar.setLoading(tab.loading && newProgress < 100)
                    if (newProgress >= 100 && !tab.loading) syncLoading()
                }
            }

            override fun onReceivedTitle(view: android.webkit.WebView?, title: String?) {
                if (!title.isNullOrBlank() && tab.title != title) tab.title = title
            }

            override fun onPermissionRequest(request: android.webkit.PermissionRequest?) {
                // Web pages can never silently access camera, microphone or protected media.
                request?.deny()
            }

            override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: android.webkit.GeolocationPermissions.Callback?) {
                callback?.invoke(origin, false, false)
            }

            override fun onShowFileChooser(
                webView: android.webkit.WebView?,
                filePathCallbackParam: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                filePathCallback?.onReceiveValue(null)
                filePathCallback = filePathCallbackParam
                return try {
                    val intent = fileChooserParams?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                    }
                    fileChooserLauncher.launch(intent)
                    true
                } catch (t: Throwable) {
                    filePathCallback?.onReceiveValue(null)
                    filePathCallback = null
                    false
                }
            }

            override fun onCreateWindow(view: android.webkit.WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message?): Boolean {
                return false
            }
        }

        wv.setDownloadListener { url, _, contentDisposition, mimetype, contentLength ->
            handleDownload(url, contentDisposition, mimetype, contentLength)
        }
        wv.setOnLongClickListener {
            // Long-press on a page is intentionally left to the web page; text selection stays native.
            false
        }
        wv.setFindListener { activeMatchOrdinal, numberOfMatches, _ ->
            if (tab === activeTab) {
                findCount.text = if (numberOfMatches > 0) "${activeMatchOrdinal + 1}/$numberOfMatches" else "0"
            }
        }
    }

    private fun handleNavigation(tab: BrowserTab, uri: Uri, mainFrame: Boolean): Boolean {
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return true
        if (scheme == "https" || scheme == "http") {
            if (uri.host?.lowercase(Locale.US) == Security.LOCAL_HOST) return false
            if (scheme == "http") {
                if (mainFrame) {
                    val upgraded = Security.httpsUpgrade(uri.toString())
                    tab.webView.loadUrl(upgraded)
                }
                // Cleartext sub-frames / resources are blocked outright.
                return true
            }
            val text = uri.toString()
            if (mainFrame && prefs.externalVideoPlayer && Security.isVideoUrl(text)) {
                openExternalUrl(text, "video/*")
                return true
            }
            return false
        }
        if (scheme == "about") {
            return uri.toString() != "about:blank"
        }
        if (scheme == "file" || scheme == "content" || scheme == "javascript" || scheme == "data" || scheme == "blob" || scheme == "filesystem") {
            return true
        }
        launchExternalScheme(uri)
        return true
    }

    internal fun openExternalUrl(url: String, mime: String? = null) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        if (mime != null) intent.setDataAndType(Uri.parse(url), mime)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Sheets.toast(this, "No app can open this link")
        } catch (t: Throwable) {
            Sheets.toast(this, "Could not open external app")
        }
    }

    private fun launchExternalScheme(uri: Uri) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        } catch (t: Throwable) {
            Sheets.toast(this, "No app can handle ${uri.scheme} links")
        }
    }

    private fun interceptRequest(tab: BrowserTab, request: android.webkit.WebResourceRequest?): android.webkit.WebResourceResponse? {
        val req = request ?: return null
        val uri = req.url ?: return null
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return Security.noContent()
        val host = uri.host?.lowercase(Locale.US) ?: return null
        if (scheme == "https" && host == Security.LOCAL_HOST) {
            return com.manikantlab.openweb.data.LocalPages.response(applicationContext, uri)
        }
        // HTTPS-first + no cleartext: WebView network security config already forbids http, this
        // makes the block explicit and consistent for every subresource.
        if (scheme != "https") return Security.noContent()

        if (Security.isBlocked(host, blocklist)) {
            TrackerStats.record(applicationContext, host, uri.toString())
            runOnUiThread { if (::homeView.isInitialized) homeView.updateTrackerBadge() }
            return Security.noContent()
        }

        val url = uri.toString()
        val site = siteConfigFor(tab.url)
        val hideImages = !req.isForMainFrame && (prefs.blockImages || site?.blockImages == true) && (
            Security.isImageUrl(url) ||
                req.requestHeaders?.entries?.any { (k, v) -> k.equals("Accept", true) && v.startsWith("image/", true) } == true
            )
        if (hideImages) return Security.noContent()

        com.manikantlab.openweb.data.NetworkLog.recordRequest(url, req.isForMainFrame)
        if (com.manikantlab.openweb.data.Sniffer.sniffable(url)) {
            runOnUiThread {
                if (!sniffedUrls.contains(url)) {
                    sniffedUrls.add(url)
                    if (sniffedUrls.size > 100) runCatching { sniffedUrls.removeAt(0) }
                }
            }
        }
        return null
    }

    internal fun injectUserScripts(tab: BrowserTab) {
        prefs.scripts().filter { it.enabled && it.code.isNotBlank() }.forEach { script ->
            runCatching { tab.webView.evaluateJavascript(script.code, null) }
        }
    }

    private fun loadErrorPage(tab: BrowserTab, tag: String, title: String, message: String, url: String?, retryHref: String?) {
        val local = com.manikantlab.openweb.data.LocalPages.errorUrl(tag, title, message, url, retryHref)
        tab.home = false
        tab.loading = true
        tab.webView.loadUrl(local)
        if (tab === activeTab) {
            addressBar.setUrl(tab.url)
            updateActiveChrome()
            syncLoading()
        }
    }

    private fun recordHistory(tab: BrowserTab, finishedUrl: String?) {
        if (tab.incognito) return
        val u = tab.url
        if (!u.startsWith("https://", true) || isLocalUrl(u) || isLocalUrl(finishedUrl ?: "")) return
        if (tab.lastHistoryUrl == u) return
        tab.lastHistoryUrl = u
        prefs.addHistory(com.manikantlab.openweb.data.HistoryEntry(tab.title.ifBlank { Security.hostOf(u) }, u, System.currentTimeMillis()))
    }

    // ------------------------------------------------------------------ navigation helpers

    internal fun navigateInput(input: String) {
        val query = input.trim()
        if (query.isEmpty()) return
        val resolved = Security.resolveInput(prefs, query)
        navigateInActive(resolved)
    }

    internal fun navigateInActive(rawUrl: String) {
        val tab = activeTab ?: createTab()
        val secure = Security.httpsUpgrade(rawUrl.trim())
        if (!secure.startsWith("https://", true)) {
            Sheets.toast(this, "Only secure HTTPS pages can be opened")
            return
        }
        tab.home = false
        tab.retryUrl = null
        tab.retryTitle = null
        tab.fromReader = false
        tab.url = secure
        tab.title = Security.hostOf(secure)
        tab.loading = true
        closeFindBar()
        updateActiveChrome()
        addressBar.setUrl(secure)
        tab.webView.loadUrl(secure)
    }

    internal fun openUrlNewTab(url: String, incognito: Boolean = false) {
        val secure = Security.httpsUpgrade(url.trim())
        if (!secure.startsWith("https://", true)) {
            Sheets.toast(this, "Blocked non-HTTPS URL")
            return
        }
        createTab(incognito = incognito, url = secure, activate = true)
    }

    internal fun openLocalNewTab(localUrl: String, displayUrl: String, title: String, reader: Boolean = false) {
        createTab(incognito = activeTab?.incognito ?: false, url = displayUrl, activate = true, titleOpt = title, localLoadUrl = localUrl, readerMode = reader)
    }

    internal fun openSavedPage(page: SavedPage) {
        val tab = activeTab ?: createTab(activate = true)
        val local = com.manikantlab.openweb.data.LocalPages.savedUrl(page.id)
        tab.home = false
        tab.fromReader = false
        tab.retryUrl = null
        tab.retryTitle = null
        tab.url = page.url.ifBlank { "https://${Security.LOCAL_HOST}/saved/${page.id}.html" }
        tab.title = page.title.ifBlank { "Saved page" }
        tab.loading = true
        updateActiveChrome()
        addressBar.setUrl(tab.url)
        tab.webView.loadUrl(local)
    }

    internal fun openReaderInTab(tab: BrowserTab, localUrl: String) {
        tab.loading = true
        tab.fromReader = true
        tab.webView.loadUrl(localUrl)
        updateActiveChrome()
        syncLoading()
    }

    internal fun reloadActive() {
        val tab = activeTab ?: return
        if (tab.home) return
        applyTabSettings(tab)
        val retry = tab.retryUrl
        if (retry != null) {
            tab.retryUrl = null
            tab.loading = true
            tab.webView.loadUrl(Security.httpsUpgrade(retry))
        } else {
            tab.webView.reload()
        }
    }

    internal fun goBack() {
        val tab = activeTab ?: return
        if (tab.home) return
        if (tab.webView.canGoBack()) tab.webView.goBack()
    }

    internal fun goForward() {
        val tab = activeTab ?: return
        if (!tab.home && tab.webView.canGoForward()) tab.webView.goForward()
    }

    internal fun goHome() {
        val cur = activeTab
        if (cur?.home == true) {
            homeView.refresh()
            return
        }
        val existing = tabs.indexOfFirst { it.home }
        if (existing >= 0) switchTo(existing) else createTab(incognito = cur?.incognito ?: false, activate = true)
    }

    internal fun switchTo(index: Int) {
        if (index !in tabs.indices) return
        closeFindBar()
        activeIndex = index
        val tab = tabs[index]
        if (tab.home) homeView.refresh() else addressBar.setUrl(tab.url)
        updateActiveChrome()
    }

    internal fun closeTab(index: Int, allowUndo: Boolean = true) {
        val tab = tabs.getOrNull(index) ?: return
        val wasActive = index == activeIndex
        val undoAllowed = allowUndo && prefs.undoCloseToast
        if (undoAllowed) {
            lastClosed = ClosedTab(tab.url, tab.title, tab.incognito)
        } else {
            lastClosed = null
        }
        tabs.removeAt(index)
        pageContainer.removeView(tab.webView)
        runCatching { tab.webView.stopLoading() }
        runCatching { tab.webView.destroy() }
        if (tabs.isEmpty()) {
            activeIndex = -1
            createTab(incognito = false, activate = true)
        } else {
            if (wasActive) {
                activeIndex = index.coerceAtMost(tabs.lastIndex)
            } else if (index < activeIndex) {
                activeIndex -= 1
            }
            updateActiveChrome()
            activeTab?.takeIf { it.home }?.let { homeView.refresh() }
        }
        saveSession()
        if (overlayKind == "tabs" && overlayView != null) FeatureSheets.showTabs(this)
        if (undoAllowed && lastClosed?.url?.startsWith("https://") == true) showUndoToast()
    }

    internal fun closeAllTabsAndGoHome() {
        val copy = tabs.toList()
        tabs.clear()
        copy.forEach {
            pageContainer.removeView(it.webView)
            runCatching { it.webView.stopLoading() }
            runCatching { it.webView.destroy() }
        }
        activeIndex = -1
        lastClosed = null
        createTab(activate = true)
    }

    private fun showUndoToast() {
        val closed = lastClosed ?: return
        val p = palette
        val wrap = FrameLayout(this)
        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(this@MainActivity, 16), Ui.dp(this@MainActivity, 11), Ui.dp(this@MainActivity, 8), Ui.dp(this@MainActivity, 11))
            background = Ui.round(this@MainActivity, 24f, p.accent)
            elevation = Ui.dp(this@MainActivity, 10).toFloat()
        }
        val msg = Ui.text(this, "Tab closed", 13.5f, p.onAccent, "semibold")
        pill.addView(msg)
        val undo = Ui.text(this, "UNDO", 13.5f, p.onAccent, "bold")
        undo.setPadding(Ui.dp(this, 16), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6))
        undo.isClickable = true
        undo.setOnClickListener {
            root.removeView(wrap)
            val info = lastClosed
            lastClosed = null
            if (info != null) {
                if (info.url.startsWith("https://")) createTab(incognito = info.incognito, url = info.url, activate = true, titleOpt = info.title)
                else createTab(incognito = info.incognito, activate = true)
            }
        }
        pill.addView(undo)
        wrap.addView(pill, FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        root.addView(wrap, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = Ui.dp(this, 84)
        })
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ runCatching { root.removeView(wrap) } }, 4200L)
    }

    internal fun updateTabBadge() {
        if (::tabBadge.isInitialized) tabBadge.text = tabs.size.coerceAtMost(99).toString()
    }

    internal fun updateActiveChrome() {
        val tab = activeTab
        val onHome = tab == null || tab.home
        tabs.forEach { it.webView.visibility = if (it === tab && !it.home) View.VISIBLE else View.GONE }
        homeView.visibility = if (onHome) View.VISIBLE else View.GONE
        val chromeGone = fullscreen || onHome
        topSlot.visibility = if (!chromeGone && !prefs.addressBarBottom) View.VISIBLE else View.GONE
        bottomSlot.visibility = if (!chromeGone && prefs.addressBarBottom) View.VISIBLE else View.GONE
        dock.visibility = if (fullscreen) View.GONE else View.VISIBLE
        if (!onHome && tab != null) {
            addressBar.setHomeMode(false)
            addressBar.setUrl(tab.url)
            addressBar.setLoading(tab.loading)
        } else {
            addressBar.setHomeMode(true)
            addressBar.setLoading(false)
        }
        updateTabBadge()
        updateNav()
        syncLoading()
    }

    internal fun updateNav() {
        val tab = activeTab
        val canBack = tab != null && !tab.home && tab.webView.canGoBack()
        val canFwd = tab != null && !tab.home && tab.webView.canGoForward()
        backButton.isEnabled = canBack
        backButton.alpha = if (canBack) 1f else 0.28f
        forwardButton.isEnabled = canFwd
        forwardButton.alpha = if (canFwd) 1f else 0.28f
        homeButton.isEnabled = true
        homeButton.alpha = 1f
    }

    internal fun syncLoading() {
        val show = activeTab?.loading == true && activeTab?.home == false && !fullscreen
        if (show) {
            loaderCard.visibility = View.VISIBLE
            if (!loader.running) loader.start()
        } else {
            loaderCard.visibility = View.GONE
            if (loader.running) loader.stop()
        }
    }

    // ------------------------------------------------------------------ find, fullscreen, back

    internal fun openFindBar() {
        val tab = activeTab
        if (tab == null || tab.home) {
            Sheets.toast(this, "Open a page to find text in it")
            return
        }
        findBar.visibility = View.VISIBLE
        findInput.requestFocus()
        findInput.selectAll()
        Ui.showKeyboard(findInput)
    }

    internal fun closeFindBar() {
        if (!::findBar.isInitialized) return
        if (findBar.visibility != View.VISIBLE) return
        findBar.visibility = View.GONE
        findInput.setText("")
        findCount.text = ""
        activeTab?.webView?.clearMatches()
        Ui.hideKeyboard(findInput)
    }

    internal fun enterFullscreen() {
        fullscreen = true
        fullscreenExit.visibility = View.VISIBLE
        WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.systemBars())
        updateActiveChrome()
    }

    internal fun exitFullscreen() {
        fullscreen = false
        fullscreenExit.visibility = View.GONE
        WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
        updateActiveChrome()
        ViewCompat.requestApplyInsets(root)
    }

    internal fun toggleFullscreen() {
        if (fullscreen) exitFullscreen() else enterFullscreen()
    }

    private fun handleBack() {
        if (overlayView != null) {
            val handled = overlayBackHandler?.invoke() ?: false
            if (!handled) closeOverlay()
            return
        }
        if (fullscreen) {
            exitFullscreen()
            return
        }
        if (findBar.visibility == View.VISIBLE) {
            closeFindBar()
            return
        }
        val tab = activeTab
        if (tab != null && !tab.home && tab.webView.canGoBack()) {
            tab.webView.goBack()
            return
        }
        if (tabs.size > 1) {
            closeTab(activeIndex, allowUndo = true)
            return
        }
        if (tab != null && !tab.home) {
            // Last tab with no history: return to its home surface, then back exits.
            runCatching { tab.webView.stopLoading() }
            tab.home = true
            tab.url = ""
            tab.title = "New tab"
            tab.loading = false
            tab.retryUrl = null
            updateActiveChrome()
            homeView.refresh()
            return
        }
        finish()
    }

    // ------------------------------------------------------------------ theme, prefs & session

    internal fun setThemeMode(mode: Int) {
        val m = mode.coerceIn(0, 2)
        if (prefs.themeMode == m) return
        if (m != ThemeMode.LIGHT) prefs.lastDarkMode = if (m == ThemeMode.AMOLED) 2 else 1
        prefs.themeMode = m
        androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(PaletteManager.nightModeFor(m))
        saveSession(force = true)
        prefs.sp.edit().putBoolean("theme_snapshot", true).commit()
        recreate()
    }

    internal fun toggleNightMode() {
        if (prefs.themeMode == ThemeMode.LIGHT) setThemeMode(prefs.lastDarkMode) else setThemeMode(ThemeMode.LIGHT)
    }

    internal fun applyPrefsChanged(reloadPages: Boolean = false) {
        applyOrientation()
        applySystemBars()
        placeAddressBar()
        if (reloadPages) applySettingsToAllTabs(reload = true) else applySettingsToAllTabs(reload = false)
        updateActiveChrome()
        if (activeTab?.home == true) homeView.refresh()
    }

    internal fun saveSession(force: Boolean = false) {
        if (!force && !prefs.restoreTabs) return
        val list = tabs.filter { tab ->
            !tab.incognito && !tab.home && tab.url.startsWith("https://", true) &&
                (!isLocalUrl(tab.url) || tab.url.contains("/saved/"))
        }.map { com.manikantlab.openweb.data.SavedTab(it.url, it.title) }
        prefs.saveSavedTabs(list)
    }

    private fun restoreOrCreateTabs() {
        val forceSnapshot = prefs.sp.getBoolean("theme_snapshot", false)
        if (forceSnapshot) prefs.sp.edit().remove("theme_snapshot").apply()
        val saved = if (forceSnapshot || prefs.restoreTabs) prefs.savedTabs() else emptyList()
        val valid = saved.filter { it.url.startsWith("https://", true) && (!isLocalUrl(it.url) || it.url.contains("/saved/")) }.take(10)
        if (valid.isNotEmpty()) {
            valid.forEach { s ->
                val local = isLocalUrl(s.url) && s.url.contains("/saved/")
                createTab(
                    incognito = false,
                    url = s.url,
                    activate = false,
                    titleOpt = s.title,
                    localLoadUrl = if (local) s.url else null
                )
            }
            activeIndex = tabs.lastIndex
            updateActiveChrome()
        } else {
            createTab(activate = true)
        }
    }

    internal fun clearBrowsingData(clearHistory: Boolean, keepSession: Boolean = false) {
        runCatching { CookieManager.getInstance().removeAllCookies(null) }
        runCatching { CookieManager.getInstance().flush() }
        runCatching { android.webkit.WebStorage.getInstance().deleteAllData() }
        runCatching {
            val db = android.webkit.WebViewDatabase.getInstance(this)
            db.clearFormData()
            db.clearHttpAuthUsernamePassword()
        }
        tabs.forEach { tab ->
            runCatching {
                tab.webView.clearCache(true)
                tab.webView.clearHistory()
                tab.webView.clearFormData()
                tab.webView.clearSslPreferences()
            }
        }
        if (clearHistory) prefs.clearHistory()
        com.manikantlab.openweb.data.NetworkLog.clear()
        TrackerStats.resetSession()
        if (!keepSession) prefs.saveSavedTabs(emptyList())
        // Re-assert the hardened cookie policy after the wipe.
        tabs.forEach { CookieManager.getInstance().setAcceptThirdPartyCookies(it.webView, false) }
        homeView.updateTrackerBadge()
    }

    // ------------------------------------------------------------------ overlay host

    internal fun showOverlay(view: View, kind: String, onBack: (() -> Boolean)? = null) {
        closeOverlay()
        overlayView = view
        overlayKind = kind
        overlayBackHandler = onBack
        view.setBackgroundColor(palette.bg)
        view.isClickable = true
        root.addView(view, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        view.alpha = 0f
        view.translationY = Ui.dp(this, 14).toFloat()
        view.animate().alpha(1f).translationY(0f).setDuration(200L).start()
    }

    internal fun closeOverlay() {
        val v = overlayView
        overlayView = null
        overlayKind = ""
        overlayBackHandler = null
        downloadUiUpdater = null
        if (v != null) runCatching { root.removeView(v) }
    }

    // ------------------------------------------------------------------ text to speech

    internal fun speakText(text: String) {
        val clean = text.trim().replace(Regex("\\s+"), " ").take(4500)
        if (clean.isEmpty()) {
            Sheets.toast(this, "Nothing to read on this page")
            return
        }
        if (ttsReady) {
            speakNow(clean)
            Sheets.toast(this, "Reading aloud")
            return
        }
        pendingSpeechText = clean
        if (tts != null) return
        tts = android.speech.tts.TextToSpeech(this) { status ->
            runOnUiThread {
                ttsReady = status == android.speech.tts.TextToSpeech.SUCCESS
                if (ttsReady) {
                    runCatching { tts?.language = Locale.getDefault() }
                    pendingSpeechText?.let { speakNow(it) }
                    pendingSpeechText = null
                } else {
                    pendingSpeechText = null
                    runCatching { tts?.shutdown() }
                    tts = null
                    Sheets.toast(this, "Text-to-speech is not available on this device")
                }
            }
        }
    }

    private fun speakNow(text: String) {
        val engine = tts ?: return
        runCatching {
            engine.setSpeechRate(1.0f)
            engine.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "openweb-tts")
        }
    }

    internal fun stopSpeaking() {
        runCatching { tts?.stop() }
    }

    // ------------------------------------------------------------------ delegated screens & dialogs

    internal fun showTabSwitcher() {
        FeatureSheets.showTabs(this)
    }

    internal fun runMenuAction(id: String) {
        com.manikantlab.openweb.ui.MenuActions.run(this, id)
    }

    init {
        // Keeps AppCompat from ever enabling a system DayNight overlay that could fight AMOLED.
        if (Build.VERSION.SDK_INT >= 26) {
            runCatching { android.webkit.WebView.setWebContentsDebuggingEnabled(false) }
        }
    }
}
