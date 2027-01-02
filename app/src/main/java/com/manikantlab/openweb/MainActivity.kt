package com.manikantlab.openweb

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.manikantlab.openweb.data.Bookmark
import com.manikantlab.openweb.data.DownloadRecord
import com.manikantlab.openweb.data.Downloads
import com.manikantlab.openweb.data.HistoryEntry
import com.manikantlab.openweb.data.LocalPages
import com.manikantlab.openweb.data.NetworkLog
import com.manikantlab.openweb.data.Prefs
import com.manikantlab.openweb.data.RestoreMode
import com.manikantlab.openweb.data.SavedPage
import com.manikantlab.openweb.data.SavedTab
import com.manikantlab.openweb.data.Security
import com.manikantlab.openweb.data.SiteConfig
import com.manikantlab.openweb.data.SitePerm
import com.manikantlab.openweb.data.TrackerStats
import com.manikantlab.openweb.data.UaPreset
import com.manikantlab.openweb.data.Vault
import com.manikantlab.openweb.ui.FeatureSheets
import com.manikantlab.openweb.ui.Glass
import com.manikantlab.openweb.ui.GlassBackdropView
import com.manikantlab.openweb.ui.HomeView
import com.manikantlab.openweb.ui.LibrarySheets
import com.manikantlab.openweb.ui.MenuSheet
import com.manikantlab.openweb.ui.Palette
import com.manikantlab.openweb.ui.PaletteManager
import com.manikantlab.openweb.ui.Sheets
import com.manikantlab.openweb.ui.ThemeMode
import com.manikantlab.openweb.ui.Ui
import com.manikantlab.openweb.ui.widgets.AddressBarView
import com.manikantlab.openweb.ui.widgets.PageLoaderView
import com.manikantlab.openweb.ui.widgets.PullRefreshLayout
import java.io.File
import java.util.Locale

private typealias LayoutParams = FrameLayout.LayoutParams

