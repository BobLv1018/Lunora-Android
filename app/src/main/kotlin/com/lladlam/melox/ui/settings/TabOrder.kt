package com.lladlam.melox.ui.settings

import com.lladlam.melox.ui.AppTab

internal val defaultTabOrder = listOf("Home", "Explore", "Swipe", "Library", "History", "Podcasts", "Downloads", "Cloud", "Settings")

internal const val DOCK_TABS_KEY = "dock_tabs"
internal const val CLOUD_TABS_KEY = "cloud_dock_tabs"
internal const val CLOUD_COUNT_KEY = "cloud_dock_count"
internal const val SERVICE_HOME_KEY = "service_home"
internal const val DOCK_TAB_LIMIT = 6
internal const val DOCK_MINE_KEY = "dock_show_mine"
internal const val DOCK_MORE_KEY = "dock_show_more"
internal const val DOCK_HIDDEN_KEY = "dock_more_hidden"
internal const val DOCK_COUNT_KEY = "dock_tab_count"
internal const val CAPSULE_COUNT_KEY = "capsule_tab_count"
internal const val CAPSULE_TAB_LIMIT = 6
internal const val WELCOME_SECONDS_KEY = "welcome_seconds"
internal const val DEFAULT_WELCOME_SECONDS = 3
internal const val LAST_TAB = "Last"

internal fun normalizedTabCount(value: Int, max: Int) = value.takeIf { it in 2..max } ?: 0

internal fun launchTab(available: List<AppTab>, fixed: String, last: String?): AppTab {
    fun resolve(name: String?) = if (name == AppTab.Search.name) AppTab.Search
        else available.firstOrNull { it.name == name }
    return resolve(last) ?: resolve(fixed) ?: resolve("Home") ?: available.firstOrNull() ?: AppTab.Settings
}

// The final slot opens the remaining pages. Search always has a separate button.
internal fun capsuleOverflow(tabs: List<AppTab>, count: Int): List<AppTab> =
    if (count in 2..CAPSULE_TAB_LIMIT && count < tabs.size) tabs.drop(count - 1) else emptyList()
internal val defaultDockTabs = listOf("Home", "Swipe", "Mine")
internal val defaultCloudTabs = listOf("Home", "Search", "Swipe", "Mine")
internal val dockOptions = (defaultDockTabs + "Search" + defaultTabOrder).distinct()

internal fun hiddenDockTabs(stored: String): Set<String> =
    stored.split(',').filterTo(mutableSetOf()) { it in dockOptions && it != "Mine" }

// Mine is the account entry, including on services with very few tabs.
internal fun normalizedDockTabs(stored: String, defaults: List<String> = defaultDockTabs): List<String> {
    val parsed = stored.split(',').filter { it in dockOptions }.distinct()
    // Six normal destinations plus the saved position of a disabled account button.
    val tabs = parsed.take(if ("Mine" in parsed) DOCK_TAB_LIMIT + 1 else DOCK_TAB_LIMIT)
    if (tabs.none { it != "Mine" }) return defaults
    return if ("Mine" in tabs) tabs else tabs.take(DOCK_TAB_LIMIT - 1) + "Mine"
}

internal fun availableDockTabs(order: List<String>, available: Set<String>, count: Int = 0,
    showMine: Boolean = true): List<String> {
    val visible = order.filter { it == "Mine" || it == "Search" || it in available }
    if (!showMine) {
        val pages = visible.filterNot { it == "Mine" }.distinct().toMutableList()
        val target = if (count in 2..DOCK_TAB_LIMIT) count else pages.size.coerceIn(2, DOCK_TAB_LIMIT)
        for (id in listOf("Home", "Swipe", "Library", "History", "Search") + defaultTabOrder) {
            if (pages.size >= target) break
            if (id !in pages && (id == "Search" || id in available)) pages.add(id)
        }
        return pages.take(target)
    }
    if (count in 2..DOCK_TAB_LIMIT || visible.size > DOCK_TAB_LIMIT) {
        val target = if (count in 2..DOCK_TAB_LIMIT) count else DOCK_TAB_LIMIT
        val pages = visible.filterNot { it == "Mine" }.toMutableList()
        val candidates = listOf("Home", "Swipe", "Library", "History", "Search") + defaultTabOrder
        for (id in candidates) {
            if (pages.size >= target - 1) break
            if (id !in pages && (id == "Search" || id in available)) pages.add(id)
        }
        val result = pages.take(target - 1).toMutableList()
        // Keep a trailing Mine trailing when increasing the count.
        val mineIndex = visible.indexOf("Mine").takeIf { it >= 0 && it < visible.lastIndex }
        result.add(mineIndex?.coerceAtMost(result.size) ?: result.size, "Mine")
        return result
    }
    return if (visible.size >= 2) visible
    else listOf(listOf("Home", "Swipe", "Library").firstOrNull { it in available } ?: "Search", "Mine")
}

// Keep the saved ordering intact. A displaced page remains reachable in More.
internal fun dockButtonSlots(pages: List<String>, mine: Boolean, more: Boolean, limit: Int = DOCK_TAB_LIMIT): List<String> {
    val result = pages.filterNot { it == "Mine" || it == "More" }.distinct().toMutableList()
    if (result.isEmpty()) result += "Home"
    val capacity = (limit - (if (mine) 1 else 0)).coerceAtLeast(1)
    while (result.size > capacity) result.removeAt(result.lastIndex)
    if (!more && "Settings" !in result) {
        // Swap only the last visible destination. The stored order survives toggling More.
        if (result.size == capacity) result.removeAt(result.lastIndex)
        result += "Settings"
    }
    if (mine) result.add(pages.indexOf("Mine").takeIf { it >= 0 }?.coerceAtMost(result.size) ?: result.size, "Mine")
    if (more) result += "More"
    return result
}

internal fun normalizedTabOrder(stored: String): List<String> {
    val tabs = stored.split(',').filter { it in defaultTabOrder }.distinct().toMutableList()
    // Migrate older layouts without disturbing the user's order.
    if ("History" !in tabs && "Library" in tabs) tabs.add(tabs.indexOf("Library") + 1, "History")
    if ("Swipe" !in tabs && "Library" in tabs) tabs.add(tabs.indexOf("Library"), "Swipe")
    return (tabs + defaultTabOrder).distinct()
}
