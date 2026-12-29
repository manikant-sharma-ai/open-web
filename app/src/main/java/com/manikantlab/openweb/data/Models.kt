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
    val title: String
)

data class UserScript(
    val id: String,
    val name: String,
    val code: String,
    val enabled: Boolean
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
    val mime: String
)

data class MenuItem(
    val id: String,
    val title: String,
    val iconRes: Int,
    val section: String
)
