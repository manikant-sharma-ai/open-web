package com.manikantlab.openweb.data

import com.manikantlab.openweb.R

/** Every entry that can appear in the bottom-sheet menu grid. Order and visibility are user-customizable. */
object MenuCatalog {
    const val SEC_CORE = "Core"
    const val SEC_TOOLS = "Tools"
    const val SEC_EXTRA = "Extra tools"

    val ITEMS: List<MenuItem> = listOf(
        // Row / Core
        MenuItem("new_tab", "New tab", R.drawable.ic_plus, SEC_CORE),
        MenuItem("night_mode", "Night mode", R.drawable.ic_moon, SEC_CORE),
        MenuItem("desktop_site", "Desktop site / UA", R.drawable.ic_monitor, SEC_CORE),
        MenuItem("print", "Print / PDF", R.drawable.ic_print, SEC_CORE),
        MenuItem("bookmarks", "Bookmarks", R.drawable.ic_bookmark, SEC_CORE),
        MenuItem("add_bookmark", "Add bookmark", R.drawable.ic_bookmark_filled, SEC_CORE),
        MenuItem("history", "History", R.drawable.ic_history, SEC_CORE),
        MenuItem("downloads", "Downloads", R.drawable.ic_download, SEC_CORE),
        MenuItem("incognito", "Incognito", R.drawable.ic_incognito, SEC_CORE),
        // Tools
        MenuItem("find_in_page", "Find in page", R.drawable.ic_find, SEC_TOOLS),
        MenuItem("text_size", "Text size / font", R.drawable.ic_text_size, SEC_TOOLS),
        MenuItem("scripts", "Scripts manager", R.drawable.ic_code, SEC_TOOLS),
        MenuItem("save_page", "Save page", R.drawable.ic_save, SEC_TOOLS),
        MenuItem("translate", "Translate", R.drawable.ic_translate, SEC_TOOLS),
        MenuItem("view_source", "View source", R.drawable.ic_source, SEC_TOOLS),
        MenuItem("fullscreen", "Full-screen", R.drawable.ic_fullscreen, SEC_TOOLS),
        MenuItem("add_to_home", "Add to home", R.drawable.ic_add_home, SEC_TOOLS),
        MenuItem("reader_mode", "Reader mode", R.drawable.ic_reader, SEC_TOOLS),
        // Extra tools
        MenuItem("toggle_images", "Images on/off", R.drawable.ic_eye_off, SEC_EXTRA),
        MenuItem("resource_sniffer", "Resource sniffer", R.drawable.ic_sniffer, SEC_EXTRA),
        MenuItem("network_log", "Network log", R.drawable.ic_network, SEC_EXTRA),
        MenuItem("scan_qr", "Scan QR code", R.drawable.ic_qr, SEC_EXTRA),
        MenuItem("read_aloud", "Read aloud", R.drawable.ic_speaker, SEC_EXTRA),
        MenuItem("share", "Share", R.drawable.ic_share, SEC_EXTRA),
        MenuItem("open_external", "Open external", R.drawable.ic_external, SEC_EXTRA),
        MenuItem("clear_data", "Clear data", R.drawable.ic_clear_data, SEC_EXTRA),
        MenuItem("site_config", "Site config", R.drawable.ic_settings, SEC_EXTRA),
        MenuItem("reload", "Reload", R.drawable.ic_reload, SEC_EXTRA),
        MenuItem("report_abuse", "Report abuse", R.drawable.ic_shield, SEC_EXTRA)
    )

    val DEFAULT_ORDER: List<String> = ITEMS.map { it.id }
    private val byId: Map<String, MenuItem> = ITEMS.associateBy { it.id }

    fun exists(id: String): Boolean = byId.containsKey(id)
    fun item(id: String): MenuItem? = byId[id]
}
