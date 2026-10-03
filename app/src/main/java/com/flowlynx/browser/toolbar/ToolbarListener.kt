package com.flowlynx.browser.toolbar

interface ToolbarListener {
    fun onGoCLicked(url: String)
    fun onBackClicked()
    fun onForwardClicked()
    fun onMenuClick()
    fun onTabsClick()
    fun onWorkspaceClick()

    /** Workspace pill long-press: fast switcher (tap opens the manager). */
    fun onWorkspaceLongPress() {}

    /** Tab badge long-press: New Tab / New Private Workspace / Close All Tabs. */
    fun onTabsLongPress() {}
}