/**
 * Open Web — private, hardened, deeply customizable Android browser (v0.2).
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
    internal lateinit var topSlot: LinearLayout
    internal lateinit var bottomSlot: LinearLayout
    internal lateinit var pageArea: FrameLayout
    internal lateinit var pullRefresh: PullRefreshLayout
    internal lateinit var pageContainer: FrameLayout
    internal lateinit var dock: LinearLayout
    internal lateinit var dockShell: FrameLayout
    internal lateinit var addressShell: FrameLayout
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
    private var filePathCallbackTab: BrowserTab? = null
    private val isAlive: Boolean get() = !isFinishing && !isDestroyed
    internal var tts: android.speech.tts.TextToSpeech? = null
    internal var ttsReady: Boolean = false
    internal var pendingSpeechText: String? = null

    internal var overlayView: View? = null
    internal var overlayKind: String = ""
    internal var overlayBackHandler: (() -> Boolean)? = null
    private var backCallback: OnBackPressedCallback? = null

    internal var chromeHidden: Boolean = false
    internal var pendingPermissionGrant: ((Boolean) -> Unit)? = null
    internal var pendingExportRecord: DownloadRecord? = null
    internal var autoSnifferShown = false

    data class DownloadUiState(val progress: Int, val state: Int, val message: String?)

    internal val downloadProgress = java.util.concurrent.ConcurrentHashMap<Long, DownloadUiState>()
    internal var downloadUiUpdater: (() -> Unit)? = null
    internal val sniffedUrls: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())

    data class ClosedTab(val url: String, val title: String, val incognito: Boolean, val pinned: Boolean = false, val group: String = "")

    /** One browser tab = one isolated WebView + its own UA / incognito / pin / group state. */
    inner class BrowserTab(
        val id: String,
        val incognito: Boolean,
        var home: Boolean,
        var url: String,
        var title: String,
        val webView: WebView
    ) {
        var loading: Boolean = false
        var retryUrl: String? = null
        var retryTitle: String? = null
        var sslError: Boolean = false
        var uaMode: Int = 0 // 0 = mobile, 1 = desktop, 2 = iPhone
        var lastHistoryUrl: String = ""
        var fromReader: Boolean = false
        var pinned: Boolean = false
        var group: String = ""
        var frozen: Boolean = false
        var autoSniffShown: Boolean = false
        var released: Boolean = false
        /** Blocked localhost target waiting for the Error Card's one-tap "Allow localhost" action. */
        var pendingLocalhostUrl: String? = null
        var longPressCleanup: (() -> Unit)? = null
        val docScripts: MutableList<ScriptHandler> = mutableListOf()

        fun host(): String = runCatching { Uri.parse(url).host }.getOrNull()?.lowercase(Locale.US) ?: ""
    }

    // ------------------------------------------------------------------ activity result launchers

    internal val wallpaperLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) handleWallpaperPicked(uri)
    }

    internal val customLogoLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) handleCustomLogoPicked(uri)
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

    internal val profileExportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) writeProfileExport(uri)
    }

    internal val profileImportLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importProfileFrom(uri)
    }

    internal val exportDownloadLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val record = pendingExportRecord
        pendingExportRecord = null
        if (uri != null && record != null) {
            val ok = Downloads.exportToUri(this, record, uri)
            Sheets.toast(this, if (ok) "Exported ${record.name}" else "Could not export file")
        }
    }

    private val fileChooserLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val cb = filePathCallback
        filePathCallback = null
        filePathCallbackTab = null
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
        runCatching { WebView.setWebContentsDebuggingEnabled(prefs.webDebugging) }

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
            runOnUiThread {
                if (isAlive && ::homeView.isInitialized) homeView.updateTrackerBadge()
            }
        }
        backCallback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = handleBack()
        }
        onBackPressedDispatcher.addCallback(this, backCallback!!)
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
        val secure = Security.secureUrl(prefs, raw)
        val parts = Security.parseUrlParts(secure)
        val https = parts?.scheme == "https"
        val devHttp = parts?.scheme == "http" && Security.isDevAllowedUrl(prefs, secure)
        if ((https || devHttp) && Security.passesSsrfShield(prefs, secure)) {
            if (tabs.size == 1 && tabs[0].home && activeTab == tabs[0]) {
                navigateInActive(secure)
            } else {
                openUrlNewTab(secure)
            }
        } else {
            Sheets.toast(this, "Blocked a local-network or insecure link from another app")
        }
    }

    override fun onResume() {
        super.onResume()
        if (!prefs.backgroundAudio) tabs.forEach { runCatching { it.webView.onResume() } }
        syncTabLifecycle()
        if (activeTab?.home == true) homeView.refresh()
        if (::homeView.isInitialized) homeView.updateTrackerBadge()
        runCatching { WebView.setWebContentsDebuggingEnabled(prefs.webDebugging) }
    }

    override fun onPause() {
        saveSession()
        if (!prefs.backgroundAudio) tabs.forEach { runCatching { it.webView.onPause() } }
        super.onPause()
    }

    override fun onDestroy() {
        TrackerStats.onChange = null
        if (isFinishing) {
            if (prefs.clearDataOnExit) runClearOnExit()
            // Incognito tabs are never persisted and are wiped from memory with the task.
            lastClosed = null
        }
        runCatching { tts?.shutdown() }
        tts = null
        runCatching { menuDialog?.dismiss() }
        menuDialog = null
        cancelPendingFileChooser()
        pendingPermissionGrant = null
        downloadUiUpdater = null
        val closing = tabs.toList()
        tabs.clear()
        activeIndex = -1
        closing.forEach { releaseTabWebView(it) }
        super.onDestroy()
    }

    /** Releases a tab's WebView exactly once: cancels chooser/scripts/listeners, detaches, destroys. */
    private fun releaseTabWebView(tab: BrowserTab) {
        if (tab.released) return
        tab.released = true
        cancelPendingFileChooser(tab)
        tab.longPressCleanup?.invoke()
        tab.longPressCleanup = null
        tab.docScripts.forEach { handler -> runCatching { handler.remove() } }
        tab.docScripts.clear()
        val wv = tab.webView
        runCatching { (wv.parent as? ViewGroup)?.removeView(wv) }
        runCatching { wv.stopLoading() }
        runCatching { wv.setFindListener(null) }
        runCatching { wv.setDownloadListener(null) }
        runCatching { wv.setOnTouchListener(null) }
        runCatching { wv.webChromeClient = WebChromeClient() }
        runCatching { wv.webViewClient = android.webkit.WebViewClient() }
        runCatching { wv.destroy() }
    }

    private fun cancelPendingFileChooser(tab: BrowserTab? = null) {
        if (tab != null && filePathCallbackTab !== tab) return
        val cb = filePathCallback
        filePathCallback = null
        filePathCallbackTab = null
        runCatching { cb?.onReceiveValue(null) }
    }

    /** Honors the Clear Data on Exit checklist (History / Cache / Cookies / Site Storage / Open Tabs). */
    private fun runClearOnExit() {
        if (prefs.clearExitHistory) prefs.clearHistory()
        if (prefs.clearExitCookies) {
            runCatching { CookieManager.getInstance().removeAllCookies(null) }
            runCatching { CookieManager.getInstance().flush() }
        }
        if (prefs.clearExitStorage) {
            runCatching { android.webkit.WebStorage.getInstance().deleteAllData() }
            runCatching {
                val db = android.webkit.WebViewDatabase.getInstance(this)
                db.clearFormData()
                db.clearHttpAuthUsernamePassword()
            }
        }
        if (prefs.clearExitCache) {
            tabs.forEach { tab -> runCatching { tab.webView.clearCache(true) } }
            runCatching { deleteTree(cacheDir) }
        }
        if (prefs.clearExitTabs) prefs.saveSavedTabs(emptyList())
        NetworkLog.clear()
        TrackerStats.resetSession()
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

        topSlot = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        col.addView(topSlot, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // ---- page area: home, pull-to-refresh WebView host, loader, find bar, fullscreen exit ----
        pageArea = FrameLayout(ctx).apply { setBackgroundColor(p.bg) }
        col.addView(pageArea, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        pullRefresh = PullRefreshLayout(ctx).apply {
            canScrollUp = {
                val t = activeTab
                t != null && !t.home && (t.webView.scrollY <= 0)
            }
            onRefresh = { reloadActive() }
        }
        pageArea.addView(pullRefresh, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        pageContainer = FrameLayout(ctx)
        pullRefresh.addView(pageContainer, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        homeView = HomeView(ctx)
        pageArea.addView(homeView, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        loader = PageLoaderView(ctx)
        loaderCard = FrameLayout(ctx).apply {
            background = Glass.drawable(ctx, 22f, p, level = 1)
            clipToOutline = true
            outlineProvider = Glass.roundOutline(Ui.dp(ctx, 22f).toFloat())
            elevation = Ui.dp(ctx, 6).toFloat()
        }
        loaderCard.addView(GlassBackdropView(ctx), FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        loaderCard.addView(loader, FrameLayout.LayoutParams(Ui.dp(ctx, 52), Ui.dp(ctx, 52), Gravity.CENTER))
        loaderCard.visibility = View.GONE
        pageArea.addView(loaderCard, FrameLayout.LayoutParams(Ui.dp(ctx, 84), Ui.dp(ctx, 84), Gravity.CENTER))

        // Find-in-page bar (hidden until used from the menu)
        findBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(ctx, 10), Ui.dp(ctx, 6), Ui.dp(ctx, 6), Ui.dp(ctx, 6))
            background = Glass.drawable(ctx, 26f, p)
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

        // Floating exit chip used only in manual fullscreen mode
        fullscreenExit = Ui.text(ctx, "Exit full screen", 12.5f, p.text, "semibold")
        fullscreenExit.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 8), Ui.dp(ctx, 14), Ui.dp(ctx, 8))
        fullscreenExit.background = Glass.drawable(ctx, 18f, p, level = 1)
        fullscreenExit.elevation = Ui.dp(ctx, 8).toFloat()
        fullscreenExit.visibility = View.GONE
        fullscreenExit.setOnClickListener { exitFullscreen() }
        pageArea.addView(fullscreenExit, FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
            setMargins(0, Ui.dp(ctx, 14), Ui.dp(ctx, 14), 0)
        })

        // ---- address bar in a rounded glass shell with blurred backdrop ----
        addressShell = FrameLayout(ctx).apply {
            clipToOutline = true
            outlineProvider = Glass.roundOutline(Ui.dp(ctx, 24f).toFloat())
        }
        addressShell.addView(GlassBackdropView(ctx), FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addressBar = AddressBarView(ctx)
        addressBar.onGo = { input -> navigateInput(input) }
        addressBar.onReload = { if (activeTab?.loading == true) activeTab?.webView?.stopLoading() else reloadActive() }
        addressBar.onFocusChanged = { focused -> if (focused) addressBar.editText.selectAll() }
        addressBar.onSwipeTab = { dir -> switchRelativeTab(dir) }
        addressShell.addView(addressBar, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        // ---- floating glass toolbar dock ----
        dock = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = Glass.drawable(ctx, 24f, p, level = 0)
            clipToOutline = true
            outlineProvider = Glass.roundOutline(Ui.dp(ctx, 24f).toFloat())
            elevation = Ui.dp(ctx, 6).toFloat()
        }
        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, 4), Ui.dp(ctx, 6), Ui.dp(ctx, 4))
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
        val badgeBox = FrameLayout(ctx).apply {
            background = Glass.drawable(ctx, 9f, p, level = 1)
        }
        tabBadge = Ui.centerText(ctx, "1", 12f, p.text, "bold").apply {
            isSingleLine = true
            maxLines = 1
            minimumWidth = 0
            minimumHeight = 0
        }
        badgeBox.addView(tabBadge, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        badgeWrap.addView(badgeBox, FrameLayout.LayoutParams(Ui.dp(ctx, 27), Ui.dp(ctx, 27), Gravity.CENTER))
        val menuButton = toolbarButton(R.drawable.ic_menu, "Menu") { MenuSheet.show(this, menuDialog) }

        listOf(backButton, forwardButton, homeButton, badgeWrap, menuButton).forEach { v ->
            bar.addView(v, LinearLayout.LayoutParams(0, Ui.dp(ctx, 46), 1f))
        }
        dock.addView(bar, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        dockShell = FrameLayout(ctx).apply {
            clipToOutline = true
            outlineProvider = Glass.roundOutline(Ui.dp(ctx, 24f).toFloat())
        }
        dockShell.addView(GlassBackdropView(ctx), FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        dockShell.addView(dock, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        bottomSlot = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        col.addView(bottomSlot, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        placeAddressBar()
        applyChromeGlass()
        setupHomeCallbacks()
        return rootView
    }

    private fun toolbarButton(iconRes: Int, description: String, onClick: () -> Unit): ImageButton {
        val b = ImageButton(this)
        b.setImageResource(iconRes)
        b.setColorFilter(palette.text, android.graphics.PorterDuff.Mode.SRC_IN)
        b.scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        b.background = Ui.selectableBg(this, true)
        b.minimumWidth = 0
        b.minimumHeight = 0
        val pad = Ui.dp(this, 11)
        b.setPadding(pad, pad, pad, pad)
        b.contentDescription = description
        b.setOnClickListener { onClick() }
        return b
    }

    /** Rebuilds glass drawables after the theme / blur / opacity / specular prefs change. */
    internal fun applyChromeGlass() {
        val p = PaletteManager.current(this)
        palette = p
        addressBar.refreshGlass()
        dock.background = Glass.drawable(this, 24f, p, level = 0)
        loaderCard.background = Glass.drawable(this, 22f, p, level = 1)
        if (::findBar.isInitialized) {
            findBar.background = Glass.drawable(this, 26f, p)
            fullscreenExit.background = Glass.drawable(this, 18f, p, level = 1)
            fullscreenExit.setTextColor(p.text)
        }
        if (::addressShell.isInitialized && ::dockShell.isInitialized && ::loaderCard.isInitialized) {
            listOf(addressShell, dockShell, loaderCard).forEach { shell ->
                for (i in 0 until shell.childCount) {
                    (shell.getChildAt(i) as? GlassBackdropView)?.refreshEffect()
                }
            }
        }
        if (::homeView.isInitialized) homeView.refreshGlass()
    }

    /** Positions the glass address pill + glass toolbar at the top or bottom per preferences. */
    internal fun placeAddressBar() {
        (addressShell.parent as? ViewGroup)?.removeView(addressShell)
        (dockShell.parent as? ViewGroup)?.removeView(dockShell)
        val pw = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(this, 46))
        val dw = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        if (prefs.toolbarAtTop) {
            pw.setMargins(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 4))
            dw.setMargins(Ui.dp(this, 8), Ui.dp(this, 0), Ui.dp(this, 8), Ui.dp(this, 6))
            topSlot.addView(addressShell, pw)
            topSlot.addView(dockShell, dw)
        } else {
            pw.setMargins(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4))
            dw.setMargins(Ui.dp(this, 8), Ui.dp(this, 0), Ui.dp(this, 8), Ui.dp(this, 6))
            bottomSlot.addView(addressShell, pw)
            bottomSlot.addView(dockShell, dw)
        }
    }

    private fun setupHomeCallbacks() {
        homeView.onSearch = { query -> navigateInput(query) }
        homeView.onShortcut = { sc -> navigateInput(sc.url) }
        homeView.onEditShortcut = { index -> editShortcutDialog(index) }
        homeView.onAddShortcut = { editShortcutDialog(-1) }
        homeView.onEditShortcuts = { FeatureSheets.showShortcutManager(this) }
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
                runCatching { File(LocalPages.savedDir(this), "${page.id}.html").delete() }
                homeView.refresh()
            }
        }
        homeView.onSeeAllSaved = { FeatureSheets.showSavedPages(this) }
        homeView.onTrackerBadge = { FeatureSheets.showNetworkLog(this) }
    }

    // ------------------------------------------------------------------ tabs & WebView engine

    private fun isLocalUrl(url: String): Boolean = Security.isLocalPageUrl(url)

    private fun siteConfigFor(url: String) = prefs.siteConfig(runCatching { Uri.parse(url).host }.getOrNull()?.lowercase(Locale.US) ?: "")

    /**
     * Validates a target URL against the locked-on security invariants:
     * HTTPS-first unless the URL is an explicitly whitelisted local dev server, SSRF shield,
     * and optional tracking-parameter stripping.
     */
    internal fun prepareNavigationUrl(raw: String): String? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        if (Security.isLocalPageUrl(s)) return s
        val secure = Security.secureUrl(prefs, s)
        val parts = Security.parseUrlParts(secure) ?: return null
        val https = parts.scheme == "https"
        val devHttp = parts.scheme == "http" && Security.isDevAllowedUrl(prefs, secure)
        if (!https && !devHttp) return null
        if (!Security.passesSsrfShield(prefs, secure)) return null
        return if (prefs.stripTrackingParams) Security.stripTrackingParams(secure) else secure
    }

    internal fun createTab(
        incognito: Boolean = false,
        url: String? = null,
        activate: Boolean = true,
        titleOpt: String? = null,
        localLoadUrl: String? = null,
        readerMode: Boolean = false,
        pinned: Boolean = false,
        group: String = ""
    ): BrowserTab {
        if (tabs.size >= 20) {
            Sheets.toast(this, "Tab limit reached (20). Close a tab first.")
            val existing = activeTab ?: tabs.first()
            if (activate) switchTo(tabs.indexOf(existing))
            return existing
        }
        var finalUrl = url?.trim().orEmpty()
        if (localLoadUrl == null && finalUrl.isNotEmpty()) {
            val prepared = prepareNavigationUrl(finalUrl)
            if (prepared == null) {
                Sheets.toast(this, "Blocked by security policy: private network or insecure URL")
                finalUrl = ""
            } else {
                finalUrl = prepared
            }
        }
        val wv = WebView(this)
        wv.setBackgroundColor(palette.bg)
        wv.visibility = View.GONE
        wv.layoutParams = FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        pageContainer.addView(wv)
        val home = finalUrl.isEmpty() && localLoadUrl == null
        val tab = BrowserTab(
            id = Prefs.makeId("tab"),
            incognito = incognito,
            home = home,
            url = finalUrl,
            title = titleOpt ?: if (home) "New tab" else Security.hostOf(finalUrl),
            webView = wv
        )
        tab.fromReader = readerMode
        tab.pinned = pinned
        tab.group = group
        tabs.add(tab)
        configureTab(tab)
        installDocScripts(tab)
        if (activate) {
            activeIndex = tabs.lastIndex
            chromeHidden = false
            updateActiveChrome()
            if (home) homeView.refresh()
        }
        val toLoad = localLoadUrl ?: finalUrl.ifEmpty { null }
        if (toLoad != null) {
            tab.loading = true
            tab.webView.loadUrl(toLoad)
            if (tab === activeTab) {
                addressBar.setUrl(tab.url)
                syncLoading()
                updateNav()
            }
        }
        updateTabBadge()
        syncTabLifecycle()
        saveSession()
        return tab
    }

    @SuppressLint("SetJavaScriptEnabled")
    internal fun applyTabSettings(tab: BrowserTab, hostOverride: String? = null) {
        val wv = tab.webView
        val s = wv.settings
        val host = hostOverride ?: tab.host()
        val site = siteConfigFor(tab.url.ifBlank { if (host.isNotEmpty()) "https://$host" else "" })
        val desktop = site?.desktop == true ||
            prefs.sitePermDecision(host, SitePerm.DESKTOP) == SitePerm.STATE_ALLOW ||
            tab.uaMode == 1
        val jsAllowed = prefs.sitePermDecision(host, SitePerm.JAVASCRIPT) != SitePerm.STATE_BLOCK && site?.disableJs != true
        val cookiesAllowed = prefs.sitePermDecision(host, SitePerm.COOKIES) != SitePerm.STATE_BLOCK
        val autoplayAllowed = prefs.sitePermDecision(host, SitePerm.AUTOPLAY) == SitePerm.STATE_ALLOW
        val locationAllowed = prefs.sitePermDecision(host, SitePerm.LOCATION) != SitePerm.STATE_BLOCK
        val popupsAllowed = prefs.sitePermDecision(host, SitePerm.POPUPS) != SitePerm.STATE_BLOCK
        val imagesBlocked = prefs.blockImages || site?.blockImages == true

        s.javaScriptEnabled = jsAllowed
        s.domStorageEnabled = cookiesAllowed
        s.databaseEnabled = cookiesAllowed
        s.allowFileAccess = false
        s.allowContentAccess = false
        @Suppress("DEPRECATION")
        runCatching {
            s.allowFileAccessFromFileURLs = false
            s.allowUniversalAccessFromFileURLs = false
        }
        s.javaScriptCanOpenWindowsAutomatically = false
        s.setSupportMultipleWindows(popupsAllowed)
        s.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
        s.loadsImagesAutomatically = !imagesBlocked
        s.blockNetworkImage = imagesBlocked
        s.setSupportZoom(true)
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.useWideViewPort = true
        s.loadWithOverviewMode = true
        s.textZoom = prefs.fontZoom
        s.mediaPlaybackRequiresUserGesture = !autoplayAllowed
        s.setGeolocationEnabled(locationAllowed)
        if (Build.VERSION.SDK_INT >= 26) s.safeBrowsingEnabled = true
        s.userAgentString = Security.resolveUserAgent(prefs, tab.uaMode, desktop)
        // Hardened cookie policy: third-party cookies are never accepted on any WebView.
        // CookieManager is process-wide, so per-site "Cookies & storage" blocking is enforced
        // per origin (purge + JS shim + disabled DOM storage) without breaking other tabs.
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(wv, false)
        if (!cookiesAllowed && host.isNotEmpty()) clearSiteCookieState(host)
    }

    /** Wipes cookies and web storage for a single host whose Cookies & storage rule is Block. */
    private fun clearSiteCookieState(host: String) {
        val h = host.trim().lowercase(Locale.US)
        if (h.isEmpty()) return
        runCatching {
            val cm = CookieManager.getInstance()
            listOf(h, "www.$h").distinct().forEach { name ->
                val base = "https://$name/"
                val existing = cm.getCookie(base) ?: return@forEach
                existing.split(';').map { it.substringBefore('=').trim() }.filter { it.isNotEmpty() }.forEach { cookieName ->
                    cm.setCookie(base, "$cookieName=; Max-Age=0; Path=/; Secure; SameSite=Lax")
                }
            }
            cm.flush()
        }
        runCatching { android.webkit.WebStorage.getInstance().deleteOrigin("https://$h") }
    }

    internal fun applySettingsToAllTabs(reload: Boolean = false) {
        tabs.forEach { tab ->
            applyTabSettings(tab)
            installDocScripts(tab)
            if (reload && !tab.home) tab.webView.reload()
        }
    }

    private fun configureTab(tab: BrowserTab) {
        val wv = tab.webView
        applyTabSettings(tab)

        wv.webViewClient = object : android.webkit.WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                if (!isAlive) return true
                val req = request ?: return true
                val uri = req.url ?: return true
                val gesture = req.hasGesture()
                val redirect = req.isRedirect
                return handleNavigation(tab, uri, req.isForMainFrame, gesture && !redirect)
            }

            @Suppress("DEPRECATION")
            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                if (!isAlive) return true
                if (url == null) return true
                return handleNavigation(tab, Uri.parse(url), true, allowExternal = false)
            }

            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                if (tab.released) return Security.noContent()
                return interceptRequest(tab, request)
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                if (!isAlive) return
                val startedUrl = url ?: return
                val local = isLocalUrl(startedUrl)
                if (!local) {
                    val prepared = prepareNavigationUrl(startedUrl)
                    if (prepared == null) {
                        tab.home = false
                        tab.loading = false
                        tab.retryUrl = null
                        tab.retryTitle = null
                        tab.sslError = false
                        view?.stopLoading()
                        loadErrorPage(
                            tab, "Blocked", "Navigation blocked",
                            "Open Web blocked this address because it is insecure or points at a private / local-network host that is not on the Local Dev Whitelist.",
                            startedUrl, null
                        )
                        return
                    }
                    if (prepared != startedUrl) {
                        tab.home = false
                        tab.sslError = false
                        if (tab === activeTab) updateActiveChrome()
                        view?.loadUrl(prepared)
                        return
                    }
                    tab.sslError = false
                    val newHost = Security.firstPartyHost(prepared)
                    val hostChanged = newHost != tab.host()
                    tab.url = prepared
                    tab.retryUrl = null
                    tab.retryTitle = null
                    tab.fromReader = false
                    tab.lastHistoryUrl = ""
                    tab.autoSniffShown = false
                    if (hostChanged) {
                        applyTabSettings(tab)
                        installDocScripts(tab)
                    }
                }
                tab.home = false
                tab.loading = true
                if (tab === activeTab) {
                    if (!local) addressBar.setUrl(tab.url)
                    updateActiveChrome()
                    syncLoading()
                    updateNav()
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (!isAlive) return
                tab.loading = false
                val pageTitle = view?.title
                if (!pageTitle.isNullOrBlank()) tab.title = pageTitle
                if (tab.title.isBlank()) tab.title = Security.hostOf(tab.url)
                if (tab === activeTab) {
                    if (!tab.home) {
                        tab.webView.visibility = View.VISIBLE
                        homeView.visibility = View.GONE
                        addressBar.setUrl(tab.url)
                    }
                    syncLoading()
                    updateNav()
                }
                recordHistory(tab, url)
                val finishedHost = tab.host()
                if (finishedHost.isNotEmpty() && prefs.sitePermDecision(finishedHost, SitePerm.COOKIES) == SitePerm.STATE_BLOCK) {
                    clearSiteCookieState(finishedHost)
                }
                if (url != null && !isLocalUrl(url)) {
                    injectUserScripts(tab)
                    if (prefs.forceZoom) runCatching { tab.webView.evaluateJavascript(FORCE_ZOOM_JS, null) }
                    if (prefs.snifferAutoShow && tab === activeTab && !tab.autoSniffShown && sniffedUrls.isNotEmpty()) {
                        tab.autoSniffShown = true
                        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                            if (isAlive && tab === activeTab && overlayView == null) LibrarySheets.showSniffer(this@MainActivity)
                        }, 700L)
                    }
                }
                saveSession()
            }

            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: android.webkit.WebResourceError?) {
                if (!isAlive) return
                val req = request ?: return
                if (!req.isForMainFrame) return
                val failedUrl = req.url?.toString() ?: return
                if (isLocalUrl(failedUrl)) return
                if (error?.description?.contains("ERR_ABORTED", ignoreCase = true) == true) return
                // A cancelled TLS error owns the error card; a later generic network error must never overwrite it.
                if (tab.sslError) return
                tab.loading = false
                tab.retryUrl = failedUrl
                tab.retryTitle = tab.title
                val code = errorCodeLabel(error)
                loadErrorPage(tab, "Connection error", code, errorPlainCopy(error?.errorCode), failedUrl, failedUrl)
            }

            override fun onReceivedSslError(view: WebView?, handler: android.webkit.SslErrorHandler?, error: android.net.http.SslError?) {
                // Non-negotiable: every TLS certificate error is cancelled, with no UI override.
                handler?.cancel()
                if (!isAlive) return
                val badUrl = error?.url ?: tab.url
                tab.sslError = true
                if (!isLocalUrl(badUrl)) {
                    view?.stopLoading()
                    tab.loading = false
                    tab.retryUrl = null
                    tab.retryTitle = null
                    loadErrorPage(
                        tab, "TLS blocked", sslErrorCode(error?.primaryError ?: 0),
                        "Open Web cancelled this connection because the site's SSL/TLS certificate is invalid or untrusted. Certificate warnings can never be ignored.",
                        badUrl, null
                    )
                }
            }

            override fun onRenderProcessGone(view: WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean {
                val crashed = detail?.didCrash() == true
                val cleanup = Runnable {
                    val idx = tabs.indexOfFirst { it === tab }
                    if (!isAlive) {
                        if (idx >= 0) tabs.removeAt(idx)
                        releaseTabWebView(tab)
                        return@Runnable
                    }
                    if (idx >= 0) {
                        Sheets.toast(
                            this@MainActivity,
                            if (crashed) "The page renderer crashed. Tab closed."
                            else "The page renderer stopped. Tab closed."
                        )
                        closeTab(idx, allowUndo = false)
                    } else {
                        releaseTabWebView(tab)
                    }
                }
                android.os.Handler(android.os.Looper.getMainLooper()).post(cleanup)
                return true
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (!isAlive) return
                if (tab === activeTab) {
                    addressBar.setLoading(tab.loading && newProgress < 100)
                    if (newProgress >= 100 && !tab.loading) syncLoading()
                }
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!isAlive) return
                if (!title.isNullOrBlank() && tab.title != title) tab.title = title
            }

            override fun onPermissionRequest(request: PermissionRequest?) {
                handleWebPermission(tab, request)
            }

            override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: android.webkit.GeolocationPermissions.Callback?) {
                handleGeolocationRequest(tab, origin, callback)
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallbackParam: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                if (!isAlive) {
                    runCatching { filePathCallbackParam?.onReceiveValue(null) }
                    return false
                }
                runCatching { filePathCallback?.onReceiveValue(null) }
                filePathCallback = filePathCallbackParam
                filePathCallbackTab = tab
                return try {
                    val intent = fileChooserParams?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                    }
                    fileChooserLauncher.launch(intent)
                    true
                } catch (t: Throwable) {
                    cancelPendingFileChooser(tab)
                    false
                }
            }

            override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message?): Boolean {
                if (!isAlive) return false
                return handleCreateWindow(tab, isUserGesture, resultMsg)
            }
        }

        wv.setDownloadListener { url, _, contentDisposition, mimetype, contentLength ->
            handleDownload(url, contentDisposition, mimetype, contentLength)
        }
        wv.setOnScrollChangeListener { _, _, scrollY, _, oldScrollY ->
            if (tab === activeTab) onPageScroll(scrollY - oldScrollY)
        }
        attachLongPressMenu(tab)
        wv.setFindListener { activeMatchOrdinal, numberOfMatches, _ ->
            if (tab === activeTab) {
                findCount.text = if (numberOfMatches > 0) "${activeMatchOrdinal + 1}/$numberOfMatches" else "0"
            }
        }
    }

    // ------------------------------------------------------------------ per-site permissions

    private fun androidPermissionFor(key: String): String? = when (key) {
        SitePerm.CAMERA -> Manifest.permission.CAMERA
        SitePerm.MIC -> Manifest.permission.RECORD_AUDIO
        SitePerm.LOCATION -> Manifest.permission.ACCESS_FINE_LOCATION
        else -> null
    }

    private fun ensureAndroidPermission(perm: String, onResult: (Boolean) -> Unit) {
        if (ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED) {
            onResult(true)
            return
        }
        pendingPermissionGrant = onResult
        runCatching { requestPermissions(arrayOf(perm), REQ_PERMISSION) }.onFailure {
            pendingPermissionGrant = null
            onResult(false)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERMISSION) {
            val cb = pendingPermissionGrant
            pendingPermissionGrant = null
            cb?.invoke(grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED)
        }
    }

    /** Prompts the user for a sensitive permission (deny-by-default / Ask global policy). */
    private fun askSitePermission(host: String, key: String, onAllow: () -> Unit, onDeny: () -> Unit) {
        val ctx = this
        val p = palette
        var answered = false
        val label = SitePerm.label(key)
        val dialog = Sheets.show(this, "$label access") { content, d ->
            val info = com.manikantlab.openweb.ui.Controls.infoCard(
                ctx,
                if (host.isNotBlank()) host else "This site",
                "${if (host.isNotBlank()) host else "This page"} is requesting ${label.lowercase()} access. Your choice is remembered for this site and can be changed any time in Site permissions.",
                R.drawable.ic_shield
            )
            content.addView(info, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(ctx, 4) })
            val block = Sheets.pill(ctx, "Block", primary = false) {
                answered = true
                prefs.setSitePerm(host, key, SitePerm.STATE_BLOCK)
                d.dismiss()
                onDeny()
            }
            val allow = Sheets.pill(ctx, "Allow") {
                answered = true
                prefs.setSitePerm(host, key, SitePerm.STATE_ALLOW)
                d.dismiss()
                onAllow()
            }
            content.addView(Sheets.buttonRow(ctx, block, allow), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(ctx, 16)
            })
            val note = Ui.text(ctx, "Remembered only on this device. Global default is in Settings → Security & privacy.", 11.5f, p.hint, "medium")
            content.addView(note, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(ctx, 12) })
        }
        dialog.setOnDismissListener {
            if (!answered) {
                answered = true
                onDeny()
            }
        }
    }

    internal fun authorizeSitePermission(host: String, key: String, onAllow: () -> Unit, onDeny: () -> Unit) {
        when (prefs.sitePermDecision(host, key)) {
            SitePerm.STATE_ALLOW -> {
                val perm = androidPermissionFor(key)
                if (perm == null) onAllow() else ensureAndroidPermission(perm) { granted -> if (granted) onAllow() else onDeny() }
            }
            SitePerm.STATE_BLOCK -> onDeny()
            else -> askSitePermission(host, key, {
                val perm = androidPermissionFor(key)
                if (perm == null) onAllow() else ensureAndroidPermission(perm) { granted -> if (granted) onAllow() else onDeny() }
            }, onDeny)
        }
    }

    private fun handleWebPermission(tab: BrowserTab, request: PermissionRequest?) {
        if (request == null) return
        if (!isAlive) {
            runCatching { request.deny() }
            return
        }
        val origin = request.origin
        val host = origin?.host?.lowercase(Locale.US) ?: tab.host()
        val resources = request.resources ?: emptyArray()
        val wantsVideo = resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
        val wantsAudio = resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
        if (!wantsVideo && !wantsAudio) {
            request.deny()
            return
        }
        var cameraOk = !wantsVideo
        var micOk = !wantsAudio
        var answered = false
        fun finish() {
            if (answered) return
            answered = true
            runOnUiThread {
                if (cameraOk && micOk) request.grant(resources) else request.deny()
            }
        }
        fun askMic() {
            if (!wantsAudio) { finish(); return }
            authorizeSitePermission(host, SitePerm.MIC, { micOk = true; finish() }, { finish() })
        }
        if (!wantsVideo) {
            askMic()
        } else {
            authorizeSitePermission(host, SitePerm.CAMERA, { cameraOk = true; askMic() }, { finish() })
        }
    }

    private fun handleGeolocationRequest(tab: BrowserTab, origin: String?, callback: android.webkit.GeolocationPermissions.Callback?) {
        if (!isAlive) {
            runCatching { callback?.invoke(origin, false, false) }
            return
        }
        val host = origin?.let { runCatching { Uri.parse(it).host }.getOrNull()?.lowercase(Locale.US) } ?: tab.host()
        authorizeSitePermission(host, SitePerm.LOCATION, {
            ensureAndroidPermission(Manifest.permission.ACCESS_FINE_LOCATION) { granted ->
                callback?.invoke(origin, granted, false)
            }
        }, {
            callback?.invoke(origin, false, false)
        })
    }

    private fun handleCreateWindow(tab: BrowserTab, isUserGesture: Boolean, resultMsg: android.os.Message?): Boolean {
        val host = tab.host()
        val decision = prefs.sitePermDecision(host, SitePerm.POPUPS)
        if (decision == SitePerm.STATE_BLOCK) return false
        fun proceed(): Boolean {
            if (!isAlive) return false
            val newTab = createTab(activate = true)
            val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
            transport.webView = newTab.webView
            resultMsg.sendToTarget()
            return true
        }
        if (decision == SitePerm.STATE_ALLOW) {
            if (!isUserGesture) return false
            return proceed()
        }
        // ASK
        if (!isUserGesture) return false
        askSitePermission(host, SitePerm.POPUPS, { proceed() }, {})
        return true
    }

    // ------------------------------------------------------------------ long-press link / image menu

    private fun attachLongPressMenu(tab: BrowserTab) {
        var downX = 0f
        var downY = 0f
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val slop = Ui.dp(this, 12).toFloat()
        val runnable = Runnable {
            if (!isAlive || tab.released || !prefs.longPressContextMenu) return@Runnable
            val hit = tab.webView.hitTestResult ?: return@Runnable
            val extra = hit.extra ?: return@Runnable
            when (hit.type) {
                WebView.HitTestResult.SRC_ANCHOR_TYPE -> showLinkContextMenu(extra)
                WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> showLinkContextMenu(extra)
                WebView.HitTestResult.IMAGE_TYPE -> showImageContextMenu(extra)
                WebView.HitTestResult.EMAIL_TYPE -> copyToClipboard(extra.removePrefix("mailto:"))
                else -> {}
            }
        }
        tab.webView.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.x
                    downY = ev.y
                    handler.removeCallbacks(runnable)
                    handler.postDelayed(runnable, 560L)
                }
                MotionEvent.ACTION_MOVE -> {
                    if (kotlin.math.abs(ev.x - downX) > slop || kotlin.math.abs(ev.y - downY) > slop) handler.removeCallbacks(runnable)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> handler.removeCallbacks(runnable)
            }
            false
        }
        tab.longPressCleanup = { handler.removeCallbacks(runnable) }
    }

    private fun showLinkContextMenu(url: String) {
        val ctx = this
        val p = palette
        val p2: Palette = p
        Sheets.show(this, "Link") { content, d ->
            val head = Ui.monoText(ctx, Ui.prettyUrl(url), 12.5f, p2.text2)
            head.setPadding(Ui.dp(ctx, 8), Ui.dp(ctx, 0), Ui.dp(ctx, 8), Ui.dp(ctx, 10))
            content.addView(head)
            fun act(label: String, sub: String, icon: Int, run: () -> Unit) {
                content.addView(Sheets.row(ctx, label, sub, icon) {
                    d.dismiss()
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(run, 150L)
                })
                content.addView(Sheets.divider(ctx))
            }
            act("Open in new tab", "Open this link in a background-isolated tab", R.drawable.ic_tabs) { openUrlNewTab(url) }
            act("Copy link", "Copy the URL to the clipboard", R.drawable.ic_share) {
                copyToClipboard(url)
                Sheets.toast(ctx, "Link copied")
            }
            act("Share link", "Send the link through Android's share sheet", R.drawable.ic_external) { shareText(url) }
            if (url.startsWith("https://", true) || url.startsWith("http://", true)) {
                act("Download link", "Download into the app-private sandbox", R.drawable.ic_download) { handleDownload(url, null, null, -1L) }
            }
        }
    }

    private fun showImageContextMenu(url: String) {
        val ctx = this
        val p = palette
        Sheets.show(this, "Image") { content, d ->
            val head = Ui.monoText(ctx, Ui.prettyUrl(url), 12.5f, p.text2)
            head.setPadding(Ui.dp(ctx, 8), Ui.dp(ctx, 0), Ui.dp(ctx, 8), Ui.dp(ctx, 10))
            content.addView(head)
            fun act(label: String, sub: String, icon: Int, run: () -> Unit) {
                content.addView(Sheets.row(ctx, label, sub, icon) {
                    d.dismiss()
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(run, 150L)
                })
                content.addView(Sheets.divider(ctx))
            }
            act("Open image in new tab", "View the full-resolution image", R.drawable.ic_image) { openUrlNewTab(url) }
            act("Copy image URL", "Copy the address to the clipboard", R.drawable.ic_share) {
                copyToClipboard(url); Sheets.toast(ctx, "Image URL copied")
            }
            act("Download image", "Save into the app-private sandbox", R.drawable.ic_download) { handleDownload(url, null, null, -1L) }
        }
    }

    private fun shareText(text: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching { startActivity(Intent.createChooser(send, "Share link")) }.onFailure {
            copyToClipboard(text)
            Sheets.toast(this, "No share sheet available · link copied")
        }
    }

    // ------------------------------------------------------------------ document-start scripts

    private fun scriptMatches(domain: String, host: String): Boolean {
        val d = domain.trim().lowercase(Locale.US).removePrefix("*.").removePrefix(".").trimEnd('.')
        if (d.isEmpty()) return true
        if (host.isBlank()) return false
        return host == d || host.endsWith(".$d")
    }

    private fun buildSiteShimScript(host: String): String {
        val sb = StringBuilder()
        val clipboard = prefs.sitePermDecision(host, SitePerm.CLIPBOARD)
        if (clipboard == SitePerm.STATE_BLOCK) {
            sb.append("(function(){try{")
            sb.append("if(navigator.clipboard){['readText','writeText','read','write'].forEach(function(k){try{navigator.clipboard[k]=function(){return Promise.reject(new Error('Clipboard blocked by Open Web'));};}catch(e){}});}")
            sb.append("}catch(e){}})();")
        }
        val notif = prefs.sitePermDecision(host, SitePerm.NOTIFICATIONS)
        if (notif != SitePerm.STATE_ALLOW) {
            sb.append("(function(){try{if(window.Notification){window.Notification.requestPermission=function(){return Promise.resolve('denied');};}}catch(e){}})();")
        } else {
            sb.append("(function(){try{if(window.Notification){window.Notification.requestPermission=function(cb){if(cb)cb('granted');return Promise.resolve('granted');};}}catch(e){}})();")
        }
        if (prefs.sitePermDecision(host, SitePerm.COOKIES) == SitePerm.STATE_BLOCK) {
            sb.append("(function(){try{Object.defineProperty(document,'cookie',{configurable:false,get:function(){return '';},set:function(v){}});}catch(e){}})();")
        }
        return sb.toString()
    }

    /** Installs per-tab document-start JS: site shims, anti-fingerprint, forced zoom and user scripts. */
    internal fun installDocScripts(tab: BrowserTab) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        tab.docScripts.forEach { handler -> runCatching { handler.remove() } }
        tab.docScripts.clear()
        val host = tab.host()
        val sb = StringBuilder()
        sb.append(buildSiteShimScript(host))
        sb.append(Security.antiFingerprintScript(prefs))
        if (prefs.forceZoom) sb.append(FORCE_ZOOM_JS)
        prefs.scripts().filter { it.enabled && it.code.isNotBlank() && scriptMatches(it.domain, host) }.forEach { script ->
            sb.append("\n;(function(){try{\n").append(script.code).append("\n}catch(e){}})();")
        }
        val script = sb.toString()
        if (script.isBlank()) return
        val handler = runCatching { WebViewCompat.addDocumentStartJavaScript(tab.webView, script, setOf("*")) }.getOrNull()
        if (handler != null) tab.docScripts.add(handler)
    }

    internal fun injectUserScripts(tab: BrowserTab) {
        installDocScripts(tab)
        val host = tab.host()
        // Immediate execution fallback / re-run for already loaded page.
        prefs.scripts().filter { it.enabled && it.code.isNotBlank() && scriptMatches(it.domain, host) }.forEach { script ->
            runCatching { tab.webView.evaluateJavascript(script.code, null) }
        }
    }

    // ------------------------------------------------------------------ interception & security

    private fun recordBlocked(host: String, url: String) {
        TrackerStats.record(applicationContext, host, url)
        runOnUiThread { if (isAlive && ::homeView.isInitialized) homeView.updateTrackerBadge() }
    }

    private fun handleNavigation(tab: BrowserTab, uri: Uri, mainFrame: Boolean, allowExternal: Boolean): Boolean {
        val raw = uri.toString()
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return true
        if (scheme == "https" || scheme == "http") {
            if (Security.isLocalPageUrl(raw)) {
                if (mainFrame && uri.path == LocalPages.ALLOW_LOCALHOST_PATH) {
                    handleAllowLocalhostAction(tab)
                    return true
                }
                if (mainFrame) tab.sslError = false
                return false
            }
            val prepared = prepareNavigationUrl(raw)
            if (prepared == null) {
                if (mainFrame) {
                    tab.sslError = false
                    tab.retryUrl = null
                    tab.retryTitle = null
                    tab.webView.stopLoading()
                    loadErrorPage(
                        tab, "Blocked", "Navigation blocked",
                        "Open Web blocked this address. Private or local-network hosts are blocked by the SSRF shield unless explicitly whitelisted for local development, and insecure HTTP is upgraded or refused.",
                        raw, null,
                        allowLocalhost = Security.localhostWhitelistEntry(raw) != null
                    )
                    return true
                }
                return true
            }
            // Any accepted real navigation leaves the blocked-localhost prompt behind.
            tab.pendingLocalhostUrl = null
            if (!mainFrame) {
                val rawParts = Security.parseUrlParts(raw)
                val allowed = rawParts != null && (
                    rawParts.scheme == "https" ||
                        (rawParts.scheme == "http" && Security.isDevAllowedUrl(prefs, raw))
                    ) && Security.passesSsrfShield(prefs, raw)
                return !allowed
            }
            tab.sslError = false
            if (prepared != raw) {
                tab.webView.loadUrl(prepared)
                return true
            }
            if (prefs.externalVideoPlayer && Security.isVideoUrl(prepared)) {
                openExternalUrl(prepared, "video/*")
                return true
            }
            // Apply per-site settings & document scripts for the target host before the load starts.
            tab.url = prepared
            applyTabSettings(tab)
            installDocScripts(tab)
            return false
        }
        if (scheme == "about") {
            return raw != "about:blank"
        }
        if (scheme == "file" || scheme == "content" || scheme == "javascript" || scheme == "data" ||
            scheme == "blob" || scheme == "filesystem" || scheme == "intent" || scheme == "android-app" ||
            scheme == "vbscript" || scheme == "view-source"
        ) {
            return true
        }
        if (scheme.isEmpty() || !Regex("^[a-z][a-z0-9+.-]*$").matches(scheme)) return true
        // Never launch external apps from subframes, redirects or non-gesture script navigations.
        if (!mainFrame || !allowExternal) return true
        launchExternalScheme(uri)
        return true
    }

    /**
     * Consumes the tab-scoped pending localhost target after the user taps "Allow localhost" on the
     * Error Card. Only an exact loopback host:port previously blocked in this tab can be added.
     */
    private fun handleAllowLocalhostAction(tab: BrowserTab) {
        val target = tab.pendingLocalhostUrl
        tab.pendingLocalhostUrl = null
        val entry = target?.let { Security.localhostWhitelistEntry(it) }
        if (target == null || entry == null || !prefs.addDevWhitelist(entry)) {
            Sheets.toast(this, "No blocked localhost address is waiting to be allowed")
            return
        }
        val retry = prepareNavigationUrl(target)
        if (retry == null) {
            Sheets.toast(this, "Could not reopen localhost:${entry.substringAfter(':')}")
            return
        }
        tab.loading = true
        tab.webView.loadUrl(retry)
        if (tab === activeTab) {
            addressBar.setUrl(tab.url)
            updateActiveChrome()
            syncLoading()
        }
    }

    private fun errorCodeLabel(error: android.webkit.WebResourceError?): String {
        val desc = error?.description?.toString().orEmpty()
        Regex("ERR_[A-Z0-9_]+").find(desc)?.value?.let { return it }
        return when (error?.errorCode) {
            android.webkit.WebViewClient.ERROR_HOST_LOOKUP -> "ERR_NAME_NOT_RESOLVED"
            android.webkit.WebViewClient.ERROR_CONNECT -> "ERR_CONNECTION_FAILED"
            android.webkit.WebViewClient.ERROR_TIMEOUT -> "ERR_TIMED_OUT"
            android.webkit.WebViewClient.ERROR_REDIRECT_LOOP -> "ERR_TOO_MANY_REDIRECTS"
            android.webkit.WebViewClient.ERROR_UNSUPPORTED_SCHEME -> "ERR_UNSUPPORTED_SCHEME"
            android.webkit.WebViewClient.ERROR_FAILED_SSL_HANDSHAKE -> "ERR_SSL_PROTOCOL_ERROR"
            android.webkit.WebViewClient.ERROR_BAD_URL -> "ERR_INVALID_URL"
            android.webkit.WebViewClient.ERROR_FILE_NOT_FOUND,
            android.webkit.WebViewClient.ERROR_FILE -> "ERR_FILE_NOT_FOUND"
            android.webkit.WebViewClient.ERROR_TOO_MANY_REQUESTS -> "ERR_TOO_MANY_REQUESTS"
            android.webkit.WebViewClient.ERROR_UNSAFE_RESOURCE -> "ERR_UNSAFE_RESOURCE"
            android.webkit.WebViewClient.ERROR_AUTHENTICATION -> "ERR_AUTHENTICATION"
            android.webkit.WebViewClient.ERROR_PROXY_AUTHENTICATION -> "ERR_PROXY_AUTH"
            android.webkit.WebViewClient.ERROR_IO -> "ERR_IO"
            android.webkit.WebViewClient.ERROR_UNKNOWN -> "ERR_FAILED"
            else -> "ERR_LOAD_FAILED"
        }
    }

    private fun errorPlainCopy(code: Int?): String = when (code) {
        android.webkit.WebViewClient.ERROR_HOST_LOOKUP -> "The site's address could not be found. Check the spelling and your connection."
        android.webkit.WebViewClient.ERROR_CONNECT -> "The site refused the connection or is unreachable."
        android.webkit.WebViewClient.ERROR_TIMEOUT -> "The site took too long to respond."
        android.webkit.WebViewClient.ERROR_REDIRECT_LOOP -> "The site redirected too many times."
        android.webkit.WebViewClient.ERROR_FAILED_SSL_HANDSHAKE -> "A secure connection could not be established. The site may not support HTTPS."
        android.webkit.WebViewClient.ERROR_BAD_URL -> "That address is not valid."
        android.webkit.WebViewClient.ERROR_UNSAFE_RESOURCE -> "This request was blocked because it could not be loaded safely."
        else -> "This page could not be loaded. Check your connection and try again."
    }

    private fun sslErrorCode(code: Int): String = when (code) {
        android.net.http.SslError.SSL_IDMISMATCH -> "ERR_CERT_COMMON_NAME_INVALID"
        android.net.http.SslError.SSL_EXPIRED,
        android.net.http.SslError.SSL_NOTYETVALID,
        android.net.http.SslError.SSL_DATE_INVALID -> "ERR_CERT_DATE_INVALID"
        android.net.http.SslError.SSL_UNTRUSTED -> "ERR_CERT_AUTHORITY_INVALID"
        else -> "ERR_CERT_INVALID"
    }

    internal fun openExternalUrl(url: String, mime: String? = null) {
        // "Disable Custom Tabs": plain web links stay inside Open Web instead of being handed to
        // a Custom Tabs provider / external browser. MIME-specific handoffs (external video player,
        // downloads) still target the matching external app.
        if (mime == null && prefs.disableCustomTabs && (url.startsWith("https://", true) || url.startsWith("http://", true))) {
            val prepared = prepareNavigationUrl(url)
            if (prepared != null) {
                openUrlNewTab(prepared)
                Sheets.toast(this, "Opened in a new Open Web tab")
                return
            }
        }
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
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return
        if (scheme.isEmpty() || !Regex("^[a-z][a-z0-9+.-]*$").matches(scheme)) return
        if (scheme == "intent" || scheme == "android-app" || scheme == "file" || scheme == "content" ||
            scheme == "javascript" || scheme == "data" || scheme == "blob" || scheme == "filesystem" ||
            scheme == "vbscript" || scheme == "view-source"
        ) return
        try {
            val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        } catch (t: Throwable) {
            Sheets.toast(this, "No app can handle ${uri.scheme} links")
        }
    }

    private fun interceptRequest(tab: BrowserTab, request: WebResourceRequest?): WebResourceResponse? {
        val req = request ?: return null
        val uri = req.url ?: return null
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return Security.noContent()
        val url = uri.toString()
        if (scheme != "http" && scheme != "https") return Security.noContent()
        if (Security.isLocalPageUrl(url)) {
            return LocalPages.response(applicationContext, uri)
        }
        val host = Security.firstPartyHost(url)
        if (host.isEmpty()) return Security.noContent()
        val devAllowed = (scheme == "http" || scheme == "https") && Security.isDevAllowedUrl(prefs, url)
        // HTTPS-first + no cleartext: only explicitly whitelisted localhost dev servers may use http.
        if (scheme != "https" && !devAllowed) return Security.noContent()
        if (Security.isPrivateUrl(url) && !devAllowed) {
            recordBlocked(host, url)
            return Security.noContent()
        }
        val secFetchDest = req.requestHeaders?.entries
            ?.firstOrNull { it.key.equals("Sec-Fetch-Dest", ignoreCase = true) }?.value
        val filterRequest = Security.FilterRequest(
            pageHost = Security.parseUrlParts(tab.url)?.host.orEmpty(),
            resourceType = Security.filterResourceType(url, req.isForMainFrame, secFetchDest)
        )
        if (Security.isBlocked(host, blocklist) || Security.matchesCustomFilter(prefs, url, filterRequest)) {
            recordBlocked(host, url)
            return Security.noContent()
        }
        val site = siteConfigFor(tab.url)
        val hideImages = !req.isForMainFrame && (prefs.blockImages || site?.blockImages == true) && (
            Security.isImageUrl(url) ||
                req.requestHeaders?.entries?.any { (k, v) -> k.equals("Accept", true) && v.startsWith("image/", true) } == true
            )
        if (hideImages) return Security.noContent()

        NetworkLog.recordRequest(url, req.isForMainFrame)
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

    private fun loadErrorPage(
        tab: BrowserTab,
        tag: String,
        title: String,
        message: String,
        url: String?,
        retryHref: String?,
        allowLocalhost: Boolean = false
    ) {
        if (!isAlive || tab.released) return
        val local = LocalPages.errorUrl(tag, title, message, url, retryHref, allowLocalhost)
        tab.pendingLocalhostUrl = if (allowLocalhost) url else null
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
        prefs.addHistory(HistoryEntry(tab.title.ifBlank { Security.hostOf(u) }, u, System.currentTimeMillis()))
    }

    // ------------------------------------------------------------------ navigation helpers

    internal fun navigateInput(input: String) {
        val query = input.trim()
        if (query.isEmpty()) return
        val resolved = Security.resolveInput(prefs, query)
        navigateInActive(resolved)
    }

    internal fun navigateInActive(rawUrl: String) {
        val tab = activeTab ?: createTab(activate = true)
        val prepared = prepareNavigationUrl(rawUrl)
        if (prepared == null) {
            Sheets.toast(this, "Blocked by security policy: private network or insecure URL")
            return
        }
        tab.home = false
        tab.retryUrl = null
        tab.retryTitle = null
        tab.sslError = false
        tab.fromReader = false
        tab.url = prepared
        tab.title = Security.hostOf(prepared)
        tab.loading = true
        chromeHidden = false
        closeFindBar()
        applyTabSettings(tab)
        installDocScripts(tab)
        updateActiveChrome()
        addressBar.setUrl(prepared)
        tab.webView.loadUrl(prepared)
    }

    internal fun openUrlNewTab(url: String, incognito: Boolean = false) {
        val prepared = prepareNavigationUrl(url)
        if (prepared == null) {
            Sheets.toast(this, "Blocked by security policy")
            return
        }
        createTab(incognito = incognito, url = prepared, activate = true)
    }

    internal fun openLocalNewTab(localUrl: String, displayUrl: String, title: String, reader: Boolean = false) {
        createTab(
            incognito = activeTab?.incognito ?: false,
            url = displayUrl,
            activate = true,
            titleOpt = title,
            localLoadUrl = localUrl,
            readerMode = reader
        )
    }

    internal fun openSavedPage(page: SavedPage) {
        val tab = activeTab ?: createTab(activate = true)
        val local = LocalPages.savedUrl(page.id)
        tab.home = false
        tab.fromReader = false
        tab.retryUrl = null
        tab.retryTitle = null
        tab.url = page.url.ifBlank { "https://${Security.LOCAL_HOST}/saved/${page.id}.html" }
        tab.title = page.title.ifBlank { "Saved page" }
        tab.loading = true
        applyTabSettings(tab)
        installDocScripts(tab)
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
        installDocScripts(tab)
        val retry = tab.retryUrl
        if (retry != null) {
            tab.retryUrl = null
            tab.sslError = false
            tab.loading = true
            val prepared = prepareNavigationUrl(retry) ?: retry
            tab.url = prepared
            tab.webView.loadUrl(prepared)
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
        chromeHidden = false
        val tab = tabs[index]
        if (tab.home) homeView.refresh() else {
            applyTabSettings(tab)
            addressBar.setUrl(tab.url)
        }
        updateActiveChrome()
    }

    internal fun switchRelativeTab(delta: Int) {
        val n = tabs.size
        if (n < 2) return
        val next = ((activeIndex + delta) % n + n) % n
        switchTo(next)
    }

    internal fun closeTab(index: Int, allowUndo: Boolean = true) {
        val tab = tabs.getOrNull(index) ?: return
        val wasActive = index == activeIndex
        // Undo-close toast is automatically hidden for incognito tabs (history must not leak).
        val undoAllowed = allowUndo && prefs.undoCloseToast && !tab.incognito
        if (undoAllowed) {
            lastClosed = ClosedTab(tab.url, tab.title, tab.incognito, tab.pinned, tab.group)
        } else {
            lastClosed = null
        }
        tabs.removeAt(index)
        releaseTabWebView(tab)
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
        copy.forEach { releaseTabWebView(it) }
        activeIndex = -1
        lastClosed = null
        createTab(activate = true)
    }

    private fun showUndoToast() {
        val closed = lastClosed ?: return
        if (closed.incognito) return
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
                if (info.url.startsWith("https://")) {
                    createTab(incognito = info.incognito, url = info.url, activate = true, titleOpt = info.title, pinned = info.pinned, group = info.group)
                } else {
                    createTab(incognito = info.incognito, activate = true)
                }
            }
        }
        pill.addView(undo)
        wrap.addView(pill, FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        root.addView(wrap, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = Ui.dp(this@MainActivity, 84)
        })
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ runCatching { root.removeView(wrap) } }, 4200L)
    }

    internal fun updateTabBadge() {
        if (::tabBadge.isInitialized) tabBadge.text = tabs.size.coerceAtMost(99).toString()
    }

    private fun applySecureFlag() {
        if (activeTab?.incognito == true) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    private fun applyImmersiveBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        val hide = fullscreen || (prefs.immersiveFullscreen && activeTab?.home == false)
        if (hide) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun syncTabLifecycle() {
        val active = activeTab
        tabs.forEach { tab ->
            if (tab.home) return@forEach
            val shouldRun = tab === active || !prefs.freezeInactiveTabs
            if (shouldRun && tab.frozen) {
                runCatching { tab.webView.onResume() }
                tab.frozen = false
            } else if (!shouldRun && !tab.frozen) {
                runCatching { tab.webView.onPause() }
                tab.frozen = true
            }
        }
    }

    private fun onPageScroll(dy: Int) {
        if (!prefs.autoHideToolbar || fullscreen) return
        if (activeTab?.home != false) return
        if (dy > 8 && !chromeHidden) {
            chromeHidden = true
            updateActiveChrome()
        } else if (dy < -8 && chromeHidden) {
            chromeHidden = false
            updateActiveChrome()
        }
    }

    internal fun updateActiveChrome() {
        val tab = activeTab
        val onHome = tab == null || tab.home
        tabs.forEach { it.webView.visibility = if (it === tab && !it.home) View.VISIBLE else View.GONE }
        homeView.visibility = if (onHome) View.VISIBLE else View.GONE
        val slotHidden = fullscreen || onHome || chromeHidden
        if (!slotHidden) {
            if (prefs.addressBarBottom) {
                topSlot.visibility = View.GONE
                bottomSlot.visibility = View.VISIBLE
            } else {
                bottomSlot.visibility = View.GONE
                topSlot.visibility = View.VISIBLE
            }
        } else {
            topSlot.visibility = View.GONE
            bottomSlot.visibility = View.GONE
        }
        dockShell.visibility = if (fullscreen) View.GONE else View.VISIBLE
        addressShell.visibility = View.VISIBLE
        if (!onHome && tab != null) {
            addressBar.setHomeMode(false)
            if (!addressBar.editText.hasFocus()) addressBar.setUrl(tab.url)
            addressBar.setLoading(tab.loading)
        } else {
            addressBar.setHomeMode(true)
            addressBar.setLoading(false)
        }
        applySecureFlag()
        applyImmersiveBars()
        syncTabLifecycle()
        updateTabBadge()
        updateNav()
        syncLoading()
        refreshBackCallback()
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

    // ------------------------------------------------------------------ input gestures (edge swipe + volume scroll)

    private var edgeTracking = false
    private var edgeConsumed = false
    private var edgeStartX = 0f
    private var edgeStartY = 0f
    private var edgeFromLeft = false

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (prefs.edgeSwipeNavigation) {
            val w = resources.displayMetrics.widthPixels
            val edge = Ui.dp(this, 26)
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    edgeConsumed = false
                    val tab = activeTab
                    if (tab != null && !tab.home && !fullscreen) {
                        if (ev.x <= edge) {
                            edgeTracking = true; edgeFromLeft = true; edgeStartX = ev.x; edgeStartY = ev.y
                        } else if (ev.x >= w - edge) {
                            edgeTracking = true; edgeFromLeft = false; edgeStartX = ev.x; edgeStartY = ev.y
                        } else edgeTracking = false
                    } else edgeTracking = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (edgeTracking && !edgeConsumed) {
                        val dx = ev.x - edgeStartX
                        val dy = ev.y - edgeStartY
                        val horizontal = if (edgeFromLeft) dx > 0 else dx < 0
                        if (kotlin.math.abs(dx) > Ui.dp(this, 72) && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.5f) {
                            val tab = activeTab
                            if (tab != null) {
                                if (edgeFromLeft && tab.webView.canGoBack()) {
                                    tab.webView.goBack()
                                    edgeConsumed = true
                                    edgeTracking = false
                                    return true
                                } else if (!edgeFromLeft && tab.webView.canGoForward()) {
                                    tab.webView.goForward()
                                    edgeConsumed = true
                                    edgeTracking = false
                                    return true
                                }
                            }
                        } else if (kotlin.math.abs(dy) > Ui.dp(this, 28) && kotlin.math.abs(dy) > kotlin.math.abs(dx)) {
                            edgeTracking = false
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (edgeConsumed) {
                        edgeConsumed = false
                        edgeTracking = false
                        return true
                    }
                    edgeTracking = false
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (prefs.volumeKeyScroll) {
            val tab = activeTab
            if (tab != null && !tab.home && !fullscreen &&
                (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)
            ) {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    val dy = if (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) 0.72 else -0.72
                    runCatching {
                        tab.webView.evaluateJavascript(
                            "(function(){window.scrollBy(0, Math.round(window.innerHeight*$dy));})()",
                            null
                        )
                    }
                    if (!prefs.backgroundAudio) tab.webView.playSoundEffect(android.view.SoundEffectConstants.CLICK)
                }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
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
        refreshBackCallback()
    }

    internal fun closeFindBar() {
        if (!::findBar.isInitialized) return
        if (findBar.visibility != View.VISIBLE) return
        findBar.visibility = View.GONE
        findInput.setText("")
        findCount.text = ""
        activeTab?.webView?.clearMatches()
        Ui.hideKeyboard(findInput)
        refreshBackCallback()
    }

    internal fun enterFullscreen() {
        fullscreen = true
        fullscreenExit.visibility = View.VISIBLE
        updateActiveChrome()
    }

    internal fun exitFullscreen() {
        fullscreen = false
        fullscreenExit.visibility = View.GONE
        updateActiveChrome()
        ViewCompat.requestApplyInsets(root)
    }

    internal fun toggleFullscreen() {
        if (fullscreen) exitFullscreen() else enterFullscreen()
    }

    private fun canHandleInAppBack(): Boolean {
        if (overlayView != null) return true
        if (fullscreen) return true
        if (::findBar.isInitialized && findBar.visibility == View.VISIBLE) return true
        if (chromeHidden && prefs.autoHideToolbar) return true
        if (tabs.size > 1) return true
        val tab = activeTab ?: return false
        return !tab.home
    }

    /**
     * Predictive back (Android 13+, opted in via the manifest) only plays its system animation
     * when no [OnBackPressedCallback] consumes the gesture. At the root home screen we therefore
     * let the system finish the activity when predictive back is allowed, and keep the classic
     * callback enabled when the user disables predictive back or when there is in-app state to pop.
     */
    internal fun refreshBackCallback() {
        val cb = backCallback ?: return
        cb.isEnabled = prefs.disablePredictiveBack || canHandleInAppBack()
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
        if (chromeHidden && prefs.autoHideToolbar) {
            chromeHidden = false
            updateActiveChrome()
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
        val m = mode.coerceIn(0, 3)
        if (prefs.themeMode == m) return
        if (m == ThemeMode.DARK || m == ThemeMode.AMOLED) prefs.lastDarkMode = m
        prefs.themeMode = m
        androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(PaletteManager.nightModeFor(m))
        saveSession(force = true)
        prefs.sp.edit().putBoolean("theme_snapshot", true).commit()
        recreate()
    }

    internal fun toggleNightMode() {
        val dark = PaletteManager.current(this).isDark
        if (dark) setThemeMode(ThemeMode.LIGHT) else setThemeMode(prefs.lastDarkMode)
    }

    internal fun applyPrefsChanged(reloadPages: Boolean = false) {
        applyOrientation()
        applySystemBars()
        palette = PaletteManager.current(this)
        applyChromeGlass()
        placeAddressBar()
        runCatching { WebView.setWebContentsDebuggingEnabled(prefs.webDebugging) }
        applySettingsToAllTabs(reload = reloadPages)
        homeView.refresh()
        updateActiveChrome()
    }

    internal fun saveSession(force: Boolean = false) {
        if (!force && !prefs.restoreTabs) return
        val list = tabs.filter { tab ->
            !tab.incognito && !tab.home && tab.url.startsWith("https://", true) &&
                (!isLocalUrl(tab.url) || tab.url.contains("/saved/"))
        }.map { SavedTab(it.url, it.title, it.pinned, it.group) }
        prefs.saveSavedTabs(list)
    }

    private fun restoreSavedTabs(saved: List<SavedTab>, replaceHome: Boolean) {
        val valid = saved.filter {
            it.url.startsWith("https://", true) && Security.passesSsrfShield(prefs, it.url) &&
                (!isLocalUrl(it.url) || it.url.contains("/saved/"))
        }.take(20)
        if (valid.isEmpty()) {
            if (tabs.none { !it.home }) createTab(activate = true)
            return
        }
        val homeTab = if (replaceHome) tabs.firstOrNull { it.home } else null
        if (homeTab != null) {
            tabs.remove(homeTab)
            releaseTabWebView(homeTab)
        }
        valid.forEach { s ->
            val local = isLocalUrl(s.url) && s.url.contains("/saved/")
            createTab(
                incognito = false,
                url = s.url,
                activate = false,
                titleOpt = s.title,
                localLoadUrl = if (local) s.url else null,
                pinned = s.pinned,
                group = s.group
            )
        }
        activeIndex = tabs.lastIndex.coerceAtLeast(0)
        chromeHidden = false
        updateActiveChrome()
        if (tabs.getOrNull(activeIndex)?.home == true) homeView.refresh()
    }

    private fun restoreOrCreateTabs() {
        val forceSnapshot = prefs.sp.getBoolean("theme_snapshot", false)
        if (forceSnapshot) prefs.sp.edit().remove("theme_snapshot").apply()
        val saved = prefs.savedTabs()
        val valid = saved.filter { it.url.startsWith("https://", true) && (!isLocalUrl(it.url) || it.url.contains("/saved/")) }.take(20)
        val mode = prefs.restoreMode
        if (valid.isEmpty() || mode == RestoreMode.NEVER) {
            createTab(activate = true)
            return
        }
        if (mode == RestoreMode.RESTORE || forceSnapshot) {
            restoreSavedTabs(valid, replaceHome = false)
            return
        }
        // Ask: start on home immediately, then ask whether to restore the previous session.
        createTab(activate = true)
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            if (!isAlive) return@postDelayed
            Sheets.confirmDialog(
                this,
                "Restore previous tabs?",
                "${valid.size} tab${if (valid.size == 1) "" else "s"} from your last session can be reopened. Incognito tabs are never restored.",
                positiveLabel = "Restore",
                negativeLabel = "Don't restore"
            ) {
                restoreSavedTabs(valid, replaceHome = true)
                Sheets.toast(this, "Session restored")
            }
        }, 450L)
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
        NetworkLog.clear()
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
        refreshBackCallback()
    }

    internal fun closeOverlay() {
        val v = overlayView
        overlayView = null
        overlayKind = ""
        overlayBackHandler = null
        downloadUiUpdater = null
        if (v != null) runCatching { root.removeView(v) }
        refreshBackCallback()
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
                if (!isAlive) return@runOnUiThread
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

    internal fun openIncognitoWithAuth() {
        val proceed = {
            createTab(incognito = true, activate = true)
            Sheets.toast(this, "Incognito tab opened · history and session restore are off")
        }
        if (prefs.biometricLockIncognito) {
            Vault.requireAuth(
                this,
                "Unlock incognito",
                "Confirm it's you to open an incognito tab",
                onDenied = { result -> Sheets.toast(this, Vault.authMessage(result)) }
            ) { proceed() }
        } else {
            proceed()
        }
    }

    companion object {
        const val REQ_PERMISSION = 4101
        private const val FORCE_ZOOM_JS = "(function(){try{var m=document.querySelector('meta[name=viewport]');if(!m){m=document.createElement('meta');m.name='viewport';(document.head||document.documentElement).appendChild(m);}var c=m.getAttribute('content')||'';c=c.replace(/user-scalable\\s*=\\s*no/ig,'user-scalable=yes').replace(/maximum-scale\\s*=\\s*[\\d.]+/ig,'maximum-scale=5');if(!/user-scalable/.test(c))c+=(c?',':'')+'user-scalable=yes';if(!/maximum-scale/.test(c))c+=',maximum-scale=5';m.setAttribute('content',c);}catch(e){}})();"
    }
}
