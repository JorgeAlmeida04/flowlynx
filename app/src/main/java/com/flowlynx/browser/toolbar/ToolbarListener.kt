package com.flowlynx.browser.toolbar

interface ToolbarListener {
    fun onGoCLicked(url: String)
    fun onBackClicked()
    fun onForwardClicked()
    fun onMenuClick()
    fun onTabsClick()
    fun onWorkspaceClick()
}
