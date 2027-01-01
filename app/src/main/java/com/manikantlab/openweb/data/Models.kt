package com.manikantlab.openweb.data

/** Plain data models used across Open Web. Everything is stored on-device. */

data class SearchEngine(
    val id: String,
    val title: String,
    val template: String,
    val shortcut: String,
    val builtIn: Boolean
)

data class Shortcut(
    val label: String,
    val url: String,
    val icon: String
)

data class Bookmark(
    val title: String,
    val url: String,
    val time: Long
)

data class HistoryEntry(
    val title: String,
    val url: String,
    val time: Long
)

data class SavedPage(
    val id: String,
    val title: String,
    val url: String,
    val savedAt: Long,
    val starred: Boolean
)

data class SavedTab(
    val url: String,
    val title: String,
    val pinned: Boolean = false,
    val group: String = ""
)

data class UserScript(
    val id: String,
    val name: String,
    val code: String,
    val enabled: Boolean,
    /** Optional host filter (e.g. "example.com"); empty means every HTTPS page. */
    val domain: String = ""
)

data class SiteConfig(
    val host: String,
    val desktop: Boolean = false,
    val blockImages: Boolean = false,
    val disableJs: Boolean = false
)

data class DownloadRecord(
    val id: Long,
    val name: String,
    val url: String,
    val time: Long,
    val mime: String,
    val sha256: String = "",
    val size: Long = 0L
)

data class MenuItem(
    val id: String,
    val title: String,
    val iconRes: Int,
    val section: String
)

/** Locally stored password-manager credential (encrypted at rest in the Keystore vault). */
data class Credential(
    val id: String,
    val site: String,
    val username: String,
    val password: String,
    val note: String = "",
    val updatedAt: Long = 0L
)

/** Per-site permission states. */
object SitePerm {
    const val CAMERA = "camera"
    const val MIC = "mic"
    const val LOCATION = "location"
    const val CLIPBOARD = "clipboard"
    const val POPUPS = "popups"
    const val JAVASCRIPT = "javascript"
    const val AUTOPLAY = "autoplay"
    const val NOTIFICATIONS = "notifications"
    const val DESKTOP = "desktop"
    const val COOKIES = "cookies"

    val ALL = listOf(
        CAMERA, MIC, LOCATION, CLIPBOARD, POPUPS, JAVASCRIPT, AUTOPLAY, NOTIFICATIONS, DESKTOP, COOKIES
    )

    const val STATE_DEFAULT = 0
    const val STATE_ALLOW = 1
    const val STATE_BLOCK = 2
    /** Resolved-only state: the site follows the global policy and should prompt the user. */
    const val STATE_ASK = 3

    /** Deny-by-default permissions that follow the global Ask/Block policy. */
    val SENSITIVE = listOf(CAMERA, MIC, LOCATION, CLIPBOARD, POPUPS, NOTIFICATIONS)

    fun stateLabel(state: Int): String = when (state) {
        STATE_ALLOW -> "Allow"
        STATE_BLOCK -> "Block"
        STATE_ASK -> "Ask"
        else -> "Default"
    }

    fun label(key: String): String = when (key) {
        CAMERA -> "Camera"
        MIC -> "Microphone"
        LOCATION -> "Location"
        CLIPBOARD -> "Clipboard read/write"
        POPUPS -> "Pop-ups & redirects"
        JAVASCRIPT -> "JavaScript"
        AUTOPLAY -> "Autoplay media"
        NOTIFICATIONS -> "Notifications"
        DESKTOP -> "Desktop site"
        COOKIES -> "Cookies & storage"
        else -> key
    }

    fun subtitle(key: String): String = when (key) {
        CAMERA -> "Allow pages to request camera access"
        MIC -> "Allow pages to request microphone access"
        LOCATION -> "Allow pages to request your location"
        CLIPBOARD -> "Allow pages to read and write the clipboard"
        POPUPS -> "Allow pages to open pop-up windows and redirects"
        JAVASCRIPT -> "Run page scripts (off blocks JavaScript entirely)"
        AUTOPLAY -> "Start audio and video without a tap"
        NOTIFICATIONS -> "Allow web notifications via the Notification API"
        DESKTOP -> "Request desktop layout and user agent for this site"
        COOKIES -> "Allow cookies and local site storage"
        else -> ""
    }
}

object RestoreMode {
    const val RESTORE = 0
    const val ASK = 1
    const val NEVER = 2
}

object TabViewMode {
    const val GRID = 0
    const val LIST = 1
    const val CARDS = 2
}

object UaPreset {
    const val ANDROID = 0
    const val WINDOWS_CHROME = 1
    const val LINUX_FIREFOX = 2
    const val MINIMAL = 3
    const val CUSTOM = 4

    val LABELS = listOf("Android Mobile", "Windows Chrome", "Linux Firefox", "Minimal", "Custom")
}

object DohProvider {
    const val SYSTEM = 0
    const val QUAD9 = 1
    const val CLOUDFLARE = 2
    const val NEXTDNS = 3
    const val CUSTOM = 4

    val LABELS = listOf("System default", "Quad9", "Cloudflare", "NextDNS", "Custom URL")
    val URLS = listOf(
        "",
        "https://dns.quad9.net/dns-query",
        "https://cloudflare-dns.com/dns-query",
        "https://dns.nextdns.io/",
        ""
    )
}
