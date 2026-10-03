package com.flowlynx.browser.workspaces

import com.flowlynx.browser.tabs.Tab
import java.util.UUID

data class Workspace(
    var name: String,
    var emoji: String,
    val tabs: MutableList<Tab> = mutableListOf(),
    var activeTabIndex: Int = 0,
    val id: UUID = UUID.randomUUID(),
    val isPrivate: Boolean = false,
    /** `system` = inherited dynamic/signature theme, otherwise uppercase `#RRGGBB`. RAM-only for private. */
    var theme: String = WorkspaceTheme.THEME_SYSTEM,
) {
    /** Tabs not pending permanent deletion; the only tabs counted/shown. */
    fun visibleTabs(): List<Tab> = tabs.filterNot { it.pendingDelete || it.pendingDismiss }

    fun visibleCount(): Int = visibleTabs().size

    fun activeTabOrNull(): Tab? {
        if (tabs.isEmpty()) return null
        val visible = visibleTabs()
        if (visible.isEmpty()) return null
        activeTabIndex = activeTabIndex.coerceIn(tabs.indices)
        val active = tabs.getOrNull(activeTabIndex)?.takeIf { !it.pendingDelete && !it.pendingDismiss }
            ?: visible.firstOrNull()?.also { first ->
                activeTabIndex = tabs.indexOfFirst { it.id == first.id }
            }
        return active
    }

    /** Keep active identity stable across reorder by following the active tab id. */
    fun reorderVisible(fromVisible: Int, toVisible: Int) {
        val visible = visibleTabs().toMutableList()
        if (fromVisible !in visible.indices || toVisible !in visible.indices) return
        val activeId = activeTabOrNull()?.id
        val moved = visible.removeAt(fromVisible)
        visible.add(toVisible, moved)
        // Rebuild backing list: visible in new order, then hidden tombstones at end.
        val hidden = tabs.filter { it.pendingDelete || it.pendingDismiss }
        tabs.clear()
        tabs.addAll(visible)
        tabs.addAll(hidden)
        if (activeId != null) {
            val newIndex = tabs.indexOfFirst { it.id == activeId }
            if (newIndex != -1) activeTabIndex = newIndex
        }
        activeTabIndex = activeTabIndex.coerceIn(tabs.indices)
    }

    fun indexOfTab(tabId: UUID): Int = tabs.indexOfFirst { it.id == tabId }
}
